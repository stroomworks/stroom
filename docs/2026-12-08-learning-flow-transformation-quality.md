# Learning Flow transformation quality: run LF18N

8 December 2026

## 1. What was reviewed, and how

Run LF18N learned 26 transformations: 13 sample logs, each learned twice, once with the transform written as XSLT and once as a mapping in the Learning Flow mapping language (compiled to XSLT).
The target is the event-logging schema 4.1.0.
The run used built-ins version 24.

- The 13 **Mapping** pipelines were approved and served. They are judged from what they wrote for the whole stream (`served-events.xml`), compared record by record with the raw input, and from the mapping and its parser.
- The 13 **XSLT** pipelines are drafts awaiting review and were never served. They are judged from the outputs recorded for the sample (`corpus.jsonl`) and from the logic of the stylesheet and parser. Where a record was not in the sample, what the stylesheet would do with it is **inferred** from its logic, and the text says so.
- Parser patterns were also tried, outside Stroom, against a few unusual lines. Those results are marked as such: the patterns were run with another regular expression engine, not with Data Splitter.

Each transformation is judged against what a careful Stroom content developer would write: every record accounted for, the right event type and action, the right user, device and client, a correct time and outcome, nothing important lost or invented, and sensible behaviour on records the sample did not hold.

Grades: **good** means a developer would change little; **acceptable** means the meaning is right but information is lost to free text, a minor field is wrong, or the parser is fragile; **poor** means records are lost, or a security analyst reading the events would be misled.

Record and line numbers below are lines of `input.txt`; "event N" is the Nth event of `served-events.xml`.


## 2. Summary

### Overall

Both languages handle the simple feeds well (CSV, fixed width, JSON, plain XML, Windows XML): the right event type, user, device, time and outcome on every record.
Both struggle on the three feeds that need domain knowledge and careful parsing: netfilter, `ausearch` output and Apache access logs.

- **Mapping**: 5 good, 5 acceptable, 3 poor. Its strengths are discipline and time handling: no hidden defaults, every code in a table, an unknown code holds the stream, and times are read correctly in every feed including the offset in Apache and the missing year in syslog. Its weaknesses are what it does with anything that is not a code: free text, nested data and values that need shaping. Three of its faults come from the language or its tooling rather than from the model (see below).
- **XSLT**: 11 good, 1 acceptable, 1 poor. The stylesheets are more careful with meaning and with free text, and every one of them writes its own `Unexpected` marker for values it was not written for, so the "unknown code read as a known one" fault the mapping language exists to prevent is rare here. Where it does occur (netfilter, Apache status classes, `openat`) nothing detects it. The drafts have not served a whole stream, so their completeness is partly inferred.

### The most serious faults across all 26

1. **NETFILTER Mapping lost two of 30 records and served the stream anyway.** Lines 25 (`FRAG:185`) and 30 (`OPT (07070400000000)` inside the embedded packet) failed in the learned parser, which logged an error and wrote no record. The mapping never saw them, so nothing was held. 28 events were served for 30 lines.
2. **The `remaining` slot drops fields it should keep.** A field is treated as written when anything reads a field of the same name, anywhere in the record, even if only to test it or to translate it through a table. NETFILTER Mapping loses the source, destination, protocol and ports of every embedded packet (events 6 to 9, 11, 19, 20, 25, 28). AUDITD Mapping loses `USER_START res=success` on a login that `USER_LOGIN` says failed (event 7). APACHE_ACCESS Mapping loses the whole request line of a malformed request (event 11) and the HTTP version of every request. AUDITD_AUSEARCH Mapping loses `acct=(invalid user)` and `uid=unknown(100999)`.
3. **AUDITD_AUSEARCH Mapping garbles every command's arguments.** `Process/Arguments` for `cat /etc/hosts` reads `23:58:09.350 20416 2 cat /etc/hosts` (event 9): the time, the serial, the argument count and the command name, then the argument. The cause is a positional selection, `data[position() > 2]`.
4. **Both AUDITD_AUSEARCH transformations write one SSH login as six `Authenticate/Logon` events** (`USER_AUTH`, `USER_ACCT`, `CRED_ACQ`, `LOGIN`, `USER_START`, `USER_LOGIN`; events 1 to 6), and a session close as two logoffs. Anyone counting logons is wrong by a factor of six. The Mapping version also reports `sudo` opening a session for root as "root logged on", with root as the acting user (event 15).
5. **Guessed meanings for site-specific codes.** NETFILTER Mapping decides from the rule prefix alone that `FW-IN-ICMP`, `FW-IN-FRAG` and `FW-IN-VPN` are `Connect` and that `FW-IN-PING-LIMIT` and `FW-SCAN-XMAS` are `Deny`, and adds rows for three prefixes the stream never held. NETFILTER XSLT guesses the same thing with a regular expression and sends every other prefix to `Receive` with no relearning.
6. **Outcomes left out where the record states them.** APACHE_ACCESS Mapping writes a refused `CONNECT` (405, event 20) and a TLS handshake sent to a plain port (400, event 11) as `Network/Connect` with no outcome, which reads as success. AUDITD_AUSEARCH XSLT does the opposite: a non-blocking `connect` that returned `EINPROGRESS` is written as a failed `View`.
7. **Invented source details.** Every Mapping writes `Environment` as `Production`, which nothing in any input says. APACHE_ACCESS Mapping invents the device name `LF18N-APACHE` for all 35 events. Six XSLT drafts put the feed name, part of it, or nothing at all in `Environment`.
8. **The sample cuts multi-line records in half.** AUDITD record 20006 was shown to the model without its second line, and AUDITD_AUSEARCH record 20423 as a lone `PROCTITLE` line. Both AUDITD_AUSEARCH transformations learned a "PROCTITLE only" kind of event from that artefact.

### Mapping and XSLT compared

**Where Mapping is better**

- **Unknown values stop the stream instead of being guessed.** NETFILTER XSLT gives any unrecognised prefix the meaning `Receive`; the Mapping would hold the stream. APACHE_ACCESS XSLT reads any `2xx` or `3xx` as success by pattern; the Mapping lists each status.
- **Times.** The mapping names the field and Stroom settles the form. The XSLT drafts hard-code patterns that fit the sample exactly: three or seven fraction digits, no tolerance for a missing fraction (`SYSLOG`, `AUDITD_AUSEARCH`, `WINDOWS_SECURITY`).
- **Leftover fields are kept by default.** WINDOWS_SECURITY Mapping keeps `Task`, `Keywords`, `Level` and the provider GUID; the XSLT drops them. NESTED_AUDIT XSLT drops the entry `id`; the Mapping keeps it.
- **The raw code is kept as `TypeId`** (`LOGON`, `FW-IN-DROP`, `4624`), where XSLT drafts sometimes replace it with a label of their own (`Authenticate-Logon-Granted`, `LOGON_SUCCESS`).

**Where XSLT is better**

- **Free text.** CSV_MULTILINE XSLT removes the CSV quoting from comments; the Mapping serves `"Opened from the ""Finance"" share"` with the quotes left in.
- **Structure over free text.** NESTED_AUDIT XSLT writes `File/Size` and a `classification` data item; WINDOWS_SECURITY XSLT writes `LogonType`; APACHE_ACCESS XSLT writes `Permitted` and turns a 401 with a user name into a failed logon. The Mappings leave all of these in `Description`.
- **Nested data.** NETFILTER XSLT keeps the embedded packet whole; the Mapping loses its addresses.
- **Who did what to whom.** AUDITD_AUSEARCH XSLT writes `sudo` as dave (source user) authenticating as root (subject); the Mapping writes root for both.
- **Generic parsers.** SYSLOG XSLT parses the syslog header and classifies the message in the stylesheet, so an unseen message is marked unexpected. SYSLOG Mapping's parser matches only `<word> password for <user> from <ip> port <n> <proto>`; any other line is dropped by the parser with an error.
- **Deliberate skips with reasons.** APACHE_ACCESS XSLT skips Apache's internal dummy connection and an idle 408, each with a stated reason; the Mapping writes them as events.

