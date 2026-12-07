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

import stroom.learningflow.mapping.Mapping.InputKind;
import stroom.learningflow.mapping.Mapping.Match;
import stroom.learningflow.mapping.Mapping.Slot;
import stroom.learningflow.mapping.Mapping.Table;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingReader {

    private static final String FIXED_WIDTH = """
            {
              "input": "records:2",
              "record": "record",
              "values": {
                "action": "upper-case(normalize-space(data[@name='action']/@value))",
                "user": "normalize-space(data[@name='user']/@value)"
              },
              "tables": {
                "authAction": {
                  "from": "$action",
                  "rows": { "LOGON": "Logon", "LOGOFF": "Logoff" }
                }
              },
              "output": {
                "EventSource/User/Id": "$user",
                "EventDetail/Authenticate/Action": "$authAction",
                "EventDetail/Description": { "remaining": "data" }
              }
            }
            """;

    @Test
    void aMappingIsReadInTheOrderItWasWritten() {
        final MappingReader.Read read = MappingReader.read(FIXED_WIDTH);

        assertThat(read.problems()).isEmpty();
        final Mapping mapping = read.mapping();
        assertThat(mapping.input().kind()).isEqualTo(InputKind.RECORDS);
        assertThat(mapping.input().namespace()).isEqualTo("records:2");
        assertThat(mapping.record()).isEqualTo("record");
        assertThat(mapping.values()).containsKeys("action", "user");
        assertThat(mapping.values().keySet()).containsExactly("action", "user");
        assertThat(mapping.tables().get("authAction")).isEqualTo(new Table("$action", Match.EQUALS,
                java.util.Map.of("LOGON", "Logon", "LOGOFF", "Logoff")));
        assertThat(mapping.tables().get("authAction").rows().keySet()).containsExactly("LOGON", "LOGOFF");
        assertThat(mapping.event().keySet()).containsExactly(
                "EventSource/User/Id", "EventDetail/Authenticate/Action", "EventDetail/Description");
        assertThat(mapping.event().get("EventDetail/Description")).isEqualTo(Slot.remaining("data"));
    }

    @Test
    void theThreeKindsOfInputAreRead() {
        assertThat(read("\"json\"").input().kind()).isEqualTo(InputKind.JSON);
        assertThat(read("\"xml urn:example:audit:1\"").input().namespace()).isEqualTo("urn:example:audit:1");
        assertThat(read("\"xml\"").input().namespace()).isEmpty();
    }

    @Test
    void aContainsTableIsRead() {
        final MappingReader.Read read = MappingReader.read(FIXED_WIDTH.replace(
                "\"from\": \"$action\",", "\"from\": \"$action\", \"match\": \"contains\","));

        assertThat(read.mapping().tables().get("authAction").match()).isEqualTo(Match.CONTAINS);
    }

    @Test
    void otherwiseMayBeLeftOutOrSayRelearn() {
        assertThat(MappingReader.read(FIXED_WIDTH).problems()).isEmpty();
        assertThat(MappingReader.read(FIXED_WIDTH.replace("\"rows\": { \"LOGON\"",
                "\"otherwise\": \"relearn\", \"rows\": { \"LOGON\"")).problems()).isEmpty();
    }

    @Test
    void anOtherwiseThatSkipsOrGivesAValueIsRefusedSayingStroomRelearns() {
        final String skips = FIXED_WIDTH.replace("\"rows\": { \"LOGON\"",
                "\"otherwise\": { \"skip\": \"why\" }, \"rows\": { \"LOGON\"");
        final MappingReader.Read read = MappingReader.read(skips);

        assertThat(read.isMapping()).isFalse();
        assertThat(read.problems()).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/tables/authAction/otherwise");
            assertThat(problem.message()).contains("is not yours to decide").contains("relearns");
        });
        assertThat(problemsFor(FIXED_WIDTH.replace("\"rows\": { \"LOGON\"",
                "\"otherwise\": { \"value\": \"Other\" }, \"rows\": { \"LOGON\"")))
                .containsExactly("/tables/authAction/otherwise");
    }

    @Test
    void aTableWithNoRowsIsRefused() {
        assertThat(problemsFor(FIXED_WIDTH.replace("{ \"LOGON\": \"Logon\", \"LOGOFF\": \"Logoff\" }", "{}")))
                .containsExactly("/tables/authAction/rows");
        assertThat(problemsFor(FIXED_WIDTH.replace("\"Logoff\" }", "{ \"no\": 1 } }")))
                .containsExactly("/tables/authAction/rows/LOGOFF");
    }

    @Test
    void anUnknownMatchIsRefused() {
        assertThat(problemsFor(FIXED_WIDTH.replace("\"from\": \"$action\",",
                "\"from\": \"$action\", \"match\": \"like\",")))
                .containsExactly("/tables/authAction/match");
    }

    @Test
    void anUnknownPartIsRefusedNamingTheOnesThereAre() {
        final MappingReader.Read read = MappingReader.read(FIXED_WIDTH.replace("\"input\"", "\"when\": 1, \"input\""));

        assertThat(read.problems()).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/when");
            assertThat(problem.message()).contains("input, record, values, tables, output");
        });
    }

    @Test
    void aPartTheLanguageWillHaveLaterIsRefusedAsNotYetPartOfIt() {
        final MappingReader.Read read = MappingReader.read(FIXED_WIDTH.replace("\"input\"",
                "\"patterns\": {}, \"input\""));

        assertThat(read.problems()).singleElement().satisfies(problem ->
                assertThat(problem.message()).contains("not yet part of the language"));
    }

    @Test
    void anUnknownPartOfATableIsRefused() {
        assertThat(problemsFor(FIXED_WIDTH.replace("\"from\": \"$action\",", "\"from\": \"$action\", \"else\": 1,")))
                .containsExactly("/tables/authAction/else");
    }

    @Test
    void aNameThatCannotBeAVariableIsRefused() {
        assertThat(problemsFor(FIXED_WIDTH.replace("\"user\": \"normalize", "\"the user\": \"normalize")))
                .containsExactly("/values/the user");
    }

    @Test
    void aTableAndAValueWithTheSameNameAreRefused() {
        assertThat(problemsFor(FIXED_WIDTH.replace("\"authAction\": {", "\"user\": {")))
                .containsExactly("/tables/user");
    }

    @Test
    void aMappingWithNoEventIsRefused() {
        final String noEvent = FIXED_WIDTH.substring(0, FIXED_WIDTH.indexOf(",\n  \"output\"")) + "\n}";

        assertThat(problemsFor(noEvent)).containsExactly("/output");
    }

    @Test
    void aSlotThatIsNeitherAnExpressionNorRemainingFieldsIsRefused() {
        assertThat(problemsFor(FIXED_WIDTH.replace("{ \"remaining\": \"data\" }", "{ \"all\": true }")))
                .containsExactly("/output/EventDetail~1Description");
    }

    @Test
    void anUnknownInputIsRefused() {
        assertThat(problemsFor(FIXED_WIDTH.replace("\"records:2\"", "\"csv\""))).containsExactly("/input");
    }

    @Test
    void everyProblemIsReportedNotOnlyTheFirst() {
        final String broken = FIXED_WIDTH
                .replace("\"records:2\"", "\"csv\"")
                .replace("\"rows\": { \"LOGON\"", "\"otherwise\": {}, \"rows\": { \"LOGON\"")
                .replace("\"user\": \"normalize", "\"a user\": \"normalize");

        assertThat(problemsFor(broken)).containsExactlyInAnyOrder(
                "/input", "/tables/authAction/otherwise", "/values/a user");
    }

    @Test
    void textThatIsNotJsonIsRefused() {
        assertThat(MappingReader.read("<xsl:stylesheet/>").problems()).singleElement().satisfies(problem ->
                assertThat(problem.message()).startsWith("The reply is not valid JSON"));
        assertThat(MappingReader.read("[1, 2]").problems()).singleElement().satisfies(problem ->
                assertThat(problem.message()).startsWith("A mapping is one JSON object"));
        assertThat(MappingReader.read(null).isMapping()).isFalse();
    }

    @Test
    void aNameWrittenTwiceIsRefused() {
        final MappingReader.Read read = MappingReader.read(FIXED_WIDTH.replace("\"user\": \"normalize",
                "\"action\": \"x\", \"user\": \"normalize"));

        assertThat(read.problems()).singleElement().satisfies(problem ->
                assertThat(problem.message()).contains("Duplicate field 'action'"));
    }

    @Test
    void kindsAreReadInOrderWithTheirOwnEventsAndUnmatched() {
        final Mapping mapping = MappingReader.read(KINDS).mapping();

        assertThat(mapping.kinds()).extracting(Mapping.Kind::name).containsExactly("logon", "heartbeat");
        assertThat(mapping.kinds().getFirst().when()).isEqualTo("$did = 'login'");
        assertThat(mapping.kinds().getFirst().event()).containsKey("EventDetail/Authenticate/Action");
        assertThat(mapping.kinds().get(1).skips()).isTrue();
        assertThat(mapping.eventOf(mapping.kinds().getFirst()).keySet())
                .containsExactly("EventTime/TimeCreated", "EventDetail/Authenticate/Action");
    }

    @Test
    void kindsNeedNoUnmatchedAndOneThatSkipsIsRefused() {
        assertThat(MappingReader.read(KINDS).problems()).isEmpty();
        assertThat(MappingReader.read(KINDS.replace("\"input\"", "\"unmatched\": \"relearn\", \"input\""))
                .problems()).isEmpty();
        assertThat(problemsFor(KINDS.replace("\"input\"", "\"unmatched\": { \"skip\": \"x\" }, \"input\"")))
                .containsExactly("/unmatched");
    }

    @Test
    void aKindWithBothAnEventAndASkipIsRefused() {
        assertThat(problemsFor(KINDS.replace("\"skip\": \"a health metric\"",
                "\"skip\": \"a health metric\", \"output\": {}"))).contains("/kinds/1");
    }

    @Test
    void aKindMayAddNothingToWhatEveryKindShares() {
        // LF18D: {} for a kind was refused as "needs an event", though the shared output was the whole event
        final MappingReader.Read read = MappingReader.read(KINDS.replace(
                "\"output\": { \"EventDetail/Authenticate/Action\": \"'Logon'\" }", "\"output\": {}"));

        assertThat(read.problems()).isEmpty();
        assertThat(read.mapping().kinds().getFirst().event()).isEmpty();
        assertThat(read.mapping().kinds().getFirst().skips()).isFalse();
    }

    @Test
    void aKindWhoseOutputIsNotAnObjectIsRefused() {
        assertThat(problemsFor(KINDS.replace("\"output\": { \"EventDetail/Authenticate/Action\": \"'Logon'\" }",
                "\"output\": []"))).containsExactly("/kinds/0/output");
    }

    @Test
    void twoKindsWithOneNameAreRefused() {
        assertThat(problemsFor(KINDS.replace("\"name\": \"heartbeat\"", "\"name\": \"logon\"")))
                .containsExactly("/kinds/1/name");
    }

    @Test
    void aKindWithNoTestIsRefused() {
        assertThat(problemsFor(KINDS.replace("\"when\": \"$did = 'login'\",", ""))).containsExactly("/kinds/0/when");
    }

    @Test
    void aKindMayHaveATimeOfItsOwn() {
        // LF18H: a syslog's BSD and RFC 5424 lines write their time differently, and were told to have kinds of
        // their own, but a kind could not say where its time was
        final MappingReader.Read read = MappingReader.read(KINDS.replace("\"when\": \"$did = 'login'\",",
                "\"when\": \"$did = 'login'\", \"time\": { \"from\": \"at\", \"to\": \"EventTime/TimeCreated\" },"));

        assertThat(read.problems()).isEmpty();
        final Mapping mapping = read.mapping();
        assertThat(mapping.kinds().getFirst().time()).isEqualTo(new Mapping.Time("at", null,
                "EventTime/TimeCreated"));
        assertThat(mapping.kinds().get(1).time()).isNull();
        assertThat(mapping.timeOf(mapping.kinds().getFirst())).isSameAs(mapping.kinds().getFirst().time());
        assertThat(mapping.timeOf(mapping.kinds().get(1))).isNull();
        assertThat(mapping.hasTime()).isTrue();
    }

    @Test
    void aKindsTimeIsReadAsTheMappingsIsAndProblemsPointIntoTheKind() {
        assertThat(problemsFor(KINDS.replace("\"when\": \"$did = 'login'\",",
                "\"when\": \"$did = 'login'\", \"time\": { \"at\": \"at\" },")))
                .containsExactly("/kinds/0/time/at", "/kinds/0/time/from");
    }

    @Test
    void aKindThatSkipsHasNoTime() {
        assertThat(problemsFor(KINDS.replace("\"skip\": \"a health metric\"",
                "\"skip\": \"a health metric\", \"time\": { \"from\": \"at\" }")))
                .containsExactly("/kinds/1/time");
    }

    @Test
    void whatAKindHasIsSaidWithTheNameOutput() {
        // LF18H: told a kind has "either \"event\" or \"skip\"", the model wrote "event"
        final MappingReader.Read read = MappingReader.read(KINDS.replace("\"skip\": \"a health metric\"",
                "\"skip\": \"a health metric\", \"tag\": \"x\""));

        assertThat(read.problems()).singleElement().satisfies(problem -> assertThat(problem.message())
                .contains("A kind has \"name\", \"when\", and either \"output\" or \"skip\".")
                .contains("a \"time\" of its own")
                .doesNotContain("\"event\""));
        assertThat(MappingReader.read(KINDS.replace(
                        "{ \"name\": \"heartbeat\", \"when\": \"$did = 'ping'\", \"skip\": \"a health metric\" }",
                        "\"heartbeat\""))
                .problems()).singleElement().satisfies(problem -> assertThat(problem.message())
                .startsWith("A kind is an object with \"name\", \"when\", and either \"output\" or \"skip\"."));
    }

    private static final String KINDS = """
            {
              "input": "xml",
              "record": "entry",
              "values": { "did": "string(did)" },
              "output": { "EventTime/TimeCreated": "when" },
              "kinds": [
                { "name": "logon", "when": "$did = 'login'",
                  "output": { "EventDetail/Authenticate/Action": "'Logon'" } },
                { "name": "heartbeat", "when": "$did = 'ping'", "skip": "a health metric" }
              ]
            }
            """;

    private static Mapping read(final String input) {
        final MappingReader.Read read = MappingReader.read(FIXED_WIDTH.replace("\"records:2\"", input));
        assertThat(read.problems()).isEmpty();
        return read.mapping();
    }

    private static List<String> problemsFor(final String json) {
        final MappingReader.Read read = MappingReader.read(json);
        assertThat(read.isMapping()).isFalse();
        return read.problems().stream().map(MappingProblem::pointer).toList();
    }
}
