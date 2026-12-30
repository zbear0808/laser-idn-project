# Built: ui-editors

**Status:** Done, not merged (2026-12-30)   **Branch:** `test-audit-review/ui-editors`, 15 commits and this note on `73e58b915`, tests only

**Gone:** 69 tests, and 6 more cut down and renamed. UI tests 1,777 lines out, 204 in; unit tests 49 out, 259 in. Net 1,363 lines out of 48 files.
**Tags:** 29 tests leave macOS's push run (`5ee93b9f4`).

## Rows and fixes, each red once on its break, `src/` put back
| Where | Red on |
|---|---|
| `projectors-test/a-lasers-inspector-controls-…` | clamp control not made; Remove and + Add Effect sending another event |
| `perform-test/estop-dims-every-pad-and-says-so` | the dimmed class gone |
| `timeline-editor-test/transport-tooltips-…` | ▶ off while BLACKOUT holds (a rule newer than the audit) |
| `canvas-input-test/an-envelope-lanes-menu` | Clear sending Simplify; Shape without its beat |
| `keyframe-modulator-panel-test`, two tables | Normalize for the wrong driver; Edge and Loop sending another setting |
| `now-playing-test`, two | the seek bar left on; the nudges shown for timecode |
| `show-sync-test`, `show-table-test`, `step-grid-desc-test`, `title-bar-help-test`, `applied-controls-test` (In order), `modulator-param-control-test` (no Restart on), `confirm-test` (Try again), `zones-desc-test` (the chip's tooltip, clash 1) | the button or item sending, showing or saying another thing |
| `marker-test/a-new-curve-starts-…` | waves and keyframes ignored |
| the handler's keyframes in seconds (01 F2) | 60 BPM passed for the show's |
| `automation-test`, `a-shape-is-of-the-selection-…` | Insert Sine drawn flat |
| `picking-and-editing-poses` | the menu's beat ignored |
| `shape-and-delete-many`, `add-on-the-curve-…`, `a-note-becomes-a-clip-…` | always the first keyframe; 25.25 stored; `:muted?`, then `:take-id`, dropped |
| `input-test/tempo-followed-…` | MIDI Clock left out |
| `preview`, `shows-tab`, `compact-editors` (UI) | another event; no invalid class; a lane 80 px taller |
| `interp-sets-every-…`, `the-radial-driver-…` (UI) | Interp never showing its shape; Normalize sending another event |
| `rig-report`, one line moved from a cut test | the pin menu taking the focus |
| Flushes: `safety-editor`, `rig-strip`, `zone-groups-tab`, `projector-drivers`, `toolbar`, `timeline-editor` (two) | the edit that should not have come. `toolbar`'s second flush (passing through the field) wasn't broken on its own |

Not seen red: `a-typed-period-…`, `trigger-editor-removes-…` and `the-browser-button-…` are parts of older tests. The `count-in-readout` line that couldn't fail is dropped: `toggle-in-count-in-cancels-test` has the rule.

## Not done as listed, and why
- **`timeline-escape-cancels-drag` keeps its macOS tag.** It has gained the Escape that goes to BLACKOUT. So 29 tags go here, not 30.
- **`period-unit-and-loop-…` leaves a short test:** it had gained a typed Period undone from its own field.
- **A click on the canvas "takes the keyboard" stayed green on its break**, so that assertion went instead of coming in; the browser button's click stays.
- Interp's Undo step stays (clash 3), inside the merged menu test.
- `numeric-value-factory-test`, named as cover for the :int spinner's step, is gone; `numeric-range-test` has the step of 1.
- 06 F13's `settings_test` and `setup_dialogs_test:96`, and `toolbar_test:68` (06 F1), are `ui-setup`'s.
- `toolbar_test`'s MIDI Clock test stays: only its sub's row was asked for.

## For the integrator
- `handlers-views` shrinks `repin-reroutes-is-one-show-edit-test`: it must keep the table, the keyframe, `fields` and "the row goes" (clash 6). My cut leans on them.
- It also drops `footer-says-target-test`; the tooltip it shared is now in `chip-says-where-an-inherited-target-comes-from-test`.
- `projector_drivers_test`, `setup_dialogs_test` and `toolbar_test` are edited by `ui-setup` too.

## Run
Warm JVM, other lanes busy. All green at the last code commit: the 26 UI namespaces touched that remain (345 tests), the 20 unit ones with `docs-test`, `comments-test` and `or-defaults-test` (291). kondo on `src test`: 0. Not run: the full suites, `^:timing`, sweeps. No `src/` change, no bug found.
