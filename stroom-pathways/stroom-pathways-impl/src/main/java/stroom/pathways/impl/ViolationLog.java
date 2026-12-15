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

import stroom.bytebuffer.impl6.ByteBuffers;
import stroom.pathways.impl.MutationLog.Row;
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.planb.impl.dao.LmdbWriter;
import stroom.planb.impl.dao.trace.PathwaysDb;
import stroom.planb.impl.dao.trace.PathwaysDb.SimpleDb;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/**
 * The record of every change a trace tried to make to a model that a lock refused, in the order they
 * were tried. The counterpart to the {@link MutationLog}: that holds the changes that happened, this
 * holds the ones that were stopped.
 *
 * <p>Kept in its own table, so a pathway's violations are a single run of keys that reading its
 * mutations does not walk over. Each row is whole rather than referring to its node and trace by number
 * the way a mutation does: a violation is not part of the replayable history that numbering serves, so
 * it carries what it needs itself.
 */
@Singleton
public class ViolationLog {

    // Ends the pathway's part of a key, so one pathway's name being the start of another's does not
    // put the second pathway's rows inside the first's prefix.
    private static final byte VIOLATION_MARKER = 0;
    private static final byte HIGHEST_MARKER = 1;

    private final ByteBuffers byteBuffers;
    private final PathwaySerde pathwaySerde;

    @Inject
    public ViolationLog(final ByteBuffers byteBuffers, final PathwaySerde pathwaySerde) {
        this.byteBuffers = byteBuffers;
        this.pathwaySerde = pathwaySerde;
    }

    /**
     * Adds a trace's refused changes to a pathway's violations, keyed on from whatever it already holds.
     *
     * @param modelSequence the sequence of the last mutation applied to the pathway when these were
     *                      tried, so the model they were refused against can be found.
     * @param source        where the trace came from, as a position in the pathway's source list, or -1.
     */
    void append(final LmdbWriter writer,
                final PathwaysDb pathwaysDb,
                final byte[] pathwayKey,
                final List<PathwayViolation> violations,
                final long modelSequence,
                final int source) {
        if (violations.isEmpty()) {
            return;
        }

        final SimpleDb db = pathwaysDb.getViolations();
        // The key orders and addresses the rows; it is this table's own count of violations and is not
        // the model version each violation carries, which several of them can share.
        long key = lastKey(writer, db, pathwayKey);
        for (final PathwayViolation violation : violations) {
            key++;
            final PathwayViolation stamped = violation.withSequence(modelSequence, source);
            byteBuffers.useBytes(violationKey(pathwayKey, key), (Consumer<ByteBuffer>) keyByteBuffer ->
                    pathwaySerde.writeViolation(stamped, valueByteBuffer ->
                            db.insert(writer, keyByteBuffer, valueByteBuffer)));
        }
    }

    /**
     * One pathway's violations, in the order they were tried, each carrying the number it is stored
     * under. A shard with no violations table has none.
     */
    List<PathwayViolation> read(final SimpleDb db, final byte[] pathwayKey) {
        final List<PathwayViolation> violations = new ArrayList<>();
        if (db != null) {
            db.iteratePrefix(prefixOf(pathwayKey), (key, value) ->
                    violations.add(pathwaySerde.readViolation(value).withNumber(numberOf(key))));
        }
        return violations;
    }

    /**
     * Every violation this table holds for one pathway, and the row keeping the highest number they
     * were given. A shard with no violations table holds none.
     *
     * @return how many rows went.
     */
    int removeAll(final LmdbWriter writer, final SimpleDb db, final byte[] pathwayKey) {
        return db == null
                ? 0
                : db.deletePrefixed(writer, prefixOf(pathwayKey))
                  + db.deletePrefixed(writer, MutationLog.prefixOf(pathwayKey, HIGHEST_MARKER));
    }

    /**
     * One pathway's violations that the window has passed, grouped by the week they were tried in.
     * Nothing is deleted here; the caller stores them and then drops the same rows. Where any leave,
     * the highest number the pathway has given a violation is kept, so numbering carries on above them.
     * A shard with no violations table has none.
     */
    Map<String, List<Row>> expired(final LmdbWriter writer,
                                   final SimpleDb db,
                                   final byte[] pathwayKey,
                                   final int oldestDay,
                                   final IntFunction<String> weekOfDay) {
        final Map<String, List<Row>> byWeek = new LinkedHashMap<>();
        if (db == null) {
            return byWeek;
        }
        db.iteratePrefix(writer.getWriteTxn(), prefixOf(pathwayKey), (key, value) -> {
            // Taken before the row is read. Reading it walks the buffer to its end.
            final Row row = new Row(MutationLog.copyOf(key), MutationLog.copyOf(value));
            final NanoTime tried = pathwaySerde.readViolation(value).getTime();
            if (tried != null) {
                final int day = (int) (tried.toEpochMillis() / TraceProcessor.MILLIS_PER_DAY);
                if (day < oldestDay) {
                    byWeek.computeIfAbsent(weekOfDay.apply(day), week -> new ArrayList<>()).add(row);
                }
            }
        });
        if (!byWeek.isEmpty()) {
            MutationLog.recordHighest(byteBuffers, writer, db, pathwayKey, HIGHEST_MARKER,
                    lastKey(writer, db, pathwayKey));
        }
        return byWeek;
    }

    // Where this pathway's violations got to: the last row still here, or the highest number kept
    // when rows were moved out, whichever is greater. Read on the batch's own transaction, so it counts
    // on from what earlier traces in the same batch wrote.
    private long lastKey(final LmdbWriter writer,
                         final SimpleDb db,
                         final byte[] pathwayKey) {
        final long lastHere = db.lastPrefixed(writer.getWriteTxn(), prefixOf(pathwayKey), key -> key == null
                ? 0L
                : numberOf(key));
        return Math.max(lastHere, MutationLog.highest(byteBuffers, writer, db, pathwayKey, HIGHEST_MARKER));
    }

    private static long numberOf(final ByteBuffer key) {
        return key.getLong(key.limit() - Long.BYTES);
    }

    private static byte[] violationKey(final byte[] pathwayKey, final long number) {
        return MutationLog.markedKey(pathwayKey, VIOLATION_MARKER, number);
    }

    private static ByteBuffer prefixOf(final byte[] pathwayKey) {
        return MutationLog.prefixOf(pathwayKey, VIOLATION_MARKER);
    }
}
