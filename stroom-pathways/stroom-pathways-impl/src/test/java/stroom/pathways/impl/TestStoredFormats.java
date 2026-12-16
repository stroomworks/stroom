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
import stroom.pathways.impl.PathwaySerde.StoredChange;
import stroom.pathways.shared.PathwaySummary;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.Constraint;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.NamePathKey;
import stroom.pathways.shared.pathway.NanoTimeRange;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathStep;
import stroom.pathways.shared.pathway.PathUse;
import stroom.pathways.shared.pathway.Paths;
import stroom.pathways.shared.pathway.Pathway;
import stroom.pathways.shared.pathway.PathwayLocks;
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
    void aStoredPathwayKeepsItsPaths() {
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());
        final PathUse path = read.getPaths().getPaths().getFirst();

        assertThat(read.getPaths().getNodes()).containsExactly("node-a", "node-b");
        assertThat(path.getRoot()).isEqualTo(2);
        assertThat(path.getTimesUsed()).isEqualTo(19);
        assertThat(path.getFirstUsedTime()).isEqualTo(NanoTime.ofMillis(4));
        assertThat(path.getLastUsedTime()).isEqualTo(NanoTime.ofMillis(5));
        assertThat(path.getCreatedByTraceId()).isEqualTo("0a0b0c0d");
        assertThat(path.getLastTraceTime())
                .as("when the newest trace to take it ran, which is what decides whether it is still"
                    + " being taken")
                .isEqualTo(NanoTime.ofMillis(6));
    }

    @Test
    void aStoredPathwayKeepsTheShapesItsPathsAreBuiltFrom() {
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());

        assertThat(read.getPaths().getSteps()).containsExactly(
                new PathStep(1, List.of()),
                new PathStep(PathStep.UNFINISHED, List.of(0)),
                new PathStep(0, List.of(0, 1)));
        assertThat(read.getPaths().getPaths().getFirst().getRoot()).isEqualTo(2);
        // The unfinished marker is negative and the length written is not, so it is the one value
        // that could be lost in the round trip.
        assertThat(read.getPaths().getSteps().get(1).isUnfinished()).isTrue();
    }

    @Test
    void aPathwayWithNoPathsYetReadsBackWithNone() {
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
        assertThat(read.getPaths().getPaths()).isEmpty();
        assertThat(read.getPaths().getNodes()).isEmpty();
        assertThat(read.getPaths().getSteps()).isEmpty();
    }

    @Test
    void aSummaryCountsTheNodesAndPathsWithoutReadingTheModel() {
        final PathwaySummary summary = new PathwaySerde(BYTE_BUFFER_FACTORY).readSummary(write());

        // Three nodes: the root and the two children built below. One path.
        assertThat(summary.getNodes()).isEqualTo(3);
        assertThat(summary.getPaths()).isEqualTo(1);
    }

    @Test
    void theCountsTheListReadsDoNotShiftTheModelBehindThem() {
        // The counts sit ahead of the model in an unversioned positional layout, so a full read that
        // did not take them off the front would find the path key where a node count is.
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());

        assertThat(read.getName()).isEqualTo("GET /orders");
        assertThat(read.getRoot().getName()).isEqualTo("GET /orders");
        assertThat(read.getRoot().getChildren()).hasSize(2);
        assertThat(read.getPaths().getPaths()).hasSize(1);
    }

    @Test
    void aDurationWithOneEndLeftOpenIsStoredWithThatEndAbsent() {
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());
        final Map<String, Constraint> constraints = read.getRoot().getConstraints();

        assertThat(constraints.get("duration").getValue())
                .as("both ends learnt, as before")
                .isEqualTo(new NanoTimeRange(NanoTime.ofMillis(1), NanoTime.ofMillis(9)));
        assertThat(constraints.get("bottom.only").getValue())
                .as("the top was left open, so only the bottom was written")
                .isEqualTo(new NanoTimeRange(NanoTime.ofMillis(1), null));
        assertThat(constraints.get("top.only").getValue())
                .isEqualTo(new NanoTimeRange(null, NanoTime.ofMillis(9)));
    }

    @Test
    void aLockFreePathwayStoresNoLocks() {
        // The common case: with nothing locked every lock byte is zero, so every lock reads back as
        // absent.
        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(write());

        assertThat(read.getLocks()).isNull();
        assertThat(read.getRoot().getLocks()).isNull();
        assertThat(read.getRoot().getChildren()).allSatisfy(child ->
                assertThat(child.getLocks()).isNull());
    }

    @Test
    void theSummaryCarriesThePathwaysLocks() {
        final PathwayLocks locks = PathwayLocks.builder()
                .allowConstraintDiscovery(false)
                .allowConstraintMutation(false)
                .build();
        final Pathway pathway = Pathway.builder()
                .name("GET /orders")
                .createTime(NanoTime.ofMillis(1))
                .updateTime(NanoTime.ofMillis(2))
                .lastUsedTime(NanoTime.ofMillis(3))
                .pathKey(new NamePathKey("GET /orders"))
                .root(new PathNode("GET /orders"))
                .locks(locks)
                .build();

        final PathwaySummary summary = new PathwaySerde(BYTE_BUFFER_FACTORY).readSummary(copied(pathway));

        assertThat(summary.getLocks()).isEqualTo(locks);
        assertThat(new PathwaySerde(BYTE_BUFFER_FACTORY).readSummary(write()).getLocks())
                .as("a pathway with nothing locked has no locks to show")
                .isNull();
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
                .nodePath(List.of("GET /orders", "Commit"))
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
                        .nodePath(List.of("GET /orders"))
                        .children(List.of(child))
                        .locks(PathwayLocks.builder().allowNodeDiscovery(false).build())
                        .build())
                .locks(PathwayLocks.builder()
                        .allowNodeDiscovery(false)
                        .allowConstraintMutation(false)
                        .build())
                .build();

        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(copied(pathway));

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

    @Test
    void aNodeKeepsWhenItLastChanged() {
        final PathNode changed = new PathNode("Commit").copy()
                .timesChanged(3)
                .lastChangedTime(NanoTime.ofMillis(5))
                .build();
        final Pathway pathway = Pathway.builder()
                .name("GET /orders")
                .createTime(NanoTime.ofMillis(1))
                .updateTime(NanoTime.ofMillis(2))
                .lastUsedTime(NanoTime.ofMillis(3))
                .pathKey(new NamePathKey("GET /orders"))
                .root(new PathNode("GET /orders").copy()
                        .children(List.of(changed))
                        .build())
                .build();

        final Pathway read = new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(copied(pathway));

        assertThat(read.getRoot().getLastChangedTime())
                .as("a node nothing has changed has no time")
                .isNull();
        assertThat(read.getRoot().getChildren().getFirst().getLastChangedTime())
                .isEqualTo(NanoTime.ofMillis(5));
        assertThat(read.getRoot().getChildren().getFirst().getTimesChanged()).isEqualTo(3);
    }

    @Test
    void aPathwayWrittenInAnEarlierFormatIsRefused() {
        for (final byte earlier : new byte[]{1, 2, 3}) {
            final ByteBuffer stored = write();
            stored.put(0, earlier);

            assertThatThrownBy(() -> new PathwaySerde(BYTE_BUFFER_FACTORY).readPathway(stored))
                    .as("format " + earlier)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("pathways table has to be cleared");
        }
    }

    @Test
    void aChangeWrittenInAnEarlierFormatIsRefused() {
        final PathwaySerde serde = new PathwaySerde(BYTE_BUFFER_FACTORY);
        final ByteBuffer[] written = new ByteBuffer[1];
        final StoredChange change = new StoredChange(7L, 7L, 1L, null, null, MutationType.NODE_RETIRED, false,
                null, null);
        serde.writeMutation(change, buffer -> {
            final ByteBuffer copy = ByteBuffer.allocateDirect(buffer.remaining());
            copy.put(buffer).flip();
            written[0] = copy;
        });
        assertThat(serde.readMutation(written[0].duplicate()).type())
                .as("the fixture only says something if it reads back as itself first")
                .isEqualTo(MutationType.NODE_RETIRED);

        written[0].put(0, (byte) 2);

        assertThatThrownBy(() -> serde.readMutation(written[0]))
                .as("a row from when this type meant a node was kept rather than deleted")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mutations table has to be cleared");
    }

    private static ByteBuffer copied(final Pathway pathway) {
        final ByteBuffer[] written = new ByteBuffer[1];
        new PathwaySerde(BYTE_BUFFER_FACTORY).writePathway(pathway, 0, buffer -> {
            final ByteBuffer copy = ByteBuffer.allocateDirect(buffer.remaining());
            copy.put(buffer).flip();
            written[0] = copy;
        });
        return written[0];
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
                        Map.of(
                                "duration", new Constraint("duration",
                                        new NanoTimeRange(NanoTime.ofMillis(1), NanoTime.ofMillis(9)), false),
                                "bottom.only", new Constraint("bottom.only",
                                        new NanoTimeRange(NanoTime.ofMillis(1), null), false),
                                "top.only", new Constraint("top.only",
                                        new NanoTimeRange(null, NanoTime.ofMillis(9)), false))))
                .paths(new Paths(
                        List.of("node-a", "node-b"),
                        List.of(new PathStep(1, List.of()),
                                new PathStep(PathStep.UNFINISHED, List.of(0)),
                                new PathStep(0, List.of(0, 1))),
                        List.of(new PathUse(
                                2,
                                19L,
                                NanoTime.ofMillis(4),
                                NanoTime.ofMillis(5),
                                "0a0b0c0d",
                                NanoTime.ofMillis(3),
                                NanoTime.ofMillis(6),
                                0)),
                        List.of("a-traces-doc-uuid")))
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
