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

import stroom.learningflow.shared.RecordFilter;
import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.ReviewStream;
import stroom.learningflow.shared.ReviewStreamRole;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedRecord;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class TestReviewWords {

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
    void theSummaryCountsTheRecordsAndSaysWhenOnlyTheStartIsShown() {
        assertThat(ReviewWords.summary(page(1_204, 1_204, true), RecordFilter.ALL)).isEqualTo("1,204 records.");
        assertThat(ReviewWords.summary(page(3, 12, true), RecordFilter.FELL_SHORT))
                .isEqualTo("3 of 12 records shown.");
        assertThat(ReviewWords.summary(page(1, 1, false), RecordFilter.ALL))
                .isEqualTo("1 record. " + ReviewWords.SHORT_OF_THE_END);
    }

    @Test
    void eachRecordSaysWhatItBecame() {
        assertThat(ReviewWords.output(record(RecordOutcome.EVENT, "<Events>\n  <Event/>\n</Events>", null, null)))
                .describedAs("on one line")
                .isEqualTo("<Events><Event/></Events>");
        assertThat(ReviewWords.output(record(RecordOutcome.SKIPPED, null, "a heartbeat", null)))
                .isEqualTo("Skipped: a heartbeat");
        assertThat(ReviewWords.output(record(RecordOutcome.NOTHING, null, null, "Unexpected end of file")))
                .isEqualTo("Nothing: Unexpected end of file");
        assertThat(ReviewWords.checks(record(RecordOutcome.EVENT, "<Events/>", null, null))).isEqualTo("Passed");
        assertThat(ReviewWords.checks(new ReviewedRecord(1, "x", true, "<Events/>", RecordOutcome.EVENT, 1, null,
                null, List.of("Conformance", "Fidelity"), null))).isEqualTo("Fell short: Conformance, Fidelity");
        assertThat(ReviewWords.seen(null)).isEmpty();
        assertThat(ReviewWords.seen(false)).isEqualTo("No");
    }

    @Test
    void everyMarkedRecordIsNamed() {
        assertThat(ReviewWords.marked(List.of())).startsWith("No records marked.");
        assertThat(ReviewWords.marked(List.of(7))).isEqualTo("Record 7 marked as translated wrongly.");
        assertThat(ReviewWords.marked(List.of(12, 3, 7)))
                .describedAs("in order, every one")
                .isEqualTo("Records 3, 7 and 12 marked as translated wrongly.");
        assertThat(ReviewWords.marked(IntStream.rangeClosed(1, 21).boxed().collect(Collectors.toList())))
                .endsWith("Send at most 20 at once.");
    }

    @Test
    void sendingSaysWhatItAsksFor() {
        assertThat(ReviewWords.send(true, 2)).isEqualTo("Send back with 2 records");
        assertThat(ReviewWords.send(false, 1)).isEqualTo("Improve with 1 record");
        assertThat(ReviewWords.send(true, 0)).isEqualTo("Send back with the note");
        assertThat(ReviewWords.confirm(true, List.of(7, 3), true))
                .contains("records 3 and 7 and what it wrote for each, with your note")
                .contains("The draft stays awaiting review until a revision passes its checks")
                .contains("Your note is kept");
        assertThat(ReviewWords.confirm(false, List.of(), true))
                .contains("The AI is given your note")
                .contains("goes on translating until a revision is approved");
    }

    private static RecordReviewPage page(final int shown, final int total, final boolean complete) {
        return new RecordReviewPage(List.of(), "b", List.of(), 1L, List.of(), 0, shown, total, complete, null);
    }

    private static ReviewedRecord record(final RecordOutcome outcome,
                                         final String output,
                                         final String skipReason,
                                         final String problem) {
        return new ReviewedRecord(1, "x", true, output, outcome, null, skipReason, problem, List.of(), null);
    }
}
