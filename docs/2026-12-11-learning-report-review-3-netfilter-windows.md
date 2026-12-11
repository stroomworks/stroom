# LF12-11 review 3: NETFILTER and WINDOWS_SECURITY (runs A, B and C)

11 December 2026

## Summary

| Feed and run | Lenient | Standard | Strict |
|---|---|---|---|
| NETFILTER A | **poor**, transform draft (round 2), scored 1.0. ICMP errors carry the quoted packet's ports; scans and `FW-DMZ-WEB` are `Send` | **poor**, keepBest fallback of an `admit` draft, scored 0.61. 28 of 30 records are bare `Unknown` placeholders | **acceptable**, transform draft after three failed reviews, scored 1.0. Right actions, ports and protocol; ESP and protocol 47 unnamed, gateway lost |
| NETFILTER B | **poor**, `admit` draft, scored 1.0. Every record is `Connect`, drops included; no protocol | **poor**, keepBest fallback of an `admit` draft, scored 0.67. Drops are right; 18 of 30 are bare `Unknown`s | **acceptable (low)**, transform draft (edit after review), scored 0.97. Nothing false, almost nothing lost, but a `Network` event with no action and every field as `Data` |
| NETFILTER C | **poor**, `admit` draft, scored 1.0. Every record is an `Alert` with a field dump; ICMP errors state wrong ports | **poor**, `admit` draft, scored 1.0. Every TCP and UDP record is `Connect`, drops and scans included | **poor**, keepBest fallback of an `admit` draft, scored 0.81. Drops are right; ICMP errors have wrong ports; 10 of 30 are bare `Unknown`s |
| WINDOWS_SECURITY A | **acceptable (high)**, transform draft, 1.0. Everything kept, but in free text | **acceptable (high)**, `admit` draft with no `Unknown`s, 1.0 | **acceptable**, transform draft after two failed reviews, 1.0. Process creation loses its parent and context |
| WINDOWS_SECURITY B | **poor**, `admit` draft, 0.92. Every process creation is a bare `Unknown`; logons are bare | **acceptable (high)**, `admit` draft with no `Unknown`s, 1.0 | **acceptable (high)**, transform draft, 1.0 |
| WINDOWS_SECURITY C | **acceptable (high)**, transform draft, 1.0 | **acceptable (high)**, transform draft, 1.0 | **acceptable (high)**, transform draft, 1.0 |

All 18 sessions drafted; none parked or was abandoned.
Three drafts are keepBest fallbacks (NETFILTER A Standard, B Standard and C Strict).
Six more came from the exhaustion step and passed in their own right (NETFILTER B Lenient, C Lenient, C Standard; WINDOWS_SECURITY A Standard, B Lenient, B Standard); only one of those six, WINDOWS_SECURITY B Lenient, writes `Unknown`s.

The five most important findings:

1. **The score does not track quality for NETFILTER.** Five NETFILTER drafts score 1.0; four of them are poor and one is acceptable. The 1.0 for C Standard belongs to a draft that writes every dropped TCP and UDP packet as a connection. The low scores for A Standard and B Standard were caused by the one thing those stylesheets do right: they mark a prefix they were not written for as `Unexpected`.
2. **A keepBest fallback is not worth approving in any of the three cases here.** Each is the first round's exhaustion-step answer, and between a third and nearly all of its records are placeholders that keep the time, the firewall and the prefix and nothing else. The decision line says the Completeness gate failed but not that most of the draft is placeholders.
3. **The decision line leaves out a failed review when the draft is not a fallback.** NETFILTER C Standard reads "Awaiting review, scored 1.0" although the reviewing model failed it twice with blocking objections still open. Nor does the line explain a score below 1 that is not a fallback (0.97 and 0.92).
4. **The new Gaps check is useful but has three blind spots.** It reports placeholders and empty `Environment` accurately. It cannot see inside Windows `EventData` or inside a NETFILTER record the parser left as one string, it is satisfied by a dump of every field or by free text, and it has no rule for a denial written as a connection.
5. **WINDOWS_SECURITY is stable and NETFILTER is not.** Eight of nine Windows drafts are the same translation with small differences. The nine NETFILTER drafts are nine different designs, and no preset produced the same quality, or even the same kind of fault, three times.


## How this was judged

Each draft is judged from `corpus.jsonl` (what it wrote for the sample) and from the logic of `transform.xsl` and `parser.xml` against the whole `input.txt`.
Nothing was served.
Anything said about a record the sample did not hold is marked **inferred**.
Parser patterns were read, not run.

Grades follow section 1 of the LF18N review: **good** (a developer would change little), **acceptable** (the meaning is right, but information is lost to free text or a minor field is wrong), **poor** (records are lost, or an analyst would be misled).

**Times.** Every event in every sample of all 18 drafts was compared with its record by script.
All are right: NETFILTER `Oct 19 09:00:03` becomes `2026-10-19T09:00:03.000Z` (the year from the stream, the zone defaulting to UTC because the record states none), and Windows `2026-09-21T09:15:00.1234567Z` becomes `2026-09-21T09:15:00.123Z`.
All 18 use `stroom:format-date` with the resolved zone, which is the right way to do it.

**Outcomes.** Neither stream holds a record that says something failed in the sense of `Success` false: Windows has only successful logons (4624), logoffs (4634) and process creations (4688), and the NETFILTER equivalent is a drop, which belongs in `Network/Deny`.
So the Gaps rule "failures written without `Success` false" was never exercised by these feeds.

Line numbers are lines of `input.txt`.
For WINDOWS_SECURITY a record is named by its `EventRecordID` and the line its `<Event>` starts on.


## 1. NETFILTER

