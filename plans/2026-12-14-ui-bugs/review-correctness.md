# Review: correctness, ui-bugs/integration (fbde689f)

Reviewer, read-only. Scope: `git diff origin/master...HEAD -- src test docs`, against the brief and the three as-built notes.
*Ran:* `clj -M:mac-arm:test -n laser-show.events.zone-patterns-handlers-test`: 19 tests, 125 assertions, 0 failures. Nothing else was run (no UI suites).

## Findings, most severe first

### should-fix 1: C-14 save-edit leaves the editor open, and stuck, when its group is gone
`src/laser_show/events/handlers/zone_groups.clj:240-247`. When the edited group was removed while its editor was open (by undo, or a remove from elsewhere), `handle-zone-groups-save-edit` returns `{:state state}`, so `:open?` stays true. In the app, Save then does nothing and gives no sign why. Only Cancel or Esc gets out.

In `test/laser_show/state/history_walk_test.clj:129-138` it is worse. Once the editor is stuck, the add and edit generators return nil, because the editor is open. The editor generator only ever picks save-edit, because the name is already in `group-names`, and that is a no-op. So for the rest of that seed the walk makes **no zone group create or edit at all**. Remove picks are common, and undo removes groups too, so this is likely part of the coverage drop that lane C reported (about 5 creates and 3 edits over 20 seeds).

**Fix:** if the group is gone, save-edit closes the editor (`assoc-in [... :open?] false`) and stores nothing. That keeps "never recreates a removed group" and unsticks both the UI and the walk. Optionally, give the walk a `:ui/close-dialog` generator while the editor is open, and weight the editor generator (list it 2 or 3 times) to get back the create and edit counts. Add an assertion to `save-edit-saves-what-the-editor-holds-test` ("a group removed while its editor is open…") that the editor is closed.
*Read*

### should-fix 2: T-4, nothing pins "Esc never commits on the blur that follows"
`test/laser_show/ui_test/timeline_editor_test.clj:922-924`. With the blur listener in place, removing the field on Esc moves the focus off it. Only `rename-done!` (`header.clj:147-149`, which `rename-cancel!` calls) stops `rename-blur!` from committing "Lea". The existing `escape-cancels-a-track-rename-test` checks `(= before (track-name))` right after the field goes, with no `events/flush!`. A regression that drops `::done` would dispatch `:timeline/apply-op` asynchronously, and the assertion could still pass by racing it.

**Fix:** add `(is (events/flush!))` before `(is (= before (track-name)))`, so deleting the `rename-done!` call in `rename-cancel!` reliably turns it red. The same `flush!` in the take rename Enter test (`takes_test.clj:~106-109`) would pin the Enter → no-double-send path. A second rename to the same name is likely a no-op, so that one is a nit.
*Read*

### nit 3: P-6's handler test doesn't cover bad saved values or the undo label
`test/laser_show/events/zone_patterns_handlers_test.clj:298-320`. `ref-list` (`params.clj:130-132`) is correct on bad input: `##NaN`, text or nil are not `sequential?`, so they fall back to the spec's `:default`; non-keywords are filtered out; a nil default gives `[]`. No test pins any of that, though. The label "Edit Places" (`history.clj:217`, dc0f506d) isn't asserted either, while the sibling ref-table test asserts "Edit Reroute".

**Fix:** add three short cases that set `:zones` to `##NaN`, `"x"` and `[nil "a" :auto/left]`, then `{:op :toggle :ref :auto/center}`, and expect `default + center` and `[:auto/left :auto/center]`. Add `(is (= "Edit Places" (history/undo-label (:history …))))`.
*Read*, *Ran*

### nit 4: T-4 commits on any focus loss, including the window losing focus
`header.clj:179-183`. Cmd-Tab away commits a changed name and closes the field. This is the same rule as `inline_edit.clj:15-35`, so it matches the brief ("the way inline_edit does"). It is noted only because Phase 2.3 should keep one rule.
*Read*

## Per-fix verdicts

