# LF12-10-B review A: APACHE_ACCESS, AUDITD, AUDITD_AUSEARCH

10 December 2026. Nine sessions (three feeds, three presets), learned as XSLT by Claude Haiku, none served.

Method: each draft is judged from `corpus.jsonl` (what it wrote for the sample) and from the logic of `transform.xsl` and `parser.xml` read against the whole of `input.txt`.
Anything not seen in a corpus output is marked **inferred**.
Line numbers are lines of `input.txt`.
Grades follow section 1 of the LF18N review: good, acceptable, poor.
Each session is judged on its own first and then compared with the same session in LF12-10-A.

## Summary

| Feed | Lenient | Standard | Strict |
|---|---|---|---|
| APACHE_ACCESS | **poor** (admit draft; A: poor). Outcomes on 26 of 28 events, but the two password guesses are logons with no outcome | **poor** (transform step; A: poor). Nothing lost, but no outcome on any event and every `POST` is a `Create` | **poor** (admit draft; A: parked). Every `POST` is an empty Unknown; requests with a space in them become bare connections |
| AUDITD | **poor** (admit draft; A: poor). 23 events for 8 audit events, logon outcome only in free text | **poor** (admit draft; A: poor). 14 of 19 sample lines are empty Unknowns | **poor**, upper edge (transform step; A: parked). Right users, outcomes and arguments, but four process events per execution, two of them invented |
| AUDITD_AUSEARCH | **poor** (admit draft; A: poor). `root` invented as the user of two failed logons; 9 of 23 records are empty Unknowns | **PARKED** out of time with three passing drafts behind it (A: poor draft). Last stylesheet poor (inferred) | **acceptable**, lower edge (transform step; A: parked). One event per audit event, right users, nothing lost, but most of it in one text field |

Every event in every corpus carries the year of its record, 2026, and no stylesheet drops a year: the three Apache stylesheets read `yyyy`, the three AUDITD stylesheets convert the Unix time, and the three AUDITD_AUSEARCH stylesheets (including the parked one) read `MM/dd/yyyy`.
LF12-10-A's worst fault, the forged year, does not occur in these nine sessions.
The times gate did not fire once in them.

The model review ran in five sessions and gave nine verdicts.
Seven were `fail` and all seven were right.
Two were `pass`: one is defensible (AUDITD_AUSEARCH Strict) and one is wrong (AUDITD Strict).
The new paragraph on times did not mislead any of the nine reviews, and it produced one new and correct observation.

The largest change from LF12-10-A is under Strict: all three sessions parked in A, and all three produced a draft in B.
Two of those drafts were improved by the review loop.
The third (APACHE_ACCESS) went round three times, got worse between the second and third candidate, and cost 1.5 million tokens.


## 1. APACHE_ACCESS

35 lines of Apache combined log.
The sample held lines 1 to 28; the Strict corpus also holds line 29.
The time is right in every output: `21/Sep/2026:23:58:01 +0100` becomes `2026-09-21T22:58:01.000Z`, and the lines after midnight (26 to 28) are correctly written as 23:00 on 21 September UTC.
All three parsers read all 28 sample lines into the same nine fields.

### 1.1 Lenient: poor (LF12-10-A: poor) — better than A, same grade

The draft was written by the exhaustion step (`admit`, turn 9), although the stylesheet that stands writes no Unknowns.

What is right:

- One event per line, with the client address and the user where the line has one.
- `GET`, `HEAD` and `PROPFIND` are `View` events with `Resource/URL`; `PUT` is an `Update`; `DELETE` is a `Delete` (inferred for line 29).
- Every one of those has an `Outcome`, true for 2xx and 3xx and false for 4xx and 5xx. In LF12-10-A no event had an outcome.
- The probe strings on lines 13, 16, 17 and 18 arrive intact in the URL.
- A status outside 2xx to 5xx writes `Unexpected`.

What is wrong:

- **The two password guesses read as successful logons.** A 401 with a user name (lines 7 and 8) becomes `Authenticate` with action `Logon` for `admin` and `root`, and this is the only branch that writes no `Outcome`. The claimed name is also written as the acting user. An analyst sees `admin` and `root` logging on from 198.51.100.23. This is why the grade stays at poor.
- **Five lines are reduced to "something was received".** Lines 5, 11, 20, 22 and 23 fall to the default branch, `Network/Receive`, which holds the client address and an outcome and nothing else. The `CONNECT` target `www.example.com:443` (line 20), the `SSTP_DUPLEX_POST` path (line 22) and the TLS bytes (line 11) are lost. The refusal is at least visible, which it was not in A.
- **The default branch is silent.** Any method the stylesheet does not list, such as `PATCH`, would become a `Network/Receive` with no request text and no `Unexpected` (inferred).
- Status code, bytes, referrer, user agent, method and HTTP version appear in no event. Line 13 carries the Log4Shell string in its referrer and user agent as well as its URL; only the URL copy survives. The `sqlmap` user agent on line 16 is lost.
- `POST` is written as `Process` with action `Call` and the whole request line as `Command` (lines 10, 12, 26). It is an odd choice, but the request and the outcome are kept, which is far better than A's empty Unknowns.
- `Environment` is the feed name (`LF12-10-B-APACHE_ACCESS-EVENTS`), `Device` is an empty element, and `Client/IPAddress` is written without testing that the value is an address.

Inferred for the unseen lines: 29 `Delete`, succeeded; 30, 34, 35 `View`, succeeded; 31 and 33 `Process/Call`, failed; 32 `View`, failed.

**Model review:** none (off under Lenient).

**findings.json:** every check `met`, no findings. Nothing tells the approver that the draft came from the exhaustion step, or that the only two events without an outcome are the two failed logons. "Scored 1.0" is misleading by silence, as in A.

