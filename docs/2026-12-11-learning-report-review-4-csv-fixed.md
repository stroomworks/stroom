# Runs LF12-11-A, B and C, review 4: CSV_MIXED, CSV_MULTILINE, FIXED_WIDTH

11 December 2026

## Summary table

| Feed, run | Lenient | Standard | Strict |
|---|---|---|---|
| CSV_MIXED, A | **good**; transform draft; `Z` quoted in the time pattern | **acceptable** (top of band); transform draft; pipeline name as `Environment` and `Generator`, `Z` quoted | **abandoned** at the parser; coverage gate refuses the header-as-headings parser (a flow fault) |
| CSV_MIXED, B | **good**; transform draft | **good**; transform draft; the cleanest of the six | **parked** at `admit`; yield gate counts the declared skip of the header (a flow fault); the refused stylesheet was good |
| CSV_MIXED, C | **acceptable** (top of band); transform draft; `Environment` reads `Raw Events` in every event | **good**; transform draft | **abandoned** at the parser; same cause as A |
| CSV_MULTILINE, A | **good**; transform draft | **good** (lower edge); transform draft; comment written as `Outcome/Description` | **acceptable**; transform draft; doubled quotes left in 6 of 16 comments |
| CSV_MULTILINE, B | **good**; transform draft | **good**; `admit` draft; workstation also used as `Generator` | **good**; transform draft |
| CSV_MULTILINE, C | **good**; transform draft | **acceptable** (top of band); `admit` draft; `Environment` reads `UTC` | **acceptable** (lower end); `admit` draft; CSV quoting kept in 13 of 16 comments, `System/Name` empty |
| FIXED_WIDTH, A | **good**; transform draft, passed first time | **acceptable**; transform draft; `Environment` is an invented `Production` | **acceptable**; transform draft; subsystem written as a site |
| FIXED_WIDTH, B | **poor**; transform draft; no `Success` on denied logons | **poor**; transform draft; no `Success`, subsystem as a site; review failed it twice | **acceptable**; transform draft after two failed reviews; `Success` right, `System/Name` empty, subsystem as a site |
| FIXED_WIDTH, C | **poor**; transform draft; no `Success` on denied logons | **acceptable**; `admit` draft; `Success` right, subsystem as a site | **poor**; transform draft; no `Success`; review failed it three times and the decision line says so |

No draft in these three feeds is a keepBest fallback: no decision line here says "best candidate".
Four drafts came from the exhaustion step (`admit`): CSV_MULTILINE B Standard, C Standard and C Strict, and FIXED_WIDTH C Standard.
None of the four writes a marked `Unknown`; in these feeds `admit` served as further tries at an ordinary stylesheet.

Totals for the 24 drafts: 11 good, 9 acceptable, 4 poor. The three CSV_MIXED Strict sessions produced no draft.


## 0. What was reviewed, and how

Twenty-seven sessions by Claude Haiku: three feeds, three presets, three runs.
Twenty-four are drafts awaiting review; CSV_MIXED Strict was abandoned in A and C and parked in B.
The input of each feed is byte for byte the same in all nine of its folders (checked with `cmp`).

Nothing was served. Each draft is judged from `corpus.jsonl` and from the logic of `transform.xsl` and `parser.xml` against the whole of `input.txt`.
I checked every event in every corpus mechanically for its time, its user and (FIXED_WIDTH) its action and outcome against the record's own text; the results are given per feed.
Where a line of `input.txt` was not in the sample, what the draft does with it is **inferred** and marked so.
I also ran each parser pattern over the whole input with Python's regular expression engine, not with Data Splitter; those results are **inferred** as well.
One piece of indirect evidence supports the inferences: the new Gaps finding counts events over the whole stream ("6 of 6", "20 of 20", "30 of 30 events"), which says that every drafted pipeline wrote one event for every record of the stream, including the records the sample did not hold.

Line numbers are lines of `input.txt`.

Grades follow section 1 of the LF18N review. To keep nine near-identical drafts per feed apart I applied the bands this way:

- **good**: every event right; at most one or two latent or cosmetic things to fix (an empty `Environment`, a time pattern that is right only while the feed zone is UTC, a true value in a slightly odd element).
- **acceptable**: the meaning is right, but an event states something the record does not (an invented `Environment`), or text is garbled, or the device is written as a place, or `System/Name` is empty.
- **poor**: an analyst would be misled. In these feeds that is one fault only: denied logons with no `Success` false.

Several grades in CSV_MIXED and CSV_MULTILINE turn on a single line of the stylesheet, and I say so where that is the case.


## 1. CSV_MIXED

Seven lines: a header (`dt,who,where,what`, line 1) and six records (lines 2 to 7), each `logon` or `logoff` with a user and a place.
The sample was 231 of 274 bytes: lines 1 to 6. Line 7 (`fred,office,logon`) was not shown.

All six drafts are the same translation with small differences. Each writes one `Authenticate` event per record, `Logon` or `Logoff`, with the user in `EventSource/User` and `Authenticate/User`, the place in `Device/Location/Site`, the raw `logon` or `logoff` as `TypeId`, no outcome (the record states none), and an `Unexpected` marker for any other `what`.
In every corpus the five sample records (lines 2 to 6) have the right time: `2026-09-21T08:00:00.000Z` for line 2 through `2026-09-21T08:13:00.000Z` for line 6. The record's time is already UTC with a `Z`, so no conversion is involved and the year is the record's own.
Line 7 becomes a `Logon` for `fred` at `office` at `08:14:00.000Z` (inferred, and supported by the Gaps count of 6 events).
The header is consumed as field names by every parser, which is the idiomatic Data Splitter arrangement.

All six score 0.987 rather than 1. The whole of the shortfall is the header line counted as input that was not read (section 1.3).

### 1.1 Lenient

**A (session 3255, 23,711 tokens). Grade: good.** From the transform step, second answer.

- The time pattern is `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`: the `Z` is quoted, so the time is read as local time in the feed's zone. It is right while the zone is UTC and wrong by the offset if the feed is ever given another zone, although the record says UTC (inferred).
- `System/Name` and `Generator` are the feed name; `Environment` is `stroom:meta('Environment')`, empty in every event.
- Parser: header into a variable, then a split on commas using the header names. Generic and idiomatic; a fifth column would simply become a fifth field.

**B (session 3504, 58,131 tokens). Grade: good.** From the transform step, third answer.

- Time read with `XXX`, so the `Z` is honoured whatever the zone. `Environment` from metadata, empty.
- Parser: a data row must begin with a date and hold four non-empty, comma-free fields. A row with an empty field matches nothing and never reaches the stylesheet (inferred). More fragile than A's.

**C (session 3754, 25,055 tokens). Grade: acceptable, at the top of the band.** From the transform step, second answer.

