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

package stroom.learningflow.scoring;

import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.ScorerParameters;
import stroom.learningflow.transformation.StreamFacts;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import net.sf.saxon.s9api.XdmItem;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmNodeKind;
import net.sf.saxon.s9api.streams.Steps;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/// The gaps scorer: what a translation leaves out or leaves empty, which no other check measures. Each of
/// these is something a model's review missed in runs LF12-10-A and LF12-10-B, and each is cheap to compute
/// from the records and the events made of them.
///
/// - **Fields that reach no event.** Each field the parser read whose values appear in no event, worst first,
///   e.g. "PROTO appears in no event (26 of 26 records)", and past the first eight, the rest by name. A
///   value appears where it is the text of an element or an attribute of the output, or, for a value of
///   several words, where most of its longer words do.
///   Values too short to tell apart, and times, which a translation always rewrites, are not looked for.
/// - **Results no event decides.** A field that seems to state a result (such as `res`, `result` or
///   `outcome`) and holds different values, where no event says whether its action succeeded. The outcomes
///   check ([OutcomesScorer]) is the gate for the failures it recognises; this says where a feed may write
///   its failures in words that check does not know.
/// - **Required elements written empty.** An event-logging `System/Name` or `Device` with nothing in it.
/// - **An environment nothing states.** No record states an environment; a stream may, in its `Environment`
///   header. An event-logging `System/Environment` that holds a value neither the stream nor a record states
///   is invented: run LF12-11's drafts wrote the feed name, `version 2` or `Production` there, because this
///   check said of an empty one "give it a value". An empty one is said only where the stream does name an
///   environment.
/// - **Records written as marked Unknowns**, and their kinds.
///
/// Where no record boundary is settled and the whole document is read as one record, the events are counted
/// rather than the records, which said "3 of 1 records" in run LF12-11, and each field's values are all looked
/// for, not only the first.
///
/// Only the last is scored, as one less the share of records written that way, so that a translation with
/// placeholders never shows 1.0. The rest are heuristics: they are said, as warnings, for the approver and the
/// reviewer to weigh, and never lower the score or refuse a translation.
public final class GapsScorer implements Scorer {

    private static final ElementId GAPS = new ElementId("Gaps");
    /// The most fields listed as reaching no event, each with how many records hold it; the rest are named
    /// on one line.
    private static final int MOST_FIELDS = 8;
    /// The most fields named on that line; any beyond are counted, so that a record of hundreds of fields
    /// cannot make the line unreadable.
    private static final int MOST_NAMED = 40;
    /// Values shorter than this are not looked for: "0", "-" or "ok" appear somewhere in most outputs.
    private static final int SHORTEST = 3;
    /// A word of a value of several words counts only from this length.
    private static final int SHORTEST_WORD = 4;
    /// The most records whose fields are looked for in the output: enough to show which fields never reach
    /// an event, few enough that a long stream costs little.
    private static final int MOST_RECORDS = 200;
    /// The most values of a result field that a finding names.
    private static final int MOST_VALUES = 4;
    /// Where an event says whether its action succeeded.
    private static final String DECIDED = "descendant::*[local-name() = 'Outcome']/*[local-name() = 'Success']";
    /// A value that is a time, which a translation rewrites rather than copies.
    private static final Pattern TIME = Pattern.compile(
            "(?i).*\\d{1,2}:\\d{2}.*|\\d{10}(\\.\\d+)?|\\d{13}|\\d{4}-\\d{2}-\\d{2}.*");
    /// The field name within a leaf's path: a `name` or `key` attribute, an attribute's own name, or the
    /// element holding the text.
    private static final Pattern NAMED = Pattern.compile("\\[@(?:name|key)='([^']*)']");
    /// Where an event-logging event keeps what every event must name: a system, its environment, a device.
    private static final List<String> REQUIRED = List.of(
            "*[local-name() = 'EventSource']/*[local-name() = 'System']/*[local-name() = 'Name']",
            "*[local-name() = 'EventSource']/*[local-name() = 'Device']");
    private static final List<String> REQUIRED_NAMES = List.of("System/Name", "Device");
    /// Where an event-logging event keeps its system's environment.
    private static final String ENVIRONMENT =
            "*[local-name() = 'EventSource']/*[local-name() = 'System']/*[local-name() = 'Environment']";
    /// The stream's header that states its environment, which `stroom:meta` reads.
    private static final String ENVIRONMENT_HEADER = "Environment";
    /// How a translation reads the stream's environment.
    private static final String READ_ENVIRONMENT = "stroom:meta('" + ENVIRONMENT_HEADER + "')";

