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

import stroom.learningflow.mapping.Mapping.InputKind;
import stroom.learningflow.mapping.Mapping.Kind;
import stroom.learningflow.mapping.Mapping.Slot;
import stroom.learningflow.mapping.Mapping.Table;
import stroom.learningflow.mapping.MappingExpressions.Reading;
import stroom.learningflow.mapping.MappingExpressions.Use;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.util.shared.NullSafe;

import net.sf.saxon.s9api.Axis;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmNodeKind;
import net.sf.saxon.s9api.XdmValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Checks that a mapping read without problems can be compiled and means something: its XPath keeps to the
/// language's rules, its names refer to what it declares, its event's paths are in the target schema with
/// every required child written, and every value it reads finds something in the sample.
///
/// The last check runs the mapping's values over the sample's records, with Stroom's own functions
/// stood in for by ones that return their first argument. A value that is empty for every record of the
/// sample is a path that matches nothing: a misspelt field, or a guess at a field the sample does not have.
/// A guess is refused even where it might be right, because a mapping should say only what the sample
/// shows, and a field the sample does not show is exactly what nobody can check.
public final class MappingValidator {

    /// The record pattern: a plain path of element names, or `*`, with no predicate or function.
    private static final Pattern RECORD = Pattern.compile(
            "/?(\\*|[A-Za-z_][\\w.-]*(:[A-Za-z_][\\w.-]*)?)(/(\\*|[A-Za-z_][\\w.-]*(:[A-Za-z_][\\w.-]*)?))*");
    /// Added where a slot of remaining fields is written where text may not be.
    private static final String REMAINING_HINT = " {\"remaining\": …} joins the fields its event does not write "
            + "into one text, as name=value pairs; write it into an element that holds text, e.g. "
            + "\"EventDetail/Description\". Its value names the record's elements that hold the fields, not an "
            + "element of the event: \"*\" lists them all.";
    /// Which form of `remaining` fits which input.
    private static final String REMAINING_FORMS = "Write {\"remaining\": \"*\"}, which lists every field of "
            + "the record at any depth: for Data Splitter and JSON, those named with @name or @key (nested keys "
            + "joined as client.ip); for XML, each element and attribute that holds text (session/client/@ip as "
            + "session.client.ip).";
    /// An offset or a zone a time form reads: `+05:00`, `-0130`, `+05`, `Z` or a zone name that means one zone.
    private static final String OFFSET = "(?<offset>Z(?![\\p{L}\\d])|[+-]\\d{2}:?\\d{2}(?![\\d:])"
                                         // Hours alone only where nothing follows but punctuation: "-12 bytes"
                                         // is a number in another field, not an offset
                                         + "|[+-]\\d{2}(?=$|[^\\d:\\s\\p{L}])|"
                                         // Upper case only: a zone name a record writes after its time is in
                                         // capitals, where "est" or "pst" in another field's text is a word
                                         + "(?:UTC|GMT|EST|EDT|MST|MDT|PST|PDT)(?![\\p{L}\\d]))";
    /// An offset at the end of a time.
    private static final Pattern OFFSET_AT_END = Pattern.compile(OFFSET + "$");
    /// What `remaining` takes: one element name, or `*` for every field.
    private static final Pattern NAME = Pattern.compile("\\*|[A-Za-z_][\\w.-]*");
    /// The most concrete paths one path with chosen steps is checked as.
    private static final int MOST_EXPANSIONS = 50;
    /// The fewest records of the sample at which a table that reads a different value in every one of them
    /// is taken to be reading free text. Below this, a sample may simply hold each code once.
    private static final int FEWEST_FOR_FREE_TEXT = 10;
    /// Keeps the parts of a pointer apart in a key, since a path holds '/'.
    private static final String SEPARATOR = "\u0001";
    /// The owner of the mapping's own time, where a kind's time is owned by the kind's index.
    private static final int MAPPING_TIME = -1;

    private MappingValidator() {
    }

    /// Validates a mapping.
    ///
    /// @param mapping   The mapping, as [MappingReader] read it.
    /// @param profile   The target schema's profile.
    /// @param allowList The functions a learned translation may call.
    /// @param sample    The sample's records, one XML document each, as the transform is given them; empty
    ///                  to leave out the check against the sample.
    /// @return Every problem found; empty where the mapping may be compiled.
    public static List<MappingProblem> validate(final Mapping mapping,
                                                final TargetProfile profile,
                                                final AiXsltAllowList allowList,
                                                final List<String> sample) {
        return validate(mapping, profile, allowList, sample, null);
    }

    /// Validates a mapping, knowing when the sample's stream was received, which narrows how its times may
    /// be read ([TimeForms]).
    ///
    /// @param mapping    The mapping, as [MappingReader] read it.
    /// @param profile    The target schema's profile.
    /// @param allowList  The functions a learned translation may call.
    /// @param sample     The sample's records, one XML document each, as the transform is given them; empty
    ///                   to leave out the check against the sample.
    /// @param receivedMs When the sample's stream was received, or null where that is not known.
    /// @return Every problem found; empty where the mapping may be compiled.
    public static List<MappingProblem> validate(final Mapping mapping,
                                                final TargetProfile profile,
                                                final AiXsltAllowList allowList,
                                                final List<String> sample,
                                                final Long receivedMs) {
        return validate(mapping, profile, allowList, sample, receivedMs, null);
    }

