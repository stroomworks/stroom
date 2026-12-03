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

import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.util.xml.SaxonPolicy;
import stroom.util.xml.SaxonSecurity;

import net.sf.saxon.Configuration;
import net.sf.saxon.expr.ArithmeticExpression;
import net.sf.saxon.expr.Assignation;
import net.sf.saxon.expr.AxisExpression;
import net.sf.saxon.expr.CastingExpression;
import net.sf.saxon.expr.ComparisonExpression;
import net.sf.saxon.expr.Expression;
import net.sf.saxon.expr.FilterExpression;
import net.sf.saxon.expr.Literal;
import net.sf.saxon.expr.Operand;
import net.sf.saxon.expr.QuantifiedExpression;
import net.sf.saxon.expr.StaticContext;
import net.sf.saxon.expr.StringLiteral;
import net.sf.saxon.expr.VariableReference;
import net.sf.saxon.expr.instruct.Block;
import net.sf.saxon.expr.instruct.Choose;
import net.sf.saxon.expr.parser.Token;
import net.sf.saxon.expr.parser.XPathParser;
import net.sf.saxon.functions.FunctionLibrary;
import net.sf.saxon.functions.FunctionLibraryList;
import net.sf.saxon.om.AxisInfo;
import net.sf.saxon.om.GroundedValue;
import net.sf.saxon.om.StructuredQName;
import net.sf.saxon.query.AnnotationList;
import net.sf.saxon.sxpath.IndependentContext;
import net.sf.saxon.trans.SymbolicName;
import net.sf.saxon.trans.XPathException;
import net.sf.saxon.value.StringValue;
import net.sf.saxon.z.IntSet;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Reads the XPath in a mapping with Saxon's own parser and holds it to the language's rules.
///
/// A mapping's expressions are ordinary XPath, so the model can write them as it would in a stylesheet. Three
/// things are refused:
///
/// - **An XML reference** such as `&quot;`. The expression is escaped into the stylesheet, so XPath would
///   read the reference's own characters; a model that writes one means the character it stands for.
/// - **A function not on the allow-list**, for the same reasons as in a learned stylesheet.
/// - **The sibling, preceding and following axes.** A record is translated on its own; reaching into its
///   neighbours is how a translation works around a parser that put several rows into one record, and the
///   fault then never reaches the parser where it belongs.
/// - **A decision**, where the expression is a value rather than a test: `if … then … else`, `some` or
///   `every`, a comparison with a string literal or a sequence holding one, a predicate on a literal or a
///   sequence of literals (`('Logon'[$event = 'CONNECT'], 'Logoff')[1]`), a string test (`contains`,
///   `starts-with`, `ends-with`, `matches`) or `index-of` with a literal, or a `replace` or `translate`
///   that writes letters or digits of its own. A decision about a code belongs in a table, which must say
///   what a value the sample did not hold means. This is a guard against the usual ways, not a proof that
///   none is left: the behavioural marker check is the backstop. Comparisons inside a predicate on nodes
///   (`data[@name='action']`) are not decisions:
///   they say which field to read. A comparison with a number is not refused either, because a range (an
///   HTTP status of 400 or more) is a rule, not a guess about codes.
/// - **Reading a date or time**, with a date function or a cast to a date type, anywhere but in a test.
///   Stroom reads the record's time itself, from the field `time` names, so that its form, its year and its
///   time zone are never the model's to decide ([TimeForms]).
/// - **Changing the time**, in the expression that selects it ([Use#TIME]): a string literal holding a digit
///   (`concat('20', $yy)`), arithmetic, and `substring`, `replace` and `translate`. It may select the time
///   and join parts held in separate fields, and nothing else.
///
/// Nothing is run. Each function call is recorded and replaced with an empty sequence, as
/// `XPathCalls` does for a learned stylesheet, so no real function is bound.
public final class MappingExpressions {

