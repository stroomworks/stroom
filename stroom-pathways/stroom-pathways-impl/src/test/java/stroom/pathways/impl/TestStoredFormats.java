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

package stroom.pathways.impl;

import stroom.bytebuffer.impl6.ByteBufferFactoryImpl;
import stroom.pathways.shared.PathwaySummary;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.Constraint;
import stroom.pathways.shared.pathway.NamePathKey;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.Pathway;
import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.pathways.shared.pathway.RouteStep;
import stroom.pathways.shared.pathway.RouteUse;
import stroom.pathways.shared.pathway.Routes;
import stroom.pathways.shared.pathway.StringValue;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What a stored pathway does when it was laid out by a different build.
 *
 * <p>Neither the pathway nor the mutation layout carries field names — they are read back by position
 * — so a row from a build that ordered the fields differently cannot be told from a current one by its
 * contents. Each carries a byte saying which shape follows, and reading refuses anything else rather
 * than returning whatever the bytes happened to mean.
 */
class TestStoredFormats {

    private static final ByteBufferFactoryImpl BYTE_BUFFER_FACTORY = new ByteBufferFactoryImpl();

    @Test
    void aPathwayWrittenInAnotherFormatIsRefused() {
        final ByteBuffer stored = write();

        assertThat(new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(stored.duplicate()).getName())
                .as("the fixture only says something if it reads back as itself first")
                .isEqualTo("GET /orders");

        final ByteBuffer foreign = stored.duplicate();
        foreign.put(0, (byte) (foreign.get(0) + 1));

        assertThatThrownBy(() -> new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(foreign))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pathways table has to be cleared");
    }

    @Test
    void aSummaryRefusesItToo() {
        // The list reads only the header of each pathway, so it has to check the same byte — otherwise
        // a page of rows comes back with times and sizes read out of the wrong bytes.
        final ByteBuffer foreign = write();
        foreign.put(0, (byte) (foreign.get(0) + 1));

        assertThatThrownBy(() -> new PathwaySerde(BYTE_BUFFER_FACTORY).readSummary(foreign))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pathways table has to be cleared");
    }

    @Test
    void aStoredPathwayKeepsItsCounts() {
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());