**Compared with LF12-10-A:** better. A had no outcome anywhere and nine empty Unknowns; B has outcomes on 26 of 28 events and no Unknowns. The grade does not move because the two events that matter most to a security reader are the two that are wrong.

### 1.2 Standard: poor (LF12-10-A: poor, close to acceptable) — about the same, different faults

The draft passed at the transform step (turn 7); it is not an exhaustion draft.
It is the simplest stylesheet of the nine: two branches.

- **Nothing is lost.** Every event holds one `Description`: `Request GET /admin/ HTTP/1.1; status 401; bytes 459; referrer -; user agent curl/8.5.0`. All 28 sample lines are accounted for, with no Unknowns and no skips.
- **No event has an `Outcome`.** The status is only in the description. Lines 6 to 8 (401), 11, 12, 18, 19 (400), 14, 15, 21 (404), 20, 22 (405) and 23 (408) all read as things that succeeded. A had this right.
- **Every `POST` and `PUT` is a `Create`.** Line 10, alice disabling user 42, is a `Create`. Line 12, the path-traversal probe refused with 400, is a `Create` with no outcome: it reads as something created.
- **Everything else is a `View`**, including `CONNECT` (line 20), `OPTIONS` (line 5), the TLS bytes (line 11) and the idle 408 (line 23). **Inferred:** line 29, `DELETE /dav/team/old%20notes.txt`, would also be a `View`. A deletion written as a view is a serious fault that the sample could not show.
- No value has its own element: no `URL`, no response code, no user agent.
- A 401 with a user name (lines 7, 8) is a `View` by `admin` or `root`.
- `Environment` and `Device` are empty elements. There is no `Unexpected` branch at all: every line of any shape becomes a `View`.

**Model review: verdict `fail`, two blocking objections. The verdict is right, for a narrower reason than the real one.**

- True and blocking: records 10 and 12, `POST` written as `Create`. It rightly left record 26 (an order created, 201) out of this objection.
- True, but under-rated and incomplete: it noticed the missing outcome only on records 7 and 8 and called it non-blocking. The fault is on every event, and thirteen sample records state a failure that no event carries. This is the stylesheet's main fault and the review treated it as a detail of two records.
- True and minor: record 5 is Apache's internal dummy connection; record 23 has no request.
- Missed: `CONNECT` as a `View`; nothing structured; empty `Environment` and `Device`; no handling of anything unexpected.
- Nothing false. Its summary says the times are right, which they are.
- **The times paragraph:** neither helped nor misled. The review made no objection about the `Z`, the offset or the year.
- What changed after the fail: nothing. The review is advice under Standard and the draft stands as "Awaiting review, scored 1.0".

**findings.json:** the four mechanical checks are `met` with no findings. The model review's entry puts its summary third in the list of findings, between the objections, and cuts it off ("Look at the auth-failure and dummy-connect…"). No check noticed that the status varies across the sample while no event's outcome does.

**Compared with LF12-10-A:** about the same. A had the outcomes right and lost four records to Unknowns; B loses nothing and has no outcomes. B's inferred `DELETE` as `View` tips it slightly worse.

### 1.3 Strict: poor (LF12-10-A: parked) — better, at a high price

The draft was written by the exhaustion step (`admit`, turn 34) and is the third candidate of the session.
Each of the three was failed by the model review; after the third the session stopped with "the reviewing model still objected after 3 reviews; read its objections before you approve it".
35 turns, 1.53 million tokens.

What is right:

- Well-formed `GET`, `HEAD` and `PROPFIND` are `View` with `URL` and outcome; `PUT` is `Create`; `DELETE` is `Delete` (line 29, in the corpus).
- A 401 with a user name (lines 7, 8) is a failed `Logon`, with `Success` false. This is the best handling of those two lines in either run.
- An unlisted method in a well-formed request, and a status outside 2xx to 5xx, write `Unexpected`.

What is wrong:

- **Every `POST` is an empty Unknown**: `<Unknown><Data Name="LearningFlowUnknown" Value="HTTP POST request"/></Unknown>`, with no URL and no outcome. Lines 10, 12 and 26 in the sample, and lines 31 and 33 inferred. Alice disabling a user, a refused path-traversal probe, an order placed and a 500 are indistinguishable.
- **A request with a space in its target is not recognised as a request.** The test is `^[A-Z]+ \S+ HTTP/\d\.\d$`. Line 16 (`GET /search?q=\"union select\"`, 200) becomes a `Network/Connect` with `Success` true and nothing else: a SQL injection probe that was answered reads as a plain connection. Line 18 becomes a failed connection, and so do line 19 (`GET /` with no version) and line 22 (the underscore in `SSTP_DUPLEX_POST` fails `[A-Z]+`, so it never reaches the method test that would have written `Unexpected`).
- A 401 with no user (line 6) is a failed `Network/Connect`; `/admin/` is lost.
- `CONNECT` (line 20) is a failed `Connect` whose only destination detail is `HTTP/1.1`. The host and port are lost. The failure is visible, which it was not in A's refused stylesheet.
- Status code, bytes, referrer and user agent appear in no event.
- `Environment` is the feed name and `Device` is empty.

**Model review: three verdicts of `fail`. All three look right; only the third can be checked against a stylesheet.**