    private static final Configuration CONFIGURATION = SaxonSecurity.newConfiguration(SaxonPolicy.LOCKED);
    // XPath 3.1, the level Stroom's XSLT 3.0 stylesheets are compiled at
    private static final int XPATH_LEVEL = 31;
    /// String tests that, given a literal, decide something about a code.
    private static final Set<String> STRING_TESTS = Set.of("contains", "starts-with", "ends-with", "matches");
    /// The standard functions that read or make a date or time.
    private static final Set<String> DATE_FUNCTIONS = Set.of("format-date", "format-dateTime", "format-time",
            "current-date", "current-dateTime", "current-time", "implicit-timezone", "dateTime",
            "adjust-date-to-timezone", "adjust-dateTime-to-timezone", "adjust-time-to-timezone", "parse-ietf-date",
            "year-from-date", "year-from-dateTime", "month-from-date", "month-from-dateTime", "day-from-date",
            "day-from-dateTime", "hours-from-dateTime", "hours-from-time", "minutes-from-dateTime",
            "minutes-from-time", "seconds-from-dateTime", "seconds-from-time", "timezone-from-date",
            "timezone-from-dateTime", "timezone-from-time");
    /// The schema types a date or time is cast to or constructed as.
    private static final Set<String> DATE_TYPES = Set.of("date", "dateTime", "dateTimeStamp", "time", "gYear",
            "gYearMonth", "gMonth", "gMonthDay", "gDay", "duration", "dayTimeDuration", "yearMonthDuration");
    /// The functions that could change a time rather than select it.
    private static final Set<String> TIME_CHANGES = Set.of("substring", "replace", "translate");
    /// An XML character or entity reference, which has no meaning in XPath.
    private static final Pattern XML_REFERENCE = Pattern.compile("&(?:quot|apos|amp|lt|gt|#\\d+|#x\\p{XDigit}+);");
    private static final String TIMES_ARE_STROOMS = "Stroom reads the record's time itself: say which field "
                                                    + "holds it in \"time\", e.g. {\"from\": "
                                                    + "\"data[@name='time']/@value\"}, and Stroom works out how "
                                                    + "it is written, its year and its time zone.";

    private MappingExpressions() {
    }

    /// Reads one expression.
    ///
    /// @param text             The XPath, as the mapping holds it.
    /// @param defaultNamespace The records' default element namespace, so that `data` means
    ///                         `records:2`'s `data`.
    /// @param use              Whether the expression is a value, where decisions are refused, or a test.
    /// @param allowList        The functions a learned translation may call.
    /// @return What the expression refers to, and anything wrong with it.
    public static Reading read(final String text,
                               final String defaultNamespace,
                               final Use use,
                               final AiXsltAllowList allowList) {
        Objects.requireNonNull(use);
        Objects.requireNonNull(allowList);
        final Walker walker = new Walker(use, allowList);
        if (text.contains("<xsl:") || text.strip().startsWith("<")) {
            walker.problems.add("This is XSLT, not XPath. Write the expression alone, e.g. "
                                + "\"normalize-space(data[@name='user']/@value)\", and put decisions in a table.");
            return walker.reading();
        }
        final Matcher reference = XML_REFERENCE.matcher(text);
        if (reference.find()) {
            // Stroom escapes the expression into the stylesheet, so a reference reaches XPath as its own
            // characters: '&quot;' matches six characters, not a quote. Said here, before anything else is
            // checked, because a later check would take the reference's letters for a word of its own
            walker.problems.add("This holds the XML reference " + reference.group() + ", which XPath reads as "
                                + "the characters " + reference.group() + ", not the one it stands for. An "
                                + "expression is XPath inside a JSON string, not XML: write a double quote as "
                                + "\\\" (JSON's escape), e.g. \"replace($note, '^\\\"|\\\"$', '')\", and <, > "
                                + "and & as themselves.");
            return walker.reading();
        }
        final IndependentContext context = new IndependentContext(CONFIGURATION);
        context.declareNamespace("stroom", AiXsltAllowList.STROOM_NAMESPACE);
        context.declareNamespace("xs", AiXsltAllowList.SCHEMA_NAMESPACE);
        context.setDefaultElementNamespace(defaultNamespace == null
                ? ""
                : defaultNamespace);
        context.setAllowUndeclaredVariables(true);
        context.setXPathLanguageLevel(XPATH_LEVEL);
        final FunctionLibraryList libraries = new FunctionLibraryList();
        libraries.addFunctionLibrary(walker);
        context.setFunctionLibrary(libraries);
        try {
            final Expression expression = new Parser().parse(text, 0, Token.EOF, context);
            walker.visit(expression, false);
        } catch (final Refused e) {
            walker.problems.add(e.refusal);
        } catch (final XPathException | RuntimeException e) {
            walker.problems.add("This is not XPath that can be read: " + e.getMessage());
        }
        return walker.reading();
    }


