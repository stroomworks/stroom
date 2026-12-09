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
import stroom.gwt.workbench.framework.client.play.TextMatch;
import stroom.gwt.workbench.framework.client.story.StoryContext;
import stroom.gwt.workbench.framework.client.story.StoryLayout;
import stroom.gwt.workbench.framework.client.story.StoryRegistry;
import stroom.learningflow.client.component.ReviewTabController;

import com.google.gwt.user.client.ui.Widget;

/// Stories for a Smart Pipeline's **Review** tab ([ReviewTabController]), shown in Stroom's real pipeline editor
/// with fake REST replies ([AiPipelines]): a stream's records beside what the draft awaiting review made of each,
/// a tick to mark each translated wrongly, the record selected in full, and a note to the AI sent with the
/// records marked.
///
/// | Stroom endpoint | Used for |
/// |---|---|
/// | `POST /learningFlowSupervisor/v1/pipelines/p-1/elements/learningFlow/records` | a page of records |
/// | `POST /learningFlowSupervisor/v1/pipelines/p-1/elements/learningFlow/revise` | sending them back |
/// | `GET /learningFlowSupervisor/v1/pipelines/p-1/learners` (and the rest of [LearningFlowFixtures]) | the
/// Learning Status tab, which finds the Smart Pipeline element |
public final class PipelineReviewStories {

    private static final String TAB = "Review";
    private static final String RECORDS = "/learningFlowSupervisor/v1/pipelines/p-1/elements/learningFlow/records";
    private static final String REVISE = "/learningFlowSupervisor/v1/pipelines/p-1/elements/learningFlow/revise";
    private static final String CONFIRMING = "The AI is shown record 2";
    private static final String SAID = "Asked. The AI is working on it; what it comes to will show on the Learning "
                                       + "Status tab.";

    // The draft awaiting review and the translation in use, over the stream the draft learned from
    private static final String CHOICES = """
            "translations": [{"bindingUuid": "d-1", "draft": true, "attemptId": 7},
                             {"bindingUuid": "b-2", "draft": false}],
            "bindingUuid": "d-1",
            "streams": [{"streamId": 101, "role": "LEARNED_FROM"}, {"streamId": 102, "role": "WAITING"}],
            "streamId": 101""";
    // Three records: two allowed connections, and a denied one the draft wrote as an allowed one
    private static final String RECORD_1 = """
            {"number": 1, "input": "2025-10-30T10:00:01Z,10.0.0.1,443,ALLOW", "asReceived": true,
             "output": "<Events>\\n  <Event><TypeId>Network/Open</TypeId></Event>\\n</Events>",
             "outcome": "EVENT", "events": 1, "shortfalls": [], "seenByAi": true}""";
    private static final String RECORD_2 = """
            {"number": 2, "input": "2025-10-30T10:00:02Z,10.0.0.2,22,DENY", "asReceived": true,
             "output": "<Events><Event><TypeId>Network/Open</TypeId></Event></Events>",
             "outcome": "EVENT", "events": 1, "shortfalls": [], "seenByAi": false}""";
    private static final String RECORD_3 = """
            {"number": 3, "input": "# firewall log v2", "asReceived": true, "outcome": "SKIPPED", "events": 0,
             "skipReason": "a header line", "shortfalls": [], "seenByAi": true}""";
    private static final String PAGE = "{" + CHOICES + ", \"records\": [" + RECORD_1 + ", " + RECORD_2 + ", "
                                       + RECORD_3 + "], \"offset\": 0, \"shown\": 3, \"total\": 3, "
                                       + "\"complete\": true}";
    // The same, listing only the records the AI wasn't shown
    private static final String NOT_SEEN = "{" + CHOICES + ", \"records\": [" + RECORD_2 + "], \"offset\": 0, "
                                           + "\"shown\": 1, \"total\": 3, \"complete\": true}";
    // Refused, as to someone who may not view data
    private static final String REFUSED = """
            {"translations": [], "streams": [], "records": [], "offset": 0, "shown": 0, "total": 0, "complete": true,
             "refusal": "A translation's records quote the stream's own text, so they are shown only to \
            someone who may view data."}""";

    private PipelineReviewStories() {
        // Static utility
    }

