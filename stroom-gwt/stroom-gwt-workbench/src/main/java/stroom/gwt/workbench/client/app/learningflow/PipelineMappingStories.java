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

package stroom.gwt.workbench.client.app.learningflow;

import stroom.gwt.workbench.client.app.editors.DocEditors;
import stroom.gwt.workbench.client.app.rest.RequestMatcher;
import stroom.gwt.workbench.client.app.rest.RestFixtures;
import stroom.gwt.workbench.client.app.rest.RestReply;
import stroom.gwt.workbench.client.app.screen.ScreenHarness;
import stroom.gwt.workbench.client.app.screen.StroomDom;
import stroom.gwt.workbench.framework.client.play.Play;
import stroom.gwt.workbench.framework.client.play.Query;
import stroom.gwt.workbench.framework.client.play.TextMatch;
import stroom.gwt.workbench.framework.client.story.StoryContext;
import stroom.gwt.workbench.framework.client.story.StoryLayout;
import stroom.gwt.workbench.framework.client.story.StoryRegistry;
import stroom.learningflow.client.component.MappingTabController;

import com.google.gwt.user.client.ui.Widget;

/// Stories for a Smart Pipeline's **Mapping** tab ([MappingTabController]), `App/Editors/PipelineMapping`,
/// shown in Stroom's real pipeline editor with fake REST replies ([AiPipelines]): a translation learned as a
/// mapping, run again over the stream it learned from, a record at a time in three panes, the record, the
/// mapping and what the record became. The previews are the server's own ([MappingFixtures]).
///
/// | Stroom endpoint | Used for |
/// |---|---|
/// | `POST /learningFlowSupervisor/v1/attempts/find` | the element's learning runs, which offer the translations |
/// | `GET /learningFlowSupervisor/v1/attempts/7/mapping` | the preview of run 7's translation |
/// | `POST /learningFlowSupervisor/v1/attempts/7/mapping/try` | a record with values changed, run through it |
/// | `POST /learningFlowSupervisor/v1/attempts/7/approve` and `…/sendBack` | the draft bar's actions |
public final class PipelineMappingStories {

    private static final String TAB = "Mapping";
    private static final String MAPPING = "/learningFlowSupervisor/v1/attempts/7/mapping";
    private static final String TRY = MAPPING + "/try";
    private static final String APPROVE = "Approve and use it";
    private static final String SEND_BACK = "Send back with notes…";
    private static final String NEXT = "Next record";

    private PipelineMappingStories() {
        // Static utility
    }

