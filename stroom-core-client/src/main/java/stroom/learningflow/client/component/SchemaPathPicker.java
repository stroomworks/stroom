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

import stroom.learningflow.shared.TargetSchemaNode;
import stroom.util.client.DataGridUtil;
import stroom.widget.button.client.LinkButton;
import stroom.widget.button.client.ToolbarButton;
import stroom.widget.component.client.AriaPanel;
import stroom.widget.component.client.Component;
import stroom.widget.datagrid.client.DataGrid;
import stroom.widget.form.client.TextBox;
import stroom.widget.quickfilter.client.QuickFilter;
import stroom.widget.text.client.InlineLabel;
import stroom.widget.util.client.MultiSelectionModelImpl;
import stroom.widget.util.client.SelectionType;

import com.google.gwt.core.client.GWT;
import com.google.gwt.safehtml.shared.SafeHtmlUtils;
import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.client.ui.Widget;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/// The content of the dialog that chooses a check's path from the Learning Flow's target schema, a step at a
/// time: a trail of the steps taken from the record, each before the last a link back to it; a quick filter;
/// a grid of what the schema allows at the step, saying what each holds and what the schema says about it;
/// and the path chosen, which may also be typed. Selecting a field that may end a path writes the path;
/// opening one (Open, a double click, or Enter) goes into it, or chooses it where nothing is inside.
/// [SchemaPathPickerController] does the work.
public class SchemaPathPicker extends Component {

    private static final Binder BINDER = GWT.create(Binder.class);
    private static final int NAME_COL = 200;
    private static final int HOLDS_COL = 180;
    private static final int ABOUT_COL = 400;
    private static final String FILTER_HELP = "Shows the fields whose name holds the text, whatever its case.";

    @UiField
    AriaPanel trail;
    @UiField
    QuickFilter filter;
    @UiField
    ToolbarButton openButton;
    @UiField
    DataGrid<TargetSchemaNode> grid;
    @UiField
    TextBox path;

    private final MultiSelectionModelImpl<TargetSchemaNode> selectionModel;
    private Consumer<TargetSchemaNode> onSelect = node -> {
    };
    private Consumer<TargetSchemaNode> onOpen = node -> {
    };
    private IntConsumer onStep = step -> {
    };

    /// Makes an empty picker.
    public SchemaPathPicker() {
        initWidget(BINDER.createAndBindUi(this));
        grid.setKeyProvider(TargetSchemaNode::step);
        selectionModel = grid.addDefaultSelectionModel(false);
        addColumns();
        filter.registerPopupTextProvider(() -> SafeHtmlUtils.fromString(FILTER_HELP));
        filter.addFilteredGrid(grid);
        selectionModel.addSelectionHandler(event -> {
            final TargetSchemaNode selected = getSelected();
            openButton.setEnabled(selected != null && selected.isHolds());
            if (selected != null) {
                onSelect.accept(selected);
                if (event.getSelectionType().isDoubleSelect()) {
                    onOpen.accept(selected);
                }
            }
        });
        openButton.setOnClick(() -> {
            final TargetSchemaNode selected = getSelected();
            if (selected != null && selected.isHolds()) {
                onOpen.accept(selected);
            }
        });
    }

    /// Shows the steps taken from the record, the record first. Every step but the last is a link back to it.
    ///
    /// @param steps The record's name, then each step taken.
    public void setTrail(final List<String> steps) {
        trail.clear();
        for (int i = 0; i < steps.size(); i++) {
            if (i > 0) {
                final InlineLabel separator = new InlineLabel("/");
                separator.addStyleName("schema-path-picker__separator");
                trail.add(separator);
            }
            if (i < steps.size() - 1) {
                final int step = i;
                final LinkButton back = new LinkButton(steps.get(i));
                back.setAriaLabel("Back to " + steps.get(i));
                back.setOnClick(() -> onStep.accept(step));
                trail.add(back);
            } else {
                final InlineLabel here = new InlineLabel(steps.get(i));
                here.addStyleName("schema-path-picker__here");
                trail.add(here);
            }
        }
    }

    /// Shows what may be chosen at the step, none selected.
    ///
    /// @param nodes What is offered, in order.
    public void setNodes(final List<TargetSchemaNode> nodes) {
        selectionModel.clear();
        grid.setRowData(0, nodes);
        grid.setRowCount(nodes.size());
        openButton.setEnabled(false);
    }

    /// @param emptyMessage What the grid says when it shows nothing and no filter is set, e.g. why the schema
    ///                     can't be read.
    public void setEmptyMessage(final String emptyMessage) {
        grid.setEmptyMessage(emptyMessage);
    }

    /// Selects one of the fields shown, without telling [#setOnSelect(Consumer)]'s callback.
    ///
    /// @param step The field's step, e.g. `Id` or `@Name`.
    public void select(final String step) {
        grid.getVisibleItems().stream()
                .filter(node -> Objects.equals(node.step(), step))
                .findFirst()
                .ifPresent(node -> {
                    selectionModel.setSelected(node, new SelectionType(), false);
                    openButton.setEnabled(node.isHolds());
                });
    }

    /// @return The field selected, or null where none is.
    public TargetSchemaNode getSelected() {
        return selectionModel.getSelected();
    }

    /// @return The path, exactly as written or typed.
    public String getPath() {
        return path.getValue();
    }

    /// @param value The path to show.
    public void setPath(final String value) {
        path.setValue(value == null
                ? ""
                : value);
    }

    /// Clears the filter, as when a step is taken.
    public void clearFilter() {
        filter.clear();
    }

    /// @param onFilter Called with the filter's text when it changes.
    public void setOnFilter(final Consumer<String> onFilter) {
        filter.setOnChange(onFilter);
    }

    /// @param onSelect Called with a field when it is selected.
    public void setOnSelect(final Consumer<TargetSchemaNode> onSelect) {
        this.onSelect = onSelect;
    }

    /// @param onOpen Called with a field when it is opened: Open is pressed, or it is double-clicked or
    ///               Entered.
    public void setOnOpen(final Consumer<TargetSchemaNode> onOpen) {
        this.onOpen = onOpen;
    }

    /// @param onStep Called with a step's place in the trail when its link is followed back, 0 for the record.
    public void setOnStep(final IntConsumer onStep) {
        this.onStep = onStep;
    }

    /// Puts the focus on the filter.
    public void focus() {
        filter.focus();
    }

    @Override
    protected void onReadOnlyChange(final boolean readOnly) {
        path.setReadOnly(readOnly);
    }

    private void addColumns() {
        grid.addResizableColumn(
                DataGridUtil.textColumnBuilder(SchemaPaths::name).build(),
                DataGridUtil.headingBuilder("Name").build(),
                NAME_COL);
        grid.addResizableColumn(
                DataGridUtil.textColumnBuilder(SchemaPaths::holds).build(),
                DataGridUtil.headingBuilder("Holds")
                        .withToolTip("Open a field with more inside to choose from what it holds.")
                        .build(),
                HOLDS_COL);
        grid.addResizableColumn(
                DataGridUtil.textColumnBuilder((TargetSchemaNode node) -> node.getDocumentation() == null
                        ? ""
                        : node.getDocumentation()).build(),
                DataGridUtil.headingBuilder("About").build(),
                ABOUT_COL);
    }


    // --------------------------------------------------------------------------------


    interface Binder extends UiBinder<Widget, SchemaPathPicker> {

    }
}
