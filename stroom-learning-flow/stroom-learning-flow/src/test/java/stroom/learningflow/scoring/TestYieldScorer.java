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

import stroom.learningflow.learning.StepResult;
import stroom.learningflow.shared.RecordBoundary;
import stroom.learningflow.shared.YieldBasis;
import stroom.learningflow.shared.YieldParameters;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestYieldScorer {

    private static final String TWO_RECORDS = "<records xmlns=\"records:2\"><record/><record/></records>";

    private static double scored(final YieldBasis basis, final double expected, final String input) {
        return new YieldScorer().score(new YieldParameters(expected, basis),
                        new Attempted("DSParser", true, input, new StepResult(TWO_RECORDS, List.of())), null)
                .orElseThrow().value();
    }

    @Test
    void textThatLooksLikeMarkupIsCountedAsText() {
        // Two lines that each begin with a bracketed word are not an XML document, so they are counted by
        // lines: two records from two lines.
        assertThat(scored(YieldBasis.LINES, 1.0, "<alice> hello\n<bob> hi\n")).isEqualTo(1.0);
        assertThat(scored(YieldBasis.LINES, 1.0,
                "<38>Sep 21 09:15:00 gate01 sshd[1]: x\n<38>Sep 21 09:15:01 gate01 sshd[2]: y\n")).isEqualTo(1.0);
    }

    @Test
    void aDocumentOfNoRecordsIsStillRecordsIn() {
        // A parser that produced an empty document leaves the transform with nothing, so it is judged and
        // scores zero.
        assertThat(scored(YieldBasis.RECORDS, 1.0, "<records xmlns=\"records:2\"/>")).isEqualTo(0.0);
        assertThat(scored(YieldBasis.LINES, 0.35, "<records xmlns=\"records:2\"/>")).isEqualTo(0.0);
    }

    @Test
    void aRecordsInputIsCountedByTheBoundaryWhereOneWasSettled() {
        // The parser's XML for a JSON document has one root child, the map holding the array. Counted by the
        // array the split step named as the record boundary, the input is three records, so three events is
        // one per record.
        final String document = "<map xmlns=\"http://www.w3.org/2013/XSL/json\"><string key=\"source\">x</string>"
                                + "<array key=\"events\"><map/><map/><map/></array></map>";
        final String three = "<Events xmlns=\"event-logging:3\"><Event/><Event/><Event/></Events>";
        final YieldScorer scorer = new YieldScorer();
        final YieldParameters records = new YieldParameters(1.0, YieldBasis.RECORDS);
        assertThat(scorer.score(records, new Attempted("XSLTFilter", false, document,
                new StepResult(three, List.of()), RecordBoundary.ofArray("events"), null), null).orElseThrow().value())
                .isEqualTo(1.0);
        assertThat(scorer.score(records, new Attempted("XSLTFilter", false, document,
                new StepResult(three, List.of())), null).orElseThrow().value())
                .describedAs("with no boundary the root's two children are the count").isEqualTo(2.0 / 3);
        // An element boundary over nested XML: two entries under one container.
        final String nested = "<log><entries><entry/><entry/></entries></log>";
        final String two = "<Events xmlns=\"event-logging:3\"><Event/><Event/></Events>";
        assertThat(scorer.score(records, new Attempted("XSLTFilter", false, nested,
                new StepResult(two, List.of()), RecordBoundary.ofElement("entry"), null), null).orElseThrow().value())
                .isEqualTo(1.0);
        // The output is counted by the boundary too, or input and output would be counted differently: a
        // parser's XML of one map holding three items is three records to the stage, but would be one here.
        // Three JSON lines in, three records out, one per line.
        final String parsed = "<map xmlns=\"http://www.w3.org/2013/XSL/json\"><array key=\"events\">"
                              + "<map/><map/><map/></array></map>";
        final Attempted json = new Attempted("JSONParser", true, "{\"a\":1}\n{\"a\":2}\n{\"a\":3}\n",
                new StepResult(parsed, List.of()), RecordBoundary.ofArray("events"), null);
        final YieldParameters perLine = new YieldParameters(1.0, YieldBasis.LINES);
        assertThat(scorer.score(perLine, json, null).orElseThrow().value()).isEqualTo(1.0);
        assertThat(scorer.score(perLine, new Attempted(json.elementType(), true, json.input(), json.result()), null)
                .orElseThrow().value())
                .describedAs("with no boundary the root's one child is all the output it sees")
                .isEqualTo(1.0 / 3);
    }

    @Test
    void aStepWhoseInputIsRecordsIsJudgedRecordForRecordWhateverTheBasis() {
        // A lines basis only makes sense for raw input; when the input is already records, one record out per
        // record in is expected, whatever the basis.
        assertThat(scored(YieldBasis.LINES, 0.35, TWO_RECORDS)).isEqualTo(1.0);
        assertThat(scored(YieldBasis.RECORDS, 0.5, TWO_RECORDS)).isEqualTo(0.5);
    }

    @Test
    void aTranslationThatSkipsMostRecordsIsToldSkipsCountOnlyUpToOneInTen() {
        // Skips count up to one record in ten, and always one, so a translation that skips most records falls short.
        // The model is told how many it skipped, and not to make up events for records that are not events,
        // since the expected yield is a setting a person can lower.
        final String threeRecords = "<records xmlns=\"records:2\"><record/><record/><record/></records>";
        final String oneEventTwoSkips = "<Events xmlns=\"event-logging:3\"><Event/>"
                                        + "<Skipped xmlns=\"learningflow:skips\" reason=\"heartbeat\"/>"
                                        + "<Skipped xmlns=\"learningflow:skips\" reason=\"heartbeat\"/></Events>";
        final Score score = new YieldScorer().score(new YieldParameters(1.0, YieldBasis.RECORDS),
                new Attempted("XSLTFilter", false, threeRecords, new StepResult(oneEventTwoSkips, List.of())),
                null).orElseThrow();

        // One event and one skip that counts, of three records
        assertThat(score.value()).isEqualTo(2.0 / 3);
        assertThat(score.diagnostics()).singleElement().extracting(StoredError::getMessage).asString()
                .startsWith("2 record(s) from 3 input record(s)")
                .contains("2 record(s) were declared skipped, and skips count as accounted for only up to one "
                          + "record in ten, here 1")
                .contains("Do not make up events");
    }

    @Test
    void aHeaderDeclaredSkippedIsAccountedFor() {
        // Run LF12-11's CSV_MIXED Strict: the header made a record and declared skipped, six events from the six
        // data lines, refused by yield at 6 of 7
        final String sevenRecords = "<records xmlns=\"records:2\">" + "<record/>".repeat(7) + "</records>";
        final String sixEventsAndTheHeader = "<Events xmlns=\"event-logging:3\">"
                                             + "<Skipped xmlns=\"learningflow:skips\" reason=\"the header\"/>"
                                             + "<Event/>".repeat(6) + "</Events>";

        final Score score = new YieldScorer().score(new YieldParameters(1.0, YieldBasis.RECORDS),
                new Attempted("XSLTFilter", false, sevenRecords, new StepResult(sixEventsAndTheHeader, List.of())),
                null).orElseThrow();

        assertThat(score.value()).isEqualTo(1.0);
        assertThat(score.diagnostics()).isEmpty();
    }

    @Test
    void aTranslationThatSkipsEveryRecordFallsShort() {
        final String twoSkips = "<Events xmlns=\"event-logging:3\">"
                                + "<Skipped xmlns=\"learningflow:skips\" reason=\"heartbeat\"/>".repeat(2)
                                + "</Events>";

        final Score score = new YieldScorer().score(new YieldParameters(1.0, YieldBasis.RECORDS),
                new Attempted("XSLTFilter", false, TWO_RECORDS, new StepResult(twoSkips, List.of())), null)
                .orElseThrow();

        // One of the two skips counts, so half the records are accounted for
        assertThat(score.value()).isEqualTo(0.5);
    }

    @Test
    void skipsCountUpToOneRecordInTenAndAlwaysOne() {
        assertThat(YieldScorer.accounted(7, 1)).isEqualTo(1);
        assertThat(YieldScorer.accounted(6, 3)).isEqualTo(1);
        assertThat(YieldScorer.accounted(25, 3)).isEqualTo(2);
        assertThat(YieldScorer.accounted(100, 4)).isEqualTo(4);
        assertThat(YieldScorer.accounted(3, 0)).isZero();
    }

    @Test
    void theSkipWordsAreAddedOnlyWhereTooFewCameOutAndSomeSkipsDidNotCount() {
        assertThat(YieldScorer.skipped(true, 0, 0)).describedAs("short, with nothing skipped").isEmpty();
        assertThat(YieldScorer.skipped(true, 1, 1)).describedAs("every skip counted, so skips are not why")
                .isEmpty();
        assertThat(YieldScorer.skipped(false, 2, 1)).describedAs("too many, so skips are not why").isEmpty();
        assertThat(YieldScorer.skipped(true, 2, 1)).startsWith(". 2 record(s) were declared skipped");
    }
}
