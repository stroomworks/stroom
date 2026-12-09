# Learning Flow: review of the translations it learned

*Branch `ai_translations_server` · current as of 1 December 2026 (fourth run) · first written
26 November 2026; the earlier runs are in the [appendices](#appendices)*

This report looks at the translations Learning Flow learns for the test data sets, and asks how good they
are: does each event say what the source record says, and where it doesn't, why not. It then proposes
the changes to Learning Flow that would catch each kind of fault, and
[where in the code each change would be made](#proposed-code-changes).

## Where things stand

**The test.** Sixteen data sets in
`stroom-learning-flow/stroom-learning-flow/src/testFixtures/resources/stroom/learningflow/scenario/` are
loaded into the development instance, one feed and one pipeline each, all learning under the Learning
Flow document **Smart Pipelines MCP** in review mode. Fifteen are learned (events-fragments is not in the
current set). The learning has been wiped and run again six times on the same data: 26, 27 and
30 November, twice on 1 December, and on 2 December. The sixth run tested
[concurrency](#sixth-run-2-december-sessions-in-parallel), and its drafts were reviewed against the fourth
and fifth runs' (see [The drafts against runs 4 and 5](#the-drafts-against-runs-4-and-5)).

**Built so far.**

- [A1](#a1-refuse-a-translation-that-makes-too-few-events-by-configuration-item-1): yield is a gate
  under the *Strict* preset, and the yield message says a declared skip is not an event.
- [A2](#a2-refuse-templates-whose-priorities-tie-item-2): templates that tie are refused.
- The `RecordJoin` fix: auditd-ausearch, given up in every earlier run, now learns.
- [B1](#b1-dont-give-up-when-a-candidate-fails-only-on-unseen-records-item-11) step 1: in the worker, a
  candidate that passes on the sample but fails a gate over the whole stream parks for a person instead
  of giving the learner up.
- [B2](#b2-keep-the-evidence-of-every-attempt-item-11): every judged attempt keeps its per-check scores,
  parked and given up included, with the positions of the output events that fell short.

**The latest run (fifth, 1 December afternoon).** All 15 feeds produced a draft, none was given up or
parked, and every draft scored 1.0 (csv-mixed 0.984). Nothing is approved or serving.

| | Feeds |
|---|---|
| **Don't approve** | gateway-audit (the second batch's user is omitted), csv-mixed (the first row is lost and the stream is one record) |
| **Acceptable with gaps** | auditd-ausearch, netfilter, otel-traces, windows-security, auditd, apache-access, nested-audit |
| **Good for the sample** | syslog, csv-multiline, fixed-width, nested-entries, records-json, records-jsonl |

**The main lesson of the last two runs.** On the same code, data, model and checks, the two runs fixed and
broke different things in nearly every feed. Each run is a draw: what the checks do not hold steady, the
model gets right or wrong by chance. Only the faults with a systematic cause recur every time, and those
are the ones to fix first. See [The way forward](#the-way-forward).

## The way forward

*Written 1 December 2026 from the fourth and fifth runs.*

### What the two runs show

1. **Most faults are chance, not cause.** Between the fourth and fifth runs, otel's resource path, the
   Windows unknown-ID logoff, syslog's false logons and auditd-ausearch's wrong actor were fixed, while
   Windows' logon user, csv-mixed's first row, csv-multiline's skip and auditd's parser regressed. A
   fault that a run happens not to make is not fixed. A single run can neither show that a change helped
   nor that a draft is safe.
2. **Five faults have a systematic cause, and recurred in every run:**
   - **gateway-audit's second batch.** It starts at byte 11,442 of the stream, and the model is shown the
     first 8,192 (`sampleSizeLimit`). In five runs the model has never seen a user given in attributes.
     No question text or check can make it handle a form it has not seen.
   - **auditd is one event per line.** The XSLT sees one record at a time, so lines can only be grouped by
     the parser, and nothing asks for that.
   - **A value the sample did not hold** gets whatever fallback the model happens to write: a declared
     skip, an invalid event, or a valid event that says something false. It changes every run, and no
     check looks at it.
   - **The checks trust the parser's own record count.** csv-mixed's parser made the whole stream one
     record and dropped a row; completeness compared 5 events with 1 record and passed, and coverage
     counted the dropped row as read.
   - **The first XSLT candidate fails schema conformance in two feeds out of three.** In the fifth run, 10
     of 15 first candidates scored 0. Comparing them with the second candidates shows the same cause each
     time: `EventSource` without the required `Device`, or `Client`/`Server` in its place. That round
     costs about a third of each session's tokens.
3. **Who acted is guessed differently in each run** (the Windows machine account or the person; Apache's
   claimed user; auditd's `acct` against `auid`; `db.user` for otel). This is event-logging knowledge
   the question does not give.

### Recommended order

| # | Change | Why first | Size |
|---|---|---|---|
| 1 | **Repeat runs, scored automatically.** A harness that learns each feed three times and scores the drafts against the reference answers and a set of perturbed records | Without it, no change below can be shown to work: one run is a draw | Medium (scripts over the existing instance; no product code) |
| 2 | **Question text** ([D1](#d1-question-text), extended): event-logging's required skeleton (`EventSource/Device` and the rest); "a value you were not shown must be declared skipped"; who `EventSource/User` is; group multi-line records in the parser | Cheapest; removes the wasted first round in most feeds; narrows the fallback lottery | About 60 + 40 lines |
| 3 | **A fallback check.** Re-run the candidate over sample records whose branch-deciding values (the literals its `xsl:when` tests compare against) are replaced by an unseen value, and require a declared skip | The commonest serious fault class, caught deterministically, and told to the model while it can fix it | About 300 + 250 lines |
| 4 | **Sample every kind of record** ([B3](#b3-sample-every-kind-of-record-item-4)). Before that, test the cause by raising gateway-audit's `sampleSizeLimit` above 17 KB and relearning it | The only fix for gateway-audit's five-time fault; the experiment needs no code | Experiment: none. B3: about 230 + 150 |
| 5 | **Coverage counts what reaches the output**, not what the parser matched, and completeness compares with lines or records the data defines, not the parser's own count | csv-mixed: a parser that swallows rows passes today | About 100 + 100 |
| 6 | **An automated review for the approver.** After a draft passes, one model call reviews it against the sample and perturbed values, as this review did, and its findings are shown beside the draft (with [D2](#d2-show-the-approver-what-the-numbers-dont-say-items-1-and-14)) | This review found every fault above by reading and running the drafts; a person approving cannot do that for 15 feeds | About 200 + 150 |
| 7 | [Concurrency](learning-flow-deferred-learning-concurrency.md) | Throughput only: 25 minutes a run | **Built 2 December**, moved ahead of 1: a run now takes 6 minutes, which makes 1's repeat runs practical on the instance |

**Lower priority now:**

- [A3](#a3-score-elements-written-with-no-value-item-3) (empty values). The fifth run's gateway-audit
  omits the user rather than writing it empty, so A3 would not have caught it. It still catches
  `<Id/>`, `<IPAddress/>` and `<Size/>`, which recur, but B3 is the fix for gateway-audit.
- B1 step 2. Nothing was given up or parked in either run.
- A general "act on advice" turn. Held back for the reasons under A1.

**Approving the current drafts.** None should serve unattended. If a feed must serve now, the safest are
those that are good for the sample and whose unseen values become invalid events, which the pipeline's
Schema Filter refuses rather than storing: syslog, records-jsonl, csv-multiline. The others either make
valid but false events for values their sample did not hold, or lose records.

## Sixth run (2 December): sessions in parallel

Everything was wiped again and the same 15 streams learned again (attempts 186 to 201), with
[concurrency](learning-flow-deferred-learning-concurrency.md) built and the instance set to
`deferredLearningConcurrency: 15` and `deferredLearningBatchSize: 15`. Same data, model
(`claude-sonnet-5-5`), document and *Standard* checks as the fourth and fifth runs. Its first purpose was
to measure the run; the drafts were then reviewed against runs 4 and 5 (below).

- **All 15 sessions opened within ten seconds (09:46:00 to 09:46:10) and ran at once.** The last finished
  at 09:51:52: **5 minutes 52 seconds**, against about 22 for the fifth run. Thirteen had a draft within
  three minutes.
- **No call was refused for load.** The Stroom log has no "refused a call for load", and no session ended
  in error.
- **gateway-audit was parked for time**, the first session parked by B1's time budget in any run: "Each
  run may take 5 minutes; this one had taken 5 minutes 32 seconds". Its first XSLT reply (about 18 KB)
  took 3 minutes 45 seconds to arrive; the next three, the same size, about 40 seconds each. The slow
  reply came while all 15 sessions were asking at once, so the likeliest cause is the provider answering
  slowly under the parallel load, which is not a refusal and so is not left out of the time budget. With
  10 minutes granted, it resumed, judged the fourth candidate it already had, and passed (1.0, no new
  tokens).
- **All 15 now have a draft at 1.0** (csv-mixed 0.984). 1,510,171 tokens (fifth run 1,123,176): netfilter
  495,710 and auditd-ausearch 306,950 account for most of it, the run-to-run variation described under
  [What the two runs show](#what-the-two-runs-show), not an effect of concurrency.

| Feed | Tokens | Seconds | Turns |
|---|---|---|---|
| fixed-width | 16,016 | 37 | 3 |
| nested-entries | 12,735 | 41 | 3 |
| syslog | 18,557 | 51 | 3 |
| records-json | 22,515 | 56 | 3 |
| otel-traces | 14,440 | 59 | 2 |
| csv-multiline | 32,683 | 59 | 4 |
| records-jsonl | 37,472 | 61 | 4 |
| csv-mixed | 19,513 | 67 | 4 |
| nested-audit | 36,750 | 82 | 4 |
| windows-security | 43,464 | 92 | 3 |
| auditd | 137,995 | 152 | 6 |
| netfilter | 495,710 | 164 | 8 |
| apache-access | 105,270 | 168 | 5 |
| auditd-ausearch | 306,950 | 236 | 6 |
| gateway-audit | 210,101 | 342, parked | 5 |

**Not shown by this run:** that each session's stylesheet reads its own stream's year. All 15 streams
are from 2026, so a session reading another's year would still be right. The harness should load two
yearless feeds with streams dated in different years to test it.

**For the harness:** if parallel runs keep showing slow first replies, a concurrency of about 8 may suit
this account better than 15, at little cost in time.

### The drafts against runs 4 and 5

Every parser and XSLT of runs 4, 5 and 6 was recovered from the deleted documents and run side by side
outside Stroom: the real `DS3Parser`, Saxon 9.9 with `stroom:format-date` and `stroom:feed-name` stubbed,
and the event-logging 4.1.0 schema, over the sample and over records the sample did not hold (the fifth
review's, plus new ones). Stroom's JSON parser was imitated with `json-to-xml` input. Every draft differs
from both earlier runs, in the XSLT and, where there is one, the parser.

| Data set | Verdict | Against runs 4 and 5 |
|---|---|---|
| gateway-audit | **Poor** for the second batch | The sixth time: a user given in attributes is `<User><Id/></User>`, now written empty again (so A3 would see all 9) rather than left out. Unseen record types are valid false events: `deleteUser` a `View`, a transfer in any direction (even `delete`) a `Copy`. Fixed: no outcome is no longer asserted as success. Session ends are still `View`s |
| csv-mixed | **Poor** | Unchanged since run 5: first row lost, the stream one record, nothing past about 20,000 characters, an empty action borrows the next row's. Fixed: an unseen action is declared skipped |
| netfilter | Acceptable with gaps, near Poor | Fixed: ICMP errors no longer take the quoted packet's ports. Worse: every packet detail dropped (protocol, ICMP type, MACs, flags, interfaces), scans and `PING-LIMIT` Permit again, `REJECT` still Permit (Deny is `contains($rule, 'DROP')`) |
| fixed-width | Acceptable with gaps (worse) | An unseen action such as `CHGPASS` is now a **valid, successful Logon**; runs 4 and 5 made it invalid. An unseen result is still a failure |
| records-jsonl | Good for the sample (worse) | An unknown `kind` is a valid false Logon again (run 4's fault back; run 5 made it invalid) |
| records-json | Good for the sample (better) | An unknown `kind` is now invalid, not a Logon. **The two JSON feeds swapped faults between runs 5 and 6** |
| otel-traces | Acceptable with gaps | Resource still reached. Status still never read; `db.user` still the user. A missing start time loses the stream again (run 5 wrote 1970). Now a `View` of an object, not an `Execute` |
| auditd | Acceptable with gaps | Fixed: a generic key=value parser (13 of 14 unseen lines parse, run 5 3). Still one event per line and frank's double logon. New: the client is only in `Description`; a quoted value with a space is cut short |
| auditd-ausearch | Acceptable with gaps | Fixed: a crash is not a success; an unknown account is not root. New: unlisted types are `Execute` of the type name (run 4's fault back), `USER_LOGOUT` an `Execute`, an unparsable line lost (run 5 skipped it), `acct=?` a user called `?` |
| apache-access | Acceptable with gaps (better) | The event follows the request (Create, Update, Delete, failed Logon on 401), not every request a `Receive`. Still: the claimed user is the event's user; a host-name client an invalid `IPAddress` |
| nested-audit | Acceptable with gaps | Fixed: the client is in `Client` again (as run 4). Still: an unseen action is invalid, a denied login a successful logon (all three runs). Now `View/Object`, not `File` |
| windows-security | Acceptable with gaps, near Sound (better) | Fixed: the person is the user, not `WS01$`; the client in `Client`; `-` placeholders filtered. Unknown event IDs still declared skipped. New: only logon types 2 and 3 mapped; a missing domain gives `\carol` |
| syslog | Acceptable with gaps (better) | A publickey or keyboard-interactive login is now a proper logon (run 5 made it invalid). Other sshd lines are still invalid events, not false logons |
| csv-multiline | Good for the sample (better) | An unseen action is declared skipped again (run 4 yes, run 5 invalid, run 6 yes). The file is now `File/Path`, not `Document` |
| nested-entries | Good for the sample, the best of the three | Only login, logout and logoff become events; anything else is declared skipped. Fixed: "anything not `logout` is a logon". Still: a failed login is a success |

**What the comparison shows.**

- **Seven feeds better, three worse, five much the same.** The changes go both ways in most feeds, and the
  JSON pair swapped a fault outright. This is the fifth run's lesson again: each run is a draw, and only
  a repeated, scored run can show whether a change helps.
- **A value the sample did not hold** was declared skipped in five feeds (csv-multiline, csv-mixed,
  windows-security, nested-entries, auditd-ausearch's `----`), an invalid event in five (records-json,
  syslog, nested-audit, apache-access's host name, otel's missing time as a lost stream), and a valid
  false event in five (fixed-width, records-jsonl, gateway-audit, netfilter's `REJECT`, auditd's and
  auditd-ausearch's unlisted types). That is the fallback lottery of
  [The way forward](#the-way-forward), item 3, unchanged.
- **The faults with a systematic cause recurred again**: gateway-audit's attribute users (six runs out of
  six), one event per auditd line, csv-mixed's parser trusted by the checks, and a failed result recorded
  as a success (nested-audit and nested-entries, all three runs).

## Fifth run (1 December, afternoon): after B1 step 1 and B2

Everything was wiped again and the same 15 streams learned again (attempts 146 to 161), with B1 step 1
and B2 built and the document back on *Standard*: the same data, model and checks as the fourth run. All
15 reached a draft at 1.0 (csv-mixed 0.984); none was given up or parked, so B1's park was not exercised.
B2 stored evidence for all 15 attempts. The run took 22 minutes and 1,123,176 tokens (fourth run:
1,332,019).

The drafts were reviewed as before, and this time every draft of both runs was run outside Stroom
(Saxon, the real `DS3Parser` for three feeds, Data Splitter imitated for the rest) and validated against
the event-logging 4.1.0 schema, over the sample and over hand-written records the sample did not hold.

| Data set | Verdict | Events / records | Against the fourth run |
|---|---|---|---|
| gateway-audit | **Poor** for the second batch | 24 + 3 skips / 27 | The same fault a fifth time, and now **omitted** rather than empty, so an empty-value check would not see it in five of the nine events. The catch-all now asserts success for diagnostics and summaries |
| csv-mixed | **Poor** | 5 / 6 | Regressed: the first row is lost again, the whole stream is one record (no events at all over 20,000 characters), and an empty action borrows the next row's |
| auditd-ausearch | Acceptable with gaps | 49 + 27 skips / 76 lines | Fixed: the actor for account changes. New: an unknown account becomes root; unlisted types are a `View` of "audit record N"; a crash is still a success |
| netfilter | Acceptable with gaps | 30 / 30 | Fixed: scans are Deny, MAC addresses structured, flags kept. Still a name guess (now `REJECT` is Permit); ICMP errors still take the quoted packet's ports. 475,211 tokens: three parser and four XSLT candidates |
| otel-traces | Acceptable with gaps | 1 / 1 per stream | Fixed: the resource is reached, links and parent written. Still: status never read, `db.user` as the user. New: a missing start time becomes 1970 |
| windows-security | Acceptable with gaps | 15 / 15 | Fixed: unknown event IDs are declared skipped. New: the machine account (`WS01$`) is the user of every logon |
| auditd | Acceptable with gaps | 23 / 23 lines | Still one event per line and frank's double logon. Worse: the parser is one rigid regex per type, so a line with an extra field gives nothing |
| apache-access | Acceptable with gaps | 35 / 35 | The claimed user is still the event's user; a host-name client now gives an invalid `IPAddress` |
| nested-audit | Acceptable with gaps | 8 / 8 | New: the client's address is written as the server's (`Device/IPAddress`); `EventId` and classification moved to free text |
| syslog | Good for the sample | 20 / 20 | Fixed: the client is in `Client`, and an unrecognised message is now an invalid event, not a false logon (by accident of the `Client` element) |
| csv-multiline | Good for the sample | 20 / 20 | Regressed: an unseen action is invalid where the fourth run declared it skipped |
| fixed-width | Good for the sample | 30 / 30 | Unchanged: an unseen action is invalid, an unseen result a valid failure |
| nested-entries | Good for the sample | 3 / 3 | Fixed: `logout` is a logoff. Anything else is still a logon |
| records-json | Good for the sample | 12 / 12 | An unknown `kind` is still a logon, now with no invented failure |
| records-jsonl | Good for the sample | 12 / 12 | Fixed: an unknown `kind` is no longer a logon; it is now an invalid event |

**A value the sample did not hold, across the two runs.** The reviews compared 17 such cases in both
runs. In 9 the kind of result changed between runs (a declared skip became an invalid event, a false
logon became an invalid event, a parsed line became no record, and back). Only two were declared skips in
the fifth run: windows-security's unknown event IDs and auditd-ausearch's unparsed lines.

**The first XSLT candidate.** In 10 of the 15 feeds the first candidate scored 0 on schema conformance
and the second passed. Comparing the two in three feeds showed the same change each time: the second adds
`EventSource/Device`, which event-logging requires, or replaces `Client`/`Server` with it.

**Why gateway-audit fails every time.** `<batch id="B-1102"` starts at byte 11,442 of the 17,291-byte
stream, and the document's `sampleSizeLimit` is 8,192. The model has never been shown the batch whose
user is in attributes.

**Why csv-mixed passed.** Its parser reads the header with `<split delimiter="\n" maxMatch="1">`, then
`<regex pattern="^[^\n]*\n([\s\S]+)$">` drops one more line and puts every remaining row in one
record. Completeness compared five events with one parser record and passed; input coverage counted the
dropped row as read (0.92 against a gate of 0.9).

## Fourth run (1 December): after the RecordJoin fix

On 1 December everything **Smart Pipelines MCP** had learned was wiped again, and the same raw streams
were learned again (attempts 111 to 126). The feeds, pipelines, model and *Standard* check preset are
those of the third run. Two changes to Learning Flow were in the running code:

- **The `RecordJoin` fix.** Only the first document's root declarations stay in scope when per-record
  outputs are joined, so a stream whose first record is declared skipped keeps every later skip (see
  [What this run changes](#what-this-run-changes)).
- **A1 as built.** Yield is a gate under *Strict*, and held records are not judged on yield. The document
  is on *Standard*, where yield is off, so this did not apply.

All 15 learners reached a draft awaiting review, every one scored 1.0 (csv-mixed 0.984), and none was
given up. **None has been approved**, so there is no Events output yet. The drafts were therefore
reviewed by reading each parser and XSLT against the source file and the reference answer, and five of
them (auditd-ausearch, netfilter, syslog, otel-traces, windows-security) were also run outside Stroom
under Saxon, one record at a time, with `stroom:format-date` stubbed and the Data Splitter imitated. The
findings quoted below were checked against the stored drafts.

The run took 25 minutes (11:50 to 12:16) and 1,332,019 tokens, because the sessions run one at a time;
see `learning-flow-deferred-learning-concurrency.md`.

| Data set | Verdict | Events / source records | Since the third run |
|---|---|---|---|
| gateway-audit | **Poor** for the second batch | 24 and 3 declared skips / 27 | The same fault a fourth time: the user is read only from child elements |
| otel-traces | **Poor** | 1 / 1 per stream | Worse: the service and host are lost on every span, and a failed span still cannot be recorded |
| auditd-ausearch | Acceptable with gaps | 49 and 27 declared skips / 76 lines | **The first draft in four runs.** Dated correctly; one event per line, and the wrong actor for account changes |
| syslog | Acceptable with gaps | 20 / 20 | Worse off the sample: any unrecognised message is now a valid, false, failed SSH logon |
| windows-security | Acceptable with gaps | 15 / 15 | Better on the sample (the domain is back); worse off it: 4625 is now a *Logoff* |
| netfilter | Acceptable with gaps | 30 / 30 | Permit or Deny still guessed from the rule's name; ICMP errors now get the quoted packet's ports |
| records-json | Acceptable with gaps | 12 / 12 | Worse: a `kind` the sample did not hold is a failed logon, where the third run declared a skip |
| auditd | Acceptable with gaps | 23 / 23 | Still one event per line; still a successful logon for frank after his failed one |
| apache-access | Good | 35 / 35 | A step back: every request is a `Receive`, and a 401 is no longer a failed logon |
| csv-multiline | Good | 20 / 20 | Better: an unseen action is declared skipped again |
| csv-mixed, fixed-width, nested-audit, records-jsonl | Good for the sample | 6 / 6, 30 / 30, 8 / 8, 12 / 12 | An unseen value gives an invalid event or a wrong logon |
| nested-entries | Good for the sample | 3 / 3 | `Logon` is now hard-coded: even a logout would be a logon |

The `RecordJoin` fix did what it should: auditd-ausearch, given up at 0.6533 in each earlier run, is
learned at the first attempt. The other headline is that **the commonest result for a value the sample
did not hold is now a valid event that says the wrong thing**; see
[A value the sample did not hold, again](#a-value-the-sample-did-not-hold-again).

### Where the tokens went

Four sessions took 70% of the tokens. In each, the model needed several XSLT candidates, refused mostly
on schema conformance, before one passed:

| Feed | Tokens | XSLT candidates (conformance score) | Parser candidates |
|---|---|---|---|
| netfilter | 329,906 | 0, 0, then passed | 3 (compile failed, run failed, passed) |
| auditd | 208,259 | compile failed, 0.316, then passed | 3 (compile failed, run failed, passed) |
| apache-access | 203,021 | 0, 0, 0, 0.143, then passed | 1 |
| gateway-audit | 188,195 | 0, 0.846, 0.923, then passed | none (XML) |
| nested-audit | 96,563 | 0, 0.571, 0.571, 0.571, then passed | none (XML); the chain was refused once |
| auditd-ausearch | 96,168 | 0.432, then passed | 1 |

Every other feed passed with its first XSLT, except csv-mixed and csv-multiline, whose first XSLT was
refused by the permitted check.

### gateway-audit: the second batch's user is lost a fourth time

The draft reads the user only from child elements everywhere it needs one: `user/name` for
`EventSource/User/Id` and `Authenticate/User/Id`, `target/name` for `Authorise/User/Id`, and
`user/displayName`, `user/id` and `user/domain` for the description. Batch B-1102 gives the user in
attributes (`<user id="u-50310" name="d.reyes" … domain="CORP-US"/>`), so all nine of its records that
name a user would be written with `<User><Id/></User>`. That includes seq 51203, the failed logon for
`administrator`, and seq 51207, which revokes `Build Publisher` from an empty target by an empty actor.
The diagnostic (51202) and both batch summaries still fall through to a catch-all `View`, session ends are
`View`s rather than logoffs, `deniedBy`, `blockedBy` and the transfer `error` are dropped, and
`Environment` is the site. Only [A3](#a3-score-elements-written-with-no-value-item-3) would refuse it.

### otel-traces: the resource is one level out of reach

The span template looks for the resource with `../../../map[@key='resource']`. From a span, `../../..` is
the `scopeSpans` array, and `resource` is one level higher, beside that array in the `resourceSpans`
item. So every span is written with `<System><Name>Unknown</Name>`, an empty `Generator` and
`<Device><HostName>Unknown</HostName>`, although the sample's resource names the service and host (`pc`).
Run over all 21 otel files, all 4,018 spans came out that way. `status` is still never read, so a failed
span cannot be recorded (none of the 21 files has one, so the sample cannot teach it); the end time is
cut to the start's millisecond, so the duration is lost; `parentSpanId`, `kind` and links are not
written; and `db.user` (`stroomuser`) is the event's user on 3,543 of the spans. An empty or missing
`startTimeUnixNano` would stop the whole document, because `xs:integer($nanos)` is unguarded.

### auditd-ausearch: learned at last, with the actor wrong for account changes

Attempt 124 needed two XSLT candidates (conformance 0.432, then passed) and 96,168 tokens. All 27 `----`
lines are declared skipped and the 49 record lines each become an event.

- **Dated correctly.** The parser takes `09/21/2025 23:58:02.114` whole and the XSLT writes
  `stroom:format-date($ts, 'MM/dd/yyyy HH:mm:ss.SSS')`, so the record's own year is kept. The third run's
  candidate cut it off.
- **The account acted on is recorded as the actor.** The actor is `($pamUser, $auid, $uid)[1]`, so the
  record's `acct` wins over `auid`. `type=ADD_USER … auid=dave … msg='op=add-user acct=henry …'` becomes an
  `Execute` of `/usr/sbin/useradd` by `henry`, the account being created. `ADD_GROUP` is the same, and a
  sudo `USER_START` (`auid=dave … acct=root`) is a `Logon` by `root`.
- **A crash is a successful execution.** `ANOM_ABEND … sig=SIGSEGV res=yes` gives `Success` true, because
  `$result = ('success','yes')`.
- **Still one event per line.** One `cat /etc/hosts` is three `Execute` events (`PROCTITLE` and `EXECVE`
  with the arguments and no user, `SYSCALL` with the user and no arguments) and three `View`s of the
  loader, the binary and the working directory. Dave's ssh login is six successful `Logon`s and two
  `Logoff`s. The stylesheet tries to join lines by serial (`../record[…serial…]`), but the XSLT sees one
  record at a time, so the join always finds only the current line. The denied read of `/etc/shadow` is a
  failed `Execute` of `cat` plus a `View` of `/etc/shadow` with no user and no outcome, which reads as a
  view that happened.
- **Unlisted types become executions of a program named after the type**, e.g. `<Command>SOCKADDR</Command>`
  and `<Command>CONFIG_CHANGE</Command>`.

### syslog: every message is a logon

The parser is now what the first review asked for, a header plus the whole message. But the XSLT has one
`record` template and no recognition step: every message is an SSH logon. The user is
`replace($message, '^\S+ \S+ for (\S+) from .*$', '$1')`, which returns the whole message when it does not
match, and success is `$result = 'Accepted'`. So `sshd[4200]: Connection closed by 10.0.0.5 port 51022`
would be a failed logon by the user `Connection closed by 10.0.0.5 port 51022`, and a cron line
`(root) CMD (run-parts /etc/cron.hourly)` a failed SSH logon by `(root) CMD (…)`. The third run's
equivalent wrote the message into `IPAddress` and was refused by the Schema Filter; this draft has no
`Client` element, so these events are probably valid and would be served as false failed logons. The
sample is right (`Accepted password for alice from 10.0.0.5 port 51022 ssh2` is alice, success), but the
client address and port are only in `Outcome/Description`. A 3164 line without `[pid]` matches neither
regex and gives no record.

### windows-security: an unknown event ID is a logoff

The logon user is right (`<User><Id>CORP\alice</Id>`, the domain written, the machine account only in
the description) and 4688 is sound. But every event ID other than 4688 goes through
`if ($id = '4624') then 'Logon' else 'Logoff'`, and the draft has no skip. A 4625 failed logon for
mallory would be written as mallory logging off, a 4720 (account created) as the new account logging off,
and a 4672 (no `TargetUserName`) as `<User><Id/></User>` logging off. The client's `IpAddress` and
`IpPort` are written inside `Device`, beside the logging computer's name, and Windows' `-` placeholder
is written as an address. There is still no `Outcome`.

### netfilter: the same guess, and new port faults

Deny is `contains($rule, 'DROP') or contains($rule, 'REJECT')`, case-sensitive, and everything else is
`Permit`: 9 Deny and 21 Permit (13 and 17 in the third run). `FW-SCAN-XMAS` and `FW-SCAN-NULL` are now
*Permit*. New in this run, the parser flattens the bracketed original packet of an ICMP error into the
same record, and the XSLT takes `data[@name='SPT'][1]`, so 8 of the 30 lines (the ICMP errors) get the
quoted packet's ports, on the wrong hosts. TCP flags, `FRAG`, `UID`/`GID`, `PHYSIN`/`PHYSOUT`, `GATEWAY`,
`MTU` and `SPI` appear nowhere, so the XMAS scan's event says nothing of what made it a scan, and the
third run's `Device/MACAddress` is back in free text.

### The other translations

- **records-json** treats any `kind` other than `logout` as a logon, and success as
  `outcome = 'success'`. A `kind` the sample did not hold (say `password_change`) is a valid, failed
  *Logon*; the third run declared it skipped. The session ID is in the description, not `SessionId`.
- **records-jsonl** has the same rule (one `record` template, no skip), so an unknown `kind` is a logon
  too; it does use `SessionId`, and `System/Name` is the host. No template ties, so A2's declaration was
  not exercised in either JSON feed.
- **nested-entries** writes `<Action>Logon</Action>` unconditionally. Earlier runs at least tested for
  `logout`; now even a logout would be a logon. The reference answer does the same.
- **nested-audit** is right for the sample. An action it did not hold (`delete`) gets an `EventDetail`
  with only a `TypeId`, which the schema should refuse. Nothing in the stylesheet explains its 96,563
  tokens; the turns do: four conformance refusals.
- **apache-access** is right for every line of the sample, including the TLS handshake and the `"-" 408`
  line. But every request is now a `Receive` (the third run wrote `Create`, `Delete` and `Update` for PUT,
  DELETE and POST), a 401 is no longer a failed logon, and the claimed user is still the event's user, as in
  all four runs. Success is `status lt 400` and nothing else, so a 404, a 413 and a 500 look alike.
- **csv-multiline** declares an unseen action (`RENAME`) skipped, and a quoted note spanning lines is one
  record. The first five fields still require a value, so a row with an empty user would be passed over.
- **csv-mixed** keeps the year and the first row (both second-run faults stay fixed). An unseen action is
  written through as the schema action (`<Action>rename</Action>`), an invalid event. Its 0.984 is very
  probably the header line again (item 17).
- **fixed-width** now cuts by column position, which the first review asked for. An unseen action is
  written through (`<Action>CHGPASS</Action>`, invalid), and an unseen result is asserted as a failure.

### records-jsonl again, under Strict

To see what the *Strict* preset changes, records-jsonl was wiped and learned again with the document on
*Strict* (attempt 145): yield a gate at 0.9, times, literals and business rules gates, coverage and whole
records at 0.95. It took one refused XSLT candidate (conformance 0) and 19,163 tokens, and passed every
gate at 1.0.

**Strict changed nothing that matters, because the sample gives the stricter gates nothing to find.**
Every record is a `login` (9) or a `logout` (3) and becomes one event, so yield is 12 / 12; the times are
already ISO 8601 and are copied as they are; and nothing from the stream is written into the stylesheet.

- **An unknown `kind` is still a logon.** The `xsl:choose` tests only `$kind = 'logout'`; everything else
  is `<Action>Logon</Action>`, with `Success` from `outcome = 'success'`. A `password_change` record with
  no `outcome` would be a valid, failed logon, as in the *Standard* draft.
- **`Client` is written unconditionally**, so a record without `client` would give
  `<IPAddress/>` and `<Port/>`. Every sample record has one, so nothing noticed.
- **Lost against the *Standard* draft:** the session ID is only in the logoff's `Description`, not
  `SessionId`.
- **The same as before:** `System/Name` is the host (`api01`), the same value as `Device/HostName`;
  `Generator` is the invented `SMART-RECORDS`; no logoff has an `Outcome`.

The yield gate would refuse a translation that skipped most records, as the first run's did; it cannot
refuse one that turns a record into the wrong event, which is this run's commonest fault.

### A value the sample did not hold, again

| Data set | What it becomes | Third run |
|---|---|---|
| csv-multiline | Declared skipped | Invalid event |
| csv-mixed, fixed-width (action), nested-audit | Invalid event | Declared skipped, invalid, invalid |
| syslog | **Valid, false failed logon** | Invalid event |
| windows-security | **Valid, false logoff** | Declared skipped |
| records-json, records-jsonl | **Valid logon, success or failure by `outcome`** | Declared skipped |
| nested-entries | **Valid logon** | Valid logon |
| fixed-width (result) | **Valid failure** | — |
| netfilter (rule) | **Valid Permit** | Valid Permit or Deny by name |

In the third run an unseen value was mostly skipped or invalid, and the Schema Filter refused the
invalid ones. In this run it is mostly a valid event that says something false, which nothing refuses
and which would be served. The same data, the same question and the same model give a different
fallback each run: this is item 13 and item 8, and only [D1](#d1-question-text) addresses them today.
A check that an `xsl:otherwise` neither asserts an action nor writes a partial element, proposed under
the third run, would hold it.

### What the fourth run changes

- **The `RecordJoin` fix is confirmed on the instance.** auditd-ausearch is learned first time.
- **Item 13 (the fallback) is now the most serious open item.** Six of the fifteen drafts would serve
  valid, false events for a value the sample did not hold. That outweighs A3 for the next build, though
  gateway-audit still needs A3.
- **Nothing here argues for approving gateway-audit, otel-traces or syslog as they are.** gateway-audit
  and otel-traces lose who or what on every affected event; syslog asserts false failed logons for
  anything that is not an sshd password line.
- **Two faults no check could see:** otel's resource path is valid but empty, and netfilter's ports come
  from the wrong packet. Both are reading the wrong node. A check that elements a target needs are not
  written as `Unknown` or empty (A3) would catch the first; nothing proposed catches the second.
- **The token cost is in schema-conformance retries.** netfilter, auditd, apache-access and gateway-audit
  each needed four to five candidates. The conformance feedback the model is given is worth reading in
  those transcripts before the next run.

## Next steps

- **Decide the fourth run's 15 drafts**, all awaiting review (see
  [Fourth run](#fourth-run-1-december-after-the-recordjoin-fix)). The earlier runs' translations were
  wiped on 1 December, so nothing is serving.
  - **Don't approve gateway-audit, otel-traces or syslog as they are.** gateway-audit loses the second
    batch's users, otel-traces loses the service and host of every span, and syslog would serve a false
    failed logon for any message that is not an sshd password line.
  - **windows-security, records-json, records-jsonl, nested-entries and netfilter** are right for their
    samples but would serve valid, false events for a value their sample did not hold. Approve them only
    if the feed is not expected to carry anything else.
  - **auditd and auditd-ausearch** are one event per line, and auditd-ausearch names the account acted on
    as the actor for account changes.
  - **apache-access, csv-multiline, csv-mixed, fixed-width and nested-audit** are sound for their samples.
- **Build the changes in the order given in [The way forward](#the-way-forward).** The order below was
  written after the fourth run and is kept for its notes on each step:
  1. `RecordJoin`'s namespace fault (see [What this run changes](#what-this-run-changes)): fixed, and
     confirmed by the fourth run.
  2. [B1 step 1](#b1-dont-give-up-when-a-candidate-fails-only-on-unseen-records-item-11) and
     [B2](#b2-keep-the-evidence-of-every-attempt-item-11): built. A1 and A2 are built. A2's steps 5 and 6 (the
     logged error code and relearning) wait for bug 17, with the serving side of A1.
  3. [C1](#c1-act-on-partial-parser-drops-when-serving-item-5), which is small. No stream here needed
     it, but it closes a gap that would let a partly drifted feed be served indefinitely.
  4. [D2](#d2-show-the-approver-what-the-numbers-dont-say-items-1-and-14), so that a draft's scores point
     the approver to what a passing check said, and an improvement's draft has findings too. The
     content checks it used to propose (no failure outcome, one `TypeId`) are to be written up as
     advice checks.
  5. [D1](#d1-question-text), then re-run this review to measure it. After the fourth run this is more
     pressing than its place suggests: the fallback for a value the sample did not hold (items 8, 12 and
     13) is now the commonest serious fault, and the check that an `xsl:otherwise` neither asserts an
     action nor writes a partial element has no proposal yet.
  6. [A3](#a3-score-elements-written-with-no-value-item-3), B1 step 2 and
     [B3](#b3-sample-every-kind-of-record-item-4). These are the larger changes; B3 needs sampling to
     move to the record boundary first.
- **Fix the times check's message (item 16)** before relying on any translation that dates events from
  the stream. The fourth run kept every record's own year, but the advice that rewrote csv-mixed's year in
  the second run is unchanged. Items 16 to 18 have no code proposal in this document yet.
- **Read the conformance feedback** in the four expensive transcripts (netfilter, auditd, apache-access,
  gateway-audit) before the next run; most of the run's 1.3 million tokens went on conformance retries.
- **Re-run this review after changing the checks**, using the same data, to see whether the Poor and
  Acceptable results improve.

## What Learning Flow should change

Most of the problems above are not one-offs. They are classes of error that a check during learning could
catch. In rough order of value:

1. **Refuse a translation that skips most of its records, or whose skip reasons contradict the records.**
   records-jsonl was promoted with 12 of 12 records skipped, and with a stored record of kind `login`
   paired with the reason "neither login nor logout". A ceiling on the share of records skipped, plus a
   check that a skip reason doesn't name a value the record actually has, would have caught it.
2. **Treat XSLT warnings as faults.** "Ambiguous rule match" was logged 12 times and ignored. Saxon
   recovers silently by picking the last template, which is rarely what the author meant. The question
   text could also require `priority="-1"` on catch-all templates.
3. **Refuse empty identity elements.** `<User><Id/></User>` and `<Object><Id/><Name/></Object>` are valid
   against the schema but say nothing. A check for empty `Id`, `Name`, `HostName` and `IPAddress` would
   have exposed the gateway's second batch at once.
4. **Sample every structural variant.** The gateway's second batch has a different shape (attributes
   instead of child elements). The learning sample should include at least one record of each distinct
   element-and-attribute signature, not just one of each record name.
5. **Make parser drops visible.** A Data Splitter line that matches no regex never reaches the XSLT, so the
   skip mechanism can't report it (auditd, syslog, apache-access, csv-multiline). It is logged as a parser
   error, but a stream that loses fewer lines than the coverage threshold allows is still served. Either require a
   catch-all regex that passes the raw line on, or compare the number of input lines with the number of
   parsed records.
6. **Test robustness, not just the sample.** The auditd, syslog and fixed-width parsers encode the exact
   field order and message text of the sample. Perturbing held-out records (reordering a key=value pair,
   blanking a column, quoting a field) and scoring the result would favour parsers that generalise.
7. **Ask whether records belong together.** auditd lines sharing a serial are one event. A question about
   a shared correlation key before the record boundary is fixed would lead to one event per action.
8. **Never let a fallback assert a specific action.** nested-entries and fixed-width map anything
   unrecognised to `Logon`. The rule should be that an `xsl:otherwise` declares the record skipped.
9. **Don't invent context.** `Environment` was variously `Production`, `Unspecified`, `Unknown`,
   `Security` (a Windows log channel) and `LON` (a site). Time zones and the syslog year were assumed
   where the data has none. These should come from configuration (the pipeline's time zone property
   already exists for the zone) or be left out.
10. **Reward structured placement over `Description`.** If a check scores "the source value appears
    somewhere in the output", copying everything into `Description` passes it. Weighting values in proper
    elements above values found only in `Description` would discourage the dump.
11. **Don't give up when a candidate fails only on records the model never saw.** auditd-ausearch was
    given up after one candidate passed the sample and failed the whole stream. That candidate should go
    into the same rounds `settle()` runs after a promotion, with the records that fell short shown to the
    model, or at least park for a person in the worker. The per-record feedback should also be kept on
    the attempt so that a person can see which records failed.
12. **Never assert a verdict without a field that states it.** netfilter's Permit or Deny, from a
    keyword in a rule's name, is the same failure as defaulting to `Logon`, but with a security
    conclusion attached. A fallback should record the event neutrally or declare it skipped.
13. **Never let a record fall through to XSLT's built-in rules.** The Windows translation has no
    catch-all, so an unhandled event ID would leak loose text into the output. Learning Flow could check
    that every input record matched an explicit template, or add a standard low-priority catch-all
    itself.
14. **Tell the approver what the sample did not contain.** No sample here held a failed outcome (every
    otel status is empty, there are no failed Windows logons, netfilter has no explicit verdicts), so no
    translation has a failure path, and approval gave no warning. A short summary at approval time
    ("no unsuccessful outcomes in the sample"; "43 of 66 events come from one library") would be cheap
    and honest.
15. **Use the schema's identity and linkage elements.** None of the later three uses `EventSource/EventId`,
    `SessionId` or `EventChain`, although each source has natural values for them (Windows record and
    logon IDs, span and parent span IDs). A hint in the question text would improve all three.
16. **Judge an event's time against the source before judging it against the arrival time.** The times
    check failed csv-mixed's correct 2020 dates for being more than a year before arrival, then told the
    model to take the year from the stream, and the model did. Before calling a time implausible, the
    check should look for it in the input record: if the record's own text holds the same date, the
    time is right however old it is. Only a time whose year is not in the record should get the
    `stroom:format-date` advice. The message should not assume the cause, and advice that cannot refuse a
    candidate should be just as careful as a gate, because the model acts on both.
17. **Measure coverage by what became data, not by what a match spanned.** Coverage counted the header,
    read correctly into a variable, as lost, and counted jim's row, swallowed by a regex, as consumed. A
    line should count as consumed when some part of it is written as a `data` value or read into a
    `var`, not when it falls inside a match.
18. **Count source rows against events for line-based input.** csv-mixed lost a row while every gate
    passed, because completeness counts from the parser's records and the parser made one record of the
    whole file. For a line-oriented input, the non-blank lines (less a header the parser read) should be
    compared with the events plus declared skips. A parser that makes one record from many lines of
    line-oriented text should also be flagged, which the yield check would do if it were on in
    *Standard*.

## Proposed code changes

This section takes the list above and says where in the code each change belongs, what the code does
now, and what it should do instead. A2 has been built (commit `d7de070fbd`); nothing else here has been
implemented yet. A1 was rewritten on 1 December 2026. A second reviewer checked every
reference and claim in it against the code on 27 November 2026, and the section was corrected from that
review.

Paths are relative to `stroom-learning-flow/stroom-learning-flow/src/main/java/stroom/learningflow/`
unless they begin with a module name. Line numbers were checked again against commit `9e18a95df3`
(which reworks the Supervisor's REST interface and the Learning Flow screens), plus the uncommitted
`ErrorReceiverProxy` fix in the working tree.

### Before starting: corrections to the list above

- **A parser does not drop lines without an error.** A line that no Data Splitter expression matches is
  logged as an "unmatched content" error
  (`stroom-pipeline/src/main/java/stroom/pipeline/xml/converter/ds3/DS3Parser.java:537`), unless the
  configuration sets `ignoreErrors`. Serving counts those errors into its coverage
  (`fragment/ServedStream.java:84`), but they do not appear on the stream's error stream, so a person
  does not see them (netfilter streams 2241 to 2247). A stream from which the parser reads no records at all is held back
  (deferred) and a relearning is opened (`Judging.inputShortfall`, `stage/Judging.java:146`). The gap
  is a partial loss that stays within the coverage threshold; see
  [C1](#c1-act-on-partial-parser-drops-when-serving-item-5).
- **Item 1 goes against a deliberate decision.** The class comment of `DeclaredSkips`
  (`scoring/DeclaredSkips.java:49`) says "there is deliberately no limit on how much of a stream may be
  skipped", and relies on a person reading the count instead. records-jsonl shows that the count did
  not reach the person. Since commit `b4ba195a6e` it does, but only in a fold that nothing points to when
  every check passed
  ([D2](#d2-show-the-approver-what-the-numbers-dont-say-items-1-and-14)).
  [A1](#a1-refuse-a-translation-that-makes-too-few-events-by-configuration-item-1) keeps the decision: no amount of skipping
  is refused by completeness. How many records a feed may skip is instead a setting on the yield check,
  which is a gate under Strict.
- **Related bugs.** `docs/learning-flow-possible-bugs.md` records the same faults from the serving side.
  Bug 17 (a translation that fails outright on a changed format is not treated as drift) is the serving
  half of [A1](#a1-refuse-a-translation-that-makes-too-few-events-by-configuration-item-1) and the gateway-audit drift-2 and
  drift-3 results. Bug 18 (a first candidate that fails only on unseen records gives the learner up) is
  [B1](#b1-dont-give-up-when-a-candidate-fails-only-on-unseen-records-item-11). Their fixes should be
  designed once, together.
- **Not proposed:** item 6 (scoring robustness by perturbing held-out records) and the second half of
  item 1 (checking that a skip reason does not contradict its record). Both are larger than what they
  would catch here. Item 2 is narrowed to the one warning that mattered; treating every Saxon warning as a
  fault would refuse correct stylesheets.

### Summary

| Change | Items | Lines (main + tests) | Would have caught | Main risk |
|---|---|---|---|---|
| [A1](#a1-refuse-a-translation-that-makes-too-few-events-by-configuration-item-1) Refuse a translation that makes too few events, by configuration (built) | 1 | 30 + 60 | records-jsonl, under Strict (now also refused by A2); any other way of skipping most records | Strict refuses feeds with many headers or heartbeats until tuned |
| [A2](#a2-refuse-templates-whose-priorities-tie-item-2) Refuse templates whose priorities tie | 2 | 330 + 380 | records-jsonl, while learning; any tie met while serving, by relearning | One record's tie defers a whole stream |
| [A3](#a3-score-elements-written-with-no-value-item-3) Score elements written with no value | 3 | 280 + 200 | gateway-audit batch 2 | Misreading a schema's types; placeholders |
| [B1](#b1-dont-give-up-when-a-candidate-fails-only-on-unseen-records-item-11) Park rather than give up when a candidate fails only on unseen records | 11 | Step 1: 25 + 120; step 2: 150 + 150 | auditd-ausearch giving up | More sessions waiting for a person; cost of extra rounds |
| [B2](#b2-keep-the-evidence-of-every-attempt-item-11) Keep the evidence of parked and given-up attempts | 11 | 70 + 60 | (diagnosis of auditd-ausearch) | Reading rows stored before the change |
| [B3](#b3-sample-every-kind-of-record-item-4) Sample every kind of record | 4 | 230 + 150 | gateway-audit, once sampling works at record depth | The sample changing between questions |
| [C1](#c1-act-on-partial-parser-drops-when-serving-item-5) Act on partial parser drops when serving | 5 | 70 + 100 | None observed: a partial loss within the gate | Relearning noisy feeds over and over |
| [D1](#d1-question-text) Question text | 7, 8, 9, 10, 12, 13, 15 | 25 + 20 | Unmeasured: events-fragments, windows-security, nested-entries, netfilter and others, if the model follows it | No measured effect; regressions elsewhere |
| [D2](#d2-show-the-approver-what-the-numbers-dont-say-items-1-and-14) Show the approver what the numbers don't say | 1, 14 | 90 + 90 | gateway-audit's skips, folded away under a pass; improvement drafts with no findings | Notes on most drafts, so nobody reads them |
| **All** | | **about 1,270 + 1,330** | | |

**How the line counts were estimated.** Each count is new or changed lines, including the javadoc and
comments the project requires, from the size of the code each change touches and of similar code
already in the module (for example `CompletenessScorer` is 122 lines and `LiteralsScorer` 162). They are
estimates to compare the proposals with, not commitments: expect them to be out by as much as half
either way. Tests are usually as large as the code, because each change needs a regression test that
fails before it, and the session tests need fixture streams and recorded model turns.

**How each proposal is set out.** *In short* says what the change does and why, in plain terms. The
*Example* uses the data from this review. *Now* and *Change* give the code as it is and what it should
become, with references. *Test* names the regression test. *Size* breaks down the line count, and
*Risks* says what could go wrong.

Only A2, and A1 under Strict, refuse anything that the Poor results did. The fall-through and fallback problems (items
8, 12 and 13) are covered only by new question text in D1. Nothing would refuse a stylesheet with no
catch-all, or an `xsl:otherwise` that asserts `Logon`.

### A. Scoring

#### A1. Refuse a translation that makes too few events, by configuration (item 1)

*Rewritten a third time on 1 December 2026, and built the same day (not yet committed). Earlier versions
were dropped for these reasons:*

- *The first version scored a translation that skips every record 0.0 in the completeness scorer. That
  refused a correct stylesheet wherever a single heartbeat record is judged alone.*
- *The second version gave the model a refinement turn on any advice after a pass. An independent review
  found that warnings are already everywhere, that "keep the better" picks the wrong candidate, that
  parking leads nowhere, and that replay and the token budget were not handled.*
- *The third version held any translation that makes no events for a person. That works, but its line at
  zero events is a rule built into the code: a translation that makes 1 event from 1,000 records has
  almost as little behind it.*

*The decision is to use the yield check, which already measures events out per record in, and to set it in
configuration rather than add a rule.*

**In short.** Yield counts events, and a declared skip is not an event (`Records.parsed` leaves skip markers
out, `scoring/Records.java:95`). A translation that declares most records skipped therefore scores low on
yield. Under the **Strict** preset, yield is now a gate at 0.9, so such a translation is refused while it
is still being learned, and the model is told why. Skips stay unlimited as far as completeness is concerned.
How many a feed may have is now a setting for the feed, which a person lowers if they find that the feed
really has fewer events than records and the system cannot learn it otherwise. Lenient and Standard are
unchanged: yield is off in both.

**Example.** records-jsonl's first-run candidate made 0 events from 12 records, every one declared skipped.
Under Strict, yield scores 0.0 against a gate of 0.9, and the model is told:

```
ERROR: Yield scored 0.0 against a threshold of 0.9 (a gate)
WARNING: 0 record(s) from 12 input record(s) is 0.0 per unit against an expected 1.0. 12 record(s) were
         declared skipped, and a declared skip is not an event. Translate any skipped record that is an
         event. Do not make up events for records that are not: the expected yield is set for this feed,
         and a person can lower it.
```

A feed where a quarter of the records are legitimately headers or heartbeats scores 0.75, and is refused
under Strict until a person lowers the threshold or sets the expected ratio to 0.75. That is intended.

**What was built.**

1. **The Strict preset** (`stroom-core-shared/.../shared/CheckPreset.java`). Yield is a gate under Strict
   (it was advice), with a threshold of 0.9 (it was 0.8). The preset's description now says that the
   business rules and record counts are gates, and that nearly every record must become an event. A
   document saved with the old Strict settings keeps them, and is shown as a set of its own, since its
   settings no longer match the preset.
2. **The yield message** (`scoring/YieldScorer.java`). Where too few events came out and records were
   declared skipped, the message says how many, that a declared skip is not an event, and not to make up
   events for records that are not, since a person can lower the expected yield. Without this, a model
   told only a ratio is pushed to invent events to raise it.
3. **Held records are not judged on yield** (`learning/Conversation.java`, `heldTo`). The conversation runs
   a candidate over each record of the held stream that fell short, judging each one alone, with the step's
   whole scorecard. Yield measures a whole stream, so a single held record rightly declared skipped would be
   0 events from 1 record and refuse a correct stylesheet. `heldTo` now judges with every check but yield.
   The serving bar (`Judging.recordBar`) and the corpus already leave yield out, because it does not judge
   records one at a time (`Check.judgesRecords`).

**Tests.**

- `TestConversation.aHeldRecordDeclaredSkippedIsNotFailedByTheYieldGate`: a stylesheet that declares a
  heartbeat skipped, a held heartbeat record, and yield as a 0.9 gate. It failed before change 3 ("Yield
  scored 0.0 against a threshold of 0.9 (a gate) … 0 record(s) from 1 input record(s)") and passes after.
- `TestYieldScorer`: a step with 3 records in and 1 event and 2 skips out scores 1/3, and its message names
  the skips. The skip words are added only where too few events came out and some were skipped.
- `TestCheckPreset`: Strict's yield is a gate at 0.9.

**What A1 doesn't do.**

- **Lenient and Standard.** A document on either, with yield off, still accepts a translation that makes
  no events, and on Automatic promotion it goes live. That gap is accepted: a document that wants
  protection uses Strict, or turns yield on.
- **Serving.** gateway-audit drift-3 (stream 2238), 27 of 27 records skipped while serving, is not
  covered. Yield judges a candidate, not a served stream. That belongs with bug 17 and A2's steps 5 and 6.
- **Telling the model about advice after a pass.** Advice reaches the model only beside a failed gate, or
  where the flow step has a transition for it. A general turn to act on advice after a pass was considered
  and held back (see the second version's reasons above). Item 16, the times message, should be fixed
  first.

**Risks.**

- *Strict refuses more.* Feeds with many headers, heartbeats or separator lines (auditd-ausearch's `----`
  lines, CSVs with banner rows) now fail Strict until a person tunes yield. The yield message, and the
  learner giving up or parking with yield named, are how a person finds out. Whether that is clear enough
  should be checked on the next review run.
- *Two-sided.* Yield also falls for too many events: a translation that makes two events per record scores
  0.5. That is no change, but under a gate it now refuses.
- *A threshold is still a line.* 0.9 is a judgement. It is in configuration, shown with the preset, and
  can be changed per document, which is the difference from the third version.

A2 (refuse templates whose priorities tie) is built. Its design, the checks made against Stroom's Saxon,
and how it was built are in [Appendix E](#appendix-e-a2-as-designed-and-built).

#### A3. Score elements written with no value (item 3)

**In short.** An element such as `<Id/>` is valid against most schemas but says nothing. In gateway-audit
it meant that the user who did something was missing from 9 of 10 events, and no check noticed. After
this change, any element that the target schema says should hold a value, written with no value, counts
against the event, whatever the target schema is.

**Example.** gateway-audit's second batch gives the user in attributes:

```xml
<transfer seq="51201" … direction="upload" outcome="success">
  <user id="u-50310" name="d.reyes" displayName="Daniel Reyes" domain="CORP-US"/>
```

The learned stylesheet reads only the child element `user/name`, so it writes:

```xml
<EventSource> … <User><Id/></User> … </EventSource>
```

After A3 the event fails the new check, and the model is told:

```
WARNING: Record 3: EventSource/User/Id is written with no value. Leave an element out where the record
         does not give its value, rather than writing it empty or with a placeholder.
WARNING: 9 of 10 records have elements written with no value.
```

These pass, because the schema does not expect a value in them, or the value is in an attribute:

```xml
<Data Name="lockName" Value=""/>          <!-- has attributes -->
<EventSource> … </EventSource>            <!-- holds child elements, not a value -->
```

With another target schema the same rule applies to its own elements. For example, for a schema
declaring `<xs:element name="Host" type="xs:string"/>`, an empty `<Host/>` is flagged.

**Now.** `<User><Id/></User>` and `<Object><Id/><Name/></Object>` are valid against event-logging,
because `Id`, `Name` and `HostName` are plain `xs:string`, and an empty string is a valid `xs:string`.
No check looks at whether an element that should hold a value has one.

**Why not in the schema.** The schema is the natural place for this rule: a restricted type, such as
`xs:string` with the pattern `.*\S.*`, used for the identifying elements, would refuse them. But
event-logging is a separate, versioned project used by every producer, and tightening it would break
existing hand-written translations, so it needs a new schema version. That is worth proposing to the
event-logging project. Learning Flow also targets any schema, and other schemas may be just as loose, so
it needs its own check either way.

**The rule.** An element whose schema type holds a value (a simple type, or a complex type with simple
content), written with no text and no attributes, says nothing. It should have been left out. The rule
names no elements, so it works for any target schema, and for event-logging it catches every case
above. The attribute exclusion keeps `<Data Name="x" Value=""/>` from being flagged. Elements whose type
is meant to be empty, or holds only child elements, are never flagged.

**Change.**

1. **Read value types from the schema.** Add `ContentModels.holdsValue(String elementName)`
   (`scoring/ContentModels.java`). `ContentModels` already reads the target XSD for the conformance
   hints. It indexes element declarations by local name (`index`, line 235), and follows named and inline
   types, `ref`, `group` and `extension`. Today it records named simple types only when they are
   enumerations (line 262), so it also needs to record every named simple type.
   - `holdsValue` returns `TRUE` when every declaration of the name has a value type: a built-in `xs:`
     type, a named or inline simple type, or a complex type with `simpleContent`.
   - It returns `FALSE` when every declaration is complex with element-only or empty content.
   - It returns unknown (an `Optional.empty()`) where the declarations disagree, or a type cannot be
     resolved, and the scorer does not flag the element. This follows the class's rule of leaving out
     what it cannot follow rather than guessing.
   - Declarations are keyed by local name, not by parent, so an element named the same with different
     kinds of type in different places is not judged. `parentOf` (line 430) returns a type name as often
     as an element name, so it cannot reliably be used to tell them apart.
2. **Share the loaded schema.** `SchemaConformanceScorer` loads and caches `ContentModels` for a target
   (`contentModels`, line 95; `key` and `load`, lines 264 to 276). With no target it uses every schema in
   the `EVENTS` group (`constraint`, line 199). Move the cache, `key`, `load` and `constraint` into a
   small shared class, injected into both scorers, so that the new scorer judges against the same
   schemas as conformance, with the same rule for no target.
3. **The scorer.** A new `EmptyValueScorer` in `scoring/`, following `BusinessRulesScorer`. Read the
   events with `OutputRecords.ofTransformed(step)` (`scoring/OutputRecords.java:71`). Walk each event's
   elements, and flag any element with no child elements, no attributes and only whitespace text, for
   which `holdsValue` is true. Return the failing record indexes in the `Score`, so that
   `Verdict.failingRecords` sees them. The diagnostic names the element and its path
   (`EventSource/User/Id`), and says to leave an element out rather than writing it empty or with a
   placeholder.
4. **The question text.** Add to `Template.TRANSFORMATION_RULES` (`learning/Templates.java:256`): leave
   out an optional element whose value the record does not give, rather than writing it empty or with a
   placeholder such as `unknown`. This matters because the check gives the model a reason to fill the
   element with something, and a placeholder is worse than an empty element, since it looks like data.
   gateway-audit's session ID written as the user is that fault already.

A new check touches these places:

- A value in the `Check` enum
  (`stroom-core-shared/src/main/java/stroom/learningflow/shared/Check.java`), constructed with
  `judgesRecords` true. That flag is what puts it in the bar a served record is held to
  (`Judging.recordBar`, `stage/Judging.java:87`). Optionally add it to `MEANING`
  (`scoring/Scorecard.java:48`) as well, which also applies it to the single event judged in the target
  question.
- A matching `<NAME>_SHORT` value in `StepOutcome`, because `Check.shortfall()` (`Check.java:114`) looks
  it up by name.
- A case in `CheckPreset.setting` (`CheckPreset.java:80`): advice in every preset, as `LiteralsScorer`
  is outside Strict. An empty `xs:string` is valid and a schema may mean something by it, so the check
  should prove itself on real feeds before it can refuse anything. As advice, it does not reach the
  model when the candidate passes its gates: advice is put to the model only beside a gate that failed,
  or where the flow step has a transition for it. A general turn to act on advice after a pass was
  considered for [A1](#a1-refuse-a-translation-that-makes-too-few-events-by-configuration-item-1) and held back (see the reasons given there).
  A person sees A3's shortfall under **What the checks found**.
- Its wording in `FlowWords` (line 122) and in the client's `PlainWords` (lines 113 and 149).
- The scorer in the scorer list in `element/StageFactory.java:234`, and in the test fixture
  `src/testFixtures/java/stroom/learningflow/scenario/Scenarios.java:172`. Scorers are listed there, not
  bound with Guice.

Existing documents still load without the new check (`CheckSettings.complete`).

**Not covered.** A placeholder (`unknown`, `-`, `N/A`) or a value copied from the wrong field passes
both the schema and this check. Catching those would be a separate check.

**Tests.**

- `TestContentModels` (`stroom-learning-flow/stroom-learning-flow/src/test/java/stroom/learningflow/scoring/`),
  for `holdsValue`: against event-logging 4.1.0, `Id`, `Name` and
  `HostName` hold values, and `User`, `Device` and `Object` do not. A name declared with different kinds
  of type in different places is unknown.
- A new `TestEmptyValueScorer`: gateway-audit's batch 2 output fails, naming `User/Id`; the same events
  with `User` left out pass; `<Data Name="x" Value=""/>` passes; and an output against a small,
  non-event-logging test schema is judged by the same rule.

**Size.** About 280 lines of main code and 200 of tests, plus about 40 lines moved:

- `ContentModels.holdsValue` and recording every named simple type: about 60 lines.
- The shared cache of loaded schemas: about 60 lines in a new class, with about 40 lines moved out of
  `SchemaConformanceScorer`.
- `EmptyValueScorer`: about 120 lines.
- The new check's entries in `Check`, `StepOutcome`, `CheckPreset`, `FlowWords`, `PlainWords`,
  `StageFactory` and `Scenarios`: about 30 lines in all.
- Question text: 3 lines (counted under D1 if done there).
- Tests: `holdsValue` cases in `TestContentModels` (about 60 lines), `TestEmptyValueScorer` with a
  small test schema (about 140 lines).

**Risks.**

- *Misreading a schema.* `ContentModels` reads XSD itself, and was written for hints, where a mistake
  costs little. Here a mistake either misses empty elements silently or flags elements that are meant to
  be empty. The "unknown means not judged" rule keeps the second rare, at the cost of the first. Testing
  against event-logging 4.1.0 and at least one other schema is essential.
- *Placeholders.* Telling the model that an empty element is wrong invites `<Id>unknown</Id>`. The
  question-text change asks it to leave the element out instead, but nothing checks that it does.
- *It runs on the serving path.* With `judgesRecords` true, the check judges every served event. The
  walk is cheap, with a map lookup per element, but it is new work on every record of every stream. It
  should be measured on a large feed before it is on by default.
- *Moving the schema cache.* Moving it out of `SchemaConformanceScorer` changes a check that works today.
  The conformance tests must pass unchanged.
- *A new check is a visible change.* It appears in every document's checks and in the UI, and its
  name and wording need agreeing.

### B. The learning session

#### B1. Don't give up when a candidate fails only on unseen records (item 11)

*Step 1 built on 1 December 2026, not yet committed. `Learning.learnAndBind` parks in the worker with the
verdicts kept (`parkedJudged`), and the reason is "The candidate passed on the sample but failed the gate
… over the whole stream, on records the model was not shown. Raise the sample size, then edit the
translation turn and re-run." Outside the worker it still gives up. The regression test is
`TestScenariosScoring.scenario7…IsParkedForAPerson`, which expected a give-up before. Step 2 is not
built; after the fourth run it matters less than the fallback fault (items 8, 12 and 13), since nothing
was given up in that run.*

**In short.** The model learns from the first part of a stream and is then judged on all of it. If the
rest of the stream holds records it never saw and its translation fails on them, Learning Flow gives up
on the learner for good. After this change it parks for a person instead (step 1) and, later, first
shows the model the records that failed and lets it try again (step 2).

**Example.** auditd-ausearch, as it ran on 26 November and as it would run after each step:

| | Today | After step 1 | After step 2 |
|---|---|---|---|
| Turn 6 | The XSLT passes on the 8 KB sample | Same | Same |
| Judged on the whole stream | Schema conformance 0.65; a gate fails | Same | Same |
| Then | Given up. The stream errors with "Given up: Candidate failed the gate Schema conformance" and the learner never learns again unless a person resets it | Parked, with the reason "The candidate passed on the sample but failed Schema conformance on records the model was not shown.. Raise the sample size, or edit the translation and re-run." The stream waits | The model is asked again, shown up to five of the records that failed and why, each with the schema's complaint about its event. Only if ten rounds do not clear the stream is it parked |

**Now.** `Learning.learnAndBind` (`stage/Learning.java:562`) gives the learner up, and wakes its waiting
streams to error them, as soon as the candidate fails a gate on the whole stream. The abandoned branch a
few lines above (line 548) parks in the worker instead, and so does `relearnUnderClaim` (line 582, parking
at 608). The rounds in `settle()` (line 863) only start after a `Promoted` or `Rebound` decision.

**Change**, in two steps.

**Step 1.** At line 562, mirror line 548: when `recorder.worker()`, park rather than give up, and do not
call `wake(learner)`. Outside the worker, giving up stays as it is. Two details:

- Use a `parked` overload that carries the verdicts (see B2). The existing one (line 929) builds the
  `StageRun` with no verdicts.
- The park reason must say what a person can do. Resuming replays the recorded turns
  (`stage/Learning.java:206`), so **give more** (`stage/SupervisorActions.java:86`) reproduces the same
  candidate, fails the same gate and parks again. **Learn again** (`SupervisorActions.relearn`, line
  171) does not help either: it marks the learner, but a paused run keeps its claim on the pipeline, and
  only give more, edit and re-run, and finish with Unknowns reopen it (see
  `docs/learning-flow-paused-runs.md`). What changes the outcome is a larger sample size together with
  **edit and re-run** (`SupervisorActions.amend`, line 127). A hint left for the learner through the
  Supervisor's guidance is read afresh before every question (`stage/Learning.java:770`), so it reaches
  the model in the questions asked after the edited turn, but not in the answers that are replayed. Say
  so in the reason, e.g. "The candidate passed on the sample but failed Schema conformance on records the
  model was not shown. Raise the sample size, then edit the translation turn and re-run."

**Step 2.** Before parking, give the model further rounds, as `settle()` gives a promoted candidate.
`relearnUnderClaim` cannot be reused as it is, because it assumes an incumbent `Binding`. Pull out of it
the part that builds the opening feedback and calls
`learn(doc, learner, input, scorecard, opening, held, recorder)` (line 747), and call that from line 562,
up to `MOST_ROUNDS` (10) times. Three things differ from the relearning path:

- The `Judged` from `Judging.asLearned` (`stage/Judging.java:79`) has a null `fellShort`. Use
  `judged.failingRecords()` (`stage/Judged.java:181`) instead.
- Those indexes count output events with skip markers removed, not parser records, so they must be
  mapped back to parser records before the records are shown to the model. After any declared skip the
  two are out of step.
- That `Judged` carries none of the per-record evidence that `Judged.shortOf(Shortfalls)` (line 96)
  builds for `fullPass`, so the opening feedback must be built here, capped at `EVIDENCE` (5) records as
  `fullPass` caps it.

**Test.** A learning-session test in `stroom-app/src/test/java/stroom/learningflow/`, beside
`TestScenario53TheCorpusSurvivesARestart`, with a stream whose last records are of a kind not in the
sample, and a recorded advisor whose first candidate fails them. In the worker, the session must park
with the verdicts kept. It gives up today.

**Size.** Step 1: about 25 lines of main code and 120 of tests. Step 2: about 150 lines of main code
and 150 of tests.

- Step 1: the parked branch at line 562, the `parked` overload that carries verdicts (shared with B2),
  and the wording of the reason.
- Step 2: pulling the shared part out of `relearnUnderClaim` (about 60 lines moved, 20 new), mapping
  failing output events back to parser records (about 50 lines), building the opening feedback (about
  40 lines), and the loop (about 20 lines).
- Tests: a session test with a recorded advisor needs a fixture stream and a recording; about 120 lines
  for step 1, and more recorded turns for step 2.

**Risks.**

- *More sessions waiting for a person.* Every learner that would have given up now parks. The streams
  behind it wait rather than error, so a feed whose data never fits keeps its streams held back until
  someone acts. The Learning Status tab must make parked learners obvious.
- *"Give more" does not help.* Resuming replays the recorded turns, so giving a parked session more
  budget reproduces the same failure. The park reason says so, but a person may still try it first.
- *Cost (step 2).* Each round is another conversation with the model; auditd-ausearch spent 324,575
  tokens in one. Ten rounds could spend ten times that on a stream that cannot be learned. The existing
  spending budgets still apply, but `MOST_ROUNDS` may be too many here.
- *Showing the wrong records (step 2).* If the mapping from output events to parser records is wrong,
  after a declared skip for example, the model is shown records that did not fail and is misled. The
  mapping needs its own tests, with skips in them.

#### B2. Keep the evidence of every attempt (item 11)

*Built on 1 December 2026, not yet committed. `Sessions` keeps the evidence whenever the run has
verdicts, parked and given-up runs included. `CheckResult` gains `failingRecords` (the positions of the
output events that fell short, counting from 1, at most 20) and `failing` (how many in all), written only
when there are some, so older rows read and are written as before. They are positions in the
translation's **output**, not the stream's records: after a declared skip the two differ, which the
evidence's javadoc says. The Learning Status tab adds them to the check's line, e.g. "Valid against the
target schema: 65%, a gate it fell short of, needing 100%; events 2, 4 and 5 of its output fell short,
and 23 more". D2, being built elsewhere, also changes `CheckResult` and `Evidence`; the two changes touch
different fields and lines.*

**In short.** When a learning attempt gives up or parks, the scores that explain why are thrown away, so
nobody can see afterwards what went wrong. After this change they are kept, along with which records
failed (by number, not by content).

**Example.** The attempt record for auditd-ausearch (attempt 17):

```
Today:        evidence = (empty)
After B2:     evidence = Compiles: passed · Uses only what it may: passed · Completeness: 100%, a gate
                         it passed · Schema conformance: 65%, a gate it failed (needs 100%)
              failing records = 21, 22, 30 …   (positions in the stream; illustrative)
```

A person can then open the stream at those records and see which kinds of record failed, without the
attempt itself storing any of the stream's text. (The numbers are illustrative: the real ones were not
kept, which is the point of B2.)

**Now.** `Sessions.carrying` stores an attempt's evidence only `if (bindingOf(run.decision()) != null)`
(`stage/Sessions.java:254`). A parked run returns earlier still, at line 240, before that line is
reached. So a given-up or parked attempt has an empty `evidence` column.

**Change.**

- Store the evidence when `run.verdicts()` is not empty, in the parked branch (line 240) as well as at
  line 254. With B1 step 1, the auditd-ausearch case becomes a park, so the parked branch is the one that
  matters.
- Update the comments that say evidence means a translation was written: `Sessions.java:252`,
  `Attempts.java:439` and `SupervisorAttempt.java:287`. Nothing that reads evidence assumes it. The only
  readers are `SupervisorService.attempt` (`doc/SupervisorService.java:941`) and the client's
  `FeedDetailController` → `Evidence.lines`, and `Evidence.line` already words a failed gate.

**What it will not tell you.** Evidence is one number per check, on purpose: "Only numbers are kept,
because the diagnostics quote the stream" (`Sessions.java:322`). For auditd-ausearch it would store
"Schema conformance 0.65", which the give-up reason already says. Which records failed is not kept
anywhere. To answer that without quoting the stream, also store the failing record indexes
(`judged.failingRecords()`) with the evidence. That is enough for a person to find the records in the
stream themselves.

**Size.** About 70 lines of main code and 60 of tests:

- `Sessions`: about 10 lines (storing evidence for parked and given-up runs).
- Failing record numbers: about 40 lines. Evidence is stored as JSON in one column
  (`AttemptsDao.evidence`, `stroom-learning-flow-impl-db/.../AttemptsDao.java:442`), so the numbers can
  go into the same JSON without a database migration, provided old rows, which hold a bare list, still
  read.
- The client: about 20 lines to show the numbers under "How it was judged".
- Comments in `Sessions`, `Attempts` and `SupervisorAttempt`.

**Risks.**

- *Reading old rows.* If the JSON changes from a list to an object, every attempt stored before the
  change must still read. A test must load a row in the old shape.
- *Record numbers go stale.* They refer to a stream that may later be deleted or reprocessed. They are a
  pointer for a person, not a record of the data, and the UI should say which stream they refer to.
- *Little else.* Nothing that reads evidence assumes a draft exists, so the change is low-risk.

#### B3. Sample every kind of record (item 4)

**In short.** The model is shown the start of a stream. If a different kind of record only appears later,
the model never sees it and the translation gets it wrong. After this change the sample includes at
least one record of each kind in the stream, where it fits within the sample size limit.

**Example.** gateway-audit's file, and what the model is shown:

```
<export>
  <batch schemaVersion="3.0" site="LON">   10,865 bytes; 10 events with <user><name>…</name></user>
  <batch schemaVersion="3.1" site="NYC">    6,508 bytes; 10 events with <user name="…"/>
</export>
```

| | Shown to the model |
|---|---|
| Today | Batch 1, whole (it is already over the 8,192-byte limit, but the first child is always kept). Nothing of batch 2 |
| After B3 | Once the record boundary is known to be the events, events from batch 1 up to the limit, less one or two, plus the first event of batch 2, each inside its own `<batch>` element so the batch's attributes are still there |

The second shape, `<user name="…"/>`, is then in front of the model, and its translation can read both.

**Now.** `LearningPrefix.learningPrefix` (`stage/LearningPrefix.java:65`) shows the model a strict
prefix: the first `1 - heldOutFraction` of the lines (`wholeLines`, line 90), of the JSON array's items
(`wholeItems`, line 168), or of the root's children (`wholeChildren`, line 269), up to the sample size
limit. A kind of record that first appears late in a stream is never shown. The skeletons that could
tell kinds apart (`RecordSkeleton`, `stage/RecordSkeleton.java:40`) are used to choose one event of each
kind for the target questions (`TargetChecks.kindOf` and `representatives`,
`learning/TargetChecks.java:78, 256`), but not to choose the sample. The class comment says they are
used "when a sample is chosen", which is true of the target questions but not of the learning prefix.

**Why the simple change is not enough.** The obvious change is to add to the prefix one record of each
kind found only in the held-out records. On the test data that does not work:

- **gateway-audit.** The root has two children, both `<batch>`, of 10,865 and 6,508 bytes. The events
  are their children. `wholeChildren` cuts at the root's children, so it keeps batch 1, already over the
  8,192-byte limit, and has no room for batch 2, and nothing of an already-represented kind to drop.
  Sampling has to work at the depth of the records, which is known only once the record boundary is
  settled, after the split question.
- **Text.** `TargetChecks.kindOf` uses the text skeleton of a line, which is so fine that nearly every
  line is its own kind (`netfilter.log` has 27 kinds in 30 lines, `apache-access.log` 32 in 35). Adding
  one of each unseen kind would pull in almost every held-out line. Text needs a coarser kind, such as
  the skeleton of the first few tokens.
- **auditd-ausearch.** Its records are blocks of lines between `----` lines. Taking one line out of its
  block would mislead the model. Here the remedy remains a larger sample.

**Change.**

1. For XML and JSON, choose the sample at the record boundary rather than at the root's children: once
   the boundary is settled, take records at that depth, re-close their ancestors as `wholeChildren`
   already re-closes the root, and add the first held-out record of each kind not yet in the sample.
   Where the size limit is reached, drop records of an already-represented kind from the end of the
   prefix to make room. Keep stream order. Before the boundary is settled, sample as now.
2. For single-line text, do the same with a coarser kind, and test it on the fixtures to check that it
   separates real record types without splitting on values.
3. Leave multi-line text as it is.

The corpus written at promotion is built from the same `learningPrefix` result
(`stage/Learning.java:474, 575, 660`, passed to `Corpus.entries`, `stage/Corpus.java:71`), so it stays
consistent with what the model saw, provided the new selection is made in `learningPrefix` itself.

**Test.** In `TestHeldOutRecords` or `TestSampleSizeLimit`
(`stroom-learning-flow/stroom-learning-flow/src/test/java/stroom/learningflow/stage/`), which test
`learningPrefix` today: an XML document of two large batches whose events differ in shape between
batches, with a record boundary at the events. The sample must include an event from each batch. It
fails today.

**Size.** About 230 lines of main code and 150 of tests. This is the largest change.

- `LearningPrefix`: choosing records at the record boundary rather than at the root's children, and
  re-closing their ancestors: about 120 lines.
- Choosing one record of each kind, and making room within the limit: about 60 lines.
- A coarser kind for single-line text: about 40 lines.
- Passing the record boundary to `learningPrefix` where it is known: about 10 lines at its callers.
- Tests: in `TestHeldOutRecords` or `TestSampleSizeLimit`, with gateway-audit and the text fixtures.

**Risks.**

- *The sample is no longer a run of the stream.* Records taken from far apart lose what was between them,
  such as a header line or a batch's opening. The model may draw wrong conclusions about order or
  context. Re-closing the ancestors keeps the batch attributes, but a text header line could be lost.
- *The sample changes between questions.* The record boundary is settled by the split question, so the
  parser question and the transform question would see different samples. Recorded sessions replay
  their turns, so the sample chosen must be recorded with the session, or a resumed session would be
  asked about a different sample than it answered.
- *What "a kind" is, for text.* Too fine, and every line is its own kind (as now); too coarse, and real
  differences are missed. The threshold needs tuning on the fixtures and will still be wrong for some
  feeds.
- *The held-out records change.* A record of a new kind moves from the held-out part into the sample, so
  the judgement on unseen records is made on fewer kinds. A promotion then says less about how the
  translation will do on kinds it has not seen.
- *The corpus must match the sample.* The regression corpus is built from the same `learningPrefix`
  result. If the selection is ever made outside `learningPrefix`, the corpus and the sample will differ.

### C. Serving

#### C1. Act on partial parser drops when serving (item 5)

**In short.** When a feed's format changes slightly, the parser may fail to read a few lines of each
stream. If the loss is under the coverage threshold (10% under the Standard preset), the stream is
served without those lines, the parser's errors are not shown to anyone, and nothing asks for the
translation to be relearned. After this change the learner is marked to learn again, and a configuration
that hides such errors is refused.

**Example.** A firewall feed in which a new device starts sending two lines in each forty that the parser
does not match:

| | Today | After C1 |
|---|---|---|
| Coverage | 38 of 40 records, 95%: above the 90% gate | Same |
| The stream | Served with 38 events; the 2 lines are lost; the error stream shows only "Served by …" | Served the same way |
| Afterwards | Nothing; every later stream loses its 2 lines too | After a few such streams in a row, the learner is marked to learn again: "the parser could not read 2 of 40 lines of the last 3 streams" |

And a candidate parser written with errors switched off:

```xml
<split delimiter="\n" ignoreErrors="true"> … </split>
```

fails to compile, with "A learned parser may not set ignoreErrors: a line it cannot read must be
reported."

**Now.** A line that no Data Splitter expression matches produces no record, and the parser logs an
"unmatched content" error for it (`DS3Parser.java:537`; also lines 150 and 293). The served run counts
those errors into `InputRead.errors` (`fragment/PipelineFragmentRunner.java:400`), and
`ServedStream.coverage` (`fragment/ServedStream.java:84`) is `records / (records + errors)`. If that is at
or above the coverage gate (0.9 in the Standard preset, `CheckPreset.java:85`), `Judging.inputShortfall`
(`stage/Judging.java:166`) lets the stream through. It is served, and nothing asks for a relearning.

No stream in the instance shows this. Netfilter drift-3 lost 9 of 40 lines, fell below the gate and was
relearned ([what happened to the drift files](#what-happened-to-the-drift-files)). But a feed that loses,
say, 2 lines in 40 would be served at 95% indefinitely. The parser's errors are not on the stream's error
stream either, so nobody would see them.

Two other points:

- `ignoreErrors` turns the errors off. The question text forbids it (`learning/Templates.java:184, 219`),
  but `DataSplitterCompiler` (`extraction/DataSplitterCompiler.java`) does not refuse it. A configuration
  that sets it drops lines with no error at all.
- `Template.EXTRACTION_RULES` (`learning/Templates.java:185`), the question text for the parser, already
  says "Every line of the input should be consumed by a match that emits a record".

**Change.**

1. Refuse `ignoreErrors` in `DataSplitterCompiler`, so that a dropped line is always an error. This is
   enforcing a rule the question text already states.
2. Where `Stage` checks the served input (`stage/Stage.java:605`), treat parser errors on a stream that
   met the coverage gate as drift. Don't defer the stream, since its coverage met the gate, but mark the
   learner with `LearnerStates.markForRelearning(learner, docUuid, reason)`
   (`stage/LearnerStates.java`), giving the number of unmatched lines as the reason. A feed whose format
   has changed then gets a new translation, instead of serving 90% of its records indefinitely. A learned
   parser is meant to consume every line, so any parser error on a served stream is a sign of drift.
   To avoid a relearning for every stray line, this could need a few such streams in a row, using the
   rolling record that `LearnerStates.rolling` already keeps.

**Not proposed:** requiring a catch-all regex in the parser that passes unmatched lines on as records. It
looks like the direct fix, but it would hide the drift that serving catches today. With a catch-all,
every drift-1 line becomes a record, so the parser no longer reads "no records". There are no parser
errors, so coverage is 100%. The XSLT's catch-all declares 30 skips, which completeness accepts. The
stream would be served as "0 events, 30 skipped". Learning-time input coverage would also always be 100%,
so it would stop guarding against a parser that matches nothing properly.

**Test.** A `DataSplitterCompiler` test that a configuration with `ignoreErrors` is refused, and a
`Judging` test that a served stream with 4 parser errors in 40 records marks the learner for relearning.

**Size.** About 70 lines of main code and 100 of tests:

- `DataSplitterCompiler`: about 20 lines to refuse `ignoreErrors`.
- `Stage`: about 50 lines to mark the learner after parser errors, using the rolling record.

**Risks.**

- *Relearning noisy feeds.* Some feeds always carry the odd line that is not a record (a truncated line,
  a stray banner). If every parser error counts as drift, they will be relearned over and over, at a cost
  in tokens. Requiring several streams in a row, and perhaps a minimum share of lines, limits this, but
  the right numbers are guesses until tried.
- *Refusing `ignoreErrors` on relearning.* `DataSplitterCompiler` compiles only candidates, so parsers
  serving today are not affected. But a relearning starts from the serving configuration, and if that
  sets `ignoreErrors`, the first candidate will be refused until the model removes it. This costs a turn.
- *The errors are still invisible.* C1 does not put the parser's errors on the stream's error stream.
  Doing that may be wanted too, but would change what operators see on every served stream.

### D. Question text and the approver

#### D1. Question text

**In short.** Several of the faults were the model doing something the question never told it not to:
asserting `Permit` without evidence, inventing `Production`, putting IDs into `Description`. These are
changes to what the model is told, not checks, so they are cheap but their effect is not certain.

**Example.** The additions to the transform's rules, in the style of the existing text:

```
End the stylesheet with a catch-all template, priority="-1", that writes <Skipped … reason="…"/>, so
that no record falls through to XSLT's built-in rules. A catch-all or an xsl:otherwise must never write
a particular action such as Logon, or a verdict such as Permit: write Deny, Permit or Success only where
a field of the record states it. Leave out an optional element whose value the record does not give,
rather than writing it empty or with a placeholder. System/Environment is required: where the record
does not give it, use stroom:meta('Environment'). Put a record's own ID in EventSource/EventId, a
session or logon ID in EventSource/SessionId, and parent and child IDs in EventChain/Activity. Use
Description only for what has no typed element.
```

With that text, netfilter's `xsl:otherwise` would be expected to record the packet without `Permit`, and
windows-security would be expected to put the logon ID in `SessionId`.

These are guidance to the model, not checks. They are cheap, but whether they work can only be measured
by re-running this review. Each change to the built-in text raises `Templates.VERSION`
(`learning/Templates.java:44`, now 11), so that runs asked with the older text can be told apart
(`learning/AskedWith.java:107`). Parked sessions keep the text they were asked with in any case, because
the text is recorded with the attempt.

In `Template.TRANSFORMATION_RULES` (`learning/Templates.java:256`):

- **Items 8, 12 and 13.** End the stylesheet with a catch-all template, `priority="-1"`, that writes the
  `Skipped` marker, so that no record falls through to XSLT's built-in rules. A catch-all or an
  `xsl:otherwise` must never assert a particular action such as `Logon`. Write `Deny`, `Permit` or
  `Success` only where a field of the record states it.
- **Item 9.** `System/Environment` is required by the schema, so it cannot simply be left out. Where
  the record does not give one, take it from the stream (`stroom:meta('Environment')`) rather than
  writing `Production`. `LiteralsScorer`
  already flags any literal year, date or region time zone, and any literal equal to one of this
  stream's Feed, Environment, System, Type, StreamType or TimeZone headers
  (`scoring/LiteralsScorer.java:46`). It does not flag invented values such as `Production` or
  `Unknown`; those could be added to it as advice. The rules already say "never write a year as a
  literal" (line 262).
- **Item 15.** Use `EventSource/EventId` for a record's own ID, `EventSource/SessionId` for a session or
  logon ID, and `EventChain/Activity` for parent and child IDs.
- **Item 10.** Use `Description` for what has no typed element, not for a copy of everything. Making this
  a scorer (a source value found only in `Description` scores lower) should wait until the question text
  alone has been tried.

In `Template.SPLIT_RULES` (`learning/Templates.java:161`), the split question, which settles what a
record is:

- **Item 7.** Ask whether lines share a correlation key, such as auditd's serial, and if so make one
  record of them.

**Size.** About 25 lines of question text and a `VERSION` change; about 20 lines of tests, where tests
compare the rendered questions.

**Risks.**

- *The effect is unmeasured.* A model may ignore the new rules, or follow them in ways that are worse
  (inventing an `EventId`). Only re-running the review on the same data shows whether they help.
- *Longer questions.* Every transform question grows by about 150 words, which costs tokens on every turn
  and may dilute the rules already there.
- *Event-logging only.* Most of these rules name event-logging elements. They must go into the
  event-logging guidance that `TargetSchema.isEventLoggingOrNone` selects, not into the text every
  schema is given.
- *Regressions elsewhere.* Data sets rated Good today may change. Re-running all of them, not only the
  Poor ones, is needed.

#### D2. Show the approver what the numbers don't say (items 1 and 14)

*Rewritten on 1 December 2026 against the code after commit `b4ba195a6e` ("Test button and review before
approve"), which built most of what the first version proposed, in a different way. The first version
computed a few notices when a draft was written and stored them with the attempt. The code now works out
what every check said when a person asks, and does not store it.*

**D2 is being built by someone else.** It no longer depends on A1, which was built as a change to the
yield check and the Strict preset. A yield shortfall shows under **What the checks found** like any other
check.

**In short.** A person approving a draft can now read everything the checks said, under **What the
checks found**. But nothing tells them to look when every check passed, so a skip count or a warning
stays folded away under "Completeness: 100%". After this change, the draft's scores say which checks had
something to say, and the approve question mentions them. Where a draft waits for a person although the
Learning Flow promotes automatically, because it learned from too few records, the reason is shown
beside them. A draft learned by improving a translation, which today gets no findings, is
judged again over the records it was accepted on.

**Example.** gateway-audit's second batch, as a draft awaiting review. Its error stream (2317) later
said "24 event(s), 3 record(s) declared skipped by the translation".

```
Today                                        After D2
──────────────────────────────────────────   ─────────────────────────────────────────────────────────
How it was judged                            How it was judged
  Completeness: 100%, a gate it passed         Completeness: 100%, a gate it passed, with a note
  Schema conformance: 100%, a gate it passed   Schema conformance: 100%, a gate it passed
                                             Completeness passed, but said something. Open What the
                                             checks found to read it.
▸ What the checks found                      ▸ What the checks found

Approve this translation? It is put to use   Approve this translation? Completeness passed with a
for this feed, …                             note. It is put to use for this feed, …
```

Opening the fold shows, in both cases, "24 event(s), 3 of 27 record(s) declared skipped by the
translation." under Completeness.

**Now.**

- **What the approver is shown.** The **Before you approve** section on the Learning Status tab
  (`DraftReview`, `stroom-core-client/.../component/DraftReview.java`) shows the draft's scores, one line
  per check, from the evidence stored when it was learned (`Sessions.evidence`,
  `stage/Sessions.java:326`). Beneath them is the **What the checks found** fold.
- **What the checks found.** Unfolding it calls `SupervisorService.fetchFindings`
  (`doc/SupervisorService.java:481`). That judges the draft again over the stream it learned from
  (`Stage.rejudge`, `stage/Stage.java:294`), with the checks as they are now. `Findings.of`
  (`stage/Findings.java`) lists every diagnostic of every check, including the `INFO` notices of checks
  that passed, so the skip count is there. `DraftReview.ordered` puts what fell short first, then what
  passed but still said something. The findings are worked out each time, not stored, because they quote
  the stream. They are shown only to someone with permission to view data. They are fetched only when the
  fold is opened (`FeedDetailController.readFindings`, line 364), because judging runs the translation
  over the whole stream.
- **What points to the fold.** The hint "Open What the checks found to read what the checks it fell short
  of said" is shown only where a check fell short (`FeedDetail.setFindingsWanted`, line 326, from
  `Evidence.fellShort`). The approve question (`Evidence.approveQuestion`, line 67) names only the gates
  and advice that fell short. Neither can do more, because the stored evidence (`CheckResult`) holds
  only a check's score and threshold, deliberately no text.
- **Drafts from an improvement.** `fetchFindings` refuses a run that improved a translation from the
  records it was accepted on (line 493), because there is no stream to judge it over. Such a draft has
  scores and nothing else.
- **What is no longer a gap.** The first version of D2 said the notices were dropped for a draft in review
  mode. The `Drafted` run still carries no diagnostics (`stage/Learning.java:730`), and `Verdict.notices`
  is still called only from `Judged` (`stage/Judged.java:157`). But that no longer matters to the
  approver, since the fold works them out again.

> **Replaced, 9 December 2026,** by Part 1 of
> [2026-12-09-learning-flow-stored-advice-plan.md](2026-12-09-learning-flow-stored-advice-plan.md), which
> builds items 1 to 4 and stores what the checks said, which makes item 5 unnecessary.

**Change.**

1. **Count what each check said.** Add `said`, a count, to `CheckResult`
   (`stroom-core-shared/.../shared/CheckResult.java`). `Sessions.evidence` sets it to the number of
   distinct diagnostics the check gave, across the steps it judged, as `Findings.of` counts them. It is
   a number, so the class's rule of storing no text holds. Rows stored before the change read it as 0,
   which shows what they show today. Add it to the `@JsonCreator` as a nullable `Integer`, as `score` and
   `threshold` are.
2. **Point to the fold.** `Evidence.line` adds ", with a note" to a check that was met and said
   something. `Evidence` gains `noted(List<CheckResult>)`, and `FeedDetail.setFindingsWanted` shows a
   second hint, "*Check* passed, but said something. Open What the checks found to read it", where no
   check fell short but one was noted. Where both happen, the fell-short hint is enough.
3. **Say it in the approve question.** `Evidence.approveQuestion` adds "*Check* passed with a note" for
   each noted check, after what fell short.
4. **Say why a draft waits.** On an automatic Learning Flow, a first learning from fewer records than
   the document's minimum is written as a draft that waits for a person (`stage/Learning.java:728`), but
   the run records only "Awaiting review, scored *s*" (`stage/Sessions.java:312`). Give `Decision.Drafted`
   (`stage/Decision.java:58`) an optional reason, add it in `Sessions.reason`, and show it in **Before you
   approve**. It holds only counts, so it needs no permission beyond the tab's.
5. **Findings for an improvement.** For a run that improved a translation, judge the draft over the
   records it was accepted on, as `Learning.improveUnderClaim` judged it (`Judging.rerun` over each
   accepted record, `stage/Learning.java:461`), in place of refusing. The findings note says what it was
   judged over. A check that judges whole streams says nothing here, as when the improvement was judged.

**Moved out of D2.** The first version also proposed two notices about content: "No event records an
unsuccessful outcome", and "N of M events have the same `TypeId`". With the findings fold in place,
these belong in advice checks, not notices. They would then be scored and shown in the findings, and
would reach the model if a turn to act on advice is built later. They are not written up yet. Each is likely to be about the size of
[A3](#a3-score-elements-written-with-no-value-item-3), and, like A3, they read event-logging's elements,
so they must say nothing for other target schemas.

**Test.**

- `TestEvidence`: a passed check with `said` above zero gives ", with a note", is noted, and appears in
  the approve question. A passed check with `said` of zero, and evidence stored before the change (no
  `said`), give today's wording. The first fails today.
- A new test of `Sessions.evidence` in `stage/` (it has none today): a completeness judgement with a skip notice
  gives `said` of 1, and the count matches `Findings.of` for the same verdicts.
- `TestDraftReview` and the Learning Status workbench stories: the noted hint, alone and with a check that
  fell short, and a draft whose model kept its candidate, with the reason shown.
- A service test for `fetchFindings` on an improvement: findings come back, judged over the accepted
  records, where today it is refused.

**Size.** About 90 lines of main code and 90 of tests:

- `said` on `CheckResult` and counting it in `Sessions.evidence`: about 20 lines.
- `Evidence`, `FeedDetail` and `FeedDetailController`: about 30 lines, plus about 30 lines of workbench
  stories, which the UI guide requires for a changed screen.
- Saying why a draft waits: about 20 lines.
- Findings for an improvement: about 20 lines in `fetchFindings`, beside the refusal it replaces.

**Risks.**

- *Notes nobody reads.* If most drafts are noted, the hint means nothing. Completeness notes every skip,
  however few, so it may be on most drafts of feeds with headers or heartbeats. If so, count only
  warnings and advice in `said`, not `INFO`.
- *The count and the fold disagree.* `said` is counted when the draft is judged, and the fold judges it
  again with today's checks. The findings note already says so. A note can point to a fold that then says
  nothing, if the checks changed in between.
- *People who may not view data.* They see the note and the count, and cannot open the fold. That is the
  same as today for checks that fell short, and the note still tells them to ask someone who can.
- *Stored format.* `CheckResult` is written as JSON in `learning_flow_attempt.evidence`. A new optional
  field reads back from old rows as absent; no migration is needed.

## Appendices

The history of the review: how it was first done, the first three runs, and the design of A2. The
findings in them describe translations that have since been wiped, and are kept as a record of what
each run showed and why the proposals above were made.

## Appendix A. How the first review was done

### How the review was done

- **The data.** Each data set in
  `stroom-learning-flow/stroom-learning-flow/src/testFixtures/resources/stroom/learningflow/scenario/`
  was loaded into the dev instance as its own feed, named `<DATA-SET>-SP`, with its own Smart Pipeline, in
  the Explorer folder **Smart Pipeline**. For data sets with drift variants (gateway-audit, netfilter) and
  for `otel-data/`, only the first file had been loaded when the translations were reviewed. Later on
  26 November the gateway-audit drift files (streams 2233, 2236 and 2238) and netfilter drift-1 and
  drift-3 (streams 2240 and 2242) were also loaded. netfilter was relearned from drift-3 and the new
  translation approved at 14:03, so the netfilter parser and XSLT reviewed below are the earlier ones;
  see [netfilter](#netfilter-permit-or-deny-guessed-from-the-rules-name).
- **The pipelines.** Every pipeline is `Source → Smart Pipeline → Schema Filter (EVENTS) → Record Output
  Filter → Record Count Filter → XML Writer → Stream Appender (Events)`, all learning under the one
  Learning Flow document `Learning Flow`, with the model set in the `LLM Model` document in the same
  folder.
- **The review.** A Claude Fable model read every learned parser and XSLT, compared them with the source
  files and the hand-written reference answers in the same folder (`*.ds3.xml`, `*.xsl`, `*.events.xml`),
  and read a sample of the `Events` output of each feed. The examples quoted below were then re-read from
  the instance to confirm them.
- **Scope.** The review was done in two passes. The first covered the 12 data sets that had learned a
  translation by then. The second covered `netfilter`, `otel-traces` and `windows-security`, which
  finished later and were approved by a person before being reviewed. The sixteenth, `auditd-ausearch`,
  never learned a translation; [Why auditd-ausearch stopped](#why-auditd-ausearch-stopped) explains
  why.
- **Approval.** The Learning Flow document is in review mode, so every learned translation waited as a
  draft until a person approved it. All 15 were approved, including the two rated Poor below, so they
  are all serving.
- **Not checked.** The reviewer did not validate the output against the event-logging schema. Every
  served stream does pass through the pipelines' Schema Filter, so invalid events would show as errors,
  but a schema-valid event can still say the wrong thing, which is what this review is about.

Nothing in Stroom or the repository was changed by the review.

## Appendix B. First run (26 November)

### First-run summary

| Data set | Verdict | In one line |
|---|---|---|
| records-jsonl | **Poor** | Writes no events at all: every record is declared skipped |
| gateway-audit | **Poor** for one batch | The user is lost from 9 of 10 records in the second batch |
| otel-traces | **Poor** | One event per span, but trace links, durations, status and most attributes are lost |
| netfilter | Acceptable with gaps | Decides Permit or Deny from the rule's name; most packet detail is free text |
| windows-security | Acceptable with gaps | Good for the three sampled event IDs; anything else leaks out as stray text |
| auditd | Acceptable with gaps | One event per log line, so a command and the person who ran it are in different events |
| syslog | Acceptable with gaps | Only two sshd messages are recognised; anything else vanishes |
| events-fragments | Acceptable with gaps | Windows event IDs other than the three in the sample are not handled |
| apache-access | Good | A failed login's claimed user is recorded as if they made the request |
| fixed-width | Good | The parser isn't really fixed-width; unknown actions become `Logon` |
| csv-multiline | Good output | The parser breaks on empty or quoted-comma fields |
| csv-mixed, nested-audit, nested-entries, records-json | Good | Small points only |
| auditd-ausearch | — | Learned nothing: the learner was given up (see below) |

Every Poor result was **promoted**: Learning Flow judged it good enough to serve, and a person then
approved it. That makes them the most important findings for the feature itself, more than for the data
sets.

### The Poor results

#### records-jsonl: every record skipped

**What happens.** The feed `RECORDS-JSONL-SP` produces no events. Its error stream says:

```
WARN: Ambiguous rule match for /map/map[1] Matches both "…/map/map" on line 101 and
      "…/map/map[(…string[@key='kind']…) = "login"]" on line 17
…   (the same for all 12 records)
ERROR: Bound to fragment records-jsonl-sp-pipeline learned, which produced nothing for this stream
INFO: 0 event(s), 12 record(s) declared skipped by the translation:
      Record kind is neither login nor logout, so it cannot be translated
```

**Why.** The learned XSLT has a template for login records, one for logout records, and a catch-all:

```xml
<xsl:template match="/map/map[string[@key='kind'] = 'login']"> … </xsl:template>
<xsl:template match="/map/map[string[@key='kind'] = 'logout']"> … </xsl:template>

<!-- Any other kind of record is not understood -->
<xsl:template match="/map/map">
  <Skipped xmlns="learningflow:skips" reason="Record kind is neither login nor logout, …"/>
</xsl:template>
```

In XSLT a pattern with a predicate does *not* automatically outrank one without. All three templates have
the default priority of 0.5, so every login record matches two templates equally. Saxon warns
("Ambiguous rule match") and picks the last one in the stylesheet, which is the catch-all. Every record is
therefore skipped, including records that are plainly logins.

**The fix** is one attribute:

```xml
<xsl:template match="/map/map" priority="-1">
```

**Why Learning Flow let it through.** The records the translation was accepted on show the contradiction
in plain sight: a record with `"kind": "login", "outcome": "success"` is stored with the output
`Skipped … neither login nor logout`. Nothing checks that a skip reason fits the record, nothing counts
how many records were skipped, and the Saxon warning was not treated as a fault. See items 1 and 2 under
[What Learning Flow should change](#what-learning-flow-should-change).

#### gateway-audit: user lost when the source format changes

The gateway export has two batches. The second comes from a node with a newer format
(`schemaVersion="3.1"`), which the file's own comment describes: *"the second batch (schemaVersion 3.1)
puts the user on attributes rather than child elements"*.

**Batch 1 (format 3.0): correct.**

```xml
<authentication seq="88410" … outcome="success">
  <user>
    <id>u-10234</id>
    <name>alice.ng</name>
    …
```
becomes
```xml
<User><Id>alice.ng</Id></User>
```

**Batch 2 (format 3.1): the user is lost.**

```xml
<transfer seq="51201" … direction="upload" outcome="success">
  <user id="u-50310" name="d.reyes" displayName="Daniel Reyes" domain="CORP-US"/>
```
becomes
```xml
<User><Id/></User>
…
<Description>… user  (, id , domain ); session S-n-00a1; …</Description>
```

The XSLT reads only the child element `user/name`, never the attribute `user/@name`. This affects 9 of
the 10 records in the batch, including a failed logon for `administrator`. Who did something is the
first thing an audit event must record, so this is a serious gap.

**Other problems in the same translation:**

- *Admin action with neither actor nor target.* Seq 51207 (`revokeRole`) becomes an `Update` whose
  `Before` and `After` are identical and empty:
  ```xml
  <Update>
    <Before><Object><Type>User</Type><Id/><Name/></Object></Before>
    <After><Object><Type>User</Type><Id/><Name/></Object></After>
  ```
- *A session ID written as the user.* On seq 51209 (a logoff) the template's fallback chain reaches
  `sessionId`, giving `<User><Id>S-n-00b7</Id></User>`.
- *The reason for a denial is dropped.* Seq 51204 has
  `<deniedBy rule="R-EXT-014">Folder shares to external domains need Legal approval</deniedBy>`, which
  appears nowhere in the event.
- *A diagnostic message becomes an event.* Seq 51202, a warning from the DLP engine with no user, is
  translated as a `View` of an object of type `diagnostic`. The source file itself lists it as not an
  event.
- *Site in the wrong element.* `Environment` holds `LON` or `NYC`, which belong in `Device/Location/Site`.
- *Description used as a dump.* Every field is also concatenated into `Description`; one is about 2,500
  characters and repeats what the structured elements already say.

**Better.** Read the user from either shape, everywhere it is needed:

```xml
<xsl:function name="local:u" as="xs:string">
  <xsl:param name="u" as="element()?"/>
  <xsl:param name="f" as="xs:string"/>
  <xsl:sequence select="string(($u/*[local-name() = $f], $u/@*[local-name() = $f])
                               [normalize-space(.) != ''][1])"/>
</xsl:function>
```

Leave `User` out when no name resolves rather than falling back to a session ID. Carry `deniedBy`,
`blockedBy` and `error` into `Outcome/Description` and set `Permitted` to false. Write old and new values
into `Update/Before` and `Update/After`. Declare the diagnostic `Skipped`.

**The drift files.** These were loaded after the review, and two of the three fail while serving:

- *Drift-1* (stream 2233, element names prefixed) translates: 22 events.
- *Drift-2* (stream 2236, a namespace on the export) fails with `FATAL: Record export has no readable
  timestamp`, then "produced nothing for this stream".
- *Drift-3* (stream 2238, flattened) gives "0 event(s), 27 record(s) declared skipped … Export-level
  element outside any batch", then "produced nothing". It is a second case of a translation skipping
  every record, this time while serving.

Both failures error the stream; neither opens a relearning.

#### otel-traces: right count, little meaning

The source is one OpenTelemetry (OTLP) JSON document of 66 spans, mostly database calls made by Stroom
itself. The translation produces one event per span with correct UTC times, so nothing is lost in count.
But every span is the same kind of event with the same `TypeId` (`OTEL-TRACE-SPAN`), and the information
that makes a trace useful is either free text or gone.

**Trace identity is only in `Description`.** The span

```json
"traceId":"741cdddc99057f22b2eb8cde21e1adc2","spanId":"03ef67add3fdc28a","parentSpanId":"700eebe16ae406e4","kind":3
```

becomes

```xml
<Description>Span Ping; traceId=741cdd…; spanId=03ef67add3fdc28a; parentSpanId=700eebe16ae406e4; kind=3; …;
  durationMs=1; scope=MySQL Connector/J 9.4.0; db.system=mysql; …</Description>
```

The schema has `EventSource/EventId` for the span's ID and `EventChain/Activity/Id` with `Parent` for
exactly this parent and child relationship; neither is used. `kind=3` is left as a number (it means a
client call).

**Other problems:**

- *Durations are rounded to whole milliseconds.* Most database spans take well under a millisecond, so
  they come out as `durationMs=0` or `durationMs=1`, which tells you nothing.
- *Span links are dropped.* 43 of the 66 spans link to another trace; none of the links reach the output.
- *Attributes are a fixed list fitted to database spans.* Only seven attributes are read (`db.system`,
  `db.statement` and so on). `server.address`, `server.port`, the table name and the application's own
  attributes (`filterId`, `lockName`) are lost, and spans that are not database calls print empty slots:
  `db.system=; db.name=; db.operation=;`.
- *Status is never read.* Every span in the sample has `"status":{}`, so the model never saw a failure. A
  failed span would come out exactly like a successful one.
- *The database login is recorded as the user.* `db.user` gives `<User><Id>stroomuser</Id></User>`,
  which is the application's database credential, not a person.
- *One bad span fails the whole document.* There is no split filter, and the time conversion is
  unguarded, so a span with a missing or malformed timestamp would fail all 66 events.

**Better.** Keep one event per span, but use the schema's identity and chain elements, read every
attribute generically into `Data`, compute durations from the full nanosecond values, and set
`Outcome/Success` from `status.code`:

```xml
<EventSource>
  <EventId>03ef67add3fdc28a</EventId>
  …
</EventSource>
…
<EventChain>
  <Activity><Id>03ef67add3fdc28a</Id><Parent><Id>700eebe16ae406e4</Id></Parent></Activity>
</EventChain>
```

```xml
<xsl:for-each select="array[@key='attributes']/map">
  <Data Name="{string[@key='key']}" Value="{map[@key='value']/*[1]}"/>
</xsl:for-each>
```

Two instrumentation libraries report the same SQL statement here, so a person approving this
translation would also want to see that most of the events are driver chatter; see item 14 under
[What Learning Flow should change](#what-learning-flow-should-change).

### The results with gaps

#### auditd: one event per line, not per audit event

An auditd event is several lines sharing a serial number. Serial `20002` is one action, frank running
`grep -r secret`:

```
type=SYSCALL msg=audit(1758446116.600:20002): … auid=frank uid=frank … comm="grep" exe="/usr/bin/grep" …
type=EXECVE  msg=audit(1758446116.600:20002): argc=3 a0="grep" a1="-r" a2="secret"
type=CWD     msg=audit(1758446116.600:20002): cwd="/home/frank"
type=PATH    msg=audit(1758446116.600:20002): item=0 name="/usr/bin/grep" …
```

The learned translation turns each line into its own event: 23 events for 8 actions. The event that holds
the command has no user, and the user is in a different event:

```xml
<EventSource>… <Device><HostName>host1</HostName></Device></EventSource>   <!-- no User -->
<EventDetail><TypeId>EXECVE</TypeId>
  <Process><Action>Execute</Action><Command>grep</Command><Arguments>-r secret</Arguments></Process>
```

The working-directory line becomes an event claiming that something was viewed:

```xml
<TypeId>CWD</TypeId>
<View><Object><Type>WorkingDirectory</Type><Name>/home/frank</Name></Object></View>
```

Also: `USER_START` after a failed `USER_LOGIN` is recorded as a second, successful logon at the same
moment; the parser is one regex per record type with a fixed field order, so a line with an extra or
reordered field matches nothing; and `Environment` is the invented literal `Production`.

**Better.** Group lines by serial in the parser (the XSLT only ever sees one record at a time), read
key=value pairs generically rather than by position, and write one `Process/Execute` per serial with the
user from SYSCALL, the command from `exe`, the arguments from EXECVE, and `cwd` as `Data`. The reference
answer `auditd.ds3.xml` / `auditd.xsl` in the scenario folder does this. A generic key=value parser looks
like:

```xml
<regex pattern="^node=(\S+) type=(\S+) msg=audit\((\d+\.\d+):(\d+)\): (.*)$">
  <data name="node" value="$1"/><data name="type" value="$2"/>
  <data name="time" value="$3"/><data name="serial" value="$4"/>
  <group value="$5">
    <regex pattern="(\w+)=(&quot;[^&quot;]*&quot;|\S+)">
      <data name="$1" value="$2"/>
    </regex>
  </group>
</regex>
```

#### syslog: only two messages recognised

All 20 sample lines are translated, in both syslog formats. But both regexes require the exact message
text `(Accepted|Failed) <method> for <user> from <ip> port <n>`. A line such as
`Failed password for invalid user admin from …`, `Connection closed`, or anything from a program other
than sshd matches nothing: it becomes no event, only an "unmatched content" error from the parser. For the older format (`Sep 21 09:15:00`, no year
or zone) the year is invented and UTC assumed. `System/Name` is the literal `SYSLOG-SP`.

**Better.** Parse the header and the message separately: header regexes that capture the whole message,
then message regexes inside it, ending with a catch-all so an unrecognised message still reaches the XSLT
and can be declared skipped.

#### events-fragments (Windows): no fallback

The three event IDs in the sample (4624 logon, 4634 logoff, 4688 process creation) are translated well,
including converting the hex process ID (`0x1a01` → `6657`). But only those three have templates, and
there is no catch-all, so any other ID, starting with 4625 (failed logon), would fall through to XSLT's
built-in rules and write stray text into the output. No `Outcome` is set, although `Keywords` carries the
audit success flag, and only logon types 2 and 3 are mapped.

**Better.** Add `<xsl:template match="Event" priority="-1">` declaring the record skipped, add 4625, and
derive `Outcome/Success` from `Keywords`.

#### netfilter: Permit or Deny guessed from the rule's name

*This describes the translation as it was reviewed. It has since been replaced by a relearning (see
[the drift files](#what-happened-to-the-drift-files) below). The current XSLT tests the prefix
case-insensitively (`DROP|REJECT|LIMIT|SCAN`), so `nft-core-drop` now gives `Deny`, and copies the packet
detail verbatim, so the `FRAG=:185` and bare `OUT` faults are gone. `Permit` is still the default for
everything else, `Environment` is still the literal `Production`, and the year and zone are still
invented.*

All 30 firewall log lines are translated into `Network` events with the right host, addresses and ports
for both IPv4 and IPv6. The problem is how the translation decides whether traffic was blocked:

```xml
<xsl:variable name="denied" select="matches($prefix, 'DROP|SCAN|LIMIT')"/>
…
<xsl:choose>
  <xsl:when test="$denied"><Deny>…</Deny></xsl:when>
  <xsl:otherwise><Permit>…</Permit></xsl:otherwise>
</xsl:choose>
```

The prefix (`FW-IN-DROP`, `FW-IN-ICMP` …) is a label an administrator chose for a logging rule, not a
verdict. So `FW-IN-ICMP`, `FW-IN-FRAG`, `FW-LAN-REDIRECT`, `FW-IN-VPN` and others are all recorded as
**permitted** traffic with nothing in the source to say so. The test is case-sensitive too, so a prefix
such as `nft-core-drop` would also come out as `Permit`. This is a security conclusion invented from a
naming habit.

**Other problems:**

- *Most of the packet is free text.* Everything except the addresses and ports goes into one
  `Outcome/Description` string, e.g. `kerneltime=1393970.694408 IN=eth0 OUT MAC=00:16:3e:… LEN=60 TOS=0x00
  …`. The schema has `TransportProtocol`, `ICMPType` and `MACAddress`, which are unused, so an ICMP or ESP
  event ends up as two bare IP addresses with nothing structured to say what it was. (`TransportProtocol`
  is an enumeration of `TCP`, `UDP`, `ICMP`, `IGMP` and `Other`, so ESP, AH, GRE or ICMPv6 would be
  `Other`, with the real protocol in `Data`.)
- *Small parsing faults.* `FRAG:185` becomes `FRAG=:185`, and an empty `OUT=` (which means the packet was
  for this host) becomes a bare `OUT`, indistinguishable from flags such as `SYN`.
- *Invented year and time zone.* `Oct 19 09:00:03` becomes `2026-10-19T09:00:03.000Z`. The drift files
  show the same hosts stamping `+01:00`, so these times are probably an hour out.
- *Invented literals.* `<Name>Linux Netfilter Firewall</Name>` and `<Environment>Production</Environment>`.

**The parser fails on realistic variants.** Running the reviewed parser's regular expression over the
drift files gives these counts of lines it does not match:

| File | Lines | Not matched | Why |
|---|---|---|---|
| `netfilter.log` (loaded) | 30 | 0 | |
| `netfilter-drift-1-iso-timestamps.log` | 30 | **30** | ISO timestamps and no kernel uptime field |
| `netfilter-drift-2-mac-decode.log` | 30 | 0 | Parsed, but the decoded MAC fields go into free text |
| `netfilter-drift-3-new-traffic.log` | 40 | **4** | Firewall `fw03`'s prefix has no colon after it |

A line that matches nothing produces no record, and the Data Splitter logs an "unmatched content" error
for it.

##### What happened to the drift files

Drift-1 and drift-3 were loaded after the review (streams 2240 and 2242):

- **Drift-1** produced no records. Serving held the stream back (deferred it) and opened a relearning:
  "The parser read no records from this stream: the translation no longer reads this feed." It is still
  held back, because the relearned parser still requires the kernel uptime field.
- **Drift-3** produced 31 events from 40 lines, not 36. Each of the four `fw03` lines took the line after
  it with it, and line 18 (`PROTO=TCP INCOMPLETE [8 bytes] ]`) was lost as well. That is below the
  Standard preset's 90% coverage gate, so the stream was held back. A relearning followed (corpus stream
  2245), and the relearned parser, with the colon after the prefix optional and the packet detail kept as
  one field, read all 40 lines (stream 2248).
- **The parser's errors were not visible to a person.** The outer error streams of these runs (2241,
  2243, 2246 and 2247) each hold only `INFO: Served by "netfilter-sp-pipeline learned"`. The fragment
  counts the parser's errors, but does not pass them on.

So no stream here shows a partial loss getting through. The gap remains in principle: a stream that loses
fewer lines than the coverage threshold allows is served, with nothing asking for a relearning (see
[C1](#c1-act-on-partial-parser-drops-when-serving-item-5)).

**Better.** Use `Deny` only when the prefix says so, case-insensitively (`drop|reject|deny`), and do not
assert `Permit` without evidence. Put the protocol, ICMP type and MAC address in their elements. The
schema requires a MAC address in upper case, so the translation must upper-case it:

```xml
<Deny>
  <Source>
    <Device><IPAddress>198.51.100.77</IPAddress><MACAddress>00:00:5E:00:01:0A</MACAddress></Device>
    <TransportProtocol>UDP</TransportProtocol><Port>41000</Port>
  </Source>
  <Destination>
    <Device><IPAddress>203.0.113.2</IPAddress></Device>
    <TransportProtocol>UDP</TransportProtocol><Port>161</Port>
  </Destination>
  <Rule>FW-IN-DROP</Rule>
  <Data Name="InInterface" Value="eth0"/>
</Deny>
```

In the parser, accept either timestamp form, make the uptime field optional, take the prefix as
everything before `IN=`, and end with a catch-all regex so an unrecognised line still reaches the XSLT.

#### windows-security: good for what it saw, nothing for what it didn't

This is the best of the later three, and better than the hand-written reference `windows-security.xsl`
in several ways: it writes `DOMAIN\user`, maps eleven logon types (the reference maps two), and converts
the timestamp to UTC properly. But the sample held exactly three event IDs, five of each, and the
translation handles only those.

**No fallback for other event IDs.** There are templates for 4624 (logon), 4634 (logoff) and 4688
(process creation) and nothing else. A 4625 (failed logon), 4672 or 4720 would fall through to XSLT's
built-in rules, which write the event's text as loose characters inside `<Events>`: no event, and
probably an invalid stream.

**No `Outcome` anywhere.** Once failed logons are added, successful and failed ones could not be told
apart. The reference at least writes `<Outcome><Success>true</Success></Outcome>` for 4624.

**Identifiers in `Description` that have proper homes:**

```
Logon ID 0x3e7a0; logon process User32; authentication package Negotiate; logon type 2; record 1000
```

The record ID belongs in `EventSource/EventId`, and the logon ID in `EventSource/SessionId`, which is what
links a logon to the processes started in it and to the logoff. The new process ID belongs in
`Process/ProcessId`.

**The machine account is the user on logons.** For a 4624 the event's user is `WS01$` (the computer
account that recorded the logon) while the person is `CORP\alice` in `Authenticate/User`. For a 4634 the
person is the event's user. Searching for events by alice would find her logoffs but miss her logons.

**Better.** Add a catch-all template with a low priority, add 4625 with `Success` false and a reason,
add `Outcome` to 4624, put the record and logon IDs in `EventId` and `SessionId`, and use the target user
as the event's user with the machine account kept as `Data`. Guard client fields against Windows' `-`
placeholder.

#### The results rated Good

- **apache-access.** All 35 lines translate, with the time zone handled (`+0100` → UTC) and awkward lines
  surviving. But a 401 with a claimed user (`198.51.100.23 - admin […] "GET /admin/ HTTP/1.1" 401`)
  records `admin` in `EventSource/User`, as if admin made the request. Escape sequences stay in values
  (`\"FancyBot\"`), and a TLS handshake sent to the HTTP port ends up in `URL`.
- **fixed-width.** All 30 records translate and `DENIED` gives `Success=false`. But the parser splits on
  whitespace rather than column positions (`(\S{1,8})\s*…`), so a blank column shifts every later field.
  It should use `^(\d{14})(.{8})(.{8})(.{8})(.{8})(.*)$` and trim. Any action other than LOGOFF becomes
  `Logon`.
- **csv-multiline.** All 20 records translate, with multi-line comments kept and `""` unescaped. But the
  fields are `[^,\n]+`, so an empty field, a quoted value containing a comma, or CRLF line endings would
  not match.
- **nested-entries.** Correct for the sample, but `if (did = 'logout') then 'Logoff' else 'Logon'` turns
  any other action into a logon. Its sister data set, nested-audit, correctly declares unknown actions
  skipped.
- **csv-mixed, nested-audit, records-json.** Sound. Minor placement points only (for example a session
  length written as an `Outcome/Description`, which isn't an outcome).

### Why auditd-ausearch stopped

`auditd-ausearch.log` is auditd output formatted by the `ausearch` tool: records separated by `----`
lines, with human-readable timestamps. Its pipeline learned nothing. The learner was **given up**, and
its one stream was written as an error:

```
ERROR: Given up: Candidate failed the gate Schema conformance (0.6533333333333333 of 1.0)
```

The run's turns (from the `learning_flow_turn` table, attempt 17) show that the model did produce a
working translation for the part of the stream it was shown:

| Turn | Question | Outcome |
|---|---|---|
| 1 | Choose the elements | Passed: Data Splitter, then XSLT |
| 2 | Write the parser | The configuration did not compile |
| 3 | Write the parser | It compiled but failed to run |
| 4 | Write the parser | Passed (input coverage 1.0) |
| 5 | Write the XSLT | Schema conformance short (0.59) |
| 6 | Write the XSLT | Passed |

The run spent 324,575 tokens, the most of any data set.

**What went wrong.** A candidate is learned on a sample of the stream and then judged on the whole
stream, including records the model never saw. On the whole stream only 65% of records produced events
that validated against the schema, so the conformance gate (which requires 100%) failed.

The file is 11,016 bytes. The Learning Flow document's default sample size limit is 8,192 bytes, and a
further 20% of records are held back for judging, so the model saw only the first part of the file.
Several record types appear only later in it: `SOCKADDR`, `ANOM_ABEND`, `ADD_GROUP`, `ADD_USER`,
`CONFIG_CHANGE` and `USER_LOGOUT`. An XSLT written without seeing them would plausibly produce invalid
events for them. This is the likely cause, but it could not be confirmed: the per-record feedback is not
kept on the attempt (its `evidence` column is empty).

**Why it gave up rather than trying again.** This is a gap in Learning Flow rather than bad luck. In
`Learning.learnAndBind` (`stroom-learning-flow/.../stage/Learning.java`, around line 560), a candidate
that passes on the sample but fails a gate on the whole stream gives the learner up at once:

```java
final Judged judged = Judging.asLearned(Judging.rerun(learned.chain(), input.data(), boundary(learned)),
        scorecard);
if (!judged.clearsGates()) {
    final StageRun givenUp = givenUp(doc, learner, "A gate failed", …);
    wake(learner);
    return givenUp;
}
```

Two things make this the wrong outcome here:

- A few lines earlier, the same method says that in the background worker "a session that cannot
  finish parks for a person rather than giving up … nothing is made permanent just because the budget or
  the candidates ran out". A whole-stream gate failure doesn't follow that rule.
- Learning Flow already has a mechanism for exactly this case: `settle()` runs the stream in full and,
  if records fall short, shows those records to the model for another round. But `settle()` only starts
  after a candidate has been **promoted**. A first candidate that fails on records it never saw gets no
  second round.

**To recover this pipeline**, raise *Largest sample of a stream* (Setup, Advanced options) above the
file's size, for example to 16,384 bytes, then use **Learn again** on the pipeline's Learning Status tab
and reprocess the errored stream from the pipeline's processor filter. Without a larger sample it will
probably fail the same way.

## Appendix C. Second run (27 November)

### Second run: csv-mixed approved with two faults

On 27 November the data sets were loaded again into new feeds named `SMART-<DATA-SET>-EVENTS`, each with
a pipeline `SMART-<DATA-SET>-EVENTS supervised`, in the Explorer folder **Smart Pipelines MCP**, under one
Learning Flow document of the same name. That document uses the *Standard* check preset, and the model
is the same. The pipelines have the same elements as in the first run.

csv-mixed (`csv-mixed.csv`: a header and six rows) was learned in attempt 31, promoted with a score of
0.984 and approved by a person. Its output, stream 2271, has two faults:

| Source row | What was served |
|---|---|
| `2020-06-17T08:00:00.000Z,jim,warehouse,logon` | Nothing |
| `2020-06-17T08:10:00.000Z,bob,office,logon` | `<TimeCreated>2026-06-17T08:10:00.000Z</TimeCreated>`, user bob |
| … four more rows | … each dated 2026 rather than 2020 |

The first run's csv-mixed translation was sound, so this one is an unlucky draw. But neither fault was
caught by a check, and one of the checks caused the first fault.

#### Fault 1: the year is replaced, because the times check asked for it

The learned XSLT (`SMART-CSV_MIXED-EVENTS supervised learned-xsltFilter`) writes:

```xml
<!-- the year is taken from the time the stream was received -->
<xsl:value-of select="stroom:format-date(substring(@value, 6), 'MM-dd''T''HH:mm:ss.SSS''Z''', 'UTC')"/>
```

`substring(@value, 6)` cuts `2020-` off a timestamp that has a year, and `stroom:format-date` fills in
the year the stream was received.

The attempt's turns show where this came from. The XSLT's first candidate (turn 240) wrote the time
correctly, `<xsl:value-of select="@value"/>`. It was refused by the permitted check (outcome
`PERMITTED_SHORT`) because it used `xsl:message terminate="yes"`, and it was sent back with eight
shortfalls. The second candidate (turn 242) made three changes, one for each kind of feedback:

- it removed `xsl:message`, which answers the permitted check;
- it wrote `stroom:feed-name()` in place of the feed name it had written in, which answers the literals
  check;
- it replaced the time as above, with a comment that repeats the times check's advice.

The prompts are not recorded (`learning/Question.java`, `summary()`), so the feedback cannot be read
back, but the times check is the only one that tells the model about `stroom:format-date`:

- **It judges the time against when the stream arrived, not against the source.** `TimesScorer`
  (`scoring/TimesScorer.java:118`) marks an event time as implausible if it is more than 365 days before
  the stream was received or more than one day after it (`TimesParameters.java:50`, `:52`). The data is
  from June 2020 and was received on 27 November 2026, so every correct time failed.
- **Its message assumes why.** For every time out of the window it says "A timestamp that does not carry
  its year must take it from the stream, with stroom:format-date(value, pattern), rather than being given
  one" (`TimesScorer.java:147`). Written for the syslog-style case in
  `docs/learning-flow-missing-year-hard-coded.md`, it is wrong advice for a timestamp that has a year, and
  the model followed it.
- **The wrong answer then passes.** The replaced times are in June 2026, inside the window, so the times
  check scores the second candidate 1.0.
- **Being advice did not make it harmless.** Under *Standard* the times check is advice, not a gate
  (`CheckPreset.java:104`). It could not refuse the first candidate, but its feedback still goes back to
  the model with the gate's feedback, and that was enough to change the translation.

#### Fault 2: the first row is lost, and the parser puts every row in one record

The learned parser (`SMART-CSV_MIXED-EVENTS supervised learned-dsParser`) is:

```xml
<split delimiter="\n" maxMatch="1">                            <!-- reads the header -->
  <group><split delimiter=","><var id="heading"/></split></group>
</split>
<regex pattern="^[^\n]*\n([\s\S]*?)\n*$" maxMatch="1">         <!-- skips a header again -->
  <group value="$1"><split delimiter="\n">
    <group value="$1"><split delimiter=","><data name="$heading$1" value="$1"/></split></group>
  </split></group>
</regex>
```

The first expression consumes the header. The regex then starts at jim's row, and its `^[^\n]*\n`
discards it as if it were the header. Everything after it goes into **one** record of 20 `data`
elements, and the XSLT recovers the rows by grouping the fields that follow each `dt`. The stored corpus
(stream 2264) shows the single record, without jim.

Four checks could have seen this, and none did:

- **Input coverage measured the wrong lines.** It scored 0.936 against a threshold of 0.9: 250 of the
  input's 267 characters, line breaks excluded. The 17 characters it counted as not consumed are the
  header, `dt,who,where,what`, which the parser read correctly. jim's row counts as consumed, because
  coverage marks every character inside a record's range (`extraction/InputCoverage.java:61`), and the
  regex's match, which is that range, starts at jim's row. So coverage measures the span a match covered,
  not what became data, and any feedback it gave would have named line 1, the wrong line.
- **Completeness compared against the parser.** It checks that records in equals events out plus
  declared skips (`scoring/CompletenessScorer.java`). One record went in and five events came out, and
  "more out than in" passes, with the comment that this is for the yield check to judge.
- **The yield check is off under *Standard*** (`CheckPreset.java:92`). Had it been on, it would have
  scored the transform at 0.2 (five events from one record against an expected one-to-one), below its
  0.5 threshold. That would have flagged the one-record parse, though not the lost row.
- **Nothing compares the events with the source rows.** Six non-blank lines after a header, five events
  and no declared skips is a shortfall that no check counts.

#### What the approver saw, and what is now stored

The attempt's evidence lists four gates, all passed: compile 1.0, coverage 0.936, completeness 1.0 and
conformance 1.0. Nothing in it points to the date or the row. The corpus stream stores the 2026-dated
output as the expected result for the sample, so a regression check against it would now defend the
wrong answer.

#### The other second-run translations

Each feed had only its base file loaded (for otel-traces, only the two smallest files, each one span).
The first nine below were promoted with a score of 1.0, approved by a person, and served with no
errors. Each was checked for record count against the source, for the time
of the first event against the source, and, for the later four, by reading the learned XSLT.

| Data set | Events / source records | Times | Verdict and notes |
|---|---|---|---|
| apache-access | 35 / 35 | `+0100` converted to UTC | Good |
| fixed-width | 30 / 30 | Correct | Good |
| records-json | 12 / 12 | Correct | Good |
| records-jsonl | 12 / 12 | Correct | Good. The first run skipped every record; this run does not |
| nested-entries | 3 / 3 | 2020 kept | Good |
| nested-audit | 8 / 8 | 2020 kept | Good. `open` becomes a `View` of the document; unknown actions are declared skipped |
| csv-multiline | 20 / 20 | Correct | Good. Multi-line notes kept and `""` unescaped; actions other than VIEW and DELETE declared skipped |
| syslog | 20 / 20 | BSD lines take the year from `stroom:format-date`; RFC 5424 lines kept as written | Good. The right use of `stroom:format-date`, for timestamps that have no year. Messages other than sshd password logons are declared skipped rather than lost |
| auditd | 23 / 23 | Epoch converted correctly (2025-09-21) | Acceptable with gaps. Still one event per line, as in the first run, so a command and its user are in different events |

**The times check's window does not explain csv-mixed on its own.** nested-entries and nested-audit
(dated 2020) and auditd (dated about 430 days before the stream arrived) are all outside the times
check's 365-day window, so by the code each should have been sent the same `stroom:format-date` advice.
All three kept their correct times. The turns do not record the feedback, so this cannot be confirmed,
but it suggests the model weighs the advice against the data and usually ignores it. csv-mixed shows
that it does not always.

The last five data sets finished later. For each, the learned XSLT (for windows-security, the draft in
the attempt's last turn) was read, and a sample of the output was checked against the source.

| Data set | State | Events / source records | Verdict and notes |
|---|---|---|---|
| gateway-audit | Promoted, approved | 24 events and 3 declared skips / 27 records | **Poor** for the second batch, the same fault as the first run. The user is read only from child elements (`user[1]/name`), so every record in batch B-1102, which puts the user in attributes, has `<User><Id/></User>` and a description reading "Logon success for  (, id , domain )". Session ends, the diagnostic and the two batch summaries fall through to a catch-all that writes them as a successful `View` of an object, so a logout is not an `Authenticate` with `Logoff`. `Environment` is the site (`LON`, `NYC`). Heartbeats are declared skipped. Times are right, including the policy change's local time, parsed in the batch's time zone |
| otel-traces | Promoted, approved | 1 / 1 per stream | Acceptable with gaps, and barely tested: each stream held one span. Start time and duration are right (628 µs from the nanosecond times). `db.user` becomes the user and `db.statement` the command, but the trace, span, parent and link IDs and the duration are only in `Description`, and span status is not mapped |
| windows-security | Learned, waiting for a person | 15 / 15 in the corpus | Acceptable with gaps. 4624, 4634 and 4688 are mapped properly, with the logon type named and the 7-digit `SystemTime` cut to milliseconds. But `EventSource/User` for a 4624 is the subject, here the machine account `WS01$`, rather than the person who logged on; the logon user is only in `Authenticate`. Any other event ID becomes an event with no action and no declared skip. `Environment` is the invented `Windows` |
| auditd-ausearch | **Given up** | — | Passed every check on the sample, then failed schema conformance on the whole stream (0.653). The same way the first run's auditd-ausearch stopped; see [Why auditd-ausearch stopped](#why-auditd-ausearch-stopped) |
| netfilter | **Given up** | — | The same: five transform candidates, the last admitted on the sample, then 0.933 for schema conformance on the whole stream |

**Two of fifteen given up the same way.** Both learners stopped after a candidate that passed the sample
failed a gate on records the model never saw, which is item 11 and
[B1](#b1-dont-give-up-when-a-candidate-fails-only-on-unseen-records-item-11). As before, the attempt
keeps no evidence of which records failed (its `evidence` and `report` are empty;
[B2](#b2-keep-the-evidence-of-every-attempt-item-11)). The only trace on the stream is one error line,
"Given up: Candidate failed the gate Schema conformance (0.653… of 1.0)".

**gateway-audit repeats item 3 and item 4.** Empty identity elements ([A3](#a3-score-elements-written-with-no-value-item-3))
and sampling every record shape ([B3](#b3-sample-every-kind-of-record-item-4)) would each have caught it,
in this run as in the first.

## Appendix D. Third run (30 November)

### Third run (30 November): after A2

On 30 November everything the Learning Flow document **Smart Pipelines MCP** had learned was wiped, and
the same raw streams were learned again (attempts 66 to 81). The feeds, pipelines, model and
*Standard* check preset are those of the second run. The one change to Learning Flow is that
[A2](#a2-refuse-templates-whose-priorities-tie-item-2) is built: every stored stylesheet now carries
`<xsl:mode on-multiple-match="fail"/>` on its root's line, put there by Learning Flow, not by the model.
A person approved all 14 drafts, so 14 learners are serving, and auditd-ausearch was given up. The review
was done as before: each learned parser and XSLT was read from the instance and compared with the source
file and the reference answer, a sample of each Events stream was read, and the examples quoted below
were re-read from the instance.

| Data set | Verdict | Events / source records | Since the earlier runs |
|---|---|---|---|
| gateway-audit | **Poor** for the second batch | 24 and 3 declared skips / 27 | The same fault a third time: the user is read only from child elements |
| auditd-ausearch | — | Given up | The same score a third time (0.653). The cause is now known, and it is a fault in Learning Flow, not in the translation |
| netfilter | Acceptable with gaps | 30 / 30 | Learned this time; given up in the second run. Permit or Deny is still decided from the rule's name |
| auditd | Acceptable with gaps | 23 / 23 | Still one event per line. The parser now reads key=value pairs generically |
| syslog | Acceptable with gaps | 20 / 20 | Worse than the second run: an unrecognised message is no longer declared skipped |
| windows-security | Acceptable with gaps | 15 / 15 | Better: other event IDs are declared skipped, and the person who logged on is the event's user |
| otel-traces | Acceptable with gaps | 1 / 1 per stream | As the second run, and as little tested: one span in each stream |
| apache-access | Good | 35 / 35 | A 401 with a claimed user is now a failed logon, though the claimed user is still the event's user |
| csv-mixed | Good | 6 / 6 | Both second-run faults are gone |
| records-jsonl | Good | 12 / 12 | The model gave its templates explicit priorities |
| csv-multiline, fixed-width, nested-audit | Good for the sample | 20 / 20, 30 / 30, 8 / 8 | A value the sample did not hold now gives an invalid event; earlier runs declared a skip or wrote `Logon` |
| nested-entries, records-json | Good | 3 / 3, 12 / 12 | nested-entries still turns any unknown action into `Logon` |

Nothing was promoted this time that loses or misdates records, so the run is better than either before
it. The two findings that matter are the two that have not moved: gateway-audit, and auditd-ausearch.

#### auditd-ausearch: given up a third time, and not because of unseen records

Attempt 76 ended as attempt 17 and the second run's did. The parser passed first time (turn 442,
coverage 1.0), the first XSLT fell short on schema conformance (turn 444, 0.432), the second passed
on the sample (turn 446), and the whole stream then scored 0.653. Its one stream, 2259, was written as
an error (stream 2335):

```
ERROR: Given up: Candidate failed the gate Schema conformance (0.6533333333333333 of 1.0)
```

The attempt spent 105,816 tokens, and its `evidence` and `report` are empty again.

**The score is the same to sixteen places in all three runs, from three different translations.** That
is not what records the model never saw would give. `auditd-ausearch.log` has 76 lines: 49 audit records
and 27 `----` separator lines, of which the first line of the file is one. 0.6533… is 49 ÷ 75.

**The translation is sound.** The learned parser makes a record of every line, and the learned XSLT
declares each separator skipped:

```xml
<xsl:template match="record[data[@name='separator']]">
  <Skipped xmlns="learningflow:skips" reason="ausearch event group separator line (----), carries no audit data"/>
</xsl:template>
```

For this review the final candidate (turn 446) was run outside Stroom over all 76 lines, one record at
a time, with Stroom's version of Saxon (9.9.1-8), and each result validated against the event-logging
4.1.0 schema read from the instance. The parser was imitated with its own regular expressions and
`stroom:format-date` replaced by a fixed time. All 49 events validated and all 27 separators were
declared skipped. Record types the sample may not have held (`SOCKADDR`, `ANOM_ABEND`, `ADD_GROUP`,
`ADD_USER`, `CONFIG_CHANGE`, `USER_LOGOUT`) all go through the stylesheet's `xsl:otherwise` and are
valid.

**The fault is in how Learning Flow joins the per-record outputs before scoring them.** A chain with a
parser runs its XSLT once per record, and `RecordJoin` (`extraction/RecordJoin.java`) joins the outputs
into one document for the scorers. It remembers the namespaces "the first document declares" so as not
to repeat them (`RecordJoin.java:120`), but it records every declaration in the first document, not only
the root's. When the first record's output is a declared skip, the marker's own
`xmlns="learningflow:skips"` is remembered as the document's default namespace. Every later marker's
declaration is then dropped as a repeat (`:125`), and the marker is written in the events' namespace
instead. Calling `RecordJoin.join` with the outputs of a skip, an event and a skip gives:

```xml
<Events xmlns="event-logging:3" Version="4.1.0">
   <Skipped xmlns="learningflow:skips" reason="separator"/>
   <Event xmlns="event-logging:3"> … </Event>
   <Skipped xmlns="event-logging:3" reason="separator"/>
</Events>
```

The third line is no longer a skip marker. The conformance scorer counts it as a record
(`scoring/SchemaConformanceScorer.java:123`) and the schema refuses it. For this file that is one marker
kept, 26 markers counted as failing events and 49 good events: 49 of 75. With the event first, the same
call writes every marker correctly, which is the case `TestRecordJoin` covers.

So the fault needs a stream whose first record is declared skipped and which has another skip after it.
Of everything loaded, only this file is like that. A CSV whose header row reaches the XSLT as a record
and is skipped, with one more skipped row later, would be given up the same way. The fragment runner
joins a real run's output with the same method (`fragment/PipelineFragmentRunner.java:649`), so the same
miscount happens when such a stream is served. That was confirmed on 1 December, when the fault was fixed
(see [What this run changes](#what-this-run-changes)).

**What this corrects.** [Why auditd-ausearch stopped](#why-auditd-ausearch-stopped) gave unseen record
types as the likely cause and said it could not be confirmed. It was wrong, and the recovery it suggests
(a larger sample, then **Learn again**) would not help: the whole-stream judgement would fail again at
0.653. The second run's netfilter (0.933) is not explained by this, because that translation is gone and
netfilter has no skipped lines.

Two smaller points about the translation that would have been served:

- *It tries to join lines by serial, and cannot.* The stylesheet declares an `xsl:key` named `grp` over
  `record`, keyed on the node and serial, to give an `EXECVE` line the user from its `SYSCALL` line. The XSLT is run one record at a time, so the key only ever holds the
  current record and the lookup finds nothing. It is one event per line, as auditd is.
- *It takes the year from the stream although the record has one.* The timestamps read
  `09/21/2025 23:58:02.114`. The first candidate (turn 444) parsed them whole, with
  `'MM/dd/yyyy HH:mm:ss.SSS'`. The second cut the year off and wrote
  `stroom:format-date(concat(substring(date, 1, 5), ' ', time), 'MM/dd HH:mm:ss.SSS')`, with the comment
  "the year comes from the time the stream was received". That is the second run's csv-mixed fault
  ([Fault 1](#fault-1-the-year-is-replaced-because-the-times-check-asked-for-it)) again. The data is
  from September 2025, more than 365 days before the stream arrived, so the times check will have
  advised it. Every event would have been dated 2026, and had the join been right, this translation
  would have been promoted with that fault.

#### gateway-audit: the second batch's user is lost a third time

Attempt 66 took three XSLT candidates (schema conformance 0.462, 0.923, then passed) and was promoted at
1.0. Batch B-1101 is translated well, and better than before: `grantRole` is now an `Authorise` that
adds the role as a group, where the first run wrote an `Update` with nothing in it. But the user is
again read only as a child element (`user[1]/name`, `user/id`, `target/name`), and batch B-1102 has it
in attributes. Every event in stream 2318 from a B-1102 record that names a user (nine of them) has
`<User><Id/></User>`. Seq 51203, the failed logon for `administrator`:

```xml
<User><Id/></User>
…
<Description>Seq 51203 in batch B-1102 on node gw-nyc-02.dmz.example.org; User id , display name , domain ; Method password; User agent </Description>
<Authenticate>
  <Action>Logon</Action>
  <User><Id/></User>
  <Outcome><Success>false</Success> …
```

Seq 51207 (`revokeRole`) removes the group `Build Publisher` from a user with no ID, by an administrator
with no ID. The denial reason on seq 51204 (`deniedBy rule="R-EXT-014"`) is dropped again; its `Outcome`
says only "Reported outcome: denied". Session ends, the diagnostic and the batch summaries fall through
to a catch-all (`match="*" priority="-1"`) that writes each as a `View` of an object whose type is the
element's name, as in the second run. `Environment` is the site (`NYC`, `LON`), as in both earlier runs.

The error stream (2317) says "24 event(s), 3 record(s) declared skipped by the translation" (the
heartbeats), and the attempt's evidence lists three gates at 1.0. Nothing the approver saw points at the
empty users.

#### netfilter: learned this time, with the same guess

The second run gave netfilter up at 0.933 on the whole stream. Attempt 69 took four XSLT candidates
(schema conformance 0, 0, 0.083, then passed), cleared the whole stream at 1.0 and was promoted; it
spent 167,712 tokens. All 30 lines of stream 2260 become `Network` events (stream 2322).

- *Permit or Deny is still read from the rule's name.* The test is now
  `matches($rule, 'DROP|SCAN|LIMIT|REJECT|DENY', 'i')`, case-insensitive and with two more words, and
  everything else is `Permit`. So 13 lines are `Deny` and 17 are `Permit`, among them `FW-IN-ICMP`,
  `FW-IN-FRAG`, `FW-LAN-REDIRECT` and `FW-IN-VPN`, with nothing in the source to say they were let
  through.
- *The MAC addresses are now structured.* The 14-byte `MAC=` field is split into the destination's and
  the source's address, upper-cased as the schema requires, and written as `Device/MACAddress`. The
  first run left them in free text.
- *The protocol is still free text.* It is in `Outcome/Description` only ("… protocol ICMP, in interface
  eth0, out interface none; …"), with the rest of the line. `TransportProtocol` and `ICMPType` are not
  used.
- *The year and zone are still assumed.* `stroom:format-date($time, 'MMM d HH:mm:ss')` takes the year
  from the stream, which is right for a timestamp with no year, and assumes UTC.
  `Environment` is `Production`.
- *The parser is no more tolerant.* Its regex needs `kernel: [uptime] PREFIX:`. Run over the drift
  files it misses the same lines as the first run's: all 30 of drift-1 (ISO timestamps, no uptime), none
  of drift-2, and the 4 `fw03` lines of drift-3 (no colon after the prefix).

#### records-jsonl and A2

The first run's records-jsonl skipped every record because a catch-all template tied with the two
specific ones. This run's stylesheet has the same three templates, and the model gave each a priority
itself:

```xml
<xsl:template match="/map/map" priority="0"> … Skipped … </xsl:template>
<xsl:template match="/map/map[string[@key='kind'] = 'login']" priority="1"> …
<xsl:template match="/map/map[string[@key='kind'] = 'logout']" priority="1"> …
```

All 12 records translate (stream 2331), the two failed logins have `Success` false, and a logout's
session ID is in `EventSource/SessionId`.

This is not evidence that A2 works, only that it was not needed. The first candidate (turn 428) had one
template and was sent back for schema conformance; the second (turn 430) is the one above. No turn in
the run has a tie for A2 to refuse, the question text does not mention priorities, and none of the
other 13 stylesheets has two templates that could match one record at the same priority. The
declaration is present in all 14 stored stylesheets and did no harm to any of them.

#### csv-mixed: both second-run faults are gone

The parser (attempt 80, turn 474) reads the header into a variable and then makes one record for each
row; there is no regex to swallow the first row. The six rows give six events (stream 2342), the first
of them jim's, dated as the source has it:

```xml
<TimeCreated>2020-06-17T08:00:00.000Z</TimeCreated>
…
<User><Id>jim</Id></User>
```

Two things from the second run are still visible, though neither did harm:

- *The time was rewritten after feedback again.* The first XSLT candidate (turn 476) wrote
  `<xsl:value-of select="$dt"/>` and was refused by the permitted check for `xsl:message
  terminate="yes"`, as in the second run. The second (turn 478) writes
  `stroom:format-date($dt, "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")`. The pattern includes the year, so the
  result is the same time. The times check's advice has not changed, so the model was very probably
  told again to use `stroom:format-date`; this time it kept the year.
- *Coverage still reports 0.936.* That is the header's 17 characters counted as not consumed, as
  before, on a parse that lost nothing (item 17).

#### A value the sample did not hold: skipped, asserted, or invalid

What a translation does with an action, message or record type it was not shown varies from run to run
for the same data. For this run each stylesheet was given one made-up record of that kind, outside
Stroom, and the result validated against the schema:

| Data set | Made-up record | This run | Earlier runs |
|---|---|---|---|
| windows-security | Event ID 4625 | Declared skipped: "Windows event id 4625 has no mapping defined" | Run 1: stray text. Run 2: an event with no action |
| csv-mixed, records-json, records-jsonl | Another action or kind | Declared skipped | The same |
| syslog | `Connection closed by 10.0.0.5 port 51022` | Invalid event: the whole message is written as the user and as the client's `IPAddress`, in a failed `Logon` | Run 1: no event. Run 2: declared skipped |
| csv-multiline | Action `RENAME` | Invalid event: `EventDetail` is empty | Run 2: declared skipped |
| nested-audit | Action `delete` | Invalid event: a `Process` holding only a `Description` | Runs 1 and 2: declared skipped |
| fixed-width | Action `CHGPASS` | Invalid event: `<Action>Chgpass</Action>` is not in the schema's list | Run 1: `Logon` |
| nested-entries | Any other action | `Logon` | The same in all three runs |
| auditd | Type `CONFIG_CHANGE` | A valid `Process` with `Action` `Execute` and the type as the command | Run 1: no record (the parser was one regex per type) |

An invalid event is better than a wrong one, because the pipeline's Schema Filter refuses it, but it is
not what was meant, and for syslog it will happen on the first sshd message that is not a password
logon. Five first candidates in this run stopped on an unknown value with `xsl:message terminate="yes"`
(turns 428, 444, 458, 468 and 476). The permitted check refused two of them (csv-mixed and records-json),
and both came back with a declared skip. The other three were sent back for schema conformance.
records-jsonl's also came back with a skip, but csv-multiline's second candidate (turn 470) removed the
`xsl:message` and put nothing in its place.

#### The other results with gaps

- **auditd.** One event per line again: 23 events for 8 actions (stream 2328). The `EXECVE` event for
  `grep -r secret` has the command and arguments and no user, and the `CWD` line is a `View` of the
  resource `/home/frank`. `USER_START` after the failed `USER_LOGIN` of serial 20006 is again a
  successful `Logon`. What is better is the parser: a header regex and then a generic
  `(\w+)=…` regex over the rest, so a reordered or extra field no longer loses the line. `Environment`
  is `Production`, and `Description` repeats every field.
- **windows-security.** The event's user for a 4624 is now `TargetUserName` (`alice`), not the machine
  account, and other event IDs are declared skipped. Against that, the domain is no longer written
  (`alice`, where the first run wrote `CORP\alice`), only logon types 2 and 3 are named, there is still
  no `Outcome`, and the record and logon IDs are still only in `Description`. `Environment` is
  `corp.example.org`, cut from the computer's name.
- **otel-traces.** Each stream held one span, so this is hardly a test. The start time and duration are
  right (`durationMs=0.628632`), and the span's link is now in the text. But everything is in the text,
  twice: `EventDetail/Description` and `View/Object/Description` both hold the same string of every
  span and resource attribute, including the JVM's whole command line. The trace, span and parent IDs
  have no element of their own, `kind=3` is a number, status is not read, and `db.user`
  (`stroomuser`) is the event's user.
- **apache-access.** A 401 with a claimed user (`- admin […] "GET /admin/ HTTP/1.1" 401`) is now an
  `Authenticate` with `Logon` and `Success` false, which says what happened. `admin` is still also
  written as `EventSource/User`. PUT, DELETE and POST become `Create`, `Delete` and `Update`, and the
  TLS handshake sent to the HTTP port is described as "HTTP request that could not be parsed".
  `+0100` is converted to UTC.

csv-multiline's parser is better than the first run's (a quoted note may hold commas, and CRLF is
accepted), though an empty field among the first five still matches nothing. fixed-width's parser still
splits on whitespace, not column positions. records-json is sound.

#### What this run changes

- **Fix `RecordJoin` before anything else under item 11.** auditd-ausearch has been given up three times
  by a fault of a few lines: only the root's namespace declarations of the first document should be
  remembered (`RecordJoin.java:120`), with a test for a skip first and a skip later. With that fixed,
  auditd-ausearch would not have been given up in this run, and probably not in the other two.
  *Fixed on 1 December 2026.* `RecordJoin` now keeps only the first document's root declarations in
  scope, and passes any declaration below a root on with its end. `TestRecordJoin` covers a skip first
  with later skips, and a prefix declared inside the first record. `TestFragmentRunnersAgree` (in
  `stroom-app`) runs a Data Splitter fragment whose first and last records are skipped through both the
  stand-in and the real pipeline. It failed before the fix with the second marker written as
  `<Skipped xmlns="event-logging:3">`, which confirms that serving was affected too. Streams served before
  the fix with this shape will have been scored lower than they should, and may have been held back.
- **[B1](#b1-dont-give-up-when-a-candidate-fails-only-on-unseen-records-item-11) loses its example but
  not its argument.** auditd-ausearch was never a candidate failing on unseen records. The second run's
  netfilter still may have been. Parking in place of giving up would have left all three ausearch
  sessions for a person to look at, where giving up left one error line.
- **[B2](#b2-keep-the-evidence-of-every-attempt-item-11) is more pressing.** The 26 "failing" records
  were skip markers. The first feedback line kept on the attempt would have shown that on 26 November.
  Attempt 76 again has no evidence and no report, and the cause had to be found by running the
  translation outside Stroom.
- **Items 3 and 4 ([A3](#a3-score-elements-written-with-no-value-item-3),
  [B3](#b3-sample-every-kind-of-record-item-4)) are now the most pressing unbuilt changes.**
  gateway-audit has been promoted and approved with empty users in all three runs. A3 alone would have
  refused each of them.
- **Item 2 (A2): no evidence either way.** No candidate had a tie. The declaration is in every
  stylesheet and broke none.
- **Item 16 is not fixed by luck.** No promoted translation misdates its events this time, but
  csv-mixed's time was rewritten after feedback again, and the ausearch candidate cut a year out of a
  timestamp that had one. The times check still needs to look for the time in the record before
  advising `stroom:format-date`.
- **Items 8, 12 and 13 ([D1](#d1-question-text)): the same data gets a different fallback each run.**
  windows-security went from stray text to a declared skip; syslog and nested-audit went from a declared
  skip to an invalid event; nested-entries has written `Logon` three times, and netfilter's `Permit` is
  unchanged. The permitted check's refusal of `xsl:message terminate` is the only thing that reliably
  produced a declared skip. Question text saying that an unrecognised value must be declared skipped
  would cost little, and a check that an `xsl:otherwise` neither asserts an action nor writes a partial
  element would hold it.
- **Item 9 is unchanged.** `Environment` is `Production` in seven stylesheets, `Unspecified` in three,
  and otherwise `Syslog`, a site or a DNS domain.
- **Items 7, 10, 14 and 15 are unchanged.** auditd is one event per line for the third time, and the
  ausearch stylesheet shows the model trying to group in the XSLT, where it cannot. gateway-audit,
  otel-traces and auditd still copy every field into `Description`. Only records-jsonl uses `SessionId`;
  nothing uses `EventId` or `EventChain`. The approver still sees one number for each gate.
- **Item 17 has one more example** (csv-mixed's 0.936 for a parse that lost nothing). **Items 1, 5, 6
  and 18** have no new evidence: nothing skipped everything, no stream lost lines, and every count of
  events matches its source.

## Appendix E. A2 as designed and built

### A2. Refuse templates whose priorities tie (item 2)

**In short.** When two templates match the same record and neither has a priority, XSLT does not say
which one runs; Saxon picks the last one in the file and logs a warning nobody reads. That is how
records-jsonl skipped every record. After this change every learned stylesheet runs with an instruction to
Saxon to stop with an error, rather than warn, when a record meets a tie, both while it is learned and
while it is served. While learning, the model is told and asked again; while serving, the stream is
deferred and the translation relearned from the record that met the tie. A scan of the stylesheet's text
also finds the common shape before it runs, whatever the sample holds.

**Decided (30 November 2026):** every AI-generated stylesheet includes `<xsl:mode
on-multiple-match="fail"/>` during learning and at run time, so that a multiple match met while serving
makes the system relearn the translation.

**Reviewed (30 November 2026).** A Claude Fable model reviewed the first version of this proposal against
the code and with Saxon. It found that the declaration as first proposed could be switched off by the
model's own `xsl:mode`, missed `default-mode` and `xsl:catch`, and that the serving half would neither
start the relearning from the right record nor stop the worker relearning in a loop. This version
includes those findings. Code references were re-checked after the merge of `b4ba195a6e` (Test button
and review before approve) on 30 November.

**Built (30 November 2026, uncommitted).** All six steps are built. Where the code differs from the
proposal below:

- `ambiguities` and `strict` are in a class of their own, `transformation/TemplateTies.java`, rather than
  in `LearnedStylesheetCheck`, which stays the safety check only. `transformation/StartTags.java` finds the
  root's and its children's start tags in the text, for `strict` to edit.
- Step 3's third place covers `PipelineFragmentRunner.run` as well as `serve`, so stepping, reprocessing and
  the Test button run the stored stylesheet strict too. An as-processed reprocess runs its snapshot's code
  strict.
- Step 5 puts the error code in front of the message in `ErrorListenerAdaptor`, where Saxon reports the
  error, so it applies to every Saxon error and warning in every pipeline, not only to the failure
  `XsltFilter` catches. `XsltFilter` no longer logs an exception the listener has already logged as fatal.
  The plain explanation is added by `PipelineRuns.explained`.
- Step 6 stops only on a fatal error from an element **after** the parser. A parser's own failures stay
  with the lost-input check, which was made for a parser that no longer reads its feed; treating them as
  a stop would change its reasons and hold a half-read record. A stop is checked before lost input, in
  `Stage.stream` and in `HeldPass`, because a stopped run never read the rest of its input. The stop is
  `fragment/StoppedRun.java`, carried as `ServedStream.stopped`.
- The test stand-in, `StandInFragmentRunner`, reports a stop too, without the record, because it runs the
  whole stream at once.
- Tests: `TestTemplateTies` (34, including real Saxon), `TestCompileScorer`, `TestHeldPass`, additions to
  `TestPipelineRuns` and `TestFragmentWriter`, `TestErrorListenerAdaptor` in `stroom-pipeline`, the scenario
  `TestATiedTranslationIsRelearned` (fails without the new `Stage.stream` case: the stream was deferred
  for lost input instead), and `TestATieStopsTheServedRun` in `stroom-app`, through the real `XsltFilter`.
  Not written: a test that runs a real processing task to show that the deferral discards the records
  written before the stop.

**Example.** records-jsonl's stylesheet has these three templates:

```xml
<xsl:template match="/map/map[string[@key='kind'] = 'login']">  …  <!-- priority 0.5 -->
<xsl:template match="/map/map[string[@key='kind'] = 'logout']"> …  <!-- priority 0.5 -->
<xsl:template match="/map/map">                                  …  <!-- priority 0.5: a tie -->
```

A login record matches the first and the third. Both have the default priority 0.5, so Saxon takes the
third, the catch-all. After A2 the compile check fails with:

```
ERROR: The templates matching '/map/map' and '/map/map[string[@key='kind'] = 'login']' have the same
       default priority, so a record that matches both is given to whichever comes last. Give the
       catch-all priority="-1".
```

The fix is one attribute: `<xsl:template match="/map/map" priority="-1">`. Templates that do not tie
are left alone: `Event` and `Event[EventID = 4624]` have default priorities 0 and 0.5, so the
predicate already wins. For the same reason the rule is "no ties", not "a catch-all must have
`priority="-1"`": a catch-all such as `Event`, `*` or `node()` already has a lower default priority than
anything more specific, and two templates that both have predicates can tie with no catch-all involved.

**Now.** Saxon's "Ambiguous rule match" warning is captured, but nothing acts on it:

- `CompileScorer.score` (`scoring/CompileScorer.java:36`) scores 1.0 whenever there is output and
  attaches every diagnostic, warnings included.
- `StepResult.passed` (`learning/StepResult.java:43`) fails a step only on a diagnostic of `ERROR` or
  above, and Stroom's `ErrorListenerAdaptor` logs Saxon's warning as a `WARNING`, so the step passes.
- `Verdict.feedback` (`scoring/Verdict.java:93`) only includes the diagnostics of checks that **fell
  short**, and `Verdict.notices` (line 79) only `INFO`. So a warning on a passing compile check is never
  shown to the model.
- `BusinessRulesScorer.score` (`scoring/BusinessRulesScorer.java:60`) counts only the stylesheet's own
  `xsl:message`s (`ErrorType.CODE`, and only when `includeTransformMessages` is on, line 91), not Saxon's
  warnings.

**Checked against Stroom's Saxon (30 November 2026).** XSLT 3.0 lets a stylesheet say what happens when a
record matches more than one template of the same priority: `<xsl:mode on-multiple-match="fail"/>` turns
the tie from a warning into the dynamic error `XTDE0540`. Stroom uses Saxon HE 9.9.1-8
(`gradle/libs.versions.toml:193`), which implements XSLT 3.0. Each case below was run with that jar,
against records-jsonl's three templates and a sample holding one login record and one of another kind.
The rows marked *review* were found or re-run by the review.

| Stylesheet | Result |
|---|---|
| As learned, `version="2.0"` or `"3.0"`, no `xsl:mode` | Warning `XTDE0540`, then `<Skipped/><Skipped/>`: today's fault |
| The same with `<xsl:mode on-multiple-match="fail"/>`, `version` 1.0, 2.0 or 3.0 | Error `XTDE0540`, no output |
| The same with the catch-all at `priority="-1"` | `<Login/><Skipped/>`, no error: the fix passes |
| Two predicates that both match (`[string[@key='kind']]` and `[… = 'login']`) | Error: a tie the text scan cannot see is caught |
| The same path written two ways (`/*/map` and `map/map[…]`) | Error: likewise |
| The tie in a named mode, with only the unnamed mode declared | Warning only: each mode needs its own declaration |
| The named mode declared (`<xsl:mode name="ev" on-multiple-match="fail"/>`) | Error |
| `default-mode="ev"` on the root, only the unnamed mode declared (*review*) | **No error and no warning**, `<Skipped/><Skipped/>` |
| The model's `<xsl:mode on-no-match="shallow-skip"/>` **before** the added declaration | Error on the tie |
| The model's `<xsl:mode on-no-match="shallow-skip"/>` **after** the added declaration (*review*, re-run) | **Warning only**, `<Skipped/><Skipped/>`: the later declaration for a mode wins, even one that does not set `on-multiple-match` |
| The added declaration, then the model's `warning-on-multiple-match="no"` (*review*) | **No error and no warning** |
| The model's own `<xsl:mode on-multiple-match="use-last"/>` beside the added one | Compile error `XTSE0545`, "conflicting values" |
| Two identical `fail` declarations (*review*) | No conflict |
| `xsl:apply-templates` inside `xsl:try` with an `xsl:catch` (*review*) | **No error**: the catch takes it, `<Caught/><Skipped/>` |
| A sample with no login record | No error: the tie is never met |

So where the declaration is put matters, and a declaration of its own is not enough: it must be on every
declaration of the mode, and every mode the stylesheet uses must have one.

`xsl:mode`, `xsl:try` and `xsl:catch` are all on the allow-list
(`transformation/HardCodedXsltAllowList.java:53–55`). `xsl:import`, `xsl:include` and packages are not,
so a learned stylesheet is always one file.

**How the error travels through Stroom.** Read in the code; not yet run.

- *The message.* `XsltFilter.endDocument` (`stroom-pipeline/…/filter/XsltFilter.java:339–346`) logs the
  exception as a `FATAL_ERROR` with `throwable.toString()`, which is
  `net.sf.saxon.trans.XPathException: Ambiguous rule match for …`. The code `XTDE0540` is **not** in it,
  though it is on the exception (`XPathException.getErrorCodeLocalPart()` returns it). The message quotes
  Saxon's compiled form of each pattern (`document-node()/element(Q{…}map)/…`) but names the line of each
  template. Saxon also calls `ErrorListener.fatalError`, so `ErrorListenerAdaptor` logs a second
  `FATAL_ERROR` with different text.
- *In the conversation.* A `FATAL_ERROR` makes `StepResult.passed` false, and the conversation treats the
  step as failed (`learning/Conversation.java:629`, `Judged.failed` at line 1185) with the diagnostics
  as its feedback. This holds when a candidate is run record by record (`extraction/PerRecord.java:86`):
  the records without a tie still write their events, but the error fails the step.
- *Everywhere else a candidate or binding is judged*, `StepResult.passed` is not asked. `Judging.rerun`
  (used by `Learning.learnAndBind`, `relearnUnderClaim` at `stage/Learning.java:617`, and the corpus
  check) and `Judging.judge` (used by stepping, reprocessing, and the new `Stage.rejudge` behind the Test
  button, `stage/Stage.java:293`) go straight to the scorecard. There `CompileScorer` scores 1.0 whenever
  some records wrote output, so a stylesheet whose tie hits only some records passes the compile check.
  Completeness, a gate in every preset (`CheckPreset.java:82`), then fails it for the records that wrote
  nothing, so it is refused, but under the wrong name, and a custom check set without Completeness would
  let it through.
- *While serving*, `XsltFilter` ends the run when not stepping. `PipelineFragmentRunner.serve` catches
  the `LoggedException` (`fragment/PipelineFragmentRunner.java:352`) and returns a `ServedStream` with
  the diagnostic but no shortfall; `gate.finish()` (line 341) is skipped, so the output's root is never
  closed. `Stage.stream` (`stage/Stage.java:594`) defers and relearns only for a record that fell short
  of the bar (line 605) or input the parser lost (line 621). The split filter is linked before the
  record tap, so the record that met the error is not counted as lost. The stream is recorded as served,
  with the events written before the error and none after.

**Change.**

1. **Read what the change needs from the stylesheet.** `StylesheetScan`
   (`transformation/StylesheetScan.java`) records only each instruction's local name (`record
   Instruction`, line 236). In `Handler.startElement` (line 119) also collect:
   - each `xsl:template` with a `match`, as `record Template(String match, String mode, String
     priority)`;
   - every mode the stylesheet uses: the `mode` attributes of `xsl:template` and `xsl:apply-templates`,
     the `default-mode` attribute of any XSLT element and `xsl:default-mode` on a literal result element,
     split on spaces, leaving out `#all`, `#default`, `#current` and `#unnamed`, with the namespace URI of
     any prefixed name;
   - each `xsl:mode` declaration, with its name and whether it sets `on-multiple-match` or
     `warning-on-multiple-match`;
   - each `xsl:try` that contains `xsl:apply-templates`, `xsl:next-match` or `xsl:apply-imports`, and
     the `errors` attribute of its `xsl:catch`;
   - whether the root is `xsl:stylesheet` or `xsl:transform`, or a literal result element (a simplified
     stylesheet).
2. **Report what would defeat the error.** Add `LearnedStylesheetCheck.ambiguities(String stylesheet)`,
   which returns one message per fault:
   - *Ties.* Pairs of templates in the same mode, both with no `priority`, where one match is a path of
     more than one step and the other is the same path followed by a predicate, compared after removing
     white space. Both then have a default priority of 0.5 (XSLT 3.0 §6.5), and Saxon gives a record
     that matches both to whichever comes last. A single name such as `Event` has a default priority of 0,
     so it already loses to `Event[...]` and must not be reported. The message: "The templates matching
     '/map/map' and '/map/map[...]' have the same default priority, so a record that matches both is
     given to whichever comes last. Give the catch-all `priority="-1"`."
   - *A mode setting that allows ties.* An `xsl:mode` whose `on-multiple-match` is anything but `fail`,
     or that sets `warning-on-multiple-match`. The message says that Learning Flow requires
     `on-multiple-match="fail"` and that the attribute should be left out. `fail` itself is not reported,
     so a stylesheet that already carries what step 3 adds, including one read back from a stored
     translation, is not refused for it.
   - *A catch around template rules.* An `xsl:try` around `xsl:apply-templates`, `xsl:next-match` or
     `xsl:apply-imports` whose `xsl:catch` has no `errors` attribute, or one that covers `XTDE0540`
     (`*`, `err:*` or `err:XTDE0540`). It hides a tie, and, while serving, any other error that step 5
     relies on. The message asks for the codes to be named. This is a stricter rule than any the
     stylesheet needs today, and it is the one place where A2 refuses something that is not itself a
     fault; see *Risks*.
3. **Add the declaration to every learned stylesheet.** Add `LearnedStylesheetCheck.strict(String
   stylesheet)`. For every mode the stylesheet uses, and for the unnamed mode:
   - on every `xsl:mode` declaration of that mode the model wrote, set `on-multiple-match="fail"`,
     replacing any value, and remove `warning-on-multiple-match`;
   - where the mode has no declaration, add `<xsl:mode xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
     name="…" on-multiple-match="fail"/>` straight after the root's start tag, **on the same line**, so
     that the line numbers in Saxon's messages still match the text the model wrote and is shown again
     (`learning/QuestionText.java:300`). The element declares its own namespace, so a root that uses a
     prefix other than `xsl` works, and it declares the prefix of a named mode where that prefix is
     declared below the root (otherwise Saxon gives `XTSE0280`).

   Setting the attribute on every declaration, rather than adding one declaration first or last, makes the
   result the same whatever order Saxon reads declarations in. A simplified stylesheet is returned
   unchanged: it has no template rules to tie, and an `xsl:mode` inside it is a compile error
   (`XTSE0010`). Applying `strict` twice gives the same text as applying it once. Finding the start tag
   must skip quoted attribute values, which may hold a `>`, and any comment or processing instruction
   before the root. `strict` runs only on a stylesheet the scan has read, so a stylesheet that cannot be
   read is already refused for that.

   Learning Flow adds the declaration itself rather than asking the model to write it, so that no
   stylesheet goes without it. Apply it in three places:
   - **Where a candidate is judged:** `PipelineStepRunner.prepare` (`element/PipelineStepRunner.java:134`,
     where the candidate is set as injected code at line 152), for an `XSLTFilter` step. This covers the
     conversation and `Judging.rerun`. The test fixture `StandInXsltStep`, a separate Saxon runner, must
     call the same method, or the scenario tests will judge candidates more leniently than a node does.
   - **Where a learned stylesheet is stored:** `FragmentWriter` (`fragment/FragmentWriter.java`, the
     `XsltDoc` cases at lines 180 and 303), the only writer of `XsltDoc` in the module, reached by
     promotion, drafts and `copyInto`. What is stored is then the text that was judged, and a person who
     opens it sees the declaration.
   - **Where a fragment is served:** `PipelineFragmentRunner.serve` sets the injected code to nothing
     (`fragment/PipelineFragmentRunner.java:327`). Set it instead to `strict` of the fragment's stored
     stylesheet, as `run` already injects a snapshot's code for an as-processed reprocess (line 198). This
     covers what the store cannot: a stylesheet learned before this change, and a person's hand edit in
     the XSLT editor, which `Promotion.freshened` (`stage/Promotion.java:259`) snapshots as it is and which
     may have removed the declaration. Without it, those would serve without the error, which the
     decision above rules out. It needs the runner to read the XSLT document, which it does not today.

   This takes the place of matching on the words "Ambiguous rule match", which the first version of this
   proposal suggested: the error comes from the XSLT standard, not from Saxon's wording.
4. **Fail the compile check on a fatal error and on the scan's findings.** In `CompileScorer.score`:
   - score 0.0 when any of the step's diagnostics is a `FATAL_ERROR`. This makes `Judging.rerun`,
     `Judging.judge` and the Test button report a tie, or any other error that stopped the transform, as
     a compile failure under its own name, rather than leaving it to Completeness;
   - for an XSLT step (`XsltStep.ELEMENT_TYPE`) whose `configuration()` is not null, score 0.0 when
     `ambiguities` finds anything. `Attempted.configuration` is set only by the conversation's own
     judging (`learning/Conversation.java:970`); it is null from `Judging.rerun` (`stage/Judging.java:118`),
     `heldTo` (`Conversation.java:917`) and `PipelineFragmentRunner.run` (line 254). The null guard is
     the one `LiteralsScorer` uses (`scoring/LiteralsScorer.java:84`). So the scan runs only in the
     conversation, which is enough, since every learning, relearning and improvement goes through it;
     the error from step 3 covers the other paths.
5. **Name the error in what Stroom logs.** In `XsltFilter.endDocument`, when the exception is an
   `XPathException` with an error code, put the code in front of the message (`XTDE0540: Ambiguous rule
   match for …`), and log the failure once rather than twice (`ErrorListenerAdaptor` logs a second
   `FATAL_ERROR` for it). This is a change to `stroom-pipeline`, so it shows in every pipeline's error stream, and it is
   useful there too. Learning Flow can then add a plain explanation where a diagnostic starts with
   `XTDE0540` (the sentence from step 2), in the feedback and in the reason for relearning. Nothing
   *decides* on the code: step 4 and step 6 act on any fatal error.
6. **Relearn when a served stream stops on a fatal error.** This is what makes the declaration useful
   while serving, and it is missing today.
   - *What `ServedStream` must carry.* Which element stopped the run, its diagnostic, and the record it
     stopped on: `RecordTap.current()` (`fragment/RecordTap.java:81`) still holds the parser's record
     after the run. A fragment that is given records has no tap, and then no record is carried.
   - *A third case in `Stage.stream`*, after the shortfall (line 605) and lost-input (line 621) cases, so
     that their reasons keep precedence: if the run stopped on a `FATAL_ERROR` from any element of the
     fragment, defer it through `Stage.session` (line 673), with the diagnostic as the reason, as the
     other two cases do. Any element, not only the transform: it needs no telling apart, and a parser that
     stops partway gives partial output in the same way.
   - *A new `Judged` factory*, `Judged.stoppedAt(served, record, reason)`. `Judged.lostFrom`
     (`stage/Judged.java:84`), the model for the lost-input case, has no failing index and no
     held records, and candidates are held only to `served.held()` (`stage/Learning.java:599`).
     Without the record, the relearning would judge candidates on the stream's opening sample, which need
     not contain the record that met the tie. `stoppedAt` sets `fellShort` to the record's index and
     `held` to the record, so the session starts from it, and the model sees the error on it.
   - *The worker's full pass.* `Learning.fullPass` (`stage/Learning.java:917`) runs the held stream through
     a newly promoted binding with the same `serve`, and `HeldPass.clear()` (`stage/HeldPass.java:37`) is
     `shortfalls.clear() && lostInput == null`. A binding that still stops on the stream would count as
     clear: the worker wakes the stream, the task defers it again under the third case, and a new session
     opens. `MOST_SESSIONS_PER_STREAM` (`Stage.java:816`) does not stop this, because it counts sessions
     against the same stamp (line 707), and each promotion changes the stamp. Add the stop to `HeldPass`:
     not clear when the run stopped, and `judged()` returns `stoppedAt`. The worker's own round limit
     (`MOST_ROUNDS`) then parks the session if the stream will not clear.
   - The deferral discards what the downstream wrote for the earlier records (`Stage.java:582`), which
     also disposes of the unclosed root.

   This is the serving half of bug 17 in `docs/learning-flow-possible-bugs.md` (a translation that fails
   outright on a changed format is not treated as drift), so the two should be built together.

The scan in step 2 and the error in step 3 cover each other's gaps. The scan does not depend on the
sample, so it refuses records-jsonl even from a sample that holds no login, but it compares pattern text
and cannot see two different predicates that both match, the same path written two ways, union patterns,
`*[…]` catch-alls, `mode="#all"` or an explicit `priority="0.5"`. The error sees every tie, but while
learning only for records the sample contains. Because the declaration is also served, a tie the sample
did not hold is met on the first served record that has it, and step 6 relearns the translation from that
record instead of writing the wrong event.

**The Test button.** `Stage.rejudge` (`stage/Stage.java:293`), added on 30 November, judges a stored
translation over a stream for a person reviewing a draft. It goes through `Judging.judge`, so after step 3
it runs the stored text with the declaration, and after step 4 a tie shows there as a failed compile check
with Saxon's message, which is what a reviewer needs to see before approving.

Do **not** put any of this in `LearnedStylesheetCheck.refusals` (line 76). That is the safety check behind
`PermittedScorer`, which `scoring/PermittedScorer.java:37` describes as "a safety check rather than a
quality one". A tie refused there would be reported as "Uses only what it may", and would give the
learner up with "The translation uses something a learned translation may not"
(`learning/StopReports.java:339`).

**Test.** Each fails today.

- `TestLearnedStylesheetCheck`
  (`stroom-learning-flow/stroom-learning-flow/src/test/java/stroom/learningflow/transformation/`):
  - `ambiguities`: records-jsonl's three templates (a tie); the same with `priority="-1"` on the catch-all
    (none); `Event` beside `Event[...]` (none); the same tie written with different white space (a tie);
    `on-multiple-match="use-last"` and `warning-on-multiple-match` (reported); `on-multiple-match="fail"`
    (not reported); an `xsl:try` around `xsl:apply-templates` with a catch-all `xsl:catch` (reported) and
    with `errors` naming other codes (not reported).
  - `strict`: a declaration added for the unnamed mode, for each named mode and for a `default-mode`;
    `#all` and the other special values left out; the model's own `xsl:mode` given the attribute rather
    than a second declaration added, in either position, and its `warning-on-multiple-match` removed; the
    added text on the root's line, so every line keeps its number; an `x:transform` root and a mode prefix
    declared below the root; a `>` inside an attribute value of the root and a comment before it; a
    simplified stylesheet unchanged; applying it twice gives the same text.
  - Run with real Saxon, so that a Saxon upgrade that changes the behaviour is caught: records-jsonl's
    stylesheet after `strict` fails with `XTDE0540` over a sample with a login record, and the fixed one
    does not; the two-predicate tie fails although `ambiguities` finds nothing; the model's
    `on-no-match="shallow-skip"` placed after the root's first child still fails; a `default-mode` tie
    fails.
- `CompileScorer`: a step with a `FATAL_ERROR` diagnostic and some output scores 0.0; an XSLT step with
  the records-jsonl stylesheet as its configuration scores 0.0; the same step with no configuration does
  not throw.
- `HeldPass`: a pass whose run stopped on a fatal error is not clear, and its `judged()` holds the record.
- `XsltFilter` (in `stroom-pipeline`): the logged message starts with the error code, and one failure
  logs one `FATAL_ERROR`.
- Serving (in `stroom-app`, beside `TestTheJudgedRunIsTheServedRun`): a promoted fragment whose
  catch-all ties, served a stream whose third record is a login, is deferred, its learner is marked for
  relearning with the tie as the reason, and the session's held record is the third record. Today the
  stream is recorded as served. That nothing from the first two records reaches the output cannot be
  asserted at the level of `Stage.stream`, because the gate has already passed them downstream and the
  processing task discards them on the deferral; it needs a test that runs a real processing task.
- Serving a stylesheet stored without the declaration (as before this change, or after a hand edit)
  still stops on the tie.

**Size.** About 330 lines of main code and 380 of tests:

- `StylesheetScan`: about 70 lines (templates, modes in use including `default-mode`, mode declarations,
  `xsl:try` around template rules, the kind of root).
- `LearnedStylesheetCheck.ambiguities`: about 90 lines (ties after normalising white space, mode settings,
  catches; the messages).
- `LearnedStylesheetCheck.strict`: about 70 lines (finding the root's start tag and each `xsl:mode`,
  setting the attribute, adding declarations with their namespaces).
- `CompileScorer`: about 20 lines.
- `PipelineStepRunner`, `FragmentWriter` and `StandInXsltStep`: a line or two each.
- `PipelineFragmentRunner.serve`: about 20 lines (reading the stored stylesheet and injecting it strict).
- `XsltFilter`: about 15 lines (the code in the message, one `FATAL_ERROR` per failure).
- `ServedStream`, `Stage.stream`, `Judged.stoppedAt` and `HeldPass`: about 45 lines.
- Tests: the serving tests need a promoted fragment and a stream, and one needs a real processing task,
  as the `stroom-app` Learning Flow tests build them, which is most of the test lines.

**Risks.**

- *Misses while learning.* The scan misses ties written differently from the common shape, and the error
  misses ties on records the sample does not hold. Such a tie is promoted, and caught only when a served
  stream meets it.
- *One record stops a stream.* A tie on a single record of a large stream defers the whole stream and
  opens a relearning. That is the intent, since the alternative is a wrong event, but a feed with a rare
  record kind will relearn when that kind first arrives. `MOST_SESSIONS_PER_STREAM` stops a stream that
  keeps failing against the same translation from opening session after session, and with the `HeldPass`
  change the worker's round limit stops it across promotions.
- *Other fatal errors now relearn too.* Step 6 acts on any fatal error from the fragment. A learned
  stylesheet that fails on some records today (a date it cannot cast, say) produces partial output
  silently; after the change it relearns. That is right, but it may show how many such streams there are
  in a burst after release.
- *A stricter compile check.* Step 4 fails the compile check on any `FATAL_ERROR`, on every path. A
  binding that today stops partway on a stream it is stepped or reprocessed over, and is passed by the
  other checks, will now show as failed. That is the truth about it, but it will look like a regression to
  someone who has been stepping it.
- *Refusing catches.* Step 2 refuses an `xsl:try` around template rules that catches everything. A model
  that uses one to keep going past a bad record will be asked to name the errors it means. If that proves
  too strict, the alternative is to accept such stylesheets and record the hole: a tie inside a
  catch-all is then neither reported nor relearned.
- *Editing the stylesheet's text.* `strict` edits the model's text. If it puts something in the wrong
  place, the candidate fails to compile for a reason the model cannot see. It runs only on stylesheets the
  scan has read, keeps every line number, and the awkward roots listed under *Test* are tested.
- *Stored and served text can differ.* After a hand edit that removes the declaration, the stored text
  lacks it and the served run has it, because `serve` adds it. They differ only on a tie, where the
  served run stops.
- *The message from Saxon is hard to read.* It quotes compiled patterns with `Q{…}` namespaces. It names
  the two lines, which is enough to act on, and step 5 lets Learning Flow add a plain sentence.
- *A change to `stroom-pipeline`.* Step 5 changes what every pipeline logs for an XSLT error. The old
  text is kept after the code, so a search for it still finds it, but anything that matches on how the
  message starts will not. It should be checked with the people who own that module.
- *The check must stay out of the safety check.* If it is later moved into `refusals` for tidiness, a tie
  would give the learner up as unsafe. The comment in `CompileScorer` should say why it is not there.
