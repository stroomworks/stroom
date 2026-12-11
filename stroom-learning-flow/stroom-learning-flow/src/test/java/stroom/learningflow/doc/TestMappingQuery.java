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

package stroom.learningflow.doc;

import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.util.shared.CriteriaFieldSort;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests filtering and sorting the mappings a person reviewing a translation is shown ([MappingQuery]).
class TestMappingQuery {

    /// Seen in full, passed, the most records.
    private static final ReviewedMapping LOGON = mapping("logon", RecordOutcome.EVENT, "4624",
            "Authenticate / Logon", "Success", null, 140, 140, 0);
    /// Seen by none: the fault a person is there to find.
    private static final ReviewedMapping LOGOFF = mapping("logoff", RecordOutcome.EVENT, "4625",
            "Authenticate / Logoff", "Success", null, 31, 0, 0);
    /// Seen in part, and fell short.
    private static final ReviewedMapping PROCESS = mapping("process", RecordOutcome.EVENT, "10",
            "Process / Create", "Failure", null, 22, 3, 2);
    /// A skip, seen in part.
    private static final ReviewedMapping HEARTBEAT = mapping("heartbeat", RecordOutcome.SKIPPED, null, null, null,
            "heartbeat", 15, 2, 0);
    private static final List<ReviewedMapping> ALL = List.of(LOGON, LOGOFF, PROCESS, HEARTBEAT);

    @Test
    void withNoSortTheRiskiestComeFirst() {
        assertThat(keys(MappingQuery.query(ALL, null, List.of())))
                .describedAs("none seen first, then fell short, then the largest")
                .containsExactly("logoff", "process", "logon", "heartbeat");
    }

    @Test
    void aBareWordMatchesTheTypeIdOrTheAction() {
        assertThat(keys(MappingQuery.query(ALL, "4625", List.of()))).containsExactly("logoff");
        assertThat(keys(MappingQuery.query(ALL, "process", List.of()))).containsExactly("process");
    }

    @Test
    void eachFieldMayBeAskedForByName() {
        assertThat(keys(MappingQuery.query(ALL, "action:logoff", List.of()))).containsExactly("logoff");
        assertThat(keys(MappingQuery.query(ALL, "action:skipped", List.of())))
                .describedAs("a skip's action says it was skipped, and why")
                .containsExactly("heartbeat");
        assertThat(keys(MappingQuery.query(ALL, "type:4624", List.of()))).containsExactly("logon");
        assertThat(keys(MappingQuery.query(ALL, "outcome:failure", List.of()))).containsExactly("process");
        assertThat(keys(MappingQuery.query(ALL, "seen:no", List.of()))).containsExactly("logoff");
        assertThat(keys(MappingQuery.query(ALL, "seen:some", List.of()))).containsExactly("process", "heartbeat");
        assertThat(keys(MappingQuery.query(ALL, "checks:fell", List.of()))).containsExactly("process");
    }

    @Test
    void termsAreCombined() {
        assertThat(keys(MappingQuery.query(ALL, "action:authenticate seen:no", List.of())))
                .containsExactly("logoff");
    }

    @Test
    void aFilterMatchingNothingListsNothing() {
        final MappingQuery.Result result = MappingQuery.query(ALL, "action:print", List.of());

        assertThat(result.mappings()).isEmpty();
        assertThat(result.filterError()).isNull();
    }

    @Test
    void aFilterThatCannotBeReadSaysWhy() {
        final MappingQuery.Result result = MappingQuery.query(ALL, "logon and", List.of());

        assertThat(result.mappings()).isEmpty();
        assertThat(result.filterError()).isNotBlank();
    }

    @Test
    void eachColumnSorts() {
        assertThat(keys(MappingQuery.query(ALL, null, sort(ReviewedMapping.FIELD_RECORDS, false))))
                .containsExactly("heartbeat", "process", "logoff", "logon");
        assertThat(keys(MappingQuery.query(ALL, null, sort(ReviewedMapping.FIELD_RECORDS, true))))
                .containsExactly("logon", "logoff", "process", "heartbeat");
        assertThat(keys(MappingQuery.query(ALL, null, sort(ReviewedMapping.FIELD_ACTION, false))))
                .containsExactly("logoff", "logon", "process", "heartbeat");
        assertThat(keys(MappingQuery.query(ALL, null, sort(ReviewedMapping.FIELD_SEEN, false))))
                .containsExactly("logoff", "heartbeat", "process", "logon");
        assertThat(keys(MappingQuery.query(ALL, null, sort(ReviewedMapping.FIELD_CHECKS, true))))
                .describedAs("those that fell short first, then the riskiest among those that tie")
                .containsExactly("process", "logoff", "logon", "heartbeat");
        assertThat(keys(MappingQuery.query(ALL, null, sort(ReviewedMapping.FIELD_OUTCOME, false))))
                .describedAs("a mapping with no outcome last")
                .containsExactly("process", "logoff", "logon", "heartbeat");
    }

    @Test
    void typeIdsThatAreNumbersSortAsNumbers() {
        assertThat(keys(MappingQuery.query(ALL, null, sort(ReviewedMapping.FIELD_TYPE_ID, false))))
                .describedAs("10 before 4624, and a mapping with no TypeId last")
                .containsExactly("process", "logon", "logoff", "heartbeat");
    }

    @Test
    void anUnknownSortFieldIsIgnored() {
        assertThat(keys(MappingQuery.query(ALL, null, sort("Colour", false))))
                .containsExactly("logoff", "process", "logon", "heartbeat");
    }

    private static List<String> keys(final MappingQuery.Result result) {
        return result.mappings().stream()
                .map(ReviewedMapping::getKey)
                .toList();
    }

    private static List<CriteriaFieldSort> sort(final String field, final boolean desc) {
        return List.of(new CriteriaFieldSort(field, desc, true));
    }

    private static ReviewedMapping mapping(final String key,
                                           final RecordOutcome outcome,
                                           final String typeId,
                                           final String schemaAction,
                                           final String eventOutcome,
                                           final String reason,
                                           final int records,
                                           final int seen,
                                           final int fellShort) {
        return new ReviewedMapping(key, outcome, typeId, schemaAction, eventOutcome, reason, records, seen,
                fellShort, List.of(), List.of());
    }
}
