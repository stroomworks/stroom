# Learning Flow run LF12-10-B: the same three presets, with re-dated samples and a new review prompt

10 December 2026

## In brief

Run LF12-10-B repeated run LF12-10-A on the same day, with two changes. First, the six sample logs whose dates
were more than 180 days old were moved to 21 and 22 September 2026, keeping every time of day and every gap
between records. Second, the prompt for the model review gained a paragraph explaining how Stroom handles times.
Everything else was the same: the thirteen test logs, the three presets (Lenient, Standard and Strict), Claude
Haiku as the learning model, and Fable as the judge of the results. The LF12-10-A report,
[2026-12-10-learning-report.md](2026-12-10-learning-report.md), explains the presets and the terms used here.

The main findings are these.

- **The new review paragraph did exactly what it was meant to.** In LF12-10-A, false objections about the year
  and the time zone were behind most of the review's wrong verdicts, and all four of its SYSLOG verdicts were
  wrong because of them. In LF12-10-B no review raised a false objection about a time. Both SYSLOG reviews
  now pass, correctly, at the first reading.
- **Re-dating the samples removed the forged years, but did not fix the cause.** Every event in every draft
  carries its record's own year, and the times check did not refuse anything. But the reason is that the dates
  are now recent, not that the times check has changed. Its message to the model still invites it to drop a year,
  and with the samples dated this year a dropped year would now give the right answer by coincidence. The
  times-check fix proposed in section 5.1 of the LF12-10-A report is still needed.
- **Strict did better, because the dates no longer stopped it.** Strict produced eight drafts where it produced
  five, and the three Strict sessions that parked on dates in LF12-10-A all produced drafts. The other parks are
  the same faults as before: the yield check counting the wrong records (three sessions), the choice of pipeline
  elements for JSON lines (two), and sessions running out of time (two).
- **Haiku's review is now more accurate, and its mistakes have changed direction.** Of its 27 verdicts, 21 were
  right, 3 were borderline and 3 were wrong. In LF12-10-A, 6 of 24 were wrong, all of them failing a translation
  that deserved to pass. In LF12-10-B all three wrong verdicts passed a translation that deserved to fail. Its
  "fail" verdicts can now be trusted; its "pass" verdicts cannot yet be read as a clean bill of health.
- **The quality of the translations did not improve, and varied a lot from run to run.** Nothing that drafts a
  translation changed between the runs, yet six of the 27 sessions that drafted in both runs changed
  grade, all of them downwards. That variation is larger than any difference between the presets, so one run per preset is not enough to
  rank them or to measure a prompt change.

**Two operational findings** came out of watching the run (section 2.3): sessions waiting for the model are
released in batches, which added about half an hour of waiting, and a full run of 39 sessions spends more than the
cluster's default hourly spend ceiling.

## 1. How the run was set up

| Setting | Value |
|---|---|
| Folder in Stroom | *System / LF12-10-B* |
| Learning Flow documents | The same three as LF12-10-A, in *System / Learning Flows* |
| Model | *LLM Model Haiku*, used both for learning and for the model review |
| Feeds | `LF12-10-B-<FORMAT>-EVENTS`, holding raw streams 2994 to 3006, uploaded at 11:16 UTC |
| Pipelines | Three for each feed, named `<feed> Lenient`, `<feed> Standard` and `<feed> Strict`, with processor filters 402 to 440 |
| Built-in prompt version | 26 (LF12-10-A used 25). Every session recorded version 26 and the new review paragraph |

### What changed from LF12-10-A

**The sample dates.** Six samples were dated more than 180 days before the run, and five of those were more than
365 days old, which is outside the times check's window. They were moved forward as follows. The other seven
samples were already dated September 2026, or carry no year, and were not changed. The repository's test fixtures
were not changed, because more than thirty tests depend on their exact dates.

