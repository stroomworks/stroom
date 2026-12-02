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
import stroom.learningflow.scoring.ConfinedXml;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.util.xml.SaxonPolicy;
import stroom.util.xml.SaxonSecurity;

import net.sf.saxon.Configuration;
import net.sf.saxon.expr.XPathContext;
import net.sf.saxon.lib.ExtensionFunctionCall;
import net.sf.saxon.lib.ExtensionFunctionDefinition;
import net.sf.saxon.om.Item;
import net.sf.saxon.om.Sequence;
import net.sf.saxon.om.StructuredQName;
import net.sf.saxon.s9api.DocumentBuilder;
import net.sf.saxon.s9api.Processor;
import net.sf.saxon.s9api.QName;
import net.sf.saxon.s9api.SaxonApiException;
import net.sf.saxon.s9api.XPathCompiler;
import net.sf.saxon.s9api.XPathSelector;
import net.sf.saxon.s9api.XdmAtomicValue;
import net.sf.saxon.s9api.XdmEmptySequence;
import net.sf.saxon.s9api.XdmItem;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmValue;
import net.sf.saxon.sxpath.IndependentContext;
import net.sf.saxon.trans.XPathException;
import net.sf.saxon.value.SequenceType;
import net.sf.saxon.value.StringValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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

    /// Stroom functions a value may call, stood in for while the sample is read. The stand-in returns its
    /// first argument, which is enough to tell whether the path it was given found anything.
    private static final List<String> STOOD_IN = List.of("format-date", "meta", "feed-name", "pipeline-name",
            "stream-id", "source-id", "part-no", "record-no", "hash", "numeric-ip", "hex-to-dec", "dec-to-hex",
            "hex-to-string", "encode-url", "decode-url", "parse-date", "to-date", "to-dateTime");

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
        for (final String path : event.keySet()) {
            String parent = "";
            for (final String step : path.split("/")) {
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
        });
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

    /// Runs the mapping's values over the sample's records, and reports each value and each direct path in
    /// the event that is empty for every record.
    private static List<MappingProblem> againstSample(final Mapping mapping, final List<String> sample) {
        final List<MappingProblem> problems = new ArrayList<>();
        final Processor processor = processor();
        // Records are found with a compiler that declares no variables, because an expression compiled
        // where variables are declared must be given a value for each of them
        final List<XdmNode> records = records(processor, compiler(processor, mapping), mapping.record(), sample);
        final XPathCompiler compiler = compiler(processor, mapping);
        final Set<String> declared = new LinkedHashSet<>(mapping.values().keySet());
        declared.addAll(mapping.tables().keySet());
        for (final String name : declared) {
            compiler.declareVariable(new QName(name));
        }
        if (records.isEmpty()) {
            problems.add(new MappingProblem(MappingProblem.pointer("record"), "No element in the sample matches "
                    + "\"" + mapping.record() + "\". Name the element that is one record."));
            return problems;
        }
        final Map<String, Boolean> found = new LinkedHashMap<>();
        final Map<String, Boolean> unreadable = new HashMap<>();
        for (final XdmNode record : records) {
            final Map<String, XdmValue> bound = new LinkedHashMap<>();
            mapping.values().forEach((name, expression) -> {
                final Optional<XdmValue> value = evaluate(compiler, expression, record, declared, bound);
                bound.put(name, value.orElse(XdmEmptySequence.getInstance()));
                note(key("values", name), value, found, unreadable);
            });
            mapping.tables().forEach((name, table) -> {
                final Optional<XdmValue> from = evaluate(compiler, table.from(), record, declared, bound);
                bound.put(name, from.map(value -> lookUp(table, string(value))).orElse(XdmEmptySequence.getInstance()));
            });
            noteSlots(mapping.event(), compiler, record, declared, bound, found, unreadable, "event");
            // A record is of the first kind whose test it passes; only that kind's paths are tried on it
            for (int i = 0; i < mapping.kinds().size(); i++) {
                final Kind kind = mapping.kinds().get(i);
                final Optional<XdmValue> matches = evaluate(compiler, "boolean(" + kind.when() + ")", record,
                        declared, bound);
                final String index = String.valueOf(i);
                final boolean is = matches.isPresent() && "true".equals(string(matches.get()));
                note(key("kinds", index, "when"), matches.map(value -> is
                        ? value
                        : (XdmValue) XdmEmptySequence.getInstance()), found, unreadable);
                if (is) {
                    noteSlots(kind.event(), compiler, record, declared, bound, found, unreadable, "kinds", index,
                            "event");
                    break;
                }
            }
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
        return problems;
    }

    /// Reads the value each table of a mapping reads, for one record, with Stroom's own functions stood in
    /// for as they are when the mapping is checked against the sample. The declared unseen-value check uses
    /// this to find which table a field of a record reaches.
    ///
    /// @param mapping A mapping.
    /// @param record  One record, as the transform is given it.
    /// @return Each table's name and the value it reads, for the tables whose `from` could be read here;
    ///         empty where the record holds no element the mapping takes for a record.
    public static Optional<Map<String, String>> tableInputs(final Mapping mapping, final String record) {
        final Processor processor = processor();
        final List<XdmNode> records = records(processor, compiler(processor, mapping), mapping.record(),
                List.of(record));
        if (records.isEmpty()) {
            return Optional.empty();
        }
        final XPathCompiler compiler = compiler(processor, mapping);
        final Set<String> declared = new LinkedHashSet<>(mapping.values().keySet());
        declared.addAll(mapping.tables().keySet());
        for (final String name : declared) {
            compiler.declareVariable(new QName(name));
        }
        final XdmNode node = records.getFirst();
        final Map<String, XdmValue> bound = new LinkedHashMap<>();
        mapping.values().forEach((name, expression) -> bound.put(name,
                evaluate(compiler, expression, node, declared, bound).orElse(XdmEmptySequence.getInstance())));
        final Map<String, String> inputs = new LinkedHashMap<>();
        mapping.tables().forEach((name, table) -> evaluate(compiler, table.from(), node, declared, bound)
                .ifPresent(value -> inputs.put(name, string(value))));
        return Optional.of(inputs);
    }

    private static Processor processor() {
        final Configuration configuration = SaxonSecurity.newConfiguration(SaxonPolicy.LOCKED);
        final Processor processor = new Processor(configuration);
        for (final String name : STOOD_IN) {
            processor.registerExtensionFunction(new Probe(name));
        }
        return processor;
    }

    private static void noteSlots(final Map<String, Slot> slots,
                                  final XPathCompiler compiler,
                                  final XdmNode record,
                                  final Set<String> declared,
                                  final Map<String, XdmValue> bound,
                                  final Map<String, Boolean> found,
                                  final Map<String, Boolean> unreadable,
                                  final String... where) {
        slots.forEach((path, slot) -> {
            if (!slot.isRemaining() && !slot.expression().startsWith("$")) {
                final String[] parts = Arrays.copyOf(where, where.length + 1);
                parts[where.length] = path;
                note(key(parts), evaluate(compiler, slot.expression(), record, declared, bound), found, unreadable);
            }
        });
    }

    /// @return A key for the found map that keeps the parts of a JSON pointer apart.
    private static String key(final String... parts) {
        return String.join(SEPARATOR, parts);
    }

    private static XPathCompiler compiler(final Processor processor, final Mapping mapping) {
        final XPathCompiler compiler = processor.newXPathCompiler();
        // Saxon 9.9's XPathCompiler has no setter for the default element namespace, so it is set on the
        // static context the compiler wraps, which is an IndependentContext
        ((IndependentContext) compiler.getUnderlyingStaticContext())
                .setDefaultElementNamespace(mapping.input().namespace());
        compiler.declareNamespace("stroom", AiXsltAllowList.STROOM_NAMESPACE);
        compiler.declareNamespace("xs", AiXsltAllowList.SCHEMA_NAMESPACE);
        return compiler;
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
        final boolean any = !string(value.get()).isBlank();
        found.merge(key, any, Boolean::logicalOr);
    }

    private static XdmValue lookUp(final Table table, final String from) {
        for (final Map.Entry<String, String> row : table.rows().entrySet()) {
            final boolean matches = switch (table.match()) {
                case EQUALS -> from.equals(row.getKey());
                case CONTAINS -> from.contains(row.getKey());
            };
            if (matches) {
                return new XdmAtomicValue(row.getValue());
            }
        }
        return table.otherwise().skips()
                ? XdmEmptySequence.getInstance()
                : new XdmAtomicValue(table.otherwise().value());
    }

    private static List<XdmNode> records(final Processor processor,
                                         final XPathCompiler compiler,
                                         final String record,
                                         final List<String> sample) {
        final List<XdmNode> records = new ArrayList<>();
        final DocumentBuilder builder = processor.newDocumentBuilder();
        final String select = record.startsWith("/")
                ? record
                : "//" + record;
        for (final String text : sample) {
            try {
                final XdmNode document = builder.build(ConfinedXml.source(text));
                final XPathSelector selector = compiler.compile(select).load();
                selector.setContextItem(document);
                for (final XdmItem item : selector.evaluate()) {
                    if (item instanceof final XdmNode node) {
                        records.add(node);
                    }
                }
            } catch (final SaxonApiException | RuntimeException e) {
                // A record that does not parse, or a pattern that is not a path, finds nothing here
            }
        }
        return records;
    }

    /// Evaluates an expression with a record as its context.
    ///
    /// @return The value, or empty where it could not be evaluated here (a function with no stand-in, or a
    ///         type the stand-ins cannot give), in which case nothing is said about it.
    private static Optional<XdmValue> evaluate(final XPathCompiler compiler,
                                               final String expression,
                                               final XdmNode record,
                                               final Set<String> declared,
                                               final Map<String, XdmValue> bound) {
        try {
            final XPathSelector selector = compiler.compile(expression).load();
            selector.setContextItem(record);
            // Every declared variable must have a value, so one not bound yet (a value written later) is
            // given an empty sequence
            for (final String name : declared) {
                selector.setVariable(new QName(name), bound.getOrDefault(name, XdmEmptySequence.getInstance()));
            }
            return Optional.of(selector.evaluate());
        } catch (final SaxonApiException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private static String string(final XdmValue value) {
        final StringBuilder text = new StringBuilder();
        for (final XdmItem item : value) {
            text.append(item.getStringValue());
        }
        return text.toString();
    }


    // --------------------------------------------------------------------------------


    // Stands in for one of Stroom's functions while the sample is read: it returns its first argument, or a
    // word where it has none, which is enough to tell whether the path it was given found anything.
    private static final class Probe extends ExtensionFunctionDefinition {

        private final StructuredQName name;

        private Probe(final String localName) {
            this.name = new StructuredQName("", AiXsltAllowList.STROOM_NAMESPACE, localName);
        }

        @Override
        public StructuredQName getFunctionQName() {
            return name;
        }

        @Override
        public int getMinimumNumberOfArguments() {
            return 0;
        }

        @Override
        public int getMaximumNumberOfArguments() {
            return 5;
        }

        @Override
        public SequenceType[] getArgumentTypes() {
            final SequenceType[] types = new SequenceType[5];
            for (int i = 0; i < types.length; i++) {
                types[i] = SequenceType.OPTIONAL_STRING;
            }
            return types;
        }

        @Override
        public SequenceType getResultType(final SequenceType[] suppliedArgumentTypes) {
            return SequenceType.OPTIONAL_STRING;
        }

        @Override
        public ExtensionFunctionCall makeCallExpression() {
            return new ExtensionFunctionCall() {
                @Override
                public Sequence call(final XPathContext context, final Sequence[] arguments)
                        throws XPathException {
                    if (arguments.length == 0) {
                        return new StringValue("probe");
                    }
                    final Item first = arguments[0].head();
                    return first == null
                            ? StringValue.EMPTY_STRING
                            : new StringValue(first.getStringValue());
                }
            };
        }
    }
}
