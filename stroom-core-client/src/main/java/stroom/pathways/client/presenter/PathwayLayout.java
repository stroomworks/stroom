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

import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.NodeChange;
import stroom.pathways.shared.pathway.NodeUsage;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.Pathway;
import stroom.util.shared.NullSafe;
import stroom.widget.htree.client.treelayout.Point;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where each node of a pathway drawing sits, how large and what colour it is, and the lines between
 * them, worked out once from a {@link RenderRequest} so that whatever draws it reads one layout.
 */
final class PathwayLayout {

    private static final int RING = 170;
    // Room outside the outermost nodes. Wider to the sides than above and below, because a name is
    // written beside its node rather than over it: sideways a node reaches its own radius plus the
    // gap plus the width its name is clamped to (26 + 6 + 110), while upwards it
    // reaches only its own radius. One margin for both would leave a strip of dead space along the
    // top and bottom that nothing can ever occupy.
    private static final int SIDE_MARGIN = 150;
    private static final int END_MARGIN = 40;
    private static final int MIN_RADIUS = 6;
    private static final int MAX_RADIUS = 26;
    private static final int MIN_EDGE = 1;
    private static final int MAX_EDGE = 15;
    // How far a node's own ring stands off its rim, which is drawn onto the dot as the node is placed.
    static final int NODE_RING = 2;
    private static final int CELL = 2 * (MAX_RADIUS + NODE_RING);

    // How long ago the node last changed, in steps against the clock rather than a scale running from
    // the oldest change in this model to the newest. A scale within the model has no fixed meaning —
    // its brightest node is the latest of that model, whether that was a minute ago or last week.
    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;
    static final String NEVER_CHANGED = "#5c6470";
    static final String NEVER_CHANGED_RING = "#434955";
    private static final String NEVER_CHANGED_LIGHT = "#707781";

    // A colour of its own for each step rather than shades of one. Steps are a handful of named
    // things, not a measurement, so nothing is lost by their colours being unrelated — and four
    // shades of a single colour are what a node 12 pixels across cannot be told apart by.
    //
    // Warm for recent, cool for settled, which is the way round people read heat. Red against green
    // is the pair most often indistinguishable, so the middle is amber and teal rather than green.
    //
    // Ordered by how recent, newest first. Read by both the drawing and its key, so the two cannot
    // come to disagree.
    static final List<Band> BANDS = List.of(
            new Band(5 * MINUTE, "#e8543f", "#a8341f", "#ea624e", "in the last 5 minutes"),
            new Band(HOUR, "#f0b429", "#a8780c", "#f2bd43", "in the last hour"),
            new Band(DAY, "#22a2a2", "#0f6e6e", "#3dadad", "in the last day"),
            new Band(Long.MAX_VALUE, "#4a7fc1", "#2b5488", "#608ec8", "over a day ago"));

    private final Map<List<String>, PathNode> shownNodes = new HashMap<>();
    private final Map<String, Boolean> leftOfCentre = new HashMap<>();
    private final Set<String> onPath;
    private final List<PlacedNode> nodes = new ArrayList<>();
    private final List<PlacedLine> lines = new ArrayList<>();
    private final Map<Long, List<Integer>> grid = new HashMap<>();
    private final Size size;
    private final DrawnArea area;

