# Smart Pipelines and Learning Flow: what to read

*Written 18 December 2026 · branch `ai_translations_server_mapping_language` at `41b7aee7fa`*

There are 63 documents here, written over four months, and many describe code that has since changed. This
index says which are current, which are a record of something that happened, and which are superseded and
should not be read as a description of the code.

**If you read only one thing**, read [learning-flow-code-structure.md](learning-flow-code-structure.md).

Two naming changes run through all of this. The feature was renamed on 23 November 2026: *Shapeshifter AI*
and *AI Translations* became **Smart Pipelines** (the feature) and **Learning Flow** (the document type), and
the pipeline element *AI Translator* became **Smart Pipeline**. Anything using the old names was written
before that date.

## Start here

| Document | What it is | Current? |
| --- | --- | --- |
| [learning-flow-code-structure.md](learning-flow-code-structure.md) | The map: modules, packages, the path one stream takes, the tables, the REST surface, the screens, and what changed in the rest of Stroom | **Yes**, rewritten 18 December |
| [learning-flow-reading-the-code.md](learning-flow-reading-the-code.md) | A route through the code: one stream end to end in seven legs, with the file and line to open at each | **Yes**, written 18 December |
| [learning-flow-how-it-works.html](learning-flow-how-it-works.html) | The loop on one page, for a reader meeting it for the first time. Open it in a browser | Broadly, though it predates the mapping language and the model review |
| [learning-flow-operations.md](learning-flow-operations.md) | An operator's guide: what must exist before anything learns, every setting and its default, the two scheduled jobs, the screens, what each state means, and what to do when something stops | **Yes**, written 18 December |
| [learning-flow-mapping-language-guide.md](learning-flow-mapping-language-guide.md) | The mapping language: what a mapping is, its parts, what the validator refuses, worked examples. Every example was run through the reader, validator and compiler | **Yes**, 9 December |
| [learning-flow-security-review.md](learning-flow-security-review.md) | 28 findings against the OWASP lists, the 24 November re-review with the XSLT sandbox in, and the 16 December prompt-injection section (gaps I1–I6) | **Yes** for the findings. Read the *Re-review* section first: it gives each finding's current status |
| [learning-flow-delivery-plan.md](learning-flow-delivery-plan.md) | The plan: Track 1 (correctness), Track 2 (simplification and safety), Stage R (the rename), Track 3 (the security fixes), and every decision still open | **Yes** as the plan of record. Track 1 is done, Stage R is done, Track 3 is almost entirely not started |
| [learning-flow-work-in-progress.md](learning-flow-work-in-progress.md) | Running notes for whoever picks the work up next: what was built, what was found, what is left | **Yes**, newest entries 15 December. The body below the notes is older and pre-rename |
| [2026-12-15-learning-performance.md](2026-12-15-learning-performance.md) | How well it learns: three runs, 18 samples, three presets, 162 sessions, with the faults found and ranked | **Yes**, the current measurement |
| [2026-12-16-demo-proposal.md](2026-12-16-demo-proposal.md) | What to show in a demo, what to leave out, and what to prepare | **Yes**, not yet rehearsed |
| [2026-12-18-xslt-vs-mapping.md](2026-12-18-xslt-vs-mapping.md) | Run LF12-18-CMP: 22 samples learned **both ways** on one build, both arms served and graded from served output. Supersedes LF18N as the language comparison, and finds that the Literals gate confounds it | **Yes**, 18 December |

## Design notes for what was built in December

These describe work that is built, or partly built. Each says its own status near the top.

| Document | About |
| --- | --- |
| [learning-flow-mapping-language-implementation-plan.md](learning-flow-mapping-language-implementation-plan.md) | How the mapping language was built |
| [learning-flow-mapping-time-and-relearning-plan.md](learning-flow-mapping-time-and-relearning-plan.md) | Times in a mapping, and relearning when an unexpected value arrives |
| [learning-flow-target-schema-guidance-design.md](learning-flow-target-schema-guidance-design.md) | Guidance carried by the target schema. Partly built: the guidance and path list are in the mapping question; the rest is proposed |
| [2026-12-09-learning-flow-stored-advice-plan.md](2026-12-09-learning-flow-stored-advice-plan.md) | Storing what the checks said, the model review, and showing both at approval |
| [learning-flow-checks-model-design.md](learning-flow-checks-model-design.md) | The one model of checks (Off / Advice / Gate). Built as Track 1 task 10 |
| [learning-flow-declared-skips-design.md](learning-flow-declared-skips-design.md) | How a translation declares a record deliberately skipped. Built |
| [learning-flow-deferred-learning-concurrency.md](learning-flow-deferred-learning-concurrency.md) | Running learning sessions in parallel. Built 2 December |
| [learning-flow-paused-runs.md](learning-flow-paused-runs.md) | What to do with a run that has parked, waiting for a person. The detail behind the operator guide's §7 |
| [learning-flow-possible-bugs.md](learning-flow-possible-bugs.md) | Possible bugs found by reading every code comment against its code, each with how far it was checked |
| [learning-flow-test-protocol.md](learning-flow-test-protocol.md) | How the 19 November work was to be checked |
| [smart-pipelines/ui-design.md](smart-pipelines/ui-design.md) | The agreed UI design and the words the screens use. Still the design of record for the screens it covers, but predates the December review and approve screens |

## A record of what happened

Reports of learning runs and reviews of what they produced. Keep them: they are the evidence behind the
performance figures and the fault list. Do not read them as a description of the code — each describes the
build of its own day.

