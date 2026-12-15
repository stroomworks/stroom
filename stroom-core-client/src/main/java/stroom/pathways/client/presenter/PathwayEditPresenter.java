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
import stroom.content.client.presenter.ContentTabPresenter;
import stroom.core.client.event.CloseContentEvent;
import stroom.dispatch.client.DefaultErrorHandler;
import stroom.dispatch.client.RestFactory;
import stroom.docref.DocRef;
import stroom.pathways.client.presenter.PathwayEditPresenter.PathwayEditView;
import stroom.pathways.shared.ChangeSet;
import stroom.pathways.shared.EditConstraint;
import stroom.pathways.shared.EditLocks;
import stroom.pathways.shared.FetchConstraintsRequest;
import stroom.pathways.shared.FetchPathwayRequest;
import stroom.pathways.shared.PathwayAsAt;
import stroom.pathways.shared.PathwaysDoc;
import stroom.pathways.shared.PathwaysResource;
import stroom.pathways.shared.RemoveConstraints;
import stroom.pathways.shared.RemoveNode;
import stroom.pathways.shared.RollbackNode;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.ChangedNode;
import stroom.pathways.shared.pathway.Constraint;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathUse;
import stroom.pathways.shared.pathway.Paths;
import stroom.pathways.shared.pathway.Pathway;
import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.query.api.TimeRange;
import stroom.query.api.TimeRanges;
import stroom.query.client.view.TimeRangeSelector;
import stroom.svg.client.SvgPresets;
import stroom.svg.shared.SvgImage;
import stroom.task.client.SimpleTask;
import stroom.task.client.TaskMonitor;
import stroom.task.client.TaskMonitorFactory;
import stroom.util.shared.NullSafe;
import stroom.widget.button.client.ButtonView;
import stroom.widget.customdatebox.client.ClientDateUtil;
import stroom.widget.menu.client.presenter.IconMenuItem;
import stroom.widget.menu.client.presenter.Item;
import stroom.widget.menu.client.presenter.Separator;
import stroom.widget.menu.client.presenter.ShowMenuEvent;
import stroom.widget.popup.client.presenter.PopupPosition;
import stroom.widget.tab.client.presenter.TabData;
import stroom.widget.tab.client.presenter.TabDataImpl;
import stroom.widget.tab.client.view.LinkTabBar;

import com.google.gwt.core.client.GWT;
import com.google.gwt.core.client.Scheduler;
import com.google.gwt.user.client.Timer;
import com.google.gwt.user.client.ui.Widget;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;
import com.gwtplatform.mvp.client.Layer;
import com.gwtplatform.mvp.client.LayerContainer;
import com.gwtplatform.mvp.client.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * One pathway open as a tab of its own. A tab rather than a dialog because reading a model is not a
 * question to be answered and dismissed — two can be held open side by side, and the drawing keeps
 * whatever the reader had scrolled to while they look at something else.
 */
