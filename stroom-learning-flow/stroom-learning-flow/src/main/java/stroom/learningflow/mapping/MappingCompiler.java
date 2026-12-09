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
import stroom.learningflow.scoring.DeclaredSkips;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.util.shared.NullSafe;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/// Writes the XSLT 2.0 stylesheet a validated [Mapping] means.
///
/// The stylesheet has one template for the record. In it, each value and each table becomes a variable, in
/// the order the mapping wrote them, so the XPath the model wrote is copied in unchanged and reads as a
/// person's would. A table becomes the `if … else if … else` chain the model is not allowed to write
/// itself, ending in an empty sequence. A record whose value no row of a table its event uses matches, or
/// that no kind matches, is marked unexpected ([DeclaredSkips#UNEXPECTED]) instead of becoming an event: the
/// sample did not show it, so serving holds the stream and relearns rather than guess. A kind that skips
/// describes records the sample did show, and is declared skipped ([DeclaredSkips]) with its reason.
///
/// The event is written in the order its schema requires, whatever order the mapping listed its paths in,
/// and an element whose value is empty is left out rather than written empty.
///
/// The record's time is read with `stroom:format-date` in the form settled from the sample ([TimeForms]),
/// in the stream's resolved time zone (`stroom:meta('ResolvedTimeZone')`, UTC where there is none) unless
/// the time carries its own offset. A record with no time, or one written in another form, is marked
/// unexpected: the call is guarded by what the form looks like, so it is never made on a time it cannot
/// read.
///
/// The compiler trusts its input: a mapping must have passed [MappingValidator] first. The stylesheet
/// declares no `xsl:mode`, because every learned stylesheet is made strict about template ties when it is
/// run (`TemplateTies`).
public final class MappingCompiler {

    /// The variable holding the record's time as `EventTime/TimeCreated` takes it.
    private static final String TIME = "lfm:time";
    /// The variable holding the record's time as the record writes it.
    private static final String TIME_IN = "lfm:time.in";

    /// The namespace of the compiler's own names (its internal variables, and the embedded mapping), so that
    /// none of them can clash with a name the mapping chose.
    public static final String NAMESPACE = "learningflow:mapping";

    private static final String XSI = "http://www.w3.org/2001/XMLSchema-instance";
    private static final String INDENT = "  ";
    /// A field a record names with `[@name='…']` or `[@key='…']`, which "remaining" leaves out.
    private static final Pattern NAMED = Pattern.compile("@(?:name|key)\\s*(?:=|eq)\\s*(['\"])(.*?)\\1");
    /// What `remaining` names to list every field of the record, whatever its element and depth.
    static final String ANY_FIELD = "*";
    /// A relative path an expression reads: names and attributes joined by `/`, not followed by `(`, so not a
    /// function's name, and not preceded by a character that would make it part of something else.
    private static final Pattern PATH = Pattern.compile(
            "(?<![\\w.:@/#-])(@?[A-Za-z_][\\w.-]*(?:#\\d+#)?(?:\\s*/\\s*@?[A-Za-z_][\\w.-]*(?:#\\d+#)?)*)"
            + "(?![\\w.#-]|\\s*\\(|\\s*::)");
    /// The attributes that name a plain XML element holding text, as Windows names `<Data Name="IpPort">`.
    private static final List<String> NAMING_ATTRIBUTES = List.of("Name", "name", "key");
    /// A predicate choosing a plain XML field by the attribute that names it, `[@Name='IpPort']`.
    private static final Pattern NAMING_PREDICATE = Pattern.compile(
            "\\[\\s*@(?:Name|name|key)\\s*(?:=|eq)\\s*(['\"])(.*?)\\1\\s*]");
    /// Where a naming predicate was set aside in a path, holding its index.
    private static final Pattern MARKER = Pattern.compile("#(\\d+)#");
    /// A reference to a value or table, `$name`.
    private static final Pattern REFERENCE = Pattern.compile("\\$([A-Za-z_][\\w.-]*)");

    private MappingCompiler() {
    }