The input is the same 30 lines as in LF12-10-B: kernel netfilter log from two firewalls, with ICMP errors that quote the packet they are about in `[...]` (lines 6 to 9, 11, 19, 20, 26, 29, 30), a UID and GID on locally generated packets (lines 15, 23), a bridge (lines 16, 17), fragments (lines 24, 25), ESP (line 27) and a drop of protocol 47 (line 28).
There are 19 distinct prefixes in 30 lines.
The samples held lines 1 to 24, which leaves two prefixes unseen: `FW6-FWD-ICMP` (line 26) and `FW-IN-VPN` (line 27).
Where a session went into a second round, lines 26 and 27 (and in C Standard line 28) were added.

What a careful developer would write is unchanged: one `Network` event per line; `Deny` where the prefix says `DROP` and no verdict it does not state; addresses and ports from the outer packet only; the transport protocol; ICMP type and code, the quoted packet, interfaces, flags, UID and GID kept as `Data`; the firewall as `Device`; an unlisted prefix marked `Unexpected`.

### 1.1 Run A

#### A Lenient: poor

Session 3284, 692,564 tokens, 12 turns.
The exhaustion step passed at turn 11, the whole-stream gate then started a second round, and the transform step passed at turn 12; the draft is that transform-step answer.
It writes no `Unknown`.
The sample was lines 1 to 24, 26 and 27.

- **ICMP errors carry the quoted packet's ports.** The stylesheet takes the first `SPT=` and `DPT=` token anywhere in the line. Line 6, a port-unreachable from 192.0.2.53, is written as `Receive` from `192.0.2.53` port `40112` to `203.0.113.2` port `53`, with `Client/Port` 40112 and `TransportProtocol` ICMP. The same happens on lines 7, 8, 9, 11, 19 and 26, and on line 30 (inferred, ports 1194). An ICMP packet with ports is false on its face.
- **The action is decided by a rule with a silent default.** Five drop prefixes are `Deny`, `FW-FWD-NEW` is `Connect`, anything containing `-IN-` is `Receive`, and everything else is `Send`. So both scans (lines 21, 22), `FW-DMZ-WEB` (line 18), `FW-LAN-REDIRECT` (line 11) and the forwarded ICMP errors (lines 20, 26) are `Send`. An inbound XMAS scan written as something the firewall sent would mislead.
- **The guard cannot fire.** `Unexpected` is written only when the prefix does not match `^FW6?-[A-Z0-9-]+$`. A new drop prefix such as `FW-DMZ-DROP` would be a confident `Send` (inferred).
- The protocol is written (ICMPv6 as `ICMP`, ESP and 47 as `Other`), which is better than either LF12-10-B draft. Line 28 is `Deny` with `Other` (inferred).
- Nothing else is kept: ICMP type and code, the quoted packet, `GATEWAY`, `MTU`, UID and GID, interfaces, flags, `MARK` and `SPI` are all gone.
- `Environment` is `stroom:meta('Environment')`, which is empty.

What the approver reads: "Awaiting review, scored 1.0".
Gaps is met and has three findings: `uptime` is in no event (true, trivial), `Environment` is empty in 30 of 30 events (true), and "the field detail appears in no event (1 of 30 records hold it)".
The last is wrong in its count and misses the point: the parser left everything after the prefix as one field called `detail`, all 30 records hold it, and the check cannot see the twenty values inside it that the events drop.
Nothing the approver reads mentions the wrong ports or the `Send` default.
There is no model review under Lenient.

#### A Standard: poor (keepBest fallback, scored 0.61)

Session 3279, 419,630 tokens, 12 turns.
The draft is round 1's exhaustion-step answer (turn 8).
Round 2 was started because the whole stream failed Completeness, its three exhaustion-step answers all fell short, and the session fell back.
The sample was lines 1 to 24.

- **Every record is a placeholder.** All 17 prefixes the sample held are in a `known-kinds` list and every one produces `EventDetail/Unknown` with a single `LearningFlowUnknown` item holding the prefix. The event keeps the time, the firewall, the prefix and the source address; the destination, the protocol and everything else are dropped.
- Even the little it keeps is wrong on ICMP errors: `Client/Port` is the quoted packet's source port (40112 on line 6; also lines 7, 8, 9, 11, 19).
- Lines 26 and 27 are `Unexpected` (inferred from the stylesheet and confirmed by the Completeness finding), which is right for prefixes the sample did not hold.
- `System/Name` is the literal `netfilter`; `Environment` is empty.

This is not a translation.
It is what the exhaustion step is allowed to write for what is left over, applied to everything.

What the approver reads:

- **The decision line** is accurate as far as it goes: best candidate from round 1 of 2, fails Completeness over the whole stream on 2 records the sample did not hold, the reviewing model objected. It does not say that the draft is entirely placeholders, which is the fact that matters. "Completeness (0.0 of 1.0)" reads as though nothing was accounted for, when 28 of 30 records were and the other two were deliberately held.
- **Gaps** says it plainly and correctly: "28 of 30 records are written as marked Unknowns ... each is a placeholder, not a translation". This is the most useful sentence the approver gets and it is the eleventh check down, marked as advice.
- **The model's review** (one turn, fail, three blocking) is accurate: every event is a placeholder, UID and GID are lost on line 15, and the client port on ICMP errors is the quoted packet's. It also says "only 22 of 30 records are shown; the other 8 were not checked", which is an honest limit worth keeping. No false objection.

Not worth approving.

#### A Strict: acceptable

Session 3285, 815,555 tokens, 22 turns.
The draft is the transform step's answer at turn 21, the third candidate, after reviews failed candidates 1 and 2; the third review failed it too.
It writes no `Unknown`.
The sample was lines 1 to 24, 26 and 27.

