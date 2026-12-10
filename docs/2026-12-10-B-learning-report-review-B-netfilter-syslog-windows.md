# LF12-10-B review B: NETFILTER, SYSLOG, WINDOWS_SECURITY

10 December 2026

Nine sessions: three feeds, each learned as XSLT by Claude Haiku under Lenient, Standard and Strict.
This is the rerun of LF12-10-A. For these three feeds the input is byte for byte the same as in LF12-10-A, so the only change that could affect them is the new "How Stroom handles times" paragraph in the review prompt.

None was served. Each draft is judged from `corpus.jsonl` (what it wrote for the sample) and from the logic of `transform.xsl` and `parser.xml` against the whole `input.txt`.
Anything said about a record the sample did not hold is marked **inferred**.
The NETFILTER parser patterns were tried against all 30 lines with another regular expression engine, not with Data Splitter; those results are inferred too.

Grades follow section 1 of the LF18N review: **good** (a developer would change little), **acceptable** (the meaning is right, but information is lost, a minor field is wrong, or the parser is fragile), **poor** (records are lost, or an analyst would be misled).

Line numbers are lines of `input.txt`. For WINDOWS_SECURITY, "event N" is the Nth `<Event>` of the input, with its starting line.

## Summary

| Feed | Lenient | Standard | Strict |
|---|---|---|---|
| NETFILTER | **poor** (A: poor). Addresses and ports are right, but no protocol, no ICMP type, nothing else kept, and both `System/Name` and `Environment` are empty | **poor** (A: poor). The ports of the quoted packet are written as the ICMP packet's own on six sample records; no protocol | **PARKED**, out of time after 46 turns and 2.1M tokens (A: acceptable, low). Its last passing stylesheet is not right: three kinds are bare `Unknown`s, including a drop |
| SYSLOG | **acceptable** (high) (A: good). Nothing lost, but `TypeId` is `syslog priority 38` and `Environment` is empty | **acceptable** (high) (A: acceptable, high). Pid, priority and `ssh2` lost; `Environment` empty | **acceptable** (A: acceptable). `TypeId` is `syslog-pri-38`; otherwise complete |
| WINDOWS_SECURITY | **acceptable** (low) (A: acceptable). Bare logons and logoffs; process creation right but without its parent | **poor** (A: acceptable, low). Every process creation is a bare `Unknown` placeholder; logons and logoffs are complete | **acceptable** (low) (A: good). Bare logons and logoffs; process creation without its image path or parent |

Four of the eight drafts came from the exhaustion step (`admit`): NETFILTER Lenient and Standard and WINDOWS_SECURITY Lenient and Standard. Only WINDOWS_SECURITY Standard actually writes marked `Unknown`s. In LF12-10-A no final draft came from that step.

The model's review ran five times (once in each Standard and Strict session that reached it; no session was sent round again):

- **The times paragraph worked.** The false "the year and the zone are invented" objection appeared in 8 of 12 review turns in LF12-10-A and was the only blocking objection in all four SYSLOG reviews. In LF12-10-B it appears in none of the five. The misreading of the `format-date` pattern as the output's form has also gone. Both SYSLOG reviews now pass, rightly, on the first turn.
- **It did not cause a missed time fault in these feeds**, but these feeds could not test that: every sample time in all eight drafts is correct, and no draft dropped a year that its record holds.
- Four of the five verdicts are right. The fifth, the pass for WINDOWS_SECURITY Strict, is too lenient: the review listed the same losses that LF12-10-A's review rightly failed, and called none of them blocking.
- The best review of the run is NETFILTER Standard's: it found the wrong ports on every affected record, named the cause, and noticed that the protocol is lost throughout, which no LF12-10-A review did.
- The system threw away that review's two most useful objections, because they were about the translation as a whole rather than one record.

The mechanical checks again report every draft as "scored 1.0", including one that writes a third of its records as placeholders and one with two required elements empty.

The grades moved in five of the nine sessions although nothing that affects drafting changed for these feeds. That is the size of the run-to-run variation, and it is larger than any difference between the presets.


## 1. NETFILTER

The input is the same 30 lines as in LF12-10-A: kernel netfilter log from two firewalls, with ICMP errors that quote the packet they are about in `[...]` (lines 6 to 9, 11, 19, 20, 26, 29, 30), a UID and GID on locally generated packets (lines 15, 23), a bridge (lines 16, 17) and fragments (lines 24, 25). The times have no year (`Oct 19 09:00:03`).

All three parsers accept all 30 lines (inferred, other engine).

What a careful developer would write is unchanged from the LF12-10-A review: one `Network` event per line; an action that follows only what the prefix states; addresses and ports from the outer packet only; the transport protocol; ICMP type and code, the quoted packet, interfaces, flags, UID and GID kept as `Data`; the firewall as `Device`.

