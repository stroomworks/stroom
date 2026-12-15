# Learning Flow runs LF12-11-A, B and C: the same run three times, after the run-fixes plan

11 December 2026

## In brief

We ran the thirteen test logs through the Learning Flow three times over (runs A, B and C), each time under the
three check presets: Lenient, Standard and Strict. That is 117 sessions, all learned as XSLT by Claude Haiku. The
code was the commit that made the changes in `2026-12-11-learning-flow-run-fixes-plan.md` (built-ins version 27):

- a session keeps its best candidate;
- a revision after a review is an edit;
- there is a new Gaps check;
- a step stops after three alike shortfalls.

Fable then graded every one of the 98 drafts against its sample, and read why each of the other 19 sessions did
not draft.

The main findings are these.

- **Translation quality has not improved since LF12-10-B.**
  - Each run gave about 5 good drafts, 15 acceptable, 13 poor and 6 parked. LF12-10-B gave 3, 18, 11 and 7.
  - The runs are cheaper and quicker: 10 million tokens in 10 to 17 minutes, against 13.8 million in 44.
  - But they do not translate better.
- **Run-to-run variation is as large as the differences we are trying to measure.**
  - Only 17 of the 39 feed-and-preset pairs got the same grade in all three runs.
  - The same preset gave a good, an acceptable and a poor draft of the same log on different runs (RECORDS_JSON
    Lenient, FIXED_WIDTH Lenient).
  - **A single run cannot show whether a change helped.**
- **The score does not tell good drafts from bad.**
  - Drafts that scored 1.0 range from good to poor in almost every log.
  - A draft that scored 0.98 can be better than one that scored 1.0.
  - An approver who trusts "scored 1.0" will approve poor work.
- **The most common serious fault is a failure written as a success.**
  - Where a record says something failed, the event should say `Success` false.
  - At least 16 of the 98 drafts put the failure only in a description, or write no outcome at all, so by the
    schema's default it reads as a success. In Apache access logs it is seven drafts of nine.
  - The new Gaps check was built to catch this. It caught it in fixed-width logs and nowhere else.
- **16 of the 19 sessions that did not draft were stopped by the flow, not by the model.** They are listed
  under "Most parks are the flow's fault" below. Fixing those four causes would let about one session in seven
  draft that does not now.
- **Keeping the best candidate turned parks into drafts, but none of those 11 drafts is worth approving.**
  - The decision line explains them accurately.
  - But each is a first-round answer from the exhaustion step, mostly placeholders or without outcomes.
- **Stopping after three alike scores cut wasted tokens on the loops it was meant for.** NESTED_ENTRIES and
  RECORDS_JSON Strict cost less than half what they did. It also cut short sessions that would have passed: SYSLOG,
  AUDITD_AUSEARCH and NESTED_AUDIT. It treats three conformance scores of 0 as "stuck", when each was a different
  answer with a different fault.
- **Times are right.** Every event's year and UTC time in all 98 drafts matches its record.

Section 6 sets out the changes, most valuable first.

## 1. How the runs were set up

- **Samples:** the thirteen re-dated samples of LF12-10-B, byte for byte.
- **Pipelines and filters:** a fresh feed per log and run, one pipeline per preset, and one processor filter
  each, as before.
- **Model:** Claude Haiku for learning and for the review.
- **Instance:** the development instance with built-ins version 27, 15 deferred places, and a spend ceiling of
  30 million tokens an hour.
- **Runs:** each began when the last had finished.

| Run | Uploaded | Finished | Tokens | Drafted (Lenient / Standard / Strict) | Not drafted |
|---|---|---|---|---|---|
| LF12-11-A | 09:17 | 09:29 | 10.7M | 12 / 13 / 8 | 6 (1 abandoned) |
| LF12-11-B | 09:43 | 09:53 | 9.7M | 12 / 13 / 9 | 5 |
| LF12-11-C | 10:17 | 10:34 | 10.0M | 12 / 12 / 7 | 8 (1 abandoned) |
| LF12-10-B (before) | | 44 min | 13.8M | 12 / 12 / 8 | 7 |

All times are UTC.

## 2. How good are the translations?

Fable graded every draft against what a careful Stroom content developer would write. It used the standard of
section 1 of `2026-12-08-learning-flow-transformation-quality.md`, as for LF12-10-A and B:
- **good** means a developer would change little;
- **acceptable** means the meaning is right but some information is lost to free text, or a minor field is wrong;
- **poor** means records are lost or an analyst would be misled.

Each cell gives runs A · B · C, with LF12-10-B's grade in brackets.

