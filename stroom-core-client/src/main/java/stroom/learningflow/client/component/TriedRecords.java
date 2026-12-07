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
import stroom.learningflow.shared.MappingPreviewRecord;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/// A record of the Mapping tab ([MappingTab]) with values a person changed to try it: which values to send, and
/// how the record that comes back is shown. Kept apart from the tab so that it can be tested without a browser.
final class TriedRecords {

    private TriedRecords() {
    }

    /// The values a person changed, to send with the record to try it.
    ///
    /// @param base   The record the values were changed in.
    /// @param values Every field's value as it now stands, in the record's order.
    /// @return The fields whose value differs from the record's, with their new values; empty where none does.
    static List<MappingPreviewField> changes(final MappingPreviewRecord base, final List<MappingPreviewField> values) {
        final List<MappingPreviewField> changes = new ArrayList<>();
        for (final MappingPreviewField value : values) {
            final boolean same = base.getFields().stream()
                    .anyMatch(field -> field.getName().equals(value.getName())
                                       && Objects.equals(field.getValue(), value.getValue()));
            if (!same) {
                changes.add(new MappingPreviewField(value.getName(), value.getValue(), null, null));
            }
        }
        return changes;
    }

    /// The record that came back, as the tab shows it: what it suggests, if anything, is the record's it was
    /// copied from, and the fields changed are those changed in either.
    ///
    /// @param base  The record the values were changed in.
    /// @param tried The record that came back.
    /// @return The record to show.
    static MappingPreviewRecord of(final MappingPreviewRecord base, final MappingPreviewRecord tried) {
        final Set<String> changed = new LinkedHashSet<>(base.getChanged());
        changed.addAll(tried.getChanged());
        return new MappingPreviewRecord(tried.getNumber(), tried.getRaw(), tried.getFields(), tried.getParsed(),
                tried.getReadings(), tried.getKind(), tried.getOutcome(), tried.getReason(), tried.getOutput(),
                tried.getLeaves(), tried.isExplained(), base.getSuggestion(), new ArrayList<>(changed));
    }
}
