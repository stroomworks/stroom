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

import stroom.docref.DocRef;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckPreset;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.LearnedUnknown;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.StoredError;
import stroom.xmlschema.shared.XmlSchemaDoc;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the outcomes scorer: a record that says its action failed must become an event that says `Success`
/// is false, judged record by record, as the failures written as successes in runs LF12-11-A, B and C were not.
class TestOutcomesScorer {

    private static final StreamFacts FACTS = new StreamFacts(1L, "SMART-OUTCOMES-EVENTS", "Raw Events",
            Instant.parse("2026-12-14T12:00:00Z").toEpochMilli(), Map.of());

    /// Four logons, two of them denied.
    private static final List<String> LOGONS = List.of(
            record("user", "alice", "result", "GRANTED"),
            record("user", "carol", "result", "DENIED"),
            record("user", "dave", "result", "GRANTED"),
            record("user", "grace", "result", "DENIED"));

    /// Writes Success false where the result is not GRANTED.
    private static final String DECIDES = stylesheet("""
            <Outcome><Success><xsl:value-of select="data[@name='result']/@value = 'GRANTED'"/></Success>\
            <Description><xsl:value-of select="data[@name='result']/@value"/></Description></Outcome>""");
    /// Puts the result in a Description only, so every event reads as a success.
    private static final String DESCRIBES = stylesheet("""
            <Outcome><Description><xsl:value-of select="data[@name='result']/@value"/></Description></Outcome>""");
    /// Writes Success false for carol alone: the stream holds one, but grace's failure is a success.
    private static final String ONE_ONLY = stylesheet("""
            <Outcome><Success><xsl:value-of select="data[@name='user']/@value != 'carol'"/></Success></Outcome>""");

    @Test
    void aTranslationThatWritesEveryFailureAsAFailureScoresOneAndSaysNothing() {
        final Score score = score(DECIDES, LOGONS).orElseThrow();

        assertThat(score.type()).isEqualTo(Check.OUTCOMES);
        assertThat(score.value()).isEqualTo(1.0);
        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void aFailureWrittenOnlyInADescriptionIsASuccessAndScoresNothing() {
        final Score score = score(DESCRIBES, LOGONS).orElseThrow();

        assertThat(score.value()).isEqualTo(0.0);
        assertThat(messages(score)).containsExactly(
                "2 of 2 records that say their action failed are written as a success. Where a record says the "
                + "action failed, its event's Outcome must hold <Success>false</Success>: an event with no "
                + "Success, or with the failure only in a Description, says the action succeeded.",
                "Record 2 says it failed (result is \"DENIED\"), but no event made of it says Success is false.",
                "Record 4 says it failed (result is \"DENIED\"), but no event made of it says Success is false.");
    }

    @Test
    void oneFailureWrittenAsAFailureDoesNotStandForTheOthers() {
        final Score score = score(ONE_ONLY, LOGONS).orElseThrow();

        assertThat(score.value()).isEqualTo(0.5);
        assertThat(messages(score)).contains(
                "Record 4 says it failed (result is \"DENIED\"), but no event made of it says Success is false.");
        assertThat(messages(score)).noneMatch(message -> message.startsWith("Record 2 "));
    }

    @Test
    void anHttpStatusOf400OrMoreIsAFailure() {
        final List<String> requests = List.of(
                record("path", "/index.html", "status", "200"),
                record("path", "/admin", "status", "403"),
                record("path", "/old", "status", "301"));
        final String describes = stylesheet("""
                <Outcome><Description><xsl:value-of select="data[@name='status']/@value"/></Description></Outcome>""");

        final Score score = score(describes, requests).orElseThrow();

        assertThat(score.value()).isEqualTo(0.0);
        assertThat(messages(score)).contains(
                "Record 2 says it failed (status is \"403\"), but no event made of it says Success is false.");
    }

    @Test
    void aRecordThatBecameOnlyAMarkedUnknownIsNotJudged() {
        final String unknown = """
                <xsl:stylesheet version="2.0" xmlns="event-logging:3" \
                xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xpath-default-namespace="records:2">
                  <xsl:template match="/records"><Events><xsl:apply-templates select="record"/></Events></xsl:template>
                  <xsl:template match="record"><Event><EventDetail><TypeId>LOGON</TypeId><Unknown>\
                <Data Name="%s" Value="LOGON"/></Unknown></EventDetail></Event></xsl:template>
                </xsl:stylesheet>""".formatted(LearnedUnknown.MARKER);

        assertThat(score(unknown, LOGONS)).isEmpty();
    }

    @Test
    void recordsThatStateNoFailureAreNotJudged() {
        assertThat(score(DESCRIBES, List.of(
                record("user", "alice", "result", "GRANTED"),
                record("user", "dave", "result", "GRANTED")))).isEmpty();
    }

    @Test
    void withoutARerunTheStepsOwnOutputIsJudgedAsOne() {
        final String record = record("user", "carol", "result", "failed'");
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, false, record,
                new StepResult(event(null), List.of()), null, null, FACTS, null);

        final Score score = new OutcomesScorer().score(null, step, null).orElseThrow();

        assertThat(score.value()).isEqualTo(0.0);
        assertThat(messages(score)).contains(
                "The record says it failed (result is \"failed\"), but no event made of it says Success is false.");
        assertThat(new OutcomesScorer().score(null, new Attempted(XsltStep.ELEMENT_TYPE, false, record,
                new StepResult(event(false), List.of()), null, null, FACTS, null), null).orElseThrow().value())
                .isEqualTo(1.0);
    }

