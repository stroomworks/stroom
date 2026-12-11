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

import stroom.pathways.client.presenter.PathwayLayout.Box;
import stroom.pathways.client.presenter.PathwayLayout.PlacedLine;
import stroom.pathways.client.presenter.PathwayLayout.PlacedNode;
import stroom.pathways.client.presenter.PathwayLayout.Size;
import stroom.pathways.client.presenter.PathwayMarks.Badge;
import stroom.pathways.client.presenter.PathwayStep.BadgeNow;
import stroom.pathways.client.presenter.PathwayStep.LineNow;
import stroom.pathways.client.presenter.PathwayStep.NodeNow;
import stroom.pathways.client.presenter.PathwayStep.Pulse;
import stroom.util.shared.NullSafe;
import stroom.widget.util.client.ElementUtil;

import com.google.gwt.canvas.dom.client.CanvasGradient;
import com.google.gwt.canvas.dom.client.Context2d;
import com.google.gwt.canvas.dom.client.Context2d.Composite;
import com.google.gwt.canvas.dom.client.Context2d.LineCap;
import com.google.gwt.canvas.dom.client.Context2d.TextAlign;
import com.google.gwt.canvas.dom.client.Context2d.TextBaseline;
import com.google.gwt.core.client.Duration;
import com.google.gwt.dom.client.CanvasElement;
import com.google.gwt.dom.client.Document;
import com.google.gwt.dom.client.Element;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;

/**
 * A pathway drawing painted on one canvas the size of the panel, rather than built as an element for
 * every node and line. Paints only the part of a {@link PathwayStep} in view, at the zoom and place it
 * is told.
 */
final class PathwayCanvas {

    private static final String CLASS_NAME = "pathway-graph-surface";
    private static final String OVER_NODE_CLASS = "pathway-graph-surface--node";
    private static final int NAME_GAP = 6;
    private static final int NAME_WIDTH = 110;
    private static final String ELLIPSIS = "…";
    private static final String SELECTED_COLOUR = "#ffffff";
    private static final String SELECTED_TEXT_COLOUR = "--navigation__text-color--selected";
    private static final int SELECTED_OFFSET = 1;
    private static final String WALK_RGB = "255, 77, 200";
    private static final String WALK_COLOUR = "rgb(" + WALK_RGB + ")";
    private static final int OUTLINE_WIDTH = 3;
    private static final String VEIL_COLOUR = "--control__background-color";
    private static final int BADGE_RADIUS = 11;
    private static final int BADGE_WIDTH = 32;
    private static final int BADGE_BORDER = 2;
    private static final double BADGE_REACH = (BADGE_WIDTH / 2.0) + BADGE_BORDER;
    private static final double MOST_CHANGED = 0.5;
    // The browser's soft edges reach past what is drawn, so an item that close to an area is redrawn in it.
    private static final int EDGE_PIXELS = 2;
    private static final String BADGE_FILL = "rgb(255, 255, 255)";
    private static final String BADGE_TEXT = "700 13px ";
    private static final String BADGE_TEXT_COLOUR = "rgb(0, 0, 0)";

    private final CanvasElement element;
    private final Context2d context;
    private final CanvasElement scratch;
    private final Context2d scratchContext;
    private final CanvasElement spare;
    private final Context2d spareContext;
    private final Map<String, Name> names = new HashMap<>();
    private PathwayStep step;
    private String namesFont;
    private String namesColour;
    private String selectedColour;
    private String veilColour;
    private String badgesFont;
    private double namesMiddle;
    private String selected;
    private String hovered;
    private boolean pointed;
    private int pointerX;
    private int pointerY;
    private double ratio;
    private double zoom;
    private double left;
    private double top;
    private double painted;
    private boolean still;
    private boolean stale = true;
    private double badgeReach = BADGE_REACH;

