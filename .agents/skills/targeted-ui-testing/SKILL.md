---
name: targeted-ui-testing
description: Which TestFX UI tests to run and write while working on views, UI handlers, subscriptions, UI state or CSS; how to read a red CI run; and how to show a change to frames with contact sheets.
---

# Targeted UI testing workflow

For a change to views, UI event handlers, subscriptions, UI state, CSS, the app's lifecycle or a user flow. Which layer a test goes in: AGENTS.md § Testing.

While you work, run only the affected UI test namespace or var (find it with `--list`) and the related unit tests; full suites run at integration (the `integrate` skill).

```sh
clj -M:warm -n laser-show.ui-test.<feature>-test [part-of-test-name]   # unit tests too, in a JVM that stays up and reloads what changed: the one to use while you edit
clj -M:test-ui:<platform>:test-ui-headless -n laser-show.ui-test.<feature>-test   # the same in a fresh JVM
clj -M:test-ui:<platform>:test-ui-headless <part-of-test-name>   # substring, any case; several are OR'ed; no match exits non-zero
clj -M:<platform>:test <part-of-test-name>
```

## Test design guidance

- Give new interactive controls stable JavaFX `:id` values.
- Use the shared helpers in `laser-show.ui-test.testfx`; do not cache JavaFX nodes across renders.
- Put new UI tests in the feature namespace they belong to (or a new `laser-show.ui-test.<feature>-test`), with `(use-fixtures :once fixtures/with-toolkit)` and `(use-fixtures :each fixtures/with-app)` from `laser-show.ui-test.fixtures`, so each test mounts a fresh app and can run on its own.
- Use `KeyCode/SHORTCUT` (Cmd on macOS, Ctrl elsewhere) for shortcut-modifier clicks; never hard-code `KeyCode/CONTROL`.
- Tag a test or namespace `^:os-specific` when its outcome can differ by OS (also add-on jars and text that may be cut off; the rest of the list is in AGENTS.md). On a push CI's macOS jobs run only these (`.github/workflows/build-and-test.yml`).
- Wrap each state assertion after an interaction in `ui/wait-for!`; `ui/sync-fx!` gives only two FX rounds, not an event's round trip. When a control accepts or rejects an edit, wait for that, then re-query its displayed value (`ui/assert-text!`, or `ui/selected?`): an unchanged model doesn't prove the widget reverted.
- Use `events/write-state!` for fixture setup, not for the edit under test; it bypasses undo, dirty and persistence effects. A direct `state/swap-state!` from the test thread throws while `with-app` runs. `events/flush!` waits for events ahead of its marker, not pending workers or renders. Wait for their observable result separately.
- Failure screenshots: `test-results/<ns>/<test>.png`.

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
- A failed job's artifact holds its screenshots and app log (not in the job log): `gh run download <run> -n ui-test-results-<platform>-<shard>`, or `-n unit-test-results`.
- `--shard K/4` on the same platform replays a CI shard's test order locally.
- A `WaitForAsyncUtils` "Delayed Exception" usually comes from the test before the one it's reported against.
- Every test's time on every OS and shard: `gh run download <run> -p 'test-times-*'`.
- A Linux x86-64 repro is for results that depend on the architecture (floating point, native libs), not for timing: emulation changes timing rather than reproducing it. It uses the `laser-ci:amd64` image (eclipse-temurin:25, the Clojure CLI, the GTK libs) and the `laser-m2` and `laser-gitlibs` volumes on this Mac. Run it on a `git archive <rev>` copy, never the checkout, and alone on the machine, since an emulated JVM takes several cores:

  ```sh
  docker run --rm --platform linux/amd64 -v <copy>:/w -w /w -v laser-m2:/root/.m2 -v laser-gitlibs:/root/.gitlibs laser-ci:amd64 clojure -M:linux:test:test-ui-headless -n <ns>
  ```

## Completion evidence

Name the focused tests you ran and their results, and say the full suites haven't run if they haven't. The integrator also reports the local suites and sweeps, the branch CI run (Linux, Windows, and macOS state at landing) and master's run. For a change to frames, name the two contact sheets.
