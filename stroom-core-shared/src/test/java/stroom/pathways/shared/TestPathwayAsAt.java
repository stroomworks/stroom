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

package stroom.pathways.shared;

import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.ChangedNode;
import stroom.pathways.shared.pathway.NodeUsage;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.Pathway;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TestPathwayAsAt {

    @Test
    void everyNodeOfBothTreesIsGivenItsPath() {
        final PathwayAsAt pathed = asAt(Pathway.builder().name("op").root(tree()).build(), tree()).withPaths();

        assertPaths(pathed.getPathway().getRoot());
        assertPaths(pathed.getLayout());
        assertThat(pathed.getPathway().getName()).isEqualTo("op");
    }

    @Test
    void everythingElseIsKept() {
        final PathwayAsAt asAt = asAt(Pathway.builder().name("op").root(tree()).build(), tree());

        final PathwayAsAt pathed = asAt.withPaths();

        assertThat(pathed.getChanges()).isEqualTo(asAt.getChanges());
        assertThat(pathed.getUsage()).isEqualTo(asAt.getUsage());
        assertThat(pathed.getAsAt()).isEqualTo(asAt.getAsAt());
        assertThat(pathed.getChangeCeiling()).isEqualTo(7L);
        assertThat(pathed.getUsageCeiling()).isEqualTo(9L);
        assertThat(pathed.isFolded()).isTrue();
        assertThat(pathed.getSetChanges()).isEqualTo(asAt.getSetChanges());
        assertThat(pathed.getLayout().getUuid()).isEqualTo(asAt.getLayout().getUuid());
        assertThat(pathed.getLayout().getTimesUsed()).isEqualTo(3L);
    }

    @Test
    void missingTreesStayMissing() {
        assertThat(asAt(null, null).withPaths().getPathway()).isNull();
        assertThat(asAt(null, null).withPaths().getLayout()).isNull();
        assertThat(asAt(Pathway.builder().name("op").build(), null).withPaths().getPathway().getRoot())
                .isNull();
    }

    private static void assertPaths(final PathNode root) {
        assertThat(root.getNodePath()).containsExactly("root");
        final PathNode child = root.getChildren().get(0);
        assertThat(child.getNodePath()).containsExactly("root", "child");
        assertThat(child.getChildren().get(0).getNodePath()).containsExactly("root", "child", "grandchild");
        assertThat(root.getChildren().get(1).getNodePath()).containsExactly("root", "other");
    }

    private static PathNode tree() {
        return node("root", 3L, List.of(
                node("child", 0L, List.of(node("grandchild", 0L, List.of()))),
                node("other", 0L, List.of())));
    }

    private static PathNode node(final String name, final long timesUsed, final List<PathNode> children) {
        return PathNode.builder()
                .uuid(name + "-uuid")
                .name(name)
                .children(children)
                .timesUsed(timesUsed)
                .build();
    }

    private static PathwayAsAt asAt(final Pathway pathway, final PathNode layout) {
        return new PathwayAsAt(pathway,
                Map.of(),
                Map.of("root-uuid", new NodeUsage("root-uuid", 3L, NanoTime.ofSeconds(5))),
                NanoTime.ofSeconds(10),
                7L,
                9L,
                true,
                layout,
                List.of(new ChangedNode(List.of("root"), List.of("duration"))));
    }
}
