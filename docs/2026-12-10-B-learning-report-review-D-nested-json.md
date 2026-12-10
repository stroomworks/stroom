# LF12-10-B review D: NESTED_AUDIT, NESTED_ENTRIES, RECORDS_JSON

10 December 2026

Nine sessions: three feeds, each learned as XSLT by Claude Haiku under Lenient, Standard and Strict.
None was served. Each is judged from `corpus.jsonl` (what it wrote for the sample) and from the logic of `transform.xsl` against the whole `input.txt`; anything about records outside the sample is marked **inferred**.
Nothing was run: the schema validity of a refused stylesheet is read from `event-logging-v4.1.0.xsd`, not tested.
Line numbers are lines of `input.txt`. Grades follow section 1 of the LF18N review (good / acceptable / poor).
The run is judged on its own first; the comparison with LF12-10-A follows each session.

## Summary

| Feed | Lenient | Standard | Strict |
|---|---|---|---|
| NESTED_AUDIT | **acceptable** (A: acceptable) | **acceptable**, upper end (A: acceptable, upper end) | **acceptable**, upper end (A: PARKED; its one passing stylesheet was poor) |
| NESTED_ENTRIES | **acceptable** (A: acceptable) | **acceptable**, a little worse than A (A: acceptable) | **PARKED** on yield; the refused stylesheet is **acceptable** and the gate was wrong (A: the same) |
| RECORDS_JSON | **acceptable** (A: acceptable, lower end) | **acceptable** (A: good) | **PARKED** on yield; the gate's reason was wrong, but the last refused stylesheet is **poor** (A: right in meaning, not schema-valid) |

The main points:

- **Every event's year is right.** All 7 + 7 + 7 events of NESTED_AUDIT, 3 + 3 of NESTED_ENTRIES and 10 + 10 of RECORDS_JSON carry the record's own instant, 21 September 2026, to the millisecond. The three refused or parked stylesheets also read the whole timestamp with a pattern that includes the year. No stylesheet in this pack strips a year.
- **The re-dating removed the fault of LF12-10-A; it did not test the fix.** NESTED_AUDIT Strict drafted at the first attempt that passed conformance, for 106,081 tokens against 551,479 in A. With the dates inside the window, the times gate never pressed the model to drop the year, so the new "How Stroom handles times" paragraph was never called on to catch anything in my feeds. What it did do is visible: three of the four reviews now say explicitly that the times keep their year or their `Z`, and none raised a false objection about a time.
- **The yield gate parked the same two Strict sessions for the same reason**, at exactly the same scores (0.333 and 0.1), for 579,022 tokens between them.
- **No draft came from the exhaustion step this time.** The six drafts all passed at the transform step. The `admit` step was entered only by the two parked sessions, where it could not help. Four of the six drafts passed on the fifth and last answer of the transform step, so this was a matter of luck more than of improvement.
- **No draft holds a marked Unknown or a skip.**
- **Haiku's review was accurate about facts but inconsistent about loss.** It failed RECORDS_JSON Standard for dropping the session id and duration of a logout (rightly), and passed three translations that drop the entry id without mentioning it.

## 1. NESTED_AUDIT

Input: eight `entry` elements under `auditLog application="DocVault" version="2"` (lines 3 to 53): three logins (a1, a3, a5; lines 3, 16, 29), three opens of a document (a2, a4, a6; lines 9, 22, 35) and two logouts (a7, a8; lines 42, 48). All are dated 21 September 2026, 08:00:00 to 08:03:30 UTC.
The sample again holds seven records: a8 (lines 48 to 53) is cut. It is a logout like a7, so nothing of a new kind was missed.
`corpus.jsonl` has 15 lines for those seven records (a1 and a7 five times each, with identical outputs), as in A.

Common to all three drafts: one event per entry; login is `Authenticate/Logon`, logout `Authenticate/Logoff`, open is `View`; the user, `Device/HostName` (web01, web02), `Client/IPAddress` and the time are right on every record; no outcome is written and the records state none; `Generator` is `DocVault version 2`, so the version is kept; an unknown `did` writes `Unexpected`; **the entry id (a1 to a8) is dropped**; a child of `auditLog` that is not an `entry` is silently ignored. a8 is **inferred** to be a correct logoff for jim in each.

### 1.1 Lenient (session 2782): acceptable

