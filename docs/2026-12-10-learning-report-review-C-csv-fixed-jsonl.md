# Run LF12-10-A, review C: CSV_MIXED, CSV_MULTILINE, FIXED_WIDTH, RECORDS_JSONL

10 December 2026

## 0. What was reviewed, and how

Twelve learning sessions by Claude Haiku: four feeds, each under the Lenient, Standard and Strict presets.
None was served. Each is judged from `corpus.jsonl` (what the draft wrote for the sample) and from the logic of `transform.xsl` and `parser.xml` against the whole of `input.txt`.
Where a line of `input.txt` was not in the sample, what the draft would do with it is **inferred** and marked so.
Parser patterns were also tried outside Stroom against a few made-up lines; those results come from another regular expression engine, not Data Splitter, and are marked "tried outside Stroom".
Line numbers are lines of `input.txt`.
Grades follow section 1 of the LF18N review: **good** (a developer would change little), **acceptable** (meaning right, but information lost to free text, a minor field wrong, or a fragile parser), **poor** (records lost, or an analyst would be misled).

I also read the Learning Flow source, read-only, to confirm what three checks do (the chain check, the yield scorer and the coverage finding). Those references are given where used.

### Grades at a glance

| Feed | Lenient | Standard | Strict |
|---|---|---|---|
| CSV_MIXED | **good** | **good** (pipeline name as `Environment`; `System/Name` empty in the sample) | **PARKED**; the refused stylesheet was right, the check was wrong |
| CSV_MULTILINE | **acceptable** (time pattern ignores the `Z`) | **good** | **good** (second session; did not do what the person is said to have asked, and was right not to) |
| FIXED_WIDTH | **acceptable** (subsystem written as a site, generator made up) | **acceptable** (subsystem written as a room) | **good** |
| RECORDS_JSONL | **PARKED** at the chain | **PARKED** at the chain | **PARKED** at the chain |

No draft in these four feeds came from the exhaustion step. The only `admit` turns are in CSV_MIXED Strict (five, all refused) and none of them produced a draft.

Haiku's review exists for five sessions. Its verdict (`pass`) was right in all five. It found the one real fault that mattered (FIXED_WIDTH Standard, a subsystem written as a room) and one other true fault (pipeline name as `Environment`, twice). It raised no false blocking objection. Its weaknesses are that it reviews only what it is shown (it never sees the parser or the lines outside the sample), and that the two most useful feed-wide remarks it made were thrown away by the filter that writes `findings.json`.


## 1. CSV_MIXED

Seven lines: a header (`dt,who,where,what`, line 1) and six records, `logon` or `logoff` with a user and a place (lines 2 to 7).
The sample was 231 of 274 bytes: line 1 and lines 2 to 6. Line 7 (`fred,office,logon`) was not shown.

### 1.1 Lenient (session 2218, awaiting review)

**Grade: good.** Not from the exhaustion step.

- Lines 2 to 6 each give one `Authenticate` event, `Logon` or `Logoff`, with the right time (`2020-06-17T08:00:00.000Z` for line 2), the user in both `EventSource/User` and `Authenticate/User`, and the place in `Device/Location/Site` (`warehouse`, `office`, `shop`), which is the right home for it.
- No `Outcome` is written, correctly: the record states none.
- Any other `what` gives an `Unexpected` marker with the value. Line 7 becomes a `Logon` for `fred` at `office` (inferred).
- `TypeId` holds the label `Logon`/`Logoff`, not the raw `logon`/`logoff`. The same small loss was noted for this feed in LF18N.
- `Environment` is `stroom:meta('Environment')`, empty in every sample event. Honest, but an empty mandatory element.
- The time pattern `yyyy-MM-dd'T'HH:mm:ss.SSSX` reads the `Z` as an offset. Right. It requires exactly three fraction digits.
- **Parser.** The header is read into a variable and its names become the field names (`$heading$1`), which is idiomatic. The data rows, though, must match `^(\d{4}-\d{2}-\d{2}T[^,]+),([^,]+),([^,]+),([^,]+)$`: a row with an empty field, a fifth column or a quoted comma does not match and never reaches the stylesheet, so its `Unexpected` marker cannot fire for it (inferred). The Standard parser is the better one.

**findings.json.** `COVERAGE` (advice, met) says "The split consumed 6 of 7 lines ... the rest of the input was discarded ... Lines not consumed: 1". This is misleading: line 1 is the header and it was used, as the names of every field. Nothing was discarded. This one finding is the root of the Strict park below.

### 1.2 Standard (session 2227, awaiting review)

**Grade: good**, with two things for the approver to fix. Not from the exhaustion step.