    // --------------------------------------------------------------------------------


    /// Where an expression is used.
    public enum Use {
        /// A value: what a value, a slot or a table's `from` holds. Decisions are refused.
        VALUE,
        /// A test: a condition that chooses, where comparing with a literal is the point.
        TEST,
        /// The time: what `time`'s `from` holds. Decisions are refused, as for a value, and so is anything
        /// that changes the time rather than selecting it.
        TIME
    }


    // --------------------------------------------------------------------------------


    /// What an expression refers to, and what is wrong with it.
    ///
    /// @param problems  What is wrong, in words written for the model; empty where nothing is.
    /// @param variables The `$names` it refers to that it does not declare itself.
    public record Reading(List<String> problems, Set<String> variables) {

        public Reading {
            problems = List.copyOf(problems);
            variables = Set.copyOf(variables);
        }

        /// @return Whether the expression may be used.
        public boolean isAllowed() {
            return problems.isEmpty();
        }
    }


    // --------------------------------------------------------------------------------


    // Walks a parsed expression, recording what it refers to and refusing what the language does not allow.
    // It is also the function library, so that each call's arguments are walked where the call is bound and
    // the call itself is replaced by an empty sequence.
    private static final class Walker implements FunctionLibrary {

        private final Use use;
        private final AiXsltAllowList allowList;
        private final List<String> problems = new ArrayList<>();
        private final Set<String> referred = new LinkedHashSet<>();
        private final Set<String> declared = new LinkedHashSet<>();

        private Walker(final Use use, final AiXsltAllowList allowList) {
            this.use = use;
            this.allowList = allowList;
        }

        private Reading reading() {
            final Set<String> variables = new LinkedHashSet<>(referred);
            variables.removeAll(declared);
            return new Reading(problems, variables);
        }

        // `exempt` is true inside a predicate, which says which node to read rather than deciding anything,
        // and inside a decision already reported, so that one `if` is one problem, not one per comparison
        private void visit(final Expression expression, final boolean exempt) {
            if (expression == null) {
                return;
            }
            boolean within = exempt;
            if (expression instanceof Choose && deciding() && !exempt) {
                decision("\"if … then … else\"");
                within = true;
            } else if (expression instanceof QuantifiedExpression && deciding() && !exempt) {
                decision("\"some\" or \"every\"");
                within = true;
            } else if (expression instanceof final ComparisonExpression comparison
                       && deciding() && !exempt
                       && (holdsString(comparison.getLhsExpression())
                           || holdsString(comparison.getRhsExpression()))) {
                decision("a comparison with a string");
            } else if (expression instanceof final AxisExpression axis) {
                axis(axis.getAxis());
            } else if (expression instanceof final VariableReference reference) {
                referred.add(reference.getVariableName().getLocalPart());
            }
            if (use == Use.TIME) {
                // Inside a predicate that says which node to read, a literal names a field (data[@name='c1']),
                // not part of the time
                timeChange(expression, exempt);
            }
            if (expression instanceof final CastingExpression cast && use != Use.TEST
                && DATE_TYPES.contains(cast.getTargetType().getStructuredQName().getLocalPart())) {
                problems.add("A cast to a date or time type reads a time. " + TIMES_ARE_STROOMS);
            }
            if (expression instanceof final Assignation assignation) {
                declared.add(assignation.getVariableQName().getLocalPart());
            }
            if (expression instanceof final FilterExpression filter) {
                visit(filter.getBase(), within);
                // A predicate on nodes says which node to read. A predicate on a literal or a sequence of
                // literals, as in ('Logon'[$event = 'CONNECT'], 'Logoff')[1], chooses a value instead, which is
                // a decision
                visit(filter.getFilter(), within || !choosesALiteral(filter.getBase()));
                return;
            }
            for (final Operand operand : expression.operands()) {
                visit(operand.getChildExpression(), within);
            }
        }

