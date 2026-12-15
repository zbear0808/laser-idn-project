# Quality review: ui-bugs/integration (structure and slop)

**Read at:** `ui-bugs/integration` HEAD, diff `origin/master...HEAD -- src test docs` (24 files, +465/−130; no `docs/` changes).
**Lenses:** the quality-review skill (checks 1–9) and deslop's Remove/Keep lists; also stale closures, colour literals and ids.
**Ran:** kondo on the diff's 24 src/test files with `:unused-binding` on: 0 errors, 0 warnings. No tests were run.
**Checks that don't fit:** 1 (no src file reaches 1,000 lines), 4 (no device or file numbers are read), 6 (no shared path is touched) and 8 (views require `routing/`, which is allowed; the tests use public vars).

## Findings

### should-fix

**Q-1. `ref-list` copies `refs-of`, and Swap's default pair is written twice** (check 2)
- `events/handlers/chain/params.clj:130-132` `ref-list` is the same code as `views/components/parameter_controls.clj:249-250` `refs-of`. The Swap pair's default `[:auto/left :auto/right]` is also written twice: at `params.clj:141` (`(into refs (drop (count refs)) [:auto/left :auto/right])`) and at `parameter_controls.clj:265` (`(get refs 0 :auto/left) (get refs 1 :auto/right)`).
- The copies agree today. If one changes (a new filter, or a different default pair), the handler edits a list the view isn't showing, and the view would hide the change. That is exactly the P-6 class of bug.
- **Fix:** move both to `routing/zone_patterns.clj`, which both namespaces may require and which already holds the pattern defaults (`:69-75`): a public `ref-list [value default]` and a `pair-default` def. Then call them from both sites. This is a small move-only commit, and the integrator can make it. The as-built note defers it to P-7, but the move needs no plan. *Read.*

**Q-2. T-4 adds a fourth copy of the rename-field rule** (check 2 / deslop 7)
- `views/components/visual_editors/timeline/header.clj:147-194` (`rename-done!`, `rename-commit!`, `rename-cancel!`, `rename-blur!`, `rename-field`) repeats `views/components/inline_edit.clj:11-49` line for line: the `::done` property, the runLater focus then select-all, the focus listener, and "unchanged text on blur only closes".
- Other copies of the same rule: `views/components/list.clj:~202-210` and `views/components/show_table.clj:~162,217`. The copies agree on behaviour. They differ only in how they commit: inline_edit dispatches event maps, and the header calls closures.
- The brief allowed this ("match it in place"), the as-built note records it as a deviation, and `00-overview.md:89` (Phase 2.3) tracks it. **Fix:** keep it out of this land. Make sure the Phase 2.3 plan item names `header.clj:147-194` alongside `inline_edit.clj:23`, so the next rename change doesn't miss one copy. *Read.*

### nit

**Q-3. A sub is defined in a view namespace** (`timeline/toolbar.clj:253-255` `timecode-tip`)
- It is a derived sub (`(:tooltip (fx/sub-ctx context timeline-subs/timecode-chip))`) defined in a view namespace. That is the same pattern as 06 Y-8 (a sub in `trigger_bank`).
- **Fix:** move it to `subs/timeline.clj` as a public `timecode-tooltip` beside `timecode-chip`. *Read.*

**Q-4. The zone group editor's `or` defaults are now redundant** (check 3; `views/dialogs/zone_group_editor.clj:77-79`, plus `:60` and `:70` in `color-picker`)
- `(or (:name dialog-data) "")`, `(or (:description …) "")` and `(or (:color …) (:color domains/new-zone-group))` predate this branch. The diff edited this same `let` (it deleted `group-id`).
- Every path that opens the editor already writes all three fields: `domains.clj:160`, and `zone_groups.clj:34` and `:232` (the `:zone-groups/add` and `:zone-groups/edit` handlers). The Save handlers now save the raw fields, so the view's fallback colour is a second default that the handler doesn't share. It is harmless today because the fields are never nil.
- **Fix:** drop the `or`s and read the fields directly. *Read.*

