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

package stroom.learningflow.scenario;

import stroom.learningflow.pack.DemoDocument;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Decision.Promoted;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.Stage;
import stroom.learningflow.stage.StageRun;
import stroom.processor.api.DeferTaskException;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// Tests that a relearning shows the model what its candidate fell short on, in another round, rather than
/// keeping the translation it was opened to replace.
///
/// In LF18N a firewall log's timestamps changed format, so the served parser read nothing and a relearning
/// was opened. Each candidate passed on the sample but missed two rule prefixes that lay beyond it, failed
/// completeness over the whole stream, and the relearning kept the translation that read nothing. The next
/// retry of the stream opened another relearning, which ended the same way: four sessions, about a million
/// tokens. A first learning already shows the model such records in another round; a relearning now does
/// too, and shows it the records of the corpus it falls short on as well, since the regression check holds
/// the new translation to the records in the old format. A relearning that still cannot finish parks for a
/// person.
///
/// The feed is a headerless CSV whose delimiter changes from commas to pipes, so that the learned parser
/// reads nothing of the drifted stream.
class TestScenario71ARelearningLearnsForWhatItFellShortOn {

    private static final String DOC = "doc-71";
    private static final String FEED = "DOOR-ACCESS";

    /// A headerless CSV of exactly four comma-separated fields.
    private static final String COMMAS = Scenarios.resource("csv-fields.ds3.xml");
    /// The same four fields separated by pipes.
    private static final String PIPES = COMMAS.replace("^([^,]+),([^,]+),([^,]+),([^,]+)$",
            "^([^|]+)\\|([^|]+)\\|([^|]+)\\|([^|]+)$");
    private static final String TRANSLATES_BOTH = Scenarios.resource("csv-logon.xsl");

    /// A transform that writes an event for a logon and nothing at all for anything else.
    private static final String LOGONS_ONLY = """
            <?xml version="1.0" encoding="UTF-8" ?>
            <xsl:stylesheet
                xmlns="event-logging:3"
                xpath-default-namespace="records:2"
                xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                version="2.0">
              <xsl:template match="records">
                <Events xsi:schemaLocation="event-logging:3 file://event-logging-v3.0.0.xsd" Version="3.0.0">
                  <xsl:apply-templates/>
                </Events>
              </xsl:template>
              <xsl:template match="record[data[@name='what']/@value != 'logon']"/>
              <xsl:template match="record">
                <Event>
                  <EventTime>
                    <TimeCreated><xsl:value-of select="data[@name='dt']/@value"/></TimeCreated>
                  </EventTime>
                  <EventSource>
                    <System><Name>Door Access</Name><Environment>Test</Environment></System>
                    <Generator>CSV</Generator>
                    <Device><Name><xsl:value-of select="data[@name='where']/@value"/></Name></Device>
                  </EventSource>
                  <EventDetail>
                    <TypeId>logon</TypeId>
                    <Authenticate>
                      <Action>Logon</Action>
                      <User><Id><xsl:value-of select="data[@name='who']/@value"/></Id></User>
                    </Authenticate>
                  </EventDetail>
                </Event>
              </xsl:template>
            </xsl:stylesheet>""";

    /// A sample that holds the first six records of a stream and no more.
    private static final int SIX_RECORDS = 270;

    @Test
    void recordsBeyondTheSampleAreShownInAnotherRoundAndTheRelearningIsPromoted() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc();
        scenarios.documents.put(doc);
        final Binding learned = learn(scenarios, doc, lines(6, ",", "logon"));
        // Six logons the sample holds, then two logoffs beyond it, all in the new format
        final Input drifted = stream(2L, lines(6, "|", "logon") + lines(2, "|", "logoff"));
        drift(scenarios, doc, learned, drifted);