- *Third review (the draft that stands):* eight blocking objections, all true: the three `POST` Unknowns (records 10, 12, 26), the two requests with spaces (16, 18), the `CONNECT` target (20), the lost `/admin/` (6) and the lost referrer and user agent on the Log4Shell line (13). Its four non-blocking objections are also true, and it correctly worked out from the stylesheet why records 19 and 22 fall through. One slip: the summary calls record 26 "year-crossing"; it crosses midnight, not a year. Missed: the feed name as `Environment` and the empty `Device`.
- *First and second reviews:* their candidates are not in the pack. The first listed 20 blocking objections, most of them one fault repeated per record (the client address dropped from every `View`). The second listed four blocking objections, all on the odd lines 5, 11, 20 and 23, and said the `GET`, `POST`, `PUT` and 401 events matched their records.
- **The session kept the worst of the last two candidates.** By the reviewer's own account, the second candidate translated `POST` and had four blocking faults on edge cases; the third turned `POST` back into an Unknown and has eight. The flow keeps the latest candidate, not the best.
- **The times paragraph:** did not mislead. All three reviews say the times are right and one says why ("converted correctly from the +0100 offset").

**findings.json:** every mechanical check `met`, including `YIELD` and `RULES`. The decision line does warn the approver about the reviewer, which is an improvement on A. Two things mislead:

- "1 objection was left out: it named a record or an event that was not shown". The one left out is the reviewer's only objection about the stream as a whole (record 0: "userAgent, referer and bytes are never carried into any event"). It is true and is the most general thing the review said.
- There is no entry for the times check or the literals check, so the approver cannot tell that they ran.

**Compared with LF12-10-A:** better. A parked on the times gate with a stylesheet that had no outcomes; B produced a draft with outcomes and a correct warning attached. The draft is still poor.

**Why it cost so much.** Each failed review sent the session back to the transform step, and each time the first answer scored 0 on completeness and the next three or four scored 0 on conformance (turns 19 to 23 and 27 to 31). The model did not revise the reviewed stylesheet; it wrote a new one each time, failed to make it valid, and fell to the exhaustion step, which is where the `POST` Unknown came back.


## 2. AUDITD

23 lines of raw auditd forming 8 audit events (serials 20000 to 20007).
The sample held lines 1 to 19, so line 20, `USER_START res=success` straight after `USER_LOGIN res=failed`, was again not shown.

**All three parsers again split on newline and write one record per line.** None joins the lines of one audit event, and coverage scored 1.0 each time.
The time is right in every output: `1789982102.100` becomes `2026-09-21T09:15:02.100Z`.

One fault is common to all three and was not present in the same form in A's drafts: **the Unix time is passed through the feed's time zone.**
Lenient and Standard convert the epoch to a UTC date and time, then hand that text to `stroom:format-date` with `$zone`.
Strict builds its origin with `stroom:format-date('19700101000000', 'yyyyMMddHHmmss', $zone)`.
A Unix time is absolute.
On a feed whose zone is not UTC every event would be shifted by the zone's offset (inferred; the sample ran with UTC).
With Strict's form and `Europe/London` the shift is an hour all year round, because Britain kept summer time through 1970.

### 2.1 Lenient: poor (LF12-10-A: poor) — slightly better, same grade

Draft written by the exhaustion step (`admit`, turn 8).

- **23 events for 8 audit events** (19 seen, 4 inferred).
- **Each execution is written twice.** The `SYSCALL` line is a `Process/Execute` with the executable, the pid and the user; the `EXECVE` line is a second `Process/Execute` with the command and its arguments and no user. Anyone counting executions counts ten for five. The user and the arguments are never on the same event.
- **No outcome on any event.** The logons carry `res=success` or `res=failed` in `EventDetail/Description` and have no `Outcome`. Line 19, frank's failed logon, is a `Logon` that reads as successful unless the description is read. The `SYSCALL` branch accepts only `success=yes` and writes no outcome; a failed `execve` would write `Unexpected` (inferred).
- **`CWD` and `PATH` lines are empty Unknowns** (6 of 19): the working directory and the path are lost.
- **Two logons per login.** `USER_START` is a second `Logon`.
- **Line 20 (inferred):** a second `Logon` for frank at the same instant, with `res=success` in its description, beside the failed one.
- `Environment` is the feed name. Lost entirely: `uid`, `ses`, `tty`, `ppid`, `key`, `exit`, the serial.
- Good points: the client is written as `IPAddress`; `Generator` is `auditd`; the user of `USER_START` is read from `acct`; unknown types, operations and results write `Unexpected`.

**Model review:** none.

**findings.json:** all `met`, no findings. Coverage 1.0 says every line was read, which is true and hides that no audit event was assembled.

**Compared with LF12-10-A:** slightly better. A invented `ChangeDir` and `Access` events and wrote empty user ids; B writes honest (if useless) Unknowns for those lines and leaves out a user it does not have. A had outcomes on its `SYSCALL` events; B has none.

### 2.2 Standard: poor (LF12-10-A: poor) — the same

Draft written by the exhaustion step (`admit`, turn 11).
This is LF12-10-A's Standard draft again, almost element for element.

- **14 of 19 sample lines are empty Unknowns** (17 of 23 inferred): every `SYSCALL`, `EXECVE`, `CWD` and `PATH` line. No command, argument, pid, outcome or directory survives. The five executions in the stream are invisible. The Lenient and Strict sessions translated the same lines.
- Logons: two per login, each with the right user, client and outcome. Line 19 is `Success` false. Line 20 (inferred) would be a successful logon by frank at the same instant.
- **`Generator` is the executable of the audited process**: `/usr/sbin/sshd` on logons and `/usr/bin/cat` on the `SYSCALL` Unknowns.
- `Client/HostName` holds an IP address. `Environment` is the feed name. The serial is parsed and never written.
- The parser cuts `msg='op=login ... res=failed'` at spaces, so `msg` is `'op=login` and `res` is `failed'`; the stylesheet strips the stray quotes.

**Model review: verdict `fail`, fourteen blocking objections. The verdict is right.**

