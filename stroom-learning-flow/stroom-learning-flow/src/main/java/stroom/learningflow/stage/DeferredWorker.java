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

import stroom.learningflow.learning.Advisors;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Decision.Sentinel;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/// The deferred learning worker, run by the Learning Flow Deferred Learning job, which resumes the sessions
/// that are waiting for the model.
///
/// When a stream arrives for a learner that nothing serves, its task is deferred without any model call: a
/// session is opened and left waiting at its first question. This worker then resumes the session, outside
/// the processing task, at whatever pace the model answers. A promotion it reaches wakes the learner's
/// pipeline as any other promotion does, so the waiting streams are tried again.
///
/// A waiting session belongs to no node until a worker picks it up, so any node's worker may do so. Picking
/// it up means taking its learner's claim, and the session then belongs to that node until it finishes or
/// the claim's lease expires. The worker does not loop over a learner's streams: one pass advances each
/// waiting session once, and a session left waiting again is advanced by the next pass.
///
/// A pass carries several sessions at once, up to its concurrency, because a session spends nearly all its
/// time waiting for the model, and one slow session would otherwise hold up every session behind it. Each
/// runs with a stage of its own from the [SessionScope]. A pass carries one session per learner at a time, so
/// two threads never learn for one learner; it starts a waiting session whenever a place is free, and ends
/// only when every session it started has finished.
public final class DeferredWorker {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(DeferredWorker.class);
    /// How long a pass goes on looking for more waiting sessions as places free. Long enough for a full run of
    /// the scenario samples (about 45 minutes) to be carried in one pass, and bounded so that the pass ends,
    /// its sweep runs, and the job's next pass picks up what arrives after.
    static final long LOOKS_FOR_MS = 60L * 60L * 1000L;

    private final SessionScope sessionScope;
    private final Attempts attempts;
    private final Documents documents;
    private final Inputs inputs;
    private final DeletedPipelines deletedPipelines;
    private final Advisors advisors;
    private final Executor executor;
    private final int concurrency;
    private final Clock clock;

    /// @param sessionScope Gives each session, and the sweep after them, a stage and stream holder of its own.
    /// @param executor     Runs the sessions. It must be able to run `concurrency` of them at once.
    /// @param concurrency  The most sessions carried on at once; at least one.
    public DeferredWorker(final SessionScope sessionScope,
                          final Attempts attempts,
                          final Documents documents,
                          final Inputs inputs,
                          final DeletedPipelines deletedPipelines,
                          final Advisors advisors,
                          final Executor executor,
                          final int concurrency,
                          final Clock clock) {
        if (concurrency < 1) {
            throw new IllegalArgumentException("A pass must carry at least one session at a time, not "
                                               + concurrency);
        }
        this.sessionScope = sessionScope;
        this.attempts = attempts;
        this.documents = documents;
        this.inputs = inputs;
        this.deletedPipelines = deletedPipelines;
        this.advisors = advisors;
        this.executor = executor;
        this.concurrency = concurrency;
        this.clock = clock;
    }