- **`Environment` is `stroom:meta('StreamType')`, and every event reads `Environment` = `Raw Events`.** A stream type is not an environment, and this value is stated in all events (lines 2 to 6 in the corpus; line 7 inferred).
- Otherwise the best of the three Lenient drafts: `XXX` time pattern and the generic comma-split parser.
- The grade differs from B's by this one line.

**What the approver reads (all three).** The decision line is "Awaiting review, scored 0.9872659176029963": accurate, but an unrounded sixteen-digit number, and nothing says that the missing 1.3% is the header line.

`findings.json`:

- `COVERAGE`: "The split consumed 6 of 7 lines and 250 of 267 characters; the rest of the input was discarded ... Lines not consumed: 1". **Misleading**, as in LF12-10-A and B. Line 1 is the header and gave every field its name.
- `GAPS` in A and B: "System/Environment is empty in 6 of 6 events: give it a value." **True**, but the remedy is wrong: no record holds an environment, so "give it a value" asks for an invention.
- `GAPS` in C: no findings. **This is the check's worst result in the feed.** The one draft that filled `Environment` with a wrong value is the one draft that Gaps passes clean, because the element is no longer empty.
- `TIMES` in A: met, no findings. It says nothing about the quoted `Z`.

### 1.2 Standard

**A (session 3264, 84,787 tokens). Grade: acceptable, at the top of the band.** From the transform step, third answer.

- **`Environment` and `Generator` are both `stroom:meta('Pipeline')`.** In the sample both are empty, so every event has an empty `Generator`. Once the pipeline name is available the event would state it as the environment (inferred).
- The time pattern quotes the `Z`, as in A Lenient.
- Parser: header captured by a pattern, data rows pinned to a date at the start. Two parser answers failed to run before this one.
- Three things to fix in a stylesheet whose events are otherwise right is why I put it just below good.

*Haiku's review* (verdict `pass`, one non-blocking objection).

- *True:* "Environment and Generator are filled from stroom:meta('Pipeline'), which is the pipeline's name, not an environment or a generating system. Do not fill the empty System/Environment finding with that value." Exactly right, and it corrects the Gaps wording.
- *False:* "the right time". The events shown are right; the pattern is right only for a UTC feed.
- *Missed:* the quoted `Z`. It also says "All five records" without saying a sixth was not shown.
- *Verdict:* right.

**B (session 3498, 30,913 tokens). Grade: good.** From the transform step, second answer. The cleanest of the six: `X` in the time pattern, generic parser, feed name as `System/Name` and `Generator`, `Environment` from metadata.

*Haiku's review* (`pass`, no objections). Everything it says is true. It asks the approver to look at "the one unconsumed input line", which is the header: a point manufactured by the coverage finding.

**C (session 3749, 47,389 tokens). Grade: good.** From the transform step, third answer. `XXX` pattern, generic parser, `Environment` from metadata.

*Haiku's review* (`pass`, two non-blocking objections).

- *True but trivial:* `Environment` is empty and "this is a gap to fill, not a false statement".
- *Manufactured:* "The unconsumed line and its 17 characters are not shown, so their content cannot be checked. Confirm they held no record data." It is the header. The reviewer cannot know that, because the coverage finding does not say what the line was, so it hands the question to the approver under the category `lost`.
- *Missed:* nothing.

**What the approver reads (Standard).** The decision line and the `COVERAGE` and `GAPS` findings are as under Lenient. One improvement on LF12-10-B: an objection the reviewer gives for record 0 is now shown, as "Whole translation (records 1, 2, 3, 4, 5)", where before it was dropped.

### 1.3 Strict: abandoned in A and C, parked in B

**The cause is the flow each time, not the model.** Two Strict gates between them refuse every correct answer for this stream.

**A (session 3273, abandoned, 50,851 tokens) and C (session 3765, abandoned, 21,828 tokens).**
The decision is "Couldn't write the parser".
In A four of five parser answers, and in C all three, scored coverage 0.9244 against a gate of 0.95 (`COVERAGE_SHORT`); A's other answer failed to run.
0.9244 is the score that the correct parser gets in the other presets, where it passes: the Lenient and Standard sessions of all three runs record `PASSED COVERAGE 0.9244444444444444` for the header-as-headings parser.
The figure is 208 of 225: the sample's 231 bytes less its six line ends, with the 17 characters of `dt,who,where,what` counted as not read.
So the coverage check treats a header that was used to name every field as input that was thrown away, and with only five records in the sample the header is 7.6% of the text. No parser that uses the header properly can reach 0.95 on this stream.
The model did write the parser; the decision line is wrong about that.

C stopped after three answers because the new rule ends a step after three shortfalls in a row with the same outcome and score. A took five because a run failure at turn 3 broke the sequence. The rule saved tokens and changed nothing else.

**B (session 3496, parked, 140,627 tokens).**
Here the first parser answer met the same refusal (0.9244), and the second got round it in the only way open: it dropped the heading logic and made every line a record, the header included (`parser.xml`: one pattern, fields named `dt`, `who`, `where`, `what`). Coverage 1, passed.
Then three transform answers and three `admit` answers each scored yield 0.8333 against a gate of 0.9 (`YIELD_SHORT`), and the session parked with "Couldn't translate what's left as marked Unknowns".
0.8333 is five events from six records: the five sample records and the header.
This is the same park as LF12-10-B: the header row counted as a record that should have produced an event.

**Was the last refused stylesheet any good? Yes.** `last-refused-transform.xsl` is a good translation, as good as B Standard's:

- For the header record it writes `<Skipped xmlns="learningflow:skips" reason="header line naming the columns"/>`, with a comment: "it records nothing that happened, so it is declared skipped, not admitted". That is exactly what a developer would do with this parser.
- For the other records it writes the same correct `Authenticate` events as the drafts, with `XXX` in the time pattern, the raw `TypeId`, and `Unexpected` for any other action.

So the yield gate refused, six times, a stylesheet that accounts for every record: five as events and one as a declared skip with a true reason. The yield check does not count a declared skip as a record accounted for.

In LF12-10-B Haiku eventually gave in and wrote an event for the header. Here it held to the skip through all three `admit` turns, which is the right behaviour and the reason nothing false was drafted.

**Summary of the cause.**

| Run | Where it stopped | Deciding check | Why no correct answer could pass |
|---|---|---|---|
| A | parser, abandoned | `COVERAGE` 0.9244 < 0.95 | header used as headings is counted as unread input |
| B | `admit`, parked | `YIELD` 0.8333 < 0.9 | header made a record to satisfy coverage; its declared skip is counted as a missing event |
| C | parser, abandoned | `COVERAGE` 0.9244 < 0.95 | as A |
| LF12-10-B | `admit`, parked | `YIELD` 0.8333 < 0.9 | as B above, after 862,880 tokens |