| Sample | Dates in LF12-10-A | Dates in LF12-10-B |
|---|---|---|
| APACHE_ACCESS | 21 and 22 September 2025 | 21 and 22 September 2026 |
| AUDITD_AUSEARCH | 21 and 22 September 2025 | 21 and 22 September 2026 |
| AUDITD | Unix times in September 2025 | The same, one year later |
| CSV_MIXED, NESTED_AUDIT, NESTED_ENTRIES | 17 June 2020 | 21 September 2026 |

**The model-review prompt.** After the checklist, the review question now says:

> How Stroom handles times: stroom:format-date is given the pattern of the record's time, not of the event's, and
> always writes the time in UTC to the millisecond, so a time ending in Z is right. Where the record's time has no
> year, Stroom takes the year from when the data arrived, and where it has no zone, from the zone set for the feed;
> neither is invented, so do not object to either. But where the record's time does carry a year, or is a Unix
> time, the event's year must be that year: a translation that drops a year the record holds, so that Stroom
> supplies another, writes a false time.

The prompts for choosing the pipeline elements, writing the parser and writing the translation were not changed.

## 2. What happened

All 39 sessions had finished by 12:00, 44 minutes after the logs were uploaded.

| Preset | Drafted | Passed normally | Came from the exhaustion step | Parked | Tokens used | Attempts at the translation |
|---|---|---|---|---|---|---|
| Lenient | 12 of 13 (LF12-10-A: 12) | 7 | 5 | 1 | 2.8 million (2.6) | 58 (57) |
| Standard | 12 of 13 (12) | 9 | 3 | 1 | 4.0 million (2.9) | 65 (59) |
| Strict | 8 of 13 (5) | 7 | 1 | 5 | 7.0 million (6.9) | 119 (96) |

The run spent 13.8 million tokens in all, against 12.4 million for LF12-10-A. Only one of 242 attempts at a
translation passed at the first try. As before, most attempts fell short on conformance to the schema.

More drafts came from the exhaustion step than in LF12-10-A: nine against seven. They are APACHE_ACCESS, AUDITD,
AUDITD_AUSEARCH, NETFILTER and WINDOWS_SECURITY under Lenient; AUDITD, NETFILTER and WINDOWS_SECURITY under
Standard; and APACHE_ACCESS under Strict. Only one of them, WINDOWS_SECURITY under Standard, actually writes
records as marked `Unknown`s; the others passed the exhaustion step with a complete translation.

The model review ran 27 times. Under Standard it passed 6 translations and failed 6. Under Strict, where it is a
gate, it failed 8 candidates and passed 7, and four Strict sessions went through more than one round of
review.

### 2.1 Why seven sessions parked

| What went wrong | Sessions | LF12-10-A |
|---|---|---|
| The yield check counted the wrong records | CSV_MIXED, NESTED_ENTRIES and RECORDS_JSON, under Strict | The same three, for the same reasons and at the same scores |
| The model chose pipeline elements that cannot work for JSON lines | RECORDS_JSONL under Lenient and Strict | All three presets |
| The session ran out of time | AUDITD_AUSEARCH under Standard; NETFILTER under Strict | AUDITD_AUSEARCH under Strict |
| The times check refused the sample's dates | None | APACHE_ACCESS and NESTED_AUDIT under Strict (and AUDITD, before it parked on the literals check) |

**The yield parks are unchanged.** In CSV_MIXED the parser counts the header line as a record, so even a correct
translation scores five out of six. RECORDS_JSON and NESTED_ENTRIES start with a parser that is not the Data
Splitter, so no record boundary is worked out and the whole document counts as one record. The three sessions
together spent 1.4 million tokens on attempts that could not pass. CSV_MIXED under Strict is worse than last time:
to satisfy the yield check, the exhaustion step wrote an invented `Unknown` event for the header line, which every
mechanical check accepted and only the model review refused.

