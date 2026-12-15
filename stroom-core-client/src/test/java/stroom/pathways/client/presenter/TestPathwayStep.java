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
import stroom.pathways.client.presenter.PathwayStep.BadgeNow;
import stroom.pathways.client.presenter.PathwayStep.LineNow;
import stroom.pathways.client.presenter.PathwayStep.Pulse;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.NodeChange;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.Pathway;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * How a painted drawing moves, fades, recolours and rings its nodes from one step to the next, worked
 * out against the css easing curves.
 */
class TestPathwayStep {

    // What the css curves `ease` and `ease-out` give half way through, worked out apart from the code.
    private static final double EASE_HALF = 0.802403387584857;
    private static final double EASE_OUT_HALF = 0.6846431874274606;
    private static final double START = 1000;
    private static final int ROOT = 0;
    private static final int A = 1;
    private static final int B = 2;
    private static final PathNode TREE = tree("r/a", "r/b");
    private static final PathwayMarks NONE = PathwayMarks.changed(Set.of(), 5);

    @Test
    void easeAndEaseOutRunFromNoughtToOneAlongTheCssCurves() {
        assertThat(PathwayStep.ease(0)).isZero();
        assertThat(PathwayStep.ease(1)).isEqualTo(1);
        assertThat(PathwayStep.ease(0.5)).isCloseTo(EASE_HALF, within(1e-6));
        assertThat(PathwayStep.easeOut(0)).isZero();
        assertThat(PathwayStep.easeOut(1)).isEqualTo(1);
        assertThat(PathwayStep.easeOut(0.5)).isCloseTo(EASE_OUT_HALF, within(1e-6));
    }

    @Test
    void aNodeStartsWhereItWasAndEasesToWhereItIsGoing() {
        final PathwayLayout from = both();
        final PathwayStep step = stepped(from);
        final Box was = TestPathwayLayout.at(from, "r/a").box();
        final Box will = TestPathwayLayout.at(step.layout(), "r/a").box();

        assertThat(will).isNotEqualTo(was);
        assertThat(step.node(A, START).box()).isEqualTo(was);
        assertThat(step.node(A, START + 300).box()).isEqualTo(between(was, will, EASE_HALF));
        assertThat(step.node(A, START + 600).box()).isEqualTo(will);
        assertThat(step.moving(START + 599)).isTrue();
        assertThat(step.moving(START + 600)).isFalse();
    }

    @Test
    void aStepArrivingPartWaySetsOffFromWhereEverythingHasGotTo() {
        final PathwayLayout from = both();
        final PathwayStep step = stepped(from);
        final Box midway = step.node(A, START + 300).box();

        final PathwayStep back = step.next(from, NONE, START + 300);

        assertThat(back.node(A, START + 300).box()).isEqualTo(midway);
        assertThat(back.node(A, START + 900).box()).isEqualTo(TestPathwayLayout.at(from, "r/a").box());
    }

    @Test
    void aNodeComingIntoTheModelFadesInAndOneLeavingFadesOut() {
        final PathwayLayout from = both();
        final PathwayStep leaving = stepped(from);
        final PathwayStep coming = new PathwayStep(leaving.layout(), NONE, 1, 0)
                .next(from, NONE, START);

        assertThat(leaving.node(B, START).opacity()).isEqualTo(1);
        assertThat(leaving.node(B, START + 300).opacity()).isCloseTo(1 - EASE_HALF, within(1e-6));
        assertThat(leaving.node(B, START + 600).opacity()).isZero();
        assertThat(coming.node(B, START).opacity()).isZero();
        assertThat(coming.node(B, START + 300).opacity()).isCloseTo(EASE_HALF, within(1e-6));
        assertThat(coming.node(B, START + 600).opacity()).isEqualTo(1);
    }

    @Test
    void aFadeTurnedBackTakesAsMuchLessTimeAsItHadCovered() {
        final PathwayLayout from = both();
        final PathwayStep back = stepped(from).next(from, NONE, START + 300);
        final double shortened = 600 * EASE_HALF;

        assertThat(back.node(B, START + 300).opacity()).isCloseTo(1 - EASE_HALF, within(1e-6));
        assertThat(back.node(B, START + 300 + shortened - 10).opacity()).isLessThan(1);
        assertThat(back.node(B, START + 300 + shortened + 1).opacity()).isEqualTo(1);
    }

