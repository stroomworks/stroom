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
import stroom.learningflow.mapping.MappingExpressions.Use;
import stroom.learningflow.scoring.MarkerScorer;
import stroom.learningflow.shared.MappingEdge;
import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.transformation.AiXsltAllowList;

import net.sf.saxon.s9api.XdmItem;
import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmValue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Works out what reads what in a mapping, for the review screen: which fields of the records each value,
/// table, kind and slot reads, and which values and tables each part refers to. Clicking a part on the
/// screen follows these links forward to the event and back to the record.
///
/// Most links are read from the text. A `$name` in an expression, or `{$name}` in a slot's path, is a
/// reference to a value or table, found by walking Saxon's expression tree ([MappingExpressions]); a table
/// holds its rows, and a part that refers to a table reads it through its rows; a kind holds its own slots.
///
/// Which field an expression reads can't be told reliably from its text (predicates, `(a, b)[1]`,
/// `normalize-space`), so it is found by experiment, as [HiddenDecisions] finds a hidden decision. Each
/// field of a record is changed to a marker, and every expression read again with the values and tables
/// held as they were: an expression whose result changes reads the field itself. It is done twice, once on
/// the record as it is and once with every other field emptied, so that a field read only where another is
/// empty, as in `(a, b)[normalize-space()][1]`, is found too.
///
/// A slot that holds the remaining fields reads every field that no expression names.
public final class MappingLineage {

    /// The most records experimented on, so that the cost is bounded whatever the sample's size.
    static final int MOST_RECORDS = 30;
    /// The most times one field is changed in records of one kind.
    static final int MOST_TRIES = 2;
    private static final Pattern PATH_REFERENCE = Pattern.compile("\\{\\$([A-Za-z_][A-Za-z0-9_.-]*)}");

    private final List<String> fields;
    private final List<MappingEdge> edges;

    private MappingLineage(final List<String> fields, final List<MappingEdge> edges) {
        this.fields = List.copyOf(fields);
        this.edges = List.copyOf(edges);
    }

    /// Works out a mapping's lineage over some of its records.
    ///
    /// @param mapping The mapping, read without problems.
    /// @param probe   A probe made for the mapping.
    /// @param records Records of the sample, as [MappingProbe#records] found them; only the first
    ///                [#MOST_RECORDS] are experimented on.
    /// @return The links between the mapping's parts and the records' fields.
    public static MappingLineage of(final Mapping mapping, final MappingProbe probe, final List<XdmNode> records) {
        Objects.requireNonNull(mapping);
        Objects.requireNonNull(probe);
        final Set<MappingEdge> edges = new LinkedHashSet<>();
        final Set<String> fields = new LinkedHashSet<>();
        references(mapping, edges);
        final List<Item> items = items(mapping);
        final Map<String, Integer> tries = new HashMap<>();
        for (final XdmNode record : records.subList(0, Math.min(MOST_RECORDS, records.size()))) {
            experiment(mapping, probe, items, record, tries, fields, edges);
        }
        return new MappingLineage(new ArrayList<>(fields), new ArrayList<>(edges));
    }

    /// @return The names of the fields the records examined hold, as [FieldPaths] names them, in the order
    ///         they were first seen. A field with no link from it is read by nothing.
    public List<String> fields() {
        return fields;
    }

    /// @return Every link, each once: the part `to` reads, or holds, the part `from`.
    public List<MappingEdge> edges() {
        return edges;
    }

    /// @param key A key, as [MappingKeys] makes it.
    /// @return The keys of the parts that read or hold it, in order.
    public List<String> readers(final String key) {
        return edges.stream()
                .filter(edge -> edge.getFrom().equals(key))
                .map(MappingEdge::getTo)
                .toList();
    }

    /// @param key A key, as [MappingKeys] makes it.
    /// @return The keys of the parts it reads or is held by, in order.
    public List<String> sources(final String key) {
        return edges.stream()
                .filter(edge -> edge.getTo().equals(key))
                .map(MappingEdge::getFrom)
                .toList();
    }

    // The links that can be read from the text: references, rows, and kinds' slots
    private static void references(final Mapping mapping, final Set<MappingEdge> edges) {
        for (final Item item : items(mapping)) {
            final Set<String> names = new LinkedHashSet<>(MappingExpressions.read(item.expression(),
                    mapping.input().namespace(), item.use(), AiXsltAllowList.hardCoded()).variables());
            if (item.path() != null) {
                final Matcher matcher = PATH_REFERENCE.matcher(item.path());
                while (matcher.find()) {
                    names.add(matcher.group(1));
                }
            }
            for (final String name : names) {
                if (mapping.values().containsKey(name)) {
                    edges.add(new MappingEdge(MappingKeys.value(name), item.key()));
                } else if (mapping.tables().containsKey(name)) {
                    readsTable(mapping, name, item.key(), edges);
                }
            }
        }
        for (final Kind kind : mapping.kinds()) {
            kind.event().keySet().forEach(path ->
                    edges.add(new MappingEdge(MappingKeys.kind(kind.name()), MappingKeys.slot(kind.name(), path))));
        }
    }

    // A part that refers to a table reads it through whichever row matches, so each row links to it
    private static void readsTable(final Mapping mapping,
                                   final String table,
                                   final String reader,
                                   final Set<MappingEdge> edges) {
        final String tableKey = MappingKeys.table(table);
        final Set<String> rows = mapping.tables().get(table).rows().keySet();
        if (rows.isEmpty()) {
            edges.add(new MappingEdge(tableKey, reader));
            return;
        }
        for (final String code : rows) {
            final String rowKey = MappingKeys.row(table, code);
            edges.add(new MappingEdge(tableKey, rowKey));
            edges.add(new MappingEdge(rowKey, reader));
        }
    }

