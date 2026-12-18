# XSLT against the mapping language: run LF12-18-CMP

*18 December 2026 · branch `ai_translations_server_mapping_language` at `41b7aee7fa` · 22 samples learned
both ways on one build, one model and one preset*

## Why this run exists

Run LF18N (8 December) learned 13 samples both ways and graded XSLT the clear winner: 11 good, 1
acceptable, 1 poor, against Mapping's 5 good, 5 acceptable, 3 poor. That result has been the main
evidence for keeping `transformLanguage` on XSLT by default.

It had a flaw. Its Mapping pipelines were **approved and served**, so they were judged on what they
actually wrote over whole streams; its XSLT pipelines were **drafts that never served**, judged partly
by inferring what the stylesheet would have done. The comparison flattered XSLT. The three measurement
series that followed (10, 11 and 15 December) were all learned as XSLT, so the current performance
baseline does not cover Mapping at all.

This run fixes that: **both arms promote automatically, serve whole streams, and are graded from their
served output.** Nothing is inferred.

## Method

| | |
|---|---|
| Samples | the 18 of the 15 December baseline, plus 4 written for this run |
| Arms | XSLT and Mapping, 22 each, 44 sessions |
| Held constant | model (`LLM Model Haiku`), preset (**Strict**), target schema, promotion (Automatic) |
| Varied | `transformLanguage` only |
| Judged on | the served `Events` stream, read against the raw input |

Both arms' pipelines inherit one of two template pipelines with no overrides, so all 22 pipelines of an
arm are identical by construction rather than by 44 payloads being typed correctly.

The 18 existing samples are read **in place** from the `LF12-15-F-*` feeds rather than copied, so they
are provably the same bytes the 15 December baseline used. The 4 new samples were uploaded and verified
by byte count against the local files. (A first upload of `VPN_CONCENTRATOR` HTML-escaped its angle
brackets; it was caught by reading the stream back, discarded, and the sample re-uploaded. That is why
the other 18 are read in place.)

**The four new samples each target a weakness LF18N found**, and the criteria for each were written into
`expectations.md` *before* the run, so the grading could not drift to fit the results:

