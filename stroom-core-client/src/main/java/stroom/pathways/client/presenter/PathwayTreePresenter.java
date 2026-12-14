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

import stroom.data.grid.client.DefaultResources;
import stroom.pathways.client.presenter.PathwayLayout.PlacedNode;
import stroom.pathways.client.presenter.PathwayTreePresenter.PathwayTreeView;
import stroom.pathways.shared.PathwayAsAt;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.NodeChange;
import stroom.pathways.shared.pathway.NodeUsage;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.Pathway;
import stroom.svg.client.Preset;
import stroom.util.shared.NullSafe;
import stroom.widget.button.client.ButtonView;
import stroom.widget.popup.client.presenter.PopupPosition;
import stroom.widget.tab.client.view.GlobalResizeObserver;
import stroom.widget.util.client.ElementUtil;
import stroom.widget.util.client.MySingleSelectionModel;

import com.google.gwt.dom.client.Element;
import com.google.gwt.dom.client.NativeEvent;
import com.google.gwt.dom.client.Style.Position;
import com.google.gwt.event.dom.client.ContextMenuEvent;
import com.google.gwt.safehtml.shared.SafeHtmlUtils;
import com.google.gwt.user.client.ui.HTML;
import com.google.gwt.user.client.ui.Widget;
import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;
import com.gwtplatform.mvp.client.MyPresenterWidget;
import com.gwtplatform.mvp.client.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;

