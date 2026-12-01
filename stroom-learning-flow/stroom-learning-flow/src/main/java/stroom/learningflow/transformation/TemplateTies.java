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

import stroom.learningflow.transformation.StylesheetScan.Catch;
import stroom.learningflow.transformation.StylesheetScan.Mode;
import stroom.learningflow.transformation.StylesheetScan.ModeDeclaration;
import stroom.learningflow.transformation.StylesheetScan.Template;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Keeps a learned stylesheet from giving a record to the wrong template rule without saying so.
///
/// When a record matches two template rules of the same priority, XSLT leaves the choice to the processor,
/// and Saxon takes the one that comes last in the stylesheet and logs a warning. A translation whose
/// catch-all template ties with the templates it is meant to fall back from therefore gives every record to
/// the catch-all (the records-jsonl fault in `docs/learning-flow-translation-review.md`, proposal A2).
///
/// Two things are done about it here:
///
/// - [#strict] makes Saxon stop with the error `XTDE0540` instead of warning, by setting
///   `on-multiple-match="fail"` for every mode the stylesheet uses. Every learned stylesheet is run that
///   way, while it is learned and while it is served, so that a tie met while serving makes the stream
///   wait for the translation to be relearned.
/// - [#ambiguities] finds, without running the stylesheet, the commonest tie and the two things that would
///   stop the error being raised: a mode declaration that allows ties, and an `xsl:catch` that would take
///   the error. The compile check reports them, so that the model is told while it is still learning.
///
/// Neither is part of [LearnedStylesheetCheck#refusals], the safety check: a tie is a fault in a
/// translation, not something it may not do, and refusing it there would give the learner up as unsafe.
public final class TemplateTies {

    /// The code of the error Saxon raises when a record matches two template rules of the same priority in
    /// a mode that is set to fail on it.
    public static final String ERROR_CODE = "XTDE0540";

    /// What a tie means and what to do about it, in plain words, for a model or a person reading Saxon's
    /// message about one, which quotes each pattern in Saxon's compiled form.
    public static final String EXPLANATION = "A record matched two template rules of the same priority ("
                                             + ERROR_CODE + "), so which one should handle it is not "
                                             + "defined. Give the more general template (usually the "
                                             + "catch-all) priority=\"-1\", or make the patterns not "
                                             + "overlap.";

    private static final String MODE_ATTRIBUTE = "on-multiple-match";
    private static final String WARNING_ATTRIBUTE = "warning-on-multiple-match";
    private static final String FAIL = "fail";

    private TemplateTies() {
    }

    /// Lists what in a stylesheet would give a record to the wrong template rule, or would stop Saxon
    /// saying so:
    ///
    /// - template rules in the same mode, neither with a `priority`, where one pattern is a path of more than
    ///   one step and the other is the same path followed by predicates. Both have the default priority 0.5
    ///   (XSLT 3.0 §6.5), so a record that matches both goes to whichever comes last. A single step such as
    ///   `Event` has the default priority 0 and already loses to `Event[...]`, so it is not reported. Ties
    ///   written any other way are not seen here; the error from [#strict] catches them on the records the
    ///   stylesheet is run on;
    /// - an `xsl:mode` whose `on-multiple-match` is anything but `fail`, or that sets
    ///   `warning-on-multiple-match`;
    /// - an `xsl:catch` that would take `XTDE0540` from inside an `xsl:try` in which a template rule is
    ///   chosen, which would hide the tie, and any other error the translation should stop on.
    ///
    /// @param stylesheet The stylesheet, as the model wrote it.
    /// @return One sentence per fault, for the model; empty where there is none, and where the stylesheet
    ///         cannot be read, which is for the compile check to report.
    public static List<String> ambiguities(final String stylesheet) {
        if (stylesheet == null || stylesheet.isBlank()) {
            return List.of();
        }
        final StylesheetScan scan;
        try {
            scan = StylesheetScan.of(stylesheet);
        } catch (final RuntimeException e) {
            return List.of();
        }
        final List<String> faults = new ArrayList<>(ties(scan.templates()));
        for (final ModeDeclaration declaration : scan.modeDeclarations()) {
            faults.addAll(modeSettings(declaration));
        }
        for (final Catch caught : scan.catches()) {
            if (takesTies(caught.errors())) {
                faults.add("An xsl:catch around xsl:apply-templates catches "
                           + (caught.errors() == null
                        ? "every error"
                        : "errors=\"" + caught.errors() + "\"")
                           + ", which hides a record that matches two template rules of the same priority ("
                           + ERROR_CODE + ") and any other error that should stop the translation. Name "
                           + "the errors the catch is for in its errors attribute, leaving out " + ERROR_CODE
                           + ".");
            }
        }
        return faults;
    }

