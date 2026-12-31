# 10 · Build, CI and tooling

**Read at:** `120e3daba` (`tech-debt-sweep/review`)

## 1. Summary

The area is healthy. The gate's scripts are tested, every workaround I followed has a reason, and most findings from the last three reviews are closed. The debt has one shape: **a rule fixed in one copy while its other copies stay behind**. That has left two real faults. Unit tests tagged `^:os-specific` never run on Windows, although AGENTS.md says every OS runs them. And **Reload Styles** still loads in alphabetical order, the bug fixed in **Reload App Code** on 2026-12-23. The rest is lists of the same names kept in several files, and dev helpers with their own idea of whether the app is running.

Counts: 0 High, 5 Med, 6 Low.

## 2. Findings

### 1. `^:os-specific` unit tests never run on Windows, or on macOS in CI
**Parallel concept · Med** · *Read*

**Sites**
- By tag: `.github/workflows/build-and-test.yml:181`, `:235` (`-i ':os-specific'`, UI tests only)
- By a list of names: `.github/workflows/build-and-test.yml:246` (`-n laser-show.output.addons-test -n laser-show.common.process-priority-test`)
- Tagged unit tests neither one reaches: `test/laser_show/state/cell_file_test.clj:68`, `test/laser_show/input/link_test.clj:296`

**What's there.** Two ways to say "run this on every OS". The tag works only under `:test-ui`, whose runner reads `test/laser_show/ui_test` alone (`deps.edn`, `:test-ui`'s `-d`). Unit tests need their namespace added to line 246 by hand. The full unit suite runs on Ubuntu only.

**What it costs.** AGENTS.md § Testing says a tagged test runs on every OS on each push. For these two it doesn't:
- `saving-never-replaces-a-name-in-another-case-test` guards a user's file on a file system that ignores case. CI runs it only on Linux, where case counts, so it can't catch what it is for.
- `the-real-carabiner-answers-the-beat-query-test` has a Windows branch in its fixture (`test/laser_show/input/fixtures.clj:301`, `.exe`) that no gate runs.

`eb297df3e` (2026-12-28) had to extend the list by hand for the Windows priority test.

**Fix.** Tag `addons-test` and `process-priority-test` `^:os-specific` at namespace level, which the runner's `tag-filter` already reads. Replace the two `-n`s on line 246 with `-i :os-specific`. A new tagged unit test then needs no CI edit. The cost: `-n` loads one namespace, while `-i` loads every unit test namespace, once per OS (time not measured). If that is too slow, keep the list, add the two missing namespaces, and correct AGENTS.md.

**Size and risk.** 3 files, S. The risk is that one of the two fails on Windows the first time: that is a finding, not a regression. Held by a branch run of `build-and-test.yml`.

**Tried to refute.** The integrator's local gate runs the whole unit suite, so macOS is covered by hand when they are on a Mac. Windows never is. The nightly's sweeps and timing jobs are Linux only.

