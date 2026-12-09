# As built: lane `tl` (the timeline editor's UI)

**Branch:** `test-pyramid/tl` off `test-pyramid-review/review` @ `fc4caa0a`. Plan: `10-build.md` § 4 `tl`. Paths are under `src/laser_show/` unless they start with `test/`.

## Commits

| Hash | Subject |
|---|---|
| `2a1c237f` | refactor(timeline): the lane canvas's callbacks move to canvas-input, public, with unit tables |
| `37422064` | refactor(views): painter text as pure fns: now-playing/clock-texts, perform/rec-texts and rec-text, timeline-editor/count-in-text |
| `25d05671` | fix(timeline): the snap combo and an effect card's switch send events; their handlers drop the same value |
| `3b1b8e06` | test(timeline): the detail panel's resize on fired drags, plus one short real drag for the hit |
| `e65082c7` | test(timeline): the inspector's number fields keep one refusal and one apply in the UI |
| `c1a571d7` | test(timeline): takes and canvas menu UI tests keep one wiring check each |

The deslop pass on the whole diff found nothing to change, so there is no deslop commit. The `or`s it flagged are in code that moved unchanged: `now_playing.clj` `clock-texts` (`(or length 0.0)`, `(or tc-start 0.0)`), where `tc/tc-start` is nil for a bad saved start, and the canvas callbacks' `or` over modifiers, which is logic, not a default.

## What was built, per item

1. **`canvas-input`** (overview 2.6, 05 F5). NEW `views/components/visual_editors/timeline/canvas_input.clj`. `on-press`, `on-drag`, `on-release`, `on-hover`, `on-context-menu`, `on-key`, `clip-menu-items`, `preview-value` and `hit` moved out unchanged and made public. `timeline_editor.clj` goes from 1,069 to 877 lines. NEW `canvas_input_test` has 8 tests and 74 assertions:
   - `on-key-table-test`: every key, with and without the shortcut and Shift, with a selection, a take or main range, or a drag in progress.
   - `select-all-takes-only-what-is-shown-test`.
   - `on-press-test`, `on-release-test` (each `gesture/finish` shape: a move, a move to another lane, a range, a scrub, a marquee, and a lane or lane-clip click with and without a main range), `preview-value-test`, `on-hover-test`, `clip-menu-items-test` (a take row and a main row) and `on-context-menu-test`.
   - This is a verbatim move, so the tests passed on it as written.
2. **Painter text** (05 F6):
   - `now-playing/clock-texts` (pos, np) gives [elapsed remaining tc].
   - `perform/rec-texts` (status) and `perform/rec-text` (snapshot, data).
   - `timeline-editor/count-in-text` is now public.
   - NEW unit tests: `views/components/now_playing_test`, `views/tabs/perform_test`, `views/components/visual_editors/timeline_editor_test`.