    PathwayCanvas() {
        element = Document.get().createCanvasElement();
        element.setClassName(CLASS_NAME);
        context = element.getContext2d();
        scratch = Document.get().createCanvasElement();
        scratchContext = scratch.getContext2d();
        spare = Document.get().createCanvasElement();
        spareContext = spare.getContext2d();
    }

    /**
     * Takes this layout, standing still, as the one to paint, with nothing selected or hovered over,
     * its lines as wide as they are drawn at {@code zoom} and the marks starting now. Puts the canvas
     * over the scrolling box at the top of the panel unless the layout is null or there is no box.
     */
    void show(final Element panel,
              final PathwayLayout layout,
              final double zoom,
              final PathwayMarks marks) {
        step = layout == null
                ? null
                : new PathwayStep(layout, marks, zoom, Duration.currentTimeMillis());
        names.clear();
        selected = null;
        stale = true;
        hover(null);
        final Element scroller = panel.getFirstChildElement();
        if (step != null && scroller != null) {
            panel.insertAfter(element, scroller);
            veilColour = computed(VEIL_COLOUR);
            badgesFont = BADGE_TEXT + computed("font-family");
            badgeReach = badgeReach(layout, marks);
        }
    }

    /**
     * Moves the drawing from wherever it has got to on to this layout, with the marks starting now, and
     * says whether it could: it cannot where the layout does not hold the same nodes in the same order,
     * or where one of the two is a walk and the other is not.
     */
    boolean step(final PathwayLayout layout, final PathwayMarks marks) {
        final PathwayStep next = step == null
                ? null
                : step.next(layout, marks, Duration.currentTimeMillis());
        if (next == null) {
            return false;
        }
        step = next;
        stale = true;
        badgeReach = badgeReach(layout, marks);
        return true;
    }

    /**
     * Ends every fade and recolouring where it was going and puts the marks where they leave the drawing
     * once they are over: no rings, walk lines or badges, and a walk's veils and names as it ends.
     */
    void settle() {
        if (step != null) {
            step.settle();
            stale = true;
        }
    }

    /**
     * Whether the canvas is the drawing in the panel, which it stops being when the panel's markup is
     * replaced.
     */
    boolean shown() {
        return element.getParentElement() != null;
    }

    /**
     * The box the layout being painted was laid out in.
     */
    Size size() {
        return step.layout().size();
    }

    /**
     * Where the node with this uuid is drawn at this moment, or null where there is no such node.
     */
    DrawnArea area(final String uuid) {
        final Box box = step == null
                ? null
                : step.box(uuid, Duration.currentTimeMillis());
        return box == null
                ? null
                : new DrawnArea(box.left(), box.top(), box.size(), box.size());
    }

    /**
     * Paints the drawing as it is at this moment, scaled by {@code zoom}, with the drawing's own origin
     * at {@code left}, {@code top} on the canvas, and says whether anything in it is still moving. Where
     * only marks have changed since the last paint, repaints just the parts of the canvas they cover.
     */
    boolean paint(final double zoom, final double left, final double top) {
        final int width = element.getClientWidth();
        final int height = element.getClientHeight();
        if (step == null || width <= 0 || height <= 0 || zoom <= 0) {
            return false;
        }
        final double now = Duration.currentTimeMillis();
        final double ratio = ratio();
        step.scale(zoom, now);
        final boolean resized = backing(element, (int) Math.round(width * ratio), (int) Math.round(height * ratio));
        final boolean restyled = font();
        final boolean was = still;
        still = step.still(now);
        final boolean whole = stale || resized || restyled || !was || !still
                              || zoom != this.zoom || left != this.left || top != this.top || ratio != this.ratio;
        this.zoom = zoom;
        this.left = left;
        this.top = top;
        this.ratio = ratio;

        final View screen = new View(-left / zoom, -top / zoom, (width - left) / zoom, (height - top) / zoom);
        final Pixels all = new Pixels(0, 0, element.getWidth(), element.getHeight());
        final List<Pixels> changed = whole
                ? null
                : changed(now);
        if (changed != null && covered(changed) <= MOST_CHANGED * all.count()) {
            frame(changed, views(changed, screen), now);
        } else {
            frame(List.of(all), Areas.of(List.of(screen), margin(zoom, ratio)), now);
        }
        stale = false;
        painted = now;
        if (pointed) {
            hover(nodeAt(pointerX, pointerY, now));
        }
        return step.moving(now);
    }

