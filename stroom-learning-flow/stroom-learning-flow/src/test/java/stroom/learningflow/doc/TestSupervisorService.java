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
import stroom.learningflow.element.LearnerDocuments;
import stroom.learningflow.element.PipelineStreamHeld;
import stroom.learningflow.element.PipelineZones;
import stroom.learningflow.element.StageFactory;
import stroom.learningflow.fragment.FragmentParts;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.learning.TargetSchemas;
import stroom.learningflow.scoring.Judgement;
import stroom.learningflow.scoring.Score;
import stroom.learningflow.scoring.Verdict;
import stroom.learningflow.shared.AmendTurnRequest;
import stroom.learningflow.shared.AttemptCriteria;
import stroom.learningflow.shared.AttemptStatus;
import stroom.learningflow.shared.Binding;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.CheckFinding;
import stroom.learningflow.shared.CheckSetting;
import stroom.learningflow.shared.CheckState;
import stroom.learningflow.shared.DraftFindings;
import stroom.learningflow.shared.DraftSummary;
import stroom.learningflow.shared.GrantRequest;
import stroom.learningflow.shared.GuidanceRequest;
import stroom.learningflow.shared.ImproveRequest;
import stroom.learningflow.shared.LearnerCriteria;
import stroom.learningflow.shared.LearnerRef;
import stroom.learningflow.shared.LearnerState;
import stroom.learningflow.shared.LearningFlowDoc;
import stroom.learningflow.shared.PromotionMode;
import stroom.learningflow.shared.QuestionKind;
import stroom.learningflow.shared.ReasonRequest;
import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.RecordReviewPage;
import stroom.learningflow.shared.RecordReviewRequest;
import stroom.learningflow.shared.ReviewStream;
import stroom.learningflow.shared.ReviewStreamRole;
import stroom.learningflow.shared.ReviewTranslation;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.learningflow.shared.ReviewedRecord;
import stroom.learningflow.shared.ReviseRequest;
import stroom.learningflow.shared.StepOutcome;
import stroom.learningflow.shared.SupervisorGuidance;
import stroom.learningflow.shared.SupervisorLearner;
import stroom.learningflow.shared.SupervisorResource;
import stroom.learningflow.shared.SupervisorTurn;
import stroom.learningflow.shared.TimeZoneSource;
import stroom.learningflow.stage.Attempts;
import stroom.learningflow.stage.Guidance;
import stroom.learningflow.stage.Input;
import stroom.learningflow.stage.Inputs;
import stroom.learningflow.stage.Learner;
import stroom.learningflow.stage.LearningPipelines;
import stroom.learningflow.stage.Produced;
import stroom.learningflow.stage.Promotion;
import stroom.learningflow.stage.RegressionSet.Accepted;
import stroom.learningflow.stage.RegressionSet.Kind;
import stroom.learningflow.stage.SpendBreaker;
import stroom.learningflow.stage.Stage;
import stroom.learningflow.state.InMemoryAttempts;
import stroom.learningflow.state.InMemoryDeferrals;
import stroom.learningflow.state.InMemoryDeletedPipelines;
import stroom.learningflow.state.InMemoryGuidance;
import stroom.learningflow.state.InMemoryLearnerBindings;
import stroom.learningflow.state.InMemoryOutputs;
import stroom.learningflow.state.InMemoryRegressionSet;
import stroom.learningflow.state.InMemorySpend;
import stroom.pipeline.shared.PipelineDoc;
import stroom.security.api.SecurityContext;
import stroom.security.mock.MockSecurityContext;
import stroom.security.shared.AppPermission;
import stroom.security.shared.DocumentPermission;
import stroom.util.pipeline.scope.PipelineScopeRunnable;
import stroom.util.shared.PageRequest;
import stroom.util.shared.PermissionException;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;
import stroom.xmlschema.shared.XmlSchemaDoc;

import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatcher;
import org.mockito.Mockito;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// Tests the access rules of the service behind the Smart Pipelines screen and a pipeline's Learning Status
/// tab.
///
/// A request names a learner by its pipeline and element alone; the Learning Flow it runs under is the one its
/// element names. What may be done to a learner is governed by its pipeline's permissions: a Data Provider who
/// owns a pipeline can act on its learning without access to the Learning Flow, and permission on the Learning
/// Flow alone gives no access to a pipeline's learner. The exception is a learner whose pipeline has been
/// deleted, which has no permissions of its own, so it is readable through the Learning Flow's permission.
class TestSupervisorService {

    private static final LearnerRef OURS = new LearnerRef("pipeline-1", "learningFlow");
    private static final LearnerRef THEIRS = new LearnerRef("pipeline-2", "learningFlow");
    private static final LearnerRef GONE = new LearnerRef("pipeline-3", "learningFlow");
    // Another pipeline's learner, under the same Learning Flow as OURS
    private static final LearnerRef NEIGHBOUR = new LearnerRef("pipeline-4", "learningFlow");
    // A learner whose element names no Learning Flow
    private static final LearnerRef UNNAMED = new LearnerRef("pipeline-5", "learningFlow");

    private final InMemoryGuidance guidance = new InMemoryGuidance();
    private final InMemoryDeletedPipelines deletedPipelines = new InMemoryDeletedPipelines();
    private final InMemoryLearnerBindings learnerBindings = new InMemoryLearnerBindings();
    private final LearningFlowStore store = Mockito.mock(LearningFlowStore.class);
    private final LearningPipelines pipelines = Mockito.mock(LearningPipelines.class);
    // What every document has spent; a test sets a spend ceiling on a document when it wants the breaker tripped
    private final InMemorySpend spend = new InMemorySpend();
    private final StageFactory stageFactory = Mockito.mock(StageFactory.class);
    // The streams that sessions learned from; none is readable unless a test says otherwise
    private final Inputs inputs = Mockito.mock(Inputs.class);
    private final InMemoryAttempts attempts = new InMemoryAttempts();
    // Describes learned fragments; a test says what a fragment is made of when it needs one
    private final FragmentParts fragmentParts = Mockito.mock(FragmentParts.class);
    // Runs what it is given, as the pipeline scope a draft is judged again in
    private final PipelineScopeRunnable pipelineScope = pipelineScope();
    // Holds the stream a draft is judged over; nothing is held unless a draft is judged
    private final PipelineStreamHeld streamHeld = Mockito.mock(PipelineStreamHeld.class);
    // The streams waiting on learners, and those each translation has translated
    private final InMemoryDeferrals deferrals = new InMemoryDeferrals();
    private final InMemoryOutputs outputs = new InMemoryOutputs();
    private final InMemoryRegressionSet regressionSet = new InMemoryRegressionSet();
    // No target schema resolves unless a test sets one
    private TargetSchemas targetSchemas = TargetSchemas.none();
    private final SupervisorService resource = resource(MockSecurityContext::new);

    @Test
    void guidanceIsGivenToALearner() {
        assertThat(resource.addGuidance(OURS.getPipelineUuid(), OURS.getElementId(),
                new GuidanceRequest("Times are local.")))
                .singleElement()
                .satisfies(said -> assertThat(said.getMessage()).isEqualTo("Times are local."));
    }

