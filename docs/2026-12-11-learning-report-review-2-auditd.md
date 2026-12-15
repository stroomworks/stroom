# LF12-11 review 2: AUDITD and AUDITD_AUSEARCH across runs A, B and C

11 December 2026

Eighteen sessions were reviewed: two feeds, three presets, three runs.
Fifteen drafted and three parked.
No draft was served, so each is judged from `corpus.jsonl` and from the logic of `transform.xsl` and `parser.xml` against the whole of `input.txt`.
Where a statement concerns a line the corpus does not hold, it is marked **inferred**.
Line numbers are lines of `input.txt`.
Grades follow section 1 of `2026-12-08-learning-flow-transformation-quality.md`.

## Summary

| Feed, run | Lenient | Standard | Strict |
|---|---|---|---|
| AUDITD, A | **poor**, admit draft, score 1.0; 23 events for 8 audit events, invented `ChangeDir` and `Access` | **poor**, transform draft after a failed review, score 1.0; same split, `Generator` is the audited program | **parked** at admit; two valid answers refused by the literals gate for the epoch origin |
| AUDITD, B | **poor**, admit draft, score 0.85; 17 of 23 lines are empty Unknowns | **poor (upper edge)**, transform draft after a failed review, score 1.0; same split but every field kept, a date error logged on every record | **poor**, keepBest fallback (round 2 of 4), score 1.0; same split, empty `Command` and `ProcessId` |
| AUDITD, C | **poor**, admit draft, score 0.85; near copy of B | **poor**, transform draft after a failed review, score 1.0; a join by serial that can never run | **parked** at admit; five schema-invalid answers, none usable |
| AUDITD_AUSEARCH, A | **poor**, transform draft, score 1.0; up to six events per audit event, arguments lost | **poor**, keepBest fallback (round 1 admit draft), score 0.80; no outcome on any event, 29 Unknowns | **parked** at admit; a sound design refused for one schema mistake, two elements from valid |
| AUDITD_AUSEARCH, B | **poor**, transform draft, score 1.0; six `Execute` events per execution, denied read invisible | **acceptable**, admit draft with no Unknowns, score 1.0; one event per audit event, right users and outcomes | **acceptable**, transform draft passed by the review, score 1.0; one event per audit event, logout would be a logon (inferred) |
| AUDITD_AUSEARCH, C | **poor**, transform draft, score 1.0; `root` invented on failed logons, two events per execution | **poor**, keepBest fallback (round 2 admit draft), score 0.985; no outcome on any event, sudo command lost | **poor (upper edge)**, keepBest fallback (round 3 admit draft), score 0.97; right users and outcomes, but the file, the destination and the new account are lost |

Scores are rounded to two or three places; 0.9999 is shown as 1.0.

The five findings that matter most:

1. **AUDITD is poor in all seven drafts, for a reason the transform step cannot fix.** All nine parsers split on newline, and every pipeline carries a `SplitFilter` with `splitCount` 1, so the stylesheet receives one line at a time. Four drafts (B Standard, C Standard, B Strict, and the refused A Strict) wrote code to join lines by serial; none of it can ever find a sibling record. The reviewer now blocks on the split, correctly, and the model answers with code that cannot work.
2. **The new stop rule is not what parked these sessions.** It fired in only one of the three parks (A AUDITD Strict, at the transform step), and that session then spent all five admit answers. That park was decided by the literals gate, which twice refused a schema-valid answer for holding `1970-01-01T00:00:00Z`, the Unix epoch origin. The rule's real cost is elsewhere: in C AUDITD_AUSEARCH Standard and Strict it ended the transform step after three zeros and the admit step then wrote `ADD_USER`, `ADD_GROUP` and `ANOM_ABEND` as placeholders, the very records the round was started to translate. In run B the third transform answer passed and they were translated properly.
3. **keepBest saves the session but not the approver.** Four of my drafts are fallbacks. All four carry a review that failed them, and three of the four are poor in ways the review states plainly (no `Success` false on failed logons in two of them). None is worth approving as it stands. In A AUDITD_AUSEARCH Standard the fallback chose the round 1 candidate, which the review had failed with eight blocking objections, over the round 2 revision.
4. **Quality spreads widely within a preset, and the score does not follow it.** AUDITD_AUSEARCH Standard gave poor, acceptable, poor; Strict gave parked, acceptable, poor. Five drafts scored 0.9999 or more on this feed: three are poor and two acceptable. The 0.97 fallback (C Strict) is better than the 0.985 fallback (C Standard) and than every 0.9999 Lenient draft.
5. **The Gaps check reports real things but misses the one it was built for.** It rightly reports Unknown placeholders and an empty `Environment`. It did not report the two drafts that write failed logons with no outcome (A and C AUDITD_AUSEARCH Standard), because the parser leaves a stray quote on the value (`failed'`) and because `no` is not in its list of failure words. Its list of lost fields is ordered by frequency and cut at eight, so `arch` and `a3` are shown and `res`, `exit` and the file name are in "N more".

The rest of this document gives the detail: sections 1 and 2 by feed, section 3 on the stop rule, section 4 on spread and comparison with LF12-10-B, section 5 on what the approver reads, section 6 on recurring faults and fixes.


## 1. AUDITD

23 lines of raw auditd forming 8 audit events (serials 20000 to 20007).
The sample held lines 1 to 19 (3,061 of 3,729 bytes), so line 20 (`USER_START res=success` straight after `USER_LOGIN res=failed` for frank) and the last execution (lines 21 to 23) were not shown.

Three things are true of every AUDITD session in all three runs.

- **One record per line.** All nine parsers are `<split delimiter="\n">`. Eight audit events become 23 records, and every draft writes 23 events (19 seen, 4 inferred).
- **The pipeline splits again.** Every `pipeline-structure.json` has a `SplitFilter` with `splitDepth` 1 and `splitCount` 1 between parser and stylesheet. The stylesheet therefore sees a document holding one record. Any expression such as `/records/record[...serial = $serial]` or `../record[...]` finds only the record itself.
- **The time is right.** `1789982102.100` is `2026-09-21T09:15:02.100Z` in every draft, and I checked the first, the failed logon (`1789982145.600`, `09:15:45.600Z`) and the last against the epoch values. The fault of LF12-10-B, passing the Unix time through the feed's zone, is now in one draft of seven (C Lenient) instead of three of three.

Line 20 is treated the same way by every draft (**inferred**): a second `Authenticate/Logon` for frank, `Success` true, at the same instant as his failed logon on line 19.

### 1.1 Run A

**Lenient: poor. Admit draft (turn 9), score 1.0, 355 thousand tokens.**

- 23 events for 8 audit events. The `SYSCALL` line is a `Process/Execute` with the executable, pid and user but no outcome. The `EXECVE` line is a second `Execute` with the command and arguments and no user. Five executions are ten `Execute` events, and the user and the arguments are never on the same event.
- **Invented events.** Each `CWD` line is `Process` with action `ChangeDir` and the directory as `Command` (lines 5, 8, 14, 18, and 23 inferred). Each `PATH` line is action `Access` with the program path as `Command` (lines 9, 15). Nobody changed directory and nothing was accessed.
- Logons are right as far as they go: right user, client and outcome, line 19 `Success` false. Two logons per login (`USER_LOGIN` and `USER_START`).
- `Environment` is the constant `LF12-11-A`. `Client/HostName` holds an IP address. The serial, `ses`, `tty`, `ppid`, `key` and `exit` are lost.
- Good points: the time is formed with a fixed `UTC`, so the zone fault is absent; `Generator` is `auditd`; unknown types, operations and syscalls write `Unexpected`.