    /// Validates a mapping that replaces another, keeping the kinds the other learned.
    ///
    /// @param mapping    The mapping, as [MappingReader] read it.
    /// @param profile    The target schema's profile.
    /// @param allowList  The functions a learned translation may call.
    /// @param sample     The sample's records, one XML document each, as the transform is given them; empty
    ///                   to leave out the check against the sample.
    /// @param receivedMs When the sample's stream was received, or null where that is not known.
    /// @param replaced   The mapping this one replaces, or null. A kind kept unchanged from it (its test, its
    ///                   event, every value they read, and every table they read with each row it had still
    ///                   there and meaning the same; rows may be added) was learned from records of an earlier
    ///                   stream, so neither it nor what only it reads needs a record in this sample: a
    ///                   relearning must keep what already worked, and is refused for a kind no longer seen no
    ///                   more than for a table row no longer seen. A kind whose records an earlier kind takes
    ///                   is reported, unless both are kept in the order they had.
    /// @return Every problem found; empty where the mapping may be compiled.
    public static List<MappingProblem> validate(final Mapping mapping,
                                                final TargetProfile profile,
                                                final AiXsltAllowList allowList,
                                                final List<String> sample,
                                                final Long receivedMs,
                                                final Mapping replaced) {
        final List<MappingProblem> problems = new ArrayList<>();
        final String namespace = mapping.input().namespace();
        final Set<String> used = new LinkedHashSet<>();
        if (!RECORD.matcher(mapping.record()).matches()) {
            problems.add(new MappingProblem(MappingProblem.pointer("record"), "\"record\" names the element that "
                    + "is one record, as a plain path of element names or *, e.g. \"record\" or \"batch/*\": no "
                    + "predicates or functions. Which records become events is said by kinds."));
        }

        // Values, each of which may refer only to the values before it, because each becomes a variable in
        // the order written
        final Set<String> declared = new LinkedHashSet<>();
        mapping.values().forEach((name, expression) -> {
            final String at = MappingProblem.pointer("values", name);
            final Reading reading = MappingExpressions.read(expression, namespace, Use.VALUE, allowList);
            reading.problems().forEach(problem -> problems.add(new MappingProblem(at, problem)));
            for (final String variable : reading.variables()) {
                used.add(variable);
                if (!declared.contains(variable)) {
                    problems.add(new MappingProblem(at, referenceProblem(variable, mapping, true)));
                }
            }
            declared.add(name);
        });

        // Tables, which read values
        mapping.tables().forEach((name, table) -> {
            final String at = MappingProblem.pointer("tables", name, "from");
            final Reading reading = MappingExpressions.read(table.from(), namespace, Use.VALUE, allowList);
            reading.problems().forEach(problem -> problems.add(new MappingProblem(at, problem)));
            for (final String variable : reading.variables()) {
                used.add(variable);
                if (!mapping.values().containsKey(variable)) {
                    problems.add(new MappingProblem(at, referenceProblem(variable, mapping, false)));
                }
            }
        });

        // The times, the mapping's and each kind's, which may select and join, and nothing else
        if (mapping.time() != null) {
            time(mapping.time(), mapping, profile, allowList, used, problems, "time");
        }
        for (int i = 0; i < mapping.kinds().size(); i++) {
            final Mapping.Time time = mapping.kinds().get(i).time();
            if (time != null) {
                time(time, mapping, profile, allowList, used, problems, "kinds", String.valueOf(i), "time");
            }
        }

        // The event: each path in the schema, each expression keeping to the rules and naming what exists,
        // for the part every kind shares and for each kind's own
        slots(mapping.event(), filledByTime(mapping, null), mapping, profile, allowList, used, problems,
                MappingReader.OUTPUT);
        for (int i = 0; i < mapping.kinds().size(); i++) {
            final Kind kind = mapping.kinds().get(i);
            final String at = MappingProblem.pointer("kinds", String.valueOf(i), "when");
            final Reading reading = MappingExpressions.read(kind.when(), namespace, Use.TEST, allowList);
            reading.problems().forEach(problem -> problems.add(new MappingProblem(at, problem)));
            for (final String variable : reading.variables()) {
                used.add(variable);
                if (!mapping.values().containsKey(variable) && !mapping.tables().containsKey(variable)) {
                    problems.add(new MappingProblem(at, referenceProblem(variable, mapping, false)));
                }
            }
            slots(kind.event(), filledByTime(mapping, kind), mapping, profile, allowList, used, problems,
                    "kinds", String.valueOf(i), MappingReader.OUTPUT);
        }
        for (final String table : mapping.tables().keySet()) {
            if (!used.contains(table)) {
                problems.add(new MappingProblem(MappingProblem.pointer("tables", table), "The table is not used. "
                        + "Use it in the event as $" + table + ", or leave it out."));
            }
        }
        required(mapping, profile, problems);
        if (problems.isEmpty() && !sample.isEmpty()) {
            problems.addAll(againstSample(mapping, sample, receivedMs, replaced));
            if (problems.isEmpty()) {
                problems.addAll(HiddenDecisions.find(mapping, profile, sample));
            }
            if (problems.isEmpty()) {
                problems.addAll(UndecidedOutcomes.find(mapping, profile, sample));
            }
        }
        return problems;
    }

    /// Settles how a valid mapping's times are written, from its sample, for the compiler.
    ///
    /// @param mapping    A mapping that has passed [#validate] against the same sample.
    /// @param sample     The sample's records, one XML document each.
    /// @param receivedMs When the sample's stream was received, or null where that is not known.
    /// @return The mapping with its time's form settled; the mapping as it was where it has no time.
    /// @throws IllegalStateException Where the form cannot be settled, which [#validate] would have refused.
    public static Mapping settled(final Mapping mapping, final List<String> sample, final Long receivedMs) {
        if (!mapping.hasTime()) {
            return mapping;
        }
        final MappingProbe probe = new MappingProbe(mapping);
        // Each time's values, keyed by its owner: MAPPING_TIME for the mapping's, or the index of its kind
        final Map<Integer, List<String>> times = new HashMap<>();
        for (final String document : sample) {
            for (final XdmNode record : probe.records(document)) {
                final MappingProbe.Read read = probe.read(record);
                if (!probe.eventOf(read.kind()).isEmpty()) {
                    final Kind kind = kindOf(mapping, read.kind());
                    probe.evaluate(mapping.timeOf(kind).from(), record, read.bound())
                            .map(MappingProbe::string)
                            .map(String::strip)
                            .filter(time -> !time.isEmpty())
                            .ifPresent(time -> times.computeIfAbsent(timeOwner(kind, read.kind()),
                                    ignored -> new ArrayList<>()).add(time));
                }
            }
        }
        final List<Kind> kinds = new ArrayList<>();
        for (int i = 0; i < mapping.kinds().size(); i++) {
            final Kind kind = mapping.kinds().get(i);
            kinds.add(kind.time() == null
                    ? kind
                    : kind.withTime(settle(kind.time(), times.getOrDefault(i, List.of()), receivedMs)));
        }
        final Mapping.Time time = mapping.time() == null
                ? null
                // A mapping's time that every kind replaces with its own reads no record, and is never written
                : times.containsKey(MAPPING_TIME)
                        ? settle(mapping.time(), times.get(MAPPING_TIME), receivedMs)
                        : mapping.time();
        return mapping.withKinds(kinds).withTime(time);
    }

    private static Mapping.Time settle(final Mapping.Time time, final List<String> times, final Long receivedMs) {
        final TimeForms.Resolution resolution = TimeForms.resolve(times, receivedMs, time.pattern());
        if (resolution.form() == null) {
            throw new IllegalStateException("The time's form cannot be settled: " + resolution.problem());
        }
        return time.withPattern(resolution.form().name());
    }

    // The kind a record is of, or null where the mapping has no kinds or the record is of none
    private static Kind kindOf(final Mapping mapping, final int kind) {
        return kind >= 0 && kind < mapping.kinds().size()
                ? mapping.kinds().get(kind)
                : null;
    }

    // Whose time a record of a kind is read with: the kind's index where it has its own, else MAPPING_TIME
    private static int timeOwner(final Kind kind, final int index) {
        return kind != null && kind.time() != null
                ? index
                : MAPPING_TIME;
    }

    // Where the time is in a JSON pointer: "time", or "kinds/i/time"
    private static String[] timePointer(final int owner, final String... below) {
        final String[] where = owner == MAPPING_TIME
                ? new String[]{"time"}
                : new String[]{"kinds", String.valueOf(owner), "time"};
        final String[] parts = Arrays.copyOf(where, where.length + below.length);
        System.arraycopy(below, 0, parts, where.length, below.length);
        return parts;
    }

    /// Checks one time, the mapping's or a kind's: the element it fills, and its expression, which may select
    /// and join, and nothing else.
    private static void time(final Mapping.Time time,
                             final Mapping mapping,
                             final TargetProfile profile,
                             final AiXsltAllowList allowList,
                             final Set<String> used,
                             final List<MappingProblem> problems,
                             final String... where) {
        final String[] fromParts = Arrays.copyOf(where, where.length + 1);
        fromParts[where.length] = "from";
        final String at = MappingProblem.pointer(fromParts);
        timeTarget(time, profile, where).ifPresent(problems::add);
        final Reading reading = MappingExpressions.read(time.from(), mapping.input().namespace(), Use.TIME,
                allowList);
        reading.problems().forEach(problem -> problems.add(new MappingProblem(at, problem)));
        for (final String variable : reading.variables()) {
            used.add(variable);
            if (!mapping.values().containsKey(variable)) {
                problems.add(new MappingProblem(at, referenceProblem(variable, mapping, false)));
            }
        }
    }