    @Override
    public Check type() {
        return Check.GAPS;
    }

    @Override
    public Optional<Score> score(final ScorerParameters parameters,
                                 final Attempted step,
                                 final TargetSchema target) {
        if (step.parser()) {
            return Optional.empty();
        }
        final Optional<OutputRecords> output = OutputRecords.parse(step.result().output());
        final Optional<OutputRecords> input = OutputRecords.parse(step.input());
        if (output.isEmpty() || input.isEmpty()) {
            return Optional.empty();
        }
        final List<XdmNode> records = step.boundary() == null
                ? input.get().records()
                : input.get().recordsBy(step.boundary());
        final List<XdmNode> events = output.get().records();
        if (records.isEmpty()) {
            return Optional.empty();
        }
        // With no boundary settled, a document is read as one record, so a count of records says nothing; the
        // events are counted instead
        final boolean whole = step.boundary() == null && records.size() == 1 && events.size() > 1;
        final List<StoredError> said = new ArrayList<>();
        final double placeholders = placeholders(output.get(), events, whole
                ? events.size()
                : records.size(), whole
                ? "events"
                : "records", said);
        final List<Map<String, List<String>>> fields = records.stream()
                .limit(MOST_RECORDS)
                .map(record -> everyValue(Leaves.fields(record.toString())))
                .toList();
        final boolean eventLogging = TargetSchema.isEventLoggingOrNone(target);
        final boolean decided = eventLogging
                                && events.stream().anyMatch(event -> output.get().holds(event, DECIDED));
        notKept(fields, new Written(written(output.get().root())), decided, whole, said);
        if (eventLogging) {
            if (!decided) {
                undecided(fields, said);
            }
            empty(output.get(), events, said);
            environment(output.get(), events, fields, step.facts(), said);
        }
        return Optional.of(new Score(type(), Math.max(0.0, 1.0 - placeholders), said));
    }

    /// Counts the events written as marked Unknowns, says how many and of which kinds, and returns their share
    /// of the records, or of the events where the records cannot be counted.
    private static double placeholders(final OutputRecords output,
                                       final List<XdmNode> events,
                                       final int records,
                                       final String counted,
                                       final List<StoredError> said) {
        final List<XdmNode> admitted = events.stream()
                .filter(event -> Admission.admits(output, event))
                .toList();
        if (admitted.isEmpty()) {
            return 0.0;
        }
        final Set<String> kinds = new TreeSet<>();
        for (final XdmNode event : admitted) {
            final String kind = output.evaluate(event,
                    "string((*[local-name() = 'EventDetail']/*[local-name() = 'TypeId'])[1])").toString().strip();
            if (!kind.isEmpty()) {
                kinds.add(kind);
            }
        }
        said.add(new StoredError(Severity.WARNING, null, GAPS, admitted.size() + " of " + records + " "
                + counted + " are written as marked Unknowns" + (kinds.isEmpty()
                ? ""
                : ", of the kinds " + String.join(", ", kinds))
                + ": each is a placeholder, not a translation."));
        return Math.min(1.0, (double) admitted.size() / records);
    }

    /// Says which fields the parser read have values that reach no event, the field reaching none in the
    /// most records first. A field that states a result is not looked for where the events say whether
    /// their actions succeeded: its value has become `Success`, not been copied. A record that holds a field
    /// more than once keeps it where any of its values reaches an event.
    private static void notKept(final List<Map<String, List<String>>> records,
                                final Written written,
                                final boolean decided,
                                final boolean whole,
                                final List<StoredError> said) {
        final Map<String, int[]> byField = new LinkedHashMap<>();
        for (final Map<String, List<String>> record : records) {
            record.forEach((field, values) -> {
                final List<String> sought = values.stream().filter(GapsScorer::sought).toList();
                if (!sought.isEmpty() && !(decided && StatedFailures.isResult(field))) {
                    final int[] counts = byField.computeIfAbsent(field, ignored -> new int[2]);
                    counts[0]++;
                    if (sought.stream().anyMatch(written::keeps)) {
                        counts[1]++;
                    }
                }
            });
        }
        final List<Map.Entry<String, int[]>> lost = byField.entrySet().stream()
                .filter(entry -> entry.getValue()[1] == 0)
                .sorted(Comparator.comparingInt((Map.Entry<String, int[]> entry) -> entry.getValue()[0]).reversed())
                .toList();
        for (int i = 0; i < Math.min(MOST_FIELDS, lost.size()); i++) {
            final Map.Entry<String, int[]> field = lost.get(i);
            final String held = whole
                    ? ""
                    : " (" + field.getValue()[0] + " of " + records.size() + " records hold it)";
            said.add(new StoredError(Severity.WARNING, null, GAPS, "The field " + field.getKey() + " appears in no "
                    + "event" + held + ". Where it has no element of its own, keep it in a Data element."));
        }
        if (lost.size() > MOST_FIELDS) {
            // The rest are named, not only counted: run LF12-11's NETFILTER drafts showed TOS and PREC and
            // hid GATEWAY, GID and MARK behind "7 more fields appear in no event"
            final List<String> rest = lost.subList(MOST_FIELDS, lost.size()).stream()
                    .map(Map.Entry::getKey)
                    .toList();
            final int named = Math.min(rest.size(), MOST_NAMED);
            said.add(new StoredError(Severity.WARNING, null, GAPS, "Also in no event: "
                    + String.join(", ", rest.subList(0, named)) + (rest.size() > named
                    ? ", and " + (rest.size() - named) + " more"
                    : "") + "."));
        }
    }

