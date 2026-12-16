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

import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.ReviewStream;
import stroom.learningflow.shared.ReviewStreamRole;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.learningflow.shared.ReviewedRecord;
import stroom.util.shared.NullSafe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/// The words the **Review** tab ([ReviewTab]) shows: what each translation and stream is, how many mappings are
/// listed, what each mapping is and what the checks and the AI made of it, what a record became, which mappings
/// are marked, and what sending them asks for. Kept apart from the tab so that they can be tested without a
/// browser.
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
        return "Stream " + stream.getStreamId() + role(stream);
    }

    /// Says how many mappings are listed and how many records they came from, and that only the start of the
    /// stream is shown, where that is so.
    ///
    /// @param page     The page shown.
    /// @param filtered Whether a quick filter is applied.
    /// @return The sentence.
    public static String summary(final RecordReviewPage page, final boolean filtered) {
        if (page == null) {
            return "";
        }
        final int mappings = NullSafe.list(page.getMappings()).size();
        final String counted = PlainWords.count(mappings, "mapping")
                               + (filtered
                ? (mappings == 1
                        ? " matches"
                        : " match")
                  + " the filter, from "
                : " from ")
                               + PlainWords.count(page.getTotal(), "record") + ".";
        return !page.isComplete()
                ? counted + " " + SHORT_OF_THE_END
                : counted;
    }

    /// @param mapping A mapping.
    /// @return Its TypeId, or nothing where it has none.
    public static String typeId(final ReviewedMapping mapping) {
        return NullSafe.string(mapping.getTypeId());
    }

    /// @param mapping A mapping.
    /// @return Whether its events succeeded, or nothing where it became no event.
    public static String outcome(final ReviewedMapping mapping) {
        return NullSafe.string(mapping.getEventOutcome());
    }

    /// Says whether the AI was shown the mapping's records when it learned the translation: all of them, some
    /// (and how many of how many), or none; or nothing, where the stream isn't the one it learned from.
    ///
    /// @param mapping A mapping.
    /// @return The words.
    public static String seen(final ReviewedMapping mapping) {
        if (mapping.getSeenByAi() == null) {
            return "";
        }
        final int seen = mapping.getSeenByAi();
        if (seen == 0) {
            return "No";
        }
        if (seen >= mapping.getRecords()) {
            return mapping.getRecords() == 1
                    ? "Yes"
                    : "Yes, all " + PlainWords.number(mapping.getRecords());
        }
        return "Some, " + PlainWords.number(seen) + " of " + PlainWords.number(mapping.getRecords());
    }

    /// @param mapping A mapping.
    /// @return What the checks found short in its records, every check named, or that they found nothing.
    public static String checks(final ReviewedMapping mapping) {
        if (mapping.getFellShort() == 0) {
            return ReviewedMapping.CHECKS_PASSED;
        }
        return ReviewedMapping.CHECKS_SHORT + " on " + PlainWords.count(mapping.getFellShort(), "record") + ": "
               + String.join(", ", mapping.getShortfalls());
    }

    /// Names a mapping in a sentence: what its records became, whether they failed, and its TypeId.
    ///
    /// @param mapping A mapping.
    /// @return The name, e.g. "Authenticate / Logon, failed (TypeId 4625)".
    public static String name(final ReviewedMapping mapping) {
        final StringBuilder name = new StringBuilder(mapping.action());
        if (mapping.getEventOutcome() != null && mapping.getEventOutcome().contains("Failure")) {
            name.append(", ").append(mapping.getEventOutcome());
        }
        if (mapping.getTypeId() != null) {
            name.append(" (TypeId ").append(mapping.getTypeId()).append(")");
        }
        return name.toString();
    }

    /// The heading of the mapping selected: its name and how many records it is.
    ///
    /// @param mapping The mapping.
    /// @return The words.
    public static String heading(final ReviewedMapping mapping) {
        return name(mapping) + ": " + PlainWords.count(mapping.getRecords(), "record");
    }

    /// What a record became, in a few words, where it became no event: why it was skipped, or that it became
    /// nothing.
    ///
    /// @param record The record.
    /// @return The words; the output as written where it became an event.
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
        return NullSafe.string(record.getOutput());
    }

    /// @param record The record.
    /// @return Its number, and what the checks found short in what it became, or that they found nothing.
    public static String recordHeading(final ReviewedRecord record) {
        final List<String> shortfalls = NullSafe.list(record.getShortfalls());
        final String checks;
        if (shortfalls.isEmpty()) {
            checks = record.getProblem() == null
                    ? "Passed"
                    : "Error";
        } else {
            checks = "Fell short: " + String.join(", ", shortfalls);
        }
        return "Record " + record.getNumber() + " · " + checks;
    }

    /// Lists the mappings marked as wrong, every one by name, or says how to mark one.
    ///
    /// @param marked The mappings marked.
    /// @return The sentence.
    public static String marked(final Collection<ReviewedMapping> marked) {
        if (marked.isEmpty()) {
            return "No mappings marked. Tick each mapping it got wrong.";
        }
        final List<String> names = new ArrayList<>();
        marked.forEach(mapping -> names.add(name(mapping)));
        final String listed = "Marked as wrong: " + PlainWords.list(names) + ".";
        return marked.size() > ReviewedMapping.MOST_MARKED
                ? listed + " Send at most " + ReviewedMapping.MOST_MARKED + " at once."
                : listed;
    }

    /// @param draft  Whether the translation is a draft awaiting review.
    /// @param marked How many mappings are marked.
    /// @return The words on the button that sends them.
    public static String send(final boolean draft, final int marked) {
        final String with = marked == 0
                ? " with the note"
                : " with " + PlainWords.count(marked, "mapping");
        return (draft
                ? "Send back"
                : "Improve")
               + with;
    }

    /// The question asked before sending: which records the AI is shown for each mapping, and what becomes of
    /// the translation.
    ///
    /// @param draft  Whether the translation is a draft awaiting review.
    /// @param marked The mappings marked.
    /// @param noted  Whether there is a note.
    /// @return The question.
    public static String confirm(final boolean draft, final Collection<ReviewedMapping> marked, final boolean noted) {
        final StringBuilder question = new StringBuilder(draft
                ? "Send this draft back to be revised? "
                : "Ask for this translation to be improved? ");
        if (marked.isEmpty()) {
            question.append("The AI is given your note");
        } else {
            final List<String> shown = new ArrayList<>();
            marked.forEach(mapping -> shown.add(records(mapping.getExamples()) + " (" + name(mapping) + ")"));
            question.append("The AI is shown ")
                    .append(PlainWords.list(shown))
                    .append(", and what it wrote for each")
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

    // Names records by number, in order, every one: "record 3", "records 3 and 7", "records 3, 7 and 12"
    private static String records(final Collection<Integer> numbers) {
        final List<String> sorted = new ArrayList<>();
        for (final Integer number : new TreeSet<>(numbers)) {
            sorted.add(String.valueOf(number));
        }
        return (sorted.size() == 1
                ? "record "
                : "records ")
               + PlainWords.list(sorted);
    }

    // How a stream bears on the translation, after its id
    private static String role(final ReviewStream stream) {
        final ReviewStreamRole role = stream.getRole();
        if (role == null) {
            return "";
        }
        switch (role) {
            case LEARNED_FROM:
                return ", which it learned from";
            case WAITING:
                return ", which waits for it";
            default:
                return ", which it translated";
        }
    }
}