    /**
     * Marks the node drawn under this uuid as selected, or none for null, from the next paint on.
     */
    void select(final String uuid) {
        selected = uuid;
        stale = true;
    }

    /**
     * Takes the pointer to be at this point on the screen, naming the node under it in the canvas's
     * tooltip and showing a pointer over it, then and after every paint.
     */
    void pointer(final int clientX, final int clientY) {
        pointed = true;
        pointerX = clientX;
        pointerY = clientY;
        hover(nodeAt(clientX, clientY));
    }

    /**
     * The node a click at this point on the screen lands on, or null: the drawing scaled and placed as
     * it was last painted, with each node where it is at this moment.
     */
    PlacedNode nodeAt(final int clientX, final int clientY) {
        return nodeAt(clientX, clientY, Duration.currentTimeMillis());
    }

    private PlacedNode nodeAt(final int clientX, final int clientY, final double now) {
        if (step == null || zoom <= 0) {
            return null;
        }
        return step.nodeAt(
                (clientX - ElementUtil.getBoundingClientRectLeft(element) - left) / zoom,
                (clientY - ElementUtil.getBoundingClientRectTop(element) - top) / zoom,
                now);
    }

    /**
     * The name as written in no more than {@code most} wide: whole where it fits, otherwise as much of
     * it as fits with an ellipsis after it.
     */
    static String cut(final String name, final double most, final ToDoubleFunction<String> width) {
        if (width.applyAsDouble(name) <= most) {
            return name;
        }
        int fits = 0;
        int over = name.length();
        while (over - fits > 1) {
            final int middle = (fits + over) / 2;
            if (width.applyAsDouble(name.substring(0, middle) + ELLIPSIS) <= most) {
                fits = middle;
            } else {
                over = middle;
            }
        }
        return name.substring(0, fits) + ELLIPSIS;
    }

    /**
     * Where a name {@code width} wide starts, written beside a node with this box: to the right of it,
     * or to the left where the node is left of the middle of the drawing.
     */
    static double nameAt(final Box box, final boolean left, final double width) {
        return left
                ? box.left() - NAME_GAP - width
                : box.left() + box.size() + NAME_GAP;
    }

    private void hover(final PlacedNode node) {
        final String uuid = node == null
                ? null
                : node.uuid();
        if (Objects.equals(uuid, hovered)) {
            return;
        }
        hovered = uuid;
        if (node == null) {
            element.setTitle("");
            element.removeClassName(OVER_NODE_CLASS);
        } else {
            element.setTitle(NullSafe.string(node.name()));
            element.addClassName(OVER_NODE_CLASS);
        }
    }

    private static boolean backing(final CanvasElement canvas, final int across, final int down) {
        final boolean resized = canvas.getWidth() != across || canvas.getHeight() != down;
        if (canvas.getWidth() != across) {
            canvas.setWidth(across);
        }
        if (canvas.getHeight() != down) {
            canvas.setHeight(down);
        }
        return resized;
    }

    private void place(final Context2d on) {
        on.setTransform(ratio * zoom, 0, 0, ratio * zoom, ratio * left, ratio * top);
    }

