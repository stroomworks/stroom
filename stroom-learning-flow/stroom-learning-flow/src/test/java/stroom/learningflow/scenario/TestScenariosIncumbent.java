/*
 * Copyright 2016-2026 Crown Copyright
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

import stroom.learningflow.learning.FlowExamples;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.BusinessRulesParameters;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.ExtractionQualityParameters;
import stroom.learningflow.shared.FlowExample;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.shared.XPathAssertion;
import stroom.learningflow.shared.YieldBasis;
import stroom.learningflow.shared.YieldParameters;
import stroom.learningflow.stage.Decision.Bound;
import stroom.learningflow.stage.Decision.Parked;
import stroom.learningflow.stage.Decision.Promoted;
import stroom.learningflow.stage.Decision.Rebound;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.StageRun;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests a bound learner relearning while its existing binding (the incumbent) keeps serving.
///
/// A candidate that does well on the learning sample but falls short on the rest of the stream is not
/// promoted, and nor is one that is worse on a record the binding was accepted on. A candidate that passes
/// both replaces the incumbent's fragment content under the same binding.
///
/// The incumbent is the expected transform with an empty device name, a field the document requires, so it
/// scores well but not perfectly and its records still clear the bar. A person marks the learner for
/// relearning, as the Supervisor's serving list would lead them to, and the learner's next stream opens the
/// session while the incumbent serves it.
class TestScenariosIncumbent {

    private static final String FOUR_FIELDS = Scenarios.resource("csv-fields.ds3.xml");
    private static final String XSLT = Scenarios.resource("csv-logon.xsl");
    private static final String DEVICE_NAME =
            "          <Name><xsl:value-of select=\"data[@name='where']/@value\"/></Name>";
    private static final String SOURCE_USER = String.join("\n",
            "        <User>",
            "          <Id><xsl:value-of select=\"data[@name='who']/@value\"/></Id>",
            "        </User>",
            "      </EventSource>");
    private static final String AUTHENTICATE_USER = String.join("\n",
            "          <User>",
            "            <Id><xsl:value-of select=\"data[@name='who']/@value\"/></Id>",
            "          </User>",
            "        </Authenticate>");
    /// The expected transform with an empty device name. It is schema-valid (the 3.0.0 schema needs a
    /// `Device` element) but lacks a field the document requires.
    private static final String V1 = CsvLines.replacing(XSLT, DEVICE_NAME, "          <Name/>");
    private static final String DOC = "doc-1";

    private static LearningFlowDoc doc() {
        return Scenarios.document()
                .uuid(DOC)
                .name("door-access")
                .learningMode(LearningMode.AUTOMATIC)
                .flow(FlowExamples.flow(FlowExample.TARGET_FIRST))
                .allowedElements(List.of("DSParser", "XSLTFilter"))
                .minRecordsToLearn(5)
                .relearnThreshold(0.95)
                .checks(List.of(
                        new CheckSetting(Check.COMPILE, CheckState.GATE, 1.0, null),
                        new CheckSetting(Check.COVERAGE, CheckState.ADVICE, 0.9, null),
                        new CheckSetting(Check.YIELD, CheckState.ADVICE, 0.5,
                                new YieldParameters(1.0, YieldBasis.RECORDS)),
                        CheckSetting.of(Check.WHOLENESS, CheckState.GATE),
                        new CheckSetting(Check.CONFORMANCE, CheckState.GATE, 1.0, null),
                        new CheckSetting(Check.QUALITY, CheckState.ADVICE, 0.7,
                                new ExtractionQualityParameters(false,
                                                List.of("EventSource/User/Id", "EventSource/Device/Name"))),
                        new CheckSetting(Check.RULES, CheckState.GATE, 0.5,
                                new BusinessRulesParameters(List.of(new XPathAssertion(
                                                "interactive events name the user",
                                                "not(EventDetail/Authenticate) "
                                                + "or EventDetail/Authenticate/User/Id[normalize-space(.) != '']")),
                                                true)),
                        CheckSetting.of(Check.PRESERVATION, CheckState.GATE),
                        CheckSetting.of(Check.FIDELITY, CheckState.GATE),
                        CheckSetting.of(Check.REGRESSION, CheckState.GATE)))
                .build();
    }

    private static Input stream(final long id, final String data) {
        return new Input(id, "DOOR-ACCESS", "Raw Events", Map.of("Format", "CSV"), data);
    }

    private static Script learning(final Scenarios scenarios, final String xslt) {
        return scenarios.script(FOUR_FIELDS, xslt)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(FOUR_FIELDS))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(xslt));
    }

    /// Adds to a relearning's script its second round, in which the candidate is shown what it fell short on
    /// and the model answers with the same transform. Each question costs a token, so under [#budgeted] the
    /// walk runs out at the question after it and the session parks with no candidate.
    ///
    /// @param script    The relearning's script, up to its first transform.
    /// @param xslt      The transform the model answers with again.
    /// @param shortfall What the second round's feedback says the candidate fell short on.
    /// @return The script.
    private static Script askedAgain(final Script script, final String xslt, final String shortfall) {
        return script.charging(1L)
                .expect(QuestionMatcher.configuration("XSLTFilter")
                        .withFeedbackMentioning("Relearning, round 2")
                        .withFeedbackMentioning(shortfall))
                .reply(Scenarios.fenced(xslt));
    }

    /// Gives a document a budget of five tokens, enough for the questions [#askedAgain] answers and no more.
    private static LearningFlowDoc budgeted(final Scenarios scenarios, final LearningFlowDoc doc) {
        final LearningFlowDoc budgeted = doc.copy().tokenBudget(5L).build();
        scenarios.documents.put(budgeted);
        return budgeted;
    }

    /// Builds a transform that names the user, at the source and on the logon, only for records matching the
    /// predicate. Tests use it to make a transform that is right on the records it was shown and wrong on
    /// others.
    private static String userOnlyWhen(final String stylesheet, final String predicate) {
        final String source = CsvLines.replacing(stylesheet, SOURCE_USER, String.join("\n",
                "        <xsl:if test=\"" + predicate + "\">",
                "        <User>",
                "          <Id><xsl:value-of select=\"data[@name='who']/@value\"/></Id>",
                "        </User>",
                "        </xsl:if>",
                "      </EventSource>"));
        return CsvLines.replacing(source, AUTHENTICATE_USER, String.join("\n",
                "          <User>",
                "            <Id><xsl:if test=\"" + predicate + "\">"
                + "<xsl:value-of select=\"data[@name='who']/@value\"/></xsl:if></Id>",
                "          </User>",
                "        </Authenticate>"));
    }

    /// Learns v1, serves one stream with it, and then marks the learner for relearning by hand, as a person
    /// would on seeing v1 score below the relearn threshold.
    ///
    /// @return The run that served the second stream, whose document later runs use.
    private static StageRun incumbentMarked(final Scenarios scenarios, final String users) {
        final Script script = learning(scenarios, V1);
        final StageRun learned = scenarios.process(script, doc(), stream(1, CsvLines.lines(7, users, 0))).learned();
        script.verifyExhausted();
        assertThat(learned.decision()).isInstanceOf(Promoted.class);
        final double v1Score = ((Promoted) learned.decision()).score();
        assertThat(v1Score).describedAs("the flawed incumbent").isLessThan(1.0);

        final Script silent = Script.of();
        final StageRun served = scenarios.process(silent, learned.doc(), stream(2, CsvLines.lines(7, users,
                0))).learned();
        assertThat(served.decision()).isInstanceOf(Bound.class);
        assertThat(silent.asked()).isEmpty();
        // The score is shown in the Supervisor's list but does not trigger relearning itself: a person marks
        // the learner after reading it.
        scenarios.states.markForRelearning(Scenarios.LEARNER, DOC,
                "Scored " + v1Score + " below the threshold: improve it");
        assertThat(scenarios.states.relearnReason(Scenarios.LEARNER)).isPresent();
        return served;
    }

    @Test
    void scenario8ACandidateBetterOnTheSampleButWorseOnTheStreamIsNotPromoted() {
        final Scenarios scenarios = new Scenarios();
        final StageRun marked = incumbentMarked(scenarios, "user");
        final Binding v1 = scenarios.learnerBindings.forLearner(Scenarios.LEARNER).get(0);

        // v2 names the user for everyone but user6 (the one record in the held-out fifth of a seven-line
        // stream) and, like v1, has no device, so it passes every threshold on the six records it is shown.
        // It is not compared with v1's score. Instead, over all seven records it is held to the bar it would
        // be served to, and user6's record falls short of it.
        final String v2 = userOnlyWhen(V1, "not(data[@name='who']/@value = 'user6')");
        // It is shown user6's record and asked again, answers with v2 once more, and the budget runs out. The
        // session parks for a person, and v1 goes on serving.
        final Script relearn = askedAgain(learning(scenarios, v2), v2,
                "failed the gates that judge records on 1 record of the stream");
        final StageRun run = scenarios.process(relearn, budgeted(scenarios, marked.doc()), stream(3,
                CsvLines.lines(7, "user", 0))).learned();
        relearn.verifyExhausted();

        assertThat(run.decision()).isInstanceOf(Parked.class);
        assertThat(((Parked) run.decision()).reason()).startsWith("Ran out of tokens");
        assertThat(scenarios.learnerBindings.forLearner(Scenarios.LEARNER)).containsExactly(v1);
        assertThat(scenarios.stores.pipelines.list()).describedAs("v2's documents were not written").hasSize(1);
        assertThat(scenarios.stores.xslts.list()).hasSize(1);
    }

    @Test
    void scenario8ACandidateWorseOnAnAcceptedRecordIsNotPromoted() {
        // v1 was accepted on a stream of users, and the relearning stream is of staff. v2 names the user only
        // for staff, so it does well on the stream it is judged on and would be promoted on that alone, but
        // it falls short of the bar on the records v1 was accepted on.
        final Scenarios scenarios = new Scenarios();
        final StageRun marked = incumbentMarked(scenarios, "user");
        final Binding v1 = scenarios.learnerBindings.forLearner(Scenarios.LEARNER).get(0);
        assertThat(scenarios.regressionSet.accepted(v1.getUuid())).hasSize(6);

        final String v2 = userOnlyWhen(XSLT, "starts-with(data[@name='who']/@value, 'staff')");
        // It is shown the records v1 was accepted on and asked again, answers with v2 once more, and the
        // budget runs out. The session parks for a person, and v1 goes on serving.
        final Script relearn = askedAgain(learning(scenarios, v2), v2,
                "the translation it replaces was accepted on");
        final StageRun run = scenarios.process(relearn, budgeted(scenarios, marked.doc()), stream(3,
                CsvLines.lines(7, "staff", 0))).learned();
        relearn.verifyExhausted();

        assertThat(run.decision()).isInstanceOf(Parked.class);
        assertThat(((Parked) run.decision()).reason()).startsWith("Ran out of tokens");
        assertThat(scenarios.learnerBindings.forLearner(Scenarios.LEARNER)).containsExactly(v1);
        assertThat(scenarios.stores.xslts.list()).hasSize(1);
    }

    @Test
    void scenario9ABetterCandidateReplacesTheIncumbent() {
        final Scenarios scenarios = new Scenarios();
        final StageRun marked = incumbentMarked(scenarios, "user");
        final Binding v1 = scenarios.learnerBindings.forLearner(Scenarios.LEARNER).get(0);

        final Script relearn = learning(scenarios, XSLT);
        final StageRun run = scenarios.process(relearn, marked.doc(), stream(3, CsvLines.lines(7, "user",
                0))).learned();
        relearn.verifyExhausted();

        assertThat(run.decision()).isInstanceOf(Rebound.class);
        final Rebound rebound = (Rebound) run.decision();
        assertThat(rebound.incumbent()).isEqualTo(v1);
        assertThat(rebound.score()).isEqualTo(1.0);
        final Binding v2 = rebound.binding();
        assertThat(v2.getUuid()).isEqualTo(v1.getUuid());
        assertThat(v2.getPipeline())
                .describedAs("the same fragment, edited in place (A58)")
                .isEqualTo(v1.getPipeline());
        assertThat(v2.getSnapshot()).describedAs("under a new snapshot (A61)").isNotEqualTo(v1.getSnapshot());
        assertThat(v2.getScore()).isEqualTo(1.0);
        assertThat(v2.getPromotedTimeMs()).isEqualTo(Scenarios.NOW.toEpochMilli());
        assertThat(scenarios.learnerBindings.forLearner(Scenarios.LEARNER)).containsExactly(v2);
        // One fragment and one stylesheet per learner, edited in place as the learner relearns. What ran
        // before is kept by the earlier snapshot, not by a separate document.
        assertThat(scenarios.stores.pipelines.list()).hasSize(1);
        assertThat(scenarios.stores.xslts.list()).hasSize(1);
        assertThat(scenarios.snapshots.forBinding(v1.getUuid())).hasSize(2);
        assertThat(scenarios.regressionSet.accepted(v1.getUuid())).hasSizeGreaterThan(6);
    }
}
