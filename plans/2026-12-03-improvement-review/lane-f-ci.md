# Lane F · CI and tooling

**Status:** Done (2026-12-03)   **Last verified against:** `99958c56`
**Depends on:** none   **Supersedes:** none   **Related findings:** 06 #1, #2, #4, #5, #6, #7, #12, #13; 06 Q1, Q2 (not decision 25's part), Q3 steps 1 and 4, M1

Lane F of the review's six lanes ([00-overview.md](00-overview.md) § 4), on the branch `improvement-review/f-ci`: items 0.2, 0.1, 0.6 and 0.10 of its § 3. Each is a tier-1 brief (planning guide, "How much plan"); the findings and proposals are in [06-testing-build-tooling.md](06-testing-build-tooling.md).

## Start here

- Items, in this order: **0.2** the jar starts in CI, with one logger; **0.1** CI results you can trust, without decision 25's part; **0.6** the docs test on docs-only pushes; **0.10** a one-shot headless probe for agents.
- Done, all four: 0.2 (`b72c2f85`, `c71a43bb`); 0.1 (`793b6988`, `58466051`); 0.6 (`4f951efa`, `ba2f6f50`); 0.10 (`1920a83a`, `4754dae2`, `14d835d3`). Each As built names its tests and results. Nothing was stopped on.
- The integrator's review of the lane is fixed on `improvement-review/f-fixes` ("Review fixes", last). The repro lines cite `426648c2`, from before the lane.
- The integrator owes:
  - the whole UI suite under the new `with-app`: 0.1's "must watch" list;
  - the first CI run: the jar's start (0.2), master's runs no longer cancelled (0.1), the `docs` job on a push with code and on a docs-only one (0.6), and the dev-mode step with the probe tests (0.10). Locally, actionlint passed every changed workflow.