The two gates are a double bind: keep the header out of the records and coverage fails; put it in and yield fails, unless an event is invented for it, which the review gate then fails (as LF12-10-B showed). The size of the stream makes it bite: one header in six records is 17%; in a stream of a hundred records the same parser would pass both gates.

**Why keepBest did not rescue it.** No candidate ever passed the sample gates, so there was no best candidate to draft. In B the refused stylesheet was nonetheless a better translation than a third of the drafts in this review.

**What the approver reads.**

- A and C `report.json`: "4 fell short because the records don't read all the input ... The closest scored 92%; 95% was needed." Accurate as arithmetic; it does not say that the unread text is line 1 and is a header. A's suggestion "Give the step more tries" cannot help. C's "Every answer fell short the same way, so more tries may not help" is better.
- B `report.json`: "3 fell short because it finds too few or too many records ... The closest scored 83%; 90% was needed." It does not say which record gave no event, nor that the stylesheet declared it skipped and why. Its suggestions are to leave a note or to answer the step oneself; neither names the remedy, which is to accept the skip.
- All three reports say: "The AI was shown 231 bytes of the 274 read from this stream ... What it wrote was judged on all of them." **The deciding scores do not bear that out.** 0.9244 is 208 of 225, the sample's characters; over the whole stream the same parser reads 250 of 267 (0.936), which is the figure the drafts' own `COVERAGE` finding gives. 0.8333 is 5 of 6, the sample's records; the whole stream would give 6 of 7 (0.857). Both gates were decided on the sample (inferred from the arithmetic).

**Compared with LF12-10-B.** Still no draft under Strict, for the same underlying reason. The cost is far lower (21,828 to 140,627 tokens against 862,880), thanks to the three-in-a-row rule and the shorter steps, and no false event was written. What is new is that two of three runs now stop a step earlier, at the parser.


## 2. CSV_MULTILINE

26 lines, 20 records. Six fields: time, user, workstation (`WS01` to `WS03`), `VIEW` or `DELETE`, a file name with spaces, and a comment that may be quoted, may hold doubled quotes (`""Finance""`, lines 2, 3, 7, 11, 13, 18, 23) and may run over two lines (lines 3-4, 7-8, 11-12, 15-16, 19-20, 23-24).
The sample held 16 records, lines 1 to 21. Lines 22, 23-24, 25 and 26 were not shown; each is of a shape the sample holds.

All nine drafts cut the records correctly, two-line comments included; under Python's engine every one of the nine patterns finds exactly 20 records in the whole input with nothing left over (inferred), and the Gaps count of 20 events agrees.
All nine write one `View` or `Delete` event per record with the right user, the workstation as the device, the raw action as `TypeId`, no outcome claimed, and `Unexpected` for any other action.
In all nine corpora every event's `TimeCreated` equals the record's own time (for example line 3-4, `2026-09-21T09:19:51.000Z`); the times carry a `Z`, all nine patterns read it with `X` or `XXX`, and none quotes it. In LF12-10-B one of three quoted it.
Lines 22 to 26 become two `View`s, a two-line `View` and a `Delete` (inferred).

The drafts differ in three things: whether the CSV quoting is removed from the comment, where the comment and the file are written, and what `System/Name`, `Environment` and `Generator` hold. All nine score 1.

### 2.1 Lenient

**A (session 3260, 55,357 tokens). Grade: good.** Transform step, second answer.

- Comments are unwrapped and un-doubled: line 2 gives `Opened from the "Finance" share`, lines 3-4 give both lines with the break, line 6 (unquoted in the source) gives `Routine access`. All 16 sample comments equal what a CSV reader gives.
- Workstation as `Device/HostName`; file as `Object/Name` with `Type` `File`, comment as `Object/Description`.
- `Environment` is `stroom:meta('Pipeline')`: empty in the sample, the pipeline name once that is available (inferred). The one thing to fix.

**B (session 3492, 66,278 tokens). Grade: good.** Transform step, third answer. As A, with `Environment` from `stroom:meta('Environment')` (empty). The parser field is named `workstation`, and the parser tolerates `\r\n`. The best of the three.

**C (session 3767, 64,314 tokens). Grade: good.** Transform step, third answer. As A, with the file as `Document/Name` and `Environment` again the pipeline name.

**What the approver reads (all three).** "Awaiting review, scored 1.0": accurate. `findings.json` has one finding in each, the Gaps line "System/Environment is empty in 20 of 20 events: give it a value." True of the events. In A and C the stylesheet does give it a value, the wrong one, which happens to be empty today; Gaps cannot see that. Nothing else to report, and nothing misleading.

### 2.2 Standard

**A (session 3256, 56,545 tokens). Grade: good, at the lower edge.** Transform step, second answer.

- Comments clean (16 of 16). Workstation as `Device/Name`, which is the safest home for it.
- **The comment is written as `View/Outcome/Description`** (and `Delete/Outcome/Description`). "Routine access" and "Removed, no longer needed" (line 5) are the user's remarks, not the outcome of the action. Nothing is lost and no `Success` is claimed, but it is the wrong element in all 20 events.

*Haiku's review* (`pass`, one non-blocking objection).

- *False or trivial:* the objection, filed under `invented`: "System/Name and Generator are set to the feed name, not to any source system ... Confirm this is intended." The feed name as `System/Name` is the convention. This is the same wasted objection as in LF12-10-A and B.
- *Missed:* the comment in `Outcome/Description`. The summary says "descriptions match the records".
- *Verdict:* right.
- The summary is cut in the findings at "the empty Environme…".

**B (session 3500, 191,132 tokens). Grade: good.** **From the exhaustion step**: three transform answers failed conformance, the first `admit` answer failed conformance, the second passed.

- A plain, correct stylesheet with no `Unknown` anywhere. Comments clean, `Device/HostName`, `Document/Name` and `Document/Description`, `XXX`, `Environment` from metadata.
- `Generator` is the workstation, the same value as `HostName`. A minor oddity.
- It cost three times what A's Standard draft cost for the same quality.

*Haiku's review* (`pass`, two non-blocking objections).

- *True:* `Generator` is the workstation and "is a guess at meaning". `Environment` is empty and is "a gap to fill from the feed's configuration, not a fault in the mapping", which is better advice than the Gaps finding it answers.
- *Manufactured:* "The finding says 20 of 20 events, but there are 16." The finding counts the stream and the reviewer was shown the sample. Neither is wrong, but the approver reads an apparent contradiction.
- *Missed:* nothing.

**C (session 3764, 113,177 tokens). Grade: acceptable, at the top of the band.** **From the exhaustion step** (first `admit` answer, after three conformance failures).

- **`Environment` is `(stroom:meta('Environment'), stroom:meta('Pipeline'), 'UTC')[1]`, and every event reads `Environment` = `UTC`.** A time zone name written as the environment, in all 20 events.
- Everything else is right: comments clean, `HostName`, `Document`. No `Unknown`.

