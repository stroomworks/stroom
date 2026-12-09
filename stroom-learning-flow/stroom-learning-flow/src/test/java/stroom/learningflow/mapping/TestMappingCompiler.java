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

import stroom.learningflow.learning.StepResult;
import stroom.learningflow.scoring.Attempted;
import stroom.learningflow.scoring.MarkerScorer;
import stroom.learningflow.scoring.Rerun;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.learningflow.transformation.LearnedStylesheetCheck;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;
import stroom.learningflow.transformation.TemplateTies;
import stroom.learningflow.transformation.XsltStep;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestMappingCompiler {

    private static final TargetProfile PROFILE = MappingFixtures.eventLogging();
    private static final StreamFacts FACTS = new StreamFacts(1L, "SMART-FIXED_WIDTH-EVENTS", "Raw Events",
            Instant.parse("2026-09-21T12:00:00Z").toEpochMilli(), Map.of("System", "Mainframe"));

    /// LF18H's syslog, whose BSD lines write "Sep 21 09:15:00" and whose RFC 5424 lines write an ISO 8601
    /// instant in the same field: one kind for each, each saying where its own time is, so that each has its
    /// form settled from its own records.
    static final String SYSLOG = """
            {
              "input": "records:2",
              "record": "record",
              "values": {
                "host": "normalize-space(data[@name='host']/@value)",
                "tokens": "tokenize(normalize-space(data[@name='message']/@value), ' ')",
                "result": "upper-case($tokens[1])",
                "user": "string($tokens[4])"
              },
              "tables": {
                "success": { "from": "$result", "rows": { "ACCEPTED": "true", "FAILED": "false" } }
              },
              "output": {
                "EventSource/System/Name": "'Syslog'",
                "EventSource/System/Environment": "'Production'",
                "EventSource/Generator": "normalize-space(data[@name='app']/@value)",
                "EventSource/Device/HostName": "$host",
                "EventSource/User/Id": "$user",
                "EventDetail/TypeId": "concat($tokens[1], ' ', $tokens[2])",
                "EventDetail/Authenticate/Action": "'Logon'",
                "EventDetail/Authenticate/User/Id": "$user",
                "EventDetail/Authenticate/Outcome/Success": "$success",
                "EventDetail/Description": { "remaining": "*" }
              },
              "kinds": [
                {
                  "name": "rfc5424",
                  "when": "matches(data[@name='time']/@value, '^[0-9]{4}-')",
                  "time": { "from": "data[@name='time']/@value" },
                  "output": {}
                },
                {
                  "name": "bsd",
                  "when": "true()",
                  "time": { "from": "data[@name='time']/@value" },
                  "output": {}
                }
              ]
            }
            """;
    /// When the syslog's stream was received, which gives its BSD lines their year.
    static final long SYSLOG_RECEIVED = Instant.parse("2026-09-21T12:00:00Z").toEpochMilli();
    /// LF18H's syslog sample: two BSD lines and two RFC 5424 lines.
    static final List<String> SYSLOG_RECORDS = List.of(
            syslog("Sep 21 09:15:00", "gate01", "Accepted password for alice from 10.0.0.5 port 51022 ssh2"),
            syslog("2026-09-21T09:15:02.000Z", "gate02.example.org",
                    "Accepted password for bob from 10.0.0.6 port 51023 ssh2"),
            syslog("Sep 21 09:15:04", "gate01", "Accepted password for carol from 10.0.0.7 port 51024 ssh2"),
            syslog("2026-09-21T09:15:30.000Z", "gate02.example.org",
                    "Failed password for frank from 10.0.0.20 port 51037 ssh2"));

    /// The fixed-width mapping of the design note, in full.
    static final String FIXED_WIDTH = """
            {
              "input": "records:2",
              "record": "record",
              "values": {
                "time": "data[@name='time']/@value",
                "user": "normalize-space(data[@name='user']/@value)",
                "terminal": "normalize-space(data[@name='terminal']/@value)",
                "action": "upper-case(normalize-space(data[@name='action']/@value))",
                "result": "upper-case(normalize-space(data[@name='result']/@value))",
                "reason": "normalize-space(data[@name='reason']/@value)"
              },
              "tables": {
                "authAction": {
                  "from": "$action",
                  "rows": { "LOGON": "Logon", "LOGOFF": "Logoff" }
                },
                "granted": {
                  "from": "$result",
                  "rows": { "GRANTED": "true", "DENIED": "false" }
                }
              },
              "time": { "from": "$time" },
              "output": {
                "EventDetail/Authenticate/Outcome/Description": "$reason",
                "EventSource/System/Name": "stroom:meta('System')",
                "EventSource/System/Environment": "'Production'",
                "EventSource/Generator": "'Fixed width security log'",
                "EventSource/Device/HostName": "$terminal",
                "EventSource/User/Id": "$user",
                "EventDetail/TypeId": "concat($action, '_', $result)",
                "EventDetail/Authenticate/Action": "$authAction",
                "EventDetail/Authenticate/User/Id": "$user",
                "EventDetail/Authenticate/Outcome/Success": "$granted"
              }
            }
            """;

    static final List<String> RECORDS = List.of(
            fixedWidth("20260921091500", "ALICE", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"),
            fixedWidth("20260921091618", "CAROL", "CICS1", "LOGON", "DENIED", "BAD PASSWORD"),
            fixedWidth("20260921091744", "ERIN", "TSO01", "LOGOFF", "GRANTED", "NORMAL END"),
            fixedWidth("20260921091800", "FRANK", "TSO02", "LOGOFF", "GRANTED", "NORMAL END"),
            fixedWidth("20260921091900", "GRACE", "CICS1", "LOGON", "DENIED", "BAD PASSWORD"));

    @Test
    void theFixedWidthMappingIsValid() {
        assertThat(MappingValidator.validate(mapping(), PROFILE, AiXsltAllowList.hardCoded(), RECORDS)).isEmpty();
    }

    @Test
    void aRecordBecomesTheEventTheMappingDescribes() {
        final String output = run(compile(), RECORDS.getFirst());

        assertThat(output)
                .contains("<TimeCreated>2026-09-21T09:15:00.000Z</TimeCreated>")
                .contains("<Name>Mainframe</Name>")
                .contains("<HostName>TSO01</HostName>")
                .contains("<TypeId>LOGON_GRANTED</TypeId>")
                .contains("<Action>Logon</Action>")
                .contains("<Success>true</Success>")
                .contains("<Description>PASSWORD OK</Description>");
    }

    @Test
    void theEventIsWrittenInSchemaOrderWhateverOrderTheMappingListedItsPaths() {
        final String output = run(compile(), RECORDS.getFirst());

        assertThat(output.indexOf("<EventTime>")).isLessThan(output.indexOf("<EventSource>"));
        assertThat(output.indexOf("<EventSource>")).isLessThan(output.indexOf("<EventDetail>"));
        assertThat(output.indexOf("<Action>")).isLessThan(output.indexOf("<Outcome>"));
        assertThat(output.indexOf("<Success>")).isLessThan(output.indexOf("<Description>"));
    }

    @Test
    void theTimeIsReadInTheFormSettledFromTheSample() {
        final String output = run(compile(), RECORDS.getFirst());

        assertThat(output).contains("<TimeCreated>2026-09-21T09:15:00.000Z</TimeCreated>");
    }

    @Test
    void timesWritingTheirOffsetEitherWayAreReadByOneCompiledForm() {
        final List<String> sample = List.of(
                fixedWidth("2024-03-04T10:00:00+05:00", "ALICE", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"),
                fixedWidth("2024-03-04T10:00:00-0130", "BOB", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"),
                fixedWidth("2024-03-04T10:00:00Z", "CAROL", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"));
        final String stylesheet = compile(FIXED_WIDTH, sample);

        assertThat(run(stylesheet, sample.get(0))).contains("<TimeCreated>2024-03-04T05:00:00.000Z</TimeCreated>");
        assertThat(run(stylesheet, sample.get(1))).contains("<TimeCreated>2024-03-04T11:30:00.000Z</TimeCreated>");
        assertThat(run(stylesheet, sample.get(2))).contains("<TimeCreated>2024-03-04T10:00:00.000Z</TimeCreated>");
    }

    @Test
    void aZoneNamedTimeIsReadAsItsFixedOffsetWhenServed() {
        final List<String> sample = List.of(
                fixedWidth("2024-07-04 10:00:00 EST", "ALICE", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"),
                fixedWidth("2024-07-04 10:05:00 pdt", "BOB", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"));
        final String stylesheet = compile(FIXED_WIDTH, sample);

        assertThat(run(stylesheet, sample.get(0))).contains("<TimeCreated>2024-07-04T15:00:00.000Z</TimeCreated>");
        assertThat(run(stylesheet, sample.get(1))).contains("<TimeCreated>2024-07-04T17:05:00.000Z</TimeCreated>");
    }

    @Test
    void aTimeWithNoOffsetIsReadInTheStreamsResolvedTimeZone() {
        final StreamFacts london = new StreamFacts(1L, "FEED", "Raw Events", FACTS.receivedMs(),
                Map.of("System", "Mainframe", "ResolvedTimeZone", "Europe/London"));
        final String output = new StandInXsltStep(london).run(compile(), RECORDS.getFirst()).output();

        assertThat(output).describedAs("09:15 in London in September is 08:15 UTC")
                .contains("<TimeCreated>2026-09-21T08:15:00.000Z</TimeCreated>");
    }

    @Test
    void aTimeInAnotherFormMarksTheRecordUnexpectedRatherThanFailingTheCall() {
        final String output = run(compile(), fixedWidth("21/09/2026 09:15", "ALICE", "TSO01", "LOGON", "GRANTED",
                "PASSWORD OK"));

        assertThat(output).doesNotContain("<Event>")
                .contains("<Unexpected xmlns=\"learningflow:skips\"")
                .contains("the time &#34;21/09/2026 09:15&#34; is not written as yyyyMMddHHmmss");
    }

    @Test
    void aRecordWithNoTimeIsMarkedUnexpected() {
        final String output = run(compile(), fixedWidth("", "ALICE", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"));

        assertThat(output).doesNotContain("<Event>").contains("the record has no time");
    }

    @Test
    void aMappingWhoseTimeIsNotSettledIsNotCompiled() {
        assertThatThrownBy(() -> MappingCompiler.compile(mapping(), PROFILE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("settled from the sample");
    }

    @Test
    void kindsThatWriteTheirTimeDifferentlyEachReadItInTheirOwnForm() {
        // LF18H: one "time" could not read both forms, and a kind could not have its own
        final Mapping mapping = MappingValidator.settled(mapping(SYSLOG), SYSLOG_RECORDS, SYSLOG_RECEIVED);
        final String stylesheet = MappingCompiler.compile(mapping, PROFILE);

        assertThat(mapping.kinds()).extracting(kind -> kind.time().pattern())
                .doesNotContainNull()
                .doesNotHaveDuplicates();
        assertThat(run(stylesheet, SYSLOG_RECORDS.get(0)))
                .contains("<TimeCreated>2026-09-21T09:15:00.000Z</TimeCreated>")
                .contains("<Id>alice</Id>");
        assertThat(run(stylesheet, SYSLOG_RECORDS.get(1)))
                .contains("<TimeCreated>2026-09-21T09:15:02.000Z</TimeCreated>")
                .contains("<HostName>gate02.example.org</HostName>")
                .describedAs("the kind's time is not one of the remaining fields")
                .doesNotContain("time=");
        // Each kind's time is guarded by its own form: an ISO time in a record the BSD kind takes is unexpected
        assertThat(run(stylesheet, syslog("21/09/2026 09:15", "gate01", "Accepted password for x from y port 1")))
                .doesNotContain("<Event>")
                .contains("is not written as " + mapping.kinds().get(1).time().pattern());
    }

    @Test
    void aValueTheSampleDidNotHoldMarksTheRecordUnexpectedNamingTheTableAndValue() {
        final String output = run(compile(),
                fixedWidth("20260921092000", "HENRY", "TSO01", "CHGPASS", "GRANTED", "CHANGED"));

        assertThat(output).doesNotContain("<Event>").doesNotContain("Skipped")
                .contains("<Unexpected xmlns=\"learningflow:skips\"")
                .contains("reason=\"table authAction has no row for &#34;CHGPASS&#34;\"");
    }

    @Test
    void anEmptyValueLeavesItsElementOut() {
        final String output = run(compile(), fixedWidth("20260921091500", "ALICE", "TSO01", "LOGON", "GRANTED", ""));

        assertThat(output).contains("<Success>true</Success>").doesNotContain("<Description");
    }

    @Test
    void theCompiledStylesheetPassesTheChecksEveryLearnedStylesheetMust() {
        final String stylesheet = compile();

        assertThat(LearnedStylesheetCheck.refusals(stylesheet, AiXsltAllowList.hardCoded())).isEmpty();
        assertThat(TemplateTies.ambiguities(stylesheet)).isEmpty();
    }

    /// The compiled stylesheet is what the marker check was built to find fault with: here it finds none,
    /// because every decision the mapping makes marks a value it has not seen unexpected.
    @Test
    void theCompiledStylesheetPassesTheMarkerCheck() {
        final String stylesheet = compile();
        final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), stylesheet, RECORDS);
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, false, String.join("", RECORDS),
                new StepResult("<Events/>", List.of()), null, stylesheet, FACTS, rerun);

        final Score score = new MarkerScorer().score(null, step, null).orElseThrow();

        assertThat(score.value()).isEqualTo(1.0);
    }

    @Test
    void remainingFieldsAreTheOnesNoValueReads() {
        final String mapping = FIXED_WIDTH
                .replace("\"reason\": \"normalize-space(data[@name='reason']/@value)\"",
                        "\"reason\": \"'none'\"")
                .replace("\"EventDetail/Authenticate/Outcome/Description\": \"$reason\",",
                        "\"EventDetail/Description\": { \"remaining\": \"data\" },");

        final String output = run(compile(mapping), RECORDS.getFirst());

        assertThat(output).contains("<Description>reason=PASSWORD OK</Description>");
    }

    @Test
    void thePathsAnExpressionReadsAreNamedWithDots() {
        assertThat(MappingCompiler.readPaths("normalize-space(actor/login)")).containsExactly("actor.login");
        assertThat(MappingCompiler.readPaths("concat(@id, '-', session/client/@ip)"))
                .containsExactly("id", "session.client.ip");
        // A function's name, a variable and a literal are not paths
        assertThat(MappingCompiler.readPaths("upper-case($did)")).isEmpty();
        assertThat(MappingCompiler.readPaths("concat('actor/login', $x)")).isEmpty();
    }

    @Test
    void aFieldChosenByTheAttributeThatNamesItIsReadByThatName() {
        assertThat(MappingCompiler.readPaths("normalize-space(EventData/Data[@Name='IpPort'])"))
                .containsExactly("EventData.IpPort");
        assertThat(MappingCompiler.readPaths("string(item[@key = \"ip\"])")).containsExactly("ip");
        // A path that reads only some of the fields it names reads none of them, so none is lost
        assertThat(MappingCompiler.readPaths("string(EventData/Data[1])")).isEmpty();
        assertThat(MappingCompiler.readPaths("string(Group[@Name='g']/Item)")).isEmpty();
    }

    @Test
    void remainingListsAWindowsRecordsUnreadDataByTheNamesTheirAttributesGiveThem() {
        // LF18M: "EventData/Data[@Name='TargetUserName']" was read as "EventData.Data", which left out every
        // Data element, and each Data's Name was listed instead, as "EventData.Data.Name=TargetUserName"
        final String output = run(compileWindows(), windows("4624", "10.0.1.20"));

        // The provider's Name names an element holding no text, so it is a field of its own
        assertThat(output)
                .contains("<Description>EventData.SubjectUserName=WS01$ EventData.LogonType=2 "
                          + "System.Provider.Name=Microsoft-Windows-Security-Auditing</Description>")
                .doesNotContain("Data.Name");
    }

    @Test
    void remainingListsWhatTheEventOfTheRecordsKindDoesNotWrite() {
        // LF18M: a field read by a value counted as read in every kind, though the logoff's event never wrote
        // it, so a logoff's client address was lost
        final String output = run(compileWindows(), windows("4634", "10.0.1.20"));

        assertThat(output).contains("<Description>EventData.SubjectUserName=WS01$ EventData.IpAddress=10.0.1.20 "
                                    + "EventData.LogonType=2 System.Provider.Name=Microsoft-Windows-Security-Auditing"
                                    + "</Description>");
    }

    @Test
    void remainingListsAFieldWhoseValueNoEventWrites() {
        // LF18M: the audit log's process title was read by a value that no event wrote, and was lost
        final String mapping = """
                {
                  "input": "records:2",
                  "record": "record",
                  "values": {
                    "action": "upper-case(normalize-space(data[@name='action']/@value))",
                    "user": "normalize-space(data[@name='user']/@value)",
                    "terminal": "normalize-space(data[@name='terminal']/@value)",
                    "reason": "normalize-space(data[@name='reason']/@value)"
                  },
                  "time": { "from": "data[@name='time']/@value" },
                  "output": {
                    "EventSource/System/Name": "'Mainframe'",
                    "EventSource/System/Environment": "'Test'",
                    "EventSource/Generator": "'Fixed width security log'",
                    "EventSource/Device/HostName": "'mainframe'",
                    "EventSource/User/Id": "$user",
                    "EventDetail/TypeId": "$action",
                    "EventDetail/Description": { "remaining": "*" }
                  },
                  "kinds": [
                    { "name": "logon", "when": "$action = 'LOGON'", "output": {
                        "EventSource/Client/HostName": "$terminal",
                        "EventDetail/Authenticate/Action": "'Logon'", "EventDetail/Authenticate/User/Id": "$user" } },
                    { "name": "logoff", "when": "$action = 'LOGOFF'", "output": {
                        "EventDetail/Authenticate/Action": "'Logoff'", "EventDetail/Authenticate/User/Id": "$user" } }
                  ]
                }
                """;
        final String stylesheet = compile(mapping);

        assertThat(run(stylesheet, RECORDS.getFirst()))
                .contains("<Description>result=GRANTED reason=PASSWORD OK</Description>");
        assertThat(run(stylesheet, RECORDS.get(2)))
                .contains("<Description>terminal=TSO01 result=GRANTED reason=NORMAL END</Description>");
    }

    @Test
    void anElementChosenByATableIsWrittenAsTheTableSays() {
        final String mapping = """
                {
                  "input": "records:2",
                  "record": "record",
                  "values": { "rule": "data[@name='rule']/@value", "src": "data[@name='SRC']/@value" },
                  "tables": {
                    "verdict": { "from": "$rule", "match": "contains",
                                 "rows": { "DROP": "Deny", "ECHO": "Permit" } }
                  },
                  "time": { "from": "data[@name='time']/@value" },
                  "output": {
                    "EventSource/System/Name": "'netfilter'",
                    "EventSource/System/Environment": "'Production'",
                    "EventSource/Generator": "'netfilter'",
                    "EventSource/Device/HostName": "'fw01'",
                    "EventDetail/TypeId": "$rule",
                    "EventDetail/Network/{$verdict}/Source/Device/IPAddress": "$src"
                  }
                }
                """;
        final String stylesheet = compile(mapping, List.of(netfilter("FW-IN-DROP:")));

        assertThat(run(stylesheet, netfilter("FW-IN-DROP:"))).contains("<Deny>").contains("<IPAddress>198.51.100.23<");
        assertThat(run(stylesheet, netfilter("IN-ECHO:"))).contains("<Permit>");
        assertThat(run(stylesheet, netfilter("FW-OUT-REJECT:"))).contains("Unexpected").doesNotContain("<Permit>");
    }

    @Test
    void anEmptyContainsRowMatchesAnEmptyValueOnlyNotEveryValue() {
        final String mapping = """
                {
                  "input": "records:2",
                  "record": "record",
                  "values": { "rule": "data[@name='rule']/@value", "src": "data[@name='SRC']/@value" },
                  "tables": {
                    "verdict": { "from": "$rule", "match": "contains",
                                 "rows": { "DROP": "Deny", "": "Permit" } }
                  },
                  "time": { "from": "data[@name='time']/@value" },
                  "output": {
                    "EventSource/System/Name": "'netfilter'",
                    "EventSource/System/Environment": "'Production'",
                    "EventSource/Generator": "'netfilter'",
                    "EventSource/Device/HostName": "'fw01'",
                    "EventDetail/TypeId": "$rule",
                    "EventDetail/Network/{$verdict}/Source/Device/IPAddress": "$src"
                  }
                }
                """;
        final String stylesheet = compile(mapping, List.of(netfilter("FW-IN-DROP:"), netfilter("")));

        assertThat(run(stylesheet, netfilter(""))).contains("<Permit>");
        assertThat(run(stylesheet, netfilter("FW-OUT-REJECT:"))).contains("Unexpected").doesNotContain("<Permit>");
        assertThat(Mapping.containsCode("FW-OUT-REJECT:", "")).isFalse();
        assertThat(Mapping.containsCode("", "")).isTrue();
    }

    @Test
    void remainingFieldsLeaveOutTheTimeAndFieldsNamedWithEq() {
        final String mapping = """
                {
                  "input": "records:2",
                  "record": "record",
                  "values": { "src": "data[@name eq 'SRC']/@value" },
                  "time": { "from": "data[@name='time']/@value" },
                  "output": {
                    "EventSource/System/Name": "'netfilter'",
                    "EventSource/System/Environment": "'Production'",
                    "EventSource/Generator": "'netfilter'",
                    "EventSource/Device/HostName": "'fw01'",
                    "EventDetail/TypeId": "'packet'",
                    "EventDetail/Description": { "remaining": "data" },
                    "EventDetail/Network/Deny/Source/Device/IPAddress": "$src"
                  }
                }
                """;
        final String output = run(compile(mapping, List.of(netfilter("FW-IN-DROP:"))), netfilter("FW-IN-DROP:"));

        assertThat(output).contains("<Description>rule=FW-IN-DROP:</Description>");
    }

    @Test
    void aParentWhoseValuesAreAllEmptyIsNotWritten() {
        final String json = FIXED_WIDTH.replace("\"EventSource/User/Id\": \"$user\"",
                "\"EventSource/User/Id\": \"$user\",\n    \"EventSource/Client/HostName\": \"$reason\"");
        assertThat(json).contains("EventSource/Client/HostName");
        final String stylesheet = compile(json);

        assertThat(run(stylesheet, RECORDS.getFirst())).contains("<Client>");
        assertThat(run(stylesheet, fixedWidth("20260921091500", "ALICE", "TSO01", "LOGON", "GRANTED", "")))
                .doesNotContain("<Client").contains("<User>");
    }

    @Test
    void aParentTheSchemaRequiresIsWrittenEvenWhenItsValuesAreEmpty() {
        // EventSource must hold Device or Door, and every child of Device is optional, so an empty Device is
        // valid where leaving it out is not
        final String output = run(compile(), fixedWidth("20260921091500", "ALICE", "", "LOGON", "GRANTED",
                "PASSWORD OK"));

        assertThat(output).containsPattern("<Device\\s*/>|<Device>\\s*</Device>");
    }

    @Test
    void anElementChosenByATableTakesItsPlaceInSchemaOrder() {
        // Device comes before User in EventSource; chosen by a table, it used to be written after it
        final String json = FIXED_WIDTH
                .replace("\"tables\": {", "\"tables\": {\n    \"where\": { \"from\": \"$result\", "
                                          + "\"rows\": { \"GRANTED\": \"Device\", \"DENIED\": \"Device\" } },")
                .replace("\"EventSource/Device/HostName\"", "\"EventSource/{$where}/HostName\"");
        assertThat(json).contains("{$where}");

        final String output = run(compile(json), RECORDS.getFirst());

        assertThat(output.indexOf("<Device>")).isPositive().isLessThan(output.indexOf("<User>"));
    }

    @Test
    void aNameInsideAQuotedStringIsNotAUseOfTheTable() {
        assertThat(Mapping.refersTo(Map.of("EventDetail/Description", Mapping.Slot.of("concat('$granted', ' ok')")),
                "granted")).isFalse();
        assertThat(Mapping.refersTo(Map.of("EventDetail/Description", Mapping.Slot.of("concat($granted, ' ok')")),
                "granted")).isTrue();
        assertThat(Mapping.refersTo(Map.of("EventDetail/Network/{$granted}/Port", Mapping.Slot.of("'1'")),
                "granted")).isTrue();
    }

    @Test
    void anXPathLiteralWithAQuoteAndAnAttributeWithMarkupAreEscaped() {
        assertThat(MappingCompiler.literal("it's")).isEqualTo("'it''s'");
        assertThat(MappingCompiler.attribute("a < b & \"c\"")).isEqualTo("a &lt; b &amp; &quot;c&quot;");
    }

    static Mapping mapping() {
        return mapping(FIXED_WIDTH);
    }

    static Mapping mapping(final String json) {
        final MappingReader.Read read = MappingReader.read(json);
        assertThat(read.problems()).isEmpty();
        return read.mapping();
    }

    private static String compile() {
        return compile(FIXED_WIDTH);
    }

    private static String compile(final String json) {
        return compile(json, RECORDS);
    }

    /// Validates and compiles a mapping, settling how its times are written from a sample.
    private static String compile(final String json, final List<String> sample) {
        final Mapping mapping = mapping(json);
        assertThat(MappingValidator.validate(mapping, PROFILE, AiXsltAllowList.hardCoded(), List.of())).isEmpty();
        return MappingCompiler.compile(MappingValidator.settled(mapping, sample, null), PROFILE);
    }

    private static String run(final String stylesheet, final String record) {
        final StepResult result = new StandInXsltStep(FACTS).run(stylesheet, record);
        assertThat(result.diagnostics()).isEmpty();
        return result.output();
    }

    static String fixedWidth(final String time,
                             final String user,
                             final String terminal,
                             final String action,
                             final String result,
                             final String reason) {
        return "<records xmlns=\"records:2\"><record>"
               + data("time", time) + data("user", user) + data("terminal", terminal)
               + data("action", action) + data("result", result) + data("reason", reason)
               + "</record></records>";
    }

    static String syslog(final String time, final String host, final String message) {
        return "<records xmlns=\"records:2\"><record>" + data("priority", "38") + data("time", time)
               + data("host", host) + data("app", "sshd") + data("message", message)
               + "</record></records>";
    }

    /// A Windows security mapping whose logon writes the client's address and whose logoff does not.
    private static String compileWindows() {
        final String mapping = """
                {
                  "input": "xml",
                  "record": "Event",
                  "values": {
                    "id": "normalize-space(System/EventID)",
                    "target": "normalize-space(EventData/Data[@Name='TargetUserName'])",
                    "ip": "normalize-space(EventData/Data[@Name='IpAddress'])"
                  },
                  "time": { "from": "System/TimeCreated/@SystemTime" },
                  "output": {
                    "EventSource/System/Name": "'Windows'",
                    "EventSource/System/Environment": "'Test'",
                    "EventSource/Generator": "'Security'",
                    "EventSource/Device/HostName": "normalize-space(System/Computer)",
                    "EventSource/User/Id": "$target",
                    "EventDetail/TypeId": "$id",
                    "EventDetail/Description": { "remaining": "*" }
                  },
                  "kinds": [
                    { "name": "logon", "when": "$id = '4624'", "output": {
                        "EventSource/Client/IPAddress": "$ip",
                        "EventDetail/Authenticate/Action": "'Logon'", "EventDetail/Authenticate/User/Id": "$target" } },
                    { "name": "logoff", "when": "$id = '4634'", "output": {
                        "EventDetail/Authenticate/Action": "'Logoff'", "EventDetail/Authenticate/User/Id": "$target" } }
                  ]
                }
                """;
        return compile(mapping, List.of(windows("4624", "10.0.1.20"), windows("4634", "10.0.1.20")));
    }

    private static String windows(final String id, final String ip) {
        return "<Events><Event><System><Provider Name=\"Microsoft-Windows-Security-Auditing\"/>"
               + "<EventID>" + id + "</EventID><TimeCreated SystemTime=\"2026-09-21T09:15:00.123Z\"/>"
               + "<Computer>WS01.corp.example.org</Computer></System><EventData>"
               + "<Data Name=\"SubjectUserName\">WS01$</Data><Data Name=\"TargetUserName\">alice</Data>"
               + "<Data Name=\"IpAddress\">" + ip + "</Data><Data Name=\"LogonType\">2</Data>"
               + "</EventData></Event></Events>";
    }

    private static String netfilter(final String rule) {
        return "<records xmlns=\"records:2\"><record>" + data("time", "2026-10-19T09:00:03.000Z")
               + data("rule", rule) + data("SRC", "198.51.100.23")
               + "</record></records>";
    }

    private static String data(final String name, final String value) {
        return "<data name=\"" + name + "\" value=\"" + value + "\"/>";
    }
}
