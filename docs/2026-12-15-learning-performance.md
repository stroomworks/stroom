# Learning Flow performance across repeated runs, 15 December 2026

Three runs of the same scenarios on the development instance, to measure how well Learning Flow drafts
translations and how much that varies from one run to the next. This is the build after section 6 of the
[11 December report](2026-12-11-learning-report.md), items 6.1 to 6.7 and 6.6 items 3 to 5.

## Summary

- **161 of 162 sessions drafted** (99.4%). The one that did not is AUDITD_AUSEARCH Lenient in run D, parked
  after its last five answers each fell short.
- **The 13 established samples are now stable.** Nine of them give the same result in every run and preset:
  every check met, every review passed, the same number of failures written as `Success` false each time.
- **The five new samples find the weak spots.** K8S_AUDIT was clean throughout. APP_MULTILINE, SSHD_AUTH,
  NGINX_ERROR and CEF each show a fault that the checks do not catch, at least in Lenient.
- **The faults that matter most are in Lenient**, which has no review and no outcomes check: a refused sudo
  written as a success, ten errors written with no outcome at all, and a whole log read as one record.
- **Cost varies a lot from run to run.** 39.5M tokens in all. The same sample and preset can cost 6.5 times as
  much in one run as in another; the median spread is 1.7 times.

## Method

- **Runs:** LF12-15-D, E and F, set up as LF12-15-A, one after another between 12:10 and 13:03 UTC.
- **Samples:** the 13 used since LF12-11, and five written for this series:
  - `SSHD_AUTH`: an sshd and sudo auth log, with failed passwords, invalid users, a refused sudo and a failed
    public key;
  - `NGINX_ERROR`: an nginx error log at every level, from upstream time-outs to a crashed worker;
  - `CEF`: firewall events in CEF, with an escaped `=` in one value and outcomes given in three different ways
    (`outcome=`, `act=` and the event name);
  - `K8S_AUDIT`: Kubernetes-style API audit events as JSON lines, with 401, 403 and 404 refusals;
  - `APP_MULTILINE`: an application log whose errors carry multi-line stack traces.
- **Presets:** each sample under Lenient, Standard and Strict, so 54 sessions a run and 162 in all.
- **Measures:** from the database (outcome, tokens, time, turns) and from each draft's regression corpus, the
  records it was learned for with the events its stylesheet wrote for them. Each record is counted once.
  Reading a corpus back through the stream tools repeats some of its records; the first analysis of this
  series, and the offline Gaps comparison of 6.6, counted those repeats until this was found.

## Results by preset

| | Lenient | Standard | Strict |
|---|---|---|---|
| Drafted | 53 of 54 | 54 of 54 | 54 of 54 |
| Tokens | 10.5M | 13.1M | 16.0M |
| Tokens a session, median (largest) | 97k (992k) | 156k (887k) | 138k (1,767k) |
| Stylesheet answers to pass, mean | 3.4 | 3.5 | 3.4 |
| First stylesheet answer passed | 1 | 1 | 1 |
| Review passed | no review | 40 of 54 | 44 of 53 |
| Drafts scored below 1 | 5 | 5 | 9 |

- **The first stylesheet answer almost never passes** (3 of 162). It nearly always falls short on conformance,
  and the second or third answer passes. That costs a round of feedback in every session.
- **Minutes per session** (a median of 6 to 7.5) include waiting for one of the 15 places to learn in, since
  each run queued 54 sessions at once, so they are not a measure of speed.
- **Strict costs most** but not because it fails more: its review gate and yield gate send more sessions round
  again, and two of its sessions took over a million tokens each.

## By sample