    @Test
    void aColourChangesThroughTheColoursBetweenTheTwoBands() {
        final PathwayLayout from = both();
        final PathwayLayout to = layout(TREE, null,
                Map.of("r/a", new NodeChange(1L, NanoTime.ofMillis(TestPathwayLayout.AS_AT - 1000))), from);
        final PathwayStep step = new PathwayStep(from, NONE, 1, 0).next(to, NONE, START);

        assertThat(step.node(A, START).fill()).isEqualTo(rgb(PathwayLayout.NEVER_CHANGED));
        assertThat(step.node(A, START + 300).fill())
                .isEqualTo(between(PathwayLayout.NEVER_CHANGED, PathwayLayout.BANDS.get(0).colour(), EASE_HALF));
        assertThat(step.node(A, START + 600).fill()).isEqualTo(rgb(PathwayLayout.BANDS.get(0).colour()));
        assertThat(step.node(A, START + 300).ring())
                .isEqualTo(between(PathwayLayout.NEVER_CHANGED_RING, PathwayLayout.BANDS.get(0).ring(), EASE_HALF));
    }

    @Test
    void aLineRunsBetweenTheMiddlesOfItsNodesPartWayThroughAStep() {
        final PathwayStep step = stepped(both());
        final double now = START + 300;
        final Box root = step.node(ROOT, now).box();
        final Box a = step.node(A, now).box();

        final LineNow line = step.line(0, now);

        assertThat(line.x1()).isEqualTo(root.cx());
        assertThat(line.y1()).isEqualTo(root.cy());
        assertThat(line.x2()).isEqualTo(a.cx());
        assertThat(line.y2()).isEqualTo(a.cy());
    }

    @Test
    void aLineEasesToTheWidthItIsDrawnAtWhenTheZoomChanges() {
        final PathwayStep step = new PathwayStep(both(), NONE, 1, 0);
        step.scale(1, 0);

        step.scale(0.25, START);

        assertThat(step.line(0, START).width()).isEqualTo(1);
        assertThat(step.line(0, START + 300).width()).isCloseTo(1 + (3 * EASE_HALF), within(1e-6));
        assertThat(step.line(0, START + 600).width()).isEqualTo(4);
    }

    @Test
    void theRingGrowsAndFadesFiveTimesOrOnceAndStartsFurtherOutRoundTheSelectedNode() {
        final PathwayStep five = new PathwayStep(both(), PathwayMarks.changed(Set.of("r/a"), 5), 1, START);
        final PathwayStep once = new PathwayStep(both(), PathwayMarks.changed(Set.of("r/a"), 1), 1, START);

        assertThat(five.pulse(ROOT, START, false)).isNull();
        assertThat(five.pulse(A, START, false)).isEqualTo(new Pulse(2, 1));
        assertThat(five.pulse(A, START, true)).isEqualTo(new Pulse(5, 1));
        final Pulse half = five.pulse(A, START + 550, false);
        assertThat(half.offset()).isCloseTo(2 + (18 * EASE_OUT_HALF), within(1e-6));
        assertThat(half.alpha()).isCloseTo(1 - EASE_OUT_HALF, within(1e-6));
        assertThat(five.pulse(A, START + 1100, false)).isEqualTo(new Pulse(2, 1));
        assertThat(five.pulse(A, START + 5499, false)).isNotNull();
        assertThat(five.pulse(A, START + 5500, false)).isNull();
        assertThat(five.moving(START + 5499)).isTrue();
        assertThat(five.moving(START + 5500)).isFalse();
        assertThat(once.pulse(A, START + 1099, false)).isNotNull();
        assertThat(once.pulse(A, START + 1100, false)).isNull();
    }

    @Test
    void settlingEndsFadesAndRingsButNotMovement() {
        final PathwayStep step = new PathwayStep(both(), NONE, 1, 0)
                .next(without(both()), PathwayMarks.changed(Set.of("r/a"), 5), START);
        final Box midway = step.node(A, START + 300).box();

        step.settle();

        assertThat(step.node(B, START).opacity()).isZero();
        assertThat(step.pulse(A, START, false)).isNull();
        assertThat(step.node(A, START + 300).box()).isEqualTo(midway);
    }

