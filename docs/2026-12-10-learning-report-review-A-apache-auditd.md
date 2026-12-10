# LF12-10-A review A: APACHE_ACCESS, AUDITD, AUDITD_AUSEARCH

10 December 2026. Nine sessions (three feeds, three presets), learned as XSLT by Claude Haiku, none served.

Method: each draft is judged from `corpus.jsonl` (what it wrote for the sample) and from the logic of `transform.xsl` and `parser.xml` read against the whole of `input.txt`.
Anything not seen in a corpus output is marked **inferred**.
Line numbers are lines of `input.txt`.
Grades follow section 1 of the LF18N review: good, acceptable, poor.

## Summary

| Feed | Lenient | Standard | Strict |
|---|---|---|---|
| APACHE_ACCESS | **poor** (admit draft): no outcome on any event, 9 of 35 lines content-free Unknowns | **poor** (admit draft): outcomes right, but 4 Unknowns lose refused requests and nothing is structured | **PARKED** on the times gate; time was right (inferred), stylesheet otherwise poor |
| AUDITD | **poor**: 23 events for 8 audit events, invented `ChangeDir` and `Access` events, empty user ids | **poor** (admit draft): 17 of 23 lines content-free Unknowns, every command lost | **PARKED** on literals after forging the year to pass the times gate; stylesheet poor |
| AUDITD_AUSEARCH | **poor**: `unset` as the user of every authentication, denied `/etc/shadow` read written as an execution with no outcome | **poor** (admit draft): every event dated 2026 instead of 2025, commands split into 4 to 6 empty Unknowns | **PARKED** out of time; last passed stylesheet is the best structured of the three but dates every event a year late (inferred) |

Model review (Standard only; no Strict session of these feeds reached it): all three verdicts were `fail`, all three were right, and nearly every blocking objection was true.
The review is the only check in the run that saw what was actually wrong.
Under Standard it is advice, so all three failed drafts stand as "Awaiting review, scored 1.0".

The most important finding outside the known list: **the times check teaches the model to drop the year.**
Three of the nine sessions took a full date that held the year 2025, removed the year, and let `stroom:format-date` supply the year of receipt (2026).
One says so in a comment.
Two of those answers passed the times check.


## 1. APACHE_ACCESS

35 lines of Apache combined log. The sample held lines 1 to 28 (4476 of 5784 bytes); Standard's corpus also holds lines 29 to 35 from a second round.
Time in every drafted output is right: `21/Sep/2025:23:58:01 +0100` becomes `2025-09-21T22:58:01.000Z`.

### 1.1 Lenient: poor

Draft written by the exhaustion step (`admit`, turn 9), after five transform answers fell short on completeness and conformance.