- True: every one of the fourteen. They are one fault, "the record is reduced to a placeholder", stated once per record. The prompt's limit of twenty objections was nearly used up on it.
- True and non-blocking: one execution written as three or four unlinked events; `USER_START` written as a logon; the Unix time passed through the feed's zone.
- One false remark inside a true objection: record 4 says "Generator 'auditd' is a constant, not a value the record holds". `auditd` is the right generator. The review then missed the wrong one, `/usr/bin/cat`, on the neighbouring records.
- Missed: two logons per login as a count; an IP address in `HostName`; the feed name as `Environment`.
- **The times paragraph helped.** The summary says "the Unix-time year [is] right", which is the check the paragraph asks for, and the zone objection is a correct application of it: the paragraph says a missing zone comes from the feed, and the reviewer worked out that a Unix time has no missing zone.
- What changed after the fail: nothing.

**findings.json:** completeness `met` with no findings for a draft that marks three quarters of its records Unknown, as in A. The review's summary again sits in the middle of the findings list.

**Compared with LF12-10-A:** the same draft, the same grade, and a review of the same quality with one better observation (the zone).

### 2.3 Strict: poor, upper edge (LF12-10-A: parked) — better

The draft passed at the transform step (turn 10); it is not an exhaustion draft.
It is the second candidate: the first was failed by the model review and the second was passed.
11 turns, 343 thousand tokens: the cheapest Strict session of my three.

What is right:

- Logons have the right user, client and outcome; line 19 is `Success` false.
- The `SYSCALL` line is a `Process/Execute` with the command, pid, user and an `Outcome`, and a failed `execve` would be written as failed (inferred).
- The `EXECVE` line carries the arguments. `Generator` is `auditd`.
- Unknown types and values write `Unexpected` with every value in the reason.

What is wrong:

- **Four process events for one execution, two of them for things that did not happen.** The `CWD` line is a `Process` with action `Access` and `Command` `cwd=/home/erin`. The `PATH` line is a `Process` with action `Access` and `Command` `/usr/bin/grep`. Nothing was accessed; these lines describe the execution. The sample's 5 executions are 14 `Process` events, and the stream's would be 17 (inferred).
- The `EXECVE` event is a second `Execute` with no user, and its `Arguments` repeat the command name (`cat /etc/hosts` beside `Command` `cat`).
- **Two logons per login**, and **line 20 (inferred)** is a successful logon by frank at the instant of his failed one.
- The executable path, `exit`, `ppid`, `tty`, `key` and the serial are lost, so the four events of one execution can be joined only by identical times.
- `Client/HostName` holds an IP address; `Environment` is the feed name.
- The time origin is built in the feed's zone, as described above.

Had the parser joined the lines this would be an acceptable translation.
As it is, an analyst sees accesses that did not happen and three times as many process events as executions, so it stays poor.

**Model review: first verdict `fail`, right; second verdict `pass`, wrong.**

- *First review:* four blocking objections, all true and all the same fault: the first candidate wrote `CWD` lines as action `ChangeDir`, a directory change the record does not state. This is exactly the invented event of A's Lenient draft, and the review caught it. Its non-blocking objections were also true: `USER_START` doubles the logon count; the serial is not carried so the events cannot be tied together; one execution is four events; an IP address is in `HostName`; the time origin is in the feed's zone.
- *What the model did with it:* the least it could. It renamed `ChangeDir` to `Access` and put `cwd=` in front of the value. The event is still a process action that did not happen.
- *Second review:* `pass`, with no blocking objection. It still listed the real faults as advice: one execution as four events ("not false but may inflate counts"), `CWD` and `PATH` values in `Command`, the session open as a logon, the zone. It knew what was wrong and passed it.
- **Why it passed:** the prompt allows an objection to block "only where an event says something false or loses what the record says". The reviewer reads a split event as true and nothing as lost, so its own first criterion, "one thing that happened is not written as several", can never block. `Access` sounds neutral, so the invented event no longer reads as false.
- Missed in both reviews: line 20, which neither could see; the repeated command name in `Arguments`.
- **The times paragraph helped:** the first review confirms the year ("Unix epoch converted to 2026-09-21 and milliseconds kept"), and both raise the zone on the origin as a latent fault, correctly and without blocking on it.

**findings.json:** all gates `met`, including `YIELD`: 19 events for 19 one-line records is a perfect yield, so the check cannot see that 8 audit events became 23. "1 objection was left out" again, and it is the grouping objection (record 0), the most important thing the second review said. The approver sees "scored 1.0", a review that passed, and no mention of the split.

**Compared with LF12-10-A:** better. A's session forged the year and parked on the literals gate. B's has the right time, a right outcome on every logon and execution, and reaches a draft in 11 turns. The Strict stylesheet no longer writes `1970-01-01T00:00:00Z`; it writes `19700101000000` instead, which is the same constant in a shape the literals check evidently accepts (inferred). The check was avoided rather than fixed, and the avoidance is what brought the feed zone into the origin.


## 3. AUDITD_AUSEARCH

76 lines of `ausearch -i` output, 27 audit events separated by `----`.
The sample held 19 whole events and, once more, event 20423 cut to its `PROCTITLE` line (line 56).
Later rounds added lines 60, 62, 64 and 76 to the Lenient and Strict corpora.
All three parsers split on `----` and keep an event's lines together.
The time is right in both corpora: `09/21/2026 23:58:02.114` becomes `2026-09-21T23:58:02.114Z`, read month first with the year kept, and the zone taken from the feed because the source gives none.

### 3.1 Lenient: poor (LF12-10-A: poor) — the same grade, different faults

Draft written by the exhaustion step (`admit`, turn 16), the second exhaustion draft of the session.

