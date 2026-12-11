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

package stroom.learningflow.doc;

import stroom.docref.DocRef;
import stroom.docstore.api.DocFinder;
import stroom.feed.shared.FeedDoc;
import stroom.learningflow.element.PipelineStreamHeld;
import stroom.learningflow.element.PipelineZones;
import stroom.learningflow.element.ResolvedZone;
import stroom.learningflow.element.StageFactory;
import stroom.learningflow.fragment.FragmentParts;
import stroom.learningflow.learning.TargetSchemas;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.AmendTurnRequest;
import stroom.learningflow.shared.AttemptCriteria;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.BacklogStream;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckFinding;
import stroom.learningflow.shared.DraftFindings;
import stroom.learningflow.shared.DraftSummary;
import stroom.learningflow.shared.GrantRequest;
import stroom.learningflow.shared.GuidanceRequest;
import stroom.learningflow.shared.ImproveOutcome;
import stroom.learningflow.shared.ImproveRequest;
import stroom.learningflow.shared.LearnerCriteria;
import stroom.learningflow.shared.LearnerRef;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.LearningMode;
import stroom.learningflow.shared.QuestionKind;
import stroom.learningflow.shared.ReasonRequest;
import stroom.learningflow.shared.RebuiltPrompt;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.RecordReviewRequest;
import stroom.learningflow.shared.ReviewStream;
import stroom.learningflow.shared.ReviewStreamRole;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.learningflow.shared.ReviewedRecord;
import stroom.learningflow.shared.ReviseRequest;
import stroom.learningflow.shared.SupervisorAttempt;
import stroom.learningflow.shared.SupervisorGuidance;
import stroom.learningflow.shared.SupervisorLearner;
import stroom.learningflow.shared.SupervisorTurn;
import stroom.learningflow.stage.Attempts;
import stroom.learningflow.stage.Attempts.Page;
import stroom.learningflow.stage.Attempts.Recorded;
import stroom.learningflow.stage.Attempts.Turn;
import stroom.learningflow.stage.Decision;
import stroom.learningflow.stage.Decision.Sentinel;
import stroom.learningflow.stage.Deferrals;
import stroom.learningflow.stage.DeletedPipelines;
import stroom.learningflow.stage.Findings;
import stroom.learningflow.stage.Guidance;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.Inputs;
import stroom.learningflow.stage.Learner;
import stroom.learningflow.stage.LearnerBindings;
import stroom.learningflow.stage.LearningPipelines;
import stroom.learningflow.stage.Outputs;
import stroom.learningflow.stage.Rebuilt;
import stroom.learningflow.stage.RecordMappings;
import stroom.learningflow.stage.RegressionSet;
import stroom.learningflow.stage.Replayable;
import stroom.learningflow.stage.SpendBreaker;
import stroom.learningflow.stage.Stage;
import stroom.security.api.SecurityContext;
import stroom.security.shared.AppPermission;
import stroom.security.shared.DocumentPermission;
import stroom.util.logging.LambdaLogger;
import stroom.util.logging.LambdaLoggerFactory;
import stroom.util.logging.LogUtil;
import stroom.util.pipeline.scope.PipelineScopeRunnable;
import stroom.util.shared.NullSafe;
import stroom.util.shared.PageRequest;
import stroom.util.shared.PageResponse;
import stroom.util.shared.PermissionException;
import stroom.util.shared.ResultPage;

import jakarta.inject.Inject;
import jakarta.inject.Provider;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/// The service behind the Supervisor screen and a pipeline's Learning Status tab: the learners of every
/// Smart Pipeline, their sessions (attempts), the translations (bindings) serving them and the guidance left
/// for them, and what a person may do to each. Its REST resource ([SupervisorResourceImpl]) does the audit
/// logging and delegates here.
///
/// A request names a learner by its pipeline and element alone. The Learning Flow it runs under is the one
/// its element names now, or, for a pipeline that has been deleted, the one its learning is listed under.
///
/// What is learned for a feed belongs to the feed's pipeline, so access follows the pipeline's permissions.
/// A user who may view a pipeline may read its learners' sessions, waiting streams and guidance (a session's
/// transcript includes what the model was shown of the feed's data). A user who may edit the pipeline may
/// also act on them: leave guidance, approve, reject, grant more budget, relearn, give up, improve or
/// retract. A deleted pipeline has no permissions to check, so its learning may be viewed by anyone with
/// VIEW on its Learning Flow document, and it cannot be changed. The lists that span documents only include
/// the documents and pipelines the user may view.
public class SupervisorService {

    private static final LambdaLogger LOGGER = LambdaLoggerFactory.getLogger(SupervisorService.class);

    /// The maximum number of rows a page may hold, whatever the request asks for. Without a limit, any user
    /// with VIEW on one document could fetch the whole table in one request.
    private static final int PAGE_LIMIT = 1000;
    /// The number of rows a page holds if the request does not say.
    private static final int PAGE_LENGTH = 100;
    /// How many of a learner's latest sessions are searched for the one that learned a translation.
    private static final int LATEST_SESSIONS = 50;
    /// How many streams besides the one it learned from a translation may be reviewed over.
    private static final int LATEST_STREAMS = 10;
    /// Why a person who may not view data is not shown what the checks found.
    static final String FINDINGS_NEED_VIEW_DATA =
            "What the checks found quotes the stream's own text, so it is shown only to someone who may view data.";
    /// Why a person who may not view the feed the session learned from is not shown what the checks found.
    static final String FINDINGS_NEED_THE_FEED =
            "What the checks found quotes the stream's own text, so it is shown only to someone who may view the "
            + "feed it came from.";
    /// Why a review turn's answer is not changed by hand.
    static final String REVIEW_NOT_AMENDED = "The reviewing model's answer is not changed by hand. Change the "
                                             + "answer before it to have the candidate reviewed again.";
    /// What a review turn's answer is shown as to someone who may not read what the checks found: the
    /// reviewer's reply quotes the records, as the checks' findings do.
    static final String REVIEW_ANSWER_WITHHELD =
            "The reviewing model's reply quotes the stream's own text, so it is shown only to someone who may "
            + "view data and the feed it came from.";

    private final Provider<Attempts> attemptsProvider;
    private final Provider<LearningFlowStore> storeProvider;
    private final Provider<StageFactory> stageFactoryProvider;
    private final Provider<PipelineScopeRunnable> pipelineScopeProvider;
    private final Provider<SecurityContext> securityContextProvider;
    private final Provider<Guidance> guidanceProvider;
    private final Provider<Deferrals> deferralsProvider;
    /// Checks whether the user may view or change a learner, shared with the Quality Assurance tab.
    private final LearnerAccess access;
    private final Provider<DeletedPipelines> deletedPipelinesProvider;
    private final Provider<LearnerBindings> learnerBindingsProvider;
    private final Provider<LearningPipelines> learningPipelinesProvider;
    private final Provider<DocFinder> docFinderProvider;
    private final Provider<TargetSchemas> targetSchemasProvider;
    private final Provider<PipelineZones> pipelineZonesProvider;
    private final Provider<Inputs> inputsProvider;
    private final Provider<FragmentParts> fragmentPartsProvider;
    private final Provider<PipelineStreamHeld> streamHeldProvider;
    private final Provider<Outputs> outputsProvider;
    private final Provider<RegressionSet> regressionSetProvider;

    @Inject
    public SupervisorService(final Provider<Attempts> attemptsProvider,
                             final Provider<LearningFlowStore> storeProvider,
                             final Provider<StageFactory> stageFactoryProvider,
                             final Provider<PipelineScopeRunnable> pipelineScopeProvider,
                             final Provider<SecurityContext> securityContextProvider,
                             final Provider<Guidance> guidanceProvider,
                             final Provider<Deferrals> deferralsProvider,
                             final LearnerAccess access,
                             final Provider<DeletedPipelines> deletedPipelinesProvider,
                             final Provider<LearnerBindings> learnerBindingsProvider,
                             final Provider<LearningPipelines> learningPipelinesProvider,
                             final Provider<DocFinder> docFinderProvider,
                             final Provider<TargetSchemas> targetSchemasProvider,
                             final Provider<PipelineZones> pipelineZonesProvider,
                             final Provider<Inputs> inputsProvider,
                             final Provider<FragmentParts> fragmentPartsProvider,
                             final Provider<PipelineStreamHeld> streamHeldProvider,
                             final Provider<Outputs> outputsProvider,
                             final Provider<RegressionSet> regressionSetProvider) {
        this.attemptsProvider = attemptsProvider;
        this.storeProvider = storeProvider;
        this.stageFactoryProvider = stageFactoryProvider;
        this.pipelineScopeProvider = pipelineScopeProvider;
        this.securityContextProvider = securityContextProvider;
        this.guidanceProvider = guidanceProvider;
        this.deferralsProvider = deferralsProvider;
        this.access = access;
        this.deletedPipelinesProvider = deletedPipelinesProvider;
        this.learnerBindingsProvider = learnerBindingsProvider;
        this.learningPipelinesProvider = learningPipelinesProvider;
        this.docFinderProvider = docFinderProvider;
        this.targetSchemasProvider = targetSchemasProvider;
        this.pipelineZonesProvider = pipelineZonesProvider;
        this.inputsProvider = inputsProvider;
        this.fragmentPartsProvider = fragmentPartsProvider;
        this.streamHeldProvider = streamHeldProvider;
        this.outputsProvider = outputsProvider;
        this.regressionSetProvider = regressionSetProvider;
    }

