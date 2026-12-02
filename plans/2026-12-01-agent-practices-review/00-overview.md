# Agent practices review — overview (2026-12-01)

**Status:** Done (2026-12-02). Q1–Q7 (answered 2026-12-01: all ★) are built and on master (PR #3, `639000ae`; see "As built"). The follow-ups #1–#25 (2026-12-02, at the end) are built on `agent-practices-review/followups` (#22 by `41435fed`), which merges into master through a PR; #23 needed no change   **Last verified against:** `d37a9449` (the reviews started at `0bb4814d`; since then `src/` changed only in 4 lines of `inline_edit.clj`, and `24542dec` deleted `plans/2026-11-25-timeline-shows/`, which some reports cite at `24542dec^`). Master has since moved to `41a7a5ec` (rekordbox import and CDJ sync: new `src/laser_show/djlink/` and `src/laser_show/rekordbox/`); the lanes start there
**Supersedes / Superseded by:** none   **Related findings:** `plans/2026-11-07-improvement-review/` 06 F8, F18, M3; overview row 17

Twenty read-only reviews ran in parallel, one per recommendation in the "software factory / anti-slop" list. The list was written for a DMX/Art-Net/USB lighting app. Each reviewer translated its recommendation to this app (IDN over UDP, add-on drivers, a 60 Hz show clock, one streaming thread per projector, safety zones). Then it checked what the repo already has, whether the failure the recommendation prevents has happened here, and what it would cost one developer. No code, config or git state was changed. The reports are `01-*.md` to `20-*.md` in this folder.

## Start here

- **Adopt nothing as written.** Almost every tool the list names was dropped or deferred: Malli, core.async, test.check, Criterium, TLA+, Beads, a `feature-map.edn`, golden screenshots, HTML players, persona agents, auto-merging fix agents, Slack scorecards. See "Dropped" below.
- **Most of the ideas survive in a smaller form, and the repo already does a good part of them.** Verdicts: 4 KEEP, 15 ADAPT, 1 DROP (table below).
- **Two findings come first, because most of the other recommendations depend on them:**
  1. **OpenCode agents get no project instructions** (17). There is no `AGENTS.md`, `CLAUDE.md` or `opencode.json`, so `.github/copilot-instructions.md` never loads in OpenCode, and only Antigravity reads `.agents/rules/`. Twelve of these reviews suggest adding to that file.
  2. **CI checks work only after it's on master** (19). None of master's 109 merges came through a pull request, and CI runs only on pushes to master and on PRs. Agents stand in for the gate by running the full suites by hand on a shared laptop, and red runs on master have gone unnoticed.

## Verdicts

| # | Recommendation | Verdict | Effort | What it comes down to here |
|---|---|---|---|---|
| 01 | Ban unsafe APIs mechanically | KEEP, tighten | S | Five new kondo errors, each for an API that already caused a bug: `fx/on-fx-thread`, `Thread/sleep`, blocking calls in handlers, `Platform/runLater` outside views, `KeyCode/CONTROL` in tests. About 40 config lines, one `src/` line. Drop the write-up's bans on views |
| 02 | Directory and namespace boundaries | ADAPT | S | Four kondo `:discouraged-namespace` errors (core → UI, UI → devices, pure → `state.core`, pure → devices). 0 violations today; they would have caught three core → UI requires that were removed by hand. No directory moves |
| 03 | Ban excuse comments | ADAPT, small | S | Nothing to ban: excuse phrases occur 0 times in `src/`. Add a comment rule to the instructions, a CI grep that makes TODO/HACK cite a plan id, and fix the stale docstrings listed |
| 04 | Reflection and lint gates | ADAPT | S | Measured: 124 reflection warnings in 29 app files, 20 in the output path, 4 of them on every frame (`animation/safety.clj:60`, added two days after the `fc9d310` fix). A CI load check allows none in the output path and no boxed math in opt-in files; other files keep per-file counts that only go down. kondo fails on warnings once its 22 are fixed. No size gate |
| 05 | Plan by expected pain | ADAPT | S | Three tiers in the planning guide. Tier 2 is chosen by path (saved files, IDN/LSPS, add-on and plugin APIs, engine lifecycle, safety) and opens with "must old files and add-ons still work?". The frozen contract is a test pinned before the change, not Malli |
| 06 | Review visual artifacts | ADAPT | S | A lasers × beats contact sheet drawn from frames, cited in as-built notes and written when the `legacy_shows` golden fails. No golden screenshots, HTML player or state graph |
| 07 | Test against outside oracles | ADAPT | M (steps 1–3 S) | No IDN check is independent of the encoder, and twice the tests pinned a misreading of the spec. Add outside fixtures with SHA-256s and literal tag words, fence them off from agents, later an OpenIDN loopback job |
| 08 | Fuzzing | KEEP, tighten | M | Seeded walks are already the house style. Add four: IDN round trip, undo/redo round trip, transport with late reports, registry params. A prefix shrinker, no test.check, no auto-merging nightly agent |
| 09 | Prove state machines | ADAPT | M | A seeded walk of lifecycle steps and driver faults against the real output runtime, checking Phase 4's invariants once it settles. No transition-table rewrite; TLA+ deferred |
| 10 | Runtime harness, feature map | KEEP | S | The nREPL/plorer harness is used and finds bugs. Add the output path to it (status, fps, a bounded output watcher, "`start-test!` runs no show clock"). Drop the feature map |
| 11 | One REPL tool, not many | KEEP | S | Already the pattern. Fix `nrepl_eval.clj` (exits 0 on timeout, no stack traces, no output cap), delete `:repl-mcp`, default to a test-mode REPL the agent started, pilot running tests in a REPL |
| 12 | Fast classifier models | DROP | – | No volume of small decisions. The two cheap-model pieces here are dead (the LLM vision harness) or idle (the Gemini PR review) |
| 13 | Durable, replayable state | ADAPT | S | Write down the resume habits. Drop event sourcing and flex scheduling. Optional: a dev recorder of the last ~200 events for one-step replay |
| 14 | Batch fan-out vs long-lived agents | ADAPT | S | About 12 lines: fan out read-only work freely, implementation only after decisions; one owner integrates; profiling and flaky tests run alone on the machine; `:redefined-var` becomes an error |
| 15 | Rewrite instead of refactor | ADAPT | S | A "replace or refactor" rule: replace only behind tests that pass on the old code first; never regenerate registries or views |
| 16 | Performance scorecards | ADAPT | S | One CI test of bytes allocated per call (chain, encode, tick) against a stored baseline, ±15%. No Criterium, JFR, jitter or frame-drop gates |
| 17 | Context garbage collection | ADAPT | S | A root `AGENTS.md`; one fix-up of 17 stale items; a docs unit test; plan links get an `@sha` before a plan is deleted |
| 18 | Work and dependency graphs | ADAPT | S | One-word statuses and a `Depends on` line, checked by a script `next-plan` reads first. No Beads, no code-impact graph |
| 19 | Two tiers: machinery and agents | ADAPT | S | Merge integration branches through a PR and wait for green. No personas |
| 20 | Safety guardrails, throttling | ADAPT | S | The safety stage holds; no bypass found. Add an "ask first" list with a "free" list, a warn-only `Safety-reviewed:` check, and clamp the 50 % test pattern in the engine. Drop throttling; keep the calm tone |

## What's worth it, in order

Ranked by evidence of real failures here, then by payoff per hour. This is the merger's judgement; each report has its own reasons.

1. **17, instructions that load and are true.** Real failures: OpenCode loads nothing; 189 links in 102 files point into 8 deleted plans (counted again: vibe-mode 64, cljfx-reactivity 55, timeline-shows 51, the rest 19); `24542dec` broke 51 of them today and CI's `paths-ignore` skipped it. README, QUICKSTART, PROFILING and CSS_COLOR_SYSTEM name files and functions that are gone.
2. **19, CI before the merge.** Real failures: red master unnoticed (keyboard plan §1); "0 failures" written into plans 143 times by hand.
3. **01, 02 and 04, rules that fail CI.** Each rule maps to a past bug. 01 and 02 change one line of `src/` between them and ride the kondo step that already exists. 04 found that the convention only spreads by imitation: a per-frame reflective call reached the safety stage (`fa15044c`) two days after the `fc9d310` fix, and nothing flagged it. Its fix starts with 20 type hints and one CI step.
4. **07, an outside check of the IDN encoder.** Real failures: `2ffc38b1` and `30eea6a4` fixed misreadings the tests had pinned. MR1 is still open.
5. **20, safety.** No incident so far, but a mistake here harms someone instead of costing rework. The 50 % clamp is a small real gap.
6. **08 and 09, more seeded walks.** Late race and undo bugs keep coming from areas with example tests only.
7. **16, the allocation scorecard.** Agents' speed claims were wrong more than once; byte counts are stable where times aren't.
8. **05, 13, 14, 15, 18, as one planning-guide edit.** Evidence: the 819-line migration reverted for a question nobody asked (`354f98b1`), and status headers that disagree with git.
9. **10 and 11, harness fixes.** Small, and agents already use the harness daily.
10. **06, the contact sheet.** Useful before hardware sessions; nothing breaks without it.
11. **03, the comment rule and TODO tripwire.** Lowest payoff; the problem barely exists.

**Not useful here:** 12, and the dropped halves of the others (see "Dropped").

## Cross-cutting themes

**1. Guidance must reach the agent before more is added.** Twelve reviews (02, 03, 04, 05, 06, 07, 08, 09, 14, 16, 19, 20) suggest additions to `.github/copilot-instructions.md`, which OpenCode never loads. Do 17's step 1 first: move the file to a root `AGENTS.md`, which OpenCode, Copilot and Antigravity all read, and leave a pointer. Watch the size. Taken together these reviews would add about 50 lines to a 143-line file, which is the pile 17 warns about. Keep the root file an index: a rule in one line, with the detail in the skill or doc it belongs to (as 01 does by shortening prose to a pointer once kondo enforces the rule).

**2. CI as a gate before the merge.** It decides several other items:
- 19: the gate itself;
- 12: the Gemini review has work only if PRs exist;
- 20 and 07: their trailer checks become gates instead of warnings;
- 14: lanes could stop running the full suites locally on a loaded machine;
- 08: seed sweeps could run in CI instead of by hand.

Cost: about 20 minutes per merge, set by the macOS shards, and the five `:flaky-*` tests may block a merge.

**3. Deleting plans breaks the links to them.** Rule 11 deletes finished plans, while code, tests and commits cite plans by path. Status headers drift the same way:
- the first word of the 41 status lines takes 13 different values;
- `zones-ux` says nothing has been built;
- the rekordbox plan depends on a deleted plan "(Proposed)";
- `next-plan/SKILL.md:35` cites a rule the guide doesn't have.

The fixes (17 and 18):
- before deleting a plan, rewrite its links as `path@sha`, or move the cited section into `docs/`;
- one docs unit test;
- one plans-check script.

Reviews 03, 05, 13, 17 and 18 found pieces of this.

**4. Rules belong in CI, not in prose.** In kondo: 01's five bans, 02's four boundaries, 14's `:redefined-var` as an error (04 counts 3 such warnings in tests today), and 04's warning gate. 04's gate means fixing the 22 warnings, turning `:unused-import` and `:unused-private-var` back on (25 findings) plus four linters with no findings, then `--fail-level warning`. Beside kondo: 04's reflection load check (about 15 s). Write the kondo rules as one config commit, and check each red-first: add one violation, see the error, remove it. 01 and 02 both say parts of this were read from kondo's source and not run.

**5. Extend the seeded walks; don't import frameworks.** That covers 08's four properties, 09's runtime walk and 13's one-step replay. There is one order dependency: 08's IDN round trip checks against `dac/check`, which shares the encoder's reading of the spec, so 07's reference test should land first or with it.

**6. Count things; don't time them.** On these runners times vary 3–4× between runs and allocated bytes about 9% (16). Load reached 12–48 during Phase 4 and 19 during this review (14). Timing checks stay out of CI. Walks check settled state, never rates (09).

**7. One list of protected paths.** 05's tier-2 paths, 20's "ask first" files and 07's oracle fence overlap. 05 and 20 both suggest keeping one list. Use it for the planning tier, the instruction and the CI warning.

**8. Dead or idle tooling to delete:**
- the LLM vision harness: `llm_agent.clj`, `cases/`, `driver.clj`, `runner.clj`, `data.json`, `.env.example` (06, 12; review 06 F8 said so on 2026-11-07);
- `:repl-mcp` (11, 17);
- `prompts/start-work.md` (17);
- the "never start the REPL" line in `prompts/calva-repl-driven-dev.md`, which contradicts the app-repl skill (11, 17);
- the dead handler at `events/handlers/files.clj:30` (03);
- 15 worktrees on merged branches (14).

`ai-code-review.yml` is decision Q3: keep it only if Q2 sends merges through PRs. Otherwise delete it, since it holds a write token and a Google key for nothing (12, 19).

## Possible bugs and gaps found on the way

Apart from 04's reflection count, nothing here was reproduced by running code. Check each before acting.

| Where | What | Source |
|---|---|---|
| `idn/fragmentation.clj:282` | Writes a frame chunk header into every sequel fragment. Wireshark's IDN dissector and DexLogic's reference sender say sequels carry none (MR1). Latent: fragmentation is off by default, and over-limit frames are truncated instead (`backend/streaming_engine.clj:169-172`). Both lines checked | 07 |
| `animation/safety.clj:60` | Four reflective `Math/min` and `Math/max` calls per safety rectangle, on every frame of a projector with a safety zone: `guard-safety` calls `safety/normalize` each frame (`backend/multi_engine.clj:143`), and `rect` destructures boxed values. The output is correct; the cost isn't measured. Measured by 04's run; the call path checked by reading | 04 |
| `backend/multi_engine.clj:75` | The engine reads `:calibration-brightness` unclamped. Only the handler (`events/handlers/projector.clj:966`, checked) and the slider hold the 50 % ceiling, and no test pins it | 20 |
| `output_runtime.clj:437-440`, `streaming_engine.clj:744-750` | `drain!` during a Stop that outlasts its 2 s wait may leave unclosed engines in the registry. From reading only; the first failing test is named in 09 §5 | 09 |
| `.agents/skills/app-repl/nrepl_eval.clj:28,36` | On the 120 s timeout the client exits 0 while the eval runs on, because `(every? #{"done"} nil)` is true (checked by reading) | 11 |
| `test/laser_show/idn/hello_test.clj:11-24` | The hand-made Hello fixture says struct size 36; the Hello draft §4.1.2 and a real device's trace say 40 | 07 |
| `.clj-kondo/config.edn` | `:redefined-var` stays a warning; two lanes' same-named private test helpers silently replaced each other (`c08ca5ab`, `8ea4862f`) | 14 |
| `app.clj:390-391` | `start-test!` starts no show clock, so engines send empty frames; the skill doesn't say so | 10 |

## Suggested order

1. **Make the guidance load and be true** (S):
   - 17 steps 1–2: the root `AGENTS.md` and one fix-up commit for its stale-item table;
   - 03's stale docstrings;
   - the deletions in theme 8.
2. **One planning-guide commit** (S):
   - tiers (05);
   - replace or refactor (15);
   - resume habits (13);
   - status word and `Depends on` (18);
   - `@sha` before deleting a plan (17);
   - optionally, lanes (14).

   Aim for about 30 lines net. Then rewrite the 189 links by script, and add 17's docs test and 18's plans check.
3. **Gates** (S):
   - one kondo commit: 01, 02, 14's `:redefined-var`, then 04's warning cleanup and `--fail-level warning`;
   - 04's reflection check: hint the 20 output-path warnings, `safety.clj:60` first, then add the CI step with its baseline.
4. **CI before the merge** (S): 19. Then decide the Gemini review and the trailer warnings (07, 20).
5. **Tests that pin what agents can't check themselves** (M in total):
   - 20's clamp and its test;
   - 16's scorecard;
   - 07 steps 1–3, then 08's IDN round trip;
   - 09's drain test, then its walk;
   - 08's undo, transport and registry properties.
6. **Harness** (S): 10 and 11's skill and client fixes, the bounded output watcher, and 06's contact sheet. 13's event recorder only if you want it (Q6).

## Dropped, and what would bring each back

| Item | Why not here | Revisit when |
|---|---|---|
| Fast classifiers (12) | No volume; each repeated decision is already code | Outside PRs at about 10 a week, or more CI failures than one person can read |
| Nightly agent that fixes and auto-merges (08) | One developer; most fixes needed a decision on behaviour first | – |
| Event-sourced app state (13) | Snapshot undo is settled and tested; saves are atomic | A show is lost to a crash |
| `feature-map.edn` (10) | `(ids)` and grep are always current; 170 ids are computed | Agents pick the wrong control or event more than once |
| Beads; a code-impact graph (18) | A second copy of the plans; every UI test mounts the whole app | UI tests stop mounting the whole app |
| Transition tables, TLA+ (09) | A second source of truth for code that changed 11 times in 15 days | A second process drives the same DACs, or projectors share one IDN link |
| Golden screenshots, HTML player, state graph (06) | Three OSes and a software renderer; nobody would open them | PRs from other people, or a reviewer who can't run the app |
| Criterium, JFR in CI, jitter and frame-drop gates, Slack (16) | Times are noisy here; no public dropped-frame counter in headless JavaFX | – |
| Persona org chart (19) | One developer, no hand-offs | – |
| Release throttling (20) | One user; releases are made by hand | Other people install releases |
| `src/lighting/...` layout (02) | The layers already exist | – |
| A comment ban (03) | Nothing to ban, and it would delete the why-comments | Excuse phrases come back |
| Malli, required state diagrams (05) | Duplicates hand-written checks that are tested | First public release (migrations by default) |
| test.check (08) | Seeded inputs are already small | – |
| clojure-mcp (11) | About 2 s per call is small next to an LLM turn | Agents keep starting fresh JVMs after the pilot |
| Flex scheduling, suspending VMs (13) | Agents run locally | – |
| 100+ scaffolding agents (14) | Nothing to scaffold; the tests are the build | – |

## Decisions for you

★ marks the reviewers' recommendation. Reply "all ★" or answer only where you disagree.

- **Q1. Instructions file.** ★ Move `.github/copilot-instructions.md` to a root `AGENTS.md` with a one-line pointer left behind. Or keep it where it is and list it under `instructions` in an `opencode.json`.
- **Q2. Merge through PRs?** ★ Yes, for integration branches: `gh pr create`, `gh pr checks --watch`, merge when green. Each merge waits about 20 minutes.
- **Q3. The Gemini PR review.** ★ Keep it if Q2 is yes, and give it the instructions file; otherwise delete it.
- **Q4. Finished plans** kept alive only by owed hardware checks (about half of `plans/`). ★ Copy the owed steps into `plans/2026-11-25-manual-checks.md`, then delete the keyboard, output-runtime and zones-ux folders and `zones-needs/07`. Your call.
- **Q5. The safety "ask first" list.** ★ The files, invariants and "needs your yes" list in 20 §5, with its "free" list so agents stay bold elsewhere.
- **Q6. Event recorder and output watcher** (10, 13). ★ Build the output watcher now. Build the recorder only when a third session hand-builds a trace, and delete it if it goes unused for a month.
- **Q7. Outside IDN traces** have no stated licence (07). ★ Commit short extracts that cite the source, or ask laser-light-lab@uni-bonn.de first.

## Lanes

Each lane is a branch off `practices/integration` in its own worktree, with one agent. Lanes own disjoint files. One integrator merges them, runs the full suites once on the merged tree, then merges into `master` through a PR (Q2). As-built notes go in `as-built/<lane>.md`.

| Lane | Branch | Implements | Owns |
|---|---|---|---|
| A | `practices/a-instructions` | 17 steps 1–2; the instruction lines of 01–09, 14, 16, 19, 20; 03's stale comments; theme 8's deletions | `AGENTS.md` (moved from `.github/copilot-instructions.md`), README, QUICKSTART, CONTRIBUTING, `docs/*.md`, `prompts/`, the LLM vision harness, `events/handlers/files.clj` |
| B | `practices/b-planning` | 05, 13, 15, 18, 17 steps 3, 4 and 6, 19's skill text, 14's lanes section | `.agents/rules/planning-guide.md`, `next-plan` and `targeted-ui-testing` skills, `.opencode/commands/`, `test/laser_show/docs_test.clj` |
| C | `practices/c-gates` | 01, 02, 04, 14's `:redefined-var`, 03's tripwire, the 07/20 trailer step, 06's unit-job upload, Q3 | `.clj-kondo/`, `.github/workflows/`, the reflection check |
| D1 | `practices/d1-idn-oracle` | 07 steps 1–3, 08's IDN round trip, 20's 50 % clamp | `test-resources/idn-reference/`, IDN tests, `fake_dac.clj` decoding |
| D2 | `practices/d2-runtime-walk` | 09 | output lifecycle tests, `recording_driver.clj` call log |
| D3 | `practices/d3-properties` | 08's undo, transport and registry properties, the shrinker | new property tests |
| D4 | `practices/d4-scorecard` | 16 | `test/laser_show/perf/` |
| F1 | `practices/f1-repl-harness` | 10, 11 | `app-repl` and `plorer` skills, `nrepl_eval.clj`, `dev/laser_show/output_watch.clj` |
| F2 | `practices/f2-contact-sheet` | 06 | `test/laser_show/test_support/contact_sheet.clj`, `legacy_shows_test.clj`, `timeline_visual_test.clj` |

After the lanes: the plan-link rewrite (`path@sha`), Q4's plan clean-up, the full suites, and the PR.

## As built (2026-12-01)

Every lane's note is in `as-built/`. After the merges, the integrator:
- fixed 3 plan links by hand (`4907d3b4`). Then `plan_links.clj` pinned the 191 links to deleted plans in 103 files (`aa01c324`) and the 4 into Q4's plans (`090293b5`);
- deleted the keyboard, output-runtime and zones-ux plans and `zones-needs/07` (`61577347`), once `manual-checks.md` carried their owed steps (`30951611`);
- resolved the one conflict, `test/laser_show/output/recording_driver.clj` (D2's session numbers, F1's `:keep`), keeping both;
- brought `AGENTS.md` in line with the lanes' notes (the scorecard, the walk, seeded walks, the test pattern's clamp).