- **`root` is invented as the user of two failed logons.** The stylesheet takes the first usable value of `acct`, `id`, `auid`, `uid`. On line 14 `acct` is `?`, and on line 16 it is `(invalid user)`; both are rightly rejected, `auid` is `unset`, and the choice falls through to `uid=root`, which is the uid of the `sshd` process. Both events say that `root` failed to log on from 203.0.113.45, as acting user and as subject. LF12-10-A wrote `unset` here; `root` is worse, because it is believable.
- **Every multi-line event is an empty Unknown.** The stylesheet reads only the first line of a record, which is `PROCTITLE`, and writes `<Unknown><Data Name="LearningFlowUnknown" Value="PROCTITLE"/></Unknown>` with no user. Lines 18 to 23, 25 to 28, 32 to 37, 49 to 54 and 56 are all the same event apart from their times. **The denied read of `/etc/shadow` (lines 25 to 28) is invisible.** Inferred: so are the outbound `connect` (56 to 58) and the new audit rule (66 to 68).
- **`USER_CMD`, `SERVICE_STOP`, `SERVICE_START` and `ANOM_ABEND` are empty Unknowns too** (lines 41, 45, 47, 60). The sudo command, the unit name and the signal are lost. 9 of 23 corpus records are Unknowns.
- The service events name `root` as the user, again from the `uid` of the process.
- **The sudo session (line 43) is a logon by `root`.** `acct=root` is taken first, so dave, who ran sudo, is on neither the event source nor the subject.
- Four logons per login (`USER_AUTH`, `LOGIN`, `USER_START`, `USER_LOGIN`). `USER_ACCT` and `CRED_ACQ` are `Authorise` events. The cron session (line 30) is a root logon.
- `Environment` is `stroom:meta('Environment')`, which is empty.
- Good points: the logons that have a name carry the right one (the `unset` fault of A is gone); outcomes are right on every authentication; `ADD_GROUP` and `ADD_USER` are `Create/Group` and `Create/User` `henry` by dave; `?` is kept out of `Client`; unknown types, operations and results write `Unexpected`.
- Inferred for unseen lines: 70 and 72 are failed logons by frank, correctly named; 74 and 76 are two logoffs for one session close.

**Model review:** none. The first Strict review of this feed caught exactly the `root` fault at its first reading (see 3.3). Under Lenient nobody looked.

**findings.json:** all `met`. Coverage repeats A's wording about the leading `----`: "consumed 75 of 76 lines ... the rest of the input was discarded ... Lines not consumed: 1". No check noticed that 9 of 23 records are Unknown, or that a user id is the uid of a daemon.

**Compared with LF12-10-A:** the same grade. A's draft wrote the syscall events as executions with no user and no outcome; B's writes them as nothing at all. A wrote `unset` as a user; B writes `root`. Neither would be safe to use.

### 3.2 Standard: PARKED, out of time (LF12-10-A: poor draft) — worse as an outcome

15 minutes 18 seconds, 30 turns, 1.78 million tokens: the most expensive of the nine sessions, and it produced nothing.

**Why it parked.** No check blocked it at the end.
The session passed three times, at turns 9, 17 and 23, each time at the exhaustion step.
Each pass was followed by a round on further records, each round began with a first answer scoring 0 on completeness, and the time limit fell during the fourth round.
No model review ran.
This is what happened to the Strict session of this feed in LF12-10-A, now under Standard.

**Was the last stylesheet right?** No. `transform.xsl` is the one that passed at turn 23. There is no corpus, so everything here is **inferred**:

- The time would be right: the stylesheet cuts `09/21/2026 23:58:02.114` out of the first `msg` field and reads it as `MM/dd/yyyy HH:mm:ss.SSS`. The year is kept. A's Standard draft dropped it.
- One event per audit event.
- Multi-line events use only their first line: each is a `Process/Execute` whose `Command` is the proctitle, with no user, no pid and no outcome. The denied `openat` of `/etc/shadow` (lines 25 to 28) is an execution of `cat /etc/shadow` by nobody that reads as successful. This is the fault of A's Lenient draft.
- The parser ends a value at whitespace followed by `[\w-]+=`, so `--exclude=` cuts the proctitle on line 49: `Command` would be `tar -czf /tmp/backup 2025.tgz`.
- `USER_CMD`, `SERVICE_STOP` and `SERVICE_START` are empty Unknowns.
- Four logons per login. The failed logons with no usable name (lines 14, 16) put the server `db01` as the subject of the logon. The sudo session (line 43) is a logon by `root`.
- `ANOM_ABEND`, `ADD_GROUP` and `ADD_USER` (lines 60, 62, 64) would write `Unexpected`: the round that was to add them is the one that ran out of time.
- `Environment` is the feed name.

Grade if it had been drafted: **poor**.

**findings.json:** none. `report.json` says only that time ran out and suggests giving it more. It does not say that three passing stylesheets existed, which is the fact the person most needs.

**Compared with LF12-10-A:** worse as an outcome, because A drafted and B parked. The stylesheet is better in the one respect that mattered most in A: the year is right.

### 3.3 Strict: acceptable, lower edge (LF12-10-A: parked) — much better

The draft passed at the transform step (turn 17); it is not an exhaustion draft, though an exhaustion draft passed earlier (turn 9).
It is the third candidate: the review failed the first two and passed the third.
18 turns, 696 thousand tokens.
This is the best draft of my nine sessions, and the only one in either run that a developer could start from.

What is right:

- **One event per audit event**, including the multi-line ones.
- **The right user everywhere.** `auid` is preferred, then `acct`, then `id`, with `unset`, `?` and `(invalid user)` rejected. Erin is the user of the `/etc/shadow` event, dave of the sudo command and of the sudo session, and the container process with `uid=unknown(100999)` (line 37) has no user rather than a wrong one.
- **One logon per login.** Only `USER_LOGIN` is a `Logon`. `USER_AUTH`, `USER_ACCT`, `CRED_ACQ` and `LOGIN` are `Authorise` events with outcomes, and `USER_START` is a session start.
- **Nothing is lost from the process events.** `Command` holds every field of every line of the audit event, labelled by line type. The denied `openat`, its `EACCES`, the file, the `shadow-read` key, the sudo command and the unit `nginx` are all there to be read.
- `ANOM_ABEND` is a `Process/Terminate` with the executable, pid and signal. Services are `Startup` and `Terminate` with type `Service`. Unknown types write `Unexpected`.