- Same five events, same correctness on time, user, site, action; `TypeId` keeps the raw `logon`/`logoff`, which is better than Lenient.
- **`Environment` is `stroom:meta('Pipeline')`.** A pipeline name is not an environment. Empty in the sample, wrong once it has a value.
- **`System/Name` and `Generator` are empty in every sample event.** The stylesheet uses `stroom:feed-name()`; the Lenient draft's `stroom:meta('Feed')` gave `LF12-10-A-CSV_MIXED-EVENTS` for the same stream. So the function returned nothing where the draft was run. `Name` is mandatory in the schema (`minOccurs="1"`), and conformance passed an empty one. I infer this is the learning harness not answering `feed-name()` rather than the draft being wrong (the literals check itself recommends `stroom:feed-name()`), but the approver is shown events with no system name and cannot tell which.
- **Parser.** `split delimiter=","` under a header variable: generic, keeps any number of columns, no pattern to fall out of. The best of the three. It does not handle a quoted comma, which this feed does not show.
- Line 7: a `Logon` for `fred` (inferred).

**Haiku's review** (verdict `pass`, two non-blocking objections).

- *True:* that `Environment` comes from the pipeline name. It filed this under "invented", bundled with `Name` and `Generator`.
- *False or trivial:* (a) that `System/Name` and `Generator` from the feed name are "invented": naming the system after the feed is the convention, and `Name` is mandatory. (b) Its first objection, "one line (17 characters) not consumed ... confirm it is not a record that produced no event". The line is the header. The reviewer could not see it and was right to be cautious, but the worry was manufactured by the coverage finding.
- *Missed:* that the events it was shown have an **empty** mandatory `System/Name`. It noticed the emptiness ("They are empty in this sample") and drew the opposite conclusion, worrying about what would appear once they were filled. It also says "All five records" without saying that one line of the stream was never shown.
- *Verdict:* right.

**findings.json.** Three things mislead.

1. The same `COVERAGE` text as Lenient, here shown as a met gate.
2. "1 objection was left out: it named a record or an event that was not shown, had no category, or said nothing." The objection left out is the one about the unconsumed line, which Haiku gave as record 0, event 0 because it is about the stream, not one record. So the approver sees the coverage finding and not the reviewer's remark about it.
3. The review's summary is cut mid-sentence ("... which come from stream metadata rather than th…").

### 1.3 Strict (session 2223, PARKED, 340,797 tokens)

**Why it parked.** Two gates that cannot both be met on this sample.

1. Turn 2: the parser was the Standard one (header into a variable). Coverage scored 0.924 (250 of 267 characters; the 17 missing are the header) and Strict wants 1. Refused.
2. Turn 3: to reach coverage 1 Haiku made the header a record as well (`<data name="heading" value="$1"/>` four times). Coverage 1, passed.
3. Turns 4 to 8 (transform) and 9 to 13 (`admit`): every stylesheet wrote five events and one declared skip for six records. Yield 5/6 = 0.833 against a gate of 0.9. Refused ten times, then parked with `STEP_SPENT` at `admit`.

**Was the refused stylesheet right? Yes.** `last-refused-transform.xsl`:

- Writes `<Skipped xmlns="learningflow:skips" reason="column heading row"/>` for the record that holds `heading` fields. That is exactly what the transform prompt tells the model to do with a header line.
- Writes the same correct `Authenticate` `Logon`/`Logoff` events as the other two presets for lines 2 to 6, raw `TypeId`, site in `Device/Location/Site`, time pattern with `XXX`. Line 7 would be a `Logon` (inferred).
- `Unexpected` for any other `what`.
- Its own comment states the position accurately: "No record kind in this feed is untranslatable ... the column heading row is a deliberate skip. No Unknown admission is added." Haiku held that line through five `admit` turns and did not invent an event for the header to get through. That is the right behaviour and it cost the session.
- One fault: `Environment` is `stroom:meta('Type')`, the stream type. Wrong, and minor.

I would grade this stylesheet **good**. With the Standard parser it would be the best of the three CSV_MIXED drafts.

**Was the check right? No.** Three separate things are wrong, and each alone would have avoided the park.

- **Coverage counts a header read into a variable as unconsumed.** `InputCoverageScorer` scores what reaches the output; a heading that becomes field names does reach it, as every `name` attribute. At a threshold of 1 this refuses the idiomatic Stroom CSV parser and pushes the model to the worse design.
- **Yield counts a declared skip as a missing event** (`YieldScorer.skipped`: "a declared skip is not an event, so it counts against yield"). That is defensible on a long stream. On a six-record sample one header is 17% and no stylesheet can pass.
- **The yield gate was judged on a 231-byte sample.** One record is worth 17 points. A threshold of 0.9 is not meaningful at that size.

And the flow then handled it badly:

- The same score, 0.8333, came back ten times. Nothing noticed that the answers were not changing the number.
- A yield shortfall made wholly of declared skips was sent to the exhaustion step, which exists for records that cannot be translated. There were none.
- The message the model got says "Do not make up events for records that are not [events]: the expected yield is set for this feed, and a person can lower it." So the model was told the truth, that it could not fix this, and was then asked nine more times.
- 340,797 tokens, against 39,623 (Lenient) and 48,286 (Standard) for the same feed.

`report.json` is honest about the cause ("it finds too few or too many records", "Every answer fell short the same way, so more tries may not help"), but its suggestions (leave the AI a note, answer the step yourself) do not include the one that works: lower the expected yield or accept the declared skip.


## 2. CSV_MULTILINE