What the approver reads: "Awaiting review, scored 1.0". Every gate is met and Gaps is `met`.
That is misleading by omission: nothing says that 8 things became 23, or that seven of the events describe things that did not happen.
Gaps lists eight lost fields; `serial` is the useful one. "The field a0 appears in no event (10 of 23)" is half false: the five `EXECVE` values of `a0` are the `Command`; only the five hexadecimal `a0` values of `SYSCALL` lines are absent. The check merges fields of the same name from different line types.
The literals advice says the stylesheet "writes the date 1970-01-01T00:00:00Z into its output, so every event it makes carries that date". That is false; it is the epoch origin and every event carries a 2026 time.

**Standard: poor. Transform draft (turn 19), the edit made after the first review; score 1.0, 1.15 million tokens.**

The first candidate was an admit draft (turn 12), failed by the review; after a further admit round the draft is the revision made at the transform step, and the review failed it again.

- The same 23 events and the same invented `ChangeDir` and `Access` events as Lenient. `SYSCALL` events now carry `Success`.
- **`Generator` is the audited program**: `/usr/sbin/sshd` on logons, `/usr/bin/cat` on `SYSCALL` lines, `cat` on `EXECVE` lines.
- `Environment` is `stroom:feed-name()`, which wrote nothing: empty in all 23 events. `Client` is written even where there is none to write.
- The time is built directly with a `Z`; no zone fault.
- The stylesheet carries the comment "the parser delivers records one at a time, so no record may depend on a sibling record being present". The model understood the constraint and gave up the join. That is the honest answer to an objection it could not satisfy.

Model review: two verdicts of fail, both right.
The first (on the admit draft) blocked on line 19 written with no `Success` and on each of the four executions being split; the revision fixed the outcome.
The second blocks on the same four splits ("the earlier objection is not answered: the stylesheet still translates each record alone") and on the `EXECVE`, `CWD` and `PATH` events having no user.
All true. Both reviews also say, correctly, that the 1970 finding "is not borne out".
Missed: the invented `ChangeDir` and `Access` actions, `Generator` as `sshd` or `cat`, and line 20, which the reviewer was not shown.
The four grouping objections are one fault stated four times.

The decision line says only "Awaiting review, scored 1.0". Under Standard the review is advice, and the line does not mention that it failed with five blocking objections. An approver who reads only the line has no warning.

**Strict: parked at the admit step. 10 turns, 536 thousand tokens.**

Transform answers 1 to 3 all scored conformance 0 and the new rule ended the step.
The admit step then used all five answers: conformance 0.42, conformance 0, literals 0, conformance 0, literals 0.
The two literals refusals (turns 8 and 10) are answers that had passed schema conformance; they were refused for holding `xs:dateTime('1970-01-01T00:00:00Z')`.
So the park was decided by a false positive of the literals gate, not by the stop rule. See section 3.

The last refused stylesheet is not good, though for other reasons than the one it was refused for.
It writes `Outcome/Description` `res=failed` with no `Success` element, so frank's failed logon would not be found by a search on failures; it takes the logon's user from `id`, which `USER_START` lines do not have (empty `User/Id`, inferred); it writes `PATH` lines as `View` events; and it too relies on a lookup by serial (`local:sys`) that the pipeline cannot satisfy, so `Generator`, `Command` and `ProcessId` would be empty on every `EXECVE` and `CWD` event.
Grade had it drafted: poor.

### 1.2 Run B

**Lenient: poor. Admit draft (turn 10), score 0.85, 556 thousand tokens.**

- Six logon lines are translated correctly (right user, client as `IPAddress` only, line 19 `Success` false). Two logons per login.
- **All 13 other sample lines, 17 of 23 over the stream, are empty Unknowns**: `<Unknown><Data Name="LearningFlowUnknown" Value="SYSCALL"/></Unknown>`. No command, argument, pid, outcome or directory survives. The five executions are invisible; only the user of each `SYSCALL` line is kept.
- `Environment` is `stroom:meta('Environment')`, empty in all events.
- The time is computed by integer arithmetic on the day count, with every subtraction disguised as `(a + 999999 * b) mod 1000000`. It gives the right answer, and it is unreadable. I take it to be an attempt to avoid a check that objects to subtraction or to the 1970 literal; no developer would keep it.

What the approver reads: "scored 0.852", and Gaps, not met: "17 of 23 records are written as marked Unknowns, of the kinds CWD, EXECVE, PATH, SYSCALL: each is a placeholder, not a translation", and "System/Environment is empty in 23 of 23 events".
Both are true and both are exactly what LF12-10-B's findings failed to say about the same kind of draft. This is the Gaps check at its best.
It is still odd that a draft which translates six lines of 23 scores 0.85.

**Standard: poor, upper edge. Transform draft (turn 11), the edit after the first review; score 1.0, 502 thousand tokens.**

This is the most complete AUDITD draft of the three runs.

- Every field without an element of its own is kept as `Data` (`serial`, `uid`, `ses`, `ppid`, `tty`, `key`, `exit`, the `PATH` attributes), so the four events of one execution can be joined by `serial`. No other AUDITD draft keeps the serial.
- `SYSCALL` events have the executable, pid, user and `Success`. `Generator` is `auditd`. The client is an `IPAddress`.
- But it is still 23 events for 8, with `ChangeDir` and `Access` events, and `EXECVE`, `CWD` and `PATH` events have no user.
- **Dead join.** `local:folds` and the `$grp` lookup are meant to fold `EXECVE`, `CWD` and `PATH` into the `SYSCALL` event. With one record per document they never match. If the pipeline did deliver whole streams, the draft would behave quite differently from what the approver was shown: 8 events, not 23 (inferred).
- **A failing date call on every record.** The stylesheet first tries `stroom:format-date(..., 'epochSeconds.SSS', $zone)`, which is not a pattern Stroom knows, then falls back to its own arithmetic. The findings list eight "FormatDate - Failed to parse date ... Unknown pattern letter: o" messages under `COMPILE`, which is nonetheless `met`. Served, this would log an error for every event (inferred).
- `USER_START` is accepted only with `res=success`; a failed session open would be `Unexpected` (inferred), which is sensible.

Model review: two fails, both right. The second says "the stylesheet intends to fold EXECVE, CWD and PATH into the SYSCALL event, but the output still writes each record ... as its own Event", which is exactly the situation, though the reviewer does not know why. It also notes that every `format-date` call fails. Missed: `ChangeDir` as an invented action (it objects to `Access` only as a matter of meaning) and line 20.

The decision line again says only "Awaiting review, scored 1.0".

**Strict: poor. keepBest fallback, the candidate of round 2 of 4 (transform, turn 15); score 1.0, 823 thousand tokens.**

The decision line explains itself at length: rounds 3 and 4 passed on the sample and failed conformance (0.78) and yield (0.78) over the whole stream, so the session fell back to round 2's candidate, which "fails the gate Reviewed by a second model (0.0 of 1.0)".
That is accurate, and it is a fair warning.

- 23 events for 8. Logons right, `USER_START` takes its user from `acct`. `SYSCALL` has `Success`.
- `CWD` events are `ChangeDir` with an **empty `Command`**, `Arguments` `cwd=/home/erin` and an **empty `ProcessId`**; `PATH` events are `Access` with an empty `ProcessId`. The empties are what is left of a lookup by node and time (`../record[...]`) that finds nothing.
- The 1970 literal is hidden as `concat(substring('19700101', 1, 4), '-', ...)`. LF12-10-B's Strict session did the same thing in a different spelling. The literals gate was dodged, not satisfied, after refusing three honest answers (turns 7, 9 and 10).
- No `Data` elements; the serial is lost.

