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

import stroom.pathways.client.presenter.PathwayMarks.Badge;
import stroom.pathways.client.presenter.PathwayMarks.Trail;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * When each ring, veil, name, walk line and badge on a pathway drawing starts and stops.
 */
class TestPathwayMarks {

    // What the css curves `ease-out` and `ease-in` give half way through, worked out apart from the code.
    private static final double EASE_OUT_HALF = 0.6846431874274606;
    private static final double EASE_IN_HALF = 0.31535681257253945;

    @Test
    void aChangeRingsEachNodeRunsTimesOneAfterAnother() {
        final PathwayMarks marks = PathwayMarks.changed(Set.of("a"), 3);

        assertThat(marks.walk()).isFalse();
        assertThat(marks.ringed()).containsExactly("a");
        assertThat(marks.ring("a", 0)).isZero();
        assertThat(marks.ring("a", 550)).isCloseTo(0.5, within(1e-9));
        assertThat(marks.ring("a", 1100)).isZero();
        assertThat(marks.ring("a", 2200 + 550)).isCloseTo(0.5, within(1e-9));
        assertThat(marks.ring("a", 3300)).isNegative();
        assertThat(marks.ring("b", 0)).isNegative();
        assertThat(marks.moving(3299)).isTrue();
        assertThat(marks.moving(3300)).isFalse();
        assertThat(marks.veil("a", 0)).isZero();
        assertThat(marks.label("a", 0)).isEqualTo(1);
        assertThat(PathwayMarks.changed(Set.of("a"), 0).ringed()).isEmpty();
    }

    @Test
    void aWalkRingsANodeAtEveryPlaceAndTheLatestRunningRingWins() {
        final PathwayMarks marks = walked(Map.of("a", List.of(0, 2)), Map.of(), List.of());

        assertThat(marks.walk()).isTrue();
        assertThat(marks.ring("a", 500)).isCloseTo(500 / 1100.0, within(1e-9));
        assertThat(marks.ring("a", 900)).isCloseTo(100 / 1100.0, within(1e-9));
        assertThat(marks.ring("a", 1100)).isCloseTo(300 / 1100.0, within(1e-9));
        assertThat(marks.ring("a", 1900)).isNegative();
    }

    @Test
    void aWalkedNodeIsUnveiledAndNamedAtItsFirstPlaceAndAnOffPathOneNever() {
        final PathwayMarks marks = walked(Map.of("a", List.of(2, 4)), Map.of(), List.of());

        assertThat(marks.veil("a", 0)).isEqualTo(0.55);
        assertThat(marks.veil("a", 800)).isEqualTo(0.55);
        assertThat(marks.veil("a", 925)).isCloseTo(0.55 * (1 - EASE_OUT_HALF), within(1e-6));
        assertThat(marks.veil("a", 1050)).isZero();
        assertThat(marks.veil("a", 5000)).isZero();
        assertThat(marks.label("a", 0)).isEqualTo(0.45);
        assertThat(marks.label("a", 925)).isCloseTo(0.45 + (0.55 * EASE_OUT_HALF), within(1e-6));
        assertThat(marks.label("a", 1050)).isEqualTo(1);
        assertThat(marks.veil("off", 0)).isEqualTo(0.78);
        assertThat(marks.veil("off", 5000)).isEqualTo(0.78);
        assertThat(marks.label("off", 0)).isEqualTo(0.22);
    }

