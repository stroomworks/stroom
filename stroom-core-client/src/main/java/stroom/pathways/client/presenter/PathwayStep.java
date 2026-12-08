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
import stroom.pathways.client.presenter.PathwayMarks.Badge;
import stroom.pathways.client.presenter.PathwayMarks.Trail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * A painted pathway drawing on its way from where it stood to a {@link PathwayLayout}, with the
 * {@link PathwayMarks} put on it. Says where each node and line is at any moment, moved, faded and
 * recoloured along the css {@code ease} curve, and where each mark is.
 */
final class PathwayStep {

    /** How long a step takes. */
    private static final int EASE_MILLIS = 600;
    private static final double[] EASE = {0.25, 0.1, 0.25, 1.0};
    private static final double[] EASE_OUT = {0, 0, 0.58, 1.0};
    private static final double[] EASE_IN = {0.42, 0, 1.0, 1.0};
    // Reading a curve means closing in on an answer: both are far past what a screen can show.
    private static final int EASE_STEPS = 8;
    private static final double EASE_CLOSE_ENOUGH = 0.000001;
    private static final double LINE_OPACITY = 0.6;
    private static final double OFF_PATH_LINE_OPACITY = 0.18;
    private static final int WALK_WIDTH = 3;
    private static final int PULSE_START = 2;
    private static final int SELECTED_PULSE_START = 5;
    private static final int PULSE_REACH = 18;

    private final PathwayLayout layout;
    private final Map<String, Integer> index = new HashMap<>();
    private final Map<String, Integer> into = new HashMap<>();
    private final double start;
    private final double[] fromX;
    private final double[] fromY;
    private final double[] fromSize;
    private final boolean settled;
    private final Eased[] opacity;
    private final Eased[] fill;
    private final Eased[] ring;
    private final Eased[] width;
    private final Eased[] lineOpacity;
    private final int widestLine;
    private PathwayMarks marks;
    private double zoom;
    private boolean unpainted;

    /**
     * The layout standing still from {@code now}, with its lines as wide as they are drawn at
     * {@code zoom}, and the marks starting from {@code now}.
     */
    PathwayStep(final PathwayLayout layout,
                final PathwayMarks marks,
                final double zoom,
                final double now) {
        this(layout, marks, zoom, now, null);
    }

    private PathwayStep(final PathwayLayout layout,
                        final PathwayMarks marks,
                        final double zoom,
                        final double now,
                        final PathwayStep before) {
        this.layout = layout;
        this.marks = marks;
        this.zoom = zoom;
        this.start = now;
        this.unpainted = before == null || before.unpainted;

        final List<PlacedNode> nodes = layout.nodes();
        fromX = new double[nodes.size()];
        fromY = new double[nodes.size()];
        fromSize = new double[nodes.size()];
        opacity = new Eased[nodes.size()];
        fill = new Eased[nodes.size()];
        ring = new Eased[nodes.size()];
        boolean still = true;
        for (int i = 0; i < nodes.size(); i++) {
            final PlacedNode node = nodes.get(i);
            index.put(node.uuid(), i);
            final Box was = before == null
                    ? node.box()
                    : before.box(i, now);
            fromX[i] = was.cx();
            fromY[i] = was.cy();
            fromSize[i] = was.size();
            final Box to = node.box();
            still &= same(fromX[i], fromY[i], fromSize[i], to.cx(), to.cy(), to.size());
            opacity[i] = eased(before, step -> step.opacity, i, node.absent()
                    ? 0
                    : 1, now);
            fill[i] = eased(before, step -> step.fill, i, rgb(node.fill()), now);
            ring[i] = eased(before, step -> step.ring, i, rgb(node.ring()), now);
        }
        settled = still;

        final PathwayStep easedFrom = marks.walk()
                ? null
                : before;
        final List<PlacedLine> lines = layout.lines();
        width = new Eased[lines.size()];
        lineOpacity = new Eased[lines.size()];
        int widest = 0;
        for (int i = 0; i < lines.size(); i++) {
            final PlacedLine line = lines.get(i);
            into.put(line.child(), i);
            widest = Math.max(widest, line.width());
            width[i] = eased(easedFrom, step -> step.width, i, drawnWidth(line.width()), now);
            lineOpacity[i] = eased(easedFrom, step -> step.lineOpacity, i, lineOpacity(line), now);
        }
        widestLine = widest;
    }

