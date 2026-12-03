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
import stroom.learningflow.learning.Question;
import stroom.learningflow.learning.QuestionText;
import stroom.learningflow.learning.Sample;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.TransformLanguage;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;
import stroom.xmlschema.shared.XmlSchemaDoc;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.SchemaFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/// Tests a mapping whose target is not event-logging: a sightings schema whose root holds a `Sighting` per
/// record, with its time in `When`. The paths, required children and choices come from that schema, the
/// time goes where "to" says, and the question shows none of event-logging's paths.
class TestMappingForAnotherSchema {

    private static final String XSD = read("/stroom/learningflow/learning/sightings.xsd");
    private static final TargetSchema SIGHTINGS = new TargetSchema(
            new DocRef(XmlSchemaDoc.TYPE, "schema-sightings", "sightings"), "urn:sightings:2", "urn:sightings:2",
            "file://sightings-v2.4.xsd", "2.4", "Sightings", XSD);
    private static final TargetProfile PROFILE = TargetProfile.of(SIGHTINGS).orElseThrow();
    private static final StreamFacts FACTS = new StreamFacts(1L, "FEED", "Raw Events",
            Instant.parse("2026-09-21T12:00:00Z").toEpochMilli(), Map.of());
    private static final List<String> RECORDS = List.of(
            sighting("2026-09-21T09:15:00.000Z", "SU1234", "wood", "Robin", "2", "jsmith"),
            sighting("2026-09-21T09:40:00.000Z", "SU1235", "wet", "Heron", "1", "akhan"),
            sighting("2026-09-21T10:05:00.000Z", "SU1236", "wood", "Wren", "3", "jsmith"));
    private static final String MAPPING = """
            {
              "input": "records:2",
              "record": "record",
              "values": { "observer": "normalize-space(data[@name='observer']/@value)" },
              "tables": {
                "habitat": { "from": "data[@name='habitat']/@value",
                             "rows": { "wood": "woodland", "wet": "wetland" } }
              },
              "time": { "from": "data[@name='time']/@value", "to": "When" },
              "output": {
                "Where/Grid": "data[@name='grid']/@value",
                "Where/Habitat": "$habitat",
                "Bird/Species": "data[@name='species']/@value",
                "Bird/Count": "data[@name='count']/@value",
                "Observer": "$observer"
              }
            }""";

    @Test
    void aMappingForAnotherSchemaIsValidatedAgainstItAndWritesValidOutput() throws Exception {
        final Mapping mapping = MappingReader.read(MAPPING).mapping();

        assertThat(MappingValidator.validate(mapping, PROFILE, AiXsltAllowList.hardCoded(), RECORDS)).isEmpty();
        final String stylesheet = MappingCompiler.compile(MappingValidator.settled(mapping, RECORDS, null), PROFILE);
        final StepResult result = new StandInXsltStep(FACTS).run(stylesheet, RECORDS.getFirst());

        assertThat(result.diagnostics()).isEmpty();
        assertThat(result.output()).contains("<Sightings").contains("<When>2026-09-21T09:15:00.000Z</When>")
                .contains("<Habitat>woodland</Habitat>").doesNotContain("Event");
        // The root's own required attributes are not the mapping's to write (event-logging's Version is
        // written by the compiler), so the schema's Version is added here before the output is validated
        final String output = result.output().replaceFirst("<Sightings", "<Sightings Version=\"2.4\"");
        assertThatCode(() -> SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                .newSchema(new StreamSource(new StringReader(XSD))).newValidator()
                .validate(new StreamSource(new StringReader(output))))
                .doesNotThrowAnyException();
    }

    @Test
    void aTimeWithNoTargetIsToldWhereItMayGo() {
        final Mapping noTo = MappingReader.read(MAPPING.replace(", \"to\": \"When\"", "")).mapping();
        final Mapping notATime = MappingReader.read(MAPPING.replace("\"to\": \"When\"", "\"to\": \"Observer\""))
                .mapping();

        assertThat(MappingValidator.validate(noTo, PROFILE, AiXsltAllowList.hardCoded(), RECORDS))
                .anySatisfy(problem -> {
                    assertThat(problem.pointer()).isEqualTo("/time");
                    assertThat(problem.message()).contains("has no EventTime/TimeCreated")
                            .contains("with \"to\"").contains("\"When\"");
                });
        assertThat(MappingValidator.validate(notATime, PROFILE, AiXsltAllowList.hardCoded(), RECORDS))
                .anySatisfy(problem -> {
                    assertThat(problem.pointer()).isEqualTo("/time/to");
                    assertThat(problem.message()).contains("does not type as a date and time")
                            .contains("\"When\"");
                });
    }

    @Test
    void theOutputsRequiredChoiceIsTheSchemasOwn() {
        final Mapping noAnimal = MappingReader.read(MAPPING
                .replace("    \"Bird/Species\": \"data[@name='species']/@value\",\n", "")
                .replace("    \"Bird/Count\": \"data[@name='count']/@value\",\n", "")).mapping();

        assertThat(MappingValidator.validate(noAnimal, PROFILE, AiXsltAllowList.hardCoded(), RECORDS))
                .anySatisfy(problem -> assertThat(problem.message())
                        .contains("Sighting must hold one of Bird, Mammal").contains("e.g. Bird/..."));
    }

    @Test
    void theQuestionDescribesTheTargetsOutputAndNotEventLoggings() {
        final LearningFlowDoc doc = LearningFlowDoc.builder().uuid("d").name("sightings")
                .transformLanguage(TransformLanguage.MAPPING).build();
        final String text = QuestionText.of(doc, SIGHTINGS).render(new Question.Configuration("XSLTFilter", "XSLT",
                new Sample("a,b\n", Map.of("Feed", "BIRDS")), "<records xmlns=\"records:2\"/>", null, null,
                List.of(), false, Question.Records.UNKNOWN, List.of(), false, List.of()));

        assertThat(text).contains("\"output\": what one record becomes, as paths in the target schema below "
                                  + "<Sighting>, e.g. \"When\"")
                .contains("\"to\": the path of the element it goes in")
                .contains("e.g. \"When\"")
                .doesNotContain("EventDetail")
                .doesNotContain("EventTime/TimeCreated")
                .doesNotContain("Remote access")
                .doesNotContain("${");
    }

    @Test
    void theOlderNameEventIsStillRead() {
        final MappingReader.Read old = MappingReader.read(MAPPING.replace("\"output\": {", "\"event\": {"));
        final MappingReader.Read both = MappingReader.read(MAPPING.replace("\"output\": {",
                "\"event\": { \"Observer\": \"$observer\" }, \"output\": {"));

        assertThat(old.problems()).isEmpty();
        assertThat(old.mapping().event()).containsKey("Where/Grid");
        assertThat(both.problems()).singleElement().satisfies(problem ->
                assertThat(problem.message()).contains("older name of \"output\""));
    }

    private static String sighting(final String time,
                                   final String grid,
                                   final String habitat,
                                   final String species,
                                   final String count,
                                   final String observer) {
        return "<records xmlns=\"records:2\"><record>" + data("time", time) + data("grid", grid)
               + data("habitat", habitat) + data("species", species) + data("count", count)
               + data("observer", observer) + "</record></records>";
    }

    private static String data(final String name, final String value) {
        return "<data name=\"" + name + "\" value=\"" + value + "\"/>";
    }

    private static String read(final String name) {
        try (InputStream in = TestMappingForAnotherSchema.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("No resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
