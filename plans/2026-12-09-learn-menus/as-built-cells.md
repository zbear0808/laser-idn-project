# As built: lane `cells` (learn menus)

**Branch:** `learn-menus/cells`, from `3d8642e5`. Brief: `plans/2026-12-09-learn-menus/brief.md`.

## Commits
- `310c9bac` refactor(grid): the cue and effects cells' learn items come from `learn-menu-items`. The labels are Learn Control…, Cancel Learning and Clear Control (…), and all three items are always there. The ids are `grid-cell-<col>-<row>-learn`, `effects-cell-<col>-<row>-learn`, and so on.
- `b029c78d` refactor(timeline): the Record ▸ menu's learn items for Record and Capture come from `learn-menu-items`. The existing ids stay, and `-cancel-learn` is added.
- `0d746f79` fix(learn): the undo label reads "Learn Control" and "Learn Control (replaces …)", and `:input/clear-cell-triggers` reads "Clear Control".

## What changed
- `views/components/grid_cell.clj`: a private `cell-learn-items` (a wrapper over `trigger-bank/learn-menu-items` with the cell's id prefix, target, learn, bindings and Clear event) builds both cells' menus. Learn is now always offered, Cancel is disabled unless this cell's learn waits, and Clear is disabled unless the cell is bound. Clear names the cell's controls. "Configure Triggers..." is unchanged, as the brief says.
- `views/components/visual_editors/timeline/recording.clj`: a local `learn-items` in `record-controls` builds Record's items (prefix `timeline-record`, noun "Record Control") and Capture's (prefix `timeline-record-capture`, noun "Capture Control"). Each target gains a Cancel Learning item, and each Clear names its controls.
- `events/handlers/input.clj`: "Learn Trigger" becomes "Learn Control". `action-name` itself is unchanged.
- `events/handlers/history.clj` `event-descriptions`: added `:input/clear-cell-triggers "Clear Control"`. Before this it fell back to the generated "Clear cell triggers", which didn't match the menu item. The pads' clear events already read "Clear Control".

## Tests (all focused, `mac-arm`)
- Red first:
  - `grid-tab-test`: 12 failures on the old labels and shape.
  - `recording-test`'s new `record-menu-learns-record-and-capture-controls-test`: 5 failures.
  - `input-test` and `history-handlers-test`: 15 failures on "Learn Trigger".
  - `learned-binding-is-undoable-and-unsaved-test`'s new Clear step: 1 failure ("Clear cell triggers").
- Green:
  - unit: `grid-tab-test`, `recording-test`, `input-test`, `history-handlers-test`, `input.trigger-test`, `trigger-bank-test`, `comments-test`.
  - UI headless: `ui-test.grid-test` (16 tests), `ui-test.timeline-record-test` (20 tests), `ui-test.app-lifecycle-test` (14 tests).
  - kondo on `src test`: 0 errors, 0 warnings.
- No reflection check: the lane touched no type-hinted directory.

## Deviations
- In `grid-tab-test`'s walk, the step "one of them gone: it still has one" now describes cue A2 again (`#{C}`, where it was `#{}`). This follows from the rule: Clear names the cell's controls, so its text changes when one of two keys goes. Every other step's set of re-described cells is the same as before. A new assertion checks the plural, "Clear Controls (Key H, MIDI Ch 1 Note 60)".
- `timeline-record-test/learn-record-control-test` now also fires `timeline-record-cancel-learn` and waits for the learn to end. No test was deleted.

## `rg -n ":input/start-learn|:input/cancel-learn" src/laser_show/views`
`grid_cell.clj` and `recording.clj` no longer appear. The matches that remain are outside this lane:
- the pads' files (lane `pads`);
- `trigger_bank.clj`: the builder, and the trigger editor's learn button;
- `views/key_triggers.clj:52`: Escape cancels a learn. This is a key handler, not a menu, and neither lane owns the file.

## Left for others
- `test/laser_show/ui_test/vibes_test.clj:267` (lane `pads`) still expects `(repeat 5 "Learn Trigger")`. Change it to `(repeat 5 "Learn Control")`.
- `src/laser_show/subs.clj:282-290`: `record-bound?` and `capture-bound?` have no callers now. Delete them. Neither lane owns `subs.clj`.
- Every caller of `learn-menu-items` subscribes the same two things, `subs/learn-for-target` and `trigger-bank/target-bindings`, plus the document id: the toolbar, the Shows row, the cells and Record ▸. Whoever owns `trigger_bank.clj` could have it take `:fx/context` and subscribe them itself.
