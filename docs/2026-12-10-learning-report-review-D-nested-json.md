# LF12-10-A review D: NESTED_AUDIT, NESTED_ENTRIES, RECORDS_JSON

10 December 2026

Nine sessions: three feeds, each learned as XSLT by Claude Haiku under Lenient, Standard and Strict.
None was served. Each is judged from `corpus.jsonl` (what it wrote for the sample) and from the logic of `transform.xsl` against the whole `input.txt`; anything about records outside the sample is marked **inferred**.
Nothing was run: schema validity of a refused stylesheet is read from `event-logging-v4.1.0.xsd`, not tested.
Line numbers are lines of `input.txt`. Grades follow section 1 of the LF18N review (good / acceptable / poor).

## Summary

| Feed | Lenient | Standard | Strict |
|---|---|---|---|
| NESTED_AUDIT | **acceptable** (admit) | **acceptable**, upper end (admit) | **PARKED**; the one stylesheet that passed is **poor** (every time moved from 2020 to 2026). The times gate was wrong and caused the fault |
| NESTED_ENTRIES | **acceptable** | **acceptable** | **PARKED** on yield; the refused stylesheet is **acceptable**, as good as Standard's. The yield gate was wrong |
| RECORDS_JSON | **acceptable**, lower end | **good** (admit) | **PARKED** on yield; the refused stylesheet is right in meaning but **not schema-valid** for logouts (inferred). The yield gate was wrong |

No draft holds a marked Unknown. The four drafts that came from the exhaustion step (`admit`) got there by running out of tries on conformance, not because any record was untranslatable.

The three known causes are confirmed, with two corrections:

- The yield failures are not strictly "no Data Splitter". These flows have no split step at all, so no boundary was settled, and the default (a record is a child of the root) happens to fit NESTED_AUDIT (`auditLog/entry`) and not the two feeds whose records sit one level deeper (`log/entries/entry`, `/map/map/array/map`).
- NESTED_AUDIT Strict did not simply park on times. The times gate drove the model to strip the year from the timestamp, which passed every mechanical gate; the model's review then refused it, correctly; and every honest answer after that failed the times gate. Two gates demanded opposite things and the session could not end any other way.

## 1. NESTED_AUDIT

Input: eight `entry` elements under `auditLog application="DocVault" version="2"` (lines 3 to 53): three logins (a1, a3, a5), three opens of a document (a2, a4, a6), two logouts (a7, a8). All dated 17 June 2020.
The sample was 2134 of 2153 bytes: the cut fell inside the closing tag of a8 (line 53), so the sample holds seven records. a8 is a logout like a7, so nothing of a new kind was missed.
`corpus.jsonl` has 15 lines for those seven records (a1 and a7 five times each). The outputs of the repeats are identical; it is only noise.

### 1.1 Lenient (session 2219): acceptable

Came from `admit` (turn 7) after five answers fell short on conformance (scores 0, 0, 0, 0.57, 0.57). 0.57 is 4 of 7: the logins and logouts validated and the three opens did not, so the model's difficulty was the content of `View`. No Unknown is written.

- Seven events for seven records. Login is `Authenticate/Logon`, logout `Authenticate/Logoff`, open is `View`. User, `Device/HostName` (web01, web02), `Client/IPAddress` and time are right on every record. No outcome is written, and the records state none.
- a8 (lines 48 to 53): **inferred** to be a correct logoff for jim.
- `Environment` is `DocVault`: the stylesheet copies `/auditLog/@application` into it. The application name is not an environment; this is invented.
- `System/Name` and `Generator` are the constant `DocVault` although `@application` states it.
- The entry id (a1 to a8) and `version="2"` are dropped.
- The document is written as `View/Resource` with the file path in `URL` (`/vault/finance/q2.xlsx` is not a URL) and size and classification as text in `Description` (line 14: `size: 48213; classification: internal`).
- Department is kept as `User/Description` (`department: ops`), twice per logon event.
- An unknown `did` writes `Unexpected`. A child of `auditLog` that is not an `entry` is silently ignored (`apply-templates select="entry"`).

No model review (off under Lenient).

`findings.json`: three gates met, nothing else. It says nothing about the invented environment or the dropped id. Not false, but "scored 1.0" overstates it.

### 1.2 Standard (session 2229): acceptable, upper end