Token cost was similar: about 940,000 for the 13 Mapping sessions and 904,000 for the 13 XSLT sessions. Seven Mapping sessions had at least one refused mapping before one passed.

### Grades

| Feed | Mapping | XSLT |
|---|---|---|
| APACHE_ACCESS | **poor**: malformed request text lost, refused CONNECT reads as success, device name invented | **good**: thorough kinds and outcomes; empty `Device`, generic `Object` rather than `Resource` |
| AUDITD | **acceptable**: right events; contradictory `USER_START res` lost, parser cuts quoted values at a space | **good**: right events, every field kept; feed name written as `Environment` |
| AUDITD_AUSEARCH | **poor**: arguments garbled, six logons per login, root logon for sudo, `(invalid user)` lost | **poor**: six logons per login, `?` and `(invalid user)` as user ids, connect in progress written as failed view |
| CSV_MIXED | **good**: all six records right | **good**: all six right; raw code replaced by label in `TypeId` |
| CSV_MULTILINE | **acceptable**: right events; comments served with CSV quoting left in | **good**: comments unquoted, multi-line text intact |
| FIXED_WIDTH | **good**: right events, raw detail kept; `REVOKED` read as `AccountLocked`; parser not column-based | **good**: right events; parser not column-based |
| NESTED_AUDIT | **acceptable**: right events; size and classification only in free text | **good**: size and classification structured; entry id dropped |
| NESTED_ENTRIES | **good**: three logons, nothing lost | **good**: three logons; empty `Environment` |
| NETFILTER | **poor**: two records lost, verdicts guessed, embedded packets and protocol lost, ICMP errors as `Connect` | **acceptable**: all fields kept, but no transport protocol, verdict guessed by pattern with a silent default |
| RECORDS_JSON | **good**: all 12 right | **good**: all right; empty `Environment` |
| RECORDS_JSONL | **good**: all 12 right | **good**: all right |
| SYSLOG | **acceptable**: right events; parser accepts one message shape only, authentication method lost | **good**: generic parser, unseen messages marked unexpected |
| WINDOWS_SECURITY | **acceptable**: right events; logon type and domain only in free text | **good**: logon type mapped; `Environment` invented from the feed name |


## 3. The feeds

### 3.1 APACHE_ACCESS

35 lines of Apache combined log, with an offset (`+0100`), IPv6 clients, authentication failures, WebDAV, a TLS handshake on a plain port, attack probes, a `CONNECT`, and an idle 408.
The sample held lines 1 to 28 (and line 29 in a later round).

#### Mapping

**Quality**

- All 35 lines become events. Times are right: `21/Sep/2025:23:58:01 +0100` becomes `2025-09-21T22:58:01.000Z`. The client address is in `EventSource/Client`, the authenticated user in `EventSource/User`, `-` users are left out. Probes are kept faithfully: the path traversal (line 12), the JNDI strings (line 13) and escaped bytes (lines 16, 17) arrive unchanged.
- **Malformed request lost.** Line 11, `"\x16\x03\x01\x02..." 400`, becomes event 11 with `TypeId` `400`, a `Network/Connect` holding only the source address, and `Description` `ident=- bytes=392 referrer=- userAgent=-`. The request text is nowhere in the event: kind `noRequest` tests `$method`, which reads `request`, so `remaining` counts `request` as read.
- **Outcome missing where it matters.** Kinds `noRequest` and `connect` write no `Outcome`. Line 20, `CONNECT www.example.com:443` refused with 405, becomes a `Network/Connect` to `www.example.com:443` with the 405 only in `Description` (`status=405`). An absent `Success` is read as true, so an open-proxy probe that was refused reads as a connection made. Line 11 (400) and line 23 (408) are the same.
- **Device invented.** `EventSource/Device/HostName` is the constant `'LF18N-APACHE'` on every event. The log does not name the server.
- **HTTP version lost.** `$path` strips ` HTTP/x.y` and `remaining` counts `request` as read, so no event says whether the request was HTTP/1.0, 1.1 or 2.0.
- **Wrong kind of object.** URLs are written as `View/File/Path`, `Update/After/File/Path` and `Delete/File/Path`. The schema has `Resource` with `URL`, `HTTPMethod`, `HTTPVersion`, `UserAgent` and `Referrer`; a developer would use it. The referrer, user agent and size sit in `Description` as text.
- **Authentication failures not recognised.** Lines 7 and 8 (401 for users `admin` and `root`, from `curl`) are failed `View` events with `EventSource/User/Id` set to the name that failed. They are password guesses and belong in `Authenticate`.
- `SSTP_DUPLEX_POST` (line 22, a VPN probe) is listed with the write methods and becomes an `Update` of a file.
- The `success` table lists 28 status codes, 13 of which the stream never held (202, 301, 303, 307, 308, 403, 409, 410, 414, 429, 501, 502, 504). They are standard codes with standard meanings, so this is knowledge rather than guessing, but any other status (416, 421, 499 from a proxy in front) holds the stream.

**How the quality could be improved**

- In the mapping: write `View/Resource/URL` (and `HTTPMethod`, `HTTPVersion`, `UserAgent`, `Referrer`) instead of `File/Path`; add `Outcome/Success` from `$success` to `noRequest` and `connect`; write the raw request into the event for `noRequest`; add an `authenticate` kind for 401 with a user; read the device from stream metadata or leave the name out.
- In Learning Flow (checks): extend the undecided-outcome check to kinds. Where one kind reads a field through a success table and another kind of the same mapping leaves that field to `remaining` and writes no `Success`, refuse it.
- In the mapping language: fix `remaining` so that a field is counted as written only when its value reaches the event (see section 4).
- In Learning Flow (prompting): tell the model not to invent a device name, and say which stream metadata is available for it.

**Risks of doing so**

- `Resource` is the right element, but pushing the model towards it by name over-fits the prompt to web logs; guidance carried by the schema's own documentation is safer than a rule in the prompt.
- Reading 401 with a user as a logon failure is an interpretation. A 401 can also follow an expired session. The kind should be reviewed by a person, not assumed.
- The outcome check across kinds could refuse legitimate mappings where a status genuinely does not apply to one kind. It needs a way for the model to say so, and such an escape becomes a habit if it is easy.
- Taking the device from metadata gives the sender's address, which for a forwarded log is the forwarder, not the web server.

#### XSLT

**Quality**

- The most careful of the 26. The stylesheet computes a `kind` for each record and has an `Unexpected` marker for a status outside 200 to 599, a non-`-` ident, a non-numeric size, an unknown method and a request line it cannot read.
- 401 with a user name becomes `Authenticate/Logon` with `Success` false (lines 7, 8). 401 without one becomes a failed `View` with `Permitted` false (line 6). `POST` and `PUT` returning 201 become `Create`, other `POST` and `PUT` become `Update`. The malformed request (line 11) keeps its text as the object id with type `Malformed HTTP request`. `CONNECT` and `SSTP_DUPLEX_POST` are a failed `Create` of an `HTTP tunnel`, with the status.
- Protocol, referrer and user agent are kept in the object description; status and size in the outcome description.
- Two records are deliberately skipped, each with a reason: Apache's internal dummy connection (line 5) and the idle 408 (line 23). Both are defensible. A flood of 408s is how a slow-request attack shows, so the second skip loses something an analyst might want.
- **Empty device.** `Device` holds the `RemoteHost` and `RemoteAddress` metadata, and in every sample output it is an empty element. That is honest, but an event with no device is hard to use.
- **Hidden decisions.** `matches($status, '^[23]')` decides success by class. `Permitted` false is written for 401, which is an authentication failure, not a permission one.
- Like the Mapping it does not use `Resource`; it uses a generic `Object` with the URL as `Id`.
- Lines 30 to 35 were not in the sample. By the stylesheet's logic they become: `View` (30, 32, 34, 35), failed `Update` (31 with 500, 33 with 413). This is inferred, not seen.

