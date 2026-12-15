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

import stroom.learningflow.learning.FlaggedRecord;
import stroom.learningflow.learning.InputKind;
import stroom.learningflow.learning.LearnedStep;
import stroom.learningflow.learning.Outcome.Abandoned;
import stroom.learningflow.learning.Outcome.Learned;
import stroom.learningflow.learning.Settled;
import stroom.learningflow.scoring.ConfinedXml;
import stroom.learningflow.scoring.DeclaredSkips;
import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.Scorecard;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.LearnedUnknown;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.RecordBoundary;
import stroom.learningflow.shared.StopCause;
import stroom.learningflow.stage.ModelReview.Reviewed;
import stroom.learningflow.stage.RegressionSet.Accepted;
import stroom.learningflow.stage.Sessions.Recorder;
import stroom.util.shared.ElementId;
import stroom.util.shared.NullSafe;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.xml.parsers.ParserConfigurationException;

/// What a learning session's rounds decide and say between one candidate and the next: whether a review opens
/// another round, what a revision is shown, why a candidate falls short of its stream, and why the best
/// candidate waits for a person when the session cannot finish. [Learning] runs the rounds; this holds the
/// decisions and words it uses, which need nothing of its state.
final class Revisions {

    /// The element id that the stage's own diagnostics are reported against.
    private static final ElementId STAGE = new ElementId("Stage");
    /// How many revision rounds a review that is only advice may open: one, after a blocking objection. Each
    /// revision the runs measured fixed a fault the review had named, so one is worth its turns; more would
    /// make advice a gate in all but name.
    static final int ADVICE_REVISIONS = 1;

    private Revisions() {
    }

    /// Where the next round starts once the review it answers is known: at the parser where the review found
    /// one thing that happened cut into several records ([Reviewed#cutApart()]), since a translation reads one
    /// record at a time and only the parser can join them; otherwise where [Learning#startingFrom] put it.
    /// That is so only for raw text, whose records the parser cuts; the records of XML or JSON are chosen by
    /// the split step, which a later round does not ask again.
    ///
    /// @param from     Where the round starts as the last candidate's shortfall decides, or null for the
    ///                 flow's first step.
    /// @param reviewed The review the round answers, or null where it answers none.
    /// @return Where the round starts, or null for the flow's first step.
    static Settled cutApart(final Settled from, final Reviewed reviewed) {
        return from != null && from.kind() == InputKind.TEXT && reviewed != null && reviewed.cutApart()
                ? from.reopeningTheParser()
                : from;
    }

    /// What the opening of a round that asks the parser again because the review found records cut apart
    /// ends with: what the parser is to do. Nothing where the round starts elsewhere, as it does for a chain
    /// with no parser.
    ///
    /// @param reviewed The review the round answers, or null where it answers none.
    /// @param from     Where the round starts.
    /// @return The line for the parser, or nothing.
    static List<StoredError> toTheParser(final Reviewed reviewed, final Settled from) {
        return reviewed != null && reviewed.cutApart() && from != null && from.reopen()
                ? List.of(reviewed.toTheParser())
                : List.of();
    }

    /// Decides what follows a review that was read and did not stop the session at once.
    ///
    /// - Where it passed the candidate, or was only advice and has already had its one revision, there is no
    ///   other round: empty.
    /// - Where it objected, as a gate or, the first time, as advice, there is another round: an empty reason.
    /// - Where it objected as a gate and the Learning Flow's most reviews a candidate may fail are used up, or
    ///   the session has used its most rounds, the best candidate waits for a person: that reason.
    ///
    /// Under advice the review never holds a candidate back. One revision after a blocking objection is
    /// allowed because each revision the runs measured fixed a fault the review had named; the best of the
    /// two candidates is then drafted whatever the second review says.
    ///
    /// @param doc      The Learning Flow document.
    /// @param reviewed What the review found.
    /// @param round    The round under way, from 1.
    /// @param recorder Records the session, and counts its review failures and revisions.
    /// @return Empty for no other round; an empty string for another round; otherwise why the best candidate
    ///         waits for a person.
    static Optional<String> reviseAfter(final LearningFlowDoc doc,
                                        final Reviewed reviewed,
                                        final int round,
                                        final Recorder recorder) {
        if (reviewed.objects()) {
            final int failures = ++recorder.reviewFailures;
            if (failures > doc.getMaxReviewFailures() || round >= Learning.MOST_ROUNDS) {
                return Optional.of(stillObjected(failures));
            }
            return Optional.of("");
        }
        if (reviewed.advises() && recorder.adviceRevisions < ADVICE_REVISIONS && round < Learning.MOST_ROUNDS) {
            recorder.adviceRevisions++;
            return Optional.of("");
        }
        return Optional.empty();
    }