        // Refuses the standard functions that, given literals, map a code to a word: the string tests, a
        // replace() or translate() whose output holds letters or digits of its own, and index-of() with a
        // literal. A replace() that only rearranges what it matched ('$1') or removes characters is not a
        // decision, and is how a quoted value is unwrapped.
        private void decidingCall(final String function, final Expression[] arguments) {
            if (STRING_TESTS.contains(function)) {
                for (int i = 1; i < arguments.length; i++) {
                    if (holdsString(arguments[i])) {
                        decision(function + "() with a string");
                        return;
                    }
                }
            } else if (function.equals("replace") && arguments.length >= 3
                       && writesWords(arguments[2], true)) {
                decision("replace() that writes a word of its own");
            } else if (function.equals("translate") && arguments.length >= 3
                       && writesWords(arguments[2], false)) {
                decision("translate() that writes letters of its own");
            } else if (function.equals("index-of")) {
                for (final Expression argument : arguments) {
                    if (holdsString(argument)) {
                        decision("index-of() with a string");
                        return;
                    }
                }
            }
        }

        // Whether decisions are refused here: everywhere but in a test
        private boolean deciding() {
            return use != Use.TEST;
        }

        // Refuses what would change the time rather than select it or join its parts
        private void timeChange(final Expression expression, final boolean selecting) {
            if (!selecting && expression instanceof final StringLiteral literal
                && literal.getStringValue().chars().anyMatch(Character::isDigit)) {
                problems.add("\"time\" may not write digits of its own (\"" + literal.getStringValue() + "\"). "
                             + "Give the time exactly as the record writes it: Stroom reads a two-digit year "
                             + "itself, and takes what the time leaves out from when the stream was received.");
            } else if (expression instanceof ArithmeticExpression) {
                problems.add("\"time\" may not do arithmetic. Give the time exactly as the record writes it: "
                             + "Stroom reads seconds or milliseconds since 1970 itself.");
            }
        }

        // Whether a literal argument writes letters or digits of its own: in a replacement, what is left
        // once its group references ($1) are taken out
        private static boolean writesWords(final Expression argument, final boolean replacement) {
            if (!(argument instanceof final StringLiteral literal)) {
                return false;
            }
            final String text = replacement
                    ? literal.getStringValue().replaceAll("\\$\\d+", "")
                    : literal.getStringValue();
            return text.chars().anyMatch(Character::isLetterOrDigit);
        }

