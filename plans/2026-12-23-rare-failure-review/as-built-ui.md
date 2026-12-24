# As built: the ui lane (07, and 08 finding 2)

Branch `rare-failure-review/ui`, from `81e91e9e`. Findings are in `07-ui.md`, corrected by `verify-6-ui-drivers-tooling.md` and `verify-1-shutdown.md`.

## Per finding

| Finding | Commit | State |
|---|---|---|
| F1 | `0b834115` | Done. `publish-drag!`, its three listeners and `detach!` are gone from `drag_drop_cell.clj`; the catch of a failed native start in `start-drag!` stays. The grid test is now `done-retires-only-its-own-drag-test`. |
| F2 | `7c7eaca7` | Done. Four tests go; `stop-retires-an-outstanding-learn-test` keeps its first half. `retired-app-cannot-commit-after-restart-test` took the thread-name assertion. |
| F3 | `c249a733` | **Six of eight.** Two stay, see below. The three siblings stay. |
| F4 | `86c4560d` | Done. |
| F5 | `fe228d3d` | Done, with `recorded-click!`. |
| F6 | `f2b62435` | Done. The effect's id inside `slider-source-id` has no test now; verify-6's two-line unit test wasn't on the list, so it isn't added. |
| F7 | `3b6d0f67` | Done. Closing the editor, or opening it on another cell, still has its check, without the held capture. |
| F8 = 08 finding 2 | `1485fef6` | Done. `a-mount-that-throws-is-an-error-of-its-test-test` has both cases. |
| F9 | `434fddd1` | Test only. The catches in `events/flush!`, `rig-store/flush!` and `recovery-store/discard!` belong to the events lane. |
| F10 | `8008cf1a` | Done. `list_dnd_test`'s helper takes one state now, as no test gives it two. |

## Left: two tests of F3

`pick-queued-behind-a-reorder-colours-its-own-effect-test` (`color_picker_test`) and `modulate-queued-behind-a-reorder-turns-on-its-own-effect-test` (`modulator_editor_test`).

07 F3 and 04 F1 cite each other as cover. F3 cuts these two because `toggle-follows-…`, `field-patch-follows-…`, `update-color-param-follows-…` and `update-keyframe-color-param-follows-…` hold the rule. 04 F1 folded those four into one table on `resolve-effect-instance-path` (`5b7f2c57`, domain lane), and verify-4 confirmed it because these two UI tests stay. By reading: with both cut, no test I found would see one of those handlers stop using the resolver. They can go if the domain lane keeps one moved-effect row per handler. About 49 lines.

## Red runs

| Row | Broken for a moment | Result |
|---|---|---|
| F2, the thread's name | `event-executor` names its thread "other" | red: `"laser-show-events"` against `"other"` |
| F7, the learn ends | `invalidated?` in `handlers/input.clj` ignores the editor's cell | both rows time out |
| F8, the later fixture's report | `skip-unmounted` never reports it | red: only the two mounts' errors come back |

## Tests

Focused namespaces only, headless, on a machine with load 220 to 520.

- After F1: grid, timeline-editor, file-browser, cue-chain-list and testfx, then grid and rig-strip: all green. Unit: drag-drop-cell, grid-cell, list-dnd green.
- After the rest: calibration-editor, item-effects, zones, preset-param-editor, modulator-editor, perform-learn, step-grid, trigger-editor, fixtures, grid, and unit list-dnd: green.
- app-lifecycle: green on the last run (12 tests). `a-midi-system-that-hangs-or-throws-…` was red in three runs and `the-first-midi-list-…` in one. The log says why: the FX thread took longer than `first-midi-list-ms` (200 ms) to list, so the worker listed first. The first is red the same way with the base's test file at load 485 to 521, so it isn't from these cuts. It is a load-sensitive test: worth a look if it goes red in the gate.
- kondo on `src test scripts`, the reflection check, comments-test and docs-test: green.
- `canvas_interaction.clj` and its test weren't touched or run.

## Lines

`git diff --shortstat 81e91e9e`: tests +78 −780, src +8 −45.

## Requests for other lanes

- **events:** keep `a-retired-instance-does-nothing-test`, `an-event-running-as-its-instance-retires-…` and `an-instance-writes-only-into-its-own-context-test` in `core_test.clj`. F2 leans on them.
- **domain or the integrator:** the two tests above, only if they should go.

## Left to do

The full UI suite, by the integrator. The deslop pass found nothing to change.
