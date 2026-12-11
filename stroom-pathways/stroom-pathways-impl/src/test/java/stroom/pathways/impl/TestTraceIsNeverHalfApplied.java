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
import stroom.pathways.impl.PathwaySerde.StoredUsage;
import stroom.pathways.shared.PathwaysDoc;
import stroom.pathways.shared.otel.trace.AnyValue;
import stroom.pathways.shared.otel.trace.KeyValue;
import stroom.pathways.shared.otel.trace.NanoDuration;
import stroom.pathways.shared.otel.trace.Span;
import stroom.pathways.shared.otel.trace.SpanKind;
import stroom.pathways.shared.otel.trace.Trace;
import stroom.pathways.shared.pathway.PathNode;
import stroom.pathways.shared.pathway.PathwayMutation;
import stroom.planb.impl.dao.LmdbWriter;
import stroom.planb.impl.dao.trace.PathwaysDb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Applying a trace writes several things: the changes it made to the model, the marker saying this
 * trace has been applied, and the day record saying what it gave that day. A commit used to be able
 * to fall between any two of them, so stopping Stroom at the wrong moment left some on disk and not
 * the rest.
 *
 * <p>What that cost: a widening on disk with no day record behind it is one the next narrowing takes
 * straight back out, because the model then holds something it has not been given. The day quietly
 * loses what happened and nothing on the screen says so.
 */
class TestTraceIsNeverHalfApplied {

    private static final ByteBufferFactoryImpl BYTE_BUFFER_FACTORY = new ByteBufferFactoryImpl();
    private static final ByteBuffers BYTE_BUFFERS = new ByteBuffers(BYTE_BUFFER_FACTORY);
    private static final PathwaySerde SERDE = new PathwaySerde(BYTE_BUFFER_FACTORY);

    private static final String OPERATION = "GitRepoPush.run";
    private static final String PING = "Ping";
    private static final String COMMIT = "Commit";
    private static final long BASE = 1_700_000_000_000_000_000L;
    private static final byte CHANGE_MARKER = 0;
    private static final byte USAGE_MARKER = 1;
    private static final byte NODE_MARKER = 2;

    @Test
    void nothingCommitsWhileATraceIsBeingApplied() {
        final AtomicInteger commits = new AtomicInteger();
        final LmdbWriter writer = alwaysReadyToCommit(commits);

        writer.withoutCommitting(() -> {
            for (int row = 0; row < 50; row++) {
                writer.tryCommit();
            }
            assertThat(commits.get())
                    .as("fifty rows written and the threshold passed, and still nothing has landed")
                    .isZero();
        });

        writer.tryCommit();
        assertThat(commits.get())
                .as("and the first chance after the trace takes it")
                .isOne();
    }

    @Test
    void theOutermostCallIsTheOneThatLiftsIt() {
        final AtomicInteger commits = new AtomicInteger();
        final LmdbWriter writer = alwaysReadyToCommit(commits);

        writer.withoutCommitting(() -> {
            writer.withoutCommitting(writer::tryCommit);
            writer.tryCommit();
        });

        assertThat(commits.get())
                .as("leaving an inner call does not open the door")
                .isZero();
    }

    @Test
    void workThatFailsStillLeavesTheDoorAsItFoundIt() {
        final AtomicInteger commits = new AtomicInteger();
        final LmdbWriter writer = alwaysReadyToCommit(commits);

        assertThatThrownBy(() -> writer.withoutCommitting(() -> {
            throw new IllegalStateException("the trace could not be applied");
        })).isInstanceOf(IllegalStateException.class);

        writer.tryCommit();
        assertThat(commits.get()).isOne();
    }

    @Test
    void workThatFailsLeavesNoneOfItsRows(@TempDir final Path tempDir) {
        try (final PathwaysDb db = PathwaysDb.create(tempDir, BYTE_BUFFERS, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                put(db, writer, "before");
                assertThatThrownBy(() -> writer.withoutCommitting(() -> {
                    put(db, writer, "partial");
                    throw new IllegalStateException("the trace could not be applied");
                })).isInstanceOf(IllegalStateException.class);
                put(db, writer, "after");
                writer.commit();
            }
            assertThat(rows(db))
                    .as("what came before and after is kept, and the failed work is gone")
                    .containsExactlyInAnyOrder("before", "after");
        }
    }

    @Test
    void anInnerCallThatFailsLeavesOnlyItsOwnRows(@TempDir final Path tempDir) {
        try (final PathwaysDb db = PathwaysDb.create(tempDir, BYTE_BUFFERS, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                writer.withoutCommitting(() -> {
                    put(db, writer, "outer");
                    assertThatThrownBy(() -> writer.withoutCommitting(() -> {
                        put(db, writer, "inner");
                        throw new IllegalStateException("the inner work could not be done");
                    })).isInstanceOf(IllegalStateException.class);
                    put(db, writer, "outer again");
                });
                writer.commit();
            }
            assertThat(rows(db))
                    .as("the outer work carries on past the inner failure and is kept")
                    .containsExactlyInAnyOrder("outer", "outer again");
        }
    }

