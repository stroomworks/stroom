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
import stroom.learningflow.shared.CheckFinding;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests how what each check said about a translation is gathered for a person deciding whether to approve it.
class TestFindings {

    private static final CheckSetting LITERALS = CheckSetting.of(Check.LITERALS, CheckState.ADVICE);
    private static final CheckSetting COMPILE = CheckSetting.of(Check.COMPILE, CheckState.GATE);
    private static final CheckSetting COMPLETENESS = CheckSetting.of(Check.COMPLETENESS, CheckState.GATE);

    /// Advice that fell short says what it found, and a check that passed may still have something to say,
    /// such as how many records were declared skipped. The checks come in the order they are declared.
    @Test
    void eachCheckSaysWhatItFoundAndWhetherItWasMet() {
        final List<CheckFinding> findings = Findings.of(List.of(Verdict.of(List.of(
                judged(LITERALS, 0.0, "The year 2023 is written into the stylesheet."),
                judged(COMPLETENESS, 1.0, "12 of 400 records were declared skipped."),
                judged(COMPILE, 1.0)))));

        assertThat(findings).containsExactly(
                new CheckFinding(Check.COMPILE, CheckState.GATE, true, List.of(), 0),
                new CheckFinding(Check.COMPLETENESS, CheckState.GATE, true,
                        List.of("12 of 400 records were declared skipped."), 0),
                new CheckFinding(Check.LITERALS, CheckState.ADVICE, false,
                        List.of("The year 2023 is written into the stylesheet."), 0));
    }

    /// A check that judged several steps is met only if it was met on each, and says each thing once.
    @Test
    void aCheckJudgingSeveralStepsIsGatheredAcrossThem() {
        final List<CheckFinding> findings = Findings.of(List.of(
                Verdict.of(List.of(judged(LITERALS, 1.0))),
                Verdict.of(List.of(judged(LITERALS, 0.0, "The zone Europe/London is written in.",
                        "The year 2023 is written in."))),
                Verdict.of(List.of(judged(LITERALS, 0.0, "The year 2023 is written in.")))));

        assertThat(findings).containsExactly(new CheckFinding(Check.LITERALS, CheckState.ADVICE, false,
                List.of("The zone Europe/London is written in.", "The year 2023 is written in."), 0));
    }

    /// A check that fails on many records lists the first of what it said and counts the rest, so the tab
    /// stays readable.
    @Test
    void aLongListIsCutWithTheRestCounted() {
        final String[] said = IntStream.rangeClosed(1, Findings.MOST_FINDINGS + 5)
                .mapToObj(record -> "Record " + record + "'s time is a year out.")
                .toArray(String[]::new);

        final CheckFinding times = Findings.of(List.of(Verdict.of(List.of(
                judged(CheckSetting.of(Check.TIMES, CheckState.ADVICE), 0.5, said))))).get(0);

        assertThat(times.getFindings()).hasSize(Findings.MOST_FINDINGS)
                .startsWith("Record 1's time is a year out.");
        assertThat(times.getMore()).isEqualTo(5);
    }

    /// A finding can quote a long record, and findings are kept with the session, so each is cut. Two long
    /// findings that start alike are still two things said.
    @Test
    void aLongFindingIsCutButCountedAsItWas() {
        final String start = "Record 3 reads " + "x".repeat(Findings.LONGEST);

        final CheckFinding literals = Findings.of(List.of(Verdict.of(List.of(
                judged(LITERALS, 0.5, start + " one", start + " two", "Short."))))).get(0);

        assertThat(literals.getFindings()).hasSize(3);
        assertThat(literals.getFindings().get(0))
                .hasSize(Findings.LONGEST)
                .startsWith("Record 3 reads xxx")
                .endsWith(Findings.CUT);
        assertThat(literals.getFindings().get(2)).isEqualTo("Short.");
        assertThat(Findings.said(literals)).isEqualTo(3);
    }

    /// A character that is two chars in Java, such as an emoji, is never cut in half where a finding is cut.
    @Test
    void aCutNeverSplitsACharacter() {
        final int end = Findings.LONGEST - Findings.CUT.length();
        final String finding = "x".repeat(end - 1) + Character.toString(0x1F600) + "y".repeat(10);

        final String cut = Findings.of(List.of(Verdict.of(List.of(judged(LITERALS, 0.5, finding)))))
                .get(0).getFindings().get(0);

        assertThat(cut).isEqualTo("x".repeat(end - 1) + Findings.CUT);
        assertThat(Character.isHighSurrogate(cut.charAt(cut.length() - 2))).isFalse();
    }

    /// What a check said is counted whether it is listed or not.
    @Test
    void whatACheckSaidIsCountedListedOrNot() {
        final String[] said = IntStream.rangeClosed(1, Findings.MOST_FINDINGS + 5)
                .mapToObj(record -> "Record " + record + "'s time is a year out.")
                .toArray(String[]::new);

        final CheckFinding times = Findings.of(List.of(Verdict.of(List.of(
                judged(CheckSetting.of(Check.TIMES, CheckState.ADVICE), 0.5, said))))).get(0);

        assertThat(Findings.said(times)).isEqualTo(Findings.MOST_FINDINGS + 5);
    }

    @Test
    void nothingJudgedFindsNothing() {
        assertThat(Findings.of(List.of())).isEmpty();
        assertThat(Findings.of(null)).isEmpty();
        assertThat(Findings.of(List.of(Verdict.of(List.of(judged(LITERALS, 0.0, " ", ""))))).get(0).getFindings())
                .describedAs("blank messages say nothing")
                .isEmpty();
    }

    private static Judgement judged(final CheckSetting setting, final double score, final String... said) {
        final List<StoredError> diagnostics = new ArrayList<>();
        for (final String message : said) {
            diagnostics.add(new StoredError(Severity.WARNING, null, new ElementId("Scorecard"), message));
        }
        return new Judgement(setting, new Score(setting.getCheck(), score, diagnostics));
    }
}
