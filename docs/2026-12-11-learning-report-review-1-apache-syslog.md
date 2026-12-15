# LF12-11 review 1: APACHE_ACCESS and SYSLOG (runs A, B and C)

11 December 2026

## Summary

| Feed and run | Lenient | Standard | Strict |
|---|---|---|---|
| APACHE_ACCESS, A | **poor**, transform step after an admit pass, scored 1.0. No outcome on any event; feed name as device | **acceptable** (lower edge), transform step after one review revision, scored 1.0. Outcomes right; five odd lines reduced to a bare connection | **poor**, keepBest fallback (round 2 of 3, 0.98), admit draft. "Failure" only in free text, URLs cut at a space, 5 Unknowns |
| APACHE_ACCESS, B | **poor**, admit draft, scored 1.0. Well structured, but no outcome anywhere and a refused `CONNECT` reads as made | **poor**, keepBest fallback (round 1 of 2, 0.98), admit draft. No outcome anywhere, every `POST` a `Create`, 4 empty Unknowns | **poor**, keepBest fallback (round 1 of 2, 0.85), admit draft. No outcome anywhere, `PUT` an Unknown, `DELETE` holds the stream |
| APACHE_ACCESS, C | **poor**, transform step, scored 1.0. No outcome anywhere, two failed logons read as logons, everything else a `View` | **poor**, keepBest fallback (round 1 of 2, 0.77), admit draft. Three 401s as logons with no outcome, 6 empty Unknowns, `DELETE` holds the stream | **acceptable** (lower edge), admit draft, third candidate after three reviews, scored 1.0. Outcomes right and nothing lost but the referrer; every request is a `View` |
| SYSLOG, A | **acceptable** (high), admit draft with no Unknowns, scored 1.0. `ssh2` and priority dropped, parser loses single-digit days | **acceptable**, transform step, scored 1.0. `TypeId` is `syslog-38`; fragile parser | **good**, admit draft with no Unknowns, scored 1.0. Nothing lost; only `Environment` empty |
| SYSLOG, B | **poor**, admit draft, scored 0.8. All 20 records are Unknown placeholders | **acceptable** (high), transform step, scored 1.0. Nothing lost; feed name as `Environment`, loose message test | **acceptable**, transform step, scored 1.0. Pid, priority and `ssh2` dropped |
| SYSLOG, C | **poor**, admit draft, scored 0.8. All 20 are Unknowns and failed logons cannot be told from accepted ones | **acceptable** (high), transform step, scored 1.0. Pid, priority and `ssh2` dropped | **poor** (upper edge), admit draft, second candidate, scored 1.0. No `Success` on any event: failed logons say "Failure" in free text only; empty `System/Name` |

All 18 sessions drafted; none parked.
Counts: 1 good, 7 acceptable, 10 poor.
In LF12-10-B the same six cells were 3 poor (APACHE_ACCESS) and 3 acceptable (SYSLOG).

The five findings that matter most:

1. **The commonest serious fault is a failure written without `Success` false, and the new Gaps check never reported it.** Eight of the 18 drafts have the fault outright (seven of nine APACHE_ACCESS drafts and SYSLOG C Strict), and the two all-Unknown SYSLOG drafts have no outcome either. The Gaps check has a part for exactly this, and it fired in none of the 18 sessions.
2. **SYSLOG has got worse, and the cause is the flow, not the model.** In LF12-10-B all three SYSLOG drafts passed at the transform step. Now five of nine come from the exhaustion step, because the new "three answers in a row with the same outcome and score" rule ends the transform step after three conformance failures. Two of those five are 100% placeholders and a third lost its `Success` element.
3. **Where the revision after a review converged, the grade rose; mostly it did not converge.** The only two APACHE_ACCESS drafts above poor (A Standard, C Strict) are the two where a reviewed stylesheet was successfully revised. In four other sessions the revision round ended without a candidate and the session fell back to an earlier one.
4. **The score does not rank quality.** Drafts scored 1.0 range from good to poor (SYSLOG A Strict against C Strict; APACHE_ACCESS C Strict against C Lenient). A fallback at 0.98 (APACHE_ACCESS A Strict) is a better stylesheet than C Lenient at 1.0. The score measures placeholders and failed gates, and the fault that matters most moves neither.
5. **The model review is right about verdicts but is not a safe guide to the fix.** Sixteen of its seventeen verdicts in these feeds are right. The one wrong verdict (SYSLOG C Strict, second review) accepted "Failure" in a description as the answer to its own outcome objection. One blocking objection is harmful (APACHE_ACCESS B Strict: rename `Unexpected` to `Skipped` for an unrecognised method), and in APACHE_ACCESS C Strict three rounds of review drove the stylesheet to "everything is a `View`".


## 1. How this was done

Each draft is judged from `corpus.jsonl` (the events written for the sample) and from the logic of `transform.xsl` and `parser.xml` against the whole of `input.txt`.
What a stylesheet would do with a line the sample did not hold is **inferred** from its logic and is marked so.
The whole-stream counts quoted by the checks in `findings.json` (for example "35 of 35 events") are used as evidence that every record was accounted for over the whole stream.
Line numbers are lines of `input.txt`.

**Times.** I checked every event of every corpus against its record with a script.
APACHE_ACCESS: all 255 sample events across the nine drafts carry the record's own year and the right UTC time: `21/Sep/2026:23:58:01 +0100` becomes `2026-09-21T22:58:01.000Z`, and the lines after midnight (26 to 29, 31, 32) are correctly written as 23:00 on 21 September UTC.
SYSLOG: all 144 sample events are right; the RFC 5424 lines keep their own `Z`, and the RFC 3164 lines, which have no year, take 2026 and UTC, as the rules allow.
No draft forges or drops a year, and the times check fired nowhere.

**Parked sessions.** There are none in these two feeds, so there is no refused stylesheet to assess.


