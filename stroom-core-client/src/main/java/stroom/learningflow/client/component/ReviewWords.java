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

import stroom.learningflow.shared.RecordFilter;
import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.ReviewStream;
import stroom.learningflow.shared.ReviewStreamRole;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedRecord;
import stroom.learningflow.shared.ReviseRequest;
import stroom.util.shared.NullSafe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/// The words the **Review** tab ([ReviewTab]) shows: what each translation and stream is, how many records are
/// shown, what each record became, which records are marked, and what sending them asks for. Kept apart from the
/// tab so that they can be tested without a browser.
public final class ReviewWords {

    /// The most of a stream that is replayed, in words: the part held in memory.
    static final String SHORT_OF_THE_END = "Only the start of this stream is shown: the whole records within its "
                                           + "first 64 KiB.";

    private ReviewWords() {
        // Static utility
    }

    /// @param translation A translation that may be reviewed.
    /// @return What it is: the draft awaiting review, or the translation in use.
    public static String translation(final ReviewTranslation translation) {
        if (translation == null) {
            return "";
        }
        return translation.isDraft()
                ? "Draft awaiting review"
                : "Translation in use";
    }

    /// @param stream A stream that may be reviewed.
    /// @return Its id, and how it bears on the translation.
    public static String stream(final ReviewStream stream) {
        if (stream == null) {
            return "";
        }
        final ReviewStreamRole role = stream.getRole();
        if (role == null) {
            return "Stream " + stream.getStreamId();
        }
        switch (role) {
            case LEARNED_FROM:
                return "Stream " + stream.getStreamId() + ", which it learned from";
            case WAITING:
                return "Stream " + stream.getStreamId() + ", which waits for it";
            default:
                return "Stream " + stream.getStreamId() + ", which it translated";
        }
    }

    /// Says how many records are shown, and that only the start of the stream is, where that is so.
    ///
    /// @param page   The page shown.
    /// @param filter The filter chosen.
    /// @return The sentence.
    public static String summary(final RecordReviewPage page, final RecordFilter filter) {
        if (page == null) {
            return "";
        }
        final int total = page.getTotal();
        final int shown = page.getShown();
        final String counted;
        if (filter == null || filter == RecordFilter.ALL) {
            counted = PlainWords.count(total, "record") + ".";
        } else {
            // The filter chosen is shown beside it, so only the counts are said
            counted = PlainWords.number(shown) + " of " + PlainWords.count(total, "record") + " shown.";
        }
        return !page.isComplete()
                ? counted + " " + SHORT_OF_THE_END
                : counted;
    }

    /// What a record became, in a few words, for its row: its events as written, why it was skipped, or that it
    /// became nothing.
    ///
    /// @param record The record.
    /// @return The words.
    public static String output(final ReviewedRecord record) {
        final RecordOutcome outcome = record.getOutcome();
        if (outcome == null || outcome == RecordOutcome.NOTHING) {
            return record.getProblem() != null
                    ? "Nothing: " + record.getProblem()
                    : "Nothing";
        }
        if (outcome == RecordOutcome.SKIPPED) {
            return record.getSkipReason() == null
                    ? "Skipped"
                    : "Skipped: " + record.getSkipReason();
        }
        return oneLine(record.getOutput());
    }

    /// @param record The record.
    /// @return What the checks found short in what it became, or that they found nothing.
    public static String checks(final ReviewedRecord record) {
        final List<String> shortfalls = NullSafe.list(record.getShortfalls());
        if (shortfalls.isEmpty()) {
            return record.getProblem() == null
                    ? "Passed"
                    : "Error";
        }
        return "Fell short: " + String.join(", ", shortfalls);
    }

    /// @param seenByAi Whether the AI was shown the record; null where it isn't known.
    /// @return Yes, No, or nothing where it isn't known.
    public static String seen(final Boolean seenByAi) {
        if (seenByAi == null) {
            return "";
        }
        return seenByAi
                ? "Yes"
                : "No";
    }

    /// Lists the records marked as translated wrongly, every one by number, or says how to mark one.
    ///
    /// @param marked The numbers of the records marked.
    /// @return The sentence.
    public static String marked(final Collection<Integer> marked) {
        if (marked.isEmpty()) {
            return "No records marked. Tick each record it translated wrongly.";
        }
        final String listed = (marked.size() == 1
                ? "Record "
                : "Records ")
                              + list(marked) + " marked as translated wrongly.";
        return marked.size() > ReviseRequest.MOST_RECORDS
                ? listed + " Send at most " + ReviseRequest.MOST_RECORDS + " at once."
                : listed;
    }

    /// @param draft  Whether the translation is a draft awaiting review.
    /// @param marked How many records are marked.
    /// @return The words on the button that sends them.
    public static String send(final boolean draft, final int marked) {
        final String with = marked == 0
                ? " with the note"
                : " with " + PlainWords.count(marked, "record");
        return (draft
                ? "Send back"
                : "Improve")
               + with;
    }

    /// The question asked before sending: what the AI is shown, and what becomes of the translation.
    ///
    /// @param draft  Whether the translation is a draft awaiting review.
    /// @param marked The numbers of the records marked.
    /// @param noted  Whether there is a note.
    /// @return The question.
    public static String confirm(final boolean draft, final Collection<Integer> marked, final boolean noted) {
        final StringBuilder question = new StringBuilder(draft
                ? "Send this draft back to be revised? "
                : "Ask for this translation to be improved? ");
        if (marked.isEmpty()) {
            question.append("The AI is given your note");
        } else {
            question.append("The AI is shown ")
                    .append(marked.size() == 1
                            ? "record "
                            : "records ")
                    .append(list(marked))
                    .append(" and what it wrote for each")
                    .append(noted
                            ? ", with your note"
                            : "");
        }
        question.append(draft
                ? ". The draft stays awaiting review until a revision passes its checks, which then replaces it."
                : ". This translation goes on translating until a revision is approved.");
        if (noted) {
            question.append(" Your note is kept for every question asked about this feed from now on.");
        }
        return question.toString();
    }

    // Lists numbers in order, every one: "3", "3 and 7", "3, 7 and 12"
    private static String list(final Collection<Integer> numbers) {
        final List<String> sorted = new ArrayList<>();
        for (final Integer number : new TreeSet<>(numbers)) {
            sorted.add(String.valueOf(number));
        }
        if (sorted.size() == 1) {
            return sorted.get(0);
        }
        return String.join(", ", sorted.subList(0, sorted.size() - 1)) + " and " + sorted.get(sorted.size() - 1);
    }

    // Puts markup on one line for a grid cell, dropping the whitespace between elements
    private static String oneLine(final String markup) {
        return markup == null
                ? ""
                : markup.replaceAll(">\\s+<", "><").trim();
    }
}
