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

import stroom.learningflow.learning.Exchange;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.shared.StepOutcome;
import stroom.learningflow.stage.Decision.Promoted;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.StageRun;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests learning a log whose records are blocks of lines between `----` lines, as ausearch writes them.
///
/// In LF18H and LF18I every parser the model wrote split on line breaks, so each `----` was a record and each
/// line of a command's block another: one command became five events, each with a part of what happened. A
/// parser whose records include separator lines, with more than one record between two of them, is now
/// refused on wholeness, and the parser that makes each block one record is learned instead.
class TestScenario68AnAuditBlockIsOneRecord {

    /// Six events: three of one line, three of several, the first starting with a separator and the last
    /// ending without one, as ausearch writes them.
    private static final String LOG = """
            ----
            type=USER_LOGIN time=2026-09-21T09:15:00.000Z user=alice res=success
            ----
            type=SYSCALL time=2026-09-21T09:15:01.000Z user=alice exe=/usr/bin/cat
            type=PATH time=2026-09-21T09:15:01.000Z name=/etc/hosts
            type=PATH time=2026-09-21T09:15:01.000Z name=/usr/bin/cat
            ----
            type=USER_LOGIN time=2026-09-21T09:15:02.000Z user=bob res=failed
            ----
            type=SYSCALL time=2026-09-21T09:15:03.000Z user=bob exe=/usr/bin/ls
            type=CWD time=2026-09-21T09:15:03.000Z cwd=/home/bob
            ----
            type=SYSCALL time=2026-09-21T09:15:04.000Z user=carol exe=/usr/bin/id
            type=PATH time=2026-09-21T09:15:04.000Z name=/usr/bin/id
            ----
            type=USER_LOGOUT time=2026-09-21T09:15:05.000Z user=alice res=success
            """;