    // --------------------------------------------------------------------------------
    // Learners

    /// Lists the learning pipelines (one row per learner) for the Smart Pipelines screen, filtered and paged
    /// by the database. Each row is named with its pipeline and document, and is flagged if its oldest
    /// waiting stream is older than its document's maximum deferral age. The documents and pipelines the
    /// user may view are passed into the query, so that counts and paging are of what they may read.
    ///
    /// @param criteria Which learners: by Learning Flow, state, and whether deleted pipelines' are shown.
    /// @return A page of learners.
    public ResultPage<SupervisorLearner> findLearners(final LearnerCriteria criteria) {
        final LearnerCriteria asked = criteria == null
                ? new LearnerCriteria()
                : criteria;
        final Map<String, DocRef> readable = readable(asked.getDocUuid());
        final Map<String, LearningFlowDoc> docs = documents(readable.values());
        final PageRequest page = pageOf(asked.getPageRequest());
        final long offset = offsetOf(page);
        final LearningPipelines.Page found = learningPipelinesProvider.get().learners(readable.keySet(),
                learningOff(docs), asked.getStates(), asked.isShowDeletedPipelines(), viewablePipelines(),
                offset, pageLength(page));
        final List<SupervisorLearner> rows = named(found, readable, docs);
        return new ResultPage<>(rows, new PageResponse(offset, rows.size(), found.total(), true));
    }

    /// Lists the learners of one pipeline, for the pipeline's own editor: those of its Smart Pipeline
    /// elements that have learned or are learning, under whichever documents they run under. Requires VIEW
    /// on the pipeline.
    ///
    /// @param pipelineUuid The pipeline.
    /// @return Its learners, each with the time zone its pipeline reads timestamps in.
    public List<SupervisorLearner> fetchPipelineLearners(final String pipelineUuid) {
        if (NullSafe.isBlankString(pipelineUuid) || !access.mayPipeline(pipelineUuid, DocumentPermission.VIEW)) {
            throw new PermissionException(securityContextProvider.get().getUserRef(),
                    "You do not have permission to read this pipeline");
        }
        return pipelineRows(pipelineUuid);
    }

    /// Gets the document a learner runs under, so that its pipeline's editor can show the flow, pass mark
    /// and limits. Requires VIEW on the pipeline rather than on the document: the settings describe how
    /// that pipeline's feed is learned, which anyone who may see the pipeline may read, even if they cannot
    /// open the document itself.
    ///
    /// @param pipelineUuid The learner's pipeline.
    /// @param elementId    Its Smart Pipeline element.
    /// @return The Learning Flow the learner runs under.
    public LearningFlowDoc fetchSettings(final String pipelineUuid, final String elementId) {
        final Learner learner = readable(learner(pipelineUuid, elementId));
        return document(access.documentOf(learner).orElseThrow(() -> namesNoLearningFlow(learner)));
    }

    /// Lists the streams waiting on one learner, oldest first, a page at a time. Requires VIEW on its
    /// pipeline.
    ///
    /// @param pipelineUuid The learner's pipeline.
    /// @param elementId    Its Smart Pipeline element.
    /// @param pageRequest  The page.
    /// @return The streams waiting on it.
    public ResultPage<BacklogStream> findWaiting(final String pipelineUuid,
                                                 final String elementId,
                                                 final PageRequest pageRequest) {
        final Learner learner = readable(learner(pipelineUuid, elementId));
        final PageRequest page = pageOf(pageRequest);
        final long offset = offsetOf(page);
        final Deferrals.Waiting waiting = deferralsProvider.get().waitingOn(learner, offset, pageLength(page));
        final String docUuid = access.documentOf(learner).orElse(null);
        final DocRef doc = docUuid == null
                ? null
                : new DocRef(LearningFlowDoc.TYPE, docUuid);
        final long maxAge = maxDeferralAge(doc == null
                ? Map.of()
                : documents(List.of(doc)), docUuid);
        final long now = System.currentTimeMillis();
        final List<BacklogStream> rows = waiting.rows().stream()
                .map(row -> new BacklogStream(doc, row.inputId(), row.feed(), row.type(), row.failedAgainst(),
                        row.reason(), row.failingRecords(), row.firstDeferredMs(), row.attempts(),
                        row.raised(maxAge, now)))
                .toList();
        return new ResultPage<>(rows, new PageResponse(offset, rows.size(), waiting.total(), true));
    }

    /// Sends a learner back to learn afresh from its next stream. Requires EDIT on its pipeline.
    ///
    /// @param pipelineUuid The learner's pipeline.
    /// @param elementId    Its Smart Pipeline element.
    /// @param request      Why, optionally.
    /// @return The learner as it now stands, or null where it is no longer listed.
    public SupervisorLearner relearn(final String pipelineUuid,
                                     final String elementId,
                                     final ReasonRequest request) {
        final Learner learner = changeable(learner(pipelineUuid, elementId));
        final String who = securityContextProvider.get().getUserIdentityForAudit();
        final String given = request == null
                ? null
                : request.getReason();
        final String reason = NullSafe.isBlankString(given)
                ? "Sent back to be learned again by " + who
                : "Sent back to be learned again by " + who + ": " + given;
        final LearningFlowDoc doc = document(runningDocument(learner));
        stageFactoryProvider.get().supervisorActions().relearn(doc, learner, reason);
        return row(learner);
    }

    /// Gives a learner up. A reason is required, because the learner's streams error with it. Requires EDIT
    /// on its pipeline.
    ///
    /// @param pipelineUuid The learner's pipeline.
    /// @param elementId    Its Smart Pipeline element.
    /// @param request      Why, which is required.
    /// @return The learner as it now stands, or null where it is no longer listed.
    public SupervisorLearner giveUp(final String pipelineUuid,
                                    final String elementId,
                                    final ReasonRequest request) {
        if (request == null || NullSafe.isBlankString(request.getReason())) {
            throw new IllegalArgumentException("Giving a learner up says why: its streams error with the "
                                               + "reason");
        }
        final Learner learner = changeable(learner(pipelineUuid, elementId));
        final String by = securityContextProvider.get().getUserIdentityForAudit();
        final LearningFlowDoc doc = document(runningDocument(learner));
        stageFactoryProvider.get().supervisorActions().giveUp(doc, learner, request.getReason(), by);
        return row(learner);
    }

    // --------------------------------------------------------------------------------
    // Guidance

    /// Lists the guidance standing for a learner, oldest first. Requires VIEW on its pipeline.
    ///
    /// @param pipelineUuid The learner's pipeline.
    /// @param elementId    Its Smart Pipeline element.
    /// @return The guidance.
    public List<SupervisorGuidance> fetchGuidance(final String pipelineUuid, final String elementId) {
        return said(readable(learner(pipelineUuid, elementId)));
    }

    /// Leaves guidance for a learner, without asking for anything to be run.
    ///
    /// Requires EDIT on the pipeline rather than VIEW, because the guidance is included in every question
    /// the learner asks from now on, which changes how its feed is learned.
    ///
    /// @param pipelineUuid The learner's pipeline.
    /// @param elementId    Its Smart Pipeline element.
    /// @param request      What to tell it.
    /// @return The guidance standing for it, this among it.
    public List<SupervisorGuidance> addGuidance(final String pipelineUuid,
                                                final String elementId,
                                                final GuidanceRequest request) {
        if (request == null || NullSafe.isBlankString(request.getMessage())) {
            throw new IllegalArgumentException("There is nothing to record: the message is empty");
        }
        final Learner learner = changeable(learner(pipelineUuid, elementId));
        guidanceProvider.get().given(learner, runningDocument(learner), request.getMessage(),
                securityContextProvider.get().getUserIdentityForAudit());
        return said(learner);
    }

