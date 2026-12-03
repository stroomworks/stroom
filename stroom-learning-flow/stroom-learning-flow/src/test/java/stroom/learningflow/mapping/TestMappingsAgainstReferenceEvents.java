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

import stroom.learningflow.extraction.DataSplitterStep;
import stroom.learningflow.extraction.JsonStep;
import stroom.learningflow.extraction.NodeFixture;
import stroom.learningflow.extraction.RecordSplit;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.scenario.Scenarios;
import stroom.learningflow.scoring.Attempted;
import stroom.learningflow.scoring.ConfinedXml;
import stroom.learningflow.scoring.MarkerScorer;
import stroom.learningflow.scoring.Rerun;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.transformation.AiXsltAllowList;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;
import stroom.learningflow.transformation.XsltStep;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/// Hand-written mappings for scenario feeds that have reference events: each is read, validated against
/// its sample, compiled, run over the feed's parsed records, and must make the same events as the
/// reference, while marking unexpected any record whose action the sample did not hold.
class TestMappingsAgainstReferenceEvents {

    private static final NodeFixture NODE = new NodeFixture();
    private static final TargetProfile PROFILE = MappingFixtures.eventLogging();
    private static final StreamFacts FACTS = new StreamFacts(1L, "FEED", "Raw Events",
            Instant.parse("2026-09-21T12:00:00Z").toEpochMilli(), Map.of());

    @Test
    void fixedWidthMakesTheReferenceEvents() {
        final Compiled compiled = compiled("fixed-width.mapping.json", "fixed-width.ds3.xml", "fixed-width.log");

        assertThat(events(compiled.output())).isEqualTo(events(Scenarios.resource("fixed-width.events.xml")));
    }

    @Test
    void fixedWidthMarksAnUnseenActionUnexpected() {
        final Compiled compiled = compiled("fixed-width.mapping.json", "fixed-width.ds3.xml", "fixed-width.log");
        final String unseen = compiled.records().getFirst()
                .replaceFirst("value=\"LOGON\\s*\"", "value=\"CHGPASS\"");
        assertThat(unseen).contains("CHGPASS");

        final String output = new StandInXsltStep(FACTS).run(compiled.stylesheet(), unseen).output();

        assertThat(output).doesNotContain("<Event>").contains("<Unexpected").contains("CHGPASS");
    }

    @Test
    void csvMultilineMakesTheReferenceEvents() {
        final Compiled compiled = compiled("csv-multiline.mapping.json", "csv-multiline.ds3.xml",
                "csv-multiline.csv");

        assertThat(events(compiled.output())).isEqualTo(events(Scenarios.resource("csv-multiline.events.xml")));
    }

    @Test
    void windowsSecurityMakesTheReferenceEventsWithAKindForEachEventId() {
        final Compiled compiled = compiledXml("windows-security.mapping.json", "windows-security.xml");

        assertThat(events(compiled.output())).isEqualTo(events(Scenarios.resource("windows-security.events.xml")));
    }

    @Test
    void windowsSecurityMarksAnUnseenEventIdUnexpected() {
        final Compiled compiled = compiledXml("windows-security.mapping.json", "windows-security.xml");
        final String unseen = compiled.records().getFirst().replaceFirst("<EventID>\\d+</EventID>",
                "<EventID>4625</EventID>");

        final String output = new StandInXsltStep(FACTS).run(compiled.stylesheet(), unseen).output();

        assertThat(output).doesNotContain("<Event>").contains("<Unexpected").contains("no kind matches the record");
    }

    @Test
    void recordsJsonMakesTheReferenceEventsWithAKindForEachRecordKind() {
        final Compiled compiled = compiledJson("records-json.mapping.json", "records.json", 3);

        assertThat(events(compiled.output())).isEqualTo(events(Scenarios.resource("records.events.xml")));
    }

    @Test
    void recordsJsonLinesMakesTheReferenceEvents() {
        final Compiled compiled = compiledJson("records-jsonl.mapping.json", "records.jsonl", 1);

        assertThat(events(compiled.output())).isEqualTo(events(Scenarios.resource("records.events.xml")));
    }

    @Test
    void recordsJsonLinesMarksAnUnseenOutcomeAndAnUnseenKindUnexpected() {
        final Compiled compiled = compiledJson("records-jsonl.mapping.json", "records.jsonl", 1);
        final StandInXsltStep step = new StandInXsltStep(FACTS);
        final String login = compiled.records().getFirst();
        final String locked = login.replaceFirst(">success<", ">locked<");
        final String refresh = login.replaceFirst(">login<", ">refresh<");
        assertThat(locked).contains(">locked<");
        assertThat(refresh).contains(">refresh<");

        assertThat(step.run(compiled.stylesheet(), locked).output())
                .doesNotContain("<Event>").contains("<Unexpected").contains("locked");
        assertThat(step.run(compiled.stylesheet(), refresh).output())
                .doesNotContain("<Event>").contains("<Unexpected").contains("no kind matches the record");
    }

