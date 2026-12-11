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
import stroom.learningflow.learning.Advisor;
import stroom.learningflow.learning.Advisors;
import stroom.learningflow.learning.Exchange;
import stroom.learningflow.learning.FlowExamples;
import stroom.learningflow.learning.Question;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.FlowExample;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Decision.Deferred;
import stroom.learningflow.stage.DeferredWorker;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.Learner;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// Tests that the deferred learning worker carries several sessions at once, never more than its
/// concurrency, and that each session's outcome is its own.
///
/// Every session here is a different learner of one document, each parked by its stream's task awaiting the
/// model, as after a reset that points a document at several feeds.
class TestDeferredLearningConcurrency {

    private static final Golden CSV = Scenarios.corpus("001_csv_with_header");
    private static final String XSLT = Scenarios.resource("csv-logon.xsl");
    private static final String DOC = "doc-1";
    private static final Duration PATIENCE = Duration.ofSeconds(30);

    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger mostActive = new AtomicInteger();

    @AfterEach
    void stopThePool() {
        pool.shutdownNow();
    }

    private static LearningFlowDoc doc() {
        return Scenarios.document()
                .uuid(DOC)
                .name("door-access")
                .learningMode(LearningMode.AUTOMATIC)
                .flow(FlowExamples.flow(FlowExample.TARGET_FIRST))
                .allowedElements(List.of("DSParser", "XSLTFilter"))
                .minRecordsToLearn(5)
                .checks(List.of(
                        new CheckSetting(Check.COMPILE, CheckState.GATE, 1.0, null),
                        CheckSetting.of(Check.WHOLENESS, CheckState.GATE),
                        CheckSetting.of(Check.CONFORMANCE, CheckState.OFF),
                        CheckSetting.of(Check.QUALITY, CheckState.OFF),
                        CheckSetting.of(Check.RULES, CheckState.OFF),
                        CheckSetting.of(Check.PRESERVATION, CheckState.GATE),
                        CheckSetting.of(Check.FIDELITY, CheckState.GATE),
                        CheckSetting.of(Check.REGRESSION, CheckState.GATE)))
                .build();
    }

    private static Learner learner(final int i) {
        return new Learner("pipeline-" + i, "learningFlow");
    }

    /// Parks one session for each of the given number of learners, each with a stream of its own.
    private static void parked(final Scenarios scenarios, final int learners) {
        final LearningFlowDoc doc = scenarios.documents.put(doc());
        for (int i = 1; i <= learners; i++) {
            final Input input = scenarios.inputs.put(
                    new Input(i, "DOOR-ACCESS-" + i, "Raw Events", Map.of("Format", "CSV"), CSV.input()));
            assertThat(scenarios.stage(Script.of()).decide(doc, learner(i), input).decision())
                    .isInstanceOf(Deferred.class);
        }
        assertThat(scenarios.attempts.forDocument(DOC, 100)).extracting(Recorded::status)
                .hasSize(learners)
                .containsOnly(AttemptStatus.AWAITING_MODEL);
    }

