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

import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewLeaf;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/// What the Mapping tab's trace bar says about the part a person selected ([MappingTab]): what it is, what it
/// reads, what reads it, what it is on the record shown, and how many of the stream's records use it. Kept apart
/// from the tab so that the wording can be read and tested on its own, like [PlainWords].
final class TraceWords {

    private TraceWords() {
    }

    /// What a part is called at the head of the trace bar.
    ///
    /// @param key The part's key.
    /// @return E.g. `Field result`, `Row "GRANTED" of $granted` or `EventDetail/Authenticate/Action, for kind logon`.
    static String title(final String key) {
        final MappingKeys.Key parsed = MappingKeys.parse(key);
        return switch (parsed.getPart()) {
            case FIELD -> "Field " + parsed.getName();
            case VALUE -> "Value $" + parsed.getName();
            case TABLE -> "Table $" + parsed.getName();
            case ROW -> "Row \"" + parsed.getDetail() + "\" of $" + parsed.getName();
            case TIME -> "The record's time";
            case KIND -> "Kind " + parsed.getName();
            case SLOT -> parsed.getDetail() + (parsed.getName() == null
                    ? ""
                    : ", for kind " + parsed.getName());
        };
    }

    /// What a part is called in the middle of a sentence.
    ///
    /// @param key The part's key.
    /// @return E.g. `field result`, `$granted`, `row "GRANTED"` or `EventDetail/Authenticate/Action`.
    static String name(final String key) {
        final MappingKeys.Key parsed = MappingKeys.parse(key);
        return switch (parsed.getPart()) {
            case FIELD -> "field " + parsed.getName();
            case VALUE, TABLE -> "$" + parsed.getName();
            case ROW -> "row \"" + parsed.getDetail() + "\"";
            case TIME -> "the time";
            case KIND -> "kind " + parsed.getName();
            case SLOT -> parsed.getDetail();
        };
    }

    /// Where a part comes from and where it goes, in words.
    ///
    /// @param key     The part's key.
    /// @param sources What it reads or is held by directly.
    /// @param readers What reads or holds it directly.
    /// @return One or two sentences.
    static String links(final String key, final List<String> sources, final List<String> readers) {
        final MappingKeys.Part part = MappingKeys.parse(key).getPart();
        final StringBuilder said = new StringBuilder();
        if (part == MappingKeys.Part.FIELD) {
            said.append("A field of the record.");
        } else if (sources.isEmpty()) {
            said.append(part == MappingKeys.Part.SLOT
                    ? "Holds a fixed value, read from nothing."
                    : "Reads nothing in the record or the mapping.");
        } else {
            said.append(part == MappingKeys.Part.ROW
                    ? "In " + names(sources) + "."
                    : "Reads " + names(sources) + ".");
        }
        said.append(' ');
        if (readers.isEmpty()) {
            said.append(switch (part) {
                case FIELD -> "Nothing in the mapping reads it, so it isn't in the event.";
                case SLOT, TIME -> "It is written in the event.";
                default -> "Nothing in the mapping reads it.";
            });
        } else {
            said.append("Read by ").append(names(readers)).append('.');
        }
        return said.toString();
    }

    /// What a part is on the record shown.
    ///
    /// @param key    The part's key.
    /// @param record The record shown.
    /// @return A sentence, e.g. `On this record: "ALICE".`
    static String onRecord(final String key, final MappingPreviewRecord record) {
        final MappingKeys.Key parsed = MappingKeys.parse(key);
        return switch (parsed.getPart()) {
            case FIELD -> record.getFields().stream()
                    .filter(field -> field.getName().equals(parsed.getName()))
                    .map(MappingPreviewField::getValue)
                    .findFirst()
                    .map(value -> "On this record: " + quoted(value) + ".")
                    .orElse("This record doesn't have it.");
            case VALUE, TIME -> reading(record, key)
                    .map(reading -> reading.getValue() == null
                            ? "On this record it gives nothing."
                            : "On this record: " + quoted(reading.getValue()) + ".")
                    .orElse("");
            case TABLE -> reading(record, key)
                    .map(TraceWords::table)
                    .orElse("");
            case ROW -> MappingTrace.usedBy(key, record)
                    ? "This record matched it."
                    : "This record didn't match it.";
            case KIND -> MappingTrace.usedBy(key, record)
                    ? "This record is of this kind."
                    : "This record isn't of this kind.";
            case SLOT -> record.getLeaves().stream()
                    .filter(leaf -> key.equals(leaf.getSlot()))
                    .map(MappingPreviewLeaf::getValue)
                    .findFirst()
                    .map(value -> "On this record it wrote " + quoted(value) + ".")
                    .orElse("It wrote nothing for this record.");
        };
    }

    /// How many of the stream's records use a row or kind.
    ///
    /// @param key   The part's key.
    /// @param uses  How many records each row and kind was used by, by key.
    /// @param total How many records the stream holds.
    /// @return E.g. `Matched by 3 of the stream's 5 records.`; empty for a part that isn't counted.
    static String uses(final String key, final Map<String, Integer> uses, final int total) {
        final MappingKeys.Part part = MappingKeys.parse(key).getPart();
        if (part != MappingKeys.Part.ROW && part != MappingKeys.Part.KIND) {
            return "";
        }
        final int used = uses.getOrDefault(key, 0);
        final String verb = part == MappingKeys.Part.ROW
                ? "Matched by "
                : "Taken by ";
        if (used == 0) {
            return verb + "none of the stream's " + PlainWords.count(total, "record") + ".";
        }
        return verb + PlainWords.number(used) + " of the stream's " + PlainWords.count(total, "record") + ".";
    }

    /// What the button that steps to the next record using a part says.
    ///
    /// @param number The next record's number in the stream.
    /// @return E.g. `Show record 4, which uses it`.
    static String next(final Integer number) {
        return "Show record " + number + ", which uses it";
    }

    private static String table(final MappingPreviewReading reading) {
        if (reading.getInput() == null) {
            return "On this record it reads nothing.";
        }
        return reading.getRow() == null
                ? "On this record it read " + quoted(reading.getInput()) + ", which no row matches."
                : "On this record it read " + quoted(reading.getInput()) + " and gave "
                  + quoted(reading.getValue()) + ".";
    }

    private static Optional<MappingPreviewReading> reading(final MappingPreviewRecord record, final String key) {
        return record.getReadings().stream()
                .filter(reading -> key.equals(reading.getKey()))
                .findFirst();
    }

    private static String names(final List<String> keys) {
        final List<String> names = new ArrayList<>();
        for (final String key : keys) {
            final String name = name(key);
            if (!names.contains(name)) {
                names.add(name);
            }
        }
        return PlainWords.list(names);
    }

    private static String quoted(final String text) {
        return "\"" + (text == null
                ? ""
                : text) + "\"";
    }
}
