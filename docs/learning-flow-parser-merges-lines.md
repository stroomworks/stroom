# Learning Flow: a learned parser can merge lines into one record and drop a line, and nothing notices

*Found 3 December 2026 during the mapping language's 1.8 measurement (run `LF18D`), branch
`ai_translations_server_mapping_language`. Status: **fixes 1 and 2 built, 3 December 2026** (uncommitted when
written); fix 3 not started.*

**As built.** `InputCoverage.measure` now takes what each record wrote (`InputCoverageScorer.fieldsOf` reads it
from the parser's output). A line inside a record's span counts as consumed only where at least half its fields
(cut at commas, semicolons, bars, tabs and spaces) appear in the record's values or names, either way round, so
that fixed-width's `20260921091500ALICE` counts for `ALICE`. A record spanning several lines whose field names
are one sequence written again (`dt, who, where, what` four times) is reported ("took lines 2 to 7 as one ...
Cut one record per line"), and the lines it took after its first count against the score. Records of several
lines of *different* forms (an auditd event) are not, since their names are not one sequence repeated. On
`csv-mixed.csv` the merging splitter now scores about 0.22 (206 of 267 characters, times 2 lines in 7 not merged) against the gate's 0.9, where it scored 0.936; the
header-and-one-record-per-line splitter still scores 0.936 (its header is read into a variable, as before).
Tests: `TestInputCoverageScorer`.

## Summary

On the `CSV_MIXED` sample (a CSV file with a header line), every Learning Flow session since the first 1.8
run has learned a Data Splitter that:

- puts **every data line of the sample into one `<record>`**, so the record holds `dt`, `who`, `where` and
  `what` four times over; and
- **drops the first data line** (jim's) entirely: its text is inside the record's range, but none of its
  fields are written.

The parser checks pass it. The fault then shows downstream, differently in each language:

- the XSLT session's stylesheet loops over the repeated fields and writes four events, but jim's is
  still missing;
- the Mapping session's mapping can read only one value per field, so the model wrote
  `data[@name='who'][1]` and the translation writes **one event for every four lines**.

Both drafts scored 0.984. This is not caused by the mapping language: the parser question is the same in
both languages, both sessions wrote the same splitters, and LF18, LF18B and LF18C learned the same parser.

## The parser

The final answer in both LF18D sessions (turns 1619 and 1691), with newlines shown as `\n`:

```xml
<split delimiter="\n" maxMatch="1">
  <group><split delimiter=","><var id="heading"/></split></group>
</split>
<regex pattern="^[^\n]*\n([\s\S]*)$">
  <group value="$1">
    <split delimiter="\n">
      <group value="$1">
        <split delimiter=","><data name="$heading$1" value="$1"/></split>
      </group>
    </split>
  </group>
</regex>
```

The first `split` consumes the header line into `$heading`. The `regex` was written to skip the header,
but the header has already been consumed, so it skips the first data line instead. It also matches all
the remaining text in one go, and a top-level match is one record, so every remaining line ends up in a
single record.

Each session's first candidate was the conventional form, a second `<split delimiter="\n"
onlyMatch="2-">`, which makes one record per line. But it also skips the first data line, because
`onlyMatch="2-"` counts from that split's own first match, which is the first data line. It was refused
with three shortfalls, and the model moved to the regex. The shortfalls themselves are not stored. A
second `<split delimiter="\n">` without `onlyMatch` would have been right.

## Why the checks pass it

- **Coverage counts characters inside a record's range, not characters that became data.**
  `InputCoverageScorer` scores the share of the input's characters inside reported record ranges. Jim's
  line lies inside the one record's range, so it counts as covered even though nothing was written for
  it. The score of 0.936 is the header line (18 of the sample's characters), which is outside every
  record. The gate is 0.9.
- **Nothing checks what a record holds.** No check notices a record holding the same field names
  several times when each line of the sample holds each name once. Four `who` values in one record is a
  plain sign that lines were merged.

## Proposed fixes

1. **A record should hold each field once where the lines do.** After an extraction step, refuse (or
   score down) a record in which a `data` name repeats, when no line of the sample repeats a field. The
   feedback names the record and the repeated names, and says that each line is one record.
2. **Coverage should count what was written, not only what was spanned.** Count a line as covered only
   if some of its text appears in a written `data` value (or a var a `data` reads), so a line swallowed
   by a skip is reported as uncovered. That makes jim's line show up as "line 2 not consumed", which the
   current diagnostic already knows how to say.
3. **Backstop in the mapping validator** (see the mapping plan): refuse a value that takes `[1]` of a field
   the record repeats, so a mapping cannot hide a merged record by reading one of its rows.

1 and 2 fix the cause for both languages; 3 only stops the mapping making it worse.

## Tests

- A scenario regression test that runs `csv-mixed.csv` (the scenario fixture) through the splitter above.
  It must fall short on both counts: repeated fields in a record, and line 2 uncovered. It should fail
  before the fixes and pass after.
- The same fixture with the `onlyMatch="2-"` splitter should report line 2 uncovered.
- The corrected splitter (header `split maxMatch="1"`, then `split delimiter="\n"`) passes with one record
  per line.
- A sample where a line really does repeat a field (e.g. two `tag` columns) must not be refused by fix 1.

## Evidence

| Run | Session | Final parser turn | Coverage |
|---|---|---|---|
| LF18 | Mapping / XSLT | 989 / 991 | 0.936 / 0.936 |
| LF18B | Mapping / XSLT | 1197 / 1213 | 0.936 / 0.936 |
| LF18C | Mapping / XSLT | 1435 / 1409 | 0.936 / 0.936 |
| LF18D | Mapping / XSLT | 1619 / 1691 | 0.936 / 0.936 |

LF18D's corpus streams 2482 (Mapping) and 2492 (XSLT) each hold one record whose `who` values are bob,
pete, dave and sam. Its text starts with jim's line. Stream 2482's output holds one event (bob); 2492's
holds four.