    /**
     * The step from wherever this one has got to at {@code now} to the layout given, or null where the
     * layout does not hold the same nodes in the same order, or where one of the two is a walk and the
     * other is not, in which case it has to be drawn afresh.
     */
    PathwayStep next(final PathwayLayout layout, final PathwayMarks marks, final double now) {
        final List<PlacedNode> nodes = layout.nodes();
        final List<PlacedNode> was = this.layout.nodes();
        if (nodes.size() != was.size() || marks.walk() != this.marks.walk()) {
            return null;
        }
        for (int i = 0; i < nodes.size(); i++) {
            if (!nodes.get(i).uuid().equals(was.get(i).uuid())) {
                return null;
            }
        }
        return new PathwayStep(layout, marks, zoom, now, this);
    }

    /**
     * The layout this step ends at.
     */
    PathwayLayout layout() {
        return layout;
    }

    /**
     * Eases every line towards the width it is drawn at when shown scaled by {@code zoom}, or gives it
     * that width at once where nothing of the step has been painted yet.
     */
    void scale(final double zoom, final double now) {
        this.zoom = zoom;
        final List<PlacedLine> lines = layout.lines();
        for (int i = 0; i < lines.size(); i++) {
            final double[] drawn = {drawnWidth(lines.get(i).width())};
            width[i] = unpainted
                    ? new Eased(drawn)
                    : width[i].toward(drawn, now);
        }
        unpainted = false;
    }

    /**
     * Ends every fade and recolouring where it was going, and puts the marks where they leave the
     * drawing once they are over. The nodes carry on moving.
     */
    void settle() {
        marks = marks.settled();
        finish(opacity);
        finish(fill);
        finish(ring);
        finish(width);
        finish(lineOpacity);
    }

    /**
     * Where the node at this place in the layout is at {@code now}, and how it looks.
     */
    NodeNow node(final int i, final double now) {
        final PlacedNode node = layout.nodes().get(i);
        return new NodeNow(node,
                box(i, now),
                opacity[i].at(now)[0],
                css(fill[i].at(now)),
                css(ring[i].at(now)),
                marks.veil(node.uuid(), now - start),
                marks.label(node.uuid(), now - start));
    }

    /**
     * Where the line at this place in the layout runs at {@code now}, which is between where the two
     * nodes it joins are, and how wide and how faint it is.
     */
    LineNow line(final int i, final double now) {
        final PlacedLine line = layout.lines().get(i);
        final double[] from = spot(index.get(line.parent()), now);
        final double[] to = spot(index.get(line.child()), now);
        return new LineNow(line,
                Math.round(from[0]),
                Math.round(from[1]),
                Math.round(to[0]),
                Math.round(to[1]),
                width[i].at(now)[0],
                lineOpacity[i].at(now)[0]);
    }

    /**
     * The walk line over the line at this place in the layout at {@code now}, running from the parent's
     * end as far as it is drawn and never thinner than three units; or null where none of it is on
     * show. It stands where the nodes end the step.
     */
    LineNow walk(final int i, final double now) {
        final PlacedLine line = layout.lines().get(i);
        final Trail trail = marks.trail(line.child(), now - start);
        if (trail == null) {
            return null;
        }
        final int x1 = (int) line.x1();
        final int y1 = (int) line.y1();
        return new LineNow(line,
                x1,
                y1,
                between(x1, (int) line.x2(), trail.drawn()),
                between(y1, (int) line.y2(), trail.drawn()),
                walkWidth(line.width()),
                trail.opacity());
    }

    /**
     * How wide the widest line, or walk line over one, is drawn once the step stands still.
     */
    double widest() {
        return Math.max(drawnWidth(widestLine), walkWidth(widestLine));
    }

    /**
     * Every badge on show at {@code now}, half way along the line it sits on where the nodes end the
     * step, in the order they are painted: the first on each line, then the rest.
     */
    List<BadgeNow> badges(final double now) {
        final List<BadgeNow> shown = new ArrayList<>();
        final List<BadgeNow> more = new ArrayList<>();
        for (final PlacedLine line : layout.lines()) {
            final List<Badge> badges = marks.badges(line.child());
            for (int i = 0; i < badges.size(); i++) {
                final double opacity = badges.get(i).opacity(now - start);
                if (opacity > 0) {
                    final BadgeNow badge = new BadgeNow(
                            (int) ((line.x1() + line.x2()) / 2),
                            (int) ((line.y1() + line.y2()) / 2),
                            badges.get(i).text(),
                            opacity);
                    if (i == 0) {
                        shown.add(badge);
                    } else {
                        more.add(badge);
                    }
                }
            }
        }
        shown.addAll(more);
        return shown;
    }

    /**
     * The box of the node with this uuid at {@code now}, or null where the layout has no such node.
     */
    Box box(final String uuid, final double now) {
        final Integer i = index.get(uuid);
        return i == null
                ? null
                : box(i, now);
    }