## 2. APACHE_ACCESS

35 lines of Apache combined log.
The sample was lines 1 to 28 in every session; run A's Lenient corpus also holds line 29, and its Standard corpus lines 29, 31 and 32.
All nine parsers read every sample line into the same nine fields, and eight of the nine use the same careful pattern for quoted strings with escaped quotes.

The lines that separate a good translation from a poor one are the same as before:

- lines 6 to 8: three 401s on `/admin/`, two with the claimed users `admin` and `root`;
- lines 10, 12, 26, 31, 33: `POST` requests, of which 12 (a path-traversal probe, 400), 31 (500) and 33 (413) failed;
- lines 11, 19, 20, 22, 23: TLS bytes on a plain port, `GET /` with no version, a refused `CONNECT`, `SSTP_DUPLEX_POST`, and an idle 408 with no request;
- lines 16 and 18: request targets with a space in them;
- line 29: the only `DELETE`, which the sample did not hold;
- 16 of the 35 lines have a 4xx or 5xx status (6, 7, 8, 11, 12, 14, 15, 18, 19, 20, 21, 22, 23, 31, 32, 33).

### 2.1 Run A

#### A Lenient: poor

Session 3265, 385,087 tokens, scored 1.0.
The transform step failed four times, the exhaustion step passed on its third answer (turn 9), and a second pass of the transform step then replaced it (turn 11).
The draft that stands is from that second transform pass and writes no Unknowns.
It is not a keepBest fallback.

What is right: one event for each line, the client address, the user where the line has one, `GET`, `HEAD` and `PROPFIND` as `View`, `PUT` as `Create`, `DELETE` as `Delete` (line 29, in the corpus), and an `Unexpected` for a method that is not listed.
The whole request, status, bytes, referrer and user agent are kept in one `Resource/Description`, so the probe strings on lines 13, 16, 17 and 18 survive whole.

What is wrong:

- **No event has an `Outcome`.** The status is in free text only. All 16 failed requests read as things that happened (lines 31 to 33 inferred).
- **The 401s are logons with no outcome.** Lines 6, 7 and 8 become `Authenticate` with action `Logon`, for `admin` and `root` on lines 7 and 8, and this branch writes nothing else: no status, no `/admin/`, no user agent. An analyst sees `admin` and `root` logging on from 198.51.100.23.
- **Five lines become a bare `Network/Connect`** holding only the client address: lines 5, 11, 20, 22 and 23. The `CONNECT` target, the `SSTP_DUPLEX_POST` path, the TLS bytes and all five statuses are lost.
- Every `POST` is an `Update`, including the refused probe on line 12 and the failed ones on lines 31 and 33 (inferred).
- **The feed name is written as the device** (`Device/Name` is `LF12-11-A-APACHE_ACCESS-EVENTS`) and as `Environment`.
- The method list includes `MOVE` and `COPY`, which the stream never holds.

**What the approver reads.** "Awaiting review, scored 1.0", and every check `met` with no findings, Gaps included.
That is misleading by silence, and it is the Gaps check's most important miss in these feeds: 16 of 35 records state a failure and no event has an outcome, and five events have dropped the request, status, bytes and user agent.
Gaps also passed the feed name as `Environment` and as the device.

#### A Standard: acceptable, lower edge

Session 3271, 584,433 tokens, scored 1.0.
The first candidate came after an admit pass and a second transform pass (turns 9 and 10); the review failed it; the transform step then revised it and extended it to lines 29, 31 and 32 (turns 12 to 16); the second review failed that too.
The draft is from the transform step and is not a keepBest fallback.

What is right:

- **Every event has `Success`**, true for 2xx and 3xx and false for 4xx and 5xx. Lines 6 to 8, 11, 12, 14, 15, 18 to 23, 31 and 32 are all false in the corpus; line 33 is false by inference.
- `GET`, `HEAD` and `PROPFIND` are `View`; `POST` and `PUT` are `Update`; `DELETE` is `Delete` (line 29).
- The whole request, status, bytes, referrer and user agent are kept in one description on those events.
- A method or a status that is not listed writes `Unexpected`, so an unknown value holds the stream.

What is wrong:

- **Lines 5, 11, 20, 22 and 23 are a bare `Network/Connect`** with the client address and `Success` and nothing else. The refused `CONNECT` to `www.example.com:443` (line 20) is a failed connection from 198.51.100.150 to nowhere. The failure is visible, so nobody is misled, but the detail is gone.
- Nothing has an element of its own: no `URL`, no method, no response code. Everything is one free-text description.
- A 401 with a user name (lines 7, 8) is a failed `View` whose acting user is `admin` or `root`: an identity that was never established.
- `Environment` is the feed name; `Device/HostName` is `stroom:meta('RemoteHost')`, which was empty.

**The model's review.** Two verdicts of `fail`; both are right.
The first candidate is not in the pack; the first review's objections (the `POST` events dropped the request, no failure was marked, the bare connections) match what the revision then fixed.
The second review has one blocking objection, the five bare connections, and it is true.
It missed the feed name as `Environment`, and it dropped its own first-round note about `admin` and `root` as acting users although nothing had changed.

**What the approver reads.** "Awaiting review, scored 1.0."
The line does not say that the reviewing model still objects, although C Strict's line does say so in the same position; the approver has to find `MODEL_REVIEW` not met in the findings.
Gaps is `met` with nothing: it missed the five events that lost their fields and the empty `Device/HostName` (it reports an empty `Device` only when the element has no child at all).

Compared with A Lenient: the two stylesheets are nearly the same design, and the difference in grade is the review's first objection, answered by an edit.

#### A Strict: poor

Session 3262, 520,185 tokens, scored 0.98.
**A keepBest fallback**: the candidate of round 2 of 3, written by the exhaustion step (turn 12).
Round 3 produced three answers that all scored 0 on conformance and was stopped by the three-in-a-row rule.

