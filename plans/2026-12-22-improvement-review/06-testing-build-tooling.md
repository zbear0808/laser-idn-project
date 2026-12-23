# Improvement review 06: Testing, build and tooling

**Status:** Review (2026-12-22)   **Last verified against:** 853fac6b
**Depends on:** none   **Related findings:** `plans/2026-12-03-improvement-review/06-testing-build-tooling.md`, `plans/2026-12-13-tech-debt-review/05-test-debt.md`

## How it was checked

"Read" is the code at `853fac6b`. "Ran" is one of these:
- read-only `gh` calls: run lists, failed logs, the nightly 51107854739 and its `test-times-*` files;
- `clj -M:callgraph dead`, `clj -M:test-pyramid leads` and `check`, once each;
- kondo on `.agents/skills`, `build.clj`, `build_test.clj`, `test-resources/addons` and `.clj-kondo/hooks`, without its cache;
- `clj -M .agents/skills/next-plan/plans_check.clj`;
- three one-shot JVMs on scripts outside the repo that load `laser-show.dev.reload` and, for two of them, the app's namespaces headless. No app was started.

No suite, sweep, timing test, benchmark or TLC run.

## 1. Summary

The gate is in good shape. Since 2026-12-13 it stopped real Linux-only and Windows-only failures on branches before they landed, and the nightly run on master has passed every time but once. All five flaky tags from the last review are gone. What's weak is the edge of the gate. The outside-oracle and docs checks run only after a push to master, and nothing in the workflow reads their result: three master pushes went red there. The formal models' "did the code change under me?" check exists but no gate runs it, and both models are behind master today. In development, **Help > Reload app code** reloads in alphabetical order, and after one reload the Scale effect stops working in the running app (*Ran*).

Counts: **1 High, 6 Med, 6 Low.**

## 2. Findings

### 1. The oracle and docs checks run only after the land, and the workflow never reads them
**High** · `.github/workflows/commit-trailers.yml:14-18`, `:95`, `:111`; `scripts/ci-failures:27`; `.agents/skills/integrate/SKILL.md:63`, `:78` · *Ran* (run history, failed logs) and *Read*

- **Checked ([verify-d](verify-d.md)): confirmed for trailers, lowered to Med.** "Green while red" happened once (`7edc4a30`), and the docs test is already in the unit suite, so it misses only docs-only lands and the plan-deletion commit. Also: Git does not parse a trailer wrapped over unindented lines, and the check skips trailers on merge messages.

- **Problem.** `commit-trailers.yml` runs on a push to master or a PR. There are no PRs, and it has no `workflow_dispatch`, so a branch can't run it before landing. Afterwards `scripts/ci-failures` reads only `build-and-test.yml`, so it prints "green" while Commit trailers is red. The integrate skill also says a docs-only land "starts no run, so there is none to check". That is wrong: the `docs` job runs on it.
- **It has happened three times on master:**

| Run | Date | What failed |
|---|---|---|
| 49363734210 | 12-14 | `fe86dfbe` landed with no `Oracle-change:` trailer |
| 49938994633 | 12-17 | `docs`: the last commit deleted a done plan that code still linked to. The skill says that commit "needs no new gate" |
| 50156760957 | 12-17 | `36643f7b` and `949917cb` landed with no `Oracle-change:` trailer |

- **Why it matters.** AGENTS.md says CI fails without the trailer. A missing trailer can't be added after the land without rewriting master, so the check reports the problem when it can no longer be fixed.
- **Tried to refute.** Master has no branch protection (*Ran*: the API answers 404). No instruction file, skill or script mentions the workflow. The three commits were harmless: one removed a repeated dependency block, and the other two added and removed a benchmark alias. None moved the test aliases' pin, so no oracle was loosened. It is High because it is a gate that doesn't gate, not because of damage done.

### 2. "Reload app code" loads in alphabetical order, and breaks effects in the running app
**Med** · `src/laser_show/dev/reload.clj:25`, `:34`, `:45`, `:76`, `:90` · *Ran*

- **Problem.** There are two bugs, and the first hides the second.
  - `read-ns-decl` gets an `io/reader`, but it needs a `PushbackReader`. It throws for every file, and `(catch Exception _ graph)` swallows that. The dependency graph is always empty: 0 edges over 347 namespaces. The order is then the files' order, so `animation.effects` is 6th, `animation.frame` 20th and `animation.types` 50th.
  - `topo-sort` already returns dependencies first, but line 45 reverses it. Fixing only the reader would load every namespace before what it needs.
