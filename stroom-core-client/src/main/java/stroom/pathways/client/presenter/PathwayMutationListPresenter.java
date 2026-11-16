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

import stroom.config.global.client.presenter.ListDataProvider;
import stroom.data.client.presenter.ColumnSizeConstants;
import stroom.data.client.presenter.HasContextMenusCell;
import stroom.data.grid.client.MyDataGrid;
import stroom.data.grid.client.PagerView;
import stroom.entity.client.presenter.TreeRowHandler;
import stroom.pathways.shared.TraceHistogram;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.AbstractRange;
import stroom.pathways.shared.pathway.ConstraintValue;
import stroom.pathways.shared.pathway.DeniedLock;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.preferences.client.DateTimeFormatter;
import stroom.svg.client.SvgPresets;
import stroom.svg.shared.SvgImage;
import stroom.util.client.DataGridUtil;
import stroom.util.shared.Expander;
import stroom.util.shared.NullSafe;
import stroom.widget.button.client.ButtonView;
import stroom.widget.button.client.InlineSvgToggleButton;
import stroom.widget.util.client.MultiSelectionModelImpl;

import com.google.gwt.dom.client.Document;
import com.google.gwt.dom.client.Element;
import com.google.gwt.user.cellview.client.Column;
import com.google.gwt.user.cellview.client.RowStyles;
import com.google.gwt.user.client.ui.InsertPanel;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;
import com.gwtplatform.mvp.client.MyPresenterWidget;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * What each trace changed in the learnt model, newest first.
 *
 * <p>The model shows what a pathway ended up as; this shows how it got there — which trace taught it
 * what, and what each constraint held before it moved.
 */
public class PathwayMutationListPresenter extends MyPresenterWidget<PagerView> {

    // An OpenTelemetry id is a fixed length — 16 bytes for a trace and 8 for a span, written as hex —
    // so these columns are given a width that holds one rather than being measured against the rows.
    // A span id shows only on a change, and every trace starts closed, so measuring would find nothing
    // there to measure. The change names come from a closed set, the longest being "Constraint
    // Optional".
    private static final int TRACE_ID_COL = 270;
    private static final int SPAN_ID_COL = 150;
    private static final int CHANGE_COL = 170;
    // The lock names come from a closed set, the longest being "Constraint Discovery".
    private static final int LOCK_COL = 160;
    // Enough bars to show where the model was busy without any of them being too thin to see.
    private static final int BUCKETS = 60;

    private final PagerView pagerView;
    private final DateTimeFormatter dateTimeFormatter;
    private final TraceNavigation traceNavigation;
    private final MyDataGrid<MutationRow> dataGrid;
    private final MultiSelectionModelImpl<MutationRow> selectionModel;

    private final ListDataProvider<MutationRow> dataProvider;
    private final MutationTreeAction treeAction = new MutationTreeAction();
    private Column<MutationRow, String> timeColumn;
    private Column<MutationRow, Expander> expanderColumn;
    // The whole history, which the rows are built from every time the list is drawn. Held apart from
    // the rows because a trace opening or closing changes the rows and not the history.
    private List<PathwayMutation> mutations = new ArrayList<>();
    // What this model refused to learn, shown beside what it did, tinted so the two are told apart. Held
    // the same way as the mutations: the whole lot, rebuilt into rows every time the list is drawn.
    private List<PathwayViolation> violations = new ArrayList<>();
    // Which kinds of change the list shows, toggled from the toolbar. Both on to begin with, so opening
    // a pathway shows everything that happened to it, applied or refused.
    private boolean showMutations = true;
    private boolean showViolations = true;
    // Where the traces that taught this model are kept, or null where nothing keeps them.
    private List<String> sources = List.of();
    // What the button says when there is a filter to take off. It says nothing else, because it is
    // only there when there is something to undo — the filtering itself is asked for on the drawing,
    // over the node it is about.
    private static final String FILTER_ON_TITLE = "Show every change";
    private static final String FILTER_OFF_TITLE = "Right click a node on the drawing to filter";

    private final InlineSvgToggleButton filterButton;
    private final InlineSvgToggleButton mutationsButton;
    private final InlineSvgToggleButton violationsButton;
    private final ButtonView expandAllButton;
    private Filter filter = Filter.OFF;
    // The node picked out on the drawing, by uuid, or null where none is.
    private String selectedNode;
    private final ButtonView collapseAllButton;
    // The same strip the traces list puts over its rows, here over the changes. Built from the history
    // already in hand rather than asked for, so it costs nothing to keep beside them.
    private final HistogramWidget histogram;