*Haiku's review* (`pass`, one non-blocking objection).

- *True and valuable:* "Environment is set to 'UTC' (or the pipeline name) when no environment is given ... this is a time zone written in the environment field. It is a guessed value." It read the stylesheet as well as the events.
- *Verdict:* right, given that the rest is sound.

`findings.json` for C: **`GAPS` has no findings.** As in CSV_MIXED C Lenient, the draft that invented an `Environment` is the one Gaps passes clean. Here the review covers for it; under Lenient there is no review.

### 2.3 Strict

**A (session 3254, 57,708 tokens). Grade: acceptable.** Transform step, second answer.

- **Doubled quotes are left in the comment.** The parser strips the wrapping quotes with a capture group, and the stylesheet does nothing more, so line 2 gives `Opened from the ""Finance"" share` and lines 3-4 give `Opened from the ""Finance"" share;` and `read only`. Six of the 16 sample comments are wrong this way (lines 2, 3-4, 7-8, 11-12, 13, 18); line 23-24 would be a seventh (inferred).
- `Environment` is `stroom:meta('Type')`, empty in the sample.
- The parser writes two `comment` fields per record, one of them without a value. It works.

*Haiku's review* (`pass`, two non-blocking objections). Under Strict this is a gate.

- *True:* `Environment` comes from `stroom:meta('Type')` and "carries nothing".
- *Speculative:* that two comment values "would be joined with a space" if a record ever held both. The parser's alternation cannot give both.
- *False:* "the right ... comment". Six of the sixteen it was shown have doubled quotes.
- *Missed:* the doubled quotes, which is the draft's one real fault.
- *Verdict:* I would have failed it, or at least objected: "garbled" is among the things the review is asked to check.

**B (session 3493, 104,386 tokens). Grade: good.** Transform step, third answer. Comments clean, `HostName`, `Document`, `XXX`, `Environment` from metadata.

*Haiku's review* (`pass`, one non-blocking objection): the feed-name objection again, this time under `meaning`. Trivial. Verdict right.

**C (session 3768, 158,520 tokens). Grade: acceptable, at the lower end.** **From the exhaustion step, twice over**: three transform answers failed conformance; an `admit` answer passed; the review failed it; a second round of `admit` (a revision of the reviewed stylesheet) passed and the review passed that.

- **The comment keeps all its CSV quoting.** Line 1 gives `Description` = `"Routine access"` with the quotes; line 2 gives `"Opened from the ""Finance"" share"`; line 5 gives `"Removed, no longer needed"`. Thirteen of the 16 sample comments are wrong; only the three unquoted in the source (lines 6, 10, 14) are right.
- **`System/Name`, `Environment` and `Generator` are written as literally empty elements** (`<Name/>`, `<Environment/>`, `<Generator/>`). No event says what system it came from.
- User, workstation (`HostName`), action, file (`Object/Name`) and time are right. No `Unknown` is left in the final stylesheet.

*Haiku's review, turn 1* (`fail`; one blocking and three non-blocking objections). The candidate it judged is not in the pack.

- *Probably true:* the file "appears in no event", blocking; the description lost; an `Unknown` item that "only repeats the raw action code". This describes a typical exhaustion-step answer, and the revision's shape (file and description added) fits.
- *Odd:* "System/Name, System/Environment and Generator are empty in the events, though the stylesheet fills them from feed name and meta". The final stylesheet fills them from nothing.
- *Verdict:* right, if the events were as described.

*Haiku's review, turn 2* (`pass`, one note).

- *True:* the file is now `Object/Name`; the three source elements are still empty.
- *False:* "description carried correctly". Thirteen of sixteen carry CSV quoting.
- *Verdict:* too lenient. It checked that its own objection was answered and did not look again at what came back.

`findings.json` for C Strict: Gaps says "System/Name is empty in 20 of 20 events: give it a value" and the same for `Environment`. **Both true, and the first is a real catch** that no other mechanical check makes. The review summary is cut at "The findings say 20 of 20 eve…". Nothing tells the approver that the first candidate was failed, or why, beyond the reviewer's own phrase "Earlier blocking objection answered".

### 2.4 The parsers

All nine use one pattern with five comma-free fields and a comment that is either a quoted string with doubled quotes or the rest of the line. None would take a quoted file name holding a comma (inferred). A Strict and C Strict pin the time to three fraction digits and `Z`. A Lenient, A Standard, B Lenient and C Lenient anchor the pattern at the start of a line; the other five do not, so a stray fragment could be skipped silently (inferred). These are the same parsers as LF12-10-B's and none is worse.


## 3. FIXED_WIDTH

30 lines in fixed columns: a 14-digit time with no zone, a user, a subsystem (`TSO01`, `TSO02`, `BATCH1`, `CICS1`), `LOGON` or `LOGOFF`, `GRANTED` or `DENIED`, and a reason.
The sample held lines 1 to 24. Lines 25 to 30 were not shown; each is of a shape the sample holds.
Ten lines are denied logons: 3, 6, 9, 12, 15, 18, 21, 24, and 27 and 30 outside the sample.

All nine drafts write one `Authenticate` event per line, `Logon` or `Logoff`, with the user in both places and `Unexpected` for an action or result outside the known values.
All nine read the time as `yyyyMMddHHmmss` in the feed's zone, else UTC, which is all a stylesheet can do with a time that has no zone. In all nine corpora all 24 sample events have the record's own date and time with the year kept: line 3 (`20260921091618`) gives `2026-09-21T09:16:18.000Z`, line 24 gives `2026-09-21T09:29:40.000Z`. No feed zone was set, so the conversion to UTC is the identity; that the source really logs in UTC is an assumption nobody has confirmed.
Lines 25 to 30 follow the same logic (inferred, and the Gaps count of 30 events agrees).

They differ in the one thing that matters most in a logon feed, whether a denied logon says `Success` false, and in where the subsystem is written. All nine score 1.

**The parsers.** All nine are one line-anchored pattern, `^(\d{14})(\S+)\s+(\S+)\s+(\S+)\s+(\S+)\s+(.*)$` or a near variant; none is column-based. Each matches all 30 lines (inferred). A user id that fills its eight columns would run into the subsystem: `ALICEXYZTSO01` would be read as the user and every later field would shift by one, after which the stylesheet's test of action and result fails and the record is marked `Unexpected` (inferred). So such a record is flagged and not mistranslated, but it is not translated either. A Strict's variant uses `\s*`, which would cut such a line in an arbitrary place (inferred). LF12-10-B's Standard parser, with `([^ ]{1,8}) *`, was nearer to column-aware than any of these nine.

### 3.1 Lenient

**A (session 3263, 20,705 tokens). Grade: good.** Transform step, **first answer**: the only transform in these 24 drafts that passed at the first attempt, and the cheapest session of the 27.