    /// What every parser of LF18H and LF18I did: a record per line, the separators among them.
    private static final String BY_LINE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <dataSplitter xmlns="data-splitter:3" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" \
            xsi:schemaLocation="data-splitter:3 file://data-splitter-v3.0.xsd" version="3.0">
              <split delimiter="\\n">
                <group value="$1">
                  <regex pattern="^(-{4,})$">
                    <data name="separator" value="$1"/>
                  </regex>
                  <regex pattern="^type=(\\S+) (.*)$">
                    <data name="type" value="$1"/>
                    <group value="$2">
                      <regex pattern="\\s*(\\w+)=(\\S*)">
                        <data name="$1" value="$2"/>
                      </regex>
                    </group>
                  </regex>
                </group>
              </split>
            </dataSplitter>
            """;

    /// The extraction rules' worked example: a record per block, each line's fields in a data named after
    /// the kind of line.
    private static final String BY_BLOCK = """
            <?xml version="1.0" encoding="UTF-8"?>
            <dataSplitter xmlns="data-splitter:3" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" \
            xsi:schemaLocation="data-splitter:3 file://data-splitter-v3.0.xsd" version="3.0">
              <split delimiter="----\\n">
                <group value="$1">
                  <split delimiter="\\n">
                    <group value="$1">
                      <regex pattern="^type=(\\S+) (.*)$">
                        <data name="$1">
                          <group value="$2">
                            <regex pattern="\\s*(\\w+)=(\\S*)">
                              <data name="$1" value="$2"/>
                            </regex>
                          </group>
                        </data>
                      </regex>
                    </group>
                  </split>
                </group>
              </split>
            </dataSplitter>
            """;

    /// One event per block, naming its first line's kind and the files its PATH lines name.
    private static final String XSLT = """
            <?xml version="1.0" encoding="UTF-8" ?>
            <xsl:stylesheet xmlns="event-logging:3" xpath-default-namespace="records:2"
                xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" version="2.0">
              <xsl:template match="records">
                <Events xsi:schemaLocation="event-logging:3 file://event-logging-v3.0.0.xsd" Version="3.0.0">
                  <xsl:apply-templates/>
                </Events>
              </xsl:template>
              <xsl:template match="record">
                <Event>
                  <EventTime>
                    <TimeCreated><xsl:value-of select="data[1]/data[@name='time']/@value"/></TimeCreated>
                  </EventTime>
                  <EventSource>
                    <System><Name>Audit</Name><Environment>Test</Environment></System>
                    <Generator>ausearch</Generator>
                    <Device><Name>host1</Name></Device>
                    <User><Id><xsl:value-of select="data[1]/data[@name='user']/@value"/></Id></User>
                  </EventSource>
                  <EventDetail>
                    <TypeId><xsl:value-of select="data[1]/@name"/></TypeId>
                    <Description>
                      <xsl:value-of select="string-join(data[@name='PATH']/data[@name='name']/@value, ' ')"/>
                    </Description>
                  </EventDetail>
                </Event>
              </xsl:template>
            </xsl:stylesheet>
            """;

    private static LearningFlowDoc doc() {
        return Scenarios.document()
                .uuid("doc-1")
                .name("ausearch")
                .learningMode(LearningMode.AUTOMATIC)
                .allowedElements(List.of("DSParser", "XSLTFilter"))
                .minRecordsToLearn(5)
                .checks(List.of(
                        new CheckSetting(Check.COMPILE, CheckState.GATE, 1.0, null),
                        CheckSetting.of(Check.COVERAGE, CheckState.OFF),
                        CheckSetting.of(Check.YIELD, CheckState.OFF),
                        CheckSetting.of(Check.WHOLENESS, CheckState.GATE),
                        CheckSetting.of(Check.CONFORMANCE, CheckState.OFF),
                        CheckSetting.of(Check.QUALITY, CheckState.OFF),
                        CheckSetting.of(Check.RULES, CheckState.OFF),
                        // The stylesheet writes no action, so has no Outcome to say a failure in: this scenario
                        // is about where a record ends, not what its event says
                        CheckSetting.of(Check.OUTCOMES, CheckState.OFF),
                        CheckSetting.of(Check.PRESERVATION, CheckState.GATE),
                        CheckSetting.of(Check.FIDELITY, CheckState.GATE),
                        CheckSetting.of(Check.REGRESSION, CheckState.GATE)))
                .build();
    }

    @Test
    void aParserThatMakesASeparatorARecordIsRefusedAndEachBlockBecomesOneEvent() {
        final Scenarios scenarios = new Scenarios();
        final Script script = scenarios.script(BY_BLOCK, XSLT)
                .expect(QuestionMatcher.chain()).reply("DSParser -> XSLTFilter")
                .expect(QuestionMatcher.configuration("DSParser").withoutFeedback())
                .reply(Scenarios.fenced(BY_LINE))
                .expect(QuestionMatcher.configuration("DSParser")
                        .withFeedbackMentioning("records hold only \"----\", a line that separates records"))
                .reply(Scenarios.fenced(BY_BLOCK))
                .expect(QuestionMatcher.configuration("XSLTFilter").withoutFeedback())
                .reply(Scenarios.fenced(XSLT));

        final StageRun run = scenarios.process(script, doc(),
                new Input(1, "AUSEARCH", "Raw Events", Map.of("Format", "ausearch"), LOG)).learned();

        assertThat(run.decision()).describedAs(run.decision().toString()).isInstanceOf(Promoted.class);
        script.verifyExhausted();
        final List<Exchange> parsers = run.transcript().stream()
                .filter(turn -> turn.outcome() != null)
                .toList();
        assertThat(parsers).extracting(Exchange::outcome)
                .containsSubsequence(StepOutcome.WHOLENESS_SHORT, StepOutcome.PASSED);
        // One event per block: the command's SYSCALL and both its PATH lines are one event
        assertThat(run.output().split("<Event>", -1)).hasSize(7);
        assertThat(run.output()).contains("<Description>/etc/hosts /usr/bin/cat</Description>")
                .doesNotContain("<TypeId>PATH</TypeId>");
    }
}
