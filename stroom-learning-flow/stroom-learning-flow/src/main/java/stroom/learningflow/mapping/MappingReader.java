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

import stroom.learningflow.mapping.Mapping.Fallback;
import stroom.learningflow.mapping.Mapping.Input;
import stroom.learningflow.mapping.Mapping.InputKind;
import stroom.learningflow.mapping.Mapping.Kind;
import stroom.learningflow.mapping.Mapping.Match;
import stroom.learningflow.mapping.Mapping.Slot;
import stroom.learningflow.mapping.Mapping.Table;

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
    private static final Set<String> PARTS = Set.of("input", "record", "values", "tables", "event", "kinds",
            "unmatched");
    /// Parts the language will have, but does not yet.
    private static final Set<String> LATER = Set.of("patterns", "noValue");
    private static final Set<String> KIND_PARTS = Set.of("name", "when", "event", "skip");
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
        final Map<String, Slot> event = slots(root.get("event"), kinds.isEmpty() && !root.has("kinds"), problems,
                "event");
        final Fallback unmatched = unmatched(root.get("unmatched"), root.has("kinds"), problems);
        for (final String name : tables.keySet()) {
            if (values.containsKey(name)) {
                problems.add(new MappingProblem(MappingProblem.pointer("tables", name), "A value is also "
                        + "called \"" + name + "\". Give the table a name of its own."));
            }
        }
        if (!problems.isEmpty() || input == null || record == null) {
            return new Read(null, problems);
        }
        return new Read(new Mapping(input, record, values, tables, event, kinds, unmatched), List.of());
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
                    + "\"Logon\"}, \"otherwise\": {\"skip\": \"an action the sample did not hold\"}}}."));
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
            problems.add(new MappingProblem(at, "A table is an object with \"from\", \"rows\" and "
                                                + "\"otherwise\"."));
            return Optional.empty();
        }
        final int before = problems.size();
        for (final Map.Entry<String, JsonNode> entry : node.properties()) {
            final String part = entry.getKey();
            if (!TABLE_PARTS.contains(part)) {
                problems.add(new MappingProblem(MappingProblem.pointer("tables", name, part), "\"" + part
                        + "\" is not part of a table. A table has \"from\", \"match\", \"rows\" and "
                        + "\"otherwise\"."));
            }
        }
        final String from = text(node.get("from"), MappingProblem.pointer("tables", name, "from"),
                "the value the table reads, e.g. \"$action\"", problems);
        final Match match = match(node.get("match"), name, problems);
        final Map<String, String> rows = rows(node.get("rows"), name, problems);
        final Fallback otherwise = otherwise(node.get("otherwise"), name, problems);
        if (problems.size() > before || from == null || match == null || otherwise == null) {
            return Optional.empty();
        }
        return Optional.of(new Table(from, match, rows, otherwise));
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

    private static Fallback otherwise(final JsonNode node,
                                      final String table,
                                      final List<MappingProblem> problems) {
        final String at = MappingProblem.pointer("tables", table, "otherwise");
        final String how = "Say what a value the sample did not hold means: {\"skip\": \"why\"} to declare the "
                           + "record skipped, or {\"value\": \"…\"} to give a stated value. Skip unless you are "
                           + "sure what an unseen value means.";
        if (node == null) {
            problems.add(new MappingProblem(at, "The table has no \"otherwise\". " + how));
            return null;
        }
        if (!node.isObject() || node.size() != 1 || !(node.has("skip") || node.has("value"))
            || !node.elements().next().isValueNode() || node.elements().next().isNull()) {
            problems.add(new MappingProblem(at, "\"otherwise\" has exactly one of \"skip\" or \"value\". " + how));
            return null;
        }
        if (node.has("skip")) {
            final String reason = node.get("skip").asText().strip();
            if (reason.isEmpty()) {
                problems.add(new MappingProblem(at, "Give the reason a record is skipped, e.g. {\"skip\": \"an "
                        + "action the sample did not hold\"}."));
                return null;
            }
            return Fallback.skip(reason);
        }
        return Fallback.value(node.get("value").asText());
    }

    /// Reads an object of event-logging paths and what each holds.
    ///
    /// @param node     The object, or null.
    /// @param required Whether it must be there and hold at least one path.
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
            problems.add(new MappingProblem(MappingProblem.pointer(at), "This needs an \"event\": an object of "
                    + "event-logging paths and what each holds, e.g. "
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
                        + "\"'Logon'\", or {\"remaining\": \"data\"} for the record's fields not used anywhere "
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
                    + "record, each {\"name\": …, \"when\": an XPath test, \"event\": {…}} or {\"name\": …, "
                    + "\"when\": …, \"skip\": \"why\"}."));
            return kinds;
        }
        final Set<String> names = new HashSet<>();
        for (int i = 0; i < node.size(); i++) {
            final String index = String.valueOf(i);
            final JsonNode kind = node.get(i);
            final int before = problems.size();
            if (!kind.isObject()) {
                problems.add(new MappingProblem(MappingProblem.pointer("kinds", index), "A kind is an object with "
                        + "\"name\", \"when\", and either \"event\" or \"skip\"."));
                continue;
            }
            for (final Map.Entry<String, JsonNode> entry : kind.properties()) {
                if (!KIND_PARTS.contains(entry.getKey())) {
                    problems.add(new MappingProblem(MappingProblem.pointer("kinds", index, entry.getKey()), "\""
                            + entry.getKey() + "\" is not part of a kind. A kind has \"name\", \"when\", and "
                            + "either \"event\" or \"skip\"."));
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
            if (skips == kind.has("event")) {
                problems.add(new MappingProblem(MappingProblem.pointer("kinds", index), "A kind has either an "
                        + "\"event\" (the part of the event its records become) or a \"skip\" (why its records "
                        + "are not events), not both or neither."));
            }
            final String skip = skips
                    ? text(kind.get("skip"), MappingProblem.pointer("kinds", index, "skip"), "why the kind's "
                                                                                         + "records are skipped",
                            problems)
                    : null;
            final Map<String, Slot> event = skips
                    ? Map.of()
                    : slots(kind.get("event"), true, problems, "kinds", index, "event");
            if (problems.size() == before && name != null && when != null) {
                kinds.add(new Kind(name, when, event, skip));
            }
        }
        return kinds;
    }

    private static Fallback unmatched(final JsonNode node, final boolean kinds, final List<MappingProblem> problems) {
        final String at = MappingProblem.pointer("unmatched");
        if (!kinds) {
            if (node != null) {
                problems.add(new MappingProblem(at, "\"unmatched\" says what a record no kind matches becomes, "
                        + "so it needs \"kinds\"."));
            }
            return null;
        }
        if (node == null || !node.isObject() || node.size() != 1 || !node.has("skip")
            || !node.get("skip").isTextual() || node.get("skip").asText().isBlank()) {
            problems.add(new MappingProblem(at, "With kinds, say what a record no kind matches becomes: "
                    + "{\"skip\": \"why\"}, e.g. {\"skip\": \"a kind of record the sample did not hold\"}."));
            return null;
        }
        return Fallback.skip(node.get("skip").asText().strip());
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
        return List.of("input", "record", "values", "tables", "event", "kinds", "unmatched").stream()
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