**How the quality could be improved**

- In the stylesheet: use `Resource`; write 401 without `Permitted`; keep the idle 408 as an event, or count skips so that a flood is visible; give the device a name from the feed's configuration.
- In Learning Flow (checks): run the draft over the whole held stream before review and show the reviewer the outputs for records the sample did not hold.
- In Learning Flow (prompting): say what the event's device should be when the log does not name its host.

**Risks of doing so**

- Keeping every 408 and dummy connection adds noise; on a busy server the dummy connections outnumber real events of interest.
- Running the draft over the whole stream costs processing time for each draft and may hold up review on large streams.
- A device name taken from configuration is only as right as the configuration; one feed often carries several servers.


### 3.2 AUDITD

23 lines of raw `auditd` output forming 8 events (serials 20000 to 20007): three logins and five `execve` calls.
Record 20006 is a trap: `USER_LOGIN res=failed` followed by `USER_START res=success`.
The sample showed record 20006 with only its first line, and did not hold 20007.

#### Mapping

**Quality**

- 8 events for 8 records. Epoch times are right (`1758446102.100` becomes `2025-09-21T09:15:02.100Z`). Logins are `Authenticate/Logon` with the login user (`auid`, not the `uid=root` of `sshd`), the client address and the outcome from `USER_LOGIN`; the failed login (event 7) is `Success` false. Executions are `Process/Execute` with `exe`, the arguments, the process id and the outcome.
- **The contradiction in record 20006 is lost.** Event 7's `Description` lists `USER_START` fields but not `USER_START.res=success` or `USER_START.op=PAM:session_open`. The mapping reads `res` and `op` only under `USER_LOGIN`, yet `remaining` leaves out every field of that name. An analyst cannot see that a session was opened after a login recorded as failed.
- `TypeId` is `SYSCALL` for every execution, which says nothing; the syscall name is consumed by a table and dropped from `Description`.
- `Client/HostName` holds an IP address (`10.0.0.20`), copied from `hostname=`.
- `Arguments` is `data[@name='EXECVE']/data[position() > 5]`: right for this parser's output, wrong as soon as the parser writes one field more or fewer.
- **Parser.** Values are read with `"?([^"\s]*)"?`, which stops at the first space: `a1="my file.txt"` would become `my`. The second, quoted half is lost without an error. (Read from the pattern; no such value is in the stream.) Lines of one event are grouped only when adjacent.
- Robustness is otherwise sound: a syscall other than `execve`, `success=no`, a login `op` other than `login`, or a record whose first line is neither `USER_LOGIN` nor `SYSCALL` holds the stream.

**How the quality could be improved**

- In the mapping: use the syscall name as `TypeId`; select arguments by name; write `USER_START`'s result as a data item of its own.
- In the parser: read quoted values to the closing quote, as the XSLT session's parser does.
- In the mapping language: `remaining` must tell `USER_LOGIN/res` from `USER_START/res` (section 4).
- In Learning Flow (sampling): never cut a record. The sample must end on a record boundary as the parser sees it.

**Risks of doing so**

- Selecting `a1`, `a2`, ... by name needs a pattern on the field name, and the language refuses `matches()` with a string. Allowing it for names opens a door the language closed on purpose (section 4).
- A path-aware `remaining` produces longer descriptions, since same-named fields on other lines are no longer dropped. For auditd that is mostly repetition (`pid`, `uid`, `ses` on every line).
- Ending the sample on a record boundary needs the parser, which does not exist when the sample is first taken. Re-cutting the sample after the parser is learned changes what the model was shown part-way through a session.

#### XSLT

**Quality**

- Same events as the Mapping for the seven records in the sample, with `TypeId` `USER_LOGIN` or `EXECVE`. Arguments are built from `argc` and the names `a1` to `aN`, not from position.
- `Description` lists every field of every line, prefixed with the line's type, so nothing is lost. For record 20006 on the whole stream it would include `USER_START.res=success` beside `USER_LOGIN.res=failed` (inferred: the sample's copy of the record had one line).
- Every assumption is guarded: an unknown line type, a login `op` other than `login`, a result other than `success` or `failed`, a syscall other than `execve`, and a record with neither a login nor a syscall each write `Unexpected`.
- The parser reads quoted values whole.
- **`Environment` holds the feed name** (`LF18N-AUDITD-EVENTS`). That is not an environment.
- `Client/HostName` holds an IP address, as in the Mapping.
- Neither transformation treats a failed login followed by an opened session as worth flagging; both write one failed logon.

**How the quality could be improved**

- In the stylesheet: leave `Environment` to configuration; write the client address only as `IPAddress` when `hostname` is an address.
- In Learning Flow (prompting, both languages): say where `System/Name` and `Environment` come from, so the model stops filling them from whatever is to hand.

**Risks of doing so**

- If Learning Flow supplies `Environment` itself, a feed that carries several environments is labelled with one.
- Testing whether `hostname` is an address is a pattern match on a value: harmless in XSLT, and exactly what the mapping language forbids, so the two languages would drift further apart on this point.


### 3.3 AUDITD_AUSEARCH

76 lines of `ausearch -i` output: 27 events separated by `----`, with interpreted values, US dates with no zone, values containing spaces, and 21 audit record types.
This is the hardest feed of the 13.
Both sessions were shown the remaining records in later rounds, so both saw nearly the whole stream; both were also shown record 20423 as a lone `PROCTITLE` line because the sample ended there.

#### Mapping

**Quality**

- 27 events for 27 records. Dates are read month first (`09/21/2025`), correctly. The `openat` of `/etc/shadow` that failed with `EACCES` is a failed `View` of that file by erin (event 10). `USER_CMD` is a `Process/Execute` of `systemctl restart nginx` by dave (event 14). Service stop and start, user and group creation, and the SIGSEGV are each given a sensible event.
- **Arguments garbled.** `$args` is `string-join(data[@name='EXECVE']/data[position() > 2]/@value, ' ')`. The parser's `EXECVE` line holds `node`, `date`, `time`, `serial`, `argc`, `a0`, `a1`..., so `Arguments` is `23:58:09.350 20416 2 cat /etc/hosts` (event 9), `23:59:00.044 88123 5 pg_dump -Fc -f /var/backups/nightly dump.pgc sales` (event 12) and the same for `tar` (event 18). `Command` is `a0` (`cat`), not the executable's path.
- **Six logons per login.** Table `action` gives `Logon` to `USER_AUTH`, `USER_ACCT`, `CRED_ACQ`, `LOGIN`, `USER_START` and `USER_LOGIN`. Events 1 to 6 are six successful logons by dave within 46 ms. Accounting, credential acquisition and session opening are not logons. `USER_END` and `USER_LOGOUT` are two logoffs (events 26, 27).
- **Sudo read as a root logon.** Line 43 is `sudo` opening a session: `uid=dave auid=dave ... acct=root`. Event 15 is `Authenticate/Logon` with both `EventSource/User/Id` and `Authenticate/User/Id` set to `root`. The person who acted, dave, is only in `Description` as `USER_START.uid=dave`. The cron session (event 11) is likewise a root logon.
- **Lost markers.** Line 16 has `acct=(invalid user)`; `$acct` strips anything in brackets and `remaining` counts `acct` as read, so event 8 has an empty `Authenticate/User` and no trace that the name was invalid. Line 14's `acct=?` likewise leaves an empty `Authenticate/User` element (event 7). `uid=unknown(100999)` is stripped the same way: events 12 and 20 have no user at all, and the number survives only because `gid` happens to repeat it.
- **Misleading configuration change.** Line 68 is `auditctl` adding a watch rule with key `sudoers`. Event 23 is `Update/After/Configuration/Name` `sudoers`, success. That reads as "the sudoers configuration was changed". The operation (`add_rule`) is in `Description`.
- **A kind learned from a cut record.** Kind `proctitle-only` exists because the sample showed record 20423 without its `SYSCALL` line. No whole record is of this kind. If one ever arrives it becomes an execution with no user and no outcome.
- The `connect` (event 19) has no outcome, though the record says `success=no exit=EINPROGRESS`. For a non-blocking connect that is arguably right, but it was not decided; the field was just left to `Description`.
- `openat` is a kind only with `a2=O_RDONLY`. Any other flag holds the stream: safe, and narrow.
- `TypeId` is `SYSCALL` for `execve`, `openat` and `connect` alike.
- **Parser.** Values run to the next ` name=`, which is how values with spaces are kept, and how a command such as `env A=b ls` would be split. `saddr={ saddr_fam=inet laddr=... lport=443 }` is parsed as `saddr={` and `lport=443 }`, and the mapping strips non-digits to recover the port.

