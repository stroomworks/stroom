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

import stroom.learningflow.extraction.JsonStep;
import stroom.learningflow.extraction.RecordSplit;
import stroom.learningflow.scenario.Scenarios;
import stroom.learningflow.shared.MappingEdge;
import stroom.learningflow.shared.MappingKeys;

import net.sf.saxon.s9api.XdmNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingLineage {

    private static final String SUCCESS = "EventDetail/Authenticate/Outcome/Success";

    @Test
    void aFieldLeadsThroughItsValueAndTableToTheSlot() {
        final MappingLineage lineage = lineage(TestMappingCompiler.FIXED_WIDTH, TestMappingCompiler.RECORDS);

        assertThat(lineage.edges()).contains(
                edge(MappingKeys.field("result"), MappingKeys.value("result")),
                edge(MappingKeys.value("result"), MappingKeys.table("granted")),
                edge(MappingKeys.table("granted"), MappingKeys.row("granted", "GRANTED")),
                edge(MappingKeys.table("granted"), MappingKeys.row("granted", "DENIED")),
                edge(MappingKeys.row("granted", "GRANTED"), MappingKeys.slot(null, SUCCESS)),
                edge(MappingKeys.row("granted", "DENIED"), MappingKeys.slot(null, SUCCESS)),
                edge(MappingKeys.field("time"), MappingKeys.value("time")),
                edge(MappingKeys.value("time"), MappingKeys.TIME),
                edge(MappingKeys.value("user"), MappingKeys.slot(null, "EventSource/User/Id")));
        // The table reads the value, not the field: the field's link is to the value alone
        assertThat(lineage.readers(MappingKeys.field("result"))).containsExactly(MappingKeys.value("result"));
        assertThat(lineage.sources(MappingKeys.slot(null, SUCCESS)))
                .containsExactly(MappingKeys.row("granted", "GRANTED"), MappingKeys.row("granted", "DENIED"));
        assertThat(lineage.fields()).containsExactly("time", "user", "terminal", "action", "result", "reason");
    }

    @Test
    void aValueThatDecidesTheKindLeadsToEveryKindAndItsSlots() {
        final MappingLineage lineage = lineage(ComparisonHarness.resource("windows-security.mapping.json"),
                RecordSplit.split(Scenarios.resource("windows-security.xml"), 1));

        assertThat(lineage.readers(MappingKeys.field("System/EventID"))).containsExactly(MappingKeys.value("id"));
        assertThat(lineage.readers(MappingKeys.value("id"))).containsExactly(
                MappingKeys.kind("logon"),
                MappingKeys.kind("logoff"),
                MappingKeys.kind("process"),
                MappingKeys.slot(null, "EventDetail/TypeId"));
        assertThat(lineage.readers(MappingKeys.kind("logon")))
                .contains(MappingKeys.slot("logon", "EventDetail/Authenticate/Action"),
                        MappingKeys.slot("logon", "EventDetail/Authenticate/LogonType"));
        assertThat(lineage.edges()).contains(
                edge(MappingKeys.field("EventData/Data[@Name='LogonType']"), MappingKeys.table("logonType")),
                edge(MappingKeys.field("EventData/Data[@Name='IpAddress']"),
                        MappingKeys.slot("logon", "EventSource/Client/IPAddress")),
                edge(MappingKeys.field("EventData/Data[@Name='NewProcessName']"),
                        MappingKeys.slot("process", "EventDetail/Process/Command")),
                edge(MappingKeys.field("System/TimeCreated/@SystemTime"), MappingKeys.TIME),
                edge(MappingKeys.field("System/Computer"), MappingKeys.slot(null, "EventSource/Device/Name")),
                edge(MappingKeys.table("logonType"), MappingKeys.row("logonType", "2")),
                edge(MappingKeys.row("logonType", "2"),
                        MappingKeys.slot("logon", "EventDetail/Authenticate/LogonType")));
    }

    @Test
    void aFieldReadByNothingHasNoLinks() {
        final MappingLineage lineage = lineage(ComparisonHarness.resource("windows-security.mapping.json"),
                RecordSplit.split(Scenarios.resource("windows-security.xml"), 1));
        final String workstation = "EventData/Data[@Name='WorkstationName']";

        assertThat(lineage.fields()).contains(workstation, "System/Channel");
        assertThat(lineage.readers(MappingKeys.field(workstation))).isEmpty();
        assertThat(lineage.readers(MappingKeys.field("System/Channel"))).isEmpty();
    }

    @Test
    void aJsonFieldIsLinkedByItsKeys() {
        final String parsed = new JsonStep().run(null, Scenarios.resource("records.jsonl")).output();
        final MappingLineage lineage = lineage(ComparisonHarness.resource("records-jsonl.mapping.json"),
                RecordSplit.split(parsed, 1));

        assertThat(lineage.edges()).contains(
                edge(MappingKeys.field("client/ip"), MappingKeys.slot(null, "EventSource/Client/IPAddress")),
                edge(MappingKeys.field("outcome"), MappingKeys.table("success")),
                edge(MappingKeys.field("kind"), MappingKeys.value("kind")),
                edge(MappingKeys.value("kind"), MappingKeys.kind("login")),
                edge(MappingKeys.row("success", "success"), MappingKeys.slot("login", SUCCESS)));
    }

    @Test
    void aValueThatFallsBackToASecondFieldReadsBoth() {
        // Every record has a user, so the account is read only where the user is empty
        final String json = """
                {
                  "input": "records:2",
                  "record": "record",
                  "values": {
                    "who": "(data[@name='user']/@value, data[@name='account']/@value)[normalize-space()][1]"
                  },
                  "event": { "EventSource/User/Id": "$who" }
                }""";
        final List<String> sample = List.of(
                "<records xmlns=\"records:2\"><record><data name=\"user\" value=\"alice\"/>"
                + "<data name=\"account\" value=\"a1\"/><data name=\"note\" value=\"x\"/></record></records>");

        final MappingLineage lineage = lineage(json, sample);

        assertThat(lineage.sources(MappingKeys.value("who")))
                .containsExactly(MappingKeys.field("user"), MappingKeys.field("account"));
        assertThat(lineage.readers(MappingKeys.field("note"))).isEmpty();
    }

    @Test
    void aSlotHoldingTheRemainingFieldsReadsTheFieldsNothingNames() {
        final String json = """
                {
                  "input": "records:2",
                  "record": "record",
                  "values": { "user": "data[@name='user']/@value" },
                  "event": {
                    "EventSource/User/Id": "$user",
                    "EventDetail/Unknown": { "remaining": "data" }
                  }
                }""";
        final List<String> sample = List.of(
                "<records xmlns=\"records:2\"><record><data name=\"user\" value=\"alice\"/>"
                + "<data name=\"pid\" value=\"7\"/><data name=\"cwd\" value=\"/tmp\"/></record></records>");

        final MappingLineage lineage = lineage(json, sample);

        final String unknown = MappingKeys.slot(null, "EventDetail/Unknown");
        assertThat(lineage.sources(unknown)).containsExactly(MappingKeys.field("pid"), MappingKeys.field("cwd"));
        assertThat(lineage.readers(MappingKeys.field("user"))).containsExactly(MappingKeys.value("user"));
    }

    @Test
    void aTableInASlotsPathIsReadByTheSlot() {
        final String json = """
                {
                  "input": "records:2",
                  "record": "record",
                  "values": { "user": "data[@name='user']/@value" },
                  "tables": { "verb": { "from": "data[@name='op']/@value", "rows": { "C": "Create", "D": "Delete" } } },
                  "event": { "EventDetail/{$verb}/User/Id": "$user" }
                }""";
        final List<String> sample = List.of("<records xmlns=\"records:2\"><record><data name=\"user\" value=\"a\"/>"
                                            + "<data name=\"op\" value=\"C\"/></record></records>");

        final MappingLineage lineage = lineage(json, sample);

        final String slot = MappingKeys.slot(null, "EventDetail/{$verb}/User/Id");
        assertThat(lineage.sources(slot)).containsExactly(
                MappingKeys.value("user"), MappingKeys.row("verb", "C"), MappingKeys.row("verb", "D"));
    }

    @Test
    void onlyTheFirstRecordsAreExperimentedOn() {
        final List<String> sample = new ArrayList<>();
        for (int i = 0; i < MappingLineage.MOST_RECORDS + 5; i++) {
            sample.add(TestMappingCompiler.RECORDS.get(i % TestMappingCompiler.RECORDS.size()));
        }
        final List<String> late = List.of("<records xmlns=\"records:2\"><record>"
                                          + "<data name=\"late\" value=\"x\"/></record></records>");
        final List<String> all = new ArrayList<>(sample);
        all.addAll(late);

        final MappingLineage lineage = lineage(TestMappingCompiler.FIXED_WIDTH, all);

        assertThat(lineage.fields()).doesNotContain("late");
        assertThat(lineage.edges()).isEqualTo(lineage(TestMappingCompiler.FIXED_WIDTH, sample).edges());
    }

    @Test
    void noRecordsGiveOnlyTheLinksInTheText() {
        final MappingLineage lineage = lineage(TestMappingCompiler.FIXED_WIDTH, List.of());

        assertThat(lineage.fields()).isEmpty();
        assertThat(lineage.edges()).extracting(MappingEdge::getFrom).noneMatch(key -> key.startsWith("field:"));
        assertThat(lineage.edges()).contains(edge(MappingKeys.value("result"), MappingKeys.table("granted")));
    }

    private static MappingLineage lineage(final String json, final List<String> documents) {
        final Mapping mapping = TestMappingCompiler.mapping(json);
        final MappingProbe probe = new MappingProbe(mapping);
        final List<XdmNode> records = new ArrayList<>();
        documents.forEach(document -> records.addAll(probe.records(document)));
        return MappingLineage.of(mapping, probe, records);
    }

    private static MappingEdge edge(final String from, final String to) {
        return new MappingEdge(from, to);
    }
}
