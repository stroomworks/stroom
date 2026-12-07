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

import stroom.learningflow.learning.TargetSchema;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests the list of paths the mapping question gives the model in place of the schema's structure.
class TestTargetPaths {

    private static final String FOOTER = "The schema allows more than is listed. Write another path only where "
                                         + "none of these fits; where a path is wrong, Stroom says what each "
                                         + "step may hold.";

    @Test
    void aSmallSchemaIsListedWholeWithWhatEachPathNeeds() {
        // Every leaf, in schema order, each with what the checks will hold the mapping to: the required
        // paths, the choice the record must make, the values Habitat allows, and that When is filled by
        // "time". All of it fits, so there is no note that more exists
        final String text = TargetPaths.of(profile(TestTargetGuidance.PLAIN), none(), null);

        assertThat(text).isEqualTo("""
                The paths below <Sighting> that "output" may write, in schema order. "required" marks a path \
                every <Sighting> must have, and "required in X" one that must be written wherever anything in X \
                is. [ | ] are the only values the schema allows.
                - <Sighting> holds exactly one of: Bird, Mammal
                - When (required; date and time; name it as "time"'s "to")
                - Where/Grid (required)
                - Where/Habitat (required) [woodland | wetland | coastal]
                - Bird/Species (required in Bird)
                - Bird/Count
                - Mammal/Species (required in Mammal)
                - Mammal/Count
                - Observer""");
    }

    @Test
    void aSchemasGuidanceChoosesThePathsAndSaysWhatTheyAreFor() {
        // The required paths are always listed; beyond them only what the guidance names. Where/Altitude is
        // not in the schema and is left out; Bird holds elements and is listed for what it is for
        final String text = TargetPaths.of(profile(TestTargetGuidance.ANNOTATED),
                TargetGuidance.fromSchema(TestTargetGuidance.ANNOTATED).orElseThrow(), null);

        assertThat(text).isEqualTo("""
                The paths below <Sighting> that "output" may write, in schema order. "required" marks a path \
                every <Sighting> must have, and "required in X" one that must be written wherever anything in X \
                is. [ | ] are the only values the schema allows. A line for an element that holds others says \
                what it is for.
                - <Sighting> holds exactly one of: Bird, Mammal
                - When (required; date and time; name it as "time"'s "to")
                - Where/Grid (required)
                - Where/Habitat (required) [woodland | wetland | coastal]
                - Bird: A bird, of any kind.
                - Bird/Species (required in Bird): Its common name, as the observer wrote it.
                - Observer
                """ + FOOTER);
    }

    @Test
    void eventLoggingIsListedFromItsBuiltInGuidance() {
        final String text = TargetPaths.of(MappingFixtures.eventLogging(), TargetGuidance.eventLogging(),
                Mapping.TIME_PATH);

        assertThat(text)
                .contains("\n- EventTime/TimeCreated (required; date and time; \"time\" fills it, so leave it "
                          + "out of \"output\")\n")
                .contains("\n- EventSource/System/Name (required): The system the records come from.\n")
                .contains("\n- EventDetail holds exactly one of: Authenticate, Authorise, Search,")
                .contains("\n- EventDetail/TypeId (required): ")
                .contains("\n- EventSource/Client: The device a user or program connected from")
                // Values follow the path: Authenticate's Action, not Process's
                .contains("\n- EventDetail/Authenticate/Action (required in EventDetail/Authenticate) [Logon | "
                          + "Logoff |")
                .contains("\n- EventDetail/Process/Action (required in EventDetail/Process) [Startup | ")
                .contains("\n- EventDetail/Authenticate/Outcome/Success (true or false)\n")
                .doesNotContain("in that order")
                .doesNotContain("Element order")
                .endsWith(FOOTER);
        assertThat(text.indexOf("EventSource/Device/HostName"))
                .describedAs("in schema order, whatever order the guidance names them in")
                .isLessThan(text.indexOf("EventSource/Client/HostName"))
                .isGreaterThan(text.indexOf("EventSource/System/Name"));
        assertThat(lines(text)).hasSizeLessThanOrEqualTo(TargetPaths.LINES);
    }

