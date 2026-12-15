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

import stroom.bytebuffer.ByteBufferUtils;
import stroom.bytebuffer.impl6.ByteBufferFactoryImpl;
import stroom.bytebuffer.impl6.ByteBuffers;
import stroom.pathways.shared.PathwaysDoc;
import stroom.pathways.shared.otel.trace.AnyValue;
import stroom.pathways.shared.otel.trace.KeyValue;
import stroom.pathways.shared.otel.trace.NanoDuration;
import stroom.pathways.shared.otel.trace.Span;
import stroom.pathways.shared.otel.trace.SpanKind;
import stroom.pathways.shared.otel.trace.Trace;
import stroom.pathways.shared.pathway.Constraint;
import stroom.pathways.shared.pathway.ConstraintValue;
import stroom.pathways.shared.pathway.DoubleRange;
import stroom.pathways.shared.pathway.IntegerRange;
import stroom.pathways.shared.pathway.IntegerSet;
import stroom.pathways.shared.pathway.LongRange;
import stroom.pathways.shared.pathway.MutationCounts;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.NanoTimeRange;
import stroom.pathways.shared.pathway.NanoTimeValue;
import stroom.pathways.shared.pathway.NodeChange;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.Pathway;
import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.pathways.shared.pathway.PathwayReplay;
import stroom.pathways.shared.pathway.PathwayUsage;
import stroom.pathways.shared.pathway.Regex;
import stroom.pathways.shared.pathway.StringSet;
import stroom.pathways.shared.pathway.StringValue;
import stroom.planb.impl.dao.LmdbWriter;
import stroom.planb.impl.dao.trace.PathwaysDb;
import stroom.util.shared.EntityServiceException;
import stroom.util.shared.NullSafe;
import stroom.util.shared.time.SimpleDuration;
import stroom.util.shared.time.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Holding a model to what it has been given lately.
 *
 * <p>A trace only ever widens a model, so one outlier leaves an envelope that admits everything from
 * then on. The narrowing puts each constraint back to what the day by day account still covers,
 * which is what makes the next widening worth being told about.
 */
class TestPathwayNarrowing {


    private static final ByteBufferFactoryImpl BYTE_BUFFER_FACTORY = new ByteBufferFactoryImpl();
    private static final ByteBuffers BYTE_BUFFERS = new ByteBuffers(BYTE_BUFFER_FACTORY);
    private static final String OPERATION = "ProcessorTaskCreatorJob.run";
    private static final long DAY_MS = 86_400_000L;
    private static final long BASE = 1_700_000_000_000L / DAY_MS * DAY_MS;
    private static final PathwayLocks ALL_LOCKED = PathwayLocks.builder()
            .allowNodeDiscovery(false)
            .allowConstraintDiscovery(false)
            .allowConstraintMutation(false)
            .build();
    private static final PathwayLocks MUTATION_LOCKED = PathwayLocks.builder()
            .allowConstraintMutation(false)
            .build();

