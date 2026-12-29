---
name: targeted-ui-testing
description: Use targeted TestFX UI tests while working; the complete UI and unit suites run once on the merged tree, locally and in CI's Linux and Windows jobs on the integration branch, before it goes into master, and on CI after the push. Also how to read a red CI run, and how to show a change to frames with contact sheets.
---

# Targeted UI testing workflow

Use this workflow whenever a change affects JavaFX views, UI event handlers, subscriptions, UI state, CSS, application lifecycle, or an interactive user flow.

## Required order

1. Identify the smallest existing UI test namespace that covers the changed behavior.
2. If no test at any layer covers the behavior, add one at the lowest layer that can see it (AGENTS.md § Testing). A UI test is for what needs the scene graph.
3. During implementation, run only the affected feature namespace (`clj -M:test-ui:win:test-ui-headless --list` shows every UI test grouped by namespace):

   ```powershell
   clj -M:test-ui:win:test-ui-headless -n laser-show.ui-test.<feature>-test
   ```

4. While iterating on one test, run it by part of its name (any substring of `namespace/test-name`, ignoring case; several patterns are OR'ed):

   ```powershell
   clj -M:test-ui:win:test-ui-headless <part-of-test-name>
   ```

   A pattern that matches nothing exits non-zero, so a typo can't pass as "Ran 0 tests".

5. Run the related non-UI unit tests for changed handlers, state, subscriptions, or pure view logic:

   ```powershell
   clj -M:win:test <part-of-test-name>
   ```

6. While you work, run focused tests locally (steps 3–5); a lane never runs the full suites. Whoever integrates runs them once on the merged tree, locally, and CI's Linux and Windows jobs on the integration branch gate the land; its macOS jobs don't (the `integrate` skill). CI runs the UI and unit matrix again after the push (on macOS only the `:os-specific` UI tests on a push; all of them nightly and on a branch run). A red run gets looked at, not re-run (Red CI, below).

Steps 3 to 5 go faster in the checkout's warm JVM, which runs unit and UI tests and reloads what changed: `clj -M:warm -n laser-show.ui-test.<feature>-test [part-of-test-name]` (AGENTS.md § Development Commands). Give `-n`: a name pattern alone first loads every test namespace.

Always include a platform alias (`:win`, `:mac`, `:mac-arm` or `:linux`); without one the tests run against a different JavaFX version than the app ships. Keep `:test-ui-headless` on for UI runs: it uses JavaFX's built-in headless platform, so tests run in the background with no display, no Xvfb and no mouse movement on Windows, macOS and Linux. Drop it only to watch a test in real windows (on macOS that needs Accessibility permission for the terminal/IDE).

## Selection guidance

- Prefer a single test var over a namespace when debugging one workflow.
- Prefer a namespace when several tests cover the same feature area.
- Do not run the complete TestFX suite after every edit unless the change is cross-cutting or the focused test cannot isolate the affected behavior.
- A focused pass isn't the whole check: the full suites still run on the merged tree, locally and in CI's Linux and Windows jobs, before the merge (step 6).

## Test design guidance

- Keep TestFX coverage for real scene-graph behavior: user input, focus, windows, dialogs, visibility, and JavaFX interaction.
- Put pure event-handler, state-transition, selector, and view-model behavior in ordinary unit tests so it can run without JavaFX.
- Give new interactive controls stable JavaFX `:id` values.
- Use the shared helpers in `laser-show.ui-test.testfx`; do not cache JavaFX nodes across renders.
- Put new UI tests in the feature namespace they belong to (or a new `laser-show.ui-test.<feature>-test`), with `(use-fixtures :once fixtures/with-toolkit)` and `(use-fixtures :each fixtures/with-app)` from `laser-show.ui-test.fixtures`, so each test mounts a fresh app and can run on its own.
- Use `KeyCode/SHORTCUT` (Cmd on macOS, Ctrl elsewhere) for shortcut-modifier clicks; never hard-code `KeyCode/CONTROL`.
- Tag a test `^:os-specific` (or its namespace, `(ns ^:os-specific …)`) when its outcome can differ by OS: shortcuts and modifier keys, the clipboard, drag and drop, menus, files and add-on jars, window sizes, text that may be cut off. On a push CI's macOS jobs run only these; the rest run there nightly (`.github/workflows/build-and-test.yml`).
- A state assertion right after an action needs `ui/wait-for!`, not just `ui/sync-fx!`: `sync-fx!` gives the FX thread two short rounds, not time for an event's round trip.
- Wrap state assertions after an interaction in `ui/wait-for!`. When a control accepts or rejects an edit, also re-query its displayed value (`ui/assert-text!`, or `ui/wait-for!` with `ui/selected?`). An unchanged model alone doesn't prove the widget reverted; wait for the refusal or completion first.
- Use `events/write-state!` for fixture setup, not for the edit under test; it bypasses undo, dirty and persistence effects. A direct `state/swap-state!` from the test thread throws while `with-app` runs. `events/flush!` waits for events ahead of its marker, not pending workers or renders. Wait for their observable result separately.
- Failure screenshots are written to `test-results/<ns>/<test>.png`.
- Keep hardware, network discovery, MIDI, OSC, Link, and gamepad services disabled or mocked in UI tests.

### Choosing the regression for a reactive change

Use the [project's reactive state rules](../../../docs/CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app) to choose the smallest test that can see the failure:

- **Control → document:** exercise the native input, not only a prebuilt handler event. For numeric Enter, `ui/fill!` sets text and `ui/submit!` fires the action; assert that the stored value is a number. If it is saved, round-trip that edit and assert the content survives.
- **Callback lifetime:** open A, reuse the editor for B, then press the key or commit the edit. Assert that B changed and A did not. For an asynchronous operation, delay the original result until after replacement/cancellation and assert it cannot overwrite the current state.
- **Subscriptions:** use a real `fx/create-context` and derive successors with `fx/swap-context`. Check a relevant change updates the selector and an unrelated change doesn't repeat expensive work. For a cache-size claim, count view calls on a representative mounted tree as well: one selector in isolation can't reveal eviction across a whole tab.

## Frames

A test checks frames by numbers; a picture shows which laser draws what, and when. A change to `src/laser_show/animation/`, `routing/`, `services/frame_service.clj` or an effect: sheet the cues it touches from the same state on master (a worktree of it, or before you edit) and on your branch with `laser-show.test-support.contact-sheet/cue-sheet!`, into `debug-output/` (gitignored), read both PNGs, and name them in the as-built note, with what changed between them. A sheet is evidence for the reader, not a test. In the app's REPL (the `app-repl` skill; the `:dev` alias puts `test/` on the classpath):

```clojure
(require '[laser-show.test-support.contact-sheet :as contact-sheet])
(contact-sheet/cue-sheet! "debug-output/chase-before.png" [0 0])
(contact-sheet/cue-sheet! "debug-output/chase-after.png" [0 0])
(contact-sheet/cue-sheet! "debug-output/intro.png" [:show id] {:beats [0 1 2 3 4]})
(contact-sheet/cue-sheet! "debug-output/stages.png" [0 0] {:stages [:render :calibrated :sent]})
```

The first sheet is made on master, the second on the branch. Without the app, pass a state, such as a fixture show on its rig: `{:state (laser-show.test-support.rig-shows/open-show "item-zones")}`. A script run with `clojure.main` ends with `(System/exit 0)`: the namespace loads cljfx, which starts JavaFX, and its thread keeps the JVM alive after the PNG is written.

By default each laser that's on gets two rows under the master view, labelled with its name and the stage: `render`, what its preview cell shows (composed and fitted, before its calibration), and `sent`, what the laser is sent (after its calibration and its safety zone). Two rows a laser keep a sheet short. A third stage, `calibrated`, is the frame after its projector effects, as its safety stage gets it. The calibrated and sent rows are the engine's own frames (`projector-frame` in `backend/multi_engine.clj`).

- When a difference shows in the render row, the change is upstream of the engine.
- When only the sent row differs, sheet again with `{:stages [:render :calibrated :sent]}` to find the stage where it starts: in the calibrated row, a projector effect made it; only in the sent row, the safety zone did.
- `{:stages [:sent]}` draws one row per laser. Any subset of the three, in any order, works.

The sheet plays the cue as if no laser showed the test pattern or Identify. The mismatch sheet of `test/laser_show/routing/rig_shows_test.clj` has two rows per laser, then a row per preview cell. Its `composed` row is what the golden compares: the composed frame before the fit guard, not `cue-sheet!`'s render row, which is after it. Its `sent` row is what the laser is sent. A change to the fit guard therefore shows only in its sent row.

## Red CI

- `scripts/ci-failures <run|latest|sha>` (`--watch` waits for the run first; `--no-macos` leaves the macOS jobs out, as the gate does) prints each failed job's step, every `FAIL in` and `ERROR in` block with its decisive frames, the `Ran` lines, the screenshot paths and the artifact names, and keeps the full logs in `test-results/ci/<run>/`. Exit 0 is green, 1 red, 2 still running. Read it instead of piping `gh run view --log-failed` through grep. Each job's state: `gh run view <run> --json jobs -q '.jobs[] | [.name, .status, .conclusion] | @tsv'`.
- A red Linux or Windows job holds the land, and on master it gets fixed before anything else lands. A macOS-only red doesn't: it gets looked at all the same, then fixed or tracked (a plan, or a `:flaky-mac` tag with its reason).
- A failed job's `test-results/` artifact holds its screenshots and its app log (`test-results/logs/<run>.log`), which no longer reaches the job log: `gh run download <run> -n ui-test-results-<platform>-<shard>`, or `-n unit-test-results`.
- `--shard K/4` on the same platform replays a CI shard's test order locally.
- A `WaitForAsyncUtils` "Delayed Exception" usually comes from the test before the one it's reported against.
- Every test's time on every OS and shard: `gh run download <run> -p 'test-times-*'`.
- A Linux x86-64 repro is for results that depend on the architecture (floating point, native libs), not for timing: emulation changes timing rather than reproducing it. It uses the `laser-ci:amd64` image (eclipse-temurin:25, the Clojure CLI, the GTK libs) and the `laser-m2` and `laser-gitlibs` volumes on this Mac. Run it on a `git archive <rev>` copy, never the checkout, and alone on the machine, since an emulated JVM takes several cores:

  ```sh
  docker run --rm --platform linux/amd64 -v <copy>:/w -w /w -v laser-m2:/root/.m2 -v laser-gitlibs:/root/.gitlibs laser-ci:amd64 clojure -M:linux:test:test-ui-headless -n <ns>
  ```

## Completion evidence

When reporting validation, name the focused namespaces or test vars you ran and their results. Whoever integrates also reports the local suites and sweeps it ran, the gate's CI run on the integration branch (its Linux and Windows jobs, and the macOS jobs' state when it landed), and the CI run on master after the push once it finishes. If the full suites haven't run yet, say so, instead of presenting focused results as complete validation. For a change to frames, name the two contact sheets.
