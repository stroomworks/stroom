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

import stroom.docref.DocRef;
import stroom.learningflow.extraction.ExtractionCorpus.Golden;
import stroom.learningflow.scenario.QuestionMatcher;
import stroom.learningflow.scenario.Scenarios;
import stroom.learningflow.scenario.Script;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.learningflow.shared.ReviewedRecord;
import stroom.pipeline.shared.PipelineDoc;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/// Tests replaying a translation record by record for a person reviewing it ([RecordReviews], through
/// [Stage#review]), and grouping what it made of them by mapping ([RecordMappings]).
///
/// The translation learned here writes `Logoff` for every record whose action isn't `logon`, which is the
/// fault a person reviewing it is there to see: a failed logon becomes a valid event that says something
/// false, and every check passes it.
class TestRecordReviews {

    private static final String FEED = "DOOR-ACCESS";
    private static final String XSLT = Scenarios.resource("csv-logon.xsl");
    private static final Golden CSV = Scenarios.corpus("001_csv_with_header");
    private static final String FAILED = "2020-06-17T08:15:00.000Z,amy,office,failed";
    private static final String BAD_TIME = "yesterday,ann,office,logon";
    /// The same stylesheet, but declaring a skip for a heartbeat rather than writing an event for it.
    private static final String SKIPS_HEARTBEATS = XSLT.replace("""
              <xsl:template match="record">""", """
              <xsl:template match="record[data[@name='what']/@value = 'heartbeat']">
                <Skipped xmlns="learningflow:skips" reason="a heartbeat"/>
              </xsl:template>

              <xsl:template match="record">""");

    @Test
    void eachRecordIsShownAsItArrivedBesideWhatItBecame() {
        final Scenarios scenarios = new Scenarios();
        final Binding bound = learn(scenarios, XSLT);

        final Stage.Review review = scenarios.stage(document -> null, scenarios.learnerBindings)
                .review(doc(), bound, stream(2L, CSV.input().strip() + "\n" + FAILED + "\n"), false);

        assertThat(review.refusal()).isNull();
        assertThat(review.complete()).isTrue();
        assertThat(review.records()).extracting(ReviewedRecord::getNumber).containsExactly(1, 2, 3, 4, 5, 6, 7);
        final ReviewedRecord failed = review.records().get(6);
        assertThat(failed.getInput())
                .describedAs("the line as it arrived, since the Data Splitter says where it split each record")
                .isEqualTo(FAILED);
        assertThat(failed.isAsReceived()).isTrue();
        assertThat(failed.getOutput())
                .describedAs("its own event and no other record's")
                .contains("<Action>Logoff</Action>")
                .contains("amy")
                .doesNotContain("fred");
        assertThat(failed.getOutcome()).isEqualTo(RecordOutcome.EVENT);
        assertThat(failed.getEvents()).isEqualTo(1);
        assertThat(failed.getShortfalls())
                .describedAs("valid, and false: no check catches it, which is why a person reads it")
                .isEmpty();
        assertThat(failed.getSeenByAi())
                .describedAs("not known: this isn't the stream it learned from")
                .isNull();
    }

    /// The fault is one row among the stream's mappings, not one record among many: six logons share a row,
    /// and the failed logon written as a logoff has its own.
    @Test
    void theRecordWrittenWronglyIsAMappingOfItsOwn() {
        final Scenarios scenarios = new Scenarios();
        final Binding bound = learn(scenarios, XSLT);

        final Stage.Review review = scenarios.stage(document -> null, scenarios.learnerBindings)
                .review(doc(), bound, stream(2L, CSV.input().strip() + "\n" + FAILED + "\n"), false);
        final RecordMappings.Mapped mapped = RecordMappings.group(review.records());

        assertThat(mapped.mappings())
                .extracting(ReviewedMapping::getTypeId, ReviewedMapping::getSchemaAction,
                        ReviewedMapping::getEventOutcome, ReviewedMapping::getRecords)
                .containsExactly(
                        tuple("logon", "Authenticate / Logon", "Success", 6),
                        tuple("failed", "Authenticate / Logoff", "Success", 1));
        final ReviewedMapping logoff = mapped.mappings().get(1);
        assertThat(logoff.getExamples()).containsExactly(7);
        assertThat(logoff.getSeenByAi()).isNull();
        assertThat(mapped.mappings().get(0).getExamples())
                .describedAs("at most three records go to the AI for a mapping")
                .containsExactly(1, 2, 3);
        assertThat(review.records())
                .filteredOn(record -> mapped.isOf(record, logoff.getKey()))
                .extracting(ReviewedRecord::getNumber)
                .containsExactly(7);
    }