    // The paths a time fills in an object of event paths: for a kind's, its time's; for the part every kind
    // shares, every time's, since it is written for every kind
    private static Set<String> filledByTime(final Mapping mapping, final Kind kind) {
        final Set<String> filled = new LinkedHashSet<>();
        if (kind != null) {
            NullSafe.consume(mapping.timeOf(kind), time -> filled.add(time.path()));
            return filled;
        }
        NullSafe.consume(mapping.time(), time -> filled.add(time.path()));
        mapping.kinds().forEach(each -> NullSafe.consume(each.time(), time -> filled.add(time.path())));
        return filled;
    }

    /// Checks one object of event paths: each path in the schema, each expression keeping to the rules and
    /// naming what exists.
    private static void slots(final Map<String, Slot> slots,
                              final Set<String> filled,
                              final Mapping mapping,
                              final TargetProfile profile,
                              final AiXsltAllowList allowList,
                              final Set<String> used,
                              final List<MappingProblem> problems,
                              final String... where) {
        final String namespace = mapping.input().namespace();
        slots.forEach((path, slot) -> {
            final String[] parts = Arrays.copyOf(where, where.length + 1);
            parts[where.length] = path;
            final String at = MappingProblem.pointer(parts);
            // A slot of remaining fields is text too: "data" names the record's fields, not the element written
            final Function<String, Optional<String>> check = slot.isRemaining()
                    ? expanded -> profile.problem(expanded).map(problem -> problem + REMAINING_HINT)
                    : profile::problem;
            check.apply(path).ifPresent(problem -> problems.add(new MappingProblem(at, problem)));
            if (filled.contains(path)) {
                problems.add(new MappingProblem(at, "\"time\" fills " + path + ". Leave this path out."));
            } else if (filled.isEmpty() && (path.equals(Mapping.TIME_PATH)
                                                  || profile.isDateTime(path.substring(path.lastIndexOf('/') + 1)))) {
                problems.add(new MappingProblem(at, "Do not write the time here. Say which field holds it, "
                        + "exactly as written, in \"time\", e.g. \"time\": {\"from\": "
                        + "\"data[@name='time']/@value\"" + (path.equals(Mapping.TIME_PATH)
                        ? ""
                        : ", \"to\": \"" + path + "\"") + "}: Stroom works out how it is written, its year and "
                        + "its time zone, and fills " + path + "."));
            }
            for (final String step : path.split("/")) {
                if (TargetProfile.isChosen(step)) {
                    chosen(step, path, mapping, profile, at, problems);
                    used.add(step.substring(2, step.length() - 1));
                }
            }
            // The steps below an element a table chooses are checked once for each element it can give
            for (final String expanded : expanded(path, mapping)) {
                if (!expanded.equals(path)) {
                    check.apply(expanded).ifPresent(problem -> problems.add(new MappingProblem(at,
                            "Where the table gives " + expanded + ": " + problem)));
                }
            }
            if (slot.isRemaining() && !NAME.matcher(slot.remaining()).matches()) {
                problems.add(new MappingProblem(at, "\"remaining\" names the element whose fields are listed, "
                        + "e.g. \"data\", or is \"*\" for every field: one element name or *, with no path, "
                        + "predicate or function."));
            }
            if (!slot.isRemaining()) {
                final Reading reading = MappingExpressions.read(slot.expression(), namespace, Use.VALUE, allowList);
                reading.problems().forEach(problem -> problems.add(new MappingProblem(at, problem)));
                for (final String variable : reading.variables()) {
                    used.add(variable);
                    if (!mapping.values().containsKey(variable) && !mapping.tables().containsKey(variable)) {
                        problems.add(new MappingProblem(at, referenceProblem(variable, mapping, false)));
                    }
                }
            }
        });
    }

    /// Checks an element chosen by a table: the table exists, and every value it can give is an element the
    /// schema allows there.
    private static void chosen(final String step,
                               final String path,
                               final Mapping mapping,
                               final TargetProfile profile,
                               final String at,
                               final List<MappingProblem> problems) {
        final String name = step.substring(2, step.length() - 1);
        final Table table = mapping.tables().get(name);
        if (table == null) {
            problems.add(new MappingProblem(at, "{$" + name + "} chooses an element with a table, but there is "
                    + "no table called \"" + name + "\"."));
            return;
        }
        final String parent = parentOf(path, step);
        if (parent == null) {
            return;
        }
        final List<String> allowed = profile.childOrder(parent);
        for (final String element : table.rows().values()) {
            if (!allowed.contains(element)) {
                problems.add(new MappingProblem(MappingProblem.pointer("tables", name), "The table gives \""
                        + element + "\", which " + parent + " may not hold. It may hold "
                        + String.join(", ", allowed) + "."));
            }
        }
    }

    /// The concrete paths a path stands for: each `{$table}` step replaced by each element the table can give.
    ///
    /// @return The paths; the path itself where it chooses nothing, or where a table it names is missing.
    private static List<String> expanded(final String path, final Mapping mapping) {
        List<String> paths = List.of("");
        for (final String step : path.split("/", -1)) {
            final List<String> options;
            if (TargetProfile.isChosen(step)) {
                final Table table = mapping.tables().get(step.substring(2, step.length() - 1));
                if (table == null) {
                    return List.of(path);
                }
                options = List.copyOf(new LinkedHashSet<>(table.rows().values()));
            } else {
                options = List.of(step);
            }
            final List<String> next = new ArrayList<>();
            for (final String prefix : paths) {
                for (final String option : options) {
                    next.add(prefix.isEmpty()
                            ? option
                            : prefix + "/" + option);
                }
            }
            paths = next.size() > MOST_EXPANSIONS
                    ? next.subList(0, MOST_EXPANSIONS)
                    : next;
        }
        return paths;
    }

    /// @return The element above a chosen step, or null where the path names none.
    private static String parentOf(final String path, final String step) {
        final String before = path.substring(0, path.indexOf(step));
        final String[] steps = before.split("/");
        for (int i = steps.length - 1; i >= 0; i--) {
            if (!steps[i].isEmpty()) {
                return steps[i];
            }
        }
        return null;
    }

    /// Checks that every element the event writes has the children its schema requires.
    private static void required(final Mapping mapping,
                                 final TargetProfile profile,
                                 final List<MappingProblem> problems) {
        if (mapping.kinds().isEmpty()) {
            required(withTime(mapping.time(), mapping.event()), "", profile, problems);
            return;
        }
        for (final Kind kind : mapping.kinds()) {
            if (!kind.skips()) {
                required(withTime(mapping.timeOf(kind), mapping.eventOf(kind)), "Kind \"" + kind.name() + "\": ",
                        profile, problems);
            }
        }
    }

    /// @return An event's paths, with the path its time fills where it has one.
    private static Map<String, Slot> withTime(final Mapping.Time time, final Map<String, Slot> event) {
        if (time == null) {
            return event;
        }
        final Map<String, Slot> all = new LinkedHashMap<>(event);
        all.put(time.path(), Slot.of(time.from()));
        return all;
    }

