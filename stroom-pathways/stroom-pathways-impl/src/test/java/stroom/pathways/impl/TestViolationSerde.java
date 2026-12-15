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
import stroom.pathways.shared.otel.trace.NanoTime;
import stroom.pathways.shared.pathway.DeniedLock;
import stroom.pathways.shared.pathway.MutationType;
import stroom.pathways.shared.pathway.PathwayViolation;
import stroom.pathways.shared.pathway.StringValue;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What a stored violation does across the write/read round trip. Like a mutation it is positional and
 * carries no field names, so it carries a version byte and reading refuses anything else.
 */
class TestViolationSerde {

    private static final ByteBufferFactoryImpl BYTE_BUFFER_FACTORY = new ByteBufferFactoryImpl();

    @Test
    void aConstraintMutationViolationSurvivesTheRoundTrip() {
        final PathwayViolation violation = new PathwayViolation(
                42L,
                NanoTime.ofMillis(10),
                NanoTime.ofMillis(5),
                1,
                "trace-abc",
                "span-1",
                List.of("GET /orders", "Commit"),
                "node-uuid-1",
                "attribute.http.method",
                MutationType.CONSTRAINT_SET_EXPANDED,
                true,
                new StringValue("GET"),
                new StringValue("POST"),
                DeniedLock.CONSTRAINT_MUTATION,
                0L);

        assertThat(roundTrip(violation)).isEqualTo(violation);
    }

    @Test
    void aNodeDiscoveryViolationWithNullsSurvivesTheRoundTrip() {
        // A node refused before it existed carries no uuid, no constraint and neither value.
        final PathwayViolation violation = new PathwayViolation(
                0L,
                NanoTime.ofMillis(3),
                NanoTime.ofMillis(2),
                -1,
                "trace-xyz",
                "span-9",
                List.of("GET /orders"),
                null,
                null,
                MutationType.PATHWAY_ADDED,
                false,
                null,
                null,
                DeniedLock.NODE_DISCOVERY,
                0L);

        assertThat(roundTrip(violation)).isEqualTo(violation);
    }

    @Test
    void aViolationWrittenInAnotherFormatIsRefused() {
        final ByteBuffer stored = write(new PathwayViolation(
                1L, NanoTime.ofMillis(1), NanoTime.ofMillis(1), -1, "t", "s",
                List.of("root"), null, null, MutationType.NODE_ADDED, false, null, null,
                DeniedLock.NODE_DISCOVERY, 0L));

        final ByteBuffer foreign = stored.duplicate();
        foreign.put(0, (byte) (foreign.get(0) + 1));

        assertThatThrownBy(() -> new PathwaySerde(BYTE_BUFFER_FACTORY).readViolation(foreign))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("violations table has to be cleared");
    }

    private static PathwayViolation roundTrip(final PathwayViolation violation) {
        return new PathwaySerde(BYTE_BUFFER_FACTORY).readViolation(write(violation));
    }

    private static ByteBuffer write(final PathwayViolation violation) {
        final ByteBuffer[] written = new ByteBuffer[1];
        new PathwaySerde(BYTE_BUFFER_FACTORY).writeViolation(violation, buffer -> {
            final ByteBuffer copy = ByteBuffer.allocateDirect(buffer.remaining());
            copy.put(buffer).flip();
            written[0] = copy;
        });
        return written[0];
    }
}