    // Always drawn on the spare canvas and copied, as the browser may draw the two canvases by different means.
    private void frame(final List<Pixels> pixels, final Areas areas, final double now) {
        backing(spare, element.getWidth(), element.getHeight());
        spareContext.setTransform(1, 0, 0, 1, 0, 0);
        for (final Pixels area : pixels) {
            spareContext.clearRect(area.x(), area.y(), area.across(), area.down());
        }
        place(spareContext);
        lines(spareContext, areas, now);
        walks(spareContext, areas, now);
        nodes(spareContext, areas, now);
        badges(spareContext, areas, now);

        context.setTransform(1, 0, 0, 1, 0, 0);
        context.setGlobalAlpha(1);
        context.setGlobalCompositeOperation(Composite.SOURCE_OVER);
        for (final Pixels area : pixels) {
            context.clearRect(area.x(), area.y(), area.across(), area.down());
            context.drawImage(spare,
                    area.x(), area.y(), area.across(), area.down(),
                    area.x(), area.y(), area.across(), area.down());
        }
    }

    private List<Pixels> changed(final double now) {
        final List<Pixels> changed = new ArrayList<>();
        final List<PlacedNode> nodes = step.layout().nodes();
        for (final int i : step.nodesMarked(painted, now)) {
            add(changed, around(nodes.get(i).box()));
        }
        final List<PlacedLine> lines = step.layout().lines();
        // One more because the badge's middle and the walk line's ends are cut to whole units.
        final double reach = badgeReach + 1 + (step.widest() / 2);
        for (final int i : step.linesMarked(painted, now)) {
            final PlacedLine line = lines.get(i);
            add(changed, View.around(line.x1(), line.y1(), line.x2(), line.y2(), reach));
        }
        return changed;
    }

    private double badgeReach(final PathwayLayout layout, final PathwayMarks marks) {
        context.setFont(badgesFont);
        double reach = BADGE_REACH;
        for (final PlacedLine line : layout.lines()) {
            for (final Badge badge : marks.badges(line.child())) {
                reach = Math.max(reach, (context.measureText(badge.text()).getWidth() / 2) + BADGE_BORDER);
            }
        }
        return reach;
    }

    private void add(final List<Pixels> areas, final View view) {
        final Pixels area = pixels(view);
        if (!area.empty()) {
            areas.add(area);
        }
    }

    private static double covered(final List<Pixels> areas) {
        double covered = 0;
        for (final Pixels area : areas) {
            covered += area.count();
        }
        return covered;
    }

    // Held to the screen, as a whole repaint culls the backing's pixels past the panel's edge against it.
    private Areas views(final List<Pixels> areas, final View screen) {
        final List<View> views = new ArrayList<>();
        for (final Pixels area : areas) {
            views.add(new View(
                    Math.max(screen.left(), unit(left, area.x())),
                    Math.max(screen.top(), unit(top, area.y())),
                    Math.min(screen.right(), unit(left, area.right())),
                    Math.min(screen.bottom(), unit(top, area.bottom()))));
        }
        return Areas.of(views, margin(zoom, ratio));
    }

    private double unit(final double origin, final int pixel) {
        return ((pixel / ratio) - origin) / zoom;
    }

    private void lines(final Context2d on, final Areas areas, final double now) {
        on.setLineCap(LineCap.ROUND);
        final List<PlacedLine> placed = step.layout().lines();
        final double widest = step.widest();
        for (int i = 0; i < placed.size(); i++) {
            if (near(areas, placed.get(i), widest)) {
                final LineNow line = step.line(i, now);
                if (line.opacity() > 0 && areas.holds(line.x1(), line.y1(), line.x2(), line.y2(), line.width())) {
                    on.setGlobalAlpha(line.opacity());
                    if (line.x1() == line.x2() && line.y1() == line.y2()) {
                        disc(on, line.x1(), line.y1(), line.width() / 2, line.line().end());
                    } else {
                        final CanvasGradient paint = on.createLinearGradient(
                                line.x1(), line.y1(), line.x2(), line.y2());
                        paint.addColorStop(0, line.line().start());
                        paint.addColorStop(1, line.line().end());
                        on.setStrokeStyle(paint);
                        stroke(on, line);
                    }
                }
            }
        }
        on.setGlobalAlpha(1);
    }