| New sample | Targets |
|---|---|
| `PROXY_SQUID` | a result code the sample holds once (XSLT guessed unknown codes); epoch-millisecond times (XSLT hard-coded time patterns) |
| `MAINFRAME_RACF` | a surrogate request where actor ≠ subject (Mapping wrote root for both sides of `sudo`) |
| `DB_AUDIT_XML` | nested `<Bindings>` under each entry (Mapping lost NETFILTER's embedded packet) |
| `VPN_CONCENTRATOR` | three different words for failure; a code seen once; prose lines mixed with key=value |

## What completed

39 of 44 sessions served. Five did not: `CEF` both arms, `MAINFRAME_RACF` XSLT, `APP_MULTILINE` Mapping
and `NETFILTER` Mapping. These are **parked**, not merely awaiting approval, so approving the held
drafts did not release them; `CEF` Mapping parked for a reason that matters more than the scoreline
(see *The Literals gate*).

| Sample | XSLT | Mapping | |
|---|---|---|---|
| APACHE_ACCESS | 35 | 35 | |
| APP_MULTILINE | **1** | — | XSLT: whole log as one event |
| AUDITD | **8** | **23** | Mapping: split by line, actor lost |
| AUDITD_AUSEARCH | 27 | 27 | |
| CEF | — | — | both parked |
| CSV_MIXED | 6 | 6 | |
| CSV_MULTILINE | 20 | 20 | |
| DB_AUDIT_XML *(new)* | 12 | 12 | |
| FIXED_WIDTH | 30 | 30 | |
| K8S_AUDIT | 10 | 10 | |
| MAINFRAME_RACF *(new)* | — | 21 | |
| NESTED_AUDIT | 8 | 8 | |
| NESTED_ENTRIES | 3 | 3 | |
| NETFILTER | 30 | — | |
| NGINX_ERROR | 17 | 17 | |
| PROXY_SQUID *(new)* | 22 | 22 | |
| RECORDS_JSON | 12 | 12 | |
| RECORDS_JSONL | 12 | 12 | |
| SSHD_AUTH | 36 | 36 | |
| SYSLOG | 20 | 20 | |
| VPN_CONCENTRATOR *(new)* | **18** | **20** | XSLT: 2 dropped by the parser |
| WINDOWS_SECURITY | 15 | 15 | |

## Result 1: neither language lost a record on 17 of the 19 samples where both arms ran

Where both arms completed, the event counts match each other and match the record count:

APACHE_ACCESS 35, AUDITD_AUSEARCH 27, CSV_MIXED 6, CSV_MULTILINE 20, DB_AUDIT_XML 12, FIXED_WIDTH 30,
K8S_AUDIT 10, NESTED_AUDIT 8, NESTED_ENTRIES 3, NGINX_ERROR 17, PROXY_SQUID 22, RECORDS_JSON 12,
RECORDS_JSONL 12, SSHD_AUTH 36, SYSLOG 20, WINDOWS_SECURITY 15.

Two diverged: `VPN_CONCENTRATOR` (XSLT 18 against Mapping 20) and `AUDITD` (XSLT 8 against Mapping 23).
One goes against each language, and both are serious. They are the heart of this report.

## Result 2: each language produced a *poor* result, for different reasons

LF18N's headline was that Mapping loses things and XSLT does not. That is not what happened here. Each
language produced at least one translation a security analyst would be misled by — XSLT twice, Mapping
once, on three different samples.

### `APP_MULTILINE` XSLT wrote the whole 17-record log as one event

One event. The entire log body sits inside a single `<Description>` of a `Process/Startup` event.
Invisible as events: a failed login for `mallory`, a failed login and lockout for `alice`,
`Role ADMIN granted to user=carol by user=dave`, a CSRF rejection, and `User erin deleted by user=dave`.
An analyst querying for a failed login or a privilege grant finds nothing.

This is fault 3 of the [15 December report](2026-12-15-learning-performance.md) — "a whole log read as
one record" — reproducing in the **XSLT** arm under **Strict**, the preset whose yield gate refused that
shape in all three December runs. Grade: **poor**.

### `VPN_CONCENTRATOR` XSLT lost 2 of 20 records at the parser, and served the stream anyway

18 events against Mapping's 20. The error stream says it plainly:

```
[Learning Flow] INFO: Served by "LF12-18-VPN_CONCENTRATOR-EVENTS XSLT learned"
[1:18:1 dsParser] ERROR: Expressions failed to match all of the content provided by group ...
unmatched content: [<131>Sep 22 00:00:25 vpn01 vpnd[2201]: Configuration changed by secoff01: ...]
```

The learned parser handles the 17 `key=value` lines and drops the prose ones. Pre-registered
expectation 8 — "`Configuration changed by secoff01` must be an event naming secoff01" — **failed**.
Mapping wrote all 20, handling both line shapes.

**The stream was served regardless.** This is the gap recorded in
[learning-flow-parser-drift-not-detected.md](learning-flow-parser-drift-not-detected.md) and `ISSUES`
item 2, demonstrated live: what a parser drops is reported on the error stream but judged by nothing,
because the record bar judges records and these never became records. Grade: **poor**.

### `AUDITD` Mapping split the log by line and separated the actor from the action

The counterweight, and just as serious. The sample is 23 lines but only **8 audit serials**: each serial
is one logical event spread over several lines (`SYSCALL` + `EXECVE` + `CWD`, or `USER_LOGIN` +
`USER_START`).

- **XSLT wrote 8 events — correct.** Serial 20001 comes out as a single event: `Command=cat`,
  `Arguments=/etc/hosts`, `User/Id=erin`, `ProcessId=4001`, `SessionId=11`. The user comes from the
  `SYSCALL` line and the command from the `EXECVE` line, joined by serial. This is exactly what the
  6.7 work of 14 December built.
- **Mapping wrote 23 events — one per line.** Its `EXECVE` event for the same serial carries
  `Command=cat`, `Arguments=cat /etc/hosts` and **no `<User>` at all**, because the user was on the
  `SYSCALL` line, which became a separate event.

So an analyst cannot tell who ran `cat /etc/hosts`, and anyone counting executions is wrong by roughly
three times. This is the "who did what to whom" weakness LF18N found in Mapping, reproducing. Grade:
**poor**.

## Result 3: where both arms are correct, they lose different things

On the samples graded in depth, both got **every outcome and every timestamp right** — including
epoch-with-milliseconds (`1758499081.412` → `2025-09-21T23:58:01.412Z`, checked against `date -u`),
`+01:00` offsets, and the missing-year case. The difference is which fields survive as structure rather
than as prose.

| Sample | Better | Why |
|---|---|---|
| `PROXY_SQUID` (new) | XSLT | writes `Destination/Device/HostName` and its IP; Mapping leaves the destination host only in free text |
| `DB_AUDIT_XML` (new) | Mapping | writes `View/Document/Name` for the object and splits DB user from OS user into `User/Id` and `User/Name`; XSLT buries both in `Description` |
| `SYSLOG` | Mapping | keeps the raw `Accepted`/`Failed` discriminator as `TypeId`, plus syslog priority and pid; XSLT collapses `TypeId` to a constant and drops both |
| `K8S_AUDIT` | tie | identical in meaning on the records checked |

Each arm also loses a different thing systematically: XSLT tends to collapse `TypeId` to a constant,
losing the raw code as a queryable field; Mapping tends to leave structure in `Description`.

### A systematic XSLT fault: the feed name written as `System/Name`

Seen on two independent samples — `DB_AUDIT_XML` (`LF12-18-DB_AUDIT_XML-EVENTS`) and `SYSLOG`
(`LF12-15-F-SYSLOG-EVENTS`). The Stroom feed name is an artefact of where the data landed, not anything
the data says. Mapping wrote `"Database audit"` and `"SSH gateway syslog"` in the same two places. This
is the same family as the invented-`Environment` fault of 15 December, and worth fixing whichever
language is chosen.

## Result 4: the Literals gate structurally penalises the mapping language

This is the most consequential finding, and it means **the Strict comparison is confounded**.

`CEF` Mapping spent 492,984 tokens, had all three answers refused by one gate, and parked. The gate is
`LITERALS` — "No data written into the translation" — scoring **0.0 against a threshold of 1.0**.

Traced through the code:

1. `MappingCompiler` turns **each table into an `if … else if … else` chain**
   (`MappingCompiler.java:44,143`). Every row's match value becomes a quoted literal in an XPath test.
   A mapping's whole purpose is that every code the sample holds gets a table row, so a mapping
   necessarily carries far more literals than a hand-written stylesheet.
2. `LearnedStylesheetCheck.literals()` collects the scan's literals **plus every quoted string inside
   every expression**, so every table row's value reaches the check.
3. `LiteralsScorer.said()` fails a literal that equals one of the stream's headers (Feed, Environment,
   System, Type …) **or matches `YEAR = (19|20)\d{2}`** — any four-digit number beginning 19 or 20.