26 lines, 20 records. Six fields: time, user, workstation, `VIEW` or `DELETE`, a file name with spaces, and a comment that may be quoted, may hold doubled quotes (`""Finance""`) and may run over two lines (lines 3-4, 7-8, 11-12, 15-16, 19-20, 23-24).
The sample held 16 records: lines 1 to 21. Lines 22, 23-24, 25 and 26 were not shown; each is of a shape the sample holds.

All three drafts get the hard part right. Every record is one event; the two-line comments stay whole with their line break; the wrapping quotes are removed and `""` becomes `"`. Line 2 gives `Opened from the "Finance" share`; lines 3-4 give `Opened from the "Finance" share;` then a newline then `read only`; line 6 (unquoted) gives `Routine access`. `VIEW` becomes `View/Document`, `DELETE` becomes `Delete/Document`, the workstation is `Device/HostName`, `TypeId` is the raw code, and any other action gives `Unexpected`. No outcome is claimed. Lines 22 to 26 become two `View`s, a two-line `View` and a `Delete` (inferred; tried outside Stroom, each parser cuts all 20 records and consumes all 1,720 characters).

### 2.1 Lenient (session 2216, awaiting review)

**Grade: acceptable.** Not from the exhaustion step.

- **The time pattern treats the `Z` as decoration.** `stroom:format-date($time, 'yyyy-MM-dd''T''HH:mm:ss.SSS''Z''', $zone)` quotes the `Z`, so the time is read as a local time in `$zone`. In the sample `ResolvedTimeZone` is empty, `$zone` is `UTC`, and every time is right. If the feed or stream is ever given a zone (for example `Europe/London`), every event from this feed moves by the offset although the record says UTC (inferred). The Standard and Strict drafts use `X`/`XXX` and are right whatever the zone. No check caught this and, under Lenient, no review looked.
- The file name is written as `Document/Title`, with the comment in `Document/Description` before it. Valid, and `Title` is defensible; `Name` (Standard, Strict) or `File/Path` is what a developer would more likely choose.
- **Parser.** One regex per record, with the time pinned to `\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z`. A time without milliseconds does not match. A file name with a quoted comma, or an unquoted comment holding a quote (`said "no" twice`), is cut short and leaves a remainder (tried outside Stroom).

**findings.json.** Nothing misleading; nothing said. Four checks, all met, no findings.

### 2.2 Standard (session 2214, awaiting review)

**Grade: good.** Not from the exhaustion step. Passed on the second transform answer.

- Everything in the shared paragraph above, with `Document/Name` and `Description`, and the time read with `X`.
- `Environment` is `stroom:meta('Pipeline')`. Empty in the sample; wrong once filled.
- **Parser.** The most tolerant of the three: fields are `[^,\n]+`, the comment is quoted-or-rest-of-line. It keeps an unquoted comment that holds a quote. It does not handle a quoted comma in the file name or an empty field (tried outside Stroom).

**Haiku's review** (verdict `pass`, one non-blocking objection).

- *True:* `Environment` is filled from the pipeline name, "a pipeline name is not an environment". Correctly categorised as non-blocking, and correctly worded here (better than in CSV_MIXED, where the same fault was called "invented").
- *False or trivial:* none.
- *Missed:* nothing that matters in the events. It says "All 16 records" without saying that four records of the stream were not shown, and it does not see the parser, so it cannot comment on the comma and empty-field cases.
- *Verdict:* right.

**findings.json.** Accurate. The one objection is carried through whole.

### 2.3 Strict (session 2333, awaiting review; second session, after a person rejected the first draft)

**Grade: good.** Not from the exhaustion step.

- The same correct events as Standard: `Document/Name`, `Description` with quotes unwrapped and un-doubled, time read with `XXX`, `Environment` from `stroom:meta('Environment')` (empty), `Generator` the feed name.
- **Parser.** As Standard but the unquoted comment is `[^"\n]*`, so an unquoted comment that holds a quote does not match (tried outside Stroom). Slightly more fragile than Standard's.

**The revision.** The pack does not hold the person's note or the first draft, so I can judge this only from the reviewer's summary, which says: "Inner quotes such as "Finance" are record content and must stay; stripping every quote, as the admin asked, would garble them."

- If that paraphrase is fair, the person asked for every quote to be removed and the revision did not do it. Its `Description` for line 2 is `Opened from the "Finance" share`.
- **On the data, Haiku is right and the request was wrong.** `"Opened from the ""Finance"" share"` is a CSV-quoted field whose content is `Opened from the "Finance" share`. Removing the inner quotes would change what the user wrote. A careful developer would have done what this draft does and told the requester why.
- **On process, this is not good enough.** The draft's output is, as far as I can see, the same as the Standard draft's. So a person rejected a draft, asked for a change, and has been handed something that does not make the change, with the reason given in one sentence at the end of a review summary and nowhere else. See the findings note below for what the approver actually sees of that sentence.

**Haiku's review** (verdict `pass`, no objections).

