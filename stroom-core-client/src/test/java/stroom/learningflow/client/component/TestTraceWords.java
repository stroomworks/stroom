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
import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewLeaf;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingPreviewRecord.Outcome;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TestTraceWords {

    private static final String SUCCESS = MappingKeys.slot(null, "EventDetail/Authenticate/Outcome/Success");
    private static final MappingPreviewRecord RECORD = new MappingPreviewRecord(1, null,
            List.of(new MappingPreviewField("user", "ALICE", null, null)), "<record/>",
            List.of(new MappingPreviewReading(MappingKeys.value("user"), "ALICE", null, null),
                    new MappingPreviewReading(MappingKeys.value("empty"), null, null, null),
                    new MappingPreviewReading(MappingKeys.table("granted"), "true", "GRANTED",
                            MappingKeys.row("granted", "GRANTED")),
                    new MappingPreviewReading(MappingKeys.table("verb"), null, "MAYBE", null)),
            "session", Outcome.EVENT, null, "<Event/>",
            List.of(new MappingPreviewLeaf("EventDetail/Authenticate/Outcome/Success", "true", SUCCESS)), true,
            null, null);

    @Test
    void eachPartIsNamed() {
        assertThat(TraceWords.title(MappingKeys.field("result"))).isEqualTo("Field result");
        assertThat(TraceWords.title(MappingKeys.value("user"))).isEqualTo("Value $user");
        assertThat(TraceWords.title(MappingKeys.table("granted"))).isEqualTo("Table $granted");
        assertThat(TraceWords.title(MappingKeys.row("granted", "GRANTED"))).isEqualTo("Row \"GRANTED\" of $granted");
        assertThat(TraceWords.title(MappingKeys.TIME)).isEqualTo("The record's time");
        assertThat(TraceWords.title(MappingKeys.kind("logon"))).isEqualTo("Kind logon");
        assertThat(TraceWords.title(SUCCESS)).isEqualTo("EventDetail/Authenticate/Outcome/Success");
        assertThat(TraceWords.title(MappingKeys.slot("logon", "EventDetail/Authenticate/Action")))
                .isEqualTo("EventDetail/Authenticate/Action, for kind logon");
    }

    @Test
    void whatAPartReadsAndWhatReadsItIsSaid() {
        assertThat(TraceWords.links(MappingKeys.field("result"), List.of(), List.of(MappingKeys.value("result"))))
                .isEqualTo("A field of the record. Read by $result.");
        assertThat(TraceWords.links(MappingKeys.field("note"), List.of(), List.of()))
                .isEqualTo("A field of the record. Nothing in the mapping reads it, so it isn't in the event.");
        assertThat(TraceWords.links(MappingKeys.row("granted", "GRANTED"), List.of(MappingKeys.table("granted")),
                List.of(SUCCESS)))
                .isEqualTo("In $granted. Read by EventDetail/Authenticate/Outcome/Success.");
        assertThat(TraceWords.links(SUCCESS, List.of(MappingKeys.row("granted", "GRANTED"),
                MappingKeys.row("granted", "DENIED")), List.of()))
                .isEqualTo("Reads row \"GRANTED\" and row \"DENIED\". It is written in the event.");
        assertThat(TraceWords.links(MappingKeys.slot(null, "EventSource/System/Name"), List.of(), List.of()))
                .isEqualTo("Holds a fixed value, read from nothing. It is written in the event.");
        assertThat(TraceWords.links(MappingKeys.value("user"), List.of(MappingKeys.field("user")),
                List.of(MappingKeys.slot(null, "a"), MappingKeys.slot(null, "b"), MappingKeys.slot("k", "c"))))
                .isEqualTo("Reads field user. Read by a, b and c.");
    }

    @Test
    void whatAPartIsOnTheRecordIsSaid() {
        assertThat(TraceWords.onRecord(MappingKeys.field("user"), RECORD)).isEqualTo("On this record: \"ALICE\".");
        assertThat(TraceWords.onRecord(MappingKeys.field("gone"), RECORD)).isEqualTo("This record doesn't have it.");
        assertThat(TraceWords.onRecord(MappingKeys.value("user"), RECORD)).isEqualTo("On this record: \"ALICE\".");
        assertThat(TraceWords.onRecord(MappingKeys.value("empty"), RECORD))
                .isEqualTo("On this record it gives nothing.");
        assertThat(TraceWords.onRecord(MappingKeys.table("granted"), RECORD))
                .isEqualTo("On this record it read \"GRANTED\" and gave \"true\".");
        assertThat(TraceWords.onRecord(MappingKeys.table("verb"), RECORD))
                .isEqualTo("On this record it read \"MAYBE\", which no row matches.");
        assertThat(TraceWords.onRecord(MappingKeys.row("granted", "GRANTED"), RECORD))
                .isEqualTo("This record matched it.");
        assertThat(TraceWords.onRecord(MappingKeys.row("granted", "DENIED"), RECORD))
                .isEqualTo("This record didn't match it.");
        assertThat(TraceWords.onRecord(MappingKeys.kind("session"), RECORD)).isEqualTo("This record is of this kind.");
        assertThat(TraceWords.onRecord(MappingKeys.kind("heartbeat"), RECORD))
                .isEqualTo("This record isn't of this kind.");
        assertThat(TraceWords.onRecord(SUCCESS, RECORD)).isEqualTo("On this record it wrote \"true\".");
        assertThat(TraceWords.onRecord(MappingKeys.slot(null, "x"), RECORD))
                .isEqualTo("It wrote nothing for this record.");
    }

    @Test
    void howManyRecordsUseARowOrKindIsCounted() {
        final Map<String, Integer> uses = Map.of(MappingKeys.row("granted", "GRANTED"), 3,
                MappingKeys.kind("heartbeat"), 1);

        assertThat(TraceWords.uses(MappingKeys.row("granted", "GRANTED"), uses, 5))
                .isEqualTo("Matched by 3 of the stream's 5 records.");
        assertThat(TraceWords.uses(MappingKeys.kind("heartbeat"), uses, 1))
                .isEqualTo("Taken by 1 of the stream's 1 record.");
        assertThat(TraceWords.uses(MappingKeys.row("granted", "DENIED"), uses, 5))
                .isEqualTo("Matched by none of the stream's 5 records.");
        assertThat(TraceWords.uses(MappingKeys.value("user"), uses, 5)).isEmpty();
        assertThat(TraceWords.next(4)).isEqualTo("Show record 4, which uses it");
    }
}