**How the quality could be improved**

- In the mapping: select arguments by name; use `exe` for `Command`; give only `USER_LOGIN` (and perhaps `USER_AUTH`) the action `Logon` and write the others as what they are, or skip them with a reason; for a session opened with `acct` different from `auid`, keep `auid` as the source user; write the audit rule as a created rule, not a configuration named `sudoers`; keep `(invalid user)` and the numeric uid; drop `proctitle-only`.
- In the mapping language: a way to select a run of numbered fields by name (section 4), and a fixed `remaining`.
- In Learning Flow (checks): refuse a slot whose value contains the record's own time or serial when the slot is not the time. That would have caught the arguments.
- In Learning Flow (sampling): end the sample on a record boundary.
- In Learning Flow (prompting): this feed needs to know what the audit record types mean. Either supply a short reference for well-known formats, or ask the model to state what each type is before it maps it, so that a reviewer can see "USER_ACCT: logon" and object.

**Risks of doing so**

- Deciding that only `USER_LOGIN` is the logon is itself a judgement about PAM. On a host that logs `USER_AUTH` but not `USER_LOGIN` (a service using PAM without a login), logons would vanish. Skipping records is harder to notice than duplicating them.
- A reference for "well-known formats" is a maintenance burden and invites the model to apply the wrong reference to a log that only looks like auditd.
- The time-in-slot check is a heuristic over-fitted to this fault; a legitimate description that quotes the time would be refused.
- Keeping `(invalid user)` and `unknown(100999)` as user ids puts placeholders where ids belong (the XSLT draft does exactly that, below). They belong in a data item, which the mapping must then write for one kind only.

#### XSLT

**Quality**

- Better than the Mapping on most records. `execve` uses `exe` for `Command` and builds arguments from the `a1`..`aN` fields, quoting those with spaces: `-czf "/tmp/backup 2025.tgz" --exclude=*.log "/home/grace/My Documents"`. `sudo` is dave (source user) with subject root. The audit rule is `Create` of an object of type `Audit rule` named `sudoers`. `unknown(100999)` becomes user `100999`. The SIGSEGV is a `Process/Terminate` of postgres with the signal in the outcome. `Description` carries every line of the record.
- Thorough guards: an unknown type, `op`, result, syscall, a missing user, command, unit or account each write `Unexpected`.
- **Six logons per login**, exactly as the Mapping: the `kind` expression lists the same six type and `op` pairs as `logon`.
- **Placeholders as user ids.** Line 14 gives `Authenticate/User/Id` `?`; line 16 gives `(invalid user)` as both the source user and the subject. The guard tests for an empty or `unset` subject, not for `?`.
- **Connect in progress written as a failure.** Line 58 (`connect ... success=no exit=EINPROGRESS`) becomes a `View` of an object of type `Network connection`, `Success` false. `EINPROGRESS` on a non-blocking socket is not a failure, and a network connection is not something viewed; the schema has `Network/Connect`. An analyst looking for the upload by `curl` to `198.51.100.7:443` sees a failed view.
- **Every `openat` is a `View`**, whatever its flags. A write to `/etc/shadow` would be reported as a view.
- The process id is only in `Description`.
- `Environment` is `stroom:feed-name()`, which was empty in every sample output: an empty `Environment` element.
- The same `PROCTITLE`-only branch learned from the cut record.
- Handles `DEL_USER`, `DEL_GROUP` and `CRED_DISP`, which the stream never held. These are standard types and the handling is plausible, but it is untested.
- The time pattern requires exactly three fraction digits; the parser's pattern requires the same.

**How the quality could be improved**

- In the stylesheet: as for the Mapping on logons; treat `?` and bracketed placeholders as "no user" and keep the text in a data item; write `connect` as `Network/Connect` and treat `EINPROGRESS` as not failed, or leave the outcome out; decide `View` or `Update` from the `openat` flags and write `Unexpected` for flags not seen; add `ProcessId`.
- In Learning Flow (checks): a check that no user id in the sample's output is `?`, `-`, `unset`, `(null)` or wholly bracketed would catch placeholder ids in both languages.
- In Learning Flow (checks): XSLT drafts are not held to the "no decision outside a table" rule. A lighter version of the hidden-decision experiment could be run on them and its findings shown to the reviewer rather than used to refuse.

**Risks of doing so**

- A list of placeholder strings is never complete and will one day reject a real account named `unset`.
- Treating `EINPROGRESS` specially is one errno among many; the model would be encouraged to special-case more of them from memory.
- Running the decision experiment on free XSLT will report many decisions that are deliberate and correct (this draft has dozens). If the reviewer is shown all of them, the report will be ignored.


### 3.4 CSV_MIXED

A header line and six rows: time, who, where, what (`logon` or `logoff`).

#### Mapping

**Quality**

- Six events for six rows; the header is consumed by the parser as column names. `Authenticate/Logon` or `Logoff`, the user, the time, the raw code as `TypeId`.
- `where` (`warehouse`, `office`, `shop`) is written as `Device/Location/Site`. That is a reasonable reading of the column name, and a guess; nothing says these are sites rather than device names. The event has no device name at all.
- `Environment` `Production` and `System/Name` `LF18N CSV mixed events` are invented.
- A new value of `what` holds the stream. A renamed column gives "the record has no time" and holds the stream. The parser splits on commas with no quoting.

**How the quality could be improved**

- In Learning Flow (prompting or configuration): supply `System/Name` and `Environment` from the Learning Flow document, so that neither language makes them up. This applies to all 26 and is not repeated in every section below.
- In the mapping: nothing else worth changing on this evidence.

**Risks of doing so**

- A system name from the document is one name per feed; feeds that carry several systems need it from the data, and a rule that it comes from configuration would stop the model reading it where the record does hold it (as `auditLog/@application` does in NESTED_AUDIT).

#### XSLT

**Quality**

- The same six events (three unique rows of the sample seen; the rest inferred from identical shape). A value of `what` other than `logon` or `logoff` writes `Unexpected`.
- `TypeId` is the label `Logon` or `Logoff`, not the raw code; with two codes nothing is lost.
- `System/Name` is `LF18N`, `Environment` `Production`: invented.
- The time pattern requires milliseconds and an offset.

