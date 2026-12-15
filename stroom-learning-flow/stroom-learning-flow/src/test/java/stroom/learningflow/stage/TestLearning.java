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
import stroom.learningflow.learning.ReviewReply;
import stroom.learningflow.learning.ReviewReply.Objection;
import stroom.learningflow.learning.Settled;
import stroom.learningflow.mapping.EmbeddedMapping;
import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.LearnedUnknown;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.stage.Learning.Carried;
import stroom.learningflow.stage.ModelReview.Reviewed;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests what a later round, a relearning or an improvement starts its transform from, where a later round
/// of a run starts, and when a session's budget leaves no room for its review.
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
    void aReviewIsNotAskedOnceTheSessionsTimeOrTokensAreSpent() {
        // The review's own check: a scripted session cannot reach it, as the conversation checks the same
        // budgets after its last answer and the scenario clock does not move while the candidate is judged
        final LearningFlowDoc doc = LearningFlowDoc.builder()
                .uuid("doc-1")
                .name("door-access")
                .attemptBudgetMs(1_000L)
                .tokenBudget(100L)
                .build();

        assertThat(Learning.budgetSpent(doc, 1_000L, 100L, 0L, 0L))
                .describedAs("all of it spent, and no more, still allows the review")
                .isEmpty();
        assertThat(Learning.budgetSpent(doc, 1_001L, 0L, 0L, 0L))
                .contains("the session's time was spent before it could be asked");
        assertThat(Learning.budgetSpent(doc, 0L, 101L, 0L, 0L))
                .contains("the session's tokens were spent before it could be asked");
        assertThat(Learning.budgetSpent(doc, 1_500L, 150L, 500L, 50L))
                .describedAs("what a person granted is added to each")
                .isEmpty();
        assertThat(Learning.budgetSpent(doc.copy().tokenBudget(0L).build(), 0L, 1_000_000L, 0L, 0L))
                .describedAs("a token budget of zero is no limit")
                .isEmpty();
        assertThat(Learning.budgetSpent(doc.copy().tokenBudget(null).build(), 0L, 1_000_000L, 0L, 0L))
                .isEmpty();
    }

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

    @Test
    void aLaterRoundStartsAtTheParserWhereTheReviewFoundRecordsCutApart() {
        // A translation reads one record at a time, so only the parser can join lines that belong together
        final Judged judged = judged(Check.MODEL_REVIEW, 0.0);
        final Reviewed cutApart = reviewed(Map.of(3, 1, 4, 1));

        assertThat(Revisions.cutApart(Learning.startingFrom(SETTLED, judged), cutApart).reopen()).isTrue();
        assertThat(Revisions.cutApart(Learning.startingFrom(SETTLED, judged), reviewed(Map.of(3, 2, 4, 1))).reopen())
                .describedAs("record 3 made two events: the translation's to put right")
                .isFalse();
        assertThat(Revisions.cutApart(Learning.startingFrom(SETTLED, judged), null).reopen())
                .describedAs("no review")
                .isFalse();
        assertThat(Revisions.cutApart(Learning.startingFrom(null, judged), cutApart)).isNull();
        assertThat(Revisions.toTheParser(cutApart, Revisions.cutApart(SETTLED, cutApart))).hasSize(1);
        assertThat(Revisions.toTheParser(cutApart, SETTLED))
                .describedAs("the round starts at the transform, so the parser is told nothing")
                .isEmpty();
    }

    @Test
    void recordsCutApartInXmlDoNotReopenTheParser() {
        // The split step chose the records of XML or JSON, and a later round does not ask it again
        final Settled xml = new Settled(List.of("XMLParser", "XSLTFilter"), InputKind.XML, null, null, List.of(),
                List.of(), List.of(), 0, 1, false);

        assertThat(Revisions.cutApart(Learning.startingFrom(xml, judged(Check.MODEL_REVIEW, 0.0)),
                reviewed(Map.of(3, 1, 4, 1))).reopen()).isFalse();
    }

    // A failed review whose one blocking objection says record 3's event belongs with record 4's, with the
    // events each record made
    private static Reviewed reviewed(final Map<Integer, Integer> events) {
        return ModelReview.reviewed(CheckSetting.of(Check.MODEL_REVIEW, CheckState.GATE), new ReviewReply(true, "",
                List.of(new Objection(3, 1, "grouping", true, "One login is written as two events.",
                        List.of(4))), 0, 0), 1, events);
    }

    // A judgement whose one verdict scores a gate at the value given, against a passing value of 1.0
    private static Judged judged(final Check check, final double value) {
        final Judgement judgement = new Judgement(new CheckSetting(check, CheckState.GATE, 1.0, null),
                new Score(check, value, List.of()));
        return new Judged(null, List.of(Verdict.of(List.of(judgement))), value, 12, null, List.of());
    }
}