    /// Compiles a mapping.
    ///
    /// @param mapping The mapping, validated.
    /// @param profile The target schema's profile.
    /// @return The stylesheet.
    public static String compile(final Mapping mapping, final TargetProfile profile) {
        final StringBuilder out = new StringBuilder();
        final String target = profile.schema().namespaceURI();
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<xsl:stylesheet version=\"2.0\"\n")
                .append("                xmlns:xsl=\"").append(AiXsltAllowList.XSLT_NAMESPACE).append("\"\n")
                .append("                xmlns=\"").append(attribute(target)).append("\"\n")
                .append("                xmlns:xsi=\"").append(XSI).append("\"\n")
                .append("                xmlns:xs=\"").append(AiXsltAllowList.SCHEMA_NAMESPACE).append("\"\n")
                .append("                xmlns:stroom=\"").append(AiXsltAllowList.STROOM_NAMESPACE).append("\"\n")
                .append("                xmlns:lfm=\"").append(NAMESPACE).append("\"\n")
                .append("                xpath-default-namespace=\"").append(attribute(mapping.input().namespace()))
                .append("\"\n")
                .append("                exclude-result-prefixes=\"xs stroom lfm\">\n\n");
        root(mapping, profile, out);
        record(mapping, profile, out);
        out.append("</xsl:stylesheet>\n");
        return out.toString();
    }

    private static void root(final Mapping mapping, final TargetProfile profile, final StringBuilder out) {
        final String select = mapping.record().startsWith("/")
                ? mapping.record()
                : "//" + mapping.record();
        out.append(INDENT).append("<xsl:template match=\"/\">\n")
                .append(INDENT.repeat(2)).append('<').append(profile.schema().rootElement());
        if (profile.schema().isEventLogging()) {
            out.append(" xsi:schemaLocation=\"").append(attribute(profile.schema().schemaLocation()))
                    .append("\" Version=\"").append(attribute(profile.schema().version())).append('"');
        }
        out.append(">\n")
                .append(INDENT.repeat(3)).append("<xsl:apply-templates select=\"").append(attribute(select))
                .append("\"/>\n")
                .append(INDENT.repeat(2)).append("</").append(profile.schema().rootElement()).append(">\n")
                .append(INDENT).append("</xsl:template>\n\n");
    }

    private static void record(final Mapping mapping, final TargetProfile profile, final StringBuilder out) {
        out.append(INDENT).append("<xsl:template match=\"").append(attribute(mapping.record())).append("\">\n");
        final String in = INDENT.repeat(2);
        mapping.values().forEach((name, expression) -> variable(in, name, expression, out));
        mapping.tables().forEach((name, table) -> {
            variable(in, "lfm:from." + name, joined(table.from()), out);
            variable(in, name, chain(name, table), out);
        });
        final TimeVariables time = timeVariables(mapping.time(), "", in, out);
        // One variable per slot, the shared part's first, then each kind's. What a remaining slot lists
        // depends on what the event leaves out, which differs from kind to kind, so a shared one is declared
        // in each kind
        final Map<String, Slot> eachKind = mapping.kinds().isEmpty()
                ? Map.of()
                : remainingOf(mapping.event());
        final Map<String, Slot> once = new LinkedHashMap<>(mapping.event());
        once.keySet().removeAll(eachKind.keySet());
        final Map<String, String> shared = slotVariables(once, "", mapping, null, in, out);
        if (mapping.kinds().isEmpty()) {
            event(mapping, profile, mapping.event(), shared, time, in, out);
        } else {
            out.append(in).append("<xsl:choose>\n");
            for (int i = 0; i < mapping.kinds().size(); i++) {
                final Kind kind = mapping.kinds().get(i);
                out.append(in).append(INDENT).append("<xsl:when test=\"").append(attribute(kind.when()))
                        .append("\">\n");
                if (kind.skips()) {
                    skipped(in + INDENT.repeat(2), "kind " + kind.name() + ": " + kind.skip(), out);
                } else {
                    final Map<String, String> slots = new LinkedHashMap<>(shared);
                    final StringBuilder inner = new StringBuilder();
                    // A kind with a time of its own reads it into variables of its own
                    final TimeVariables kindTime = kind.time() == null
                            ? time
                            : timeVariables(kind.time(), "." + i, in + INDENT.repeat(2), inner);
                    slots.putAll(slotVariables(eachKind, i + ".shared.", mapping, kind, in + INDENT.repeat(2),
                            inner));
                    slots.putAll(slotVariables(kind.event(), i + ".", mapping, kind, in + INDENT.repeat(2),
                            inner));
                    out.append(inner);
                    event(mapping, profile, mapping.eventOf(kind), slots, kindTime, in + INDENT.repeat(2), out);
                }
                out.append(in).append(INDENT).append("</xsl:when>\n");
            }
            out.append(in).append(INDENT).append("<xsl:otherwise>\n");
            unexpected(in + INDENT.repeat(2), "no kind matches the record", out);
            out.append(in).append(INDENT).append("</xsl:otherwise>\n")
                    .append(in).append("</xsl:choose>\n");
        }
        out.append(INDENT).append("</xsl:template>\n\n");
    }

    /// Declares the variables a time is read into: as the record writes it, and as its element takes it.
    ///
    /// @return The time and its variables, or null where there is no time.
    private static TimeVariables timeVariables(final Mapping.Time time,
                                               final String suffix,
                                               final String in,
                                               final StringBuilder out) {
        if (time == null) {
            return null;
        }
        final TimeVariables variables = new TimeVariables(time, TIME_IN + suffix, TIME + suffix);
        variable(in, variables.in(), "normalize-space(" + joined(time.from()) + ")", out);
        variable(in, variables.out(), time(time, variables.in()), out);
        return variables;
    }

    /// Declares a variable for each slot, holding its value as one string.
    ///
    /// @param kind The kind whose event the slots are written in, or null where the mapping has none.
    /// @return Each slot's path and the name of its variable.
    private static Map<String, String> slotVariables(final Map<String, Slot> event,
                                                     final String prefix,
                                                     final Mapping mapping,
                                                     final Kind kind,
                                                     final String in,
                                                     final StringBuilder out) {
        final Map<String, String> slots = new LinkedHashMap<>();
        int index = 0;
        for (final Map.Entry<String, Slot> slot : event.entrySet()) {
            final String variable = "lfm:slot." + prefix + index++;
            slots.put(slot.getKey(), variable);
            variable(in, variable, slot.getValue().isRemaining()
                    ? remaining(slot.getValue().remaining(), mapping, kind)
                    : joined(slot.getValue().expression()), out);
        }
        return slots;
    }

    /// @return The slots of an event that are remaining ones, in order.
    private static Map<String, Slot> remainingOf(final Map<String, Slot> event) {
        final Map<String, Slot> remaining = new LinkedHashMap<>();
        event.forEach((path, slot) -> {
            if (slot.isRemaining()) {
                remaining.put(path, slot);
            }
        });
        return remaining;
    }

    /// Writes one event, first marking the record unexpected where a table it uses has no row for the
    /// record's value.
    private static void event(final Mapping mapping,
                              final TargetProfile profile,
                              final Map<String, Slot> event,
                              final Map<String, String> slots,
                              final TimeVariables time,
                              final String in,
                              final StringBuilder out) {
        final Map<String, Slot> written = new LinkedHashMap<>(event);
        final Map<String, String> variables = new LinkedHashMap<>(slots);
        if (time != null) {
            written.put(time.time().path(), Slot.of("$" + time.out()));
            variables.put(time.time().path(), time.out());
        }
        final Node tree = tree(written, profile, mapping);
        final List<String> used = new ArrayList<>();
        for (final String table : mapping.tables().keySet()) {
            if (uses(event, table)) {
                used.add(table);
            }
        }
        if (used.isEmpty() && time == null) {
            write(tree, variables, profile, in, out);
            return;
        }
        out.append(in).append("<xsl:choose>\n");
        if (time != null) {
            out.append(in).append(INDENT).append("<xsl:when test=\"$").append(time.in()).append(" = ''\">\n");
            unexpected(in + INDENT.repeat(2), "the record has no time", out);
            out.append(in).append(INDENT).append("</xsl:when>\n")
                    .append(in).append(INDENT).append("<xsl:when test=\"$").append(time.out()).append(" = ''\">\n")
                    .append(in).append(INDENT.repeat(2)).append("<").append(DeclaredSkips.UNEXPECTED)
                    .append(" xmlns=\"").append(DeclaredSkips.NAMESPACE).append("\" reason=\"")
                    .append(attribute(template("the time \""))).append("{$").append(time.in()).append("}")
                    .append(attribute(template("\" is not written as " + time.time().pattern())))
                    .append("\"/>\n")
                    .append(in).append(INDENT).append("</xsl:when>\n");
        }
        for (final String name : used) {
            out.append(in).append(INDENT).append("<xsl:when test=\"empty($").append(name).append(")\">\n")
                    .append(in).append(INDENT.repeat(2)).append("<").append(DeclaredSkips.UNEXPECTED)
                    .append(" xmlns=\"").append(DeclaredSkips.NAMESPACE)
                    .append("\" reason=\"").append(attribute(template("table " + name + " has no row for \"")))
                    .append("{$lfm:from.").append(name).append("}").append(attribute("\""))
                    .append("\"/>\n")
                    .append(in).append(INDENT).append("</xsl:when>\n");
        }
        out.append(in).append(INDENT).append("<xsl:otherwise>\n");
        write(tree, variables, profile, in + INDENT.repeat(2), out);
        out.append(in).append(INDENT).append("</xsl:otherwise>\n")
                .append(in).append("</xsl:choose>\n");
    }

    private static void unexpected(final String in, final String reason, final StringBuilder out) {
        out.append(in).append("<").append(DeclaredSkips.UNEXPECTED).append(" xmlns=\"")
                .append(DeclaredSkips.NAMESPACE).append("\" reason=\"").append(attribute(template(reason)))
                .append("\"/>\n");
    }

    private static void skipped(final String in, final String reason, final StringBuilder out) {
        out.append(in).append("<Skipped xmlns=\"").append(DeclaredSkips.NAMESPACE).append("\" reason=\"")
                .append(attribute(template(reason))).append("\"/>\n");
    }

    /// @return Whether an event uses a table, as `$name` in an expression or `{$name}` in a path.
    private static boolean uses(final Map<String, Slot> event, final String table) {
        return Mapping.refersTo(event, table);
    }

    /// Writes an element and everything below it, leaving out each leaf whose value is empty.
    /// Whether a child must be written in its parent: one the schema requires there, or one of a choice it
    /// requires (EventSource's Device or Door). An element chosen by a table, or the child of one, is taken
    /// as required, since which element it will be is not known here.
    private static boolean required(final Node parent, final Node child, final TargetProfile profile) {
        if (TargetProfile.isChosen(parent.name) || TargetProfile.isChosen(child.name)) {
            return true;
        }
        return profile.requiredChildren(parent.name).contains(child.name)
               || profile.requiredChoices(parent.name).stream().anyMatch(choice -> choice.contains(child.name));
    }

    /// The XPath test that any value below a node is written.
    private static String anyOf(final Node node, final Map<String, String> slots) {
        final List<String> tests = new ArrayList<>();
        collect(node, slots, tests);
        return String.join(" or ", tests);
    }

    private static void collect(final Node node, final Map<String, String> slots, final List<String> tests) {
        if (node.path != null) {
            tests.add("$" + slots.get(node.path) + " != ''");
        }
        node.attributes.values().forEach(path -> tests.add("$" + slots.get(path) + " != ''"));
        node.children.values().forEach(child -> collect(child, slots, tests));
    }

    private static void write(final Node node,
                              final Map<String, String> slots,
                              final TargetProfile profile,
                              final String in,
                              final StringBuilder out) {
        final boolean chosen = TargetProfile.isChosen(node.name);
        if (chosen) {
            out.append(in).append("<xsl:element name=\"").append(node.name).append("\">\n");
        } else {
            out.append(in).append('<').append(node.name).append(">\n");
        }
        for (final Map.Entry<String, String> attribute : node.attributes.entrySet()) {
            final String variable = slots.get(attribute.getValue());
            out.append(in).append(INDENT).append("<xsl:if test=\"$").append(variable).append(" != ''\">")
                    .append("<xsl:attribute name=\"").append(attribute.getKey()).append("\" select=\"$")
                    .append(variable).append("\"/></xsl:if>\n");
        }
        for (final Node child : node.children.values()) {
            if (child.path != null && child.children.isEmpty() && child.attributes.isEmpty()) {
                final String variable = slots.get(child.path);
                out.append(in).append(INDENT).append("<xsl:if test=\"$").append(variable).append(" != ''\">");
                if (TargetProfile.isChosen(child.name)) {
                    out.append("<xsl:element name=\"").append(child.name).append("\"><xsl:value-of select=\"$")
                            .append(variable).append("\"/></xsl:element>");
                } else {
                    out.append('<').append(child.name).append("><xsl:value-of select=\"$").append(variable)
                            .append("\"/></").append(child.name).append('>');
                }
                out.append("</xsl:if>\n");
            } else if (required(node, child, profile)) {
                // Required where it is, so written even when everything below it is empty: an empty element
                // whose children are all optional is valid, and leaving it out is not
                write(child, slots, profile, in + INDENT, out);
            } else {
                // An optional parent is written only where something below it is, so that an event whose
                // values for it are all empty does not carry an empty element
                out.append(in).append(INDENT).append("<xsl:if test=\"").append(anyOf(child, slots)).append("\">\n");
                write(child, slots, profile, in + INDENT + INDENT, out);
                out.append(in).append(INDENT).append("</xsl:if>\n");
            }
        }
        if (node.path != null) {
            out.append(in).append(INDENT).append("<xsl:value-of select=\"$").append(slots.get(node.path))
                    .append("\"/>\n");
        }
        out.append(in).append(chosen
                ? "</xsl:element>\n"
                : "</" + node.name + ">\n");
    }

    /// Builds the event's elements from the mapping's paths, each element's children in schema order.
    private static Node tree(final Map<String, Slot> slots, final TargetProfile profile, final Mapping mapping) {
        final Node event = new Node(profile.record(), null);
        for (final String path : slots.keySet()) {
            Node node = event;
            final String[] steps = path.split("/");
            for (int i = 0; i < steps.length; i++) {
                final String step = steps[i];
                final boolean last = i == steps.length - 1;
                if (last && step.startsWith("@")) {
                    node.attributes.put(step.substring(1), path);
                } else {
                    node = node.children.computeIfAbsent(step, name -> new Node(name, null));
                    if (last) {
                        node.path = path;
                    }
                }
            }
        }
        order(event, profile, mapping);
        return event;
    }

    /// Puts each element's children in the order its schema requires. An element chosen by a table, whose
    /// name is not known until it runs, takes the place of the earliest element its table can give, and its
    /// own children are put in the order of the first of those.
    private static void order(final Node node, final TargetProfile profile, final Mapping mapping) {
        final List<String> order = profile.childOrder(TargetProfile.isChosen(node.name)
                ? choices(node.name, mapping).stream().findFirst().orElse(node.name)
                : node.name);
        final List<Map.Entry<String, Node>> children = new ArrayList<>(node.children.entrySet());
        children.sort((a, b) -> Integer.compare(position(order, a.getKey(), mapping),
                position(order, b.getKey(), mapping)));
        node.children.clear();
        children.forEach(child -> node.children.put(child.getKey(), child.getValue()));
        node.children.values().forEach(child -> order(child, profile, mapping));
    }

    /// The elements a chosen step's table can give, e.g. Deny and Permit for `{$verdict}`.
    private static List<String> choices(final String step, final Mapping mapping) {
        final Table table = mapping.tables().get(step.substring(2, step.length() - 1));
        return table == null
                ? List.of()
                : List.copyOf(new LinkedHashSet<>(table.rows().values()));
    }

    private static int position(final List<String> order, final String name, final Mapping mapping) {
        if (TargetProfile.isChosen(name)) {
            return choices(name, mapping).stream()
                    .mapToInt(choice -> position(order, choice))
                    .min()
                    .orElse(Integer.MAX_VALUE);
        }
        return position(order, name);
    }

    private static int position(final List<String> order, final String name) {
        final int at = order.indexOf(name);
        return at < 0
                ? Integer.MAX_VALUE
                : at;
    }

    /// What reads the record's time: `stroom:format-date` in the settled form, guarded by what a time in that
    /// form looks like, giving an empty string for a time it cannot read.
    private static String time(final Mapping.Time time, final String variable) {
        if (time.pattern() == null) {
            throw new IllegalArgumentException("The time's form must be settled from the sample before the "
                                               + "mapping is compiled");
        }
        final TimeForms.Form form = TimeForms.named(time.pattern())
                .orElseThrow(() -> new IllegalArgumentException("No time form is called " + time.pattern()));
        final String in = "$" + variable;
        final String read;
        if (TimeForms.EPOCH_MILLIS.equals(form.name())) {
            read = "stroom:format-date(" + in + ")";
        } else if (TimeForms.EPOCH_SECONDS.equals(form.name())) {
            read = "stroom:format-date(string(xs:integer(round(number(" + in + ") * 1000))))";
        } else {
            read = "stroom:format-date(" + form.xpathPrepared(in) + ", " + literal(form.name())
                   + ", (stroom:meta('ResolvedTimeZone')[. != ''], 'UTC')[1])";
        }
        return "if (matches(" + in + ", " + literal(form.xpathGuard()) + ")) then string(" + read + ") else ''";
    }

    /// The `if … else if … else` a table means.
    private static String chain(final String name, final Table table) {
        final String from = "$lfm:from." + name;
        final StringBuilder chain = new StringBuilder();
        for (final Map.Entry<String, String> row : table.rows().entrySet()) {
            final String test = switch (table.match()) {
                case EQUALS -> from + " = " + literal(row.getKey());
                // An empty code matches an empty value only: contains() with it would match every value
                case CONTAINS -> row.getKey().isEmpty()
                        ? from + " = ''"
                        : "contains(" + from + ", " + literal(row.getKey()) + ")";
            };
            chain.append("if (").append(test).append(") then ").append(literal(row.getValue())).append(" else ");
        }
        chain.append("()");
        return chain.toString();
    }

    /// The record's fields that the event its kind writes does not read, as `name=value` pairs.
    ///
    /// @param kind The kind whose event the fields are listed in, or null where the mapping has none.
    private static String remaining(final String element, final Mapping mapping, final Kind kind) {
        final List<String> expressions = readExpressions(mapping, kind);
        if (ANY_FIELD.equals(element) && mapping.input().kind() == InputKind.XML) {
            return remainingXml(expressions);
        }
        final Set<String> named = new LinkedHashSet<>();
        for (final String expression : expressions) {
            final Matcher matcher = NAMED.matcher(expression);
            while (matcher.find()) {
                named.add(matcher.group(2));
            }
        }
        final String not = named.isEmpty()
                ? ""
                : "[not((@name, @key) = (" + String.join(", ", named.stream().map(MappingCompiler::literal).toList())
                  + "))]";
        // A field inside another (JSON's client.ip) is named by the keys down to it from the record
        final String name = ANY_FIELD.equals(element)
                ? "string-join(($lfm:field/ancestor-or-self::*[@name or @key] intersect descendant::*)"
                  + "/(@name, @key)[1], '.')"
                : "($lfm:field/@name, $lfm:field/@key)[1]";
        return "string-join(for $lfm:field in " + fields(element, mapping.input().kind()) + not + " return concat("
               + name + ", '=', ($lfm:field/@value, string($lfm:field))[1]), ' ')";
    }

    /// The record's unread fields where the record is plain XML: each leaf element and attribute that holds
    /// text, named by its path down from the record with dots (`session.client.ip` for
    /// `session/client/@ip`), leaving out those whose path a value reads. A leaf element that a `Name`,
    /// `name` or `key` attribute names, as Windows names `<Data Name="IpPort">`, is named by that attribute
    /// (`EventData.IpPort`), and the attribute is not a field of its own.
    private static String remainingXml(final List<String> expressions) {
        final Set<String> read = new LinkedHashSet<>();
        expressions.forEach(expression -> read.addAll(readPaths(expression)));
        final String name = "string-join((($lfm:field/ancestor::* intersect descendant::*)/local-name(), "
                            + "(" + naming("$lfm:field") + "/string(), local-name($lfm:field))[1]), '.')";
        final String pair = "concat($lfm:name, '=', string($lfm:field))";
        final String listed = read.isEmpty()
                ? pair
                : "if ($lfm:name = (" + String.join(", ", read.stream().map(MappingCompiler::literal).toList())
                  + ")) then () else " + pair;
        return "string-join(for $lfm:field in " + fields(ANY_FIELD, InputKind.XML) + ", $lfm:name in " + name
               + " return " + listed + ", ' ')";
    }

    /// The attribute that names an element holding text, as XPath: its first non-empty `Name`, `name` or
    /// `key` attribute.
    ///
    /// @param element An expression for the element.
    private static String naming(final String element) {
        return "(" + NAMING_ATTRIBUTES.stream().map(attribute -> element + "/@" + attribute)
                .collect(Collectors.joining(", ")) + ")[normalize-space()][1]";
    }

    /// The paths below the record that an expression reads, written with dots: `actor/login` as `actor.login`,
    /// `session/client/@ip` as `session.client.ip`, `@id` as `id`, and `EventData/Data[@Name='IpPort']` as
    /// `EventData.IpPort`, as `remaining` names the field. Read from the text rather than parsed, so a path
    /// written another way (`.//login`) is not recognised, and its field is listed as well as read. A path
    /// followed by any other predicate (`Data[1]`) reads only some of the fields it names, so it is not
    /// taken as reading any of them either.
    static Set<String> readPaths(final String expression) {
        // A predicate naming a field is set aside, with its name, before literals are blanked
        final List<String> names = new ArrayList<>();
        final Matcher naming = NAMING_PREDICATE.matcher(expression);
        final StringBuilder marked = new StringBuilder();
        while (naming.find()) {
            naming.appendReplacement(marked, "#" + names.size() + "#");
            names.add(naming.group(2));
        }
        naming.appendTail(marked);
        // Literals and variables are not paths
        final String bare = marked.toString().replaceAll("'[^']*'|\"[^\"]*\"", "''")
                .replaceAll("\\$[\\w.:-]+", "");
        final Set<String> paths = new LinkedHashSet<>();
        final Matcher matcher = PATH.matcher(bare);
        while (matcher.find()) {
            final String path = readPath(matcher.group(1), names, bare.substring(matcher.end()));
            if (path != null) {
                paths.add(path);
            }
        }
        return paths;
    }

    /// @param path  A path as an expression writes it, its naming predicates marked.
    /// @param names What each marked predicate names.
    /// @param after What the expression has after the path.
    /// @return The path written with dots, or null where it reads only some of the fields it names.
    private static String readPath(final String path, final List<String> names, final String after) {
        if (after.stripLeading().startsWith("[")) {
            return null;
        }
        final String[] steps = path.replaceAll("\\s", "").replace("@", "").split("/");
        for (int i = 0; i < steps.length; i++) {
            final Matcher marker = MARKER.matcher(steps[i]);
            if (marker.find()) {
                // Only the field itself is named by its attribute, not an element above it
                if (i < steps.length - 1) {
                    return null;
                }
                steps[i] = names.get(Integer.parseInt(marker.group(1)));
            }
        }
        return String.join(".", steps);
    }

    /// The expressions that read the fields an event writes, which "remaining" leaves out: the event's slots
    /// other than the remaining ones, its time, the test that chose its kind, and each value and table they
    /// refer to, directly or through another. A value or table that nothing written refers to reads a field
    /// the event does not hold, so that field is listed: in LF18M a process's title and a logon's audit user
    /// were read by values that no event of their kind wrote, and were lost.
    ///
    /// @param kind The kind whose event it is, or null where the mapping has none.
    private static List<String> readExpressions(final Mapping mapping, final Kind kind) {
        final List<String> expressions = new ArrayList<>();
        final Deque<String> referred = new ArrayDeque<>();
        final Mapping.Time time = mapping.timeOf(kind);
        // The time is written in TimeCreated, so its field is not one of those remaining
        if (time != null) {
            expressions.add(time.from());
        }
        // The kind's test decides which event the record becomes, so what it reads is conveyed by the kind
        if (kind != null) {
            expressions.add(kind.when());
        }
        mapping.eventOf(kind).forEach((path, slot) -> {
            // A path may choose an element with a table, {$name}, which reads what the table reads
            referred.addAll(references(path));
            if (!slot.isRemaining()) {
                expressions.add(slot.expression());
            }
        });
        expressions.forEach(expression -> referred.addAll(references(expression)));
        final Set<String> followed = new HashSet<>();
        while (!referred.isEmpty()) {
            final String name = referred.pop();
            if (followed.add(name)) {
                final String expression = mapping.values().containsKey(name)
                        ? mapping.values().get(name)
                        : NullSafe.get(mapping.tables().get(name), Table::from);
                if (expression != null) {
                    expressions.add(expression);
                    referred.addAll(references(expression));
                }
            }
        }
        return expressions;
    }

    /// @return The names of the variables an expression or a path refers to, leaving out those inside
    ///         literals.
    private static List<String> references(final String text) {
        final Matcher matcher = REFERENCE.matcher(text.replaceAll("'[^']*'|\"[^\"]*\"", "''"));
        final List<String> names = new ArrayList<>();
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    /// The record's fields that `remaining` lists, as an XPath expression over the record: the elements it
    /// names, or for `*` every field at any depth. A Data Splitter or JSON record names its fields with `@name`
    /// or `@key`, and `*` takes those that hold no other field, as a JSON record's `client` holds `ip` and
    /// `port`; a plain XML record's fields are its leaf elements and its attributes that hold text, other
    /// than an attribute that names its element ([#remainingXml]).
    ///
    /// @param element What `remaining` names: an element name, or `*`.
    /// @param input   The kind of record.
    /// @return The expression.
    static String fields(final String element, final InputKind input) {
        if (!ANY_FIELD.equals(element)) {
            return element;
        }
        return input == InputKind.XML
                ? "(descendant::*[not(*)][normalize-space()], descendant-or-self::*/@*[normalize-space()]"
                  + "[not(empty(../*) and normalize-space(..) and . is " + naming("..") + ")])"
                : "descendant::*[@name or @key][not(*)]";
    }

    /// Wraps an expression so that its value is one string, whatever it yields.
    private static String joined(final String expression) {
        return "string-join(for $lfm:item in (" + expression + ") return string($lfm:item), ' ')";
    }

    private static void variable(final String in, final String name, final String select, final StringBuilder out) {
        out.append(in).append("<xsl:variable name=\"").append(name).append("\" select=\"").append(attribute(select))
                .append("\"/>\n");
    }

    /// @return A value as an XPath string literal.
    static String literal(final String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    /// @return Text escaped for an attribute value.
    static String attribute(final String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("\n", "&#10;")
                .replace("\r", "&#13;")
                .replace("\t", "&#9;");
    }

    /// @return Text escaped for an attribute value template, so that its braces are not read as XPath.
    private static String template(final String text) {
        return text.replace("{", "{{").replace("}", "}}");
    }


    // --------------------------------------------------------------------------------


    /// One element of the event being built.
    private static final class Node {

        private final String name;
        private final Map<String, Node> children = new LinkedHashMap<>();
        private final Map<String, String> attributes = new LinkedHashMap<>();
        private String path;

        private Node(final String name, final String path) {
            this.name = name;
            this.path = path;
        }
    }


    // --------------------------------------------------------------------------------


    /// A time and the variables it is read into.
    ///
    /// @param time The time, its form settled.
    /// @param in   The variable holding the time as the record writes it.
    /// @param out  The variable holding it as its element takes it, or empty where it is not in its form.
    private record TimeVariables(Mapping.Time time, String in, String out) {
    }
}