    @Test
    void remainingStarListsEveryFieldOfAJsonRecordNoValueReadsWithItsNestedKey() {
        // LF18D: a JSON mapping could not say "the rest of the fields", so the session id and duration of a
        // logout were lost; "data" found nothing in JSON and "*" was refused
        final String json = resource("records-jsonl.mapping.json").replace(
                "\"EventDetail/Authenticate/User/Id\": \"$user\"",
                "\"EventDetail/Authenticate/User/Id\": \"$user\",\n"
                + "    \"EventDetail/Description\": { \"remaining\": \"*\" }");
        assertThat(json).contains("\"remaining\": \"*\"");
        final String parsed = new JsonStep().run(null, Scenarios.resource("records.jsonl")).output();

        final Compiled compiled = compiledText(json, RecordSplit.split(parsed, 1));

        // Only the logouts hold a field nothing reads; a login's Description is empty and left out
        assertThat(compiled.output())
                .contains("<Description>session.id=s-0703 session.seconds=240</Description>")
                .contains("<Description>session.id=s-0711 session.seconds=720</Description>");
        assertThat(compiled.output().split("<Description>", -1)).hasSize(4);
    }

    @Test
    void remainingStarListsAnXmlRecordsUnreadElementsAndAttributesByTheirPaths() {
        // LF18E/F: a plain XML record's fields are elements and attributes, which "*" did not list, so the
        // mapping had to write each by hand or lose it
        final String json = """
                {
                  "input": "xml",
                  "record": "entry",
                  "values": {
                    "user": "normalize-space(actor/login)",
                    "host": "string(session/host)",
                    "did": "string(did)"
                  },
                  "time": { "from": "when" },
                  "output": {
                    "EventSource/System/Name": "'DocVault'",
                    "EventSource/System/Environment": "'Test'",
                    "EventSource/Generator": "'DocVault'",
                    "EventSource/Device/HostName": "$host",
                    "EventSource/User/Id": "$user",
                    "EventDetail/TypeId": "$did",
                    "EventDetail/Description": { "remaining": "*" }
                  },
                  "kinds": [
                    { "name": "logon", "when": "$did = 'login'", "output": {
                        "EventDetail/Authenticate/Action": "'Logon'", "EventDetail/Authenticate/User/Id": "$user" } },
                    { "name": "logoff", "when": "$did = 'logout'", "output": {
                        "EventDetail/Authenticate/Action": "'Logoff'", "EventDetail/Authenticate/User/Id": "$user" } },
                    { "name": "open", "when": "$did = 'open'", "output": {
                        "EventDetail/View/Document/Name": "string(document/@path)" } }
                  ]
                }
                """;

        final Compiled compiled = compiledText(json, RecordSplit.split(Scenarios.resource("nested-audit.xml"), 1));

        // What the values read (login, host, did, the time, the path) is left out; the rest is listed
        assertThat(compiled.output())
                .contains("<Description>actor.department=ops id=a1 session.client.ip=10.1.2.3</Description>")
                .contains("<Description>actor.department=ops id=a2 session.client.ip=10.1.2.3 document.size=48213 "
                          + "document.classification=internal</Description>");
    }

    @Test
    void remainingThatListsNoFieldOfTheSampleIsRefusedSayingWhichFormFits() {
        final String json = resource("records-jsonl.mapping.json").replace(
                "\"EventDetail/Authenticate/User/Id\": \"$user\"",
                "\"EventDetail/Authenticate/User/Id\": \"$user\",\n"
                + "    \"EventDetail/Description\": { \"remaining\": \"data\" }");
        final String parsed = new JsonStep().run(null, Scenarios.resource("records.jsonl")).output();
        final MappingReader.Read read = MappingReader.read(json);

        final List<MappingProblem> problems = MappingValidator.validate(read.mapping(), PROFILE,
                AiXsltAllowList.hardCoded(), RecordSplit.split(parsed, 1), FACTS.receivedMs());

        assertThat(problems).singleElement().satisfies(problem -> {
            assertThat(problem.pointer()).isEqualTo("/output/EventDetail~1Description");
            assertThat(problem.message()).startsWith("{\"remaining\": \"data\"} lists no field of any record")
                    .contains("Write {\"remaining\": \"*\"}");
        });
    }