    @Test
    void theWorkCannotCommitAbortOrClose(@TempDir final Path tempDir) {
        try (final PathwaysDb db = PathwaysDb.create(tempDir, BYTE_BUFFERS, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                put(db, writer, "before");
                writer.withoutCommitting(() -> {
                    put(db, writer, "inside");
                    assertThatThrownBy(writer::commit).isInstanceOf(IllegalStateException.class);
                    assertThatThrownBy(writer::abort).isInstanceOf(IllegalStateException.class);
                    assertThatThrownBy(writer::close).isInstanceOf(IllegalStateException.class);
                });
                put(db, writer, "after");
            }
            assertThat(rows(db))
                    .as("refused without touching a txn or giving up the write lock, so the "
                        + "writer's own close lands everything written")
                    .containsExactlyInAnyOrder("before", "inside", "after");
        }
    }

    @Test
    void aTraceThatThrowsIsAppliedOnceWhenOfferedAgain(@TempDir final Path tempDir) {
        final Trace failing = trace("failing", "POST", PING, COMMIT);
        final Trace good = trace("good", "GET", PING);

        hold(tempDir, new FailsOnce(1), hold -> {
            assertThatThrownBy(() -> apply(hold, failing))
                    .isInstanceOf(IllegalStateException.class);
            apply(hold, good);
        });

        try (final PathwaysDb db = PathwaysDb.create(tempDir, BYTE_BUFFERS, true)) {
            assertThat(processed(db))
                    .as("only the trace that went in is marked")
                    .containsExactly("good");
            assertThat(changeSets(db))
                    .as("none of the failed trace's change rows were kept")
                    .containsOnlyKeys("good");
            assertThat(namedNodes(db))
                    .as("every change and reading names a node row that was kept")
                    .isSubsetOf(nodeRows(db));
        }

        hold(tempDir, new MutationLog(BYTE_BUFFERS, SERDE), hold -> apply(hold, failing));

        try (final PathwaysDb db = PathwaysDb.create(tempDir, BYTE_BUFFERS, true)) {
            assertThat(changeSets(db).get("failing"))
                    .as("offered again, it is applied exactly once")
                    .hasSize(1);
        }
    }

    @Test
    void aTraceThatThrowsLeavesTheHeldHistoryAsItFoundIt(@TempDir final Path failedDir,
                                                          @TempDir final Path cleanDir) {
        final Trace good = trace("good", "GET", PING);
        final Trace widening = trace("widening", "POST", PING, COMMIT);
        final Trace later = trace("later", "PUT", PING);

        hold(failedDir, new FailsOnce(2), hold -> {
            apply(hold, good);
            assertThatThrownBy(() -> apply(hold, widening))
                    .isInstanceOf(IllegalStateException.class);
            apply(hold, later);
            apply(hold, widening);
        });
        hold(cleanDir, new MutationLog(BYTE_BUFFERS, SERDE), hold -> {
            apply(hold, good);
            apply(hold, later);
            apply(hold, widening);
        });

        try (final PathwaysDb failed = PathwaysDb.create(failedDir, BYTE_BUFFERS, true);
                final PathwaysDb clean = PathwaysDb.create(cleanDir, BYTE_BUFFERS, true)) {
            assertThat(nodePaths(failed))
                    .as("the later trace numbers its nodes as if the failed one never ran")
                    .isEqualTo(nodePaths(clean));
            assertThat(readings(failed))
                    .as("and records the counts it moved as if the failed one never ran")
                    .isEqualTo(readings(clean));
        }
    }

    @Test
    void theFirstTraceOnAPathwayThatThrowsLeavesNoHistoryBehind(@TempDir final Path failedDir,
                                                                @TempDir final Path cleanDir) {
        final Trace widening = trace("widening", "POST", PING, COMMIT);
        final Trace later = trace("later", "PUT", PING);

        hold(failedDir, new FailsOnce(1), hold -> {
            assertThatThrownBy(() -> apply(hold, widening))
                    .isInstanceOf(IllegalStateException.class);
            apply(hold, later);
            apply(hold, widening);
        });
        hold(cleanDir, new MutationLog(BYTE_BUFFERS, SERDE), hold -> {
            apply(hold, later);
            apply(hold, widening);
        });

        try (final PathwaysDb failed = PathwaysDb.create(failedDir, BYTE_BUFFERS, true);
                final PathwaysDb clean = PathwaysDb.create(cleanDir, BYTE_BUFFERS, true)) {
            assertThat(nodePaths(failed))
                    .as("the later trace numbers its nodes as if the failed one never ran")
                    .isEqualTo(nodePaths(clean));
            assertThat(readings(failed))
                    .as("and records the counts it moved as if the failed one never ran")
                    .isEqualTo(readings(clean));
        }
    }

