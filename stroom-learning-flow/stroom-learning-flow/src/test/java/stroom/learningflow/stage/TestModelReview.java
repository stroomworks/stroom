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

package stroom.learningflow.stage;

import stroom.learningflow.learning.Question.Shown;
import stroom.learningflow.learning.ReviewReply;
import stroom.learningflow.learning.ReviewReply.Objection;
import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckFinding;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.QuestionKind;
import stroom.learningflow.shared.StepOutcome;
import stroom.learningflow.stage.Attempts.Turn;
import stroom.learningflow.stage.ModelReview.Reviewed;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import dev.langchain4j.exception.InternalServerException;
import dev.langchain4j.exception.TimeoutException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class TestModelReview {

    private static final CheckSetting GATE = CheckSetting.of(Check.MODEL_REVIEW, CheckState.GATE);
    private static final CheckSetting ADVICE = CheckSetting.of(Check.MODEL_REVIEW, CheckState.ADVICE);
    private static final Objection BLOCKS = new Objection(3, 1, "outcome", true, "No outcome is written.");
    private static final Objection NOTES = new Objection(4, 0, "other", false, "Check the device name.");

    private static Turn turn(final String answer, final String by, final StepOutcome outcome) {
        return new Turn(3, null, 1, QuestionKind.REVIEW, "Review: candidate 1 of the session", answer, by, outcome,
                null, List.of());
    }

    @Test
    void aRecordOutsideTheSampleIsShownOnlyWhereItFitsTheBudget() {
        // Three records of one kind in the sample, then records of new kinds outside it: one as long as the
        // whole budget, one short, and a second of the short one's kind
        final List<String> records = List.of("user1,logon", "user2,logon", "user3,logon",
                "x".repeat(1_000) + " " + "y", "door 7 forced", "door 8 forced");
        final List<Shown> shown = ModelReview.chosen(records, 3, 200, shownAs(records, 3));

        assertThat(shown).extracting(Shown::number).containsExactly(1, 2, 3, 5);
        assertThat(shown).extracting(Shown::inSample).containsExactly(true, true, true, false);
    }

    @Test
    void anOutputTooLongForWhatIsLeftLeavesTheRecordOut() {
        final List<String> records = List.of("user1,logon", "door 7 forced");
        final List<Shown> shown = ModelReview.chosen(records, 1, 100,
                i -> new Shown(i + 1, records.get(i), i == 0
                        ? "<Events/>"
                        : "z".repeat(100), 1, i == 0));

        assertThat(shown).extracting(Shown::number).containsExactly(1);
    }

    @Test
    void theSampleShowsAtLeastOneRecordHoweverLong() {
        final List<String> records = List.of("x".repeat(500), "user2,logon");
        final List<Shown> shown = ModelReview.chosen(records, 2, 100, shownAs(records, 2));

        assertThat(shown).extracting(Shown::number).containsExactly(1);
    }

    @Test
    void onlyAFailureFromTheModelIsAReviewThatCouldNotBeAsked() {
        assertThat(ModelReview.fromModel(new InternalServerException("the provider is down"))).isTrue();
        assertThat(ModelReview.fromModel(new RuntimeException("wrapped",
                new TimeoutException("timed out")))).isTrue();
        assertThat(ModelReview.fromModel(new UncheckedIOException(new IOException("connection reset")))).isTrue();
        assertThat(ModelReview.fromModel(new IllegalStateException("a fault in Stroom"))).isFalse();
        assertThat(ModelReview.fromModel(new NullPointerException())).isFalse();
    }

    @Test
    void aPassIsOneGatePassedWithWhatItSaidForTheApprover() {
        final Reviewed reviewed = ModelReview.reviewed(GATE,
                new ReviewReply(false, "Reads well.", List.of(NOTES), 0, 0), 1, Map.of());

        final Judgement judgement = reviewed.judgement();
        assertThat(judgement.score().value()).isEqualTo(1.0);
        assertThat(judgement.failedGate()).isFalse();
        assertThat(judgement.score().diagnostics())
                .extracting(StoredError::getSeverity, StoredError::getMessage)
                .containsExactly(
                        tuple(Severity.INFO, "Summary: Reads well."),
                        tuple(Severity.WARNING,
                                "Not blocking, record 4: Check the device name."));
        assertThat(reviewed.objects()).isFalse();
        assertThat(reviewed.unread()).isFalse();
    }

    @Test
    void aFailWithABlockingObjectionFailsTheGateAndOpensTheNextRound() {
        final Reviewed reviewed = ModelReview.reviewed(GATE,
                new ReviewReply(true, "", List.of(BLOCKS, NOTES), 2, 0), 1, Map.of());

        assertThat(reviewed.judgement().score().value()).isZero();
        assertThat(reviewed.judgement().failedGate()).isTrue();
        assertThat(reviewed.judgement().score().diagnostics())
                .extracting(StoredError::getSeverity)
                .containsExactly(Severity.ERROR, Severity.WARNING, Severity.WARNING);
        assertThat(reviewed.judgement().score().diagnostics().get(2).getMessage())
                .isEqualTo("2 objections were left out: it named a record or an event that was not shown, had "
                           + "no category, or said nothing.");
        assertThat(reviewed.objects()).isTrue();
        assertThat(reviewed.opening("Relearning", 3))
                .extracting(StoredError::getMessage)
                .describedAs("only the blocking objections go back to the learner")
                .containsExactly("Relearning, round 3: a reviewing model objected to the candidate. Its "
                                 + "objections follow; correct what they say is wrong, and keep what is right",
                        "Record 3 (outcome): No outcome is written.");
    }

    @Test
    void theBlockingObjectionsComeFirstSoTheApproverIsShownEveryOne() {
        // Twenty objections kept and a summary make twenty-one lines, one more than the approver is shown;
        // the one blocking objection, given last, is still among those shown, and the note says why the rest
        // were left out
        final List<Objection> objections = new ArrayList<>();
        for (int i = 1; i < ReviewReply.MOST_OBJECTIONS; i++) {
            objections.add(new Objection(1, 1, "other", false, "Comment " + i + "."));
        }
        objections.add(BLOCKS);
        final Reviewed reviewed = ModelReview.reviewed(GATE,
                new ReviewReply(true, "The outcome is missing.", objections, 6, 5), 1, Map.of());

        final List<String> said = reviewed.judgement().score().diagnostics().stream()
                .map(StoredError::getMessage)
                .toList();
        assertThat(said.get(0)).isEqualTo("Blocking, record 3 (outcome): No outcome is written.");
        assertThat(said.get(1)).isEqualTo("Summary: The outcome is missing.");
        assertThat(Findings.of(List.of(Verdict.of(List.of(reviewed.judgement())))))
                .singleElement()
                .satisfies(finding -> assertThat(finding.getFindings()).first().asString()
                        .startsWith("Blocking"));
        assertThat(said).contains(
                "1 objection was left out: it named a record or an event that was not shown, had no category, or "
                + "said nothing.",
                "5 more objections were left out, as at most 20 are kept.");
    }

    @Test
    void onlyATurnRecordedAsNotAskedIsReplayedAsOne() {
        final String why = ModelReview.NOT_ASKED + "the model could not be asked: timed out";

        assertThat(ModelReview.recordedAsNotAsked(Optional.of(turn(why, ModelReview.NOT_ASKED_BY,
                StepOutcome.REFUSED)))).isTrue();
        assertThat(ModelReview.recordedAsNotAsked(Optional.of(turn(why + " {\"verdict\": \"pass\"}", "model",
                StepOutcome.PASSED))))
                .describedAs("a reply the model wrote that begins the same way")
                .isFalse();
        assertThat(ModelReview.recordedAsNotAsked(Optional.of(turn(why, "model", StepOutcome.REFUSED))))
                .describedAs("a reply the model wrote that could not be read")
                .isFalse();
        assertThat(ModelReview.recordedAsNotAsked(Optional.of(turn(why, "jo", StepOutcome.REFUSED))))
                .describedAs("a person's answer")
                .isFalse();
        assertThat(ModelReview.recordedAsNotAsked(Optional.empty())).describedAs("nothing replayed").isFalse();
    }

    @Test
    void asAdviceAFailSendsNothingBack() {
        final Reviewed reviewed = ModelReview.reviewed(ADVICE, new ReviewReply(true, "", List.of(BLOCKS), 0, 0), 1,
                Map.of());

        assertThat(reviewed.judgement().metThreshold()).isFalse();
        assertThat(reviewed.judgement().failedGate()).isFalse();
        assertThat(reviewed.objects()).isFalse();
    }

    @Test
    void aReviewThatCouldNotBeDoneFailsAGateAndWarnsAsAdvice() {
        final Reviewed gate = ModelReview.couldNot(GATE, "the session's tokens were spent before it could be asked");
        final Reviewed advice = ModelReview.couldNot(ADVICE, "the model could not be asked: timed out");

        assertThat(gate.unread()).isTrue();
        assertThat(gate.objects()).isFalse();
        assertThat(gate.judgement().failedGate()).isTrue();
        assertThat(gate.judgement().score().diagnostics()).singleElement()
                .satisfies(said -> assertThat(said.getSeverity()).isEqualTo(Severity.ERROR))
                .satisfies(said -> assertThat(said.getMessage()).isEqualTo("The review could not be done: the "
                        + "session's tokens were spent before it could be asked."));
        assertThat(advice.unread()).isFalse();
        assertThat(advice.judgement().score().diagnostics()).singleElement()
                .extracting(StoredError::getSeverity)
                .isEqualTo(Severity.WARNING);
    }

    @Test
    void theReviewIsAddedToTheVerdictsWithoutChangingTheScoreOrTheRecordsThatFellShort() {
        final Judged judged = new Judged("<Events/>", List.of(Verdict.of(List.of())), 0.75, 7, null, List.of(),
                Set.of(2));
        final Reviewed reviewed = ModelReview.reviewed(GATE, new ReviewReply(true, "", List.of(BLOCKS), 0, 0), 1,
                Map.of());

        final Judged withReview = judged.withReview(reviewed.judgement());

        assertThat(withReview.verdicts()).hasSize(2);
        assertThat(withReview.score()).isEqualTo(0.75);
        assertThat(withReview.failingRecords()).containsExactly(2);
        assertThat(withReview.clearsGates()).isFalse();
        assertThat(withReview.failedChecks()).containsExactly(Check.MODEL_REVIEW);
        final List<CheckFinding> findings = Findings.of(withReview.verdicts());
        assertThat(findings).singleElement()
                .satisfies(finding -> assertThat(finding.getFindings())
                        .containsExactly("Blocking, record 3 (outcome): No outcome is written."));
    }

    @Test
    void eachLineSaysWhatItIsAndALaterReviewsSummarySaysWhichReviewItIs() {
        final Reviewed second = ModelReview.reviewed(ADVICE,
                new ReviewReply(true, "Fixed: the outcomes. Still open: the bytes.", List.of(BLOCKS, NOTES), 0, 0),
                2, Map.of());

        assertThat(second.judgement().score().diagnostics())
                .extracting(StoredError::getMessage)
                .describedAs("what held it back, then the summary, then the rest")
                .containsExactly("Blocking, record 3 (outcome): No outcome is written.",
                        "Summary of review 2, of a revised translation: Fixed: the outcomes. Still open: the bytes.",
                        "Not blocking, record 4: Check the device name.");
        assertThat(ModelReview.summaryLabel(1)).isEqualTo("Summary: ");
        assertThat(ModelReview.summaryLabel(0))
                .describedAs("a review with no number is not called a later one")
                .isEqualTo("Summary: ");
    }

    // Shows each record with a short output, as a candidate would that made one event of it
    private static IntFunction<Shown> shownAs(final List<String> records, final int sample) {
        return i -> new Shown(i + 1, records.get(i), "<Events/>", 1, i < sample);
    }

    @Test
    void aReviewThatFindsRecordsCutApartSaysSoAndTellsTheParserWhatToDo() {
        final Objection cutApart = new Objection(3, 1, "grouping", true, "One execve is written as three events.",
                List.of(4, 5));
        final ReviewReply reply = new ReviewReply(true, "", List.of(cutApart), 0, 0);

        final Reviewed reviewed = ModelReview.reviewed(GATE, reply, 1, Map.of(3, 1, 4, 1, 5, 1));

        assertThat(reviewed.cutApart()).isTrue();
        assertThat(reviewed.toTheParser().getMessage())
                .contains("cut one thing that happened into several records")
                .contains("refers back to that value");
        assertThat(ModelReview.reviewed(GATE, reply, 1, Map.of(3, 3, 4, 1, 5, 1)).cutApart())
                .describedAs("record 3 made three events: the translation's to put right")
                .isFalse();
        assertThat(ModelReview.couldNot(GATE, "no model").cutApart()).isFalse();
    }
}