    /// Checks that every element one event writes has the children its schema requires.
    private static void required(final Map<String, Slot> event,
                                 final String prefix,
                                 final TargetProfile profile,
                                 final List<MappingProblem> problems) {
        final Map<String, Set<String>> children = new LinkedHashMap<>();
        children.put("", new LinkedHashSet<>());
        // An element with a child a table chooses makes its choice through the table, whose values are checked
        final Set<String> choosing = new LinkedHashSet<>();
        for (final String path : event.keySet()) {
            String parent = "";
            for (final String step : path.split("/")) {
                if (TargetProfile.isChosen(step)) {
                    choosing.add(parent);
                }
                if (step.isEmpty() || step.startsWith("@") || TargetProfile.isChosen(step)) {
                    break;
                }
                children.computeIfAbsent(parent, ignored -> new LinkedHashSet<>()).add(step);
                parent = parent.isEmpty()
                        ? step
                        : parent + "/" + step;
                children.computeIfAbsent(parent, ignored -> new LinkedHashSet<>());
            }
        }
        dataPairs(event, prefix, problems);
        children.forEach((parent, written) -> {
            final String element = parent.isEmpty()
                    ? profile.record()
                    : parent.substring(parent.lastIndexOf('/') + 1);
            final List<String> missing = new ArrayList<>(profile.requiredChildren(element));
            missing.removeAll(written);
            // An element that is itself a slot holds text, so its required children do not apply
            if (!missing.isEmpty() && !event.containsKey(parent)) {
                final String where = parent.isEmpty()
                        ? element
                        : parent;
                problems.add(new MappingProblem(MappingProblem.pointer(MappingReader.OUTPUT), prefix + where
                        + " must hold "
                        + String.join(", ", missing) + ". Add " + (missing.size() == 1
                        ? "a path"
                        : "paths") + " for " + String.join(", ", missing.stream()
                        .map(child -> parent.isEmpty()
                                ? child
                                : parent + "/" + child)
                        .toList()) + "."));
            }
            if (!event.containsKey(parent) && !choosing.contains(parent)) {
                choices(profile.requiredChoices(element), written, parent, element, prefix, problems);
            }
        });
    }

    /// Checks that every `Data` element is given both its `Name` and its `Value`, which event-logging
    /// requires of it; the profile does not read attributes, so the schema would otherwise be the first to
    /// say so.
    private static void dataPairs(final Map<String, Slot> event,
                                  final String prefix,
                                  final List<MappingProblem> problems) {
        for (final String path : event.keySet()) {
            for (final String[] pair : List.of(new String[]{"/@Value", "/@Name"}, new String[]{"/@Name", "/@Value"})) {
                if ((path.endsWith("Data" + pair[0])) && !event.containsKey(
                        path.substring(0, path.length() - pair[0].length()) + pair[1])) {
                    problems.add(new MappingProblem(MappingProblem.pointer(MappingReader.OUTPUT), prefix + "\"" + path
                            + "\" needs \"" + path.substring(0, path.length() - pair[0].length()) + pair[1]
                            + "\" too: a Data element has both a Name and a Value. For the record's other "
                            + "fields, {\"remaining\": \"*\"} on a Description lists them."));
                }
            }
        }
    }

    /// Checks that an element written makes each choice its schema requires, e.g. that `EventSource` holds
    /// `Device` or `Door`.
    private static void choices(final List<List<String>> choices,
                                final Set<String> written,
                                final String parent,
                                final String element,
                                final String prefix,
                                final List<MappingProblem> problems) {
        for (final List<String> options : choices) {
            if (options.stream().noneMatch(written::contains)) {
                // The record element's own choice is made by a top-level path, e.g. "Bird/Species"
                final String example = parent.isEmpty()
                        ? options.getFirst() + "/..."
                        : parent + "/" + options.getFirst() + "/...";
                final String where = parent.isEmpty()
                        ? element
                        : parent;
                problems.add(new MappingProblem(MappingProblem.pointer(MappingReader.OUTPUT), prefix + where
                        + " must hold one of " + String.join(", ", options) + ". Add a path for one of them, e.g. "
                        + example));
            }
        }
    }

    private static String referenceProblem(final String variable, final Mapping mapping, final boolean inValues) {
        if (inValues && mapping.values().containsKey(variable)) {
            return "$" + variable + " is declared after this value. A value may use only the values written "
                   + "before it: move this one after \"" + variable + "\".";
        }
        if (inValues && mapping.tables().containsKey(variable)) {
            return "$" + variable + " is a table, which a value may not use: use the table in the event.";
        }
        if (mapping.tables().containsKey(variable)) {
            return "$" + variable + " is a table; a table reads a value, not another table.";
        }
        return "$" + variable + " is not declared. Declare it in \"values\", or use one of: "
               + String.join(", ", mapping.values().keySet().stream().map(name -> "$" + name).toList()) + ".";
    }

