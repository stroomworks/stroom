# LF12-11 review 6: RECORDS_JSON and RECORDS_JSONL, runs A, B and C

11 December 2026

Eighteen sessions: two feeds, each learned as XSLT by Claude Haiku under Lenient, Standard and Strict, in three repeat runs.
None was served. Each draft is judged from `corpus.jsonl` (what it wrote for the sample) and from the logic of `transform.xsl` and `parser.xml` against the whole `input.txt`; anything about records outside the sample is marked **inferred**.
Nothing was run in Stroom. The three learned Data Splitter patterns were tried against all twelve lines with Python's regular expression engine, not with Data Splitter, and that is said where it matters.
Line numbers are lines of `input.txt`. Grades follow section 1 of the LF18N review (good / acceptable / poor).

## Summary

| Feed, run | Lenient | Standard | Strict |
|---|---|---|---|
| RECORDS_JSON, A | **good**, admit draft with no Unknowns | **poor**, transform step; failed logins carry no `Success` false; review passed it | **parked** on yield (0.1); refused stylesheet was good |
| RECORDS_JSON, B | **acceptable**, transform step; logout session dropped | **good**, transform step | **parked** on yield (0.1); refused stylesheet acceptable |
| RECORDS_JSON, C | **poor**, admit draft; all logouts are marked Unknowns (score 0.75) | **acceptable**, upper end, transform step; session only in free text | **parked** on yield (0.1); refused stylesheet acceptable, with a latent time-zone fault |
| RECORDS_JSONL, A | **parked**, chain cannot run | **acceptable**, transform step after one review revision; fragile parser | **acceptable**, transform step; fragile parser |
| RECORDS_JSONL, B | **parked**, chain cannot run | **poor**, admit draft then a revision; failed logins carry no `Success` false, session dropped, review failed twice | **parked**, chain cannot run |
| RECORDS_JSONL, C | **parked**, chain cannot run | **parked**, chain cannot run | **parked**, chain cannot run |

Nine of the eighteen sessions drafted: two good, four acceptable, three poor.
No draft in these feeds is a keepBest fallback: no decision line says "best candidate".
Three drafts came through the exhaustion step (`admit`): RECORDS_JSON Lenient in A and C, and RECORDS_JSONL Standard in B.

The main points:

- **Every time is right.** Every event of every draft carries its record's own instant, 21 September 2026, to the millisecond, with the `Z` kept. All records are already in UTC, so no conversion was needed, and every drafted stylesheet reads the offset from the value (`X` or `XXX`).
- **Two drafts write a failed login with no `Success` element**, so that by the schema's default it reads as successful (RECORDS_JSON Standard in A, RECORDS_JSONL Standard in B). The new Gaps check caught one and was structurally unable to catch the other; the model's review caught one and called the other "correct".
- **The same preset did not give the same quality twice.** RECORDS_JSON Lenient went good, acceptable, poor; Standard went poor, good, acceptable. The spread between runs is as wide as the whole grading scale.
- **RECORDS_JSONL lost six of nine sessions to a chain that cannot run**, as in LF12-10-A and B. Nothing in the flow has changed on this point.
- **RECORDS_JSON Strict parked three times out of three on the yield gate at 0.1**, as in LF12-10-A and B, and all three refused stylesheets were right to write one event per array entry.

## 1. RECORDS_JSON

Input: one JSON object with `source: api-gateway` (line 2) and an `events` array of twelve (lines 4 to 15): nine logins, of which lines 8 and 13 are failures, and three logouts (lines 7, 11, 15), each with a `session` of `id` and `seconds`.
All are dated 21 September 2026, 09:20 to 09:31 UTC.
The sample was 1646 of 2044 bytes, which is ten entries (lines 4 to 13). Lines 14 and 15 are a successful login and a logout, both kinds the sample held.

