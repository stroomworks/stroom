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

import stroom.learningflow.learning.Advisor;
import stroom.learningflow.learning.Exchange;
import stroom.learningflow.learning.LearnedStep;
import stroom.learningflow.learning.Outcome.Learned;
import stroom.learningflow.learning.Question.Review;
import stroom.learningflow.learning.Question.Shown;
import stroom.learningflow.learning.RecordedAdvisor.AwaitingAnswer;
import stroom.learningflow.learning.RecordedAdvisor.ReplayDiverged;
import stroom.learningflow.learning.ReviewReply;
import stroom.learningflow.learning.ReviewReply.Objection;
import stroom.learningflow.learning.ReviewReply.Read;
import stroom.learningflow.learning.TargetChecks;
import stroom.learningflow.mapping.EmbeddedMapping;
import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.OutputRecords;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.RecordBoundary;
import stroom.learningflow.shared.StepOutcome;
import stroom.learningflow.shared.TurnScore;
import stroom.learningflow.stage.Attempts.Turn;
import stroom.learningflow.stage.Guidance.Given;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import dev.langchain4j.exception.LangChain4jException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;

/// A model's review of a candidate that has cleared every other gate (the `MODEL_REVIEW` check): it reads
/// the records beside the events the candidate made of them, with the translation and what the checks said,
/// and passes or fails the candidate.
///
/// The question is built from the candidate ([#question]) and asked in a conversation of its own, so that
/// the reviewer reads none of the learning that wrote the candidate. It is asked through the session's own
/// advisor and recorded as a turn, so that a resumed session replays the review rather than asking again,
/// and its tokens count against the session's budget. A reply that cannot be read is asked again once with
/// what was wrong; after that, as after a model that cannot be asked, the review could not be done.
///
/// What it found becomes a [Judgement] of the check, so that from then on it is one check among the rest:
/// its pass or fail is kept with the session's evidence, and what it said is among the findings the person
/// approving the candidate reads.
final class ModelReview {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(ModelReview.class);
    /// How the answer of a review that was not asked begins, followed by why. Such a turn is recorded as
    /// refused and as answered by [#NOT_ASKED_BY], so that a reply from the model that happens to begin the
    /// same way, or a person's answer, is never taken for one.
    static final String NOT_ASKED = "Not asked: ";
    /// Who a review that was not asked is recorded as answered by: Stroom, since nothing was put to the model.
    static final String NOT_ASKED_BY = "Stroom";
    /// What a blocking objection starts with, as the person approving reads it, before where it points.
    static final String BLOCKING = "Blocking, ";
    /// What any other objection starts with, as the person approving reads it, before where it points.
    static final String NOT_BLOCKING = "Not blocking, ";

    /// The most records outside the sample shown, one of each kind the sample did not hold.
    static final int MOST_BEYOND_SAMPLE = 10;
    /// The most characters of the translation shown.
    static final int LONGEST_TRANSLATION = 40_000;
    /// How many times the sample's size the records and events shown may take together.
    static final int SAMPLES_SHOWN = 6;

    private static final ElementId REVIEW = new ElementId("Review");
    /// What the next round's parser is told where the review found one thing that happened cut into several
    /// records, where the next round asks the parser again. Data Splitter can join lines that share a value
    /// with a back-reference: a pattern of this form, over run LF12-14-E's AUDITD sample, makes its 23 lines
    /// the 8 records of its 8 serials.
    static final String CUT_APART = "The parser cut one thing that happened into several records, so it is "
            + "asked again first: a translation reads one record at a time and cannot join records. Make each "
            + "thing that happened one record. Where its lines follow one another and share a value, such as "
            + "an event's id or serial number, one record is a line and every line straight after it with the "
            + "same value: match it with one <regex> over the stream that refers back to that value, e.g. "
            + "pattern=\"type=\\S+ id=(\\d+) [^\\n]*\\n(?:type=\\S+ id=\\1 [^\\n]*\\n)*\", and within "
            + "it <group value=\"$\"><split delimiter=\"\\n\">, putting each line's fields in a <data> named "
            + "after the kind of line.";
    private static final int TRIES = 2;

    private ModelReview() {
    }

