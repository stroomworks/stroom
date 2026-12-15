# LF12-11 review 5: NESTED_AUDIT and NESTED_ENTRIES (runs A, B and C)

11 December 2026

Eighteen sessions: two feeds, each learned as XSLT by Claude Haiku under Lenient, Standard and Strict, in three repeat runs.
Fourteen drafted and four parked. None was served.
Each draft is judged from `corpus.jsonl` and from the logic of `transform.xsl` against the whole `input.txt`; anything about records outside the sample, or about a refused stylesheet, is **inferred** and marked so.
Nothing was run. Schema validity of a refused stylesheet is read from `event-logging-v4.1.0.xsd`.
Line numbers are lines of `input.txt`. Grades follow section 1 of the LF18N review.

## Summary

| Feed, run | Lenient | Standard | Strict |
|---|---|---|---|
| NESTED_AUDIT A | **acceptable**, lower end; transform step; department lost on every record | **acceptable**, upper end; transform step | **acceptable**, upper end; **admit draft**, no Unknowns written; feed name as `Environment` |
| NESTED_AUDIT B | **acceptable**; transform step; department kept only on opens, and in the wrong place | **acceptable**; transform step; `Environment` is `version 2` | **acceptable**; transform step; `Environment` is `version 2` |
| NESTED_AUDIT C | **acceptable**, lower end; transform step; server host also written as the client's host name | **acceptable**; transform step; feed name as `Environment` | **parked** on conformance; last refused stylesheet was two element names from being the best of the nine |
| NESTED_ENTRIES A | **acceptable**, lowest of the six; transform step; host as client, `DocVault` invented as device name | **acceptable**; transform step; host as client, latent time-zone fault | **parked** on yield; gate wrong; refused stylesheet acceptable at best (empty `System/Name`, inferred) |
| NESTED_ENTRIES B | **acceptable**; transform step; host as client | **good**; transform step, first answer; host written as the device | **parked** on yield; gate wrong; refused stylesheet acceptable at best (empty `System/Name`, inferred) |
| NESTED_ENTRIES C | **acceptable**; transform step; host as client | **acceptable**; transform step; host as client, and the review said so | **parked** on yield; gate wrong; refused stylesheet acceptable |

LF12-10-B gave: NESTED_AUDIT acceptable, acceptable (upper), acceptable (upper); NESTED_ENTRIES acceptable, acceptable, parked.

The main points:

- **Every event's time is right.** All 56 sample events of NESTED_AUDIT (seven records in each of eight drafts) and all 18 events of NESTED_ENTRIES carry the record's own instant, 21 September 2026, in UTC to the millisecond. Every record is in `Z`, so no conversion is needed and none was made wrongly. No event states an outcome and no record states one.
- **No draft in these feeds is a keepBest fallback.** Every decision line reads "Awaiting review, scored 1.0". One draft came from the exhaustion step (NESTED_AUDIT A Strict) and it holds no marked Unknown. The revision-as-edit change was not exercised either: no review raised a blocking objection, and a revision follows only a blocking one.
- **Grades are stable; the translations are not.** Thirteen of fourteen drafts are acceptable, one is good, all score 1.0. Behind the same score the nine NESTED_AUDIT sessions treat `Environment` in three ways, the department in five and the document in three. The preset does not predict quality.
- **The yield gate parked NESTED_ENTRIES Strict in all three runs for the old reason**, at 0.333 each time. The new three-alike stop did its job here: each session cost about 89,700 tokens against 222,188 in LF12-10-B.
- **The new Gaps check is right in what it says and blind to most of what is lost.** It never reported a lost entry id (the values are too short for it to look for) and never reported the lost department (a substring of a file path hides it).

## 1. NESTED_AUDIT

