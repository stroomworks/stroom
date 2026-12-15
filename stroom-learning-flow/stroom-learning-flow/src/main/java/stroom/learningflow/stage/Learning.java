/*
 * Copyright 2016-2026 Crown Copyright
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

import stroom.docref.DocRef;
import stroom.learningflow.extraction.DataSplitterStep;
import stroom.learningflow.fragment.FragmentCodes;
import stroom.learningflow.fragment.FragmentRunner;
import stroom.learningflow.fragment.FragmentWriter;
import stroom.learningflow.fragment.ServedStream;
import stroom.learningflow.fragment.Shortfalls;
import stroom.learningflow.learning.Advisor;
import stroom.learningflow.learning.AskedWith;
import stroom.learningflow.learning.Conversation;
import stroom.learningflow.learning.Exchange;
import stroom.learningflow.learning.FlaggedRecord;
import stroom.learningflow.learning.LearnedStep;
import stroom.learningflow.learning.Outcome;
import stroom.learningflow.learning.Outcome.Abandoned;
import stroom.learningflow.learning.Outcome.Learned;
import stroom.learningflow.learning.PromptCapture;
import stroom.learningflow.learning.Question;
import stroom.learningflow.learning.QuestionText;
import stroom.learningflow.learning.RecordedAdvisor;
import stroom.learningflow.learning.Sample;
import stroom.learningflow.learning.Settled;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.learning.StepRunner;
import stroom.learningflow.learning.StopReports;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.learning.TargetSchemas;
import stroom.learningflow.mapping.EmbeddedMapping;
import stroom.learningflow.scoring.Attempted;
import stroom.learningflow.scoring.Scorecard;
import stroom.learningflow.scoring.Scorer;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.LearnedUnknown;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.shared.PromotionMode;
import stroom.learningflow.shared.RecordBoundary;
import stroom.learningflow.shared.StopReport;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Decision.Drafted;
import stroom.learningflow.stage.Decision.GivenUp;
import stroom.learningflow.stage.Decision.Kept;
import stroom.learningflow.stage.Decision.Parked;
import stroom.learningflow.stage.Decision.Promoted;
import stroom.learningflow.stage.Decision.Rebound;
import stroom.learningflow.stage.ModelReview.Reviewed;
import stroom.learningflow.stage.RegressionSet.Accepted;
import stroom.learningflow.stage.Sessions.Recorder;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.learningflow.transformation.LearnedStylesheetCheck;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;
import stroom.util.shared.ElementId;
import stroom.util.shared.NullSafe;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/// Runs the learning in a session: a first learning, a relearning or an improvement, through to a binding.
/// It holds the conversation with the model over the sample, runs the held stream in full and settles it
/// round by round, applies the static check of what a learned stylesheet may use, resumes a session where
/// it stopped, and rebuilds a session's prompts for a person to inspect.
///
/// [Stage] opens a session for a stream, and the deferred worker resumes it through [Stage]. An instance
/// lives in one pipeline scope, like the [Stage] that creates it.
public final class Learning {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(Learning.class);

    private static final long SPEND_WINDOW_MS = SpendBreaker.WINDOW_MS;
    /// The element id that the stage's own diagnostics are reported against.
    private static final ElementId STAGE = new ElementId("Stage");
    private static final ElementId PERMITTED = new ElementId("Permitted");
    /// The XSLT instructions and functions a learned stylesheet may use. It is currently hard-coded; the
    /// intention is to make it maintainable by an administrator.
    private static final AiXsltAllowList ALLOW_LIST = AiXsltAllowList.hardCoded();
    /// The Data Splitter element type, whose output is always `records` containing `record` elements.
    private static final String DATA_SPLITTER = DataSplitterStep.ELEMENT_TYPE;
    /// The element type a record of the chain's output is judged as when it is served. The scorers that
    /// judge content treat it as the output of a transform, i.e. any element that is not a parser.
    private static final String TRANSFORM = XsltStep.ELEMENT_TYPE;
    /// The maximum number of rounds a session runs before it is parked for a person. A session is normally
    /// limited by its token and time budgets; this is a backstop for documents whose budgets are set very
    /// high.
    static final int MOST_ROUNDS = 10;
    /// Why a candidate waits for a person when the review, as a gate, could not be done. It is the same words
    /// whatever the cause: why it could not be done can quote the provider or the model's reply, and the
    /// decision is shown to anyone who may view the pipeline, so the cause is kept in what the review said,
    /// which only someone who may view the data is shown.
    static final String UNREAD = "the reviewing model could not review it; read why in what the checks found "
                                 + "before you approve it";
    /// How many records that fell short of the bar a full pass keeps as evidence: enough to show the kinds
    /// that need learning, and few enough to put to a model.
    static final int EVIDENCE = 5;

    private final List<StepRunner> runners;
    private final List<Scorer> scorers;
    private final TargetSchemas targetSchemas;
    private final Attempts attempts;
    private final LearnerBindings learnerBindings;
    private final LearnerStates states;
    private final Spend spend;
    private final SpendBreaker breaker;
    private final Guidance guidance;
    private final FlaggedRecords flaggedRecords;
    private final Outputs outputs;
    private final RegressionSet regressionSet;
    private final Wake wake;
    private final Places places;
    private final FragmentWriter writer;
    private final FragmentCodes codes;
    private final Clock clock;
    private final Duration lease;
    private final String node;
    private final Promotion promotion;
    private final Sessions sessions;
    private final Judging judging;
    private final FragmentRunner fragmentRunner;

    /// @param runners Runs each element of a candidate chain.
    /// @param scorers The installed scorers.
    /// @param targetSchemas Resolves a document's target schema.
    /// @param attempts The session records.
    /// @param learnerBindings The bindings.
    /// @param states Each learner's state.
    /// @param spend The cluster-wide count of what each document has spent on its model.
    /// @param breaker The spend breaker.
    /// @param guidance The guidance people have left for each learner.
    /// @param flaggedRecords The records people marked as translated wrongly when asking for a revision.
    /// @param outputs What each binding produced from each stream.
    /// @param regressionSet The corpus records each binding was accepted on.
    /// @param wake Wakes a learner's pipeline.
    /// @param places Where a learner's fragments are kept.
    /// @param writer Writes what a session learned as a fragment.
    /// @param codes Reads a fragment's documents.
    /// @param clock The source of the current time.
    /// @param lease How long a claim on a learner lasts unless it is renewed by a heartbeat.
    /// @param node This node's name.
    /// @param promotion Writes drafts and promotes them.
    /// @param sessions Opens, runs and records sessions.
    /// @param judging Judges what a session learned.
    /// @param fragmentRunner Runs a fragment in the same way the pipeline will.
    Learning(final List<StepRunner> runners,
             final List<Scorer> scorers,
             final TargetSchemas targetSchemas,
             final Attempts attempts,
             final LearnerBindings learnerBindings,
             final LearnerStates states,
             final Spend spend,
             final SpendBreaker breaker,
             final Guidance guidance,
             final FlaggedRecords flaggedRecords,
             final Outputs outputs,
             final RegressionSet regressionSet,
             final Wake wake,
             final Places places,
             final FragmentWriter writer,
             final FragmentCodes codes,
             final Clock clock,
             final Duration lease,
             final String node,
             final Promotion promotion,
             final Sessions sessions,
             final Judging judging,
             final FragmentRunner fragmentRunner) {
        this.runners = runners;
        this.scorers = scorers;
        this.targetSchemas = targetSchemas;
        this.attempts = attempts;
        this.learnerBindings = learnerBindings;
        this.states = states;
        this.spend = spend;
        this.breaker = breaker;
        this.guidance = guidance;
        this.flaggedRecords = flaggedRecords;
        this.outputs = outputs;
        this.regressionSet = regressionSet;
        this.wake = wake;
        this.places = places;
        this.writer = writer;
        this.codes = codes;
        this.clock = clock;
        this.lease = lease;
        this.node = node;
        this.promotion = promotion;
        this.sessions = sessions;
        this.judging = judging;
        this.fragmentRunner = fragmentRunner;
    }

    /// Resumes a session that stopped at a question, with the answers it has been given so far. The
    /// conversation is replayed from the start over the same sample, with each question answered from the
    /// recorded turns until they run out. This re-derives everything those answers produced (the chain, the
    /// record boundary, the records, the targets, and each element's configuration and output), because all
    /// of it follows from the sample and the answers. Questions beyond the recorded turns are put to
    /// `answerer`: the model, when the worker is advancing a deferred session, or an advisor that stops the
    /// session again.
    ///
    /// Whatever happens to the session, the stream is not errored here. It was read back from the store, and
    /// its own task is deferred waiting for the session; that task errors or serves it when it next runs.
    ///
    /// @param doc       The document.
    /// @param attemptId The session's id.
    /// @param input     The stream the session was opened on, which the session's row names, or the
    ///                  reassembled sample for an improvement.
    /// @param answerer  The advisor that answers questions beyond the recorded turns.
    /// @return The outcome of the session.
    public StageRun resume(final LearningFlowDoc doc, final long attemptId, final Input input,
                           final Advisor answerer) {
        final Recorded recorded = attempts.byId(attemptId)
                .orElseThrow(() -> new IllegalArgumentException("No attempt " + attemptId));
        final Learner learner = recorded.attempt().learner();
        // Resuming a session means claiming it. A session that has finished is not resumed, and one that
        // another node has claimed belongs to that node until its claim's lease expires.
        if (!attempts.claimed(attemptId, node, clock.millis(), sessions.claimUntil())) {
            return StageRun.refused(doc, learner, "Attempt " + attemptId + " is not this node's to carry on: it has "
                                         + "finished, or another node holds it");
        }
        // A session may have waited a long time, and the learner may have changed: an operator may have
        // disabled learning, a draft may be awaiting review, or the learner may have been given up. Then
        // whatever the session was learning is not wanted now, so it is closed rather than resumed into a
        // binding nobody asked for.
        final Optional<Binding> matched = promotion.bindingFor(learner);
        // A revision of a draft is what the draft awaiting review is waiting for, so that draft is no reason
        // to stop it.
        final Optional<Binding> blocking = recorded.attempt().isRevision()
                ? matched.filter(binding -> !binding.getUuid().equals(recorded.attempt().improving()))
                : matched;
        final Optional<String> stop = whyNotToCarryOn(doc, learner, blocking);
        if (stop.isPresent()) {
            Bookkeeping.record(LOGGER, () -> attempts.closed(attemptId, AttemptStatus.ABANDONED, stop.get(), null,
                    null, 0L));
            return StageRun.refused(doc, learner, stop.get());
        }
        final Scorecard scorecard = Scorecard.of(doc.getChecks(), scorers, targetSchemas.of(doc).orElse(null));
        final RecordedAdvisor replay = new RecordedAdvisor(recorded.turns(), answerer);
        // Who answered each turn the first time, by turn number. A replayed turn is rewritten as it is
        // replayed, and must not then claim that the model answered what a person answered.
        final Map<Integer, String> answeredBefore = recorded.turns().stream()
                .filter(turn -> turn.answeredBy() != null)
                .collect(Collectors.toMap(Attempts.Turn::number, Attempts.Turn::answeredBy,
                        (first, second) -> first));
        // What each answered turn was recorded as asking, which a replay keeps
        final Map<Integer, String> askedBefore = recorded.turns().stream()
                .filter(turn -> turn.answer() != null)
                .collect(Collectors.toMap(Attempts.Turn::number, Attempts.Turn::question,
                        (first, second) -> first));
        // A revision, like an improvement, records the binding it revises; its records are kept with it.
        if (recorded.attempt().isRevision()) {
            final Optional<Binding> revised = learnerBindings.byUuid(recorded.attempt().improving())
                    .map(LearnerBindings.Held::binding);
            if (revised.isEmpty()) {
                final String gone = "The translation this was revising has been approved, replaced or removed "
                                    + "since it was asked for";
                Bookkeeping.record(LOGGER, () -> attempts.closed(attemptId, AttemptStatus.ABANDONED, gone, null,
                        null, 0L));
                return StageRun.refused(doc, learner, gone);
            }
            final List<FlaggedRecord> flagged = flaggedRecords.of(attemptId);
            return sessions.carrying(doc, learner, input, attemptId, recorded.tokensSpent(), recorded.grant(),
                    recorded.exhaustNext(), answeredBefore, askedBefore, replay, true,
                    reason -> StageRun.refused(doc, learner, reason),
                    recorder -> reviseUnderClaim(doc, learner, revised.get(), input, scorecard, flagged, recorder));
        }
        // An improvement cannot be recognised from the bindings: its learner is served, as a relearning's
        // is, but a person asked for it, and it opens with "it is not failing: make it better" rather than
        // with what a stream fell short on. So the session records that it is an improvement, and is
        // resumed as one.
        if (recorded.attempt().isImprovement()) {
            final String bindingUuid = recorded.attempt().improving();
            final Optional<Binding> incumbent = learnerBindings.byUuid(bindingUuid)
                    .map(LearnerBindings.Held::binding);
            final List<Accepted> accepted = regressionSet.accepted(bindingUuid);
            final Optional<String> corpusFeed = regressionSet.feedOf(bindingUuid);
            if (incumbent.isEmpty() || accepted.isEmpty() || corpusFeed.isEmpty()) {
                // The binding or its corpus was retracted, relearned or pruned while the session waited.
                // There is then nothing to improve, or nothing to hold a candidate to, and asking the
                // model anyway could promote a candidate that had not been checked against anything.
                final String gone = "The binding this was improving, or the records it was accepted on, "
                                    + "has gone since it was asked for";
                Bookkeeping.record(LOGGER, () -> attempts.closed(attemptId, AttemptStatus.ABANDONED, gone, null,
                        null, 0L));
                return StageRun.refused(doc, learner, gone);
            }
            return sessions.carrying(doc, learner, input, attemptId, recorded.tokensSpent(), recorded.grant(),
                    recorded.exhaustNext(), answeredBefore, askedBefore, replay, true,
                    reason -> StageRun.refused(doc, learner, reason),
                    recorder -> improveUnderClaim(doc, learner, incumbent.get(), input, scorecard, accepted,
                            corpusFeed.get(), recorder));
        }
        // Otherwise, what kind of session this is is not stored; it is worked out from the current bindings.
        // A learner that a binding already serves is being relearned, and resuming the session as if it
        // were learning afresh would add a second binding for one learner and orphan a fragment behind the
        // first.
        if (matched.isPresent()) {
            final Binding binding = matched.get();
            // A relearning runs the whole stream, as a later round does, so that its first round is held to the
            // records that fell short even where they lie beyond the sample: a mapping's kind or time form for
            // such a record is validated over them, and without them could not be written at all. Replaying
            // must judge each candidate as it was judged when it was asked, so this is done only for a session
            // that began as a relearning: one with nothing answered yet, or whose first question was told of
            // shortfalls, as a relearning's opening tells it. A session that began as a first learning, whose
            // binding came from its own first round, is judged as it always was.
            final List<Attempts.Turn> turns = recorded.turns();
            final boolean beganRelearning = turns.stream().allMatch(turn -> turn.answer() == null)
                                            || Question.toldOfShortfalls(turns.getFirst().question());
            final HeldPass pass = beganRelearning
                    ? fullPass(doc, binding, input, false)
                    : null;
            final Judged served = pass == null || pass.clear()
                    ? judging.judge(scorecard, binding.getPipeline(), input.data(), binding.getRecordBoundary())
                    : pass.judged();
            final String marked = states.relearnReason(learner)
                    .orElse("the learner was marked to learn again");
            return sessions.carrying(doc, learner, input, attemptId, recorded.tokensSpent(), recorded.grant(),
                    recorded.exhaustNext(), answeredBefore, askedBefore, replay, true,
                    reason -> emit(doc, new Kept(binding, reason), learner, input, binding, served, List.of()),
                    recorder -> settle(doc, learner, input, scorecard, recorder,
                            relearnUnderClaim(doc, learner, binding, input, scorecard, served, marked,
                                    recorder)));
        }
        return sessions.carrying(doc, learner, input, attemptId, recorded.tokensSpent(), recorded.grant(),
                recorded.exhaustNext(), answeredBefore, askedBefore, replay, true,
                reason -> StageRun.refused(doc, learner, reason),
                recorder -> settle(doc, learner, input, scorecard, recorder,
                        learnAndBind(doc, learner, input, scorecard, recorder)));
    }

    /// Asks for a binding that is already serving to be made **better**.
    ///
    /// This differs from relearning, which marks a learner and waits for its next stream. An improvement does
    /// not wait for a stream: the records each binding was accepted on are kept, with their scores, so a
    /// session has both a sample to learn from and a bar to beat without a stream arriving. A feed that
    /// arrives once a day can be improved at any time.
    ///
    /// It starts from what the serving binding does rather than from nothing: the model is shown what is
    /// serving, what it scores, and what the person wants improved. The serving binding goes on serving
    /// throughout, and a candidate only takes over by passing the ordinary promotion gate, so neither the
    /// streams nor the person have to wait.
    ///
    /// The message is recorded as guidance for the learner before the session opens, which includes it in
    /// every question the session asks, and keeps it for later relearnings, because what a person knows about
    /// a feed stays true.
    ///
    /// The session is only opened here and left waiting at its first question; the worker asks the model.
    ///
    /// @param doc         The document.
    /// @param bindingUuid The binding to improve, which must be serving; a draft must be approved or rejected
    ///                    instead.
    /// @param message     What the person wants improved, in their words. Optional, since asking again from
    ///                    the serving binding can be worthwhile in itself.
    /// @param by          Who asked, recorded with the guidance and the session.
    /// @return The result of the request; a sentinel if the session could not be opened.
    public StageRun improve(final LearningFlowDoc doc,
                            final String bindingUuid,
                            final String message,
                            final String by) {
        final LearnerBindings.Held held = promotion.held(doc, bindingUuid);
        final Binding incumbent = held.binding();
        if (incumbent.isDraft()) {
            throw new IllegalArgumentException("Binding " + bindingUuid + " is a draft awaiting review: approve or "
                                               + "reject it rather than improving it");
        }
        if (incumbent.getPipeline() == null) {
            throw new IllegalArgumentException("Binding " + bindingUuid + " binds nothing, so there is nothing to "
                                               + "improve");
        }
        if (doc.getLearningMode() == LearningMode.DISABLED) {
            // Disabling learning must stop all model calls. Every other path that asks a model checks it,
            // and a button that ignored it would be a way round it.
            throw new IllegalStateException("Learning Flow is disabled for this document");
        }
        // An improvement is learning for the binding's learner.
        final Learner learner = held.learner();
        final Optional<String> awaiting = states.draftAwaiting(learner);
        if (awaiting.isPresent()) {
            // Only one draft per learner: a second would overwrite the pointer to the draft awaiting review,
            // leaving the first in place with no way to approve or reject it.
            throw new IllegalStateException("Draft binding " + awaiting.get() + " is already awaiting review "
                                            + "for this learner; decide it before asking for another");
        }
        final List<Accepted> accepted = regressionSet.accepted(bindingUuid);
        if (accepted.isEmpty()) {
            // Without any record it was accepted on there is nothing to learn from and nothing to beat, and
            // an improvement judged on nothing could promote an unchecked candidate, so it is refused.
            throw new IllegalArgumentException("Binding " + bindingUuid + " has no accepted records to improve "
                                               + "against; learn again instead");
        }
        // The records it learns for are kept on the feed the binding's corpus is already on, since there is
        // no stream here to keep them on.
        final String corpusFeed = regressionSet.feedOf(bindingUuid)
                .orElseThrow(() -> new IllegalStateException("Binding " + bindingUuid + "'s records are kept on no "
                                                             + "feed that can be read"));
        if (!NullSafe.isBlankString(message)) {
            guidance.given(learner, doc.getUuid(), message, by);
        }

        // The stream to learn from is the corpus itself, reassembled: every record's raw text, between the
        // text the stream had before and after its records. A record whose parser did not report where it
        // was split (the JSON and XML parsers) cannot be put back through a parser, so that is refused.
        final String sample = Corpus.stream(accepted)
                .orElseThrow(() -> new IllegalArgumentException("Binding " + bindingUuid + " was accepted on records "
                                                                + "that cannot be put back through its parser; "
                                                                + "learn again instead"));
        // No feed and no type: there is no stream here to read them from, and a learner does not know its
        // feed, so the model is shown the corpus alone.
        final Input input = improvementSample(sample);
        final Scorecard scorecard = Scorecard.of(doc.getChecks(), scorers, targetSchemas.of(doc).orElse(null));
        // The worker asks the model, not this request. A model conversation can last minutes: run inside
        // the web request it would hold an HTTP thread throughout, could not survive the node restarting,
        // and would be lost if the browser gave up. So the session is opened, left waiting at its first
        // question, and resumed by the worker exactly as a deferred learning is. The session records the
        // binding it is improving, so the worker reassembles the corpus to learn from rather than looking
        // for a stream that does not exist.
        //
        // Nothing waits on it meanwhile: the serving binding serves every stream throughout, and a
        // candidate only takes over by passing the ordinary promotion gate.
        return sessions.recording(doc, learner, input, RecordedAdvisor.awaiting(), bindingUuid,
                reason -> StageRun.refused(doc, learner,
                        "Binding " + bindingUuid + " is not being improved: " + reason),
                recorder -> improveUnderClaim(doc, learner, incumbent, input, scorecard, accepted,
                        corpusFeed, recorder));
    }

    /// Wraps an improvement's sample as an input: the corpus records the binding was accepted on,
    /// reassembled, since there is no stream to learn from. It has no feed or type, because there is no
    /// stream to read them from and a learner does not know its feed, so the model is shown the corpus alone.
    ///
    /// @param sample The corpus reassembled as one stream.
    /// @return The sample as an input.
    private static Input improvementSample(final String sample) {
        return new Input(-1L, null, null, Map.of(), sample, null);
    }

    /// Builds the sample the worker resumes an improvement session with: its binding's corpus records,
    /// reassembled. Empty if the binding's records have gone since the person asked, in which case the
    /// worker closes the session rather than asking the model about nothing.
    ///
    /// @param attempt The session, which must be an improvement.
    /// @return The sample to learn from, or empty.
    public Optional<Input> improvementInput(final Attempts.Attempt attempt) {
        final List<Accepted> accepted = regressionSet.accepted(attempt.improving());
        return accepted.isEmpty()
                ? Optional.empty()
                : Corpus.stream(accepted).map(Learning::improvementSample);
    }

    /// Runs the improvement itself, under the session's claim on the learner.
    ///
    /// The conversation opens by telling the model what the serving binding is and what it scored, so that
    /// it improves on it rather than starting again from nothing. The gate is the accepted records
    /// themselves, all of them, since there is no stream to be better on. A candidate that is worse on any
    /// record the binding was accepted on is not an improvement, whatever else it does.
    private StageRun improveUnderClaim(final LearningFlowDoc doc,
                                       final Learner learner,
                                       final Binding incumbent,
                                       final Input input,
                                       final Scorecard scorecard,
                                       final List<Accepted> accepted,
                                       final String corpusFeed,
                                       final Recorder recorder) {
        final List<StoredError> opening = new ArrayList<>();
        opening.add(new StoredError(Severity.ERROR, null, STAGE,
                "Improving " + incumbent.getPipeline().getName() + ", which is serving and scored "
                + incumbent.getScore() + " when it was promoted. It is not failing: make it better."));
        final Outcome outcome = learn(doc, learner, input, scorecard, opening, List.of(), carriedFrom(incumbent), null,
                recorder);
        if (outcome instanceof final Abandoned abandoned) {
            return kept(doc, learner, incumbent, "No candidate: " + abandoned.reason(), outcome.transcript());
        }
        // Every accepted record is checked, because an improvement has no stream to be better on, so the
        // records the binding was accepted on are all the evidence there is. They are only checked if the
        // regression check is a gate, and against the same bar a served record is held to.
        final List<Accepted> held = doc.getCheck(Check.REGRESSION).isGate()
                ? accepted
                : List.of();
        final Scorecard bar = judging.recordBar(doc);
        final Reviewing reviewing = reviewing(doc, learner, input, scorecard, (Learned) outcome,
                (learned, candidate) -> Revisions.shortOf(learned, candidate, held, bar), List.of(), "Improving",
                recorder);
        if (reviewing.kept() != null) {
            return kept(doc, learner, incumbent, reviewing.kept(), reviewing.transcript());
        }
        final Learned learned = reviewing.learned();
        final Judged candidate = reviewing.candidate();
        // The corpus was the stream, so the records the model was shown of it were learned for again. Each
        // goes into the corpus with what the candidate now makes of it, and the cap drops the oldest.
        final List<Accepted> entries = Corpus.entries(learned.chain(), boundary(learned),
                LearningPrefix.learningPrefix(input.data(), doc), null, learned.targets(), candidate.score(),
                recorder.attemptId(), clock.millis(), doc.getRegressionCap());
        // Always written as a draft, whatever the promotion mode. The result is written the same way for
        // both modes; the only difference is who approves it: a person, or the system at once.
        final DocRef fragment = write(learner, learned);
        // A learner marked to learn again has just done so, at a person's request, so the mark is cleared;
        // otherwise its next stream would relearn the binding somebody has only just improved.
        states.reset(learner);
        // The serving binding goes on serving until this draft is approved.
        final Binding draft = promotion.writeDraft(doc, learner, fragment, candidate.score(), boundary(learned));
        regressionSet.accept(doc.getUuid(), draft.getUuid(), corpusFeed, null, entries,
                doc.getRegressionCap());
        if (reviewing.waits() != null || !approvesItself(doc)) {
            states.awaitReview(learner, doc.getUuid(), draft.getUuid());
            return new StageRun(doc, new Drafted(draft, candidate.score(),
                    ForTheApprover.reason(candidate, reviewing.waits())), learner, null,
                    candidate.output(), candidate.verdicts(), learned.transcript(), null, List.of());
        }
        final Binding rebound = promotion.promote(doc, learner, draft);
        return new StageRun(doc, new Rebound(incumbent, rebound, candidate.score()), learner,
                new Produced(doc.getUuid(), rebound.getUuid(), fragment, boundary(learned),
                        candidate.score()),
                candidate.output(), candidate.verdicts(), learned.transcript(), null, List.of());
    }

    /// Asks for a translation to be **revised**, at the request of a person who reviewed what it wrote for
    /// a stream record by record, and marked some records as translated wrongly, said what is wrong in a
    /// note, or both.
    ///
    /// It is an improvement made over a stream rather than over the corpus: the model is shown the stream as
    /// a first learning would be, and is told which records the person marked and what the translation wrote
    /// for each. Every candidate for the transform must clear the checks on those records **and** write
    /// something other than what the person marked, since what they marked as wrong already cleared every
    /// check. The note is recorded as guidance for the learner, as an improvement's message is, so it is
    /// included in every question and kept for later learning.
    ///
    /// A translation in use is revised as it is improved: the revision is written as a draft beside it, and
    /// takes over only once approved. A draft awaiting review is kept until its revision is written, which
    /// then replaces it and awaits review in its place; if no revision passes, the draft stays as it was.
    ///
    /// The session is only opened here and left waiting at its first question; the worker asks the model.
    ///
    /// @param doc         The document.
    /// @param bindingUuid The translation to revise: the draft awaiting review, or the translation in use.
    /// @param input       The stream the person reviewed.
    /// @param flagged     The records they marked as translated wrongly; may be empty if there is a note.
    /// @param note        What they want changed, in their words; may be blank if records are marked.
    /// @param by          Who asked, recorded with the guidance and the session.
    /// @return The result of the request; a sentinel if the session could not be opened.
    public StageRun revise(final LearningFlowDoc doc,
                           final String bindingUuid,
                           final Input input,
                           final List<FlaggedRecord> flagged,
                           final String note,
                           final String by) {
        final LearnerBindings.Held held = promotion.held(doc, bindingUuid);
        final Binding revised = held.binding();
        final Learner learner = held.learner();
        if (revised.getPipeline() == null) {
            throw new IllegalArgumentException("Binding " + bindingUuid + " binds nothing, so there is nothing to "
                                               + "revise");
        }
        if (doc.getLearningMode() == LearningMode.DISABLED) {
            throw new IllegalStateException("Learning Flow is disabled for this document");
        }
        if (flagged.isEmpty() && NullSafe.isBlankString(note)) {
            throw new IllegalArgumentException("Mark at least one record, or say what to change, before asking "
                                               + "for a revision");
        }
        final Optional<String> awaiting = states.draftAwaiting(learner);
        if (revised.isDraft()) {
            if (!awaiting.filter(bindingUuid::equals).isPresent()) {
                throw new IllegalStateException("Draft binding " + bindingUuid + " is not awaiting review, so it "
                                                + "cannot be revised");
            }
        } else if (awaiting.isPresent()) {
            // Only one draft per learner: the revision would be a second.
            throw new IllegalStateException("Draft binding " + awaiting.get() + " is already awaiting review "
                                            + "for this learner; decide it, or revise it, instead");
        }
        if (!NullSafe.isBlankString(note)) {
            guidance.given(learner, doc.getUuid(), note, by);
        }
        final Scorecard scorecard = Scorecard.of(doc.getChecks(), scorers, targetSchemas.of(doc).orElse(null));
        // The session records the stream and the binding it revises, and its records are kept with it, so
        // that the worker resuming it on any node learns from the same stream and holds every candidate to
        // the same records.
        return sessions.recording(doc, learner, input, RecordedAdvisor.awaiting(), bindingUuid, true,
                reason -> StageRun.refused(doc, learner,
                        "Binding " + bindingUuid + " is not being revised: " + reason),
                recorder -> {
                    flaggedRecords.flag(recorder.attemptId(), flagged);
                    return reviseUnderClaim(doc, learner, revised, input, scorecard, flagged, recorder);
                });
    }

    /// Runs the revision itself, under the session's claim on the learner.
    private StageRun reviseUnderClaim(final LearningFlowDoc doc,
                                      final Learner learner,
                                      final Binding revised,
                                      final Input input,
                                      final Scorecard scorecard,
                                      final List<FlaggedRecord> flagged,
                                      final Recorder recorder) {
        final Outcome outcome = learn(doc, learner, input, scorecard, Revisions.revisionOpening(revised, flagged),
                List.of(), carriedFrom(revised), null, flagged, recorder);
        if (outcome instanceof final Abandoned abandoned) {
            return kept(doc, learner, revised, "No candidate: " + abandoned.reason(), outcome.transcript());
        }
        // Held to the records the revised translation was accepted on, and to those of the translation in
        // use where a draft is revised, as a relearning is: a revision must not break what already worked.
        final List<Accepted> corpus = new ArrayList<>();
        if (doc.getCheck(Check.REGRESSION).isGate()) {
            corpus.addAll(regressionSet.accepted(revised.getUuid()));
            promotion.bindingFor(learner)
                    .filter(serving -> !serving.isDraft() && !serving.getUuid().equals(revised.getUuid()))
                    .ifPresent(serving -> corpus.addAll(regressionSet.accepted(serving.getUuid())));
        }
        final Scorecard bar = judging.recordBar(doc);
        final Reviewing reviewing = reviewing(doc, learner, input, scorecard, (Learned) outcome,
                (learned, candidate) -> Revisions.shortOf(learned, candidate, corpus, bar), flagged, "Revising",
                recorder);
        if (reviewing.kept() != null) {
            return kept(doc, learner, revised, reviewing.kept(), reviewing.transcript());
        }
        final Learned learned = reviewing.learned();
        final Judged candidate = reviewing.candidate();
        final Optional<String> awaiting = states.draftAwaiting(learner);
        if (revised.isDraft()
                ? !awaiting.filter(revised.getUuid()::equals).isPresent()
                : awaiting.isPresent()) {
            // A person approved, rejected or replaced the draft while the session ran, or another draft has
            // come to await review: either way, what this would replace is no longer what was revised.
            return kept(doc, learner, revised, "What this was revising changed while it ran: "
                                               + awaiting.map(uuid -> "draft binding " + uuid + " now awaits "
                                                                      + "review")
                                                       .orElse("the draft no longer awaits review"),
                    learned.transcript());
        }
        final List<Accepted> entries = revisionEntries(doc, input, learned, candidate, flagged, recorder);
        final DocRef fragment = write(learner, learned);
        if (revised.isDraft()) {
            // The draft is kept until now, and replaced only by a revision that passed; a person reviews the
            // revision, as they were about to review the draft.
            final Binding draft = promotion.replaceDraft(doc, learner, revised.getUuid(), fragment,
                    candidate.score(), boundary(learned));
            regressionSet.accept(doc.getUuid(), draft.getUuid(), input.feed(), input.type(), entries,
                    doc.getRegressionCap());
            states.awaitReview(learner, doc.getUuid(), draft.getUuid());
            return new StageRun(doc, new Drafted(draft, candidate.score(),
                    ForTheApprover.reason(candidate, reviewing.waits())), learner, null,
                    candidate.output(), candidate.verdicts(), learned.transcript(), null, List.of());
        }
        // A translation in use is revised as it is improved: it goes on serving until the draft is approved.
        states.reset(learner);
        final Binding draft = promotion.writeDraft(doc, learner, fragment, candidate.score(), boundary(learned));
        regressionSet.accept(doc.getUuid(), draft.getUuid(), input.feed(), input.type(), entries,
                doc.getRegressionCap());
        if (reviewing.waits() != null || !approvesItself(doc)) {
            states.awaitReview(learner, doc.getUuid(), draft.getUuid());
            return new StageRun(doc, new Drafted(draft, candidate.score(),
                    ForTheApprover.reason(candidate, reviewing.waits())), learner, null,
                    candidate.output(), candidate.verdicts(), learned.transcript(), null, List.of());
        }
        final Binding rebound = promotion.promote(doc, learner, draft);
        return new StageRun(doc, new Rebound(revised, rebound, candidate.score()), learner,
                new Produced(doc.getUuid(), rebound.getUuid(), fragment, boundary(learned), candidate.score()),
                candidate.output(), candidate.verdicts(), learned.transcript(), null, List.of());
    }

    /// Judges an improvement's or a revision's candidate over its stream and holds it to its corpus, then,
    /// where it clears both, has a model review it, where the Learning Flow has the review on. Where the
    /// review is a gate and objects, the candidate is learned again with the objections, and the new one is
    /// judged, held and reviewed in turn, until the Learning Flow's most reviews a candidate may fail are
    /// used up, when the last waits for a person.
    ///
    /// @param doc       The Learning Flow document.
    /// @param learner   The learner.
    /// @param input     The stream, or the corpus as a stream.
    /// @param scorecard The checks.
    /// @param first     The session's first candidate.
    /// @param shortOf   Why a candidate falls short of its stream or corpus, if it does.
    /// @param flagged   The records a person marked as translated wrongly, for a revision; otherwise empty.
    /// @param learning  What the session is doing, for the next round's opening, e.g. "Improving".
    /// @param recorder  Records the session.
    /// @return The candidate to write, or why the translation in use is kept.
    private Reviewing reviewing(final LearningFlowDoc doc,
                                final Learner learner,
                                final Input input,
                                final Scorecard scorecard,
                                final Learned first,
                                final BiFunction<Learned, Judged, Optional<String>> shortOf,
                                final List<FlaggedRecord> flagged,
                                final String learning,
                                final Recorder recorder) {
        // Only candidates that clear the stream and the corpus are reviewed, and the best reviewed one is what
        // a session that runs out of rounds, or whose revision stops, drafts: not the latest
        final Rounds rounds = new Rounds();
        Learned learned = first;
        while (true) {
            final Judged judged = Revisions.overStream(learned, input, scorecard);
            final Optional<String> shortfall = shortOf.apply(learned, judged);
            if (shortfall.isPresent()) {
                final Optional<Rounds.Offered> best = rounds.best();
                if (best.isEmpty()) {
                    return new Reviewing(learned, judged, shortfall.get(), null, learned.transcript());
                }
                return new Reviewing(best.get().learned(), best.get().judged(), null, Revisions.fellBack(best.get(),
                        best.get().judged(), "round " + rounds.round() + "'s candidate fell short: "
                                             + shortfall.get(), rounds), learned.transcript());
            }
            final Optional<Reviewed> reviewed = review(doc, learner, learned, judged, input, recorder, false);
            if (reviewed.isEmpty()) {
                return new Reviewing(learned, judged, null, null, learned.transcript());
            }
            final Judged candidate = judged.withReview(reviewed.get().judgement());
            rounds.offer(learned, candidate, true);
            if (reviewed.get().unread()) {
                return new Reviewing(learned, candidate, null, UNREAD, learned.transcript());
            }
            final Optional<String> again = Revisions.reviseAfter(doc, reviewed.get(), rounds.round(), recorder);
            if (again.isEmpty() || !again.get().isEmpty()) {
                final Rounds.Offered best = rounds.best().orElseThrow();
                final String waits = again.isEmpty()
                        ? null
                        : again.get();
                return new Reviewing(best.learned(), best.judged(), null, best.round() == rounds.round()
                        ? waits
                        : Revisions.fellBack(best, best.judged(), waits == null
                                ? "a revision after the review was not as good"
                                : waits, rounds), learned.transcript());
            }
            rounds.begin("a reviewing model objected to the candidate of round " + rounds.round() + " with "
                         + Revisions.records(reviewed.get().blocking(), "blocking objection"));
            final List<StoredError> opening = new ArrayList<>(reviewed.get().opening(learning, rounds.round()));
            opening.addAll(Revisions.revisionEvidence(learned, input, reviewed.get()));
            final Settled from = Revisions.cutApart(startingFrom(learned.settled(), candidate), reviewed.get());
            opening.addAll(Revisions.toTheParser(reviewed.get(), from));
            final Outcome next = learn(doc, learner, input, scorecard, opening, List.of(), carriedFrom(learned),
                    from, flagged, Revisions.fromExhaustion(learned), true, recorder);
            if (next instanceof final Abandoned abandoned) {
                final Rounds.Offered best = rounds.best().orElseThrow();
                return new Reviewing(best.learned(), best.judged(), null, Revisions.fellBack(best, best.judged(),
                        "round " + rounds.round() + " stopped without a candidate: " + abandoned.reason(), rounds),
                        next.transcript());
            }
            learned = (Learned) next;
        }
    }

    /// The corpus records a revision is accepted on: every record of the sample the model was shown, as for
    /// a first learning, and each record the person marked, which may lie beyond the sample. Each is kept
    /// with what the revision makes of it.
    private List<Accepted> revisionEntries(final LearningFlowDoc doc,
                                           final Input input,
                                           final Learned learned,
                                           final Judged candidate,
                                           final List<FlaggedRecord> flagged,
                                           final Recorder recorder) {
        final Map<String, Accepted> byRecord = new LinkedHashMap<>();
        Corpus.entries(learned.chain(), boundary(learned), LearningPrefix.learningPrefix(input.data(), doc),
                        null, learned.targets(), candidate.score(), recorder.attemptId(), clock.millis(),
                        doc.getRegressionCap())
                .forEach(entry -> byRecord.putIfAbsent(entry.record(), entry));
        final Set<Integer> marked = flagged.stream()
                .map(record -> record.number() - 1)
                .collect(Collectors.toSet());
        if (!marked.isEmpty()) {
            Corpus.entries(learned.chain(), boundary(learned), input.data(), marked, learned.targets(),
                            candidate.score(), recorder.attemptId(), clock.millis(), doc.getRegressionCap())
                    .forEach(entry -> byRecord.putIfAbsent(entry.record(), entry));
        }
        return List.copyOf(byRecord.values());
    }

    /// Keeps the serving binding, and records why it was not replaced rather than hiding it.
    private StageRun kept(final LearningFlowDoc doc,
                          final Learner learner,
                          final Binding incumbent,
                          final String reason,
                          final List<Exchange> transcript) {
        return new StageRun(doc, new Kept(incumbent, reason), learner, null, null, List.of(), transcript, null,
                List.of());
    }

    /// Works out why a stopped session should not be resumed, from the learner's current state, read in the
    /// same way a task's decision reads it for a stream.
    ///
    /// @return The reason, or empty if the session may be resumed.
    private Optional<String> whyNotToCarryOn(final LearningFlowDoc doc,
                                             final Learner learner,
                                             final Optional<Binding> matched) {
        if (matched.isPresent() && matched.get().isDraft()) {
            return Optional.of("Awaiting review: draft binding " + matched.get().getUuid()
                               + " already serves this learner");
        }
        final Optional<String> givenUp = states.reasonGivenUp(learner);
        if (givenUp.isPresent()) {
            return Optional.of("Given up: " + givenUp.get());
        }
        if (doc.getLearningMode() == LearningMode.DISABLED) {
            return Optional.of("Learning Flow is disabled for this document");
        }
        return Optional.empty();
    }

    StageRun learnAndBind(final LearningFlowDoc doc,
                                  final Learner learner,
                                  final Input input,
                                  final Scorecard scorecard,
                                  final Recorder recorder) {
        // Learn on a prefix, judge on the whole stream.
        final Outcome outcome = learn(doc, learner, input, scorecard, List.of(), List.of(), Carried.NOTHING, null,
                recorder);
        if (outcome instanceof final Abandoned abandoned) {
            return stoppedLearning(doc, learner, abandoned, recorder);
        }
        Learned learned = (Learned) outcome;

        // Judge the candidate over the whole stream, including the records held out from the model.
        Judged judged = Revisions.overStream(learned, input, scorecard);
        // A candidate that passed on the sample can still fall short on records the sample did not hold: a
        // kind of record, or a code, that is rare in the stream. It is shown them and asked again, as a
        // relearning is shown the records a held stream fell short on, rather than the session parking for
        // a person to raise the sample size. A mapping is carried into the next round, so that what it
        // learned is kept and added to.
        //
        // A candidate that clears every gate is then reviewed by a model, where the Learning Flow has the
        // review on. Where the review is a gate and objects, the next round opens with its objections, until
        // the Learning Flow's most reviews a candidate may fail are used up. Where it is advice and objects,
        // there is one such round. Both reasons for a round share the most rounds a session may take.
        //
        // Every candidate passed on the sample, so the session never parks once it has one: where a later
        // round stops without a candidate, or the rounds run out or repeat, the best candidate of any round
        // is drafted and waits for a person, with why ([#keepBest]).
        final Rounds rounds = new Rounds();
        rounds.offer(learned, judged, judged.clearsGates());
        while (true) {
            final List<StoredError> opening = new ArrayList<>();
            final List<String> held;
            final boolean revising;
            // The review the round answers, where it answers one
            Reviewed objected = null;
            if (!judged.clearsGates()) {
                if (rounds.round() >= MOST_ROUNDS) {
                    return keepBest(doc, learner, input, recorder, rounds, MOST_ROUNDS + " rounds were used "
                            + "without a candidate clearing the whole stream", true);
                }
                final Unseen unseen = unseen(doc, learned, input);
                if (unseen.held().isEmpty()) {
                    // It falls short only of measures of the whole stream (yield, coverage), with no record of
                    // its own to show the model
                    return keepBest(doc, learner, input, recorder, rounds, Revisions.unseenShortfall(judged), true);
                }
                if (rounds.repeats(judged.failedChecks(), unseen.held())) {
                    return keepBest(doc, learner, input, recorder, rounds, "round " + rounds.round()
                            + "'s candidate fell short on the same gates and the same records as round "
                            + (rounds.round() - 1) + "'s, so another round would be shown the same evidence",
                            true);
                }
                rounds.begin("the candidate of round " + rounds.round() + " passed on the sample but failed "
                             + judged.failedGates() + " over the whole stream, scoring " + judged.score()
                             + ", on " + Revisions.records(unseen.held().size()) + " the sample did not hold");
                rounds.held(unseen.held());
                opening.add(new StoredError(Severity.ERROR, null, STAGE, "Learning, round " + rounds.round()
                        + ": the candidate passed on the sample but failed " + judged.failedGates() + " over the "
                        + "whole stream, on records the sample did not hold. They follow; learn for them as well "
                        + "as for the sample"));
                opening.addAll(unseen.evidence());
                held = rounds.held();
                revising = false;
            } else {
                final Optional<Reviewed> reviewed = review(doc, learner, learned, judged, input, recorder, false);
                if (reviewed.isEmpty()) {
                    break;
                }
                judged = judged.withReview(reviewed.get().judgement());
                rounds.offer(learned, judged, true);
                if (reviewed.get().unread()) {
                    return bindLearned(doc, learner, input, recorder, learned, judged, rounds.held(), UNREAD);
                }
                final Optional<String> again = Revisions.reviseAfter(doc, reviewed.get(), rounds.round(), recorder);
                if (again.isEmpty()) {
                    break;
                }
                if (!again.get().isEmpty()) {
                    final Rounds.Offered best = rounds.best().orElseThrow();
                    return bindLearned(doc, learner, input, recorder, best.learned(), best.judged(),
                            rounds.heldBy(best.round()), again.get());
                }
                rounds.begin("a reviewing model objected to the candidate of round " + rounds.round() + " with "
                             + Revisions.records(reviewed.get().blocking(), "blocking objection"));
                opening.addAll(reviewed.get().opening("Learning", rounds.round()));
                opening.addAll(Revisions.revisionEvidence(learned, input, reviewed.get()));
                held = rounds.held();
                revising = true;
                objected = reviewed.get();
            }
            final Settled from = Revisions.cutApart(startingFrom(learned.settled(), judged), objected);
            opening.addAll(Revisions.toTheParser(objected, from));
            final Outcome next = learn(doc, learner, input, scorecard, opening, held, carriedFrom(learned),
                    from, List.of(), Revisions.fromExhaustion(learned), revising, recorder);
            if (next instanceof final Abandoned abandoned) {
                return keepBest(doc, learner, input, recorder, rounds, "round " + rounds.round() + " stopped "
                        + "without a candidate: " + abandoned.reason(), !Revisions.outOfBudget(abandoned));
            }
            learned = (Learned) next;
            judged = Revisions.overStream(learned, input, scorecard);
            rounds.offer(learned, judged, judged.clearsGates());
        }
        // The latest candidate, unless a revision after an advisory review was not as good as what it revised
        final Rounds.Offered best = rounds.best().orElseThrow();
        return bindLearned(doc, learner, input, recorder, best.learned(), best.judged(), rounds.heldBy(best.round()),
                best.round() == rounds.round()
                        ? null
                        : Revisions.fellBack(best, best.judged(), "a revision after the review was not as good",
                                rounds));
    }

    /// Drafts the best candidate the session's rounds wrote, where a later round could not finish: it stopped
    /// without a candidate, the rounds ran out, or a round fell short exactly as the one before did. Every
    /// candidate passed on the sample, so a person is better served by the best of them, with why it waits,
    /// than by a session parked with nothing. It waits for a person whatever the promotion mode.
    ///
    /// Where the best candidate has not been reviewed and the Learning Flow has the review on, it is reviewed
    /// first, even where the session's time is spent, so that the person reads the review beside it. Not
    /// where the session stopped because its time or tokens ran out, though: a resumed session is given its
    /// time again, so its replay would carry on the round where this run stopped, and would meet the
    /// review's recorded turn where it asks the round's next question.
    ///
    /// @param why      Why the session could not go on, e.g. "round 3 stopped without a candidate: …".
    /// @param mayReview Whether the session may still ask the review: false after a stop for time or tokens.
    /// @return The run.
    private StageRun keepBest(final LearningFlowDoc doc,
                              final Learner learner,
                              final Input input,
                              final Recorder recorder,
                              final Rounds rounds,
                              final String why,
                              final boolean mayReview) {
        final Rounds.Offered best = rounds.best().orElseThrow();
        Judged judged = best.judged();
        if (!best.reviewed() && mayReview) {
            final Optional<Reviewed> reviewed = review(doc, learner, best.learned(), judged, input, recorder, true);
            if (reviewed.isPresent()) {
                judged = judged.withReview(reviewed.get().judgement());
            }
        }
        return bindLearned(doc, learner, input, recorder, best.learned(), judged, rounds.heldBy(best.round()),
                Revisions.fellBack(best, judged, why, rounds));
    }

    /// Asks a model to review a candidate that has cleared every other gate, where the Learning Flow has the
    /// review on. The review is a turn of the session, so its tokens count against the session's budget and
    /// the document's spend, and a resumed session replays it rather than asking again. A session whose
    /// budget is spent before the review is asked does not ask it: the review could not be done.
    ///
    /// @param doc      The Learning Flow document.
    /// @param learner  The learner.
    /// @param learned  The candidate.
    /// @param judged   How it was judged over the whole stream.
    /// @param input    The stream it was learned from.
    /// @param recorder Records the session, and counts its reviews: this is the next of them.
    /// @param lastWord Whether this is the review of the candidate a session that could not finish drafts
    ///                 ([#keepBest]). It is asked even where the session's time is spent, since one more turn
    ///                 is cheap beside a person reading an unreviewed draft, but not where its tokens are,
    ///                 since the token budget is a promise about cost.
    /// @return What the review found; empty where the review is off.
    private Optional<Reviewed> review(final LearningFlowDoc doc,
                                      final Learner learner,
                                      final Learned learned,
                                      final Judged judged,
                                      final Input input,
                                      final Recorder recorder,
                                      final boolean lastWord) {
        final CheckSetting setting = doc.getCheck(Check.MODEL_REVIEW);
        if (!setting.isOn()) {
            return Optional.empty();
        }
        final Question.Review question = ModelReview.question(doc, learned, judged, input, ++recorder.reviews,
                recorder.objected);
        final Advisor advisor = new HeartbeatingAdvisor(recorder.advisor(), recorder::heartbeat,
                HeartbeatingAdvisor.intervalFor(lease));
        final List<Guidance.Given> standing = guidance.standing(learner);
        // A replayed review was asked within the budget the first time, so it is replayed whatever has been
        // spent since; otherwise a resumed session would not reach the turn it recorded. One not asked for
        // want of budget is recorded as a turn, so that it is replayed as it went
        if (!recorder.advisor().replaying()) {
            final Optional<String> spent = budgetSpent(doc, recorder, lastWord);
            if (spent.isPresent()) {
                recorder.walkBegins();
                return Optional.of(ModelReview.notAsked(setting, question, 1, spent.get(), advisor, standing,
                        recorder));
            }
        }
        final long before = advisor.tokensUsed();
        try {
            final Reviewed reviewed = ModelReview.ask(setting, question, advisor, standing, recorder);
            if (reviewed.reply() != null && reviewed.reply().fails()) {
                recorder.objected = reviewed.objected();
            }
            return Optional.of(reviewed);
        } finally {
            spend.record(doc.getUuid(), Math.max(0L, advisor.tokensUsed() - before), 1, SPEND_WINDOW_MS);
        }
    }

    /// Whether the session has spent its time or tokens, counted as [Conversation] counts them for a question;
    /// or only its tokens, for the last word.
    private Optional<String> budgetSpent(final LearningFlowDoc doc, final Recorder recorder,
                                         final boolean lastWord) {
        return budgetSpent(doc, lastWord
                        ? 0L
                        : clock.millis() - recorder.startedMs - recorder.advisor().millisWaited(),
                recorder.spentSoFar(), recorder.grant.ms(), recorder.grant.tokens());
    }

    /// Whether a session has spent its time or tokens before its review is asked, counted as [Conversation]
    /// counts them for a question.
    ///
    /// Time is what this catches in practice: the conversation checks both after the last answer, and the
    /// candidate is then judged over the whole stream before the review, which takes time but spends no
    /// tokens.
    ///
    /// @param doc           The Learning Flow document, with the session's time and token budgets.
    /// @param elapsedMs     How long the session has run, less the time spent waiting on the provider.
    /// @param spentTokens   The tokens the session has spent.
    /// @param grantedMs     More time a person has given the session.
    /// @param grantedTokens More tokens a person has given the session.
    /// @return Why the review cannot be asked; empty where it can.
    static Optional<String> budgetSpent(final LearningFlowDoc doc,
                                        final long elapsedMs,
                                        final long spentTokens,
                                        final long grantedMs,
                                        final long grantedTokens) {
        if (elapsedMs > doc.getAttemptBudgetMs() + grantedMs) {
            return Optional.of("the session's time was spent before it could be asked");
        }
        // A token budget of zero means unlimited, as it does for the conversation
        final Long tokens = doc.getTokenBudget();
        if (tokens != null && tokens > 0L && spentTokens > tokens + grantedTokens) {
            return Optional.of("the session's tokens were spent before it could be asked");
        }
        return Optional.empty();
    }

    /// Ends a first learning whose walk stopped without a candidate.
    private StageRun stoppedLearning(final LearningFlowDoc doc,
                                     final Learner learner,
                                     final Abandoned abandoned,
                                     final Recorder recorder) {
        if (abandoned.givesUp()) {
            // The flow exited with give-up. This is the default for a parser step, because a stream that
            // cannot be split into records that meet the gates is the one failure nothing can serve,
            // and any step can exit this way if the flow says so. The learner gives up, and the streams
            // waiting on it are woken so that they error with the reason.
            final StageRun givenUp = givenUp(doc, learner, abandoned.reason(),
                    abandoned.reason(), abandoned.diagnostics(), List.of(), abandoned.transcript(),
                    abandoned.report());
            wake(learner);
            return givenUp;
        }
        if (recorder.worker()) {
            // In the worker, a session that cannot finish parks for a person rather than giving up. Its
            // streams go on waiting, and nothing is made permanent just because the budget or the
            // candidates ran out.
            return parked(doc, learner, abandoned.reason(), abandoned.report(), abandoned.transcript());
        }
        return givenUp(doc, learner, abandoned.reason(), abandoned.reason(),
                abandoned.diagnostics(), List.of(), abandoned.transcript(), abandoned.report());
    }

    /// Says why a first learning's draft waits for a person on a document that approves its own results:
    /// it was learned from fewer records than the document's minimum, so there is no meaningful held-out
    /// judgement behind it. A draft on a document in review mode waits for that reason alone, and needs
    /// none.
    ///
    /// @param doc    The document.
    /// @param judged How the candidate was judged over the stream.
    /// @return The reason, or null where the document is in review mode.
    static String waitsFor(final LearningFlowDoc doc, final Judged judged) {
        if (!approvesItself(doc)) {
            return null;
        }
        return "learned from " + judged.records() + (judged.records() == 1
                ? " record"
                : " records") + ", fewer than the Learning Flow's minimum of " + doc.getMinRecordsToLearn()
               + ", so a person approves it";
    }

    /// Finds the records of the stream a learned chain falls short on, each judged on its own against the bar
    /// a served record is held to, keeping as many as a full pass keeps, with what the parser cut and what the
    /// transform made of each, for the next round's question.
    private Unseen unseen(final LearningFlowDoc doc, final Learned learned, final Input input) {
        final RecordBoundary boundary = boundary(learned);
        final List<LearnedStep> transforms = Corpus.transforms(learned.chain());
        final Scorecard bar = judging.shortfallBar(doc);
        final List<String> cut = Corpus.records(learned.chain(), boundary, input.data());
        // Where only the stream's first bytes are in memory, its last record may be cut short there, and
        // falls short for that alone; a round learned for it would learn for a record the stream does not hold
        final List<String> records = input.complete() || cut.isEmpty()
                ? cut
                : cut.subList(0, cut.size() - 1);
        final List<String> held = new ArrayList<>();
        final List<StoredError> evidence = new ArrayList<>();
        for (int index = 0; index < records.size() && held.size() < EVIDENCE; index++) {
            final String record = records.get(index);
            final Judged onRecord = Judging.asLearned(Judging.rerun(transforms, record, boundary), bar);
            final String output = Corpus.outputFor(transforms, record, boundary);
            // A record the translation marked unexpected is held when served (by the record gate, not the
            // bar), so it falls short here too: it is what a mapping's unseen code or kind comes to
            final Optional<String> unexpected = Revisions.markedUnexpected(output);
            if (!onRecord.clearsGates() || unexpected.isPresent()) {
                held.add(record);
                evidence.add(new StoredError(Severity.ERROR, null, STAGE, "Record " + (index + 1) + " of the "
                        + "stream fell short of the bar" + unexpected.map(reason -> ": the translation marked it "
                        + "unexpected (" + reason + ")").orElse("") + ". The record as the parser cut it:\n"
                        + record + "\nWhat the transform made of it:\n" + output));
                onRecord.verdicts().forEach(verdict -> evidence.addAll(verdict.feedback()));
            }
        }
        return new Unseen(held, evidence);
    }

    /// Finds what a relearning's candidate falls short on, for another round: the records of the stream it
    /// fails over the whole stream, judged each against the bar a served record is held to; or, where it
    /// clears the stream, the records of the corpus the translation it replaces was accepted on that it
    /// falls short on, as the regression check judges them. At most as many records as a full pass keeps.
    ///
    /// @param doc       The Learning Flow document.
    /// @param learned   The candidate.
    /// @param input     The stream being relearned.
    /// @param candidate How the candidate was judged over the whole stream.
    /// @param corpus    The records the translation being replaced was accepted on; empty where the regression
    ///                  check is not a gate.
    /// @return What it falls short on, or null where it clears both the stream and the corpus.
    private Shortfall shortfallOf(final LearningFlowDoc doc,
                                  final Learned learned,
                                  final Input input,
                                  final Judged candidate,
                                  final List<Accepted> corpus) {
        if (!candidate.clearsGates()) {
            final Unseen unseen = unseen(doc, learned, input);
            return new Shortfall("Candidate failed " + candidate.failedGates(),
                    "the candidate passed on the sample but failed " + candidate.failedGates() + " over the whole "
                    + "stream, on records the sample did not hold. They follow; learn for them as well as for the "
                    + "sample", unseen.held(), unseen.evidence(), false);
        }
        final Scorecard bar = judging.recordBar(doc);
        final List<LearnedStep> transforms = Corpus.transforms(learned.chain());
        String reason = null;
        final List<String> held = new ArrayList<>();
        final List<StoredError> evidence = new ArrayList<>();
        for (int i = 0; i < corpus.size() && held.size() < EVIDENCE; i++) {
            final Accepted accepted = corpus.get(i);
            final Judged onRecord = Judging.asLearned(Judging.rerun(transforms, accepted.record(),
                    boundary(learned)), bar);
            final String output = Corpus.outputFor(transforms, accepted.record(), boundary(learned));
            final Optional<String> shortfall = Corpus.shortfall(accepted, onRecord.verdicts(), output);
            if (shortfall.isPresent()) {
                if (reason == null) {
                    reason = "Candidate " + shortfall.get() + " — " + Corpus.name(i + 1, corpus.size(), accepted);
                }
                held.add(accepted.record());
                evidence.add(new StoredError(Severity.ERROR, null, STAGE, "Record " + (i + 1) + " of the records "
                        + "the translation being replaced was accepted on: the candidate " + shortfall.get()
                        + ". The record as the parser cut it:\n" + accepted.record()
                        + "\nWhat the transform made of it:\n" + output));
                onRecord.verdicts().forEach(verdict -> evidence.addAll(verdict.feedback()));
            }
        }
        if (reason == null) {
            return null;
        }
        return new Shortfall(reason, "the candidate cleared the whole stream but falls short on records the "
                + "translation it replaces was accepted on. They may be in a format the feed no longer sends, but "
                + "the feed may send both, so they must still be translated. They follow, as the parser that was "
                + "serving cut them; learn for them as well as for the stream", held, evidence, true);
    }

    /// Decides where the next round of a run starts, from what the last round settled and how it fell short.
    ///
    /// It starts at the transform, keeping the chain, the split and the parser, unless the shortfall is the
    /// parser's: a gate on what the parser reads (input coverage) or on its records being whole failed, or
    /// the stream's records went missing before any record could be judged. Then it starts at the parser,
    /// which is shown the configuration it had. Either way, the flow's rules take it on from there, so a
    /// transform that finds the parser lacking can still send the round back to it.
    ///
    /// @param settled What the last round settled, or null where nothing has been in this run.
    /// @param judged  How the last round's candidate, or the binding it became, fell short.
    /// @return Where the next round starts, or null to start at the flow's first step.
    static Settled startingFrom(final Settled settled, final Judged judged) {
        if (settled == null) {
            return null;
        }
        final Set<Check> failed = judged.failedChecks();
        final boolean parsersShortfall = judged.verdicts().isEmpty()
                                         || failed.contains(Check.COVERAGE)
                                         || failed.contains(Check.WHOLENESS);
        return parsersShortfall
                ? settled.reopeningTheParser()
                : settled;
    }

    /// Gets what a learned chain's translation was written as, so that a later round adds to it rather than
    /// starting again: its mapping, where it was compiled from one, and otherwise its stylesheet.
    ///
    /// @param learned The learned chain.
    /// @return The mapping or stylesheet to start the next round's transform from.
    private static Carried carriedFrom(final Learned learned) {
        final List<String> stylesheets = new ArrayList<>();
        for (final LearnedStep step : Corpus.transforms(learned.chain())) {
            stylesheets.add(step.configuration());
        }
        return Carried.of(stylesheets);
    }

    /// Binds a first learning's candidate, or parks or gives up where it still falls short over the stream.
    /// A candidate the model's review, as a gate, still objects to or could not review has cleared every
    /// other gate, and is written as a draft that waits for a person, with the reason.
    private StageRun bindLearned(final LearningFlowDoc doc,
                                 final Learner learner,
                                 final Input input,
                                 final Recorder recorder,
                                 final Learned learned,
                                 final Judged judged,
                                 final List<String> held,
                                 final String waits) {
        if (waits == null && !judged.clearsGates()) {
            if (recorder.worker()) {
                // The candidate passed on the sample, so it fell short on records of the stream the model was
                // not shown. That is not a feed nothing can serve, so the session parks for a person, as an
                // abandoned one does in the worker, and its streams go on waiting rather than erroring. The
                // verdicts go with it, so that the attempt keeps the scores that explain why.
                return parkedJudged(doc, learner, Revisions.unseenShortfall(judged), judged.verdicts(),
                        learned.transcript());
            }
            // Woken, as for the flow's give-up, so that the streams waiting on the learner error with the
            // reason now rather than after the retry delay.
            final StageRun givenUp = givenUp(doc, learner, "A gate failed",
                    "Candidate failed " + judged.failedGates(),
                    judged.verdicts().stream().flatMap(verdict -> verdict.feedback().stream()).toList(),
                    judged.verdicts(), learned.transcript());
            wake(learner);
            return givenUp;
        }
        final DocRef fragment = write(learner, learned);
        // The corpus gets every record of the sample the model was shown, since a first learning learned
        // for all of them, and the records a later round was shown, so that a relearning keeps them right.
        final List<Accepted> entries = new ArrayList<>(Corpus.entries(learned.chain(), boundary(learned),
                LearningPrefix.learningPrefix(input.data(), doc), null, learned.targets(), judged.score(),
                recorder.attemptId(), clock.millis(), doc.getRegressionCap()));
        entries.addAll(Corpus.heldEntries(learned.chain(), boundary(learned), held, learned.targets(),
                judged.score(), recorder.attemptId(), clock.millis(),
                Math.max(0, doc.getRegressionCap() - entries.size())));
        return bind(doc, learner, input, fragment, judged, entries, learned.transcript(),
                boundary(learned), waits);
    }

    StageRun relearnUnderClaim(final LearningFlowDoc doc,
                                       final Learner learner,
                                       final Binding incumbent,
                                       final Input input,
                                       final Scorecard scorecard,
                                       final Judged served,
                                       final String marked,
                                       final Recorder recorder) {
        final List<StoredError> opening = new ArrayList<>();
        opening.add(new StoredError(Severity.ERROR, null, STAGE, "Relearning: " + marked
                                                                 + ". The bound fragment scored " + served.score()
                                                                 + " on this stream"));
        served.verdicts().forEach(verdict -> opening.addAll(verdict.feedback()));
        // Add the fragment run's diagnostics. After a full pass these are the records that fell short, as
        // the parser split them and as the transform output them, which the model needs to see to learn for
        // a record that lay beyond the sample.
        opening.addAll(served.diagnostics());
        // A round of a run that has already learned over this sample starts from what it settled; a
        // relearning that a stream opened, or a resumed run's first walk, starts at the flow's first step
        final Outcome outcome = learn(doc, learner, input, scorecard, opening, served.held(),
                carriedFrom(incumbent), startingFrom(recorder.settled, served), recorder);
        // The relearning mark is cleared now that the relearning has happened, and not before. A session
        // that stops at a question is resumed by the worker, which must find the learner as this walk found
        // it, or it would ask something different. It is cleared whatever the candidate came to, or a learner
        // that cannot be fixed would be relearned on every stream.
        states.reset(learner);
        if (outcome instanceof final Abandoned abandoned) {
            // Whatever exit the flow named, a learner that a binding is serving does not give up, because
            // that would error streams that are being served.
            if (recorder.worker()) {
                // Parked, as in a first learning: the serving binding serves what it can, and the held
                // stream waits.
                return parked(doc, learner, abandoned.reason(), abandoned.report(), outcome.transcript());
            }
            return emit(doc, new Kept(incumbent, "No candidate: " + abandoned.reason()), learner, input, incumbent,
                    served, outcome.transcript());
        }
        Learned learned = (Learned) outcome;
        // The candidate's score is not compared with the serving binding's. Instead, the regression corpus
        // check holds a relearning to doing no worse than what it replaces: every record the binding was
        // accepted on, run through the candidate's transform, must clear the bar, and no record that was
        // translated may become an Unknown. The output may otherwise change; the output each record was
        // accepted with is kept so that a person can see what changed, not so that the gate can refuse it.
        // The corpus is only checked if the regression check is a gate, and against the same bar a served
        // record is held to. Where the feed's format has drifted, the corpus holds records in the old format,
        // and the candidate must still translate them, since the feed may send both.
        final List<Accepted> corpus = doc.getCheck(Check.REGRESSION).isGate()
                ? regressionSet.accepted(incumbent.getUuid())
                : List.of();
        // A relearning learns over the stream's sample, as a first learning does, so it can fall short on
        // records of the stream the sample did not hold, or on records of the corpus. Either way the records
        // it fell short on are shown to the model in another round, with the candidate carried, rather than
        // the serving translation being kept at once. A kept translation that no longer reads the feed is
        // marked again by the next stream, and each relearning ended where the last had: in LF18N four
        // relearnings of a drifted firewall log each missed the same two rule prefixes beyond the sample.
        //
        // A candidate that clears both is then reviewed by a model, where the Learning Flow has the review on,
        // and goes round again with the review's objections as a first learning's does.
        //
        // Every candidate passed on the sample, so where a later round stops without one, or the rounds run
        // out or repeat, the best candidate of any round is drafted and waits for a person, with why, rather
        // than the session parking with nothing.
        final Rounds rounds = new Rounds();
        Judged candidate = Revisions.overStream(learned, input, scorecard);
        Shortfall shortfall = shortfallOf(doc, learned, input, candidate, corpus);
        rounds.offer(learned, candidate, shortfall == null);
        String waits = null;
        // The later round that stopped without a candidate, where one did
        Abandoned stopped = null;
        while (true) {
            final List<StoredError> next = new ArrayList<>();
            final List<String> held;
            final boolean revising;
            // The review the round answers, where it answers one
            Reviewed objected = null;
            if (shortfall != null) {
                if (shortfall.held().isEmpty()) {
                    waits = shortfall.reason();
                    break;
                }
                if (rounds.round() >= MOST_ROUNDS) {
                    waits = MOST_ROUNDS + " rounds were used without a candidate clearing the stream and the "
                            + "records it is held to";
                    break;
                }
                if (rounds.repeats(candidate.failedChecks(), shortfall.held())) {
                    waits = "round " + rounds.round() + "'s candidate fell short on the same gates and the same "
                            + "records as round " + (rounds.round() - 1) + "'s, so another round would be shown "
                            + "the same evidence";
                    break;
                }
                rounds.begin("the candidate of round " + rounds.round() + " fell short: " + shortfall.reason());
                if (!shortfall.ofCorpus()) {
                    rounds.held(shortfall.held());
                }
                next.add(new StoredError(Severity.ERROR, null, STAGE, "Relearning, round " + rounds.round() + ": "
                                                                      + shortfall.why()));
                next.addAll(shortfall.evidence());
                held = shortfall.ofCorpus()
                        ? shortfall.held()
                        : rounds.held();
                revising = false;
            } else {
                final Optional<Reviewed> reviewed = review(doc, learner, learned, candidate, input, recorder,
                        false);
                if (reviewed.isEmpty()) {
                    break;
                }
                candidate = candidate.withReview(reviewed.get().judgement());
                rounds.offer(learned, candidate, true);
                if (reviewed.get().unread()) {
                    waits = UNREAD;
                    break;
                }
                final Optional<String> again = Revisions.reviseAfter(doc, reviewed.get(), rounds.round(), recorder);
                if (again.isEmpty()) {
                    break;
                }
                if (!again.get().isEmpty()) {
                    waits = again.get();
                    break;
                }
                rounds.begin("a reviewing model objected to the candidate of round " + rounds.round() + " with "
                             + Revisions.records(reviewed.get().blocking(), "blocking objection"));
                next.addAll(reviewed.get().opening("Relearning", rounds.round()));
                next.addAll(Revisions.revisionEvidence(learned, input, reviewed.get()));
                held = rounds.held();
                revising = true;
                objected = reviewed.get();
            }
            final Settled from = Revisions.cutApart(startingFrom(learned.settled(), candidate), objected);
            next.addAll(Revisions.toTheParser(objected, from));
            final Outcome again = learn(doc, learner, input, scorecard, next, held, carriedFrom(learned),
                    from, List.of(), Revisions.fromExhaustion(learned), revising, recorder);
            if (again instanceof final Abandoned abandoned) {
                waits = "round " + rounds.round() + " stopped without a candidate: " + abandoned.reason();
                stopped = abandoned;
                break;
            }
            learned = (Learned) again;
            candidate = Revisions.overStream(learned, input, scorecard);
            shortfall = shortfallOf(doc, learned, input, candidate, corpus);
            rounds.offer(learned, candidate, shortfall == null);
        }
        // The best candidate of any round is the one drafted, where one cleared the stream and the records it
        // is held to; one the review still objects to or could not read waits for a person. Where none cleared,
        // the translation in use goes on serving, so nothing is drafted: a candidate that falls short of the
        // corpus would make the records it fails the bar a later relearning is held to
        final Rounds.Offered best = rounds.best().orElseThrow();
        if (!best.clear()) {
            // A round that stopped is reported as itself, with why each round began
            final String reason = stopped != null
                    ? stopped.reason()
                    : waits == null
                            ? shortfall.reason()
                            : waits;
            if (recorder.worker()) {
                return new StageRun(doc, new Parked(reason, rounds.into(stopped != null && stopped.report() != null
                        ? stopped.report()
                        : StopReports.relearningShort(reason))),
                        learner, null, null, best.judged().verdicts(), learned.transcript(), null, List.of());
            }
            return emit(doc, new Kept(incumbent, stopped != null
                    ? "No candidate: " + reason
                    : reason), learner, input, incumbent, served, learned.transcript());
        }
        if (best.round() != rounds.round()) {
            waits = Revisions.fellBack(best, best.judged(), waits == null
                    ? "a revision after the review was not as good"
                    : waits, rounds);
        }
        learned = best.learned();
        candidate = best.judged();
        final List<String> heldInAll = rounds.heldBy(best.round());
        // The corpus gets what this session learned for: the records of the stream that fell short under the
        // serving binding, with what the candidate makes of them. If no record was named (the stream fell
        // short on yield or coverage, which measure the whole stream rather than a record), the session
        // learned for the sample it was shown, as a first learning does.
        final Set<Integer> fellShort = served.failingRecords();
        final List<Accepted> entries;
        if (!served.held().isEmpty()) {
            // A full pass kept the records themselves, which may lie beyond the text in memory, so they
            // are the entries.
            entries = Corpus.heldEntries(learned.chain(), boundary(learned), served.held(), learned.targets(),
                    candidate.score(), recorder.attemptId(), clock.millis(), doc.getRegressionCap());
        } else if (fellShort.isEmpty()) {
            entries = Corpus.entries(learned.chain(), boundary(learned),
                    LearningPrefix.learningPrefix(input.data(), doc), null,
                    learned.targets(), candidate.score(), recorder.attemptId(), clock.millis(),
                    doc.getRegressionCap());
        } else {
            entries = Corpus.entries(learned.chain(), boundary(learned), input.data(), fellShort,
                    learned.targets(), candidate.score(), recorder.attemptId(), clock.millis(),
                    doc.getRegressionCap());
        }
        // The records of the stream a later round was shown go in too, so that a later relearning keeps them
        // right
        final List<Accepted> learnedFor = new ArrayList<>(entries);
        learnedFor.addAll(Corpus.heldEntries(learned.chain(), boundary(learned), heldInAll, learned.targets(),
                candidate.score(), recorder.attemptId(), clock.millis(),
                Math.max(0, doc.getRegressionCap() - entries.size())));
        // Always written as a draft, whatever the promotion mode. The serving binding goes on serving;
        // approval rebinds it to this fragment and carries the draft's history over.
        final DocRef fragment = write(learner, learned);
        final Binding draft = promotion.writeDraft(doc, learner, fragment, candidate.score(), boundary(learned));
        regressionSet.accept(doc.getUuid(), draft.getUuid(), input.feed(), input.type(), learnedFor,
                doc.getRegressionCap());
        // The stream is served by the translation in use, so its output is recorded against that one; what is
        // kept with the session, for the person deciding on the draft, is how the draft was judged
        if (waits != null || !approvesItself(doc)) {
            states.awaitReview(learner, doc.getUuid(), draft.getUuid());
            return emit(doc, new Drafted(draft, candidate.score(), ForTheApprover.reason(candidate, waits)), learner,
                    input, incumbent, served, learned.transcript()).judging(candidate.verdicts());
        }
        // Promoting resets the learner's state again, now that the new transform is in force. A stream that
        // fell short of the serving binding while the session ran will have marked the learner after the
        // reset above, and a mark left standing would relearn what has just been learned. A stream that
        // falls short from now on was judged against a transform since replaced, and does not mark the
        // learner (see `Stage.session`). [Promotion#promote] resets the learner and wakes its pipeline.
        final Binding rebound = promotion.promote(doc, learner, draft);
        return emit(doc, new Rebound(incumbent, rebound, candidate.score()), learner,
                input, incumbent, served, learned.transcript()).judging(candidate.verdicts());
    }

    /// Binds a fragment from a first learning that passed the gates. The fragment's stylesheets are checked
    /// against what a learned stylesheet may use, and the learner gives up if they use anything else. It is
    /// written as a draft binding and its corpus records are stored. On an automatic Learning Flow, if the
    /// stream had at least the minimum number of records, the draft is promoted at once, which wakes the
    /// learner's pipeline so its waiting streams are processed, and the stream's output is recorded.
    /// Otherwise (review mode, or too few records) the draft awaits a person's review, and the learner's
    /// streams, this one included, wait for it.
    private StageRun bind(final LearningFlowDoc doc,
                          final Learner learner,
                          final Input input,
                          final DocRef fragment,
                          final Judged judged,
                          final List<Accepted> entries,
                          final List<Exchange> transcript,
                          final RecordBoundary boundary,
                          final String waits) {
        // What a learned stylesheet may use is checked again here, on the fragment as written, not only by
        // the permitted check when the candidate was judged. There is no enforcement when the stylesheet
        // runs, so this is the last check before a first learning's binding is written. (The relearning
        // and improvement paths, and approval of a draft, do not repeat this check.)
        final List<String> refusals = refusedByTheList(fragment);
        if (!refusals.isEmpty()) {
            return givenUp(doc, learner, "Refused", refusals.get(0),
                    refusals.stream().map(refusal -> new StoredError(Severity.ERROR, null, PERMITTED, refusal))
                            .toList(),
                    judged.verdicts(), transcript,
                    StopReports.refusedByTheList(refusals));
        }
        // Always written as a draft, whatever the promotion mode.
        final Binding draft = promotion.writeDraft(doc, learner, fragment, judged.score(), boundary);
        // The records learned for go into the corpus now, even under a draft: they are what the session put
        // to the model, whether or not a person has yet approved what it made of them. Rejection and
        // retraction remove them again.
        regressionSet.accept(doc.getUuid(), draft.getUuid(), input.feed(), input.type(), entries,
                doc.getRegressionCap());
        states.reset(learner);
        // A first result learned from too few records is never approved by the system, even on an
        // automatic Learning Flow, because there is no meaningful held-out judgement behind it; it waits for
        // a person, as results do in review mode. The minimum record count only applies to a first
        // learning, which is why the relearning paths don't check it. One the model's review still objects
        // to, or could not review, waits for a person too, with why.
        if (waits != null || !approvesItself(doc) || judged.records() < doc.getMinRecordsToLearn()) {
            states.awaitReview(learner, doc.getUuid(), draft.getUuid());
            final String why = ForTheApprover.reason(judged, waits == null
                    ? waitsFor(doc, judged)
                    : waits);
            return new StageRun(doc, new Drafted(draft, judged.score(), why), learner, null, null, judged.verdicts(),
                    transcript, null, List.of());
        }
        final Binding promoted = promotion.promote(doc, learner, draft);
        return emit(doc, new Promoted(promoted, judged.score()), learner, input, promoted, judged, transcript);
    }

    /// Whether the system approves a draft that has just passed the gate, rather than a person. On an
    /// automatic Learning Flow it does, at once, through the same code a person's approval uses; on one
    /// left on review, which is the default, the draft waits for a person.
    ///
    /// @param doc The document.
    /// @return True if the system approves its own drafts.
    private static boolean approvesItself(final LearningFlowDoc doc) {
        return doc.getPromotionMode() == PromotionMode.AUTOMATIC;
    }

    private Outcome learn(final LearningFlowDoc doc,
                          final Learner learner,
                          final Input input,
                          final Scorecard scorecard,
                          final List<StoredError> opening,
                          final List<String> held,
                          final Carried carried,
                          final Settled from,
                          final Recorder recorder) {
        return learn(doc, learner, input, scorecard, opening, held, carried, from, List.of(), recorder);
    }

    private Outcome learn(final LearningFlowDoc doc,
                          final Learner learner,
                          final Input input,
                          final Scorecard scorecard,
                          final List<StoredError> opening,
                          final List<String> held,
                          final Carried carried,
                          final Settled from,
                          final List<FlaggedRecord> flagged,
                          final Recorder recorder) {
        return learn(doc, learner, input, scorecard, opening, held, carried, from, flagged, false, false,
                recorder);
    }

    /// Runs one round of a session: a walk of the flow over the sample.
    ///
    /// @param admitFirst Whether the round starts at the exhaustion step, because the candidate it continues
    ///                   came from there ([Conversation#admitFirst]).
    /// @param revising   Whether the round revises a reviewed candidate, so that it does not go to the
    ///                   exhaustion step ([Conversation#noExhaustion]).
    private Outcome learn(final LearningFlowDoc doc,
                          final Learner learner,
                          final Input input,
                          final Scorecard scorecard,
                          final List<StoredError> opening,
                          final List<String> held,
                          final Carried carried,
                          final Settled from,
                          final List<FlaggedRecord> flagged,
                          final boolean admitFirst,
                          final boolean revising,
                          final Recorder recorder) {
        // The claim is kept alive while a question is with the model as well as between questions,
        // otherwise one call longer than the lease would let another node take over the session mid-call.
        final Advisor advisor = new HeartbeatingAdvisor(recorder.advisor(), recorder::heartbeat,
                HeartbeatingAdvisor.intervalFor(lease));
        recorder.walkBegins();
        // The session's claim is renewed before every question, and every turn is recorded as it is
        // answered and again as it is judged, so a session that is still running shows how far it got.
        final Conversation conversation = new Conversation(advisor, runners, scorecard, clock,
                recorder::heartbeat, recorder::turn)
                .alreadySpent(recorder.spentSoFar())
                .begunAt(recorder.startedMs)
                .granted(recorder.grant.tokens(), recorder.grant.ms())
                .exhaustFirst(recorder.exhaustNext)
                .admitFirst(admitFirst)
                .noExhaustion(revising)
                // The records the held stream fell short on: every candidate for the transform is held to
                // them, even though they are not in the sample.
                .heldTo(held)
                // The mapping or stylesheet of the translation this session replaces, so that a later round
                // or a relearn adds to it
                .replacing(carried.mapping())
                .continuing(carried.stylesheet())
                // Where an earlier round of this run settled the chain over the same sample, start there
                .startingFrom(from)
                // The records a person marked as translated wrongly, for a revision: every candidate for the
                // transform must translate each of them, and differently from what the person marked.
                .flaggedBy(flagged)
                // The guidance left for this learner, read afresh before every question, so that guidance
                // given while the session was parked is included by the turn that resumes it.
                .guidedBy(() -> guidance.standing(learner));
        final Sample sample = sampleOf(input, doc);
        final long before = advisor.tokensUsed();
        final List<Exchange> asked = new ArrayList<>();
        try {
            final Outcome outcome = conversation.run(doc, sample, opening);
            asked.addAll(outcome.transcript());
            if (outcome instanceof final Learned learned) {
                recorder.settled = learned.settled();
            }
            return outcome;
        } finally {
            // What the session cost is added to the document's cluster-wide count, whether it learned
            // anything or not and whether it returned or threw. A session that is abandoned still costs what
            // it asked, and a model that fails after charging is exactly the runaway spending the spend
            // breaker exists to catch.
            spend.record(doc.getUuid(), Math.max(0L, advisor.tokensUsed() - before), asked.size(),
                    SPEND_WINDOW_MS);
        }
    }

    /// Builds the sample the model is shown of a stream, for both a learning walk and a prompt rebuild.
    private static Sample sampleOf(final Input input, final LearningFlowDoc doc) {
        return Sample.of(LearningPrefix.learningPrefix(input.data(), doc), input.feed(), input.type())
                .from(input.facts())
                // How much of what was read the model is not shown, so that a stop report can say so: a
                // person told "couldn't write the parser" should know that the model saw eight kilobytes of
                // a two-megabyte stream.
                .cutFrom(Input.bytes(input.data()))
                // Whether the stream is longer than the prefix read as text. A prefix of a single document
                // is not a valid document, so such a stream cannot be sampled at all
                .beyondPrefix(input.opener() != null);
    }

    /// Rebuilds the prompts a session's turns sent to the model (prompts are rebuilt rather than stored, so
    /// that they are not a copy of the stream's data). The session's first walk is replayed over the same
    /// sample, with every question answered from the recorded turns and worded as the session recorded, so
    /// the feedback each prompt included is derived again as it was the first time. Nothing is written and
    /// the model is not asked.
    ///
    /// Only the first walk is rebuilt. A later round of the same session (a relearning after the held stream
    /// fell short) opened with feedback from a full pass over the stream, which this does not repeat, so its
    /// turns are missing from the result and the caller says so. A walk that no longer replays, because the
    /// Learning Flow's steps have changed since, stops where it diverges, and what it reached is returned.
    ///
    /// @param doc       The document.
    /// @param attemptId The session's id.
    /// @param input     The stream it learned from, read back from the store.
    /// @return The prompts by turn number, and how many withdrawn pieces of guidance each included; empty if
    ///         the session's wording was not recorded, in which case the prompts cannot be rebuilt
    ///         without guessing.
    public Optional<Rebuilt> rebuild(final LearningFlowDoc doc, final long attemptId, final Input input) {
        final Recorded recorded = attempts.byId(attemptId)
                .orElseThrow(() -> new IllegalArgumentException("No attempt " + attemptId));
        final AskedWith askedWith = recorded.attempt().askedWith();
        if (!askedWith.known()) {
            return Optional.empty();
        }
        final TargetSchema target = targetSchemas.of(doc).orElse(null);
        final PromptCapture capture = new PromptCapture(recorded.turns(),
                QuestionText.of(doc, askedWith, target), guidance.standing(recorded.attempt().learner()));
        final Scorecard scorecard = Scorecard.of(doc.getChecks(), scorers, target);
        try {
            new Conversation(capture, runners, scorecard, clock).run(doc, sampleOf(input, doc), List.of());
        } catch (final RuntimeException e) {
            // The replay diverged from the record, or stopped where the session stopped; what it reached
            // is returned
            LOGGER.debug(() -> LogUtil.message("Rebuilding attempt {} stopped: {}", attemptId, e.getMessage()));
        }
        return Optional.of(new Rebuilt(capture.prompts(), capture.withdrawn(), askedWith.olderThanBuiltIn()));
    }

    /// Gets what a serving binding's translation was written as, so that a relearning or an improvement
    /// adds to it rather than starting again: its mapping, where it was compiled from one, and otherwise its
    /// stylesheet.
    ///
    /// @param incumbent The serving binding.
    /// @return The mapping or stylesheet to start the transform from.
    private Carried carriedFrom(final Binding incumbent) {
        if (incumbent.getPipeline() == null) {
            return Carried.NOTHING;
        }
        return Carried.of(List.copyOf(codes.stylesheets(incumbent.getPipeline()).values()));
    }

    /// Checks the fragment's stylesheets for anything a learned stylesheet may not use.
    ///
    /// @param fragment The fragment about to serve.
    /// @return One sentence per refusal; empty if every stylesheet uses only what it may.
    private List<String> refusedByTheList(final DocRef fragment) {
        if (fragment == null) {
            return List.of();
        }
        final List<String> refusals = new ArrayList<>();
        for (final Map.Entry<String, String> stylesheet : codes.stylesheets(fragment).entrySet()) {
            for (final String refusal : LearnedStylesheetCheck.refusals(stylesheet.getValue(), ALLOW_LIST)) {
                refusals.add(stylesheet.getKey() + ": " + refusal);
            }
        }
        return refusals;
    }

    /// Runs a session to its end, using the held stream as the acceptance test. A promotion is followed by a
    /// full pass of the whole stream through the promoted transform, judging every record. If any record
    /// falls short, the records that did (as the parser split them, with what the transform made of them)
    /// open the next round of questions, and the transform is relearned in place. The session ends when the
    /// stream clears, or parks for a person when its budgets or its rounds run out.
    private StageRun settle(final LearningFlowDoc doc,
                            final Learner learner,
                            final Input input,
                            final Scorecard scorecard,
                            final Recorder recorder,
                            final StageRun first) {
        StageRun run = first;
        HeldPass pass = null;
        for (int round = 1; round <= MOST_ROUNDS; round++) {
            final Binding binding;
            // Why the last round kept the serving binding, if it did. The candidate was asked to clear the
            // held stream and was not promoted, so the serving binding's pass still stands, and the next
            // question says what kept the candidate out as well as what the stream needs.
            String kept = null;
            final boolean passed = pass != null;
            switch (run.decision()) {
                case Promoted promoted -> binding = promoted.binding();
                case Rebound rebound -> binding = rebound.binding();
                case Kept held when passed -> {
                    binding = held.incumbent();
                    kept = held.reason();
                }
                default -> {
                    // A draft, a serving binding kept before any pass, or a park: either nothing is serving
                    // the stream yet, or the session has already reached its outcome.
                    return run;
                }
            }
            if (kept == null) {
                pass = fullPass(doc, binding, input, true);
                if (pass.clear()) {
                    return run;
                }
            }
            final Judged served = pass.judged();
            final String reason = pass.reason(round)
                                  + (kept == null
                    ? ""
                    : "; the last candidate was kept out: " + kept);
            if (round == MOST_ROUNDS) {
                return parked(doc, learner, reason + "; " + MOST_ROUNDS + " rounds without the stream clearing",
                        run.transcript());
            }
            run = relearnUnderClaim(doc, learner, binding, input, scorecard, served, reason, recorder);
        }
        return run;
    }

    /// Runs the held stream in full through a binding's fragment, judging every record against the bar and
    /// keeping those that fall short. Nothing is passed downstream and nothing is written.
    ///
    /// What the run made of the **input** is kept as well as what it made of the output. Without it, the
    /// worker would treat a stream the parser could make nothing of as a stream with nothing wrong, and wake
    /// it, and the task would defer it again: a relearning loop that costs money on every round.
    ///
    /// @param learned Whether the binding is what this session learned, whose parser is held to the
    ///                sample's rule that it log no error ([Judging#heldInputShortfall]); otherwise it is the
    ///                binding being relearned, which goes on serving the stream meanwhile and is judged as
    ///                serving judges it ([Judging#inputShortfall]).
    private HeldPass fullPass(final LearningFlowDoc doc,
                              final Binding binding,
                              final Input input,
                              final boolean learned) {
        final Scorecard bar = judging.recordBar(doc);
        final Shortfalls shortfalls = new Shortfalls((index, record, parsed) -> bar.judge(
                new Attempted(TRANSFORM, false, null, new StepResult(record, List.of()),
                        binding.getRecordBoundary(), null)),
                EVIDENCE);
        final ServedStream served = fragmentRunner.serve(binding.getPipeline(), input.open(),
                binding.getRecordBoundary(), shortfalls, null);
        final Optional<String> lostInput = learned
                ? Judging.heldInputShortfall(doc, served)
                : Judging.inputShortfall(doc, served);
        return new HeldPass(shortfalls, served, lostInput.orElse(null));
    }

    /// Parks the session for a person.
    private StageRun parked(final LearningFlowDoc doc,
                            final Learner learner,
                            final String reason,
                            final List<Exchange> transcript) {
        return parked(doc, learner, reason, null, transcript);
    }

    /// Parks the session for a person, with the reason in parts if the session produced a report.
    private StageRun parked(final LearningFlowDoc doc,
                            final Learner learner,
                            final String reason,
                            final StopReport report,
                            final List<Exchange> transcript) {
        return new StageRun(doc, new Parked(reason, report), learner, null, null, List.of(), transcript, null,
                List.of());
    }

    /// Parks the session for a person with the verdicts on the candidate it learned, so that the attempt
    /// keeps the scores that explain why it stopped.
    private StageRun parkedJudged(final LearningFlowDoc doc,
                                  final Learner learner,
                                  final String reason,
                                  final List<Verdict> verdicts,
                                  final List<Exchange> transcript) {
        return new StageRun(doc, new Parked(reason, null), learner, null, null, verdicts, transcript, null,
                List.of());
    }

    /// Gets the record boundary for a learned chain: the boundary the flow settled, or, for a chain that
    /// begins with the Data Splitter (whose output is always `records` containing `record` elements), one
    /// record per `record` element, one level deep. It is set here rather than left empty because an empty
    /// boundary means a fragment with no `SplitFilter`, whose transform is given the whole parsed stream as
    /// one document and holds it all in memory; a text stream of any size must be split too.
    static RecordBoundary boundary(final Learned learned) {
        if (learned.boundary() != null) {
            return learned.boundary();
        }
        return !learned.chain().isEmpty() && DATA_SPLITTER.equals(learned.chain().get(0).elementType())
                ? RecordBoundary.ofElement("record").atDepth(1)
                : null;
    }

    /// Writes a new fragment in the learner's folder under its name, with the first free number added to
    /// the name if the folder already has a fragment of that name.
    private DocRef write(final Learner learner, final Learned learned) {
        final Places.Place place = places.of(learner);
        return writer.write(place.folder(), place.name(), learned.chain(), boundary(learned));
    }

    /// Records the stream's output against the binding that produced it, and returns the run.
    private StageRun emit(final LearningFlowDoc doc,
                          final Decision decision,
                          final Learner learner,
                          final Input input,
                          final Binding binding,
                          final Judged judged,
                          final List<Exchange> transcript) {
        final Produced produced = new Produced(doc.getUuid(), binding.getUuid(), binding.getPipeline(),
                binding.getRecordBoundary(), judged.score(), binding.getSnapshot());
        outputs.emitted(input.id(), input.pipeline(), produced, judged.records());
        return new StageRun(doc, decision, learner, produced, judged.output(), judged.verdicts(), transcript,
                judged.events(), judged.diagnostics());
    }

    /// Gives the learner up because no candidate passed. This stream gets a sentinel (an error), as every
    /// later stream will until a person sends the learner back.
    private StageRun givenUp(final LearningFlowDoc doc,
                             final Learner learner,
                             final String decision,
                             final String reason,
                             final List<StoredError> diagnostics,
                             final List<Verdict> verdicts,
                             final List<Exchange> transcript) {
        return givenUp(doc, learner, decision, reason, diagnostics, verdicts, transcript, null);
    }

    /// As [#givenUp(LearningFlowDoc, Learner, String, String, List, List, List)], with the reason in parts if
    /// the session produced a report.
    private StageRun givenUp(final LearningFlowDoc doc,
                             final Learner learner,
                             final String decision,
                             final String reason,
                             final List<StoredError> diagnostics,
                             final List<Verdict> verdicts,
                             final List<Exchange> transcript,
                             final StopReport report) {
        states.giveUp(learner, doc.getUuid(), reason);
        return new StageRun(doc, new GivenUp(decision, diagnostics, report), learner, null, null, verdicts,
                transcript, null, List.of());
    }

    private void wake(final Learner learner) {
        wake.wake(learner.pipelineUuid());
    }


    // --------------------------------------------------------------------------------


    /// What reviewing an improvement's or a revision's candidates came to.
    ///
    /// @param learned    The last candidate.
    /// @param candidate  How it was judged, with its review where it had one.
    /// @param kept       Why the translation in use is kept instead, where it is; otherwise null.
    /// @param waits      Why the candidate waits for a person whatever the promotion mode, where the review
    ///                   still objects to it or could not review it; otherwise null.
    /// @param transcript The session's exchanges with the model.
    private record Reviewing(Learned learned,
                             Judged candidate,
                             String kept,
                             String waits,
                             List<Exchange> transcript) {

    }

    /// The records of a stream a learned chain falls short on, and the evidence the next round opens with.
    ///
    /// @param held     The records, each as a single-record document.
    /// @param evidence What each record was and what it became, with the verdicts on it.
    private record Unseen(List<String> held, List<StoredError> evidence) {

    }

    /// What a relearning's candidate falls short on, to be shown to the model in another round.
    ///
    /// @param reason   Why the candidate is not taken, as the session's decision gives it.
    /// @param why      What the next round's question says of the records.
    /// @param held     The records it fell short on, as the parser cut them.
    /// @param evidence Each record, what the transform made of it and why it fell short.
    /// @param ofCorpus Whether the records are the corpus's rather than the stream's.
    private record Shortfall(String reason,
                             String why,
                             List<String> held,
                             List<StoredError> evidence,
                             boolean ofCorpus) {

    }

    /// What a session's transform starts from: the translation it replaces, as the model would write it.
    ///
    /// @param mapping    The mapping the translation was compiled from, or null where it has none. A
    ///                   stylesheet edited by hand since it was compiled is not described by its mapping, so
    ///                   none is taken from it.
    /// @param stylesheet The translation's stylesheet, or null where it has none. One that writes marked
    ///                   Unknowns came from the exhaustion step, whose answers every other question refuses,
    ///                   so none is taken from it.
    record Carried(String mapping, String stylesheet) {

        /// Nothing to start from, as in a first round.
        static final Carried NOTHING = new Carried(null, null);

        /// Takes what a translation's stylesheets were written as. Where there is more than one, the last
        /// is the transform's: the last that holds a mapping, and the last stylesheet.
        ///
        /// @param stylesheets The translation's stylesheets, in the order they run; an entry may be null.
        /// @return What the transform starts from.
        static Carried of(final List<String> stylesheets) {
            String mapping = null;
            String stylesheet = null;
            for (final String each : stylesheets) {
                if (each == null) {
                    continue;
                }
                if (!EmbeddedMapping.editedByHand(each)) {
                    mapping = EmbeddedMapping.json(each).orElse(mapping);
                }
                stylesheet = each;
            }
            return new Carried(mapping, stylesheet == null || stylesheet.contains(LearnedUnknown.MARKER)
                    ? null
                    : stylesheet);
        }
    }
}
