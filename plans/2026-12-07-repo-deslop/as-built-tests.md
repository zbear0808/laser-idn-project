# As built: lane tests (`repo-deslop/tests`)

Forked from `repo-deslop/integration` at `fdf46b50`. Report: `06-tests.md` § 5 B1–B3.

## Commits

| Commit | What |
|---|---|
| `aae220ca` refactor(tests): deslop B1, the UI kit | `fixtures/with-input-mapper`; NEW `ui-test.show-lock` (`notice-id`, `lock!`, `refused!`, `attempt!`); in testfx `fire-mouse-at!`, `fire-slider-track!`, `click-slider-track!`, `fill-node!`, `ticked`, `color-hex`, `background-fill`, `fill-hex`; `fire-drag!` fires through `fire-mouse-at!`; `modifier-click!` and `drag-node!` deleted |
| `b0e46f28` refactor(tests): deslop B2, temp folders and allocation counts | NEW `test-support.files` (`temp-dir!`, `delete-tree!`, `with-temp-dir`), moved out of `output.jar-builder`; NEW `test-support.alloc` (`counts-allocations?`, `allocated-bytes`) |
| `0efcbdfd` refactor(tests): deslop B3, small slop | § 3.4, § 3.5's `with-clean-positions`, the two sleeps, NEW `test-support.points/finite-point?` |
| `b94c0318` refactor(tests): source-comments' docstring-cut drops its unused argument (D1) | the one `:unused-binding` warning in my files |

## Tests (all green, mac-arm)

- B1, UI headless: zones, vibes, perform, zone-patterns, zone-groups-tab, rig-strip, step-grid, calibration-editor, modulator-editor, preset-param-editor, grid, main-window, trigger-editor, settings, item-effects (195 tests, 1555 assertions); now-playing and projectors-layout, which also use `fire-drag!` (13 tests).
- B2, unit: addons, rekordbox onelibrary/read/pdb/xml, rig-store, persistent, menu-system-handlers, menu-file-handlers, events core, scorecard, rotation, watchdog, sample-format, frame-profiler, hello, contact-sheet, serialization, recent-file, app-startup, projector-handlers, isolation (394 tests, 14825 assertions). UI: rig-report, addons-settings, app-lifecycle, projector-drivers (48 tests).
- B3, unit: trigger-walk and recording-walk (default seeds), shows, fit-guard, history-walk, engine-fuzz, takes, model, contact-sheet, worker, generators, effects-coverage, zone-maps, views.tabs.zones, events core, djlink, child-context-retention (230 tests, 37744 assertions). UI: timeline-record, now-playing (25 tests). `laser-show.comments-test` (9 tests).
- `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings.

The full suites haven't run: that's the integrator's gate.

## Deviations, and what I left

- **`ticked` isn't `ui/selected?`**, as § 3.2 #2 suggested. `ticked` reads the first visible match and gives nil when none shows, and `selected?` gives false when nothing matches, so `(false? (ticked …))` would pass on a missing box. It's `ui/ticked` instead, with zone-patterns' CheckBox-or-ToggleButton body.
- `show-lock/attempt!` returns the notice id (rig-strip's version) everywhere. The other four returned `true`. No caller reads it except through `is`, and both are truthy.
- **`fire-slider-track!`** is new beside `click-slider-track!`: modulator-editor fires pressed, dragged and released on the track one at a time.
- **`bytes-per-call` stays in `scorecard_test`.** It reads that file's `warm-up` and `measured`, and nothing else calls it. frame-profiler and hello keep their own loops and use `alloc/counts-allocations?` and `alloc/allocated-bytes`.
- **§ 3.2 #7 (the `mouse`/`touch` builders) isn't merged.** The two differ in position (60 and 10), in both button flags, in `:popup?` and in the touch shape. A shared builder would need every one of those as an option, and each file would still keep a wrapper.
- **`views/harness.clj` `ran-types` stays.** `plans/2026-12-04-tech-debt/12-view-components.md:107` names it as the tool for P5's render-count pins.
- The alias for `test-support.files` is `test-files`, because `menu_file_handlers_test` already uses `files` for `events.handlers.files`.
- `onelibrary-fixture/delete-tree!` used to throw when a delete failed. It now goes through `test-files/delete-tree!`, which is best effort (jar-builder's). No test checks the deletion.
- worker-test now waits for `TIMED_WAITING` only, which is `awaitTermination` with a timeout, and asserts it. That is one new `is`.
- `test_support/starter.clj` `create-starter-effects` stays public (D7). `zone_maps_handlers_test` `due` is left for the owner to decide (§ 3.3). `show_lock_test.clj:230` is tech-debt/10's.
- In `core_test` and `projector_handlers_test` I changed only the temp-dir lines, plus `core_test`'s broadcast-address default.

## Requests for other lanes

**Lane safety** (`test/laser_show/ui_test/safety_editor_test.clj:39-48`). The signature is `(ui/fire-mouse-at! node event-type x y)`. It takes node-local (x, y) and fires a primary-button MouseEvent with the button down on all but MOUSE_RELEASED: the same flags as `mouse-event!`. It runs on the FX thread (inline when already on it) and doesn't sync. Exact change:
- delete `mouse-event!` (`:39-47`)
- `:52` `(ui/on-fx-thread #(mouse-event! node event-type x y))` → `(ui/fire-mouse-at! node event-type x y)`
- `:130` `(mouse-event! canvas MouseEvent/MOUSE_PRESSED (px 0.8) (py 0.0))` → `(ui/fire-mouse-at! canvas MouseEvent/MOUSE_PRESSED (px 0.8) (py 0.0))`
- then drop the imports kondo reports unused (`MouseButton`, perhaps `Event`)