On the merged tree:
- kondo: 0 errors, 0 warnings.
- The reflection check passes: none in the output path, and 102 elsewhere, within the baseline.
- The docs test passes, 5 of 5.
- The trailer check over the branch's 95 commits finds no failure and no warning.

| Lane | Built | What it found |
|---|---|---|
| A | `AGENTS.md`, which OpenCode loads, with a pointer left at the old path. README, QUICKSTART, PROFILING and the CSS doc fixed. Deleted: the LLM harness, `:repl-mcp`, `prompts/start-work.md`, `:project/set-folder` | The profiling wrappers in `dev/user.clj` and `profiling/async_profiler.clj` don't work |
| B | Planning tiers, rule 12, rule 11's `@sha`, resume habits, one-word statuses and `Depends on`. `plans_check.clj`, `plan_links.clj`, the docs test, `/doc-audit` | 33 of 63 plan docs don't start their Status with a status word |
| C | Five API bans, four boundaries, `:redefined-var` an error. kondo's 22 warnings and 26 new-linter findings fixed, then `--fail-level warning`. The reflection check, the TODO tripwire, `commit-trailers.yml`, the unit job's upload. Gemini reads `AGENTS.md` | Output-path reflection 20 → 0, including the per-frame one in `safety.clj` |
| D1 | Uni Bonn trace fixtures with SHA-256s; `laser-show.idn.reference-test`; the fake DAC's own literals; the Hello struct size is 40; the IDN round trip; the 50 % clamp, shared through `animation/test_pattern.clj` | Three `hello.clj` parser bugs. MR1's sequel chunk header confirmed wrong by three outside sources. The config repeat cadence |
| D2 | The drain test (4 failures before the fix) and its fix; `output-runtime-walk-test` (200 seeds twice, clean, about 11 min each) | `drain!` during a slow Stop left engines open: fixed (`b4c0ad2a`) |
| D3 | Undo round trip, transport walk, registry property, `walk/shrink` | Trace Fade lit NaN at tail 0: fixed (`a34d1e22`). A paused show seeked past its end stays there: pending test |
| D4 | The allocation scorecard (escape analysis off, about 40 s, 0 % spread) | Encode counts 489 KB per 1,000-point frame for an 8 KB packet (escape analysis off) |
| F1 | `nrepl_eval.clj`: exits 2 on a timeout, stack traces, a print quota, stdin. The app-repl and plorer skills; `output-watch/watch!`; `:keep` caps; `test` on `:dev` | — |
| F2 | `contact-sheet/sheet!` and `cue-sheet!`; `legacy_shows_test` draws a mismatch | — |