    /// Adds the stories to the registry.
    ///
    /// @param registry The registry to add to.
    public static void addTo(final StoryRegistry registry) {
        registry.component("App/Editors/PipelineMapping", PipelineMappingStories.class)
                .layout(StoryLayout.FULLSCREEN)
                // A draft awaiting review: its bar, then the first record of the fixed-width log in three panes.
                .story("Default", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText(TextMatch.startingWith("Run 7 learned this draft"))).toBeVisible();
                    play.expect(play.getByRole("button", StroomDom.button(APPROVE))).toBeVisible();
                    play.expect(play.getByText("Record 1 of 5")).toBeVisible();
                    final Play source = play.within(play.getByRole("region", "Source"));
                    // As received, with each field found in it marked as a span
                    play.expect(source.getByText("ALICE", ".code-lines__span")).toBeVisible();
                    play.expect(source.getByText("PASSWORD OK", ".code-lines__span")).toBeVisible();
                    play.expect(source.getByText(TextMatch.startingWith("user"))).toBeVisible();
                    final Play mapping = play.within(play.getByRole("region", "Mapping"));
                    play.expect(mapping.getByText("$user = normalize-space(data[@name='user']/@value)"))
                            .toBeVisible();
                    play.expect(mapping.getByText("→ \"ALICE\"")).toBeVisible();
                    // The row the record matched is marked
                    play.expect(mapping.getByText("\"GRANTED\" → true").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--hit");
                    play.expect(mapping.getByText("\"DENIED\" → false").closest(".mapping-pane__item"))
                            .not().toHaveClass("mapping-pane__item--hit");
                    final Play event = play.within(play.getByRole("region", "Event"));
                    play.expect(event.getByText("Became an event.")).toBeVisible();
                    play.expect(event.getByText(TextMatch.containing("<Action>Logon</Action>"))).toBeVisible();
                    // There is only one element, so its chooser is hidden
                    play.expect(play.queryByText("Smart Pipeline element")).not().toBeVisible();
                    play.expect(play.getByRole("button", "Previous record")).toHaveAttribute("aria-disabled",
                            "true");
                    DocEditors.expectNoProblems(play);
                })
                // Selecting a row marks what it reads and what reads it in every pane, and the trace bar says so;
                // Esc clears it
                .story("SelectRow", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText(TextMatch.startingWith("Select anything in a pane"))).toBeVisible();
                    final Play mapping = play.within(play.getByRole("region", "Mapping"));
                    play.click(mapping.getByText("\"GRANTED\" → true"));
                    final Play trace = play.within(play.getByRole("region", "Trace"));
                    play.expect(trace.findByText("Row \"GRANTED\" of $granted")).toBeVisible();
                    play.expect(trace.getByText(
                            "In $granted. Read by EventDetail/Authenticate/Outcome/Success.")).toBeVisible();
                    play.expect(trace.getByText("This record matched it.")).toBeVisible();
                    play.expect(trace.getByText("Matched by 2 of the stream's 5 records.")).toBeVisible();
                    play.expect(mapping.getByText("\"GRANTED\" → true").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--selected");
                    play.expect(mapping.getByText("$granted from $result").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--linked");
                    play.expect(mapping.getByText(TextMatch.startingWith("EventDetail/Authenticate/Outcome/Success ="))
                            .closest(".mapping-pane__item")).toHaveClass("mapping-pane__item--linked");
                    // Its field, as parsed and as received, and the line of the event it wrote
                    final Play source = play.within(play.getByRole("region", "Source"));
                    play.expect(source.getByText(TextMatch.startingWith("result")).closest(".code-lines__line"))
                            .toHaveClass("code-lines__line--linked");
                    play.expect(source.getByText("GRANTED", ".code-lines__span"))
                            .toHaveClass("code-lines__span--linked");
                    play.expect(play.within(play.getByRole("region", "Event"))
                            .getByText(TextMatch.containing("<Success>true</Success>")).closest(".code-lines__line"))
                            .toHaveClass("code-lines__line--linked");
                    // What it doesn't touch is dimmed, not marked
                    play.expect(mapping.getByText("\"DENIED\" → false").closest(".mapping-pane__item"))
                            .not().toHaveClass("mapping-pane__item--linked");
                    play.keyboard("{Escape}");
                    play.expect(play.findByText(TextMatch.startingWith("Select anything in a pane"))).toBeVisible();
                    play.expect(mapping.getByText("\"GRANTED\" → true").closest(".mapping-pane__item"))
                            .not().toHaveClass("mapping-pane__item--selected");
                    DocEditors.expectNoProblems(play);
                })
                // Each pane is one tab stop: the arrow keys, Home and End move between its parts, Enter selects
                // one, and the part moved to stays the one Tab reaches
                .story("KeyboardWithinAPane", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    final Play mapping = play.within(play.findByRole("region", "Mapping"));
                    final Query table = mapping.getByText("$granted from $result").closest(".mapping-pane__item");
                    final Query granted = mapping.getByText("\"GRANTED\" → true").closest(".mapping-pane__item");
                    final Query denied = mapping.getByText("\"DENIED\" → false").closest(".mapping-pane__item");
                    play.click(table);
                    play.expect(table).toHaveFocus();
                    play.expect(table).toHaveAttribute("tabindex", "0");
                    play.keyboard("{ArrowDown}");
                    play.expect(granted).toHaveFocus();
                    play.expect(granted).toHaveAttribute("tabindex", "0");
                    play.expect(table).toHaveAttribute("tabindex", "-1");
                    play.keyboard("{ArrowDown}");
                    play.expect(denied).toHaveFocus();
                    play.keyboard("{Enter}");
                    play.expect(denied).toHaveClass("mapping-pane__item--selected");
                    play.expect(denied).toHaveAttribute("aria-pressed", "true");
                    play.keyboard("{ArrowUp}");
                    play.expect(granted).toHaveFocus();
                    play.keyboard("{Home}");
                    play.expect(mapping.getAllByRole("button").first()).toHaveFocus();
                    // A pane whose lines can be selected is reached at a line, not as a whole
                    final Query event = play.getByRole("group", "Output");
                    play.expect(event).toHaveAttribute("tabindex", "-1");
                    play.expect(play.within(event).getByText(TextMatch.containing("<Action>Logon</Action>"))
                            .closest(".code-lines__line")).toHaveAttribute("tabindex", "-1");
                    DocEditors.expectNoProblems(play);
                })
                // Selecting a line of the event selects the slot that wrote it, and steps to another record using it
                .story("SelectSlot", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    final Play event = play.within(play.findByRole("region", "Event"));
                    play.click(event.getByText(TextMatch.containing("<Action>Logon</Action>")));
                    final Play trace = play.within(play.getByRole("region", "Trace"));
                    play.expect(trace.findByText("EventDetail/Authenticate/Action")).toBeVisible();
                    play.expect(trace.getByText("On this record it wrote \"Logon\".")).toBeVisible();
                    play.expect(play.within(play.getByRole("region", "Mapping")).getByText("\"LOGON\" → Logon")
                            .closest(".mapping-pane__item")).toHaveClass("mapping-pane__item--linked");
                    play.expect(play.within(play.getByRole("region", "Source"))
                            .getByText(TextMatch.startingWith("action")).closest(".code-lines__line"))
                            .toHaveClass("code-lines__line--linked");
                    // Records 4 and 5 are held and skipped, so they don't write it; record 2 does
                    play.click(trace.getByRole("button", StroomDom.button("Show record 2, which uses it")));
                    play.expect(play.findByText("Record 2 of 5")).toBeVisible();
                    play.expect(trace.getByText("EventDetail/Authenticate/Action")).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // A field nothing reads is said to be read by nothing, and nothing else is marked
                .story("FieldReadByNothing", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.WINDOWS))
                .withPlay(play -> {
                    openTab(play);
                    final Play source = play.within(play.findByRole("region", "Source"));
                    play.click(source.getByText(TextMatch.startingWith("EventData/Data[@Name='WorkstationName']")));
                    final Play trace = play.within(play.getByRole("region", "Trace"));
                    play.expect(trace.findByText("Field EventData/Data[@Name='WorkstationName']")).toBeVisible();
                    play.expect(trace.getByText(
                            "A field of the record. Nothing in the mapping reads it, so it isn't in the event."))
                            .toBeVisible();
                    play.expect(play.within(play.getByRole("region", "Mapping")).queryAllByText(
                            TextMatch.regex(".", ""), ".mapping-pane__item--linked .mapping-pane__code"))
                            .toHaveLength(0);
                    DocEditors.expectNoProblems(play);
                })
                // The records strip: a chip per record, saying what it became; choosing one shows it, and the arrow
                // keys move between them
                .story("RecordsStrip", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    final Play strip = play.within(play.findByRole("group", "Records shown"));
                    play.expect(strip.getByRole("button", "Record 1: an event, of kind session"))
                            .toHaveAttribute("aria-current", "true");
                    play.click(strip.getByRole("button", "Record 4: held for relearning, of kind session"));
                    play.expect(play.findByText("Record 4 of 5")).toBeVisible();
                    play.expect(strip.getByRole("button", "Record 4: held for relearning, of kind session"))
                            .toHaveClass("mapping-tab__chip--current");
                    play.keyboard("{ArrowRight}");
                    play.expect(play.findByText("Record 5 of 5")).toBeVisible();
                    play.expect(strip.getByRole("button", "Record 5: skipped, of kind heartbeat"))
                            .toHaveAttribute("aria-current", "true");
                    DocEditors.expectNoProblems(play);
                })
                // After the stream's records, a record suggested for each table: a copy of one with a code the table
                // has no row for, held for relearning, with what serving would do
                .story("SuggestedRecord", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    final Play strip = play.within(play.findByRole("group", "Records shown"));
                    final String granted = "Suggested, granted: not in the sample (record 1 with result changed): "
                                           + "held for relearning, of kind session";
                    play.expect(strip.getByRole("button", granted)).toHaveClass("mapping-tab__chip--suggested");
                    play.click(strip.getByRole("button", granted));
                    play.expect(play.findByText("Suggested record: granted: not in the sample")).toBeVisible();
                    play.expect(play.within(play.getByRole("region", "Source")).getByText(
                            "Not a record of the stream: record 1 with result changed to try it.")).toBeVisible();
                    final Play event = play.within(play.getByRole("region", "Event"));
                    play.expect(event.getByText(
                            "Held for relearning, because table granted has no row for \"UNSEEN_CODE\"."))
                            .toBeVisible();
                    play.expect(event.getByText("In service the stream would wait here, and Smart Pipelines would "
                                                + "learn again with this record in view.")).toBeVisible();
                    play.expect(play.within(play.getByRole("region", "Mapping"))
                            .getByText("\"UNSEEN_CODE\" → no row").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--missing");
                    // It is the last record
                    play.expect(play.getByRole("button", NEXT)).toHaveAttribute("aria-disabled", "true");
                    DocEditors.expectNoProblems(play);
                })
                // Changing a value runs the record through the translation on the server, and shows what it became;
                // putting the values back shows the record as it was
                .story("ChangeValues", context -> AiPipelines.render(context, false, AiPipelines.ONE_ELEMENT,
                        routes(LearningFlowFixtures.AWAITING_REVIEW, MappingFixtures.FIXED_WIDTH)
                                .post(TRY, RestReply.json(MappingFixtures.TRIED_MAYBE)), null))
                .withPlay(play -> {
                    openTab(play);
                    play.click(play.findByRole("button", StroomDom.button("Change values")));
                    final Play source = play.within(play.getByRole("region", "Source"));
                    final Play values = play.within(source.getByRole("group", "Values to try"));
                    play.clear(values.getByLabelText("result"));
                    play.type(values.getByLabelText("result"), "MAYBE");
                    play.waitFor(() -> play.expect(play.spy(ScreenHarness.REQUEST_SPY)).toHaveBeenCalledWith(
                            RequestMatcher.post(TRY)
                                    .withJsonBodyContaining("{\"number\": 1, \"fields\": [{\"name\": \"result\", "
                                                            + "\"value\": \"MAYBE\"}]}")
                                    .toSpyMatcher()));
                    final Play event = play.within(play.getByRole("region", "Event"));
                    play.expect(event.findByText(
                            "Held for relearning, because table granted has no row for \"MAYBE\".")).toBeVisible();
                    play.expect(source.getByText(
                            "Not a record of the stream: record 1 with result changed to try it.")).toBeVisible();
                    play.click(play.getByRole("button", StroomDom.button("Put the values back")));
                    play.expect(event.findByText("Became an event.")).toBeVisible();
                    play.expect(source.queryByRole("group", "Values to try")).toBeNull();
                    DocEditors.expectNoProblems(play);
                })
                // The review checklist, none of it ticked: Approve still asks, naming every item not ticked
                .story("ChecklistNoneTicked", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    final Play screen = play.screen();
                    openTab(play);
                    final Play checklist = play.within(play.findByRole("region", "Review checklist"));
                    play.expect(checklist.getByText("0 of 9 ticked. Tick each you agree with.")).toBeVisible();
                    play.expect(checklist.getByText("Reads $result: \"GRANTED\" → true, \"DENIED\" → false. Any "
                                                    + "other code holds the stream for relearning.")).toBeVisible();
                    play.click(play.getByRole("button", StroomDom.button(APPROVE)));
                    play.expect(screen.findByText(TextMatch.containing(" 9 of 9 items of the review checklist aren't "
                            + "ticked: Table authAction, Table granted, Kind heartbeat, Kind session, Who did it, "
                            + "EventSource/System/Environment, EventSource/Generator, "
                            + "EventDetail/Authenticate/Outcome/Reason (kind session), Time."))).toBeInTheDocument();
                    play.click(screen.getByRole("button", StroomDom.button("Cancel")));
                    play.waitFor(() -> play.expect(screen.queryByText(TextMatch.startingWith(
                            "Approve this translation?"))).toBeNull());
                    DocEditors.expectNoProblems(play);
                })
                // Every item ticked, Approve asks as it would without the checklist
                .story("ChecklistAllTicked", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    final Play screen = play.screen();
                    openTab(play);
                    final Play checklist = play.within(play.findByRole("region", "Review checklist"));
                    for (final String item : new String[]{"Table authAction", "Table granted", "Kind heartbeat",
                            "Kind session", "Who did it", "EventSource/System/Environment", "EventSource/Generator",
                            "EventDetail/Authenticate/Outcome/Reason (kind session)", "Time"}) {
                        play.click(checklist.getByRole("checkbox", item));
                    }
                    play.expect(checklist.getByText("All 9 ticked.")).toBeVisible();
                    play.expect(checklist.getByRole("checkbox", "Time")).toBeChecked();
                    play.click(play.getByRole("button", StroomDom.button(APPROVE)));
                    play.expect(screen.findByText(TextMatch.startingWith("Approve this translation?")))
                            .toBeInTheDocument();
                    play.expect(screen.queryByText(TextMatch.containing("items of the review checklist"))).toBeNull();
                    play.click(screen.getByRole("button", StroomDom.button("Cancel")));
                    DocEditors.expectNoProblems(play);
                })
                // Showing an item selects the part it is about, on a record that uses it
                .story("ChecklistShowsAPart", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    final Play checklist = play.within(play.findByRole("region", "Review checklist"));
                    play.click(checklist.getByRole("button", "Show Kind heartbeat"));
                    play.expect(play.findByText("Record 5 of 5")).toBeVisible();
                    play.expect(play.within(play.getByRole("region", "Mapping"))
                            .getByText("kind heartbeat when $action = 'PING'").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--selected");
                    play.expect(play.within(play.getByRole("region", "Trace")).getByText("Kind heartbeat"))
                            .toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // The fields nothing reads are one item worth a look, listing each once asked; showing one marks it in
                // the record
                .story("ChecklistFieldNeverRead", context -> render(context, false,
                        LearningFlowFixtures.AWAITING_REVIEW, MappingFixtures.WINDOWS))
                .withPlay(play -> {
                    openTab(play);
                    final Play checklist = play.within(play.findByRole("region", "Review checklist"));
                    play.expect(checklist.getByRole("checkbox", "Fields never read")).toBeInTheDocument();
                    play.expect(checklist.getByText("Nothing reads these 20 fields, so they aren't in the event. "
                                                    + "Worth a look: each may be detail lost.")).toBeVisible();
                    // Listed only once asked for
                    play.expect(checklist.queryByRole("button", "Show System/EventRecordID")).toBeNull();
                    play.click(checklist.getByRole("button", "The 20 fields"));
                    play.click(checklist.getByRole("button", "Show System/EventRecordID"));
                    play.expect(play.within(play.getByRole("region", "Source"))
                            .getByText(TextMatch.startingWith("System/EventRecordID")).closest(".code-lines__line"))
                            .toHaveClass("code-lines__line--selected");
                    DocEditors.expectNoProblems(play);
                })
                // The mapping as the JSON the model wrote, each line linked as its readable part is; the selection is
                // kept when switching back
                .story("JsonView", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    final Play mapping = play.within(play.findByRole("region", "Mapping"));
                    play.click(mapping.getByRole("radio", "JSON"));
                    final Play json = play.within(mapping.getByRole("group", "Mapping as JSON"));
                    // The table granted: its "from" line, and its rows, written on one line
                    final String from = "\"from\": \"$result\"";
                    play.click(json.getByText(TextMatch.containing(from)));
                    play.expect(json.getByText(TextMatch.containing(from)).closest(".code-lines__line"))
                            .toHaveClass("code-lines__line--selected");
                    play.expect(json.getByText(TextMatch.containing("\"GRANTED\": \"true\""))
                            .closest(".code-lines__line")).toHaveClass("code-lines__line--selected");
                    play.expect(json.getByText(TextMatch.containing("\"result\": \"upper-case("))
                            .closest(".code-lines__line")).toHaveClass("code-lines__line--linked");
                    play.expect(play.within(play.getByRole("region", "Event"))
                            .getByText(TextMatch.containing("<Success>true</Success>")).closest(".code-lines__line"))
                            .toHaveClass("code-lines__line--linked");
                    play.click(mapping.getByRole("radio", "Readable"));
                    play.expect(mapping.getByText("$granted from $result").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--selected");
                    DocEditors.expectNoProblems(play);
                })
                // A stylesheet changed by hand: the mapping no longer describes what runs, so it is greyed out and
                // linked to nothing, there is no checklist, and the Event pane shows what really ran
                .story("EditedByHand", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.EDITED_BY_HAND))
                .withPlay(play -> {
                    openTab(play);
                    final Play mapping = play.within(play.findByRole("region", "Mapping"));
                    play.expect(mapping.getByText(TextMatch.startingWith("This translation's stylesheet has been "
                                                                         + "changed by hand"))).toBeVisible();
                    play.expect(play.getByText("This translation's stylesheet was changed by hand, so its mapping "
                                               + "no longer describes what runs and nothing is linked."))
                            .toBeVisible();
                    play.expect(play.queryByRole("region", "Review checklist")).toBeNull();
                    play.click(mapping.getByText("\"GRANTED\" → true"));
                    play.expect(mapping.getByText("\"GRANTED\" → true").closest(".mapping-pane__item"))
                            .not().toHaveClass("mapping-pane__item--selected");
                    final Play event = play.within(play.getByRole("region", "Event"));
                    play.expect(event.getByText(TextMatch.startingWith("The mapping can't account for what the "
                                                                       + "stylesheet wrote"))).toBeVisible();
                    play.expect(event.getByText(TextMatch.containing("Staging"))).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // Stepping through a record that becomes an event: each value, the time, the kind and each table,
                // then the event written a value at a time; Stop shows it whole again
                .story("StepThroughEvent", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    play.click(play.findByRole("button", StroomDom.button("Step through this record")));
                    play.expect(play.findByText(TextMatch.startingWith("Step 1 of "))).toBeVisible();
                    play.expect(play.getByText(TextMatch.endingWith(": $time reads \"20260921091500\".")))
                            .toBeVisible();
                    // The value being read is marked, and the event isn't written yet
                    play.expect(play.within(play.getByRole("region", "Mapping"))
                            .getByText("$time = data[@name='time']/@value").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--selected");
                    play.expect(play.within(play.getByRole("region", "Event"))
                            .getByText(TextMatch.containing("<Action>Logon</Action>")).closest(".code-lines__line"))
                            .toHaveClass("code-lines__line--unwritten");
                    play.expect(play.getByRole("button", StroomDom.button("Stop"))).toBeVisible();
                    // The event's first value is written, and the rest aren't yet (a story has 15 seconds, too few
                    // to see every step of this record)
                    play.waitFor(12_000, () -> play.expect(play.getByText(TextMatch.endingWith(
                            ": It writes EventTime/TimeCreated as \"2026-09-21T09:15:00.000Z\"."))).toBeVisible());
                    final Play event = play.within(play.getByRole("region", "Event"));
                    play.expect(event.getByText(TextMatch.containing("<TimeCreated>")).closest(".code-lines__line"))
                            .not().toHaveClass("code-lines__line--unwritten");
                    play.expect(event.getByText(TextMatch.containing("<Action>Logon</Action>"))
                            .closest(".code-lines__line")).toHaveClass("code-lines__line--unwritten");
                    // Stopped, the whole event is shown again
                    play.click(play.getByRole("button", StroomDom.button("Stop")));
                    play.expect(event.getByText(TextMatch.containing("<Action>Logon</Action>"))
                            .closest(".code-lines__line")).not().toHaveClass("code-lines__line--unwritten");
                    DocEditors.expectNoProblems(play);
                })
                // Stepping through a held record ends at the code no row matches
                .story("StepThroughHeld", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    play.click(play.within(play.findByRole("group", "Records shown"))
                            .getByRole("button", "Record 4: held for relearning, of kind session"));
                    play.expect(play.findByText("Record 4 of 5")).toBeVisible();
                    play.click(play.getByRole("button", StroomDom.button("Step through this record")));
                    play.expect(play.findByText(TextMatch.startingWith("Step 1 of 11: "))).toBeVisible();
                    play.waitFor(30_000, () -> play.expect(play.getByText(TextMatch.endingWith(
                            ": $granted looks up \"MAYBE\", and no row matches."))).toBeVisible());
                    play.waitFor(5_000, () -> play.expect(play.getByText(
                            "Step 11 of 11: So the record is held for relearning, because table granted has no row "
                            + "for \"MAYBE\".")).toBeVisible());
                    DocEditors.expectNoProblems(play);
                })
                // A record whose code no row matches is held for relearning, and the code is shown with no row
                .story("HeldRecord", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText("Record 1 of 5")).toBeVisible();
                    for (int i = 0; i < 3; i++) {
                        play.click(play.getByRole("button", NEXT));
                    }
                    play.expect(play.findByText("Record 4 of 5")).toBeVisible();
                    play.expect(play.within(play.getByRole("region", "Event")).getByText(
                            "Held for relearning, because table granted has no row for \"MAYBE\"."))
                            .toBeVisible();
                    final Play mapping = play.within(play.getByRole("region", "Mapping"));
                    play.expect(mapping.getByText("\"MAYBE\" → no row").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--missing");
                    DocEditors.expectNoProblems(play);
                })
                // A record of a kind whose records are skipped says why, and its kind is marked
                .story("SkippedRecord", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText("Record 1 of 5")).toBeVisible();
                    for (int i = 0; i < 4; i++) {
                        play.click(play.getByRole("button", NEXT));
                    }
                    play.expect(play.findByText("Record 5 of 5")).toBeVisible();
                    play.expect(play.within(play.getByRole("region", "Event"))
                            .getByText("Skipped, as its kind says: Heartbeats are not events.")).toBeVisible();
                    play.expect(play.within(play.getByRole("region", "Mapping"))
                            .getByText("kind heartbeat when $action = 'PING'").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--taken");
                    DocEditors.expectNoProblems(play);
                })
                // The Windows Security mapping's kinds, each with its own part of the event; XML has no text
                // as received
                .story("Kinds", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.WINDOWS))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText(
                            "Record 1 of 3 shown (number 1 of 15 in the stream)")).toBeVisible();
                    final Play mapping = play.within(play.getByRole("region", "Mapping"));
                    play.expect(mapping.getByText("kind logon when $id = '4624'").closest(".mapping-pane__item"))
                            .toHaveClass("mapping-pane__item--taken");
                    play.expect(mapping.getByText("Kinds, tried in order")).toBeVisible();
                    final Play source = play.within(play.getByRole("region", "Source"));
                    play.expect(source.queryByText("As received")).not().toBeVisible();
                    play.expect(source.getByText(TextMatch.startingWith("EventData/Data[@Name='TargetUserName']")))
                            .toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // The translation in use has no draft bar
                .story("InUse", context -> render(context, false, LearningFlowFixtures.FIREWALL_PROMOTED,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText("Record 1 of 5")).toBeVisible();
                    // Hidden, so not in the accessibility tree
                    play.expect(play.queryByRole("button", StroomDom.button(APPROVE))).toBeNull();
                    play.expect(play.queryByRole("region", "Draft")).toBeNull();
                    DocEditors.expectNoProblems(play);
                })
                // Someone who may not view data is told why in place of the panes
                .story("NoViewData", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.NO_DATA))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText(TextMatch.startingWith("The mapping's preview quotes the stream")))
                            .toBeVisible();
                    play.expect(play.queryByRole("region", "Source")).toBeNull();
                    DocEditors.expectNoProblems(play);
                })
                // A translation learned as a stylesheet has no mapping to show
                .story("LearnedAsXslt", context -> render(context, false, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.LEARNED_AS_XSLT))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText(TextMatch.startingWith("This translation was learned as a "
                                                                       + "stylesheet"))).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // An element with nothing to show says so
                .story("NothingToShow", context -> render(context, false, LearningFlowFixtures.PAUSED,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText(TextMatch.startingWith("There is nothing to show yet")))
                            .toBeVisible();
                    play.expect(play.queryByText("Translation")).not().toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // Read only, the panes are shown but the draft can't be approved or sent back
                .story("ReadOnly", context -> render(context, true, LearningFlowFixtures.AWAITING_REVIEW,
                        MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText("Record 1 of 5")).toBeVisible();
                    play.expect(play.getByRole("button", StroomDom.button(APPROVE))).toBeDisabled();
                    play.expect(play.getByRole("button", StroomDom.button(SEND_BACK))).toBeDisabled();
                    DocEditors.expectNoProblems(play);
                })
                // A pipeline with two Smart Pipeline elements offers a choice of element
                .story("SeveralElements", context -> AiPipelines.render(context, false, AiPipelines.TWO_ELEMENTS,
                        routes(LearningFlowFixtures.AWAITING_REVIEW, MappingFixtures.FIXED_WIDTH), null))
                .withPlay(play -> {
                    openTab(play);
                    play.expect(play.findByText("Smart Pipeline element")).toBeVisible();
                    play.expect(play.findByText("Record 1 of 5")).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // Approving asks first, as on the Learning Status tab, and OK approves the draft
                .story("ApproveDialogOk", context -> AiPipelines.render(context, false, AiPipelines.ONE_ELEMENT,
                        routes(LearningFlowFixtures.AWAITING_REVIEW, MappingFixtures.FIXED_WIDTH)
                                .post("/learningFlowSupervisor/v1/attempts/7/approve",
                                        RestReply.json(LearningFlowFixtures.APPROVED)), null))
                .withPlay(play -> {
                    final Play screen = play.screen();
                    openTab(play);
                    play.click(play.findByRole("button", StroomDom.button(APPROVE)));
                    play.expect(screen.findByText(TextMatch.startingWith("Approve this translation?")))
                            .toBeInTheDocument();
                    play.click(screen.getByRole("button", StroomDom.button("OK")));
                    play.waitFor(() -> play.expect(play.spy(ScreenHarness.REQUEST_SPY)).toHaveBeenCalledWith(
                            RequestMatcher.post("/learningFlowSupervisor/v1/attempts/7/approve").toSpyMatcher()));
                    DocEditors.expectNoProblems(play);
                })
                .story("ApproveDialogCancel", context -> render(context, false,
                        LearningFlowFixtures.AWAITING_REVIEW, MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    final Play screen = play.screen();
                    openTab(play);
                    play.click(play.findByRole("button", StroomDom.button(APPROVE)));
                    play.expect(screen.findByText(TextMatch.startingWith("Approve this translation?")))
                            .toBeInTheDocument();
                    play.click(screen.getByRole("button", StroomDom.button("Cancel")));
                    play.waitFor(() -> play.expect(screen.queryByText(TextMatch.startingWith(
                            "Approve this translation?"))).toBeNull());
                    play.expect(play.spy(ScreenHarness.REQUEST_SPY)).not().toHaveBeenCalledWith(
                            RequestMatcher.post("/learningFlowSupervisor/v1/attempts/7/approve").toSpyMatcher());
                    DocEditors.expectNoProblems(play);
                })
                // Sending back asks for notes, and OK sends the draft back with them
                .story("SendBackDialogOk", context -> AiPipelines.render(context, false, AiPipelines.ONE_ELEMENT,
                        routes(LearningFlowFixtures.AWAITING_REVIEW, MappingFixtures.FIXED_WIDTH)
                                .post("/learningFlowSupervisor/v1/attempts/7/sendBack",
                                        RestReply.json(LearningFlowFixtures.AWAITING_REVIEW)), null))
                .withPlay(play -> {
                    final Play screen = play.screen();
                    openSendBack(play);
                    play.type(screen.getByLabelText("Answer"), "MAYBE means the sign-on is still pending.");
                    play.click(screen.getByRole("button", StroomDom.button("OK")));
                    play.waitFor(() -> play.expect(play.spy(ScreenHarness.REQUEST_SPY)).toHaveBeenCalledWith(
                            RequestMatcher.post("/learningFlowSupervisor/v1/attempts/7/sendBack")
                                    .withJsonBodyContaining(
                                            "{\"reason\": \"MAYBE means the sign-on is still pending.\"}")
                                    .toSpyMatcher()));
                    DocEditors.expectNoProblems(play);
                })
                .story("SendBackDialogCancel", context -> render(context, false,
                        LearningFlowFixtures.AWAITING_REVIEW, MappingFixtures.FIXED_WIDTH))
                .withPlay(play -> {
                    final Play screen = play.screen();
                    openSendBack(play);
                    play.click(screen.getByRole("button", StroomDom.button("Cancel")));
                    play.waitFor(() -> play.expect(screen.queryByText("Send this translation back",
                            StroomDom.DIALOG_TITLE)).toBeNull());
                    play.expect(play.spy(ScreenHarness.REQUEST_SPY)).not().toHaveBeenCalledWith(
                            RequestMatcher.post("/learningFlowSupervisor/v1/attempts/7/sendBack").toSpyMatcher());
                    DocEditors.expectNoProblems(play);
                });
    }

    private static void openTab(final Play play) {
        play.waitFor(() -> play.expect(DocEditors.tab(play, TAB)).toBeInTheDocument());
        play.click(DocEditors.tab(play, TAB));
    }

    private static void openSendBack(final Play play) {
        openTab(play);
        play.click(play.findByRole("button", StroomDom.button(SEND_BACK)));
        play.expect(play.screen().findByText("Send this translation back", StroomDom.DIALOG_TITLE))
                .toBeInTheDocument();
    }

    private static Widget render(final StoryContext context,
                                 final boolean readOnly,
                                 final String run,
                                 final String preview) {
        return AiPipelines.render(context, readOnly, AiPipelines.ONE_ELEMENT, routes(run, preview), null);
    }

    // The firewall pipeline's routes, with the given run as its only learning run and the given preview of it
    private static RestFixtures.Builder routes(final String run, final String preview) {
        return LearningFlowFixtures.pipelineRoutes(RestFixtures.builder()
                        .get(MAPPING, RestReply.json(preview)),
                LearningFlowFixtures.DOC, run, "[" + LearningFlowFixtures.FIREWALL_LEARNER + "]");
    }
}
