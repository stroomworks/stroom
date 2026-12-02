# Learning Flow: run deferred learning sessions in parallel

*Written 1 December 2026 · branch `ai_translations_server` · built 2 December 2026, see [As built](#as-built)*

## The problem

On one node, Learning Flow learns one translation at a time. When many feeds need learning at once, as
after a reset or when a new Learning Flow document is pointed at several feeds, they queue behind each
other, and one slow session holds up every session behind it.

**Seen on 1 December 2026**, relearning the 15 feeds of the document *Smart Pipelines MCP* on the
development instance:

- **All 15 attempts were opened within about ten seconds of each other** (11:50:34 to 11:50:45). The
  processing tasks each opened a session and left it waiting for the model.
- **They then finished one after another**, each starting when the one before it ended:

| Attempt | Feed | Finished | Took | Tokens |
|---|---|---|---|---|
| 111 | csv-multiline | 11:51:32 | about 1 min | 30,996 |
| 112 | csv-mixed | 11:52:13 | 41 s | 18,817 |
| 113 | syslog | 11:52:51 | 37 s | 18,342 |
| 114 | records-jsonl | 11:53:29 | 38 s | 19,145 |
| 115 | fixed-width | 11:53:54 | 25 s | 15,886 |
| 116 | nested-entries | 11:54:09 | 16 s | 10,516 |
| 117 | nested-audit | 11:56:04 | 1 min 55 s | 96,563 |
| 118 | apache-access | 11:59:00 | 2 min 56 s | 203,021 |
| 119 | otel-traces | 11:59:59 | 59 s | 29,415 |
| 121 | windows-security | 12:01:21 | 1 min 22 s | 44,360 |

- **The work itself was small; the wait was not.** windows-security needed 1 min 22 s of learning but
  finished 10 min 36 s after it was opened, because nine sessions ran before it. The run as a whole takes
  about 25 minutes. With four sessions at a time it would take well under 10.

## Why it is sequential

1. **A processing task never calls the model.** When a stream arrives for a learner that nothing serves,
   the task opens a session, records the first question unanswered, marks the attempt `AWAITING_MODEL`,
   and defers the stream (`Sessions`, `stage/Sessions.java:215-228`). This keeps slow model calls out of
   stream processing, and should stay.
2. **One scheduled job does all the learning.** *Learning Flow Deferred Learning* runs every minute on
   each node (`element/LearningFlowElementModule.java:67-72`). Each pass calls
   `DeferredWorker.advance(limit)` with `deferredLearningBatchSize`, 10 by default
   (`element/DeferredLearning.java:98`, `LearningFlowConfig.java:71`).
3. **The pass carries the sessions one at a time.** `DeferredWorker.advance` takes up to `limit` waiting
   or lapsed sessions, oldest first, and calls `carry` on each in a plain `for` loop
   (`stage/DeferredWorker.java:90-111`). `carry` runs the session to its end, through every question and
   judgement, so a session with many candidates (apache-access above) blocks the rest of the batch.
4. **Passes don't overlap.** A scheduled job does not start again on a node while its last run is still
   going, so the next pass waits for this one, and any sessions after the first ten wait for the pass
   after that.

Several nodes each run the job, so a cluster learns one session per node at a time. Sessions are claimed
per learner with a lease (`sessionLease`, 10 minutes by default, `LearningFlowConfig.java:73`), so nodes
don't run the same session twice. That does not help a single node, such as a development instance.

Paths are relative to `stroom-learning-flow/stroom-learning-flow/src/main/java/stroom/learningflow/`.

## The proposal

Run the sessions of a pass on a small, bounded pool of threads, so that up to *N* sessions learn at once on
each node.

1. **A setting.** Add `deferredLearningConcurrency` to `LearningFlowConfig`: the most sessions one node
   carries on at once. Default 4. A value of 1 keeps today's behaviour. Regenerate `expected.yaml` with
   `GenerateExpectedYaml`.
2. **Carry sessions in parallel.** In `DeferredWorker.advance`, submit `carry(attempt)` for each waiting
   session to an executor of that size, and wait for them all before the pass ends. Use Stroom's executor
   provider (or a `TaskContext` child task per session) so that each session shows in the server tasks
   list, can be stopped, and runs as the processing user.
3. **Give each session its own pipeline scope and `Stage`.** Today `DeferredLearning.exec` opens **one**
   pipeline scope and creates **one** `Stage` for the whole pass (`element/DeferredLearning.java:89-97`).
   The pipeline-scoped components a session uses are not safe to share between threads:
   - the error receiver that the Data Splitter compiler and the schema scorer report through;
   - `StreamHeld`, which puts the session's stream into the pipeline's state so that the Stroom functions a
     stylesheet uses (`stroom:format-date`, the stream's year and time zone) answer for that stream;
   - the fragment runner, which keeps its last output and records (`FragmentRunner.lastOutput`,
     `takeRecords`).

   So each task opens its own pipeline scope, creates its own `Stage` from `StageFactory`, and holds its
   own stream, just as the whole pass does today.
4. **Wake superseded streams once, after the sessions.** `wakeSuperseded()` runs after the loop today
   (`stage/DeferredWorker.java:109`), so that anything the pass promoted is in force. It must still run once,
   after every session in the pass has finished.
5. **Keep the batch size meaningful.** With concurrency, `deferredLearningBatchSize` becomes how many
   sessions one pass takes on, and `deferredLearningConcurrency` how many of them run at once. The batch
   should be at least the concurrency; say so in the setting's description, and warn in the log if it is
   not.

## What stays safe, and what to check

- **Two threads can't run the same learner.** Picking up a session takes its learner's claim, and the claim
  is the same whether the other claimant is another node or another thread. A test should show it.
- **Spend limits.** `SpendBreaker` (`stage/SpendBreaker.java`) refuses to **open** new sessions once an
  hourly ceiling is reached, reading cluster-wide counts from the database; sessions already running are
  left to finish. With *N* sessions at once, the most a ceiling can be overshot by is *N* sessions' own
  budgets, not one. That is acceptable, but the setting's description should say so.
- **The model provider's rate limits.** *N* sessions at once is *N* times the request rate. A provider
  that answers with rate-limit errors would end sessions as `ERROR` today. The default of 4 should be well
  within any paid tier; consider retrying a rate-limited call before failing the session.
- **Database connections.** Each session reads and writes attempts, turns and corpus rows. Four at once is
  well within the connection pool, but the setting should not be unbounded.
- **Ordering.** Sessions are taken oldest first today, and a learner's streams are deferred in order. Nothing
  depends on sessions *finishing* in that order: each learner is carried by one session at a time.
- **Logging.** The "Carried on N attempt(s)" message should still count every session in the pass.

## Tests

- Beside the existing worker tests (`scenario/TestScenario30DeferredWorker`): with concurrency 4 and six waiting sessions whose
  advisors block until released, four run at once, and the other two start as the first finish.
- The same with concurrency 1: sessions run strictly one after another, as today.
- Two waiting sessions for the **same** learner: only one is carried in the pass; the other is left for
  the next.
- A session that throws does not stop the others, and is closed as `ERROR` as it is today.
- `wakeSuperseded` runs once, after every session has finished.
- A scenario test in which two feeds learn at once with different streams, and each feed's stylesheet sees
  its own stream's year through `stroom:format-date`. This is the check that pipeline scopes are not shared.

## Size

About 80 lines of main code and 150 of tests:

- `LearningFlowConfig`: the setting, its description and validation, about 20 lines.
- `DeferredLearning` and `DeferredWorker`: the executor, a scope and `Stage` per session, waiting for the
  pass, about 60 lines.
- Tests: most of it is the blocking advisor and the scenario with two streams.

## As built

*2 December 2026.* Built as proposed, with these differences and additions:

- **`SessionScope`** (`stage/SessionScope.java`) is how the worker gets a stage per session. On a node,
  `DeferredLearning` runs each session through `TaskContextFactory.childContextResult`, which already
  opens a fresh pipeline scope and runs the child as the user it was created under. So each session is a
  child task of the job in the server tasks list, runs as the processing user, and has its own error
  receiver, `PipelineStreamHeld` and fragment runner. The wrapped work is created on the pass's thread,
  so it keeps that thread's user. The pass itself no longer opens a pipeline scope; the sweep after it
  (`wakeSuperseded`) runs through the same scope, on the pass's thread.
- **Concurrency** is bounded by a semaphore in `DeferredWorker.advance`, taken before each session is
  handed to the executor. The executor is Stroom's thread pool *Learning Flow Deferred Learning*. Sessions
  still start oldest first, and the pass waits for all of them. An exception stays with its session, as
  before; an `Error` (out of memory, or the dying node of `TestScenario58`) stops new sessions starting and
  is thrown from the pass once the running ones have finished.
- **One session per learner per pass**, and an attempt in both the awaiting and lapsed lists is taken once.
  In practice a learner has only one open session, so this is defensive; the in-memory attempts store
  can't produce two, so it has no test.
- **`deferredLearningConcurrency`**: default 4, at least 1, at most 32. `DeferredLearning` logs a warning
  when `deferredLearningBatchSize` is smaller.
- **Retrying a refusal for load** (`element/ModelBackoff.java`). `ModelAdvisor` makes a call again after
  15, 30, 60 and 120 seconds when the provider refuses it with 429 (langchain4j's `RateLimitException`),
  503 or 529 (Anthropic's overloaded); anything else is thrown at once. The waits total 3¾ minutes, inside
  the 10-minute claim lease.
- **The time budget leaves the waits out.** `Advisor.millisWaited()` is new (`HeartbeatingAdvisor` and
  `RecordedAdvisor` pass it on), and the conversation's time budget subtracts it, so a session isn't parked
  for running out of time because the provider was busy.

**Tests:** `TestDeferredLearningConcurrency` (four of six at once and the rest after; one at a time with a
concurrency of 1; a failing session doesn't stop the others; a concurrency of 0 is refused),
`TestModelBackoff`, a retry case in `TestModelAdvisor`, and a budget case in `TestConversation`.
**Not tested:** the stylesheet of each of two feeds learning at once seeing its own stream's year. That
depends on `childContextResult` giving each session its own pipeline scope, which only runs on a node;
the in-memory harness uses `StreamHeld.NONE`. Check it on the dev instance.

**On the dev instance**, to learn 15 feeds at once, set `deferredLearningConcurrency: 15` and
`deferredLearningBatchSize: 15` (or more).

## Not proposed

- **Asking the model from the processing task.** It would make the first stream of a feed learn without
  waiting for the job, but it would put slow, paid model calls back into stream processing, which the
  deferred design exists to avoid.
- **A shorter job frequency.** The job already runs every minute; the time goes in the sessions, not
  between passes.
