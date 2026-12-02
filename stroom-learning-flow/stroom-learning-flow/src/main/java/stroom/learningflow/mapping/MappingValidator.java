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

import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
    /// One element name, as `remaining` takes.
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][\\w.-]*");
    /// The most concrete paths one path with chosen steps is checked as.
    private static final int MOST_EXPANSIONS = 50;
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
            problems.addAll(againstSample(mapping, sample));
        }
        return problems;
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
            profile.problem(path).ifPresent(problem -> problems.add(new MappingProblem(at, problem)));
            for (final String step : path.split("/")) {
                if (TargetProfile.isChosen(step)) {
                    chosen(step, path, mapping, profile, at, problems);
                    used.add(step.substring(2, step.length() - 1));
                }
            }
            // The steps below an element a table chooses are checked once for each element it can give
            for (final String expanded : expanded(path, mapping)) {
                if (!expanded.equals(path)) {
                    profile.problem(expanded).ifPresent(problem -> problems.add(new MappingProblem(at,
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
        final List<String> gives = new ArrayList<>(table.rows().values());
        if (!table.otherwise().skips()) {
            gives.add(table.otherwise().value());
        }
        for (final String element : gives) {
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
                final Set<String> gives = new LinkedHashSet<>(table.rows().values());
                if (!table.otherwise().skips()) {
                    gives.add(table.otherwise().value());
                }
                options = List.copyOf(gives);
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
            required(mapping.event(), "", profile, problems);
            return;
        }
        for (final Kind kind : mapping.kinds()) {
            if (!kind.skips()) {
                required(mapping.eventOf(kind), "Kind \"" + kind.name() + "\": ", profile, problems);
            }
        }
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
    /// table has no row for, which would send records the sample holds to the table's `otherwise`; and the
    /// records of the sample no kind matches, which would be skipped. A mapping must cover what its sample
    /// shows: a skip is for values the sample did not hold.
    private static List<MappingProblem> againstSample(final Mapping mapping, final List<String> sample) {
        final List<MappingProblem> problems = new ArrayList<>();
        final MappingProbe probe = new MappingProbe(mapping);
        final List<XdmNode> records = new ArrayList<>();
        sample.forEach(document -> records.addAll(probe.records(document)));
        if (records.isEmpty()) {
            problems.add(new MappingProblem(MappingProblem.pointer("record"), "No element in the sample matches "
                    + "\"" + mapping.record() + "\". Name the element that is one record."));
            return problems;
        }
        final Map<String, Boolean> found = new LinkedHashMap<>();
        final Map<String, Boolean> unreadable = new HashMap<>();
        final Map<String, Set<String>> uncovered = new LinkedHashMap<>();
        int unmatched = 0;
        for (final XdmNode record : records) {
            final MappingProbe.Read read = probe.read(record);
            read.values().forEach((name, value) -> note(key("values", name), value, found, unreadable));
            noteSlots(mapping.event(), probe, read, found, unreadable, "event");
            if (!mapping.kinds().isEmpty()) {
                for (int i = 0; i < mapping.kinds().size(); i++) {
                    found.putIfAbsent(key("kinds", String.valueOf(i), "when"), false);
                }
                if (read.kind() == MappingProbe.Read.UNKNOWN) {
                    mapping.kinds().forEach(kind -> unreadable.put(
                            key("kinds", String.valueOf(mapping.kinds().indexOf(kind)), "when"), true));
                } else if (read.kind() == MappingProbe.Read.UNMATCHED) {
                    unmatched++;
                } else {
                    final String index = String.valueOf(read.kind());
                    found.put(key("kinds", index, "when"), true);
                    noteSlots(mapping.kinds().get(read.kind()).event(), probe, read, found, unreadable, "kinds",
                            index, "event");
                }
            }
            // The tables this record's event uses, each of which must have a row for the value it reads here
            final Set<String> used = probe.tablesUsedBy(probe.eventOf(read.kind()));
            read.inputs().forEach((name, value) -> {
                if (used.contains(name) && !covers(mapping.tables().get(name), value)) {
                    uncovered.computeIfAbsent(name, ignored -> new LinkedHashSet<>()).add(value);
                }
            });
        }
        found.forEach((key, any) -> {
            if (!any && !unreadable.getOrDefault(key, false)) {
                final String[] parts = key.split(SEPARATOR);
                final boolean test = parts[parts.length - 1].equals("when");
                problems.add(new MappingProblem(MappingProblem.pointer(parts), test
                        ? "No record of the sample is of this kind. Describe only the kinds of record the sample "
                          + "holds; a record no kind matches is skipped as \"unmatched\"."
                        : "This finds nothing in any record of the sample. Check the field's name against the "
                          + "sample, and read only fields the sample holds."));
            }
        });
        uncovered.forEach((name, values) -> problems.add(new MappingProblem(MappingProblem.pointer("tables", name,
                "rows"), "The sample holds " + quoted(values) + ", which no row covers, so those records would "
                + "fall to \"otherwise\". Add a row for each value the sample holds; \"otherwise\" is for values "
                + "it does not.")));
        if (unmatched > 0) {
            problems.add(new MappingProblem(MappingProblem.pointer("kinds"), unmatched + " record(s) of the "
                    + "sample match no kind, so they would be skipped as \"unmatched\". Add a kind for each kind of "
                    + "record the sample holds."));
        }
        return problems;
    }

    /// @return Whether a table has a row for a value.
    private static boolean covers(final Table table, final String value) {
        for (final String code : table.rows().keySet()) {
            final boolean matches = switch (table.match()) {
                case EQUALS -> value.equals(code);
                case CONTAINS -> value.contains(code);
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
                                  final String... where) {
        slots.forEach((path, slot) -> {
            if (!slot.isRemaining() && !slot.expression().startsWith("$")) {
                final String[] parts = Arrays.copyOf(where, where.length + 1);
                parts[where.length] = path;
                note(key(parts), probe.evaluate(slot.expression(), read.record(), read.bound()), found,
                        unreadable);
            }
        });
    }

    /// @return A key for the found map that keeps the parts of a JSON pointer apart.
    private static String key(final String... parts) {
        return String.join(SEPARATOR, parts);
    }

    private static void note(final String key,
                             final Optional<XdmValue> value,
                             final Map<String, Boolean> found,
                             final Map<String, Boolean> unreadable) {
        if (value.isEmpty()) {
            unreadable.put(key, true);
            found.putIfAbsent(key, false);
            return;
        }
        final boolean any = !MappingProbe.string(value.get()).isBlank();
        found.merge(key, any, Boolean::logicalOr);
    }
}