    private Box box(final int i, final double now) {
        final double[] spot = spot(i, now);
        return Box.around(spot[0], spot[1], spot[2]);
    }

    /**
     * The ring round the node at this place in the layout at {@code now}, starting further out round
     * the selected node, or null where no ring round it is running.
     */
    Pulse pulse(final int i, final double now, final boolean selected) {
        final double along = marks.ring(layout.nodes().get(i).uuid(), now - start);
        if (along < 0) {
            return null;
        }
        final double eased = easeOut(along);
        final int from = selected
                ? SELECTED_PULSE_START
                : PULSE_START;
        return new Pulse(from + (PULSE_REACH * eased), 1 - eased);
    }

    /**
     * Whether anything is still moving, fading, recolouring or marked at {@code now}.
     */
    boolean moving(final double now) {
        return !still(now) || marks.moving(now - start);
    }

    /**
     * Whether nothing but the marks can be changing at {@code now}: every node is where the step ends
     * and nothing is fading, recolouring or changing width.
     */
    boolean still(final double now) {
        return travel(now) >= 1
               && !running(opacity, now)
               && !running(fill, now)
               && !running(ring, now)
               && !running(width, now)
               && !running(lineOpacity, now);
    }

    /**
     * The places in the layout of the nodes whose marks change at any moment from {@code from} to
     * {@code to}.
     */
    List<Integer> nodesMarked(final double from, final double to) {
        return places(marks.nodesChanging(from - start, to - start), index);
    }

    /**
     * The places in the layout of the lines whose walk lines or badges change at any moment from
     * {@code from} to {@code to}.
     */
    List<Integer> linesMarked(final double from, final double to) {
        return places(marks.linesChanging(from - start, to - start), into);
    }

    /**
     * The topmost node whose box holds the point at {@code now}, or null where there is none. A node
     * the step ends without is never hit.
     */
    PlacedNode nodeAt(final double x, final double y, final double now) {
        final Set<String> round = marks.ringed();
        if (travel(now) >= 1) {
            return layout.nodeAt(x, y, round);
        }
        final List<PlacedNode> nodes = layout.nodes();
        for (int i = nodes.size() - 1; i >= 0; i--) {
            final PlacedNode node = nodes.get(i);
            if (!node.absent() && box(i, now).holds(x, y, round.contains(node.uuid()))) {
                return node;
            }
        }
        return null;
    }

    /**
     * How far along the css curve {@code ease} a run is, {@code progress} of the way through it.
     */
    static double ease(final double progress) {
        return bezier(EASE, progress);
    }

    /**
     * How far along the css curve {@code ease-out} a run is, {@code progress} of the way through it.
     */
    static double easeOut(final double progress) {
        return bezier(EASE_OUT, progress);
    }

    /**
     * How far along the css curve {@code ease-in} a run is, {@code progress} of the way through it.
     */
    static double easeIn(final double progress) {
        return bezier(EASE_IN, progress);
    }

    private double[] spot(final int i, final double now) {
        final double along = travel(now);
        final Box to = layout.nodes().get(i).box();
        return new double[]{
                between(fromX[i], to.cx(), along),
                between(fromY[i], to.cy(), along),
                between(fromSize[i], to.size(), along)};
    }

    private double travel(final double now) {
        return settled || now >= start + EASE_MILLIS
                ? 1
                : ease(Math.max(0, now - start) / EASE_MILLIS);
    }

    private static double lineOpacity(final PlacedLine line) {
        if (line.offPath()) {
            return OFF_PATH_LINE_OPACITY;
        }
        return line.absent()
                ? 0
                : LINE_OPACITY;
    }

    private double drawnWidth(final int width) {
        return Math.max(width, PathwayLayout.minEdge(zoom));
    }

    private static int walkWidth(final int width) {
        return Math.max(width, WALK_WIDTH);
    }

    private static List<Integer> places(final Set<String> uuids, final Map<String, Integer> at) {
        final List<Integer> found = new ArrayList<>();
        for (final String uuid : uuids) {
            final Integer i = at.get(uuid);
            if (i != null) {
                found.add(i);
            }
        }
        return found;
    }

    private static Eased eased(final PathwayStep before,
                               final Function<PathwayStep, Eased[]> values,
                               final int i,
                               final double value,
                               final double now) {
        return eased(before, values, i, new double[]{value}, now);
    }

    private static Eased eased(final PathwayStep before,
                               final Function<PathwayStep, Eased[]> values,
                               final int i,
                               final double[] value,
                               final double now) {
        return before == null
                ? new Eased(value)
                : values.apply(before)[i].toward(value, now);
    }

    private static void finish(final Eased[] values) {
        for (int i = 0; i < values.length; i++) {
            values[i] = new Eased(values[i].to);
        }
    }

