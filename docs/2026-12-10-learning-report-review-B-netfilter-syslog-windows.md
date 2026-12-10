# LF12-10-A review B: NETFILTER, SYSLOG, WINDOWS_SECURITY

10 December 2026

Nine sessions: three feeds, each learned as XSLT by Claude Haiku under Lenient, Standard and Strict.
None was served. Each is judged from `corpus.jsonl` (what it wrote for the sample) and from the logic of `transform.xsl` and `parser.xml` against the whole `input.txt`.
Anything said about a record the sample did not hold is marked **inferred**.
Parser patterns were tried against every line with another regular expression engine, not with Data Splitter; those results are inferred too.

Grades follow section 1 of the LF18N review: **good** (a developer would change little), **acceptable** (meaning right, but information lost, a minor field wrong, or a fragile parser), **poor** (records lost, or an analyst would be misled).

Line numbers are lines of `input.txt`. For WINDOWS_SECURITY, "event N" is the Nth `<Event>` of the input, with its starting line.

## Summary

| Feed | Lenient | Standard | Strict |
|---|---|---|---|
| NETFILTER | **poor**: ports of the quoted packet written as the ICMP packet's own; everything but addresses, ports and TCP/UDP dropped | **poor**: addresses and ports right, but no protocol, no ICMP type, no UID, nothing else kept | **acceptable** (low): ICMP type/code, gateway and UID kept, but 14 of 26 events are `Send` by default, no protocol, hard-coded `Environment` |
| SYSLOG | **good** | **acceptable** (high): pid, priority and `ssh2` lost, `Environment` is `LF12` | **acceptable**: `TypeId` is `syslog-priority-38`, method lost |
| WINDOWS_SECURITY | **acceptable**: logons complete in free text; 4688 loses parent, creator and logon id | **acceptable** (low): creator's process id written as the new process's; logon type and domain dropped | **good**: everything kept; over-strict holds for unseen logon types and non-`.exe` images |

No draft came from the exhaustion step. NETFILTER Strict used `admit` for its first candidate (turns 9, 16 and 25 passed as `admit`) but its final stylesheet is turn 35, an ordinary transform; it writes no marked `Unknown`.
No session parked.

The model's review (12 review turns: one in each Standard session, three in each Strict session):