Not done:
- 07 step 4 (an OpenIDN loopback job), and the MR1 fix, which waits on the owner.
- 11 item 3 (a pilot of running tests in a REPL), which needs a quiet machine.
- 13's event recorder, deferred by Q6.
- 14's worktree clean-up, which is the owner's call.

## Follow-up decisions (2026-12-02)

The lanes raised 13 more questions (the final reply of 2026-12-01). The owner agreed with every recommendation except #2: "use the spec doc as the source of truth". #13 (old worktrees) belongs to another agent.

| # | Decision | Lane |
|---|---|---|
| 1 | Fix `idn/hello.clj` from the specs: names stop at their zero padding (Hello §4.1.2, §4.2.3); a scan reply shorter than its 40-octet struct returns nil instead of throwing (§4.1.2); the command octet reads unsigned (§2.1); a service of type 0x01 is kept as laser output. Hello §4.2.3 defers service types to IDN-Stream, which first defined them in rev 002 (0x80, §1.2); units from before then report 0x01, the number of the Laser Projector Graphic service mode (Stream §2.2), and Wireshark reads it the same way. Other types stay out | G1 |
| 2 | **The spec decides.** Stream §2.1 (Chunk Type) and §6: a fragmented chunk is split across the data sections of several messages, and a chunk has one header. So a sequel fragment (0xC0) carries no chunk header: drop the 4 octets `fragmentation.clj` writes, and count them out of the budget. Fragmentation stays off by default | G1 |
| 3 | `fake-dac/check` measures config to config: at most 250 ms (Stream §2.2, a SHALL). The engine must meet it at every frame rate. The Uni Bonn trace's 302 ms is recorded as that producer's deviation | G1 |
| 4 | A paused show seeked past its end stops at its end | G2 |
| 5 | A modulated parameter is clamped to its declared range, as Decimate already does | G2 |
| 6 | The scorecard stays in the unit suite | – |
| 7 | A low-priority brief on the encoder's garbage | G5 |
| 8 | Delete the broken profiling wrappers and `matches-preview-zone?` | G3 |
| 9 | The reflection check fails when a file's count falls below its baseline | G3 |
| 10 | `start-test!` marks the app as in test mode; `watch!` checks that instead of `:agent-repl? true` | G3 |
| 11 | Contact sheets add rows after calibration and the safety stage | G4 |
| 12 | "Review" is a status word; 15's "reset the branch after 2-3 failed fix rounds" joins the planning guide | G3 |
| 13 | Remove the old merged worktrees | another agent |