4. `LiteralsScorer.score()` is **all-or-nothing**: one match anywhere gives **0.0**, not a proportion.
5. `CheckPreset` makes LITERALS **advice** under Lenient and Standard but a **gate** under Strict.

So one four-digit value in one table row — a CEF signature id, a port, a byte count, a version — zeroes
the candidate, and Strict refuses it outright. Three times, and the run parks.

`LiteralsScorer` has **no awareness of mappings**: no mention of mapping, table or embedded anywhere in
the file. It was written for hand-written stylesheets.

The code's own comments concede the risk. `CheckPreset.java:111` says the check "has not yet proved it
gives no false failures"; the scorer's javadoc says it "should prove itself on real feeds before it is
allowed to refuse candidates". Strict lets it refuse anyway.

**Consequence.** Mapping had 13 of 22 sessions held or parked against XSLT's 8. Some of that gap is this
check, not translation quality. Any conclusion that "Mapping does worse under Strict" — from this run or
from LF18N — must be read with that in mind.

### Fixes, in order of preference

1. Make the literals comparison **proportional** rather than all-or-nothing, so one suspect literal does
   not zero a candidate.
2. **Exempt a mapping's table match-values.** They are declared data, not the hidden constant the check
   exists to catch.
3. Failing either, make LITERALS **advice under Strict too**, as its own comment argues, until it has
   been measured.

