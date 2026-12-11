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

package stroom.learningflow.stage;

import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.learningflow.shared.ReviewedRecord;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests reading what a record became and grouping a stream's records by it ([RecordMappings]).
class TestRecordMappings {

    private static final String LOGON = event("4624", "<Authenticate><Action>Logon</Action></Authenticate>");
    private static final String FAILED_LOGON = event("4625", """
            <Authenticate><Action>Logon</Action><Outcome><Success>false</Success></Outcome></Authenticate>""");

    @Test
    void anEventIsKnownByItsTypeIdActionAndOutcome() {
        final ReviewedMapping logon = only(record(1, RecordOutcome.EVENT, LOGON));

        assertThat(logon.getTypeId()).isEqualTo("4624");
        assertThat(logon.getSchemaAction()).isEqualTo("Authenticate / Logon");
        assertThat(logon.action()).isEqualTo("Authenticate / Logon");
        assertThat(logon.getEventOutcome())
                .describedAs("an event that says nothing of its outcome succeeded, as the schema means")
                .isEqualTo(RecordMappings.SUCCESS);
    }

    @Test
    void aFailedLogonIsNotALogon() {
        final List<ReviewedMapping> mappings = RecordMappings.group(List.of(
                record(1, RecordOutcome.EVENT, LOGON),
                record(2, RecordOutcome.EVENT, FAILED_LOGON.replace("4625", "4624")))).mappings();

        assertThat(mappings).extracting(ReviewedMapping::getEventOutcome)
                .containsExactly(RecordMappings.SUCCESS, RecordMappings.FAILURE);
    }

    @Test
    void aBranchWithoutAnActionIsKnownByItsType() {
        final ReviewedMapping alert = only(record(1, RecordOutcome.EVENT,
                event("ids-1", "<Alert><Type>Malware</Type></Alert>")));

        assertThat(alert.getSchemaAction()).isEqualTo("Alert / Malware");
    }

    @Test
    void aBranchWithNeitherIsKnownByItsName() {
        final ReviewedMapping created = only(record(1, RecordOutcome.EVENT,
                event("file-1", "<Description>A file</Description><Create><Outcome><Success>true</Success>"
                                + "</Outcome></Create>")));

        assertThat(created.getSchemaAction())
                .describedAs("a Description before the branch isn't the branch")
                .isEqualTo("Create");
        assertThat(created.getEventOutcome()).isEqualTo(RecordMappings.SUCCESS);
    }

    @Test
    void aRecordOfSeveralEventsListsEachInOrder() {
        final String two = "<Events xmlns=\"event-logging:3\">" + inner(LOGON) + inner(event("4672",
                "<Authorise><Action>Modify</Action></Authorise>")) + "</Events>";

        final ReviewedMapping both = only(record(1, RecordOutcome.EVENTS, two));

        assertThat(both.getTypeId()).isEqualTo("4624; 4672");
        assertThat(both.getSchemaAction()).isEqualTo("Authenticate / Logon; Authorise / Modify");
        assertThat(both.getEventOutcome()).isEqualTo("Success; Success");
    }

    @Test
    void skipsAreGroupedByTheirReason() {
        final List<ReviewedMapping> mappings = RecordMappings.group(List.of(
                skipped(1, "a heartbeat"),
                skipped(2, "a header"),
                skipped(3, "a heartbeat"))).mappings();

        assertThat(mappings).extracting(ReviewedMapping::action)
                .containsExactly("Skipped: a heartbeat", "Skipped: a header");
        assertThat(mappings).extracting(ReviewedMapping::getRecords).containsExactly(2, 1);
        assertThat(mappings.get(0).getTypeId()).isNull();
        assertThat(mappings.get(0).getEventOutcome()).isNull();
    }

    @Test
    void recordsThatBecameNothingAreOneMappingWhateverTheirProblem() {
        final List<ReviewedMapping> mappings = RecordMappings.group(List.of(
                nothing(1, "Line 1: no such field"),
                nothing(2, "Line 2: no such field"))).mappings();

        assertThat(mappings).hasSize(1);
        assertThat(mappings.get(0).action()).isEqualTo("Nothing: Line 1: no such field");
    }

    @Test
    void anUnknownIsKnownByItsTypeIdAlone() {
        final ReviewedMapping unknown = only(record(1, RecordOutcome.UNKNOWN,
                event("9999", "<Unknown><Data Name=\"why\" Value=\"unseen\"/></Unknown>")));

        assertThat(unknown.getTypeId()).isEqualTo("9999");
        assertThat(unknown.getSchemaAction()).isNull();
        assertThat(unknown.action()).isEqualTo(RecordOutcome.UNKNOWN.getDisplayValue());
    }

