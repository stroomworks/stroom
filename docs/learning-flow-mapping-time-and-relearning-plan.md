# Learning Flow: times, and relearning on the unexpected

*2 December 2026, branch `ai_translations_server_mapping_language`. A follow-on to
[the implementation plan for learned mappings](learning-flow-mapping-language-implementation-plan.md)
and [the design note](learning-flow-mapping-language.html).*

## Progress

*Updated 2 December 2026.*

| Step | State | Notes |
|---|---|---|
| 1. `Unexpected` marker, `RecordGate` | Done | `DeclaredSkips.UNEXPECTED`, `unexpectedVerdict` (a failed `UNSEEN` gate whatever the document's checks); `RecordGate` falls short on it and holds the record as the parser cut it (`RecordShortfall.parsed`); `Judged.shortOf` holds it for the session; `Shortfalls` keeps it on a full pass; output parsing counts it as neither event nor skip, and completeness says a sample record marked unexpected must be described |
| 2. `relearn` only | Done | `Fallback` is gone: `otherwise` and `unmatched` may be left out or say `"relearn"`; the old forms are refused saying why. The compiler marks the record unexpected naming the table and value. Built-ins version 14 |
| 3. `UNSEEN` checks for the marker | Done | One expected outcome: one event fewer and one marker more |
| 4. The shortfall question | Done | The verdict's message names the table and value and says to add a row and keep what worked. A relearning or improving session is shown the serving translation's mapping as the configuration to improve on (`Conversation.replacing`, read from the fragment by `Learning.mappingOf`), until the model first answers |
| 5. Free-text tables refused | Done | A table that reads a different value in each of at least 10 sample records |
| 6. `time` | Done | `TimeForms` (24 forms, mirroring `FormatDate`'s lenient parsing, pinned to Stroom's own two-digit-year cases), `Mapping.Time`, the reader, `MappingExpressions.Use.TIME`, date functions and date casts refused in values, `MappingValidator.settled`, and the compiler's guarded `stroom:format-date` in the resolved zone. **Changed from the plan:** narrowing by the received time only breaks ties, because a backlog years older than the stream would otherwise be refused |
| 7. Question text and fixtures | Done | `MAPPING_RULES` and the worked example use `time`; every hand-written mapping moved to it |
| 8. XSLT mode | Done | The transformation rules (built-ins version 15) ask for `<Unexpected/>` for a code the sample did not hold, and for every time to be read with `stroom:format-date(value, pattern, $zone)` where `$zone` is `stroom:meta('ResolvedTimeZone')` or UTC, never changing a two-digit year. It is a request: only the marker scorer (advice) checks it |
| End to end | Done | `TestScenario67AnUnseenCodeIsRelearned`: a stream with a new action is held, relearned with the record, and served by the new draft |

Live, row 15 of `TestLiveScenarios` (a fixed-width feed learned without `DENIED`, then served a stream holding it), after step 8: in XSLT mode the learned stylesheet wrote `<Unexpected/>` for `DENIED` itself, so the stream was held and relearned, where before step 8 it was served with 10 records skipped quietly. In 3 of 4 runs the relearned stylesheet (reading times in `$zone`) then served all 30 records with the failures stated; in the other the stream was still deferred after the session, for a reason the harness did not then record (it now does). The mapping arm held, relearned and served as before. Five more XSLT runs on 3 December, with the reason recorded, were all held, relearned once and served all 30 records with the failures stated, so the deferral was not seen again: 8 of 9 runs in all.

Found on the way: the fragment writer stores every learned stylesheet through `TemplateTies.strict`, which adds an `xsl:mode` declaration, so every *stored* mapping stylesheet failed its digest and was taken to be edited by hand: the `UNSEEN` check reported it, and step 4 could not read its mapping. The digest is now taken of the strict form. Mappings stored before the fix still read as edited by hand until they are learned again.

Found on the way: the validator's probe ran a value's items together where the compiled stylesheet joins them with a space, so a time selected as `(date, time)` was checked as `01/01/201000:00:00`. Fixed in `MappingProbe.string`.

## Summary

Two changes to the mapping language, which belong together because both are about what a learned
translation does with input its sample did not show.

1. **Anything a mapping did not expect starts relearning.** A table's `otherwise`, the `unmatched` rule
   for records no kind matches, and a time that cannot be read are all *unexpected*: the sample did not
   show them, so whatever the mapping does with them is a guess. Today a guess is served quietly, as a
   declared skip or a stated value. Instead, it is to be treated as a record that falls short: the stream
   is held, and the Learning Flow relearns with that record in its sample.
2. **All time handling moves into the compiler.** The model only says which field holds the time. The
   compiler works out how it is written from the sample and applies the stream's time zone, which Stroom
   already resolves. A time that cannot be read when the translation is served is unexpected, and starts
   relearning as in item 1. The model needs to know nothing about patterns or zones.

The rule the two share: **what the sample showed, the mapping must describe; what it did not show, the
mapping must not guess.**

## Part 1: relearning on the unexpected

### What happens today

*From the code on this branch.*

- **A record that falls short of the bar while serving** stops the stream. `RecordGate` throws
  `RecordShortfall`, `Stage.stream` defers the task, and `Stage.session` marks the learner for
  relearning and opens a learning session, unless:
  - a draft is waiting for review;
  - the stream has already had three sessions against the same transform (`MOST_SESSIONS_PER_STREAM`);
  - or learning is disabled.

  If any of those applies, the stream waits for a person. Once relearning gives a candidate, the records
  that fell short join the regression set (`Learning`), so a new draft must handle them. The deferred
  stream is woken when a new transform is promoted, and is not run again until then. Other streams carry
  on through the serving transform.
- **A declared skip** (`<Skipped xmlns="learningflow:skips"/>`) is counted and dropped by `RecordGate`.
  - The count goes into the learner's rolling score, the output history and the stream's `Skipped`
    attribute, with an INFO line giving up to a few reasons.
  - A skip never starts relearning, and the rolling score triggers nothing.
- **A table's `otherwise`** compiles to a declared skip or a stated value, so an unseen code is served
  quietly either way.
- **A time `stroom:format-date` cannot read** logs an ERROR and gives an empty value. `TimeCreated` is
  then left out, and the event fails the schema.

So the machinery to hold a stream and relearn with its awkward record already exists. What is missing
is a way for a mapping to say "this record holds something I was not shown".

### The change

#### The language

`otherwise` and `unmatched` stop offering a choice between skipping and a stated value. Each becomes:

```json
"tables": {
  "authAction": {
    "from": "$action",
    "rows": { "LOGON": "Logon", "LOGOFF": "Logoff" },
    "otherwise": "relearn"
  }
},
"unmatched": "relearn"
```

- **Expected skips stay.** A kind whose event is `skip` (a header line, a heartbeat) describes records
  the sample *did* show, so it is a declared skip as today and does not start relearning. A skip
  describes what the sample showed; it is never a fallback.
- **The stated value goes.** `"otherwise": {"value": "Other"}` was a guess a reviewer could read, but it
  was still a guess, and serving it hides the new code. If a feed really does map every unknown code to
  one value, that is a rule about the feed, and belongs in a row the sample shows, or in a later language
  feature for open-ended codes. It is not a fallback.

This simplifies the language. `Fallback` loses its `value` form, the `UNSEEN` scorer has one outcome to
check instead of two, and the question no longer asks the model to choose between skipping and a value.

#### The compiled stylesheet

An unexpected record compiles to a marker, beside the skip marker and in the same namespace:

```xml
<Unexpected xmlns="learningflow:skips" table="authAction" value="CONNECT"
            reason="authAction: no row for &quot;CONNECT&quot;"/>
```

It is data, not `xsl:message`, for the same reason the skip marker is: an unwrapped message is an ERROR
in Stroom, and an ERROR drops records. `DeclaredSkips` (perhaps renamed `Declared`) learns the second
element. Neither marker ever leaves the module.

#### Serving

`RecordGate` treats an `Unexpected` marker as a record that falls short, with the marker's reason as the
verdict. From there the existing path does the rest: the stream is deferred, the learner is marked, a
session opens, the record joins the regression set, and the stream is woken once a new transform is
promoted. Nothing new is needed in `Stage`, `Learning` or `RegressionSet`.

Learning already shows the model the records that fell short, so the session sees the new code. The
question's text for a shortfall should say that the record holds a value the mapping had not seen, and
name the table, so that the model adds a row instead of rewriting the mapping.

#### Learning

- **The validator** keeps refusing a mapping where a value or record the sample holds would reach
  `otherwise` or `unmatched`. That refusal is what makes "unexpected" mean "not in the sample".
- **The `UNSEEN` gate** checks that every reached table now writes the `Unexpected` marker for a marker
  value, instead of a skip or a stated value. The check gets simpler: one expected outcome, one event
  fewer and one `Unexpected` more. That replaces the skips-or-value branches in `UnseenValuesScorer.judge`.
- **The completeness check** counts `Unexpected` like a skip (records in = events out + skips +
  unexpected), so that a learning run is not refused for it. During learning, a marker value is the only
  way to reach it, and the sample is refused if any of its own records do.

### What this costs, and the guards

- **A feed stops on each new code until a draft is promoted.** With "approve its own drafts" off, that
  means until a person reviews it. This is the intended trade (nothing wrong is served), but a feed whose
  codes churn would stop often.
  - **Recommendation:** ship the strict behaviour only.
  - Add a per-document setting later, if a feed needs it: "serve the record as skipped, and relearn in
    the background". Building that needs more than a flag:
    - `Stage.relearnOnMark` opens a session on the *next* stream, which may not hold the new code;
    - so the unexpected record must be kept, in the corpus or with the mark, for the session to use.
- **Loops.** A record that relearning cannot handle falls short again. The existing limit of three
  sessions per stream per transform sends it to a person. No new guard is needed.
- **Noise fields.** A table on a field that is really free text (a message, an id) would relearn on
  every record. The validator should refuse a table whose input takes as many distinct values as there
  are records in the sample, saying "this looks like a value, not a code; copy it instead". That check is
  wanted anyway.
- **Cost.** Each unexpected code costs one learning session, which is far less than the cost of a
  misfiled event, and happens once per code.

### XSLT mode

A stylesheet the model wrote has no tables, so there is nothing to compile an `Unexpected` marker from.
The built-in transformation rules already tell the model to skip a record holding a code its sample did
not show (version 12). They could instead tell it to write `<Unexpected/>`, and the same serving path
would relearn. Nothing would check that it does so, apart from the marker scorer (advice) and, for
mappings only, `UNSEEN`. This is worth doing because it is one sentence, but it is a request, not a
guarantee. The guarantee is the mapping's reason to exist.

## Part 2: times in the compiler

### Why

Schema validation proves a time is well formed. The faults that matter give well-formed times that are
wrong:

- local time taken as UTC, or British Summer Time ignored;
- day and month swapped (`dd/MM` against `MM/dd`), which a sample cannot settle when every day in it is
  12 or less;
- a two-digit year widened by hand (`concat('20', $yy)`), or a four-digit one cut down;
- a 12-hour clock without AM/PM;
- seconds since the epoch taken as milliseconds, or the reverse.

Today the model writes `stroom:format-date($time, 'yyyyMMddHHmmss')` in a value, or copies an ISO time
through as it stands, and none of these is checked. In the 0.6 runs, most feeds already carried ISO
times, so the runs say little either way. The demo content on the dev instance has a wider spread of
formats.

### Time zones are already resolved outside the translation

*From the code on this branch.*

- **A time that carries an offset** (`…Z`, `+01:00`) is read at that offset. `FormatDate.parseBest`
  parses a `ZonedDateTime` where the pattern holds an offset, and only converts it, so any zone passed
  in does not change the instant.
- **A time with no offset** is read in the stream's *resolved* zone, which `ResolvedZone.of` works out
  when the stream is held (`Supervision`), in this order:
  1. the stream's own `TimeZone` header, set by the sender;
  2. the Smart Pipeline element's `timeZone` property;
  3. UTC, where neither is set.

  A header or property that is not a valid zone is reported, not quietly treated as UTC.
- **The result goes into the stream's metadata** as `ResolvedTimeZone` (`ZonedMetaData`), for a stylesheet
  to read with `stroom:meta('ResolvedTimeZone')`. Changing a feed's zone then needs no relearning.
- **A two-digit year** is read by `format-date` itself: a `yy` pattern gives 2000–2099 (Java's reduced
  year, which `FormatDate`'s lenient parser uses), so `29/08/24` is 2024 and `01/01/99` is 2099. A
  four-digit year under the same pattern is still read as written (`29/08/2024` is 2024). Checked
  against `TestFormatDate` and by running the parser.
- **A time that leaves out the year or the date** has the missing parts filled in from the time the stream
  was received (`FormatDate.getBaseTime`). So the same translation is right for a stream received next
  year.

So the rules are settled and live in Stroom, and the model should not restate them. Today, though, the
XSLT question still says "`stroom:format-date(value, pattern, timeZone)` where you know the zone". It
does not mention `ResolvedTimeZone`: only `LiteralsScorer`'s advice does, after the event. That is worth
fixing for XSLT mode as well (step 8).

### The language

A new top-level part, `time`, replaces the `EventTime/TimeCreated` slot. Usually it is just the field:

```json
"time": { "from": "data[@name='time']/@value" }
```

| Field | Meaning |
|---|---|
| `from` | An expression for the input, as a value is; it may use `$values` |
| `pattern` | Optional. Only where the compiler finds several patterns that read every time in the sample and asks the model to choose: the model then names one of those it was offered, and nothing else |

There is no zone field. The model is never asked about zones, offsets, epochs or patterns unless the
sample is truly ambiguous.

Where some records of the sample have no time (the records-jsonl failures in the equalised run left
`TimeCreated` out), the mapping must say so with a kind: e.g. a kind for those records that skips, or
one whose `time.from` falls back to `stroom:meta('ReceivedTime')`. A record with no time that the sample
did not show is unexpected (Part 1).

### Working out the pattern

The validator, not the model, decides how the times are written. It tries a fixed list of forms against
every time `from` gives in the sample, using Stroom's own `FormatDate` parsing so that learning and
serving agree:

- ISO 8601, with or without an offset or fraction;
- epoch seconds and epoch milliseconds (told apart by size, and checked against when the stream was
  received);
- the common log forms: `dd/MMM/yyyy:HH:mm:ss Z` (web servers), `MMM d HH:mm:ss` (syslog, no year),
  `yyyyMMddHHmmss`, `yyyy-MM-dd HH:mm:ss`, `dd/MM/yyyy HH:mm:ss`, `MM/dd/yyyy HH:mm:ss`, with and
  without fractions and with `a` for a 12-hour clock, each also with `yy` for a two-digit year;
- Windows `FILETIME` and similar, if the corpus shows them.

The candidates that read every time are then narrowed by the stream itself: a reading that lands more than a day from when
the stream was received is dropped, which removes most wrong epoch units, swapped day and month, and
a two-digit year read as the wrong part of a date. Then:

- **One form left:** it is used, and written into the compiled mapping so that a reviewer sees it.
- **None:** the mapping is refused: "none of the time forms Stroom knows reads \"…\". Point `from` at the
  time, or join its parts with `concat()` where they are in separate fields". The model's only job is to
  find the time.

**The model never changes the year, or any other part of a time.** `time.from` may select the time and
join parts held in separate fields (a date field and a time field) with separators, and nothing else:
`MappingExpressions` refuses a string literal holding a digit (`concat('20', $yy)`), arithmetic, and
`substring` or `replace` on the time. A two-digit year goes to `format-date` as two digits, and a
four-digit year as four. Widening or cutting a year is exactly the kind of guess the compiler exists to
take away from the model, and `format-date` already does it, the same way in every feed.
- **Several:** the mapping is refused, listing them with a time from the sample read each way, e.g.
  "03/04/2026 10:00 reads as 3 April or 4 March; choose one with `pattern`". Day and month that the
  sample cannot settle end here, and the choice the model makes is written down for a reviewer.

The list is code, so a new form is added once, with a test, and every feed benefits. That is the
point of moving this out of the model.

### The compiler

- Every pattern is compiled to `stroom:format-date(input, pattern, stroom:meta('ResolvedTimeZone'))`, and
  the epoch forms to the one-argument `stroom:format-date` (with seconds multiplied first). Where the
  time carries an offset, `format-date` uses it; where it does not, the resolved zone applies. This is
  exactly the order above, with nothing for the model to decide.
- The compiled time is tested before it is written: where the input is not empty and the result is,
  `format-date` could not read it. The record is then `Unexpected` with the reason "time \"…\" is not
  written as dd/MM/yyyy HH:mm:ss", instead of an event with no `TimeCreated`. `format-date` also logs
  its own ERROR in that case. Whether that ERROR drops the record before the marker is seen, and so
  whether the compiled form should test the input with `matches()` first, is to be checked when
  building.

### Expressions

`MappingExpressions` refuses `format-date`, `format-dateTime`, `xs:dateTime` and the other date functions
in ordinary values, telling the model to use `time`, and refuses in `time.from` anything that changes
the time rather than selecting or joining it (above). Other date fields (e.g. a document's modified time)
are left as values for now. A second, later step could allow `time` on any slot that holds a
`xs:dateTime`.

### The question

`MAPPING_RULES` gives `time` one line: "say which field holds the time, exactly as written; Stroom works
out how it is written, its year and its time zone". Nothing about patterns or zones, unless a refusal asks the model to choose.

### Tests

- **Working out the pattern:** each form in the list; a sample with no day over 12 (several left, so
  refused with both readings); epoch seconds against milliseconds; a time no form reads.
- **Compiler:** a time with an offset, and one without under a `TimeZone` header, a pipeline property and
  neither; a summer and a winter `Europe/London` time; a two-digit and a four-digit year under the same `yy` form; `concat('20', …)` in `time.from` refused; a syslog time with no year, against the stream's
  received time; an unreadable time giving `Unexpected`.
- **The reference mappings** (`TestMappingsAgainstReferenceEvents`) rewritten to `time`, still matching
  their events.
- **The comparison harness:** a field `timeFaults` counting, in valid translations, times that differ
  from the reference's. A held-out run, with a summer time held back from a winter sample, would show
  whether XSLT gets British Summer Time wrong where the mapping is refused.

## Order of work

| Step | Size | Depends on |
|---|---|---|
| 1. `Unexpected` marker, `DeclaredSkips`, `RecordGate` treating it as falling short | S | |
| 2. `otherwise` and `unmatched` become `relearn`; reader, compiler, validator, question | M | 1 |
| 3. `UnseenValuesScorer` checks for the marker; completeness counts it | S | 2 |
| 4. The shortfall question names the table and the new value | S | 1 |
| 5. The validator refuses a table on a field that looks like free text | S | |
| 6. `time`: reader, the list of forms and how they are narrowed, compiler, refusing date functions in values | M | 1 for unreadable times |
| 7. Question text, reference mappings, harness time faults | S | 6 |
| 8. XSLT mode: the rules ask for `<Unexpected/>` instead of a skip, and tell the model to read times in `stroom:meta('ResolvedTimeZone')` | S | 1 |
| Later: "serve as skipped and relearn" per document, keeping the record for the session | M | 1–4 |

Steps 1–4 are one commit's worth and can be tested end to end with a scenario: serve a stream holding a
new code, see the stream deferred, a session open with the record, and the promoted draft serve it.

## Open questions

- Should `Unexpected` show in the UI as its own count beside "events" and "skipped" (e.g. "3 held for
  relearning")? It is a reason a stream is waiting, so probably yes, on the stream's deferral row.
- What happens to a feed whose drafts need review, at night? With this plan it stops until morning. That
  is the right default for audit data. The background option is the answer for feeds that cannot wait.
- Does `format-date`'s ERROR, on a time it cannot read, drop the record before the compiled test sees the
  empty result? (Part 2, The compiler.)
