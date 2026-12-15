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

import stroom.learningflow.extraction.NodeFixture;
import stroom.learningflow.learning.StepResult;
import stroom.util.shared.StoredError;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests what the conformance check tells the model: every fault each record has, each said once with the
/// records it is in, so that a model can fix them all in one answer rather than one a turn.
class TestSchemaConformanceScorer {

    private static final NodeFixture NODE = new NodeFixture();

    /// An event with two faults, as run LF12-14-D's first stylesheets had: the device's IPAddress given an
    /// element of its own, and a TimeCreated that is not a time, which differs from event to event.
    private static final String TWO_FAULTS = """
              <Event>
                <EventTime><TimeCreated>%s</TimeCreated></EventTime>
                <EventSource><System><Name>Door</Name><Environment>Test</Environment></System>
                  <Generator>CSV</Generator><Device><IPAddress><Value>10.0.0.1</Value></IPAddress></Device>
                  <User><Id>jim</Id></User></EventSource>
                <EventDetail><TypeId>logon</TypeId><Authenticate><Action>Logon</Action><User><Id>jim</Id></User>
                  </Authenticate></EventDetail>
              </Event>
            """;
    private static final String VALID = """
              <Event>
                <EventTime><TimeCreated>2020-06-17T08:00:00.000Z</TimeCreated></EventTime>
                <EventSource><System><Name>Door</Name><Environment>Test</Environment></System>
                  <Generator>CSV</Generator><Device><Name>d</Name></Device><User><Id>jim</Id></User></EventSource>
                <EventDetail><TypeId>logon</TypeId><Authenticate><Action>Logon</Action><User><Id>jim</Id></User>
                  </Authenticate></EventDetail>
              </Event>
            """;

    @Test
    void everyFaultOfEveryRecordIsGivenOnceWithTheRecordsItIsIn() {
        final Score score = score(TWO_FAULTS.formatted("first") + TWO_FAULTS.formatted("second") + VALID);

        assertThat(score.value()).isEqualTo(1.0 / 3);
        final List<String> messages = messages(score);
        assertThat(messages).anySatisfy(message -> assertThat(message)
                .startsWith("2 of 3 record(s) do not validate, with "));
        // Each record's second fault is given too, not only its first
        assertThat(messages).filteredOn(message -> message.startsWith("Records 1, 2: "))
                .anySatisfy(message -> assertThat(message).contains("TimeCreated"))
                .anySatisfy(message -> assertThat(message).contains("IPAddress"));
        assertThat(messages).noneSatisfy(message -> assertThat(message).startsWith("Record 3"));
    }

    @Test
    void anElementThatHoldsAValueOnlyIsSaidToHoldAValueOnly() {
        final Score score = score(TWO_FAULTS.formatted("first"));

        assertThat(messages(score)).contains(
                "IPAddress holds a value only: write the value directly inside it, with no elements of its own");
    }

    @Test
    void faultsThatDifferOnlyInTheValueTheyQuoteAreOneFault() {
        final Map<Integer, List<String>> failing = new LinkedHashMap<>();
        failing.put(1, List.of("cvc-datatype-valid.1.2.1: 'first' is not a valid value for 'dateTime'.",
                "The value 'first' of element 'TimeCreated' is not valid."));
        failing.put(2, List.of("cvc-datatype-valid.1.2.1: 'second' is not a valid value for 'dateTime'.",
                "The value 'second' of element 'TimeCreated' is not valid."));
        failing.put(5, List.of("The value 'fifth' of element 'TimeCreated' is not valid."));
        failing.put(7, List.of("The value 'seventh' of element 'TimeCreated' is not valid."));

        final List<SchemaConformanceScorer.Fault> faults = SchemaConformanceScorer.faults(failing);

        // The fault in most records comes first, quoting the first record's value
        assertThat(faults).hasSize(2);
        assertThat(faults.getFirst().message()).isEqualTo("The value 'first' of element 'TimeCreated' is not valid.");
        assertThat(faults.getFirst().where()).isEqualTo("Records 1, 2, 5 and 1 more");
        assertThat(faults.get(1).message()).startsWith("cvc-datatype-valid.1.2.1: 'first'");
        assertThat(faults.get(1).where()).isEqualTo("Records 1, 2");
    }

    @Test
    void aLongMessageIsShortened() {
        final String pattern = "x".repeat(1000);
        final List<SchemaConformanceScorer.Fault> faults = SchemaConformanceScorer.faults(
                Map.of(1, List.of("cvc-pattern-valid: Value '' is not facet-valid with respect to pattern '"
                                  + pattern + "'")));

        assertThat(faults.getFirst().message()).hasSizeLessThan(310).endsWith("…");
    }

    private static Score score(final String events) {
        final String output = """
                <?xml version="1.0" encoding="UTF-8"?>
                <Events xmlns="event-logging:3" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                        xsi:schemaLocation="event-logging:3 file://event-logging-v3.0.0.xsd" Version="3.0.0">
                """ + events + "</Events>";
        return NODE.schemaConformanceScorer()
                .score(null, new Attempted("XSLTFilter", false, "<a/>", new StepResult(output, List.of())), null)
                .orElseThrow();
    }

    private static List<String> messages(final Score score) {
        return score.diagnostics().stream().map(StoredError::getMessage).toList();
    }
}