| Log | Lenient | Standard | Strict |
|---|---|---|---|
| APACHE_ACCESS | poor · poor · poor (poor) | acceptable · poor · poor (poor) | poor · poor · acceptable (poor) |
| AUDITD | poor · poor · poor (poor) | poor · poor · poor (poor) | parked · poor · parked (poor) |
| AUDITD_AUSEARCH | poor · poor · poor (poor) | poor · acceptable · poor (parked) | parked · acceptable · poor (acceptable) |
| CSV_MIXED | good · good · acceptable (good) | acceptable · good · good (good) | abandoned · parked · abandoned (parked) |
| CSV_MULTILINE | good · good · good (acceptable) | good · good · acceptable (acceptable) | acceptable · good · acceptable (good) |
| FIXED_WIDTH | good · poor · poor (acceptable) | acceptable · poor · acceptable (acceptable) | acceptable · acceptable · poor (poor) |
| NESTED_AUDIT | acceptable × 3 (acceptable) | acceptable × 3 (acceptable) | acceptable · acceptable · parked (acceptable) |
| NESTED_ENTRIES | acceptable × 3 (acceptable) | acceptable · good · acceptable (acceptable) | parked × 3 (parked) |
| NETFILTER | poor × 3 (poor) | poor × 3 (poor) | acceptable · acceptable · poor (parked) |
| RECORDS_JSON | good · acceptable · poor (acceptable) | poor · good · acceptable (acceptable) | parked × 3 (parked) |
| RECORDS_JSONL | parked × 3 (parked) | acceptable · poor · parked (acceptable) | acceptable · parked · parked (parked) |
| SYSLOG | acceptable · poor · poor (acceptable) | acceptable × 3 (acceptable) | good · acceptable · poor (acceptable) |
| WINDOWS_SECURITY | acceptable · poor · acceptable (acceptable) | acceptable × 3 (poor) | acceptable × 3 (acceptable) |

| Preset, over three runs | Good | Acceptable | Poor | Not drafted |
|---|---|---|---|---|
| Lenient | 7 | 11 | 18 | 3 |
| Standard | 6 | 19 | 13 | 1 |
| Strict | 2 | 15 | 7 | 15 |
| **All three, per run on average** | **5** | **15** | **12.7** | **6.3** |
| LF12-10-B, one run | 3 | 18 | 11 | 7 |

### What the grades show

**Standard gives the most usable drafts.** It drafted 38 of 39 sessions, and 25 of them are acceptable or good.
Lenient drafts as many, but half its drafts are poor, because nothing reads its work but the gates. Strict has the
fewest poor drafts, but parks or abandons 15 of 39. Most of those parks are the flow's fault (section 3).

**Which logs come out well has not changed.**
- **Good or acceptable in most sessions:** CSV, fixed-width, nested XML, JSON and Windows logs.
- **Poor in almost every session:** Apache access logs, the two Linux audit logs and firewall logs.
- **AUDITD:** poor in all seven drafts, because every parser splits the log one line to a record. So one audit
  event of several lines becomes several events, and no stylesheet can join them again.

**Some logs improved and one got worse.**
- **Improved:**
  - CSV_MULTILINE: seven of nine drafts now clean the CSV quoting out of comments.
  - WINDOWS_SECURITY Standard: acceptable three times, against poor before.
  - NETFILTER Strict: drafts acceptable twice in three, where before it ran out of time.
- **Worse:**
  - SYSLOG: from acceptable in all three presets to four poor drafts in nine.
  - The cause is the flow: five SYSLOG drafts now come from the exhaustion step, two of them entirely placeholders,
    because the three-alike stop ended the transform step early (section 4).

**The variation is large, and it is not by preset.** Within one preset, the same log gave:
- good, acceptable and poor (RECORDS_JSON Lenient);
- poor, good and acceptable (RECORDS_JSON Standard);
- good, poor and poor (FIXED_WIDTH Lenient).

The nine NETFILTER drafts are nine different designs. Where grades agree across runs, the translations behind them
still differ: across the eight NESTED_AUDIT drafts, `Environment` is empty in three, `version 2` in three and the
feed name in two. Only the flow's own faults repeat exactly, such as the yield park and the invalid chain. **Any
change should be judged on at least three runs**, as part U of the test protocol now says.

**The score does not rank quality.**
- Five NETFILTER drafts scored 1.0; four are poor.
- Five AUDITD_AUSEARCH drafts scored 0.9999 or more: three poor, two acceptable.
- All nine FIXED_WIDTH drafts scored 1.0; four write denied logons as successes.
- APACHE_ACCESS A Strict at 0.98 is a better stylesheet than C Lenient at 1.0.

The score measures placeholders and gates passed. It says nothing about whether the right thing was written.

## 3. Why sessions did not draft

### Most parks are the flow's fault

Of the 19 sessions that did not draft, 16 were stopped by the flow rather than by the model. Several refused good or
acceptable work.

| Cause | Sessions | What happens |
|---|---|---|
| **Yield gate with no record boundary** | NESTED_ENTRIES Strict × 3, RECORDS_JSON Strict × 3 | With no Data Splitter, no boundary is settled, so the yield check counts the root's children as the records: 1 for NESTED_ENTRIES, 1 for RECORDS_JSON. Against 3 and 10 events, it scores 0.33 and 0.1 on every answer. All six refused stylesheets wrote the right number of events; three were acceptable and one good. Same as LF12-10-B. |
| **Chain that cannot run** | RECORDS_JSONL × 6 (Lenient × 3, Standard C, Strict B and C) | The model chose `DSParser -> JSONParser -> XSLTFilter` (details below). |
| **Coverage and yield gates contradict each other** | CSV_MIXED Strict × 3 | See below. |
| **Literals gate refused the epoch** | AUDITD Strict A | Two schema-valid answers were refused for holding `1970-01-01T00:00:00Z`, which is needed to convert a Unix time. Run B drafted only because the model disguised the constant as `substring('19700101', 1, 4)`. |