- **Actions are mostly right and the guard works.** Any prefix ending `-DROP` is `Deny`; ICMP, scans, fragments, redirect and VPN are `Receive`; a prefix in no list is `Unexpected`. `FW-FWD-NEW` and `FW-DMZ-WEB` are `Receive` with the description "new connection; no accept decision in record", which is exactly the caution wanted, and it came from the review.
- **Ports are right.** An ICMP record takes no ports, so line 6 is `Receive` from `192.0.2.53` to `203.0.113.2` with the description "ICMP type 3 code 3; quoted packet 203.0.113.2 to 192.0.2.53". Line 19 keeps "MTU 1400" although it follows the closing bracket.
- **The protocol is written** on both ends, and the UID as `EventSource/User/Id` (998 on line 15, 1001 on line 23).
- Two guesses remain: `FW-IN-PING-LIMIT` is `Deny` (lines 12, 13) and the forwarded ICMP errors are `Permit` (lines 20, 26). Neither line states a verdict.
- **ESP and protocol 47 are not named.** A protocol outside TCP, UDP, ICMP and IGMP writes no `TransportProtocol` at all, so line 27 says nothing of ESP or its SPI, and line 28 is a `Deny` with no protocol (inferred).
- **The redirect's gateway is lost** (line 11): the stylesheet reads a field `GW`, and the record's field is `GATEWAY`.
- The sequence number of a quoted echo is reported as the outer packet's: line 20 reads "ICMP type 3 code 1; seq 7" (also line 29, inferred).
- Lost: TCP flags (the substance of lines 21 and 22), interfaces, GID, `MARK`, `PARAMETER` (line 30), the quoted packet's ports.
- `Environment` is the feed name.

What the approver reads:

- **The decision line**: "scored 1.0: the reviewing model still objected after 3 reviews; read its objections before you approve it". This is exactly right and is the model for what the line should say.
- **The model's review** worked as intended across three turns. Turn 1 found the wrong ports, `Permit` asserted for new connections and the lost UID; turn 2 confirmed the ports fixed and asked for ICMP type and code and the redirect's gateway; turn 3 found the reason the gateway was still missing ("the stylesheet tests `data[@name='GW']`, but the record names the field GATEWAY"). That last objection is true, precise and the only blocking one left. Missed: ESP and protocol 47 unnamed, `Permit` for forwarded ICMP, and the `PING-LIMIT` guess, which turn 1 raised as not blocking and later turns dropped.
- **Gaps** lists fields kept nowhere in order of how many records hold them (`kernelTime`, `IN`, `TOS`, `PREC`, `ID`, `WINDOW`, `RES`, `OUT`) and ends "7 more fields appear in no event". The seven hidden ones include `GATEWAY`, `GID` and `MARK`, which matter more than `TOS`.

This is the best NETFILTER draft of the three runs, and a developer could approve it after fixing `GW` and adding `Other` for unlisted protocols.

### 1.2 Run B

#### B Lenient: poor

Session 3516, 426,251 tokens, 7 turns.
The draft is from the exhaustion step (turn 7) and writes no `Unknown`.
The sample was lines 1 to 24.

- **Every record is `Network/Connect`**, whatever its prefix. The dropped SSH attempts (lines 1, 2), the dropped SMTP from the firewall itself (line 15), the bridge drops (lines 16, 17), both scans and every ICMP error are connections. The prefix survives only as `TypeId`.
- No protocol, no rule, no client, and nothing else from the record.
- Ports are right: the stylesheet cuts the line at the first `[` before reading fields, so ICMP errors have no ports.
- There is no guard for an unseen prefix; `Unexpected` is written only when a record has no time or no body.
- `Generator` is the literal `netfilter` where the record says `kernel`; `Environment` is the feed name.
- Inferred for lines 25 to 30: all `Connect`.

What the approver reads: "Awaiting review, scored 1.0", and every check met.
Gaps has two findings, `uptime` and "the field body appears in no event (1 of 30 records hold it)", the same blind spot as A Lenient.
An approver has no warning at all that drops are written as connections.

#### B Standard: poor (keepBest fallback, scored 0.67)

Session 3513, 529,949 tokens, 14 turns.
The draft is round 1's exhaustion-step answer (turn 8); round 2's five answers all fell short.
The sample was lines 1 to 24.

- **The drops and the one new connection are translated properly.** Any prefix ending `-DROP` is `Deny` and one ending `-NEW` is `Connect`, with source, destination, ports and `TransportProtocol`. That covers lines 1, 2, 3, 5, 15, 16, 17 and 23, and line 4.
- **The other 18 records are bare placeholders**: every ICMP record, both scans, the fragments, the redirect and `FW-DMZ-WEB` are `Unknown` with the prefix only. These keep no addresses at all, not even the source.
- **Line 28 is invalid.** `PROTO=47` is written raw into `TransportProtocol`, which allows only TCP, UDP, ICMP, IGMP and Other.
- Lines 26 and 27 are `Unexpected`, rightly.
- UID and GID are lost (lines 15, 23). `Environment` is the invented literal `Firewall`.

What the approver reads:

- **The decision line** names both failed gates (Completeness, Schema conformance at 0.96) and "3 records the sample did not hold". Accurate, and again silent about the placeholders.
- **Conformance** reports "Record 26: Value '47' is not facet-valid". The record is line 28. It is the 26th event, because lines 26 and 27 wrote no event, so the number in the finding is an event's position called a record. The review copied "record 26", and the system then dropped that objection as naming a record not shown.
- **Gaps**: "18 of 30 records are written as marked Unknowns", with the kinds listed. Accurate.
- **The model's review** (fail, four blocking): the placeholder objection and the lost UID are true. One blocking objection is **false and harmful**: "Records with an unknown prefix get `<Unexpected>` rather than the declared `<Skipped>`, so the completeness gate counts 2 records as unaccounted. Use the declared skip with a reason." Declaring an unrecognised firewall rule as a deliberate skip would pass the gate by discarding the records. Missed: the invented `Environment`, which the Literals check also passed.

Not worth approving, though a developer would keep its `Deny` branch.

#### B Strict: acceptable (low)

Session 3515, 772,296 tokens, 18 turns.
Two exhaustion-step answers passed (turns 11, 15), the review failed the candidate, the transform step edited it (turn 17) and the second review passed.
The sample was lines 1 to 24, 26 and 27.