- *True:* its summary is accurate on every point: one event per record, line breaks kept, wrapping and doubled quotes handled.
- *False or trivial:* nothing.
- *Missed:* it had a material thing to say, that the draft departs from the person's instruction, and it said it in the summary instead of raising it as an objection. A departure from a reviser's instruction should be an objection of its own (non-blocking here, since the departure is right), so that it is stored, shown and counted. It also does not mention the empty `Environment` that it raised under Standard.
- *Verdict:* right. A `fail` for not following the instruction would have been worse: it would have gated a correct translation on an instruction that damages data.

**findings.json.** Eight checks, all met, and one misleading thing: the review's summary is cut at "stripping every quote, as the admi…". The cut removes the end of the only sentence that tells the approver their instruction was not followed. `QUALITY` and `RULES` say nothing, which is fair.


## 3. FIXED_WIDTH

30 lines in fixed columns: a 14-digit time with no zone, a user (8 columns), a subsystem (`TSO01`, `TSO02`, `BATCH1`, `CICS1`), `LOGON` or `LOGOFF`, `GRANTED` or `DENIED`, and a reason (`PASSWORD OK`, `BAD PASSWORD`, `REVOKED`, `NORMAL END`).
The sample held lines 1 to 24. Lines 25 to 30 were not shown; each is of a shape the sample holds.

All three drafts get the events right. Each line is one `Authenticate` event, `Logon` or `Logoff`, with the user in both places, `Outcome/Success` from `GRANTED`/`DENIED`, and the reason text in `Outcome/Description`. Line 3 (`CAROL ... DENIED BAD PASSWORD`) is a failed logon; line 6 (`FRANK ... DENIED REVOKED`) is a failed logon with `REVOKED`; line 5 (`ERIN ... LOGOFF GRANTED NORMAL END`) is a logoff. `TypeId` is the raw `LOGON`/`LOGOFF`. An action or result outside the four known values gives `Unexpected`. Lines 25 to 30 become four logons (two failed) and a logoff, correctly (inferred).

Common to all three:

- **Time zone.** `yyyyMMddHHmmss` read in `ResolvedTimeZone`, else UTC. The record has no zone, so this is the only thing a stylesheet can do; whether `09:15:00` is UTC is a question for the feed's owner. Every sample time is written with `Z`.
- **No `Outcome/Reason`.** The schema has `IncorrectUsernameOrPassword` and `AccountLocked`. A developer might add the first for `BAD PASSWORD`; `REVOKED` as `AccountLocked` is an interpretation. The text is kept in `Description`, so nothing is lost. Not a fault.
- **None of the parsers is column-based**, as in LF18N. All three split on runs of whitespace. Tried outside Stroom: a user id that fills its eight columns (`ALICEXXXTSO01`) shifts every field by one, and the stylesheet then reports `Unexpected action: GRANTED`, so the record is flagged rather than mistranslated, which is acceptable. A line with no reason and no trailing space fails the pattern in all three and would be lost in the parser. In Lenient and Standard a blank user fails the pattern; in Strict (`\s*` after the time) it shifts the fields instead.

### 3.1 Lenient (session 2221, awaiting review)

**Grade: acceptable.** Not from the exhaustion step.

- **The subsystem is written as `Device/Location/Site`** (`TSO01`, `CICS1`, `BATCH1`). These are mainframe subsystem or terminal identifiers, not sites. An analyst filtering by site gets nonsense, and the event has no device name.
- **`Generator` is made up**: `replace(place, '[0-9]+$', '')`, giving `TSO`, `CICS`, `BATCH`. Plausible, and nothing in the record says so. It is the kind of small invention the transform prompt forbids.
- Everything else as the shared paragraph.

**findings.json.** Four checks met, no findings. Nothing misleading, and nothing that would tell an approver about the two points above.

### 3.2 Standard (session 2215, awaiting review)

**Grade: acceptable.** Not from the exhaustion step.

- **The subsystem is written as `Device/Location/Room`** and again as `Generator`. `TSO01` is not a room. The field is named `place` by the parser, which is where the idea comes from; nothing in the data says it is a physical place.
- Everything else as the shared paragraph.

**Haiku's review** (verdict `pass`, two non-blocking objections).

- *True:* both.
  - "The record's 'place' (e.g. TSO01, BATCH1, CICS1) is written as Device/Location/Room and as Generator. It is a terminal or system identifier, not shown to be a physical room." This is the real fault of the draft, found and described correctly.
  - "The records carry no timezone. The translation labels each time 'Z' ... confirm this for the feed." True, and exactly the question a person needs to be asked. It is not a fault of the stylesheet.
- *False or trivial:* none.
- *Missed:* nothing in the events. It does not see the parser. It says "all 24 records" without saying six were not shown.
- *Verdict:* right for an advisory review. Had this been Strict, the room objection would have deserved `blocking: true`: the device is one of the things an event must get right, and the Strict session shows the fix is one element (`Device/Name`).

**findings.json.** One misleading thing, and it is the same as in CSV_MIXED: "1 objection was left out: it named a record or an event that was not shown ...". The one left out is the time zone objection, given as record 0, event 0 because it applies to every record. The approver is shown the room objection and not the zone one. The summary still says "Check the timezone assumption", so a careful reader will ask; but the objection itself, with the reason, is gone.

### 3.3 Strict (session 2211, awaiting review)

