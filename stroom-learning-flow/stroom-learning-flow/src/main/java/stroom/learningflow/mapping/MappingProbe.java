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
import stroom.learningflow.scoring.ConfinedXml;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.util.xml.SaxonPolicy;
import stroom.util.xml.SaxonSecurity;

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
import net.sf.saxon.s9api.XPathExecutable;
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
import org.w3c.dom.Document;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;
import javax.xml.transform.dom.DOMSource;

/// Evaluates a mapping's values, tables and kinds on records without compiling it, with Stroom's own
/// functions stood in for by ones that return their first argument.
///
/// It is made once for a mapping and used for many records, so that Saxon is set up and each expression
/// compiled once: the validator reads the whole sample with one, and the declared unseen-value check reads
/// each record of the sample many times over, once per field it changes.
public final class MappingProbe {

    /// Stroom functions a mapping may call, stood in for while records are read. The stand-in returns its
    /// first argument, which is enough to tell whether the path it was given found anything.
    private static final List<String> STOOD_IN = List.of("format-date", "meta", "feed-name", "pipeline-name",
            "stream-id", "source-id", "part-no", "record-no", "hash", "numeric-ip", "hex-to-dec", "dec-to-hex",
            "hex-to-string", "encode-url", "decode-url", "parse-date", "to-date", "to-dateTime");

    private final Mapping mapping;
    private final Processor processor;
    private final DocumentBuilder builder;
    /// Compiles the record pattern, which declares no variables: an expression compiled where variables are
    /// declared must be given a value for each of them.
    private final XPathCompiler recordCompiler;
    private final XPathCompiler compiler;
    private final Set<String> declared;
    private final Map<String, Optional<XPathExecutable>> compiled = new HashMap<>();
    /// Why each expression that could not be evaluated failed, the last time it did.
    private final Map<String, String> failures = new HashMap<>();

    /// Makes a probe for a mapping.
    ///
    /// @param mapping The mapping, read without problems.
    public MappingProbe(final Mapping mapping) {
        this.mapping = mapping;
        processor = new Processor(SaxonSecurity.newConfiguration(SaxonPolicy.LOCKED));
        for (final String name : STOOD_IN) {
            processor.registerExtensionFunction(new StandIn(name));
        }
        builder = processor.newDocumentBuilder();
        recordCompiler = compiler(processor, mapping);
        compiler = compiler(processor, mapping);
        declared = new LinkedHashSet<>(mapping.values().keySet());
        declared.addAll(mapping.tables().keySet());
        for (final String name : declared) {
            compiler.declareVariable(new QName(name));
        }
    }

    /// Finds the records a document holds: the elements the mapping's `record` pattern matches.
    ///
    /// @param document One XML document.
    /// @return The records, in document order; empty where it does not parse or the pattern finds nothing.
    public List<XdmNode> records(final String document) {
        final List<XdmNode> records = new ArrayList<>();
        final String select = mapping.record().startsWith("/")
                ? mapping.record()
                : "//" + mapping.record();
        try {
            final XdmNode node = builder.build(ConfinedXml.source(document));
            final XPathSelector selector = recordCompiler.compile(select).load();
            selector.setContextItem(node);
            for (final XdmItem item : selector.evaluate()) {
                if (item instanceof final XdmNode found) {
                    records.add(found);
                }
            }
        } catch (final SaxonApiException | RuntimeException e) {
            // A record that does not parse, or a pattern that is not a path, finds nothing here
        }
        return records;
    }

    /// Builds a document this probe can read from a DOM, such as a record changed for an experiment
    /// ([MappingLineage]).
    ///
    /// @param document A namespace-aware DOM document.
    /// @return The document, as a node the probe's expressions can be evaluated on.
    /// @throws IllegalArgumentException Where Saxon cannot read the DOM.
    public XdmNode build(final Document document) {
        try {
            return builder.build(new DOMSource(document));
        } catch (final SaxonApiException e) {
            throw new IllegalArgumentException("Unable to read the document: " + e.getMessage(), e);
        }
    }

    /// Reads one record: the value each value and table holds, and which kind it is.
    ///
    /// @param record A record, as [#records] found it.
    /// @return What the record holds.
    public Read read(final XdmNode record) {
        final Map<String, XdmValue> bound = new LinkedHashMap<>();
        final Map<String, Optional<XdmValue>> values = new LinkedHashMap<>();
        mapping.values().forEach((name, expression) -> {
            final Optional<XdmValue> value = evaluate(expression, record, bound);
            values.put(name, value);
            bound.put(name, value.orElse(XdmEmptySequence.getInstance()));
        });
        final Map<String, String> inputs = new LinkedHashMap<>();
        mapping.tables().forEach((name, table) -> {
            final Optional<XdmValue> from = evaluate(table.from(), record, bound);
            from.ifPresent(value -> inputs.put(name, string(value)));
            bound.put(name, from.map(value -> lookUp(table, string(value))).orElse(XdmEmptySequence.getInstance()));
        });
        Integer kind = null;
        boolean kindKnown = true;
        for (int i = 0; i < mapping.kinds().size(); i++) {
            final Optional<XdmValue> matches = evaluate("boolean(" + mapping.kinds().get(i).when() + ")", record,
                    bound);
            if (matches.isEmpty()) {
                kindKnown = false;
                break;
            }
            if ("true".equals(string(matches.get()))) {
                kind = i;
                break;
            }
        }
        return new Read(record, Map.copyOf(bound), values, inputs, mapping.kinds().isEmpty()
                ? 0
                : (kindKnown
                        ? (kind == null
                                ? Read.UNMATCHED
                                : kind)
                        : Read.UNKNOWN));
    }