**Q-5. A third copy of "edit a param of the effect at path, if there is one"** (check 2; `chain/params.clj:150-158`)
- `handle-edit-ref-list` repeats the `items-path` / `items-vec` / `(map? (get-in items-vec (vec effect-path)))` / `assoc-in` skeleton of `handle-edit-ref-table` (`:123-128`) and of `:224-227`.
- **Fix:** a private `(update-effect-param state config effect-path param-key f)` used by all three. This is optional, and it can wait for the next change to this namespace. *Read.*

**Q-6. Test helpers copied between test namespaces** (deslop 10)
- `rig_autosave_test.clj:37-39` `group-editor-open` and `zone_groups_handlers_test.clj:32-34` `editor-with` are the same fn.
- `gamepad_settings_test.clj` and `keyboard_settings_test.clj` are the same 21 lines with the id and event names swapped.
- **Fix:** move the editor helper to a test-support namespace, and make the two switch tests one `doseq` over `[ns id enable disable]` in one namespace. *Read.*

**Q-7. `edit-ref-list` nests a `case` inside `(if (keyword? ref) … refs)`** (`chain/params.clj:134-145`)
- **Fix:** a `cond` with a `(not (keyword? ref)) refs` first arm would flatten it. This is cosmetic. *Read.*

## Checked and clean
- **Stale closures:**
  - P-6: `param-ref-list` now sends op maps (`:remove` by ref, `:toggle`, `:set-pair`). The Reroute pickers send event maps directly, and `edit!` is gone.
  - `param-ref` still dispatches the picked target from a closure. That is typed input, which is acceptable (see the as-built note).
  - C-14: Save sends `{:event/type …}` only, and the handlers read `[:ui :dialogs :zone-group-editor]` through one reader, `saved-fields` (`zone_groups.clj:55-59`).
  - S-2: the switches are `applied-control`s, the same pattern as `midi_settings.clj:57-65`.
  - T-4: the listener installed once reads commit and close from `:user-data`, which each render updates.
- **`saved-fields`'s `(= editing? (:editing? fields))`:** every editor-open path sets `:editing?` to a boolean (`domains.clj:162`, `zone_groups.clj:37`, `:234`), so create mode never sees nil.
- **save-edit's guard:** it replaced `rig/derived-ref?` with `(contains? (:zone-groups state) group-id)`. `built-in-groups-are-never-stored-test` still covers `:all`, `:auto/left` and `:auto.laser/proj-1`.
- **Y-2:** the state rules are nested under `.group-header`, so they compile to two classes (`.group-header.group-header-drop-*`, `css/list.clj:92-109`) and outrank the one-class `.group-depth-N` (`:209`). The ns docstring's claim holds, and `css/list_test.clj` checks it from the computed border.
- **Comments and docstrings:** no `;` comments. No private var has a docstring. The public docstrings edited in the diff (`params` ns, `handle-edit-ref-list`, `zone-group-editor` ns, `css.list` ns) match the code.
- **Ids and colours:** every id the diff touched is kept. `#zone-group-cancel-button` is new. The diff adds no hex literals: the `#RRGGBB` strings in the tests are data, and the existing swatch styles in `zone_group_editor.clj` are outside the diff.
- **`or` defaults:** the diff adds none.
- **Undo label:** `history.clj:217` labels the new event "Edit Places".

## Files over 1,000 lines
None created or grown past 1,000.

## Copies by what they copy
- **Place list normalise and default pair:** `parameter_controls.clj:249-250,265` and `chain/params.clj:130-132,141`. Q-1, should-fix.
- **Rename field (focus, select-all, blur commit, `::done`):** `inline_edit.clj:11-49`, `timeline/header.clj:147-194`, `list.clj:~202-210` and `show_table.clj:~162,217`. Q-2, Phase 2.3.
- **Effect-param update skeleton:** `chain/params.clj:123-128,150-158,224-227`. Q-5, nit.
- **Test helpers:** `group-editor-open` and `editor-with`; the gamepad and keyboard switch tests. Q-6, nit.

VERDICT: land. Q-1 is a cheap fix the integrator can make before the merge, but the copies agree today, so it doesn't block. Q-2 is in scope and tracked by Phase 2.3.