- **Effect.** I reloaded every namespace in that order, then ran a Scale of 0.5 on a two-point frame. Before the reload it scaled. After it, the frame came back unscaled and the log said `Scale: its factory made neither nil nor a stage`: the effect still holds the old `PointKernel` class. With the graph read properly and no `reverse`, the same probe scaled correctly after the reload.
- **Why it matters.** Whoever uses the menu item sees effects silently stop and debugs the wrong thing. A namespace that fails to load is only a warning, and the result is still `:success? true`.
- **Why no test caught it.** Both tests that call `reload-app-code!` stub `discover-namespaces` to `[]` (`registries_handlers_test.clj:50`, `show_clock_test.clj:251`).
- Dev mode only. A shipped build doesn't show the item.

### 3. Both formal models are behind master, and no gate says so
**Med** · `.agents/skills/verify-output-lifecycle/SKILL.md:136`, `.agents/skills/verify-safety-stage/SKILL.md:79`; `scripts/tlc.clj:391` (`stale`) · *Ran* (`git log <sync>..HEAD` on the covered files)

- **Checked ([verify-d](verify-d.md)): lowered to Low.** The sync commits are behind, but no commit changed anything either model describes. M1 as a failing gate would have been noise on all 14 safety-stage commits: warn instead.

- **Problem.** The integrate skill says a branch that touches a covered file runs TLC and moves the sync commit. Neither happened in the record for the last lands:
  - **Output lifecycle**, sync `bf5f03c3`: `45be46cf` and `b42371e8` changed `streaming_engine.clj` and `output_runtime.clj` after it. `83bde21a` changed `docs/OUTPUT_DRIVERS.md`.
  - **Safety stage**, sync `ba03c275`: at least `e397b071`, `b375ba41`, `799344df`, `f398a33e`, `a984ac77`, `b2038cf2` and `b42371e8` changed covered files.
- I read the output-lifecycle diff. It adds timestamps and a ring to record them, and changes no step the model describes, so that model still looks true. I did not judge the safety stage's commits one by one.
- **Why it matters.** `docs/FORMAL_VERIFICATION.md` calls this the dangerous case: a stale model keeps passing. The owner's rule is that safety-stage changes are model-checked before they land, and only memory enforces it.
- CI can check staleness without TLC: `stale` needs only git. That fits the owner's answer that CI doesn't run TLC (`plans/2026-12-15-formal-verification/00-plan.md`, Q3 A).

### 4. The safety trailer check doesn't know the newer safety tests
**Med** · `.github/workflows/commit-trailers.yml:46-58` · *Ran* (trailers of each commit) and *Read*

- **Checked ([verify-d](verify-d.md)): lowered to Low.** Neither commit changed an expected value, tolerance or seed count, or deleted an assertion, so no rule was broken.

- **Problem.** AGENTS.md puts the safety stage's tests under "ask first", but the list predates several of them. Missing:
  - `animation/safety_frame_test.clj`, `safety_as_before_test.clj`, `safety_as_before.clj`, `safety_frame_golden.edn`
  - `idn/frame_rules_frame_test.clj`, `frame_rules_as_before_test.clj`, `frame_rules_frame_golden.edn`
  - `backend/calibration_dark_test.clj`, `not_a_frame_dark_test.clj`
  - `events/safety_guard_test.clj`, `animation/test_pattern_test.clj`, `test_pattern_pin_test.clj`
- `57fe8c25` edited four of these and `1449efc2` added two with their goldens. Neither has a `Safety-reviewed:` trailer, and neither touches a listed file, so no warning was possible.
- **Why it matters.** Deleting a safety test, or changing a golden's expected values, is on the owner's yes list. In these files it passes without a word.

### 5. Timing tests and 200-seed sweeps still run only by hand
**Med** · `deps.edn` `:test-timing`; `test/laser_show/backend/output_lifecycle_test.clj:531`, `:556`, `:584`; `engine_wire_test.clj:276`; `show_clock_test.clj:108` · *Read*

- **Problem.** No workflow runs the seven `^:timing` tests or the five `^:performance` ones. Three timing tests carry promises: Stop takes about one frame, the engine holds 60 fps, and every projector sends every tick once. The nightly runs the same default seeds as a push.
- **Why it matters.** Rare walk races surface only when an integrator sweeps by hand on a shared machine. Seeds 59 and 86 are both open and unreproduced (`plans/2026-12-21-walk-seed59-hello-0x11.md`, `plans/2026-12-16-walk-races/plan.md`). They look like one bug: each is an unexpected Hello `0x11` at step 16. Merge the two notes.
- Open since the last review as 06 #3. It waits on that review's decision 28.