public class PathwayEditPresenter
        extends ContentTabPresenter<PathwayEditView>
        implements CloseContentEvent.Handler {

    private static final PathwaysResource PATHWAYS_RESOURCE = GWT.create(PathwaysResource.class);

    private static final int STEP_MILLIS = 1500;
    /**
     * What the tab is called in the list of open tabs, and the type its synthetic doc ref carries.
     */
    private static final String TAB_TYPE = "Pathway";
    private static final double TREE_SHARE = 0.6;
    private static final double LOWER_SHARE = 0.4;

    private Pathway pathway;
    // What the tables were showing when the drawing was last made: the moment picked on the Changes or
    // Violations tab, and the path picked on the Paths tab. Each says whether a selection event needs
    // a model fetched or a path drawn that is not already on show. Written where the drawing is made rather than
    // where a row is clicked, so that a selection cleared without an event — which is how switching
    // tabs starts afresh — leaves nothing stale here to be compared against.
    private Long drawnChange;
    // The moment the drawing was asked for. Kept beside the change because a day has no change, so
    // two different days would otherwise read as the same position and the second would draw nothing.
    private NanoTime drawnAt;
    private PathUse drawnPath;
    // The document's locks, held so the constraint list can show a node or constraint lock weaker where
    // the document (or pathway) already denies what it locks.
    private PathwayLocks docLocks;
    private DocRef docRef;
    // The name the pathway was opened under, which is what changes to it are sent against. Held rather
    // than read off the model, so a tab can be labelled before the model it is waiting for arrives.
    private String name;
    // Told when a change to the model lands, so the list this was opened from can show the new size
    // and time.
    private Runnable changedHandler;
    // Whether the panels have been given their shares of the tab, which needs them laid out. Once
    // only, so that reading something else and coming back does not undo wherever the reader dragged
    // them to. The first model is held until then, so it is drawn against the room it ends up with.
    private boolean sized;
    private Runnable heldReply;

    private SimpleTask waiting;
    private TaskMonitor waitMonitor;
    // The span the tab is showing, and what the server sent back for it. One field rather than one
    // per reader, so the toolbar, the tables and the drawing cannot disagree about what is on screen.
    // Held as it was picked: a range is written as expressions, and resolving them happens where the
    // parser for them lives, which is not here.
    private TimeRange timeRange;
    private PathwayAsAt asAt;
    private FetchPathwayRequest asAtRequest;
    // Lags asAtRequest while the rows a range's drawing waits for are fetched.
    private FetchPathwayRequest drawnRequest;
    // What came back for the range with no change picked out. Kept so that letting go of a row does
    // not ask the server for something already in hand.
    private PathwayAsAt rangeAsAt;
    private FetchPathwayRequest rangeRequest;
    private int positionsAsked;
    private int rangesAsked;
    private FetchPathwayRequest constraintsRequest;
    private List<String> constraintsPath;
    private Map<String, Constraint> constraints;
    private int constraintsAsked;
    private List<String> listedPath;
    private final TimeRangeSelector timeRangeSelector = new TimeRangeSelector();
    private final PathwayTreePresenter pathwayTreePresenter;
    private final ConstraintListPresenter constraintListPresenter;
    private final NodeInfoPresenter nodeInfoPresenter;
    private final PathwayMutationListPresenter mutationListPresenter;
    private final PathwayPathListPresenter pathListPresenter;
    private final PathwayViolationListPresenter violationListPresenter;
    private final TabData changesTab = new TabDataImpl("Changes");
    private final TabData pathsTab = new TabDataImpl("Paths");
    private final TabData violationsTab = new TabDataImpl("Violations");
    private TabData selectedTab = changesTab;
    private boolean violationsDue;
    // The middle panel's own tabs, which say different things about one node rather than different
    // things about the pathway.
    private final TabData constraintsTab = new TabDataImpl("Constraints");
    private final TabData infoTab = new TabDataImpl("Node Info");
    // Whether a node is already waiting to be shown, so a run of selection changes draws once.
    private boolean nodePending;
    private final ButtonView playButton;
    private final ButtonView stopButton;
    private final Timer stepper = new Timer() {
        @Override
        public void run() {
            if (!mutationListPresenter.selectNextStop()) {
                // The end of the list. Nothing left to step to, so it stops rather than sitting there
                // firing at a selection that cannot move.
                stop();
            }
        }
    };
    private final RestFactory restFactory;
    private boolean readOnly = true;

    @Inject
    public PathwayEditPresenter(final EventBus eventBus,
                                final PathwayEditView view,
                                final PathwayTreePresenter pathwayTreePresenter,
                                final ConstraintListPresenter constraintListPresenter,
                                final NodeInfoPresenter nodeInfoPresenter,
                                final PathwayMutationListPresenter mutationListPresenter,
                                final PathwayPathListPresenter pathListPresenter,
                                final PathwayViolationListPresenter violationListPresenter,
                                final RestFactory restFactory) {
        super(eventBus, view);
        this.restFactory = restFactory;
        this.pathwayTreePresenter = pathwayTreePresenter;
        this.constraintListPresenter = constraintListPresenter;
        this.nodeInfoPresenter = nodeInfoPresenter;
        this.mutationListPresenter = mutationListPresenter;
        this.pathListPresenter = pathListPresenter;
        this.violationListPresenter = violationListPresenter;
        view.setTree(pathwayTreePresenter.getView());
        view.getNodeTabBar().addTab(constraintsTab);
        view.getNodeTabBar().addTab(infoTab);
        showNodeTab(constraintsTab);
        // One at a time rather than side by side. Each is a wide table of the whole pathway and none is
        // read while another is, so sharing the strip left each too narrow to read.
        view.getTabBar().addTab(changesTab);
        view.getTabBar().addTab(pathsTab);
        view.getTabBar().addTab(violationsTab);

        // At the far end of the tab's own toolbar, because it says what the whole tab is showing.
        view.addToolbarWidget(timeRangeSelector);

        // On the Changes toolbar, beside the buttons that open and close it. What they step through
        // is that list, so they sit with it rather than on the drawing they happen to animate.
        playButton = mutationListPresenter.getView().addButton(SvgPresets.RUN.title("Play"));
        stopButton = mutationListPresenter.getView().addButton(SvgPresets.STOP.title("Stop"));
        playButton.setVisible(false);
        stopButton.setVisible(false);
    }

    @Override
    protected void onBind() {
        super.onBind();
        // The end of the range picked is the moment the tab answers for. Asked of the server rather
        // than worked out here: the changes it is counted from are filed by the day their work ran,
        // so a date never promises an unbroken run of them.
        registerHandler(timeRangeSelector.addValueChangeHandler(e -> showOver(e.getValue())));

        // The whole tab asked for again over the range it is already showing - the model as well as
        // the rows, because the two are of one moment and refreshing one of them would leave a
        // drawing made from changes the table no longer lists.
        //
        // The paths come with the model, so the paths table's button asks for the same thing. That
        // table keeps its own narrowing when given the same pathway again, but not the path being
        // looked at.
        registerHandler(mutationListPresenter.getView().getRefreshButton().addClickHandler(e -> refresh()));
        registerHandler(pathListPresenter.getView().getRefreshButton().addClickHandler(e -> refresh()));
        registerHandler(violationListPresenter.getView().getRefreshButton().addClickHandler(e -> refresh()));
        // Adding, changing and removing a constraint, and setting a lock, are each sent to the server
        // there and then.
        constraintListPresenter.setRemoveHandler(this::removeConstraints);
        constraintListPresenter.setEditHandler(this::editConstraint);
        constraintListPresenter.setLocksHandler(this::editLocks);
        registerHandler(playButton.addClickHandler(e -> play()));
        registerHandler(stopButton.addClickHandler(e -> stop()));

        // What a reader can ask of a node, offered where the node is. Built here rather than on the
        // drawing because what it offers narrows the table beside it or removes the node from the
        // model, and the drawing knows nothing of either.
        pathwayTreePresenter.setNodeMenuHandler(this::showNodeMenu);

        mutationListPresenter.setNodeMenu(this::changeNodeItems);
        mutationListPresenter.setConstraintMenu(this::changeConstraintItems);

        registerHandler(pathwayTreePresenter.getSelectionModel()
                .addSelectionChangeHandler(e -> {
                    // Every table narrows itself to the node picked out on the drawing, so each is
                    // told each time that moves.
                    final PathNode selectedNode =
                            pathwayTreePresenter.getSelectionModel().getSelectedObject();
                    pathListPresenter.setSelectedNode(selectedNode);
                    mutationListPresenter.setSelectedNode(selectedNode);
                    violationListPresenter.setSelectedNode(selectedNode);
                    showConstraints();
                }));

        registerHandler(mutationListPresenter.getSelectionModel().addSelectionHandler(e -> showSelected()));
        registerHandler(violationListPresenter.getSelectionModel().addSelectionHandler(e -> showSelected()));
        registerHandler(pathListPresenter.getSelectionModel().addSelectionHandler(e -> {
            if (!Objects.equals(drawnPath, pathListPresenter.getSelectionModel().getSelected())) {
                showModel();
            }
        }));
        registerHandler(getView().getTabBar().addSelectionHandler(e -> showTab(e.getSelectedItem())));
        registerHandler(getView().getNodeTabBar()
                .addSelectionHandler(e -> showNodeTab(e.getSelectedItem())));
        registerHandler(getView().getTabBar().addShowMenuHandler(e -> getEventBus().fireEvent(e)));

        showTab(changesTab);

//        registerHandler(getView().getDetails().addClickHandler(e -> {
//            final Element target = e.getNativeEvent().getEventTarget().cast();
//            if (target != null) {
//                final Element node = ElementUtil.findParent(target, element ->
//                        NullSafe.isNonBlankString(element.getAttribute("uuid")), 3);
//                if (node != null) {
//                    final String uuid = node.getAttribute("uuid");
////                    AlertEvent.fireInfo(this, uuid, null);
//
//                    final PathNode pathNode = nodeMap.get(uuid);
//                    // Calculate min, max, average time.
//                    NanoTime min = NanoTime.ofSeconds(Long.MAX_VALUE);
//                    NanoTime max = NanoTime.ZERO;
//                    NanoTime sum = NanoTime.ZERO;
//                    final int count = pathNode.getSpans().size();
//
//                    final HtmlBuilder spanDetails = new HtmlBuilder();
//                    final CommonSpanBuilder commonSpanBuilder = new CommonSpanBuilder();
//                    for (final Span span : pathNode.getSpans()) {
//                        commonSpanBuilder.add(span);
//
//                        final NanoTime startTime = NanoTime.fromString(span.getStartTimeUnixNano());
//                        final NanoTime endTime = NanoTime.fromString(span.getEndTimeUnixNano());
//                        final NanoTime duration = endTime.diff(startTime);
//
//                        if (min.isGreaterThan(duration)) {
//                            min = duration;
//                        }
//                        if (max.isLessThan(duration)) {
//                            max = duration;
//                        }
//                        sum = sum.add(duration);
//                    }
//
//
//                    final Span commonSpan = commonSpanBuilder.build();
//                    final SafeHtml durations = getDurationsHtml(min, max, sum, count);
//                    spanDetails.div(div -> {
//                        div.append(durations);
//                    });
//                    spanDetails.div(div -> {
//                        div.append(getSpanHtml(commonSpan));
//                    });
//
////                    getView().setConstraints(HtmlBuilder.builder().div(d -> d.append(getConstraintsHtml(pathNode)),
////                            Attribute.className("pathway-constraints")).toSafeHtml());
//
//                    constraintListPresenter.setData(getConstraintList(pathNode), readOnly);
//
//
////                    getView().setSpans(HtmlBuilder.builder().div(d -> d.append(spanDetails.toSafeHtml()),
////                            Attribute.className("pathway-spans")).toSafeHtml());
//
//                    if (!Objects.equals(selected, node)) {
//                        if (selected != null) {
//                            selected.removeClassName("pathway-nodeName--selected");
//                        }
//                        selected = node;
//                        selected.addClassName("pathway-nodeName--selected");
//                    }
//                }
//            }
//        }));
    }


//
//    private SafeHtml getConstraintsHtml(final PathNode pathNode) {
//        final HtmlBuilder hb = new HtmlBuilder();
//
//        final Constraints constraints = pathNode.getConstraints();
//        if (constraints != null) {
//            if (constraints.getDuration() != null) {
//                append(hb, "Duration", constraints.getDuration().toString());
//            }
//            if (constraints.getFlags() != null) {
//                append(hb, "Flag", constraints.getFlags().toString());
//            }
//            if (constraints.getKind() != null) {
//                append(hb, "Kind", constraints.getKind().toString());
//            }
//            append(hb, "Attributes", "");
//
//            final Map<String, ConstraintValue> requiredAttributes = NullSafe.map(constraints.getRequiredAttributes());
//            final Map<String, ConstraintValue> optionalAttributes = NullSafe.map(constraints.getOptionalAttributes());
//            final Set<String> keys = new HashSet<>(requiredAttributes.keySet());
//            keys.addAll(optionalAttributes.keySet());
//            final List<String> sortedKeys = keys.stream().sorted().collect(Collectors.toList());
//            for (final String key : sortedKeys) {
//                final ConstraintValue required = requiredAttributes.get(key);
//                if (required != null) {
//                    hb.div(div ->
//                            append(div, key, required.toString()), Attribute.className("pathway-attributes"));
//                }
//                final ConstraintValue optional = optionalAttributes.get(key);
//                if (optional != null) {
//                    hb.div(div ->
//                            append(div, key, optional.toString()),
//                            Attribute.className("pathway-attributes-optional"));
//                }
//            }
//        }
//        return hb.toSafeHtml();
//    }
//
//    private SafeHtml getSpanHtml(final Span span) {
//        final HtmlBuilder hb = new HtmlBuilder();
//        if (span.getTraceId() != null) {
//            append(hb, "Trace Id", span.getTraceId());
//        }
//        if (span.getSpanId() != null) {
//            append(hb, "Span Id", span.getSpanId());
//        }
//        if (span.getTraceState() != null) {
//            append(hb, "Trace State", span.getTraceState());
//        }
//        if (span.getParentSpanId() != null) {
//            append(hb, "Parent Span Id", span.getParentSpanId());
//        }
//        if (span.getFlags() != -1) {
//            append(hb, "Flags", String.valueOf(span.getFlags()));
//        }
//        if (span.getName() != null) {
//            append(hb, "Name", span.getName());
//        }
//        if (span.getKind() != null) {
//            append(hb, "Kind", String.valueOf(span.getKind()));
//        }
////        if (span.getstartTimeUnixNano() != null) {
////
////        if (span.getendTimeUnixNano() != null) {
//
//        if (!NullSafe.isEmptyCollection(span.getAttributes())) {
//            append(hb, "Attributes", "");
//            hb.div(div -> {
//                for (final KeyValue keyValue : span.getAttributes()) {
//                    append(div, keyValue.getKey(), keyValue.getValue().toString());
//                }
//            }, Attribute.className("pathway-attributes"));
//        }
//        if (span.getDroppedAttributesCount() != -1) {
//            append(hb, "Dropped Attributes Count", String.valueOf(span.getDroppedAttributesCount()));
//        }
////        if (span.getevents() != null) {
//
//        if (span.getDroppedEventsCount() != -1) {
//            append(hb, "Dropped Events Count", String.valueOf(span.getDroppedEventsCount()));
//        }
////        if (span.getlinks() != null) {
//
//        if (span.getDroppedLinksCount() != -1) {
//            append(hb, "Dropped Links Count", String.valueOf(span.getDroppedLinksCount()));
//        }
//        if (span.getStatus() != null) {
//            append(hb, "Status", "");
//            hb.div(div -> {
//                if (span.getStatus().getCode() != null) {
//                    append(div, "Code", span.getStatus().getCode().toString());
//                }
//                if (span.getStatus().getMessage() != null) {
//                    append(div, "Message", span.getStatus().getMessage());
//                }
//            }, Attribute.className("pathway-attributes"));
//        }
//
//        return hb.toSafeHtml();
//    }
//
//    private void append(final HtmlBuilder hb, final String key, final String value) {
//        hb.div(div -> {
//            div.div(k -> k.append(key + ":"), Attribute.className("pathway-attributeKey"));
//            div.div(v -> v.append(value), Attribute.className("pathway-attributeValue"));
//        }, Attribute.className("pathway-attribute"));
//    }

//    private SafeHtml getDurationsHtml(final NanoTime min,
//                                      final NanoTime max,
//                                      final NanoTime sum,
//                                      final int count) {
//        final HtmlBuilder hb = new HtmlBuilder();
//        append(hb, "Calls", Integer.toString(count));
//        append(hb, "Min Duration", min.toString());
//        append(hb, "Max Duration", max.toString());
//        append(hb, "Average Duration",
//                new NanoTime(sum.getSeconds() / count, sum.getNanos() / count).toString());
//        return hb.toSafeHtml();
//    }

    // Steps on every second and a half, so the model can be watched changing rather than having to
    // be clicked through — long enough to take in what moved between one stop and the next, which is
    // the point of watching it. A trace where the change history reaches, a whole day where it does
    // not.
    private void play() {
        if (!mutationListPresenter.selectNextStop()) {
            // Nothing after the one picked, which is where a replay ends and where the top of the list
            // starts. Pressing play there means watch it again, so it goes back to the beginning
            // rather than doing nothing. Cleared without telling anyone: the step taken straight after
            // draws the model, and announcing the clearing first would draw it twice.
            mutationListPresenter.getSelectionModel().clear(false);
            if (!mutationListPresenter.selectNextStop()) {
                // Nothing ever taught this model and no day was given anything, so there is
                // nothing to watch.
                return;
            }
        }
        pathwayTreePresenter.setStepping(true);
        stepper.scheduleRepeating(STEP_MILLIS);
        showPlayButtons();
    }

    private void stop() {
        stepper.cancel();
        pathwayTreePresenter.setStepping(false);
        showPlayButtons();
    }

    // Narrowing the table to a node, or removing it, from the drawing. The node has already been
    // picked out by the time this runs, so every entry acts on the one the reader asked about.
    private void showNodeMenu(final PathNode node, final PopupPosition position) {
        if (node == null) {
            return;
        }
        // What the menu offers is what the table under it can do, so it follows whichever tab is up.
        final List<Item> items = new ArrayList<>(filterItems());
        // Not on the root, because removing that is deleting the pathway, which the list does.
        if (!readOnly && NullSafe.list(node.getNodePath()).size() > 1) {
            items.add(new Separator(10));
            items.add(new IconMenuItem.Builder()
                    .priority(11)
                    .icon(SvgImage.DELETE)
                    .text("Remove node")
                    .command(() -> confirmRemove(node))
                    .enabled(latest())
                    .build());
        }

        ShowMenuEvent
                .builder()
                .items(items)
                .popupPosition(position)
                .fire(this);
    }

    private void confirmRemove(final PathNode node) {
        final int under = count(node) - 1;
        final String what = under == 0
                ? "'" + node.getName() + "'"
                : "'" + node.getName() + "' and the " + under + " node(s) under it";
        ConfirmEvent.fire(this,
                "Remove " + what + " and any paths containing it from the model?",
                ok -> {
                    if (ok) {
                        removeNode(node);
                    }
                });
    }

    // Checked against the node's constraints as they stand now, which the current constraint is taken
    // from, so the server can refuse if a trace changes it before OK is pressed. The value and the
    // optional flag rolled back to are the ones the constraint had on the node at the end of the trace
    // or user action the change belongs to.
    private void confirmRollback(final PathwayMutation mutation,
                                 final PathwayAsAt current,
                                 final Map<String, Constraint> held,
                                 final Map<String, Constraint> was) {
        final PathNode node = nodeIn(current, mutation.getNodeUuid());
        final String nodeName = NullSafe.last(mutation.getNodePath());
        final String constraintName = mutation.getConstraint();
        if (node == null) {
            AlertEvent.fireWarn(this, "The constraint '" + constraintName + "' cannot be rolled back because the "
                                      + "node '" + nodeName + "' has been removed.",
                    null);
            return;
        }
        final Constraint constraint = NullSafe.get(was, map -> map.get(constraintName));
        if (constraint == null) {
            AlertEvent.fireWarn(this, "The constraint '" + constraintName + "' was not on node '" + nodeName
                                      + "' at this change.",
                    null);
            return;
        }
        final Constraint previous = NullSafe.get(held, map -> map.get(constraintName));
        if (constraint.equals(previous)) {
            AlertEvent.fireWarn(this, "The constraint '" + constraintName + "' on '" + node.getName() + "' is already "
                                      + describe(constraint) + ".",
                    null);
            return;
        }
        ConfirmEvent.fire(this,
                "Are you sure you want to rollback the constraint '" + constraintName + "' on node '"
                + node.getName() + "' to " + describe(constraint) + "?",
                ok -> {
                    if (ok) {
                        rollback(node, previous, constraint);
                    }
                });
    }

    private static String describe(final Constraint constraint) {
        return constraint.getValue() + (constraint.isOptional()
                ? ", optional"
                : ", required");
    }

    // Checked against the model and the node's constraints as they stand now, which the node's current
    // constraints are taken from, so the server can refuse if a trace changes them before OK is pressed.
    // The node goes back to how it stood at the end of the trace or user action the change belongs to,
    // as the model wound back to there says: the deleted nodes above it come back with it, and a newer
    // node of the same name standing where the first of them goes is replaced.
    private void confirmNodeRollback(final MutationRow row,
                                     final PathwayAsAt current,
                                     final PathwayAsAt then,
                                     final Map<String, Constraint> held,
                                     final Map<String, Constraint> was) {
        final PathwayMutation mutation = row.getMutation();
        final String nodeName = NullSafe.last(mutation.getNodePath());
        final List<PathNode> chain = new ArrayList<>();
        if (!chain(NullSafe.get(then, PathwayAsAt::getPathway, Pathway::getRoot), mutation.getNodeUuid(), chain)) {
            AlertEvent.fireWarn(this, "The node '" + nodeName + "' was not in the pathway at this change.",
                    null);
            return;
        }
        final PathNode node = nodeIn(current, mutation.getNodeUuid());
        final Map<String, Constraint> previous = node == null
                ? Collections.emptyMap()
                : NullSafe.map(held);
        if (node != null && previous.equals(NullSafe.map(was))) {
            AlertEvent.fireWarn(this, "The node '" + nodeName + "' already stands as it did at this change.",
                    null);
            return;
        }
        int first = 0;
        while (first < chain.size() && nodeIn(current, chain.get(first).getUuid()) != null) {
            first++;
        }
        final List<String> above = new ArrayList<>();
        for (int i = first; i < chain.size() - 1; i++) {
            above.add(chain.get(i).getName());
        }
        final List<String> path = first < chain.size()
                ? chain.get(first).getNodePath()
                : null;
        final PathNode inTheWay = path == null
                ? null
                : nodeIn(current, candidate -> path.equals(candidate.getNodePath()));
        final long toSequence = row.getSet().getLastSequence();
        ConfirmEvent.fire(this,
                "Are you sure you want to rollback node '" + nodeName + "' to how it stood at this change?"
                + (node == null
                        ? " It will be restored."
                        : "")
                + (above.isEmpty()
                        ? ""
                        : " It will also restore '" + String.join("', '", above) + "'.")
                + (inTheWay == null
                        ? ""
                        : " This replaces the current '" + inTheWay.getName() + "'."),
                ok -> {
                    if (ok) {
                        rollbackNode(mutation.getNodeUuid(), nodeName, previous, toSequence);
                    }
                });
    }

    // Whether the drawing is the pathway as it stands, which is what a removal or an edit acts on. The server
    // sends no layout, and folds nothing, only when that is what it sent; a node drawn as it was at an
    // earlier moment may already have been removed since.
    private boolean latest() {
        return asAt != null && !asAt.isFolded() && asAt.getLayout() == null;
    }

    // The model and the changes are both asked for again once it lands, because the removal added rows
    // to the one as well as changing the other. Asked for again on a refusal too: the model on show is
    // out of date, which is the reason the server gives one. Whatever opened the tab is told only when
    // the removal lands.
    private void removeNode(final PathNode node) {
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.removeNode(new RemoveNode(docRef, name, node.getUuid())))
                .onSuccess(removed -> {
                    if (Boolean.TRUE.equals(removed)) {
                        modelChanged();
                    } else {
                        AlertEvent.fireWarn(this, "'" + node.getName() + "' was not removed. It has "
                                               + "already been removed since this was drawn.",
                                null);
                    }
                    refresh();
                })
                .onFailure(new DefaultErrorHandler(this, null))
                .taskMonitorFactory(this)
                .exec();
    }

    // The model and the changes are asked for again whatever the answer, because a rollback adds a
    // change row and a refusal means the model on show is out of date.
    private void rollback(final PathNode node, final Constraint previous, final Constraint constraint) {
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.editConstraint(
                        new EditConstraint(docRef, name, node.getUuid(), previous, constraint)))
                .onSuccess(changed -> {
                    if (Boolean.TRUE.equals(changed)) {
                        modelChanged();
                    } else {
                        AlertEvent.fireWarn(this, "The constraint '" + constraint.getName() + "' on '"
                                                  + node.getName() + "' is already " + describe(constraint)
                                                  + ".",
                                null);
                    }
                    refresh();
                })
                .onFailure(error -> {
                    AlertEvent.fireError(this, reason(error.getMessage()), null);
                    refresh();
                })
                .taskMonitorFactory(this)
                .exec();
    }

    // The model and the changes are asked for again whatever the answer, because a rollback adds
    // change rows and a refusal means the model on show is out of date.
    private void rollbackNode(final String uuid,
                              final String nodeName,
                              final Map<String, Constraint> previous,
                              final long toSequence) {
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.rollbackNode(new RollbackNode(docRef, name, uuid, previous, toSequence)))
                .onSuccess(changed -> {
                    if (Boolean.TRUE.equals(changed)) {
                        modelChanged();
                    } else {
                        AlertEvent.fireWarn(this, "The node '" + nodeName + "' already stands as it did "
                                                  + "at this change.",
                                null);
                    }
                    refresh();
                })
                .onFailure(error -> {
                    AlertEvent.fireError(this, reason(error.getMessage()), null);
                    refresh();
                })
                .taskMonitorFactory(this)
                .exec();
    }

    private void removeConstraints(final List<String> names) {
        final PathNode node = shownNode();
        if (node == null) {
            return;
        }
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.removeConstraints(
                        new RemoveConstraints(docRef, name, node.getUuid(), names)))
                .onSuccess(removed -> {
                    if (Boolean.TRUE.equals(removed)) {
                        modelChanged();
                    } else {
                        AlertEvent.fireWarn(this, "The constraints were not removed from '"
                                                  + node.getName() + "'. The node has been removed, or "
                                                  + "the constraints have gone, since this was drawn.",
                                null);
                    }
                    refresh();
                })
                .onFailure(new DefaultErrorHandler(this, null))
                .taskMonitorFactory(this)
                .exec();
    }

    // A refusal passes the server's reason back to the dialog, or a fixed one where the server gave
    // none, and the model is asked for again either way: one the server refused an edit to is out of
    // date on screen.
    private void editConstraint(final Constraint previous,
                                final Constraint constraint,
                                final Runnable accepted,
                                final Consumer<String> refused) {
        final PathNode node = shownNode();
        if (node == null) {
            accepted.run();
            return;
        }
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.editConstraint(
                        new EditConstraint(docRef, name, node.getUuid(), previous, constraint)))
                .onSuccess(changed -> {
                    accepted.run();
                    if (Boolean.TRUE.equals(changed)) {
                        modelChanged();
                    }
                    refresh();
                })
                .onFailure(error -> {
                    refused.accept(reason(error.getMessage()));
                    refresh();
                })
                .taskMonitorFactory(this)
                .exec();
    }

    private void editLocks(final String constraint, final PathwayLocks locks) {
        final PathNode node = shownNode();
        if (node == null) {
            return;
        }
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.editLocks(new EditLocks(docRef, name, node.getUuid(), constraint, locks)))
                .onSuccess(changed -> {
                    if (Boolean.TRUE.equals(changed)) {
                        modelChanged();
                    }
                    refresh();
                })
                .onFailure(error -> {
                    AlertEvent.fireError(this, reason(error.getMessage()), null);
                    refresh();
                })
                .taskMonitorFactory(this)
                .exec();
    }

    // The server's reason for refusing a change, or a fixed one where it gave none.
    private static String reason(final String message) {
        return message == null || message.trim().isEmpty()
                ? "The change could not be made"
                : message;
    }

    private void modelChanged() {
        if (changedHandler != null) {
            changedHandler.run();
        }
    }

    private static int count(final PathNode node) {
        int count = 1;
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            count += count(child);
        }
        return count;
    }

    private static PathNode nodeIn(final PathwayAsAt asAt, final String uuid) {
        return nodeIn(asAt, node -> Objects.equals(uuid, node.getUuid()));
    }

    private static PathNode nodeIn(final PathwayAsAt asAt, final Predicate<PathNode> test) {
        final PathNode root = NullSafe.get(asAt, PathwayAsAt::getPathway, Pathway::getRoot);
        return root == null
                ? null
                : find(root, test);
    }

    private static boolean chain(final PathNode node, final String uuid, final List<PathNode> chain) {
        if (node == null) {
            return false;
        }
        chain.add(node);
        if (Objects.equals(uuid, node.getUuid())) {
            return true;
        }
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            if (chain(child, uuid, chain)) {
                return true;
            }
        }
        chain.remove(chain.size() - 1);
        return false;
    }

    private static PathNode find(final PathNode node, final Predicate<PathNode> test) {
        if (test.test(node)) {
            return node;
        }
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            final PathNode found = find(child, test);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private void showPlayButtons() {
        playButton.setVisible(!stepper.isRunning());
        stopButton.setVisible(stepper.isRunning());
    }

    // The model as it stood at the change or refused change being looked at, or as it stands now where
    // none is, and the constraints of the node picked out on it.
    private void showModel() {
        if (pathway == null) {
            return;
        }

        drawnChange = selectedSequence();
        drawnAt = selectedTime();
        drawnPath = pathListPresenter.getSelectionModel().getSelected();
        drawnRequest = asAtRequest;

        // Set before the model is read, because the nodes are picked out as the drawing is built. The
        // tab on show decides which selection picks them out, so a path left selected behind the
        // Changes tab does not keep marking the drawing while changes are being clicked through.
        if (pathsTab.equals(selectedTab)) {
            pathwayTreePresenter.setHighlightedPath(pathListPresenter.getSelectedNodePaths(),
                    pathListPresenter.getSelectedRunStarts(),
                    pathListPresenter.getSelectedHolds());
        } else {
            pathwayTreePresenter.setHighlighted(selectedNodePaths());
        }
        // The model on show is whatever came back for the moment asked for, and the figures with it.
        // Neither is worked out here: winding back needs an unbroken run of changes from the newest,
        // and the rows it needs are filed by the day their work ran rather than by when they were
        // learnt, so a date never promises one.
        final Pathway shown = NullSafe.getOrElse(asAt, PathwayAsAt::getPathway, pathway);

        // Everything the drawing is made from, in one go: the figures, the time ages are counted
        // back from, and the tree the nodes are placed from. All three come off what the server
        // sent, and in particular none of them is taken from anything this tab is holding - the
        // learner is still running, so a copy kept from when the tab was opened misses whatever has
        // been learnt since, and a node missing from the layout is never drawn at all.
        pathwayTreePresenter.setFigures(asAt);
        pathwayTreePresenter.read(NullSafe.get(shown, Pathway::getRoot) == null
                ? null
                : shown);

        // Which of a node's constraints the change being looked at moved is marked in the table beside
        // the drawing, and there may no longer be a change being looked at. Shown straight after the
        // read, which has already picked the node out again, so the table changes with the drawing
        // rather than a moment after it; and asked for rather than waited for, because a node that
        // has not moved brings no selection event.
        showSettledConstraints();
    }

    // A row at the moment already drawn is drawn again from the model in hand rather than fetched.
    // Fetching would put the same model back against a later clock, and a node is coloured by how long
    // since it last changed — so the whole drawing would come back older without anything having been
    // learnt. Several rows share one moment, such as the violations of one trace, and each still marks
    // its own node and constraint.
    private void showSelected() {
        if (Objects.equals(drawnChange, selectedSequence()) && Objects.equals(drawnAt, selectedTime())) {
            showModel();
        } else {
            showAtPosition(selectedTime(), selectedSequence());
        }
    }

    private NanoTime selectedTime() {
        return violationsTab.equals(selectedTab)
                ? NullSafe.get(selectedViolation(), PathwayViolation::getTime)
                : mutationListPresenter.getSelectedTime();
    }

    private Long selectedSequence() {
        return violationsTab.equals(selectedTab)
                ? NullSafe.get(selectedViolation(), PathwayViolation::getSequence)
                : mutationListPresenter.getSelectedSequence();
    }

    private PathwayViolation selectedViolation() {
        return violationListPresenter.getSelectionModel().getSelected();
    }

    // Nothing for the creating set, whose nodes were learnt rather than changed.
    private List<ChangedNode> selectedChanges() {
        if (violationsTab.equals(selectedTab)) {
            final PathwayViolation violation = selectedViolation();
            return violation == null
                    ? List.of()
                    : List.of(changedNode(violation.getNodePath(), violation.getConstraint()));
        }
        final MutationRow row = mutationListPresenter.getSelectionModel().getSelected();
        if (row == null || row.getSet().isCreating()) {
            return List.of();
        }
        if (row.isParent()) {
            return NullSafe.list(NullSafe.get(asAt, PathwayAsAt::getSetChanges));
        }
        final PathwayMutation mutation = row.getMutation();
        if (mutation == null) {
            return List.of();
        }
        return List.of(changedNode(mutation.getNodePath(), mutation.getConstraint()));
    }

    private static ChangedNode changedNode(final List<String> nodePath, final String constraint) {
        return new ChangedNode(nodePath, constraint == null
                ? List.of()
                : List.of(constraint));
    }

    private List<List<String>> selectedNodePaths() {
        final List<List<String>> paths = new ArrayList<>();
        for (final ChangedNode changed : selectedChanges()) {
            paths.add(changed.getNodePath());
        }
        return paths;
    }

    private Set<String> selectedConstraints(final List<String> path) {
        final Set<String> names = new HashSet<>();
        for (final ChangedNode changed : selectedChanges()) {
            if (path != null && path.equals(changed.getNodePath())) {
                names.addAll(NullSafe.list(changed.getConstraints()));
            }
        }
        return names;
    }

    private List<Item> filterItems() {
        if (changesTab.equals(selectedTab)) {
            return nodeFilterItems(mutationListPresenter.getFilter(), mutationListPresenter::setFilter,
                    "Show changes to the selected node", "Show every change");
        }
        if (violationsTab.equals(selectedTab)) {
            return nodeFilterItems(violationListPresenter.getFilter(), violationListPresenter::setFilter,
                    "Show violations of the selected node", "Show every violation");
        }
        return pathFilterItems();
    }

    // A change, made or refused, is to one node, so there is only the one thing to ask of it. There is
    // no counterpart to the paths menu's "avoiding", because the changes that were not made to a node
    // are not about that node at all.
    private List<Item> nodeFilterItems(final NodeFilter.Filter filter,
                                       final Consumer<NodeFilter.Filter> setFilter,
                                       final String narrow,
                                       final String every) {
        final List<Item> items = new ArrayList<>();
        items.add(new IconMenuItem.Builder()
                .priority(1)
                .icon(SvgImage.FILTER)
                .text(narrow)
                .command(() -> setFilter.accept(NodeFilter.Filter.SELECTED_NODE))
                .enabled(filter != NodeFilter.Filter.SELECTED_NODE)
                .build());
        items.add(new IconMenuItem.Builder()
                .priority(2)
                .icon(SvgImage.UNDO)
                .text(every)
                .command(() -> setFilter.accept(NodeFilter.Filter.OFF))
                .enabled(filter != NodeFilter.Filter.OFF)
                .build());
        return items;
    }

    // Offered on a change's node: the same node on the drawing. Greyed out where the drawing does not
    // show it - wound back to before the change that added it, or with the node removed.
    // On a change, and where the pathway can be edited, also setting the node back to how it stood at
    // the end of the trace or user action the change belongs to, whatever moment the drawing shows,
    // because the rollback is made to the model as it stands now.
    private List<Item> changeNodeItems(final MutationRow row) {
        final PathNode node = pathwayTreePresenter.findNode(row.getRow().getNodePath());
        final Item locate = new IconMenuItem.Builder()
                .icon(SvgImage.LOCATE)
                .text("Locate node")
                .command(() -> pathwayTreePresenter.showNode(node))
                .enabled(node != null)
                .build();
        final PathwayMutation mutation = row.getMutation();
        if (!readOnly && mutation != null && mutation.getNodeUuid() != null) {
            return List.of(locate, new IconMenuItem.Builder()
                    .icon(SvgImage.UNDO)
                    .text("Rollback node")
                    .command(() -> fetchRollback(row,
                            (current, then, held, was) -> confirmNodeRollback(row, current, then, held, was)))
                    .build());
        }
        return List.of(locate);
    }

    // Offered on a change's constraint: set it back to the value and optional flag it had at the end of
    // the trace or user action the change belongs to. Offered whatever moment the drawing shows,
    // because the rollback is made to the model as it stands now.
    private List<Item> changeConstraintItems(final MutationRow row) {
        final PathwayMutation mutation = row.getMutation();
        if (readOnly || mutation == null || mutation.getConstraint() == null || mutation.getNewValue() == null) {
            return List.of();
        }
        return List.of(new IconMenuItem.Builder()
                .icon(SvgImage.UNDO)
                .text("Rollback constraint")
                .command(() -> fetchRollback(row,
                        (current, then, held, was) -> confirmRollback(mutation, current, held, was)))
                .build());
    }

    // The node is found by its uuid, so a newer node of the same name is not taken for it.
    private void fetchRollback(final MutationRow row, final RollbackCheck check) {
        final ChangeSet set = row.getSet();
        final String uuid = row.getMutation().getNodeUuid();
        final FetchPathwayRequest now = new FetchPathwayRequest(docRef, name);
        final FetchPathwayRequest atChange = FetchPathwayRequest.atChange(docRef, name, upTo(set.getTime()),
                set.getLastSequence());
        fetch(now, current -> fetch(atChange, then ->
                fetchConstraints(now, nodeIn(current, uuid), held ->
                        fetchConstraints(atChange, nodeIn(then, uuid), was ->
                                check.check(current, then, held, was)))));
    }

    private List<Item> pathFilterItems() {
        final PathwayPathListPresenter.Filter filter = pathListPresenter.getFilter();
        final List<Item> items = new ArrayList<>();
        items.add(new IconMenuItem.Builder()
                .priority(1)
                .icon(SvgImage.FILTER)
                .text("Show paths through the selected node")
                .command(() -> pathListPresenter.setFilter(PathwayPathListPresenter.Filter.RUNNING_NODE))
                .enabled(filter != PathwayPathListPresenter.Filter.RUNNING_NODE)
                .build());
        items.add(new IconMenuItem.Builder()
                .priority(2)
                .icon(SvgImage.FILTER)
                .text("Show paths avoiding the selected node")
                .command(() -> pathListPresenter.setFilter(PathwayPathListPresenter.Filter.AVOIDING_NODE))
                .enabled(filter != PathwayPathListPresenter.Filter.AVOIDING_NODE)
                .build());
        items.add(new IconMenuItem.Builder()
                .priority(3)
                .icon(SvgImage.UNDO)
                .text("Show every path")
                .command(() -> pathListPresenter.setFilter(PathwayPathListPresenter.Filter.OFF))
                .enabled(filter != PathwayPathListPresenter.Filter.OFF)
                .build());
        return items;
    }

    private void showTab(final TabData tab) {
        if (tab == null) {
            return;
        }
        selectedTab = tab;
        getView().getTabBar().selectTab(tab);
        getView().getLayerContainer().show(listOn(tab));
        readViolations();

        // Stepping through the changes is driven by the list on the Changes tab, and the buttons that
        // start and stop it sit on that list's own toolbar. Left running behind another tab it would
        // go on picking changes with nothing on show to stop it.
        stop();

        // No table's selection says anything on another tab — a change or a refused one winds the
        // model back where a path picks nodes out of it as it stands — so the switch goes back to the
        // range's own model, already in hand, with nothing picked out. Cleared without telling anyone,
        // because the drawing below is the one the switch asked for rather than one of several.
        mutationListPresenter.getSelectionModel().clear(false);
        pathListPresenter.getSelectionModel().clear(false);
        violationListPresenter.getSelectionModel().clear(false);
        showAtPosition(null, null);
    }

    private Layer listOn(final TabData tab) {
        if (changesTab.equals(tab)) {
            return mutationListPresenter;
        }
        return violationsTab.equals(tab)
                ? violationListPresenter
                : pathListPresenter;
    }

    /**
     * Shows what is known about the node picked out on the drawing, once a change to the tree's
     * selection has settled.
     *
     * <p>Deferred and folded into one, because reading a pathway clears the selection and then picks
     * its root, which arrives here as two changes in a row. Acting on each empties both panels and
     * fills them again, and a table that empties is shorter than one that does not, so what sits
     * under it jumps for a state that never lasted long enough to read.
     */
    private void showConstraints() {
        if (nodePending) {
            return;
        }
        nodePending = true;
        Scheduler.get().scheduleDeferred(() -> {
            nodePending = false;
            showSettledConstraints();
        });
    }

    private PathNode shownNode() {
        final PathNode selected = pathwayTreePresenter.getSelectionModel().getSelectedObject();
        // A removed or not-yet-added node keeps its selection but is not on the drawing.
        return selected == null
                ? null
                : pathwayTreePresenter.findNode(selected.getNodePath());
    }

    private void showSettledConstraints() {
        final PathNode node = shownNode();
        // Taken from the drawing's figures so the drawing and Node Info cannot disagree.
        nodeInfoPresenter.setData(node,
                pathwayTreePresenter.getChange(node),
                pathwayTreePresenter.getUsage(node));
        if (!askedFor(pathOf(node))) {
            askConstraints(drawnRequest, node);
        }
        showHeld(node);
    }

    private boolean askedFor(final List<String> path) {
        return drawnRequest == constraintsRequest && Objects.equals(path, constraintsPath);
    }

    private void askConstraints(final FetchPathwayRequest request, final PathNode node) {
        final int asked = ++constraintsAsked;
        constraintsRequest = request;
        constraintsPath = pathOf(node);
        constraints = null;
        fetchConstraints(request, node, reply -> {
            if (asked == constraintsAsked) {
                constraints = reply;
                showHeld(shownNode());
            }
        });
    }

    private void showHeld(final PathNode node) {
        final List<String> path = pathOf(node);
        final boolean held = askedFor(path);
        if (!held && Objects.equals(path, listedPath)) {
            return;
        }
        listedPath = path;
        final Set<String> marked = selectedConstraints(path);
        final boolean refused = violationsTab.equals(selectedTab);
        constraintListPresenter.setData(node,
                held
                        ? constraints
                        : null,
                readOnly,
                !readOnly && latest(),
                refused
                        ? Collections.emptySet()
                        : marked,
                refused
                        ? marked
                        : Collections.emptySet(),
                locksAbove(node));
    }

    // From the drawing, which holds the node on show; the pathway field is not updated by showPosition.
    private PathwayLocks locksAbove(final PathNode node) {
        PathwayLocks above = PathwayLockDisplay.combine(docLocks, NullSafe.get(pathway, Pathway::getLocks));
        final List<String> path = NullSafe.list(pathOf(node));
        for (int i = 1; i < path.size(); i++) {
            final PathNode ancestor = pathwayTreePresenter.findNode(path.subList(0, i));
            above = PathwayLockDisplay.combine(above, NullSafe.get(ancestor, PathNode::getLocks));
        }
        return above;
    }

    private static List<String> pathOf(final PathNode node) {
        return NullSafe.get(node, PathNode::getNodePath);
    }

    // Only the selected one is built into the panel, so the other stops drawing rather than being
    // hidden behind it.
    private void showNodeTab(final TabData tab) {
        if (tab == null) {
            return;
        }
        getView().getNodeTabBar().selectTab(tab);
        getView().getNodeLayerContainer().show(infoTab.equals(tab)
                ? nodeInfoPresenter
                : constraintListPresenter);
    }

    /**
     * Opens one pathway over today. The model comes from {@code first} where one is given and it
     * replies with a model, and is otherwise fetched here.
     *
     * @param pathwaysDoc the document the pathway belongs to.
     * @param name        the name of the pathway to open.
     * @param readOnly    true if the pathway may not be changed from this tab.
     * @param first       where the first model is taken from, or null for the tab to fetch its own.
     */
    public void read(final PathwaysDoc pathwaysDoc,
                     final String name,
                     final boolean readOnly,
                     final Consumer<Consumer<PathwayAsAt>> first) {
        this.readOnly = readOnly;
        this.docRef = pathwaysDoc.asDocRef();
        this.docLocks = pathwaysDoc.getLocks();
        this.name = name;
        // The range picks which changes are listed and plotted, not how much of the model is
        // drawn: one ending now takes nothing off it.
        timeRangeSelector.setValue(TimeRanges.TODAY);
        showOver(TimeRanges.TODAY, first);
    }

    /**
     * Shows this tab's node and constraint locks against the document's locks as they now stand, for
     * when the document's locks change on another screen while this tab is open.
     */
    public void setDocLocks(final PathwayLocks docLocks) {
        this.docLocks = docLocks;
        showConstraints();
    }

    private void showOver(final TimeRange wanted) {
        showOver(wanted, null);
    }

    // A different range is a different set of rows, so both tables are rebuilt and the histogram
    // with them. The drawing answers for the latest time in it, which the server works out.
    private void showOver(final TimeRange wanted, final Consumer<Consumer<PathwayAsAt>> first) {
        timeRange = wanted;
        final int asked = ++rangesAsked;
        final FetchPathwayRequest request = FetchPathwayRequest.over(docRef, name, wanted);
        final Consumer<PathwayAsAt> onReply = reply -> whenSized(() -> {
            if (asked == rangesAsked) {
                show(request, reply);
            }
        });
        final Runnable own = () -> fetch(request, onReply);
        askConstraints(request, shownNode());
        if (first == null) {
            own.run();
        } else {
            waiting = new SimpleTask("Waiting for " + name);
            first.accept(reply -> {
                endWait();
                if (reply != null) {
                    onReply.accept(reply);
                } else if (asked == rangesAsked) {
                    own.run();
                }
            });
        }
    }

    // The tab runs its open callback before it hands this its task monitor factory.
    @Override
    public void setTaskMonitorFactory(final TaskMonitorFactory taskMonitorFactory) {
        super.setTaskMonitorFactory(taskMonitorFactory);
        if (waiting != null && waitMonitor == null) {
            waitMonitor = createTaskMonitor();
            waitMonitor.onStart(waiting);
        }
    }

    private void endWait() {
        if (waitMonitor != null) {
            waitMonitor.onEnd(waiting);
        }
        waiting = null;
        waitMonitor = null;
    }

    private void whenSized(final Runnable action) {
        if (sized) {
            action.run();
        } else {
            heldReply = action;
        }
    }

    private void onSized() {
        sized = true;
        final Runnable action = heldReply;
        heldReply = null;
        if (action != null) {
            action.run();
        }
    }

    // A row picked out of the table, or null to go back to the model as it stands. Only the drawing
    // moves: the row picked is still a row of the same table, so rebuilding it would take the
    // selection away and send the histogram back to where it started.
    private void showAtPosition(final NanoTime time, final Long sequence) {
        final int asked = ++positionsAsked;
        if (time == null && sequence == null) {
            // Nothing picked out, which is the range's own model - already fetched and still here.
            showPosition(rangeRequest, rangeAsAt);
            return;
        }
        // The moment as well as the change. The change says which one of the several a single trace
        // taught the model, and the moment says which week to look in for the ones that have moved
        // out of the shard. A day has only the moment, and is folded rather than wound back. A change
        // with no moment on it is still asked for by number, the way it was before either carried a
        // moment at all.
        final FetchPathwayRequest request = FetchPathwayRequest.atChange(docRef, name, upTo(time), sequence);
        askConstraints(request, shownNode());
        fetch(request, reply -> {
            if (asked == positionsAsked) {
                showPosition(request, reply);
            }
        });
    }

    // A range ending at the given moment, or null where there is no moment.
    private static TimeRange upTo(final NanoTime time) {
        return time == null
                ? null
                : new TimeRange(null, null, ClientDateUtil.toISOString(time.toEpochMillis()));
    }

    private void fetch(final FetchPathwayRequest request, final Consumer<PathwayAsAt> onSuccess) {
        if (docRef == null || name == null) {
            return;
        }
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.fetchPathway(request))
                .onSuccess(reply -> onSuccess.accept(NullSafe.get(reply, PathwayAsAt::withPaths)))
                .onFailure(new DefaultErrorHandler(this, null))
                .taskMonitorFactory(this)
                .exec();
    }

    private void fetchConstraints(final FetchPathwayRequest request,
                                  final PathNode node,
                                  final Consumer<Map<String, Constraint>> onSuccess) {
        if (node == null) {
            onSuccess.accept(null);
            return;
        }
        restFactory
                .create(PATHWAYS_RESOURCE)
                .method(res -> res.fetchConstraints(new FetchConstraintsRequest(request, node.getNodePath())))
                .onSuccess(onSuccess)
                .onFailure(new DefaultErrorHandler(this, null))
                .taskMonitorFactory(this)
                .exec();
    }

    private void refresh() {
        if (docRef == null || pathway == null) {
            return;
        }
        // Asks for the model and then, once it lands, the rows. One call rather than one apiece:
        // asking for the rows here as well would fetch them twice over.
        showOver(timeRange);
    }

    // What came back for a position, and the request it answers, which is the drawing and nothing else.
    private void showPosition(final FetchPathwayRequest request, final PathwayAsAt asAt) {
        this.asAtRequest = request;
        this.asAt = asAt;
        showModel();
    }

    private void show(final FetchPathwayRequest request, final PathwayAsAt asAt) {
        this.asAtRequest = request;
        this.asAt = asAt;
        this.rangeRequest = request;
        this.rangeAsAt = asAt;
        // Whatever came back, whichever moment it was asked for. Winding a model back replaces its
        // nodes and copies the rest of it across, so the paths, the sources and the name are the
        // pathway's current ones however far back the drawing reaches.
        final Pathway pathway = NullSafe.get(asAt, PathwayAsAt::getPathway);
        if (pathway == null) {
            return;
        }
        this.pathway = pathway;

        // Where the pathway has learnt from, which every table names its rows' stores by position in.
        // It comes with the model rather than from the configuration, so a store pointed elsewhere
        // since does not take its old rows' trace links with it.
        final List<String> sources = NullSafe.get(pathway.getPaths(), Paths::getSources);
        pathListPresenter.setSources(sources);
        mutationListPresenter.setSources(sources);
        violationListPresenter.setSources(sources);

        // The paths arrive on the pathway itself, so they are on show as soon as it is opened.
        pathListPresenter.setData(pathway);

        showPlayButtons();

        // Before the changes' read, which can draw at once and must not draw a violation this lets go of.
        violationsDue = true;
        readViolations();
        mutationListPresenter.read(docRef, pathway.getName(), timeRange, () ->
                showAtPosition(selectedTime(), selectedSequence()));
    }

    private void readViolations() {
        if (violationsDue && violationsTab.equals(selectedTab)) {
            violationsDue = false;
            violationListPresenter.read(docRef, pathway.getName(), timeRange);
        }
    }

    /**
     * Told whenever a change to the model sent from this tab lands, so whatever opened this can show
     * the pathway's new size and time.
     */
    public void setChangedHandler(final Runnable changedHandler) {
        this.changedHandler = changedHandler;
    }

    /**
     * Told each time the tab is opened, and sizes its panels until that has worked once; the first
     * model is shown once they have a size. A content tab is shown by being added to a layer rather
     * than put in a slot, so nothing calls the reveal a presenter would otherwise wait for.
     */
    public void onOpened() {
        // Retried on each opening, or a tab closed before it was laid out would never show its model.
        if (!sized) {
            // Three fifths of the height to the model and two to the tables under it. Set before
            // the width below, so that the model is first drawn against the room it actually ends
            // up with rather than against a height that is about to change under it.
            getView().setLowerShare(LOWER_SHARE);
            // Three fifths to the drawing, the rest to the constraints. The drawing wants all the
            // room it can have, but a constraint's value is a whole sql statement or a set of names
            // and is worth nothing cut off at the second word.
            getView().setTreeShare(TREE_SHARE, this::onSized);
        }
    }

    @Override
    public void onCloseRequest(final CloseContentEvent event) {
        // Nothing to step through once the tab has gone, and a clock left running would keep moving a
        // selection in a list nobody is looking at.
        stop();
        event.getCallback().closeTab(true);
    }

    @Override
    public String getLabel() {
        return name;
    }

    @Override
    public SvgImage getIcon() {
        return SvgImage.PATHWAYS_CHOICE;
    }

    @Override
    public String getType() {
        return TAB_TYPE;
    }


    private interface RollbackCheck {

        void check(PathwayAsAt current,
                   PathwayAsAt then,
                   Map<String, Constraint> held,
                   Map<String, Constraint> was);
    }

    public interface PathwayEditView extends View {

        /**
         * Puts a widget at the right of the toolbar, for the date the tab is showing.
         */
        void addToolbarWidget(Widget widget);

        void setLowerShare(double share);

        void setTreeShare(double share, Runnable onSized);

        void setTree(View view);

        /** The Changes, Paths and Violations tabs. */
        LinkTabBar getTabBar();

        LayerContainer getLayerContainer();

        /** The tabs over the middle panel, which are about the node picked out on the drawing. */
        LinkTabBar getNodeTabBar();

        LayerContainer getNodeLayerContainer();
    }
}