What is right: `View`, `Update` and `Delete` events carry `Resource/Name` (the whole request line) and `Resource/URL`; Apache's internal dummy connection (line 5) is a declared skip with a sensible reason; a 401 with a user is `Authenticate`, and one without is `Authorise`; the Unknowns keep the request text and the status.

What is wrong:

- **No event has `Success`.** Every event has an `Outcome/Description` beginning `Success:` or `Failure:`. The schema says an absent `Success` means true, so the two password guesses (lines 7, 8), the probe on line 12 and every 404 read as successes to anything that queries the element.
- **The URL is cut at the first space**: line 16 is `/search?q=\"union` and line 18 is `/docs/annual`; line 19's URL is empty. `Resource/Name` keeps the whole line.
- **`Device/HostName` is the feed name**, and so is `Environment`.
- Five Unknowns: lines 11, 20, 22, 23 and `PROPFIND` on line 27, which has an obvious event.
- `POST` and `PUT` are `Update`, including the refused probe on line 12.

**The model's review.** Two verdicts of `fail`, both right.
The second review's four blocking objections are all true: failures without `Success` false, the rejected `POST` as an `Update`, the cut URLs, and the device name guessed from the feed.
That last one is the only time in these 18 sessions that anything noticed the feed name used as a device.
Its non-blocking note on line 19 is true as well. Nothing false.

**What the approver reads.** The decision line is long but accurate: the session could not finish, this is the best candidate from round 2 of 3, and the reviewing model objected.
Gaps correctly reports 5 of 35 Unknowns. It does not report the absent `Success`.
**Is it worth approving?** No. But it is worth having: the times, clients and users are right, and the four objections attached to it are an accurate list of what to fix.

### 2.2 Run B

#### B Lenient: poor

Session 3485, 422,897 tokens, scored 1.0. An admit draft (turn 10, third answer) with no Unknowns; not a fallback.

This is the best-structured stylesheet of the nine: `Resource` with `URL`, `Referrer`, `HTTPMethod`, `HTTPVersion`, `UserAgent`, `OutboundContentSize` and `ResponseCode`, and a `Network/Connect` for `CONNECT` with the destination host and port taken apart.

What is wrong:

- **No event has an `Outcome`.** The 401s on lines 6 to 8 are `View` events by `admin` and `root` whose only sign of failure is `ResponseCode` 401.
- **The refused `CONNECT` (line 20) reads as a connection made** to `www.example.com` port 443: it has a destination and no outcome, and this branch does not write the status at all.
- Lines 11, 22 and 23 are a bare `Network/Receive` with the client address only; the 400, 405 and 408 are lost.
- Every `POST` is a `Create`: alice disabling user 42 (line 10) and the refused probe (line 12).
- **A target with a space is garbled**: line 16 has URL `/search?q=\"union` and `HTTPVersion` `select\"`; line 18 has URL `/docs/annual` and `HTTPVersion` `report`.
- `Device` is an empty element and `Environment` is the feed name.

**What the approver reads.** "Scored 1.0"; Gaps says only that `Device` is empty in 35 of 35 events. That is true, and it is the least of the faults.

#### B Standard: poor

Session 3502, 484,366 tokens, scored 0.98.
**A keepBest fallback**: the round 1 candidate, an admit draft (turn 8). The review failed it, and all five answers of round 2 fell short.

- Requests keep their whole target as `URL`, including lines 16 and 18 with their spaces, and a description with the status, bytes, referrer, user agent and request.
- **No event has `Success`**; the status is free text in `Outcome/Description`.
- Every `POST` is a `Create`; `PROPFIND` is a `Search` whose `Name` is the path.
- **Four Unknowns that keep a label only**: lines 11, 20, 22 and 23 are `request line without a method` or `request method CONNECT`. Status, bytes and target are lost.
- `DELETE` (line 29) would be a `Delete` (inferred). `Device` is empty; `Environment` is the feed name.

**The model's review.** One verdict of `fail`, right. Its three blocking objections are all true (the Unknowns keep only a label; no event carries `Success`; `POST` as `Create` on lines 10 and 12), and so is its note about `PROPFIND`.
Its last note is a fair complaint about what it was shown: "The findings cite 35 records and 35 events, but only records 1 to 28 are shown."

**What the approver reads.** An accurate decision line. Gaps reports the 4 Unknowns and the empty `Device`.
**Worth approving?** No: it is B Lenient with less structure and four placeholders.

#### B Strict: poor

Session 3495, 384,127 tokens, scored 0.85.
**A keepBest fallback**: the round 1 candidate, an admit draft (turn 8), which passed on the sample and then failed Completeness over the whole stream on one record the sample did not hold.
Round 2 gave three answers that all scored 0 on completeness and was stopped. The review then ran on the round 1 candidate.

- `GET`, `HEAD`, `PROPFIND` and `OPTIONS` are `View` with a full `Resource`, and targets with spaces are whole.
- **No event has an `Outcome`.**
- `POST` is `Process` with action `Call`, with the request and status in `Arguments`.
- **`PUT` is an Unknown** (line 28), on the mistaken ground, stated in a comment, that `Update` needs a before state.
- **`DELETE` is not listed, so line 29 writes `Unexpected`** and the stream would be held on the first deletion. This is the record that failed Completeness.
- Lines 11, 20, 22 and 23 are Unknowns holding the request text but not the status.
- Line 19 is garbled: URL `GET /` and `HTTPVersion` `/`.
- `Device/Name` and `Environment` are the feed name.

**The model's review.** One verdict of `fail`. The verdict is right; the objections are mixed.