    @Test
    void theRecordsTheAiWasShownAreMarkedOnTheStreamItLearnedFrom() {
        final Scenarios scenarios = new Scenarios();
        final Binding bound = learn(scenarios, XSLT);

        final Stage.Review review = scenarios.stage(document -> null, scenarios.learnerBindings)
                .review(doc().copy().heldOutFraction(0.5).build(), bound, stream(1L, CSV.input()), true);

        assertThat(review.records()).hasSize(6);
        assertThat(review.records().get(0).getSeenByAi()).isTrue();
        assertThat(review.records().get(5).getSeenByAi())
                .describedAs("half the records are held out, so the last was never shown")
                .isFalse();
        final ReviewedMapping logons = RecordMappings.group(review.records()).mappings().get(0);
        assertThat(logons.getSeenByAi())
                .describedAs("the mapping counts the records of it the AI was shown")
                .isEqualTo((int) review.records().stream()
                        .filter(record -> Boolean.TRUE.equals(record.getSeenByAi()))
                        .count())
                .isLessThan(logons.getRecords());
        assertThat(logons.seen()).isEqualTo(ReviewedMapping.SEEN_SOME);
        assertThat(logons.getExamples())
                .describedAs("those it wasn't shown are sent first")
                .allSatisfy(number -> assertThat(review.records().get(number - 1).getSeenByAi()).isFalse());
    }

    @Test
    void aDeclaredSkipIsShownWithItsReason() {
        final Scenarios scenarios = new Scenarios();
        final Binding bound = learn(scenarios, SKIPS_HEARTBEATS);

        final Stage.Review review = scenarios.stage(document -> null, scenarios.learnerBindings)
                .review(doc(), bound, stream(2L, CSV.input().strip() + "\n"
                                                 + "2020-06-17T08:16:00.000Z,-,door,heartbeat\n"), false);

        final ReviewedRecord heartbeat = review.records().get(6);
        assertThat(heartbeat.getOutcome()).isEqualTo(RecordOutcome.SKIPPED);
        assertThat(heartbeat.getEvents()).isZero();
        assertThat(heartbeat.getSkipReason()).isEqualTo("a heartbeat");
        final ReviewedMapping skipped = RecordMappings.group(review.records()).mappings().get(1);
        assertThat(skipped.getOutcome()).isEqualTo(RecordOutcome.SKIPPED);
        assertThat(skipped.action()).isEqualTo("Skipped: a heartbeat");
        assertThat(skipped.getTypeId()).isNull();
        assertThat(skipped.getExamples()).containsExactly(7);
    }

    @Test
    void aRecordWhoseOutputFallsShortNamesTheCheck() {
        final Scenarios scenarios = new Scenarios();
        final Binding bound = learn(scenarios, XSLT);
        // Reviewed under a Learning Flow that holds the output to the schema, which a time that isn't a time
        // fails
        final LearningFlowDoc strict = doc().copy()
                .checks(List.of(new CheckSetting(Check.CONFORMANCE, CheckState.GATE, 1.0, null)))
                .build();

        final Stage.Review review = scenarios.stage(document -> null, scenarios.learnerBindings)
                .review(strict, bound, stream(2L, CSV.input().strip() + "\n" + BAD_TIME + "\n"), false);

        assertThat(review.records().get(0).getShortfalls()).isEmpty();
        assertThat(review.records().get(6).getShortfalls()).containsExactly(Check.CONFORMANCE.getDisplayValue());
        final ReviewedMapping logons = RecordMappings.group(review.records()).mappings().get(0);
        assertThat(logons.getRecords())
                .describedAs("a logon with a bad time is still a logon")
                .isEqualTo(7);
        assertThat(logons.getFellShort()).isEqualTo(1);
        assertThat(logons.getShortfalls()).containsExactly(Check.CONFORMANCE.getDisplayValue());
        assertThat(logons.checks()).isEqualTo(ReviewedMapping.CHECKS_SHORT);
    }

