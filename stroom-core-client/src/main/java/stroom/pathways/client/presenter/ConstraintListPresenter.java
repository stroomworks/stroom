/*
 * Copyright 2025 Crown Copyright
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

package stroom.pathways.client.presenter;

import stroom.alert.client.event.ConfirmEvent;
import stroom.cell.tickbox.client.TickBoxCell;
import stroom.cell.tickbox.shared.TickBoxState;
import stroom.data.grid.client.MyDataGrid;
import stroom.data.grid.client.PagerView;
import stroom.dispatch.client.RestFactory;
import stroom.pathways.shared.pathway.Constraint;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.svg.client.Preset;
import stroom.svg.client.SvgPresets;
import stroom.svg.shared.SvgImage;
import stroom.util.client.DataGridUtil;
import stroom.util.shared.NullSafe;
import stroom.widget.button.client.ButtonView;
import stroom.widget.button.client.InlineSvgButton;
import stroom.widget.util.client.MouseUtil;
import stroom.widget.util.client.MultiSelectionModelImpl;

import com.google.gwt.user.cellview.client.Column;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;
import com.gwtplatform.mvp.client.MyPresenterWidget;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

public class ConstraintListPresenter
        extends MyPresenterWidget<PagerView> {

//    private static final ConstraintsResource PATHWAYS_RESOURCE = GWT.create(ConstraintsResource.class);

    private final PagerView pagerView;
    private final RestFactory restFactory;
    private final MyDataGrid<Constraint> dataGrid;
    private final MultiSelectionModelImpl<Constraint> selectionModel;
    private final ConstraintEditPresenter constraintEditPresenter;
    private final PathwayLockEditPresenter lockEditPresenter;
    private final InlineSvgButton lockButton;
    private final ButtonView newButton;
    private final ButtonView editButton;
    private final ButtonView removeButton;


    private PathNode pathNode;
    private Map<String, Constraint> constraints;
    // Everything above this node, already combined: the document, the pathway and every node above it.
    // A lock here is shown weaker, or greyed, where these already deny what it locks.
    private PathwayLocks ancestorLocks;
    private Set<String> changed = Collections.emptySet();
    private Set<String> refused = Collections.emptySet();

    //    private String filter;
    private boolean readOnly = true;
    private boolean editable;
    private Consumer<List<String>> removeHandler;
    private EditHandler editHandler;
    private BiConsumer<String, PathwayLocks> locksHandler;
    private boolean sending;

    @Inject
    public ConstraintListPresenter(final EventBus eventBus,
                                   final PagerView view,
                                   final RestFactory restFactory,
                                   final ConstraintEditPresenter constraintEditPresenter,
                                   final PathwayLockEditPresenter lockEditPresenter) {
        super(eventBus, view);
        this.pagerView = view;
        this.restFactory = restFactory;
//        view.setDataView(pagerView);
//        view.setUiHandlers(this);

        dataGrid = new MyDataGrid<>(this);
        dataGrid.setTableName("Constraints");
        selectionModel = dataGrid.addDefaultSelectionModel(true);
        pagerView.setDataWidget(dataGrid);
        // What this shows is the node picked out on the drawing, so it has nothing of its own to fetch
        // again. Refreshing is done where the model is fetched, and this follows.
        pagerView.getRefreshButton().setVisible(false);

        this.constraintEditPresenter = constraintEditPresenter;
        this.lockEditPresenter = lockEditPresenter;

        // Leftmost on the toolbar, and it edits the node these constraints belong to rather than any
        // one of them.
        lockButton = new InlineSvgButton();
        lockButton.setSvg(SvgImage.UNLOCK);
        pagerView.addButton(lockButton);
        newButton = pagerView.addButton(SvgPresets.NEW_ITEM);
        editButton = pagerView.addButton(SvgPresets.EDIT);
        removeButton = pagerView.addButton(SvgPresets.DELETE);

        addColumns();
        // Which rows are marked changes with the selection rather than with the data, so the style is
        // asked for at draw time rather than baked into a row.
        dataGrid.setRowStyles((constraint, index) -> rowStyle(constraint));
        enableButtons();
    }

    private String rowStyle(final Constraint constraint) {
        if (constraint == null) {
            return "";
        }
        if (changed.contains(constraint.getName())) {
            return "constraint-row--changed";
        }
        return refused.contains(constraint.getName())
                ? "constraint-row--refused"
                : "";
    }

    @Override
    protected void onBind() {
        super.onBind();

        registerHandler(lockButton.addClickHandler(event -> {
            if (MouseUtil.isPrimary(event)) {
                onNodeLocks();
            }
        }));
        registerHandler(newButton.addClickHandler(event -> {
            if (!readOnly) {
                if (MouseUtil.isPrimary(event)) {
                    edit(null, "New Constraint");
                }
            }
        }));
        registerHandler(editButton.addClickHandler(event -> {
            if (!readOnly) {
                if (MouseUtil.isPrimary(event)) {
                    onEdit();
                }
            }
        }));
        registerHandler(removeButton.addClickHandler(event -> {
            if (!readOnly) {
                if (MouseUtil.isPrimary(event)) {
                    onRemove();
                }
            }
        }));
        registerHandler(selectionModel.addSelectionHandler(event -> {
            if (!readOnly) {
                enableButtons();
                if (editable && event.getSelectionType().isDoubleSelect()) {
                    onEdit();
                }
            }
        }));
//        registerHandler(dataGrid.addColumnSortHandler(event -> refresh()));
    }

//    @Override
//    public void onFilterChange(final String text) {
//        filter = text;
////        refresh();
//    }

    private void enableButtons() {
        final boolean enabled = !readOnly && editable;
        newButton.setEnabled(enabled && pathNode != null);
        editButton.setEnabled(enabled && selectionModel.getSelected() != null);
        removeButton.setEnabled(enabled && !selectionModel.getSelectedItems().isEmpty());

        if (readOnly) {
            newButton.setTitle("New constraint disabled as read only");
            editButton.setTitle("Edit constraint disabled as read only");
            removeButton.setTitle("Remove constraint disabled as read only");
        } else if (editable) {
            newButton.setTitle("New Constraint");
            editButton.setTitle("Edit Constraint");
            removeButton.setTitle("Remove Constraint");
        } else {
            newButton.setTitle("New constraint only works on the model as it stands now");
            editButton.setTitle("Edit constraint only works on the model as it stands now");
            removeButton.setTitle("Remove constraint only works on the model as it stands now");
        }

        updateLockButton();
    }

    private void addColumns() {
        addLockColumn();
        addNameColumn();
        addTypeColumn();
        addValueColumn();
        addOptionalColumn();
    }

    // A padlock on the left of each row. The shape says locked or not and the colour how much; a click
    // toggles this constraint's one lock directly rather than opening a dialog.
    private void addLockColumn() {
        // A constraint governs one property, so its upper lock is all-or-nothing — never partial — and
        // it is never flagged with an asterisk.
        final Column<Constraint, Preset> column = DataGridUtil
                .svgPresetColumnBuilder(true, (Constraint constraint) -> {
                    final PathwayLockDisplay.State state = constraintState(constraint);
                    return new Preset(PathwayLockDisplay.icon(state),
                            PathwayLockDisplay.title(state, false, "Constraint"), true);
                })
                .withConditionalStyleName((Constraint constraint) ->
                        PathwayLockDisplay.styleNames(constraintState(constraint), false))
                .build();
        column.setFieldUpdater((index, constraint, value) -> toggleConstraintLock(constraint));
        dataGrid.addColumn(column, "", 24);
    }

    private PathwayLockDisplay.State constraintState(final Constraint constraint) {
        return PathwayLockDisplay.forConstraint(
                NullSafe.get(constraint, Constraint::getLocks),
                PathwayLockDisplay.combine(ancestorLocks, NullSafe.get(pathNode, PathNode::getLocks)));
    }

    // A constraint has one lock that means anything — may it be loosened — so a click just flips it,
    // no dialog. Unlocking clears the lock to null rather than leaving an all-allow object, so an
    // untouched constraint and a toggled-then-untoggled one read the same.
    private void toggleConstraintLock(final Constraint constraint) {
        if (readOnly || !editable || constraint == null || locksHandler == null) {
            return;
        }
        final PathwayLocks locks = constraint.getLocks();
        final boolean allowed = locks == null || locks.isAllowConstraintMutation();
        locksHandler.accept(constraint.getName(), allowed
                ? PathwayLocks.builder().allowConstraintMutation(false).build()
                : null);
    }

    private void onNodeLocks() {
        if (readOnly || !editable || pathNode == null || locksHandler == null) {
            return;
        }
        lockEditPresenter.read(pathNode.getLocks(), false);
        lockEditPresenter.show("Node Locks", e -> {
            if (e.isOk()) {
                locksHandler.accept(null, lockEditPresenter.write(false));
            }
            e.hide();
        });
    }

    // The toolbar button for the node the whole list belongs to, shaped and coloured the same way as a
    // row, from the node's own locks against those above it.
    private void updateLockButton() {
        final PathwayLocks ancestors = PathwayLockDisplay.combine(ancestorLocks);
        final PathwayLockDisplay.State state = PathwayLockDisplay.forNode(
                NullSafe.get(pathNode, PathNode::getLocks), ancestors);
        final boolean flagged = PathwayLockDisplay.partialFromAbove(ancestors);
        lockButton.setSvg(PathwayLockDisplay.icon(state));
        PathwayLockDisplay.apply(lockButton.getElement(), state, flagged);
        if (readOnly) {
            lockButton.setTitle("Node locks disabled as read only");
        } else if (editable) {
            lockButton.setTitle(PathwayLockDisplay.title(state, flagged, "Node"));
        } else {
            lockButton.setTitle("Node locks only work on the model as it stands now");
        }
        lockButton.setEnabled(!readOnly && editable && pathNode != null);
    }

    // How much this constraint has been checked and how often it moved. Uses are counted per span, so
    // a node one trace reached forty times adds forty; updates are counted per change.
    //
    // Wide enough for the longest names a model holds, which are the attributes — the room past that
    // is worth more to the value beside it, which is a whole sql statement or a set of names.
    private void addNameColumn() {
        addTextColumn("Name", 220, Constraint::getName);
    }

    private void addTextColumn(final String name, final int width, final Function<Constraint, String> function) {
        final Column<Constraint, String> column = DataGridUtil.textColumnBuilder(function)
                .withSorting(name)
                .build();
        dataGrid.addResizableColumn(column,
                name,
                width);
//        dataGrid.sort(column);
    }

    private void addTypeColumn() {
        addTextColumn("Type", 100, constraint -> {
            if (constraint == null || constraint.getValue() == null) {
                return null;
            }
            return constraint.getValue().valueType().getDisplayValue();
        });
    }

    private void addValueColumn() {
        addTextColumn("Value", 400, constraint -> {
            if (constraint == null || constraint.getValue() == null) {
                return null;
            }
            return constraint.getValue().toString();
        });
    }

    private void addOptionalColumn() {
        final boolean updateable = false;
        final TickBoxCell.Appearance appearance = updateable
                ? new TickBoxCell.DefaultAppearance()
                : new TickBoxCell.NoBorderAppearance();

        final Function<Constraint, TickBoxState> valueExtractor = constraint -> {
            if (constraint == null || constraint.getValue() == null) {
                return null;
            }
            return TickBoxState.fromBoolean(constraint.isOptional());
        };

        final Column<Constraint, TickBoxState> selectionColumn = DataGridUtil.columnBuilder(
                        valueExtractor, () -> TickBoxCell.create(
                                appearance, true, true, updateable))
                .centerAligned()
                .build();
        dataGrid.addColumn(selectionColumn,
                "Optional",
                100);
    }

    private void onEdit() {
        final Constraint selected = selectionModel.getSelected();
        if (selected != null) {
            edit(selected, "Edit Constraint");
        }
    }

    // The dialog stays open while what was entered is not valid, and while the server has not yet
    // accepted it. A refusal shows the server's reason in the dialog. Nothing is sent where the
    // constraint comes back as it went in. While a change is with the server, OK and Cancel are
    // ignored, so the dialog can neither close nor send it twice.
    private void edit(final Constraint previous, final String caption) {
        sending = false;
        constraintEditPresenter.read(previous);
        constraintEditPresenter.show(caption, e -> {
            if (sending) {
                return;
            }
            if (!e.isOk()) {
                e.hide();
                return;
            }
            final Constraint constraint = constraintEditPresenter.write();
            if (constraint == null) {
                e.reset();
                return;
            }
            if (constraint.equals(previous) || editHandler == null) {
                e.hide();
                return;
            }
            sending = true;
            editHandler.edit(previous, constraint, () -> {
                sending = false;
                e.hide();
            }, reason -> {
                sending = false;
                constraintEditPresenter.getView().setError(reason);
                e.reset();
            });
        });
    }

    private void onRemove() {
        final List<Constraint> list = selectionModel.getSelectedItems();
        if (list != null && !list.isEmpty()) {
            final String message = "Are you sure you want to delete the selected constraint"
                                   + (list.size() > 1 ? "s?" : "?");

            ConfirmEvent.fire(this, message, result -> {
                if (result && removeHandler != null) {
                    removeHandler.accept(list.stream()
                            .map(Constraint::getName)
                            .collect(Collectors.toList()));
                }
            });
        }
    }

    public void setRemoveHandler(final Consumer<List<String>> removeHandler) {
        this.removeHandler = removeHandler;
    }

    public void setEditHandler(final EditHandler editHandler) {
        this.editHandler = editHandler;
    }

    /**
     * Told when the locks of the node on show are set, with a null constraint name, or the locks of one
     * of its constraints, with that constraint's name.
     */
    public void setLocksHandler(final BiConsumer<String, PathwayLocks> locksHandler) {
        this.locksHandler = locksHandler;
    }

    /**
     * @param constraints the constraints the node held at the moment on show, or null where they are
     *                    not known, which shows none.
     * @param editable whether adding, changing and removing constraints, and setting locks, is allowed,
     *                 which is only so while the node shown is the model as it stands now.
     * @param changed the constraints the change being looked at moved, which are marked so the reader
     *                can see which of a node's constraints that change was about. Empty where no
     *                change is being looked at.
     * @param refused the constraints the refused change being looked at tried to move, marked apart from
     *                the changed ones. Empty where no refused change is being looked at.
     * @param ancestorLocks the locks above the node, combined, which its own locks are shown against.
     */
    public void setData(final PathNode pathNode,
                        final Map<String, Constraint> constraints,
                        final boolean readOnly,
                        final boolean editable,
                        final Set<String> changed,
                        final Set<String> refused,
                        final PathwayLocks ancestorLocks) {
        this.pathNode = pathNode;
        this.constraints = constraints;
        this.readOnly = readOnly;
        this.editable = editable;
        this.changed = NullSafe.set(changed);
        this.refused = NullSafe.set(refused);
        this.ancestorLocks = ancestorLocks;
        selectionModel.clear(false);
        refresh();
        enableButtons();
    }

    private void refresh() {
        final List<Constraint> list = getConstraintList();
        dataGrid.setRowData(list);
        dataGrid.setRowCount(list.size());
    }

    private List<Constraint> getConstraintList() {
        return NullSafe.map(constraints)
                .values()
                .stream()
                .sorted(Comparator.comparing(Constraint::getName))
                .collect(Collectors.toList());
    }