- **Every record is a `Network` event with no action**: `<Network>` holds only `Data` items, which the schema allows. There is no `Deny`, no `Source` and no `Destination`. A drop is recognisable only from `TypeId` and a `Data` item named `Rule`.
- **Almost nothing is lost.** Every `key=value` field is a `Data` item, and after the review's objection the quoted packet's fields are named `Quoted SRC`, `Quoted DST` and so on (line 6: `Quoted SRC` 203.0.113.2, `Quoted SPT` 40112). `GATEWAY`, `MTU`, UID, GID, `SPI` and `MARK` are all there.
- **Flags are lost**: the parser gives a bare word no name and the stylesheet skips items with no value, so `SYN`, `DF` and the `URG PSH FIN` of line 21 are gone.
- `Client` is the outer source address, with a port only where the packet has one. Right on every sample record.
- All 19 prefixes of the stream are in its list (lines 26 and 27 were added in the second pass), and an unlisted prefix is `Unexpected`.
- `System/Name` is `NETFILTER-EVENTS` and `Environment` is `LF12-11-B`: the feed name cut in two and typed in as literals. The Literals gate passed them.

The meaning is not wrong and the information is nearly all present, so it is not poor; but a developer would rewrite the whole of `EventDetail`, and an analyst who searches for `Network/Deny` finds nothing.

What the approver reads:

- **The decision line**: "Awaiting review, scored 0.965". It does not say why the score is below 1. The reason is the Quality advice, "Typed-element ratio 0.44: 579 of 1042 elements are untyped Data", which is the right complaint about this draft.
- **The model's review**: turn 1 failed it for the client port taken from the quoted packet and for outer and quoted fields sharing names; both were true and both were fixed. Turn 2 passed it, noting that "the DROP outcome is carried only inside TypeId and Rule ... Acceptable, but it is not a structured outcome". That pass is too lenient: the absence of any action on a firewall log is the main fault, and the reviewer saw it and waved it through.
- **Gaps**: met, no findings. A dump of every field satisfies it completely.

### 1.3 Run C

#### C Lenient: poor

Session 3770, 904,687 tokens, 11 turns.
The draft is from the exhaustion step (turn 11) and writes no `Unknown`.
The sample was lines 1 to 24.

- **Every record is an `Alert` of type `Network`**, with a description such as "Netfilter FW-IN-DROP: tcp from 198.51.100.23 port 51544 to 203.0.113.2 port 22; kernel time 1393970.694408" and every parsed token as a `Data` item. A forwarded new connection (line 4) is an alert; so is neighbour discovery (line 10).
- **ICMP errors state wrong ports**, in the description and in `Client/Port`: line 6 reads "icmp from 192.0.2.53 port 40112 to 203.0.113.2 port 53" (also lines 7, 8, 9, 11, 19).
- The field dump is untidy and in one respect false. The parser keeps brackets in names, so there are items named `[SRC`, `]` and `(020405B4...)`; and an empty field is written as `present`, so line 1's `OUT=` becomes `OUT` = `present` when the record says there is no outbound interface.
- The guard is `^FW6?-`, which every plausible prefix matches.
- `Generator` is the literal `kernel netfilter`; `Environment` is the feed name.

What the approver reads: "Awaiting review, scored 1.0", every check met, and **Gaps with no findings at all**.
At 904,687 tokens this is the most expensive session of the nine, and it produced a field dump that the checks rate as flawless.

#### C Standard: poor (scored 1.0)

Session 3773, 755,001 tokens, 18 turns.
Three exhaustion-step answers passed (turns 10, 13, 17).
The review failed candidate 1, the revision was made at the exhaustion step, and the review failed candidate 2 as well; candidate 2 is the draft.
It writes no `Unknown`.
The sample was lines 1 to 24 and 26 to 28.

- **The prefix decides nothing.** The stylesheet classifies by protocol alone: TCP, UDP and ICMP echo are `Network/Connect`; any other ICMP, any redirect and any other protocol are an `Alert`. So the dropped SSH attempts (lines 1, 2, 3), the dropped SNMP probe (line 5), the dropped outbound SMTP and IRC (lines 15, 23), the bridge drops (lines 16, 17), both scans (lines 21, 22), the fragments (lines 24, 25) and the rate-limited pings (lines 12, 13) are all written as connections. Eight of the nine drop lines are `Connect`; the ninth, line 28, is an alert reading "protocol 47 from 192.0.2.12 to 203.0.113.2".
- **ICMP errors are handled better than in any other draft but A Strict's**, in substance: line 6 is an alert reading "ICMP type 3 code 3; reported flow 203.0.113.2 to 192.0.2.53 UDP 40112 to 53", and line 11 keeps its gateway. But the alert has no structured source or destination, so the reporting host is in no event.
- Line 10 reads "ICMP type 135 code 0; reported flow  to " and keeps no address at all.
- No `TransportProtocol` on any event. The UID is kept as `User/Id` (lines 15, 23).
- **The guard is unreachable** in practice: `Unexpected` needs a record that is neither an alert nor a connection, and every protocol falls into one or the other.
- `Environment` is `stroom:feed-name()`, which is empty.
- Inferred: line 25 `Connect` with no ports, line 29 and line 30 alerts with the quoted flow; `PARAMETER` (line 30) and `MTU` (lines 9, 19) lost.

What the approver reads:

- **The decision line**: "Awaiting review, scored 1.0". It does not say that the reviewing model failed the draft twice and that two blocking objections stand. The stored `MODEL_REVIEW` finding is `met: false`. Under Strict the same situation produces a warning (A Strict); under Standard it produces nothing.
- **The model's review**, turn 2, is true in what it says (line 10 keeps no addresses; ICMP alerts drop the reporting host; MTU and the echo id are lost) and **misses the main fault**. It records as "Answered: Destination Port is now written on every Connect event, so 22 vs 2222 and 445 vs 139 are kept" while looking straight at `FW-IN-DROP` and `FW-BR-DROP` written as `Connect`. Turn 1's summary called the first candidate's "deny outcomes ... mostly right", so the revision appears to have traded `Deny` for `Connect` (inferred; the first candidate is not in the pack) and the second review did not notice.
- **Gaps**: fields kept nowhere and the empty `Environment`, all true. It has no rule that would catch a `DROP` written as `Connect`.

