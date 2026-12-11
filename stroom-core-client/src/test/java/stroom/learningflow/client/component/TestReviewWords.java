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

package stroom.learningflow.client.component;

import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.ReviewStream;
import stroom.learningflow.shared.ReviewStreamRole;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.learningflow.shared.ReviewedRecord;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestReviewWords {

    private static final ReviewedMapping LOGOFF = mapping(RecordOutcome.EVENT, "4625", "Authenticate / Logoff",
            "Success", null, 31, 0, 0, List.of(), List.of(14, 52, 61));
    private static final ReviewedMapping FAILED_LOGON = mapping(RecordOutcome.EVENT, "4625", "Authenticate / Logon",
            "Failure", null, 3, 1, 0, List.of(), List.of(7));
    private static final ReviewedMapping HEARTBEAT = mapping(RecordOutcome.SKIPPED, null, null, null, "a heartbeat",
            15, 15, 0, List.of(), List.of(2));

    @Test
    void translationsAndStreamsSayWhatTheyAre() {
        assertThat(ReviewWords.translation(new ReviewTranslation("d", true, 4L))).isEqualTo("Draft awaiting review");
        assertThat(ReviewWords.translation(new ReviewTranslation("s", false, null))).isEqualTo("Translation in use");
        assertThat(ReviewWords.stream(new ReviewStream(1L, ReviewStreamRole.LEARNED_FROM)))
                .isEqualTo("Stream 1, which it learned from");
        assertThat(ReviewWords.stream(new ReviewStream(7L, ReviewStreamRole.WAITING)))
                .isEqualTo("Stream 7, which waits for it");
        assertThat(ReviewWords.stream(new ReviewStream(9L, ReviewStreamRole.TRANSLATED)))
                .isEqualTo("Stream 9, which it translated");
    }

    @Test
    void theSummaryCountsTheMappingsAndRecordsAndSaysWhenOnlyTheStartIsShown() {
        assertThat(ReviewWords.summary(page(List.of(LOGOFF, HEARTBEAT), 1_204, true), false))
                .isEqualTo("2 mappings from 1,204 records.");
        assertThat(ReviewWords.summary(page(List.of(LOGOFF), 12, true), true))
                .isEqualTo("1 mapping matches the filter, from 12 records.");
        assertThat(ReviewWords.summary(page(List.of(), 12, true), true))
                .isEqualTo("0 mappings match the filter, from 12 records.");
        assertThat(ReviewWords.summary(page(List.of(LOGOFF), 1, false), false))
                .isEqualTo("1 mapping from 1 record. " + ReviewWords.SHORT_OF_THE_END);
    }

    @Test
    void eachMappingSaysWhatTheAiSawOfIt() {
        assertThat(ReviewWords.seen(LOGOFF)).isEqualTo("No");
        assertThat(ReviewWords.seen(FAILED_LOGON)).isEqualTo("Some, 1 of 3");
        assertThat(ReviewWords.seen(HEARTBEAT)).isEqualTo("Yes, all 15");
        assertThat(ReviewWords.seen(mapping(RecordOutcome.EVENT, "1", "View", "Success", null, 1, 1, 0, List.of(),
                List.of(1)))).isEqualTo("Yes");
        assertThat(ReviewWords.seen(mapping(RecordOutcome.EVENT, "1", "View", "Success", null, 4, null, 0,
                List.of(), List.of(1))))
                .describedAs("not known on a stream it didn't learn from")
                .isEmpty();
    }

    @Test
    void eachMappingSaysWhatTheChecksFound() {
        assertThat(ReviewWords.checks(LOGOFF)).isEqualTo("Passed");
        assertThat(ReviewWords.checks(mapping(RecordOutcome.EVENT, "1", "View", "Success", null, 9, 0, 4,
                List.of("Conformance", "Times"), List.of(1))))
                .isEqualTo("Fell short on 4 records: Conformance, Times");
        assertThat(ReviewWords.typeId(HEARTBEAT)).isEmpty();
        assertThat(ReviewWords.outcome(HEARTBEAT)).isEmpty();
        assertThat(ReviewWords.outcome(FAILED_LOGON)).isEqualTo("Failure");
    }

    @Test
    void aMappingIsNamedByWhatItBecameAndItsTypeId() {
        assertThat(ReviewWords.name(LOGOFF)).isEqualTo("Authenticate / Logoff (TypeId 4625)");
        assertThat(ReviewWords.name(FAILED_LOGON))
                .describedAs("a failure is said, as it tells two rows of the same action apart")
                .isEqualTo("Authenticate / Logon, Failure (TypeId 4625)");
        assertThat(ReviewWords.name(HEARTBEAT)).isEqualTo("Skipped: a heartbeat");
        assertThat(ReviewWords.heading(LOGOFF)).isEqualTo("Authenticate / Logoff (TypeId 4625): 31 records");
    }

    @Test
    void aRecordSaysWhatItBecame() {
        assertThat(ReviewWords.output(record(RecordOutcome.EVENT, "<Events>\n  <Event/>\n</Events>", null, null)))
                .describedAs("as written, in full")
                .isEqualTo("<Events>\n  <Event/>\n</Events>");
        assertThat(ReviewWords.output(record(RecordOutcome.SKIPPED, null, "a heartbeat", null)))
                .isEqualTo("Skipped: a heartbeat");
        assertThat(ReviewWords.output(record(RecordOutcome.NOTHING, null, null, "Unexpected end of file")))
                .isEqualTo("Nothing: Unexpected end of file");
        assertThat(ReviewWords.recordHeading(record(RecordOutcome.EVENT, "<Events/>", null, null)))
                .isEqualTo("Record 1 · Passed");
        assertThat(ReviewWords.recordHeading(new ReviewedRecord(4, "x", true, "<Events/>", RecordOutcome.EVENT, 1,
                null, null, List.of("Conformance", "Fidelity"), null)))
                .isEqualTo("Record 4 · Fell short: Conformance, Fidelity");
    }

    @Test
    void everyMarkedMappingIsNamed() {
        assertThat(ReviewWords.marked(List.of())).startsWith("No mappings marked.");
        assertThat(ReviewWords.marked(List.of(LOGOFF)))
                .isEqualTo("Marked as wrong: Authenticate / Logoff (TypeId 4625).");
        assertThat(ReviewWords.marked(List.of(LOGOFF, HEARTBEAT)))
                .isEqualTo("Marked as wrong: Authenticate / Logoff (TypeId 4625) and Skipped: a heartbeat.");
        assertThat(ReviewWords.marked(Collections.nCopies(ReviewedMapping.MOST_MARKED + 1, LOGOFF)))
                .endsWith("Send at most " + ReviewedMapping.MOST_MARKED + " at once.");
    }

    @Test
    void sendingSaysWhatItAsksFor() {
        assertThat(ReviewWords.send(true, 2)).isEqualTo("Send back with 2 mappings");
        assertThat(ReviewWords.send(false, 1)).isEqualTo("Improve with 1 mapping");
        assertThat(ReviewWords.send(true, 0)).isEqualTo("Send back with the note");
        assertThat(ReviewWords.confirm(true, List.of(LOGOFF, HEARTBEAT), true))
                .contains("The AI is shown records 14, 52 and 61 (Authenticate / Logoff (TypeId 4625)) and record 2 "
                          + "(Skipped: a heartbeat), and what it wrote for each, with your note")
                .contains("The draft stays awaiting review until a revision passes its checks")
                .contains("Your note is kept");
        assertThat(ReviewWords.confirm(false, List.of(), true))
                .contains("The AI is given your note")
                .contains("goes on translating until a revision is approved");
    }

    private static RecordReviewPage page(final List<ReviewedMapping> mappings,
                                         final int total,
                                         final boolean complete) {
        return new RecordReviewPage(List.of(), "b", List.of(), 1L, mappings, null, List.of(), 0, 0, total, complete,
                null, null);
    }

    private static ReviewedMapping mapping(final RecordOutcome outcome,
                                           final String typeId,
                                           final String schemaAction,
                                           final String eventOutcome,
                                           final String reason,
                                           final int records,
                                           final Integer seen,
                                           final int fellShort,
                                           final List<String> shortfalls,
                                           final List<Integer> examples) {
        return new ReviewedMapping(outcome + "|" + typeId + "|" + schemaAction, outcome, typeId, schemaAction,
                eventOutcome, reason, records, seen, fellShort, shortfalls, examples);
    }

    private static ReviewedRecord record(final RecordOutcome outcome,
                                         final String output,
                                         final String skipReason,
                                         final String problem) {
        return new ReviewedRecord(1, "x", true, output, outcome, null, skipReason, problem, List.of(), null);
    }
}