    /// Runs the mapping over the sample's records. It reports each value, and each direct path in the event,
    /// that is empty for every record; each kind no record of the sample is of; each value of the sample a
    /// table has no row for; and the records of the sample no kind matches. A mapping must cover what its
    /// sample shows, because a value or record it does not cover is unexpected, and holds the stream for
    /// relearning when it is served.
    private static List<MappingProblem> againstSample(final Mapping mapping,
                                                      final List<String> sample,
                                                      final Long receivedMs,
                                                      final Mapping replaced) {
        final List<MappingProblem> problems = new ArrayList<>();
        final MappingProbe probe = new MappingProbe(mapping);
        final List<XdmNode> records = new ArrayList<>();
        int nested = 0;
        String outermost = null;
        for (final String document : sample) {
            final List<XdmNode> found = probe.records(document);
            final int inside = nested(found);
            if (inside > 0 && outermost == null) {
                outermost = path(found.getFirst());
            }
            nested += inside;
            records.addAll(found);
        }
        if (records.isEmpty()) {
            problems.add(new MappingProblem(MappingProblem.pointer("record"), "No element in the sample matches "
                    + "\"" + mapping.record() + "\". Name the element that is one record."));
            return problems;
        }
        if (nested > 0) {
            // Said alone: every other finding would be about the inner elements taken for records
            problems.add(new MappingProblem(MappingProblem.pointer("record"), "\"" + mapping.record() + "\" "
                    + "also matches " + nested + " element(s) inside a record, which would each be taken for a "
                    + "record of their own. Name the path from the top of the document down to the record, "
                    + "starting with /: the first record here is at \"" + outermost + "\"."));
            return problems;
        }
        final Map<String, Boolean> found = new LinkedHashMap<>();
        final Map<String, Boolean> unreadable = new HashMap<>();
        final Set<String> evaluated = new HashSet<>();
        final Map<String, Set<String>> uncovered = new LinkedHashMap<>();
        final Map<String, List<String>> reads = new LinkedHashMap<>();
        // What each time reads, keyed by its owner: MAPPING_TIME for the mapping's, or its kind's index
        final Map<Integer, List<String>> times = new HashMap<>();
        final Map<Integer, Integer> timeless = new HashMap<>();
        final Map<Integer, String> dropped = new HashMap<>();
        int unmatched = 0;
        for (final XdmNode record : records) {
            final MappingProbe.Read read = probe.read(record);
            read.values().forEach((name, value) -> note(key("values", name), value, found, unreadable,
                    evaluated));
            noteSlots(mapping.event(), mapping.input().kind(), probe, read, found, unreadable, evaluated,
                    MappingReader.OUTPUT);
            // A table's value is read for every record; one that is never read is reported as a value is
            mapping.tables().keySet().forEach(name -> {
                final String key = key("tables", name, "from");
                if (read.inputs().containsKey(name)) {
                    evaluated.add(key);
                } else {
                    unreadable.put(key, true);
                }
            });
            if (!mapping.kinds().isEmpty()) {
                for (int i = 0; i < mapping.kinds().size(); i++) {
                    found.putIfAbsent(key("kinds", String.valueOf(i), "when"), false);
                }
                if (read.kind() == MappingProbe.Read.UNKNOWN) {
                    mapping.kinds().forEach(kind -> unreadable.put(
                            key("kinds", String.valueOf(mapping.kinds().indexOf(kind)), "when"), true));
                } else if (read.kind() == MappingProbe.Read.UNMATCHED) {
                    unmatched++;
                    // Every kind's test was evaluated, and none held
                    for (int i = 0; i < mapping.kinds().size(); i++) {
                        evaluated.add(key("kinds", String.valueOf(i), "when"));
                    }
                } else {
                    final String index = String.valueOf(read.kind());
                    // The kinds are tried in order, so each test up to this one was evaluated
                    for (int i = 0; i <= read.kind(); i++) {
                        evaluated.add(key("kinds", String.valueOf(i), "when"));
                    }
                    found.put(key("kinds", index, "when"), true);
                    noteSlots(mapping.kinds().get(read.kind()).event(), mapping.input().kind(), probe, read, found,
                            unreadable, evaluated,
                            "kinds", index, MappingReader.OUTPUT);
                }
            }
            // The tables this record's event uses, each of which must have a row for the value it reads here
            final Map<String, Slot> writes = probe.eventOf(read.kind());
            final Kind kind = kindOf(mapping, read.kind());
            final Mapping.Time recordTime = mapping.timeOf(kind);
            if (recordTime != null && !writes.isEmpty()) {
                final int owner = timeOwner(kind, read.kind());
                final String time = probe.evaluate(recordTime.from(), record, read.bound())
                        .map(MappingProbe::string)
                        .map(String::strip)
                        .orElse("");
                if (time.isEmpty()) {
                    timeless.merge(owner, 1, Integer::sum);
                } else {
                    times.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(time);
                    if (!dropped.containsKey(owner)) {
                        offsetLeftOut(time, record).ifPresent(problem -> dropped.put(owner, problem));
                    }
                }
            }
            final Set<String> used = probe.tablesUsedBy(writes);
            read.inputs().forEach((name, value) -> {
                if (used.contains(name)) {
                    reads.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
                    if (!covers(mapping.tables().get(name), value)) {
                        uncovered.computeIfAbsent(name, ignored -> new LinkedHashSet<>()).add(value);
                    }
                }
            });
        }
        problems.addAll(failing(mapping, probe, unreadable.keySet(), evaluated));
        final List<String> carried = replaced == null
                ? List.of()
                : kindTests(replaced);
        final Set<Integer> kept = keptKinds(mapping, replaced, carried);
        final Set<String> keptValues = keptOnly(mapping, kept);
        // Values whose result here is not what it will be when served: those that take a stroom: function's
        // result, whose stand-in gives a string, and those that could not be evaluated at all. What reads
        // them may find nothing here and something when served
        final Set<String> unsure = new HashSet<>(standIns(mapping));
        unreadable.forEach((key, failed) -> {
            final String[] parts = key.split(SEPARATOR);
            if (failed && parts.length == 2 && parts[0].equals("values")) {
                unsure.add(parts[1]);
            }
        });
        found.forEach((key, any) -> {
            if (!any && !unreadable.getOrDefault(key, false)) {
                final String[] parts = key.split(SEPARATOR);
                final boolean test = parts[parts.length - 1].equals("when");
                if (test) {
                    final int index = Integer.parseInt(parts[1]);
                    final Optional<String> shadowed = shadowedBy(mapping, probe, records, index, carried, kept);
                    if (shadowed.isPresent()) {
                        // Its records are in the sample, but a kind before it takes them. Where it differs from a
                        // kind of the replaced mapping, putting that back is the answer, not reordering
                        final String differs = differences(mapping, replaced, index);
                        problems.add(new MappingProblem(MappingProblem.pointer(parts), "Records of the sample "
                                + "pass this test, but kind \"" + shadowed.get() + "\" comes before it and takes "
                                + "them, so no record is ever of this kind." + (differs.isEmpty()
                                ? " Narrow \"" + shadowed.get() + "\"'s test, or put this kind before it."
                                : differs)));
                        return;
                    }
                    if (kept.contains(index)) {
                        // Kept unchanged from the mapping this replaces, learned from an earlier stream's records
                        return;
                    }
                } else if (parts[0].equals("values") && keptValues.contains(parts[1])) {
                    // Read only by kinds kept unchanged, whose records this sample does not hold
                    return;
                } else if (expressionAt(mapping, parts).filter(expression -> unsure.stream().anyMatch(name ->
                        Mapping.refersTo(Map.of(key, Slot.of(expression)), name))).isPresent()) {
                    return;
                }
                final Optional<String> remaining = remainingAt(mapping, parts);
                if (remaining.isPresent()) {
                    problems.add(new MappingProblem(MappingProblem.pointer(parts), "{\"remaining\": \""
                            + remaining.get() + "\"} lists no field of any record of the sample. "
                            + REMAINING_FORMS));
                    return;
                }
                problems.add(new MappingProblem(MappingProblem.pointer(parts), test
                        ? "No record of the sample is of this kind. Describe only the kinds of record the sample "
                          + "holds; Stroom relearns when a record no kind matches arrives. A kind kept exactly "
                          + "as it was in the translation this one replaces (the same test and event, and what "
                          + "they read; a table may gain rows) needs no record here."
                          + differences(mapping, replaced, Integer.parseInt(parts[1]))
                        : "This finds nothing in any record of the sample. Check the field's name against the "
                          + "sample, and read only fields the sample holds."));
            }
        });
        reads.forEach((name, values) -> {
            if (values.size() >= FEWEST_FOR_FREE_TEXT && new HashSet<>(values).size() == values.size()) {
                // Every record reads a different value, so the table would relearn on almost every record
                uncovered.remove(name);
                problems.add(new MappingProblem(MappingProblem.pointer("tables", name, "from"), "Every one of "
                        + "the " + values.size() + " records of the sample gives this table a different value, "
                        + "so it reads a value to copy, such as a name, a message or an identifier, not a code "
                        + "to translate. Copy it into the event with a value instead, and keep tables for codes "
                        + "that repeat."));
            }
        });
        uncovered.forEach((name, values) -> problems.add(new MappingProblem(MappingProblem.pointer("tables", name,
                "rows"), "The sample holds " + quoted(values) + ", which no row covers, so those records would "
                + "be held as unexpected. Add a row for each value the sample holds.")));
        if (mapping.time() != null) {
            timeAgainstSample(MAPPING_TIME, mapping.time(), false, times, timeless, dropped, receivedMs,
                    problems);
        }
        for (int i = 0; i < mapping.kinds().size(); i++) {
            if (mapping.kinds().get(i).time() != null) {
                timeAgainstSample(i, mapping.kinds().get(i).time(), kept.contains(i), times, timeless, dropped,
                        receivedMs, problems);
            }
        }
        if (unmatched > 0) {
            problems.add(new MappingProblem(MappingProblem.pointer("kinds"), unmatched + " record(s) of the "
                    + "sample match no kind, so they would be held as unexpected. Add a kind for each kind of "
                    + "record the sample holds; a kind may skip records that are deliberately not events."));
        }
        return problems;
    }