**Why RECORDS_JSONL's chain cannot run:**
- `ChainReply` checks only that each element name is allowed, so the chain passes.
- The parser step puts each whole line in one field.
- `JSONParser` is then handed the Data Splitter's XML, and stops at `<`.
- That failure goes to the exhaustion step, where it fails again.
- The stop report words any exhaustion step as "translate what's left as marked Unknowns", which is why the message
  names a step that never had a record to translate.
- The three sessions that drafted chose `DSParser -> XSLTFilter` and read the JSON with whole-line regular
  expressions. These work on the sample but break on a line with different spacing or an extra key (inferred).
- In fifteen attempts across five runs, the model has never chosen `JSONParser -> XSLTFilter`.

**Why CSV_MIXED Strict can't pass:**
- **A and C:** the correct parser, which reads the header line as field names, scores 0.92 on Coverage against
  Strict's 0.95, because the header's characters count as unread. The same parser passes under Lenient and Standard.
- **B:** the model made the header a record to reach full coverage, and declared it `Skipped` with a true reason.
  The yield gate then counted it as missing (5 of 6, against 0.9). Its last refused stylesheet was good.
- No correct answer can pass both gates on a stream this small.

### The other three

- **AUDITD Strict C** parked after five answers that failed the schema, none of them usable. This park was
  reasonable.
- **AUDITD_AUSEARCH Strict A** alternated between conformance 0.58 and 0.84 on one mistake: `Process` written with
  `Description` instead of `Type` and `Command`. Its design was better than any Lenient draft of that log. Feedback
  that named the element's required children would probably have passed it.
- **NESTED_AUDIT Strict C** was stopped by the three-alike rule after three conformance zeros (section 4).
  - Its exhaustion step then ran out of answers.
  - Its last answer failed only on two element names: `Path` and `Size` belong under `File`, not `Document`.
  - With those two names changed, it would probably have been the best NESTED_AUDIT translation of the nine.

## 4. What the changes did

### Keeping the best candidate (5.2)

Eleven drafts are fallbacks: four APACHE_ACCESS, four of the audit logs and three NETFILTER. Each would have parked
before.

- **The decision line is accurate for them.** It says the session could not finish and that this is its best
  candidate, and names the gate it fails. Their attached review objections are mostly true.
- **None is worth approving.** Each is a first-round answer from the exhaustion step, and in every one the later
  round's answers all failed. Most are placeholders or lack outcomes:
  - NETFILTER A Standard writes 28 of 30 records as bare `Unknown`s.
  - Two APACHE_ACCESS fallbacks would hold up the stream on the first `DELETE`.
  - AUDITD_AUSEARCH A Standard chose its round 1 candidate, which the review had failed with eight blocking
    objections, over the round 2 revision.
- **Some score low for a reason unrelated to translation quality.** NETFILTER Standard in A and B failed
  Completeness only because it marked two records with prefixes the sample did not hold as `Unexpected`, which is
  what it should do. C's draft scored 1.0 by ignoring the prefix, so it can never write `Unexpected`, and it
  writes eight of nine dropped packets as connections.
  - The decision line does not explain this.
  - "Completeness (0.0 of 1.0)" describes 28 of 30 records accounted for.

So keeping the best candidate removed parks without adding translations a person would accept. What it does add is
a clear account of what failed, which the approver did not have before.

### A revision after review is an edit (5.3)

- **Where the revision produced a stylesheet that passed the schema, the grade rose.**
  - The only two APACHE_ACCESS drafts above poor are the two where a reviewed stylesheet was revised
    successfully.
  - RECORDS_JSONL Standard A restored its dropped session id.
  - AUDITD_AUSEARCH Standard B fixed all four faults its review named.
- **Mostly the revision did not get that far.** Six of seven revision rounds in the audit logs opened with two
  answers that scored 0 on conformance. In four APACHE_ACCESS sessions the revision round ended with no candidate.

### The Gaps check (5.6)

Gaps says some true and useful things:
- "10 records failed, but no event says Success is false" fired on exactly the four poor FIXED_WIDTH drafts and on
  no others.
- It accurately counts marked `Unknown`s ("20 of 20 records").
- It reports dropped session ids and durations that nothing mechanical reported before.
- Its "Device is empty" points at the real fault in four NESTED_ENTRIES drafts.

But it misses most of what it was built for, and some of what it says is false:

- **Outcomes.** It saw none of the failures written as successes in the Apache, syslog, audit or JSON logs. It
  does not read an HTTP status of 400 or more, `Failed password`, `no`, or `failed'` with a stray quote, as a
  failure. One `Success` false anywhere in the stream satisfies it. Where the record's field is called `outcome`
  or `result`, it says "the field appears in no event" even when the event has `Success` true or false, because it
  looks for the value's word in the output.
