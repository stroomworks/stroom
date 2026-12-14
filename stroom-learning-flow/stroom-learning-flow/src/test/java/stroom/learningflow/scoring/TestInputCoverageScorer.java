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

package stroom.learningflow.scoring;

import stroom.learningflow.extraction.DataSplitterStep;
import stroom.learningflow.extraction.NodeFixture;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.scenario.Scenarios;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestInputCoverageScorer {

    private static final NodeFixture NODE = new NodeFixture();

    /// The splitter every LF18 session learned for `csv-mixed.csv`: it takes the header, then a regex meant
    /// to skip the header skips the first data line instead, and matches everything after it as one record.
    private static final String MERGING = """
            <?xml version="1.0" encoding="UTF-8"?>
            <dataSplitter xmlns="data-splitter:3" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                          xsi:schemaLocation="data-splitter:3 file://data-splitter-v3.0.xsd" version="3.0">
              <split delimiter="\\n" maxMatch="1">
                <group><split delimiter=","><var id="heading"/></split></group>
              </split>
              <regex pattern="^[^\\n]*\\n([\\s\\S]*)$">
                <group value="$1">
                  <split delimiter="\\n">
                    <group value="$1">
                      <split delimiter=","><data name="$heading$1" value="$1"/></split>
                    </group>
                  </split>
                </group>
              </regex>
            </dataSplitter>
            """;

    /// The same file split as it should be: the header, then one record per line.
    private static final String ONE_PER_LINE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <dataSplitter xmlns="data-splitter:3" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                          xsi:schemaLocation="data-splitter:3 file://data-splitter-v3.0.xsd" version="3.0">
              <split delimiter="\\n" maxMatch="1">
                <group><split delimiter=","><var id="heading"/></split></group>
              </split>
              <split delimiter="\\n">
                <group value="$1">
                  <split delimiter=","><data name="$heading$1" value="$1"/></split>
                </group>
              </split>
            </dataSplitter>
            """;

    /// The splitter both LF18G sessions wrote for `apache-access.log`: one record per line, every field
    /// written, the quotes and brackets around the fields left out.
    private static final String APACHE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <dataSplitter xmlns="data-splitter:3" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                          xsi:schemaLocation="data-splitter:3 file://data-splitter-v3.0.xsd" version="3.0">
              <split delimiter="\\n">
                <group value="$1">
                  <regex pattern="^(\\S+) (\\S+) (\\S+) \\[([^\\]]+)\\] &quot;((?:[^&quot;\\\\]|\\\\.)*)&quot; \
            (\\d+|-) (\\d+|-) &quot;((?:[^&quot;\\\\]|\\\\.)*)&quot; &quot;((?:[^&quot;\\\\]|\\\\.)*)&quot;$">
                    <data name="host" value="$1"/>
                    <data name="ident" value="$2"/>
                    <data name="user" value="$3"/>
                    <data name="time" value="$4"/>
                    <data name="request" value="$5"/>
                    <data name="status" value="$6"/>
                    <data name="bytes" value="$7"/>
                    <data name="referer" value="$8"/>
                    <data name="useragent" value="$9"/>
                  </regex>
                </group>
              </split>
            </dataSplitter>
            """;

    /// The splitter run LF12-14-B's CSV_MIXED Strict session wrote three times: the header read into a variable
    /// whose groups name every field, then one record per data line. It scored 0.92 against Strict's 0.95 each
    /// time, and the session was abandoned, though it read the whole file.
    private static final String HEADER_NAMES_THE_FIELDS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <dataSplitter xmlns="data-splitter:3" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                          xsi:schemaLocation="data-splitter:3 file://data-splitter-v3.0.xsd" version="3.0">
              <split delimiter="\\n" maxMatch="1">
                <group>
                  <regex pattern="^([^,]*),([^,]*),([^,]*),([^,]*)$">
                    <var id="heading"/>
                  </regex>
                </group>
              </split>
              <split delimiter="\\n">
                <group value="$1">
                  <regex pattern="^(\\d[^,]*),([^,]*),([^,]*),([^,]*)$">
                    <data name="$heading$1" value="$1"/>
                    <data name="$heading$2" value="$2"/>
                    <data name="$heading$3" value="$3"/>
                    <data name="$heading$4" value="$4"/>
                  </regex>
                </group>
              </split>
            </dataSplitter>
            """;

    @Test
    void aHeaderThatNamesOnlySomeOfTheFieldsIsNotConsumed() {
        // The records name their first field from the header and leave the rest unnamed, so the header's other
        // names were not read
        final String firstNameOnly = HEADER_NAMES_THE_FIELDS
                .replace("<data name=\"$heading$2\"", "<data name=\"col2\"")
                .replace("<data name=\"$heading$3\"", "<data name=\"col3\"")
                .replace("<data name=\"$heading$4\"", "<data name=\"col4\"");

        final Score score = score(firstNameOnly, Scenarios.resource("csv-mixed.csv"));

        assertThat(score.value()).isLessThan(1.0);
        assertThat(messages(score)).singleElement().asString().endsWith("Lines not consumed: 1");
    }

    @Test
    void aHeaderReadAsTheFieldsNamesIsConsumed() {
        final Score score = score(HEADER_NAMES_THE_FIELDS, Scenarios.resource("csv-mixed.csv"));

        assertThat(score.value()).isEqualTo(1.0);
        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void aSplitterThatMergesLinesAndSkipsOneFallsBelowTheGate() {
        // LF18D-F: both drafts scored 0.984, coverage 0.936, though one record held every data line and jim's
        // line, the first inside it, was written nowhere
        final Score score = score(MERGING, Scenarios.resource("csv-mixed.csv"));

        assertThat(score.value()).isLessThan(0.9);
        assertThat(messages(score))
                // The header names the fields the record wrote, so it was read; jim's line was not
                .anySatisfy(message -> assertThat(message).endsWith("Lines not consumed: 2"))
                .anySatisfy(message -> assertThat(message)
                        .contains("took lines 2 to 7 as one, writing dt, who, where, what once for each line")
                        .contains("Cut one record per line"));
    }

    @Test
    void theSameFileSplitOneRecordPerLineReadsItAll() {
        final Score score = score(ONE_PER_LINE, Scenarios.resource("csv-mixed.csv"));

        // The header is read into a variable that names every field, and every data line is written
        assertThat(score.value()).isEqualTo(1.0);
        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void recordsThatEachSpanSeveralLinesWithoutRepeatingAFieldAreNotMerged() {
        // csv-multiline's quoted notes run over two lines; each record still holds each field once
        final Score score = score(Scenarios.resource("csv-multiline.ds3.xml"),
                Scenarios.resource("csv-multiline.csv"));

        assertThat(score.value()).isEqualTo(1.0);
        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void anEventOfSeveralLinesOfDifferentFormsIsOneRecordNotAMerge() {
        // An auditd event is a SYSCALL, EXECVE, CWD and PATH line; they share names such as type and msg,
        // but are not one form written again, so the record is not taken for lines that should be split
        final Score score = score(Scenarios.resource("auditd.ds3.xml"), Scenarios.resource("auditd.log"));

        assertThat(messages(score)).noneSatisfy(message -> assertThat(message).contains("as one"));
    }

    @Test
    void aLineIsWrittenThoughItsFieldsAreQuotedOrBracketed() {
        // LF18G: both sessions' splitters scored 0.787 on every answer, short lines' `"GET`, `HTTP/2.0"` and
        // `[21/Sep/2025:23:58:01` matching no value, and were abandoned
        final Score score = score(APACHE, Scenarios.resource("apache-access.log"));

        assertThat(score.value()).isEqualTo(1.0);
        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void aFixedWidthLineIsWrittenThoughItsFieldsAreNotSeparated() {
        // 20260921091500ALICE has no separator between the time and the user, and still counts as written
        final Score score = score(Scenarios.resource("fixed-width.ds3.xml"), Scenarios.resource("fixed-width.log"));

        assertThat(score.value()).isEqualTo(1.0);
        assertThat(score.diagnostics()).isEmpty();
    }

    private static Score score(final String splitter, final String input) {
        final StepResult result = new DataSplitterStep(NODE.compiler()).run(splitter, input);
        final Attempted step = new Attempted(DataSplitterStep.ELEMENT_TYPE, true, input, result, null, splitter,
                null, null);
        return new InputCoverageScorer().score(null, step, null).orElseThrow();
    }

    private static List<String> messages(final Score score) {
        return score.diagnostics().stream().map(StoredError::getMessage).toList();
    }
}