    @Inject
    public PathwayMutationListPresenter(final EventBus eventBus,
                                        final PagerView view,
                                        final DateTimeFormatter dateTimeFormatter,
                                        final TraceNavigation traceNavigation) {
        super(eventBus, view);
        this.pagerView = view;
        this.dateTimeFormatter = dateTimeFormatter;
        this.traceNavigation = traceNavigation;

        dataGrid = new MyDataGrid<>(this);
        selectionModel = dataGrid.addDefaultSelectionModel(true);
        pagerView.setDataWidget(dataGrid);

        // Held here rather than fetched a page at a time: the view around this one already has the
        // whole history so it can wind the model back without asking the server, and this pages
        // through that same copy so the two cannot disagree.
        dataProvider = new ListDataProvider<>();
        dataProvider.addDataDisplay(dataGrid);

        // Narrows the table to the changes made to the node being looked at. On this toolbar rather
        // than on the drawing because it is this table it changes, and the node it works from is
        // picked out on the drawing either way.
        filterButton = new InlineSvgToggleButton();
        filterButton.setSvg(SvgImage.FILTER);
        filterButton.setTitle(FILTER_OFF_TITLE);
        // Off and out of reach until there is a filter on. Narrowing is asked for from the drawing,
        // where the node being narrowed to is the one under the pointer; all this does is undo it,
        // which is nothing to offer while nothing has been done.
        filterButton.setEnabled(false);
        pagerView.addButton(filterButton);

        // What the list shows, each kind on its own switch, so a reader can look at only the changes a
        // model made, only the ones it refused, or both. Both on to begin with.
        mutationsButton = new InlineSvgToggleButton();
        mutationsButton.setSvg(SvgImage.HISTORY);
        mutationsButton.setTitle("Show applied changes");
        mutationsButton.setState(true);
        pagerView.addButton(mutationsButton);

        violationsButton = new InlineSvgToggleButton();
        violationsButton.setSvg(SvgImage.ERROR);
        violationsButton.setTitle("Show refused changes");
        violationsButton.setState(true);
        pagerView.addButton(violationsButton);

        expandAllButton = pagerView.addButton(SvgPresets.EXPAND_ALL);
        collapseAllButton = pagerView.addButton(SvgPresets.COLLAPSE_ALL);

        histogram = new HistogramWidget(dateTimeFormatter);
        histogram.setEmptyText("Nothing has changed this model yet");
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
        // A refused change is tinted red so it reads apart from the ones that took. A trace row carries a
        // fainter tint saying what is under it: red where it was refused anything, blue where everything
        // it did took.
        dataGrid.setRowStyles((row, index) -> {
            if (row == null) {
                return "";
            }
            if (row.isViolation()) {
                return "change-row--violation";
            }
            if (row.isTrace()) {
                if (row.traceHasViolations() && row.traceHasMutations()) {
                    return "change-row--trace-mixed";
                }
                return row.traceHasViolations()
                        ? "change-row--trace-violation"
                        : "change-row--trace-mutation";
            }
            // A change that took: the mutation event rows.
            return "change-row--mutation";
        });
        // Sizes the expander column to the depth on show, which is what keeps the indent from
        // taking a fixed slice of the width whether anything is open or not.
        dataProvider.setTreeRowHandler(new TreeRowHandler<>(treeAction, dataGrid, expanderColumn));
    }