    /**
     * Lays out the model the request asks for, which must have one (see {@link #root}).
     *
     * @param box the box to lay it out in, or null to fit the box to the model.
     */
    PathwayLayout(final RenderRequest request, final Size box) {
        final PathNode root = root(request);
        collect(NullSafe.get(request.getPathway(), Pathway::getRoot), shownNodes);
        onPath = NullSafe.set(request.getOnPath());

        final Map<String, Point> places = new HashMap<>();
        final Map<String, Integer> leaves = new HashMap<>();
        leaves(root, shownNodes, leaves);
        place(root, 0, 0, 2 * Math.PI, places, 0, leaves);

        // Only part of the outermost ring is ever occupied — a branch that goes deep reaches it, the
        // rest stop short — so a canvas sized to the ring is mostly empty. Measured to what was
        // actually placed instead, with room for the names that hang off it.
        final Size fitted = Size.fit(places);
        // Laid out in that, unless the caller has a box already, in which case the drawing goes in
        // the one it has.
        size = box == null
                ? fitted
                : box;
        places.replaceAll((uuid, at) -> new Point(at.getX() - size.left(), at.getY() - size.top()));
        // Where the model came to within the box, which is the whole of it only when the box was cut
        // to fit. Kept because fitting the drawing to the panel has to frame the model rather than
        // the room it was laid out in.
        area = new DrawnArea(
                (int) Math.round(fitted.left() - size.left()),
                (int) Math.round(fitted.top() - size.top()),
                fitted.width(),
                fitted.height());

        lay(root, places, new Scale(request.getChangeCeiling(), request.getUsageCeiling()),
                request.getAsAt(), request.getChanges(), request.getUsage());
        for (int i = 0; i < nodes.size(); i++) {
            final PlacedNode node = nodes.get(i);
            if (!node.absent()) {
                grid.computeIfAbsent(key(cell(node.x()), cell(node.y())), k -> new ArrayList<>()).add(i);
            }
        }
    }

    /**
     * The model being shown, placed from the layout the server sent where it is wound back, so that a
     * node arriving does not move the ones around it. Null where there is nothing to draw.
     */
    static PathNode root(final RenderRequest request) {
        final PathNode shown = NullSafe.get(request.getPathway(), Pathway::getRoot);
        return request.getLayout() == null
                ? shown
                : request.getLayout();
    }

    /**
     * The thinnest a line is drawn, in the drawing's own units rather than the screen's.
     *
     * <p>A stroke thinner than a screen pixel is not drawn thin, it is drawn faint: the browser spreads
     * what little of it there is over the pixels it falls between, and a line crossing a pixel
     * boundary fades out along the stretches where it falls unluckily. At a scale of about a half, a
     * third of the links in one model came out broken or missing altogether. So the floor is held at
     * a whole pixel on the screen, whatever the drawing is scaled to.
     */
    static int minEdge(final double zoom) {
        return zoom <= 0 || zoom >= 1
                ? MIN_EDGE
                : (int) Math.ceil(MIN_EDGE / zoom);
    }

    /**
     * What the reading kept at the moment being shown says, or what the node says where there is no
     * reading — which is the case when the current model is on show, there being nothing to wind back.
     */
    static NodeUsage usage(final PathNode node, final Map<String, NodeUsage> usage) {
        final NodeUsage reading = usage.get(node.getUuid());
        return reading != null
                ? reading
                : new NodeUsage(node.getUuid(), node.getTimesUsed(), node.getLastUsedTime());
    }

    /**
     * Every node in the order it is drawn, each over the ones before it.
     */
    List<PlacedNode> nodes() {
        return Collections.unmodifiableList(nodes);
    }

    /**
     * Every line, each named by the node it arrives at, in the order it is drawn.
     */
    List<PlacedLine> lines() {
        return Collections.unmodifiableList(lines);
    }

    /**
     * The box the drawing is laid out in.
     */
    Size size() {
        return size;
    }

    /**
     * Which part of the box the model came to.
     */
    DrawnArea area() {
        return area;
    }

    /**
     * The topmost node on the drawing whose box holds the point, or null where there is none. The box
     * is round for a node whose uuid is in {@code round} and square otherwise. A node the model being
     * shown does not hold is never hit.
     */
    PlacedNode nodeAt(final double x, final double y, final Set<String> round) {
        final double reach = MAX_RADIUS + 1;
        int top = -1;
        for (int cx = cell(x - reach); cx <= cell(x + reach); cx++) {
            for (int cy = cell(y - reach); cy <= cell(y + reach); cy++) {
                for (final int i : grid.getOrDefault(key(cx, cy), Collections.emptyList())) {
                    final PlacedNode node = nodes.get(i);
                    if (i > top && node.box().holds(x, y, round.contains(node.uuid()))) {
                        top = i;
                    }
                }
            }
        }
        return top < 0
                ? null
                : nodes.get(top);
    }

    private static int cell(final double at) {
        return (int) Math.floor(at / CELL);
    }

