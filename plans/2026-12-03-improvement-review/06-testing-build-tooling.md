# 06 · Testing, build and tooling: improvement review

**Status:** Review (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-11-07 review 06 F1–F18 and overview rows 1, 17, 18, 20, 21; agent practices 04, 07, 08, 10, 11, 16, 17, 18, 19 (`plans/2026-12-01-agent-practices-review/00-overview.md@40257272`); 02 #7, #9, #13; 04 #2, #16

Scope: `test/**`, `deps.edn`, `build.clj`, `.github/**`, `dev/**`, `src/laser_show/dev/**`, `src/laser_show/dev_config.clj`, `src/laser_show/experiments/**`, `.clj-kondo/`, `linux-install.sh`, the docs for running things, and the agent tooling (`AGENTS.md`, `.agents/**`, `.opencode/**`, `prompts/`). Paths are under `src/laser_show/` unless they start with another top-level folder.

**How it was checked.** "Read" means from the code at `426648c2`. "Ran" means one of these, all read-only for the repo:
- CI history with read-only `gh` calls: `gh run list`, `gh run view --log-failed`, and the Actions API for job times and scheduled runs. Times quoted are CI's.
- The CI jar of run 47020726994, downloaded with `gh run download` into the scratch folder, opened with `unzip`, and run with `java -cp <jar> clojure.main -e …` for its logging (no JavaFX).
- One-shot JVMs from the scratch folder (it gets wiped, so each probe is described where it is used): `probe.clj` (the app in test mode, plorer's helpers, `watch!`, a headless screenshot), `event_types.clj` (every `{:event/type …}` literal in `src/` against the handlers' `case` keys), `coverage.clj` (which test namespaces require each `src/` namespace), `no_assert.clj` (deftests with no assertion), `unused_vars.clj` (clj-kondo's analysis of `src test dev`), `preview_probe.clj` (an EXTENDED stage with a HeaderBar, with and without `-Djavafx.enablePreview=true`, headless).
- `javap` on JavaFX 28-ea+11's `HeadlessApplication.class`.
- The checks AGENTS.md names: `clj -M:kondo --lint src test --parallel --fail-level warning` (0 errors, 0 warnings), `clj -M:mac-arm:reflection` (passed: 94 warnings outside the output path), `clj -M:mac-arm:test -n laser-show.docs-test` (5 tests, 0 failures), `clj -M .agents/skills/next-plan/plans_check.clj`, and `clj -M:test-ui:mac-arm:test-ui-headless --list` (494 UI tests; 144 with `-i :os-specific`).

No suite was run whole, and no time of my own is quoted: five other reviewers loaded the machine.

## 1. Summary

The safety net is much stronger than on 2026-11-07. There are 2,541 unit tests and 494 headless UI tests, kondo and reflection gates, six seeded walks, the allocation scorecard, the fake DAC, and a docs test. Of the old review's 18 findings, 8 are fixed, 7 partly, 3 still open, and none regressed. What's weak now is the edges: nothing starts the jar that ships (and in it, logging goes through timbre, not logback), and the release workflow hasn't run since February. Several checks don't run where people think they do: the docs test on docs pushes, the macOS nightly (it has never fired), 12 timing tests, two windowed tests that pass as no-ops, and five flaky-tagged tests. The last three red runs on master were Windows/Linux-only and order-dependent, which the integrator's local run on a Mac can't catch, and an exception on the FX thread fails the *next* test. For proving changes without hardware, a one-shot headless probe already works (loopback watch plus screenshot); it only needs documenting. H2 may move to an Xvfb job, and parts of H1 and H8 to CI with an outside IDN receiver and real Carabiners.

## 2. Findings

### Reconciliation: the 2026-11-07 review (06 F1–F18)

| F | What | Now | Evidence |
|---|---|---|---|
| F1 | `:test` loads TestFX namespaces | **fixed** | `deps.edn:147-162` (`--skip-dir test/laser_show/ui_test`); CI's unit job ran 2,541 tests (47020726994) |
| F2 | Help's reloads fail in a packaged build | **fixed** | items shown in dev mode only (`views/components/title_bar.clj:216-228`); an effect that logs instead of throwing (`events/core.clj:682-698`) |
| F3 | Code reload reloads experiments and the entry point | **still open** | `dev/reload.clj:22-25` excludes only `laser-show.state`; see #15 |
| F4 | CI redundant, no guard rails | **fixed** | `permissions`, `concurrency`, timeouts, lint job, uploads (`.github/workflows/build-and-test.yml:24-31`, `:34-89`, `:215-222`) |
| F5 | JavaFX version skew | **fixed** | every documented command has a platform alias; the one 22-ea jar left (`javafx-web-22-ea+16.jar`) is an empty 301-byte jar (ran `unzip -l`) |
| F6 | e2e tests asserted little | **fixed** (superseded) | `e2e_test.clj` became 49 feature namespaces; only one deftest in `test/` asserts nothing (#17; ran `no_assert.clj`) |
| F7 | TestFX helper gaps | **partly** | `query` searches every window (`test/laser_show/ui_test/testfx.clj:82-91`); failure screenshots (`ui_test/fixtures.clj:28-46`). Left: `assert-no-node!` doesn't wait (`testfx.clj:744-745`), `visible?` checks only the node (`:117-121`), FX-thread errors land in the next test (#6) |
| F8 | LLM vision harness | **fixed** | deleted in `58e6fe6b` |
| F9 | Wall-clock tests flake | **fixed**, but see #3 | tagged and left out of `:test` (`deps.edn:157-158`); nothing runs them now |
| F10 | Coverage gaps | **mostly fixed** | `subs_test.clj`, a handler test per domain, input fixtures, fake DAC, LSPS receiver, recording driver, walks. A direct-require scan lists 78 untested namespaces, but most are views and CSS covered by UI tests, and handlers tested through `events.core` (e.g. `events/output_sync_test.clj`, `events/rig_autosave_test.clj`) |
| F11 | Test hygiene | **still open** | #14, #17 |
| F12 | `build.clj` | **partly** | one `VERSION` (`build.clj:9`); javac twice, src/ copied whole (#16) |
| F13 | Release packaging | **partly, never run** | staging and upload exist (`release.yml:168-180`, `:238-276`); see #1 |
| F14 | `deps.edn` hygiene | **partly** | `:repl-mcp` gone; profiler only in `:dev` (`deps.edn:91-93`). Left: `:java-src-paths` (`:3-4`), timbre undeclared (#2), repeated flags (#16) |
| F15 | kondo permissive, not in CI | **fixed** | lint job at `--fail-level warning` (`build-and-test.yml:70-71`); `dev/` still unlinted (#11) |
| F16 | Docs drift | **mostly fixed** | `docs/LINUX_SETUP.md:93-99` right; `README.md:294-299` still says "Test Suite is pretty bad" (#17) |
| F17 | Repository debris | **partly** | the cljfx.dev override explains itself (`dev/cljfx/dev/help.clj:1-7`) and is tested (`renderer_wiring_test.clj:191-193`); `/plans` tracked; `legacy/` gone. `linux-install.sh` stays (#15) |
| F18 | Event audit fragile and manual | **still open** | #10 |
| carry | Help › Check for Updates was a no-op | **fixed** | removed: no match in `src/` |

Overview rows: **1** (aliases, CI) done and still green. **17** (benchmark harness) done as the allocation scorecard in the unit job (`test/laser_show/perf/scorecard_test.clj`; printed in 47020726994's log); timed benchmarks stay out of CI on purpose (agent practices 16). **18** (coverage) mostly done; what's left is *where* tests run (#3, #4, #8, #9). **20** (release packaging) is written but has never run (#1). **21** (dead code) is partly done: the `triggers/` engine was adopted (all four namespaces have callers: `vibes/watchdog.clj`, `vibes/engine.clj`, `events/handlers/timing.clj`, `events/handlers/triggers.clj`), and #15 lists what's left.

### Reconciliation: the agent practices review (2026-12-01) and its follow-ups

| Item | Built | Works at `426648c2`? | Dropped or deferred: worth it now? |
|---|---|---|---|
| 17: `AGENTS.md`, docs test, plan links | yes | docs test 5/5 (ran) | it never runs on a docs-only push (#7) |
| 18: plans check, status words | yes | runs (ran): 8 docs ✗, 1 warning | nothing enforces it (#7) |
| 01, 02, 14: bans, boundaries, `:redefined-var` | yes | 0 errors, 0 warnings (ran) | `resolve` gets round the handler ban; `dev/` unlinted (#11) |
| 03: TODO tripwire | yes | the lint job passed (47020726994) | – |
| 04: reflection gate | yes | passed, 94 outside the output path (ran) | it loads the experiments, which print (#15) |
| 07: outside IDN oracle, trailer check | steps 1–3 | the trailer check passed 84 commits (46993607527) | step 4, an OpenIDN loopback job: yes (L2) |
| 08, 09: seeded walks | yes | 10 seeds each in CI | the 200-seed sweeps still run by hand on the shared laptop; 08's "sweeps in CI" depended on PRs (M2) |
| 10, 11: REPL harness, `watch!` | yes | `watch!` works from a one-shot JVM (#12) | 11 §5.3's test-REPL pilot was deferred; a probe mode is the more useful form (M1) |
| 13: event recorder | deferred (Q6) | – | still not needed |
| 16: allocation scorecard | yes | in the unit job | – |
| 19: CI before the merge | built as PRs (#3, #5), then dropped: "no PRs" (`aa177d81`) | CI runs only after the push; 3 reds in a day (#5) | dispatch CI on the branch (M3) |
| 20: ask-first list, trailer, 50 % clamp | yes | the clamp is pinned (`test/laser_show/backend/multi_engine_test.clj:596-621`); 04 #2 found it holds before calibration | – |
| Q3: Gemini PR review | kept | orphaned since "no PRs" (#15) | delete |
| Follow-ups #8, #9, #17 | yes | profiler in `:dev`, reflection floors, wrappers gone (ran the check) | – |

### Reconciliation: the unmerged branch `ci-macos-timing` (8 commits, base `c3de6b62`)

| Commit | What it does | On master? | Verdict |
|---|---|---|---|
| `4fef6b2e` | `--shard` by namespace, by test count | master has its own: every Nth test (`test/laser_show/test_runner.clj:94-101`, tested in `test_runner_test.clj:5-19`) | superseded |
| `8bc69fa6` | macOS in 4 shards, time scale 4, add-on tests in shard 1, an artifact per shard | all of it, in another form (`build-and-test.yml:115-222`), but the time scale | superseded |
| `89b0511a` | `wait-for!` timeouts × `LASER_SHOW_TEST_TIME_SCALE`; `ui/scaled-ms` | no; master made the helpers faster instead (`a65e9343`) | optional: only if macOS whole-suite runs time out in `wait-for!` |
| `914fa7c1` | VIBE taps raise `:lock-hold-ms` out of reach; the long press holds the app's own threshold + 200 ms | no: both tests are still `^:flaky-mac` (`ui_test/perform_test.clj:177-204`, `:370-376`) | land, then drop two tags |
| `37138cb6` | not-responding driver: stuck 30 s, waits for the tooltip, bounds Stop by the runtime's constants | no: still `{5 3000}` and `(< ms 2500)` (`ui_test/projector_drivers_test.clj:552`, `:565`) | land, then drop its tag |
| `8f39be93` | scan-limited fps: assert the label and at most 25 fps | partly superseded by follow-up #21 (`ui_test/streaming_status_test.clj:215-227`) | re-check against master; keep the tag until a macOS run shows it (Q4) |
| `324a21d0` | the vibe countdown read at the wall clock | no: still `0:3[12]` (`perform_test.clj:321-322`) | land |
| `20bf5c56` | clipboard p10: FX busy 1 s, bound 500 ms | no: still 500 and 250 (`ui_test/clipboard_test.clj:133`, `:147-154`) | land |

The branch also edits `plans/2026-11-07-improvement-review/06-testing-build-tooling.md@e842569c`; drop that part. The plan branch `performance-recording/plan` uses the scorecard, round trips, contact sheets and walks as they are, and adds metrics and walks that M2's nightly sweeps would also run. Nothing here blocks it.

### Findings

**1. Nothing starts the jar that ships, and the release workflow hasn't run since February**
**Severity** High · **Verified** (ran `gh run list --workflow "Release Build"`, `gh release list`, the CI jar's logging) · **Headless** yes · **Prior** F13, row 20
- `build-and-test` builds the jar under Xvfb and uploads it (`.github/workflows/build-and-test.yml:275-286`). The AOT step loads the namespaces from the build's basis, not from the jar, so what the jar merges (service files, resources) is never exercised. #2 is the proof: that merge changes which logger the app uses.
- The release workflow last ran on 2026-02-08 (run 21791789712). `a745f92f` (2026-11-08) rewrote its jpackage staging and added the upload job; neither has ever run.
- There is no GitHub release. `README.md:28-37` (`5eea4363`, 2026-12-02) tells users to download one.
- Why it matters: this is the only way users get the app, and nobody knows whether the jars and installers start.

**2. In the shipped jar, logging goes through timbre, not logback**
**Severity** Med · **Verified** (ran: `unzip -p` of the services file; `java -cp <jar> clojure.main` printed "Actual provider is of type [...TimbreServiceProvider]" and `TimbreLoggerFactory`) · **Headless** yes · **Prior** F14 (timbre undeclared)
- `beat-carabiner 8.0.0` (`deps.edn:21`) brings `com.fzakaria/slf4j-timbre 0.4.1` and timbre 6.7.1, beside logback (`deps.edn:29`). That is two SLF4J providers on every classpath.
- On the dev classpath logback wins. In the uberjar, the merged `META-INF/services/org.slf4j.spi.SLF4JServiceProvider` lists timbre first, and SLF4J takes the first.
- So in the packaged app `resources/logback.xml` is never read. Then `start!` sets timbre to DEBUG for every namespace but beat-carabiner's (`app.clj:226-228`; read). Every library's DEBUG lines reach the console.
- `laser-show.output.api/log`, an outside API, promises "the app's logback setup" (`output/api.clj:95-96`). 02's Q5 (logback at INFO) can't take effect in the jar until this is fixed.
- Every JVM start prints SLF4J's five-line warning, in CI's logs too (47020726994).

**3. Twelve timing tests and every 200-seed sweep run only by hand, and Stop's bound is one of them**
**Severity** Med · **Read** (`deps.edn:157-158`, `:195-206`; no workflow runs `:test-timing`) · **Headless** yes (CI) · **Prior** F9; agent practices 08, theme 6
- 10 `^:timing` tests and 2 `^:performance` ones never run anywhere automatically. Among them: `stop-all-takes-about-one-frame-test` (`test/laser_show/backend/output_lifecycle_test.clj:643-650`), `every-projector-sends-every-tick-once-test` (`:610-641`, contract c1), and the walk's invariant 6, how long Stop and drain take (`output_runtime_walk_test.clj:672`).
- "Stop goes dark within about one frame" is a safety property. Its count-based half is in the normal suite (`stop-all-signals-every-engine-first-test` and `drain-closes-every-engine-test`, `output_lifecycle_test.clj:550`, `:655`). Its time bound isn't.
- The 200-seed sweeps (`AGENTS.md:104-105`) run on the laptop that six agents share. 04's plans add more of them.
- No safety-stage test is skipped in CI. I checked the tags in every test file the trailer check lists (`.github/workflows/commit-trailers.yml:42-56`): only `engine_wire_test.clj:299` and `streaming_engine_test.clj:328` carry `^:timing`, and neither is a safety test.

**4. The nightly macOS run has never fired, and the reason for skipping most tests on a push is out of date**
**Severity** Med · **Verified** (Actions API: 0 scheduled runs at 20:26 UTC on 2026-12-03, the first was due at 09:00; job times from runs 46999844431 and 47021315687; `--list` counts) · **Headless** yes · **Prior** new
- Since `2afe0dd7`, a macOS push runs only the 144 `:os-specific` UI tests (`build-and-test.yml:130`, `:181`). The other 350 depend on the schedule (`:18-22`). They have run on macOS once since then, by hand (47021315687).
- The comment's "about 100 min on macOS" (`build-and-test.yml:96-99`) was measured before the faster helpers (`a65e9343`). macOS shards took 24.8–27.8 min each in 46999844431 and 7.7–10.1 min in 47021315687. Linux and Windows took 3.0–4.0 min.
- The safety editor's UI tests (`ui_test/safety_editor_test.clj`) aren't `:os-specific`, so they too run on macOS only by hand now.

**5. Master's reds are Windows/Linux-only and order-dependent, and cancelling hides which commit broke it**
**Severity** Med · **Verified** (`gh run view --log-failed`; the API for 46993607340) · **Headless** yes · **Prior** agent practices 19
- The three reds of 2026-12-02/03, each fixed within the hour:
  - 46994998016: the LSPS UI tests, Windows 4/4 and Linux 3/4 (fixed by `11db1d2e`);
  - 47016448325: `a-reopened-list-keeps-its-rows-and-deletes-in-its-cell-test`, Windows and Linux 4/4 (`9c6572b3`);
  - 47019268154: `HeadlessWindow.blit` threw, and the error was reported in `transport-menu-has-one-play-stop-item-test`, Linux 4/4 (`d5ef0baa`).
- None of them failed on macOS, where the integrator runs the full suites (`AGENTS.md:113`). `d5ef0baa` says the pair didn't fail in 20 local runs.
- The followups merge `b08e2717` (84 commits) never got a result: its run 46993607340 was cancelled 9 minutes in by the next push (`cancel-in-progress: true`, `build-and-test.yml:27-31`). That next run, which also had `25a83abb`, went red.
- November's reds (45095850634, 45254112881, 45294405376, 45681706611, 45723464198) were macOS slowness: taps held past 600 ms, a 3 s stuck send, 22 fps against 25. That is where the `^:flaky-mac` tags and `ci-macos-timing` came from.

**6. An exception on the FX thread fails the next test, and every headless window is wider than the headless screen**
**Severity** Med · **Verified** (`javap`: `HeadlessApplication` builds a fixed 1000 × 1000 screen, `sipush 1000`, and reads no property for it; 47019268154's log) · **Headless** yes · **Prior** F7
- TestFX keeps an exception thrown on the FX thread and rethrows it at the next `waitForFxEvents`, which every `ui/sync-fx!` calls (`testfx.clj:57-60`). So it fails whichever test syncs next. That depends on the shard, so a test added elsewhere can move the failure. The failure screenshot is then the wrong test's.
- `fixtures/with-app` neither checks nor clears them (`ui_test/fixtures.clj:58-72`).
- The main window defaults to 1200 × 800 (`views/root.clj:272-273`, `state/domains.clj:25-26`). That is wider than the screen in every headless test, and it opens at x −100. `d5ef0baa` fitted it in one test only (`ui_test/menu_bar_test.clj:199-207`).

**7. The docs test never runs on the pushes it exists to check**
**Severity** Med · **Verified** (the push of `426648c2`, which edits `AGENTS.md`, ran only Commit trailers; plans check ran) · **Headless** yes · **Prior** agent practices 17, 18
- The docs test checks `AGENTS.md`, `README.md`, `QUICKSTART.md`, `.agents/**`, `.opencode/commands/**` and `docs/**` (`test/laser_show/docs_test.clj:50-56`). Build and Test ignores a push that changes only those (`build-and-test.yml:6-17`).
- So a docs-only commit that breaks a link fails the next code push, and the blame lands on the wrong commit. 189 broken links are why the test exists (agent practices 17).
- `CONTRIBUTING.md` isn't on its list (`docs_test.clj:51`).
- The plans check only warns (`.agents/skills/next-plan/plans_check.clj:20`). Today it marks 8 docs ✗: 7 whose Status doesn't start with a status word (`zones/00`, `zones/01`, `zones/10`, `zones-needs/00`, `zones-needs/06`, `live-performance-ux/README`, `manual-checks`), and `2026-11-07-improvement-review/00-overview.md`, which has no Status line.

**8. The `^:flaky-*` tags hide a platform bug, and stop the evidence that would remove them**
**Severity** Med · **Read** (and `--list`) · **Headless** yes · **Prior** new
- Five tests carry them: four `^:flaky-mac` and one `^:flaky-windows ^:flaky-linux`.
- `question-dialogs-keep-enter-and-escape-test` isn't flaky. Its own note says that on Windows and Linux, Enter goes to the focused Cancel button, so Enter cancels the confirm and the unsaved-changes question, "the app does the same there" (`ui_test/dialogs_test.clj:313-323`). That's a UX bug for 01, parked as a skip. The test isn't `:os-specific` either, so no push runs it anywhere.
- `projector-status-says-when-the-scan-rate-limits-the-fps-test` keeps its tag until "a macOS CI run would have to show" 25 fps (`streaming_status_test.clj:215-228`). But every macOS run passes `-e :flaky-mac`, the nightly and manual ones too (`build-and-test.yml:129`, `:181`), so none ever can.
- `not-responding-driver-shows-on-card-test` is `^:os-specific ^:flaky-mac` (`projector_drivers_test.clj:550`). `AGENTS.md:102` says every OS runs such a test on each push.
- `ci-macos-timing` has fixes for three of the four `:flaky-mac` tests (table above).

**9. Two windowed-only tests pass as no-ops everywhere, and nobody owes one of them**
**Severity** Med · **Read** · **Headless** partly (Xvfb, not yet tried) · **Prior** new
- `grid-test/native-cell-drag-clears-on-drop-and-escape-test` (`ui_test/grid_test.clj:910-912`) and `timeline-editor-test/timeline-real-drag-from-browser` (`ui_test/timeline_editor_test.clj:686-688`) log "Skipping" under `(ui/headless?)` and pass. Both are `:os-specific`, so all twelve UI jobs count them as passes on every push.
- The first is H2. The second is in no plan: grep of `plans/` finds nothing.
- The headless platform can't start a platform drag at all: `HeadlessDnDClipboard` throws (`ab5ad2bc`, the spike's note).

**10. Nothing checks that a dispatched event type has a handler, and `dev/event_audit.clj` can't**
**Severity** Med · **Verified** (ran `event-audit/run-audit!` and `event_types.clj`) · **Headless** yes · **Prior** F18
- The audit reports 65 "missing handlers". All are false positives: effect keys and `:fx/*` props. It reads only the first `case` per file (`dev/event_audit.clj:54-74`).
- The reader probe found 318 distinct event types in `{:event/type …}` literals in `src/`. Each is a `case` branch of its domain's `handle` or a key of `show-handlers` (`events/handlers/timeline.clj:670-711`), except `:preset/apply` (`events/handlers/triggers.clj:185-186`), whose domain isn't routed (`events/handlers.clj:48-93`).
- 02 found the same bug (02 #7, #9, probe p5) and proposes the domain check (02 Q3). The other half is missing: that the type is a branch inside its domain.

**11. `resolve` gets round the handler ban, and `dev/` isn't linted**
**Severity** Low · **Verified** (kondo on `dev/` and on each `.agents/` script) · **Headless** yes · **Prior** F15
- kondo bans `slurp`, `spit`, `future` and the rest in `events/handlers/` by name. `handle-help-save-state-debug` calls `(require …)` and then `((resolve 'laser-show.state.core/save-state-debug!))`, which writes a file (`events/handlers/menu.clj:612-619`; 02 found the handler). Nothing bans `resolve`, `requiring-resolve` or `require` there. This is the only use.
- CI lints `src test` only (`build-and-test.yml:67-71`). Linting `dev/` finds 8 errors in `dev/cljfx/dev/help.clj` (an `in-ns` copy of cljfx.dev) and one in `dev/laser_show/dev_renderer.clj:48`. `user.clj`, `output_watch.clj` and `event_audit.clj` are clean.
- The `.agents/` scripts are neither linted nor tested. `plan_links.clj` rewrites files in `src/`, `test/` and `dev/`. `plorer/helpers.clj:260` fails the sleep ban if linted.

**12. Agents sharing a worktree have no documented way to probe the live app**
**Severity** Med (for the no-hardware goal) · **Verified** (ran `probe.clj`) · **Headless** yes · **Prior** agent practices 11 §5.3 (deferred)
- The app-repl skill allows one nREPL per worktree; a second one overwrites `.nrepl-port` (`.agents/skills/app-repl/SKILL.md:24`). Its start recipe is for macOS only (`:35-47`), though the owner works mostly on Windows (`README.md:42`).
- A one-shot JVM works. `clj -J-Dlaser-show.rig-file=… -J-Dlaser-show.addons-dir=… -M:mac-arm:dev:test-ui-headless probe.clj` ran `start-test!`, loaded plorer's helpers, found the main window, played A1 and ran `watch!`: 84 frames, `:violations []`, `:close-arrived? true`, `:dropped 0`. It also took a 1200 × 800 headless screenshot.
- Nothing documents this. The isolation has to be passed by hand, because the runner's isolation functions are private (`test/laser_show/test_runner.clj:180-199`). And plorer's `shot!` writes only to `debug-output/`.

**13. The test isolation lives only in the runner's `-main`**
**Severity** Low · **Read** · **Headless** yes · **Prior** new
- The runner points the rig file and the add-ons folder at temp folders in `-main` (`test_runner.clj:180-210`).
- `clj -X:<platform>:test` takes `:exec-fn cognitect.test-runner.api/test` and its own `:exec-args` (`deps.edn:159-162`, `:172`, `:188-191`), which skip that and `--skip-dir`. So does `clojure.test/run-tests` in a REPL. Nothing documents `-X`.
- Today's tests pass their own temp folders, and one asserts "never the real ~/LaserShowProjects/addons" (`ui_test/addons_settings_test.clj:145-151`). No write to the user's files was found.

**14. The integration suite is mostly tests of dead code**
**Severity** Low · **Read** · **Headless** yes · **Prior** F11
- CI runs `:test-integration` as its own step (`build-and-test.yml:272-273`): 17 tests.
- 2 of them test Hello's DAC registry, which the app never uses (04 #16; `idn/hello.clj:233-278`). They send to 127.0.0.1 on 7255 and 7256, and 7255 is IDN's own port (`test/integration/idn_hello_test.clj:12-35`).
- The other 15 are pure keyframe unit tests (`test/integration/keyframe_integration_test.clj`).
- The real integration tests (fake DAC, LSPS receiver, output lifecycle) live in `test/laser_show/backend/` and run with the unit tests.

**15. Dead code and orphaned tooling**
**Severity** Low · **Verified** (the jar listing, the reflection run, kondo's analysis) · **Headless** yes · **Prior** F3, F17, row 21
- `experiments/`: `check_max_chroma.clj:25` runs at load and prints, and the reflection check loads it (it printed in my run). `dnd_repro.clj:153-159` builds a renderer at load. Both ship in the jar as source. `AGENTS.md:36` says the app doesn't load them; the tools do.
- `.github/workflows/ai-code-review.yml`: Q3 kept it only if merges went through PRs, and `aa177d81` says they don't. It still has `pull-requests: write` and a Google key (`:7-9`, `:32`).
- `prompts/scripts/refactor_clojure.py` (364 lines, rewrites whole files through Bedrock), `prompts/refactor-clojure-file.md` and `prompts/review-code.md`: nothing refers to them, and the script goes against planning-guide rule 12.
- `linux-install.sh` is still a copy of the upstream installer. `docs/LINUX_SETUP.md:57` curls the upstream one into the current folder.
- kondo's analysis of `src test dev`: 130 public `src/` vars that nothing uses, for example 19 subs (`subs.clj:2148` `link-connected?`, `:2160` `link-bpm`) and 10 helpers in `common/util.clj`. It misses `resolve` calls and protocol constants, so treat it as a list to check. `:clojure-lsp/unused-public-var` runs only in clojure-lsp, and excludes `idn.hello` and `idn.stream` whole (`.clj-kondo/config.edn:16-18`).

**16. `deps.edn` and `build.clj` noise, and a bare `java -jar`**
**Severity** Low · **Verified** (the warnings; `preview_probe.clj`) · **Headless** yes · **Prior** F12, F14
- `:test-ui`'s `--add-exports` and `--add-opens` for `javafx.graphics` (`deps.edn:240-242`) do nothing, since JavaFX is on the classpath. Every UI JVM prints "Unknown module: javafx.graphics" three times, in CI's logs too.
- `-Djavafx.enablePreview=true` is in eight aliases and the jpackage options, and `views/components/title_bar.clj:2` calls HeaderBar a preview feature. On 28-ea+11 an EXTENDED stage with a HeaderBar shows without the flag (headless).
- `:java-src-paths` (`deps.edn:3-4`) isn't a tools.deps key. The JavaFX flags are repeated in 8 aliases, the test runner in 5.
- `build.clj` runs javac twice (`:41-44`, `:78-81`) with `--release 17`. It copies all of `src/` (`:83-84`), so the experiments ship. Its manifest (`:96-97`) has no `Enable-Native-Access: ALL-UNNAMED`, so `java -jar` (`README.md:37`) warns about restricted methods (the probe without the flag printed it), and runs G1, not the alias's ZGC.
- `.vscode/settings.json:10-22` pins `:win` and a Windows JDK path for every contributor's Calva jack-in, and runs `(start)`, the full app, on connect (`:12`). `QUICKSTART.md:68` advertises it.

**17. Test hygiene leftovers**
**Severity** Low · **Read** (and `no_assert.clj`) · **Headless** yes · **Prior** F7, F11, F16
- `test/laser_show/animation/effects_test.clj` has 37 `println`s (e.g. `:135-138`, `:185-194`). `services/reproduction_test.clj:70-108` prints too, and its key assertion is commented out (`:92`).
- `common/timing_test.clj:201` `sleep-comparison-test` asserts nothing. It is the only deftest in `test/` without an assertion.
- `ui/assert-no-node!` doesn't wait (`testfx.clj:744-745`, 12 uses; most come after a wait). `ui/visible?` doesn't check ancestors (`:117-121`).
- `README.md:294-299` still calls the suite "pretty bad".

**18. No skill says how to read a red CI run**
**Severity** Low · **Verified** (these calls worked in this review) · **Headless** yes · **Prior** new
- `AGENTS.md:102` says a red run gets looked at, but no skill says how: `gh run view <id> --log-failed`, grep for "FAIL in" and "ERROR in", and `gh run download <id> -n ui-test-results-<platform>-<shard>` for the screenshot.
- A shard's order can be replayed locally with `--shard K/4`. A "Delayed Exception" in `WaitForAsyncUtils` usually comes from an earlier test (#6).

## 3. Proposed improvements

### Quick wins

**Q1. Start the jar in CI, with one SLF4J provider** (fixes #2, part of #1) · S · Low · **Tier** 0
1. Failing test first: NEW `laser-show.logging-test/one-slf4j-provider-test`. `java.util.ServiceLoader` finds exactly one `org.slf4j.spi.SLF4JServiceProvider`, and it is logback's. It fails today on every classpath.
2. `deps.edn:21`: add `:exclusions [com.fzakaria/slf4j-timbre]`, and declare `com.taoensso/timbre`, which `app.clj:17` requires. Beat-carabiner's own logs use timbre directly, so they don't change.
3. NEW `dev/jar_smoke.clj`, run from disk so it isn't in the jar. It points the rig file and add-ons folder at a temp folder, then runs `start-test!`, waits for the main window and asserts the logger factory is logback's. Then it runs `stop!` and exits 0, or 1 with the stack trace.
4. `build-and-test.yml`, after "Build JAR": `java -Dglass.platform=headless -Dprism.order=sw -Djava.awt.headless=true -cp target/laser-show-*-standalone.jar clojure.main dev/jar_smoke.clj`.
5. Then 02's Q5 can put `laser-show` at INFO in `logback.xml`. `app.clj:226-228` should then stop raising timbre to DEBUG.

**Q2. CI results you can trust** (fixes #4, #6, part of #5) · S · Low–Med · **Tier** 0
1. `build-and-test.yml:31`: `cancel-in-progress: ${{ github.ref != 'refs/heads/master' }}`, so every push to master gets its own result.
2. For the owner ★: run the whole macOS UI suite on every push again (about 10 min a shard, run 47021315687), and keep the schedule as a backstop. Otherwise keep the subset, check tomorrow that the nightly fires, and if it doesn't, dispatch it after each merge. Either way, rewrite the comment at `:96-99`.
3. `fixtures/with-app`: call `WaitForAsyncUtils/clearExceptions` before the test, and `checkException` after it but before `stop!`. Then an FX-thread error fails its own test, with its own screenshot.
4. In the same fixture, mount the main window inside the 1000 × 1000 screen: 1000 × 800 at 0,0, through the state it gives `start-test!` (`[:config :window]`, `state/domains.clj:244`, read by `state/extractors.clj:81-82`). Then drop `menu_bar_test.clj:199-207`.
- Tests: NEW `laser-show.ui-test.fixtures-test/main-window-fits-the-headless-screen-test`; NEW `laser-show.ui-test.fixtures-test/fx-thread-exception-fails-its-own-test-test`, a nested `clojure.test/test-vars` run of a var that throws on the FX thread.
- Risk: at 1000 px some labels cut off (01's probes found nine on Vibes). Tests read text, not pixels, but run the whole UI suite once.

**Q3. Run the docs test where docs change, and make the plans check strict** (fixes #7) · S · Low · **Tier** 0
1. Add a `docs` job to `commit-trailers.yml`, which runs on every push, docs-only ones too: `clojure -M:linux:test:test-ui-headless -n laser-show.docs-test`.
2. NEW `--strict` flag in `plans_check.clj`: exit 1 on a ✗ status or any warning. The `docs` job and `/doc-audit` step 1 run it.
3. First fix the 8 headers, with the owner's words. Suggestions: `manual-checks.md` Hardware-only. `zones/00` and `zones/01` Done, once `zones/10-questions.md` ("Q1 is still open", its line 8) is answered or moved; their laser checks are H1.3 now, so rule 11 then says delete the folder. `live-performance-ux` and `zones-needs/00` Design only. `zones-needs/06` Future. The 2026-11-07 overview Review.
4. Add `CONTRIBUTING.md` to `instruction-files` (`docs_test.clj:51`). Then the existing `laser-show.docs-test/instruction-paths-exist` covers it.

**Q4. Tags that say what they mean** (fixes #8) · S–M · Low · **Tier** 0
1. Hand the Enter behaviour of the questions to 01 as a bug. Meanwhile tag `laser-show.ui-test.dialogs-test/question-dialogs-keep-enter-and-escape-test` `:os-specific`, so macOS runs it on every push. Keep its Windows and Linux skips until 01's fix lands, with the note citing 01's finding instead of calling it flaky, then drop them.
2. Rebase and land `914fa7c1`, `37138cb6`, `324a21d0` and `20bf5c56` from `ci-macos-timing`, one commit each. Then drop each tag after a green macOS run: `perform-test/vibe-pad-tap-switches-and-long-press-locks-test`, `perform-test/pad-pulse-bar-flashes-on-a-press-test`, `projector-drivers-test/not-responding-driver-shows-on-card-test`. The other two commits fix `perform-test/auto-switch-and-countdown-test` (`perform_test.clj:310`, its countdown at `:321-322`) and `clipboard-test/copy-and-paste-do-not-hold-up-other-events-test`.
3. On macOS's manual and nightly runs, add a `continue-on-error: true` step that runs `-i :flaky-mac` and prints the result. That is how the scan-limit test's tag can ever go.

**Q5. Finish the dispatch check** (fixes #10) · S · Low · **Tier** 0
- With 02's `laser-show.events.routing-contract-test/every-event-type-literal-names-a-routed-domain-test`, add NEW `laser-show.events.routing-contract-test/every-event-type-literal-is-a-branch-of-its-domain-test`. It reads `src/` with tools.reader, as the probe did, which the `:test` classpath has through tools.namespace. Each literal must be a `case` key of its domain's `handle` or a key of `@#'laser-show.events.handlers.timeline/show-handlers`.
- Today it fails only on `:preset/apply`, which 02's Q3 fixes.
- Then delete `dev/event_audit.clj`.

**Q6. Close the lint gaps** (fixes #11) · S · Low · **Tier** 0
1. Once 02 moves Save State Debug into an effect (`menu.clj:612-619`), make `clojure.core/resolve`, `requiring-resolve` and `require` errors in the handlers group (`.clj-kondo/config.edn`). Check red first: add one call, see the error, remove it.
2. Lint `dev/` in CI, leaving out `dev/cljfx/dev/help.clj`: list the other `dev/` files on the command line, or exclude it in kondo's `:output` config. Add an ignore with its reason at `dev_renderer.clj:48`.
3. Optional: lint `.agents/skills/**/*.clj`, with `helpers.clj`'s sleep exempt.

**Q7. Clear the dead code and orphaned tooling** (fixes #14, #15, part of #13 and #16) · S · Low · **Tier** 0
- Delete `src/laser_show/experiments/`, or move `dnd_repro.clj` to `dev/`.
- Delete `linux-install.sh`. Delete `ai-code-review.yml`, `prompts/scripts/`, `prompts/refactor-clojure-file.md` and `prompts/review-code.md` once the owner agrees.
- With 04 #16: delete Hello's registry and its tests (`idn/hello_test.clj:248-320`, `test/integration/idn_hello_test.clj`). Move `keyframe_integration_test.clj` into `test/laser_show/animation/`. Then delete `test/integration/`, `:test-integration`, the integration half of `:test-all` and the CI step, or keep the alias empty for future real integration tests.
- `deps.edn`: delete `:java-src-paths`, the `-X` `:exec-fn` and `:exec-args`, and the three `--add-exports`/`--add-opens`.
- Tests: the unit suite; `clj -M:<platform>:test --list` still lists the keyframe tests; the reflection check stops printing.

**Q8. Teach agents to read CI** (fixes #18) · S · None · **Tier** 0
- Add a few lines to the `targeted-ui-testing` skill: `gh run list --branch master --limit 10`; `gh run view <id> --log-failed`, then grep for "FAIL in", "ERROR in" and "Ran"; `gh run download <id> -n ui-test-results-<platform>-<shard>`; `--shard K/4` to replay a shard's order; and the delayed-exception note.

### Medium refactors

**M1. A probe mode for agents** (fixes #12, #13) · S–M · Low · **Tier** 1 (a brief)
- NEW `laser-show.test-support.isolation` (`test/`), holding `isolate-rig-file!` and `isolate-addons-dir!`, moved from `test_runner.clj:180-199` and made public. The runner and `fixtures/with-app` call it, so a REPL run of the UI tests is isolated too.
- NEW `dev/laser_show/probe.clj` (`laser-show.probe`). `-main [script]` isolates, runs `start-test!`, loads plorer's helpers, waits for the main window, `load-file`s the script, then runs `stop!` and exits 0, or 1 with the trace. `(laser-show.probe/shot! name)` writes into the temp folder and prints the path.
- NEW alias `:probe` (the JavaFX flags, `-m laser-show.probe`), used as `clj -M:<platform>:dev:test-ui-headless:probe <script>`.
- The app-repl skill gets a section, "A one-shot probe, no REPL", for parallel agents in one worktree, and a Windows start command. plorer's `shot!` takes a folder.
- Tests: NEW `laser-show.probe-test/probe-isolates-the-rig-and-addons-test` and `laser-show.probe-test/probe-exits-1-when-the-script-throws-test`, in CI's dev-mode step like `output-watch-test`.

**M2. Nightly sweeps, and timing as a report** (fixes #3) · M · Med · **Tier** 1
- NEW `.github/workflows/nightly.yml`: the schedule plus `workflow_dispatch`, on Ubuntu.
- A `sweeps` job that gates: `OUTPUT_WALK_SEEDS=200` (about 11 min, lane D2's note), and `UNDO_FUZZ_SEEDS`, `TRANSPORT_FUZZ_SEEDS`, `EFFECT_FUZZ_SEEDS`, `IDN_FUZZ_SEEDS` and `VIBE_FUZZ_SEEDS` at 200, each on its namespace. A failure prints its seed.
- A `timing` job: `clojure -M:linux:test-timing` with `continue-on-error: true`, its output uploaded and summarised. A report, never a gate (agent practices theme 6). Needs the owner's yes.
- `AGENTS.md:104-105`: an integrator may cite a green sweep dispatched on the branch instead of sweeping on the laptop.
- Tests: the existing walk and property vars, e.g. `laser-show.backend.output-runtime-walk-test/output-runtime-walk-test`, and the 12 timing vars of #3.

**M3. CI on the branch before the merge, still without PRs** (fixes #5) · S · Low · **Tier** 0, needs the owner
- `AGENTS.md:113`: after merging master into the branch, push it, run `gh workflow run build-and-test.yml --ref <branch>` and `gh run watch`, and merge when it's green. The local full run becomes optional on a loaded laptop.
- The workflow already takes `workflow_dispatch` (`build-and-test.yml:22`), and a dispatched run tests the whole macOS suite (`:181`). The cost is about 10 minutes a merge (47021315687).

**M4. Windowed tests on a virtual display** (fixes #9) · M · Med · **Tier** 1
- NEW tag `^:windowed` on the two tests. The runner leaves out `:windowed` when `glass.platform` is `headless` (`tag-filter`, `test_runner.clj:72-81`), so a headless run lists them as not run rather than passed.
- A Linux step: `xvfb-run -a clojure -M:linux:test-ui -i :windowed`, without `:test-ui-headless`.
- Spike first: whether a GTK drag works under bare Xvfb with TestFX's AWT robot. Not tried here: a windowed run would have opened windows on the owner's screen. If it doesn't work, keep the tag and add the timeline test to H2.
- Tests: NEW `laser-show.test-runner-test/windowed-tests-are-left-out-headless-test`; `laser-show.ui-test.grid-test/native-cell-drag-clears-on-drop-and-escape-test`; `laser-show.ui-test.timeline-editor-test/timeline-real-drag-from-browser`.

### Larger efforts

**L1. A release that has been run** (fixes #1, the rest of #16) · M–L · Med · **Tier** 1
1. The owner dispatches `release.yml` once on master. Nothing gets uploaded: the upload job runs only on `release` events (`release.yml:240`).
2. Run Q1's smoke script on each OS's jar after its uber step (`release.yml:75-86`).
3. On Linux, install the `.deb` and start its launcher headless, passing the glass flags through `JDK_JAVA_OPTIONS`. Whether the jpackage launcher reads that variable isn't checked.
4. On macOS, print the bundle's `Info.plist` with `plutil -p`. Add `--resource-dir` with the keys the owner picks: `NSAppSleepDisabled` (H1 step 2's fallback) and a Local Network usage text (H9 step 4).
5. `build.clj`: `Enable-Native-Access: ALL-UNNAMED` in the manifest, one javac, `--release 25`.
6. `README.md:28-37` says there's no release yet, until there is one.
- Installing and starting the installers still needs desktops (§5).

**L2. An outside IDN receiver in CI** (agent practices 07 step 4; part of H1) · L · Med · **Tier** 1, with 04
- A Linux job builds OpenIDN-Laser-DAC-Framework (BSD-2-Clause) with `VISUALISATION=1`. It decodes frames and re-sends their points on UDP 7355.
- The real engine streams known 16/8 and 16/16 frames to it on loopback, and the points must match. With 04's acknowledge work, also check the 0x41 request and the 0x47 reply, if OpenIDN answers them (not checked).
- NEW `laser-show.idn.openidn-test/engine-frames-decode-the-same-in-openidn-test` (`^:oracle`, left out by default). The outside-oracle rules apply (`AGENTS.md`, `Oracle-change:`).

**L3. A real Carabiner in CI** (part of H8) · M–L · Med · **Tier** 1, with 05
- `lib-carabiner-1.2.0.jar` carries the Carabiner binaries: `Carabiner_Linux_x64`, `Carabiner_Win_x64`, `Carabiner_Mac_arm64_x64` (ran `unzip -l`).
- A job starts two of them, which makes two Link peers. It sets the tempo through one, and checks that the app, connected to the other, follows 120 → 128 and reconnects after a restart. Those are H8 steps 1, 2, 5 and 7.
- Spike first: whether two Link peers find each other on a GitHub runner (multicast). Not checked.
- NEW `laser-show.input.carabiner-integration-test/follows-a-real-link-peer-test` (`^:carabiner`, left out by default). H8 steps 3–4 stay: beats against Live's click, and latency compensation.

## 4. Suggested order of work and dependencies

Ranked as `.agents/skills/next-plan/SKILL.md` §3 says: safety and data loss, then correctness with evidence, UX, performance, polish.

1. **Q1.** The jar that ships is the one place where "ships without something it needs" applies. It's tiny, and 02's Q5 waits on it.
2. **Q2 and Q8**, so the next red run is attributed right and can be read.
3. **Q3**, so the instructions agents read are checked when they change.
4. **Q4**, with 01 for the Enter bug.
5. **Q5**, right after 02's Q3.
6. **M1.** It makes headless proof cheap for every area. 01 and 04 each hand-built one-shot probes for this review.
7. **M3**, then **M2**: two owner decisions.
8. **Q6 and Q7**: with 02 (Save State Debug into an effect first), with 04 (#16, Hello's dead code), and with the owner (prompts, the Gemini review).
9. **M4**'s spike.
10. **L1**, **L2**, **L3**.

**Dependencies on the other areas**
- **Views/UI (01):** Enter cancels the questions on Windows and Linux (#8). A 1000-pixel test window cuts the labels 01 already found (its P2 row). `title_bar.clj:2`'s "preview feature".
- **Events/state (02):** Save State Debug becomes an effect before Q6's ban. 02's routing test comes before Q5. 02's Q5 (logback at INFO) comes after Q1, or it does nothing in the jar.
- **Animation/effects (03):** nothing blocks it. M2 sweeps `EFFECT_FUZZ` nightly.
- **Output pipeline (04):** #16 with Q7. Its 200-seed sweeps run in M2. L2 pairs with its acknowledge plan (the fake DAC answering). The timing half of Stop's bound (#3) is its contract.
- **Input/triggers (05):** confirms 02's choice for `:apply-preset`; L3.

**Candidate plans**

| # | Plan, in one line | Findings | Tier | Effort | Headless | Needs |
|---|---|---|---|---|---|---|
| 1 | Start the jar in CI; exclude slf4j-timbre; logback in the jar | 06 #1, #2 | 0 | S | yes (CI) | – |
| 2 | Trustworthy CI: master runs never cancelled; the macOS suite on every push or a nightly that fires; FX-thread errors fail their own test; window fits the headless screen | 06 #4, #5, #6 | 0 | S | yes | owner: macOS on every push (★) |
| 3 | The docs test on docs-only pushes; `plans_check --strict`; the 8 headers | 06 #7 | 0 | S | yes | owner: status words |
| 4 | Flaky tags: one platform bug to 01, four rebased fixes, a macOS report step | 06 #8 | 0 | S–M | yes | 01 for Enter |
| 5 | Event types must be branches of their domain; delete `event_audit.clj` | 06 #10 | 0 | S | yes | 02 Q3 first |
| 6 | A probe mode for agents (`laser-show.probe`, `:probe`, shared isolation) | 06 #12, #13 | 1 | S–M | yes | – |
| 7 | Nightly 200-seed sweeps; timing as a report | 06 #3 | 1 | M | yes | owner: timing in CI |
| 8 | CI dispatched on the branch before the merge | 06 #5 | 0 | S | yes | owner |
| 9 | `^:windowed` tests under Xvfb on Linux | 06 #9 | 1 | M | partly (Xvfb, untried) | spike |
| 10 | Lint gaps: `resolve` in handlers, `dev/` linted | 06 #11 | 0 | S | yes | 02 (menu.clj) |
| 11 | Dead code and orphaned tooling; the integration suite | 06 #14, #15, #16 | 0 | S | yes | 04 #16; owner (prompts, Gemini) |
| 12 | A release that has been run: smoke each jar, `.deb` launch, plist, manifest | 06 #1, #16 | 1 | M–L | partly (Linux) | owner: signing, plist keys |
| 13 | OpenIDN as an outside receiver in CI | H1 (part) | 1 | L | yes (Linux CI) | 04 |
| 14 | Two real Carabiners in CI | H8 (part) | 1 | M–L | yes if multicast works | 05; spike |

## 5. Needs hardware or a display

Checked against H1–H12 in `plans/2026-11-25-manual-checks.md`; none of these is there:
- `timeline-editor-test/timeline-real-drag-from-browser` on macOS and Windows desktops (windowed only; H2 lists only the grid test). M4 may cover Linux.
- Installing and starting each installer: the MSI on Windows, the unsigned DMG past Gatekeeper on macOS, the DEB on a Linux desktop. Nobody has done it since `a745f92f`; H9 step 4 covers only the Local Network prompt.
- `java -jar` with nothing but the jar, as the README tells users: it starts, it streams to a DAC, and it holds up on G1 rather than the alias's ZGC.
- One windowed start without `-Djavafx.enablePreview=true`, before the flag is deleted (#16; checked headless only).