Lanes branch off `agent-practices-review/followups` and merge back into it; it merges into master through a PR. G1 is tier 2 (wire formats, config resend), so it writes `plans/2026-12-02-idn-conformance/` first.

**Built** and merged into `agent-practices-review/followups`: #1–#3 (`266d9828`, `plans/2026-12-02-idn-conformance/`), #4–#5 (`9617724c`, `as-built/g2.md`), #7 (`5477ed3c`, `plans/2026-12-02-encode-garbage.md`), #8–#10 and #12 (`f927a464`, `as-built/g3.md`), #11 (`3ee83a43`, `as-built/g4.md`). #13 was done by agent aff2f19 (17 worktrees, 55 branches; PR #4).

### Round 2 (2026-12-02)

The lanes' questions, answered the same day; all as recommended except #19, #22, #24 and #25. #14–#21 are built: G1 `223b1859`, G2 `bedea744`, G3 `51060074`, G4 `c41c2263`; #24 is G3's `5ef1aa5f`.

| # | Question | Decision | Lane |
|---|---|---|---|
| 14 | A Step's Wrap-round glide can pass its parameter's end, so #5 holds it there and then jumps | The glide wraps inside the Step's own range; the registry property's Step exemption goes | G2 |
| 15 | Static values past an end (only from files: the editor clamps what is typed) | Left as they are; Decimate keeps its clamp | – |
| 16 | A paused show shortened under its playhead still waits past its end | It moves to its new end | G2 |
| 17 | clj-async-profiler ships in the jar, and nothing in `src/` uses it | Moved to `:dev` | G3 |
| 18 | `frame-service/get-preview-zone-filter` has no caller outside its test | Deleted with its test | G3 |
| 19 | Contact sheets' default rows | `[:render :sent]`; `:calibrated` on request (the recommendation was all three) | G4 |
| 20 | A sheet in a running app clears a failing safety error and reports it again | Left; the docstring says so. `multi_engine.clj` unchanged | G4 |
| 21 | An idle projector reads "limited by scan rate" (`as-built/f1.md`): send jitter lifts the per-frame max(interval, duration) | Fixed: the smoothed duration is compared with the smoothed interval | G1 |
| 22 | Frames more than 250 ms apart (an engine below 4 fps) can't meet Stream §2.2 whatever the driver does | The engine caps its send gap, so every frame rate keeps the config within 250 ms (the owner's pick; the recommendation was to document the limit) | G1 |
| 23 | Stream §1.2 keeps the low two bits of 0x80–0xBF for versioning: accept 0x81–0x83? | No: 0x80 and 0x01 only, until a real device reports another | – |
| 24 | No view uses the preview's zone-group filter (G3) | Deleted: its state key, event, handler and subscription; old files drop the key when they open (the owner's pick; the recommendation was a plan of its own) | G3 |
| 25 | A show shortened below its loop's end plays past its end until the loop wraps (G2) | Any edit that shortens a show trims its loop in the same undoable edit (the owner's pick; the recommendation was a cap at playback) | G2 |

Also G1's request: `dev/laser_show/output_watch.clj` counts only whole-chunk (0x02) frames, so it misses fragmented ones (G3).
