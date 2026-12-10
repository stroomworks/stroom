# Learning Flow run LF12-10-A: three check presets, learned by Haiku

10 December 2026

## In brief

We asked the Learning Flow to learn translations for our thirteen test logs three times over, once under each
check preset (Lenient, Standard and Strict), using Claude Haiku as the learning model. We then asked Fable to
judge the quality of every translation that was learned, and to judge whether Haiku's own review of its work was
accurate.

The main findings are these.

- **Lenient and Standard learned twelve of the thirteen logs each; Strict learned only five.** Strict cost more
  than twice as many tokens as Standard to do it.
- **None of the ten failures was because the model could not do the work.** Every one has a cause in the system:
  a check that counted the wrong thing, a check that could not tell old data from wrong data, or a step that gave
  up instead of going back to the question that went wrong.
- **The simple logs were translated well; the harder ones were not.** CSV, fixed-width, JSON, XML and Windows
  logs came out good or acceptable. The four logs that need real knowledge of their format (Apache access logs,
  Linux audit logs in two forms, and firewall logs) came out poor in every preset that produced a translation.
- **The most serious problem we found:** when a log's dates are old, the times check advises the model in a way
  that leads it to remove the year from the timestamp and let Stroom fill in the current year. The result is a
  translation with every date wrong that passes all the automatic checks. One such translation is waiting for
  approval now (AUDITD_AUSEARCH under Standard) and should not be approved.
- **Haiku's review of its own work is mostly accurate about facts, but its verdicts are not reliable.** About two
  thirds of its pass-or-fail verdicts were right. The wrong ones came mainly from not understanding how Stroom
  handles dates, and from being inconsistent about which problems are serious. Under Standard, even a correct
  "fail" changes nothing: five translations with faults the review correctly identified are waiting for approval
  unchanged.

Section 5 sets out the changes that would let every one of these logs learn, and the further changes needed for
the harder logs to be learned *well*.

**This run cannot be compared directly with earlier runs.** Earlier runs used a stronger model and compared two
translation languages rather than three presets.

## Terms used in this report

- **Session**: one attempt by the Learning Flow to learn a translation for one log, under one preset.
- **Preset**: a named set of settings for the checks: Lenient, Standard or Strict.
- **Gate** and **advice**: a check set as a gate must pass before a translation is accepted. A check set as
  advice is reported to the person approving, but does not stop anything.
- **Draft**: a learned translation waiting for a person to approve it. Nothing in this run was approved, so
  nothing was used on live data.
- **Parked**: a session that stopped without producing a draft, and waits for a person to decide what to do.
- **The exhaustion step**: when every attempt at the translation falls short, the Learning Flow takes one last
  step that asks the model to translate what it can and to mark the rest as `Unknown`. A draft that comes from
  this step is usually weaker than one that passed normally.
- **The model review**: a final step in which a model (here, Haiku itself) reads the learned translation and its
  output, and says whether it passes, listing any objections. It is off under Lenient, advice under Standard and
  a gate under Strict.
- **Yield**: the number of events a translation writes for each record it is given. The yield check expects one
  event per record.

## 1. How the run was set up

The run learned the same thirteen sample logs as the earlier LF18N run, byte for byte. Each log was learned three
times, once under each preset, so there were 39 sessions in all. Every translation was written in XSLT, and the
target was the event-logging schema, version 4.1.0. This was the first run to use Haiku as the learning model,
and the first to use the presets and the model review described in
[2026-12-09-learning-flow-stored-advice-plan.md](2026-12-09-learning-flow-stored-advice-plan.md).

| Setting | Value |
|---|---|
| Folder in Stroom | *System / LF12-10-A* |
| Learning Flow documents | In *System / Learning Flows*: `Learning-Flow-XSLT-Lenient`, `Learning-Flow-XSLT-STD` and `Learning-Flow-XSLT-Strict` |
| Model | *LLM Model Haiku*, used both for learning and for the model review |
| Approval | Every draft waits for a person to approve it |
| Limits | 5 tries at each step, 15 minutes for each session, a sample of up to 8 KiB, with 20% held back to test on |
| Feeds | `LF12-10-A-<FORMAT>-EVENTS`, holding raw streams 2951 to 2963, uploaded at 08:40 UTC |
| Pipelines | Three for each feed, named `<feed> Lenient`, `<feed> Standard` and `<feed> Strict`, with processor filters 363 to 401 |

