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

import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.shared.MappingKindView;
import stroom.learningflow.shared.MappingRowView;
import stroom.learningflow.shared.MappingSlotView;
import stroom.learningflow.shared.MappingTableView;
import stroom.learningflow.shared.MappingTimeView;
import stroom.learningflow.shared.MappingValueView;
import stroom.learningflow.shared.MappingView;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingViews {

    /// A mapping that uses each part the fixtures don't: a `contains` table, a skipped kind, a slot holding
    /// the remaining fields, and a settled time.
    private static final String EVERY_PART = """
            {
              "input": "records:2",
              "record": "record",
              "values": {
                "time": "data[@name='time']/@value",
                "message": "data[@name='message']/@value"
              },
              "tables": {
                "action": {
                  "from": "$message",
                  "match": "contains",
                  "rows": { "logged on": "Logon", "": "Unknown", "a:b": "Colon" }
                }
              },
              "time": { "from": "$time" },
              "event": {
                "EventSource/System/Name": "'Test'",
                "EventDetail/Unknown": { "remaining": "data" }
              },
              "kinds": [
                { "name": "heartbeat", "when": "$message = 'ping'", "skip": "Heartbeats are not events" },
                {
                  "name": "session",
                  "when": "true()",
                  "event": { "EventDetail/Authenticate/Action": "$action" }
                }
              ]
            }
            """;

    @ParameterizedTest
    @ValueSource(strings = {"fixed-width", "records-jsonl", "windows-security"})
    void everyPartIsKeptInTheOrderTheModelWroteIt(final String fixture) {
        final String json = ComparisonHarness.resource(fixture + ".mapping.json");
        final Mapping mapping = TestMappingCompiler.mapping(json);

        final MappingView view = MappingViews.of(mapping, json, false);

        assertThat(view.getRecord()).isEqualTo(mapping.record());
        assertThat(view.getInputNamespace()).isEqualTo(mapping.input().namespace());
        assertThat(view.getInputKind().name()).isEqualTo(mapping.input().kind().name());
        assertThat(view.getValues()).extracting(MappingValueView::getName)
                .containsExactlyElementsOf(mapping.values().keySet());
        assertThat(view.getValues()).extracting(MappingValueView::getExpression)
                .containsExactlyElementsOf(mapping.values().values());
        assertThat(view.getTables()).extracting(MappingTableView::getName)
                .containsExactlyElementsOf(mapping.tables().keySet());
        for (final MappingTableView table : view.getTables()) {
            assertThat(table.getRows()).extracting(MappingRowView::getCode)
                    .containsExactlyElementsOf(mapping.tables().get(table.getName()).rows().keySet());
        }
        assertThat(view.getEvent()).extracting(MappingSlotView::getPath)
                .containsExactlyElementsOf(mapping.event().keySet());
        assertThat(view.getKinds()).extracting(MappingKindView::getName)
                .containsExactlyElementsOf(mapping.kinds().stream().map(Mapping.Kind::name).toList());
        assertThat(view.getTime().getFrom()).isEqualTo(mapping.time().from());
        assertThat(view.getJson()).isEqualTo(json);
        assertThat(view.isEditedByHand()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"fixed-width", "records-jsonl", "windows-security"})
    void everyPartHasAKeyOfItsOwn(final String fixture) {
        final String json = ComparisonHarness.resource(fixture + ".mapping.json");

        final List<String> keys = keys(MappingViews.of(TestMappingCompiler.mapping(json), json, false));

        assertThat(keys).doesNotHaveDuplicates();
        for (final String key : keys) {
            assertThat(MappingKeys.parse(key)).isNotNull();
        }
    }

    @Test
    void thePartsTheFixturesDontUseAreKept() {
        final Mapping mapping = TestMappingCompiler.mapping(EVERY_PART)
                .withTime(new Mapping.Time("$time", "dd/MM/yyyy HH:mm:ss"));

        final MappingView view = MappingViews.of(mapping, EVERY_PART, true);

        final MappingTableView action = view.getTables().getFirst();
        assertThat(action.getMatch()).isEqualTo(MappingTableView.Match.CONTAINS);
        assertThat(action.getRows()).containsExactly(
                new MappingRowView("logged on", "Logon"),
                new MappingRowView("", "Unknown"),
                new MappingRowView("a:b", "Colon"));
        assertThat(view.getEvent()).containsExactly(
                MappingSlotView.of("EventSource/System/Name", "'Test'"),
                MappingSlotView.remaining("EventDetail/Unknown", "data"));
        assertThat(view.getEvent().get(1).holdsRemaining()).isTrue();
        assertThat(view.getEvent().get(0).holdsRemaining()).isFalse();

        final MappingKindView heartbeat = view.getKinds().get(0);
        assertThat(heartbeat.skips()).isTrue();
        assertThat(heartbeat.getSkip()).isEqualTo("Heartbeats are not events");
        assertThat(heartbeat.getEvent()).isEmpty();
        assertThat(view.getKinds().get(1).skips()).isFalse();

        assertThat(view.getTime()).isEqualTo(new MappingTimeView("$time", "dd/MM/yyyy HH:mm:ss"));
        assertThat(view.isEditedByHand()).isTrue();
        assertThat(keys(view)).doesNotHaveDuplicates()
                .contains(MappingKeys.row("action", ""), MappingKeys.row("action", "a:b"));
    }

    @Test
    void aMappingWithNoTimeHasNone() {
        final String json = EVERY_PART.replace("\"time\": { \"from\": \"$time\" },", "");
        assertThat(json).isNotEqualTo(EVERY_PART);

        assertThat(MappingViews.of(TestMappingCompiler.mapping(json), json, false).getTime()).isNull();
    }

    @Test
    void theMappingIsReadFromItsStylesheet() {
        final String json = TestMappingCompiler.FIXED_WIDTH;
        final String compiled = MappingCompiler.compile(MappingValidator.settled(
                TestMappingCompiler.mapping(), TestMappingCompiler.RECORDS, null), MappingFixtures.eventLogging());
        final String stylesheet = EmbeddedMapping.embed(compiled, json);

        final MappingView view = MappingViews.of(stylesheet);

        assertThat(view).isNotNull();
        assertThat(view.getJson()).isEqualTo(json);
        assertThat(view.isEditedByHand()).isFalse();
        assertThat(view.getValues()).extracting(MappingValueView::getName)
                .containsExactlyElementsOf(TestMappingCompiler.mapping().values().keySet());
        assertThat(MappingViews.of(stylesheet.replace("'Logon'", "'Logoff'")).isEditedByHand()).isTrue();
    }

    @Test
    void aStylesheetWithNoReadableMappingHasNoView() {
        final String compiled = MappingCompiler.compile(MappingValidator.settled(
                TestMappingCompiler.mapping(), TestMappingCompiler.RECORDS, null), MappingFixtures.eventLogging());

        assertThat(MappingViews.of(compiled)).isNull();
        assertThat(MappingViews.of((String) null)).isNull();
        assertThat(MappingViews.of(EmbeddedMapping.embed(compiled, "{\"input\": \"records:2\"}"))).isNull();
    }

    private static List<String> keys(final MappingView view) {
        final List<String> keys = new ArrayList<>();
        view.getValues().forEach(value -> keys.add(MappingKeys.value(value.getName())));
        for (final MappingTableView table : view.getTables()) {
            keys.add(MappingKeys.table(table.getName()));
            table.getRows().forEach(row -> keys.add(MappingKeys.row(table.getName(), row.getCode())));
        }
        if (view.getTime() != null) {
            keys.add(MappingKeys.TIME);
        }
        view.getEvent().forEach(slot -> keys.add(MappingKeys.slot(null, slot.getPath())));
        for (final MappingKindView kind : view.getKinds()) {
            keys.add(MappingKeys.kind(kind.getName()));
            kind.getEvent().forEach(slot -> keys.add(MappingKeys.slot(kind.getName(), slot.getPath())));
        }
        return keys;
    }
}