- True and blocking: line 19 garbled; the Unknowns drop the status; the refused `POST` on line 12 reads as a call that was made.
- **False and harmful, marked blocking:** "The completeness gate requires `<Skipped>` ... Change the element name." The record in question has a method the stylesheet does not know. Renaming `Unexpected` to `Skipped` would make every `DELETE` vanish silently and the gate pass. The reviewer was led there by the Completeness finding, whose text explains `Skipped` at length and mentions `Unexpected` only in passing.
- **Missed:** that no event at all has an outcome. The review raised outcome only for line 12 and for the Unknowns. It also missed the feed name as device.

**What the approver reads.** The decision line is accurate. The Completeness finding is cut off in the middle of the one fact the approver needs: "1 of them were marked Unexpected (Unrecognised request me…". The method, `DELETE`, is not shown.
**Worth approving?** No. It would hold the stream at line 29.

### 2.3 Run C

#### C Lenient: poor

Session 3766, 193,824 tokens, scored 1.0. Passed at the transform step on the fifth answer; the exhaustion step was not used.

This is the simplest and the weakest of the nine.

- **No event has an `Outcome`.**
- **Lines 7 and 8 are `Authenticate/Logon` for `admin` and `root` with nothing else**: no status, no URL, no outcome. They read as two successful logons.
- **There is no `Unexpected` branch.** Anything that is not `POST`, `PUT`, `PATCH` or `DELETE` is a `View`: the refused `CONNECT` (line 20), the TLS bytes (line 11), `SSTP_DUPLEX_POST` (line 22) and the idle 408 (line 23). Any new method would be a `View` too (inferred).
- The URL is cut at a space on lines 16 and 18. The description keeps the whole request.
- `Device` and `Environment` are empty elements.

**What the approver reads.** "Scored 1.0", and Gaps says `Environment` and `Device` are empty. Nothing about outcomes, and nothing about the two logon events that hold none of their record's fields.

#### C Standard: poor

Session 3763, 654,768 tokens, scored 0.77.
**A keepBest fallback**: the round 1 candidate, an admit draft (turn 10), which failed Completeness over the whole stream on one record; all five answers of round 2 fell short.

- **No event has an `Outcome`.**
- **All three 401s (lines 6, 7, 8) are `Logon` events with no outcome and no path.**
- **Six Unknowns that keep a label only**: lines 5, 11, 19, 20, 22 and 23. Line 19, `GET /`, is labelled `non-HTTP request line`.
- `POST` is a `Create` of a `Document`; the document id is cut at a space on lines 16 and 18.
- **`DELETE` is not listed**, so line 29 writes `Unexpected` and holds the stream.
- `Device` and `Environment` are empty.
- The parser is the only one of the nine that uses greedy `(.*)` for the request and the user agent and `[^"]*` for the referrer, so a referrer holding an escaped quote would fail in the parser (inferred).

**The model's review.** One verdict of `fail`, with six blocking objections, **all true**: 401s as logons with no outcome; the refused `POST` as a `Create`; 404s as views with no outcome; `POST /admin/users/42/disable` as a `Create`; ids cut at a space; six placeholders that keep only a label. This is the most complete review in the pack. It also noticed that the findings count 35 records while it was shown 28.

**What the approver reads.** An accurate decision line and accurate Gaps findings (6 Unknowns; `Environment` and `Device` empty).
**Worth approving?** No. It is the weakest of the four fallbacks, and its score, the lowest, says so.

#### C Strict: acceptable, lower edge

Session 3819, 643,978 tokens, scored 1.0.
Three candidates, all from the exhaustion step (turns 8, 14 and 17), each failed by the review. The third stands, with "the reviewing model still objected after 3 reviews; read its objections before you approve it".
It is not a keepBest fallback. It cost 0.64 million tokens against 1.53 million for the same cell in LF12-10-B.

- **Every event has `Success`**, right on all 28 sample lines, and a description `HTTP status NNN`.
- Every event has a `Resource` with `URL`, `HTTPMethod`, `UserAgent`, `OutboundSize` and `ResponseCode`. Targets with spaces are whole. The `CONNECT` target, the `SSTP_DUPLEX_POST` path and the TLS bytes are all kept. There are no Unknowns.
- **Every record is a `View`.** `POST`, `PUT`, `CONNECT`, and by inference the `DELETE` on line 29, are `View` events told apart only by `HTTPMethod`. Anyone searching for deletions or updates finds none. The method and the outcome are right on each, which is why this is not poor.
- The referrer is dropped from every event, and with it one of the three copies of the Log4Shell string on line 13.
- Line 19: URL is `GET /` and there is no method.
- No method is ever `Unexpected`; only a malformed status is.
- `Device` and `Environment` are empty elements.

**The model's review.** Three verdicts of `fail`.

- The first two candidates are not in the pack. The objections are consistent with one another and with the improvement seen: no failure outcome anywhere, 401 events with no URL, Unknowns that drop the status, cut URLs.
- The third review has one blocking objection, line 19, which is true.
- **It approved the collapse into `View`.** Its note on line 12 reads: "the refused probe is now a POST event with Success false ... It is no longer written as an Update asserting a change." There is no "POST event"; it is a `View`. Two rounds of "this is not an update", "this is not a call" taught the model that `View` is the one action the reviewer never objects to.
- Its note that the referrer "has no obvious place in the event-logging elements used" is false: `Resource/Referrer` exists, and B Lenient and B Strict use it.
- It missed that nothing is ever `Unexpected`.

**What the approver reads.** The decision line is right to send the approver to the objections. Gaps reports the empty `Environment` and `Device`. It does not report the referrer, which 14 of 35 records hold and no event carries.

### 2.4 The three runs compared

| | Lenient | Standard | Strict |
|---|---|---|---|
| A | poor (1.0) | acceptable (1.0) | poor (0.98, fallback) |
| B | poor (1.0) | poor (0.98, fallback) | poor (0.85, fallback) |
| C | poor (1.0) | poor (0.77, fallback) | acceptable (1.0) |
| LF12-10-B | poor | poor | poor |