- `Outcome/Success` is `true` for `GRANTED` and `false` for `DENIED`, with the reason as `Description`: line 3 gives `Success` false, `BAD PASSWORD`; line 6 gives `Success` false, `REVOKED`; line 5 (a logoff) gives `Success` true, `NORMAL END`. All 24 sample events are right.
- The subsystem is `Device/HostName` and `Generator`; the parser named the field `terminal`. `Device/Name` would be safer, since nothing says `CICS1` is a host name. `TypeId` is the raw action. `Environment` from metadata, empty.

**B (session 3494, 67,272 tokens). Grade: poor.** Transform step, third answer.

- **No `Success` element.** `Outcome` holds only `Description`, as `DENIED - BAD PASSWORD` or `GRANTED - PASSWORD OK`. The schema says of `Success`: "Can be omitted if true as this is the default." So lines 3, 6, 9, 12, 15, 18, 21 and 24 (and 27 and 30, inferred) are, as structured data, successful logons. A search for failed logons by `Success` false finds none in a feed where ten of thirty records are denials.
- Everything else is right: `HostName`, raw `TypeId`, user, time.
- I use the same judgement as the LF12-10-B review did for the same fault: a reader of one event sees `DENIED` in the text, but anyone counting is misled, and failed logons are this feed's main security content.

**C (session 3757, 40,041 tokens). Grade: poor.** Transform step, second answer. The same fault as B, with `DENIED: BAD PASSWORD` as the description; otherwise the same as B.

**What the approver reads.**

All three decision lines say "Awaiting review, scored 1.0". Accurate as far as it goes; **the same line and the same score stand over a good draft and two poor ones**, and under Lenient there is no review to tell them apart. The Gaps finding is the only thing that does.

`findings.json`, Gaps:

- B and C: "The field outcome says 10 records failed, but no event says Success is false." **True, exact (ten over the stream), and the single most useful sentence in these findings.** It is advice, so it stopped nothing.
- A: "The field result appears in no event (30 of 30 records hold it). Where it has no element of its own, keep it in a Data element." **False.** The result is in `Success`, as `true` or `false`. The check looks for the text `GRANTED` or `DENIED` and does not find it.
- All three: "The field time appears in no event (30 of 30 records hold it)." **False.** The time is `TimeCreated`, reformatted.
- All three: "System/Environment is empty ... give it a value." True of the events; the remedy is an invitation to invent.

So the good draft carries three Gaps findings, two of them false, and each poor draft carries three, one of them false. An approver who counts findings learns nothing; one who reads them must work out which to believe.

### 3.2 Standard

**A (session 3269, 107,760 tokens). Grade: acceptable.** Transform step, third answer.

- `Success` true or false and the reason, right on all 24. `HostName` and `Generator` from the subsystem (field named `system`). Raw `TypeId`.
- **`Environment` is the literal `Production`.** Nothing in the record, the feed or the question says so, and it reads as fact in every event. LF12-10-B's Standard draft for this feed did exactly the same.

*Haiku's review* (`pass`, no objections).

- *True:* "Success (DENIED to false) and reason text match the records". It also rebuts the two false Gaps findings: "they say time and outcome are in no event, though TimeCreated and Success hold them."
- *False:* "No skips, merges or invented values." `Production` is invented, in the stylesheet and in all 24 events it was shown.
- *Manufactured:* "the advisory findings cite 30 records, but there are 24".
- *Verdict:* right, but the one fault went past it, as it did in LF12-10-B.

`findings.json`: Gaps has the two false findings (time, outcome) and **nothing about `Environment`**, because `Production` is not empty. `LITERALS` is met with no findings, so a literal that no record supports passed that check too. The review summary is cut at "they say time and outcome ar…", in the middle of the sentence that corrects the Gaps findings.

**B (session 3503, 172,326 tokens). Grade: poor.** Final draft from the transform step; the first candidate was from `admit`.

What happened: three transform answers failed conformance; an `admit` answer passed; the review failed it; the one advice revision that Standard allows passed the checks at its second attempt; the review failed that too.

- **No `Success`**: `Outcome/Description` = `DENIED BAD PASSWORD` (line 3) and so on for all eight sample denials.
- **The subsystem is `Device/Location/Site`** and `Generator`. `CICS1` is not a site, and the event has no device.

*Haiku's review* (turn 1 `fail`, turn 2 `fail`).

- *True, both turns:* "Each record with result DENIED (3, 6, 9, 12, 15, 18, 21, 24) makes an event whose Outcome gives only a Description ... No event says Success is false." The eight records are exactly the sample's denials. Turn 2: "Earlier blocking objection not answered."
- *Wrong in a detail that may matter:* it calls `Success` an attribute both times ("set the Outcome Success attribute", `Success="false"`). In the schema it is a child element. See section 6.
- *Missed:* the site. The second summary says "user, site and type are carried over" as if it were right.
- *False:* "the Environment advice wrongly says time appears in no event": the right complaint about the wrong finding.
- *Verdict:* right both times.

**What the approver reads for B Standard.** The decision line is "Awaiting review, scored 1.0", **with no word that the review failed it twice**. C Strict's line does say so; under Standard the review is advice and the line is silent. `findings.json` shows `MODEL_REVIEW` as not met with the blocking objection in full, and Gaps says "The field result says 10 records failed, but no event says Success is false." Both are accurate; an approver who opens the findings is properly warned, one who reads only the decision line is not.

**C (session 3761, 209,719 tokens). Grade: acceptable.** **From the exhaustion step** (third `admit` answer, after three transform answers and two `admit` answers failed conformance).

- `Success` true or false with the reason: right on all 24. No `Unknown`.
- **The subsystem is `Device/Location/Site`** and `Generator`.
- `Environment` is `stroom:meta('Type')`, empty in the sample.

*Haiku's review* (`pass`, no objections).

- *True:* times, user, action, `Success` and reason; and "The checks' 'time and result lost' findings are wrong: they sit in TimeCreated and Success."
- *Missed:* the site (the summary lists "site" among the things that "are right") and `Environment` from the stream type.
- *Verdict:* defensible.

`findings.json`: the two false Gaps findings and the `Environment` one.

### 3.3 Strict

**A (session 3272, 88,899 tokens). Grade: acceptable.** Transform step, third answer; one review, passed.

- `Success` right on all 24, reason as `Description`, raw `TypeId`.
- **The subsystem is `Device/Location/Site`**; `Generator` is the feed name. `Environment` from metadata, empty.

*Haiku's review* (`pass`, two non-blocking objections).

- *True:* "Success is false for every DENIED record." On `Environment`: "The advisory asks for a value, but none is in the records, so any value would be invented. Leave it empty or get the value from the feed configuration." That is the correct answer to the Gaps wording. And: "The findings say time and result appear in no event. Time is kept in TimeCreated and result in Success ... so the findings misreport".
- *Missed:* the site; the summary says "site ... correct".
- *Overstated:* "time (including UTC conversion)". Nothing was converted; UTC was assumed.
- *Verdict:* right.