Passed at the transform step on the fifth answer (conformance 0, 0, 0.57, 0.57; 0.57 is 4 of 7, so the three opens were the invalid ones). Not from `admit`.

- **`System/Name` is empty on every event.** Line 29 of the stylesheet reads `@application` in the context of `entry`, which has no such attribute; the next lines read `../@application` correctly for `Generator`. So `DocVault` appears in `Generator` and not in `Name`.
- `Environment` is empty (`stroom:meta('Environment')`).
- Department is written as `User/Groups/Group/Name` (`ops`, `sales`), the best placing of the three drafts.
- The document is `View/Object` with `Type` `Document`, the path as `Id`, `Classification/Text` (`internal`, `confidential`) and the size as text in `Description` (`size 48213 bytes`). The unit "bytes" is the model's assumption; line 14 states none.

No model review (off under Lenient).

`findings.json`: three gates met, nothing else. "Scored 1.0" sits on a draft with two empty mandatory elements in every event. Conformance passes them because `xs:string` accepts an empty string.

Compared with A (acceptable, from `admit`): the same grade for different reasons. A's draft invented `DocVault` as the environment and wrote the path as a URL; this one models the document and the department better and leaves `Name` empty through a path bug.

### 1.2 Standard (session 2796): acceptable, upper end

Passed at the transform step on the fifth answer (conformance 0, 0, 0, 0.57). Not from `admit`.

- `System/Name` is read from `../@application`. `Environment` is the feed name (`LF12-10-B-NESTED_AUDIT-EVENTS`), from `stroom:meta('Feed')` when the stream carries no environment.
- Department is text in `User/Description` (`department ops`).
- The document is `View/Document` with the path as both `Id` and `Name`, and classification and size as text in `Description` (`classification internal; size 48213 bytes`). The schema has a `Classification` element, which the other two drafts used.

**Model review: verdict pass, three non-blocking objections. The verdict is right.**

- True and rightly non-blocking: `Name` repeats the path, and size and classification are only prose. It is raised three times, once per open (records 2, 4 and 6); it is one fault of the stylesheet.
- Missed: the entry id is dropped, which by the prompt's own rule ("loses what the record says") is the one thing here that could block. `Environment` is the feed name; in A the same reviewer raised exactly this seven times as blocking and failed the draft, and here it is not mentioned.
- Times: the summary says the events carry "Z-suffixed times". There is no false objection about a time.

`findings.json`: the review's summary and its three near-identical lines. Nothing false. No TIMES or LITERALS entry is stored although both are advice under Standard, as in A.

Compared with A (acceptable, upper end, from `admit`, review verdict fail): the translation is of the same quality. The review went from fail to pass on a draft with the same `Environment`; the prompt did not change on that point, so this is the reviewer's own inconsistency, not an effect of the times paragraph.

### 1.3 Strict (session 2798): acceptable, upper end

Passed at the transform step on the fifth answer (conformance 0, 0, 0.57, 0.57), then passed the review at the first candidate. Not from `admit`. 106,081 tokens.

- The time is read whole: `stroom:format-date(when, 'yyyy-MM-dd''T''HH:mm:ss.SSSX', $zone)`. All seven events carry the record's year. Nothing like A's `substring-after(when, '-')` appears.
- `System/Name` is read from the root. `Environment` is empty.
- The document is `View/Document` with the path as `Id`, `Classification/Text`, and the size as text (`size: 48213`), with no unit added.
- Department is text in `User/Description`.
- `TypeId` is `DocVault login`, `DocVault open`, `DocVault logout`: the application name joined to the code with a space. The raw code alone would be better.

**Model review: verdict pass, two non-blocking objections. The verdict is right; the summary overstates.**

- True and rightly non-blocking: `Environment` is empty in every event. It is raised once, against record 1, and described as applying to every event, which is the proportionate form.
- Trivial, and partly false: "the size is written with no unit. The record gives bytes". The record gives no unit (line 14, `size="48213"`), so writing none is the faithful choice.
- False in the summary: "No values are invented or lost". The entry id is lost on every record.
- Missed: the entry id; the prefixed `TypeId`.
- Times: "the record times keep their year and Z zone". This is the new paragraph at work: the reviewer checked the year and said so. It was true.

