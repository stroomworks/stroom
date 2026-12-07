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

package stroom.pathways.client.presenter;

import stroom.cell.expander.client.ExpanderCell;
import stroom.data.client.presenter.ColumnSizeConstants;
import stroom.data.client.presenter.CriteriaUtil;
import stroom.data.client.presenter.HasContextMenusCell;
import stroom.data.client.presenter.RestDataProvider;
import stroom.data.grid.client.MyDataGrid;
import stroom.data.grid.client.PagerView;
import stroom.dispatch.client.DefaultErrorHandler;
import stroom.dispatch.client.RestErrorHandler;
import stroom.dispatch.client.RestFactory;
import stroom.docref.DocRef;
import stroom.entity.client.presenter.TreeRowHandler;
import stroom.pathways.shared.ChangeRow;
import stroom.pathways.shared.ChangeSet;
import stroom.pathways.shared.ChangeSetPage;
import stroom.pathways.shared.FindChangeRowsRequest;
import stroom.pathways.shared.FindChangeSetsRequest;
import stroom.pathways.shared.PathwaysResource;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.AbstractRange;
import stroom.pathways.shared.pathway.ConstraintValue;
import stroom.pathways.shared.pathway.HistoryRow;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.preferences.client.DateTimeFormatter;
import stroom.query.api.TimeRange;
import stroom.svg.client.SvgPresets;
import stroom.svg.shared.SvgImage;
import stroom.util.client.Console;
import stroom.util.client.DataGridUtil;
import stroom.util.shared.Expander;
import stroom.util.shared.NullSafe;
import stroom.util.shared.ResultPage;
import stroom.widget.button.client.ButtonView;
import stroom.widget.button.client.InlineSvgToggleButton;
import stroom.widget.menu.client.presenter.Item;
import stroom.widget.util.client.HtmlBuilder;
import stroom.widget.util.client.HtmlBuilder.Attribute;
import stroom.widget.util.client.MultiSelectionModelImpl;
import stroom.widget.util.client.SvgImageUtil;

import com.google.gwt.core.client.GWT;
import com.google.gwt.dom.client.Document;
import com.google.gwt.dom.client.Element;
import com.google.gwt.safehtml.shared.SafeHtml;
import com.google.gwt.safehtml.shared.SafeHtmlBuilder;
import com.google.gwt.safehtml.shared.SafeHtmlUtils;
import com.google.gwt.user.cellview.client.Column;
import com.google.gwt.user.cellview.client.Header;
import com.google.gwt.user.cellview.client.SafeHtmlHeader;
import com.google.gwt.user.cellview.client.SortIcon;
import com.google.gwt.user.client.ui.InsertPanel;
import com.google.gwt.view.client.HasData;
import com.google.gwt.view.client.Range;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;
import com.gwtplatform.mvp.client.MyPresenterWidget;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * What each trace changed in the learnt model, newest first.
 *
 * <p>The model shows what a pathway ended up as; this shows how it got there — which trace taught it
 * what, and what each constraint held before it moved.
 */
public class PathwayMutationListPresenter extends MyPresenterWidget<PagerView> {

    private static final PathwaysResource PATHWAYS_RESOURCE = GWT.create(PathwaysResource.class);

    // An OpenTelemetry id is a fixed length — 16 bytes for a trace and 8 for a span, written as hex —
    // so these columns are given a width that holds one rather than being measured against the rows.
    // A span id shows only on a change, and every trace starts closed, so measuring would find nothing
    // there to measure. The change names come from a closed set, the longest being "Constraint
    // Optional".
    private static final int TRACE_ID_COL = 270;
    private static final int SPAN_ID_COL = 150;
    private static final int CHANGE_COL = 170;
    private static final int SETS_AROUND = 500;
    private static final int SETS_MARGIN = 100;

    // What the button says when there is a filter to take off. It says nothing else, because it is
    // only there when there is something to undo — the filtering itself is asked for on the drawing,
    // over the node it is about.
    private static final String FILTER_ON_TITLE = "Show every change";
    private static final String FILTER_OFF_TITLE = "Right click a node on the drawing to filter";