    @Test
    void aLearnerWhoseElementNamesNoLearningFlowIsToldNothing() {
        assertThatThrownBy(() -> resource.addGuidance(UNNAMED.getPipelineUuid(), UNNAMED.getElementId(),
                new GuidanceRequest("Times are local.")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("doesn't name a Learning Flow");
        assertThatThrownBy(() -> resource.addGuidance(" ", OURS.getElementId(), new GuidanceRequest("Hello")))
                .describedAs("nor a learner not named at all")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Say which learner");
    }

    /// A deleted pipeline's learning is kept to be read until it ages out, and nothing more is done with it:
    /// what was said to its learner can still be read, though the pipeline names no Learning Flow now, and
    /// nothing is said to it, withdrawn, improved or retracted.
    @Test
    void aDeletedPipelinesLearnerIsReadAndNotChanged() {
        final Learner gone = learner(GONE);
        learnerBindings.append(gone, "doc-1", Binding.builder()
                .uuid("rule-gone")
                .pipeline(new DocRef("Pipeline", "fragment-gone", "DOOR-ACCESS learned"))
                .build());
        final long said = guidance.given(gone, "doc-1", "Times are local.", "jo");
        deletedPipelines.deleted(GONE.getPipelineUuid(), 1_000L);

        assertThat(resource.fetchGuidance(GONE.getPipelineUuid(), GONE.getElementId()))
                .describedAs("read, from the Learning Flow it is listed under")
                .singleElement()
                .satisfies(given -> assertThat(given.getMessage()).isEqualTo("Times are local."));
        assertThatThrownBy(() -> resource.addGuidance(GONE.getPipelineUuid(), GONE.getElementId(),
                new GuidanceRequest("And the year.")))
                .describedAs("told nothing")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("has been deleted");
        assertThatThrownBy(() -> resource.deleteGuidance(GONE.getPipelineUuid(), GONE.getElementId(), said))
                .describedAs("nothing withdrawn")
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> resource.improve("rule-gone", new ImproveRequest(null)))
                .describedAs("its binding not improved")
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> resource.retract("rule-gone", new ReasonRequest("Gone.")))
                .describedAs("or retracted")
                .isInstanceOf(IllegalStateException.class);
        assertThat(guidance.standing(gone)).hasSize(1);
    }