#### C Strict: poor (keepBest fallback, scored 0.81)

Session 3774, 632,862 tokens, 15 turns.
The draft is round 1's exhaustion-step answer (turn 10); round 2's four answers fell short.
The sample was lines 1 to 24.

- **Drops are right**: a prefix ending `-DROP` is `Deny`, `-NEW` is `Connect`, `-ICMP` is `Receive`, each with source, destination and ports, and every other field as `Data` inside the action.
- **ICMP errors have the quoted packet's ports** (line 6: 192.0.2.53 port 40112 to 203.0.113.2 port 53; also 7, 8, 9, 19 and 26, inferred), and the quoted packet's addresses are filtered out of the `Data` items, so the flow the error is about is lost.
- **Ten records are bare placeholders**: neighbour discovery, the redirect, the pings, `FW-DMZ-WEB`, both scans and both fragments (lines 10 to 14, 18, 21, 22, 24, 25).
- Line 27 (`FW-IN-VPN`) is `Unexpected`, rightly. Line 28 is `Deny` with `PROTO` 47 as `Data` (inferred).
- No `TransportProtocol` element, no `Client`; `Environment` is empty; `System/Name` is the feed name.

What the approver reads:

- **The decision line** names the failed gates (Completeness, and "Reviewed by a second model (0.0 of 1.0)"), the round and "1 record the sample did not hold". Accurate.
- **Gaps**: "10 of 30 records are written as marked Unknowns", with kinds; and four fields held by one record each (`HOPLIMIT`, `GATEWAY`, `MARK`, `SPI`), which here are the right ones to show because they sit in the placeholder records.
- **Compile** carries a parser warning about `FRAG:` (line 25), under a check that reads as met. The record survives as a placeholder.
- **The model's review** (fail, two blocking): wrong ports and placeholders, both true. Its wording is slightly off ("takes the first SRC/DST/SPT/DPT, which belong to the inner packet"; only the ports do). It lists records 6 to 9 and misses 19.

Not worth approving.

### 1.4 The particular question: are the low-scoring Standard drafts worse than C's?

**They score worse for a reason that has nothing to do with how well they translate, and one of them is arguably the safer draft.**

The scores of 0.61 (A) and 0.67 (B) come from the Completeness gate over the whole stream.
What failed it is the same in both: lines 26 and 27 carry prefixes the sample did not hold, and the stylesheet marked them `Unexpected`.
That is the behaviour the prompt asks for and the behaviour a developer would want: the stream is held until someone decides what `FW-IN-VPN` means.
C's stylesheet scores 1.0 because it cannot write `Unexpected`: it ignores the prefix and classifies by protocol, so nothing is ever unrecognised.
The gate therefore rewards the stylesheet with no guard and punishes the two that have one.
The same is true under Lenient: A's guard is `^FW6?-[A-Z0-9-]+$`, C's is `^FW6?-`, B's does not exist, and all three score 1.0.

Whether A's and B's are worse translations is a separate matter, and the answer differs:

- **A Standard is worse than C Standard.** It translates nothing; all 28 events are placeholders. C at least says where each packet went.
- **B Standard is not clearly worse.** For the nine drop lines and the one new connection it is the better translation: `Deny` with both ends, ports and protocol, where C writes `Connect` with no protocol. For the other 18 records it has placeholders where C has a mixture of reasonable ICMP alerts and wrong `Connect`s. B is honest and two-fifths done; C is complete and wrong about every drop. An analyst is misled by C and not by B.

None of the three is fit to approve.
If one had to be served, it would be B's, because a placeholder is visible and a drop written as a connection is not.

**Does the decision line tell the approver enough? No, in two ways.**

- For A and B it reports the gate that failed and the count of records, but not *which* records or that they were held as `Unexpected` rather than lost; and it does not say that most of the draft is placeholders. The approver should read something like: "28 of 30 records are placeholders; 2 records with prefixes the sample did not hold (`FW6-FWD-ICMP`, `FW-IN-VPN`) are marked Unexpected and would hold the stream". "Completeness (0.0 of 1.0)" should be replaced by the count, 28 of 30.
- For C it says only "scored 1.0", when the reviewing model failed the draft twice. An approver comparing the three lines would pick C with confidence.

### 1.5 The three runs compared

| | Lenient | Standard | Strict |
|---|---|---|---|
| A | poor, 1.0 | poor, 0.61 | acceptable, 1.0 |
| B | poor, 1.0 | poor, 0.67 | acceptable (low), 0.97 |
| C | poor, 1.0 | poor, 1.0 | poor, 0.81 |
| LF12-10-B | poor | poor | parked |
| LF12-10-A | poor | poor | acceptable (low) |

**The grade is steady and the translation is not.**
Lenient is poor three times for three different reasons: wrong ports and a `Send` default (A), everything a `Connect` (B), everything an `Alert` (C).
Standard is poor three times: all placeholders (A), drops right and the rest placeholders (B), no placeholders and every drop a `Connect` (C).
Strict ranges from the best draft of the feed (A) through a field dump (B) to a fallback (C).
No two of the nine share a design: the action is chosen from a prefix list, a prefix suffix, the protocol, or not at all, and the quoted packet is cut off, flattened, renamed or ignored.

**Drafts with the same score are not alike.**
Five score 1.0: A Lenient, B Lenient, C Lenient, C Standard (all poor, four different faults) and A Strict (acceptable).
**Drafts with different scores do differ, but not in the direction the score suggests.**
B Strict at 0.97 is better than four of the five at 1.0.
B Standard at 0.67 has the drops right, which C Standard at 1.0 does not.