    /// Withdraws guidance left for a learner. Guidance that turns out to be wrong is worse than none,
    /// because it is included in every question the learner asks until it is withdrawn.
    ///
    /// Only guidance left for this learner is withdrawn: an id naming another learner's guidance, even
    /// under the same Learning Flow, withdraws nothing, as permission to change that one is its own
    /// pipeline's.
    ///
    /// Turns that already included it still record that they did, and a replayed session replays them as
    /// they were. Withdrawn guidance is only left out of questions asked from now on.
    ///
    /// @param pipelineUuid The learner's pipeline.
    /// @param elementId    Its Smart Pipeline element.
    /// @param id           The guidance to withdraw.
    /// @return The guidance standing for it, without that.
    public List<SupervisorGuidance> deleteGuidance(final String pipelineUuid,
                                                   final String elementId,
                                                   final long id) {
        final Learner learner = changeable(learner(pipelineUuid, elementId));
        guidanceProvider.get().withdraw(learner, runningDocument(learner), id);
        return said(learner);
    }

    // --------------------------------------------------------------------------------
    // Attempts

    /// Finds the learning sessions the user may read, newest first, filtered by the criteria.
    ///
    /// @param criteria The filters, and which page of results to return.
    /// @return The page of sessions, without their turns.
    public ResultPage<SupervisorAttempt> findAttempts(final AttemptCriteria criteria) {
        final AttemptCriteria asked = criteria == null
                ? new AttemptCriteria()
                : criteria;
        // The documents and pipelines the user may see are passed into the query rather than used to filter
        // its result. Filtering afterwards would make the total count reveal how many sessions exist that
        // they may not see, and pages would come back short with no way to reach the end. One learner's
        // sessions, as its pipeline's editor asks for them, are checked against the pipeline instead, and
        // may be under any document.
        final Page page = asked.getLearner() == null
                ? attemptsProvider.get().found(asked, List.copyOf(readable(asked.getDocUuid()).keySet()),
                viewablePipelines())
                : attemptsProvider.get().found(asked, learnersDocuments(asked.getLearner()));
        // Which of the page's pipelines are deleted, looked up once for the page rather than once per row.
        final Set<String> deleted = deletedPipelinesProvider.get().deletedOf(page.attempts().stream()
                .map(attempt -> attempt.attempt().learner().pipelineUuid())
                .collect(Collectors.toSet()));
        final List<SupervisorAttempt> rows = page.attempts().stream()
                .map(attempt -> attempt(attempt, List.of(),
                        deleted.contains(attempt.attempt().learner().pipelineUuid())))
                .toList();
        final long offset = asked.getPageRequest() == null || asked.getPageRequest().getOffset() == null
                ? 0L
                : asked.getPageRequest().getOffset();
        return new ResultPage<>(rows, new PageResponse(offset, rows.size(), page.total(), true));
    }

    /// Gets one learning session with its turns. Requires VIEW on its pipeline.
    ///
    /// @param id The session's id.
    /// @return The session and its turns.
    public SupervisorAttempt fetchAttempt(final long id) {
        return detail(read(id));
    }