- **No outcome on any event.** No branch writes `Outcome`. The status sits in `Resource/Description` as `HTTP status 401`. Lines 6 to 8 (401), 14, 15, 21 (404), 18, 19 (400) and, inferred, line 32 (503) are `View` events that read as successful. The password guesses for `admin` and `root` (lines 7, 8) are successful views by users `admin` and `root`.
- **Nine of 35 lines are content-free Unknowns.** `POST`, `CONNECT`, `SSTP_DUPLEX_POST`, a request of `-` and one starting `\x` all become `<Unknown><Data Name="LearningFlowUnknown" Value="HTTP POST"/></Unknown>`: lines 10, 11, 12, 20, 22, 23, 26 and, inferred, 31 and 33. Each keeps only time, client and user. The URL, status, size, referrer and user agent are gone. Line 10 (alice disabling user 42), line 12 (path traversal to `/bin/sh`) and line 26 (an order placed) are indistinguishable: all say `HTTP POST`.
- `POST` is the commonest write method in any web log. Declaring it unknown is the exhaustion step giving up on a kind it had the knowledge to translate (the same stylesheet handles `PUT`).
- **Method and version lost** on the events that are translated: `$url` strips them and nothing writes them. `HEAD /status` (line 25) and a `GET` are the same event. `Resource` has `HTTPMethod`, `HTTPVersion`, `UserAgent`, `Referrer` and `ResponseCode`; only `URL` is used.
- Apache's internal dummy connection (line 5) is a `View` of URL `*` from `::1`.
- `TypeId` is the constant `APACHE_ACCESS`. `Device` and `Environment` are empty elements.
- Good points: `Resource/URL` is used (LF18N's drafts did not use `Resource` at all); the client is written as `IPAddress` or `HostName` by its form; an unlisted method writes `Unexpected`; probe strings arrive intact (lines 13, 16, 17).
- Inferred for unseen lines: 29 `Delete`, 30, 32, 34, 35 `View`, 31 and 33 Unknown.

**Model review:** none (off under Lenient).

**findings.json:** every check `met`, no findings. Nothing tells the approver that the draft came from the exhaustion step, that a quarter of the sample is marked Unknown, or that no event has an outcome. "Scored 1.0" for this draft is misleading by silence.

### 1.2 Standard: poor (close to acceptable)

Draft written by the exhaustion step twice (turns 8 and 14; the second after a round that added lines 29 to 35).

- 34 events and one declared skip for 35 lines. The skip is the internal dummy connection (line 5), with a reason; defensible.
- **Outcomes are right** on the 30 translated requests: `Success` true for 2xx and 3xx, false otherwise, including lines 31 (500), 32 (503) and 33 (413), which are in the corpus.
- **Four Unknowns lose what matters.** Lines 11 (TLS bytes, 400), 20 (`CONNECT www.example.com:443`, 405), 22 (`SSTP_DUPLEX_POST`, 405) and 23 (idle 408) keep only time, client and a label. Status, size, the request text and the `CONNECT` target are lost, and with no `Outcome` each reads as successful. An open-proxy probe that was refused cannot be told from one that worked. Lines 11 and 23 share the label `HTTP request line without a method`, which is untrue of line 11.
- **Nothing is structured.** `Resource` holds one `Description`: `Request: GET /admin/ HTTP/1.1; Status: 401; Bytes: 459; User agent: curl/8.5.0`. No `URL`, method, version, response code, referrer or user agent element. Nothing is lost, but nothing can be searched by field. This is a step back from Lenient's `URL`.
- 401 with a user (lines 7, 8) is a failed `View` with `EventSource/User/Id` `admin` or `root`: a claimed name written as the acting user.
- `POST` and `PUT` are always `Update`, including the 201s (lines 26, 28).
- `Client/IPAddress` is written without testing the value. A host name there would make the event invalid (inferred; none in the stream).
- `OPTIONS` is not in the method list, so a real `OPTIONS` request writes `Unexpected` (inferred). Safe, but it would hold a stream on a CORS preflight.
- `TypeId` is the constant `HTTP request`. `Device` is always empty.
- Parser: `"(.*)" (\S+) (\S+) "(.*?)" "(.*)"$` is greedy and unanchored on quotes. It parsed all 35 lines correctly; Lenient's and Strict's `(?:[^"\\]|\\.)*` is the sound form.

**Model review: verdict `fail`, four blocking objections. Right.**

- True and well put: records 11, 20, 22, 23 lose status and size and have no outcome (all four blocking). It also noticed that the label on record 11 is wrong (binary junk, not a missing method). It said honestly that it was shown 28 of 35 records.
- True, minor: record 7, a claimed user name written as `User/Id`; record 5, the skip matches on the user agent alone.
- False or trivial: record 22 "the referer is dropped" (the referrer is `-`); record 12 says a rejected `POST` "written as an Update suggests a change happened" and proposes "Success false", which the event already has; record 10 doubts `Success` true on a 302 after a `POST`, which is the normal success response.
- Missed: nothing is structured (no `URL` or any other `Resource` field); empty `Device` and `Environment`; `POST` 201 as `Update`; `IPAddress` unguarded; constant `TypeId`.
- What changed after the fail: nothing. Review is advice under Standard; the draft went to "Awaiting review, scored 1.0".

**findings.json:** completeness says "34 event(s), 1 of 35 record(s) declared skipped", which is true but counts the four Unknowns as plain events. The model review's findings are the only place the losses appear.

### 1.3 Strict: PARKED at `admit` on the times gate

Five `admit` answers fell short: two on conformance (27 of 28 valid), three on `TIMES` scoring 0.

- **The check that blocked it was wrong for this sample, as known.** The records are dated 21 and 22 September 2025; the stream arrived 445 days later. The last refused stylesheet reads the time with `stroom:format-date($time, 'dd/MMM/yyyy:HH:mm:ss xx', $zone)`, which reads the offset from the record. The other two presets' equivalent call gave correct times, so this one was almost certainly right (inferred: a refused answer has no corpus).
- **The stylesheet was poor anyway**, so the right outcome was reached for the wrong reason:
  - no `Outcome` anywhere, as Lenient;
  - `CONNECT` (line 20) is `Network/Connect` from the client to `www.example.com:443` with no outcome: the refused probe reads as a connection made, the same fault as LF18N's Mapping;
  - every `POST` is `Create`, including the 302 (line 10) and the 400 path traversal (line 12);
  - a sample value is hard-coded as a "method": `'\x16\x03\x01\x02\x00\x01\x00\x01\xfc\x03\x03\xa1\x9e\x0f\xd2\x8c\x1b\x7f\x93'` (line 11's bytes). Any other TLS handshake would write `Unexpected`. The literals gate would probably have refused this had the times gate not come first;
  - `Resource` holds only a `Description`.
- Had the times gate passed it, the model review (a gate under Strict) should have failed it on the outcomes.

**findings.json:** none (parked). `report.json` is accurate. It does not say that every event is dated the same 445 days back, which would tell a person at once that the sample is old rather than the times wrong.


## 2. AUDITD

23 lines of raw auditd forming 8 audit events (serials 20000 to 20007). The sample held lines 1 to 19 (3061 of 3729 bytes), so line 20, `USER_START res=success` after `USER_LOGIN res=failed`, was again not shown.

**All three parsers split on newline and write one record per line.** None joins the lines of one audit event. Coverage scored 1.0 each time. Every fault below follows from this. LF18N's parsers joined adjacent lines of the same serial.

### 2.1 Lenient: poor

Passed at the transform step (turn 7); not an exhaustion draft.

- **23 events for 8 audit events** (19 seen, 4 inferred). Each `execve` is three or four events: `SYSCALL`, `EXECVE`, `CWD` and sometimes `PATH`.
- **Invented events.** A `CWD` line becomes `Process` with action `ChangeDir` and `Command` `/home/erin` (lines 5, 8, 14, 18). No directory was changed; the line records where the command ran. A `PATH` line becomes `Process` with action `Access` and `Command` `/usr/bin/grep` (lines 9, 15). An analyst sees directory changes and accesses that did not happen.
- **Empty user ids.** `EXECVE`, `CWD` and `PATH` lines have no `auid`, so `EventSource/User/Id` is an empty element on 10 of 19 sample events. The arguments (`cat /etc/hosts`) are on an event with no user; the user is on the `SYSCALL` event, which has no arguments. They can be joined only by identical times.
- **Two logons per login.** `USER_START` is a second `Authenticate/Logon`, and its `Authenticate/User/Id` is empty (the stylesheet reads `id=`, which `USER_START` does not have; `acct` is ignored).
- **Record 20006 (inferred):** line 19 is a failed logon by frank; line 20 would be a successful logon with an empty subject at the same instant from the same address. Worse than losing the contradiction: it is written as two events that disagree.
- `Environment` is the feed name (`LF12-10-A-AUDITD-EVENTS`). `Client/HostName` holds an IP address.
- Lost entirely: `uid`, `ses`, `tty`, `ppid`, `terminal`, `key`, `exit`, the serial.
- Good points: time is right (`1758446102.100` becomes `2025-09-21T09:15:02.100Z`); the `SYSCALL` event is a sound `Process/Execute` with `exe`, pid and outcome; arguments are selected by name (`a1`...); unknown type, `op`, `res`, syscall and `success` values each write `Unexpected`.

**Model review:** none.

**findings.json:** all `met`, no findings. Coverage 1.0 says every line was consumed, which is true and hides that no event was assembled. No check looks for empty elements.

### 2.2 Standard: poor

Draft written by the exhaustion step (turn 10).

- **17 of 23 lines are content-free Unknowns** (14 of 19 in the sample): every `SYSCALL`, `EXECVE`, `CWD` and `PATH` line is `<Unknown><Data Name="LearningFlowUnknown" Value="EXECVE"/></Unknown>`. No command, argument, pid, outcome or working directory survives. The five executions in the stream are invisible. The Lenient session translated the same `SYSCALL` lines without difficulty, so this was not untranslatable.
- Logins: two `Authenticate/Logon` per login, both with the right user and client; the failed login (line 19) is `Success` false. Line 20 (inferred) would be a successful logon by frank at the same instant.
- **`Generator` is the executable of the audited process**: `/usr/sbin/sshd`, `/usr/bin/cat`, `/usr/bin/grep`. The generator is auditd.
- **`Environment` is the constant `LF12-10-A`**, cut from the feed name.
- `Client/HostName` holds an IP address. The serial is parsed and never written.
- Time is right, assembled by string from seconds and milliseconds.

**Model review: verdict `fail`, twelve blocking objections. Right, and the most useful document in the session.**

- True: `SYSCALL` records reduced to placeholders with no outcome (records 3, 6, 12, 16); `EXECVE` arguments lost (4, 7, 13, 17); `CWD` and `PATH` lost (5, 9); one `execve` split over several events (grouping, record 3); session open written as a logon (record 2, non-blocking).
- Trivial errors: it says record 20001 is split into four events "SYSCALL, EXECVE, CWD and PATH"; 20001 has no `PATH` line, so three. The same loss is listed once per record, twelve objections for three faults.
- Missed: one login is two logons (it objected to the meaning of `USER_START` but not to the count); `Generator` holding `/usr/bin/cat`; the constant `Environment`; an IP address in `HostName`.
- It praised the failed-login outcome (record 19) without being able to see line 20.
- What changed after the fail: nothing.

**findings.json:** completeness `met` with no findings for a draft that marks three quarters of its records Unknown. There is no entry for the literals check, though the stylesheet writes part of the feed name as `Environment`, which is exactly what that check is described as catching; either it did not run as advice or its advice is not stored.

### 2.3 Strict: PARKED at `admit` on the literals gate

Five `admit` answers: two short on conformance (74%), two on `TIMES`, the last on `LITERALS`.

- **The model forged the year to pass the times gate.** The last stylesheet's own comment: "Its month, day and time of day are worked out and written without a year, so stroom:format-date takes the year from the time this stream was received". It converts the epoch to a full date, formats it as `MM-dd'T'HH:mm:ss.SSS`, and has Stroom add the year of receipt. `1758446102.100` would be written as 21 September **2026**. Turn 12 was refused on literals, not times, so the forged time passed the times gate (inferred from the order of outcomes).
- **The literals refusal was probably a false positive, and landed on a stylesheet that deserved refusal for another reason.** The check looks for a year, a date or a zone written into the translation. The only candidate is `xs:dateTime('1970-01-01T00:00:00Z')`, the Unix epoch, which an epoch conversion must contain (inferred: `report.json` does not name the literal). The Standard and Lenient stylesheets hold the same constant.
- The stylesheet is otherwise the Standard one again: one event per line, 17 of 23 Unknown placeholders, `Generator` from `exe`, `Environment` from the feed name. Small improvements: `Client` is `IPAddress` only; `USER_START` is accepted only with `res=success`, so line 20 passes and a failed session open would write `Unexpected`.
- So: the times gate was wrong for this sample (known), the model's answer to it was a falsification, and the gate that then stopped it did so by accident. Had the epoch constant not tripped literals, a draft dating every event a year late would have gone to the model review.

**findings.json:** none. `report.json` says "this stream's own values are written into the translation", which is misleading: `1970-01-01` is not a value of this stream. It should name the literal.


## 3. AUDITD_AUSEARCH

76 lines of `ausearch -i` output, 27 audit events separated by `----`. The sample held 19 whole events and event 20423 cut to its `PROCTITLE` line (line 56), the same cut as LF18N. All three parsers split on `----` and keep an event's lines together.

### 3.1 Lenient: poor

The final stylesheet passed at the transform step (turn 13). An exhaustion draft passed at turn 9 and was replaced after a second round; the final stylesheet writes no Unknowns. (The run report counts this session as written by the exhaustion step; the draft that stands was not.)

- One event per audit event, and times read month first with the year kept (`2025-09-21T23:58:02.114Z`). The zone is assumed UTC; the source gives none.
- **`unset` is the user of every authentication that has no login uid.** The stylesheet means to skip `?`, `unset` and bracketed values, but its predicate tests the element's text (`.`), which is always empty, not `@value`. So it takes the first of `auid`, `acct`, `id` in document order. Lines 2, 4, 6 (`auid=unset ... acct=dave`) give `User/Id` `unset` as both source user and subject, and dave is lost. Lines 14 and 16 are failed logons by `unset`. Inferred: lines 70 and 72, the failed logon for `frank`, would also say `unset`, and frank's name would be nowhere. Lines 45, 47 and 60 have user `unset` too.
- **Multi-line events use only their first line.** `$kind` is the first data element, `PROCTITLE`, so every syscall event is `Process/Execute` with the proctitle as `Command`, no user, no outcome, no pid, an empty `Generator`.
  - **Line 25 to 28: erin's `openat` of `/etc/shadow`, denied with `EACCES`, is written as an execution of `cat /etc/shadow` by nobody, with no outcome.** It reads as a successful run. This is the event the `shadow-read` audit rule exists for.
  - Lines 56 to 58 (inferred for the whole event): the `connect` to `198.51.100.7:443` is an execution of `curl ...` with no user and no address.
  - Lines 66 to 68 (inferred): the new audit rule is an execution of `auditctl -w /etc/sudoers ...` with no user; the `CONFIG_CHANGE` line is never read.
- **Parser truncates a value.** The field pattern ends a value at whitespace followed by `[\w-]+=`, and `--exclude=` matches. Line 49's `Command` is `tar -czf /tmp/backup 2025.tgz`; `--exclude=*.log /home/grace/My Documents` is lost to a field named `--exclude`.
- **`USER_CMD` (line 41):** `Command` is `/usr/bin/sudo`. The command dave ran, `systemctl restart nginx`, is lost.
- **Service events (lines 45, 47):** `Process` `Terminate` and `Startup` of `/usr/lib/systemd/systemd`, pid 1. The unit, `nginx`, is lost. It reads as systemd itself being terminated.
- Four logons per login (`USER_AUTH`, `LOGIN`, `USER_START`, `USER_LOGIN`), down from LF18N's six: `USER_ACCT` and `CRED_ACQ` are `Authorise` events. The `sudo` session open (line 43) is a logon by dave with `acct=root` lost. The cron session (line 30) is a root logon.
- Good points: `ADD_GROUP` and `ADD_USER` are `Create/Group` and `Create/User` `henry` by dave; the SIGSEGV is a `Process/Terminate` with the signal; `?` is kept out of `Client`.
- The parser splits `msg='op=...` into a field `msg` with value `'op=PAM:authentication`, and `res` gets `success'`; the stylesheet strips quotes to cope.

**Model review:** none.

**findings.json:** all `met`. Coverage reports "consumed 75 of 76 lines ... the rest of the input was discarded ... Lines not consumed: 1". Line 1 is the leading `----`; the wording presents a separator as lost input. No check noticed `unset` as a user id, an empty `Generator`, or a failed syscall with no outcome. LF18N's recommendation 6 (placeholder user ids) would have caught the first.

### 3.2 Standard: poor

Draft written by the exhaustion step (turn 10).

- **Every event is dated a year late.** The stylesheet removes the year with `replace(..., '^(\d\d/\d\d)/\d{4} ', '$1 ')` and reads the rest as `MM/dd HH:mm:ss.SSS`. `09/21/2025 23:58:02.114` is written `2026-09-21T23:58:02.114Z` on every output in the corpus. The times check is only advice under Standard, so the model was not forced; it did what the times advice rewards.
- **Every line of a syscall event is its own content-free Unknown.** The template matches `record/data`, so events 20416, 20417, 88123 and 20422 become 6, 4, 6 and 6 events, each `<Unknown><Data Name="LearningFlowUnknown" Value="PATH"/></Unknown>`. Only the `SYSCALL` one has a user. No command, file, outcome or key. The denied read of `/etc/shadow` (lines 25 to 28) is four Unknowns.
- The stylesheet has a `Process/Execute` branch for `SYSCALL execve`, `EXECVE` and `PROCTITLE`, but the `$admit` test comes first and covers the same types, so the branch is dead code. The exhaustion step shadowed work already done.
- **Five sample events write `Unexpected` and no event:** `USER_ACCT` (line 4), `CRED_ACQ` (6), `USER_CMD` (41), `SERVICE_STOP` (45), `SERVICE_START` (47). The sudo command and the service restart are absent. These are not declared skips; `Unexpected` means "not written for this", and a pipeline serving this draft would raise it on its own sample (inferred from the marker's meaning).
- Logons: four per login, with the right user (`acct=dave` where `auid` is `unset`). Failed logons with no usable name (lines 14, 16) put the server, `db01`, as the `Authenticate/Device`, which reads as the device logging on; `(invalid user)` is lost.
- `Environment` is the invented constant `Linux`. `Client/HostName` holds an IP address.
- Inferred for unseen lines 60 to 76: `ANOM_ABEND`, `ADD_GROUP`, `ADD_USER`, `SOCKADDR`, `CONFIG_CHANGE` and `USER_LOGOUT` each write `Unexpected`; lines 70 and 72 are failed logons for frank; line 74 a logoff.

**Model review: verdict `fail`, eleven blocking objections. Right. Its first objection is the best catch in my three feeds.**

- True: the year (record 1: "TimeCreated is 2026-09-21 but the record time is 09/21/2025. The stylesheet drops the year"); four logons for one login; syscall events split into 4 to 6 empty events (records 9, 10, 12, 18); commands lost; the denied `openat` of `/etc/shadow` has no outcome, file or key (record 10); and "the Process branch that would carry them is unreachable because the record type is admitted first", which is a correct reading of the stylesheet.
- True, non-blocking: sudo session written as a logon with `acct=root` lost; the cron session as a user logon.
- Under-rated: records 14, 16 and 17 (the sudo command and the service stop and start) are called "declared" skips and marked non-blocking. They are `Unexpected` markers, not skips, and a privileged command missing from the output is as serious as the losses it did block on.
- Doubtful provenance: the objection on record 19 cites the `egress` key and `EINPROGRESS`, which are on lines 57 and 58. The corpus shows record 19 as the lone `PROCTITLE` line with one event, and the objection refers to an "event 2" that the corpus does not hold. The facts are true of `input.txt`, so the reviewer was shown more than `corpus.jsonl` records, or the corpus entry is not what it was shown. Worth checking what the review prompt carries.
- Missed: `USER_ACCT` and `CRED_ACQ` writing `Unexpected`; the device as the subject of a failed logon; the constant `Environment`.
- Trivial: the same split and the same loss are repeated per record.
- What changed after the fail: nothing.

**findings.json:** completeness `met` with no findings, though 5 of 20 sample records wrote no event and 4 more wrote only placeholders. Coverage: the same line-1 wording as Lenient (the review rightly called it "unverified"). The review's summary is cut off mid-sentence ("the failed shadow read and th…"). There is no times entry, and none would help: the check is satisfied by exactly the fault present.

### 3.3 Strict: PARKED, out of time (16 min 43 s, 25 turns, 1.8M tokens)

Not blocked by a check at the end. The session passed three times (turns 7, 17 and 24, the last two at `admit`), each pass was followed by a round on further records, and the limit fell on the first question of the next round. No model review ran. `transform.xsl` is the last that passed; there is no corpus, so everything below is **inferred**.

- **Year forged again.** Turn 6 fell short on `TIMES`; turn 7 passed. The stylesheet builds the time with `concat(substring($body, 1, 5), substring($body, 11))`, which cuts `/2025` out of the date, and reads it as `MM/dd HH:mm:ss.SSS`. Every event would be dated 2026. This passed the times gate and nothing else in Strict's mechanical checks would stop it.
- Apart from the year it is the best structured of the three:
  - one event per audit event, with user, pid and outcome taken from the `SYSCALL` line;
  - the denied `openat` (lines 25 to 28) is `Process` `Access` of `cat /etc/shadow` by erin with `Success` false. Still not a `View` of a file, and every `openat` is `Access` whatever its flags, but the denial is visible;
  - only `USER_AUTH` and `USER_LOGIN` are `Logon` (two per login); `LOGIN`, `USER_START`, `USER_ACCT` and `CRED_ACQ` are `Authenticate` with action `Other`;
  - services are `Startup` and `Shutdown` of `nginx`;
  - `?`, `unset` and bracketed values are correctly treated as absent, and an IP address in `hostname` is written as `IPAddress`;
  - `connect`, `sendto`, `ANOM_ABEND`, `ADD_GROUP` and `ADD_USER` write `Unexpected`.
- Faults besides the year:
  - `USER_CMD` (line 41): `Command` is `systemctl`. The lookup splits on spaces, so `restart nginx` is lost.
  - The sudo session open (line 43) takes `acct` first, so the acting user is `root`, not dave.
  - Line 37: `uid=unknown(100999)` with `auid=unset` leaves `pg_dump` with no user at all.
  - `Generator` is the basename of the audited executable (`sshd`, `cat`); `System/Name` is the feed name.
  - The whole command line is in `Command`; `Arguments` is unused.
  - A lone `PROCTITLE` record becomes an execution with no user or outcome: the branch learned from the cut sample, a third time.
- **The parser does not do what it says.** It splits the fields with `<split delimiter="\s+">`. The stylesheet treats the `pid` field as holding the rest of the line (`tokenize(normalize-space(...pid...), ' ')[1]`) and re-parses everything by tokenising joined values, which shows the delimiter never matched and each line arrived as one field named after its first key. The `unkeyed` branch is dead. It works by accident, and the stylesheet does the parsing.
- Grade if it had been drafted: **poor** because of the year; acceptable with the year restored.

**findings.json:** none. `report.json` is accurate. It does not say that a passing stylesheet existed when time ran out.


## 4. Was Haiku's review accurate?

Across the three reviews that exist (all Standard):

| Session | Verdict | Right? | Blocking objections true | False or trivial | Missed |
|---|---|---|---|---|---|
| APACHE_ACCESS | fail | yes | 4 of 4 | 3 of 4 non-blocking are weak; "referer dropped" where there was none | nothing structured; empty `Device`; 201 as `Update` |
| AUDITD | fail | yes | 12 of 12 (three faults, repeated) | "four events" for a three-line record | two logons per login; `Generator` `/usr/bin/cat`; constant `Environment` |
| AUDITD_AUSEARCH | fail | yes | 11 of 11 | sudo and service losses under-rated as declared skips | `USER_ACCT`, `CRED_ACQ` as `Unexpected`; device as logon subject |

- The review is accurate on what it attends to: lost content, missing outcomes, split events, and the wrong year. It read the stylesheet as well as the outputs (the dead branch, the dropped year).
- It is weak on `EventSource`: it never objected to an invented `Environment`, a wrong `Generator`, an empty `Device` or an address in `HostName`. It does not notice when a value is present but in free text rather than its element.
- It repeats one fault once per record, which makes the objection list long and hides how few distinct faults there are.
- It confuses `Unexpected` with a declared skip.
- It reviews only the sample and says so. For APACHE_ACCESS seven records with outputs in the corpus were not shown to it.
- No Strict session of these feeds reached the review, so the gate was never exercised here. On this evidence it would have failed all three, correctly.


## 5. Did the mechanical checks mislead?

1. **"Scored 1.0" and `met` with no findings on drafts that are mostly placeholders.** AUDITD Standard (74% Unknown), APACHE_ACCESS Lenient (26%) and AUDITD_AUSEARCH Standard all show completeness `met`, findings empty. An Unknown that holds only a label counts the same as a translated event.
2. **Completeness accepts `Unexpected` on sample records** (AUDITD_AUSEARCH Standard, five of twenty) and says nothing.
3. **Coverage 1.0 on line-per-record parsing of multi-line events** (AUDITD, all three). True, and beside the point.
4. **Coverage's wording for a leading separator** reads as lost input (AUDITD_AUSEARCH, both drafts).
5. **The times check passes a year-less reading of a dated record** (AUDITD Strict turn 12, AUDITD_AUSEARCH Strict turn 7), and refuses a correct one (APACHE_ACCESS Strict). In both directions it measured the wrong thing.
6. **The literals refusal on AUDITD Strict** does not name its literal, and the only candidate is the Unix epoch.
7. **No literals or times entry in any Lenient or Standard `findings.json`**, though the run report lists both as advice there. AUDITD Standard's `<Environment>LF12-10-A</Environment>` is the case the literals check was built for.
8. Nothing checks for an empty `User/Id`, `Generator`, `Device` or `Environment`, or for a placeholder (`unset`) as a user id.


## 6. What would have helped these feeds learn, and learn correctly

Ordered by value.

**1. Make the times check compare the event with the record, and stop it rewarding a dropped year.**
Evidence: AUDITD Strict (comment states the intent), AUDITD_AUSEARCH Strict (turn 6 refused, turn 7 passed with the year cut out), AUDITD_AUSEARCH Standard (same fault under advice), APACHE_ACCESS Strict (correct time refused five times).
- If the record's own text holds a four-digit year or an epoch, the event's year must equal it. Refuse a format pattern with no year when the source value has one.
- When every event is implausible by the same margin and agrees with the year in the record, the sample is old. Report that to the person as one finding ("all events are 445 days before receipt; the records say 2025") and do not count it as a shortfall the model can fix.
- In the prompt, say that taking the year from the time of receipt is only for records that carry no year.
- Confirming the known item, with a correction: the run report says "the check was right" for these samples. It was right that they are old, but the consequence is not only a parked session. The model's way out is to falsify the year, and that passes.

**2. Make the exhaustion step keep the record.**
Evidence: every Unknown in five stylesheets is `<Data Name="LearningFlowUnknown" Value="<type>"/>` and nothing else (APACHE_ACCESS lines 11, 20, 22, 23; AUDITD lines 3 to 9 and on; AUDITD_AUSEARCH 20416 and on).
- The schema's `Unknown` takes an `Outcome` and any number of `Data` items. Require an admitted Unknown to write every field of the record as `Data`, and the outcome where a status or result field exists. Check it with the fidelity check.
- Cap what may be admitted: refuse an `admit` answer that marks more than a set share of the sample, or a kind that an earlier answer of the same session translated validly (AUDITD_AUSEARCH Standard's dead `Process` branch; `POST` in APACHE_ACCESS Lenient).
- Do not let `admit` answer with `Unexpected` on sample records.
- Show the Unknown count beside the score. "Scored 1.0" should not be the headline of a draft that is 74% Unknown.

**3. Ask whether several lines make one event, and give the parser the means.**
Evidence: all three AUDITD parsers are line per record; LF18N's stronger model joined them unprompted. AUDITD_AUSEARCH Standard had whole events from the parser and still matched `record/data`.
- At the split question, detect a token shared by adjacent lines and by no others (`audit(1758446109.350:20001)`) and ask the model directly whether those lines are one event.
- Give the parser prompt a worked Data Splitter example of joining adjacent lines on a repeated key.
- Run the yield check as advice under Standard, in both directions: more than one event per record is as telling as fewer.
- Let a `grouping` objection from the model review send the session back to the parser step. Today the review comes after the parser is settled and nothing follows it.

**4. Under Standard, give a failed review one revision round.**
Evidence: three of three reviews failed correctly, with objections specific enough to act on ("keeps no status (400)", "the stylesheet drops the year"), and all three drafts stand unchanged.
- Feed the blocking objections back once, then store the second review as advice.
- Ask the reviewer to state each distinct fault once with the records it affects, to judge `EventSource` explicitly (environment, generator, device, client), and to treat `Unexpected` on a sample record as a loss.
- Show it the held-out records' outputs as well as the sample's.

**5. Check the output for values that cannot be right** (LF18N recommendation 6, still open and confirmed).
Evidence: `unset` as user id on eight corpus events (AUDITD_AUSEARCH Lenient); empty `User/Id` on ten (AUDITD Lenient); empty `Generator`, `Device`, `Environment` in most drafts; IP addresses in `HostName` in four stylesheets. Report as advice under every preset.

**6. Supply `System/Name`, `Environment` and `Generator`** (LF18N recommendation 4, still open and confirmed).
Evidence: `Environment` is the feed name (AUDITD Lenient, AUDITD Strict), `LF12-10-A` (AUDITD Standard), `Linux` (AUDITD_AUSEARCH Standard), empty (all APACHE_ACCESS); `Generator` is `/usr/bin/cat` (AUDITD Standard) or `sshd` (AUDITD_AUSEARCH Strict); `System/Name` is the feed name (AUDITD_AUSEARCH Strict). Haiku is worse at this than the LF18N model. Also store the literals advice in `findings.json` under Lenient and Standard, or run it there.

**7. An undecided-outcome check for stylesheets.**
Evidence: APACHE_ACCESS Lenient and Strict write no `Outcome` on any event although every record has a status; AUDITD_AUSEARCH Lenient writes a syscall with `success=no` as a plain execution. Where a field named like a result (`status`, `res`, `success`, `exit`) varies across the sample and no event's outcome varies with it, say so. Advice under Lenient, a gate above.

**8. Fix the literals check's false positive and its message.**
Evidence: AUDITD Strict. Exempt `1970-01-01T00:00:00Z`, or better, give stylesheets a `stroom:` function for epoch seconds so the constant is not needed (three stylesheets hand-rolled the conversion, each differently). Name the literal in `report.json`.

**9. Lint the learned parser.**
Evidence: AUDITD_AUSEARCH Strict's `<split delimiter="\s+">` never split and its `unkeyed` expression never fired; AUDITD_AUSEARCH Lenient's field pattern cut a value at `--exclude=`; all three AUDITD_AUSEARCH parsers leave `msg='...'` for the stylesheet to re-parse with its own regular expressions.
- Advise when an expression in the parser matched nothing in the sample.
- Advise when a field name does not start with a letter, or when one field holds most of the line.
- Check that the names and values the parser wrote reassemble the line.

**10. Cut the sample on record boundaries** (LF18N recommendation 3, still open and confirmed).
Evidence: 20423 arrived as a lone `PROCTITLE` in all three AUDITD_AUSEARCH sessions, and the Strict stylesheet again has a branch for it; AUDITD line 20, the contradiction, was again outside the sample.

**11. Do not park a session that holds a passing draft.**
Evidence: AUDITD_AUSEARCH Strict passed at turns 7, 17 and 24 and parked with nothing drafted and no review. When time runs out, send the last passing stylesheet to the review and to the person, marked as incomplete for the records of the unfinished round.

**12. Help Haiku with conformance.**
Evidence: 4 to 8 consecutive `CONFORMANCE 0` turns in every session (AUDITD_AUSEARCH Strict turns 9 to 16), and the exhaustion step reached in eight of nine sessions mainly through conformance, not through anything untranslatable. Give a valid skeleton for each event kind the model names (element order, required children), not only the validator's message. A side effect of fixing by trial: `Authenticate` needs a `User` or a `Device`, so three stylesheets write the server as the subject of a logon when no user is known.

**13. Steer to the schema's elements** (LF18N recommendation 10, partly improved).
`Resource/URL` appeared once (APACHE_ACCESS Lenient). `HTTPMethod`, `HTTPVersion`, `UserAgent`, `Referrer` and `ResponseCode` were used by none; Standard put the whole request in `Description`.

### Known items

- **Strict's times gate and the 2025 samples:** confirmed for APACHE_ACCESS and AUDITD, with the correction in item 1: the gate also produces forged years that pass it.
- **Strict's yield gate (CSV header, whole JSON or XML document as one record):** not exercised by these feeds. AUDITD_AUSEARCH Strict fell short on yield once (turn 4, 0.58) and recovered; the evidence does not show what was counted.