**RECORDS_JSONL.** Under Lenient and Strict, Haiku again chose `DSParser -> JSONParser -> XSLTFilter`. The chain
check accepted it, because it checks only the element names. The JSON parser was then given the Data Splitter's
XML, stopped at its first character, `<`, and the session went to the exhaustion step and parked without the model
being told what was wrong. Under Standard it chose `DSParser -> XSLTFilter`, which can run, and drafted. But that
was luck, not the right answer: the translation reads each JSON line with two regular expressions, and loses the
session id and duration of the logouts. The right chain is `JSONParser -> XSLTFilter`, which RECORDS_JSON chose.
Across both runs, five of the six RECORDS_JSONL sessions were lost this way.

**Running out of time while holding a passing translation.** AUDITD_AUSEARCH under Standard passed the checks
three times (at turns 9, 17 and 23), and each time the session went on to learn more records and started again.
It ran out of time after 15.4 minutes and 1.8 million tokens, with nothing drafted. NETFILTER under Strict passed
the exhaustion step five times and was sent back each time, in near-identical rounds, for 46 turns and 2.1 million
tokens. The pack does not record what sent it back. In LF12-10-A this happened only under Strict; now it happens
under Standard too.

### 2.2 Why the Strict improvement came from the dates

All three Strict sessions that the times check stopped in LF12-10-A produced drafts this time. NESTED_AUDIT under
Strict drafted at its first attempt that was valid against the schema, for 106,000 tokens against 551,000 in
LF12-10-A. APACHE_ACCESS and AUDITD under Strict also drafted, after several rounds of review. AUDITD_AUSEARCH
under Strict, which ran out of time in LF12-10-A, drafted too. None of this reflects a change in the system,
except that the samples now sit inside the times check's window.

### 2.3 Two operational findings

**Sessions waiting for the model are released in batches.** A processing task never asks the model itself. It
records the first question and leaves the session waiting, and a background job, *Learning Flow Deferred
Learning*, carries the waiting sessions on. Each run of the job takes up to the batch size of the oldest waiting
sessions (15 on this instance) and does not finish until every one of them has finished. So a session that misses
the first batch waits for the slowest session of that batch, not for the first free place. In this run nine
sessions waited 29 minutes for their first answer, until APACHE_ACCESS and CSV_MIXED under Strict, deep in their
exhaustion steps, finished. LF12-10-A showed the same pattern. The time spent waiting does not count against a
session's 15 minutes, so no result was affected, but it made the run much longer than it needed to be. The fix is
in `DeferredWorker.advance()`: start the next waiting session as soon as a place is free, rather than waiting for
the whole batch.

**The cluster's spend ceiling.** Stroom stops new learning sessions from opening once all Learning Flows together
have spent `stroom.learningFlow.spendTokensPerHour` in the last hour. The default is 10 million tokens. This run
spent 11.9 million in its first half hour, so the Smart Pipelines showed "Spend limit". It did not affect the
run, because every session had already started, and sessions already running are left to finish. The ceiling has
been raised to 30 million on the development instance, which is enough for one full run an hour.

## 3. How good are the translations?

Fable graded every draft against what a careful Stroom content developer would write, using the same standard as
before: **good** means a developer would change little; **acceptable** means the meaning is right but some
information is lost to free text, or a minor field is wrong; **poor** means records are lost or an analyst would be
misled. The grade from LF12-10-A is in brackets.