    /// Says which fields that seem to state a result hold different values, where no event says whether its
    /// action succeeded.
    private static void undecided(final List<Map<String, List<String>>> records, final List<StoredError> said) {
        final Map<String, Set<String>> byField = new LinkedHashMap<>();
        for (final Map<String, List<String>> record : records) {
            record.forEach((field, values) -> {
                if (StatedFailures.isResult(field)) {
                    for (final String value : values) {
                        final String unquoted = value == null
                                ? ""
                                : StatedFailures.unquoted(value);
                        if (!unquoted.isEmpty()) {
                            byField.computeIfAbsent(field, ignored -> new TreeSet<>()).add(unquoted);
                        }
                    }
                }
            });
        }
        byField.forEach((field, values) -> {
            if (values.size() >= 2) {
                final String named = values.stream().limit(MOST_VALUES).collect(Collectors.joining(", "))
                                     + (values.size() > MOST_VALUES
                        ? ", …"
                        : "");
                said.add(new StoredError(Severity.WARNING, null, GAPS, "The field " + field + " holds "
                        + values.size() + " different values (" + named + "), but no event says whether its "
                        + "action succeeded. Where " + field + " says the action failed, write "
                        + "<Success>false</Success> in the event's Outcome."));
            }
        });
    }

    /// Says which required elements are written empty, and in how many events.
    private static void empty(final OutputRecords output,
                              final List<XdmNode> events,
                              final List<StoredError> said) {
        for (int i = 0; i < REQUIRED.size(); i++) {
            final String xpath = REQUIRED.get(i) + "[not(*) and normalize-space(.) = '']";
            final long count = events.stream().filter(event -> output.holds(event, xpath)).count();
            if (count > 0) {
                said.add(new StoredError(Severity.WARNING, null, GAPS, REQUIRED_NAMES.get(i) + " is empty in "
                        + count + " of " + events.size() + " events: give it a value."));
            }
        }
    }

    /// Says where the events' environment is not the one the stream states: a value written that neither the
    /// stream nor a record states, which is invented, or an empty one where the stream names an environment.
    /// Where the stream names none and no record holds one, an empty environment is right and nothing is said.
    private static void environment(final OutputRecords output,
                                    final List<XdmNode> events,
                                    final List<Map<String, List<String>>> records,
                                    final StreamFacts facts,
                                    final List<StoredError> said) {
        final String header = facts == null
                ? null
                : facts.attribute(ENVIRONMENT_HEADER);
        final String stated = header == null || header.isBlank()
                ? null
                : header.strip();
        int empty = 0;
        final Map<String, Integer> written = new LinkedHashMap<>();
        for (final XdmNode event : events) {
            if (output.holds(event, ENVIRONMENT)) {
                final String value = output.evaluate(event, "normalize-space(" + ENVIRONMENT + "[1])")
                        .toString();
                if (value.isEmpty()) {
                    empty++;
                } else {
                    written.merge(value, 1, Integer::sum);
                }
            }
        }
        if (stated != null && empty > 0) {
            said.add(new StoredError(Severity.WARNING, null, GAPS, "System/Environment is empty in " + empty
                    + " of " + events.size() + " events, but this stream's environment is \"" + stated
                    + "\": read it with " + READ_ENVIRONMENT + "."));
        }
        written.forEach((value, count) -> {
            if (!value.equalsIgnoreCase(stated == null
                    ? ""
                    : stated) && !held(records, value)) {
                said.add(new StoredError(Severity.WARNING, null, GAPS, "System/Environment is \"" + value
                        + "\" in " + count + " of " + events.size() + " events, which neither the stream nor a "
                        + "record states. Read it with " + READ_ENVIRONMENT + (stated == null
                        ? ", which is empty for this stream, and leave it empty where the stream names none: "
                          + "never the feed name, a version or a guess."
                        : ", which is \"" + stated + "\" for this stream.")));
            }
        });
    }

