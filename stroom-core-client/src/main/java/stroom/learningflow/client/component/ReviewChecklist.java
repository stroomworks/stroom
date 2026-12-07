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
import stroom.learningflow.shared.MappingKindView;
import stroom.learningflow.shared.MappingPreview;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingRowView;
import stroom.learningflow.shared.MappingSlotView;
import stroom.learningflow.shared.MappingTableView;
import stroom.learningflow.shared.MappingView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/// The review checklist of the Mapping tab ([MappingTab]): the judgements a person makes before approving a
/// translation learned as a mapping, built from the mapping and its preview, each linked to the part of the
/// mapping it is about. Kept apart from the tab so that it can be tested without a browser.
///
/// In order:
///
/// - each table: its rows, and that any other code holds the stream;
/// - each kind: its test, and what it writes or why its records are skipped, with how many records are of it;
/// - who did it: every slot that writes `EventSource/User/Id`, the judgement most often wrong;
/// - each fixed text the event always holds;
/// - the time, and how it is read;
/// - the fields nothing reads, which may be detail lost, as one item listing each.
final class ReviewChecklist {

    static final String TABLES = "Tables";
    static final String KINDS = "Kinds";
    static final String WHO = "Who did it";
    static final String FIXED = "Fixed text";
    static final String TIME = "Time";
    static final String UNREAD = "Fields never read";
    /// The path of the slot that says who did it.
    static final String USER_PATH = "EventSource/User/Id";

    private ReviewChecklist() {
    }

    /// The checklist for a translation's preview.
    ///
    /// @param preview The preview; one refused, or null, has none.
    /// @return The items, in the order given above.
    static List<Item> of(final MappingPreview preview) {
        final List<Item> items = new ArrayList<>();
        if (preview == null || preview.getView() == null) {
            return items;
        }
        final MappingView view = preview.getView();
        for (final MappingTableView table : view.getTables()) {
            items.add(table(table));
        }
        for (final MappingKindView kind : view.getKinds()) {
            items.add(kind(kind, preview));
        }
        items.addAll(who(view));
        items.addAll(fixed(view));
        items.add(time(view));
        items.addAll(unread(preview));
        return items;
    }

    /// Says which items of the checklist aren't ticked, for the question asked before approving.
    ///
    /// @param unticked The items not ticked.
    /// @param total    How many items the checklist has.
    /// @return E.g. ` 2 of 9 items of the review checklist aren't ticked: Table granted, Kind session.`, with a
    ///         space before it; empty where every item is ticked.
    static String unticked(final List<Item> unticked, final int total) {
        if (unticked.isEmpty()) {
            return "";
        }
        final List<String> titles = new ArrayList<>();
        unticked.forEach(item -> titles.add(item.title()));
        return " " + unticked.size() + " of " + total + " items of the review checklist " + (unticked.size() == 1
                ? "isn't"
                : "aren't") + " ticked: " + String.join(", ", titles) + ".";
    }

    /// How many items are ticked.
    ///
    /// @param ticked How many are ticked.
    /// @param total  How many there are.
    /// @return E.g. `3 of 9 ticked. Tick each you agree with.`, or `All 9 ticked.`.
    static String ticked(final int ticked, final int total) {
        if (total == 0) {
            return "Nothing to check.";
        }
        return ticked == total
                ? "All " + total + " ticked."
                : ticked + " of " + total + " ticked. Tick each you agree with.";
    }

    /// What the link that lists an item's parts says.
    ///
    /// @param item The item.
    /// @return E.g. `The 20 fields`, or `The field` for one.
    static String partsText(final Item item) {
        return item.parts().size() == 1
                ? "The field"
                : "The " + item.parts().size() + " fields";
    }

    private static Item table(final MappingTableView table) {
        final List<String> rows = new ArrayList<>();
        for (final MappingRowView row : table.getRows()) {
            rows.add(MappingWords.quoted(row.getCode()) + " → " + row.getMeaning());
        }
        final String matching = table.getMatch() == MappingTableView.Match.CONTAINS
                ? ", matching codes it contains"
                : "";
        return new Item(TABLES, "Table " + table.getName(),
                "Reads " + table.getFrom() + matching + ": " + String.join(", ", rows)
                + ". Any other code holds the stream for relearning.",
                MappingKeys.table(table.getName()));
    }

    private static Item kind(final MappingKindView kind, final MappingPreview preview) {
        final String key = MappingKeys.kind(kind.getName());
        final int records = preview.getUses().getOrDefault(key, 0);
        final String count = records + " of the stream's " + preview.getTotal() + " records "
                             + (records == 1
                ? "is"
                : "are") + " of this kind.";
        final String does;
        if (kind.skips()) {
            does = "its records are skipped: " + kind.getSkip() + ".";
        } else if (kind.getEvent().isEmpty()) {
            does = "it writes nothing beyond every kind's event.";
        } else {
            final List<String> slots = new ArrayList<>();
            kind.getEvent().forEach(slot -> slots.add(MappingWords.slot(slot)));
            does = "it writes " + String.join("; ", slots) + ".";
        }
        return new Item(KINDS, "Kind " + kind.getName(), "When " + kind.getWhen() + ", " + does + " " + count, key);
    }