    private void walks(final Context2d on, final Areas areas, final double now) {
        on.setLineCap(LineCap.BUTT);
        on.setStrokeStyle(WALK_COLOUR);
        final List<PlacedLine> placed = step.layout().lines();
        final double widest = step.widest();
        for (int i = 0; i < placed.size(); i++) {
            final LineNow walk = near(areas, placed.get(i), widest)
                    ? step.walk(i, now)
                    : null;
            if (walk != null && areas.holds(walk.x1(), walk.y1(), walk.x2(), walk.y2(), walk.width())) {
                on.setGlobalAlpha(walk.opacity());
                stroke(on, walk);
            }
        }
        on.setGlobalAlpha(1);
    }

    // Once the step is still, what is drawn stands where it was placed cut to whole units, so within one of it.
    private boolean near(final Areas areas, final PlacedLine line, final double widest) {
        return !still || areas.holds(line.x1(), line.y1(), line.x2(), line.y2(), widest + 1);
    }

    private boolean near(final Areas areas, final PlacedNode node) {
        return !still || areas.holds(node.x(), node.y(), node.x(), node.y(), reach(node.radius()) + 1);
    }

    private static void stroke(final Context2d on, final LineNow line) {
        on.setLineWidth(line.width());
        on.beginPath();
        on.moveTo(line.x1(), line.y1());
        on.lineTo(line.x2(), line.y2());
        on.stroke();
    }

    private void nodes(final Context2d on, final Areas areas, final double now) {
        final List<PlacedNode> placed = step.layout().nodes();
        for (int i = 0; i < placed.size(); i++) {
            if (near(areas, placed.get(i))) {
                final NodeNow node = step.node(i, now);
                if (node.opacity() > 0 && areas.holds(node.box())) {
                    final boolean picked = node.node().uuid().equals(selected);
                    final Pulse pulse = step.pulse(i, now, picked);
                    if (node.opacity() < 1) {
                        apart(on, node.opacity(), around(node.box()), to -> node(to, node, picked, pulse));
                    } else {
                        node(on, node, picked, pulse);
                    }
                }
            }
        }
    }

    private void node(final Context2d on, final NodeNow node, final boolean picked, final Pulse pulse) {
        final Box box = node.box();
        disc(on, box.cx(), box.cy(), box.radius() + PathwayLayout.NODE_RING, node.ring());
        disc(on, box.cx(), box.cy(), box.radius(), node.fill());
        if (picked) {
            outline(on, box, SELECTED_OFFSET, SELECTED_COLOUR);
        }
        if (node.veil() > 0) {
            on.setGlobalAlpha(node.veil());
            disc(on, box.cx(), box.cy(), box.radius() + PathwayLayout.NODE_RING, veilColour);
            on.setGlobalAlpha(1);
        }
        if (pulse != null) {
            final double alpha = Math.round(pulse.alpha() * 1000) / 1000.0;
            outline(on, box, pulse.offset(), "rgba(" + WALK_RGB + ", " + alpha + ")");
        }
        final Name name = names.computeIfAbsent(node.node().uuid(), uuid -> name(node.node().name()));
        on.setFont(namesFont);
        on.setFillStyle(picked
                ? selectedColour
                : namesColour);
        on.setTextAlign(TextAlign.LEFT);
        on.setTextBaseline(TextBaseline.ALPHABETIC);
        on.setGlobalAlpha(node.label());
        on.fillText(name.text(), nameAt(box, node.node().left(), name.width()), box.cy() + namesMiddle);
        on.setGlobalAlpha(1);
    }

    private static View around(final Box box) {
        return View.around(box.cx(), box.cy(), box.cx(), box.cy(), reach(box.radius()));
    }

    /**
     * How far from the middle of a node of this radius anything drawn for it can reach: its rings and its
     * name on either side.
     */
    static double reach(final double radius) {
        return radius + NAME_GAP + NAME_WIDTH;
    }