    private static long key(final int cx, final int cy) {
        return (((long) cx) << 32) | (cy & 0xffffffffL);
    }

    // Each node takes the slice of its parent's arc that its share of the leaves below it comes to, so
    // a branch with more under it is given more room and no two nodes are placed on top of each other.
    private void place(final PathNode node,
                       final int depth,
                       final double from,
                       final double to,
                       final Map<String, Point> places,
                       final int centre,
                       final Map<String, Integer> leaves) {
        final double angle = (from + to) / 2;
        final int radius = depth * RING;
        final Point at = new Point(
                centre + (radius * Math.cos(angle)),
                centre + (radius * Math.sin(angle)));
        places.put(node.getUuid(), at);
        // Which side of the diagram the node sits on, so its name can be written away from the middle
        // rather than across whatever is next to it.
        final boolean left = Math.cos(angle) < 0;
        leftOfCentre.put(node.getUuid(), left);

        final List<PathNode> children = NullSafe.list(node.getChildren());
        if (children.isEmpty()) {
            return;
        }

        final int total = leaves.get(node.getUuid());
        double start = from;
        for (final PathNode child : children) {
            // A node the model does not do at this moment has no count, and takes no share of its
            // parent's arc. Given one it would hold a wedge of the drawing that it is not drawn in, so
            // a model with much churn is drawn around holes nothing can ever fill.
            final Integer count = leaves.get(child.getUuid());
            if (count != null) {
                final double share = (to - from) * ((double) count / total);
                place(child, depth + 1, start, start + share, places, centre, leaves);
                start += share;
            } else {
                gather(child, places, at, left);
            }
        }
    }

    // Whether the model being shown holds a node at this spot, which is what decides whether it takes a
    // share of its parent's arc. A spot it holds nothing at is not drawn, so it holds no wedge of the
    // picture that nothing is drawn in.
    private static boolean onDrawing(final PathNode node, final Map<List<String>, PathNode> shownNodes) {
        return shownNodes.containsKey(node.getNodePath());
    }