Input: eight `entry` elements under `auditLog application="DocVault" version="2"` (lines 3 to 53): three logins (lines 3, 16, 29), three opens of a document (lines 9, 22, 35) and two logouts (lines 42, 48).
The model was shown 2134 of 2153 bytes, so the sample holds seven records and a8 (lines 48 to 53) is cut. It is a logout like a7. In every draft a8 is **inferred** to be a correct logoff for jim at 08:03:30. The Gaps findings speak of "8 of 8 events", which confirms that each draft wrote eight events over the whole stream.

Common to all eight drafts: one event per entry; login is `Authenticate/Logon`, logout `Authenticate/Logoff`, open is `View`; the user, `Device/HostName` (web01, web02), `Client/IPAddress` and the time are right on every record; no outcome is written and none is stated; an unknown `did` writes an `Unexpected` marker and is not guessed.
No draft writes the document's size as a structured value, and none uses `File` (which has `Path` and `Size`) in place of `Document`.
No draft keeps the entry id on every record: six drop it altogether and two keep it only on the opens.

A careful developer would have written: `System/Name` from `@application`, the version in `Generator`, the entry id in `EventSource/EventId`, the department as a group, and the open as `View/File` or `View/Document` with the classification in `Classification/Text` and the size kept.

### 1.1 Run A

**Lenient (session 3257): acceptable, lower end.** Passed at the transform step on the fourth answer. Not from `admit`.

- **The department is lost on all eight records** (lines 5, 11, 18, 24, 31, 37, 44, 50). The version (line 2) and the entry id are lost too.
- The document is `View/Resource` with the path as `URL`. A vault path is not a URL; `Document` or `File` would be right. Classification and size are text (`classification=internal; size=48213`).
- `System/Name` and `Generator` are read from `../@application`. `Environment` is empty.

What the approver reads: "scored 1.0" and one Gaps finding, "System/Environment is empty in 8 of 8 events: give it a value". That is true. Gaps does not mention the department, the entry id or the version, which are the real losses here. The reasons are in section 5.

**Standard (session 3259): acceptable, upper end.** Passed at the transform step on the second answer. Not from `admit`.

- `Generator` is `DocVault version 2`; the department is `User/Description` (`department ops`); the document is `View/Document` with the path as `Id`.
- The entry id is kept only on the three opens, in the document's description (`entry a2; size 48213; classification internal`). It is lost on the five logins and logouts (lines 3, 16, 29, 42, 48).
- `System/Name` is the constant `DocVault` although line 2 states it. `Environment` is read from the stream's metadata and is empty.

Model review: pass, no objections. The verdict is right. The summary is accurate except that it does not notice the entry id is kept on some records and not others. It says "Environment stays empty, which is correct", and two lines above it in `findings.json` Gaps says "give it a value". The approver is given two opposite instructions and no way to choose.

**Strict (session 3274): acceptable, upper end. This is the admit draft.** The transform step stopped after three answers at conformance 0 (the new rule), and the exhaustion step passed on its third answer (0, 0.57, 1). The stylesheet writes no marked Unknown, so the exhaustion step served here simply as three more tries.

- The department is `User/Groups/Group/Name`, the best placing. `Generator` keeps the version.
- A child of `auditLog` that is not an `entry` is marked `Unexpected`. This is the only draft of the eight that does not silently ignore one.
- **`Environment` is the feed name** (`LF12-11-A-NESTED_AUDIT-EVENTS`). Nothing in the record says so.
- The entry id is dropped. Size and classification are text.

Model review: pass, one non-blocking objection, that the entry id is lost. It is true and rightly not blocking. It missed the feed name in `Environment`.
`findings.json` now lists TIMES and LITERALS as gates that were met, which LF12-10-B's did not. Gaps says nothing, because a feed name is not empty.
The decision line does not say that the draft came from the exhaustion step. With no Unknowns in it that does no harm, but the approver cannot tell.

### 1.2 Run B

**Lenient (session 3490): acceptable.** Passed at the transform step on the third answer. Not from `admit`.

