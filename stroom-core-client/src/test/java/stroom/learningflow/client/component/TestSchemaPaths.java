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

import stroom.learningflow.shared.TargetSchemaNode;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestSchemaPaths {

    private static final TargetSchemaNode EVENT_TIME = node("EventTime", false, false, true, false);
    private static final TargetSchemaNode TIME_CREATED = node("TimeCreated", false, true, false, true);
    private static final TargetSchemaNode ACTION = node("Action", false, true, false, false);
    private static final TargetSchemaNode NOTE = node("Note", false, true, true, false);
    private static final TargetSchemaNode MARKER = node("Marker", false, false, false, false);
    private static final TargetSchemaNode NAME = node("Name", true, true, false, false);

    @Test
    void aPlainPathSplitsIntoItsSteps() {
        assertThat(SchemaPaths.steps("EventSource/User/Id")).contains(List.of("EventSource", "User", "Id"));
        assertThat(SchemaPaths.steps(" Data/@Name ")).contains(List.of("Data", "@Name"));
        assertThat(SchemaPaths.steps("Time_Created.v-2")).contains(List.of("Time_Created.v-2"));
    }

    @Test
    void aPathThePickerCannotWalkToHasNoSteps() {
        assertThat(SchemaPaths.steps(null)).isEmpty();
        assertThat(SchemaPaths.steps("  ")).isEmpty();
        assertThat(SchemaPaths.steps("/Event/EventSource")).isEmpty();
        assertThat(SchemaPaths.steps("EventSource/")).isEmpty();
        assertThat(SchemaPaths.steps("Data[@Name='x']/@Value")).isEmpty();
        assertThat(SchemaPaths.steps("not(EventDetail/Authenticate)")).isEmpty();
        assertThat(SchemaPaths.steps("../User")).isEmpty();
        assertThat(SchemaPaths.steps("@Name/Id")).isEmpty();
        assertThat(SchemaPaths.steps("2Fast")).isEmpty();
    }

    @Test
    void stepsJoinBackIntoThePath() {
        assertThat(SchemaPaths.join(List.of("Data", "@Name"))).isEqualTo("Data/@Name");
        assertThat(SchemaPaths.join(List.of())).isEmpty();
    }

    @Test
    void whatIsOfferedLeadsToWhatThePathNeedsAndMatchesTheFilter() {
        final List<TargetSchemaNode> nodes = List.of(EVENT_TIME, TIME_CREATED, ACTION, NOTE, MARKER, NAME);

        assertThat(SchemaPaths.offered(nodes, SchemaPathKind.TEXT, null))
                .containsExactly(EVENT_TIME, TIME_CREATED, ACTION, NOTE, NAME);
        assertThat(SchemaPaths.offered(nodes, SchemaPathKind.DATE_TIME, ""))
                .containsExactly(EVENT_TIME, TIME_CREATED, NOTE);
        assertThat(SchemaPaths.offered(nodes, SchemaPathKind.TEXT, " time "))
                .containsExactly(EVENT_TIME, TIME_CREATED);
        assertThat(SchemaPaths.offered(nodes, SchemaPathKind.ANY, null))
                .containsExactly(EVENT_TIME, TIME_CREATED, ACTION, NOTE, MARKER, NAME);
        assertThat(SchemaPaths.offered(null, SchemaPathKind.TEXT, "x")).isEmpty();
    }

    @Test
    void aPathEndsOnlyWhereItsKindAllows() {
        assertThat(SchemaPaths.canEnd(ACTION, SchemaPathKind.TEXT)).isTrue();
        assertThat(SchemaPaths.canEnd(ACTION, SchemaPathKind.DATE_TIME)).isFalse();
        assertThat(SchemaPaths.canEnd(TIME_CREATED, SchemaPathKind.DATE_TIME)).isTrue();
        assertThat(SchemaPaths.canEnd(EVENT_TIME, SchemaPathKind.TEXT)).isFalse();
        assertThat(SchemaPaths.canEnd(EVENT_TIME, SchemaPathKind.ANY)).isTrue();
        assertThat(SchemaPaths.canEnd(MARKER, SchemaPathKind.ANY)).isTrue();
    }

    @Test
    void eachSaysWhatItHolds() {
        assertThat(SchemaPaths.holds(TIME_CREATED)).isEqualTo("A date and time");
        assertThat(SchemaPaths.holds(ACTION)).isEqualTo("Text");
        assertThat(SchemaPaths.holds(NOTE)).isEqualTo("Text, and more inside");
        assertThat(SchemaPaths.holds(EVENT_TIME)).isEqualTo("More inside");
        assertThat(SchemaPaths.holds(MARKER)).isEqualTo("Nothing");
        assertThat(SchemaPaths.name(NAME)).isEqualTo("@Name");
        assertThat(SchemaPaths.name(ACTION)).isEqualTo("Action");
    }

    @Test
    void theTrailStartsAtTheRecord() {
        assertThat(SchemaPaths.record(List.of("Event"))).isEqualTo("Event");
        assertThat(SchemaPaths.record(List.of("Sighting", "Header"))).isEqualTo("Sighting or Header");
        assertThat(SchemaPaths.record(List.of())).isEqualTo("Record");
        assertThat(SchemaPaths.record(null)).isEqualTo("Record");
    }

    private static TargetSchemaNode node(final String name,
                                         final boolean attribute,
                                         final boolean text,
                                         final boolean holds,
                                         final boolean dateTime) {
        return new TargetSchemaNode(name, attribute, text, holds, dateTime, null);
    }
}
