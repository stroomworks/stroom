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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/// Finds where each record of a parsed stream came from in the text it was parsed from, so that the review
/// screen can show a record as received and mark each field in it.
///
/// A parser does not say where each record began, so the records' field values are looked for in the text,
/// record by record in stream order, each record's search starting where the previous record's ended. A
/// value is looked for first as a whole token (not inside a longer word or number), then anywhere. A record
/// is the whole lines holding the values found. This is a best effort: a value the parser changed (an
/// escaped JSON string, a trimmed field) is not found, and a value is not marked where it can't be.
final class RawSpans {

    /// How far past the previous record a record's values are looked for, so that a value missing from the
    /// text costs a bounded search rather than one to the end of the stream.
    static final int MOST_DISTANCE = 16 * 1024;

    private final String raw;
    private int cursor;

    /// @param raw The text the stream was parsed from.
    RawSpans(final String raw) {
        this.raw = Objects.requireNonNull(raw);
    }

    /// Finds the next record.
    ///
    /// @param values The record's field values, in document order.
    /// @return The record's text and where each value is in it, or empty where none of its values can be
    ///         found, in which case the next record is looked for from the same place.
    Found next(final List<String> values) {
        final int from = cursor;
        final int limit = Math.min(raw.length(), from + MOST_DISTANCE);
        final List<int[]> spans = new ArrayList<>();
        int first = Integer.MAX_VALUE;
        int last = -1;
        int after = from;
        for (final String value : values) {
            final String needle = value == null
                    ? ""
                    : value.strip();
            if (needle.isEmpty()) {
                spans.add(null);
                continue;
            }
            // In order where the values are in order, but a parser may give fields in another order than
            // the text holds them
            int at = find(needle, after, limit);
            if (at < 0) {
                at = find(needle, from, limit);
            }
            if (at < 0) {
                spans.add(null);
                continue;
            }
            spans.add(new int[]{at, at + needle.length()});
            first = Math.min(first, at);
            last = Math.max(last, at + needle.length());
            after = at + needle.length();
        }
        if (last < 0) {
            return Found.NONE;
        }
        final int start = raw.lastIndexOf('\n', first - 1) + 1;
        final int lineEnd = raw.indexOf('\n', last);
        final int end = lineEnd < 0
                ? raw.length()
                : lineEnd;
        cursor = end;
        final List<int[]> relative = new ArrayList<>();
        for (final int[] span : spans) {
            relative.add(span == null
                    ? null
                    : new int[]{span[0] - start, span[1] - start});
        }
        return new Found(stripEnd(raw.substring(start, end)), relative);
    }

    // Where a value is: as a whole token if it is anywhere, otherwise wherever it first appears
    private int find(final String needle, final int from, final int limit) {
        int anywhere = -1;
        for (int at = raw.indexOf(needle, from); at >= 0 && at + needle.length() <= limit;
                at = raw.indexOf(needle, at + 1)) {
            if (anywhere < 0) {
                anywhere = at;
            }
            if (bounded(at, at + needle.length())) {
                return at;
            }
        }
        return anywhere;
    }

    private boolean bounded(final int start, final int end) {
        return (start == 0 || !Character.isLetterOrDigit(raw.charAt(start - 1)))
               && (end == raw.length() || !Character.isLetterOrDigit(raw.charAt(end)));
    }

    private static String stripEnd(final String text) {
        return text.endsWith("\r")
                ? text.substring(0, text.length() - 1)
                : text;
    }


    // --------------------------------------------------------------------------------


    /// One record found in the text.
    ///
    /// @param text  The whole lines holding the record's values; null where none was found.
    /// @param spans Where each value is in the text, as start and end offsets, in the order the values were
    ///              given; null for a value not found.
    record Found(String text, List<int[]> spans) {

        static final Found NONE = new Found(null, Collections.emptyList());

        /// @param index The value's position in the list given.
        /// @return Its span, or null where it wasn't found.
        int[] span(final int index) {
            return index < spans.size()
                    ? spans.get(index)
                    : null;
        }
    }
}
