# Reading the Learning Flow code: one stream, end to end

*Written 18 December 2026 · branch `ai_translations_server_mapping_language` at `41b7aee7fa` · every line
number below was read from the code on that date and will drift as the code changes*

There are about 44,000 lines of main code in this module. You do not need to read them. Almost all of it
hangs off one path: what happens to a single stream when it reaches a Smart Pipeline element. Follow that
path once and the rest of the module becomes things you can look up.

This document is a route, not a summary. Open each file as you reach it. The class javadoc in this module is
written in prose and is accurate — read it rather than reconstructing the behaviour from the code.

Paths below are relative to
`stroom-learning-flow/stroom-learning-flow/src/main/java/stroom/learningflow/`.

---

## Leg 1 — The element, and the one decision

**`element/LearningFlowParser.java:69`**

The Smart Pipeline element. It sits in the **parser** position of a pipeline, which is why it is a
`…Parser` and extends `AbstractParser`: it is given the raw stream. Read its `@PipelineProperty` methods
(lines 86–150) — those five properties are the whole configuration surface a pipeline author sees. Its
`parse` is at line 177.

It does almost nothing itself. It hands the stream to:

**`element/Supervision.java:219`** → `supervise(…)`

Supervision is the element's work for each stream. Two things to notice:

1. **Line 328, the processing task's path.** `final StageRun run = stage.decide(doc, learner, input);` —
   one call, and everything else follows from what it returns.
2. **Line 330.** If the decision is `Deferred`, it throws `DeferTaskException`. Read the javadoc above it
   (lines 318–324): the deferral is thrown *out of the pipeline* as an exception that is not a failure, so
   nothing is logged to the error receiver and the task ends deferred rather than errored.

That exception is the single most important thing this branch adds to the rest of Stroom. It is
`stroom-processor`'s, not this module's, and it is why `TaskStatus` has a `DEFERRED` value.

**`stage/Stage.java:551`** → `decide(…)`

The decision itself, free of the pipeline element around it. This is the class to read slowly. Three
outcomes: serve the stream with the bound fragment, defer it, or (for the worker) learn.

**Stop here on your first pass.** You now know what happens to every stream in the ordinary case. The
remaining legs are what happens when there is nothing to serve it with.

---

## Leg 2 — Serving, the everyday path

A learner that has a **binding** serves every stream through a small pipeline called a **fragment** — a
Pipeline document holding, say, `Source → DSParser → XSLTFilter`, with no writer and no destination.

**`stage/Judging.java:43`** judges what the stage runs, for both serving and learning.

**`fragment/PipelineFragmentRunner.java`** runs the fragment as a real nested Stroom pipeline.

**`fragment/RecordGate.java:54`** is worth a careful read. It is a `ContentHandler` inserted at the end of
the fragment's chain, so it sees each output record *as the pipeline writes it* and holds it to **the bar**.
When a record falls short it throws `RecordShortfall` — which extends `DeferTaskException`, so a shortfall
mid-stream defers the whole stream rather than half-processing it.

Serving is the everyday path. Everything below happens only while a learner has nothing that serves, or
after a record falls short.

---

## Leg 3 — Deferral, and the worker

A deferred task waits. Nothing on a processing thread ever asks a model.

**`element/DeferredLearning.java`** is the scheduled job, *Learning Flow Deferred Learning*, registered in
`element/LearningFlowElementModule.java:68` and running every minute.

**`stage/DeferredWorker.java:126`** → `advance(int limit)`

One pass of the worker. It takes a batch of attempts awaiting the model and carries each on. Read how it
claims a session and what makes it abandon one (lines 289–304).

**`stage/Learning.java`** runs the learning in a session — a first learning, a relearning, or an
improvement — through to a binding. It is large. Enter at `resume` (line 242) or `improve` (line 388) and
follow the `learn(…)` calls.

---

## Leg 4 — The conversation with the model

**`learning/Conversation.java:362`** → `run(policy, sample)`, then `follow(walk)` at line 394.

A conversation walks the document's **learning flow**: a graph of question steps and the transitions taken
on each outcome. Each question is put to the model, the answer is run as a real candidate, and the candidate
is scored. The question kinds are `CHAIN`, `SPLIT`, `TARGET`, `CONFIGURE`, `ADMIT` and `REVIEW`
(`QuestionKind` in `stroom-core-shared`).

Three files beside it:

- **`learning/Question.java`** — what each kind of question carries.
- **`learning/QuestionText.java`** — how a question becomes prompt text. This is where the sample is put
  into the prompt, and it is where security-review gaps I1 to I3 live (`fenced()` at line 762).
- **`learning/Templates.java`** — the built-in text of every question.

**`stage/Rounds.java`** keeps the best candidate across the session's rounds, which is why a session can go
round several times and still end with the best thing it ever wrote rather than the last.

---

## Leg 5 — What the model's answer becomes

This is the leg that changed most in December, and the fork in the road.

The Learning Flow's `transformLanguage` decides what the model is asked for:

**If XSLT** — the model writes the stylesheet. It is checked, without being run, by
**`transformation/LearnedStylesheetCheck.java:34`**, against the allow-list in
**`transformation/AiXsltAllowList.java`**. Read `StylesheetScan` beside it. *This check is the subject of
security review finding 1 and Track 3 task 1: it scans XPath with regular expressions, and four
`@Disabled` tests in `TestLearnedStylesheetCheck` are bypasses of it.*