    // Changes each field of one record in turn, and links it to every expression whose result changes
    private static void experiment(final Mapping mapping,
                                   final MappingProbe probe,
                                   final List<Item> items,
                                   final XdmNode record,
                                   final Map<String, Integer> tries,
                                   final Set<String> fieldsSeen,
                                   final Set<MappingEdge> edges) {
        final RecordCopy copy = RecordCopy.of(record);
        final List<FieldPaths.Field> fields = FieldPaths.of(copy.record(), mapping.input().kind());
        fields.forEach(field -> fieldsSeen.add(field.name()));
        final MappingProbe.Read read = probe.read(record);
        remaining(mapping, probe, read, fields, edges);
        final List<FieldPaths.Field> tried = fields.stream()
                .filter(field -> tries.merge(field.name() + "\u0000" + read.kind(), 1, Integer::sum) <= MOST_TRIES)
                .toList();
        if (tried.isEmpty()) {
            return;
        }
        // Once as the record is, then with every field empty, so that a field read only where another is
        // empty is found. The copy is thrown away afterwards, so its fields are not put back
        for (final boolean emptied : new boolean[]{false, true}) {
            if (emptied) {
                fields.forEach(field -> field.set(""));
            }
            final Map<String, Optional<String>> before = results(probe, items, copy.read(probe), read.bound());
            for (final FieldPaths.Field field : tried) {
                final String was = field.value();
                field.set(MarkerScorer.MARKER);
                final Map<String, Optional<String>> after = results(probe, items, copy.read(probe), read.bound());
                field.set(was);
                before.forEach((key, result) -> {
                    if (!result.equals(after.get(key))) {
                        edges.add(new MappingEdge(MappingKeys.field(field.name()), key));
                    }
                });
            }
        }
    }

    // What each expression gives on a record, with the values and tables bound as they were on the record
    // before it was changed, so that only what reads the changed field itself changes
    private static Map<String, Optional<String>> results(final MappingProbe probe,
                                                         final List<Item> items,
                                                         final XdmNode record,
                                                         final Map<String, XdmValue> bound) {
        final Map<String, Optional<String>> results = new LinkedHashMap<>();
        for (final Item item : items) {
            results.put(item.key(), probe.evaluate(item.expression(), record, bound).map(MappingProbe::string));
        }
        return results;
    }

    // Links each field a slot holding the remaining fields lists to that slot
    private static void remaining(final Mapping mapping,
                                  final MappingProbe probe,
                                  final MappingProbe.Read read,
                                  final List<FieldPaths.Field> fields,
                                  final Set<MappingEdge> edges) {
        remainingSlots(mapping).forEach((key, slot) -> {
            final String names = "for $field in " + MappingCompiler.unread(slot.remaining(), mapping)
                                 + " return string(($field/@name, $field/@key)[1])";
            probe.evaluate(names, read.record(), read.bound()).ifPresent(listed -> {
                for (final XdmItem name : listed) {
                    final String listedName = name.getStringValue();
                    fields.stream()
                            .filter(field -> field.name().equals(listedName)
                                             || field.name().startsWith(listedName + "/")
                                             || field.name().startsWith(listedName + "["))
                            .forEach(field -> edges.add(new MappingEdge(MappingKeys.field(field.name()), key)));
                }
            });
        });
    }

    private static Map<String, Slot> remainingSlots(final Mapping mapping) {
        final Map<String, Slot> slots = new LinkedHashMap<>();
        mapping.event().forEach((path, slot) -> {
            if (slot.isRemaining()) {
                slots.put(MappingKeys.slot(null, path), slot);
            }
        });
        for (final Kind kind : mapping.kinds()) {
            kind.event().forEach((path, slot) -> {
                if (slot.isRemaining()) {
                    slots.put(MappingKeys.slot(kind.name(), path), slot);
                }
            });
        }
        return slots;
    }

    // Every expression of the mapping, with the key of the part that holds it
    private static List<Item> items(final Mapping mapping) {
        final List<Item> items = new ArrayList<>();
        mapping.values().forEach((name, expression) ->
                items.add(new Item(MappingKeys.value(name), expression, Use.VALUE, null)));
        mapping.tables().forEach((name, table) ->
                items.add(new Item(MappingKeys.table(name), table.from(), Use.VALUE, null)));
        if (mapping.time() != null) {
            items.add(new Item(MappingKeys.TIME, mapping.time().from(), Use.TIME, null));
        }
        for (final Kind kind : mapping.kinds()) {
            items.add(new Item(MappingKeys.kind(kind.name()), kind.when(), Use.TEST, null));
        }
        slotItems(null, mapping.event(), items);
        for (final Kind kind : mapping.kinds()) {
            slotItems(kind.name(), kind.event(), items);
        }
        return items;
    }

    private static void slotItems(final String kind, final Map<String, Slot> slots, final List<Item> items) {
        slots.forEach((path, slot) -> {
            if (!slot.isRemaining()) {
                items.add(new Item(MappingKeys.slot(kind, path), slot.expression(), Use.VALUE, path));
            }
        });
    }

    @Override
    public String toString() {
        return "MappingLineage{" + fields.size() + " fields, " + edges.size() + " edges}";
    }


    // --------------------------------------------------------------------------------


    // One expression of a mapping: the key of the part that holds it, and, for a slot, its path, which may
    // refer to a table too
    private record Item(String key, String expression, Use use, String path) {

    }
}