    private void badges(final Context2d on, final Areas areas, final double now) {
        for (final BadgeNow badge : step.badges(now)) {
            if (areas.holds(badge.x(), badge.y(), badge.x(), badge.y(), badgeReach)) {
                if (badge.opacity() < 1) {
                    apart(on,
                            badge.opacity(),
                            View.around(badge.x(), badge.y(), badge.x(), badge.y(), badgeReach),
                            to -> badge(to, badge));
                } else {
                    badge(on, badge);
                }
            }
        }
    }

    private void badge(final Context2d on, final BadgeNow badge) {
        final double straight = (BADGE_WIDTH / 2.0) - BADGE_RADIUS;
        on.beginPath();
        on.arc(badge.x() + straight, badge.y(), BADGE_RADIUS, -Math.PI / 2, Math.PI / 2);
        on.arc(badge.x() - straight, badge.y(), BADGE_RADIUS, Math.PI / 2, 3 * Math.PI / 2);
        on.closePath();
        on.setFillStyle(BADGE_FILL);
        on.fill();
        on.setStrokeStyle(WALK_COLOUR);
        on.setLineWidth(BADGE_BORDER);
        on.stroke();
        on.setFont(badgesFont);
        on.setFillStyle(BADGE_TEXT_COLOUR);
        on.setTextAlign(TextAlign.CENTER);
        on.setTextBaseline(TextBaseline.MIDDLE);
        on.fillText(badge.text(), badge.x(), badge.y());
    }

    // The browser fades a group with everything in it as one picture, so it is composed apart first.
    private void apart(final Context2d on, final double opacity, final View view, final Consumer<Context2d> draw) {
        final Pixels area = pixels(view);
        if (area.empty()) {
            return;
        }
        backing(scratch, element.getWidth(), element.getHeight());
        scratchContext.setTransform(1, 0, 0, 1, 0, 0);
        scratchContext.clearRect(area.x(), area.y(), area.across(), area.down());
        place(scratchContext);
        draw.accept(scratchContext);

        on.setTransform(1, 0, 0, 1, 0, 0);
        on.setGlobalAlpha(opacity);
        on.drawImage(scratch,
                area.x(), area.y(), area.across(), area.down(),
                area.x(), area.y(), area.across(), area.down());
        on.setGlobalAlpha(1);
        place(on);
    }

    private Pixels pixels(final View view) {
        return new Pixels(
                device(ratio, zoom, left, view.left(), element.getWidth(), false),
                device(ratio, zoom, top, view.top(), element.getHeight(), false),
                device(ratio, zoom, left, view.right(), element.getWidth(), true),
                device(ratio, zoom, top, view.bottom(), element.getHeight(), true));
    }

    /**
     * How far in the drawing's own units the browser's soft edges can reach past anything drawn, with the
     * drawing scaled by {@code zoom} and {@code ratio} device pixels to a screen pixel.
     */
    static double margin(final double zoom, final double ratio) {
        return EDGE_PIXELS / (zoom * ratio);
    }

    /**
     * The device pixel boundary nearest {@code at}, a point in the drawing's own units, on the outside:
     * below it, or above it where {@code up}, with the drawing scaled by {@code zoom}, its origin at
     * {@code origin} on the screen and {@code ratio} device pixels to a screen pixel, held between nought
     * and {@code most}.
     */
    static int device(final double ratio,
                      final double zoom,
                      final double origin,
                      final double at,
                      final int most,
                      final boolean up) {
        final double pixel = ratio * (origin + (zoom * at));
        final int whole = (int) (up
                ? Math.ceil(pixel)
                : Math.floor(pixel));
        return Math.max(0, Math.min(most, whole));
    }

    private static void disc(final Context2d on, final double x, final double y, final double radius,
                             final String colour) {
        on.setFillStyle(colour);
        on.beginPath();
        on.arc(x, y, radius, 0, 2 * Math.PI);
        on.fill();
    }