- **The department is written only on the opens, inside the document's description** (`department ops; size 48213`), as though it described the document. It is lost on the five logins and logouts.
- `Classification/Text` holds the classification, which is the right element. Only this draft and B Standard use it.
- `TypeId` is `DocVault.login`, with the prefix a constant. The raw code alone would be better.
- `Generator` is `DocVault v2`. `Environment` is empty. The entry id is dropped.

Gaps reports the empty `Environment` only.

**Standard (session 3499): acceptable.** Passed at the transform step on the fifth and last answer. Not from `admit`.

- **`Environment` is `version 2`.** The version of the log format is not an environment, and `Generator` loses it.
- The size is written as `size 48213 bytes`. Line 14 states no unit.
- `Classification/Text` is used. The department is `User/Description`. The entry id is dropped.

Model review: pass, one non-blocking objection, that `version 2` in `Environment` could mislead. It is true, proportionate and raised once for all records. It missed the entry id and the invented unit.
Gaps says nothing: `version 2` is not empty.

**Strict (session 3505): acceptable.** Passed at the transform step on the fourth answer and the review at once. Not from `admit`.

- `Environment` is `version 2` again. The size is given "bytes" again.
- The document has `Id` (the path), `Name` (the file name, derived) and a description that holds the entry id, classification and size. The entry id is lost on logins and logouts.
- There is no outer test of `did`: an unknown value writes a whole event with the `Unexpected` marker inside `EventDetail`. **Inferred**: the flow counts a marker nested in an event, so the record would still be marked, but the other drafts' shape is cleaner.

Model review: pass, no objections. The summary says "Nothing invented or lost found", which is false on both counts (the unit, and the entry id on five records), and that `version 2` in `Environment` is not a fault. The same reviewer raised exactly that as an objection in B Standard.
In `findings.json` the summary is cut off mid-word ("neither i…"), so the approver cannot read the sentence about `Environment` to its end.

### 1.3 Run C

**Lenient (session 3756): acceptable, lower end.** Passed at the transform step on the third answer. Not from `admit`.

- **`Client/HostName` is `session/host`**, so every event says the client at 10.1.2.3 is called web01. web01 is the server (it is also, rightly, `Device/HostName`). This is wrong on all eight events and an analyst searching client host names would be misled.
- `Environment` is `version 2`. `System/Name` and `Generator` are the constant `DocVault`.
- The department is a group, which is right. Size and classification are text. The entry id is dropped.

`findings.json` holds no finding at all: Gaps is met with nothing to say. This is the weakest AUDIT draft and the cleanest-looking report.

**Standard (session 3760): acceptable.** Passed at the transform step on the fourth answer. Not from `admit`.

- `Environment` is the feed name. `Generator` keeps the version.
- The department is in `EventDetail/Description` on logins and logouts and in the resource's description on opens, never on the user.
- The document is `View/Resource` with the path as `URL` and the file name as `Name`.
- The entry id is dropped.

Model review: pass, one non-blocking objection, that the entry id is lost. That is true. It goes on to say "No event has a place for it", which is false: `EventSource/EventId` exists (line 2291 of the schema) and `Data` would also do. It missed the feed name in `Environment`.

**Strict (session 3759): PARKED, 214,727 tokens.** The transform step stopped after three answers at conformance 0. The exhaustion step then used all five of its answers (0, 0.57, 0, 0.57, 0.57); the scores alternated, so the three-alike rule never fired there.

The last refused stylesheet is the most ambitious of the nine. It reads `System/Name` from the root, keeps the version in `Generator`, writes the department as a group, and tries to write the document with `Classification`, `Path` and `Size` as elements. It fails only on the opens (4 of 7 valid is 0.571): `Document` has no `Path` or `Size` (they belong to `File`), and `Classification` holds `Text`, not `Name`. Changing `Document` to `File` and `Name` to `Text` would, **inferred**, make it valid and the best translation of this feed in the pack, apart from the feed name in `Environment` and the dropped entry id.

`report.json` says "Every answer fell short the same way, so more tries may not help". In the step it describes the scores alternated between 0 and 0.57, so that is not accurate. "Couldn't translate what's left as marked Unknowns" misdescribes a session that translated every record at every turn and never got the schema right.

