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

import stroom.alert.client.event.AlertEvent;
import stroom.alert.client.event.ConfirmEvent;
import stroom.cell.tickbox.client.TickBoxCell;
import stroom.cell.tickbox.shared.TickBoxState;
import stroom.data.grid.client.MyDataGrid;
import stroom.data.grid.client.PagerView;
import stroom.dispatch.client.RestFactory;
import stroom.document.client.event.DirtyEvent;
import stroom.document.client.event.DirtyEvent.DirtyHandler;
import stroom.document.client.event.HasDirtyHandlers;
import stroom.pathways.shared.otel.trace.NanoTime;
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
import com.google.web.bindery.event.shared.HandlerRegistration;
import com.gwtplatform.mvp.client.MyPresenterWidget;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;

public class ConstraintListPresenter
        extends MyPresenterWidget<PagerView>
        implements HasDirtyHandlers {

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

    // Supplied by whoever owns the node these constraints live on, so a change to the node's own locks
    // can be put back into the model. Given the node as it was and as it should become, because the
    // node is immutable and the owner holds the tree it sits in.
    private BiConsumer<PathNode, PathNode> nodeLocksHandler;

    private PathNode pathNode;
    // Everything above this node in the chain, already combined: the document, the pathway and every
    // ancestor node. A lock here is shown weaker, or greyed, where these already deny what it locks.
    private PathwayLocks ancestorLocks;
    private Set<String> changed = Collections.emptySet();
    // Whether the highlighted constraints are ones a change was refused on rather than made on, so the
    // mark reads red for a refusal and blue for a change.
    private boolean highlightRefused;

    //    private String filter;
    private boolean readOnly = true;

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
        dataGrid.setRowStyles((constraint, index) -> {
            if (constraint == null || !changed.contains(constraint.getName())) {
                return "";
            }
            return highlightRefused
                    ? "constraint-row--refused"
                    : "constraint-row--changed";
        });
        enableButtons();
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
                    onAdd();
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
                if (event.getSelectionType().isDoubleSelect()) {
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
        newButton.setEnabled(!readOnly);
        if (!readOnly) {
            final Constraint selectedElement = selectionModel.getSelected();
            final boolean enabled = selectedElement != null;
            editButton.setEnabled(enabled);
            removeButton.setEnabled(enabled);
        } else {
            editButton.setEnabled(false);
            removeButton.setEnabled(false);
        }

        if (readOnly) {
            newButton.setTitle("New constraint disabled as read only");
            editButton.setTitle("Edit constraint disabled as read only");
            removeButton.setTitle("Remove constraint disabled as read only");
        } else {
            newButton.setTitle("New Constraint");
            editButton.setTitle("Edit Constraint");
            removeButton.setTitle("Remove Constraint");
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
                    return new Preset(PathwayLockDisplay.icon(state), lockTitle(state, false, "Constraint"), true);
                })
                .withConditionalStyleName((Constraint constraint) ->
                        PathwayLockDisplay.styleNames(constraintState(constraint), false))
                .build();
        column.setFieldUpdater((index, constraint, value) -> toggleConstraintLock(constraint));
        dataGrid.addColumn(column, "", 24);
    }

    private PathwayLockDisplay.State constraintState(final Constraint constraint) {
        return PathwayLockDisplay.forConstraint(
                NullSafe.get(constraint, Constraint::getLocks), constraintAncestors());
    }

    // The effective locks above a constraint: the document and pathway, plus the node it sits on.
    private PathwayLocks constraintAncestors() {
        return PathwayLockDisplay.combine(ancestorLocks, NullSafe.get(pathNode, PathNode::getLocks));
    }

    // The effective locks above this node: the document and the pathway.
    private PathwayLocks nodeAncestors() {
        return PathwayLockDisplay.combine(ancestorLocks);
    }

    private static String lockTitle(final PathwayLockDisplay.State state,
                                    final boolean flagged,
                                    final String what) {
        final String base = switch (state) {
            case UNLOCKED -> what + " not locked";
            case PARTIAL -> what + " partly locked";
            case FULL -> what + " locked";
            case OVERRIDDEN -> what + " locked higher up";
        };
        return flagged
                ? base + " (also partly locked higher up)"
                : base;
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

    /**
     * Supplied by the owner of the node these constraints live on. Called with the node as it was and
     * as it should become when the node's own locks are changed, so the owner can put the rebuilt node
     * back into the tree it holds.
     */
    public void setNodeLocksHandler(final BiConsumer<PathNode, PathNode> nodeLocksHandler) {
        this.nodeLocksHandler = nodeLocksHandler;
    }

    // A constraint has one lock that means anything — may it be loosened — so a click just flips it,
    // no dialog. Written straight into the node, as every other constraint edit here is. Unlocking
    // clears the lock to null rather than leaving an all-allow object, so an untouched constraint and
    // a toggled-then-untoggled one read the same.
    private void toggleConstraintLock(final Constraint constraint) {
        if (readOnly || constraint == null) {
            return;
        }
        final PathwayLocks locks = constraint.getLocks();
        final boolean allowed = locks == null || locks.isAllowConstraintMutation();
        final PathwayLocks updated = allowed
                ? PathwayLocks.builder().allowConstraintMutation(false).build()
                : null;
        pathNode.getConstraints().put(constraint.getName(),
                constraint.copy().locks(updated).build());
        refresh();
        DirtyEvent.fire(this, true);
    }

    // The lock dialog for the node these constraints belong to. The node is immutable and lives in a
    // tree this does not hold, so the rebuilt node is handed to the owner to put into the model for
    // saving — but this also takes the new node as its own straight away and redraws, so the node
    // button and the rows (whose colour depends on the node above them) reflect it at once. The owner
    // cannot be relied on to redraw us: a node is matched by name, so re-selecting the rebuilt node
    // reads back as no change and the stale one stays shown.
    private void onNodeLocks() {
        if (readOnly || pathNode == null || nodeLocksHandler == null) {
            return;
        }
        lockEditPresenter.read(pathNode.getLocks(), false);
        lockEditPresenter.show("Node Locks", e -> {
            try {
                if (e.isOk()) {
                    final PathNode old = pathNode;
                    final PathNode updated = old.copy()
                            .locks(lockEditPresenter.write(false))
                            .build();
                    pathNode = updated;
                    nodeLocksHandler.accept(old, updated);
                    updateLockButton();
                    refresh();
                }
            } catch (final RuntimeException ex) {
                AlertEvent.fireErrorFromException(this, "Error", ex, null);
            } finally {
                e.hide();
            }
        });
    }

    // The toolbar button for the node the whole list belongs to, shaped and coloured the same way as a
    // row, from the node's own locks against those above it.
    private void updateLockButton() {
        final PathwayLocks ancestors = nodeAncestors();
        final PathwayLockDisplay.State state = PathwayLockDisplay.forNode(
                NullSafe.get(pathNode, PathNode::getLocks), ancestors);
        final boolean flagged = PathwayLockDisplay.partialFromAbove(ancestors);
        lockButton.setSvg(PathwayLockDisplay.icon(state));
        PathwayLockDisplay.apply(lockButton.getElement(), state, flagged);
        lockButton.setTitle(readOnly
                ? "Node locks disabled as read only"
                : lockTitle(state, flagged, "Node"));
        lockButton.setEnabled(!readOnly && pathNode != null);
    }

    private void onAdd() {
        final NanoTime now = NanoTime.ofMillis(System.currentTimeMillis());
        constraintEditPresenter.read(new Constraint("New", null, false));
        constraintEditPresenter.show("New Constraint", e -> {
            try {
                if (e.isOk()) {
                    final Constraint constraint = constraintEditPresenter.write();
                    pathNode.getConstraints().remove(constraint.getName());
                    pathNode.getConstraints().put(constraint.getName(), constraint);
                    refresh();
                    DirtyEvent.fire(this, true);
                }
            } catch (final RuntimeException ex) {
                AlertEvent.fireErrorFromException(this, "Error", ex, null);
            } finally {
                e.hide();
            }
        });
    }

    private void onEdit() {
        final Constraint existingConstraint = selectionModel.getSelected();
        if (existingConstraint != null) {
            constraintEditPresenter.read(existingConstraint);
            constraintEditPresenter.show("Edit Constraint", e -> {
                try {
                    if (e.isOk()) {
                        final Constraint constraint = constraintEditPresenter.write();
                        pathNode.getConstraints().remove(constraint.getName());
                        pathNode.getConstraints().put(constraint.getName(), constraint);
                        refresh();
                        DirtyEvent.fire(this, true);
                    }
                } catch (final RuntimeException ex) {
                    AlertEvent.fireErrorFromException(this, "Error", ex, null);
                } finally {
                    e.hide();
                }
            });
        }
    }

    private void onRemove() {
        final List<Constraint> list = selectionModel.getSelectedItems();
        if (list != null && !list.isEmpty()) {
            String message = "Are you sure you want to delete the selected constraint?";
            if (list.size() > 1) {
                message = "Are you sure you want to delete the selected constraints?";
            }

            ConfirmEvent.fire(this, message, result -> {
                if (result) {
                    for (final Constraint constraint : list) {
                        pathNode.getConstraints().remove(constraint.getName());
                    }
                    refresh();
                    DirtyEvent.fire(this, true);
                }
            });
        }
    }

    /**
     * Told whenever a constraint is added, changed or removed. The edits are written straight into the
     * node this was given, so whoever holds that node has to hear about them to know there is
     * something to save. Registered against this presenter as the source, so one pathway hears only
     * its own.
     */
    @Override
    public HandlerRegistration addDirtyHandler(final DirtyHandler handler) {
        return addHandlerToSource(DirtyEvent.getType(), handler);
    }

    /**
     * @param changed the constraints the change being looked at moved, which are marked so the reader
     *                can see which of a node's constraints that change was about. Empty where no
     *                change is being looked at.
     * @param refused whether that change was one refused rather than made, so the mark reads red rather
     *                than blue.
     */
    public void setData(final PathNode pathNode,
                        final boolean readOnly,
                        final Set<String> changed,
                        final boolean refused,
                        final PathwayLocks ancestorLocks) {
        this.pathNode = pathNode;
        this.readOnly = readOnly;
        this.changed = NullSafe.set(changed);
        this.highlightRefused = refused;
        this.ancestorLocks = ancestorLocks;
        updateLockButton();
        refresh();
    }

    private void refresh() {
        final List<Constraint> constraints = getConstraintList(pathNode);
        dataGrid.setRowData(constraints);
        dataGrid.setRowCount(constraints.size());
    }

    private List<Constraint> getConstraintList(final PathNode pathNode) {
        final List<Constraint> list = new ArrayList<>();

        if (pathNode != null) {
            final Map<String, Constraint> constraints = pathNode.getConstraints();
            if (constraints != null) {
                list.addAll(constraints
                        .values()
                        .stream()
                        .sorted(Comparator.comparing(Constraint::getName))
                        .collect(Collectors.toList()));

//
//
//            if (constraints.getDuration() != null) {
//                list.add(new Constraint("duration", constraints.getDuration(), false));
//            }
//            if (constraints.getFlags() != null) {
//                list.add(new Constraint("flags", constraints.getFlags(), false));
//            }
//            if (constraints.getKind() != null) {
//                list.add(new Constraint("kind", constraints.getKind(), false));
//            }
//
//            final Map<String, ConstraintValue> requiredAttributes = NullSafe.map(constraints.getRequiredAttributes());
//            final Map<String, ConstraintValue> optionalAttributes = NullSafe.map(constraints.getOptionalAttributes());
//            final Set<String> keys = new HashSet<>(requiredAttributes.keySet());
//            keys.addAll(optionalAttributes.keySet());
//            final List<String> sortedKeys = keys.stream().sorted().collect(Collectors.toList());
//            for (final String key : sortedKeys) {
//                final ConstraintValue required = requiredAttributes.get(key);
//                if (required != null) {
//                    list.add(new Constraint("attribute." + key, required, false));
//                }
//                final ConstraintValue optional = optionalAttributes.get(key);
//                if (optional != null) {
//                    list.add(new Constraint("attribute." + key, optional, true));
//                }
//            }
            }
        }
        return list;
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
}
