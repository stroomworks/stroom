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
import stroom.learningflow.mapping.TargetGuidance.PathNote;
import stroom.xmlschema.shared.XmlSchemaDoc;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests reading what a target schema tells a Learning Flow about writing it: from the schema's own
/// `xs:appinfo`, or for event-logging without one, from the built-in copy.
class TestTargetGuidance {

    static final String ANNOTATED = read("sightings-annotated.xsd");
    static final String PLAIN = read("/stroom/learningflow/learning/sightings.xsd");

    @Test
    void aSchemaCarriesItsOwnGuidanceAndPaths() {
        final TargetGuidance guidance = TargetGuidance.fromSchema(ANNOTATED).orElseThrow();

        assertThat(guidance.guidance())
                .describedAs("its white space collapsed into one paragraph")
                .contains("One Sighting per animal seen, or per group of the same species.");
        assertThat(guidance.paths()).containsExactly(
                new PathNote("Bird", "A bird, of any kind."),
                new PathNote("Bird/Species", "Its common name, as the observer wrote it."),
                new PathNote("Where/Altitude", "Not in this schema."),
                new PathNote("Observer", null));
        assertThat(guidance.noteOn("Bird/Species")).contains("Its common name, as the observer wrote it.");
        assertThat(guidance.noteOn("Observer")).isEmpty();
        assertThat(guidance.noteOn("Mammal")).isEmpty();
    }

    @Test
    void aSchemaWithoutTheAnnotationCarriesNone() {
        assertThat(TargetGuidance.fromSchema(PLAIN)).isEmpty();

        final TargetGuidance guidance = TargetGuidance.of(schema("urn:sightings:2", PLAIN));
        assertThat(guidance.guidance()).isEmpty();
        assertThat(guidance.paths()).isEmpty();
    }

    @Test
    void aSchemaThatDoesNotParseCarriesNone() {
        assertThat(TargetGuidance.fromSchema("<xs:schema")).isEmpty();
        assertThat(TargetGuidance.fromSchema(null)).isEmpty();
        assertThat(TargetGuidance.fromSchema("")).isEmpty();
    }

    @Test
    void eventLoggingWithoutTheAnnotationIsGivenTheBuiltInGuidance() {
        // Event-logging's schemas carry no annotation yet, so its guidance is the built-in copy, whether the
        // document names event-logging or names no target at all
        assertThat(TargetGuidance.of(MappingFixtures.EVENT_LOGGING)).isSameAs(TargetGuidance.eventLogging());
        assertThat(TargetGuidance.of(null)).isSameAs(TargetGuidance.eventLogging());

        final TargetGuidance builtIn = TargetGuidance.eventLogging();
        assertThat(builtIn.guidance()).hasValueSatisfying(text -> assertThat(text)
                .contains("Write no placeholder such as Unknown"));
        // LF18D to LF18F: the words that kept the client's address off the server's Device
        assertThat(builtIn.noteOn("EventSource/Device")).hasValueSatisfying(text -> assertThat(text)
                .contains("the host that wrote the record")
                .contains("the terminal or workstation it was recorded at"));
        assertThat(builtIn.noteOn("EventSource/Client")).hasValueSatisfying(text -> assertThat(text)
                .contains("never in Device"));
        assertThat(builtIn.noteOn("EventSource/Device/Location")).hasValueSatisfying(text -> assertThat(text)
                .contains("never in a host name"));
    }

    @Test
    void anEventLoggingSchemaThatCarriesItsOwnGuidanceIsGivenThatInstead() {
        final TargetGuidance guidance = TargetGuidance.of(schema(TargetSchema.EVENT_LOGGING, ANNOTATED));

        assertThat(guidance).isNotSameAs(TargetGuidance.eventLogging());
        assertThat(guidance.noteOn("Bird")).contains("A bird, of any kind.");
    }

    @Test
    void everyPathOfTheBuiltInGuidanceIsInEventLogging() {
        // The built-in copy is written for every version and a path a version lacks is left out of the list,
        // so a misspelt path would be left out in silence. Event-logging 3.0.0, the oldest the module's tests
        // have, has every one
        final TargetProfile profile = MappingFixtures.eventLogging();

        assertThat(TargetGuidance.eventLogging().paths())
                .isNotEmpty()
                .allSatisfy(note -> assertThat(profile.declaredAt(note.path()))
                        .describedAs(note.path())
                        .isPresent());
    }

    static TargetSchema schema(final String namespace, final String text) {
        return new TargetSchema(new DocRef(XmlSchemaDoc.TYPE, "schema-1", "schema"), "schema", namespace,
                "file://schema.xsd", "1", "Sightings", text);
    }

    private static String read(final String file) {
        try (InputStream in = TestTargetGuidance.class.getResourceAsStream(file)) {
            if (in == null) {
                throw new IllegalStateException("The fixture " + file + " is not on the classpath");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
