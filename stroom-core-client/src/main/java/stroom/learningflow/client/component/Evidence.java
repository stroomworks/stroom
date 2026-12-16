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

import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckResult;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.SupervisorAttempt;
import stroom.util.shared.NullSafe;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/// Builds the text that the Learning Status tab shows about how a new translation was judged, for a person
/// deciding whether to approve it. There is one line per check, gates first and then advice, and a line
/// saying who approved or rejected it, and when. It is a plain class so that the wording can be tested
/// without a browser.
public final class Evidence {

    private Evidence() {
        // Static utility
    }

    /// Describes how a translation did on each check that judged it, gates before advice. Each line says
    /// what it scored and whether that reached the check's threshold, e.g. "Compiles: 100%, a gate it passed".
    ///
    /// @param results The translation's result on each check, or null for none.
    /// @return One line per result; empty if there are no results.
    public static List<String> lines(final List<CheckResult> results) {
        final List<String> lines = new ArrayList<>();
        if (results == null) {
            return lines;
        }
        for (final CheckResult result : results) {
            if (result.getState() == CheckState.GATE) {
                lines.add(line(result));
            }
        }
        for (final CheckResult result : results) {
            if (result.getState() != CheckState.GATE) {
                lines.add(line(result));
            }
        }
        return lines;
    }

    /// The question asked before a draft is approved. It names every check that fell short, gates before
    /// advice, so that nothing that counted against the draft is approved without being seen, and then every
    /// check that passed but said something.
    ///
    /// @param results The draft's result on each check, or null for none.
    /// @return The question, e.g. "Approve this translation? It fell short of 1 piece of advice: Event times
    ///         are plausible. It is put to use for this feed, ..."
    public static String approveQuestion(final List<CheckResult> results) {
        final List<CheckResult> checks = new ArrayList<>();
        CheckResult review = null;
        for (final CheckResult result : NullSafe.list(results)) {
            if (result.getCheck() == Check.MODEL_REVIEW) {
                review = result;
            } else {
                checks.add(result);
            }
        }
        final List<String> gates = shortOf(checks, true);
        final List<String> advice = shortOf(checks, false);
        final StringBuilder question = new StringBuilder("Approve this translation?");
        if (!gates.isEmpty()) {
            question.append(" It fell short of ").append(count(gates.size(), "gate", "gates")).append(": ")
                    .append(String.join(", ", gates)).append('.');
        }
        if (!advice.isEmpty()) {
            question.append(gates.isEmpty()
                            ? " It fell short of "
                            : " It also fell short of ")
                    .append(count(advice.size(), "piece of advice", "pieces of advice")).append(": ")
                    .append(String.join(", ", advice)).append('.');
        }
        final List<String> noted = noted(checks);
        if (!noted.isEmpty()) {
            question.append(' ').append(names(noted)).append(noted.size() == 1
                    ? " passed with a note."
                    : " passed with notes.");
        }
        if (review != null) {
            question.append(' ').append(reviewed(review));
        }
        return question.append(" It is put to use for this feed, and every stream that waited for it is tried ")
                .append("again.")
                .toString();
    }

    /// Says what the reviewing model made of a translation, e.g. "The reviewing model passed it, with 2
    /// comments.".
    ///
    /// @param review The translation's result on the model's review.
    /// @return The sentence.
    static String reviewed(final CheckResult review) {
        final int said = review.getSaid();
        final String comments = said == 0
                ? ""
                : ", with " + count(said, "comment", "comments");
        return review.isMet()
                ? "The reviewing model passed it" + comments + "."
                // Not "objected": a review that could not be done did not pass it either
                : "The reviewing model did not pass it: read what it said first.";
    }

    /// Whether a translation fell short of any check, gate or advice.
    ///
    /// @param results The translation's result on each check, or null for none.
    /// @return Whether any check wasn't met.
    public static boolean fellShort(final List<CheckResult> results) {
        return !shortOf(results, true).isEmpty() || !shortOf(results, false).isEmpty();
    }

    /// The plain names of the checks a translation met but that still said something about it, such as the
    /// records it declared skipped, gates before advice.
    ///
    /// @param results The translation's result on each check, or null for none.
    /// @return Their names, in that order; empty for none.
    public static List<String> noted(final List<CheckResult> results) {
        final List<String> names = new ArrayList<>();
        if (results == null) {
            return names;
        }
        for (final CheckResult result : results) {
            if (result.isMet() && result.hasSaid() && result.getState() == CheckState.GATE) {
                names.add(PlainWords.checkName(result.getCheck()));
            }
        }
        for (final CheckResult result : results) {
            if (result.isMet() && result.hasSaid() && result.getState() != CheckState.GATE) {
                names.add(PlainWords.checkName(result.getCheck()));
            }
        }
        return names;
    }