    @Test
    void aWalkLineIsDrawnBeforeEachArrivalAndClearedAfterItOrAfterItsHold() {
        final PathwayMarks marks = walked(
                Map.of("r", List.of(0), "a", List.of(1, 3)),
                Map.of(),
                List.of(0, 2, 2, 3));

        assertThat(marks.trail("r", 200)).isNull();
        assertThat(marks.trail("a", 0)).isNull();
        assertThat(marks.trail("a", 200)).isEqualTo(new Trail(0.5, 1));
        assertThat(marks.trail("a", 400)).isEqualTo(new Trail(1, 1));
        assertThat(marks.trail("a", 700)).isEqualTo(new Trail(1, 1));
        assertThat(marks.trail("a", 800)).isNull();
        assertThat(marks.trail("a", 900)).isEqualTo(new Trail(0.25, 1));
        assertThat(marks.trail("a", 1200)).isEqualTo(new Trail(1, 1));
        final Trail clearing = marks.trail("a", 1400);
        assertThat(clearing.drawn()).isEqualTo(1);
        assertThat(clearing.opacity()).isCloseTo(1 - EASE_IN_HALF, within(1e-6));
        assertThat(marks.trail("a", 1600)).isNull();
        assertThat(marks.moving(2299)).isTrue();
        assertThat(marks.moving(2300)).isFalse();
    }

    @Test
    void aLineReachedTwiceWithoutHoldsClearsAfterEachArrival() {
        final PathwayMarks marks = walked(Map.of("a", List.of(1, 4)), Map.of(), List.of());

        assertThat(marks.trail("a", 600).opacity()).isCloseTo(1 - EASE_IN_HALF, within(1e-6));
        assertThat(marks.trail("a", 800)).isNull();
        assertThat(marks.trail("a", 1200)).isNull();
        assertThat(marks.trail("a", 1400)).isEqualTo(new Trail(0.5, 1));
    }

    @Test
    void aBadgeComesUpAsItsLineIsDrawnAndGoesWhenItsRunIsDone() {
        final PathwayMarks marks = walked(
                Map.of("r", List.of(0), "a", List.of(1), "b", List.of(2)),
                Map.of("r", List.of(run(1, 0, 1)),
                        "a", List.of(run(1, 1, 2)),
                        "b", List.of(run(2, 2, 2), run(1, 2, 3)),
                        "off", List.of(run(1, 1, 1))),
                List.of(0, 2, 2));

        assertThat(marks.badges("r")).containsExactly(new Badge("1/1", 0, 400));
        assertThat(marks.badges("a")).containsExactly(new Badge("1/2", 0, 800));
        assertThat(marks.badges("b")).containsExactly(new Badge("2/2", 400, 800), new Badge("1/3", 400, 800));
        assertThat(marks.badges("off")).isEmpty();

        final Badge held = marks.badges("a").get(0);
        assertThat(held.opacity(-1)).isZero();
        assertThat(held.opacity(200)).isCloseTo(EASE_OUT_HALF, within(1e-6));
        assertThat(held.opacity(400)).isEqualTo(1);
        assertThat(held.opacity(799)).isEqualTo(1);
        assertThat(held.opacity(1000)).isCloseTo(1 - EASE_OUT_HALF, within(1e-6));
        assertThat(held.opacity(1200)).isZero();
    }

    @Test
    void settledMarksAreWhereAWalkEnds() {
        final PathwayMarks marks = walked(
                Map.of("r", List.of(0), "a", List.of(1)),
                Map.of("a", List.of(run(1, 1, 1))),
                List.of()).settled();

        assertThat(marks.walk()).isTrue();
        assertThat(marks.veil("a", 0)).isZero();
        assertThat(marks.label("a", 0)).isEqualTo(1);
        assertThat(marks.veil("off", 0)).isEqualTo(0.78);
        assertThat(marks.label("off", 0)).isEqualTo(0.22);
        assertThat(marks.ring("a", 0)).isNegative();
        assertThat(marks.ringed()).isEmpty();
        assertThat(marks.trail("a", 200)).isNull();
        assertThat(marks.badges("a")).isEmpty();
        assertThat(marks.moving(0)).isFalse();
        assertThat(PathwayMarks.changed(Set.of("a"), 5).settled().ringed()).isEmpty();
    }