    /// Rebuilds the prompt that was sent to the model for one turn, for a person to inspect.
    ///
    /// Prompts are rebuilt rather than stored, because a stored prompt would be a copy of the stream's text
    /// that could be read without the view-data permission and would outlive the stream under retention.
    /// If the prompt cannot be rebuilt exactly, the reason is returned rather than an approximation.
    ///
    /// @param id     The session's id.
    /// @param number The turn's number.
    /// @return The prompt, or why it can't be shown.
    public RebuiltPrompt fetchPrompt(final long id, final int number) {
        final Recorded attempt = read(id);
        if (attempt.turns().stream().noneMatch(turn -> turn.number() == number)) {
            throw new IllegalArgumentException("Attempt " + id + " has no turn " + number);
        }
        if (!securityContextProvider.get().hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)) {
            return RebuiltPrompt.refused("The prompt carries the stream's own text, so it is shown only to "
                                         + "someone who may view data.");
        }
        if (attempt.attempt().isRevision()) {
            return RebuiltPrompt.refused("This run revised a translation from records a person marked, which "
                                         + "its prompts were built around, so its prompt can't be rebuilt.");
        }
        if (attempt.attempt().isImprovement() || attempt.attempt().inputId() == null) {
            return RebuiltPrompt.refused("This run improved a translation from the records it was accepted "
                                         + "on rather than from a stream, so its prompt can't be rebuilt.");
        }
        final Optional<Input> input = inputsProvider.get().byId(attempt.attempt().inputId());
        if (input.isEmpty()) {
            return RebuiltPrompt.refused("The stream this run learned from has been deleted, or can't be "
                                         + "read, so its prompt can't be rebuilt.");
        }
        final LearningFlowDoc doc = documentOf(attempt);
        // Run in a pipeline scope even though there is no pipeline here, because rebuilding runs pipelines
        // and the stage's components report errors through the scoped error receiver, as they do for the
        // deferred worker.
        final Optional<Rebuilt> rebuilt = pipelineScopeProvider.get().scopeResult(() ->
                stageFactoryProvider.get().create().rebuild(doc, id, input.get()));
        if (rebuilt.isEmpty()) {
            return RebuiltPrompt.refused("This run was asked before the words it used were kept, so its "
                                         + "prompt can't be rebuilt without guessing.");
        }
        final Rebuilt prompts = rebuilt.get();
        final String prompt = prompts.prompts().get(number);
        if (prompt == null) {
            return RebuiltPrompt.refused("This question was asked in a later round of the run, after the "
                                         + "whole stream was checked, or after the Learning Flow's steps "
                                         + "changed; only the first round can be rebuilt.");
        }
        final List<String> notes = new ArrayList<>();
        notes.add("The questions and answers before it went with it, as the turns above show them.");
        final Integer withdrawn = prompts.withdrawn().get(number);
        if (withdrawn != null) {
            notes.add(withdrawn + " note(s) it carried have since been withdrawn, and aren't shown.");
        }
        if (prompts.olderThanBuiltIn()) {
            notes.add("Stroom has been upgraded since this run. The feedback is derived again, so the checks' "
                      + "wording in it may differ from what was sent.");
        }
        return new RebuiltPrompt(prompt, notes, null);
    }

    /// Describes the translation a session wrote, for a person deciding whether to approve it: its fragment
    /// pipeline, the documents that pipeline uses, and whether it can be stepped through on its own. Requires
    /// VIEW on its pipeline. Opening the fragment or its documents is then held to their own permissions.
    ///
    /// @param id The session's id.
    /// @return What the translation is made of; [DraftSummary#gone()] where the session wrote none, or it
    ///         has since been rejected or retracted.
    public DraftSummary fetchDraft(final long id) {
        final Recorded attempt = read(id);
        if (attempt.bindingUuid() == null) {
            return DraftSummary.gone();
        }
        return learnerBindingsProvider.get().byUuid(attempt.bindingUuid())
                .map(held -> fragmentPartsProvider.get().describe(held.binding().getPipeline()))
                .orElseGet(DraftSummary::gone);
    }

    /// Says what each check said about the translation a session learned, when it was judged as it was
    /// learned, for a person deciding whether to approve it, or wanting to know what advice one put to use
    /// fell short of. Advice never stops a translation being put to use, so this is where it is said. What
    /// the checks said is kept with the session when it is judged, so it is what the decision to write the
    /// translation rested on, including for a translation improved from the records it was accepted on, or
    /// learned from a stream since deleted. Requires VIEW on its pipeline, permission to view data, and VIEW
    /// on the feed of the stream it learned from, since the findings quote the stream: the same a person
    /// needs to read the stream itself, which is what judging again ([#fetchFindingsJudgedAgain]) does.
    ///
    /// @param id The session's id.
    /// @return What each check said, or why it can't be shown.
    public DraftFindings fetchFindings(final long id) {
        final Recorded attempt = read(id);
        if (!securityContextProvider.get().hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)) {
            return DraftFindings.refused(FINDINGS_NEED_VIEW_DATA);
        }
        if (!mayViewFeedsOf(attempt)) {
            return DraftFindings.refused(FINDINGS_NEED_THE_FEED);
        }
        return attemptsProvider.get().findingsOf(attempt.id())
                .map(DraftFindings::asLearned)
                .orElseGet(() -> DraftFindings.refused("Nothing the checks said was kept for this run: it was "
                                                       + "not judged."));
    }

    /// Works out what each check finds when the translation a session wrote is judged again over the stream
    /// it learned from, by the Learning Flow's checks as they are now, for a person who wants to know what a
    /// change to the checks would say of it. What the checks said when it was learned is [#fetchFindings].
    /// Requires VIEW on its pipeline, and permission to view data, since the findings quote the stream.
    ///
    /// The findings are worked out again rather than stored, for the same reason as a session's prompts
    /// ([#fetchPrompt]). Nothing is recorded. The model's review, if the session had one, is not asked
    /// again: what it said then is kept beside them.
    ///
    /// @param id The session's id.
    /// @return What each check found, or why it can't be shown.
    public DraftFindings fetchFindingsJudgedAgain(final long id) {
        final Recorded attempt = read(id);
        if (!securityContextProvider.get().hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)) {
            return DraftFindings.refused(FINDINGS_NEED_VIEW_DATA);
        }
        final Optional<Binding> binding = translationOf(attempt);
        if (binding.isEmpty()) {
            return DraftFindings.refused("This run has no translation left to judge: it wrote none, what it "
                                         + "wrote was rejected or removed, or a later run has replaced it.");
        }
        if (attempt.attempt().isImprovement() || attempt.attempt().inputId() == null) {
            return DraftFindings.refused("This run improved a translation from the records it was accepted on "
                                         + "rather than from a stream, so there is no stream to judge it over.");
        }
        final long inputId = attempt.attempt().inputId();
        final Optional<Input> input = inputsProvider.get().byId(inputId);
        if (input.isEmpty()) {
            return DraftFindings.refused("The stream this run learned from has been deleted, or can't be read, "
                                         + "so the translation can't be judged over it again.");
        }
        final LearningFlowDoc doc = documentOf(attempt);
        // Run in a pipeline scope, because judging runs the translation as a pipeline, and hold the stream in
        // it, so that the functions a stylesheet may use (the year a timestamp lacks, the stream's time zone)
        // answer for this stream as they did when it was judged before
        final List<Verdict> verdicts = pipelineScopeProvider.get().scopeResult(() -> {
            streamHeldProvider.get().hold(inputId, attempt.attempt().learner());
            return stageFactoryProvider.get().create().rejudge(doc, binding.get(), input.get());
        });
        // A model's review is not a check that can be run again: asked again it may say something else. So
        // the review the decision rested on is kept beside what today's checks find, as it was stored.
        final List<CheckFinding> found = new ArrayList<>(Findings.of(verdicts));
        attemptsProvider.get().findingsOf(attempt.id()).orElse(List.of()).stream()
                .filter(finding -> finding.getCheck() == Check.MODEL_REVIEW)
                .forEach(found::add);
        return DraftFindings.judgedAgain(found);
    }

    // --------------------------------------------------------------------------------
    // Reviewing records

    /// Shows what one of the learner's translations learned to do with a stream, one row per mapping (every
    /// record it turned into the same kind of output), and a page of one mapping's records, each beside what
    /// the translation made of it, so that a person can read whether each event says what its record says. The
    /// translation is replayed record by record over the start of the stream that is held in memory, and each
    /// record's output is judged by the Learning Flow's record checks. Nothing is recorded.
    ///
    /// The mappings are filtered by the request's quick filter and sorted by its sort, the riskiest first where
    /// it asks for none. The records are those of the mapping asked for, or of the first listed where that
    /// mapping isn't listed.
    ///
    /// The translation is the learner's draft awaiting review, or its translation in use; the stream is one
    /// the translation learned from, one waiting for a draft, or one a translation in use has translated
    /// lately. Only those are offered, and no other may be asked for. Requires VIEW on the learner's pipeline,
    /// and permission to view data, since the records quote the stream.
    ///
    /// @param pipelineUuid The learner's pipeline.
    /// @param elementId    Its Smart Pipeline element.
    /// @param request      Which translation and stream, which mappings and how sorted, and which mapping's
    ///                     records and page; null for the defaults.
    /// @return The mappings and the page, with the translations and streams that may be chosen instead; or why
    ///         nothing can be shown.
    public RecordReviewPage reviewRecords(final String pipelineUuid,
                                          final String elementId,
                                          final RecordReviewRequest request) {
        final Learner learner = readable(learner(pipelineUuid, elementId));
        final RecordReviewRequest asked = request == null
                ? new RecordReviewRequest(null, null, null, null, null, null)
                : request;
        if (!securityContextProvider.get().hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)) {
            return RecordReviewPage.refused(List.of(), null, List.of(), null,
                    "A translation's records quote the stream's own text, so they are shown only to someone who "
                    + "may view data.");
        }
        final Reviewing reviewing = reviewing(learner, asked.getBindingUuid(), asked.getStreamId());
        if (reviewing.refusal() != null) {
            return reviewing.refused(reviewing.refusal());
        }
        final Optional<Input> input = inputsProvider.get().byId(reviewing.streamId());
        if (input.isEmpty()) {
            return reviewing.refused("Stream " + reviewing.streamId() + " has been deleted, or can't be read.");
        }
        final Stage.Review review = review(learner, reviewing, input.get());
        if (review.refusal() != null) {
            return reviewing.refused(review.refusal());
        }
        final RecordMappings.Mapped mapped = RecordMappings.group(review.records());
        final MappingQuery.Result listed = MappingQuery.query(mapped.mappings(), asked.getQuickFilter(),
                asked.getSortList());
        final String mappingKey = listed.mappings().stream()
                .map(ReviewedMapping::getKey)
                .filter(key -> key.equals(asked.getMappingKey()))
                .findFirst()
                .orElse(listed.mappings().isEmpty()
                        ? null
                        : listed.mappings().get(0).getKey());
        final List<ReviewedRecord> admitted = review.records().stream()
                .filter(record -> mapped.isOf(record, mappingKey))
                .toList();
        final PageRequest page = pageOf(asked.getPageRequest());
        final int offset = (int) Math.min(offsetOf(page), admitted.size());
        final int end = Math.min(admitted.size(), offset + pageLength(page));
        return new RecordReviewPage(reviewing.translations(), reviewing.translation().getBindingUuid(),
                reviewing.streams(), reviewing.streamId(), listed.mappings(), mappingKey,
                admitted.subList(offset, end), offset, admitted.size(), review.records().size(), review.complete(),
                listed.filterError(), null);
    }

    /// Asks for a translation to be revised by a person reviewing it on the Review tab: they marked records
    /// of a stream as translated wrongly, said what is wrong in a note, or both.
    ///
    /// Requires EDIT on the pipeline, as improving does, because it spends a model's tokens and may rebind
    /// the learner; and *View Data*, because the records are the stream's own text, and they are put to the
    /// model. The request carries only the records' numbers: the stream is replayed under the same
    /// translation as the Review tab showed it, and the records are taken from that.
    ///
    /// The translation and the stream must be named, and must still be ones the Review tab would offer, so
    /// that a person is never asking about a translation that has changed since they looked.
    ///
    /// As with an improvement, the request opens a session and leaves it waiting at its first question for
    /// the worker, so the result says only whether it was asked.
    ///
    /// @param pipelineUuid The learner's pipeline.
    /// @param elementId    The learner's element in that pipeline.
    /// @param request      The translation, the stream, the records marked and the note.
    /// @return What came of the request, in words.
    public ImproveOutcome revise(final String pipelineUuid, final String elementId, final ReviseRequest request) {
        final Learner learner = changeable(learner(pipelineUuid, elementId));
        if (request == null || request.getBindingUuid() == null || request.getStreamId() == null) {
            throw new IllegalArgumentException("A revision names the translation and the stream that were "
                                               + "reviewed");
        }
        if (!securityContextProvider.get().hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)) {
            throw new PermissionException(securityContextProvider.get().getUserRef(),
                    "A revision puts the stream's own records to the AI, so it needs permission to view data");
        }
        final List<Integer> numbers = NullSafe.list(request.getRecordNumbers());
        if (numbers.size() > ReviseRequest.MOST_RECORDS) {
            throw new IllegalArgumentException("Mark at most " + ReviseRequest.MOST_RECORDS + " records for one "
                                               + "revision");
        }
        if (numbers.isEmpty() && NullSafe.isBlankString(request.getNote())) {
            throw new IllegalArgumentException("Mark at least one record, or say what to change, before asking "
                                               + "for a revision");
        }
        final Reviewing reviewing = reviewing(learner, request.getBindingUuid(), request.getStreamId());
        if (reviewing.refusal() != null) {
            return new ImproveOutcome(reviewing.refusal());
        }
        final long streamId = reviewing.streamId();
        final Optional<Input> input = inputsProvider.get().byId(streamId);
        if (input.isEmpty()) {
            return new ImproveOutcome("Stream " + streamId + " has been deleted, or can't be read.");
        }
        final String by = securityContextProvider.get().getUserIdentityForAudit();
        final LearningFlowDoc doc = document(runningDocument(learner));
        final Binding binding = reviewing.reviewable().binding();
        final Decision decision = pipelineScopeProvider.get().scopeResult(() -> {
            streamHeldProvider.get().hold(streamId, learner);
            return stageFactoryProvider.get().create().revise(doc, binding, input.get(), numbers,
                    request.getNote(), by).decision();
        });
        if (decision instanceof final Sentinel refused) {
            return new ImproveOutcome(refused.reason());
        }
        return new ImproveOutcome("Asked. The AI is working on it; what it comes to will show on the Learning "
                                  + "Status tab.");
    }

        /// Records a person's answer in place of the model's for one turn, and leaves the session for the
    /// learning job to resume. Requires EDIT on its pipeline, and the pipeline must still run under the
    /// session's document.
    ///
    /// @param id      The session's id.
    /// @param number  The number of the turn being answered.
    /// @param request The person's answer.
    /// @return The session as it now stands.
    public SupervisorAttempt amendTurn(final long id, final int number, final AmendTurnRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("No answer was given for turn " + number);
        }
        final Recorded attempt = stillUnder(live(change(id)));
        // The reviewing model's reply is its own: a person who could change it could pass a candidate the
        // reviewer failed, and one who may not read it would be shown only a note to save in its place
        if (attempt.turns().stream()
                .anyMatch(turn -> turn.number() == number && turn.kind() == QuestionKind.REVIEW)) {
            throw new IllegalArgumentException(REVIEW_NOT_AMENDED);
        }
        final String answeredBy = securityContextProvider.get().getUserIdentityForAudit();
        stageFactoryProvider.get().supervisorActions().amend(documentOf(attempt), id, number, request.getAnswer(),
                answeredBy);
        return detail(read(id));
    }

    /// Approves the draft a session wrote, recording who approved it. Requires EDIT on its pipeline, and the
    /// pipeline must still run under the session's document.
    ///
    /// @param id The session's id.
    /// @return The session as it now stands.
    public SupervisorAttempt approve(final long id) {
        final Recorded attempt = stillUnder(live(change(id)));
        final String by = securityContextProvider.get().getUserIdentityForAudit();
        stageFactoryProvider.get().promotion().approve(documentOf(attempt), bindingOf(attempt), by);
        return detail(read(id));
    }

    /// Rejects the draft a session wrote, recording who rejected it and why. Rejecting a draft also gives
    /// the learner up with the reason. Requires EDIT on its pipeline, and the pipeline must still run under
    /// the session's document.
    ///
    /// @param id      The session's id.
    /// @param request The reason for the rejection, which is required.
    /// @return The session as it now stands.
    public SupervisorAttempt reject(final long id, final ReasonRequest request) {
        if (request == null || NullSafe.isBlankString(request.getReason())) {
            throw new IllegalArgumentException("A rejection says why: the learner gives up with the reason");
        }
        final Recorded attempt = stillUnder(live(change(id)));
        final String by = securityContextProvider.get().getUserIdentityForAudit();
        stageFactoryProvider.get().promotion().reject(documentOf(attempt), bindingOf(attempt), request.getReason(),
                by);
        return detail(read(id));
    }

    /// Sends the draft a session wrote back to be learned again, recording who sent it back. The draft is
    /// discarded and its learner learns again from its next stream, rather than being given up as a rejection
    /// gives it up. Any notes are kept as guidance for the learner, which every question asked about it from
    /// now on carries, the relearning's among them. Requires EDIT on its pipeline, and the pipeline must still
    /// run under the session's document.
    ///
    /// @param id      The session's id.
    /// @param request Notes for the AI, which may be empty.
    /// @return The session as it now stands.
    public SupervisorAttempt sendBack(final long id, final ReasonRequest request) {
        final Recorded attempt = stillUnder(live(change(id)));
        final String by = securityContextProvider.get().getUserIdentityForAudit();
        final Learner learner = attempt.attempt().learner();
        stageFactoryProvider.get().promotion().sendBack(documentOf(attempt), bindingOf(attempt), by);
        // The notes are kept only once the draft has been sent back, so that a refusal (the draft decided by
        // someone else meanwhile) leaves no guidance behind that nobody meant to give
        final String notes = request == null
                ? null
                : request.getReason();
        if (!NullSafe.isBlankString(notes)) {
            guidanceProvider.get().given(learner, runningDocument(learner), notes, by);
        }
        return detail(read(id));
    }

    /// Grants a parked session more budget and reopens it for the worker. Requires EDIT on its pipeline,
    /// and the pipeline must still run under the session's document.
    ///
    /// @param id      The session's id.
    /// @param request How many more tokens and how much more time it may spend.
    /// @return The session as it now stands.
    public SupervisorAttempt grant(final long id, final GrantRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Nothing was granted");
        }
        final Recorded attempt = stillUnder(live(change(id)));
        stageFactoryProvider.get().supervisorActions().grant(documentOf(attempt), id, request.getTokens(),
                request.getMs());
        return detail(read(id));
    }

    /// Sends a parked session to the exhaustion step and reopens it for the worker. Requires EDIT on its
    /// pipeline, and the pipeline must still run under the session's document.
    ///
    /// @param id The session's id.
    /// @return The session as it now stands.
    public SupervisorAttempt exhaust(final long id) {
        final Recorded attempt = stillUnder(live(change(id)));
        stageFactoryProvider.get().supervisorActions().exhaust(documentOf(attempt), id);
        return detail(read(id));
    }

    // --------------------------------------------------------------------------------
    // Bindings

    /// Asks for a binding that is already serving to be improved.
    ///
    /// Requires EDIT on the binding's pipeline, as approving a draft does, because it spends a model's
    /// tokens and may rebind the learner.
    ///
    /// The request opens a session and leaves it waiting at its first question; the worker then asks the
    /// model. A model conversation can last minutes, and holding an HTTP thread for it would not survive the
    /// node restarting or the browser giving up. Nothing waits on it: the serving binding goes on serving
    /// every stream, and a candidate takes over only by passing the ordinary promotion gate.
    ///
    /// The result therefore says only that the improvement was requested, not how it turned out. The
    /// outcome appears on the Learning Status tab, as every other session's does.
    ///
    /// @param bindingUuid The binding, which is serving.
    /// @param request     What should be better, optionally.
    /// @return What came of the request, in words.
    public ImproveOutcome improve(final String bindingUuid, final ImproveRequest request) {
        final Learner learner = changeableBinding(bindingUuid);
        final String by = securityContextProvider.get().getUserIdentityForAudit();
        final String message = request == null
                ? null
                : request.getMessage();
        final LearningFlowDoc doc = document(runningDocument(learner));
        final Decision decision = pipelineScopeProvider.get().scopeResult(() ->
                stageFactoryProvider.get().create().improve(doc, bindingUuid, message, by).decision());
        // If the session could not be opened, the reason is returned to the person now rather than left to
        // show up as an abandoned session. (Other problems, such as the binding being a draft, having no
        // accepted records, or learning being disabled, are thrown as exceptions by the stage.)
        if (decision instanceof final Sentinel refused) {
            return new ImproveOutcome(refused.reason());
        }
        return new ImproveOutcome("Asked. The AI is working on it; what it comes to will show here.");
    }

    /// Retracts a binding that is serving.
    ///
    /// A reason is required, because it is recorded against the session that wrote the binding.
    ///
    /// Returns how many streams the binding produced output for. That is the one consequence the person
    /// cannot see for themselves, and tells them how many streams they may want to reprocess.
    ///
    /// Requires EDIT on the binding's pipeline, as approving a draft does, because it changes what serves the
    /// pipeline.
    ///
    /// @param bindingUuid The binding, which is serving.
    /// @param request     Why, which is required.
    /// @return How many streams the binding produced output for.
    public Integer retract(final String bindingUuid, final ReasonRequest request) {
        if (request == null || NullSafe.isBlankString(request.getReason())) {
            throw new IllegalArgumentException("A retraction says why: the reason is recorded against "
                                               + "the attempt that wrote the binding");
        }
        final Learner learner = changeableBinding(bindingUuid);
        final String by = securityContextProvider.get().getUserIdentityForAudit();
        final LearningFlowDoc doc = document(runningDocument(learner));
        return stageFactoryProvider.get().promotion().retract(doc, bindingUuid, request.getReason(), by);
    }

    // --------------------------------------------------------------------------------
    // Rows

    /// One pipeline's learners, under every document, named, each with the time zone its pipeline reads
    /// timestamps in.
    private List<SupervisorLearner> pipelineRows(final String pipelineUuid) {
        final Map<String, DocRef> every = new LinkedHashMap<>();
        storeProvider.get().listDocuments().forEach(docRef -> every.put(docRef.getUuid(), docRef));
        final Map<String, LearningFlowDoc> docs = documents(every.values());
        final LearningPipelines.Page found = learningPipelinesProvider.get().learners(every.keySet(),
                learningOff(docs), List.of(), false, List.of(pipelineUuid), 0L, PAGE_LIMIT);
        return named(found, every, docs).stream()
                .map(this::withTimeZone)
                .toList();
    }

    /// The learner's row as it now stands, for an action on it to return; null where it is no longer listed.
    private SupervisorLearner row(final Learner learner) {
        return pipelineRows(learner.pipelineUuid()).stream()
                .filter(row -> learner.elementId().equals(row.getLearner().getElementId()))
                .findFirst()
                .orElse(null);
    }

    /// The UUIDs of documents with learning disabled, so that their learners can be shown as such.
    private static Set<String> learningOff(final Map<String, LearningFlowDoc> docs) {
        return docs.values().stream()
                .filter(doc -> doc.getLearningMode() == LearningMode.DISABLED)
                .map(LearningFlowDoc::getUuid)
                .collect(Collectors.toSet());
    }

    /// The pipelines with learning that the user may see in a list: those they may view, and those that
    /// have been deleted, whose learning is read through the Learning Flow it is listed under, which the
    /// lists also require. Only the few pipelines that have learning are checked.
    private Set<String> viewablePipelines() {
        final Set<String> pipelines = learningPipelinesProvider.get().pipelines();
        final Set<String> deleted = deletedPipelinesProvider.get().deletedOf(pipelines);
        return pipelines.stream()
                .filter(pipelineUuid -> deleted.contains(pipelineUuid)
                                        || access.mayPipeline(pipelineUuid, DocumentPermission.VIEW))
                .collect(Collectors.toSet());
    }

    /// Completes a page of learner rows with the names of their pipeline and document, and with flags
    /// derived from the document: whether the oldest wait exceeds the maximum deferral age, whether the
    /// rolling score is below the relearn threshold, whether there is no marked-Unknown fallback, and why
    /// learning is paused by the spend breaker, if it is.
    private List<SupervisorLearner> named(final LearningPipelines.Page found,
                                          final Map<String, DocRef> docRefs,
                                          final Map<String, LearningFlowDoc> docs) {
        final DocFinder docFinder = docFinderProvider.get();
        final long now = System.currentTimeMillis();
        final Set<String> noFallback = noFallback(docs.values());
        final Map<String, String> spendPaused = spendPaused(docs.values());
        return found.learners().stream()
                .map(row -> row.named(docFinder.decorate(row.getPipeline()),
                        docRefs.get(row.getDoc().getUuid()),
                        row.getOldestWaitMs() != null
                        && now - row.getOldestWaitMs() > maxDeferralAge(docs, row.getDoc().getUuid()),
                        belowThreshold(docs.get(row.getDoc().getUuid()), row.getRollingScore()),
                        noFallback.contains(row.getDoc().getUuid()),
                        spendPaused.get(row.getDoc().getUuid())))
                .toList();
    }

    /// Reads each document once. A document that cannot be read is left out, and its rows use the default
    /// settings.
    private Map<String, LearningFlowDoc> documents(final Collection<DocRef> docRefs) {
        final Map<String, LearningFlowDoc> docs = new LinkedHashMap<>();
        for (final DocRef docRef : docRefs) {
            try {
                final LearningFlowDoc doc = storeProvider.get().readDocument(docRef);
                if (doc != null) {
                    docs.put(docRef.getUuid(), doc);
                }
            } catch (final RuntimeException e) {
                LOGGER.debug(() -> LogUtil.message("Document {} could not be read: {}", docRef.getUuid(),
                        e.getMessage()));
            }
        }
        return docs;
    }

    /// The UUIDs of documents whose target schema isn't event-logging, which therefore have no marked
    /// Unknown event for *Finish with Unknowns* to write. A document naming no target, or one whose target
    /// this node can't read, is treated as event-logging.
    private Set<String> noFallback(final Collection<LearningFlowDoc> docs) {
        final TargetSchemas targetSchemas = targetSchemasProvider.get();
        return docs.stream()
                .filter(doc -> targetSchemas.of(doc)
                        .map(target -> !target.isEventLogging())
                        .orElse(false))
                .map(LearningFlowDoc::getUuid)
                .collect(Collectors.toSet());
    }

    /// Adds to a learner's row the time zone its pipeline reads timestamps in when a stream has no
    /// `TimeZone` header, where that zone was set, and any problem with the pipeline's property, so that a
    /// surprising date can be traced to what set the zone.
    private SupervisorLearner withTimeZone(final SupervisorLearner row) {
        final ResolvedZone zone = pipelineZonesProvider.get().of(learner(row.getLearner()), null);
        return row.withTimeZone(zone.id(), zone.source(), zone.problem());
    }

    /// For each document that cannot start a learning session now because a spend ceiling (its own or the
    /// cluster's) has been reached, the reason why. It asks the same breaker the stages use, so the list
    /// shows exactly what is holding the streams back.
    private Map<String, String> spendPaused(final Collection<LearningFlowDoc> docs) {
        final SpendBreaker breaker = stageFactoryProvider.get().breaker();
        final Map<String, String> paused = new HashMap<>();
        for (final LearningFlowDoc doc : docs) {
            breaker.tripped(doc).ifPresent(reason -> paused.put(doc.getUuid(), reason));
        }
        return paused;
    }

    /// Whether a learner's rolling score is below its document's relearn threshold. False if the document
    /// could not be read or the learner has not yet served enough records to have a rolling score.
    private static boolean belowThreshold(final LearningFlowDoc doc, final Double rollingScore) {
        return doc != null
               && rollingScore != null
               && rollingScore < doc.getRelearnThreshold();
    }

    private static long maxDeferralAge(final Map<String, LearningFlowDoc> docs, final String docUuid) {
        final LearningFlowDoc doc = docs.get(docUuid);
        return doc == null
                ? LearningFlowDoc.builder().build().getMaxDeferralAgeMs()
                : doc.getMaxDeferralAgeMs();
    }

    private List<SupervisorGuidance> said(final Learner learner) {
        return guidanceProvider.get().standing(learner).stream()
                .map(given -> new SupervisorGuidance(given.id(), given.message(), given.author(),
                        given.timeMs()))
                .toList();
    }

    /// The number of rows a page may hold: what was asked for, clamped to between 1 and [#PAGE_LIMIT].
    /// Both ends are clamped because an unbounded length would return the whole table in one call, and a
    /// negative one would reach the database as `LIMIT -1` and cause a server error.
    private static int pageLength(final PageRequest page) {
        final int asked = NullSafe.getOrElse(page.getLength(), Integer::intValue, PAGE_LENGTH);
        return Math.max(1, Math.min(asked, PAGE_LIMIT));
    }

    /// The page asked for, or the first page if none was.
    private static PageRequest pageOf(final PageRequest asked) {
        return asked == null
                ? new PageRequest(0, PAGE_LENGTH)
                : asked;
    }

    /// The offset a page starts at, which is never negative.
    private static long offsetOf(final PageRequest page) {
        return Math.max(0L, NullSafe.getOrElse(page.getOffset(), Integer::longValue, 0L));
    }

    // --------------------------------------------------------------------------------
    // Learners and the documents they run under

    /// The learner a request names by its pipeline UUID and element id.
    private static Learner learner(final String pipelineUuid, final String elementId) {
        if (NullSafe.isBlankString(pipelineUuid) || NullSafe.isBlankString(elementId)) {
            throw new IllegalArgumentException("Say which learner: its pipeline and element");
        }
        return new Learner(pipelineUuid, elementId);
    }

    /// The learner a row or criteria names.
    private static Learner learner(final LearnerRef ref) {
        if (ref == null) {
            throw new IllegalArgumentException("Say which learner: its pipeline and element");
        }
        return learner(ref.getPipelineUuid(), ref.getElementId());
    }

    /// The document a live learner runs under, which a change to it is made under.
    private String runningDocument(final Learner learner) {
        return access.documentOf(learner).orElseThrow(() -> namesNoLearningFlow(learner));
    }

    private static IllegalStateException namesNoLearningFlow(final Learner learner) {
        return new IllegalStateException("Element " + learner.elementId() + " of pipeline "
                                         + learner.pipelineUuid() + " doesn't name a Learning Flow");
    }

    private static LearnerRef ref(final Learner learner) {
        return new LearnerRef(learner.pipelineUuid(), learner.elementId());
    }

    private LearningFlowDoc document(final String docUuid) {
        return stored(docUuid)
                .orElseThrow(() -> new IllegalArgumentException("There is no Learning Flow " + docUuid));
    }

    private Optional<LearningFlowDoc> stored(final String docUuid) {
        return Optional.ofNullable(storeProvider.get().readDocument(new DocRef(LearningFlowDoc.TYPE, docUuid)));
    }

    /// The documents the user may view, keyed by UUID, narrowed to the one asked about if there is one.
    /// An installation has only a handful of documents, so checking each one costs little compared with the
    /// query it saves.
    private Map<String, DocRef> readable(final String asked) {
        final Map<String, DocRef> readable = new LinkedHashMap<>();
        storeProvider.get().listDocuments().stream()
                .filter(docRef -> asked == null || asked.equals(docRef.getUuid()))
                .filter(docRef -> access.mayDocument(docRef.getUuid(), DocumentPermission.VIEW))
                .forEach(docRef -> readable.put(docRef.getUuid(), docRef));
        return readable;
    }

    /// The documents a learner's sessions may be under: every document, since its pipeline may have run
    /// under more than one, if the user may view the learner; none if they may not.
    private List<String> learnersDocuments(final LearnerRef ref) {
        final Learner learner = learner(ref);
        return storeProvider.get().listDocuments().stream()
                .map(DocRef::getUuid)
                .filter(uuid -> access.mayLearner(learner, uuid, DocumentPermission.VIEW))
                .toList();
    }

    // --------------------------------------------------------------------------------
    // Permissions

    /// Checks the user may view the learner's pipeline (or, for a deleted pipeline, the Learning Flow its
    /// learning is listed under).
    private Learner readable(final Learner learner) {
        if (!access.mayLearner(learner, access.documentOf(learner).orElse(null), DocumentPermission.VIEW)) {
            throw new PermissionException(securityContextProvider.get().getUserRef(),
                    "You do not have permission to read the pipeline of element " + learner.elementId());
        }
        return learner;
    }

    /// Checks the user may edit the learner's pipeline, and that the pipeline has not been deleted. VIEW is
    /// checked first, so that a user who may not read the pipeline isn't told it was deleted.
    private Learner changeable(final Learner learner) {
        live(readable(learner));
        if (!access.mayPipeline(learner.pipelineUuid(), DocumentPermission.EDIT)) {
            throw new PermissionException(securityContextProvider.get().getUserRef(),
                    "You do not have permission to change how the pipeline of element " + learner.elementId()
                    + " learns");
        }
        return learner;
    }

    /// Gets the learner of a binding the user may change. A binding that doesn't exist, or whose learner
    /// they may not view, gets the same permission error, so that the response doesn't reveal which
    /// bindings exist.
    private Learner changeableBinding(final String bindingUuid) {
        final Learner learner = learnerBindingsProvider.get().byUuid(bindingUuid)
                .map(LearnerBindings.Held::learner)
                .filter(held -> access.mayLearner(held, access.documentOf(held).orElse(null),
                        DocumentPermission.VIEW))
                .orElseThrow(() -> new PermissionException(securityContextProvider.get().getUserRef(),
                        "You do not have permission to change binding " + bindingUuid));
        return changeable(learner);
    }

    /// Checks that a session's pipeline has not been deleted. A deleted pipeline's learning is kept, read
    /// only, until it ages out, because anything a person changed would serve or teach a pipeline that will
    /// never run again.
    private Recorded live(final Recorded attempt) {
        live(attempt.attempt().learner());
        return attempt;
    }

    /// Checks that the learner's pipeline has not been deleted.
    private Learner live(final Learner learner) {
        if (deletedPipelinesProvider.get().isDeleted(learner.pipelineUuid())) {
            throw new IllegalStateException("The pipeline of element " + learner.elementId() + " has been "
                                            + "deleted: what it learned is kept to be read until it ages "
                                            + "out, and nothing more is done with it");
        }
        return learner;
    }

    /// Checks that a session's learner still runs under the document the session was learning for. A
    /// session keeps its document as a historical record, but changing a session changes its learner, and
    /// once the pipeline has been pointed at another document the old document no longer governs it.
    private Recorded stillUnder(final Recorded attempt) {
        final boolean runsUnder = access.documentOf(attempt.attempt().learner())
                .filter(attempt.attempt().docUuid()::equals)
                .isPresent();
        if (!runsUnder) {
            throw new IllegalStateException("Attempt " + attempt.id() + " was learning for a pipeline that no "
                                            + "longer runs under its Learning Flow; act on it from the "
                                            + "Learning Flow the pipeline names now");
        }
        return attempt;
    }

    /// Whether the user may view every feed a session's records came from: its stream's, or for an
    /// improvement, which learns from no stream, every feed its binding's records are kept on.
    private boolean mayViewFeedsOf(final Recorded attempt) {
        final String feed = attempt.attempt().feed();
        if (!NullSafe.isBlankString(feed) || !attempt.attempt().isImprovement()) {
            return mayViewFeed(feed);
        }
        return regressionSetProvider.get().feedsOf(attempt.attempt().improving())
                .filter(feeds -> !feeds.isEmpty())
                .map(feeds -> feeds.stream().allMatch(this::mayViewFeed))
                .orElse(false);
    }

    /// Whether the user may read what was said about a session's records: by the checks, or by the reviewing
    /// model.
    private boolean mayReadWhatWasSaid(final Recorded attempt) {
        return securityContextProvider.get().hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)
               && mayViewFeedsOf(attempt);
    }

    // Whether the user may view a feed's streams, as the stream store asks before it shows one: VIEW on the
    // feed of that name. A feed that no longer exists, or a session that names none, is not viewable
    private boolean mayViewFeed(final String feed) {
        if (NullSafe.isBlankString(feed)) {
            return false;
        }
        final SecurityContext securityContext = securityContextProvider.get();
        return docFinderProvider.get().findByName(FeedDoc.TYPE, feed).stream()
                .anyMatch(docRef -> securityContext.hasDocumentPermission(docRef, DocumentPermission.VIEW));
    }

    /// Gets a session the user may view. A session they may not see and one that does not exist give the
    /// same error, so that the response doesn't reveal which sessions exist.
    private Recorded read(final long id) {
        return permitted(id, DocumentPermission.VIEW);
    }

    /// Gets a session the user may change. Approving a draft puts its binding in force, rejecting one gives
    /// the learner up, and resuming a session spends a model's tokens. All of these change what serves the
    /// session's pipeline, so they require the same permission as editing the pipeline.
    private Recorded change(final long id) {
        return permitted(id, DocumentPermission.EDIT);
    }

    private Recorded permitted(final long id, final DocumentPermission permission) {
        final Recorded attempt = attemptsProvider.get().byId(id).orElse(null);
        if (attempt == null
            || !access.mayLearner(attempt.attempt().learner(), attempt.attempt().docUuid(), permission)) {
            throw new PermissionException(securityContextProvider.get().getUserRef(),
                    "You do not have permission to read attempt " + id);
        }
        return attempt;
    }

    // --------------------------------------------------------------------------------
    // Attempts as the client reads them

    private String bindingOf(final Recorded attempt) {
        if (attempt.bindingUuid() == null) {
            throw new IllegalStateException("Attempt " + attempt.id() + " drafted no binding to decide about");
        }
        return attempt.bindingUuid();
    }

    // --------------------------------------------------------------------------------
    // Reviewing records: what may be reviewed

    /// Works out what a review of a learner's records is of: the translations it may choose between, the one
    /// asked for (or the draft, or the translation in use), the streams it may be reviewed over, and the one
    /// asked for (or the first offered).
    private Reviewing reviewing(final Learner learner, final String bindingUuid, final Long streamId) {
        final List<Reviewable> reviewable = reviewable(learner);
        final List<ReviewTranslation> translations = reviewable.stream()
                .map(Reviewable::translation)
                .toList();
        if (reviewable.isEmpty()) {
            return Reviewing.refusal(translations, "This element has no translation to review yet: it has "
                                                   + "nothing in use and no draft awaiting review.");
        }
        final Optional<Reviewable> chosen = bindingUuid == null
                ? Optional.of(reviewable.get(0))
                : reviewable.stream()
                        .filter(candidate -> bindingUuid.equals(candidate.translation().getBindingUuid()))
                        .findFirst();
        if (chosen.isEmpty()) {
            return Reviewing.refusal(translations, "The translation you were looking at has since been "
                                                   + "approved, replaced or removed. Look again.");
        }
        final List<ReviewStream> streams = streamsOf(learner, chosen.get());
        if (streams.isEmpty()) {
            return new Reviewing(translations, chosen.get(), streams, null, "There is no stream to review this "
                                                                           + "translation over: the stream it "
                                                                           + "learned from has gone and it "
                                                                           + "hasn't translated any since.");
        }
        final Long shown = streamId == null
                ? Long.valueOf(streams.get(0).getStreamId())
                : streamId;
        if (streams.stream().noneMatch(stream -> stream.getStreamId() == shown)) {
            return new Reviewing(translations, chosen.get(), streams, null, "Stream " + shown + " isn't one this "
                                                                            + "translation learned from, waits "
                                                                            + "for or has translated lately.");
        }
        return new Reviewing(translations, chosen.get(), streams, shown, null);
    }

    /// The learner's translations that may be reviewed, the draft awaiting review first, each with the
    /// session that learned it where that can be found among its latest sessions.
    private List<Reviewable> reviewable(final Learner learner) {
        final List<Binding> bindings = learnerBindingsProvider.get().forLearner(learner);
        final List<Recorded> latest = attemptsProvider.get()
                .found(AttemptCriteria.forLearner(new PageRequest(0, LATEST_SESSIONS), ref(learner)),
                        learnersDocuments(ref(learner)))
                .attempts();
        final List<Reviewable> reviewable = new ArrayList<>();
        bindings.stream()
                .filter(Binding::isDraft)
                .forEach(binding -> reviewable.add(reviewable(binding, latest)));
        bindings.stream()
                .filter(binding -> !binding.isDraft() && binding.getPipeline() != null)
                .forEach(binding -> reviewable.add(reviewable(binding, latest)));
        return List.copyOf(reviewable);
    }

    // A translation with the newest of the sessions given that wrote it, or put it to use
    private Reviewable reviewable(final Binding binding, final List<Recorded> latest) {
        final Recorded learnedBy = latest.stream()
                .filter(attempt -> translationOf(attempt)
                        .map(Binding::getUuid)
                        .filter(binding.getUuid()::equals)
                        .isPresent())
                .findFirst()
                .orElse(null);
        return new Reviewable(new ReviewTranslation(binding.getUuid(), binding.isDraft(), learnedBy == null
                ? null
                : learnedBy.id()), binding, learnedBy);
    }

    /// The streams a translation may be reviewed over, each once: the one it learned from, then the streams
    /// waiting for it where it is a draft, or the streams it has translated lately, newest first, where it is
    /// in use.
    private List<ReviewStream> streamsOf(final Learner learner, final Reviewable reviewable) {
        final Map<Long, ReviewStream> streams = new LinkedHashMap<>();
        final Long learnedFrom = reviewable.learnedFrom();
        if (learnedFrom != null && inputsProvider.get().byId(learnedFrom).isPresent()) {
            streams.put(learnedFrom, new ReviewStream(learnedFrom, ReviewStreamRole.LEARNED_FROM));
        }
        if (reviewable.binding().isDraft()) {
            deferralsProvider.get().waitingOn(learner, 0L, LATEST_STREAMS).rows()
                    .forEach(row -> streams.putIfAbsent(row.inputId(),
                            new ReviewStream(row.inputId(), ReviewStreamRole.WAITING)));
        } else {
            final List<Replayable> translated = outputsProvider.get().boundBy(reviewable.binding().getUuid(),
                    reviewable.binding().getPipeline().getUuid());
            for (int i = translated.size() - 1; i >= 0 && streams.size() < LATEST_STREAMS + 1; i--) {
                final long inputId = translated.get(i).inputId();
                streams.putIfAbsent(inputId, new ReviewStream(inputId, ReviewStreamRole.TRANSLATED));
            }
        }
        return List.copyOf(streams.values());
    }

    // Replays the translation over the stream inside a pipeline scope, holding the stream in it, so that the
    // functions a stylesheet may use (the year a timestamp lacks, the stream's time zone) answer for this
    // stream as they do when it is served
    private Stage.Review review(final Learner learner, final Reviewing reviewing, final Input input) {
        final String docUuid = reviewing.learnedBy() != null
                ? reviewing.learnedBy().attempt().docUuid()
                : access.documentOf(learner).orElseThrow(() -> namesNoLearningFlow(learner));
        final LearningFlowDoc doc = stored(docUuid)
                .orElseThrow(() -> new IllegalStateException("The Learning Flow this translation was learned "
                                                             + "under has been deleted"));
        final boolean learnedFrom = reviewing.streamId().equals(reviewing.reviewable().learnedFrom());
        return pipelineScopeProvider.get().scopeResult(() -> {
            streamHeldProvider.get().hold(reviewing.streamId(), learner);
            return stageFactoryProvider.get().create().review(doc, reviewing.reviewable().binding(), input,
                    learnedFrom);
        });
    }

    /// The translation a session wrote, as it stands: its draft while that awaits review, or the translation
    /// serving its learner once the session put it to use, itself or by being approved. Approving a draft
    /// over a translation already in use copies it into that translation and removes the draft's binding,
    /// which is why the serving binding is looked for. Empty where the session wrote none, where what it
    /// wrote was rejected or retracted, or where a later session has put a translation to use since, which
    /// judging would mistake for this one's.
    private Optional<Binding> translationOf(final Recorded attempt) {
        if (attempt.bindingUuid() == null
            || (attempt.status() != AttemptStatus.AWAITING_REVIEW && attempt.status() != AttemptStatus.PROMOTED)) {
            return Optional.empty();
        }
        final LearnerBindings bindings = learnerBindingsProvider.get();
        final Optional<Binding> written = bindings.byUuid(attempt.bindingUuid()).map(LearnerBindings.Held::binding);
        if (attempt.status() == AttemptStatus.AWAITING_REVIEW) {
            return written.filter(Binding::isDraft);
        }
        // Put to use when the session closed, or when it was approved, whichever came later. A translation
        // put to use after that was put to use by a later session
        final long decidedMs = Math.max(attempt.updateTimeMs(),
                Objects.requireNonNullElse(attempt.review().reviewedTimeMs(), 0L));
        return written.or(() -> bindings.forLearner(attempt.attempt().learner()).stream()
                        .filter(binding -> !binding.isDraft())
                        .findFirst())
                .filter(binding -> !binding.isDraft())
                .filter(binding -> binding.getPromotedTimeMs() == null || binding.getPromotedTimeMs() <= decidedMs);
    }

    /// The Learning Flow a session ran under, which must still exist for anything to be done to it.
    private LearningFlowDoc documentOf(final Recorded attempt) {
        return stored(attempt.attempt().docUuid())
                .orElseThrow(() -> new IllegalStateException("The Learning Flow of attempt " + attempt.id()
                                                             + " has been deleted"));
    }

    private SupervisorAttempt detail(final Recorded attempt) {
        // A review's reply quotes the records, so it is shown only to someone who may read what the checks
        // found. Every other answer is a configuration or a choice
        final boolean anyReview = attempt.turns().stream()
                .anyMatch(turn -> turn.kind() == QuestionKind.REVIEW && turn.answer() != null);
        final boolean mayReadReview = anyReview && mayReadWhatWasSaid(attempt);
        return attempt(attempt, attempt.turns().stream()
                        .map(turn -> turn.kind() != QuestionKind.REVIEW || turn.answer() == null || mayReadReview
                                ? turn(turn)
                                : withheld(turn))
                        .toList(),
                deletedPipelinesProvider.get().isDeleted(attempt.attempt().learner().pipelineUuid()));
    }

    private static SupervisorAttempt attempt(final Recorded attempt,
                                             final List<SupervisorTurn> turns,
                                             final boolean pipelineDeleted) {
        return new SupervisorAttempt(
                attempt.id(),
                new DocRef(LearningFlowDoc.TYPE, attempt.attempt().docUuid()),
                ref(attempt.attempt().learner()),
                attempt.attempt().feed(),
                attempt.attempt().type(),
                attempt.attempt().inputId(),
                attempt.attempt().node(),
                attempt.attempt().promotionMode(),
                attempt.status(),
                attempt.decision(),
                attempt.bindingUuid(),
                attempt.score(),
                attempt.tokensSpent(),
                attempt.grant().tokens(),
                attempt.grant().ms(),
                attempt.exhaustNext(),
                attempt.createTimeMs(),
                attempt.updateTimeMs(),
                turns,
                pipelineDeleted,
                attempt.report(),
                attempt.review().evidence(),
                attempt.review().reviewedBy(),
                attempt.review().reviewedTimeMs());
    }

    private static SupervisorTurn turn(final Turn turn) {
        return new SupervisorTurn(turn.number(), turn.stepId(), turn.candidate(), turn.kind(),
                turn.question(), turn.answer(), turn.answeredBy(), turn.outcome(), turn.score());
    }

    private static SupervisorTurn withheld(final Turn turn) {
        return new SupervisorTurn(turn.number(), turn.stepId(), turn.candidate(), turn.kind(),
                turn.question(), REVIEW_ANSWER_WITHHELD, turn.answeredBy(), turn.outcome(), turn.score());
    }


    // --------------------------------------------------------------------------------


    // A translation that may be reviewed, with the binding it is and the session that learned it, if known
    private record Reviewable(ReviewTranslation translation, Binding binding, Recorded learnedBy) {

        // The stream it was learned from, where that is known; an improvement learned from no stream
        Long learnedFrom() {
            return learnedBy == null
                    ? null
                    : learnedBy.attempt().inputId();
        }
    }

    // What a review is of: the translations it may choose between and the one chosen, the streams and the one
    // chosen, or why nothing can be reviewed
    private record Reviewing(List<ReviewTranslation> translations,
                             Reviewable reviewable,
                             List<ReviewStream> streams,
                             Long streamId,
                             String refusal) {

        static Reviewing refusal(final List<ReviewTranslation> translations, final String refusal) {
            return new Reviewing(translations, null, List.of(), null, refusal);
        }

        ReviewTranslation translation() {
            return reviewable == null
                    ? null
                    : reviewable.translation();
        }

        Recorded learnedBy() {
            return reviewable == null
                    ? null
                    : reviewable.learnedBy();
        }

        RecordReviewPage refused(final String why) {
            return RecordReviewPage.refused(translations, translation() == null
                    ? null
                    : translation().getBindingUuid(), streams, streamId, why);
        }
    }
}