**Grade: good.** Not from the exhaustion step.

- The subsystem is `Device/Name` and the parser names the field `system`, not `place`. `Generator` is the feed name. This is what a developer would write. The difference from the other two drafts starts with the field name the parser chose.
- Everything else as the shared paragraph.

**Haiku's review** (verdict `pass`, one non-blocking objection).

- *True:* the time zone objection, here given as record 1, event 1, so it survived into `findings.json`.
- *False or trivial:* none.
- *Missed:* nothing that matters.
- *Verdict:* right.

**findings.json.** Accurate. `YIELD`, `QUALITY` and `RULES` are met with nothing to say, which is fair here.


## 4. RECORDS_JSONL

Twelve lines, one JSON object per line: `time`, `host`, `user`, `client` (`ip`, `port`), `kind` (`login` or `logout`), and either `outcome` (`success`, `failure`; lines 5 and 10 fail) or `session` (`id`, `seconds`; lines 4, 8, 12).
The sample was 1,601 of 1,936 bytes: lines 1 to 10.

### 4.1 Lenient, Standard, Strict (sessions 2239, 2237, 2233; all PARKED)

The three sessions are the same session three times, so they are taken together. There is no translation to grade and no review.

**What happened.**

1. Turn 1, chain: Haiku answered `DSParser -> JSONParser -> XSLTFilter`. `CHAIN PASSED`.
2. Turn 2, parser: a Data Splitter configuration that puts each whole line into one field named `json` (`^(\{.*\})$`, `^\s*(\{.*\})\s*$`, `^(.+)$` in the three sessions). `PASSED`, coverage 1.
3. The JSON parser, which has no configuration and is simply run, was given the Data Splitter's output: a `records:2` XML document. It failed on the first character: "Unexpected character ('<' (code 60)): expected a valid value".
4. The session parked: `STEP_FAILED`, step `admit`, "Couldn't translate what's left as marked Unknowns: JSONParser failed on its input." About 6,500 tokens were spent. The model was never told and never asked again.

**Haiku's idea was not foolish; it is simply not how a Stroom pipeline works.** It read the stream as text with one record per line, used the Data Splitter to cut the lines, and meant the JSON parser to parse each line's text. In a pipeline a parser reads the raw stream and writes XML events; a second parser cannot follow the first. The right chain is `JSONParser -> XSLTFilter`, which is what the RECORDS_JSON sessions of this run chose and what both LF18N sessions for this feed used, with all 12 records right.

**The chain question led it there.** The template (`Templates.java`, `Template.CHAIN`) says:

> Raw text needs a parser first, to cut it into records; a stream that is already XML needs none, and the chain begins with the transform. ... Reply with the element names in order, joined by ->, for example "DSParser -> XSLTFilter" for text or "XSLTFilter" for XML

and describes the JSON parser as "parses JSON into the XML of the http://www.w3.org/2013/XSL/json vocabulary ... with no configuration".

- "Raw text needs a parser first, to cut it into records" describes a line-per-record stream exactly, and the only example for text is the Data Splitter.
- There is no example for JSON at all.
- Nothing says that a chain holds one parser, that parsers read the stream and not each other's output, or that the JSON parser reads a stream of several JSON values (one per line) by itself.
- A model that sees twelve lines and is told to "cut it into records" first, then sees an element that "parses JSON", composes the two. All three sessions did, identically, which says the prompt decides this, not chance.

**What should have stopped it.**

- **The chain check.** It checks one thing: that every token in the reply is an allowed element name (`ChainReply.chain`, called from `Conversation.chain`). It has no idea of structure. A chain with two parsers, or a parser after a parser, or a parser after a transform, passes. A structural rule (at most one parser, and only as the first element; a transform last) refuses this answer at turn 1 with a sentence the model can act on.
- **A dry run at the chain step.** The JSON parser needs no configuration. The chain step could have run it over the sample there and then: as the first element it succeeds, and that is evidence for the right chain before any question is asked about the wrong one.
- **Detecting the input kind.** Every non-blank line of the sample parses as a JSON object. The flow already distinguishes JSON, XML and text (`InputKind`) to decide how to settle the split. Had the sample been recognised as JSON Lines, the chain need not have been asked at all, or the question could have said so.
- **The parser check.** Coverage passed a Data Splitter configuration whose whole output is one opaque field holding the entire line. That is 100% coverage and no parsing. On its own that is a weak signal (the split step asks for exactly this shape on purpose), but combined with "the next element is a parser" it is conclusive.

**What should have recovered from it.**

- **A run-only element that fails on its input is a fault of the chain, not of the step.** `Conversation.runOnly` takes the step's transition for the outcome, or for "spent", and here that led to `admit` and then to the park. There is no transition back to the chain question. The error text is precise and usable as feedback ("JSONParser was given XML written by DSParser"). One return to the chain step with that sentence would very probably have produced `JSONParser -> XSLTFilter`.
- **The report misdescribes the failure.** "Couldn't translate what's left as marked Unknowns" says the exhaustion step failed to translate something. No translation was ever asked for. The step that failed was the chain. A person reading the report would look in the wrong place.
- **The suggestion is half right.** "Check the element types the AI may use, on the Setup tab" does work if the person removes the Data Splitter, since the chain is then forced. But it does not say which element to remove or why.