    /// Why a candidate drafted by [Learning] waits for a person: the session could not finish, why, what the
    /// candidate still falls short on, and why each round after the first began.
    static String fellBack(final Rounds.Offered best, final Judged judged, final String why, final Rounds rounds) {
        final StringBuilder reason = new StringBuilder("the session could not finish (" + why + "), so this is "
                                                       + "its best candidate, from round " + best.round() + " of "
                                                       + rounds.round());
        if (!judged.clearsGates()) {
            reason.append("; over the whole stream it fails ").append(judged.failedGates());
        }
        if (judged.verdicts().stream().flatMap(verdict -> verdict.judgements().stream())
                .anyMatch(judgement -> judgement.setting().getCheck() == Check.MODEL_REVIEW
                                       && !judgement.metThreshold())) {
            reason.append("; the reviewing model objected to it");
        }
        if (!rounds.began().isEmpty()) {
            reason.append(". ").append(String.join(". ", rounds.began()));
        }
        return reason.append('.').toString();
    }

    /// The records a blocking objection names, as the next round opens with them: each as the parser cut it,
    /// with what the reviewed translation made of it, then the instruction to change as little as answers the
    /// objections. At most [Learning#EVIDENCE] records.
    static List<StoredError> revisionEvidence(final Learned learned,
                                                      final Input input,
                                                      final Reviewed reviewed) {
        final List<StoredError> evidence = new ArrayList<>();
        final RecordBoundary boundary = Learning.boundary(learned);
        final List<LearnedStep> transforms = Corpus.transforms(learned.chain());
        final List<String> records = Corpus.records(learned.chain(), boundary, input.data());
        for (final int number : reviewed.named(Learning.EVIDENCE)) {
            if (number >= 1 && number <= records.size()) {
                final String record = records.get(number - 1);
                evidence.add(new StoredError(Severity.ERROR, null, STAGE, "Record " + number + ", which an "
                        + "objection names. The record as the parser cut it:\n" + record
                        + "\nWhat the reviewed translation made of it:\n"
                        + Objects.requireNonNullElse(Corpus.outputFor(transforms, record, boundary), "(nothing)")));
            }
        }
        evidence.add(new StoredError(Severity.ERROR, null, STAGE, "Your previous answer is the translation that "
                + "was reviewed. Make the smallest change to it that answers each blocking objection, and keep "
                + "every other match exactly as it is: it already passed every check."));
        return evidence;
    }

    /// Whether a round stopped because the session's time or tokens ran out, which a resumed session, given
    /// its time again, would not reproduce.
    static boolean outOfBudget(final Abandoned abandoned) {
        final StopCause cause = abandoned.report() == null
                ? null
                : abandoned.report().getCause();
        return cause == StopCause.TIME_BUDGET || cause == StopCause.TOKEN_BUDGET;
    }

    /// Whether a learned chain's translation came from the exhaustion step: its transform writes marked
    /// Unknowns, which only that step may write, so a round that continues it starts there.
    static boolean fromExhaustion(final Learned learned) {
        final List<LearnedStep> transforms = Corpus.transforms(learned.chain());
        return !transforms.isEmpty()
               && NullSafe.string(transforms.getLast().configuration()).contains(LearnedUnknown.MARKER);
    }

    /// Counts things for a sentence, e.g. "1 blocking objection" or "3 blocking objections".
    static String records(final int count, final String thing) {
        return count + " " + thing + (count == 1
                ? ""
                : "s");
    }

    /// Counts records for a sentence, e.g. "1 record" or "3 records".
    static String records(final int count) {
        return records(count, "record");
    }

    /// Why a candidate waits for a person when the review, as a gate, still objects to it and the Learning
    /// Flow's most reviews a candidate may fail are used up.
    ///
    /// @param failures How many reviews failed the session's candidates.
    /// @return The reason.
    static String stillObjected(final int failures) {
        return "the reviewing model still objected after " + failures + (failures == 1
                ? " review"
                : " reviews") + "; read its objections before you approve it";
    }

    /// Adds what the checks that judged the transform only on the sample said of it. Some checks need what
    /// only the conversation has: the stream's facts (the times check), or the candidate ready to run again
    /// (the markers check). Judged over the whole stream they say nothing, and without this a person
    /// approving the translation could not tell that they ran at all. They are added to the transform's
    /// verdict, which changes neither its score, the candidate's, nor the records that fell short.
    ///
    /// @param learned The candidate.
    /// @param judged  How it was judged over the whole stream.
    /// @return The judgement, with the sample's judgements of the checks it lacked.
    static Judged withSampleChecks(final Learned learned, final Judged judged) {
        final List<LearnedStep> transforms = Corpus.transforms(learned.chain());
        if (transforms.isEmpty() || transforms.getLast().verdict() == null || judged.verdicts().isEmpty()) {
            return judged;
        }
        final Set<Check> ran = judged.verdicts().stream()
                .flatMap(verdict -> verdict.judgements().stream())
                .map(judgement -> judgement.setting().getCheck())
                .collect(Collectors.toSet());
        final List<Judgement> missing = transforms.getLast().verdict().judgements().stream()
                .filter(judgement -> !ran.contains(judgement.setting().getCheck()))
                .toList();
        if (missing.isEmpty()) {
            return judged;
        }
        // The transform's verdict, last of the chain's, holds them, with its own score unchanged
        final List<Verdict> verdicts = new ArrayList<>(judged.verdicts());
        final Verdict transform = verdicts.removeLast();
        final List<Judgement> judgements = new ArrayList<>(transform.judgements());
        judgements.addAll(missing);
        verdicts.add(new Verdict(List.copyOf(judgements), transform.score()));
        return new Judged(judged.output(), List.copyOf(verdicts), judged.score(), judged.records(),
                judged.events(), judged.diagnostics(), judged.failingRecords(), judged.held());
    }