### 1.4 Did the three-alike stop cut off a session likely to succeed?

Partly, and the rule is too coarse for this check, but it is not the main reason C parked.

The rule compares only the outcome and the score (`Conversation.fellShortAlike`). For conformance on seven events the score moves in sevenths, and 0 means only "no event is valid yet". In C the three zeros came with 8, 7 and 11 shortfalls, so the model was changing its answer each time; the feedback was moving it, just not over the line.
The evidence that a run of zeros is not a dead end is plentiful. In LF12-10-B, NESTED_AUDIT Standard went 0, 0, 0, 0.57 and passed on the fifth answer; under the new rule it would have been stopped after the third. In this pack A Strict was stopped in exactly the same way as C and then passed on the third answer of the exhaustion step. Across the nine AUDIT sessions the usual path is 0, then 0.57, then 1.

The stop did not end C's session: it moved it to the exhaustion step two answers early, with the feedback carried over. So the session had eight answers where it would have had ten. Its last answer had reached 0.57 and was two element names from valid. In this pack a session at 0.57 with four shortfalls passed on its next answer both times it happened (B Lenient, B Standard). I judge it more likely than not that two more answers would have produced a draft, but it cannot be shown.

What would have helped more than two answers is feedback that names the cure. The model spent five answers moving between `Document` with invalid children and nothing; a line such as "`Path` and `Size` are not allowed in `Document`; `File` has them" would have ended it.

### 1.5 The three runs compared

| | A | B | C |
|---|---|---|---|
| Lenient | acceptable, lower | acceptable | acceptable, lower |
| Standard | acceptable, upper | acceptable | acceptable |
| Strict | acceptable, upper (admit) | acceptable | parked |

The grade is the same in all eight drafts and the same as LF12-10-B's three. The spread is in the detail, and it is wide for drafts that all score 1.0:

- **`Environment`**: empty in three (A Lenient, A Standard, B Lenient), `version 2` in three (B Standard, B Strict, C Lenient), the feed name in two (A Strict, C Standard). `version 2` is new; LF12-10-B had none.
- **Department**: lost (A Lenient), kept on opens only (B Lenient), `User/Description` (A Standard, B Standard, B Strict), a group (A Strict, C Lenient), `EventDetail/Description` (C Standard).
- **Document**: `Resource` with a `URL` in two, `Document` in six; classification as an element in two.
- **Entry id**: dropped in six, kept on opens only in two.

The preset does not order them. The two lower-end drafts are both Lenient, but B Lenient is as good as B Strict, and Strict produced one upper-end draft, one middling one and one park.
Compared with LF12-10-B nothing has improved in the translations themselves. The LF12-10-B Lenient fault (empty `System/Name` from a wrong path) did not recur. One new fault appeared (the server's name as the client's host name, C Lenient).
None reaches the LF18N XSLT draft of this feed, which was graded good and wrote `File/Size`.

## 2. NESTED_ENTRIES

Input: three `entry` elements under `log/entries` (lines 4 to 21), all logins, at 08:00, 08:01 and 08:02 UTC, each with `actor/login` and `session/host` (web01, web02, web01). The whole stream fitted in the sample.
The chain is `XSLTFilter` alone and no record boundary is settled, so the corpus holds one "record", the whole document, and three events for it.

Common to all six drafts: three `Authenticate/Logon` events with the right user and time (lines 5 and 6, 11 and 12, 17 and 18); `TypeId` is `login`; no outcome; `Environment` empty; the entry id (e1 to e3) dropped; any other `did` writes `Unexpected`.

The fault that decides the grade is where `session/host` goes. web01 is shared by jim and pete (lines 7 and 19), and in the sister feed the same element sits beside a separate client address. It is the server, and the prompt says so in terms: "Device: … the host that wrote the record … The device a user or program connected from is Client, never Device". Five of the six drafts write it as `Client/HostName`.

### 2.1 Run A