public class PathwayTreePresenter
        extends MyPresenterWidget<PathwayTreeView> {

    // Once while stepping, because the next step arrives before a longer run has finished.
    private static final int CHANGE_RUNS = 5;
    private static final int STEPPING_CHANGE_RUNS = 1;

    private final PathwayViewport viewport;
    // Told when a node is asked about on the drawing, so whoever knows what can be done with one can
    // offer it. Not decided here: this draws the model and says what was picked, and what a reader may
    // do with a node belongs with the things that would do it.
    private BiConsumer<PathNode, PopupPosition> nodeMenuHandler;
    private boolean blanked;
    private String wantedSelection;
    // Whether the last drawing asked for was not made, because the panel had no size, which is what a
    // panel on a tab nobody is looking at measures. Made when the panel has one, rather than on every
    // showing, so a reader who zoomed in and looked at something else keeps the drawing where they
    // left it.
    private boolean skipped;
    private boolean stepping;

    private final HTML html;
    private final MySingleSelectionModel<PathNode> selectionModel = new MySingleSelectionModel<PathNode>();
    private final PathwayGraphRenderer renderer = new PathwayGraphRenderer();
    private final PathwayCanvas canvas = new PathwayCanvas();
    // What the server worked out for the moment on show: how much each node had changed and when it
    // last did, by uuid. Never read off the node here: the node holds those as they stand now, and
    // only the server can say what they were at the moment on show.
    //
    // The two below are read off it and set with it, never apart - a drawing given some of them and
    // not the others draws a wrong picture rather than no picture. The time ages are counted back
    // from, and the tree the nodes are placed in.
    private PathwayAsAt figures;
    private long asAt;
    private PathNode layout;
    private final Map<String, String> spots = new HashMap<>();
    // Nodes to draw attention to, each path key against every place it takes in the order they were
    // figures in — every place, because a walk can reach one node more than once. Held rather than
    // applied once, because the drawing is rebuilt whenever the model is.
    private Map<String, List<Integer>> highlighted = Collections.emptyMap();
    // Whether what is picked out is a walk, which is shown one node after another and once, rather
    // than a change, which moved every node it touched at the same moment.
    private boolean highlightedPath;
    // Which runs of work that happened at the same time begin at each node, against the moment each
    // begins at. By node uuid, which is how the line into it is found.
    private Map<String, List<int[]>> runStarts = Collections.emptyMap();
    private List<Integer> holds = Collections.emptyList();
    private boolean showKey;
    // Where to ask for the changes if nothing hands them over. The view around this one may already
    // hold them, in which case it gives them and nothing is fetched.

    private Pathway pathway;
    private PathNode selectedNode;
    private final Map<String, PathNode> nodeMap = new HashMap<>();

    @Inject
    public PathwayTreePresenter(final EventBus eventBus,
                                final PathwayTreeView view,
                                final DefaultResources resources) {
        super(eventBus, view);
        html = new HTML();
        html.addStyleName("max");
        // What the graph's key and the canvas a drawing is painted on are placed against. The drawing
        // inside scrolls and is scaled; neither of those does, so they hang off the panel rather than
        // off the drawing.
        html.getElement().getStyle().setPosition(Position.RELATIVE);
        viewport = new PathwayViewport(html, canvas);
        viewport.setArea(renderer::drawnArea);
        view.setDataWidget(html);
    }

    @Override
    protected void onBind() {
        // A drawing asked for while the panel had no size is made once it has one. Watched here rather
        // than waiting to be told: what matters is the panel having a size, and nothing above knows
        // that better than the panel does — a tab behind another measures nothing whichever way it
        // came to be hidden. A painted drawing keeps its zoom and the point in the middle of the view.
        GlobalResizeObserver.addListener(html.getElement(), element -> {
            if (skipped && sized()) {
                refresh(false);
            } else if (canvas.shown() && sized()) {
                viewport.resized();
            }
        });

        super.onBind();
        registerHandler(html.addMouseDownHandler(e -> {
            // Not from the buttons sitting over the drawing: they are there to be pressed.
            if (isControl(e.getNativeEvent().getEventTarget().cast())) {
                return;
            }
            viewport.startDrag(e.getClientX(), e.getClientY());
        }));

        registerHandler(html.addMouseMoveHandler(e -> {
            viewport.drag(e.getClientX(), e.getClientY());
            if (canvas.shown()) {
                canvas.pointer(e.getClientX(), e.getClientY());
            }
        }));

        // The wheel scales the drawing rather than scrolling it. The browser's own answer is refused,
        // or the panel would scroll as well as scale.
        registerHandler(html.addMouseWheelHandler(e -> {
            e.preventDefault();
            if (e.isNorth()) {
                viewport.zoomIn(e.getClientX(), e.getClientY());
            } else {
                viewport.zoomOut(e.getClientX(), e.getClientY());
            }
        }));

        // A closer look at whatever was double clicked. The two clicks inside it still do what a click
        // does, so a node is picked out as well as moved in on, which is what someone double clicking
        // a node is asking for.
        registerHandler(html.addDoubleClickHandler(e -> {
            if (isControl(e.getNativeEvent().getEventTarget().cast())) {
                return;
            }
            viewport.zoomIn(e.getClientX(), e.getClientY());
        }));

        // A tab shown again shows the drawing as its marks leave it, not part way through a walk.
        registerHandler(html.addAttachHandler(e -> {
            if (!e.isAttached()) {
                canvas.settle();
            }
        }));
        registerHandler(html.addMouseUpHandler(e -> viewport.endDrag()));

        registerHandler(html.addClickHandler(e -> {
            // A drag ends in a click. Selecting whatever the pointer happened to come to rest on would
            // be a surprise, so the click that ends one is let go.
            if (viewport.wasDragged()) {
                return;
            }

            final Element target = e.getNativeEvent().getEventTarget().cast();
            if (target == null) {
                return;
            }

            // The drawing carries its own controls, so a click is theirs before it is a node's.
            final Element button = ElementUtil.findParent(target, element ->
                    NullSafe.isNonBlankString(element.getId()), 3);
            if (button != null && onControl(button.getId())) {
                return;
            }

            pick(e.getNativeEvent());
        }));

        // Asking about a node on the drawing. The node is picked out first, because everything offered
        // acts on whatever is picked and a menu over a node the reader had not chosen would act
        // somewhere else. The browser's own menu is refused: what it offers over a drawing is nothing
        // anyone wants here. Away from a node it is left alone.
        registerHandler(html.addDomHandler(e -> {
            if (nodeMenuHandler == null) {
                return;
            }
            final PathNode picked = pick(e.getNativeEvent());
            if (picked == null) {
                return;
            }
            e.preventDefault();
            e.stopPropagation();
            nodeMenuHandler.accept(picked, new PopupPosition(
                    e.getNativeEvent().getClientX(), e.getNativeEvent().getClientY()));
        }, ContextMenuEvent.getType()));
    }

    private PathNode pick(final NativeEvent event) {
        final PlacedNode hit = canvas.shown()
                ? canvas.nodeAt(event.getClientX(), event.getClientY())
                : null;
        final PathNode node = hit == null
                ? null
                : nodeMap.get(hit.uuid());
        if (node != null) {
            select(node);
        }
        return node;
    }

    @Override
    protected void onUnbind() {
        GlobalResizeObserver.removeListener(html.getElement());
        super.onUnbind();
    }

    // The drawing's own buttons, which are the only things on it carrying an id.
    private static boolean isControl(final Element target) {
        return target != null && ElementUtil.findParent(target, element ->
                NullSafe.isNonBlankString(element.getId()), 3) != null;
    }

    // Painted again with the outline moved rather than rebuilt, which would lose where the view is scrolled to.
    private void select(final PathNode pathNode) {
        if (Objects.equals(uuid(selectedNode), uuid(pathNode))) {
            return;
        }

        canvas.select(pathNode == null
                ? null
                : spot(pathNode));
        viewport.repaint();

        selectedNode = pathNode;
        if (pathNode == null) {
            selectionModel.clear();
        } else {
            selectionModel.setSelected(pathNode, true);
        }
    }

    // @return whether the click was on one of the drawing's own controls rather than on the drawing.
    private boolean onControl(final String id) {
        return renderer.onControl(id, new PathwayControls() {
            @Override
            public void zoomIn() {
                viewport.zoomIn();
            }

            @Override
            public void zoomOut() {
                viewport.zoomOut();
            }

            @Override
            public void zoomToExtent() {
                viewport.zoomToExtent();
            }

            @Override
            public void toggleLegend() {
                // Drawn again rather than opened in place: the drawing owns its own markup, and it is
                // rebuilt on every step through the history anyway.
                showKey = !showKey;
                refresh(true);
            }
        });
    }

    /**
     * The node at this path in the model on show, or null where the model on show holds none there.
     */
    public PathNode findNode(final List<String> path) {
        for (final PathNode node : nodeMap.values()) {
            if (Objects.equals(node.getNodePath(), path)) {
                return node;
            }
        }
        return null;
    }

    /**
     * Picks the node out, as clicking it would, and puts it in the middle of the view — zoomed in to
     * the size it is drawn at where the drawing is shown smaller, so it can be read.
     */
    public void showNode(final PathNode node) {
        final String spot = spot(node);
        select(node);
        if (canvas.shown() && canvas.area(spot) != null) {
            viewport.focus(() -> canvas.area(spot));
        }
    }

    /**
     * Whether the model is being stepped through rather than looked at a change at a time. What
     * changed is marked once and left, instead of going on drawing the eye to a node that is about
     * to be replaced.
     */
    public void setStepping(final boolean stepping) {
        this.stepping = stepping;
    }

    public void setNodeMenuHandler(final BiConsumer<PathNode, PopupPosition> nodeMenuHandler) {
        this.nodeMenuHandler = nodeMenuHandler;
    }

    public void read(final Pathway pathway) {
        // Reading the same pathway again is the model being wound back, and the reader is looking at
        // the same tree, so it stays where they left it. A different pathway starts at the top.
        final boolean samePathway = this.pathway != null
                                    && pathway != null
                                    && Objects.equals(this.pathway.getName(), pathway.getName());

        if (!samePathway) {
            // A different model, which may be a different size altogether. Keeping the zoom set for
            // the last one would show this one at whatever suited that, so it opens showing all of
            // itself instead.
            viewport.fitOnNextDraw();
        }

        // Whether there is a node to go back to. A reader stepping through the model's changes has
        // one and keeps it; one who has just been handed this model has none, whether or not it is
        // the same model they were shown last time.
        final boolean nothingSelected = selectedNode == null && wantedSelection == null;

        this.pathway = pathway;
        refresh(samePathway);
        if (!samePathway || nothingSelected) {
            // The root is the one node every model has, and what the whole pathway is named after, so
            // a model just opened has it picked out rather than nothing.
            selectRoot();
        }
    }

    /**
     * The nodes to draw attention to when the model is next read — the ones a change being looked at
     * touched. They are picked out for a moment rather than marked, because it is what just happened
     * that is worth seeing, not a state the node is in.
     *
     * <p>All at once, because a change moved all of them at the same moment. A path did not, and has
     * {@link #setHighlightedPath(List, Map)} instead.
     */
    public void setHighlighted(final List<List<String>> paths) {
        highlighted = new HashMap<>();
        highlightedPath = false;
        runStarts = Collections.emptyMap();
        holds = Collections.emptyList();
        // All at one moment, so one place each and all of them the same.
        NullSafe.list(paths).forEach(path -> highlighted.putIfAbsent(key(path), Collections.singletonList(0)));
    }

    /**
     * The nodes a path ran, in the sequence it ran them. Picked out one after another rather than
     * together, so the walk can be followed rather than only seen.
     */
    public void setHighlightedPath(final List<List<List<String>>> moments,
                                    final Map<String, List<int[]>> runStarts,
                                    final List<Integer> holds) {
        highlighted = new HashMap<>();
        highlightedPath = true;
        this.runStarts = NullSafe.map(runStarts);
        this.holds = NullSafe.list(holds);
        // Which moments of the walk each node lights at. A node the walk comes back to is held off
        // twice and lights at both; everything sharing a moment lights at once, which is how work that
        // ran at the same time is shown to have done so rather than reading as a sequence.
        final List<List<List<String>>> list = NullSafe.list(moments);
        for (int i = 0; i < list.size(); i++) {
            final int moment = i;
            NullSafe.list(list.get(i)).forEach(path ->
                    highlighted.computeIfAbsent(key(path), k -> new ArrayList<>()).add(moment));
        }
    }

    /**
     * How often the model has been taught something about one node, and when it last was, as at the
     * point the drawing is showing. Taken from the same figures the picture is made from, so the two
     * cannot disagree.
     */
    public NodeChange getChange(final PathNode node) {
        return node == null || figures == null
                ? null
                : figures.getChanges().get(node.getUuid());
    }

    NodeUsage getUsage(final PathNode node) {
        if (node == null) {
            return null;
        }
        return PathwayLayout.usage(node, figures == null
                ? Collections.emptyMap()
                : figures.getUsage());
    }

    /**
     * Everything the drawing is made from, as the server worked it out for the moment being shown:
     * how large and how old each node is drawn, the time those ages are counted back from, and the
     * tree the nodes are placed in.
     *
     * <p>All of it from the one answer, and all of it set here. Taken apart into a call each, a
     * screen that made some of those calls and not the others drew a wrong picture rather than no
     * picture - which is what the pathways document page did, drawing every node grey because
     * nothing had told it what time to count back from.
     *
     * <p>Not counted here. The changes the figures come from are filed by the day their work ran, so
     * a date never promises an unbroken run of them, and counting down to a moment would mean reading
     * every change at or below it.
     */
    public void setFigures(final PathwayAsAt asAt) {
        figures = asAt;

        // Where the nodes go. A model with nodes missing from it - wound back, or folded out of day
        // records - is laid out from the tree the server sends with it, so that what is left stays
        // where it was. A whole model is its own layout and the server sends none. With nothing
        // selected there is no model, so there is no layout either.
        final PathNode sent = NullSafe.get(asAt, PathwayAsAt::getLayout);
        this.layout = sent != null
                ? sent
                : NullSafe.get(asAt, PathwayAsAt::getPathway, Pathway::getRoot);
        spots.clear();
        addSpots(layout);

        // The moment the drawing describes, which the server states on every answer. How long ago a
        // node changed is measured from here, so winding back an hour does not age every node by an
        // hour, and a drawing left on screen does not quietly age against the clock in the browser.
        this.asAt = NullSafe.getOrElse(asAt, PathwayAsAt::getAsAt, NanoTime::toEpochMillis, 0L);
    }

    private static String key(final List<String> path) {
        return String.join("\u0000", NullSafe.list(path));
    }

    private void addSpots(final PathNode node) {
        if (node != null) {
            spots.put(key(node.getNodePath()), node.getUuid());
            NullSafe.list(node.getChildren()).forEach(this::addSpots);
        }
    }

    private String spot(final PathNode node) {
        return spots.getOrDefault(key(node.getNodePath()), node.getUuid());
    }

    private void selectRoot() {
        final PathNode root = NullSafe.get(pathway, Pathway::getRoot);
        if (root != null) {
            if (waiting() || skipped) {
                // Nothing of this model is drawn, so nothing is picked out. Remembered, and done once
                // there is.
                wantedSelection = spot(root);
            } else {
                reselect(spot(root));
            }
        }
    }

    // Whether the figures the drawing is made from have arrived. Drawn without them, every node
    // would appear at its smallest in the colour of never having changed, and then jump.
    private boolean waiting() {
        return figures == null;
    }

    private void reselect(final String uuid) {
        if (uuid != null) {
            final PathNode node = nodeMap.get(uuid);
            if (node != null) {
                select(node);
            }
        }
    }

    private static String uuid(final PathNode pathNode) {
        return pathNode == null
                ? null
                : pathNode.getUuid();
    }

    // Draws the whole thing, or nothing until there are figures to draw it from and a panel with a
    // size to draw it in. Only a new pathway needs this; selecting a node does not.
    private void refresh(final boolean keepScroll) {
        // Where what was selected is drawn, so it can be picked out again once the drawing has been
        // rebuilt. Kept here rather than at each place that redraws: a spot is found by path, so the
        // same spot is picked out whichever node of that name stands there, and a redraw that forgot
        // to put the selection back would leave the node marked in one place and not in the other.
        // With nothing selected, whatever was already waiting to be picked out is kept: a second
        // drawing asked for before the first was made has nothing on show to remember, and taking
        // that as the answer would forget the node the first one asked for.
        if (selectedNode != null) {
            wantedSelection = spot(selectedNode);
        }
        selectedNode = null;
        nodeMap.clear();

        if (pathway != null && pathway.getRoot() != null) {
            addNode(pathway.getRoot());
        }

        // A drawing that says how much each node has changed cannot be made before that is known.
        // Drawn anyway, every node would appear at its smallest and in the colour of never having
        // changed, and then jump as the answer arrived. Nothing is better than something wrong, so
        // nothing is drawn until the changes arrive, and whichever node is to be picked out waits
        // with it.
        if (waiting()) {
            html.setHTML(SafeHtmlUtils.EMPTY_SAFE_HTML);
            blanked = true;
            selectionModel.clear();
            return;
        }

        // The selection is left alone so that nothing listening to it is told of a change.
        if (!sized()) {
            skipped = true;
            viewport.fitOnNextDraw();
            return;
        }

        // Whatever the caller says, after an emptied panel or a drawing not made, what is on the
        // screen is not the drawing before this one, so this opens where a first drawing opens
        // rather than where the last one shown was left.
        final boolean keep = keepScroll && !blanked && !skipped;
        blanked = false;
        skipped = false;

        // Either what was on show a moment ago, kept at the top, or what was asked for while there was
        // nothing to show it on.
        final String restore = wantedSelection;
        wantedSelection = null;

        // Used twice: the drawing is made faint around the nodes a path ran, and those nodes are
        // marked on it.
        final Map<String, List<Integer>> wanted = wanted();
        final RenderRequest request = request(wanted);
        final PathwayMarks marks = highlightedPath && !wanted.isEmpty()
                ? PathwayMarks.walked(wanted, runStarts, holds)
                : PathwayMarks.changed(wanted.keySet(), stepping
                        ? STEPPING_CHANGE_RUNS
                        : CHANGE_RUNS);

        // Changed in place where the drawing on the screen is of the same model laid out the same
        // way, which is what stepping through the history is: only how large each node is, what
        // colour it is and whether it is there yet moves between one step and the next. Rebuilding it
        // every step throws away the element the reader scrolled, so the scroll and the scale have to
        // be taken off and put back, and every fade starts again — which is what makes a replay hard
        // to watch. The canvas says whether it managed it; anything else falls through to making the
        // lot again, which is always right.
        final boolean changedInPlace = keep && canvas.shown() && step(request, marks);
        if (!changedInPlace) {
            // The element that scrolls is the one being rebuilt below, so where it had got to has to
            // be taken off it first and put back on the one that replaces it.
            viewport.beforeDraw();
            html.setHTML(renderer.renderFrame(request));
            canvas.show(html.getElement(), renderer.layout(), request.getZoom(), marks);
            viewport.afterDraw(keep, this::rootArea);
        }
        selectionModel.clear();
        reselect(restore);
    }

    private boolean step(final RenderRequest request, final PathwayMarks marks) {
        final PathwayLayout layout = renderer.relay(request);
        if (layout == null || !canvas.step(layout, marks)) {
            return false;
        }
        viewport.repaint();
        return true;
    }

    private RenderRequest request(final Map<String, List<Integer>> wanted) {
        return new RenderRequest(pathway, layout,
                figures.getChanges(),
                figures.getUsage(),
                // The moment the server answered for, never the clock here - see setFigures.
                asAt,
                figures.getChangeCeiling(),
                figures.getUsageCeiling(),
                showKey,
                // Only a path says which nodes did not run. A change touched the nodes it touched
                // and says nothing about the rest, so nothing is faded for one.
                highlightedPath
                        ? wanted.keySet()
                        : Collections.emptySet(),
                viewport.scale());
    }

    private boolean sized() {
        return html.getOffsetWidth() > 0 && html.getOffsetHeight() > 0;
    }

    // What a new drawing is centred on: the root's circle. Looked up when centring runs rather than when
    // the drawing is made, because centring waits for the browser to lay the drawing out and it may be
    // replaced first.
    private DrawnArea rootArea() {
        final PathNode root = layout == null
                ? NullSafe.get(pathway, Pathway::getRoot)
                : layout;
        return root == null || !canvas.shown()
                ? null
                : canvas.area(root.getUuid());
    }

    // The nodes being picked out, by the uuid each is drawn under and where each comes in the order.
    private Map<String, List<Integer>> wanted() {
        if (highlighted.isEmpty()) {
            return Collections.emptyMap();
        }
        final Map<String, List<Integer>> wanted = new HashMap<>();
        nodeMap.values().forEach(node -> {
            final List<Integer> places = highlighted.get(key(node.getNodePath()));
            if (places != null) {
                wanted.put(spot(node), places);
            }
        });
        return wanted;
    }

    private void addNode(final PathNode node) {
        nodeMap.put(spot(node), node);
        NullSafe.list(node.getChildren()).forEach(this::addNode);
    }

    public MySingleSelectionModel<PathNode> getSelectionModel() {
        return selectionModel;
    }

    public interface PathwayTreeView extends View {

        ButtonView addButton(Preset preset);

        void addButton(ButtonView buttonView);

        void setDataWidget(Widget widget);
    }
}