| Log | Lenient | Standard | Strict |
|---|---|---|---|
| APACHE_ACCESS | poor, exhaustion (poor) | poor (poor) | poor, exhaustion (parked) |
| AUDITD | poor, exhaustion (poor) | poor, exhaustion (poor) | poor (parked) |
| AUDITD_AUSEARCH | poor, exhaustion (poor) | parked, out of time (poor) | acceptable (parked) |
| CSV_MIXED | good (good) | good (good) | parked (parked) |
| CSV_MULTILINE | acceptable (acceptable) | acceptable (good) | good (good) |
| FIXED_WIDTH | acceptable (acceptable) | acceptable (acceptable) | poor (good) |
| NESTED_AUDIT | acceptable (acceptable) | acceptable (acceptable) | acceptable (parked) |
| NESTED_ENTRIES | acceptable (acceptable) | acceptable (acceptable) | parked (parked) |
| NETFILTER | poor, exhaustion (poor) | poor, exhaustion (poor) | parked, out of time (acceptable) |
| RECORDS_JSON | acceptable (acceptable) | acceptable (good) | parked (parked) |
| RECORDS_JSONL | parked (parked) | acceptable (parked) | parked (parked) |
| SYSLOG | acceptable (good) | acceptable (acceptable) | acceptable (acceptable) |
| WINDOWS_SECURITY | acceptable, exhaustion (acceptable) | poor, exhaustion (acceptable) | acceptable (good) |

| Preset | Good | Acceptable | Poor | Parked |
|---|---|---|---|---|
| Lenient | 1 (LF12-10-A: 2) | 7 (6) | 4 (4) | 1 (1) |
| Standard | 1 (3) | 7 (5) | 4 (4) | 1 (1) |
| Strict | 1 (3) | 4 (2) | 3 (0) | 5 (8) |

### What the grades show

**The years are right.** Fable checked every event's year against its record. In every draft, and in every
stylesheet of the parked sessions, the year is the record's own. The forged year, LF12-10-A's worst fault, does
not occur.

**The pattern by log is the same as before.** CSV, fixed-width, JSON, nested XML, syslog and Windows logs came out
good or acceptable in most presets. Apache access logs, the two kinds of Linux audit log and firewall logs came
out poor wherever they drafted, with one exception: AUDITD_AUSEARCH under Strict reached acceptable, after two
rounds of review each fixed a real fault (an invented `root` user on two failed logons, and four logon events for
one login).

**Run-to-run variation is large.** For most logs nothing that affects drafting changed between the runs. The
samples of NETFILTER, SYSLOG and WINDOWS_SECURITY are byte for byte the same, and so are the prompts. Even so, five
of those nine results moved. Across all thirteen logs, 27 sessions drafted in both runs, and six of them
changed grade, all downwards. The same fault also moves between presets from run to run: for example, NETFILTER's wrong ports for
the packet quoted inside an ICMP error were Lenient's fault in LF12-10-A and are Standard's in LF12-10-B. These
faults belong to the log format and the prompts, not to a preset.

**Two good LF12-10-A drafts were good because of a review that did not happen this time.** WINDOWS_SECURITY under
Strict was good in LF12-10-A because the review failed its first candidate; this time the review passed it.
NETFILTER under Strict was the best of its log because three reviews sent it back; this time it never reached a
review.

### The faults that recur

These are the faults Fable found most often. Most of them were also in LF12-10-A.

- **Outcomes not recorded as outcomes.** Where a record states that something failed, the event should say so
  with `Success` set to false. Several drafts leave it out or put it only in a description: APACHE_ACCESS under
  Standard has a status code on every record and an outcome on no event; FIXED_WIDTH under Strict writes denied
  logons with no `Success`; RECORDS_JSON's last refused stylesheet under Strict makes failed logins read as
  successes.
- **Placeholders that score full marks.** AUDITD under Standard writes 14 of its 19 sample lines as empty
  `Unknown`s, WINDOWS_SECURITY under Standard writes every process creation that way, and every `POST` in
  APACHE_ACCESS under Strict is an empty `Unknown`. Each is reported to the approver as "scored 1.0".
- **One thing written as several events.** All six AUDITD parsers, across both runs, treat each line as a record,
  so one audit event of several lines becomes several events. Haiku never joins the lines without being told to.
- **Information silently dropped.** The protocol in NETFILTER, the entry id in the nested XML logs, the session id
  in the JSON logs, the logon type and logon id in WINDOWS_SECURITY.
