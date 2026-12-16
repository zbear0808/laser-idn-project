# Review: target steps — events, subs, views, css, input (branch `target-steps/integration`)

**Reviewer scope:** `src/laser_show/events`, `subs.clj`, `subs/`, `views/`, `css/`, `input/`, their unit and UI tests, `dev/laser_show/ui_gallery.clj`. Diff `origin/master...HEAD` at `c75a20c4`. Read-only. *Ran:* kondo on `src/laser_show/{events,views,subs,css,input}`, `subs.clj`, `test/laser_show/{events,ui_test,views}`: 0 errors, 0 warnings. No test run.

## Findings, most severe first

### 1. should-fix — New Show from Cue writes a `:target` beside `:target-steps` (invariant 1)
- **Where:** `src/laser_show/events/handlers/shows.clj:66-77` (`cue->show`). *Read.*
- **What:** the show keeps every key of the grid cue (`chains/fresh-ids`, `model/convert-to-timeline` drop nothing but `:id :trigger-mode :timeline/chase`), so a cue's `:target-steps` comes along. Then `(and (nil? (normalize-target (:target show))) (some? column-target)) (assoc :target column-target)` fires. A cue with steps has no `:target`, so a cue with steps in a column with a default target becomes a show with both.
- **Why it matters:** this breaks § 7 invariant 1, which every other setter keeps (`cue_chain.clj:120`, `timeline/model.clj:1081`, `step_grid.clj:139-142`). Today it plays the same, because steps win in `targets/cue-fallback`. But the show's **Remove steps** then leaves it on the column's target, not Inherit as § 6 says. The chip and menu hide the stray `:target` while steps are there (`target_control.clj:44`). The audience also counts the stray target (`targets.clj:237`), which is wider but safe.
- **Fix:** add `(nil? (:target-steps show))` to that `cond->` test. Add a case to `shows-handlers-test/new-from-cue-names-and-targets-test`: a cue with `:target-steps` in column 3 (default `:auto/left`) gives a show with its steps and no `:target`.

### 2. should-fix (test) — the ⇄ click test can pass when the cue does play
- **Where:** `test/laser_show/ui_test/step_grid_test.clj:130-137` (`grid-cell-badge-opens-the-steps-test`). *Read.*
- **What:** `(is (nil? (get-in … [:playback :active-cues a1])))` runs right after `wait-for!` sees the window. If `open-steps!` (`grid_cell.clj:188-192`) stopped consuming the click, the cell's `on-mouse-clicked` (`grid_cell.clj:98-117`) would dispatch its play event **after** `:step-grid/open`, in the same click. The window can show before that second event lands, so the assertion is racy against the very regression it guards.
- **Fix:** call `(events/flush!)` before the assertion. Then deleting `.consume` in `open-steps!` fails it deterministically.

### 3. nit — a right-click on ⇄ is swallowed
- **Where:** `src/laser_show/views/components/grid_cell.clj:188-192`. *Read.*
- **What:** `open-steps!` consumes every click, then acts only on PRIMARY. A right-click (or a double-click's second click) on the ⇄ does nothing, while the rest of the cell opens the cue editor.
- **Fix:** consume only inside the `PRIMARY` branch.

### 4. nit — the UI and the render disagree on a `:target-steps` that isn't a map
- **Where:** `services/frame_service.clj:383-386` and `routing/targets.clj:92` treat any truthy value as steps. A string or vector there has no rows, so every step is a rest and the cue goes dark. `subs/routing.clj:175-180` (`cue-steps`) and `events/handlers/step_grid.clj:25-29` (`steps-at`) need a map. *Read.*
- **Effect:** from a hand-edited file, the cue draws nothing. Its chip says "(… inherited)" with Inherit ticked, it has no ⇄, and Remove steps does nothing. Picking a target or **Steps…** repairs it. It fails safe (dark), with no throw.
- **Fix:** read `(when (map? ts) ts)` in one place (a `target-steps/of-cue`) and use it in both readers.

### 5. nit — the as-built note names a scope the code doesn't use
- **Where:** `plans/…/as-built-p2.md`, under Views, says "A new `:steps` scope serves the window's row menus". The code uses `:places` (`views/components/step_grid.clj:269`, `parameter_controls.clj:239`, `target_control.clj:42-46`). *Read.*
- **Fix:** correct the note.

## Checked, no finding
- **Step grid handlers, addressed by cue key** (`events/handlers/step_grid.clj`):
  - Every edit needs the window on that cue (`shown?`). Paint needs the window's session (`editing?`) and the press's gesture id. Old ends and other sessions do nothing (tests at :463, :519, :555).
  - Stale closures: the body and the ⇄ read `:user-data` (`step_grid.clj:117-121`, `grid_cell.clj:192`). The key handler, close request and toolbar events are rebuilt each render with the current `cue-key`.
- **Undo:**
  - One step per edit and one per paint drag: "Edit Step Grid".
  - "Add Steps" is one step that also opens the window. Undo brings the target back and leaves the window on its "no steps" placeholder.
  - "Remove Steps" closes the window on that cue and seals a held paint.
  - Slider drags use the shared gesture slider (labelled "Adjust Rate" / "Adjust Offset", the same as other params).
  - `:step-grid/open` edits nothing and has no label.
- **Show lock:** `:step-grid/set-setting`, `:target-steps/add` and `/remove` are in `blocked-events`, and every `:step-grid/*` edit is too. Open, cursor and copy stay allowed, so a locked window opens read-only (its edit area is disabled). The Reroute renames are blocked: `:reroute/*`, and the `:cue-reroutes` domain in `reroute-edit?`. Each has a history label.
- **Invariant 1 on the target setters:**
  - It holds on `:cue-chain/set-target` (every Target row, Inherit and Combine included), on `:timeline/set-cue-target` (its op), and on `:target-steps/add`. Tests: `setting-a-target-removes-steps-test`, and the UI test's "a group picked takes the steps' place".
  - Paste and drag move whole cues, so they can't break it.
  - It is broken only by New Show from Cue (finding 1).
- **Target menu rows:** they appear only for `:scope :cue` with a `:cue-key`, in both cue footers (`cue_chain_editor.clj:307`, `timeline_cue_editor.clj:96`). The column, item, group, track, clip, show and preview scopes get none (`target_control_test/cue-menu-has-steps-rows-test`). With steps, nothing else is ticked and the chip shows `describe`.
- **The window:**
  - The settings go through `target-steps/read-setting`: finite and clamped, or one of the choices. A bad stored value renders through `static-value` and the choice default.
  - The playhead reads `[:target-steps cue-key]` from `fresh-tick`, never app state. Its colours come from the theme (`:step-playhead`).
  - New and Open reset `[:ui :dialogs]` (`state/persistent.clj:226`), which closes the window.
- **STEP pad and E-STOP:** `:zone-step/press` does nothing in E-STOP (`zone_step.clj:17-20`, `press-pulses-and-estop-ignores-test`). The trigger action and `one-key-types` are renamed. The row shows only while some cue or show has steps.
- **Audience:** `targets/cue-refs` counts every row a step lights plus a stray `:target` (`targets.clj:237`, `library_test.clj:218`). The row menus mark audience groups.
- **Gallery:** the scene's A1 has steps and no `:target`, and a Reroute. The `:reroute-editor` scene is renamed.
- **UI checks:** the state assertions after an interaction are in `wait-for!`, or read state that the event already waited on wrote. The one exception is finding 2.
