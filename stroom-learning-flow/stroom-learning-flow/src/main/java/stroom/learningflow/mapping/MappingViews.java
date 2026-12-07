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

import stroom.learningflow.mapping.Mapping.Kind;
import stroom.learningflow.mapping.Mapping.Slot;
import stroom.learningflow.mapping.Mapping.Table;
import stroom.learningflow.shared.MappingKindView;
import stroom.learningflow.shared.MappingRowView;
import stroom.learningflow.shared.MappingSlotView;
import stroom.learningflow.shared.MappingTableView;
import stroom.learningflow.shared.MappingTimeView;
import stroom.learningflow.shared.MappingValueView;
import stroom.learningflow.shared.MappingView;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/// Turns a [Mapping] into the [MappingView] the review screen shows, keeping the order the model wrote
/// each part in.
public final class MappingViews {

    private MappingViews() {
    }

    /// @param mapping      The mapping, as [MappingReader] read it.
    /// @param json         The mapping as the model wrote it, as [EmbeddedMapping#json] reads it from the
    ///                     stylesheet; laid out a part a line where it was written on one ([MappingJsonLines]).
    /// @param editedByHand Whether the stylesheet has been changed since it was compiled, as
    ///                     [EmbeddedMapping#editedByHand] says.
    /// @return The view of the mapping.
    public static MappingView of(final Mapping mapping, final String json, final boolean editedByHand) {
        Objects.requireNonNull(mapping);
        final MappingJsonLines lines = MappingJsonLines.of(json, mapping);
        return new MappingView(
                inputKind(mapping.input().kind()),
                mapping.input().namespace(),
                mapping.record(),
                mapping.values().entrySet().stream()
                        .map(value -> new MappingValueView(value.getKey(), value.getValue()))
                        .toList(),
                mapping.tables().entrySet().stream()
                        .map(table -> table(table.getKey(), table.getValue()))
                        .toList(),
                mapping.time() == null
                        ? null
                        : new MappingTimeView(mapping.time().from(), mapping.time().pattern()),
                slots(mapping.event()),
                mapping.kinds().stream()
                        .map(MappingViews::kind)
                        .toList(),
                lines.text(),
                editedByHand,
                lines.keys());
    }

    /// Reads the mapping a stylesheet holds, for the review screen.
    ///
    /// @param stylesheet A stylesheet, as a draft or the serving translation holds it.
    /// @return The view of its mapping; null where it holds none (it was learned as XSLT), or where what it
    ///         holds can't be read as a mapping.
    public static MappingView of(final String stylesheet) {
        return EmbeddedMapping.json(stylesheet)
                .map(json -> {
                    final MappingReader.Read read = MappingReader.read(json);
                    return read.isMapping()
                            ? of(read.mapping(), json, EmbeddedMapping.editedByHand(stylesheet))
                            : null;
                })
                .orElse(null);
    }

    private static MappingView.InputKind inputKind(final Mapping.InputKind kind) {
        return switch (kind) {
            case RECORDS -> MappingView.InputKind.RECORDS;
            case JSON -> MappingView.InputKind.JSON;
            case XML -> MappingView.InputKind.XML;
        };
    }

    private static MappingTableView table(final String name, final Table table) {
        return new MappingTableView(
                name,
                table.from(),
                match(table.match()),
                table.rows().entrySet().stream()
                        .map(row -> new MappingRowView(row.getKey(), row.getValue()))
                        .toList());
    }

    private static MappingTableView.Match match(final Mapping.Match match) {
        return switch (match) {
            case EQUALS -> MappingTableView.Match.EQUALS;
            case CONTAINS -> MappingTableView.Match.CONTAINS;
        };
    }

    private static MappingKindView kind(final Kind kind) {
        return new MappingKindView(kind.name(), kind.when(), kind.skip(), slots(kind.event()));
    }

    private static List<MappingSlotView> slots(final Map<String, Slot> slots) {
        return slots.entrySet().stream()
                .map(slot -> slot.getValue().isRemaining()
                        ? MappingSlotView.remaining(slot.getKey(), slot.getValue().remaining())
                        : MappingSlotView.of(slot.getKey(), slot.getValue().expression()))
                .toList();
    }
}