**Compared with LF12-10-B**: the grades for Lenient and Standard are unchanged (poor).
Strict no longer parks: LF12-10-B spent 2.1M tokens there and drafted nothing, and the three sessions here spent 0.63M to 0.82M each and all drafted.
That is the keepBest change and the stop-after-three rule working.
What they drafted is acceptable once in three.
The fault of the quoted packet's ports, which LF12-10-B's Standard draft had, is in four of the nine final drafts here (A Lenient, A Standard, C Lenient, C Strict), and three more had it in their first candidate until a review removed it (A Strict, B Strict, C Standard).


## 2. WINDOWS_SECURITY

The input is 15 events: five each of 4624 (logon; records 1000, 1003, 1006, 1009, 1012 at lines 3, 80, 157, 234, 311), 4688 (process creation; records 1001, 1004, 1007, 1010, 1013 at lines 31, 108, 185, 262, 339) and 4634 (logoff; records 1002, 1005, 1008, 1011, 1014 at lines 58, 135, 212, 289, 366).
Every sample held records 1000 to 1006; records 1007 to 1014 have the same three shapes and translate the same way (inferred).
All nine sessions chose `XSLTFilter` alone, with no parser, which is right.

What a careful developer would write: `Authenticate/Logon` and `Logoff` for the target user with the logon type in the `LogonType` element; `Process/Execute` with the image path as `Command` and the command line as `Arguments`; the computer as `Device`; the workstation, address and port as `Client`; the domain, logon id, parent process and the rest as `Data`; any other event id marked `Unexpected`.

Common to all nine:

- The event type, action, user, device, client and time are right on every sample record.
- Every one marks an event id other than 4624, 4634 and 4688 as `Unexpected`. A failed logon (4625) would hold the stream rather than be read as a success (inferred), which is right.
- **None uses the `LogonType` element.** The schema has it; every draft that keeps the logon type keeps it in `Outcome/Description` as "Logon type 2". No review mentions this.
- **None uses `Data` items.** What is kept beyond the main fields is kept as one sentence of free text.
- **The time pattern demands exactly seven fraction digits** (`ss.SSSSSSS`). A `SystemTime` with another precision would fail (inferred). The same was said of LF18N.
- `Environment` is never something the record says about an environment: the channel name `Security` (A Lenient, B Lenient, C Lenient, C Standard, C Strict), the feed name (A Standard, B Standard), the literal `Windows` (B Strict) or empty (A Strict).

### 2.1 Run A

**A Lenient: acceptable (high).** Session 3275, 121,562 tokens, 5 turns; transform-step draft.
The user is `CORP\alice`, with the domain, which no other draft does.
Everything else in the record is in the description, including the record id, task, keywords and provider GUID.
`Process/Command` is the whole command line (`notepad.exe C:\Users\Public\notes.txt`) and the image path is only in the description (record 1001, line 31).
`Success` true is written on all three kinds.
The approver reads "scored 1.0", every check met and Gaps with no findings.
That is fair, with the reservation that Gaps is satisfied by free text.

**A Standard: acceptable (high).** Session 3291, 250,808 tokens, 8 turns; the draft is from the exhaustion step (turn 7) and writes no `Unknown`.
It is nearly the same translation as Lenient's, without the domain in the user id and without `Success`.
The user is "the first of `TargetUserName` and `SubjectUserName` that is not empty", which gives the right answer here but would pick the target on a real 4688 that carries both (inferred).
The review passed it with two notes.
One is true and minor (the provider GUID is kept nowhere).
The other is **false**: "Process `<Type>` is hard-coded as 'Application' ... Leave it out". `Process/Type` is required by the schema, so leaving it out would fail conformance.
The same objection appears in B Standard's and C Strict's reviews.

**A Strict: acceptable.** Session 3292, 400,836 tokens, 15 turns; two exhaustion-step candidates were failed by the review and the transform step's edit (turn 14) passed the third.
`Command` is the image path and `Arguments` the command line, which is the right shape.
Logons keep type, domain, logon id, process and package in the description.
But **process creation keeps nothing else**: the parent process, the creator's process id, the token elevation type, the subject's domain and logon id are all gone (records 1001 and 1004, lines 31 and 108), and the 4624's `SubjectUserName` is dropped.
`Environment` is empty, from `stroom:feed-name()`.
The reviews did their job: turn 1 rejected placeholder `Unknown`s for every logon and logoff, turn 2 rejected the still-missing logon type, turn 3 passed and listed, correctly and as not blocking, exactly what is still lost.
It also noticed that the stylesheet sets `Environment` and the events show it empty.
The decision line, "scored 1.0", says nothing of a review that passed with four notes; those are in `findings.json`.
**Gaps misses the real loss**: it lists `Guid`, `Task`, `Keywords` and `EventRecordID` and says nothing of `ParentProcessName` or `TokenElevationType`.

### 2.2 Run B

**B Lenient: poor.** Session 3512, 229,097 tokens, 7 turns; exhaustion-step draft.
**Every process creation is a bare placeholder**: `Unknown` with the text "Windows Security EventID 4688 process creation", keeping the user and computer and dropping the command, the image and the parent (records 1001, 1004 and, inferred, 1007, 1010, 1013).
Logons carry the description "Logon succeeded" and nothing else; logoffs carry nothing: no logon type, domain or logon id.
This is the same fault that made LF12-10-B's Standard draft poor.
The decision line is "scored 0.9166" with no reason.
Gaps gives the reason: "5 of 15 records are written as marked Unknowns, of the kinds 4688".
That is accurate and is the only warning; but Gaps again lists only `Guid`, `Task`, `Keywords` and `EventRecordID` as lost and not the logon type or the command line.
Not worth approving: five other sessions translated 4688 at the first or second attempt.