    private final PagerView pagerView;
    private final DateTimeFormatter dateTimeFormatter;
    private final TraceNavigation traceNavigation;
    private final RestFactory restFactory;
    private final MyDataGrid<MutationRow> dataGrid;
    private final MultiSelectionModelImpl<MutationRow> selectionModel;
    private final RestDataProvider<MutationRow, ResultPage<MutationRow>> dataProvider;
    private final MutationTreeAction treeAction = new MutationTreeAction();
    private final InlineSvgToggleButton filterButton;
    private final ButtonView expandAllButton;
    private final ButtonView collapseAllButton;
    private final HistogramWidget histogram;
    private Column<MutationRow, Expander> expanderColumn;

    private DocRef docRef;
    private String name;
    private TimeRange timeRange;
    // Pinned so later pages are laid out from the same changes while the learner keeps adding more.
    private Long upTo;
    private List<MutationRow> window = List.of();
    private long windowStart;
    private long setTotal;
    private int setsAsked;
    private boolean fetchingSets;
    private boolean placing;
    private Runnable placed;
    // Where the traces that taught this model are kept, or null where nothing keeps them.
    private List<String> sources = List.of();
    private Filter filter = Filter.OFF;
    // The node picked out on the drawing, by uuid, or null where none is.
    private String selectedNode;
    private Function<MutationRow, List<Item>> nodeMenu = row -> List.of();
    private Function<MutationRow, List<Item>> constraintMenu = row -> List.of();

    @Inject
    public PathwayMutationListPresenter(final EventBus eventBus,
                                        final PagerView view,
                                        final DateTimeFormatter dateTimeFormatter,
                                        final TraceNavigation traceNavigation,
                                        final RestFactory restFactory) {
        super(eventBus, view);
        this.pagerView = view;
        this.dateTimeFormatter = dateTimeFormatter;
        this.traceNavigation = traceNavigation;
        this.restFactory = restFactory;

        dataGrid = new MyDataGrid<>(this);
        selectionModel = dataGrid.addDefaultSelectionModel(true);
        pagerView.setDataWidget(dataGrid);

        filterButton = new InlineSvgToggleButton();
        filterButton.setSvg(SvgImage.FILTER);
        filterButton.setTitle(FILTER_OFF_TITLE);
        // Off and out of reach until there is a filter on. Narrowing is asked for from the drawing,
        // where the node being narrowed to is the one under the pointer; all this does is undo it,
        // which is nothing to offer while nothing has been done.
        filterButton.setEnabled(false);
        pagerView.addButton(filterButton);

        expandAllButton = pagerView.addButton(SvgPresets.EXPAND_ALL);
        collapseAllButton = pagerView.addButton(SvgPresets.COLLAPSE_ALL);

        histogram = new HistogramWidget(dateTimeFormatter);
        histogram.setEmptyText("Nothing has changed the model during the selected time range");
        // The bars cover everything that has ever taught this model, which runs to days — so the time
        // on its own would not say which day either end of it was.
        histogram.setShowDate(true);
        // Dragging across the bars walks the model through its own history, which is the same thing
        // the play button does and the same thing clicking down the rows does — by hand, and as fast
        // or as slowly as the reader likes.
        histogram.setScrubHandler(this::selectNearest);
        // Over the rows, the way the traces list puts one over its own. The pager view takes only a
        // grid as its data widget, so this goes into the same box in front of it, and that box is made
        // a column so the strip keeps its height and the rows take what is left.
        if (dataGrid.getParent() instanceof final InsertPanel above) {
            dataGrid.getParent().addStyleName("dock-container-vertical");
            histogram.addStyleName("dock-min");
            dataGrid.addStyleName("dock-max");
            above.insert(histogram, 0);
        }

        addColumns();
        dataProvider = new RestDataProvider<MutationRow, ResultPage<MutationRow>>(eventBus) {
            private Range asked;

            @Override
            protected void onRangeChanged(final HasData<MutationRow> display) {
                final Range range = display.getVisibleRange();
                if (!range.equals(asked)) {
                    asked = range;
                    super.onRangeChanged(display);
                }
            }

            @Override
            protected void exec(final Range range,
                                final Consumer<ResultPage<MutationRow>> dataConsumer,
                                final RestErrorHandler errorHandler) {
                fetchRows(range, dataConsumer, errorHandler);
            }
        };
        // Sizes the expander column to the depth on show, which is what keeps the indent from
        // taking a fixed slice of the width whether anything is open or not.
        dataProvider.setTreeRowHandler(new TreeRowHandler<>(treeAction, dataGrid, expanderColumn));
        dataProvider.addDataDisplay(dataGrid);
    }

