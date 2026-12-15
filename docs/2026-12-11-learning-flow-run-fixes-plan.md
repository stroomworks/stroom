# Learning Flow: what runs LF12-10-A and LF12-10-B asked for (5.2 to 5.6, 5.8, 5.9)

*Written 11 December 2026 · branch `ai_translations_server_mapping_language`*

Section 5 of [2026-12-10-B-learning-report.md](2026-12-10-B-learning-report.md) lists what the two runs asked for.
The user asked for 5.2, 5.3, 5.4 to 5.6, 5.8 and 5.9, in that order. 5.1 (times) and 5.7 (yield, the chain for
JSON, system name and environment, joined audit lines) are not part of this. Each part below says what the
report asks, what is built, and any decision taken on the way.

## 5.2 Keep a passing translation, and stop repeating rounds

**What happened.** A first learning (`Learning.learnAndBind`) and a relearning (`relearnUnderClaim`) run in
rounds. When a candidate passes on the sample but falls short over the whole stream, the next round is shown the
records it fell short on. When that round runs out of time, the session parks with nothing, though the earlier
candidate passed. NETFILTER under Strict did this five times over 46 turns: each round's candidate came from the
exhaustion step, `Carried.of` refuses to carry a stylesheet that writes marked Unknowns, so each round started
again from nothing, failed at the transform step, went to the exhaustion step, passed, and fell short over the
stream on the same four records.

**Built.**