### 1.1 Lenient: poor (LF12-10-A: poor)

Session 2800, 694,025 tokens, 15 turns. The draft is from the exhaustion step (turn 15, `admit`), after an earlier `admit` pass at turn 9. It writes no `Unknown`; its only marker is `Unexpected` for a prefix not in its list. The sample was 27 records: lines 1 to 24 and 26 to 28.

- **Addresses and ports are right.** The parser captures the first `SRC` and `DST` (the outer packet's) and the stylesheet reads ports only when the first `PROTO` is TCP or UDP. So an ICMP error has no ports: line 6 is `Receive` from `192.0.2.53` to `203.0.113.2`, which is correct. This is the fault LF12-10-A's Lenient draft had, and it is not here.
- **Nothing else is written.** There is no transport protocol on any event, so line 5 (UDP to port 161) and line 1 (TCP to port 22) differ only in their ports, and nothing says that lines 6 to 14 are ICMP, that line 27 is ESP, or that line 28 is protocol 47. ICMP type and code, the quoted packet, `GATEWAY` (line 11), `MTU` (lines 9, 19), `UID` and `GID` (lines 15, 23), interfaces, MAC, flags, `MARK` (line 18) and `SPI` (line 27) are all dropped. Lines 12 and 13 produce events that differ only in their time.
- **`System/Name` and `Environment` are both empty elements.** The name is `stroom:feed-name()`, which returned nothing while learning; the environment is written as a literal empty element.
- **Guessed verdicts.** `FW-IN-PING-LIMIT` (lines 12, 13) and both scans (lines 21, 22) are `Deny`; `FW-FWD-NEW` (line 4) is `Connect`. None of those lines states a verdict.
- An unlisted prefix is written as `Unexpected`, which is right. The list holds all 19 prefixes of the stream.
- The time is `stroom:format-date($time, 'MMM dd HH:mm:ss', $zone)`, which is the right way to do it. The parser requires a two-digit day (`\d{2}`), so a line dated `Oct  5` would fail in the parser and be lost with an error (inferred).
- Inferred for the lines outside the sample: 25 is `Receive` with no ports; 29 and 30 are `Receive` with no ports. All are accounted for.

It is graded poor for the same reason as LF12-10-A's Standard draft, which it closely resembles: the loss is not to free text, the information is gone on every record, and the protocol is among it.

There is no model review under Lenient.

`findings.json`: COMPILE, COVERAGE, COMPLETENESS and CONFORMANCE are all met with no findings, "scored 1.0". CONFORMANCE passed two required elements that are empty on every event. COMPLETENESS of 1 for a draft that keeps five values of about twenty is misleading by silence, as before.

Compared with LF12-10-A: the same grade for a different reason. A wrote wrong ports; B writes right ports and loses the system name as well.

### 1.2 Standard: poor (LF12-10-A: poor)

Session 2812, 435,168 tokens, 10 turns. The draft is from the exhaustion step (turn 9, `admit`); it writes no `Unknown`. The sample was 24 records: lines 1 to 24.

- **The quoted packet's ports are written as the ICMP packet's own.** The parser flattens the quoted packet into the same list of fields as the outer one, and the stylesheet takes the first `SPT` and `DPT` it finds. Line 6, an ICMP port-unreachable from 192.0.2.53 to 203.0.113.2 about the flow 203.0.113.2:40112 to 192.0.2.53:53, is written as `Receive` from `192.0.2.53` port `40112` to `203.0.113.2` port `53`, with `Client/Port` 40112. The same happens on lines 7, 8, 9, 11 and 19, and on lines 26 and 30 (inferred; ports 33434 and 1194). This is exactly the fault of LF12-10-A's Lenient draft. An analyst searching for traffic to port 53 or 5432 finds ICMP errors.
- **No transport protocol** on any `Network` event, and no ICMP type or code.
- **Scans and the ping limit are written as `Alert`** (lines 12, 13, 21, 22) with the description `FW-SCAN-XMAS TCP from 203.0.113.199 to 203.0.113.2`. An alert is a defensible choice for a scan, but the destination port (80 on line 21, 81 on line 22) is dropped, and for a port scan that is the main fact. The flags that make it an XMAS scan are not carried either.
- **`FW-DMZ-WEB` (line 18) and `FW-FWD-NEW` (line 4) are `Connect`**, which asserts a connection the lines do not report.
- **The guard against unseen prefixes cannot fire.** `Unexpected` is written only when the prefix does not match `^FW6?-[A-Z0-9-]+$`. Any new rule name of the usual shape becomes a confident `Receive`. This is the "silent default" fault of LF12-10-A's Strict draft.
- Kept, and new in this run: the UID of a locally generated packet is written as `EventSource/User/Id` (998 on line 15, 1001 on line 23). The GID is dropped.
- `System/Name` is the literal `Netfilter` and `Environment` is the feed name.
- Inferred for the lines outside the sample: 25 `Receive`, no ports; 26 `Receive` with the quoted packet's ports; 27 `Receive`, with nothing to say it is ESP; 28 `Deny`; 29 `Receive`, no ports; 30 `Receive` with the quoted packet's ports.

**The model's review** (one turn, advice): verdict **fail**, seven blocking objections. The verdict is right, and this is an accurate review.

- True and blocking: the wrong ports, once as a statement about the stylesheet ("the outer addresses are then paired with ports from the embedded packet. This affects records 6, 7, 8, 9, 11 and 19") and then once for each of those six records, each with the right values and the ICMP meaning that was lost (port unreachable, time exceeded, packet too big with MTU 1280, redirect with its gateway, fragmentation needed with MTU 1400).
- True and not blocking: `FW-DMZ-WEB` as `Connect` is a guess and `MARK` is lost (line 18); the neighbour solicitation and the echo request are not named (lines 10, 14); and "the protocol (TCP), the interface, TTL and length are not carried ... this is true of most events" (line 1). No LF12-10-A review noticed the missing protocol.
- It also noticed the parser warning stored under COMPILE and asked the approver to confirm that no record was cut wrongly. That is a sensible thing to raise.
- **No false objection about the year or the zone.** The summary says "the year and time handling is acceptable".
- Slightly overstated: line 11's event is said to report "a TCP receive"; the event names no protocol.
- Missed: the destination port lost from the two scan alerts (the summary says "the alerts are right"); that `FW-IN-PING-LIMIT` as an alert and `FW-FWD-NEW` as `Connect` are guesses of the same kind as `FW-DMZ-WEB`; the guard that matches every prefix; `Environment` holding the feed name.
- The loss of the protocol on every record is again ranked below everything else, as the last objection.

Under Standard the review is advice, so the draft stands with ports it is known to have wrong.

`findings.json`:

- **The review's two objections about the translation as a whole were discarded.** The stored finding reads "2 objections were left out: it named a record or an event that was not shown, had no category, or said nothing". The two are the ones the review gave with record 0: the single statement of the port fault with its list of records, and the question about the parser warning. The first is the form LF12-10-A's report asked for (one objection per fault, listing the records). The message blames the objections; the approver cannot tell that the most useful one is missing.
- COMPILE is met but carries a finding: "Expression failed to match from the start of the content (matched at char 2 [one based], unmatched content [:])". This is line 25, where the inner pattern reads `FRAG:185` as a flag `FRAG`, skips the colon and reads `185` as another flag (inferred from the pattern; line 25 is not in the sample). The record survives. The message is true but names no line, sits under the wrong check, and does not say whether anything was lost.
- COMPLETENESS and CONFORMANCE are met with no findings.

Compared with LF12-10-A: the same grade, for the opposite fault. A's Standard had the right ports and nothing else; B's has wrong ports but keeps the UID. The review is better than A's: it has no false objection and it saw the protocol.

### 1.3 Strict: PARKED (LF12-10-A: acceptable, low)

Session 2809, 2,145,215 tokens, 46 turns. It parked with cause `TIME_BUDGET` at the exhaustion step: "Each run may take 15 minutes; this one had taken 15 minutes 7 seconds".

**Why it parked.** No candidate ever passed at the transform step. Five passed at the exhaustion step (turns 8, 18, 24, 34 and 40), and after each one the session went back to the transform step and failed again. Turns 9, 19, 25 and 35 each begin "after 4 shortfall(s)" and the turns that follow them repeat almost exactly (4, then 12 or 13, then 9 or 1, 15, 14 shortfalls), so the session appears to have been sent round the same loop four times by the same refusal. The pack does not say which check sent a passed candidate back: a parked session has no `findings.json`, and `turns.txt` records only the check that decided each turn. No review was ever reached. The session did not run out of ideas; it ran out of time while repeating itself.

**The last stylesheet that passed** (turn 40, `admit`) is the most capable of the three in one respect and is still not fit to approve. The pack has no `corpus.jsonl` for it, so everything below is inferred from the stylesheet and parser.

- It is the only NETFILTER draft in either run that writes the protocol: `TransportProtocol` on both ends (ICMPv6 is written as `ICMP`, which the schema's list requires) and `ICMPType`.
- Its parser separates the quoted packet from the outer one, so ICMP errors have no ports, with one exception. **Line 19 gets the quoted packet's ports** (443 and 60124): its `MTU=1400` follows the closing bracket, the parser's bracket pattern then fails to match, and the whole line is read as outer fields. LF12-10-A's Strict draft lost the same line's MTU for the same reason.
- **Three kinds are bare `Unknown` placeholders**: `FW-SCAN-NULL` (line 22), `FW6-OUT-DROP` (line 23) and `FW-IN-FRAG` (lines 24, 25). Each carries the time, the host and the prefix and nothing else: no addresses, no ports. `FW6-OUT-DROP` is a plain drop with a UID, of the same shape as `FW-OUT-DROP` (line 15), which the same stylesheet translates as `Deny`. `FW-SCAN-NULL` is `Unknown` while `FW-SCAN-XMAS` (line 21) is `Receive`. These placeholders are not things the model could not translate; they are what was left over when a try ran out.
- `FW-IN-VPN` (line 27) is in no list and would be `Unexpected`, which holds the stream.
- Line 28 (`FW-IN-DROP`, `PROTO=47`) would write `<TransportProtocol>47</TransportProtocol>`, which is not in the schema's list (TCP, UDP, ICMP, IGMP, Other), so that event would be invalid.
- Guesses: `FW-IN-PING-LIMIT` is `Deny`; `FW-FWD-ICMP` and `FW6-FWD-ICMP` (lines 20, 26) are `Send`; `FW-DMZ-WEB` and `FW-FWD-NEW` are `Connect`.
- Dropped: ICMP code, `GATEWAY`, `MTU`, UID and GID, the quoted packet (parsed into `original` and never read), interfaces, flags.
- `Generator` is the literal `netfilter` where the record says `kernel`; `Environment` is the feed name.

`report.json` says only that the run ran out of time, and suggests "Give it more time" and raising the time limit. That is misleading. The session had spent 46 turns going round a loop, and more time would most likely buy another lap. The report does not say that five candidates had passed, what sent each one back, or which records were still `Unknown`.

Compared with LF12-10-A: A's Strict session cost 1.6M tokens and produced the best NETFILTER draft of that run, driven by three failed reviews. B's cost 2.1M tokens and produced nothing a person can approve, without ever reaching a review. The difference is not explained by anything in the pack.


## 2. SYSLOG

The input is the same 20 lines as in LF12-10-A: `sshd` password logons from two hosts, alternating RFC 3164 (`<38>Sep 21 09:15:00 gate01 sshd[4100]: ...`, odd lines, no year) and RFC 5424 (`<86>1 2026-09-21T09:15:02.000Z gate02.example.org sshd 4101 - - ...`, even lines). 15 are accepted and 5 failed (lines 4, 8, 12, 16, 20).
The sample was lines 1 to 16 in all three sessions; lines 17 to 20 have the same two shapes and translate the same way (inferred).

All three sessions again chose the right design: a parser with one expression for each syslog form that keeps the message whole, and a stylesheet that recognises the message and writes `Unexpected` for any other. All three write `Authenticate/Logon` with the user, the gateway as `Device`, the client address and port, and `Success` true or false correctly on all 16 sample records. The times are right for both forms. No draft came from the exhaustion step.

Common weaknesses, none visible in the sample:

- The RFC 5424 pattern requires exactly three fraction digits (inferred to fail on none or six).
- **A single-digit day.** RFC 3164 writes `Sep  5` with two spaces. Standard's and Strict's parsers allow one space only, so those lines would fail in the parser and be lost with an error (inferred). Lenient's parser accepts them, but its stylesheet then requires a two-digit day and writes `Unexpected`, which holds the stream for the first nine days of every month (inferred). Holding is the safer of the two.
- `Failed password for invalid user x from ...` does not match in any of the three and would be `Unexpected`, which is right for a message the sample did not hold.
- `Environment` is empty in two and the feed name in the third.

### 2.1 Lenient: acceptable (high) (LF12-10-A: good)

Session 2805, 71,604 tokens, 5 turns.

- `Generator` is `sshd[4100]`; `Outcome/Description` is the whole message, `Accepted password for alice from 10.0.0.5 port 51022 ssh2`. Nothing is lost.
- **`TypeId` is `syslog priority 38`** (86 and 85 on the RFC 5424 lines): a facility and severity number where an event type belongs. One kind of event is split across three type ids, and failed logons on gate02 get one of their own. LF12-10-A's Strict draft had this fault; its Lenient draft did not.
- `System/Name` is the feed name. `Environment` is `stroom:meta('Type')`, which returned nothing, so the element is empty.

`findings.json`: four checks met, nothing said. CONFORMANCE passed the empty `Environment`.

Compared with LF12-10-A: one step down, for the `TypeId`.

### 2.2 Standard: acceptable (high) (LF12-10-A: acceptable, high)

Session 2810, 64,722 tokens, 5 turns.

- The same events, but `Generator` is the literal `sshd` (the pid is lost), there is no `Outcome/Description` (so `ssh2` is lost), and the priority is not written.
- `TypeId` is `sshd-password`, a made-up label that at least names the event and its method.
- `Environment` is `stroom:meta('Environment')`, which returned nothing: an empty element.

**The model's review** (one turn, advice): **pass**, with one objection that is not blocking. The verdict is right.

- True: the priority is carried into no event, "the same for all 16 records", given once and attached to record 1. That is one objection for one cause, which is what was wanted.
- **No false objection about the year.** The summary says "Year-less times are left to Stroom as instructed". In LF12-10-A this same translation, in effect, was failed with eight blocking objections that were all false.
- Missed: the pid and `ssh2` are lost too (LF12-10-A's review saw these); the empty `Environment`.

`findings.json`: the review's summary and its one note. Nothing misleading. This is the clearest gain of the run: an approver is no longer shown eight errors on a sound draft.

Compared with LF12-10-A: the same grade and nearly the same draft, at about half the tokens.

### 2.3 Strict: acceptable (LF12-10-A: acceptable)

Session 2814, 164,841 tokens, 8 turns, one candidate, one review, passed.

- The same events. `Generator` is `sshd[4100]`; `Outcome/Description` is the whole message. Nothing is lost.
- **`TypeId` is `syslog-pri-38`**: the same fault as Lenient.
- `System/Name` is the literal `syslog` and `Environment` is the feed name.
- The time branch is chosen by whether the value contains a `T`, with no guard, which is adequate.

**The model's review** (one turn, gate): **pass**, no objections. The verdict is right.

- The summary is accurate: one event for each record, and "the full message is kept in Description. Year-less times take the arrival year, as the rules allow".
- **No false objection about the year**, where LF12-10-A's review failed this feed three times on nothing else.
- Missed: `syslog-pri-38` as a type id, which LF12-10-A's third review turn did notice; `Environment` holding the feed name.

`findings.json`: seven mechanical checks met with no findings, then the review's summary. QUALITY and RULES are met with nothing to say about the `TypeId`.

Compared with LF12-10-A: the same grade and the same `TypeId` fault, but the session ended at the first review instead of the third. The token count is about the same only because this session needed four attempts to produce a valid event before it passed.


## 3. WINDOWS_SECURITY

The input is the same as in LF12-10-A: 15 Windows Security events in one XML document, five each of 4624 (logon; events 1, 4, 7, 10, 13 at lines 3, 80, 157, 234, 311), 4688 (process creation; events 2, 5, 8, 11, 14 at lines 31, 108, 185, 262, 339) and 4634 (logoff; events 3, 6, 9, 12, 15 at lines 58, 135, 212, 289, 366). The times have seven fraction digits and carry their year.

The chain is `XSLTFilter` alone. The sample was the first seven events (record ids 1000 to 1006), repeated to make 15 corpus lines; events 8 to 15 are of the same three kinds and translate the same way (inferred). The reviewer was shown the same seven.

All three sessions write `Authenticate/Logon` and `Authenticate/Logoff` correctly, with `TypeId` the event id, the computer as `Device`, the workstation, address and port as `Client` on 4624, and the target user. An unknown event id is `Unexpected`. The time is right to the millisecond (`2026-09-21T09:15:00.123Z` for event 1), with the record's own year.

Common weaknesses: the time pattern requires exactly seven fraction digits (inferred); none uses `Authenticate/LogonType`; none keeps `EventRecordID`, `Task`, `Keywords` or `Level`.

### 3.1 Lenient: acceptable (low) (LF12-10-A: acceptable)

Session 2802, 238,974 tokens, 7 turns. The draft is from the exhaustion step (turn 7, `admit`), after five attempts that were not valid against the schema. It writes no `Unknown`.

- **Logons and logoffs are bare**: the action and the user, and for a logon the client. The logon type, domain, logon id (the only link between a logon and its logoff), logon process and authentication package are all dropped. There is no outcome.
- **Process creation is right as far as it goes**: `Command` is the image path, `Arguments` the command line, and `ProcessId` is the new process's (`0x1a01` on event 2, line 31). The parent process, the creator's process id, the subject's logon id and domain, and the elevation type are dropped.
- `System/Name` is the provider name, which is from the record; `Environment` is an empty element.

`findings.json`: three checks met, nothing said. CONFORMANCE passed the empty `Environment`.

Compared with LF12-10-A: A's Lenient kept everything about a logon in free text. B's keeps nothing about it.

### 3.2 Standard: poor (LF12-10-A: acceptable, low)

Session 2806, 258,916 tokens, 8 turns. The draft is from the exhaustion step (turn 7, `admit`), after five attempts that were not valid against the schema, three of them stuck at the same score.

- **Every process creation is a marked `Unknown`.** Events 2 and 5 (lines 31, 108), and events 8, 11 and 14 (inferred), are written as `<Unknown><Data Name="LearningFlowUnknown" Value="Windows Security EventID 4688 (process creation)"/></Unknown>` with the time, the computer and the subject user. The image, the command line, both process ids and the parent are gone. That is a third of the stream. The stylesheet does not even test for 4688: it falls to `xsl:otherwise`.
- This is not a kind the model cannot translate. The Lenient and Strict sessions of this run, and all three of LF12-10-A, wrote `Process/Execute` for it. The exhaustion step let this session give up on it.
- **Logons and logoffs are complete**, and the best of the three: `Success` true, and `Outcome/Description` reads `Logon type 2, domain CORP, logon ID 0x3e7a0, logon process User32, package Negotiate, workstation WS01, subject WS01$` (event 1, line 3). The logoff keeps its type, domain and logon id.
- `Environment` is the feed name.

It is graded poor because five of fifteen records lose everything that makes them worth collecting. The placeholders are honest, so nobody is misled, but the content is lost.

**The model's review** (one turn, advice): **fail**, two blocking objections. The verdict is right.

- True and blocking: events 2 and 5 hold "only a placeholder ... so what process ran, and from where, is not recorded", with the right cause ("the mapping for EventID 4688 is missing from the stylesheet's logic, so it falls to the otherwise branch"). It is one fault given twice.
- Trivial: `Success` true on a logoff "is an inference" (events 3 and 6). It is correctly not blocking.
- **No false objection about time.** The summary says the times are "rounded to milliseconds as Stroom does". In LF12-10-A every WINDOWS_SECURITY review claimed that the pattern and the output disagreed.
- Missed: `Environment` holding the feed name. Little else is wrong with the logons.
- The reviewer was not told what a marked `Unknown` is, and treated it as a loss. For an approver that is the right reading.

Under Standard the review is advice, so the draft stands.

`findings.json`: COMPILE, COMPLETENESS and CONFORMANCE are met with no findings, and the session is "scored 1.0". **Nothing mechanical says that two of the seven sample records are placeholders.** Only the model's review tells the approver. This is the most misleading silence in these nine sessions.

Compared with LF12-10-A: A's Standard wrote the creator's process id as the new process's; B's writes no process at all. B's logons are much better than A's. The review was accurate both times.

### 3.3 Strict: acceptable (low) (LF12-10-A: good)

Session 2815, 186,986 tokens, 7 turns, one candidate, one review, passed. The draft is from the transform step (turn 6).

- **Logons and logoffs are bare**: the action, the user, the client on a logon, and `Success` true. Logon type, domain, logon id, logon process and authentication package are dropped.
- **Process creation loses its image.** `Command` is the command line (`notepad.exe C:\Users\Public\notes.txt`), and `NewProcessName` (`C:\Windows\System32\notepad.exe`) is written nowhere. The process id is the right one (`0x1a01`). The parent, the creator's id, the subject's logon id and domain and the elevation type are dropped.
- `Environment` is the channel, `Security`: from the record, but not an environment.
- It has neither of the over-strict holds of LF12-10-A's Strict draft.

**The model's review** (one turn, gate): **pass**, seven objections, none blocking. The verdict is too lenient.

- Every objection is true. Five say the same thing of five records: the domain and the logon type are dropped (events 1, 3, 4, 6, 7). One says the image path and the parent process are dropped (event 2). One says `Process/Type` `Application` is hard-coded.
- The prompt says an objection is blocking where an event "loses what the record says". The review called these losses and then did not block on them. LF12-10-A's first Strict review of an almost identical candidate failed it on the same losses, and the redraft that followed produced the only draft I graded good.
- `Application` "added without support in the record" is the trivial objection that wrongly failed LF12-10-A's second turn. Here it is not blocking, which is right.
- **No false objection about time**: "time (ms, UTC)" is listed among the things that are right.
- Missed: the subject's logon id and domain, the elevation type and the creator's process id on a 4688; `Environment`; the record id.

So the gate passed a draft that is weaker than the one it refused in LF12-10-A. Where the line falls between a note and a blocking objection is not stable from one run to the next.

`findings.json`: the mechanical checks are met with no findings; then the review's summary and seven notes, five of them one note repeated. YIELD is met; as in LF12-10-A, I cannot tell from the pack whether it counted seven records or one document.

Compared with LF12-10-A: two grades' worth of detail lower, at 79% of the tokens. The whole difference is that A's review failed the first candidate and B's passed it.


## 4. Across the three feeds

### 4.1 How accurate was the model's review?

| Session | Verdict | Was the verdict right? | Blocking objections | LF12-10-A, same session |
|---|---|---|---|---|
| NETFILTER Standard | fail | yes | 7, all true (one fault: once as a whole, six times by record) | fail, right; 5 true, 1 false (year) |
| NETFILTER Strict | no review reached | | | fail three times; right, right, arguable |
| SYSLOG Standard | pass | yes | none | fail, **wrong**; 8 false (year) |
| SYSLOG Strict | pass | yes | none | fail three times, all **wrong**; 8 false each |
| WINDOWS_SECURITY Standard | fail | yes | 2, both true (one fault) | fail, right; 7 true |
| WINDOWS_SECURITY Strict | pass | **too lenient** | none, though seven true losses were listed | fail (right), fail (wrong), pass (right) |

Four of five verdicts are right and none rests on a false objection. In LF12-10-A, six of twelve were right.

**The times paragraph.**

- It stopped the false date objections completely: none in five reviews, against eight of twelve.
- It also stopped the misreading of the `format-date` pattern. The reviewer now says "rounded to milliseconds as Stroom does" and "time (ms, UTC)".
- Three of the five summaries spend a sentence telling the approver that the times are handled as the rules allow. That is harmless and arguably useful.
- It did not make the reviewer miss a real time fault in these sessions, because there was none to miss: every sample time is correct, the 5424 and Windows times keep their own year, and no draft cut one off. Whether the reviewer would now catch a dropped year has to be judged from the feeds whose drafts did that in LF12-10-A.
- The faults in time handling that do exist here are all latent (a fixed count of fraction digits, a two-digit day). No review mentioned them in either run. They cannot be seen in the events, only in the stylesheet and parser.

**What is still weak.**

1. **The line between a note and a blocking objection moves.** The same losses were blocking in LF12-10-A's WINDOWS_SECURITY Strict review and notes in LF12-10-B's. In LF12-10-A the reviewer was too harsh; here, once, it was too soft. I cannot tell from five reviews whether the new paragraph's "do not object" made it more lenient in general, or whether this is ordinary variation. The remedy is the same either way: define blocking by what is lost, not leave it to the reviewer's mood.
2. **It still ranks by record, not by weight.** The protocol lost on every NETFILTER record is its last objection.
3. **It still repeats one fault for each record** (six times in NETFILTER Standard, five in WINDOWS_SECURITY Strict). When it did give the fault once with a list of records, the system discarded it.
4. **It still reads what is there, not what is absent everywhere**, though less so: it saw the missing protocol this time, but not the type id made from a priority, the guard that cannot fire, or any `Environment`.

### 4.2 Did the mechanical checks mislead?

As in LF12-10-A, mainly by silence beside "scored 1.0".

- WINDOWS_SECURITY Standard: scored 1.0 with every process creation a placeholder, and no finding says so.
- NETFILTER Lenient, SYSLOG Lenient and Standard, WINDOWS_SECURITY Lenient: CONFORMANCE met with an empty `Environment`, and in NETFILTER Lenient an empty `System/Name` as well. Four of eight drafts have an empty required element.
- NETFILTER Standard: a true parser warning stored under COMPILE, with no line number and no consequence; and a message that two objections were "left out" which hides that they were the reviewer's best.
- NETFILTER Strict: a stop report that recommends more time for a session that was going in circles, and no findings at all for its five passed candidates.
- SYSLOG Strict and WINDOWS_SECURITY Strict: QUALITY and RULES met with nothing to say.

One thing is better: under Standard and Strict the approver of a SYSLOG draft is no longer shown eight false blocking objections first.

### 4.3 Compared with LF12-10-A

| Session | LF12-10-A | LF12-10-B | Tokens A | Tokens B |
|---|---|---|---|---|
| NETFILTER Lenient | poor | poor | 601,718 | 694,025 |
| NETFILTER Standard | poor | poor | 434,374 | 435,168 |
| NETFILTER Strict | acceptable (low) | parked | 1,638,525 | 2,145,215 |
| SYSLOG Lenient | good | acceptable (high) | 102,880 | 71,604 |
| SYSLOG Standard | acceptable (high) | acceptable (high) | 117,124 | 64,722 |
| SYSLOG Strict | acceptable | acceptable | 166,759 | 164,841 |
| WINDOWS_SECURITY Lenient | acceptable | acceptable (low) | 188,222 | 238,974 |
| WINDOWS_SECURITY Standard | acceptable (low) | poor | 179,623 | 258,916 |
| WINDOWS_SECURITY Strict | good | acceptable (low) | 238,134 | 186,986 |

- The reviews are clearly better. The drafts are not: none improved, four are the same, and five are worse or parked.
- The drafts were not expected to change. For these three feeds the input and the drafting prompts are the same in both runs, and the review can only change a draft by failing it under Strict. So the movement is variation between runs, with one exception.
- The exception is that the two good drafts of LF12-10-A were both made by something that did not happen this time. WINDOWS_SECURITY Strict was good because a review failed its first candidate; this time the review passed it. NETFILTER Strict was the best of its feed because three reviews failed it; this time it never reached one.
- **The same fault moves between presets.** The quoted packet's ports were Lenient's fault in A and are Standard's in B. The `TypeId` made from the priority was Strict's in A and is Lenient's and Strict's in B. The line 19 MTU defeats Strict's parser in both. These belong to the format and the prompts, not to a preset.
- The exhaustion step produced four of eight drafts here and none there. In WINDOWS_SECURITY it was reached because five attempts in a row were not valid against the schema.


## 5. What would help: LF12-10-A's section 5, confirmed, corrected and added to

**5.1 (times check) and 5.2 (yield).** Not tested by these feeds in either run.

**5.4 Stop spending tries that cannot succeed: confirmed, and now the most expensive fault in my feeds.**

- "Do not park a session that already has a translation that passed" would have turned NETFILTER Strict from nothing into a draft. It had five.
- Add: when a passed candidate is sent back, record in `turns.txt` and in the stop report which check sent it back and what it said. At present a 46-turn loop cannot be diagnosed from the pack.
- Add: stop when a round repeats the previous round's sequence of outcomes. Turns 19 to 24, 25 to 34 and 35 to 40 are near copies of one another.
- Correct the stop report: "Give it more time" is the wrong advice for a loop. It should say how many candidates passed and offer the best of them for review.

**5.5 Model review: the times paragraph is confirmed as a success. The rest stands, with three additions.**

- **Accept an objection about the translation as a whole.** The reviewer offered "one objection per fault, listing the records" unprompted, with record 0, and the system discarded it. Either allow record 0 for any category and keep the list of records, or ask for `records: [6, 7, 8, 9, 11, 19]` in the reply. Until then the message should say that an objection about the whole translation was dropped, and show its text.
- **Define blocking by what is lost**, as LF12-10-A proposed: who, what, to what, from where, when, and with what outcome. This run shows the need from the other side. A logon id, the image of a process and the protocol of a packet should block; a sequence number should not. Then the same draft gets the same verdict twice.
- **Tell the reviewer what a marked `Unknown` is** and ask it to say, for each kind written that way, whether the record looks translatable. It reached the right answer for WINDOWS_SECURITY without being told, but it should not have to guess.
- Still wanted, with fresh evidence: under Standard, one more try after a blocking objection of meaning. NETFILTER Standard is left with ports it is known to have wrong, and WINDOWS_SECURITY Standard with no process events, each one review turn away from a fix the reviewer had already described.
- Still wanted: show the reviewer the parser. The single-digit day and the line 19 bracket fault can only be seen there.

**5.6 System name and environment: confirmed again.** Eight drafts: `Environment` is empty in four, the feed name in three, and `Security` in one. `stroom:feed-name()`, `stroom:meta('Type')` and `stroom:meta('Environment')` all returned nothing while learning. Add: CONFORMANCE should refuse an empty required element, which would at least have forced a value.

**5.7 Automatic checks for lost information: confirmed, and one of them is now urgent.**

- **Placeholders from the exhaustion step.** Show the share of records written as `Unknown` beside the score, list the kinds, and do not report 1.0 for a draft that has any. WINDOWS_SECURITY Standard is the case. Add: before accepting a placeholder for a kind, the step should require at least the record's addresses, users and other parsed values to be carried in it as `Data`; NETFILTER Strict's placeholders drop even the addresses.
- **Field carriage.** "`PROTO` appears in no event" would again have caught the NETFILTER drafts under Lenient and Standard, and "`TargetLogonId` appears in no event" the WINDOWS_SECURITY ones under Lenient and Strict. It would also have done what the lenient WINDOWS_SECURITY Strict review did not.
- **The default case.** NETFILTER Standard's guard matches every prefix of the usual shape, as A's Strict draft's did.

**5.8 Schema and parser help: confirmed.**

- Schema: WINDOWS_SECURITY reached the exhaustion step under Lenient and Standard only because five attempts in a row were invalid, three of them at the same score. This is the cheapest feed of the three to translate, and it cost more tokens than in LF12-10-A.
- Parsers: the bracketed sub-record defeated a draft in both runs, each time in a different preset, and the trailing `MTU=1400` on line 19 defeated the one parser that tried to separate it. A worked example for `KEY=value` lists with a bracketed group, and the rule "values inside `[...]` belong to another packet", remain the fix.
- Add to the parser guidance: a syslog day may be padded with a second space.

**5.9 Presets and test data: one correction.** LF12-10-A's review said Strict "buys improvement at a high and unpredictable price". This run shows the improvement is as unpredictable as the price: Strict gave the best draft of two feeds in A and the worst result of two in B. Standard remains the best value, and would be better with one redraft after a blocking objection.

**New: one run of each session cannot rank the presets or measure a prompt change.** Five of nine grades moved with nothing changed that affects drafting. Before the next comparison, run each session three times and compare the spread, or fix what can be fixed (the sample, and the model's temperature if the provider allows it). The one change this run was meant to test, the times paragraph, could be judged only because its effect was total: eight false objections became none.