        final Script relearn = relearning(scenarios, LOGONS_ONLY)
                .expect(QuestionMatcher.configuration("XSLTFilter")
                        .withFeedbackMentioning("Relearning, round 2")
                        .withFeedbackMentioning("records the sample did not hold")
                        .withFeedbackMentioning("logoff"))
                .reply(Scenarios.fenced(TRANSLATES_BOTH));
        assertThat(scenarios.worker(relearn).advance(10)).isEqualTo(1);
        final Recorded session = relearningSession(scenarios);
        assertThat(session.status()).describedAs(String.valueOf(session.decision()))
                .isEqualTo(AttemptStatus.PROMOTED);
        relearn.verifyExhausted();
    }

    @Test
    void recordsOfTheCorpusInTheOldFormatAreShownInAnotherRoundAndMustStillBeTranslated() {
        // The first learning was accepted on logoffs as well as logons, in the old format. The drifted stream
        // holds only logons, so a candidate that drops logoffs clears it, and only the corpus holds it to the
        // records the translation it replaces was accepted on
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc();
        scenarios.documents.put(doc);
        final Binding learned = learn(scenarios, doc, lines(4, ",", "logon") + lines(2, ",", "logoff"));
        final Input drifted = stream(2L, lines(6, "|", "logon"));
        drift(scenarios, doc, learned, drifted);

        final Script relearn = relearning(scenarios, LOGONS_ONLY)
                .expect(QuestionMatcher.configuration("XSLTFilter")
                        .withFeedbackMentioning("Relearning, round 2")
                        .withFeedbackMentioning("the translation it replaces was accepted on")
                        .withFeedbackMentioning("makes nothing of a record that yielded an event"))
                .reply(Scenarios.fenced(TRANSLATES_BOTH));
        assertThat(scenarios.worker(relearn).advance(10)).isEqualTo(1);
        final Recorded session = relearningSession(scenarios);
        assertThat(session.status()).describedAs(String.valueOf(session.decision()))
                .isEqualTo(AttemptStatus.PROMOTED);
        relearn.verifyExhausted();
    }

    @Test
    void aRelearningThatCannotFinishParksAndItsStreamOpensNoOtherSession() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc();
        scenarios.documents.put(doc);
        final Binding learned = learn(scenarios, doc, lines(6, ",", "logon"));
        // Three questions are within the budget; the fourth, the second round's, goes over it
        final LearningFlowDoc budgeted = doc.copy().tokenBudget(3L).build();
        scenarios.documents.put(budgeted);
        final Input drifted = stream(2L, lines(6, "|", "logon") + lines(2, "|", "logoff"));
        drift(scenarios, budgeted, learned, drifted);

        // The second round's question is never asked, because the budget is spent first
        final Script relearn = relearning(scenarios, LOGONS_ONLY).charging(1L);
        assertThat(scenarios.worker(relearn).advance(10)).isEqualTo(1);
        relearn.verifyExhausted();
        final Recorded session = relearningSession(scenarios);
        assertThat(session.status())
                .describedAs("parked for a person, not abandoned: " + session.decision())
                .isEqualTo(AttemptStatus.PARKED);
        assertThat(String.valueOf(session.decision()))
                .describedAs("the budget ran out on the second round's question")
                .contains("Ran out of tokens", "question 4");

        // The stream is retried, the translation still reads none of it, and no other session is opened
        assertThatThrownBy(() -> task(scenarios).stream(budgeted, Scenarios.LEARNER, learned, drifted,
                new TextSink()))
                .isInstanceOf(DeferTaskException.class);
        assertThat(scenarios.attempts.forDocument(DOC, 10))
                .describedAs("the first learning and the parked relearning")
                .hasSize(2);
    }

    /// Learns the comma-separated feed from a first stream, and checks that it was promoted.
    private static Binding learn(final Scenarios scenarios, final LearningFlowDoc doc, final String data) {
        final Script script = scenarios.script(COMMAS, TRANSLATES_BOTH)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(COMMAS))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(TRANSLATES_BOTH));
        final StageRun run = scenarios.process(script, doc, stream(1L, data)).learned();
        script.verifyExhausted();
        assertThat(run.decision()).describedAs(run.decision().toString()).isInstanceOf(Promoted.class);
        return ((Promoted) run.decision()).binding();
    }

    /// Serves the drifted stream, which the learned parser cannot read: it is deferred and a relearning is
    /// opened for the worker.
    private static void drift(final Scenarios scenarios,
                              final LearningFlowDoc doc,
                              final Binding learned,
                              final Input drifted) {
        scenarios.inputs.put(drifted);
        assertThatThrownBy(() -> task(scenarios).stream(doc, Scenarios.LEARNER, learned, drifted,
                new TextSink()))
                .isInstanceOf(DeferTaskException.class)
                .hasMessageContaining("The parser read no records from this stream");
        assertThat(scenarios.attempts.forDocument(DOC, 10).stream()
                .filter(attempt -> attempt.status() == AttemptStatus.AWAITING_MODEL))
                .describedAs("a relearning is opened for the worker")
                .hasSize(1);
    }

    /// The relearning's first round: the chain, a parser for the pipes, and the given transform.
    private static Script relearning(final Scenarios scenarios, final String transform) {
        return scenarios.script(PIPES, transform)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(PIPES))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(transform));
    }

    /// The relearning session: the newest of the document's sessions.
    private static Recorded relearningSession(final Scenarios scenarios) {
        final List<Recorded> sessions = scenarios.attempts.forDocument(DOC, 10);
        return sessions.stream()
                .max((a, b) -> Long.compare(a.id(), b.id()))
                .orElseThrow();
    }

    private static Stage task(final Scenarios scenarios) {
        return scenarios.stage(document -> Script.of(), scenarios.learnerBindings);
    }

    private static LearningFlowDoc doc() {
        return DemoDocument.configure(Scenarios.document())
                .uuid(DOC)
                .name("door")
                .heldOutFraction(0.0)
                .sampleSizeLimit(SIX_RECORDS)
                .build();
    }

    /// @param count     How many lines to write.
    /// @param delimiter What separates the fields.
    /// @param what      The action each line records.
    /// @return The lines, one record each.
    private static String lines(final int count, final String delimiter, final String what) {
        final StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) {
            text.append("2020-06-17T08:").append(String.format("%02d", i)).append(":00.000Z")
                    .append(delimiter).append("user").append(i)
                    .append(delimiter).append("office")
                    .append(delimiter).append(what).append('\n');
        }
        return text.toString();
    }

    private static Input stream(final long id, final String data) {
        return new Input(id, FEED, "Raw Events", Map.of(), data, "pipeline-1");
    }
}