**Lenient (session 3282): acceptable, the lowest of the six, and close to poor.** Passed at the transform step on the third answer. Not from `admit`.

- The host is `Client/HostName`.
- **`Device/Name` is the constant `DocVault`.** The application's name is invented as the device's name on all three events. It fills the element, so nothing complains.
- `System/Name` and `Generator` are constants although line 2 states the value.

Gaps reports the empty `Environment` only. `Device` is no longer empty, so the finding that would have pointed at the real fault is absent. LITERALS is met with no finding although `DocVault` is written as a constant in three places, one of them wrong.

**Standard (session 3277): acceptable.** Passed at the transform step on the second answer. Not from `admit`.

- The host is `Client/HostName` and `Device` is empty. `System/Name` is read from `/log/@application`.
- **The time pattern ends in a quoted, literal `'Z'`** (`yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`), and the zone passed is the stream's resolved zone, or UTC. For this stream the events are right. **Inferred**: on a feed with a time zone set, the `Z` would be read as a letter and every time taken as local, wrong by the offset. The other five drafts read the zone from the value (`X` or `XXX`).

Model review: pass, no objections. It says the time keeps "year and Z", which is true of the output and misses the pattern. It says "Empty System/Environment and Device are fields the record does not hold, so leave them empty". For `Device` that is false: the record holds a host (lines 7, 13, 19) and the draft wrote it elsewhere.
Gaps says both are empty and "give it a value". For `Device` Gaps is right and the review wrong, and the approver again reads two opposite instructions.

**Strict (session 3280): PARKED on yield, 89,732 tokens.** See 2.4.

### 2.2 Run B

**Lenient (session 3506): acceptable.** Passed at the transform step on the third answer. Not from `admit`. Host as `Client/HostName`, `Device` empty, `System/Name` read from the root. Its `Unexpected` reason includes the entry id, a small kindness to whoever relearns it. Gaps reports both empty elements, truly.

**Standard (session 3508): good.** Passed at the transform step on the first answer, for 12,463 tokens. Not from `admit`.

- **The host is `Device/HostName` and no `Client` is written.** This is the only one of nine stylesheets for this feed, drafted or refused, that places it correctly.
- `System/Name` and `Generator` are read from `/log/@application`.
- `Environment` is empty and the entry id is dropped. A developer would add `EventId` and settle the environment, and change nothing else.

Model review: pass, no objections. Its summary is accurate, and its note that the skip branch and outcomes are untested is fair. It missed the entry id. Gaps reports the empty `Environment` only, which is all there is for it to see.

**Strict (session 3507): PARKED on yield, 89,749 tokens.** See 2.4.

### 2.3 Run C

**Lenient (session 3769): acceptable.** Passed at the transform step on the second answer. Not from `admit`. The usual shape: host as client, `Device` empty, name from the root. Gaps reports both empty elements.

**Standard (session 3783): acceptable.** Passed at the transform step on the third answer. Not from `admit`. The same shape as C Lenient.

Model review: pass, two non-blocking objections, and both are true. The entry id is lost and "could go in a Data element". `session/host` is written as `Client/HostName` and "the sample cannot show whether it is the client machine or the server the user reached. Confirm that meaning with the feed owner". This is the first review in three runs of this feed to see the host fault, and it puts it fairly. No revision followed, because neither objection is blocking.
Together with Gaps ("Device is empty") the approver of this draft has what is needed to find the fault. This is the best set of findings in my feeds.

**Strict (session 3776): PARKED on yield, 89,553 tokens.** See 2.4.

### 2.4 The three Strict parks

**Cause confirmed, the same in A, B and C, and unchanged from LF12-10-B.** With `XSLTFilter` alone and no boundary settled, `YieldScorer.score` counts the input's records with `Records.parsed(step.input(), null)`, which counts the root's element children. `log` has one child, `entries`. The output has three events. Because the input is XML and the basis is not records, the expected ratio is fixed at 1.0, so the score is min(3, 1) / max(3, 1) = 0.333 against a threshold of 0.9. No stylesheet that writes one event per entry can score anything else, which is why all eighteen answers scored exactly 0.333.