    /// Checks what one time, the mapping's or a kind's, read in the sample: that every record it was read for
    /// holds one, and that one form reads them all.
    private static void timeAgainstSample(final int owner,
                                          final Mapping.Time time,
                                          final boolean kept,
                                          final Map<Integer, List<String>> times,
                                          final Map<Integer, Integer> timeless,
                                          final Map<Integer, String> dropped,
                                          final Long receivedMs,
                                          final List<MappingProblem> problems) {
        final String from = MappingProblem.pointer(timePointer(owner, "from"));
        final List<String> read = times.getOrDefault(owner, List.of());
        if (timeless.containsKey(owner)) {
            problems.add(new MappingProblem(from, timeless.get(owner) + " record(s) of the sample that become "
                    + "events have no time here. Point \"from\" at a field every one of them holds, e.g. "
                    + "(data[@name='a']/@value, data[@name='b']/@value)[normalize-space()][1], or give records "
                    + "that are deliberately not events a kind that skips them."));
        } else if (read.isEmpty() && owner != MAPPING_TIME && kept) {
            // Kept from the mapping this replaces, whose records this sample does not hold; the form it was
            // settled in then is not stored, so it cannot be settled again here
            problems.add(new MappingProblem(from, "No record of the sample is of this kind, so how its time is "
                    + "written cannot be worked out. Read its time with the mapping's \"time\", or describe "
                    + "only the kinds of record the sample holds."));
        } else if (read.isEmpty() && owner != MAPPING_TIME) {
            // A kind no record of the sample is of is reported as such
            return;
        } else if (read.isEmpty() && !times.isEmpty()) {
            problems.add(new MappingProblem(from, "Every kind that writes an event has a \"time\" of its "
                    + "own, so no record is read with this one. Leave the mapping's \"time\" out, or leave "
                    + "the kinds' own out where they read their time as this does."));
        } else if (read.isEmpty()) {
            // Nothing to settle the time's form from, so nothing could be compiled
            problems.add(new MappingProblem(from, "No record of the sample becomes an event, so the time's form "
                    + "cannot be worked out. Describe the records the sample holds as events; skip only records "
                    + "that are deliberately not events."));
        } else if (dropped.containsKey(owner)) {
            problems.add(new MappingProblem(from, dropped.get(owner)));
        } else {
            final TimeForms.Resolution resolution = TimeForms.resolve(read, receivedMs, time.pattern());
            if (resolution.problem() != null) {
                problems.add(new MappingProblem(MappingProblem.pointer(timePointer(owner)),
                        resolution.problem()));
            }
        }
    }

    /// Where the record writes an offset straight after the time "from" selects, and the time leaves it out,
    /// says so: the time would then be read in the stream's zone, and every event would be out by the
    /// offset with nothing to show it.
    private static Optional<String> offsetLeftOut(final String time, final XdmNode record) {
        if (!time.contains(":") || OFFSET_AT_END.matcher(time).find()) {
            return Optional.empty();
        }
        // The offset may follow a fraction of a second the time also leaves out
        final Pattern followed = Pattern.compile(Pattern.quote(time.replaceAll("\\s+", " "))
                                                 + "(\\.\\d+)?\\s*" + OFFSET);
        for (final String text : texts(record)) {
            final Matcher matcher = followed.matcher(text.replaceAll("\\s+", " "));
            if (matcher.find()) {
                return Optional.of("The record writes \"" + matcher.group().strip() + "\", but \"from\" gives "
                        + "only \"" + time + "\", leaving out the offset " + matcher.group("offset") + ", so every "
                        + "time would be read in the stream's time zone instead. Select the time with its offset, "
                        + "exactly as the record writes it.");
            }
        }
        return Optional.empty();
    }

    /// The text a record holds: each attribute's value and each text node, below it and on it.
    private static List<String> texts(final XdmNode record) {
        final List<String> texts = new ArrayList<>();
        record.axisIterator(Axis.DESCENDANT_OR_SELF).forEachRemaining(node -> {
            if (node.getNodeKind() == XdmNodeKind.TEXT) {
                texts.add(node.getStringValue());
            } else if (node.getNodeKind() == XdmNodeKind.ELEMENT) {
                node.axisIterator(Axis.ATTRIBUTE).forEachRemaining(attribute ->
                        texts.add(attribute.getStringValue()));
            }
        });
        return texts;
    }

    /// The records that lie inside another record of the same document, as `map` matches a JSON record's
    /// nested objects as well as the record itself.
    private static int nested(final List<XdmNode> records) {
        final Set<XdmNode> all = new HashSet<>(records);
        int nested = 0;
        for (final XdmNode record : records) {
            for (XdmNode parent = record.getParent(); parent != null; parent = parent.getParent()) {
                if (all.contains(parent)) {
                    nested++;
                    break;
                }
            }
        }
        return nested;
    }

    /// The path of element names from the top of the document down to an element, e.g. `/map/map`.
    private static String path(final XdmNode element) {
        final List<String> names = new ArrayList<>();
        for (XdmNode node = element; node != null && node.getNodeName() != null; node = node.getParent()) {
            names.addFirst(node.getNodeName().getLocalName());
        }
        return "/" + String.join("/", names);
    }

    /// @return Whether a table has a row for a value.
    private static boolean covers(final Table table, final String value) {
        for (final String code : table.rows().keySet()) {
            final boolean matches = switch (table.match()) {
                case EQUALS -> value.equals(code);
                case CONTAINS -> Mapping.containsCode(value, code);
            };
            if (matches) {
                return true;
            }
        }
        return false;
    }

    private static String quoted(final Set<String> values) {
        final List<String> shown = values.stream().limit(10).map(value -> "\"" + value + "\"").toList();
        return String.join(", ", shown) + (values.size() > shown.size()
                ? " and " + (values.size() - shown.size()) + " more"
                : "");
    }

    private static void noteSlots(final Map<String, Slot> slots,
                                  final InputKind input,
                                  final MappingProbe probe,
                                  final MappingProbe.Read read,
                                  final Map<String, Boolean> found,
                                  final Map<String, Boolean> unreadable,
                                  final Set<String> evaluated,
                                  final String... where) {
        slots.forEach((path, slot) -> {
            final String[] parts = Arrays.copyOf(where, where.length + 1);
            parts[where.length] = path;
            if (slot.isRemaining()) {
                // Whether it lists any field at all; that it leaves out the fields values read is the compiler's
                note(key(parts), probe.evaluate("if (exists(" + MappingCompiler.fields(slot.remaining(), input)
                        + ")) then 'found' else ''", read.record(), read.bound()), found, unreadable, evaluated);
            } else if (!slot.expression().startsWith("$")) {
                note(key(parts), probe.evaluate(slot.expression(), read.record(), read.bound()), found,
                        unreadable, evaluated);
            }
        });
    }

    /// The expressions that could not be evaluated on any record of the sample, with why, where the fault is
    /// the expression's own (a function that does not exist or is given the wrong number of arguments, a cast
    /// that fails on every record). Served, such an expression fails the transform or writes nothing.
    private static List<MappingProblem> failing(final Mapping mapping,
                                                final MappingProbe probe,
                                                final Set<String> unreadable,
                                                final Set<String> evaluated) {
        final List<MappingProblem> problems = new ArrayList<>();
        final Set<String> standIns = standIns(mapping);
        unreadable.forEach(key -> {
            if (evaluated.contains(key)) {
                return;
            }
            final String[] parts = key.split(SEPARATOR);
            expressionAt(mapping, parts)
                    .filter(expression -> standIns.stream().noneMatch(name -> Mapping.refersTo(
                            Map.of(key, Slot.of(expression)), name)))
                    .flatMap(probe::failure)
                    .ifPresent(error -> problems.add(new MappingProblem(MappingProblem.pointer(parts),
                            "This cannot be evaluated on any record of the sample: " + error)));
        });
        return problems;
    }