    @Test
    void aLayoutOfOtherNodesOrInAnotherOrderIsRefused() {
        final PathwayStep step = new PathwayStep(both(), NONE, 1, 0);

        assertThat(step.next(layout(tree("r/a", "r/c"), null, Map.of(), null), NONE, START)).isNull();
        assertThat(step.next(layout(tree("r/b", "r/a"), null, Map.of(), null), NONE, START)).isNull();
    }

    @Test
    void aWalkFollowingAChangeOrAChangeFollowingAWalkIsRefused() {
        final PathwayStep change = new PathwayStep(both(), NONE, 1, 0);
        final PathwayStep walk = new PathwayStep(walking("r/a"), walk("r/a"), 1, 0);

        assertThat(change.next(walking("r/a"), walk("r/a"), START)).isNull();
        assertThat(walk.next(both(), NONE, START)).isNull();
        assertThat(walk.next(walking("r/b"), walk("r/b"), START)).isNotNull();
    }

    @Test
    void aWalkVeilsAndRingsTheNodesItReachesAndHoldsBackTheRest() {
        final PathwayStep step = new PathwayStep(walking("r/a"), walk("r/a"), 1, START);

        assertThat(step.node(A, START).veil()).isEqualTo(0.55);
        assertThat(step.node(A, START).label()).isEqualTo(0.45);
        assertThat(step.node(A, START + 650).veil()).isZero();
        assertThat(step.node(A, START + 650).label()).isEqualTo(1);
        assertThat(step.node(B, START + 650).veil()).isEqualTo(0.78);
        assertThat(step.node(B, START + 650).label()).isEqualTo(0.22);
        assertThat(step.pulse(ROOT, START, false)).isEqualTo(new Pulse(2, 1));
        assertThat(step.pulse(A, START, false)).isNull();
        assertThat(step.pulse(A, START + 400, false)).isEqualTo(new Pulse(2, 1));
        assertThat(step.pulse(B, START + 400, false)).isNull();
    }

    @Test
    void anOffPathLineIsFaintAndAWalksLinesJumpToTheirNewLookRatherThanEase() {
        final PathwayStep first = new PathwayStep(walking("r/a"), walk("r/a"), 1, 0);
        final PathwayStep second = first.next(walking("r/b"), walk("r/b"), START);
        final PathwayStep change = new PathwayStep(both(), NONE, 1, 0).next(without(both()), NONE, START);

        assertThat(first.line(0, 0).opacity()).isEqualTo(0.6);
        assertThat(first.line(1, 0).opacity()).isEqualTo(0.18);
        assertThat(second.line(0, START).opacity()).isEqualTo(0.18);
        assertThat(second.line(1, START).opacity()).isEqualTo(0.6);
        assertThat(change.line(1, START + 300).opacity()).isCloseTo(0.6 * (1 - EASE_HALF), within(1e-6));
    }

    @Test
    void aWalkLineGrowsFromTheParentAtLeastThreeWideAndOnlyOnTheLinesThePathRan() {
        final PathwayStep step = new PathwayStep(walking("r/a"), walk("r/a"), 1, START);
        final LineNow line = step.line(0, START);

        final LineNow half = step.walk(0, START + 200);

        assertThat(half.x1()).isEqualTo(line.x1());
        assertThat(half.y1()).isEqualTo(line.y1());
        assertThat(half.x2()).isEqualTo(line.x1() + ((line.x2() - line.x1()) / 2));
        assertThat(half.y2()).isEqualTo(line.y1() + ((line.y2() - line.y1()) / 2));
        assertThat(half.width()).isEqualTo(3);
        assertThat(half.opacity()).isEqualTo(1);
        assertThat(step.walk(0, START)).isNull();
        assertThat(step.walk(0, START + 800)).isNull();
        assertThat(step.walk(1, START + 200)).isNull();
    }

