# 01 · Visual editors

Read at `120e3daba`. Scope: `src/laser_show/views/components/visual_editors/**` (paths below are relative to it unless they start with `src/`, `events/`, `timeline/` or `input/`, which are under `src/laser_show/`). *Ran* means a scratch probe outside the repo that called the real canvas callbacks and the real event pipeline headless; no app and no UI test was run.

## 1. Summary

**Verdict: the foundation is healthy; the debt is in what each editor builds on it.** `interactive-canvas` owns the press, the pump, undo, blur and Escape once, for every canvas, and the timeline's gesture, hit-test and layout code is pure and shared with the keyframe lane. What sits above that is written again in each canvas: pixel transforms, arrow keys, angle drags and key lists. The copies disagree, and four of the disagreements are bugs a user can meet. The most expensive one is in the timeline: three separate time selections, two of which can be live at once, so Delete can remove something other than what was selected last, and the README's way to swap takes no longer works.

## 2. Findings

### 1. The timeline has three time selections, and commands disagree about which one they read

**Kind:** parallel concept. **Severity:** High. ***Ran*** (the three failures marked below) and *Read*.

| State key | Made by | Shape | Read by |
|---|---|---|---|
| `:time-selection` | a plain drag on a track or take lane (`timeline/gesture.clj:212`, step `:433`) | `{:from :to :lanes [{:track :take}]}` | cut, copy, paste, duplicate, split, delete, nudge, all time commands, Enter |
| `:range` | Alt-drag, or any drag on a take while a range exists (`timeline/gesture.clj:27`, `:242`) | `{:track-id :take-id :start :end}` | swap take, comp by clicking a take, Enter |
| `:auto-selection` | a drag on an automation lane (`timeline/gesture.clj:178`, step `:410`) | `{:lanes [lane-id] :start :end}` | automation copy, paste, delete, shape, simplify |

Each has its own setter (`events/handlers/timeline.clj:164`, `events/handlers/timeline/region.clj:82`, `events/handlers/timeline/automation.clj:283`), pruning in `events/handlers/timeline/common.clj`, and painter: `draw-range!` (`timeline_editor.clj:82`), `draw-time-selection!` (`:116`), `draw-selection-band!` (`timeline/draw.clj:358`). The first two painters have the same body.

**Where they disagree:**
- **Swapping takes is broken for a plain drag** (*Ran*). README, "Takes and comping", says to drag a range on a take, then Enter, or Ctrl/Cmd+↓ for the next take. A plain drag now makes a `:time-selection`. Enter was taught to read both (`handle-comp-range`, `events/handlers/timeline.clj:180`); Ctrl/Cmd+↓ wasn't (`timeline/canvas_input.clj:557`), so it returns nil and nothing happens. `7b54c7a83` changed the drag. The UI test stays green because it dispatches `:timeline/select-range` itself (`test/laser_show/ui_test/takes_test.clj:138`).
- **Delete acts on the older selection** (*Ran*). `handle-select-range` clears the clip selection but not `:time-selection`. Select beats 4 to 8 on the main lane, then Alt-drag a range on Take 1, then Delete: the main lane's clip goes. The other order also leaves both live.
- **Select Loop leaves an automation selection live** (*Read*). `handle-select-loop` (`region.clj:287`) sets `:time-selection` without clearing `:auto-selection`, and Delete asks for the automation selection first (`canvas_input.clj`, `on-key`).

**Root cause:** `:time-selection` was added beside `:range` instead of replacing it, and "only one of these at a time" is kept by hand, by a `dissoc` in each handler.

**Fix, in two steps:**
1. One setter in `events/handlers/timeline/common.clj`, `(select-one state show-id kind value)`, which clears the others. Every handler that makes or clears a selection goes through it. This alone fixes Delete and Select Loop.
2. Delete `:range`. It is a `:time-selection` with one lane. Swap take, comp by click and `main-range-on` read that; `range-start`, `:timeline/select-range`, `range-row?`, `draw-range!` and its pruning go. Keep `:auto-selection` as a separate value: its lanes are parameters, not tracks, and its commands differ.

**A decision step 2 needs:** clicking a take comps it into a range on the main lane. If a plain drag counts as that range, a click after an ordinary time selection starts to comp. ★ Require the modifier (Alt-click) for it, so a click never edits by surprise.

