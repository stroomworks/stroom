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
import stroom.docref.DocRef;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathUse;
import stroom.pathways.shared.pathway.Paths;
import stroom.pathways.shared.pathway.Pathway;
import stroom.preferences.client.DateTimeFormatter;
import stroom.svg.shared.SvgImage;
import stroom.util.client.DataGridUtil;
import stroom.util.shared.NullSafe;
import stroom.widget.button.client.InlineSvgToggleButton;
import stroom.widget.util.client.MultiSelectionModelImpl;

import com.google.gwt.user.cellview.client.Column;
import com.google.gwt.user.cellview.client.ColumnSortList;
import com.google.gwt.user.cellview.client.ColumnSortList.ColumnSortInfo;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;
import com.gwtplatform.mvp.client.MyPresenterWidget;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * The distinct paths traces have taken through one pathway, busiest first.
 *
 * <p>A path is the whole walk — every node the trace reached, in sequence, and which children each
 * one ran. The model shows what the pathway can do; this shows what it actually does, and how often.
 *
 * <p>Busiest first, and the trace count is the last column: what a reader follows across a row is
 * the path itself, and the count is what they land on. A path carrying one or two traces against
 * another's hundreds is usually a first-run lookup or a connection-pool event rather than something
 * the job does, which matters because locking down everything observed would bless them all for ever.
 */
public class PathwayPathListPresenter extends MyPresenterWidget<PagerView> {

    private static final int COUNT_COL = 90;
    private static final int PATH_COL = 700;
    // A trace id is 16 bytes written as hex, so this holds one rather than being measured.
    private static final int TRACE_ID_COL = 270;
    // What the button says when there is a filter to take off. It says nothing else, because it is
    // only there when there is something to undo — the filtering itself is asked for on the drawing,
    // over the node it is about.
    private static final String FILTER_ON_TITLE = "Show every path";
    private static final String FILTER_OFF_TITLE = "Right click a node on the drawing to filter";

    /**
     * Which paths the table is showing: all of them, only those that ran the node picked out on the
     * drawing, or only those that did not. The last is how a reader asks what else a pathway does —
     * the paths that avoid a node are the ones its presence hides.
     */
    public enum Filter {
        OFF,
        RUNNING_NODE,
        AVOIDING_NODE
    }

    private final DateTimeFormatter dateTimeFormatter;
    private final TraceNavigation traceNavigation;
    private final InlineSvgToggleButton filterButton;
    private final MyDataGrid<PathUse> dataGrid;
    private final MultiSelectionModelImpl<PathUse> selectionModel;
    private final ListDataProvider<PathUse> dataProvider;

    private PathShapes shapes = new PathShapes(null, null);

    // Every path of the pathway on show, busiest first, which is not always what the table is given.
    private List<PathUse> rows = Collections.emptyList();
    // The node picked out on the drawing, which only matters while the filter is on.
    // The node picked out on the drawing, which is the node the filter is about. One notion of "the
    // node in question" rather than two: what is being filtered by is what is selected, and the
    // drawing already shows that plainly.
    private String selectedNode;
    private Filter filter = Filter.OFF;
    // Which pathway the rows are of, so being handed the same one again can be told apart from a
    // different one.
    private String pathwayName;
    // Where the traces that taught this model are kept, or null where nothing keeps them.
    private List<String> sources = List.of();
    // How to order the rows for each column that offers it, and the one ordered on where nothing has
    // been chosen.
    private final Map<Column<?, ?>, Comparator<PathUse>> orders = new HashMap<>();
    private Column<PathUse, String> tracesColumn;