    @Test
    void everyCommitTakesWhatWasLeftWithIt(@TempDir final Path tempDir) {
        // Against a real environment, because what is being tested is what commit() itself does -
        // a writer with commit() stubbed out cannot show it.
        try (final PathwaysDb db = PathwaysDb.create(tempDir, BYTE_BUFFERS, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                final List<String> order = new ArrayList<>();
                writer.beforeCommit(() -> {
                    order.add("left with it");
                    put(db, writer, "pending");
                });
                put(db, writer, "already written");
                order.add("commit");
                writer.commit();

                assertThat(order)
                        .as("what was left goes in before the commit that ends the turn, not after")
                        .containsExactly("commit", "left with it");
            }
            assertThat(rows(db))
                    .as("and both are on disk")
                    .containsExactlyInAnyOrder("already written", "pending");
        }
    }

    @Test
    void whatWasLeftGoesInWhateverEndsTheTurn(@TempDir final Path tempDir) {
        // The commit nobody asked for: a trace throws, the hold leaves through its try-with-resources
        // and the writer closes. That used to land the model changes with the day records still in
        // memory.
        try (final PathwaysDb db = PathwaysDb.create(tempDir, BYTE_BUFFERS, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                writer.beforeCommit(() -> put(db, writer, "pending"));
                put(db, writer, "already written");
            }
            assertThat(rows(db))
                    .as("closing the writer is a commit like any other")
                    .containsExactlyInAnyOrder("already written", "pending");
        }
    }

    @Test
    void theFlushCannotAskForACommitOfItsOwn(@TempDir final Path tempDir) {
        // What it writes is rows, and every row written offers the writer a commit. Left open, that
        // is the flush committing part way through itself, which is the thing it exists to stop.
        try (final PathwaysDb db = PathwaysDb.create(tempDir, BYTE_BUFFERS, false)) {
            try (final LmdbWriter writer = db.createWriter()) {
                writer.beforeCommit(() -> {
                    put(db, writer, "first");
                    writer.tryCommit();
                    put(db, writer, "second");
                });
                put(db, writer, "already written");
                writer.commit();
            }
            assertThat(rows(db))
                    .as("both halves of the flush land, so nothing committed between them")
                    .containsExactlyInAnyOrder("already written", "first", "second");
        }
    }

    private static void put(final PathwaysDb db, final LmdbWriter writer, final String text) {
        final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        final ByteBuffer key = ByteBuffer.allocateDirect(bytes.length);
        key.put(bytes).flip();
        final ByteBuffer value = ByteBuffer.allocateDirect(1);
        value.put((byte) 1).flip();
        db.getObservedValues().insert(writer, key, value);
    }

    private record Hold(TraceProcessor processor, PathwaysDb db, LmdbWriter writer) {

    }

    private static void hold(final Path dir, final MutationLog mutationLog, final Consumer<Hold> work) {
        try (final PathwaysDb db = PathwaysDb.create(dir, BYTE_BUFFERS, false);
                final LmdbWriter writer = db.createWriter()) {
            final TraceProcessor processor = new TraceProcessor(mutationLog, BYTE_BUFFERS, SERDE,
                    new IgnoredAttributes(List.of()), new IgnoredSpans(List.of()));
            work.accept(new Hold(processor, db, writer));
            processor.writeHistories(writer, db);
            writer.commit();
        }
    }

    private static void apply(final Hold hold, final Trace trace) {
        hold.processor().processTrace(hold.writer(),
                hold.db(),
                trace.getTraceId().getBytes(StandardCharsets.UTF_8),
                id -> Optional.of(trace),
                PathwaysDoc.builder()
                        .uuid(UUID.randomUUID().toString())
                        .name("Test Pathways")
                        .allowPathwayCreation(true)
                        .allowPathwayMutation(true)
                        .allowConstraintCreation(true)
                        .allowConstraintMutation(true)
                        .build(),
                (severity, message) -> {
                },
                null,
                TraceLoader.WITHIN_THE_WINDOW);
    }

    private static List<String> processed(final PathwaysDb db) {
        final List<String> found = new ArrayList<>();
        db.getProcessingStatus().iterate((key, value) ->
                found.add(new String(ByteBufferUtils.toBytes(key), StandardCharsets.UTF_8)));
        return found;
    }

    private static Map<String, Set<Long>> changeSets(final PathwaysDb db) {
        final Map<String, Set<Long>> byTrace = new HashMap<>();
        new MutationLog(BYTE_BUFFERS, SERDE).readSets(db.getMutations(), OPERATION.getBytes(StandardCharsets.UTF_8))
                .forEach(change -> byTrace.computeIfAbsent(change.change().getTraceId(), id -> new HashSet<>())
                        .add(change.set()));
        return byTrace;
    }

