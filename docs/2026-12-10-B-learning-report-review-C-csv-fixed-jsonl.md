# Run LF12-10-B, review C: CSV_MIXED, CSV_MULTILINE, FIXED_WIDTH, RECORDS_JSONL

10 December 2026

## 0. What was reviewed, and how

Twelve learning sessions by Claude Haiku: four feeds, each under the Lenient, Standard and Strict presets.
LF12-10-B is a rerun of LF12-10-A with the samples re-dated (of these feeds only CSV_MIXED changed, from 17 June 2020 to 21 September 2026) and with a new paragraph, "How Stroom handles times", in the model-review prompt (`Template.REVIEW`, built-ins version 26).
The chain, parser and transform prompts are unchanged, so differences from LF12-10-A in what was drafted are differences between two runs of the same questions.

None was served. Each is judged from `corpus.jsonl` and from the logic of `transform.xsl` and `parser.xml` against the whole of `input.txt`.
Where a line of `input.txt` was not in the sample, what the draft would do with it is **inferred** and marked so. Nothing was run by me; remarks about what a parser pattern would do with a line the sample does not hold are also inferred, from reading the pattern.
Line numbers are lines of `input.txt`.
Grades follow section 1 of the LF18N review: **good** (a developer would change little), **acceptable** (meaning right, but information lost to free text, a minor field wrong, or a fragile parser), **poor** (records lost, or an analyst would be misled).

### Grades at a glance

| Feed | Lenient | Standard | Strict |
|---|---|---|---|
| CSV_MIXED | **good** (A: good) | **good** (A: good) | **PARKED** (A: PARKED). The one draft that passed the checks invented an event for the header; the review rightly failed it |
| CSV_MULTILINE | **acceptable** (A: acceptable) | **acceptable** (A: good) | **good** (A: good) |
| FIXED_WIDTH | **acceptable** (A: acceptable) | **acceptable** (A: acceptable) | **poor**, borderline (A: good): denied logons carry no `Success` |
| RECORDS_JSONL | **PARKED** at the chain (A: same) | **acceptable**, at the bottom of the band (A: PARKED) | **PARKED** at the chain (A: same) |

Drafts from the exhaustion step (`admit`): the draft kept for CSV_MIXED Strict is an `admit` answer, and so was the first candidate of FIXED_WIDTH Strict, which the review failed. No draft now awaiting review came from `admit`.

Haiku's review ran in seven sessions and gave eight verdicts. Its three `fail` verdicts were all right and all valuable: each stopped or flagged a real fault that every mechanical check had passed. Its `pass` verdicts were weaker than in LF12-10-A: three faults went past it that it could have seen (a workstation written as a site, an invented `Production`, and denied logons with no `Success`), and it twice called a time pattern correct that quotes the `Z`.


## 1. CSV_MIXED

Seven lines: a header (`dt,who,where,what`, line 1) and six records (lines 2 to 7), `logon` or `logoff` with a user and a place.
The sample was 231 of 274 bytes: lines 1 to 6. Line 7 (`fred,office,logon`) was not shown.

### 1.1 Lenient (session 2791, awaiting review, 57,718 tokens)

**Grade: good.** Not from the exhaustion step.

- Lines 2 to 6 each give one `Authenticate` event, `Logon` or `Logoff`, with the right time (`2026-09-21T08:00:00.000Z` for line 2), the user in both `EventSource/User` and `Authenticate/User`, and the place in `Device/Location/Site`. `TypeId` keeps the raw `logon`/`logoff`. No outcome is claimed, correctly.
- The time pattern ends in `X`, so the `Z` is read as an offset. Right whatever the feed's zone.
- `System/Name` and `Generator` are the feed name (`LF12-10-B-CSV_MIXED-EVENTS` in the corpus). `Environment` is `stroom:meta('Environment')`, empty in every sample event.
- Any other `what` gives an `Unexpected` marker. Line 7 becomes a `Logon` for `fred` at `office` (inferred).
- **Parser.** Header into a variable, names used as field names: idiomatic. A data row must start with a digit and hold four non-empty, comma-free fields; a row with an empty field or a fifth column would match nothing and never reach the stylesheet (inferred).

**findings.json.** The same misleading `COVERAGE` line as in LF12-10-A: "The split consumed 6 of 7 lines ... the rest of the input was discarded ... Lines not consumed: 1". Line 1 is the header and was used as every field's name.

**Compared with A:** the same grade and nearly the same draft. `TypeId` is now the raw value, a small improvement.

### 1.2 Standard (session 2784, awaiting review, 66,759 tokens)

**Grade: good**, with one thing to fix. Not from the exhaustion step.

- The same five correct events as Lenient, with the feed name present in `Name` and `Generator` (in A these were empty because the draft used `stroom:feed-name()`; this draft uses `stroom:meta('Feed')`).
- **`Environment` is `stroom:meta('Type')`**, the stream type. Empty in the sample, wrong once it has a value. In A the same slot held the pipeline name; the model is still guessing.
- The stylesheet has a `Skipped` branch for a record whose `dt` is `dt`. The parser never makes such a record, so the branch is dead. Harmless.
- **Parser.** As Lenient, with the time pinned to `\d{4}-\d{2}-\d{2}T` and a second, output-less pattern holding the literal header text, which is also dead. More fragile than A's Standard parser, which split on commas.
- Line 7: a `Logon` for `fred` (inferred).

