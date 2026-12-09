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
import stroom.learningflow.shared.SupervisorAttempt;
import stroom.util.shared.NullSafe;

import java.util.ArrayList;
import java.util.List;

/// The words of the *Before you approve* section on the Learning Status tab, which links a draft translation
/// to everything a person needs to look at before approving it: stepping through it, the stream it learned
/// from, the documents it is made of, and what the checks found when it was judged again. It is a plain class
/// so that the wording can be tested without a browser.
public final class DraftReview {

    /// The link that steps through the draft with the stream it learned from.
    public static final String STEP = "Step through it with the stream it learned from";
    /// Said in place of [#STEP] where the draft can't be stepped through on its own.
    public static final String NOT_STEPPABLE = "It can't be stepped through on its own: it reads XML or JSON, "
                                               + "and its pipeline is given a parser only while it runs.";

    /// The fold that shows what the checks found.
    public static final String FINDINGS = "What the checks found";
    /// Said while what the checks said when it was learned is read.
    public static final String READING = "Reading what the checks said…";
    /// Said above what the checks said when the translation was learned.
    public static final String AS_LEARNED_NOTE = "What the checks said when this translation was learned.";
    /// Said above what the checks said, for a run that wrote no translation, such as one that parked, gave up
    /// or kept the translation in use: what they said is about the last candidate it judged.
    public static final String LAST_JUDGED_NOTE = "What the checks said about the last candidate this run "
                                                  + "judged. It wrote no translation.";
    /// The link that judges the translation again, by today's checks.
    public static final String JUDGE_AGAIN = "Judge it again with today's checks";
    /// The same link once it has been judged again, which goes back to what the checks said when it was
    /// learned.
    public static final String AS_LEARNED = "Show what the checks said when it was learned";
    /// Said while the draft is being judged again.
    public static final String JUDGING = "Judging it again over the stream it learned from…";
    /// Said above what the checks found when it was judged again, since it was worked out just now rather than
    /// when it was learned.
    public static final String FINDINGS_NOTE = "Judged again just now over the stream it learned from, by the "
                                               + "Learning Flow's checks as they are now and against today's "
                                               + "regression set, so it can differ from the scores above.";
    /// Said where no check had anything to say.
    public static final String NOTHING_FOUND = "None of the checks had anything to say about it.";
    /// Said under the scores where a check fell short, since what it said is folded away.
    public static final String FELL_SHORT = "Open What the checks found to read what the checks it fell short of "
                                            + "said.";
    /// What the line saying a run is awaiting review starts with, as the server words it
    /// (`Sessions.reason`), before its score and any reason it waits.
    static final String AWAITING_REVIEW = "Awaiting review, scored ";
    /// What heads what the reviewing model said, among what the checks found.
    public static final String REVIEW_HEADING = "What the reviewing model said";
    /// What is said above what the reviewing model said, so that it is weighed as what it is.
    public static final String MODEL_OPINION = "This is a model's opinion of what the events mean, read from the "
                                               + "records it was shown. It is not a check of the data: weigh it "
                                               + "beside the scores.";

    private DraftReview() {
        // Static utility
    }

    /// The checks that had something to say, in the order a person deciding should read them: what fell
    /// short first (gates, then advice), then what passed but still said something, such as records
    /// declared skipped, advice before gates, since advice is said nowhere else.
    ///
    /// @param findings What each check found, or null for none.
    /// @return Those with something to say, in reading order.
    public static List<CheckFinding> ordered(final List<CheckFinding> findings) {
        final List<CheckFinding> ordered = new ArrayList<>();
        // What the reviewing model said comes first, as the one reading of what the translation means
        for (final CheckFinding finding : NullSafe.list(findings)) {
            if (finding.getCheck() == Check.MODEL_REVIEW && !finding.getFindings().isEmpty()) {
                ordered.add(finding);
            }
        }
        addWhere(ordered, findings, false, CheckState.GATE);
        addWhere(ordered, findings, false, CheckState.ADVICE);
        addWhere(ordered, findings, true, CheckState.ADVICE);
        addWhere(ordered, findings, true, CheckState.GATE);
        return ordered;
    }