    @Test
    void anOutlierThatHasFallenOutOfTheWindowIsNoLongerAllowedFor(@TempDir final Path tempDir) {
        // Day one is slow, the two after it are not. The model has widened to admit the slow one and
        // can never narrow itself again.
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));

        assertThat(duration(tempDir))
                .as("every trace widens, so the model allows everything it has ever seen")
                .isEqualTo(new NanoTimeRange(millis(20), millis(900)));

        // Held to the two days after the outlier.
        narrow(tempDir, day(1));

        assertThat(duration(tempDir))
                .as("narrowed to what the window still covers")
                .isEqualTo(new NanoTimeRange(millis(20), millis(25)));
    }

    @Test
    void narrowingIsRecordedSoAReplayStillFollowsTheModel(@TempDir final Path tempDir) {
        applied(tempDir, List.of(trace(0, 900), trace(1, 20)));
        narrow(tempDir, day(1));

        final List<PathwayMutation> narrowed = narrowings(tempDir);

        assertThat(narrowed).hasSize(1);
        assertThat(narrowed.getFirst().getConstraint()).isEqualTo("duration");
        assertThat(narrowed.getFirst().getOldValue()).isEqualTo(new NanoTimeRange(millis(20), millis(900)));
        assertThat(narrowed.getFirst().getNewValue()).isEqualTo(new NanoTimeValue(millis(20)));
        assertThat(narrowed.getFirst().getSource())
                .as("no trace caused it, so it names no trace store")
                .isEqualTo(-1);
    }

    @Test
    void aModelAlreadyAsNarrowAsItsWindowIsLeftAlone(@TempDir final Path tempDir) {
        applied(tempDir, List.of(trace(0, 20), trace(1, 25)));

        assertThat(narrow(tempDir, day(0)))
                .as("nothing to narrow is nothing to write, and nothing to push back")
                .isFalse();
    }

    @Test
    void daysOutsideTheWindowAreNotKept(@TempDir final Path tempDir) {
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));

        assertThat(observedValueRecords(tempDir)).isEqualTo(3);
        narrow(tempDir, day(1));
        assertThat(observedValueRecords(tempDir))
                .as("the only thing that bounds what this table holds")
                .isEqualTo(2);
    }

    @Test
    void aHoldWritesWhatItWasGivenOnceRatherThanOncePerTrace(@TempDir final Path tempDir) {
        // Three traces of one day, the last two inside what the first two already covered.
        assertThat(recordsWritten(tempDir, List.of(trace(0, 20), trace(0, 900), trace(0, 500))))
                .as("one day touched is one record written, however many traces were applied to it")
                .isEqualTo(1);
    }

    @Test
    void aTraceInsideWhatTheDayCoversStillMovesItsCounts(@TempDir final Path tempDir) {
        // This used to write nothing: a trace that widened no value left the day as it was, and
        // writing it back would have serialised the whole day to say so. A day now counts how many
        // traces took each walk and how busy each node was, so every applied trace moves it and the
        // saving is gone. What is still true is that the values do not move.
        applied(tempDir, List.of(trace(0, 20), trace(0, 900)));
        final Object covered = duration(tempDir);

        assertThat(recordsWritten(tempDir, List.of(trace(0, 500)))).isEqualTo(1);
        assertThat(duration(tempDir))
                .as("a trace inside what the day already covers widens nothing")
                .isEqualTo(covered);
    }

    @Test
    void twoDaysInOneHoldAreWrittenApart(@TempDir final Path tempDir) {
        assertThat(recordsWritten(tempDir, List.of(trace(0, 20), trace(1, 900)))).isEqualTo(2);
    }

    @Test
    void aPathNothingTakesAnyMoreIsDropped(@TempDir final Path tempDir) {
        // Two shapes: the first day runs one child, the days after it run two.
        applied(tempDir, List.of(withChildren(0, "Ping"), withChildren(1, "Ping", "Commit"),
                withChildren(2, "Ping", "Commit")));

        assertThat(onlyPathway(tempDir).getPaths().getPaths()).hasSize(2);

        narrow(tempDir, day(1));

        assertThat(onlyPathway(tempDir).getPaths().getPaths())
                .as("the shape nothing has run since is no longer a way through the work")
                .hasSize(1);
        assertThat(mutations(tempDir)).anyMatch(m -> MutationType.PATH_DROPPED.equals(m.getType()));
    }

    @Test
    void aNodeNothingCarriesAnyMoreIsDeleted(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit"), withChildren(1, "Ping"),
                withChildren(2, "Ping")));
        final PathNode was = child(tempDir, "Commit");
        final long last = lastSequence(tempDir);

        narrow(tempDir, day(1));

        assertThat(child(tempDir, "Commit")).isNull();
        assertThat(child(tempDir, "Ping")).isNotNull();
        assertThat(since(tempDir, last))
                .filteredOn(m -> "Commit".equals(m.getNodePath().getLast()))
                .as("a row taking off each constraint it held, then the one deleting it")
                .extracting(PathwayMutation::getType)
                .containsExactlyElementsOf(deletionOf(was, MutationType.NODE_RETIRED));
    }

    @Test
    void aSpanAndTheValuesItCoversAreNotADifferentConstraint(@TempDir final Path tempDir) {
        // Carried, then not, then carried again. The model names the two counts it was given; the
        // window summarises the same two as a span, because that is how it summarises anything that
        // orders. The two say the same thing and neither should be written over the other.
        applied(tempDir, List.of(withChildren(0, "Ping"), withChildren(1), withChildren(2, "Ping")));

        assertThat(occurrences(tempDir, "Ping")).isEqualTo(new IntegerSet(Set.of(0, 1)));

        assertThat(narrow(tempDir, day(0)))
                .as("nothing is narrower than anything, so there is nothing to write")
                .isFalse();
        assertThat(mutations(tempDir)).noneMatch(m -> MutationType.CONSTRAINT_NARROWED.equals(m.getType()));
    }

    @Test
    void aSpanTheModelDoesNotCoverInFullIsNoNarrowing(@TempDir final Path tempDir) {
        // Carried once, then three times. The window gives those back as one to three, and the model
        // was never given a two.
        applied(tempDir, List.of(withChildren(0, "Ping"), withChildren(1, "Ping", "Ping", "Ping")));

        assertThat(occurrences(tempDir, "Ping")).isEqualTo(new IntegerSet(Set.of(1, 3)));

        narrow(tempDir, day(0));

        assertThat(occurrences(tempDir, "Ping"))
                .as("holding it to one to three would have it start admitting a two it was never given")
                .isEqualTo(new IntegerSet(Set.of(1, 3)));
    }

    @Test
    void aConstraintEditedToAnotherKindIsNotNarrowed(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping"), withChildren(1, "Ping", "Ping", "Ping")));

        for (final ConstraintValue wider : List.of(new DoubleRange(0.0, 5.0), new LongRange(0L, 5L))) {
            final Constraint before = child(tempDir, "Ping").getConstraints().get("occurrences");
            assertThat(edited(tempDir, child(tempDir, "Ping").getUuid(), before,
                    before.copy().value(wider).build())).isTrue();

            narrow(tempDir, day(0));

            assertThat(occurrences(tempDir, "Ping"))
                    .as("the window saw whole numbers, which say nothing about a range of another kind")
                    .isEqualTo(wider);
        }
        assertThat(mutations(tempDir)).noneMatch(m -> MutationType.CONSTRAINT_NARROWED.equals(m.getType()));
    }

    @Test
    void aSetNarrowedToFewerValuesIsStillASet(@TempDir final Path tempDir) {
        // Carried twice, then not at all, then once. The model names all three counts. Drop the day
        // that carried it twice and the window has a nought and a one left, which it summarises as a
        // span because that is how it summarises anything that orders.
        applied(tempDir, List.of(
                withChildren(0, "Ping", "Ping"),
                withChildren(1),
                withChildren(2, "Ping")));

        assertThat(occurrences(tempDir, "Ping")).isEqualTo(new IntegerSet(Set.of(0, 1, 2)));

        narrow(tempDir, day(1));

        assertThat(occurrences(tempDir, "Ping"))
                .as("the two values it was given are named, not handed back as the span they arrived in")
                .isEqualTo(new IntegerSet(Set.of(0, 1)));
    }

    @Test
    void deletingANodeDeletesWhatRanUnderIt(@TempDir final Path tempDir) {
        applied(tempDir, List.of(nested(0, "Commit", "Batch"), withChildren(1, "Ping")));
        final PathNode commit = child(tempDir, "Commit");
        final PathNode batch = child(commit, "Batch");
        final long last = lastSequence(tempDir);

        narrow(tempDir, day(1));

        assertThat(child(tempDir, "Commit")).isNull();
        final List<MutationType> expected = new ArrayList<>(deletionOf(batch, MutationType.NODE_RETIRED));
        expected.addAll(deletionOf(commit, MutationType.NODE_RETIRED));
        assertThat(since(tempDir, last))
                .filteredOn(m -> m.getNodePath().size() > 1)
                .as("deepest first, so winding back puts the parent back before its child")
                .extracting(PathwayMutation::getType)
                .containsExactlyElementsOf(expected);
    }

    @Test
    void windingBackPastADeletionPutsTheNodesBackAsTheyWere(@TempDir final Path tempDir) {
        applied(tempDir, List.of(nested(0, "Commit", "Batch"), withChildren(1, "Ping")));
        final PathNode was = child(tempDir, "Commit");
        final long last = lastSequence(tempDir);

        narrow(tempDir, day(1));
        final PathNode before = child(PathwayReplay.rewind(onlyPathway(tempDir).getRoot(),
                since(tempDir, last)), "Commit");

        assertSameNode(before, was);
        assertSameNode(child(before, "Batch"), child(was, "Batch"));
    }

    @Test
    void everythingTheNightChangedIsReported(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit"), withChildren(1, "Ping")));
        final int before = mutations(tempDir).size();

        final List<String> lines = new ArrayList<>();
        narrow(tempDir, day(1), (severity, message) -> lines.add(message.get()));

        final int written = mutations(tempDir).size() - before;
        assertThat(written).isPositive();
        assertThat(lines)
                .as("a line for every row the narrowing put in the history, the way a trace says what it"
                    + " widened")
                .hasSize(written);
        assertThat(lines).anyMatch(line -> line.startsWith("Retiring node: "));
    }

    @Test
    void aTraceThatCarriesADeletedNodeAddsItAsNew(@TempDir final Path tempDir) {
        applied(tempDir, List.of(commitCarrying(0, "old"), withChildren(1, "Ping")));
        final String uuid = child(tempDir, "Commit").getUuid();
        narrow(tempDir, day(1));

        addedAsNew(tempDir, uuid);
    }

    @Test
    void theNarrowingNeverBringsBackADeletedNode(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit"), withChildren(1, "Ping", "Commit")));
        removed(tempDir, "Commit");

        narrow(tempDir, day(0));

        assertThat(child(tempDir, "Commit"))
                .as("the window saw it run, but only before it was removed")
                .isNull();
    }

    @Test
    void removingANodeDeletesItAndDropsItsPaths(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit"), withChildren(1, "Ping")));
        final int pathsBefore = onlyPathway(tempDir).getPaths().getPaths().size();
        final PathNode was = child(tempDir, "Commit");
        final long last = lastSequence(tempDir);

        assertThat(removed(tempDir, "Commit")).isTrue();

        assertThat(child(tempDir, "Commit")).isNull();
        assertThat(child(tempDir, "Ping"))
                .as("only the node asked for, and what is under it")
                .isNotNull();
        assertThat(since(tempDir, last))
                .filteredOn(m -> "Commit".equals(m.getNodePath().getLast()))
                .extracting(PathwayMutation::getType)
                .containsExactlyElementsOf(deletionOf(was, MutationType.NODE_REMOVED));
        assertThat(onlyPathway(tempDir).getPaths().getPaths())
                .as("the path that ran Commit is dropped and the one that did not is kept")
                .hasSize(pathsBefore - 1);
        assertThat(mutations(tempDir)).anyMatch(m -> MutationType.PATH_DROPPED.equals(m.getType()));
    }

    @Test
    void theRootCannotBeRemoved(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping")));

        assertThat(removeFromModel(tempDir, onlyPathway(tempDir).getRoot().getUuid())).isFalse();
        assertThat(onlyPathway(tempDir).getRoot()).isNotNull();
    }

    @Test
    void aReplayFromBeforeTheRemovalShowsTheNodeAsItWas(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final long last = lastSequence(tempDir);

        removed(tempDir, "Commit");
        final PathNode before = PathwayReplay.rewind(onlyPathway(tempDir).getRoot(), since(tempDir, last));

        assertSameNode(child(before, "Commit"), was);
    }

    @Test
    void aTraceThatCarriesARemovedNodeAddsItAsNew(@TempDir final Path tempDir) {
        applied(tempDir, List.of(commitCarrying(0, "old")));
        final String uuid = child(tempDir, "Commit").getUuid();
        removed(tempDir, "Commit");

        addedAsNew(tempDir, uuid);
    }

    private static void addedAsNew(final Path dir, final String uuid) {
        final long last = lastSequence(dir);

        applied(dir, List.of(commitCarrying(2, "new")));

        final PathNode commit = child(dir, "Commit");
        assertThat(commit.getUuid()).isNotEqualTo(uuid);
        assertThat(commit.getConstraints())
                .as("nothing carried over from before it went")
                .doesNotContainKey("attribute.old");
        assertThat(commit.getConstraints().get("attribute.new").isOptional())
                .as("required, as a node seen for the first time makes what it carries")
                .isFalse();
        assertThat(since(dir, last))
                .filteredOn(m -> "Commit".equals(m.getNodePath().getLast()))
                .extracting(PathwayMutation::getType)
                .startsWith(MutationType.NODE_ADDED)
                .doesNotContain(MutationType.NODE_RESTORED, MutationType.CONSTRAINT_REMOVED);
    }

    @Test
    void aNodeAlreadyRemovedIsNotRemovedAgain(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final String uuid = child(tempDir, "Commit").getUuid();
        assertThat(removeFromModel(tempDir, uuid)).isTrue();
        final int rows = mutations(tempDir).size();

        assertThat(removeFromModel(tempDir, uuid))
                .as("whoever asked was looking at a model from before the first removal")
                .isFalse();
        assertThat(mutations(tempDir)).hasSize(rows);
    }

    // The rows deleting one node: one per constraint it held, then the one deleting it.
    private static List<MutationType> deletionOf(final PathNode node, final MutationType type) {
        final List<MutationType> rows = new ArrayList<>();
        node.getConstraints().forEach((name, constraint) -> rows.add(MutationType.CONSTRAINT_REMOVED));
        rows.add(type);
        return rows;
    }

    private static void assertSameNode(final PathNode actual, final PathNode expected) {
        assertThat(actual.getUuid()).isEqualTo(expected.getUuid());
        assertThat(actual.getConstraints())
                .as("every constraint back with its value and whether it was optional")
                .isEqualTo(expected.getConstraints());
    }

    private static boolean removed(final Path dir, final String name) {
        return removeFromModel(dir, child(dir, name).getUuid());
    }

    private static boolean removeFromModel(final Path dir, final String uuid) {
        final String name = onlyPathway(dir).getName();
        return new PathwaysService(null, null, null, null, BYTE_BUFFERS, mutationLog(), null, serde(), null)
                .removeFromModel(dir, null, name, name.getBytes(StandardCharsets.UTF_8), uuid);
    }

    @Test
    void removingAConstraintClearsItAndWritesOneChangeRow(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final String constraint = was.getConstraints().keySet().iterator().next();

        assertThat(constraintsRemoved(tempDir, was.getUuid(), constraint)).isTrue();

        final PathNode commit = child(tempDir, "Commit");
        assertThat(commit.getConstraints()).doesNotContainKey(constraint);
        assertThat(commit.getConstraints()).hasSize(was.getConstraints().size() - 1);
        assertThat(from(tempDir, MutationType.CONSTRAINT_REMOVED))
                .hasSize(1)
                .allMatch(m -> constraint.equals(m.getConstraint()));
    }

    @Test
    void aReplayFromBeforeAConstraintWasRemovedShowsIt(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final String constraint = was.getConstraints().keySet().iterator().next();

        constraintsRemoved(tempDir, was.getUuid(), constraint);
        final PathNode before = PathwayReplay.rewind(onlyPathway(tempDir).getRoot(),
                from(tempDir, MutationType.CONSTRAINT_REMOVED));

        assertThat(child(before, "Commit").getConstraints())
                .usingRecursiveComparison()
                .comparingOnlyFields("name", "value", "optional")
                .isEqualTo(was.getConstraints());
    }

    @Test
    void aTraceThatCarriesARemovedConstraintLearnsItAgain(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final String constraint = was.getConstraints().keySet().iterator().next();
        constraintsRemoved(tempDir, was.getUuid(), constraint);
        final long removal = from(tempDir, MutationType.CONSTRAINT_REMOVED).getLast().getSequence();

        applied(tempDir, List.of(withChildren(2, "Ping", "Commit")));

        assertThat(child(tempDir, "Commit").getConstraints()).containsKey(constraint);
        assertThat(mutations(tempDir))
                .anyMatch(m -> MutationType.CONSTRAINT_ADDED.equals(m.getType())
                               && m.getSequence() > removal
                               && constraint.equals(m.getConstraint()));
    }

    @Test
    void constraintsOfARemovedNodeOrNotHeldAreNotRemoved(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final String constraint = was.getConstraints().keySet().iterator().next();
        final int rows = mutations(tempDir).size();

        assertThat(constraintsRemoved(tempDir, was.getUuid(), "no-such-constraint")).isFalse();
        assertThat(constraintsRemoved(tempDir, "no-such-node", constraint)).isFalse();
        assertThat(mutations(tempDir)).hasSize(rows);

        removed(tempDir, "Commit");
        final int afterRemoval = mutations(tempDir).size();
        assertThat(constraintsRemoved(tempDir, was.getUuid(), constraint)).isFalse();
        assertThat(mutations(tempDir)).hasSize(afterRemoval);
    }

    private static boolean constraintsRemoved(final Path dir, final String uuid, final String... constraints) {
        final String name = onlyPathway(dir).getName();
        return new PathwaysService(null, null, null, null, BYTE_BUFFERS, mutationLog(), null, serde(), null)
                .removeConstraintsFromModel(dir, null, name, name.getBytes(StandardCharsets.UTF_8), uuid,
                        List.of(constraints));
    }

    @Test
    void editingAConstraintChangesItsValueAndWritesOneRow(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final Constraint before = firstConstraint(was);

        assertThat(edited(tempDir, was.getUuid(), before,
                before.copy().value(new IntegerRange(1, 5)).build())).isTrue();

        final Constraint after = child(tempDir, "Commit").getConstraints().get(before.getName());
        assertThat(after.getValue()).isEqualTo(new IntegerRange(1, 5));
        assertThat(after.isOptional()).isEqualTo(before.isOptional());
        assertThat(from(tempDir, MutationType.CONSTRAINT_EDITED))
                .singleElement()
                .satisfies(m -> {
                    assertThat(m.getOldValue()).isEqualTo(before.getValue());
                    assertThat(m.getNewValue()).isEqualTo(new IntegerRange(1, 5));
                });
    }

    @Test
    void editingValueAndFlagWritesTwoRowsThatAReplayTakesOff(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final Constraint before = firstConstraint(was);
        final Constraint wanted = before.copy()
                .value(new IntegerRange(1, 5))
                .optional(!before.isOptional())
                .build();

        edited(tempDir, was.getUuid(), before, wanted);

        final List<PathwayMutation> rows = from(tempDir, MutationType.CONSTRAINT_EDITED);
        assertThat(rows)
                .extracting(PathwayMutation::getType)
                .as("newest first, so the flag row was written after the value row")
                .containsExactly(MutationType.CONSTRAINT_OPTIONAL_EDITED, MutationType.CONSTRAINT_EDITED);

        final PathNode now = onlyPathway(tempDir).getRoot();
        final PathNode rewound = PathwayReplay.rewind(now, rows);
        final Constraint undone = child(rewound, "Commit").getConstraints().get(before.getName());
        assertThat(undone.getValue()).isEqualTo(before.getValue());
        assertThat(undone.isOptional()).isEqualTo(before.isOptional());

        PathNode replayed = rewound;
        for (final PathwayMutation row : rows.reversed()) {
            replayed = PathwayReplay.apply(replayed, row);
        }
        assertThat(child(replayed, "Commit").getConstraints().get(before.getName()))
                .isEqualTo(wanted);
    }

    @Test
    void addingAConstraintWritesOneRowThatAReplayTakesOff(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");

        assertThat(edited(tempDir, was.getUuid(), null,
                new Constraint("added", new StringValue("x"), true))).isTrue();

        final Constraint added = child(tempDir, "Commit").getConstraints().get("added");
        assertThat(added.getValue()).isEqualTo(new StringValue("x"));
        assertThat(added.isOptional()).isTrue();

        final List<PathwayMutation> rows = from(tempDir, MutationType.CONSTRAINT_EDITED);
        assertThat(rows).singleElement().satisfies(m -> {
            assertThat(m.getOldValue()).isNull();
            assertThat(m.isOptional()).isTrue();
        });
        final PathNode rewound = PathwayReplay.rewind(onlyPathway(tempDir).getRoot(), rows);
        assertThat(child(rewound, "Commit").getConstraints()).doesNotContainKey("added");
    }

    @Test
    void anEditThatChangesNothingWritesNothing(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final Constraint before = firstConstraint(was);
        final int rows = mutations(tempDir).size();

        assertThat(edited(tempDir, was.getUuid(), before, before)).isFalse();
        assertThat(mutations(tempDir)).hasSize(rows);
    }

    @Test
    void anEditIsRefusedWhereTheModelHasMovedOn(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final Constraint before = firstConstraint(was);
        final int rows = mutations(tempDir).size();

        assertThatThrownBy(() -> edited(tempDir, was.getUuid(),
                before.copy().optional(!before.isOptional()).build(),
                before.copy().value(new IntegerRange(1, 5)).build()))
                .isInstanceOf(EntityServiceException.class)
                .hasMessageContaining("has changed since it was opened");
        assertThatThrownBy(() -> edited(tempDir, was.getUuid(),
                new Constraint("gone", new StringValue("x"), false),
                new Constraint("gone", new StringValue("y"), false)))
                .isInstanceOf(EntityServiceException.class)
                .hasMessageContaining("no longer has");
        assertThatThrownBy(() -> edited(tempDir, was.getUuid(), null, before))
                .isInstanceOf(EntityServiceException.class)
                .hasMessageContaining("already has");
        assertThat(mutations(tempDir)).hasSize(rows);
    }

    @Test
    void anEditIsRefusedOnANodeRemovedOrNotThere(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final Constraint added = new Constraint("added", new StringValue("x"), false);

        assertThatThrownBy(() -> edited(tempDir, "no-such-node", null, added))
                .isInstanceOf(EntityServiceException.class);

        removed(tempDir, "Commit");
        final int rows = mutations(tempDir).size();
        assertThatThrownBy(() -> edited(tempDir, was.getUuid(), null, added))
                .isInstanceOf(EntityServiceException.class)
                .hasMessageContaining("no longer in pathway");
        assertThat(mutations(tempDir)).hasSize(rows);
    }

    @Test
    void anInvalidValueIsRefused(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final String uuid = child(tempDir, "Commit").getUuid();
        final int rows = mutations(tempDir).size();

        for (final ConstraintValue value : Arrays.asList(
                new IntegerRange(5, 1),
                new Regex("("),
                new StringSet(Set.of()),
                new NanoTimeRange(null, null),
                new NanoTimeRange(millis(5), millis(1)),
                null)) {
            assertThatThrownBy(() -> edited(tempDir, uuid, null, new Constraint("added", value, false)))
                    .as(String.valueOf(value))
                    .isInstanceOf(EntityServiceException.class);
        }
        assertThatThrownBy(() -> edited(tempDir, uuid, null, new Constraint(" ", new StringValue("x"), false)))
                .isInstanceOf(EntityServiceException.class);
        assertThat(mutations(tempDir)).hasSize(rows);
    }

    private static Constraint firstConstraint(final PathNode node) {
        return node.getConstraints().values().iterator().next();
    }

    private static boolean edited(final Path dir,
                                  final String uuid,
                                  final Constraint previous,
                                  final Constraint constraint) {
        final String name = onlyPathway(dir).getName();
        return new PathwaysService(null, null, null, null, BYTE_BUFFERS, mutationLog(), null, serde(), null)
                .editConstraintInModel(dir, null, name, name.getBytes(StandardCharsets.UTF_8), uuid, previous,
                        constraint);
    }

    @Test
    void rollingBackALiveNodePutsBackItsConstraintsAndFigures(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final long at = lastSequence(tempDir);
        final Constraint before = firstConstraint(was);
        edited(tempDir, was.getUuid(), before,
                before.copy().value(new IntegerRange(1, 5)).optional(!before.isOptional()).build());
        edited(tempDir, was.getUuid(), null, new Constraint("added", new StringValue("x"), true));
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode live = child(tempDir, "Commit");
        assertThat(live.getTimesUsed()).isGreaterThan(was.getTimesUsed());
        final long last = lastSequence(tempDir);

        assertThat(rolledBack(tempDir, live.getUuid(), live.getConstraints(), at)).isTrue();

        final PathNode after = child(tempDir, "Commit");
        assertSameNode(after, was);
        assertThat(after.getTimesUsed()).isEqualTo(was.getTimesUsed());
        assertThat(after.getLastUsedTime()).isEqualTo(was.getLastUsedTime());
        assertThat(after.getTimesChanged()).isEqualTo(was.getTimesChanged());
        assertThat(after.getLastChangedTime()).isEqualTo(was.getLastChangedTime());
        assertThat(since(tempDir, last))
                .as("only constraint rows, because the node never left")
                .extracting(PathwayMutation::getType)
                .doesNotContain(MutationType.NODE_RESTORED, MutationType.NODE_REMOVED);

        final PathNode rewound = child(PathwayReplay.rewind(onlyPathway(tempDir).getRoot(),
                since(tempDir, last)), "Commit");
        assertSameNode(rewound, live);
    }

    @Test
    void rollingBackADeletedNodeRestoresItsUuidConstraintsAndUsage(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final long at = lastSequence(tempDir);
        removed(tempDir, "Commit");
        final long last = lastSequence(tempDir);

        assertThat(rolledBack(tempDir, was.getUuid(), Map.of(), at)).isTrue();

        final PathNode restored = child(tempDir, "Commit");
        assertSameNode(restored, was);
        assertThat(restored.getTimesUsed()).isEqualTo(was.getTimesUsed());
        assertThat(restored.getLastUsedTime()).isEqualTo(was.getLastUsedTime());
        final List<MutationType> expected = new ArrayList<>(List.of(MutationType.NODE_RESTORED));
        was.getConstraints().forEach((name, constraint) -> expected.add(MutationType.CONSTRAINT_EDITED));
        assertThat(since(tempDir, last))
                .extracting(PathwayMutation::getType)
                .containsExactlyElementsOf(expected);

        assertThat(child(PathwayReplay.rewind(onlyPathway(tempDir).getRoot(), since(tempDir, last)), "Commit"))
                .as("winding back past the rollback deletes it again")
                .isNull();
    }

    @Test
    void rollingBackANodeRestoresTheDeletedNodesAboveIt(@TempDir final Path tempDir) {
        applied(tempDir, List.of(nested(0, "Commit", "Batch")));
        final PathNode commit = child(tempDir, "Commit");
        final PathNode batch = child(commit, "Batch");
        final long at = lastSequence(tempDir);
        removed(tempDir, "Commit");
        final long last = lastSequence(tempDir);

        assertThat(rolledBack(tempDir, batch.getUuid(), Map.of(), at)).isTrue();

        assertSameNode(child(tempDir, "Commit"), commit);
        assertSameNode(child(child(tempDir, "Commit"), "Batch"), batch);
        assertThat(since(tempDir, last))
                .filteredOn(m -> MutationType.NODE_RESTORED.equals(m.getType()))
                .as("root first, so winding back deletes the node before the one above it")
                .extracting(m -> m.getNodePath().getLast())
                .containsExactly("Commit", "Batch");
        assertThat(child(PathwayReplay.rewind(onlyPathway(tempDir).getRoot(), since(tempDir, last)), "Commit"))
                .isNull();
    }

    @Test
    void rollingBackReplacesANewerNodeOfTheSameName(@TempDir final Path tempDir) {
        applied(tempDir, List.of(commitCarrying(0, "old")));
        final PathNode was = child(tempDir, "Commit");
        final long at = lastSequence(tempDir);
        removed(tempDir, "Commit");
        applied(tempDir, List.of(commitCarrying(2, "new")));
        final PathNode newer = child(tempDir, "Commit");
        final long last = lastSequence(tempDir);

        assertThat(rolledBack(tempDir, was.getUuid(), Map.of(), at)).isTrue();

        assertSameNode(child(tempDir, "Commit"), was);
        final List<PathwayMutation> rows = since(tempDir, last);
        assertThat(rows)
                .extracting(PathwayMutation::getType)
                .as("the newer one deleted with rows of its own, then the old one restored")
                .startsWith(deletionOf(newer, MutationType.NODE_REMOVED).toArray(new MutationType[0]))
                .contains(MutationType.NODE_RESTORED);

        assertSameNode(child(PathwayReplay.rewind(onlyPathway(tempDir).getRoot(), rows), "Commit"), newer);
    }

    @Test
    void rollingBackANodeIsRefusedWhereTheModelHasMovedOn(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping")));
        final long beforeCommit = lastSequence(tempDir);
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final long at = lastSequence(tempDir);
        final Constraint before = firstConstraint(was);
        edited(tempDir, was.getUuid(), before, before.copy().value(new IntegerRange(1, 5)).build());
        final int rows = mutations(tempDir).size();

        assertThatThrownBy(() -> rolledBack(tempDir, was.getUuid(), was.getConstraints(), at))
                .isInstanceOf(EntityServiceException.class)
                .hasMessageContaining("has changed since");
        assertThatThrownBy(() -> rolledBack(tempDir, "no-such-node", Map.of(), at))
                .isInstanceOf(EntityServiceException.class)
                .hasMessageContaining("was not in pathway");
        assertThatThrownBy(() -> rolledBack(tempDir, was.getUuid(), child(tempDir, "Commit").getConstraints(),
                beforeCommit))
                .as("it had not been learnt yet at that change")
                .isInstanceOf(EntityServiceException.class)
                .hasMessageContaining("was not in pathway");
        assertThat(mutations(tempDir)).hasSize(rows);
    }

    @Test
    void rollingBackALiveNodeThatAlreadyMatchesWritesNothing(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final int rows = mutations(tempDir).size();

        assertThat(rolledBack(tempDir, was.getUuid(), was.getConstraints(), lastSequence(tempDir))).isFalse();
        assertThat(mutations(tempDir)).hasSize(rows);
    }

    private static long lastSequence(final Path dir) {
        return mutations(dir).stream().mapToLong(PathwayMutation::getSequence).max().orElseThrow();
    }

    private static List<PathwayMutation> since(final Path dir, final long sequence) {
        return mutations(dir).stream()
                .filter(m -> m.getSequence() > sequence)
                .sorted(Comparator.comparingLong(PathwayMutation::getSequence))
                .toList();
    }

    // Everything the change rows hold is in the live shard here, so no week bucket is handed in.
    private static boolean rolledBack(final Path dir,
                                      final String uuid,
                                      final Map<String, Constraint> previous,
                                      final long toSequence) {
        final String name = onlyPathway(dir).getName();
        return new PathwaysService(null, null, null, null, BYTE_BUFFERS, mutationLog(), null, serde(), null)
                .rollbackNodeInModel(dir, null, name, name.getBytes(StandardCharsets.UTF_8), uuid, previous,
                        toSequence, List.of(), List.of());
    }

    @Test
    void settingLocksReachesThePathwayANodeAndAConstraintAndWritesNoChangeRows(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final int rows = mutations(tempDir).size();
        final PathNode commit = child(tempDir, "Commit");
        final String constraint = firstConstraint(commit).getName();

        assertThat(locksSet(tempDir, null, null, ALL_LOCKED)).isTrue();
        assertThat(locksSet(tempDir, commit.getUuid(), null, ALL_LOCKED)).isTrue();
        assertThat(locksSet(tempDir, commit.getUuid(), constraint, MUTATION_LOCKED)).isTrue();

        assertThat(onlyPathway(tempDir).getLocks()).isEqualTo(ALL_LOCKED);
        assertThat(child(tempDir, "Commit").getLocks()).isEqualTo(ALL_LOCKED);
        assertThat(child(tempDir, "Commit").getConstraints().get(constraint).getLocks())
                .isEqualTo(MUTATION_LOCKED);
        assertThat(mutations(tempDir))
                .as("a lock is not a change to what the model has learnt")
                .hasSize(rows);
        assertThat(locksSet(tempDir, commit.getUuid(), null, ALL_LOCKED))
                .as("setting the locks a node already holds changes nothing")
                .isFalse();
    }

    @Test
    void aConstraintTakesOnlyItsMutationLock(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode commit = child(tempDir, "Commit");
        final String constraint = firstConstraint(commit).getName();
        final PathwayLocks discoveryOnly = PathwayLocks.builder()
                .allowNodeDiscovery(false)
                .allowConstraintDiscovery(false)
                .build();

        assertThat(locksSet(tempDir, commit.getUuid(), constraint, discoveryOnly))
                .as("discovery means nothing to a constraint, so this is no change")
                .isFalse();
        assertThat(child(tempDir, "Commit").getConstraints().get(constraint).getLocks()).isNull();

        assertThat(locksSet(tempDir, commit.getUuid(), constraint, ALL_LOCKED)).isTrue();
        assertThat(child(tempDir, "Commit").getConstraints().get(constraint).getLocks())
                .isEqualTo(MUTATION_LOCKED);
    }

    @Test
    void aConstraintNamedWithoutItsNodeIsRefused(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));

        assertThatThrownBy(() -> locksSet(tempDir, null, "duration", MUTATION_LOCKED))
                .isInstanceOf(EntityServiceException.class);
        assertThat(onlyPathway(tempDir).getLocks())
                .as("the pathway's own locks are left alone")
                .isNull();
    }

    @Test
    void aConstraintLockedAgainstChangeIsNotNarrowed(@TempDir final Path tempDir) {
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));
        locksSet(tempDir, onlyPathway(tempDir).getRoot().getUuid(), "duration", MUTATION_LOCKED);

        narrow(tempDir, day(1));

        final Constraint duration = onlyPathway(tempDir).getRoot().getConstraints().get("duration");
        assertThat(duration.getValue()).isEqualTo(new NanoTimeRange(millis(20), millis(900)));
        assertThat(duration.getLocks()).isEqualTo(MUTATION_LOCKED);
        assertThat(narrowings(tempDir)).isEmpty();
    }

    @Test
    void aConstraintUnderALockedNodeIsNotNarrowed(@TempDir final Path tempDir) {
        applied(tempDir, List.of(timed(0, 20, 50, "Ping"), timed(1, 20, 1, "Ping"), timed(2, 20, 2, "Ping")));
        final Map<String, Constraint> before = child(tempDir, "Ping").getConstraints();
        locksSet(tempDir, onlyPathway(tempDir).getRoot().getUuid(), null, MUTATION_LOCKED);

        narrow(tempDir, day(1));

        assertThat(child(tempDir, "Ping").getConstraints())
                .as("the root's lock reaches every node below it")
                .isEqualTo(before);
        assertThat(narrowings(tempDir)).isEmpty();
    }

    @Test
    void aConstraintInALockedPathwayIsNotNarrowed(@TempDir final Path tempDir) {
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));
        locksSet(tempDir, null, null, MUTATION_LOCKED);

        narrow(tempDir, day(1));

        assertThat(duration(tempDir)).isEqualTo(new NanoTimeRange(millis(20), millis(900)));
        assertThat(narrowings(tempDir)).isEmpty();
    }

    @Test
    void aConstraintInALockedDocumentIsNotNarrowed(@TempDir final Path tempDir) {
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));

        narrow(tempDir, day(1), MUTATION_LOCKED, quiet(), PathwayNarrower.ExpiredArchiver.DISCARD);

        assertThat(duration(tempDir)).isEqualTo(new NanoTimeRange(millis(20), millis(900)));
        assertThat(narrowings(tempDir)).isEmpty();
    }

    private static List<PathwayMutation> narrowings(final Path dir) {
        return mutations(dir).stream()
                .filter(m -> MutationType.CONSTRAINT_NARROWED.equals(m.getType()))
                .toList();
    }

    @Test
    void aConstraintKeepsItsLockWhenItsNodeIsRolledBack(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final long at = lastSequence(tempDir);
        final Constraint before = firstConstraint(was);
        locksSet(tempDir, was.getUuid(), before.getName(), MUTATION_LOCKED);
        edited(tempDir, was.getUuid(), before, before.copy().value(new IntegerRange(1, 5)).build());
        final PathNode live = child(tempDir, "Commit");

        assertThat(rolledBack(tempDir, live.getUuid(), live.getConstraints(), at)).isTrue();

        final Constraint after = child(tempDir, "Commit").getConstraints().get(before.getName());
        assertThat(after.getValue()).isEqualTo(before.getValue());
        assertThat(after.getLocks()).isEqualTo(MUTATION_LOCKED);
    }

    private static boolean locksSet(final Path dir,
                                    final String uuid,
                                    final String constraint,
                                    final PathwayLocks locks) {
        final String name = onlyPathway(dir).getName();
        return new PathwaysService(null, null, null, null, BYTE_BUFFERS, mutationLog(), null, serde(), null)
                .editLocksInModel(dir, null, name, name.getBytes(StandardCharsets.UTF_8), uuid, constraint,
                        locks);
    }

    @Test
    void aWindowOfSevenDaysKeepsTheSevenDaysBeforeNow() {
        final Instant midnight = Instant.ofEpochMilli(BASE + (10 * DAY_MS));

        assertThat(PathwayNarrower.oldestDayInWindow(windowOf(7, TimeUnit.DAYS), midnight))
                .isEqualTo(day(3));
    }

    @Test
    void aWindowShorterThanADayIsHeldToOneDay() {
        final Instant midnight = Instant.ofEpochMilli(BASE + (10 * DAY_MS));

        assertThat(PathwayNarrower.oldestDayInWindow(windowOf(1, TimeUnit.MINUTES), midnight))
                .as("values are kept a day at a time, so a minute would otherwise mean whichever day"
                    + " the pass happened to run on")
                .isEqualTo(day(9));
        assertThat(PathwayNarrower.oldestDayInWindow(windowOf(1, TimeUnit.DAYS), midnight))
                .as("the same as asking for a day, which is what it is held to")
                .isEqualTo(day(9));
    }

    @Test
    void theDayAPassRunsOnDoesNotChangeHowFarBackItReaches() {
        final Instant midnight = Instant.ofEpochMilli(BASE + (10 * DAY_MS));
        final Instant noon = midnight.plusMillis(DAY_MS / 2);

        assertThat(PathwayNarrower.oldestDayInWindow(windowOf(1, TimeUnit.MINUTES), noon))
                .as("a day back from noon is still yesterday")
                .isEqualTo(day(9));
    }

    private static PathwaysDoc windowOf(final long time, final TimeUnit unit) {
        return doc().copy().narrowingWindow(new SimpleDuration(time, unit)).build();
    }

    @Test
    void aDocumentThatRefusesToLearnIsNotTaughtOvernight(@TempDir final Path tempDir) {
        // Learnt while it was allowed to, then locked and given a value well outside what it holds.
        applied(tempDir, List.of(trace(0, 20)), doc());
        applied(tempDir, List.of(trace(1, 900)), doc().copy()
                .locks(PathwayLocks.builder().allowConstraintMutation(false).build()).build());

        assertThat(duration(tempDir))
                .as("the trace was refused, as the document asked")
                .isEqualTo(new NanoTimeValue(millis(20)));

        narrow(tempDir, day(1));

        assertThat(duration(tempDir))
                .as("and must stay refused: what a document will not learn from must not reach the"
                    + " model when the narrowing runs either")
                .isEqualTo(new NanoTimeValue(millis(20)));
    }

    @Test
    void anEndLeftOpenOnPurposeIsNotClosedOvernight(@TempDir final Path tempDir) {
        final PathwaysDoc doc = doc().copy().ignoredAttributes(List.of("duration.max")).build();
        applied(tempDir, List.of(trace(0, 20), trace(1, 900)), doc);

        assertThat(duration(tempDir)).isEqualTo(new NanoTimeRange(millis(20), null));

        narrow(tempDir, day(1));

        assertThat(duration(tempDir))
                .as("the bottom is held to what the window still covers, and the top stays unasserted"
                    + " because the configuration asked for it never to be asserted")
                .isEqualTo(new NanoTimeRange(millis(900), null));
    }

    @Test
    void theLearntEndOfAOneSidedDurationIsStillNarrowed(@TempDir final Path tempDir) {
        // Leaving the bottom unasserted is the usual way of saying a node has no floor worth
        // reporting. It says nothing about the top, which is the end that widens on an outlier and so
        // the end that most needs holding to the window.
        final PathwaysDoc doc = doc().copy().ignoredAttributes(List.of("duration.min")).build();
        applied(tempDir, List.of(trace(0, 900), trace(1, 20)), doc);

        assertThat(duration(tempDir)).isEqualTo(new NanoTimeRange(null, millis(900)));

        narrow(tempDir, day(1));

        assertThat(duration(tempDir))
                .as("the outlier has fallen out of the window, so the top comes back to what is left")
                .isEqualTo(new NanoTimeRange(null, millis(20)));
    }

    @Test
    void droppingADayIsEnoughToSayTheShardChanged(@TempDir final Path tempDir) {
        // The model is already as narrow as the window, so nothing about it moves — but the day that
        // has fallen out of the window still has to go, and saying nothing changed would throw the
        // deletion away with the rest of the shard.
        applied(tempDir, List.of(trace(0, 20), trace(1, 20)));

        assertThat(narrow(tempDir, day(1)))
                .as("a day dropped is a shard changed, or it is dropped again on every run for ever")
                .isTrue();
        assertThat(observedValueRecords(tempDir)).isEqualTo(1);

        assertThat(narrow(tempDir, day(1)))
                .as("and once it is gone there is nothing left to change")
                .isFalse();
    }

    @Test
    void aNarrowingRunRaisesANodesTallyOnceHoweverManyConstraintsItNarrows(@TempDir final Path tempDir) {
        applied(tempDir, List.of(timed(0, 20, 50, "Ping"), timed(1, 20, 1, "Ping"), timed(2, 20, 2, "Ping")));
        final long before = child(tempDir, "Ping").getTimesChanged();

        narrow(tempDir, day(1));

        assertThat(since(tempDir, 0L))
                .filteredOn(m -> MutationType.CONSTRAINT_NARROWED.equals(m.getType()))
                .extracting(PathwayMutation::getConstraint)
                .containsExactlyInAnyOrder("duration", "sinceParentStart");
        assertThat(child(tempDir, "Ping").getTimesChanged()).isEqualTo(before + 1);

        narrow(tempDir, day(2));

        assertThat(child(tempDir, "Ping").getTimesChanged()).isEqualTo(before + 2);
        assertTalliesAgreeWithTheRows(tempDir);
    }

    @Test
    void droppingAPathAndNarrowingTheRootInOneRunRaisesTheRootOnce(@TempDir final Path tempDir) {
        applied(tempDir, List.of(timed(0, 900, 1, "Ping"), timed(1, 20, 1, "Ping", "Commit"),
                timed(2, 25, 1, "Ping", "Commit")));
        final PathNode was = onlyPathway(tempDir).getRoot();
        final long last = lastSequence(tempDir);

        narrow(tempDir, day(1));

        assertThat(since(tempDir, last))
                .filteredOn(m -> was.getNodePath().equals(m.getNodePath()))
                .extracting(PathwayMutation::getType)
                .contains(MutationType.PATH_DROPPED, MutationType.CONSTRAINT_NARROWED);
        assertThat(onlyPathway(tempDir).getRoot().getTimesChanged()).isEqualTo(was.getTimesChanged() + 1);
        assertTalliesAgreeWithTheRows(tempDir);
    }

    @Test
    void eachEditRaisesTheTallyOnce(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final Constraint before = firstConstraint(was);
        final Constraint first = before.copy().value(new IntegerRange(1, 5)).build();

        edited(tempDir, was.getUuid(), before, first);
        edited(tempDir, was.getUuid(), first, first.copy().value(new IntegerRange(1, 6)).build());

        assertThat(child(tempDir, "Commit").getTimesChanged()).isEqualTo(was.getTimesChanged() + 2);
        assertTalliesAgreeWithTheRows(tempDir);
    }

    @Test
    void removingSeveralConstraintsAtOnceRaisesTheTallyOnce(@TempDir final Path tempDir) {
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final PathNode was = child(tempDir, "Commit");
        final String[] names = was.getConstraints().keySet().stream().limit(2).toArray(String[]::new);

        assertThat(constraintsRemoved(tempDir, was.getUuid(), names)).isTrue();

        assertThat(from(tempDir, MutationType.CONSTRAINT_REMOVED)).hasSize(2);
        assertThat(child(tempDir, "Commit").getTimesChanged()).isEqualTo(was.getTimesChanged() + 1);
        assertTalliesAgreeWithTheRows(tempDir);
    }

    private static void assertTalliesAgreeWithTheRows(final Path dir) {
        assertTalliesAgree(onlyPathway(dir).getRoot(), MutationCounts.of(mutations(dir), 0L));
    }

    private static void assertTalliesAgree(final PathNode node, final MutationCounts counts) {
        assertThat(node.getTimesChanged())
                .as("the tally of " + node.getNodePath())
                .isEqualTo(NullSafe.getOrElse(counts.node(node.getNodePath()), NodeChange::getCount, 0L));
        NullSafe.list(node.getChildren()).forEach(child -> assertTalliesAgree(child, counts));
    }

    private static boolean narrow(final Path dir, final int oldestDay) {
        return narrow(dir, oldestDay, (severity, message) -> {
        });
    }

    @Test
    void aDayThatFallsOutOfTheWindowIsHandedOverBeforeItIsDeleted(@TempDir final Path tempDir) {
        // The row being deleted is the day's only copy. Handing it over first is what lets it be kept
        // somewhere that can still answer for that day; handing it over afterwards would lose it.
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));

        final Map<String, Integer> handedOver = new LinkedHashMap<>();
        narrow(tempDir, day(1), quiet(), (dateLabel, dayRecords, logRows, violationRows) ->
                handedOver.merge(dateLabel, dayRecords.size(), Integer::sum));

        assertThat(handedOver.values().stream().mapToInt(Integer::intValue).sum())
                .as("day zero fell out of the window, so its record was handed over")
                .isEqualTo(1);
        assertThat(handedOver.keySet())
                .allSatisfy(label -> assertThat(label).startsWith("week-"));
    }

    @Test
    void aDayIsKeptWhereItCouldNotBeHandedOver(@TempDir final Path tempDir) {
        // Deleting it anyway would lose the only copy of a day nothing else can answer for, so a
        // failure has to leave the shard as it was and let the next pass try again.
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));

        assertThatThrownBy(() -> narrow(tempDir, day(1), quiet(), (dateLabel, dayRecords, logRows, violationRows) -> {
            throw new IllegalStateException("the shared store is unreachable");
        })).isInstanceOf(IllegalStateException.class);

        final Map<String, Integer> handedOver = new LinkedHashMap<>();
        narrow(tempDir, day(1), quiet(), (dateLabel, dayRecords, logRows, violationRows) ->
                handedOver.merge(dateLabel, dayRecords.size(), Integer::sum));
        assertThat(handedOver.values().stream().mapToInt(Integer::intValue).sum())
                .as("still there to be handed over on the next pass")
                .isEqualTo(1);
    }

    @Test
    void aTraceThatFallsOutOfTheWindowTakesItsChangesAndNodesWithIt(@TempDir final Path tempDir) {
        // A change row holds no time and no node name - both are resolved when it is read, from the
        // trace row it points at and the node row it names. Moved without them it cannot be read.
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));

        // Log rows leave on when the learner took them in, not on when their work ran, and this
        // harness applies everything at the real clock. So the boundary has to be after that for any
        // of them to have fallen out.
        final Map<String, Integer> logRowsByWeek = new LinkedHashMap<>();
        final Map<String, Integer> dayRecordsByWeek = new LinkedHashMap<>();
        narrow(tempDir, tomorrow(), quiet(), (dateLabel, dayRecords, logRows, violationRows) -> {
            logRowsByWeek.merge(dateLabel, logRows.size(), Integer::sum);
            dayRecordsByWeek.merge(dateLabel, dayRecords.size(), Integer::sum);
        });

        assertThat(logRowsByWeek.values().stream().mapToInt(Integer::intValue).sum())
                .as("the traces that fell out, the changes they made, and the nodes those name")
                .isGreaterThan(3);

        // The two kinds are on two clocks, so they land in different weeks: these traces ran years
        // before the moment this test applied them.
        final String appliedWeek = weekWith(logRowsByWeek);
        final String ranWeek = weekWith(dayRecordsByWeek);
        assertThat(appliedWeek)
                .as("log rows go to the week they were applied in")
                .isNotEqualTo(ranWeek);
        assertThat(dayRecordsByWeek.getOrDefault(appliedWeek, 0))
                .as("and carry no day records with them")
                .isZero();
        assertThat(logRowsByWeek.getOrDefault(ranWeek, 0))
                .as("nor the other way about")
                .isZero();
    }

    @Test
    void howBusyEachNodeWasSurvivesTheChainBeingSplit(@TempDir final Path tempDir) {
        // A reading says only what moved since the one before it. Cut the chain and both halves are
        // wrong unless the first reading on each side says where everything stood.
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));
        final List<PathwayUsage> before = usage(tempDir);

        narrow(tempDir, tomorrow(), quiet(), (dateLabel, dayRecords, logRows, violationRows) -> {
        });

        assertThat(before).as("there were readings to split").isNotEmpty();
        assertThat(usage(tempDir))
                .as("everything was handed over, so nothing is left to read")
                .isEmpty();
    }

    @Test
    void theFirstReadingHandedOverSaysWhereEverythingStood(@TempDir final Path tempDir) {
        // A reading says only what moved since the one before it. The first one in a bucket has
        // nothing before it there, so it has to say where everything stood or the totals read low.
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));
        final List<PathwayUsage> before = usage(tempDir);
        assertThat(before).hasSizeGreaterThan(1);
        final int everyNode = before.get(before.size() - 1).getNodes().size();

        final List<PathwaySerde.StoredUsage> handedOver = new ArrayList<>();
        narrow(tempDir, tomorrow(), quiet(), (dateLabel, dayRecords, logRows, violationRows) ->
                logRows.forEach(row -> {
                    if (isUsage(row)) {
                        handedOver.add(readUsage(row));
                    }
                }));

        assertThat(handedOver).as("there were readings to hand over").isNotEmpty();
        assertThat(handedOver.get(0).moved())
                .as("the first names every node, not only the ones that moved in it")
                .hasSize(everyNode);
        assertThat(handedOver.get(0).moved())
                .as("and each carries its own last used time rather than the flag meaning this one")
                .allSatisfy(count -> assertThat(count.usedNow()).isFalse());
    }

    @Test
    void theNodeRowsAreCopiedRatherThanMoved(@TempDir final Path tempDir) {
        // A change row names its node by a number, and the node row is what turns that back into a
        // path. Move those out and every change left behind loses the name of what it changed.
        applied(tempDir, List.of(trace(0, 900), trace(1, 20), trace(2, 25)));

        final List<MutationLog.Row> handedOver = new ArrayList<>();
        narrow(tempDir, tomorrow(), quiet(), (dateLabel, dayRecords, logRows, violationRows) ->
                handedOver.addAll(logRows));

        assertThat(handedOver).as("something was handed over").isNotEmpty();
        assertThat(handedOver.stream().filter(TestPathwayNarrowing::isNode).count())
                .as("the bucket is given the node rows, because it cannot read its changes without them")
                .isPositive();
        assertThat(nodeRowsLeft(tempDir))
                .as("and they are still here, because the changes left behind need them too")
                .isPositive();
    }

    private static long nodeRowsLeft(final Path dir) {
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false)) {
            final long[] count = {0};
            db.getMutations().iterate((key, value) -> {
                if (key.get(key.position() + OPERATION.getBytes(StandardCharsets.UTF_8).length) == 2) {
                    count[0]++;
                }
            });
            return count[0];
        }
    }

    // A node row is marked 2.
    private static boolean isNode(final MutationLog.Row row) {
        return row.key()[OPERATION.getBytes(StandardCharsets.UTF_8).length] == 2;
    }

    // The marker sits straight after the pathway key, and a usage row is marked 1.
    private static boolean isUsage(final MutationLog.Row row) {
        return row.key()[OPERATION.getBytes(StandardCharsets.UTF_8).length] == 1;
    }

    private static PathwaySerde.StoredUsage readUsage(final MutationLog.Row row) {
        final ByteBuffer buffer = ByteBuffer.allocateDirect(row.value().length);
        buffer.put(row.value()).flip();
        return serde().readUsage(buffer);
    }

    private static List<PathwayUsage> usage(final Path dir) {
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false)) {
            return mutationLog().readUsage(db.getMutations(), OPERATION.getBytes(StandardCharsets.UTF_8));
        }
    }


    private static String weekWith(final Map<String, Integer> byWeek) {
        return byWeek.entrySet().stream()
                .filter(entry -> entry.getValue() > 0)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
    }

    // A boundary past everything this test applied, since the harness applies at the real clock.
    private static int tomorrow() {
        return (int) ((System.currentTimeMillis() + DAY_MS) / DAY_MS);
    }

    private static MessageReceiver quiet() {
        return (severity, message) -> {
        };
    }

    private static boolean narrow(final Path dir, final int oldestDay, final MessageReceiver messages) {
        // Dropped rather than archived, which is what these are about: where a day goes once the
        // window has passed it is a separate question from what the narrowing does to the model.
        return narrow(dir, oldestDay, messages, PathwayNarrower.ExpiredArchiver.DISCARD);
    }

    private static boolean narrow(final Path dir,
                                  final int oldestDay,
                                  final MessageReceiver messages,
                                  final PathwayNarrower.ExpiredArchiver archiver) {
        return narrow(dir, oldestDay, doc().getLocks(), messages, archiver);
    }

    private static boolean narrow(final Path dir,
                                  final int oldestDay,
                                  final PathwayLocks docLocks,
                                  final MessageReceiver messages,
                                  final PathwayNarrower.ExpiredArchiver archiver) {
        return new PathwayNarrower(serde(), mutationLog(), new ViolationLog(BYTE_BUFFERS, serde()), BYTE_BUFFERS)
                .narrow(dir, oldestDay, docLocks, messages, archiver);
    }

    // Applies each trace as the processor would, so the model and the day by day account are built the
    // way they are in the running system rather than written by hand.
    private static void applied(final Path dir, final List<Trace> traces) {
        recordsWritten(dir, traces, doc());
    }

    private static void applied(final Path dir, final List<Trace> traces, final PathwaysDoc doc) {
        recordsWritten(dir, traces, doc);
    }

    private static int recordsWritten(final Path dir, final List<Trace> traces) {
        return recordsWritten(dir, traces, doc());
    }

    private static int recordsWritten(final Path dir, final List<Trace> traces, final PathwaysDoc doc) {
        return applying(dir, traces, doc, TraceLoader.WITHIN_THE_WINDOW).written;
    }

    private static TraceProcessor applyingWithBoundary(final Path dir,
                                                       final List<Trace> traces,
                                                       final int oldestDay) {
        return applying(dir, traces, doc(), oldestDay).processor;
    }

    // One hold: every trace applied against the given boundary, then what the hold was given written
    // once at the end of it, as the processor does.
    private static Hold applying(final Path dir,
                                 final List<Trace> traces,
                                 final PathwaysDoc doc,
                                 final int oldestDay) {
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                final TraceProcessor processor = new TraceProcessor(mutationLog(),
                        new ViolationLog(BYTE_BUFFERS, serde()), BYTE_BUFFERS, serde(),
                        new IgnoredAttributes(doc.getIgnoredAttributes()),
                        new IgnoredSpans(List.of()));
                for (final Trace trace : traces) {
                    processor.processTrace(writer, db, idBytes(trace), id -> Optional.of(trace),
                            doc, quiet(), null, oldestDay);
                }
                final int written = processor.writeObservedValues(writer, db);
                writer.commit();
                return new Hold(processor, written);
            }
        }
    }

    private record Hold(TraceProcessor processor, int written) {

    }

    private static Object duration(final Path dir) {
        return onlyPathway(dir).getRoot().getConstraints().get("duration").getValue();
    }

    // Every change from the first of the given type onwards, newest first, which is what a replay
    // takes off the model to stand just before that change was made.
    private static List<PathwayMutation> from(final Path dir, final MutationType type) {
        final List<PathwayMutation> all = mutations(dir);
        final long sequence = all.stream()
                .filter(m -> type.equals(m.getType()))
                .mapToLong(PathwayMutation::getSequence)
                .min()
                .orElseThrow();
        return all.stream()
                .filter(m -> m.getSequence() >= sequence)
                .sorted(Comparator.comparingLong(PathwayMutation::getSequence).reversed())
                .toList();
    }

    private static PathNode child(final PathNode root, final String name) {
        return root.getChildren().stream()
                .filter(node -> name.equals(node.getName()))
                .findFirst()
                .orElse(null);
    }

    private static ConstraintValue occurrences(final Path dir, final String name) {
        return child(dir, name).getConstraints().get("occurrences").getValue();
    }

    private static PathNode child(final Path dir, final String name) {
        return onlyPathway(dir).getRoot().getChildren().stream()
                .filter(node -> name.equals(node.getName()))
                .findFirst()
                .orElse(null);
    }

    private static Pathway onlyPathway(final Path dir) {
        final List<Pathway> found = new ArrayList<>();
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false)) {
            db.getPathways().iterate((key, value) -> found.add(serde().readPathway(value)));
        }
        return found.getFirst();
    }

    private static List<PathwayMutation> mutations(final Path dir) {
        // Read back through the log rather than straight off the table: a change names its node and
        // the trace that made it by number, and only the log knows what those numbers stand for.
        final List<PathwayMutation> found = new ArrayList<>();
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false)) {
            final List<String> names = new ArrayList<>();
            db.getPathways().iterate((key, value) -> names.add(serde().readPathway(value).getName()));
            final MutationLog log = new MutationLog(BYTE_BUFFERS, serde());
            names.forEach(name ->
                    found.addAll(log.read(db.getMutations(), name.getBytes(StandardCharsets.UTF_8))));
        }
        return found;
    }

    @Test
    void aShardIsNarrowedOnceADayAtMidnight() {
        final Instant noon = Instant.parse("2026-10-13T12:00:00Z");

        assertThat(PathwayNarrower.narrowingDue(null, noon))
                .as("never narrowed, so due — which is what deleting the marker asks for")
                .isTrue();
        assertThat(PathwayNarrower.narrowingDue(Instant.parse("2026-10-13T00:00:30Z"), noon))
                .as("already narrowed today, so not again until tomorrow")
                .isFalse();
        assertThat(PathwayNarrower.narrowingDue(Instant.parse("2026-10-13T23:59:59Z"), noon))
                .as("the same day, however late in it")
                .isFalse();
        assertThat(PathwayNarrower.narrowingDue(Instant.parse("2026-10-12T23:59:59Z"),
                        Instant.parse("2026-10-13T00:00:01Z")))
                .as("a second past midnight is a new day, so the pass just after it narrows")
                .isTrue();
    }

    @Test
    void narrowingDoesNotCreepThroughTheDay() {
        // Due a day after the last run, a pass that ran at 00:00:30 would next be due at 00:00:30
        // tomorrow and run at the first pass after that, so each day it starts a little later than
        // the last. Held to the day boundary it does not.
        final Instant ranJustAfterMidnight = Instant.parse("2026-10-13T00:00:30Z");

        assertThat(PathwayNarrower.narrowingDue(ranJustAfterMidnight,
                        Instant.parse("2026-10-14T00:00:10Z")))
                .as("twenty seconds short of a day later, but a new day, so it runs")
                .isTrue();
    }

    @Test
    void aTraceAppliedTooLongAgoIsForgotten(@TempDir final Path dir) {
        applied(dir, List.of(trace(0, 20), trace(1, 25)));
        assertThat(appliedTraceRecords(dir))
                .as("one per trace applied, so the same trace handed over twice is applied once")
                .isEqualTo(2);

        // Measured against the clock the entries were written by rather than the days the traces ran
        // on: what is remembered is when this shard applied something, not when it happened.
        final int today = (int) (System.currentTimeMillis() / DAY_MS);

        narrow(dir, today);
        assertThat(appliedTraceRecords(dir))
                .as("applied today, so still worth remembering")
                .isEqualTo(2);

        narrow(dir, today + 1);
        assertThat(appliedTraceRecords(dir))
                .as("older than the window, so forgotten: a trace that old could teach the model "
                    + "nothing that survived the next pass anyway")
                .isZero();
    }

    @Test
    void anAppliedTraceWithNoTimeIsForgotten(@TempDir final Path dir) {
        applied(dir, List.of(trace(0, 20)));
        undatedRecord(dir, "no time against it");
        assertThat(appliedTraceRecords(dir)).isEqualTo(2);

        // Today's run, so nothing that carries a time is old enough to go. The one that carries none
        // goes anyway: no run will ever find it old, so no run would ever take it.
        narrow(dir, (int) (System.currentTimeMillis() / DAY_MS));
        assertThat(appliedTraceRecords(dir))
                .as("the dated one is still within the window and the undated one is gone")
                .isEqualTo(1);
    }

    // An entry against a trace saying only that it was applied, which is all an entry has to say for
    // the processor to leave the trace alone.
    private static void undatedRecord(final Path dir, final String traceId) {
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                BYTE_BUFFERS.useBytes(traceId.getBytes(StandardCharsets.UTF_8),
                        (Consumer<ByteBuffer>) key ->
                                db.getProcessingStatus().insert(writer, key, ByteBuffer.allocateDirect(0)));
                writer.commit();
            }
        }
    }

    private static int appliedTraceRecords(final Path dir) {
        final int[] count = {0};
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false)) {
            db.getProcessingStatus().iterate((key, value) -> count[0]++);
        }
        return count[0];
    }

    @Test
    void aDayRecordSaysWhichWalksWereTakenThatDay(@TempDir final Path tempDir) {
        // One trace per day here: the fixture names a trace after the day it ran, so a second on the
        // same day is taken as one already applied.
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));

        final DayRecord record = onlyDayRecord(tempDir);

        assertThat(record.paths().getPaths())
                .as("the walk that day, recorded against the day itself rather than only the model")
                .hasSize(1);
        assertThat(record.paths().getNodes())
                .as("named the way the model names them, which the nodes below resolve")
                .isNotEmpty();
        assertThat(record.nodes().keySet())
                .as("nodes named by the path that reaches them")
                .contains(List.of(OPERATION), List.of(OPERATION, "Ping"));
        assertThat(record.nodes().get(List.of(OPERATION)).nodeUuid())
                .as("and by what the model called them, which is how the walks resolve")
                .isNotBlank();
    }

    @Test
    void twoTracesGivingADayTheSameThingLeaveEverythingButTheCountsAlone(@TempDir final Path tempDir) {
        // Everything in a day record is a union except the counts, which is what lets old history be
        // loaded without a marker per trace saying it already has been. Two traces rather than one
        // applied twice, because the same trace twice never reaches the record - the marker stops it,
        // and a test that went that way would be testing the marker.
        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final DayRecord first = onlyDayRecord(tempDir);

        applied(tempDir, List.of(withChildren(0, "Ping", "Commit")));
        final DayRecord second = onlyDayRecord(tempDir);

        assertThat(second.paths().getNodes()).isEqualTo(first.paths().getNodes());
        assertThat(second.paths().getSteps())
                .as("the same walk, numbered the same way, because it is numbered from what it holds")
                .isEqualTo(first.paths().getSteps());
        assertThat(second.nodes().keySet()).isEqualTo(first.nodes().keySet());
        assertThat(second.nodes().get(List.of(OPERATION)).constraints())
                .as("and the same values, from the same traces")
                .isEqualTo(first.nodes().get(List.of(OPERATION)).constraints());

        assertThat(second.paths().getPaths().getFirst().getTimesUsed())
                .as("the counts are the exemption: two traces took that walk, not one")
                .isEqualTo(2L);
        assertThat(second.nodes().get(List.of(OPERATION)).timesUsed())
                .as("and so is how busy the node was")
                .isEqualTo(2L);
    }

    @Test
    void onlyTheTracesStillBehindAValueAreStored(@TempDir final Path tempDir) {
        // A day record must not become a list of the day's traffic. Every trace that widened a bound
        // once is superseded by the next one to widen it further, and a trace nothing names any more
        // has no claim on anything - so it must not be in the record at all.
        final List<Trace> busyDay = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            busyDay.add(trace(0, 20 + i));
        }
        applied(tempDir, busyDay);

        final long traces = onlyDayRecord(tempDir).nodes().values().stream()
                .flatMap(node -> node.constraints().values().stream())
                .map(DayRecord.ObservedConstraint::traceId)
                .filter(Objects::nonNull)
                .distinct()
                .count();

        assertThat(traces)
                .as("twenty five traces, and only the few that still justify a bound are named")
                .isLessThan(10L);
    }

    @Test
    void aNodeThatRanButTaughtNothingIsStillInTheDay(@TempDir final Path tempDir) {
        // A day record is where the nodes of a derived model come from, so one that ran has to be in
        // it whether or not it gave the model anything.
        final PathwaysDoc noLearning = doc().copy().ignoredAttributes(List.of("*")).build();
        applied(tempDir, List.of(withChildren(0, "Ping")), noLearning);

        final DayRecord record = onlyDayRecord(tempDir);

        assertThat(record.nodes().keySet())
                .as("both nodes ran, so both are in the day")
                .contains(List.of(OPERATION), List.of(OPERATION, "Ping"));
        final DayRecord.ObservedNode ping = record.nodes().get(List.of(OPERATION, "Ping"));
        assertThat(ping.constraints())
                .as("and it gave the model nothing")
                .isEmpty();
        assertThat(ping.timesUsed())
                .as("but it still ran once, which is what sizes its line")
                .isEqualTo(1L);
        assertThat(ping.nodeUuid())
                .as("and the walks taken that day name it by this")
                .isNotBlank();
    }

    @Test
    void aTraceThatRanBeforeTheWindowTeachesTheModelNothing(@TempDir final Path tempDir) {
        // It would be narrowed straight back out, so applying it would move the model and then move
        // it back, leaving a pair of changes in the history saying nothing happened.
        applyingWithBoundary(tempDir, List.of(withChildren(0, "Ping")), day(5));

        assertThat(observedValueRecords(tempDir))
                .as("no day record in the live shard - that day belongs in a bucket")
                .isZero();
        assertThat(mutations(tempDir))
                .as("and no change row, because the model never moved")
                .isEmpty();
        assertThat(appliedTraceRecords(tempDir))
                .as("nor a marker: nothing here was applied, and the bucket decides what it has seen")
                .isZero();
    }

    @Test
    void whatThatTraceGaveIsKeptForItsWeek(@TempDir final Path tempDir) {
        final TraceProcessor processor = applyingWithBoundary(tempDir,
                List.of(withChildren(0, "Ping", "Commit")), day(5));

        final Map<String, Map<TraceProcessor.DayOfPathway, DayRecord>> kept =
                processor.drainBeforeTheWindow();

        assertThat(kept).containsOnlyKeys(PathwayNarrower.weekOf(day(0)));
        final DayRecord record = kept.values().iterator().next().values().iterator().next();
        assertThat(record.nodes().keySet())
                .as("the same account a trace inside the window would have left")
                .contains(List.of(OPERATION), List.of(OPERATION, "Ping"),
                        List.of(OPERATION, "Commit"));
        assertThat(record.paths().getPaths())
                .as("including the path it took")
                .hasSize(1);
    }

    @Test
    void givingThoseTracesAgainLeavesTheirDayAsItWas(@TempDir final Path tempDir) {
        // The rule the whole historic load rests on: no marker is written for these, so loading the
        // same month twice must leave the records alone apart from the counts.
        final DayRecord once = beforeTheWindow(tempDir, withChildren(0, "Ping", "Commit"));
        final DayRecord twice = DayRecord.merge(once,
                beforeTheWindow(tempDir, withChildren(0, "Ping", "Commit")));

        assertThat(twice.nodes().keySet()).isEqualTo(once.nodes().keySet());
        assertThat(twice.nodes().get(List.of(OPERATION)).constraints())
                .as("the same values, from the same traces")
                .isEqualTo(once.nodes().get(List.of(OPERATION)).constraints());
        assertThat(twice.paths().getPaths())
                .as("and one path, not two")
                .hasSize(1);
    }

    private static DayRecord beforeTheWindow(final Path dir, final Trace trace) {
        return applyingWithBoundary(dir, List.of(trace), day(5))
                .drainBeforeTheWindow().values().iterator().next().values().iterator().next();
    }

    private static DayRecord onlyDayRecord(final Path dir) {
        return readRecord(dayRecordBytes(dir));
    }

    private static DayRecord readRecord(final byte[] bytes) {
        final Function<ByteBuffer, DayRecord> read = buffer -> serde().readObservedValues(buffer);
        return BYTE_BUFFERS.useBytes(bytes, read);
    }

    private static byte[] dayRecordBytes(final Path dir) {
        final List<byte[]> found = new ArrayList<>();
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, true)) {
            db.getObservedValues().iterate((key, value) -> found.add(ByteBufferUtils.toBytes(value)));
        }
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    private static int observedValueRecords(final Path dir) {
        final int[] count = {0};
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false)) {
            db.getObservedValues().iterate((key, value) -> count[0]++);
        }
        return count[0];
    }

    private static int day(final int dayIndex) {
        return (int) ((BASE + (dayIndex * DAY_MS)) / DAY_MS);
    }

    private static stroom.pathways.shared.otel.trace.NanoTime millis(final int millis) {
        return stroom.pathways.shared.otel.trace.NanoTime.ofMillis(millis);
    }

    private static PathwaySerde serde() {
        return new PathwaySerde(BYTE_BUFFER_FACTORY);
    }

    private static MutationLog mutationLog() {
        return new MutationLog(BYTE_BUFFERS, serde());
    }

    private static PathwaysDoc doc() {
        return PathwaysDoc.builder()
                .uuid(UUID.randomUUID().toString())
                .name("Test Pathways")
                .build();
    }

    // Every trace built here gets its own id. The key is the id's first sixteen bytes, so the day
    // leads it to keep ids readable, but a counter follows: two traces on one day sharing an id are
    // taken as one already applied, and a test that means to apply both silently applies the first.
    private static final AtomicInteger NEXT = new AtomicInteger();

    private static String nextId(final int dayIndex) {
        return String.format("%02d%014d", dayIndex, NEXT.incrementAndGet()) + "0".repeat(16);
    }

    private static byte[] idBytes(final Trace trace) {
        final byte[] bytes = new byte[16];
        final byte[] id = trace.getTraceId().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        System.arraycopy(id, 0, bytes, 0, Math.min(id.length, 16));
        return bytes;
    }

    // A root on the given day running the named children, one after another.
    private static Trace withChildren(final int dayIndex, final String... childNames) {
        return timed(dayIndex, 20, 1, childNames);
    }

    private static Trace timed(final int dayIndex,
                               final int rootMillis,
                               final int childMillis,
                               final String... childNames) {
        final long start = (BASE + (dayIndex * DAY_MS)) * 1_000_000L;
        final Span root = span(OPERATION, "r" + dayIndex, "", start, rootMillis);
        final List<Span> children = new ArrayList<>();
        for (int i = 0; i < childNames.length; i++) {
            children.add(span(childNames[i], "c" + dayIndex + i, "r" + dayIndex,
                    start + NanoDuration.ofMillis((i + 1L) * childMillis).getNanos(), childMillis));
        }
        final Map<String, List<Span>> byParent = new HashMap<>();
        byParent.put("", List.of(root));
        byParent.put("r" + dayIndex, children);
        return new Trace(nextId(dayIndex), byParent);
    }

    private static Trace commitCarrying(final int dayIndex, final String attribute) {
        final Trace plain = withChildren(dayIndex, "Ping", "Commit");
        final List<Span> children = new ArrayList<>(plain.children(plain.root()));
        children.set(1, children.get(1).copy()
                .attributes(List.of(KeyValue.builder()
                        .key(attribute)
                        .value(new AnyValue("x", null, null, null, null, null, null))
                        .build()))
                .build());
        final Map<String, List<Span>> byParent = new HashMap<>();
        byParent.put("", List.of(plain.root()));
        byParent.put(plain.root().getSpanId(), children);
        return new Trace(plain.getTraceId(), byParent);
    }

    // A root on the given day running one child, which runs one of its own.
    private static Trace nested(final int dayIndex, final String childName, final String grandchildName) {
        final long start = (BASE + (dayIndex * DAY_MS)) * 1_000_000L;
        final Map<String, List<Span>> byParent = new HashMap<>();
        byParent.put("", List.of(span(OPERATION, "r" + dayIndex, "", start, 20)));
        byParent.put("r" + dayIndex, List.of(span(childName, "c" + dayIndex, "r" + dayIndex,
                start + NanoDuration.ofMillis(1L).getNanos(), 5)));
        byParent.put("c" + dayIndex, List.of(span(grandchildName, "g" + dayIndex, "c" + dayIndex,
                start + NanoDuration.ofMillis(2L).getNanos(), 1)));
        return new Trace(nextId(dayIndex), byParent);
    }

    private static Span span(final String name,
                             final String spanId,
                             final String parentSpanId,
                             final long startNanos,
                             final int durationMillis) {
        return Span.builder()
                .name(name)
                .spanId(spanId)
                .parentSpanId(parentSpanId)
                .kind(SpanKind.SPAN_KIND_INTERNAL)
                .startTimeUnixNano(Long.toString(startNanos))
                .endTimeUnixNano(Long.toString(startNanos + NanoDuration.ofMillis(durationMillis).getNanos()))
                .build();
    }

    // One root span on the given day, lasting the given number of milliseconds.
    private static Trace trace(final int dayIndex, final int durationMillis) {
        final long start = (BASE + (dayIndex * DAY_MS)) * 1_000_000L;
        final Span root = Span.builder()
                .name(OPERATION)
                .spanId("r" + dayIndex)
                .parentSpanId("")
                .kind(SpanKind.SPAN_KIND_INTERNAL)
                .startTimeUnixNano(Long.toString(start))
                .endTimeUnixNano(Long.toString(start + NanoDuration.ofMillis(durationMillis).getNanos()))
                .attributes(List.of(KeyValue.builder()
                        .key("http.method")
                        .value(new AnyValue("GET", null, null, null, null, null, null))
                        .build()))
                .build();
        final Map<String, List<Span>> byParent = new HashMap<>();
        byParent.put("", List.of(root));
        return new Trace(nextId(dayIndex), byParent);
    }
}