    private static void outline(final Context2d on, final Box box, final double offset, final String colour) {
        on.setStrokeStyle(colour);
        on.setLineWidth(OUTLINE_WIDTH);
        on.beginPath();
        on.arc(box.cx(), box.cy(), box.radius() + offset + (OUTLINE_WIDTH / 2.0), 0, 2 * Math.PI);
        on.stroke();
    }

    private boolean font() {
        final String font = computed("font-style") + " " + computed("font-weight") + " "
                            + computed("font-size") + " " + computed("font-family");
        final String colour = computed("color");
        final String picked = computed(SELECTED_TEXT_COLOUR);
        final boolean same = font.equals(namesFont) && colour.equals(namesColour) && picked.equals(selectedColour);
        context.setFont(font);
        if (!font.equals(namesFont)) {
            names.clear();
            namesFont = font;
            namesMiddle = middle(context);
        }
        namesColour = colour;
        selectedColour = picked;
        return !same;
    }

    // As the browser lays a name out: white space run together and none at either end, cut to fit.
    private Name name(final String name) {
        final String text = NullSafe.string(name)
                .replaceAll("[ \t\n\r]+", " ")
                .replaceAll("^ | $", "");
        final ToDoubleFunction<String> width = written -> context.measureText(written).getWidth();
        return new Name(cut(text, NAME_WIDTH, width), Math.min(width.applyAsDouble(text), NAME_WIDTH));
    }

    private String computed(final String property) {
        return NullSafe.string(ElementUtil.computedPropertyValue(element, property)).trim();
    }

    private static native double ratio() /*-{
        return $wnd.devicePixelRatio || 1;
    }-*/;

    private static native double middle(Context2d context) /*-{
        var metrics = context.measureText("");
        return ((metrics.fontBoundingBoxAscent || 0) - (metrics.fontBoundingBoxDescent || 0)) / 2;
    }-*/;

    private record Name(String text, double width) {

    }

    private record Pixels(int x, int y, int right, int bottom) {

        private int across() {
            return right - x;
        }

        private int down() {
            return bottom - y;
        }

        private double count() {
            return (double) across() * down();
        }

        private boolean empty() {
            return right <= x || bottom <= y;
        }
    }

    private record Areas(List<View> views, View bounds, double margin) {

        private static Areas of(final List<View> views, final double margin) {
            double left = Double.POSITIVE_INFINITY;
            double top = Double.POSITIVE_INFINITY;
            double right = Double.NEGATIVE_INFINITY;
            double bottom = Double.NEGATIVE_INFINITY;
            for (final View view : views) {
                left = Math.min(left, view.left());
                top = Math.min(top, view.top());
                right = Math.max(right, view.right());
                bottom = Math.max(bottom, view.bottom());
            }
            return new Areas(views, new View(left, top, right, bottom), margin);
        }

        private boolean holds(final Box box) {
            return holds(box.cx(), box.cy(), box.cx(), box.cy(), reach(box.radius()));
        }

        private boolean holds(final double x1,
                              final double y1,
                              final double x2,
                              final double y2,
                              final double reach) {
            final double edge = reach + margin;
            if (!bounds.holds(x1, y1, x2, y2, edge)) {
                return false;
            }
            for (int i = 0; i < views.size(); i++) {
                if (views.get(i).holds(x1, y1, x2, y2, edge)) {
                    return true;
                }
            }
            return false;
        }
    }

    private record View(double left, double top, double right, double bottom) {

        private static View around(final double x1,
                                   final double y1,
                                   final double x2,
                                   final double y2,
                                   final double reach) {
            return new View(Math.min(x1, x2) - reach,
                    Math.min(y1, y2) - reach,
                    Math.max(x1, x2) + reach,
                    Math.max(y1, y2) + reach);
        }

        private boolean holds(final double x1, final double y1, final double x2, final double y2, final double reach) {
            return Math.max(x1, x2) + reach >= left
                   && Math.min(x1, x2) - reach <= right
                   && Math.max(y1, y2) + reach >= top
                   && Math.min(y1, y2) - reach <= bottom;
        }
    }
}