    @Test
    void theFirstBadgeOnEveryLineIsPaintedBeforeAnyLineGetsASecond() {
        final PathwayMarks marks = PathwayMarks.walked(
                Map.of("r", List.of(0), "r/a", List.of(1), "r/b", List.of(1)),
                Map.of("r/a", List.of(new int[]{1, 1, 2}, new int[]{2, 1, 2}),
                        "r/b", List.of(new int[]{1, 1, 1})),
                List.of());
        final PathwayStep step = new PathwayStep(both(), marks, 1, START);
        final LineNow toA = step.line(0, START);

        final List<BadgeNow> badges = step.badges(START + 400);

        assertThat(badges).extracting(BadgeNow::text).containsExactly("1/2", "1/1", "2/2");
        assertThat(badges.get(0).x()).isEqualTo((int) ((toA.x1() + toA.x2()) / 2));
        assertThat(badges.get(0).y()).isEqualTo((int) ((toA.y1() + toA.y2()) / 2));
        assertThat(badges.get(0).opacity()).isEqualTo(1);
        assertThat(step.badges(START + 800)).isEmpty();
    }

    @Test
    void settlingAWalkLeavesItWhereItEnds() {
        final PathwayStep step = new PathwayStep(walking("r/a"), walk("r/a"), 1, START);
        final Box a = step.node(A, START).box();

        assertThat(step.nodeAt(a.left() + 1, a.top() + 1, START)).isNull();
        step.settle();

        assertThat(step.node(A, START).veil()).isZero();
        assertThat(step.node(A, START).label()).isEqualTo(1);
        assertThat(step.node(B, START).veil()).isEqualTo(0.78);
        assertThat(step.node(B, START).label()).isEqualTo(0.22);
        assertThat(step.line(1, START).opacity()).isEqualTo(0.18);
        assertThat(step.walk(0, START + 200)).isNull();
        assertThat(step.pulse(ROOT, START, false)).isNull();
        assertThat(step.moving(START)).isFalse();
        assertThat(step.nodeAt(a.left() + 1, a.top() + 1, START).uuid()).isEqualTo("r/a");
    }

    @Test
    void theFirstPaintTakesItsZoomAtOnceAndLaterOnesEase() {
        final PathwayStep step = new PathwayStep(both(), NONE, 1, 0);

        step.scale(0.25, START);

        assertThat(step.line(0, START).width()).isEqualTo(4);
        assertThat(step.still(START)).isTrue();
        step.scale(1, START);
        assertThat(step.line(0, START + 300).width()).isCloseTo(4 - (3 * EASE_HALF), within(1e-6));
        assertThat(step.still(START + 300)).isFalse();
    }

    @Test
    void aStepFromOneNeverPaintedTakesItsZoomAtOnceAndOneFromAPaintedStepEases() {
        final PathwayStep unpainted = new PathwayStep(both(), NONE, 1, 0).next(both(), NONE, START);
        final PathwayStep painted = new PathwayStep(both(), NONE, 1, 0);
        painted.scale(1, 0);
        final PathwayStep after = painted.next(both(), NONE, START);

        unpainted.scale(0.25, START);
        after.scale(0.25, START);

        assertThat(unpainted.line(0, START).width()).isEqualTo(4);
        assertThat(after.line(0, START).width()).isEqualTo(1);
        assertThat(after.line(0, START + 600).width()).isEqualTo(4);
    }

    @Test
    void aStepIsStillOnceNothingButItsMarksCanChange() {
        final PathwayStep moving = stepped(both());
        final PathwayStep ringing = new PathwayStep(both(), PathwayMarks.changed(Set.of("r/a"), 1), 1, START);
        final PathwayStep scaled = new PathwayStep(both(), NONE, 1, 0);
        scaled.scale(1, 0);
        scaled.scale(0.25, START);

        assertThat(moving.still(START + 599)).isFalse();
        assertThat(moving.still(START + 600)).isTrue();
        assertThat(ringing.still(START)).isTrue();
        assertThat(ringing.moving(START)).isTrue();
        assertThat(scaled.still(START + 599)).isFalse();
        assertThat(scaled.still(START + 600)).isTrue();
    }

