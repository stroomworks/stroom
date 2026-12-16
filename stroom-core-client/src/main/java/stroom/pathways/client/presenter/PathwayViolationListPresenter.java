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

import stroom.data.client.presenter.ColumnSizeConstants;
import stroom.data.client.presenter.CriteriaUtil;
import stroom.data.client.presenter.HasContextMenusCell;
import stroom.data.client.presenter.RestDataProvider;
import stroom.data.grid.client.ColumnBuilder;
import stroom.data.grid.client.MyDataGrid;
import stroom.data.grid.client.PagerView;
import stroom.dispatch.client.RestErrorHandler;
import stroom.dispatch.client.RestFactory;
import stroom.docref.DocRef;
import stroom.pathways.shared.FindPathwayViolationCriteria;
import stroom.pathways.shared.PathwaysResource;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.ConstraintValue;
import stroom.pathways.shared.pathway.DeniedLock;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.preferences.client.DateTimeFormatter;
import stroom.query.api.TimeRange;
import stroom.util.client.DataGridUtil;
import stroom.util.shared.NullSafe;
import stroom.util.shared.ResultPage;
import stroom.widget.menu.client.presenter.Item;
import stroom.widget.util.client.MultiSelectionModelImpl;

import com.google.gwt.core.client.GWT;
import com.google.gwt.safehtml.shared.SafeHtmlBuilder;
import com.google.gwt.safehtml.shared.SafeHtmlUtils;
import com.google.gwt.view.client.Range;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;
import com.gwtplatform.mvp.client.MyPresenterWidget;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/// The changes traces tried to make to one learnt pathway that a lock refused, newest first unless a
/// column is sorted, under a plot of how many were refused over time.
public class PathwayViolationListPresenter extends MyPresenterWidget<PagerView> {

    private static final PathwaysResource PATHWAYS_RESOURCE = GWT.create(PathwaysResource.class);

    private final PagerView pagerView;
    private final DateTimeFormatter dateTimeFormatter;
    private final TraceNavigation traceNavigation;
    private final RestFactory restFactory;
    private final MyDataGrid<PathwayViolation> dataGrid;
    private final MultiSelectionModelImpl<PathwayViolation> selectionModel;
    private final RestDataProvider<PathwayViolation, ResultPage<PathwayViolation>> dataProvider;
    private final NodeFilter filter;
    private final HistogramWidget histogram;

    private DocRef docRef;
    private String name;
    private TimeRange timeRange;
    private Long upTo;
    private int reads;
    private List<String> sources = List.of();

    @Inject
    public PathwayViolationListPresenter(final EventBus eventBus,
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
        selectionModel = dataGrid.addDefaultSelectionModel(false);
        pagerView.setDataWidget(dataGrid);

        filter = new NodeFilter(pagerView, "Show every violation", this::firstPage);

        histogram = new HistogramWidget(dateTimeFormatter);
        histogram.setEmptyText("No violations found during the selected time range");
        histogram.setShowDate(true);
        histogram.placeAbove(dataGrid);

        addColumns();
        dataProvider = new RestDataProvider<PathwayViolation, ResultPage<PathwayViolation>>(eventBus) {
            @Override
            protected void exec(final Range range,
                                final Consumer<ResultPage<PathwayViolation>> dataConsumer,
                                final RestErrorHandler errorHandler) {
                fetch(range, dataConsumer, errorHandler);
            }
        };
        dataProvider.addDataDisplay(dataGrid);
    }

    @Override
    protected void onBind() {
        super.onBind();
        registerHandler(filter.bind());
        registerHandler(dataGrid.addColumnSortHandler(e -> dataProvider.refresh()));
        registerHandler(selectionModel.addSelectionChangeHandler(e ->
                histogram.setSelectedTime(NullSafe.get(selectionModel.getSelected(),
                        PathwayViolation::getTime,
                        NanoTime::toEpochMillis))));
    }

    /// The trace stores this pathway has learnt from, which a row names its store by position in.
    ///
    /// @param sources the stores' document uuids by position, or null for none.
    public void setSources(final List<String> sources) {
        this.sources = NullSafe.list(sources);
    }

    /// Lists the violations of one pathway over a range, from the newest there is now.
    ///
    /// Asked again for the same pathway and range, the filter, the page and the row being looked at
    /// are kept. Otherwise none of them is.
    ///
    /// @param docRef    the pathways document the pathway belongs to.
    /// @param name      the pathway.
    /// @param timeRange the range of violations to list, or null for all of them.
    public void read(final DocRef docRef, final String name, final TimeRange timeRange) {
        final boolean same = Objects.equals(this.docRef, docRef)
                             && Objects.equals(this.name, name)
                             && Objects.equals(this.timeRange, timeRange);
        this.docRef = docRef;
        this.name = name;
        this.timeRange = timeRange;
        upTo = null;
        reads++;
        if (same) {
            dataProvider.refresh();
        } else {
            selectionModel.clear(false);
            filter.reset();
            firstPage();
        }
    }