**B (session 3489, 249,374 tokens). Grade: acceptable.** Final draft from the transform step, third candidate; the first candidate was from `admit`. Three reviews: fail, fail, pass.

- `Success` true or false: right on all 24. Description `DENIED: BAD PASSWORD`.
- **`System/Name` and `Environment` are literally empty elements.** No event names its source system.
- **The subsystem is `Device/Location/Site`** and `Generator`.
- `TypeId` is `Logon` or `Logoff`, the label, not the record's `LOGON` or `LOGOFF`. Minor.

*Haiku's review, turn 1* (`fail`, two blocking objections and one non-blocking).

- *True and blocking:* denied logons with no `Success`.
- *Half false, and blocking:* "System/Name and Generator are filled with the feed name, and System/Environment with the pipeline name. Neither is in the record, so the events state a source system and environment that the data does not name." The pipeline name as `Environment` is a fair objection. The feed name as `System/Name` is the convention. **This objection is why the final draft has an empty `System/Name`**: turn 2's summary records the result with approval, "Name and Environment are now empty, not filled."
- *True, non-blocking:* "These look like terminal or subsystem identifiers, not sites".

*Turn 2* (`fail`): the `Success` objection "still stands". True. *Turn 3* (`pass`): "DENIED events now set Success false". True. It repeats the site objection, non-blocking, which is fair.

- *Verdict:* right at each turn. The review gate is the reason this draft has `Success`; it is also the reason it has no `System/Name`.

`findings.json`: Gaps says "System/Name is empty in 30 of 30 events: give it a value." **True**, and it contradicts what the reviewer asked for two turns earlier; the approver sees the Gaps line but not the objection that caused it. Gaps also has the false "time appears in no event".

**C (session 3750, 191,517 tokens). Grade: poor.** Transform step. Three reviews, all `fail`.

- **No `Success`** on any event; `Outcome/Description` = `DENIED: BAD PASSWORD`. Three candidates in a row had this fault.
- Otherwise sound: `Device/HostName` and `Generator` from the subsystem (field named `system`), raw `TypeId`, feed name as `System/Name`.

*Haiku's review* (three turns, each `fail` with the same blocking objection). **True each time**: "Each DENIED logon (records 3,6,9,12,15,18,21,24) still has Outcome with only Description 'DENIED: ...' and no Success=\"false\"." Each time it calls `Success` an attribute. Its remarks on `Environment` are sound ("would mean inventing one"). It adds each time that "The findings' counts are wrong (8 records are DENIED, not 10)": they are not wrong; ten is the stream.

**What the approver reads for C Strict.** The decision line is "Awaiting review, scored 1.0: the reviewing model still objected after 3 reviews; read its objections before you approve it". **Accurate and properly worded**; this is the new behaviour working. `findings.json` shows `MODEL_REVIEW` as a gate that is not met, with the blocking objection, and Gaps agrees with it. The one oddity is "scored 1.0" for a draft that failed a gate three times.

Whether a draft that failed the Strict review three times should be offered for approval at all is a fair question. On this evidence I think yes: it is one line away from good, the approver is told precisely what is wrong, and the alternative in LF12-10-B was a park that told the approver less.


## 4. The three runs compared

### 4.1 Does the same preset give the same quality each time?

| Feed | Lenient (A, B, C) | Standard (A, B, C) | Strict (A, B, C) | LF12-10-B (L, S, St) |
|---|---|---|---|---|
| CSV_MIXED | good, good, acceptable | acceptable, good, good | abandoned, parked, abandoned | good, good, parked |
| CSV_MULTILINE | good, good, good | good, good, acceptable | acceptable, good, acceptable | acceptable, acceptable, good |
| FIXED_WIDTH | good, poor, poor | acceptable, poor, acceptable | acceptable, acceptable, poor | acceptable, acceptable, poor |

**CSV_MIXED: narrow spread.** The six drafts are one translation. The two "acceptable" grades each rest on one line: where `Environment` comes from. Strict fails every time, for a reason that has nothing to do with the model.

**CSV_MULTILINE: moderate spread, and not by preset.** The structure is right in all nine. What varies is whether the comment is cleaned: seven of nine clean it fully, one half-cleans it (A Strict), one does not (C Strict). In LF12-10-B two of three did not. Lenient was the most consistent preset (three good), and Strict the least (acceptable, good, acceptable): the opposite of what the presets are for.

**FIXED_WIDTH: wide spread, and not by preset.** Every preset produced both a draft with correct outcomes and a poor one. Lenient gave the best draft of the nine (A) and two poor ones. Whether a denied logon gets `Success` false looks like the toss of a coin in the first answer: five of nine final drafts have it, and of those, one (B Strict) has it only because the review gate insisted twice.

So the preset does not predict quality. Across the 24 drafts: Lenient 6 good, 1 acceptable, 2 poor; Standard 4 good, 4 acceptable, 1 poor; Strict (six drafts) 1 good, 4 acceptable, 1 poor, plus three sessions with no draft. Stricter presets cost more (FIXED_WIDTH: 20,705 to 67,272 tokens under Lenient, 107,760 to 209,719 under Standard, 88,899 to 249,374 under Strict) and did not produce better drafts in these feeds.

### 4.2 Do scores track quality?

No.

- **Same score, different quality.** All nine FIXED_WIDTH drafts score 1.0: one good, four acceptable, four poor. All nine CSV_MULTILINE drafts score 1.0: six good, three acceptable, among them one with stray quotes in 13 of 16 comments and no system name.
- **Lower score, no lower quality.** The six CSV_MIXED drafts all score 0.987, lower than every FIXED_WIDTH draft, and none of them is poor. The 0.013 is the header line.
- **Same score, alike?** Within CSV_MIXED, yes: the six are nearly the same stylesheet. Within the other two feeds, no.

The score measures whether the checks were met over the sample. None of the faults found here moves it: `Success` missing, `Production`, `UTC`, `Raw Events`, a site for a subsystem, CSV quotes, an empty `System/Name`.

### 4.3 Compared with LF12-10-B

- **CSV_MIXED:** unchanged. Good drafts under Lenient and Standard, none under Strict.
- **CSV_MULTILINE:** better. Seven of nine clean the comments, against one of three; none quotes the `Z`, against one of three; none writes the workstation as a site, against one of three.
- **FIXED_WIDTH:** the same picture seen three times. LF12-10-B's one poor draft (Strict, no `Success`) was not bad luck: the fault turns up in four of nine drafts and in every preset. LF12-10-B's `Production` (Standard) turns up again in the same preset in run A. The subsystem written as a site is in five of nine.
- **The review and Gaps:** the review's `fail` verdicts are again its best work (section 5). In LF12-10-B it passed a second FIXED_WIDTH Strict candidate that still lacked `Success`; here it held its ground in all three sessions where the fault recurred, which is an improvement, probably owed to the reviewer now seeing its earlier objections.


