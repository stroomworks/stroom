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

import stroom.learningflow.fragment.ServedStream;
import stroom.learningflow.learning.FlowExamples;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.FlowExample;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.shared.TransformLanguage;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Decision.Bound;
import stroom.learningflow.stage.Decision.Promoted;
import stroom.learningflow.stage.Decision.Sentinel;
import stroom.learningflow.stage.Deferrals.Deferral;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.Stage;
import stroom.learningflow.stage.StageRun;
import stroom.pipeline.errorhandler.ProcessException;
import stroom.processor.api.DeferTaskException;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// Tests what happens when a translation learned as a mapping meets a code its sample did not show.
///
/// The fixed-width sign-on log is learned with a table for the two actions its sample holds. A later
/// stream holds a third, `CHGPASS`. The compiled stylesheet marks that record unexpected rather than
/// guessing what it means, so serving holds the stream at that record, marks the learner for relearning and
/// opens a session. The session is shown why, the model adds a row for the new action, and the new
/// translation is promoted and serves the held stream.
class TestScenario67AnUnseenCodeIsRelearned {

    private static final String SIX = Scenarios.resource("fixed-width.ds3.xml");
    private static final String XSLT = Scenarios.resource("fixed-width.xsl");
    private static final String LOG = Scenarios.resource("fixed-width.log");
    private static final String FEED = "MAINFRAME-SIGNON";
    /// The hand-written fixed-width mapping.
    private static final String MAPPING = resource("/stroom/learningflow/mapping/fixed-width.mapping.json");
    /// The mapping with a row for the new action.
    private static final String WITH_CHGPASS = MAPPING.replace("\"LOGOFF\": \"Logoff\"",
            "\"LOGOFF\": \"Logoff\", \"CHGPASS\": \"ChangePassword\"");
    /// The log with its first record's action one the sample did not hold.
    private static final String NEW_ACTION = LOG.replaceFirst("LOGON   ", "CHGPASS ");
    /// The mapping with a kind for sign-ons and sign-offs, so that another action matches no kind.
    private static final String KINDS = MAPPING
            .replace("    \"EventDetail/Authenticate/Action\": \"$authAction\",\n", "")
            .replaceFirst("\n}\\s*$", Matcher.quoteReplacement(",\n  \"kinds\": [" + kind("signOn",
                    "$action = 'LOGON' or $action = 'LOGOFF'", "$authAction") + "]\n}\n"));
    /// The mapping with a kind for the new action as well.
    private static final String WITH_KIND = KINDS.replace("]\n}\n", ", " + kind("passwordChange",
            "$action = 'CHGPASS'", "'ChangePassword'") + "]\n}\n");
    /// The log with its last record's action one the sample did not hold, beyond the learning prefix.
    private static final String LAST_NEW_ACTION = LOG.replaceFirst("LOGON   (DENIED  REVOKED\\s*)$",
            "CHGPASS $1");
    /// A sample size that holds the first ten records, all sign-ons and sign-offs.
    private static final int TEN_RECORDS = 600;

    @Test
    void aStreamHoldingACodeTheMappingWasNotShownIsHeldRelearnedAndThenServed() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc();
        scenarios.documents.put(doc);
        final Binding learned = learn(scenarios, doc, MAPPING);
        final Script silent = Script.of();
        final Input stream = new Input(2L, FEED, "Raw Events", Map.of(), NEW_ACTION, "pipeline-1");
        scenarios.inputs.put(stream);