//
//    private void refresh() {
//        if (dataProvider == null) {
//            dataProvider = new RestDataProvider<Constraint, ResultPage<Constraint>>(getEventBus()) {
//                @Override
//                protected void exec(final Range range,
//                                    final Consumer<ResultPage<Constraint>> dataConsumer,
//                                    final RestErrorHandler errorHandler) {
//                    final FindConstraintCriteria criteria = new FindConstraintCriteria(
//                            CriteriaUtil.createPageRequest(range),
//                            CriteriaUtil.createSortList(dataGrid.getColumnSortList()),
//                            docRef,
//                            filter,
//                            null);
//
//                    restFactory
//                            .create(PATHWAYS_RESOURCE)
//                            .method(res -> res.findConstraints(criteria))
//                            .onSuccess(dataConsumer)
//                            .onFailure(errorHandler)
//                            .taskMonitorFactory(pagerView)
//                            .exec();
//                }
//            };
//            dataProvider.addDataDisplay(dataGrid);
//
//        } else {
//            dataProvider.refresh();
//        }
//    }

    /**
     * Told when a constraint is added or changed in the dialog. The dialog stays open until one of the
     * two outcomes is called.
     */
    public interface EditHandler {

        /**
         * @param previous   the constraint as the dialog first showed it, null when adding.
         * @param constraint the constraint the dialog ended with.
         * @param accepted   to call when the server accepts the change, or when there is no node to
         *                   send it for; closes the dialog.
         * @param refused    to call with the reason when the server refuses the change; shows the reason
         *                   in the dialog and leaves it open.
         */
        void edit(Constraint previous, Constraint constraint, Runnable accepted, Consumer<String> refused);
    }
}