### 6. No check starts the app with the flags it ships with, and the release build is eight days old
**Med** · `.github/workflows/build-and-test.yml:366`, `.github/workflows/release.yml:3-6`, `build_test.clj:35` · *Ran* (`gh run list --workflow release.yml`, `gh release list`) and *Read*

- **Problem.** The last Release Build was 2026-12-14 (49271471546, green). Since then the shipped garbage collector changed twice (`52f9f67c`, `652e5e83`). CI's "Start the JAR" step passes none of the shipped flags, and `build_test.clj` only compares the flag list with itself in `deps.edn`.
- **Why it matters.** A flag that the JVM refuses, or one that is wrong on one OS, stops the installed app from starting. That would first show on release day. These flags do work in development on macOS, so I have no evidence of a break, only of no check.
- There are still no releases, though `README.md:39` and `INSTALL.md:15` send users to the releases page. That is the owner's release step, not a defect in the workflow.

### 7. Changes under `.agents/` skip lint, compile and the comment rule until someone else's push
**Med** · `.github/workflows/build-and-test.yml:8-13`, `:77`, `:84`; `test/laser_show/test_support/source_comments.clj` (`roots`) · *Ran* (kondo: 9 errors, 7 warnings) and *Read*

- **Problem.** `.agents/**` is under `paths-ignore`, but it holds Clojure code: the plorer helpers, the nREPL client, the plan checker and 15 replay files.
  - `comments-test` covers those files but doesn't run on a push that changes only them. A break there fails the next person's code push.
  - Lint never covers them. Most of the errors are noise from several scripts sharing the `user` namespace, or the sleep and `runLater` bans. A few are real rule breaks: two aliases in `verify-safety-stage/replay.clj:2,4` and an unused binding in `replays/fv1.clj:26`.
  - The replays call private engine functions, and nothing compiles them after a rename.
- **Why it matters.** The replays are what tells a bug from a wrong model. They are needed when a model goes red, which is the worst moment to find they don't load.

### 8. The nightly's flaky-test report has nothing to report
**Low** · `.github/workflows/build-and-test.yml:141-143`, `:158-172`, `:215-225`; `README.md:355-358` · *Ran*

No test carries a `:flaky-*` tag any more. The "Report the :flaky-mac UI tests" step prints "No tests selected" and exits 1 every night, hidden by `continue-on-error` (run 51107854739). Remove the step. Keep the skip mechanism, which the integrate skill names, or drop both.

### 9. Two drag tests still pass without testing anything
**Low** · `test/laser_show/ui_test/grid_test.clj:772`, `timeline_editor_test.clj:728` · *Read*