Chain in all nine sessions: `JSONParser -> XSLTFilter`. The parser gives `<map><map>…</map></map>` in the JSON namespace. No record boundary was settled (there is no split turn in any `turns.txt`), so every corpus holds one "record", the whole document, with ten events.

Common to all six drafts: one event per array entry; a login is `Authenticate/Logon`; `Device/HostName` from `host`, `Client/IPAddress` and `Port`, `User/Id` and the time are right on all ten sample entries; `TypeId` is the raw `kind`; a `kind` other than `login` or `logout`, or a login whose outcome is neither `success` nor `failure`, writes an `Unexpected` marker and is not guessed.
Lines 14 and 15 are **inferred** to be handled as lines 4 and 7 are in each draft.
The time patterns all demand exactly three fraction digits; a time without a fraction would fail (inferred), which is the same fragility noted in earlier reviews.

### 1.1 Lenient

**A (session 3289): good. From `admit`, with no marked Unknowns.**
Three transform answers fell short on conformance at 0, and the step stopped under the new three-alike rule. The exhaustion step then took four answers (0, 0.2, 0.2, pass) and its fourth is a complete translation that uses no `Unknown` at all.

- Logins have `Outcome/Success` true or false as stated; false at lines 8 and 13.
- Logouts are `Authenticate/Logoff` with no outcome, the session id as `EventSource/SessionId` (`s-0703`, `s-0707`; `s-0711` at line 15 inferred) and the duration as `Data Name="session seconds"`. Nothing is lost. This is the best handling of the session in either feed.
- `System/Name` and `Generator` are `api-gateway`, read from `source` by an anchored path. `Environment` is written empty.

What the approver reads: "Awaiting review, scored 1.0", which is fair. Gaps says two things. "System/Environment is empty in 12 of 12 events" is true. "The field outcome appears in no event (1 of 1 records hold it)" is **false**: every login carries it as `Success`. "1 of 1 records" tells the approver nothing, because the one record is the whole document.
Nothing tells the approver that this stylesheet was written by the exhaustion step; here that does not matter, because it wrote no placeholder.

**B (session 3519): acceptable. From the transform step, second answer (27,720 tokens).**

- Logins as in A. Logouts are `Authenticate/Logoff` with the right user, host and client, but **the session is dropped**: `s-0703` and 240 (line 7), `s-0707` and 480 (line 11), and by inference `s-0711` and 720 (line 15). The stylesheet never reads the `session` map.
- A logout that carried an `outcome` would be written as `Unexpected` (the test is `$kind = 'logout' and not(string[@key='outcome'])`), which is cautious and harmless.
- `System/Name` is `api-gateway` from `source`. `Environment` is `stroom:meta('Environment')`, which was empty.

What the approver reads: "scored 1.0". Gaps this time does the job the last report asked for: "The field id appears in no event" and "The field seconds appears in no event" are both true, and are the only place the loss is stated, since no review runs under Lenient. The `Environment` finding is true. The `outcome` finding is false, as in A. An approver cannot tell the two true findings from the false one without reading the events.

**C (session 3772): poor. From `admit`, with marked Unknowns; scored 0.75.**
Five transform answers fell short on conformance (0, 0, 0.8, 0.8, 0.8). 0.8 is eight of ten, so the two logouts in the sample were the invalid events (inferred). The first `admit` answer passed.

- Logins are as in A and are right, including `Success` false at lines 8 and 13.
- **Every logout is a placeholder**: `EventDetail/Unknown` with `Data Name="LearningFlowUnknown" Value="logout"` (lines 7 and 11; line 15 inferred). The event keeps the time, user, host, client, `TypeId` `logout` and the session id as `EventSource/SessionId`, but it is not a logoff: anyone searching for `Authenticate/Logoff` finds none. The duration is lost.
- `Environment` is the feed name (`LF12-11-C-RECORDS_JSON-EVENTS`), taken when the stream names no environment. That is invented.