    // Every slot that says who did it, or that none does
    private static List<Item> who(final MappingView view) {
        final List<Item> items = new ArrayList<>();
        for (final Owned owned : slots(view)) {
            if (USER_PATH.equals(owned.slot().getPath())) {
                items.add(new Item(WHO, "Who did it" + of(owned.kind()), MappingWords.slot(owned.slot())
                        + ". Check it names the person who acted, not the one acted on.",
                        MappingKeys.slot(owned.kind(), owned.slot().getPath())));
            }
        }
        if (items.isEmpty()) {
            items.add(new Item(WHO, "Who did it", "Nothing writes " + USER_PATH + ", so no event names who did "
                                                  + "it. Check that the records really don't say.", null));
        }
        return items;
    }

    // Every slot that always writes the same text
    private static List<Item> fixed(final MappingView view) {
        final List<Item> items = new ArrayList<>();
        for (final Owned owned : slots(view)) {
            final String text = literal(owned.slot().getExpression());
            if (text != null) {
                items.add(new Item(FIXED, owned.slot().getPath() + of(owned.kind()),
                        "Always " + MappingWords.quoted(text) + ".",
                        MappingKeys.slot(owned.kind(), owned.slot().getPath())));
            }
        }
        return items;
    }

    private static Item time(final MappingView view) {
        if (view.getTime() == null) {
            return new Item(TIME, "Time", "The mapping reads no time from the record, so every event has the time "
                                          + "it was processed.", null);
        }
        final String pattern = view.getTime().getPattern() == null
                ? ""
                : ", written as " + view.getTime().getPattern();
        return new Item(TIME, "Time", "Read from " + view.getTime().getFrom() + pattern
                                      + ". A time that can't be read holds the record for relearning.",
                MappingKeys.TIME);
    }

    // The fields of the stream's records shown that nothing in the mapping reads, as one item: whether losing them
    // is right is one judgement, and a feed such as Windows Security has many
    private static List<Item> unread(final MappingPreview preview) {
        final MappingTrace trace = new MappingTrace(preview.getEdges());
        final Set<String> names = new LinkedHashSet<>();
        for (final MappingPreviewRecord record : preview.getRecords()) {
            if (record.getSuggestion() == null) {
                record.getFields().forEach(field -> names.add(field.getName()));
            }
        }
        final List<Part> parts = new ArrayList<>();
        for (final String name : names) {
            final String key = MappingKeys.field(name);
            if (trace.readers(key).isEmpty()) {
                parts.add(new Part(name, key));
            }
        }
        if (parts.isEmpty()) {
            return List.of();
        }
        final String words = parts.size() == 1
                ? "Nothing reads the field " + parts.get(0).name() + ", so it isn't in the event. Worth a look: it may "
                  + "be detail lost."
                : "Nothing reads these " + parts.size() + " fields, so they aren't in the event. Worth a look: each "
                  + "may be detail lost.";
        return List.of(new Item(UNREAD, UNREAD, words, null, parts));
    }

    // The event's slots, then each kind's, each with the kind it belongs to
    private static List<Owned> slots(final MappingView view) {
        final List<Owned> slots = new ArrayList<>();
        view.getEvent().forEach(slot -> slots.add(new Owned(null, slot)));
        for (final MappingKindView kind : view.getKinds()) {
            kind.getEvent().forEach(slot -> slots.add(new Owned(kind.getName(), slot)));
        }
        return slots;
    }

    // The text of an expression that is only a quoted string, e.g. 'Production'; null for any other
    private static String literal(final String expression) {
        if (expression == null) {
            return null;
        }
        final String trimmed = expression.trim();
        if (trimmed.length() < 2) {
            return null;
        }
        final char quote = trimmed.charAt(0);
        if ((quote != '\'' && quote != '"') || trimmed.charAt(trimmed.length() - 1) != quote
            || trimmed.substring(1, trimmed.length() - 1).indexOf(quote) >= 0) {
            return null;
        }
        return trimmed.substring(1, trimmed.length() - 1);
    }

    private static String of(final String kind) {
        return kind == null
                ? ""
                : " (kind " + kind + ")";
    }


    // --------------------------------------------------------------------------------


    /// One judgement to make.
    ///
    /// @param section The part of the checklist it is in, e.g. [#TABLES].
    /// @param title   What it is about, e.g. `Table granted`, short enough to name in the question asked before
    ///                approving.
    /// @param words   What to judge.
    /// @param key     The key of the part of the mapping it is about, to show it; null where there is none.
    /// @param parts   The parts it is about, where it is about many, each to be shown on its own; empty for none.
    record Item(String section, String title, String words, String key, List<Part> parts) {

        Item {
            Objects.requireNonNull(section);
            Objects.requireNonNull(title);
            Objects.requireNonNull(words);
            parts = parts == null
                    ? List.of()
                    : List.copyOf(parts);
        }

        /// An item about one part, or none.
        ///
        /// @param section The part of the checklist it is in.
        /// @param title   What it is about.
        /// @param words   What to judge.
        /// @param key     The key of the part it is about; null where there is none.
        Item(final String section, final String title, final String words, final String key) {
            this(section, title, words, key, List.of());
        }
    }

    /// One of the parts an item is about.
    ///
    /// @param name What it is called, e.g. a field's name.
    /// @param key  Its key, to show it.
    record Part(String name, String key) {

    }

    // A slot and the kind it belongs to; null for every kind's event
    private record Owned(String kind, MappingSlotView slot) {

    }
}