Model review: two fails, both right. The second has five blocking objections, all true: the split, the missing user on `EXECVE`, the empty `Command` and `ProcessId`, and "Action ChangeDir says the process changed directory ... no directory change is recorded, so the action is invented". That last objection is the one LF12-10-B's review gave way on; this time it held. The reviewer also says "the same-time group lookup is set up but does not merge them", and "only 19 [records] are shown here, so the last four were not checked".

Is it worth approving? No. It is the same poor translation as the Standard drafts with less information kept, and the review says so.

### 1.3 Run C

**Lenient: poor. Admit draft (turn 9), score 0.85, 385 thousand tokens.**

Almost the same draft as B Lenient: six logons translated, 17 of 23 lines empty Unknowns, the same Gaps finding.
Differences: `Environment` is the feed name; `Client/HostName` holds the IP address; and **the Unix time is passed through the feed's zone** (`xs:dateTime('1970-01-01T00:00:00')` with no zone, formatted and read back with `$zone`). On a feed whose zone is not UTC every event would be shifted (inferred). This is the only draft of the run with LF12-10-B's zone fault.

**Standard: poor. Transform draft (turn 8), the edit after the first review; score 1.0, 223 thousand tokens, the cheapest Standard session.**

The first candidate passed at the transform step (turn 6), so no exhaustion step was used.

- In the corpus: 23 events, `ChangeDir` and `Access` events, `EXECVE` with the whole command line in `Command` and no user, `Generator` `/usr/sbin/sshd` and `/usr/bin/cat`.
- **The stylesheet says something else.** It marks `USER_START` as `Skipped` where a `USER_LOGIN` of the same serial exists, marks `EXECVE`, `CWD` and `PATH` as `Skipped` where a `SYSCALL` of the same serial exists, and gives the `SYSCALL` event the arguments from its `EXECVE` sibling. That would be 8 events for 8 audit events, one logon per login, and the full command on the execution. None of it runs, because no sibling is ever present.
- Had it run, line 20 would be skipped as "the same sign-in" as line 19, so the contradiction between a failed logon and a successful session open would vanish, and every working directory would be lost (inferred).

Model review: two fails, right, and the second is the sharpest review in my set. It says three times that "the stylesheet would skip USER_START, but the output does not", that "the stylesheet's sysArgv would supply [the arguments], but the output does not show it", and that if the fold applied the working directory would be lost. It found the mismatch between logic and output without being told about the split filter.

**Strict: parked at the admit step. 12 turns, 647 thousand tokens.**

Five transform answers (two would not compile) and five admit answers, all short on conformance: 0, 0.26, 0.26, 0.74, 0.26.
The stop rule never fired; no three in a row were alike.
The last refused stylesheet writes `Process` with an `Action` and a `Description` only (the schema requires `Type` and `Command`, and `Process` has no `Description`), and puts `Data` elements inside `EventSource` after `User`. Only the logon lines validate, which is the 0.26.
It also writes `ChangeDir` and `Access`, and `Generator` as the audited program.
It was not close to a good translation; the park lost nothing. The fourth answer, at 0.74, was probably three records from passing, and the fifth went backwards.

### 1.4 The three runs compared

| | Lenient | Standard | Strict |
|---|---|---|---|
| LF12-10-B | poor, admit | poor, admit | poor (upper edge), transform, review passed |
| A | poor, admit, 1.0 | poor, 1.0 | parked |
| B | poor, admit, 0.85 | poor (upper edge), 1.0 | poor, fallback, 1.0 |
| C | poor, admit, 0.85 | poor, 1.0 | parked |

The grade is the same every time, and so is the cause.
Within the grade the drafts differ in ways the score does not show.

- **Lenient.** B and C score 0.852 and are alike: the same six logons and the same 17 Unknowns. A scores 1.0 because it translated the process lines; but what it wrote for them is partly invented (`ChangeDir`, `Access`). The honest placeholders score lower than the invented events. An analyst is less misled by B and C than by A.
- **Standard.** All three score 1.0 and write the same 23 events, but B keeps every field and the serial, A and C keep neither, and A and C name `sshd` and `cat` as the generator. Same score, different worth.
- **Strict.** Two parks and a fallback. LF12-10-B's Strict session drafted in 11 turns with a review that passed; that review passed a split translation it should not have. This run's reviews block on the split every time, which is right, and since the split cannot be fixed in the stylesheet, Strict can no longer finish on this feed. The outcome is worse and the judgement is better.

