---
name: targeted-ui-testing
description: Use targeted TestFX UI tests while working; the complete UI and unit suites run once locally on the merged tree before it goes into master, and on CI after the push. Also how to show a change to frames with contact sheets.
---

# Targeted UI testing workflow

Use this workflow whenever a change affects JavaFX views, UI event handlers, subscriptions, UI state, CSS, application lifecycle, or an interactive user flow.

## Required order

1. Identify the smallest existing UI test namespace that covers the changed behavior.
2. If the behavior has no regression test, add one before relying on the broader suite.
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

6. While you work, run focused tests locally (steps 3–5). Whoever integrates runs the full suites once on the merged tree before it goes into master, and CI runs the UI and unit matrix after the push (on macOS only the `:os-specific` UI tests; all of them nightly); a red run gets looked at, not re-run:

   ```powershell
   clj -M:test-ui:win:test-ui-headless
   clj -M:win:test
   ```

Always include a platform alias (`:win`, `:mac`, `:mac-arm` or `:linux`); without one the tests run against a different JavaFX version than the app ships. Keep `:test-ui-headless` on for UI runs: it uses JavaFX's built-in headless platform, so tests run in the background with no display, no Xvfb and no mouse movement on Windows, macOS and Linux. Drop it only to watch a test in real windows (on macOS that needs Accessibility permission for the terminal/IDE).

## Selection guidance

- Prefer a single test var over a namespace when debugging one workflow.
- Prefer a namespace when several tests cover the same feature area.
- Do not run the complete TestFX suite after every edit unless the change is cross-cutting or the focused test cannot isolate the affected behavior.
- A focused pass isn't the whole check: the full suites still run on the merged tree before the merge (step 6).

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

A test checks frames by numbers; a picture shows which laser draws what, and when. A change to `src/laser_show/animation/`, `routing/`, `services/frame_service.clj` or an effect: sheet a cue before (on master) and after with `laser-show.test-support.contact-sheet/cue-sheet!` (its docstring says how), read both PNGs, and name them in the as-built note, with what changed between them. A sheet is evidence for the reader, not a test.

By default each laser that's on gets two rows under the master view, labelled with its name and the stage: `render`, what its preview cell shows (composed and fitted, before its calibration), and `sent`, what the laser is sent (after its calibration and its safety zone). Two rows a laser keep a sheet short. A third stage, `calibrated`, is the frame after its projector effects, as its safety stage gets it. The calibrated and sent rows are the engine's own frames (`projector-frame` in `backend/multi_engine.clj`).

- When a difference shows in the render row, the change is upstream of the engine.
- When only the sent row differs, sheet again with `{:stages [:render :calibrated :sent]}` to find the stage where it starts: in the calibrated row, a projector effect made it; only in the sent row, the safety zone did.
- `{:stages [:sent]}` draws one row per laser. Any subset of the three, in any order, works.

The sheet plays the cue as if no laser showed the test pattern or Identify. The mismatch sheet of `test/laser_show/routing/legacy_shows_test.clj` has two rows per laser, then a row per preview cell. Its `composed` row is what the golden compares: the composed frame before the fit guard, not `cue-sheet!`'s render row, which is after it. Its `sent` row is what the laser is sent. A change to the fit guard therefore shows only in its sent row.

`LASER_SHOW_VISUAL=1 clj -M:test-ui:<platform>:test-ui-headless timeline-screenshot` writes the timeline tour (`test/laser_show/ui_test/timeline_visual_test.clj`) to `test-output/timeline/`; it asserts nothing. In PowerShell, set `$env:LASER_SHOW_VISUAL = "1"` first.

## Completion evidence

When reporting validation, name the focused namespaces or test vars you ran and their results. Whoever integrates also reports the one local run of the full suites on the merged tree, and the CI run on master after the push once it finishes. If the full suites haven't run yet, say so, instead of presenting focused results as complete validation. For a change to frames, name the two contact sheets.