## 5. Haiku's review and the Gaps check, across these feeds

### 5.1 The review

| Session | Verdicts | Right? | True objections | False, trivial or manufactured | Real faults missed |
|---|---|---|---|---|---|
| CSV_MIXED A Standard | pass | yes | pipeline name as `Environment` and `Generator` | "the right time" | quoted `Z` |
| CSV_MIXED B Standard | pass | yes | none needed | "the one unconsumed input line" | none |
| CSV_MIXED C Standard | pass | yes | `Environment` empty | "confirm [the unconsumed line] held no record data" | none |
| CSV_MULTILINE A Standard | pass | yes | none | feed name as `System/Name` called invented | comment in `Outcome/Description` |
| CSV_MULTILINE B Standard | pass | yes | `Generator` is the workstation | "20 of 20 events, but there are 16" | none |
| CSV_MULTILINE C Standard | pass | yes | `UTC` as `Environment` | none | none |
| CSV_MULTILINE A Strict | pass | **no** | `Environment` from the stream type | two comment values "would be joined" | doubled quotes in 6 of 16 comments |
| CSV_MULTILINE B Strict | pass | yes | none needed | feed name as `System/Name` | none |
| CSV_MULTILINE C Strict | fail, pass | yes, **too lenient** | file dropped (turn 1); empty source elements | "description carried correctly" | CSV quoting in 13 of 16 comments |
| FIXED_WIDTH A Standard | pass | yes | rebuts two false Gaps findings | "No ... invented values" | `Production` |
| FIXED_WIDTH B Standard | fail, fail | yes | no `Success` on eight denials, twice | `Success` called an attribute | subsystem as site |
| FIXED_WIDTH C Standard | pass | yes | rebuts two false Gaps findings | none | subsystem as site |
| FIXED_WIDTH A Strict | pass | yes | "any value would be invented" for `Environment` | "including UTC conversion" | subsystem as site |
| FIXED_WIDTH B Strict | fail, fail, pass | yes | no `Success`, twice; subsystem as site | feed name as `System/Name`, **blocking** | none |
| FIXED_WIDTH C Strict | fail, fail, fail | yes | no `Success`, three times | "8 records are DENIED, not 10"; attribute | none |

What this shows:

