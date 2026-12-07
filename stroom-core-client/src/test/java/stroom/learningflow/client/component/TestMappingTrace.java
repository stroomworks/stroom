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

import stroom.learningflow.shared.MappingEdge;
import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewLeaf;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingPreviewRecord.Outcome;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingTrace {

    private static final String RESULT = MappingKeys.field("result");
    private static final String ACTION = MappingKeys.field("action");
    private static final String NOTE = MappingKeys.field("note");
    private static final String GRANTED = MappingKeys.row("granted", "GRANTED");
    private static final String DENIED = MappingKeys.row("granted", "DENIED");
    private static final String SUCCESS = MappingKeys.slot(null, "EventDetail/Authenticate/Outcome/Success");
    private static final String TYPE_ID = MappingKeys.slot(null, "EventDetail/TypeId");
    private static final String REASON = MappingKeys.slot("session", "EventDetail/Authenticate/Outcome/Reason");

    /// The fixed-width mapping's links, as the server works them out, with a skipped kind and a kind of its own.
    private static final MappingTrace TRACE = new MappingTrace(List.of(
            edge(RESULT, MappingKeys.value("result")),
            edge(ACTION, MappingKeys.value("action")),
            edge(MappingKeys.value("result"), MappingKeys.table("granted")),
            edge(MappingKeys.table("granted"), GRANTED),
            edge(MappingKeys.table("granted"), DENIED),
            edge(GRANTED, SUCCESS),
            edge(DENIED, SUCCESS),
            edge(MappingKeys.value("action"), TYPE_ID),
            edge(MappingKeys.value("result"), TYPE_ID),
            edge(MappingKeys.value("action"), MappingKeys.kind("heartbeat")),
            edge(MappingKeys.kind("session"), REASON)));

    @Test
    void aFieldLeadsDownToTheSlotsItEndsUpIn() {
        assertThat(TRACE.lineage(RESULT)).containsExactlyInAnyOrder(RESULT, MappingKeys.value("result"),
                MappingKeys.table("granted"), GRANTED, DENIED, SUCCESS, TYPE_ID);
    }

    @Test
    void aRecordsPathKeepsOnlyTheRowAndKindItTook() {
        final MappingPreviewRecord granted = record(GRANTED, "session");

        assertThat(TRACE.lineage(RESULT, granted)).containsExactlyInAnyOrder(RESULT, MappingKeys.value("result"),
                MappingKeys.table("granted"), GRANTED, SUCCESS, TYPE_ID);
        // The action's value decides the heartbeat kind, which this record didn't take
        assertThat(TRACE.lineage(ACTION, granted)).doesNotContain(MappingKeys.kind("heartbeat"));
        assertThat(TRACE.lineage(ACTION, record(GRANTED, "heartbeat"))).contains(MappingKeys.kind("heartbeat"));
    }

    @Test
    void aRowLeadsUpToItsFieldAndDownToItsSlotButNotToItsSiblings() {
        assertThat(TRACE.lineage(GRANTED)).containsExactlyInAnyOrder(GRANTED, MappingKeys.table("granted"),
                MappingKeys.value("result"), RESULT, SUCCESS);
    }

    @Test
    void aSlotLeadsUpOnlyToWhatItReads() {
        // Not across to the other things that read the same value
        assertThat(TRACE.lineage(SUCCESS)).containsExactlyInAnyOrder(SUCCESS, GRANTED, DENIED,
                MappingKeys.table("granted"), MappingKeys.value("result"), RESULT);
        assertThat(TRACE.lineage(REASON)).containsExactlyInAnyOrder(REASON, MappingKeys.kind("session"));
    }

    @Test
    void aFieldReadByNothingIsOnItsOwn() {
        assertThat(TRACE.lineage(NOTE)).containsExactly(NOTE);
        assertThat(TRACE.readers(NOTE)).isEmpty();
        assertThat(TRACE.sources(SUCCESS)).containsExactly(GRANTED, DENIED);
        assertThat(TRACE.readers(MappingKeys.table("granted"))).containsExactly(GRANTED, DENIED);
    }

    @Test
    void aPartIsUsedByARecordThatHoldsMatchesTakesOrWritesIt() {
        final MappingPreviewRecord granted = record(GRANTED, "session");

        assertThat(MappingTrace.usedBy(RESULT, granted)).isTrue();
        assertThat(MappingTrace.usedBy(NOTE, granted)).isFalse();
        assertThat(MappingTrace.usedBy(GRANTED, granted)).isTrue();
        assertThat(MappingTrace.usedBy(DENIED, granted)).isFalse();
        assertThat(MappingTrace.usedBy(MappingKeys.kind("session"), granted)).isTrue();
        assertThat(MappingTrace.usedBy(MappingKeys.kind("heartbeat"), granted)).isFalse();
        assertThat(MappingTrace.usedBy(SUCCESS, granted)).isTrue();
        assertThat(MappingTrace.usedBy(TYPE_ID, granted)).isFalse();
        assertThat(MappingTrace.usedBy(MappingKeys.value("result"), granted)).isTrue();
    }

    private static MappingPreviewRecord record(final String row, final String kind) {
        return new MappingPreviewRecord(1, null,
                List.of(new MappingPreviewField("result", "GRANTED", null, null),
                        new MappingPreviewField("action", "LOGON", null, null)),
                "<record/>",
                List.of(new MappingPreviewReading(MappingKeys.table("granted"), "true", "GRANTED", row)),
                kind, Outcome.EVENT, null, "<Event/>",
                List.of(new MappingPreviewLeaf("EventDetail/Authenticate/Outcome/Success", "true", SUCCESS)),
                true, null, null);
    }

    private static MappingEdge edge(final String from, final String to) {
        return new MappingEdge(from, to);
    }
}
