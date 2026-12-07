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

package stroom.learningflow.client.component;

import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.shared.MappingPreviewLeaf;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestOutputLines {

    private static final String ACTION = MappingKeys.slot(null, "EventDetail/Authenticate/Action");
    private static final String TYPE = MappingKeys.slot("logon", "EventSource/Device/@Type");

    @Test
    void eachLineTakesTheSlotOfTheValueItShows() {
        final List<String> lines = List.of(
                "<Event xmlns=\"event-logging:3\">",
                "   <EventTime>",
                "      <TimeCreated>2026-09-21T09:15:00.000Z</TimeCreated>",
                "   </EventTime>",
                "   <EventSource>",
                "      <Device Type=\"Server\"/>",
                "   </EventSource>",
                "   <EventDetail>",
                "      <Authenticate>",
                "         <Action>Logon</Action>",
                "      </Authenticate>",
                "   </EventDetail>",
                "</Event>");
        final List<MappingPreviewLeaf> leaves = List.of(
                new MappingPreviewLeaf("EventTime/TimeCreated", "2026-09-21T09:15:00.000Z", MappingKeys.TIME),
                new MappingPreviewLeaf("EventSource/Device/@Type", "Server", TYPE),
                new MappingPreviewLeaf("EventDetail/Authenticate/Action", "Logon", ACTION));

        assertThat(OutputLines.keys(lines, leaves)).containsExactlyElementsOf(Arrays.asList(
                null, null, MappingKeys.TIME, null, null, TYPE, null, null, null, ACTION, null, null, null));
    }

    @Test
    void aMarkerHasNoSlot() {
        assertThat(OutputLines.keys(List.of("<Skipped xmlns=\"learningflow:skips\" reason=\"kind heartbeat\"/>"),
                List.of())).containsExactly((String) null);
        assertThat(OutputLines.keys(List.of(), List.of())).isEmpty();
    }
}