    private void firstPage() {
        final Range range = dataGrid.getVisibleRange();
        if (range.getStart() == 0) {
            dataProvider.refresh();
        } else {
            dataGrid.setVisibleRange(0, range.getLength());
        }
    }

    private void fetch(final Range range,
                       final Consumer<ResultPage<PathwayViolation>> dataConsumer,
                       final RestErrorHandler errorHandler) {
        if (docRef == null) {
            dataConsumer.accept(ResultPage.empty());
            return;
        }
        final int asked = reads;
        final FindPathwayViolationCriteria criteria = new FindPathwayViolationCriteria(
                CriteriaUtil.createPageRequest(range),
                CriteriaUtil.createSortList(dataGrid.getColumnSortList()),
                docRef,
                name,
                timeRange,
                filter.node(),
                upTo);
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.findViolations(criteria))
                .onSuccess(page -> {
                    if (asked == reads) {
                        upTo = page.getUpTo();
                        histogram.setBars(NullSafe.list(page.getBars()));
                    }
                    dataConsumer.accept(page);
                })
                .onFailure(error -> {
                    if (asked == reads) {
                        histogram.setBars(List.of());
                    }
                    errorHandler.onError(error);
                })
                .taskMonitorFactory(pagerView)
                .exec();
    }

    /// The row being looked at.
    ///
    /// @return the grid's selection, holding at most one violation.
    public MultiSelectionModelImpl<PathwayViolation> getSelectionModel() {
        return selectionModel;
    }

    /// The node picked out on the drawing, which is what the filter works from. Moving to another node
    /// takes the filter off.
    ///
    /// @param node the node picked out, or null where none is.
    public void setSelectedNode(final PathNode node) {
        filter.setSelectedNode(node);
    }

    /// Narrows the table and the plot over it to the node picked out on the drawing, or stops
    /// narrowing them.
    ///
    /// @param filter whether to narrow to the node picked out.
    public void setFilter(final NodeFilter.Filter filter) {
        this.filter.set(filter);
    }

    public NodeFilter.Filter getFilter() {
        return filter.get();
    }

    private List<Item> traceItems(final PathwayViolation violation) {
        return PathwayMutationListPresenter.traceMenu(this, traceNavigation, sources, violation.getSource(),
                violation.getTraceId(), violation.getTraceTime());
    }

    private void addColumns() {
        addColumn(PathwayViolation.FIELD_TIME,
                v -> NullSafe.get(v.getTime(), time -> dateTimeFormatter.format(time.toEpochMillis())),
                ColumnSizeConstants.DATE_COL);
        addColumn(PathwayViolation.FIELD_TYPE,
                v -> NullSafe.get(v.getAttemptedType(), MutationType::getDisplayValue),
                PathwayMutationListPresenter.CHANGE_COL);
        addColumn(PathwayViolation.FIELD_PATH,
                v -> PathwayMutationListPresenter.pathText(v.getNodePath()),
                400);
        addColumn(PathwayViolation.FIELD_CONSTRAINT,
                PathwayViolation::getConstraint,
                ColumnSizeConstants.MEDIUM_COL);
        addColumn(PathwayViolation.FIELD_CURRENT_VALUE,
                v -> valueText(v, v.getCurrentValue(), false),
                ColumnSizeConstants.MEDIUM_COL);
        addColumn(PathwayViolation.FIELD_ATTEMPTED_VALUE,
                v -> valueText(v, v.getAttemptedValue(), true),
                ColumnSizeConstants.MEDIUM_COL);
        addColumn(PathwayViolation.FIELD_DENIED_LOCK,
                v -> NullSafe.get(v.getDeniedLock(), DeniedLock::getDisplayValue),
                ColumnSizeConstants.MEDIUM_COL);
        addTraceColumn();
    }

    private static String valueText(final PathwayViolation violation,
                                    final ConstraintValue value,
                                    final boolean after) {
        return MutationRow.textOfChange(violation.getAttemptedType(), violation.isOptional(), value, after);
    }

    private void addColumn(final String name,
                           final Function<PathwayViolation, String> value,
                           final int width) {
        dataGrid.addResizableColumn(DataGridUtil.textColumnBuilder(value).withSorting(name).build(),
                name,
                width);
    }

    private void addTraceColumn() {
        dataGrid.addResizableColumn(
                new ColumnBuilder<PathwayViolation, PathwayViolation, HasContextMenusCell<PathwayViolation>>(
                        violation -> violation,
                        () -> new HasContextMenusCell<PathwayViolation>(
                                (context, violation) -> traceItems(violation)) {
                            @Override
                            public void render(final Context context,
                                               final PathwayViolation violation,
                                               final SafeHtmlBuilder sb) {
                                if (violation != null && violation.getTraceId() != null) {
                                    sb.append(SafeHtmlUtils.fromString(violation.getTraceId()));
                                }
                            }
                        })
                        .withSorting(PathwayViolation.FIELD_TRACE_ID)
                        .build(),
                PathwayViolation.FIELD_TRACE_ID,
                PathwayMutationListPresenter.TRACE_ID_COL);
    }
}