**Is it worse than A and B? Yes, clearly.** A translated all twelve entries and lost nothing. B translated all twelve and lost two fields of three of them. C left a quarter of the stream, one whole kind out of two, untranslated, and the kind is the easiest in the feed: eight other stylesheets in this pack (five drafts and three refused ones) write it as `Authenticate/Logoff` in a few lines. The model failed to make the logout event schema-valid three times running, and the exhaustion step let it stop trying.
The draft is honest about it, which is the purpose of the marker, and it is better than a park in that the logins are served correctly. It is still not something a person should approve as it stands: they would need to write the logout branch themselves.

What the approver reads: "Awaiting review, scored 0.75". The score is the right signal and it is the only one on the decision line: it does not say that the 0.25 is "every logout is a placeholder". Gaps is marked not met, correctly, and says "3 of 1 records are written as marked Unknowns, of the kinds logout". The meaning is right and the count is true for the whole stream (lines 7, 11, 15), but "3 of 1" is nonsense arithmetic caused by counting events against the one whole-document record. "The field seconds appears in no event" is true. The `outcome` finding is false again. Nothing mentions that `Environment` is the feed name.

### 1.2 Standard

**A (session 3278): poor. From the transform step, fourth answer. Review verdict pass.**

- **A failed login has no `Success` element.** The stylesheet writes the outcome as `<Outcome><Data Name="Result" Value="Failure"/></Outcome>`. The schema says of `Success`: "Can be omitted if true as this is the default" (`BaseOutcomeComplexType`, XSD line 1472). So the two failed logins (lines 8 and 13) are events that read as successful to anything that follows the schema, with the word `Failure` in an untyped data item. An analyst counting failed logons by `Success` finds none. This is the fault that LF12-10-B's review called poor in a refused stylesheet; here it was drafted.
- **The logout's session is dropped** (lines 7, 11; line 15 inferred), as in Lenient B.
- `System/Name` and `Generator` are the literal `api-gateway`, hard-coded, although `source` states it; a stream from another source would be mislabelled (inferred). `Environment` is the feed name.

What the approver reads, and how accurate it is:

- Decision line: "scored 1.0". Misleading.
- Gaps: "id appears in no event" and "seconds appears in no event" are true. **It says nothing about the outcome**, the one draft of six where the outcome is really wrong. Two mechanisms combine (confirmed in `GapsScorer`): with no boundary the whole document is one record, and `named()` keeps only the first value of each field name, so the check sees `outcome` = `success` (line 4) and never sees `failure` at lines 8 and 13; and the value `success` is found in the output as `Value="Success"`, so the field counts as kept. In the five drafts that write `Success` true or false correctly, the same check reports the field as lost. On this feed the Gaps outcome findings are exactly the wrong way round.
- Model review: its one objection is true and fairly non-blocking by its own reasoning (session id and seconds dropped). But the summary says "login outcomes ... are correct", which is **false**, and the real fault of the draft is missed. Because the verdict was pass, no advice revision was made, so the session loss that the review did see was not repaired either.

**B (session 3510): good. From the transform step, fifth answer. Review verdict pass.**

- Logins with `Success` true or false; logouts as `Authenticate/Logoff` with `Data` `session.id` and `session.seconds`. Nothing is lost.
- `System/Name` from `source`. `Environment` is the feed name, the one thing a developer would change.

What the approver reads: "scored 1.0", fair. Gaps has only the false `outcome` finding. The review is accurate throughout and does something useful: it tells the approver to disregard that finding ("login outcomes are written as Outcome/Success"). It does not mention the feed name as `Environment`. It says "All 12 records": like LF12-10-B's review it looked at the whole stream, which supports my inference for lines 14 and 15.

**C (session 3775): acceptable, upper end. From the transform step, third answer. Review verdict pass.**

- Logins right. Logouts are `Authenticate/Logoff` with the session written as `EventDetail/Description`: "session s-0703 lasted 240 seconds". Nothing is lost, but the session id is in free text where nobody can join on it, and "seconds" as the unit is at least what the field is called.
- `System/Name` from `source`. `Environment` written empty.