        assertThat(read.getTimesUsed()).isEqualTo(4207);
        assertThat(read.getTimesUpdated()).isEqualTo(31);
    }

    @Test
    void aSummaryReadsTheCountsToo() {
        // The list stops reading before the model, so the counts have to sit ahead of it. Were they
        // written after, a row would show whatever the first bytes of the path key came to.
        final PathwaySummary summary = new PathwaySerde(BYTE_BUFFER_FACTORY).readSummary(write());

        assertThat(summary.getTimesUsed()).isEqualTo(4207);
        assertThat(summary.getTimesUpdated()).isEqualTo(31);
        assertThat(summary.getLastUsedTime()).isEqualTo(NanoTime.ofMillis(3));
    }

    @Test
    void aStoredPathwayKeepsItsRoutes() {
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());
        final RouteUse route = read.getRoutes().getRoutes().getFirst();

        assertThat(read.getRoutes().getNodes()).containsExactly("node-a", "node-b");
        assertThat(route.getRoot()).isEqualTo(2);
        assertThat(route.getTimesUsed()).isEqualTo(19);
        assertThat(route.getFirstUsedTime()).isEqualTo(NanoTime.ofMillis(4));
        assertThat(route.getLastUsedTime()).isEqualTo(NanoTime.ofMillis(5));
        assertThat(route.getCreatedByTraceId()).isEqualTo("0a0b0c0d");
    }

    @Test
    void aStoredPathwayKeepsTheShapesItsRoutesAreBuiltFrom() {
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());

        assertThat(read.getRoutes().getSteps()).containsExactly(
                new RouteStep(1, List.of()),
                new RouteStep(RouteStep.UNFINISHED, List.of(0)),
                new RouteStep(0, List.of(0, 1)));
        assertThat(read.getRoutes().getRoutes().getFirst().getRoot()).isEqualTo(2);
        // The unfinished marker is negative and the length written is not, so it is the one value
        // that could be lost in the round trip.
        assertThat(read.getRoutes().getSteps().get(1).isUnfinished()).isTrue();
    }

    @Test
    void aPathwayWithNoRoutesYetReadsBackWithNone() {
        final Pathway pathway = Pathway.builder()
                .name("GET /orders")
                .createTime(NanoTime.ofMillis(1))
                .updateTime(NanoTime.ofMillis(2))
                .lastUsedTime(NanoTime.ofMillis(3))
                .pathKey(new NamePathKey("GET /orders"))
                .root(new PathNode("GET /orders"))
                .build();

        final ByteBuffer[] written = new ByteBuffer[1];
        new PathwaySerde(BYTE_BUFFER_FACTORY).writePathway(pathway, 0, buffer -> {
            final ByteBuffer copy = ByteBuffer.allocateDirect(buffer.remaining());
            copy.put(buffer).flip();
            written[0] = copy;
        });

        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(written[0]);
        assertThat(read.getRoutes().getRoutes()).isEmpty();
        assertThat(read.getRoutes().getNodes()).isEmpty();
        assertThat(read.getRoutes().getSteps()).isEmpty();
    }

    @Test
    void aSummaryCountsTheNodesAndRoutesWithoutReadingTheModel() {
        final PathwaySummary summary = new PathwaySerde(BYTE_BUFFER_FACTORY).readSummary(write());

        // Three nodes: the root and the two children built below. One route.
        assertThat(summary.getNodes()).isEqualTo(3);
        assertThat(summary.getRoutes()).isEqualTo(1);
    }

    @Test
    void theCountsTheListReadsDoNotShiftTheModelBehindThem() {
        // The counts sit ahead of the model in an unversioned positional layout, so a full read that
        // did not take them off the front would find the path key where a node count is.
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());

        assertThat(read.getName()).isEqualTo("GET /orders");
        assertThat(read.getRoot().getName()).isEqualTo("GET /orders");
        assertThat(read.getRoot().getChildren()).hasSize(2);
        assertThat(read.getRoutes().getRoutes()).hasSize(1);
    }

    @Test
    void aLockFreePathwayStoresNoLocks() {
        // The common case: with nothing locked the flag stays clear and no object carries a lock byte,
        // so every lock reads back as absent.
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());

        assertThat(read.getLocks()).isNull();
        assertThat(read.getRoot().getLocks()).isNull();
        assertThat(read.getRoot().getChildren()).allSatisfy(child ->
                assertThat(child.getLocks()).isNull());
    }

    @Test
    void locksAtEveryLevelSurviveTheRoundTrip() {
        final Constraint lockedConstraint = Constraint.builder()
                .name("attribute.http.method")
                .value(new StringValue("GET"))
                .optional(false)
                .locks(PathwayLocks.builder().allowConstraintMutation(false).build())
                .build();
        final PathNode child = PathNode.builder()
                .uuid(UUID.randomUUID().toString())
                .name("Commit")
                .path(List.of("GET /orders", "Commit"))
                .constraints(Map.of(lockedConstraint.getName(), lockedConstraint))
                .locks(PathwayLocks.builder().allowConstraintDiscovery(false).build())
                .build();
        final Pathway pathway = Pathway.builder()
                .name("GET /orders")
                .createTime(NanoTime.ofMillis(1))
                .updateTime(NanoTime.ofMillis(2))
                .lastUsedTime(NanoTime.ofMillis(3))
                .pathKey(new NamePathKey("GET /orders"))
                .root(PathNode.builder()
                        .uuid(UUID.randomUUID().toString())
                        .name("GET /orders")
                        .path(List.of("GET /orders"))
                        .children(List.of(child))
                        .locks(PathwayLocks.builder().allowNodeDiscovery(false).build())
                        .build())
                .locks(PathwayLocks.builder()
                        .allowNodeDiscovery(false)
                        .allowConstraintMutation(false)
                        .build())
                .build();

        final ByteBuffer[] written = new ByteBuffer[1];
        new PathwaySerde(BYTE_BUFFER_FACTORY).writePathway(pathway, 0, buffer -> {
            final ByteBuffer copy = ByteBuffer.allocateDirect(buffer.remaining());
            copy.put(buffer).flip();
            written[0] = copy;
        });
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(written[0]);

        assertThat(read.getLocks())
                .as("the pathway's own locks")
                .isEqualTo(pathway.getLocks());
        final PathNode readRoot = read.getRoot();
        assertThat(readRoot.getLocks())
                .as("a node's locks")
                .isEqualTo(pathway.getRoot().getLocks());
        final PathNode readChild = readRoot.getChildren().getFirst();
        assertThat(readChild.getLocks()).isEqualTo(child.getLocks());
        assertThat(readChild.getConstraints().get("attribute.http.method").getLocks())
                .as("a constraint keeps the only lock that means anything to it")
                .isEqualTo(lockedConstraint.getLocks());
    }

    private static ByteBuffer write() {
        final Pathway pathway = Pathway.builder()
                .name("GET /orders")
                .createTime(NanoTime.ofMillis(1))
                .updateTime(NanoTime.ofMillis(2))
                .lastUsedTime(NanoTime.ofMillis(3))
                .timesUsed(4207)
                .timesUpdated(31)
                .pathKey(new NamePathKey("GET /orders"))
                .root(new PathNode(
                        UUID.randomUUID().toString(),
                        "GET /orders",
                        List.of("GET /orders"),
                        List.of(new PathNode("Prepare statement"), new PathNode("Commit")),
                        null))
                .routes(new Routes(
                        List.of("node-a", "node-b"),
                        List.of(new RouteStep(1, List.of()),
                                new RouteStep(RouteStep.UNFINISHED, List.of(0)),
                                new RouteStep(0, List.of(0, 1))),
                        List.of(new RouteUse(
                                2,
                                19,
                                NanoTime.ofMillis(4),
                                NanoTime.ofMillis(5),
                                "0a0b0c0d"))))
                .build();

        final ByteBuffer[] written = new ByteBuffer[1];
        new PathwaySerde(BYTE_BUFFER_FACTORY).writePathway(pathway, 0, buffer -> {
            final ByteBuffer copy = ByteBuffer.allocateDirect(buffer.remaining());
            copy.put(buffer).flip();
            written[0] = copy;
        });
        return written[0];
    }
}