- **Every `fail` verdict was right.** Eight `fail` verdicts in four sessions; seven concern the missing `Success` and are exactly right in the records they name, and the eighth (a dropped file) is consistent with the revision that followed. No draft was failed without cause.
- **It no longer gives way.** In LF12-10-B it passed a second candidate that still lacked `Success`. Here it repeated the objection until it was answered (B Strict) or the tries ran out (B Standard, C Strict).
- **It checks its own objection and not the rest.** CSV_MULTILINE C Strict: the revision answered "file dropped", and the second review passed it without noticing that every quoted comment kept its quotes.
- **It is weak on text.** Two reviews called comments correct that carried CSV quoting (A Strict, C Strict). One called a comment in `Outcome/Description` a matching description.
- **It is inconsistent about the site.** Five drafts write a subsystem as a site. Two reviews objected (both in B Strict); the reviews of three other drafts (A Strict, B Standard, C Standard) listed "site" among the things that are right.
- **It still objects to the feed name**, three times, and once as blocking, where it did harm (B Strict's empty `System/Name`).
- **It misses invented constants unless they look odd.** It caught `UTC` and the pipeline name; it missed `Production`, for the second run in a row.
- **It argues with the findings' counts.** Reviews in seven sessions tell the approver that the findings' figures are wrong (30 against 24 records, 10 against 8 denials, 20 against 16 events). They are counts of the stream.

### 5.2 The Gaps check

| Finding | Times | True? | Comment |
|---|---|---|---|
| "The field X says 10 records failed, but no event says Success is false" | 4 (FIXED_WIDTH B Lenient, B Standard, C Lenient, C Strict) | **true, 4 of 4** | Fired on exactly the four poor drafts and on no other. No false alarm, no miss. |
| "System/Name is empty" | 2 (CSV_MULTILINE C Strict, FIXED_WIDTH B Strict) | **true, 2 of 2** | A real catch both times. |
| "System/Environment is empty ... give it a value" | 21 of 24 drafts | true of the events | The remedy invites invention. The three drafts without the finding are the three that wrote `Raw Events`, `UTC` and `Production`. |
| "The field time appears in no event" | 9 (every FIXED_WIDTH draft) | **false, 9 of 9** | The time is `TimeCreated`, reformatted. |
| "The field result/outcome appears in no event" | 4 (FIXED_WIDTH A Lenient, A Standard, A Strict, C Standard) | **false, 4 of 4** | The result is `Success`. Fired on four of the five drafts that got the outcome right. |

Gaps did not report an unknown share anywhere, correctly: no draft here writes a marked `Unknown`.

The check's best finding and its worst are about the same field. A draft that writes `Success` properly, and keeps only the reason as text, is told its result "appears in no event" and should go in a `Data` element; a draft that leaves `Success` out and writes `DENIED: BAD PASSWORD` as text gets the true finding. So every FIXED_WIDTH draft but one carries a Gaps finding about the result, and the approver has to know which wording is the serious one.

### 5.3 Is what the approver reads accurate?

- **The decision line** is accurate but thin. It carries the review's failure under Strict (C Strict) and not under Standard (B Standard). It prints scores to sixteen digits. It never says a draft came from the exhaustion step.
- **`findings.json`** is accurate about the review. Objections are shown whole, whole-translation objections are no longer dropped, and "not met" is shown where the review failed. Four review summaries are still cut mid-sentence (CSV_MULTILINE A Standard and C Strict, FIXED_WIDTH A Standard and A Strict), once in the middle of the sentence that corrects a false finding.
- **The misleading parts** are the `COVERAGE` line about the header (six drafts), the two false Gaps findings (thirteen instances), and the reviewer's quarrel with the counts (seven sessions).
- **What nothing tells the approver:** that the subsystem is written as a site (three of five drafts with it have no objection), that comments keep CSV quoting (two drafts), that `Production` and `Raw Events` are invented (no check and no review), that the time pattern quotes the `Z` (two drafts), and that the source's time zone was assumed to be UTC (nine drafts).


## 6. Recurring faults, and what would fix them

**1. The header line defeats both Strict gates (CSV_MIXED Strict, three of three runs; LF12-10-A and B before).**

- Evidence: section 1.3. Coverage 0.9244 for the parser that passes in the other presets; yield 0.8333 for a stylesheet that declares the header skipped.
- Change the coverage check so that text captured into a Data Splitter variable and used as a field name counts as read. At the least, change its finding to say "line 1 was used as headings" where that is the case, which would also stop the manufactured review objections in the Standard sessions.
- Change the yield check so that a record with a `Skipped` marker and a reason counts as accounted for, and show the approver the skips and their reasons. A skipped header is then visible and not a failure.
- Until then, under Strict, a stream this small cannot be learned, and the report should say so plainly in place of "Couldn't write the parser".
- Correct the report's sentence "What it wrote was judged on all of them", or judge the gates on the stream: the deciding scores here are the sample's.

**2. Denied logons without `Success` false (FIXED_WIDTH, four of nine drafts, in every preset; LF12-10-B Strict before).**

- Evidence: sections 3.1 to 3.3. The Gaps finding caught all four and nothing else.
- **Make that one Gaps finding a gate in every preset**, and feed it back to the model as a shortfall with the records named, in the transform step and in `admit`. On this evidence it has no false alarms (4 of 4 true, silent on the 5 correct drafts). This single change would move B Lenient, C Lenient, B Standard and C Strict from poor towards good, and would have saved the three review rounds of C Strict.
- Add to the transform prompt that a record which says an action failed, was denied or was refused must write `Outcome/Success` false, and that the result must not be left only in `Description`.
- **Have the reviewer name the element correctly.** Every one of its `Success` objections says "attribute" and `Success="false"`. In the schema `Success` is a child element of `Outcome`. In all three sessions where this objection was sent back, the first revised answer failed conformance every time (B Standard turn 8; B Strict turns 8, 9 and 12; C Strict turns 7 and 10), and in four of the five rounds the answer that then passed had no `Success`; only B Strict's last round kept it. The refused answers are not in the pack, so this is inferred, but the pattern fits a model that did as it was told, wrote an attribute, was refused by the schema, and took it out again. The review prompt should say that objections must name elements as the schema has them, or the flow should attach the schema's fragment for `Outcome` to an outcome objection.

**3. The first transform answer fails conformance almost every time (23 of 24 drafted sessions; 55 conformance refusals in all, counting `admit` and the rounds after a review).**

- Evidence: every `turns.txt` except FIXED_WIDTH A Lenient. Six sessions used all three transform tries on conformance and fell through to `admit`, which in these feeds is then simply a fourth try, at two to three times the cost (CSV_MULTILINE B Standard, 191,132 tokens for a draft no better than A's at 56,545).
- The refused answers are not in the pack, so I cannot say what the shortfall is. It is clearly systematic, since it happens on the simplest feed with no outcome at all (CSV_MIXED). The most useful next step is to tabulate the conformance messages of first answers across the run; a recurring message belongs in the prompt as a worked example.
- Record in the decision line when a draft came from `admit`. Here those drafts are ordinary stylesheets, but the approver cannot tell that without reading the stylesheet.

**4. `Environment` is guessed (10 of 24 drafts use something other than `stroom:meta('Environment')`).**

- Evidence: the pipeline name (CSV_MIXED A Standard, CSV_MULTILINE A and C Lenient), the stream type (CSV_MIXED C Lenient, visible as `Raw Events`; CSV_MULTILINE A Strict; FIXED_WIDTH C Standard), the literal `Production` (FIXED_WIDTH A Standard), a fallback to `UTC` (CSV_MULTILINE C Standard), a literally empty element (CSV_MULTILINE C Strict, FIXED_WIDTH B Strict).
- State in the transform prompt exactly what to write: `stroom:meta('Environment')` and nothing else, or omit the element. The model has no way to know, and guesses differently each run.
- **Reword the Gaps finding.** "Give it a value" rewards the guess: the three drafts with a visibly invented value are the three the check passes clean. It should say that the environment comes from the feed's configuration and must not be taken from the pipeline, the stream type or a constant, and it should flag an `Environment` that equals the pipeline name, the stream type, the zone or a literal in the stylesheet.
- The `LITERALS` check passed `Production`. A literal text node in `Environment`, `System/Name` or `Generator` is worth a finding of its own.

**5. A subsystem or terminal written as a site (FIXED_WIDTH, five of nine).**

- Evidence: A Strict, B Standard, B Strict, C Standard (parser field named `place`). The drafts whose parser named the field `terminal` or `system` (A Lenient, A Standard, C Strict) wrote `HostName`. The exception is B and C Lenient, which named it `place` and still wrote `HostName`.
- The name chosen in the parser step usually decides the element chosen in the transform step. Tell the parser prompt to name a field for what its values look like and never `place` unless the values are places; and tell the transform prompt that an identifier such as `TSO01` or `WS02` is a device (`Device/Name`), and that `Location/Site` is for a named physical place.
- Tell the reviewer the same. It accepted "site" in three sessions and questioned it in one.

**6. CSV quoting left in free text (CSV_MULTILINE, two of nine; LF12-10-B, two of three).**

- Evidence: A Strict (doubled quotes, 6 of 16), C Strict (all quoting, 13 of 16). Both passed the review as a gate.
- A mechanical check is easy and exact: a value written to an event that begins and ends with a double quote, or holds `""`, where the parser's field does too. Add it to Gaps as "text carries the source's quoting".
- Better, say in the parser prompt that a quoted CSV field should be captured without its wrapping quotes, and in the transform prompt that doubled quotes are un-doubled.

**7. False and noisy findings put in front of the approver.**

- Gaps "field appears in no event" for a time that became `TimeCreated` (9 of 9 FIXED_WIDTH drafts) and for a result that became `Success` (4 of 9). The check should treat a field as used when the stylesheet reads it into any element, not only when its text survives; at the least it should exempt the field read by `stroom:format-date` and any field tested to produce `Success`.
- The findings count the stream; the reviewer sees the sample and reports a discrepancy in seven sessions. Tell the reviewer that findings are counted over the whole stream of N records, of which it is shown M.
- Review summaries are still cut in the stored findings. Store them whole.
- The feed name as `System/Name` is still objected to (three reviews, once blocking, once with the result that `System/Name` was emptied). Say in the review prompt that `System/Name` and `Generator` from the feed name are the convention and not an invention.

**8. The `Z` quoted in the time pattern (CSV_MIXED A Lenient and A Standard; none in CSV_MULTILINE).**

- Rarer than in LF12-10-B (two of fifteen drafts with a `Z` in the record, against one of five drafts there, and the one stylesheet kept from its parked session). Still invisible to `TIMES` and to the review, which called the time right.
- `TIMES` should flag a pattern holding `'Z'` in quotes where the record's value ends in `Z`.

**9. The decision line under-reports.**

- A draft whose advisory review failed twice reads "Awaiting review, scored 1.0" (FIXED_WIDTH B Standard). Carry the review's verdict into the line under Standard as it is under Strict.
- Round the score, and where it is below 1 say which check took the difference.