`findings.json`: lists COMPILE, COMPLETENESS, YIELD, CONFORMANCE, QUALITY, RULES and the review. TIMES, LITERALS and FIDELITY are gates under Strict (`CheckPreset`) and are not listed, although other met checks with no findings are. A person approving cannot see that the times gate was applied and met, which after LF12-10-A is the thing they would most want to see. I could not tell from the pack why they are absent.

Compared with A (PARKED; the one stylesheet that passed moved every time from 2020 to 2026): this is the session the rerun was for, and it is cured. But note what cured it: the dates are now inside the times window, so the gate that drove the fault never fired. A stream of data older than the window would meet the same gate with the same feedback text. **Inferred**: the times paragraph would help the reviewer catch a stripped year again, as it did in A without the paragraph, but nothing in this pack shows it.

## 2. NESTED_ENTRIES

Input: three `entry` elements under `log/entries` (lines 4 to 21), all logins, dated 21 September 2026 at 08:00, 08:01 and 08:02 UTC. Each has a user (`actor/login`) and `session/host` (web01, web02, web01). The whole stream fitted in the sample.
The records are grandchildren of the root and no boundary was settled, so the corpus holds one "record": the whole document.

Common to all three stylesheets, exactly as in A: **`session/host` is written as `Client/HostName`, with an empty `<Device/>`**; `System/Name` and `Generator` are the constant `DocVault` although `log/@application` states it; the entry id (e1 to e3) is dropped; any `did` other than `login` writes `Unexpected`, so the first logout will be marked and not guessed.
I still judge the host placement wrong, for the reasons given in A (web01 is shared by jim and pete, lines 7 and 19, and in the sister feed the same element sits beside a separate client address and is written as the device). It costs one grade.

### 2.1 Lenient (session 2801): acceptable

Passed at the transform step on the second answer (14,799 tokens). Not from `admit`.

- Three `Authenticate/Logon` events with the right user and time (lines 5, 11, 17). No outcome, and none is stated.
- `Environment` is empty.

`findings.json`: three gates met. Completeness scored 1 for a "record" that is the whole document; **inferred**: with one record it cannot notice a dropped entry.

Compared with A (acceptable): the same translation in all that matters.

### 2.2 Standard (session 2799): acceptable

Passed at the transform step on the second answer (20,399 tokens). Not from `admit`.

- The same three events.
- **`Environment` is `DocVault`**, read from `/log/@application`. The application name is not an environment; this is invented, and worse than leaving it empty because it looks like a value.

**Model review: verdict pass, no objections. The verdict is tolerable; the review found nothing of what there was to find.**

- What it states is true: three logins, each one event, in order; times, users and type right; "the times keep their Z"; no outcome invented. "The unused skip branch is untested here" is true and harmless.
- It says the host is "correct" without noticing it is written as the client and that `Device` is empty.
- Missed: `Environment` holds the application name, which is exactly the "invented" fault it failed NESTED_AUDIT Standard for in A. The entry id is lost, which by the prompt's rule is blocking, and which the same reviewer treated as blocking for a session id in 3.2.

`findings.json`: the review's summary only. "Record 1's three logins" shows the person the boundary problem without naming it. No TIMES entry.

Compared with A (acceptable; kept the entry id as `EventSource/EventId` and left `Environment` empty): a little worse on both points. The review is as blind as it was.

### 2.3 Strict (session 2797): PARKED, 222,188 tokens

Ten answers, five at the transform step and five at `admit`, every one short on YIELD at exactly 0.333.

**Cause confirmed, unchanged.** The chain is `XSLTFilter` alone and the flow settled no boundary, so `YieldScorer` counts records with `Records.parsed(input, null)`: the root's element children. `log` has one child, `entries`. Three events from one record is 3 against an expected 1, scored min/max = 0.333 against a threshold of 0.9.

**The yield gate was wrong; the refused stylesheet was right to write three events.**
`last-refused-transform.xsl` writes one logon per `log/entries/entry`, reads the whole timestamp, writes the feed name as `Environment` and marks any other `did` as `Unexpected`. It is the same shape as the two drafts that passed conformance, so it is **inferred** valid. It has the same client/device fault and drops the entry id. Grade had it been drafted: acceptable.

**Inferred, and different from A:** fixing yield alone would now have let this session through. In A the 2020 dates meant the times gate would have refused it next; here the dates are inside the window.

