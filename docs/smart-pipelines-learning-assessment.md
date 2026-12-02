# Smart Pipelines: how well do they learn?

*2 December 2026 · for the whole team · drawn from six learning runs on the development instance between
26 November and 2 December*

## In short

Smart Pipelines (the *Learning Flow* code) can learn a working translation for most feeds it is given,
quickly and cheaply, and the translations are right for the records they were learned from. They are not
yet safe to serve unattended, for three reasons:

1. **A translation is right for its sample, but often wrong for anything new.** When a record holds a
   value the sample did not contain, a third of translations write a valid event that says something
   false, such as a password change recorded as a successful logon.
2. **The same feed learned twice gives a different translation, with different faults.** Fixing a fault
   in one run does not mean it stays fixed in the next.
3. **The scores do not tell a good translation from a bad one.** Every draft in the last three runs
   scored 1.0 (one scored 0.984), including the two we rate Poor.

A person approving a draft therefore cannot rely on the score, and needs to check what the translation
does with values its sample did not hold. Until the checks below are built, we recommend review mode for
every Smart Pipeline and approving only feeds that are known to carry nothing beyond their sample.

## What was tested

- **15 feeds** from the scenario folder
  (`stroom-learning-flow/stroom-learning-flow/src/testFixtures/resources/stroom/learningflow/scenario/`),
  covering the common shapes: CSV with and without multi-line fields, fixed-width text, Apache access
  logs, syslog in both RFC forms, Linux audit logs (raw and `ausearch -i`), netfilter firewall logs,
  Windows Security event XML, other nested XML, JSON documents and JSON lines, and OpenTelemetry traces.
- **One Learning Flow document**, *Smart Pipelines MCP*, on the *Standard* set of checks, in review mode
  (nothing serves until a person approves it), targeting event-logging 4.1.0.
- **One model**, `claude-sonnet-5-5`.
- **Six runs on the same data.** Between runs the learning was wiped and the same streams learned again.
  The last three runs (1 and 2 December) used the same code apart from one change to how sessions are
  scheduled, so their differences come from the model, not from us.
- **How the drafts were judged.** Every learned parser and XSLT was run outside Stroom (Stroom's real Data
  Splitter parser, Saxon, the event-logging schema) over its sample and over hand-written records the
  sample did not hold, and compared with hand-written reference answers where we have them.

## How good are the translations?

The latest run (2 December), feed by feed:

| Rating | Feeds |
|---|---|
| **Poor**: don't approve | gateway-audit (users given as attributes are lost), csv-mixed (the first row is lost and the whole stream is one record) |
| **Acceptable with gaps** | netfilter, fixed-width, otel-traces, auditd, auditd-ausearch, apache-access, nested-audit, windows-security, syslog |
| **Good for the sample** | records-json, records-jsonl, csv-multiline, nested-entries |
| **Sound** | none |

### What it does well

- **It learns almost everything.** In the last three runs every feed reached a draft and nothing was
  given up. One (gateway-audit, run 6) was parked for running out of time and finished once given more.
- **Parsing is the strong point.** Record boundaries are right on almost every feed, including multi-line
  quoted CSV, fixed-width columns, Apache's escaped fields and `ausearch -i` values with spaces.
- **The output is valid event-logging** for every record the sample held.
- **It is right for the sample.** Where we have reference answers (CSV, fixed-width, syslog, Windows,
  JSON), the drafts make the same events as the reference on time, user, action, outcome and device.
- **It is now fast.** Since 2 December a node learns several feeds at once: all 15 feeds took 6 minutes,
  where they took 22 to 25 one after another. Most feeds learn in under a minute.
- **It is cheap for simple feeds.** CSV, JSON, syslog and fixed-width feeds cost 13,000 to 40,000 tokens
  each.

### Where it falls short

- **Values the sample did not hold.** This is the commonest serious fault. Across the 15 feeds in the
  latest run, an unseen value was:
  - declared skipped, which is what we want, in 5 feeds;
  - written as an invalid event, which the pipeline's Schema Filter refuses, in 5 feeds;
  - written as a **valid event that says something false** in 5 feeds. Examples: a fixed-width `CHGPASS`
    line becomes a successful logon; a JSON `password_change` becomes a logon; a firewall `REJECT` rule
    becomes Permit; an unknown gateway record becomes a "View".
- **Who did it is often guessed.** The machine account rather than the person (Windows, in some runs),
  the user an Apache client claimed rather than one who was authenticated, a database user as the person
  behind a trace, `root` for an unknown account (auditd).
- **Failures recorded as successes.** A denied or failed login is recorded as a successful logon in two
  XML feeds in every run; a crashed process was a success in two runs.
- **Detail lost or put in free text.** Firewall packet detail, trace status (a failed span looks the same
  as a successful one), session IDs and identifiers that have proper event-logging elements are dropped or
  only written into `Description`.
- **Some faults are structural and come back every run** (see below).

## Issues that recur every time

These have a cause in how Learning Flow works, not in the model's luck, and no run has avoided them.