1. **The best candidate is kept** across the rounds of a session (`Rounds`, new). Best means, in order: clears
   every gate over the stream; then fewer of the review's blocking objections; then fewer records written as
   marked Unknowns (the gaps check's score, 5.6); then fewer records that fell short; then the higher score; then
   the later.
2. **A session never parks while it holds a candidate that passed on the sample.** When a later round stops
   without a candidate (out of time or tokens, its candidates spent, or the flow's rule), or the rounds run out,
   the best candidate is drafted, and waits for a person whatever the promotion mode, with a reason that says the
   session stopped before it learned every record, why, and what the candidate still falls short on. Where it has
   not been reviewed and the review is on, it is reviewed first, so that the person reads the review beside it.
   *Decision:* that last review is asked even where the session's **time** is spent, since one more turn is
   cheap beside a person reading an unreviewed draft, but not where its **tokens** are spent, which is a promise
   about cost. *Changed after review:* it is not asked at all where the round stopped because time or tokens ran
   out. A resumed session is given its time again, so its replay would carry on that round, and would meet the
   review's recorded turn where it asks the round's next question.
   *Changed after review:* this is for a **first learning**. A **relearning** whose best candidate does not clear
   the stream does not draft it, since a draft goes into the corpus later translations are held to: the worker
   parks the session with the stopped round's own reason and report and the rounds' reasons added, and outside
   the worker the serving translation is kept ("No candidate: …"). Where its best does clear, it is drafted with
   the reason, as here.
3. **A round that repeats the one before stops.** Where a round's candidate falls short over the stream on the
   same gates and the same records as the previous round's, another round would see the same evidence, so the
   session stops and drafts the best candidate (as 2).
4. **A round after an exhaustion candidate starts at the exhaustion step**, shown that candidate, rather than at
   the transform step, which must refuse the Unknowns the candidate writes (`Conversation.admitFirst`). This holds
   for a revision round too, which otherwise never goes to the exhaustion step (5.3). It is told the records it fell short
   on and keeps every match that already translates. (The replay reaches the same decision, because it follows
   from the round before, so the skip is not tied to the replay as a person's *Finish with Unknowns* is.)
5. **What sent each candidate round again is recorded**: each later round's reason (the gates it failed over the
   stream, its score and how many records) is kept by the session, and is listed in the stop report of a parked
   session and in the reason of a draft that waits because of it. The candidate's verdicts are kept with a park,
   so a parked session has findings too.

## 5.3 A revision is an edit; the reviewer sees its earlier objections

**Built.**

1. **A revision round after a failed review asks for the smallest change.** Its opening already carries the
   reviewed translation (as the previous answer) and the blocking objections; it now also shows, for each record a
   blocking objection names, the record and what the translation made of it, and asks for the smallest change that
   answers the objections, keeping every other match as it is.
2. **A revision round does not go to the exhaustion step.** Where its candidates are spent, the round stops, and
   the best candidate is kept (5.2): the one the review objected to, with its objections, waiting for a person.
3. **The best candidate, not the latest**, is what a session that runs out of review rounds drafts (5.2's choice).
4. **A repeated review is shown what it said before**: the blocking objections of the earlier review, and is
   asked, for each, whether the new candidate answers it in substance and how. (Template version 27.)
5. **Under Standard, one revision after a blocking objection.** Where the review is advice and its verdict is a
   fail with a blocking objection, the session runs one revision round and reviews the new candidate; the best of
   the two is drafted, and the review stays advice: it never holds the draft back. *Decision:* a fixed one, not a
   document setting, since only the presets were measured.

## 5.4 Define and widen what may block

**Built** (review prompt, template version 27). An objection may block where an event says something false, or
loses what the record says, which is defined as a list: who did it, what they did, to what, from where, when, and
with what outcome. It may also block on one thing written as several events, an event for something that did not
happen, and a record that states a failure written without `Success` false. Style, naming and a value with no
place of its own that is kept in `Data` never block.

## 5.5 Keep objections about the whole translation

**Built.** An objection may name record 0, meaning the translation as a whole, and may list the records it
applies to (`"records": [6, 7, 8]`); both are kept, and the approver reads "Whole translation (records 6, 7, 8)".
Records in the list that were not shown are left out of the list, not the objection. The prompt asks for one
objection per fault, with the records it applies to, rather than one per record.

## 5.6 Mechanical checks for what the review misses

**Built** as one new check, `GAPS`, *Nothing left out or left empty* (`GapsScorer`), advice in every preset. It
scores only one thing, and says the rest as warnings, which never lower its score:

| What | How |
|---|---|
| Records written as marked Unknowns | **Scored**: one less their share of the records, so a draft with placeholders never shows 1.0. Says how many, and of which kinds. |
| Fields that reach no event | Each field the parser read whose values appear in no event, worst first, e.g. "The field proto appears in no event (26 of 26 records hold it)", at most eight. A value counts where it is the text of an element or attribute of the output, within one, or, for a value of several words, at least half its longer words. Values shorter than three characters and times are not looked for. The first 200 records are read. |
| Outcomes no event carries | Where a field that states a result (`res`, `result`, `status`, `outcome`, `success`, …) says a record failed (`failed`, `denied`, `rejected`, …), but no event of the stream says `Success` is false. |
| Required elements written empty | `EventSource/System/Name`, `System/Environment` or `EventSource/Device` with nothing in it, and in how many events. |

*Changed after review:* the plan above had three checks and a conformance change. They became one check because
each of the three is a heuristic, which must never refuse a translation, and an empty required element is a
warning in this check rather than a conformance refusal for the same reason. Outcomes are judged over the stream
(some event says `Success` is false) rather than record by record, which a field named `status` holding `200`
would fool.

The exhaustion step's prompt now says never to admit a header, a comment or any line that records nothing: such
a line is declared skipped.

**Every check that ran is listed.** The times, literals and markers checks judge the candidate in the
conversation, where the stream's facts and a rerun are at hand, but not over the whole stream, so the stored
findings left them out. The stored verdicts now add the conversation's own judgements of the transform for any
check the whole-stream judging did not run (`Revisions.withSampleChecks`). They join the transform's verdict
without changing its score, the candidate's, or the records that fell short. *Changed after review:* the
fidelity check is not recorded as a constant "met"; it is not a judgement of the candidate's output.

**A step stops asking after three candidates fall short alike.** Where three candidates in a row of one step
have the same outcome, decided by the same check at the same score, the step stops asking and goes where its
candidates spent would take it (`Conversation.MOST_ALIKE`). Run A had ten in a row at exactly 83% on yield, and
twelve at 0 on times. A refusal with no score (a reply in the wrong form) is not counted.

## 5.8 Measure variation before comparing

**Built in the test protocol**: a comparison of presets or prompts runs each session three times and compares the
spread before comparing means; a grade that moves within the spread is not a difference. The samples are fixed by
the scenario files already.

**Not built: the model's temperature.** The model document (`OpenAIModelDoc`) has no temperature, so every call
uses the provider's default. Adding one changes a document every Stroom AI feature uses, and is the user's to
decide.

## 5.9 Operations

1. **A waiting session starts as soon as a place is free.** A pass of the deferred worker now looks for more
   waiting sessions each time one of its sessions finishes, and ends when none is running and none can be
   taken. `deferredLearningBatchSize` bounds how many one look takes on. A session the pass has already carried
   is not taken again in the same pass (it may still be waiting, as one left at a person's question is), and a
   learner is carried by one session at a time, as before. A pass stops looking after an hour, so that its sweep
   runs and the job's next pass takes what arrives after.
2. **The default spend ceiling is 30 million tokens an hour** (was 10 million). A full scenario run spends about
   14 million in its first half hour; the ceiling is a backstop against a loop, not a budget.

## To look at later

**The model review's findings are hard to read** (seen in run LF12-11-A, *APACHE_ACCESS Standard*, attempt 3271,
on 11 December). That session had two reviews: the first objected three times, Standard's one revision answered
two, and the second review kept one blocking objection. The approver sees only the second review, as two
bullets: the objection, then the review's summary ("Fixed: … Still open: …"). They read as if they disagree, or
come from different runs, because:

1. **Nothing labels them**: neither says *Still blocking* or *Summary*, and the objection comes first.
2. **The position is in the system's notation**: "Record 5, event 1 (also records 11, 20, 22, 23) (lost),
   blocking:", with an internal category name.
3. **They refer to a review the approver cannot see**: "Earlier outcome objection is answered in substance", with
   nothing saying there were two reviews or what the first objected to.
4. **The model's own wording is terse**: "Connection-only events keep only a Success flag".

A possible shape, not yet agreed:

> **The model's review (second of two)** — advice, did not pass
> **Still blocking:** records 5, 11, 20, 22 and 23 (lost detail): connection-only events keep only a success
> flag; the status codes, the OPTIONS request line, the CONNECT target and the bytes are dropped.
> **Summary:** Fixed since the first review: … Still open: …

The fix would touch how `ReviewReply.Objection.line()` and the stored findings word a review, and the review
prompt (asking the model to write plainly and not refer to a review the reader cannot see).

**Done (11 December, built-ins version 28).** Each line the approver reads now says what it is, under the client's
existing heading ("What the reviewing model said: it objected to the translation, as advice"):

> Blocking, records 5, 11, 20, 22 and 23 (detail lost): Connection-only events keep only a success flag; …
> Summary of review 2, of a revised translation: Fixed: … Still open: …
> Not blocking, record 8 (wrong meaning): …

- `ReviewReply.Objection.about()` gives the position in plain words: the records listed in full ("records 5, 11
  and 20"), an event named only where it is not the record's first, "the whole translation" for record 0, and the
  category as words (detail lost, wrong meaning, invented, outcome, grouping; "other" says nothing). `line()`, which
  the model is shown in the next round and in the next review, uses the same words.
- `ModelReview.reviewed` labels each stored line "Blocking", "Summary" or "Not blocking", in that order as before,
  and a later review's summary says which review it is (`summaryLabel`).
- The review prompt asks for objections and a summary in plain words that read on their own, with no reference to
  an earlier review; a second review is asked to say in its summary which earlier objections are answered, and to
  write any it keeps afresh, rather than to make an objection saying one is answered.

**The Learning Status tab's text cannot be selected** (noticed 11 December, during run LF12-11-A). Stroom switches
text selection off for the whole application (`user-select: none` on `html` and `body` in
`stroom-app/src/main/resources/ui/css/base.css`), and pages whose text is meant to be copied switch it back on in
their own stylesheets (the code editor, Markdown content, annotation history, the welcome tab). None of the Learning
Status tab's stylesheets do (`quality-tab.css`, `review-tab.css`, `learned-translation.css`,
`stage-decision-pane.css`, `supervisor-prompt.css` and the rest), so its decision, reasons, check findings, the
review's objections and the transcript cannot be selected or copied.

To do: add `user-select: text` (with the `-webkit-` and `-moz-` forms, as `code-editor.css` has) to the classes that
hold readable content, leaving headings, buttons and row controls as they are; then `gwtCompile`, and check in the
workbench stories that clicking and selecting rows still work.

**Done (11 December).** `pipeline-ai-tab.css` switches selection back on for the tab's detail panel
(`pipeline-ai-tab__detail`) and its "nothing learned yet" line, which covers everything the tab shows of a feed:
the decision and reasons, the checks' and the reviewing model's findings, the translation and the transcript.
Controls that already refuse selection in their own sheets keep refusing it (buttons, tab bars, grid headers; grid
cells were already selectable), and `disclosure.css` now makes a disclosure's toggle refuse it too, so clicking
"What the checks found" never starts a selection. The question dialog's note (`turn-prompt__said`) is selectable
too; its prompt is a text area, which always was. Not yet tried in a browser.