    // The traces that taught the model something, counted into equal slices of the time they cover.
    // Traces rather than changes: one trace can move a dozen constraints at once, and counting those
    // would say the model was busy when all that happened was one trace arriving with a lot in it.
    // The same thing the rows say, which open as one row per trace.
    //
    // Worked out here rather than asked for, because the whole history is already held for the model
    // to be wound back through it.
    private void updateHistogram() {
        // The window covers both what the model took and what it refused, so a bar for one kind does not
        // fall outside the panel the other drew. Only what the table is showing, and only the kinds the
        // toggles leave on.
        long from = Long.MAX_VALUE;
        long to = Long.MIN_VALUE;
        if (showMutations) {
            for (final PathwayMutation mutation : mutations) {
                final NanoTime time = mutation.getTime();
                if (time != null && shown(mutation)) {
                    from = Math.min(from, time.toEpochMillis());
                    to = Math.max(to, time.toEpochMillis());
                }
            }
        }
        if (showViolations) {
            for (final PathwayViolation violation : violations) {
                final NanoTime time = violation.getTime();
                if (time != null && shown(violation)) {
                    from = Math.min(from, time.toEpochMillis());
                    to = Math.max(to, time.toEpochMillis());
                }
            }
        }
        if (from > to) {
            histogram.setData(new TraceHistogram(false, 0, 0, 0, 0, Collections.emptyList(), false), null);
            return;
        }

        // Up to now rather than up to the last change, so a model nothing has taught for an hour reads
        // as an hour of quiet rather than as one that was busy right to the edge of the panel. How long
        // ago a model last moved is the thing worth seeing here, and ending at its last change is the
        // one way of drawing it that cannot show that at all.
        //
        // Still the later of the two, because a change made on another node can carry a clock a little
        // ahead of this one and a panel that ended before its own last bar would be worse than one that
        // ends a moment early.
        to = Math.max(to, System.currentTimeMillis());

        // Always the same number of slices, however little time the history covers. Fitting the
        // slices to the history instead would leave a model taught by a single trace with one slice,
        // drawn as a bar across the whole panel — which reads as a model changing steadily throughout
        // when what happened was one change at one moment. Sixty slices put that change where it
        // belongs: one bar at the left and the rest of the panel empty.
        //
        // Rounded up, so the slices between them cover at least the whole history and the last change
        // falls inside the last of them rather than past it. The range given back is the slices rather
        // than the history, so the labels along the bottom say what the bars actually show.
        final long span = Math.max(1L, (to - from) + 1);
        final long width = Math.max(1L, ((span + BUCKETS) - 1) / BUCKETS);

        // One bar unit per trace rather than per change, so a trace that moved a dozen constraints and a
        // trace that moved one stand the same height. The two kinds are counted the same way and apart,
        // so a trace that both changed the model and was refused something stands in each.
        final List<Long> mutationCounts = new ArrayList<>(Collections.nCopies(BUCKETS, 0L));
        if (showMutations) {
            final Set<String> counted = new HashSet<>();
            for (final PathwayMutation mutation : mutations) {
                final NanoTime time = mutation.getTime();
                if (time != null && shown(mutation) && counted.add(MutationRow.groupOf(mutation))) {
                    final int at = (int) Math.min(BUCKETS - 1, (time.toEpochMillis() - from) / width);
                    mutationCounts.set(at, mutationCounts.get(at) + 1);
                }
            }
        }

        List<Long> violationCounts = null;
        if (showViolations) {
            violationCounts = new ArrayList<>(Collections.nCopies(BUCKETS, 0L));
            final Set<String> counted = new HashSet<>();
            for (final PathwayViolation violation : violations) {
                final NanoTime time = violation.getTime();
                if (time != null && shown(violation) && counted.add(MutationRow.groupOf(violation))) {
                    final int at = (int) Math.min(BUCKETS - 1, (time.toEpochMillis() - from) / width);
                    violationCounts.set(at, violationCounts.get(at) + 1);
                }
            }
        }

        // Not drillable: narrowing the window is the traces list's answer to a crowded bar, and there
        // is no window here to narrow — this is the whole history, however long it took. The refused
        // changes ride on top of the ones that took as a second, stacked series.
        final TraceHistogram base = new TraceHistogram(true, from, from + (width * BUCKETS) - 1, width, 0,
                mutationCounts, false);
        histogram.setData(base, violationCounts);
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
        registerHandler(filterButton.addClickHandler(e -> {
            // Only reachable while something is filtered, so the only thing it can mean is stop.
            setFilter(Filter.OFF);
        }));
        registerHandler(mutationsButton.addClickHandler(e -> {
            showMutations = mutationsButton.getState();
            order();
            updateHistogram();
        }));
        registerHandler(violationsButton.addClickHandler(e -> {
            showViolations = violationsButton.getState();
            order();
            updateHistogram();
        }));
        registerHandler(expandAllButton.addClickHandler(event -> {
            treeAction.expandAll(groups());
            order();
        }));
        registerHandler(collapseAllButton.addClickHandler(event -> {
            treeAction.collapseAll();
            order();
        }));

        // The bar holding whatever row is being looked at, picked out so the two read together: the
        // row says which trace, the bar says where in the model's life it landed. A change opened
        // under a trace falls in the same bar as the trace itself, which is what it should do.
        // The change event rather than the selection event, because the two tabs clear each other's
        // tables without telling anyone — the switch draws the model itself rather than being the
        // third of three to ask for it — and only this one is raised either way. A line left standing
        // after the table under it emptied would be pointing at a row that is no longer picked.
        registerHandler(selectionModel.addSelectionChangeHandler(e ->
                histogram.setSelectedTime(selectedMs())));

        // Double clicking a trace opens or closes it, so the whole row works the way its expander arrow
        // does rather than only the arrow itself. A change row answers a double click elsewhere — it
        // jumps to its node — so only a trace is toggled here.
        registerHandler(selectionModel.addSelectionHandler(e -> {
            final MutationRow row = selectionModel.getSelected();
            if (e.getSelectionType().isDoubleSelect() && row != null && row.isTrace()) {
                treeAction.setExpanded(row.getGroup(), !treeAction.isExpanded(row.getGroup()));
                order();
            }
        }));
    }