**Files:** the handlers `timeline.clj`, `timeline/{common,region,automation,poses}.clj`; the views `timeline_editor.clj`, `timeline/{gesture,canvas_input}.clj`; `timeline/takes.clj`; README. **Size:** step 1 S, step 2 M. **Risk:** medium, many key paths. **Held by:** `timeline_handlers_test`, `gesture_test`, `canvas_input_test`, `takes_test` (its swap test should make the selection by dragging).
**Tried to refute it:** looked for a reason to keep both in `docs/`, the commit message and the open `2026-12-29-*` timeline plans; found none. The Enter fallback shows the gap was noticed for one key only.

### 2. The spatial canvas draws calibration's corner handles mostly off the canvas, and squashes a shape dragged to the edge

**Kind:** parallel concept, with a bug in one copy. **Severity:** Med. ***Ran.***

Five editors each map a y-up square to pixels and back:

| Editor | Where | Inset for handles at the edge | Moving a whole shape |
|---|---|---|---|
| spatial (translate, corner pin, clip, grid warp) | `spatial_canvas.clj:11`, `:17` | **none** | **each point held to the bounds alone** (`:239`) |
| warp | `warp_canvas.clj:58` to `:78` | 10 px and a readout strip | – |
| curve | `curve_canvas.clj:16`, `:22` | padding | – |
| scale | `scale_canvas.clj:30`, `:34` | margin | – |
| safety zone | `src/laser_show/views/components/safety_editor.clj`, `->px` to `<-py` | 10 px | the movement is held, so the shape keeps its size (`move-rect`) |

**What goes wrong,** both in a laser's calibration card, where Corner Pin has bounds of ±1 and its resting corners are exactly ±1:
- The four handles are centred on the canvas's own corners (0,0 to 116,116), so three quarters of each is cut off. By the drawing code, the TL, TR and BR labels fall outside too (*Read*). Grid Warp's border nodes have the same problem.
- Drag inside the shape to move it right by 0.2: the left corners move to -0.8 and the right ones stay at 1.0. The output is squashed instead of moved. The timeline's poses also hold the movement, not each item (`timeline/poses.clj`, `moved`), so spatial is the odd one out.

**Fix:**
- NEW `visual_editors/plane.clj`, pure: a plane is `{:width :height :bounds :inset}`, with `->px`, `<-px` and `held-delta` (the largest part of a movement that keeps every point inside). Spatial, curve and the safety editor use it; warp gives it bounds that follow its furthest handle.
- Spatial gets an inset and moves shapes by `held-delta`.
- Leave scale's transform alone: it measures from the centre in scale units, a different mapping.

**Files:** new `plane.clj`; `spatial_canvas.clj`, `curve_canvas.clj`, `warp_canvas.clj`, `sizing.clj` (the inset); the safety editor last or not at all. **Size:** S for the two spatial fixes, M with the shared plane. **Risk:** low. Tests that click a spatial canvas at a computed pixel must take it from the plane. **Held by:** `hit_test_test`, `drag_preview_test`, `sizing_test`.
**Tried to refute it:** cue-side Corner Pin uses its wider parameter range, so its resting corners are inside the canvas; only the calibration card shows the clipping. `safety_editor.clj` is a view and isn't in the safety stage's file list, but it edits the safety zone, so moving it onto the plane needs its own look. The fix changes where handles are drawn, not what calibration does.

### 3. Holding an arrow key in a visual editor wipes the undo history

**Kind:** parallel concept. **Severity:** Med. ***Ran.***

Six canvases turn arrow keys into a step, each with its own code: `rotate_canvas.clj:190`, `hue_canvas.clj:107`, `hue_shift_canvas.clj:93`, `scale_canvas.clj:215`, `spatial_canvas.clj:279`, `warp_canvas.clj:202`. The keyframe lane and the timeline have two more (`keyframe_timeline.clj:340`, `timeline/canvas_input.clj:585` to `:593`).