**Lenient is steady in grade and not in content.** All three are poor for the same reason, no outcome, but the stylesheets are unlike: A puts everything in one description and names the feed as the device; B takes the request apart into seven elements; C writes two bare logons and calls everything else a `View`. The shared fault is the one nothing checks.

**Standard and Strict spread from poor to acceptable**, and what decides it is whether the revision after a review produced a valid stylesheet. It did in A Standard and C Strict. It did not in A Strict (round 3), B Standard, B Strict and C Standard, where the round ended without a candidate.

**Do the drafts differ where the scores differ?** Only in placeholders and failed gates. The four fallbacks (0.98, 0.98, 0.85, 0.77) are ranked sensibly among themselves: C Standard at 0.77 is the weakest. But the five drafts at 1.0 are three poor and two acceptable, and A Strict at 0.98 is a better stylesheet than C Lenient at 1.0.

**Are drafts with the same score alike?** No. A Lenient and A Standard both score 1.0 with nearly the same design; one has an outcome on every event and the other on none.

**Against LF12-10-B.** Two cells of nine have risen from poor to acceptable, and both because the revision is now an edit that keeps what was right. The token cost of Strict has fallen from 1.5 million to between 0.4 and 0.65 million. LF12-10-B's worst case, every `POST` an empty Unknown, does not recur. The fault that kept LF12-10-B at poor, outcomes, is unchanged in seven of nine.


## 3. SYSLOG