**Haiku's review** (verdict `pass`, one non-blocking objection).

- *True:* the objection says one line of 17 characters was not consumed, "likely the 'dt,who,where,what' header", and that the stylesheet's `Skipped` branch for it never runs. Both statements are correct, and the second is sharper than anything in A's review of this session. It is still an objection manufactured by the coverage finding: nothing is wrong.
- *False or trivial:* none. A's false "the feed name is invented" objection did not recur.
- *Missed:* `Environment` from the stream type (A's review caught the pipeline-name version). It says "All five records" without saying that line 7 was not shown.
- *Verdict:* right.
- *Times paragraph:* no visible effect. The summary says "UTC time match each record", which is true.

**findings.json.** The `COVERAGE` line again. And again "1 objection was left out: it named a record or an event that was not shown": the reviewer gave its one objection as record 0, event 0 because it is about the stream, and the filter dropped it. This time the summary happens to repeat the point, so the approver still reads it. The summary is no longer cut mid-sentence here.

**Compared with A:** the same grade; a better review (no false objection) that missed the `Environment` fault A's caught.

### 1.3 Strict (session 2794, PARKED, 862,880 tokens)

**Why it parked.** As in A, on the header line; but it took a longer and more revealing road.

1. Turns 2 to 4: the idiomatic parser (header into a variable) scored coverage 0.924 three times and was refused. Turn 5: Haiku made the header a record as well (four `data name="header"` fields), coverage 1, passed.
2. Turns 6 to 10: five stylesheets, each scoring yield 0.8333, that is five events from six records. Refused.
3. Turns 11 to 13, `admit`: the third answer **passed**. Then five more transform answers, all yield 0.8333 (turns 14 to 18), and five more `admit` answers, two of them yield 0.8333, the last passing (turn 23).
4. Turn 24: Haiku's review **failed** that candidate.
5. Turns 25 to 29: five more yield 0.8333. Turns 30 to 34: five `admit` answers refused for compiling, a forbidden function, conformance twice, and finally writing the stream's own values into the stylesheet. Parked, `STEP_SPENT` at `admit`.

So I count seventeen `YIELD_SHORT` turns, fifteen at the transform step and two at `admit`, and I confirm the cause: the header row is a record, a header is not an event, and five events from six records cannot reach the yield gate.
The turns do not show why the pass at turn 13 led back to the transform step rather than to a review.

**Was its stylesheet right?** The pack holds one stylesheet, the `admit` answer that passed, and it was **not** right.

- For the header record it writes an `Event`: `TypeId` `header`, an `Unknown` detail marked `LearningFlowUnknown` with the value "column header line", and a `TimeCreated` taken from `ReceivedTime` (or left empty if there is none). That is an event for something that never happened, stamped with a time no record holds. It exists only to turn five events from six records into six.
- For lines 2 to 6 it writes the same correct `Authenticate` events as the other presets; line 7 would be a `Logon` (inferred). But its time pattern is `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`: the `Z` is quoted, so the time is read as local time in the feed's zone. Right while the zone is UTC, wrong by the offset if the feed is ever given another zone (inferred).
- `Environment` is written empty.

The fifteen stylesheets refused for yield are not in the pack. Their score, exactly five in six every time, says they wrote five events and no event for the header, which is the right shape; I cannot say more than that.

In A, Haiku declined through five `admit` turns to invent an event for the header, and said so in a comment. In B it gave in. The yield gate did not merely block a correct translation; it taught the model to write a false one, and that false one passed every mechanical check.

**Haiku's review** (verdict `fail`, one blocking objection).

- *True:* "The header line is not something that happened, yet it is written as an Event. Its TimeCreated is the arrival time ... It should be a declared skip, not an event." Exactly right, correctly categorised (`invented`) and correctly blocking.
- *False:* the summary says "the time pattern is correct". It is not; it quotes the `Z`. The events shown are right, because the zone was UTC.
- *Verdict:* right, and it is the most useful thing any check did in this session: it is the only thing that kept an invented event from being put in front of a person as a draft.
- *Times paragraph:* the paragraph tells the reviewer that "a time ending in Z is right". That sentence is about the event, but it gives no reason to look at how a `Z` in the record is parsed, and the reviewer did not.

**The two gates contradict each other.** Yield requires an event for the header record. The review forbids one. After turn 24 the session could only loop until its tries ran out, and it did, for 862,880 tokens: two and a half times A's 340,797, and fifteen times the Lenient session for the same feed.

`report.json` is less helpful than A's. It names the last `admit` refusal (the literals check) as what the last answer fell short on, and lists compile, permitted, conformance and literals failures. It does not mention yield, which decided seventeen turns, nor the failed review. Its suggestions do not include lowering the expected yield or accepting the skip.

**Compared with A:** parked both times for the same reason. B is worse in cost and in what the model was driven to write, and better in one respect: it shows the review gate catching what the yield gate provoked.


## 2. CSV_MULTILINE

26 lines, 20 records. Six fields: time, user, workstation (`WS01` to `WS03`), `VIEW` or `DELETE`, a file name with spaces, and a comment that may be quoted, may hold doubled quotes (`""Finance""`) and may run over two lines (lines 3-4, 7-8, 11-12, 15-16, 19-20, 23-24).
The sample held 16 records, lines 1 to 21. Lines 22, 23-24, 25 and 26 were not shown; each is of a shape the sample holds.

All three drafts cut the records correctly, two-line comments included, and write one `View` or `Delete` event per record with the right user, the raw action as `TypeId`, no outcome claimed, and `Unexpected` for any other action. Lines 22 to 26 would become two `View`s, a two-line `View` and a `Delete` (inferred). They differ in three things: whether the CSV quoting is removed from the comment, where the workstation is written, and how the `Z` is read.

### 2.1 Lenient (session 2788, awaiting review, 39,617 tokens)

**Grade: acceptable.** Not from the exhaustion step.

- **The comment keeps its CSV quoting.** Line 2 gives `Description` as `"Opened from the ""Finance"" share"`, wrapping quotes and doubled quotes included; line 1 gives `"Routine access"` while line 6, unquoted in the source, gives `Routine access`. The same comment is therefore written two ways, and the doubled quotes are not what the user typed. The parser keeps the quotes and the stylesheet does nothing about them.
- The workstation is `Device/HostName`. Right.
- The time pattern ends in `XXX`. Right whatever the zone. In A this session quoted the `Z`.
- The file name is `Object/Name` with `Type` `Document`. Fine.
- **Parser.** Six fields, each either a quoted string with doubled quotes or a run without quotes, commas or newlines. This is the most general of the three: it would take a quoted file name holding a comma and an empty field (inferred). An unquoted comment holding a quote would not match (inferred).

**findings.json.** Four checks met, no findings. Nothing misleading, and nothing to tell the approver that half the descriptions carry stray quote marks.

**Compared with A:** the same grade for the opposite reasons. A unquoted the comments and quoted the `Z`; B reads the `Z` properly and leaves the quotes.

### 2.2 Standard (session 2779, awaiting review, 109,858 tokens)

**Grade: acceptable**, at the lower end. Not from the exhaustion step.

- **The comment keeps its CSV quoting**, as in Lenient (lines 1, 2, 3-4 and every other quoted comment).
- **The workstation is written as `Device/Location/Site`** (`WS02`, line 1). A workstation is a device, not a site. The parser named the field `place`, as it did in Lenient and Strict, but those two wrote it as a host name.
- **The time pattern quotes the `Z`** (`...ss.SSS'Z'`). Every sample time is right because the zone is UTC; with any other feed zone every event moves by the offset although the record says UTC (inferred).
- `Environment` is `stroom:meta('Environment')`, empty.
- **Parser.** Time pinned to three fraction digits and `Z`; the other fields must be non-empty and comma-free.

**Haiku's review** (verdict `pass`, no objections).

- *True:* the summary says "literal quote marks from the record values are kept in Description". It saw the fault.
- *False or trivial:* "System/Generator come from the feed name, not the record": trivial, and only in the summary.
- *Missed:* (a) it raised the retained quotes as something to "look at" and not as an objection, though "garbled" is one of the things it is asked to check; so nothing is stored or counted. (b) It says "sites ... match the records": it accepted `WS02` as a site. In A, on FIXED_WIDTH, the same reviewer said that `TSO01` "is not shown to be a physical room". (c) The quoted `Z`, which is in the stylesheet it was shown.
- *Verdict:* `pass` is defensible for an advisory review, since no event shown is false about who did what and when. But three faults went through with no objection.
- *Times paragraph:* no help here and arguably some harm. "A time ending in Z is right" is all it says about `Z`; it does not say that a `Z` or offset in the record must be parsed.

**findings.json.** Accurate as far as it goes: the summary is shown whole. Because the review has no objections, the approver sees a met `MODEL_REVIEW` and a sentence beginning "All 16 records map to one Event each".

**Compared with A:** worse. A's Standard draft unquoted the comments, read the `Z` with `X` and wrote the workstation as a host name; its only fault was the pipeline name as `Environment`, and the review caught it.

### 2.3 Strict (session 2787, awaiting review, 111,245 tokens)

**Grade: good.** Not from the exhaustion step. A first session; in A this was a revision after a person's rejection, so the two are not like for like.

- Comments are unwrapped and un-doubled: line 2 gives `Opened from the "Finance" share`; lines 3-4 give the two lines with their break; line 6 gives `Routine access`.
- Workstation as `Device/HostName`; time read with `XXX`; file name as `Document/Title` with the comment as `Description`. `Document/Name` or a file path would be the more usual home for a file name, but `Title` is valid and loses nothing.
- **Parser.** As Standard without the pinned fraction; not anchored to the start of a line, so a stray fragment could be skipped silently (inferred).

**Haiku's review** (verdict `pass`, no objections).

- *True:* every statement in the summary checks out: one event per record, "place-as-host", quote-unescaping and multi-line comments correct.
- *False, trivial or missed:* nothing that matters. It does not say four records were outside the sample.
- *Verdict:* right.

**findings.json.** Accurate. Eight checks met; `QUALITY` and `RULES` say nothing, fairly.

**Compared with A:** the same grade.


## 3. FIXED_WIDTH

30 lines in fixed columns: a 14-digit time with no zone, a user, a subsystem (`TSO01`, `TSO02`, `BATCH1`, `CICS1`), `LOGON` or `LOGOFF`, `GRANTED` or `DENIED`, and a reason.
The sample held lines 1 to 24. Lines 25 to 30 were not shown; each is of a shape the sample holds. Ten lines are denied logons: 3, 6, 9, 12, 15, 18, 21, 24, and 27 and 30 outside the sample.

All three drafts write one `Authenticate` event per line, `Logon` or `Logoff`, with the user in both places and the time read as `yyyyMMddHHmmss` in the feed's zone, else UTC, which is all a stylesheet can do with a time that has no zone. An action or result outside the known values gives `Unexpected`. Lines 25 to 30 follow the same logic (inferred). None of the parsers is column-based.

### 3.1 Lenient (session 2786, awaiting review, 63,422 tokens)

**Grade: acceptable.** Not from the exhaustion step.

- `Outcome/Success` is `true` for `GRANTED` and `false` for `DENIED`, with the reason in `Description`: line 3 (`CAROL ... DENIED BAD PASSWORD`) is a failed logon; line 24 (`HEIDI ... DENIED REVOKED`) likewise. `TypeId` is the raw action.
- **The subsystem is written as `Device/Location/Site`** and as `Generator`. `TSO01` is not a site, and the event has no device name. The parser named the field `place`.
- `Environment` from metadata, empty.
- **Parser.** Whitespace-separated. A user id filling its eight columns would run into the subsystem and shift every field; the stylesheet would then report `Unexpected`, so the record is flagged and not mistranslated (inferred).

**findings.json.** Four checks met, no findings. Silent on the site.

**Compared with A:** the same grade and the same main fault. A's made-up `Generator` (`TSO` from `TSO01`) is gone; the raw value is used.

### 3.2 Standard (session 2790, awaiting review, 62,287 tokens)

**Grade: acceptable.** Not from the exhaustion step.

- Outcome as Lenient: `Success` true or false and the reason. Correct for every sample line.
- The subsystem is `Device/HostName` and `Generator`; the parser named the field `system`. Better than a site or a room. `Device/Name` would be safer, since nothing says `CICS1` is a host name.
- **`Environment` is the literal `Production`.** Nothing in the record, the feed or the question says so. It is an invented value in every event, and it reads as fact.
- `TypeId` is the constant `Authentication`; the raw `LOGON`/`LOGOFF` survives only as the `Action`. Minor.
- **Parser.** `([^ ]{1,8}) *` for each column: fields are at most eight characters, so a user id that fills its columns is still cut correctly (inferred). The nearest to column-aware of any FIXED_WIDTH parser in either run.

**Haiku's review** (verdict `pass`, two non-blocking objections).

- *True:* that `TSO01` and the rest are written as `HostName` and `Generator` though "the record does not say it is a host". Fair, and rightly non-blocking.
- *Trivial:* that `System/Name` is the feed name and "a choice the reviewer should confirm". It is the convention.
- *Missed:* **`Production`.** The reviewer is asked to check that nothing is invented, was shown the stylesheet and 24 events each saying `Production`, and worried about the feed name instead.
- *Verdict:* right.
- *Times paragraph:* it worked as meant. A's review of this session objected that the times have no zone; B's does not, and says only that the times match. Nothing false was said. What was lost is A's useful prompt to "confirm this for the feed".

**findings.json.** "2 objections were left out: it named a record or an event that was not shown ...". Both of the review's objections were given as record 0, event 0, so **the approver sees neither**, only the summary's "Check the mapping of the 'system' field".

**Compared with A:** the same grade. The device is better placed (host name, not room); the invented `Production` is new; the review found less.

### 3.3 Strict (session 2792, awaiting review, 252,657 tokens)

**Grade: poor**, on the border with acceptable. The final draft is not from the exhaustion step; the first candidate was.

What happened: five transform answers failed conformance (turns 3 to 7); an `admit` answer passed (turn 8); the review failed it (turn 9); the second transform answer after that passed (turn 11) and the review passed it (turn 12).

The final draft:

- **No `Success` element.** `Outcome` holds only `Description`, as `DENIED: BAD PASSWORD` or `GRANTED: PASSWORD OK`. The schema says of `Success`: "Can be omitted if true as this is the default." So lines 3, 6, 9, 12, 15, 18, 21 and 24 (and 27 and 30, inferred) are, as structured data, successful logons, with the denial readable only in free text. Anyone counting failed logons by `Success = false` finds none in a feed where a third of the logons failed. This is the feed's main security content, which is why I put the draft at poor; a reader of a single event would see `DENIED` and not be misled, which is the argument for acceptable.
- **`Environment` is the feed name.** Wrong.
- The subsystem is `Device/Name` (right) and `Generator`. `TypeId` is the raw action.
- **Parser.** `\s*` between the first fields, so it would still match where a field fills its columns, but it cannot know where the columns are and would cut such a line in the wrong place (inferred).

**Haiku's review, turn 1** (verdict `fail`, nine blocking objections, three non-blocking). The candidate it judged is not in the pack, so its claims are checked against the input only.

- *True, as far as can be checked:* that result and reason were dropped from every event, "so 8 denied logons read as successful logons". The eight records it names (3, 6, 9, 12, 15, 18, 21, 24) are exactly the denied lines of the sample, each with the right user and reason. That the subsystem was written as a site, non-blocking. That an `Unknown` marker repeating the `TypeId` adds nothing.
- *Trivial:* the feed name as `System/Name`, again.
- *Verdict:* right. An `admit` draft that turned every denied logon into a plain logon had passed completeness, yield, conformance, quality and rules; only this review stopped it.

**Haiku's review, turn 2** (verdict `pass`, one non-blocking objection).

- *True:* that `Environment` is the feed name. Put gently ("a reviewer should confirm it is wanted"); a feed name is not an environment.
- *False:* "outcomes match the records". They are in the description only. Having failed the first candidate because denied logons "read as successful", it accepted a second in which they still do by the schema's default.
- *Verdict:* **wrong, in my judgement.** One more round asking for `Success` would have produced what Lenient and Standard wrote first time.
- *Times paragraph:* a clear effect. The summary says "Times match each record's 14-digit time with its year, and the zone is handled via the feed". No zone objection, where A's review of this session raised one. But "handled via the feed" overstates it: no zone was set, and the stylesheet fell back to UTC.

**Why five conformance failures?** The refused answers are not in the pack. I infer, from an `admit` draft with no outcome at all and a final draft with half an outcome, that the model's trouble was with the `Outcome` element and that it got through conformance by removing structure. If so, the conformance gate and the exhaustion step between them steered a model that knew the outcome towards leaving it out.

**findings.json.** Three things mislead.

1. Eight checks met, among them `QUALITY` (advice) and `RULES` (gate), with nothing to say about a logon feed whose denied logons have no `Success`.
2. "1 objection was left out": the `Environment` objection, given as record 0, event 0.
3. The summary is cut at "not a record fiel…".

Nothing in the findings tells the approver that an earlier candidate was failed, or why.

**Compared with A:** worse. A's Strict draft was the best of the three, with `Device/Name` and a full outcome. B's is the worst of the three, at four times the tokens of B's Lenient.


## 4. RECORDS_JSONL

Twelve lines, one JSON object per line: `time`, `host`, `user`, `client` (`ip`, `port`), `kind` (`login` or `logout`), and either `outcome` (lines 5 and 10 are `failure`) or `session` (`id`, `seconds`; lines 4, 8, 12).
The sample was 1,601 of 1,936 bytes: lines 1 to 10.

### 4.1 Lenient (session 2811) and Strict (session 2803): PARKED

Exactly as in A. The chain `DSParser -> JSONParser -> XSLTFilter` passed the chain check; a Data Splitter configuration that puts each whole line into one field passed with coverage 1; the JSON parser was then given the Data Splitter's XML and failed with "Unexpected character ('<' (code 60))"; the session parked at `admit` with "Couldn't translate what's left as marked Unknowns". About 7,000 tokens each. No translation, no review, and a report that still names the exhaustion step for a failure of the chain.

### 4.2 Standard (session 2807, awaiting review, 75,062 tokens)

**What it chose, and why it differed.** `DSParser -> XSLTFilter`. The chain question was the same one, with the same four elements to choose from, and the prompt has not changed since A. Nothing in the flow steered it; Haiku simply gave the prompt's own example for text this time. Across the two runs the six sessions for this feed answered the invalid chain five times and this chain once. None chose `JSONParser -> XSLTFilter`, the right one.

So the chain that worked did so by not using the JSON parser at all, and that shows in the parser.

**Grade: acceptable**, at the bottom of the band. Not from the exhaustion step.

- **Parser.** Two regular expressions, one for each of the two shapes in the sample, each spelling out the whole line: every key, in order, with exactly one space after each colon and comma. It parses the ten sample lines, and would parse lines 11 and 12 (inferred). A line with the keys in another order, different spacing, one more key, or an escaped quote in a value matches neither pattern and vanishes without a record or a marker (inferred). This is JSON read as fixed text, and it is the most fragile parser in these four feeds.
- Logins (lines 1 to 3, 5 to 7, 9, 10): `Authenticate`/`Logon`, user, `Device/HostName` from `host`, `Client/IPAddress` and `Port`, and `Outcome/Success` true or false. Lines 5 and 10 are failed logons. All correct. Line 11 would be a successful logon (inferred).
- **Logouts (lines 4 and 8) lose the session.** `Authenticate`/`Logoff` with the right user, host and client, but `s-0703` and `240` seconds appear nowhere. Line 12 would lose `s-0711` and `720` the same way (inferred).
- `Generator` is the host name; `Environment` from metadata, empty. A login whose outcome is neither `success` nor `failure` gives `Unexpected`.

**Haiku's review** (verdict `fail`, two blocking objections).

- *True:* both. Records 4 and 8 carry a session id and a duration and the logout events keep neither. Its summary is also right that the logins are faithful.
- *Trivial:* "or the event needs a declared skip" is not a sensible remedy for a lost field.
- *Missed:* nothing in the events. It does not see the parser, where the larger risk lies, and does not say that lines 11 and 12 were not shown.
- *Verdict:* right by the rule it was given ("blocking only where an event ... loses what the record says"). Under Standard this is advice, so the draft still awaits review, with the two objections attached.
- *Times paragraph:* no visible effect.

**findings.json.** The two objections and the summary are shown whole, and `MODEL_REVIEW` is shown as not met. That is accurate. Two things could still mislead: `turns.txt` records the decision as "Awaiting review, scored 1.0" for a draft whose review failed; and `CHAIN PASSED` and `COVERAGE` 1 say nothing against reading JSON with regular expressions.

**Compared with A:** A parked all three. B drafted one of three, usably but by the wrong route.


## 5. Haiku's review across these feeds

| Session | Verdict | Right? | True objections | False or trivial | Real faults missed |
|---|---|---|---|---|---|
| CSV_MIXED Standard | pass | yes | unconsumed line is likely the header; dead `Skipped` branch | none | `Environment` from stream type |
| CSV_MIXED Strict | fail | yes | header written as an event with an arrival time | "time pattern is correct" (it quotes `Z`) | the quoted `Z` |
| CSV_MULTILINE Standard | pass | defensible | (none raised; quotes mentioned in summary) | feed name remark | quotes kept, not raised as an objection; workstation as site; quoted `Z` |
| CSV_MULTILINE Strict | pass | yes | (none needed) | none | none |
| FIXED_WIDTH Standard | pass | yes | subsystem as host name is an interpretation | feed name as `System/Name` | invented `Production` |
| FIXED_WIDTH Strict, turn 1 | fail | yes | outcome and reason dropped; 8 denied logons named correctly | feed name | not checkable |
| FIXED_WIDTH Strict, turn 2 | pass | **no** | `Environment` is the feed name | "outcomes match" | no `Success` on denied logons |
| RECORDS_JSONL Standard | fail | yes | session id and seconds lost on logouts | "declared skip" as a remedy | none in the events |

What this shows, beside A's section 5:

- **Its `fail` verdicts are its best work.** Three of three were right, none was a false alarm, and each concerned something every mechanical check had passed: an invented event, dropped outcomes, a lost session. In A the gate never fired; in B it fired three times and I would have fired it each time.
- **Its `pass` verdicts cannot be read as a clean bill.** Of five, three sat over faults it was in a position to see. It is better at noticing what is absent or added than at judging whether a present value is in the right element or parsed the right way.
- **It gives way on the second look.** FIXED_WIDTH Strict: it failed a draft for hiding denials, then passed the next though the structured outcome was still missing.
- **It is inconsistent about the same kind of fault.** An identifier written as a place was questioned in A (FIXED_WIDTH, a room) and in B's first FIXED_WIDTH Strict review (a site), and accepted in B's CSV_MULTILINE Standard (a site).
- **It still spends objections on the feed name.** Three reviews remarked that `System/Name` comes from the feed. That is the convention; the prompt should say so.
- **It still puts feed-wide points at record 0, and they are still dropped.** Four objections in three sessions were lost this way (section 6).

**The times paragraph.**

- *It did what it was written for.* No review in these feeds objected to an event's time ending in `Z`, or to a time without a zone. In A, both FIXED_WIDTH reviews raised the missing zone; in B neither did.
- *It cost one useful prompt.* A's zone objection was not a fault of the stylesheet, but it told the approver to confirm the feed's zone. Now nothing does, and one summary says the zone "is handled via the feed" where no zone was set and UTC was assumed. That fact is mechanical and belongs in the findings, not the review.
- *It has a gap.* It covers a record's time with no zone and with no year. It does not cover a record's time that carries a `Z` or an offset which the pattern then quotes and discards. Two reviewed drafts did this (CSV_MULTILINE Standard, CSV_MIXED Strict) and neither review noticed; one called the pattern correct. "A time ending in Z is right" may even discourage the look.


## 6. Did the mechanical checks mislead?

| Finding | Where | Why it misleads | In A? |
|---|---|---|---|
| `COVERAGE`: "6 of 7 lines ... the rest of the input was discarded" | CSV_MIXED Lenient, Standard; refusals in Strict turns 2 to 4 | The line is the header and was used as field names | yes |
| `YIELD` 0.8333 | CSV_MIXED Strict, seventeen times | No correct stylesheet can pass; the one that passed invented an event | yes, ten times |
| All mechanical checks met on the `admit` draft | CSV_MIXED Strict, turns 13 and 23 | An invented event for a header satisfied completeness, yield, conformance and rules | new |
| All mechanical checks met on the `admit` draft | FIXED_WIDTH Strict, turn 8 | A draft with every outcome dropped satisfied all of them | new |
| "N objections were left out: it named a record or an event that was not shown" | CSV_MIXED Standard (1), FIXED_WIDTH Standard (2 of 2), FIXED_WIDTH Strict (1) | The dropped objections are the feed-wide ones, given as record 0 | yes |
| Review summary cut with "…" | FIXED_WIDTH Strict | Cut mid-word | yes |
| `QUALITY`, `RULES` met and silent | FIXED_WIDTH Strict | An `Authenticate` event for a `DENIED` record with no `Success`; a feed name as `Environment` | new |
| `CONFORMANCE` met | every drafted session | `Environment` is empty in six drafts, the feed name in one and an invented `Production` in one | partly |
| `CHAIN PASSED`, `COVERAGE` 1 | RECORDS_JSONL, all three | Twice a chain that cannot run; once a JSON feed read by two whole-line regular expressions | yes; the second is new |
| "Couldn't translate what's left as marked Unknowns" | RECORDS_JSONL Lenient, Strict reports | Names the exhaustion step for a failure of the chain | yes |
| `report.json` names the literals check | CSV_MIXED Strict | The session was decided by yield and by the review; neither is mentioned | new |
| "scored 1.0" | RECORDS_JSONL Standard | The draft's review failed | new |
| Nothing at all | CSV_MULTILINE Lenient, FIXED_WIDTH Lenient | Silent on retained CSV quotes and on a subsystem written as a site | yes |

Not repeated from A: the empty mandatory `System/Name`. Every draft with a corpus in these feeds used `stroom:meta('Feed')` this time and the name is present.


## 7. LF12-10-B compared with LF12-10-A on these feeds

| Session | A | B | Change |
|---|---|---|---|
| CSV_MIXED Lenient | good | good | same |
| CSV_MIXED Standard | good | good | same |
| CSV_MIXED Strict | parked | parked | same cause; 2.5 times the tokens; the model now invents an event to pass |
| CSV_MULTILINE Lenient | acceptable | acceptable | different fault (quotes kept; `Z` now right) |
| CSV_MULTILINE Standard | good | acceptable | worse: quotes kept, site, quoted `Z` |
| CSV_MULTILINE Strict | good | good | same (A's was a revision) |
| FIXED_WIDTH Lenient | acceptable | acceptable | same |
| FIXED_WIDTH Standard | acceptable | acceptable | device better; `Production` invented |
| FIXED_WIDTH Strict | good | poor | worse: no `Success` |
| RECORDS_JSONL Lenient | parked | parked | same |
| RECORDS_JSONL Standard | parked | acceptable | drafted, by a fragile route |
| RECORDS_JSONL Strict | parked | parked | same |

- **The two changes made between the runs did not move the drafts.** Re-dating touched only CSV_MIXED here and its Lenient and Standard drafts were already good. The times paragraph affects the review alone.
- **Most of the difference is run-to-run variation, and it is large.** With the same prompts, the same feed went from good to acceptable (CSV_MULTILINE Standard) and from good to poor (FIXED_WIDTH Strict). The things that vary are the ones A listed as unguided: whether CSV quoting is removed, how a `Z` is read, where an identifier goes, what fills `Environment`. Each of the four was decided differently by different sessions of this run.
- **Strict was the worst preset in B on these feeds**: one good draft, one poor, two parked, and 1.23 million tokens against 0.17 million for Lenient. In A I wrote that Strict produced the best draft where it produced one, and that it read as chance. B bears out the second half.
- **The review mattered more in B.** It failed three candidates rightly. It also passed one it should not have.


## 8. What would help: LF12-10-A's proposals, confirmed, corrected and added to

References are to the numbered items of section 8 of the LF12-10-A review C.

### Confirmed, unchanged

- **Items 1 to 6, the chain for JSON.** Two more sessions lost in the same way; five of six across both runs. Still the largest loss in these feeds and still the cheapest to fix: one structural rule in the chain check and one JSON example in the question.
- **Items 7 to 12, headers, skips and small samples.** Confirmed and now urgent: see the first addition below.
- **Items 13 and 14, feed-wide objections and the cut summary.** Four objections dropped in three sessions; in FIXED_WIDTH Standard the approver sees none of the review's objections. The review prompt allows "event 0" but not record 0; either allow a stream-wide objection or tell the reviewer to attach it to the first record it applies to.
- **Items 17 to 21, what the reviewer is shown.** It still says "all N records" of a partial sample, still cannot see the parser, and Lenient still has no review; the Lenient drafts here have retained quotes and a subsystem as a site.
- **Item 22, a defined source for `Environment`.** B adds three more inventions: the stream type, the feed name and the literal `Production`. Of the nine drafts with a corpus, six leave it empty and three fill it wrongly.
- **Items 25, 27, 28: the `Z` rule, the home for an identifier, neutral field names.** All three faults recurred, in different sessions from A's.
- **Items 29 to 32, parser support.** Unchanged.

### Corrected

- **Item 23 (`stroom:feed-name()` returning nothing)** did not show in these feeds in B: every draft with a corpus used `stroom:meta('Feed')`. The one draft using `feed-name()` (CSV_MIXED Strict) has no corpus, so I cannot say whether it is fixed.
- **Item 26 (derived `Generator`)** did not recur.
- **Item 34 said that under Strict an objection about device, user, time or outcome should block by default.** B shows the reviewer does block on outcome when the outcome is absent. The weakness is elsewhere: it accepts an outcome that is present only as text. The rule to add is specific: where the record states success or failure, the event must carry `Success`, and a description is not a substitute. That can be a mechanical rule as well as a line in the review prompt.
- **In A's section 7 I called Standard the best balance.** That still holds, but for a different reason: Standard is where a failed review costs nothing and still reaches the approver. Its drafts were no better than Lenient's in B.

### Added

1. **Never let the exhaustion step satisfy a ratio by inventing events.** CSV_MIXED Strict passed `admit` twice with an `Unknown` event for a header line. An `Unknown` should be allowed only for a record the model says it cannot translate, never for one it has classified as a header, banner or blank; and a draft whose only `Unknown`s are of that kind should be refused with that reason. Together with item 8 (declared skips out of the yield ratio) this removes both the park and the temptation.
2. **Detect gates that contradict each other and stop.** When the review fails a candidate for the very thing a mechanical gate demanded (an event for record 1), the session cannot finish. It should park at once and name both gates, not run ten more turns. More generally, item 10 (stop when the score does not move) would have ended this session at turn 8.
3. **Say in the park report which check decided most turns.** CSV_MIXED Strict's report names the literals check, which decided one turn, and omits yield (seventeen) and the failed review.
4. **Make the review hold its ground on a second candidate.** Give the reviewer its own earlier objections and ask, for each, "is this now fixed, and how?". FIXED_WIDTH Strict's second review would have had to say that the denial is still not in `Success`.
5. **Do not let conformance pressure remove structure.** Where a draft that fails conformance is followed by one that passes by dropping an element the earlier draft filled from the record (here, inferred, `Outcome` or `Success`), say so in the feedback and count it as a loss. At the least, tell the model in the conformance feedback which child elements `Outcome` takes and in what order, so that the easy fix is the right one.
6. **Extend the times paragraph by one sentence, and move one fact to the findings.** For the review: "where the record's time carries a Z or an offset, the pattern must parse it (X or XXX); a pattern that quotes it reads the time in the feed's zone and is wrong unless that zone is UTC." For the findings, mechanically: "the record's times carry no zone; they were read as UTC because no zone is set for the feed". That restores the prompt A's reviewer used to give, without asking the reviewer to object.
7. **Tell the reviewer what is convention.** `System/Name` and `Generator` from the feed name are expected; `Environment` has one permitted source; any literal in `EventSource` that is not in the record or the metadata is invented. That would have swapped three trivial remarks for the one that mattered (`Production`).
8. **Add a literals rule for `EventSource`.** A constant such as `Production` in `System/Environment` should be refused under every preset. The literals check already exists (it refused an `admit` answer in CSV_MIXED Strict); it evidently does not cover this.
9. **Add a rule for CSV quoting.** If a field's value in the sample begins and ends with a quote, or holds a doubled quote, and the same characters appear in the event, say so: as advice under Lenient and a gate above it. Better, remove quoting in the parser (item 30) so no stylesheet has to. Two of three CSV_MULTILINE drafts kept the quotes and no check spoke.
10. **Flag a working but wrong chain for JSON.** When every line of the sample parses as JSON and the chain has no JSON parser, refuse the chain or at least warn. RECORDS_JSONL Standard shows that the alternative to the invalid chain is not the right chain but whole-line regular expressions.
11. **Do not show "scored 1.0" for a draft whose review failed.** Under Standard the review is advice, but the headline number should not contradict it.
12. **Expect variance, and measure it.** Two runs of the same prompts gave different grades for two of the eight sessions drafted in both and different faults in two more. A single run per preset cannot tell a prompt change from chance; three sessions per feed and preset, with the faults tallied, would. It also argues for item 21 in a stronger form: since any single draft may be the unlucky one, every preset needs the review.

### Risks

- Refusing an `Unknown` for a header depends on the model's own classification of the record; a model could relabel. The rule should look at what the `Unknown` says and at whether the record shares its shape with the others.
- Requiring `Success` wherever a record "states" an outcome needs a judgement of what counts as stating one; as a mechanical gate it should start with the plain cases (a field whose sample values are a small set including words such as denied, failed, failure).
- Showing the reviewer its earlier objections may anchor it; it should still read the new candidate whole.
- A sentence about quoted `Z` makes the times paragraph longer; the mechanical check in item 25 is the more reliable of the two and should come first.