- **The bug:** a drag is one undo step, but each repeat of a held arrow key is a step of its own. 60 repeats, 33 ms apart, on Translate left 50 undo steps, which is the whole stack (`default-max-depth`). Everything done before is gone from Undo.
- **Only the timeline's clip nudge gets this right:** `events/handlers/timeline/region.clj:322` and `:330` give a `:history/coalesce-key`. The pose nudge (`events/handlers/timeline/poses.clj:111`) doesn't.
- **A leftover:** spatial's `:on-key` returns `:preview-value` (`:314`), which `interactive-canvas` never reads for a key.

**Root cause:** `interactive-canvas` knows what a drag is but not what a nudge is, so each canvas answers that itself, and undo was never part of the answer.

**Fix:** an `:on-nudge` callback on `interactive-canvas`, called with `dx dy` in -1, 0 or 1 and `coarse?`. The canvas owns the arrow keys, claims them, and tags the dispatch with `:history/coalesce-key [:canvas-nudge canvas-id]`. The pipeline already honours that key on an event (`events/handlers/history.clj`, `record`). Each editor keeps only its step sizes. `:on-key` stays for Tab, Delete and the timeline. Give the pose nudge a coalesce key in the same change.

**Files:** `canvas_interaction.clj`, the six canvases, `keyframe_timeline.clj`, `events/handlers/timeline/poses.clj`, `docs/VISUAL_EDITORS.md`. **Size:** S to M. **Risk:** low; two nudges within a second become one step, as for clips. **Held by:** `ui_test/keys_test`, `ui_test/canvas_interaction_test`, `ui_test/warp_editor_test`.
**Tried to refute it:** the handlers for `:chain/update-*` set no coalesce key either, and no doc says one step a key press is wanted.

### 4. The angle editors each do a drag their own way, and both lose or invent turns

**Kind:** parallel concept. **Severity:** Med. ***Ran.***

- **Rotation** (`rotate_canvas.clj:14`) takes the pointer's absolute angle, which is always -180° to 180°, though the parameter and the clamp run -360° to 360° (`:30`). Pressing the handle of a rotation at 270° sets it to -90°. A drag from 179° to 181° jumps to -179°. A still picture looks the same; between two keyframes the shape now turns the other way.
- **Hue Shift** (`hue_shift_canvas.clj:85`) adds up movement with no limit, though the parameter is -180° to 180°. Dragging one strip's width twice in the compact editor stores 572.7°. The canvas then says "Shift: -147°" (it wraps for display, `:50`) while the label below says "Shift: 572.7°" (`custom_param_renderers.clj`, `shift-text`).
- **Hue Shift's strip also slips under the pointer.** The drag divides by the canvas's width, but the strip is 54 px narrower (`:18`). One strip's width of drag gives 286° compact and 314° full, not 360°.

**Root cause:** no shared idea of an angle being dragged: which turn it is on, and what range it must stay in.

**Fix:** a small pure helper, `turned [from pointer-delta lo hi]`: add the shortest way round from the last pointer angle, then hold to the range (Rotation) or wrap into it (Hue Shift). Rotation keeps the last pointer angle in its drag state, as Hue Shift keeps `:last-x`. Hue Shift divides by the strip's width, taken from one place that drawing also uses. Hue (`hue_canvas.clj`) stays as it is: it is a position on a line, not a turn.

**Files:** `rotate_canvas.clj`, `hue_shift_canvas.clj`, `canvas_interaction.clj` or a new `angle.clj`. **Size:** S. **Risk:** low. **A choice to confirm:** a click on the dial away from the handle should still jump there, by the shortest turn. **Held by:** `drag_preview_test` (its -90° row starts from 0° and stays true).
**Tried to refute it:** the colour effect wraps the angle itself, so static output is right. The stored value, the readout, keyframes and curves are what go wrong.

### 5. The timeline canvas keeps 15 keys it doesn't use, because its keys are listed by hand in several places

**Kind:** architecture. **Severity:** Med. ***Ran.***

A key of the timeline is written in: `:claimed-keys` (`timeline_editor.clj:560`), `make-on-key`'s `cond` (`:378`), `input/on-key`'s `cond` (`timeline/canvas_input.clj:436`), the menu and tooltip texts, and the README. Space and Escape are written once more for when the canvas isn't focused (`src/laser_show/views/dialogs/timeline_cue_editor.clj`, `handle-transport-key`).