### 2. Reload Styles loads in alphabetical order, so a theme edit misses half the stylesheets
**Parallel concept · Med** · *Ran* (a script that compares the reload order with the `ns` forms; the app wasn't started)

**Sites**
- `src/laser_show/css/reload.clj:9-18`, `:27-29`: `sort`, then `require :reload`
- `src/laser_show/dev/reload.clj:29-46`: a `tools.namespace` dependency graph and `topo-sort`
- `test/laser_show/warm_runner.clj:67-82`: its own graph and transitive dependents, then unload
- `dev/user.clj:45-61`: a third search for the CSS namespaces

**What's there.** Three reloaders, three answers to "in what order, and what depends on this".

**What it costs.** 11 of the 21 CSS namespaces load before `laser-show.css.theme`, which they require. Edit a colour in `theme.clj`, choose Help > Reload Styles, and those 11 rebuild from the old colour. A second reload fixes it. `dev/user.clj`'s docstring for `reload-styles!` promises exactly this case ("as after editing a colour another style derives from"). `2666ae1a5` fixed the same fault in `dev/reload.clj` and left this copy.

**Root cause.** The order isn't a shared function.

**Fix.** Have `reload-all-styles!` order its namespaces with `dev/reload.clj`'s `dependency-graph` and `in-dependency-order`, made public, and report failed namespaces as it does. Keep the two menu items: a style reload must not ask for a restart. In `warm_runner.clj`, replace `dependents` and `with-dependents` with `clojure.tools.namespace.dependency`, but leave its unloading and its file stamps, which a test JVM needs and a running app can't use.

**Size and risk.** 3 files, S; dev only. Held by `dev/reload_test.clj` (add the CSS order as a row) and `warm_runner_test.clj`.

**Tried to refute.** Looked for a second pass or a watch that would hide it: `:dev/reloaded` only bumps the render trigger.

### 3. Five JVM properties keep a run off the user's files, and each caller sets a different few
**Parallel concept · Med** · *Read*

**Sites**
- The overrides: `src/laser_show/common/app_dirs.clj` (`laser-show.app-dir`), `src/laser_show/state/persistent.clj:41`, `src/laser_show/state/recent_file.clj:29`, `src/laser_show/state/settings_file.clj:29`, `src/laser_show/output/addons.clj:42`
- The callers: `test/laser_show/test_support/isolation.clj:26-31` (all five), `dev/jar_smoke.clj:26-32` (three), `.agents/skills/app-repl/SKILL.md:33`, `:44` (two), `scripts/launcher-smoke:38` (`app-dir` alone)

**What's there.** `laser-show.app-dir` (2026-12-13) moves every file at once. The rig, recent-shows and settings properties each move one file that already lives in that folder.

**What it costs.** The app-repl recipe says its two properties keep everything from the owner "even by a mistaken `start!`". They don't: `start!` (`src/laser_show/app.clj:239`) would read the owner's `settings.edn` and `recent.edn` and reopen the owner's last show. The recipe also names a folder the app no longer uses (`~/LaserShowProjects/rig.edn`). Each new file so far has needed another property and another row in `isolation.clj`.

**Fix.** Make `app-dir` the one switch. Delete `rig-file`, `recent-file` and `settings-file`, and have `isolate!`, the jar smoke and the skill set `app-dir` only. Keep `addons-dir`: `docs/OUTPUT_DRIVERS.md` § 4.5 offers it to add-on authors. If the owner wants less, correcting the skill's recipe alone is worth doing today.

**Size and risk.** About 12 files with tests, M. The risk is a test that relies on an unset `app-dir`. Held by `isolation_test`, `probe_test`, `settings_file_test`, `rig_store_test`, `jar_smoke_test`.

**Tried to refute.** The jar smoke leaks nothing today: `start-test!` reads no rig, recent or settings file unless its state names one. The fault is in the REPL recipe and in the upkeep.

### 4. `dev/user.clj` keeps its own "is the app started" flag
**Jank · Med** · *Read*

**Sites.** `dev/user.clj:10` (`!app-started?`), read at `:15`, `:33`, `:69`, `:104`, `:159`. The real answer is private: `src/laser_show/app.clj:56` (`*app`), which `dev/laser_show/output_watch.clj:36` reaches through `@@#'app/*app`.

**What it costs.** After `(laser-show.app/start-test!)`, the start AGENTS.md tells agents to use, `(stop)` prints "Stopped." and stops nothing, and `reload-styles!`, `watch-styles!` and `save-state-debug!` refuse. After the window is closed, `(start)` says the app is already running. `.agents/skills/app-repl/SKILL.md:151-152` documents this as traps, with a call to make instead. The next trap, `:153`, is now false: `start!` does stop a mounted app first.

**Root cause.** `app.clj` has `test-mode?` but no public `running?`.

**Fix.** Add `laser-show.app/running?`. `user.clj` and `output_watch.clj` ask it; delete the flag and the three traps.

**Size and risk.** 4 files, S; dev only. `output_watch_test.clj:31-39` redefines `#'app/*app` and would redefine `running?` instead.

### 5. "What is the safety stage" is written out in six places, and the copies disagree
**Parallel concept · Med** · *Ran* (matched each list against the test files)

**Sites**
- `AGENTS.md:143`, the rule itself
- `scripts/check-trailers:58-77`, one pattern and eleven per-file patterns
- `.agents/skills/verify-safety-stage/SKILL.md:98-101` (`Covers:`)
- `scripts/test_pyramid.edn:128-145` (`:dont-flag`)
- `.agents/skills/rare-failure-audit/candidates.clj:24` (`dont-flag`)
- `scripts/callgraph.edn:34` (`:keep-public`)

**What it costs.** `check-trailers` matches 18 test files as safety stage. Of the 14 that are test namespaces, `test_pyramid.edn` names 5. Missing are `safety-frame-test`, `frame-rules-frame-test`, `calibration-dark-test`, `not-a-frame-dark-test`, `test-pattern-test`, `test-pattern-pin-test`, `test-pattern-ceiling-test` and the two `safety-editor-test`s, so `clj -M:test-pyramid tests` can rank them as tests to replace, with no flag. `candidates.clj` misses `test-pattern-ceiling-test` and the `safety-editor-test`s. Four commits on 2026-12-23 (`a2d4e581d`, `9a654b361`, `4a9353047`, `73564d66d`) changed `check-trailers` and AGENTS.md together; none touched the two audit lists.

**Fix.** Give the audits the pattern `check-trailers` already uses for tests (`safety|frame_rules|test_pattern|_dark_test` in the file name): `:dont-flag` takes a `:test-files` pattern in place of its five namespace rows, and `candidates.clj` uses the same one. Leave the other copies apart. `Covers:` says what the model describes, which is a different question, and AGENTS.md has to be readable prose.

**Size and risk.** 3 files, S. It only adds protection, and changes no safety-stage file, limit or test. Held by `scripts/test_pyramid_test.clj`.

### 6. The same CI setup is pasted eight times
**Reuse · Low** · *Ran* (counts)

**Sites.** Java, Clojure CLI and the Maven cache: `build-and-test.yml:48`, `:208`, `:307`; `commit-trailers.yml:54`; `nightly.yml:61`, `:112`; `release.yml:35`, `:121`. About 20 lines each.

**What it costs.** The JDK 27 move (`0cc2d9d1b`) edited all four workflows, and so does each action bump. `'27'` is written 10 times and the CLI version 7. `release.yml:16` already has an `env` for both, which its own matrix (`:91`, `:96`, `:106`) then repeats.

**Fix.** A local composite action, `.github/actions/setup/action.yml`, with inputs `cache-key` and `java` (default 27). Checkout stays in each job, since a local action needs it first. Intel macOS passes `java: '25'`.

**Size and risk.** 5 files, S to M, about 120 lines fewer. Keep the per-job cache keys: `build-and-test.yml:59` explains why one shared key failed. Held by one branch run of each workflow; `commit-trailers.yml` can't be dispatched, so its first run is the push.

### 7. The uberjar is built under a fake X server, though everything else uses headless JavaFX
**Jank · Low** · *Read*

**Sites.** `.github/workflows/build-and-test.yml:357`, `.github/workflows/release.yml:157-165` (an `if` on the OS); the cause is `build.clj`'s `compile-clj` call, which passes no `:java-opts`.

**What's there.** Compiling `laser-show.app` starts JavaFX, which wants a display. Xvfb dates from 2025-12-27 (`34c6ec103`, "maybe this will fix builds?"), before the headless platform came into use.

**Fix.** Pass `:java-opts` to `b/compile-clj` (tools.build 0.10.6 accepts it) with the preview flag and the three headless flags that `:reflection` uses. Delete `xvfb-run` in both workflows and the `if`. A Linux build then also works on a machine with no display.

**Size and risk.** 3 files, S. Unproved until a Linux run. Good evidence: CI's reflection step already loads every `src/` namespace but two, `laser-show.app` included, headless on the same runner with no Xvfb. Held by "Start the JAR".

### 8. The two plan scripts share their logic by copying it
**Reuse · Low** · *Ran* (`plan_links.clj --check`)

**Sites.** `.agents/skills/next-plan/plan_links.clj:8-16`, `:60-68`, `:83-101` and `.agents/skills/next-plan/plans_check.clj:14-21`, `:88-116`: `git-result`, `git`, `deletions`, `names-doc?`, and `deleted-by` / `deleted-in`.

**Root cause.** Both run at load and end in `System/exit`, so neither can be required by the other or by a test. `plans_check.clj` has already had a wrong-entry-doc bug (`8b3d3b79c`), and `plan_links.clj` rewrites files.

**It also shows a gap.** `/doc-audit` (`.opencode/commands/doc-audit.md:19`) says the docs test catches links to deleted plans in `src/`, `test/` and `dev/`. Since `79eacf268` that test reads only `src/` and `test/`, and nothing in CI checks the rest. `plan_links.clj --check` finds 32 links to pin and 5 to fix by hand.

**Fix.** Put the shared functions in one namespace beside them, give each script a `-main`, and correct the doc-audit sentence. A test for `plan_links` earns its place, since it edits files.

**Size and risk.** 4 files, S; no app code.

### 9. The list of pure folders is kept three times, and `status/` is missing from one
**Parallel concept · Low** · *Read*

**Sites.** `.clj-kondo/config.edn:163` (`pure-code`, 8 folders), `:166` (`handler-free`: the same without `status`, plus views, css and subs), `test/laser_show/or_defaults_test.clj:17-18` (4 folders).

**What it costs.** `status/` was added to `pure-code` on 2026-12-14 (`d1f50c93d`), a week after `handler-free` was written. A `status/` namespace can therefore require an event handler with no lint error. None does today.

**Fix.** Add `status` to `handler-free`. Leave the three lists apart: kondo's patterns can't refer to each other, and the `or` test's shorter list is the owner's scope for that rule.

**Size and risk.** One word, S. Held by the lint run.

### 10. The UI walk's saved-show check reads EDN and the timeline model again, in Python
**Architecture · Low** · *Read*

**Sites.** `.agents/skills/ui-walk/results.py:196-388` (about 190 lines: an EDN reader, then tracks, clips, takes, loop, timecode and automation), fed by `.agents/skills/ui-walk/app.clj` (`dump!`).

**What it costs.** AGENTS.md lets anyone change a saved format outright. Renaming `:timeline/start` or `:take-id` would leave this check printing "0 clips" or failing, and no test covers it. An agent reads its output to decide whether a walk's "done" is true.

**Fix.** Have `app.clj` write the comparison, using `laser-show.timeline.*` for tracks and clips, and have `results.py` print it. That deletes the EDN reader. Do it the next time the timeline's format changes, not before: the skill is a day old and works.

**Size and risk.** 2 files, M.

### 11. Leftovers
**Jank · Low** · *Ran* (grep)

- `scripts/count-loc.sh`: no doc, skill, script or workflow names it. Delete it, or name it where it is used.
- `.gitignore`: `/backend/build/`, `/frontend/node_modules/`, `/legacy/` and `/cljfx cljfx 1.10.6 examples/` are from other projects or branches.
- `test/laser_show/docs_test.clj:23`: `"prompts"` is still a root; the folder went in `d2fd18985`.
- `rare-failure-audit/candidates.clj:84` repeats `read-times` from `scripts/test_pyramid.clj:122`. Two small readers of one file format; join them only if `candidates.clj` moves to `scripts/`.

**Still open from earlier reviews**
- `2026-12-22` 06 #12: dev code ships in the jar (`src/laser_show/input/djlink_sim.clj`, `src/laser_show/dev/reload.clj`).
- `2026-12-03` 06 #16: the JavaFX preview flags are repeated in 8 `deps.edn` aliases. Moving them to the four platform aliases would halve that, but `build.clj`'s `release-java-options` reads `:laser-show` alone and would have to join the two. Low value.

## 3. Looked at and left alone

- **The idn-mock-receiver sha in four aliases:** an outside oracle, and a test checks they agree.
- **JavaFX's version 24 times in `deps.edn`:** `deps.edn` has no variables, and a bump is one find and replace.
- **`:test-timing` separate from `:test`:** it stays on the native platform on purpose.
- **Three kondo runs instead of one:** kondo gives the namespace `user` the settings of whichever file it read first. A real limit of the tool.
- **`dev/cljfx/dev/help.clj`, a 538-line copy of a library file:** the jar's version can't load on JavaFX 28.
- **`.agents/` linted by two workflows:** `build-and-test` skips pushes that change only `.agents/`.
- **`:flaky-*` skips with no tagged test:** the documented way to track a macOS-only red.
- **`ci-failures` reading `paths-ignore` out of the YAML with `sed`:** it keeps one list, and its test covers it.
- **Eight separate script-test steps in the lint job, and four copies of a six-line `run`:** each failure shows by name. A wrapper would hide that.
- **Platform detection in `sweep-walks` and `warm_tests.clj`:** two languages, a few lines each, and neither can load the app.
- **`jar_smoke.clj`'s own waits and FX helper:** it runs against the jar, which has no test code.
- **`example_import.clj`, `quickfx_import.clj`, `builtin_show.clj`:** changed in the last two weeks, and `SOURCES.md` cites the first two as the record of how the examples were made. Running `import!` again without `add-keyboard!` after it would drop the keyboard cues from four pages; `SOURCES.md` gives the order.
- **`walks.py`'s own search for benchmarks beside `test_support/machine.clj`:** one looks for named scripts before starting, the other reports busy JVMs after.
- **`check-trailers`, `lanes`, `tlc.clj`, `callgraph.clj`, `launcher-smoke`, `release-notes`:** sound.

## 4. For other areas

- **State and files:** finding 3's fix is mostly in `state/persistent.clj`, `state/recent_file.clj` and `state/settings_file.clj`, whose `default-path` functions are the same six lines three times.
- **Common helpers:** a recursive folder delete is written in `src/laser_show/services/export.clj:223` and `src/laser_show/rekordbox/onelibrary.clj:208`, and again in `scripts/tlc.clj:232`, `dev/laser_show/quickfx_import.clj:51` and `test/laser_show/test_support/files.clj:12`. Only the two in `src/` could share one.
- **Tests:** "is this a Mac" is worked out by hand in five UI test files (`grid_test.clj:256`, `cue_chain_list_test.clj:111`, `compact_editors_test.clj:75`, `keyframe_lane.clj:67`, `timeline_editor_test.clj:1283`), beside `ui_test/testfx.clj:386`.

## 5. Not read

- The bodies of `scripts/lanes_test.sh`, `check_trailers_test.sh`, `ci_failures_test.sh`, `callgraph_test.clj`, `tlc_test.clj` and `test_pyramid_test.clj`, beyond their setup and runners.
- `scripts/stroke_fonts.clj`, `dev/cljfx/dev/help.clj`, `ui-walk/hands.ts`, the replays, `verify-safety-stage/replay.clj` and the TLA+ models.
- `packaging/`, the licence files, and `INSTALL.md`, `QUICKSTART.md`, `CONTRIBUTING.md` and `README.md` beyond grep.
- Nothing was built, and no suite or workflow was run.
