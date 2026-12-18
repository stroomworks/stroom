# Learning Flow: code structure

*18 December 2026 · branch `ai_translations_server_mapping_language` at `41b7aee7fa` · rewritten against the
code as it now stands. The previous version of this document was written on 24 November 2026 against branch
`ai_translations_server` at `404b1916fb`; [what changed since then](#what-changed-since-24-november) is at the
end.*

## Scope and how to read

This covers the Learning Flow code on this branch, about 700 Java files of main code across six Gradle
modules. It does not cover the rest of Stroom, except where this branch changed it.

- **Learning Flow** is the document type: it says how a pipeline element learns a translation from a model.
- **Smart Pipelines** is the feature, and a pipeline holding the *Smart Pipeline* element.
- Older names still appear in comments and in some documents: *Shapeshifter AI* and *AI Translations*. The
  code was renamed on 23 November.

A suggested reading order, following how data moves:

1. The shared document and REST interfaces (`stroom-core-shared`, `stroom.learningflow.shared`).
2. The pipeline element and supervision (`element`).
3. One learning run: `stage`, then `learning`, then `mapping`, then `scoring`.
4. Running and serving fragments (`fragment`, `extraction`, `transformation`).
5. Persistence (`stroom-learning-flow-impl-db`).
6. The client screens (`stroom-core-client`).

The class javadoc in this module is accurate and written in prose. Where this document and the javadoc
disagree, the javadoc wins: it is next to the code and changes with it.

## Module map

The server logic lives in one module, `stroom-learning-flow`, with its database code split into `-impl-db`.
The rest sits in Stroom's existing shared, client, app and workbench modules.

| Module | Package | Purpose | Main code | Tests |
| --- | --- | --- | --- | --- |
| `stroom-learning-flow:stroom-learning-flow` | `stroom.learningflow` | All server logic: the pipeline element, learning runs, the mapping language, scoring, promotion, serving, the Supervisor and QA services, REST resources | 209 files, 44,398 lines | 183 files, 38,448 lines, plus 37 test-fixture files (5,547 lines) |
| `stroom-learning-flow:stroom-learning-flow-impl-db` | `stroom.learningflow.impl.db` | MySQL persistence through jOOQ: the DAOs behind the server module's row interfaces, and the Flyway migrations | 49 files, 10,380 lines (31 of them generated jOOQ) | 13 files, 2,503 lines |
| `stroom-core-shared` | `stroom.learningflow.shared` | What client and server share: `LearningFlowDoc`, the REST resource interfaces, and the DTOs the screens show | 84 files, 9,843 lines | 9 files, 1,240 lines |
| `stroom-core-client` | `stroom.learningflow.client` | The GWT screens: the Learning Flow editor, the Supervisor, Learning Status, record review and the Smart Pipeline QA tab | 91 Java files, 18,542 lines, plus 30 UiBinder and CSS files | 27 files, 3,922 lines |
| `stroom-gwt:stroom-gwt-workbench` | `…workbench.client.app.learningflow` | Workbench stories and fixtures for those screens | 9 files | Run as stories |
| `stroom-app` | `stroom.learningflow` (test) | Integration tests against a real node: Guice wiring, the pipeline pool, the database | — | 26 files, 6,622 lines |

`stroom-app` also binds the module into the application, in `AppModule`, `CoreModule` and
`DbConnectionsModule`.

## The two languages a translation is learned in

This is the most important thing to understand about the module as it now stands, and the previous version of
this document predates it.

The last step of a learned pipeline is always an XSLT filter. A Learning Flow document chooses, on its Setup
tab (`transformLanguage`), what the model is asked to write for that step:

- **XSLT** — the model writes the stylesheet itself. Stroom checks it statically
  (`LearnedStylesheetCheck`, the `PERMITTED` check) and runs it.
- **Mapping** — the model writes a small JSON document, the *mapping*. Stroom reads it, validates it, and
  compiles it into the stylesheet (`mapping/`).

The default is **XSLT** (`LearningFlowDoc.DEFAULT_TRANSFORM_LANGUAGE`).

The mapping exists because a stylesheet can hide a decision anywhere — an `xsl:choose` with an `otherwise`, a
comparison in a predicate — and each one is a place where a value the model never saw is given the meaning of
one it did. A mapping puts every decision in a **table** that lists each code the sample held and what it
means, with no "otherwise". A code no row covers marks the record *unexpected*, and the translation is
learned again with that record in view. Expressions in a mapping are plain XPath but may only select and
reshape values, never decide between them, and `MappingExpressions` enforces that by reading the expression
with Saxon's own parser.

Everything after compilation — scoring, the gates, serving, relearning — judges the compiled stylesheet, just
as it judges one the model wrote directly. The mapping is embedded in the stylesheet it compiled to
(`EmbeddedMapping`), with a digest of the rest of the stylesheet, so a hand-edited stylesheet is recognised as
such.

[learning-flow-mapping-language-guide.md](learning-flow-mapping-language-guide.md) is the reference for the
language itself and is current.

**Which language is better is not settled, and the evidence pulls two ways.** Run LF18N
([8 December](2026-12-08-learning-flow-transformation-quality.md)) learned the same 13 samples both ways and
graded the results: **Mapping 5 good, 5 acceptable, 3 poor; XSLT 11 good, 1 acceptable, 1 poor.** Mapping was
better at unknown values, times and leftover fields; XSLT was better at free text, nested data, and who did
what to whom. Token cost was about the same. Two caveats before leaning on those grades: the Mapping
pipelines were served and judged over whole streams while the XSLT ones were drafts judged partly by
inference, which flatters XSLT; and the run used built-in templates version 24, against version 32 today,
with `GAPS`, `OUTCOMES` and the model review added since. The three measurement series that followed
(10, 11 and 15 December) were all learned **as XSLT**, so the current performance baseline does not cover
Mapping. A like-for-like re-run on today's build is the missing evidence.

The security picture runs the other way. `MappingExpressions` reads a mapping's XPath with Saxon's own
parser and a restricted function library — which is what Track 3 task 1 prescribes for model-written XSLT and
has not yet been built there. `LearnedStylesheetCheck`, which guards the XSLT path, still scans with regular
expressions, and four `@Disabled` tests are bypasses of it. So Mapping is the sounder path today and the
weaker one on measured output quality.

## The server module's packages

`stroom-learning-flow` has eleven packages under `stroom.learningflow`. `stage` and `learning` hold the core:
the decision a stage makes on each stream, and the conversation with the model. The others plug that core
into Stroom's pipelines, storage and screens.

| Package | Files, lines | Purpose | Classes to start with |
| --- | --- | --- | --- |
| `element` | 25, 3,928 | The Smart Pipeline element in a real pipeline: parsing the element's properties, supervising each stream, running candidate steps through the real XSLT pool, Guice wiring, and the scheduled jobs | `LearningFlowParser`, `Supervision`, `StageFactory`, `PipelineStepRunner`, `DeferredLearning`, `ModelAdvisor` |
| `stage` | 49, 10,846 | What a stage decides for a stream: serve with the bound fragment, defer, or learn. Also learning runs and their rounds, promotion, the corpus, spend, record review, and the row interfaces the database implements | `Stage`, `Learning`, `Judging`, `Promotion`, `Sessions`, `Attempts`, `DeferredWorker`, `Rounds`, `ModelReview`, `ForTheApprover` |
| `learning` | 31, 7,373 | The conversation with the model: questions, their wording, prompt templates, replies, the target schema and why a run stopped | `Conversation`, `Question`, `QuestionText`, `Templates`, `TargetChecks`, `StopReports`, `ReviewReply` |
| `mapping` | 15, 5,996 | The mapping language: reading it, validating it against the target schema and the sample, settling the time form, and compiling it to XSLT | `Mapping`, `MappingReader`, `MappingValidator`, `MappingExpressions`, `MappingCompiler`, `TimeForms`, `TargetProfile` |
| `scoring` | 29, 5,973 | The checks a candidate is judged by, combined into a scorecard | `Scorer`, `Scorecard`, `Verdict`, `PermittedScorer`, `SchemaConformanceScorer`, `GapsScorer`, `OutcomesScorer` |
| `fragment` | 22, 3,049 | A *fragment* is the small pipeline a learner is served by. Writing fragments as Stroom documents, running them as pipelines, and gating each served record | `FragmentWriter`, `PipelineFragmentRunner`, `RecordGate`, `ServedStream` |
| `extraction` | 11, 1,570 | The parser end of a chain: Data Splitter, JSON and XML-fragment steps, and splitting and joining records the way the fragment's `SplitFilter` does | `DataSplitterStep`, `JsonStep`, `RecordSplit`, `RecordJoin`, `InputCoverage` |
| `transformation` | 9, 2,151 | The XSLT end: the stand-in XSLT runner, the allow-list of what a learned stylesheet may use, and the static check against it | `XsltStep`, `AiXsltAllowList`, `LearnedStylesheetCheck`, `StylesheetScan`, `XPathCalls` |
| `doc` | 10, 2,633 | The Learning Flow document type and the REST resources: the document store, the Supervisor service and the QA resource | `LearningFlowStoreImpl`, `SupervisorService`, `SupervisorResourceImpl`, `LearnerAccess` |
| `cache` | 4, 377 | Caches in front of the learner bindings and learner state rows, which the serving path reads on every stream | `CachedLearnerBindings`, `CachedLearnerStates` |
| `quality` | 2, 242 | What a Smart Pipeline's Quality Assurance tab reads and records | `QualityService`, `Volumes` |

The package root holds `LearningFlowConfig` and `LearningFlowDbConfig`, the node-level settings: where runtime
state is kept, caches, the deferred worker's batch size and concurrency, session lease, retention, and the
cluster spend ceilings.

**One stream through a learner, in short:**

1. A pipeline reaches a Smart Pipeline element. `Supervision` hands the stream to a `Stage` built by
   `StageFactory`.
2. **If the learner has a binding**, `Judging` runs the bound fragment through `PipelineFragmentRunner`.
   `RecordGate` holds each output record to the bar. A shortfall can open a relearn.
3. **If it has no binding**, the stream is deferred: its processor task waits. A learning attempt is opened
   and parked at its first question.
4. `DeferredLearning`, a scheduled job, runs `DeferredWorker`, which carries waiting attempts on. `Learning`
   drives a `Conversation`, which asks the model questions in the order the document's flow sets. Each
   candidate is run and scored, by the stand-in runners or `PipelineStepRunner`. `Rounds` keeps the best
   candidate across the session's rounds.
5. A candidate that clears every other gate may face `ModelReview`: a second conversation in which a model
   reads the records beside the events made of them, and passes or fails it. Its verdict becomes one check
   among the rest.
6. A result is written as a draft fragment (`FragmentWriter`). `Promotion` makes it serve: at once on an
   automatic flow, or after a person approves it on a review flow. `ForTheApprover` decides what the line a
   draft waits with tells that person.
7. Promotion wakes the deferred tasks (`Wake`, `TaskWake`), and the waiting streams are processed again, now
   served.

```mermaid
flowchart LR
    stream["Stream reaches the element<br/><small>Supervision, Stage</small>"] --> bound{"Learner bound?"}
    bound -- yes --> serve["Serve the bound fragment<br/><small>Judging, PipelineFragmentRunner, RecordGate</small>"]
    bound -- no --> defer["Defer the task<br/><small>DeferTaskException</small>"]
    defer --> learn["Learn with the model<br/><small>DeferredWorker, Learning, Conversation,<br/>mapping, scoring, Rounds</small>"]
    serve -- "a record falls short: relearn" --> learn
    learn -- "every other gate met" --> review["Reviewed by a second model<br/><small>ModelReview</small>"]
    review --> promote["Draft, then promote<br/><small>FragmentWriter, ForTheApprover, Promotion<br/>at once, or after approval</small>"]
    promote -- "promotion wakes the waiting tasks" --> stream
```

Serving is the everyday path: a bound learner serves each stream through its fragment. The rest of the flow
happens only while a learner has nothing that serves, or after a record falls short.

## The checks

There is one model of checks. Each is **Off**, **Advice** or **Gate** on a document, with a threshold and its
own parameters (`Check`, `CheckSetting`, `CheckSettings`). A document starts from one of three presets
(`CheckPreset`): *Lenient*, *Standard* — what a new document gets — or *Strict*.

| Check | What it measures | Scorer |
| --- | --- | --- |
| `COMPILE` | The step ran and produced output | `CompileScorer` |
| `COVERAGE` | The share of the input's characters the parser consumed | `InputCoverageScorer` |
| `COMPLETENESS` | Records in = events out + declared skips | `CompletenessScorer` |
| `YIELD` | Output records per unit of input | `YieldScorer` |
| `WHOLENESS` | Whole records, a learning-only judgement | `TargetChecks` |
| `CONFORMANCE` | The share of records that validate against the target schema | `SchemaConformanceScorer` |
| `QUALITY` | How much of each record reached its event, guarding against degenerate translations | `ExtractionQualityScorer` |
| `RULES` | The document's named XPath assertions | `BusinessRulesScorer` |
| `TIMES` | No event dated after the stream it came from arrived | `TimesScorer` |
| `LITERALS` | No values from this stream hard-coded into the translation | `LiteralsScorer` |
| `MARKERS` | A value the sample did not hold does not become a confident event | `MarkerScorer` |
| `UNSEEN` | Unseen values are handled as the mapping declares | `UnseenValuesScorer` |
| `OUTCOMES` | A record that says its action failed becomes an event that says `Success` is false | `OutcomesScorer`, with `StatedFailures` |
| `GAPS` | What the translation leaves out or leaves empty | `GapsScorer`, with `Leaves` |
| `PERMITTED` | The stylesheet uses only what it may | `PermittedScorer` |
| `PRESERVATION`, `FIDELITY` | Learning-only judgements | `TargetChecks` |
| `REGRESSION` | No worse than the binding it replaces on the corpus | `Corpus` |
| `MODEL_REVIEW` | A second model read the records beside their events and passed it | `ModelReview` |

`Scorecard` applies every check that is not off and whose scorer has something to measure; `Verdict` holds
the judgements and their average.

## Persistence

Runtime state is in 13 MySQL tables, created by three Flyway migrations: `V08_00_00_001__learning_flow.sql`
(11 tables), `V08_00_00_002__learning_flow_flagged_record.sql` and
`V08_00_00_003__learning_flow_attempt_findings.sql`. None has been released, so they may still be edited in
place rather than added to.

The server module declares a row interface for each concern, mostly in `stage`. `-impl-db` implements each as
a jOOQ DAO, following Stroom's service-then-DAO layering. The jOOQ classes under `db/jooq` (31 files) are
generated, so don't review them by hand.

| Table | DAO | Interface it implements | What a row is |
| --- | --- | --- | --- |
| `learning_flow_learner_state` | `LearnerStatesDao`, `LearnersDao` | `LearnerStates`, `Learners` | One learner (a pipeline and element): given up, marked to relearn, awaiting review, and its rolling score |
| `learning_flow_binding` | `LearnerBindingsDao` | `LearnerBindings` | The fragment that serves a learner, and any draft awaiting review |
| `learning_flow_spend` | `SpendDao` | `Spend` | What a document has spent on its model, across the cluster |
| `learning_flow_attempt` | `AttemptsDao` | `Attempts` | One learning session. While open, it is the learner's claim |
| `learning_flow_turn` | `AttemptsDao` | `Attempts` | One question of a session and its answer |
| `learning_flow_attempt_findings` | `AttemptsDao` | `Findings` | What each check said about a translation, kept for the person approving it |
| `learning_flow_output` | `OutputsDao`, `VolumesDao` | `Outputs`, `Volumes` | What a binding produced from each stream, for reprocessing and the QA volumes |
| `learning_flow_guidance` | `GuidanceDao` | `Guidance` | What a person told a learner, fed into every later question |
| `learning_flow_flagged_record` | `FlaggedRecordsDao` | `FlaggedRecords` | A record a person marked as translated wrongly when asking for a translation to be learned again |
| `learning_flow_deferral` | `DeferralsDao` | `Deferrals` | A stream waiting for its learner |
| `learning_flow_corpus` | `CorpusIndexDao` | `CorpusIndex` | One corpus entry: the stream and segment holding a record and its accepted output |
| `learning_flow_snapshot` | `SnapshotsDao` | `Snapshots` | A fragment's configuration at one promotion |
| `learning_flow_deleted_pipeline` | `DeletedPipelinesDao` | `DeletedPipelines`, `KeptLearning` | The learning of a deleted pipeline, kept until it ages out |

`LearningPipelinesDao` implements `LearningPipelines`, the Supervisor's cross-learner list. It reads several of
these tables and owns none. `LearningFlowDbModule`, `LearningFlowDaoModule` and `LearningFlowDbConnProvider`
wire the connection pool and bind the DAOs. Corpus records themselves are not in these tables: they are stored
as streams on the source feed (`StoredRegressionSet`), and the table only indexes them.

## Shared model and REST

`stroom.learningflow.shared` in `stroom-core-shared` (84 files) holds the document, the three REST interfaces
and the DTOs they carry. GWT compiles it into the client, so it can only use what GWT can translate.

| Group | Classes | Purpose |
| --- | --- | --- |
| The document | `LearningFlowDoc`, `LearningFlow`, `FlowStep`, `Transition`, `StepGuard`, `QuestionKind`, `ConfigureRole`, `LearningMode`, `PromotionMode`, `Template`, `TransformLanguage` | A Learning Flow: the model to ask, the target schema, the transform language, budgets, mode, and the flow. The flow is a graph of question steps and transitions taken on each outcome |
| Checks | `Check`, `CheckSetting`, `CheckSettings`, `CheckState`, `CheckPreset`, `CheckResult`, `CheckFinding`, `DraftFindings`, `DraftSummary`, and the `*Parameters` classes | The one model of checks, and what the person approving a draft is told |
| Built-in setups | `BuiltInFlow`, `BuiltInTemplates`, `FlowExample` | The default flows (Direct, Target first, Escalating) and prompt templates the Setup tab starts from |
| Flow validation and words | `FlowProblem`, `FlowPath`, `FlowWords`, `FlowExit`, `StepOutcome` | What is wrong with a flow, the path an attempt took through it, and the words screens use |
| Target schema | `TargetSchemaSummary`, `TargetSchemaLevel`, `TargetSchemaNode` | The schema a translation must produce, as the Setup tab and the mapping question describe it |
| Supervisor | `SupervisorResource`, `SupervisorAttempt`, `SupervisorTurn`, `SupervisorLearner`, `SupervisorGuidance`, `AttemptCriteria`, `AttemptStatus`, `LearnerCriteria`, `LearnerRef`, `LearnerState`, `BacklogStream`, `Binding`, `RebuiltPrompt`, and the `*Request` classes | Runs, turns, learners, the backlog, guidance, and what a person does: approve, reject, grant, exhaust, improve, retract, relearn, give up |
| Record review | `ReviewStream`, `ReviewStreamRole`, `ReviewTranslation`, `ReviewedMapping`, `ReviewedRecord`, `RecordOutcome`, `RecordReviewPage`, `RecordReviewRequest`, `ReviseRequest` | Replaying a translation over a stream one record at a time, so a person can see each record beside what it became and mark what is wrong |
| Why a run stopped | `StopReport`, `StopCause`, `Suggestion`, `SuggestionAction` | An error line, details, and suggestions a screen can offer as buttons |
| Quality | `QualityResource`, `QualityReport`, `QualitySample`, `VolumeDay`, `RecordKind` | A Smart Pipeline's QA tab: volumes, and sample records beside what they became |
| Records and scores | `RecordBoundary`, `ReplayUnit`, `LearnedUnknown`, `StageScore`, `StageVerdict`, `TurnScore`, `TimeZoneSource` | What one record is, how a candidate scored, and facts the Setup and Learning Status tabs show |

**REST endpoints.** The server implementations are in the server module's `doc` package.

- `LearningFlowResource` (6 endpoints): read and write a document; its templates, flow examples and target
  schema summary.
- `SupervisorResource` (25 endpoints): attempts and their turns, rebuilt prompts, approve, reject, grant,
  exhaust, the backlog, improve and retract a binding, guidance, record review and revision, and the learners
  list with relearn and give up.
- `QualityResource` (2 endpoints): one Smart Pipeline element's report and its samples.

## The client

`stroom.learningflow.client` in `stroom-core-client` holds 91 Java files and 30 UiBinder templates. They
follow the UI guide's pattern: each screen or dialog is a dumb component (`X.java` + `X.ui.xml`) and an
`XController` that wires it. The screens are reached from five places.

| Screen | Where it opens | Main classes |
| --- | --- | --- |
| Learning Flow editor | Opening a Learning Flow document. Tabs: Feeds (shown as Pipelines), Setup | `LearningFlowEditor`, `LearningFlowPlugin`, `FeedsTab`, `SetupTab`, `SetupTabController`, `ReadinessBanner` |
| Setup tab: the approach and checks | Inside the editor. A route map down the side, and the chosen section or flow step beside it | `RouteMap`, `RouteMapDrawing`, `ApproachSectionController`, `ApproachFlow`, `StepCard`, `RuleRow`, `CheckList`, `CheckEditor`, `XPathAssertionList` |
| Smart Pipelines screen (the Supervisor) | Monitoring menu | `LearningFlowSupervisorPlugin`, `SupervisorController`, `FeedList`, `FeedListController` |
| Learning Status for one Smart Pipeline | From the Supervisor or a document's Pipelines tab | `FeedDetail`, `FeedDetailController`, `FeedSituation`, `FeedProgress`, `ConversationList`, `Evidence`, `WaitingStreamList`, and dialogs for grant, guidance, reasons, answering a turn and showing its prompt |
| Review and approve a draft | From Learning Status, when a draft awaits approval | The approve page and the record review screens, which show each record beside the event it became |
| A pipeline's tabs | Pipeline editor: the AI Translation tab, the Quality Assurance tab, and the Structure tab when a Smart Pipeline element is selected | `PipelineAiTab`, `QualityTab`, `QualityFigures`, `VolumeChart`, `LearnedTranslation`, `LearnedParts` |
| Stepper stage pane | Stepping a pipeline with a Smart Pipeline element, in place of the code pane | `StageDecisionPane` and its controller |

`PlainWords` and `FlowWords` (shared) hold the wording the screens use in place of engine names.
`gin/LearningFlowModule` registers the two plugins.

**Workbench stories** (`stroom-gwt-workbench`, 9 files) cover each screen with fixtures, per
`WRITING-STORIES.md`.

## Where it touches the rest of Stroom

This is the riskiest part to review, because it changes behaviour every Stroom pipeline shares.

Against `origin/master`, the branch changes **99 Java main files outside the Learning Flow packages: 11 new
files and 88 modifications.** By module: `stroom-pipeline` 30, `stroom-core-client` 15, `stroom-processor` 13,
`stroom-core-shared` 9, `stroom-ai` 8, `stroom-gwt` 7, and single figures elsewhere.

There are four groups:

| Area | What changed | Files to read |
| --- | --- | --- |
| **Deferred processor tasks** (`stroom-processor`, `stroom-core`) | A third task outcome besides done and failed. An element throws `DeferTaskException`, and the task goes back to `CREATED` after a delay, or sooner when woken. Adds the `DEFERRED` task status, `wakeDeferredTasks` on `ProcessorTaskService`, and changes to the task creator, reaper and claim | `DeferTaskException`, `TaskStatus`, `AbstractProcessorTaskExecutor`, `ProcessorTaskDaoImpl`, `ProcessorTaskCreatorImpl`, `ProcessorTaskReaper`, `ProcessorConfig` |
| **Running a pipeline without a stepping session** (`stroom-pipeline`) | `InjectedCode` (new, pipeline-scoped) lets a caller run elements with code that isn't stored: the stepper's edits, or a candidate being judged. `HeadlessCapture` captures each element's output with no stepping session | `InjectedCode`, `XsltFilter`, `PipelineFactory`, `HeadlessCapture`, `PipelineCapture`, `HasStepDetails`, and the parsers' record-detector changes |
| **Stepping and the pipeline editor** (`stroom-core-client`, `stroom-core-shared`) | Stepping into a Smart Pipeline element's nested fragment pipeline, and showing the stage pane in place of the code pane | `SteppingScreenController`, `NestedPipelineTreeBuilder`, `ElementStepDetailsPaneRegistry`, `PipelineEditor`, `NestedElementData`, `ElementStepDetails` |
| **Registration and config** | The document type, the app permission for automatic approval, stream type names, Guice and GIN bindings, `LearningFlowConfig` in `AppConfig`, and Gradle module wiring | `DocumentTypeRegistry`, `AppPermission`, `StreamTypeNames`, `AppModule`, `CoreModule`, `DbConnectionsModule`, `AppConfig`, `ConfigProvidersModule`, `settings.gradle` |

Eight files in `stroom-ai` are changed: the model client's timeouts, backoff and HTTP builder, the mock
service, and the model resource.

**Not this branch's:** the XSLT sandbox (gchq/stroom #6079) is in `origin/master`. Files such as
`XsltSecuritySettings` and `XsltPoolImpl` are upstream, and the module uses them. Don't count them as this
project's changes when sizing a review.

## Tests and fixtures

Tests sit at three levels. Unit tests mirror the server packages, a scenario suite drives whole learning runs
against stand-ins, and `stroom-app` tests run the real node.

| Level | Where | What it covers |
| --- | --- | --- |
| Unit tests | `stroom-learning-flow/src/test`, 183 files | One class or package each, with Mockito where needed |
| Scenario suite | `src/test/.../scenario` and `src/testFixtures/.../scenario`, 66 files between them | Whole runs end to end, with a scripted model and the stand-in runners |
| Prompt-injection scenarios | `src/testFixtures/.../promptInjectionScenario` | Eight samples in which an attacker's text tries to keep their own actions out of the events, with `expected.json` and `check_injection.py`. See its README for the results of the first run |
| In-memory state | `src/testFixtures/.../state` | In-memory versions of the row interfaces, so the server module tests without a database |
| Database | `stroom-learning-flow-impl-db/src/test`, 13 files | The DAOs against a real MySQL |
| Node integration | `stroom-app/src/test/java/stroom/learningflow`, 26 files | The real pipeline, pool, Guice wiring and database |
| Shared and client | `stroom-core-shared/src/test` (9 files), `stroom-core-client/src/test` (27 files) | The document model, checks and flow words, and the client's pure logic |
| Screens | Workbench stories (see *The client*) | Each screen's states, with the leak check |

**What passes, measured 18 December 2026** (`./gradlew --offline`):

| Suite | Result |
| --- | --- |
| `:stroom-learning-flow:stroom-learning-flow:test` | 1,301 tests, **1 failed**, 9 skipped |
| `:stroom-core-shared:test` | 605 tests, 0 failed |
| `:stroom-core-client:test` | 1,945 tests, 0 failed |

The one failure is `TestDemoContentPack.theCommittedPackIsTheOneThisCodeWrites`: the demo pack
`smart-pipelines-demo-v1.0.zip` in the working tree is stale — its check list predates `OUTCOMES` and `GAPS`.
Regenerating the pack fixes it. Regenerate it after **any** change to the document model; this test is what
catches a stale pack.

**Not run since 23 November:** the full build (`clean build shadowJar buildDistribution`) and
`./buildDockerImages.sh`, which are the gate before a pull request.

**Disabled tests.** Four tests in `TestLearnedStylesheetCheck` are `@Disabled` until Track 3 task 1 of the
[delivery plan](learning-flow-delivery-plan.md): bypasses of the stylesheet check through a comment, a shadowed
function name, and two attributes that hold XPath but are not scanned. They are the definition of done for
that task.

## What changed since 24 November

The previous version of this document was accurate for 24 November. Since then there have been 81 commits, and
these are the changes that move the map.

| What | Where |
| --- | --- |
| **The mapping language**, a second language the model may write the transform in, with its own reader, validator, compiler and target-schema profile | New package `mapping` (15 files, 5,996 lines); `TransformLanguage` on the document |
| **A sound XPath check, in the mapping path only.** `XPathCalls` reads an expression with Saxon's own parser; `MappingExpressions` holds a mapping's XPath to the language's rules with a restricted function library | `transformation/XPathCalls`, `mapping/MappingExpressions` |
| **Review by a second model.** A candidate that clears every other gate is read by a model in a conversation of its own, which passes or fails it. Advice under *Standard*, a gate under *Strict* | `stage/ModelReview`, `learning/ReviewReply`, `QuestionKind.REVIEW`, `Check.MODEL_REVIEW` |
| **Record review by a person.** A translation is replayed over a stream one record at a time, and a person can mark a record as translated wrongly; what they marked is kept and fed into the relearning | `stage/RecordReviews`, `RecordMappings`, `FlaggedRecords`; table `learning_flow_flagged_record`; the `Review*` DTOs |
| **Four new checks**: `GAPS` (what is left out or left empty), `OUTCOMES` (a stated failure becomes a failed event), `MARKERS` and `UNSEEN` (what happens to a value the sample did not hold) | `scoring/GapsScorer`, `OutcomesScorer`, `MarkerScorer`, `UnseenValuesScorer`, with `Leaves`, `StatedFailures`, `Rerun` |
| **Rounds.** A session keeps its best candidate across rounds, and a revision after a review is an edit rather than a fresh answer | `stage/Rounds`, `Revisions`, `Settled`, `SessionScope` |
| **What the approver is told.** The line a draft waits with now leads with what the approver should know first, and the findings of every check are stored | `stage/ForTheApprover`, `Findings`; table `learning_flow_attempt_findings`; `DraftFindings`, `CheckFinding` |
| **Two more migrations**, for the two new tables | `V08_00_00_002`, `V08_00_00_003` |
| **The Pipeline Factory is gone** (Track 2 step 1, option G, 20 November). The module's own `design/02-pipeline-factory.md` still describes it | — |

**The module's `design/` folder is stale.** It was written before the 23 November rename and before all of the
above: it uses `Shapeshifter…` names and describes the Pipeline Factory as current. Read it for the reasoning
behind a decision, not as a description of the code. The rulings it cites (A1–A147) are still the numbers the
code's javadoc uses.