20 lines of `sshd` password logons from two hosts, alternating RFC 3164 (odd lines, no year) and RFC 5424 (even lines). 15 are accepted and 5 failed (lines 4, 8, 12, 16, 20).
The sample was lines 1 to 16 in all nine sessions; lines 17 to 20 have the same two shapes and translate the same way (inferred, and supported by the checks' "20 of 20" counts).

All nine sessions chose the right design again: a parser with one expression for each syslog form that keeps the message whole, and a stylesheet that recognises the message and writes `Unexpected` for any other.
All nine have the right user, the gateway as `Device`, and the client address and port on all 16 sample records.

Weaknesses common to most, none visible in the sample (all inferred):

- **A single-digit day.** RFC 3164 writes `Sep  5` with two spaces. The parsers of A Lenient, A Standard and B Standard allow one space only, so those lines would fail in the parser and be lost with an error. The other six parsers accept them, but four of their stylesheets then read the time with `MMM dd`, which may not.
- The RFC 5424 pattern needs exactly three fraction digits in all nine. B Lenient, C Lenient and C Strict read the zone with `X`, which takes `Z` or `+01` but not `+01:00`, the form RFC 5424 uses.
- A Standard's parser requires the literal `- -` for the message id and structured data, so a record with either would be lost in the parser.
- `Failed password for invalid user x from ...` is `Unexpected` in eight of nine, which is right. **B Standard is the exception**: see below.
- `Environment` is empty in eight and the feed name in one.

### 3.1 Run A

#### A Lenient: acceptable (high)

Session 3281, 198,656 tokens, scored 1.0. An admit draft (third admit answer, turn 8, after three transform failures), but it writes no Unknowns. Not a fallback.

`Authenticate/Logon` with `Success` true or false, `TypeId` `sshd-authentication`, `Generator` `sshd[4100]`.
The message must have exactly nine words in the expected places, and an unknown first word is `Unexpected`.
Lost: the priority, and from the message the method and `ssh2`. `System/Name` is the literal `sshd`; `Environment` is empty.
The parser loses single-digit days (inferred).

**What the approver reads.** "Scored 1.0". Gaps: "The field message appears in no event" and `Environment` empty. The first is half true: the user, address, port and result all come from the message, and only `password` and `ssh2` are dropped. It does not mention the priority, which really is in no event.

#### A Standard: acceptable

Session 3290, 67,174 tokens, scored 1.0. Transform step, second answer. Review passed.

The same events, with `Generator` `sshd[4100]`. The stylesheet checks that the method is `password` and the protocol `ssh2` and writes `Unexpected` otherwise, which is careful.
**`TypeId` is `syslog-38`** (85 and 86 on the RFC 5424 lines): a facility and severity number where an event type belongs, the fault LF12-10-B had in two of three.
The parser is the most fragile of the nine: one space before the day, `[pid]` required, and `- -` literal.

**The model's review: pass, and right.** One non-blocking objection, that the raw message is kept nowhere, which is true as far as it goes. Its summary lists the "priority-based TypeId" among the things that are correct. It rightly says not to fill `Environment` by inventing a value.

**What the approver reads.** Accurate. Gaps says the same two things as for A Lenient.

#### A Strict: good

Session 3288, 172,055 tokens, scored 1.0. An admit draft (first admit answer, turn 7, after four transform failures) with no Unknowns. Review passed with no objections.

The same events, `TypeId` `syslog-sshd-password`, and `Outcome/Description` reads `syslog priority 38, sshd pid 4100: Accepted password for alice from 10.0.0.5 port 51022 ssh2`. Nothing is lost, the message is matched by an anchored expression, and the parser accepts a padded day.
A developer would move the pid into `Generator` and give `Environment` a value, and little else.

**The model's review: pass, and right.** Its summary is accurate, including "Check that Environment, empty in all 20 events, is filled".

**What the approver reads.** Accurate; Gaps reports the empty `Environment` only.

### 3.2 Run B

#### B Lenient: poor

Session 3520, 101,676 tokens, scored 0.8. An admit draft (first admit answer, turn 6, after three transform failures). Not a fallback.

**All 20 records are Unknown placeholders.** Each event has the right time, host, client, port and user, then `<Unknown>` with the value `sshd Accepted password` or `sshd Failed password`. There is no `Authenticate` and no `Outcome`.
This is a log with one kind of event, the kind the schema is best at, and the stylesheet already extracts every value the event needs.

**What the approver reads.** "Awaiting review, scored 0.8", with no reason given in the line. Gaps is not met and says it plainly: "20 of 20 records are written as marked Unknowns ... each is a placeholder, not a translation." That finding is exactly right and is the new check at its best.
**Worth approving?** No. It should not have been drafted: one more question with that Gaps finding in it would very probably have produced A Lenient.

#### B Standard: acceptable (high)

Session 3511, 84,882 tokens, scored 1.0. Transform step, third answer. Review passed with no objections.

`Generator` `sshd[4100]`, and `Outcome/Description` holds the whole message and the priority, so nothing is lost. `TypeId` is `sshd`.
Two faults:

- **`Environment` is the feed name** (`LF12-11-B-SYSLOG-EVENTS`), and `System/Name` is the literal `Syslog`.
- **The message test is loose**: it checks only that the first word is `Accepted` or `Failed` and the second `password`, then takes the user, address and port by position. `Failed password for invalid user admin from 10.0.0.8 port 51025 ssh2`, a common `sshd` line, would be written as a failed logon by user `invalid` from address `admin` on port `10.0.0.8` (inferred).

**The model's review: pass**, which is right for the sample. "Nothing lost or invented was found" overlooks the feed name as `Environment`.

**What the approver reads.** Gaps has no findings at all: a feed name in `Environment` satisfies it.

#### B Strict: acceptable

Session 3521, 151,426 tokens, scored 1.0. Transform step, fifth answer. Review passed with no objections.

The same events, `TypeId` `sshd`, `Generator` `sshd`. The pid, the priority and `ssh2` are dropped. `Environment` is empty.

**The model's review: pass, and right.** Its summary points at the gaps.
**What the approver reads.** Gaps lists the pid, the message and `Environment`. Accurate, apart from the priority, which it never mentions.

### 3.3 Run C

#### C Lenient: poor

Session 3771, 105,647 tokens, scored 0.8. An admit draft (first admit answer, turn 6, after three transform failures).

**All 20 records are Unknowns, and all 20 carry the same value**, `sshd password authentication`. The word `Accepted` or `Failed` is in no event. `TypeId` is `syslog-38`, `syslog-85` or `syslog-86`, and it is only an accident of this sample that 85 goes with a failure.
This is worse than B Lenient at the same score.

**What the approver reads.** "Scored 0.8". Gaps reports the 20 placeholders and the empty `Environment`. It does not report the message, although the result word is lost.
**Worth approving?** No.

#### C Standard: acceptable (high)

Session 3779, 63,982 tokens, scored 1.0. Transform step, second answer. Review passed.

The same events, `TypeId` `sshd-password-authentication`, anchored message test, and an explicit check of the time's shape that writes `Unexpected` for any other. The pid, the priority and `ssh2` are dropped; `Environment` is empty.

**The model's review: pass, and right.** Both its notes are true (the pid and priority dropped; `Environment` empty). Its summary is muddled: "the 3 failed logons (records 4, 8, 12, 16 are failures; 12 and 16 are among them)". There are four in the sample.

**What the approver reads.** Accurate but for that sentence.

#### C Strict: poor, upper edge

Session 3782, 203,658 tokens, scored 1.0.
Two candidates, both from the exhaustion step. The first (turn 6) was the same all-Unknown stylesheet as C Lenient; the review failed it; the second (turn 10) passed the review. Not a fallback.

- The second candidate writes `Authenticate/Logon` with the right user and client.
- **No event has `Success`.** The accepted branch writes `<Outcome><Description>Success</Description></Outcome>` and the failed branch the same with `Failure`. By the schema's default an absent `Success` is true, so the five failed logons (lines 4, 8, 12, 16, and 20 inferred) read as successful to anything that queries the element.
- **`System/Name` is empty** in every event: the stylesheet uses `stroom:feed-name()`, which returned nothing here, and `Environment` falls back to the same empty value.
- `TypeId` is `syslog-38`.
- `ssh2` and the method are dropped.

**The model's review.**

- First review: `fail`, and right. Both objections are true: failed logons read the same as accepted ones, and `TypeId` is a priority.
- **Second review: `pass`, and wrong.** It says the blocking outcome fault is "answered in substance: Failed records now carry Outcome/Description Failure". That is the form the same reviewer failed twice, as blocking, in APACHE_ACCESS A Strict ("says 'Failure' only in description text"). It dropped its `TypeId` objection although nothing changed. It missed the empty `System/Name`.

**What the approver reads.** "Scored 1.0", and the review's entry says the outcome fault is fixed. Gaps does report the empty `System/Name`, which the review missed. It does not report five failures without `Success` false, which is the thing it was added for.
**Worth approving?** No.

### 3.4 The three runs compared

| | Lenient | Standard | Strict |
|---|---|---|---|
| A | acceptable, high (1.0) | acceptable (1.0) | good (1.0) |
| B | poor (0.8) | acceptable, high (1.0) | acceptable (1.0) |
| C | poor (0.8) | acceptable, high (1.0) | poor (1.0) |
| LF12-10-B | acceptable, high | acceptable, high | acceptable |

**Standard is the one steady cell in either feed**: three acceptable drafts, all passed at the transform step by the third answer, at 64,000 to 85,000 tokens.

**Lenient and Strict spread from good to poor**, and the split follows the step, not the preset. Every session whose first three transform answers failed conformance with score 0 went to the exhaustion step (A Lenient, B Lenient, C Lenient, C Strict; A Strict after four). B Strict escaped only because its third answer scored 0.75, which broke the run of equal scores, and it passed on its fifth. From the exhaustion step, two sessions wrote a real translation (A Lenient, A Strict) and three wrote placeholders for everything (B Lenient, C Lenient, and C Strict's first candidate).

**Do the scores track quality?** The two drafts at 0.8 are alike and are both poor, so there the score is honest. The seven at 1.0 run from good (A Strict) to poor (C Strict).

**Against LF12-10-B.** Worse. Then: three acceptable drafts, none from the exhaustion step. Now: one good, five acceptable, three poor, with five of nine from the exhaustion step. One thing has held: no review raised the false objection about the year, in any of seven verdicts.


## 4. Was what the approver reads accurate?

### The decision line

- **The keepBest lines are accurate** in all four fallbacks, and say which round, why the session stopped, and which gates fail over the whole stream. They are long, and the approver must still work out that "round 2 stopped without a candidate" means the objections attached are about the draft in front of them.
- **"Awaiting review, scored 1.0" is still misleading by silence** on APACHE_ACCESS A Lenient, B Lenient and C Lenient, and on SYSLOG C Strict.
- **"Scored 0.8" gives no reason.** For the two all-placeholder SYSLOG drafts the line should say what the score means.
- **APACHE_ACCESS A Standard's line omits that the reviewer still objects**, where C Strict's says so.

### The Gaps check

| Part | Result in these 18 sessions |
|---|---|
| Share of marked Unknowns | Right every time it applied: 20 of 20 twice in SYSLOG, and 5, 4, 5 and 6 of 35 in APACHE_ACCESS. The most useful new finding. |
| Empty `System/Name`, `Environment`, `Device` | Right where the element is literally empty (11 drafts for `Environment`, SYSLOG C Strict for `System/Name`). Blind to an empty child (`Device/HostName` in APACHE_ACCESS A Standard) and to the feed name used as `Environment` (7 drafts) or as the device (3 drafts). |
| Fields that reach no event | Fired only in SYSLOG. Never reported the priority, dropped in four drafts. Reported `message` in some drafts and not in others that lose the same words; it appears to pass when the word `password` happens to be in the draft's own `TypeId` or label (inferred from the pattern across nine drafts). Silent on the referrer in APACHE_ACCESS C Strict, and on events that drop most of their record (the bare connections and bare logons). |
| Failures written without `Success` false | **Never fired.** Present in eight drafts. It sees neither an HTTP status of 400 or more, nor `Failed password` beside `Outcome/Description` `Failure`. |

Two side effects:

- Gaps counts the whole stream ("20 of 20", "35 of 35") while the reviewer is shown the sample. Three reviews spent an objection on the mismatch (SYSLOG C Strict, APACHE_ACCESS B Standard and C Standard).
- Gaps is `met` while listing findings, except for the Unknown share.

### The model review

Seventeen verdicts in twelve sessions; sixteen are right.

| Session | Verdicts | Right? | False or harmful | Missed |
|---|---|---|---|---|
| APACHE_ACCESS A Standard | fail, fail | yes, yes | none | feed name as `Environment`; dropped its own note on acting users |
| APACHE_ACCESS A Strict | fail, fail | yes, yes | none | nothing important |
| APACHE_ACCESS B Standard | fail | yes | none | nothing important |
| APACHE_ACCESS B Strict | fail | yes | **rename `Unexpected` to `Skipped`** (blocking) | no outcome on any event; feed name as device |
| APACHE_ACCESS C Standard | fail | yes, six of six true | none | nothing important |
| APACHE_ACCESS C Strict | fail, fail, fail | yes | "Referer has no obvious place"; approved `View` for everything | no `Unexpected` for methods |
| SYSLOG A Standard | pass | yes | none | counts the priority `TypeId` as correct |
| SYSLOG A Strict | pass | yes | none | none |
| SYSLOG B Standard | pass | yes, on the sample | none | feed name as `Environment`; loose message test |
| SYSLOG B Strict | pass | yes | none | none |
| SYSLOG C Standard | pass | yes | muddled count of failures | none |
| SYSLOG C Strict | fail, pass | yes, **no** | accepted `Description` `Failure` as an outcome | empty `System/Name`; dropped its `TypeId` objection |

The reviewer is reliable at spotting what is wrong with a candidate and unreliable at judging whether a revision fixed it.

### Is a low-scoring fallback worth approving?

None of the four is (APACHE_ACCESS A Strict, B Standard, B Strict, C Standard).
All four lack `Success`, and two would hold the stream on the first `DELETE`.
But all four are better than a parked session: each has the right times, clients and users, and each comes with a list of objections that is accurate, bar the one harmful objection in B Strict.
What the screen should make plain is that a fallback is a starting point for a developer and not a candidate for approval.


## 5. Recurring faults, and what would fix them

### 5.1 Failures without `Success` false

*Evidence.* APACHE_ACCESS A Lenient, B Lenient, C Lenient, B Standard, C Standard, B Strict (no outcome at all), A Strict (`Failure:` in a description), SYSLOG C Strict (`Failure` in a description). Gaps silent in all eight.

*Changes.*

- **Make the Gaps failure part see what these feeds hold.** A check that needs no knowledge of the format would do: where a record field takes few distinct values across the stream (an HTTP status, the first word of the message) and the events have no `Success` at all, or the same `Success` on every event, report it with the values. "status takes 15 values across 35 records, including 401, 404 and 500; no event has `Success`" is a finding nobody could ignore.
- **Say in the transform and admit prompts that a description is not an outcome**: a failure is `<Success>false</Success>`, and a word in `Description` does not count. Quote the schema: an absent `Success` means true.
- **Hold the reviewer to the same line** when it judges a revision: an outcome objection is answered only by the `Success` element.
- Consider making this part of Gaps a gate under Standard and Strict.

### 5.2 The exhaustion step as the easy way out

*Evidence.* SYSLOG B Lenient and C Lenient (20 of 20 placeholders), SYSLOG C Strict's first candidate, `PROPFIND` and `PUT` as Unknowns in APACHE_ACCESS A Strict and B Strict. In LF12-10-B no SYSLOG session reached this step. All 18 first transform answers in these feeds fell short, and in every SYSLOG session where the first three scored 0 on conformance, the step ended.

*Changes.*

- **Do not let three score-0 conformance failures end the transform step.** The rule was meant to stop a session that repeats itself; a score of 0 three times, with different shortfalls each time, is a session still finding its feet. Apply the rule only above 0, or only where the shortfalls are the same.
- **Work out why the first answer is never valid.** Eighteen of eighteen is not chance. A minimal valid event in the transform prompt, with the elements in schema order, would probably save a turn or two in every session.
- **Refuse a draft that is all placeholders.** Where Gaps reports that most records are Unknowns, ask once more with that finding. SYSLOG C Strict shows it works: its review said exactly that and the next candidate wrote `Authenticate`. Under Lenient there is no review, so the placeholder is drafted.
- **Tighten the admit prompt**: an Unknown is for a record whose meaning the schema cannot hold, not for one the transform step failed to make valid. The stylesheet in B Lenient already has every value a logon needs.

### 5.3 Revision rounds that end with nothing

*Evidence.* APACHE_ACCESS A Strict round 3 (three answers at 0, stopped), B Standard round 2 (five short), B Strict round 2 (three at 0 on completeness), C Standard round 2 (five short). The two that converged (A Standard, C Strict) are the two acceptable drafts.

*Changes.*

- The same relaxation of the three-in-a-row rule: A Strict's last round was stopped after three answers.
- **Show the model the record it has to fix.** B Strict and C Standard failed over the whole stream on line 29, a `DELETE` the sample did not hold. If the question carried only the finding as stored, the method name was cut off ("Unrecognised request me…"). Add the failing record to the sample for that round, and never truncate an `Unexpected` reason. (Whether the prompt was truncated as the stored finding is, I could not see; that part is inferred.)
- **Reword the Completeness finding** for a record marked `Unexpected`. It now reads as an invitation to write `Skipped`, and the reviewer in B Strict passed that on as a blocking objection. It should say: this value was not expected; add a branch that translates it.

### 5.4 A review that steers towards the weakest valid answer

*Evidence.* APACHE_ACCESS C Strict: every request a `View` after three reviews, and the reviewer pleased. SYSLOG C Strict: `Description` `Failure` accepted.

*Changes.*

- When the review objects that an action is wrong, have it **name the action it expects** ("a refused `POST` is still a `POST`: keep the action and set `Success` false"), not only what is wrong.
- When it judges a revision, have it **restate each earlier objection as answered or not answered against the element concerned**, and carry forward non-blocking objections that nothing addressed.
- Add a mechanical note where a revision reduces the number of distinct event actions, so that a collapse like C Strict's is visible to the reviewer and the approver.

### 5.5 `Environment`, `System/Name` and the device

*Evidence.* `Environment` is empty in 11 drafts and the feed name in the other 7: wrong in 18 of 18. The feed name is the device in APACHE_ACCESS A Lenient, A Strict and B Strict; `Device` is empty in the other six. SYSLOG C Strict has an empty `System/Name`.

*Changes.*

- The model cannot know the environment, and the schema requires the element. **The flow should supply it**: a value from the learning configuration passed to the stylesheet, or one stated convention in the prompt. Leaving it to the model gives two wrong answers every time.
- **Say what the device is when the record does not name the host that wrote it**, and which metadata key, if any, holds it. Three different keys were tried in these drafts (`RemoteHost`, `ReceivedHost`, `Feed`).
- **Extend Gaps** to report a value equal to the feed name in `Environment`, `Device` or `System/Name`, and an element whose only children are empty.

### 5.6 Request targets split on spaces, and other positional reading

*Evidence.* APACHE_ACCESS URL cut on lines 16 and 18 in A Strict, B Lenient, C Lenient and C Standard; line 19 garbled in B Strict and C Strict. SYSLOG B Standard would read `invalid user` lines by position (inferred).

*Changes.*

- The review caught every case it was shown, so under Standard and Strict this is covered. Lenient has nothing.
- A mechanical check would catch it everywhere: **an event value that is a proper prefix of a longer token run in the record's field** (`/docs/annual` against `/docs/annual report 2024.pdf`) is almost always a cut.

### 5.7 A priority number as `TypeId`

*Evidence.* SYSLOG A Standard, C Lenient, C Strict; two of three in LF12-10-B. The review objected once, as a note, and then dropped it.

*Change.* One sentence in the prompt: `TypeId` names the kind of event and must not be built from a severity, a priority or a level. The Literals check could report a `TypeId` that varies while the event's action does not.

### 5.8 Parsers that would lose lines the sample did not hold

*Evidence (all inferred).* A single space before the day in SYSLOG A Lenient, A Standard and B Standard; literal `- -` in A Standard; a fixed three fraction digits in all nine; `X` for the zone in three.

*Changes.*

- Coverage is measured on the sample, which holds neither a single-digit day nor structured data. A sentence in the parser prompt for known formats would help: the day is space-padded in RFC 3164; structured data may be present in RFC 5424.
- More generally, ask every parser for a last expression that takes any line whole, so that a line the others do not match reaches the stylesheet and is marked `Unexpected` there, not dropped in the parser with an error.

### 5.9 What moved since LF12-10-B, in one place

- Better: revisions that are edits (two APACHE_ACCESS cells up); Strict's cost down by more than half; fallbacks in place of parks, with honest decision lines; the Unknown share reported; no false objections about the year.
- Worse: SYSLOG, through the early end of the transform step; and a draft of nothing but placeholders now reaches the approver.
- Unchanged: outcomes in APACHE_ACCESS; `Environment`; the priority as `TypeId`; "scored 1.0" on drafts that mislead.