- **Records with no boundary.** With no boundary the whole document is one record, and only the first value of
  each field is kept. So it gives counts such as "3 of 1 records".
- **Lost fields it cannot see:**
  - values shorter than three characters, such as entry ids `a1` and `e1`;
  - values found by chance inside other text: `ops` inside a file path;
  - values inside a `key=value` string or a Windows `EventData` item.
- **Its list of lost fields is ordered by frequency and cut at eight.** So `TOS` and `PREC` are shown, while
  `GATEWAY`, `proctitle` and the file name are hidden behind "N more".
- **"Environment is empty: give it a value" invites invention.** The drafts it passes on `Environment` are the
  ones that wrote `Raw Events`, `UTC`, `Production`, `version 2` or the feed name.

### Stopping after three alike shortfalls (Conversation.MOST_ALIKE)

**It did what it was meant to on real loops.** NESTED_ENTRIES Strict cost 90,000 tokens a session, against
222,000 in LF12-10-B. RECORDS_JSON Strict cost 150,000, against 357,000. CSV_MIXED Strict cost 22,000 to 141,000,
against 863,000.

**But it treats three scores of 0 on conformance as being stuck, and they are not.**
- A conformance score of 0 means no event is valid yet. NESTED_AUDIT C's three zeros came with 8, 7 and 11 schema
  errors, so each answer was different.
- Across the audit logs, after two identical failures, the third answer passed six times and failed the same
  way seven times.
- The rule ended the transform step early in:
  - five SYSLOG sessions, which went on to the exhaustion step (inferred from their turns). SYSLOG B Strict's
    third answer already scored 0.75 and it passed on its fifth.
  - AUDITD_AUSEARCH C Standard and Strict, whose exhaustion steps then wrote `ADD_USER`, `ADD_GROUP` and
    `ANOM_ABEND` as placeholders, where run B's third answer translated them.
  - NESTED_AUDIT C Strict, which then parked.
- In LF12-10-B, NESTED_AUDIT Standard went 0, 0, 0, 0.57 and passed on the fifth answer. The rule would have stopped
  it after the third.

**Every first answer fails the schema.** The first transform answer fell short on conformance in 23 of 24 CSV and
fixed-width sessions, all 18 Apache and syslog sessions and 14 of 15 nested-XML sessions. That is why three zeros in
a row are common, and why the rule fires so often.

## 5. What the person approving reads

**The decision line.**
- **Fallbacks:** it explains them accurately.
- **Failed review under Standard:** for an ordinary Standard draft it says only "Awaiting review, scored 1.0",
  even when the advisory review failed it, as in NETFILTER C Standard (failed twice) and FIXED_WIDTH B Standard.
  Strict's line ("the reviewing model still objected after 3 reviews; read its objections") is the model to
  follow.
- **Other scores below 1:** non-fallback drafts scoring below 1 (0.97, 0.92, 0.85, 0.8) carry no reason.
- **Placeholders:** the line never says how much of a draft is placeholders. "Scored 0.8" can mean all 20 SYSLOG
  records are `Unknown`, and "scored 0.75" that every logout in RECORDS_JSON is.

**The model review is right about its verdicts and wrong about a few of its fixes.** Across the six reviews, Fable
found almost no false blocking objections and no false objections about the year. Every fail verdict it checked was
right. Its pass verdicts were less reliable: it passed drafts with CSV quoting left in comments, an invented
`Production`, and one draft whose only outcome was "Failure" in a description, which it had failed as blocking in
another session. Its advice that would do harm:
- **"Use `Skipped` instead of `Unexpected`"**, twice, prompted by the Completeness finding's wording. For APACHE
  this would silently drop every `DELETE`.
- **"Leave `Process/Type` out"**, in three Windows reviews. The schema requires it.
- **"`Success` is an attribute (`Success="false"`)".** It is an element. After that wording, the next revision
  failed the schema, and in four of five rounds the answer that then passed had no `Success` at all (inferred).
- **A blocking objection to the feed name as `System/Name`** led FIXED_WIDTH B Strict to leave it empty.
- **Telling the approver the findings' counts are wrong** when they count the whole stream and the reviewer saw
  only the sample (seven sessions).

The review is also inconsistent: `version 2` in `Environment` is an objection in one NESTED_AUDIT session and "not
a fault" in another.

## 6. Changes

Most valuable first. Each names the evidence in the reviews.

### 6.1 Make a stated failure a failure (gate)