    /// Returns the stylesheet with `on-multiple-match="fail"` set for every mode it uses, so that Saxon
    /// stops with `XTDE0540` when a record matches two template rules of the same priority, rather than
    /// warning and giving the record to the last of them.
    ///
    /// - Every `xsl:mode` the stylesheet declares is given `on-multiple-match="fail"`, replacing any other
    ///   value, and loses any `warning-on-multiple-match`. Saxon lets a later declaration of a mode undo an
    ///   earlier one, even one that does not mention the attribute, so setting it on every declaration is
    ///   the only way the result does not depend on their order.
    /// - The unnamed mode, and each named mode the stylesheet uses without declaring it (in a `mode`
    ///   attribute or as a default mode), is given a declaration of its own. The declarations go straight
    ///   after the root's start tag, on the same line, so that every line keeps its number and Saxon's
    ///   messages still point at the text the model wrote. Each declares the XSLT namespace itself, so the
    ///   root's prefix does not matter, and names a mode in a namespace by its EQName (`Q{uri}name`), so
    ///   no prefix is needed for it either.
    ///
    /// A declaration that already says `on-multiple-match="fail"` and nothing about warnings is left alone,
    /// so applying this twice gives the same text as applying it once. A simplified stylesheet (one whose
    /// root is a literal result element) has no template rules and may not hold an `xsl:mode`, so it is
    /// returned unchanged, as is a stylesheet that cannot be read, which will fail to compile anyway.
    ///
    /// @param stylesheet The stylesheet.
    /// @return The stylesheet with the setting, or as it was where it needs none or cannot take one.
    public static String strict(final String stylesheet) {
        if (stylesheet == null || stylesheet.isBlank()) {
            return stylesheet;
        }
        final StylesheetScan scan;
        try {
            scan = StylesheetScan.of(stylesheet);
        } catch (final RuntimeException e) {
            return stylesheet;
        }
        if (!scan.stylesheetRoot()) {
            return stylesheet;
        }
        final List<StartTags.Tag> tags = StartTags.of(stylesheet);
        final StartTags.Tag root = tags.getFirst();
        if (root.selfClosing()) {
            // An empty stylesheet has no template rules to tie
            return stylesheet;
        }
        final Map<String, String> rootScope = scope(Map.of(), root);

        final List<Edit> edits = new ArrayList<>();
        final Set<Mode> declared = new LinkedHashSet<>();
        for (final StartTags.Tag tag : tags) {
            if (tag.depth() != 1) {
                continue;
            }
            final Map<String, String> scope = scope(rootScope, tag);
            if (!"mode".equals(tag.localName())
                || !AiXsltAllowList.XSLT_NAMESPACE.equals(scope.get(tag.prefix()))) {
                continue;
            }
            declared.add(tag.attribute("name")
                    .map(name -> Mode.of(name.value().strip(), scope, Mode.UNNAMED))
                    .orElse(Mode.UNNAMED));
            edits.addAll(setFail(stylesheet, tag));
        }

        final Set<Mode> needed = new LinkedHashSet<>();
        needed.add(Mode.UNNAMED);
        needed.addAll(scan.modesUsed());
        needed.removeAll(declared);
        if (!needed.isEmpty()) {
            final StringBuilder added = new StringBuilder();
            for (final Mode mode : needed) {
                added.append("<xsl:mode xmlns:xsl=\"")
                        .append(AiXsltAllowList.XSLT_NAMESPACE)
                        .append('"');
                if (mode.named()) {
                    added.append(" name=\"").append(escaped(mode.declaredName())).append('"');
                }
                added.append(' ').append(MODE_ATTRIBUTE).append("=\"").append(FAIL).append("\"/>");
            }
            edits.add(new Edit(root.end(), root.end(), added.toString()));
        }
        return applied(stylesheet, edits);
    }