    /// Advances the sessions waiting for the model, and the sessions whose node's claim has expired, oldest
    /// first. A session whose node died is resumed by this node from the turns it recorded, rather than
    /// started again from nothing.
    ///
    /// Sessions are started oldest first, up to the worker's concurrency at once, and the next starts as soon
    /// as one finishes. Whenever a place is free the pass looks again for sessions waiting, so that one that
    /// was not among the first it took, or that began waiting while the pass ran, starts then rather than
    /// after the pass: a pass that waited for its slowest session before looking again left nine sessions
    /// waiting half an hour in run LF12-10-B. Each look takes up to `limit` sessions. A session the pass has
    /// already carried is not taken again in the same pass, and a learner is carried by one session at a time.
    /// The pass stops looking after [#LOOKS_FOR_MS], so that its sweep runs and the job can stop it, and
    /// returns when every session it started has finished.
    ///
    /// A failure affects only its own session. A deleted pipeline or document, a stream removed by
    /// retention, or a model error closes or skips that session and the pass moves on to the next, because a
    /// job that stopped at the first bad session would never reach the good ones behind it.
    ///
    /// @param limit The most sessions one look takes on.
    /// @return How many sessions this pass advanced. A session another node took first, or one that is no
    ///         longer needed for its learner, is not counted, because nothing was learned for it here.
    public int advance(final int limit) {
        final long stopLooking = clock.millis() + LOOKS_FOR_MS;
        final List<CompletableFuture<Boolean>> carrying = new ArrayList<>();
        final Semaphore running = new Semaphore(concurrency);
        // Released each time a session finishes, for a pass with nothing new to start to wait on
        final Semaphore finished = new Semaphore(0);
        final AtomicInteger inFlight = new AtomicInteger();
        final AtomicBoolean fatal = new AtomicBoolean();
        final Set<Long> taken = new HashSet<>();
        final Set<Learner> busy = ConcurrentHashMap.newKeySet();
        try {
            while (!fatal.get()) {
                final List<Recorded> waiting = clock.millis() < stopLooking
                        ? waiting(limit, taken, busy)
                        : List.of();
                if (waiting.isEmpty()) {
                    if (inFlight.get() == 0) {
                        break;
                    }
                    // Nothing new to start: wait for a session to finish, then look again
                    finished.acquire();
                    continue;
                }
                for (final Recorded attempt : waiting) {
                    // Taken here, before the session is handed to the executor, so that sessions start in
                    // order and no more than the concurrency run at once whatever the executor allows.
                    running.acquire();
                    // After an Error nothing more is started. A session that ends with one sets the flag before
                    // it gives up its place, so the place taken above is enough to see it.
                    if (fatal.get()) {
                        running.release();
                        break;
                    }
                    final Learner learner = attempt.attempt().learner();
                    taken.add(attempt.id());
                    busy.add(learner);
                    inFlight.incrementAndGet();
                    carrying.add(carryAsync(attempt, fatal).whenComplete((advanced, failure) -> {
                        busy.remove(learner);
                        inFlight.decrementAndGet();
                        running.release();
                        finished.release();
                    }));
                }
                // Places taken by sessions that finished while this look's were starting are seen at the next
                finished.drainPermits();
            }
        } catch (final InterruptedException e) {
            // The job is being stopped. The sessions already started are left to finish, below; the rest wait
            // for the next pass.
            Thread.currentThread().interrupt();
            LOGGER.warn(() -> LogUtil.message("Deferred learning stopped after starting {} attempts",
                    carrying.size()));
        }
        int count = 0;
        Error error = null;
        for (final CompletableFuture<Boolean> session : carrying) {
            try {
                if (session.join()) {
                    count++;
                }
            } catch (final CompletionException e) {
                // Only an Error gets here: carryAsync turns every other failure into "not advanced". The other
                // sessions are still waited for, so none is left running when the Error leaves the pass.
                if (error == null && e.getCause() instanceof final Error cause) {
                    error = cause;
                } else {
                    LOGGER.error(() -> LogUtil.message("A session failed: {}", e.getMessage()), e);
                }
            }
        }
        if (error != null) {
            // An Error (out of memory, or a dying node) is not a session's failure to record and move past; it
            // leaves the pass as it would have had the session run on this thread.
            throw error;
        }
        final int advanced = count;
        LOGGER.debug(() -> LogUtil.message("Carried on {} of {} attempts awaiting the model or lapsed",
                advanced, carrying.size()));
        wakeSuperseded();
        return advanced;
    }

    /// Returns the sessions one look takes on: up to `limit` of those waiting for the model or lapsed, oldest
    /// first, leaving out those the pass has already taken and those of a learner it is carrying, and only
    /// the oldest of any learner's.
    private List<Recorded> waiting(final int limit, final Set<Long> taken, final Set<Learner> busy) {
        // Oldest first across both kinds, because a session with an expired claim has streams waiting on it
        // too, and a cluster that always has a full batch of waiting sessions must not leave it behind for
        // ever. The sessions this pass has taken may still be waiting, as one left at a person's question is,
        // so as many more are asked for, or they would fill the look and hide the newer ones.
        final int asked = limit + taken.size();
        final List<Recorded> candidates = new ArrayList<>(attempts.awaiting(asked));
        candidates.addAll(attempts.lapsed(clock.millis(), asked));
        candidates.sort(Comparator.comparingLong(Recorded::id));
        // One session per learner, because sessions run at once and a learner learns in one session at a time.
        // A learner normally has only one, since opening a session closes the one it replaces; this keeps a
        // second, however it arose, for a later look. An attempt in both lists is taken once.
        final Set<Long> ids = new HashSet<>(taken);
        final Set<Learner> learners = new HashSet<>(busy);
        final List<Recorded> waiting = new ArrayList<>();
        for (final Recorded candidate : candidates) {
            if (waiting.size() < limit
                && ids.add(candidate.id())
                && learners.add(candidate.attempt().learner())) {
                waiting.add(candidate);
            }
        }
        return waiting;
    }