Compared with LF12-10-B: no change of grade. Improvements: outcomes are present on logons in all seven drafts (LF12-10-B's Lenient had none), the zone fault is nearly gone, Unknowns are now reported, and the review's grouping objection now blocks. Unchanged: one record per line in every parser.


## 2. AUDITD_AUSEARCH

76 lines of `ausearch -i` output, 27 audit events separated by `----`.
The sample held 8,168 of 11,016 bytes: 18 whole events and, for the fifth run in succession, event 20423 cut to its `PROCTITLE` line (line 56).
All nine parsers split on `----` and then on newline, so a record holds every line of its audit event.
The time is right in every draft: `09/21/2026 23:58:02.114` is `2026-09-21T23:58:02.114Z`, read month first with the year kept, and `09/22/2026 00:00:44.871` (line 49) is `2026-09-22T00:00:44.871Z`. The source gives no zone and the feed's is used, which is correct.

Two faults are in every draft of all three runs:

- **Four logons for one login.** `USER_AUTH`, `LOGIN`, `USER_START` and `USER_LOGIN` (lines 2, 8, 10, 12) are each an `Authenticate/Logon`. The cron session (line 30) is a logon by root. A count of logons is four times too high. One login also ends in two logoffs (lines 74, 76; inferred in most drafts).
- **A branch for a lone `PROCTITLE` record**, learned from the cut sample: an execution of `curl` by nobody.

### 2.1 Run A

**Lenient: poor. Transform draft (turn 7), score 0.9999, 295 thousand tokens.**

- **One event per line of the audit event**, which is new for this feed and worse than LF12-10-B. The stylesheet loops over the blocks of a record. `cat /etc/hosts` (lines 18 to 23) is six events: a `PROCTITLE` `Execute` of `cat`, two `PATH` `Access` events (one for `/lib64/ld-linux-x86-64.so.2`), a `CWD` `ChangeDir`, an `EXECVE` `Execute` and a `SYSCALL` `Execute`. Only the last has the user and outcome.
- **Arguments are lost everywhere.** `Command` is `cat`, `tar`, `pg_dump`. The file `/etc/hosts`, the archive name and the database are gone.
- **The denied read of `/etc/shadow`** (lines 25 to 28) is four events; the `SYSCALL` one is `Execute` of `cat` by erin with `Success` false. That reads as "erin failed to run cat". `/etc/shadow` appears only as the `Command` of an `Access` event with no user.
- `USER_LOGIN` (line 12) has no user: the stylesheet reads `acct` and this line has `id=dave`. The event's subject is the device `host1`. Line 72 would be the same (inferred).
- The sudo session (line 43) and the cron session are logons by `root` with `root` as the acting user; dave is lost.
- `CRED_ACQ` is `Authenticate` with action `Other`.
- Good: failed logons (lines 14, 16) have no invented user and `Success` false; the sudo command (line 41) is a full `Execute` by dave; services are `Shutdown` and `Startup` of `nginx`.
- **Inferred for unseen lines:** `ANOM_ABEND`, `ADD_GROUP`, `ADD_USER`, `USER_LOGOUT` (lines 60, 62, 64, 76) and the `SOCKADDR` and `CONFIG_CHANGE` blocks (lines 57, 68) write `Unexpected`. The `connect` and `sendto` syscalls also write `Unexpected`. That is the right behaviour, but it means the draft leaves four of the stream's 27 audit events untranslated and two more translated only in part.

What the approver reads: "scored 0.9999", all gates met, Gaps met with a list of lost fields beginning `ses`, `subj`, `tty`, `a1`, `arch`. Nothing says that one audit event became six, or that every argument was lost; "19 more fields appear in no event" is where `proctitle`-level losses would be.

**Standard: poor. keepBest fallback, the candidate of round 1 of 3 (admit, turn 9); score 0.80, 1.14 million tokens.**

- **No event has an outcome.** The failed authentication on line 14 and the failed login of an invalid user on line 16 are plain `Logon` events. They read as successful logons from 203.0.113.45.
- **Every process line is an empty Unknown**, one per line: 29 Unknown events, covering every execution, the denied read of `/etc/shadow`, the sudo command and both service events. The `/etc/shadow` event is four placeholders with no user.
- 43 events for 27 audit events. `Environment` empty. `Generator` is the audited program.
- The sudo session is a logon by root.

Model review (of this candidate): fail, eight blocking objections, every one true: no `Success` false on lines 14 and 16, the denied read lost, dave lost from the sudo session, one activity split into four to six events, the sudo command a placeholder, placeholders for every process and service line, and `res` kept nowhere.

The decision line says the session "could not finish", that this is "its best candidate, from round 1 of 3", and that "the reviewing model objected to it". That is accurate.
What it does not make plain is that round 2 produced a revision that answered the review and passed on the sample (turn 15), and that the fallback preferred the candidate the review had rejected. Round 2's candidate failed completeness over the stream on five records the sample did not hold; if that means it wrote `Unexpected` for them, it was the better draft by a long way, since holding an unknown record is right and a failed logon with no outcome is not. The pack does not hold round 2's stylesheet, so this is **inferred** from the decision line.

Gaps: not met, with "29 of 27 records are written as marked Unknowns" (it counted events against records), "The field res appears in no event (22 of 27 records hold it)" and the empty `Environment`. It did **not** say that failures are written without `Success` false, which is the worst fault here and the one the check exists to catch. See section 5.

Worth approving? No. An approver would be approving failed logons written as logons.

**Strict: parked at the admit step. 13 turns, 986 thousand tokens.**

Five transform answers fell short (yield 0.58, completeness, two compile failures, completeness), then five admit answers scored conformance 0.58, 0.84, 0.58, 0.84, 0.58.
The rule did not fire, because the scores alternate.
The alternation is itself the signal: the model was switching between two versions and never found the invalid element.

The last refused stylesheet is, in design, better than every Lenient draft of this feed and than both Standard fallbacks:

- one event per audit event, described by its `SYSCALL` line where it has one;
- the right user (`id`, then `auid`, then `acct`, rejecting `?`, `unset` and `(invalid user)`), so erin is the user of the `/etc/shadow` event;
- an outcome on everything, `openat` written as action `Access` with `Success` false, the whole proctitle kept.

It fails the schema for one reason: its `Process` holds `Action`, `Description` and `Outcome`. The schema requires `Type` and `Command`, and `Process` has no `Description`. Every process event is invalid, 8 of 19, which is the 0.58.
Replace `Description` with `Type` and `Command` and this is an acceptable translation (it would still write five logon-type events per login, counting `CRED_ACQ`, and any unseen kind as `Unexpected`).
This session was cut off two elements short of the best Strict draft of run A, and nothing was kept of it because keepBest had no earlier passing candidate.

### 2.2 Run B

**Lenient: poor. Transform draft (turn 6), score 0.9999, 177 thousand tokens, the cheapest session of the eighteen.**

- One event per line again, and **every process line is an `Execute`**: `/lib64/ld-linux-x86-64.so.2` is "executed" (lines 19, 33, 50), `CWD` and `EXECVE` lines are `Execute` events with an **empty `Command`**.
- **No outcome on any process event.** The denied read (lines 25 to 28) is four `Execute` events: `cat`, `/etc/shadow`, an empty command, and `/usr/bin/cat` by erin. Nothing says it failed. An analyst would read "erin executed /etc/shadow".
- The sudo command is `systemctl`; `restart nginx` is lost. Services are `Execute` of `/usr/lib/systemd/systemd`; the unit `nginx` is lost.
- The sudo session is a logon by root.
- Authentication outcomes are right, and failed logons have no invented user.
- Inferred: unseen kinds write `Unexpected`.

What the approver reads: "scored 0.9999", everything met. Nothing in the findings reflects any of the above.

**Standard: acceptable. Admit draft (turn 18) with no Unknowns; score 0.9999, 900 thousand tokens.**

The session went through four rounds: an admit draft, a transform draft over further records, a review that failed it, an edit, and a last round that ended at the admit step.
The result is the best draft of my eighteen sessions, and the corpus holds 26 of the stream's 27 events.

What is right:

- **One event per audit event**, taken from the `SYSCALL` line with the command from the proctitle.
- **Right users.** erin on both `cat` events, grace on `tar`, dave on the sudo command, frank on the `connect`. The container process (line 37) has no user rather than a wrong one. Failed logons (lines 14, 16) name no user.
- **The sudo session (line 43) is dave as acting user and root as the subject of the logon.** Every other run and preset except B Strict gets this wrong.
- **Outcomes everywhere**, and the denied read is `Process` action `Access`, command `cat /etc/shadow`, `Success` false, by erin.
- Full commands: `pg_dump -Fc -f /var/backups/nightly dump.pgc sales`, `systemctl restart nginx`.
- The `connect` (lines 56 to 58) is a `Network/Connect` from host1 to 198.51.100.7 port 443 by frank. `ADD_GROUP` and `ADD_USER` are `Create/Group` and `Create/User` `henry` by dave. Services are `Shutdown` and `Startup` of `nginx`. `USER_LOGOUT` is a `Logoff`. The client is an `IPAddress`.

What is wrong:

- **The audit rule change (lines 66 to 68) is a `Network/Send`** from host1 by `auditctl`. It is a `sendto` on a netlink socket; the `CONFIG_CHANGE` line (`op=add_rule key=sudoers`) and the proctitle are dropped. An analyst sees network traffic, not a change to the audit rules.
- **The `connect` has `Success` false.** The syscall returned `EINPROGRESS`, which is how a non-blocking connect normally begins. The event says the connection failed.
- `tar ... --exclude *.log ...`: the `=` of `--exclude=*.log` is lost, because the parser takes `--exclude` for a field name and the stylesheet rejoins with a space.
- `Generator` is the audited program (`sshd`, `cat`, `sudo`, `curl`). `Environment` is the feed name.
- `ANOM_ABEND` is `Process/Shutdown` with no outcome; `Terminate` exists and fits better. `ProcessId` 1 on the service events is systemd's.
- `Client/HostName` `host1` on the account events is the server itself.
- Four logons per login; `USER_ACCT` is `Authorise/Request` and `CRED_ACQ` `Authorise/Modify`, which are guesses.

Model review: two fails.
The first had four blocking objections, all true (user and outcome missing on multi-line events, the denied read reading as an execution, the `tar` command cut short, root as actor of the sudo session), and the edit fixed all four. This is the review loop working as designed.
The second blocks on two smaller points: `ANOM_ABEND` as `Shutdown` (fair) and the uid `unknown(100999)` kept nowhere (true, minor).
Missed in both: the audit rule change as `Network/Send`, the false failure on the `connect`, four logons per login, `Generator`.

The decision line is "Awaiting review, scored 0.9999", with no mention that the last review failed it. Here the omission flatters a good draft; in the AUDITD Standard drafts the same omission hides a bad one.

**Strict: acceptable. Transform draft (turn 15), the third candidate, passed by the review; score 0.99995, 587 thousand tokens.**

- One event per audit event, right users, outcomes everywhere, `Generator` `auditd`. The sudo session is dave acting and root as subject (fixed after the second review). `ADD_GROUP` and `ADD_USER` are `Create/Group` and `Create/User`. `ANOM_ABEND` is an `Alert` of type `Error` naming the process, pid and signal. The container process has user `100999`.
- **Every syscall is an `Execute`.** The denied read is `Execute` of `cat /etc/shadow`, `Success` false. The meaning can be recovered, but it says an execution failed.
- **Inferred:** the `connect` (lines 56 to 58) is `Execute` of the `curl` command line with `Success` false; the destination survives only in the URL. The audit rule change (66 to 68) is `Execute` of `auditctl -w /etc/sudoers -p wa -k sudoers` by dave, which is adequate.
- **Inferred: `USER_LOGOUT` (line 76) would be written as a `Logon`.** The action is chosen by `$op = 'login'`, and line 76 carries `op=login`. dave's logout becomes a fifth logon. The corpus does not hold this record and the reviewer was not shown it.
- No `ProcessId`, no `Data`; `ses`, `tty`, `key` (`shadow-read`, `egress`) and the exit code are lost.
- The stylesheet special-cases a field called `--exclude` to repair the `tar` command. Any other `--option=value` in a proctitle would be cut out of the command by the parser (inferred).
- Four logons per login. `Environment` is the feed name; `Client/HostName` holds an IP address.

Model review: fail, fail, pass, and each step is defensible.
The first blocked on the truncated `tar` command and the unattributed `pg_dump`; the second on the sudo target account being dropped; each was fixed in one turn.
The third passes and gives sound advice: the numeric uid reads as a user name, and the `connect` "returned EINPROGRESS (in progress, not failed)" yet is recorded as a failed `Execute`.
It also says "the findings count 27 records, but only 19 are shown here, so 8 records could not be checked". That is the honest limit of the review, and the fault it could not see (line 76) is in those eight.
Missed: four logons per login; every syscall an `Execute`.

The decision line "Awaiting review, scored 0.99995" is fair for this draft.

### 2.3 Run C

**Lenient: poor. Transform draft (turn 11, the second round), score 0.9999, 501 thousand tokens.**

- **`root` is invented as the user of both failed logons** (lines 14 and 16): `User/Id` `root` as acting user and as subject, from the uid of the `sshd` process. "root failed to log on from 203.0.113.45" is believable and false. This is LF12-10-B's Lenient fault, back again.
- Two events per multi-line audit event: a `PROCTITLE` `Execute` with the full command line and no user or outcome, and a `SYSCALL` event with the user and no arguments. `PATH`, `CWD` and `EXECVE` blocks are declared `Skipped`, with a reason, which is tidy.
- The denied read is handled with some thought: the `SYSCALL` block is an `Authorise` request by erin, `Success` false, description "openat /etc/shadow exit EACCES(Permission denied) exe /usr/bin/cat". But its `PROCTITLE` twin says `cat /etc/shadow` was executed, with no outcome.
- `SYSCALL` executions have no outcome. The sudo session is a logon by root. Services name `root` as user.
- Logon events carry the whole inner message in `Outcome/Description`, so nothing is lost from them.
- Inferred: `connect` and `sendto` write `Unexpected`, as do the unseen kinds.

What the approver reads: "scored 0.9999". Completeness notes "14 of 27 record(s) declared skipped by the translation", which miscounts blocks as records. Nothing notices the invented `root`.

**Standard: poor. keepBest fallback, the candidate of round 2 of 3 (admit, turn 12); score 0.985, 769 thousand tokens.**

- **No event has an outcome**, as in A Standard. The failed logons on lines 14 and 16 are plain `Logon` events.
- Multi-line events are described by their `PROCTITLE` line only: an `Execute` with no user and no outcome. The denied read is "`cat /etc/shadow` was executed", by nobody.
- **The sudo command is lost**: `Command` is `cwd=/home/dave` (line 41). **The service unit is lost**: `Command` is `systemd` (lines 45, 47). The `tar` command is cut at `--exclude` (line 49).
- `ADD_GROUP` and `ADD_USER` are Unknown placeholders; the name `henry` is lost.
- `USER_AUTH` has no acting user. `Environment` is empty.
- Right: one event per audit event; the sudo session is dave acting, root as subject; `ANOM_ABEND` is `Process/Terminate` with the signal.

Model review (of this candidate): fail, six blocking objections, all true: the failed logons, the denied read, the acting user lost on process events, `cwd=/home/dave` as the command, `systemd` for `nginx`, and the destination of the `connect` lost.

The decision line is accurate: best candidate, from round 2 of 3, "the reviewing model objected to it". Round 3, which was to answer the review, spent five admit answers without passing.
Gaps: not met, for two Unknowns and the empty `Environment`. Again nothing about failures with no `Success` false.

Worth approving? No, for the same reason as A Standard.

**Strict: poor, upper edge. keepBest fallback, the candidate of round 3 of 4 (admit, turn 18); score 0.97, 1.11 million tokens, the dearest session of the eighteen.**

What is right:

- One event per audit event, right users, an outcome on every event, failed logons with no invented user, `Generator` `auditd`.
- The fields of the main line are kept as `Data` (`ppid`, `ses`, `tty`, `key`, `subj`, the whole inner message on logons), so `(invalid user)` and `key=shadow-read` survive.
- Full arguments on executions that have an `EXECVE` line.

What is wrong:

- **The object of the four most security-relevant events is lost.**
  - Denied read (lines 25 to 28): `Execute` of `/usr/bin/cat`, `Success` false. Neither the proctitle nor the `PATH` name is written, so `/etc/shadow` appears nowhere; only `key=shadow-read` hints at it.
  - `connect` (56 to 58): `Execute` of `/usr/bin/curl`, `Success` false. The address and port are lost, and `EINPROGRESS` is not a failure.
  - Audit rule change (66 to 68): `Execute` of `/usr/sbin/auditctl`, with no arguments. The rule and the file `/etc/sudoers` are lost.
  - `ADD_GROUP` and `ADD_USER` (62, 64): Unknown placeholders. The name `henry` is lost. `ANOM_ABEND` (60) likewise.
- **Any audit type the stylesheet does not know is written as a marked Unknown**, not as `Unexpected` (`not($known)`). A new kind of record would be served as a placeholder for ever and would never prompt relearning (inferred).
- **`Success` defaults to false.** Anything not `success` or `yes` is a failure; the lone `PROCTITLE` record is written with `Success` false, which nothing in it says.
- The sudo session (line 43) is a logon by dave; root, the account the session was opened for, is only inside a `Data` value.
- `Command` on the sudo command and on the service events is the whole inner message (`cwd=/home/dave cmd=systemctl restart nginx exe=/usr/bin/sudo terminal=pts/0 res=success`).

Model review (of this candidate): fail, three blocking objections, all true: the file lost from the denied read, the message blob as `Command`, and the three placeholders, which "fall outside the 18 records shown, so I could not check them".
Missed: the destination of the `connect`, `Success` false by default, the sudo target.

The decision line is accurate and long: best candidate from round 3 of 4, fails the review gate over the stream, round 4 ran out of time at the admit step.
Gaps (not met) reports the three Unknowns, and `QUALITY` notes that 189 of 750 elements are untyped `Data`.

Worth approving? Not as it stands, but it is the only fallback of my four that a developer could finish: the structure is right and the three faults the review names are each a few lines.

### 2.4 The three runs compared

| | Lenient | Standard | Strict |
|---|---|---|---|
| LF12-10-B | poor, admit | parked, out of time | acceptable (lower edge), review passed |
| A | poor, 0.9999 | poor, fallback, 0.80 | parked |
| B | poor, 0.9999 | acceptable, 0.9999 | acceptable, 0.99995 |
| C | poor, 0.9999 | poor, fallback, 0.985 | poor (upper edge), fallback, 0.97 |

- **Lenient is poor three times out of three, with three different sets of faults** and one score. A and B write up to six events per audit event; C writes two and invents `root`. B loses every outcome; A loses every argument. With no review, nothing catches any of it, and the session stops at the first answer that validates. Lenient is also far the cheapest (177 to 501 thousand tokens).
- **Standard spreads from poor to acceptable.** B's draft is the best of the eighteen. A's and C's are fallbacks with no outcomes. The difference was made in one place: whether the round after the review finished. In B the edit passed first time (turn 14). In A and C the later round could not produce a valid answer and the session fell back.
- **Strict spreads from parked to acceptable.** B's review loop took three candidates and two turns each. C's rounds each ended at the admit step and the last ran out of time. A never produced a valid stylesheet.
- **Same score, different drafts.** The five drafts at 0.9999 or above are three poor (the Lenient ones) and two acceptable. **Different score, wrong order.** C Strict (0.97) is better than C Standard (0.985); both are better than A Standard (0.80), but A Lenient (0.9999) is no better than either.

Compared with LF12-10-B: Lenient the same grade (and the invented `root` returned in one run of three); Standard better in outcome, since all three drafted and one is acceptable where LF12-10-B parked with nothing; Strict about the same at its best (B) and worse in two runs of three.
One regression: LF12-10-B's drafts all wrote one event per audit event on this feed. Four of this run's nine sessions (the three Lenient and A Standard) write one event per line of the record.


## 3. The stop rule: did it cut off sessions that would have succeeded?

The question was put about three parks. The turns show that the rule fired in only one of them.

| Session | Did the rule fire? | What parked it |
|---|---|---|
| A AUDITD Strict | Yes, at transform (turns 3 to 5, conformance 0 three times). Not at admit, which used all five answers. | The admit step ran out of answers. Two of the five were schema-valid and refused by the literals gate. |
| C AUDITD Strict | No. Ten answers, no three alike in a row. | Ordinary exhaustion: five admit answers short on conformance. |
| A AUDITD_AUSEARCH Strict | No. Admit scores alternated 0.58, 0.84, 0.58, 0.84, 0.58. | Ordinary exhaustion, on one schema mistake. |

**A AUDITD Strict.** The stop at the transform step cost two tries and I do not think they would have passed: across the nine AUDITD sessions only one first round passed at the transform step at all (C Standard, fourth answer).
The park itself was the literals gate. Turns 8 and 10 were refused as `LITERALS_SHORT`, which is only reached by an answer that has passed conformance, for holding the epoch origin.
In run B the same gate refused three answers (turns 7, 9, 10) until the model wrote the constant as `substring('19700101', 1, 4)` and the gate let it through.
So the difference between "parked" in A and "drafted" in B is whether the model happened to find a disguise for a constant it is right to use.
The reviewing model says, in five reviews across three runs, that the 1970 finding "is not borne out". **This park was not reasonable, and the cause is the literals check, not the stop rule.**
What was lost was small, though: the refused stylesheet was poor, and B's draft is poor.

**C AUDITD Strict.** Reasonable. The last refused stylesheet was far from valid and poor in design.

**A AUDITD_AUSEARCH Strict.** Not a stop-rule case, but this is the session most worth another look. Its last answer was two elements from valid (`Process` needs `Type` and `Command`, and has no `Description`) and its design was better than any Lenient draft of the feed. The alternating scores show the model undoing and redoing a change without learning which element was wrong. One answer told "Process must contain Action, Type, Command; it has no Description" would very probably have passed. `report.json` says "Every answer fell short the same way, so more tries may not help", which is the right reading.

**Where the rule did fire, and what followed.** In my eighteen sessions it ended a step seven times.

| Session, turns | Step | What happened next |
|---|---|---|
| A AUDITD Strict, 3 to 5 | transform | admit: five answers, parked |
| B AUDITD Standard, 3 to 5 | transform | admit: passed at the fourth answer |
| A AUSEARCH Standard, 16 to 18 | transform | admit: three more zeros, stopped again |
| A AUSEARCH Standard, 19 to 21 | admit | round lost; fell back to round 1's candidate |
| B AUSEARCH Standard, 15 to 17 | transform | admit: passed at the first answer |
| C AUSEARCH Standard, 7 to 9 | transform | admit: 0, 0, then passed |
| C AUSEARCH Strict, 9 to 11 | transform | admit: 0, 0, then passed |

Three observations.

1. **Two identical failures do not mean the model is stuck.** After two answers in a row with the same outcome and score, the third passed six times in these sessions (B AUSEARCH Standard turn 12, B AUSEARCH Strict turn 11, C AUSEARCH Lenient turn 7, C AUSEARCH Standard turn 12, C AUSEARCH Strict turns 8 and 14) and matched again seven times. Conformance 0 in a later round seems to mean "the new records' events are all invalid", and the model commonly needs three goes at it. A fourth and fifth answer therefore had a fair chance.
2. **At the transform step the stop is cheap but changes what is drafted.** The admit step takes over, and it passed in four cases of five. But the admit step may write Unknowns, and it did. In C AUSEARCH Standard and C AUSEARCH Strict the round had been started to translate records the sample did not hold (`ANOM_ABEND`, `ADD_GROUP`, `ADD_USER`); the transform step was stopped after three zeros; and the admit step passed by writing exactly those records as placeholders. In B AUSEARCH Strict the third transform answer passed (0, 0, pass) and the same records became `Create/Group`, `Create/User` and an `Alert`. The rule turned "translate the new records" into "mark the new records Unknown" in two sessions.
3. **At the admit step the stop loses the round.** In A AUSEARCH Standard, turn 21 was the third zero and the round ended with two answers unused. In the two sibling sessions the admit step passed on its third answer after two zeros. With the fallback, the price was a poor draft (the round 1 candidate) in place of a possible better one.

My judgement: the rule is reasonable for compile failures and for an identical non-zero score, where the model is repeating itself. It is too quick for conformance 0 in a round on new records, where three zeros are common and a pass often follows. It would be better to count answers whose *failure message* is the same, not whose score is the same, and not to apply the rule at the admit step when the alternative is losing the round.


## 4. Spread, and comparison with LF12-10-B

**Does the same preset give the same quality each time?**

- AUDITD: yes, poor every time, because the fault is upstream of everything a preset changes. Strict parks two times in three.
- AUDITD_AUSEARCH Lenient: the same grade, poor, with different faults each time.
- AUDITD_AUSEARCH Standard and Strict: no. Each ranges from poor (or parked) to acceptable. One run alone would have given a confident and wrong picture of either preset.

**What decides the outcome** is whether the session can get a valid answer in the round after a review or after the whole-stream gate.
On AUDITD_AUSEARCH the first answer of such a round at the transform step scored conformance 0 in six rounds of seven (A Standard turn 16; B Standard 10 and 15; B Strict 9; C Standard 7; C Strict 9; the exception is C Lenient turn 8, at 0.87), and in those six so did the second.
Where the third passed, the session went on to an acceptable draft. Where it did not, the session ended at the admit step or fell back.

**Do drafts differ where scores differ, and are equal scores alike?**

- B and C AUDITD Lenient (0.852 each) are alike. That is the only pair of equal scores that are equal drafts.
- The five drafts at 1.0 on AUDITD are all poor but not alike: B Standard keeps every field, A Lenient and B Strict keep few.
- On AUDITD_AUSEARCH, 0.9999 covers three poor drafts and one acceptable one.
- The scores below 1 mark fallbacks and Unknowns, not quality: 0.97 (C Strict) is the best of the fallbacks and 0.80 (A Standard) the worst, which is the right order between those two, but 0.985 (C Standard) sits above the better 0.97.

The score measures validity and the share of placeholders. It is blind to the faults that decide the grade here: several events for one thing, a wrong or missing user, a missing outcome, a lost object.

**Against LF12-10-B's grades**

| Feed | Preset | LF12-10-B | A | B | C |
|---|---|---|---|---|---|
| AUDITD | Lenient | poor | poor | poor | poor |
| AUDITD | Standard | poor | poor | poor (upper) | poor |
| AUDITD | Strict | poor (upper) | parked | poor | parked |
| AUDITD_AUSEARCH | Lenient | poor | poor | poor | poor |
| AUDITD_AUSEARCH | Standard | parked | poor | acceptable | poor |
| AUDITD_AUSEARCH | Strict | acceptable (lower) | parked | acceptable | poor (upper) |

LF12-10-B's single acceptable draft looks, in the light of three runs, like one draw from a wide spread and not a property of Strict.
Run B alone would suggest a clear improvement; runs A and C alone would suggest a decline.
The fair summary is: no change on AUDITD; on AUDITD_AUSEARCH an acceptable draft about one time in three under Standard or Strict, and never under Lenient.

What has improved since LF12-10-B, on the evidence of these feeds:

- A session that reaches a candidate now always drafts. LF12-10-B's Standard session on AUDITD_AUSEARCH spent 1.78 million tokens and kept nothing.
- The review blocks on one thing written as several events, and on an invented `ChangeDir`, and does not give way on a second look.
- An edit after a review fixes what the review named: four of four in B AUDITD_AUSEARCH Standard, two of two and one of one in B Strict.
- Unknown placeholders and an empty `Environment` are reported.
- The zone fault on Unix times is nearly gone.


## 5. Is what the approver reads accurate?

**The decision line.**
For fallbacks it is accurate and complete, to the point of being hard to read: C AUDITD_AUSEARCH Strict's runs to about 150 words. The essential facts (best candidate, which round, the review objected) are there.
For ordinary drafts under Standard it is "Awaiting review, scored 1.0" even where the last review failed the draft with five blocking objections (all three AUDITD Standard drafts). The review is advice under Standard, but an approver should not have to open the findings to learn that the reviewer said "do not use yet".

**The model review.** Sixteen reviews across nine sessions. Its blocking objections were true in every case I checked, and I found no false blocking objection. That is better than LF12-10-B.

- True and important: the split of one audit event (every AUDITD review); no `Success` false on failed logons (A and C AUSEARCH Standard, A AUDITD Standard's first candidate); `root` as actor of the sudo session; lost commands, units and files; the invented `ChangeDir`; empty `Command` and `ProcessId`.
- Perceptive: three reviews noticed that the stylesheet's join logic "does not match the output"; five said the 1970 advice was wrong; B Strict's third said `EINPROGRESS` is not a failure.
- Unanswerable: the AUDITD grouping objection. It is right, it blocks, and no stylesheet can satisfy it. Under Strict this makes the feed unfinishable; under Standard it uses the one revision on a fault that cannot be revised away.
- Missed, repeatedly: four logons per login on AUDITD_AUSEARCH (no review of five sessions raised it as a count, though the AUDITD reviews did raise the pair `USER_LOGIN` and `USER_START`); `Generator` as the audited program; every syscall written as `Execute`; the audit rule change as `Network/Send`; and anything in records it was not shown. Three reviews say outright that only 18 or 19 of 23 or 27 records were shown.
- Repetitive: one fault stated once per audit event (four grouping objections in each A AUDITD Standard review).

**The Gaps check.**

- True and useful: "17 of 23 records are written as marked Unknowns ... each is a placeholder, not a translation" (B and C AUDITD Lenient); the Unknown kinds named in A and C AUSEARCH Standard and C Strict; "System/Environment is empty in N of N events" (five drafts).
- **Missed: failures with no `Success` false, in both drafts that have the fault.** `GapsScorer` looks for a result field whose value matches a list of failure words. In these parsers the value is `failed'`, with the closing quote of `msg='...'` left on it, because the field pattern stops at spaces; and `success=no` is not in the list (`fail`, `failed`, `failure`, `denied`, `deny`, `rejected`, `reject`, `refused`, `error`, `invalid`, `unsuccessful`, `false`). The check is also satisfied if any one event anywhere says `Success` false, so a draft that marks logon failures and not syscall failures passes.
- Miscounts: "29 of 27 records" (events counted against records); completeness in C AUSEARCH Lenient says "14 of 27 record(s) declared skipped" where 14 blocks inside records were skipped.
- Half false: "the field a0 appears in no event (10 of 23)" where five of the ten are the `Command`. Fields of the same name on different line types are merged.
- Buried: the list is by frequency and stops at eight. In A AUSEARCH Lenient it shows `ses`, `subj`, `tty`, `a1`, `arch`, `a3`, `ppid`, `a2` and then "19 more fields". The fields that matter to an analyst (`proctitle`, `name`, `exit`, `key`, `cmd`, `unit`, `acct`) are in the nineteen.
- `met` is true with eight findings listed (A AUDITD Lenient and others). It seems to become false only for Unknowns and empty elements. A reader takes "met" to mean nothing to see.
- Not covered at all: several events for one record or one audit event; an event with no acting user where the record names one; an invented user.

**The literals check** is wrong on every AUDITD draft that uses the epoch origin (five findings in seven drafts), and as a gate under Strict it refused five valid answers across two sessions.

**Coverage** repeats, on all eight AUDITD_AUSEARCH drafts, that one line of 76 was not consumed. It is the leading `----`. Two reviews spent an objection on it. This has been reported in every run since LF12-10-A.

**`COMPILE` met with errors listed** (B AUDITD Standard): eight date-parsing errors sit under a check marked met.

**Is a low-scoring fallback worth approving?** On this evidence, no, and the decision line gives the approver what is needed to see that. Four fallbacks: three poor with a failed review that says why (B AUDITD Strict, A and C AUSEARCH Standard), one poor at the upper edge that a developer could repair (C AUSEARCH Strict). The fallback's value is as a starting point for a person and as a record of what the session achieved; it is not a translation to serve.


## 6. Recurring faults, and what would fix them

### 6.1 One audit event written as several events (all 7 AUDITD drafts; 4 of 8 AUSEARCH drafts)

Evidence: nine AUDITD parsers of nine split on newline; `splitCount` 1 in every pipeline; dead join code in B Standard (`local:folds`), C Standard (`$hasSys`, `$dupLogin`), B Strict (`$group`) and the refused A Strict (`local:sys`); on AUSEARCH, a loop over a record's blocks in A, B and C Lenient and A Standard.

Changes:

- **Parser prompt:** say that a record is one thing that happened, and that where consecutive lines share an identifier (here `msg=audit(TIME:SERIAL)`) they are one record. Give the Data Splitter idiom for it: a regular expression that takes a first line and every following line with the same captured identifier by back-reference. This was recommended after LF12-10-A and LF12-10-B and is still the one change that would move AUDITD off poor.
- **Coverage or a new parser check:** where a field of the parsed records repeats in runs of adjacent records for most of the stream (the serial does, in 8 groups over 23 records), say so and refuse the parser under Standard and Strict.
- **Transform prompt:** state plainly that the stylesheet receives one record per document and cannot see other records. Three sessions spent their revision writing joins that cannot run. A Standard's model worked it out and wrote it in a comment; the others should be told.
- **Review prompt:** tell the reviewer the same, so that a grouping objection across records is addressed to the parser. At present a correct blocking objection is sent to a step that cannot act on it. A review that finds this fault should send the session back to the parser step, not to another transform round.
- **Transform prompt, for multi-line records:** one record gives one event unless its lines describe different things; supporting lines (`PATH`, `CWD`, `EXECVE`, `PROCTITLE`) add to the event of their `SYSCALL` line. B Standard, B Strict and C Strict did this unprompted; the Lenient sessions did not.
- **A check on yield per record:** more than one event from a record whose blocks share a time and serial is a finding.

### 6.2 The literals gate refuses the Unix epoch origin (A and B AUDITD Strict; advice findings in 5 drafts)

Evidence: `LITERALS_SHORT` on turns 8 and 10 of A Strict and 7, 9 and 10 of B Strict; the disguise `substring('19700101', 1, 4)` that passed; B Lenient's arithmetic with no subtraction; five reviews saying the finding is not borne out.

Changes: exempt `1970-01-01T00:00:00Z` where it is an operand of date arithmetic and is not itself written to the output; or better, judge literals from the output (does every event carry the same time?) and not from the text of the stylesheet. And give the model a supported way to turn epoch seconds into a time, since B Standard guessed a pattern `epochSeconds.SSS` that does not exist: either document the right `stroom:format-date` usage in the prompt or provide a function.

### 6.3 Later rounds start with conformance 0 and often end at the admit step or in a fallback

Evidence: six later rounds of seven on AUSEARCH begin 0, 0; A AUSEARCH Strict alternates 0.58 and 0.84 on a `Process` that lacks `Type` and `Command`; C AUDITD Strict's last answer has the same mistake; C AUSEARCH Standard and Strict end with `ADD_USER` and `ADD_GROUP` as Unknowns where B translated them.

Changes:

- **On a conformance shortfall, give the content model of the element that failed**, taken from the schema: for `Process`, "Action, Type, Command, then optionally Arguments, ProcessId ..., Outcome, Data". The model is guessing at the less common elements (`Process`, `Create/Group`, `Alert`, `Network`).
- **Stop rule:** compare the failure message, not the score; do not count conformance 0 on a round's first answers; and at the admit step, when stopping would lose the round, allow the remaining answers.
- **Admit step in a round on new records:** it should not be allowed to pass by marking as Unknown the records the round was started for, at least not without the decision line saying so.

### 6.4 keepBest's choice and the worth of its drafts

Evidence: A AUSEARCH Standard fell back to the candidate with eight blocking objections in preference to the revision that had answered them.

Changes: rank a candidate that answered a review above the one the review rejected; treat "wrote `Unexpected` for records the sample did not hold" as a lesser shortfall than blocking objections on meaning; and say in the decision line which other candidates existed. Consider drafting a fallback in a state that is visibly not "awaiting review" in the ordinary sense, since none of the four here should be approved unchanged.

### 6.5 Outcomes: missing, or false by default (A and C AUSEARCH Standard; B Lenient; C Strict; `EINPROGRESS` in B Standard, B Strict, C Strict)

Changes:

- **Gaps:** strip quotes and brackets from a value before matching; add `no`, `n`, `0` for fields named `success`; look inside a quoted message for `res=`; and require `Success` false per failing record, not once per stream. This alone would have flagged both Standard fallbacks.
- **Transform prompt:** where a record states a result, write `Outcome/Success`; never default to false for a value that is not a known success; a syscall's `success=no` with `exit=EINPROGRESS` is not a failed connection.

### 6.6 The wrong user, or none (C Lenient invents `root`; sudo session as a root logon in A, B, C Lenient and A Standard; A Lenient drops `id=`; process events with no user)

Changes: a line in the prompt for audit logs, "the acting user is `auid`; `uid` is the identity the process runs as and is not the person; `acct` or `id` is the account acted upon", would settle most of these. A Gaps finding for "the record names a user (`auid`, `acct`, `id`) and the event has none" would catch the rest. The review catches the sudo case reliably where there is a review.

### 6.7 Four logons per login (all 8 AUSEARCH drafts; two per login in all 7 AUDITD drafts)

No check and no AUSEARCH review raised it. Changes: prompt guidance that the stages of one sign-in (`USER_AUTH`, `USER_ACCT`, `CRED_ACQ`, `LOGIN`, `USER_START`) are not each a logon, and that `USER_LOGIN` is the logon; add to the review prompt's list of things to look for "several events of the same kind for one user within a second".

### 6.8 Meaning guessed for a syscall or an unseen kind

Evidence: every syscall an `Execute` (B Strict, C Strict); `sendto` as `Network/Send` (B Standard); `USER_LOGOUT` as `Logon` through `op=login` (B Strict, inferred); a catch-all Unknown for any unknown kind (C Strict); invented `ChangeDir` and `Access` (five AUDITD drafts).

Changes: tell the transform step that a `CWD` or `PATH` line describes the event and is not an action; that an action is chosen from the record type first and the operation second; and that an unknown kind writes `Unexpected`, never a catch-all Unknown. The admit prompt should require the Unknown branch to list the kinds it covers.

### 6.9 The reviewer and the checks see the sample, not the stream

Evidence: three reviews say they were shown 18 or 19 records of 23 or 27; the logout-as-logon fault is in a record nobody was shown; line 20 of AUDITD has never been seen by a model in any run.

Changes: once a candidate has been run over the whole stream, show the reviewer the events for the records the sample did not hold, at least one of each kind. And cut the sample at a record boundary: after the parser is learned, drop a last record that the byte limit cut short. The lone `PROCTITLE` record has now taught a spurious branch to every AUDITD_AUSEARCH session in five runs.

### 6.10 Smaller recurring things

- `Generator` as the audited program (A and C AUDITD Standard, A Lenient, A and B Standard on AUSEARCH): say in the prompt that `Generator` is the software that wrote the log.
- `Environment` as the feed name, a constant, or empty (every draft): give the stylesheet a real value to use or tell it to leave the element out; Gaps reports only the empty case.
- `Client/HostName` holding an IP address (most drafts); B Lenient and B Standard show the test that avoids it.
- The parser pattern that cuts `msg='...'` at spaces and takes `--exclude` for a field name (most parsers): a prompt example for quoted values containing spaces.
- Coverage's finding about the leading `----`: recognise a leading delimiter and say nothing.
- `COMPILE` marked met while listing run-time errors: run-time errors from `stroom:format-date` should fail a check of their own.

### What would move each grade

- **AUDITD, all presets:** joining lines in the parser (6.1). With that, B Standard's stylesheet is close to good. Without it, nothing else matters.
- **AUDITD Strict:** 6.1 and the literals exemption (6.2); otherwise it will keep parking or falling back.
- **AUDITD_AUSEARCH Lenient:** the one-record-one-event rule (6.1) and the user guidance (6.6). With no review, these have to be in the prompt.
- **AUDITD_AUSEARCH Standard and Strict:** the schema fragment on a conformance shortfall (6.3). It decides whether the round after a review finishes, and that decided acceptable against poor in every case here.
- **From acceptable to good (B Standard, B Strict):** 6.7, 6.8 and `EINPROGRESS`.