    @Test
    void anEventOfAnotherSchemaIsKnownByItsElement() {
        final ReviewedMapping other = only(record(1, RecordOutcome.EVENT,
                "<records><flow><src>10.0.0.1</src></flow></records>"));

        assertThat(other.getTypeId()).isNull();
        assertThat(other.getSchemaAction()).isEqualTo("flow");
    }

    @Test
    void theExamplesAreThoseTheAiWasNotShownFirst() {
        final List<ReviewedRecord> records = List.of(
                seen(1, true),
                seen(2, true),
                seen(3, false),
                seen(4, true),
                seen(5, false));

        final ReviewedMapping logons = only(records);

        assertThat(logons.getExamples())
                .describedAs("the two it wasn't shown, then the first it was, in stream order")
                .containsExactly(1, 3, 5);
        assertThat(logons.getSeenByAi()).isEqualTo(3);
        assertThat(logons.seen()).isEqualTo(ReviewedMapping.SEEN_SOME);
    }

    @Test
    void whatTheChecksFoundIsCountedAndEachCheckNamedOnce() {
        final ReviewedMapping logons = only(List.of(
                new ReviewedRecord(1, "a", true, LOGON, RecordOutcome.EVENT, 1, null, null,
                        List.of("Conformance", "Times"), null),
                new ReviewedRecord(2, "b", true, LOGON, RecordOutcome.EVENT, 1, null, null,
                        List.of("Times"), null),
                record(3, RecordOutcome.EVENT, LOGON)));

        assertThat(logons.getFellShort()).isEqualTo(2);
        assertThat(logons.getShortfalls()).containsExactly("Conformance", "Times");
        assertThat(logons.checks()).isEqualTo(ReviewedMapping.CHECKS_SHORT);
    }

    @Test
    void eachRecordIsOfItsOwnMappingOnly() {
        final ReviewedRecord logon = record(1, RecordOutcome.EVENT, LOGON);
        final ReviewedRecord failed = record(2, RecordOutcome.EVENT, FAILED_LOGON);

        final RecordMappings.Mapped mapped = RecordMappings.group(List.of(logon, failed));

        final String failedKey = mapped.mappings().get(1).getKey();
        assertThat(mapped.isOf(failed, failedKey)).isTrue();
        assertThat(mapped.isOf(logon, failedKey)).isFalse();
        assertThat(mapped.isOf(logon, null)).isFalse();
        assertThat(RecordMappings.group(List.of(logon, failed)).mappings().get(1).getKey())
                .describedAs("the same on every request")
                .isEqualTo(failedKey);
    }

    @Test
    void noRecordsAreNoMappings() {
        assertThat(RecordMappings.group(List.of()).mappings()).isEmpty();
    }

    private static ReviewedMapping only(final ReviewedRecord record) {
        return only(List.of(record));
    }

    private static ReviewedMapping only(final List<ReviewedRecord> records) {
        final List<ReviewedMapping> mappings = RecordMappings.group(records).mappings();
        assertThat(mappings).hasSize(1);
        return mappings.get(0);
    }

    private static ReviewedRecord record(final int number, final RecordOutcome outcome, final String output) {
        return new ReviewedRecord(number, "record " + number, true, output, outcome, 1, null, null, List.of(), null);
    }

    private static ReviewedRecord seen(final int number, final boolean seen) {
        return new ReviewedRecord(number, "record " + number, true, LOGON, RecordOutcome.EVENT, 1, null, null,
                List.of(), seen);
    }

    private static ReviewedRecord skipped(final int number, final String reason) {
        return new ReviewedRecord(number, "record " + number, true, "<Events/>", RecordOutcome.SKIPPED, 0, reason,
                null, List.of(), null);
    }

    private static ReviewedRecord nothing(final int number, final String problem) {
        return new ReviewedRecord(number, "record " + number, true, null, RecordOutcome.NOTHING, 0, null, problem,
                List.of(), null);
    }

    // One event in an Events document
    private static String event(final String typeId, final String branch) {
        return "<Events xmlns=\"event-logging:3\"><Event><EventTime><TimeCreated>2026-01-01T00:00:00.000Z"
               + "</TimeCreated></EventTime><EventDetail><TypeId>" + typeId + "</TypeId>" + branch
               + "</EventDetail></Event></Events>";
    }

    // The Event of an Events document holding one
    private static String inner(final String events) {
        return events.substring(events.indexOf("<Event>"), events.indexOf("</Events>"));
    }
}