    // Finds pairs of template rules that tie in the way described at #ambiguities, one sentence for each
    // general pattern with the patterns it ties with
    private static List<String> ties(final List<Template> templates) {
        final Set<Mode> modes = new LinkedHashSet<>();
        templates.forEach(template -> template.modes().stream()
                .filter(mode -> !Mode.ALL.equals(mode))
                .forEach(modes::add));
        if (modes.isEmpty() && !templates.isEmpty()) {
            modes.add(Mode.UNNAMED);
        }
        final List<String> faults = new ArrayList<>();
        for (final Mode mode : modes) {
            final List<Template> inMode = templates.stream()
                    .filter(template -> template.priority() == null || template.priority().isBlank())
                    .filter(template -> template.modes().contains(mode) || template.modes().contains(Mode.ALL))
                    .toList();
            final Map<String, List<String>> tiedWith = new LinkedHashMap<>();
            for (final Template general : inMode) {
                final String path = compact(general.match());
                if (!isMultiStepPath(path)) {
                    continue;
                }
                for (final Template specific : inMode) {
                    if (specific != general && isPathWithPredicates(compact(specific.match()), path)) {
                        tiedWith.computeIfAbsent(general.match().strip(), k -> new ArrayList<>())
                                .add(specific.match().strip());
                    }
                }
            }
            tiedWith.forEach((general, specifics) -> faults.add(tie(mode, general, specifics)));
        }
        return faults;
    }

    private static String tie(final Mode mode, final String general, final List<String> specifics) {
        final StringBuilder quoted = new StringBuilder();
        for (int i = 0; i < specifics.size(); i++) {
            if (i > 0) {
                quoted.append(i == specifics.size() - 1
                        ? " and "
                        : ", ");
            }
            quoted.append('\'').append(specifics.get(i)).append('\'');
        }
        return "The template matching '" + general + "' has the same default priority as the template"
               + (specifics.size() == 1
                ? ""
                : "s")
               + " matching " + quoted
               + (mode.named()
                ? " in mode '" + mode + "'"
                : "")
               + ", so a record that matches both is given to whichever comes last in the stylesheet ("
               + ERROR_CODE + "). Give the catch-all priority=\"-1\".";
    }

    private static List<String> modeSettings(final ModeDeclaration declaration) {
        final List<String> faults = new ArrayList<>();
        final String which = declaration.mode().named()
                ? "The xsl:mode declaration of mode '" + declaration.mode() + "'"
                : "The xsl:mode declaration of the unnamed mode";
        if (declaration.onMultipleMatch() != null && !FAIL.equals(declaration.onMultipleMatch().strip())) {
            faults.add(which + " sets " + MODE_ATTRIBUTE + "=\"" + declaration.onMultipleMatch()
                       + "\", which lets a record that matches two template rules of the same priority go to "
                       + "the last of them without saying so. Learning Flow runs every learned stylesheet "
                       + "with " + MODE_ATTRIBUTE + "=\"" + FAIL + "\"; leave the attribute out.");
        }
        if (declaration.warningOnMultipleMatch() != null) {
            faults.add(which + " sets " + WARNING_ATTRIBUTE + ", which Learning Flow does not allow, because "
                       + "a record that matches two template rules of the same priority must stop the "
                       + "translation; leave the attribute out.");
        }
        return faults;
    }

    // Whether a catch's `errors` covers XTDE0540: no attribute (every error), `*`, a wildcard local name
    // in a namespace (`err:*`, `Q{...}*`), or the code itself under any prefix or none
    private static boolean takesTies(final String errors) {
        if (errors == null || errors.isBlank()) {
            return true;
        }
        for (final String token : errors.strip().split("\\s+")) {
            if ("*".equals(token)
                || token.endsWith(":*")
                || token.endsWith("}*")
                || token.equals(ERROR_CODE)
                || token.endsWith(":" + ERROR_CODE)
                || token.endsWith("}" + ERROR_CODE)) {
                return true;
            }
        }
        return false;
    }

