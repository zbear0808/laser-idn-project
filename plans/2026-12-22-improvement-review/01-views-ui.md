# Improvement review 2026-12-22 · 01 · Views, UI and CSS

**Status:** Review (2026-12-22)   **Last verified against:** `853fac6b`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-03-improvement-review/01-views-ui.md` (01 #1–#14), `plans/2026-12-14-cljfx-review/` (A1-, A2-, B-, C1-, C2-), `plans/2026-12-04-tech-debt/01-theme-tokens.md@3feab830` and `12-view-components.md`

Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `dev/` or `plans/`. None of the six live branches in the brief changes `views/`, `css/` or `subs/`.

**How things were checked.** *Read* is from the code only. *Ran* is one of:
- a render sweep: the fixture of `laser-show.services.open-sweep-test`, each saved number made `"7"`, `nil`, `##NaN` and `##Inf`, opened as Open does, then the screen that shows it mounted with `laser-show.views.harness` (2,572 mounts, 43 s, headless);
- one-shot `start-test!` probes that dispatched the real events and read the live window.

The app was never started with devices, and no suite or timing test was run, so every cost below is unmeasured.

## 1. Summary

The view layer is sound. Subscriptions are narrow, native listeners read their target when the input comes, and most findings of 2026-12-03 are fixed. The old High finding is still there because decisions 2 and 3 have no recorded answer: a double-click on a filled cell plays the cue, or switches the Master dimmer off, before its editor opens. There are three new bugs. Renaming an item in the Cue Chain Editor never shows the new name and writes the routing suffix into it. With two effects selected, the editor edits one of them without saying which. A saved keyframe position or show length that isn't a number stops its editor from drawing. Of the 39 findings of the 2026-12-14 cljfx review that I rechecked, all but one are still open, so its Phase 1 is the best value in this area.

## 2. Findings

### 1. A double-click on a filled cell still does the click first
**High** · *Read* (ran on 2026-12-03, and the code path is the same) · prior 01 #1, alpha survey 1.6
- **Checked ([verify-a](verify-a.md)): confirmed, High at the low end.** The jump in brightness needs fader 1 learned and below full, and right-click → Edit avoids it. A plain click also switches the Master off, and undo does not bring it back.
- **Where:** `views/components/grid_cell.clj:98-120`. A first click (count 1) dispatches `on-click`; the second opens the editor. Nothing undoes the first.
- **It is the advertised gesture:** "Double-click or right-click: edit" in `views/tabs/grid.clj:31` and `views/tabs/effects.clj:24`.
- **Why it matters:** opening a stopped cue's editor lights the lasers. Opening the Master's editor switches the dimmer off, so the cues go back to full brightness while fader 1 is down.
- **Tried to refute:** `:effects/toggle-cell` (`events/handlers/effects.clj:24-28`) toggles any cell with no Master exception, and `services/frame_service.clj:51` renders only cells whose `:active?` is true. No guard sits between them. The safety zone still applies, so this isn't light outside a zone.
- **Blocked on:** decisions 2 and 3 of `plans/2026-12-03-improvement-review/00-overview.md:259-260`.

### 2. Renaming an item in the Cue Chain Editor doesn't show, and saves "[All]" into the name
**Med** · *Ran* · new
- **The label ignores the name.** `views/dialogs/cue_chain_editor.clj:87` is `(or (presets/item-name item) (:name item) …)`. `item-name` always answers for a known preset, so `:name` is never reached. Probe: `:name "Beam"` stored, the row still says "Circle [All]".
- **The rename field starts with the decorated label.** `views/components/list.clj:370` passes `:current-name label`, and this list's label carries its routing. Probe: the field shows "Circle [All]", and Enter without typing stores `:name "Circle [All]"`.
- **Where the bad name shows up:** the timeline inspector, clip drawing and the load warning all read `:name` first (`timeline/inspector.clj:81`, `timeline/draw.clj:22`, `subs.clj:463`). So "New Show from Cue" gives a clip called "Circle [All]".
- **Same fault in calibration:** `views/tabs/projectors.clj:392-394` labels an effect by `:effect-id` only, so a renamed calibration effect looks unchanged (*Read*).
- **Why no test saw it:** `test/laser_show/ui_test/cue_chain_list_test.clj` (`a-row-name-typed-then-clicked-away-is-kept-test`) checks the stored name, not the row.