- Where lanes meet:
  - `deps.edn`: `:deps` (beat-carabiner, timbre) and the new `:probe` alias.
  - `test/laser_show/ui_test/fixtures.clj`: `with-app` and `with-toolkit` are rewritten, and lane E's new UI tests mount under them. `with-app` redefines `#'laser-show.app/starter-state` (private, lane A's `app.clj`), so a rename there breaks the fixture.
  - Only this lane touches `build-and-test.yml`, `commit-trailers.yml`, the runner and `.agents/skills/`.
- Follow on from here: 02 Q5 (item 3.2), now that the jar reads `logback.xml`; L1 (item 2.11), the smoke on each OS's jar; decision 25 (macOS on a push) and decision 26 (`plans_check --strict`, the 8 headers).
- No workflow runs locally: each item's "CI owes" says what only a CI run shows.

## 0.2 · Start the shipped jar in CI, with one logger

**Repro at HEAD.**
- `deps.edn:21`: `beat-carabiner 8.0.0` brings `com.fzakaria/slf4j-timbre 0.4.1` and `com.taoensso/timbre 6.7.1` (`clj -Stree -A:mac-arm`), beside logback (`deps.edn:29`).
- A headless probe of `start-test!` on `:mac-arm:dev`: SLF4J warns of two providers, and `ServiceLoader` finds `ch.qos.logback.classic.spi.LogbackServiceProvider` and `com.github.fzakaria.slf4j.timbre.TimbreServiceProvider`. Logback wins there; in the uberjar the merged services file lists timbre first, so `resources/logback.xml` is never read (06 #2).
- `app.clj:17` requires timbre, which `deps.edn` doesn't declare; `app.clj:226-228` sets its levels.
- `build-and-test.yml:275-286` builds and uploads the jar; nothing starts it.

**Files.** `deps.edn`; NEW `test/laser_show/logging_test.clj`; NEW `dev/jar_smoke.clj`; `.github/workflows/build-and-test.yml`.

**Rule to keep.**
- One SLF4J provider, logback's, on every classpath. Timbre stays at 6.7.1, the version beat-carabiner brings, and beat-carabiner keeps logging through it.
- `resources/logback.xml` and `app.clj`'s timbre levels don't change here: 02 Q5 (item 3.2) can follow, now that the jar reads `logback.xml`.
- The smoke runs from disk on the jar's classpath, so it isn't in the jar. It is headless, keeps the rig file and the add-ons folder in a temp folder, starts only what `start-test!` starts, and exits 0, or 1 with the trace.

**Tests.** NEW `laser-show.logging-test/one-slf4j-provider-test`, red first; `dev/jar_smoke.clj` against a local `clj -T:build uber :platform :mac-arm` jar.

**CI owes.** The new step that starts Linux's jar.

### As built
- `b72c2f85` fix(deps): `beat-carabiner` excludes `com.fzakaria/slf4j-timbre`; `com.taoensso/timbre 6.7.1` is declared. `clj -Spath -A:mac-arm` loses only `slf4j-timbre-0.4.1.jar`; `clj -Stree` shows beat-carabiner's timbre as `:use-top`. NEW `laser-show.logging-test/one-slf4j-provider-test`: red first (it found logback's and `TimbreServiceProvider`), then green. `laser-show.input.link-test`, `laser-show.events.timing-handlers-link-test` and the logging test: 49 tests, 0 failures.
- `c71a43bb` ci: NEW `dev/jar_smoke.clj`, and the step "Start the JAR" after the jar's upload, so a jar that fails it can still be downloaded. Beyond the review's checks, it asserts that logback was configured from `logback.xml` (`ConfigurationWatchListUtil/getMainWatchURL`).
  - Against `clj -T:build uber :platform :mac-arm` (built once, its compile JVM headless through `JAVA_TOOL_OPTIONS`), with CI's command: exit 0, from `jar:file:…/laser-show-1.0.0-standalone.jar!/logback.xml`. The jar's merged services file lists logback's provider alone, and `jar_smoke.clj` isn't in the jar.
  - Red: with `slf4j-timbre` put back (`-Sdeps`, on `:mac-arm:test-ui-headless`), exit 1: "SLF4J's providers are [… LogbackServiceProvider … TimbreServiceProvider], not logback's alone".
  - kondo clean on the changed files. `Platform/runLater` in the smoke carries a `:discouraged-java-method` ignore, with its reason: a check from outside the app that only reads the window list.
- Like `java -jar` in `README.md:37`, the step runs without `-Djavafx.enablePreview=true` and `--enable-native-access`, and it started; the JVM printed its restricted-method warning.
- Follows: 02 Q5 (item 3.2), logback at INFO, which now reaches the jar; and L1 (item 2.11), this smoke on each OS's jar in `release.yml`.

## 0.1 · CI results you can trust (not decision 25's part)

**Repro at HEAD.**
- `build-and-test.yml:27-31`: one group per ref and event, `cancel-in-progress: true`. Run 46993607340, the merge `b08e2717`, was cancelled 9 min in by the next push (06 #5). GitHub also cancels a run waiting in a group when a newer one queues (its concurrency docs), so `cancel-in-progress: false` alone still drops the middle one of three quick pushes.
- `:96-99` says the whole suite took about 100 min on macOS. Its macOS shards took 24.8–27.8 min in run 46999844431, and 7.7–10.1 min in 47021315687, after `a65e9343`; Linux's and Windows' 3–4 min (06 #4).
- `ui_test/fixtures.clj:58-72`: `with-app` neither clears nor checks what TestFX caught on the FX thread. TestFX 4.0.18 (`javap`): `WaitForAsyncUtils` installs the default uncaught-exception handler, which queues each exception; `async` and `asyncFx`, which every robot action calls, throw the oldest; `waitForFxEvents` (`ui/sync-fx!`, `testfx.clj:57-60`) doesn't. So the next robot action fails, in whichever test it is (47019268154).
- The headless screen is 1000 × 1000, and the main window opens at (−100, 67), 1200 × 800 (probe). `views/root.clj:272-273` takes its size from `[:config :window]` (`state/domains.clj:291`; the review's `:244` is `[:ui :window]`), read by `state/extractors.clj:81-82`, and no position, so JavaFX centres it. `menu_bar_test.clj:199-207` fits it for one test.

**Files.** `.github/workflows/build-and-test.yml`; `test/laser_show/ui_test/fixtures.clj`; `test/laser_show/ui_test/menu_bar_test.clj`; NEW `test/laser_show/ui_test/fixtures_test.clj`.

**Rule to keep.**
- Which macOS UI tests a push runs stays as it is (decision 25).
- `with-app` never throws: an exception from a fixture ends the whole run (`clojure.test/test-vars` doesn't catch it).
- An FX-thread error is an `:error` of the test it came in, while mounting, running or unmounting; while the app is mounted, with that test's screenshot.
- The fitted size goes into the starter state and its saved baseline (`history/backfill-baseline`, `history.clj:433-438`): `:window` is a saved preference (`history.clj:59-61`), so otherwise every test's show would be unsaved. A test's own `(app/start-test!)` gets it too; a state built from `domains/build-initial-state` doesn't.
- 1000 × 800 is centred at (0, 67): `root.clj` takes no position, and "at 0,0" would need a change in `src/` that the fit doesn't.

**Tests.** NEW `laser-show.ui-test.fixtures-test/main-window-fits-the-headless-screen-test`; NEW `laser-show.ui-test.fixtures-test/fx-thread-exception-fails-its-own-test-test` (a nested `clojure.test/test-vars` of a var that throws on the FX thread, then a clean one); `laser-show.ui-test.menu-bar-test`; a sample: the grid, perform, projectors-layout, timeline-editor, dialogs, zone-groups-tab and rig-strip tests.

**CI owes.** The whole UI suite at 1000 px with FX errors failing their own test (the integrator's full run first); master's runs no longer cancelled.

### As built
- `793b6988` ci: on master the group also names the commit (`github.sha`), with `cancel-in-progress: ${{ github.ref != 'refs/heads/master' }}`. The review's line alone still lets a third push cancel the second's waiting run (GitHub's concurrency docs: "at most one … pending"). The comment quotes 47021315687 and 46999844431 and names decision 25; which tests macOS runs is unchanged. actionlint: clean.
- `58466051` test(ui): `with-app` mounts the starter state `fitted` to `headless-window` (1000 × 800), in the state and in its saved baseline. `app/starter-state` is redefined while it runs, so a test's own `(app/start-test!)` fits too. `menu_bar_test.clj`'s fit is gone.
  - FX errors: checked as the test ends (at `:end-test-var`, still mounted: screenshot) and after `stop!` (reported with the test bound). What was thrown before the mount, or around a namespace, is logged, not dropped, and no longer reaches `cleanupStages`.
  - The check is `ui/sync-fx!` (two rounds) and then a no-op `WaitForAsyncUtils/async`, which throws what TestFX holds; `checkException` would wait five rounds a test.
  - Red first: the window was 1200 × 800 at (−100, 67). The next test's click got the exception thrown before both tests, and the namespace's run then ended in `cleanupStages` with the other one: no summary.
  - Green: `fixtures-test` (2 tests, 7 assertions), `menu-bar-test` (7, 33), and the sample (dialogs, grid, perform, projectors-layout, rig-strip, timeline-editor, zone-groups-tab: 112 tests, 926 assertions; then setup-dialogs and projector-drivers, whose `ui/shown-text` checks read the main window: 38, 178), 0 failures, 0 errors. No FX error came up, and nothing was logged.
- **The integrator's full run must watch:**
  - Every UI test is now 1000 px wide, not 1200. Labels cut off (01 found nine on Vibes) matter only to `ui/shown-text` checks, and those of the main window passed. Tests that build their state from `domains/build-initial-state` (`rig_report_test.clj:40`, `:74`) still mount at 1200 × 800.
  - "Thrown on the FX thread while its app was mounted" or "unmounted" fails a test that passed before: that is a real error, not the fixture's. "Thrown on the FX thread between tests" is only logged: look at it.
  - Each test costs two FX rounds more: compare the shards' times with 47021315687's.
  - Lane E's new UI tests mount under this fixture too.

## 0.6 · The docs test on docs-only pushes (Q3 steps 1 and 4)

**Repro at HEAD.**
- `build-and-test.yml:6-17` ignores a push that changes only `plans/`, `docs/`, `prompts/`, `.agents/`, `.opencode/` or `*.md`: the push of `426648c2` (only `AGENTS.md`) ran only Commit trailers (06 #7).
- `commit-trailers.yml:10-14` runs on every push and PR.
- `docs_test.clj:50-56`: `instruction-files` has no `CONTRIBUTING.md`.

**Files.** `.github/workflows/commit-trailers.yml`; `test/laser_show/docs_test.clj`; `CONTRIBUTING.md`, if the test then finds a broken path in it.

**Rule to keep.** The `trailers` job byte for byte, and no concurrency group in that file (its comment says why). `plans_check --strict` and the 8 plan headers wait for decision 26.

**Tests.** `laser-show.docs-test`, all 5, with `CONTRIBUTING.md` on its list.

**CI owes.** The `docs` job's first runs: on a push with code, and on a docs-only one.

### As built
- `4f951efa` test(docs): `CONTRIBUTING.md` is on `instruction-files`. Nothing in it was broken: `laser-show.docs-test` 5 tests, 0 failures. A path broken on purpose in it then failed `instruction-paths-exist` (`CONTRIBUTING.md:38: docs/F_NOT_THERE.md doesn't exist`), and was put back.
- `ba2f6f50` ci: the `docs` job in `commit-trailers.yml`, set up as `build-and-test.yml` is (Java 25, the pinned Clojure CLI, a cache key of its own), runs `clojure -M:linux:test:test-ui-headless -n laser-show.docs-test`. The `trailers` job is byte for byte as it was. actionlint: clean.
- Left for the integrator:
  - Without `:dev` the docs test skips `docs/PROFILING.md`'s `prof/` calls. The dev-mode step still checks them on a push with code, so a docs-only push that breaks one fails only the next code push. Adding `:dev` to the job's command would close that, at the cost of `:dev`'s jars in its cache.
  - On a push with code the docs test now runs twice: in the dev-mode step and in this job. Once this job has run green, `-n laser-show.docs-test` can leave the dev-mode step, if `:dev` comes here.

