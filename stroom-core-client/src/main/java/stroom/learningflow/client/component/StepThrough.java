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
import stroom.learningflow.shared.MappingPreviewLeaf;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingPreviewRecord.Outcome;
import stroom.learningflow.shared.MappingTableView;
import stroom.learningflow.shared.MappingValueView;
import stroom.learningflow.shared.MappingView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The steps the Mapping tab's **Step through this record** shows ([MappingTab]): a record worked out in the
/// order the compiled stylesheet works it out. Each value is read, then the time, then the kind is chosen, then
/// each table looks up its code, then the event is written a value at a time, or the record is held or skipped.
/// Each step names the part it is about, so that the tab can mark it, and says what it found.
final class StepThrough {

    private StepThrough() {
    }

    /// The steps for one record.
    ///
    /// @param mapping The mapping.
    /// @param record  The record.
    /// @return The steps, in order.
    static List<Step> of(final MappingView mapping, final MappingPreviewRecord record) {
        final Map<String, MappingPreviewReading> readings = new HashMap<>();
        record.getReadings().forEach(reading -> readings.put(reading.getKey(), reading));
        final List<Step> steps = new ArrayList<>();
        for (final MappingValueView value : mapping.getValues()) {
            final String key = MappingKeys.value(value.getName());
            final MappingPreviewReading reading = readings.get(key);
            steps.add(new Step(key, "$" + value.getName() + (reading == null || reading.getValue() == null
                    ? " reads nothing."
                    : " reads " + quoted(reading.getValue()) + "."), null));
        }
        if (mapping.getTime() != null) {
            final MappingPreviewReading reading = readings.get(MappingKeys.TIME);
            steps.add(new Step(MappingKeys.TIME, reading == null || reading.getValue() == null
                    ? "The record has no time."
                    : "The time is " + quoted(reading.getValue()) + ".", null));
        }
        if (!mapping.getKinds().isEmpty()) {
            steps.add(record.getKind() == null
                    ? new Step(null, "No kind's test passes, so the kind is unexpected.", null)
                    : new Step(MappingKeys.kind(record.getKind()), "It is kind " + record.getKind()
                                                                  + ", the first whose test passes.", null));
        }
        for (final MappingTableView table : mapping.getTables()) {
            final MappingPreviewReading reading = readings.get(MappingKeys.table(table.getName()));
            if (reading != null && reading.getInput() != null) {
                steps.add(reading.getRow() == null
                        ? new Step(MappingKeys.table(table.getName()), "$" + table.getName() + " looks up "
                                   + quoted(reading.getInput()) + ", and no row matches.", null)
                        : new Step(reading.getRow(), "$" + table.getName() + " looks up "
                                   + quoted(reading.getInput()) + " and gives " + quoted(reading.getValue())
                                   + ".", null));
            }
        }
        steps.addAll(outcome(record));
        return steps;
    }

    // The event written a value at a time, or why there is none
    private static List<Step> outcome(final MappingPreviewRecord record) {
        final List<Step> steps = new ArrayList<>();
        if (record.getOutcome() == Outcome.EVENT && record.isExplained()) {
            final Set<String> written = new LinkedHashSet<>();
            for (final MappingPreviewLeaf leaf : record.getLeaves()) {
                if (leaf.getSlot() != null) {
                    written.add(leaf.getSlot());
                    steps.add(new Step(leaf.getSlot(), "It writes " + leaf.getPath() + " as "
                                                       + quoted(leaf.getValue()) + ".", Set.copyOf(written)));
                }
            }
            steps.add(new Step(null, "The record became an event.", Set.copyOf(written)));
        } else if (record.getOutcome() == Outcome.EVENT) {
            steps.add(new Step(null, "The record became an event, but the mapping can't account for all of it.",
                    null));
        } else if (record.getOutcome() == Outcome.SKIPPED) {
            final String kind = record.getKind() == null
                    ? null
                    : MappingKeys.kind(record.getKind());
            steps.add(new Step(kind, "So the record is skipped: " + MappingWords.reason(record) + ".", null));
        } else if (record.getOutcome() == Outcome.HELD) {
            steps.add(new Step(null, "So the record is held for relearning, because "
                                     + MappingWords.reason(record) + ".", null));
        }
        return steps;
    }

    private static String quoted(final String text) {
        return "\"" + text + "\"";
    }


    // --------------------------------------------------------------------------------


    /// One step.
    ///
    /// @param key     The key of the part it is about; null for none.
    /// @param words   What it found.
    /// @param written The slots of the event written by the end of this step, where the event is being
    ///                written; null where it isn't, so that the whole of the output is shown.
    record Step(String key, String words, Set<String> written) {

    }
}