    /// Says what to open *What the checks found* for, under the scores: what the checks it fell short of
    /// said, or, where it fell short of none, what the checks that passed with a note said.
    ///
    /// @param results The translation's result on each check, or null for none.
    /// @return The hint, or null where no check fell short or said anything.
    public static String hint(final List<CheckResult> results) {
        if (Evidence.fellShort(results)) {
            return FELL_SHORT;
        }
        final List<String> noted = Evidence.noted(results);
        if (noted.isEmpty()) {
            return null;
        }
        return Evidence.names(noted) + " passed, but said something. Open What the checks found to read "
               + (noted.size() == 1
                ? "it."
                : "what they said.");
    }

    /// Whether *What the checks found* opens by itself when a run is shown: where advice fell short or said
    /// something, since advice never stops a translation being put to use and is said nowhere else, and
    /// wherever a reviewing model said something, since what it said is read first.
    ///
    /// @param run The run shown, or null.
    /// @return Whether to open it.
    public static boolean opensItself(final SupervisorAttempt run) {
        if (!findingsWanted(run)) {
            return false;
        }
        for (final CheckResult result : run.getEvidence()) {
            if (result.getCheck() == Check.MODEL_REVIEW && result.hasSaid()) {
                return true;
            }
            if (result.getState() == CheckState.ADVICE && (!result.isMet() || result.hasSaid())) {
                return true;
            }
        }
        return false;
    }

    /// Why a run's draft waits for a person where its Learning Flow would otherwise have approved it, e.g.
    /// "learned from 3 records, fewer than the Learning Flow's minimum of 10, so a person approves it".
    ///
    /// @param run The run shown, or null.
    /// @return The reason, or null where it waits only because its Learning Flow is in review mode.
    public static String waitsBecause(final SupervisorAttempt run) {
        if (run == null || run.getStatus() != AttemptStatus.AWAITING_REVIEW || run.getDecision() == null
            || !run.getDecision().startsWith(AWAITING_REVIEW)) {
            return null;
        }
        // The score is a number, so the first colon after it starts the reason
        final String after = run.getDecision().substring(AWAITING_REVIEW.length());
        final int colon = after.indexOf(": ");
        return colon < 0 || after.substring(colon + 2).isBlank()
                ? null
                : after.substring(colon + 2).strip();
    }

    /// The heading of what one check found, e.g. "Event times are plausible: advice it fell short of".
    ///
    /// @param finding What the check found.
    /// @return The heading.
    public static String findingHeading(final CheckFinding finding) {
        if (finding.getCheck() == Check.MODEL_REVIEW) {
            return REVIEW_HEADING + (finding.isMet()
                    ? ": it passed the translation"
                    : ": it objected to the translation") + (finding.getState() == CheckState.GATE
                    ? ", as a gate"
                    : ", as advice");
        }
        final String name = PlainWords.checkName(finding.getCheck());
        if (finding.getState() == CheckState.GATE) {
            return name + (finding.isMet()
                    ? ": a gate it passed"
                    : ": a gate it fell short of");
        }
        return name + (finding.isMet()
                ? ": advice it met"
                : ": advice it fell short of");
    }

    /// Says how many more things a check found than are listed, e.g. "And 5 more."
    ///
    /// @param more How many more.
    /// @return The line, or null if there are none.
    public static String more(final int more) {
        return more <= 0
                ? null
                : "And " + more + " more.";
    }

    /// Says what a check's findings are, above them, where they need saying: that what the reviewing model
    /// said is a model's opinion, not a measure of the data.
    ///
    /// @param finding What one check found.
    /// @return The note, or null for a check whose findings need none.
    public static String findingNote(final CheckFinding finding) {
        return finding.getCheck() == Check.MODEL_REVIEW
                ? MODEL_OPINION
                : null;
    }