    // The trace nearest the moment scrubbed to. Nearest rather than the one before it, so dragging to
    // the far left lands on the first trace rather than on nothing.
    private void selectNearest(final Long ms) {
        if (ms == null) {
            return;
        }
        MutationRow nearest = null;
        long best = Long.MAX_VALUE;
        long latest = Long.MIN_VALUE;
        for (final MutationRow row : dataProvider.getList()) {
            if (row.isTrace() && row.getTime() != null) {
                final long at = row.getTime().toEpochMillis();
                latest = Math.max(latest, at);
                final long away = Math.abs(at - ms);
                if (away < best) {
                    best = away;
                    nearest = row;
                }
            }
        }

        // The plot runs to now, and the stretch past the last change is time in which nothing happened
        // to the model. There is no change to be looking at there, so nothing is picked and the model
        // is shown as it stands — which is what the tab opens on. Holding the last change instead would
        // say the reader was looking at a moment they had dragged well past.
        if (ms > latest) {
            if (selectionModel.getSelected() != null) {
                releaseKeyboard();
                selectionModel.clear();
            }
            return;
        }
        // Only where it has moved. A drag reports every pixel it crosses, and each of those lands on
        // the same trace many times over — telling the view around this one each time would wind the
        // model back to where it already is, over and over, while the reader is still dragging.
        if (nearest != null && !Objects.equals(nearest, selectionModel.getSelected())) {
            releaseKeyboard();
            selectionModel.setSelected(nearest);
        }
    }

    private Long selectedMs() {
        final NanoTime time = NullSafe.get(selectionModel.getSelected(), MutationRow::getTime);
        return time == null
                ? null
                : time.toEpochMillis();
    }

    /**
     * The row being looked at. Held onto by the view around this one so it knows when to redraw.
     */
    public MultiSelectionModelImpl<MutationRow> getSelectionModel() {
        return selectionModel;
    }

    /**
     * Whether the row being looked at is a refused change rather than one that was made. What the node's
     * constraint list reads to mark the constraint red for a refusal and blue for a change.
     */
    public boolean isViolationSelected() {
        final MutationRow selected = selectionModel.getSelected();
        return selected != null && selected.isViolation();
    }

    /**
     * The node the selected change was about, by uuid, or null where the selection is a trace row or a
     * change on a node that was never created (a refused or stopped node discovery). What a double click
     * on a change follows to pick the node out on the drawing.
     */
    public String getSelectedNodeUuid() {
        final MutationRow selected = selectionModel.getSelected();
        if (selected == null || selected.isTrace()) {
            return null;
        }
        return selected.isViolation()
                ? selected.getViolation().getNodeUuid()
                : selected.getMutation().getNodeUuid();
    }

    /**
     * Which nodes the selected row changed, as paths. A trace answers with everything it touched,
     * which is the whole point of picking one rather than picking through its changes.
     */
    public List<List<String>> getSelectedNodePaths() {
        final MutationRow selected = selectionModel.getSelected();
        final List<List<String>> paths = new ArrayList<>();
        if (selected == null) {
            return paths;
        }

        // A refused change picks out the one node it was refused on, which is what it is about. Told
        // apart from a mutation because its sequence is the model version and not its own place, so it
        // cannot be matched against the history the way a mutation is.
        if (selected.isViolation()) {
            final List<String> path = NullSafe.get(selected.getViolation(), PathwayViolation::getNodePath);
            if (path != null) {
                paths.add(path);
            }
            return paths;
        }

        // Nothing is picked out for the trace the pathway was created on. Those nodes were learnt on
        // that trace rather than changed by it, so marking them would say a change had been made
        // where the count beside them says none was.
        final String creating = MutationCounts.creatingTrace(mutations);
        if (creating != null && creating.equals(selected.getTraceId())) {
            return paths;
        }

        for (final PathwayMutation mutation : mutations) {
            final boolean mine = selected.isTrace()
                    ? Objects.equals(selected.getGroup(), MutationRow.groupOf(mutation))
                    : mutation.getSequence() == selected.getSequence();
            if (mine && !paths.contains(mutation.getNodePath())) {
                paths.add(mutation.getNodePath());
            }
        }
        return paths;
    }