- **The system name and environment.** In most drafts `Environment` is empty, the feed name, or an invented value
  such as `Production`. NESTED_AUDIT under Lenient has an empty `System/Name` in every event, from a one-character
  path mistake.
- **Device and client.** All three NESTED_ENTRIES stylesheets write the host as the client and leave the device
  empty, as all three did in LF12-10-A.
- **A quoted `Z`.** Two drafts match the `Z` at the end of a timestamp as literal text instead of reading it as the
  time zone, which is right only while the feed's zone is UTC.

## 4. Was Haiku's review accurate?

The model review ran 27 times in 21 sessions. Fable's judgement of each verdict:

| | LF12-10-B | LF12-10-A |
|---|---|---|
| Right | 21 | 16 |
| Borderline (defensible, tolerable or generous) | 3 | 2 |
| Wrong | 3, all passing a translation that should have failed | 6, all failing a translation that should have passed |
| Total | 27 | 24 |

### The new times paragraph

- **It stopped the false date objections completely.** In LF12-10-A, 8 of the 12 reviews of NETFILTER, SYSLOG and
  WINDOWS_SECURITY objected that the year or zone was invented, and it was the only blocking objection in all four
  SYSLOG reviews. In LF12-10-B none of the 27 reviews did. The misreading of the `stroom:format-date` pattern as
  the output's format has also gone.
- **It did no harm that Fable could find.** No review missed a time fault because of it. Several summaries now
  tell the approver that the times keep their year or zone, which is harmless and arguably useful.
- **It led to one new, correct finding.** Three reviews of the AUDITD drafts noticed that a Unix time is absolute,
  so passing it through the feed's time zone, as all three AUDITD stylesheets do, is a fault that would show as
  soon as the feed's zone was not UTC.
- **Its main purpose was not tested.** It was written to help the reviewer catch a dropped year. No draft dropped
  one, because the re-dated samples no longer pushed the model to. A future run should keep at least one sample
  dated in an earlier year, with the times check as advice, to test it.
- **It has one gap.** It covers a record time with no year or no zone. It does not say that a `Z` or offset in the
  record must be read, not quoted. Two reviews missed a quoted `Z`, and one called the pattern correct.
- **It cost one useful remark.** In LF12-10-A, a review's objection about a missing zone, though wrong as an
  objection, prompted the approver to confirm the feed's zone. Now nothing does. That fact belongs in the
  mechanical findings: "the record's times carry no zone; they were read as UTC because no zone is set for the
  feed".

### What the review still gets wrong

- **Its "fail" verdicts are reliable; its "pass" verdicts are not.** Every fail Fable could check was right, and
  each concerned something every mechanical check had passed: an invented event, dropped outcomes, a lost
  session, wrong ports. But all three wrong verdicts were passes, and several right passes sat over faults the
  review could have seen.
- **It gives way on a second look.** AUDITD under Strict was failed for an invented `ChangeDir` event, and then
  passed when the event was renamed `Access`. FIXED_WIDTH under Strict was failed for hiding denied logons, and
  then passed although the next candidate still had no `Success`. The second review is not shown what the first
  one said.
- **Where it draws the line between a note and a blocking objection moves.** The same losses in WINDOWS_SECURITY
  under Strict were blocking in LF12-10-A and only notes in LF12-10-B. The prompt makes an objection blocking only
  where an event says something false or loses what the record says, which leaves out one thing written as several
  events, an outcome given only in free text, and an action that is merely the wrong one.
- **It notices what is present better than what is absent.** It missed dropped entry ids in three reviews, and in
  one said nothing was lost.
- **It still repeats one fault once per record**, up to 14 times, using up its limit of 20 objections.
- **Its most useful objections are still thrown away.** When it raises a fault of the whole translation, it gives
  it as record 0, and the system drops any objection that names a record not shown. NETFILTER under Standard lost
  its two best objections this way, and four more were lost across the CSV and fixed-width logs.

### What the approver sees

