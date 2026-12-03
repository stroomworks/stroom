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

package stroom.learningflow.scoring;

import stroom.docref.DocRef;
import stroom.learningflow.extraction.NodeFixture;
import stroom.learningflow.learning.StepResult;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.mapping.EmbeddedMapping;
import stroom.learningflow.mapping.Mapping;
import stroom.learningflow.mapping.MappingCompiler;
import stroom.learningflow.mapping.MappingReader;
import stroom.learningflow.mapping.MappingValidator;
import stroom.learningflow.mapping.TargetProfile;
import stroom.learningflow.shared.Check;
import stroom.learningflow.transformation.StandInXsltStep;
import stroom.learningflow.transformation.StreamFacts;
import stroom.learningflow.transformation.XsltStep;
import stroom.util.shared.StoredError;
import stroom.xmlschema.shared.XmlSchemaDoc;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class TestUnseenValuesScorer {

    private static final TargetSchema EVENT_LOGGING = new TargetSchema(
            new DocRef(XmlSchemaDoc.TYPE, "event-logging-3.0.0", "event-logging v3.0.0"), "event-logging v3.0.0",
            TargetSchema.EVENT_LOGGING, "file://event-logging-v3.0.0.xsd", "3.0.0", "Events",
            NodeFixture.eventLoggingSchema());
    private static final TargetProfile PROFILE = TargetProfile.of(EVENT_LOGGING).orElseThrow();
    private static final StreamFacts FACTS = new StreamFacts(1L, "FEED", "Raw Events",
            Instant.parse("2026-09-21T12:00:00Z").toEpochMilli(), Map.of());
    private static final String MAPPING = resource("/stroom/learningflow/mapping/fixed-width.mapping.json");
    private static final List<String> RECORDS = List.of(
            record("20260921091500", "ALICE", "TSO01", "LOGON", "GRANTED", "PASSWORD OK"),
            record("20260921091618", "CAROL", "CICS1", "LOGON", "DENIED", "BAD PASSWORD"),
            record("20260921091744", "ERIN", "TSO01", "LOGOFF", "GRANTED", "NORMAL END"));

    @Test
    void aRecordHoldingAnUnseenValueIsMarkedUnexpected() {
        final Score score = score(compiled(MAPPING)).orElseThrow();

        assertThat(score.type()).isEqualTo(Check.UNSEEN);
        assertThat(score.diagnostics()).isEmpty();
        assertThat(score.value()).isEqualTo(1.0);
    }

    /// The transform may be given a whole document of records at once. Changing one record's field then
    /// marks that record unexpected while the others still become events, which is right, and must not be taken for
    /// the record becoming an event.
    @Test
    void aWholeDocumentOfRecordsIsJudgedOnTheOneRecordThatChanged() {
        final String document = "<records xmlns=\"records:2\">" + String.join("", RECORDS.stream()
                .map(record -> record.replace("<records xmlns=\"records:2\">", "").replace("</records>", ""))
                .toList()) + "</records>";
        final String stylesheet = compiled(MAPPING);
        final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), stylesheet, List.of(document));

        final Score score = new UnseenValuesScorer().score(null, new Attempted(XsltStep.ELEMENT_TYPE, false, "",
                new StepResult("", List.of()), null, stylesheet, FACTS, rerun), null).orElseThrow();

        assertThat(score.diagnostics()).isEmpty();
        assertThat(score.value()).isEqualTo(1.0);
    }

    /// Two tables read the action. A value neither has seen reaches both, and the one record marked
    /// unexpected is right for both.
    @Test
    void twoTablesOnOneFieldAreJudgedTogether() {
        final String twoTables = MAPPING
                .replace("\"tables\": {", """
                        "tables": {
                            "typeId": { "from": "$action", "rows": { "LOGON": "Sign-on", "LOGOFF": "Sign-off" } },""")
                .replace("\"EventDetail/TypeId\": \"$action\"", "\"EventDetail/TypeId\": \"$typeId\"");

        final Score score = score(compiled(twoTables)).orElseThrow();

        assertThat(score.diagnostics()).isEmpty();
        assertThat(score.value()).isEqualTo(1.0);
    }

    /// A table only the logon kind uses is not reached by a logoff record, whose event does not use it, so
    /// changing that record's result is not taken for the table failing to mark it.
    @Test
    void aTableOneKindUsesIsJudgedOnlyOnThatKindsRecords() {
        final String kinds = """
                {
                  "input": "records:2",
                  "record": "record",
                  "values": {
                    "time": "data[@name='time']/@value",
                    "user": "normalize-space(data[@name='user']/@value)",
                    "action": "normalize-space(data[@name='action']/@value)",
                    "result": "normalize-space(data[@name='result']/@value)"
                  },
                  "tables": {
                    "granted": { "from": "$result", "rows": { "GRANTED": "true", "DENIED": "false" } }
                  },
                  "time": { "from": "$time" },
                  "output": {
                    "EventSource/System/Name": "'Mainframe'",
                    "EventSource/System/Environment": "'Test'",
                    "EventSource/Generator": "'Sign-on log'",
                    "EventSource/Device/Name": "data[@name='terminal']/@value",
                    "EventSource/User/Id": "$user",
                    "EventDetail/TypeId": "$action"
                  },
                  "kinds": [
                    { "name": "logoff", "when": "$action = 'LOGOFF'",
                      "output": { "EventDetail/Authenticate/Action": "'Logoff'",
                                 "EventDetail/Authenticate/User/Id": "$user" } },
                    { "name": "logon", "when": "$action = 'LOGON'",
                      "output": { "EventDetail/Authenticate/Action": "'Logon'",
                                 "EventDetail/Authenticate/User/Id": "$user",
                                 "EventDetail/Authenticate/Outcome/Success": "$granted" } }
                  ]
                }
                """;
        // A logoff record first, so that the table would be reached first on a record whose kind does not use it
        final String stylesheet = compiled(kinds);
        final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), stylesheet,
                List.of(RECORDS.get(2), RECORDS.get(0), RECORDS.get(1)));

        final Score score = new UnseenValuesScorer().score(null, new Attempted(XsltStep.ELEMENT_TYPE, false, "",
                new StepResult("", List.of()), null, stylesheet, FACTS, rerun), null).orElseThrow();

        assertThat(score.diagnostics()).isEmpty();
        assertThat(score.value()).isEqualTo(1.0);
    }

    @Test
    void aContainsTableWithARowTheMarkerHoldsIsLeftUnjudgedRatherThanFailed() {
        // "EN" is in the marker, so the marker would be taken for that row; the table cannot be tested this way
        final String json = MAPPING.replace("\"from\": \"$result\",", "\"from\": \"$result\", \"match\": \"contains\",")
                .replace("\"DENIED\": \"false\"", "\"EN\": \"false\"");
        assertThat(json).contains("\"match\": \"contains\"").contains("\"EN\": \"false\"");

        final Score score = score(compiled(json)).orElseThrow();

        assertThat(score.diagnostics()).isEmpty();
        assertThat(score.value()).isEqualTo(1.0);
    }

    @Test
    void aStylesheetEditedByHandSinceItWasCompiledFails() {
        // Edited to give an unseen action a meaning, where its mapping relearns
        final String edited = compiled(MAPPING).replace(" else ()\"/>", " else 'Logon'\"/>");

        final Score score = score(edited).orElseThrow();

        assertThat(score.value()).isZero();
        assertThat(messages(score)).singleElement().asString().contains("changed since it was compiled");
    }

    @Test
    void aStylesheetThatDoesNotDoWhatItsMappingDeclaresFails() {
        // The same edit with its digest left matching, as a broken compiler would write it: the check catches
        // what the stylesheet does, not only whether it was edited
        final String stylesheet = MappingCompiler.compile(settled(MAPPING), PROFILE)
                .replace(" else ()\"/>", " else 'Logon'\"/>");

        final Score score = score(EmbeddedMapping.embed(stylesheet, MAPPING)).orElseThrow();

        assertThat(messages(score)).anySatisfy(message -> assertThat(message)
                .contains("should be marked Unexpected, but the translation wrote an event"));
        assertThat(score.value()).isLessThan(1.0);
    }

    @Test
    void aStylesheetLearnedAsXsltHasNothingToMeasure() {
        final String plain = MappingCompiler.compile(settled(MAPPING), PROFILE);

        assertThat(score(plain)).isEmpty();
    }

    private static String compiled(final String json) {
        final MappingReader.Read read = MappingReader.read(json);
        assertThat(read.problems()).isEmpty();
        return EmbeddedMapping.embed(MappingCompiler.compile(settled(json), PROFILE), json);
    }

    /// A mapping with how its times are written settled from the records the check is run on.
    private static Mapping settled(final String json) {
        return MappingValidator.settled(MappingReader.read(json).mapping(), RECORDS, null);
    }

    private static Optional<Score> score(final String stylesheet) {
        final Rerun rerun = Rerun.of(new StandInXsltStep(FACTS), stylesheet, RECORDS);
        return new UnseenValuesScorer().score(null, new Attempted(XsltStep.ELEMENT_TYPE, false, "",
                new StepResult("", List.of()), null, stylesheet, FACTS, rerun), null);
    }

    private static List<String> messages(final Score score) {
        return score.diagnostics().stream().map(StoredError::getMessage).toList();
    }

    private static String record(final String time,
                                 final String user,
                                 final String terminal,
                                 final String action,
                                 final String result,
                                 final String reason) {
        return "<records xmlns=\"records:2\"><record>" + data("time", time) + data("user", user)
               + data("terminal", terminal) + data("action", action) + data("result", result)
               + data("reason", reason) + "</record></records>";
    }

    private static String data(final String name, final String value) {
        return "<data name=\"" + name + "\" value=\"" + value + "\"/>";
    }

    private static String resource(final String name) {
        try (InputStream in = TestUnseenValuesScorer.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("No resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
