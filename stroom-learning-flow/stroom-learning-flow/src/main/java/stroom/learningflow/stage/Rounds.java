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

import stroom.learningflow.learning.Outcome.Learned;
import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.StopReport;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/// What the rounds of one session have learned so far: the best candidate any of them wrote, why each round
/// after the first began, and what the last round fell short on, so that a session neither parks while it
/// holds a candidate that passed on its sample nor goes round again on the same evidence.
///
/// A round is one walk of the flow over the sample. A session goes round again when its candidate passed on
/// the sample but fell short over the whole stream, or when a model's review objected to it. Each candidate
/// a round learns is offered here as it is judged.
///
/// The best candidate is, in order: one that clears every gate over the stream; then the one with fewer of
/// the review's blocking objections; then fewer records written as marked Unknowns; then fewer records of the
/// stream that fell short; then the higher score; and of two alike, the later, which was learned with more
/// evidence.
final class Rounds {

    /// The order of candidates, worst first.
    private static final Comparator<Offered> BETTER = Comparator
            .comparing(Offered::clear)
            .thenComparing(Comparator.comparingInt(Offered::objections).reversed())
            .thenComparingDouble(Offered::kept)
            .thenComparing(Comparator.comparingInt(Offered::shortOn).reversed())
            .thenComparingDouble(offered -> offered.judged().score())
            .thenComparingInt(Offered::round);

    private final List<String> began = new ArrayList<>();
    /// The records of the stream each round was shown beyond the sample, by round, each list holding those of
    /// that round and every round before it.
    private final Map<Integer, List<String>> heldBy = new HashMap<>();
    private Offered best;
    private Shortfall last;
    private int round = 1;

    /// Offers a round's candidate, as it was judged. It becomes the best where it is no worse than the best so
    /// far. A candidate offered again in the same round, once it has been reviewed, replaces the offer before.
    ///
    /// @param learned The candidate.
    /// @param judged  How it was judged over the stream, with its review where it has had one.
    /// @param clear   Whether it clears every gate over the stream, and every record it is held to.
    void offer(final Learned learned, final Judged judged, final boolean clear) {
        final Offered offered = new Offered(learned, judged, clear, objections(judged), kept(judged),
                judged.failingRecords().size(), round);
        if (best == null || best.round() == round || BETTER.compare(offered, best) >= 0) {
            best = offered;
        }
    }

    /// Records that another round begins, and why.
    ///
    /// @param why Why the last round's candidate was not taken, e.g. "its candidate failed the Yield gate
    ///            over the whole stream".
    void begin(final String why) {
        round++;
        began.add("Round " + round + " began because " + why);
    }

    /// Records what a round's candidate fell short on over the stream, and says whether that is what the
    /// round before fell short on: the same gates, on the same records. Another round would then be shown the
    /// same evidence, and would most likely end the same way.
    ///
    /// @param failed  The checks whose gates the candidate failed.
    /// @param records The records it fell short on, as the next round would be shown them.
    /// @return Whether the round before fell short in the same way.
    boolean repeats(final Set<Check> failed, final List<String> records) {
        final Shortfall shortfall = new Shortfall(Set.copyOf(failed), List.copyOf(records));
        final boolean same = shortfall.equals(last);
        last = shortfall;
        return same;
    }

    /// Adds records of the stream the round under way is shown beyond the sample, which every later candidate
    /// is held to as well.
    ///
    /// @param records The records, each as the parser cut it.
    void held(final List<String> records) {
        final List<String> all = new ArrayList<>(held());
        all.addAll(records);
        heldBy.put(round, List.copyOf(all));
    }

    /// @return The records the round under way is held to beyond the sample: those of every round so far.
    List<String> held() {
        return heldBy(round);
    }

    /// The records a round's candidate was learned for beyond the sample, which go into the corpus with it:
    /// those shown to that round and the rounds before it, not those of later rounds, which it may not
    /// translate.
    ///
    /// @param round The round, from 1.
    /// @return The records.
    List<String> heldBy(final int round) {
        for (int each = round; each >= 1; each--) {
            final List<String> records = heldBy.get(each);
            if (records != null) {
                return records;
            }
        }
        return List.of();
    }

    /// @return The best candidate so far; empty before any round has learned one.
    Optional<Offered> best() {
        return Optional.ofNullable(best);
    }

    /// @return The number of the round under way, from 1.
    int round() {
        return round;
    }

    /// @return Why each round after the first began, a line each.
    List<String> began() {
        return List.copyOf(began);
    }

    /// Adds why each round after the first began to a stop report's evidence.
    ///
    /// @param report The report, or null where the stop has none.
    /// @return The report with the rounds added; the report itself where there was only one round.
    StopReport into(final StopReport report) {
        if (report == null || began.isEmpty()) {
            return report;
        }
        final List<String> details = new ArrayList<>(report.getDetails());
        details.addAll(began);
        return new StopReport(report.getCause(), report.getStep(), report.getError(), details,
                report.getSuggestions());
    }

    /// The share of records a candidate translated rather than wrote as marked Unknowns, as the gaps check
    /// scores it; 1.0 where the check did not run.
    private static double kept(final Judged judged) {
        return judged.verdicts().stream()
                .flatMap(verdict -> verdict.judgements().stream())
                .filter(judgement -> judgement.setting().getCheck() == Check.GAPS)
                .mapToDouble(judgement -> judgement.score().value())
                .min()
                .orElse(1.0);
    }

    /// Counts the blocking objections of a candidate's review, where the review failed it: each is kept as an
    /// error ([ModelReview#reviewed]). A review that, as a gate, could not be done is kept as one error too,
    /// so that a candidate the review passed is preferred to one it could not read.
    private static int objections(final Judged judged) {
        int count = 0;
        for (final Verdict verdict : judged.verdicts()) {
            for (final Judgement judgement : verdict.judgements()) {
                if (judgement.setting().getCheck() == Check.MODEL_REVIEW && !judgement.metThreshold()) {
                    count += (int) judgement.score().diagnostics().stream()
                            .map(StoredError::getSeverity)
                            .filter(severity -> Objects.equals(severity, Severity.ERROR))
                            .count();
                }
            }
        }
        return count;
    }


    // --------------------------------------------------------------------------------


    /// A candidate a round learned, as it was judged.
    ///
    /// @param learned    The candidate.
    /// @param judged     How it was judged over the stream, with its review where it has had one.
    /// @param clear      Whether it clears every gate over the stream and every record it is held to.
    /// @param objections How many of its review's objections held it back.
    /// @param kept       The share of records it translated rather than wrote as marked Unknowns.
    /// @param shortOn    How many records of the stream fell short of the bar under it.
    /// @param round      The round that learned it, from 1.
    record Offered(Learned learned, Judged judged, boolean clear, int objections, double kept, int shortOn,
                   int round) {

        /// @return Whether a model has reviewed it, or tried to.
        boolean reviewed() {
            return judged.verdicts().stream()
                    .flatMap(verdict -> verdict.judgements().stream())
                    .anyMatch(judgement -> judgement.setting().getCheck() == Check.MODEL_REVIEW);
        }
    }

    /// What a round's candidate fell short on over the stream.
    private record Shortfall(Set<Check> failed, List<String> records) {

    }
}