    // Where a node with no share of the arc goes, along with everything beneath it: on top of the node
    // it hangs off. Left where it last stood it would sit among the nodes that have since taken its
    // room; put here it grows out of its parent as the model learns it and folds back into it as the
    // work stops doing it, which is the same movement either way round.
    private void gather(final PathNode node,
                        final Map<String, Point> places,
                        final Point at,
                        final boolean left) {
        places.put(node.getUuid(), at);
        leftOfCentre.put(node.getUuid(), left);
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            gather(child, places, at, left);
        }
    }

    private void lay(final PathNode node,
                     final Map<String, Point> places,
                     final Scale scale,
                     final long now,
                     final Map<String, NodeChange> changes,
                     final Map<String, NodeUsage> usage) {
        // What stood at this spot at the point being shown. The one being walked is the layout's, which
        // can be a different node of the same name, so how much it had changed is asked of this instead.
        final PathNode asShown = shownNodes.get(node.getNodePath());
        final boolean here = asShown != null;
        final Point at = places.get(node.getUuid());
        final NodeChange change = here
                ? changes.get(asShown.getUuid())
                : null;
        final NanoTime updated = NullSafe.get(change, NodeChange::getLastUpdated);
        nodes.add(new PlacedNode(
                node.getUuid(),
                node.getName(),
                node.getNodePath(),
                at.getX(),
                at.getY(),
                scale.radius(change),
                colour(updated, now),
                ring(updated, now),
                Boolean.TRUE.equals(leftOfCentre.get(node.getUuid())),
                !here));

        for (final PathNode child : NullSafe.list(node.getChildren())) {
            final Point childAt = places.get(child.getUuid());
            // As thick as the traffic reaching what it points at, and coloured by how recently that
            // traffic last came through, on the same scale as the nodes. So the thick bright lines
            // are the paths being taken now and the thin dim ones are the paths that have stopped.
            //
            // Drawn between the middles of the two nodes rather than between their rims, and hidden
            // under them for the part that is inside. A node is drawn over the lines and is never
            // smaller than the widest line that can reach it — the smallest node is 12 across and
            // wears a 2 ring either side, against a widest line of MAX_EDGE — so nothing of the line
            // shows past the circle meant to be covering it.
            //
            // A rim point is the middle plus an offset that turns as the two nodes swing round, and an
            // offset that turns cannot be walked in a straight line as a step moves the nodes. Drawn
            // to the middle, the end of the line is the middle of the node, wherever it has got to.
            //
            // Lighter where it leaves the parent, full strength where it arrives, so a link reads in
            // the direction the work flows without needing an arrow head on it.
            // What stood at the far end at the moment being shown. The one being walked is the
            // layout's, which is the node as it stands now, so asking that how busy it is would
            // draw today's traffic on a picture of an earlier day.
            final PathNode childShown = shownNodes.get(child.getNodePath());
            final PathNode childAsShown = childShown != null
                    ? childShown
                    : child;
            final NodeUsage childUsage = usage(childAsShown, usage);
            final NanoTime childLastUsed = childUsage.getLastUsedTime();
            lines.add(new PlacedLine(
                    node.getUuid(),
                    child.getUuid(),
                    at.getX(),
                    at.getY(),
                    childAt.getX(),
                    childAt.getY(),
                    scale.edge(childUsage.getTimesUsed()),
                    light(childLastUsed, now),
                    colour(childLastUsed, now),
                    childShown == null,
                    !ran(child)));
            lay(child, places, scale, now, changes, usage);
        }
    }

    // Whether the path being looked at ran this node. Everything counts while none is being looked
    // at, which is most of the time.
    private boolean ran(final PathNode node) {
        return onPath.isEmpty() || onPath.contains(node.getUuid());
    }

    // The model being shown, by path. The layout holds one node for each path the pathway now holds or
    // the model being shown held, so a spot is looked up here to find what stood there at the point
    // being shown rather than read off the node standing in for it in the layout.
    private static void collect(final PathNode node, final Map<List<String>, PathNode> shownNodes) {
        if (node != null) {
            shownNodes.put(node.getNodePath(), node);
            NullSafe.list(node.getChildren()).forEach(child -> collect(child, shownNodes));
        }
    }

    private static String colour(final NanoTime updated, final long now) {
        final Band band = band(updated, now);
        return band == null
                ? NEVER_CHANGED
                : band.colour();
    }

    private static String ring(final NanoTime updated, final long now) {
        final Band band = band(updated, now);
        return band == null
                ? NEVER_CHANGED_RING
                : band.ring();
    }

    private static String light(final NanoTime updated, final long now) {
        final Band band = band(updated, now);
        return band == null
                ? NEVER_CHANGED_LIGHT
                : band.light();
    }

    // The first band the age falls inside, or null where it is not known.
    private static Band band(final NanoTime updated, final long now) {
        if (updated == null) {
            return null;
        }
        final long age = now - updated.toEpochMillis();
        if (age < 0) {
            // After the moment being shown, which the readings taken as the model changed should have
            // ruled out. Not known rather than brand new.
            return null;
        }
        for (final Band band : BANDS) {
            if (age < band.within()) {
                return band;
            }
        }
        return BANDS.get(BANDS.size() - 1);
    }

    // How many of the nodes beneath this one are on the drawing, which is what its share of its
    // parent's arc is worked out from. One where none of them is, because the node itself still needs
    // room whether or not anything hangs off it.
    private static int leaves(final PathNode node,
                              final Map<List<String>, PathNode> shownNodes,
                              final Map<String, Integer> leaves) {
        int count = 0;
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            if (onDrawing(child, shownNodes)) {
                count += leaves(child, shownNodes, leaves);
            }
        }
        final int total = count == 0
                ? 1
                : count;
        leaves.put(node.getUuid(), total);
        return total;
    }

    /**
     * A node where it is drawn: its middle, its radius, its colours, which side of the middle of the
     * drawing it is on, and whether the model being shown holds it.
     */
    record PlacedNode(String uuid,
                      String name,
                      List<String> path,
                      double x,
                      double y,
                      int radius,
                      String fill,
                      String ring,
                      boolean left,
                      boolean absent) {

        /**
         * The box the node is drawn in while it stands still.
         */
        Box box() {
            return Box.around((int) x, (int) y, radius * 2);
        }
    }

    /**
     * The square a node is drawn in, in whole units.
     */
    record Box(int left, int top, int size) {

        /**
         * The box of a node whose middle is at {@code x}, {@code y} and which is {@code size} across:
         * the size and the middle rounded, and the corner half the size, rounded down, from the middle.
         */
        static Box around(final double x, final double y, final double size) {
            final int across = (int) Math.round(size);
            return new Box((int) Math.round(x) - (across / 2), (int) Math.round(y) - (across / 2), across);
        }

        double cx() {
            return left + (size / 2.0);
        }

        double cy() {
            return top + (size / 2.0);
        }

        double radius() {
            return size / 2.0;
        }

        /**
         * Whether the point is inside the box, or inside the circle the box holds where it is round.
         */
        boolean holds(final double x, final double y, final boolean round) {
            if (round) {
                final double dx = x - cx();
                final double dy = y - cy();
                return (dx * dx) + (dy * dy) <= radius() * radius();
            }
            return x >= left && x < left + size && y >= top && y < top + size;
        }
    }

    /**
     * A line from the middle of a node to the middle of one of its children, with its width before any
     * floor for the scale it is shown at, and the colours it fades from and to.
     */
    record PlacedLine(String parent,
                      String child,
                      double x1,
                      double y1,
                      double x2,
                      double y2,
                      int width,
                      String start,
                      String end,
                      boolean absent,
                      boolean offPath) {

    }

    /**
     * What the drawing came to, and where it starts. Worked out from the nodes once they are placed,
     * because where a ring is occupied depends on the shape of the model rather than on its depth.
     */
    record Size(int width, int height, double left, double top) {

        private static Size fit(final Map<String, Point> places) {
            double minX = 0;
            double maxX = 0;
            double minY = 0;
            double maxY = 0;
            for (final Point at : places.values()) {
                minX = Math.min(minX, at.getX());
                maxX = Math.max(maxX, at.getX());
                minY = Math.min(minY, at.getY());
                maxY = Math.max(maxY, at.getY());
            }
            return new Size(
                    (int) Math.round((maxX - minX) + (SIDE_MARGIN * 2)),
                    (int) Math.round((maxY - minY) + (END_MARGIN * 2)),
                    minX - SIDE_MARGIN,
                    minY - END_MARGIN);
        }
    }

    // How the numbers turn into sizes. Scaled against the biggest this model has ever reached rather
    // than a fixed number, so a model whose counts are all small is still readable, and square rooted
    // because the counts run over orders of magnitude — on a straight scale everything but the biggest
    // would be drawn at the minimum.
    private static class Scale {

        private final long mostChanged;
        private final long mostUsed;

        private Scale(final long mostChanged, final long mostUsed) {
            this.mostChanged = mostChanged;
            this.mostUsed = mostUsed;
        }

        private int radius(final NodeChange change) {
            return MIN_RADIUS + step(NullSafe.getOrElse(change, NodeChange::getCount, 0L),
                    mostChanged, MAX_RADIUS - MIN_RADIUS);
        }

        private int edge(final long timesUsed) {
            return MIN_EDGE + step(timesUsed, mostUsed, MAX_EDGE - MIN_EDGE);
        }

        private static int step(final long value, final long most, final int range) {
            if (value <= 0 || most <= 0) {
                return 0;
            }
            return (int) Math.round(Math.sqrt((double) value / most) * range);
        }

    }

    /**
     * One step of the scale: how recent a change has to be to fall in it, and what it is drawn as.
     *
     * <p>{@code light} is the same colour lightened, for the end of a link where it leaves its parent.
     * Given rather than worked out, for two reasons: on a dark panel, thinning a colour makes it darker
     * rather than lighter; and the same step toward white does not look the same step on every colour.
     * Red turns pink and washes out well before blue or teal do, so it is lightened less — the aim is a
     * fade that looks alike, not one that measures alike.
     */
    record Band(long within, String colour, String ring, String light, String label) {

    }
}