    private static void addWhere(final List<CheckFinding> ordered,
                                 final List<CheckFinding> findings,
                                 final boolean met,
                                 final CheckState state) {
        for (final CheckFinding finding : NullSafe.list(findings)) {
            if (!finding.getFindings().isEmpty() && finding.isMet() == met && finding.getState() == state
                && finding.getCheck() != Check.MODEL_REVIEW) {
                ordered.add(finding);
            }
        }
    }

    /// Whether what the checks said can be asked for about a run: it was judged, so there are scores to
    /// explain and what was said about them was kept. The server may still refuse, to someone who may not
    /// view data, and says why.
    ///
    /// @param run The run shown, or null.
    /// @return Whether to offer *What the checks found*.
    public static boolean findingsWanted(final SupervisorAttempt run) {
        return run != null && !NullSafe.isEmptyCollection(run.getEvidence());
    }

    /// Says whose judgement the stored findings of a run are: the translation it wrote, or, where it wrote
    /// none, the last candidate it judged.
    ///
    /// @param run The run shown, or null.
    /// @return [#AS_LEARNED_NOTE] or [#LAST_JUDGED_NOTE].
    public static String asLearnedNote(final SupervisorAttempt run) {
        return run != null && run.getBindingUuid() != null
                ? AS_LEARNED_NOTE
                : LAST_JUDGED_NOTE;
    }

    /// Whether a run's translation can be judged again by today's checks: its draft while that waits for
    /// review, or the translation it put to use. Either way it must have learned from a stream, to be judged
    /// over it again, and been judged. The server may still refuse, e.g. where a later run has replaced what
    /// this one put to use, and says why.
    ///
    /// @param run The run shown, or null.
    /// @return Whether to offer [#JUDGE_AGAIN].
    public static boolean judgingAgainWanted(final SupervisorAttempt run) {
        return findingsWanted(run)
               && (run.getStatus() == AttemptStatus.AWAITING_REVIEW || run.getStatus() == AttemptStatus.PROMOTED)
               && run.getBindingUuid() != null
               && run.getInputId() != null;
    }

    /// Whether a run has a draft waiting for someone to approve or reject it, which is when the section is
    /// shown.
    ///
    /// @param run The run shown, or null.
    /// @return Whether it is waiting for review with a draft to look at.
    public static boolean isWanted(final SupervisorAttempt run) {
        return run != null
               && run.getStatus() == AttemptStatus.AWAITING_REVIEW
               && run.getBindingUuid() != null;
    }

    /// The link that opens the stream a draft learned from, e.g. "Open the stream it learned from (1234)".
    ///
    /// @param streamId The stream's id, or null if the run learned from none.
    /// @return The link's text, or null if there is no stream to open.
    public static String stream(final Long streamId) {
        return streamId == null
                ? null
                : "Open the stream it learned from (" + streamId + ")";
    }

    /// The name of one of the documents a draft is made of, or what kind of document it is where it has none.
    ///
    /// @param document The document.
    /// @return Its name.
    public static String document(final DocRef document) {
        return NullSafe.isBlankString(document.getName())
                ? "Unnamed " + kind(document.getType())
                : document.getName();
    }

    /// The text of a link to one of the documents a draft is made of, saying what kind of document it opens,
    /// e.g. "Open the XSLT FIREWALL-2".
    ///
    /// @param document The document.
    /// @return The link's text.
    public static String openDocument(final DocRef document) {
        return "Open the " + kind(document.getType()) + " " + document(document);
    }

    /// What kind of document a type is, in words a person reading the Learning Status tab would use.
    ///
    /// @param type The document type, e.g. `TextConverter`.
    /// @return E.g. "text converter"; the type itself for a type with no plainer name.
    public static String kind(final String type) {
        if (type == null) {
            return "document";
        }
        return switch (type) {
            case "Pipeline" -> "pipeline";
            case "TextConverter" -> "text converter";
            case "XSLT" -> "XSLT";
            default -> type;
        };
    }
}