Both log "Skipping" when headless and count as passes on all three OSes. `native-cell-drag…` is manual check H2. `timeline-real-drag-from-browser` is still in no plan and no manual check. Open since the last review (06 #9).

### 10. Timeline span rules have no direct unit test
**Low** · `src/laser_show/timeline/takes.clj:268` (`normalize-spans`), `timeline/automation.clj:268` (`crossed?`) · *Ran* (`test-pyramid leads`, grep)

`normalize-spans` is the top lead: 193 machinery tests reach it, no machinery-free test covers it, and no test names it. `crossed?` is the same with 27. This is `plans/2026-12-13-tech-debt-review/05-test-debt.md` #3, planned for that review's Phase 3 and still open. The slowest macOS UI test is also still its #1: `undo-shortcut-works-in-every-editor-dialog-test`, 21.3 s.

### 11. Three walks parse their seeds by hand
**Low** · `test/laser_show/backend/output_runtime_walk_test.clj:34`, `vibes/engine_fuzz_test.clj:27`, `animation/svg_test.clj:255` · *Read*

`laser-show.test-support.walk/seeds` does exactly this, and the other walks use it.

### 12. Dev code ships in the jar
**Low** · `build.clj` (`uber`, `copy-dir` of `src`); `src/laser_show/input/djlink_sim.clj`, `src/laser_show/dev/reload.clj` · *Ran* (`callgraph dead`) and *Read*

The app never reaches `djlink_sim`: only `dev/` and tests do. `dev/reload.clj` needs a library the jar doesn't have. Neither does harm. `djlink_sim.clj` belongs in `dev/` or test support, unless area 05 wants it for a demo mode.

### 13. Small docs and editor leftovers
**Low** · *Read*

- `README.md:368` still says "Test Suite is pretty bad". There are 4,063 unit tests and 649 UI tests (*Ran*: the nightly's times).
- `QUICKSTART.md:128` points to "integration" tests, which no longer exist.
- `.vscode/settings.json` pins `:win` and one exact Windows JDK folder for everyone, and starts the full app on connect. On a Mac, jack-in picks the wrong JavaFX.

## 3. Proposed improvements

### Quick wins

| # | Steps | Files | Effort | Risk |
|---|---|---|---|---|
| **Q1. Make the trailer and docs checks part of the gate** (#1) | 1. Move the inline script to `scripts/check-trailers BASE HEAD`.<br>2. Run it and the docs test locally before the land, and again after the plan-deletion commit.<br>3. Have `ci-failures <sha>` also read the Commit trailers run for that commit, and exit 1 if either is red. A docs-only commit has only that run.<br>4. Correct the skill's lines 63 and 78, and AGENTS.md's matching sentence. | `commit-trailers.yml`, `scripts/ci-failures`, `integrate/SKILL.md`, `AGENTS.md` | S | Low. Try the script on `fe86dfbe^..fe86dfbe`: it must fail |
| **Q2. Fix the dev reload** (#2) | 1. Wrap the reader in a `PushbackReader`, and let a read failure throw.<br>2. Drop `reverse`.<br>3. Return `:success? false` with the names that failed.<br>4. Test: every namespace comes after its dependencies in `discover-namespaces`. It fails if either the reader or `reverse` comes back. | `dev/reload.clj`, NEW `dev/reload_test.clj` | S | Low, dev only. tools.namespace is already on the test classpath |
| **Q3. Bring the safety list up to date** (#4) | Add the twelve files. Better, match `test/laser_show/**` names containing `safety`, `frame_rules`, `_dark_test` or `test_pattern`, so the next one is covered. | `commit-trailers.yml` or Q1's script | S | Low: it only adds warnings. It loosens nothing |
| **Q4. Start the jar with its own flags** (#6) | 1. Add a `print-java-options` task to `build.clj`.<br>2. Pass its output to "Start the JAR" in both workflows. | `build.clj`, both workflows | S | Low |
| **Q5. Tidy** (#8, #11, #13) | Remove the dead nightly step, use `walk/seeds` in three tests, fix the README and QUICKSTART lines, and take the platform and JDK path out of the shared VS Code settings. | as listed | S | Low. Keep each walk's default seeds as they are |

### Medium refactors

| # | Steps | Files | Effort | Risk |
|---|---|---|---|---|
| **M1. A stale-model gate** (#3) | 1. First bring both models back in line with the `maintain-formal-verification-skill` skill, and move their sync commits.<br>2. Add `clj -M:tlc --stale <skill>`: git only, no TLC, and a non-zero exit when a covered file changed after the sync.<br>3. Run it in the lint job with `fetch-depth: 0`. | `scripts/tlc.clj`, `tlc_test.clj`, `build-and-test.yml`, both skills | M | Med: every covered edit then needs a sync commit, even a docstring. That is already the written rule |
| **M2. Check `.agents/` code** (#7) | 1. Give each script a namespace, then lint `.agents/skills` with the sleep and `runLater` bans off for plorer.<br>2. Run lint and `comments-test` in the `docs` job, which runs on every push.<br>3. Add a test that requires each replay namespace without running it. | `.clj-kondo/config.edn`, `commit-trailers.yml`, skill scripts | M | Low |
| **M3. A weekly release build** (#6) | Add a `schedule` to `release.yml`. The upload job already runs only on a release event. | `release.yml` | S–M | Low; it uses macOS runners once a week |
| **M4. Unit tables for spans** (#10) | Tables for `normalize-spans` (bad, negative, overlapping, short) and `crossed?`, then shrink the slow tests that covered them. Do it as the tech-debt review's Phase 3. | `timeline/` tests | M | Low |

### Larger efforts

| # | Steps | Files | Effort | Risk |
|---|---|---|---|---|
| **L1. Nightly sweeps, and timing as a report** (#5) | 1. A Linux nightly job with `OUTPUT_WALK_SEEDS=200` and the other walks at 200. It fails on a red seed and prints it.<br>2. A second job runs `:test-timing` and never fails the run.<br>3. Upload both logs. | NEW `nightly.yml` | M–L | Med: the known rare seeds will turn it red. **Needs the owner's answer** to decision 28 |
| **L2. Real drags on a virtual display** (#9) | Spike the two tests under Xvfb on Linux without the headless platform. If it works, tag them `^:windowed` and run them there. If not, add the timeline drag to manual check H2. | `test_runner.clj`, workflow, two tests | L | Med: untried |

## 4. Suggested order of work

1. **Q1 with Q3**, one change to the same script. It closes the only High.
2. **Q2**, on its own.
3. **M1**, before the next branch that touches the engine or the safety stage. `output-start/q4` changes `output_runtime.clj`, so move the output model's sync after it lands.
4. **Q4 and M3**, before the first alpha release.
5. **M2 and Q5**.
6. **L1** once decision 28 is answered. **M4** and **L2** when there is room.

**Dependencies on the other areas**
- **Output pipeline (04):** M1 and L1. The FV findings' fixes belong to `output-lifecycle-fixes/plan`, which has no commits beyond master yet.
- **Animation (03):** the safety model's stale commits are mostly the effect-kernel work, so M1 needs someone who knows it.
- **Events/state (02):** M4's timeline tables.
- **Input (05):** where `djlink_sim.clj` should live (#12).
- **Views (01):** none.

**Owner questions**
1. Timing tests and 200-seed sweeps don't run by themselves. A: nightly, sweeps can fail the run and timing only reports ★ (some red nights until the known seeds are fixed). B: as today (races wait for a hand sweep).
2. A covered file can change without anyone checking the model. A: CI fails until the sync commit moves ★ (one extra commit per such change). B: CI only warns (easy to miss, as #1 shows).

## 5. Earlier findings

From `plans/2026-12-03-improvement-review/06-testing-build-tooling.md`:

| # | Finding | Now | Evidence |
|---|---|---|---|
| 1 | Nothing starts the jar; the release never ran | **Partly fixed** | Jar and launcher smokes exist, and the release built on four platforms. Left: #6 |
| 2 | Logging through timbre in the jar | **Fixed** | `deps.edn` excludes slf4j-timbre; `jar_smoke.clj` checks the provider |
| 3 | Timing tests and sweeps by hand | **Open** | #5 |
| 4 | The macOS nightly never fired | **Fixed** | 10 green and 1 red scheduled run since 2026-12-13 |
| 5 | Reds are OS-only; cancelling hid commits | **Fixed** | The gate runs CI on the branch; master runs aren't cancelled |
| 6 | An FX-thread error fails the next test; window too wide | **Fixed** | `ui_test/fixtures.clj` (`uncaught-fails-the-test`, `headless-window`) |
| 7 | The docs test never runs on docs pushes | **Partly fixed** | It runs, but nobody reads it (#1). `plans_check` still only warns, and today flags five docs' status words |
| 8 | Flaky tags hide a bug | **Fixed** | No tags left; the reporting step is now dead (#8) |
| 9 | Two windowed tests pass as no-ops | **Open** | #9 |
| 10 | Event types unchecked | **Fixed** | `events/routing_contract_test.clj`; `event_audit.clj` deleted |
| 11 | `resolve` in handlers; `dev/` unlinted | **Mostly fixed** | `dev/` is linted and handlers no longer call `resolve`. No ban stops it coming back. `.agents/` is #7 |
| 12 | No documented probe for agents | **Fixed** | `dev/laser_show/probe.clj`, `:probe`, the app-repl skill |
| 13 | Isolation only in the runner | **Fixed** | `test_support/isolation.clj`; the `-X` entries are gone |
| 14 | Integration suite tests dead code | **Fixed** | `test/integration/` deleted |
| 15 | Dead code, orphaned tooling | **Fixed** | `prompts/`, `ai-code-review.yml`, `linux-install.sh`, `experiments/` gone |
| 16 | `deps.edn` and `build.clj` noise | **Mostly fixed** | Left: the preview flag repeated in 8 aliases, and the VS Code settings (#13) |
| 17 | Test hygiene | **Mostly fixed** | `assert-no-node!` waits now. Left: `ui/visible?` ignores a hidden parent (`testfx.clj:158`), and the README line |
| 18 | No guide to a red run | **Fixed** | `scripts/ci-failures`, the targeted-ui-testing skill |
| F3 | Reload scope | **Still open, and worse than described** | #2: the order was never right |

From `plans/2026-12-13-tech-debt-review/05-test-debt.md`: #5 (lifecycle flake) and #7 (flaky tags) are **fixed**. #1, #3 and #6 are **open** (here #10, #10 and #5). #8 is **open**: `Thread/sleep` is now in 41 test files, against 39 then. I did not re-check #2, #4 and #9 to #12.

**Plans to tidy:** `2026-12-21-walk-seed59-hello-0x11.md` has no readable Status line and repeats `2026-12-16-walk-races` §2.