    /// The kinds of a mapping, in order, each as everything it means: its test, its event, and every value
    /// and table they read, directly or through one another. [#validate] keeps a replacing mapping's kind only
    /// where all of it is unchanged, so that a kind kept by name cannot have its meaning changed through what
    /// it reads.
    ///
    /// @param mapping The mapping being replaced.
    /// @return Each kind's definition, its white space outside quotes normalised, its tables' rows left out.
    public static List<String> kindTests(final Mapping mapping) {
        final List<String> kinds = new ArrayList<>();
        mapping.kinds().forEach(kind -> kinds.add(definition(mapping, kind)));
        return kinds;
    }

    // A kind and all it reads, in one string that two equal kinds share
    private static String definition(final Mapping mapping, final Kind kind) {
        final StringBuilder text = new StringBuilder(normalised(kind.when()));
        new TreeMap<>(kind.event()).forEach((path, slot) -> text.append('\n').append(path).append('=')
                .append(slot.isRemaining()
                        ? "{remaining:" + slot.remaining() + "}"
                        : normalised(slot.expression())));
        if (kind.skips()) {
            text.append("\nskip");
        }
        for (final String name : new TreeSet<>(reached(mapping, uses(kind)))) {
            final String value = mapping.values().get(name);
            final Table table = mapping.tables().get(name);
            if (value != null) {
                text.append("\nvalue ").append(name).append('=').append(normalised(value));
            } else if (table != null) {
                // A table's rows are compared apart, since a relearning may add rows ([#rowsKept])
                text.append("\ntable ").append(name).append('=').append(normalised(table.from())).append(' ')
                        .append(table.match());
            }
        }
        return text.toString();
    }

    // What a kind's test and event read
    private static Map<String, Slot> uses(final Kind kind) {
        final Map<String, Slot> uses = new LinkedHashMap<>(kind.event());
        uses.put("when", Slot.of(kind.when()));
        NullSafe.consume(kind.time(), time -> uses.put("time", Slot.of(time.from())));
        return uses;
    }

    // The values and tables expressions refer to, and those they refer to in turn
    private static Set<String> reached(final Mapping mapping, final Map<String, Slot> roots) {
        final Set<String> reached = new LinkedHashSet<>();
        final List<Map<String, Slot>> pending = new ArrayList<>(List.of(roots));
        while (!pending.isEmpty()) {
            final Map<String, Slot> next = pending.removeLast();
            final List<String> names = new ArrayList<>(mapping.values().keySet());
            names.addAll(mapping.tables().keySet());
            for (final String name : names) {
                if (!reached.contains(name) && Mapping.refersTo(next, name)) {
                    reached.add(name);
                    final String value = mapping.values().get(name);
                    pending.add(Map.of(name, Slot.of(value != null
                            ? value
                            : mapping.tables().get(name).from())));
                }
            }
        }
        return reached;
    }

    // White space collapsed outside quoted text; inside quotes it is part of a value, and kept as it is
    private static String normalised(final String expression) {
        final StringBuilder out = new StringBuilder();
        char quote = 0;
        boolean space = false;
        for (final char c : expression.strip().toCharArray()) {
            if (quote == 0 && Character.isWhitespace(c)) {
                space = true;
                continue;
            }
            if (space) {
                out.append(' ');
                space = false;
            }
            if (quote == 0 && (c == '\'' || c == '"')) {
                quote = c;
            } else if (c == quote) {
                quote = 0;
            }
            out.append(c);
        }
        return out.toString();
    }

    // The indexes of the kinds kept unchanged from the mapping this replaces
    private static Set<Integer> keptKinds(final Mapping mapping, final Mapping replaced, final List<String> carried) {
        final Set<Integer> kept = new HashSet<>();
        for (int i = 0; i < mapping.kinds().size(); i++) {
            final Kind kind = mapping.kinds().get(i);
            if (carried.contains(definition(mapping, kind)) && rowsKept(mapping, replaced, kind)) {
                kept.add(i);
            }
        }
        return kept;
    }

    // Whether every table a kind reads still has each row it had, meaning the same; rows may be added
    private static boolean rowsKept(final Mapping mapping, final Mapping replaced, final Kind kind) {
        for (final String name : reached(mapping, uses(kind))) {
            final Table table = mapping.tables().get(name);
            if (table == null) {
                continue;
            }
            final Table before = replaced.tables().get(name);
            if (before == null || !rowsKept(before, table)) {
                return false;
            }
        }
        return true;
    }

    // Whether a table keeps each row it had, meaning the same. A "contains" table tries its rows in order, so
    // there its old rows must also come first and in their order: a row added before them, or a reordering,
    // could give an old value another row's meaning
    private static boolean rowsKept(final Table before, final Table after) {
        if (!before.rows().entrySet().stream()
                .allMatch(row -> row.getValue().equals(after.rows().get(row.getKey())))) {
            return false;
        }
        if (after.match() != Mapping.Match.CONTAINS) {
            return true;
        }
        final List<String> was = List.copyOf(before.rows().keySet());
        final List<String> now = List.copyOf(after.rows().keySet());
        return now.size() >= was.size() && now.subList(0, was.size()).equals(was);
    }

    // Where a kind has the test of one in the replaced mapping but is not kept, what about it differs, so that
    // the model is told what to put back rather than to drop the kind
    private static String differences(final Mapping mapping, final Mapping replaced, final int index) {
        if (replaced == null) {
            return "";
        }
        final Kind kind = mapping.kinds().get(index);
        final Optional<Kind> before = replaced.kinds().stream()
                .filter(other -> normalised(other.when()).equals(normalised(kind.when())))
                .findFirst();
        if (before.isEmpty()) {
            return "";
        }
        final List<String> changed = new ArrayList<>();
        if (!definitionOf(kind).equals(definitionOf(before.get()))) {
            changed.add("its event");
        }
        for (final String name : new TreeSet<>(reached(mapping, uses(kind)))) {
            final String value = mapping.values().get(name);
            if (value != null && !normalised(value).equals(normalised(
                    replaced.values().getOrDefault(name, "")))) {
                changed.add("value " + name);
            }
            final Table table = mapping.tables().get(name);
            final Table was = replaced.tables().get(name);
            if (table != null && (was == null || !normalised(table.from()).equals(normalised(was.from()))
                                  || table.match() != was.match()
                                  || !rowsKept(was, table))) {
                changed.add("table " + name + (was == null
                        ? ""
                        : " (its rows may be added to, after those it had, but not taken away, changed or "
                          + "reordered)"));
            }
        }
        return changed.isEmpty()
                ? ""
                : " This kind has the test of one in the translation being replaced, but " + String.join(", ",
                        changed) + " differ" + (changed.size() == 1
                        ? "s"
                        : "") + ": put back what it was to keep it.";
    }

    // A kind's test and event alone
    private static String definitionOf(final Kind kind) {
        final StringBuilder text = new StringBuilder();
        new TreeMap<>(kind.event()).forEach((path, slot) -> text.append(path).append('=')
                .append(slot.isRemaining()
                        ? "{remaining:" + slot.remaining() + "}"
                        : normalised(slot.expression())).append('\n'));
        return text.append(kind.skips()).toString();
    }

