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

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How a path is walked through the model, moment by moment, and how it reads in the Path column.
 */
class TestPathShapes {

    private static final int R = 0;
    private static final int A = 1;
    private static final int B = 2;
    private static final int C = 3;
    private static final int D = 4;
    private static final PathNode TREE = TestPathwayLayout.node("r",
            TestPathwayLayout.node("r/a"),
            TestPathwayLayout.node("r/b"),
            TestPathwayLayout.node("r/c"),
            TestPathwayLayout.node("r/d"));
    private static final List<String> NODES = List.of("r", "r/a", "r/b", "r/c", "r/d");

    private final List<PathStep> steps = new ArrayList<>();

    @Test
    void aPlainSequenceLightsOneNodePerMomentAndHoldsNothing() {
        final PathUse path = path(step(R, step(A), step(B), step(C)));
        final PathShapes shapes = shapes();

        assertThat(uuids(shapes.momentsIn(path))).containsExactly(
                List.of("r"), List.of("r/a"), List.of("r/b"), List.of("r/c"));
        assertThat(shapes.steps(path)).isEqualTo(4);
        assertThat(shapes.runs(path)).containsExactly(0, 0, 0, 0);
        assertThat(shapes.holds(path)).isEmpty();
        assertThat(shapes.runStarts(path)).isEmpty();
    }

    @Test
    void eachStrandOfABlockStartsItsOwnRunAndHoldsUntilItIsDone() {
        final PathUse path = path(step(R, step(PathStep.CONCURRENT,
                step(PathStep.RUN, step(A)),
                step(PathStep.RUN, step(B), step(C)))));
        final PathShapes shapes = shapes();

        assertThat(uuids(shapes.momentsIn(path))).containsExactly(
                List.of("r"), List.of("r/a"), List.of("r/b"), List.of("r/c"));
        assertThat(shapes.steps(path)).isEqualTo(4);
        assertThat(shapes.runs(path)).containsExactly(0, 1, 2, 2);
        assertThat(shapes.holds(path)).containsExactly(-1, 2, 4, 4);
        final Map<String, List<int[]>> starts = shapes.runStarts(path);
        assertThat(starts.keySet()).containsExactly("r/a", "r/b");
        assertThat(starts.get("r/a")).containsExactly(new int[]{1, 1, 2});
        assertThat(starts.get("r/b")).containsExactly(new int[]{2, 2, 2});
    }

    @Test
    void aBlockInsideAStrandKeepsItsOwnHolds() {
        final PathUse path = path(step(R, step(PathStep.CONCURRENT,
                step(PathStep.RUN, step(A), step(PathStep.CONCURRENT,
                        step(PathStep.RUN, step(B)),
                        step(PathStep.RUN, step(C)))),
                step(PathStep.RUN, step(D)))));
        final PathShapes shapes = shapes();

        assertThat(uuids(shapes.momentsIn(path))).containsExactly(
                List.of("r"), List.of("r/a"), List.of("r/b"), List.of("r/c"), List.of("r/d"));
        assertThat(shapes.runs(path)).containsExactly(0, 1, 1, 2, 2);
        assertThat(shapes.holds(path)).containsExactly(-1, 4, 3, 4, 5);
        final Map<String, List<int[]>> starts = shapes.runStarts(path);
        assertThat(starts.get("r/a")).containsExactly(new int[]{1, 1, 2});
        assertThat(starts.get("r/b")).containsExactly(new int[]{1, 2, 2});
        assertThat(starts.get("r/c")).containsExactly(new int[]{2, 3, 2});
        assertThat(starts.get("r/d")).containsExactly(new int[]{2, 4, 2});
    }

