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

import stroom.learningflow.extraction.ExtractionCorpus.Golden;
import stroom.learningflow.learning.Question;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.shared.PromotionMode;
import stroom.learningflow.shared.QuestionKind;
import stroom.learningflow.shared.StepOutcome;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Attempts.Turn;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.Stage;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// Tests revising a translation from a person's review of its records (the Review tab), through
/// [Stage#revise] and the worker that carries the revision on.
///
/// The translation learned here writes `Logoff` for every record whose action isn't `logon`, so a failed
/// logon becomes a valid event that says something false. Every check passes it, which is why a person
/// marks it; the revision must then write something else for it.
class TestReviseATranslationFromItsRecords {

    private static final String FEED = "DOOR-ACCESS";
    /// The draft's stylesheet: it writes a failed logon's failure, but as a logoff.
    private static final String XSLT = Scenarios.resource("csv-logon.xsl").replace("</Authenticate>", """
                    <xsl:if test="data[@name='what']/@value = 'failed'">
                      <Outcome><Success>false</Success></Outcome>
                    </xsl:if>
                  </Authenticate>""");
    private static final Golden CSV = Scenarios.corpus("001_csv_with_header");
    private static final String FAILED = "2020-06-17T08:15:00.000Z,amy,office,failed";
    /// The record the person marks: the failed logon, which is the stream's seventh record.
    private static final int FAILED_RECORD = 7;
    /// The stylesheet as the person wants it: a failed logon is a logon that failed, not a logoff.
    private static final String FIXED = XSLT.replace("""
                          <xsl:otherwise>Logoff</xsl:otherwise>""", """
                          <xsl:when test="data[@name='what']/@value = 'failed'">Logon</xsl:when>
                          <xsl:otherwise>Logoff</xsl:otherwise>""");
    private static final String NOTE = "A failed logon is a logon that failed, not a logoff.";
    private static final String REVIEW_PASSES = """
            {"verdict": "pass", "summary": "Each logon is one Authenticate event.", "objections": []}""";
    private static final String REVIEW_OBJECTS = """
            {"verdict": "fail", "summary": "The outcome is invented.",
             "objections": [{"record": 2, "event": 1, "category": "invented", "blocking": true,
                             "text": "Success is written as true, but the record states no outcome."}]}""";

    @Test
    void aRevisionOfADraftReplacesItOnceACandidateTranslatesTheMarkedRecordDifferently() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc(PromotionMode.REVIEW);
        final Binding draft = learn(scenarios, doc);
        assertThat(draft.isDraft()).isTrue();
        final long draftAttempt = attemptOf(scenarios, draft);

