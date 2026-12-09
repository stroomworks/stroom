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

import stroom.learningflow.learning.InputKind;
import stroom.learningflow.learning.Settled;
import stroom.learningflow.mapping.EmbeddedMapping;
import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.LearnedUnknown;
import stroom.learningflow.stage.Learning.Carried;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests what a later round, a relearning or an improvement starts its transform from, and where a later
/// round of a run starts.
class TestLearning {

    private static final String STYLESHEET = """
            <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="2.0">
              <xsl:template match="record"><Event/></xsl:template>
            </xsl:stylesheet>""";
    private static final String MAPPING = "{\"input\": \"records:2\"}";
    /// A chain whose parser was configured at step 1 and transform at step 2.
    private static final Settled SETTLED = new Settled(List.of("DSParser", "XSLTFilter"), InputKind.TEXT, null,
            null, List.of(), List.of(), List.of(), 1, 2, false);

    @Test
    void aStylesheetLearnedAsXsltIsCarriedAsItself() {
        assertThat(Carried.of(List.of(STYLESHEET))).isEqualTo(new Carried(null, STYLESHEET));
    }

    @Test
    void aStylesheetCompiledFromAMappingCarriesItsMapping() {
        final String compiled = EmbeddedMapping.embed(STYLESHEET, MAPPING);

        final Carried carried = Carried.of(List.of(compiled));

        assertThat(carried.mapping()).isEqualTo(MAPPING);
        assertThat(carried.stylesheet()).isEqualTo(compiled);
    }

    @Test
    void aCompiledStylesheetEditedByHandCarriesNoMapping() {
        // The mapping no longer describes what runs, so only the stylesheet is carried
        final String edited = EmbeddedMapping.embed(STYLESHEET, MAPPING).replace("<Event/>", "<Event><x/></Event>");

        final Carried carried = Carried.of(List.of(edited));

        assertThat(carried.mapping()).isNull();
        assertThat(carried.stylesheet()).isEqualTo(edited);
    }

    @Test
    void aStylesheetThatWritesMarkedUnknownsIsNotCarried() {
        // It came from the exhaustion step, and every other question refuses a marked Unknown
        final String admitting = STYLESHEET.replace("<Event/>",
                "<Event><EventDetail>" + LearnedUnknown.markup("audit") + "</EventDetail></Event>");

        assertThat(Carried.of(List.of(admitting))).isEqualTo(Carried.NOTHING);
    }

    @Test
    void theLastOfSeveralIsTheTransforms() {
        final String first = STYLESHEET.replace("<Event/>", "<First/>");

        assertThat(Carried.of(Arrays.asList(null, first, STYLESHEET)).stylesheet()).isEqualTo(STYLESHEET);
        assertThat(Carried.of(List.of())).isEqualTo(Carried.NOTHING);
    }

    @Test
    void aLaterRoundStartsAtTheTransformWhereTheTransformFellShort() {
        final Judged judged = judged(Check.CONFORMANCE, 0.5);

        assertThat(Learning.startingFrom(SETTLED, judged)).isSameAs(SETTLED);
    }

    @Test
    void aLaterRoundStartsAtTheParserWhereTheParserFellShort() {
        // What the parser reads, and its records being whole, are the parser's; so are records lost before
        // any could be judged
        for (final Judged judged : List.of(judged(Check.COVERAGE, 0.5), judged(Check.WHOLENESS, 0.5),
                new Judged(null, List.of(), 0.0, 12, null, List.of()))) {
            assertThat(Learning.startingFrom(SETTLED, judged).reopen()).describedAs(judged.toString()).isTrue();
        }
        assertThat(Learning.startingFrom(SETTLED, judged(Check.COVERAGE, 1.0)).reopen())
                .describedAs("a gate that passed is no one's shortfall")
                .isFalse();
    }

    @Test
    void aRunThatHasSettledNothingStartsAtTheFirstStep() {
        assertThat(Learning.startingFrom(null, judged(Check.CONFORMANCE, 0.5))).isNull();
        // A chain without a parser has none to reopen
        final Settled noParser = new Settled(List.of("XSLTFilter"), InputKind.XML, null, null, List.of(),
                List.of(), List.of(), -1, 1, false);
        assertThat(Learning.startingFrom(noParser, judged(Check.COVERAGE, 0.5)).reopen()).isFalse();
    }

    // A judgement whose one verdict scores a gate at the value given, against a passing value of 1.0
    private static Judged judged(final Check check, final double value) {
        final Judgement judgement = new Judgement(new CheckSetting(check, CheckState.GATE, 1.0, null),
                new Score(check, value, List.of()));
        return new Judged(null, List.of(Verdict.of(List.of(judgement))), value, 12, null, List.of());
    }
}
