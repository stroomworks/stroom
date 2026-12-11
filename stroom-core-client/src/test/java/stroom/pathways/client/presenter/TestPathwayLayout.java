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
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.NodeChange;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.Pathway;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Where the pathway drawing puts each node, what colour it gives it, and which node a point lands on.
 */
class TestPathwayLayout {

    private static final double RING = 170;
    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;
    static final long AS_AT = 1_000_000_000_000L;

    @Test
    void eachNodeTakesTheShareOfItsParentsArcThatItsLeavesComeTo() {
        final PathNode root = node("r",
                node("r/a", node("r/a/1"), node("r/a/2")),
                node("r/b"));
        final PathwayLayout layout = new PathwayLayout(request(root, null, Map.of()), null);

        assertAround(layout, "r", "r/a", RING, 2 * Math.PI / 3);
        assertAround(layout, "r", "r/b", RING, -Math.PI / 3);
        assertAround(layout, "r", "r/a/1", 2 * RING, Math.PI / 3);
        assertAround(layout, "r", "r/a/2", 2 * RING, Math.PI);
    }

    @Test
    void aNodeTheModelDoesNotHoldSitsOnItsParentAndTakesNoShare() {
        final PathwayLayout layout = withAbsent();

        assertAround(layout, "r", "r/a", RING, Math.PI / 2);
        assertAround(layout, "r", "r/b", RING, -Math.PI / 2);
        final PlacedNode root = at(layout, "r");
        for (final String uuid : List.of("r/c", "r/c/1")) {
            final PlacedNode absent = at(layout, uuid);
            assertThat(absent.absent()).isTrue();
            assertThat(absent.x()).isEqualTo(root.x());
            assertThat(absent.y()).isEqualTo(root.y());
        }
        assertThat(at(layout, "r/a").absent()).isFalse();
        assertThat(line(layout, "r/c").absent()).isTrue();
        assertThat(line(layout, "r/a").absent()).isFalse();
    }

    @Test
    void theColourChangesAtFiveMinutesAnHourAndADay() {
        final List<PathNode> children = new ArrayList<>();
        final Map<String, NodeChange> changes = new HashMap<>();
        final long[] ages = {5 * MINUTE - 1, 5 * MINUTE, HOUR - 1, HOUR, DAY - 1, DAY};
        for (int i = 0; i < ages.length; i++) {
            children.add(node("r/" + i));
            changes.put("r/" + i, new NodeChange(1L, NanoTime.ofMillis(AS_AT - ages[i])));
        }
        children.add(node("r/never"));
        final PathNode root = node("r", children.toArray(new PathNode[0]));
        final PathwayLayout layout = new PathwayLayout(request(root, null, changes), null);

        final int[] bands = {0, 1, 1, 2, 2, 3};
        for (int i = 0; i < ages.length; i++) {
            final PlacedNode node = at(layout, "r/" + i);
            assertThat(node.fill()).isEqualTo(PathwayLayout.BANDS.get(bands[i]).colour());
            assertThat(node.ring()).isEqualTo(PathwayLayout.BANDS.get(bands[i]).ring());
        }
        assertThat(at(layout, "r/never").fill()).isEqualTo(PathwayLayout.NEVER_CHANGED);
        assertThat(at(layout, "r/never").ring()).isEqualTo(PathwayLayout.NEVER_CHANGED_RING);
    }

    @Test
    void theBoxIsFittedToTheModel() {
        final PathwayLayout layout = new PathwayLayout(request(node("r"), null, Map.of()), null);

        assertThat(layout.size()).isEqualTo(new Size(300, 80, -150, -40));
        assertThat(layout.area()).isEqualTo(new DrawnArea(0, 0, 300, 80));
        assertThat(at(layout, "r").x()).isEqualTo(150);
        assertThat(at(layout, "r").y()).isEqualTo(40);
    }

    @Test
    void aBoxPassedInIsKeptAndTheAreaIsWhereTheModelCameTo() {
        final PathwayLayout big = new PathwayLayout(request(node("r", node("r/a")), null, Map.of()), null);
        assertThat(big.size()).isEqualTo(new Size(470, 80, -320, -40));

        final PathwayLayout small = new PathwayLayout(request(node("r"), null, Map.of()), big.size());

        assertThat(small.size()).isEqualTo(big.size());
        assertThat(small.area()).isEqualTo(new DrawnArea(170, 0, 300, 80));
        assertThat(at(small, "r").x()).isEqualTo(320);
        assertThat(at(small, "r").y()).isEqualTo(40);
    }