    /// Whether any record holds a value, whole.
    private static boolean held(final List<Map<String, List<String>>> records, final String value) {
        return records.stream()
                .flatMap(record -> record.values().stream())
                .flatMap(List::stream)
                .anyMatch(held -> held != null && held.strip().equalsIgnoreCase(value));
    }

    /// Every text and attribute value of the output, normalised, a line each, for looking values up in.
    private static String written(final XdmNode root) {
        final StringBuilder written = new StringBuilder("\n");
        for (final XdmItem item : root.select(Steps.descendant().then(Steps.attribute())).toList()) {
            written.append(normal(item.getStringValue())).append('\n');
        }
        for (final XdmItem item : root.select(Steps.descendant()
                .where(node -> node.getNodeKind() == XdmNodeKind.TEXT)).toList()) {
            written.append(normal(item.getStringValue())).append('\n');
        }
        return written.toString();
    }

    /// Whether a value is worth looking for: long enough to tell apart, and not a time.
    static boolean sought(final String value) {
        if (value == null) {
            return false;
        }
        final String stripped = value.strip();
        return stripped.length() >= SHORTEST && !TIME.matcher(stripped).matches();
    }

    /// A record's fields by name rather than path: the name a `name` or `key` attribute gives it, or else the
    /// element or attribute holding the value. Where two fields share a name the first is kept.
    ///
    /// @param fields Each leaf's path and value.
    /// @return Each name's first value.
    static Map<String, String> named(final Map<String, String> fields) {
        final Map<String, String> named = new LinkedHashMap<>();
        fields.forEach((path, value) -> named.putIfAbsent(nameOf(path), value));
        return named;
    }

    /// A record's fields by name rather than path, as [#named] gives them, with every value of a name that
    /// several fields share, in order: a document read as one record holds each field once for every item in
    /// it, and run LF12-11's check, which kept only the first, never saw the one `failure` among
    /// RECORDS_JSON's logins.
    ///
    /// @param fields Each leaf's path and value.
    /// @return Each name's values.
    static Map<String, List<String>> everyValue(final Map<String, String> fields) {
        final Map<String, List<String>> named = new LinkedHashMap<>();
        fields.forEach((path, value) -> named.computeIfAbsent(nameOf(path), ignored -> new ArrayList<>())
                .add(value));
        return named;
    }

    /// The name of the field at a leaf's path, e.g. `action` for `records/record/data[@name='action']/@value`.
    static String nameOf(final String path) {
        String name = null;
        final Matcher matcher = NAMED.matcher(path);
        while (matcher.find()) {
            name = matcher.group(1);
        }
        if (name != null) {
            return name;
        }
        final String[] steps = path.split("/");
        for (int i = steps.length - 1; i >= 0; i--) {
            final String step = steps[i].replaceAll("\\[.*]", "");
            if (!step.isEmpty() && !step.equals("text()")) {
                return step.startsWith("@")
                        ? step.substring(1)
                        : step;
            }
        }
        return path;
    }

    private static String normal(final String value) {
        return value == null
                ? ""
                : value.strip().replace('\n', ' ').toLowerCase(Locale.ROOT);
    }


    // --------------------------------------------------------------------------------


    /// What the output wrote, every value a line, with what has been looked up in it so far.
    static final class Written {

        private final String text;
        private final Map<String, Boolean> looked = new HashMap<>();

        /// @param text Every value of the output, normalised, a line each, with a line break first.
        Written(final String text) {
            this.text = text;
        }

        /// Whether a record's value reaches the output: whole, as a value of its own or within one, or, for a
        /// value of several words, at least half its longer words.
        ///
        /// @param value The value.
        /// @return Whether it does.
        boolean keeps(final String value) {
            return looked.computeIfAbsent(normal(value), this::find);
        }

        private boolean find(final String normal) {
            if (text.contains(normal)) {
                return true;
            }
            final List<String> words = new ArrayList<>();
            for (final String word : normal.split("[^\\p{L}\\p{N}_.@-]+")) {
                if (word.length() >= SHORTEST_WORD) {
                    words.add(word);
                }
            }
            if (words.size() < 2) {
                return false;
            }
            final long found = words.stream().filter(text::contains).count();
            return found * 2 >= words.size();
        }
    }
}
