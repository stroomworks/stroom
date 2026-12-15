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

package stroom.learningflow.learning;

import stroom.learningflow.extraction.NodeFixture;
import stroom.learningflow.scoring.Attempted;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the example event a stylesheet for event-logging is shown: run as a stylesheet, with each … filled in,
/// it writes events that validate, and it writes a failure as `<Success>false</Success>`.
class TestEventSkeleton {

    private static final NodeFixture NODE = new NodeFixture();
    private static final String RECORDS = """
            <records xmlns="records:2">
              <record>
                <data name="time" value="2026-09-21 09:15:00"/><data name="host" value="gw01"/>
                <data name="ip" value="10.0.2.10"/><data name="user" value="alice"/><data name="result" value="ok"/>
              </record>
              <record>
                <data name="time" value="2026-09-21 09:16:00"/><data name="host" value="gw01"/>
                <data name="ip" value="10.0.2.11"/><data name="user" value="bob"/>
                <data name="result" value="failed"/>
              </record>
            </records>""";
    // What the prompt leaves out of the example: the root, written once, and the zone the times are read in
    private static final String ROOT = """
              <xsl:variable name="zone" select="'UTC'"/>
              <xsl:template match="/records">
                <Events xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                        xsi:schemaLocation="event-logging:3 file://event-logging-v3.0.0.xsd" Version="3.0.0">
                  <xsl:apply-templates select="record"/>
                </Events>
              </xsl:template>
            """;

    @Test
    void theExampleIsAStylesheetWhoseEventsValidate() {
        final String output = run();

        final Score score = NODE.schemaConformanceScorer()
                .score(null, new Attempted("XSLTFilter", false, RECORDS, new StepResult(output, List.of())), null)
                .orElseThrow();

        assertThat(score.value()).describedAs(score.diagnostics().toString()).isEqualTo(1.0);
    }

    @Test
    void theExampleWritesAFailureAsSuccessFalse() {
        final String output = run();

        assertThat(output).containsOnlyOnce("<Success>false</Success>");
        assertThat(output.indexOf("<Success>")).isGreaterThan(output.indexOf("bob"));
    }

    @Test
    void theExampleDeclaresTheNamespaceOnTheStylesheet() {
        assertThat(stylesheet()).startsWith("<xsl:stylesheet").contains("xmlns=\"event-logging:3\"");
    }

    private static String run() {
        final String stylesheet = stylesheet().replace("…", "x")
                .replace("  <xsl:template match=\"record\">", ROOT + "  <xsl:template match=\"record\">");
        final StepResult result = new StandInXsltStep(new StreamFacts(1L, "VPN", "Raw Events", 1790035200000L,
                Map.of())).run(stylesheet, RECORDS);
        assertThat(result.output()).describedAs(result.diagnostics().toString()).isNotNull();
        return result.output();
    }

    // The stylesheet the example shows, without the words around it
    private static String stylesheet() {
        final String skeleton = Templates.EVENT_SKELETON;
        final int from = skeleton.indexOf("```xml\n") + "```xml\n".length();
        return skeleton.substring(from, skeleton.indexOf("```", from)).strip();
    }
}