    /// Builds the review of a candidate: every record of the sample it was learned from that fits, then up to
    /// [#MOST_BEYOND_SAMPLE] records of the stream outside the sample, one of each kind the sample did not
    /// hold, each with what the candidate made of it; the translation as it was written; and what the checks
    /// said, as the person approving it will read it.
    ///
    /// @param doc     The Learning Flow document.
    /// @param learned The candidate.
    /// @param judged  How it was judged over the whole stream.
    /// @param input   The stream it was learned from.
    /// @param review  Which review of the session this is, counting from 1.
    /// @param earlier The blocking objections of the session's last review that failed a candidate, a line
    ///                each, which this review is asked about; empty where none has.
    /// @return The question.
    static Review question(final LearningFlowDoc doc,
                           final Learned learned,
                           final Judged judged,
                           final Input input,
                           final int review,
                           final List<String> earlier) {
        final RecordBoundary boundary = Learning.boundary(learned);
        final List<LearnedStep> transforms = Corpus.transforms(learned.chain());
        final int sample = Corpus.records(learned.chain(), boundary,
                LearningPrefix.learningPrefix(input.data(), doc)).size();
        final List<String> cut = Corpus.records(learned.chain(), boundary, input.data());
        // Where only the stream's start is in memory its last record may be cut short there, and is not shown
        final List<String> records = input.complete() || cut.isEmpty()
                ? cut
                : cut.subList(0, cut.size() - 1);
        final List<Shown> shown = chosen(records, sample, (long) SAMPLES_SHOWN * doc.getSampleSizeLimit(),
                i -> shown(transforms, boundary, records.get(i), i + 1, i < sample));
        final String written = transforms.isEmpty()
                ? learned.chain().isEmpty()
                        ? ""
                        : learned.chain().get(0).configuration()
                : transforms.get(transforms.size() - 1).configuration();
        final Optional<String> mapping = written == null || EmbeddedMapping.editedByHand(written)
                ? Optional.empty()
                : EmbeddedMapping.json(written);
        final String translation = mapping.orElse(written == null
                ? ""
                : written);
        return new Review(review, shown, mapping.isPresent()
                ? "a mapping, which Stroom compiles into a stylesheet"
                : transforms.isEmpty()
                        ? "a parser's configuration"
                        : "an XSLT stylesheet",
                translation.length() <= LONGEST_TRANSLATION
                        ? translation
                        : translation.substring(0, LONGEST_TRANSLATION) + "\n(cut after " + LONGEST_TRANSLATION
                          + " of " + translation.length() + " characters)",
                Findings.of(judged.verdicts()), earlier, List.of());
    }

    /// Chooses the records a review shows: every record of the sample while the budget lasts, and at least
    /// one; then up to [#MOST_BEYOND_SAMPLE] records outside the sample, one of each kind the sample did not
    /// hold, each only where it and what was made of it fit in what is left of the budget, so that one long
    /// record of a new kind cannot make the review as long as it likes.
    ///
    /// @param records The stream's records, in order, the sample's first.
    /// @param sample  How many of them the sample holds.
    /// @param budget  The most characters the records and what was made of them may take together.
    /// @param show    Shows the record at an index, with what the candidate made of it.
    /// @return The records shown.
    static List<Shown> chosen(final List<String> records,
                              final int sample,
                              final long budget,
                              final IntFunction<Shown> show) {
        final List<Shown> shown = new ArrayList<>();
        final Set<String> kinds = new HashSet<>();
        long used = 0;
        for (int i = 0; i < Math.min(sample, records.size()); i++) {
            kinds.add(TargetChecks.kindOf(records.get(i)));
            if (used < budget || shown.isEmpty()) {
                final Shown one = show.apply(i);
                used += size(one);
                shown.add(one);
            }
        }
        int beyond = 0;
        for (int i = sample; i < records.size() && beyond < MOST_BEYOND_SAMPLE && used < budget; i++) {
            final String record = records.get(i);
            // A record too long to fit is not run through the candidate at all
            if (record.length() < budget - used && kinds.add(TargetChecks.kindOf(record))) {
                final Shown one = show.apply(i);
                if (used + size(one) <= budget) {
                    used += size(one);
                    shown.add(one);
                    beyond++;
                }
            }
        }
        return shown;
    }

