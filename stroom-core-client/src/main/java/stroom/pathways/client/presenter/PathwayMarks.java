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

import stroom.util.shared.NullSafe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The timetable of marks on a pathway drawing: when each ring, veil, name fade, walk line and badge
 * starts and stops, in milliseconds from the moment the drawing is shown, worked out once.
 */
final class PathwayMarks {

    /** How long one ring round a node takes. */
    private static final int RING_MILLIS = 1100;
    /** How long a walk takes from one node to the next, the same however long the path is. */
    private static final int STEP_MILLIS = 400;
    private static final int LIFT_MILLIS = 250;
    private static final double VEILED = 0.55;
    private static final double OFF_PATH_VEIL = 0.78;
    private static final double UNWALKED_NAME = 0.45;
    private static final double OFF_PATH_NAME = 0.22;
    private static final double LIFTED = Double.NEGATIVE_INFINITY;

    private final boolean walk;
    private final Map<String, List<Integer>> rings;
    private final Map<String, Double> lifts;
    private final Map<String, List<int[]>> trails;
    private final Map<String, List<Badge>> badges;
    private final List<Window> nodeMarks = new ArrayList<>();
    private final List<Window> lineMarks = new ArrayList<>();
    private final double end;

    private PathwayMarks(final boolean walk,
                         final Map<String, List<Integer>> rings,
                         final Map<String, Double> lifts,
                         final Map<String, List<int[]>> trails,
                         final Map<String, List<Badge>> badges) {
        this.walk = walk;
        this.rings = rings;
        this.lifts = lifts;
        this.trails = trails;
        this.badges = badges;
        rings.forEach((uuid, starts) -> starts.forEach(start ->
                nodeMarks.add(new Window(uuid, start, start + RING_MILLIS))));
        lifts.forEach((uuid, lift) -> nodeMarks.add(new Window(uuid, lift, lift + LIFT_MILLIS)));
        trails.forEach((uuid, runs) -> runs.forEach(run ->
                lineMarks.add(new Window(uuid, run[0], run[1] + STEP_MILLIS))));
        badges.forEach((uuid, list) -> list.forEach(badge ->
                lineMarks.add(new Window(uuid, badge.shown(), badge.gone() + STEP_MILLIS))));
        end = Math.max(last(nodeMarks), last(lineMarks));
    }

    /**
     * A change: each of the nodes ringed {@code runs} times, one ring straight after another.
     */
    static PathwayMarks changed(final Set<String> uuids, final int runs) {
        final List<Integer> starts = new ArrayList<>();
        for (int i = 0; i < runs; i++) {
            starts.add(i * RING_MILLIS);
        }
        final Map<String, List<Integer>> rings = new HashMap<>();
        if (!starts.isEmpty()) {
            uuids.forEach(uuid -> rings.put(uuid, starts));
        }
        return new PathwayMarks(false, rings, Collections.emptyMap(), Collections.emptyMap(),
                Collections.emptyMap());
    }

    /**
     * A walk: each node in {@code wanted} ringed at every place it takes, its veil and name lifted at the
     * first, the line into it drawn and cleared at each arrival, and a badge on that line for each of
     * the {@code runStarts} it has, each of those held for as long as {@code holds} says.
     */
    static PathwayMarks walked(final Map<String, List<Integer>> wanted,
                               final Map<String, List<int[]>> runStarts,
                               final List<Integer> holds) {
        final Map<String, List<Integer>> rings = new HashMap<>();
        final Map<String, Double> lifts = new HashMap<>();
        final Map<String, List<int[]>> trails = new HashMap<>();
        final Map<String, List<Badge>> badges = new HashMap<>();
        wanted.forEach((uuid, places) -> {
            final List<Integer> starts = new ArrayList<>();
            final List<int[]> runs = new ArrayList<>();
            for (final int place : places) {
                starts.add(place * STEP_MILLIS);
                if (place > 0) {
                    runs.add(new int[]{(place - 1) * STEP_MILLIS, until(place, holds) * STEP_MILLIS});
                }
            }
            rings.put(uuid, starts);
            lifts.put(uuid, (double) starts.get(0));
            trails.put(uuid, runs);
            badges.put(uuid, badges(NullSafe.list(runStarts.get(uuid)), holds));
        });
        return new PathwayMarks(true, rings, lifts, trails, badges);
    }

    /**
     * Where these marks leave the drawing once they are over: no rings, walk lines or badges, the
     * walked nodes unveiled and named in full.
     */
    PathwayMarks settled() {
        final Map<String, Double> lifted = new HashMap<>();
        lifts.keySet().forEach(uuid -> lifted.put(uuid, LIFTED));
        return new PathwayMarks(walk, Collections.emptyMap(), lifted, Collections.emptyMap(),
                Collections.emptyMap());
    }

    /**
     * Whether these are the marks of a walk rather than of a change.
     */
    boolean walk() {
        return walk;
    }

