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

package stroom.learningflow.transformation;

import stroom.learningflow.scoring.ConfinedXml;

import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A stylesheet broken down far enough for [LearnedStylesheetCheck] and [TemplateTies] to check it: the XSLT
/// elements it uses, every XPath expression in it with the namespace prefixes in scope where that expression
/// sits, the functions it declares itself, its literal text, its template rules and the modes they are in,
/// its mode declarations, and the `xsl:catch` elements that could hide an error from a template rule.
///
/// It is parsed with the restricted parser the rest of the module uses ([ConfinedXml]), so reading the
/// stylesheet cannot itself fetch a DTD or an external entity.
final class StylesheetScan {

    private final List<Instruction> instructions;
    private final List<Expression> expressions;
    private final Set<String> declaredFunctions;
    private final List<String> literals;
    private final boolean stylesheetRoot;
    private final List<Template> templates;
    private final Set<Mode> modesUsed;
    private final List<ModeDeclaration> modeDeclarations;
    private final List<Catch> catches;

    private StylesheetScan(final Handler handler) {
        this.instructions = handler.instructions;
        this.expressions = handler.expressions;
        this.declaredFunctions = handler.declaredFunctions;
        this.literals = handler.literals;
        this.stylesheetRoot = handler.stylesheetRoot;
        this.templates = handler.templates;
        this.modesUsed = handler.modesUsed;
        this.modeDeclarations = handler.modeDeclarations;
        this.catches = handler.catches;
    }

