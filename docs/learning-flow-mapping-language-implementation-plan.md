# Learning Flow: implementation plan for learned mappings

*2 December 2026 · branch `ai_translations_server` · implements the design note
[Learned mappings, compiled to XSLT](learning-flow-mapping-language.html)*

## Summary

Today the model writes the transform's XSLT.
This plan changes that: the model writes a **mapping**, a small JSON structure.

- Its **values** are XPath expressions.
- Its **target slots** are event-logging paths.
- Its **times** use `stroom:format-date` patterns.
- Only the structure around them is new: tables with a required `otherwise`, record kinds, repeats and patterns.

Stroom validates the mapping against the sample and compiles it into XSLT 2.0.
Everything after the compile step is unchanged: the scorers, the stand-in and real runners, `FragmentWriter`, promotion and serving all still receive XSLT.

The approach depends on one open question: will a model trained on XSLT write a new language as well?
So phase 0 answers it first, measuring the mapping against an XSLT control.
Phase 0 also delivers a check that helps today's drafts whatever the answer: the **marker test**.
If the mapping loses the comparison, the work continues with plan B, a constrained XSLT profile, which reaches the same review view another way.

| Phase | What | Feeds it serves | Size | Ends with |
|---|---|---|---|---|
| [0](#phase-0-the-language-offline-and-the-comparison) | The language offline: reader, XPath rules, validator, compiler and the event-logging profile for tier 1. The marker test on today's XSLT. Then the mapping is compared with XSLT on the same feeds | 8 simple feeds, offline | M–L | **Go** (mapping) or **plan B** (constrained XSLT) |
| [1](#phase-1-learning-with-mappings-tier-1) | Learning with mappings, tier 1: the document setting, the question, the reply, compiling in `Conversation`, the embedded mapping, declared unseen-value tests | the 8 simple feeds | L | Three live runs, XSLT against mapping. **Decision point** |
| [2](#phase-2-tier-2-features) | Tier 2: kinds, patterns, multi-column tables, "no value" markers, address slots, all-present blocks | syslog, apache-access, netfilter, auditd, auditd-ausearch, otel-traces | L | The same measures, over three runs |
| [3](#phase-3-tier-3-features) | Tier 3: repeats, embedded JSON, hashing | gateway-audit | M | The same, once sampling covers every record kind |
| [4](#phase-4-the-review-view) | The review view: tables with fallbacks first, comparison with the last run, detecting a hand edit, then editing rows | all | L | A reviewer can approve without opening the XSLT |
| [B](#plan-b-a-constrained-xslt-profile) | Only if phase 0 says no-go: a constrained XSLT profile, checked statically and lifted into the same review view | all | L | Replaces phases 1–3; phase 4 is unchanged |

Sizes are relative: S is a few days, M about a week, L two or more weeks.
Everything is behind a per-document setting that defaults to XSLT, so the existing behaviour remains available throughout.
Other modes, such as index fields, statistics and reference data, are listed in [Later](#later-other-modes).

## Progress

*Updated 2 December 2026, branch `ai_translations_server_mapping_language`.*

| Task | State | Notes |
|---|---|---|
| 0.1 The marker test | Done | `MarkerScorer`, `Leaves`, `Rerun`; `Check.MARKERS` (advice in every preset) with its words. `Attempted` carries an optional `Rerun`, which `Conversation.judge` supplies for a configured transform. A *causation* step was added: a field only counts as deciding a part of the event if changing it to another value the sample held moves that part. Without it, fixed-width's `reason` and `terminal`, which merely go with the outcome, were taken for decisions. Finds fixed-width's and netfilter's run-6 faults; leaves numeric fields alone |
| 0.2 The reader and the expressions | Done | `Mapping`, `MappingReader`, `MappingProblem`, `MappingExpressions`. Kinds, patterns, `noValue` and `unmatched` are refused as "not yet part of the language" until phase 2. Numeric comparisons are allowed in values (a range is a rule); string comparisons and string tests with a literal are not |
| 0.3 The profile | Done, simplified | One class, `TargetProfile`, built from any `TargetSchema`'s XSD through `ContentModels` (which gained `requiredChildrenOf`), instead of an interface and an `EventLoggingProfile`. Paths, child order and required children all come from the schema the document names |
| 0.4 The validator and the compiler | Done | `MappingValidator` (references, unused tables, required children, `{$table}` choices, values run over the sample with Stroom's functions stood in for), `MappingCompiler`, `EmbeddedMapping` (digest for hand edits). The compiled stylesheet passes `LearnedStylesheetCheck`, `TemplateTies` and `MarkerScorer` |
| 0.5 Mappings against the reference events | Partly done | fixed-width, csv-multiline and windows-security (with kinds) match their `*.events.xml`; fixed-width and csv-multiline pass `MarkerScorer`. csv-multiline's note is unquoted with `replace()`, since the fixture's `if starts-with(…)` is a decision. records-json and records-jsonl (two kinds, an outcome table) match `records.events.xml` and pass `MarkerScorer`; an unseen outcome and an unseen kind are marked unexpected. Writing them found that Stroom's JSON parser wraps a document in an outer `map`, so the records are at `/map/map` and `/map/map/array/map`, and that the model's usual `map/map` also matches each record's nested `client` map: the validator now refuses a record path that matches elements inside a record, and names the path of the first record. csv-logon is left: its feed has no parser fixture |
| 0.6 The comparison with XSLT | Done | See [Phase 0.6 results](#phase-06-results), and the [equalised run](#the-equalised-run-2-december-2026) for the result to rely on. Kinds (feature 6) built early, since two "simple" feeds need them. The rerun found that the validator did not check required choices (`Device` or `Door`); it now does |
| 1.1 The document setting | Done | `TransformLanguage` (`XSLT`, `MAPPING`) on `LearningFlowDoc`, defaulting to `XSLT`; chosen under "Learning steps" on the Setup tab (story `SetupTransformLanguage`; all 130 Learning Flow stories pass the leak check) |
| 1.2 The question and the reply | Done | `Template.CONFIGURATION_MAPPING` and `MAPPING_RULES` (built-ins version 13), chosen by `QuestionText` for the transform; `MappingCandidate` reads, validates and compiles the reply inside `Conversation.configure`, and the next question shows the model its mapping. The exhaustion step still asks for XSLT. `TestScenario66LearnsWithAMapping` runs a refused and then a promoted mapping end to end |
| 1.3 The target question | Done | Under "agree the events first" a mapping is held to the agreed targets by the fidelity gate, as a stylesheet is; one that differs falls short and is put right (two more cases in `TestScenario66LearnsWithAMapping`). No code change was needed |
| 1.4 Stream metadata | Done: no change needed | `stroom:feed-attribute` is an alias of `stroom:meta` (`Meta.FUNCTION_NAME_FEED_ATTRIBUTE`), and both read the stream's received attributes through `StreamMetaDataProvider`. So `stroom:meta('System')` gives the feed's System, the allow-list needs nothing more, and decision M4 is settled |
| 1.5 Paths must match the sample | Done | The candidate is validated against the records the transform is given |
| 1.6 The declared unseen-value check | Done | `Check.UNSEEN`, a gate except under Lenient; `UnseenValuesScorer`. It compares against the unchanged document, because the transform may be given every record at once |
| 1.7 Run reports carry the mapping | Done | A turn's answer is the model's reply, so in mapping mode it is already the mapping; the answer dialog now highlights it as JSON (`TurnAnswerEditorController.modeFor`). The compiled stylesheet, with the mapping embedded at its top, is what the draft's translation view shows |
| 1.8 Measure | Under way: no result yet | Three runs on the development instance so far, none of which measured the mapping language: see [1.8 on the development instance](#18-on-the-development-instance-3-december-2026). The next run is `LF18D` |
| — Times, and relearning on the unexpected | Planned | See [learning-flow-mapping-time-and-relearning-plan.md](learning-flow-mapping-time-and-relearning-plan.md): `otherwise` and `unmatched` become `relearn`, and times move into the compiler |
| — Guidance carried by the target schema | Proposed | What event-logging's hand-written text says, carried by any schema's XSD as `appinfo`, so that other targets learn as well as event-logging does; see [learning-flow-target-schema-guidance-design.md](learning-flow-target-schema-guidance-design.md) |
| — A parser that merges lines | Fixes 1 and 2 built | Found in LF18D: CSV_MIXED's learned parser puts every line in one record and drops the first, and the parser checks pass it. Not the mapping language's doing; see [learning-flow-parser-merges-lines.md](learning-flow-parser-merges-lines.md) |
| — Production prompt | Done | The built-in transformation rules now tell the model to skip a record holding a code its sample did not show (built-ins version 12) |

### Review (2 December 2026)

An independent review (Fable) of the branch found the following, now fixed unless marked otherwise:

- **The `UNSEEN` gate failed correct mappings**: it judged each table alone and the first time a field reached it, so two tables on one field, or a table only one kind uses, gave false failures. It now reads each record's kind and tables with `MappingProbe`, judges only the tables that record's event uses, judges the reached tables together (one skip means a skip is expected), and leaves a field that changes a record's kind to the `unmatched` rule.
- **Three inputs bypassed the XPath rules**: `record` must now be a plain path of names or `*`, `remaining` one element name, and an attribute step `@` and a plain name. Paths below a `{$table}` step are checked for each element the table can give.
- **Decisions in values**: a predicate on a literal or a sequence of literals, a comparison with a sequence holding a string, `index-of` with a literal, and a `replace` or `translate` that writes letters or digits of its own are now refused. The design note says plainly that this is a guard, not a proof.
- **Skipping what the sample holds**: the validator now refuses a table where a value the sample holds falls to `otherwise`, and sample records no kind matches. The harness reports the records a valid translation skips.
- **Marker check blind spots**: numeric fields are tested unless what they decide looks like a range (at least three values, each decided part changing once as the number rises); a part counts as a copy only where it equals the field's value.
- **Cost**: the scorers run the candidate through one `Rerun.Session` per pass, and `MappingProbe` sets Saxon up and compiles each expression once.
- **The comparison**: the "untold" run told the mapping arm to prefer skipping; the sentence is now left out of both arms together. Provider errors are counted apart and left out of rates and medians.
- **Not fixed**: a chain with two stylesheets would ask for a mapping at both, since the configuration question does not say which step is last. The digest that detects hand edits is advisory, not tamper-proof. Model-written XPath in the validator runs without a time bound, as learned XSLT does.

### Phase 0.6 results

*2 December 2026. `claude-sonnet-5-5`, 7 feeds × 2 arms × 5 attempts, up to 3 candidates each
(`TestMappingComparison`). records-jsonl was rerun after a harness fault split it into one-field records.*

| Feed | XSLT valid | Mapping valid | XSLT median tokens | Mapping median tokens | Reference match (XSLT / mapping) |
|---|---|---|---|---|---|
| fixed-width | 5/5 | 5/5 | 5,231 | 4,421 | 5/5 / 5/5 |
| csv-multiline | 5/5 | 5/5 | 23,312 | 10,677 | 5/5 / 5/5 |
| nested-entries | 5/5 | 5/5 | 4,141 | 3,175 | n/a |
| records-json | 5/5 | 5/5 | 14,575 | 10,898 | 5/5 / 5/5 |
| records-jsonl | 5/5 | 5/5 | 13,981 | 10,664 | 5/5 / 5/5 |
| nested-audit | 5/5 | **0/5** | 11,915 | 17,446 | n/a |
| windows-security | 5/5 | **0/5** | 17,769 | 28,764 | 3/5 / n/a |

What it shows:

1. **Where a feed's records all become one shape of event, the mapping is as reliable as XSLT and cheaper.** On those five feeds both arms were valid 25/25 and matched the reference wherever there is one, and the mapping used fewer tokens on all five (a third to a half fewer on csv-multiline). The model invented no construct in any candidate.
2. **windows-security and nested-audit need record kinds.** They turn some records into `Authenticate` and others into `Process` or `View`, each with its own required children. A tier-1 mapping has one event shape, so every candidate failed schema validation. These two feeds were wrongly put in tier 1: kinds (feature 6) are needed for them, and the validator should also check required choices such as `Device`/`Door` (it now does; see the equalised run).
3. **The marker check found nothing in either arm, and the question's rules are why.** Both arms were told "do not give a value you have not seen the meaning of one you have", and every final draft in both declares skips. The production question has no such sentence, and run 6's drafts made the silent decisions the marker check catches. So the run does not separate the arms on semantic faults, and suggests that the sentence alone may fix much of the fallback lottery for XSLT.

#### Follow-up runs (2 December 2026)

**Without the sentence, with the worked example:** every final draft in both arms still declared skips. The worked VPN example itself skips an event it has not seen, so it teaches the behaviour as surely as the sentence does.

**Without the sentence or the worked example**, the question closest to the production one. The mapping arm had kinds available (see below).

| Feed | XSLT valid | Mapping valid | XSLT marker findings | Mapping marker findings | XSLT median tokens | Mapping median tokens |
|---|---|---|---|---|---|---|
| fixed-width | 5/5 | 5/5 | **5 of 5 drafts** | 1 of 5 | 9,866 | 9,697 |
| csv-multiline | 4/5 | 4/5 | 0 of 4 | 0 of 4 | 19,777 | 14,036 |
| nested-entries | 5/5 | 5/5 | nothing to measure | nothing to measure | 7,742 | 6,312 |
| records-json | 5/5 | 5/5 | **5 of 5** | 0 of 5 | 17,745 | 14,972 |
| records-jsonl | 5/5 | 5/5 | **5 of 5** | 0 of 5 | 17,624 | 10,936 |
| nested-audit | 3/5 | 5/5 | 0 of 3 | 0 of 5 | 17,953 | 13,796 |
| windows-security | 4/5 | 4/5 | nothing to measure | nothing to measure | 28,262 | 22,334 |
| **Total** | **31/35** | **33/35** | **15 of 23 measured** | **1 of 28 measured** | | |

- **Untold, XSLT makes the run-6 fault again.** All 15 XSLT findings are the same silent decision: `Success = ($result = 'GRANTED')`, so an unseen result becomes a failure that nothing states. It appeared in every measured draft of fixed-width, records-json and records-jsonl.
- **Untold, the mapping does not — but it was told.** *Corrected after review (2 December 2026):* the mapping arm's description of the language says "Prefer skip unless you are sure what an unseen value means", which the XSLT arm was never told, so this row compares a told arm with an untold one. Its one finding is a table with `"otherwise": {"value": "Other"}` for an unseen failure reason: a choice the model stated, in a row a reviewer can read. The behavioural check cannot tell a stated choice from a silent one, which is why phase 1.6 adds the declared check.
- **The mapping was valid as often or more often on every feed, and cheaper on all seven.**

**Kinds**, brought forward from phase 2 (`Mapping.Kind`, `when` read as a test, `unmatched` required), with the original question: windows-security 5/5 valid and 5/5 matching the reference; nested-audit 5/5 valid. Both had been 0/5. A hand-written windows-security mapping with three kinds reproduces the reference events (`TestMappingsAgainstReferenceEvents`).

#### The equalised run (2 December 2026)

*After the review's fixes. Neither arm is told about unseen values or shown the worked example, and the mapping arm's "prefer skip" sentence is left out too, so the two arms are told the same. 7 feeds × 2 arms × 5 attempts, up to 3 candidates each. No provider errors. Results are in `build/live/mapping-comparison-no-rule-no-example-equalised`, and the rerun of two feeds in `build/live/mapping-comparison-no-rule-no-example`.*

| Feed | XSLT valid | Mapping valid | XSLT marker findings | Mapping marker findings | Records skipped (XSLT / mapping) | XSLT median tokens | Mapping median tokens |
|---|---|---|---|---|---|---|---|
| fixed-width | 5/5 | 5/5 | **4 of 5 drafts** | 0 of 5 | 0 / 0 | 17,169 | 9,683 |
| csv-multiline | 2/5 | 3/5 | 0 of 2 | 0 of 3 | 0 / 0 | 20,488 | 9,643 |
| nested-entries | 5/5 | 5/5 | nothing to measure | nothing to measure | 0 / 0 | 10,025 | 6,157 |
| records-json | 3/5 | 4/5 | **3 of 3** | 0 of 4 | 0 / 0 | 18,413 | 15,409 |
| records-jsonl | 5/5 | 1/5, then **2/5** | **3 of 5** | 0 of 1, then 0 of 2 | 0 / 0 | 17,695 | 16,760 |
| nested-audit | 5/5 | 0/5, then **2/5** | 0 of 5 | nothing to measure | 0 / 0 | 17,089 | 15,257 |
| windows-security | 5/5 | 5/5 | 0 of 4 | 0 of 5 | **15 of 75** / 0 | 25,547 | 23,462 |
| **Total** | **30/35** | **28/35, then 31/35** | **10 of 24 measured** | **0 of 18 measured** | | | |

"Then" is a rerun of the mapping arm on those two feeds after the required-choice check was added to the validator.

- **Told the same, XSLT makes silent decisions and the mapping does not.** The 10 XSLT findings are the run-6 fault again (`Success` decided by comparing with `'GRANTED'`, so an unseen result silently becomes a failure), on fixed-width, records-json and records-jsonl. No valid mapping made one. It is still one fault, on three feeds of which two share a reference, so the evidence is narrow, but the confound is gone.
- **The mapping did not buy safety by skipping.** No valid mapping skipped a record of the sample. The only skips were the XSLT arm's on windows-security, 15 of 75 records.
- **Validity is the mapping's weak point when nothing tells it how to treat odd records.** Every failure on nested-audit and records-jsonl came from the validator, not the compiler: records of the sample that no kind matches, a value the sample holds that no row covers, or a required element left out. Five of the nested-audit failures, and two of records-jsonl's, were one gap in the validator. It did not check that `EventSource` holds `Device` or `Door`, so the model learned of it only from schema validation after compiling, one candidate too late each time. The validator now checks required choices (`ContentModels.requiredChoicesOf`), and those feeds rose from 1/10 to 4/10. The rest are the model failing to give every kind of record in the sample a kind within three candidates. The earlier run, whose mapping arm was told to prefer skipping, was 10/10 on the same two feeds.
- **Cheaper on all seven feeds**, by 5% to 53% at the median.
- **windows-security matched its reference 0/5 in both arms** here, against 5/5 for the mapping with the full question. This was not investigated; with the worked example left out, neither arm wrote the reference's shape of event.

The production question now carries the sentence about unseen values for both languages (built-ins version 12), so in production both arms are told. The equalised run measures what each language does when the prompt does not work: XSLT falls back on silent decisions, and the mapping on stated ones or on failing to validate.

### Second review (3 December 2026)

A second independent review (Fable) of the branch up to `7ea4a42a0d`. Fixed:

- **A relearn could not add a kind, or settle a time form, for a held record beyond the sample.** The validator saw only the learning prefix, so a kind written for the held record was refused as matching nothing. A mapping is now validated, and its time settled, over the held records as well (`Conversation.validatedOver`). A relearning session that has had nothing answered yet also now runs the whole stream before its first round, as later rounds do, so its first round knows the held records; a session with answered turns is judged as before, so that replaying them judges each candidate as it was judged when asked. `TestScenario67` covers a new kind on the last record of a stream sampled at ten records.
- **`{"remaining": …}` written into `Data`** was let through by the previous commit and compiled to text that `Data` cannot hold. The refusal is restored with a hint to use a text element such as `EventDetail/Description`. Note for later: the model writes `remaining` into a `Data` element in about a third of the earlier comparison candidates (201 of 470), which suggests compiling a `remaining` slot ending at `Data` into one `<Data Name Value>` per field, which is what the model means.
- **Times with an offset:** each offset form's guard now matches only what its pattern reads (`XXX` for `+05:00`, `XX` for `+0500`, with and without a space before the offset), so such times are read rather than refused, and a time in another form at serving is marked unexpected rather than passed to `format-date`. The validator refuses a time expression that selects the time but leaves out an offset the record writes straight after it (`substring-before($time, ' +')`, `tokenize`), which would have shifted every event silently.
- **Decisions in values the syntax rules let through** (`exists(data[@name='result'][@value='GRANTED'])`, `compare($result, 'GRANTED') = 0`, `$result = $yes` with a value holding a string, `string-length($result) = 7`): found by experiment (`HiddenDecisions`): each field whose values look like codes is changed to a marker, and a slot that reads no table and changes, but not to a copy, decided on the field. It refuses all four forms; run over all 470 readable model-written mappings of the earlier runs, it refuses none.
- **`settled()` threw out of the session** where no sample record becomes an event under a mapping with a time: such a mapping is now refused with a message, and the candidate catches the error as well.
- **Record paths:** the validator refuses a record path that also matches elements inside a record (JSON's `map/map` matching each record's nested maps) and names the path of the first record. Live, records-jsonl went from 2/5 and 1/5 valid to 5/5.

Still open: an expression the probe cannot evaluate passes silently (6); a `contains` table with a `""` row is a catch-all (7); a sample whose every date has day equal to month settles day-first without asking (8); an `Unexpected` marker nested inside an event is stripped and not acted on (9); and the nits (the time field listed again among remaining fields, marker text matching short `contains` rows, variable scoping in the expression walker, element order for `{$table}` steps, `$name` in a string literal counted as use, empty parents written, stale swagger for `transformLanguage`).

### Third review (3 December 2026)

A review of the fixes above (Fable) found five things, now fixed:

- **A relearning resumed after its first answer lost the held records**, because the full pass ran only while nothing had been answered. It now runs for any session that began as a relearning, known by its first recorded question having been told of shortfalls, which a first learning's first question never is. A session that began as a first learning (whose binding came from its own first round) is still judged as it always was, so its replay is unchanged. `TestScenario67` parks a relearning after its chain and parser answers and resumes it.
- **Mixed offsets made a relearning unsatisfiable**: a mapping has one time form, and no single Java pattern reads `+05:00` and `+0500` alike (an optional section does not backtrack). The first form for each layout now takes the offset's colon out before reading, in the compiled stylesheet and in the validator alike, and reads the rest with `XX`, so `+05:00`, `+0500`, `+05` and `Z` are all read by one form, with or without a space before the offset. The colon-only forms are kept after it so that a stylesheet compiled with one is still understood. Where times are written in ways no one form reads, the message now quotes two times that differ, not a readable one.
- **The dropped-offset check:** a word starting with `Z` after the time is no longer taken for an offset; an offset after a fraction of a second, and a zone name, are now caught. Zone names that mean one zone only (`UTC`, `GMT`, and the US zones) are read by new forms; others, such as `BST`, are not, because Java reads some of them as a zone the record did not mean.
- **Cost:** `HiddenDecisions` changes each field at most ten times, not in every record of a document given whole. `UndecidedOutcomes` still changes it in every record, since leaving records out there could turn a decided field into a false refusal; its cost on a large single document remains.
- **Codes that are not plain words** (`ACCESS GRANTED`, `E0`) are now tested by `HiddenDecisions`, up to 12 distinct values; numbers stay out, since comparing a number is how a range is written. A shortened or filtered copy (`substring`, digits taken out), whose characters all appear in order in the marker, is a copy, not a decision. Over the 470 earlier model-written mappings it still refuses none.

### The first review's remaining items (3 December 2026)

- **Expressions that fail on every record** (a cast that never succeeds, a function given the wrong number of arguments) are refused with the error, where the expression calls no `stroom:` function, whose stand-in here may not do all the function does. One that fails on some records only is not.
- **An empty `contains` row** matches an empty value only, in the compiled stylesheet, the probe and the validator alike (`Mapping.containsCode`), so it is no longer a catch-all.
- **Day-first or month-first:** a day/month-swapped form is no longer merged away when it reads the sample alike (every day equal to its month). Where the sample cannot tell the two apart (no day above 12), the reading nearer to when the stream was received wins if it is nearer by more than a day on average, since a live log's times lie close to it and a swap moves a date by weeks; otherwise day-first is assumed, as decided for the application's current users (3 December 2026), and the model is not asked. A `pattern` the model gives still wins. The demo CSV feed's hand-written mapping says `d/M/yyyy H:mm:ss`, as Stroom's own demo translation reads it.
- **An `Unexpected` marker inside an event** makes the whole record unexpected, in the record gate and in the record count, rather than being stripped and the event served without the value it stood for.
- **Nits:** the time's field is no longer listed among the remaining fields, and `@name eq '…'` names a field as `=` does; a predicate on a sequence of paths, `(a, b)[@value != '']`, is reading, not a decision; a `contains` table with a row the marker itself holds (`"EN"`) is left unjudged by `UNSEEN` rather than failed; a parent is written only where something below it is; an element chosen by a table takes the place in schema order of the earliest element its table can give; a `$name` inside a quoted string is not a use of the table (`Mapping.refersTo`); the swagger spec now has `transformLanguage`. Variable scoping in the expression walker is left: a reference it misreads now fails when the probe compiles the expression, which the first item reports.

### Fourth review (3 December 2026)

A review of the above (Fable) found these, now fixed:

- **A relearning refused the kinds of the mapping it replaces** where this stream held none of their records, since every kind needed a record in the sample. A kind whose test is unchanged from the replaced mapping now needs none (`MappingValidator.kindTests`, passed from `Conversation` through `MappingCandidate`), as a table row the sample does not hold needs none. Without it, kinds learned from earlier streams or rounds were dropped and relearned in turn.
- **A first learning resumed twice was taken for a relearning:** a replayed turn was recorded again with what the replay was told, so its first turn gained shortfalls it was not asked with. A replayed turn now keeps what it was first recorded as asking, where it asks the same question (`Sessions.Recorder.asked`).
- **Parents written only where something below them is** left out a required element whose children are all optional (an empty `Device`, where `EventSource` must hold `Device` or `Door`). A parent the schema requires, or one of a choice it requires, is now always written.
- **Zone names** are read as the fixed offset they stand for all year, in any case: `EST` is UTC-5 in July too, as a system writing a fixed name means it. `CST` and `CDT` are left out, since `CST` is also China Standard Time.
- **Hidden decisions:** each field is now tried for each value it holds, up to three times, not on its first ten records only, so a decision on a rare value after a run of common ones is found. A value counts as a copy where it is part of the field's text both before and after the change (`substring-after($action, 'LOG')`), and an empty result is a copy except in a yes-or-no element. Over the 470 earlier mappings it still refuses none.
- **Expressions failing on every record:** an expression built on a value that takes a `stroom:` function's result, directly or through other values, is no longer refused, since the stand-in gives a string where the function may not; a table's `from` that fails on every record is now refused too.
- **Nits:** hours alone after a time (`-12 bytes`) count as an offset only where nothing but punctuation follows; an event holding a nested `Unexpected` marker is left out of the events the scorers judge (`OutputRecords`, `Leaves`), and a marker inside another marker no longer lowers the record count.

### Fifth review (3 December 2026)

Carrying a relearning's kinds over had gaps, now closed. A kind is kept only where everything it means is unchanged from the replaced mapping: its test, its event, and every value and table they read, directly or through one another, compared with white space collapsed outside quotes only (so a changed literal, or a changed value the kind reads, makes it a new kind). A table may gain rows, which is how a relearning usually fixes a held record, but each row it had must still be there meaning the same, and in a `contains` table, whose rows are tried in order, its old rows must still come first in their order; where a kind has the test of a replaced one but differs, the refusal names what differs (its event, a value, a table) so that the model puts it back rather than dropping the kind. This hint also replaces the advice to reorder where such a kind is taken for shadowed by a kept kind before it. The values only kept kinds read, in their tests, events or tables, need no record in the sample. A kind whose records an earlier kind takes is reported, naming the kind that takes them, unless both are kept in the order they had, since a specific kind before a general one is meant to take the records both match. The refusal for a kind with no record says that a kind kept exactly as it was needs none. A zone name after a time is taken for a dropped zone only in capitals. Left as low: a shortened code joined to other text (`concat(substring($result, 1, 3), '-', $user)`) is taken for a decision; a single-letter decision outside a yes-or-no element can pass as a copy; a child required in one of several declarations of an element's name is treated as optional; a zone written with no space before it is not read; a month-first backlog delivered weeks late is read day-first, as the default says.

### The mapping question carried the stylesheet's rules (3 December 2026)

Found on the development instance: in mapping mode the transform question still held the whole stylesheet passage of the transformation rules before the mapping rules, so the model was told to declare `xpath-default-namespace`, read times with `stroom:format-date` and a `$zone` variable, and write `<Skipped>` and `<Unexpected>` markers, and then that a mapping uses no date functions and has no markers. The passage is now shared, with three slots filled for the document's language: how the input is read (`readingRule`), how a stylesheet reads its times (`timeRule`, empty for a mapping, whose own rules cover the time), and what is written for a record that is not an event or holds an unseen code (`recordsRule`: markers for a stylesheet; a kind that skips, or a table with no row, for a mapping). The mapping rules now also say that remaining fields go into a text element such as `EventDetail/Description`. Built-ins version 16. **The comparison harness wrote its own mapping question, so the comparisons above measured a cleaner prompt than production sent; the live scenario runs used the mixed one.** The first development-instance run (`LF18-*` feeds) was stopped once found: 15 of 16 sessions had promoted, and none of the streams had been served.

### Any target schema, and "output" (3 December 2026)

The part of a mapping that says what a record becomes is now `"output"` (top level and in each kind); `"event"` is still read, since stored mappings keep the name they were written with, and giving both is refused. The time may name its element with `"to"`, which must be a date and time in the target schema (`xs:dateTime` or a named type restricting it, as event-logging's `DateTimeSimpleType` does); it defaults to `EventTime/TimeCreated`. The mapping rules no longer assume event-logging: they name the target's record element and an example path from it, say where the time may go, and give the event-logging examples and worked mapping only where the target is event-logging (built-ins version 17). Building the sightings test found that a choice the record element itself must make (`Bird` or `Mammal` in `Sighting`) was never checked; it now is. Still open: the target root's own required attributes (the sightings schema's `Version`) are written only for event-logging. Separately, three faults the guide found are fixed: a digit in a field's name in `time.from` was taken for a digit of the time; a slot reading a value built on a `stroom:` function was refused as finding nothing; and `Leaves` read only lower-case `name` and `key` as naming a field, so the Windows `Data Name="…"` fields merged into one and the hidden-decision check took the names for codes.

### 1.8 on the development instance (3 December 2026)

*Two copies of the "Smart Pipelines MCP" Learning Flow document, identical but for the transform language: "Smart Pipelines MCP XSLT" (`324e883d-4d89-4d9b-b7c5-0751582aa6ec`) and "Smart Pipelines MCP Mapping" (`909ded93-4c04-4740-a9da-130e92550026`), in the folder `04897458-eab3-40fd-b2d6-2cac9ad5b696`. Each run makes eight feeds `<RUN>-<FORMAT>-EVENTS` (FIXED_WIDTH, CSV_MULTILINE, CSV_MIXED, WINDOWS_SECURITY, RECORDS_JSON, RECORDS_JSONL, NESTED_AUDIT, NESTED_ENTRIES), each with an XSLT and a Mapping pipeline and a processor filter for each, and uploads the eight samples at once over MCP. The target schema on the instance is **event-logging v4.1.0**.*

Three runs, none of which has yet measured the mapping language:

- **`LF18`**: the mapping question carried the stylesheet's rules too ([above](#the-mapping-question-carried-the-stylesheets-rules-3-december-2026)). Stopped by soft-deleting its streams; 15 of 16 had promoted. Its processor filters (95–110) were still enabled when last looked at; disable them in the UI if they are in the way.
- **`LF18B`**: void. A Gradle run in the devcontainer rewrote the `build/` outputs the host Stroom was running from (`NoClassDefFoundError`). Never run Gradle here while the host instance runs from this tree.
- **`LF18C`** (built-ins version 17, commit `f6196b2ab4`; filters 127–142): 16 of 16 promoted, no error streams, nothing served yet when last looked at. **But all eight Mapping sessions promoted XSLT, not a mapping.** In each, the validator refused all five mapping candidates, and the flow's exhaustion step (`admit`), which always asks for XSLT, wrote what was promoted. The refusals were not the model's: `TargetProfile.of` took the target root's *first* child as the record element, and event-logging 4's `Events` holds an optional `SharingData` before its `Event`s, so every path below `Event` was refused ("SharingData holds text, not "EventDetail"") and so was the time. The model then chased the feedback (`"SharingData": "concat(…)"`, then `"."`, then `""`). Its first FIXED_WIDTH mapping was right but for nothing; it compiles once the record element is fixed. Every test used event-logging 3.0.0, which has no `SharingData` there, so none caught it.
- **`LF18D`** (commit `2fc2462e69`; filters 143–158; raw streams 2469–2476, uploaded 11:22 UTC): set up as LF18C, with the same eight samples (the RECORDS_JSON sample is LF18C's twelve-record stream, not `records.json`; the other seven are the scenario fixtures, and the raw and compressed sizes match LF18C's exactly). All 16 sessions finished within about five minutes as drafts (`AWAITING_REVIEW`; both documents promote in `REVIEW` mode, so nothing is served until a draft is accepted, which is also why LF18C served nothing). **All eight Mapping sessions drafted a mapping**, not the exhaustion step's XSLT. By language (tokens for the whole session; tries are translation candidates, the parser steps not counted):

  | Feed | Mapping tokens | Mapping tries | XSLT tokens | XSLT tries |
  |---|---|---|---|---|
  | NESTED_ENTRIES | 4,672 | 1 | 5,113 | 1 |
  | NESTED_AUDIT | 19,106 | 2 | 39,901 | 3 |
  | FIXED_WIDTH | 33,880 | 2 | 17,142 | 1 |
  | CSV_MIXED | 29,624 | 2 | 27,162 | 1 |
  | CSV_MULTILINE | 49,579 | 2 | 30,788 | 1 |
  | RECORDS_JSON | 40,889 | 3 | 22,870 | 2 |
  | RECORDS_JSONL | 61,429 | 4 | 42,635 | 3 |
  | WINDOWS_SECURITY | 67,102 | 3 | 101,777 | 3 |
  | **Median / total** | **37,385 / 19** | | **28,975 / 15** | |

  Every draft scored 1.0 but CSV_MIXED (0.984 in both languages). Only one mapping was accepted at the first try, against four stylesheets. The mapping used fewer tokens only on the two nested XML feeds and Windows; on the record-per-line feeds it took about one extra try and up to twice the tokens. The equalised offline run had the mapping cheaper on every feed, but it used a cleaner question than production sends, so this is the first measure of the production question.

  **Why the mappings fell short**, replayed offline through `MappingCandidate.of` against each feed's *Learning Flow Corpus* stream (the parsed records the session was judged on). For all 11 answers the validator refused, the problems it gives now are as many as the shortfalls the next turn recorded, so the replay reproduces what the sessions were told. Two more answers compile, so their shortfalls came from the judging checks after compilation: FIXED_WIDTH's first (7) and WINDOWS_SECURITY's second (5). The refusals:
  - *A required child left out* (3 answers): `EventSource` must hold `Device` in event-logging 4.1.0, and the question does not say so.
  - *A path the schema does not have* (4 answers), mostly a `Description` guessed under a branch (`Authenticate`, `View`, `Delete`), and once `File/Classification`, which holds elements.
  - *The language's own form* (4 answers): a kind with an empty `output` (meant as "nothing beyond the shared paths", which the language refuses), a predicate in `record`, `remaining` written as a path, and a `replace()` that writes a word.
  - *CSV_MIXED's parser*, not its mapping: the DSParser learned in **both** sessions puts four CSV lines in one `<record>`. The first mapping read each field as a sequence and was refused; the accepted one reads `data[@name='who'][1]` and so makes **one event from every four lines**, dropping the rest without a word. The XSLT session's stylesheet makes four events from the same record. Both scored 0.984, so nothing flagged the loss. **The parser is not the mapping language's doing**: the extraction question is the same in both languages (`QuestionText.configuration` adds the mapping rules only for the XSLT step), both sessions wrote the same splitters turn for turn, and every run since LF18 ended on the same parser (coverage 0.936 each time). It merges the sample's data lines into one record and skips the first data line; coverage counts that line as covered because it lies inside the record's range, and nothing checks that a record holds each field once. The mapping language makes the fault worse rather than causing it: XSLT can iterate over the repeated fields, while a mapping can only take one. Recorded as a task in [learning-flow-parser-merges-lines.md](learning-flow-parser-merges-lines.md).

  **The served events** (all 16 drafts accepted; Events streams 2495–2524, every Error stream only its "Served by" line). Each feed's events were checked against its input, record by record, by four reviewers (Fable); the main findings were confirmed by hand:

  | Feed | Mapping | XSLT | More correct |
  |---|---|---|---|
  | FIXED_WIDTH | No faults (adds `Outcome/Reason`) | No faults | Equal |
  | NESTED_ENTRIES | No faults; entry id dropped | No faults | Equal |
  | CSV_MIXED | **1 event from 6 lines** | 5 events (jim lost) | XSLT (the parser fault above) |
  | CSV_MULTILINE | Note keeps its CSV quoting in 15 of 20; embedded newline becomes a space in 6 | No faults | XSLT |
  | NESTED_AUDIT | **Client ip written on the server's `Device`** in all 8; entry id dropped | No faults | XSLT |
  | RECORDS_JSONL | **Client ip and port on the server's `Device`**, host as `System/Name`, in all 12 | No faults | XSLT |
  | RECORDS_JSON | Session id and duration lost on the 3 logouts | No faults | XSLT |
  | WINDOWS_SECURITY | Nothing false; drops domain, logon id, record id, parent process | Host name in `Environment`; keeps the rest | XSLT, narrowly |

  Time, user, action and outcome are right everywhere in both languages. Both write constants the data does not hold (`Environment` "Production" in most feeds). **Against the go criterion "fewer semantic faults", the production question fails it**: the mapping is worse on six feeds and better on none. The causes:
  - **The validator refused a right answer.** CSV_MULTILINE's first mapping unquoted the note correctly (`replace(replace(…, '^"(.*)"$', '$1', 's'), '""', '"')`); the decision check refused it as "`replace()` that writes a word of its own", though it writes no word, so the model fell back to `normalize-space()`, which keeps the quotes and flattens the newlines. A false positive in the decision check, and the cheapest fix here.
  - **The client put on the device** (two feeds): the mapping wrote `EventSource/Device/IPAddress` beside the server's host name where the stylesheets wrote `Client`. Possibly nudged by the "`EventSource` must hold `Device`" refusals; the question should say what `Device` and `Client` are.
  - **Fields the mapping does not name are lost.** The stylesheets fold leftover fields into a `Description`; the mappings mostly do not, and `remaining`, which exists for this, was misused and refused in RECORDS_JSONL.
  - **CSV_MIXED's parser**, recorded separately.

  **Fixed after LF18D (built-ins version 18, uncommitted when written):**
  - *Not a false positive after all.* The refused unquoting wrote its quotes as `&quot;`. The compiler escapes an expression into the stylesheet, so XPath would have read the six characters `&quot;` and nothing would have been unquoted; the refusal was right, but it gave the wrong reason. `MappingExpressions` now refuses an XML reference first, saying that an expression is XPath in a JSON string and that a quote is written `\"`.
  - *`Device` and `Client`.* The event-logging target text said EventSource needs "one of Device, Client, Server or Door"; in 4.1.0 `Device` is required and is the device the generator runs on. A model that wrote only `Client` was refused for the missing `Device` and moved the client's address there. The text now says `Device` is the host that wrote the record and the device a user or program connected from is `Client`, never `Device` (the shared text, so stylesheets are told it too).
  - *`remaining`.* `{"remaining": "*"}` lists every field named by `@name` or `@key` at any depth, a nested JSON field by its key path (`session.id=s-0703`). A `remaining` that lists no field of any sample record is refused, saying which form fits. The mapping rules say `"*"`, and "Lose no field: one with no typed element of its own goes there". XML whose fields are plain elements still has no `remaining`.

  Five new tests and two reworded ones, each failing before and passing after. The six affected classes (145 tests) and the whole learning-flow suite pass, run with plain `javac` and the JUnit launcher in the scratchpad because the host instance runs from `build/`. The exceptions are four tests that read `Templates.VERSION`, which other classes in the old jar inline as 17, and `TestDemoContentPack`, whose untracked `smart-pipelines-demo-v1.0.zip` still stamps built-ins version 17 and needs `GenerateDemoContentPack` run. Both want a real Gradle build to confirm. Checkstyle passes on the changed files.

- **`LF18E`** (built-ins version 18, commit `028ce2fcc0`; folder *Smart Pipelines MCP / LF18E*; filters 159–174; set up by `setup_run.py` with LF18D's eight samples byte for byte). All 16 sessions drafted, every Mapping session a mapping, and all were accepted and served (Events streams 2550–2596). Learning cost: the mapping still needs more tries (19 against 12; one mapping accepted at the first try against four stylesheets) and more tokens (median 35,079 against 20,393), with WINDOWS_SECURITY's mapping the outlier at four tries and 109,437 tokens.

  The served events, checked record by record against the inputs (Fable reviewers; main findings confirmed by hand):

  | Feed | Mapping | XSLT | More correct (LF18D) |
  |---|---|---|---|
  | FIXED_WIDTH | No faults | **`Device/HostName` "Unknown"** and the terminal in `Client`, all 30 | Mapping (equal) |
  | NESTED_AUDIT | No faults; client in `Client`; entry id, department and size in `Description` | Entry id dropped, all 8 | Mapping (XSLT) |
  | WINDOWS_SECURITY | Nothing false or lost (the rest as `Key=value` in `Description`) | The channel, "Security", in `Environment` | Mapping, narrowly (XSLT) |
  | NESTED_ENTRIES | No faults | No faults | Equal (equal) |
  | RECORDS_JSON | No faults; `session.id=s-0703 session.seconds=240` kept | No faults | Equal (XSLT) |
  | RECORDS_JSONL | No faults; client in `Client` | No faults | Equal (XSLT) |
  | CSV_MULTILINE | Quotes now removed; newline still a space in 6 of 20 (`normalize-space()`) | No faults | XSLT (XSLT) |
  | CSV_MIXED | 1 event from 6 lines; location "office" as `Device/HostName` | 5 events (jim lost) | XSLT (XSLT) |

  **Against the go criterion "fewer semantic faults": the mapping is now better on three feeds, equal on three and worse on two, against better on none and worse on six in LF18D.** Every fault the three fixes aimed at is gone from the served events: no client on a `Device` (NESTED_AUDIT, RECORDS_JSONL), the logouts' session kept (RECORDS_JSON), no CSV quoting (CSV_MULTILINE), and Windows' domain, logon id, record id and parent process kept. What is left:
  - **The `Device` wording overreaches where a log names no host.** Telling the model that `Device` is the host that wrote the record, and `Client` the device connected from, made the XSLT for FIXED_WIDTH write `Device/HostName` "Unknown" and move the terminal to `Client`, and the CSV_MIXED mapping write the location "office" as a host name. The text should say that where no host is named, the terminal or workstation that recorded the event is the `Device`, never to write a placeholder, and that a place goes in `Device/Location`.
  - **`normalize-space()` flattens a multi-line note.** The mapping rules' example wraps every value in it. Free text should be copied as it is (`string(...)`).
  - **CSV_MIXED's parser**, recorded in [learning-flow-parser-merges-lines.md](learning-flow-parser-merges-lines.md); both drafts still score 0.984.
  - **The cost**: more tries and more tokens for the mapping. Replaying WINDOWS_SECURITY's refusals is the place to start.

  **Fixed after LF18E (built-ins version 19):** the target text now says that where the record names no host, the terminal or workstation it was recorded at is the `Device`, to write no placeholder such as Unknown, and to put a place in `Device/Location`; the mapping rules say to copy free text with `string(...)`, since `normalize-space()` turns its line breaks into spaces. The whole learning-flow suite passes (plain `javac` and the JUnit launcher, with every class that inlines `Templates.VERSION` recompiled), the demo pack was regenerated (only `builtInVersion` changes), and checkstyle passes.

- **`LF18F`** (built-ins version 19; folder *System / Smart Pipelines MCP F*; filters 175–200): LF18E's eight samples plus the five scenario logs, `apache-access.log`, `auditd.log`, `auditd-ausearch.log`, `netfilter.log` and `syslog.log`. 23 of 26 sessions drafted; three parked. The two wording fixes held: FIXED_WIDTH's stylesheet puts the terminal in `Device` again, CSV_MIXED's mapping puts the location in `Device/Location/Site`, and CSV_MULTILINE's mapping copies the note with `string(...)`. The new logs cost far more in both languages (the mapping's median 59k tokens against 20k; 40 tries against 24; NETFILTER's stylesheet alone 584k).

  The three parked sessions, replayed offline where they were mappings (`scratchpad/lf18f-replay`: the session's own accepted Data Splitter run over the raw log, then each answer through `MappingCandidate.of`):
  - **AUDITD_AUSEARCH, mapping: no time form reads the log's times.** `ausearch -i` writes `09/21/2025 23:58:02.114`, and `TimeForms` has `M/d/yyyy H:mm:ss` and `d/M/yyyy H:mm:ss` but no slash, dot or dash date with a fraction of a second; only the ISO forms take `[.SSS]`. All five candidates were refused on the time (one gave the right pattern and was told it was not a known form; one tried `replace()`), and the XSLT fallback then ran out of time (388k tokens). A stylesheet reads its own time with `stroom:format-date`, so this blocks only a mapping. **Fix: add the fraction to the slash, dot and dash forms**, with a test on this log's times.
  - **NETFILTER, mapping; AUDITD_AUSEARCH, stylesheet: records of kinds the sample never showed.** Both passed on the sample and failed completeness over the whole stream. NETFILTER has 19 rule prefixes, two of them (`FW6-FWD-ICMP`, `FW-IN-VPN`) once each and not in the sample; the mapping will not guess what an unseen code means, so those records were held. `auditd-ausearch.log` has 22 record types, six of them once each (`ADD_GROUP`, `ADD_USER`, `ANOM_ABEND`, `CONFIG_CHANGE`, `SOCKADDR`, `USER_LOGOUT`), and the mapping's kinds would have missed them too. NETFILTER's stylesheet got through with an `xsl:otherwise`, which may be a guess; to check in its served events. **The flow parks here where serving would relearn:** at learning time, the whole-stream check should show the model the records that fell short, as a relearning session does, rather than park with "raise the sample size". A task, like the parser's.

  **Fixed after LF18F (built-ins version 20, uncommitted when written).** No review step by a second model: there is none, and the live models may be small.
  - *Time forms with a fraction of a second*: `yyyy/MM/dd`, `d/M/yyyy`, `M/d/yyyy`, `d/M/yy`, `M/d/yy`, `d.M.yyyy`, `d-M-yyyy`, `d-MMM-yyyy` and `d-MMM-yy`, each with `H:mm:ss[.SSS]`, as new forms after the old (a stored mapping names its form). Replayed, AUDITD_AUSEARCH's mappings are no longer refused on the time; what remains is the next item.
  - *`remaining` for plain XML*: `"*"` lists each leaf element and attribute holding text, named by its path (`session.client.ip`), leaving out the paths the values read (read from the expressions' text, `MappingCompiler.readPaths`).
  - *A kind may have an empty `output`*; the refusal of a non-object now says `"output"`, not `"event"`.
  - *Learning rounds* (`Learning.learnAndBind`): where the candidate passes on the sample but fails a gate over the whole stream, the records it falls short on (judged each against the record bar, or marked unexpected, as the record gate holds them when served; up to five; the last record left out where only the stream's first bytes are in memory) open another round of the same session, with a mapping carried in so that it is added to, up to the session's rounds and budgets. A candidate that falls short only of measures of the whole stream (yield, coverage), with no record of its own, parks as before. The records go into the regression corpus. Test: `aRecordTheSampleDidNotHoldIsShownToTheModelInAnotherRoundRatherThanParking`.
  - *The parser's coverage*: see [learning-flow-parser-merges-lines.md](learning-flow-parser-merges-lines.md).
  - *Not done: a sample chosen to cover the long tail.* With the rounds, a record the sample missed is shown to the model anyway, so choosing the sample for variety would mainly save a round, and it would weaken the held-out check, whose point is to judge a candidate on records it was not shown.

  The whole learning-flow suite passes (1,013 tests; the demo pack regenerated for version 20); checkstyle passes.

  Next: accept the 23 LF18F drafts and compare the served events; then LF18G on this build. To consider: name a target's required children in the question (or say where a description may go); let a kind's `output` be empty; refuse a value that takes `[1]` of a field the record repeats; and look at why the CSV_MIXED parser groups lines.

- **`LF18G` to `LF18M`** (7 December 2026): **not written up.** The code's comments name LF18H, LF18I, LF18L and LF18M as where the faults below were seen, but no record of these runs (set-up, folders, filters, results by language) was kept here. Read them back from the database as described under *How the LF18C sessions were read* below before relying on them.

  **Committed on 7 December (`9da2c8d2c9`, built-ins version 22):** the mapping question lists the paths a mapping may write, with whether each is required, the values it allows and what it is for, read from guidance the target schema may carry in its `xs:appinfo` (built in for event-logging), instead of describing how the schema is built ([learning-flow-target-schema-guidance-design.md](learning-flow-target-schema-guidance-design.md)); and a kind may name its own time (`Mapping.timeOf`), so that a syslog's BSD and RFC 5424 lines can each be read.

  **Fixed after them (built-ins version 24, uncommitted when written):**
  - *A separator line is not a record* (`SeparatorRecords`). In LF18H and LF18I every parser split `auditd-ausearch.log` on line breaks, so each `----` was a record and each line of a command's block another: one command became five events, each with a part of what happened. The mapping language cannot read a record's neighbours, so only the parser can put the block together. A parser's records that are one run of a punctuation character, recurring (at least two, and at least a fifth of the records), with more than one record between two of them somewhere and mostly short runs between them, now fail wholeness. A table's rule split into fields (`==== ======`) holds several values, so is not taken for one. The parser rules carry a worked example: split on `----\n`, then on line breaks, each line's fields in a `<data>` named after its `type=`. Test: scenario 68 (`TestScenario68AnAuditBlockIsOneRecord`), `TestSeparatorRecords`.
  - *A later round starts at the transform* (`Settled`, `Conversation.startingFrom`, `Learning.startingFrom`). A round after the first walked the flow from the start, asking again for the chain, split and parser, and the model could rewrite a parser that was right: in LF18L one session spent six of its seventeen questions getting back to where its first round had been, and ran out of time. A later round now keeps what the round before settled and is asked only for the transform; where the parser fell short (input coverage, wholeness, or records lost before any was judged) it starts at the parser instead, shown the configuration it had. The flow's own rules take it on from there. A learned stylesheet is now carried into the next round, a relearning or an improvement, and shown to the transform's first question, as a mapping already was; one compiled from a mapping carries its mapping, one edited by hand carries only itself, and one that writes marked Unknowns (the exhaustion step's) is not carried. A resumed session replays its rounds from the same places. Tests: `TestLearning`, `TestConversation`, scenario 69 (`TestScenario69AResumedSessionCarriesOnFromItsLastRound`); scenario 57's second round, in both the learning-flow module and `stroom-app`'s pipeline version, is now asked only for the transform.
  - *A parser error on the held stream reopens the parser* (`Judging.heldInputShortfall`). In LF18M a firewall log's Data Splitter logged an error for two of its thirty lines, both beyond the sample; coverage was 93%, which the gate allowed, so the session was promoted and both records were dropped. Any error the parser logs on the held stream now sends the session back to the parser, as one on the sample already did. Test: scenario 70 (`TestScenario70AParserErrorOnTheHeldStreamReopensTheParser`); scenarios 57, 59 and 62 changed to suit. **It does not cover LF18M's case, as LF18N showed:** it applies only to the full pass over a held stream after a promotion, where the stream is larger than the 64 KiB held in memory. NETFILTER's stream is 9 KB, so it is wholly in memory and is judged in `Learning.overStream` before it is drafted, where 2 lines of 30 failed is 93% coverage and passes; and under review a draft never gets the full pass. LF18M ran under review too.
  - *`remaining` lists what the kind's event does not write* (`MappingCompiler`). It listed the fields that no value read, so a field read by a value that no slot of that kind's event used was lost: in LF18M a process's title and a logon's audit user. A field now counts as read only where a slot of the event, its time or its kind's test reads it, directly or through the values and tables they refer to, so a shared `remaining` slot is declared in each kind. A plain XML leaf named by a `Name`, `name` or `key` attribute, as Windows writes `<Data Name="IpPort">`, is listed and matched under that name (`EventData.IpPort`), and a path with any other predicate (`Data[1]`) is not taken as reading the field. Tests in `TestMappingCompiler`; the guide's `remaining` section is updated.
  - *A document the processing user creates gets its folder's permissions* (`ExplorerNodeServiceImpl`, marked as a local workaround to drop in favour of upstream on merge). The processing user has no user account, so asking for its user threw inside `createNode`, which caught and logged it before the folder's permissions were copied: a document Learning Flow's worker learned had no owner and no permissions. The owner is now skipped for the processing user and the rest are added. Test: `TestExplorerNodeServiceImpl`.

  Changelog entries are written for all five. The whole learning-flow suite passes (1,081 tests, 8 skipped), as do `TestExplorerNodeServiceImpl` and `stroom-app`'s learning-flow tests (the pipeline version of scenario 57 failed until its script was updated); checkstyle passes with no warnings in either module. The demo pack at the repository root (`smart-pipelines-demo-v1.0.zip`, untracked) carries version 24.

- **`LF18N`** (8 December 2026; built-ins version 24, the uncommitted fixes above; folder *System / Smart Pipelines MCP N*; filters 335–360; set-up, feeds and ids in the session scratchpad's `lf18n/LF18N.json`): LF18F's thirteen samples, under review. All 26 sessions drafted, none parked; the user approved the 13 Mapping drafts, which served. Against LF18M:

  | Language | Drafted | Parked | Tokens | Transform tries | Refused | Passed first try |
  |---|---|---|---|---|---|---|
  | Mapping | 13 → 13 | 0 → 0 | 1,160k → 940k | 29 → 29 | 9 → 9 | 9 → 8 |
  | XSLT | 13 → 13 | 0 → 0 | 1,573k → 904k | 30 → 25 | 0 → 0 | 6 → 9 |

  - *Separator records*: held. AUDITD_AUSEARCH's Mapping served 27 events for 27 `----` blocks.
  - *Later rounds at the transform*: held; no later round asked for the chain or parser again (XSLT AUDITD_AUSEARCH: chain, parser, transform short, then three transform tries). Most of the XSLT saving is here (NETFILTER 504k → 246k, APACHE_ACCESS 301k → 101k).
  - *Folder permissions*: held. All 68 learned LF18N documents have permissions; none of LF18M's 68 have.
  - *Served*: twelve of the thirteen Mapping streams with no error. **NETFILTER's lost lines 25 and 30 again** (`FRAG:185`, `(07070400000000)` unmatched by the parser's nested group): 28 events from 30 lines, and the learner's rolling score is 1.0 over 30 records. See the note under the parser-error fix above.
  - The deferred worker runs one batch at a time, so the eleven sessions it took queued for eight minutes behind the slow XSLT AUDITD_AUSEARCH session.

  The quality of the 26 transformations was reviewed by Fable: [2026-12-08-learning-flow-transformation-quality.md](2026-12-08-learning-flow-transformation-quality.md).

  **Drift, 8 December.** `netfilter-drift-1-iso-timestamps.log` to LF18N's NETFILTER feed: the approved Mapping pipeline's parser read nothing, so the stream was deferred, the learner marked to relearn ("The parser read no records from this stream: the translation no longer reads this feed") and a relearning session opened (attempt 1393), as [learning-flow-parser-drift-not-detected.md](learning-flow-parser-drift-not-detected.md) asked. The XSLT pipeline, whose first draft was not yet reviewed, deferred it behind the draft. Drifts 2 and 3 were uploaded after it; a GATEWAY_AUDIT feed was set up with `gateway-audit.xml` as the baseline for the gateway drift files.

  **The relearnings failed.** None of the NETFILTER relearnings was drafted. Attempt 1393 and its two retries (1411, 1428) on stream 2938, and attempt 1430 on drift 3's stream 2941, all ended ABANDONED, at about 1.08 million tokens in all. Every candidate passed on its sample but scored 0.0 on Completeness over the whole stream. Two prefixes, `FW6-FWD-ICMP` (line 26) and `FW-IN-VPN` (line 27), lay beyond the 8 KiB sample. A mapping does not guess unseen codes, so it wrote no event for them. Completeness scores a whole stream as pass or fail. A first learning already shows the model the stream's records the sample did not hold in another round. `relearnUnderClaim` had no rounds: it kept the incumbent with "Candidate failed the gate Completeness". In the worker that ended the attempt, and the stream reopened a session on its next retry. That happened three times, the limit `Stage.MOST_SESSIONS_PER_STREAM` sets. So the loop was bounded, but it was costly. Drift 3's stream 2941 was also served (29 events) as well as deferred, which may duplicate events; this is not yet looked into. Filter 352 (NETFILTER, Mapping) was disabled to stop the retries until the fix is on the instance. Gateway Mapping session 1395 compiled to 0.0 over the whole stream; it looks like the same family but is unconfirmed.

  **Fixed (uncommitted):** `Learning.relearnUnderClaim` now runs rounds as a first learning does, up to `MOST_ROUNDS`, and `Learning.shortfallOf` finds what each round falls short on:
  - *Over the whole stream:* the records the candidate fails. Each is judged on its own against a new `Judging.shortfallBar`. That bar is the record bar plus Completeness where it is a gate, so a record that becomes neither an event nor a declared skip is now held. Before, the record bar did not judge Completeness, so such a record could not be shown. A first learning's rounds use the same bar.
  - *On the regression corpus:* where the candidate clears the stream but falls short on records the translation it replaces was accepted on, those records are shown instead. **Decision (the user, 8 December): require both formats.** Under format drift the candidate must still translate every old-format corpus record, because the feed may send both. The question says so.
  - The records the rounds were shown go into the regression corpus with the draft.
  - Where the walk cannot finish, a worker session parks for a person instead of being abandoned. Its stream waits, so no further sessions are opened for it.

  Tests: scenario 71 (`TestScenario71ARelearningLearnsForWhatItFellShortOn`) covers records beyond the sample, old-format corpus records, and a relearning that parks when its budget runs out. In `TestScenariosIncumbent`, the two scenario-8 cases now see the second round asked, then park when the budget runs out; before, the incumbent was kept at once. All 1073 learning-flow tests that run pass offline (the live ones are skipped), and checkstyle is clean. Changelog entry added. The stroom-app tests were not run, because Gradle cannot run while the instance is up. To retest: rebuild and restart the instance, re-enable filter 352, and reprocess the NETFILTER drift streams. Then upload the gateway drift files once the gateway drafts are reviewed.

  **Retest, 8 December (fix on the instance).** Filter 352 was re-enabled. Streams 2938 and 2941 had used up their tries (five deferral attempts each), so a fresh copy of drift 1 was uploaded as stream 2948. It was deferred ("the parser read no records") and relearning session 1730 opened. That session drafted at 1.0 (AWAITING_REVIEW) in about 2.5 minutes and 378k tokens, against about 1.08M for the four abandoned sessions before. It took 9 turns, and turns 6–9 were later rounds on the transform. The final mapping names `FW6-FWD-ICMP` and `FW-IN-VPN`, and it has a kind for each timestamp format (`syslog-uptime` and `iso-time`).
  **Gap found: "require both formats" holds for the transform but not for the parser.** The new parser's patterns begin `^(\S+) (\S+) kernel:`, which an old-format line (`Oct 19 09:00:03 fw01 kernel: [1393970.694408] …`) cannot match. The regression check in `relearnUnderClaim` (and `shortfallOf`) reruns only the transforms, on old records as the *old* parser cut them, so the old raw lines never meet the new parser. If the feed still sends the old format, the draft would read none of it, and the drift would be detected the other way round. The corpus already keeps each record's raw text (`Accepted.text`), and `Corpus.stream` rebuilds a stream from it for an improvement session. So the fix is to run the candidate's whole chain over that rebuilt stream as well, and to reopen the parser in the next round, with the unread old lines, where it does not read them all.

  Next: hold `overStream`'s whole-stream judgement to the sample's no-error rule, so that a parser error on a stream held wholly in memory sends the round back to the parser with the lines it could not read; test it under review with a small stream. Commit; then the same feeds against a second schema ([the guidance design's test](learning-flow-target-schema-guidance-design.md)).

**Fixed (uncommitted when written):** the record element is the root's first child that may occur more than once (`ContentModels.repeatingChildrenOf`), and its first child only where none may. Tests in `TestTargetProfile` (event-logging 4's root layout, a repeating choice, no repeating child, no children) and `TestContentModels`. All 995 learning-flow tests and checkstyle pass. Rerun offline against the instance's real v4.1.0 schema, the recorded FIXED_WIDTH answers of turns 3 and 7 now compile and the rest are refused for real faults. Changelog entry added.

**How the LF18C sessions were read, for next time.** The turns are in the database (`learning_flow_attempt` by `doc_uuid` and `feed_name`, `learning_flow_turn` by `fk_attempt_id`). A turn's `question` is only a one-line summary, and the rendered prompt with its feedback is not stored, so to see why a mapping was refused, put the recorded answer back through `MappingCandidate.of` offline: plain `java` with the module jars under `*/build/libs` and the dependency jars from the Gradle cache (pin Saxon-HE to 9.9.1-8; the newest in the cache breaks), against the target XSD read from `doc_data` (`ext = 'xsd'`). That runs no Gradle, so it is safe while the instance is up.

**Next:**

1. Commit the fix (awaiting the user's go-ahead), rebuild and restart the instance.
2. Run `LF18D` the same way, check in the turns that the Mapping sessions promote a mapping (the served stylesheet holds an `lfm:mapping` element), and wait for the streams to be served; earlier runs had served nothing a few minutes after promotion.
3. Report by language, as listed under [1.8 Measure](#18-measure-m).
4. To consider: in a Mapping session the exhaustion step's XSLT is promoted like a translation, which hid this failure behind 16 successful promotions. It should at least be reported as the exhaustion step's work.
5. Prompt tidy-ups, after the measurement so that one run uses one prompt: for a mapping, say that Stroom writes the root and the mapping describes the record element; drop the "write every datetime as ISO 8601" sentence, which a mapping cannot act on; rename the example's `event` value to `code`. Still open from before: the compiler writes a root's required attributes only for event-logging.

#### More harnesses (2 December 2026)

*After relearning on the unexpected and times in the compiler ([the follow-on plan](learning-flow-mapping-time-and-relearning-plan.md)). `claude-sonnet-5-5`.*

**Held-out values** (`TestHeldOutValues`, `HeldOut`): six splits of the reference feeds each hold back one code (`DENIED`, `LOGOFF`, `DELETE`, event ID 4634, `logout`, `failure`); a translation is learned from the rest and graded on the held-back records against their reference events. 3 attempts per split per arm.

| Question | Arm | Declared | Silent, right | Silent, wrong |
|---|---|---|---|---|
| Production (sentence and example) | XSLT | 90 | 0 | 0 |
| Production (sentence and example) | Mapping | 85 | 0 | 0 |
| Neither sentence nor example | XSLT | 29 | **49** | 0 |
| Neither sentence nor example | Mapping | 79 | 0 | **6** |

- With the production question, both languages declare every held-back record. The difference is what a declaration does: XSLT's is a quiet skip; the mapping's holds the stream and relearns.
- Without the prompt, XSLT guesses on half the splits (`DENIED` and `LOGOFF` on fixed-width, `failure` on JSON), and every guess happened to be right: the codes are easy to guess. The guessing is the behaviour; a less guessable code would have made the same guesses wrong.
- **The mapping's six wrong events are a gap in the language, not a guess.** The sample only said `success`, so the model never made `outcome` a table: it copied it into a description, and wrote no `Success`. A held-back failure then became a logon with no outcome. A copied value is not a decision, so nothing marks it unexpected. Worth a check: a field whose every sample value is the same, copied as text, where the schema has a coded element (`Outcome/Success`) left empty. **Now checked** (`UndecidedOutcomes`, run by the validator after the sample checks, so it refuses): a field whose sample values are codes (a few short words, repeated), which no table or kind reads when changed by experiment, while the event leaves a yes-or-no element (`xs:boolean`, e.g. `Success`, which event-logging reads as true when absent) empty below a branch it writes, and either copies the field beside it (`Outcome/Description`) or writes it nowhere typed with the field named for the element or its parent. Over the held-out mappings it refuses exactly the three that wrote wrong events and none of the other 33; over the 195 mappings of the comparison runs it refuses none. (Building it, a `remaining` slot written at `EventDetail/Authenticate/Data` was taken for a regression and let through; the review showed the compiler joins remaining fields into one text, which `Data` cannot hold, so the refusal was right. It is restored, and now says to write remaining fields into a text element such as `EventDetail/Description`, since `"data"` names the record's elements, not the event's.)

**The whole loop, live** (`TestLiveScenarios` with `LEARNING_FLOW_LIVE_LANGUAGE`, rows 10–15): both languages promoted the same feeds (JSON document drafted in both). Mapping sessions asked as many or one more question and used 1–2.4 times the tokens through the whole flow. Row 15, the fixed-width feed learned without `DENIED`, then served a stream holding it:

- **XSLT:** served without relearning: 20 events and **10 records skipped quietly**.
- **Mapping:** the stream was held at the first `DENIED` record, one relearning session ran, and the new translation served all 30 records with the failures stated. The loop the plan describes works with a real model.

**A wider corpus:** the dev instance could not be reached (the MCP connection's credentials were refused), so Stroom's own demo samples were used instead (`stroom-core` sample inputs with their content-pack outputs). Most are one toy dataset in different encodings; two shapes are new and were added (`demo-csv-records`, date and time in separate fields; `demo-web-access`, JSON lines with an epoch beside the local time). Equalised, 5 attempts:

| Feed | XSLT valid | Mapping valid | Reference match | Median tokens (XSLT / mapping) |
|---|---|---|---|---|
| demo-web-access | 5/5 | 5/5 | 5/5 / 5/5 | 15,308 / 7,754 |
| demo-csv-records | 5/5 | 1/5 | 0/5 / 0/1 | 15,704 / 12,423 |

The demo-csv reference calls every line a logon, which nothing in the data says, so no translation matches it. The mapping's failures were two validator gaps, both now fixed: a path ending at an element that holds elements (`EventDetail/Process`), and a `Data` given a `Value` but no `Name`. The corpus also found that the validator ran a time's parts together (`01/01/201000:00:00`) where the stylesheet joins them with a space, and that narrowing times by the received time would refuse a backlog years old; both fixed.

**Against the go criteria of 0.6:**

| Criterion | Result |
|---|---|
| Valid within three candidates, at least as often as XSLT | **Parity, not met outright.** Equalised: 31/35 against 30/35 after the required-choice check, but only with that check, and nested-audit and records-jsonl are worse than XSLT (4/10 against 10/10). Told run: 33/35 against 31/35. No valid mapping skipped a record |
| Fewer semantic faults | **Met, narrowly.** Equalised: 0 of 18 measured mappings against 10 of 24 XSLT drafts. All 10 are one fault on three feeds, two of which share a reference file |
| No more tokens at the median | Met on all seven feeds |
| Invented constructs in under one candidate in five | Met: none in any run |

**Recommendation for M10: keep the mapping as an option, with XSLT the default, and decide at 1.8.** The equalised run shows fewer silent decisions and fewer tokens, which is what the mapping is for, but not reliably valid output on feeds with several kinds of record. Before 1.8, look at whether the validator's demand that every sample record has a kind should allow a declared `unmatched` skip for kinds the sample holds only once or twice, since that is where the remaining failures are. Kinds belong in phase 1 rather than phase 2 whatever the outcome. Separately, the sentence about unseen values, or an example that shows a skip, nearly removed the fault from XSLT too. It costs one sentence, so it is worth adding to the production question now, whatever the mapping's future.

## Ground rules

These come from `AGENTS.md` and the memory of earlier work on this branch.

- **No new dependencies.** Jackson (`libs.jackson.databind`) and Saxon are already on the module's classpath. There is no JSON Schema validator in the build, so validation is written in Java ([Validation](#validation)).
- **Layering.** Resource, then service, then DAO. The mapping code is pure, sitting under `stroom.learningflow.mapping`, and has no database access.
- **Java style.**
  - Every new non-private method gets complete `///` Javadoc.
  - Use `final` everywhere it can go, and explicit types, not `var`.
  - Inner records and enums go at the bottom of the class.
  - Use `NullSafe` and `LogUtil` from `stroom-util`, and `LambdaLogger` for logging.
  - Every new file gets the Crown Copyright header for 2026.
  - Use British English.
- **Tests.**
  - JUnit 5 with AssertJ only, and Mockito only.
  - Test class names are prefixed `Test`.
  - Edge cases and invalid input are covered for every feature.
  - Nothing relies on timing (see `concurrency-tests-must-not-rely-on-timing`).
- **GWT.** Read `stroom-gwt/UI-GUIDE.md` first. Every screen is a component plus a controller, uses Stroom's widgets, and wires its handlers in Java. Each screen gets workbench stories (default, read-only, dialog OK and Cancel) run with the leak check.
- **Changelog.** Use `./log_change.sh Feature 0 "…"`: the team uses its own numbers, not GitHub issue numbers.
- **Commits.** Commit only when asked. Messages are one imperative line with no AI attribution.

## Where it fits

The transform is configured in `Conversation.configure` (`learning/Conversation.java`, around line 773).
For each candidate it asks the configuration question, extracts the reply with `ConfigurationReply.configuration`, runs the candidate through the `StepRunner`, and judges it with the scorecard.
The mapping slots in between extracting the reply and running it:

```mermaid
flowchart LR
    ask["Ask the configuration question<br/><small>QuestionText, Templates:<br/>CONFIGURATION_MAPPING</small>"] --> reply["Extract the reply<br/><small>ConfigurationReply:<br/>fenced JSON or bare {</small>"]
    reply --> read["Read and validate<br/><small>MappingReader, MappingExpressions,<br/>MappingValidator</small>"]
    read -- "problems" --> refuse["Judged.refused<br/><small>every problem listed as feedback</small>"]
    read -- "valid" --> compile["Compile<br/><small>MappingCompiler, EventLoggingProfile<br/>mapping embedded in the XSLT</small>"]
    compile --> run["Run and judge as today<br/><small>StepRunner, Scorecard<br/>+ the marker and unseen-value checks</small>"]
    run --> write["Draft and promote as today<br/><small>FragmentWriter, Promotion</small>"]
```

Three design choices keep the change small.

1. **Compile inside `Conversation`, not in a new `StepRunner`.**
   Once the mapping is compiled, `LearnedStep.configuration()` holds XSLT. So `PermittedScorer`, `LiteralsScorer`, `TemplateTies`, `PipelineStepRunner` and `FragmentWriter` need no changes.
2. **Embed the mapping in the compiled XSLT.**
   It goes in as a top-level element in a foreign namespace, `<lfm:mapping xmlns:lfm="learningflow:mapping">{json}</lfm:mapping>`, which XSLT processors ignore.
   This means no Flyway migration and no new column, and the mapping travels with the XSLT document through drafts, snapshots, the corpus and import/export.
   `EmbeddedMapping` reads it back for the scorers and the review view.
3. **One setting per Learning Flow document, defaulting to XSLT.**
   This lets the same streams be learned by two documents side by side, one writing XSLT and one writing mappings. That comparison is how phase 1 is judged.

### The language, in brief

The design note's [section 4](learning-flow-mapping-language.html#language) and [worked examples](learning-flow-mapping-language.html#examples) are the reference. In short:

```json
{
  "input": "records:2",
  "record": "record",
  "noValue": ["", "-"],
  "values":  { "action": "upper-case(normalize-space(data[@name='action']/@value))" },
  "tables":  { "authAction": { "from": "$action",
                               "rows": { "LOGON": "Logon", "LOGOFF": "Logoff" },
                               "otherwise": { "skip": "an action the sample did not hold" } } },
  "kinds":   [ { "when": "self::heartbeat", "skip": "health metric, not an action" } ],
  "event":   { "EventDetail/Authenticate/Action": "$authAction" },
  "unmatched": { "skip": "a record kind the sample did not hold" }
}
```

| Part | Written as | Checked by |
|---|---|---|
| `values`, and every expression in `event` | XPath. A value named `x` becomes `$x` | `MappingExpressions`: allow-listed functions, permitted axes, no decisions |
| `tables` | Structure: `from`, `rows`, an optional `match` (`equals` or `contains`), a required `otherwise` | `MappingValidator` |
| `kinds`, `unmatched` | Structure, with an XPath `when` test, or `matches` naming a pattern | `MappingValidator`; `MappingExpressions` for `when` |
| `event` keys | event-logging paths, with `{$table}` for an element chosen by a table, and `(IPAddress\|HostName)` for an address slot | `EventLoggingProfile` |
| `patterns` (tier 2), `each` (tier 3), `noValue`, `remaining` | Structure | `MappingValidator` |

### New package: `stroom.learningflow.mapping`

| Class | Purpose |
|---|---|
| `Mapping` | The model as records: `Values`, `Table`, `Kind`, `Slot`, `Pattern`, `Repeat`, `Fallback`. An expression is kept as its XPath text; the language has no expression model of its own |
| `MappingReader` | Parses JSON with Jackson set to `FAIL_ON_UNKNOWN_PROPERTIES`. Turns Jackson's errors into `MappingProblem`s that carry a JSON pointer |
| `MappingProblem` | One problem: where it is (a JSON pointer, such as `/tables/authAction`), what is wrong, and what to write instead. Its text is written for the model |
| `MappingExpressions` | Reads each XPath with Saxon's parser, as `transformation/XPathCalls` already does, and walks the expression tree. It refuses functions not on `HardCodedXsltAllowList`, the sibling, preceding and following axes, and **decisions**: `if`/`then`/`else`, `some`/`every`, and comparisons with a literal. Each refusal says where the decision belongs: a table, or a kind's `when` |
| `MappingValidator` | The structural checks. Every table has an `otherwise`. `$names` refer to values, tables or captures in scope. Captures are used only inside a kind that `matches` their pattern. Slots exist in the profile. Every path matches something in the sample |
| `TargetProfile` (interface), `EventLoggingProfile` | The slots of a target schema: element path, required or not, child order and type (text, boolean, time, address). The child order is read from the 4.1.0 XSD the module already loads (`TargetSchemas`, `ContentModels`) |
| `MappingCompiler` | Writes XSLT 2.0 from a validated mapping and a profile: the preamble (namespaces, `xsl:mode on-multiple-match="fail"`, `exclude-result-prefixes`), one template for `record` or one per kind, a variable for each value and table, a `choose` for the skips, and the event in schema order. The XPath is copied into the stylesheet unchanged |
| `EmbeddedMapping` | Puts the mapping into the compiled XSLT and reads it back, and says whether a stylesheet is still what its mapping compiles to (that is, not edited by hand) |
| `MappingDiff` | Compares two mappings row by row, for the review view and the run reports |

Two classes go in `scoring` because they serve both languages:

| Class | Purpose |
|---|---|
| `MarkerScorer` | The behavioural unseen-value test, which needs no mapping. For each input field of a sample record, set the value to a marker (`UNSEEN_7F3A`), run the candidate, and flag any valid event that doesn't carry the marker anywhere. It works on any XSLT, learned or compiled |
| `UnseenValuesScorer` | The declared test, for mappings only. For each table, set its input to the marker and expect exactly the declared `otherwise`: a `DeclaredSkips` marker naming the table, or the stated value in the slot |

### Validation

The build has no JSON Schema validator, and the rules that matter most are semantic anyway, so validation is Java, done in four passes:

1. **Shape.** Jackson's strict reading catches unknown properties, wrong types and missing required fields.
2. **Expressions** (`MappingExpressions`). Every XPath must parse, and may use only allow-listed functions and permitted axes, with no decisions.
3. **Structure** (`MappingValidator`). References resolve, every table and the mapping as a whole have an `otherwise`, slots exist, and required slots are filled by the mapping or by the compiler's defaults.
4. **Sample.** Every path selects at least one node in at least one record of the walk's sample. A path that matches nothing is a typo or a guess. The demo bugs in the design note (`lorum`, `number[@key='traceState']`) are both of this kind.

Every problem is returned at once, not just the first, so that the model can fix all of them in one candidate.

A hand-written JSON Schema (`src/main/resources/stroom/learningflow/mapping/mapping-schema.json`) is used only to show the model the shape of the language in the prompt.
`TestMappingSchema` keeps it in step with the records: every example mapping in the test resources must both validate against the schema and read without error.

## Phase 0: the language offline, and the comparison

No change to learning. Everything is tested through unit tests, the scenario fixtures and the model client, offline.

### 0.1 The marker test on today's XSLT (S)

Do this first, because it helps whatever the comparison decides.

- Write `MarkerScorer` and add `Check.MARKERS` ("Values the sample did not hold don't become confident events") to the shared `Check` enum, with its words in `PlainWords` and its presets. It is advice under every preset until it has been measured.
- A record whose output is still a valid event that doesn't carry the marker is reported with the field and the event it became. Example: "`action` = UNSEEN_7F3A became a successful Logon".
- **Tests (`TestMarkerScorer`):**
  - fixed-width's run-6 draft (`otherwise → Logon`) is flagged;
  - a draft that skips unknown actions passes;
  - a draft that copies the value into `TypeId` passes, because the marker appears in the output;
  - records-jsonl's and netfilter's run-6 drafts are flagged.

### 0.2 The reader and the expressions (M)

- Write `Mapping`, `MappingReader` and `MappingProblem` for the tier 1 parts: values, tables (one input column), `event`, constants as XPath literals, `stroom:format-date`, `stroom:meta` and `remaining`.
- Write `MappingExpressions` on Saxon's parser, building on `XPathCalls`.
- **Tests:**
  - `TestMappingReader`: each part reads correctly. Unknown properties, wrong types, a missing `otherwise`, an empty table, duplicate names and malformed JSON each produce a problem with the right pointer.
  - `TestMappingExpressions`: allowed and refused functions; refused axes; refused decisions (`if`, `some`, `every`, `$action = 'LOGON'`), each with its suggestion; and an XSLT element written where an expression belongs (`<xsl:value-of …>`), refused with a pointer.

### 0.3 The event-logging profile (M)

- Write `TargetProfile` and `EventLoggingProfile`, covering EventTime, EventSource (System, Generator, Device, Client, User), EventDetail (TypeId, Description) and the detail elements tier 1 needs: Authenticate, View, Delete and Update, with File or Object and Outcome.
- **Tests (`TestEventLoggingProfile`):** paths resolve, the child order matches the XSD, required slots are reported, and an unknown path is refused with the nearest real paths.

### 0.4 The validator and the compiler (M)

- Write `MappingValidator`, `MappingCompiler` and `EmbeddedMapping` for tier 1.
- **Tests:**
  - `TestMappingValidator`: each rule, given a sample.
  - `TestMappingCompiler`:
    - the compiled XSLT compiles in Saxon;
    - `HardCodedXsltAllowList` and `LearnedStylesheetCheck` accept it;
    - `TemplateTies` finds no ties;
    - `LiteralsScorer` finds no header values (they compile to `stroom:meta`);
    - a table's `otherwise: skip` produces the `DeclaredSkips` marker.
  - `TestEmbeddedMapping`: the mapping round-trips through the XSLT; a hand edit is detected.

### 0.5 Hand-written mappings against the reference events (S)

- Write mappings for the scenario feeds that have reference events: fixed-width, csv-multiline, csv-logon, records-json, records-jsonl and windows-security (`*.events.xml` in `src/testFixtures/resources/stroom/learningflow/scenario/`).
- Write syslog's, netfilter's and gateway-audit's mappings too, as documents only, to check the tier 2 and 3 syntax on paper.
- **Test (`TestMappingsAgainstReferenceEvents`):** each mapping compiles, runs through the stand-in `XsltStep` over the fixture's parsed records, matches the reference events, passes `MarkerScorer`, and skips the unseen-value records that the review's toolkit used.

### 0.6 The comparison with XSLT (M)

This is the go or no-go for the whole approach.

- **Prompt material:**
  - a schema summary;
  - the profile's slot list;
  - two worked mappings (fixed-width and windows-security);
  - the most common problems, with their fixes.
- **Arms.** Two arms, identical apart from the language:
  - the current XSLT configuration question;
  - the mapping question.
  - Both use `claude-sonnet-5-5` through the same `Advisor` path `TestLiveScenarios` uses, with three candidates and the same sample.
- **Feeds.** The eight simple feeds, five attempts per feed per arm.
- **Measures, per arm:**

  | Measure | How |
  |---|---|
  | Valid within three candidates | For XSLT, compiles and passes the schema. For a mapping, validates, compiles and passes the schema |
  | Semantic faults | `MarkerScorer` on the final candidate; for mappings, also `UnseenValuesScorer` |
  | Reference match | Against `*.events.xml`, where a feed has them |
  | Tokens and turns | From the transcript |
  | Invented constructs | Mapping arm only: the share of problems of the kinds "unknown property", "refused function", "decision in an expression" and "XSLT in an expression" |

- **Go** if the mapping arm:
  - is valid within three candidates on at least as many attempts as the XSLT arm;
  - has fewer semantic faults;
  - uses no more tokens at the median;
  - has invented constructs in under one candidate in five after the first.
- **Plan B** if the mapping arm loses on validity or tokens and doesn't make up for it on semantic faults.
- **Change and retry once** if it is close: adjust the language or the prompt for the problems that occur most often, then run again before deciding.
- Record the results in this document and in `learning-flow-translation-review.md`.

## Phase 1: learning with mappings, tier 1

### 1.1 The document setting (M, shared and client)

- Add a `TransformLanguage` enum (`XSLT`, `MAPPING`) to `stroom.learningflow.shared`, and a `transformLanguage` field on `LearningFlowDoc`. A missing value reads as `XSLT`, so existing documents are unchanged.
- In the Setup tab, add a choice under the approach section ("The model writes: a stylesheet · a mapping that Stroom compiles"). Update `LearningFlowEditorStories`.
- Update `TestDemoContentPack`'s fixtures if the pack's documents carry the new field.

### 1.2 The question and the reply (M)

- Add `Template.CONFIGURATION_MAPPING` and `Template.MAPPING_RULES`, built from phase 0.6's prompt material, and bump `Templates.VERSION` so that recorded prompts stay readable.
  - The question shows the schema summary, the profile's slots, the worked examples, one record of each kind, and any targets the flow has settled.
- Change `ConfigurationReply.configuration`: in mapping mode it accepts one fenced block of any language tag, or a bare reply starting with `{`.
- In `Conversation.configure`, when the document's language is `MAPPING` and the element is the transform:
  - read and validate the reply; on problems, return `Judged.refused` with each problem as a `StoredError`;
  - otherwise compile, and pass the XSLT on as the configuration.
- `walk.previous[index]` keeps the **mapping**, not the XSLT, so that feedback refers to what the model wrote.
- The parser question is unchanged.
- **Tests:**
  - `TestConfigurationReply`: JSON fenced and bare, and two blocks refused.
  - A new scenario, `TestScenario66LearnsWithAMapping`: a scripted advisor replies with mappings for fixed-width. The scenario covers a refused mapping (with a decision in an expression), then a valid one, then a draft whose XSLT holds the embedded mapping.

### 1.3 The target question in mapping mode (S)

- Where the flow asks for target events first ("Target first"), compare the compiled output with the targets as today.
- No code change is expected. A scenario test confirms it: `TestScenariosTarget` with a mapping.

### 1.4 Stream metadata for System and Environment (S)

- Confirm that `stroom:meta('System')` returns the feed's attributes on the real node path and in `StroomStandIns`.
- If it does, nothing changes. If not, this becomes decision M4 (add `feed-attribute`).

### 1.5 Paths must match the sample (S)

- Run the sample pass of validation against every record of the walk's sample (`walk.records`), not just the one shown to the model.
- **Test:** a path present only in a record that wasn't shown still passes, and a typo is refused with the path and the field names that do exist.

### 1.6 The declared unseen-value check (M)

- Add `Check.UNSEEN` ("Values the sample did not hold are handled as declared"): advice under *Relaxed*, a gate under *Standard* and *Strict*, subject to decision M5.
- Add `UnseenValuesScorer`, which reads the embedded mapping.
  - **For each table whose `from` reaches a single path through string functions:**
    - copy a sample record;
    - set the path's value to the marker;
    - run the compiled XSLT;
    - expect the declared `otherwise`.
  - **For the `unmatched` rule:** do the same with one record of a kind no `when` matches.
  - **Otherwise:** tables it can't reach, such as a pattern capture, are reported as "not tested", not passed.
- `MarkerScorer` from phase 0.1 still runs alongside, for fields no table reads.
- **Tests (`TestUnseenValuesScorer`):** a skip `otherwise` passes; a value `otherwise` passes when the value appears; a compiled XSLT edited by hand to do something else fails.

### 1.7 Run reports carry the mapping (S)

- `StopReports` and the Supervisor's turn view show the mapping the model wrote, with the compiled XSLT behind a second tab, as text for now.
- `SupervisorTurn` already carries the reply, so this should be words and layout only.

### 1.8 Measure (M)

- Follow the test protocol (`docs/learning-flow-test-protocol.md`) and the reset procedure on the development instance.
- Create two Learning Flow documents, identical apart from `transformLanguage`. Feed both the same eight simple streams. Run three times.
- Re-run every draft offline with the review's toolkit, against the sample and the unseen-value records.
- **Report, by language:**
  - valid false events from unseen values (target: none for mappings);
  - invalid events;
  - `MARKERS` and `UNSEEN` findings;
  - first-candidate schema failures;
  - tokens and turns per feed;
  - drafts given up or parked.
- Write the results into `learning-flow-translation-review.md` as a new run section.

**Decision point (M3).** Continue to phase 2 only if, in live runs, mappings remove the valid false events on the feeds they cover and cost no more than XSLT on average. If they help but cost more, decide whether the cost is worth it. If they don't help, keep `MARKERS` and consider plan B.

## Phase 2: tier 2 features

Several design-note features need no work here, because they are plain XPath: coalesce, ancestor context, key/value lookup, string functions, and stripping or scaling. The work is in the structure.

| # | Feature | Notes |
|---|---|---|
| 6 | Kinds and `unmatched` | Kinds are tried in order, each with an XPath `when`. One template per kind, with no ties by construction |
| 3b | Multi-column tables | `from` takes a list; rows match on a tuple; `*` stands for any value. Apache's status + method → event kind |
| — | `match: contains` | Netfilter's rule prefixes. Rows are tried in order |
| 10 | Patterns | `from`, `regex` and `captures`. Captures are in scope only inside a kind that `matches` the pattern, so an unmatched line can't produce values. This is syslog's fault |
| 12 | "No value" markers | Declared once per mapping. Every value is filtered by them, and a slot with no value is left out |
| 15 | Address slots | `(IPAddress\|HostName)` in a path. The compiler tests the value and writes the right element |
| 17 | All-present blocks | `{"when": "$ip and $port", …}` on a block, so that half-filled elements are not written (review item A3) |
| — | `{$table}` in a path | The element is chosen by a table, as in netfilter's `Network/{$verdict}` |

- The profile grows to Network (Permit or Deny with Source, Destination and Rule) and Process.
- `UnseenValuesScorer` learns to reach multi-column tables and pattern-guarded kinds.
- **Measure:** three runs over the six tier 2 feeds, both languages, as in 1.8.

## Phase 3: tier 3 features

| # | Feature | Notes |
|---|---|---|
| 9 | Repeats | `{"each": "files/file", …}`, compiled to `xsl:for-each`. The only loop the language has |
| 18 | Embedded JSON field | `stroom:json-to-xml($message)/…` is XPath already. The validator requires fixed paths after it, with no `//` |
| 19 | Hashing | `stroom:hash(…)` is XPath already. The validator requires the salt to be a literal, never a record value |
| 21 | Several fixed outputs per record | Needed only outside event-logging, so it is deferred to the later modes |

- The profile grows to Copy, Create (with Object lists) and Authorise.
- **Dependency:** gateway-audit can't be judged until the sample covers every record kind (review item B3). Without it, the mapping's `unmatched` rule turns the unseen form into an honest skip, which is an improvement but not a pass.

## Phase 4: the review view

### 4.1 The server view of a mapping (M)

- Add a `MappingView` DTO to `stroom.learningflow.shared`. It must be GWT-translatable, so it carries no Jackson types. It holds:
  - the tables with their rows and `otherwise`, fallbacks first;
  - the kinds and the `unmatched` rule;
  - the slots with their XPath;
  - the sample values per slot;
  - the fields never read;
  - the `MARKERS` and `UNSEEN` results;
  - whether the XSLT has been edited by hand.
- Add `SupervisorResource.mappingOf(binding)` and `SupervisorResource.compareMappings(binding, previous)`. They are implemented in `SupervisorService` through `EmbeddedMapping` and `MappingDiff`, which are service-level code with no new DAO.

### 4.2 The Mapping tab (L, client)

- Add a Mapping tab to the learned translation (`LearnedTranslation` and its controller), laid out as in the design note's mock-up:
  - the readiness strip;
  - Fallbacks;
  - Event;
  - Compared with last run.
- When the XSLT was edited by hand, the tab says so and shows the last mapping greyed out.
- **Stories:** mapping view default, read-only, a hand-edited stylesheet, a mapping with unmatched kinds, and the comparison with a changed `otherwise`.

### 4.3 Editing rows (L)

- "Add row…" and "Change otherwise…" on a table open a dialog. The edited mapping is validated, compiled and judged like a candidate, and if it passes it becomes a new draft through the normal promotion path.
- Edits are recorded as guidance (`Guidance`) too, so a later relearn keeps them.
- **Stories:** the dialog's OK and Cancel, a refused edit, and an edit that becomes a draft.

## Plan B: a constrained XSLT profile

Only if phase 0.6 says no-go. The model keeps writing XSLT, but in a required shape that can be checked statically and lifted into the same `MappingView`:

| Task | What |
|---|---|
| B.1 The profile (M) | A rule set for `StylesheetScan`:<ul><li>one `match="record"` template, or one per kind with a final unmatched template;</li><li>values as top-level `xsl:variable`s in the template;</li><li>every decision as an `xsl:choose` on a single variable, with an `xsl:otherwise`, whose branches each produce a literal or a `DeclaredSkips` marker;</li><li>no `if` expressions;</li><li>event elements as literal result elements whose content is a `value-of` a variable.</li></ul>Refusals are written for the model, as `MappingProblem`s are |
| B.2 Lifting (M) | `StylesheetLifter` reads a conforming stylesheet into a `Mapping`: the variables become values, each `choose` becomes a table, and the elements become slots. `UnseenValuesScorer`, `MappingDiff` and phase 4 then work unchanged |
| B.3 The question (S) | The configuration question states the profile, with fixed-width and windows-security as worked examples in it |
| B.4 Measure (M) | As 1.8, comparing the profile with unconstrained XSLT |

Plan B is harder to make watertight than compiling from a mapping, because XSLT offers many ways round any rule. It is the fallback, not the first choice.

## Later: other modes

These are not planned in detail. They reuse the same values and structure with other target profiles, as described in the design note's section 10:

- **Build:** reference-data loaders, Plan B state, statistics and index fields. Index and statistics are the easiest, because they are nearly field lists already.
- **Copy and modify:** `records:2` normalisers and decoration.
- **Filter:** keep the record when a condition holds.

They become worth planning once phase 1 has shown that mappings are easier to review than XSLT.

## Decisions needed

| # | Question | Recommendation | Needed by |
|---|---|---|---|
| M1 | Does the model reply with JSON in a fenced block, or use the model's structured-output mode? | A fenced block. Self-hosted models may lack structured output, and `Advisor` has no such option today | Phase 0.6 |
| M2 | Where is the mapping stored: embedded in the XSLT, or in a new column? | Embedded. No migration, and it travels with the document everywhere the XSLT goes | Phase 0.4 |
| M3 | After phase 1, continue, keep mappings as an option, or stop? | Decide on the 1.8 measurements | End of phase 1 |
| M4 | If `stroom:meta` doesn't return feed attributes, add `feed-attribute` to the allow-list? | Settled: `stroom:meta` already returns them; no change | Phase 1.4 |
| M5 | Is `UNSEEN` a gate under *Standard*? | Yes. A fallback that doesn't do what its mapping says is wrong by definition | Phase 1.6 |
| M6 | Must every path match the sample, or is that advice? | Must match: refuse, with feedback. It is also the reason the gateway-audit fix depends on sampling | Phase 0.4 |
| M7 | Is a missing `otherwise` an error, or does it default to skip? | An error. The model must state every fallback; the review view then shows the choice | Phase 0.2 |
| M8 | Should the default language become `MAPPING` for new documents? | Not before phase 2's measurements | End of phase 2 |
| M9 | When does `MARKERS` become a gate? | Once phase 0.6 and one live run show it has no false alarms on drafts rated Good | After phase 1.8 |
| M10 | Mapping or plan B? | Decide on phase 0.6's comparison, by the criteria there | End of phase 0 |

## Risks

| Risk | Effect | Mitigation |
|---|---|---|
| The model writes the language less reliably than XSLT | More candidates, more tokens | Expressions are XPath and slots are event-logging paths, so little is new. Phase 0.6 measures it against an XSLT control before any integration, and plan B is ready |
| The model hides decisions in XPath | The fallback lottery returns | `MappingExpressions` refuses `if`, quantified expressions and comparisons with literals, and says to use a table |
| The language can't express something a real feed needs | Learning parks | Most features are plain XPath, so gaps are in the structure. Refusals are counted per feed as the backlog of what to add |
| Hand edits to the XSLT leave the mapping stale | The review view misleads | `EmbeddedMapping` detects it, and the view says so (4.2) |
| Two languages double the testing | Slower change | One setting, and scenario tests parameterised by language where the behaviour should match |
| Run-to-run variation hides the effect | Wrong conclusions | Five attempts per feed per arm offline, then three live runs per phase, with both languages over the same streams |
| The parser and sampling faults remain | Some feeds still Poor | Out of scope here. They are tracked as review item B3 and the parser tasks, and the plan says which measurements depend on them |

## Definition of done for each phase

- `./gradlew compileJava compileTestJava` and `./gradlew checkstyleMain checkstyleTest` pass. For phases 1 and 4, `./gradlew gwtCompile` passes too.
- The module's tests pass, including the new scenario tests. Database tests run against `stroom-all-dbs:3306`.
- Workbench stories exist for every new or changed screen, and pass the leak check.
- There is a changelog entry made with `./log_change.sh Feature 0 "…"`.
- The measurements are recorded in `learning-flow-translation-review.md` and summarised here.
- Before a human raises a pull request: `./gradlew clean build shadowJar buildDistribution` and `./buildDockerImages.sh`.