The three presets differ only in how their checks are set. These are the differences that mattered in this run:

| Check | Lenient | Standard | Strict |
|---|---|---|---|
| Coverage (how much of the input the parser reads) | advice, 80% | gate, 90% | gate, 95% |
| Wholeness (whether each record is read whole) | gate, 80% | gate, 90% | gate, 95% |
| Yield (one event for each record) | off | off | **gate, 90%** |
| Times (no event dated more than 1 day ahead or 365 days back) | advice | advice | **gate** |
| Literals (no values from the data written into the translation) | advice | advice | gate |
| Unseen records and fidelity | advice | gate | gate |
| Quality | off | off | advice |
| Model review | off | advice | **gate** |

The run was set up through the Stroom MCP server, using the set-up script from LF18N, changed only to name the
three Learning Flow documents.

## 2. What happened

All 39 sessions had finished by 09:16, 36 minutes after the logs were uploaded. Partway through, a person
rejected the first draft for CSV_MULTILINE under Strict and asked for a revision. The figures below count the
revision in place of the draft it replaced.

| Preset | Drafted | Passed normally | Came from the exhaustion step | Parked | Tokens used | Attempts at the translation |
|---|---|---|---|---|---|---|
| Lenient | 12 of 13 | 10 | 2 | 1 | 2.6 million | 57 |
| Standard | 12 of 13 | 7 | 5 | 1 | 2.9 million | 59 |
| Strict | 5 of 13 | 5 | 0 | 8 | 6.9 million | 96 |

The drafts that came from the exhaustion step are APACHE_ACCESS and NESTED_AUDIT under Lenient, and those two
together with AUDITD, AUDITD_AUSEARCH and RECORDS_JSON under Standard. (Two other sessions, AUDITD_AUSEARCH under
Lenient and NETFILTER under Strict, went through the exhaustion step but then passed a later, normal attempt, and
it is that later attempt which stands.)

Haiku seldom got a translation right first time: only one of 154 attempts passed at the first try. Most attempts
fell short on conformance to the schema, meaning that the events it wrote were not valid event-logging XML, and
it typically took three to five tries to put that right.

The model review ran 25 times. Under Standard it passed 5 translations and failed 7, but because it is only
advice there, no draft was held back. Under Strict it passed 4 and failed 9.

### Why ten sessions parked

| What went wrong | Sessions | Whose fault it was |
|---|---|---|
| The model chose a sequence of pipeline elements that cannot work | RECORDS_JSONL, under all three presets | The choice was Haiku's. But the check on that choice accepted it, and when the pipeline then failed, the session gave up instead of asking the question again |
| The yield check counted the wrong records | CSV_MIXED, RECORDS_JSON and NESTED_ENTRIES, under Strict | The check's. Every attempt got the same score, so no translation could have passed |
| The times check refused old sample data | APACHE_ACCESS and NESTED_AUDIT under Strict. AUDITD under Strict also fell short on times before its last attempt fell short on literals | The sample data is old, but the way the check responds to old data is wrong (section 5.1) |
| The session ran out of time | AUDITD_AUSEARCH under Strict, after 16 minutes 43 seconds, 25 turns and 1.8 million tokens | This log is hard, and Strict's extra gates add more attempts |

**The yield check.** This check divides the number of events a translation writes by the number of records it
was given, and under Strict it requires the answer to be close to one. It went wrong in two ways.

- In CSV_MIXED, the parser treats the header line (`dt,who,where,what`) as a record of its own. The translation
  correctly writes nothing for the header, marks it as skipped, and writes one event for each of the six real
  records. But the check counts a skipped record against the translation, so the score is five out of six on the
  sample (and six out of seven on the whole log), below the 90% required. The real cause is in the parser, but a
  yield shortfall is never sent back to the parser step, so the model was asked to fix the translation, which had
  nothing wrong with it.
- RECORDS_JSON is a single JSON document containing a list of events, and NESTED_ENTRIES is a single XML document
  containing a set of entries. The Learning Flow only works out where one record ends and the next begins when
  the pipeline starts with the Data Splitter (the code is `Learning.boundary`). These two pipelines start with
  the JSON parser and the XSLT filter instead, so the whole document was counted as one record. Ten correct events
  from "one record" scored 0.1; three correct events scored 0.33. LF18N had the same problem with RECORDS_JSON,
  but there yield was switched off, so it did no harm.

