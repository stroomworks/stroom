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
import stroom.learningflow.shared.CheckResult;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.LearnerRef;
import stroom.learningflow.shared.PromotionMode;
import stroom.learningflow.shared.SupervisorAttempt;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestEvidence {

    @Test
    void theGatesComeFirstThenTheAdviceEachSayingWhetherItWasMet() {
        final List<CheckResult> results = List.of(
                new CheckResult(Check.TIMES, CheckState.ADVICE, 0.5, 1.0),
                new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0),
                new CheckResult(Check.QUALITY, CheckState.ADVICE, 0.8, 0.7),
                new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.9, 1.0));

        assertThat(Evidence.lines(results)).containsExactly(
                "Compiles: 100%, a gate it passed",
                "Valid against the target schema: 90%, a gate it fell short of, needing 100%",
                "Event times are plausible: 50%, advice it fell short of, which asks for 100%",
                "Events carry real content: 80%, advice it met");
    }

    /// A check that judged events one at a time names those that fell short by where they were in the output,
    /// so that a person can find them in the stream; the rest are counted.
    @Test
    void aCheckNamesTheEventsThatFellShortOfIt() {
        final List<CheckResult> results = List.of(
                new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.65, 1.0, List.of(2, 4, 5), 26),
                new CheckResult(Check.TIMES, CheckState.ADVICE, 0.9, 1.0, List.of(7), 1));

        assertThat(Evidence.lines(results)).containsExactly(
                "Valid against the target schema: 65%, a gate it fell short of, needing 100%; events 2, 4 and 5 "
                + "of its output fell short, and 23 more",
                "Event times are plausible: 90%, advice it fell short of, which asks for 100%; event 7 of its "
                + "output fell short");
    }

    @Test
    void noResultsSayNothing() {
        assertThat(Evidence.lines(null)).isEmpty();
        assertThat(Evidence.lines(List.of())).isEmpty();
    }

    /// Everything that counted against a draft is named in the question before it is approved, gates before
    /// advice, with the count spelled out.
    @Test
    void approvingNamesEveryCheckThatFellShort() {
        final List<CheckResult> results = List.of(
                new CheckResult(Check.TIMES, CheckState.ADVICE, 0.5, 1.0),
                new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0),
                new CheckResult(Check.QUALITY, CheckState.ADVICE, 0.6, 0.7),
                new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.9, 1.0));

        assertThat(Evidence.approveQuestion(results)).isEqualTo(
                "Approve this translation? It fell short of 1 gate: Valid against the target schema. It also fell "
                + "short of 2 pieces of advice: Event times are plausible, Events carry real content. It is put "
                + "to use for this feed, and every stream that waited for it is tried again.");
    }

    @Test
    void approvingADraftThatMetEveryCheckAsksPlainly() {
        final String plain = "Approve this translation? It is put to use for this feed, and every stream that "
                             + "waited for it is tried again.";

        assertThat(Evidence.approveQuestion(List.of(
                new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0))))
                .isEqualTo(plain);
        assertThat(Evidence.approveQuestion(null)).isEqualTo(plain);
        assertThat(Evidence.approveQuestion(List.of(
                new CheckResult(Check.TIMES, CheckState.ADVICE, 0.5, 1.0))))
                .isEqualTo("Approve this translation? It fell short of 1 piece of advice: Event times are "
                           + "plausible. It is put to use for this feed, and every stream that waited for it is "
                           + "tried again.");
    }

    /// A check that passed but said something, such as the records it found declared skipped, says so in its
    /// line and in the question before approving; one that fell short is already named for that.
    @Test
    void aCheckThatPassedButSaidSomethingIsNoted() {
        final List<CheckResult> results = List.of(
                new CheckResult(Check.TIMES, CheckState.ADVICE, 1.0, 1.0, null, null, 2),
                new CheckResult(Check.COMPLETENESS, CheckState.GATE, 1.0, 1.0, null, null, 1),
                new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.9, 1.0, null, null, 3),
                new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0));

        assertThat(Evidence.lines(results)).containsExactly(
                "Every record becomes an event or a declared skip: 100%, a gate it passed, with a note",
                "Valid against the target schema: 90%, a gate it fell short of, needing 100%",
                "Compiles: 100%, a gate it passed",
                "Event times are plausible: 100%, advice it met, with a note");
        assertThat(Evidence.noted(results))
                .containsExactly("Every record becomes an event or a declared skip", "Event times are plausible");
        assertThat(Evidence.approveQuestion(results)).isEqualTo(
                "Approve this translation? It fell short of 1 gate: Valid against the target schema. Every record "
                + "becomes an event or a declared skip and Event times are plausible passed with notes. It is put "
                + "to use for this feed, and every stream that waited for it is tried again.");
        assertThat(Evidence.approveQuestion(List.of(results.get(1)))).isEqualTo(
                "Approve this translation? Every record becomes an event or a declared skip passed with a note. It "
                + "is put to use for this feed, and every stream that waited for it is tried again.");
        assertThat(Evidence.noted(null)).isEmpty();
    }

    @Test
    void theApproveQuestionSaysWhatTheReviewingModelMadeOfIt() {
        final CheckResult compiles = new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0);
        final CheckResult passed = new CheckResult(Check.MODEL_REVIEW, CheckState.GATE, 1.0, 1.0, null, null, 2);
        final CheckResult passedSilently = new CheckResult(Check.MODEL_REVIEW, CheckState.ADVICE, 1.0, 1.0);
        final CheckResult notPassed = new CheckResult(Check.MODEL_REVIEW, CheckState.GATE, 0.0, 1.0, null, null,
                3);

        assertThat(Evidence.approveQuestion(List.of(compiles, passed))).isEqualTo(
                "Approve this translation? The reviewing model passed it, with 2 comments. It is put to use for "
                + "this feed, and every stream that waited for it is tried again.");
        assertThat(Evidence.approveQuestion(List.of(passedSilently))).isEqualTo(
                "Approve this translation? The reviewing model passed it. It is put to use for this feed, and "
                + "every stream that waited for it is tried again.");
        assertThat(Evidence.approveQuestion(List.of(compiles, notPassed)))
                .describedAs("named once, in its own words, and not again among the gates it fell short of")
                .isEqualTo("Approve this translation? The reviewing model did not pass it: read what it said "
                           + "first. It is put to use for this feed, and every stream that waited for it is tried "
                           + "again.");
        assertThat(Evidence.fellShort(List.of(compiles, notPassed))).isTrue();
        assertThat(Evidence.lines(List.of(passed, notPassed, passedSilently))).containsExactly(
                "Reviewed by a second model: passed, a gate, with 2 comments",
                "Reviewed by a second model: not passed, a gate it fell short of, with 3 comments",
                "Reviewed by a second model: passed, as advice");
    }

    @Test
    void aTranslationFellShortWhereAnyCheckWasNotMet() {
        assertThat(Evidence.fellShort(List.of(new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0),
                new CheckResult(Check.TIMES, CheckState.ADVICE, 0.5, 1.0)))).isTrue();
        assertThat(Evidence.fellShort(List.of(new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.9, 1.0))))
                .isTrue();
        assertThat(Evidence.fellShort(List.of(new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0))))
                .isFalse();
        assertThat(Evidence.fellShort(null)).isFalse();
    }

    @Test
    void whoDecidedIsSaidWithWhen() {
        assertThat(Evidence.reviewed(run(AttemptStatus.PROMOTED, "jo", 1_000L), ms -> "at " + ms))
                .isEqualTo("Approved by jo, at 1000");
        assertThat(Evidence.reviewed(run(AttemptStatus.REJECTED, "ann", null), ms -> "at " + ms))
                .isEqualTo("Rejected by ann");
        assertThat(Evidence.reviewed(run(AttemptStatus.AWAITING_REVIEW, null, null), ms -> "at " + ms))
                .isNull();
        assertThat(Evidence.reviewed(null, ms -> "at " + ms)).isNull();
    }

    private static SupervisorAttempt run(final AttemptStatus status, final String by, final Long when) {
        return new SupervisorAttempt(7L, new DocRef("LearningFlow", "doc-1"),
                new LearnerRef("p-1", "learningFlow"), "FIREWALL", "Raw Events", 1L, "node1a",
                PromotionMode.REVIEW, status, null, "b-1", 0.9, 0L, 0L, 0L, false, 0L, 0L, List.of(), false,
                null, List.of(), by, when);
    }
}
