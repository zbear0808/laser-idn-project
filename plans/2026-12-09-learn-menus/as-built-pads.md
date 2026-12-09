# As built: learn menus, lane `pads`

**Branch:** `learn-menus/pads` from `3d8642e5`. **Brief:** `plans/2026-12-09-learn-menus/brief.md`.

## Commits
- `acc582be` refactor(pads): the pattern, zone map and vibe pads build their learn items with `trigger-bank/learn-menu-items`
- `a136238f` refactor(vibes): a role's learn row names its controls with `trigger-bank/bindings-text`
- `efa3f474` refactor: deslop learn-menus/pads (one `views.harness/context-menu-items` for the pads' menu tests)

## What changed
- `pattern_pads.clj` `pad-menu` (pads and STEP), `zone_map_pads.clj` `pad-menu` and `cycle-menu`, and `vibe_pads.clj` `pad` each get their learn items from `learn-menu-items` (noun "Control"). They now read "Learn Control…", "Cancel Learning", "Clear Control (MIDI Ch 1 Note 36)". Ids stay the same (`<node-id>-learn`, `-cancel-learn`, `-clear`), and so do the clear events.
- The zone map pad and CYCLE share one private `map-menu-items` (Switch on the bar, a separator, the three learn items). A map pad adds "Edit maps…" after it.
- The vibe pad's separator before Clear is gone, so the three items sit together, as the brief's Shape rule asks.
- Cancel is disabled with `(nil? learn)` (the builder) rather than `(not learning?)`. Both come from `subs/learn-for-target`, so they always agree.
- `vibe_controls.clj` `control-row`: the keys label uses `trigger-bank/bindings-text` and no longer joins the bindings itself. The text it shows is the same.

## Kept `:input/start-learn` / `:input/cancel-learn` in my files (not menus)
- `vibe_controls.clj:50-51`, `control-row`: the Vibes tab's role row has one Learn/Cancel toggle button and a Clear button. It isn't a menu, and `vibes_test` asserts the button's "Cancel" text.
- `vibe_controls.clj:128-129`, `fader-row`: the same kind of toggle button, but it learns a fader (`:capture :continuous`, a `:macro` target). Its keys are named with `fader-label`, not `binding-label`, so `bindings-text` doesn't apply.
- "Learn all" (`vibe-learn-all`) is a button that sends `:vibe/learn-all`. It isn't a copy of a menu, so it stays as it is.

## Tests (all `mac-arm`)
- **Red first:** new view unit tests mount each pad with `views.harness` and read its context menu: `pattern-pads-test/pattern-pad-menus-learn-with-the-shared-items-test`, `zone-map-pads-test/map-pad-menus-learn-with-the-shared-items-test` and `vibe-pads-test/a-pads-menu-learns-with-the-shared-items-test`. With `src` stashed, 5 assertions failed on the old labels and on the vibe pad's separator. With the change, they pass.
- Green: `pattern-pads-test`, `zone-map-pads-test`, `vibe-pads-test`, `trigger-bank-test` and `comments-test` (20 tests, 145 assertions, 0 failures).
- Green, headless UI: `ui-test.zone-patterns-test` (14 tests), `zones-test` (19), `vibes-test` (15) and `perform-test` (23). No UI test asserted the old label text: they click by id, and the ids didn't change.
- kondo `src test`: 0 errors, 0 warnings. `:unused-binding` on the touched files: clean. No reflection check: no type-hinted directory was touched.

## Deviations
- `test/laser_show/views/harness.clj` gets a public `context-menu-items` (mount a desc, read its control's context menu as `[id text disabled?]`). It replaces three copies of a private helper. The brief doesn't list harness.clj among my files. The addition is additive only, and lane `cells` can use it for `grid_tab_test`.

## Left
- `rg -n ":input/start-learn|:input/cancel-learn" src/laser_show/views` still lists `grid_cell.clj` and `recording.clj` (lane `cells`), `trigger_bank.clj` (the builder, and the trigger editor's own learn button) and `key_triggers.clj` (Escape cancels a learn; not a menu).