    /**
     * The nodes given rings, which are hit inside their circle rather than anywhere in their box.
     */
    Set<String> ringed() {
        return Collections.unmodifiableSet(rings.keySet());
    }

    /**
     * How far through the latest started ring round this node that has not yet ended {@code at}, from
     * nought to one, or less than nought where there is none.
     */
    double ring(final String uuid, final double at) {
        double latest = -1;
        for (final int start : NullSafe.list(rings.get(uuid))) {
            if (at >= start && at < start + RING_MILLIS) {
                latest = Math.max(latest, start);
            }
        }
        return latest < 0
                ? -1
                : (at - latest) / RING_MILLIS;
    }

    /**
     * How opaque the veil over this node is {@code at}: none on a change, lifting as a walk reaches the
     * node, and held over a node the walk never reaches.
     */
    double veil(final String uuid, final double at) {
        if (!walk) {
            return 0;
        }
        return lifts.containsKey(uuid)
                ? PathwayStep.between(VEILED, 0, lifted(lifts.get(uuid), at))
                : OFF_PATH_VEIL;
    }

    /**
     * How opaque this node's name is {@code at}: whole on a change, coming up as a walk reaches the
     * node, and held back beside a node the walk never reaches.
     */
    double label(final String uuid, final double at) {
        if (!walk) {
            return 1;
        }
        return lifts.containsKey(uuid)
                ? PathwayStep.between(UNWALKED_NAME, 1, lifted(lifts.get(uuid), at))
                : OFF_PATH_NAME;
    }

    /**
     * How far along from its parent the walk line into this node is drawn {@code at}, and how opaque,
     * or null where none of it is on show.
     */
    Trail trail(final String uuid, final double at) {
        double drawn = 0;
        double opacity = 1;
        // As css runs a list of held animations: per property, the last listed that has started wins.
        for (final int[] run : NullSafe.list(trails.get(uuid))) {
            if (at >= run[0]) {
                drawn = along(run[0], STEP_MILLIS, at);
                opacity = 1;
            }
            if (at >= run[1]) {
                opacity = 1 - PathwayStep.easeIn(along(run[1], STEP_MILLIS, at));
            }
        }
        return drawn > 0 && opacity > 0
                ? new Trail(drawn, opacity)
                : null;
    }

    /**
     * The badges on the line into this node, one for each run of work that begins there, in order.
     */
    List<Badge> badges(final String uuid) {
        return NullSafe.list(badges.get(uuid));
    }

    /**
     * Whether any mark is still changing {@code at}.
     */
    boolean moving(final double at) {
        return at < end;
    }

    /**
     * The nodes whose rings, veils or names are changing at any moment from {@code from} to {@code to}.
     */
    Set<String> nodesChanging(final double from, final double to) {
        return changing(nodeMarks, from, to);
    }

    /**
     * The nodes whose incoming walk lines or badges are changing at any moment from {@code from} to
     * {@code to}.
     */
    Set<String> linesChanging(final double from, final double to) {
        return changing(lineMarks, from, to);
    }

    private static Set<String> changing(final List<Window> marks, final double from, final double to) {
        final Set<String> uuids = new HashSet<>();
        for (final Window mark : marks) {
            if (mark.from() <= to && mark.to() >= from) {
                uuids.add(mark.uuid());
            }
        }
        return uuids;
    }

    private static double last(final List<Window> marks) {
        double last = 0;
        for (final Window mark : marks) {
            last = Math.max(last, mark.to());
        }
        return last;
    }

    private static double lifted(final double from, final double at) {
        return PathwayStep.easeOut(along(from, LIFT_MILLIS, at));
    }

    private static double along(final double from, final int length, final double at) {
        return Math.max(0, Math.min(1, (at - from) / length));
    }

    private static int until(final int moment, final List<Integer> holds) {
        return moment < holds.size() && holds.get(moment) > moment
                ? holds.get(moment)
                : moment;
    }

    private static List<Badge> badges(final List<int[]> starts, final List<Integer> holds) {
        final List<Badge> list = new ArrayList<>();
        for (final int[] start : starts) {
            final int moment = start[1];
            final int shown = Math.max(0, moment - 1) * STEP_MILLIS;
            list.add(new Badge(start[0] + "/" + start[2],
                    shown,
                    Math.max(until(moment, holds) * STEP_MILLIS, shown + STEP_MILLIS)));
        }
        return list;
    }

    /**
     * How much of a walk line is drawn, from nought to one along it, and how opaque it is.
     */
    record Trail(double drawn, double opacity) {

    }

    /**
     * A badge saying which run of how many begins on a line, and when it comes up and goes again.
     */
    record Badge(String text, int shown, int gone) {

        /**
         * How opaque the badge is {@code at}.
         */
        double opacity(final double at) {
            if (at >= gone) {
                return 1 - PathwayStep.easeOut(along(gone, STEP_MILLIS, at));
            }
            return at >= shown
                    ? PathwayStep.easeOut(along(shown, STEP_MILLIS, at))
                    : 0;
        }
    }

    private record Window(String uuid, double from, double to) {

    }
}