> **Built 14 December 2026 (d10448f3df), run as LF12-14-A.** A new check, `OUTCOMES`, *Failures are
> written as failures* (`OutcomesScorer`), is a gate in every preset at 1.0. It reads which records state a failure
> from the records (`StatedFailures`): a result field (`res`, `result`, `outcome`, `success`, ...) holding a failure
> word, `no` or `false`, with quotes stripped; a status field of 400 to 599; or any field beginning `Failed`,
> `Denied`, ... or saying `authentication failure`, `Failed password`, `Audit Failure` and the like. Each such
> record is run again on its own and its events must say `Success` false, so one failure elsewhere no longer
> satisfies it. Gaps' outcome rule is gone; in its place Gaps says where a result field holds several values and
> no event says `Success` at all, and no longer reports a result field as lost where the events carry `Success`.
> The transform prompt (XSLT and mapping guidance) and the review prompt say that a description is not an outcome
> and that `Success` is an element. Built-ins version 29. **Not done:** the inference of a failure from a field
> whose values merely vary is advice in Gaps, not part of the gate, because it would refuse correct translations
> of fields that are not outcomes.
>
> **Run LF12-14-A:** no drafted record that says it failed is written as a success (0 of 209, against 25, 99 and 99
> in LF12-11-A, B and C). The prompt did it, not the gate: no turn fell short of `OUTCOMES`.

The commonest serious fault, in at least 16 of the 98 drafts.

- **Prompts.** Say in the transform prompt and the review prompt that a description is not an outcome. `Success`
  is an element, and must be false where the record says the thing failed.
- **Find failures in the record, not by fixed words.** Treat a record field whose values vary while no event has
  `Success` as a finding; for example, 15 HTTP statuses across 35 records. Do this per record, not over the stream.
- **Fix Gaps' failure matching:**
  - strip quotes before matching;
  - add `no`, HTTP statuses of 400 or more, and `Failed`;
  - stop one `Success` false anywhere from satisfying it.
- **Make the finding a gate in every preset and feed it back to the model.** In FIXED_WIDTH its true finding
  matched the four poor drafts exactly.

Evidence: reviews 1 (APACHE_ACCESS, SYSLOG), 2 (AUDITD_AUSEARCH), 4 (FIXED_WIDTH) and 6 (RECORDS_JSON,
RECORDS_JSONL).

### 6.2 Stop parking good work (flow faults)

Sixteen of the nineteen sessions that did not draft.

- **Ask for a record boundary when there is no Data Splitter.** Without one, yield counts the root's children as
  records. `Conversation.splitJson` exists but these flows did not ask it. Six parks.
- **Make the chain question structural.** Allow at most one parser, and only first; say what to use for JSON lines.
  Send a run-only failure back to the chain question rather than on to the exhaustion step. Report truthfully
  which step failed (`StopReports.doing`). Six parks.
> **Built 14 December 2026, the first two items (6649a44506), run as LF12-14-B.** (1) Where the
> chain reads XML or JSON and the flow has no split step for that kind of input, the split question is asked
> straight after the chain (`Conversation.splitAfter`); a stop there is reported as the split's. (2) The chain
> question refuses a chain with a parser anywhere but first (`ChainReply.misplacedParser`), and its prompt says
> JSON, one document or one object per line, is read by JSONParser alone. An element the model does not configure
> that fails on its input, or a JSON parser that cannot read the sample, sends the run back to the chain question
> once, told why, rather than on to the exhaustion step; a chain already tried is refused, and a second that fails
> stops with "Couldn't run the chain …: JSONParser failed on its input." (`StopReports.unrunnable`). A step's own
> rule for `run-failed` is still followed; its rule for when it is spent is not, for this. Built-ins version 30.
> The last two items (coverage of a header, yield of a skip, and the epoch) are not done. Run LF12-14-B drafted
> all four sessions these items aimed at, each writing one event per record; see the work-in-progress note.
>
> **Run LF12-14-B:** the four sessions these items aimed at all drafted, and every JSON and XML draft writes one
> event per record. No chain was refused, so the path back to the chain question was not exercised.

- **Coverage should count a header read as field names as read, and yield should count a declared `Skipped` record
  as accounted for.** Three parks.
- **Exempt the epoch origin from the literals check**, or judge literals from the output rather than the
  stylesheet. One park, and one draft that hid the constant.

> **Built 14 December 2026, the last two items (a1d9090106), run as LF12-14-C.** (3) Coverage counts as
> read a line no record took whose every field is the name of a field the records wrote: a header read into a
> variable that names the fields (`InputCoverage.namesRead`). A header that names only some is still unread.
> Yield counts a declared skip as a record accounted for, up to one record in ten and always one
> (`YieldScorer.accounted`): a header or trailer, not a share of the stream, so a translation cannot skip what it
> finds hard and pass. (4) The literals check lets `1970-01-01`, with or without a midnight time and a zero
> offset, through (`LiteralsScorer.EPOCH`); any other date is still reported. No prompt text changed, so the
> built-ins version stays 30.
> Run LF12-14-C drafted CSV_MIXED in all three presets, Strict with coverage 1.0 on its first parser.
>
> **Run LF12-14-C** (CSV_MIXED only): Strict, abandoned on coverage in LF12-14-A and B, scored coverage 1.0 and
> drafted. No translation declared a skip and the sample has no epoch times, so the yield and literals changes rest
> on their unit tests.

Evidence: reviews 2, 4, 5 and 6.

### 6.3 Compare failure messages, not scores, in the three-alike stop (corrects the run-fixes plan)