    // The values only kept kinds read, in their tests, events or the tables they use, directly or through
    // other values: nothing else in the mapping reads them, so a sample without those kinds' records finding
    // nothing in them is expected
    private static Set<String> keptOnly(final Mapping mapping, final Set<Integer> kept) {
        if (kept.isEmpty()) {
            return Set.of();
        }
        final Map<String, Slot> keptUses = new LinkedHashMap<>();
        final Map<String, Slot> otherUses = new LinkedHashMap<>(mapping.event());
        NullSafe.consume(mapping.time(), time -> otherUses.put("time", Slot.of(time.from())));
        for (int i = 0; i < mapping.kinds().size(); i++) {
            final Map<String, Slot> uses = uses(mapping.kinds().get(i));
            final int index = i;
            uses.forEach((path, slot) -> (kept.contains(index) ? keptUses : otherUses)
                    .put("kinds/" + index + "/" + path, slot));
        }
        final Set<String> only = new LinkedHashSet<>(reached(mapping, keptUses));
        only.removeAll(reached(mapping, otherUses));
        only.retainAll(mapping.values().keySet());
        return only;
    }

    // The name of the kind before this one that takes records whose own test this kind passes, if any. Two
    // kinds kept from the replaced mapping in the order they had are left alone: a specific kind before a
    // general one is meant to take the records both match.
    private static Optional<String> shadowedBy(final Mapping mapping,
                                               final MappingProbe probe,
                                               final List<XdmNode> records,
                                               final int index,
                                               final List<String> carried,
                                               final Set<Integer> kept) {
        final String test = "boolean(" + mapping.kinds().get(index).when() + ")";
        final int was = kept.contains(index)
                ? carried.indexOf(definition(mapping, mapping.kinds().get(index)))
                : -1;
        for (final XdmNode record : records) {
            final MappingProbe.Read read = probe.read(record);
            if (read.kind() < 0 || read.kind() >= index) {
                continue;
            }
            final int takerWas = kept.contains(read.kind())
                    ? carried.indexOf(definition(mapping, mapping.kinds().get(read.kind())))
                    : -1;
            if (was >= 0 && takerWas >= 0 && takerWas < was) {
                continue;
            }
            if (probe.evaluate(test, record, read.bound())
                    .map(MappingProbe::string)
                    .filter("true"::equals)
                    .isPresent()) {
                return Optional.of(mapping.kinds().get(read.kind()).name());
            }
        }
        return Optional.empty();
    }

    /// Checks the element a mapping's time goes in: event-logging's `EventTime/TimeCreated` unless "to" names
    /// another, which must be in the target schema and typed as a date and time, since the compiled time is
    /// an instant such as 2026-09-21T09:15:00.000Z.
    private static Optional<MappingProblem> timeTarget(final Mapping.Time time,
                                                       final TargetProfile profile,
                                                       final String... where) {
        final String[] toParts = Arrays.copyOf(where, where.length + 1);
        toParts[where.length] = "to";
        final String to = MappingProblem.pointer(toParts);
        final String target = time.path();
        final List<String> candidates = profile.dateTimePaths();
        final String examples = candidates.isEmpty()
                ? ""
                : " e.g. " + String.join(", ", candidates.subList(0, Math.min(3, candidates.size())).stream()
                        .map(path -> "\"" + path + "\"").toList()) + ".";
        final Optional<String> missing = profile.problem(target);
        if (missing.isPresent()) {
            if (time.to() != null) {
                return Optional.of(new MappingProblem(to, missing.get()));
            }
            return Optional.of(new MappingProblem(MappingProblem.pointer(where), candidates.isEmpty()
                    ? "The target schema has no element typed as a date and time for \"time\" to fill. Leave "
                      + "\"time\" out."
                    : "The target schema has no " + Mapping.TIME_PATH + ". Say which element the time goes in "
                      + "with \"to\": a path below the record element that the schema types as a date and time,"
                      + examples));
        }
        final String element = target.substring(target.lastIndexOf('/') + 1);
        if (!profile.isDateTime(element)) {
            return Optional.of(new MappingProblem(to, "\"" + target + "\" ends "
                    + "at " + element + ", which the target schema does not type as a date and time, so the time "
                    + "Stroom writes there would not be valid." + (candidates.isEmpty()
                    ? " Leave \"time\" out."
                    : " Name one that is," + examples)));
        }
        return Optional.empty();
    }

    /// The values that take what a `stroom:` function gives, directly or through another value. The stand-ins
    /// here give a string where the function may give a number or a node, so an expression built on one may
    /// fail here and not when served, and is not refused for it.
    private static Set<String> standIns(final Mapping mapping) {
        final Set<String> standIns = new HashSet<>();
        // A value may use only the values written before it, so one pass in order finds them all
        mapping.values().forEach((name, expression) -> {
            if (expression.contains("stroom:") || standIns.stream().anyMatch(other -> Mapping.refersTo(
                    Map.of(name, Slot.of(expression)), other))) {
                standIns.add(name);
            }
        });
        return standIns;
    }

    /// The expression a found-map key names: a value, a table's value, a slot of the event or of a kind, or a
    /// kind's test.
    private static Optional<String> expressionAt(final Mapping mapping, final String[] parts) {
        if (parts.length == 2 && parts[0].equals("values")) {
            return Optional.ofNullable(mapping.values().get(parts[1]));
        }
        if (parts.length == 3 && parts[0].equals("tables")) {
            return Optional.ofNullable(mapping.tables().get(parts[1])).map(Table::from);
        }
        if (parts.length == 2 && parts[0].equals(MappingReader.OUTPUT)) {
            return slotExpression(mapping.event().get(parts[1]));
        }
        if (parts.length >= 3 && parts[0].equals("kinds")) {
            final Kind kind = mapping.kinds().get(Integer.parseInt(parts[1]));
            return parts[2].equals("when")
                    ? Optional.of("boolean(" + kind.when() + ")")
                    : slotExpression(kind.event().get(parts[3]));
        }
        return Optional.empty();
    }

    /// What the `remaining` slot a found-map key names lists, where the key names one.
    private static Optional<String> remainingAt(final Mapping mapping, final String[] parts) {
        final Slot slot;
        if (parts.length == 2 && parts[0].equals(MappingReader.OUTPUT)) {
            slot = mapping.event().get(parts[1]);
        } else if (parts.length == 4 && parts[0].equals("kinds") && parts[2].equals(MappingReader.OUTPUT)) {
            slot = mapping.kinds().get(Integer.parseInt(parts[1])).event().get(parts[3]);
        } else {
            slot = null;
        }
        return slot != null && slot.isRemaining()
                ? Optional.of(slot.remaining())
                : Optional.empty();
    }

    private static Optional<String> slotExpression(final Slot slot) {
        return slot == null || slot.isRemaining()
                ? Optional.empty()
                : Optional.of(slot.expression());
    }

    /// @return A key for the found map that keeps the parts of a JSON pointer apart.
    private static String key(final String... parts) {
        return String.join(SEPARATOR, parts);
    }

    private static void note(final String key,
                             final Optional<XdmValue> value,
                             final Map<String, Boolean> found,
                             final Map<String, Boolean> unreadable,
                             final Set<String> evaluated) {
        if (value.isEmpty()) {
            unreadable.put(key, true);
            found.putIfAbsent(key, false);
            return;
        }
        // Evaluated at least once, so it is not an expression that fails on every record
        evaluated.add(key);
        final boolean any = !MappingProbe.string(value.get()).isBlank();
        found.merge(key, any, Boolean::logicalOr);
    }
}