    @Test
    void aPointHitsANodeAnywhereInItsSquareBoxAndNotOnItsRing() {
        final PathwayLayout layout = new PathwayLayout(
                request(node("r", node("r/a"), node("r/b")), null, Map.of()), null);
        final PlacedNode root = at(layout, "r");
        final Box box = root.box();

        assertThat(box).isEqualTo(new Box((int) root.x() - root.radius(), (int) root.y() - root.radius(),
                root.radius() * 2));
        assertThat(layout.nodeAt(root.x(), root.y(), Set.of())).isEqualTo(root);
        assertThat(layout.nodeAt(box.left(), box.top(), Set.of())).isEqualTo(root);
        assertThat(layout.nodeAt(box.left() + box.size() - 0.1, box.top() + box.size() - 0.1, Set.of()))
                .isEqualTo(root);
        assertThat(layout.nodeAt(box.left() + box.size(), box.cy(), Set.of())).isNull();
        assertThat(layout.nodeAt(box.left() - 1, box.cy(), Set.of())).isNull();
    }

    @Test
    void aMarkedNodeIsHitOnlyInsideTheCircleItsBoxHolds() {
        final PathwayLayout layout = new PathwayLayout(
                request(node("r", node("r/a"), node("r/b")), null, Map.of()), null);
        final PlacedNode root = at(layout, "r");
        final Box box = root.box();
        final Set<String> round = Set.of("r");

        assertThat(layout.nodeAt(box.cx(), box.cy(), round)).isEqualTo(root);
        assertThat(layout.nodeAt(box.cx() + box.radius(), box.cy(), round)).isEqualTo(root);
        assertThat(layout.nodeAt(box.left(), box.top(), round)).isNull();
    }

    @Test
    void aPointBetweenNodesHitsNothing() {
        final PathwayLayout layout = new PathwayLayout(
                request(node("r", node("r/a"), node("r/b")), null, Map.of()), null);
        final PlacedNode root = at(layout, "r");
        final PlacedNode a = at(layout, "r/a");

        assertThat(layout.nodeAt((root.x() + a.x()) / 2, (root.y() + a.y()) / 2, Set.of())).isNull();
    }

    @Test
    void aNodeTheModelDoesNotHoldIsNeverHit() {
        final PathwayLayout layout = withAbsent();
        final PlacedNode root = at(layout, "r");

        assertThat(layout.nodeAt(root.x(), root.y(), Set.of())).isEqualTo(root);
    }

    @Test
    void whereNodesOverlapTheOneDrawnLastIsHit() {
        final PathNode[] children = new PathNode[100];
        for (int i = 0; i < children.length; i++) {
            children[i] = node("r/" + i);
        }
        final PathwayLayout layout = new PathwayLayout(request(node("r", children), null, Map.of()), null);
        final PlacedNode under = at(layout, "r/10");
        final PlacedNode over = at(layout, "r/11");
        final double x = (under.x() + over.x()) / 2;
        final double y = (under.y() + over.y()) / 2;

        assertThat(layout.nodes().indexOf(over)).isGreaterThan(layout.nodes().indexOf(under));
        assertThat(layout.nodeAt(x, y, Set.of())).isEqualTo(over);
    }

    private static PathwayLayout withAbsent() {
        final PathNode shown = node("r", node("r/a"), node("r/b"));
        final PathNode layout = node("r",
                node("r/a"),
                node("r/c", node("r/c/1")),
                node("r/b"));
        return new PathwayLayout(request(shown, layout, Map.of()), null);
    }

    private static void assertAround(final PathwayLayout layout,
                                     final String parent,
                                     final String child,
                                     final double distance,
                                     final double angle) {
        final PlacedNode from = at(layout, parent);
        final PlacedNode to = at(layout, child);
        assertThat(to.x()).isCloseTo(from.x() + (distance * Math.cos(angle)), within(1e-6));
        assertThat(to.y()).isCloseTo(from.y() + (distance * Math.sin(angle)), within(1e-6));
    }

    static PlacedNode at(final PathwayLayout layout, final String uuid) {
        return layout.nodes().stream()
                .filter(node -> node.uuid().equals(uuid))
                .findFirst()
                .orElseThrow();
    }

    private static PlacedLine line(final PathwayLayout layout, final String child) {
        return layout.lines().stream()
                .filter(line -> line.child().equals(child))
                .findFirst()
                .orElseThrow();
    }

    static PathNode node(final String path, final PathNode... children) {
        final List<String> nodePath = Arrays.asList(path.split("/"));
        return new PathNode(path, nodePath.get(nodePath.size() - 1), nodePath, Arrays.asList(children), null);
    }

    static RenderRequest request(final PathNode shown,
                                         final PathNode layout,
                                         final Map<String, NodeChange> changes) {
        return new RenderRequest(
                Pathway.builder().root(shown).build(),
                layout,
                changes,
                Map.of(),
                AS_AT,
                0,
                0,
                false,
                Collections.emptySet(),
                1);
    }
}
