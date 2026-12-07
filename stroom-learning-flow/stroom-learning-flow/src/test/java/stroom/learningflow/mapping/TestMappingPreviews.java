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

package stroom.learningflow.mapping;

import stroom.learningflow.extraction.DataSplitterStep;
import stroom.learningflow.extraction.RecordSplit;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.learning.StepRunner;
import stroom.learningflow.scenario.Scenarios;
import stroom.learningflow.scoring.Attempted;
import stroom.learningflow.shared.MappingEdge;
import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.shared.MappingPreview;
import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewLeaf;
import stroom.learningflow.shared.MappingPreviewReading;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingPreviewRecord.Outcome;
import stroom.learningflow.shared.MappingTried;
import stroom.learningflow.shared.MappingTryRequest;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;
import stroom.learningflow.transformation.XsltStep;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingPreviews {

    private static final StreamFacts FACTS = new StreamFacts(1L, "F", "Raw Events",
            Instant.parse("2026-09-21T12:00:00Z").toEpochMilli(), Map.of("System", "Mainframe"));
    private static final String SUCCESS = "EventDetail/Authenticate/Outcome/Success";
    private static final Pattern RECORD = Pattern.compile("<record>.*?</record>");

    /// The fixed-width mapping, with a kind whose records are skipped and one that adds a slot of its own.
    private static final String WITH_KINDS = TestMappingCompiler.FIXED_WIDTH.strip()
            .substring(0, TestMappingCompiler.FIXED_WIDTH.strip().length() - 1) + """
            ,
              "kinds": [
                { "name": "heartbeat", "when": "$action = 'PING'", "skip": "Heartbeats are not events" },
                {
                  "name": "session",
                  "when": "true()",
                  "event": { "EventDetail/Authenticate/Outcome/Reason": "'Other'" }
                }
              ]
            }
            """;
    /// The same, with no kind that every record matches.
    private static final String WITH_UNMATCHED_KINDS = WITH_KINDS.replace("\"when\": \"true()\"",
            "\"when\": \"$action = ('LOGON', 'LOGOFF')\"");

    @Test
    void eachRecordIsLinkedToTheSlotsThatWroteItsEvent() {
        final MappingPreview preview = preview(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);

        assertThat(preview.getRefusal()).isNull();
        assertThat(preview.getTotal()).isEqualTo(5);
        assertThat(preview.getRecords()).hasSize(5)
                .allSatisfy(record -> {
                    assertThat(record.getOutcome()).isEqualTo(Outcome.EVENT);
                    assertThat(record.isExplained()).isTrue();
                    assertThat(record.getLeaves()).allSatisfy(leaf -> assertThat(leaf.getSlot()).isNotNull());
                });
        final MappingPreviewRecord first = preview.getRecords().getFirst();
        assertThat(first.getNumber()).isEqualTo(1);
        assertThat(first.getKind()).isNull();
        assertThat(first.getLeaves()).contains(
                new MappingPreviewLeaf("EventTime/TimeCreated", "2026-09-21T09:15:00.000Z", MappingKeys.TIME),
                new MappingPreviewLeaf("EventDetail/Authenticate/Action", "Logon",
                        MappingKeys.slot(null, "EventDetail/Authenticate/Action")),
                new MappingPreviewLeaf(SUCCESS, "true", MappingKeys.slot(null, SUCCESS)),
                new MappingPreviewLeaf("EventSource/System/Name", "Mainframe",
                        MappingKeys.slot(null, "EventSource/System/Name")));
        assertThat(first.getReadings()).contains(
                new MappingPreviewReading(MappingKeys.value("user"), "ALICE", null, null),
                new MappingPreviewReading(MappingKeys.table("granted"), "true", "GRANTED",
                        MappingKeys.row("granted", "GRANTED")),
                new MappingPreviewReading(MappingKeys.TIME, "20260921091500", null, null));
        assertThat(first.getFields()).extracting(MappingPreviewField::getName)
                .containsExactly("time", "user", "terminal", "action", "result", "reason");
        assertThat(first.getParsed())
                .describedAs("the record with its ancestors, as the stylesheet is given it")
                .startsWith("<records").contains("xmlns=\"records:2\"").contains("ALICE")
                .doesNotContain("CAROL");
        assertThat(first.getSuggestion()).isNull();
        assertThat(first.getChanged()).isEmpty();
        assertThat(first.getOutput()).contains("<Action>Logon</Action>");
        assertThat(preview.getView().getTables()).hasSize(2);
        assertThat(preview.getEdges()).contains(
                new MappingEdge(MappingKeys.field("result"), MappingKeys.value("result")),
                new MappingEdge(MappingKeys.row("granted", "DENIED"), MappingKeys.slot(null, SUCCESS)));
    }

    @Test
    void eachRowIsCountedOverEveryRecord() {
        final MappingPreview preview = preview(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);

        assertThat(preview.getUses()).containsExactlyInAnyOrderEntriesOf(Map.of(
                MappingKeys.row("authAction", "LOGON"), 3,
                MappingKeys.row("authAction", "LOGOFF"), 2,
                MappingKeys.row("granted", "GRANTED"), 3,
                MappingKeys.row("granted", "DENIED"), 2));
    }

    @Test
    void aRecordIsMarkedWhereItIsFoundAsReceived() {
        final List<String> lines = List.of(
                "20260921091500 ALICE TSO01 LOGON GRANTED PASSWORD OK",
                "20260921091618 CAROL CICS1 LOGON DENIED BAD PASSWORD",
                "20260921091744 ERIN TSO01 LOGOFF GRANTED NORMAL END",
                "20260921091800 FRANK TSO02 LOGOFF GRANTED NORMAL END",
                "20260921091900 GRACE CICS1 LOGON DENIED BAD PASSWORD");

        final MappingPreview preview = preview(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS,
                String.join("\n", lines) + "\n");

        final MappingPreviewRecord second = preview.getRecords().get(1);
        assertThat(second.getRaw()).isEqualTo(lines.get(1));
        final MappingPreviewField user = second.getFields().get(1);
        assertThat(second.getRaw().substring(user.getStart(), user.getEnd())).isEqualTo("CAROL");
        // The third and fourth records hold the same values in places; each is found on its own line
        assertThat(preview.getRecords().get(3).getRaw()).isEqualTo(lines.get(3));
        assertThat(preview.getRecords().get(4).getRaw()).isEqualTo(lines.get(4));
    }

    @Test
    void aCodeNoRowMatchesHoldsTheRecord() {
        final List<String> records = new ArrayList<>(TestMappingCompiler.RECORDS);
        records.add(TestMappingCompiler.fixedWidth("20260921092000", "HEIDI", "TSO01", "LOGON", "MAYBE", "?"));

        final MappingPreviewRecord held = preview(TestMappingCompiler.FIXED_WIDTH, records).getRecords().getLast();

        assertThat(held.getOutcome()).isEqualTo(Outcome.HELD);
        assertThat(held.getReason()).contains("granted").contains("MAYBE");
        assertThat(held.getLeaves()).isEmpty();
        assertThat(held.isExplained()).isTrue();
        assertThat(held.getReadings()).contains(
                new MappingPreviewReading(MappingKeys.table("granted"), null, "MAYBE", null));
    }

    @Test
    void aKindsRecordsAreSkippedOrGetTheKindsOwnSlots() {
        final List<String> records = new ArrayList<>(TestMappingCompiler.RECORDS);
        records.add(TestMappingCompiler.fixedWidth("20260921092000", "SYSTEM", "TSO01", "PING", "GRANTED", "-"));

        final MappingPreview preview = preview(WITH_KINDS, records);

        final MappingPreviewRecord session = preview.getRecords().getFirst();
        assertThat(session.getKind()).isEqualTo("session");
        assertThat(session.getLeaves()).contains(new MappingPreviewLeaf("EventDetail/Authenticate/Outcome/Reason",
                "Other", MappingKeys.slot("session", "EventDetail/Authenticate/Outcome/Reason")));
        assertThat(session.isExplained()).isTrue();
        final MappingPreviewRecord heartbeat = preview.getRecords().getLast();
        assertThat(heartbeat.getKind()).isEqualTo("heartbeat");
        assertThat(heartbeat.getOutcome()).isEqualTo(Outcome.SKIPPED);
        assertThat(heartbeat.getReason()).contains("Heartbeats are not events");
        assertThat(heartbeat.isExplained()).isTrue();
        assertThat(preview.getUses())
                .containsEntry(MappingKeys.kind("session"), 5)
                .containsEntry(MappingKeys.kind("heartbeat"), 1);
    }

    @Test
    void theWindowsRecordsTakeTheirKindsAndATableChosenSlot() {
        final String xml = Scenarios.resource("windows-security.xml");
        final String json = ComparisonHarness.resource("windows-security.mapping.json");
        final Mapping mapping = MappingValidator.settled(TestMappingCompiler.mapping(json),
                RecordSplit.split(xml, 1), null);
        final String stylesheet = EmbeddedMapping.embed(
                MappingCompiler.compile(mapping, MappingFixtures.eventLogging()), json);

        final MappingPreview preview = MappingPreviews.of(null, xml, stylesheet, run(stylesheet, xml), null);

        assertThat(preview.getRefusal()).isNull();
        assertThat(preview.getRecords()).extracting(MappingPreviewRecord::getKind).contains("logon", "process");
        assertThat(preview.getRecords()).allSatisfy(record -> assertThat(record.isExplained())
                .describedAs("record %s", record.getNumber())
                .isTrue());
        final MappingPreviewRecord logon = preview.getRecords().getFirst();
        assertThat(logon.getLeaves()).contains(new MappingPreviewLeaf("EventDetail/Authenticate/LogonType",
                "Interactive", MappingKeys.slot("logon", "EventDetail/Authenticate/LogonType")));
        assertThat(logon.getFields()).extracting(MappingPreviewField::getName)
                .contains("System/EventID", "EventData/Data[@Name='TargetUserName']");
        assertThat(logon.getRaw()).isNull();
    }

    @Test
    void whatTheMappingCantExplainIsShownWithoutLinks() {
        final String parsed = parsed(TestMappingCompiler.RECORDS);
        final String stylesheet = stylesheet(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);
        // As if the stylesheet had written another action for the first record than the mapping says
        final String output = run(stylesheet, parsed).replaceFirst("<Action>Logon</Action>",
                "<Action>Logoff</Action>");

        final MappingPreview preview = MappingPreviews.of(null, parsed, stylesheet, output, null);

        assertThat(preview.getRecords().get(0).isExplained()).isFalse();
        assertThat(preview.getRecords().get(1).isExplained()).isTrue();
    }

    @Test
    void outputWrittenAsOneDocumentPerRecordIsMatchedToo() {
        final String stylesheet = stylesheet(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);
        final StringBuilder output = new StringBuilder();
        TestMappingCompiler.RECORDS.forEach(record -> output.append(run(stylesheet, record)));

        final MappingPreview preview = MappingPreviews.of(null, parsed(TestMappingCompiler.RECORDS), stylesheet,
                output.toString(), null);

        assertThat(preview.getRefusal()).isNull();
        assertThat(preview.getRecords()).hasSize(5).allSatisfy(record -> assertThat(record.isExplained()).isTrue());
    }

    @Test
    void theLimitKeepsTheFirstOfEachKindAndEveryHeldRecord() {
        final List<String> records = new ArrayList<>();
        for (int i = 0; i < MappingPreviews.MAX_PREVIEW_RECORDS + 50; i++) {
            records.add(TestMappingCompiler.RECORDS.get(i % TestMappingCompiler.RECORDS.size()));
        }
        records.add(TestMappingCompiler.fixedWidth("20260921092000", "SYSTEM", "TSO01", "PING", "GRANTED", "-"));
        records.add(TestMappingCompiler.fixedWidth("20260921092000", "HEIDI", "TSO01", "LOGON", "MAYBE", "?"));
        records.add(TestMappingCompiler.fixedWidth("20260921092000", "IVAN", "TSO01", "LOGON", "MAYBE", "?"));

        final MappingPreview preview = preview(WITH_KINDS, records);

        assertThat(preview.getTotal()).isEqualTo(records.size());
        assertThat(preview.getRecords()).hasSize(MappingPreviews.MAX_PREVIEW_RECORDS);
        assertThat(preview.getRecords()).extracting(MappingPreviewRecord::getNumber).isSorted();
        assertThat(preview.getRecords()).filteredOn(record -> record.getOutcome() == Outcome.SKIPPED).hasSize(1);
        assertThat(preview.getRecords()).filteredOn(record -> record.getOutcome() == Outcome.HELD).hasSize(2);
        assertThat(preview.getUses()).containsEntry(MappingKeys.kind("session"), records.size() - 1);
    }

    @Test
    void aTranslationWithoutAMappingIsRefused() {
        final String stylesheet = stylesheet(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);
        final String plain = MappingCompiler.compile(MappingValidator.settled(TestMappingCompiler.mapping(),
                TestMappingCompiler.RECORDS, null), MappingFixtures.eventLogging());
        final String parsed = parsed(TestMappingCompiler.RECORDS);

        assertThat(MappingPreviews.of(null, parsed, plain, run(plain, parsed), null).getRefusal())
                .contains("learned as a stylesheet");
        assertThat(MappingPreviews.of(null, "<records xmlns=\"records:2\"/>", stylesheet,
                run(stylesheet, "<records xmlns=\"records:2\"/>"), null).getRefusal())
                .contains("read no records");
        assertThat(MappingPreviews.of(null, parsed, stylesheet, "<Events/>", null).getRefusal())
                .contains("0 result(s) for 5 record(s)");
        assertThat(MappingPreviews.of(null, parsed, EmbeddedMapping.embed(plain, "{}"), run(stylesheet, parsed), null)
                .getRefusal())
                .contains("can't be read");
    }

    @Test
    void aRunThatWroteNothingIsRefused() {
        final Attempted parser = new Attempted(DataSplitterStep.ELEMENT_TYPE, true, "raw",
                new StepResult(null, List.of()), null, null);

        assertThat(MappingPreviews.of(List.of(parser), "<xsl:stylesheet/>", null).getRefusal())
                .contains("wrote nothing");
    }

    @Test
    void aRunIsReadFromItsParserAndTransformSteps() {
        final String parsed = parsed(TestMappingCompiler.RECORDS);
        final String stylesheet = stylesheet(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);
        final String raw = "20260921091500 ALICE TSO01 LOGON GRANTED PASSWORD OK\n";
        final List<Attempted> steps = List.of(
                new Attempted(DataSplitterStep.ELEMENT_TYPE, true, raw, new StepResult(parsed, List.of()), null,
                        null),
                new Attempted(XsltStep.ELEMENT_TYPE, false, parsed,
                        new StepResult(run(stylesheet, parsed), List.of()), null, null));

        final MappingPreview preview = MappingPreviews.of(steps, stylesheet, null);

        assertThat(preview.getRecords().getFirst().getRaw()).isEqualTo(raw.strip());
    }

    @Test
    void eachTableIsGivenARecordHoldingACodeItHasNoRowFor() {
        final String stylesheet = stylesheet(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);
        final String parsed = parsed(TestMappingCompiler.RECORDS);

        final MappingPreview preview = MappingPreviews.of(null, parsed, stylesheet, run(stylesheet, parsed),
                transform(stylesheet));

        assertThat(preview.getTotal()).isEqualTo(5);
        assertThat(preview.getRecords()).hasSize(7);
        final List<MappingPreviewRecord> suggested = preview.getRecords().subList(5, 7);
        assertThat(suggested).extracting(MappingPreviewRecord::getSuggestion)
                .containsExactly("authAction: not in the sample", "granted: not in the sample");
        assertThat(suggested).extracting(MappingPreviewRecord::getChanged)
                .containsExactly(List.of("action"), List.of("result"));
        final MappingPreviewRecord granted = suggested.get(1);
        assertThat(granted.getNumber()).describedAs("copied from the first record").isEqualTo(1);
        assertThat(granted.getRaw()).isNull();
        assertThat(granted.getOutcome()).isEqualTo(Outcome.HELD);
        assertThat(granted.getReason()).contains("granted").contains(MappingPreviews.UNSEEN);
        assertThat(granted.isExplained()).isTrue();
        assertThat(granted.getFields()).contains(new MappingPreviewField("result", MappingPreviews.UNSEEN, null,
                null));
        assertThat(granted.getReadings()).contains(new MappingPreviewReading(MappingKeys.table("granted"), null,
                MappingPreviews.UNSEEN, null));
        assertThat(preview.getUses())
                .describedAs("counted over the stream's records only")
                .containsEntry(MappingKeys.row("granted", "GRANTED"), 3);
    }

    @Test
    void aRecordNoKindMatchesIsSuggestedWhereSomeRecordsMatchNoKind() {
        final String stylesheet = stylesheet(WITH_UNMATCHED_KINDS, TestMappingCompiler.RECORDS);
        final String parsed = parsed(TestMappingCompiler.RECORDS);

        final MappingPreview preview = MappingPreviews.of(null, parsed, stylesheet, run(stylesheet, parsed),
                transform(stylesheet));

        final MappingPreviewRecord unmatched = preview.getRecords().getLast();
        assertThat(unmatched.getSuggestion()).isEqualTo("kind: none matches");
        assertThat(unmatched.getChanged()).containsExactly("action");
        assertThat(unmatched.getKind()).isNull();
        assertThat(unmatched.getOutcome()).isEqualTo(Outcome.HELD);
        assertThat(preview.getRecords()).extracting(MappingPreviewRecord::getSuggestion)
                .describedAs("the only field the action table reads also decides the kind, so it has no suggestion")
                .doesNotContain("authAction: not in the sample");
    }

    @Test
    void noRecordNoKindMatchesIsSuggestedWhereEveryRecordMatchesAKind() {
        final String stylesheet = stylesheet(WITH_KINDS, TestMappingCompiler.RECORDS);
        final String parsed = parsed(TestMappingCompiler.RECORDS);

        final MappingPreview preview = MappingPreviews.of(null, parsed, stylesheet, run(stylesheet, parsed),
                transform(stylesheet));

        assertThat(preview.getRecords()).extracting(MappingPreviewRecord::getSuggestion)
                .doesNotContain("kind: none matches");
    }

    @Test
    void aRecordWithAValueChangedIsRunAsTheStreamsRecordsAre() {
        final String stylesheet = stylesheet(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);
        final MappingPreviewRecord first = preview(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS)
                .getRecords().getFirst();

        final MappingTried held = MappingPreviews.tried(stylesheet, new MappingTryRequest(1, first.getParsed(),
                        List.of(field("result", "MAYBE"), field("user", "ALICE"))),
                transform(stylesheet));

        assertThat(held.getRefusal()).isNull();
        final MappingPreviewRecord record = held.getRecord();
        assertThat(record.getNumber()).isEqualTo(1);
        assertThat(record.getOutcome()).isEqualTo(Outcome.HELD);
        assertThat(record.getReason()).contains("granted").contains("MAYBE");
        assertThat(record.getChanged()).describedAs("the user is as it was").containsExactly("result");
        assertThat(record.isExplained()).isTrue();
        assertThat(record.getRaw()).isNull();

        // And back to a code the table has a row for
        final MappingTried event = MappingPreviews.tried(stylesheet, new MappingTryRequest(1, record.getParsed(),
                List.of(field("result", "DENIED"))), transform(stylesheet));

        assertThat(event.getRecord().getOutcome()).isEqualTo(Outcome.EVENT);
        assertThat(event.getRecord().getLeaves()).contains(new MappingPreviewLeaf(SUCCESS, "false",
                MappingKeys.slot(null, SUCCESS)));
        assertThat(event.getRecord().isExplained()).isTrue();
    }

    @Test
    void aRecordThatCantBeTriedIsRefusedWithTheReason() {
        final String stylesheet = stylesheet(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);
        final String one = preview(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS).getRecords()
                .getFirst().getParsed();

        assertThat(tried(stylesheet, one, field("colour", "red")))
                .contains("no field called colour");
        assertThat(tried(stylesheet, parsed(TestMappingCompiler.RECORDS), field("result", "MAYBE")))
                .contains("can't be read as one record");
        assertThat(tried(stylesheet, null, field("result", "MAYBE")))
                .contains("No record was sent");
        assertThat(tried(stylesheet, "<records xmlns=\"records:2\">" + "x".repeat(MappingPreviews.MOST_TRIED_LENGTH)
                                     + "</records>", field("result", "MAYBE")))
                .contains("too long");
        assertThat(tried("<xsl:stylesheet version=\"2.0\"/>", one, field("result", "MAYBE")))
                .contains("learned as a stylesheet");
    }

    private static String tried(final String stylesheet, final String parsed, final MappingPreviewField field) {
        return MappingPreviews.tried(stylesheet, new MappingTryRequest(1, parsed, List.of(field)),
                transform(stylesheet)).getRefusal();
    }

    private static MappingPreviewField field(final String name, final String value) {
        return new MappingPreviewField(name, value, null, null);
    }

    private static StepRunner.Prepared transform(final String stylesheet) {
        return new StandInXsltStep(FACTS).prepare(stylesheet);
    }

    private static MappingPreview preview(final String json, final List<String> records) {
        return preview(json, records, null);
    }

    private static MappingPreview preview(final String json, final List<String> records, final String raw) {
        final String stylesheet = stylesheet(json, records);
        final String parsed = parsed(records);
        return MappingPreviews.of(raw, parsed, stylesheet, run(stylesheet, parsed), null);
    }

    private static String stylesheet(final String json, final List<String> sample) {
        final Mapping mapping = MappingValidator.settled(TestMappingCompiler.mapping(json), sample, null);
        return EmbeddedMapping.embed(MappingCompiler.compile(mapping, MappingFixtures.eventLogging()), json);
    }

    /// The records, one after another in one document, as a parser would write them.
    private static String parsed(final List<String> records) {
        final StringBuilder parsed = new StringBuilder("<records xmlns=\"records:2\">");
        for (final String record : records) {
            RECORD.matcher(record).results().forEach(found -> parsed.append(found.group()));
        }
        return parsed.append("</records>").toString();
    }

    private static String run(final String stylesheet, final String input) {
        final StepResult result = new StandInXsltStep(FACTS).run(stylesheet, input);
        assertThat(result.diagnostics()).isEmpty();
        return result.output();
    }
}
