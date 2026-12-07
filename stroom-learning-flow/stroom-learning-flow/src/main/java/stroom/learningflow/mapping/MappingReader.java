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

import stroom.learningflow.mapping.Mapping.Input;
import stroom.learningflow.mapping.Mapping.InputKind;
import stroom.learningflow.mapping.Mapping.Kind;
import stroom.learningflow.mapping.Mapping.Match;
import stroom.learningflow.mapping.Mapping.Slot;
import stroom.learningflow.mapping.Mapping.Table;
import stroom.learningflow.mapping.Mapping.Time;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/// Reads the JSON a model wrote into a [Mapping], or into the problems that stop it being one.
///
/// It reads the JSON tree by hand rather than binding it to classes, so that every problem can say exactly
/// where it is and what to write instead, in words written for the model. Every problem is found, not just
/// the first, so that one more candidate can put them all right.
///
/// This checks the mapping's shape only: the parts it may have and what each holds. Whether its XPath reads,
/// whether its names refer to anything and whether its paths are in the target schema are checked by
/// [MappingExpressions] and [MappingValidator].
public final class MappingReader {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

    /// The parts a mapping may have in this version of the language.
    /// What a record becomes, below the target schema's record element. It was once called "event", which
    /// is still read, since a mapping stored with a translation keeps the name it was written with.
    static final String OUTPUT = "output";
    private static final String OLD_OUTPUT = "event";
    private static final Set<String> PARTS = Set.of("input", "record", "values", "tables", OUTPUT, OLD_OUTPUT,
            "kinds", "unmatched", "time");
    /// Parts the language will have, but does not yet.
    private static final Set<String> LATER = Set.of("patterns", "noValue");
    private static final Set<String> KIND_PARTS = Set.of("name", "when", OUTPUT, OLD_OUTPUT, "skip", "time");
    /// The only thing `otherwise` and `unmatched` may say.
    private static final String RELEARN = "relearn";
    /// What a kind has, for the messages that say so.
    private static final String KIND_HAS = "\"name\", \"when\", and either \"" + OUTPUT + "\" or \"skip\".";
    /// That a kind may have a time of its own.
    private static final String KIND_TIME = " A kind whose records write their time differently from the "
                                            + "others may also have a \"time\" of its own, used for its records "
                                            + "in place of the mapping's.";
    private static final Set<String> TIME_PARTS = Set.of("from", "pattern", "to");
    private static final Set<String> TABLE_PARTS = Set.of("from", "match", "rows", "otherwise");
    /// A name a value or table may have: it becomes an XSLT variable, so it must be an XML name without a
    /// colon.
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_.-]*");

    private MappingReader() {
    }

    /// Reads a mapping.
    ///
    /// @param json The JSON the model wrote.
    /// @return The mapping, or the problems that stop it being one.
    public static Read read(final String json) {
        final List<MappingProblem> problems = new ArrayList<>();
        final JsonNode root;
        try {
            root = MAPPER.readTree(json == null
                    ? ""
                    : json);
        } catch (final JsonProcessingException e) {
            problems.add(new MappingProblem("", "The reply is not valid JSON: " + e.getOriginalMessage()
                                                + ". Reply with one JSON object."));
            return new Read(null, problems);
        }
        if (root == null || !root.isObject()) {
            problems.add(new MappingProblem("", "A mapping is one JSON object, with the parts "
                                                + String.join(", ", ordered(PARTS)) + "."));
            return new Read(null, problems);
        }
        for (final Map.Entry<String, JsonNode> part : root.properties()) {
            final String name = part.getKey();
            if (LATER.contains(name)) {
                problems.add(new MappingProblem(MappingProblem.pointer(name), "\"" + name + "\" is not yet "
                        + "part of the language. Use values, tables and kinds."));
            } else if (!PARTS.contains(name)) {
                problems.add(new MappingProblem(MappingProblem.pointer(name), "\"" + name + "\" is not part of "
                        + "a mapping. A mapping has only these parts: " + String.join(", ", ordered(PARTS))
                        + "."));
            }
        }
        final Input input = input(root.get("input"), problems);
        final String record = text(root.get("record"), MappingProblem.pointer("record"),
                "the element that is one record, e.g. \"record\"", problems);
        final Map<String, String> values = values(root.get("values"), problems);
        final Map<String, Table> tables = tables(root.get("tables"), problems);
        final List<Kind> kinds = kinds(root.get("kinds"), problems);
        final String output = outputKey(root, MappingProblem.pointer(OUTPUT), problems);
        final Map<String, Slot> event = slots(root.get(output), kinds.isEmpty() && !root.has("kinds"), problems,
                output);
        relearn(root.get("unmatched"), MappingProblem.pointer("unmatched"), "a record no kind matches", problems);
        final Time time = time(root.get("time"), problems, "time");
        for (final String name : tables.keySet()) {
            if (values.containsKey(name)) {
                problems.add(new MappingProblem(MappingProblem.pointer("tables", name), "A value is also "
                        + "called \"" + name + "\". Give the table a name of its own."));
            }
        }
        if (!problems.isEmpty() || input == null || record == null) {
            return new Read(null, problems);
        }
        return new Read(new Mapping(input, record, values, tables, event, kinds, time), List.of());
    }

    private static Input input(final JsonNode node, final List<MappingProblem> problems) {
        final String pointer = MappingProblem.pointer("input");
        final String text = text(node, pointer, "\"records:2\", \"json\", or \"xml\" followed by the records' "
                                                + "namespace", problems);
        if (text == null) {
            return null;
        }
        final String trimmed = text.strip();
        if (trimmed.equals(Input.RECORDS)) {
            return new Input(InputKind.RECORDS, Input.RECORDS);
        }
        if (trimmed.equals("json")) {
            return new Input(InputKind.JSON, Input.JSON);
        }
        if (trimmed.equals("xml") || trimmed.startsWith("xml ")) {
            return new Input(InputKind.XML, trimmed.substring(3).strip());
        }
        problems.add(new MappingProblem(pointer, "\"" + text + "\" is not a kind of input. Write \"records:2\" "
                + "for Data Splitter records, \"json\" for JSON, or \"xml\" followed by the records' "
                + "namespace, e.g. \"xml urn:example:audit:1\"."));
        return null;
    }

    private static Map<String, String> values(final JsonNode node, final List<MappingProblem> problems) {
        final Map<String, String> values = new LinkedHashMap<>();
        if (node == null) {
            return values;
        }
        final String pointer = MappingProblem.pointer("values");
        if (!node.isObject()) {
            problems.add(new MappingProblem(pointer, "\"values\" is an object of names and XPath expressions, "
                    + "e.g. {\"action\": \"data[@name='action']/@value\"}."));
            return values;
        }
        node.properties().forEach(field -> {
            final String at = MappingProblem.pointer("values", field.getKey());
            name(field.getKey(), at, problems);
            final String expression = text(field.getValue(), at, "an XPath expression", problems);
            if (expression != null) {
                values.put(field.getKey(), expression);
            }
        });
        return values;
    }

    private static Map<String, Table> tables(final JsonNode node, final List<MappingProblem> problems) {
        final Map<String, Table> tables = new LinkedHashMap<>();
        if (node == null) {
            return tables;
        }
        if (!node.isObject()) {
            problems.add(new MappingProblem(MappingProblem.pointer("tables"), "\"tables\" is an object of "
                    + "names and tables, e.g. {\"authAction\": {\"from\": \"$action\", \"rows\": {\"LOGON\": "
                    + "\"Logon\"}}}."));
            return tables;
        }
        node.properties().forEach(field -> {
            final String at = MappingProblem.pointer("tables", field.getKey());
            name(field.getKey(), at, problems);
            table(field.getValue(), field.getKey(), problems).ifPresent(table -> tables.put(field.getKey(), table));
        });
        return tables;
    }

    private static Optional<Table> table(final JsonNode node, final String name, final List<MappingProblem> problems) {
        final String at = MappingProblem.pointer("tables", name);
        if (!node.isObject()) {
            problems.add(new MappingProblem(at, "A table is an object with \"from\" and \"rows\"."));
            return Optional.empty();
        }
        final int before = problems.size();
        for (final Map.Entry<String, JsonNode> entry : node.properties()) {
            final String part = entry.getKey();
            if (!TABLE_PARTS.contains(part)) {
                problems.add(new MappingProblem(MappingProblem.pointer("tables", name, part), "\"" + part
                        + "\" is not part of a table. A table has \"from\", \"rows\" and, where it is not "
                        + "\"equals\", \"match\"."));
            }
        }
        final String from = text(node.get("from"), MappingProblem.pointer("tables", name, "from"),
                "the value the table reads, e.g. \"$action\"", problems);
        final Match match = match(node.get("match"), name, problems);
        final Map<String, String> rows = rows(node.get("rows"), name, problems);
        relearn(node.get("otherwise"), MappingProblem.pointer("tables", name, "otherwise"),
                "a value no row matches", problems);
        if (problems.size() > before || from == null || match == null) {
            return Optional.empty();
        }
        return Optional.of(new Table(from, match, rows));
    }

    private static Match match(final JsonNode node, final String table, final List<MappingProblem> problems) {
        if (node == null) {
            return Match.EQUALS;
        }
        final String text = node.isTextual()
                ? node.asText()
                : "";
        if (text.equals("equals")) {
            return Match.EQUALS;
        }
        if (text.equals("contains")) {
            return Match.CONTAINS;
        }
        problems.add(new MappingProblem(MappingProblem.pointer("tables", table, "match"), "\"match\" is "
                + "\"equals\" (the value is the row's code) or \"contains\" (the value contains it). Leave it out "
                + "for \"equals\"."));
        return null;
    }

    private static Map<String, String> rows(final JsonNode node,
                                            final String table,
                                            final List<MappingProblem> problems) {
        final Map<String, String> rows = new LinkedHashMap<>();
        final String at = MappingProblem.pointer("tables", table, "rows");
        if (node == null || !node.isObject() || node.isEmpty()) {
            problems.add(new MappingProblem(at, "A table needs \"rows\": an object of each code the sample "
                    + "holds and what it means, e.g. {\"LOGON\": \"Logon\", \"LOGOFF\": \"Logoff\"}."));
            return rows;
        }
        node.properties().forEach(field -> {
            if (field.getValue().isValueNode() && !field.getValue().isNull()) {
                rows.put(field.getKey(), field.getValue().asText());
            } else {
                problems.add(new MappingProblem(MappingProblem.pointer("tables", table, "rows", field.getKey()),
                        "A row gives a plain value, such as \"Logon\" or \"true\", not an object or a list."));
            }
        });
        return rows;
    }

    /// Reads where a record's time is: `{"from": "…"}`, with a `"pattern"` only where the model was asked
    /// to choose one.
    // Reads a time, the mapping's or a kind's, whose pointer is "where"
    private static Time time(final JsonNode node, final List<MappingProblem> problems, final String... where) {
        if (node == null) {
            return null;
        }
        final String at = MappingProblem.pointer(where);
        final String how = "\"time\" says which field holds the time, exactly as written, e.g. {\"from\": "
                           + "\"data[@name='time']/@value\"}. Stroom works out how it is written, its year and "
                           + "its time zone.";
        if (!node.isObject()) {
            problems.add(new MappingProblem(at, how));
            return null;
        }
        for (final Map.Entry<String, JsonNode> entry : node.properties()) {
            if (!TIME_PARTS.contains(entry.getKey())) {
                problems.add(new MappingProblem(MappingProblem.pointer(below(where, entry.getKey())), "\""
                        + entry.getKey() + "\" is not part of \"time\". " + how));
            }
        }
        final String from = text(node.get("from"), MappingProblem.pointer(below(where, "from")),
                "the field that holds the time, e.g. \"data[@name='time']/@value\"", problems);
        final JsonNode to = node.get("to");
        if (to != null && (!to.isTextual() || to.asText().isBlank())) {
            problems.add(new MappingProblem(MappingProblem.pointer(below(where, "to")), "\"to\" is the path of the "
                    + "element the time goes in, below the record element, e.g. \"EventTime/TimeCreated\"."));
            return null;
        }
        final JsonNode pattern = node.get("pattern");
        if (pattern != null && (!pattern.isTextual() || pattern.asText().isBlank())) {
            problems.add(new MappingProblem(MappingProblem.pointer(below(where, "pattern")), "\"pattern\" is one of "
                    + "the forms Stroom offered, as text. Leave it out unless Stroom asked you to choose."));
            return null;
        }
        return from == null
                ? null
                : new Time(from, pattern == null
                        ? null
                        : pattern.asText(), to == null
                        ? null
                        : to.asText().strip());
    }

    /// Checks an `otherwise` or `unmatched`, which may be left out and is otherwise always "relearn": the
    /// sample did not show what it covers, so the mapping does not guess. A mapping written for the older
    /// language, which skipped or gave a value, is told why that has gone.
    ///
    /// @param node     The part, or null where it is left out.
    /// @param at       Its pointer.
    /// @param covers   What it covers, e.g. "a value no row matches".
    /// @param problems Where problems go.
    private static void relearn(final JsonNode node,
                                final String at,
                                final String covers,
                                final List<MappingProblem> problems) {
        if (node == null || (node.isTextual() && RELEARN.equals(node.asText().strip()))) {
            return;
        }
        problems.add(new MappingProblem(at, "What becomes of " + covers + " is not yours to decide: the sample "
                + "did not show it, so Stroom holds the stream and relearns with it. Leave this out, or write \""
                + RELEARN + "\". Describe every value and record the sample holds."));
    }

    /// Reads an object of event-logging paths and what each holds.
    ///
    /// @param node     The object, or null.
    /// @param required Whether it must be there and hold at least one path. A kind's output need not: it may
    ///                 add nothing to what every kind shares.
    /// @param problems Where problems go.
    /// @param at       The parts of the pointer to the object, e.g. `event` or `kinds`, `0`, `event`.
    private static Map<String, Slot> slots(final JsonNode node,
                                           final boolean required,
                                           final List<MappingProblem> problems,
                                           final String... at) {
        final Map<String, Slot> event = new LinkedHashMap<>();
        if (node == null && !required) {
            return event;
        }
        if (node == null || !node.isObject() || (required && node.isEmpty())) {
            problems.add(new MappingProblem(MappingProblem.pointer(at), "This needs an \"output\": an object of "
                    + "the target's paths and what each holds, e.g. "
                    + "{\"EventDetail/Authenticate/Action\": \"$authAction\"}."));
            return event;
        }
        node.properties().forEach(field -> {
            final String[] parts = Arrays.copyOf(at, at.length + 1);
            parts[at.length] = field.getKey();
            final String slotAt = MappingProblem.pointer(parts);
            final JsonNode value = field.getValue();
            if (value.isTextual() && !value.asText().isBlank()) {
                event.put(field.getKey(), Slot.of(value.asText()));
            } else if (value.isObject() && value.size() == 1 && value.has("remaining")
                       && value.get("remaining").isTextual()) {
                event.put(field.getKey(), Slot.remaining(value.get("remaining").asText()));
            } else {
                problems.add(new MappingProblem(slotAt, "A path holds an XPath expression, such as \"$user\" or "
                        + "\"'Logon'\", or {\"remaining\": \"*\"} for the record's fields not used anywhere "
                        + "else."));
            }
        });
        return event;
    }

    private static List<Kind> kinds(final JsonNode node, final List<MappingProblem> problems) {
        final List<Kind> kinds = new ArrayList<>();
        if (node == null) {
            return kinds;
        }
        if (!node.isArray() || node.isEmpty()) {
            problems.add(new MappingProblem(MappingProblem.pointer("kinds"), "\"kinds\" is a list of kinds of "
                    + "record, each {\"name\": …, \"when\": an XPath test, \"" + OUTPUT + "\": {…}} or "
                    + "{\"name\": …, \"when\": …, \"skip\": \"why\"}." + KIND_TIME));
            return kinds;
        }
        final Set<String> names = new HashSet<>();
        for (int i = 0; i < node.size(); i++) {
            final String index = String.valueOf(i);
            final JsonNode kind = node.get(i);
            final int before = problems.size();
            if (!kind.isObject()) {
                problems.add(new MappingProblem(MappingProblem.pointer("kinds", index), "A kind is an object with "
                        + KIND_HAS + KIND_TIME));
                continue;
            }
            for (final Map.Entry<String, JsonNode> entry : kind.properties()) {
                if (!KIND_PARTS.contains(entry.getKey())) {
                    problems.add(new MappingProblem(MappingProblem.pointer("kinds", index, entry.getKey()), "\""
                            + entry.getKey() + "\" is not part of a kind. A kind has " + KIND_HAS
                            + KIND_TIME));
                }
            }
            final String name = text(kind.get("name"), MappingProblem.pointer("kinds", index, "name"),
                    "the kind's name, e.g. \"logon\"", problems);
            if (name != null) {
                name(name, MappingProblem.pointer("kinds", index, "name"), problems);
                if (!names.add(name)) {
                    problems.add(new MappingProblem(MappingProblem.pointer("kinds", index, "name"), "Another kind "
                            + "is called \"" + name + "\". Give each kind a name of its own."));
                }
            }
            final String when = text(kind.get("when"), MappingProblem.pointer("kinds", index, "when"),
                    "an XPath test that picks out this kind's records, e.g. \"$eventId = ('4624', '4634')\"",
                    problems);
            final boolean skips = kind.has("skip");
            final String output = outputKey(kind, MappingProblem.pointer("kinds", index, OUTPUT), problems);
            if (skips == kind.has(output)) {
                problems.add(new MappingProblem(MappingProblem.pointer("kinds", index), "A kind has either an "
                        + "\"output\" (what its records become, beyond what every kind shares) or a \"skip\" "
                        + "(why its records are not written), not both or neither."));
            }
            final String skip = skips
                    ? text(kind.get("skip"), MappingProblem.pointer("kinds", index, "skip"), "why the kind's "
                                                                                         + "records are skipped",
                            problems)
                    : null;
            final Map<String, Slot> event = skips
                    ? Map.of()
                    // A kind may add nothing to what every kind shares (LF18D's model wrote {} and was told only
                    // that an output was needed); what such an event then lacks, the required-children check
                    // says
                    : slots(kind.get(output), false, problems, "kinds", index, output);
            final Time time = time(kind.get("time"), problems, "kinds", index, "time");
            if (skips && kind.has("time")) {
                problems.add(new MappingProblem(MappingProblem.pointer("kinds", index, "time"), "A kind that "
                        + "skips its records writes no time. Leave \"time\" out of it."));
            }
            if (problems.size() == before && name != null && when != null) {
                kinds.add(new Kind(name, when, event, skip, time));
            }
        }
        return kinds;
    }

    // The pointer's parts for a part below "where"
    private static String[] below(final String[] where, final String part) {
        final String[] parts = Arrays.copyOf(where, where.length + 1);
        parts[where.length] = part;
        return parts;
    }

    // The key what a record becomes is under: "output", or the older "event" where only that is given
    private static String outputKey(final JsonNode node, final String at, final List<MappingProblem> problems) {
        if (node.has(OUTPUT) && node.has(OLD_OUTPUT)) {
            problems.add(new MappingProblem(at, "\"" + OLD_OUTPUT + "\" is the older name of \"" + OUTPUT
                    + "\". Give only \"" + OUTPUT + "\"."));
        }
        return node.has(OUTPUT) || !node.has(OLD_OUTPUT)
                ? OUTPUT
                : OLD_OUTPUT;
    }

    private static void name(final String name, final String at, final List<MappingProblem> problems) {
        if (!NAME.matcher(name).matches()) {
            problems.add(new MappingProblem(at, "\"" + name + "\" cannot be a name: it is used as $" + name
                    + ", so it must start with a letter and hold only letters, digits, '_', '.' and '-'."));
        }
    }

    private static String text(final JsonNode node,
                               final String at,
                               final String what,
                               final List<MappingProblem> problems) {
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            problems.add(new MappingProblem(at, "Expected " + what + "."));
            return null;
        }
        return node.asText();
    }

    private static List<String> ordered(final Set<String> parts) {
        return List.of("input", "record", "values", "tables", OUTPUT, "time", "kinds", "unmatched").stream()
                .filter(parts::contains)
                .toList();
    }


    // --------------------------------------------------------------------------------


    /// The result of reading a mapping.
    ///
    /// @param mapping  The mapping, or null where there are problems.
    /// @param problems What stops the JSON being a mapping; empty where it is one.
    public record Read(Mapping mapping, List<MappingProblem> problems) {

        public Read {
            problems = List.copyOf(problems);
        }

        /// @return Whether the JSON is a mapping.
        public boolean isMapping() {
            return mapping != null;
        }
    }
}
