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
import stroom.bytebuffer.impl6.ByteBuffers;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.DeniedLock;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.pathways.shared.pathway.StringValue;
import stroom.planb.impl.dao.LmdbWriter;
import stroom.planb.impl.dao.trace.PathwaysDb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the violation log keeps and hands back once it has gone through a real environment: the order it
 * was written in, the model version and source stamped on at write time, and that a pathway's violations
 * can be cleared.
 */
class TestViolationLog {

    private static final ByteBufferFactoryImpl BYTE_BUFFER_FACTORY = new ByteBufferFactoryImpl();
    private static final ByteBuffers BYTE_BUFFERS = new ByteBuffers(BYTE_BUFFER_FACTORY);
    private static final byte[] KEY = "GET /orders".getBytes(StandardCharsets.UTF_8);
    private static final long DAY_MS = TraceProcessor.MILLIS_PER_DAY;

    @Test
    void violationsAreStoredInOrderAndStamped(@TempDir final Path dir) {
        final ViolationLog log = log();
        final List<PathwayViolation> input = List.of(
                violation(MutationType.CONSTRAINT_SET_EXPANDED, "attribute.http.method",
                        new StringValue("GET"), new StringValue("POST"), DeniedLock.CONSTRAINT_MUTATION),
                violation(MutationType.NODE_ADDED, null, null, null, DeniedLock.NODE_DISCOVERY));

        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false);
                final LmdbWriter writer = db.createWriter()) {
            log.append(writer, db, KEY, input, 7L, 2);
            writer.commit();
        }

        final List<PathwayViolation> read = read(dir);

        assertThat(read)
                .as("kept in the order they were tried")
                .extracting(PathwayViolation::getAttemptedType)
                .containsExactly(MutationType.CONSTRAINT_SET_EXPANDED, MutationType.NODE_ADDED);
        assertThat(read).allSatisfy(v -> {
            assertThat(v.getSequence()).as("stamped with the model version at write time").isEqualTo(7L);
            assertThat(v.getSource()).as("stamped with the trace's source").isEqualTo(2);
        });
        assertThat(read.getFirst().getCurrentValue()).isEqualTo(new StringValue("GET"));
        assertThat(read.getFirst().getAttemptedValue()).isEqualTo(new StringValue("POST"));
        assertThat(read.getFirst().getDeniedLock()).isEqualTo(DeniedLock.CONSTRAINT_MUTATION);
    }

    @Test
    void appendContinuesFromWhatIsAlreadyThere(@TempDir final Path dir) {
        final ViolationLog log = log();
        append(dir, violation(MutationType.CONSTRAINT_CHANGED, "a",
                new StringValue("1"), new StringValue("2"), DeniedLock.CONSTRAINT_MUTATION));
        append(dir, violation(MutationType.CONSTRAINT_CHANGED, "b",
                new StringValue("3"), new StringValue("4"), DeniedLock.CONSTRAINT_MUTATION));

        assertThat(read(dir))
                .as("a second batch adds to the first rather than overwriting it")
                .extracting(PathwayViolation::getConstraint)
                .containsExactly("a", "b");
        assertThat(read(dir))
                .as("each carries the number it is stored under, rising in the order written")
                .extracting(PathwayViolation::getNumber)
                .containsExactly(1L, 2L);
    }

    @Test
    void removeAllClearsThem(@TempDir final Path dir) {
        append(dir, violation(MutationType.NODE_ADDED, null, null, null, DeniedLock.NODE_DISCOVERY));

        final int removed;
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false);
                final LmdbWriter writer = db.createWriter()) {
            removed = log().removeAll(writer, db.getViolations(), KEY);
            writer.commit();
        }

        assertThat(removed).isEqualTo(1);
        assertThat(read(dir)).isEmpty();
    }

    @Test
    void removeAllForgetsTheHighestNumberToo(@TempDir final Path dir) {
        append(dir, violation(MutationType.NODE_ADDED, null, null, null, DeniedLock.NODE_DISCOVERY));
        moveOut(dir, 1);

        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false);
                final LmdbWriter writer = db.createWriter()) {
            assertThat(log().removeAll(writer, db.getViolations(), KEY))
                    .as("only the row keeping the highest number is left to remove")
                    .isEqualTo(1);
            writer.commit();
        }
        append(dir, violation(MutationType.NODE_ADDED, null, null, null, DeniedLock.NODE_DISCOVERY));

        assertThat(read(dir))
                .as("a pathway made again under the same name numbers from the start")
                .extracting(PathwayViolation::getNumber)
                .containsExactly(1L);
    }

    @Test
    void aViolationInTheWindowStaysWhileAnOlderOneMovesOut(@TempDir final Path dir) {
        append(dir, violationAt(NanoTime.ofMillis(10)));
        append(dir, violationAt(NanoTime.ofMillis(5 * DAY_MS)));

        final Map<String, List<MutationLog.Row>> moved = moveOut(dir, 1);

        assertThat(moved).as("only the older one leaves").hasSize(1);
        assertThat(moved.values().iterator().next()).hasSize(1);
        assertThat(read(dir)).extracting(PathwayViolation::getNumber).containsExactly(2L);
    }

    @Test
    void aViolationWithNoTimeStays(@TempDir final Path dir) {
        append(dir, violationAt(null));

        assertThat(moveOut(dir, Integer.MAX_VALUE)).isEmpty();
        assertThat(read(dir)).hasSize(1);
    }

    @Test
    void numberingStaysAboveAHigherNumberThatLeftFirst(@TempDir final Path dir) {
        append(dir, violationAt(NanoTime.ofMillis(5 * DAY_MS)));
        append(dir, violationAt(NanoTime.ofMillis(10)));
        moveOut(dir, 1);
        assertThat(read(dir))
                .as("the premise: the higher number tried earlier left first, the lower one is still here")
                .extracting(PathwayViolation::getNumber)
                .containsExactly(1L);

        moveOut(dir, 10);
        append(dir, violationAt(NanoTime.ofMillis(20 * DAY_MS)));

        assertThat(read(dir))
                .as("numbered above both of the ones that moved out")
                .extracting(PathwayViolation::getNumber)
                .containsExactly(3L);
    }

    @Test
    void noTableHoldsNoViolations() {
        assertThat(log().read(null, KEY)).isEmpty();
        assertThat(log().removeAll(null, null, KEY)).isZero();
        assertThat(log().expired(null, null, KEY, 1, PathwayNarrower::weekOf)).isEmpty();
    }

    @Test
    void aPathwayWhoseNameStartsAnotherKeepsItsOwnViolations(@TempDir final Path dir) {
        final byte[] longer = "GET /orders/all".getBytes(StandardCharsets.UTF_8);
        append(dir, violation(MutationType.CONSTRAINT_CHANGED, "short",
                new StringValue("1"), new StringValue("2"), DeniedLock.CONSTRAINT_MUTATION));
        append(dir, longer, violation(MutationType.CONSTRAINT_CHANGED, "long",
                new StringValue("3"), new StringValue("4"), DeniedLock.CONSTRAINT_MUTATION));

        assertThat(read(dir))
                .extracting(PathwayViolation::getConstraint)
                .containsExactly("short");
        assertThat(read(dir, longer))
                .extracting(PathwayViolation::getConstraint)
                .containsExactly("long");

        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false);
                final LmdbWriter writer = db.createWriter()) {
            assertThat(log().removeAll(writer, db.getViolations(), KEY)).isEqualTo(1);
            writer.commit();
        }
        assertThat(read(dir, longer))
                .as("removing the shorter name's violations leaves the longer name's alone")
                .extracting(PathwayViolation::getConstraint)
                .containsExactly("long");
    }

    private static ViolationLog log() {
        return new ViolationLog(BYTE_BUFFERS, new PathwaySerde(BYTE_BUFFER_FACTORY));
    }

    private static void append(final Path dir, final PathwayViolation violation) {
        append(dir, KEY, violation);
    }

    private static void append(final Path dir, final byte[] key, final PathwayViolation violation) {
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false);
                final LmdbWriter writer = db.createWriter()) {
            log().append(writer, db, key, List.of(violation), 0L, -1);
            writer.commit();
        }
    }

    private static Map<String, List<MutationLog.Row>> moveOut(final Path dir, final int oldestDay) {
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false);
                final LmdbWriter writer = db.createWriter()) {
            final Map<String, List<MutationLog.Row>> moved =
                    log().expired(writer, db.getViolations(), KEY, oldestDay, PathwayNarrower::weekOf);
            final MutationLog mutationLog = new MutationLog(BYTE_BUFFERS, new PathwaySerde(BYTE_BUFFER_FACTORY));
            moved.values().forEach(rows -> mutationLog.drop(writer, db.getViolations(), rows));
            writer.commit();
            return moved;
        }
    }

    private static List<PathwayViolation> read(final Path dir) {
        return read(dir, KEY);
    }

    private static List<PathwayViolation> read(final Path dir, final byte[] key) {
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, true)) {
            return log().read(db.getViolations(), key);
        }
    }

    private static PathwayViolation violationAt(final NanoTime time) {
        return new PathwayViolation(0L, time, time, -1, "trace-abc", "span-1", List.of("GET /orders"),
                "node-uuid", null, MutationType.NODE_ADDED, false, null, null, DeniedLock.NODE_DISCOVERY, 0L);
    }

    private static PathwayViolation violation(final MutationType attemptedType,
                                              final String constraint,
                                              final StringValue currentValue,
                                              final StringValue attemptedValue,
                                              final DeniedLock deniedLock) {
        return new PathwayViolation(0L, NanoTime.ofMillis(10), NanoTime.ofMillis(5), -1,
                "trace-abc", "span-1", List.of("GET /orders"), "node-uuid", constraint, attemptedType,
                false, currentValue, attemptedValue, deniedLock, 0L);
    }
}