    @Test
    void onceStillEveryNodeAndLineIsDrawnAsItEnds() {
        final PathwayLayout from = both();
        final PathwayLayout to = layout(TREE, null,
                Map.of("r/a", new NodeChange(1L, NanoTime.ofMillis(TestPathwayLayout.AS_AT - 1000))), from);
        final PathwayStep moved = stepped(from);
        final PathwayStep recoloured = new PathwayStep(from, NONE, 1, 0).next(to, NONE, START);
        final PathwayStep scaled = new PathwayStep(both(), NONE, 1, 0);
        scaled.scale(1, 0);
        scaled.scale(0.25, START + 100);
        final PathwayStep turned = stepped(from).next(from, NONE, START + 300);

        for (final PathwayStep step : List.of(moved, recoloured, scaled, turned)) {
            drawnAsItEndsOnceStill(step, START);
        }
    }

    @Test
    void stepsChainedAtRandomAreDrawnAsTheyEndOnceStill() {
        final PathwayLayout from = both();
        final PathwayLayout to = layout(TREE, null,
                Map.of("r/a", new NodeChange(1L, NanoTime.ofMillis(TestPathwayLayout.AS_AT - 1000))), from);
        final List<PathwayLayout> layouts = List.of(from, to, without(from));
        final double[] zooms = {1, 0.25, 0.1, 0.5};
        final Random random = new Random(7);
        for (int run = 0; run < 300; run++) {
            PathwayStep step = new PathwayStep(from, NONE, 1, 0);
            step.scale(1, 0);
            double now = START;
            for (int change = 0; change < 4; change++) {
                now += random.nextInt(700);
                if (random.nextBoolean()) {
                    step = step.next(layouts.get(random.nextInt(3)), NONE, now);
                } else {
                    step.scale(zooms[random.nextInt(4)], now);
                }
            }
            drawnAsItEndsOnceStill(step, now);
        }
    }

    private static void drawnAsItEndsOnceStill(final PathwayStep step, final double from) {
        double now = from;
        while (!step.still(now)) {
            now++;
        }
        final double end = now + 100_000;
        for (int i = 0; i < step.layout().nodes().size(); i++) {
            assertThat(step.node(i, now)).as("node %s at %s", i, now).isEqualTo(step.node(i, end));
        }
        for (int i = 0; i < step.layout().lines().size(); i++) {
            assertThat(step.line(i, now)).as("line %s at %s", i, now).isEqualTo(step.line(i, end));
        }
    }

    @Test
    void theMarkedNodesAndLinesAreThePlacesOfThoseWhoseMarksChangeBetweenTwoMoments() {
        final PathwayMarks marks = PathwayMarks.walked(
                Map.of("r", List.of(0), "r/a", List.of(1), "off", List.of(1)),
                Map.of("r/a", List.of(new int[]{1, 1, 1}), "off", List.of(new int[]{1, 1, 1})),
                List.of());
        final PathwayStep step = new PathwayStep(walking("r/a"), marks, 1, START);

        assertThat(step.nodesMarked(START, START)).containsExactly(ROOT);
        assertThat(step.nodesMarked(START + 400, START + 400)).containsExactlyInAnyOrder(ROOT, A);
        assertThat(step.nodesMarked(START + 1501, START + 2000)).isEmpty();
        assertThat(step.linesMarked(START, START + 100)).containsExactly(0);
        assertThat(step.linesMarked(START + 801, START + 900)).isEmpty();
    }

    @Test
    void everyFrameThatDrawsARingIsFollowedByOneThatMarksItsNode() {
        final PathwayStep step = new PathwayStep(both(), PathwayMarks.changed(Set.of("r/a"), 5), 1, START);
        double before = START;
        final Random random = new Random(1);
        int checked = 0;
        while (step.moving(before)) {
            final double now = before + 1 + random.nextInt(150);
            if (step.pulse(A, before, false) != null) {
                assertThat(step.nodesMarked(before, now)).as("from %s to %s", before, now).contains(A);
                checked++;
            }
            before = now;
        }
        assertThat(checked).isPositive();
    }