        // Served, the record with the new action stops the stream, whatever the document's checks say
        final StageRun bound = task(scenarios, silent).decide(doc, Scenarios.LEARNER, stream);
        assertThat(bound.decision()).describedAs(bound.decision().toString()).isInstanceOf(Bound.class);
        assertThatThrownBy(() -> task(scenarios, silent).stream(doc, Scenarios.LEARNER, learned, stream,
                new TextSink()))
                .isInstanceOf(DeferTaskException.class)
                .hasMessageContaining("Record 1 fell short of the bar")
                .hasMessageContaining("table authAction has no row for \"CHGPASS\"");
        final Deferral row = scenarios.deferrals.of(Scenarios.LEARNER, 2L).orElseThrow();
        assertThat(row.failedAgainst()).isEqualTo(learned.getSnapshot());
        assertThat(row.reason()).contains("CHGPASS");
        assertThat(scenarios.states.relearnReason(Scenarios.LEARNER)).isPresent();
        final List<Recorded> opened = scenarios.attempts.forDocument(doc.getUuid(), 10).stream()
                .filter(attempt -> attempt.status() == AttemptStatus.AWAITING_MODEL)
                .toList();
        assertThat(opened).describedAs("a session is opened for the worker").hasSize(1);
        assertThat(silent.asked()).describedAs("no model call in the task").isEmpty();

        // The worker relearns: the model is told which table and value, and adds a row for it
        // and is shown the mapping it is replacing, so that it can add the row and keep the rest
        final Script relearn = script(scenarios, WITH_CHGPASS, "table authAction has no row for \"CHGPASS\"",
                MAPPING);
        assertThat(scenarios.worker(relearn).advance(10)).isEqualTo(1);
        relearn.verifyExhausted();
        assertThat(scenarios.attempts.byId(opened.getFirst().id()).orElseThrow().status())
                .isEqualTo(AttemptStatus.PROMOTED);

