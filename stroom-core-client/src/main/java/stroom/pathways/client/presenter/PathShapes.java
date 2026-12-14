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

import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathStep;
import stroom.pathways.shared.pathway.PathUse;
import stroom.pathways.shared.pathway.Paths;
import stroom.util.shared.NullSafe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the paths of one pathway come to: the walk each takes through the model, and how each reads in
 * the Path column. Built for one pathway, because a path is positions and nothing else; without the
 * model beside it a path cannot say which node it visited.
 */
class PathShapes {

    // What separates one step from the next on show. A reading choice rather than anything the stored
    // path depends on, which holds its steps as a tree.
    private static final String STEP_SEPARATOR = " > ";
    // What separates one run from the next where several happened at the same time. Different from the
    // step separator because what it joins did not follow on from what came before it.
    private static final String RUN_SEPARATOR = " | ";
    // What separates turns of one node from each other. Different from the step separator because
    // they did not follow on from one another: turns of a node are read in an order settled by what
    // they are rather than by when they happened, whether they were taken by one thread or shared
    // between several.
    private static final String TURN_SEPARATOR = ", ";

    private static final Walk NONE = new Walk(Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList());

    /**
     * Where a path's walk starts. A path says which steps were taken, and only the model says what
     * taking them reaches.
     */
    private final PathNode root;

    /**
     * Every shape the paths are built from, by the position they name it at.
     */
    private final List<PathStep> shapes;

    /**
     * The nodes paths name, by the position they name them at.
     */
    private final Map<Integer, PathNode> nodesByPosition = new HashMap<>();
    // What each node is called in the Path column. The schema a database span carries, and the class
    // a code span carries, are the same down most of a path, so dropping them fits far more of the
    // path in the column. A name is only shortened where nothing else in the pathway shortens to the
    // same thing, so two nodes can never come to read alike.
    private final Map<Integer, String> shortNames = new HashMap<>();

    /**
     * What each path comes to when it is walked, worked out the first time it is wanted and kept.
     * A walk is a walk of the whole model, and the same answers are asked for over and over — the
     * grid asks for a path's text on every draw of every visible row, and ordering on it asks twice
     * for each pair it puts in order.
     */
    private final Map<PathUse, String> texts = new HashMap<>();
    private final Map<PathUse, Walk> walks = new HashMap<>();

    PathShapes(final PathNode root, final Paths paths) {
        this.root = root;
        this.shapes = NullSafe.list(NullSafe.get(paths, Paths::getSteps));
        indexNodes(root, NullSafe.get(paths, Paths::getNodes));
    }

    // What the path ran, by the moment it ran it.
    List<List<PathNode>> momentsIn(final PathUse path) {
        return walkOf(path).moments();
    }

    List<Integer> runs(final PathUse path) {
        return walkOf(path).runs();
    }

    List<Integer> holds(final PathUse path) {
        return walkOf(path).holds();
    }

    Map<String, List<int[]>> runStarts(final PathUse path) {
        final Walk walk = walkOf(path);
        final List<List<PathNode>> moments = walk.moments();
        final Map<String, List<int[]>> starts = new LinkedHashMap<>();
        for (final int[] start : walk.starts()) {
            final int moment = start[0];
            final int run = start[1];
            final int of = start[2];
            if (moment < 0 || moment >= moments.size() || moments.get(moment).isEmpty()) {
                continue;
            }
            starts.computeIfAbsent(moments.get(moment).get(0).getUuid(), k -> new ArrayList<>())
                    .add(new int[]{run, moment, of});
        }
        return starts;
    }

    // How many moments the drawing steps through, which is what the Steps column says. Not the same as
    // how many nodes ran: work repeated is held as one step however many times it went round, and the
    // runs of a moment are stepped through one after another, so each of them adds its own.
    int steps(final PathUse path) {
        return momentsIn(path).size();
    }

    String text(final PathUse path) {
        String text = texts.get(path);
        if (text == null) {
            text = pathText(path);
            texts.put(path, text);
        }
        return text;
    }