    /**
     * The trace stores this pathway has learnt from, by position. A row names its store by position
     * in this list rather than carrying a uuid of its own, and a row learnt from a store that has
     * since been pointed elsewhere still names the one it came from.
     */
    public void setSources(final List<String> sources) {
        this.sources = NullSafe.list(sources);
    }

    @Override
    protected void onBind() {
        super.onBind();
        registerHandler(filterButton.addClickHandler(e -> setFilter(Filter.OFF)));
        registerHandler(expandAllButton.addClickHandler(event -> openAll(true)));
        registerHandler(collapseAllButton.addClickHandler(event -> openAll(false)));

        // The bar holding whatever row is being looked at, picked out so the two read together: the
        // row says which trace, the bar says where in the model's life it landed. The change event
        // rather than the selection event, because the selection is also cleared without telling
        // anyone, and only this one is raised either way.
        registerHandler(selectionModel.addSelectionChangeHandler(e ->
                histogram.setSelectedTime(selectedMs())));
    }

    /**
     * Lists the changes made to one pathway over a range.
     *
     * <p>Asked again for the same pathway and range, the open sets, the filter and the row being
     * looked at are kept. Over a different range the row is kept but the filter is not. A different
     * pathway keeps nothing.
     *
     * @param docRef    the pathways document the pathway belongs to.
     * @param name      the pathway.
     * @param timeRange the range of changes to list, or null for all of them.
     * @param placed    run once the row being looked at is settled: straight away where none is,
     *                  otherwise once the reply shows whether the new list still holds it, or the
     *                  request fails.
     */
    public void read(final DocRef docRef, final String name, final TimeRange timeRange, final Runnable placed) {
        timing("mutation read entry");
        final boolean samePathway = Objects.equals(this.docRef, docRef) && Objects.equals(this.name, name);
        final boolean sameRange = samePathway && Objects.equals(this.timeRange, timeRange);
        this.docRef = docRef;
        this.name = name;
        this.timeRange = timeRange;
        upTo = null;

        if (!samePathway) {
            selectionModel.clear(false);
            clearSets();
            dataGrid.setRowCount(0, true);
        }
        final MutationRow kept = selectionModel.getSelected();
        if (!sameRange) {
            filter = Filter.OFF;
            showFilterState();
            treeAction.setAll(false);
            if (kept != null && !kept.isParent()) {
                treeAction.setOpen(kept.getSet(), true);
            }
        }

        placing = true;
        this.placed = placed;
        timing("fetchAround start");
        fetchAround(kept, () -> {
        });
        timing("fetchAround end");
        if (kept == null) {
            timing("mutation runPlaced start");
            runPlaced();
            timing("mutation runPlaced end");
        }
    }

    private static void timing(final String label) {
        Console.info("T " + Math.round(now()) + " " + label);
    }

    private static native double now() /*-{
        return $wnd.performance.now();
    }-*/;

    // Run from the last window reply after a read, since a toggle or filter change can replace its request.
    private void place() {
        placing = false;
        final MutationRow selected = selectionModel.getSelected();
        final MutationRow line = selected == null
                ? null
                : lineOf(selected);
        if (selected != null && line == null) {
            selectionModel.clear(false);
        }
        if (!showPage(line == null
                ? 0L
                : line.getSet().getRow())) {
            dataProvider.refresh();
        }
        runPlaced();
    }

    private void runPlaced() {
        final Runnable run = placed;
        placed = null;
        if (run != null) {
            run.run();
        }
    }

    private void clearSets() {
        window = List.of();
        windowStart = 0;
        setTotal = 0;
        histogram.setBars(List.of());
        updateButtons();
    }