Came from `admit` (turn 7) after five conformance scores of 0. No Unknown is written.

- Seven correct events; a8 **inferred** correct.
- Better than Lenient in four ways: `System/Name` is read from `@application`; `Generator` is `DocVault version 2`, so the version is kept; department is `User/Groups/Group/Id`; any non-`entry` child of the root writes `Unexpected` rather than vanishing.
- `Environment` is the feed name (`LF12-10-A-NESTED_AUDIT-EVENTS`), from `(stroom:meta('Environment'), stroom:meta('Feed'))[1]`.
- The entry id is dropped.
- The document is `View/Object` with `Type` `document`, the path as `Id`, and size and classification as text in `Description`. The schema has `File/Size`, and classification has its own element (Strict's draft used it).

**Model review: verdict fail. The verdict is too harsh and the review is inconsistent.**

- True: `Environment` is the feed name. It is raised seven times, once per record, each marked blocking. It is one fault of the stylesheet, not seven.
- True and rightly non-blocking: size and classification are only prose. Its remark that "the size has no unit stated" is trivial; the record states none (line 14).
- Missed: the entry id is dropped, the only real loss in this draft.
- Verdict: by the letter of the review prompt ("blocking only where an event says something false") it is defensible. But the same reviewer, on the same fault, said "confirm that is the intended meaning", non-blocking, and passed RECORDS_JSON Standard; and it did not mention it at all in NESTED_AUDIT Strict, whose draft also writes the feed name. The schema makes `Environment` mandatory and the transform prompt lists it as needed, yet no record holds one, so the model must write the feed name, an empty element or a constant. Failing a translation for that is failing it for something it cannot do right. Under Strict this verdict would have opened another round for nothing.

`findings.json`: the review is stored as eight near-identical lines and then the summary. A person approving sees "scored 1.0" beside a failed review whose only blocking point is the environment. Noisy rather than false.
There is no TIMES entry, although TIMES is advice under Standard and every event is dated six years before the stream. Either advice other than the model's review is not stored in the findings, or the check did not run; I could not tell which from the pack. (Had it been shown, it would have been a false alarm.)

### 1.3 Strict (session 2232): PARKED, 551,479 tokens

What happened, from `turns.txt`:

1. Turns 2 to 6: five answers short on conformance.
2. Turns 7 and 8 (`admit`): short on TIMES, score 0. The events were dated 2020 as the records say; the stream was received in 2026; the window is 365 days.
3. Turn 9 (`admit`): passed every gate. This is `transform.xsl`. It reads the time with
   `stroom:format-date(substring-after(when, '-'), "MM-dd'T'HH:mm:ss.SSSX", $zone)`:
   it cuts the year off the timestamp so that Stroom supplies one from the stream.
4. Turn 10: the model's review failed it: "every TimeCreated carries year 2026 instead of the record's 2020".
5. Turns 11 to 20: ten more answers, all short on TIMES at 0. **Inferred**: each wrote 2020 again, as the review asked.

**The times gate was wrong for this stream, and it caused the fault it exists to prevent.**
The records carry a full ISO 8601 instant with a four-digit year and a zone (line 4: `2020-06-17T08:00:00.000Z`). Writing that instant is the only right answer.
The gate's own feedback tells the model what to do instead. `TimesScorer.outOfWindow` ends: "A timestamp that does not carry its year must take it from the stream, with stroom:format-date(value, pattern), rather than being given one." Haiku did exactly that to a timestamp that does carry its year.
The honest stylesheets the gate refused are not in the pack (only the one that passed is kept), so that they were right is inferred from the turns, the review and the two sibling sessions.

**The one stylesheet that passed (turn 9) is poor**: all seven times are wrong by six years. No mechanical check noticed: fidelity, literals and conformance all passed it.
Apart from the time it is the best of the three NESTED_AUDIT drafts for the document: `Object/Classification/Text` holds the classification, and the entry id is kept (in the object's `Description`, for opens only). Weaknesses: department is written into the document's `Description`, where it does not belong, and only for opens; logins and logouts lose the entry id and department; `Environment` is the feed name; `TypeId` is prefixed (`DocVault:login`).
With the time line restored it would be acceptable.

No Unknown was written at any `admit` turn that passed.

**Model review: verdict fail, and it is right.** This is the review doing what no other check did.

- True and rightly blocking: the year is invented (seven objections, one per record; again one fault).
- True and rightly non-blocking: logins and logouts do not carry the entry id or the department (four objections).
- Missed: `Environment` is the feed name, which this same reviewer called blocking in the Standard session. Department placed in the document's description.
- Its explanation is accurate: "the stylesheet strips the year before formatting".

`report.json` is misleading in three ways:

- "Couldn't translate what's left as marked Unknowns": nothing was left to translate. Every record was translated at every turn.
- It does not say that one answer passed all the gates and was then refused by the review, which is the whole story.
- Its suggestions are "leave the AI a note about what its answers get wrong" and "answer this step yourself". The answers were right. The useful suggestion, to widen the times window or make the check advice for this feed, is not offered.

## 2. NESTED_ENTRIES

Input: three `entry` elements under `log/entries` (lines 4 to 21), all logins, dated 17 June 2020. Each has a user (`actor/login`) and `session/host` (web01, web02, web01). The whole stream fitted in the sample.
Because the records are grandchildren of the root and no boundary was settled, the corpus holds one "record": the whole document.

A point common to all three sessions: **`session/host` is written as `Client/HostName`, with an empty `<Device/>`.**
I judge this wrong. web01 and web02 are shared by different users (jim and pete both on web01) and are named like servers; in the sister feed NESTED_AUDIT the same element sits beside a separate `client ip` and all three sessions there wrote it as `Device`. The LF18N drafts wrote it as the device.
An analyst reading these events sees "jim logged on from client web01" and no device at all.
It is arguable from this feed alone (`session/host` could be read as where the session came from), which is why it costs one grade and not two.

### 2.1 Lenient (session 2231): acceptable

Passed at the transform step on the second answer (15,679 tokens). Not from `admit`.

- Three `Authenticate/Logon` events, one per entry, with the right user and time. No outcome, and none is stated.
- Host as client with an empty `Device`, as above.
- `Environment` is the feed name. `System/Name` and `Generator` are the constant `DocVault` although `log/@application` states it.
- The entry id is dropped.
- Any `did` other than `login` writes `Unexpected`: the first logout will be marked, not guessed. Good.

`findings.json`: three gates met. Completeness scored 1 for a "record" that is the whole document; **inferred**: with one record, completeness cannot notice a dropped entry.

### 2.2 Standard (session 2242): acceptable

Passed at the transform step on the fourth answer (one short on PERMITTED, two on conformance). Not from `admit`.

- The same three events. The entry id is kept as `EventSource/EventId` (e1, e2, e3), a good choice.
- `Environment` is empty (`<Environment/>`), an empty mandatory element. `System/Name` is still a constant.
- Host as client with an empty `Device`.

**Model review: verdict pass, no objections. The verdict is tolerable, but the review missed everything there was to find.**

- What it states is true: three events, right times, users, type and action, no invented outcome. It lists the "hosts (web01, web02, web01)" as correct without noticing they are written as the client.
- Missed: host under `Client`; empty `Device`; empty `Environment`. The reviewer that failed NESTED_AUDIT Standard seven times over for a feed name in `Environment` passed an empty one here without comment.

`findings.json`: nothing misleading beyond repeating the review's summary. No TIMES entry, as in 1.2.

### 2.3 Strict (session 2243): PARKED, 244,395 tokens

Ten answers, five at the transform step and five at `admit`, every one short on YIELD at exactly 0.333.

**Cause confirmed.** `Learning.boundary` returns null for a chain that does not begin with the Data Splitter unless the flow settled one, and this flow has no split step (`turns.txt`: chain, transform, admit). `YieldScorer` then counts records with `Records.parsed(xml)`, which counts the root's element children: `log` has one child, `entries`. Three events from one record is 3 against an expected 1, scored min/max = 0.333 against a threshold of 0.9.

**The yield gate was wrong; the refused stylesheet was right to write three events.**
`last-refused-transform.xsl` writes one logon per `entry`, reads `System/Name` from `@application`, leaves `Environment` empty and marks any other `did` as `Unexpected`. It is the same shape as the Standard draft that passed conformance, so it is **inferred** valid. It has the same client/device fault and drops the entry id. Grade had it been drafted: acceptable.
Its header comment shows the model understood its position: "None of the feedback names a record kind that cannot be translated, so no LearningFlowUnknown admission is added." The five `admit` turns could not have helped.

**Inferred: fixing yield alone would not have saved this session.** The dates are 2020, so the times gate would have refused it next, as in 1.3. The comment ("timestamps carry the year 2020 as written, so it is read as written") suggests the times shortfall was already in the feedback.

No model review (never reached). `report.json`: same faults as 1.3. "It finds too few or too many records" is the check's view, not the truth, and the suggestions do not include the one that works (settle the record boundary, or lower the bar: `YieldScorer`'s own message says "a person can lower it").

## 3. RECORDS_JSON

Input: one JSON object with `source: api-gateway` and an `events` array of twelve (lines 4 to 15): nine logins (seven success; failures at lines 8 and 13) and three logouts (lines 7, 11, 15) with a `session` of id and seconds. All dated 21 September 2026.
The sample was 1646 of 2044 bytes: ten events (lines 4 to 13). Lines 14 and 15 are a successful login and a logout, both kinds the sample held.
Chain: `JSONParser -> XSLTFilter`. The parser gives `<map><map>…</map></map>`; no boundary was settled, so the corpus holds one "record" with ten events.

### 3.1 Lenient (session 2238): acceptable, lower end

Passed at the transform step on the fifth answer (conformance 0, 0, 0.8, 0.8; 0.8 is 8 of 10, so the two logouts in the sample were the invalid ones). Not from `admit`.

- Ten events for ten entries: `Authenticate/Logon` with `Success` true or false as stated, `Authenticate/Logoff` with no outcome. Host as `Device/HostName`, client address and port, user and time are right on every one.
- **`System/Name` and `Generator` are empty on every event** (`<Name/>`, `<Generator/>`). The stylesheet reads `ancestor::map[2]/string[@key='source']`; the parser's double `map` wrapper puts `source` on `ancestor::map[1]`. `api-gateway`, the only thing that says what system this is, is lost.
- `Environment` is empty (`stroom:meta('Environment')`).
- Logout: the session id is written as `EventSource/SessionId` (line 7: `s-0703`), the best placing in any of the three sessions. The session's `seconds` (240) is dropped.
- A login whose outcome is neither value, and any other `kind`, write `Unexpected`.
- Lines 14 and 15: **inferred** right.

`findings.json`: three gates met, "scored 1.0". This is the most misleading clean bill in my nine sessions: three mandatory elements are empty in every event and nothing says so. Conformance passes because `xs:string` accepts an empty string.

### 3.2 Standard (session 2244): good

Came from `admit` (turn 7) after five answers short on conformance (0, 0, 0.2, 0.2, 0.2). No Unknown is written.

- The same ten events, all right, with `System/Name` and `Generator` read from `source` (`api-gateway`).
- Logout keeps both session fields, as `EventDetail/Description` (`Session s-0703 ended after 240 seconds`). `EventSource/SessionId` would be better for the id.
- `Environment` is the feed name.
- It is strict about shape: a login must have a known outcome and no session, a logout a session and no outcome; anything else writes `Unexpected`. Safe.
- Lines 14 and 15: **inferred** right.

**Model review: verdict pass, one non-blocking objection. The verdict is right.**

- True: `Environment` is the feed name, raised once for the record as a whole and not blocking. This is the proportionate treatment, and the opposite of what the same reviewer did in 1.2.
- "12 events for its 12 entries" is true of the whole stream, which is what the review is shown when no boundary is settled (`ModelReview` cuts records from the whole input). The corpus holds ten.
- Garbled but harmless: "outcomes are right for the 4 failed or successful logins". There are nine logins, two of them failures.
- Missed: the session id has a typed home. Nothing important.

`findings.json`: the summary is cut off mid-word ("Check the Environ…") and the objection follows; otherwise fine.

### 3.3 Strict (session 2236): PARKED, 362,683 tokens

Ten answers, every one short on YIELD at exactly 0.1.

**Cause confirmed**: `/map` has one child, so ten events from one record is 10 against 1, scored 0.1.

**The yield gate was wrong. The refused stylesheet is right in meaning, but I do not think it is schema-valid.**
`last-refused-transform.xsl` writes the same events as Standard, with `System/Name` from `source` and the path anchored (`map/map/array[@key='events']/map`). For a logout it writes `<Description>` *inside* `Authenticate`, after `User`. `AuthenticateComplexType` (XSD line 1085 onwards) allows `Action`, `LogonType`, one of `User`/`Device`/`Group`, `Outcome`, `Data`; it has no `Description`. So the logouts (lines 7 and 11 of the sample) would fail conformance. **Inferred from the schema, not run.**
So, had yield not blocked it, this answer would probably have fallen short on conformance at 0.8, the same score the Lenient session got twice. Whether the model would have corrected it with tries to spare cannot be known; the yield gate consumed all ten.

No model review (never reached). `report.json`: as 2.3.

## 4. Across the three feeds

### 4.1 How accurate was Haiku's review?

| Session | Verdict | Was it right? | Notes |
|---|---|---|---|
| NESTED_AUDIT Standard | fail | Too harsh | One true fault (feed name as `Environment`) counted seven times as blocking; missed the dropped entry id |
| NESTED_AUDIT Strict | fail | Right | Caught an invented year that every mechanical gate passed; explained the cause correctly |
| NESTED_ENTRIES Standard | pass | Tolerable | Missed host-as-client, empty `Device`, empty `Environment` |
| RECORDS_JSON Standard | pass | Right | One proportionate non-blocking note; a miscount in the summary |

- It states no outright falsehood about any event in four reviews. Its facts can be trusted.
- It is not consistent about what blocks. The same fault was seven blocking objections, one non-blocking objection, and no mention, in three sessions. `CheckPreset` already says so ("it is not consistent about what blocks"); this run shows it on a single field.
- It repeats one stylesheet-level fault per record, which spends the 20-objection limit and floods `findings.json`.
- It checks values against the record well (times, users, outcomes) and checks placement badly: it did not notice a host written as the client, or elements left empty.
- Its one decisive contribution is the most important finding in this pack: the only check that compares what the event says with what the record says is the model's review.

### 4.2 Did the mechanical checks mislead?

- **YIELD** (Strict): wrong in both sessions it decided. It cost 607,000 tokens and two translations that were right or nearly right.
- **TIMES** (Strict): wrong for a stream of old data, and its feedback text actively instructed the fault.
- **CONFORMANCE**: passes empty mandatory elements (`Name`, `Generator`, `Environment`, `Device`), so "scored 1.0" sits on drafts with nothing in them (3.1, 2.2).
- **COMPLETENESS**: with no boundary there is one record, so it is satisfied by any event at all (inferred).
- **`report.json`** for all three parked sessions blames the answers and names the exhaustion step, when the answers were right and exhaustion was irrelevant.
- **`findings.json`** shows no advice check other than the model's review, so I cannot tell whether TIMES and LITERALS ran under Lenient and Standard.

### 4.3 What would have helped these scenarios learn, and learn correctly

In order of value.

1. **Settle a record boundary for XML and JSON chains.**
   `Conversation.split` already asks which element or array holds the records; these flows did not include it. Either run it whenever the chain does not start with the Data Splitter, or settle it mechanically: the deepest element (or array) whose children repeat and together hold nearly all the document.
   Evidence: 2.3 and 3.3 parked on it; 2.1, 2.2, 3.1 and 3.2 were judged as one record each, which empties completeness, the review's record numbers and the corpus of meaning. `Learning.boundary`'s own comment notes that a null boundary also means the whole stream is held in memory.

2. **Until a boundary is settled, do not let YIELD decide.**
   In `YieldScorer`, when `step.boundary()` is null and the input is XML, return empty, or at least do not penalise more events than records. One document becoming many events is the normal case there, not a fault.

3. **Make TIMES tell a missing year from an old one.**
   Before failing an event, look for its written year (or the whole instant) in the record. If the record holds it, the time is faithful and old, which is a note for the person ("this stream's events are from 2020"), not a shortfall. Change the feedback text: it must not tell the model to take the year from the stream unless the check has established that the record has none.
   Evidence: 1.3, where the text was followed to the letter.

4. **Add a mechanical time-fidelity check.**
   Where the record contains a full instant, the event's `TimeCreated` must be that instant. This is cheap, objective and would have refused the turn 9 stylesheet of 1.3 without needing the model's review. Today only the review stands between a year-stripping stylesheet and approval, and under Standard the review is advice.

5. **Stop when the same gate gives the same score again and again, and do not enter `admit` for shortfalls an admission cannot cure.**
   Ten answers at exactly 0.333, ten at exactly 0.1, twelve at 0 on TIMES. The report says "every answer fell short the same way, so more tries may not help" only after all were spent. Park after two or three identical shortfalls on a check whose score did not move, and skip the exhaustion step when the failing check is YIELD (too many) or TIMES. My three parked sessions used 1.16 million tokens between them, most of it after the outcome was settled.

6. **Detect contradictory gates.**
   When a candidate passes the mechanical gates, fails the review, and the next answers fail a mechanical gate the earlier one passed, the gates disagree. Park at once and say so, naming both, rather than run ten more turns (1.3, turns 11 to 20).

7. **Give `Environment` a source, and tell the reviewer what it is.**
   The schema requires it, the transform prompt (`Templates.TARGET_STRUCTURE`) lists it as needed, and no record in these feeds holds one. Nine sessions produced: the application name, the feed name (five times), and empty (three times). Supply it from the Learning Flow document or the feed's metadata, tell the model to write exactly that, and tell the reviewer that this value is supplied and not to be judged. This removes the only blocking objection of 1.2. The LF18N review made the same recommendation; this run shows the cost of not doing it has grown now that a reviewer judges it.

8. **Tighten the review prompt.**
   - One objection per fault of the stylesheet, listing the records it affects, not one per record.
   - Ask it to check placement explicitly: for each of user, device and client, is the value in the element that fits its role; is any mandatory element empty.
   - Say what is never blocking: a value the flow supplies (environment), and a field kept as text rather than typed.

9. **Report empty mandatory elements mechanically.**
   An empty `System/Name`, `Generator` or `Device` in every event of the sample is a certain fault and trivially detected. It would have caught the `ancestor::map[2]` bug in 3.1, where no review runs. As LF18N noted, the risk is that refusing an empty element invites a constant; that risk goes once item 7 supplies `Environment`, and for `Name` and `Generator` the feedback can name the field of the input most likely to hold it.

10. **Fix the schema guidance that costs conformance turns.**
    Seven of nine sessions spent tries on conformance and four exhausted the transform step on it. The scores say where: 0.57 in NESTED_AUDIT is the three opens (`View`), 0.8 in RECORDS_JSON is the two logouts (extra data on `Authenticate`).
    - The sentence in `TARGET_STRUCTURE`, "a Description is a child of the branch's element, never the branch", is hard to read and may be why 3.3's answer put `Description` inside `Authenticate`. Say plainly: `Authenticate` holds no `Description`; put extra facts in `EventDetail/Description` or in `Data` items; a session id goes in `EventSource/SessionId`.
    - When conformance fails, give back the allowed children, in order, of the element that failed (from the XSD), not only the validator's message.

11. **Describe the JSON parser's output in the prompt.**
    State that the document is `/map/map` and show the path to a top-level field. One session read the wrong ancestor (3.1), one used `//` to avoid the question (3.2).

12. **Make the parked report tell the truth.**
    Name the check and what it counted ("3 events from 1 record; a record here is a child of `log`"), offer the actions that work (settle the boundary, lower the ratio, widen the times window, make the check advice), and do not describe a session that translated every record as unable to "translate what's left".

13. **Sharpen Device against Client in the prompt.**
    Add: a host that several users' sessions share, or that sits beside a separate client address, is the device. Evidence: all three NESTED_ENTRIES sessions wrote `session/host` as the client and left `Device` empty, while all three NESTED_AUDIT sessions, given a client address beside it, got it right.

14. **Presets.**
    Strict parked all three of my feeds, and in each case the gate that parked it was wrong. YIELD and TIMES should not be gates in any preset until items 1 to 3 are done; `CheckPreset`'s own comment on TIMES says it should not refuse "until it has proved on real feeds that it does not give false failures", and it has now given one.
    The model's review earned its place as a gate in 1.3 and lost it in 1.2. Keep it as a gate only for objections in categories it is reliable on (a value that contradicts the record), and treat its others as advice.

### 4.4 Smaller observations

- A sample limit that cuts 19 bytes from the end of a stream drops a whole record (1, a8). Where the remainder is this small, show it all.
- `corpus.jsonl` for NESTED_AUDIT repeats two records five times each.
- Summaries in `findings.json` are truncated mid-word (3.2).
- XSLT drafts still drop the entry id in four of six NESTED sessions; the LF18N suggestion of a field-coverage report for XSLT still stands.
