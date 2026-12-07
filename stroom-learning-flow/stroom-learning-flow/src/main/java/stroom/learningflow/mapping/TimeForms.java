/*
 * Copyright 2026 Crown Copyright
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package stroom.learningflow.mapping;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/// The ways a record's time may be written that Stroom knows, and the work of deciding, from a sample,
/// which one a feed uses, so that the model never has to.
///
/// A time is read the way Stroom's `stroom:format-date` reads it when the translation is served: a Java
/// pattern, parsed leniently and ignoring case, with any offset the time carries taking precedence over the
/// stream's resolved time zone, and any part the pattern leaves out (a syslog time has no year) taken from
/// when the stream was received. A two-digit year (`yy`) is read as 2000–2099, as `format-date` reads it.
/// [#read] mirrors `FormatDate`'s regular parsing for this; `TestTimeForms` pins it to the cases Stroom's
/// own tests give.
///
/// A form is chosen by trying every one against every time in the sample:
///
/// - forms that cannot read every time are dropped;
/// - where several are left, those that read a time as more than a day after the stream was received, or
///   more than [#OLDEST] before it, are dropped too, which removes most wrong epoch units and swapped day
///   and month. This only breaks ties: a historical backlog, every time of which is years before it was
///   received, is still read by the one form that reads it;
/// - forms that read every time to the same instant as another are the same form for this feed, and the
///   first is kept.
///
/// One form left is the answer. None, or several that disagree, are put to the model ([#resolve]).
public final class TimeForms {

    /// The name of the form for milliseconds since the Unix epoch.
    public static final String EPOCH_MILLIS = "epoch-millis";
    /// The name of the form for seconds since the Unix epoch, with or without a fraction.
    public static final String EPOCH_SECONDS = "epoch-seconds";

    /// How long before the stream was received a time may lie. A stream may carry a backlog, so this is
    /// generous; it is there to drop readings that are decades out.
    static final Duration OLDEST = Duration.ofDays(400);
    /// How long after the stream was received a time may lie, for clocks that are a little ahead.
    static final Duration NEWEST = Duration.ofDays(1);

    private static final String DATE = "\\d{4}-\\d{2}-\\d{2}";
    /// An optional fraction of a second, as `[.SSS]` reads it leniently.
    private static final String FRACTION = "(\\.\\d{1,9})?";
    private static final String CLOCK = "\\d{2}:\\d{2}:\\d{2}" + FRACTION;
    /// An offset with a colon, as `XXX` reads it, or `Z`.
    private static final String COLON_OFFSET = "(Z|[+-]\\d{2}:\\d{2})";
    /// An offset with or without a colon, in hours alone, or `Z`.
    private static final String ANY_OFFSET = "(Z|[+-]\\d{2}(:?\\d{2})?)";
    /// The zone names a form reads: those that mean one zone only.
    /// The zone names a form reads, in any case: those that mean one fixed offset only. Each is read as that
    /// offset all year (EST is UTC-5 in summer too), as a system writing a fixed name means it; names such as
    /// CST, BST or IST, which name more than one zone, are left out.
    public static final String NAMED_ZONE = "([Uu][Tt][Cc]|[Gg][Mm][Tt]|[Ee][Ss][Tt]|[Ee][Dd][Tt]"
                                            + "|[Mm][Ss][Tt]|[Mm][Dd][Tt]|[Pp][Ss][Tt]|[Pp][Dd][Tt])";
    /// The offset each zone name in [#NAMED_ZONE] stands for.
    private static final Map<String, String> ZONE_OFFSETS = Map.of(
            "UTC", "+0000", "GMT", "+0000",
            "EST", "-0500", "EDT", "-0400",
            "MST", "-0700", "MDT", "-0600",
            "PST", "-0800", "PDT", "-0700");
    /// The colon of an offset at the end of a time, which a form that drops it takes out before reading.
    private static final String OFFSET_COLON = "([+-]\\d{2}):(\\d{2})$";

    /// The forms, in the order they are preferred where several agree.
    static final List<Form> FORMS = List.of(
            // One form per layout reads an offset however it is written, +05:00, +0500, +05 or Z, so that a
            // stream mixing them, or a relearning whose held records write it another way, has a form. No
            // single pattern reads +05:00 and +0500 alike (an optional section does not backtrack), so the
            // offset's colon is taken out before the time is read, and XX reads the rest. A space before the
            // offset is optional. Each guard matches only what its pattern reads once the colon is out.
            colonless("yyyy-MM-dd'T'HH:mm:ss[.SSS]XX", DATE + "T" + CLOCK + ANY_OFFSET),
            pattern("yyyy-MM-dd'T'HH:mm:ss[.SSS]", DATE + "T" + CLOCK),
            colonless("yyyy-MM-dd HH:mm:ss[.SSS][ ]XX", DATE + " " + CLOCK + " ?" + ANY_OFFSET),
            // A zone named after the time, only where the name means one zone: others, such as BST or IST,
            // name more than one, and Java reads some of them as a zone the record did not mean
            zoneNamed("yyyy-MM-dd'T'HH:mm:ss[.SSS] XX", DATE + "T" + CLOCK + " " + NAMED_ZONE),
            zoneNamed("yyyy-MM-dd HH:mm:ss[.SSS] XX", DATE + " " + CLOCK + " " + NAMED_ZONE),
            // The forms that read one way of writing the offset only, kept so that a stylesheet compiled
            // with one is still understood; the form above reads whatever they read, and is chosen first
            pattern("yyyy-MM-dd'T'HH:mm:ss[.SSS]XXX", DATE + "T" + CLOCK + COLON_OFFSET),
            pattern("yyyy-MM-dd HH:mm:ss[.SSS]XXX", DATE + " " + CLOCK + COLON_OFFSET),
            pattern("yyyy-MM-dd HH:mm:ss[.SSS]", "\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(\\.\\d{1,9})?"),
            pattern("yyyy/MM/dd HH:mm:ss", "\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2}:\\d{2}"),
            pattern("yyyyMMddHHmmss", "\\d{14}"),
            pattern("yyyy-MM-dd", "\\d{4}-\\d{2}-\\d{2}"),
            pattern("d/M/yyyy H:mm:ss", "\\d{1,2}/\\d{1,2}/\\d{4} \\d{1,2}:\\d{2}:\\d{2}"),
            pattern("M/d/yyyy H:mm:ss", "\\d{1,2}/\\d{1,2}/\\d{4} \\d{1,2}:\\d{2}:\\d{2}"),
            pattern("d/M/yy H:mm:ss", "\\d{1,2}/\\d{1,2}/\\d{2} \\d{1,2}:\\d{2}:\\d{2}"),
            pattern("M/d/yy H:mm:ss", "\\d{1,2}/\\d{1,2}/\\d{2} \\d{1,2}:\\d{2}:\\d{2}"),
            pattern("d/M/yyyy h:mm:ss a", "\\d{1,2}/\\d{1,2}/\\d{4} \\d{1,2}:\\d{2}:\\d{2} [AaPp][Mm]"),
            pattern("M/d/yyyy h:mm:ss a", "\\d{1,2}/\\d{1,2}/\\d{4} \\d{1,2}:\\d{2}:\\d{2} [AaPp][Mm]"),
            pattern("d.M.yyyy H:mm:ss", "\\d{1,2}\\.\\d{1,2}\\.\\d{4} \\d{1,2}:\\d{2}:\\d{2}"),
            pattern("d-M-yyyy H:mm:ss", "\\d{1,2}-\\d{1,2}-\\d{4} \\d{1,2}:\\d{2}:\\d{2}"),
            pattern("d-MMM-yyyy H:mm:ss", "\\d{1,2}-[A-Za-z]{3}-\\d{4} \\d{1,2}:\\d{2}:\\d{2}"),
            pattern("d-MMM-yy H:mm:ss", "\\d{1,2}-[A-Za-z]{3}-\\d{2} \\d{1,2}:\\d{2}:\\d{2}"),
            // The same with a fraction of a second, as auditd's ausearch -i writes it (09/21/2025 23:58:02.114).
            // They are new forms rather than the forms above changed, because a stored mapping names its form,
            // and they come after them, so that a time with no fraction is read by the form it always was
            pattern("yyyy/MM/dd HH:mm:ss[.SSS]", "\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2}:\\d{2}" + FRACTION),
            pattern("d/M/yyyy H:mm:ss[.SSS]", "\\d{1,2}/\\d{1,2}/\\d{4} \\d{1,2}:\\d{2}:\\d{2}" + FRACTION),
            pattern("M/d/yyyy H:mm:ss[.SSS]", "\\d{1,2}/\\d{1,2}/\\d{4} \\d{1,2}:\\d{2}:\\d{2}" + FRACTION),
            pattern("d/M/yy H:mm:ss[.SSS]", "\\d{1,2}/\\d{1,2}/\\d{2} \\d{1,2}:\\d{2}:\\d{2}" + FRACTION),
            pattern("M/d/yy H:mm:ss[.SSS]", "\\d{1,2}/\\d{1,2}/\\d{2} \\d{1,2}:\\d{2}:\\d{2}" + FRACTION),
            pattern("d.M.yyyy H:mm:ss[.SSS]", "\\d{1,2}\\.\\d{1,2}\\.\\d{4} \\d{1,2}:\\d{2}:\\d{2}" + FRACTION),
            pattern("d-M-yyyy H:mm:ss[.SSS]", "\\d{1,2}-\\d{1,2}-\\d{4} \\d{1,2}:\\d{2}:\\d{2}" + FRACTION),
            pattern("d-MMM-yyyy H:mm:ss[.SSS]", "\\d{1,2}-[A-Za-z]{3}-\\d{4} \\d{1,2}:\\d{2}:\\d{2}" + FRACTION),
            pattern("d-MMM-yy H:mm:ss[.SSS]", "\\d{1,2}-[A-Za-z]{3}-\\d{2} \\d{1,2}:\\d{2}:\\d{2}" + FRACTION),
            pattern("dd/MMM/yyyy:HH:mm:ss Z", "\\d{2}/[A-Za-z]{3}/\\d{4}:\\d{2}:\\d{2}:\\d{2} [+-]\\d{4}"),
            pattern("MMM d HH:mm:ss", "[A-Za-z]{3} \\d{1,2} \\d{2}:\\d{2}:\\d{2}"),
            pattern("MMM d yyyy HH:mm:ss", "[A-Za-z]{3} \\d{1,2} \\d{4} \\d{2}:\\d{2}:\\d{2}"),
            pattern("EEE MMM d HH:mm:ss yyyy", "[A-Za-z]{3} [A-Za-z]{3} \\d{1,2} \\d{2}:\\d{2}:\\d{2} \\d{4}"),
            pattern("EEE, d MMM yyyy HH:mm:ss Z",
                    "[A-Za-z]{3}, \\d{1,2} [A-Za-z]{3} \\d{4} \\d{2}:\\d{2}:\\d{2} [+-]\\d{4}"),
            new Form(EPOCH_MILLIS, "\\d{13}"),
            new Form(EPOCH_SECONDS, "\\d{10}(\\.\\d{1,9})?"));

    private static final int SHOWN = 5;

    private TimeForms() {
    }

    /// Finds one of the known forms by its name.
    ///
    /// @param name A form's name: its pattern, or one of the epoch names.
    /// @return The form, or empty where there is none of that name.
    public static Optional<Form> named(final String name) {
        return FORMS.stream().filter(form -> form.name().equals(name)).findFirst();
    }

    /// Decides which form a sample's times are written in.
    ///
    /// @param times      The times the sample holds, as the mapping selects them, leaving out records that
    ///                   hold none.
    /// @param receivedMs When the stream was received, or null where that is not known, in which case
    ///                   readings are not narrowed by it.
    /// @param chosen     The form the model chose where it was asked to, or null.
    /// @return The form, or the problem to tell the model.
    public static Resolution resolve(final List<String> times, final Long receivedMs, final String chosen) {
        Objects.requireNonNull(times);
        if (times.isEmpty()) {
            return Resolution.problem("No record of the sample holds a time where \"time\" looks. Point "
                                      + "\"from\" at the field that holds it.");
        }
        final Instant received = receivedMs == null
                ? null
                : Instant.ofEpochMilli(receivedMs);
        // Each form that reads every time, with what it reads them as
        final Map<Form, List<Instant>> all = new LinkedHashMap<>();
        for (final Form form : FORMS) {
            final List<Instant> readings = new ArrayList<>();
            for (final String time : times) {
                final Optional<Instant> reading = read(form, time, received);
                if (reading.isEmpty()) {
                    break;
                }
                readings.add(reading.get());
            }
            // Forms that read every time alike are the same form for this sample, and the first is kept;
            // but not a form with its day and month swapped, which reads alike only because no day in the
            // sample is above 12, and reads the next stream's 03/04 as another date
            if (readings.size() == times.size()
                && (!all.containsValue(readings) || all.keySet().stream().anyMatch(other ->
                    all.get(other).equals(readings) && swapped(other.name()).equals(form.name())))) {
                all.put(form, readings);
            }
        }
        // Where several read them, those that read them plausibly for when the stream was received
        final Map<Form, List<Instant>> readers = new LinkedHashMap<>();
        all.forEach((form, readings) -> {
            if (readings.stream().allMatch(reading -> plausible(reading, received))) {
                readers.put(form, readings);
            }
        });
        if (readers.isEmpty() || all.size() == 1) {
            readers.clear();
            readers.putAll(all);
        }
        if (chosen != null) {
            final Optional<Form> form = readers.keySet().stream()
                    .filter(reader -> reader.name().equals(chosen))
                    .findFirst();
            return form.map(Resolution::of).orElseGet(() -> Resolution.problem("\"" + chosen + "\" is not one "
                    + "of the forms that read every time in the sample" + (readers.isEmpty()
                    ? ". Leave \"pattern\" out."
                    : ": " + names(readers) + ". Choose one of those, or leave \"pattern\" out.")));
        }
        if (readers.size() == 1) {
            return Resolution.of(readers.keySet().iterator().next());
        }
        // Only day-first and month-first are left: the sample cannot tell them apart (no day above 12). The
        // reading nearer to when the stream was received wins where that is clear, since a live log's times
        // lie close to it and a swap moves a date by weeks; otherwise day-first is assumed, as it is for the
        // feeds this is used on
        final Optional<Form> dayOrMonth = dayOrMonth(readers, received);
        if (dayOrMonth.isPresent()) {
            return Resolution.of(dayOrMonth.get());
        }
        if (readers.isEmpty()) {
            final Optional<String> unreadable = unreadable(times, received);
            if (unreadable.isEmpty()) {
                // Each time is read by some form, but no form reads them all
                return Resolution.problem("The sample's times are written in more than one way, such as "
                                          + mixed(times, received) + ", and no time form Stroom knows reads "
                                          + "them all. Point \"from\" at the time itself, written the same way "
                                          + "in every record, or give records that write it differently a kind "
                                          + "of their own, with its own \"time\".");
            }
            return Resolution.problem("None of the time forms Stroom knows reads every time in the sample, "
                                      + "such as \"" + unreadable.get() + "\". Point \"from\" at the "
                                      + "time itself, or, where its date and its time are in separate fields, "
                                      + "join them with concat() and a space.");
        }
        return Resolution.problem("The sample's times can be read more than one way, so say which is right "
                                  + "by adding \"pattern\" to \"time\" with one of: " + readings(times, readers)
                                  + ". Choose by what else the records show (a day over 12, the feed's "
                                  + "country), and do not change the time itself.");
    }

    /// Reads a time in one form, as `stroom:format-date` reads it.
    ///
    /// @param form      The form.
    /// @param time      The time, as the record holds it; spaces are normalised first, as the compiled
    ///                  stylesheet normalises them.
    /// @param reference When the stream was received, for the parts the form leaves out; the present where
    ///                  that is not known.
    /// @return The instant, or empty where the form does not read the time.
    static Optional<Instant> read(final Form form, final String time, final Instant reference) {
        final String value = time.strip().replaceAll("\\s+", " ");
        if (!form.guard().matcher(value).matches()) {
            return Optional.empty();
        }
        try {
            if (EPOCH_MILLIS.equals(form.name())) {
                return Optional.of(Instant.ofEpochMilli(Long.parseLong(value)));
            }
            if (EPOCH_SECONDS.equals(form.name())) {
                return Optional.of(Instant.ofEpochMilli(Math.round(Double.parseDouble(value) * 1000)));
            }
            return Optional.of(parse(form.name(), form.prepared(value), reference == null
                    ? Instant.now()
                    : reference));
        } catch (final RuntimeException e) {
            return Optional.empty();
        }
    }

    // As FormatDate's regular parser: lenient, ignoring case, any offset in the text winning over the zone,
    // and a part the pattern does not read taken from the reference time, a year earlier where that would
    // put the time after it
    private static Instant parse(final String pattern, final String value, final Instant reference) {
        final ZonedDateTime base = reference.atZone(ZoneOffset.UTC);
        final DateTimeFormatterBuilder builder = new DateTimeFormatterBuilder()
                .parseLenient()
                .parseCaseInsensitive()
                .appendPattern(pattern);
        final boolean year = pattern.contains("y") || pattern.contains("u");
        final boolean month = pattern.contains("M") || pattern.contains("L");
        final boolean day = pattern.contains("d");
        if (!year) {
            builder.parseDefaulting(ChronoField.YEAR_OF_ERA, base.get(ChronoField.YEAR_OF_ERA));
        }
        if (!month) {
            builder.parseDefaulting(ChronoField.MONTH_OF_YEAR, base.get(ChronoField.MONTH_OF_YEAR));
        }
        if (!day) {
            builder.parseDefaulting(ChronoField.DAY_OF_MONTH, base.get(ChronoField.DAY_OF_MONTH));
        }
        final DateTimeFormatter formatter = builder.toFormatter(Locale.ENGLISH);
        final TemporalAccessor parsed = formatter.parseBest(value, ZonedDateTime::from, LocalDateTime::from,
                LocalDate::from);
        ZonedDateTime dateTime;
        if (parsed instanceof final ZonedDateTime zoned) {
            dateTime = zoned;
        } else if (parsed instanceof final LocalDateTime local) {
            dateTime = local.atZone(ZoneOffset.UTC);
        } else {
            dateTime = ((LocalDate) parsed).atStartOfDay(ZoneOffset.UTC);
        }
        if (!year && dateTime.isAfter(base)) {
            dateTime = dateTime.minusYears(1);
        }
        return dateTime.toInstant();
    }

    private static boolean plausible(final Instant reading, final Instant received) {
        return received == null
               || (!reading.isAfter(received.plus(NEWEST)) && !reading.isBefore(received.minus(OLDEST)));
    }

    // A time from the sample that no form reads, or the first where each is read by some form
    // The first time no form reads, if any
    private static Optional<String> unreadable(final List<String> times, final Instant received) {
        return times.stream()
                .filter(time -> FORMS.stream().noneMatch(form -> read(form, time, received).isPresent()))
                .findFirst();
    }

    // The first time, and the first after it that none of the forms reading the first one reads, quoted
    private static String mixed(final List<String> times, final Instant received) {
        final String first = times.getFirst();
        final List<Form> readers = FORMS.stream().filter(form -> read(form, first, received).isPresent()).toList();
        final String other = times.stream()
                .filter(time -> readers.stream().noneMatch(form -> read(form, time, received).isPresent()))
                .findFirst()
                .orElse(times.getLast());
        return "\"" + first + "\" and \"" + other + "\"";
    }

    private static String names(final Map<Form, List<Instant>> readers) {
        return String.join(", ", readers.keySet().stream().map(form -> "\"" + form.name() + "\"").toList());
    }

    // Each form, with how it reads the first time the forms disagree on
    private static String readings(final List<String> times, final Map<Form, List<Instant>> readers) {
        int at = 0;
        final List<List<Instant>> all = List.copyOf(readers.values());
        for (int i = 0; i < times.size(); i++) {
            final int index = i;
            if (all.stream().map(readings -> readings.get(index)).distinct().count() > 1) {
                at = i;
                break;
            }
        }
        final int shown = at;
        final List<String> parts = new ArrayList<>();
        readers.forEach((form, readings) -> parts.add("\"" + form.name() + "\" (reads \"" + times.get(shown)
                                                      + "\" as " + readings.get(shown) + ")"));
        return String.join(", ", parts.subList(0, Math.min(SHOWN, parts.size())));
    }

    // Where the forms left are one pattern day-first and the same month-first, the one to settle: the one
    // whose readings lie nearer to when the stream was received, by more than a day on average, or else the
    // day-first one
    private static Optional<Form> dayOrMonth(final Map<Form, List<Instant>> readers, final Instant received) {
        if (readers.size() != 2) {
            return Optional.empty();
        }
        final List<Form> forms = List.copyOf(readers.keySet());
        if (!swapped(forms.get(0).name()).equals(forms.get(1).name())) {
            return Optional.empty();
        }
        if (received != null) {
            final double first = meanDistance(readers.get(forms.get(0)), received);
            final double second = meanDistance(readers.get(forms.get(1)), received);
            if (Math.abs(first - second) > Duration.ofDays(1).toMillis()) {
                return Optional.of(first < second
                        ? forms.get(0)
                        : forms.get(1));
            }
        }
        return forms.stream().filter(TimeForms::dayFirst).findFirst();
    }

    private static double meanDistance(final List<Instant> readings, final Instant received) {
        return readings.stream()
                .mapToLong(reading -> Math.abs(Duration.between(received, reading).toMillis()))
                .average()
                .orElse(0);
    }

    private static boolean dayFirst(final Form form) {
        return form.name().indexOf('d') < form.name().indexOf('M');
    }

    // A pattern with its day and month swapped, as d/M/yyyy for M/d/yyyy
    private static String swapped(final String pattern) {
        return pattern.replace('d', '\u0000').replace('M', 'd').replace('\u0000', 'M');
    }

    private static Form pattern(final String pattern, final String guard) {
        return new Form(pattern, Pattern.compile(guard), Preparation.NONE);
    }

    private static Form colonless(final String pattern, final String guard) {
        return new Form(pattern, Pattern.compile(guard), Preparation.OFFSET_COLON);
    }

    private static Form zoneNamed(final String pattern, final String guard) {
        return new Form(pattern, Pattern.compile(guard), Preparation.ZONE_NAME);
    }


    // --------------------------------------------------------------------------------


    /// One way a time may be written.
    ///
    /// @param name  The Java pattern `format-date` is given, or [#EPOCH_MILLIS] or [#EPOCH_SECONDS].
    /// @param guard What a time in this form looks like, once its spaces are normalised. The compiled
    ///              stylesheet tests it before calling `format-date`, so that a time in some other form marks
    ///              the record unexpected rather than failing the call.
    /// @param preparation What is done to the time before it is read: nothing, its offset's colon taken out
    ///                    (so that one pattern reads `+05:00` and `+0500` alike), or its zone name written as
    ///                    the offset it stands for.
    public record Form(String name, Pattern guard, Preparation preparation) {

        private Form(final String name, final String guard) {
            this(name, Pattern.compile(guard), Preparation.NONE);
        }

        /// What the time is given to `format-date` as, in XPath.
        ///
        /// @param time An XPath expression for the time, its spaces normalised.
        /// @return The expression, prepared as this form prepares it.
        public String xpathPrepared(final String time) {
            return switch (preparation) {
                case NONE -> time;
                case OFFSET_COLON -> "replace(" + time + ", '" + OFFSET_COLON + "', '$1$2')";
                case ZONE_NAME -> {
                    String prepared = time;
                    for (final Map.Entry<String, String> zone : new TreeMap<>(ZONE_OFFSETS).entrySet()) {
                        prepared = "replace(" + prepared + ", ' " + zone.getKey() + "$', ' " + zone.getValue()
                                   + "', 'i')";
                    }
                    yield prepared;
                }
            };
        }

        /// The time as it is given to `format-date`, prepared as [#xpathPrepared] prepares it.
        String prepared(final String value) {
            return switch (preparation) {
                case NONE -> value;
                case OFFSET_COLON -> value.replaceFirst(OFFSET_COLON, "$1$2");
                case ZONE_NAME -> {
                    String prepared = value;
                    for (final Map.Entry<String, String> zone : ZONE_OFFSETS.entrySet()) {
                        prepared = prepared.replaceFirst("(?i) " + zone.getKey() + "$", " " + zone.getValue());
                    }
                    yield prepared;
                }
            };
        }

        /// @return The guard as XPath `matches()` takes it, anchored at both ends.
        public String xpathGuard() {
            return "^" + guard.pattern() + "$";
        }
    }


    // --------------------------------------------------------------------------------


    /// What was decided about a sample's times.
    ///
    /// @param form    The form, or null where there is a problem.
    /// @param problem What to tell the model, or null where a form was found.
    public record Resolution(Form form, String problem) {

        static Resolution of(final Form form) {
            return new Resolution(form, null);
        }

        static Resolution problem(final String problem) {
            return new Resolution(null, problem);
        }
    }


    // --------------------------------------------------------------------------------


    /// What is done to a time before `format-date` reads it.
    public enum Preparation {
        /// Nothing.
        NONE,
        /// The colon of an offset at the end is taken out.
        OFFSET_COLON,
        /// A zone name at the end is written as the offset it stands for.
        ZONE_NAME
    }
}
