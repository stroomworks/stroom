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
import stroom.learningflow.pack.DemoDocument;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Attempts.Turn;
import stroom.learningflow.stage.Input;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests that a session resumed after a later round parked replays its rounds as they were walked.
///
/// A round after the first keeps the chain and parser the round before it settled, and is asked only for
/// the transform. A resumed session replays its recorded answers from the start, so its later rounds must
/// start where they started the first time, at the transform, or the replay would ask a question the record
/// did not answer at that turn. Here the second round's transform is answered and the budget runs out, so the
/// session parks; a person grants it more, the worker resumes it, the second round's answer is replayed, and
/// only the third round's transform is put to the model. That is a relearning's way: a first learning whose
/// later round runs out drafts the candidate an earlier round passed instead.
///
/// The stream has eight logons, which the sample holds, and four logoffs beyond it. The first two answers
/// translate only logons, the third translates both.
class TestScenario69AResumedSessionCarriesOnFromItsLastRound {

    private static final String DOC = "doc-1";
    private static final String FEED = "DOOR-ACCESS";
    private static final Golden CSV = Scenarios.corpus("001_csv_with_header");
    private static final String TRANSLATES_BOTH = Scenarios.resource("csv-logon.xsl");
    private static final String LOGON_ONLY = Scenarios.resource("csv-logon-only.xsl");
    /// Twelve records: eight logons, then four logoffs that the sample never reaches.
    private static final String STREAM = stream();

    /// The first round falls short over the whole stream, so the second is asked before anything is bound.
    /// When the second runs out of tokens the session does not park with nothing: the first round's candidate
    /// passed on the sample, so it is drafted for a person, saying why it waits.
    @Test
    void aFirstLearningWhoseSecondRoundRunsOutDraftsTheFirstRoundsCandidate() {
        final Scenarios scenarios = new Scenarios();
        // The whole stream is in memory, so the first round is judged over the logoffs before it is bound
        final Input input = new Input(1L, FEED, "Raw Events", Map.of(), STREAM, "pipeline-1");

        final Recorded drafted = runOutInTheSecondRound(scenarios, input);

        assertThat(drafted.status()).describedAs(String.valueOf(drafted.decision()))
                .isEqualTo(AttemptStatus.AWAITING_REVIEW);
        assertThat(drafted.decision())
                .contains("round 2 stopped without a candidate: Ran out of tokens")
                .contains("best candidate, from round 1 of 2")
                .contains("Round 2 began because the candidate of round 1 passed on the sample but failed");
        assertThat(scenarios.learnerBindings.forLearner(Scenarios.LEARNER))
                .describedAs("the first round's candidate is a draft, waiting for a person")
                .singleElement()
                .satisfies(binding -> assertThat(binding.isDraft()).isTrue());
    }

    /// The first round is bound, and the full pass over the held stream finds the logoffs, so the second is
    /// asked as a relearning of the binding.
    @Test
    void aSessionThatParkedInARoundAfterItsBindingIsResumedThere() {
        final Scenarios scenarios = new Scenarios();
        // Only the logons are in memory, so the first round is bound before the full pass reads the logoffs
        final int prefix = STREAM.indexOf("logoff") - "2020-06-17T08:08:00.000Z,user8,office,".length();
        final Input input = Input.streamed(1L, FEED, "Raw Events", Map.of(), STREAM.substring(0, prefix),
                "pipeline-1", () -> new ByteArrayInputStream(STREAM.getBytes(StandardCharsets.UTF_8)));

        final Recorded parked = parkInTheSecondRound(scenarios, input);

        assertThat(scenarios.learnerBindings.forLearner(Scenarios.LEARNER))
                .describedAs("the first round's binding serves while the session is parked")
                .hasSize(1);
        resumeAndLearnTheLogoffs(scenarios, parked);
    }