    /// Reads a stylesheet.
    ///
    /// @param stylesheet The stylesheet.
    /// @return The parts of the stylesheet.
    /// @throws IllegalArgumentException where it does not parse.
    static StylesheetScan of(final String stylesheet) {
        final Handler handler = new Handler();
        try {
            final XMLReader reader = ConfinedXml.reader();
            reader.setContentHandler(handler);
            reader.setErrorHandler(handler);
            reader.parse(new org.xml.sax.InputSource(new java.io.StringReader(stylesheet)));
        } catch (final SAXException | java.io.IOException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        return new StylesheetScan(handler);
    }

    List<Instruction> instructions() {
        return instructions;
    }

    List<Expression> expressions() {
        return expressions;
    }

    Set<String> declaredFunctions() {
        return declaredFunctions;
    }

    /// Returns every piece of non-blank text in the stylesheet, stripped, which is what it writes out as
    /// itself rather than reading from the record. String literals in its XPath are not included here;
    /// [LearnedStylesheetCheck#literals] adds those.
    ///
    /// @return The text, in the order it appears.
    List<String> literals() {
        return literals;
    }

    /// Whether the root element is `xsl:stylesheet` or `xsl:transform`. A simplified stylesheet, whose root
    /// is a literal result element, has no template rules and no top-level declarations.
    ///
    /// @return Whether it is.
    boolean stylesheetRoot() {
        return stylesheetRoot;
    }

    /// Returns every template rule: each `xsl:template` with a `match`.
    ///
    /// @return The template rules, in the order they appear.
    List<Template> templates() {
        return templates;
    }

    /// Returns every named mode the stylesheet uses: in the `mode` of a template rule or an
    /// `xsl:apply-templates`, and as a default mode. The unnamed mode and the special values (`#all`,
    /// `#current`, `#default` and `#unnamed`) are not included.
    ///
    /// @return The named modes.
    Set<Mode> modesUsed() {
        return modesUsed;
    }

    /// Returns every `xsl:mode` declaration.
    ///
    /// @return The declarations, in the order they appear.
    List<ModeDeclaration> modeDeclarations() {
        return modeDeclarations;
    }

    /// Returns each `xsl:catch` of an `xsl:try` that contains `xsl:apply-templates`, `xsl:next-match` or
    /// `xsl:apply-imports`, i.e. each catch that could take an error raised while a template rule is chosen.
    ///
    /// @return The catches, in the order their `xsl:try` elements end.
    List<Catch> catches() {
        return catches;
    }


    // --------------------------------------------------------------------------------


    // Collects the elements, expressions, declarations and text as SAX reports them, keeping track of the
    // namespace prefixes in scope so that each expression can resolve its own.
    private static final class Handler extends DefaultHandler {

        private final List<Instruction> instructions = new ArrayList<>();
        private final List<Expression> expressions = new ArrayList<>();
        private final Set<String> declaredFunctions = new HashSet<>();
        private final List<String> literals = new ArrayList<>();
        private final Deque<Map<String, String>> scopes = new ArrayDeque<>();
        private Map<String, String> pending = new HashMap<>();
        private boolean root = true;
        private boolean stylesheetRoot;
        private final List<Template> templates = new ArrayList<>();
        private final Set<Mode> modesUsed = new LinkedHashSet<>();
        private final List<ModeDeclaration> modeDeclarations = new ArrayList<>();
        private final List<Catch> catches = new ArrayList<>();
        // The default mode in force at each open element, innermost first
        private final Deque<Mode> defaultModes = new ArrayDeque<>();
        // The local name of each open element of the XSLT namespace, innermost first; empty for any other
        private final Deque<String> open = new ArrayDeque<>();
        // The xsl:try elements that are open, innermost first
        private final Deque<TryFrame> tries = new ArrayDeque<>();

        @Override
        public void startPrefixMapping(final String prefix, final String uri) {
            pending.put(prefix, uri);
        }

        @Override
        public void startElement(final String uri,
                                 final String localName,
                                 final String qName,
                                 final Attributes attributes) {
            final Map<String, String> scope = new HashMap<>(scopes.isEmpty()
                    ? Map.of()
                    : scopes.peek());
            scope.putAll(pending);
            pending = new HashMap<>();
            scopes.push(scope);

            final boolean xslt = AiXsltAllowList.XSLT_NAMESPACE.equals(uri);
            if (root) {
                root = false;
                stylesheetRoot = xslt && ("stylesheet".equals(localName) || "transform".equals(localName));
            }
            final Mode defaultMode = defaultMode(xslt, attributes, scope);
            defaultModes.push(defaultMode);
            if (xslt) {
                modes(localName, attributes, scope, defaultMode);
                tryAndCatch(localName, attributes);
            }
            open.push(xslt
                    ? localName
                    : "");
            if (xslt) {
                instructions.add(new Instruction(localName));
                if ("function".equals(localName)) {
                    final String name = attributes.getValue("name");
                    if (name != null) {
                        declaredFunctions.add(name.trim());
                    }
                }
            }
            for (int i = 0; i < attributes.getLength(); i++) {
                final String attributeName = attributes.getLocalName(i);
                final String value = attributes.getValue(i);
                if (value == null || value.isBlank()) {
                    continue;
                }
                if (xslt && LearnedStylesheetCheck.XPATH_ATTRIBUTES.contains(attributeName)) {
                    expressions.add(new Expression(value, scope));
                } else {
                    // Any other attribute may hold attribute value templates, and a literal result
                    // element's attributes are the usual place for them
                    for (final String braced : braced(value)) {
                        expressions.add(new Expression(braced, scope));
                    }
                }
            }
        }

        @Override
        public void endElement(final String uri, final String localName, final String qName) {
            scopes.pop();
            defaultModes.pop();
            open.pop();
            if (AiXsltAllowList.XSLT_NAMESPACE.equals(uri) && "try".equals(localName)) {
                final TryFrame frame = tries.pop();
                if (frame.templateRules) {
                    frame.catchErrors.forEach(errors -> catches.add(new Catch(errors)));
                }
            }
        }

        // The default mode in force at an element: its own `default-mode` (`xsl:default-mode` on a literal
        // result element) where it has one, otherwise its parent's
        private Mode defaultMode(final boolean xslt,
                                 final Attributes attributes,
                                 final Map<String, String> scope) {
            final String value = xslt
                    ? attributes.getValue("", "default-mode")
                    : attributes.getValue(AiXsltAllowList.XSLT_NAMESPACE, "default-mode");
            if (value == null || value.isBlank()) {
                return defaultModes.isEmpty()
                        ? Mode.UNNAMED
                        : defaultModes.peek();
            }
            final Mode mode = Mode.of(value.strip(), scope, Mode.UNNAMED);
            if (mode.named()) {
                modesUsed.add(mode);
            }
            return mode;
        }

        // Records the template rules, the modes used and the mode declarations
        private void modes(final String localName,
                           final Attributes attributes,
                           final Map<String, String> scope,
                           final Mode defaultMode) {
            switch (localName) {
                case "template" -> {
                    final List<Mode> modes = modeList(attributes.getValue("mode"), scope, defaultMode);
                    final String match = attributes.getValue("match");
                    if (match != null) {
                        templates.add(new Template(match, modes, attributes.getValue("priority")));
                    }
                }
                case "apply-templates" -> modeList(attributes.getValue("mode"), scope, defaultMode);
                case "mode" -> {
                    final String name = attributes.getValue("name");
                    modeDeclarations.add(new ModeDeclaration(name == null || name.isBlank()
                            ? Mode.UNNAMED
                            : Mode.of(name.strip(), scope, defaultMode),
                            attributes.getValue("on-multiple-match"),
                            attributes.getValue("warning-on-multiple-match")));
                }
                default -> {
                    // Nothing else names a mode a template rule is chosen in
                }
            }
        }

        // Reads a `mode` attribute's list of modes, adding the named ones to those used. No attribute means
        // the default mode, as `#default` does.
        private List<Mode> modeList(final String value,
                                    final Map<String, String> scope,
                                    final Mode defaultMode) {
            if (value == null || value.isBlank()) {
                return List.of(defaultMode);
            }
            final List<Mode> modes = new ArrayList<>();
            for (final String token : value.strip().split("\\s+")) {
                final Mode mode = Mode.of(token, scope, defaultMode);
                if (mode != null) {
                    modes.add(mode);
                    if (mode.named()) {
                        modesUsed.add(mode);
                    }
                }
            }
            return modes;
        }

        // Keeps track of xsl:try elements, whether a template rule is chosen inside one, and their catches
        private void tryAndCatch(final String localName, final Attributes attributes) {
            switch (localName) {
                case "try" -> tries.push(new TryFrame());
                case "catch" -> {
                    if (!tries.isEmpty() && "try".equals(open.peek())) {
                        tries.peek().catchErrors.add(attributes.getValue("errors"));
                    }
                }
                case "apply-templates", "next-match", "apply-imports" -> {
                    for (final TryFrame frame : tries) {
                        frame.templateRules = true;
                    }
                }
                default -> {
                    // Nothing else bears on what a catch can take
                }
            }
        }

        @Override
        public void characters(final char[] ch, final int start, final int length) {
            // Text holds expressions in braces only where expand-text is on (a text value template), which
            // this scan does not track; checking braces in all text costs nothing and closes the gap
            final String text = new String(ch, start, length);
            if (!text.isBlank()) {
                // Text the stylesheet writes out as itself is the likeliest place for a value copied from
                // the stream it was learned on
                literals.add(text.strip());
            }
            if (text.indexOf('{') >= 0) {
                final Map<String, String> scope = scopes.isEmpty()
                        ? Map.of()
                        : scopes.peek();
                for (final String braced : braced(text)) {
                    expressions.add(new Expression(braced, scope));
                }
            }
        }

        // Returns the expressions inside the braces of an attribute value template, in order. `{{` is read as
        // an escaped brace rather than the start of an expression.
        private static List<String> braced(final String value) {
            final List<String> found = new ArrayList<>();
            int i = 0;
            while (i < value.length()) {
                final char c = value.charAt(i);
                if (c == '{') {
                    if (i + 1 < value.length() && value.charAt(i + 1) == '{') {
                        i += 2;
                        continue;
                    }
                    final int close = closing(value, i + 1);
                    if (close < 0) {
                        // Don't skip an unclosed brace: pass the rest to the check, which refuses what it
                        // cannot make sense of
                        found.add(value.substring(i + 1));
                        return found;
                    }
                    found.add(value.substring(i + 1, close));
                    i = close + 1;
                } else {
                    i++;
                }
            }
            return found;
        }

        // Returns the index of the closing brace at or after `from` (just after the opening brace), ignoring
        // braces inside string literals, or -1 if there is none.
        private static int closing(final String value, final int from) {
            char quote = 0;
            for (int i = from; i < value.length(); i++) {
                final char c = value.charAt(i);
                if (quote == 0 && (c == '\'' || c == '"')) {
                    quote = c;
                } else if (quote != 0 && c == quote) {
                    quote = 0;
                } else if (quote == 0 && c == '}') {
                    return i;
                }
            }
            return -1;
        }
    }


    // --------------------------------------------------------------------------------


    /// An element of the XSLT namespace.
    ///
    /// @param localName Its local name, e.g. `value-of`.
    record Instruction(String localName) {

    }


    // --------------------------------------------------------------------------------


    /// An XPath expression, with the namespace prefixes in scope where it sits.
    ///
    /// @param text  The expression.
    /// @param scope The prefixes in scope, by prefix.
    record Expression(String text, Map<String, String> scope) {

        /// Resolves a function name's prefix to its namespace.
        ///
        /// @param prefix The prefix, or null for none.
        /// @return The namespace it stands for; the standard function library for no prefix, and null for a
        ///         prefix the stylesheet does not declare.
        String resolve(final String prefix) {
            if (prefix == null) {
                return AiXsltAllowList.FUNCTIONS_NAMESPACE;
            }
            return scope.get(prefix);
        }
    }


    // --------------------------------------------------------------------------------


    // An open xsl:try: whether a template rule is chosen inside it, and the `errors` of each of its catches
    // (null where a catch has none, which means every error)
    private static final class TryFrame {

        private boolean templateRules;
        private final List<String> catchErrors = new ArrayList<>();
    }


    // --------------------------------------------------------------------------------


    /// A template rule.
    ///
    /// @param match    Its `match` pattern, as written.
    /// @param modes    The modes it applies in; [Mode#ALL] for `#all`.
    /// @param priority Its `priority`, as written, or null where it has none.
    record Template(String match, List<Mode> modes, String priority) {

    }


    // --------------------------------------------------------------------------------


    /// A mode, by its expanded name.
    ///
    /// @param uri       Its namespace URI: empty for a name with no namespace, null for the unnamed mode, for
    ///                  [#ALL], and for a name whose prefix the stylesheet does not declare.
    /// @param localName Its local name, or the name as written where its prefix is not declared.
    record Mode(String uri, String localName) {

        /// The unnamed mode.
        static final Mode UNNAMED = new Mode(null, "#unnamed");
        /// Every mode, as `mode="#all"` on a template rule says.
        static final Mode ALL = new Mode(null, "#all");

        /// Reads one mode name as written in a `mode`, `name` or `default-mode` attribute.
        ///
        /// @param token       The name: an EQName (`Q{uri}local`), a prefixed or unprefixed name, or one of
        ///                    `#all`, `#current`, `#default` and `#unnamed`.
        /// @param scope       The namespace prefixes in scope where it is written.
        /// @param defaultMode What `#default` stands for there.
        /// @return The mode; null for `#current`, which names no mode of its own.
        static Mode of(final String token, final Map<String, String> scope, final Mode defaultMode) {
            switch (token) {
                case "#all" -> {
                    return ALL;
                }
                case "#unnamed" -> {
                    return UNNAMED;
                }
                case "#default" -> {
                    return defaultMode;
                }
                case "#current" -> {
                    return null;
                }
                default -> {
                    // A name
                }
            }
            if (token.startsWith("Q{")) {
                final int close = token.indexOf('}');
                if (close > 0) {
                    return new Mode(token.substring(2, close), token.substring(close + 1));
                }
            }
            final int colon = token.indexOf(':');
            if (colon < 0) {
                return new Mode("", token);
            }
            final String uri = scope.get(token.substring(0, colon));
            return uri == null
                    ? new Mode(null, token)
                    : new Mode(uri, token.substring(colon + 1));
        }

        /// Whether this is a named mode, rather than the unnamed mode or [#ALL].
        ///
        /// @return Whether it is.
        boolean named() {
            return !equals(UNNAMED) && !equals(ALL);
        }

        /// Returns the name as an `xsl:mode` declaration can be given it whatever prefixes are in scope:
        /// the local name where it has no namespace, otherwise an EQName.
        ///
        /// @return The name.
        String declaredName() {
            return uri == null || uri.isEmpty()
                    ? localName
                    : "Q{" + uri + "}" + localName;
        }

        /// Returns the name to show a person or a model.
        ///
        /// @return The name.
        @Override
        public String toString() {
            return named()
                    ? declaredName()
                    : localName;
        }
    }


    // --------------------------------------------------------------------------------


    /// An `xsl:mode` declaration.
    ///
    /// @param mode                   The mode it declares.
    /// @param onMultipleMatch        Its `on-multiple-match`, as written, or null where it has none.
    /// @param warningOnMultipleMatch Its `warning-on-multiple-match`, as written, or null where it has none.
    record ModeDeclaration(Mode mode, String onMultipleMatch, String warningOnMultipleMatch) {

    }


    // --------------------------------------------------------------------------------


    /// An `xsl:catch` of an `xsl:try` inside which a template rule is chosen.
    ///
    /// @param errors Its `errors`, as written, or null where it has none, which means every error.
    record Catch(String errors) {

    }
}