What the approver reads: "scored 1.0", fair. Gaps: the `Environment` finding is true; the `outcome` finding is false. The review is accurate, corrects the false finding, and notes the empty `Environment` ("was left so"). It does not say the session id is only in prose, which is the one point worth an objection.

### 1.3 Strict: parked in A, B and C (sessions 3287, 3518, 3784)

**Confirmed, unchanged from LF12-10-A and B.** In all three runs every answer, three at the transform step and three at `admit`, fell short on YIELD at exactly 0.1. The chain has no Data Splitter and the flow asked no split question, so no record boundary was settled; the yield check counts the one child of the outer `map` as one record and sets the events against it. 0.1 is one record against the ten events of the sample (inferred from the figure; the report says the answer "was judged on all" of the stream, which would give 0.083 for twelve).
The yield gate's reason is false: twelve events from this document is the correct answer.

The new three-alike rule did what it was meant to: each park cost six answers and about 150,000 tokens (152,367, 148,165 and 156,788) against ten answers and 356,834 in LF12-10-B. The cost is halved; the outcome is the same.
keepBest could not help, because no candidate ever passed the step, so there was no best candidate to draft.

**Were the refused stylesheets right? Yes, all three were right to be written as they were, and all three were better than or equal to drafts that other presets accepted.**

- **A: good.** One event per entry, `Success` true or false on logins, `Logoff` with `Data` `session.id` and `session.seconds`, `source` as the system name. `Environment` is the feed name. It is the same shape as Standard B, which passed conformance, so it is **inferred** valid.
- **B: acceptable.** Logins right. For a logout it writes `<Outcome><Description>Session s-0703 lasted 240 seconds</Description></Outcome>`: the data is kept, but in the outcome, where it does not belong. `Environment` empty. Inferred valid.
- **C: acceptable.** Session id as `SessionId`, seconds in `Data`, outcomes right. Two faults. `TypeId` is `api-gateway:login`, the system name joined to the code. And the time pattern ends in a quoted `'Z'` (`ss.SSS''Z''`), so the `Z` is read as a letter and the time is interpreted in `$zone`: correct while the feed's zone is UTC, an hour out in summer for a feed whose resolved zone is Europe/London (inferred). Under Strict the times check is a gate and might have caught it; the yield gate stopped the session first.

So the gate kept out one good and two acceptable translations, none of them poor, in a preset meant to raise quality. In LF12-10-B the last refused stylesheet happened to be poor; in these three runs that was not so.

`report.json` is as before: "Couldn't translate what's left as marked Unknowns: all 3 answers fell short", when every entry was translated at every turn; "it finds too few or too many records" stated as fact; and the suggestions are to leave the AI a note or answer the step, neither of which can change the count of records.

## 2. RECORDS_JSONL

Input: twelve lines, one JSON object each, the same twelve events as RECORDS_JSON without the `source` wrapper: failed logins at lines 5 and 10, logouts with `session` at lines 4, 8 and 12.
The sample was 1601 of 1936 bytes: lines 1 to 10. Lines 11 and 12 are a successful login and a logout.
The data names no system, so the feed name or nothing is all a stylesheet has for `System/Name`.

### 2.1 The six parks: what chain was chosen, why it fails, and why the message names the Unknowns step

Sessions: A Lenient (3286), B Lenient (3517), B Strict (3509), C Lenient (3777), C Standard (3786), C Strict (3778). About 6,300 to 7,100 tokens each.

**The chain.** All six answered the chain question with `DSParser -> JSONParser -> XSLTFilter`, and the turn is recorded `CHAIN PASSED`. The idea is understandable: cut the text into lines with the Data Splitter, then parse each line as JSON. It is not something a Stroom pipeline can do: a parser reads the raw stream, and nothing can feed one parser's XML into another.

