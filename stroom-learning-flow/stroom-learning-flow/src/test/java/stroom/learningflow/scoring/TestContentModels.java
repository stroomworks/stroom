/*
 * Copyright 2016-2026 Crown Copyright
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

import stroom.learningflow.extraction.NodeFixture;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the content-model hints, which describe an element's allowed content to the model, against the real
/// event-logging 3.0.0 schema.
///
/// The cases are ones a live run with a real model had to work out one failed attempt at a time, for want of
/// such a hint.
class TestContentModels {

    private static final ContentModels MODELS = new ContentModels(List.of(NodeFixture.eventLoggingSchema()));

    @Test
    void doorIsDescribedWhole() {
        final List<String> door = MODELS.describe("Door");
        assertThat(door).isNotEmpty();
        assertThat(door.get(0))
                .startsWith("Door (in ")
                .contains("Name, Description?, Location {")
                .contains("SingleEntry, RemoveAll")
                .contains("It is one alternative of ((Device, Client?, Server?) | Door); another may be simpler");
    }

    @Test
    void theParentOfDescriptionAndTypeIsAlert() {
        final List<String> parents = MODELS.describeParentsOf("Description", List.of("Type"));
        assertThat(parents).hasSize(1);
        assertThat(parents.get(0)).startsWith("Alert contains, in order: Type [Vulnerability | IDS | Malware | "
                                              + "Network | Change | Error | Other], Severity?");
    }

    @Test
    void aRequiredEnumeratedChildCarriesItsValues() {
        // A live run proposed an Alert with Type "Alarm", which the schema does not allow, so the hint lists the
        // allowed values.
        assertThat(MODELS.describe("Alert").get(0)).contains("Type [Vulnerability | IDS | Malware | Network | Change "
                                                             + "| Error | Other]");
        assertThat(MODELS.namespace()).contains("event-logging:3");
    }

    @Test
    void aSequenceInsideAChoiceStaysARun() {
        // EventSource's choice in 3.0.0 is a Device with an optional Client and Server, or a Door. It is not
        // four alternatives, which is what flattening the sequence would wrongly suggest.
        assertThat(MODELS.describe("EventSource").get(0)).contains("((Device, Client?, Server?) | Door)");
    }

    @Test
    void anInventedChildStillFindsItsParentByWhatWasExpected() {
        assertThat(MODELS.describeParentsOf("Message", List.of("Type")))
                .anyMatch(text -> text.startsWith("Alert contains, in order: Type"));
    }

    @Test
    void anUnknownElementIsNothing() {
        assertThat(MODELS.describe("NoSuchElement")).isEmpty();
    }

    @Test
    void theRepeatingChildrenAreOnlyThoseTheParentMayHoldMoreThanOneOf() {
        assertThat(MODELS.repeatingChildrenOf("Events")).containsExactly("Event");
        assertThat(MODELS.repeatingChildrenOf("System")).isEmpty();
        assertThat(MODELS.repeatingChildrenOf("NoSuchElement")).isEmpty();
    }

    @Test
    void whatIsDeclaredAtAPathFollowsThePathNotTheName() {
        // Event-logging declares Action in each branch with its own values. A list of paths that gave every
        // Action the values of every other would offer a Process the value Logon
        final ContentModels.Declared authenticate = MODELS.declaredAt("Event",
                List.of("EventDetail", "Authenticate", "Action")).orElseThrow();
        final ContentModels.Declared process = MODELS.declaredAt("Event",
                List.of("EventDetail", "Process", "Action")).orElseThrow();

        assertThat(authenticate.values()).contains("Logon", "Logoff").doesNotContain("Execute");
        assertThat(process.values()).contains("Execute").doesNotContain("Logon");
    }

    @Test
    void aPathDeclaresItsTypeAndAPlainTextOneNoValues() {
        assertThat(MODELS.declaredAt("Event", List.of("EventTime", "TimeCreated")))
                .hasValueSatisfying(declared -> assertThat(declared.dateTime()).isTrue());
        assertThat(MODELS.declaredAt("Event", List.of("EventDetail", "Authenticate", "Outcome", "Success")))
                .hasValueSatisfying(declared -> assertThat(declared.bool()).isTrue());
        assertThat(MODELS.declaredAt("Event", List.of("EventSource", "Device", "HostName")))
                .hasValueSatisfying(declared -> {
                    assertThat(declared.values()).isEmpty();
                    assertThat(declared.dateTime()).isFalse();
                    assertThat(declared.bool()).isFalse();
                });
    }

    @Test
    void aPathTheSchemaDoesNotHaveDeclaresNothing() {
        assertThat(MODELS.declaredAt("Event", List.of("EventDetail", "Process", "Logon"))).isEmpty();
        assertThat(MODELS.declaredAt("NoSuchElement", List.of())).isEmpty();
    }

    @Test
    void aReferenceIsFollowedToTheGlobalDeclarationAndItsDocumentationRead() {
        final ContentModels models = new ContentModels(List.of("""
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:s="urn:s:1" targetNamespace="urn:s:1">
                  <xs:element name="Record">
                    <xs:complexType><xs:sequence><xs:element ref="s:Where"/></xs:sequence></xs:complexType>
                  </xs:element>
                  <xs:element name="Where">
                    <xs:annotation><xs:documentation>  Where it was
                        seen. Grid first.  </xs:documentation></xs:annotation>
                    <xs:simpleType><xs:restriction base="xs:string">
                      <xs:enumeration value="north"/><xs:enumeration value="south"/>
                    </xs:restriction></xs:simpleType>
                  </xs:element>
                </xs:schema>"""));

        assertThat(models.declaredAt("Record", List.of("Where"))).hasValueSatisfying(declared -> {
            assertThat(declared.values()).containsExactly("north", "south");
            assertThat(declared.documentation()).isEqualTo("Where it was seen. Grid first.");
        });
    }
}
