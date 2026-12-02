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

package stroom.learningflow.mapping;

import stroom.learningflow.mapping.ComparisonHarness.Arm;
import stroom.learningflow.mapping.ComparisonHarness.Feed;
import stroom.learningflow.mapping.ComparisonHarness.Judged;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Checks the comparison harness without a model, so that the live comparison spends nothing on a broken
/// harness: every feed is read into records, both worked examples pass the judge in their own arm, and a
/// known-good mapping passes and a broken one fails with feedback.
class TestComparisonHarness {

    private static final Feed VPN = new Feed("vpn", List.of(ComparisonHarness.EXAMPLE_RECORD,
            ComparisonHarness.EXAMPLE_RECORD.replace("CONNECT", "DISCONNECT").replace("OK", "FAIL")), null);

    @Test
    void everyFeedIsReadIntoSeveralRecords() {
        for (final Feed feed : ComparisonHarness.feeds()) {
            assertThat(feed.records()).as(feed.name()).hasSizeGreaterThan(2);
        }
    }

    /// A feed with reference events has one record per reference event, so that each record the model is
    /// shown is a whole record, not one field of it.
    @Test
    void aFeedWithReferenceEventsHasOneRecordPerEvent() {
        for (final Feed feed : ComparisonHarness.feeds()) {
            if (feed.reference() != null) {
                assertThat(feed.records()).as(feed.name()).hasSize(ComparisonHarness.cores(
                        feed.referenceText()).size());
            }
        }
    }

    /// The demo feed's date and time are separate fields, joined by the mapping's time and read in the one
    /// form both settle on, which must make the reference events' times.
    @Test
    void aMappingJoiningADateAndATimeMatchesTheDemoFeedsReferenceEvents() {
        final Feed feed = ComparisonHarness.feeds().stream()
                .filter(candidate -> candidate.name().equals("demo-csv-records"))
                .findFirst()
                .orElseThrow();

        final String mapping = ComparisonHarness.resource(
                "/stroom/learningflow/mapping/corpus/demo-csv-records.mapping.json");
        final Judged judged = ComparisonHarness.judge(Arm.MAPPING, feed, fenced(mapping));

        assertThat(judged.feedback()).isEmpty();
        assertThat(judged.valid()).isTrue();
        assertThat(ComparisonHarness.matchesReference(feed, judged.stylesheet())).contains(true);
    }

    @Test
    void theWorkedMappingIsValid() {
        final Judged judged = ComparisonHarness.judge(Arm.MAPPING, VPN,
                fenced(ComparisonHarness.resource("example-vpn.mapping.json")));

        assertThat(judged.feedback()).isEmpty();
        assertThat(judged.valid()).isTrue();
    }

    @Test
    void theWorkedStylesheetIsValid() {
        final Judged judged = ComparisonHarness.judge(Arm.XSLT, VPN,
                fenced(ComparisonHarness.resource("example-vpn.xsl")));

        assertThat(judged.feedback()).isEmpty();
        assertThat(judged.valid()).isTrue();
    }

    @Test
    void theWorkedExamplesMakeTheSameEvents() {
        final String mapping = ComparisonHarness.judge(Arm.MAPPING, VPN,
                fenced(ComparisonHarness.resource("example-vpn.mapping.json"))).stylesheet();
        final String stylesheet = ComparisonHarness.resource("example-vpn.xsl");
        final Feed feed = new Feed("vpn", VPN.records(), null);

        assertThat(output(feed, mapping)).isEqualTo(output(feed, stylesheet));
    }

    @Test
    void theHandWrittenFixedWidthMappingIsValidAndMatchesTheReference() {
        final Feed feed = ComparisonHarness.feeds().getFirst();
        final Judged judged = ComparisonHarness.judge(Arm.MAPPING, feed,
                fenced(ComparisonHarness.resource("fixed-width.mapping.json")));

        assertThat(judged.feedback()).isEmpty();
        assertThat(ComparisonHarness.matchesReference(feed, judged.stylesheet())).contains(true);
        assertThat(ComparisonHarness.markers(feed, judged.stylesheet()).orElseThrow().diagnostics()).isEmpty();
    }

    @Test
    void aMappingWithADecisionInAValueFailsWithFeedbackAndCountsAsInvented() {
        final Feed feed = ComparisonHarness.feeds().getFirst();
        final Judged judged = ComparisonHarness.judge(Arm.MAPPING, feed,
                fenced(ComparisonHarness.resource("fixed-width.mapping.json")
                        .replace("\"$authAction\"", "\"if ($action = 'LOGON') then 'Logon' else 'Logoff'\"")));

        assertThat(judged.valid()).isFalse();
        assertThat(judged.feedback()).anySatisfy(line -> assertThat(line).contains("Put the decision in a table"));
        assertThat(judged.invented()).isNotEmpty();
    }

    @Test
    void bothQuestionsCarryTheRecordsAndTheirOwnExample() {
        final Feed feed = ComparisonHarness.feeds().getFirst();

        assertThat(ComparisonHarness.question(Arm.MAPPING, feed)).contains("\"tables\"").contains("data name=\"user\"");
        assertThat(ComparisonHarness.question(Arm.XSLT, feed)).contains("<xsl:stylesheet")
                .doesNotContain("\"tables\"");
    }

    private static String output(final Feed feed, final String stylesheet) {
        final StringBuilder output = new StringBuilder();
        for (final String record : feed.records()) {
            output.append(new stroom.learningflow.transformation.StandInXsltStep(ComparisonHarness.FACTS)
                    .run(stylesheet, record).output());
        }
        return String.join("\n", ComparisonHarness.events(output.toString()));
    }

    private static String fenced(final String text) {
        return "```\n" + text.strip() + "\n```";
    }
}
