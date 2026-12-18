# Smart Pipelines: an operator's guide

*Written 18 December 2026 · branch `ai_translations_server_mapping_language` at `41b7aee7fa` · every setting,
default, job name and state below was read from the code on that date*

This is for the person who has to run a Stroom with Smart Pipelines in it: set one up, watch it, and know
what to do when it stops. It does not explain how the learning works — for that read
[how it works](learning-flow-how-it-works.html) and the [code structure](learning-flow-code-structure.md).

> **Read this before anything else.** This feature has not been released, and the
> [security review](learning-flow-security-review.md) has 28 open findings, two of them rated Critical when it
> was written. Samples of the data being translated are **sent to the model provider and are not redacted**.
> Until the delivery plan's Track 3 is done, run this only on a non-production instance, with data that may
> leave the deployment. The rest of this guide assumes you have accepted that.

## 1. What has to exist before anything learns

Five things, in this order. Four are ordinary Stroom documents.

| # | What | Notes |
| --- | --- | --- |
| 1 | **A model document**, naming the provider's endpoint and the credential to authenticate with | The credential is a Stroom credential document. The demo content names `claude-sonnet-5-5`; which model you use changes the results materially |
| 2 | **A target schema** — an `XMLSchema` document | A Learning Flow names exactly one. A new document starts on the latest event-logging installed. Anything other than event-logging describes itself to the model from its own XSD |
| 3 | **A Learning Flow document** | The settings everything learns under: the model, the target schema, the checks, the budgets, the mode. See §3 |
| 4 | **A pipeline holding the Smart Pipeline element**, in the parser position | Its properties are in §2 |
| 5 | **A processor filter** on that pipeline, for the feed | Ordinary Stroom. Without it nothing is processed and nothing is learned |

Learning is **off** until you turn it on: a new Learning Flow has `learningMode` = **Disabled**.

## 2. The Smart Pipeline element's properties

| Property | What it does | Default |
| --- | --- | --- |
| *Learning Flow* | The Learning Flow document that governs this stage | — (required) |
| *Reprocess with the original fragment* | Process each stream through the fragment that produced it before, rather than the current one | `false` |
| *Time zone* | The zone that timestamps carrying no offset are read in, e.g. `Europe/London` | Unset. Resolution order is the stream's `TimeZone` header, then this property, then UTC |
| *Learned folder* | Where what this stage learns is written, e.g. `Feeds/DOOR-ACCESS` | Unset — beside the pipeline |
| *Learned name* | The name given to what it learns | Unset — the pipeline's name |

## 3. The Learning Flow document's settings

These are the ones that decide behaviour and cost. The defaults are deliberate and safe; changing them is
how you make it less safe.

| Setting | Default | What it means |
| --- | --- | --- |
| `learningMode` | **Disabled** | Nothing is learned until this is Automatic. A stream with nothing to serve it is deferred and waits |
| `promotionMode` | **Review** | A person approves each translation before it serves. *Automatic* needs the `Approve Smart Pipelines Automatically` permission (§8) |
| `transformLanguage` | **XSLT** | The model writes the stylesheet. *Mapping* has it write a validated JSON mapping that Stroom compiles instead. The code's own note says XSLT remains the default "until the mapping language has been measured in live runs" |
| `checks` | the **Standard** preset | Each check is Off, Advice or Gate. *Lenient* has no model review and no outcomes check, and the 15 December runs found its worst faults there |
| `relearnThreshold` | `0.8` | Below this rolling score, a serving binding is flagged to be learned again. Set below the passing thresholds so a binding that only just passed is not flagged at once |
| `maxAttempts` | `5` | Learning sessions before the learner gives up |
| `attemptBudgetMs` | `60000` (1 minute) | Time budget for one carrying of a session |
| `tokenBudget` | unset | Tokens one session may spend |
| `spendTokensPerHour`, `spendCallsPerHour` | unset | Per-document ceilings, on top of the cluster ones in §4 |
| `maxDeferralAgeMs` | `86400000` (24 hours) | Past this, a waiting stream is shown as *raised*. It goes on waiting; nothing acts on it |
| `sampleSizeLimit` | `8192` bytes | How much of a stream the model is shown. **This is the data that leaves the deployment** |
| `heldOutFraction` | `0.2` | The share of records kept back from learning to test the result on |
| `minRecordsToLearn` | `10` | Fewer records than this and it will not learn |
| `regressionCap` | `100` | The most entries kept in the regression corpus |
| `maxReviewFailures` | `2` | How many times the reviewing model may object before the session stops going round again |