**B Standard: acceptable (high).** Session 3522, 422,200 tokens, 10 turns; exhaustion-step draft with no `Unknown`.
`Command` and `Arguments` are right, and the description holds everything else in a readable sentence ("Logon type 2 on workstation WS01 requested by WS01$ using Negotiate (User32), logon ID 0x3e7a0, domain CORP, record 1000").
`TypeId` is `Windows-4624`, a label where the raw code belongs; `Client` has no host name (the workstation is in the description); `System/Name` is the literal `Microsoft Windows`.
The review passed it with the true GUID note and the false `Type` note.

**B Strict: acceptable (high).** Session 3514, 141,628 tokens, 6 turns; transform-step draft, passed by the first review.
The same shape, with the description as `name=value` pairs (`LogonType=2; TargetLogonId=0x3e7a0; ...`), which is the easiest of the nine for a later developer to turn into `Data` items.
`Environment` is the invented literal `Windows`, and the Literals gate passed it.
The review's one note (record id, task, keywords and GUID dropped) is true.

### 2.3 Run C

**C Lenient: acceptable (high).** Session 3780, 86,375 tokens, 4 turns; transform-step draft.
`Command` and `Arguments` right, `Success` true, everything but the record id and provider fields in the description.

**C Standard: acceptable (high).** Session 3781, 188,989 tokens, 7 turns; transform-step draft, passed by the first review.
Almost the same as C Lenient's.
The review's single note is true.

**C Strict: acceptable (high).** Session 3785, 204,409 tokens, 7 turns; transform-step draft, passed by the first review.
Everything kept as `name=value` pairs including the record id; but `Command` is the whole command line with the image path only in the description, and `TypeId` is `Windows-4624`.
The review carries the false `Type` note, and one sharp remark: "the 'Nothing left out' finding reads met, which is wrong".

### 2.4 The three runs compared

| | Lenient | Standard | Strict |
|---|---|---|---|
| A | acceptable (high), 1.0 | acceptable (high), 1.0 | acceptable, 1.0 |
| B | poor, 0.92 | acceptable (high), 1.0 | acceptable (high), 1.0 |
| C | acceptable (high), 1.0 | acceptable (high), 1.0 | acceptable (high), 1.0 |
| LF12-10-B | acceptable (low) | poor | acceptable (low) |
| LF12-10-A | acceptable | acceptable (low) | good |

**The same preset mostly produced the same quality.**
Standard is the same three times; Strict nearly so; Lenient has one outlier.
Eight of the nine are one translation with small differences (where the image path goes, whether the record id is kept, what stands in for `Environment`).
The outlier, B Lenient, is the exhaustion step giving up on a record that five other sessions translated straight away.

**Here the one draft with a different score is the one different draft**: 0.92 for B Lenient, and the score dropped because of its placeholders.
The eight at 1.0 really are alike, with one exception the score does not show: A Strict loses the process creation's context, and scores the same as B Strict, which keeps it.

**Compared with LF12-10-B** this is better: the bare logons and logoffs that held two of that run's drafts at "acceptable (low)" are gone from eight of nine, and the poor draft has moved from Standard to Lenient.
None reaches "good", because none uses `LogonType` or `Data`; LF18N's XSLT draft did map the logon type.
The exhaustion step produced three of the nine drafts, and two of those three are as good as the transform-step drafts.
On this feed the first failures are schema conformance (0.71 repeatedly, which is 5 of 7 sample records valid), not difficulty, so a session reaches the exhaustion step having almost finished.


## 3. What the approver reads, across both feeds

**The decision line.**

- Right and sufficient once: NETFILTER A Strict ("the reviewing model still objected after 3 reviews; read its objections before you approve it").
- Accurate but missing the main fact in all three fallbacks: it gives the gate and a count of records, not the share of placeholders or that the uncounted records were held as `Unexpected`.
- Silent about a failed advice review under Standard when the draft is not a fallback (NETFILTER C Standard).
- Silent about why a score is below 1 when it is not a fallback (NETFILTER B Strict 0.97, WINDOWS_SECURITY B Lenient 0.92).
- The score is printed to sixteen digits (`0.6133333333333333`), and "Completeness (0.0 of 1.0)" describes 28 records of 30 accounted for.

**The Gaps check.**

- *True and useful*: the count and kinds of marked `Unknown`s in all four drafts that have them (28, 18 and 10 of 30; 5 of 15); empty `Environment` in the five drafts where it is empty.
- *True and trivial*: `uptime`, `TOS`, `PREC`, `RES`, `WINDOW` in seven NETFILTER drafts. Because fields are listed by how many records hold them, these fill the visible lines and the fields that matter (`GATEWAY`, `GID`, `MARK`, `SPI`, `UID`) fall into "N more fields appear in no event".
- *Wrong*: "the field detail appears in no event (1 of 30 records hold it)" and the same for `body` (NETFILTER A Lenient, B Lenient). All 30 records hold the field.
- *Blind*: where the parser leaves the record's fields in one string, it sees one field (same two drafts). In Windows XML it sees the `System` children and not the named `EventData` items, so the loss of the parent process (A Strict), of the logon type and the whole of 4688 (B Lenient) is not reported.
- *Satisfied by the wrong thing*: no findings at all for NETFILTER B Strict and C Lenient, which dump every token as `Data`, and for WINDOWS_SECURITY A Lenient, which writes everything into one sentence.
- *Missing a rule*: nothing checks that a record whose kind says `DROP` is not written as `Connect`, `Alert` or an action-less `Network`. That is the most damaging NETFILTER fault and no mechanical check can see it.
- A Gaps check with findings is often stored as `met: true` (four NETFILTER and seven Windows drafts), which reads as a pass.

**The model's review** ran 18 times over 12 sessions.