- **Count answers as alike only when their shortfall messages match as well as their outcome and score.**
- **Do not count a conformance score of 0 as alike.**

Real loops still stop: their messages repeat word for word, at yield scores of 0.33 and 0.1. SYSLOG,
AUDITD_AUSEARCH C and NESTED_AUDIT C would no longer be cut short.

> **Built 14 December 2026 (f2ca434a8a), run as LF12-14-D.** `Conversation.fellShortAlike` now also
> asks that the messages the model was told match word for word, and never counts a conformance score of 0. In
> run LF12-14-B eight sessions were cut short after three conformance zeros and drafted from the exhaustion step
> (SYSLOG Lenient and Standard, FIXED_WIDTH Strict, NESTED_AUDIT Standard, NESTED_ENTRIES Lenient, NETFILTER
> Lenient and Standard, APACHE_ACCESS Lenient); they would now ask up to the step's limit.
>
> **Run LF12-14-D:** 39 of 39 drafted for 10.0M tokens; drafts whose last candidate came from the exhaustion step
> fell from 13 to 7, and records written as marked Unknowns from 186 to 85.

Evidence: reviews 1, 2 and 5.

### 6.4 Help the first answer pass the schema

The first transform answer failed conformance in nearly every session, at a cost of two or three wasted turns.

- **Give a valid skeleton event in the transform prompt.**
- **On a conformance shortfall, give the failing element's allowed children from the schema.** For example,
  "`Process` needs `Type`" and "`File` has `Path` and `Size`". The parked AUDITD_AUSEARCH A Strict and NESTED_AUDIT
  C Strict each failed on one such mistake.
- **Give the reviewer the same information**, so it stops advising the removal of required elements.

> **Built 14 December 2026 (42bc6ecab3), run as LF12-14-E.** A replay of run LF12-14-D's first
> stylesheets found why the schema's hints did not help: the scorer kept only each record's first error. SYSLOG
> and APACHE_ACCESS wrote their events in no namespace, one error a record that leaves the rest unchecked; with
> the namespace right, each record had four to six faults (System without Environment, Client where Generator
> goes, IPAddress with elements of its own, Description out of place), and the model was shown one a turn.
> (1) The stylesheet prompt for event-logging now ends its structure passage with an example event
> (`Templates.EVENT_SKELETON`): the namespace declared on the stylesheet, each element in the schema's order,
> a failure written as `<Success>false</Success>`; it validates in 3.0.0 and 4.1.0 (`TestEventSkeleton`).
> (2) The conformance feedback gives every fault of every record, each once with the records it is in, those in
> most records first, up to eight, after a line saying how many records fail with how many faults; an element
> given children where it holds a value is said to hold a value only. (3) The review prompt says the events
> already validate, so the reviewer objects to what an element holds, not to its place, and never asks for a
> required element to go. Built-ins version 31.
>
> **Run LF12-14-E:** 39 of 39 drafted for 6.7M tokens against D's 10.0M; 18 sessions had a passing transform by
> their second try, against 6 in D, and no draft ended on the exhaustion step.

Evidence: reviews 2, 3, 4 and 5.

### 6.5 Tell the approver what they are looking at

- **Put a failed advisory review in the decision line.** Use Strict's wording.
- **Give the share of records written as placeholders.**
- **Give the reason for any score below 1.**
- **Report records marked `Unexpected` apart from records that produced nothing**, so a draft that rightly flags
  new kinds of record is not shown as incomplete.
- **Consider marking a fallback that is mostly placeholders as not worth approving**, rather than presenting it
  with a score.

> **Built 15 December 2026, run as LF12-15-B.** Every draft's line is now worded by
> `ForTheApprover` from how the draft was judged over its stream, so "Awaiting review, scored 1.0" is followed by
> what the person approving it should know first, in this order: that it is **not worth approving as it stands**
> where half its records or more are placeholders; **how many records are placeholders** (from the Gaps score,
> e.g. "28 of 30 records are placeholders, written as marked Unknowns rather than translated"); that **the
> reviewing model objected**, as advice too, unless the session's reason says so already; where completeness
> falls short, **records marked `Unexpected`, counted apart from records that made nothing**; **each check it
> falls short on**, by name and score, cut rather than rounded ("Extraction quality (0.44)"), leaving out those
> the line has explained and any gate the session's reason already names; then the session's own reason, such
> as a fallback's.
> Like the rest of the line it gives counts and the checks' names, never the stream's text. A draft that passed
> everything still reads "Awaiting review, scored 1.0". The Completeness finding said marked records "are in the
> sample, so the translation must describe them", untrue of records beyond the sample when a draft is judged over
> the whole stream; it now says they are "of kinds the translation was not learned for. A record of a kind the
> sample holds must be described, not marked; one of a kind the sample did not hold is rightly marked, for the
> translation to be learned again with it." The model, judged on the sample, is still told to describe them.
>
> **Run LF12-15-B** (09:50–10:05 UTC, set up as LF12-15-A) drafted 39 of 39 for 8.0M tokens. 30 lines read only
> "scored 1.0", and none of those drafts has a check not met. The other nine name every check their draft did
> not meet: the review's objection under Standard (APACHE_ACCESS, AUDITD_AUSEARCH, NETFILTER), NETFILTER
> Lenient "not worth approving as it stands: 17 of 30 records are placeholders", matching Gaps, and the reason
> for each score below 1. Two faults, fixed since: AUDITD_AUSEARCH Lenient's line said "6 records are marked
> Unexpected" where its stylesheet writes an event per line of a block and a marker for each line of a kind it
> does not know, so every record was accounted for and the six markers are lines; the count is now made only
> where completeness falls short. And SYSLOG Standard read "scored 1.0: it scores below 1 on No data written
> into the translation (0)", a check that judged only the sample and does not count towards the score; the line
> now says "it falls short on".