        // Whether an operand is a string literal, or a sequence holding one, such as ('CONNECT', 'X')
        // Whether a predicate on this base would choose a literal rather than say which node to read: a
        // literal, or a sequence holding one, such as ('Logon'[…], 'Logoff'). A sequence of paths, such as
        // (data[@name='a'], data[@name='b'])[@value != ''], chooses among nodes, which is reading
        private static boolean choosesALiteral(final Expression base) {
            if (base instanceof Literal) {
                return true;
            }
            if (base instanceof final Block block) {
                for (final Operand child : block.operands()) {
                    final Expression expression = child.getChildExpression();
                    if (holdsString(expression) || expression instanceof Literal
                        || (expression instanceof final FilterExpression filter && choosesALiteral(filter.getBase()))) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean holdsString(final Expression operand) {
            if (operand instanceof StringLiteral) {
                return true;
            }
            if (operand instanceof final Literal literal) {
                final GroundedValue<?> value = literal.getValue();
                for (int i = 0; i < value.getLength(); i++) {
                    if (value.itemAt(i) instanceof StringValue) {
                        return true;
                    }
                }
                return false;
            }
            if (operand instanceof final Block block) {
                for (final Operand child : block.operands()) {
                    if (holdsString(child.getChildExpression())) {
                        return true;
                    }
                }
            }
            return false;
        }

        private void axis(final byte axis) {
            if (axis == AxisInfo.FOLLOWING || axis == AxisInfo.FOLLOWING_SIBLING
                || axis == AxisInfo.PRECEDING || axis == AxisInfo.PRECEDING_SIBLING
                || axis == AxisInfo.PRECEDING_OR_ANCESTOR) {
                problems.add("The " + AxisInfo.axisName[axis] + " axis reads a record's neighbours. Each record "
                             + "is translated on its own: read only the record and its ancestors. If a record "
                             + "holds several events, the parser should split them.");
            }
        }

        private void decision(final String what) {
            problems.add("A value may not hold a decision (" + what + "). Put the decision in a table, with "
                         + "\"rows\" for the codes the sample holds, and use the table as $name.");
        }

        @Override
        public boolean isAvailable(final SymbolicName.F functionName) {
            return true;
        }

        @Override
        public Expression bind(final SymbolicName.F functionName,
                               final Expression[] staticArgs,
                               final StaticContext env,
                               final List<String> reasons) {
            final StructuredQName name = functionName.getComponentName();
            if (!allowList.allowsFunction(name.getURI(), name.getLocalPart())) {
                final String reason = allowList.reasonAgainst(name.getURI(), name.getLocalPart());
                problems.add(display(name) + "() may not be used" + (reason == null
                        ? ", because it is not on the list of functions a translation may call."
                        : ": " + reason + "."));
            }
            if (deciding() && AiXsltAllowList.FUNCTIONS_NAMESPACE.equals(name.getURI())) {
                decidingCall(name.getLocalPart(), staticArgs);
            }
            if (deciding() && readsTime(name)) {
                problems.add(display(name) + "() reads a date or time. " + TIMES_ARE_STROOMS);
            }
            if (use == Use.TIME && AiXsltAllowList.FUNCTIONS_NAMESPACE.equals(name.getURI())
                && TIME_CHANGES.contains(name.getLocalPart())) {
                problems.add(display(name) + "() could change the time. Give the time exactly as the record "
                             + "writes it, joining parts held in separate fields with concat() if need be.");
            }
            for (final Expression argument : staticArgs) {
                visit(argument, false);
            }
            return Literal.makeEmptySequence();
        }

        @Override
        public FunctionLibrary copy() {
            return this;
        }

        // Whether a function reads or makes a date or time: a standard date function, Stroom's
        // format-date, or a constructor of a date type
        private static boolean readsTime(final StructuredQName name) {
            final String local = name.getLocalPart();
            return (AiXsltAllowList.FUNCTIONS_NAMESPACE.equals(name.getURI()) && DATE_FUNCTIONS.contains(local))
                   || (AiXsltAllowList.STROOM_NAMESPACE.equals(name.getURI()) && local.equals("format-date"))
                   || (AiXsltAllowList.SCHEMA_NAMESPACE.equals(name.getURI()) && DATE_TYPES.contains(local));
        }

        private static String display(final StructuredQName name) {
            if (!name.getPrefix().isEmpty()) {
                return name.getPrefix() + ":" + name.getLocalPart();
            }
            return AiXsltAllowList.FUNCTIONS_NAMESPACE.equals(name.getURI())
                    ? name.getLocalPart()
                    : name.getEQName();
        }
    }


    // --------------------------------------------------------------------------------


    // Saxon's parser, changed to refuse the constructs that call a function without the call appearing.
    private static final class Parser extends XPathParser {

        private Parser() {
            setLanguage(XPATH, XPATH_LEVEL);
        }

        @Override
        protected Expression parseNamedFunctionReference() throws XPathException {
            throw new Refused("A mapping may not refer to a function by name and arity ('"
                              + t.currentTokenValue + "#'). Call the function.");
        }

        @Override
        protected Expression parseInlineFunction(final AnnotationList annotations) throws XPathException {
            throw new Refused("A mapping may not declare a function. Write the expression directly.");
        }

        @Override
        protected Expression makeCurriedFunction(final int offset,
                                                 final StructuredQName name,
                                                 final Expression[] args,
                                                 final IntSet placeMarkers) throws XPathException {
            throw new Refused("A mapping may not use an argument placeholder ('?') in a call to '"
                              + name.getDisplayName() + "'.");
        }
    }


    // --------------------------------------------------------------------------------


    // A refusal raised inside the parser, thrown as the exception type the parser declares.
    private static final class Refused extends XPathException {

        private final String refusal;

        private Refused(final String refusal) {
            super(refusal);
            this.refusal = refusal;
        }
    }
}
