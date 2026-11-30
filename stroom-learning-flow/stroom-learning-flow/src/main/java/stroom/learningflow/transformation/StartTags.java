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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/// Finds the start tags of the root element and its children in XML text, with where each tag and each of
/// its attributes sits in the text, so that a declaration can be added to a stylesheet, or an attribute set
/// on one, without parsing and writing the stylesheet out again. Writing it out again would change its
/// layout, and with it the line numbers that Saxon's messages give, which are what the model is pointed
/// at.
///
/// It reads only as much XML as that needs. Comments, processing instructions, CDATA sections and a
/// document type declaration are skipped, and an attribute value may hold a `>`. It is used only on text
/// that [StylesheetScan] has already parsed, so it does not check that the text is well formed.
final class StartTags {

    private StartTags() {
    }

    /// Reads the start tags at depth 0 (the root) and depth 1 (its children).
    ///
    /// @param text The XML.
    /// @return The tags, in the order they appear.
    static List<Tag> of(final String text) {
        final List<Tag> tags = new ArrayList<>();
        int depth = 0;
        int i = 0;
        while (i < text.length()) {
            if (text.charAt(i) != '<') {
                i++;
            } else if (text.startsWith("<!--", i)) {
                i = after(text, "-->", i + 4);
            } else if (text.startsWith("<![CDATA[", i)) {
                i = after(text, "]]>", i + 9);
            } else if (text.startsWith("<?", i)) {
                i = after(text, "?>", i + 2);
            } else if (text.startsWith("<!", i)) {
                i = after(text, ">", i + 2);
            } else if (text.startsWith("</", i)) {
                depth--;
                i = after(text, ">", i + 2);
            } else {
                final Tag tag = tag(text, i, depth);
                if (depth <= 1) {
                    tags.add(tag);
                }
                if (!tag.selfClosing()) {
                    depth++;
                }
                i = tag.end();
            }
        }
        return tags;
    }

    // Reads the start tag that begins at `start`
    private static Tag tag(final String text, final int start, final int depth) {
        int i = start + 1;
        while (i < text.length() && !isNameEnd(text.charAt(i))) {
            i++;
        }
        final String name = text.substring(start + 1, i);
        final int nameEnd = i;
        final List<Attribute> attributes = new ArrayList<>();
        while (i < text.length()) {
            final char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '>') {
                return new Tag(name, depth, start, nameEnd, i + 1, false, attributes);
            } else if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '>') {
                return new Tag(name, depth, start, nameEnd, i + 2, true, attributes);
            } else {
                final int attributeStart = i;
                while (i < text.length() && text.charAt(i) != '=' && !isNameEnd(text.charAt(i))) {
                    i++;
                }
                final String attributeName = text.substring(attributeStart, i);
                while (i < text.length() && text.charAt(i) != '\'' && text.charAt(i) != '"') {
                    i++;
                }
                if (i >= text.length()) {
                    break;
                }
                final char quote = text.charAt(i);
                final int close = text.indexOf(quote, i + 1);
                if (close < 0) {
                    break;
                }
                attributes.add(new Attribute(attributeName, text.substring(i + 1, close), attributeStart,
                        close + 1));
                i = close + 1;
            }
        }
        return new Tag(name, depth, start, nameEnd, text.length(), true, attributes);
    }

    private static boolean isNameEnd(final char c) {
        return Character.isWhitespace(c) || c == '>' || c == '/' || c == '=';
    }

    // The index just after the next occurrence of `end` at or after `from`, or the end of the text
    private static int after(final String text, final String end, final int from) {
        final int found = text.indexOf(end, from);
        return found < 0
                ? text.length()
                : found + end.length();
    }


    // --------------------------------------------------------------------------------


    /// A start tag.
    ///
    /// @param name        The element's name as written, with its prefix.
    /// @param depth       0 for the root, 1 for its children.
    /// @param start       The index of its `<`.
    /// @param nameEnd     The index just after its name.
    /// @param end         The index just after its `>`.
    /// @param selfClosing Whether it ends `/>`.
    /// @param attributes  Its attributes, in the order they appear.
    record Tag(String name,
               int depth,
               int start,
               int nameEnd,
               int end,
               boolean selfClosing,
               List<Attribute> attributes) {

        /// Returns an attribute by its name as written.
        ///
        /// @param attributeName The name, with any prefix.
        /// @return The attribute, if the tag has it.
        Optional<Attribute> attribute(final String attributeName) {
            return attributes.stream().filter(attribute -> attribute.name().equals(attributeName)).findFirst();
        }

        /// Returns the prefix of the element's name.
        ///
        /// @return The prefix, or empty for none.
        String prefix() {
            final int colon = name.indexOf(':');
            return colon < 0
                    ? ""
                    : name.substring(0, colon);
        }

        /// Returns the local part of the element's name.
        ///
        /// @return The local name.
        String localName() {
            return name.substring(name.indexOf(':') + 1);
        }
    }


    // --------------------------------------------------------------------------------


    /// An attribute of a start tag.
    ///
    /// @param name  Its name as written, with any prefix.
    /// @param value Its value as written, without its quotes and with no entities expanded.
    /// @param start The index of the first character of its name.
    /// @param end   The index just after its closing quote.
    record Attribute(String name, String value, int start, int end) {

    }
}