    /// Starts carrying on one session, in a scope of its own. A session that fails with an exception is logged
    /// and counted as not advanced, so that one failure cannot hide the others' results. An Error is not
    /// caught: the future completes with it, and the pass throws it once the other sessions have finished.
    ///
    /// @param fatal Set when the session ends with an Error, before its place is given up.
    private CompletableFuture<Boolean> carryAsync(final Recorded attempt, final AtomicBoolean fatal) {
        final String taskName = "Learning Flow attempt " + attempt.id();
        try {
            return CompletableFuture
                    .supplyAsync(sessionScope.scoped(taskName,
                            (stage, streamHeld) -> carry(attempt, stage, streamHeld)), executor)
                    .exceptionally(failure -> {
                        final Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                                ? failure.getCause()
                                : failure;
                        if (cause instanceof final Error error) {
                            fatal.set(true);
                            throw error;
                        }
                        LOGGER.error(() -> LogUtil.message("Attempt {} could not be carried on: {}",
                                attempt.id(), failure.getMessage()), failure);
                        return false;
                    });
        } catch (final RuntimeException e) {
            // The executor refused the session. It is left waiting for the next pass.
            LOGGER.error(() -> LogUtil.message("Attempt {} could not be started: {}",
                    attempt.id(), e.getMessage()), e);
            return CompletableFuture.completedFuture(false);
        }
    }

    /// Wakes the streams that are waiting against a transform that has since been replaced, which no
    /// promotion's wake could reach (see [Stage#wakeSuperseded]). It runs after the sessions, so that
    /// anything this pass promoted is in force.
    private void wakeSuperseded() {
        try {
            sessionScope.scoped("Learning Flow wake superseded", (stage, streamHeld) -> {
                stage.wakeSuperseded();
                return true;
            }).get();
        } catch (final RuntimeException e) {
            // A failed sweep is tried again by the next pass; the sessions advanced before it are not
            // affected.
            LOGGER.error(() -> LogUtil.message("Streams waiting on a replaced transform could not be woken: {}",
                    e.getMessage()), e);
        }
    }

    private boolean carry(final Recorded attempt, final Stage stage, final StreamHeld streamHeld) {
        // A deleted pipeline's learning stops at once, because resuming its session would spend money on
        // the model for a pipeline that will never run what it learns.
        if (deletedPipelines.isDeleted(attempt.attempt().learner().pipelineUuid())) {
            return abandon(attempt, "The pipeline this learner is in has been deleted");
        }
        final Optional<LearningFlowDoc> doc = documents.byUuid(attempt.attempt().docUuid());
        if (doc.isEmpty()) {
            return abandon(attempt, "The Learning Flow has been deleted");
        }
        final Long inputId = attempt.attempt().inputId();
        // An improvement a person asked for has no stream behind it. Its sample is the corpus records its
        // binding was accepted on, reassembled by the stage.
        final Optional<Input> input = attempt.attempt().isImprovement()
                ? stage.improvementInput(attempt.attempt())
                : Optional.ofNullable(inputId).flatMap(inputs::byId);
        if (input.isEmpty()) {
            // The conversation is replayed over the sample, and the sample is the stream, so without it
            // there is nothing to resume from, and waiting longer will not bring it back.
            return abandon(attempt, attempt.attempt().isImprovement()
                    ? "The records the binding this was improving was accepted on are no longer held"
                    : "The stream this attempt was learning from is no longer held");
        }
        try {
            // Each session has its own holder, so this stream's year and time zone are what the Stroom functions
            // a judged stylesheet calls see, whatever other sessions are running.
            if (!attempt.attempt().isImprovement()) {
                streamHeld.hold(inputId, attempt.attempt().learner());
            }
            // A sentinel means the session was not this pass's to advance: another node had taken it, a draft
            // awaits review, the learner gave up, or learning was disabled while it waited. The stage has
            // recorded this against the session; this pass simply did not advance it.
            // The advisor uses the question text the session was started with, not the Learning Flow's text
            // today, because a session is a conversation and the model is shown its own history as it
            // resumes.
            final StageRun run = stage.resume(doc.get(), attempt.id(), input.get(),
                    advisors.of(doc.get(), attempt.attempt().askedWith()));
            return !(run.decision() instanceof Sentinel);
        } catch (final RuntimeException e) {
            // The stage has already recorded the outcome against the session; the pass goes on.
            LOGGER.error(() -> LogUtil.message("Attempt {} could not be carried on: {}",
                    attempt.id(), e.getMessage()), e);
            return false;
        }
    }

    private boolean abandon(final Recorded attempt, final String reason) {
        LOGGER.warn(() -> LogUtil.message("Attempt {} abandoned: {}", attempt.id(), reason));
        attempts.closed(attempt.id(), AttemptStatus.ABANDONED, reason, null, null, 0L);
        return false;
    }
}