- It found the worst real fault in two sessions (WINDOWS_SECURITY Standard's wrong process id; the lost ICMP types, gateway and UIDs of NETFILTER) and its objections drove real improvements under Strict in NETFILTER and WINDOWS_SECURITY.
- It raised one false blocking objection in every review of a year-less timestamp: "the year and the zone are invented". It appears in 8 of 12 review turns, blocking in 7, and it is the **only** blocking objection in all four SYSLOG reviews. SYSLOG Strict failed its gate three times on nothing else.
- It misreads `stroom:format-date`: it takes the pattern for the output's form and reports that "the pattern and the output disagree" (SYSLOG Strict turn 2, every WINDOWS_SECURITY review).
- It never noticed that no NETFILTER candidate writes the transport protocol, and in turn 1 of NETFILTER Strict said the "protocols map correctly".
- It contradicts itself between turns (NETFILTER `FW-IN-PING-LIMIT`: "dropped" in turn 1, "not stated to be dropped, should not be guessed" in turn 3).

The mechanical checks said nothing at all in any of the nine sessions: every one is `met` with no finding, and every session is "scored 1.0".


## 1. NETFILTER

30 lines of kernel netfilter log from two firewalls: TCP, UDP, ICMP, ICMPv6, ESP and protocol 47; ICMP errors that quote the packet they are about in `[...]` (lines 6 to 9, 11, 19, 20, 26, 29, 30); a UID and GID on locally generated packets (lines 15, 23); a bridge (lines 16, 17); fragments (lines 24, 25).

The sample in all three sessions was 26 records: lines 1 to 24, 26 and 27. Lines 25 (`FRAG:185`, no ports), 28 (`PROTO=47`), 29 (ICMPv6 error quoting an ICMPv6 echo) and 30 (`PARAMETER=20`, `OPT (...)` inside the quoted packet) were not in it.

**All three parsers accept all 30 lines** (inferred, other engine). LF18N's Mapping parser lost lines 25 and 30; none of these does.

What a careful developer would write: one `Network` event per line; an action that follows only what the prefix states (`-DROP` is a deny; the rest are logged packets, whose fate the line does not give); source and destination address and port from the outer packet only; `TransportProtocol` for TCP and UDP and the protocol named for the rest; ICMP type and code, the quoted packet, interfaces, MAC, flags, UID and GID kept as `Data`; firewall host as `Device`.

### 1.1 Lenient: poor

Session 2234, 601,718 tokens, 11 turns. It passed at turn 8 and then again at turn 11 after three more attempts; `turns.txt` does not say why it went on.

- **The quoted packet's ports are written as the ICMP packet's own.** The parser's inner pattern `\s*(?:\[?(\w+)=(\S*)|[^\s=]+)` flattens the quoted packet into the same list as the outer one, and the stylesheet takes the first `SPT` and `DPT` it finds. An ICMP packet has none, so the first ones are the quoted packet's. Line 6, an ICMP port-unreachable from 192.0.2.53 to 203.0.113.2 about the flow 203.0.113.2:40112 to 192.0.2.53:53, is written as `Receive` from `192.0.2.53` port `40112` to `203.0.113.2` port `53`, with `Client/Port` 40112: ports that belong to the other packet, attached to the wrong ends. The same on lines 7, 8, 9, 11, 19 and 26, and on line 30 (ports 1194, inferred). An analyst searching for traffic to port 53 or 5432 finds ICMP errors.
- **Almost everything else is dropped.** ICMP type and code, `PROTO` for anything but TCP and UDP (ICMP, ICMPv6, ESP on line 27, 47 on line 28), interfaces, MAC, `PHYSIN`/`PHYSOUT`, `GATEWAY` (line 11), `MTU` (lines 9, 19), `UID`/`GID` (lines 15, 23), `MARK` (line 18), `SPI` (line 27), ICMP id and sequence (lines 12 to 14). There is no `Data`, no description. Lines 12 and 13 differ only in time; line 27 is a `Receive` from one address to another and nothing says it is ESP.
- The parser loses the TCP flags and `DF`/`MF` before the stylesheet sees them: a token without `=` matches the uncaptured alternative and becomes an empty `<data/>`. Line 21 (`URG PSH FIN`) and line 22 (no flags) are told apart only by the prefix.
- **Guessed verdicts.** `FW-IN-PING-LIMIT`, `FW-SCAN-XMAS` and `FW-SCAN-NULL` are `Deny`; `FW-FWD-NEW` is `Connect`. The lines state no verdict.
- An unlisted prefix is written as `skip:Unexpected`, which is right. The parser's `[A-Z0-9-]+` would drop a prefix with a lower-case letter, an underscore or a space before the stylesheet could do that (inferred).
- `Environment` is `LF12-10-A`, cut from the feed name. `Client` is the packet's source, which is reasonable.
- Time: `stroom:format-date($time, 'MMM dd HH:mm:ss', $zone)` with the zone from `ResolvedTimeZone`, UTC otherwise. This is the right way to do it. A single-digit day written `Oct  5` passes the parser but may not match `dd` (inferred, untested).
- Inferred for the unsampled lines: 25 is `Receive`, UDP, no ports; 28 is `Deny` with no protocol; 29 is `Receive` with no ports; 30 is `Receive` with ports 1194 that are not its own.

No model review under Lenient.

`findings.json`: COMPILE, COVERAGE, COMPLETENESS and CONFORMANCE all met, no findings, "scored 1.0". Misleading by silence: a completeness of 1 for a translation that keeps five fields of about twenty reads as "complete". Whatever it measures, it is not what the word says to an approver.

### 1.2 Standard: poor

Session 2235, 434,374 tokens, 12 turns. Passed at turn 7 and again at turn 11.

- The parser takes the header and keeps the rest as one `message`; the stylesheet reads `SRC`, `DST`, `SPT`, `DPT` from the text before the first `[`. So the addresses and ports are the outer packet's, and ICMP errors have no ports: correct, and better than Lenient.
- **That is all it writes.** No `TransportProtocol` on any event, so line 5 (UDP to 161) and line 1 (TCP to 22) are indistinguishable in kind, and nothing says lines 6 to 14 are ICMP. No ICMP type or code, no quoted packet, no gateway, MTU, UID, interfaces, MAC, flags. No `Client`. No `Data`.
- **Guessed verdicts**: `FW-DMZ-WEB` (line 18) is `Connect`, asserting a connection the line does not report; `FW-IN-PING-LIMIT` is `Deny`; the two scans are `Receive`.
- `System/Name` is the feed name `LF12-10-A-NETFILTER-EVENTS` and `Environment` is an **empty element** (`stroom:meta('Environment')` returns nothing).
- An unlisted prefix is `Unexpected`: right.
- Parser: `\w{3} \d{1,2}` allows one space only, so a traditional `Oct  5` line would fail in the parser and be lost with an error (inferred). `(\S+): \[` requires the kernel uptime stamp.
- Inferred: 25 `Receive` no ports, 28 `Deny`, 29 and 30 `Receive`; none with any detail.

It is graded poor rather than acceptable because the loss is not "to free text": the information is gone, on every record, and the one thing an analyst most needs after the addresses, the protocol, is among it.

**The model's review** (one turn, advice): verdict **fail**, six blocking objections. The verdict is right.

- True: `GATEWAY` and the quoted packet lost on line 11 (blocking); UID/GID lost on lines 15 and 23 (blocking); ICMP type/code lost on lines 8 and 19 with MTU (blocking), and on 6, 9, 20; `FW-DMZ-WEB` as `Connect` is a guess (line 18) and `MARK` lost; XMAS flags not carried (line 21); `PROTO` lost on every event (line 5); `PHYSIN`/`PHYSOUT` lost (line 16); fragment context lost (line 24).
- False: "TimeCreated adds a year and a UTC zone the record does not hold" (record 1, blocking). The year cannot come from the record, `stroom:format-date` supplies it from the stream, and the zone is read from the stream's metadata. Nothing better can be written.
- Misjudged weight: the loss of `PROTO` on all 26 events is listed as non-blocking, below the UID of two records.
- Missed: the empty `Environment` and the feed name as system name; no `Client`; interfaces and MAC dropped on every record; `FW-IN-PING-LIMIT` as `Deny` is as much a guess as `FW-DMZ-WEB`.

Under Standard the review is advice, so the draft stands as reviewed; nothing changed.

`findings.json`: the four mechanical checks met with no findings; the only content is the review. An empty `<Environment/>` passed CONFORMANCE.

### 1.3 Strict: acceptable (low)

Session 2241, 1,638,525 tokens, 36 turns, three candidates, three failed reviews; left awaiting review with "the reviewing model still objected after 3 reviews". The final stylesheet is turn 35 (a transform turn, not `admit`).

- Outer addresses and ports are right (the parser captures the outer `SRC`/`DST`; the stylesheet cuts the detail at ` [`).
- **Kept**, in `Network/*/Rule`: the prefix, then ICMP type and code, MTU, gateway, UID and GID, e.g. line 11 `FW-LAN-REDIRECT, ICMP type 5, code 1, gateway 10.20.0.253`. The UID is also written as `EventSource/User/Id` (998 on line 15, 1001 on line 23). `Rule` is the wrong home for packet details, but they survive and are searchable.
- **`Send` by default.** The action is `Deny` for `-DROP` and `-LIMIT`, `Connect` for `-NEW`, `Receive` for `-ND`, and `Send` for everything else. 14 of the 26 sample events are `Send`: every inbound ICMP error (lines 6 to 9, 19, 20, 26), the redirect (11), the echo (14), `FW-DMZ-WEB` (18), both scans (21, 22), the fragment (24) and ESP (27). An inbound XMAS probe written as `Send` reads as traffic the firewall sent or allowed.
- **The guard against unseen prefixes cannot fire.** `Unexpected` is written only when the prefix does not match `^FW6?-[A-Z]+(-[A-Z]+)*$`. Any new rule name of the same shape, `FW-IN-ACCEPT` or `FW-OUT-REJECT`, becomes a confident `Send`; `FW-FWD-DROP` becomes `Deny` by suffix. This is LF18N's "silent default" fault again.
- **No transport protocol on any event**, as in Standard. ESP (27) and protocol 47 (28, inferred) are not named.
- **Line 19 loses `MTU=1400`**: it follows the closing `]`, and the stylesheet reads only what precedes ` [`. Line 9's MTU precedes the bracket and is kept.
- Dropped everywhere: the quoted packet, interfaces, MAC, `PHYSIN`/`PHYSOUT` (the parser matches and discards them), length, flags, ICMP id and sequence, `MARK`, `SPI`, `PARAMETER` (line 30, inferred), `FRAG:185` (line 25, inferred).
- `Environment` is the literal `LF12-10-A` and `System/Name` the literal `NETFILTER`, hard-coded in the stylesheet.
- Parser: `(?:PHYSIN=\S* PHYSOUT=\S* )?` needs both; a line with `PHYSIN` alone would fail and be lost (inferred).
- Inferred: 25 `Send`, rule `FW-IN-FRAG`; 28 `Deny`; 29 `Send`, `ICMP type 1, code 1`; 30 `Send`, `ICMP type 12, code 0`.

**The model's review** (three turns, gate): **fail** each time. Each verdict is right; the reasons are a mixture.

Turn 1, on candidate 1 (from `admit`; that stylesheet is not in the pack, so its claims are unverified):
- Probably true: `-DROP` records written as `Receive` (15, 16, 17); `FW-IN-PING-LIMIT` and the redirect written as `Unknown` placeholders (11, 12, 13); ICMP types lost (6, 8, 9, 19, 20); interfaces and MAC dropped.
- False: the invented year (record 1, blocking). And its summary says "addresses, ports and protocols map correctly" although no candidate in this session is known to write a protocol and the final one does not.
- Questionable: `FW-FWD-NEW` "written as Permit asserts an outcome" is fair; but it also says `FW-IN-PING-LIMIT` "means the echo request was rate-limited and dropped", which is itself a guess.

Turn 2, on candidate 2:
- True: `FW-IN-PING-LIMIT` typed `Send` (12, 13); UID/GID dropped (15, 23); gateway dropped (11); ICMP type, code and MTU dropped (19, 6 to 9, 20); XMAS flags not carried (21); interfaces and `MARK` dropped (4, 18); `Environment` is a constant no record holds.
- False: the invented year and `Z` again (blocking).
- Trivial: `-ND` as `Receive` "is a guess" (10); the direction is in the prefix (`FW6-IN-ND`).

Turn 3, on the final candidate:
- True: MTU lost on line 19, with the right cause (blocking, a good catch); hard-coded `Environment` (true, though blocking is harsh for a field the schema requires and the feed cannot supply); scans fall to `Send` (21, 22); interfaces, MAC and length dropped; ICMP id and sequence dropped (13).
- False or inconsistent: `Deny` from `-LIMIT` "should not be guessed" (12), after turn 1 demanded exactly that meaning. The year, now non-blocking.
- Missed in all three turns: **no transport protocol**; that the default is `Send` for 14 events, not only the two scans, and that inbound ICMP is "sent"; that the `Unexpected` guard matches every prefix of the usual shape; the quoted packets; `Rule` used as a container.

What the failures changed: candidate 1 had `Unknown` placeholders and no ICMP detail; candidate 2 removed the placeholders but defaulted to `Send` and still dropped ICMP detail and UIDs; candidate 3 added ICMP type and code, MTU, gateway, UID and GID, the `User`, and `Deny` for `-LIMIT`. So the review made this the best of the three NETFILTER drafts. It did so in 36 turns and 1.6 million tokens (confirmed), about four times Standard, with the unsatisfiable year objection blocking in two of three turns, and the gate could never have been passed while that objection was being raised.

`findings.json`: COMPILE, COVERAGE, COMPLETENESS, YIELD, CONFORMANCE, QUALITY and RULES all met, no findings. QUALITY ("extraction quality") met without comment on a translation with no protocol; nothing flagged the literal `LF12-10-A` or the default branch. The `LITERALS` and `MARKERS` checks, which exist for exactly those two faults, are not among the checks reported. The times gate passed because the stream's year makes these 2026.


## 2. SYSLOG

20 lines of `sshd` password logons from two hosts, alternating RFC 3164 (`<38>Sep 21 09:15:00 gate01 sshd[4100]: ...`, odd lines) and RFC 5424 (`<86>1 2026-09-21T09:15:02.000Z gate02.example.org sshd 4101 - - ...`, even lines). 15 accepted, 5 failed (lines 4, 8, 12, 16, 20).
The sample was lines 1 to 16; lines 17 to 20 have the same two shapes and translate the same way (inferred).

All three sessions chose the right design: a parser with one expression per syslog form that keeps the message whole, and a stylesheet that recognises the message and writes `Unexpected` for any other. All three write `Authenticate/Logon` with the user, the gateway as `Device`, the client address and port, and `Success` true or false correctly on all 16 sample records. Times are right for both forms.

Common weaknesses:
- The RFC 5424 time pattern `yyyy-MM-dd'T'HH:mm:ss.SSSX` requires exactly three fraction digits; a sender that writes none or six would fail (inferred).
- The RFC 5424 expression takes structured data as `(\S+)`; real structured data with a space in it (`[id a="b" c="d"]`) would be cut wrongly (inferred).
- `Failed password for invalid user x from ...` does not match and would be `Unexpected`: the right behaviour for an unseen message.
- `Environment` is invented from the feed name in three different ways.

### 2.1 Lenient: good

Session 2240, 102,880 tokens, 6 turns.

- `Generator` is `sshd[4100]`; `Outcome/Description` is the whole message with the priority: `Accepted password for alice from 10.0.0.5 port 51022 ssh2 (syslog priority 38)`. Nothing is lost.
- `TypeId` is the made-up label `sshd-password-authentication`; harmless.
- `System/Name` and `Environment` are both the feed name `LF12-10-A-SYSLOG-EVENTS`.
- The 5424 message id and structured data are parsed and not written; both are `-` in every line.

`findings.json`: four checks met, nothing said, nothing misleading.

### 2.2 Standard: acceptable (high)

Session 2248, 117,124 tokens, 7 turns.

- Same events, but `Generator` is `sshd` (pid lost), `Outcome/Description` is `Accepted password` or `Failed password` (the `ssh2` token lost), and the priority is not written.
- `Environment` is `LF12`: `substring-before($feed, '-')`, a fragment of the feed name that means nothing.
- The 3164 expression requires `[pid]`; a line from a program that logs no pid (`kernel:`, `sudo:`) would fail in the parser and be lost (inferred). Lenient and Strict make it optional.

**The model's review** (one turn, advice): **fail**, with eight blocking objections that are one objection eight times: the year and zone of records 1, 3, 5, ... 15 are "invented".

- False: all eight. The stylesheet does what Stroom provides for a year-less time. The verdict is therefore wrong: this draft should have passed with advice.
- True, and correctly non-blocking: pid, priority and `ssh2` are not carried.
- Missed: `Environment` `LF12`.

`findings.json`: the eight false objections are what the approver is shown first, as blocking. That is the most misleading thing in this feed: a sound draft presented with eight errors.

### 2.3 Strict: acceptable

Session 2246, 166,759 tokens, 11 turns, three candidates, three failed reviews; left "still objected after 3 reviews". Final stylesheet is turn 10, a transform turn.

- Same events. `Generator` is `sshd[4100]`. The pattern is anchored at `ssh2$`, so it is the strictest of the three about unseen messages.
- **`TypeId` is `syslog-priority-38`** (86, 85 on the 5424 lines): a severity and facility number where an event type belongs. It splits one kind of event across three type ids, and failed logons on gate02 (85) get a type id of their own.
- There is no `Outcome/Description`; the method (`password`) and protocol (`ssh2`) are written nowhere.
- `Environment` is `LF12-10-A`, cut from the feed name.

**The model's review** (three turns, gate): **fail** three times, each time with the same eight blocking objections about the year and zone and no other blocking objection.

- False: every blocking objection, in all three turns. The gate was never going to pass, and the drafting model, rightly, did not change the time.
- Wrong in fact: turn 2 says "the stylesheet's BSD branch formats to 'MMM dd HH:mm:ss', which is not an ISO value, so the event does not match the translation". The pattern is the form of the input, not the output.
- True: turn 3's remark that `syslog-priority-38` is not an event type (non-blocking; it deserved more).
- Missed: the method lost; `Environment`.

Two redrafts (turns 7, 8 and 10) were spent on a false objection. The pack holds only the last stylesheet, so whether the earlier candidates were better cannot be shown, but the final one is the weakest of the three SYSLOG drafts and the only one with the `TypeId` fault, which the review itself objected to only in its last turn.

`findings.json`: seven mechanical checks met, no findings; then eight false blocking objections. Misleading, as in Standard.


## 3. WINDOWS_SECURITY

15 Windows Security events in one XML document: five each of 4624 (logon; events 1, 4, 7, 10, 13 at lines 3, 80, 157, 234, 311), 4688 (process creation; events 2, 5, 8, 11, 14 at lines 31, 108, 185, 262, 339) and 4634 (logoff; events 3, 6, 9, 12, 15 at lines 58, 135, 212, 289, 366). Logon type is 2 on every 4624 and 3 on every 4634. Times have seven fraction digits.

The chain is `XSLTFilter` alone. The sample was all 15 events, one per record.

All three sessions write `Authenticate/Logon`, `Authenticate/Logoff` and `Process/Execute` correctly, with `TypeId` the event id, the computer as `Device`, the workstation, address and port as `Client` on 4624, the target user for logon and logoff and the subject user for process creation. An unknown event id is `Unexpected`. The time is right to the millisecond, which is all the schema's use of it holds.

Common weaknesses:
- The time pattern requires exactly seven fraction digits (inferred to fail on any other count).
- None writes `Authenticate/LogonType`, which the schema has and LF18N's XSLT draft used.
- None writes `EventRecordID` except Lenient's logons; `Task`, `Keywords`, `Level`, `Opcode` and the provider GUID are dropped by all.
- None writes an `Outcome/Success`; 4624 and 4634 are successes by definition, so this is a small omission.

### 3.1 Lenient: acceptable

Session 2245, 188,222 tokens, 6 turns.

- Logon and logoff keep everything, in `Outcome/Description`: `Success; LogonType 2; LogonProcessName User32; AuthenticationPackageName Negotiate; TargetLogonId 0x3e7a0; TargetDomainName CORP; SubjectUserName WS01$; EventRecordID 1000` (event 1, line 3). The logon type is a bare number in free text.
- **Process creation keeps only the image, the command line and the new process id** (`0x1a01` on event 2, line 31: correct). `ParentProcessName`, the creator's `ProcessId`, `SubjectLogonId`, `SubjectDomainName` and `TokenElevationType` are dropped. The parent process is the first thing an analyst asks of a 4688.
- `Process/Type` is `Application` for every 4688; reasonable.
- `Environment` is the feed name. `Client` is written when either a workstation or an address is present.
- Any logon type is accepted and written as its number: nothing guessed, nothing held.

`findings.json`: three checks met, nothing said.

### 3.2 Standard: acceptable (low)

Session 2249, 179,623 tokens, 7 turns.

- **The wrong process id.** `Process/ProcessId` is taken from `ProcessId`, which in a 4688 is the creating process; `NewProcessId` is dropped. Event 2 (line 31) says notepad.exe has process id `0x801`; it is `0x1a01`, and `0x801` is explorer.exe. The same on events 5, 8, 11 and 14.
- **Logon and logoff are bare**: `Authenticate/Action` and the user, nothing else. Logon type, domain, logon id (the only link between a logon and its logoff), logon process and authentication package are all dropped.
- 4688 also drops the parent process name, subject logon id and elevation type.
- `Environment` is the channel, `Security`: from the record, but not an environment.

**The model's review** (one turn, advice): **fail**, seven blocking objections. The verdict is right.

- True: the creator's process id written as the new process's, with `NewProcessId` dropped (events 2 and 5, blocking). This is the best single catch in the nine sessions: a wrong value that every mechanical check passed. Logon type and domain dropped (events 1, 3, 4, 6, 7, blocking). `ParentProcessName` and `SubjectDomainName` not carried.
- Trivial and wrong in its reasoning: the time "is cut to milliseconds ... the stylesheet's pattern asks for 7 digits, so output and stylesheet disagree".
- Missed: the logon id; `Environment` as `Security`.
- It was shown seven of the 15 records ("all seven records" in the Strict session's turn 2 confirms the cut), which here cost nothing because the kinds repeat.

Advice only, so the draft stands with the wrong process id. An approver who reads the first finding will see it.

`findings.json`: the mechanical checks met with no findings; CONFORMANCE cannot tell one hexadecimal id from another. The review's findings are accurate and in a useful order.

### 3.3 Strict: good

Session 2247, 238,134 tokens, 12 turns, three candidates; reviews failed, failed, **passed**. The only one of my nine sessions whose review passed.

- Everything the records hold in `EventData` reaches the event. Logon (event 1): `LogonType 2 (Interactive); SubjectUserName WS01$; TargetDomainName CORP; TargetLogonId 0x3e7a0; WorkstationName WS01; IpAddress 10.0.1.20; IpPort 49152; LogonProcessName User32; AuthenticationPackageName Negotiate`. Process (event 2): the right `ProcessId` `0x1a01`, and `SubjectUserName bob; SubjectDomainName CORP; SubjectLogonId 0x3e7a1; ParentProcessName C:\Windows\explorer.exe; CreatorProcessId 0x801; TokenElevationType %%1938`.
- Two things a developer would change:
  - **A logon type other than 2 or 3 holds the record** (`Unknown LogonType ...`). Windows logon types are a short published set, and 5 (service), 7 (unlock), 10 (remote interactive) and 11 (cached) are in every real Security log. As written, the first real stream would stop on them. Holding is safer than guessing, but here the full table is known.
  - **A 4688 whose image does not end `.exe` holds the record** (`Process image with no recognised type`). This was added to answer the review (below) and is a regression: the event is a process creation whatever the file is called.
- `Outcome/Description` is used as the place for everything, none of which is an outcome. `Environment` is `Security`. `EventRecordID` is not kept.

**The model's review** (three turns, gate):

Turn 1, **fail**, rightly:
- True and worth blocking: logon type and domain dropped from every logon and logoff (events 1, 3, 4, 6, 7); parent process and creator id dropped (event 2). Also true: subject user, logon id, authentication package, subject domain and elevation type dropped.
- Trivial: `Type` `Application` "is a guessed classification"; time cut to milliseconds.

Turn 2, **fail**, wrongly:
- The only blocking objection is that `Process/Type` `Application` "asserts a fact the record does not hold" (events 2 and 5). The schema asks the author to classify the process; a 4688 for notepad.exe is an application. This is style, which the prompt says is not blocking.
- True, non-blocking: `EventRecordID`, `Task`, `Keywords` and `Opcode` are carried nowhere. Never fixed, and not mentioned again in turn 3.
- Wrong in fact: "the pattern asks for seven fractional digits, but the shown events have three ... check which one the engine actually produced".

Turn 3, **pass**, rightly; two non-blocking notes, the milliseconds again and `Application` "inferred from the .exe suffix".
- Missed: the two over-strict holds (one of which its own turn 2 caused); `Authenticate/LogonType` unused; `Environment`; the record id it had asked for in turn 2.

What the failures changed: turn 1 turned a bare translation, much like Standard's, into a complete one; that is the review working as designed. Turn 2 cost three more turns and made the stylesheet slightly worse.

`findings.json`: mechanical checks met with no findings; the review's summary and two notes follow, both trivial. YIELD is met: with no Data Splitter I cannot tell from this pack whether it counted 15 records or one document. If it counted one, then 15 events from "one record" passes at any threshold and the gate tests nothing here; it could not have noticed a 4688 that wrote no event.


## 4. Across the three feeds

### 4.1 How accurate was the model's review?

| Session | Verdict | Was the verdict right? | Blocking objections |
|---|---|---|---|
| NETFILTER Standard | fail | yes | 5 true, 1 false (year) |
| NETFILTER Strict 1 | fail | yes (unverified detail) | 8 plausible, 1 false (year) |
| NETFILTER Strict 2 | fail | yes | 5 true, 1 false (year) |
| NETFILTER Strict 3 | fail | arguable | 1 true (MTU), 1 harsh (Environment) |
| SYSLOG Standard | fail | **no** | 8 false (year), none true |
| SYSLOG Strict 1, 2, 3 | fail ×3 | **no** ×3 | 8 false each time, none true |
| WINDOWS_SECURITY Standard | fail | yes | 7 true |
| WINDOWS_SECURITY Strict 1 | fail | yes | 6 true |
| WINDOWS_SECURITY Strict 2 | fail | **no** | 2 false (`Application`) |
| WINDOWS_SECURITY Strict 3 | pass | yes | none |

Six of 12 verdicts right, one arguable, five wrong: all four SYSLOG verdicts, for the year, and WINDOWS_SECURITY Strict turn 2, for `Application`.

Its strengths: it reads values against values. It caught a process id taken from the wrong field, an MTU lost because it sits after a bracket, ports and gateways dropped, and it named the cause in the stylesheet more than once.

Its weaknesses:
1. **It treats anything the record does not literally hold as invented**: the year, the zone, the `Z`, a schema classification. The prompt's "no value the record does not hold" and "the time is the record's own time, whole and correct" invite this.
2. **It does not know Stroom.** It reads the `format-date` pattern as an output format and does not know the year comes from the stream.
3. **"Loses what the record says" makes every dropped field blocking**, so two UIDs outrank the protocol of every record, and the reviewer has no notion of which fields matter.
4. **It has no memory across turns.** It reverses itself on `-LIMIT`, forgets the record id it asked for, and repeats a blocking objection the drafter has (rightly) declined twice.
5. **It repeats one fault per record.** Eight objections for one cause fill the approver's view and the 20-objection limit.
6. **It reads what is there, not what is absent everywhere.** No review noticed the missing protocol in NETFILTER, the unused `LogonType`, or a guard that cannot fire.

### 4.2 Did the mechanical checks mislead?

Not by what they said: by saying nothing, 9 times out of 9, beside "scored 1.0".

- COMPLETENESS 1 on NETFILTER Lenient and Standard, which keep a quarter of each record at best.
- CONFORMANCE met on an empty `<Environment/>` (NETFILTER Standard).
- QUALITY met with no finding on NETFILTER Strict.
- Nothing flagged a literal `LF12-10-A` (NETFILTER Strict), a default branch reached by 14 of 26 records (NETFILTER Strict), or quoted-packet values used as the packet's own (NETFILTER Lenient).
- Under Standard and Strict the approver sees the review's blocking objections first. For SYSLOG those are eight false ones and nothing else.

### 4.3 Known issues: confirm or correct

- **Strict's yield gate with no Data Splitter**: neither confirmed nor contradicted here. WINDOWS_SECURITY Strict passed YIELD, as it would under either way of counting. `corpus.jsonl` does cut the document into 15 records, so the sample is not the problem; the gate's count may be.
- **CSV header counted as a record**: not applicable to these feeds.
- **The 365-day times gate**: not triggered here; all three feeds resolve to September or October 2026. Note that NETFILTER and SYSLOG pass only because the year is taken from the stream; a stream replayed a year later would move every year-less time with it.
- **NETFILTER Strict took 1.6M tokens**: confirmed (1,638,525; 36 turns). About a third of the turns after the first review were spent while an unsatisfiable objection was blocking.


## 5. What would have helped

In rough order of value for these nine sessions.

### 5.1 Tell the reviewer (and the drafter) how Stroom handles time

Evidence: 8 of 12 review turns; all four SYSLOG verdicts; two wasted redrafts in SYSLOG Strict.

- In `REVIEW`, replace "the time is the record's own time, whole and correct" with the facts: `stroom:format-date(value, pattern, zone)` takes the pattern of the **input**; it always writes ISO 8601 in UTC to the millisecond; where the record has no year it takes it from the stream's received time; where the record has no zone, the stream's resolved zone is the right source. Then: "do not object to a year or zone supplied this way, or to precision beyond the millisecond".
- Better, take it out of the model's hands: a mechanical TIMES finding can state "year supplied from the stream on N records; zone from ResolvedTimeZone" as a plain note for the approver, which is the true residue of the reviewer's worry.

### 5.2 Settle `System/Name` and `Environment` outside the model

Evidence: nine sessions, eight different answers: `LF12-10-A` cut from the feed name (twice), the same hard-coded, `LF12`, the whole feed name (twice), an empty element, and `Security` (twice).

The schema requires both and no feed supplies an environment. Give the Learning Flow document a system name and environment (or name the metadata keys), pass them to the stylesheet as parameters, and say so in the transform prompt. Then let the review and LITERALS treat any other source as a fault. Until then the reviewer should be told the field is not the feed's to supply, so that it is not a blocking "invented".

### 5.3 A field-carriage check: what of each record reached the event

Evidence: NETFILTER Lenient and Standard at "completeness 1"; WINDOWS_SECURITY Standard's bare logons; no protocol in any NETFILTER draft; three sessions rescued only by the model's review, at 2 to 4 times the tokens.

For each record, list the parsed values (or `name=value` tokens of a kept message) that appear nowhere in its events. Report the fields lost on every record first ("`PROTO` reaches no event in 26 of 26 records"). As advice under Standard, and fed back to the drafter as a shortfall before any model review. This is cheap, deterministic, and would have done most of what the review did in NETFILTER and WINDOWS_SECURITY. It also answers weakness 6 above, which the model's review cannot.

Pair it with a prompt rule the drafts plainly lacked: **"what has no element of its own goes in `Data` (name and value), not dropped"**. Only WINDOWS_SECURITY Lenient and Strict and SYSLOG Lenient kept leftovers at all, and all three used `Outcome/Description` to do it.

### 5.4 A default-branch check

Evidence: NETFILTER Strict, where `xsl:otherwise` writes `Send` for 14 of 26 sample records and the `Unexpected` guard matches any prefix; LF18N's NETFILTER XSLT did the same with `Receive`.

Run MARKERS (it exists; it is not among the checks these Strict sessions report) or add to it: mutate the classifying value of each sample record to one the sample never held and require a marker, not an event. `FW-IN-ZZZ` through NETFILTER Strict yields a confident `Send`; through Lenient and Standard it yields `Unexpected`. Likewise run LITERALS under Strict: it would have caught `LF12-10-A` and `NETFILTER` in the same stylesheet.

### 5.5 Domain guidance for netfilter-like logs

Evidence: three sessions, three different verdict tables for the same prefixes (`FW-DMZ-WEB` is `Receive`, `Connect` and `Send`; the scans are `Deny`, `Receive` and `Send`); the reviewer changed its own mind.

- A general rule in the transform prompt: "a label an administrator chose (a rule name, a log prefix) states a verdict only where it says so in a standard word (`DROP`, `REJECT`, `ACCEPT`, `DENY`). Otherwise write the neutral action and keep the label; do not infer a verdict from the rest of the name." And name the neutral action for a logged packet, so that three drafts do not pick three.
- For bracketed or quoted sub-records: "values inside `[...]` belong to another packet; never use them to fill the outer packet's fields; keep them as a named group". Lenient's wrong ports are precisely this.
- Parser support: a built-in or documented Data Splitter recipe for `KEY=value` lists that keeps bare flags (`DF`, `SYN`) as named flags and nests a bracketed group, so each session does not reinvent it. Lenient needed 425 shortfalls to get its parser accepted and still lost the flags; Standard and Strict gave up and parsed the message in XPath with `replace()`, which is where the line 19 MTU was lost.

### 5.6 Make the review's verdict harder to get wrong

- **Blocking must mean false, or loss of something that changes the event's meaning.** Today "loses what the record says" makes a dropped sequence number as blocking as a wrong process id. Give the reviewer the short list that matters (who, what, to what, from where, when, outcome) and make everything else non-blocking by rule.
- **One objection per cause.** "Applies to records 1, 3, 5, ..., 15" as one objection with a list. SYSLOG's reviews are eight copies of one sentence.
- **Give later turns the earlier turns' objections and what the drafter did with each**, and forbid raising as blocking an objection that was blocking before and is unchanged unless the reviewer can say what should be written instead. An objection with no possible remedy ("the record has no year") should never gate. This alone would have passed SYSLOG Strict on turn 1 and saved NETFILTER Strict at least one cycle.
- **Under Strict, do not let a fail on turn N make the draft worse**: keep the candidate with the fewest true blocking objections, not the last. WINDOWS_SECURITY Strict's `.exe` hold and SYSLOG Strict's `TypeId` both arrived in redrafts made to satisfy a review.
- **Ask one question the review never asked itself**: "name any field present on most records that appears in no event". (5.3 does this mechanically; the prompt line is the cheap version.)

### 5.7 Published code sets

Evidence: WINDOWS_SECURITY Strict holds any logon type but 2 and 3; none of the three uses `Authenticate/LogonType`.

As LF18N recommended: for a field whose values are a published set (Windows logon types, event ids, ICMP types, IP protocol numbers), allow the table beyond the sample and mark the rows as "not seen in the sample" for the approver. And show the drafter the schema's enumerations for the element it is filling: `LogonType` exists and was not found.

### 5.8 Run the learned parser over the whole stream before review

All three NETFILTER parsers accept all 30 lines this time, but that is luck, not a check: the sample still leaves out the four hardest lines (25, 28, 29, 30), and Lenient's fault on line 30 and Strict's on line 19 are of the same family. Run parser and stylesheet over every record of the held stream, and show the reviewer at least one of each kind the sample did not hold. The review code already has a budget for records beyond the sample; no NETFILTER review cited one, so either none was shown or the kind test (`TargetChecks.kindOf`) saw nothing new in them.

### 5.9 Presets

- **Lenient** produced the best SYSLOG draft and the worst NETFILTER draft. With no field-carriage check and no review, it has nothing that reads for loss. 5.3 as advice under Lenient would cost nothing.
- **Standard** is the best value here: one review, as advice, at roughly Lenient's cost, and its findings were accurate on two of three feeds. Its weakness is that a true blocking objection changes nothing: WINDOWS_SECURITY Standard is left with a known wrong process id. One redraft on a blocking objection of category `meaning` or `invented` (not `lost`, not time) would have fixed it.
- **Strict** as it stands buys improvement at a high and unpredictable price (NETFILTER: 3.8 times Standard's tokens) and cannot pass a year-less feed at all. With 5.1 and the "no remedy, no gate" rule of 5.6 it would have passed SYSLOG at once and probably NETFILTER on its third candidate.
