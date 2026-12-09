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

package stroom.learningflow.scenario;

import stroom.learningflow.extraction.ExtractionCorpus.Golden;
import stroom.learningflow.pack.DemoDocument;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Input;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests that a parser that logs an error on a record of the held stream sends the session back to the
/// parser, though the sample read cleanly and the coverage the stream came to would pass.
///
/// In LF18M a firewall log's Data Splitter logged an error for two of its thirty lines, whose nested group
/// matched only part of what it was given. A record the parser logs an error for does not reach the
/// translation, so both were lost; neither was in the sample, and the run over the held stream checked
/// only the coverage, 93%, so the session was promoted. Here the first parser reads the action with a
/// pattern that one line of the held stream, beyond the sample, does not fit in full.
class TestScenario70AParserErrorOnTheHeldStreamReopensTheParser {

    private static final String DOC = "doc-1";
    private static final String FEED = "DOOR-ACCESS";
    private static final Golden CSV = Scenarios.corpus("001_csv_with_header");
    private static final String TRANSLATES_BOTH = Scenarios.resource("csv-logon.xsl");
    /// Reads each line's action with a nested group that must match it in full, as LF18M's parser read a
    /// packet's flags.
    private static final String STRICT_PARSER = """
            <?xml version="1.1" encoding="UTF-8"?>
            <dataSplitter xmlns="data-splitter:3" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" \
            xsi:schemaLocation="data-splitter:3 file://data-splitter-v3.0.xsd" version="3.0">
              <split delimiter="\\n" maxMatch="1">
                <group>
                  <split delimiter=","/>
                </group>
              </split>
              <split delimiter="\\n">
                <group value="$1">
                  <regex pattern="^([^,]*),([^,]*),([^,]*),([^,]*)$">
                    <data name="dt" value="$1"/>
                    <data name="who" value="$2"/>
                    <data name="where" value="$3"/>
                    <data name="what" value="$4">
                      <group value="$4">
                        <regex pattern="^(logon|logoff)">
                          <data name="action" value="$1"/>
                        </regex>
                      </group>
                    </data>
                  </regex>
                </group>
              </split>
            </dataSplitter>
            """;
    /// Twenty records, the last of which says more than its action and is beyond the sample.
    private static final String STREAM = stream();

    @Test
    void aRecordTheParserCouldNotReadInFullSendsTheSessionBackToTheParser() {
        final Scenarios scenarios = new Scenarios();
        final LearningFlowDoc doc = DemoDocument.configure(Scenarios.document())
                .checks(Scenarios.withoutReview(DemoDocument.checks())).uuid(DOC).name("door")
                .heldOutFraction(0.0)
                .sampleSizeLimit(200)
                .build();
        scenarios.documents.put(doc);
        // Only the records before the last are in memory, so the sample reads cleanly
        final String sample = STREAM.substring(0, STREAM.indexOf("2020-06-17T08:19"));
        final Input input = Input.streamed(1L, FEED, "Raw Events", Map.of(), sample, "pipeline-1",
                () -> new ByteArrayInputStream(STREAM.getBytes(StandardCharsets.UTF_8)));
        scenarios.inputs.put(input);
        scenarios.stage(Script.of()).decide(doc, Scenarios.LEARNER, input);
        final Script learning = scenarios.script(CSV.configuration(), TRANSLATES_BOTH)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser")).reply(Scenarios.fenced(STRICT_PARSER))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(TRANSLATES_BOTH))
                .expect(QuestionMatcher.configuration("DSParser").withFeedbackMentioning("error(s) on the held stream"))
                .reply(Scenarios.fenced(CSV.configuration()))
                .expect(QuestionMatcher.configuration("XSLTFilter")).reply(Scenarios.fenced(TRANSLATES_BOTH));

        assertThat(scenarios.worker(learning).advance(10)).isEqualTo(1);

        final Recorded finished = scenarios.attempts.forDocument(DOC, 10).getFirst();
        learning.verifyExhausted();
        assertThat(finished.status())
                .describedAs(String.valueOf(finished.decision()))
                .isEqualTo(AttemptStatus.PROMOTED);
        assertThat(finished.turns()).extracting(turn -> turn.question().lines().findFirst().orElseThrow())
                .describedAs("the second round starts again at the parser, then the transform")
                .satisfiesExactly(
                        chain -> assertThat(chain).startsWith("Chain"),
                        split -> assertThat(split).startsWith("Split"),
                        parser -> assertThat(parser).startsWith("Configure: DSParser"),
                        transform -> assertThat(transform).startsWith("Configure: XSLTFilter"),
                        reopened -> assertThat(reopened).startsWith("Configure: DSParser"),
                        again -> assertThat(again).startsWith("Configure: XSLTFilter"));
    }

    private static String stream() {
        final StringBuilder text = new StringBuilder("dt,who,where,what\n");
        for (int i = 0; i < 20; i++) {
            text.append("2020-06-17T08:").append(String.format("%02d", i)).append(":00.000Z,user").append(i)
                    .append(",office,").append(i < 19
                            ? "logon"
                            : "logon forced").append('\n');
        }
        return text.toString();
    }
}
