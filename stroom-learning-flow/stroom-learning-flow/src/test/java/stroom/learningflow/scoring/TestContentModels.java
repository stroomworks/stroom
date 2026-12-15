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
import static org.assertj.core.api.Assertions.tuple;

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

    @Test
    void whatARecordHoldsIsListedInSchemaOrderAndSaysWhatEachIs() {
        final List<ContentModels.Child> children = MODELS.childrenAt(List.of("Event"), List.of());

        assertThat(children).extracting(ContentModels.Child::name)
                .containsSubsequence("EventTime", "EventSource", "EventDetail");
        assertThat(child(children, "EventTime")).satisfies(eventTime -> {
            assertThat(eventTime.holds()).isTrue();
            assertThat(eventTime.text()).isFalse();
            assertThat(eventTime.attribute()).isFalse();
        });
    }

    @Test
    void aTimeIsTextThatIsADateAndTime() {
        final List<ContentModels.Child> children = MODELS.childrenAt(List.of("Event"), List.of("EventTime"));

        assertThat(child(children, "TimeCreated")).satisfies(created -> {
            assertThat(created.text()).isTrue();
            assertThat(created.dateTime()).isTrue();
            assertThat(created.holds()).isFalse();
        });
    }

    @Test
    void whatIsListedAtAPathFollowsThePath() {
        final List<ContentModels.Child> authenticate = MODELS.childrenAt(List.of("Event"),
                List.of("EventDetail", "Authenticate"));

        assertThat(child(authenticate, "Action")).satisfies(action -> {
            assertThat(action.text()).isTrue();
            assertThat(action.holds()).isFalse();
            assertThat(action.dateTime()).isFalse();
        });
        assertThat(child(authenticate, "User").holds()).isTrue();
        assertThat(MODELS.childrenAt(List.of("Event"), List.of("EventDetail", "Process")))
                .extracting(ContentModels.Child::name)
                .doesNotContain("LogonType");
    }

    @Test
    void attributesComeAfterElementsThroughTypesAndGroups() {
        final ContentModels models = new ContentModels(List.of("""
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:s="urn:s:1" targetNamespace="urn:s:1">
                  <xs:attribute name="Seen" type="xs:dateTime"/>
                  <xs:attributeGroup name="Ids">
                    <xs:attribute name="Id" type="xs:string"/>
                  </xs:attributeGroup>
                  <xs:complexType name="Base">
                    <xs:sequence><xs:element name="Where" type="xs:string"/></xs:sequence>
                    <xs:attributeGroup ref="s:Ids"/>
                  </xs:complexType>
                  <xs:element name="Record">
                    <xs:complexType>
                      <xs:complexContent>
                        <xs:extension base="s:Base">
                          <xs:sequence>
                            <xs:element name="Note">
                              <xs:complexType>
                                <xs:simpleContent>
                                  <xs:extension base="xs:string">
                                    <xs:attribute name="Lang" type="xs:string"/>
                                  </xs:extension>
                                </xs:simpleContent>
                              </xs:complexType>
                            </xs:element>
                            <xs:element name="Marker"><xs:complexType/></xs:element>
                          </xs:sequence>
                          <xs:attribute ref="s:Seen"/>
                        </xs:extension>
                      </xs:complexContent>
                    </xs:complexType>
                  </xs:element>
                </xs:schema>"""));

        final List<ContentModels.Child> children = models.childrenAt(List.of("Record"), List.of());

        assertThat(children).extracting(ContentModels.Child::name, ContentModels.Child::attribute)
                .containsExactly(
                        tuple("Where", false),
                        tuple("Note", false),
                        tuple("Marker", false),
                        tuple("Id", true),
                        tuple("Seen", true));
        assertThat(child(children, "Seen").dateTime()).isTrue();
        assertThat(child(children, "Note")).satisfies(note -> {
            assertThat(note.text()).isTrue();
            assertThat(note.holds()).isTrue();
        });
        assertThat(child(children, "Marker")).satisfies(marker -> {
            assertThat(marker.text()).isFalse();
            assertThat(marker.holds()).isFalse();
        });
        assertThat(models.childrenAt(List.of("Record"), List.of("Note")))
                .extracting(ContentModels.Child::name)
                .containsExactly("Lang");
    }

    @Test
    void aPathTheSchemaDoesNotHaveOrThatEndsAtAnAttributeHoldsNothing() {
        assertThat(MODELS.childrenAt(List.of("Event"), List.of("EventDetail", "Process", "Logon"))).isEmpty();
        assertThat(MODELS.childrenAt(List.of("NoSuchElement"), List.of())).isEmpty();
        assertThat(MODELS.childrenAt(List.of("Event"), List.of("EventSource", "@Name"))).isEmpty();
    }

    private static ContentModels.Child child(final List<ContentModels.Child> children, final String name) {
        return children.stream()
                .filter(child -> child.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError(name + " is not listed among " + children));
    }
}