3. **`set-snap` and `device_chain.clj:60` return events** (05 F7).
   - The snap combo's items are now the values, shown by name through `:button-cell` and `:cell-factory`. It sends `{:event/type :timeline/set-snap}` with the value as `:fx/event`. `handle-set-snap` reads a number `:fx/event` and returns `state` unchanged when nothing changes.
   - The card's switch sends NEW `:timeline/set-effect-enabled`: the op, with `enabled?` read from `:fx/event`.
   - **Red first:** in `timeline-handlers-test` before the handler change, `set-snap-from-the-combo-test` had 4 failures (the number `:fx/event` was ignored, and the same value didn't leave state identical), and `set-effect-enabled-to-its-value-changes-nothing-test` had 3 (no such event). Both green after.
   - The UI gained a combo selection in `timeline-snap-toggle-flips-both-ways`, and a one-undo-step check on the card's switch in `timeline-effects-from-browser-show-in-detail-panel`. Neither pins "same value, nothing sent" (the unit tests do, review-tl N4): the switch's `(inc steps)` fails only if one click dispatched twice, and the combo's `(= steps …)` no plausible change fails, since the snap prefs are under `[:ui]`, outside the document.
4. **Detail-panel resize** (overview 2.3, 01 F1, D-5 a).
   - `drag-detail-up!` is now `ui/fire-drag!` on `#timeline-detail-resize` (4 steps). The probe is the run itself: both tests pass on fired events.
   - The held test calls the returned `release!`, per verify-a correction 2.
   - One real robot drag stays at the end of the reopen test: 20 px in 10 steps of 2 px, and the height goes 380 → 400. If the strip were missed, that drag would fail.
5. **Inspector `:on-commit`** (01 F4 `:1012`, S6). `inspector_test` already called the beats fields' `:on-commit` on their descriptions. NEW `timecode-start-sends-only-timecode-test`. The UI test keeps the length field: NaN is put back, and 24 applies on Tab and shows as 24.00.
6. **UI shrinks**: the takes and key/menu UI tests (table below).

## Deleted or shrunk assertions: what holds each now

| UI assertion removed | Unit test that holds it | src change that would fail that test |
|---|---|---|
| `inspector-numbers…`: loop start `-Infinity`, tempo `Infinity`, clip start `NaN` put back | `inspector-test/number-fields-refuse-what-isnt-a-finite-number-test` | `beats-field` parsing with `parse-double` instead of `h/parse-number-text` |
| `inspector-numbers…`: tempo 128 and clip start 2 apply | same test (`"128"` row), `clip-start-sends-where-the-clip-starts-test` | the `:op` built in `event-for` |
| `inspector-numbers…`: tc-start "soon" refused, "00:00:10:00" applies | `inspector-test/timecode-start-sends-only-timecode-test` | dropping the `tc/parse-tc` nil guard in `:on-commit` |
| (the put-back mechanism itself) | still checked once here (length NaN); ui-a adds `commit-field`'s own unit test | n/a |
| `now-playing-follows-the-clock-test`: the 2000 ms row | `now-playing-test/clock-texts-test` (0, 1, 2 s, end, past end, loop, ≈, tc-start, 60 BPM) | any change to `clock-texts` |
| `readout-counts-in…`: the replaced-session case | `timeline-editor-test/count-in-text-test` "or replaced" | dropping `(= session-id session)` |
| `takes-test/shortcut-down…`: Shortcut+Up | `canvas-input-test/on-key-table-test` "shortcut Up to the previous one"; `timeline-handlers-test/swap-take-test` `:prev` rows | `:direction` in `on-key` |
| `click-a-lane…`: a click on a take's clip comps | `on-release-test` "a click on a take's clip with a main-lane range comps it…"; `comp-take-into-range-test` | `clip-comp` in `on-release` |
| `click-a-lane…`: no main range, the cursor moves | `on-release-test` "a click on a take lane with no main-lane range…" | the `(not main-range)` branch |
| `select-all-leaves-hidden-lanes-test` (deleted) | `canvas-input-test/select-all-takes-only-what-is-shown-test` (shown and hidden); the wiring is `timeline-editor-test/select-all-leaves-lane-items-test` (kept, os-specific: Shortcut+A, then Delete keeps lane items and the take) | removing `(filter shown)` from `on-key` A |
| `press-mark-selects-and-deletes-test` (deleted) | `layout-test/hit-test-lane-rows-and-marks-test` (a press is hit before its clip, and its rect); `on-press-test` (an unselected clip is selected at once); `on-key-table-test` Delete; the wiring is `timeline-delete-key-removes-selected-clip` | `layout/hit-test` mark order, or `on-press`'s `:press-select` |
| `clip-menu-split…`: a main-lane clip has no Copy to Main Lane, and Split splits | `clip-menu-items-test` "a main-lane clip" (ids and the split event); model split tests | dropping the `(= :take (:kind row))` guard |
| `no-menu-off-a-clip-test` (deleted) | `on-context-menu-test` "off a clip: no menu"; `on-press-test` "only the primary button" (the selection is left alone). The canvas has `:history-transaction? false`, so no transaction opens. | `on-context-menu` answering a non-clip hit, or `on-press` taking SECONDARY |

## Kept, though the plan's lens touches them

- `clip-menu-keeps-the-selection-it-is-in-test` and `clip-menu-selects-then-quantizes-test`: the secondary and Control-primary press paths through `canvas-interaction`, including macOS's Control-click. That is not `canvas-input`.
- `drag-clip-between-lanes-test`: no model test moves a take clip back to the main lane.
- `drag-range-then-enter-comps-test`, `shortcut-e…`, `shortcut-u…`, `shortcut-shift-u…` (the non-modal window), `timeline-escape-cancels-drag`, `timeline-delete-key-removes-selected-clip` (the canvas's key claims): each is one OS shortcut or real input.

## Times (s): CI before, from `ci-times` (Linux, and macOS where the test is os-specific); local after

Local runs shared the machine with four lanes, so the small tests read slower than CI Linux. Compare the large drops only.

| Test | CI Linux | CI macOS | Local after |
|---|---|---|---|
| `timeline-detail-height-survives-reopen` | 6.68 | 21.06 | 2.23 |
| `timeline-cell-switch-keeps-detail-height` | 6.80 | 34.86 | 1.11 |
| `inspector-numbers-apply-on-focus-loss-and-put-back-refusals-test` | 4.46 | n/a | 1.50 |
| `takes-test/click-a-lane-comps-into-the-main-range-test` | 2.21 | 10.44 | 1.42 |
| `takes-test/shortcut-down-swaps-the-take-test` | 1.04 | 3.54 | 1.32 |
| `takes-test/clip-menu-split-and-copy-to-main-lane-test` | 0.60 | n/a | 1.04 |
| `takes-test/select-all-leaves-hidden-lanes-test` | 1.30 | 4.03 | deleted |
| `takes-test/press-mark-selects-and-deletes-test` | 1.27 | n/a | deleted |
| `timeline-editor-test/no-menu-off-a-clip-test` | 0.39 | n/a | deleted |
| `now-playing-follows-the-clock-test` | 1.72 | n/a | 2.43 |
| `readout-counts-in-only-for-app-states-session-test` | 0.49 | n/a | 0.45 |

The new unit tests run in 0.03 s or less each.

## Tests run (all green)

- **Unit:** `clj -M:mac-arm:test -n laser-show.events.timeline-handlers-test -n …canvas-input-test -n …now-playing-test -n …perform-test -n …timeline-editor-test` ran 71 tests, 0 failures. `inspector-test` was run in the REPL: 9 tests, 0 failures. `laser-show.comments-test`: 0 failures.
- **UI:** `clj -M:test-ui:mac-arm:test-ui-headless takes-test laser-show.ui-test.timeline-editor-test laser-show.ui-test.timeline-record-test laser-show.ui-test.now-playing-test` ran 79 tests, 0 failures.
- **Checks:** kondo on `src test` at `--fail-level warning`: 0 errors, 0 warnings. The reflection check passed.

## Deviations

- **Namespace.** It is `laser-show.views.components.visual-editors.timeline.canvas-input`, not `laser-show.timeline.canvas-input`. The callbacks use `KeyCode` and `MouseButton` and `views.components.shortcuts`, and the pure dir `timeline/` may not require UI code. 05 F5 names this same place, beside `gesture` and `drop`.
- **`count-in-text` stays in `timeline_editor.clj`,** made public. It is the readout's text, not canvas input, and the file is under 1,000 lines without moving it.
- **The card switch uses a new event type, `:timeline/set-effect-enabled`.** The op's `enabled?` has to come from `:fx/event`. Its same-value check was already in `apply-op-to-state`: the model keeps the show identical when the value doesn't change. So the red run failed only because the event was missing, and the no-op test pins the rule.

## Left

- **The inspector's other dispatching callbacks** (`inspector.clj`: the track combo, the fps combo's `(not= f fps)`, Muted, Loop, the swatches, Auto, Lock and Follow) and `detail-panel`'s release `dispatch!`. They have the same shape, but this lane's item list doesn't include them.
- **F9's render-only tests in this lane's files** (`timeline_editor_test` `:933` and `:443`, `now_playing_test`'s held chip and timecode test, `timeline_record_test/disabled-record-and-capture-say-why`). They wait for ui-b's `test-support/desc`.
