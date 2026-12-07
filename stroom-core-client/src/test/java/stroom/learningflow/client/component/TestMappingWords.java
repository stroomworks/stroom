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

import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingPreviewRecord.Outcome;
import stroom.learningflow.shared.MappingSlotView;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingWords {

    @Test
    void aRecordsFieldsLineUp() {
        assertThat(MappingWords.fieldLines(List.of(
                new MappingPreviewField("time", "20260921091500", 0, 14),
                new MappingPreviewField("terminal", "TSO01", null, null),
                new MappingPreviewField("empty", null, null, null))))
                .containsExactly(
                        "time      20260921091500",
                        "terminal  TSO01",
                        "empty     ");
        assertThat(MappingWords.fieldLines(List.of())).isEmpty();
        // A name too long to pad is still followed by two spaces
        final String longName = "EventData/Data[@Name='WorkstationName']";
        assertThat(MappingWords.fieldLines(List.of(
                new MappingPreviewField(longName, "WS01", null, null),
                new MappingPreviewField("System/EventID", "4624", null, null))))
                .containsExactly(
                        longName + "  WS01",
                        "System/EventID" + " ".repeat(MappingWords.MOST_PADDING - 14 + 2) + "4624");
    }

    @Test
    void whatARecordBecameIsSaidInWords() {
        assertThat(MappingWords.outcome(record(Outcome.EVENT, null))).isEqualTo("Became an event.");
        assertThat(MappingWords.outcome(record(Outcome.SKIPPED, "kind heartbeat: Heartbeats are not events")))
                .isEqualTo("Skipped, as its kind says: Heartbeats are not events.");
        assertThat(MappingWords.outcome(record(Outcome.HELD, "table granted has no row for \"MAYBE\"")))
                .isEqualTo("Held for relearning, because table granted has no row for \"MAYBE\".");
        assertThat(MappingWords.outcome(record(Outcome.HELD, null)))
                .isEqualTo("Held for relearning, because it says nothing more.");
        assertThat(MappingWords.outcome(null)).isEmpty();
    }

    @Test
    void theRecordShownIsPlacedAmongThoseShownAndInTheStream() {
        assertThat(MappingWords.position(1, 5, 5, 2)).isEqualTo("Record 2 of 5");
        assertThat(MappingWords.position(1, 200, 1000, 40))
                .isEqualTo("Record 2 of 200 shown (number 40 of 1,000 in the stream)");
    }

    @Test
    void aSuggestedRecordSaysWhatItTriesAndWhatItWasCopiedFrom() {
        final MappingPreviewRecord suggested = copy("granted: not in the sample", List.of("result"));

        assertThat(MappingWords.chipText(suggested)).isEqualTo("granted: not in the sample");
        assertThat(MappingWords.chip(suggested)).isEqualTo(
                "Suggested, granted: not in the sample (record 1 with result changed): held for relearning");
        assertThat(MappingWords.suggested(suggested)).isEqualTo("Suggested record: granted: not in the sample");
        assertThat(MappingWords.copied(suggested))
                .isEqualTo("Not a record of the stream: record 1 with result changed to try it.");
    }

    @Test
    void aRecordWithValuesChangedSaysWhichAndARecordOfTheStreamSaysNothing() {
        assertThat(MappingWords.copied(copy(null, List.of("result", "user", "terminal"))))
                .isEqualTo("Not a record of the stream: record 1 with result, user and terminal changed to try it.");
        assertThat(MappingWords.copied(record(Outcome.EVENT, null))).isNull();
        assertThat(MappingWords.copied(null)).isNull();
        assertThat(MappingWords.chipText(record(Outcome.EVENT, null))).isEqualTo("1");
    }

    @Test
    void readingsAndSlotsAreWrittenAsCode() {
        assertThat(MappingWords.reading(new MappingPreviewReading("value:user", "ALICE", null, null)))
                .isEqualTo("→ \"ALICE\"");
        assertThat(MappingWords.reading(new MappingPreviewReading("table:granted", null, "MAYBE", null)))
                .isEqualTo("→ nothing");
        assertThat(MappingWords.reading(null)).isNull();
        assertThat(MappingWords.slot(MappingSlotView.of("EventSource/User/Id", "$user")))
                .isEqualTo("EventSource/User/Id = $user");
        assertThat(MappingWords.slot(MappingSlotView.remaining("EventDetail/Unknown", "data")))
                .isEqualTo("EventDetail/Unknown = the fields nothing else reads, from data");
    }

    private static MappingPreviewRecord copy(final String suggestion, final List<String> changed) {
        return new MappingPreviewRecord(1, null, List.of(), "<record/>", List.of(), null, Outcome.HELD,
                "table granted has no row for \"UNSEEN_CODE\"", "<Unexpected/>", List.of(), true, suggestion,
                changed);
    }

    private static MappingPreviewRecord record(final Outcome outcome, final String reason) {
        return new MappingPreviewRecord(1, null, List.of(), "<record/>", List.of(), null, outcome, reason,
                "<Event/>", List.of(), true, null, null);
    }
}