**The dates.** The APACHE_ACCESS, AUDITD and AUDITD_AUSEARCH samples are dated 21 and 22 September 2025, and the
NESTED_AUDIT, NESTED_ENTRIES and CSV_MIXED samples 17 June 2020. When LF18N ran, the 2025 samples were still
within 365 days of the date they were processed; now they are not. As section 5.1 explains, the times check does
more harm with these samples than simply stopping the session.

### Waiting for the model

Many sessions waited about 17 minutes for the model before their first turn, and NETFILTER under Strict took 36
minutes from start to finish. The 15-minute limit on a session does not count time spent waiting, which is why
only one session ran out of time.

## 3. How good are the translations?

Fable reviewed all 39 sessions, in four groups of logs. Because no draft has been approved, none has been run over
its whole log in Stroom. Fable therefore judged each draft from the events it wrote for the sample, and from
reading its translation and parser against the whole log. Where it describes what a translation would do with
records outside the sample, it is inferring that from the code.

The grades are the ones used in the LF18N review
([2026-12-08-learning-flow-transformation-quality.md](2026-12-08-learning-flow-transformation-quality.md)):

- **Good**: a developer would change little.
- **Acceptable**: the meaning is right, but some information ends up in free text, a minor field is wrong, or the
  parser would break easily.
- **Poor**: records are lost, or a security analyst reading the events would be misled.

In the table, *(exhaustion)* marks a draft that came from the exhaustion step.

| Log | Lenient | Standard | Strict |
|---|---|---|---|
| APACHE_ACCESS | poor (exhaustion) | poor (exhaustion) | parked by the times check; the translation was poor anyway |
| AUDITD | poor | poor (exhaustion) | parked by the literals check, probably wrongly (it objected to the `1970-01-01` used to convert Unix times) |
| AUDITD_AUSEARCH | poor | poor (exhaustion) | ran out of time, although it had a translation that passed, with the wrong year |
| CSV_MIXED | good | good | parked by the yield check; the refused translation was right |
| CSV_MULTILINE | acceptable | good | good |
| FIXED_WIDTH | acceptable | acceptable | good |
| NESTED_AUDIT | acceptable (exhaustion) | acceptable (exhaustion) | parked by the times check; the one translation that passed had changed the year |
| NESTED_ENTRIES | acceptable | acceptable | parked by the yield check; the refused translation was acceptable |
| NETFILTER | poor | poor | acceptable, at the low end |
| RECORDS_JSON | acceptable, at the low end | good (exhaustion) | parked by the yield check; the refused translation had the right meaning but was not valid against the schema |
| RECORDS_JSONL | parked: impossible pipeline | parked: impossible pipeline | parked: impossible pipeline |
| SYSLOG | good | acceptable, at the high end | acceptable |
| WINDOWS_SECURITY | acceptable | acceptable, at the low end | good |

In total:

| Preset | Good | Acceptable | Poor | Parked |
|---|---|---|---|---|
| Lenient | 2 | 6 | 4 | 1 |
| Standard | 3 | 5 | 4 | 1 |
| Strict | 3 | 2 | 0 | 8 |

For comparison only, since the model was different: the XSLT translations learned in LF18N were 11 good,
1 acceptable and 1 poor.

### Simple logs went well, harder logs did not

The CSV, fixed-width, JSON, XML and Windows logs were translated well or acceptably under every preset. The four
logs that need knowledge of their format (APACHE_ACCESS, AUDITD, AUDITD_AUSEARCH and NETFILTER) were translated
poorly under both Lenient and Standard. The four reviews found these faults:

- **Records replaced by empty placeholders.** When the exhaustion step marks a record as `Unknown`, it writes only
  a label, not the record's contents. For example, 17 of the 23 lines in AUDITD under Standard, and 9 of the 35
  in APACHE_ACCESS under Lenient (including every `POST` request), became placeholders with nothing in them.
  These drafts still report a score of 100%.
- **Events split wrongly.** A Linux audit log records one event over several lines. All three AUDITD parsers read
  each line as a separate record, so AUDITD under Lenient wrote 23 events where there were 8, and invented
  "change directory" and "access" events from the names of the audit record types.