No model review (never reached). `report.json` is as misleading as in A: "Couldn't translate what's left as marked Unknowns" when every record was translated at every turn; "it finds too few or too many records" as though that were the truth; and suggestions to leave the AI a note or answer the step, when the action that works is to settle the record boundary or lower the ratio.

Compared with A (PARKED on yield, 244,395 tokens, refused stylesheet acceptable): identical.

## 3. RECORDS_JSON

Input: one JSON object with `source: api-gateway` and an `events` array of twelve (lines 4 to 15): nine logins (seven success; failures at lines 8 and 13) and three logouts (lines 7, 11, 15), each logout with a `session` of id and seconds. All are dated 21 September 2026, 09:20 to 09:31 UTC.
The sample was 1646 of 2044 bytes: ten events (lines 4 to 13). Lines 14 and 15 are a successful login and a logout, both kinds the sample held.
Chain: `JSONParser -> XSLTFilter`. The parser gives `<map><map>…</map></map>` in the JSON namespace; no boundary was settled, so the corpus holds one "record" with ten events.

### 3.1 Lenient (session 2813): acceptable

Passed at the transform step on the fifth answer (conformance 0, 0, 0.2, 0.2). Not from `admit`.

- Ten events for ten entries: `Authenticate/Logon` with `Success` true or false as stated (false at lines 8 and 13), `Authenticate/Logoff` with no outcome. Host as `Device/HostName`, client address and port, user and time are right on every one.
- `System/Name` and `Generator` are `api-gateway`, read by an anchored path (`/json:map/json:map/json:string[@key='source']`).
- `Environment` is the feed name.
- **The logout's session is dropped entirely**: `s-0703` and 240 seconds (line 7), `s-0707` and 480 (line 11). The stylesheet never reads the `session` map. Line 15 (`s-0711`, 720): **inferred** dropped too.
- A login whose outcome is neither value, and any other `kind`, write `Unexpected`.
- Line 14: **inferred** right.

`findings.json`: three gates met, "scored 1.0". Nothing says that two fields of every logout are lost. No mechanical check looks for it in an XSLT draft, and no review runs under Lenient.

Compared with A (acceptable, lower end): A's draft lost `api-gateway` through a wrong ancestor path and kept the session id as `EventSource/SessionId`; this one does the reverse. The grade is the same.

### 3.2 Standard (session 2808): acceptable

Passed at the transform step on the fourth answer (conformance 0, 0.2, 0.2). Not from `admit`.

- The same ten events as 3.1, value for value, including `api-gateway` and the feed name as `Environment`.
- The same loss: the session id and seconds of each logout (lines 7 and 11; line 15 **inferred**).

**Model review: verdict fail, three blocking objections. The verdict is right.**

- True and, by the prompt's rule, rightly blocking: the session id and duration are written nowhere, and "the stylesheet never reads the session map". Raised three times, for events 4, 8 and 12; it is one fault.
- It reviewed all twelve entries of the stream ("All 12 records make one event each"), including the logout at line 15, which the corpus does not hold. That is useful here: its objection about event 12 confirms my inference for line 15.
- Missed: `Environment` is the feed name. Nothing else.
- Times: not mentioned beyond "correct time". No false objection.

This is the review's best result in my feeds: it found the only real fault of the draft, which every mechanical check had passed.
Under Standard the review is advice, so the draft stands with the finding beside it.

`findings.json`: the three blocking objections come first and the summary last, which reads well. "Scored 1.0" beside a failed review is still an odd pairing for the person approving.

Compared with A (good, from `admit`, review verdict pass): worse. A's draft kept both session fields in `EventDetail/Description`. The difference is the draw of the model, not a change in the system; the review noticed it, which is what it is for.

### 3.3 Strict (session 2804): PARKED, 356,834 tokens

Ten answers, five at the transform step and five at `admit`, every one short on YIELD at exactly 0.1.

**Cause confirmed, unchanged**: the outer `map` has one child, so ten events from one record is 10 against 1, scored 0.1.

**The yield gate's reason was wrong, but this time the last stylesheet it refused was not right.**
`last-refused-transform.xsl` writes one event per entry with the right time, system, device, client and user. But for a login it writes the outcome as

```xml
<Outcome><Description>success | failure</Description></Outcome>
```