    @Test
    void aBlockOfTurnsOfOneNodeIsAStrandPerTurn() {
        final int a = step(A);
        final PathUse path = path(step(R, step(PathStep.CONCURRENT, step(PathStep.RUN, a, a, a))));
        final PathShapes shapes = shapes();

        assertThat(uuids(shapes.momentsIn(path))).containsExactly(
                List.of("r"), List.of("r/a"), List.of("r/a"), List.of("r/a"));
        assertThat(shapes.runs(path)).containsExactly(0, 1, 2, 3);
        assertThat(shapes.holds(path)).containsExactly(-1, 2, 3, 4);
        assertThat(shapes.runStarts(path).get("r/a"))
                .containsExactly(new int[]{1, 1, 3}, new int[]{2, 2, 3}, new int[]{3, 3, 3});
        assertThat(shapes.text(path)).isEqualTo("{a, a, a}");
    }

    @Test
    void aMissingShapeOrNodeLightsNothing() {
        final List<String> nodes = new ArrayList<>(NODES);
        nodes.add("r/gone");
        final int gone = nodes.size() - 1;
        final PathUse path = path(step(R, step(A), 99, step(gone), step(nodes.size())));
        final PathShapes shapes = new PathShapes(TREE, new Paths(nodes, steps, List.of(), List.of()));

        assertThat(uuids(shapes.momentsIn(path))).containsExactly(List.of("r"), List.of("r/a"));
        assertThat(shapes.steps(path)).isEqualTo(2);
        assertThat(shapes.text(path)).isEqualTo("a");
        assertThat(shapes.momentsIn(path(99))).isEmpty();
        assertThat(shapes.steps(path(99))).isZero();
    }

    @Test
    void aNodeThatRanSomethingShowsItInBrackets() {
        final PathUse path = path(step(R, step(A, step(B), step(C)), step(D)));

        assertThat(shapes().text(path)).isEqualTo("a (b > c) > d");
    }

    @Test
    void runsAtTheSameTimeAreBracedAndParted() {
        final PathUse path = path(step(R, step(PathStep.CONCURRENT,
                step(PathStep.RUN, step(A)),
                step(PathStep.RUN, step(B), step(C)))));

        assertThat(shapes().text(path)).isEqualTo("{a | b > c}");
    }

    @Test
    void anUnfinishedRunIsSquareBracketed() {
        final PathUse path = path(step(R, step(PathStep.UNFINISHED, step(A), step(B)), step(C)));

        assertThat(shapes().text(path)).isEqualTo("[a > b] > c");
    }

    @Test
    void turnsOfOneNodeArePartedByCommas() {
        final int a = step(A);
        final PathUse path = path(step(R, a, a));

        assertThat(shapes().text(path)).isEqualTo("a, a");
    }

    @Test
    void aRootThatRanNothingIsNamedForTheRoot() {
        final PathUse path = path(step(R));

        assertThat(shapes().text(path)).isEqualTo("r");
    }

    @Test
    void aNameIsShortenedOnlyWhereItStaysUnique() {
        final PathNode tree = TestPathwayLayout.node("r",
                TestPathwayLayout.node("r/X.load"),
                TestPathwayLayout.node("r/Y.load"),
                TestPathwayLayout.node("r/Z.save"),
                TestPathwayLayout.node("r/q/Z.save"));
        final List<String> nodes = List.of("r", "r/X.load", "r/Y.load", "r/Z.save", "r/q/Z.save");
        final PathUse path = path(step(R, step(1), step(2), step(3), step(4)));
        final PathShapes shapes = new PathShapes(tree, new Paths(nodes, steps, List.of(), List.of()));

        assertThat(shapes.text(path)).isEqualTo("X.load > Y.load > save > save");
    }

    private int step(final int node, final int... children) {
        final List<Integer> list = new ArrayList<>();
        for (final int child : children) {
            list.add(child);
        }
        steps.add(new PathStep(node, list));
        return steps.size() - 1;
    }

    private PathShapes shapes() {
        return new PathShapes(TREE, new Paths(NODES, steps, List.of(), List.of()));
    }

    private static PathUse path(final int root) {
        return new PathUse(root, 1L, null, null, null, null, null, 0);
    }

    private static List<List<String>> uuids(final List<List<PathNode>> moments) {
        return moments.stream()
                .map(nodes -> nodes.stream().map(PathNode::getUuid).toList())
                .toList();
    }
}