- **Meaning lost.** APACHE_ACCESS under Lenient records no outcome on any event, although every request has a
  status code. AUDITD_AUSEARCH under Lenient writes an attempt to read `/etc/shadow` that was refused as a
  successful program run, and writes the placeholder `unset` as a user name. No NETFILTER translation records
  the network protocol, and NETFILTER under Lenient takes the port numbers of a packet quoted inside an error
  message and writes them as the ports of the message itself.
- **Wrong years.** The draft for AUDITD_AUSEARCH under Standard dates every event 2026 instead of 2025. It is
  waiting for approval now. Section 5.1 explains how this happened.
- **Details of the event's source made up or left empty.** The schema requires a system name and an environment
  for every event, but none of the logs contains them. The nine sessions for NETFILTER, SYSLOG and
  WINDOWS_SECURITY produced eight different values for the environment. Elsewhere it is the feed name, the
  pipeline name, `LF12-10-A`, `Linux`, or empty. The system name, the generator and the device are often empty.
  Haiku is worse at this than the model used in LF18N.
- **Most attempts went on schema validity.** Every session spent between three and eight attempts making its
  events valid against the schema. Most of the drafts that came from the exhaustion step got there because they
  ran out of attempts at this, not because anything in the log was impossible to translate.

### Strict produced the best drafts, but very few

Where Strict produced a draft (CSV_MULTILINE, FIXED_WIDTH and WINDOWS_SECURITY), it was the best of the three.
This is partly thanks to the model review and partly chance: in FIXED_WIDTH, for example, the Strict parser
happened to name a field `system` rather than `place`, and that led to a better translation. But Strict parked
eight logs, and in none of those eight was the model unable to do the work. Section 5 describes a change to the
system for each one.

## 4. Was Haiku's review of its own work accurate?

The model review ran 24 times in the sessions Fable reviewed. (The replaced draft for CSV_MULTILINE under Strict
is not counted.) Fable compared each review with its own reading of the translation.

| Session | Haiku's verdict | Was it right? | Notes |
|---|---|---|---|
| APACHE_ACCESS, Standard | fail | yes | All 4 of its serious objections were true |
| AUDITD, Standard | fail | yes | All 12 objections were true, but they were three faults repeated for each record |
| AUDITD_AUSEARCH, Standard | fail | yes | It caught the wrong year, and a part of the translation that could never run |
| CSV_MIXED, Standard | pass | yes | It missed that the required system name was empty |
| CSV_MULTILINE, Standard | pass | yes | Accurate |
| FIXED_WIDTH, Standard | pass | yes | It found the real fault: a terminal name written as a room |
| NESTED_AUDIT, Standard | fail | **no, too harsh** | It raised one fault (the feed name used as the environment) seven times as serious, and missed a lost entry id |
| NESTED_ENTRIES, Standard | pass | tolerable | It missed a server written as the client, and an empty device |
| NETFILTER, Standard | fail | yes | One of its serious objections, about the year, was false |
| RECORDS_JSON, Standard | pass | yes | |
| SYSLOG, Standard | fail | **no** | Eight serious objections about the year and time zone, all of them false |
| WINDOWS_SECURITY, Standard | fail | yes | It caught the parent process's id written as the new process's |
| CSV_MULTILINE, Strict | pass | yes | The translation did not do what the person asked, for a good reason, but the review mentions this only in its summary |
| FIXED_WIDTH, Strict | pass | yes | |
| NESTED_AUDIT, Strict | fail | yes | **The only check that caught a wrong year** in a translation that had passed every automatic check |
| NETFILTER, Strict (3 reviews) | fail, three times | 2 right, 1 arguable | Its objections led to real improvements, but it never noticed that the protocol was missing |
| SYSLOG, Strict (3 reviews) | fail, three times | **no, all three** | The same false objections about the year each time |
| WINDOWS_SECURITY, Strict (3 reviews) | fail, fail, pass | right, **wrong**, right | The second review called a category defined by the schema "invented" |

**Of the 24 verdicts, 16 were right, 1 was tolerable, 1 was arguable and 6 were wrong.** The wrong ones were
SYSLOG four times, WINDOWS_SECURITY under Strict once, and NESTED_AUDIT under Standard, which was too harsh.

What this tells us about the review:

- **Its facts can be trusted.** Fable found no outright false statement about an event in any of the reviews. It
  is good at comparing what an event says with what the record says. It caught a process id taken from the wrong
  field, a value lost because it came after a bracket, port numbers and gateways that had been dropped, a wrong
  year, and a terminal written as a room.
- **Its wrong verdicts have two causes.** First, it does not understand how Stroom handles dates. It misreads the
  pattern given to `stroom:format-date` as the format of the output, and it treats a year that Stroom takes from
  the date the data arrived as a year the translation made up. That accounts for all four wrong SYSLOG verdicts
  and the false objections in NETFILTER. Second, it is inconsistent about how serious a problem is: the same fault
  with the environment was seven serious objections in one session, one minor objection in another, and not
  mentioned at all in a third.
- **It misses things that are empty, in the wrong place, or missing from every record.** It did not notice any
  empty required element, a server written as the client, or any of the made-up source details. It never noticed
  that no NETFILTER event records the protocol. It never looks at the parser, where many of the weak points are.
- **It repeats one fault for every record it affects.** This uses up its limit of 20 objections and hides how few
  separate problems there really are.
- **Under Standard, a correct "fail" changes nothing.** Five of the twelve Standard drafts have serious faults that
  the review correctly identified: APACHE_ACCESS, AUDITD, AUDITD_AUSEARCH (with its wrong year), NETFILTER and
  WINDOWS_SECURITY. All five are waiting for approval unchanged. Under Strict, a wrong "fail" sends the model back
  to try again, and the new attempt can be worse: SYSLOG's event type and WINDOWS_SECURITY's handling of `.exe`
  names both got worse this way.

### What the person approving actually sees

The stored findings shown to the person approving a draft lose some of what the review said:

- Objections about the log as a whole, rather than one record, are thrown away, because the review gives them
  record number 0 and they are treated as naming a record that was not shown. That lost the remark about time
  zones in FIXED_WIDTH, and the remark about the unread header line in CSV_MIXED.
- The review's summary is cut off in the middle of a sentence.
- A draft that is 74% `Unknown` placeholders is headed "scored 100%".
- None of the drafts' stored findings includes the times, literals or markers checks, even though Lenient and
  Standard have them as advice. We do not yet know whether these checks did not run or ran and were not stored;
  **this needs checking**. The stored-advice plan expects a times shortfall to appear here.

## 5. Changes that would help every log learn

These are in order of how much each would have changed this run. Each one is supported by more than one session.
The four detailed reviews (section 6) give the evidence, with line numbers.

### 5.1 Stop the times check from encouraging wrong years

This affects every sample dated 2025 or 2020.

When a record has a full date that is more than 365 days old, the times check fails the translation. Its message
to the model then says that "a timestamp that does not carry its year must take it from the stream". Haiku
applied that advice to timestamps that *do* carry their year: it cut the year off, so that Stroom filled in 2026,
and the check then passed. This happened in NESTED_AUDIT under Strict (where the translation passed every
automatic check, and only the model review refused it), in AUDITD_AUSEARCH under Strict and in AUDITD under
Strict. The draft for AUDITD_AUSEARCH under Standard, now waiting for approval, has every year wrong in the same
way. The same check also refused the correct dates in APACHE_ACCESS under Strict five times.

We should:

- require the year of each event to match the year in its record, wherever the record has a year or a Unix time,
  and refuse a translation that drops a year the record contains;
- add an automatic check that, where a record contains a complete date and time, the event's time is exactly that
  date and time;
- recognise when every event is old by the same amount and matches its record, and tell the person once that the
  log is old, rather than treating it as something the model has to fix;
- change the check's message so that it only suggests taking the year from the stream when it has established
  that the record has no year.

### 5.2 Make the yield check count the records the translation actually receives

This affects three sessions under Strict.

- For pipelines that do not start with the Data Splitter, work out where one record ends and the next begins.
  The question to ask the model already exists (`Conversation.split`), or it could be worked out automatically.
  Without this, the whole document counts as one record. That also makes the completeness check and the review's
  record numbers meaningless, and means the whole log is held in memory at once.
- Until that is done, do not let the yield check decide anything when no record boundary has been settled.
- Count a header line that the parser reads into a variable as read, and do not count records the translation
  deliberately skips against its yield. Put a separate limit on how much may be skipped.
- Do not use a percentage as a gate on a very small sample: with six records, one record is 17 percentage points.