- It found the quoted-packet ports fault every time a candidate had it and the review ran (A Standard, A Strict, B Strict, C Standard, C Strict), and in three sessions that led to a fix.
- It rejected placeholders every time it saw them.
- Its best single objection is A Strict's `GW` against `GATEWAY`.
- False objections: `Process/Type` should be left out (three Windows reviews; the element is required), and `Unexpected` should be replaced with `Skipped` to pass the gate (NETFILTER B Standard).
- Real faults missed: every drop written as `Connect` (C Standard, twice); no action at all, seen and called acceptable (B Strict); `LogonType` in free text (all six Windows reviews that passed); invented `Environment` literals.
- It sees only the sample, and says so ("only 22 of 30 records are shown"). It therefore cannot comment on the records that failed the whole-stream gate, which are the ones a fallback's approver most needs an opinion on.

**Other checks.**
Literals passed `Firewall`, `Windows`, `Microsoft Windows`, `LF12-11-B` and `kernel netfilter`, all typed into `System` or `Generator` from nothing in the record.
Conformance numbers an event's position and calls it a record ("Record 26" for line 28).


## 4. Recurring faults and what would fix them

**1. The whole-stream Completeness gate punishes the guard it should reward.**
Evidence: all three fallbacks failed it only on records marked `Unexpected` (lines 26, 27); the stylesheets with no working guard (A Lenient, B Lenient, C Lenient, C Standard) pass at 1.0.

- Sample by kind. The stream has 19 prefixes in 30 lines and the sample of 24 lines missed two. If the sample is drawn so that every distinct value of the kind field appears at least once, the second round is not needed for this feed at all. Until the parser exists the kind field is not known, so resample after the parser step.
- Report `Unexpected` separately from "produced nothing". A record held for relearning is accounted for; say "2 records held as Unexpected" and do not score it as zero completeness.
- When a second round begins because of unseen kinds, ask for an edit that adds those kinds to the first round's stylesheet, and show the records. In all three fallbacks the second round's answers (3, 5 and 4 of them) failed, and nothing in `turns.txt` says how; a one-line reason per turn would help.
- Add a check that the guard can fire: run the stylesheet on a record with an invented kind value and require `Unexpected`.

**2. The exhaustion step writes placeholders for records it could translate, and the placeholders are empty.**
Evidence: NETFILTER A Standard (28 of 30), B Standard (18), C Strict (10); WINDOWS_SECURITY B Lenient (5 of 15, for a kind five other sessions translated at once). B Standard's and C Strict's placeholders keep not even an address.

- Require a placeholder to carry every field of its record as `Data`. Then a placeholder loses meaning but not information, and a fallback is worth far more.
- Make the share of `Unknown`s a gate above a threshold under Standard and Strict (for instance a quarter of records), not advice.
- Put the Gaps placeholder count into the decision line of any draft that has one.

**3. A denial is written as something else, or as nothing.**
Evidence: `Connect` for every drop (B Lenient, C Standard), `Alert` (C Lenient), no action (B Strict), `Send` for scans (A Lenient).

- Extend the Gaps rule about failures: where the record's kind or message contains `DROP`, `DENY`, `REJECT`, `BLOCK` or `REFUSE`, the event must be a `Deny`, or carry `Success` false or `Permitted` false. This is mechanical and would have flagged four of the nine NETFILTER drafts.
- Say in the review prompt that an action which contradicts the record's own label is blocking, and that an event with no action is not "acceptable".

**4. The quoted packet's ports are attributed to the ICMP packet.**
Evidence: four final drafts and three first candidates of nine. Every review that saw it caught it; no mechanical check can, so every Lenient session is exposed (A Lenient, C Lenient).

- Add a mechanical check: where a record holds the same field name more than once (two `SRC`, two `PROTO`), flag an event that combines the first occurrence of one field with a value that sits after the second occurrence of another.
- Say in the parser prompt that bracketed text holding repeated field names is a nested record and should be parsed into its own group. B Strict's `Quoted` naming and C Standard's "reported flow" show the model can do it once told.

**5. `Environment` and `System/Name` are empty or made up.**
Evidence: empty in five drafts (all five use `stroom:feed-name()` or `stroom:meta('Environment')`, which return nothing while learning; `stroom:meta('Feed')` works); the channel name in five; invented literals in three.

- Tell the model in the transform prompt what the environment is, or tell it to leave the decision to the approver with a named placeholder, and name the one function that works.
- Make Literals flag any constant text in `System/Name`, `System/Environment` and `Generator` that is not in the record or the feed's properties.

**6. Gaps cannot see inside one-string fields or named `Data` items, and is satisfied by dumps.**
Evidence: section 3.

- For XML input, treat each `Data[@Name]` (and any repeated element distinguished by a name attribute) as its own field.
- Where one parsed field holds `key=value` text, look inside it, or at least report "this field holds 20 values and the events use 4".
- Order findings by rarity within kind, not frequency: a field that one kind alone holds (`GATEWAY`, `UID`, `SPI`, `ParentProcessName`) is the one worth a line.
- Do not count a value as kept when it appears only inside `Description`; say "kept only in free text". Do not store a check with findings as `met: true`.

**7. Structure that the schema offers is not used.**
Evidence: `LogonType` in free text in all nine Windows drafts; `TransportProtocol` absent from six NETFILTER drafts and raw `47` in one; `Command` holding the command line in three Windows drafts.

- A short list in the transform prompt of the elements most often missed for the chosen event type (for `Authenticate`: `LogonType`; for `Network`: `TransportProtocol` with `Other` for an unlisted protocol, `ICMPType`; for `Process`: `Command` is the program, `Arguments` the rest).
- The Quality check already measures typed elements against `Data`; show its finding in the decision line when it is why the score fell.

**8. The review gives advice that would break the draft.**
Evidence: "leave `Process/Type` out" three times; "use `Skipped`" once.

- Give the reviewer the required children of the event type it is reviewing, or tell it never to ask for the removal of an element without checking the schema excerpt.
- State in the review prompt that `Unexpected` on a value the sample did not hold is correct and must not be objected to.

**9. The decision line.**
Evidence: section 3.

- Always state a failed review, under any preset.
- For a fallback, give the placeholder share and name the records behind a failed gate, with their line numbers and why they failed.
- Give the reason for any score below 1, and round the score to two places.