    /// Asks the review and judges the candidate by it. Each asking is recorded as a turn of the session under
    /// the number of the review, and under no step, since the review is a check rather than a step. A reply
    /// that cannot be read is asked again once. A model that cannot be asked is recorded too, as a turn whose
    /// answer says so ([#notAsked]), so that a resumed session replays the review as it went rather than
    /// asking it, or reading the next recorded turn in its place.
    ///
    /// @param setting  The Learning Flow's setting of the check.
    /// @param question The review.
    /// @param advisor  The session's advisor, which renews its claim while the model is asked.
    /// @param guidance The guidance people have left for the learner.
    /// @param recorder Records the turns.
    /// @return What the review found.
    static Reviewed ask(final CheckSetting setting,
                        final Review question,
                        final Advisor advisor,
                        final List<Given> guidance,
                        final Sessions.Recorder recorder) {
        final Map<Integer, Integer> events = new LinkedHashMap<>();
        question.records().forEach(shown -> events.put(shown.number(), shown.events()));
        recorder.walkBegins();
        Review asked = question;
        String problem = null;
        for (int turn = 1; turn <= TRIES; turn++) {
            recorder.heartbeat();
            final boolean replaying = advisor.replaying();
            final String reply;
            try {
                reply = advisor.ask(List.of(), asked, guidance);
            } catch (final AwaitingAnswer awaiting) {
                // The session stops here, as it does at any question nothing present can answer
                throw new AwaitingAnswer(asked, null, question.review(), turn);
            } catch (final ReplayDiverged diverged) {
                throw diverged;
            } catch (final RuntimeException e) {
                // A model that cannot be asked does not throw away a candidate that cleared every other gate.
                // Anything else, such as the job being stopped or a fault in building the question, ends the
                // session as it would at any other turn
                if (Thread.currentThread().isInterrupted() || !fromModel(e)) {
                    throw e;
                }
                LOGGER.warn(() -> LogUtil.message("The review of candidate {} could not be asked: {}",
                        question.review(), e.getMessage()));
                return notAsked(setting, asked, turn, "the model could not be asked: " + e.getMessage(), advisor,
                        guidance, recorder);
            }
            if (replaying && recordedAsNotAsked(advisor.lastReplayed())) {
                // Recorded again as it was, as a replayed reply is
                return notAsked(setting, asked, turn, reply.substring(NOT_ASKED.length()), advisor, guidance,
                        recorder);
            }
            final Read read = ReviewReply.read(reply, events);
            final Exchange exchange = new Exchange(asked, reply, null, question.review(), outcomeOf(read),
                    scoreOf(read, setting), advisor.carried(guidance));
            recorder.turn(turn, exchange);
            if (read.reply() != null) {
                return reviewed(setting, read.reply(), question.review(), events);
            }
            problem = read.problem();
            asked = question.again(List.of(new StoredError(Severity.ERROR, null, REVIEW, problem)));
        }
        return couldNot(setting, "its reply could not be read twice: " + problem);
    }

    /// Records a review that could not be asked as a turn of the session, refused, whose answer says why, and
    /// returns the review that could not be done. Replayed, the turn's answer gives the same review back
    /// rather than asking it.
    ///
    /// @param setting  The Learning Flow's setting of the check.
    /// @param question The review that was not asked.
    /// @param turn     The turn of the review it would have been, from 1.
    /// @param why      Why it was not asked.
    /// @param advisor  The session's advisor.
    /// @param guidance The guidance people have left for the learner.
    /// @param recorder Records the turn.
    /// @return The review that could not be done.
    static Reviewed notAsked(final CheckSetting setting,
                             final Review question,
                             final int turn,
                             final String why,
                             final Advisor advisor,
                             final List<Given> guidance,
                             final Sessions.Recorder recorder) {
        recorder.turn(turn, new Exchange(question, NOT_ASKED + why, null, question.review(), StepOutcome.REFUSED,
                null, advisor.carried(guidance)), NOT_ASKED_BY);
        return couldNot(setting, why);
    }

    /// Whether a replayed turn was recorded as a review that was not asked: refused, answered by Stroom, and
    /// saying why. A refused reply the model wrote, or an answer a person gave, is not one, however it reads.
    ///
    /// @param replayed The turn replayed, if one was.
    /// @return True where it was recorded as not asked.
    static boolean recordedAsNotAsked(final Optional<Turn> replayed) {
        return replayed
                .filter(turn -> turn.outcome() == StepOutcome.REFUSED)
                .filter(turn -> NOT_ASKED_BY.equals(turn.answeredBy()))
                .filter(turn -> turn.answer() != null && turn.answer().startsWith(NOT_ASKED))
                .isPresent();
    }