    /// Joins names as a person would list them, e.g. "Completeness, Yield and Event times are plausible".
    ///
    /// @param names The names; at least one.
    /// @return The list in words.
    static String names(final List<String> names) {
        if (names.size() == 1) {
            return names.get(0);
        }
        return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }

    /// Describes who approved or rejected a run's translation, and when, e.g.
    /// "Approved by jo, 23 Nov 2026 10:12".
    ///
    /// @param run    The learning run, or null.
    /// @param format Formats a time in milliseconds in the user's preferred date format.
    /// @return The line, or null if nobody has reviewed the translation.
    public static String reviewed(final SupervisorAttempt run, final Function<Long, String> format) {
        if (run == null || run.getReviewedBy() == null) {
            return null;
        }
        final String decided = run.getStatus() == AttemptStatus.REJECTED
                ? "Rejected"
                : "Approved";
        return decided + " by " + run.getReviewedBy() + (run.getReviewedTimeMs() == null
                ? ""
                : ", " + format.apply(run.getReviewedTimeMs()));
    }

    // The plain names of the gates, or of the advice, that fell short
    private static List<String> shortOf(final List<CheckResult> results, final boolean gates) {
        final List<String> names = new ArrayList<>();
        if (results == null) {
            return names;
        }
        for (final CheckResult result : results) {
            if (!result.isMet() && (result.getState() == CheckState.GATE) == gates) {
                names.add(PlainWords.checkName(result.getCheck()));
            }
        }
        return names;
    }

    private static String count(final int count, final String one, final String many) {
        return count == 1
                ? "1 " + one
                : count + " " + many;
    }

    private static String line(final CheckResult result) {
        if (result.getCheck() == Check.MODEL_REVIEW) {
            // It passes or fails, so a percentage would say nothing more
            return reviewLine(result);
        }
        final String scored = PlainWords.checkName(result.getCheck()) + ": "
                              + PlainWords.percent(result.getScore());
        final String noted = result.isMet() && result.hasSaid()
                ? ", with a note"
                : "";
        if (result.getState() == CheckState.GATE) {
            return scored + (result.isMet()
                    ? ", a gate it passed"
                    : ", a gate it fell short of, needing " + PlainWords.percent(result.getThreshold()))
                   + noted + failingEvents(result);
        }
        return scored + (result.isMet()
                ? ", advice it met"
                : ", advice it fell short of, which asks for " + PlainWords.percent(result.getThreshold()))
               + noted + failingEvents(result);
    }

    private static String reviewLine(final CheckResult result) {
        final String name = PlainWords.checkName(result.getCheck());
        final String noted = result.hasSaid()
                ? ", with " + count(result.getSaid(), "comment", "comments")
                : "";
        if (result.getState() == CheckState.GATE) {
            return name + (result.isMet()
                    ? ": passed, a gate"
                    : ": not passed, a gate it fell short of") + noted;
        }
        return name + (result.isMet()
                ? ": passed, as advice"
                : ": not passed, advice it fell short of") + noted;
    }

    /// Says which events fell short of a check, by where they were in the translation's output, so that a
    /// person can find them in the stream, e.g. "; events 21, 22 and 30 of its output fell short, and 4
    /// more". Only their positions are kept, never their text.
    ///
    /// @param result The translation's result on one check.
    /// @return The words to add to the check's line, or an empty string where no event fell short.
    static String failingEvents(final CheckResult result) {
        final List<Integer> listed = result.getFailingRecords();
        if (listed.isEmpty()) {
            return "";
        }
        final List<String> positions = new ArrayList<>();
        for (final Integer position : listed) {
            positions.add(String.valueOf(position));
        }
        final String which = positions.size() == 1
                ? "; event " + positions.get(0)
                : "; events " + String.join(", ", positions.subList(0, positions.size() - 1)) + " and "
                  + positions.get(positions.size() - 1);
        final int more = result.getFailing() - listed.size();
        return which + " of its output fell short" + (more > 0
                ? ", and " + more + " more"
                : "");
    }
}