**The gate was wrong in all three runs: three events is the right number.**

The refused stylesheets, all **inferred** valid since they have the shape of the drafts:

- **A**: one logon per entry, host as client, `Device` empty. It reads the application as `../../../@application` from the `entry`, which is one step too many and selects nothing, so `System/Name` and `Generator` would be empty on every event. Acceptable at best.
- **B**: the same wrong path and the same empty names, and no outer test of `did` (the marker is written inside an event). Acceptable at best.
- **C**: reads `/log/@application` correctly; host as client, `Device` empty. Acceptable, the equal of the Lenient drafts.

So the refusals cost three acceptable translations, two of them with a fault no gate would have caught (conformance accepts an empty string; Gaps would have advised).

The three-alike stop worked as intended here: three answers at the transform step and three at the exhaustion step, where LF12-10-B used five and five. That is 269,034 tokens for the three sessions, against 222,188 for one before. It is still six answers spent on a gate that cannot be met, and the three at the exhaustion step could never have helped: marked Unknowns do not change a count.

`report.json` is as misleading as before: "Couldn't translate what's left as marked Unknowns" when every record was translated; "it finds too few or too many records" stated as fact; and the suggestions are to leave a note or answer the step, when what works is to settle the record boundary or lower the gate.

### 2.5 The three runs compared

| | A | B | C |
|---|---|---|---|
| Lenient | acceptable, lowest | acceptable | acceptable |
| Standard | acceptable | **good** | acceptable |
| Strict | parked | parked | parked |

Four of the six drafts are the same translation in all that matters, and the same as LF12-10-B's. The two that differ go in opposite directions: B Standard put the host in the right place at the first answer, and A Lenient invented a device name. All six score 1.0.
The one good draft is the cheapest session of the eighteen and the park is the dearest outcome, so cost and quality run opposite ways in this feed.
Against LF12-10-B: Lenient the same, Standard the same in two runs and better in one, Strict parked as before at well under half the cost. LF12-10-B's invented `Environment` (`DocVault`) did not recur.

## 3. Is what the approver reads accurate?

**The decision line** is the same for all fourteen drafts, "Awaiting review, scored 1.0". It is not false, but it separates nothing: it sits on the one good draft, on a draft that lost a field from every record, and on a draft from the exhaustion step.

**Gaps.** Every statement it made is true. Nine of the fourteen drafts are told `Environment` is empty (all nine in which it is) and four are told `Device` is empty; the `Device` finding points straight at the real fault in NESTED_ENTRIES. What it missed:

- the entry id, lost wholly or partly in all fourteen drafts, never reported;
- the department, lost in A Lenient and on five records in B Lenient of NESTED_AUDIT, never reported;
- `Environment` filled with `version 2` (three drafts) or the feed name (two), which pass because they are not empty;
- `Device/Name` filled with the application's name (NESTED_ENTRIES A Lenient).

Its wording, "give it a value", is unhelpful for `Environment`: no record here holds one, and the drafts that did give it a value are worse for it.

**Model review** (seven reviews, all pass, all rightly so; no blocking objection was raised and none was due).

- True objections: the entry id (AUDIT A Strict, AUDIT C Standard, ENTRIES C Standard); `version 2` in `Environment` (AUDIT B Standard); the host written as the client (ENTRIES C Standard).
- False statements: "Nothing invented or lost found" (AUDIT B Strict); "No event has a place for it", of the entry id (AUDIT C Standard); `Device` is a field "the record does not hold" (ENTRIES A Standard).
- Missed: the entry id in four of seven reviews; the feed name in `Environment` both times it occurred under review; the invented "bytes" both times; the literal `Z`.
- Inconsistent: `version 2` in `Environment` is an objection in B Standard and "not a fault" in B Strict. An empty `Environment` is "correct" in one review and something to "give a value" in the check beside it.

No review raised a false objection about a time.

