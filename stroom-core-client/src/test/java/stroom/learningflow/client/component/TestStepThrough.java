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

import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.shared.MappingKindView;
import stroom.learningflow.shared.MappingPreviewLeaf;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingPreviewRecord.Outcome;
import stroom.learningflow.shared.MappingRowView;
import stroom.learningflow.shared.MappingSlotView;
import stroom.learningflow.shared.MappingTableView;
import stroom.learningflow.shared.MappingTimeView;
import stroom.learningflow.shared.MappingValueView;
import stroom.learningflow.shared.MappingView;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TestStepThrough {

    private static final String ACTION = MappingKeys.slot(null, "EventDetail/Authenticate/Action");
    private static final String SUCCESS = MappingKeys.slot(null, "EventDetail/Authenticate/Outcome/Success");

    private static final MappingView MAPPING = new MappingView(MappingView.InputKind.RECORDS, "records:2", "record",
            List.of(new MappingValueView("user", "data[@name='user']/@value"),
                    new MappingValueView("result", "data[@name='result']/@value")),
            List.of(new MappingTableView("granted", "$result", null, List.of(
                    new MappingRowView("GRANTED", "true"), new MappingRowView("DENIED", "false")))),
            new MappingTimeView("data[@name='time']/@value", "yyyyMMddHHmmss"),
            List.of(MappingSlotView.of("EventDetail/Authenticate/Action", "'Logon'"),
                    MappingSlotView.of("EventDetail/Authenticate/Outcome/Success", "$granted")),
            List.of(new MappingKindView("heartbeat", "$user = 'SYSTEM'", "Heartbeats are not events", null),
                    new MappingKindView("session", "true()", null, List.of())),
            "{}", false, List.of());

    @Test
    void aRecordThatBecomesAnEventIsWorkedOutInTheStylesheetsOrder() {
        final MappingPreviewRecord record = record("ALICE", "GRANTED", MappingKeys.row("granted", "GRANTED"),
                "true", "session", Outcome.EVENT, null, List.of(
                        new MappingPreviewLeaf("EventDetail/Authenticate/Action", "Logon", ACTION),
                        new MappingPreviewLeaf("EventDetail/Authenticate/Outcome/Success", "true", SUCCESS)));

        final List<StepThrough.Step> steps = StepThrough.of(MAPPING, record);

        assertThat(steps).extracting(StepThrough.Step::words).containsExactly(
                "$user reads \"ALICE\".",
                "$result reads \"GRANTED\".",
                "The time is \"20260921091500\".",
                "It is kind session, the first whose test passes.",
                "$granted looks up \"GRANTED\" and gives \"true\".",
                "It writes EventDetail/Authenticate/Action as \"Logon\".",
                "It writes EventDetail/Authenticate/Outcome/Success as \"true\".",
                "The record became an event.");
        assertThat(steps).extracting(StepThrough.Step::key).containsExactly(
                MappingKeys.value("user"), MappingKeys.value("result"), MappingKeys.TIME,
                MappingKeys.kind("session"), MappingKeys.row("granted", "GRANTED"), ACTION, SUCCESS, null);
        // The event is written a value at a time; before that, nothing of it is written
        assertThat(steps.get(4).written()).isNull();
        assertThat(steps.get(5).written()).containsExactly(ACTION);
        assertThat(steps.get(6).written()).isEqualTo(Set.of(ACTION, SUCCESS));
    }

    @Test
    void aCodeNoRowMatchesHoldsTheRecord() {
        final MappingPreviewRecord record = record("HEIDI", "MAYBE", null, null, "session", Outcome.HELD,
                "table granted has no row for \"MAYBE\"", List.of());

        final List<StepThrough.Step> steps = StepThrough.of(MAPPING, record);

        assertThat(steps.get(4)).isEqualTo(new StepThrough.Step(MappingKeys.table("granted"),
                "$granted looks up \"MAYBE\", and no row matches.", null));
        assertThat(steps.getLast().words())
                .isEqualTo("So the record is held for relearning, because table granted has no row for \"MAYBE\".");
        assertThat(steps).allMatch(step -> step.written() == null);
    }

    @Test
    void aKindsRecordsAreSkipped() {
        final MappingPreviewRecord record = record("SYSTEM", "GRANTED", MappingKeys.row("granted", "GRANTED"), "true",
                "heartbeat", Outcome.SKIPPED, "kind heartbeat: Heartbeats are not events", List.of());

        final List<StepThrough.Step> steps = StepThrough.of(MAPPING, record);

        assertThat(steps.getLast()).isEqualTo(new StepThrough.Step(MappingKeys.kind("heartbeat"),
                "So the record is skipped: Heartbeats are not events.", null));
    }

    @Test
    void aRecordNoKindMatchesSaysSo() {
        final MappingPreviewRecord record = record("X", "GRANTED", MappingKeys.row("granted", "GRANTED"), "true",
                null, Outcome.HELD, "no kind matches the record", List.of());

        assertThat(StepThrough.of(MAPPING, record)).extracting(StepThrough.Step::words)
                .contains("No kind's test passes, so the kind is unexpected.");
    }

    @Test
    void aChipSaysWhatItsRecordBecame() {
        assertThat(MappingWords.chip(record("A", "GRANTED", null, null, "logon", Outcome.EVENT, null, List.of())))
                .isEqualTo("Record 1: an event, of kind logon");
        assertThat(MappingWords.chip(record("A", "MAYBE", null, null, null, Outcome.HELD, "x", List.of())))
                .isEqualTo("Record 1: held for relearning");
    }

    private static MappingPreviewRecord record(final String user,
                                               final String result,
                                               final String row,
                                               final String meaning,
                                               final String kind,
                                               final Outcome outcome,
                                               final String reason,
                                               final List<MappingPreviewLeaf> leaves) {
        return new MappingPreviewRecord(1, null, List.of(), "<record/>", List.of(
                new MappingPreviewReading(MappingKeys.value("user"), user, null, null),
                new MappingPreviewReading(MappingKeys.value("result"), result, null, null),
                new MappingPreviewReading(MappingKeys.table("granted"), meaning, result, row),
                new MappingPreviewReading(MappingKeys.TIME, "20260921091500", null, null)),
                kind, outcome, reason, "<Event/>", leaves, true, null, null);
    }
}