The parked sessions cost almost nothing in tokens, which is the only good thing to say about them. A feed that a stronger model learned perfectly two days earlier is 0 for 3 here because of one sentence in a prompt and one missing structural check.


## 5. Haiku's review across these feeds

Five reviews: CSV_MIXED Standard, CSV_MULTILINE Standard and Strict, FIXED_WIDTH Standard and Strict.

| Session | Verdict | Verdict right? | True objections | False or trivial | Real faults missed |
|---|---|---|---|---|---|
| CSV_MIXED Standard | pass | yes | `Environment` from pipeline name | `Name`/`Generator` from feed called "invented"; "unconsumed line" (the header) | empty mandatory `System/Name` in the events shown |
| CSV_MULTILINE Standard | pass | yes | `Environment` from pipeline name | none | none in the events |
| CSV_MULTILINE Strict | pass | yes | (none raised) | none | departure from the person's instruction said only in the summary |
| FIXED_WIDTH Standard | pass | yes | subsystem as `Room` and `Generator`; no time zone | none | none in the events |
| FIXED_WIDTH Strict | pass | yes | no time zone | none | none |

What this shows:

- **It is accurate about what it sees.** Every factual statement in the five summaries checks out against the corpus. No false blocking objection, no invented fault.
- **It finds faults of meaning, which the mechanical checks cannot.** "TSO01 is not a room" and "a pipeline name is not an environment" are judgements no scorer in `findings.json` made.
- **It is blind to what it is not shown.** It never comments on a parser, because it is given records and events, and three of the four fragile points in these feeds are in parsers. It never says that part of the stream was outside the sample. It did not see the header line in CSV_MIXED and so had to guess about it.
- **It is inconsistent between sessions.** The same `Environment` fault is "invented" in one review, "other" in another and not mentioned in a third (CSV_MULTILINE Strict, where it is `stroom:meta('Environment')` and empty; FIXED_WIDTH, both). The time zone remark is record 0 in one review and record 1 in the next, which decides whether the approver sees it.
- **It never blocked.** Under Strict it is a gate, and in these feeds it gated nothing. That was the right outcome each time. The one case where blocking would have been arguable (FIXED_WIDTH Standard's room) was under the advisory preset.
- **It was not there when it would have helped most.** The one draft with a latent time fault (CSV_MULTILINE Lenient, the quoted `Z`) and one of the two with a misplaced device (FIXED_WIDTH Lenient) are Lenient, where no review runs. I cannot say Haiku would have caught the quoted `Z`; it would have been shown the stylesheet's outputs, which are all correct in the sample.


## 6. Did the mechanical checks mislead?

| Finding | Where | Why it misleads |
|---|---|---|
| `COVERAGE`: "6 of 7 lines ... the rest of the input was discarded ... Lines not consumed: 1" | CSV_MIXED Lenient, Standard; as a refusal in Strict turn 2 | The line is the header and was used as every field's name. It caused the Strict park and a needless objection from the reviewer. |
| `YIELD` 0.833 against 0.9 | CSV_MIXED Strict, ten times | Five events and one correctly declared skip from six records. The gate cannot be met by any correct stylesheet on this sample. |
| "1 objection was left out: it named a record or an event that was not shown ..." | CSV_MIXED Standard, FIXED_WIDTH Standard | The objections dropped were the feed-wide ones (record 0, event 0): the unconsumed line and the time zone. They are the remarks a person most needs. |
| Review summary cut with "…" | every `MODEL_REVIEW` finding | In CSV_MULTILINE Strict the cut falls in the sentence that says the person's instruction was not followed. |
| `CONFORMANCE` met | CSV_MIXED Standard | Passed events whose mandatory `System/Name` is empty. Schema-valid (`xs:string`), but not a conforming event in any useful sense. The same holds for `Environment`, which is empty in every sample event of all eight drafts. |
| `CHAIN PASSED`, `COVERAGE` 1 | RECORDS_JSONL, all three | A chain that cannot run and a parser that parses nothing, both passed. |
| "Couldn't translate what's left as marked Unknowns" | RECORDS_JSONL reports | Names the exhaustion step for a failure of the chain. |
| Nothing at all | CSV_MULTILINE Lenient, FIXED_WIDTH Lenient | Not misleading, but silent on a time pattern that discards the `Z`, a made-up `Generator` and a subsystem written as a site. Four met checks and an empty findings list read as a clean bill of health. |

`QUALITY` and `RULES` (Strict only) said nothing in any session of these feeds. On FIXED_WIDTH Strict and CSV_MULTILINE Strict there was nothing for them to say.


## 7. Lenient, Standard and Strict compared on these feeds

- **Strict produced the best draft where it produced one** (FIXED_WIDTH: `Device/Name`; CSV_MULTILINE: correct time pattern). I do not think the extra gates did that: in FIXED_WIDTH the difference starts with the parser naming a field `system` instead of `place`, on the first parser answer, before any Strict-only check ran. It reads as chance between sessions.
- **Strict lost a feed the other two learned** (CSV_MIXED), on a correct stylesheet, for seven to nine times the tokens.
- **Lenient let through the two drafts with the most to fix** and has no review to say so.
- **Standard is the best balance here**: nothing parked that should have drafted, and the review told the approver the true faults. Its weakness is only that part of the review did not reach the approver.
- **The preset made no difference to RECORDS_JSONL.** The failure is before any preset's checks differ.


## 8. What would have helped these scenarios learn, and learn correctly

Ordered by how much each would have changed the outcome in these twelve sessions.

### 8.1 The chain: validate its structure, try it, and return to it (RECORDS_JSONL, 3 sessions lost)

1. **Check the chain's structure in the chain check.** At most one parser, in first place; a transform last. Refuse anything else with the reason: "JSONParser reads the raw stream and cannot follow DSParser; a chain has one parser". Evidence: `ChainReply.chain` checks names only; all three sessions passed `DSParser -> JSONParser -> XSLTFilter`.
2. **Rewrite the chain question.** Say that a chain has exactly one parser or none. Give a JSON example beside the text and XML ones ("`JSONParser -> XSLTFilter` for JSON, whether one document or one object per line"). Change the JSON parser's description to say it reads JSON Lines by itself. Replace "Raw text needs a parser first, to cut it into records" with wording that does not equate "one record per line" with the Data Splitter.
3. **Detect JSON Lines before asking.** If every non-blank line of the sample parses as JSON, treat the input kind as JSON and either fix the chain or say so in the question.
4. **Try configuration-free elements at the chain step.** The JSON parser and the XML parsers can be run over the sample immediately. A chain whose run-only elements fail is refused at turn 1, with the parser's own error as feedback.
5. **On a run-only element failing, go back to the chain step**, once, with the error. Do not route to `admit`. Evidence: `runOnly` has no such transition; the park came two turns in with the model never told.
6. **Fix the stop report**: name the chain as the cause, and suggest the specific change (remove the Data Splitter from the allowed elements, or answer the chain yourself as `JSONParser -> XSLTFilter`).

### 8.2 Headers, skips and small samples (CSV_MIXED Strict lost; reviewer misled in Standard)

7. **Count a heading read into a variable as consumed** in coverage. Its text reaches the output as field names. Evidence: CSV_MIXED coverage 0.924 with the idiomatic parser; Strict turn 2 refused it and the model moved the header into the records.
8. **Take declared skips out of the yield ratio, or score them separately.** Yield should be events over records that are not declared skipped; the number of skips is already counted and shown to the reviewer, and a separate limit on the share of skips protects against abuse. Evidence: 5 events + 1 `Skipped reason="column heading row"` scored 0.833 ten times.
9. **Do not gate on a ratio the sample is too small to measure.** Below some number of records (say 20), make yield and coverage advice, or express the gate as "no more than one record short". Evidence: six records; one record is 17 points.
10. **Stop asking when the score does not move.** Two successive answers with the same score on the same check, where the feedback itself says a person must change a setting, should park at once with that setting named. Evidence: ten identical 0.8333 scores, 340,797 tokens.
11. **Do not send a yield shortfall made only of declared skips to the exhaustion step.** `admit` is for untranslatable records; there were none, as the model's own comment said.
12. **Offer the working remedy in the report**: "accept the declared skip" or "lower the expected yield", beside "leave a note".

### 8.3 What the approver is shown of the review (CSV_MIXED and FIXED_WIDTH Standard, CSV_MULTILINE Strict)

13. **Give the reviewer a way to make a feed-wide objection**, and keep it. Either accept record 0 / event 0 as "applies to the stream", or add a `scope` of `feed`. Evidence: the time zone objection (FIXED_WIDTH Standard) and the unconsumed-line objection (CSV_MIXED Standard) were both dropped as naming "a record or an event that was not shown".
14. **Do not truncate the review summary in findings**, or cut at a sentence. Evidence: "as the admi…".
15. **When a session is a revision, show the reviewer the person's note and ask one explicit question: was it done? If not, why not?** Store the answer as an objection of its own category (for example `instruction`). Evidence: CSV_MULTILINE Strict, where a correct refusal to strip inner quotes is visible only in a truncated summary.
16. **When the draft does not do what the reviser asked, tell the person directly** on the review screen, with the model's reason, instead of presenting the draft as the answer to their request.

### 8.4 What the reviewer is shown (all five reviews)

17. **Show the reviewer the unconsumed input**, or at least its first lines, whenever coverage is under 1. It would have seen `dt,who,where,what` and said "header" instead of raising a worry.
18. **Tell the reviewer how much of the stream the sample was** ("5 of 6 records", "24 of 30 lines"), so its "all N records" is not read as the whole stream.
19. **Run the draft over the whole held stream before review** and show the reviewer and the approver one output per kind for records outside the sample, as recommended in LF18N. In these feeds it would have confirmed the inferred lines (CSV_MIXED 7, CSV_MULTILINE 22 to 26, FIXED_WIDTH 25 to 30) at trivial cost.
20. **Give the reviewer the parser and ask one question about it**: which plausible lines would fail to match? Three of the fragile points here are in parsers (a row pattern pinned to four comma-free fields; a time pinned to three fraction digits; fixed columns read by whitespace) and no check or review looks at them.
21. **Run the review under Lenient as advice**, or at least a cut-down one. It costs one turn. The two drafts most in need of it had none.

### 8.5 Prompting for the transform (all nine stylesheets)

22. **Say what to write in `System/Environment`.** The schema makes it mandatory and no record holds it, so each session reached for something different: `stroom:meta('Environment')` (five drafts, empty), `stroom:meta('Pipeline')` (CSV_MIXED and CSV_MULTILINE Standard), `stroom:meta('Type')` (CSV_MIXED Strict). Give the one expression to use, or supply the value from the feed's configuration, and add a literals rule that refuses any other source.
23. **Make `stroom:feed-name()` answer in the learning harness**, or tell the model to use `stroom:meta('Feed')`. Evidence: CSV_MIXED Standard's events have empty `Name` and `Generator` where Lenient's, on the same stream, have the feed name. The literals check recommends the function that came back empty.
24. **Refuse an empty mandatory element in conformance** (`System/Name`, and `Environment` once it has a defined source).
25. **Add a rule for time patterns: an offset or `Z` in the value must be parsed, never quoted.** A mechanical check is easy: if the sample's time values end in `Z` or `±hh:mm` and the pattern holds a quoted `'Z'` or no `X`/`Z` letter, refuse. Better, test it: run the draft a second time with `ResolvedTimeZone` set to a zone that is not UTC and require the same instants for values that carry their own offset. Evidence: CSV_MULTILINE Lenient.
26. **Add a rule against derived identifiers.** `replace(place, '[0-9]+$', '')` as `Generator` (FIXED_WIDTH Lenient) is an invention; `Generator` should be a stated source or the feed.
27. **Guide where an unexplained identifier goes.** Tell the model that a host, terminal, subsystem or application identifier is `Device/Name` (or `HostName` if it is one), and that `Location` elements are for physical places stated as such. Evidence: `TSO01` as `Site` (Lenient) and `Room` (Standard); right only in Strict.

### 8.6 Parser support and prompting (CSV and fixed width)

28. **Ask the parser step for neutral field names where the header gives none.** `place` (FIXED_WIDTH Lenient and Standard) led straight to `Location`; `system` (Strict) led to `Device/Name`. The name the parser invents is the strongest hint the transform gets. Either tell the model to name a field for what the values look like and no more (`field3`, or `system` only if the values say so), or show the transform step the raw values without the parser's label influencing it.
29. **Offer fixed-width as a recognised shape.** Where every line has the same length class and fields begin at the same columns, say so in the parser question and ask for column-anchored groups (`^(.{14})(.{8})(.{8})(.{8})(.{8})(.*)$`, trimmed). All three sessions, and both in LF18N, split on whitespace instead.
30. **Give a tested CSV recipe in the parser prompt**: a header into a variable, `split delimiter=","` with `containerStart`/`containerEnd` for quoted fields, and quoted fields that may span lines. Three of six CSV parsers here are hand-written regular expressions that drop or cut a row with a quoted comma or an empty field. Data Splitter can remove CSV quoting itself; doing it there would also take the unquoting logic out of the three CSV_MULTILINE stylesheets.
31. **Probe the parser with perturbed lines.** After a parser passes, run it over a few mechanical variants of the sample's own lines (a field emptied, a field widened to fill its column, a fraction removed from the time) and report, as advice, which variants produce no record. This is the check that would have said something about every parser weakness listed in this review.
32. **Make a parser's non-matching line visible to the transform.** Where a `split` line fails its inner `regex`, emit it as a record with one raw field, so that the stylesheet's `Unexpected` can fire and the stream is held. As learned, the stylesheets' `Unexpected` branches guard only against values the parser happened to accept.

### 8.7 Presets

33. **Strict's coverage of 1 and yield of 0.9 should not both be hard gates on a sample of a few records** (see 7 to 9). As configured, Strict cannot learn any short CSV with a header.
34. **Under Strict, an objection about the event's device, user, time or outcome should be blocking by default.** The gate passed everything here, rightly, but the FIXED_WIDTH Standard review shows the reviewer marks a wrong device as non-blocking; under Strict that would have let it through.
35. **Lenient should say what it did not check.** An empty findings list after four checks is read as "no problems". A line such as "not reviewed for meaning: no review runs under Lenient" is honest and costs nothing.

### Risks

- Detecting JSON Lines by parsing each line will also catch text logs whose lines happen to be JSON inside a wrapper; require every line to be a whole JSON value.
- Taking skips out of yield removes a brake on a model that skips what it finds awkward. The share of skips needs its own limit and its own place on the review screen.
- Probing a parser with perturbed lines will report weaknesses that the real feed never exercises; as a gate it would stall sessions on hypotheticals. Advice only.
- A fixed `Environment` source and a fixed home for identifiers make the prompt longer and more opinionated; each such rule is one more thing that can be wrong for a feed that does not fit it.
- Returning to the chain step on a run failure can loop. Once is enough.