## 4. Node and cluster configuration

Under `learningFlow` in the Stroom configuration (`LearningFlowConfig`).

| Property | Default | What it does |
| --- | --- | --- |
| `spendTokensPerHour` | `30,000,000` | The most tokens **every Smart Pipeline on the cluster** may spend between them in an hour. Past it, no new session opens and streams wait, saying which ceiling was hit and that it clears when the hour rolls. A session already running finishes |
| `spendCallsPerHour` | `1,000` | The same, for questions put to a model |
| `deferredLearningBatchSize` | `10` | Attempts one pass of the worker takes |
| `deferredLearningConcurrency` | `4` (max 32) | How many of them run at once |
| `sessionLease` | `10 minutes` | How long a node's claim on a session lasts from its last turn. A node that dies releases its sessions after this |
| `attemptRetention` | `90 days` | How long a finished session's record is kept |
| `bindingCache`, `learnerStateCache` | — | Per-node caches the serving path reads on every stream |
| `db` | — | The database holding all runtime state |

**For a first deployment, lower the two spend ceilings.** 30M tokens an hour is a very large allowance; the
whole 15 December measurement series — 162 learning sessions across 18 formats — used 39.5M tokens in total.

## 5. The scheduled jobs

Two, both visible in Stroom's Jobs screen.

| Job | Schedule | What it does |
| --- | --- | --- |
| **Learning Flow Deferred Learning** | every `1m` | Carries on the attempts that are waiting for the model. A processing task never asks the model: it defers its stream, and this job does the learning. **If this job is disabled or failing, nothing is ever learned and streams simply accumulate as deferred tasks** |
| **Learning Flow Attempt Retention** | daily at midnight | Removes the record of attempts that finished longer ago than the retention period, and their turns; marks the learning of deleted pipelines and forgets it once it has been deleted longer than the retention period |

## 6. Where you watch it

| Screen | Reached from | What it shows |
| --- | --- | --- |
| **Smart Pipelines** | Monitoring menu | Every learning pipeline you may view, with its state |
| **Learning Status** | A pipeline's tabs, or from the Smart Pipelines screen | One pipeline's learning: the session, the conversation with the model, the evidence, the streams waiting, and the actions you can take |
| **Quality Assurance** | A pipeline's tabs | How much that learner has translated per day, and sample records beside what they became |
| **Approve** | Learning Status, when a draft is waiting | The draft, what the checks said, and the record-by-record review |
| **Setup** | The Learning Flow document | The approach, the checks and the flow |
| **Stepper** | Stepping a pipeline with a Smart Pipeline element | A stage pane in place of the code pane, saying what the stage decided |

### What a learner's state means

| State | Meaning |
| --- | --- |
| *Serving* | It has a translation and is using it. The everyday state |
| *Learning* | A session is running |
| *Waiting for a person* | It needs you: usually a draft to approve, or a parked session |
| *Given up* | It will learn no more, and streams it cannot serve will error, until someone sends it back |
| *Learning off* | `learningMode` is Disabled |

### What a session's status means

*In progress*, *Awaiting model*, *Awaiting review*, *Parked*, *Promoted*, *Rejected*, *Retracted*,
*Abandoned*, *Error*.

## 7. When something is wrong

Every stopped run carries a **stop report**: an error line, details, and suggestions the screen offers as
buttons. Read that first — it is built for exactly this. The causes it can give are `STEP_SPENT`, `STEP_RULE`,
`STEP_FAILED`, `FALLBACK_MISSING`, `TIME_BUDGET`, `TOKEN_BUDGET`, `MODEL_TIMEOUT`, `MODEL_UNREACHABLE`,
`MODEL_REFUSED`, `NO_MODEL` and `SETUP`.

