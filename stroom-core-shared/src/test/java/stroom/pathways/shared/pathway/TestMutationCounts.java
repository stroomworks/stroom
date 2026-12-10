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

package stroom.pathways.shared.pathway;

import stroom.pathways.shared.otel.trace.NanoTime;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestMutationCounts {

    private static final List<String> ROOT = List.of("root");
    private static final List<String> NODE = List.of("root", "a");

    @Test
    void twoNarrowingRunsOnOneNodeCountTwice() {
        final MutationCounts counts = MutationCounts.of(List.of(
                row(1, null, 1000, NODE, MutationType.CONSTRAINT_NARROWED),
                row(2, null, 1000, NODE, MutationType.CONSTRAINT_NARROWED),
                row(3, null, 2000, NODE, MutationType.CONSTRAINT_NARROWED)), 0L);

        assertThat(counts.node(NODE).getCount()).isEqualTo(2);
        assertThat(counts.node(NODE).getLastUpdated()).isEqualTo(NanoTime.ofMillis(2000));
    }

    @Test
    void userEditsAtDifferentTimesCountOnceEach() {
        final MutationCounts counts = MutationCounts.of(List.of(
                row(1, null, 1000, NODE, MutationType.CONSTRAINT_EDITED),
                row(2, null, 2000, NODE, MutationType.CONSTRAINT_OPTIONAL_EDITED),
                row(3, null, 3000, NODE, MutationType.CONSTRAINT_REMOVED)), 0L);

        assertThat(counts.node(NODE).getCount()).isEqualTo(3);
    }

    @Test
    void tracelessRowsSharingOneTimeCountOnce() {
        final MutationCounts counts = MutationCounts.of(List.of(
                row(1, null, 1000, NODE, MutationType.CONSTRAINT_NARROWED),
                row(2, null, 1000, NODE, MutationType.CONSTRAINT_NARROWED),
                row(3, null, 1000, NODE, MutationType.CONSTRAINT_NARROWED),
                row(4, null, 1000, NODE, MutationType.CONSTRAINT_NARROWED)), 0L);

        assertThat(counts.node(NODE).getCount()).isEqualTo(1);
    }

    @Test
    void aDroppedPathAndANarrowedRootInOneRunCountOnce() {
        final MutationCounts counts = MutationCounts.of(List.of(
                row(1, null, 1000, ROOT, MutationType.CONSTRAINT_NARROWED),
                row(2, null, 1000, ROOT, MutationType.PATH_DROPPED)), 0L);

        assertThat(counts.node(ROOT).getCount()).isEqualTo(1);
    }

    @Test
    void theCreatingRunCountsNothing() {
        final MutationCounts counts = MutationCounts.of(List.of(
                row(1, "t1", 1000, ROOT, MutationType.PATHWAY_ADDED),
                row(2, "t1", 1000, NODE, MutationType.NODE_ADDED),
                row(3, "t1", 1000, NODE, MutationType.CONSTRAINT_ADDED),
                row(4, "t1", 1000, NODE, MutationType.CONSTRAINT_MAX_EXPANDED)), 0L);

        assertThat(counts.node(ROOT)).isNull();
        assertThat(counts.node(NODE)).isNull();
    }

    @Test
    void aNodeATraceDidNotCarryIsNotCounted() {
        final MutationCounts counts = MutationCounts.of(List.of(
                row(1, "t1", 1000, ROOT, MutationType.PATHWAY_ADDED),
                row(2, "t2", 2000, NODE, MutationType.NODE_ABSENT)), 0L);

        assertThat(counts.node(NODE)).isNull();
    }

    @Test
    void aLaterRunIsNotCountedBeforeItHappened() {
        final MutationCounts counts = MutationCounts.of(List.of(
                row(1, null, 1000, NODE, MutationType.CONSTRAINT_NARROWED),
                row(2, null, 2000, NODE, MutationType.CONSTRAINT_NARROWED)), 1L);

        assertThat(counts.node(NODE).getCount()).isEqualTo(1);
        assertThat(counts.node(NODE).getLastUpdated()).isEqualTo(NanoTime.ofMillis(1000));
    }

    private static PathwayMutation row(final long sequence,
                                       final String traceId,
                                       final long timeMs,
                                       final List<String> path,
                                       final MutationType type) {
        final NanoTime time = NanoTime.ofMillis(timeMs);
        return new PathwayMutation(sequence, time, time, -1, traceId, null, path, null, null, type,
                false, null, null);
    }
}
