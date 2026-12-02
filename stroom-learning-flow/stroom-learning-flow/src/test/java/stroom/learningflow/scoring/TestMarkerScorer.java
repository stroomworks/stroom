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

package stroom.learningflow.scoring;

import stroom.learningflow.learning.StepResult;
import stroom.learningflow.shared.Check;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the marker scorer against translations the sixth learning run really produced, and against
/// variants of them that handle a value the sample did not hold as they should.
class TestMarkerScorer {

    private static final StreamFacts FACTS = new StreamFacts(1L, "SMART-FIXED_WIDTH-EVENTS", "Raw Events",
            Instant.parse("2026-09-21T12:00:00Z").toEpochMilli(), Map.of());

    /// Seven records of the fixed-width feed, parsed: two actions, two results, three reasons and four
    /// terminals, each seen more than once except one terminal.
    private static final List<String> FIXED_WIDTH = List.of(
            fixedWidth("20260921091500", "ALICE", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"),
            fixedWidth("20260921091538", "BOB", "BATCH1", "LOGON", "GRANTED", "PASSWORD OK"),
            fixedWidth("20260921091618", "CAROL", "CICS1", "LOGON", "DENIED", "BAD PASSWORD"),
            fixedWidth("20260921091700", "DAVE", "TSO02", "LOGON", "GRANTED", "PASSWORD OK"),
            fixedWidth("20260921091744", "ERIN", "TSO01", "LOGOFF", "GRANTED", "NORMAL END"),
            fixedWidth("20260921091800", "FRANK", "TSO02", "LOGOFF", "GRANTED", "NORMAL END"),
            fixedWidth("20260921091900", "GRACE", "CICS1", "LOGON", "DENIED", "BAD PASSWORD"));

    private static final List<String> NETFILTER = List.of(
            netfilter("fw01", "FW-IN-DROP:", "198.51.100.23", "51544", "22"),
            netfilter("fw01", "FW-IN-DROP:", "198.51.100.24", "51546", "2222"),
            netfilter("fw02", "IN-ECHO:", "192.0.2.10", "", ""),
            netfilter("fw02", "IN-ECHO:", "192.0.2.11", "", ""),
            netfilter("fw01", "DMZ-WEB:", "203.0.113.9", "40000", "443"));

    @Test
    void anUnseenActionThatBecomesALogonIsFound() {
        final Score score = score(resource("fixed-width-run6.xsl"), FIXED_WIDTH).orElseThrow();

        assertThat(score.type()).isEqualTo(Check.MARKERS);
        assertThat(messages(score)).anySatisfy(message -> assertThat(message)
                .contains("action")
                .contains("EventDetail/Authenticate/Action as \"Logon\"")
                .contains("when action is \"LOGON\""));
    }

    @Test
    void anUnseenResultThatBecomesAFailureIsFound() {
        final Score score = score(resource("fixed-width-run6.xsl"), FIXED_WIDTH).orElseThrow();

        assertThat(messages(score)).anySatisfy(message -> assertThat(message)
                .contains("result")
                .contains("EventDetail/Authenticate/Outcome/Success as \"false\""));
        assertThat(score.value()).isZero();
    }

    /// The reason and the terminal both vary with the outcome in this sample, but neither decides it:
    /// changing them to another value the sample held leaves the outcome alone. Only the action and the
    /// result are decisions, so there are exactly two findings, not four.
    @Test
    void aFieldThatOnlyGoesWithAnOutcomeIsNotTakenForOneThatDecidesIt() {
        final Score score = score(resource("fixed-width-run6.xsl"), FIXED_WIDTH).orElseThrow();

        assertThat(messages(score)).hasSize(2);
        assertThat(messages(score)).noneSatisfy(message -> assertThat(message).contains("reason"));
        assertThat(messages(score)).noneSatisfy(message -> assertThat(message).contains("terminal"));
    }

    @Test
    void aTranslationThatSkipsWhatItHasNotSeenPasses() {
        final String skipping = resource("fixed-width-run6.xsl")
                .replace("""
                        <xsl:template match="record">""", """
                        <xsl:template match="record[not(upper-case(normalize-space(data[@name='action']/@value))
                                                        = ('LOGON', 'LOGOFF'))
                                                    or not(upper-case(normalize-space(data[@name='result']/@value))
                                                        = ('GRANTED', 'DENIED'))]" priority="2">
                          <Skipped xmlns="learningflow:skips" reason="an action or result not seen"/>
                        </xsl:template>

                        <xsl:template match="record" priority="1">""");

        final Score score = score(skipping, FIXED_WIDTH).orElseThrow();

        assertThat(score.value()).isEqualTo(1.0);
        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void aRejectRuleThatBecomesPermitIsFound() {
        final Score score = score(resource("netfilter-run6.xsl"), NETFILTER).orElseThrow();

        assertThat(messages(score)).singleElement().satisfies(message -> assertThat(message)
                .contains("rule")
                .contains("still wrote EventDetail/Network/Permit"));
    }

    /// An HTTP status the sample did not hold is still a failure if it is 400 or more: a translation may
    /// generalise over a range, so a numeric field whose every decision changes once as the number rises is
    /// not tested.
    @Test
    void aNumericFieldThatDecidesARangeIsLeftAlone() {
        final String byStatus = """
                <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                                xmlns="event-logging:3" xpath-default-namespace="records:2">
                  <xsl:template match="/records">
                    <Events><xsl:apply-templates select="record"/></Events>
                  </xsl:template>
                  <xsl:template match="record">
                    <Event><EventDetail><View><Outcome><Success>
                      <xsl:value-of select="number(data[@name='status']/@value) lt 400"/>
                    </Success></Outcome></View></EventDetail></Event>
                  </xsl:template>
                </xsl:stylesheet>
                """;
        final List<String> records = List.of(status("200"), status("200"), status("304"), status("401"),
                status("404"), status("404"));

        assertThat(score(byStatus, records)).isEmpty();
    }

    /// Windows event IDs are numbers, but they are codes, not a range: an ID the sample did not hold that
    /// becomes a logon is found.
    @Test
    void numericCodesAreTested() {
        final String byId = """
                <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                                xmlns="event-logging:3" xpath-default-namespace="records:2">
                  <xsl:template match="/records">
                    <Events><xsl:apply-templates select="record"/></Events>
                  </xsl:template>
                  <xsl:template match="record">
                    <xsl:variable name="id" select="data[@name='status']/@value"/>
                    <Event><EventDetail><Authenticate><Action>
                      <xsl:value-of select="if ($id = '4634') then 'Logoff' else if ($id = '4688') then 'Execute'
                                            else 'Logon'"/>
                    </Action></Authenticate></EventDetail></Event>
                  </xsl:template>
                </xsl:stylesheet>
                """;
        final List<String> records = List.of(status("4624"), status("4624"), status("4634"), status("4634"),
                status("4688"), status("4688"));

        assertThat(messages(score(byId, records).orElseThrow())).singleElement().asString()
                .contains("as \"Logon\"");
    }

    /// A single-letter code that becomes a word holding that letter (S to Success) is a decision about the
    /// code, not a copy of it.
    @Test
    void aCodeThatBecomesAWordHoldingItIsADecision() {
        final String byLetter = """
                <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                                xmlns="event-logging:3" xpath-default-namespace="records:2">
                  <xsl:template match="/records">
                    <Events><xsl:apply-templates select="record"/></Events>
                  </xsl:template>
                  <xsl:template match="record">
                    <Event><EventDetail><Authenticate><Outcome><Description>
                      <xsl:value-of select="if (data[@name='status']/@value = 'S') then 'Success' else 'Failure'"/>
                    </Description></Outcome></Authenticate></EventDetail></Event>
                  </xsl:template>
                </xsl:stylesheet>
                """;
        final List<String> records = List.of(status("S"), status("S"), status("F"), status("F"));

        assertThat(messages(score(byLetter, records).orElseThrow())).singleElement().asString()
                .contains("as \"Failure\"");
    }

    @Test
    void aStepThatCannotBeRunAgainHasNothingToMeasure() {
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, false, FIXED_WIDTH.getFirst(),
                new StepResult("<Events/>", List.of()), null, resource("fixed-width-run6.xsl"), FACTS);

        assertThat(new MarkerScorer().score(null, step, null)).isEmpty();
    }

    @Test
    void aParserHasNothingToMeasure() {
        final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), resource("fixed-width-run6.xsl"), FIXED_WIDTH);
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, true, FIXED_WIDTH.getFirst(),
                new StepResult("<Events/>", List.of()), null, resource("fixed-width-run6.xsl"), FACTS, rerun);

        assertThat(new MarkerScorer().score(null, step, null)).isEmpty();
    }

    @Test
    void aFieldIsNamedTheWayThePersonWouldSayIt() {
        assertThat(MarkerScorer.display("records/record/data[@name='action']/@value")).isEqualTo("action");
        assertThat(MarkerScorer.display("map/string[@key='kind']/text()")).isEqualTo("kind");
        assertThat(MarkerScorer.display("auditLog/entry/did/text()")).isEqualTo("auditLog/entry/did/text()");
    }

    private static Optional<Score> score(final String stylesheet, final List<String> records) {
        final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), stylesheet, records);
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, false, String.join("", records),
                new StepResult("<Events/>", List.of()), null, stylesheet, FACTS, rerun);
        return new MarkerScorer().score(null, step, null);
    }

    private static List<String> messages(final Score score) {
        return score.diagnostics().stream().map(StoredError::getMessage).toList();
    }

    private static String fixedWidth(final String time,
                                     final String user,
                                     final String terminal,
                                     final String action,
                                     final String result,
                                     final String reason) {
        return records(data("time", time) + data("user", user) + data("terminal", terminal)
                       + data("action", action) + data("result", result) + data("reason", reason));
    }

    private static String netfilter(final String host,
                                    final String rule,
                                    final String source,
                                    final String sourcePort,
                                    final String destinationPort) {
        return records(data("host", host) + data("rule", rule) + data("SRC", source) + data("DST", "203.0.113.2")
                       + (sourcePort.isEmpty()
                ? ""
                : data("SPT", sourcePort) + data("DPT", destinationPort)));
    }

    private static String status(final String status) {
        return records(data("status", status));
    }

    private static String records(final String data) {
        return "<records xmlns=\"records:2\"><record>" + data + "</record></records>";
    }

    private static String data(final String name, final String value) {
        return "<data name=\"" + name + "\" value=\"" + value + "\"/>";
    }

    private static String resource(final String name) {
        try (InputStream in = TestMarkerScorer.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("No resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