| Documents | What |
| --- | --- |
| [2026-12-02-smart-pipelines-learning-assessment.md](2026-12-02-smart-pipelines-learning-assessment.md) | Six runs, 26 November to 2 December, written for the whole team |
| [2026-12-08-learning-flow-transformation-quality.md](2026-12-08-learning-flow-transformation-quality.md) | Run LF18N, the first head-to-head of XSLT against the mapping language. **Superseded by [the 18 December run](2026-12-18-xslt-vs-mapping.md)**, which fixed its flaw: LF18N served and graded only the Mapping arm, judging the XSLT drafts partly by inference, which flattered XSLT |
| `2026-12-10-learning-report*.md` and `2026-12-10-B-learning-report*.md` (10 files) | Runs LF12-10-A and LF12-10-B, three presets each, with a per-format review |
| `2026-12-11-learning-report*.md` (7 files) | Runs LF12-11-A, B and C: the same run three times |
| [2026-12-11-learning-flow-run-fixes-plan.md](2026-12-11-learning-flow-run-fixes-plan.md) | What those runs asked for |
| [learning-flow-translation-review.md](learning-flow-translation-review.md) | A review of the translations learned, current as of 1 December, with earlier runs in its appendices |
| [smart-pipelines/learning-flow-demo-evaluation.md](smart-pipelines/learning-flow-demo-evaluation.md) | The demo content evaluated, 16–17 November. The delivery plan asks for this to be re-run |
| `smart-pipelines/learned/` | Stylesheets and parsers that were actually learned, kept as examples |

## Closed: tasks that were raised and are now done

Track 1 of the delivery plan says plainly, "Every one of these is now done." Each document below states a
problem that no longer stands. Read one only to understand why something in the code is the way it is; its
status lives in the delivery plan's Track 1 table, not in the document.

- [learning-flow-preservation-matches-record-markup.md](learning-flow-preservation-matches-record-markup.md) (task 1)
- [learning-flow-parser-drift-not-detected.md](learning-flow-parser-drift-not-detected.md) (task 2)
- [learning-flow-missing-year-hard-coded.md](learning-flow-missing-year-hard-coded.md) (task 3)
- [learning-flow-mixed-record-elements.md](learning-flow-mixed-record-elements.md) (task 4)
- [smart-pipelines/remove-claim-tasks-on-worker-requirement.md](smart-pipelines/remove-claim-tasks-on-worker-requirement.md) (task 5)
- [learning-flow-supervisor-visibility.md](learning-flow-supervisor-visibility.md) (task 6)
- [learning-flow-single-target-schema.md](learning-flow-single-target-schema.md) (task 7)
- [learning-flow-parser-merges-lines.md](learning-flow-parser-merges-lines.md) (found and fixed 3 December)

## Superseded — do not read as a description of the code

These were true when written and are not now. They are kept for their reasoning.

| Document | Why it is superseded |
| --- | --- |
| [learning-flow-code-assumption-audit.md](learning-flow-code-assumption-audit.md) | Says so itself: records the code as it was on 17 November, and the UI classes it cites were deleted |
| [learning-flow-ui-rework-merge-plan.md](learning-flow-ui-rework-merge-plan.md) | The merge it plans was done on 23 November |
| [learning-flow-mapping-language.html](learning-flow-mapping-language.html) | The first design note for mappings. The [guide](learning-flow-mapping-language-guide.md) follows the code and wins where they disagree |
| [learning-flow-security-review.html](learning-flow-security-review.html) | An HTML copy of the security review. The Markdown version is the one being kept up to date |
| [learning-flow-delivery-plan-overview.html](learning-flow-delivery-plan-overview.html) | An overview of the plan, written before the rename and before Track 3 existed |
| [learning-flow-group-7-settings-options.html](learning-flow-group-7-settings-options.html) | Options for the target schema and time zone settings. Both were decided and built (Track 1 task 7) |
| [smart-pipelines/content-templates-and-pipeline-factory.html](smart-pipelines/content-templates-and-pipeline-factory.html) | The Pipeline Factory was removed in Track 2 step 1 |
| [smart-pipelines/server-side-inventory.html](smart-pipelines/server-side-inventory.html), [simplified-server-side-inventory.html](smart-pipelines/simplified-server-side-inventory.html) | Inventories of a server side that has since changed substantially |
| [smart-pipelines/simplification-options.md](smart-pipelines/simplification-options.md) and [.html](smart-pipelines/simplification-options.html) | The options paper. Its decisions are settled in the delivery plan's stage 0b |
| [smart-pipelines/Shapeshifter AI UI Rework.html](smart-pipelines/Shapeshifter%20AI%20UI%20Rework.html), [simplified-ui-rework.html](smart-pipelines/simplified-ui-rework.html) | Both superseded by [ui-design.md](smart-pipelines/ui-design.md), which says so |
| [smart-pipelines/ai-translation-approach-for-unknown-models.html](smart-pipelines/ai-translation-approach-for-unknown-models.html) | An early proposal on how much control the model should have |
| `stroom-learning-flow/stroom-learning-flow/design/` (11 documents) | The module's own design set. Pre-rename, and describes the Pipeline Factory as current. Its ruling numbers (A1–A147) are still what the code's javadoc cites, so keep it for those |

## Not part of this work

`docs-obs/` is untracked and holds notes on unrelated Stroom topics. The module's `ISSUES.md`
(`stroom-learning-flow/stroom-learning-flow/ISSUES.md`) is the design set's own issue list and is pre-rename.