    private static boolean running(final Eased[] values, final double now) {
        for (final Eased value : values) {
            if (value.running(now)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The value {@code along} of the way from {@code from} to {@code to}.
     */
    static double between(final double from, final double to, final double along) {
        return from + ((to - from) * along);
    }

    private static boolean same(final double fromX,
                                final double fromY,
                                final double fromSize,
                                final double toX,
                                final double toY,
                                final double toSize) {
        return Math.round(fromX) == Math.round(toX)
               && Math.round(fromY) == Math.round(toY)
               && Math.round(fromSize) == Math.round(toSize);
    }

    private static double[] rgb(final String hex) {
        return new double[]{
                Integer.parseInt(hex.substring(1, 3), 16),
                Integer.parseInt(hex.substring(3, 5), 16),
                Integer.parseInt(hex.substring(5, 7), 16)};
    }

    private static String css(final double[] rgb) {
        return "rgb(" + Math.round(rgb[0]) + ", " + Math.round(rgb[1]) + ", " + Math.round(rgb[2]) + ")";
    }

    // The curve is defined against a third quantity, so time is solved back to it before reading the value.
    private static double bezier(final double[] points, final double progress) {
        if (progress <= 0 || progress >= 1) {
            return progress;
        }
        double point = progress;
        for (int i = 0; i < EASE_STEPS; i++) {
            final double off = curve(points[0], points[2], point) - progress;
            final double slope = slope(points[0], points[2], point);
            if (Math.abs(off) < EASE_CLOSE_ENOUGH || slope == 0) {
                break;
            }
            point -= off / slope;
        }
        return curve(points[1], points[3], point);
    }

    private static double curve(final double first, final double second, final double point) {
        final double rest = 1 - point;
        return (3 * rest * rest * point * first)
               + (3 * rest * point * point * second)
               + (point * point * point);
    }

    private static double slope(final double first, final double second, final double point) {
        final double rest = 1 - point;
        return (3 * rest * rest * first)
               + (6 * rest * point * (second - first))
               + (3 * point * point * (1 - second));
    }

    /**
     * A node at one moment: its box, how opaque it is, the colours of its dot and the ring round it,
     * and how opaque the veil over it and the name beside it are.
     */
    record NodeNow(PlacedNode node,
                   Box box,
                   double opacity,
                   String fill,
                   String ring,
                   double veil,
                   double label) {

    }

    /**
     * A line at one moment: its two ends, how wide and how opaque it is.
     */
    record LineNow(PlacedLine line, double x1, double y1, double x2, double y2, double width, double opacity) {

    }

    /**
     * A badge at one moment: the middle of it, what it says and how opaque it is.
     */
    record BadgeNow(int x, int y, String text, double opacity) {

    }

    /**
     * The ring round a marked node at one moment: how far off the node's box it is, and how opaque.
     */
    record Pulse(double offset, double alpha) {

    }

    // Follows the css transition rules, including the shorter run for a change turned back.
    private static final class Eased {

        private final double[] from;
        private final double[] to;
        private final double[] reversingFrom;
        private final double shortening;
        private final double start;
        private final double end;

        private Eased(final double[] value) {
            this(value, value, value, 1, 0, 0);
        }

        private Eased(final double[] from,
                      final double[] to,
                      final double[] reversingFrom,
                      final double shortening,
                      final double start,
                      final double end) {
            this.from = from;
            this.to = to;
            this.reversingFrom = reversingFrom;
            this.shortening = shortening;
            this.start = start;
            this.end = end;
        }

        private boolean running(final double now) {
            return now < end && !Arrays.equals(from, to);
        }

        private double[] at(final double now) {
            if (!running(now)) {
                return to;
            }
            final double along = progress(now);
            final double[] value = new double[to.length];
            for (int i = 0; i < to.length; i++) {
                value[i] = between(from[i], to[i], along);
            }
            return value;
        }

        private double progress(final double now) {
            return ease(Math.max(0, now - start) / (end - start));
        }

        private Eased toward(final double[] value, final double now) {
            if (Arrays.equals(to, value)) {
                return this;
            }
            if (!running(now)) {
                return new Eased(to, value, to, 1, now, now + EASE_MILLIS);
            }
            final double[] current = at(now);
            if (Arrays.equals(current, value)) {
                return new Eased(value);
            }
            if (Arrays.equals(reversingFrom, value)) {
                final double shorter = Math.min(1, Math.abs((progress(now) * shortening) + 1 - shortening));
                return new Eased(current, value, to, shorter, now, now + (EASE_MILLIS * shorter));
            }
            return new Eased(current, value, current, 1, now, now + EASE_MILLIS);
        }
    }
}
