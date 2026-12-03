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

package stroom.learningflow.fragment;

import stroom.learningflow.scoring.ConfinedXml;
import stroom.learningflow.scoring.DeclaredSkips;
import stroom.learningflow.scoring.OutputRecords;
import stroom.learningflow.scoring.Records;
import stroom.learningflow.scoring.Verdict;
import stroom.util.xml.XMLUtil;

import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.xml.transform.sax.TransformerHandler;
import javax.xml.transform.stream.StreamResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/// Tests how the record gate treats a record the translation marked as holding something it was not learned
/// for. Unlike a skip, such a record falls short of the bar whatever the document's checks are, so that
/// serving holds the stream and relearns with the record, which is held for the session.
class TestRecordGateUnexpected {

    private static final Verdict CLEARS = new Verdict(List.of(), 1.0);
    private static final String PARSED = "<records xmlns=\"records:2\"><record><data name=\"action\" "
                                         + "value=\"CHGPASS\"/></record></records>";

    private static final String SERVED = """
            <Events xmlns="event-logging:3">
              <Event><Id>1</Id></Event>
              <Unexpected xmlns="learningflow:skips" reason="table authAction has no row for &quot;CHGPASS&quot;"/>
              <Event><Id>3</Id></Event>
            </Events>""";

    @Test
    void anUnexpectedRecordStopsTheRunHoldingTheRecordAsTheParserCutIt() throws Exception {
        final List<String> judged = new ArrayList<>();
        final RecordGate gate = new RecordGate((index, record, parsed) -> {
            judged.add(record);
            return CLEARS;
        }, null, index -> Optional.of(PARSED));

        final RecordShortfall shortfall = catchThrowableOfType(RecordShortfall.class, () -> run(gate, SERVED));

        assertThat(shortfall.index()).isEqualTo(1);
        assertThat(shortfall.parsed()).isEqualTo(PARSED);
        assertThat(shortfall.verdict().gatesPassed()).isFalse();
        assertThat(DeclaredSkips.unexpectedReason(shortfall.verdict())).get().asString()
                .contains("table authAction has no row for \"CHGPASS\"")
                .contains("describe it");
        assertThat(judged).describedAs("the bar is put only to the record before it").hasSize(1);
    }

    @Test
    void theRecordFallsShortWhateverTheDocumentsChecksSay() throws Exception {
        // The judge's checks would clear anything, yet the record still falls short: the translation itself
        // said it cannot translate it
        final RecordGate gate = new RecordGate((index, record, parsed) -> CLEARS, null, index -> Optional.empty());

        final RecordShortfall shortfall = catchThrowableOfType(RecordShortfall.class, () -> run(gate, SERVED));

        assertThat(shortfall.parsed()).isNull();
        assertThat(shortfall.verdict().failingRecords()).containsExactly(1);
    }

    @Test
    void aFullPassCarriesOnAndKeepsTheUnexpectedRecord() throws Exception {
        final Shortfalls shortfalls = new Shortfalls((index, record, parsed) -> CLEARS, 10);
        final RecordGate gate = new RecordGate(shortfalls, null, index -> Optional.of(PARSED));

        run(gate, SERVED);

        assertThat(gate.records()).isEqualTo(3);
        assertThat(shortfalls.shortCount()).isEqualTo(1);
        assertThat(shortfalls.kept()).singleElement().satisfies(kept -> {
            assertThat(kept.index()).isEqualTo(1);
            assertThat(kept.parsed()).isEqualTo(PARSED);
            assertThat(kept.output()).contains("CHGPASS");
        });
    }

    @Test
    void aMarkerInsideAnEventMakesTheWholeRecordUnexpected() throws Exception {
        // The XSLT prompt says to write the marker in place of what cannot be given; written inside an
        // Outcome, the event would otherwise be served without its Success, which reads as true
        final String nested = """
                <Events xmlns="event-logging:3">
                  <Event><Id>1</Id></Event>
                  <Event><Id>2</Id><Outcome>
                    <Unexpected xmlns="learningflow:skips" reason="result value: LOCKED"/>
                  </Outcome></Event>
                  <Event><Id>3</Id></Event>
                </Events>""";
        final Shortfalls shortfalls = new Shortfalls((index, record, parsed) -> CLEARS, 10);
        final StringWriter served = new StringWriter();
        final TransformerHandler downstream = XMLUtil.createTransformerHandler(false);
        downstream.setResult(new StreamResult(served));
        final RecordGate gate = new RecordGate(shortfalls, downstream, index -> Optional.of(PARSED));

        run(gate, nested);

        assertThat(gate.records()).isEqualTo(3);
        assertThat(shortfalls.shortCount()).isEqualTo(1);
        assertThat(shortfalls.kept()).singleElement().satisfies(kept -> assertThat(kept.index()).isEqualTo(1));
        assertThat(served.toString()).contains("<Id>1</Id>").contains("<Id>3</Id>").doesNotContain("<Id>2</Id>")
                .doesNotContain("Unexpected");
        assertThat(Records.unexpected(nested)).containsExactly("result value: LOCKED");
        assertThat(Records.count(nested)).isEqualTo(2);
        assertThat(OutputRecords.parse(nested).orElseThrow().records()).describedAs("the events the scorers judge")
                .hasSize(2);
    }

    @Test
    void theDownstreamNeverSeesTheMarker() throws Exception {
        final TransformerHandler downstream = XMLUtil.createTransformerHandler(false);
        final StringWriter writer = new StringWriter();
        downstream.setResult(new StreamResult(writer));
        final RecordGate gate = new RecordGate(new Shortfalls((index, record, parsed) -> CLEARS, 10), downstream,
                index -> Optional.empty());

        run(gate, SERVED);

        assertThat(writer.toString()).doesNotContain("Unexpected").doesNotContain("learningflow:skips");
        assertThat(writer.toString().replaceAll("\\s+", ""))
                .contains("<Event><Id>1</Id></Event><Event><Id>3</Id></Event>");
    }

    private static void run(final RecordGate gate, final String output) throws Exception {
        final XMLReader reader = ConfinedXml.reader();
        reader.setContentHandler(gate);
        reader.parse(new InputSource(new StringReader(output)));
        gate.finish();
    }
}