Evidence: reviews 1, 2 and 3.

### 6.6 Make Gaps see what is lost, and stop it inviting invention

- **Look for short values**, and match a value only as a whole value, not as part of other text.
- **Read inside `Data` items and `key=value` strings.**
- **List lost fields by what matters, not by frequency.**
- **Fix the counts where no boundary is settled.**
- **Change "give it a value" to say what to write in `Environment`,** or to leave it out where nothing is known.

Evidence: reviews 3, 5 and 6.

> **Items 4 and 5 built 15 December 2026, run as LF12-15-C.** Item 3 built the same day, in a safe form, and
> compared offline (below). Items 1 and 2 are still to do.
>
> - **Counts with no boundary (item 4).** Where no boundary is settled and the whole document is read as one
>   record, Gaps now counts events, not records: "1 of 3 events are written as marked Unknowns", and a lost field
>   is said without "(1 of 1 records hold it)". Each field's values are all read, not only the first, so a
>   `failure` among many `success` values is seen. Run LF12-15-B's RECORDS_JSON and NESTED feeds all settled a
>   boundary (12 records for 12 events), so no current sample shows the fault; it remains possible for a
>   document that fits in the sample with no Data Splitter. The outcomes check, which reads only the first value
>   too, is not changed.
> - **Environment (item 5).** Gaps no longer says "System/Environment is empty: give it a value". No record states
>   an environment; a stream may, in its `Environment` header, which `stroom:meta('Environment')` reads. So Gaps
>   now says where an event's environment is one neither the stream nor any record states ("…which neither the
>   stream nor a record states. Read it with stroom:meta('Environment'), which is empty for this stream, and leave
>   it empty where the stream names none: never the feed name, a version or a guess"), and says an empty one only
>   where the stream does name an environment. That catches the feed names and `version 2` that LF12-11's drafts
>   wrote, which Gaps passed. The stylesheet rules, the event-logging guidance and the mapping example (which
>   wrote `'Production'`) now say the same, so the built-in template version is now 32.
>
> **Run LF12-15-C** (11:15–11:40 UTC, set up as LF12-15-A) drafted 39 of 39 for 7.3M tokens. Every one of the 39
> stylesheets reads `Environment` with `stroom:meta('Environment')`, six through a variable, and as these streams
> carry no Environment header, every event leaves it empty. In LF12-15-B, the run before, 22 of 39 drafts wrote
> something there: the feed name in nine, the folder name `LF12-15-B` in one, `version 2`, `Raw Events`, `Security`,
> `Firewall`, `DocVault`, and `TSO`, `BATCH` and `CICS` (a column of the record). Gaps had no Environment finding
> to make, which is right. No Gaps count was made against a whole document read as one record. The lines fixed
> after LF12-15-B now read as meant: AUDITD_AUSEARCH Lenient "it falls short on Input coverage (0.999)", with no
> false Unexpected count.
>
> **Item 3, built 15 December 2026.** Ranking lost fields by importance would need a list of names that matter,
> which would be arbitrary and feed by feed. Instead the first eight are still listed with their counts, and the
> rest are named on one line rather than only counted: "Also in no event: MTU, TYPE, PHYSIN, PHYSOUT, HOPLIMIT,
> GATEWAY, MARK." (up to 40 names). Nothing is hidden and nothing is judged.
>
> **Compared offline** over the 117 drafts of LF12-15-A, B and C, by a harness that rebuilds each draft's records
> and events from its regression corpus and runs the committed and the changed Gaps over them with plain `java`.
> The corpus holds the records the draft was learned for, which can be fewer than the sample's (APACHE_ACCESS: 28
> of 35). The harness matches the run: of LF12-15-C's 39 drafts, 19 give exactly the findings the run recorded, 18
> differ only in counts, and 2 in which rare fields are listed, where the corpus lacks the few records that hold
> them. (A first version of this note said the harness read the whole stream. It did not: reading the corpus
> stream back repeated some records, which inflated its counts; it now counts each record once.) Item 3 changed
> 21 of the 117 drafts, each only by naming what it had counted, and moved no score or other finding. What it shows: the NETFILTER drafts lose `GATEWAY`
> and `MARK`, and AUDITD drafts lose `exe`, `comm` and the file `name`, which were hidden before.

