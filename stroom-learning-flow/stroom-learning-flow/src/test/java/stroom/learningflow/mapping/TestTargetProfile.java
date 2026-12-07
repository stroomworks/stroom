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

import stroom.docref.DocRef;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.xmlschema.shared.XmlSchemaDoc;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestTargetProfile {

    private static final TargetProfile PROFILE = MappingFixtures.eventLogging();

    @Test
    void aPathMustEndWhereTextMayBeWritten() {
        assertThat(PROFILE.problem("EventDetail/Process")).get().asString()
                .contains("ends at Process, which holds elements, not text");
        assertThat(PROFILE.problem("EventDetail/Authenticate/Data")).isPresent();
        assertThat(PROFILE.problem("EventDetail/Process/Command")).isEmpty();
    }

    @Test
    void theRecordIsTheElementTheRootHolds() {
        assertThat(PROFILE.record()).isEqualTo("Event");
    }

    @Test
    void aPathTheSchemaHasIsAccepted() {
        assertThat(PROFILE.problem("EventTime/TimeCreated")).isEmpty();
        assertThat(PROFILE.problem("EventSource/Device/HostName")).isEmpty();
        assertThat(PROFILE.problem("EventDetail/Authenticate/Outcome/Success")).isEmpty();
        assertThat(PROFILE.problem("EventDetail/Network/Deny/Source/Device/IPAddress")).isEmpty();
    }

    @Test
    void aMisspeltStepIsRefusedWithTheNearestRealNamesFirst() {
        assertThat(PROFILE.problem("EventSource/Device/Hostname")).hasValueSatisfying(problem ->
                assertThat(problem).contains("Device has no \"Hostname\"").contains("It may hold HostName"));
    }

    @Test
    void aStepBelowAnElementThatHoldsTextIsRefused() {
        assertThat(PROFILE.problem("EventDetail/TypeId/Value")).hasValueSatisfying(problem ->
                assertThat(problem).contains("TypeId holds text"));
    }

    @Test
    void anEmptyStepIsRefused() {
        assertThat(PROFILE.problem("/EventDetail/TypeId")).hasValueSatisfying(problem ->
                assertThat(problem).contains("empty step"));
        assertThat(PROFILE.problem("EventDetail//TypeId")).isPresent();
    }

    @Test
    void anAttributeAndAnElementChosenByATableAreAccepted() {
        assertThat(PROFILE.problem("EventDetail/Network/{$verdict}/Rule")).isEmpty();
        assertThat(PROFILE.problem("EventSource/Device/@id")).isEmpty();
    }

    @Test
    void childrenAreInTheOrderTheSchemaRequires() {
        assertThat(PROFILE.childOrder("Event")).containsSubsequence("EventTime", "EventSource", "EventDetail");
        assertThat(PROFILE.childOrder("System")).containsSubsequence("Name", "Environment");
    }

    @Test
    void theRequiredChildrenAreKnown() {
        assertThat(PROFILE.requiredChildren("System")).containsExactly("Name", "Environment");
        assertThat(PROFILE.requiredChildren("EventTime")).containsExactly("TimeCreated");
        assertThat(PROFILE.requiredChildren("EventSource")).contains("System", "Generator");
        assertThat(PROFILE.requiredChildren("NoSuchElement")).isEmpty();
        assertThat(PROFILE.requiredChoices("EventSource")).containsExactly(List.of("Device", "Door"));
        assertThat(PROFILE.requiredChoices("System")).isEmpty();
    }

    @Test
    void theRecordOfEventLogging4IsEventNotTheSharingDataBeforeIt() {
        // Events holds an optional SharingData before its Events from 4.0.0. Taken as the record, it refused
        // every path a mapping wrote, because SharingData holds text.
        final TargetProfile profile = MappingFixtures.eventLogging410();

        assertThat(profile.record()).isEqualTo("Event");
        assertThat(profile.problem("EventTime/TimeCreated")).isEmpty();
        assertThat(profile.problem("EventSource/Device/HostName")).isEmpty();
        assertThat(profile.problem("EventDetail/Authenticate/Action")).isEmpty();
        assertThat(profile.problem("EventDetail/Network/Deny/Source/Device/IPAddress")).isEmpty();
    }

    @Test
    void aMappingThatEventLogging3AcceptsIsNotRefusedForItsPathsBy4() {
        final List<String> records = ComparisonHarness.feeds().stream()
                .filter(feed -> feed.name().equals("fixed-width"))
                .findFirst()
                .orElseThrow()
                .records();
        final String mapping = ComparisonHarness.resource("/stroom/learningflow/mapping/fixed-width.mapping.json");

        final MappingCandidate candidate = MappingCandidate.of(mapping, MappingFixtures.EVENT_LOGGING_4_1_0,
                AiXsltAllowList.hardCoded(), records, ComparisonHarness.FACTS.receivedMs());

        assertThat(candidate.problems()).isEmpty();
        assertThat(candidate.compiled()).isTrue();
    }

    @Test
    void anotherSchemasRecordIsTheChildItsRootMayRepeat() {
        final TargetProfile profile = TargetProfile.of(schema("""
                <xs:element name="Header" type="xs:string" minOccurs="0"/>
                <xs:element name="Entry" type="xs:string" maxOccurs="unbounded"/>""")).orElseThrow();

        assertThat(profile.record()).isEqualTo("Entry");
    }

    @Test
    void anotherSchemasRecordIsItsRootsFirstChildWhereNoneRepeats() {
        final TargetProfile profile = TargetProfile.of(schema("""
                <xs:element name="Entry" type="xs:string"/>
                <xs:element name="Trailer" type="xs:string" minOccurs="0"/>""")).orElseThrow();

        assertThat(profile.record()).isEqualTo("Entry");
    }

    @Test
    void aRootThatHoldsNoElementsHasNoProfile() {
        assertThat(TargetProfile.of(schema(""))).isEmpty();
    }

    // A schema that is not event-logging, whose root Export holds the given element declarations in sequence
    private static TargetSchema schema(final String children) {
        final String xsd = """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:example:export"
                           elementFormDefault="qualified">
                  <xs:element name="Export">
                    <xs:complexType>
                      <xs:sequence>
                %s
                      </xs:sequence>
                    </xs:complexType>
                  </xs:element>
                </xs:schema>""".formatted(children);
        return new TargetSchema(new DocRef(XmlSchemaDoc.TYPE, "export", "export"), "export", "urn:example:export",
                "file://export.xsd", null, "Export", xsd);
    }
}
