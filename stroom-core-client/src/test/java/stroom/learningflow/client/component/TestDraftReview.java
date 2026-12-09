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

package stroom.learningflow.client.component;

import stroom.docref.DocRef;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckFinding;
import stroom.learningflow.shared.CheckResult;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.LearnerRef;
import stroom.learningflow.shared.PromotionMode;
import stroom.learningflow.shared.SupervisorAttempt;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestDraftReview {

    /// The section is shown only for a run that has a draft waiting for someone: not for one still learning,
    /// one already decided, or one waiting with no draft to look at.
    @Test
    void theSectionIsWantedOnlyForADraftAwaitingReview() {
        assertThat(DraftReview.isWanted(run(AttemptStatus.AWAITING_REVIEW, "b-1"))).isTrue();
        assertThat(DraftReview.isWanted(run(AttemptStatus.AWAITING_REVIEW, null))).isFalse();
        assertThat(DraftReview.isWanted(run(AttemptStatus.PROMOTED, "b-1"))).isFalse();
        assertThat(DraftReview.isWanted(run(AttemptStatus.IN_PROGRESS, null))).isFalse();
        assertThat(DraftReview.isWanted(null)).isFalse();
    }

    /// What the checks said is kept with every run that was judged, so it is offered for any of them,
    /// including one rejected, or an improvement, which learned from no stream.
    @Test
    void whatTheChecksSaidIsOfferedForAnyRunThatWasJudged() {
        assertThat(DraftReview.findingsWanted(judged(AttemptStatus.AWAITING_REVIEW, "b-1", 1L))).isTrue();
        assertThat(DraftReview.findingsWanted(judged(AttemptStatus.PROMOTED, "b-1", 1L))).isTrue();
        assertThat(DraftReview.findingsWanted(judged(AttemptStatus.REJECTED, "b-1", 1L))).isTrue();
        assertThat(DraftReview.findingsWanted(judged(AttemptStatus.PROMOTED, "b-1", null)))
                .describedAs("an improvement learns from no stream, but was judged")
                .isTrue();
        assertThat(DraftReview.findingsWanted(run(AttemptStatus.PROMOTED, "b-1")))
                .describedAs("it has no scores")
                .isFalse();
        assertThat(DraftReview.findingsWanted(null)).isFalse();
    }

    /// Judging again is offered for a draft and for a translation a run put to use, so long as the run
    /// learned from a stream to judge it over again and has scores to explain.
    @Test
    void judgingAgainIsOfferedForADraftOrATranslationPutToUse() {
        assertThat(DraftReview.judgingAgainWanted(judged(AttemptStatus.AWAITING_REVIEW, "b-1", 1L))).isTrue();
        assertThat(DraftReview.judgingAgainWanted(judged(AttemptStatus.PROMOTED, "b-1", 1L))).isTrue();
        assertThat(DraftReview.judgingAgainWanted(judged(AttemptStatus.REJECTED, "b-1", 1L))).isFalse();
        assertThat(DraftReview.judgingAgainWanted(judged(AttemptStatus.RETRACTED, "b-1", 1L))).isFalse();
        assertThat(DraftReview.judgingAgainWanted(judged(AttemptStatus.PROMOTED, null, 1L)))
                .describedAs("it wrote no translation")
                .isFalse();
        assertThat(DraftReview.judgingAgainWanted(judged(AttemptStatus.PROMOTED, "b-1", null)))
                .describedAs("an improvement learns from no stream")
                .isFalse();
        assertThat(DraftReview.judgingAgainWanted(run(AttemptStatus.PROMOTED, "b-1")))
                .describedAs("it has no scores")
                .isFalse();
        assertThat(DraftReview.judgingAgainWanted(null)).isFalse();
    }

    /// What the checks said is about the translation a run wrote, or, for a run that wrote none, such as one
    /// that parked and then kept the translation in use, about the last candidate it judged.
    @Test
    void storedFindingsSayWhoseJudgementTheyAre() {
        assertThat(DraftReview.asLearnedNote(judged(AttemptStatus.AWAITING_REVIEW, "b-1", 1L)))
                .isEqualTo(DraftReview.AS_LEARNED_NOTE);
        assertThat(DraftReview.asLearnedNote(judged(AttemptStatus.ABANDONED, null, 1L)))
                .isEqualTo(DraftReview.LAST_JUDGED_NOTE);
        assertThat(DraftReview.asLearnedNote(judged(AttemptStatus.PARKED, null, 1L)))
                .isEqualTo(DraftReview.LAST_JUDGED_NOTE);
    }

    /// The hint says what to open the findings for: what fell short, or else what passed with a note.
    @Test
    void theHintSaysWhatToOpenTheFindingsFor() {
        final CheckResult skipped = new CheckResult(Check.COMPLETENESS, CheckState.GATE, 1.0, 1.0, null, null, 1);
        final CheckResult times = new CheckResult(Check.TIMES, CheckState.ADVICE, 1.0, 1.0, null, null, 2);
        final CheckResult shortTimes = new CheckResult(Check.TIMES, CheckState.ADVICE, 0.5, 1.0);
        final CheckResult compiles = new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0);

        assertThat(DraftReview.hint(List.of(compiles, shortTimes, skipped))).isEqualTo(DraftReview.FELL_SHORT);
        assertThat(DraftReview.hint(List.of(compiles, skipped)))
                .isEqualTo("Every record becomes an event or a declared skip passed, but said something. Open "
                           + "What the checks found to read it.");
        assertThat(DraftReview.hint(List.of(compiles, skipped, times)))
                .isEqualTo("Every record becomes an event or a declared skip and Event times are plausible passed, "
                           + "but said something. Open What the checks found to read what they said.");
        assertThat(DraftReview.hint(List.of(compiles))).isNull();
        assertThat(DraftReview.hint(null)).isNull();
    }

    /// Advice is said nowhere else, so the findings open by themselves where advice fell short or said
    /// something, but not for a gate's note alone.
    @Test
    void theFindingsOpenThemselvesForAdviceThatFellShortOrSaidSomething() {
        assertThat(DraftReview.opensItself(judged(new CheckResult(Check.TIMES, CheckState.ADVICE, 0.5, 1.0))))
                .isTrue();
        assertThat(DraftReview.opensItself(judged(
                new CheckResult(Check.TIMES, CheckState.ADVICE, 1.0, 1.0, null, null, 1)))).isTrue();
        assertThat(DraftReview.opensItself(judged(
                new CheckResult(Check.COMPLETENESS, CheckState.GATE, 1.0, 1.0, null, null, 1)))).isFalse();
        assertThat(DraftReview.opensItself(judged(new CheckResult(Check.TIMES, CheckState.ADVICE, 1.0, 1.0))))
                .isFalse();
        assertThat(DraftReview.opensItself(null)).isFalse();
    }

    /// What a reviewing model said is read first, so the findings open for it even where it is a gate.
    @Test
    void theFindingsOpenThemselvesWhereTheReviewingModelSaidSomething() {
        assertThat(DraftReview.opensItself(judged(
                new CheckResult(Check.MODEL_REVIEW, CheckState.GATE, 0.0, 1.0, null, null, 2)))).isTrue();
        assertThat(DraftReview.opensItself(judged(
                new CheckResult(Check.MODEL_REVIEW, CheckState.GATE, 1.0, 1.0, null, null, 1)))).isTrue();
        assertThat(DraftReview.opensItself(judged(new CheckResult(Check.MODEL_REVIEW, CheckState.GATE, 1.0, 1.0))))
                .isFalse();
    }

    /// A draft says why it waits for a person where its Learning Flow would have approved it; one in review
    /// mode waits for that alone.
    @Test
    void aDraftSaysWhyItWaits() {
        assertThat(DraftReview.waitsBecause(decided(AttemptStatus.AWAITING_REVIEW,
                "Awaiting review, scored 0.97: learned from 3 records, fewer than the Learning Flow's minimum of "
                + "10, so a person approves it")))
                .isEqualTo("learned from 3 records, fewer than the Learning Flow's minimum of 10, so a person "
                           + "approves it");
        assertThat(DraftReview.waitsBecause(decided(AttemptStatus.AWAITING_REVIEW, "Awaiting review, scored 0.97")))
                .isNull();
        assertThat(DraftReview.waitsBecause(decided(AttemptStatus.PROMOTED,
                "Awaiting review, scored 0.97: learned from 3 records"))).describedAs("no longer waiting").isNull();
        assertThat(DraftReview.waitsBecause(decided(AttemptStatus.AWAITING_REVIEW, null))).isNull();
        assertThat(DraftReview.waitsBecause(null)).isNull();
    }

    @Test
    void theStreamIsNamedByItsId() {
        assertThat(DraftReview.stream(1234L)).isEqualTo("Open the stream it learned from (1234)");
        assertThat(DraftReview.stream(null)).isNull();
    }

    @Test
    void aDocumentIsLinkedByItsNameAndSaysWhatKindItIs() {
        final DocRef xslt = new DocRef("XSLT", "x-1", "FIREWALL learned-xsltFilter");
        final DocRef textConverter = new DocRef("TextConverter", "t-1", "FIREWALL learned-dsParser");
        final DocRef fragment = new DocRef("Pipeline", "p-1", "FIREWALL learned");

        assertThat(DraftReview.document(xslt)).isEqualTo("FIREWALL learned-xsltFilter");
        assertThat(DraftReview.openDocument(xslt)).isEqualTo("Open the XSLT FIREWALL learned-xsltFilter");
        assertThat(DraftReview.openDocument(textConverter))
                .isEqualTo("Open the text converter FIREWALL learned-dsParser");
        assertThat(DraftReview.openDocument(fragment)).isEqualTo("Open the pipeline FIREWALL learned");
    }

    @Test
    void aDocumentWithNoNameOrAnUnusualTypeIsStillLinked() {
        assertThat(DraftReview.document(new DocRef("TextConverter", "t-1", null)))
                .isEqualTo("Unnamed text converter");
        assertThat(DraftReview.document(new DocRef("XSLT", "x-1", " "))).isEqualTo("Unnamed XSLT");
        assertThat(DraftReview.kind("Dictionary")).isEqualTo("Dictionary");
        assertThat(DraftReview.kind(null)).isEqualTo("document");
    }

    /// What fell short is read first, gates before advice, then what passed but still said something,
    /// advice before gates; a check that said nothing isn't listed.
    @Test
    void findingsAreReadWhatFellShortFirst() {
        final CheckFinding skipped = finding(Check.COMPLETENESS, CheckState.GATE, true, "12 records skipped.");
        final CheckFinding literals = finding(Check.LITERALS, CheckState.ADVICE, false, "The year 2023.");
        final CheckFinding schema = finding(Check.CONFORMANCE, CheckState.GATE, false, "Record 3 is invalid.");
        final CheckFinding silent = finding(Check.COMPILE, CheckState.GATE, true);
        final CheckFinding quietAdvice = finding(Check.TIMES, CheckState.ADVICE, true, "One time is late.");

        assertThat(DraftReview.ordered(List.of(skipped, literals, silent, quietAdvice, schema)))
                .containsExactly(schema, literals, quietAdvice, skipped);
        assertThat(DraftReview.ordered(null)).isEmpty();
    }

    @Test
    void aFindingSaysWhichCheckAndHowTheDraftDid() {
        assertThat(DraftReview.findingHeading(finding(Check.TIMES, CheckState.ADVICE, false)))
                .isEqualTo("Event times are plausible: advice it fell short of");
        assertThat(DraftReview.findingHeading(finding(Check.TIMES, CheckState.ADVICE, true)))
                .isEqualTo("Event times are plausible: advice it met");
        assertThat(DraftReview.findingHeading(finding(Check.CONFORMANCE, CheckState.GATE, false)))
                .isEqualTo("Valid against the target schema: a gate it fell short of");
        assertThat(DraftReview.findingHeading(finding(Check.CONFORMANCE, CheckState.GATE, true)))
                .isEqualTo("Valid against the target schema: a gate it passed");
    }

    @Test
    void whatTheReviewingModelSaidComesFirstAndIsMarkedAsAModelsOpinion() {
        final CheckFinding schema = finding(Check.CONFORMANCE, CheckState.GATE, false, "Event 2 is not valid.");
        final CheckFinding review = finding(Check.MODEL_REVIEW, CheckState.ADVICE, true, "Reads well.");
        final CheckFinding silentReview = finding(Check.MODEL_REVIEW, CheckState.GATE, true);

        assertThat(DraftReview.ordered(List.of(schema, review))).containsExactly(review, schema);
        assertThat(DraftReview.ordered(List.of(schema, silentReview))).containsExactly(schema);
        assertThat(DraftReview.findingHeading(review))
                .isEqualTo("What the reviewing model said: it passed the translation, as advice");
        assertThat(DraftReview.findingHeading(finding(Check.MODEL_REVIEW, CheckState.GATE, false, "No.")))
                .isEqualTo("What the reviewing model said: it objected to the translation, as a gate");
        assertThat(DraftReview.findingNote(review)).isEqualTo(DraftReview.MODEL_OPINION);
        assertThat(DraftReview.findingNote(schema)).isNull();
    }

    @Test
    void whatIsNotListedIsCounted() {
        assertThat(DraftReview.more(5)).isEqualTo("And 5 more.");
        assertThat(DraftReview.more(0)).isNull();
    }

    private static CheckFinding finding(final Check check,
                                        final CheckState state,
                                        final boolean met,
                                        final String... said) {
        return new CheckFinding(check, state, met, List.of(said), 0);
    }

    private static SupervisorAttempt judged(final AttemptStatus status, final String bindingUuid, final Long inputId) {
        return new SupervisorAttempt(7L, new DocRef("LearningFlow", "doc-1"),
                new LearnerRef("p-1", "learningFlow"), "FIREWALL", "Raw Events", inputId, "node1a",
                PromotionMode.REVIEW, status, null, bindingUuid, 0.9, 0L, 0L, 0L, false, 0L, 0L, List.of(), false,
                null, List.of(new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0)), null, null);
    }

    private static SupervisorAttempt judged(final CheckResult result) {
        return new SupervisorAttempt(7L, new DocRef("LearningFlow", "doc-1"),
                new LearnerRef("p-1", "learningFlow"), "FIREWALL", "Raw Events", 1L, "node1a",
                PromotionMode.REVIEW, AttemptStatus.AWAITING_REVIEW, null, "b-1", 0.9, 0L, 0L, 0L, false, 0L, 0L,
                List.of(), false, null, List.of(result), null, null);
    }

    private static SupervisorAttempt decided(final AttemptStatus status, final String decision) {
        return new SupervisorAttempt(7L, new DocRef("LearningFlow", "doc-1"),
                new LearnerRef("p-1", "learningFlow"), "FIREWALL", "Raw Events", 1L, "node1a",
                PromotionMode.AUTOMATIC, status, decision, "b-1", 0.97, 0L, 0L, 0L, false, 0L, 0L, List.of(), false,
                null, List.of(), null, null);
    }

    private static SupervisorAttempt run(final AttemptStatus status, final String bindingUuid) {
        return new SupervisorAttempt(7L, new DocRef("LearningFlow", "doc-1"),
                new LearnerRef("p-1", "learningFlow"), "FIREWALL", "Raw Events", 1L, "node1a",
                PromotionMode.REVIEW, status, null, bindingUuid, 0.9, 0L, 0L, 0L, false, 0L, 0L, List.of(), false,
                null, List.of(), null, null);
    }
}
