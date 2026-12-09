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

package stroom.learningflow.impl.db;

import stroom.learningflow.learning.FlaggedRecord;
import stroom.learningflow.shared.PromotionMode;
import stroom.learningflow.stage.Attempts.Attempt;
import stroom.learningflow.stage.Learner;

import com.google.inject.Guice;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests [FlaggedRecordsDao]: the records a revision was asked about are kept against its attempt, in the
/// order the person's review listed them, with what was marked as wrong.
class TestFlaggedRecordsDao {

    private static final String RUN = Long.toString(System.nanoTime());

    @Inject
    private FlaggedRecordsDao flaggedRecords;
    @Inject
    private AttemptsDao attempts;

    @BeforeEach
    void setUp() {
        Guice.createInjector(new TestModule()).injectMembers(this);
    }

    @Test
    void theRecordsAreKeptAgainstTheirAttemptInOrder() {
        final long revision = opened("revising");
        final long other = opened("other");
        final List<FlaggedRecord> marked = List.of(
                new FlaggedRecord(12, "<records><record>twelve</record></records>", "<Events><Event/></Events>"),
                new FlaggedRecord(3, "<records><record>three</record></records>", null));

        flaggedRecords.flag(revision, marked);

        assertThat(flaggedRecords.of(revision))
                .describedAs("in the order they were listed, not by number, and nothing written kept as nothing")
                .containsExactlyElementsOf(marked);
        assertThat(flaggedRecords.of(other))
                .describedAs("an attempt that revises nothing has none")
                .isEmpty();
    }

    private long opened(final String name) {
        return attempts.opened(new Attempt(new Learner("pipeline-" + name + "-" + RUN, "learningFlow"),
                "doc-" + RUN, "DOOR-ACCESS", "Raw Events", 7L, "node-1", PromotionMode.REVIEW,
                System.currentTimeMillis() + 60_000L), System.currentTimeMillis()).orElseThrow();
    }
}