**How the quality could be improved**

- In the stylesheet: keep the raw code as `TypeId`.
- In Learning Flow (prompting): state that `TypeId` is the source's own code where it has one.

**Risks of doing so**

- A fixed rule for `TypeId` is wrong for sources with no code of their own (Apache), where the model has to compose one; the rule needs that exception spelt out or the model will copy something unsuitable.


### 3.5 CSV_MULTILINE

20 records over 26 lines: a CSV with no header, whose last column is a comment that may be quoted, contain doubled quotes and run over two lines.

#### Mapping

**Quality**

- 20 events for 20 records, including the six whose comment spans two lines. `View` or `Delete` of the named file by the user at the workstation, with the right time.
- **Comments are served with their CSV quoting.** Event 2's `Description` is `"Opened from the ""Finance"" share"`, quotes and doubled quotes included; event 5's, which was not quoted in the input, is `Routine access`. The same comment therefore appears in two forms (events 1 and 5: `"Routine access"` and `Routine access`), which breaks searching and grouping on it. The parser captures the quoted field whole and the mapping copies it with `string()`.
- The file is `File/Name`; these look like documents (`board pack.pdf`), and either is defensible.
- **Parser.** The first five columns are `[^,\n]+`: a file name containing a comma, even a quoted one, shifts the columns, and an empty column fails the line. Tried outside Stroom, `...,VIEW,"plan, final.pdf","Routine access"` gives the object `"plan` and the comment ` final.pdf","Routine access"`: a wrong event, not a held one.

**How the quality could be improved**

- In the mapping: unquote the comment. The guide says a value may unquote; the model did not.
- In Learning Flow (checks): flag a slot whose values in the sample both start and end with a quote, or hold doubled quotes, when the input is delimited text.
- In the parser: quote-aware fields in every column.

**Risks of doing so**

- A quote check would misfire on fields that legitimately hold quoted text (a command line, a search term).
- Unquoting in the mapping needs `replace()` writing a quote character, close to what the language refuses when it writes letters; the rule's edge must be clear or sessions will burn rounds on refusals.
- A fully quote-aware parser for CSV in Data Splitter is long, and a longer learned pattern is harder for a reviewer to check.

#### XSLT

**Quality**

- The same events for the 16 unique records of the sample; the other four repeat shapes already seen. Comments are unquoted correctly, with doubled quotes reduced and line breaks kept: `Opened from the "Finance" share`.
- An action other than `VIEW` or `DELETE` writes `Unexpected`.
- The comment is written as `Document/Description`. It describes the access, not the document; `EventDetail/Description` or the outcome would be more accurate.
- `System/Name` is the feed name.
- The parser has the same comma weakness as the Mapping's.
- It took three transform rounds (two fell short on conformance) and 86,000 tokens against the Mapping's 18,000.

**How the quality could be improved**

- In the stylesheet: move the comment to `EventDetail/Description`.
- In the parser: as for the Mapping.

**Risks of doing so**

- Moving the comment changes nothing an analyst relies on today, but any change to a draft after its checks have passed needs the checks run again; a small tidy-up costs a round.


### 3.6 FIXED_WIDTH

30 lines of a mainframe sign-on log in fixed columns: time, user, terminal, action, result, detail.
The sample held lines 1 to 24.

#### Mapping

**Quality**

- 30 events for 30 lines. `Authenticate/Logon` or `Logoff`, user, terminal as the device, `Success` from `GRANTED` or `DENIED`, the raw detail in `Description`, and a schema `Reason` for failures.
- **`REVOKED` is read as `AccountLocked`.** That is a fair reading of a revoked user id, and it is the model's reading; `IncorrectPassword` for `BAD PASSWORD` is safe. The raw text is kept beside it, so nothing is hidden.
- The `reason` table reads the free-text detail column. Four values today; any new wording holds the stream.
- The terminal (`TSO01`, `BATCH1`, `CICS1`) is written as `Device/HostName`. These are subsystem or terminal names, not hosts.
- Times have no zone and are read in the stream's zone, which is all that can be done.
- **Parser is not fixed width.** It is `(\d{14})(\S+)\s*(\S+)\s*(\S+)\s*(\S+)\s*(.*?)\s*$`: tokens split on spaces, with optional spaces. Tried outside Stroom: an eight-character user that fills its column (`MALLORY1TSO01`) merges with the terminal and shifts every later field; a line with a field missing is still matched by splitting a word (`LOGON` becomes action `LOGO` and result `N`). Both end as unknown codes and hold the stream, so no wrong event is served, but the reason given would be baffling.

**How the quality could be improved**

- In the parser: cut by column (`(.{14})(.{8})(.{8})(.{8})(.{8})(.*)`), which is what the format is.
- In Learning Flow (prompting): when every line of the sample has its fields at the same offsets, tell the model so and give the offsets.
- In the mapping: leave `Reason` out for `REVOKED`, or keep it and have the reviewer confirm it.
- In Learning Flow (review): list for the reviewer every table row whose meaning is not a copy or a case change of its code, as "meanings the model supplied".

**Risks of doing so**

- Column offsets worked out from 24 lines are over-fitted if the sample happens not to hold a long value; a wrong offset cuts values silently, which is worse than the present fault.
- A list of supplied meanings will be long for feeds like Apache and auditd, and a reviewer who approves 40 rows at a glance has added no assurance.

#### XSLT

**Quality**

- The same events for the 24 lines of the sample; lines 25 to 30 repeat shapes already seen (inferred). Unknown actions and results write `Unexpected`.
- `TypeId` is composed (`Authenticate-Logon-Denied`), which loses nothing here. The detail is `Outcome/Description`; no schema `Reason` is attempted, which is the more cautious choice.
- `System/Name` is the feed name.
- **Parser**: the same token pattern with `\s+`. The full-column user name shifts fields in the same way; a line with a missing field does not match at all, so the parser logs an error and the line is dropped rather than held.

**How the quality could be improved**

- In the parser: cut by column.
- In Learning Flow (checks): treat a line the parser does not match as an unexpected record that holds the stream, in both languages (section 4).

**Risks of doing so**

- Holding the stream on any unparsed line makes every blank line, banner or truncated last line a relearning. Parsers would need an explicit way to skip such lines, and the model will be tempted to write a catch-all skip.


### 3.7 NESTED_AUDIT

An XML audit log from an application, `DocVault`: eight entries (login, open, logout) with nested actor, session and document elements.

#### Mapping

**Quality**

- Eight events for eight entries. Logon and logoff as `Authenticate`, opening a document as `View/File/Path`, the web host as the device, the client address, the user and the time are all right.
- The document's size and classification, and the actor's department, are kept, but only as text: `Description` is `actor.department=ops id=a2 document.size=48213 document.classification=internal`. The schema has `File/Size`, and an analyst will want to search on classification.
- `System/Name` is the constant `'DocVault'` although the input states it (`auditLog/@application`). If the same feed carried another application the constant would be wrong and nothing would notice.
- A new value of `did` holds the stream.

**How the quality could be improved**

