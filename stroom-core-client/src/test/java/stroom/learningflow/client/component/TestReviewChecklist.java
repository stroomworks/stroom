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

import stroom.learningflow.shared.MappingEdge;
import stroom.learningflow.shared.MappingKeys;
import stroom.learningflow.shared.MappingKindView;
import stroom.learningflow.shared.MappingPreview;
import stroom.learningflow.shared.MappingPreviewField;
import stroom.learningflow.shared.MappingPreviewRecord;
import stroom.learningflow.shared.MappingPreviewRecord.Outcome;
import stroom.learningflow.shared.MappingRowView;
import stroom.learningflow.shared.MappingSlotView;
import stroom.learningflow.shared.MappingTableView;
import stroom.learningflow.shared.MappingTimeView;
import stroom.learningflow.shared.MappingValueView;
import stroom.learningflow.shared.MappingView;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class TestReviewChecklist {

    /// The fixed-width sign-on log's mapping, with a skipped kind.
    private static final MappingView FIXED_WIDTH = new MappingView(MappingView.InputKind.RECORDS, "records:2",
            "record",
            List.of(new MappingValueView("user", "data[@name='user']/@value"),
                    new MappingValueView("result", "data[@name='result']/@value")),
            List.of(new MappingTableView("granted", "$result", MappingTableView.Match.EQUALS,
                    List.of(new MappingRowView("GRANTED", "true"), new MappingRowView("DENIED", "false")))),
            new MappingTimeView("$time", "yyyyMMddHHmmss"),
            List.of(MappingSlotView.of("EventSource/User/Id", "$user"),
                    MappingSlotView.of("EventSource/System/Environment", "'Production'"),
                    MappingSlotView.of("EventDetail/Authenticate/Outcome/Success", "$granted")),
            List.of(new MappingKindView("heartbeat", "$action = 'PING'", "Heartbeats are not events", List.of()),
                    new MappingKindView("session", "true()", null,
                            List.of(MappingSlotView.of("EventDetail/Authenticate/Outcome/Reason", "\"Other\"")))),
            "{}", false, List.of());
    /// The Windows Security mapping's kinds, each saying who did it, and no table or time.
    private static final MappingView WINDOWS = new MappingView(MappingView.InputKind.XML, "events", "Event",
            List.of(),
            List.of(new MappingTableView("logonType", "EventData/Data[@Name='LogonType']",
                    MappingTableView.Match.CONTAINS, List.of(new MappingRowView("2", "Interactive")))),
            null,
            List.of(MappingSlotView.of("EventDetail/TypeId", "$id")),
            List.of(new MappingKindView("logon", "$id = '4624'", null,
                            List.of(MappingSlotView.of("EventSource/User/Id", "$target"))),
                    new MappingKindView("process", "$id = '4688'", null,
                            List.of(MappingSlotView.of("EventSource/User/Id", "$subject")))),
            "{}", false, List.of());
    /// Both fields the records shown hold are read.
    private static final List<MappingEdge> READ = List.of(
            new MappingEdge(MappingKeys.field("user"), MappingKeys.value("user")),
            new MappingEdge(MappingKeys.field("terminal"), MappingKeys.value("terminal")));

    @Test
    void eachTableKindAndSlotToJudgeIsAnItemInOrder() {
        final List<ReviewChecklist.Item> items = ReviewChecklist.of(preview(FIXED_WIDTH, READ, Map.of(
                MappingKeys.kind("heartbeat"), 1, MappingKeys.kind("session"), 4)));

        assertThat(items).extracting(ReviewChecklist.Item::section).containsExactly(
                ReviewChecklist.TABLES, ReviewChecklist.KINDS, ReviewChecklist.KINDS, ReviewChecklist.WHO,
                ReviewChecklist.FIXED, ReviewChecklist.FIXED, ReviewChecklist.TIME);
        assertThat(items.get(0)).isEqualTo(new ReviewChecklist.Item(ReviewChecklist.TABLES, "Table granted",
                "Reads $result: \"GRANTED\" → true, \"DENIED\" → false. Any other code holds the stream for "
                + "relearning.", MappingKeys.table("granted")));
        assertThat(items.get(1).words()).isEqualTo("When $action = 'PING', its records are skipped: Heartbeats are "
                                                   + "not events. 1 of the stream's 5 records is of this kind.");
        assertThat(items.get(2).words()).isEqualTo("When true(), it writes EventDetail/Authenticate/Outcome/Reason "
                                                   + "= \"Other\". 4 of the stream's 5 records are of this kind.");
        assertThat(items.get(3)).isEqualTo(new ReviewChecklist.Item(ReviewChecklist.WHO, "Who did it",
                "EventSource/User/Id = $user. Check it names the person who acted, not the one acted on.",
                MappingKeys.slot(null, "EventSource/User/Id")));
        assertThat(items.subList(4, 6)).extracting(ReviewChecklist.Item::title, ReviewChecklist.Item::words)
                .containsExactly(
                        tuple("EventSource/System/Environment",
                                "Always \"Production\"."),
                        tuple("EventDetail/Authenticate/Outcome/Reason (kind session)",
                                "Always \"Other\"."));
        assertThat(items.get(6).words()).isEqualTo("Read from $time, written as yyyyMMddHHmmss. A time that can't "
                                                   + "be read holds the record for relearning.");
    }

    @Test
    void eachKindsUserIsJudgedAndWhatIsMissingIsSaid() {
        final List<ReviewChecklist.Item> items = ReviewChecklist.of(preview(WINDOWS, READ, Map.of()));

        assertThat(items.get(0).words()).startsWith("Reads EventData/Data[@Name='LogonType'], matching codes it "
                                                    + "contains: \"2\" → Interactive.");
        assertThat(items).filteredOn(item -> item.section().equals(ReviewChecklist.WHO))
                .extracting(ReviewChecklist.Item::title, ReviewChecklist.Item::key)
                .containsExactly(
                        tuple("Who did it (kind logon)",
                                MappingKeys.slot("logon", "EventSource/User/Id")),
                        tuple("Who did it (kind process)",
                                MappingKeys.slot("process", "EventSource/User/Id")));
        assertThat(items.get(1).words()).endsWith("0 of the stream's 5 records are of this kind.");
        assertThat(items.get(items.size() - 1)).isEqualTo(new ReviewChecklist.Item(ReviewChecklist.TIME, "Time",
                "The mapping reads no time from the record, so every event has the time it was processed.", null));
        assertThat(items).extracting(ReviewChecklist.Item::section).doesNotContain(ReviewChecklist.FIXED);
    }

    @Test
    void anEventThatNamesNoOneSaysSo() {
        final MappingView noUser = new MappingView(MappingView.InputKind.RECORDS, "records:2", "record", List.of(),
                List.of(), null, List.of(MappingSlotView.of("EventDetail/TypeId", "'x''y'")), List.of(), "{}",
                false, List.of());

        final List<ReviewChecklist.Item> items = ReviewChecklist.of(preview(noUser, READ, Map.of()));

        assertThat(items.get(0).title()).isEqualTo("Who did it");
        assertThat(items.get(0).key()).isNull();
        assertThat(items).extracting(ReviewChecklist.Item::section)
                .describedAs("'x''y' is not one quoted text")
                .doesNotContain(ReviewChecklist.FIXED);
    }

    @Test
    void theFieldsNothingReadsAreOneItemButNotThoseOnlyASuggestedRecordHolds() {
        final List<ReviewChecklist.Item> one = ReviewChecklist.of(preview(FIXED_WIDTH, READ.subList(0, 1),
                Map.of()));
        final List<ReviewChecklist.Item> two = ReviewChecklist.of(preview(FIXED_WIDTH, List.of(), Map.of()));

        assertThat(one.get(one.size() - 1)).isEqualTo(new ReviewChecklist.Item(ReviewChecklist.UNREAD,
                "Fields never read", "Nothing reads the field terminal, so it isn't in the event. Worth a look: it "
                                     + "may be detail lost.", null,
                List.of(new ReviewChecklist.Part("terminal", MappingKeys.field("terminal")))));
        assertThat(ReviewChecklist.partsText(one.get(one.size() - 1))).isEqualTo("The field");
        final ReviewChecklist.Item both = two.get(two.size() - 1);
        assertThat(both.words()).isEqualTo("Nothing reads these 2 fields, so they aren't in the event. Worth a "
                                           + "look: each may be detail lost.");
        assertThat(both.parts()).extracting(ReviewChecklist.Part::name)
                .describedAs("not the field only the suggested record holds")
                .containsExactly("user", "terminal");
        assertThat(ReviewChecklist.partsText(both)).isEqualTo("The 2 fields");
        assertThat(ReviewChecklist.of(preview(FIXED_WIDTH, READ, Map.of()))).extracting(ReviewChecklist.Item::section)
                .doesNotContain(ReviewChecklist.UNREAD);
    }

    @Test
    void theItemsNotTickedAreNamedBeforeApproving() {
        final ReviewChecklist.Item table = new ReviewChecklist.Item(ReviewChecklist.TABLES, "Table granted", "…",
                null);
        final ReviewChecklist.Item time = new ReviewChecklist.Item(ReviewChecklist.TIME, "Time", "…", null);

        assertThat(ReviewChecklist.unticked(List.of(table, time), 9))
                .isEqualTo(" 2 of 9 items of the review checklist aren't ticked: Table granted, Time.");
        assertThat(ReviewChecklist.unticked(List.of(time), 9))
                .isEqualTo(" 1 of 9 items of the review checklist isn't ticked: Time.");
        assertThat(ReviewChecklist.unticked(List.of(), 9)).isEmpty();
        assertThat(ReviewChecklist.ticked(3, 9)).isEqualTo("3 of 9 ticked. Tick each you agree with.");
        assertThat(ReviewChecklist.ticked(9, 9)).isEqualTo("All 9 ticked.");
        assertThat(ReviewChecklist.ticked(0, 0)).isEqualTo("Nothing to check.");
        assertThat(ReviewChecklist.of(null)).isEmpty();
        assertThat(ReviewChecklist.of(MappingPreview.refused("No"))).isEmpty();
    }

    // A preview of five records, one shown holding the fields user and terminal, and one suggested holding another
    private static MappingPreview preview(final MappingView view,
                                          final List<MappingEdge> edges,
                                          final Map<String, Integer> uses) {
        final MappingPreviewRecord record = record(List.of("user", "terminal"), null);
        final MappingPreviewRecord suggested = record(List.of("user", "copied"), "granted: not in the sample");
        return new MappingPreview(view, edges, List.of(record, suggested), 5, uses, null);
    }

    private static MappingPreviewRecord record(final List<String> fields, final String suggestion) {
        return new MappingPreviewRecord(1, null, fields.stream()
                .map(name -> new MappingPreviewField(name, "x", null, null))
                .toList(), "<record/>", List.of(), null, Outcome.EVENT, null, "<Event/>", List.of(), true, suggestion,
                List.of());
    }
}
