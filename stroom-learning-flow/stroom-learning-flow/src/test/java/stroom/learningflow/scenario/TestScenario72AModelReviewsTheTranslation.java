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

import stroom.learningflow.learning.Advisor;
import stroom.learningflow.learning.Exchange;
import stroom.learningflow.learning.FlowExamples;
import stroom.learningflow.learning.Question;
import stroom.learningflow.learning.Question.Review;
import stroom.learningflow.learning.RecordedAdvisor;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckFinding;
import stroom.learningflow.shared.CheckResult;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.FlowExample;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.shared.PromotionMode;
import stroom.learningflow.shared.QuestionKind;
import stroom.learningflow.shared.StepOutcome;
import stroom.learningflow.shared.YieldBasis;
import stroom.learningflow.shared.YieldParameters;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Attempts.Turn;
import stroom.learningflow.stage.Decision.Drafted;
import stroom.learningflow.stage.Decision.Promoted;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.StageRun;

import dev.langchain4j.exception.InternalServerException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// A model reviews a translation once it has cleared every other gate (Part 2 of the stored advice plan).
///
/// As advice, its pass or fail changes nothing, and what it said reaches the person approving the
/// translation, first among the checks. As a gate, a fail opens another round with its objections, until the
/// Learning Flow's most reviews a candidate may fail are used up; the candidate then waits for a person,
/// whatever the promotion mode, with the reason.
class TestScenario72AModelReviewsTheTranslation {

    private static final String FOUR_FIELDS = Scenarios.resource("csv-fields.ds3.xml");
    private static final String FOUR_FIELDS_AND_ALARMS = Scenarios.resource("csv-fields-and-alarms.ds3.xml");
    private static final String XSLT = Scenarios.resource("csv-logon.xsl");
    private static final String DOC = "doc-72";

    private static final String PASSES = """
            {"verdict": "pass", "summary": "Each logon is one Authenticate event with the right user.",
             "objections": [{"record": 2, "event": 1, "category": "other", "blocking": false,
                             "text": "The office is written as the device; check that is wanted."}]}""";
    private static final String OBJECTS = """
            {"verdict": "fail", "summary": "The outcome is invented.",
             "objections": [{"record": 1, "event": 1, "category": "invented", "blocking": true,
                             "text": "Success is written as true, but the record states no outcome."}]}""";