    @Test
    void theWidestIsTheWidestLineAsDrawnAtTheZoomOrAWalkLineOverIt() {
        final PathwayStep step = new PathwayStep(both(), NONE, 1, 0);
        final int line = step.layout().lines().stream().mapToInt(PlacedLine::width).max().orElseThrow();

        assertThat(step.widest()).isEqualTo(Math.max(line, 3));
        step.scale(0.1, START);
        assertThat(step.widest()).isEqualTo(Math.max(line, 10));
    }

    @Test
    void eachLineIsMarkedByTheNodeItLeadsInto() {
        final PathwayMarks marks = PathwayMarks.walked(
                Map.of("r", List.of(0), "r/b", List.of(1)), Map.of(), List.of());
        final PathwayStep step = new PathwayStep(walking("r/b"), marks, 1, START);

        assertThat(step.linesMarked(START, START + 100)).containsExactly(1);
        assertThat(step.layout().lines().get(1).child()).isEqualTo("r/b");
    }

    @Test
    void aPointHitsANodeWhereItIsPartWayThroughAStepAndNeverOneLeaving() {
        final PathwayLayout from = both();
        final PathwayStep step = stepped(from);
        final Box midway = step.node(A, START + 300).box();
        final Box leaving = TestPathwayLayout.at(from, "r/b").box();

        assertThat(step.nodeAt(midway.cx(), midway.cy(), START + 300).uuid()).isEqualTo("r/a");
        assertThat(step.nodeAt(midway.left() + midway.size(), midway.cy(), START + 300)).isNull();
        assertThat(step.nodeAt(leaving.cx(), leaving.cy(), START)).isNull();
        final Box arrived = TestPathwayLayout.at(step.layout(), "r/a").box();
        assertThat(step.nodeAt(arrived.cx(), arrived.cy(), START + 600).uuid()).isEqualTo("r/a");
    }

    private static PathwayLayout both() {
        return layout(TREE, null, Map.of(), null);
    }

    // The same nodes with r/b gone from the model, so r/a takes the whole of the root's arc.
    private static PathwayLayout without(final PathwayLayout box) {
        return layout(tree("r/a"), TREE, Map.of(), box);
    }

    private static PathNode tree(final String... children) {
        final PathNode[] nodes = new PathNode[children.length];
        for (int i = 0; i < children.length; i++) {
            nodes[i] = TestPathwayLayout.node(children[i]);
        }
        return TestPathwayLayout.node("r", nodes);
    }

    // Laid out in the box of the layout given, or in its own where that is null.
    private static PathwayLayout layout(final PathNode shown,
                                        final PathNode tree,
                                        final Map<String, NodeChange> changes,
                                        final PathwayLayout box) {
        return new PathwayLayout(TestPathwayLayout.request(shown, tree, changes), box == null
                ? null
                : box.size());
    }

    private static PathwayStep stepped(final PathwayLayout from) {
        return new PathwayStep(from, NONE, 1, 0).next(without(from), NONE, START);
    }

    static PathwayLayout walking(final String child) {
        return new PathwayLayout(new RenderRequest(Pathway.builder().root(TREE).build(), null, Map.of(), Map.of(),
                TestPathwayLayout.AS_AT, 0, 0, false, Set.of("r", child), 1), null);
    }

    private static PathwayMarks walk(final String child) {
        return PathwayMarks.walked(Map.of("r", List.of(0), child, List.of(1)), Map.of(), List.of());
    }

    private static Box between(final Box from, final Box to, final double along) {
        return Box.around(
                from.cx() + ((to.cx() - from.cx()) * along),
                from.cy() + ((to.cy() - from.cy()) * along),
                from.size() + ((to.size() - from.size()) * along));
    }

    private static String between(final String from, final String to, final double along) {
        final StringBuilder rgb = new StringBuilder("rgb(");
        for (int i = 1; i < 7; i += 2) {
            final int a = Integer.parseInt(from.substring(i, i + 2), 16);
            final int b = Integer.parseInt(to.substring(i, i + 2), 16);
            rgb.append(i == 1
                    ? ""
                    : ", ").append(Math.round(a + ((b - a) * along)));
        }
        return rgb.append(")").toString();
    }

    private static String rgb(final String hex) {
        return between(hex, hex, 0);
    }
}