## Result 5: under Strict, roughly half of all drafts need a person

21 of 44 sessions were held for a person rather than promoting automatically — 13 Mapping, 8 XSLT. That
is a fact about the Strict preset worth knowing independently of the language question: it bears on how
often a reviewer is interrupted, and on whether automatic promotion is ever safe.

It also produced a **silent stall**. From 13:06 to 14:10 the run did no work at all: no events, no
errors, no parked-run alert, and a perfectly healthy processor still polling every filter. Nothing in
Stroom showed a problem; 21 feeds simply went untranslated. This is the "no alerting" gap of
[the operator guide](learning-flow-operations.md) §10, made concrete.

## Result 6: does new data trigger a relearn?

Asked separately, and traced through the code. The short answer: **sometimes, and the cases where it
does not are the ones that matter.**

### What judges a record while it is being served

`Judging.recordBar` keeps only the checks whose `judgesRecords()` is true: **CONFORMANCE, QUALITY,
RULES, TIMES, LITERALS** (`shared/Check.java:34-38`). `MARKERS`, `UNSEEN`, `GAPS`, `COVERAGE` and
`COMPLETENESS` are all false, so **they never judge a served record**. Of the five that do, only
CONFORMANCE is a gate under Standard. So in the ordinary case a served record is judged on little more
than "does it validate against the schema".

### The five paths

| What arrives | Relearn? |
|---|---|
| **An unseen value, Mapping** | **Yes.** `MappingCompiler.event` wraps every event in `xsl:choose` and emits `<Unexpected reason="table X has no row for …"/>` when a table matches nothing. `RecordGate` turns that into `DeclaredSkips.unexpectedVerdict`, a **hard-coded `GATE` with score 0** — it falls short whatever the document's checks say. The stream is deferred and relearned. **This is the mapping language's central promise, and it holds in the code.** |
| **An unseen value, XSLT** | **No — gap.** `UnseenValuesScorer` "measures nothing for a translation learned as XSLT"; `MarkerScorer` "says nothing about a served fragment". Both are learning-time only, and MARKERS is Advice in every preset. A learned stylesheet may read a new code as a known one, produce a schema-valid event, clear CONFORMANCE and be served. Nothing notices. |
| **A new record shape the parser still matches** | **Mostly no.** Under Mapping, a record matching no kind is `Unexpected` and relearns. Otherwise — extra fields, unused fields — `GAPS` has `judgesRecords=false` and is Advice, so it is never judged while serving. |
| **The format changes and the parser drops lines** | **Conditional.** `Judging.inputShortfall` is "the only place that checks the input". It always defers if the parser read **zero** records. Beyond that it defers only if COMPLETENESS is a gate (records that became neither event nor skip) or if COVERAGE is a gate and `records/(records+errors)` falls below its threshold. |
| **The rolling score falls below `relearnThreshold`** | **No — it triggers nothing.** `Stage.java:714-716`: "The rolling score is kept for the Supervisor's list, to show what could be improved; **it triggers nothing here**." The only server-side reader of `getRelearnThreshold` is `SupervisorService.belowThreshold`, which sets a **UI flag**. |

### This run demonstrated the parser gap live