Under Standard, the review is advice. Six Standard drafts are waiting for approval with a "fail" that Fable agrees
with: APACHE_ACCESS, AUDITD, NETFILTER, RECORDS_JSON, RECORDS_JSONL and WINDOWS_SECURITY. Each lists real faults,
and in several the reviewer had already described the fix, but nothing followed. A person approving them should
read the review first. Unlike LF12-10-A, none of the drafts waiting for approval has a wrong year.

## 5. Changes

Fable's four reviews confirm most of section 5 of the LF12-10-A report, correct parts of it and add to it. This
section lists only what this run changes. Section 5 of the LF12-10-A report still stands where it is not
mentioned here.

### 5.1 Times: still needed, now harder to see (corrects LF12-10-A 5.1)

Re-dating the samples hid the forged-year fault rather than fixing it. The times check and its message to the
model are unchanged, and old data will arrive on real feeds. The automatic check proposed in LF12-10-A 5.1 (where
a record holds a year or a Unix time, the event's year must be that year) is still the proper defence, because the
review is off under Lenient and only advice under Standard. Three additions:

- Keep one sample dated in an earlier year in the test set, run with the times check as advice, so that the fault
  and its fix can be seen.
- Tell the writer the two rules it is not yet told. The prompt for writing the translation already says that a
  missing year comes from when the stream was received and a missing zone from `ResolvedTimeZone`, and never to
  write either as a literal. It does not say that a `Z` or offset in the record must be read by the pattern, not
  quoted, or that a Unix time is absolute and must not be read in the feed's zone.
- Give stylesheets a Stroom function that converts a Unix time, so that no stylesheet needs the `1970-01-01`
  literal or passes an absolute time through the feed's zone. A simple check would catch the zone fault: run the
  sample a second time with a different feed zone; events whose records hold a Unix time or an offset must not
  move.

### 5.2 Keep a passing translation, and stop repeating rounds (extends LF12-10-A 5.4)

This is now the most expensive fault in the run: AUDITD_AUSEARCH under Standard and NETFILTER under Strict, 3.9
million tokens between them, both of which had passed the checks before they parked.

- Never park a session that holds a translation that passed. When time runs out, send the best passing
  translation to the review and to the person, marked as not covering the unfinished round.
- Record which check sent a passing candidate back, and what it said, in the turns and in the stop report.
- Stop when a round repeats the previous round's sequence of outcomes, or when the score does not move.
- When a later round learns more records, start it from the passing translation, and fall back to that
  translation if the round fails. At present every later round starts with an answer that scores 0.

### 5.3 Make a revision an edit, and show the reviewer its earlier objections (extends LF12-10-A 5.5)

Under Strict the review loop now has real evidence behind it. Where the model edited the reviewed translation
(AUDITD and AUDITD_AUSEARCH), each round took two turns and fixed a real fault. Where it started again from nothing
(APACHE_ACCESS), each round took seven or more turns, went through the exhaustion step, and the third candidate
was worse than the second.

- After a failed review, give the model the reviewed translation, its output and the blocking objections, and ask
  for the smallest change that answers them. Do not send a revision round to the exhaustion step.
- Keep the best candidate, not the latest.
- Show a repeated review what it said before, and ask, for each objection, whether it has been answered in
  substance and how.
- Under Standard, allow one revision after a blocking objection. Six Standard drafts are waiting with faults the
  review identified, each one revision away from a fix.

### 5.4 Widen and define what may block a review (corrects LF12-10-A 5.9)

LF12-10-A suggested narrowing the review as a gate. This run shows the opposite: its blocking objections were all
right, and what it lets through is the problem. Allow it to block on one thing written as several events, on an
event for something that did not happen, and on a stated failure with no `Success`. Define "loses what the record
says" by a list (who, what, to what, from where, when, and with what outcome), so the same draft gets the same
verdict twice.

### 5.5 Keep objections about the whole translation

Let the reviewer raise an objection about the whole translation, either as record 0 or with a list of the records
it applies to, and keep it. Ask for one objection per fault. Both would also stop the repetition that uses up the
limit of 20.

### 5.6 Mechanical checks for what the review misses (extends LF12-10-A 5.7)

- **Field coverage.** List each field of the sample whose values appear in no event (here: the protocol, the entry
  ids, the session ids, the logon ids). It is cheap to compute from the corpus. Shown to the reviewer, it turns
  "notice what is missing", which the review does unreliably, into "judge whether this loss matters", which it does
  well. Shown to the approver, it replaces a bare "scored 1.0".
- **An outcome check.** Where a record states success or failure, the event must carry `Success`.
- **A share of placeholders.** Show the share of records written as `Unknown` beside the score, and do not report
  1.0 for a draft with placeholders. Never let the exhaustion step write an `Unknown` for a header line to satisfy
  the yield check.
- **Empty required elements.** The conformance check should refuse an empty `System/Name`, `Environment` or
  `Device`.
- **List every check that ran.** No `findings.json` in either run lists the times, literals or fidelity checks,
  even under Strict where they are gates, so a person cannot tell whether they ran.

### 5.7 Already in LF12-10-A's report, and confirmed again

- **The yield check (LF12-10-A 5.2):** three Strict parks again, for the same reasons. Until the record boundary is
  settled for XML and JSON pipelines, and a header is not counted as a record, the yield check should not be a gate.
- **The chain for JSON (LF12-10-A 5.3):** two more sessions lost. One structural rule in the chain check (one
  parser at most, and first) and one JSON example in the question would fix it. RECORDS_JSONL under Standard shows
  that a chain that runs is not necessarily the right one: when every line of the sample is JSON and the chain has
  no JSON parser, warn.
- **System name and environment (LF12-10-A 5.6):** wrong or empty in most drafts again.
- **Joining lines of one audit event (LF12-10-A 5.8):** six AUDITD parsers out of six, across both runs, write one
  record per line. It is the one change that would move AUDITD from poor.

### 5.8 Measure variation before comparing (new)

Six of the 27 grades that can be compared moved between two runs, all downwards, and three more sessions
changed between drafting and parking, with nothing relevant changed. Before the next comparison of
presets or prompts, run each session three times and compare the spread, or fix what can be fixed (the sample, and
the model's temperature if the provider allows it). The times paragraph could be judged from one run only because
its effect was total: frequent false objections became none.

### 5.9 Operations (new)

- Start each waiting session as soon as a place is free, rather than waiting for the whole batch to finish
  (`DeferredWorker.advance()`, section 2.3).
- Raise the default spend ceiling, or say in the run instructions that a full scenario run needs about 14 million
  tokens within the hour.

## 6. Evidence

Fable's four reviews of LF12-10-B, in full:

- [Apache and audit logs](2026-12-10-B-learning-report-review-A-apache-auditd.md): APACHE_ACCESS, AUDITD and
  AUDITD_AUSEARCH.
- [Firewall, syslog and Windows logs](2026-12-10-B-learning-report-review-B-netfilter-syslog-windows.md):
  NETFILTER, SYSLOG and WINDOWS_SECURITY.
- [CSV, fixed-width and JSON lines](2026-12-10-B-learning-report-review-C-csv-fixed-jsonl.md): CSV_MIXED,
  CSV_MULTILINE, FIXED_WIDTH and RECORDS_JSONL.
- [Nested XML and JSON](2026-12-10-B-learning-report-review-D-nested-json.md): NESTED_AUDIT, NESTED_ENTRIES and
  RECORDS_JSON.

Every session is in the database on the development instance: `learning_flow_attempt` rows whose `feed_name`
begins `LF12-10-B`, with their turns in `learning_flow_turn`. The review pack Fable read was built from those rows
in the same way as for LF12-10-A (see section 6 of that report), from the re-dated samples.