    /**
     * The constraints of one node that the selected row changed, so they can be picked out beside the
     * node that was. A trace row gives everything that trace did to the node; a single row gives the
     * one constraint it names.
     *
     * @param path the node being shown, or null where none is.
     * @return the constraint names, empty where the selection changed nothing of that node.
     */
    public Set<String> getSelectedConstraints(final List<String> path) {
        final MutationRow selected = selectionModel.getSelected();
        final Set<String> names = new HashSet<>();
        if (selected == null || path == null) {
            return names;
        }

        // A refused change names the one constraint it was refused on, where it names one and it belongs
        // to the node being shown.
        if (selected.isViolation()) {
            final PathwayViolation violation = selected.getViolation();
            if (violation.getConstraint() != null && path.equals(violation.getNodePath())) {
                names.add(violation.getConstraint());
            }
            return names;
        }

        // Nothing is picked out for the trace the pathway was created on, for the same reason the
        // nodes are not: what that trace did was the model being learnt rather than changed.
        final String creating = MutationCounts.creatingTrace(mutations);
        if (creating != null && creating.equals(selected.getTraceId())) {
            return names;
        }

        for (final PathwayMutation mutation : mutations) {
            final boolean mine = selected.isTrace()
                    ? Objects.equals(selected.getGroup(), MutationRow.groupOf(mutation))
                    : mutation.getSequence() == selected.getSequence();
            if (mine && mutation.getConstraint() != null && path.equals(mutation.getNodePath())) {
                names.add(mutation.getConstraint());
            }
        }
        return names;
    }