    @Test
    void aRingedNodeIsChangingFromTheStartOfItsFirstRingToTheEndOfItsLastEdgesIncluded() {
        final PathwayMarks marks = PathwayMarks.changed(Set.of("a", "b"), 2);

        assertThat(marks.nodesChanging(-100, -1)).isEmpty();
        assertThat(marks.nodesChanging(-100, 0)).containsExactlyInAnyOrder("a", "b");
        assertThat(marks.nodesChanging(1500, 1600)).containsExactlyInAnyOrder("a", "b");
        assertThat(marks.nodesChanging(2200, 2300)).containsExactlyInAnyOrder("a", "b");
        assertThat(marks.nodesChanging(2201, 2300)).isEmpty();
        assertThat(marks.linesChanging(-100, 5000)).isEmpty();
    }

    @Test
    void aMarkThatEndedBetweenTwoMomentsIsChangingOverThem() {
        final PathwayMarks marks = PathwayMarks.changed(Set.of("a"), 1);

        assertThat(marks.nodesChanging(1000, 1200)).containsExactly("a");
        assertThat(marks.nodesChanging(-200, -100)).isEmpty();
        assertThat(marks.nodesChanging(-100, 5000)).containsExactly("a");
    }

    @Test
    void aWalkChangesItsNodesWhileTheirRingsRunOrVeilsLiftAndItsLinesWhileTheirTrailsOrBadgesShow() {
        final PathwayMarks marks = walked(
                Map.of("r", List.of(0), "a", List.of(1)),
                Map.of("a", List.of(run(1, 1, 1))),
                List.of());

        assertThat(marks.nodesChanging(0, 0)).containsExactly("r");
        assertThat(marks.nodesChanging(400, 400)).containsExactlyInAnyOrder("r", "a");
        assertThat(marks.nodesChanging(1101, 1200)).containsExactly("a");
        assertThat(marks.nodesChanging(1501, 2000)).isEmpty();
        assertThat(marks.linesChanging(0, 0)).containsExactly("a");
        assertThat(marks.linesChanging(700, 900)).containsExactly("a");
        assertThat(marks.linesChanging(801, 900)).isEmpty();
    }

    @Test
    void settledMarksChangeNothing() {
        final PathwayMarks marks = walked(
                Map.of("r", List.of(0), "a", List.of(1)),
                Map.of("a", List.of(run(1, 1, 1))),
                List.of()).settled();

        assertThat(marks.nodesChanging(-1e9, 1e9)).isEmpty();
        assertThat(marks.linesChanging(-1e9, 1e9)).isEmpty();
        assertThat(PathwayMarks.changed(Set.of("a"), 5).settled().nodesChanging(-1e9, 1e9)).isEmpty();
    }

    @Test
    void aWalkRedrawnInPlaceStartsAfreshWithNothingCarriedFromTheOneBefore() {
        final List<Integer> holds = List.of();
        final PathwayStep first = new PathwayStep(TestPathwayStep.walking("r/a"),
                walked(Map.of("r", List.of(0), "r/a", List.of(1)), Map.of(), holds), 1, 0);
        final PathwayStep second = first.next(TestPathwayStep.walking("r/a"),
                walked(Map.of("r", List.of(0), "r/a", List.of(2)), Map.of(), holds), 5000);
        final int root = 0;
        final int a = 1;
        final int b = 2;

        assertThat(first.node(a, 5000).veil()).isZero();
        assertThat(second.node(root, 5000).veil()).isEqualTo(0.55);
        assertThat(second.node(root, 5000).label()).isEqualTo(0.45);
        assertThat(second.node(a, 5000 + 799).veil()).isEqualTo(0.55);
        assertThat(second.node(a, 5000 + 799).label()).isEqualTo(0.45);
        assertThat(second.node(a, 5000 + 800 + 250).veil()).isZero();
        assertThat(second.node(a, 5000 + 800 + 250).label()).isEqualTo(1);
        assertThat(second.node(b, 5000).veil()).isEqualTo(0.78);
    }

    private static PathwayMarks walked(final Map<String, List<Integer>> wanted,
                                       final Map<String, List<int[]>> runStarts,
                                       final List<Integer> holds) {
        return PathwayMarks.walked(wanted, runStarts, holds);
    }

    private static int[] run(final int run, final int moment, final int of) {
        return new int[]{run, moment, of};
    }
}