## 0.10 · A one-shot headless probe for agents (M1)

**Repro at HEAD.**
- `.agents/skills/app-repl/SKILL.md:24`: one nREPL per worktree, so agents sharing one have no documented way to probe the live app. The review's probes ran `start-test!`, plorer's helpers, `watch!` and a screenshot in one-shot JVMs, passing the isolation by hand (06 #12).
- `test_runner.clj:180-199`: the isolation functions are private, and only its `-main` calls them (`:201-203`), so `clj -X:<platform>:test` (`deps.edn:159-162`) and a REPL's `run-tests` skip them (06 #13).
- `.agents/skills/plorer/helpers.clj:272-284`: `shot!` writes only to `debug-output/`.

**Files.** NEW `test/laser_show/test_support/isolation.clj`; `test/laser_show/test_runner.clj`; `test/laser_show/ui_test/fixtures.clj`; NEW `dev/laser_show/probe.clj`; `deps.edn` (`:probe`); `.agents/skills/app-repl/SKILL.md`; `.agents/skills/plorer/helpers.clj` and `SKILL.md`; NEW `test/laser_show/probe_test.clj`; `build-and-test.yml` (the dev-mode step).

**Rule to keep.**
- The probe isolates before anything reads the rig file or the add-ons folder, starts only what `start-test!` starts, always runs `stop!`, and exits 0, or 1 with the trace.
- A property already set wins: the runner's, or a REPL's `-J-D`. `with-app` clears what it set after each test, so a REPL that runs a UI test keeps its own.
- `shot!` without a folder still writes to `debug-output/`.

**Tests.** NEW `laser-show.probe-test/probe-isolates-the-rig-and-addons-test` and `laser-show.probe-test/probe-exits-1-when-the-script-throws-test`, in CI's dev-mode step like `output-watch-test`; `laser-show.test-runner-test`; `laser-show.docs-test`; the `:probe` alias by hand, exit 0 and 1.

**CI owes.** The dev-mode step with `-n laser-show.probe-test`.

### As built
- `1920a83a` test: NEW `laser-show.test-support.isolation`, with `isolate-rig-file!` and `isolate-addons-dir!` moved from the runner and made public, `isolate!` (the runner's `-main`, the probe) and `isolated` (`with-app`, which clears what it set).
  - A REPL-style run (`clojure.test/run-tests` of a test under `with-app`, no runner): both properties unset before, temp folders during the test, unset after.
  - `laser-show.test-runner-test` green; the fixture, add-ons Settings and menu bar UI tests: 15 tests, 119 assertions, 0 failures. The one error they log is the fixture test's own exception from before its nested tests.
- `4754dae2` feat(dev): NEW `laser-show.probe` and the `:probe` alias. `run-script` returns 0 or 1, so the tests call it in their own JVM; `-main` exits with it. Plorer's `shot!` takes a folder. The dev-mode step runs `-n laser-show.probe-test`; actionlint is clean.
  - Red: with the probe's `isolate!` skipped, the isolation test failed on `~/LaserShowProjects/rig.edn` and `…/addons`. Those are only paths: nothing reads or writes them in test mode, and the folder doesn't exist on this machine.
  - Green: CI's dev-mode command on `:mac-arm` (renderer wiring, output watch, probe and docs tests): 12 tests, 92 assertions. Without `:dev` the probe tests skip: 5 tests with the runner's, 0 failures.
  - By hand, with the skill's example script, `clj -M:mac-arm:dev:test-ui-headless:probe <script>` exited 0. `watch!` saw frames, `:violations []` and `:close-arrived? true`. The screenshot's path was printed, and the PNG shows the main window with A1 playing. A script that throws exited 1, with clojure.main's one-line summary and the trace.
- `14d835d3` docs(agents): the app-repl skill's "A one-shot probe, no REPL", with the macOS and Windows commands, and its description; plorer's `shot!` row, and a pointer to the probe. The docs test with `:dev` was green (in the dev-mode run above).
- Left:
  - The PowerShell command hasn't run: there is no Windows machine here.
  - The probe's window is the app's own 1200 × 800 (no fixture fits it), so a probe that goes fullscreen can meet 47019268154's blit error.
  - `helpers.clj` fails kondo at `:59` (`Platform/runLater`) and `:260` (`Thread/sleep`), as at HEAD; CI doesn't lint `.agents/` (06 Q6 step 3).

## Review fixes

The integrator's read-only review of this lane, fixed on `improvement-review/f-fixes`, off `improvement-review/integration` at `99958c56`. Each finding was re-checked there first.

1. **Med: loading `dev/jar_smoke.clj` ran the smoke** (`:101-103`). `dev/` is on the `:dev` classpath, and a REPL's first refresh loads every namespace there: it would mount a test app over the owner's show, then exit the REPL's JVM.
   - `e18d069f` fix(dev): `-main` runs the smoke. CI calls `clojure.main -i dev/jar_smoke.clj -e '(jar-smoke/-main)'`, and the ns has `^{:clojure.tools.namespace.repl/load false}`. NEW `laser-show.jar-smoke-test/loading-the-jar-smoke-only-defines-test`: red first (the top-level `let`, no metadata), then green.
   - A tools.namespace `refresh` over `dev/`, in a `:mac-arm:dev` JVM: the old file ran the smoke and exited the JVM. The new one returned `:ok`, with no app in test mode, and a `refresh-all` after it didn't load `jar-smoke` again.
   - On a rebuilt `:mac-arm` uberjar of the merged tree, with the new command: exit 0. With `slf4j-timbre-0.4.1.jar` added to its classpath: exit 1, "not logback's alone".
2. `e67ef977` test(ui): the fixtures' messages and docstrings say "uncaught on the FX thread or another thread", since TestFX's handler is the JVM's default one. The private helpers are renamed to match (`take-uncaught!`, `drain-uncaught!`, `log-uncaught!`, `uncaught-report`, `uncaught-fails-the-test`). `fx-thread-exception-fails-its-own-test-test` now also lets a plain thread die uncaught in a nested test, and checks the message.
3. `ee9f8238` ci: `commit-trailers.yml`'s two comments, as the review worded them. The trailers job is byte for byte as it was (`cmp`); actionlint is clean.
4. `069a0c29` test: NEW `laser-show.test-support.isolation-test/isolated-sets-temp-folders-then-clears-them-test` (after a throw too) and `laser-show.test-support.isolation-test/isolated-leaves-a-set-property-alone-test`, with `f-iso-` helpers. Green, and red against two mutants: an `isolated` that doesn't clear (3 failures), and an `isolate-rig-file!` that overrides a set property (2).
5. `75e3aacd` test(ui): `with-app` mounts inside its `try`. A mount that throws is an `:error` of its test, which doesn't run (`skip-unmounted`: test-var reports its test at `:begin-test-var`, before the body, and a throw there stops it). NEW `laser-show.ui-test.fixtures-test/a-mount-that-throws-is-an-error-of-its-test-test`: red first (the throw left the fixture, and no later test ran), then green.
   - `laser-show.ui-test.fixtures-test` 3 tests, 10 assertions; the app lifecycle, add-ons Settings and menu bar tests 27, 238; 0 failures.
6. `30a491d5` docs(agents): the probe's macOS and PowerShell commands set `JAVA_HOME` and `PATH`; each agent names its own script; the PowerShell lines say they haven't run on Windows; the probe's window is the app's own; the REPL section says Windows has no recipe yet. The macOS lines ran as written (exit 0). `laser-show.docs-test` is green with and without `:dev`.
- Not done, and why:
  - The optional move of `headless-window` and `fitted` into test-support, for the probe: its screenshots would then show 1000-px layouts, with labels cut off that a user at 1200 doesn't see (01 found nine on Vibes). The probe keeps the app's default size; the skill says so, with the fullscreen caveat.
  - A Windows recipe for a background REPL: `Start-Process` can't start the ClojureTools module's `clj` function, and the skill's pid check needs the JVM's own pid. Neither can be tried without a Windows machine.
- The rule for handler errors since lane A's catch is the integrator's; nothing here waits on it.
- Second round, on `improvement-review/f-fixes-2` off `c17d003b`: the review of the fixes said merge as is, with three hardening items.
  1. `abe90726` test(ui): after a failed mount, a fixture listed after `with-app` (10 namespaces have one, such as `rig_card_test.clj:50`'s) still sets up and tears down, with no app. What it throws is now a second `:error`, not dropped, and `skip-unmounted`'s docstring says so. NEW `laser-show.ui-test.fixtures-test/a-later-fixture-that-throws-after-a-failed-mount-is-reported-too-test`: red on the old fixture (only the mount's error came), then green. `laser-show.ui-test.rig-card-test`: 8 tests, 0 failures.
  2. `6aceeadf` test: `laser-show.jar-smoke-test` loads the file with `app/start-test!` counting and throwing, and asserts no mount. The old check, test mode, couldn't fail: the smoke's `stop!` turns it off.
     - Planted `(def x (smoke!))` in a scratch copy: the old test passed (the smoke really ran), and the new one failed on "loading it mounted no app".
     - Planted `(defonce _ (-main))`: the JVM exited 1.
  3. `19f79355` ci: the jar's start runs with `-Dclojure.main.report=stderr`, so a file that can't load prints its trace in the job's log, not in a report file the job doesn't upload; the smoke's header shows the same command. Checked without and with the flag on a missing file. The smoke still exits 0 with the new command, on a source classpath. actionlint is clean.
  - At HEAD: `laser-show.ui-test.fixtures-test` 4 tests, 12 assertions; `laser-show.jar-smoke-test` with `laser-show.docs-test` 6, 9; the docs test with `:dev` 5, 5; 0 failures. kondo over `src test` and the two `dev/` scripts is clean.