    @Inject
    public PathwayPathListPresenter(final EventBus eventBus,
                                     final PagerView view,
                                     final DateTimeFormatter dateTimeFormatter,
                                     final TraceNavigation traceNavigation) {
        super(eventBus, view);
        this.dateTimeFormatter = dateTimeFormatter;
        this.traceNavigation = traceNavigation;

        // Narrows the table to the paths that ran the node being looked at. On this toolbar rather
        // than on the drawing because it is this table it changes, and the node it works from is
        // picked out on the drawing either way.
        filterButton = new InlineSvgToggleButton();
        filterButton.setSvg(SvgImage.FILTER);
        filterButton.setTitle(FILTER_OFF_TITLE);
        // Off and out of reach until there is a filter on. Narrowing is asked for from the drawing,
        // where the node being narrowed to is the one under the pointer; all this does is undo it,
        // which is nothing to offer while nothing has been done.
        filterButton.setEnabled(false);
        view.addButton(filterButton);

        dataGrid = new MyDataGrid<>(this);
        selectionModel = dataGrid.addDefaultSelectionModel(true);
        view.setDataWidget(dataGrid);

        // Held here rather than fetched a page at a time. The paths arrive on the pathway the view
        // around this one already has, so asking the server again would only risk the two disagreeing.
        dataProvider = new ListDataProvider<>();
        dataProvider.addDataDisplay(dataGrid);

        addColumns();
    }