        // The held stream is served by the new translation
        final StageRun again = task(scenarios, silent).decide(doc, Scenarios.LEARNER, stream);
        assertThat(again.decision()).describedAs(again.decision().toString()).isInstanceOf(Bound.class);
        final TextSink sink = new TextSink();
        final ServedStream served = task(scenarios, silent).stream(doc, Scenarios.LEARNER,
                ((Bound) again.decision()).binding(), stream, sink);
        assertThat(served.clear()).isTrue();
        assertThat(served.records()).isEqualTo(30);
        assertThat(sink.text()).contains("<Action>ChangePassword</Action>").doesNotContain("Unexpected");
    }

    /// A person stopped learning while the translation was in use. A stream it falls short on is errored with
    /// their reason rather than held: nothing waits for it, no session is opened and the learner isn't
    /// marked to learn again.
    @Test
    void aStreamTheTranslationFallsShortOnErrorsOnceLearningIsStopped() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc();
        scenarios.documents.put(doc);
        final Binding learned = learn(scenarios, doc, MAPPING);
        scenarios.supervisorActions().giveUp(doc, Scenarios.LEARNER, "The feed is retired", "jo");
        final Script silent = Script.of();
        final Input stream = new Input(2L, FEED, "Raw Events", Map.of(), NEW_ACTION, "pipeline-1");
        scenarios.inputs.put(stream);

        final StageRun bound = task(scenarios, silent).decide(doc, Scenarios.LEARNER, stream);
        assertThat(bound.decision()).describedAs("what serves goes on serving").isInstanceOf(Bound.class);
        assertThatThrownBy(() -> task(scenarios, silent).stream(doc, Scenarios.LEARNER, learned, stream,
                new TextSink()))
                .isInstanceOf(ProcessException.class)
                .isNotInstanceOf(DeferTaskException.class)
                .hasMessageContaining("Given up by jo: The feed is retired");
        assertThat(scenarios.deferrals.of(Scenarios.LEARNER, 2L)).describedAs("nothing waits").isEmpty();
        assertThat(scenarios.states.relearnReason(Scenarios.LEARNER)).isEmpty();
        assertThat(scenarios.attempts.forDocument(doc.getUuid(), 10))
                .describedAs("no session opened")
                .noneMatch(attempt -> attempt.status() == AttemptStatus.AWAITING_MODEL);
        assertThat(silent.asked()).isEmpty();
    }

    /// A stream the translation fell short on was held before a person stopped learning. Stopping learning
    /// wakes it, and it is errored with their reason rather than held again behind another session.
    @Test
    void aStreamHeldBeforeLearningIsStoppedErrorsWhenItIsTriedAgain() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc();
        scenarios.documents.put(doc);
        final Binding learned = learn(scenarios, doc, MAPPING);
        final Script silent = Script.of();
        final Input stream = new Input(2L, FEED, "Raw Events", Map.of(), NEW_ACTION, "pipeline-1");
        scenarios.inputs.put(stream);
        assertThatThrownBy(() -> task(scenarios, silent).stream(doc, Scenarios.LEARNER, learned, stream,
                new TextSink()))
                .isInstanceOf(DeferTaskException.class);
        assertThat(scenarios.deferrals.of(Scenarios.LEARNER, 2L)).isPresent();
        // The session opened for it is closed by the worker once learning is stopped
        scenarios.supervisorActions().giveUp(doc, Scenarios.LEARNER, "The feed is retired", "jo");
        scenarios.worker(silent).advance(10);

        final StageRun again = task(scenarios, silent).decide(doc, Scenarios.LEARNER, stream);

        assertThat(again.decision()).describedAs(again.decision().toString()).isInstanceOf(Sentinel.class);
        assertThat(((Sentinel) again.decision()).reason()).contains("Given up by jo: The feed is retired");
        assertThat(scenarios.deferrals.of(Scenarios.LEARNER, 2L)).describedAs("nothing waits").isEmpty();
        assertThat(scenarios.attempts.forDocument(doc.getUuid(), 10))
                .describedAs("no session opened")
                .noneMatch(attempt -> attempt.status() == AttemptStatus.AWAITING_MODEL);
        assertThat(silent.asked()).isEmpty();
    }

    @Test
    void aRecordBeyondTheSampleThatNeedsANewKindIsRelearnedWithThatKind() {
        // The held record lies beyond the learning prefix, so the sample the relearning session validates
        // against does not hold it; the kind written for it must still count as seen
        assertThat(KINDS).contains("\"signOn\"")
                .doesNotContain("\"EventDetail/Authenticate/Action\": \"$authAction\",");
        assertThat(WITH_KIND).contains("\"passwordChange\"");
        assertThat(LAST_NEW_ACTION).endsWith("CHGPASS DENIED  REVOKED\n");
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc().copy().sampleSizeLimit(TEN_RECORDS).build();
        scenarios.documents.put(doc);
        final Binding learned = learn(scenarios, doc, KINDS);
        final Script silent = Script.of();
        final Input stream = new Input(2L, FEED, "Raw Events", Map.of(), LAST_NEW_ACTION, "pipeline-1");
        scenarios.inputs.put(stream);

        assertThatThrownBy(() -> task(scenarios, silent).stream(doc, Scenarios.LEARNER, learned, stream,
                new TextSink()))
                .isInstanceOf(DeferTaskException.class)
                .hasMessageContaining("Record 30 fell short of the bar");

        final Script relearn = script(scenarios, WITH_KIND, null, KINDS);
        assertThat(scenarios.worker(relearn).advance(10)).isEqualTo(1);
        relearn.verifyExhausted();

        final StageRun again = task(scenarios, silent).decide(doc, Scenarios.LEARNER, stream);
        assertThat(again.decision()).describedAs(again.decision().toString()).isInstanceOf(Bound.class);
        final TextSink sink = new TextSink();
        final ServedStream served = task(scenarios, silent).stream(doc, Scenarios.LEARNER,
                ((Bound) again.decision()).binding(), stream, sink);
        assertThat(served.clear()).isTrue();
        assertThat(served.records()).isEqualTo(30);
        assertThat(sink.text()).contains("<Action>ChangePassword</Action>").doesNotContain("Unexpected");
    }

    @Test
    void aRelearningParkedAfterItsFirstAnswersIsStillHeldToTheRecordsBeyondTheSampleWhenResumed() {
        // The relearning parks for its budget after the chain and parser are answered; resumed, it replays them
        // and must still validate the kind against the held record, or the mapping would be refused
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc().copy().sampleSizeLimit(TEN_RECORDS).build();
        scenarios.documents.put(doc);
        final Binding learned = learn(scenarios, doc, KINDS);
        final LearningFlowDoc budgeted = doc.copy().tokenBudget(1L).build();
        scenarios.documents.put(budgeted);
        final Script silent = Script.of();
        final Input stream = new Input(2L, FEED, "Raw Events", Map.of(), LAST_NEW_ACTION, "pipeline-1");
        scenarios.inputs.put(stream);
        assertThatThrownBy(() -> task(scenarios, silent).stream(budgeted, Scenarios.LEARNER, learned, stream,
                new TextSink()))
                .isInstanceOf(DeferTaskException.class);

        final Script firstAnswers = scenarios.script(SIX, XSLT).charging(1L)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(SIX));
        assertThat(scenarios.worker(firstAnswers).advance(10)).isEqualTo(1);
        firstAnswers.verifyExhausted();
        final Recorded parked = scenarios.attempts.forDocument(doc.getUuid(), 10).stream()
                .filter(attempt -> attempt.status() == AttemptStatus.PARKED)
                .findFirst()
                .orElseThrow();

        scenarios.supervisorActions().grant(budgeted, parked.id(), 10L, 0L);
        final Script resumed = scenarios.script(SIX, XSLT).charging(1L)
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(WITH_KIND));
        assertThat(scenarios.worker(resumed).advance(10)).isEqualTo(1);
        resumed.verifyExhausted();
        assertThat(scenarios.attempts.byId(parked.id()).orElseThrow().status())
                .describedAs(String.valueOf(scenarios.attempts.byId(parked.id()).orElseThrow().decision()))
                .isEqualTo(AttemptStatus.PROMOTED);
    }

    private static String kind(final String name, final String when, final String action) {
        return "{\"name\": \"" + name + "\", \"when\": \"" + when + "\", \"event\": "
               + "{\"EventDetail/Authenticate/Action\": \"" + action + "\"}}";
    }

    private static Binding learn(final Scenarios scenarios, final LearningFlowDoc doc, final String mapping) {
        final Script script = script(scenarios, mapping, null, null);
        final StageRun run = scenarios.process(script, doc, new Input(1L, FEED, "Raw Events", Map.of(), LOG))
                .learned();
        script.verifyExhausted();
        assertThat(run.decision()).describedAs(run.decision().toString()).isInstanceOf(Promoted.class);
        return ((Promoted) run.decision()).binding();
    }

    /// The model's answers: the chain, the splitter and the mapping. Where `told` is given, the mapping is
    /// only given to a question that says it, and where `replaced` is given, only to one that shows that
    /// mapping as the one to improve on.
    private static Script script(final Scenarios scenarios,
                                 final String mapping,
                                 final String told,
                                 final String replaced) {
        QuestionMatcher transform = QuestionMatcher.configuration("XSLTFilter");
        if (told != null) {
            transform = transform.withFeedbackMentioning(told);
        }
        if (replaced != null) {
            transform = transform.withPreviousConfiguration(replaced);
        }
        return scenarios.script(SIX, XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(SIX))
                .expect(transform).reply(Scenarios.fenced(mapping));
    }

    private static Stage task(final Scenarios scenarios, final Script silent) {
        return scenarios.stage(document -> silent, scenarios.learnerBindings);
    }

    private static LearningFlowDoc doc() {
        return Scenarios.document()
                .uuid("doc-67")
                .name("mainframe-sign-on-relearned")
                .learningMode(LearningMode.AUTOMATIC)
                .flow(FlowExamples.flow(FlowExample.DIRECT))
                .allowedElements(List.of("DSParser", "XSLTFilter"))
                .minRecordsToLearn(5)
                .heldOutFraction(0.0)
                .transformLanguage(TransformLanguage.MAPPING)
                .targetSchema(Scenarios.eventLoggingSchemaRef())
                .build();
    }

    private static String resource(final String name) {
        try (InputStream in = TestScenario67AnUnseenCodeIsRelearned.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("No resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