    // Runs the session until its budget runs out at the second round's transform, which keeps the first
    // round's chain and parser, and checks that it parked
    private static Recorded parkInTheSecondRound(final Scenarios scenarios, final Input input) {
        final Recorded parked = runOutInTheSecondRound(scenarios, input);
        assertThat(parked.status()).describedAs(String.valueOf(parked.decision())).isEqualTo(AttemptStatus.PARKED);
        assertThat(parked.decision()).startsWith("Ran out of tokens");
        return parked;
    }

    // Runs the session until its budget runs out at the second round's transform
    private static Recorded runOutInTheSecondRound(final Scenarios scenarios, final Input input) {
        // One token per question: the first round's four (chain, split, parser and transform) are within
        // it, and the second round's transform goes over it once answered
        final LearningFlowDoc doc = DemoDocument.configure(Scenarios.document())
                .checks(Scenarios.withoutReview(DemoDocument.checks())).uuid(DOC).name("door")
                .heldOutFraction(0.0)
                .sampleSizeLimit(200)
                .tokenBudget(4L)
                .build();
        scenarios.documents.put(doc);
        scenarios.inputs.put(input);
        scenarios.stage(Script.of()).decide(doc, Scenarios.LEARNER, input);
        final Script learning = scenarios.script(CSV.configuration(), LOGON_ONLY).charging(1L)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(CSV.configuration()))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(LOGON_ONLY))
                .expect(QuestionMatcher.configuration("XSLTFilter").withFeedbackMentioning("logoff"))
                .reply(Scenarios.fenced(LOGON_ONLY));

        assertThat(scenarios.worker(learning).advance(10)).isEqualTo(1);

        learning.verifyExhausted();
        return scenarios.attempts.forDocument(DOC, 10).getFirst();
    }

    // Grants the parked session more, lets the worker resume it, and checks that only the third round's
    // transform was put to the model
    private static void resumeAndLearnTheLogoffs(final Scenarios scenarios, final Recorded parked) {
        final LearningFlowDoc doc = scenarios.documents.byUuid(DOC).orElseThrow();
        scenarios.supervisorActions().grant(doc, parked.id(), 10L, 0L);
        final Script carryingOn = scenarios.script(CSV.configuration(), TRANSLATES_BOTH).charging(1L)
                .expect(QuestionMatcher.configuration("XSLTFilter").withFeedbackMentioning("logoff"))
                .reply(Scenarios.fenced(TRANSLATES_BOTH));

        assertThat(scenarios.worker(carryingOn).advance(10)).isEqualTo(1);

        final Recorded finished = scenarios.attempts.byId(parked.id()).orElseThrow();
        assertThat(carryingOn.asked()).describedAs(String.valueOf(finished.decision())).hasSize(1);
        carryingOn.verifyExhausted();
        assertThat(finished.status())
                .describedAs(String.valueOf(finished.decision()))
                .isEqualTo(AttemptStatus.PROMOTED);
        final List<Turn> turns = finished.turns();
        assertThat(turns).extracting(Turn::number)
                .containsExactlyElementsOf(IntStream.rangeClosed(1, turns.size()).boxed().toList());
        assertThat(turns).extracting(turn -> turn.question().lines().findFirst().orElseThrow())
                .describedAs("the chain, split and parser were asked once, the transform in each round")
                .satisfiesExactly(
                        chain -> assertThat(chain).startsWith("Chain"),
                        split -> assertThat(split).startsWith("Split"),
                        parser -> assertThat(parser).startsWith("Configure: DSParser"),
                        first -> assertThat(first).startsWith("Configure: XSLTFilter"),
                        second -> assertThat(second).startsWith("Configure: XSLTFilter"),
                        third -> assertThat(third).startsWith("Configure: XSLTFilter"));
        assertThat(scenarios.learnerBindings.forLearner(Scenarios.LEARNER)).hasSize(1);
    }

    private static String stream() {
        final StringBuilder text = new StringBuilder("dt,who,where,what\n");
        for (int i = 0; i < 12; i++) {
            text.append("2020-06-17T08:").append(String.format("%02d", i)).append(":00.000Z,user").append(i)
                    .append(",office,").append(i < 8
                            ? "logon"
                            : "logoff").append('\n');
        }
        return text.toString();
    }
}