    private static Script learning(final Scenarios scenarios) {
        return scenarios.script(CSV.configuration(), XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(CSV.configuration()))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(XSLT));
    }

    /// Returns a worker that runs its sessions on the pool and counts how many are running at once.
    ///
    /// The count is taken around each session's own work, not around the pool's thread: the work ends before
    /// the session's future completes and before its place goes to the next session, so the count can't
    /// show a session as running after the pass has moved on.
    private DeferredWorker watched(final Scenarios scenarios, final Advisors advisors, final int concurrency) {
        return scenarios.worker(advisors, pool, concurrency, work -> (stage, streamHeld) -> {
            mostActive.accumulateAndGet(active.incrementAndGet(), Math::max);
            try {
                return work.carry(stage, streamHeld);
            } finally {
                active.decrementAndGet();
            }
        });
    }

    /// Runs a pass on a thread of its own, because a pass returns only when every session has finished.
    private CompletableFuture<Integer> pass(final DeferredWorker worker) {
        return CompletableFuture.supplyAsync(() -> worker.advance(10), pool);
    }

    private static List<AttemptStatus> statuses(final Scenarios scenarios) {
        return scenarios.attempts.forDocument(DOC, 100).stream().map(Recorded::status).toList();
    }

    @Test
    void noMoreThanTheConcurrencyRunAtOnceAndTheRestStartAsTheyFinish() throws Exception {
        final Scenarios scenarios = new Scenarios();
        parked(scenarios, 6);
        final Semaphore answers = new Semaphore(0);
        final CountDownLatch fourAsking = new CountDownLatch(4);
        final AtomicInteger asking = new AtomicInteger();
        final Advisors advisors = document -> new Held(learning(scenarios), answers, fourAsking, asking);

        final CompletableFuture<Integer> pass = pass(watched(scenarios, advisors, 4));

        assertThat(fourAsking.await(PATIENCE.toSeconds(), TimeUnit.SECONDS))
                .describedAs("four sessions asked their first question at once").isTrue();
        // Long enough for a fifth and sixth to have started, had anything let them.
        Thread.sleep(300);
        assertThat(asking).describedAs("the other two wait for a session to finish").hasValue(4);
        assertThat(pass).isNotDone();

        answers.release(Integer.MAX_VALUE / 2);
        final int advanced = pass.get(PATIENCE.toSeconds(), TimeUnit.SECONDS);

        assertThat(advanced).isEqualTo(6);
        assertThat(asking).describedAs("the last two started as the first finished").hasValue(6);
        assertThat(mostActive).hasValue(4);
        assertThat(statuses(scenarios)).hasSize(6).containsOnly(AttemptStatus.PROMOTED);
        IntStream.rangeClosed(1, 6).forEach(i -> assertThat(scenarios.learnerBindings.forLearner(learner(i)))
                .describedAs("learner %s learned its own binding", i)
                .hasSize(1));
    }

    @Test
    void aConcurrencyOfOneCarriesThemOneAfterAnother() throws Exception {
        final Scenarios scenarios = new Scenarios();
        parked(scenarios, 3);
        final Advisors advisors = document -> learning(scenarios);

        final int advanced = pass(watched(scenarios, advisors, 1))
                .get(PATIENCE.toSeconds(), TimeUnit.SECONDS);

        assertThat(advanced).isEqualTo(3);
        assertThat(mostActive).hasValue(1);
        assertThat(statuses(scenarios)).containsOnly(AttemptStatus.PROMOTED);
    }

    @Test
    void aPassLooksAgainAsPlacesFreeSoSessionsBeyondItsFirstLookAreCarriedInTheSamePass() throws Exception {
        // Each look takes two of the five waiting; a pass used to carry only those, leaving the other three for
        // the job's next pass however soon the first two finished
        final Scenarios scenarios = new Scenarios();
        parked(scenarios, 5);
        final Advisors advisors = document -> learning(scenarios);
        final DeferredWorker worker = watched(scenarios, advisors, 2);

        final int advanced = CompletableFuture.supplyAsync(() -> worker.advance(2), pool)
                .get(PATIENCE.toSeconds(), TimeUnit.SECONDS);

        assertThat(advanced).isEqualTo(5);
        assertThat(mostActive.get()).isBetween(1, 2);
        assertThat(statuses(scenarios)).hasSize(5).containsOnly(AttemptStatus.PROMOTED);
    }

    @Test
    void aSessionThatFailsDoesNotStopTheOthers() throws Exception {
        final Scenarios scenarios = new Scenarios();
        parked(scenarios, 4);
        final AtomicInteger made = new AtomicInteger();
        // The first advisor made fails on its first question, as a model that refuses a key would.
        final Advisors advisors = document -> made.getAndIncrement() == 0
                ? new Failing()
                : learning(scenarios);

        final int advanced = pass(watched(scenarios, advisors, 4))
                .get(PATIENCE.toSeconds(), TimeUnit.SECONDS);

        assertThat(advanced).describedAs("the three that learned").isEqualTo(3);
        assertThat(statuses(scenarios)).filteredOn(status -> status == AttemptStatus.PROMOTED).hasSize(3);
        assertThat(statuses(scenarios)).filteredOn(status -> status != AttemptStatus.PROMOTED)
                .describedAs("the failed session is closed, not left waiting")
                .singleElement()
                .isNotEqualTo(AttemptStatus.AWAITING_MODEL);
    }

    @Test
    void anErrorLeavesThePassOnceTheOtherSessionsHaveFinished() {
        // An Error is not a session's failure to record and move past. The pass waits for the sessions already
        // running, so none is left behind it, then throws the Error itself, as it did when sessions ran on the
        // pass's own thread.
        //
        // The dying session waits until the other two have asked their first question, so that both are
        // running beside it when it dies; otherwise the pass might not have started them yet, and would not.
        final Scenarios scenarios = new Scenarios();
        parked(scenarios, 3);
        final CountDownLatch othersAsking = new CountDownLatch(2);
        final Semaphore answered = new Semaphore(Integer.MAX_VALUE / 2);
        final AtomicInteger asking = new AtomicInteger();
        final AtomicInteger made = new AtomicInteger();
        final Advisors advisors = document -> made.getAndIncrement() == 0
                ? new Dying(othersAsking)
                : new Held(learning(scenarios), answered, othersAsking, asking);

        assertThatThrownBy(() -> watched(scenarios, advisors, 4).advance(10))
                .isInstanceOf(NodeDied.class);

        assertThat(active).describedAs("nothing left running").hasValue(0);
        assertThat(statuses(scenarios)).filteredOn(status -> status == AttemptStatus.PROMOTED)
                .describedAs("the sessions running beside it finished").hasSize(2);
    }

    @Test
    void afterAnErrorNoMoreSessionsStart() {
        // One at a time, so the first session dies before any other has started. The other two are left
        // waiting for a pass on a node that is not dying.
        final Scenarios scenarios = new Scenarios();
        parked(scenarios, 3);
        final AtomicInteger made = new AtomicInteger();
        final Advisors advisors = document -> made.getAndIncrement() == 0
                ? new Dying(null)
                : learning(scenarios);

        assertThatThrownBy(() -> watched(scenarios, advisors, 1).advance(10))
                .isInstanceOf(NodeDied.class);

        assertThat(made).describedAs("no other session was started").hasValue(1);
        assertThat(statuses(scenarios)).filteredOn(status -> status == AttemptStatus.AWAITING_MODEL)
                .hasSize(2);
    }

    @Test
    void theWorkerRefusesAConcurrencyOfNone() {
        final Scenarios scenarios = new Scenarios();

        assertThatThrownBy(() ->
                        watched(scenarios, document -> Script.of(), 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one");
    }

    /// An advisor that holds its first question until the test lets answers through, so that the test can see
    /// how many sessions are asking at once.
    private static final class Held implements Advisor {

        private final Script script;
        private final Semaphore answers;
        private final CountDownLatch arrived;
        private final AtomicInteger asking;
        private boolean first = true;

        private Held(final Script script,
                     final Semaphore answers,
                     final CountDownLatch arrived,
                     final AtomicInteger asking) {
            this.script = script;
            this.answers = answers;
            this.arrived = arrived;
            this.asking = asking;
        }

        @Override
        public String ask(final List<Exchange> transcript, final Question question) {
            if (first) {
                first = false;
                asking.incrementAndGet();
                arrived.countDown();
                try {
                    answers.acquire();
                } catch (final InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while held", e);
                }
            }
            return script.ask(transcript, question);
        }

        @Override
        public long tokensUsed() {
            return script.tokensUsed();
        }
    }

    /// An advisor whose model fails every call.
    private static final class Failing implements Advisor {

        @Override
        public String ask(final List<Exchange> transcript, final Question question) {
            throw new IllegalStateException("The model refused the key");
        }
    }

    /// An advisor whose node dies at the first question, once the other sessions it waits for have started.
    private static final class Dying implements Advisor {

        private final CountDownLatch others;

        /// @param others What to wait for before dying, or null to die at once.
        private Dying(final CountDownLatch others) {
            this.others = others;
        }

        @Override
        public String ask(final List<Exchange> transcript, final Question question) {
            if (others != null) {
                try {
                    assertThat(others.await(PATIENCE.toSeconds(), TimeUnit.SECONDS))
                            .describedAs("the other sessions started").isTrue();
                } catch (final InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for the others", e);
                }
            }
            throw new NodeDied();
        }
    }

    /// Simulates the node's JVM dying, as an Error that nothing catches.
    private static final class NodeDied extends Error {

    }
}