    private static Set<Long> nodeRows(final PathwaysDb db) {
        final Set<Long> ids = new HashSet<>();
        db.getMutations().iterate((key, value) -> {
            if (markerOf(key) == NODE_MARKER) {
                ids.add(key.getLong(key.limit() - Long.BYTES));
            }
        });
        return ids;
    }

    private static Map<Long, List<String>> nodePaths(final PathwaysDb db) {
        final Map<Long, List<String>> paths = new HashMap<>();
        db.getMutations().iterate((key, value) -> {
            if (markerOf(key) == NODE_MARKER) {
                paths.put(key.getLong(key.limit() - Long.BYTES), SERDE.readNode(value).path());
            }
        });
        return paths;
    }

    private static List<String> readings(final PathwaysDb db) {
        final List<String> found = new ArrayList<>();
        db.getMutations().iterate((key, value) -> {
            if (markerOf(key) == USAGE_MARKER) {
                final StoredUsage usage = SERDE.readUsage(value);
                found.add(usage.sequence() + " moved " + usage.moved().stream()
                        .map(count -> count.nodeId() + "=" + count.timesUsed())
                        .toList() + " gone " + usage.gone());
            }
        });
        return found;
    }

    private static Set<Long> namedNodes(final PathwaysDb db) {
        final Set<Long> ids = new HashSet<>();
        db.getMutations().iterate((key, value) -> {
            if (markerOf(key) == CHANGE_MARKER) {
                ids.add(SERDE.readMutation(value).nodeId());
            } else if (markerOf(key) == USAGE_MARKER) {
                final StoredUsage usage = SERDE.readUsage(value);
                usage.moved().forEach(count -> ids.add(count.nodeId()));
                ids.addAll(usage.gone());
            }
        });
        return ids;
    }

    private static byte markerOf(final ByteBuffer key) {
        return key.get(key.limit() - Long.BYTES - 1);
    }

    private static Trace trace(final String id, final String method, final String... childNames) {
        final List<Span> children = new ArrayList<>();
        for (int i = 0; i < childNames.length; i++) {
            children.add(span(childNames[i], "c" + i, "r0", i + 1).build());
        }
        final Span root = span(OPERATION, "r0", "", 0)
                .attributes(List.of(KeyValue.builder()
                        .key("http.method")
                        .value(new AnyValue(method, null, null, null, null, null, null))
                        .build()))
                .build();
        return new Trace(id, Map.of("", List.of(root), "r0", children));
    }

    private static Span.Builder span(final String name,
                                     final String spanId,
                                     final String parentSpanId,
                                     final int startMillis) {
        final long start = BASE + NanoDuration.ofMillis(startMillis).getNanos();
        return Span.builder()
                .name(name)
                .spanId(spanId)
                .parentSpanId(parentSpanId)
                .kind(SpanKind.SPAN_KIND_INTERNAL)
                .startTimeUnixNano(Long.toString(start))
                .endTimeUnixNano(Long.toString(start + NanoDuration.ofMillis(1).getNanos()));
    }

    private static final class FailsOnce extends MutationLog {

        private int appendsLeft;

        private FailsOnce(final int failingAppend) {
            super(BYTE_BUFFERS, SERDE);
            appendsLeft = failingAppend;
        }

        @Override
        void append(final LmdbWriter writer,
                    final PathwaysDb pathwaysDb,
                    final byte[] pathwayKey,
                    final List<PathwayMutation> mutations,
                    final PathNode root,
                    final int source,
                    final PathwayHistory history) {
            super.append(writer, pathwaysDb, pathwayKey, mutations, root, source, history);
            appendsLeft--;
            if (appendsLeft == 0) {
                throw new IllegalStateException("the trace could not be applied");
            }
        }
    }

    private static List<String> rows(final PathwaysDb db) {
        final List<String> found = new ArrayList<>();
        db.getObservedValues().iterate((key, value) ->
                found.add(new String(ByteBufferUtils.toBytes(key), StandardCharsets.UTF_8)));
        return found;
    }

    // A writer that would commit on every row, so the test does not have to write ten thousand of
    // them to reach the threshold, and that counts commits instead of making them. Nothing here opens
    // an environment: what is being tested is when the decision to commit is taken, not the commit.
    private static LmdbWriter alwaysReadyToCommit(final AtomicInteger commits) {
        // Real locks because the constructor takes one; the environment and the commit listener are
        // never reached, because commit is overridden.
        return new LmdbWriter(null, new ReentrantLock(), null, new ReentrantLock()) {
            @Override
            public boolean shouldCommit() {
                return true;
            }

            @Override
            public void commit() {
                commits.incrementAndGet();
            }
        };
    }
}