with no `Success` element. The schema says of `Success`: "Can be omitted if true as this is the default" (`BaseOutcomeComplexType`, XSD line 1472). So the two failed logins (lines 8 and 13) would be written as events that read as successful, with the word `failure` only in free text. An analyst counting failed logons would find none. That is **poor**.
For a logout it writes `Outcome/Description` as `Session s-0703 lasted 240 seconds`: the data is kept, but in the outcome, where it does not belong. `Environment` is empty.
The stylesheet is **inferred** schema-valid (`Outcome` and its `Description` are allowed in `Authenticate`), so conformance would not have stopped it. **Inferred**: the review, which checks outcomes against the record well, would probably have refused it under Strict; no mechanical check would.

So the gate parked the session for a reason that is false (ten events from one document is correct), and in doing so happened to keep out a stylesheet that deserved to be kept out. This is the tenth answer, written at the fifth `admit` turn after nine identical refusals; the earlier answers are not in the pack and may have been better.

No model review (never reached). `report.json`: as 2.3. It adds, usefully, that the AI was shown 1646 of 2044 bytes.

Compared with A (PARKED on yield, 362,683 tokens; refused stylesheet right in meaning but with `Description` inside `Authenticate`, not schema-valid): the same park. The last answer has moved from invalid but truthful to valid but misleading.

## 4. Across the three feeds

### 4.1 How accurate was Haiku's review?

| Session | Verdict | Was it right? | Notes |
|---|---|---|---|
| NESTED_AUDIT Standard | pass | Right | One true stylistic point raised three times; missed the dropped entry id and the feed name as `Environment` |
| NESTED_AUDIT Strict | pass | Right | One proportionate note on the empty `Environment`; one trivial and partly false note on the unit; summary wrongly says nothing is lost |
| NESTED_ENTRIES Standard | pass | Tolerable | Missed host-as-client, empty `Device`, application name as `Environment`, dropped entry id |
| RECORDS_JSON Standard | fail | Right | Found the one real fault (session id and duration dropped), which no other check saw; raised three times |

- **No false blocking objection, and no false objection about a time.** The times paragraph did no harm. Its positive effect is that three of four summaries now state that the year or the zone was checked. Its main purpose, catching a dropped year, was not exercised: no draft dropped one.
- **It is inconsistent about loss.** The prompt makes "loses what the record says" blocking. The reviewer applied that to a session id and duration (3.2) and did not notice a dropped entry id in three reviews (1.2, 1.3, 2.2); in 1.3 it stated that nothing was lost. An id in an attribute seems to escape it where a nested object does not.
- **It is inconsistent about `Environment`**, now in the opposite direction from A: the feed name was seven blocking objections in A's NESTED_AUDIT Standard and is not mentioned in the same session here, nor in 3.2; the application name written as the environment (2.2) is not mentioned; an empty one (1.3) gets a fair non-blocking note.
- **It still repeats one stylesheet-level fault per record** (three times in 1.2, three times in 3.2). In 1.3 it did the right thing once: one objection, worded as applying to every event.
- **It still does not check placement.** Host as client with an empty device passed again as "correct".
- Its facts about values (times, users, outcomes, counts) are reliable, with the two small exceptions noted in 1.3.

### 4.2 Did the mechanical checks mislead?

- **YIELD** (Strict): wrong in both sessions it decided, as in A. 579,022 tokens.
- **CONFORMANCE**: passes empty mandatory elements. "Scored 1.0" sits on a draft with `System/Name` and `Environment` empty in every event (1.1) and on three more with an empty `Environment` or `Device`.
- **COMPLETENESS**: with no boundary there is one record, so it is satisfied by any event (inferred), as in A.
- **Nothing mechanical reports a field of the input that no event carries.** The entry id is dropped by all five NESTED drafts and the refused one; the session is dropped by both RECORDS_JSON drafts. Only the review saw the second, and only under Standard.
- **`findings.json` under Strict does not list TIMES, LITERALS or FIDELITY**, though they are gates there and other met gates are listed (1.3).
- **`report.json`** for both parked sessions blames the answers and names the exhaustion step, as in A.
- TIMES gave no false failure this time, because the dates were moved to suit it.

### 4.3 What would help: LF12-10-A's section 5 confirmed, corrected and added to

The item numbers are those of section 4.3 of my LF12-10-A review.

**Confirmed, unchanged, and still first:**

