/*
 * Copyright 2020 Crown Copyright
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
import stroom.data.client.presenter.ColumnSizeConstants;
import stroom.data.client.presenter.CriteriaUtil;
import stroom.data.client.presenter.RestDataProvider;
import stroom.data.grid.client.MyDataGrid;
import stroom.data.grid.client.PagerView;
import stroom.dispatch.client.DefaultErrorHandler;
import stroom.dispatch.client.RestErrorHandler;
import stroom.dispatch.client.RestFactory;
import stroom.docref.DocRef;
import stroom.entity.client.presenter.DocPresenter;
import stroom.pathways.shared.AddPathway;
import stroom.pathways.shared.DeletePathway;
import stroom.pathways.shared.FetchPathwayRequest;
import stroom.pathways.shared.FindPathwayCriteria;
import stroom.pathways.shared.PathwayAsAt;
import stroom.pathways.shared.PathwaySummary;
import stroom.pathways.shared.PathwaysDoc;
import stroom.pathways.shared.PathwaysResource;
import stroom.pathways.shared.UpdatePathway;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.Pathway;
import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.preferences.client.DateTimeFormatter;
import stroom.query.api.TimeRanges;
import stroom.svg.client.Preset;
import stroom.svg.client.SvgPresets;
import stroom.svg.shared.SvgImage;
import stroom.util.client.DataGridUtil;
import stroom.util.shared.ModelStringUtil;
import stroom.util.shared.NullSafe;
import stroom.util.shared.ResultPage;
import stroom.widget.button.client.ButtonView;
import stroom.widget.button.client.InlineSvgButton;
import stroom.widget.dropdowntree.client.view.QuickFilterPageView;
import stroom.widget.dropdowntree.client.view.QuickFilterUiHandlers;
import stroom.widget.util.client.MouseUtil;
import stroom.widget.util.client.MultiSelectionModelImpl;
import stroom.widget.util.client.SelectionType;

import com.google.gwt.core.client.GWT;
import com.google.gwt.user.cellview.client.Column;
import com.google.gwt.view.client.Range;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

public class PathwayListPresenter
        extends DocPresenter<QuickFilterPageView, PathwaysDoc>
        implements QuickFilterUiHandlers {

    private static final PathwaysResource PATHWAYS_RESOURCE = GWT.create(PathwaysResource.class);

    private final DateTimeFormatter dateTimeFormatter;
    private final PagerView pagerView;
    private final RestFactory restFactory;
    private final MyDataGrid<PathwaySummary> dataGrid;
    private final MultiSelectionModelImpl<PathwaySummary> selectionModel;
    private final PathwayTabManager pathwayTabManager;
    private final PathwayLockEditPresenter lockEditPresenter;
    private final InlineSvgButton lockButton;
    private final ButtonView newButton;
    private final ButtonView editButton;
    private final ButtonView removeButton;
    // The document's own locks, edited by the toolbar lock button. Held so onWrite can fold them into
    // the document the editor saves, and marked dirty when changed.
    private PathwayLocks docLocks;
    private RestDataProvider<PathwaySummary, ResultPage<PathwaySummary>> dataProvider;
    private String selectedName;
    // The row the reader picked, by name. Held apart from the selection model because a refresh brings
    // back new summaries and the model matches them by equality — and a summary carries readings that
    // move, so the row that comes back is never equal to the one that went, however plainly it is the
    // same pathway.
    private String wantedSelection;
    private boolean fetching;
    private long requests;
    private final List<Consumer<PathwayAsAt>> waiting = new ArrayList<>();

    private String filter;
    private DocRef docRef;
    private PathwaysDoc pathwaysDoc;
    private boolean readOnly = true;

    @Inject
    public PathwayListPresenter(final EventBus eventBus,
                                final QuickFilterPageView view,
                                final PagerView pagerView,
                                final RestFactory restFactory,
                                final DateTimeFormatter dateTimeFormatter,
                                final PathwayTabManager pathwayTabManager,
                                final PathwayLockEditPresenter lockEditPresenter) {
        super(eventBus, view);
        this.pagerView = pagerView;
        this.restFactory = restFactory;
        this.dateTimeFormatter = dateTimeFormatter;
        view.setDataView(pagerView);
        view.setUiHandlers(this);

        dataGrid = new MyDataGrid<>(this);
        dataGrid.setTableName("Pathways");
        selectionModel = dataGrid.addDefaultSelectionModel(true);
        pagerView.setDataWidget(dataGrid);

        this.pathwayTabManager = pathwayTabManager;
        this.lockEditPresenter = lockEditPresenter;

        // Leftmost on the toolbar, and it edits the document's own locks, which sit above every pathway.
        lockButton = new InlineSvgButton();
        lockButton.setSvg(SvgImage.UNLOCK);
        pagerView.addButton(lockButton);
        newButton = pagerView.addButton(SvgPresets.NEW_ITEM);
        editButton = pagerView.addButton(SvgPresets.EDIT);
        removeButton = pagerView.addButton(SvgPresets.DELETE);

        addColumns();
        enableButtons();
    }

    @Override
    protected void onBind() {
        super.onBind();

        // Remembered by name as the reader moves, including when they move off everything, so a
        // refresh puts them back where they were rather than on whatever used to be there.
        registerHandler(selectionModel.addSelectionHandler(event ->
                wantedSelection = NullSafe.get(selectionModel.getSelected(), PathwaySummary::getName)));

        registerHandler(lockButton.addClickHandler(event -> {
            if (MouseUtil.isPrimary(event)) {
                onDocLocks();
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
        registerHandler(dataGrid.addColumnSortHandler(event -> refresh()));
    }

    public MultiSelectionModelImpl<PathwaySummary> getSelectionModel() {
        return selectionModel;
    }

    @Override
    public void onFilterChange(final String text) {
        filter = text;
        refresh();
    }

    private void enableButtons() {
        newButton.setEnabled(!readOnly);
        if (!readOnly) {
            final PathwaySummary selectedElement = selectionModel.getSelected();
            final boolean enabled = selectedElement != null;
            editButton.setEnabled(enabled);
            removeButton.setEnabled(enabled);
        } else {
            editButton.setEnabled(false);
            removeButton.setEnabled(false);
        }

        if (readOnly) {
            newButton.setTitle("New pathway disabled as read only");
            editButton.setTitle("Edit pathway disabled as read only");
            removeButton.setTitle("Remove pathway disabled as read only");
        } else {
            newButton.setTitle("New Pathway");
            editButton.setTitle("Edit Pathway");
            removeButton.setTitle("Remove Pathway");
        }
    }

    private void addColumns() {
        addLockColumn();
        addNameColumn();
        addCreateTimeColumn();
        addUpdateTimeColumn();
        addLastUsedColumn();
        addTimesUsedColumn();
        addTimesUpdatedColumn();
        addNodesColumn();
        addPathsColumn();
        addSizeColumn();
    }

    // How wide the model is, against Size which is how heavy. A handful of nodes taking a lot of room
    // is a pathway carrying large constraint values rather than much structure, which is the one shape
    // the size on its own cannot be read for.
    // A padlock on the left of each row, opening the lock dialog for that pathway. Shape says locked or
    // not and colour how much, read from the summary so no fetch is needed to say which — the full
    // pathway is fetched only when the dialog is opened. Coloured weaker where the document already
    // denies what the pathway locks.
    private void addLockColumn() {
        final Column<PathwaySummary, Preset> column = DataGridUtil
                .svgPresetColumnBuilder(true, (PathwaySummary summary) -> {
                    final PathwayLockDisplay.State state = pathwayState(summary);
                    return new Preset(PathwayLockDisplay.icon(state),
                            lockTitle(state, docPartial(), "Pathway"), true);
                })
                .withConditionalStyleName((PathwaySummary summary) ->
                        PathwayLockDisplay.styleNames(pathwayState(summary), docPartial()))
                .build();
        column.setFieldUpdater((index, summary, value) -> onPathwayLocks(summary));
        dataGrid.addColumn(column, "", 24);
    }

    private PathwayLockDisplay.State pathwayState(final PathwaySummary summary) {
        return PathwayLockDisplay.forNode(
                NullSafe.get(summary, PathwaySummary::getLocks),
                PathwayLockDisplay.combine(docLocks));
    }

    // Whether the document denies some but not all of what a pathway governs — the asterisk flag that
    // is the same for every row, since the document is the only thing above a pathway.
    private boolean docPartial() {
        return PathwayLockDisplay.partialFromAbove(PathwayLockDisplay.combine(docLocks));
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

    // The lock dialog for one pathway. The summary says whether it is locked for the row's icon, but
    // the pathway is fetched fresh to edit so the dialog and the save work from the true state rather
    // than the summary's copy of it.
    private void onPathwayLocks(final PathwaySummary summary) {
        if (readOnly || summary == null || docRef == null) {
            return;
        }
        final String name = summary.getName();
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.fetchPathway(new FetchPathwayRequest(docRef, name)))
                .onSuccess(asAt -> {
                    // The fetch answers with the pathway as at a moment; the locks are edited on the
                    // pathway itself, which a name-only request answers with as it stands.
                    final Pathway pathway = NullSafe.get(asAt, PathwayAsAt::getPathway);
                    if (pathway != null) {
                        lockEditPresenter.read(pathway.getLocks(), false);
                        lockEditPresenter.show("Pathway Locks - " + name, e -> {
                            if (e.isOk()) {
                                final Pathway updated = pathway.copy()
                                        .locks(lockEditPresenter.write(false))
                                        .build();
                                restFactory
                                        .create(PATHWAYS_RESOURCE)
                                        .method(res -> res.updatePathway(
                                                new UpdatePathway(docRef, name, updated)))
                                        .onSuccess(ok -> {
                                            forget();
                                            refresh();
                                        })
                                        .onFailure(new DefaultErrorHandler(this, null))
                                        .taskMonitorFactory(pagerView)
                                        .exec();
                            }
                            e.hide();
                        });
                    }
                })
                .onFailure(new DefaultErrorHandler(this, null))
                .taskMonitorFactory(pagerView)
                .exec();
    }

    // The lock dialog for the document, whose locks sit above every pathway. Held and folded into the
    // document on save rather than sent on its own, because the document is what the editor saves.
    private void onDocLocks() {
        if (readOnly) {
            return;
        }
        lockEditPresenter.read(docLocks, false);
        lockEditPresenter.show("Document Locks", e -> {
            if (e.isOk()) {
                docLocks = lockEditPresenter.write(false);
                // Keep the held document in step, so a pathway opened after this is handed the current
                // locks as it reads them.
                pathwaysDoc = pathwaysDoc.copy().locks(docLocks).build();
                updateLockButton();
                // The document sits above every pathway, so a change to its locks changes how every
                // row is coloured. Redraw them against the new ancestor without re-fetching.
                dataGrid.redraw();
                // And push the change into any pathway already open in a tab, whose node and constraint
                // locks are shown against the document above them.
                pathwayTabManager.documentLocksChanged(pathwaysDoc.getUuid(), docLocks);
                setDirty(true);
            }
            e.hide();
        });
    }

    // The toolbar button for the document's own locks, which sit at the top of the chain so nothing
    // overrides them. Shaped and coloured the same way as a row.
    private void updateLockButton() {
        // Nothing sits above the document, so its lock is never overridden and never flagged.
        final PathwayLockDisplay.State state = PathwayLockDisplay.forNode(
                docLocks, PathwayLockDisplay.combine());
        lockButton.setSvg(PathwayLockDisplay.icon(state));
        PathwayLockDisplay.apply(lockButton.getElement(), state, false);
        lockButton.setTitle(readOnly
                ? "Document locks disabled as read only"
                : lockTitle(state, false, "Document"));
        lockButton.setEnabled(!readOnly);
    }

    private void addNodesColumn() {
        addIntColumn(PathwaySummary.FIELD_NODES, PathwaySummary::getNodes);
    }

    // How many distinct ways traces have gone through. Against Traces it says whether the ways through
    // have settled or are still being found.
    private void addPathsColumn() {
        addIntColumn(PathwaySummary.FIELD_PATHS, PathwaySummary::getPaths);
    }

    private void addIntColumn(final String name, final Function<PathwaySummary, Integer> count) {
        final Column<PathwaySummary, String> column = DataGridUtil
                .textColumnBuilder((PathwaySummary summary) ->
                        ModelStringUtil.formatCsv((long) count.apply(summary)))
                .withSorting(name)
                .build();
        dataGrid.addResizableColumn(column, name, ColumnSizeConstants.SMALL_COL);
    }

    // A pathway keeps every path it has seen, so they differ by orders of magnitude and the large ones
    // are slow to open. Free to show: it is the stored length of the value the row was read from.
    private void addSizeColumn() {
        final Column<PathwaySummary, String> column = DataGridUtil
                .textColumnBuilder((PathwaySummary summary) ->
                        ModelStringUtil.formatIECByteSizeString(summary.getSizeBytes()))
                .withSorting(PathwaySummary.FIELD_SIZE)
                .build();
        dataGrid.addResizableColumn(column, PathwaySummary.FIELD_SIZE, ColumnSizeConstants.SMALL_COL);
    }

    private void addNameColumn() {
        final Column<PathwaySummary, String> column = DataGridUtil.textColumnBuilder(PathwaySummary::getName)
                .withSorting(PathwaySummary.FIELD_NAME)
                .build();
        dataGrid.addResizableColumn(column,
                PathwaySummary.FIELD_NAME,
                500);
//        dataGrid.sort(column);
    }

    private void addCreateTimeColumn() {
        addTimeColumn(PathwaySummary.FIELD_CREATE_TIME, PathwaySummary::getCreateTime);
    }

    private void addUpdateTimeColumn() {
        addTimeColumn(PathwaySummary.FIELD_UPDATE_TIME, PathwaySummary::getUpdateTime);
    }

    private void addLastUsedColumn() {
        addTimeColumn(PathwaySummary.FIELD_LAST_USED_TIME, PathwaySummary::getLastUsedTime);
    }

    // How many traces have taken this path, beside the time the last one did. A path used once an
    // hour and one used a thousand times an hour read the same from Last Used alone.
    private void addTimesUsedColumn() {
        addCountColumn(PathwaySummary.FIELD_TIMES_USED, PathwaySummary::getTimesUsed);
    }

    // How many of those traces taught the model something, which is how many times Update Time moved
    // after the first. Beside Traces it says whether a pathway is still being learnt or has settled,
    // which neither count says on its own.
    private void addTimesUpdatedColumn() {
        addCountColumn(PathwaySummary.FIELD_TIMES_UPDATED, PathwaySummary::getTimesUpdated);
    }

    private void addCountColumn(final String name, final Function<PathwaySummary, Long> count) {
        final Column<PathwaySummary, String> column = DataGridUtil
                .textColumnBuilder((PathwaySummary summary) -> ModelStringUtil.formatCsv(count.apply(summary)))
                .withSorting(name)
                .build();
        dataGrid.addResizableColumn(column, name, ColumnSizeConstants.SMALL_COL);
    }

    private void addTimeColumn(final String name, final Function<PathwaySummary, NanoTime> function) {
        final Function<PathwaySummary, String> valueExtractor = summary -> {
            final NanoTime nanoTime = function.apply(summary);
            return nanoTime == null
                    ? ""
                    : dateTimeFormatter.format(nanoTime.toEpochMillis());
        };
        final Column<PathwaySummary, String> column = DataGridUtil
                .textColumnBuilder(valueExtractor)
                .withSorting(name)
                .build();
        dataGrid.addResizableColumn(column,
                name,
                ColumnSizeConstants.DATE_COL);
//        dataGrid.sort(column);
    }

    private void onAdd() {
        // Made first and opened afterwards, rather than built in a dialog and made on OK. A tab has no
        // OK, and a pathway that exists is the only thing a tab can be opened on.
        final NanoTime now = NanoTime.ofMillis(System.currentTimeMillis());
        final Pathway pathway = Pathway.builder().name("").createTime(now).build();
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.addPathway(new AddPathway(docRef, pathway)))
                .onSuccess(response -> {
                    refresh();
                    pathwayTabManager.open(pathwaysDoc, pathway.getName(), readOnly, () -> {
                        forget();
                        refresh();
                    });
                })
                .onFailure(new DefaultErrorHandler(this, null))
                .taskMonitorFactory(pagerView)
                .exec();
    }

    private void onEdit() {
        final PathwaySummary selected = selectionModel.getSelected();
        if (selected != null && pathwaysDoc != null) {
            // The tab fetches the model itself. The copy held here is shared with the drawing beside
            // this list, and constraints are edited straight into whatever model they were given, so
            // handing this one over would put unsaved edits on a screen that never asked for them.
            pathwayTabManager.open(pathwaysDoc, selected.getName(), readOnly, () -> {
                // The row shows a size and a time that a save has just moved.
                forget();
                refresh();
            });
        }
    }

    /**
     * The model for the row being looked at.
     *
     * <p>Fetched afresh each time it is asked for, including for the row already selected. A click on
     * a row is the reader asking to see it, and answering with what was fetched when they last looked
     * would draw minutes-old facts against the clock as it stands: the drawing colours a node by how
     * long since it last changed, so the same model put up again comes back older without anything
     * having been learnt about it.
     *
     * <p>What is held is only a fetch already on its way. The row carries nothing but its size — see
     * {@link PathwaySummary} — so everything around it wants the model, and they share one request
     * rather than making one each.
     */
    public void withSelectedPathway(final Consumer<PathwayAsAt> consumer) {
        final String name = NullSafe.get(selectionModel.getSelected(), PathwaySummary::getName);

        if (name == null) {
            forget();
            consumer.accept(null);
            return;
        }

        if (name.equals(selectedName) && fetching) {
            // One is already on its way for this row. Everyone asking is told when it lands, so a row
            // is fetched once however many parts of the view want it.
            waiting.add(consumer);
            return;
        }

        forget();
        selectedName = name;
        fetching = true;
        waiting.add(consumer);
        // Counted rather than matched on the name: selecting a row, leaving it and coming back starts
        // a second fetch for the same name, and the first one landing late must not answer for it.
        requests++;
        final long request = requests;

        restFactory
                .create(PATHWAYS_RESOURCE)
                // Over the same span the tab beside it opens on, so one pathway looks the same
                // whichever of the two is showing it. A request naming no moment at all is answered
                // with the stored row and nothing else - which for a pathway that has taught no
                // model is a bare root and no drawing worth the name.
                .method(res -> res.fetchPathway(
                        FetchPathwayRequest.over(docRef, name, TimeRanges.TODAY)))
                .onSuccess(result -> {
                    if (request == requests) {
                        fetching = false;
                        tell(result);
                    }
                })
                .onFailure(new DefaultErrorHandler(this, () -> {
                    if (request == requests) {
                        // Told, not dropped. Otherwise the view around this one keeps showing the model
                        // for the row before, beside a different row highlighted.
                        failed();
                    }
                }))
                .taskMonitorFactory(pagerView)
                .exec();
    }

    private void tell(final PathwayAsAt pathway) {
        final List<Consumer<PathwayAsAt>> toTell = new ArrayList<>(waiting);
        waiting.clear();
        toTell.forEach(consumer -> consumer.accept(pathway));
    }

    private void failed() {
        final List<Consumer<PathwayAsAt>> toTell = new ArrayList<>(waiting);
        forget();
        toTell.forEach(consumer -> consumer.accept(null));
    }

    private void forget() {
        selectedName = null;
        fetching = false;
        waiting.clear();
    }

    private void onRemove() {
        final List<PathwaySummary> list = selectionModel.getSelectedItems();
        if (list != null && !list.isEmpty()) {
            String message = "Are you sure you want to delete the selected pathway?";
            if (list.size() > 1) {
                message = "Are you sure you want to delete the selected pathways?";
            }

            ConfirmEvent.fire(this, message, result -> {
                if (result) {
                    deleteNext(new ArrayList<>(list), 0);
                }
            });
        }
    }

    // One at a time, each starting when the one before it has come back.
    //
    // Forgetting a pathway takes the cluster lock on the shard it lives in, and holds it for as long
    // as it takes to bring that shard down, change it and put it back. Asked for all at once, two
    // pathways of the same shard queue behind one another on that lock while both of them sit on a
    // server thread waiting — and a reader deleting a dozen would have a dozen requests waiting on
    // one lock, with the browser holding most of them back as well for its own reasons.
    //
    // Stopping on the first failure rather than going on: these all want the same handful of locks,
    // so what stops one stops the rest, and a reader does not want the same message a dozen times.
    // The list is read once here, because clearing the selection at the end would otherwise take the
    // rest of the work with it.
    private void deleteNext(final List<PathwaySummary> list, final int at) {
        if (at >= list.size()) {
            // Nothing to go back to: what was selected is what was just removed.
            wantedSelection = null;
            selectionModel.clear();
            refresh();
            return;
        }

        final String name = list.get(at).getName();
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.deletePathway(new DeletePathway(docRef, name)))
                .onSuccess(response -> deleteNext(list, at + 1))
                // Said once and then given up on. The handler shows what went wrong; this puts the
                // list back to what the store actually holds, which is however far it got.
                .onFailure(new DefaultErrorHandler(this, () -> {
                    selectionModel.clear();
                    refresh();
                }))
                .taskMonitorFactory(pagerView)
                .exec();
    }

    @Override
    protected void onRead(final DocRef docRef, final PathwaysDoc document, final boolean readOnly) {
        // A different document holds different pathways, so what was fetched for the last one says
        // nothing about this one.
        forget();
        this.docRef = docRef;
        this.pathwaysDoc = document;
        this.readOnly = readOnly;
        this.docLocks = NullSafe.get(document, PathwaysDoc::getLocks);
        updateLockButton();
        enableButtons();
        refresh();
    }

    @Override
    protected PathwaysDoc onWrite(final PathwaysDoc document) {
        // The toolbar lock button edits the document's locks; fold them in so the save carries them.
        return document.copy().locks(docLocks).build();
    }

    // Puts the reader back on the row they were on, found by name among the ones that have just
    // arrived. Told to no one: the row has not changed, only the object standing for it, and saying so
    // would have everything around this fetch the same pathway again.
    //
    // Whether something is selected is not the question — after a read the model can still be holding
    // the row that went, which is of the right name and in no list, so the grid shows nothing picked
    // while the model says otherwise. What is asked instead is whether what it holds is one of the
    // rows just handed over.
    private void reselect(final String wanted, final List<PathwaySummary> values) {
        if (wanted == null) {
            return;
        }
        final List<PathwaySummary> rows = NullSafe.list(values);
        final PathwaySummary selected = selectionModel.getSelected();
        if (selected != null && wanted.equals(selected.getName()) && rows.contains(selected)) {
            return;
        }
        for (final PathwaySummary summary : rows) {
            if (wanted.equals(summary.getName())) {
                selectionModel.setSelected(summary, true, new SelectionType(), false);
                wantedSelection = wanted;
                return;
            }
        }
    }

    private void refresh() {
        if (dataProvider == null) {
            dataProvider = new RestDataProvider<PathwaySummary, ResultPage<PathwaySummary>>(getEventBus()) {
                @Override
                protected void exec(final Range range,
                                    final Consumer<ResultPage<PathwaySummary>> dataConsumer,
                                    final RestErrorHandler errorHandler) {
                    final FindPathwayCriteria criteria = new FindPathwayCriteria(
                            CriteriaUtil.createPageRequest(range),
                            CriteriaUtil.createSortList(dataGrid.getColumnSortList()),
                            docRef,
                            filter,
                            null);

                    restFactory
                            .create(PATHWAYS_RESOURCE)
                            .method(res -> res.findPathways(criteria))
                            .onSuccess(result -> {
                                // Taken before the rows are handed over, because handing them over can
                                // clear the selection — and clearing it is a change like any other, so
                                // what was wanted would be forgotten a moment before it was wanted.
                                final String wanted = wantedSelection;
                                dataConsumer.accept(
                                        new ResultPage<>(result.getValues(), result.getPageResponse()));
                                reselect(wanted, result.getValues());
                            })
                            .onFailure(errorHandler)
                            .taskMonitorFactory(pagerView)
                            .exec();
                }
            };
            dataProvider.addDataDisplay(dataGrid);

        } else {
            dataProvider.refresh();
        }
    }
}