| Issue | Feeds | Why it happens |
|---|---|---|
| **Records the model never saw** | gateway-audit, six runs out of six | The model is shown the first 8 KB of a stream. The second kind of record starts at byte 11,442, so it is never shown, and the translation can't handle a form it has never seen |
| **One event per line instead of per audit event** | auditd, auditd-ausearch | An audit event spans several lines. The transform sees one record at a time, so only the parser could group them, and nothing asks it to |
| **The checks trust the parser** | csv-mixed | A parser that makes the whole stream one record, and drops a row, passes: completeness compares events with the parser's own record count |
| **The first transform fails the schema** | two feeds in three | The first candidate usually omits event-logging's required `EventSource/Device`. Fixing it costs a whole extra round, about a third of a session's tokens |
| **What a value it wasn't shown becomes** | most feeds | Nothing in the checks looks at the fallback branch, so the model writes whatever fallback it happens to choose |

## Things that are not consistent

The last three runs used the same code, data, model and checks, so whatever changes between them is
chance. Almost everything does.

- **Every draft is different every run.** In the latest run, all 15 XSLTs and all 8 parsers differed
  from both earlier runs.
- **Faults come and go.** Between the fifth and sixth runs, 7 feeds got better, 3 got worse and 5 changed
  without being clearly better or worse. For example:
  - csv-multiline declared an unseen action skipped in run 4, made it invalid in run 5, and skipped it
    again in run 6;
  - fixed-width went from an invalid event to a valid false logon;
  - netfilter fixed its ICMP port fault but dropped all packet detail and marked port scans as Permit
    again;
  - Windows named the person as the user in run 4, the machine account (`WS01$`) in run 5, and the
    person again in run 6.
- **The two JSON feeds swapped faults.** In run 5 records-json turned an unknown record into a false
  logon and records-jsonl made it invalid; in run 6 it was the other way round.
- **Cost varies widely.** The same 15 feeds cost 1.33, 1.12 and 1.51 million tokens in the last three
  runs. netfilter alone ranged up to half a million.
- **Event shapes change.** The same records were a `Process/Execute` in one run and a `View` of an object
  in the next (traces), `File` in one and `Document` in another (CSV, nested XML).

What this means in practice: **one run tells us nothing about whether a change to Learning Flow helped.**
A fix that "worked" in one run may simply have been a lucky draw.

## What the scores don't say

- Every draft in the last three runs scored 1.0, apart from csv-mixed at 0.984, which is one of the two
  Poor ones.
- The score measures whether the output is valid, complete and consistent with the sample. It says
  nothing about records the sample did not hold, and nothing about whether a valid event is true.
- So a score of 1.0 means "works on what it was shown", nothing more.

## Using Smart Pipelines today

- **Keep every Learning Flow document in review mode.** Don't use automatic promotion.
- **Don't approve gateway-audit or csv-mixed** as they are.
- **Before approving any draft, check its fallback.** Open the XSLT and look at the `xsl:otherwise`
  branches: a declared skip is safe, an invalid event is caught by the Schema Filter, a valid event with a
  hard-coded action (`Logon`, `View`, `Permit`) is not.
- **Approve only feeds you expect to carry nothing beyond their sample**, or watch the Error streams after
  approving.
- **If a feed mixes record kinds**, make sure the stream it learns from shows every kind in its first
  8 KB, or raise the document's sample size limit (`sampleSizeLimit`, 8,192 characters by default).

## What we are doing about it

In the order we plan to do them (details in
[learning-flow-translation-review.md](learning-flow-translation-review.md), *The way forward*):

1. **Done (2 December): sessions run in parallel.** A run takes 6 minutes, so repeated runs are now
   practical.
2. **Repeat runs, scored automatically.** Learn each feed three times and score every draft against
   reference answers and records the sample didn't hold, so that a change is judged on its average, not
   on one draw.
3. **Better question text.** Tell the model event-logging's required skeleton, that a value it wasn't
   shown must be declared skipped, who the user of an event is, and to group multi-line records in the
   parser.
4. **A fallback check.** Re-run each candidate with its branch-deciding values replaced by unseen ones,
   and require a declared skip, while the model can still fix it.
5. **Sample every kind of record**, not just the first 8 KB, starting with an experiment on gateway-audit.
6. **Count what reaches the output**, so a parser that swallows rows no longer passes.
7. **An automated review for the approver.** A model reads each passing draft against the sample and
   unseen values, as this review did by hand, and shows its findings beside the draft.

## Further reading

- [learning-flow-translation-review.md](learning-flow-translation-review.md): every run in detail, feed
  by feed, and the proposed code changes.
- [learning-flow-deferred-learning-concurrency.md](learning-flow-deferred-learning-concurrency.md): the
  parallel sessions built on 2 December.
- [smart-pipelines/learning-flow-demo-evaluation.md](smart-pipelines/learning-flow-demo-evaluation.md):
  the earlier evaluation of the demo feeds (16 and 17 November).
