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

import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.Records;
import stroom.learningflow.shared.Check;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/// What the line a draft waits with tells the person who approves it, beyond its score: the session's own
/// reason for waiting, where it has one, and what that person should know before reading the findings.
///
/// Run LF12-11's reviews found the line silent where it mattered. "Awaiting review, scored 1.0" stood beside a
/// review that had failed the draft with five blocking objections, because under Standard the review is
/// advice; a fallback that was nearly all placeholders read only as a score; a score below 1 never said why;
/// and records a translation rightly marked `Unexpected`, of kinds the sample did not hold, were reported as
/// records lost. Now the line says, in this order:
///
/// - that the draft is not worth approving as it stands, where most of its records are placeholders;
/// - how many of its records are placeholders, written as marked Unknowns;
/// - that the reviewing model objected to it, as advice or as a gate, unless the reason already says so;
/// - where it fails completeness, how many records are marked `Unexpected`, apart from those that made
///   nothing at all;
/// - which checks it falls short on, and how far: the reason for a score below 1, and for a check that judged
///   only the sample and so does not count towards the score;
/// - the session's own reason, such as why it fell back to an earlier round's candidate.
///
/// It says only counts and the checks' names: like the rest of the session's line, it never quotes the stream.
final class ForTheApprover {

    /// The share of records written as placeholders from which a draft is said not to be worth approving.
    static final double MOSTLY = 0.5;
    /// What is said of a draft the reviewing model objected to.
    static final String OBJECTED = "the reviewing model objected to it; read its objections before you approve it";

    private ForTheApprover() {
    }

    /// Words the reason a draft waits with.
    ///
    /// @param judged How the draft was judged over its stream, with the model's review where there was one.
    /// @param waits  The session's own reason for the draft to wait, or null where it has none.
    /// @return The reason, or null where there is nothing to say.
    static String reason(final Judged judged, final String waits) {
        final Map<Check, Double> lowest = lowest(judged);
        final List<String> said = new ArrayList<>();
        placeholders(judged, lowest).ifPresent(said::add);
        final Double review = lowest.get(Check.MODEL_REVIEW);
        if (review != null && review < 1.0 && (waits == null || !waits.contains("reviewing model"))) {
            said.add(OBJECTED);
        }
        // The checks the line explains on its own terms, which are not named again among those it falls short on
        final Set<Check> explained = EnumSet.of(Check.MODEL_REVIEW, Check.GAPS);
        final Double completeness = lowest.get(Check.COMPLETENESS);
        if (completeness != null && completeness < 1.0) {
            final Optional<String> unaccounted = unaccounted(judged);
            unaccounted.ifPresent(said::add);
            if (unaccounted.isPresent()) {
                explained.add(Check.COMPLETENESS);
            }
        }
        belowOne(lowest, explained, waits).ifPresent(said::add);
        if (waits != null && !waits.isBlank()) {
            said.add(waits);
        }
        return said.isEmpty()
                ? null
                : String.join("; ", said);
    }

    // Each check's lowest score over the steps it judged, in the order the checks are declared
    private static Map<Check, Double> lowest(final Judged judged) {
        final Map<Check, Double> lowest = new EnumMap<>(Check.class);
        judged.verdicts().stream()
                .flatMap(verdict -> verdict.judgements().stream())
                .forEach(judgement -> lowest.merge(checkOf(judgement), judgement.score().value(), Math::min));
        return lowest;
    }

    private static Check checkOf(final Judgement judgement) {
        return judgement.setting().getCheck();
    }

    // How many records are placeholders, from the share the Gaps check scores, and whether that makes the
    // draft not worth approving
    private static Optional<String> placeholders(final Judged judged, final Map<Check, Double> lowest) {
        final Double gaps = lowest.get(Check.GAPS);
        if (gaps == null || gaps >= 1.0) {
            return Optional.empty();
        }
        final double share = 1.0 - gaps;
        final String howMany = judged.records() > 0
                ? Math.max(1, Math.round(share * judged.records())) + " of " + judged.records() + " records are"
                : Math.max(1, Math.round(share * 100)) + "% of its records are";
        final String placeholders = howMany + " placeholders, written as marked Unknowns rather than translated";
        return Optional.of(share >= MOSTLY
                ? "not worth approving as it stands: " + placeholders + ", so it is a start for a person to finish"
                : placeholders);
    }

    // Records the translation marked Unexpected, of kinds it was not learned for, apart from records that made
    // nothing: the first are the translation saying what it cannot describe, the second are lost. Said only
    // where completeness falls short, since only then does a marker stand in for a record: a translation that
    // writes an event for each line of a block, and a marker for a line of a kind it does not know, writes
    // markers beside the events of records that are accounted for (LF12-15-B's AUDITD_AUSEARCH Lenient)
    private static Optional<String> unaccounted(final Judged judged) {
        final String output = judged.output();
        if (output == null || judged.records() <= 0) {
            return Optional.empty();
        }
        final int unexpected = Records.unexpected(output).size();
        final int nothing = Math.max(0, judged.records() - Records.count(output) - Records.skips(output)
                                        - unexpected);
        final List<String> said = new ArrayList<>();
        if (unexpected > 0) {
            said.add(Revisions.records(unexpected) + (unexpected == 1
                    ? " is"
                    : " are") + " marked Unexpected, of kinds it was not learned for");
        }
        if (nothing > 0) {
            said.add(Revisions.records(nothing) + " made no event and no declared skip");
        }
        return said.isEmpty()
                ? Optional.empty()
                : Optional.of(String.join(", and ", said));
    }

    // Each check that scored below 1, by name and how far. This is why the draft's score is below 1, but a
    // check that judged only the sample, such as the literals check, falls short without lowering it. Left
    // out are the checks the line has explained already (the review, which only passes or fails; Gaps, whose
    // score is only the share of placeholders; completeness where the records it misses are counted) and a
    // gate the session's reason already names with its score, e.g. "fails the gate Completeness (0.0 of 1.0)"
    private static Optional<String> belowOne(final Map<Check, Double> lowest,
                                             final Set<Check> explained,
                                             final String waits) {
        final List<String> below = lowest.entrySet().stream()
                .filter(entry -> !explained.contains(entry.getKey()))
                .filter(entry -> entry.getValue() < 1.0)
                .filter(entry -> waits == null || !waits.contains(entry.getKey().getName() + " ("))
                .map(entry -> entry.getKey().getName() + " (" + shown(entry.getValue()) + ")")
                .toList();
        return below.isEmpty()
                ? Optional.empty()
                : Optional.of("it falls short on " + String.join(", ", below));
    }

    /// A score as the line shows it: at most three decimal places, cut rather than rounded, so that a score
    /// just short of 1 never reads as 1.
    ///
    /// @param value The score, from 0 to 1.
    /// @return E.g. "0.44", "0.999" or "0".
    static String shown(final double value) {
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
    }
}