    @Test
    void theWindowsMappingIsNotTakenForDecidingOnTheNamesOfItsFields() {
        // Data Name="TargetUserName" names a field; changing the name is not changing a code the mapping
        // decides on. With only logons in the sample the hidden-decision check once took it for one
        final List<String> logons = RecordSplit.split(Scenarios.resource("windows-security.xml"), 1).stream()
                .filter(record -> record.contains("<EventID>4624</EventID>"))
                .toList();
        assertThat(logons).isNotEmpty();
        final Mapping mapping = MappingReader.read(resource("windows-security.mapping.json")).mapping();

        assertThat(HiddenDecisions.find(mapping, PROFILE, logons)).isEmpty();
    }

    @Test
    void theCompiledMappingsPassTheMarkerCheck() {
        for (final Compiled compiled : List.of(
                compiled("fixed-width.mapping.json", "fixed-width.ds3.xml", "fixed-width.log"),
                compiled("csv-multiline.mapping.json", "csv-multiline.ds3.xml", "csv-multiline.csv"),
                compiledJson("records-json.mapping.json", "records.json", 3),
                compiledJson("records-jsonl.mapping.json", "records.jsonl", 1))) {
            final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), compiled.stylesheet(), compiled.records());
            final Attempted step = new Attempted(XsltStep.ELEMENT_TYPE, false, "", new StepResult("", List.of()),
                    null, compiled.stylesheet(), FACTS, rerun);

            final Score score = new MarkerScorer().score(null, step, null).orElseThrow();

            assertThat(score.diagnostics()).isEmpty();
            assertThat(score.value()).isEqualTo(1.0);
        }
    }

    private static Compiled compiled(final String mappingName, final String parser, final String data) {
        final String parsed = new DataSplitterStep(NODE.compiler())
                .run(Scenarios.resource(parser), Scenarios.resource(data))
                .output();
        return compiled(mappingName, RecordSplit.split(parsed, 1));
    }

    private static Compiled compiledJson(final String mappingName, final String data, final int depth) {
        final String parsed = new JsonStep().run(null, Scenarios.resource(data)).output();
        return compiled(mappingName, RecordSplit.split(parsed, depth));
    }

    private static Compiled compiledXml(final String mappingName, final String data) {
        return compiled(mappingName, RecordSplit.split(Scenarios.resource(data), 1));
    }

    private static Compiled compiled(final String mappingName, final List<String> records) {
        return compiledText(resource(mappingName), records);
    }

    private static Compiled compiledText(final String json, final List<String> records) {
        assertThat(records).isNotEmpty();
        final MappingReader.Read read = MappingReader.read(json);
        assertThat(read.problems()).isEmpty();
        assertThat(MappingValidator.validate(read.mapping(), PROFILE, AiXsltAllowList.hardCoded(), records,
                FACTS.receivedMs())).isEmpty();
        final String stylesheet = EmbeddedMapping.embed(MappingCompiler.compile(
                MappingValidator.settled(read.mapping(), records, FACTS.receivedMs()), PROFILE), json);
        final StringBuilder output = new StringBuilder();
        final StandInXsltStep step = new StandInXsltStep(FACTS);
        for (final String record : records) {
            final StepResult result = step.run(stylesheet, record);
            assertThat(result.diagnostics()).isEmpty();
            output.append(result.output());
        }
        return new Compiled(stylesheet, records, output.toString());
    }

    /// The events in a document, each written as one line of its elements and their text with white space
    /// normalised, so that two documents can be compared whatever their indentation.
    private static List<String> events(final String xml) {
        final List<String> events = new ArrayList<>();
        // The output is one Events document per record, so each is read on its own
        for (final String document : xml.split("(?=<\\?xml)")) {
            if (document.isBlank()) {
                continue;
            }
            try {
                final Element root = ConfinedXml.document(document.strip()).getDocumentElement();
                for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
                    if (child instanceof final Element event && "Event".equals(event.getLocalName())) {
                        events.add(line(event));
                    }
                }
            } catch (final Exception e) {
                throw new IllegalStateException(e);
            }
        }
        return events;
    }

    private static String line(final Element element) {
        final StringBuilder line = new StringBuilder(element.getLocalName()).append('(');
        boolean children = false;
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof final Element inner) {
                line.append(line(inner)).append(' ');
                children = true;
            }
        }
        if (!children) {
            line.append(element.getTextContent().strip().replaceAll("\\s+", " "));
        }
        return line.append(')').toString();
    }

    private static String resource(final String name) {
        try (InputStream in = TestMappingsAgainstReferenceEvents.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("No resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /// A mapping compiled and run over its feed.
    ///
    /// @param stylesheet The compiled stylesheet, with the mapping embedded.
    /// @param records    The feed's parsed records, one document each.
    /// @param output     What the stylesheet made of them, one document per record.
    private record Compiled(String stylesheet, List<String> records, String output) {

    }
}