`VPN_CONCENTRATOR` XSLT dropped 2 of 20 records at the parser and **served the stream anyway**. The
arithmetic is exactly what the code predicts: 18 records read, 1 parser error reported, so coverage is
18/19 = **94.7%**, above the 90% default COVERAGE threshold. Nothing deferred, nothing relearned, and
the lost `Configuration changed by secoff01` line is simply absent from the events.

So the coverage check is a *proportion* gate, not a "did we lose anything" gate. A feed that quietly
stops matching a minority of its lines keeps being served, indefinitely, with those lines missing.

### What happens to the stream that triggers a relearn

- **Automatic (shortfall, fatal stop, input shortfall):** the stream is **held**. A deferral row is
  written stamped with the binding's snapshot, the learner is marked, a session opens, and
  `DeferTaskException` is thrown so the task ends deferred — records already passed downstream are
  discarded. The stream is retried once promotion wakes the pipeline. A given stream is tried at most
  three times against the same snapshot (`MOST_SESSIONS_PER_STREAM`).
- **Manual (`SupervisorActions.relearn`, or a draft sent back):** the stream is **served with the old
  translation** — "the serving binding goes on serving until the relearning finishes" — and the
  relearning runs beside it in the worker.

### What this means for the language choice

This is the strongest argument in Mapping's favour, and it is structural rather than a matter of
graded output quality. **Under Mapping, a value the model never saw stops the stream; under XSLT it
does not.** That is the one failure mode nothing else in the system catches, and it is the difference
between a translation that degrades loudly and one that degrades silently.

It does not rescue Mapping's `AUDITD` result, and it does not help with a parser that drops lines —
which is where all three of this run's *poor* grades came from.

## What this changes

- **LF18N's 11-to-5 in XSLT's favour does not hold on this build.** Judged on served output, both
  languages produced *poor* translations: XSLT on `APP_MULTILINE` and `VPN_CONCENTRATOR`, Mapping on
  `AUDITD`. On the samples graded field-by-field, Mapping was better on three, XSLT on two, with one
  tie. There is no clear winner.
- **One predicted Mapping weakness reproduced and one did not.** `DB_AUDIT_XML` was built to break
  Mapping on nested data: it kept the nested bindings and structured *more* of the record than XSLT.
  But the "who did what to whom" weakness came back on `AUDITD`, where splitting by line stripped the
  user off the action.
- **Both faults are parser faults, not transform faults.** XSLT's two failures and Mapping's one all
  come from the learned *parser* — a delimiter that never matched, a prose line that did not fit the
  pattern, lines not joined by serial. The choice of transform language did not cause any of them.
- **The Strict scoreline is not a clean measure of the languages**, because of the Literals gate.
- **Neither language is ready to be trusted unattended**, for a reason that has nothing to do with the
  choice between them: a learned parser can silently drop records and the stream is served anyway, as
  long as it keeps above the coverage proportion.
- **`relearnThreshold` does not do what its name implies.** It sets a flag on a screen. Anyone
  configuring a Learning Flow would reasonably expect it to trigger relearning; it does not. Either
  wire it up or rename it.
- **The one thing that argues for Mapping is not output quality but failure mode**: an unseen value
  stops the stream under Mapping and is served silently under XSLT.

## What is not settled

- `CEF` both arms, `MAINFRAME_RACF` XSLT, `APP_MULTILINE` Mapping and `NETFILTER` Mapping did not
  complete. `NETFILTER` Mapping is the single most wanted result, since it is the sample whose Mapping
  arm lost 2 of 30 records in LF18N.
- The `AUDITD` divergence (XSLT 8 events, Mapping 23) is unexplained.
- Only 4 of the 19 completed pairs were graded field-by-field; the rest were compared on event counts,
  which catches lost records but not wrong ones.
- One run, one model, one preset. The 15 December series showed the same sample and preset can cost 6.5
  times as much in one run as in another, so single-run differences should not be over-read.