### 6.7 Already known, and confirmed again

- **AUDITD needs its lines joined in the parser.** No stylesheet can join them. The reviewer now blocks on the
  split correctly, but the objection goes to a step that cannot act on it.

  > **Built 15 December 2026 (dcc07875fc), run as LF12-15-A.** Run LF12-14-E showed it again: the
  > review of AUDITD Standard and Strict blocked on "grouping" (one execve's SYSCALL, EXECVE and CWD lines
  > written as three events), the next rounds went to the stylesheet, and the stylesheet could only declare
  > the CWD lines skipped (Standard, 47 events from 51 records) or try to skip its way to one event a command,
  > which Strict's yield gate refused at 0.53. `SeparatorRecords` cannot see this boundary: raw auditd has no
  > `----` line, only a serial shared by an event's lines. AUDITD_AUSEARCH is different: every preset split on
  > `----` and kept each block whole, and Lenient's 69 events from 51 records are its stylesheet writing one
  > event per line of a block, which no check reads in Lenient (yield is off, and there is no review).
  >
  > Now a blocking grouping objection that names two records or more, each of which made one event or none,
  > says the parser cut one thing that happened apart (`ReviewReply.cutApart`), and for raw text the next
  > round starts at the parser (`Revisions.cutApart`), told to make each thing that happened one record and,
  > where its lines follow one another and share a value, how: a `<regex>` with a back-reference to the value.
  > A grouping objection about a record that made several events stays with the stylesheet. Over LF12-14-E's
  > AUDITD sample a Data Splitter of that form makes the 23 lines the 8 records of the 8 serials. It assumes
  > an event's lines are adjacent, as they are in the sample; a busy host can interleave them.
  >
  > **Run LF12-15-A:** AUDITD Standard and Strict went back to the parser after the review's grouping objection, and
  > both new parsers join an event's lines by serial: 15 records of one serial each, one event each, against 47 and
  > 66 events from 51 line records in LF12-14-E. Lenient, with no review, still splits a line to a record.
- **The host that wrote the record is the device, not the client.** Five of six NESTED_ENTRIES drafts get it wrong
  although the prompt already says so. It needs a check.
- **Say exactly what to write in `Environment`.** It is empty, invented or the feed name in most drafts:
  - 18 of 18 in Apache and syslog;
  - 10 of 24 in CSV and fixed-width.
- **A quoted `Z` in a time pattern** recurs in four drafts or refused stylesheets: CSV_MIXED A Lenient and A
  Standard, NESTED_ENTRIES A Standard, and RECORDS_JSON C Strict's refused stylesheet. It is right only while the
  feed's zone is UTC. No check catches it.
- **Cut the sample at a record boundary.** AUDITD_AUSEARCH's lone `PROCTITLE` record at the end of the sample has
  now taught a spurious branch in five runs.

## 7. Evidence

Fable's six reviews of runs A, B and C, in full:

- [Apache and syslog](2026-12-11-learning-report-review-1-apache-syslog.md): APACHE_ACCESS and SYSLOG.
- [Audit logs](2026-12-11-learning-report-review-2-auditd.md): AUDITD and AUDITD_AUSEARCH.
- [Firewall and Windows logs](2026-12-11-learning-report-review-3-netfilter-windows.md): NETFILTER and
  WINDOWS_SECURITY.
- [CSV and fixed-width](2026-12-11-learning-report-review-4-csv-fixed.md): CSV_MIXED, CSV_MULTILINE and FIXED_WIDTH.
- [Nested XML](2026-12-11-learning-report-review-5-nested-xml.md): NESTED_AUDIT and NESTED_ENTRIES.
- [JSON](2026-12-11-learning-report-review-6-json.md): RECORDS_JSON and RECORDS_JSONL.

**What the reviews are based on.** They name files of an evidence pack built in a temporary folder and not kept:
`input.txt`, `corpus.jsonl`, `transform.xsl`, `model-review.json`, `findings.json` and so on, one set for each run,
log and preset.

**What differs from LF12-10-B's pack.** Each `transform.xsl` is the stylesheet that stands in the draft pipeline,
taken from the binding's snapshot (`learning_flow_snapshot.code`). It is not the last answer that passed, because
a fallback may be an earlier round's candidate. `corpus.jsonl` is that draft's output for its sample.

**Rebuilding the pack.** Every session is in the database on the development instance:
- the sessions are `learning_flow_attempt` rows whose `feed_name` begins `LF12-11-A`, `LF12-11-B` or `LF12-11-C`;
- their turns, answers and reviews are in `learning_flow_turn`;
- the findings shown to the approver are in `learning_flow_attempt_findings`;
- the drafted pipelines are in `learning_flow_binding` and `learning_flow_snapshot`;
- the sample outputs are in the corpus streams that `learning_flow_corpus` names.

**What was and was not run.**
- No draft was served.
- Behaviour on records outside each sample is inferred from the stylesheet, and the reviews mark it so.
- Fable checked times and outcomes by script against the records.
- It ran some parser patterns with Python's regular expressions rather than Data Splitter.
