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

import stroom.learningflow.transformation.TemplateTies;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Keeps a mapping inside the stylesheet compiled from it, so that the mapping goes wherever the stylesheet
/// goes (drafts, snapshots, the corpus, export and import) with no table or column of its own.
///
/// The mapping is a top-level element in the compiler's own namespace, which XSLT processors ignore:
///
/// ```xml
/// <lfm:mapping digest="…">{ "input": "records:2", … }</lfm:mapping>
/// ```
///
/// The digest is of the rest of the stylesheet. A person who edits the stylesheet by hand changes the rest
/// and not the digest, so [#editedByHand] can tell that the mapping no longer describes what runs. It is
/// taken of the rest as [TemplateTies#strict] leaves it, because the fragment writer stores every learned
/// stylesheet that way, adding an `xsl:mode` declaration that is Stroom's change and not a person's.
/// Applying it twice gives the same text, so a stylesheet compares the same before it is stored and after.
public final class EmbeddedMapping {

    private static final Pattern ELEMENT = Pattern.compile(
            "\\n  <lfm:mapping digest=\"([0-9a-f]{64})\">(.*?)</lfm:mapping>", Pattern.DOTALL);
    private static final String START = "<xsl:stylesheet";

    private EmbeddedMapping() {
    }

    /// Puts a mapping into the stylesheet compiled from it.
    ///
    /// @param stylesheet The stylesheet, as [MappingCompiler] wrote it.
    /// @param json       The mapping, as the model wrote it.
    /// @return The stylesheet with the mapping as its first top-level element.
    public static String embed(final String stylesheet, final String json) {
        final int start = stylesheet.indexOf(START);
        final int end = stylesheet.indexOf('>', start) + 1;
        if (start < 0 || end <= 0) {
            throw new IllegalArgumentException("Not a stylesheet");
        }
        return stylesheet.substring(0, end)
               + "\n  <lfm:mapping digest=\"" + digest(TemplateTies.strict(stylesheet)) + "\">"
               + text(json) + "</lfm:mapping>"
               + stylesheet.substring(end);
    }

    /// Reads the mapping a stylesheet holds.
    ///
    /// @param stylesheet A stylesheet.
    /// @return The mapping's JSON, or empty where the stylesheet holds none (it was learned as XSLT).
    public static Optional<String> json(final String stylesheet) {
        if (stylesheet == null) {
            return Optional.empty();
        }
        final Matcher matcher = ELEMENT.matcher(stylesheet);
        return matcher.find()
                ? Optional.of(unescape(matcher.group(2)))
                : Optional.empty();
    }

    /// Says whether a stylesheet that holds a mapping has been changed since it was compiled, so that the
    /// mapping no longer describes what runs.
    ///
    /// @param stylesheet A stylesheet.
    /// @return Whether it holds a mapping and has been changed; false for one that holds none.
    public static boolean editedByHand(final String stylesheet) {
        if (stylesheet == null) {
            return false;
        }
        final Matcher matcher = ELEMENT.matcher(stylesheet);
        if (!matcher.find()) {
            return false;
        }
        final String rest = stylesheet.substring(0, matcher.start()) + stylesheet.substring(matcher.end());
        return !digest(TemplateTies.strict(rest)).equals(matcher.group(1));
    }

    private static String digest(final String text) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String text(final String json) {
        return json.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String unescape(final String text) {
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }
}