    private Walk walkOf(final PathUse path) {
        if (path == null || root == null) {
            return NONE;
        }
        Walk walk = walks.get(path);
        if (walk == null) {
            walk = new Walk(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
            walk(path.getRoot(), walk, 0, 0);
            walks.put(path, walk);
        }
        return walk;
    }

    // Down into each child before moving on to the next, which is the order the work happened in, and
    // says how many moments the shape took so the one after it knows where to start.
    //
    // Runs that happened at the same time are walked one after another rather than together, because
    // several lines lighting at once is hard to follow. Each moment is marked with the run it belongs
    // to so the drawing can say which one is being watched; that mark is the only thing left saying
    // they did not follow on from one another. Runs are numbered as they are reached, throughout the
    // path, so the numbers only ever count up.
    private int walk(final int shape,
                     final Walk into,
                     final int at,
                     final int run) {
        final PathStep step = shapeAt(shape);
        if (step == null) {
            return 0;
        }

        int used = 0;
        // Only a node is somewhere the trace reached; a shape holding runs lights nothing of its own.
        if (step.getNode() >= 0) {
            final PathNode node = nodesByPosition.get(step.getNode());
            if (node != null) {
                lightAt(into, at, node, run);
                used = 1;
            }
        }

        if (step.isConcurrent()) {
            // The strands of the block. Usually a run apiece; where the work came down to turns of one
            // node, each turn instead, because a turn is what one thread did and the run holding them
            // is all that is left of the work being shared out. Gathered before any of them is walked
            // so each can be told how many it is one of.
            final List<Integer> strands = new ArrayList<>();
            for (final Integer child : NullSafe.list(step.getSteps())) {
                final PathStep held = shapeAt(child);
                if (held != null && turnsOfOneNode(held)) {
                    strands.addAll(NullSafe.list(held.getSteps()));
                } else {
                    strands.add(child);
                }
            }

            final int from = at + used;
            int after = 0;
            for (int i = 0; i < strands.size(); i++) {
                // Counted within the block rather than across the path, because what the badge says
                // is which of these it is and how many there are. Said together, a block inside a
                // block is still plain: the count beside the number is what tells the two apart.
                into.starts().add(new int[]{from + after, i + 1, strands.size()});
                final int took = walk(strands.get(i), into, from + after, i + 1);
                // The lines of one strand held drawn until that strand is done, so it fills in line by
                // line, stands whole for a beat and then clears as the next one starts. Held a strand
                // at a time rather than over the block, because a block that never cleared would run
                // its strands into one another and there would be no telling where one ended.
                //
                // However many there are. A block that came down to a single strand is still a block,
                // and leaving that one unheld would have its lines and its number go out part way
                // through while every other block held to its end.
                //
                // Set after the strand is walked, so a block inside it has already said where its own
                // strands end and keeps those rather than taking this one's.
                holdTo(into.holds(), from + after, from + after + took);
                after += took;
            }
            return used + after;
        }

        for (final Integer child : NullSafe.list(step.getSteps())) {
            used += walk(child, into, at + used, run);
        }
        return used;
    }

    // Which moment the lines lit over a stretch of the walk should go out at. Left alone where one is
    // already set, which is how a block inside a block keeps its own ending.
    private static void holdTo(final List<Integer> holds, final int from, final int to) {
        while (holds.size() < to) {
            holds.add(-1);
        }
        for (int moment = Math.max(0, from); moment < to; moment++) {
            if (holds.get(moment) < 0) {
                holds.set(moment, to);
            }
        }
    }

    private static void lightAt(final Walk into,
                                final int at,
                                final PathNode node,
                                final int run) {
        final List<List<PathNode>> moments = into.moments();
        final List<Integer> runs = into.runs();
        while (moments.size() <= at) {
            moments.add(new ArrayList<>());
            runs.add(0);
        }
        // A moment is reached by one run only, because the runs are walked one after another, so the
        // first to say which it is says it for the moment.
        if (runs.get(at) == 0) {
            runs.set(at, run);
        }
        moments.get(at).add(node);
    }

    // A shape is written after the shapes it is made of, so its steps are always earlier in the list
    // than it is and following them cannot come back round. A step naming a shape that is not there
    // belongs to a pathway written by another build, and is left rather than guessed at.
    private PathStep shapeAt(final int shape) {
        return shape >= 0 && shape < shapes.size()
                ? shapes.get(shape)
                : null;
    }

    // Walks the model once, keeping the nodes the paths name. A node a path references that is not
    // in the model has been removed since, and is left out rather than guessed at.
    private void indexNodes(final PathNode root, final List<String> uuids) {
        if (root == null || NullSafe.isEmptyCollection(uuids)) {
            return;
        }
        final Map<String, PathNode> byUuid = new HashMap<>();
        collect(root, byUuid);
        for (int i = 0; i < uuids.size(); i++) {
            final PathNode node = byUuid.get(uuids.get(i));
            if (node != null) {
                nodesByPosition.put(i, node);
            }
        }
        nameNodes();
    }

    // Shortens every node name that stays its own after shortening, and leaves the rest in full. One
    // name reaching the model twice is still one name, so what disqualifies a shortening is two
    // different names coming to the same thing, not the same name arriving again.
    private void nameNodes() {
        final Map<String, String> firstSeen = new HashMap<>();
        final Set<String> ambiguous = new HashSet<>();
        for (final PathNode node : nodesByPosition.values()) {
            final String shortened = shorten(node.getName());
            final String seen = firstSeen.putIfAbsent(shortened, node.getName());
            if (seen != null && !seen.equals(node.getName())) {
                ambiguous.add(shortened);
            }
        }
        for (final Map.Entry<Integer, PathNode> entry : nodesByPosition.entrySet()) {
            final String shortened = shorten(entry.getValue().getName());
            shortNames.put(entry.getKey(), ambiguous.contains(shortened)
                    ? entry.getValue().getName()
                    : shortened);
        }
    }

    // A database span is named for the operation and the table, a code span for the class and the
    // method. Either way what comes before the last dot is shared with the names around it and what
    // comes after it is the part that tells them apart. A name holding a quote is left alone: the dot
    // in it belongs to a value rather than to a name, and cutting there would mangle it.
    static String shorten(final String name) {
        final int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1 || name.indexOf('\'') >= 0 || name.indexOf('"') >= 0) {
            return name;
        }
        final int space = name.lastIndexOf(' ', dot);
        return space < 0
                ? name.substring(dot + 1)
                : name.substring(0, space + 1) + name.substring(dot + 1);
    }