    /// Adds the stories to the registry.
    ///
    /// @param registry The registry to add to.
    public static void addTo(final StoryRegistry registry) {
        registry.component("App/Editors/PipelineReview", PipelineReviewStories.class)
                .layout(StoryLayout.FULLSCREEN)
                // The draft's records beside what it made of each, the first selected and shown in full
                .story("Default", context -> render(context, false, RestReply.json(PAGE)))
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.expect(tab.findByText("3 records.")).toBeVisible();
                    play.expect(tab.getByText("Draft awaiting review")).toBeInTheDocument();
                    play.expect(tab.getByText("Stream 101, which it learned from")).toBeInTheDocument();
                    final Play grid = tab.within(tab.getByRole("grid", "Records"));
                    play.expect(grid.getByText("2025-10-30T10:00:02Z,10.0.0.2,22,DENY")).toBeVisible();
                    play.expect(grid.getByText("Skipped: a header line")).toBeVisible();
                    final Play record = tab.within(tab.getByRole("group", "Selected record"));
                    play.expect(record.findByText("Input, as it arrived")).toBeVisible();
                    play.expect(record.getByText(TextMatch.containing("<TypeId>Network/Open</TypeId>")))
                            .toBeVisible();
                    play.expect(tab.getByText(TextMatch.startingWith("No records marked."))).toBeVisible();
                    play.expect(tab.getByRole("button", StroomDom.button("Send back with the note"))).toBeDisabled();
                    DocEditors.expectNoProblems(play);
                })
                // A record marked as translated wrongly is sent back with a note, once the user confirms
                .story("SendBackOk", context -> render(context, false, RestReply.json(PAGE)))
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    final Play grid = tab.within(tab.findByRole("grid", "Records"));
                    play.click(grid.getAllByRole("checkbox").nth(1));
                    play.expect(tab.findByText("Record 2 marked as translated wrongly.")).toBeVisible();
                    play.type(tab.getByLabelText("Note to the AI"), "DENY is a refused connection.");
                    play.click(tab.getByRole("button", StroomDom.button("Send back with 1 record")));
                    final Play screen = play.screen();
                    play.click(dialogShowing(screen, CONFIRMING).getByRole("button", StroomDom.button("OK")));
                    play.waitFor(() -> play.expect(play.spy(ScreenHarness.REQUEST_SPY)).toHaveBeenCalledWith(
                            RequestMatcher.post(REVISE).withJsonBodyContaining("{\"bindingUuid\": \"d-1\", "
                                                                               + "\"streamId\": 101, "
                                                                               + "\"recordNumbers\": [2], "
                                                                               + "\"note\": \"DENY is a refused "
                                                                               + "connection.\"}")
                                    .toSpyMatcher()));
                    play.waitFor(() -> play.expect(play.spy(ScreenHarness.ALERT_SPY))
                            .toHaveBeenCalledWith("INFO: " + SAID));
                    play.click(dialogShowing(screen, "Asked.").getByRole("button", StroomDom.button("Close")));
                    // Once sent, nothing is marked and the note box is empty for the next
                    play.waitFor(() -> play.expect(tab.getByLabelText("Note to the AI")).toHaveValue(""));
                    play.expect(tab.getByText(TextMatch.startingWith("No records marked."))).toBeVisible();
                    DocEditors.expectNoUnhandledRequests(play);
                })
                .story("SendBackCancel", context -> render(context, false, RestReply.json(PAGE)))
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.click(tab.within(tab.findByRole("grid", "Records")).getAllByRole("checkbox").nth(1));
                    play.click(tab.getByRole("button", StroomDom.button("Send back with 1 record")));
                    final Play screen = play.screen();
                    play.click(dialogShowing(screen, CONFIRMING).getByRole("button", StroomDom.button("Cancel")));
                    play.waitFor(() -> play.expect(screen.queryByText(TextMatch.containing(CONFIRMING))).toBeNull());
                    play.expect(play.spy(ScreenHarness.REQUEST_SPY)).not().toHaveBeenCalledWith(
                            RequestMatcher.post(REVISE).toSpyMatcher());
                    // What was marked is kept
                    play.expect(tab.getByText("Record 2 marked as translated wrongly.")).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // Only the records the AI wasn't shown, as the server filters them; what is marked stays marked
                .story("NotSeenByTheAi", context -> render(context, false, null))
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.click(tab.within(tab.findByRole("grid", "Records")).getAllByRole("checkbox").nth(0));
                    play.click(tab.getByRole("combobox", "Show"));
                    play.click(play.screen().findByRole("option", "Not seen by the AI"));
                    play.expect(tab.findByText("1 of 3 records shown.")).toBeVisible();
                    play.waitFor(() -> play.expect(play.spy(ScreenHarness.REQUEST_SPY)).toHaveBeenCalledWith(
                            RequestMatcher.post(RECORDS).withJsonBodyContaining(
                                    "{\"filter\": \"NOT_SEEN_BY_AI\"}").toSpyMatcher()));
                    play.expect(tab.getByText("Record 1 marked as translated wrongly.")).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // Someone who may only view the pipeline reads the records, and is offered nothing to send
                .story("ReadOnly", context -> render(context, true, RestReply.json(PAGE)))
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.expect(tab.findByText("3 records.")).toBeVisible();
                    play.expect(tab.queryByLabelText("Note to the AI")).not().toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // Why nothing is shown, in place of the records, and nothing is alerted
                .story("Refused", context -> render(context, false, RestReply.json(REFUSED)))
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.expect(tab.findByText(TextMatch.startingWith("A translation's records quote the stream")))
                            .toBeVisible();
                    play.expect(tab.queryByRole("grid", "Records")).toBeNull();
                    DocEditors.expectNoProblems(play);
                });
    }

    // The dialog showing a message containing the given text, once it is shown
    private static Play dialogShowing(final Play screen, final String text) {
        return screen.within(screen.findByText(TextMatch.containing(text)).closest(StroomDom.DIALOG));
    }

    private static Play openTab(final Play play) {
        play.waitFor(() -> play.expect(DocEditors.tab(play, TAB)).toBeInTheDocument());
        play.click(DocEditors.tab(play, TAB));
        return play.within(play.querySelector(".review-tab"));
    }

    // The firewall pipeline with its Smart Pipeline element, whose records are the given reply; null for the
    // default page, or the records the AI wasn't shown when they are asked for
    private static Widget render(final StoryContext context, final boolean readOnly, final RestReply records) {
        final RestFixtures.Builder routes = RestFixtures.builder();
        if (records == null) {
            routes.route(RequestMatcher.post(RECORDS).withJsonBodyContaining("{\"filter\": \"NOT_SEEN_BY_AI\"}"),
                            RestReply.json(NOT_SEEN))
                    .post(RECORDS, RestReply.json(PAGE));
        } else {
            routes.post(RECORDS, records);
        }
        routes.post(REVISE, RestReply.json("{\"said\": \"" + SAID + "\"}"));
        return AiPipelines.render(context, readOnly, AiPipelines.ONE_ELEMENT,
                LearningFlowFixtures.pipelineRoutes(routes, LearningFlowFixtures.DOC,
                        LearningFlowFixtures.AWAITING_REVIEW, "[" + LearningFlowFixtures.FIREWALL_LEARNER + "]"),
                null);
    }
}