- **The bug:** the claims mean "a learned trigger on this bare key doesn't play while the canvas has the focus" (`input/keyboard.clj`, `decide`). Of the 39 claimed keys, 15 do nothing without Ctrl/Cmd: D, E, F, G, I, J, L, R, T, V and 1 to 5. A HIT learned on D is swallowed: it doesn't play, and the editor does nothing with it. Presses with Ctrl/Cmd or Alt are never triggers, so they need no claim.
- `plans/2026-12-29-editor-keyboard-focus/00-plan.md` already states the intended rule: "Keys the editor doesn't use always play", and lists only A, B, C, S, U, Z, X, H, W and 0 as the editor's letters.

**Fix:** one table, `timeline/keymap.clj`, of `{:key :mods :when :do}` rows, where `:do` is an event or a viewport action. `:claimed-keys` is the set of its bare rows, one lookup replaces both `cond`s, and menus take their shortcut text from the row. Land the 15-key fix first by itself: it is one line.

**Files:** `timeline_editor.clj`, `timeline/canvas_input.clj`, new `timeline/keymap.clj`, later `timeline/toolbar.clj`. **Size:** S for the claims, M for the table. **Risk:** low to medium: the order of the `cond` carries meaning for Delete, Enter and Escape, so keep those as functions. **Coordinate** with the open plans `editor-keyboard-focus`, `escape-blackout` and `time-commands-menu`, which edit the same lines. **Held by:** `canvas_input_test/on-key-table-test`; add a row that each claimed key does something bare.
**Tried to refute it:** during a recording the claims are ignored, so this bites only outside one.

### 6. The keyframe lane and the pose lane edit the same data by different rules

**Kind:** parallel concept. **Severity:** Med. *Read.*

Both edit `[:keyframe-modulator :keyframes]` of an effect. The card shows the keyframe lane (`keyframe_timeline.clj`, `events/handlers/keyframe.clj`); on the timeline the same keyframes are poses (`timeline/gesture.clj` `pose-start`, `timeline/poses.clj`, `events/handlers/timeline/poses.clj`). Drawing, snapping and Shift-drag are already shared. The edits aren't:

| With several selected | Keyframe lane | Pose lane |
|---|---|---|
| Drag | moves the one under the pointer | moves them all |
| Left, Right | moves one, to the next grid line | moves them all, by a grid step |
| Dropped on another | both stay, at one position | takes its place |
| Delete the last one | refused | turns keyframes off and keeps its values |
| Copy, paste | none | yes |

**Root cause:** `keyframes/moved` moves one keyframe; when poses needed groups, a second set of edits was written in `timeline/poses.clj` (`added`, `moved`, `deleted`, `shaped`) instead of widening the first.

**Fix:** put the group edits in `animation/keyframes.clj`, in positions, with the bounds as an argument. `poses/edited` turns beats into positions, handles loops and calls them; the keyframe handler calls the same ones. Keep the two gestures and the two event families apart: one lane previews live on the lasers, the other commits on release, and that is intended.

**Needs a decision:** which column is right. `docs/VISUAL_EDITORS.md` describes both, so neither is an accident. ★ The pose lane's, as it is newer and matches how clips behave.

**Files:** `animation/keyframes.clj`, `timeline/poses.clj`, `events/handlers/keyframe.clj`, `keyframe_timeline.clj`, the doc. **Size:** M to L. **Risk:** medium: a dragged keyframe is found again by its value (`:held`), which has to become a set. **Held by:** `poses_test`, `keyframe_timeline_test`, the keyframe handler tests, `ui_test/modulator_editor_test`.

### 7. The point editors keep the selected point under two names, and one goes dead

**Kind:** jank. **Severity:** Low. *Read.*

- `spatial_canvas.clj:174` sets `:keyboard-selected-id` once, when the node is made; warp calls the same thing `:selected-id`. If the point goes away (Grid Warp from 5 to 3 columns with node `[4 4]` selected), the arrow keys do nothing until Tab or a click, and no point shows as selected.
- **Right-click differs by editor:** Rotation and Scale reset, Warp resets one handle, Curves delete a point, and Translate, Corner Pin, Clip and Grid Warp do nothing, although spatial has an `:on-reset` option for it (`:163`, `:204`). None of its four callers passes it.

