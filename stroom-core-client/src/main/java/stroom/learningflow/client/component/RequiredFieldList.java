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

import stroom.util.client.DataGridUtil;
import stroom.widget.button.client.ToolbarButton;
import stroom.widget.component.client.Component;
import stroom.widget.datagrid.client.DataGrid;
import stroom.widget.util.client.MultiSelectionModelImpl;

import com.google.gwt.core.client.GWT;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.client.ui.Widget;

import java.util.List;
import java.util.function.Function;

/// Lists the extraction quality check's required fields, one path a row, with Add, Change and Remove buttons.
/// Double-clicking a field changes it. When read-only, the buttons are disabled and a double click does
/// nothing. [RequiredFieldListController] does the work.
public class RequiredFieldList extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);
    private static final int FIELD_COL = 500;

    @UiField
    ToolbarButton addButton;
    @UiField
    ToolbarButton editButton;
    @UiField
    ToolbarButton removeButton;
    @UiField
    DataGrid<String> dataGrid;

    private final MultiSelectionModelImpl<String> selectionModel;
    private Runnable onAdd = () -> {
    };
    private Runnable onEdit = () -> {
    };
    private Runnable onRemove = () -> {
    };

    /// Makes an empty list.
    public RequiredFieldList() {
        initWidget(BINDER.createAndBindUi(this));
        selectionModel = dataGrid.addDefaultSelectionModel(false);
        dataGrid.setEmptyMessage("No required fields");
        dataGrid.addResizableColumn(
                DataGridUtil.textColumnBuilder(Function.<String>identity()).build(),
                DataGridUtil.headingBuilder("Field")
                        .withToolTip("Every record must have text here.")
                        .build(),
                FIELD_COL);

        addButton.setOnClick(() -> {
            if (!isReadOnly()) {
                onAdd.run();
            }
        });
        editButton.setOnClick(() -> {
            if (!isReadOnly() && getSelected() != null) {
                onEdit.run();
            }
        });
        removeButton.setOnClick(() -> {
            if (!isReadOnly() && getSelected() != null) {
                onRemove.run();
            }
        });
        selectionModel.addSelectionHandler(event -> {
            if (getSelected() != null && event.getSelectionType().isDoubleSelect() && !isReadOnly()) {
                onEdit.run();
            }
            enableButtons();
        });
        enableButtons();
    }

    /// @param fields The required fields' paths to show, in order.
    public void setData(final List<String> fields) {
        dataGrid.setRowData(0, fields);
        dataGrid.setRowCount(fields.size());
        enableButtons();
    }

    /// @return The selected field's path, or null if none is selected.
    public String getSelected() {
        return selectionModel.getSelected();
    }

    /// Selects a field, or clears the selection.
    ///
    /// @param field The field's path, or null for none.
    public void setSelected(final String field) {
        if (field == null) {
            selectionModel.clear();
        } else {
            selectionModel.setSelected(field);
        }
        enableButtons();
    }

    /// @param onAdd Run when Add is pressed (never when read-only).
    public void setOnAdd(final Runnable onAdd) {
        this.onAdd = onAdd;
    }

    /// @param onEdit Run when Change is pressed or a field is double-clicked (never when read-only).
    public void setOnEdit(final Runnable onEdit) {
        this.onEdit = onEdit;
    }

    /// @param onRemove Run when Remove is pressed (never when read-only).
    public void setOnRemove(final Runnable onRemove) {
        this.onRemove = onRemove;
    }

    @Override
    protected void onReadOnlyChange(final boolean readOnly) {
        enableButtons();
    }

    private void enableButtons() {
        final boolean editable = !isReadOnly();
        final boolean selected = getSelected() != null;
        addButton.setEnabled(editable);
        editButton.setEnabled(editable && selected);
        removeButton.setEnabled(editable && selected);
    }


    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, RequiredFieldList> {

    }
}
