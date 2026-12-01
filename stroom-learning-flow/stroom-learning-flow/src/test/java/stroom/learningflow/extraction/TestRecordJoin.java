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

package stroom.learningflow.extraction;

import stroom.learningflow.scoring.OutputRecords;
import stroom.learningflow.scoring.Records;

import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

import java.io.StringReader;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests `RecordJoin`, which joins what a transform wrote for each record, when run one record at a time, back
/// into one document for scoring.
class TestRecordJoin {

    @Test
    void theRecordsOfEachDocumentBecomeTheRecordsOfOne() {
        final String joined = RecordJoin.join(List.of(
                "<Events xmlns=\"event-logging:3\"><Event><Id>1</Id></Event></Events>",
                "<Events xmlns=\"event-logging:3\"><Event><Id>2</Id></Event></Events>"));

        assertThat(Records.parsed(joined)).isEqualTo(2);
        assertThat(OutputRecords.parse(joined).orElseThrow().root().getNodeName().getNamespaceURI())
                .isEqualTo("event-logging:3");
    }

    @Test
    void aRecordThatDeclaresANamespaceOfItsOwnKeepsIt() {
        // An element in a later record that declares its own namespace, such as a declared-skip marker, must
        // keep that namespace in the joined document. If only the first document's namespaces were passed on,
        // the marker would be read back in the surrounding namespace, counted as an event, fail the
        // Schema-valid gate and reach the writer.
        final String joined = RecordJoin.join(List.of(
                "<Events xmlns=\"event-logging:3\"><Event><Id>1</Id></Event></Events>",
                "<Events xmlns=\"event-logging:3\">"
                + "<Skipped xmlns=\"learningflow:skips\" reason=\"header line\"/></Events>",
                "<Events xmlns=\"event-logging:3\"><Event><Id>2</Id></Event></Events>"));

        assertThat(Records.parsed(joined)).describedAs("the two events, and not the marker").isEqualTo(2);
        assertThat(Records.skips(joined)).isEqualTo(1);
        assertThat(Records.skipReasons(joined)).containsExactly("header line");
    }

    @Test
    void theRecordsAfterOneThatDeclaredItsOwnAreStillInTheirOwnNamespace() {
        // A namespace declaration passed on without its matching end would leave the joined document's
        // namespace stack one level too deep, putting the following records in the wrong namespace
        final String joined = RecordJoin.join(List.of(
                "<Events xmlns=\"event-logging:3\">"
                + "<Skipped xmlns=\"learningflow:skips\" reason=\"header line\"/></Events>",
                "<Events xmlns=\"event-logging:3\"><Event><Id>1</Id></Event></Events>"));

        assertThat(OutputRecords.parse(joined).orElseThrow().records())
                .allMatch(record -> "event-logging:3".equals(record.getNodeName().getNamespaceURI()));
    }

    @Test
    void everySkipKeepsItsNamespaceWhenTheFirstRecordIsASkip() {
        // Only the root's declarations in the first document are in scope for the whole joined document. The
        // first record's skip marker declares its own default namespace on a nested element; were that taken as
        // the document's, every later marker's declaration would be dropped as a repeat and the marker written
        // in the events' namespace, counted as an event and refused by the schema. auditd-ausearch, whose
        // first line is a separator, was given up three times for this.
        final String skip = "<Events xmlns=\"event-logging:3\">"
                            + "<Skipped xmlns=\"learningflow:skips\" reason=\"separator\"/></Events>";
        final String joined = RecordJoin.join(List.of(
                skip,
                "<Events xmlns=\"event-logging:3\"><Event><Id>1</Id></Event></Events>",
                skip,
                skip));

        assertThat(Records.parsed(joined)).describedAs("the one event, and none of the markers").isEqualTo(1);
        assertThat(Records.skips(joined)).isEqualTo(3);
        assertThat(Records.skipReasons(joined)).containsExactly("separator", "separator", "separator");
        assertThat(OutputRecords.parse(joined).orElseThrow().records())
                .allMatch(record -> "event-logging:3".equals(record.getNodeName().getNamespaceURI()));
    }

    @Test
    void aPrefixDeclaredInsideTheFirstRecordIsDeclaredAgainWhereALaterRecordUsesIt() throws Exception {
        // The same applies to a prefixed namespace: one declared below the first document's root is not in
        // scope for the documents after it, so a later document that declares it must keep its declaration
        final String joined = RecordJoin.join(List.of(
                "<Events xmlns=\"event-logging:3\"><Event><x:Note xmlns:x=\"urn:note\">a</x:Note></Event></Events>",
                "<Events xmlns=\"event-logging:3\"><Event><x:Note xmlns:x=\"urn:note\">b</x:Note></Event></Events>"));

        assertThat(joined).describedAs("both pieces joined into one document").isNotNull();
        assertThat(elementsIn(joined, "urn:note", "Note")).describedAs(joined).isEqualTo(2);
    }

    @Test
    void nothingToJoinIsNoDocument() {
        assertThat(RecordJoin.join(List.of())).isNull();
        assertThat(RecordJoin.join(List.of("not markup"))).isNull();
    }

    // Counts the elements of a name in a namespace, reading the document with a namespace-aware parser.
    private static int elementsIn(final String xml, final String namespace, final String localName)
            throws Exception {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder()
                .parse(new InputSource(new StringReader(xml)))
                .getElementsByTagNameNS(namespace, localName)
                .getLength();
    }
}