    @Test
    void aParserIsNotJudged() {
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, true, LOGONS.getFirst(),
                new StepResult(LOGONS.getFirst(), List.of()), null, null, FACTS, null);

        assertThat(new OutcomesScorer().score(null, step, null)).isEmpty();
    }

    @Test
    void aTargetOtherThanEventLoggingIsNotJudged() {
        final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), DESCRIBES, LOGONS);
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, false, String.join("", LOGONS),
                new StepResult("<Events/>", List.of()), null, DESCRIBES, FACTS, rerun);
        final TargetSchema sightings = new TargetSchema(
                new DocRef(XmlSchemaDoc.TYPE, "schema-1", "sightings v2.4"), "sightings v2.4",
                "urn:sightings:2", "file://sightings-v2.4.xsd", "2.4", "Sightings", null);

        assertThat(new OutcomesScorer().score(null, step, sightings)).isEmpty();
    }

    @Test
    void itIsAGateInEveryPreset() {
        for (final CheckPreset preset : CheckPreset.values()) {
            assertThat(preset.settings())
                    .filteredOn(setting -> setting.getCheck() == Check.OUTCOMES)
                    .extracting(CheckSetting::getState)
                    .containsExactly(CheckState.GATE);
        }
    }

    private static Optional<Score> score(final String stylesheet, final List<String> records) {
        final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), stylesheet, records);
        final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, false, String.join("", records),
                new StepResult("<Events/>", List.of()), null, stylesheet, FACTS, rerun);
        return new OutcomesScorer().score(null, step, null);
    }

    private static List<String> messages(final Score score) {
        return score.diagnostics().stream().map(StoredError::getMessage).toList();
    }

    private static String stylesheet(final String outcome) {
        return """
                <xsl:stylesheet version="2.0" xmlns="event-logging:3" \
                xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xpath-default-namespace="records:2">
                  <xsl:template match="/records"><Events><xsl:apply-templates select="record"/></Events></xsl:template>
                  <xsl:template match="record"><Event><EventDetail><Authenticate><Action>Logon</Action>\
                %s</Authenticate></EventDetail></Event></xsl:template>
                </xsl:stylesheet>""".formatted(outcome);
    }

    private static String record(final String... namesAndValues) {
        final StringBuilder record = new StringBuilder("<records xmlns=\"records:2\"><record>");
        for (int i = 0; i < namesAndValues.length; i += 2) {
            record.append("<data name=\"").append(namesAndValues[i]).append("\" value=\"")
                    .append(namesAndValues[i + 1]).append("\"/>");
        }
        return record.append("</record></records>").toString();
    }

    private static String event(final Boolean success) {
        return "<Events xmlns=\"event-logging:3\"><Event><EventDetail><Authenticate><Action>Logon</Action>"
               + "<Outcome>" + (success == null
                       ? "<Description>failed</Description>"
                       : "<Success>" + success + "</Success>")
               + "</Outcome></Authenticate></EventDetail></Event></Events>";
    }
}
