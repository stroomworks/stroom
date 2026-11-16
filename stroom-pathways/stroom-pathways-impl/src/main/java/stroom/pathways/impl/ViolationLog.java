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
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.planb.impl.dao.LmdbWriter;
import stroom.planb.impl.dao.trace.PathwaysDb;
import stroom.planb.impl.dao.trace.PathwaysDb.SimpleDb;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The record of every change a trace tried to make to a model that a lock refused, in the order they
 * were tried. The counterpart to the {@link MutationLog}: that holds the changes that happened, this
 * holds the ones that were stopped.
 *
 * <p>Kept in the same table as the mutations under a marker of its own, so a pathway's violations are a
 * single run of keys that reading its mutations does not walk over. Each row is whole rather than
 * referring to its node and trace by number the way a mutation does: a violation is not part of the
 * replayable history that numbering serves, so it carries what it needs itself.
 */
@Singleton
public class ViolationLog {

    // Distinct from every marker the MutationLog uses in this same table.
    private static final byte VIOLATION_MARKER = 5;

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

        final SimpleDb db = pathwaysDb.getMutations();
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
     * One pathway's violations, in the order they were tried.
     */
    List<PathwayViolation> read(final SimpleDb db, final byte[] pathwayKey) {
        final List<PathwayViolation> violations = new ArrayList<>();
        db.iteratePrefix(prefixOf(pathwayKey), (key, value) ->
                violations.add(pathwaySerde.readViolation(value)));
        return violations;
    }

    /**
     * Every violation this table holds for one pathway.
     *
     * @return how many rows went.
     */
    int removeAll(final LmdbWriter writer, final SimpleDb db, final byte[] pathwayKey) {
        return db.deletePrefixed(writer, prefixOf(pathwayKey));
    }

    // Where this pathway's violations got to, taken from the last key rather than kept anywhere. Read on
    // the batch's own transaction, so it counts on from what earlier traces in the same batch wrote.
    private static long lastKey(final LmdbWriter writer,
                                final SimpleDb db,
                                final byte[] pathwayKey) {
        return db.lastPrefixed(writer.getWriteTxn(), prefixOf(pathwayKey), key -> key == null
                ? 0L
                : key.getLong(key.limit() - Long.BYTES));
    }

    // Pathway first, so one model's violations are a single run of keys, then where each sits in that
    // run. Big endian because LMDB orders keys by their bytes.
    private static byte[] violationKey(final byte[] pathwayKey, final long number) {
        final ByteBuffer buffer = ByteBuffer.allocate(pathwayKey.length + 1 + Long.BYTES);
        buffer.put(pathwayKey);
        buffer.put(VIOLATION_MARKER);
        buffer.putLong(number);
        return buffer.array();
    }

    private static ByteBuffer prefixOf(final byte[] pathwayKey) {
        final ByteBuffer prefix = ByteBuffer.allocateDirect(pathwayKey.length + 1);
        prefix.put(pathwayKey).put(VIOLATION_MARKER).flip();
        return prefix;
    }
}
