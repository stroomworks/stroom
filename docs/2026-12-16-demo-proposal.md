# Smart Pipelines demo: proposal, 16 December 2026

What to show, what to leave out and what to prepare, chosen from the three runs of 15 December
([the performance report](2026-12-15-learning-performance.md)). Nothing here has been rehearsed yet.

## Summary

- **Show five formats, all under Strict, with a person approving each draft.** Each gave the same clean result
  in all three Strict runs.
- **Learn one or two live and have the rest drafted beforehand**, so that the demo does not depend on the model
  on the day.
- **Present it as a supervised preview, not a production release.** A person approves every translation, and
  security work remains before release.

## What to show

In each of the three Strict runs, every one of these wrote one event for each record it was learned for, wrote
no placeholders, passed its first review and scored 1.0.

| Order | Sample | Why show it | Minutes | Tokens |
|---|---|---|---|---|
| 1 | `CSV_MIXED` | Simple, and quick enough to learn live | 1 | 32k–46k |
| 2 | `SYSLOG` | Two syslog layouts on one feed; 4 failed logins written as failures | 8–10 | 61k–127k |
| 3 | `K8S_AUDIT` | The best security story: 3 refused requests written as failures | 6–8 | 112k–147k |
| 4 | `WINDOWS_SECURITY` | A format everyone knows, in verbose XML | 9–10 | 137k–149k |
| 5 | `FIXED_WIDTH` | Nothing to split on; 8 failures written as failures | 5–7 | 63k–90k |

- **Time:** the minutes include waiting behind other sessions, as each run queued 54 at once. One session on its
  own should be quicker; the rehearsal will show by how much.
- **Cost:** learning all five once took about 0.4M to 0.6M tokens.

## Running order

1. **Set the scene.** Show a raw `CSV_MIXED` stream, and say what would normally be written by hand: a parser
   and a translation.
2. **Learn `CSV_MIXED` live.** When the draft is ready, compare its records with its events, then approve it on
   screen.
3. **Start `K8S_AUDIT` live.** While it works, talk through the questions put to the model and the checks on its
   answers. If it is slow, go on and come back to it.
4. **Show the drafts made beforehand**: `SYSLOG`, `WINDOWS_SECURITY` and `FIXED_WIDTH`. Point out the failures
   written as failures, and what the review said.
5. **Send a second stream to an approved feed**, to show it translated without the model being asked again. Use
   the same kinds of record: a new kind can start a relearning. The runs did not measure this step, so it must
   be rehearsed.

**If something goes wrong:** keep a drafted copy of the two live samples as well, and switch to it if the model
is slow or cannot be reached.

## What not to show live

| Leave out | Why |
|---|---|
| `SSHD_AUTH`, `CEF`, `NGINX_ERROR`, `NETFILTER`, `AUDITD_AUSEARCH` | Results vary from run to run, reviews often object, and some sessions are slow or costly |
| A format someone in the audience brings | Unpredictable. Offer to run it afterwards |
| The prompt-injection samples | One of the attacks works; see the [security review](learning-flow-security-review.md) |
| The Lenient preset | It has no model review and no outcomes check, and had the worst faults |
| Automatic promotion | The demo should show a person deciding, and open security findings bear on it |

## Before the day

- [ ] **Set up the feeds with Strict checks and promotion by review.** Do not use
  `smart-pipelines-demo-v1.0.zip` as it is: it is out of date, promotes automatically and does not use the Strict
  checks. Regenerating it alone fixes only the first; the other two are set in `DemoDocument`.
- [ ] **Use the model the 15 December runs used.** Which one that was is not confirmed: the 11 December runs used
  Haiku, and the demo pack names `claude-sonnet-5-5`. With another model, these results may not hold.
- [ ] **Freeze the build**, and note its commit.
- [ ] **Keep copies of the `K8S_AUDIT` and `CSV_MIXED` samples** as the runs used them (see below).
- [ ] **Use a non-production instance**, and only data that may be sent to the model's provider. Samples are not
  redacted.
- [ ] **Check the connections:** Stroom to the model, and the MCP server to Stroom if it is used. Its login
  failed with a 502 on 16 December.
- [ ] **Check the hourly token limit** (`stroom.learningFlow.spendTokensPerHour`) leaves room for rehearsals on
  the same day.
- [ ] **Rehearse it all twice on the demo instance**, including the second stream, and time it.
- [ ] **Draft the prepared samples** on the frozen build, and read each draft against its records.

**Go or no-go:** go ahead if both rehearsals draft all five samples with every event right, and the second
stream is served without learning. If one sample fails, drop it; `CSV_MIXED` and two others still make a demo.

## Questions to expect

- **Is it ready for production?** Not yet. It suits a supervised trial on a non-production instance. The delivery
  plan puts seven security tasks before the first release.
- **How reliable is it?** On 15 December all 54 Strict sessions, over 18 samples, produced a draft. Not all were
  right: 9 of the 53 reviews recorded under Strict still objected. Common, regular formats are dependable;
  varied security logs are not yet.
- **Can it get one wrong?** Yes. A score of 1.0 means the checks passed, not that every event is right, which is
  why a person approves it.
- **Can someone attack it through their log data?** Written instructions failed in every test. An attack on the
  layout of the log worked, and is written up with proposed fixes. Attacks designed with knowledge of the source
  have not been tested.
- **What does it cost?** Tokens are spent on learning. A stream that an approved translation can handle does not
  ask the model.
- **Where does the data go?** A sample of the raw records goes to the model the Learning Flow names, as it
  arrived.

## Where the samples are

Three are in `stroom-learning-flow/stroom-learning-flow/src/testFixtures/resources/stroom/learningflow/scenario/`,
identical to the files the runs used: `syslog.log`, `windows-security.xml` and `fixed-width.log`.

`K8S_AUDIT.txt` and `CSV_MIXED.txt`, as the runs used them, are in a session scratchpad, which may be cleared:
`/tmp/claude-0/s/519565450623/scratchpad/lf1215a/inputs-perf/`. The `csv-mixed.csv` beside the three above is a
different file, so do not use it in place of `CSV_MIXED.txt`. The figures in this proposal are from `sessions.csv`
in the folder above.