    /// A stylesheet that does not compile.
    private static final String BROKEN = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="2.0">
              <xsl:template match="/"><xsl:value-of select="(("/></xsl:template>
            </xsl:stylesheet>""";

    private static LearningFlowDoc document(final CheckState review) {
        return Scenarios.document()
                .uuid(DOC)
                .name("door-access")
                .learningMode(LearningMode.AUTOMATIC)
                .flow(FlowExamples.flow(FlowExample.TARGET_FIRST))
                .promotionMode(PromotionMode.REVIEW)
                .allowedElements(List.of("DSParser", "XSLTFilter"))
                .minRecordsToLearn(5)
                .checks(List.of(
                        new CheckSetting(Check.COMPILE, CheckState.GATE, 1.0, null),
                        new CheckSetting(Check.COVERAGE, CheckState.ADVICE, 0.8, null),
                        new CheckSetting(Check.YIELD, CheckState.ADVICE, 0.5,
                                new YieldParameters(1.0, YieldBasis.RECORDS)),
                        CheckSetting.of(Check.WHOLENESS, CheckState.GATE),
                        CheckSetting.of(Check.CONFORMANCE, CheckState.OFF),
                        CheckSetting.of(Check.QUALITY, CheckState.OFF),
                        CheckSetting.of(Check.RULES, CheckState.OFF),
                        CheckSetting.of(Check.PRESERVATION, CheckState.GATE),
                        CheckSetting.of(Check.FIDELITY, CheckState.GATE),
                        CheckSetting.of(Check.REGRESSION, CheckState.GATE),
                        CheckSetting.of(Check.MODEL_REVIEW, review)))
                .build();
    }

    private static Script learning(final Scenarios scenarios, final String splitter) {
        return scenarios.script(splitter, XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(splitter))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(XSLT));
    }

    /// The transform asked for again, after a review objected, with the review's objection.
    private static Script againAfterObjection(final Script script) {
        return script.expect(QuestionMatcher.configuration("XSLTFilter")
                        .withFeedbackMentioning("a reviewing model objected to the candidate")
                        .withFeedbackMentioning("Record 1 (invented): Success is written"))
                .reply(Scenarios.fenced(XSLT));
    }

    private static String lines(final int records) {
        final StringBuilder text = new StringBuilder();
        for (int i = 0; i < records; i++) {
            text.append("2020-06-17T08:").append(String.format("%02d", i)).append(":00.000Z,user").append(i)
                    .append(",office,logon\n");
        }
        return text.toString();
    }

    private static String linesWithAlarms(final int records) {
        final StringBuilder text = new StringBuilder();
        for (int i = 0; i < records; i++) {
            final String time = "2020-06-17T08:" + String.format("%02d", i) + ":00.000Z";
            text.append(i % 3 == 2
                    ? time + ",ALARM,door " + i + " forced\n"
                    : time + ",user" + i + ",office,logon\n");
        }
        return text.toString();
    }

    private static Input stream(final long id, final String data) {
        return new Input(id, "DOOR-ACCESS", "Raw Events", Map.of("Format", "CSV"), data);
    }

    private static Recorded session(final Scenarios scenarios, final AttemptStatus status) {
        return scenarios.attempts.forDocument(DOC, 10).stream()
                .filter(attempt -> attempt.status() == status)
                .findFirst()
                .orElseThrow();
    }

    private static CheckFinding reviewFound(final Scenarios scenarios, final Recorded session) {
        return scenarios.attempts.findingsOf(session.id()).orElseThrow().stream()
                .filter(finding -> finding.getCheck() == Check.MODEL_REVIEW)
                .findFirst()
                .orElseThrow();
    }

    private static List<Review> reviews(final Script script) {
        return script.asked().stream()
                .filter(Review.class::isInstance)
                .map(Review.class::cast)
                .toList();
    }

    @Test
    void asAdviceItsCommentsAreKeptForTheApprover() {
        final Scenarios scenarios = new Scenarios();
        final Script script = learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1).withoutFeedback()).reply(PASSES);

        final StageRun learned = scenarios.process(script, document(CheckState.ADVICE), stream(1, lines(7)))
                .learned();

        script.verifyExhausted();
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
        assertThat(((Drafted) learned.decision()).reason())
                .describedAs("a draft in review mode waits for that alone")
                .isNull();
        final Recorded session = session(scenarios, AttemptStatus.AWAITING_REVIEW);
        final CheckFinding review = reviewFound(scenarios, session);
        assertThat(review.isMet()).isTrue();
        assertThat(review.getState()).isEqualTo(CheckState.ADVICE);
        assertThat(review.getFindings()).containsExactly(
                "Summary: Each logon is one Authenticate event with the right user.",
                "Not blocking, record 2: The office is written as the device; check that is wanted.");
        final CheckResult scored = session.review().evidence().stream()
                .filter(result -> result.getCheck() == Check.MODEL_REVIEW)
                .findFirst()
                .orElseThrow();
        assertThat(scored.getSaid()).isEqualTo(2);

        // The reviewer is shown every record with what it became, the translation, and what the other checks
        // said, as the approver reads it, in a conversation of its own
        final Review asked = reviews(script).get(0);
        assertThat(asked.records())
                .describedAs("the six records of the sample; the seventh, held out, is of a kind the sample holds")
                .hasSize(6)
                .allSatisfy(shown -> assertThat(shown.inSample()).isTrue());
        assertThat(asked.records()).allSatisfy(shown -> assertThat(shown.events()).isEqualTo(1));
        assertThat(asked.records().get(0).number()).isEqualTo(1);
        assertThat(asked.translation()).contains("xsl:stylesheet");
        assertThat(asked.language()).isEqualTo("an XSLT stylesheet");
        assertThat(asked.findings()).extracting(CheckFinding::getCheck)
                .contains(Check.COMPILE, Check.COVERAGE)
                .doesNotContain(Check.MODEL_REVIEW);

        // The review is a turn of the session, under no step, since it is a check rather than a step
        final List<Turn> reviewTurns = session.turns().stream()
                .filter(turn -> turn.kind() == QuestionKind.REVIEW)
                .toList();
        assertThat(reviewTurns).hasSize(1);
        assertThat(reviewTurns.get(0).stepId()).isNull();
        assertThat(reviewTurns.get(0).question()).isEqualTo("Review: candidate 1 of the session");
        assertThat(reviewTurns.get(0).outcome()).isEqualTo(StepOutcome.PASSED);
    }

    @Test
    void asAdviceAnObjectionOpensOneRevisionAndNeverHoldsTheCandidateBack() {
        // Under advice a blocking objection opens one revision, whose review is shown what the first said; the
        // second review's objection opens no other round, and neither holds the candidate from going live
        final Scenarios scenarios = new Scenarios();
        final Script script = againAfterObjection(learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(OBJECTS))
                .expect(QuestionMatcher.review(2)).reply(OBJECTS);
        final LearningFlowDoc automatic = document(CheckState.ADVICE).copy()
                .promotionMode(PromotionMode.AUTOMATIC)
                .build();

        final StageRun learned = scenarios.process(script, automatic, stream(1, lines(7))).learned();

        script.verifyExhausted();
        assertThat(learned.decision())
                .describedAs("advice never holds a candidate from going live")
                .isInstanceOf(Promoted.class);
        assertThat(reviews(script)).last()
                .satisfies(second -> assertThat(second.earlier())
                        .describedAs("the second review is asked whether the first's objections are answered")
                        .containsExactly("Record 1 (invented): Success is written as true, but the record "
                                         + "states no outcome."));
        final Recorded session = session(scenarios, AttemptStatus.PROMOTED);
        final CheckFinding review = reviewFound(scenarios, session);
        assertThat(review.isMet()).isFalse();
        assertThat(review.getFindings())
                .describedAs("what held the candidate back first, then the summary")
                .containsExactly(
                        "Blocking, record 1 (invented): Success is written as true, but the record states no "
                        + "outcome.",
                        "Summary of review 2, of a revised translation: The outcome is invented.");
    }

    @Test
    void asAGateAnObjectionOpensAnotherRound() {
        final Scenarios scenarios = new Scenarios();
        final Script script = againAfterObjection(learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(OBJECTS))
                .expect(QuestionMatcher.review(2).withoutFeedback()).reply(PASSES);

        final StageRun learned = scenarios.process(script, document(CheckState.GATE), stream(1, lines(7)))
                .learned();

        script.verifyExhausted();
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
        assertThat(((Drafted) learned.decision()).reason()).isNull();
        final Recorded session = session(scenarios, AttemptStatus.AWAITING_REVIEW);
        final CheckFinding review = reviewFound(scenarios, session);
        assertThat(review.isMet())
                .describedAs("the approver reads the last review, of the candidate in front of them (MR7)")
                .isTrue();
        assertThat(review.getFindings()).first().asString()
                .describedAs("a later review's summary says which review it is")
                .startsWith("Summary of review 2, of a revised translation: Each logon is one");
        assertThat(session.turns().stream().filter(turn -> turn.kind() == QuestionKind.REVIEW))
                .extracting(Turn::outcome)
                .containsExactly(StepOutcome.REVIEW_FAILED, StepOutcome.PASSED);
    }

    @Test
    void asAGateRecordsCutApartSendTheNextRoundToTheParser() {
        // Run LF12-14-E's AUDITD: the review found one thing that happened written as events of several
        // records, each of which made one. A translation reads one record at a time and cannot join them, so
        // the next round asks the parser first, telling it how, then the transform
        final String cutApart = """
                {"verdict": "fail", "summary": "Each logon is split over two records.",
                 "objections": [{"record": 1, "event": 1, "records": [2], "category": "grouping",
                                 "blocking": true, "text": "One logon is written as two events."}]}""";
        final Scenarios scenarios = new Scenarios();
        final Script script = learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(cutApart)
                .expect(QuestionMatcher.configuration("DSParser")
                        .withFeedbackMentioning("Records 1 and 2 (grouping): One logon is written as two events.")
                        .withFeedbackMentioning("The parser cut one thing that happened into several records"))
                .reply(Scenarios.fenced(FOUR_FIELDS))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(XSLT))
                .expect(QuestionMatcher.review(2)).reply(PASSES);

        final StageRun learned = scenarios.process(script, document(CheckState.GATE), stream(1, lines(7)))
                .learned();

        script.verifyExhausted();
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
    }

    @Test
    void asAGateAGroupingObjectionThatNamesOneRecordGoesToTheTransform() {
        // Nothing says the rest of the thing that happened lies in another record, so the next round asks the
        // transform alone, as for any other objection
        final String grouping = """
                {"verdict": "fail", "summary": "One record is written as two events.",
                 "objections": [{"record": 1, "event": 1, "category": "grouping", "blocking": true,
                                 "text": "One logon is written as two events."}]}""";
        final Scenarios scenarios = new Scenarios();
        final Script script = learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(grouping)
                .expect(QuestionMatcher.configuration("XSLTFilter")
                        .withFeedbackMentioning("Record 1 (grouping): One logon is written as two events."))
                .reply(Scenarios.fenced(XSLT))
                .expect(QuestionMatcher.review(2)).reply(PASSES);

        final StageRun learned = scenarios.process(script, document(CheckState.GATE), stream(1, lines(7)))
                .learned();

        script.verifyExhausted();
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
    }

    @Test
    void asAGateItStillObjectsAndTheCandidateWaitsForAPersonWhateverTheMode() {
        final Scenarios scenarios = new Scenarios();
        final Script script = againAfterObjection(againAfterObjection(learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(OBJECTS))
                .expect(QuestionMatcher.review(2)).reply(OBJECTS))
                .expect(QuestionMatcher.review(3)).reply(OBJECTS);
        final LearningFlowDoc automatic = document(CheckState.GATE).copy()
                .promotionMode(PromotionMode.AUTOMATIC)
                .build();

        final StageRun learned = scenarios.process(script, automatic, stream(1, lines(7))).learned();

        script.verifyExhausted();
        assertThat(automatic.getMaxReviewFailures()).isEqualTo(2);
        assertThat(learned.decision())
                .describedAs("two failed reviews sent it round again; the third sends it to a person (MR4)")
                .isInstanceOf(Drafted.class);
        assertThat(((Drafted) learned.decision()).reason())
                .isEqualTo("the reviewing model still objected after 3 reviews; read its objections before you "
                           + "approve it");
        final Recorded session = session(scenarios, AttemptStatus.AWAITING_REVIEW);
        assertThat(session.decision()).endsWith(": the reviewing model still objected after 3 reviews; read its "
                                                + "objections before you approve it");
        final CheckFinding review = reviewFound(scenarios, session);
        assertThat(review.isMet()).isFalse();
        assertThat(review.getState()).isEqualTo(CheckState.GATE);
        assertThat(scenarios.learnerBindings.forLearner(Scenarios.LEARNER))
                .singleElement()
                .extracting(Binding::isDraft)
                .isEqualTo(true);
    }

    @Test
    void withNoReviewsToFailTheFirstObjectionGoesStraightToAPerson() {
        final Scenarios scenarios = new Scenarios();
        final Script script = learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(OBJECTS);
        final LearningFlowDoc none = document(CheckState.GATE).copy()
                .promotionMode(PromotionMode.AUTOMATIC)
                .maxReviewFailures(0)
                .build();

        final StageRun learned = scenarios.process(script, none, stream(1, lines(7))).learned();

        script.verifyExhausted();
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
        assertThat(((Drafted) learned.decision()).reason())
                .isEqualTo("the reviewing model still objected after 1 review; read its objections before you "
                           + "approve it");
    }

    @Test
    void asAGateAReplyThatCannotBeReadTwiceSendsTheCandidateToAPerson() {
        final Scenarios scenarios = new Scenarios();
        final Script script = learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1).withoutFeedback()).reply("It looks fine to me.")
                .expect(QuestionMatcher.review(1).withFeedbackMentioning("holds no JSON object")).reply("Fine.");
        final LearningFlowDoc automatic = document(CheckState.GATE).copy()
                .promotionMode(PromotionMode.AUTOMATIC)
                .build();

        final StageRun learned = scenarios.process(script, automatic, stream(1, lines(7))).learned();

        script.verifyExhausted();
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
        assertThat(((Drafted) learned.decision()).reason())
                .describedAs("the same words whatever the cause, which can quote the reply")
                .isEqualTo("the reviewing model could not review it; read why in what the checks found before you "
                           + "approve it");
        final Recorded session = session(scenarios, AttemptStatus.AWAITING_REVIEW);
        assertThat(session.decision()).doesNotContain("JSON");
        assertThat(session.turns().stream().filter(turn -> turn.kind() == QuestionKind.REVIEW))
                .extracting(Turn::outcome)
                .containsExactly(StepOutcome.REFUSED, StepOutcome.REFUSED);
        assertThat(reviewFound(scenarios, session).getFindings()).singleElement().asString()
                .startsWith("The review could not be done: its reply could not be read twice");
    }

    @Test
    void asAdviceAReviewThatCannotBeDoneSaysSoAndGoesOn() {
        final Scenarios scenarios = new Scenarios();
        final Script script = learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(() -> {
                    throw new InternalServerException("the provider is down");
                });
        final LearningFlowDoc automatic = document(CheckState.ADVICE).copy()
                .promotionMode(PromotionMode.AUTOMATIC)
                .build();

        final StageRun learned = scenarios.process(script, automatic, stream(1, lines(7))).learned();

        assertThat(learned.decision()).isInstanceOf(Promoted.class);
        final CheckFinding review = reviewFound(scenarios, session(scenarios, AttemptStatus.PROMOTED));
        assertThat(review.isMet()).isFalse();
        assertThat(review.getFindings()).containsExactly(
                "The review could not be done: the model could not be asked: the provider is down.");
    }

    @Test
    void asAdviceAFaultThatIsNotTheModelsEndsTheSessionInError() {
        // Only a model that cannot be asked is a review that could not be done. Anything else, such as a fault
        // in building the question, ends the session as it would at any other turn, rather than letting the
        // candidate go on unreviewed
        final Scenarios scenarios = new Scenarios();
        final Script script = learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(() -> {
                    throw new IllegalStateException("a fault in Stroom");
                });
        final LearningFlowDoc automatic = document(CheckState.ADVICE).copy()
                .promotionMode(PromotionMode.AUTOMATIC)
                .build();

        assertThatThrownBy(() -> scenarios.process(script, automatic, stream(1, lines(7))).learned())
                .isInstanceOf(IllegalStateException.class);

        final Recorded session = session(scenarios, AttemptStatus.ERROR);
        assertThat(session.decision()).contains("a fault in Stroom");
        assertThat(scenarios.attempts.forDocument(DOC, 10))
                .noneMatch(attempt -> attempt.status() == AttemptStatus.PROMOTED);
    }

    @Test
    void aReviewIsReplayedWhenTheSessionResumesRatherThanAskedAgain() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = document(CheckState.GATE);
        // The first run answers everything up to the second review, which nothing present can answer, so the
        // session stops there and waits
        final Script first = againAfterObjection(learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(OBJECTS));
        final Advisor stopsAtTheSecondReview = new Advisor() {
            @Override
            public String ask(final List<Exchange> transcript, final Question question) {
                if (question instanceof final Review review && review.review() == 2) {
                    return RecordedAdvisor.awaiting().ask(transcript, question);
                }
                return first.ask(transcript, question);
            }
        };
        final Input input = stream(1, lines(7));
        final StageRun stopped = scenarios.process(stopsAtTheSecondReview, doc, input).learned();
        first.verifyExhausted();
        final Recorded waiting = session(scenarios, AttemptStatus.AWAITING_MODEL);
        assertThat(waiting.turns()).last()
                .satisfies(turn -> assertThat(turn.question()).isEqualTo("Review: candidate 2 of the session"))
                .satisfies(turn -> assertThat(turn.answer()).isNull());
        assertThat(stopped.decision()).isNotInstanceOf(Drafted.class);

        // Resumed, the first review and the round it opened are replayed from the record, and only the second
        // review is asked
        final Script resumed = Script.of().expect(QuestionMatcher.review(2)).reply(PASSES);
        final StageRun learned = scenarios.stage(resumed).resume(doc, waiting.id(), input, resumed);

        resumed.verifyExhausted();
        assertThat(resumed.asked()).hasSize(1);
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
    }

    @Test
    void aRecordOfAKindTheSampleDidNotHoldIsShownBeyondIt() {
        // Six logons make the sample; the seventh record, held out, is an alarm, of a kind the sample does not
        // hold, so the reviewer is shown it too, with what the candidate made of it
        final Scenarios scenarios = new Scenarios();
        final Script script = learning(scenarios, FOUR_FIELDS_AND_ALARMS)
                .expect(QuestionMatcher.review(1)).reply(PASSES);

        scenarios.process(script, document(CheckState.ADVICE),
                stream(1, lines(6) + "2020-06-17T08:06:00.000Z,ALARM,door 6 forced\n"));

        script.verifyExhausted();
        final Review asked = reviews(script).get(0);
        assertThat(asked.records()).hasSize(7);
        assertThat(asked.records().subList(0, 6))
                .allSatisfy(shown -> assertThat(shown.inSample()).isTrue());
        assertThat(asked.records().getLast()).satisfies(shown -> {
            assertThat(shown.inSample()).isFalse();
            assertThat(shown.number()).isEqualTo(7);
            assertThat(shown.record()).contains("ALARM");
        });
    }

    @Test
    void aReviewWhoseReplyWasRefusedOnceIsAskedAgainWhenTheSessionResumes() {
        // The first reply could not be read, and the session stopped at the review asked again with what was
        // wrong. Resumed, the refused reply is replayed and the same retry is asked, not a fresh review
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = document(CheckState.GATE);
        final Script first = learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1).withoutFeedback()).reply("It looks fine to me.");
        final Advisor stopsAtTheRetry = new Advisor() {
            @Override
            public String ask(final List<Exchange> transcript, final Question question) {
                if (question instanceof final Review review && !review.feedback().isEmpty()) {
                    return RecordedAdvisor.awaiting().ask(transcript, question);
                }
                return first.ask(transcript, question);
            }
        };
        final Input input = stream(1, lines(7));
        scenarios.process(stopsAtTheRetry, doc, input);
        first.verifyExhausted();
        final Recorded waiting = session(scenarios, AttemptStatus.AWAITING_MODEL);
        assertThat(waiting.turns().stream().filter(turn -> turn.kind() == QuestionKind.REVIEW))
                .extracting(Turn::outcome)
                .containsExactly(StepOutcome.REFUSED, null);

        final Script resumed = Script.of()
                .expect(QuestionMatcher.review(1).withFeedbackMentioning("holds no JSON object")).reply(PASSES);
        final StageRun learned = scenarios.stage(resumed).resume(doc, waiting.id(), input, resumed);

        resumed.verifyExhausted();
        assertThat(resumed.asked()).hasSize(1);
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
        assertThat(((Drafted) learned.decision()).reason())
                .describedAs("the retry was read, so nothing is left for a person but review mode's approval")
                .isNull();
        assertThat(reviewFound(scenarios, session(scenarios, AttemptStatus.AWAITING_REVIEW)).isMet()).isTrue();
    }

    @Test
    void theReviewsRoundsAndTheUnseenRecordsRoundsShareTheSessionsMostRounds() {
        // The first candidate marks the held-out logoff unexpected, so the second round is for a record the
        // sample did not hold. Every review then objects, with reviews to spare: the session's ten rounds run
        // out first, after nine reviews rather than ten, because the unseen records' round counted too
        final Scenarios scenarios = new Scenarios();
        final String marksOthersUnexpected = CsvLines.replacing(XSLT, "  <xsl:template match=\"record\">",
                "  <xsl:template match=\"record[not(data[@name='what']/@value = 'logon')]\">\n"
                + "    <Unexpected xmlns=\"learningflow:skips\" reason=\"not a logon\"/>\n"
                + "  </xsl:template>\n\n  <xsl:template match=\"record\">");
        Script script = scenarios.script(FOUR_FIELDS, XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(FOUR_FIELDS))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(marksOthersUnexpected))
                .expect(QuestionMatcher.configuration("XSLTFilter").withFeedbackMentioning("Learning, round 2"))
                .reply(Scenarios.fenced(XSLT))
                .expect(QuestionMatcher.review(1)).reply(OBJECTS);
        for (int review = 2; review <= 9; review++) {
            script = againAfterObjection(script).expect(QuestionMatcher.review(review)).reply(OBJECTS);
        }
        final LearningFlowDoc manyReviews = document(CheckState.GATE).copy()
                .promotionMode(PromotionMode.AUTOMATIC)
                .maxReviewFailures(20)
                .build();

        final StageRun learned = scenarios.process(script, manyReviews,
                stream(1, lines(6) + "2020-06-17T08:06:00.000Z,user6,office,logoff\n")).learned();

        script.verifyExhausted();
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
        assertThat(((Drafted) learned.decision()).reason())
                .isEqualTo("the reviewing model still objected after 9 reviews; read its objections before you "
                           + "approve it");
    }

    @Test
    void aCandidateTheGateObjectedToWaitsForAPersonWhenItsRevisionFindsNoneBetter() {
        // A revision after the review's objection is an edit of the reviewed candidate: where its candidates are
        // spent it does not go to the exhaustion step, and the candidate the review objected to is the best the
        // session has, so it is drafted for a person, with the objections and why it waits
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc oneTry = document(CheckState.GATE).copy()
                .flow(FlowExamples.flow(FlowExample.DIRECT))
                .promotionMode(PromotionMode.AUTOMATIC)
                .maxAttempts(1)
                .build();
        final Script script = learning(scenarios, FOUR_FIELDS)
                .expect(QuestionMatcher.review(1)).reply(OBJECTS)
                .expect(QuestionMatcher.configuration("XSLTFilter")
                        .withFeedbackMentioning("a reviewing model objected to the candidate")
                        .withFeedbackMentioning("Make the smallest change to it"))
                .reply(Scenarios.fenced(BROKEN));

        final StageRun learned = scenarios.process(script, oneTry, stream(1, lines(7))).learned();

        script.verifyExhausted();
        assertThat(learned.decision()).isInstanceOf(Drafted.class);
        assertThat(((Drafted) learned.decision()).reason())
                .contains("round 2 stopped without a candidate")
                .contains("its best candidate, from round 1 of 2")
                .contains("the reviewing model objected to it");
        assertThat(scenarios.learnerBindings.forLearner(Scenarios.LEARNER))
                .describedAs("the objected candidate is a draft, never promoted")
                .singleElement()
                .satisfies(binding -> assertThat(binding.isDraft()).isTrue());
        assertThat(scenarios.attempts.forDocument(DOC, 10)).singleElement()
                .satisfies(attempt -> assertThat(attempt.turns().stream()
                        .filter(turn -> turn.kind() == QuestionKind.REVIEW))
                        .extracting(Turn::outcome)
                        .containsExactly(StepOutcome.REVIEW_FAILED));
    }

    @Test
    void aRelearningIsReviewedAndItsDraftKeepsTheCandidatesJudgement() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = document(CheckState.ADVICE);
        final Script first = learning(scenarios, FOUR_FIELDS).expect(QuestionMatcher.review(1)).reply(PASSES);
        final StageRun drafted = scenarios.process(first, doc, stream(1, lines(7))).learned();
        scenarios.promotion().approve(drafted.doc(), ((Drafted) drafted.decision()).binding().getUuid(), null);
        scenarios.states.markForRelearning(Scenarios.LEARNER, DOC, "It misses the alarms: relearn it");

        // Advice opens one revision after a blocking objection, and its second review objects again
        final Script relearn = againAfterObjection(learning(scenarios, FOUR_FIELDS_AND_ALARMS)
                .expect(QuestionMatcher.review(1)).reply(OBJECTS))
                .expect(QuestionMatcher.review(2)).reply(OBJECTS);
        final StageRun relearned = scenarios.process(relearn, doc, stream(2, linesWithAlarms(12))).learned();

        relearn.verifyExhausted();
        assertThat(relearned.decision()).isInstanceOf(Drafted.class);
        assertThat(reviews(relearn)).hasSize(2).first()
                .satisfies(review -> assertThat(review.records())
                        .describedAs("the sample's ten records; the two held out are of kinds it holds")
                        .hasSize(10));
        final Recorded session = scenarios.attempts.forDocument(DOC, 10).stream()
                .filter(attempt -> attempt.status() == AttemptStatus.AWAITING_REVIEW)
                .filter(attempt -> attempt.attempt().inputId() == 2L)
                .findFirst()
                .orElseThrow();
        final CheckFinding review = reviewFound(scenarios, session);
        assertThat(review.isMet()).isFalse();
        assertThat(review.getFindings()).anySatisfy(finding -> assertThat(finding)
                .startsWith("Summary")
                .endsWith(": The outcome is invented."));
        assertThat(session.review().evidence())
                .describedAs("how the draft was judged, not the translation in use that served the stream")
                .allSatisfy(result -> assertThat(result.getFailing()).isZero());
    }
}