    @Test
    void aLargeSchemaWithoutGuidanceIsListedNearestFirstWithinTheBudget() {
        // Event-logging read as if it were any other schema: thousands of paths, so the required ones and
        // those nearest the record are listed, and the list says there is more
        final TargetSchema unguided = TestTargetGuidance.schema("urn:other:1",
                MappingFixtures.EVENT_LOGGING.text());
        final String text = TargetPaths.of(MappingFixtures.eventLogging(), TargetGuidance.of(unguided), null);
        final List<String> lines = lines(text);

        assertThat(lines).hasSizeLessThanOrEqualTo(TargetPaths.LINES);
        assertThat(String.join("\n", lines).length()).isLessThanOrEqualTo(TargetPaths.BUDGET);
        assertThat(lines)
                .anySatisfy(line -> assertThat(line).startsWith("EventSource/System/Name (required): "))
                .anySatisfy(line -> assertThat(line).startsWith("EventSource/Generator (required): "))
                .anySatisfy(line -> assertThat(line).startsWith("EventDetail/TypeId (required): "));
        assertThat(text).endsWith(FOOTER);
    }

    @Test
    void aSchemaThatNestsAnElementInItselfIsListedOnce() {
        final TargetProfile profile = profile("""
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:g:1">
                  <xs:element name="Groups">
                    <xs:complexType><xs:sequence>
                      <xs:element name="Group" type="GroupType" maxOccurs="unbounded"/>
                    </xs:sequence></xs:complexType>
                  </xs:element>
                  <xs:complexType name="GroupType"><xs:sequence>
                    <xs:element name="Name" type="xs:string"/>
                    <xs:element name="Group" type="GroupType" minOccurs="0"/>
                  </xs:sequence></xs:complexType>
                </xs:schema>""", "Groups");

        assertThat(lines(TargetPaths.of(profile, none(), null))).containsExactly("Name (required)");
    }

    @Test
    void withoutGuidanceAPathIsDescribedByTheFirstSentenceOfItsDocumentation() {
        // Not cut at the full stop of "e.g.", which event-logging's documentation is full of
        final TargetProfile profile = profile("""
                <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="urn:d:1">
                  <xs:element name="Records">
                    <xs:complexType><xs:sequence>
                      <xs:element name="Record" maxOccurs="unbounded">
                        <xs:complexType><xs:sequence>
                          <xs:element name="Who" type="xs:string" minOccurs="0">
                            <xs:annotation><xs:documentation>The person, e.g. a clerk, who did it. Never a
                            team.</xs:documentation></xs:annotation>
                          </xs:element>
                          <xs:element name="Allowed" type="xs:boolean"/>
                        </xs:sequence></xs:complexType>
                      </xs:element>
                    </xs:sequence></xs:complexType>
                  </xs:element>
                </xs:schema>""", "Records");

        assertThat(lines(TargetPaths.of(profile, none(), null))).containsExactly(
                "Who: The person, e.g. a clerk, who did it.",
                "Allowed (required; true or false)");
    }

    private static List<String> lines(final String text) {
        return text.lines()
                .filter(line -> line.startsWith("- "))
                .map(line -> line.substring(2))
                .toList();
    }

    private static TargetGuidance none() {
        return TargetGuidance.of(TestTargetGuidance.schema("urn:other:1", "<xs:schema/>"));
    }

    private static TargetProfile profile(final String xsd) {
        return profile(xsd, "Sightings");
    }

    private static TargetProfile profile(final String xsd, final String root) {
        final TargetSchema schema = TestTargetGuidance.schema("urn:test:1", xsd);
        return TargetProfile.of(new TargetSchema(schema.docRef(), schema.name(), schema.namespaceURI(),
                schema.systemId(), schema.version(), root, xsd)).orElseThrow();
    }
}