**If Mapping** — the model writes a small JSON document instead, and Stroom compiles it:

| Step | Class |
| --- | --- |
| Read the JSON into a `Mapping`, or into the problems that stop it being one | `mapping/MappingReader.java` |
| Check every path against the target schema, every expression against the language's rules, and the whole thing against the sample | `mapping/MappingValidator.java` |
| Hold the XPath to the rules, using **Saxon's own parser** and a restricted function library | `mapping/MappingExpressions.java` |
| Settle how the record's time is written | `mapping/TimeForms.java` |
| Compile to an XSLT 2.0 stylesheet | `mapping/MappingCompiler.java` |
| Keep the mapping inside the stylesheet it compiled to, with a digest | `mapping/EmbeddedMapping.java` |

**Read `MappingExpressions` next to `LearnedStylesheetCheck`.** They are the same problem — "does this XPath
call something it may not?" — solved twice, once soundly and once not. That comparison is the single most
useful hour you can spend in this codebase.

It is also the heart of an open decision, and the evidence pulls two ways: Mapping is the sounder path
(a real parser, a restricted function library) but graded *worse* on output quality in the one head-to-head
run, LF18N on [8 December](2026-12-08-learning-flow-transformation-quality.md) — Mapping 5 good, 5
acceptable, 3 poor against XSLT 11 good, 1 acceptable, 1 poor. See the
[code structure](learning-flow-code-structure.md#the-two-languages-a-translation-is-learned-in) for the
caveats on that run.

Either way, the result is a stylesheet, and from here on everything judges the stylesheet.

---

## Leg 6 — Judging the candidate

**`scoring/Scorecard.java:82`** applies the Learning Flow's checks to a step: every check that is not Off and
whose scorer has something to measure. `Verdict` holds the judgements and their average.

There is **one scorer class per check**, and they are small and readable. If you want to understand what
"good" means to this system, read these four:

- `scoring/CompletenessScorer.java` — records in = events out + declared skips
- `scoring/SchemaConformanceScorer.java` — do the events validate
- `scoring/OutcomesScorer.java` with `scoring/StatedFailures.java` — a record that says it failed must
  become an event that says `Success` is false
- `scoring/GapsScorer.java` with `scoring/Leaves.java` — what the translation left out or left empty

**`stage/ModelReview.java`** is the newest gate: a candidate that has cleared every other gate is read by a
*second* model, in a conversation of its own that sees none of the learning that wrote the candidate, and is
passed or failed. Advice under Standard, a gate under Strict.

---

## Leg 7 — Draft, approval, promotion

**`fragment/FragmentWriter.java`** turns the learned chain into real Stroom content: a pipeline document and
the configuration documents its elements use.

**`stage/ForTheApprover.java`** decides what the line a waiting draft tells the person approving it — what
they should know first.

**`stage/Promotion.java:254`** → `promote(doc, learner, draft)` makes a draft the thing that serves.
`freshened(…)` at line 317 is the path for a binding that is judged again. *Security review findings 17 and
19 are both here.*

Promotion then wakes the deferred tasks (`stage/Wake.java`, `element/TaskWake.java`), the waiting streams are
processed again, and we are back at leg 1 — this time with a binding.

---

## What to read next, by what you want to know

| Question | Read |
| --- | --- |
| What does a person actually do? | `stage/SupervisorActions.java`, then `doc/SupervisorResourceImpl.java` |
| What is stored, and where? | `stroom-learning-flow-impl-db/src/main/resources/.../V08_00_00_001__learning_flow.sql`, then the DAOs |
| How does a person review a translation record by record? | `stage/RecordReviews.java`, `stage/RecordMappings.java`, `stage/FlaggedRecords.java` |
| How is spending controlled? | `stage/SpendBreaker.java`, `stage/Spend.java`, `LearningFlowConfig.java` |
| Why did a run stop? | `learning/StopReports.java` and the `StopCause` enum |
| What does the screen show? | `stroom-core-client/src/main/java/stroom/learningflow/client/` — each screen is `X.java` + `X.ui.xml` + `XController.java` |
| What is deliberately not done yet? | `stroom-learning-flow/stroom-learning-flow/ISSUES.md` (pre-rename names), and the [delivery plan](learning-flow-delivery-plan.md) |

## Three things that will mislead you

1. **The module's `design/` folder is out of date.** It uses the pre-rename names and describes the Pipeline
   Factory, which was removed. Its ruling numbers (A1–A147) are still what the code's javadoc cites, so it is
   worth keeping for those — but do not read it as a description of the code.
2. **Comments and javadoc are reliable; document names are not.** `FeedsTab` shows pipelines. A *learner* is
   one element in one pipeline, not a feed. A *fragment* is a pipeline. A *session* and an *attempt* are the
   same thing.
3. **`stroom-app` is where the real behaviour is tested.** The scenario suite runs against stand-in runners
   and a scripted model; only `stroom-app/src/test/java/stroom/learningflow` runs Stroom's own XSLT filter
   and pool. When the two disagree, the `stroom-app` test is the one telling the truth.