### 3. With several item effects selected, the parameter editor edits an arbitrary one
**Med** · *Ran* (two selected: "2 selected" in the header, Scale's drawn editor below) · new
- **Where:** `views/dialogs/cue_chain_editor.clj:47` takes `(first selected-effect-ids)` of a set, so the choice follows hash order, not the list or the last click.
- **Every other chain list differs:** the cue items (`:203`), the Effects editor and the Projectors tab use `chains/sole-selected`, which shows nothing unless exactly one is selected.
- **Why it matters:** the compact editor has no effect name in view, so a performer who multi-selects to copy or group can drag the wrong effect's value.

### 4. A keyframe position or show length that isn't a number stops its editor drawing
**Med** · *Ran* · new
- **Keyframe `:position` `"7"` or `nil`:** `keyframe_timeline.clj:119` throws. Both chain editors are affected.
- **`:timeline/length "7"`:** `timeline/layout.clj:586` throws through `model/effective-length` (`timeline/model.clj:585`). That show's editor can't draw.
- **What the user sees:** in the live probe the editor window stayed on its last good picture, the main window kept working, closing the dialog cleared it, and every state change while it was open logged an ERROR with a trace. No light is affected: the tick reads both values safely.
- **Why it matters:** the app doesn't write such a value itself, so it takes a hand-edited or damaged file. It stays Med because the one screen that could repair the value is the one that fails.
- **Cause:** `keyframes/filled` (`animation/keyframes.clj:61`) repairs an animation's settings on open but not its keyframes, and `normalize-timeline-cue` leaves the length alone. `open-sweep-test` ticks each bad show but never renders it.
- **A sibling, *Read*:** a zone group with no `:color` gives `:fill nil` at `views/components/group_matrix.clj:115`, and mounting the Projectors tab then throws "Don't know how to coerce" (*Ran* with the fixture's colourless groups). The Zone Groups tab falls back to grey. Because of it, my sweep doesn't cover the Projectors tab.

### 5. Every combo box builds a new button cell on every state change
**Med** · *Ran* (the toolbar's Trigger combo had a different button cell after a BPM change) · prior A1-1 = A2-1
- **Where:** `views/components/text.clj:30-36` sets `:button-cell`, which cljfx rebuilds whenever the context changes. About 20 sites use `text/cells`.
- **Why it matters:** the toolbar's combo is always mounted, so every committed event costs a cell, CSS and layout on the FX thread. That includes each step of a drag. Cost unmeasured.

### 6. The timeline toolbar and header re-render on every scroll tick and drag
**Med** · *Read* · prior A2-2, B-9
- **Where:** `visual_editors/timeline_editor.clj:442-450` makes `zoom-view!`, `fit!` and `wheel` on each render and passes them, with the whole `view`, to the toolbar (`:463`) and the header column (`:483`). Their memo never hits.
- **Why it matters:** each pass rebuilds the toolbar's units and, per track, a full context menu with its Target submenu. Cost unmeasured.

### 7. Props and subs that carry more than the view shows
**Med** · *Read* (B-1 to B-3 were *Ran* on 2026-12-14; the code is unchanged) · prior B-1, B-2, B-3, B-5
- **`subs.clj` `cell-display-data`** still merges `:cue-chain`, which no view reads. A parameter drag in the editor re-renders that cue's cell in the main window on each step.
- **`grid_cell.clj` `effect-lines`** derives an effects cell's tooltip in the view from full effect maps.
- **`cue_chain_editor.clj:208`** merges the whole dialog map, plus the always-empty `:item-effects-ui`, into the parameter editor's props. The leaves use only `:ui-modes`.
- **`subs/shows.clj:80-85`** recomputes every show's timecode range for each visible row on any show edit.

### 8. The list's drag has two owners for one style class, and a global node
**Low** · *Read* · prior A1-2 = C1-2
- `views/components/list_dnd.clj:73` holds one drop-target node for all lists and windows. `:76-97`, `:112` and `:118` edit classes that `list.clj:86-117` also derives from `[:list-ui]`. A drop mark can stay on screen or vanish mid-drag.

### 9. Toggles that send the value they drew
**Low** · *Read* · prior 01 #8, A2-5
- SHOW LOCK (`views/tabs/perform.clj:55`), AUTO (`views/components/vibe_rotation.clj:62`), Scale's Uniform and the newer Smart (`custom_param_renderers.clj:432`, `:438`), and the timeline header's mute, takes and collapse (`timeline/header.clj:72`, `:87`, `:410`). Two quick clicks before a render send the same value, so the second is lost.
- Uniform and Smart also sit outside `applied-control`, so a refused edit leaves the box ticked.

### 10. Dialog and session state that outlives its owner
**Low** · *Read* · prior C1-1, C1-4, C2-1, C2-7
- The ILDA export dialog shows the lasers and title it copied when it opened (`events/handlers/ilda.clj:86-87`), though it isn't modal.
- `:ui/open-dialog` merges into the last opening's fields (`events/handlers/ui.clj:27-40`), so the Controls window can open an unbound cell on the previous cell's Momentary choice.
- `[:ui :projector-effect-ui-state]` isn't in `reset-session` (`state/persistent.clj:237`), so it survives New and Open.
- A keyframe's selection is saved in the show file, and `state/history.clj:40`, `:76` and `:198-219` exist to hide it from undo.

### 11. Dead code and state
**Low** · *Ran* (grep) · prior A1-4, A2-9, C1-3, C2-2, C2-8
- `views/root.clj:47-51` and `:197` (`layout-config`, `ext-set-env`): nothing reads the env.
- `:current-phase` is supplied by no caller, so the keyframe timeline's playhead (`keyframe_timeline.clj:73`) never draws. `hue_shift_canvas` never reads `:color-fn`.
- `state/domains.clj:143` `:drag`, `:155-156` `:selected-effect-id` and `:item-effects-ui`, `:196` `[:ui :preview]` and `:218` `:components`.
- `visual_editors/gradient_cache.clj:39-53` ignores its `width` once an image exists, so a compact strip drawn first leaves the full-size one stretched from it.

### 12. Colours, styles and docs
**Low** · *Ran* (counts) · prior 01 #9, #13, A2-10, C2-9
- **158 colour literals are left** (65 in views, 93 in css), from 290 on 2026-12-03, and the gate stops new ones. `css/timeline.clj` (34) and `css/canvas.clj` (17) hold most.
- `views/components/preview.clj:330` still builds an alpha with `(str zone-color "40")`.
- `canvas_interaction.clj:497` sets the cursor with `.setStyle`, over the `:style` cljfx owns.
- `docs/CLJFX_STATE_MANAGEMENT.md:5` and `:10`, `docs/CLJFX_DEV_TOOLS.md:44` and `dev/laser_show/dev_renderer.clj:4`, `:18` describe `fx/create-app`; `app.clj:93-115` uses `fx/create-renderer`.
- `events/handlers/keyframe.clj:122` logs every keyframe click with its params at INFO.

**Checked and fine:**
- The latency display (`status_bar.clj`, `preview.clj`) draws from the snapshot, not app state.
- Repeated `:fx/key`s in the file browser (two folders both "Reading…") are safe: cljfx numbers repeats.
- Every swept value but finding 4's rendered in the grid, vibes, perform, shows, effects, zones and settings tabs and in both chain editors.

## 3. Proposed improvements

### Quick wins

| # | Steps | Files | Effort | Risk |
|---|---|---|---|---|
| Q1 (finding 2) | One name rule: the item's own `:name`, then `presets/item-name`. Let a list pass a plain `:get-item-name` for the rename field, apart from its label. Calibration labels read `:name` first. Test the row's text after a rename, and that Enter without typing changes nothing | `cue_chain_editor.clj`, `list.clj`, `tabs/projectors.clj`, `cue_chain_list_test.clj` | S | Low |
| Q2 (finding 3) | Use `chains/sole-selected`; with several selected, show the "Select an effect" placeholder. Add a test with two selected | `cue_chain_editor.clj`, `item_effects_test.clj` | S | Low |
| Q3 (finding 4) | `kf/filled` gives a keyframe with an unreadable position a finite one; opening a show drops a length that isn't finite; the group row falls back to grey. Turn the render sweep into a unit test beside `open-sweep-test`, sharing its fixture | `animation/keyframes.clj`, `timeline/model.clj`, `group_matrix.clj`, NEW `test/laser_show/views/open_render_sweep_test.clj` | S–M | Low |
| Q4 (finding 5) | Drop `:button-cell` from `text/cells`, or use a cached `:converter` for text-only combos. Test that the toolbar's button cell survives a state change, and that prompt text still shows | `views/components/text.clj`, `rekordbox_import.clj` | S | Low |
| Q5 (finding 7) | Remove `:cue-chain` from `cell-display-data`; an `effect-cell-lines` sub; pass `:ui-modes`, not `:dialog-data`; one `timecode-problems` sub. Add an `each-render` case for each | `subs.clj`, `subs/shows.clj`, `grid_cell.clj`, the two chain editors, `effect_parameter_editor.clj`, `effect_param_ui.clj`, `custom_param_renderers.clj`, `device_chain.clj` | S–M | Low |
| Q6 (findings 10, 11, 12) | Delete the dead state and props; build the gradients at one fixed width; reset `:projector-effect-ui-state`; ILDA lasers and title from subs; correct the four doc passages; `with-alpha` in the preview; the keyframe log to DEBUG | as listed in those findings | S | Low |

### Medium refactors

- **M1. A double-click edits without playing (finding 1).** After decisions 2 and 3: remove the count-2 branch, add ⌥-click, change both hints, and make the Master refuse a click. Tests as 01 QW1 names them. Files: `grid_cell.clj`, `tabs/grid.clj`, `tabs/effects.clj`, `events/handlers/effects.clj`. **S–M**, low risk, but it changes a habit.
- **M2. Timeline toolbar and header take stable fns and narrow props (finding 6).** Move the zoom, fit and wheel fns to the top level over `swap-state`; give the header `:scroll-y` only and the toolbar `:zoom` and `:width`. Pin it with a body count on one wheel tick. Files: `timeline_editor.clj`, `timeline/toolbar.clj`, `timeline/header.clj`. **M**, low risk.
- **M3. Toggles decided by the handler (finding 9).** `:toggle? true`, as Snap does, and `applied-control` for Uniform and Smart. Leave SHOW LOCK out unless the owner agrees: tech-debt 12 D1 ★ keeps it as it is. **S–M**, low risk.
- **M4. The list drag from state (finding 8).** Delete the hand-set classes and the global node; draw from `[:list-ui]` as the rig strip does. Files: `list_dnd.clj`, `list.clj`. **M**, medium risk: it needs a real drag on macOS and Windows (`plans/2026-11-25-manual-checks.md`).

### Larger efforts

- **L1. Keyframe selection out of the show (finding 10).** Move it to `[:ui]` and delete the history code that hides it. No migration: old files' key is ignored. **M–L**, medium risk (undo). Needs cljfx review question C2-1.
- **L2. Theme tokens.** `plans/2026-12-04-tech-debt/01-theme-tokens.md@3feab830` already covers the last 158 literals. Start with `css/timeline.clj`. **L**, in small pieces, visual drift only.

**Owner questions**
1. *How is a filled cell edited?* ★ A click plays at once; the right-click menu or ⌥-click edits; a double-click adds nothing. The other choice undoes the first click, so the light still flashes.
2. *Can a click switch the Master off?* ★ No; its editor's On box does.
3. *Is a keyframe's selection saved with the show?* ★ No.
4. *The keyframe timeline's playhead has never drawn: wire it up or delete it?* ★ Delete it; feeding it a live phase is a feature of its own.

## 4. Suggested order of work

1. **Q1, Q2, Q3**: bugs with a repro, independent of each other.
2. **M1** as soon as questions 1 and 2 are answered. It is the only item here that changes light on stage.
3. **Q4, Q5**, then **M2**. Measure with the one agent alone on the machine before claiming a speed gain.
4. **Q6**, **M3**, then **M4** with its desktop check.
5. **L1**, then **L2** as filler.

| Item | Depends on |
|---|---|
| Q3 | animation/effects (`keyframes.clj`) and events/state (`timeline/model.clj`); testing for the sweep's shared fixture |
| M1 | events/state: `events/handlers/effects.clj` |
| Q6, L1 | events/state: `state/domains.clj`, `state/persistent.clj`, `state/history.clj` |
| M3 | input/triggers: `vibes/engine.clj` for AUTO |
| none | output pipeline |

## 5. Earlier findings

### `plans/2026-12-03-improvement-review/01-views-ui.md`

| # | What | Now |
|---|---|---|
| 1 | Double-click plays or toggles first | **Open**: finding 1, waiting on decisions 2 and 3 |
| 2 | A list takes text from other apps | **Fixed**: private format, `list_dnd.clj:27-33` |
| 3 | Inspector numbers let NaN in | **Fixed**: `beats-field` (`timeline/inspector.clj:37-47`) commits on focus loss and refuses a non-finite number (`parse-number-text`). I didn't recheck the model's ops for one sent another way |
| 4 | Preview cells say "No Preview" while lasers draw | **Partly**: `preview.clj` `empty-message` now says why. The default cells are the same |
| 5 | Perform pain points P1–P8 | **Partly**: learning moved to Perform, STEP pad, one status line. The laser strip and next pick aren't built |
| 6 | Rig strip cut short with nothing selected | **Fixed**: `:card-selected?`, `tabs/projectors.clj` `default-divider` |
| 7 | A typed name dropped on focus loss | **Fixed**: `7ec6bd0f`, `01cdd279`, `e0a08126`. Finding 2 is a separate fault in the same field |
| 8 | Toggles send the drawn value | **Open**: finding 9, now with Smart too |
| 9 | Colour literals | **Partly**: gate in place, 290 → 158 |
| 10 | Unused CSS classes | **Mostly fixed**: a rescan finds one or two real candidates (`visual-editor-coord`); the other names are JavaFX's or built with `str` |
| 11 | Reflection in the lists | **Fixed**: neither file is in the baseline; 10 view warnings remain, in five files |
| 12 | Colours parsed on each draw | **Mostly fixed**: cached in `css/canvas.clj`; `keyframe_timeline.clj` still makes a font per tooltip |
| 13 | Small leftovers | **Partly**: `inline_edit` fixed; the alpha string, `.setStyle` and `layout-config` are left |
| 14 | Missing UI tests and ids | **Partly**: name fields have ids. No test for findings 1 to 3 |

### `plans/2026-12-14-cljfx-review/`

No commit has built its plan. Rechecked at `853fac6b`:

| State | Findings |
|---|---|
| **Open**, in a finding above | A1-1, A1-2, A1-4, A2-1, A2-2, A2-5, A2-8 (cursor), A2-9, A2-10, B-1, B-2, B-3, B-5, B-9, C1-1, C1-2, C1-3, C1-4, C2-1, C2-2, C2-7, C2-8, C2-9 |
| **Open**, nothing to add | A1-3 (58 fresh `:on-change`/`:on-commit` fns, was about 50), A1-5, A2-4 and C2-6 (the preview's hand-made zone popup), A2-6, A2-7, B-4, B-6, B-8, B-10, B-11, C2-3, C2-4, C2-5, C2-10 |
| **Fixed** | A1-7: the place list sends ops (`0bd7e7cf`), and its editor is since deleted |
| Not rechecked | A1-6, A1-8, A1-9, A2-3, B-7, C1-5 |

### Stale plans

- `plans/2026-12-04-tech-debt/12-view-components.md` was last checked at `70b87435`. Its P3 is built; the rest overlaps findings 9 and 12. Re-check it or fold it into this plan.
- `plans/2026-12-04-tech-debt/01-theme-tokens.md@3feab830` counts from 298 literals; 158 are left.
- The cljfx review cites `plans/2026-12-14-ui-consolidation-review/`, which isn't in this tree, so its L-9, Y-7 and T-4 references lead nowhere.
