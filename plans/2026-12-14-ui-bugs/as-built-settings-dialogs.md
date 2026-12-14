# As built: lane C settings-dialogs (2026-12-14)

**Branch:** `ui-bugs/settings-dialogs`, base `ui-bugs/integration` (bebd2359). Platform mac-arm.
Bugs: S-2, Y-2, C-1 Esc, C-14 (`plans/2026-12-14-ui-consolidation-review/` 01, 05, 06).

## Commits

| Commit | Bug | What |
|---|---|---|
| 2850297a | S-2 | `gamepad_settings.clj`, `keyboard_settings.clj`: the enable boxes are `applied-value/applied-control`s whose `:on-change` picks enable/disable from the box's new value, as the MIDI box does (no shared switch). |
| 75c10ad1 | Y-2 | `css/list.clj`: the depth border is the single class `.group-depth-N`; the duplicate `.group-header.group-header-drop-*` block is gone. The class name is the same, so `views/components/list.clj` and `list_dnd.clj` are untouched. |
| 7fcc8b60 | C-1 Esc | `:cancel-button true` on Cancel in `add_projector_manual.clj` and `zone_group_editor.clj`; the zone group Cancel gets `:id "zone-group-cancel-button"`. |
| e0e0b938 | C-14 | Save sends `{:event/type :zone-groups/create-new}` or `{:event/type :zone-groups/save-edit}` with no values. The handlers read `[:ui :dialogs :zone-group-editor]` and do nothing unless the editor is open in their mode with a name. save-edit never recreates a group removed while its editor was open. Fixed the stale ns docstring ("Features:"). |
| 90423b2f | deslop | The two handlers' copied guard is one reader, `saved-fields`. |

## Tests (red, then green)

- S-2: new `views.components.gamepad-settings-test` and `keyboard-settings-test`. **Red:** no `:on-change` (2 failures). **Green:** 6 assertions; `ui-test.settings-test` 12 tests, 0 failures.
- Y-2: new `css.list-test`. A real HBox with the app's stylesheets and `applyCss`, reading the border colour for depths 0 to 3, at rest and in each drop state. **Red:** at depth 0, drop-into and drop-after were `#4a7b9d`, not `#4992db`. **Green:** 16 assertions. I also checked the generated CSS: each drop rule appears once (lines 26, 32 and 51), and `.group-depth-0` to `.group-depth-3` are single classes.
- C-1 Esc: in `ui-test.setup-dialogs-test`, a new "Esc cancels too" step in `add-projector-cancel-clears-the-form-test`, and a new `zone-group-editor-esc-cancels-test`. **Red:** the first timed out waiting for Add Projector to close; the second found no `#zone-group-cancel-button`. **Green.**
- C-14: new `create-group-twice-before-a-render-creates-the-name-typed-last-once-test` (setText, then `.fire` Save twice in one FX runnable). **Red:** on the pre-fix code it timed out waiting for "Gallery", because the group was made as "Balcony". In `events.zone-groups-handlers-test`, the existing tests now use the editor, plus new tests `create-new-saves-what-the-editor-holds-test` and `save-edit-saves-what-the-editor-holds-test`. **Red:** 26 failures. **Green:** 27 tests.
- Green after the fixes: `setup-dialogs-test` (19 tests), `zone-groups-tab-test`, `main-window-test/zone-group-editor-uses-theme-classes-test`, `rig-autosave-test`, `history-walk-test` (the default seeds, and `UNDO_FUZZ_SEEDS=20`), `comments-test`, `or-defaults-test`.
- kondo on `src test scripts` at `--fail-level warning`: 0 errors, 0 warnings. I didn't run the reflection check: I touched no type-hinted directory.

## Deviations

- **The event types stay two** (`create-new` and `save-edit`), not 05's single `:zone-groups/save`. `events/handlers/history.clj` labels each one ("Add Zone Group" and "Edit Zone Group"), and that file isn't mine. The view still picks the type from `editing?`, but that is fixed for the dialog's lifetime.
- **Tests outside my row that sent values in the event:**
  - `events/rig_autosave_test.clj` now opens the editor with its fields (helper `group-editor-open`).
  - `state/history_walk_test.clj` now walks the editor: add or edit, then a typed name (`:ui/update-dialog-data`), then save.
  - Over 20 seeds, the walk now reaches about 5 real creates and 3 real edits, against tens before, because each one takes three picks. The integrator's 200-seed sweep covers more.
- **Tightened, on purpose:** create and save refuse a blank name, or an editor that is closed or in the other mode. Before, the disabled button was the only guard.

## What's left

- `zone_group_editor.clj` still has the `or` defaults that came before this branch (`name-value`, `description-value`, `color-value`). They are outside this diff, so they go to deslop or review.
- Out of scope, as the brief says: Enter as the default button in these dialogs, and the rest of C-1 (`dialog-button` roles) and S-2 (`settings-card/switch`).