**The parser turn.** Each then wrote a Data Splitter configuration that puts each whole line into one field named `json`: `^\s*(\{.*\})\s*$` (A Lenient), `^(.*)$` (B Lenient), `^(\{.*\})$` (B Strict, C Standard), `^(.+)$` (C Lenient, C Strict). Each passed with COVERAGE 1, which is true and beside the point: the line is kept whole and nothing has been parsed.

**Why it fails.** The Data Splitter's output is `records:2` XML (`<records><record><data name="json" value="{…}"/>…`). `JSONParser` was then run with that XML as its input and Jackson stopped at the first character: "Unexpected character ('<' (code 60)): expected a valid value". The JSON it wanted is inside an attribute of the XML it was handed.

**Why there is no transform turn, and why the message names the Unknowns step.** Confirmed in `learning/Conversation.java`:

- `Walk.elements` gives the parser role to the chain's first element only, "where it is a parser", and the transform role to every other element. So the parser step configures `DSParser`, and `JSONParser`, in second place, belongs to the transform step.
- `JsonStep.configured()` is empty: `JSONParser` takes no configuration, so it is a run-only element. Nothing is asked of the model; the element is run once on the output of the element before it and judged. No turn is recorded, because a turn is a question.
- It fails, and `runOnly(...)` decides where to go: the transform step has no transition for that outcome, but it has one "on spent", which leads to the exhaustion step, and `runOnly` takes it ("or else the one on spent, since its candidates are gone").
- The exhaustion step always configures the transform role again (`admitting ? ConfigureRole.TRANSFORM`). It meets `JSONParser` first, runs it on the same input, and it fails the same way. `admit` has no further transition, so the attempt is abandoned with `STEP_FAILED`, the step recorded is `admit`, and `StopReports.doing` renders any ADMIT step as "translate what's left as marked Unknowns".

So the message is the name of the last step the walk happened to be standing in. No record was ever shown to the model for translation, nothing was "left", and no Unknown was attempted. The true statement is: "The chain cannot run: JSONParser was placed after DSParser and was given XML, not JSON."