    @Override
    protected void onBind() {
        super.onBind();
        // Follows the button rather than deciding which clicks count, the same as the drawing's own
        // view button: it turns itself over on any click it accepts.
        registerHandler(dataGrid.addColumnSortHandler(e -> order()));
        registerHandler(filterButton.addClickHandler(e -> {
            // Only reachable while something is filtered, so the only thing it can mean is stop.
            setFilter(Filter.OFF);
        }));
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
     * The path being looked at. Held onto by the view around this one so it can pick the nodes out
     * on the drawing.
     */
    public MultiSelectionModelImpl<PathUse> getSelectionModel() {
        return selectionModel;
    }

    /**
     * Which nodes the selected path ran, each named by its own path down from the root, so they can be
     * picked out on the drawing. Empty where nothing is selected.
     */
    public List<List<List<String>>> getSelectedNodePaths() {
        return nodePathsIn(selectionModel.getSelected());
    }

    /**
     * Which run of work happening at the same time each moment of the selected path belongs to,
     * numbered as the runs are reached throughout the path, and zero where the moment was not part of
     * one. One entry per moment, so it reads alongside {@link #getSelectedNodePaths()}.
     *
     * <p>Runs are walked one after another rather than together, so a reader can follow one before the
     * next begins. This is what says they were not a sequence.
     */
    public List<Integer> getSelectedRuns() {
        return shapes.runs(selectionModel.getSelected());
    }

    /**
     * When the line lit at each moment of the walk should go out, by moment. A moment inside a block
     * of work that happened at the same time holds until the whole block is done, so the block fills
     * in strand by strand and then clears in one, which is what says where it began and ended. Any
     * other moment says -1, meaning go out as soon as the next one lights.
     */
    public List<Integer> getSelectedHolds() {
        return shapes.holds(selectionModel.getSelected());
    }

    /**
     * Where each run of work that happened at the same time begins, as the node the walk arrives at
     * first in that run, against which run it is and the moment it starts. By node uuid, because the
     * line into a node is how the drawing finds the place to say it.
     *
     * <p>A node can open more than one run — two runs that began by doing the same thing — so a uuid
     * can carry several, each at its own moment.
     */
    public Map<String, List<int[]>> getSelectedRunStarts() {
        return shapes.runStarts(selectionModel.getSelected());
    }

    // The nodes the drawing lights, each named by its path down from the root, gathered by the moment
    // they light at. Everything in one entry lights at once, so work that happened at the same time is
    // shown happening at the same time.
    private List<List<List<String>>> nodePathsIn(final PathUse path) {
        final List<List<List<String>>> moments = new ArrayList<>();
        for (final List<PathNode> nodes : shapes.momentsIn(path)) {
            final List<List<String>> paths = new ArrayList<>(nodes.size());
            for (final PathNode node : nodes) {
                if (node.getNodePath() != null) {
                    paths.add(node.getNodePath());
                }
            }
            moments.add(paths);
        }
        return moments;
    }

    // Whether this path ran the given node at all.
    private boolean runs(final PathUse path, final String uuid) {
        for (final List<PathNode> moment : shapes.momentsIn(path)) {
            for (final PathNode node : moment) {
                if (uuid.equals(node.getUuid())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Shows the paths of one pathway. Given rather than fetched, for the reason the data provider
     * gives above.
     */
    public void setData(final Pathway pathway) {
        // The same pathway again is a refresh or a new range, and its nodes keep their uuids. The node
        // the table is narrowed to is kept, and the narrowing with it, where the model still has that
        // node: the drawing still has it picked out, so it has no change to report and would never
        // say which node it is again.
        final boolean same = pathway != null && Objects.equals(pathwayName, pathway.getName());
        pathwayName = NullSafe.get(pathway, Pathway::getName);
        final String keptNode = same && contains(pathway.getRoot(), selectedNode)
                ? selectedNode
                : null;
        final Filter keptFilter = keptNode == null
                ? Filter.OFF
                : filter;

        // Whatever was selected belonged to the pathway being replaced, and the view around this one
        // asks what is selected to decide what to pick out.
        selectionModel.clear();
        final Paths paths = NullSafe.get(pathway, Pathway::getPaths);
        shapes = new PathShapes(NullSafe.get(pathway, Pathway::getRoot), paths);
        // Off while the rows are swapped, whatever is put back afterwards.
        selectedNode = keptNode;
        setFilter(Filter.OFF);

        if (paths == null) {
            rows = Collections.emptyList();
            show();
            return;
        }

        rows = new ArrayList<>(NullSafe.list(paths.getPaths()));
        order();
        // Put back only once the new rows and their steps are in, because narrowing walks each row
        // over its steps.
        if (keptFilter != Filter.OFF) {
            setFilter(keptFilter);
        }
    }

    private static boolean contains(final PathNode node, final String uuid) {
        if (node == null || uuid == null) {
            return false;
        }
        if (uuid.equals(node.getUuid())) {
            return true;
        }
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            if (contains(child, uuid)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The trace stores this pathway has learnt from, by position. A row names its store by position
     * in this list rather than carrying a uuid of its own, and a row learnt from a store that has
     * since been pointed elsewhere still names the one it came from.
     */
    public void setSources(final List<String> sources) {
        this.sources = NullSafe.list(sources);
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
        show();
    }

    public Filter getFilter() {
        return filter;
    }

    // What the table is given: every path, only those that ran the node picked out on the drawing, or
    // only those that did not. With a filter on and nothing picked out there is nothing to narrow by,
    // so everything is shown rather than nothing.
    private void show() {
        if (filter == Filter.OFF || selectedNode == null) {
            dataProvider.setCompleteList(rows);
            return;
        }

        final boolean wanted = filter == Filter.RUNNING_NODE;
        final List<PathUse> kept = new ArrayList<>();
        for (final PathUse path : rows) {
            if (runs(path, selectedNode) == wanted) {
                kept.add(path);
            }
        }

        // A path that has just been taken off the table should not go on picking nodes out on the
        // drawing, where the reader has no row left to click to stop it.
        final PathUse selected = selectionModel.getSelected();
        if (selected != null && !kept.contains(selected)) {
            selectionModel.clear();
        }
        dataProvider.setCompleteList(kept);
    }

    private void addColumns() {
        addColumn("Created", path -> NullSafe.get(path.getFirstUsedTime(),
                        value -> dateTimeFormatter.format(value.toEpochMillis())),
                ColumnSizeConstants.DATE_COL,
                (a, b) -> compare(a.getFirstUsedTime(), b.getFirstUsedTime()));
        addColumn("Last Used", path -> NullSafe.get(path.getLastUsedTime(),
                        value -> dateTimeFormatter.format(value.toEpochMillis())),
                ColumnSizeConstants.DATE_COL,
                (a, b) -> compare(a.getLastUsedTime(), b.getLastUsedTime()));
        addColumn("Path", path -> shapes.text(path), PATH_COL,
                (a, b) -> compare(shapes.text(a), shapes.text(b)));
        addTraceIdColumn();
        addColumn("Steps", path -> Integer.toString(shapes.steps(path)), COUNT_COL,
                (a, b) -> Integer.compare(shapes.steps(a), shapes.steps(b)));
        tracesColumn = addColumn("Traces", path -> Long.toString(path.getTimesUsed()), COUNT_COL,
                (a, b) -> Long.compare(a.getTimesUsed(), b.getTimesUsed()));
        busiestFirst();
    }

    // The trace that first took this path, which is the one worth opening to see what it actually did.
    // Right clicking it offers to go there — nothing, where no traces store feeds this pathway.
    private void addTraceIdColumn() {
        final Column<PathUse, String> column = new Column<PathUse, String>(
                new HasContextMenusCell<String>((context, traceId) ->
                        traceNavigation.getMenuItems(this, sourceOf(traceId), traceId, whenTaken(traceId))) {
                }) {
            @Override
            public String getValue(final PathUse path) {
                return path.getCreatedByTraceId();
            }
        };
        column.setSortable(true);
        dataGrid.addResizableColumn(column, "Created By", TRACE_ID_COL);
        // Held against the column rather than the name, the same as every other column here.
        orders.put(column, (a, b) -> compare(a.getCreatedByTraceId(), b.getCreatedByTraceId()));
    }

    // When the trace that first took this path actually ran. Not the first used time beside it: that
    // is when the model learnt from the trace, which is however long after the trace ran that it
    // waited in the queue to be applied.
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
        for (final PathUse path : rows) {
            if (Objects.equals(traceId, path.getCreatedByTraceId())) {
                return path.getSource();
            }
        }
        return -1;
    }

    private Long whenTaken(final String traceId) {
        for (final PathUse path : rows) {
            if (Objects.equals(traceId, path.getCreatedByTraceId())) {
                return NullSafe.get(path.getTraceTime(), NanoTime::toEpochMillis);
            }
        }
        return null;
    }

    // Busiest first unless the grid has been told otherwise. What a reader wants to know is what
    // normally happens, and after that what hardly ever does.
    private void busiestFirst() {
        final ColumnSortList sortList = dataGrid.getColumnSortList();
        sortList.clear();
        sortList.push(new ColumnSortInfo(tracesColumn, false));
    }

    // Whatever the grid has been told to order on, or the busiest first where it has been told
    // nothing it knows about.
    private void order() {
        Comparator<PathUse> order = orders.get(tracesColumn);
        boolean ascending = false;

        final ColumnSortList sortList = dataGrid.getColumnSortList();
        if (sortList != null && sortList.size() > 0) {
            final ColumnSortInfo info = sortList.get(0);
            final Comparator<PathUse> chosen = orders.get(info.getColumn());
            if (chosen != null) {
                order = chosen;
                ascending = info.isAscending();
            }
        }

        final Comparator<PathUse> chosen = order;
        final boolean up = ascending;
        final List<PathUse> sorted = new ArrayList<>(rows);
        sorted.sort((a, b) -> up
                ? chosen.compare(a, b)
                : chosen.compare(b, a));
        rows = sorted;
        show();
    }

    private static int compare(final NanoTime a, final NanoTime b) {
        if (a == null || b == null) {
            return a == b
                    ? 0
                    : (a == null
                            ? -1
                            : 1);
        }
        return a.compareTo(b);
    }

    private static int compare(final String a, final String b) {
        if (a == null || b == null) {
            return a == b
                    ? 0
                    : (a == null
                            ? -1
                            : 1);
        }
        return a.compareTo(b);
    }

    private Column<PathUse, String> addColumn(final String name,
                                               final Function<PathUse, String> value,
                                               final int width,
                                               final Comparator<PathUse> order) {
        final Column<PathUse, String> column = DataGridUtil
                .textColumnBuilder(value)
                .withSorting(name)
                .build();
        dataGrid.addResizableColumn(column, name, width);
        // Held against the column rather than the name, because what the grid hands back when a header
        // is clicked is the column.
        orders.put(column, order);
        return column;
    }
}
