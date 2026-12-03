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
import stroom.xmlschema.shared.XmlSchemaDoc;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestTargetProfile {

    private static final TargetProfile PROFILE = MappingFixtures.eventLogging();
    // The root of event-logging 4: an optional SharingData, then any number of Event
    private static final String SHARING_FIRST = """
            <xs:element name="SharingData" type="xs:string" minOccurs="0" maxOccurs="1"/>
            <xs:element name="Event" minOccurs="0" maxOccurs="unbounded">
              <xs:complexType><xs:sequence>
                <xs:element name="TypeId" type="xs:string"/>
              </xs:sequence></xs:complexType>
            </xs:element>""";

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
    void theRecordIsTheChildTheRootHoldsManyOfNotAnOptionalOneBeforeIt() {
        final TargetProfile profile = TargetProfile.of(rooted(SHARING_FIRST)).orElseThrow();

        assertThat(profile.record()).isEqualTo("Event");
        assertThat(profile.problem("TypeId")).isEmpty();
    }

    @Test
    void aRepeatingChoiceGivesItsFirstAlternativeAsTheRecord() {
        final TargetProfile profile = TargetProfile.of(rooted("""
                <xs:element name="Header" type="xs:string" minOccurs="0"/>
                <xs:choice maxOccurs="unbounded">
                  <xs:element name="Login" type="xs:string"/>
                  <xs:element name="Logout" type="xs:string"/>
                </xs:choice>""")).orElseThrow();

        assertThat(profile.record()).isEqualTo("Login");
    }

    @Test
    void whereNoChildRepeatsTheRecordIsTheFirstChild() {
        final TargetProfile profile = TargetProfile.of(rooted("""
                <xs:element name="Header" type="xs:string" minOccurs="0"/>
                <xs:element name="Body" type="xs:string"/>""")).orElseThrow();

        assertThat(profile.record()).isEqualTo("Header");
    }

    @Test
    void aRootThatHoldsNoElementsHasNoProfile() {
        assertThat(TargetProfile.of(rooted(""))).isEmpty();
    }

    private static TargetSchema rooted(final String children) {
        final String xsd = """
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:test"
                           elementFormDefault="qualified">
                  <xs:element name="Records">
                    <xs:complexType><xs:sequence>
                %s
                    </xs:sequence></xs:complexType>
                  </xs:element>
                </xs:schema>""".formatted(children);
        return new TargetSchema(new DocRef(XmlSchemaDoc.TYPE, "schema-test", "test"), "test", "urn:test",
                "file://test.xsd", "1.0", "Records", xsd);
    }
}