| Symptom | What it usually means | What to do |
| --- | --- | --- |
| Streams are piling up and nothing is learning | The Deferred Learning job is off, failing, or no model is reachable | Check the job in the Jobs screen; check the stop report for `NO_MODEL` or `MODEL_UNREACHABLE` |
| A run is **parked** | It stopped for a person: out of budget, or its flow sent it there. It keeps its claim and its streams go on waiting | On Learning Status: *grant* more tokens or time for that session alone, answer the question yourself, or give guidance. See [learning-flow-paused-runs.md](learning-flow-paused-runs.md) |
| `TOKEN_BUDGET` or `TIME_BUDGET` | The session reached the document's budget | Grant more for this session, or raise the document's budget if it is routinely too small |
| Streams wait, saying a ceiling was hit | A cluster or per-document spend ceiling in §3 or §4 | It clears when the hour rolls. If it keeps happening, something is spending more than you intended — look at which learner |
| A learner has **given up** | It reached `maxAttempts`, or someone gave up on it. Streams it cannot serve now **error** | Decide why it could not learn the feed, then *relearn* to send it back |
| A draft has been waiting a long time | `promotionMode` is Review and nobody has approved it | Approve or reject it on Learning Status. Nothing serves until you do |
| A stream is shown as **raised** | It has waited longer than `maxDeferralAgeMs` | Nothing acts on this automatically. It is a prompt for you to look |
| A translation is serving but getting things wrong | Its rolling score may not have fallen below `relearnThreshold` | Use *improve*, or review the records and mark what is wrong, then *relearn* |
| A feed's format changed and nothing noticed | Known gap: what a parser drops is reported on the error stream but judged by nothing | Mark the learner to relearn by hand |

### What you can do to a learner, from Learning Status

*Approve*, *reject*, *grant* (tokens or time, for one session), *exhaust*, *improve* a serving translation,
*retract* one, add or delete *guidance*, review records and *revise*, *relearn*, and *give up*.

Guidance is a message you leave for a learner; it is carried into every later question it asks the model.

## 8. Permissions

- Approving one translation needs **EDIT on its pipeline**.
- Setting a Learning Flow to promote **automatically** needs the application permission **Approve Smart
  Pipelines Automatically**. The permission's own description is explicit about why: "this approves every
  future one, for every feed the Learning Flow serves, so it is the wider act." Switching back to Review does
  not need it.

Be aware, when granting these, that the security review found the cross-document lists show learning for
pipelines a user cannot view (finding 9), and that stored model answers are readable without View Data
(finding 11). Both are open.

## 9. What leaves the deployment

For every learning session, up to `sampleSizeLimit` bytes (8 KiB by default) of the stream being learned are
sent to the model provider's endpoint, **unredacted**. So are the records quoted back as feedback when a
check fails, and the records a person marks as wrongly translated. Guidance you type is sent too.

There is at present **no control over which feeds may go to which model endpoint** (security review finding
24, open). Decide this by policy and by which feeds you point at a Smart Pipeline, because the software will
not stop you.

## 10. What this guide cannot yet tell you

Said plainly, so nobody assumes otherwise:

- **There is no alerting.** Nothing raises an alarm when a learner gives up, a backlog builds, or spend runs
  high. You find out by looking at the Smart Pipelines screen.
- **There are no capacity or sizing figures.** How many learners one node can carry, and what the deferred
  task population does to a filter's budget at scale, have not been measured. The module's `ISSUES.md` records
  this as waiting on a real-scale trial.
- **Cost per feed is not predictable.** The same sample and preset cost up to 6.5 times as much in one run as
  in another in the 15 December series; the median spread was 1.7 times.
- **No backup or restore procedure has been written** for the 13 tables of runtime state, nor what happens to
  learned content if they are lost while the fragments remain.
- **The demo content pack is not safe to copy as it is.** It promotes automatically and does not use the
  Strict checks. See the [demo proposal](2026-12-16-demo-proposal.md).
