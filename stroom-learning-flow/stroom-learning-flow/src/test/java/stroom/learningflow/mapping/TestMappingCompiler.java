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

class TestMappingCompiler {

    private static final TargetProfile PROFILE = MappingFixtures.eventLogging();
    private static final StreamFacts FACTS = new StreamFacts(1L, "SMART-FIXED_WIDTH-EVENTS", "Raw Events",
            Instant.parse("2026-09-21T12:00:00Z").toEpochMilli(), Map.of("System", "Mainframe"));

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
                  "rows": { "LOGON": "Logon", "LOGOFF": "Logoff" },
                  "otherwise": { "skip": "an action the sample did not hold" }
                },
                "granted": {
                  "from": "$result",
                  "rows": { "GRANTED": "true", "DENIED": "false" },
                  "otherwise": { "skip": "a result the sample did not hold" }
                }
              },
              "event": {
                "EventDetail/Authenticate/Outcome/Description": "$reason",
                "EventTime/TimeCreated": "stroom:format-date($time, 'yyyyMMddHHmmss')",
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
    void aValueTheSampleDidNotHoldIsDeclaredSkippedWithTheTablesReason() {
        final String output = run(compile(),
                fixedWidth("20260921092000", "HENRY", "TSO01", "CHGPASS", "GRANTED", "CHANGED"));

        assertThat(output).doesNotContain("<Event>")
                .contains("<Skipped xmlns=\"learningflow:skips\"")
                .contains("reason=\"table authAction: an action the sample did not hold (CHGPASS)\"");
    }

    @Test
    void anOtherwiseThatGivesAValueGivesIt() {
        final String stated = FIXED_WIDTH.replace("{ \"skip\": \"an action the sample did not hold\" }",
                "{ \"value\": \"Logon\" }");

        final String output = run(compile(stated),
                fixedWidth("20260921092000", "HENRY", "TSO01", "CHGPASS", "GRANTED", "CHANGED"));

        assertThat(output).contains("<Action>Logon</Action>");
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
    /// because every decision the mapping makes declares a value it has not seen skipped.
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
    void anElementChosenByATableIsWrittenAsTheTableSays() {
        final String mapping = """
                {
                  "input": "records:2",
                  "record": "record",
                  "values": { "rule": "data[@name='rule']/@value", "src": "data[@name='SRC']/@value" },
                  "tables": {
                    "verdict": { "from": "$rule", "match": "contains",
                                 "rows": { "DROP": "Deny", "ECHO": "Permit" },
                                 "otherwise": { "skip": "a rule the sample did not name" } }
                  },
                  "event": {
                    "EventTime/TimeCreated": "'2026-10-19T09:00:03.000Z'",
                    "EventSource/System/Name": "'netfilter'",
                    "EventSource/System/Environment": "'Production'",
                    "EventSource/Generator": "'netfilter'",
                    "EventSource/Device/HostName": "'fw01'",
                    "EventDetail/TypeId": "$rule",
                    "EventDetail/Network/{$verdict}/Source/Device/IPAddress": "$src"
                  }
                }
                """;
        final String stylesheet = compile(mapping);

        assertThat(run(stylesheet, netfilter("FW-IN-DROP:"))).contains("<Deny>").contains("<IPAddress>198.51.100.23<");
        assertThat(run(stylesheet, netfilter("IN-ECHO:"))).contains("<Permit>");
        assertThat(run(stylesheet, netfilter("FW-OUT-REJECT:"))).contains("Skipped").doesNotContain("<Permit>");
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
        final Mapping mapping = mapping(json);
        assertThat(MappingValidator.validate(mapping, PROFILE, AiXsltAllowList.hardCoded(), List.of())).isEmpty();
        return MappingCompiler.compile(mapping, PROFILE);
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

    private static String netfilter(final String rule) {
        return "<records xmlns=\"records:2\"><record>" + data("rule", rule) + data("SRC", "198.51.100.23")
               + "</record></records>";
    }

    private static String data(final String name, final String value) {
        return "<data name=\"" + name + "\" value=\"" + value + "\"/>";
    }
}
