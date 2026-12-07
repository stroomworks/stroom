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
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingRowView;
import stroom.learningflow.shared.MappingTableView;
import stroom.learningflow.shared.MappingValueView;
import stroom.learningflow.shared.MappingView;
import stroom.widget.component.client.AriaPanel;
import stroom.widget.component.client.Component;
import stroom.widget.form.client.RadioGroup;
import stroom.widget.text.client.Label;

import com.google.gwt.core.client.GWT;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.client.ui.FlowPanel;
import com.google.gwt.user.client.ui.Widget;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/// The **Mapping** pane of the Mapping tab ([MappingTab]): the mapping a translation was learned as, read the
/// way its parts are used. Its values, each with what it read from the record shown; its tables, each row a
/// code and what the event says for it, the row the record matched marked, or the code no row matched; where
/// the time is; its kinds, the one the record took marked, each with its own part of the event or why its
/// records are skipped; and the event every kind shares. Each part can be selected.
///
/// It can show the mapping as the JSON the model wrote instead, each line selectable as the part it belongs to.
/// Where the translation's stylesheet has been changed by hand since it was compiled, the mapping no longer
/// describes what runs: it is shown greyed out, with nothing selectable, and says so.
public class MappingPane extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);

    @UiField
    AriaPanel pane;
    @UiField
    RadioGroup<Layout> layout;
    @UiField
    Label stale;
    @UiField
    FlowPanel content;
    @UiField
    CodeLines json;

    private final TraceMarks marks = new TraceMarks();
    private MappingView mapping;
    private MappingPreviewRecord record;

    /// Makes the pane, empty.
    public MappingPane() {
        initWidget(BINDER.createAndBindUi(this));
        layout.setAccessibleName("Show the mapping");
        layout.addItem(Layout.READABLE, "Readable");
        layout.addItem(Layout.JSON, "JSON");
        layout.setValue(Layout.READABLE);
        layout.setOnChange(chosen -> showLayout());
        showLayout();
    }

    /// @param onSelect Called with the key of the part chosen.
    public void setOnSelect(final Consumer<String> onSelect) {
        marks.setOnSelect(onSelect);
        json.setOnSelect(onSelect);
    }

    /// @param onHover Called with the key of the part the pointer is over, and with null when it leaves.
    public void setOnHover(final Consumer<String> onHover) {
        marks.setOnHover(onHover);
        json.setOnHover(onHover);
    }

    /// Marks the part selected and those linked to it.
    ///
    /// @param selected The key selected, or null for none.
    /// @param linked   The keys linked to it, which include it.
    public void mark(final String selected, final Set<String> linked) {
        marks.mark(selected, linked);
        json.mark(selected, linked);
    }

    /// Shows a mapping, with no record read yet.
    ///
    /// @param mapping The mapping; null shows nothing.
    public void setMapping(final MappingView mapping) {
        this.mapping = mapping;
        this.record = null;
        final boolean edited = mapping != null && mapping.isEditedByHand();
        stale.setVisible(edited);
        pane.setStyleName("mapping-pane--stale", edited);
        final List<String> lines = mapping == null || mapping.getJson() == null
                ? List.of()
                : List.of(mapping.getJson().split("\n", -1));
        final List<String> keys = new ArrayList<>();
        if (!edited && mapping != null) {
            mapping.getJsonKeys().forEach(key -> keys.add(key == null || key.isEmpty()
                    ? null
                    : key));
        }
        json.setLines(lines, keys);
        render();
    }

    /// @return Whether the mapping is shown as the JSON the model wrote, rather than readable.
    public boolean isShowingJson() {
        return layout.getValue() == Layout.JSON;
    }

    private void showLayout() {
        content.setVisible(!isShowingJson());
        json.setVisible(isShowingJson());
    }

    /// Marks what a record read from the mapping shown.
    ///
    /// @param record The record; null marks nothing.
    public void setRecord(final MappingPreviewRecord record) {
        this.record = record;
        render();
    }

    private void render() {
        content.clear();
        marks.clear();
        if (mapping == null) {
            return;
        }
        final Map<String, MappingPreviewReading> readings = new HashMap<>();
        if (record != null) {
            record.getReadings().forEach(reading -> readings.put(reading.getKey(), reading));
        }
        if (!mapping.getValues().isEmpty()) {
            final FlowPanel values = section("Values");
            for (final MappingValueView value : mapping.getValues()) {
                final String key = MappingKeys.value(value.getName());
                values.add(item(key, true, "$" + value.getName() + " = " + value.getExpression(),
                        MappingWords.reading(readings.get(key)), null));
            }
        }
        if (!mapping.getTables().isEmpty()) {
            final FlowPanel tables = section("Tables");
            for (final MappingTableView table : mapping.getTables()) {
                tables(tables, table, readings.get(MappingKeys.table(table.getName())));
            }
        }
        if (mapping.getTime() != null) {
            final FlowPanel time = section("Time");
            final String pattern = mapping.getTime().getPattern() == null
                    ? ""
                    : ", written as " + mapping.getTime().getPattern();
            time.add(item(MappingKeys.TIME, true, "from " + mapping.getTime().getFrom() + pattern,
                    MappingWords.reading(readings.get(MappingKeys.TIME)), null));
        }
        if (!mapping.getKinds().isEmpty()) {
            final FlowPanel kinds = section("Kinds, tried in order");
            for (final MappingKindView kind : mapping.getKinds()) {
                final boolean taken = record != null && kind.getName().equals(record.getKind());
                final String key = MappingKeys.kind(kind.getName());
                kinds.add(item(key, true, "kind " + kind.getName() + " when " + kind.getWhen(),
                        taken
                                ? "this record's kind"
                                : null,
                        taken
                                ? "mapping-pane__item--taken"
                                : null));
                if (kind.skips()) {
                    kinds.add(item(key, false, "skipped: " + kind.getSkip(), null, "mapping-pane__item--nested"));
                } else {
                    kind.getEvent().forEach(slot -> kinds.add(item(MappingKeys.slot(kind.getName(), slot.getPath()),
                            true, MappingWords.slot(slot), null, "mapping-pane__item--nested")));
                }
            }
        }
        final FlowPanel event = section(mapping.getKinds().isEmpty()
                ? "Event"
                : "Every kind's event");
        mapping.getEvent().forEach(slot -> event.add(item(MappingKeys.slot(null, slot.getPath()), true,
                MappingWords.slot(slot), null, null)));
    }

    // A table: what it reads, then its rows, the row the record matched marked, or the code no row matched
    private void tables(final FlowPanel section, final MappingTableView table, final MappingPreviewReading read) {
        final String key = MappingKeys.table(table.getName());
        section.add(item(key, true, "$" + table.getName() + " from " + table.getFrom()
                         + (table.getMatch() == MappingTableView.Match.CONTAINS
                ? ", matching codes it contains"
                : ""), null, null));
        for (final MappingRowView row : table.getRows()) {
            final String rowKey = MappingKeys.row(table.getName(), row.getCode());
            final boolean hit = read != null && rowKey.equals(read.getRow());
            section.add(item(rowKey, true, MappingWords.quoted(row.getCode()) + " → " + row.getMeaning(),
                    hit
                            ? "this record's row"
                            : null,
                    hit
                            ? "mapping-pane__item--nested mapping-pane__item--hit"
                            : "mapping-pane__item--nested"));
        }
        if (read != null && read.getInput() != null && read.getRow() == null) {
            section.add(item(key, false, MappingWords.quoted(read.getInput()) + " → no row",
                    "the record is held for relearning",
                    "mapping-pane__item--nested mapping-pane__item--missing"));
        }
    }

    private FlowPanel section(final String title) {
        final FlowPanel section = new FlowPanel();
        section.setStyleName("mapping-pane__section");
        final Label heading = new Label(title);
        heading.setStyleName("mapping-pane__section-title");
        section.add(heading);
        content.add(section);
        return section;
    }

    // One part of the mapping as a line of code, with what the record read beside it, selectable by its key
    private FlowPanel item(final String key,
                           final boolean focusable,
                           final String code,
                           final String reading,
                           final String modifiers) {
        final FlowPanel item = new FlowPanel();
        item.setStyleName("mapping-pane__item");
        if (modifiers != null) {
            for (final String modifier : modifiers.split(" ")) {
                item.addStyleName(modifier);
            }
        }
        final Label text = new Label(code);
        text.setStyleName("mapping-pane__code");
        item.add(text);
        if (reading != null) {
            final Label read = new Label(reading);
            read.setStyleName("mapping-pane__reading");
            item.add(read);
        }
        // A mapping that no longer describes what runs is linked to nothing
        if (mapping == null || !mapping.isEditedByHand()) {
            marks.add(item, key, "mapping-pane__item", focusable);
        }
        return item;
    }

    // --------------------------------------------------------------------------------


    /// How the mapping is shown.
    enum Layout {
        /// In sections, a part a line.
        READABLE,
        /// As the JSON the model wrote.
        JSON
    }


    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, MappingPane> {

    }
}