## 4. Recurring faults, and what would fix them

1. **The yield gate counts the wrong thing where no boundary is settled.** NESTED_ENTRIES Strict, three runs of three, 269,034 tokens, three acceptable translations refused. *Fix*: where the transform's input is XML and no boundary is settled, do not count the root's children. Either find the repeating element (the flow already has `RecordSkeleton` for this) and count that, or let the yield scorer not apply. Separately, a step stopped by the three-alike rule on a check that marked Unknowns cannot change (yield) should park at once and not go to the exhaustion step, and the report should say that the count is in doubt and offer "settle the record boundary".

2. **The server host written as the client.** Five of six NESTED_ENTRIES drafts and all three refused stylesheets; NESTED_AUDIT C Lenient writes it as both. The prompt already says the right thing, so more prose will not cure it. *Fix*: a check. Where `Device` is empty or holds only a constant and `Client/HostName` is filled from the record's only host field, say so, in Gaps: "Device is empty and the record's one host is written as Client; a record that names one host usually names the device that wrote it". Under Strict make an empty `Device` a gate. Have LITERALS flag a constant in `Device`.

3. **`Environment` is guessed.** Empty in nine drafts, `version 2` in three, the feed name in two; the review calls the same value a fault in one session and not in the next. *Fix*: decide it once. Take the environment from a property of the Learning Flow or the feed, tell the model to write that and nothing else, and have Gaps flag an `Environment` equal to the feed name or built from a record field. Change "give it a value" to words that do not invite a guess.

4. **The record's identifier is dropped**, in all fourteen drafts wholly or partly, and Gaps cannot see it because values shorter than three characters (`a1`, `e1`) are not looked for. *Fix*: look for an attribute or field named `id`, or any field whose value is different in every record, whatever its length, and match it as a whole value, not a substring. Tell the model where it goes (`EventSource/EventId`); one review said there was no place for it.

5. **Gaps matches a value anywhere in the whole output.** `ops` and `sales` are found inside `/vault/ops/runbook.md` (line 40) and `/vault/sales/pipeline.docx` (line 27), so a department lost from every user is reported as kept. A field also counts as kept if one record in the stream keeps it. *Fix*: compare each record with its own events, match on whole values or word boundaries, and report a field kept in some records and lost in others ("department reaches an event in 3 of 8 records").

6. **Structure the schema offers is left as text.** Size is text in all eight AUDIT drafts, with an invented unit in two; classification is text in six. The one stylesheet that tried to structure them parked because it used `Document` where `File` was needed. *Fix*: conformance feedback that names the cure, by listing the children the element does allow and, where another type holds the refused child, naming it. A sentence in the target-structure prompt on `File` against `Document` would also help.

7. **The first answer is almost never schema-valid.** In 14 of the 15 sessions not stopped by yield, the first stylesheet scored 0 on conformance, and five AUDIT sessions needed four or more answers. This is where most of the tokens go, and it is what filled C Strict's budget of answers. *Fix*: put one complete, valid event in the prompt as a skeleton (a logon with `EventSource` in order), so the first answer starts from the right shape.

8. **The three-alike stop treats a score of 0 as "the same failure".** It stopped NESTED_AUDIT Strict in A and C, where the shortfalls differed each time, and would have stopped an LF12-10-B session that went on to pass. *Fix*: count answers as alike only where the shortfalls are the same too (the check, the score and the messages), or exempt a conformance score of 0. Keep it as it is for yield and times, where it saved 130,000 tokens a session.

9. **The review and the checks contradict each other, and the review's text is cut.** *Fix*: give the reviewer the Gaps findings and ask it to say of each whether it agrees; do not truncate the summary in `findings.json`; and have the decision line say where a draft came from the exhaustion step.

10. **A quoted `Z` in a time pattern** (NESTED_ENTRIES A Standard) passes TIMES because the sample is in UTC. *Fix*: have TIMES or RULES flag a pattern that quotes a zone letter while passing a zone that may not be UTC.
