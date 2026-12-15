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

import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.StopCause;
import stroom.learningflow.shared.StopReport;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the rounds of a learning session: which candidate is the best so far, when a round repeats the one
/// before, and the records each round is held to.
class TestRounds {

    private static final ElementId REVIEW = new ElementId("Review");

    @Test
    void thereIsNoBestBeforeAnyRoundHasLearnedOne() {
        final Rounds rounds = new Rounds();

        assertThat(rounds.best()).isEmpty();
        assertThat(rounds.round()).isOne();
        assertThat(rounds.began()).isEmpty();
    }

    @Test
    void aCandidateThatClearsTheGatesIsBetterThanOneThatDoesNot() {
        final Rounds rounds = new Rounds();
        rounds.offer(null, judged(0.9, 0, 1.0, 0), true);
        rounds.begin("its review objected");
        rounds.offer(null, judged(1.0, 0, 1.0, 0), false);

        assertThat(rounds.best()).hasValueSatisfying(best -> assertThat(best.round()).isOne());
    }

    @Test
    void fewerBlockingObjectionsComeBeforeFewerUnknownsAndFewerUnknownsBeforeFewerRecordsShort() {
        final Rounds objections = new Rounds();
        objections.offer(null, judged(0.5, 1, 0.5, 9), false);
        objections.begin("a");
        objections.offer(null, judged(1.0, 2, 1.0, 0), false);
        assertThat(objections.best()).hasValueSatisfying(best -> assertThat(best.round()).isOne());

        final Rounds unknowns = new Rounds();
        unknowns.offer(null, judged(0.5, 0, 0.9, 9), false);
        unknowns.begin("a");
        unknowns.offer(null, judged(1.0, 0, 0.5, 0), false);
        assertThat(unknowns.best()).hasValueSatisfying(best -> assertThat(best.round()).isOne());

        final Rounds shortOn = new Rounds();
        shortOn.offer(null, judged(0.5, 0, 1.0, 2), false);
        shortOn.begin("a");
        shortOn.offer(null, judged(1.0, 0, 1.0, 3), false);
        assertThat(shortOn.best()).hasValueSatisfying(best -> assertThat(best.round()).isOne());
    }

    @Test
    void ofTwoAlikeTheLaterIsBest() {
        final Rounds rounds = new Rounds();
        rounds.offer(null, judged(0.8, 0, 1.0, 1), false);
        rounds.begin("a");
        rounds.offer(null, judged(0.8, 0, 1.0, 1), false);

        assertThat(rounds.best()).hasValueSatisfying(best -> assertThat(best.round()).isEqualTo(2));
    }

    @Test
    void aCandidateOfferedAgainInItsRoundReplacesItsOfferEvenWhenWorse() {
        // Offered again once reviewed, with the review's objections: that is how it was judged
        final Rounds rounds = new Rounds();
        rounds.offer(null, judged(0.9, 0, 1.0, 0), true);
        rounds.offer(null, judged(0.9, 3, 1.0, 0), true);

        assertThat(rounds.best()).hasValueSatisfying(best -> assertThat(best.objections()).isEqualTo(3));
    }

    @Test
    void aRoundRepeatsTheOneBeforeOnlyOnTheSameGatesAndTheSameRecords() {
        final Rounds rounds = new Rounds();

        assertThat(rounds.repeats(Set.of(Check.YIELD), List.of("r1", "r2"))).isFalse();
        assertThat(rounds.repeats(Set.of(Check.YIELD), List.of("r1", "r2"))).isTrue();
        assertThat(rounds.repeats(Set.of(Check.YIELD), List.of("r1", "r3"))).isFalse();
        assertThat(rounds.repeats(Set.of(Check.YIELD, Check.QUALITY), List.of("r1", "r3"))).isFalse();
    }

    @Test
    void eachRoundIsHeldToTheRecordsOfEveryRoundBeforeItAndItsCandidateKeepsOnlyThose() {
        final Rounds rounds = new Rounds();
        rounds.begin("the first fell short");
        rounds.held(List.of("a"));
        rounds.begin("the second fell short");
        rounds.held(List.of("b"));
        rounds.begin("its review objected");

        assertThat(rounds.held()).containsExactly("a", "b");
        assertThat(rounds.heldBy(1)).isEmpty();
        assertThat(rounds.heldBy(2)).containsExactly("a");
        assertThat(rounds.heldBy(4)).containsExactly("a", "b");
        assertThat(rounds.began()).containsExactly(
                "Round 2 began because the first fell short",
                "Round 3 began because the second fell short",
                "Round 4 began because its review objected");
    }

    @Test
    void whyEachRoundBeganIsAddedToAStopReport() {
        final Rounds rounds = new Rounds();
        final StopReport report = new StopReport(StopCause.OTHER, null, "Stopped.", List.of("It was here."),
                List.of());

        assertThat(rounds.into(report)).isSameAs(report);
        assertThat(rounds.into(null)).isNull();
        rounds.begin("its review objected");
        assertThat(rounds.into(report).getDetails())
                .containsExactly("It was here.", "Round 2 began because its review objected");
    }

    /// A judgement with the given score, blocking objections of a failed review, share of records translated
    /// rather than written as marked Unknowns, and number of records that fell short.
    private static Judged judged(final double score, final int objections, final double kept, final int shortOn) {
        final List<Judgement> judgements = new ArrayList<>();
        judgements.add(new Judgement(CheckSetting.of(Check.GAPS, CheckState.ADVICE),
                new Score(Check.GAPS, kept, List.of())));
        if (objections > 0) {
            final List<StoredError> errors = IntStream.range(0, objections)
                    .mapToObj(each -> new StoredError(Severity.ERROR, null, REVIEW, "Objection " + each))
                    .toList();
            judgements.add(new Judgement(new CheckSetting(Check.MODEL_REVIEW, CheckState.GATE, 1.0, null),
                    new Score(Check.MODEL_REVIEW, 0.0, errors)));
        }
        return new Judged(null, List.of(Verdict.of(judgements)), score, 1, null, List.of(),
                Set.copyOf(IntStream.range(0, shortOn).boxed().toList()));
    }
}
