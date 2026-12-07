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

import stroom.learningflow.shared.MappingEdge;
import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.shared.MappingKeys.Part;
import stroom.learningflow.shared.MappingPreviewLeaf;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/// What reads what in a learned mapping, as the Mapping tab ([MappingTab]) follows it when a person selects a
/// part: the links the server worked out ([MappingEdge]), as a graph of [MappingKeys].
///
/// A part's **lineage** is the part itself, everything it reads, directly or not (upstream), and everything
/// that reads it (downstream). Upstream and downstream are followed separately, so selecting a value does not
/// also light up the other values that fill the same slot. On a record, the lineage keeps to that record's path:
/// of a table's rows only the one the record matched, and of the kinds only the record's own and its slots.
public final class MappingTrace {

    private final Map<String, List<String>> readers = new LinkedHashMap<>();
    private final Map<String, List<String>> sources = new LinkedHashMap<>();

    /// @param edges The links between the mapping's parts and the records' fields.
    public MappingTrace(final List<MappingEdge> edges) {
        for (final MappingEdge edge : edges) {
            readers.computeIfAbsent(edge.getFrom(), key -> new ArrayList<>()).add(edge.getTo());
            sources.computeIfAbsent(edge.getTo(), key -> new ArrayList<>()).add(edge.getFrom());
        }
    }

    /// @param key A part's key.
    /// @return What reads or holds it directly, in the order the links were given.
    public List<String> readers(final String key) {
        return Collections.unmodifiableList(readers.getOrDefault(key, List.of()));
    }

    /// @param key A part's key.
    /// @return What it reads or is held by directly, in the order the links were given.
    public List<String> sources(final String key) {
        return Collections.unmodifiableList(sources.getOrDefault(key, List.of()));
    }

    /// A part's lineage over the whole mapping.
    ///
    /// @param key A part's key.
    /// @return The part, what it reads and what reads it.
    public Set<String> lineage(final String key) {
        return lineage(key, any -> true);
    }

    /// A part's lineage on one record.
    ///
    /// @param key    A part's key.
    /// @param record The record shown; null for the whole mapping.
    /// @return The part, what it reads and what reads it, keeping to the record's path.
    public Set<String> lineage(final String key, final MappingPreviewRecord record) {
        return lineage(key, onPath(record));
    }

    /// A part's lineage, passing only through the parts a test allows. The part itself is always included.
    ///
    /// @param key      A part's key.
    /// @param passable Whether the lineage may pass through a part.
    /// @return The part, what it reads and what reads it.
    public Set<String> lineage(final String key, final Predicate<String> passable) {
        final Set<String> found = new LinkedHashSet<>();
        found.add(key);
        follow(key, sources, passable, found);
        follow(key, readers, passable, found);
        return found;
    }

    /// Which parts are on a record's path: every part, less the rows it didn't match and the kinds (and kinds'
    /// slots) it didn't take.
    ///
    /// @param record The record; null allows every part.
    /// @return The test.
    public static Predicate<String> onPath(final MappingPreviewRecord record) {
        if (record == null) {
            return any -> true;
        }
        final Set<String> rows = new HashSet<>();
        for (final MappingPreviewReading reading : record.getReadings()) {
            if (reading.getRow() != null) {
                rows.add(reading.getRow());
            }
        }
        final String kind = record.getKind();
        return key -> {
            final MappingKeys.Key parsed = MappingKeys.parse(key);
            return switch (parsed.getPart()) {
                case ROW -> rows.contains(key);
                case KIND -> parsed.getName().equals(kind);
                case SLOT -> parsed.getName() == null || parsed.getName().equals(kind);
                default -> true;
            };
        };
    }

    /// Whether a part is used by a record, so that the tab can step to the next record that uses it: a field the
    /// record holds, a row it matched, the kind it took, or a slot that wrote a value in its event. A value, a
    /// table or the time is read for every record, so it is used by every record.
    ///
    /// @param key    A part's key.
    /// @param record The record.
    /// @return Whether the record uses it.
    public static boolean usedBy(final String key, final MappingPreviewRecord record) {
        final MappingKeys.Key parsed = MappingKeys.parse(key);
        if (parsed.getPart() == Part.FIELD) {
            return record.getFields().stream().anyMatch(field -> field.getName().equals(parsed.getName()));
        }
        if (parsed.getPart() == Part.ROW) {
            return record.getReadings().stream().anyMatch(reading -> key.equals(reading.getRow()));
        }
        if (parsed.getPart() == Part.KIND) {
            return parsed.getName().equals(record.getKind());
        }
        if (parsed.getPart() == Part.SLOT) {
            for (final MappingPreviewLeaf leaf : record.getLeaves()) {
                if (key.equals(leaf.getSlot())) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    private static void follow(final String start,
                               final Map<String, List<String>> links,
                               final Predicate<String> passable,
                               final Set<String> found) {
        final Deque<String> waiting = new ArrayDeque<>();
        final Set<String> seen = new HashSet<>();
        waiting.add(start);
        seen.add(start);
        while (!waiting.isEmpty()) {
            final String at = waiting.poll();
            for (final String next : links.getOrDefault(at, List.of())) {
                if (seen.add(next) && passable.test(next)) {
                    found.add(next);
                    waiting.add(next);
                }
            }
        }
    }
}