    /// The feedback a revision opens with: what is being revised and why, then each record the person
    /// marked, as the parser cut it, with what the translation wrote for it.
    static List<StoredError> revisionOpening(final Binding revised, final List<FlaggedRecord> flagged) {
        final List<StoredError> opening = new ArrayList<>();
        final String what = revised.isDraft()
                ? "the draft translation " + revised.getPipeline().getName() + ", which is awaiting review"
                : "the translation " + revised.getPipeline().getName() + ", which is in use";
        opening.add(new StoredError(Severity.ERROR, null, STAGE, flagged.isEmpty()
                ? "Revising " + what + ". A person reviewed what it wrote for this stream; their note says "
                  + "what to change."
                : "Revising " + what + ". A person reviewed what it wrote for this stream and marked "
                  + flagged.size() + (flagged.size() == 1
                        ? " record"
                        : " records")
                  + " as translated wrongly. Every candidate must translate each of them differently, as "
                  + "their note says, and go on translating every other record correctly."));
        for (final FlaggedRecord record : flagged) {
            opening.add(new StoredError(Severity.ERROR, null, STAGE,
                    "Record " + record.number() + " was marked as translated wrongly. The record, as the parser "
                    + "cut it:\n" + record.record() + "\nWhat the translation wrote for it:\n"
                    + (record.output() == null
                            ? "(nothing)"
                            : record.output())));
        }
        return opening;
    }

    /// Words why a candidate that passed on the sample stopped when it was judged over the whole stream, and
    /// what a person can do about it. Resuming the session replays its recorded answers, so giving it more
    /// budget reproduces the same candidate; a larger sample, then editing the translation turn and running
    /// it again, is what changes the outcome.
    ///
    /// @param judged The candidate judged over the whole stream.
    /// @return The reason the session is parked.
    static String unseenShortfall(final Judged judged) {
        return "The candidate passed on the sample but failed " + judged.failedGates()
               + " over the whole stream, on records the model was not shown. Raise the sample size, then edit "
               + "the translation turn and re-run.";
    }

    /// Why a candidate falls short of its stream or of the records it is held to: a gate it failed over the
    /// stream, or a record of the corpus it does worse on than the translation that was accepted on it.
    ///
    /// @param learned   The candidate.
    /// @param candidate How it was judged over the stream.
    /// @param corpus    The records it is held to.
    /// @param bar       The bar a served record is held to.
    /// @return Why it falls short; empty where it does not.
    static Optional<String> shortOf(final Learned learned,
                                            final Judged candidate,
                                            final List<Accepted> corpus,
                                            final Scorecard bar) {
        if (!candidate.clearsGates()) {
            return Optional.of("Candidate failed " + candidate.failedGates());
        }
        final List<LearnedStep> transforms = Corpus.transforms(learned.chain());
        for (int i = 0; i < corpus.size(); i++) {
            final Accepted accepted = corpus.get(i);
            final Judged onRecord = Judging.asLearned(Judging.rerun(transforms, accepted.record(),
                    Learning.boundary(learned)), bar);
            final Optional<String> shortfall = Corpus.shortfall(accepted, onRecord.verdicts(),
                    Corpus.outputFor(transforms, accepted.record(), Learning.boundary(learned)));
            if (shortfall.isPresent()) {
                return Optional.of("Candidate " + shortfall.get() + " — " + Corpus.name(i + 1, corpus.size(),
                        accepted));
            }
        }
        return Optional.empty();
    }

    /// Judges a learned chain over the whole stream, including the records held out from the model.
    static Judged overStream(final Learned learned, final Input input, final Scorecard scorecard) {
        return withSampleChecks(learned, Judging.asLearned(Judging.rerun(learned.chain(), input.data(),
                Learning.boundary(learned)), scorecard));
    }

    /// Finds an `Unexpected` marker in what a translation made of one record.
    ///
    /// @param output The translation's output for the record.
    /// @return The marker's reason, or empty where the record was not marked unexpected.
    static Optional<String> markedUnexpected(final String output) {
        if (output == null || !output.contains(DeclaredSkips.UNEXPECTED)) {
            return Optional.empty();
        }
        try {
            final NodeList marks = ConfinedXml.document(output.strip())
                    .getElementsByTagNameNS(DeclaredSkips.NAMESPACE, DeclaredSkips.UNEXPECTED);
            return marks.getLength() == 0
                    ? Optional.empty()
                    : Optional.of(((Element) marks.item(0)).getAttribute(DeclaredSkips.REASON));
        } catch (final ParserConfigurationException | SAXException | IOException e) {
            // Output that does not parse is not a marker; the bar judges it
            return Optional.empty();
        }
    }
}
