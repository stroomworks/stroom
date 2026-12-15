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
/// with fake REST replies ([AiPipelines]): what the draft awaiting review learned from a stream, one row per
/// mapping, filtered and sorted; a tick to mark each wrong; the mapping selected, a record at a time; and a note
/// to the AI sent with examples of the mappings marked.
///
/// | Stroom endpoint | Used for |
/// |---|---|
/// | `POST /learningFlowSupervisor/v1/pipelines/p-1/elements/learningFlow/records` | the mappings and a record |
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
    private static final String DENY_NAME = "Network / Open (TypeId FW-DENY)";

    // The draft awaiting review and the translation in use, over the stream the draft learned from
    private static final String CHOICES = """
            "translations": [{"bindingUuid": "d-1", "draft": true, "attemptId": 7},
                             {"bindingUuid": "b-2", "draft": false}],
            "bindingUuid": "d-1",
            "streams": [{"streamId": 101, "role": "LEARNED_FROM"}, {"streamId": 102, "role": "WAITING"}],
            "streamId": 101""";
    // Only the translation in use, over the one stream it has translated lately: no choice of either
    private static final String NO_CHOICE = """
            "translations": [{"bindingUuid": "b-2", "draft": false}],
            "bindingUuid": "b-2",
            "streams": [{"streamId": 205, "role": "TRANSLATED"}],
            "streamId": 205""";
    // A denied connection the draft wrote as an opened one, which the AI never saw: the riskiest, so first
    private static final String DENY = """
            {"key": "k-deny", "outcome": "EVENT", "typeId": "FW-DENY", "schemaAction": "Network / Open",
             "eventOutcome": "Success", "records": 1, "seenByAi": 0, "fellShort": 0, "shortfalls": [],
             "examples": [2]}""";
    // Allowed connections, one of which the AI saw
    private static final String ALLOW = """
            {"key": "k-allow", "outcome": "EVENT", "typeId": "FW-ALLOW", "schemaAction": "Network / Open",
             "eventOutcome": "Success", "records": 2, "seenByAi": 1, "fellShort": 0, "shortfalls": [],
             "examples": [1, 4]}""";
    // The header line, skipped
    private static final String HEADER = """
            {"key": "k-header", "outcome": "SKIPPED", "reason": "a header line", "records": 1, "seenByAi": 1,
             "fellShort": 0, "shortfalls": [], "examples": [3]}""";
    private static final String RECORD_1 = """
            {"number": 1, "input": "2025-10-30T10:00:01Z,10.0.0.1,443,ALLOW", "asReceived": true,
             "output": "<Events>\\n  <Event><TypeId>FW-ALLOW</TypeId></Event>\\n</Events>",
             "outcome": "EVENT", "events": 1, "shortfalls": [], "seenByAi": true}""";
    private static final String RECORD_2 = """
            {"number": 2, "input": "2025-10-30T10:00:02Z,10.0.0.2,22,DENY", "asReceived": true,
             "output": "<Events><Event><TypeId>FW-DENY</TypeId><Network><Open/></Network></Event></Events>",
             "outcome": "EVENT", "events": 1, "shortfalls": [], "seenByAi": false}""";
    private static final String RECORD_4 = """
            {"number": 4, "input": "2025-10-30T10:00:04Z,10.0.0.4,80,ALLOW", "asReceived": true,
             "output": "<Events><Event><TypeId>FW-ALLOW</TypeId></Event></Events>",
             "outcome": "EVENT", "events": 1, "shortfalls": [], "seenByAi": false}""";
    // Every mapping, the denied connection's record shown
    private static final String PAGE = page("[" + DENY + ", " + ALLOW + ", " + HEADER + "]", "k-deny", RECORD_2, 0,
            1);
    // The allowed connections' first and second records
    private static final String ALLOW_FIRST = page("[" + DENY + ", " + ALLOW + ", " + HEADER + "]", "k-allow",
            RECORD_1, 0, 2);
    private static final String ALLOW_SECOND = page("[" + DENY + ", " + ALLOW + ", " + HEADER + "]", "k-allow",
            RECORD_4, 1, 2);
    // Only the mappings the AI wasn't shown
    private static final String NOT_SEEN = page("[" + DENY + "]", "k-deny", RECORD_2, 0, 1);
    // Sorted by records, the most first
    private static final String BY_RECORDS = page("[" + ALLOW + ", " + DENY + ", " + HEADER + "]", "k-deny",
            RECORD_2, 0, 1);
    // The mappings, where there is no choice of translation or stream
    private static final String ONLY_ONE = page(NO_CHOICE, "[" + DENY + ", " + ALLOW + ", " + HEADER + "]", "k-deny",
            RECORD_2, 0, 1);
    // Refused, as to someone who may not view data
    private static final String REFUSED = """
            {"translations": [], "streams": [], "mappings": [], "records": [], "offset": 0, "shown": 0, "total": 0,
             "complete": true, "refusal": "A translation's records quote the stream's own text, so they are shown \
            only to someone who may view data."}""";

    private PipelineReviewStories() {
        // Static utility
    }

    /// Adds the stories to the registry.
    ///
    /// @param registry The registry to add to.
    public static void addTo(final StoryRegistry registry) {
        registry.component("App/Editors/PipelineReview", PipelineReviewStories.class)
                .layout(StoryLayout.FULLSCREEN)
                // The draft's mappings, the riskiest selected and a record of it shown in full
                .story("Default", PipelineReviewStories::render)
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.expect(tab.findByText("3 mappings from 4 records.")).toBeVisible();
                    play.expect(tab.getByText("Draft awaiting review")).toBeInTheDocument();
                    play.expect(tab.getByText("Stream 101, which it learned from")).toBeInTheDocument();
                    final Play grid = tab.within(tab.getByRole("grid", "Mappings"));
                    play.expect(grid.getByRole("columnheader", "TypeId")).toBeVisible();
                    play.expect(grid.getByRole("columnheader", "Schema action")).toBeVisible();
                    play.expect(grid.getByText("FW-DENY")).toBeVisible();
                    play.expect(grid.getByText("Skipped: a header line")).toBeVisible();
                    play.expect(grid.getByText("Some, 1 of 2")).toBeVisible();
                    final Play mapping = tab.within(tab.getByRole("group", "Selected mapping"));
                    play.expect(mapping.findByText(DENY_NAME + ": 1 record")).toBeVisible();
                    play.expect(mapping.getByText("Example 1 of 1")).toBeVisible();
                    play.expect(mapping.getByText("Input, as it arrived")).toBeVisible();
                    play.expect(mapping.getByText("2025-10-30T10:00:02Z,10.0.0.2,22,DENY")).toBeVisible();
                    play.expect(tab.getByText(TextMatch.startingWith("No mappings marked."))).toBeVisible();
                    play.expect(tab.getByRole("button", StroomDom.button("Send back with the note"))).toBeDisabled();
                    DocEditors.expectNoProblems(play);
                })
                // Selecting another mapping shows its records, and the navigator moves between them
                .story("Examples", PipelineReviewStories::render)
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    final Play grid = tab.within(tab.findByRole("grid", "Mappings"));
                    play.click(grid.getByText("FW-ALLOW"));
                    final Play mapping = tab.within(tab.getByRole("group", "Selected mapping"));
                    play.expect(mapping.findByText("Example 1 of 2")).toBeVisible();
                    play.expect(mapping.getByText("2025-10-30T10:00:01Z,10.0.0.1,443,ALLOW")).toBeVisible();
                    play.click(mapping.getByTitle("Next example"));
                    play.expect(mapping.findByText("Example 2 of 2")).toBeVisible();
                    play.expect(mapping.getByText("2025-10-30T10:00:04Z,10.0.0.4,80,ALLOW")).toBeVisible();
                    play.expect(mapping.getByText(TextMatch.startingWith("Record 4"))).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // A mapping marked as wrong is sent back, with examples of it and a note, once the user confirms
                .story("SendBackOk", PipelineReviewStories::render)
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    final Play grid = tab.within(tab.findByRole("grid", "Mappings"));
                    play.click(grid.getAllByRole("checkbox").nth(0));
                    play.expect(tab.findByText("Marked as wrong: " + DENY_NAME + ".")).toBeVisible();
                    play.type(tab.getByLabelText("Note to the AI"), "DENY is a refused connection.");
                    play.click(tab.getByRole("button", StroomDom.button("Send back with 1 mapping")));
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
                    play.expect(tab.getByText(TextMatch.startingWith("No mappings marked."))).toBeVisible();
                    DocEditors.expectNoUnhandledRequests(play);
                })
                .story("SendBackCancel", PipelineReviewStories::render)
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.click(tab.within(tab.findByRole("grid", "Mappings")).getAllByRole("checkbox").nth(0));
                    play.click(tab.getByRole("button", StroomDom.button("Send back with 1 mapping")));
                    final Play screen = play.screen();
                    play.click(dialogShowing(screen, CONFIRMING).getByRole("button", StroomDom.button("Cancel")));
                    play.waitFor(() -> play.expect(screen.queryByText(TextMatch.containing(CONFIRMING))).toBeNull());
                    play.expect(play.spy(ScreenHarness.REQUEST_SPY)).not().toHaveBeenCalledWith(
                            RequestMatcher.post(REVISE).toSpyMatcher());
                    // What was marked is kept
                    play.expect(tab.getByText("Marked as wrong: " + DENY_NAME + ".")).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // The quick filter lists only the mappings it matches, as the server filters them; what is marked
                // stays marked
                .story("Filtered", PipelineReviewStories::render)
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    final Play grid = tab.within(tab.findByRole("grid", "Mappings"));
                    play.click(grid.getAllByRole("checkbox").nth(2));
                    play.type(tab.getByRole("searchbox", "Filter mappings"), "seen:no");
                    play.expect(tab.findByText("1 mapping matches the filter, from 4 records.")).toBeVisible();
                    play.expect(play.spy(ScreenHarness.REQUEST_SPY)).toHaveBeenCalledWith(
                            RequestMatcher.post(RECORDS).withJsonBodyContaining("{\"quickFilter\": \"seen:no\"}")
                                    .toSpyMatcher());
                    play.expect(tab.getByText("Marked as wrong: Skipped: a header line.")).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // A column sorts the mappings, as the server sorts them
                .story("Sorted", PipelineReviewStories::render)
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    final Play grid = tab.within(tab.findByRole("grid", "Mappings"));
                    play.click(grid.getByRole("columnheader", "Records"));
                    play.waitFor(() -> play.expect(play.spy(ScreenHarness.REQUEST_SPY)).toHaveBeenCalledWith(
                            RequestMatcher.post(RECORDS).withJsonBodyContaining("{\"sortList\": [{\"id\": "
                                                                                + "\"Records\"}]}")
                                    .toSpyMatcher()));
                    DocEditors.expectNoProblems(play);
                })
                // Someone who may only view the pipeline reads the mappings, and is offered nothing to send
                .story("ReadOnly", context -> render(context, true, RestReply.json(PAGE)))
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.expect(tab.findByText("3 mappings from 4 records.")).toBeVisible();
                    play.expect(tab.queryByLabelText("Note to the AI")).not().toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // Only one translation and one stream: neither is offered as a choice
                .story("NoChoice", context -> render(context, false, RestReply.json(ONLY_ONE)))
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.expect(tab.findByText("3 mappings from 4 records.")).toBeVisible();
                    play.expect(tab.queryByLabelText("Translation")).not().toBeVisible();
                    play.expect(tab.queryByLabelText("Stream")).not().toBeVisible();
                    play.expect(tab.getByRole("grid", "Mappings")).toBeVisible();
                    DocEditors.expectNoProblems(play);
                })
                // Why nothing is shown, in place of the mappings, and nothing is alerted
                .story("Refused", context -> render(context, false, RestReply.json(REFUSED)))
                .withPlay(play -> {
                    final Play tab = openTab(play);
                    play.expect(tab.findByText(TextMatch.startingWith("A translation's records quote the stream")))
                            .toBeVisible();
                    play.expect(tab.queryByRole("grid", "Mappings")).toBeNull();
                    DocEditors.expectNoProblems(play);
                });
    }

    // A reply listing the mappings given, with a record of the one shown
    private static String page(final String mappings,
                               final String mappingKey,
                               final String record,
                               final int offset,
                               final int shown) {
        return page(CHOICES, mappings, mappingKey, record, offset, shown);
    }

    // A reply offering the choices given, listing the mappings given, with a record of the one shown
    private static String page(final String choices,
                               final String mappings,
                               final String mappingKey,
                               final String record,
                               final int offset,
                               final int shown) {
        return "{" + choices + ", \"mappings\": " + mappings + ", \"mappingKey\": \"" + mappingKey + "\", "
               + "\"records\": [" + record + "], \"offset\": " + offset + ", \"shown\": " + shown + ", "
               + "\"total\": 4, \"complete\": true}";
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

    // The firewall pipeline with its Smart Pipeline element, replying as the server would to what is asked:
    // the records of the mapping asked for, the mappings the filter admits, or sorted
    private static Widget render(final StoryContext context) {
        final RestFixtures.Builder routes = RestFixtures.builder()
                .route(RequestMatcher.post(RECORDS).withJsonBodyContaining(
                                "{\"mappingKey\": \"k-allow\", \"pageRequest\": {\"offset\": 1}}"),
                        RestReply.json(ALLOW_SECOND))
                .route(RequestMatcher.post(RECORDS).withJsonBodyContaining("{\"mappingKey\": \"k-allow\"}"),
                        RestReply.json(ALLOW_FIRST))
                .route(RequestMatcher.post(RECORDS).withJsonBodyContaining("{\"quickFilter\": \"seen:no\"}"),
                        RestReply.json(NOT_SEEN))
                .route(RequestMatcher.post(RECORDS).withJsonBodyContaining("{\"sortList\": [{\"id\": "
                                                                           + "\"Records\"}]}"),
                        RestReply.json(BY_RECORDS))
                .post(RECORDS, RestReply.json(PAGE));
        return render(context, false, routes);
    }

    // The firewall pipeline with its Smart Pipeline element, whose records are the given reply
    private static Widget render(final StoryContext context, final boolean readOnly, final RestReply records) {
        return render(context, readOnly, RestFixtures.builder().post(RECORDS, records));
    }

    private static Widget render(final StoryContext context,
                                 final boolean readOnly,
                                 final RestFixtures.Builder routes) {
        routes.post(REVISE, RestReply.json("{\"said\": \"" + SAID + "\"}"));
        return AiPipelines.render(context, readOnly, AiPipelines.ONE_ELEMENT,
                LearningFlowFixtures.pipelineRoutes(routes, LearningFlowFixtures.DOC,
                        LearningFlowFixtures.AWAITING_REVIEW, "[" + LearningFlowFixtures.FIREWALL_LEARNER + "]"),
                null);
    }
}