    /// The review of a candidate that could not be done: the session's budget was spent before it could be
    /// asked, the model could not be asked, or its reply could not be read. As advice it says so; as a gate
    /// it fails, and the session sends the candidate to a person rather than putting it to use unread.
    ///
    /// @param setting The Learning Flow's setting of the check.
    /// @param why     Why it could not be done.
    /// @return The review.
    static Reviewed couldNot(final CheckSetting setting, final String why) {
        final String said = "The review could not be done: " + why + ".";
        return new Reviewed(new Judgement(setting, new Score(Check.MODEL_REVIEW, 0.0, List.of(
                new StoredError(setting.isGate()
                        ? Severity.ERROR
                        : Severity.WARNING, null, REVIEW, said)))), null, why, false);
    }

    /// What a review that was read said, as the check's judgement: a pass, unless the reply failed the
    /// candidate with a blocking objection that was kept. Each blocking objection is kept as an error, first,
    /// then the summary as information and each other objection as a warning, with a note of any objection
    /// left out and why. Each line says what it is ("Blocking", "Summary", "Not blocking"), since the person
    /// approving reads them as a list, and a summary of a later review says so, since it may speak of what
    /// the revision fixed of an earlier review that person is not shown.
    ///
    /// @param setting The Learning Flow's setting of the check.
    /// @param reply   The reply, as it was read.
    /// @param review  Which review of the session this is, counting from 1.
    /// @param events  How many events each record shown became, by its number in the stream.
    /// @return The review.
    static Reviewed reviewed(final CheckSetting setting,
                             final ReviewReply reply,
                             final int review,
                             final Map<Integer, Integer> events) {
        // The blocking objections come first, before even the summary: the approver is shown at most
        // Findings.MOST_FINDINGS lines, and these are the ones that held the candidate back. There are never
        // more of them than that, since a reply keeps at most ReviewReply.MOST_OBJECTIONS
        final List<StoredError> said = new ArrayList<>();
        for (final Objection objection : reply.blocking()) {
            said.add(new StoredError(Severity.ERROR, null, REVIEW, BLOCKING + objection.about() + ": "
                    + objection.text()));
        }
        if (!reply.summary().isEmpty()) {
            said.add(new StoredError(Severity.INFO, null, REVIEW, summaryLabel(review) + reply.summary()));
        }
        for (final Objection objection : reply.objections()) {
            if (!objection.blocking()) {
                said.add(new StoredError(Severity.WARNING, null, REVIEW, NOT_BLOCKING + objection.about() + ": "
                        + objection.text()));
            }
        }
        final int unusable = reply.dropped() - reply.beyondCap();
        if (unusable > 0) {
            said.add(new StoredError(Severity.WARNING, null, REVIEW, unusable + (unusable == 1
                    ? " objection was"
                    : " objections were") + " left out: it named a record or an event that was not shown, "
                    + "had no category, or said nothing."));
        }
        if (reply.beyondCap() > 0) {
            said.add(new StoredError(Severity.WARNING, null, REVIEW, reply.beyondCap() + " more "
                    + (reply.beyondCap() == 1
                    ? "objection was"
                    : "objections were") + " left out, as at most " + ReviewReply.MOST_OBJECTIONS
                    + " are kept."));
        }
        return new Reviewed(new Judgement(setting, new Score(Check.MODEL_REVIEW, reply.fails()
                ? 0.0
                : 1.0, said)), reply, null, reply.cutApart(events));
    }

    /// What a review's summary starts with: "Summary: " for the session's first review, and for a later one
    /// which review it is, e.g. "Summary of review 2, of a revised translation: ".
    ///
    /// @param review Which review of the session it is, counting from 1.
    /// @return The label.
    static String summaryLabel(final int review) {
        return review <= 1
                ? "Summary: "
                : "Summary of review " + review + ", of a revised translation: ";
    }

