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

import stroom.learningflow.mapping.Mapping.Kind;
import stroom.learningflow.mapping.Mapping.Slot;
import stroom.learningflow.mapping.Mapping.Table;
import stroom.learningflow.mapping.MappingExpressions.Reading;
import stroom.learningflow.mapping.MappingExpressions.Use;
import stroom.learningflow.transformation.AiXsltAllowList;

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
    private static final String REMAINING_HINT = " {\"remaining\": …} joins the fields no value reads into one "
            + "text, as name=value pairs; write it into an element that holds text, e.g. "
            + "\"EventDetail/Description\". Its value names the record's elements that hold the fields, not an "
            + "element of the event.";
    /// An offset or a zone a time form reads: `+05:00`, `-0130`, `+05`, `Z` or a zone name that means one zone.
    private static final String OFFSET = "(?<offset>Z(?![\\p{L}\\d])|[+-]\\d{2}:?\\d{2}(?![\\d:])"
                                         // Hours alone only where nothing follows but punctuation: "-12 bytes"
                                         // is a number in another field, not an offset
                                         + "|[+-]\\d{2}(?=$|[^\\d:\\s\\p{L}])|"
                                         + TimeForms.NAMED_ZONE + "(?![\\p{L}\\d]))";
    /// An offset at the end of a time.
    private static final Pattern OFFSET_AT_END = Pattern.compile(OFFSET + "$");
    /// One element name, as `remaining` takes.
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][\\w.-]*");
    /// The most concrete paths one path with chosen steps is checked as.
    private static final int MOST_EXPANSIONS = 50;
    /// The fewest records of the sample at which a table that reads a different value in every one of them
    /// is taken to be reading free text. Below this, a sample may simply hold each code once.
    private static final int FEWEST_FOR_FREE_TEXT = 10;
    /// Keeps the parts of a pointer apart in a key, since a path holds '/'.
    private static final String SEPARATOR = "\u0001";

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
        return validate(mapping, profile, allowList, sample, receivedMs, Set.of());
    }

    /// Validates a mapping that replaces another, keeping the kinds the other learned.
    ///
    /// @param mapping    The mapping, as [MappingReader] read it.
    /// @param profile    The target schema's profile.
    /// @param allowList  The functions a learned translation may call.
    /// @param sample     The sample's records, one XML document each, as the transform is given them; empty
    ///                   to leave out the check against the sample.
    /// @param receivedMs When the sample's stream was received, or null where that is not known.
    /// @param carried    The tests of the kinds of the mapping this one replaces, as [#kindTests] gives them. A
    ///                   kind with one of these tests was learned from records of an earlier stream, so it need
    ///                   not have a record in this sample: a relearning must keep what already worked, and is
    ///                   refused for a kind no longer seen no more than for a table row no longer seen.
    /// @return Every problem found; empty where the mapping may be compiled.
    public static List<MappingProblem> validate(final Mapping mapping,
                                                final TargetProfile profile,
                                                final AiXsltAllowList allowList,
                                                final List<String> sample,
                                                final Long receivedMs,
                                                final Set<String> carried) {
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

        // The time, which may select and join, and nothing else
        if (mapping.time() != null) {
            final String at = MappingProblem.pointer("time", "from");
            profile.problem(Mapping.TIME_PATH).ifPresent(problem -> problems.add(new MappingProblem(
                    MappingProblem.pointer("time"), "The target schema has no " + Mapping.TIME_PATH + " for "
                    + "\"time\" to fill. Leave \"time\" out.")));
            final Reading reading = MappingExpressions.read(mapping.time().from(), namespace, Use.TIME, allowList);
            reading.problems().forEach(problem -> problems.add(new MappingProblem(at, problem)));
            for (final String variable : reading.variables()) {
                used.add(variable);
                if (!mapping.values().containsKey(variable)) {
                    problems.add(new MappingProblem(at, referenceProblem(variable, mapping, false)));
                }
            }
        }

        // The event: each path in the schema, each expression keeping to the rules and naming what exists,
        // for the part every kind shares and for each kind's own
        slots(mapping.event(), mapping, profile, allowList, used, problems, "event");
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
            slots(kind.event(), mapping, profile, allowList, used, problems, "kinds", String.valueOf(i), "event");
        }
        for (final String table : mapping.tables().keySet()) {
            if (!used.contains(table)) {
                problems.add(new MappingProblem(MappingProblem.pointer("tables", table), "The table is not used. "
                        + "Use it in the event as $" + table + ", or leave it out."));
            }
        }
        required(mapping, profile, problems);
        if (problems.isEmpty() && !sample.isEmpty()) {
            problems.addAll(againstSample(mapping, sample, receivedMs, carried));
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
        if (mapping.time() == null) {
            return mapping;
        }
        final MappingProbe probe = new MappingProbe(mapping);
        final List<String> times = new ArrayList<>();
        for (final String document : sample) {
            for (final XdmNode record : probe.records(document)) {
                final MappingProbe.Read read = probe.read(record);
                if (!probe.eventOf(read.kind()).isEmpty()) {
                    probe.evaluate(mapping.time().from(), record, read.bound())
                            .map(MappingProbe::string)
                            .map(String::strip)
                            .filter(time -> !time.isEmpty())
                            .ifPresent(times::add);
                }
            }
        }
        final TimeForms.Resolution resolution = TimeForms.resolve(times, receivedMs, mapping.time().pattern());
        if (resolution.form() == null) {
            throw new IllegalStateException("The time's form cannot be settled: " + resolution.problem());
        }
        return mapping.withTime(new Mapping.Time(mapping.time().from(), resolution.form().name()));
    }

    /// Checks one object of event paths: each path in the schema, each expression keeping to the rules and
    /// naming what exists.
    private static void slots(final Map<String, Slot> slots,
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
            if (path.equals(Mapping.TIME_PATH)) {
                problems.add(new MappingProblem(at, mapping.time() == null
                        ? "Do not write the time here. Say which field holds it, exactly as written, in "
                          + "\"time\", e.g. \"time\": {\"from\": \"data[@name='time']/@value\"}: Stroom works out "
                          + "how it is written, its year and its time zone, and fills " + Mapping.TIME_PATH + "."
                        : "\"time\" fills " + Mapping.TIME_PATH + ". Leave this path out."));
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
                        + "e.g. \"data\": one element name, with no predicate or function."));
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
            required(withTime(mapping, mapping.event()), "", profile, problems);
            return;
        }
        for (final Kind kind : mapping.kinds()) {
            if (!kind.skips()) {
                required(withTime(mapping, mapping.eventOf(kind)), "Kind \"" + kind.name() + "\": ", profile,
                        problems);
            }
        }
    }

    /// @return An event's paths, with the path the mapping's time fills where it has one.
    private static Map<String, Slot> withTime(final Mapping mapping, final Map<String, Slot> event) {
        if (mapping.time() == null) {
            return event;
        }
        final Map<String, Slot> all = new LinkedHashMap<>(event);
        all.put(Mapping.TIME_PATH, Slot.of(mapping.time().from()));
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
                problems.add(new MappingProblem(MappingProblem.pointer("event"), prefix + where + " must hold "
                        + String.join(", ", missing) + ". Add " + (missing.size() == 1
                        ? "a path"
                        : "paths") + " for " + String.join(", ", missing.stream()
                        .map(child -> parent.isEmpty()
                                ? child
                                : parent + "/" + child)
                        .toList()) + "."));
            }
            if (!event.containsKey(parent) && !choosing.contains(parent)) {
                choices(profile.requiredChoices(element), written, parent, prefix, problems);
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
                    problems.add(new MappingProblem(MappingProblem.pointer("event"), prefix + "\"" + path
                            + "\" needs \"" + path.substring(0, path.length() - pair[0].length()) + pair[1]
                            + "\" too: a Data element has both a Name and a Value. For the record's other "
                            + "fields, {\"remaining\": \"data\"} on a Description lists them."));
                }
            }
        }
    }

    /// Checks that an element written makes each choice its schema requires, e.g. that `EventSource` holds
    /// `Device` or `Door`.
    private static void choices(final List<List<String>> choices,
                                final Set<String> written,
                                final String parent,
                                final String prefix,
                                final List<MappingProblem> problems) {
        if (parent.isEmpty()) {
            return;
        }
        for (final List<String> options : choices) {
            if (options.stream().noneMatch(written::contains)) {
                problems.add(new MappingProblem(MappingProblem.pointer("event"), prefix + parent
                        + " must hold one of " + String.join(", ", options) + ". Add a path for one of them, e.g. "
                        + parent + "/" + options.getFirst() + "/..."));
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
                                                      final Set<String> carried) {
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
        final List<String> times = new ArrayList<>();
        int timeless = 0;
        int unmatched = 0;
        String dropped = null;
        for (final XdmNode record : records) {
            final MappingProbe.Read read = probe.read(record);
            read.values().forEach((name, value) -> note(key("values", name), value, found, unreadable,
                    evaluated));
            noteSlots(mapping.event(), probe, read, found, unreadable, evaluated, "event");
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
                    noteSlots(mapping.kinds().get(read.kind()).event(), probe, read, found, unreadable, evaluated,
                            "kinds", index, "event");
                }
            }
            // The tables this record's event uses, each of which must have a row for the value it reads here
            final Map<String, Slot> writes = probe.eventOf(read.kind());
            if (mapping.time() != null && !writes.isEmpty()) {
                final String time = probe.evaluate(mapping.time().from(), record, read.bound())
                        .map(MappingProbe::string)
                        .map(String::strip)
                        .orElse("");
                if (time.isEmpty()) {
                    timeless++;
                } else {
                    times.add(time);
                    if (dropped == null) {
                        dropped = offsetLeftOut(time, record).orElse(null);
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
        found.forEach((key, any) -> {
            if (!any && !unreadable.getOrDefault(key, false)) {
                final String[] parts = key.split(SEPARATOR);
                final boolean test = parts[parts.length - 1].equals("when");
                if (test && carried.contains(kindTest(mapping.kinds().get(Integer.parseInt(parts[1])).when()))) {
                    // A kind kept from the mapping this replaces, learned from an earlier stream's records
                    return;
                }
                problems.add(new MappingProblem(MappingProblem.pointer(parts), test
                        ? "No record of the sample is of this kind. Describe only the kinds of record the sample "
                          + "holds; Stroom relearns when a record no kind matches arrives."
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
        if (timeless > 0) {
            problems.add(new MappingProblem(MappingProblem.pointer("time", "from"), timeless + " record(s) of "
                    + "the sample that become events have no time here. Point \"from\" at a field every one of "
                    + "them holds, e.g. (data[@name='a']/@value, data[@name='b']/@value)[normalize-space()][1], "
                    + "or give records that are deliberately not events a kind that skips them."));
        } else if (mapping.time() != null && times.isEmpty()) {
            // Nothing to settle the time's form from, so nothing could be compiled
            problems.add(new MappingProblem(MappingProblem.pointer("time", "from"), "No record of the sample "
                    + "becomes an event, so the time's form cannot be worked out. Describe the records the sample "
                    + "holds as events; skip only records that are deliberately not events."));
        } else if (dropped != null) {
            problems.add(new MappingProblem(MappingProblem.pointer("time", "from"), dropped));
        } else if (mapping.time() != null) {
            final TimeForms.Resolution resolution = TimeForms.resolve(times, receivedMs, mapping.time().pattern());
            if (resolution.problem() != null) {
                problems.add(new MappingProblem(MappingProblem.pointer("time"), resolution.problem()));
            }
        }
        if (unmatched > 0) {
            problems.add(new MappingProblem(MappingProblem.pointer("kinds"), unmatched + " record(s) of the "
                    + "sample match no kind, so they would be held as unexpected. Add a kind for each kind of "
                    + "record the sample holds; a kind may skip records that are deliberately not events."));
        }
        return problems;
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
                                  final MappingProbe probe,
                                  final MappingProbe.Read read,
                                  final Map<String, Boolean> found,
                                  final Map<String, Boolean> unreadable,
                                  final Set<String> evaluated,
                                  final String... where) {
        slots.forEach((path, slot) -> {
            if (!slot.isRemaining() && !slot.expression().startsWith("$")) {
                final String[] parts = Arrays.copyOf(where, where.length + 1);
                parts[where.length] = path;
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

    /// The tests of a mapping's kinds, as [#validate] compares them with a replacing mapping's.
    ///
    /// @param mapping The mapping being replaced.
    /// @return Each kind's test, its white space normalised.
    public static Set<String> kindTests(final Mapping mapping) {
        final Set<String> tests = new HashSet<>();
        mapping.kinds().forEach(kind -> tests.add(kindTest(kind.when())));
        return tests;
    }

    private static String kindTest(final String when) {
        return when.strip().replaceAll("\\s+", " ");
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
        if (parts.length == 2 && parts[0].equals("event")) {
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