    /// Giving a learner up must state a reason, because its streams then fail with that reason as the error;
    /// and nothing is done to a deleted pipeline's learner.
    @Test
    void aLearnerIsGivenUpOnlyWithCause() {
        assertThatThrownBy(() -> resource.giveUp(OURS.getPipelineUuid(), OURS.getElementId(),
                new ReasonRequest(" ")))
                .describedAs("giving up says why")
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("says why");
        assertThatThrownBy(() -> resource.giveUp(OURS.getPipelineUuid(), OURS.getElementId(), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> resource.relearn(OURS.getPipelineUuid(), "", null))
                .describedAs("a learner is named by its pipeline and element")
                .isInstanceOf(IllegalArgumentException.class);

        deletedPipelines.deleted(GONE.getPipelineUuid(), 1_000L);
        assertThatThrownBy(() -> resource.giveUp(GONE.getPipelineUuid(), GONE.getElementId(),
                new ReasonRequest("Retired.")))
                .describedAs("nor a deleted pipeline's")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("has been deleted");
    }

    /// A deleted pipeline has no permissions to check: its learning is read by the VIEW of the Learning Flow
    /// it is listed under, whether or not it ever bound anything, and without that, not at all.
    @Test
    void aDeletedPipelinesLearningIsReadByTheLearningFlowItIsListedUnder() {
        deletedPipelines.deleted(GONE.getPipelineUuid(), 1_000L);
        final SupervisorService reader = resource(grants(Map.of(
                new DocRef(LearningFlowDoc.TYPE, "doc-1"), Set.of(DocumentPermission.VIEW))));
        final SupervisorService another = resource(grants(Map.of(
                new DocRef(LearningFlowDoc.TYPE, "doc-2"), Set.of(DocumentPermission.VIEW))));

        assertThat(reader.fetchGuidance(GONE.getPipelineUuid(), GONE.getElementId())).isEmpty();
        assertThatThrownBy(() -> another.fetchGuidance(GONE.getPipelineUuid(), GONE.getElementId()))
                .describedAs("not by another Learning Flow's")
                .isInstanceOf(PermissionException.class);
    }

    /// A Data Provider who may edit their pipeline acts on its learning without being able to see the
    /// Learning Flow it learns under: tells it something, reads what was said, and reads its settings.
    @Test
    void thePipelinesEditorActsWithoutTheLearningFlow() {
        final SupervisorService provider = resource(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW, DocumentPermission.EDIT))));

        assertThat(provider.addGuidance(OURS.getPipelineUuid(), OURS.getElementId(),
                new GuidanceRequest("Times are local.")))
                .singleElement()
                .satisfies(said -> assertThat(said.getMessage()).isEqualTo("Times are local."));
        assertThat(provider.fetchGuidance(OURS.getPipelineUuid(), OURS.getElementId())).hasSize(1);
        Mockito.when(store.readDocument(new DocRef(LearningFlowDoc.TYPE, "doc-1")))
                .thenReturn(LearningFlowDoc.builder().uuid("doc-1").name("Firewall").build());
        assertThat(provider.fetchSettings(OURS.getPipelineUuid(), OURS.getElementId()).getName())
                .describedAs("the Learning Flow its element names")
                .isEqualTo("Firewall");
        // But not another pipeline's learner, under the same Learning Flow or another
        assertThatThrownBy(() -> provider.fetchGuidance(NEIGHBOUR.getPipelineUuid(), NEIGHBOUR.getElementId()))
                .isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> provider.fetchGuidance(THEIRS.getPipelineUuid(), THEIRS.getElementId()))
                .isInstanceOf(PermissionException.class);
    }

    /// The Learning Flow's permission alone does nothing to a pipeline's learner: the pipeline's owner decides
    /// what its feed is told, approved and relearned with.
    @Test
    void theLearningFlowAloneIsNotEnough() {
        final SupervisorService owner = resource(grants(Map.of(
                new DocRef(LearningFlowDoc.TYPE, "doc-1"),
                Set.of(DocumentPermission.VIEW, DocumentPermission.EDIT))));

        assertThatThrownBy(() -> owner.addGuidance(OURS.getPipelineUuid(), OURS.getElementId(),
                new GuidanceRequest("Planted.")))
                .describedAs("told something")
                .isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> owner.fetchGuidance(OURS.getPipelineUuid(), OURS.getElementId()))
                .describedAs("read")
                .isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> owner.fetchSettings(OURS.getPipelineUuid(), OURS.getElementId()))
                .describedAs("or its settings read from the pipeline's side")
                .isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> owner.fetchPipelineLearners(OURS.getPipelineUuid()))
                .describedAs("nor its pipeline's learners listed")
                .isInstanceOf(PermissionException.class);
        assertThat(guidance.standing(learner(OURS))).isEmpty();
    }

    /// Viewing a pipeline reads its learning; changing it takes editing the pipeline.
    @Test
    void viewingThePipelineReadsAndChangesNothing() {
        final long said = guidance.given(learner(OURS), "doc-1", "Times are local.", "jo");
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("rule-1")
                .pipeline(new DocRef("Pipeline", "fragment-1", "FIREWALL learned"))
                .build());
        final SupervisorService viewer = resource(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW))));

        assertThat(viewer.fetchGuidance(OURS.getPipelineUuid(), OURS.getElementId())).hasSize(1);
        assertThatThrownBy(() -> viewer.addGuidance(OURS.getPipelineUuid(), OURS.getElementId(),
                new GuidanceRequest("And the year.")))
                .describedAs("told nothing")
                .isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> viewer.deleteGuidance(OURS.getPipelineUuid(), OURS.getElementId(), said))
                .describedAs("nothing withdrawn")
                .isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> viewer.giveUp(OURS.getPipelineUuid(), OURS.getElementId(),
                new ReasonRequest("Retired.")))
                .describedAs("not given up")
                .isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> viewer.improve("rule-1", new ImproveRequest(null)))
                .describedAs("its translation not improved")
                .isInstanceOf(PermissionException.class);
        assertThatThrownBy(() -> viewer.retract("rule-1", new ReasonRequest("Wrong.")))
                .describedAs("or retracted")
                .isInstanceOf(PermissionException.class);
        assertThat(guidance.standing(learner(OURS))).hasSize(1);
    }

    /// A binding someone may not read, one whose pipeline has since been deleted, and one that isn't there
    /// all get the same answer, or the answer would reveal which bindings exist.
    @Test
    void aBindingIsNotSaidToExistToThoseWhoMayNotReadIt() {
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("rule-1")
                .pipeline(new DocRef("Pipeline", "fragment-1", "FIREWALL learned"))
                .build());
        learnerBindings.append(learner(GONE), "doc-1", Binding.builder()
                .uuid("rule-gone")
                .pipeline(new DocRef("Pipeline", "fragment-gone", "DOOR-ACCESS learned"))
                .build());
        deletedPipelines.deleted(GONE.getPipelineUuid(), 1_000L);
        final SupervisorService stranger = resource(grants(Map.of()));

        assertThatThrownBy(() -> stranger.retract("rule-1", new ReasonRequest("Wrong.")))
                .isInstanceOf(PermissionException.class)
                .hasMessageContaining("permission to change binding");
        assertThatThrownBy(() -> stranger.retract("rule-gone", new ReasonRequest("Wrong.")))
                .describedAs("not told it was deleted")
                .isInstanceOf(PermissionException.class)
                .hasMessageContaining("permission to change binding");
        assertThatThrownBy(() -> resource.retract("no-such-binding", new ReasonRequest("Wrong.")))
                .isInstanceOf(PermissionException.class)
                .hasMessageContaining("permission to change binding");
    }

    /// Permission to change a learner is its own pipeline's, and several pipelines' learners may run under one
    /// Learning Flow: a person who may edit one pipeline cannot withdraw guidance left for another's learner
    /// by naming its id beside their own learner.
    @Test
    void aHintIsTakenBackOnlyFromTheLearnerItWasSaidTo() {
        final long theirs = guidance.given(learner(NEIGHBOUR), "doc-1", "Said to the neighbour.", "sam");
        final long ours = guidance.given(learner(OURS), "doc-1", "Said to ours.", "jo");
        final SupervisorService provider = resource(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW, DocumentPermission.EDIT))));

        assertThat(provider.deleteGuidance(OURS.getPipelineUuid(), OURS.getElementId(), theirs))
                .describedAs("what was said to their own learner is unchanged")
                .extracting(SupervisorGuidance::getId)
                .containsExactly(ours);
        assertThat(guidance.standing(learner(NEIGHBOUR)))
                .describedAs("and the neighbour's guidance still stands")
                .extracting(Guidance.Given::message)
                .containsExactly("Said to the neighbour.");

        assertThat(provider.deleteGuidance(OURS.getPipelineUuid(), OURS.getElementId(), ours))
                .describedAs("while their own is withdrawn")
                .isEmpty();
    }

    /// A pipeline's own editor lists its learners, under any Learning Flow, by asking for that pipeline alone.
    @Test
    void aPipelinesLearnersAreListedForItsViewer() {
        Mockito.when(store.listDocuments()).thenReturn(Set.of(new DocRef(LearningFlowDoc.TYPE, "doc-1",
                "Firewall")));
        Mockito.when(store.readDocument(new DocRef(LearningFlowDoc.TYPE, "doc-1", "Firewall")))
                .thenReturn(LearningFlowDoc.builder().uuid("doc-1").name("Firewall").build());
        Mockito.when(pipelines.learners(Mockito.anyCollection(), Mockito.anySet(), Mockito.anyCollection(),
                        Mockito.anyBoolean(), Mockito.anyCollection(), Mockito.anyLong(), Mockito.anyInt()))
                .thenReturn(new LearningPipelines.Page(List.of(), 0L));
        final SupervisorService viewer = resource(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW))));

        final List<SupervisorLearner> listed = viewer.fetchPipelineLearners(OURS.getPipelineUuid());

        assertThat(listed).isEmpty();
        // Every Learning Flow is searched, not only those the viewer may see
        Mockito.verify(pipelines).learners(Mockito.argThat(docs -> docs.contains("doc-1")),
                Mockito.anySet(), Mockito.anyCollection(), Mockito.eq(false),
                Mockito.eq(List.of(OURS.getPipelineUuid())), Mockito.eq(0L), Mockito.anyInt());
    }

    /// The lists across Learning Flows show only the learners and attempts of pipelines the person may view,
    /// under the Learning Flows they may view. A deleted pipeline's is read by its Learning Flow's VIEW, which
    /// the lists already require. The pipelines go into the query, so counts and pages are of what they may
    /// read.
    @Test
    void theListsShowOnlyThePipelinesThePersonMayView() {
        final Attempts found = Mockito.mock(Attempts.class);
        Mockito.when(store.listDocuments()).thenReturn(Set.of(new DocRef(LearningFlowDoc.TYPE, "doc-1"),
                new DocRef(LearningFlowDoc.TYPE, "doc-2")));
        Mockito.when(pipelines.pipelines()).thenReturn(Set.of(OURS.getPipelineUuid(),
                NEIGHBOUR.getPipelineUuid(), GONE.getPipelineUuid()));
        Mockito.when(pipelines.learners(Mockito.anyCollection(), Mockito.anySet(), Mockito.anyCollection(),
                        Mockito.anyBoolean(), Mockito.anyCollection(), Mockito.anyLong(), Mockito.anyInt()))
                .thenReturn(new LearningPipelines.Page(List.of(), 0L));
        Mockito.when(found.found(Mockito.any(), Mockito.anyCollection(), Mockito.anyCollection()))
                .thenReturn(new Attempts.Page(List.of(), 0L));
        deletedPipelines.deleted(GONE.getPipelineUuid(), 1_000L);
        final SupervisorService reader = resource(grants(Map.of(
                new DocRef(LearningFlowDoc.TYPE, "doc-1"), Set.of(DocumentPermission.VIEW),
                pipeline(OURS), Set.of(DocumentPermission.VIEW))), found);
        final Set<String> viewable = Set.of(OURS.getPipelineUuid(), GONE.getPipelineUuid());

        reader.findLearners(new LearnerCriteria());
        reader.findAttempts(new AttemptCriteria());

        Mockito.verify(pipelines).learners(Mockito.eq(Set.of("doc-1")), Mockito.anySet(),
                Mockito.anyCollection(), Mockito.anyBoolean(), Mockito.argThat(sameAs(viewable)),
                Mockito.anyLong(), Mockito.anyInt());
        Mockito.verify(found).found(Mockito.any(), Mockito.eq(List.of("doc-1")),
                Mockito.argThat(sameAs(viewable)));
    }

    /// A session is history and keeps its Learning Flow, but acting on it changes its learner, with its
    /// Learning Flow's settings: once the pipeline names another Learning Flow, it is acted on from there.
    @Test
    void anAttemptIsActedOnOnlyWhileItsPipelineRunsUnderItsLearningFlow() {
        // Pipeline 1 now names doc-1; this session was learning for it under doc-2
        final long moved = attempts.opened(new Attempts.Attempt(learner(OURS), "doc-2", "FIREWALL", "Raw Events",
                1L, "node-1", PromotionMode.REVIEW, 0L), 0L).orElseThrow();

        assertThatThrownBy(() -> resource.approve(moved))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no longer runs under its Learning Flow");
        assertThatThrownBy(() -> resource.reject(moved, new ReasonRequest("Wrong.")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> resource.grant(moved, new GrantRequest(1_000L, 1_000L)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> resource.exhaust(moved))
                .isInstanceOf(IllegalStateException.class);
    }

    /// *Finish with Unknowns* writes event-logging's marked `Unknown` event, so a learner whose document
    /// targets another schema is listed as having no fallback, and the client does not offer it.
    @Test
    void aLearnerWhoseDocumentTargetsAnotherSchemaHasNoFallback() {
        final DocRef sightingsRef = new DocRef(XmlSchemaDoc.TYPE, "schema-1", "sightings v2.4");
        final DocRef ours = new DocRef(LearningFlowDoc.TYPE, "doc-1", "ours");
        final DocRef theirs = new DocRef(LearningFlowDoc.TYPE, "doc-2", "theirs");
        Mockito.when(store.listDocuments()).thenReturn(Set.of(ours, theirs));
        Mockito.when(store.readDocument(ours)).thenReturn(LearningFlowDoc.builder().uuid("doc-1").name("ours")
                .targetSchema(sightingsRef).build());
        Mockito.when(store.readDocument(theirs)).thenReturn(LearningFlowDoc.builder().uuid("doc-2")
                .name("theirs").build());
        targetSchemas = new TargetSchemas() {
            @Override
            public Optional<TargetSchema> resolve(final DocRef docRef) {
                return sightingsRef.equals(docRef)
                        ? Optional.of(new TargetSchema(sightingsRef, "sightings v2.4", "urn:sightings:2",
                        "file://sightings-v2.4.xsd", "2.4", "Sightings", null))
                        : Optional.empty();
            }

            @Override
            public Optional<TargetSchema> latestEventLogging() {
                return Optional.empty();
            }
        };
        Mockito.when(pipelines.learners(Mockito.anyCollection(), Mockito.anySet(), Mockito.anyCollection(),
                        Mockito.anyBoolean(), Mockito.eq(List.of(OURS.getPipelineUuid())), Mockito.anyLong(),
                        Mockito.anyInt()))
                .thenReturn(new LearningPipelines.Page(List.of(row(OURS, "doc-1"), row(THEIRS, "doc-2")), 2));
        final SupervisorService viewer = resource(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW))));

        assertThat(viewer.fetchPipelineLearners(OURS.getPipelineUuid()))
                .extracting(learner -> learner.getDoc().getUuid(), SupervisorLearner::isFallbackUnavailable)
                .containsExactly(Tuple.tuple("doc-1", true), Tuple.tuple("doc-2", false));
    }

    /// A learner whose document has reached its spend ceiling is listed with the spend breaker's message, and
    /// one whose document has not is listed with no message. Also checks a pipeline with no time zone of its
    /// own is listed as UTC.
    @Test
    void aLearnerWhoseDocumentHasReachedItsSpendCeilingSaysSo() {
        final DocRef ours = new DocRef(LearningFlowDoc.TYPE, "doc-1", "ours");
        final DocRef theirs = new DocRef(LearningFlowDoc.TYPE, "doc-2", "theirs");
        Mockito.when(store.listDocuments()).thenReturn(Set.of(ours, theirs));
        Mockito.when(store.readDocument(ours)).thenReturn(LearningFlowDoc.builder().uuid("doc-1").name("ours")
                .spendTokensPerHour(1_000L).build());
        Mockito.when(store.readDocument(theirs)).thenReturn(LearningFlowDoc.builder().uuid("doc-2")
                .name("theirs").build());
        spend.record("doc-1", 1_500L, 3, SpendBreaker.WINDOW_MS);
        Mockito.when(pipelines.learners(Mockito.anyCollection(), Mockito.anySet(), Mockito.anyCollection(),
                        Mockito.anyBoolean(), Mockito.eq(List.of(OURS.getPipelineUuid())), Mockito.anyLong(),
                        Mockito.anyInt()))
                .thenReturn(new LearningPipelines.Page(List.of(row(OURS, "doc-1"), row(THEIRS, "doc-2")), 2));
        final SupervisorService viewer = resource(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW))));

        final List<SupervisorLearner> listed = viewer.fetchPipelineLearners(OURS.getPipelineUuid());

        assertThat(listed.get(0).getSpendPaused()).startsWith("This Learning Flow spent 1500 token(s)");
        assertThat(listed.get(1).getSpendPaused()).isNull();
        assertThat(listed.get(0).getTimeZone()).describedAs("a pipeline setting no zone reads UTC").isEqualTo("UTC");
        assertThat(listed.get(0).getTimeZoneSource()).isEqualTo(TimeZoneSource.DEFAULT);
    }

    /// A turn's prompt is rebuilt on request from the recorded templates and the stream it learned from. The
    /// prompt contains the stream's own text, so it is refused to someone without permission to view data. If
    /// the stream has since been deleted the prompt cannot be rebuilt, and the service says so rather than
    /// guessing at it.
    @Test
    void aPromptIsRefusedWithoutViewDataOrWithoutItsStream() {
        final long id = attemptWithATurn();
        final SecurityContext noData = Mockito.mock(SecurityContext.class);
        Mockito.when(noData.hasDocumentPermission(Mockito.any(), Mockito.any())).thenReturn(true);
        Mockito.when(noData.hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)).thenReturn(false);

        assertThat(resource(() -> noData).fetchPrompt(id, 1).getRefusal())
                .contains("only to someone who may view data");
        assertThat(resource.fetchPrompt(id, 1).getRefusal())
                .describedAs("the stream it learned from is gone")
                .contains("has been deleted");
        assertThatThrownBy(() -> resource.fetchPrompt(id, 9)).isInstanceOf(IllegalArgumentException.class);
    }

    /// A person deciding whether to approve a draft is told what it is made of, so that they can open and
    /// step through it. Anyone who may view the pipeline may be told, as they may already read the session.
    @Test
    void aDraftIsDescribedToThePipelinesViewer() {
        final DocRef fragment = new DocRef(PipelineDoc.TYPE, "fragment-2", "FIREWALL learned 2");
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("draft-1")
                .pipeline(fragment)
                .draft(true)
                .build());
        final long id = attemptWithATurn();
        attempts.closed(id, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-1", 0.9, 0L);
        final DraftSummary described = new DraftSummary(fragment,
                List.of(new DocRef("XSLT", "xslt-1", "FIREWALL learned 2-XSLTFilter")), true);
        Mockito.when(fragmentParts.describe(fragment)).thenReturn(described);
        final SupervisorService viewer = resource(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW))));

        assertThat(viewer.fetchDraft(id)).isEqualTo(described);
        assertThatThrownBy(() -> resource(grants(Map.of())).fetchDraft(id))
                .describedAs("not to a stranger")
                .isInstanceOf(PermissionException.class);
    }

    /// A session that wrote no translation, or whose draft has since been rejected, has nothing to open.
    @Test
    void aSessionWithNoTranslationLeftIsDescribedAsGone() {
        // A learner has one open session at a time, so each is closed before the next is opened
        final long rejected = attemptWithATurn();
        attempts.closed(rejected, AttemptStatus.REJECTED, "Rejected", "draft-gone", 0.9, 0L);
        final long none = attemptWithATurn();
        attempts.closed(none, AttemptStatus.ABANDONED, "Gave up", null, null, 0L);

        assertThat(resource.fetchDraft(none)).isEqualTo(DraftSummary.gone());
        assertThat(resource.fetchDraft(rejected)).isEqualTo(DraftSummary.gone());
        Mockito.verifyNoInteractions(fragmentParts);
    }

    /// What the checks said when a translation was learned is kept with its session, so it is read back as
    /// it was, with nothing judged again: for a draft, and for a translation improved from the records it was
    /// accepted on, which has no stream to judge it over again.
    @Test
    void whatTheChecksSaidWhenItWasLearnedIsReadBackWithoutJudgingAgain() {
        final long drafted = attemptWithATurn();
        attempts.closed(drafted, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-1", 0.9, 0L);
        final List<CheckFinding> said = List.of(
                new CheckFinding(Check.TIMES, CheckState.ADVICE, false, List.of("Record 3 is dated 1970"), 0),
                new CheckFinding(Check.COMPLETENESS, CheckState.GATE, true, List.of("2 records skipped"), 0));
        attempts.judged(drafted, List.of(), said);
        // An improvement learns from no stream, so it has no feed of its own: its binding's records are kept on
        // the feed it is read under
        final long improved = attempts.opened(new Attempts.Attempt(learner(OURS), "doc-1", null, null, null,
                "node-1", PromotionMode.REVIEW, Long.MAX_VALUE, null, "serving-1"), 0L).orElseThrow();
        regressionSet.accept("doc-1", "serving-1", "F", "T", List.of(new Accepted("<records/>", "a,b", "", "",
                "<Events/>", Kind.TRANSLATION, 1.0, null, 0L, null)), 10);
        attempts.closed(improved, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-2", 0.9, 0L);
        attempts.judged(improved, List.of(), said);

        assertThat(resource.fetchFindings(drafted)).isEqualTo(DraftFindings.asLearned(said));
        assertThat(resource.fetchFindings(improved).getChecks())
                .describedAs("an improvement has findings, though it has no stream to judge again")
                .isEqualTo(said);
        assertThat(resource.fetchFindings(drafted).isJudgedAgain()).isFalse();
        Mockito.verifyNoInteractions(stageFactory, streamHeld);
    }

    /// What the checks said quotes the stream, so it is refused without permission to view data, and a run
    /// that was never judged says that nothing was kept.
    @Test
    void whatTheChecksSaidIsRefusedWithTheReason() {
        final long drafted = attemptWithATurn();
        attempts.closed(drafted, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-1", 0.9, 0L);
        attempts.judged(drafted, List.of(), List.of(
                new CheckFinding(Check.TIMES, CheckState.ADVICE, false, List.of("Record 3 is dated 1970"), 0)));
        final long none = attemptWithATurn();
        attempts.closed(none, AttemptStatus.ABANDONED, "Gave up", null, null, 0L);
        final SecurityContext noData = Mockito.mock(SecurityContext.class);
        Mockito.when(noData.hasDocumentPermission(Mockito.any(), Mockito.any())).thenReturn(true);
        Mockito.when(noData.hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)).thenReturn(false);

        assertThat(resource(() -> noData).fetchFindings(drafted).getRefusal())
                .contains("only to someone who may view data");
        assertThat(resource.fetchFindings(none).getRefusal()).contains("it was not judged");
        assertThatThrownBy(() -> resource(grants(Map.of())).fetchFindings(drafted))
                .describedAs("not to a stranger")
                .isInstanceOf(PermissionException.class);
    }

    /// What the checks said quotes the stream, so it needs what reading the stream needs: VIEW on its feed,
    /// besides VIEW on the pipeline and permission to view data.
    @Test
    void whatTheChecksSaidIsShownOnlyToSomeoneWhoMayViewTheFeed() {
        final long drafted = attemptWithATurn();
        attempts.closed(drafted, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-1", 0.9, 0L);
        final List<CheckFinding> said = List.of(
                new CheckFinding(Check.TIMES, CheckState.ADVICE, false, List.of("Record 3 is dated 1970"), 0));
        attempts.judged(drafted, List.of(), said);
        final Supplier<SecurityContext> pipelineOnly = withViewData(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW))));
        final Supplier<SecurityContext> pipelineAndFeed = withViewData(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW),
                feed("F"), Set.of(DocumentPermission.VIEW))));

        assertThat(resource(pipelineOnly).fetchFindings(drafted).getRefusal())
                .isEqualTo(SupervisorService.FINDINGS_NEED_THE_FEED);
        assertThat(resource(pipelineAndFeed).fetchFindings(drafted)).isEqualTo(DraftFindings.asLearned(said));
    }

    /// An improvement has no feed of its own, so the feed it is read under is the one its binding's records
    /// are kept on, and someone who may not view that feed is refused.
    @Test
    void anImprovementsFindingsAreShownOnlyToSomeoneWhoMayViewTheFeedItsRecordsAreKeptOn() {
        final long improved = attempts.opened(new Attempts.Attempt(learner(OURS), "doc-1", null, null, null,
                "node-1", PromotionMode.REVIEW, Long.MAX_VALUE, null, "serving-1"), 0L).orElseThrow();
        attempts.closed(improved, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-2", 0.9, 0L);
        final List<CheckFinding> said = List.of(
                new CheckFinding(Check.TIMES, CheckState.ADVICE, false, List.of("Record 3 is dated 1970"), 0));
        attempts.judged(improved, List.of(), said);
        regressionSet.accept("doc-1", "serving-1", "CORPUS", "T", List.of(new Accepted("<records/>", "a,b", "",
                "", "<Events/>", Kind.TRANSLATION, 1.0, null, 0L, null)), 10);
        final Supplier<SecurityContext> pipelineOnly = withViewData(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW))));
        final Supplier<SecurityContext> pipelineAndFeed = withViewData(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW),
                feed("CORPUS"), Set.of(DocumentPermission.VIEW))));

        assertThat(resource(pipelineOnly).fetchFindings(improved).getRefusal())
                .isEqualTo(SupervisorService.FINDINGS_NEED_THE_FEED);
        assertThat(resource(pipelineAndFeed).fetchFindings(improved).getChecks()).isEqualTo(said);
    }

    /// An improvement's records can come from more than one feed, since a pipeline may serve several, so its
    /// findings are shown only to someone who may view every one of them.
    @Test
    void anImprovementsFindingsNeedEveryFeedItsRecordsCameFrom() {
        final long improved = attempts.opened(new Attempts.Attempt(learner(OURS), "doc-1", null, null, null,
                "node-1", PromotionMode.REVIEW, Long.MAX_VALUE, null, "serving-1"), 0L).orElseThrow();
        attempts.closed(improved, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-2", 0.9, 0L);
        final List<CheckFinding> said = List.of(
                new CheckFinding(Check.TIMES, CheckState.ADVICE, false, List.of("Record 3 is dated 1970"), 0));
        attempts.judged(improved, List.of(), said);
        regressionSet.accept("doc-1", "serving-1", "EAST", "T", List.of(new Accepted("<records/>", "a,b", "", "",
                "<Events/>", Kind.TRANSLATION, 1.0, null, 0L, null)), 10);
        regressionSet.accept("doc-1", "serving-1", "WEST", "T", List.of(new Accepted("<records/>", "c,d", "", "",
                "<Events/>", Kind.TRANSLATION, 1.0, null, 0L, null)), 10);
        final Supplier<SecurityContext> newestOnly = withViewData(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW),
                feed("WEST"), Set.of(DocumentPermission.VIEW))));
        final Supplier<SecurityContext> both = withViewData(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW),
                feed("EAST"), Set.of(DocumentPermission.VIEW),
                feed("WEST"), Set.of(DocumentPermission.VIEW))));

        assertThat(resource(newestOnly).fetchFindings(improved).getRefusal())
                .describedAs("the newest records' feed alone is not enough")
                .isEqualTo(SupervisorService.FINDINGS_NEED_THE_FEED);
        assertThat(resource(both).fetchFindings(improved).getChecks()).isEqualTo(said);
    }

    /// A review's answer is the reviewing model's, so it is not changed by hand: a person who could change it
    /// could pass a candidate the reviewer failed.
    @Test
    void aReviewsAnswerIsNotChangedByHand() {
        final long reviewed = attemptWithATurn();
        attempts.turn(reviewed, new Attempts.Turn(2, null, 1, QuestionKind.REVIEW,
                "Review: candidate 1 of the session", "{\"verdict\": \"fail\"}", "model",
                StepOutcome.REVIEW_FAILED, null, List.of()));
        final AmendTurnRequest passIt = new AmendTurnRequest("{\"verdict\": \"pass\"}");

        assertThatThrownBy(() -> resource.amendTurn(reviewed, 2, passIt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(SupervisorService.REVIEW_NOT_AMENDED);
        Mockito.verifyNoInteractions(stageFactory);
    }

    /// The reviewing model's reply quotes the records, so a session's review turn shows it only to someone
    /// who may read what the checks found. Every other turn's answer is shown as it was.
    @Test
    void aReviewsReplyIsShownOnlyToSomeoneWhoMayReadWhatTheChecksFound() {
        final long reviewed = attemptWithATurn();
        final String reply = "{\"verdict\": \"fail\", \"summary\": \"Record 2 holds password=hunter2\"}";
        attempts.turn(reviewed, new Attempts.Turn(2, null, 1, QuestionKind.REVIEW,
                "Review: candidate 1 of the session", reply, "model", StepOutcome.REVIEW_FAILED, null, List.of()));
        final Supplier<SecurityContext> pipelineOnly = withViewData(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW))));
        final SecurityContext noData = Mockito.mock(SecurityContext.class);
        Mockito.when(noData.hasDocumentPermission(Mockito.any(), Mockito.any())).thenReturn(true);
        Mockito.when(noData.hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)).thenReturn(false);
        final Supplier<SecurityContext> pipelineAndFeed = withViewData(grants(Map.of(
                pipeline(OURS), Set.of(DocumentPermission.VIEW),
                feed("F"), Set.of(DocumentPermission.VIEW))));

        assertThat(resource(pipelineOnly).fetchAttempt(reviewed).getTurns())
                .extracting(SupervisorTurn::getAnswer)
                .containsExactly("DSParser -> XSLTFilter", SupervisorService.REVIEW_ANSWER_WITHHELD);
        assertThat(resource(() -> noData).fetchAttempt(reviewed).getTurns())
                .extracting(SupervisorTurn::getAnswer)
                .containsExactly("DSParser -> XSLTFilter", SupervisorService.REVIEW_ANSWER_WITHHELD);
        assertThat(resource(pipelineAndFeed).fetchAttempt(reviewed).getTurns())
                .extracting(SupervisorTurn::getAnswer)
                .containsExactly("DSParser -> XSLTFilter", reply);
    }

    /// Judging again quotes the stream, so it is refused without permission to view data, as a session's
    /// prompt is, and refused with the reason where there is nothing to judge or nothing to judge it over.
    /// None of these judges anything.
    @Test
    void judgingAgainIsRefusedWithTheReason() {
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("draft-1")
                .pipeline(new DocRef(PipelineDoc.TYPE, "fragment-2", "FIREWALL learned 2"))
                .draft(true)
                .build());
        final long drafted = attemptWithATurn();
        attempts.closed(drafted, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-1", 0.9, 0L);
        final long none = attemptWithATurn();
        attempts.closed(none, AttemptStatus.ABANDONED, "Gave up", null, null, 0L);
        final SecurityContext noData = Mockito.mock(SecurityContext.class);
        Mockito.when(noData.hasDocumentPermission(Mockito.any(), Mockito.any())).thenReturn(true);
        Mockito.when(noData.hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)).thenReturn(false);

        assertThat(resource(() -> noData).fetchFindingsJudgedAgain(drafted).getRefusal())
                .contains("only to someone who may view data");
        assertThat(resource.fetchFindingsJudgedAgain(none).getRefusal())
                .contains("no translation left to judge");
        assertThat(resource.fetchFindingsJudgedAgain(drafted).getRefusal())
                .describedAs("the stream it learned from is gone")
                .contains("has been deleted");
        assertThatThrownBy(() -> resource(grants(Map.of())).fetchFindingsJudgedAgain(drafted))
                .describedAs("not to a stranger")
                .isInstanceOf(PermissionException.class);
        Mockito.verifyNoInteractions(streamHeld);
    }

    /// A model's review is not asked again when a draft is judged again: what it said when the draft was
    /// learned is kept beside what today's checks find.
    @Test
    void judgingAgainKeepsTheStoredReviewBesideTodaysChecks() {
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("draft-1")
                .pipeline(new DocRef(PipelineDoc.TYPE, "fragment-2", "FIREWALL learned 2"))
                .draft(true)
                .build());
        final long drafted = attemptWithATurn();
        attempts.closed(drafted, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-1", 0.9, 0L);
        final CheckFinding reviewed = new CheckFinding(Check.MODEL_REVIEW, CheckState.ADVICE, true,
                List.of("Reads well."), 0);
        attempts.judged(drafted, List.of(), List.of(
                new CheckFinding(Check.TIMES, CheckState.ADVICE, false, List.of("Record 3 is dated 1970"), 0),
                reviewed));
        Mockito.when(inputs.byId(1L)).thenReturn(Optional.of(new Input(1L, "F", "T", Map.of(), "text", null)));
        Mockito.when(store.readDocument(new DocRef(LearningFlowDoc.TYPE, "doc-1")))
                .thenReturn(LearningFlowDoc.builder().uuid("doc-1").build());
        final Stage stage = Mockito.mock(Stage.class);
        Mockito.when(stageFactory.create()).thenReturn(stage);
        // Today the times advice is met and says nothing
        Mockito.when(stage.rejudge(Mockito.any(), Mockito.any(), Mockito.any())).thenReturn(List.of(Verdict.of(
                List.of(new Judgement(CheckSetting.of(Check.TIMES, CheckState.ADVICE),
                        new Score(Check.TIMES, 1.0, List.of(new StoredError(Severity.INFO, null, null,
                                "All times are plausible.")), Set.of()))))));

        final DraftFindings found = resource.fetchFindingsJudgedAgain(drafted);

        assertThat(found.isJudgedAgain()).isTrue();
        assertThat(found.getChecks()).extracting(CheckFinding::getCheck)
                .containsExactly(Check.TIMES, Check.MODEL_REVIEW);
        assertThat(found.getChecks().get(1)).isEqualTo(reviewed);
    }

    /// Judging again is offered for the translation a run put to use as well as for a draft. It is judged
    /// only while nothing later has replaced it, or a later run's translation would be passed off as this
    /// run's.
    @Test
    void judgingAgainIsForATranslationInUseUntilItIsReplaced() {
        // Put to use long before the run's record was last touched
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("serving-1")
                .pipeline(new DocRef(PipelineDoc.TYPE, "fragment-1", "FIREWALL learned"))
                .draft(false)
                .promotedTimeMs(0L)
                .build());
        final long putToUse = attemptWithATurn();
        attempts.closed(putToUse, AttemptStatus.PROMOTED, "Promoted", "serving-1", 0.9, 0L);
        // Approved over the translation in use, which copies the draft into it and removes the draft's binding
        final long approved = attemptWithATurn();
        attempts.closed(approved, AttemptStatus.PROMOTED, "Approved", "draft-gone", 0.9, 0L);
        final long retracted = attemptWithATurn();
        attempts.closed(retracted, AttemptStatus.RETRACTED, "Retracted", "serving-1", 0.9, 0L);

        // Each reaches the stream, which no test makes readable, so it is refused for that instead
        assertThat(resource.fetchFindingsJudgedAgain(putToUse).getRefusal()).contains("has been deleted");
        assertThat(resource.fetchFindingsJudgedAgain(approved).getRefusal())
                .describedAs("the translation in use is what it was approved into")
                .contains("has been deleted");
        assertThat(resource.fetchFindingsJudgedAgain(retracted).getRefusal()).contains("no translation left to judge");

        // A later run puts another translation to use in the same binding
        learnerBindings.replace(learner(OURS), "doc-1", Binding.builder()
                .uuid("serving-1")
                .pipeline(new DocRef(PipelineDoc.TYPE, "fragment-1", "FIREWALL learned"))
                .draft(false)
                .promotedTimeMs(Long.MAX_VALUE)
                .build());

        assertThat(resource.fetchFindingsJudgedAgain(putToUse).getRefusal()).contains("a later run has replaced it");
        assertThat(resource.fetchFindingsJudgedAgain(approved).getRefusal()).contains("a later run has replaced it");
    }

    /// Sending a draft back keeps the person's notes as guidance, but only once the draft has been sent back:
    /// a refusal leaves no note behind that nobody meant to give.
    @Test
    void aDraftIsSentBackWithItsNotesKeptAsGuidance() {
        final Promotion promotion = Mockito.mock(Promotion.class);
        Mockito.when(stageFactory.promotion()).thenReturn(promotion);
        Mockito.when(store.readDocument(new DocRef(LearningFlowDoc.TYPE, "doc-1")))
                .thenReturn(LearningFlowDoc.builder().uuid("doc-1").name("Firewall").build());
        final long drafted = attemptWithATurn();
        attempts.closed(drafted, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-1", 0.9, 0L);

        resource.sendBack(drafted, new ReasonRequest("The third field is the user's ID."));
        resource.sendBack(drafted, new ReasonRequest(" "));
        resource.sendBack(drafted, null);

        Mockito.verify(promotion, Mockito.times(3)).sendBack(Mockito.any(), Mockito.eq("draft-1"), Mockito.any());
        assertThat(guidance.standing(learner(OURS))).extracting(Guidance.Given::message)
                .describedAs("empty notes are not kept")
                .containsExactly("The third field is the user's ID.");

        Mockito.doThrow(new IllegalStateException("Nothing awaits review")).when(promotion)
                .sendBack(Mockito.any(), Mockito.any(), Mockito.any());
        assertThatThrownBy(() -> resource.sendBack(drafted, new ReasonRequest("Another note.")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(guidance.standing(learner(OURS))).hasSize(1);
        assertThatThrownBy(() -> resource(grants(Map.of(pipeline(OURS), Set.of(DocumentPermission.VIEW))))
                .sendBack(drafted, new ReasonRequest("A note.")))
                .describedAs("not by someone who may only view the pipeline")
                .isInstanceOf(PermissionException.class);
    }

    /// Approving, retracting or giving up changes what serves a pipeline, so an auditor must see which it was,
    /// not an "Uncategorised remote API call".
    /// A translation's records quote the stream, so they are refused without permission to view data, as a
    /// session's prompt is; and a learner with nothing learned has nothing to show. Neither replays anything.
    @Test
    void recordsAreRefusedWithTheReason() {
        final SecurityContext noData = Mockito.mock(SecurityContext.class);
        Mockito.when(noData.hasDocumentPermission(Mockito.any(), Mockito.any())).thenReturn(true);
        Mockito.when(noData.hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)).thenReturn(false);

        assertThat(resource(() -> noData).reviewRecords("pipeline-1", "learningFlow", null).getRefusal())
                .contains("only to someone who may view data");
        assertThat(resource.reviewRecords("pipeline-1", "learningFlow", null).getRefusal())
                .contains("no translation to review yet");
        assertThatThrownBy(() -> resource(grants(Map.of())).reviewRecords("pipeline-1", "learningFlow", null))
                .describedAs("and nothing at all to a stranger")
                .isInstanceOf(PermissionException.class);
        Mockito.verifyNoInteractions(stageFactory);
    }

    /// A revision is refused before anything is asked of the stage when the person may not change the
    /// pipeline or see its data, when it names too many records or nothing at all, or when the translation it
    /// names has changed since the person looked.
    @Test
    void aRevisionIsRefusedWithTheReason() {
        final ReviseRequest marked = new ReviseRequest("draft-1", 1L, List.of(7), null);

        assertThatThrownBy(() -> resource(grants(Map.of(pipeline(OURS), Set.of(DocumentPermission.VIEW))))
                .revise("pipeline-1", "learningFlow", marked))
                .describedAs("it spends the model's tokens and may rebind the learner, so it needs EDIT")
                .isInstanceOf(PermissionException.class);
        final SecurityContext noData = Mockito.mock(SecurityContext.class);
        Mockito.when(noData.hasDocumentPermission(Mockito.any(), Mockito.any())).thenReturn(true);
        Mockito.when(noData.hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)).thenReturn(false);
        assertThatThrownBy(() -> resource(() -> noData).revise("pipeline-1", "learningFlow", marked))
                .describedAs("the records are the stream's own text, put to the model")
                .isInstanceOf(PermissionException.class)
                .hasMessageContaining("view data");
        assertThatThrownBy(() -> resource.revise("pipeline-1", "learningFlow",
                new ReviseRequest("draft-1", 1L, IntStream.rangeClosed(1, ReviseRequest.MOST_RECORDS + 1)
                        .boxed()
                        .toList(), null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most " + ReviseRequest.MOST_RECORDS);
        assertThatThrownBy(() -> resource.revise("pipeline-1", "learningFlow",
                new ReviseRequest("draft-1", 1L, List.of(), "  ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Mark at least one record");
        assertThatThrownBy(() -> resource.revise("pipeline-1", "learningFlow",
                new ReviseRequest(null, 1L, List.of(7), null)))
                .describedAs("the translation reviewed is named, never assumed")
                .isInstanceOf(IllegalArgumentException.class);
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("serving-1")
                .pipeline(new DocRef(PipelineDoc.TYPE, "fragment-1", "FIREWALL learned 1"))
                .build());
        assertThat(resource.revise("pipeline-1", "learningFlow", marked).getSaid())
                .describedAs("a draft approved since the person looked")
                .contains("has since been approved, replaced or removed");
        Mockito.verifyNoInteractions(stageFactory);
    }

    /// The draft awaiting review is offered first, then the translation in use, and each is offered over the
    /// stream it learned from and the streams it bears on: those waiting for a draft, or those a translation
    /// in use has translated. No other stream may be asked for, since only those are the learner's.
    @Test
    void theDraftIsOfferedFirstOverTheStreamsItBearsOn() {
        final DocRef fragment = new DocRef(PipelineDoc.TYPE, "fragment-1", "FIREWALL learned 1");
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("serving-1")
                .pipeline(fragment)
                .build());
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("draft-1")
                .pipeline(new DocRef(PipelineDoc.TYPE, "fragment-2", "FIREWALL learned 2"))
                .draft(true)
                .build());
        final long drafted = attemptWithATurn();
        attempts.closed(drafted, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-1", 0.9, 0L);
        Mockito.when(store.listDocuments()).thenReturn(Set.of(new DocRef(LearningFlowDoc.TYPE, "doc-1")));
        Mockito.when(inputs.byId(1L)).thenReturn(Optional.of(new Input(1L, "F", "T", Map.of(), "text", null)));
        deferrals.deferred(learner(OURS), "doc-1", 7L, "F", "T", null, "Waiting for review", 0);
        outputs.emitted(5L, "pipeline-1", new Produced("doc-1", "serving-1", fragment, null, 1.0));
        outputs.emitted(6L, "pipeline-1", new Produced("doc-1", "serving-1", fragment, null, 1.0));

        final RecordReviewPage draft = resource.reviewRecords("pipeline-1", "learningFlow",
                new RecordReviewRequest(null, 99L, null, null, null, null));

        assertThat(draft.getTranslations())
                .containsExactly(new ReviewTranslation("draft-1", true, drafted),
                        new ReviewTranslation("serving-1", false, null));
        assertThat(draft.getBindingUuid()).isEqualTo("draft-1");
        assertThat(draft.getStreams())
                .containsExactly(new ReviewStream(1L, ReviewStreamRole.LEARNED_FROM),
                        new ReviewStream(7L, ReviewStreamRole.WAITING));
        assertThat(draft.getRefusal()).contains("Stream 99 isn't one this translation");

        final RecordReviewPage inUse = resource.reviewRecords("pipeline-1", "learningFlow",
                new RecordReviewRequest("serving-1", 99L, null, null, null, null));
        assertThat(inUse.getStreams())
                .describedAs("newest first")
                .containsExactly(new ReviewStream(6L, ReviewStreamRole.TRANSLATED),
                        new ReviewStream(5L, ReviewStreamRole.TRANSLATED));

        assertThat(resource.reviewRecords("pipeline-1", "learningFlow",
                new RecordReviewRequest("approved-meanwhile", null, null, null, null, null)).getRefusal())
                .contains("has since been approved, replaced or removed");
        Mockito.verifyNoInteractions(stageFactory);
    }

    /// The Review tab lists what the translation learned, one row per mapping, riskiest first, and pages
    /// through the records of the mapping asked for; or of the first listed, where that one isn't listed.
    @Test
    void theRecordsShownAreThoseOfTheMappingAskedFor() {
        learnerBindings.append(learner(OURS), "doc-1", Binding.builder()
                .uuid("draft-1")
                .pipeline(new DocRef(PipelineDoc.TYPE, "fragment-2", "FIREWALL learned 2"))
                .draft(true)
                .build());
        final long drafted = attemptWithATurn();
        attempts.closed(drafted, AttemptStatus.AWAITING_REVIEW, "Ready for review", "draft-1", 0.9, 0L);
        Mockito.when(inputs.byId(1L)).thenReturn(Optional.of(new Input(1L, "F", "T", Map.of(), "text", null)));
        Mockito.when(store.readDocument(new DocRef(LearningFlowDoc.TYPE, "doc-1")))
                .thenReturn(LearningFlowDoc.builder().uuid("doc-1").build());
        final Stage stage = Mockito.mock(Stage.class);
        Mockito.when(stageFactory.create()).thenReturn(stage);
        Mockito.when(store.listDocuments()).thenReturn(Set.of(new DocRef(LearningFlowDoc.TYPE, "doc-1")));
        Mockito.when(stage.review(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyBoolean()))
                .thenReturn(new Stage.Review(List.of(
                        logon(1, "Logon", true),
                        logon(2, "Logon", true),
                        logon(3, "Logoff", false),
                        logon(4, "Logon", false)), true, null));

        final RecordReviewPage first = resource.reviewRecords("pipeline-1", "learningFlow",
                new RecordReviewRequest(null, null, null, null, null, new PageRequest(0, 1)));

        assertThat(first.getRefusal()).isNull();
        assertThat(first.getMappings()).extracting(ReviewedMapping::getSchemaAction)
                .describedAs("the logoff the AI never saw first")
                .containsExactly("Authenticate / Logoff", "Authenticate / Logon");
        assertThat(first.getMappingKey()).isEqualTo(first.getMappings().get(0).getKey());
        assertThat(first.getRecords()).extracting(ReviewedRecord::getNumber).containsExactly(3);
        assertThat(first.getShown()).isEqualTo(1);
        assertThat(first.getTotal()).isEqualTo(4);

        final String logons = first.getMappings().get(1).getKey();
        final RecordReviewPage second = resource.reviewRecords("pipeline-1", "learningFlow",
                new RecordReviewRequest("draft-1", 1L, null, null, logons, new PageRequest(1, 1)));
        assertThat(second.getMappingKey()).isEqualTo(logons);
        assertThat(second.getRecords()).extracting(ReviewedRecord::getNumber).containsExactly(2);
        assertThat(second.getOffset()).isEqualTo(1);
        assertThat(second.getShown()).isEqualTo(3);

        final RecordReviewPage filtered = resource.reviewRecords("pipeline-1", "learningFlow",
                new RecordReviewRequest("draft-1", 1L, "action:logon", null, first.getMappingKey(), null));
        assertThat(filtered.getMappings()).extracting(ReviewedMapping::getKey).containsExactly(logons);
        assertThat(filtered.getMappingKey())
                .describedAs("the mapping asked for is filtered out, so the first listed is shown")
                .isEqualTo(logons);

        final RecordReviewPage none = resource.reviewRecords("pipeline-1", "learningFlow",
                new RecordReviewRequest("draft-1", 1L, "action:print", null, null, null));
        assertThat(none.getMappings()).isEmpty();
        assertThat(none.getMappingKey()).isNull();
        assertThat(none.getRecords()).isEmpty();
        assertThat(none.getTotal())
                .describedAs("the records read are still counted")
                .isEqualTo(4);
    }

    @Test
    void everyCallIsAuditedAsWhatItDoes() {
        ResourceAuditing.assertEveryCallIsAudited(SupervisorResource.class, SupervisorResourceImpl.class);
    }

    // A record that became one Authenticate event with the action given
    private static ReviewedRecord logon(final int number, final String action, final boolean seen) {
        return new ReviewedRecord(number, "line " + number, true, "<Events xmlns=\"event-logging:3\"><Event>"
                + "<EventDetail><TypeId>logon</TypeId><Authenticate><Action>" + action + "</Action></Authenticate>"
                + "</EventDetail></Event></Events>", RecordOutcome.EVENT, 1, null, null, List.of(), seen);
    }

    // Opens an attempt for our learner, on stream 1, with one answered turn
    private static PipelineScopeRunnable pipelineScope() {
        final PipelineScopeRunnable scope = Mockito.mock(PipelineScopeRunnable.class);
        Mockito.when(scope.scopeResult(Mockito.any())).thenAnswer(invocation ->
                invocation.<Supplier<?>>getArgument(0).get());
        return scope;
    }

    private long attemptWithATurn() {
        final long id = attempts.opened(new Attempts.Attempt(learner(OURS), "doc-1", "F", "T", 1L, "node-1",
                PromotionMode.AUTOMATIC, Long.MAX_VALUE), 0L).orElseThrow();
        attempts.turn(id, new Attempts.Turn(1, "chain", 1, QuestionKind.CHAIN, "Chain: choose",
                "DSParser -> XSLTFilter", "model", StepOutcome.PASSED, null, List.of()));
        return id;
    }

    private static SupervisorLearner row(final LearnerRef learner, final String docUuid) {
        return new SupervisorLearner(learner, new DocRef("Pipeline", learner.getPipelineUuid()),
                new DocRef(LearningFlowDoc.TYPE, docUuid), LearnerState.LEARNING, null, null, null, null,
                null, 0, 0, null, false, null, 0, false, false);
    }

    private SupervisorService resource(final Supplier<SecurityContext> securityContext) {
        return resource(securityContext, attempts);
    }

    private SupervisorService resource(final Supplier<SecurityContext> securityContext,
                                       final Attempts attemptsUsed) {
        final LearnerDocuments documents = Mockito.mock(LearnerDocuments.class);
        Mockito.when(documents.documentOf(learner(OURS))).thenReturn(Optional.of("doc-1"));
        Mockito.when(documents.documentOf(learner(THEIRS))).thenReturn(Optional.of("doc-2"));
        Mockito.when(documents.documentOf(learner(NEIGHBOUR))).thenReturn(Optional.of("doc-1"));
        Mockito.when(documents.documentOf(learner(UNNAMED))).thenReturn(Optional.empty());
        // A deleted pipeline names no Learning Flow, so the learning pipelines list says which it is read under
        Mockito.when(documents.documentOf(learner(GONE))).thenReturn(Optional.empty());
        Mockito.when(pipelines.documentOf(learner(GONE))).thenReturn(Optional.of("doc-1"));
        final DocFinder docFinder = Mockito.mock(DocFinder.class);
        Mockito.when(docFinder.decorate(Mockito.any())).thenAnswer(invocation -> invocation.getArgument(0));
        // Every feed a session names exists, as a document of its own name
        Mockito.when(docFinder.findByName(Mockito.eq(FeedDoc.TYPE), Mockito.anyString())).thenAnswer(invocation ->
                List.of(feed(invocation.getArgument(1))));
        Mockito.when(stageFactory.breaker()).thenAnswer(invocation -> new SpendBreaker(spend, 0L, 0));
        return new SupervisorService(
                () -> attemptsUsed,
                () -> store,
                () -> stageFactory,
                () -> pipelineScope,
                securityContext::get,
                () -> guidance,
                () -> deferrals,
                new LearnerAccess(securityContext::get, () -> deletedPipelines, () -> documents, () -> pipelines),
                () -> deletedPipelines,
                () -> learnerBindings,
                () -> pipelines,
                () -> docFinder,
                () -> targetSchemas,
                () -> new PipelineZones(documents),
                () -> inputs,
                () -> fragmentParts,
                () -> streamHeld,
                () -> outputs,
                () -> regressionSet);
    }

    // A user with these permissions on these documents (matched by type and UUID), and none on any other
    private static Supplier<SecurityContext> grants(final Map<DocRef, Set<DocumentPermission>> granted) {
        final SecurityContext context = Mockito.mock(SecurityContext.class);
        Mockito.when(context.getUserIdentityForAudit()).thenReturn("jo");
        Mockito.when(context.hasDocumentPermission(Mockito.any(), Mockito.any())).thenAnswer(invocation -> {
            final DocRef asked = invocation.getArgument(0);
            final DocumentPermission permission = invocation.getArgument(1);
            return granted.entrySet().stream()
                    .anyMatch(entry -> entry.getKey().getType().equals(asked.getType())
                                       && entry.getKey().getUuid().equals(asked.getUuid())
                                       && entry.getValue().contains(permission));
        });
        return () -> context;
    }

    // The same user, who may also view data
    private static Supplier<SecurityContext> withViewData(final Supplier<SecurityContext> user) {
        final SecurityContext context = user.get();
        Mockito.when(context.hasAppPermission(AppPermission.VIEW_DATA_PERMISSION)).thenReturn(true);
        return () -> context;
    }

    // Matches a collection holding exactly these, in any order
    private static ArgumentMatcher<Collection<String>> sameAs(final Set<String> expected) {
        return actual -> actual != null
                         && actual.size() == expected.size()
                         && Set.copyOf(actual).equals(expected);
    }

    private static DocRef feed(final String name) {
        return new DocRef(FeedDoc.TYPE, "feed-" + name, name);
    }

    private static DocRef pipeline(final LearnerRef ref) {
        return new DocRef(PipelineDoc.TYPE, ref.getPipelineUuid());
    }

    private static Learner learner(final LearnerRef ref) {
        return new Learner(ref.getPipelineUuid(), ref.getElementId());
    }
}
