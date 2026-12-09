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
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckResult;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.stage.Decision.Drafted;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the evidence `Sessions` keeps about how a session's candidate was judged: one result per check, at
/// its lowest over the steps, and, for a check that judges events one at a time, where the events that fell
/// short were.
class TestSessions {

    private static final CheckSetting CONFORMANCE = new CheckSetting(Check.CONFORMANCE, CheckState.GATE, 1.0, null);
    private static final CheckSetting COMPILE = new CheckSetting(Check.COMPILE, CheckState.GATE, 1.0, null);
    private static final CheckSetting COMPLETENESS = new CheckSetting(Check.COMPLETENESS, CheckState.GATE, 1.0,
            null);

    @Test
    void theEventsThatFellShortAreKeptByTheirPositionCountingFromOne() {
        // Scores count records from zero, in output order; a person counts from one
        final Verdict verdict = Verdict.of(List.of(
                new Judgement(COMPILE, new Score(Check.COMPILE, 1.0, List.of())),
                new Judgement(CONFORMANCE, new Score(Check.CONFORMANCE, 0.5, List.of(), Set.of(4, 0, 2)))));

        final List<CheckResult> evidence = Sessions.evidence(List.of(verdict));

        assertThat(evidence).containsExactly(
                new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0),
                new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.5, 1.0, List.of(1, 3, 5), 3));
    }

    @Test
    void onlyTheFirstFewEventsAreListedAndTheRestCounted() {
        final Set<Integer> failing = IntStream.range(0, 49).boxed().collect(Collectors.toSet());
        final Verdict verdict = Verdict.of(List.of(
                new Judgement(CONFORMANCE, new Score(Check.CONFORMANCE, 0.1, List.of(), failing))));

        final CheckResult result = Sessions.evidence(List.of(verdict)).getFirst();

        assertThat(result.getFailingRecords())
                .hasSize(CheckResult.MOST_LISTED)
                .startsWith(1, 2, 3);
        assertThat(result.getFailing()).isEqualTo(49);
    }

    @Test
    void aCheckOverSeveralStepsIsKeptAtItsLowestWithThatStepsEvents() {
        final Verdict parser = Verdict.of(List.of(
                new Judgement(CONFORMANCE, new Score(Check.CONFORMANCE, 0.9, List.of(), Set.of(9)))));
        final Verdict transform = Verdict.of(List.of(
                new Judgement(CONFORMANCE, new Score(Check.CONFORMANCE, 0.6, List.of(), Set.of(1, 2)))));

        assertThat(Sessions.evidence(List.of(parser, transform))).containsExactly(
                new CheckResult(Check.CONFORMANCE, CheckState.GATE, 0.6, 1.0, List.of(2, 3), 2));
    }

    /// How many different things a check said is kept with its score, counted as the findings count them,
    /// so that a person who may not read them can be told there is something to read. A check that said
    /// nothing keeps no count, as results did before what they said was counted.
    @Test
    void whatEachCheckSaidIsCountedWithItsScore() {
        final StoredError skipped = new StoredError(Severity.INFO, null, new ElementId("Scorecard"),
                "3 of 27 records declared skipped");
        final StoredError blank = new StoredError(Severity.INFO, null, new ElementId("Scorecard"), " ");
        final Verdict parser = Verdict.of(List.of(
                new Judgement(COMPLETENESS, new Score(Check.COMPLETENESS, 1.0, List.of(skipped))),
                new Judgement(COMPILE, new Score(Check.COMPILE, 1.0, List.of(blank)))));
        final Verdict transform = Verdict.of(List.of(
                new Judgement(COMPLETENESS, new Score(Check.COMPLETENESS, 1.0, List.of(skipped)))));

        final List<CheckResult> evidence = Sessions.evidence(List.of(parser, transform));

        assertThat(evidence).containsExactly(
                new CheckResult(Check.COMPILE, CheckState.GATE, 1.0, 1.0),
                new CheckResult(Check.COMPLETENESS, CheckState.GATE, 1.0, 1.0, null, null, 1));
        assertThat(evidence.get(1).getSaid())
                .describedAs("as the findings count it")
                .isEqualTo(Findings.said(Findings.of(List.of(parser, transform)).get(1)));
    }

    /// A draft that waits for a person on a document that would approve its own says why, in its line.
    @Test
    void aDraftsReasonIsInItsLine() {
        final Binding draft = Binding.builder().uuid("draft-1").build();

        assertThat(Sessions.reason(new Drafted(draft, 0.97, "learned from 3 records")))
                .isEqualTo("Awaiting review, scored 0.97: learned from 3 records");
        assertThat(Sessions.reason(new Drafted(draft, 0.97)))
                .describedAs("a draft in review mode waits for that alone")
                .isEqualTo("Awaiting review, scored 0.97");
    }
}