    /// Evaluates an expression with a record as its context and the mapping's values bound.
    ///
    /// @return The value, or empty where it could not be evaluated here (a function with no stand-in, or a
    ///         type the stand-ins cannot give), in which case nothing is said about it.
    public Optional<XdmValue> evaluate(final String expression,
                                       final XdmNode record,
                                       final Map<String, XdmValue> bound) {
        final Optional<XPathExecutable> executable = compiled.computeIfAbsent(expression, text -> {
            try {
                return Optional.of(compiler.compile(text));
            } catch (final SaxonApiException | RuntimeException e) {
                failures.put(text, String.valueOf(e.getMessage()));
                return Optional.empty();
            }
        });
        if (executable.isEmpty()) {
            return Optional.empty();
        }
        try {
            final XPathSelector selector = executable.get().load();
            selector.setContextItem(record);
            // Every declared variable must have a value, so one not bound yet (a value written later) is
            // given an empty sequence
            for (final String name : declared) {
                selector.setVariable(new QName(name), bound.getOrDefault(name, XdmEmptySequence.getInstance()));
            }
            return Optional.of(selector.evaluate());
        } catch (final SaxonApiException | RuntimeException e) {
            failures.put(expression, String.valueOf(e.getMessage()));
            return Optional.empty();
        }
    }

    /// Why an expression could not be evaluated, where the fault is the expression's own: one that calls a
    /// `stroom:` function is left out, since its stand-in here may not do all the function does when served.
    ///
    /// @param expression An expression [#evaluate] was given.
    /// @return The error, or empty where it did not fail or may have failed for want of a stand-in.
    public Optional<String> failure(final String expression) {
        if (expression.contains("stroom:")) {
            return Optional.empty();
        }
        return Optional.ofNullable(failures.get(expression));
    }

    /// The tables an event uses, as `$name` in an expression or `{$name}` in a path.
    ///
    /// @param event An event's paths and what each holds.
    /// @return The names of the tables it uses.
    public Set<String> tablesUsedBy(final Map<String, Slot> event) {
        final Set<String> used = new LinkedHashSet<>();
        for (final String table : mapping.tables().keySet()) {
            if (Mapping.refersTo(event, table)) {
                used.add(table);
            }
        }
        return used;
    }

    /// The event a record of a kind becomes.
    ///
    /// @param kind The kind's index, as [Read#kind] gives it.
    /// @return The event's paths, or empty for a kind that is skipped, an unmatched record, or an unknown kind.
    public Map<String, Slot> eventOf(final int kind) {
        if (mapping.kinds().isEmpty()) {
            return mapping.event();
        }
        if (kind < 0 || kind >= mapping.kinds().size()) {
            return Map.of();
        }
        final Kind found = mapping.kinds().get(kind);
        return found.skips()
                ? Map.of()
                : mapping.eventOf(found);
    }

    /// @return A value as one string: its items' string values joined by a space, as the compiled
    ///         stylesheet joins them ([MappingCompiler]), so that what is checked here is what is served.
    public static String string(final XdmValue value) {
        final StringJoiner text = new StringJoiner(" ");
        for (final XdmItem item : value) {
            text.add(item.getStringValue());
        }
        return text.toString();
    }

    /// Which row of a table a code matches, as the compiled stylesheet chooses it: the first that matches.
    ///
    /// @param table The table.
    /// @param from  The code the table read.
    /// @return The row's code, or empty where no row matches, which makes the record unexpected.
    public static Optional<String> row(final Table table, final String from) {
        for (final String code : table.rows().keySet()) {
            final boolean matches = switch (table.match()) {
                case EQUALS -> from.equals(code);
                case CONTAINS -> Mapping.containsCode(from, code);
            };
            if (matches) {
                return Optional.of(code);
            }
        }
        return Optional.empty();
    }

    private static XdmValue lookUp(final Table table, final String from) {
        return row(table, from)
                .<XdmValue>map(code -> new XdmAtomicValue(table.rows().get(code)))
                .orElse(XdmEmptySequence.getInstance());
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


    // --------------------------------------------------------------------------------


    /// What one record holds.
    ///
    /// @param record The record.
    /// @param bound  Each value and table, as the compiled stylesheet would bind it.
    /// @param values Each value, or empty where it could not be evaluated here.
    /// @param inputs The value each table reads, for the tables whose `from` could be evaluated here.
    /// @param kind   The index of the record's kind; 0 where the mapping has no kinds; [#UNMATCHED] where
    ///               no kind matches; [#UNKNOWN] where a kind's test could not be evaluated here.
    public record Read(XdmNode record,
                       Map<String, XdmValue> bound,
                       Map<String, Optional<XdmValue>> values,
                       Map<String, String> inputs,
                       int kind) {

        /// The kind of a record no kind matches.
        public static final int UNMATCHED = -1;
        /// The kind of a record whose kind could not be worked out here.
        public static final int UNKNOWN = -2;
    }


    // --------------------------------------------------------------------------------


    // Stands in for one of Stroom's functions: it returns its first argument, or a word where it has none.
    private static final class StandIn extends ExtensionFunctionDefinition {

        private final StructuredQName name;

        private StandIn(final String localName) {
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