    private void fetchRows(final Range range,
                           final Consumer<ResultPage<MutationRow>> dataConsumer,
                           final RestErrorHandler errorHandler) {
        if (docRef == null) {
            dataConsumer.accept(ResultPage.empty());
            return;
        }
        final FindChangeRowsRequest request = new FindChangeRowsRequest(docRef, name, timeRange, node(), upTo,
                treeAction.isOpenAll(), treeAction.getOpenSets(), treeAction.getOpenDays(),
                CriteriaUtil.createPageRequest(range));
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.findChangeRows(request))
                .onSuccess(page -> {
                    if (!Objects.equals(request.getPathwaysDocRef(), docRef)
                        || !Objects.equals(request.getPathwayName(), name)) {
                        dataConsumer.accept(ResultPage.empty());
                        return;
                    }
                    final long total = NullSafe.getOrElse(page.getPageResponse().getTotal(), value -> value, 0L);
                    if (page.isEmpty() && range.getStart() > 0 && total > 0
                        && range.equals(dataGrid.getVisibleRange())) {
                        // Only if not paged since; turned before handing on, so the provider drops the empty page.
                        showPage(total - 1);
                    }
                    final List<MutationRow> rows = new ArrayList<>(page.size());
                    for (final ChangeRow row : page.getValues()) {
                        rows.add(MutationRow.of(row, treeAction.isOpen(row.getSet())));
                    }
                    dataConsumer.accept(new ResultPage<>(rows, page.getPageResponse()));
                })
                .onFailure(errorHandler)
                .taskMonitorFactory(pagerView)
                .exec();
    }

    private void fetchAround(final MutationRow row, final Runnable then) {
        final ChangeSet set = NullSafe.get(row, MutationRow::getSet);
        if (set == null) {
            fetchSets(null, null, then);
        } else if (set.getKind() == ChangeSet.Kind.DAY) {
            fetchSets(null, set.getTime().toEpochMillis(), then);
        } else {
            fetchSets(set.getFirstSequence(), null, then);
        }
    }

    private void fetchSets(final Long aroundSet, final Long aroundTime, final Runnable then) {
        if (docRef == null) {
            return;
        }
        final int asked = ++setsAsked;
        fetchingSets = true;
        final FindChangeSetsRequest request = new FindChangeSetsRequest(docRef, name, timeRange, node(), upTo,
                treeAction.isOpenAll(), treeAction.getOpenSets(), treeAction.getOpenDays(),
                aroundSet, aroundTime, SETS_AROUND, SETS_AROUND);
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.findChangeSets(request))
                .onSuccess(page -> {
                    if (asked == setsAsked) {
                        fetchingSets = false;
                        showSets(page);
                        if (placing) {
                            place();
                        }
                        then.run();
                    }
                })
                .onFailure(new DefaultErrorHandler(this, () -> {
                    if (asked == setsAsked) {
                        fetchingSets = false;
                        if (placing) {
                            placing = false;
                            clearSets();
                            dataProvider.refresh();
                            runPlaced();
                        }
                    }
                }))
                .taskMonitorFactory(pagerView)
                .exec();
    }

    private void showSets(final ChangeSetPage page) {
        upTo = page.getUpTo();
        final List<MutationRow> lines = new ArrayList<>(page.size());
        for (final ChangeSet set : page.getValues()) {
            lines.add(MutationRow.of(new ChangeRow(set, null), treeAction.isOpen(set)));
        }
        window = lines;
        windowStart = page.getPageResponse().getOffset();
        setTotal = NullSafe.getOrElse(page.getPageResponse().getTotal(), total -> total, 0L);
        histogram.setBars(NullSafe.list(page.getBars()));
        histogram.setSelectedTime(selectedMs());
        updateButtons();
    }

    private MutationRow lineOf(final MutationRow row) {
        for (final MutationRow line : window) {
            if (line.sameSet(row)) {
                return line;
            }
        }
        return null;
    }

    private boolean showPage(final long row) {
        final Range range = dataGrid.getVisibleRange();
        final int length = range.getLength();
        final int start = (int) (row / length) * length;
        if (start == range.getStart()) {
            return false;
        }
        dataGrid.setVisibleRange(start, length);
        return true;
    }

    // The window as well as the rows, because opening or filtering moves every set's row number.
    private void reload() {
        fetchAround(selectionModel.getSelected(), () -> {
        });
        dataProvider.refresh();
    }

    private void openAll(final boolean open) {
        treeAction.setAll(open);
        reload();
    }

    private void updateButtons() {
        final boolean any = setTotal > 0;
        final boolean exceptions = treeAction.hasExceptions();
        expandAllButton.setEnabled(any && (!treeAction.isOpenAll() || exceptions));
        collapseAllButton.setEnabled(any && (treeAction.isOpenAll() || exceptions));
    }

    // A drag reports every pixel it crosses, so a fetch already under way is waited for.
    private void selectNearest(final Long ms) {
        if (ms == null || window.isEmpty() || fetchingSets) {
            return;
        }
        if (outsideWindow(ms)) {
            fetchSets(null, ms, () -> pickNearest(ms));
        } else {
            pickNearest(ms);
        }
    }

    private boolean outsideWindow(final long ms) {
        return (ms > millis(window.get(0)) && windowStart > 0)
               || (ms < millis(window.get(window.size() - 1)) && windowStart + window.size() < setTotal);
    }

    private void pickNearest(final long ms) {
        if (window.isEmpty()) {
            return;
        }
        if (windowStart == 0 && ms > millis(window.get(0))) {
            if (selectionModel.getSelected() != null) {
                releaseKeyboard();
                selectionModel.clear();
            }
            return;
        }
        MutationRow nearest = window.get(0);
        for (final MutationRow line : window) {
            if (Math.abs(millis(line) - ms) < Math.abs(millis(nearest) - ms)) {
                nearest = line;
            }
        }
        // Only where it has moved, so a drag that stays over one set does not redraw it over and over.
        if (!nearest.equals(selectionModel.getSelected())) {
            select(nearest);
        }
    }

    private static long millis(final MutationRow row) {
        return NullSafe.getOrElse(row.getTime(), NanoTime::toEpochMillis, 0L);
    }

    private Long selectedMs() {
        return NullSafe.get(getSelectedTime(), NanoTime::toEpochMillis);
    }

    /**
     * The row being looked at. Held onto by the view around this one so it knows when to redraw.
     */
    public MultiSelectionModelImpl<MutationRow> getSelectionModel() {
        return selectionModel;
    }

    /**
     * Moves the selection on to the next set forward in time, so the model can be watched changing
     * one step at a time. Starts at the oldest where nothing is selected yet.
     *
     * <p>A stop is a set, never one of the rows beneath it: one trace is one thing that happened to
     * the model, and a day is one model, the whole of that day folded.
     *
     * @return whether there was another stop to move on to, or one is still being fetched.
     */
    public boolean selectNextStop() {
        if (fetchingSets) {
            return true;
        }
        final MutationRow selected = selectionModel.getSelected();
        if (selected == null) {
            if (setTotal == 0) {
                return false;
            }
            if (windowStart + window.size() >= setTotal) {
                select(window.get(window.size() - 1));
            } else {
                fetchSets(null, 0L, () -> {
                    if (!window.isEmpty()) {
                        select(window.get(window.size() - 1));
                    }
                });
            }
            return true;
        }
        if (lineOf(selected) == null) {
            if (windowStart == 0 && nextAfter(selected) == null) {
                return false;
            }
            // By time, which also centres on a set the filter has taken out of the list.
            fetchSets(null, selected.getSet().getTime().toEpochMillis(), () -> {
                if (selected.equals(selectionModel.getSelected())) {
                    stepFrom(selected);
                }
            });
            return true;
        }
        return stepFrom(selected);
    }

    private boolean stepFrom(final MutationRow selected) {
        final MutationRow next = nextAfter(selected);
        if (next != null) {
            select(next);
            return true;
        }
        if (windowStart == 0) {
            return false;
        }
        fetchAround(selected, () -> {
        });
        return true;
    }

    private MutationRow nextAfter(final MutationRow row) {
        for (int i = window.size() - 1; i >= 0; i--) {
            if (newer(window.get(i).getSet(), row.getSet())) {
                return window.get(i);
            }
        }
        return null;
    }

    // Every change set is newer than every day, because a day is only listed before the model existed.
    private static boolean newer(final ChangeSet a, final ChangeSet b) {
        if (a.getKind() != b.getKind()) {
            return a.getKind() == ChangeSet.Kind.CHANGES;
        }
        return a.getKind() == ChangeSet.Kind.CHANGES
                ? a.getFirstSequence() > b.getFirstSequence()
                : a.getDay() > b.getDay();
    }

    private void select(final MutationRow line) {
        releaseKeyboard();
        selectionModel.setSelected(line);
        showPage(line.getSet().getRow());
        final int at = window.indexOf(line);
        if (!fetchingSets && at >= 0
            && ((at < SETS_MARGIN && windowStart > 0)
                || (window.size() - 1 - at < SETS_MARGIN && windowStart + window.size() < setTotal))) {
            fetchAround(line, () -> {
            });
        }
    }

    // Clicking a row focuses it so the table can then be worked by keyboard, and the browser draws
    // its own ring around whatever has focus. A selection made from the plot or the step buttons is
    // not the reader working the table, so the focus is given up rather than left on a row the
    // selection has moved off — which shows as a ring flickering from row to row. Clicking a row
    // takes it back.
    private void releaseKeyboard() {
        final Element focused = activeElement(Document.get());
        if (focused != null && dataGrid.getElement().isOrHasChild(focused)) {
            focused.blur();
        }
    }

    // Which element has focus. Not on Document in this version of GWT, and the one helper that has it
    // is not visible outside its own package.
    private static native Element activeElement(Document doc) /*-{
        return doc.activeElement;
    }-*/;

    /**
     * When the selected row happened, or null where nothing is selected. What the model is being
     * shown as at.
     */
    public NanoTime getSelectedTime() {
        return NullSafe.get(selectionModel.getSelected(), MutationRow::getTime);
    }

    /**
     * The point in the history being looked at, or null where there is none. A set answers with the
     * last change it made, so selecting one shows the model as that set left it. A day answers with
     * none, because the days described this way came before the model did.
     */
    public Long getSelectedSequence() {
        final MutationRow selected = selectionModel.getSelected();
        return selected == null || selected.getSequence() == MutationRow.NO_SEQUENCE
                ? null
                : selected.getSequence();
    }

    /**
     * Which changes the table is showing: all of them, or only those made to the node picked out on
     * the drawing. There is no counterpart to the paths table's "avoiding" filter, because a change
     * is made to one node and the changes that were not made to it are not about it at all.
     */
    public enum Filter {
        OFF,
        SELECTED_NODE
    }

    /**
     * The node picked out on the drawing, which is what the filter works from.
     *
     * <p>Moving to another node takes the filter off rather than quietly aiming it somewhere else. A
     * filter that re-aimed itself would change what the table was showing while the reader was reading
     * it, and leave them no way of telling which node it had settled on.
     */
    public void setSelectedNode(final PathNode node) {
        final String uuid = NullSafe.get(node, PathNode::getUuid);
        if (!Objects.equals(uuid, selectedNode)) {
            selectedNode = uuid;
            if (filter != Filter.OFF) {
                setFilter(Filter.OFF);
            }
        }
    }

    /**
     * Narrows the table and the plot over it, or stops narrowing them. Asked for from the drawing as
     * well as from the button beside the table, so the button is brought into line with whatever was
     * asked.
     */
    public void setFilter(final Filter filter) {
        final String was = node();
        this.filter = filter;
        showFilterState();
        if (!Objects.equals(was, node())) {
            reload();
        }
    }

    private void showFilterState() {
        final boolean on = node() != null;
        filterButton.setState(on);
        filterButton.setEnabled(on);
        filterButton.setTitle(on
                ? FILTER_ON_TITLE
                : FILTER_OFF_TITLE);
    }

    // The node the table is narrowed to, or null where it is not. A filter with nothing picked out
    // narrows nothing.
    private String node() {
        return filter == Filter.SELECTED_NODE
                ? selectedNode
                : null;
    }

    /**
     * What right clicking a row's node offers, given the row. Supplied from outside because what it
     * offers acts on the drawing and the model, which this table knows nothing of.
     */
    public void setNodeMenu(final Function<MutationRow, List<Item>> nodeMenu) {
        this.nodeMenu = nodeMenu;
    }

    /**
     * What right clicking a change's constraint offers, given the row the change is on.
     */
    public void setConstraintMenu(final Function<MutationRow, List<Item>> constraintMenu) {
        this.constraintMenu = constraintMenu;
    }

    public Filter getFilter() {
        return filter;
    }

    // Right clicking the trace offers to go there — nothing, where no traces store feeds this pathway
    // or the row names one the pathway no longer holds.
    private List<Item> traceItems(final MutationRow row) {
        final int source = row.getSet().getSource();
        final String tracesDoc = source < 0 || source >= sources.size()
                ? null
                : sources.get(source);
        return traceNavigation.getMenuItems(this, tracesDoc, row.getTraceId(),
                NullSafe.get(row.getSet().getTraceTime(), NanoTime::toEpochMillis));
    }

    private List<Item> nodeItems(final MutationRow row) {
        return row.isParent() || NullSafe.isEmptyCollection(row.getRow().getNodePath())
                ? List.of()
                : nodeMenu.apply(row);
    }

    // Only a change offers anything; a day comparison shows its constraint but offers nothing.
    private List<Item> constraintItems(final MutationRow row) {
        return row.getMutation() == null
                ? List.of()
                : constraintMenu.apply(row);
    }

    private void addColumns() {
        addExpanderColumn();

        // Both times, named, because they are not the same question and the list runs on one of them
        // while a reader is usually asking about the other. Applied is when Stroom learnt the change,
        // and is the order of the list, the clock the plot above it runs on, and what a picked range
        // selects, because it is the only order the model can be wound back along. Trace time is when
        // the trace itself ran. A trace loaded long after it ran therefore sits at the top of the list
        // with an old trace time, which is correct and is the point of the feature.
        final Column<MutationRow, String> timeColumn = DataGridUtil
                .textColumnBuilder((MutationRow row) -> NullSafe.get(row.getTime(),
                        value -> dateTimeFormatter.format(value.toEpochMillis())))
                .build();
        // Marked as the order the list is in. Not a sortable column: the only order that means
        // anything here is the one the changes were made in, so the mark says how the rows are
        // arranged rather than offering to rearrange them.
        dataGrid.addResizableColumn(timeColumn, sortedHeader(PathwayMutation.FIELD_TIME),
                ColumnSizeConstants.DATE_COL);
        dataGrid.addResizableColumn(DataGridUtil
                        .textColumnBuilder((MutationRow row) -> NullSafe.get(row.getRanAt(),
                                value -> dateTimeFormatter.format(value.toEpochMillis())))
                        .build(),
                PathwayMutation.FIELD_TRACE_TIME,
                ColumnSizeConstants.DATE_COL);

        // What the change belonged to comes before what it was: the list is grouped by trace, so the
        // trace is what a row is found by. Kept on the changes as well as on the trace they sit under,
        // so a row still says which trace made it when the list is copied out of the grid.
        addMenuColumn(PathwayMutation.FIELD_TRACE_ID, MutationRow::getTraceId, this::traceItems, TRACE_ID_COL);
        addColumn(PathwayMutation.FIELD_SPAN_ID,
                row -> ofRow(row, HistoryRow::getSpanId),
                SPAN_ID_COL);

        addMenuColumn(PathwayMutation.FIELD_PATH,
                row -> ofRow(row, value -> value.getNodePath() == null
                        ? null
                        : String.join(" / ", value.getNodePath())),
                this::nodeItems,
                400);
        addMenuColumn(PathwayMutation.FIELD_CONSTRAINT,
                row -> ofRow(row, HistoryRow::getConstraint),
                this::constraintItems,
                ColumnSizeConstants.MEDIUM_COL);
        addColumn(PathwayMutation.FIELD_TYPE,
                row -> ofRow(row, HistoryRow::getTypeDisplayValue),
                CHANGE_COL);
        addColumn(PathwayMutation.FIELD_OLD_VALUE,
                row -> ofRow(row, value -> text(value, value.getOldValue(), false)),
                ColumnSizeConstants.MEDIUM_COL);
        addColumn(PathwayMutation.FIELD_NEW_VALUE,
                row -> ofRow(row, value -> text(value, value.getNewValue(), true)),
                ColumnSizeConstants.MEDIUM_COL);
    }

    // A column heading that says the rows are ordered by it, newest first. The grid's own icon, so it
    // reads as the same thing it means everywhere else, but written here rather than taken from the
    // grid's sorting, which draws its mark only on a heading it will also let the reader click. None
    // of the classes it would use come with it either: they carry a pointer cursor and an underline
    // on hover, which would offer a click there is nothing behind.
    private static Header<SafeHtml> sortedHeader(final String name) {
        final HtmlBuilder hb = new HtmlBuilder();
        hb.div(outer -> {
            outer.span(span -> span.append(name));
            // The same classes a sortable heading gives it, so it comes out at the same size there
            // and here rather than at a size of its own.
            outer.append(SvgImageUtil.toSafeHtml(SvgImage.FIELDS_SORT_DESCENDING, "svgIcon"));
        }, Attribute.className("pathway-sorted-header"), Attribute.title(SortIcon.SORT_DESCENDING));
        return new SafeHtmlHeader(hb.toSafeHtml());
    }

    private void addExpanderColumn() {
        expanderColumn = new Column<MutationRow, Expander>(new ExpanderCell()) {
            @Override
            public Expander getValue(final MutationRow row) {
                return row.getExpander();
            }
        };
        expanderColumn.setFieldUpdater((index, row, value) -> {
            treeAction.setOpen(row.getSet(), !value.isExpanded());
            reload();
        });
        dataGrid.addColumn(expanderColumn, "");
    }

    // The columns below the set describe one change, so a set leaves them empty rather than
    // repeating itself across a row that stands for many.
    private static String ofRow(final MutationRow row,
                                final Function<HistoryRow, String> value) {
        return row.isParent()
                ? ""
                : value.apply(row.getRow());
    }

    private void addColumn(final String name,
                           final Function<MutationRow, String> value,
                           final int width) {
        dataGrid.addResizableColumn(DataGridUtil.textColumnBuilder(value).build(), name, width);
    }

    private void addMenuColumn(final String name,
                               final Function<MutationRow, String> text,
                               final Function<MutationRow, List<Item>> menu,
                               final int width) {
        final Column<MutationRow, MutationRow> column = new Column<MutationRow, MutationRow>(
                new HasContextMenusCell<MutationRow>((context, row) -> menu.apply(row)) {
                    @Override
                    public void render(final Context context,
                                       final MutationRow row,
                                       final SafeHtmlBuilder sb) {
                        final String value = row == null
                                ? null
                                : text.apply(row);
                        if (value != null) {
                            sb.append(SafeHtmlUtils.fromString(value));
                        }
                    }
                }) {
            @Override
            public MutationRow getValue(final MutationRow row) {
                return row;
            }
        };
        dataGrid.addResizableColumn(column, name, width);
    }

    // A trace carries one value, so it can only push out one end of a range. Showing the whole range
    // reads as though the end that stayed put had moved as well. Where the constraint held a single
    // value before, that value was itself the end that moved, so it is shown as it stands.
    private static String text(final HistoryRow row, final ConstraintValue value, final boolean after) {
        // Only a change says which end of a range it moved, so only a change shows that end on its
        // own. A difference is two days compared and says what the whole bound was either side.
        final PathwayMutation mutation = row instanceof final PathwayMutation change
                ? change
                : null;
        if (mutation == null) {
            return NullSafe.toString(value);
        }
        return textOfChange(mutation, value, after);
    }

    // A change to the optional flag holds the same value either side, so the flag before or after is
    // shown beside it.
    private static String textOfChange(final PathwayMutation mutation,
                                       final ConstraintValue value,
                                       final boolean after) {
        if (MutationType.CONSTRAINT_OPTIONAL_EDITED.equals(mutation.getType())) {
            final boolean optional = after
                    ? mutation.isOptional()
                    : !mutation.isOptional();
            return NullSafe.toString(value) + (optional
                    ? ", optional"
                    : ", required");
        }
        if (value instanceof AbstractRange) {
            final AbstractRange<?> range = (AbstractRange<?>) value;
            final Object end;
            if (MutationType.CONSTRAINT_MIN_EXPANDED.equals(mutation.getType())) {
                end = range.getMin();
            } else if (MutationType.CONSTRAINT_MAX_EXPANDED.equals(mutation.getType())) {
                end = range.getMax();
            } else {
                end = null;
            }
            if (end != null) {
                return end.toString();
            }
        }
        return value == null
                ? ""
                : value.toString();
    }

}