    @Test
    void onlyWholeRecordsAreShownFromTheStartOfALongStream() {
        final Scenarios scenarios = new Scenarios();
        final Binding bound = learn(scenarios, XSLT);
        // The stream is longer than what is held in memory, whose last line may have been cut short
        final String held = CSV.input().strip() + "\n2020-06-17T08:15:00.000Z,amy,off";
        final Input longer = new Input(2L, FEED, "Raw Events", Map.of(), held, "pipeline-1",
                () -> new ByteArrayInputStream(held.getBytes(StandardCharsets.UTF_8)), null);

        final Stage.Review review = scenarios.stage(document -> null, scenarios.learnerBindings)
                .review(doc(), bound, longer, false);

        assertThat(review.complete()).isFalse();
        assertThat(review.records()).hasSize(6);
        assertThat(review.records())
                .extracting(ReviewedRecord::getInput)
                .doesNotContain("2020-06-17T08:15:00.000Z,amy,off");
    }

    @Test
    void aTranslationWhosePipelineHasGoneSaysSo() {
        final Scenarios scenarios = new Scenarios();
        final Binding gone = Binding.builder()
                .uuid("gone")
                .pipeline(new DocRef(PipelineDoc.TYPE, "no-such-fragment", "gone"))
                .build();

        final Stage.Review review = scenarios.stage(document -> null, scenarios.learnerBindings)
                .review(doc(), gone, stream(2L, CSV.input()), false);

        assertThat(review.records()).isEmpty();
        assertThat(review.refusal()).contains("has been deleted");
    }

    // Learns a translation from the CSV stream with the stylesheet given, and returns its binding
    private static Binding learn(final Scenarios scenarios, final String stylesheet) {
        final Script learning = scenarios.script(CSV.configuration(), stylesheet)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(CSV.configuration()))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(stylesheet));
        scenarios.process(learning, doc(), stream(1L, CSV.input())).learned();
        return scenarios.learnerBindings.forLearner(Scenarios.LEARNER).get(0);
    }

    // The Learning Flow the translations are learned and reviewed under
    private static LearningFlowDoc doc() {
        return Scenarios.document()
                .uuid("doc-1")
                .name("door-access")
                .learningMode(LearningMode.AUTOMATIC)
                .allowedElements(List.of("DSParser", "XSLTFilter"))
                .minRecordsToLearn(1)
                .checks(List.of(
                        new CheckSetting(Check.COMPILE, CheckState.GATE, 1.0, null),
                        CheckSetting.of(Check.COVERAGE, CheckState.OFF),
                        CheckSetting.of(Check.YIELD, CheckState.OFF),
                        CheckSetting.of(Check.WHOLENESS, CheckState.GATE),
                        CheckSetting.of(Check.CONFORMANCE, CheckState.OFF),
                        CheckSetting.of(Check.QUALITY, CheckState.OFF),
                        CheckSetting.of(Check.RULES, CheckState.OFF),
                        CheckSetting.of(Check.PRESERVATION, CheckState.GATE),
                        CheckSetting.of(Check.FIDELITY, CheckState.GATE),
                        CheckSetting.of(Check.REGRESSION, CheckState.GATE)))
                .build();
    }

    private static Input stream(final long id, final String data) {
        return new Input(id, FEED, "Raw Events", Map.of("Format", "CSV"), data, "pipeline-1");
    }
}