    /**
     * Moves the selection on to the next trace, so the model can be watched changing a trace at a
     * time. Starts at the first where nothing is selected yet.
     *
     * <p>Traces rather than every row: one trace is one thing that happened to the model, and its
     * changes were all made at once.
     *
     * @return whether there was another trace to move on to.
     */
    public boolean selectNextTrace() {
        final List<MutationRow> rows = dataProvider.getList();
        if (NullSafe.isEmptyCollection(rows)) {
            return false;
        }

        // The next trace forward in time, not the next row down. Which way the list happens to be
        // sorted is how the reader wants to read it; it says nothing about which way a model grew, so
        // stepping follows the history rather than the order the rows are in. On a list newest first
        // that walks up it rather than down.
        final MutationRow selected = selectionModel.getSelected();
        final long after = selected == null
                ? Long.MIN_VALUE
                : selected.getSequence();

        MutationRow next = null;
        for (final MutationRow row : rows) {
            if (row.isTrace()
                && row.getSequence() > after
                && (next == null || row.getSequence() < next.getSequence())) {
                next = row;
            }
        }
        if (next == null) {
            return false;
        }

        // The single-select form. Handed a flag instead, each step would add to the selection rather
        // than move it, and the list would fill up with everything stepped through.
        releaseKeyboard();
        selectionModel.setSelected(next);
        return true;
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
     * The point in the history being looked at, or null where nothing is selected. A trace answers
     * with the last change it made, so selecting one shows the model as that trace left it.
     */
    public Long getSelectedSequence() {
        final MutationRow selected = selectionModel.getSelected();
        return selected == null
                ? null
                : selected.getSequence();
    }

    /**
     * Shows the changes made to one pathway. Given rather than fetched: the view around this one
     * already holds the whole history so it can wind the model back without asking the server, and one
     * copy means the grid and the model on show cannot disagree.
     */
    public void setData(final List<PathwayMutation> mutations) {
        // Whatever was selected belonged to the list being replaced, and the view around this one asks
        // what is selected to decide which model to show.
        selectionModel.clear();

        // This is reused for every pathway opened, so which of the last one's traces were open, and
        // whatever it was narrowed to, are not carried over to the next.
        treeAction.collapseAll();
        selectedNode = null;
        setFilter(Filter.OFF);
        this.mutations = new ArrayList<>(NullSafe.list(mutations));
        order();
        updateHistogram();
        histogram.setSelectedTime(selectedMs());
    }

    /**
     * Shows the changes this pathway refused, beside the ones it made. Given rather than fetched for the
     * same reason the changes are, and set apart from them because the two are answered by different
     * queries and arrive one after the other.
     */
    public void setViolations(final List<PathwayViolation> violations) {
        this.violations = new ArrayList<>(NullSafe.list(violations));
        order();
        updateHistogram();
    }

    // Newest first, always. The only order that means anything here is the one the changes were made
    // in, and a reader who turned it round would be looking at a model growing backwards — so the
    // columns offer nothing to sort by and this has nothing to read.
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
     * Narrows the table, or stops narrowing it. Asked for from the drawing as well as from the button
     * beside the table, so the button is brought into line with whatever was asked.
     */
    public void setFilter(final Filter filter) {
        this.filter = filter;
        final boolean on = filter != Filter.OFF && selectedNode != null;
        filterButton.setState(on);
        filterButton.setEnabled(on);
        filterButton.setTitle(on
                ? FILTER_ON_TITLE
                : FILTER_OFF_TITLE);
        order();
        updateHistogram();
    }

    public Filter getFilter() {
        return filter;
    }

    // Whether a change is one the table is showing. With a filter on and nothing picked out there is
    // nothing to narrow by, so everything is shown rather than nothing.
    private boolean shown(final PathwayMutation mutation) {
        return filter == Filter.OFF
               || selectedNode == null
               || selectedNode.equals(mutation.getNodeUuid());
    }

    // The same node filter for a refused change. A node-discovery violation never reached a node, so it
    // has no uuid and shows only when nothing is being narrowed to.
    private boolean shown(final PathwayViolation violation) {
        return filter == Filter.OFF
               || selectedNode == null
               || selectedNode.equals(violation.getNodeUuid());
    }

    private void order() {
        dataProvider.setCompleteList(buildRows());
        updateButtons();
    }

    // The trace that made these changes, which is the one worth opening to see what it actually did.
    // Right clicking it offers to go there — nothing, where no traces store feeds this pathway.
    private void addTraceIdColumn() {
        final Column<MutationRow, String> column = new Column<MutationRow, String>(
                new HasContextMenusCell<String>((context, traceId) ->
                        traceNavigation.getMenuItems(this, sourceOf(traceId), traceId, whenMade(traceId))) {
                }) {
            @Override
            public String getValue(final MutationRow row) {
                return row.getTraceId();
            }
        };
        dataGrid.addResizableColumn(column, PathwayMutation.FIELD_TRACE_ID, TRACE_ID_COL);
    }

    // When the trace actually ran. Not the time beside it in the table: that is when the model learnt
    // from the trace, which is however long after the trace ran that it waited to be applied.
    // Which trace store a row's trace came from, resolved against the list the pathway carries. Null
    // where the row names none, or names one this pathway no longer holds — the menu then offers
    // nothing rather than opening a store that cannot answer.
    private String sourceOf(final String traceId) {
        final int index = indexOfSource(traceId);
        return index < 0 || index >= sources.size()
                ? null
                : sources.get(index);
    }

    private int indexOfSource(final String traceId) {
        for (final PathwayMutation mutation : mutations) {
            if (Objects.equals(traceId, mutation.getTraceId())) {
                return mutation.getSource();
            }
        }
        return -1;
    }

    private Long whenMade(final String traceId) {
        for (final PathwayMutation mutation : mutations) {
            if (Objects.equals(traceId, mutation.getTraceId())) {
                return NullSafe.get(mutation.getTraceTime(), NanoTime::toEpochMillis);
            }
        }
        return null;
    }

    // Nothing to open once everything is open, and nothing to close once everything is closed.
    private void updateButtons() {
        final Set<String> groups = groups();
        int open = 0;
        for (final String group : groups) {
            if (treeAction.isExpanded(group)) {
                open++;
            }
        }
        expandAllButton.setEnabled(open < groups.size());
        collapseAllButton.setEnabled(open > 0);
    }

    // First appearance first, so what the buttons act on is the order the list is built in. Both kinds,
    // because a trace that only had changes refused is still a group that opens and closes.
    private Set<String> groups() {
        final Set<String> groups = new LinkedHashSet<>();
        for (final PathwayMutation mutation : mutations) {
            groups.add(MutationRow.groupOf(mutation));
        }
        for (final PathwayViolation violation : violations) {
            groups.add(MutationRow.groupOf(violation));
        }
        return groups;
    }

    /**
     * A row per thing that changed the model — a trace, or one run of the narrowing — each holding
     * the changes it made.
     *
     * <p>Everything one of them taught the model is written in one go, so its changes are always next
     * to each other in the history and grouping them is a walk rather than a sort. They are grouped in
     * the order they were made and the result turned round afterwards, so which way the list is sorted
     * cannot split one in two.
     */
    private List<MutationRow> buildRows() {
        // Both kinds gathered under their trace group: a trace that ran usually both taught the model
        // something and was refused something, so its mutations and its violations meet in one group and
        // open together. The group keyed by the trace id they share.
        final Map<String, Group> byGroup = new LinkedHashMap<>();
        for (final PathwayMutation mutation : mutations) {
            byGroup.computeIfAbsent(MutationRow.groupOf(mutation), k -> new Group()).mutations.add(mutation);
        }
        for (final PathwayViolation violation : violations) {
            byGroup.computeIfAbsent(MutationRow.groupOf(violation), k -> new Group()).violations.add(violation);
        }

        // Newest group first, each placed by the latest thing in it.
        final List<Map.Entry<String, Group>> groups = new ArrayList<>(byGroup.entrySet());
        groups.sort(Comparator.comparingLong((Map.Entry<String, Group> e) -> e.getValue().latest()).reversed());

        final List<MutationRow> rows = new ArrayList<>();
        for (final Map.Entry<String, Group> entry : groups) {
            final String key = entry.getKey();
            final Group group = entry.getValue();

            // Only the kinds the toolbar is showing, and within those only what the node filter leaves.
            final List<PathwayMutation> shownMutations = new ArrayList<>();
            if (showMutations) {
                for (final PathwayMutation mutation : group.mutations) {
                    if (shown(mutation)) {
                        shownMutations.add(mutation);
                    }
                }
            }
            final List<PathwayViolation> shownViolations = new ArrayList<>();
            if (showViolations) {
                for (final PathwayViolation violation : group.violations) {
                    if (shown(violation)) {
                        shownViolations.add(violation);
                    }
                }
            }
            // A trace stands where any one of its changes is on show, and then shows only those.
            if (shownMutations.isEmpty() && shownViolations.isEmpty()) {
                continue;
            }

            final boolean expanded = treeAction.isExpanded(key);
            rows.add(group.header(key, expanded, !shownMutations.isEmpty(), !shownViolations.isEmpty()));

            if (expanded) {
                final List<MutationRow> children =
                        new ArrayList<>(shownMutations.size() + shownViolations.size());
                for (final PathwayMutation mutation : shownMutations) {
                    children.add(MutationRow.change(mutation));
                }
                for (final PathwayViolation violation : shownViolations) {
                    children.add(MutationRow.violation(violation));
                }
                // Newest first within the group, mutations and violations interleaved by when each
                // happened, so the trace reads the way the list does.
                children.sort(Comparator.comparingLong((MutationRow row) -> epoch(row.getTime())).reversed());
                rows.addAll(children);
            }
        }
        return rows;
    }

    // One trace's changes, applied and refused, held together so they build one group.
    private static final class Group {

        private final List<PathwayMutation> mutations = new ArrayList<>();
        private final List<PathwayViolation> violations = new ArrayList<>();

        // When the latest thing in the group happened, which is what places it against the others.
        private long latest() {
            long latest = Long.MIN_VALUE;
            for (final PathwayMutation mutation : mutations) {
                latest = Math.max(latest, epoch(mutation.getTime()));
            }
            for (final PathwayViolation violation : violations) {
                latest = Math.max(latest, epoch(violation.getTime()));
            }
            return latest;
        }

        // The trace row for the group: shown at the earliest moment in it, winding the model to the last
        // change it made — or, where it only had changes refused, to the version those were refused
        // against.
        private MutationRow header(final String key,
                                   final boolean expanded,
                                   final boolean hasMutations,
                                   final boolean hasViolations) {
            String traceId = null;
            NanoTime earliest = null;
            long sequence = Long.MIN_VALUE;
            for (final PathwayMutation mutation : mutations) {
                traceId = traceId != null
                        ? traceId
                        : mutation.getTraceId();
                earliest = earlier(earliest, mutation.getTime());
                sequence = Math.max(sequence, mutation.getSequence());
            }
            for (final PathwayViolation violation : violations) {
                traceId = traceId != null
                        ? traceId
                        : violation.getTraceId();
                earliest = earlier(earliest, violation.getTime());
                if (mutations.isEmpty()) {
                    sequence = Math.max(sequence, violation.getSequence());
                }
            }
            return MutationRow.trace(traceId, key, earliest, sequence, expanded, hasMutations,
                    hasViolations);
        }
    }

    private static long epoch(final NanoTime time) {
        return time == null
                ? Long.MIN_VALUE
                : time.toEpochNanos();
    }

    private static NanoTime earlier(final NanoTime a, final NanoTime b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return epoch(a) <= epoch(b)
                ? a
                : b;
    }

    private void addColumns() {
        addExpanderColumn();

        // When the change was made. Not sortable: every change a trace made shares one timestamp, so
        // ordering on the times alone would shuffle changes that happened in a definite order.
        timeColumn = DataGridUtil
                .textColumnBuilder((MutationRow row) -> NullSafe.get(row.getTime(),
                        value -> dateTimeFormatter.format(value.toEpochMillis())))
                .build();
        dataGrid.addResizableColumn(timeColumn, PathwayMutation.FIELD_TIME,
                ColumnSizeConstants.DATE_COL);

        // What the change belonged to comes before what it was: the list is grouped by trace, so the
        // trace is what a row is found by. Kept on the changes as well as on the trace they sit under,
        // so a row still says which trace made it when the list is copied out of the grid.
        addTraceIdColumn();
        addColumn(PathwayMutation.FIELD_SPAN_ID,
                PathwayMutationListPresenter::spanText,
                SPAN_ID_COL);

        addColumn(PathwayMutation.FIELD_PATH,
                PathwayMutationListPresenter::pathText,
                400);
        addColumn(PathwayMutation.FIELD_CONSTRAINT,
                PathwayMutationListPresenter::constraintText,
                ColumnSizeConstants.MEDIUM_COL);
        addColumn(PathwayMutation.FIELD_TYPE,
                PathwayMutationListPresenter::typeText,
                CHANGE_COL);
        // Only a violation fills this; a trace and a mutation leave it empty.
        addColumn(PathwayViolation.FIELD_DENIED_LOCK,
                PathwayMutationListPresenter::deniedText,
                LOCK_COL);
        addColumn(PathwayMutation.FIELD_OLD_VALUE,
                PathwayMutationListPresenter::wasText,
                ColumnSizeConstants.MEDIUM_COL);
        addColumn(PathwayMutation.FIELD_NEW_VALUE,
                PathwayMutationListPresenter::nowText,
                ColumnSizeConstants.MEDIUM_COL);
    }

    private void addExpanderColumn() {
        expanderColumn = new Column<MutationRow, Expander>(new ChangeExpanderCell()) {
            @Override
            public Expander getValue(final MutationRow row) {
                return row.getExpander();
            }
        };
        expanderColumn.setFieldUpdater((index, row, value) -> {
            treeAction.setExpanded(row.getGroup(), !value.isExpanded());
            order();
        });
        dataGrid.addColumn(expanderColumn, "");
    }

    // The columns below the trace describe one change, applied or refused, so a trace leaves them empty
    // rather than repeating itself across a row that stands for many. A mutation and a violation carry
    // the same things under different names, so each column reads whichever the row holds.

    private static String spanText(final MutationRow row) {
        if (row.isTrace()) {
            return "";
        }
        return row.isViolation()
                ? row.getViolation().getSpanId()
                : row.getMutation().getSpanId();
    }

    private static String pathText(final MutationRow row) {
        if (row.isTrace()) {
            return "";
        }
        final List<String> path = row.isViolation()
                ? row.getViolation().getNodePath()
                : row.getMutation().getNodePath();
        return String.join(" / ", NullSafe.list(path));
    }

    private static String constraintText(final MutationRow row) {
        if (row.isTrace()) {
            return "";
        }
        return row.isViolation()
                ? row.getViolation().getConstraint()
                : row.getMutation().getConstraint();
    }

    private static String typeText(final MutationRow row) {
        if (row.isTrace()) {
            return "";
        }
        return row.isViolation()
                ? NullSafe.get(row.getViolation().getAttemptedType(), MutationType::getDisplayValue)
                : NullSafe.get(row.getMutation().getType(), MutationType::getDisplayValue);
    }

    private static String deniedText(final MutationRow row) {
        return row.isViolation()
                ? NullSafe.get(row.getViolation().getDeniedLock(), DeniedLock::getDisplayValue)
                : "";
    }

    private static String wasText(final MutationRow row) {
        if (row.isTrace()) {
            return "";
        }
        return row.isViolation()
                ? plain(row.getViolation().getCurrentValue())
                : text(row.getMutation(), row.getMutation().getOldValue());
    }

    private static String nowText(final MutationRow row) {
        if (row.isTrace()) {
            return "";
        }
        return row.isViolation()
                ? plain(row.getViolation().getAttemptedValue())
                : text(row.getMutation(), row.getMutation().getNewValue());
    }

    private static String plain(final ConstraintValue value) {
        return value == null
                ? ""
                : value.toString();
    }

    private Column<MutationRow, String> addColumn(final String name,
                                                  final Function<MutationRow, String> value,
                                                  final int width) {
        final Column<MutationRow, String> column = DataGridUtil
                .textColumnBuilder(value)
                .build();
        dataGrid.addResizableColumn(column, name, width);
        return column;
    }

    // A trace carries one value, so it can only push out one end of a range. Showing the whole range
    // reads as though the end that stayed put had moved as well. Where the constraint held a single
    // value before, that value was itself the end that moved, so it is shown as it stands.
    private static String text(final PathwayMutation mutation, final ConstraintValue value) {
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