    private static void collect(final PathNode node, final Map<String, PathNode> byUuid) {
        byUuid.put(node.getUuid(), node);
        for (final PathNode child : NullSafe.list(node.getChildren())) {
            collect(child, byUuid);
        }
    }

    // The walk in the sequence it happened, which is the sequence the drawing picks the nodes out in.
    // Starts below the root rather than at it: the root is the pathway, which is named in the dialog
    // this sits in and drawn beside the table, so every row would open with the same words.
    private String pathText(final PathUse path) {
        final PathStep step = shapeAt(path.getRoot());
        final String steps = step == null
                ? ""
                : ran(step);
        // A shape with no steps is a node that ran nothing, so a root with none is a trace where the
        // operation ran and nothing under it did. The root is then the whole of what ran, so it is
        // what the row says — the same as every other row, which says what ran.
        return steps.isEmpty()
                ? NullSafe.getOrElse(root, PathNode::getName, "")
                : steps;
    }

    // One shape as it reads: a name on its own where the node ran nothing, and the name with what it
    // ran in brackets where it ran something. Nested rather than listed node by node, because what a
    // reader follows is the work in the order it happened, and a list by node puts everything one step
    // from the root ahead of anything further out.
    private String stepText(final int shape) {
        final PathStep step = shapeAt(shape);
        if (step == null) {
            return "";
        }
        if (step.isConcurrent()) {
            // Runs that happened at the same time, held in braces and parted by the run separator.
            // Read in an order settled by what they are rather than by which thread got there first,
            // so a reader must not follow them as a sequence.
            final StringBuilder sb = new StringBuilder();
            for (final Integer run : NullSafe.list(step.getSteps())) {
                final String text = stepText(run);
                if (text.isEmpty()) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append(RUN_SEPARATOR);
                }
                sb.append(text);
            }
            return "{" + sb + "}";
        }
        final String inner = ran(step);
        if (step.isRun()) {
            return inner;
        }
        if (step.isUnfinished()) {
            // Work that ran over and over and stopped part way through the last time, held in square
            // brackets. Work that repeated and did finish is simply said once with nothing to mark
            // it, because how much there was to do is the workload rather than the path through the
            // code. Each of the three brackets means one thing and nothing else: round for what a
            // node ran, braces for work at the same time, square for a run that stopped part way.
            return "[" + inner + "]";
        }
        final String name = shortNames.get(step.getNode());
        if (name == null) {
            return "";
        }
        return inner.isEmpty()
                ? name
                : name + " (" + inner + ")";
    }

    // What one shape ran, in the order it ran it — or, where everything it ran is a turn of one
    // node, in no order at all.
    private String ran(final PathStep step) {
        final String separator = turnsOfOneNode(step)
                ? TURN_SEPARATOR
                : STEP_SEPARATOR;
        final StringBuilder sb = new StringBuilder();
        for (final Integer child : NullSafe.list(step.getSteps())) {
            final String text = stepText(child);
            if (text.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(separator);
            }
            sb.append(text);
        }
        return sb.toString();
    }

    // Whether everything this shape ran is a turn of one and the same node. The model reads a run of
    // turns of one node in an order settled by what they are, so what is shown is not the order they
    // happened in and must not be read as one.
    private boolean turnsOfOneNode(final PathStep step) {
        final List<Integer> children = NullSafe.list(step.getSteps());
        if (children.size() < 2) {
            return false;
        }
        int node = -1;
        for (final Integer child : children) {
            final PathStep shape = shapeAt(child);
            if (shape == null || shape.getNode() < 0) {
                return false;
            }
            if (node < 0) {
                node = shape.getNode();
            } else if (node != shape.getNode()) {
                return false;
            }
        }
        return true;
    }

    private record Walk(List<List<PathNode>> moments,
                        List<Integer> runs,
                        List<int[]> starts,
                        List<Integer> holds) {

    }
}
