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
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.widget.component.client.AriaPanel;
import stroom.widget.component.client.Component;
import stroom.widget.form.client.TextBox;
import stroom.widget.text.client.Label;

import com.google.gwt.core.client.GWT;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.client.ui.FlowPanel;
import com.google.gwt.user.client.ui.Widget;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/// The **Source** pane of the Mapping tab ([MappingTab]): one record of the sample as received, where the stream
/// was parsed from text, and as parsed, a field a line with each field's name beside its value. Each field, and
/// where it was found in the record as received, can be selected.
///
/// While a person changes the record's values to try them, each field is a text box instead. A record that is a
/// copy of one of the stream's with values changed says so.
public class SourcePane extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);

    @UiField
    FlowPanel received;
    @UiField
    CodeLines raw;
    @UiField
    CodeLines fields;
    @UiField
    Label note;
    @UiField
    AriaPanel editors;

    private Consumer<List<MappingPreviewField>> onEdit = values -> {
    };
    /// Each field's name and text box, while values are changed.
    private final List<String> editedNames = new ArrayList<>();
    private final List<TextBox> editedValues = new ArrayList<>();

    /// Makes the pane, empty.
    public SourcePane() {
        initWidget(BINDER.createAndBindUi(this));
    }

    /// @param onSelect Called with the key of the field chosen.
    public void setOnSelect(final Consumer<String> onSelect) {
        raw.setOnSelect(onSelect);
        fields.setOnSelect(onSelect);
    }

    /// @param onHover Called with the key of the field the pointer is over, and with null when it leaves.
    public void setOnHover(final Consumer<String> onHover) {
        raw.setOnHover(onHover);
        fields.setOnHover(onHover);
    }

    /// @param onEdit Called with every field's value as it stands, in the record's order, each time one is
    ///               changed.
    public void setOnEdit(final Consumer<List<MappingPreviewField>> onEdit) {
        this.onEdit = onEdit;
    }

    /// Shows a text box for each field, to change the record's values; or puts the fields back as lines.
    ///
    /// @param values The fields, with their values to start from; null shows the fields as lines again.
    public void edit(final List<MappingPreviewField> values) {
        editors.clear();
        editedNames.clear();
        editedValues.clear();
        editors.setVisible(values != null);
        fields.setVisible(values == null);
        if (values == null) {
            return;
        }
        for (final MappingPreviewField value : values) {
            final FlowPanel row = new FlowPanel();
            row.setStyleName("source-pane__editor");
            final Label name = new Label(value.getName());
            name.setStyleName("source-pane__editor-name");
            final TextBox box = new TextBox();
            box.addStyleName("source-pane__editor-value");
            box.setAriaLabel(value.getName());
            box.setText(value.getValue() == null
                    ? ""
                    : value.getValue());
            box.addValueChangeHandler(change -> onEdit.accept(edited()));
            row.add(name);
            row.add(box);
            editors.add(row);
            editedNames.add(value.getName());
            editedValues.add(box);
        }
        if (!editedValues.isEmpty()) {
            editedValues.get(0).setFocus(true);
        }
    }

    private List<MappingPreviewField> edited() {
        final List<MappingPreviewField> values = new ArrayList<>();
        for (int i = 0; i < editedNames.size(); i++) {
            values.add(new MappingPreviewField(editedNames.get(i), editedValues.get(i).getText(), null, null));
        }
        return values;
    }

    /// Marks the fields linked to the part selected.
    ///
    /// @param selected The key selected, or null for none.
    /// @param linked   The keys linked to it, which include it.
    public void mark(final String selected, final Set<String> linked) {
        raw.mark(selected, linked);
        fields.mark(selected, linked);
    }

    /// Shows a record.
    ///
    /// @param record The record; null shows nothing.
    public void setRecord(final MappingPreviewRecord record) {
        final String text = record == null
                ? null
                : record.getRaw();
        received.setVisible(text != null);
        final String copied = MappingWords.copied(record);
        note.setVisible(copied != null);
        note.setText(copied == null
                ? ""
                : copied);
        final List<CodeLines.Span> spans = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
        if (record != null) {
            for (final MappingPreviewField field : record.getFields()) {
                final String key = MappingKeys.field(field.getName());
                keys.add(key);
                if (field.getStart() != null && field.getEnd() != null) {
                    spans.add(new CodeLines.Span(field.getStart(), field.getEnd(), key));
                }
            }
        }
        raw.setText(text, spans);
        fields.setLines(record == null
                ? List.of()
                : MappingWords.fieldLines(record.getFields()), keys);
    }

    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, SourcePane> {

    }
}
