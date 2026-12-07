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

package stroom.learningflow.client.component;

import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingSlotView;

import java.util.ArrayList;
import java.util.List;

/// The words the Mapping tab ([MappingTab]) and its panes say about a record and a mapping, kept apart from the
/// panes so that they can be tested without a browser.
final class MappingWords {

    /// The widest a field's name is padded to, so that a few long names (`EventData/Data[@Name='…']`) don't push
    /// every value far to the right.
    static final int MOST_PADDING = 24;

    private MappingWords() {
    }

    /// Each field as a line: its name, padded so that the values line up (up to [#MOST_PADDING]), then its value.
    ///
    /// @param shown The record's fields.
    /// @return The lines.
    static List<String> fieldLines(final List<MappingPreviewField> shown) {
        int width = 0;
        for (final MappingPreviewField field : shown) {
            width = Math.max(width, field.getName().length());
        }
        width = Math.min(width, MOST_PADDING);
        final List<String> lines = new ArrayList<>();
        for (final MappingPreviewField field : shown) {
            final StringBuilder line = new StringBuilder(field.getName());
            // Two spaces at least, after a name too long to pad
            do {
                line.append(' ');
            } while (line.length() < width + 2 || line.charAt(line.length() - 2) != ' ');
            lines.add(line.append(field.getValue() == null
                    ? ""
                    : field.getValue()).toString());
        }
        return lines;
    }

    /// What a record became, in words.
    ///
    /// @param record The record, or null.
    /// @return E.g. `Became an event.` or `Held for relearning, because table granted has no row for "MAYBE".`
    static String outcome(final MappingPreviewRecord record) {
        if (record == null || record.getOutcome() == null) {
            return "";
        }
        return switch (record.getOutcome()) {
            case EVENT -> "Became an event.";
            case SKIPPED -> "Skipped, as its kind says: " + reason(record) + ".";
            case HELD -> "Held for relearning, because " + reason(record) + ".";
        };
    }

    /// The stylesheet's reason a record is skipped or held, without the `kind …: ` the compiler puts before a
    /// skip's own words.
    ///
    /// @param record The record.
    /// @return E.g. `Heartbeats are not events`.
    static String reason(final MappingPreviewRecord record) {
        final String reason = record.getReason() == null
                ? "it says nothing more"
                : record.getReason();
        final int colon = reason.indexOf(": ");
        return record.getOutcome() == MappingPreviewRecord.Outcome.SKIPPED && reason.startsWith("kind ")
               && colon > 0
                ? reason.substring(colon + 2)
                : reason;
    }

    /// What a record's chip in the records strip says it is, as its accessible name and tooltip.
    ///
    /// @param record The record.
    /// @return E.g. `Record 4: held for relearning`, `Record 1: an event, of kind logon` or `Suggested,
    ///         granted: not in the sample (record 1 with result changed): held for relearning`.
    static String chip(final MappingPreviewRecord record) {
        final String became = switch (record.getOutcome()) {
            case EVENT -> "an event";
            case HELD -> "held for relearning";
            case SKIPPED -> "skipped";
        };
        final String which = record.getSuggestion() == null
                ? "Record " + record.getNumber()
                : "Suggested, " + record.getSuggestion() + " (" + copy(record) + ")";
        return which + ": " + became + (record.getKind() == null
                ? ""
                : ", of kind " + record.getKind());
    }

    /// What a record's chip in the records strip shows.
    ///
    /// @param record The record.
    /// @return Its number in the stream, or for a suggested record what it tries, e.g.
    ///         `granted: not in the sample`.
    static String chipText(final MappingPreviewRecord record) {
        return record.getSuggestion() == null
                ? String.valueOf(record.getNumber())
                : record.getSuggestion();
    }

    /// Says that a record isn't one of the stream's but a copy of one with values changed.
    ///
    /// @param record The record.
    /// @return E.g. `Not a record of the stream: record 1 with result changed to try it.`; null for a record of
    ///         the stream, as it is.
    static String copied(final MappingPreviewRecord record) {
        if (record == null || record.getChanged().isEmpty() && record.getSuggestion() == null) {
            return null;
        }
        return "Not a record of the stream: " + copy(record) + " to try it.";
    }

    // E.g. "record 1 with result and user changed"
    private static String copy(final MappingPreviewRecord record) {
        final List<String> changed = record.getChanged();
        if (changed.isEmpty()) {
            return "record " + record.getNumber();
        }
        final String names = changed.size() == 1
                ? changed.get(0)
                : String.join(", ", changed.subList(0, changed.size() - 1)) + " and " + changed.get(
                        changed.size() - 1);
        return "record " + record.getNumber() + " with " + names + " changed";
    }

    /// What a suggested record is, in place of where it is among the stream's records.
    ///
    /// @param record The record.
    /// @return E.g. `Suggested record: granted: not in the sample`.
    static String suggested(final MappingPreviewRecord record) {
        return "Suggested record: " + record.getSuggestion();
    }

    /// Where the record shown is among those shown and in the stream.
    ///
    /// @param index  The record's place among those shown, from 0.
    /// @param shown  How many records are shown.
    /// @param total  How many the stream holds.
    /// @param number The record's place in the stream, from 1.
    /// @return E.g. "Record 2 of 5" or "Record 2 of 200 shown (number 40 of 1,000 in the stream)".
    static String position(final int index, final int shown, final int total, final Integer number) {
        if (shown >= total) {
            return "Record " + (index + 1) + " of " + shown;
        }
        return "Record " + (index + 1) + " of " + shown + " shown (number " + number + " of "
               + PlainWords.number(total) + " in the stream)";
    }

    /// What a value, table or time gave for the record shown, e.g. `→ "ALICE"`.
    ///
    /// @param reading The reading, or null where no record is shown.
    /// @return The words, or null for none.
    static String reading(final MappingPreviewReading reading) {
        if (reading == null) {
            return null;
        }
        return reading.getValue() == null
                ? "→ nothing"
                : "→ " + quoted(reading.getValue());
    }

    /// A slot as a line: its path, and what it holds.
    ///
    /// @param slot The slot.
    /// @return E.g. `EventSource/User/Id = $user`.
    static String slot(final MappingSlotView slot) {
        return slot.getPath() + " = " + (slot.holdsRemaining()
                ? "the fields nothing else reads, from " + slot.getRemaining()
                : slot.getExpression());
    }

    /// @param text Some text.
    /// @return It in double quotes.
    static String quoted(final String text) {
        return "\"" + text + "\"";
    }
}