- **Items 1 and 2 (settle a record boundary for XML and JSON chains; until then do not let YIELD decide).** The two parks are byte-for-byte the same failure. With the dates fixed, this is now the only thing standing between NESTED_ENTRIES Strict and a draft (inferred), so its value is clearer than in A.
- **Item 5 (stop on a repeated identical shortfall; do not enter `admit` for a shortfall an admission cannot cure).** Twenty answers at an unchanging score again. In 3.3 the extra turns also made the answer worse: the tenth answer, under pressure to change something, moved the outcome into free text.
- **Item 12 (make the parked report tell the truth).** Unchanged.
- **Item 9 (report empty mandatory elements mechanically).** New evidence: 1.1 has an empty `System/Name` in every event from a one-character path bug (`@application` for `../@application`), in a preset with no review. A's example was the same kind of bug in a different feed.
- **Item 7 (give `Environment` a source).** Nine stylesheets in this pack: empty four times, the feed name four times, the application name once. The reviewer's treatment of it ranged from silence to a fair note. The value should be supplied, and the reviewer told so.
- **Item 8 (tighten the review prompt): one objection per fault; check placement explicitly.** Both confirmed above.
- **Item 13 (sharpen Device against Client).** All three NESTED_ENTRIES stylesheets repeated the fault; six out of six across the two runs.
- **Item 10 (schema guidance that costs conformance turns).** Five of six drafts needed three or four refused answers on conformance, and four passed only on the last answer allowed. The same scores recur (0.57 in NESTED_AUDIT is the three opens; 0.2 in RECORDS_JSON is the logins), so the same two structures, the content of `View` and the outcome of `Authenticate`, are what the model cannot write from the prompt.

**Corrected:**

- **Items 3, 4 and 6 (TIMES and contradictory gates) are untested by this rerun, not fixed by it.** Moving the samples' dates removed the condition. The feedback text of the times check, which told the model to take the year from the stream, and the gate's inability to tell an old year from a missing one, are as they were (I did not find a change to them; only the review prompt changed). Old data will arrive on real feeds. Item 4, a mechanical check that the event's instant is the record's where the record holds a whole one, remains the proper defence: the review paragraph helps the reviewer, but the review is advice under Standard and off under Lenient.
- **A's remark that the review "earned its place as a gate" on times and "lost it" on `Environment` needs softening.** In this run it raised no blocking objection that was wrong, and its one fail was deserved. Its weakness here is what it misses, not what it blocks.

**Added:**

1. **A field-coverage report for XSLT drafts, given to the reviewer as well as to the person.** List each field or attribute of the sample whose values appear in no event (here: `entry/@id` in six stylesheets, `session/id` and `session/seconds` in two). It is cheap to compute from the corpus. Shown to the reviewer, it turns "notice what is missing", which it does unreliably, into "judge whether this loss matters", which it does well. Shown to the person approving, it replaces a bare "scored 1.0".
2. **State the outcome rule in the transform prompt and check it mechanically.** Where a record states a failure, the event must carry `Success` false; an `Outcome` with only a `Description` reads as success by the schema's default. A check that an `Outcome` element without `Success` or `Permitted` exists is trivial, and would have refused 3.3's last answer on its real fault.
3. **Tell the reviewer what counts as loss for an identifier.** Either say that a record's own id is expected to be kept (as `EventSource/EventId` or similar) and its loss is to be reported, or say it is not blocking. At present the same kind of loss fails one draft and is invisible in three.
4. **List every gate that ran in `findings.json`, met or not**, so that a Strict draft shows TIMES, LITERALS and FIDELITY as met.
5. **Treat a single run's grade with caution.** RECORDS_JSON Standard went from good to acceptable, NESTED_ENTRIES Standard lost the entry id it kept in A, and NESTED_AUDIT Lenient exchanged one fault for another, with no change to the system that bears on any of them. Differences of one grade between runs on these feeds are noise; the stable signals across both runs are the yield parks, the dropped ids, the client/device confusion and the unsettled `Environment`.

### 4.4 Smaller observations

- The sample limit again cuts a8 from NESTED_AUDIT for the sake of 19 bytes, and `corpus.jsonl` again repeats a1 and a7 five times each.
- The reviewer is shown the whole stream where no boundary is settled (twelve entries in 3.2 against ten in the corpus), so its record and event numbers do not match the corpus the person sees.
- The unit "bytes" is added to the size by two NESTED_AUDIT drafts (1.1, 1.2) although the record states none; the reviewer then criticised the one draft that did not add it (1.3).