    /// Whether a failure came from the model or the way to it, rather than from Stroom: a langchain4j failure,
    /// such as a refusal, a time-out or an error from the provider, or a failure to reach it. The causes are
    /// searched, since a client wraps what it throws.
    ///
    /// @param failure What was thrown.
    /// @return True if it came from the model.
    static boolean fromModel(final Throwable failure) {
        Throwable cause = failure;
        while (cause != null) {
            if (cause instanceof LangChain4jException || cause instanceof IOException
                || cause instanceof UncheckedIOException) {
                return true;
            }
            if (cause.getCause() == cause) {
                return false;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private static Shown shown(final List<LearnedStep> transforms,
                               final RecordBoundary boundary,
                               final String record,
                               final int number,
                               final boolean inSample) {
        final String output = Corpus.outputFor(transforms, record, boundary);
        final int events = OutputRecords.parse(output).map(parsed -> parsed.records().size()).orElse(0);
        return new Shown(number, record, output, events, inSample);
    }

    private static long size(final Shown shown) {
        return shown.record().length() + (shown.output() == null
                ? 0
                : shown.output().length());
    }

    private static StepOutcome outcomeOf(final Read read) {
        if (read.reply() == null) {
            return StepOutcome.REFUSED;
        }
        return read.reply().fails()
                ? StepOutcome.REVIEW_FAILED
                : StepOutcome.PASSED;
    }

    private static TurnScore scoreOf(final Read read, final CheckSetting setting) {
        if (read.reply() == null) {
            return null;
        }
        return new TurnScore(Check.MODEL_REVIEW, read.reply().fails()
                ? 0.0
                : 1.0, setting.getPassingValue());
    }


    // --------------------------------------------------------------------------------


    /// What a review found.
    ///
    /// @param judgement The check's judgement of the candidate.
    /// @param reply     The model's reply, where it could be read; otherwise null.
    /// @param couldNot  Why the review could not be done, where it could not; otherwise null.
    /// @param cutApart  Whether a blocking objection says one thing that happened is written as several
    ///                  events from several records ([ReviewReply#cutApart(Map)]), which only the parser can
    ///                  join, so that the next round starts at the parser.
    record Reviewed(Judgement judgement, ReviewReply reply, String couldNot, boolean cutApart) {

        /// @return Whether the review is a gate and the candidate failed it, with a blocking objection kept.
        boolean objects() {
            return judgement.setting().isGate() && reply != null && reply.fails();
        }

        /// What the next round's parser is told where this review found one thing that happened cut into
        /// several records ([#cutApart]) and the round asks the parser again.
        ///
        /// @return The line to end the opening with.
        StoredError toTheParser() {
            return new StoredError(Severity.ERROR, null, REVIEW, CUT_APART);
        }

        /// @return Whether the review is a gate and could not be done.
        boolean unread() {
            return judgement.setting().isGate() && couldNot != null;
        }

        /// @return Whether the review is only advice and failed the candidate, with a blocking objection kept.
        boolean advises() {
            return !judgement.setting().isGate() && reply != null && reply.fails();
        }

        /// @return How many blocking objections the review kept.
        int blocking() {
            return reply == null
                    ? 0
                    : reply.blocking().size();
        }

        /// @return The blocking objections, a line each, as the next review of the session is shown them.
        List<String> objected() {
            return reply == null
                    ? List.of()
                    : reply.blocking().stream().map(Objection::line).toList();
        }

        /// The records the blocking objections name, in the order they first name them: an objection's own
        /// record, then the records it lists.
        ///
        /// @param most The most to return.
        /// @return The records' numbers in the stream.
        List<Integer> named(final int most) {
            final Set<Integer> named = new LinkedHashSet<>();
            for (final Objection objection : reply == null
                    ? List.<Objection>of()
                    : reply.blocking()) {
                if (objection.record() > 0) {
                    named.add(objection.record());
                }
                named.addAll(objection.records());
            }
            return named.stream().limit(most).toList();
        }

        /// What the next round opens with, after a gate failed it: the reviewer's blocking objections.
        ///
        /// @param learning What the session is doing, e.g. "Learning" or "Relearning".
        /// @param round    The number of the next round.
        /// @return The opening.
        List<StoredError> opening(final String learning, final int round) {
            final List<StoredError> opening = new ArrayList<>();
            opening.add(new StoredError(Severity.ERROR, null, REVIEW, learning + ", round " + round + ": a "
                    + "reviewing model objected to the candidate. Its objections follow; correct what they say is "
                    + "wrong, and keep what is right"));
            for (final Objection objection : reply == null
                    ? List.<Objection>of()
                    : reply.blocking()) {
                opening.add(new StoredError(Severity.ERROR, null, REVIEW, objection.line()));
            }
            return opening;
        }
    }
}