    // Whether a pattern, compacted, is a path of more than one step: a `/` outside brackets and quotes,
    // and no union
    private static boolean isMultiStepPath(final String pattern) {
        boolean slash = false;
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < pattern.length(); i++) {
            final char c = pattern.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '[' || c == '(') {
                depth++;
            } else if (c == ']' || c == ')') {
                depth--;
            } else if (depth == 0 && c == '|') {
                return false;
            } else if (depth == 0 && c == '/') {
                slash = true;
            }
        }
        return slash;
    }

    // Whether a pattern, compacted, is the path followed only by one or more predicates
    private static boolean isPathWithPredicates(final String pattern, final String path) {
        if (!pattern.startsWith(path) || pattern.length() == path.length()) {
            return false;
        }
        final String rest = pattern.substring(path.length());
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < rest.length(); i++) {
            final char c = rest.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (depth == 0) {
                // Something other than a predicate follows the path, e.g. another step
                return false;
            }
        }
        return depth == 0 && quote == 0;
    }

    // A pattern with the white space outside its string literals removed, so that the same pattern written
    // with different spacing compares equal
    private static String compact(final String pattern) {
        final StringBuilder compact = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < pattern.length(); i++) {
            final char c = pattern.charAt(i);
            if (quote != 0) {
                compact.append(c);
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
                compact.append(c);
            } else if (!Character.isWhitespace(c)) {
                compact.append(c);
            }
        }
        return compact.toString();
    }

    // The edits that leave a mode declaration saying on-multiple-match="fail" and nothing about warnings.
    // A removed attribute is replaced by the line breaks it held, so that no line moves.
    private static List<Edit> setFail(final String stylesheet, final StartTags.Tag tag) {
        final boolean alreadyFails = tag.attribute(MODE_ATTRIBUTE)
                .map(attribute -> FAIL.equals(attribute.value().strip()))
                .orElse(false);
        final boolean warns = tag.attribute(WARNING_ATTRIBUTE).isPresent();
        if (alreadyFails && !warns) {
            return List.of();
        }
        final List<Edit> edits = new ArrayList<>();
        for (final StartTags.Attribute attribute : tag.attributes()) {
            if (MODE_ATTRIBUTE.equals(attribute.name()) || WARNING_ATTRIBUTE.equals(attribute.name())) {
                edits.add(new Edit(attribute.start(), attribute.end(),
                        lineBreaks(stylesheet.substring(attribute.start(), attribute.end()))));
            }
        }
        edits.add(new Edit(tag.nameEnd(), tag.nameEnd(), " " + MODE_ATTRIBUTE + "=\"" + FAIL + "\""));
        return edits;
    }

    private static String lineBreaks(final String text) {
        final StringBuilder kept = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                kept.append('\n');
            }
        }
        return kept.toString();
    }

    // The namespace prefixes in scope at a tag: those of its parent and those it declares itself
    private static Map<String, String> scope(final Map<String, String> parent, final StartTags.Tag tag) {
        final Map<String, String> scope = new HashMap<>(parent);
        for (final StartTags.Attribute attribute : tag.attributes()) {
            if ("xmlns".equals(attribute.name())) {
                scope.put("", attribute.value());
            } else if (attribute.name().startsWith("xmlns:")) {
                scope.put(attribute.name().substring("xmlns:".length()), attribute.value());
            }
        }
        return scope;
    }

    private static String escaped(final String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }

    // Applies the edits from the last to the first, so that each one's offsets are still right when it is
    // applied
    private static String applied(final String text, final List<Edit> edits) {
        if (edits.isEmpty()) {
            return text;
        }
        final StringBuilder result = new StringBuilder(text);
        edits.stream()
                .sorted(Comparator.comparingInt(Edit::start).reversed())
                .forEach(edit -> result.replace(edit.start(), edit.end(), edit.replacement()));
        return result.toString();
    }


    // --------------------------------------------------------------------------------


    // Replaces the text from `start` to `end` with `replacement`; an insertion where the two are equal
    private record Edit(int start, int end, String replacement) {

    }
}