What is wrong:

- **Process events have no `Outcome`, and every syscall is an `Execute`.** The denied read of `/etc/shadow` (lines 25 to 28) is a `Process/Execute` by erin whose failure is visible only in the text of `Command` (`success=no exit=EACCES(Permission denied)`). A search on failed outcomes would not find it, and an `openat` is not an execution. Inferred: the `connect` (56 to 58) and the audit rule change (66 to 68) would likewise be `Execute`.
- **Nothing is structured.** `Command` is a dump of the record, up to 900 characters long; `Arguments` and `ProcessId` are unused except for `ANOM_ABEND`. The `Authorise` events put the same dump in `Resource/Name`. `TypeId` is `PROCTITLE` for every multi-line event.
- **`Generator` is the audited program**: `sshd`, `cat`, `tar`, `sudo`, `systemd`, `useradd`.
- **`Environment` is `LF12-10-B`**, cut out of the feed name.
- The failed logon on line 16 has `db01`, the server, as its subject, and `(invalid user)` is lost. Line 14, a failed authentication, is an `Authorise` event.
- Session open is a `Process/Startup` but session close is a `Logoff`, so the cron job (lines 30, 39) starts a process and then logs off; one login will end in two logoffs (lines 74, 76, inferred).
- `ADD_GROUP` and `ADD_USER` are both `Create/Resource` named `henry`; only `TypeId` tells them apart.
- The parser cuts `msg='op=...` at spaces and makes a field named `--exclude`; the stylesheet's dump happens to reassemble both.
- A lone `PROCTITLE` record (line 56 as the sample cut it) is an execution with no user: the branch learned from the cut sample, for the fourth time in four runs.

The meaning of each event is right at the level of its type, the user is right, and nothing is invented apart from `Generator` and `Environment`.
The information is there but in free text, and the outcome of two events must be read out of it.
That is the definition of acceptable, at its lower edge.

**Model review: two verdicts of `fail`, both right; one of `pass`, defensible but generous.**