**Fix:** use the first point when the stored id isn't among the points; one name for it. Delete `:on-reset` from spatial, or pass it from all four callers. **Size:** S. **Risk:** low.

### 8. Row boilerplate in the timeline

**Kind:** reuse. **Severity:** Low. *Read.*

- **A row's lit span in pixels** (`x0` and `x1` from `:lit`, held to the canvas) is worked out in six painters in `timeline/draw.clj` (`:379`, `:411`, `:430`, `:521`, `:607`, `:628`), and again in `timeline/recording.clj` (`draw-run!`). Make it `layout/lit-px [view row width]`. `draw-effect-row!` holds it to 2 px outside, so it keeps its own.
- **A header row's six size props** are repeated in six row builders in `timeline/header.clj` (`:354`, `:535`, `:577`, `:614`, `:644`, `:709`). One `row-size [h]` map to merge.
- **`op-event`** is defined in `timeline/header.clj:65`, `timeline/inspector.clj:26` and, with a target, `timeline/device_chain.clj:33`; `apply-op!` twice.

**Size:** S. **Risk:** low. Worth doing only with other work in these files.

### Earlier findings still open

- **C2-5** (`2026-12-14-cljfx-review/05-state-half2.md`): the global comp-regions cache, `timeline_editor.clj:94`.
- **A2-7** (`02-idioms-half2.md`): each canvas lists by hand what its drawing depends on (`:draw-key`).
- **02-idioms-half2, `:62`:** Scale's Uniform and Smart checkboxes send `(not shown)` instead of the box's own value, `custom_param_renderers.clj:428`, `:434`.

## 3. Looked at and left alone

- **`interactive-canvas` itself** (574 lines, many options): the pump, settling and press-end table each answer a real race, and every caller gets them free. Splitting it would spread the ordering rules.
- **Two layers of gesture** (canvas press, then `timeline/gesture.clj`): the inner one is pure and tested without JavaFX.
- **Warp as a spatial canvas:** its view follows the furthest handle, its lines are curved and its handles may leave the canvas. A shared plane (finding 2) is enough; one component would be mostly flags.
- **Pan and zoom:** only the timeline has them, in one place (`timeline/viewport.clj`, `timeline/layout.clj`), and the keyframe lane uses the same layout. No second copy.
- **`nearest-within` and the timeline's `near-point`:** the second allows a point exactly at the limit and lives in a pure namespace. Four lines each.
- **The hover cursor set with `.setStyle`:** decided twice (`2026-12-04-tech-debt/12-view-components.md`, `as-built-w5-views.md`).
- **Three drop targets for browser items** (canvas, header, device chain): where a drop lands is decided once, in `timeline/drop.clj`; the rest is wiring for different nodes.
- **Live edits leave out calibration and the mesh event:** deliberate, `events/live_edits.clj`. Grid Warp exists only in calibration.
- **`follow!` writing the scroll back from a painter:** guarded, and reviewed as sound.

## 4. For other areas

- **Views (02):** the timeline's rename field (`timeline/header.clj:146` to `:190`) is one of the copies in that report's finding 1.
- **Events:** `events/handlers/timeline.clj:132` (`handle-escape-or-estop`) repeats the canvas's Escape rule and differs: it counts an automation selection on a hidden lane, the canvas doesn't. `plans/2026-12-29-escape-blackout` removes that path.
- **Events:** `events/handlers/keyframe.clj` has its own `update-spatial-params`, `reset-params` and colour write beside `events/handlers/chain/params.clj`. They differ only in where the params are.
- **Any handler reached by a key that repeats** needs a coalesce key (finding 3). Worth a check in the step grid and the lists.

## 5. Not read

- `src/laser_show/timeline/layout.clj`, `timeline/automation.clj` and `timeline/takes.clj`: only the parts the findings touch.
- The rest of `safety_editor.clj` after its canvas maths, and the step grid's painting.
- `timeline/browser.clj`, `timeline/toolbar.clj` and `timeline/inspector.clj` were read for structure, not line by line.
- No UI test, no live app and no pictures: the clipped handles in finding 2 are from coordinates, not a screenshot.