| Bug | Fixes it? | Neighbours | Test red without the fix |
|---|---|---|---|
| **T-4** (`header.clj:147-194`) | Yes: focus and select-all via `runLater`, Enter commits, Esc cancels, blur commits only a changed name. Commit and close are read from `:user-data`, so they are current. `::done` is set before commit or close on every path, so Enter followed by a blur or Esc followed by a blur sends once or never. | Every `:id` is kept. An unchanged blur closes without sending. | The new track and take tests time out on `isFocused`, and the field isn't focused by hand (`.write`, focus moved to the canvas). Without the `:on-created` focus, the focus wait fails; without the listener, the `"Lead"`/`"Chorus"` wait fails. Esc-and-blur isn't pinned (finding 2). |
| **T-5** (`toolbar.clj:253-273`) | Yes: a CDJ chase says "Follows the CDJs", and any other chase uses the chip's tooltip (the source's words and state). Only computed when `chasing?`. | The `timecode-tip` sub stops the toolbar re-rendering on every timecode tick. `toolbar` is mounted as `{:fx/type toolbar/toolbar}`, so `:fx/context` is present. | The old literal "Following MIDI timecode" ≠ "Following LTC (Settings → Timecode)". |
| **P-6** (`params.clj:130-158`, `parameter_controls.clj:256-302`) | Yes: ×, + and the pair pickers send ops, and the handler applies them to the list in state. `:remove` by ref is right, for the reason the as-built note gives. A missing effect (not a map) changes nothing. Bad saved values fall back to the default (finding 3). | The Reroute pickers now send event maps (same ids). `param-ref` is unchanged (it sends typed input). It is routed only through the `:chain/*` router, and `:ref-list` only appears on zone pattern effects (`zone_patterns.clj:46`), so no preset or other `on-change-event` reaches it. Label "Edit Places". | Handler: an unknown `:chain/edit-ref-list` event (`chain/core.clj:83`). View: `:on-action` was a fn, not the op map. |
| **S-2** (`gamepad_settings.clj`, `keyboard_settings.clj`) | Yes: `applied-control :selected` sends enable or disable from the box's new value. Its `:address` matches the subs' paths (`subs/input.clj:67`). A refused enable snaps back after `settle-ms`. | Same ids and tooltips. | Before the fix there was no `:on-change`, so the test's `(some? change)` fails. |
| **Y-2** (`css/list.clj`) | Yes: the depth rule is the single class `.group-depth-N` (written last, but less specific), and the nested `.group-header` states compile to `.group-header.group-header-drop-*`, so a state always outranks the depth. The duplicate block is gone. `group-depth-*` is used only by `views/components/list.clj:95` on group headers. | At rest a header still shows its depth colour (asserted). `.group-header-selected` sets no border, so a selected header keeps its depth border, as before. | The applied-CSS test: on master, depth 0's drop-into and drop-after were `#4a7b9d`. |
| **C-1 Esc** (`add_projector_manual.clj:127`, `zone_group_editor.clj:127-130`) | Yes: `:cancel-button true`, and `#zone-group-cancel-button` added. | Every other id is unchanged. | Both new UI checks are `wait-for!` waits on the window closing, followed by `flush!` and a count. |
| **C-14** (`zone_groups.clj:55-72, 240-247`, view `:on-action`) | Yes: both handlers read `[:ui :dialogs :zone-group-editor]`. `saved-fields` needs `open?`, the matching mode (`:editing?` is always a boolean: `domains.clj:160-164`, `:zone-groups/add`, `:zone-groups/edit`) and a non-blank name. A second Save after the editor has closed is a no-op. Derived refs stay safe: edit never opens for one, and save-edit now needs `(contains? (:zone-groups state) group-id)`. | rig_autosave and history_walk were moved over to the editor. The walk's coverage gap is finding 1. | The UI test (setText, then fire twice in one runnable) made "Balcony" on master. Handler tests: values carried in the event are ignored (would fail on master). |

New UI-state assertions after an interaction are all `ui/wait-for!` waits, or `flush!` followed by a check (setup_dialogs, takes, timeline_editor, timeline_toolbar). The one exception is the `(map tip ids)` check in `timeline_toolbar_test.clj:205`, and that runs after a `wait-for!` on the same tooltip source, so it is fine.

## Remaining risks
- Phase 2 items are still open, as the as-built notes say: a fourth copy of the rename rule (header and inline_edit), and `ref-list` copying `refs-of`.
- Untested by me: the UI suites, the 200-seed walk sweep, kondo. That is the integrator's gate.

VERDICT: fix first (should-fix 1 is a small handler change plus one assertion; should-fix 2 is one `flush!` line; neither blocks safety)