- In the mapping: write `View/File/Size`, and classification and department as `Data` items; read `System/Name` from the document.
- In the mapping language: reading a value from outside the record (the root's attributes) needs to be possible and documented. If it is not possible today, that is the reason for the constant.
- In Learning Flow (prompting): prefer a schema element to `remaining` wherever one fits; `remaining` is for what is left after that.

**Risks of doing so**

- Letting expressions reach outside the record weakens the rule that each record is translated on its own; the allowance should be for ancestors only, never siblings.
- Pressing the model to find a schema element for everything produces forced fits (classification written into an element meant for something else). `Data` items are the honest fallback and the prompt should say so.

#### XSLT

**Quality**

- The same events for the seven entries of the sample (the eighth repeats a shape). `File/Size` is written, classification is a `Data` item on the file, department a `Data` item on the user, and `System/Name` is read from `auditLog/@application`. `TypeId` is `DOCVAULT_LOGIN` and so on.
- **The entry id (`a1`..`a8`) is dropped.** It is the only field that ties an event back to its source record.
- `Environment` is the feed name.
- A value of `did` other than the three known writes `Unexpected`.

**How the quality could be improved**

- In the stylesheet: keep the entry id, as a `Data` item or in `Description`.
- In Learning Flow (checks): for XSLT, report input fields whose values appear nowhere in the output for any record of the sample. `remaining` gives the Mapping this for free; XSLT drafts have no equivalent.

**Risks of doing so**

- A field-coverage report on XSLT cannot tell a dropped field from one deliberately transformed (a time, a code), so it will list false losses; shown as a hard failure it would push the model to dump everything into `Description`.


### 3.8 NESTED_ENTRIES

Three login entries in a small XML log.

#### Mapping

**Quality**

- Three `Authenticate/Logon` events with the user, host and time; the entry id is kept in `Description`.
- With one code in the sample the table has one row: the first logout holds the stream. That is the design working.
- `System/Name` is a constant although `log/@application` states it.

**How the quality could be improved**

- As for NESTED_AUDIT Mapping on `System/Name`. Nothing else.

**Risks of doing so**

- As for NESTED_AUDIT.

#### XSLT

**Quality**

- The same three events, with `Description` `Entry e1`. `System/Name` is read from the document.
- `Environment` is `stroom:meta('Environment')`, empty in the sample output: an empty required element.
- It needed a second round after falling short on conformance.

**How the quality could be improved**

- In Learning Flow (checks): refuse an empty `Environment` or `System/Name` in the sample's output, or better, supply both.

**Risks of doing so**

- Refusing an empty element pushes the model to fill it with a constant such as `Production`, which is the invention seen in every Mapping. Supplying the value is the only fix that does not trade one fault for the other.


### 3.9 NETFILTER

30 kernel log lines from two firewalls: IPv4 and IPv6, TCP, UDP, ICMP errors with an embedded packet in square brackets, ESP, a protocol given as a number, fragments, and 19 different rule prefixes.
The sample held lines 1 to 24.

#### Mapping

**Quality**

- **Two records lost.** Lines 25 and 30 produced no record. The parser splits the packet text on spaces and accepts `NAME=value`, a bare upper-case word, or bracketed hex; `FRAG:185` (line 25) is none of these, and neither is `(07070400000000)` inside the embedded packet (line 30), whose inner pattern does not allow it. `served-errors.txt` holds both parser errors. 28 events were served and the stream was not held.
- **Verdicts are guessed from names.** Table `netaction` gives each prefix `Deny` or `Connect`. `-DROP` as `Deny` is safe. The rest is reading meaning into a label an administrator typed: `FW-IN-ICMP`, `FW6-IN-ND`, `FW-LAN-REDIRECT`, `FW-IN-FRAG`, `FW-IN-VPN` and `FW-DMZ-WEB` are `Connect`; `FW-IN-PING-LIMIT`, `FW-SCAN-XMAS` and `FW-SCAN-NULL` are `Deny`. A netfilter log line records that a rule logged a packet, not what became of it. The table also has rows for `FW6-FWD-NEW`, `FW-FWD-DROP` and `FW6-FWD-DROP`, which the stream never held.
- **ICMP errors as connections.** Events 6, 7, 8, 9, 19, 20, 25 and 28 are ICMP unreachable, time-exceeded and packet-too-big messages written as `Network/Connect` from the router that sent them.
- **Embedded packets lost.** For those events `Description` has `embedded.LEN`, `embedded.TTL`, `embedded.ID` but not the embedded `SRC`, `DST`, `PROTO`, `SPT` or `DPT`: the mapping reads fields of those names in the outer packet, and `remaining` drops them everywhere. Event 6 no longer says the unreachable message was about `203.0.113.2:40112` to `192.0.2.53:53`. That is the part of an ICMP error an analyst needs.
- **Protocol lost.** Table `transport` turns `ICMPv6`, `ESP` and `47` into `Other`, and the raw value is dropped. Events 26 (ESP) and 27 (protocol 47, GRE) both say `Other`, as do all six ICMPv6 events. The table has rows for 12 protocols the stream never held.
- What is right: source and destination addresses and ports, the firewall as the device, the prefix as `TypeId`, the year (2026, from when the stream arrived), and interfaces, MAC, flags, ICMP type and code, UID and GID in `Description`.
- `Description` is noisy: `packet.flag=OPT packet.OPT=0204...`, and `embedded= trailer=` on every event without them.

**How the quality could be improved**

- In the parser: accept any token (`NAME=value`, `NAME:value`, bare word, bracketed hex) in both the outer and the embedded packet.
- In Learning Flow (checks): a parser error on a served stream must hold it. A line that yields no record is at least as unexpected as an unknown code. Before promotion, run the parser over the whole stream, not the sample.
- In the mapping: use `Deny` only where the prefix says so, and a neutral element for the rest, with the prefix kept as `Rule` and `TypeId`; keep the raw protocol in a data item beside `TransportProtocol`; do not write ICMP errors as `Connect`.
- In the mapping language: fix `remaining` for nested fields and for fields read only through a table whose meaning is not a copy.
- In Learning Flow (checks): on a first learning, refuse table rows for codes the sample does not hold when the table's codes are the source's own labels. Rows for unseen codes are meant for relearning.

**Risks of doing so**

- Holding on every parser error will hold real firewall streams often at first; kernel logs carry odd lines. Each hold is a relearning and a delay to all data behind it.
- A "neutral" verdict for unknown prefixes is a default by another name. If the language offers one, models will use it everywhere and the tables' value is gone. It is safer to ask a person what each prefix does, once, and store the answer.
- Refusing rows for unseen codes would also refuse the Apache status table's sensible extra rows. Telling "the source's own labels" from "a published code set" is itself a judgement the validator cannot make reliably.
- Running the parser over a whole large stream before promotion costs time, and shows the model nothing unless failures are fed back as further rounds, which costs tokens (this session already used 158,000).

#### XSLT

**Quality**

- The parser reads each packet as a run of `NAME`, optional `=`, value, and tolerates everything in this stream. Tried outside Stroom, line 25 gives `FRAG` with value `:185` and line 30 keeps the embedded `OPT`. By the stylesheet's logic both become events, so all 30 lines would be served. This is inferred: lines 25 to 30 were not in the sample.
- `Description` holds the outer packet's fields and then `[embedded packet: SRC=... DST=... PROTO=UDP SPT=40112 DPT=53 ...]` in full. Nothing is lost. `Rule` is written with the prefix.
- **No transport protocol.** `PROTO` is only in `Description`. TCP and UDP events are not distinguishable by a structured field.
- **Verdict by pattern, with a silent default.** A prefix containing `DROP`, `REJECT` or `DENY` is `Deny`; `NEW`, `ACCEPT` or `ALLOW` is `Permit`; anything else is `Receive`. `FW-FWD-NEW` as `Permit` is a guess. `Receive` for the rest (ICMP, scans, rate limits, VPN) is more honest than the Mapping's `Connect` or `Deny`, but it is an `otherwise`: a new prefix such as `FW-IN-BLOCK` would be `Receive` and nothing would relearn.
- Ports are written under `Device/Port` rather than on the source and destination.
- Empty values print as bare names (`OUT` for `OUT=`), indistinguishable from flags.
- `Unexpected` is written only for a record with no prefix, host, source or destination.
- Costly: 246,000 tokens, with a compile failure, a run failure and two short transform rounds.

**How the quality could be improved**

- In the stylesheet: write `TransportProtocol` for the protocols the schema names and keep the raw value; list the known prefixes and write `Unexpected` for others.
- In Learning Flow (checks): show the reviewer each `otherwise` or final `else` that produces event content, with the sample values that reach it.

**Risks of doing so**

- Listing prefixes makes the XSLT as brittle as the Mapping: every new rule name holds the stream. For a firewall whose rules change weekly that may be worse than `Receive`.
- An "otherwise" report on XSLT is easy to defeat by rewriting the default as an explicit pattern; it measures form, not caution.


### 3.10 RECORDS_JSON

One JSON document with a `source` and an array of 12 events: logins with an outcome, logouts with a session object.

#### Mapping

**Quality**

- 12 events for 12 array entries. Logon with `Success` true or false, logoff with no outcome, the API host as device, the client address and port, the user and the time. The session id and length are kept as `session.id=s-0703 session.seconds=240`.
- `System/Name` is the constant `'api-gateway'`, the value of the document's `source`, typed in rather than read.
- The record path is `map/map/array/map`, not anchored with a leading `/` as the guide recommends. It matched nothing nested here.
- Unknown `kind` or `outcome` holds the stream.

**How the quality could be improved**

- In the mapping: read `source` from the document; write the session id as a `Data` item.
- In Learning Flow (checks): refuse an unanchored record path for JSON even when nothing nested matches in the sample.

**Risks of doing so**

- A stricter record-path rule costs a refused round on mappings that are in fact correct.
- As for NESTED_AUDIT on reading outside the record.

#### XSLT

**Quality**

- The same events for the ten array entries the sample's output shows; the last two repeat shapes seen (inferred). `System/Name` and `Generator` are read from `source`. Logoff carries `Session s-0703 lasted 240 seconds`. Unknown kinds and outcomes write `Unexpected`.
- `Environment` is empty in every sample output.
- `TypeId` is a label (`LOGON_SUCCESS`), not the source's `kind`.

**How the quality could be improved**

- As for NESTED_ENTRIES XSLT on `Environment`.

**Risks of doing so**

- As for NESTED_ENTRIES.


### 3.11 RECORDS_JSONL

The same 12 events as JSON lines.

#### Mapping

**Quality**

- 12 events for 12 lines, identical in meaning to RECORDS_JSON. The record path is anchored (`/map/map`).
- `System/Name` `API service` and `Generator` `JSON lines event log` are invented; here the input has no `source` to read.

**How the quality could be improved**

- Supply `System/Name` (section 3.4). Nothing else.

**Risks of doing so**

- As in section 3.4.

#### XSLT

**Quality**

- The same events for the ten lines of the sample; guards for unknown kinds and outcomes; optional client and user handled.
- `System/Name` is the feed name written as a literal (`LF18N-RECORDS_JSONL-EVENTS`), which will be wrong if the stylesheet is reused.

**How the quality could be improved**

- As for the Mapping.

**Risks of doing so**

- As in section 3.4.


### 3.12 SYSLOG

20 lines from `sshd` on two hosts, alternating RFC 3164 (no year, no zone) and RFC 5424 (ISO time): accepted and failed password logons.
The sample held lines 1 to 16.

#### Mapping

**Quality**

- 20 events for 20 lines. `Authenticate/Logon`, `Success` from `Accepted` or `Failed`, the SSH server as device, the client address and port, the user, and both time forms read correctly (the 3164 lines get 2026 from when the stream arrived). The two formats are two kinds with the same event, which is how the language handles two time forms.
- **The parser is the whole translation.** Its two patterns each end `(\w+) password for (\S+) from (\S+) port (\d+) (\S+)$`. The message is parsed in the parser, with `password` as a literal. Tried outside Stroom, none of `Failed password for invalid user admin from ...`, `Accepted publickey for alice from ...` or `Disconnected from user alice ...` matches. On a real `sshd` feed most lines would fail the parser, log an error, and be dropped, and the mapping's tables would never see them to hold the stream.
- **Authentication method lost.** Because `password` is a literal in the pattern it is not a field, and no event says the logon was by password.
- `TypeId` is `Accepted` or `Failed`.
- No `LogonType`, though an SSH logon is plainly remote.
- The syslog priority is kept as a number in `Description`.

**How the quality could be improved**

- In the parser: parse the syslog header only and keep the message as one field, as the XSLT session's parser does.
- In the mapping language: the message then needs taking apart in the mapping. That needs either a `patterns` part (the guide lists it as planned) or parser sub-patterns that fall back to a whole-message field when none matches.
- In Learning Flow (prompting): tell the model that a parser must accept every line of the format, not every line of the sample, and that classification belongs in the transform.
- In Learning Flow (checks): hold the stream on a parser error (section 4).

**Risks of doing so**

- A `patterns` part is a regular expression engine inside the mapping. Whatever it captures can be a decision in disguise (`(Accepted|Failed)`), so its captures must go through tables like any code, or the language's main guarantee is lost.
- A parser with a catch-all message field never fails, so parser errors stop signalling anything; the unexpected-record mechanism then carries all of it, and every unseen `sshd` message holds the stream until a kind or a skip is learned for it. For `sshd` that is dozens of message shapes.

#### XSLT

**Quality**

- The same events for the 16 lines of the sample; lines 17 to 20 repeat shapes seen (inferred).
- The parser reads only the header: priority, time, host, application, process id, and for 5424 the message id and structured data. The stylesheet matches the message against `^(Accepted|Failed) (\S+) for (\S+) from (\S+) port (\d+) (\S+)$` and writes `Unexpected` with the message text when it does not match. An unseen `sshd` line therefore holds the stream instead of vanishing.
- The method is kept: `Outcome/Description` is `Accepted password`, and `Description` is `sshd[4100] ssh2 password authentication, syslog priority 38`.
- `TypeId` is composed from the application: `sshd-logon-success`.
- The 5424 time pattern requires milliseconds and an offset; a sender that writes whole seconds or microseconds, both allowed by the RFC, would fail.
- `Failed password for invalid user admin` does not match the message pattern (three words where one is expected), so it would be held, not misread. Good.
- No `LogonType`.

**How the quality could be improved**

- In the stylesheet: accept the RFC's range of fraction digits; add `LogonType`.
- In Learning Flow (both languages): give XSLT sessions the same time-form service the mapping has, as a function the stylesheet calls with the field and no pattern.

**Risks of doing so**

- A pattern-free time function settles the form from the sample. If XSLT authors can also pass a pattern, two mechanisms disagree; if they cannot, formats the service does not know are stuck.
- `LogonType` `RemoteInteractive` for SSH is right for a shell and wrong for `scp` or a tunnel; the log line does not say which.


### 3.13 WINDOWS_SECURITY

15 Windows Security events in XML: 4624 (logon), 4634 (logoff) and 4688 (process creation), five of each.

#### Mapping

**Quality**

- 15 events for 15 records. Logon with the target user, workstation and address as client, and `Success` true (correct for 4624, which is only ever a success); logoff; process creation with the subject user, the command line and the new process id. The time is right, cut to milliseconds. The event id is `TypeId`.
- `remaining` keeps everything else, including `Task`, `Keywords`, the record id, the logon id and the token elevation type.
- **Logon type and domain are only in free text** (`EventData.LogonType=2 EventData.TargetDomainName=CORP`). The schema has `Authenticate/LogonType`, and the type separates an interactive logon from a network one, which analysts filter on constantly. The user id is `alice` with no domain.
- `Process/Command` is the whole command line; the executable's path (`NewProcessName`) is in `Description`.
- The process id is hex text (`0x1a01`).
- Only three event ids are known. 4625 (failed logon) is not among them and would hold the stream, which is right, and on a real Security log it would happen within seconds.

**How the quality could be improved**

- In the mapping: a `logonType` table (`2` to `Interactive`, `3` to `Network`) into `Authenticate/LogonType`; `NewProcessName` as `Command` and the command line as `Arguments`; domain and user together.
- In Learning Flow (prompting): for a field whose values are a published code set (Windows logon types, event ids), allow rows beyond the sample, and mark them as such for the reviewer.

**Risks of doing so**

- Rows from memory for published code sets are right for Windows logon types and will be confidently wrong for a less familiar product. The reviewer marker helps only if someone checks it.
- Joining domain and user (`CORP\alice`) changes the user id's form; if other feeds write `alice`, correlation across feeds breaks. That is a site decision, not the model's.

#### XSLT

**Quality**

- The same events, with `Authenticate/LogonType` written (`Interactive` for 2, `Network` for 3) and `Unexpected` for any other type or event id. `Command` is the executable and `Arguments` the command line. `Description` is prose: `Windows event 4624, record 1000, channel Security; logon of CORP\alice recorded by WS01$; logon id 0x3e7a0; ...`.
- `Task`, `Keywords`, `Level`, `Opcode`, `Version` and the provider GUID are dropped. Low value, but dropped.
- No `Outcome` on the logon; absent means success, which is correct here.
- The process id is only in `Description`.
- **`Environment` is `substring-before(stroom:meta('Feed'), '-')`**, which gives `LF18N`: an environment invented from the run's name.
- Logon types 5, 7, 10 and 11 are common and each would hold the stream until learned. Safe, and slow to settle.
- The time pattern requires exactly seven fraction digits.

**How the quality could be improved**

- In the stylesheet: write `ProcessId`; keep the dropped system fields; leave `Environment` to configuration.

**Risks of doing so**

- Keeping `Keywords`, `Task` and the GUID lengthens every event for fields nobody searches; on a busy domain controller that is storage, not insight.


## 4. Cross-cutting recommendations for Learning Flow

Ordered by value.

**1. A line the parser cannot read must hold the stream.**
NETFILTER Mapping lost two records to parser errors and served the rest. SYSLOG Mapping and FIXED_WIDTH XSLT would do the same on lines not shaped like the sample. Treat a Data Splitter error on a served stream as an unexpected record, and before promotion run the learned parser over the whole held stream, not only the sample, feeding failures back as another round.
*Risk:* more holds and more relearning, on exactly the messy feeds that already cost most; pressure on the model to write catch-all patterns that never fail, which hides the problem one level down. Pair it with a rule that a catch-all must write a field the transform is obliged to classify.

**2. Fix what `remaining` counts as written.**
A field should be left out of `remaining` only when its own value, at its own place in the record, reaches the event unchanged. Today a field is dropped when a field of the same name is read elsewhere (embedded packets in NETFILTER, `USER_START.res` in AUDITD), when it is read only by a kind's test (the Apache request line), when only part of it is copied (HTTP version), and when a table replaces it with something that is not a copy (`47` to `Other`, `(invalid user)` to nothing).
*Risk:* longer descriptions with some repetition; and where a table's meaning is a faithful translation (`GRANTED` to `true`) the code would now be repeated in `Description` unless "faithful" is defined, which is the same hard question as recommendation 5.

**3. Cut the sample on record boundaries.**
AUDITD record 20006 and AUDITD_AUSEARCH record 20423 were shown to the model cut short. One hid a contradiction; the other produced a spurious kind in both languages. Once the parser exists, re-cut the sample to whole records, and until then prefer a blank line or separator to a byte or line count.
*Risk:* the sample changes under the model mid-session; a separator heuristic is wrong for formats with none.

**4. Supply `System/Name`, `Environment` and the device fallback; do not let the model write them.**
All 13 Mappings say `Production`. Six XSLT drafts write the feed name, a piece of it, or nothing as `Environment`. One Mapping invents a device name. Take these from the Learning Flow document or feed settings, let the transform override them only from a field of the record, and refuse constants for them.
*Risk:* one value per feed is wrong for feeds that carry several systems or environments; refusing constants blocks the legitimate case where the reviewer knows the answer and wants it fixed in the translation. Offer that as a reviewer's setting, not a model's.

**5. Show the reviewer every meaning the model supplied.**
The tables make decisions visible, which is the mapping language's best property, and the reviewer still approved `FW-IN-FRAG: Connect`, `USER_ACCT: Logon` and `REVOKED: AccountLocked`. At review, list each table row whose meaning is not a copy of its code, grouped into "the source's own labels" and "published codes", with a sample record for each, and list rows for codes the sample never held. For XSLT, list the equivalent branches.
*Risk:* long lists get approved unread. Rank them: rows that choose the event's element or its success first, and cap what is shown.

**6. Check the output for values that cannot be right.**
Cheap checks over the sample's output would have caught several faults here: a user id that is `?`, `-`, `unset`, `(null)` or wholly bracketed; a slot other than the time that contains the record's time or serial (the garbled arguments); a text slot whose values keep CSV quoting; an empty required element; a host name slot holding an address.
*Risk:* each is a heuristic fitted to a fault already seen. They will misfire on legitimate data and do nothing for the next, different, fault. Report them to the reviewer rather than refuse on them.

**7. Extend the undecided-outcome check across kinds.**
APACHE_ACCESS Mapping reads the status through a success table in three kinds and ignores it in two, so a refused `CONNECT` reads as success. Where any kind decides success from a field, a kind that leaves the same field to `remaining` and writes no `Success` should be refused or explained.
*Risk:* an easy "does not apply" escape will be used to silence the check.

**8. Let the mapping select fields by a pattern on their names.**
Arguments are `a1`, `a2`, ... The language refuses `matches()` with a string, so both AUDITD mappings fell back on position, and one got it wrong. The guide lists `matches()` with a string among refused constructs; whether a predicate on `@name` is exempt was not tested here. If it is not, allow name patterns on field names only, or add a small helper for numbered fields.
*Risk:* any opening for `matches()` is a place to hide a decision (`data[matches(@value, ...)]`). The allowance must be for `@name` alone and checked as such.

**9. Give the mapping a way to take a free-text message apart.**
SYSLOG Mapping pushed message parsing into the Data Splitter because the mapping cannot do it, and the result drops every unseen message. The planned `patterns` part would move this where the unexpected-record mechanism can see it.
*Risk:* captures are decisions in waiting. They must pass through tables like any other code, and the feature will encourage one giant pattern per message, which is the fragility it is meant to remove.

**10. Steer both languages to the schema's proper elements.**
Neither language used `Resource` for web requests, `Network/Connect` for the audited `connect` (XSLT), or `Classification`; the Mappings left `LogonType`, `File/Size` and similar to `Description`. The prompt now gives the model the schema's paths; it should also say that `remaining` and `Description` are for what has no element, and give the purpose of the commonly missed elements.
*Risk:* forced fits, where a value is pushed into an element that nearly matches; and prompt guidance tuned to these 13 feeds is over-fitted to them.

**11. Give XSLT sessions the mapping's time handling.**
The XSLT drafts hard-code a pattern per feed, exact to the digit. The mapping's settled time forms tolerate optional fractions and offset styles. Offer the same service to stylesheets.
*Risk:* two ways to read a time in one product; drafts that mix them.

**12. Run every XSLT draft over the whole held stream before review.**
This review had to infer what the drafts do with between two and seven unseen records per feed. The Mapping pipelines had served outputs to judge. Give reviewers of XSLT drafts the same.
*Risk:* processing cost per draft, and a reviewer faced with far more output than they will read; show differences from the sample's shapes, not everything.