**Why the chain was accepted.** `ChainReply.chain` checks only that every name is one of the allowed elements. There is no rule that a chain has at most one parser or that a parser comes first. The chain question itself (`Templates`, `Template.CHAIN`) pushes towards this answer: it says "Raw text needs a parser first, to cut it into records", gives `DSParser -> XSLTFilter` as the example for text, and describes `JSONParser` only as "parses JSON into the XML of the … json vocabulary … with no configuration". Faced with lines of JSON, Haiku takes both hints: the Data Splitter to cut the lines and the JSON parser to read them. Nothing tells it that `JSONParser -> XSLTFilter` alone is the chain for JSON lines.
(**Inferred**, not run: Stroom's JSON parser loops over tokens until the input ends, so it should read twelve consecutive objects as twelve `map` children of the root. That should be verified before the prompt says so.)

**Why the drafted ones worked.** The three sessions that drafted (A Standard, A Strict, B Standard) answered `DSParser -> XSLTFilter`, the prompt's own example for text, which is a chain that can run. They then had to make the Data Splitter do the JSON parser's work, and each wrote the same thing: two regular expressions, one per record shape, each spelling out the whole line, with every key in order and exactly one space after each colon and comma. Nothing in the flow steered the choice; the question was the same in all nine sessions. Across the three runs the invalid chain was chosen six times of nine and the runnable one three times. Nobody chose `JSONParser -> XSLTFilter`. Counting LF12-10-A and B as well, the feed has now been attempted fifteen times: eleven invalid chains, four whole-line regular expression parsers, and never the right chain.

The parser those three wrote matches all twelve lines, including lines 11 and 12 which the sample did not hold (tried with Python's engine). A line with no space after the colons, or with one more key, matches neither pattern (tried likewise) and by inference produces no record and no marker. That fragility caps every RECORDS_JSONL draft at acceptable.

### 2.2 The three drafts

`corpus.jsonl` has 24 lines for the ten sample records in each (records repeat with identical outputs).

**A Standard (session 3276): acceptable. From the transform step, after one review revision. Not from `admit`.**
The parser failed to run once and passed on its second answer. The transform passed on its second answer; the review failed it; a revision passed first time; the second review passed.

- Logins (lines 1 to 3, 5 to 7, 9, 10): `Authenticate/Logon` with `Success` true or false, false at lines 5 and 10, plus a redundant `Outcome/Description` "Login outcome: failure". Line 11 inferred right.
- Logouts (lines 4, 8; line 12 inferred): `Authenticate/Logoff`, with `Data` `session_id` and `session_seconds` written as children of `Event`, after `EventDetail`. The schema allows `Data` there, so it is valid, but inside `Authenticate` is where the other drafts put it and where a reader would look.
- `System/Name` is the feed name, `Generator` is the host name, `Environment` is empty.
- A logout with no session id falls through to the last branch and is marked "unexpected kind value 'logout'": safe, with a misleading reason.

What the approver reads: "scored 1.0", fair. Gaps: "Environment is empty in 12 of 12 events" is true, and there is no false `outcome` finding here only because the redundant description happens to contain the word. The review worked as designed: the first review's blocking objection (session id and seconds dropped from records 4 and 8) was true, the revision was a real edit that fixed it and nothing else, and the second review said so. One blemish: the second review reports "earlier blocking objection answered in substance" as an objection of category "lost", so `findings.json` shows the approver a line headed "(lost)" for something that is no longer lost. The review does not see the parser.

**A Strict (session 3283): acceptable. From the transform step, fifth answer. Not from `admit`. Review verdict pass.**

- Logins and logouts as above, with `sessionId` and `sessionSeconds` as `Data` inside `Authenticate`. Nothing is lost. The cleanest stylesheet of the three.
- `System/Name` and `Generator` are both the feed name; `Environment` is empty.

What the approver reads: "scored 0.998641304347826", which is the typed-element ratio (six untyped `Data` of 276 elements) shown to fifteen decimal places; it should be rounded. `findings.json` now lists YIELD, RULES, TIMES and LITERALS as gates that were met, which answers a complaint of the last report. Gaps: the `Environment` finding is true; "The field outcome appears in no event (9 of 12 records hold it)" is false, and here there is a boundary, so this is the plain form of the fault: the check looks for the word `success` and the event says `true`. The review is accurate, has no objections, and usefully tells the approver that the findings count twelve records where it was shown ten. It does not see the parser, which is the only reason this draft is not good.

**B Standard (session 3523): poor. First passed at `admit`, then revised once; review failed twice. 241,724 tokens.**
Three transform answers at conformance 0, then `admit` passed on its third answer; the review failed it; the revision passed on its second answer; the second review failed again. The drafted stylesheet contains no marked Unknown.

- **A failed login has no `Success` element**: `<Outcome><Description>Failure</Description></Outcome>` at lines 5 and 10. By the schema's default these read as successful logons.
- **The logout's session is dropped** (lines 4, 8; line 12 inferred), although the branch tests that `sessionId` and `seconds` are present before it writes the event.
- **`System/Name` is empty in every event**: the stylesheet calls `stroom:feed-name()`, which returned nothing here. `Environment` is empty too.
- User, host, client, time and action are right.

What the approver reads:

- Decision line: "Awaiting review, scored 1.0". **Badly misleading**: the draft failed its review twice with blocking objections and has three true Gaps warnings.
- Gaps: all five findings are true, and with a record boundary the check works well: `sessionId` and `seconds` in no event (3 of 12 records), "The field outcome says 2 records failed, but no event says Success is false", and `System/Name` and `Environment` empty in 12 of 12. Yet the check is shown as `met: true`, because only the share of Unknowns is scored.
- Model review: both reviews are right, and `MODEL_REVIEW` is shown as not met, blocking objections first. The first review made the missing `Success` blocking and the session loss non-blocking; the second made both blocking and said, correctly, "the earlier objection was not answered: the revision left the structured field unchanged". It missed the empty `System/Name`, which Gaps covers.
- So the revision step was asked to fix a stated, blocking, mechanically checkable fault, did not, and its answer was accepted because the gates do not look at it. Under Standard the review is advice, so the draft stands. Everything the approver needs is in `findings.json`; the decision line contradicts it.

## 3. The three runs compared, and compared with LF12-10-B

| Feed, preset | LF12-10-B | A | B | C | Same quality each time? |
|---|---|---|---|---|---|
| RECORDS_JSON Lenient | acceptable | good | acceptable | poor | No: three different grades |
| RECORDS_JSON Standard | acceptable | poor | good | acceptable | No: three different grades |
| RECORDS_JSON Strict | parked | parked | parked | parked | Yes: the same park at the same score |
| RECORDS_JSONL Lenient | parked | parked | parked | parked | Yes: the same invalid chain |
| RECORDS_JSONL Standard | acceptable, bottom of the band | acceptable | poor | parked | No |
| RECORDS_JSONL Strict | parked | acceptable | parked | parked | No |

- **Where the system decides, the result repeats exactly.** The yield gate parks RECORDS_JSON Strict every time, at the same score. These are faults of the flow and are perfectly reproducible.
- **Where the model decides, the result does not repeat.** The differences between runs come from four independent draws, none related to the preset: whether the chain is runnable (three of nine for JSONL), whether the session is kept (four of nine drafts keep both fields in structured form, one keeps them in prose, one keeps the id and loses the duration, three drop both), whether a failure is written as `Success` false (seven of nine), and whether the logout event is made schema-valid before the candidates run out (eight of nine).
- **The preset does not predict quality in these feeds.** The best RECORDS_JSON draft came from Lenient through `admit` (A) and the worst two from Lenient through `admit` (C) and from Standard with a passing review (A). Strict contributed three parks and, in JSONL, one acceptable draft.
- **Against LF12-10-B**: the mean is about the same and the spread is now visible. RECORDS_JSON went from two acceptable drafts to a range of good to poor. RECORDS_JSONL drafted three of nine against one of three, the same rate. The two things the last report hoped the Gaps check would fix did improve where a boundary exists: a dropped session is now always stated to the approver (Lenient B, Standard A, JSONL Standard B), where before nothing mechanical said so.
- **What the changes since LF12-10-B did here.** keepBest drafted nothing in these feeds. The three-alike stop halved the cost of the Strict parks without changing them. The review revision worked once (JSONL Standard A) and failed once (JSONL Standard B). The exhaustion step produced one good draft, one poor draft with placeholders, and one poor draft without.

## 4. Recurring faults, and what would fix them

**1. An invalid chain is accepted, costs the session, and is reported as something else.** Six of nine RECORDS_JSONL sessions; eleven of fifteen across three days.
- Check the chain's structure in `ChainReply` or the chain step: at most one parser, and it must be first. Refuse `DSParser -> JSONParser` with feedback that says why, so the model answers again; today a refusal costs one cheap question and the park costs the session.
- Say in the chain question what to do with JSON: "JSON, whether one document or one object per line, needs JSONParser alone as the parser; do not put DSParser in front of it" (after verifying that Stroom's JSON parser reads consecutive values).
- When a run-only element fails on its input, go back to the chain question with that error, not on to the exhaustion step. `runOnly` taking the "on spent" transition is what produces a message about Unknowns.
- Word the report for this case as a chain failure, and make its first suggestion "choose a different chain".

**2. A chain that runs is not the right chain: JSON read with whole-line regular expressions.** Three of three JSONL drafts, and LF12-10-B's one. When every sampled line parses as JSON and the chain has no `JSONParser`, refuse the chain or warn. COVERAGE 1 cannot see this, and the model's review is never shown the parser.

**3. The yield gate without a boundary.** Three of three RECORDS_JSON Strict sessions, about 457,000 tokens, one good and two acceptable stylesheets refused. `Conversation.splitJson` already exists to ask which array holds the records; these flows did not ask it (no split turn appears). Ask it for chains that start with `JSONParser`, or do not apply YIELD as a gate where no boundary was settled. The same boundary would repair fault 4.

**4. The Gaps check misreads a document with no boundary, and misreads outcomes everywhere.**
- "outcome appears in no event" is false in six of the seven drafts that write a login outcome as `Success` (every RECORDS_JSON draft but Standard A, and JSONL Strict A; JSONL Standard A escapes only because a redundant description repeats the word). A field whose name matches `RESULT_FIELD` should count as kept when the event has `Outcome/Success`.
- With one whole-document record, `named()` keeps the first value of each name, so the failure check never saw `failure` in RECORDS_JSON and missed the one draft that needed it (Standard A). Collect every value of a repeated name, or better, treat the repeated items as the records.
- The failure check passes if any one event says `Success` false. It should compare counts: two records failed, two events must say so.
- Counts read "1 of 1 records hold it" and "3 of 1 records are written as marked Unknowns". Count events against events where there is no boundary.
- The check is shown `met: true` with a true warning that failed logins read as successes (JSONL Standard B). That finding should make the check not met.

**5. A failure written without `Success` false.** Two of nine drafts (RECORDS_JSON Standard A as `Outcome/Data`, RECORDS_JSONL Standard B as `Outcome/Description`), and the last refused stylesheet in LF12-10-B. This is the fault most likely to mislead an analyst and it is cheap to check.
- Say in the transform prompt: "Where the record says something failed, write `Outcome/Success` false. A description or data item is not a substitute: with no `Success` element the event reads as successful."
- Make "an `Outcome` with no `Success` on a record whose result field says failure" a gate, at least for a revision that was asked to fix exactly that.

**6. The decision line contradicts the findings.** "Scored 1.0" sat on a draft whose review failed twice (JSONL Standard B) and on one whose failed logins read as successes (JSON Standard A); "scored 0.75" did not say that every logout is a placeholder (JSON Lenient C); one score is printed to fifteen decimal places. The line should carry the headline: "review failed, 2 blocking objections", "3 of 12 events are placeholders (logout)", "written by the exhaustion step". An approver who reads only that line is misinformed in three of nine drafts.

**7. The exhaustion step gives up on a kind that is easy.** RECORDS_JSON Lenient C wrote every logout as an Unknown after three answers at conformance 0.8, while the same step in run A wrote a complete translation and Standard C fixed the same 0.8 on its next answer. The step should be allowed to mark only what the schema has no place for, or the flow should make one more targeted attempt at the marked kind ("these records are still Unknown; here is the schema error your last logout event had") before drafting. A draft in which a whole kind is a placeholder might also be better held back under Lenient, where no review will say so.

**8. The review is right when it objects and unreliable about what it passes.** It was accurate in five of the six reviewed sessions and corrected the false Gaps finding twice. But it called a login outcome "correct" where `Success` was missing (JSON Standard A), and it rated the same dropped session non-blocking once (JSON Standard A, so no revision happened), blocking once (JSONL Standard A, revised and fixed) and both in two turns of one session (JSONL Standard B). Tell the reviewer explicitly to check that each failed record has `Success` false, and settle in the prompt whether a dropped identifier is blocking. Stop it reporting an answered objection as an objection.

**9. System name and environment.** Of nine drafts, `Environment` is empty in six and the feed name in three; `System/Name` is the feed name in two, empty in one and a hard-coded literal in one. Nothing in a stream can state an environment. Either give the stylesheet a value to use (a document setting shown in the prompt) or tell it to leave the element to the approver and stop asking it to "give it a value", which is what produces feed names.