- *First review:* three blocking objections, all true and all important: records 7 and 8, `root` invented as the user of failed logons from the uid of `sshd` (the fault that stands uncorrected in the Lenient draft); record 1, four logons for one sign-in. Non-blocking and true: missing outcomes, the denied `openat` reading as a successful execution, the sudo session as a logon with `acct=root` dropped.
- *Second review:* two blocking objections, both true: `USER_ACCT` and `CRED_ACQ` computed a success value and never wrote it. It read the stylesheet to see that.
- *Third review:* no blocking objection. Its advice is accurate: no structured outcome on the denied read (record 10); `EINPROGRESS` on a non-blocking `connect` "is not a clear failure" (record 19), which is a better judgement than LF18N's draft made; `(invalid user)` dropped (record 8).
- **The loop worked here.** Each fail named a real fault and the next candidate fixed it, in two turns each time. The `root` user, the four logons and the missing outcomes are all gone from the final draft.
- **Its severity is inconsistent.** In the second review a missing outcome on a successful accounting step is blocking, while in the same review a missing outcome on a denied read of `/etc/shadow` is advice. The reason is the prompt's wording again: the first is "lost" and the second "survives in the Command text".
- Missed in all three: `Generator` as `cat` or `sshd` (the first review's summary calls the generators right); `Environment` cut from the feed name; every syscall called `Execute`; `USER_AUTH` as `Authorise`; `TypeId` `PROCTITLE`.
- Wasted: the first and third reviews each spend an objection on the coverage finding about "one line of 76 not consumed", which is the leading `----`.
- **Provenance, as in A:** the objections on record 19 cite `EINPROGRESS` and the destination port 443, which are on lines 57 and 58. The corpus shows record 19 as the lone `PROCTITLE` line, and its event holds neither value. The reviewer was shown a fuller record than `corpus.jsonl` holds. Its statements are true of `input.txt`, but the pack does not show what it reviewed.
- **The times paragraph helped:** the second summary says "correct times ... and years" and the third "year and midnight rollover preserved". No review objected to the zone, which the source does not give; before the paragraph that was a likely false objection.

**findings.json:** all gates `met`. Coverage carries the same wording about line 1. "1 objection was left out" (the coverage query, record 0; no loss this time). No times or literals entry.

One thing in `turns.txt` needs checking: turns 5 to 8 were refused on `YIELD` at exactly 0.5135, four times. That is 19 over 37, and the sample holds 19 audit events in 37 lines. If the check counted lines, it refused four answers for writing one event per audit event, which is the right thing to do, and sent the session to the exhaustion step (inferred; the pack does not say what was counted).

**Compared with LF12-10-A:** much better. A's session forged the year, passed three times and parked with nothing. B's has the right year, went through the review three times and came out with the best draft of either run.


## 4. Was Haiku's review accurate?

| Session | Verdicts | Right? | Blocking objections true | False or trivial | Missed |
|---|---|---|---|---|---|
| APACHE_ACCESS Standard | fail | yes | 2 of 2 | none | no outcome on any event (seen on two records only, as advice); `CONNECT` as `View` |
| APACHE_ACCESS Strict | fail, fail, fail | yes (third verified) | 8 of 8 in the third | "year-crossing" for midnight | feed name as `Environment`, empty `Device` |
| AUDITD Standard | fail | yes | 14 of 14 (one fault) | "`auditd` is a constant" | `Generator` `/usr/bin/cat`; two logons per login |
| AUDITD Strict | fail, **pass** | first yes, **second no** | 4 of 4 (one fault) | none | passed four events per execution and invented `Access` events, having listed both as advice |
| AUDITD_AUSEARCH Strict | fail, fail, pass | yes, yes, generous | 5 of 5 | two objections on the coverage wording | `Generator`, `Environment`, every syscall as `Execute` |

- **Every blocking objection that could be checked is true.** Across the five sessions I found one false remark (`auditd` as generator), one slip of wording and two objections wasted on a misleading coverage finding. The review does not invent faults.
- **Its fails are reliable; its passes are not.** Seven fails, seven right. Of two passes, one let through a draft that it had itself described as splitting one execution into four events.
- **The blocking rule is the weak point.** "Blocking only where an event says something false or loses what the record says" excludes three things the prompt asks the reviewer to check: one happening written as several events, an outcome that exists only in free text, and an action that is merely the wrong one. All of the review's under-rating in B falls into those three.
- **A fail can be satisfied by a rename.** AUDITD Strict changed `ChangeDir` to `Access` and passed. The second review is not shown the first review's objections or asked whether the substance was addressed.
- **It still repeats one fault per record** (fourteen times in AUDITD Standard, and through most of the twenty objections of the first APACHE_ACCESS Strict review), which uses up the limit of twenty and hides how few faults there are. In the third AUDITD_AUSEARCH review it did write "the same applies to records 14, 15, 16, 17 and 18", so it can.
- **It is still weak on `EventSource`.** One non-blocking remark about the feed name as `Environment` in nine verdicts, none about `Generator`, none about an empty `Device`.
- **The times paragraph did what it was meant to and no harm.** No review in my feeds objected to a `Z`, to an offset being converted or to a zone taken from the feed. Four of the nine summaries mention the year and a fifth states the converted date. It also produced a new, correct finding in three reviews: a Unix time is absolute, so passing it through the feed's zone is a latent fault. That is a careful reading of the paragraph rather than a misreading. What the paragraph was mainly written for, catching a dropped year, was not tested by these feeds: no stylesheet dropped one.
- **One caution about that last point.** Now that the samples and the day of the run are both in 2026, a stylesheet that dropped the year would write exactly the same events as one that kept it. Only a reading of the stylesheet would tell them apart. The reviews did read the stylesheets, but the re-dating has made the fault invisible to every check that looks only at outputs.


## 5. Did the mechanical checks mislead?

1. **"Scored 1.0" and `met` with no findings on drafts that are largely placeholders**: AUDITD Standard (14 of 19), AUDITD_AUSEARCH Lenient (9 of 23), APACHE_ACCESS Strict (every `POST`). Unchanged from A.
2. **Nothing records that a draft came from the exhaustion step.** Five of the eight drafts did.
3. **Yield cannot see a split when the parser has already made it.** AUDITD Strict has a perfect yield for 23 events from 8 audit events. And it may be refusing the right answer where the parser kept events whole (AUDITD_AUSEARCH Strict, 19 over 37, to be checked).
4. **The findings filter drops objections about the stream as a whole** ("named a record or an event that was not shown"). In AUDITD Strict it dropped the grouping objection; in APACHE_ACCESS Strict the only statement that three fields are never carried. The prompt offers "event 0" for a whole record but nothing for the whole stream, and the reviewer uses record 0 for it.
5. **The review's summary is stored as one finding among the objections, in the middle of the list, and cut short** (APACHE_ACCESS Standard).
6. **Coverage's wording for a leading separator** still reads as lost input (AUDITD_AUSEARCH Lenient and Strict), and it now costs review objections as well.
7. **No entry for the times or literals checks in any `findings.json`**, including the three Strict ones where they are gates. A person cannot tell whether they ran and passed or did not run.
8. **Nothing checks for an outcome.** APACHE_ACCESS Standard has a status on every record and an outcome on no event. APACHE_ACCESS Lenient and AUDITD Lenient each leave it off exactly the events where a failure matters.
9. **Nothing checks `EventSource`.** The feed name is the `Environment` in five drafts and part of it in a sixth; two drafts leave it empty; `Generator` is `cat` in two.
10. **The parked session's report does not say that passing drafts existed** (AUDITD_AUSEARCH Standard).


## 6. What would help these feeds learn, and learn correctly

This section confirms, corrects or adds to section 5 of the LF12-10-A report. It does not repeat it.

### Confirmed by this run

- **5.4, do not park a session that holds a passing draft.** It happened again, now under Standard (AUDITD_AUSEARCH: passes at turns 9, 17 and 23, then nothing). It is no longer a Strict problem. When time runs out, the last passing stylesheet should go to the review and to the person, marked as not covering the unfinished round.
- **5.5, give Standard one revision round after a failed review.** This run supplies the evidence A could only predict. Under Strict the loop fixed the invented `root` user, the four logons per login and the missing outcomes in AUDITD_AUSEARCH, and the invented `ChangeDir` in AUDITD, in two turns each time. Under Standard the same kind of review failed two drafts and nothing followed.
- **5.5, run the review as advice under Lenient.** AUDITD_AUSEARCH Lenient stands with `root` as the user of two failed logons; the Strict review of the same feed caught that fault at its first reading.
- **5.5, keep the best candidate, not the latest.** APACHE_ACCESS Strict ended on a candidate with eight blocking objections after one with four.
- **5.5, one objection per fault, and keep objections about the stream as a whole.** Both are still open and both cost something here (items 4 and the repetition in section 4).
- **5.6, supply the system name and environment.** Eight of eight drafts invented or emptied `Environment`.
- **5.7, the checks for lost information.** The outcome check and the placeholder check would each have changed a grade in this run: an outcome check on APACHE_ACCESS Standard and Lenient and AUDITD Lenient; a limit on Unknowns on AUDITD Standard and AUDITD_AUSEARCH Lenient. `POST` was declared unknown again (APACHE_ACCESS Strict), by a session that had translated it one candidate earlier.
- **5.8, joining lines that share a key.** All three AUDITD parsers are again one record per line, six out of six across the two runs. Haiku will not do this unprompted. It is the single change that would move AUDITD from poor: the Strict stylesheet's branches are right and only need to be on one event.
- **5.8, cut the sample at a record boundary.** Event 20423 was a lone `PROCTITLE` again and the Strict stylesheet again has a branch for it.
- **5.8, help with schema validity.** Most turns still go on conformance. APACHE_ACCESS Strict spent four turns at conformance 0 in each of its three rounds.

### Corrections to LF12-10-A's section 5

- **5.1 is not settled by re-dating the samples; it is hidden by it.** The times gate did not fire and no year was forged, so the re-dating did its job of testing the translations rather than the calendar. But a dropped year now produces the right output by coincidence, so this run cannot show that the fault is gone. The automatic check proposed in 5.1 (where the record holds a year or a Unix time, the event's year must be that year, and a pattern with no year is refused) is still needed, and the test set should keep at least one sample dated in an earlier year, run with the times check as advice, to exercise it.
- **5.5's "an objection the translation cannot put right should never block" has been met by the times paragraph**, as far as these feeds show. No further change is needed there.
- **5.9 said the model review should be a gate only for a value that contradicts the record.** This run suggests the opposite problem: as a gate it is too narrow already. It should also block on a happening written as several events, on an event for something that did not happen, and on a stated failure with no `Outcome`. Its fails were all right; widening what may block is safe on this evidence.
- **5.4's "the checks disagree" case did not recur**, but a related one did: a failed review sends the session back to a fresh transform question, and the model starts again from nothing (see below).

### Additions

1. **Make a revision after a failed review an edit, not a new attempt.**
   Evidence: APACHE_ACCESS Strict, turns 19 to 25 and 27 to 34. Each round opens with completeness 0, then three or four answers at conformance 0, then the exhaustion step, and the candidate that comes out has different faults from the one that went in. AUDITD Strict and AUDITD_AUSEARCH Strict, where the model did edit, took two turns per round.
   - Give the model the reviewed stylesheet, its outputs and the blocking objections, and ask for the smallest change that answers them.
   - Do not send a revision round to the exhaustion step. If the revision cannot be made valid, keep the reviewed candidate.
   - Stop after a round that leaves more blocking objections than it started with.

2. **Show a repeated review what it said before, and ask whether each objection was answered in substance.**
   Evidence: AUDITD Strict, `ChangeDir` renamed to `Access` and passed. A's 5.5 has this as one clause; this run shows it deciding a gate.

3. **Tell the writer and the reviewer that a Unix time is absolute, and give stylesheets a function for it.**
   Evidence: all three AUDITD stylesheets pass the epoch through `$zone`, each in a different hand-rolled way, and three reviews noticed. A `stroom:` function taking epoch seconds (or documentation of an existing pattern for them) would remove the hand-rolling, the `1970-01-01` literal and the zone fault together. The times paragraph should also go into the transform prompt, not only the review prompt: the reviewer now knows the rule and the writer does not.

4. **Check that the zone is used only where the record has none.**
   Run the sample a second time with a different feed zone. Events whose record holds a Unix time or an offset must not move; events whose record has no zone must. This is cheap, mechanical and would have flagged all three AUDITD drafts. It also confirms APACHE_ACCESS, where the `+0100` in the record must win.

5. **Do not let the literals check be satisfied by a change of shape.**
   Evidence: AUDITD Strict writes `'19700101000000'` where the other two presets write `'1970-01-01T00:00:00Z'` (inferred that the check accepts one and not the other). Either both are the Unix epoch and allowed, or neither is. Addition 3 removes the need for either.

6. **Give the reviewer a place for objections about the whole stream, and keep them.**
   Add "record 0" to the prompt explicitly for a fault of every record, and stop the findings filter from dropping it.

7. **Check what the yield check counted for multi-line records.**
   Evidence: AUDITD_AUSEARCH Strict, four refusals at 19 over 37. If it counts lines it penalises the correct grouping; it should count the records the parser wrote. This extends 5.2, which covers pipelines with no Data Splitter, to a Data Splitter that groups lines.

8. **Rewrite the coverage finding for a leading or trailing separator.**
   Say "line 1 is a separator and holds no record" where the unread text matches the split delimiter. The present wording has now drawn four review objections across the two runs.

9. **Say in the pack, and to the approver, what the reviewer was shown.**
   Evidence: record 19 of AUDITD_AUSEARCH Strict, reviewed with content that `corpus.jsonl` does not hold, in both runs. Either the review sees re-cut records or the corpus is not what was reviewed; a person checking an objection against the corpus cannot tell.

10. **Stop spending a full round on further records after a pass under Lenient and Standard, or carry the passing stylesheet into it.**
    Evidence: AUDITD_AUSEARCH Standard and Lenient. Every further round began with an answer scoring 0 on completeness, although the prompt says every match that already translates a record must be kept. The model is not keeping them. Start the round from the passing stylesheet and the new records only, and fall back to the passing stylesheet if the round fails.

### What would move each grade

- **APACHE_ACCESS:** an outcome check and a limit on Unknowns would make all three drafts acceptable. `Resource` elements for status, method and user agent (A's 5.8) would be needed for good.
- **AUDITD:** joining the lines of one audit event. Nothing else matters until that is done.
- **AUDITD_AUSEARCH:** the Strict path already reaches acceptable. Keeping a passing draft when time runs out, and a review with one revision round under Standard and Lenient, would bring the other two presets to the same place.
