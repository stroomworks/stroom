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
import stroom.learningflow.scoring.Score;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestForTheApprover {

    private static final String EVENT = "<Event/>";
    private static final String UNEXPECTED = "<Unexpected xmlns=\"learningflow:skips\" reason=\"a new kind\"/>";
    private static final String SKIPPED = "<Skipped xmlns=\"learningflow:skips\" reason=\"a header\"/>";

    @Test
    void aDraftThatPassedEveryCheckHasNothingToSay() {
        assertThat(ForTheApprover.reason(judged(events(5), 5, met(Check.COMPILE), met(Check.GAPS)), null))
                .isNull();
    }

    @Test
    void aFailedAdvisoryReviewIsSaid() {
        // LF12-11's AUDITD Standard drafts read "Awaiting review, scored 1.0" beside a review that had failed
        // them with five blocking objections, because under Standard the review is advice
        final Judged judged = judged(events(5), 5, met(Check.COMPILE),
                judgement(Check.MODEL_REVIEW, CheckState.ADVICE, 0.0));

        assertThat(ForTheApprover.reason(judged, null)).isEqualTo(ForTheApprover.OBJECTED);
        assertThat(ForTheApprover.reason(judged, "the reviewing model still objected after 3 reviews; read its "
                                                 + "objections before you approve it"))
                .describedAs("said once, where the session's reason already says it")
                .isEqualTo("the reviewing model still objected after 3 reviews; read its objections before you "
                           + "approve it");
    }

    @Test
    void theShareOfPlaceholdersIsSaidAndMostlyPlaceholdersIsNotWorthApproving() {
        // Gaps scores one less the share of records written as marked Unknowns
        assertThat(ForTheApprover.reason(judged(events(30), 30, judgement(Check.GAPS, CheckState.ADVICE,
                1.0 - 3.0 / 30)), null))
                .describedAs("Gaps scores only the share of placeholders, which is said already")
                .isEqualTo("3 of 30 records are placeholders, written as marked Unknowns rather than translated");
        assertThat(ForTheApprover.reason(judged(events(30), 30, judgement(Check.GAPS, CheckState.ADVICE,
                1.0 - 28.0 / 30)), null))
                .describedAs("LF12-11's NETFILTER A Standard fallback, all but two records placeholders")
                .isEqualTo("not worth approving as it stands: 28 of 30 records are placeholders, written as "
                           + "marked Unknowns rather than translated, so it is a start for a person to finish");
    }

    @Test
    void recordsMarkedUnexpectedAreToldApartFromRecordsThatMadeNothing() {
        // LF12-15-A's AUDITD_AUSEARCH drafts marked six records of kinds the sample did not hold Unexpected;
        // the line said only that Completeness failed
        final String output = "<Events>" + EVENT.repeat(19) + UNEXPECTED.repeat(6) + SKIPPED + "</Events>";
        final Judged judged = judged(output, 27, judgement(Check.COMPLETENESS, CheckState.GATE, 0.0));

        assertThat(ForTheApprover.reason(judged, "over the whole stream it fails the gate Completeness (0.0 of 1.0)"))
                .isEqualTo("6 records are marked Unexpected, of kinds it was not learned for, and 1 record made no "
                           + "event and no declared skip; over the whole stream it fails the gate Completeness "
                           + "(0.0 of 1.0)");
        assertThat(ForTheApprover.reason(judged(output.replace(UNEXPECTED.repeat(6), UNEXPECTED), 21,
                judgement(Check.COMPLETENESS, CheckState.GATE, 0.0)), null))
                .describedAs("one Unexpected, nothing lost")
                .isEqualTo("1 record is marked Unexpected, of kinds it was not learned for");
    }

    @Test
    void markersBesideTheEventsOfRecordsAccountedForAreNotCountedAsRecords() {
        // LF12-15-B's AUDITD_AUSEARCH Lenient wrote an event for each line of a block, and a marker for a line
        // of a kind it did not know: every record made an event, so completeness was met, and the markers are
        // lines, not records
        final String output = "<Events>" + EVENT.repeat(27) + UNEXPECTED.repeat(6) + "</Events>";

        assertThat(ForTheApprover.reason(judged(output, 27, judgement(Check.COMPLETENESS, CheckState.GATE, 1.0)),
                null)).isNull();
    }

    @Test
    void aScoreBelowOneSaysWhichChecksMadeIt() {
        // LF12-11's NETFILTER C Strict read "Awaiting review, scored 0.965" without why: Quality advice at 0.44
        final Judged judged = judged(events(5), 5, met(Check.COMPILE),
                judgement(Check.QUALITY, CheckState.ADVICE, 0.44),
                judgement(Check.TIMES, CheckState.ADVICE, 0.99995));

        assertThat(ForTheApprover.reason(judged, null))
                .isEqualTo("it falls short on Extraction quality (0.44), Event times are plausible (0.999)");
    }

    @Test
    void aCheckJudgedOnSeveralStepsIsShownAtItsLowest() {
        final List<Verdict> verdicts = List.of(
                Verdict.of(List.of(judgement(Check.QUALITY, CheckState.ADVICE, 0.8))),
                Verdict.of(List.of(judgement(Check.QUALITY, CheckState.ADVICE, 0.5))));

        assertThat(ForTheApprover.reason(new Judged(events(5), verdicts, 0.9, 5, null, List.of()), null))
                .isEqualTo("it falls short on Extraction quality (0.5)");
    }

    @Test
    void theSessionsOwnReasonComesLast() {
        final Judged judged = judged(events(5), 5, judgement(Check.MODEL_REVIEW, CheckState.ADVICE, 0.0),
                judgement(Check.QUALITY, CheckState.ADVICE, 0.6));

        assertThat(ForTheApprover.reason(judged, "learned from 5 records, fewer than the Learning Flow's minimum"))
                .isEqualTo(ForTheApprover.OBJECTED + "; it falls short on Extraction quality (0.6); learned "
                           + "from 5 records, fewer than the Learning Flow's minimum");
    }

    @Test
    void aScoreIsCutNotRounded() {
        assertThat(ForTheApprover.shown(0.99995)).isEqualTo("0.999");
        assertThat(ForTheApprover.shown(0.44)).isEqualTo("0.44");
        assertThat(ForTheApprover.shown(0.0)).isEqualTo("0");
    }

    private static Judged judged(final String output, final int records, final Judgement... judgements) {
        return new Judged(output, List.of(Verdict.of(new ArrayList<>(List.of(judgements)))), 1.0, records, null,
                List.of());
    }

    private static String events(final int count) {
        return "<Events>" + EVENT.repeat(count) + "</Events>";
    }

    private static Judgement met(final Check check) {
        return judgement(check, CheckState.GATE, 1.0);
    }

    private static Judgement judgement(final Check check, final CheckState state, final double value) {
        return new Judgement(new CheckSetting(check, state, 1.0, null), new Score(check, value, List.of()));
    }
}