### 5.3 Check the pipeline's elements, and recover when they are wrong

This affects RECORDS_JSONL under all three presets.

- At present the check on the model's choice of pipeline elements checks only that each name is allowed
  (`ChainReply.chain`). It should also check the structure: no more than one parser, and only at the start, with
  the translation at the end.
- The question that asks for the elements has no example for JSON, and its wording ("raw text needs a parser
  first, to cut it into records") suggests the Data Splitter for any log with one record per line. It should give
  `JSONParser -> XSLTFilter` as an example, say that the JSON parser can read one JSON value per line on its own,
  and recognise a log in which every line is a complete JSON value before asking.
- When an element that needs no configuration fails on its input, the session should go back to the question
  about the pipeline once, with the error message. At present it goes to the exhaustion step and parks.
- The report for these parked sessions says "Couldn't translate what's left as marked Unknowns", which points to
  the wrong step.

### 5.4 Stop spending tries that cannot succeed

Strict used 6.9 million tokens, 2.4 times as many as Standard.

- Stop after two or three attempts that get exactly the same score on the same check. In this run there were ten
  attempts in a row scoring exactly 83%, ten scoring 10%, and twelve scoring 0 on the times check.
- Do not go to the exhaustion step for a shortfall it cannot fix, such as yield or times.
- When a translation passes every automatic check, is then failed by the model review, and the next attempts fail
  a check the first one passed, the checks disagree with each other. Stop and say so. NESTED_AUDIT under Strict
  spent ten more turns in this situation.
- Do not park a session that already has a translation that passed. AUDITD_AUSEARCH under Strict had passing
  translations at turns 7, 17 and 24, and ran out of time with nothing drafted.
- When a session parks, the report should name the check, say what it counted, and suggest the remedy that would
  work (for example, settle the record boundary, accept the skipped record, or widen the date range).

### 5.5 Make the model review more accurate, and make it count

- Tell the reviewer, and the model writing the translation, how Stroom handles dates: `stroom:format-date` is
  given the pattern of the *input*; it always writes the time in UTC to the millisecond; and it takes a missing
  year from the date the data arrived and a missing time zone from `ResolvedTimeZone`. An objection that the
  translation has no way of putting right should never be allowed to block it.
- Ask for one objection per fault, listing the records it affects, rather than one per record.
- Treat an objection as serious only when a value is false, or when something lost changes the meaning of the
  event: who did it, what they did, to what, from where, when, and with what outcome.
- Ask the reviewer directly whether each value is in the right place, and whether any required element is empty.
- When a review is repeated, show it its earlier objections and what was done about each. Keep the best
  translation so far, not the latest.
- Show the reviewer the parser, any input the parser did not read, how much of the log the sample covers, and,
  for a revision, the person's note, asking whether it was followed.
- Keep objections about the log as a whole, and the full summary, for the person approving.
- Under Standard, give the model one more try when the review raises a serious objection about meaning. That
  would have fixed the wrong process id in WINDOWS_SECURITY, and might have fixed the wrong year.
- Under Lenient, consider running the review as advice. It costs one turn, and the two drafts that most needed a
  review had none.

### 5.6 Supply the details that no log contains

This affects every log.

The schema requires a system name and an environment for every event, and none of the sample logs contains them,
so every session makes something up. We should give the Learning Flow document (or the feed) a system name and an
environment, pass them to the translation, say so in the instructions to the model, and tell the reviewer that
they are supplied. LF18N recommended this too. Now that a reviewer also judges this field, leaving it unsolved
costs serious objections as well. The function `stroom:feed-name()` should also return the feed name while a
translation is being learned, or the model should be told to use `stroom:meta('Feed')` instead: CSV_MIXED's
system names are empty under Standard because the function returned nothing.

### 5.7 Add automatic checks for information that is lost

These matter most for the harder logs. They would be cheap and predictable, and would have done most of what the
model review did for NETFILTER and WINDOWS_SECURITY, under every preset.

- **Field carriage.** For each record, list the values the parser read that appear in no event, putting the
  worst first. For example: "`PROTO` appears in no event for 26 of 26 records". Add a matching instruction to the
  model: anything that has no element of its own goes in a `Data` element.
- **Empty and placeholder values.** Report required elements left empty, and placeholder values such as `unset`,
  an empty user id, or an IP address written as a host name.
- **Outcome.** Where a field that looks like a result (a status, `res`, `success`) varies across the sample, but
  no event's outcome varies with it, say so.
- **The default case.** Feed each record through with its type changed to one the sample never had, and require
  the translation to mark it as unexpected. NETFILTER under Strict writes "send" by default for 14 of 26 records.
- **Placeholders from the exhaustion step.** Require each `Unknown` to carry every field of its record and its
  outcome. Limit the share of a log that may be marked `Unknown`, and show that share next to the score.

### 5.8 Help Haiku with the schema and with parsers

- When an event is not valid against the schema, tell the model which elements are allowed inside the one that
  failed, and in what order, taken from the schema itself, rather than only passing on the validator's message.
  Say plainly that `Authenticate` cannot contain a `Description`. Most attempts in this run were spent on schema
  validity.
- Give the model worked examples of parsers for the common shapes of log:
  - joining neighbouring lines that share a key, as Linux audit logs do, and asking the model directly whether
    such lines belong to one event;
  - CSV with a header line and quoted fields;
  - fixed-width columns;
  - lists of `KEY=value` pairs that include bare flags and a bracketed sub-record, as firewall logs do.
- Ask for neutral field names in the parser. A field named `place` led the model to write a terminal name as a
  room.
- Test a learned parser with slightly altered copies of its own lines, and report as advice any it fails to read.
- Cut the sample at a record boundary. AUDITD_AUSEARCH's last record was again cut in half.

### 5.9 Presets and test data

- Neither the yield check nor the times check should be a gate in any preset until 5.1 and 5.2 are done. The
  code that defines the presets (`CheckPreset`) itself says that the times check should not refuse translations
  until it has been shown not to fail correct ones, and it has now done so several times.
- The model review should be a gate only for the kind of objection it is reliable on: a value that contradicts
  the record.
- Standard gave the best value in this run: nothing parked that could have been learned, at about the same cost
  as Lenient.
- Move the dates in the sample logs forward before the next run, so that Strict's times check tests the
  translations rather than the calendar.

### Would these changes let every log learn?

Every one of the ten parked sessions has a cause in the system rather than a limit of the model:

- RECORDS_JSONL, under all three presets, would be fixed by 5.3.
- CSV_MIXED, RECORDS_JSON and NESTED_ENTRIES under Strict would be fixed by 5.2. RECORDS_JSON's refused
  translation would also have needed a schema fix, and NESTED_ENTRIES would then have met the times check.
- APACHE_ACCESS, AUDITD and NESTED_AUDIT under Strict would be fixed by 5.1, together with a fix for the literals
  check's objection to `1970-01-01`.
- AUDITD_AUSEARCH under Strict would be fixed by 5.4.

Learning the harder logs *well* is the bigger task. The four logs that need knowledge of their format were
translated poorly under every preset that produced a draft. What they need is in 5.5, 5.7 and 5.8.

## 6. Evidence

Fable's four reviews give every session in detail, with line references:

- [A: APACHE_ACCESS, AUDITD, AUDITD_AUSEARCH](2026-12-10-learning-report-review-A-apache-auditd.md)
- [B: NETFILTER, SYSLOG, WINDOWS_SECURITY](2026-12-10-learning-report-review-B-netfilter-syslog-windows.md)
- [C: CSV_MIXED, CSV_MULTILINE, FIXED_WIDTH, RECORDS_JSONL](2026-12-10-learning-report-review-C-csv-fixed-jsonl.md)
- [D: NESTED_AUDIT, NESTED_ENTRIES, RECORDS_JSON](2026-12-10-learning-report-review-D-nested-json.md)

The reviews refer to files from an evidence pack: `input.txt`, `corpus.jsonl`, `transform.xsl`,
`model-review.json`, `findings.json` and so on, one set for each log and preset. The pack was built in a temporary
folder and has not been kept, but it can be rebuilt from the database:

- the sessions are in `learning_flow_attempt`, where `feed_name like 'LF12-10-A%'`: sessions 2211 to 2249, and
  2333 (which replaced 2225 at a person's request);
- their turns, answers and reviews are in `learning_flow_turn`;
- the findings stored for the person approving are in `learning_flow_attempt_findings`;
- the events each draft wrote for its sample are in the corpus streams listed in `learning_flow_corpus`.