| Sample | Result across 3 runs × 3 presets | What varies |
|---|---|---|
| CSV_MIXED, CSV_MULTILINE, FIXED_WIDTH, NESTED_AUDIT, NESTED_ENTRIES, RECORDS_JSON, RECORDS_JSONL, SYSLOG, WINDOWS_SECURITY | Same every time: every check met, every review passed, identical failure counts | Tokens only, within 2 to 3 times; all under 150k a session |
| K8S_AUDIT (new) | Same every time; 3 failures written of the 8 records learned for, in all 9 | Tokens, 101k to 265k |
| AUDITD | Clean; the parser joins lines by serial in Standard and Strict (6.7) | One Standard review objected |
| APACHE_ACCESS | Clean bar Lenient E (2 placeholders, a fallback) | Standard's review objected in 2 of 3 |
| APP_MULTILINE (new) | Strict clean in all 3. In Lenient D and Standard F the whole log is one record | See fault 3 |
| NETFILTER | Lenient and Standard clean bar one objection | Strict: review objected in all 3; D drafted a fallback with 5 placeholders and no failure written |
| NGINX_ERROR (new) | Standard and Strict write all 10 errors as failures | Standard's review objected in all 3 runs (lost failure reasons, reversed source and destination); Lenient F wrote no outcome at all |
| SSHD_AUTH (new) | Failures written vary from 1 to 12 between runs | Reviews objected in 5 of 6 Standard and Strict sessions; see faults 1 and 2 |
| CEF (new) | Login and connection outcomes right in all 9 | 4 of 9 drafts write placeholders, the configuration export among them where checked; a blocked threat has no outcome in 8 of 9; `\=` is never decoded |
| AUDITD_AUSEARCH | 8 of 9 drafted; the most expensive sample | Parked once; fallbacks in Strict; see fault 4 |

## Faults found, worst first

1. **A refused action written as a success.** SSHD_AUTH Lenient E writes "bob : user NOT in sudoers ;
   … COMMAND=/bin/cat /etc/shadow", a refused attempt to read the password file as root, as a successful sudo.
   No check looks at outcomes in Lenient, and there is no review.
2. **Stated failures written with no outcome**, which the schema's default reads as success:
   - NGINX_ERROR Lenient F, all 10 errors (no `Outcome` in the stylesheet at all);
   - SSHD_AUTH Lenient F 7, Strict D 7 and Standard E 2;
   - CEF, the blocked threat (`act=block`), in 8 of 9 drafts, in every preset.

   The outcomes check is Off in Lenient. Where it runs, it does not read `act=block`, `[error]` or "Connection
   closed by invalid user" as failures.
3. **A whole log read as one record.** APP_MULTILINE's parser in Lenient D and Standard F splits on
   `delimiter="\n(?=\d{4}-\d{2}-\d{2} )"`. Data Splitter reads a delimiter literally, so it never matches and the
   log is one record, from which the stylesheet writes 11 events. Every gate passed. Under Strict the yield gate
   refused this form of answer in all three runs, and those drafts split it properly.
4. **No limit on declared skips.** AUDITD_AUSEARCH Standard E declares 20 of its 27 sample records skipped and
   writes 10 events; Completeness counts a skip as accounted for, so it passed. Its review passed it too, while
   noting, as not blocking, that a denied read of `/etc/shadow` wrote no event.
5. **Placeholders where the record is easy.** 4 of 9 CEF drafts write placeholders. In the two whose reviews I
   read, the placeholder is "Admin configuration exported", though its fields (user, source, file, outcome) are
   plain.
6. **Run-to-run variation in what is kept.** SSHD_AUTH writes between 1 and 12 failures for the same records,
   depending on the run; the sample is the same each time.

The reviews were accurate wherever I checked them. They found faults 5 and 6 and the CEF escape, and objected
to NGINX_ERROR's lost failure reasons in every Standard run. But they rate some serious losses as not blocking
(fault 4), and they do not run in Lenient, where faults 1 to 3 are.

## Suggested next steps

1. **Run the outcomes check in Lenient**, at least as advice, and teach it `act=block`/`deny`, log levels of
   error and above, and "refused", "forbidden", "timed out" and "not in sudoers".
2. **Catch a regular expression in a Data Splitter delimiter**, in the parser check or the parser prompt, and
   consider the yield check as advice in Lenient and Standard, where it would have flagged fault 3.
3. **Say the share of records skipped in the approver's line** where it is large, and consider a ceiling.
4. **Tell the reviewer that a lost failure or security event is blocking**, such as a denied access.
5. **Repeat this series after each of those**, with the same 18 samples, so a change is measured against this
   variation rather than against one run.

## Data

The runs' data, the scripts and the samples are in the session scratchpad, which may not outlast the session:
`analyse.py` and `sessions.csv` (one row per session), `series.sh` (the three runs), `inputs-perf/` (the 18
samples) and `eval/15-D`, `15-E`, `15-F` (each draft's stylesheet, parser, findings, turns and corpus).