        // The first candidate is the draft's own stylesheet, which the gate refuses for writing what the
        // person marked as wrong; the second translates the failed logon as a logon.
        final Script revising = scenarios.script(CSV.configuration(), XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(CSV.configuration()))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(XSLT))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(FIXED));
        final Input reviewed = reviewedStream(scenarios);
        scenarios.stage(revising, scenarios.learnerBindings)
                .revise(doc, draft, reviewed, List.of(FAILED_RECORD), NOTE, "jo");

        assertThat(revising.asked())
                .describedAs("asking only opens the attempt; the worker asks the model")
                .isEmpty();
        final Recorded opened = scenarios.attempts.open(Scenarios.LEARNER, Scenarios.NOW.toEpochMilli())
                .orElseThrow();
        assertThat(opened.attempt().isRevision()).isTrue();
        assertThat(opened.attempt().isImprovement()).isFalse();
        assertThat(opened.attempt().inputId())
                .describedAs("a revision learns from the stream the person reviewed")
                .isEqualTo(reviewed.id());
        assertThat(scenarios.flaggedRecords.of(opened.id()))
                .describedAs("the marked record is kept with the attempt, with what the draft wrote for it")
                .singleElement()
                .satisfies(flagged -> {
                    assertThat(flagged.number()).isEqualTo(FAILED_RECORD);
                    assertThat(flagged.record()).contains("failed");
                    assertThat(flagged.output()).contains("<Action>Logoff</Action>");
                });

        assertThat(scenarios.worker(revising).advance(10))
                .describedAs("the worker carries the revision on, even though a draft awaits review: it is "
                             + "that draft's revision")
                .isEqualTo(1);
        revising.verifyExhausted();

        final List<Question> asked = revising.asked();
        assertThat(asked.get(0).feedback()).extracting(StoredError::getMessage)
                .describedAs("the model is told what is being revised, and shown the record and what was written")
                .anyMatch(message -> message.contains("Revising the draft translation"))
                .anyMatch(message -> message.contains("Record 7 was marked as translated wrongly")
                                     && message.contains("<Action>Logoff</Action>"));
        assertThat(asked.get(3).feedback()).extracting(StoredError::getMessage)
                .describedAs("a candidate that writes what the person marked is refused, however well it scores")
                .anyMatch(message -> message.contains("writes exactly what the person marked as wrong"));

        final List<Binding> bindings = scenarios.learnerBindings.forLearner(Scenarios.LEARNER);
        assertThat(bindings)
                .describedAs("the revision replaced the draft")
                .singleElement()
                .satisfies(binding -> {
                    assertThat(binding.isDraft()).isTrue();
                    assertThat(binding.getUuid()).isNotEqualTo(draft.getUuid());
                });
        assertThat(scenarios.states.draftAwaiting(Scenarios.LEARNER))
                .describedAs("and awaits review in its place")
                .contains(bindings.get(0).getUuid());
        assertThat(scenarios.attempts.byId(draftAttempt).orElseThrow().status())
                .describedAs("the draft a person found fault with is recorded as rejected")
                .isEqualTo(AttemptStatus.REJECTED);
        assertThat(scenarios.regressionSet.accepted(bindings.get(0).getUuid()))
                .describedAs("the marked record joins the corpus, with what the revision makes of it")
                .anySatisfy(accepted -> assertThat(accepted.output()).contains("failed")
                        .contains("<Action>Logon</Action>"));
        assertThat(scenarios.guidance.standing(Scenarios.LEARNER))
                .describedAs("the note is guidance for the learner")
                .extracting(given -> given.message())
                .containsExactly(NOTE);
    }

    @Test
    void aRevisionIsReviewedAndAnObjectionAsAGateOpensAnotherRound() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc(PromotionMode.REVIEW).copy()
                .checks(Scenarios.withReview(doc(PromotionMode.REVIEW).getChecks(), CheckState.GATE))
                .build();
        final Binding draft = learn(scenarios, doc);

        final Script revising = scenarios.script(CSV.configuration(), XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(CSV.configuration()))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(FIXED))
                .expect(QuestionMatcher.review(1)).reply(REVIEW_OBJECTS)
                .expect(QuestionMatcher.configuration("XSLTFilter")
                        .withFeedbackMentioning("Revising, round 2: a reviewing model objected to the candidate")
                        .withFeedbackMentioning("Record 2 (invented): "))
                .reply(Scenarios.fenced(FIXED))
                .expect(QuestionMatcher.review(2).withoutFeedback()).reply(REVIEW_PASSES);
        scenarios.stage(revising, scenarios.learnerBindings)
                .revise(doc, draft, reviewedStream(scenarios), List.of(FAILED_RECORD), NOTE, "jo");
        assertThat(scenarios.worker(revising).advance(10)).isEqualTo(1);

        revising.verifyExhausted();
        assertThat(scenarios.learnerBindings.forLearner(Scenarios.LEARNER))
                .describedAs("the revision that cleared the review replaced the draft")
                .singleElement()
                .satisfies(binding -> assertThat(binding.getUuid()).isNotEqualTo(draft.getUuid()));
        final Recorded session = scenarios.attempts.forDocument("doc-1", 10).stream()
                .filter(attempt -> attempt.attempt().isRevision())
                .findFirst()
                .orElseThrow();
        assertThat(session.turns().stream().filter(turn -> turn.kind() == QuestionKind.REVIEW))
                .extracting(Turn::outcome)
                .containsExactly(StepOutcome.REVIEW_FAILED, StepOutcome.PASSED);
    }

    @Test
    void aRevisionOfATranslationInUseIsADraftBesideIt() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc(PromotionMode.REVIEW);
        final Binding draft = learn(scenarios, doc);
        scenarios.promotion().approve(doc, draft.getUuid(), "jo");
        final Binding serving = scenarios.learnerBindings.forLearner(Scenarios.LEARNER).get(0);
        assertThat(serving.isDraft()).isFalse();

        final Script revising = scenarios.script(CSV.configuration(), XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(CSV.configuration()))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(FIXED));
        scenarios.stage(revising, scenarios.learnerBindings)
                .revise(doc, serving, reviewedStream(scenarios), List.of(FAILED_RECORD), null, "jo");
        assertThat(scenarios.worker(revising).advance(10)).isEqualTo(1);
        revising.verifyExhausted();

        final List<Binding> bindings = scenarios.learnerBindings.forLearner(Scenarios.LEARNER);
        assertThat(bindings)
                .describedAs("the translation in use goes on serving, with the revision beside it as a draft")
                .hasSize(2)
                .anySatisfy(binding -> assertThat(binding.getUuid()).isEqualTo(serving.getUuid()))
                .anySatisfy(binding -> assertThat(binding.isDraft()).isTrue());
        assertThat(scenarios.guidance.standing(Scenarios.LEARNER))
                .describedAs("no note was given, so none is kept")
                .isEmpty();
    }

    @Test
    void aRevisionOfADraftSentBackWhileItWaitedIsClosedRatherThanAsked() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc(PromotionMode.REVIEW);
        final Binding draft = learn(scenarios, doc);
        final Script revising = Script.of();
        scenarios.stage(revising, scenarios.learnerBindings)
                .revise(doc, draft, reviewedStream(scenarios), List.of(FAILED_RECORD), NOTE, "jo");
        final long revision = scenarios.attempts.open(Scenarios.LEARNER, Scenarios.NOW.toEpochMilli())
                .orElseThrow()
                .id();

        // Sent back rather than rejected: a rejection gives the learner up, which stops any session
        scenarios.promotion().sendBack(doc, draft.getUuid(), "jo");

        assertThat(scenarios.worker(revising).advance(10)).isZero();
        assertThat(revising.asked()).isEmpty();
        final Recorded closed = scenarios.attempts.byId(revision).orElseThrow();
        assertThat(closed.status()).isEqualTo(AttemptStatus.ABANDONED);
        assertThat(closed.decision()).contains("approved, replaced or removed");
    }

    @Test
    void whatCannotBeRevisedSaysSo() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = doc(PromotionMode.REVIEW);
        final Binding draft = learn(scenarios, doc);
        final Stage stage = scenarios.stage(Script.of(), scenarios.learnerBindings);
        final Input reviewed = reviewedStream(scenarios);

        assertThatThrownBy(() -> stage.revise(doc, draft, reviewed, List.of(), " ", "jo"))
                .describedAs("nothing marked and nothing said is nothing to revise")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Mark at least one record");
        assertThatThrownBy(() -> stage.revise(doc, draft, reviewed, List.of(99), null, "jo"))
                .describedAs("a record the review did not show is refused rather than guessed at")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Record 99 is not one of the records shown");
        assertThatThrownBy(() -> stage.revise(doc.copy().learningMode(LearningMode.DISABLED).build(), draft,
                reviewed, List.of(FAILED_RECORD), null, "jo"))
                .describedAs("disabling learning stops every call to the model")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");

        scenarios.promotion().approve(doc, draft.getUuid(), "jo");
        final Binding serving = scenarios.learnerBindings.forLearner(Scenarios.LEARNER).get(0);
        scenarios.states.awaitReview(Scenarios.LEARNER, "doc-1", "another-draft");
        assertThatThrownBy(() -> stage.revise(doc, serving, reviewed, List.of(FAILED_RECORD), null, "jo"))
                .describedAs("one draft per learner")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already awaiting review");
    }

    // Learns the translation from the CSV stream and returns its binding
    private static Binding learn(final Scenarios scenarios, final LearningFlowDoc doc) {
        final Script learning = scenarios.script(CSV.configuration(), XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(CSV.configuration()))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(XSLT));
        scenarios.process(learning, doc, stream(1L, CSV.input()));
        return scenarios.learnerBindings.forLearner(Scenarios.LEARNER).get(0);
    }

    // The stream the person reviewed: the CSV with a failed logon after it, stored where the worker reads it
    private static Input reviewedStream(final Scenarios scenarios) {
        final Input reviewed = stream(2L, CSV.input().strip() + "\n" + FAILED + "\n");
        scenarios.inputs.put(reviewed);
        return reviewed;
    }

    private static long attemptOf(final Scenarios scenarios, final Binding binding) {
        return scenarios.attempts.forDocument("doc-1", 100).stream()
                .filter(attempt -> binding.getUuid().equals(attempt.bindingUuid()))
                .findFirst()
                .orElseThrow()
                .id();
    }

    private static LearningFlowDoc doc(final PromotionMode promotionMode) {
        return Scenarios.document()
                .uuid("doc-1")
                .name("door-access")
                .learningMode(LearningMode.AUTOMATIC)
                .promotionMode(promotionMode)
                .allowedElements(List.of("DSParser", "XSLTFilter"))
                .minRecordsToLearn(1)
                .checks(List.of(
                        new CheckSetting(Check.COMPILE, CheckState.GATE, 1.0, null),
                        CheckSetting.of(Check.COVERAGE, CheckState.OFF),
                        CheckSetting.of(Check.YIELD, CheckState.OFF),
                        CheckSetting.of(Check.WHOLENESS, CheckState.GATE),
                        CheckSetting.of(Check.CONFORMANCE, CheckState.OFF),
                        CheckSetting.of(Check.QUALITY, CheckState.OFF),
                        CheckSetting.of(Check.RULES, CheckState.OFF),
                        CheckSetting.of(Check.PRESERVATION, CheckState.GATE),
                        CheckSetting.of(Check.FIDELITY, CheckState.GATE),
                        CheckSetting.of(Check.REGRESSION, CheckState.GATE)))
                .build();
    }

    private static Input stream(final long id, final String data) {
        return new Input(id, FEED, "Raw Events", Map.of("Format", "CSV"), data, "pipeline-1");
    }
}
