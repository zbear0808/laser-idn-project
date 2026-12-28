# Keyframe editor: the look and feel of the automation lane

**Status:** In progress (2026-12-28)   **Last verified against:** `168adab6a`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-03-ux-review/02-building-looks.md` BL-4 (no curve, no playhead)

## Start here

The keyframe editor becomes one automation lane: ruler, grid, orange curve, square white points, value readout. It draws one parameter of the effect at a time, with the others as faint curves behind it. Every setting it has today stays.

The owner approved D1–D9, all ★ (2026-12-28), and the automation-editor branch has landed (`168adab6a`). Three lanes (§9) fork from `keyframe-editor/plan`; the session that owns `keyframe-editor-visuals/lane` integrates. Next is P0, P1 and P4, side by side.

Landed since this was written: `layout/drawn-segment` gives the points a segment is drawn through, and hit-testing already follows bent segments, so §3's note on that weakness is out of date and the keyframe lane can use the same function.

Short names used below: **panel** is `views/components/visual_editors/keyframe_modulator_panel.clj`, **canvas** is `views/components/visual_editors/keyframe_timeline.clj`, **handler** is `events/handlers/keyframe.clj`, **draw**, **gesture**, **input** are `draw.clj`, `gesture.clj`, `canvas_input.clj` in `views/components/visual_editors/timeline/`, and **layout** is `timeline/layout.clj`.

## 1. Current behaviour

A keyframe is `{:position 0..1 :params {every param} :interpolation mode}`. The panel draws diamonds on a bar. It shows no values between them, so the shape of the movement can't be seen.

The panel is only ever shown compact. `:size :full` is passed by `views/dialogs/reroute_editor.clj:33` alone, and a Reroute's only parameter is fixed, so it gets no panel (`views/components/effect_parameter_editor.clj:82-84`).

Measured headless at `c383ec235`: the canvas is 264 × 52 px in every host, inside a panel 456 px wide in the Effects Chain editor and 284 px in a timeline card. In a card at 1400 × 900 the canvas is cut off at the bottom edge and needs a scroll.

### 1.1 Inventory

"Where it goes" is its place in the new design. **T#** is a test to write first (P0, §8). UI tests are in `laser-show.ui-test.modulator-editor-test` unless named.

**Panel and settings**

| What | Today | Where it goes | Test that holds it |
|---|---|---|---|
| Keyframes on/off, `#keyframe-enabled` | panel:118-143 | Header row, for every driver | `immediate-undo-of-modulate-restores-keyframe-editor-test` |
| No on/off box while the driver is spatial, only "Spatial keyframes" | panel:129-135 | Fixed: the box is always there | T1 records today; P2 changes it |
| Turning on makes two keyframes and switches ∿ modulators off | handler:93-114 | Unchanged | `keyframe-handlers-test/handle-toggle-enabled-test` |
| ∿ switches keyframes off; no ∿ while they are on | `events/handlers/modulator.clj:51-55`, `effect_parameter_editor.clj:106,120` | Unchanged | `modulator-handlers-test/test-toggle-on-disables-active-keyframes` |
| No panel for an effect whose parameters are all fixed | `effect_parameter_editor.clj:82-84` | Unchanged | T2 |
| Driver, `#keyframe-driver`: Time, Point Index, Position X, Position Y, Radial | panel:15-31, 92-97 | Header row, left | Radial only: `new-keyframes-show-normalize-as-they-play-test`. T3 |
| Period, `#keyframe-period`, 0.25 to 64 | panel:195-197 | Settings row under the lane | Shown only: `compact-editors-test`. T4 |
| Unit, `#keyframe-time-unit`: beats, seconds | panel:199-202 | Same | Shown only. T4 |
| Loop, `#keyframe-loop-mode`: loop, once | panel:213-214 | Same; the ruler's loop band shows it too | T4 |
| Restart on, `#keyframe-restart-on`, eight sources | panel:215-216, `animation/modulators.clj:24-29` | Same | `keyframe-restart-on-combo-test` |
| Edge, `#keyframe-edge`: Clamp, Wrap (spatial only) | panel:33-43, 99-104 | Same; D9 | T5 |
| Repeats, `#keyframe-repeats`; Scroll, `#keyframe-scroll` | panel:234-235 | Same | `repeats-and-scroll-show-for-a-spatial-driver-test` |
| Normalize, `#keyframe-normalize` (Radial only) | panel:106-116, 236-240 | Same | Display: as Driver. Click: T3 |
| Moves, `#keyframe-moves`: Still, Forward, Back | panel:219-243 | Same | `moves-shows-for-a-spatial-driver-test` |
| Spatial Period shows only while moving, Unit while moving or scrolling | panel:244-245 | Same rule | The two tests above |
| A refused or undone setting shows its stored value again | `applied-control`, panel:82-86 | Same wrapper on every control | `keyframe-interp-choice-refreshes-on-undo-test` |

**Canvas**

| What | Today | Where it goes | Test that holds it |
|---|---|---|---|
| Percent ruler, 0 to 100 % | canvas:55-69 | Percent for spatial drivers. Time drivers show beats or seconds; the percent stays in the readout and the selected line | `keyframe-timeline-test/position-text-reads-any-number-test` |
| Click a keyframe: select it | canvas:166-171 | Same (D2) | `keyframe-timeline-selects-adds-and-deletes-test` |
| Drag a keyframe along time, past others | canvas:181-193 | Same, and up/down changes the value | `a-dragged-keyframe-is-the-selected-one-test`, `drag-preview-test`, `canvas-interaction-test/the-keyframe-dragged-past-another-stays-highlighted-test` |
| The dragged keyframe is found by value, so a late event can't move another | canvas:190-191, handler:169-173 | Same `:held-after` | `keyframe-handlers-test/move-by-value-test` |
| A drag renders live and is one undo step | `events/live_edits.clj:11-14` | Same | `live-edits-test/render-state-equals-the-commit-test` |
| Click empty space: add a keyframe and select it | canvas:173-177, handler:133-150 | D3, D4 | `keyframe-timeline-selects-adds-and-deletes-test` |
| Right-click a keyframe: delete it, never the last one | canvas:162-164, handler:175-190 | Menu and Delete key (D2) | Same test; `handle-delete-keyframe-test` |
| Hover: larger marker, percent tooltip, hand cursor | canvas:107-122, 195-199 | Hover readout and cursor, as the lane | T6 |
| Pick radius 15 px | canvas:124-130 | 5 px on a point as the lane, or 15 px sideways along a keyframe's stem | `hit-test-test/keyframe-hit-test`, rewritten |
| Keyboard | None: with no `:on-key` the canvas never takes focus (`canvas_interaction.clj:425-438`) | Delete, Escape, Left, Right | New in P3 |
| The canvas has no id | canvas:138 | NEW `#keyframe-lane` | New in P2 |

**Selected keyframe and values**

| What | Today | Where it goes | Test that holds it |
|---|---|---|---|
| "Selected: Keyframe 2 @ 50%" | panel:277-284 | Same text, row under the lane | `keyframe-value-spinner-follows-selected-frame-test` |
| Value, `#keyframe-value`: the effect's **first** parameter only | panel:286-299, 336 | Same control, for the parameter the lane shows | Same test |
| No Value for a parameter that isn't a number | panel:63-76 | Same | `keyframe-modulator-panel-test/numeric-value-factory-test` |
| Interp, `#keyframe-interp`, five modes per keyframe | panel:49-61, 301-315 | Same control, and on the lane (D6) | `keyframe-interp-choice-refreshes-on-undo-test` |
| Every other parameter of the keyframe, in the effect's own controls below (sliders, fields, dial, warp, colour) | `effect_parameter_editor.clj:37-39, 51-79` | Unchanged | `keyframe-field-stores-a-typed-number-test`, `warp-edits-the-selected-keyframe-test`, `set-color-picker-edits-the-selected-keyframe-test` |
| Reset buttons act on the selected keyframe | `effect_param_ui.clj:18-22`, handler:247-252 | Unchanged | `reset-params-sets-the-addressed-keyframe-in-one-step-test` |
| Selection is per effect and per editor, never saved | handler:37-45 | Unchanged | `each-effect-and-each-editor-keeps-its-own-selected-keyframe-test`, `compact-editors-test/each-timeline-card-keeps-its-own-selected-keyframe-test` |
| Undo and Redo bring back the selected keyframe | `state/history.clj:285-333` | Unchanged | `undo-and-redo-select-what-was-selected-test` |
| A drag's undo label is "Canvas Edit" | `canvas_interaction.clj:451` | "Move Keyframe" | T7 |
| A keyframe value edit in a show overrides that parameter's automation | handler:365-376 | Same, and for value drags | `timeline-handlers-test/a-keyframe-edit-of-an-automated-param-overrides-it-test` |
| Show lock and calibration rules | `events/show_lock.clj:53-58` | Unchanged | `show-lock-test`, `live-edits-test/projector-effects-are-not-live-test` |

**Not there today:** copy and paste of single keyframes, snapping, several keyframes selected at once, a playhead. Copying an effect carries its whole animation. `clipboard-test/system-text-fills-keyframe-settings-test` holds the text form; the in-app copy is T8.

### 1.2 Two faults found on the way

1. **Edge: Wrap does nothing on a spatial driver.** The control shows only there, but both spatial evaluators always clamp (`animation/modulator_evaluators.clj:221-235, 317-322`). Checked by running both settings: same values. Time does obey it (`animation/keyframes.clj:264`), where the control is hidden. D9.
2. **A spatial animation can't be switched off directly.** You must change the driver to Time first.

## 2. The two editors side by side

| | Automation lane | Keyframe editor today | New design |
|---|---|---|---|
| Ruler | Bars and beats, or time; 36 px (`timeline_editor.clj:186`) | Percent ticks | The lane's ruler: `1 1.2 1.3 1.4`, seconds for seconds, percent for spatial |
| Grid | Bar, beat and sub lines (`timeline_editor.clj:72`) | Five ticks on the bar | Same lines |
| Curve | Orange, 1.5 px, bends drawn (draw:206-242) | None | Same |
| Fill | Lit orange background at 8 %, grey hatch outside the clip (draw:259-285). Nothing is filled under the curve | Dark bar | Lit over the period, hatched margins of 10 px each side, so points at 0 % and 100 % show whole |
| Points | 6 px white squares, orange outline (draw:195-202) | Grey diamonds | Same squares |
| Selected point | No such state; a time band instead | Blue diamond with a pointer | Larger, orange-filled, with a white stem over the lane's height |
| Readout | Label and value, on hover and drag (draw:315-345) | Percent on hover | "X Scale 1.25 · 50%" |
| Snap | Grid, neighbours within 5 px, Cmd/Ctrl skips (gesture:298-304) | None | Same (D5) |
| Shift-drag | Locks an axis, value moves a quarter (gesture:291-296) | None | Same |
| Bending | Alt-drag, any amount (gesture:131-137) | Interp menu, five named shapes | Alt-drag picks a named shape (D6) |
| Loop | Green band on the ruler | Combo only | Combo and band: bright for loop, dim for once |
| Playhead | Red line and triangle (`timeline_editor.clj:348`) | None | Same (D8) |
| Header | Orange "Clip · Scale · X Scale" (`header.clj:562`) | "Timeline:" | Orange parameter picker with the lane's orange edge |

### Where the models differ

- **A keyframe holds all parameters; an envelope point holds one.** The lane shows one parameter. A keyframe's stem says it is one moment for all of them. Dragging sideways moves the whole keyframe. Dragging up or down changes only the shown parameter.
- **Position is 0..1; the lane works in beats.** The lane's "beat" is `position × period`, so `layout`'s maths works as it is. A spatial driver uses 0..1 with percent ticks.
- **Clicking has to select**, because the controls below edit the selected keyframe. In the automation lane a click deletes the point (D2).
- **Shapes are five names; automation also has a number.** D6.
- **The curve is what plays:** missing values, on/off and choice parameters and both edge rules, as `keyframes/eval-keyframe` reads them.

Left out, as they suit long timelines: time selection, draw mode, inserted shapes, zoom and scroll.

## 3. Reuse and sharing

| Existing thing | How it's used |
|---|---|
| `layout/beat->x`, `x->beat`, `value-y`, `y-value`, `ruler-ticks`, `metrics` (layout:298, 301, 578, 585, 462, 17) | As they are, with a view `{:zoom px-per-beat :scroll-beat (- margin) :scroll-y 0}` and a row `{:kind :envelope :y 0 :h 72 :lit [0 period]}`. Seconds use `:mode :time` at 60 BPM |
| `layout/grid-ticks` (layout:382) | Its line spacing moves to NEW public `layout/grid-step`, so snapping lands on the drawn lines |
| `draw-hatch!`, `draw-point-handles!`, `clipped!`, `held-line` (draw:29, 195, 185, 234) | Split `draw-envelope-row!` (draw:259): NEW public `draw-lane-back!` and `draw-lane-curve!`, called by both editors |
| `draw-grid!`, `draw-ruler!`, the playhead part of `draw-overlay!` (`timeline_editor.clj:72, 186, 332`) | Moved to `draw` as public fns; `draw-ruler!` takes the loop brace instead of the show |
| `draw-guide!`, `draw-readout!` (draw:306, 335) | As they are |
| `lane-delta`, `moved-beat` (gesture:291, 298) | Made public: Shift lock, quarter speed, snap and neighbour snap come from the one place |
| `curves/scaled`, `unscaled`, `value-at` (`animation/param_curves.clj:81, 97, 46`), `effects/automatable-specs` (`effects.clj:116`) | Values to 0..1 and back, the line under the pointer, which parameters can be drawn |
| `timeline/keyframe_curves.clj` (on the automation-editor branch, not on master yet) | It already turns keyframes into curve points, edge rules and missing values included. NEW public `shown-curve` there returns one period's points. A spatial driver reads differently and `shown-curve` follows it: ends clamped until P4, a missing number is the default, an on/off or choice keeps its first value (`effects.clj:225-240`) |
| `views/components/measured.clj:26` | The lane fills the panel's width |
| `chain-paths/play-key-of-edit`, `clock-view/ext-clock-redraw` | The playhead |

**Not shared:** the press state machine. `gesture/start` is about shows, clips and take lanes. The keyframe canvas keeps its own small one.

**Hit-testing:** the timeline measures to the straight line between two points (layout:671-696). An eased curve strays up to 0.33 of the value range from it, about 22 px on this lane, more than the 12 px reach. The keyframe lane therefore compares the pointer with `value-at` under it. Bent automation segments have the same weakness today; that goes to the automation-editor owner, not into this plan.

**Staying clear of the automation-editor branch.** It edits `param_curves.clj`, `automation.clj`, `model.clj`, `device_chain.clj`, two handlers and adds `keyframe_curves.clj`. This plan edits none of them before it lands. Afterwards it adds one fn to `keyframe_curves.clj`. It edits `draw.clj`, `gesture.clj`, `layout.clj` and `timeline_editor.clj`, which that branch had not touched when checked. Without that branch, eased segments would be drawn straight.

## 4. The new layout

In a timeline card (284 px):

```text
 Driver [Time      v]                  [x] Keyframes
┃ [● X Scale      v]                          +3 dim    orange edge and text
 ┌──────────────────────────────────────────────────┐
 │  1         1.2        1.3        1.4          2   │  ruler, 36 px
 │  ▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓▓ loop band, green ▓▓▓▓▓▓▓▓▓▓▓   │
 │//│    ┊    ┊  .-■-.   ┊     ┊     ┊     ┊    │//│
 │//│    ┊   .-'   │  '-. ┊  ┌──────────────┐  │//│
 │//■------'  ┊    │     '-. │X Scale 3 · 50%│  │//│  72 px, grid behind
 │//│ - - - - - - -│- - - - ' - - - - - - - - - ■//│  dashed: other params
 └──────────────────────────────────────────────────┘
 Selected: Keyframe 2 @ 50%   Value: [3    ^v]
 Interp: [Ease Out v]
 Period: [4 ^v] [beats v]   Loop: [loop v]
 Restart on: [Its cue's start v]
 ... the effect's own controls, for keyframe 2 ...
```

- `■` is a point and `│` through it is the selected keyframe's stem.
- The lane comes before the settings, so it shows in a card without scrolling. Header, picker and lane take about 170 px of the card's roughly 210.
- In the 456 px editors the rows are the same and wrap less.
- A spatial driver changes the ruler to `0% 25% 50% 75% 100%`, drops the loop band and shows Edge, Repeats, Scroll, Normalize, Moves in the settings row.
- The picker (NEW `#keyframe-param`) lists every parameter that can be drawn. "●" marks those that differ between keyframes. Only those are drawn as faint curves.
- An effect with nothing to draw gets points at mid-height and no curve, so its keyframes can still be selected, moved, added and deleted.
- Colours come from the `tl-*` set in `css/canvas.clj`. The five `:keyframe-*` theme colours and the `kf-*` names go, with their line in `docs/CSS_COLOR_SYSTEM.md`.

### Gestures (all ★ options)

| Input | Result |
|---|---|
| Click a point or its stem | Select the keyframe |
| Drag a point | Move it in time and the shown value. Shift locks an axis, Cmd/Ctrl skips snapping |
| Drag a stem away from its point | Move in time only |
| Click the line | Add a keyframe there; dragging on moves it |
| Double-click elsewhere | Add a keyframe with the shown value at the pointer |
| Alt-drag a segment up / down, Alt-double-click | Ease Out / Ease In, Linear |
| Right-click | Menu: Delete Keyframe, the five shapes, Add Keyframe Here |
| Delete or Backspace | Delete the selected keyframe, never the last |
| Left, Right | Move the selected keyframe one grid line |
| Escape | Cancel the drag |

### Changes per namespace

- **canvas** (existing, refactored in place): the drawing and callbacks above. Pure fns `lane-value`, `hit`, `on-press`, `on-drag`, `on-hover`, `on-key`, `on-context-menu` (NEW), tested without JavaFX. `position-text` stays; `drawn-height`, the marker and bar drawing go.
- **panel** (existing): the new order, the picker, On/Off for every driver. Its own `spatial-driver?` (panel:45) goes, for `kf/spatial-driver?` (`keyframes.clj:97`).
- **handler** (existing): see §6.
- `laser-show.animation.keyframes` (existing): NEW `params-at [config position]`, split out of `eval-keyframe` (`keyframes.clj:256`), which then calls it.
- `laser-show.subs` (existing, `subs.clj:507-511`): `effect-editor-ui` also passes `:keyframe-params`.
- `sizing.clj:19, 42`: `:keyframe-timeline` becomes a height, 108 px.
- `docs/VISUAL_EDITORS.md`: a section on the keyframe lane.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:keyframe-modulator` of an effect | Document, shape unchanged | The existing `:keyframe/*` events | Yes |
| `:selected-keyframes {effect-id idx}` under the editor's `:ui-path` | UI state, unchanged | handler:43-45 | No; undo restores it as today |
| `:keyframe-params {effect-id param-key}` beside it (NEW) | UI state, session only, read through `subs/effect-editor-ui` | `:keyframe/show-param` | No |
| Drag, hover, preview | The canvas's own state, as today | canvas callbacks | No |
| Measured width | `fx/ext-state` in `measured` | JavaFX layout | No |

With nothing picked, the lane shows the effect's first drawable parameter. Today's Value uses the first parameter, which is the same one for every built-in effect that has the panel.

## 6. Events and effects

| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:keyframe/select`, `/delete`, `/set-interpolation`, `/update-param`, `/update-setting`, `/set-driver`, `/set-edge-behavior`, `/set-normalize`, `/toggle-enabled` | Yes (handler:287-363) | panel:318-423; the canvas menu, keys and Alt-drag too | Yes |
| `:keyframe/move {:keyframe :new-position}` with optional `:param-key :value` (NEW keys) | Extended (handler:307) | canvas `on-drag` | Yes |
| `:keyframe/add {:position}` with optional `:param-key :value` (NEW keys) | Extended (handler:304) | canvas click on the line, double-click, menu | Yes |
| `:keyframe/show-param {:param-key}` | NEW | `#keyframe-param` | Yes |

No new effect keys.

- **A value drag and automation:** `edited-keys` compares keyframe *i* before with keyframe *i* after (`timeline/automation.clj:656`), so a drag that reorders keyframes would mark parameters nobody touched. The handler therefore sets the value first, takes the override from that, then moves the position.
- **Clicking the line and dragging on** is one press and one undo step: `:keyframe/add` at the press, then `:keyframe/move` holding the new keyframe.

## 7. Data examples and invariants

Scale, period 4 beats: A `{:position 0.0 :params {:x-scale 1.0 :y-scale 1.0} :interpolation :linear}`, B `{:position 0.5 :params {:x-scale 3.0 :y-scale -1.0} :interpolation :exp-decay}`, C `{:position 1.0 :params {:x-scale 0.0 :y-scale 1.0} :interpolation :linear}`.

| # | Input | Output |
|---|---|---|
| 1 | Drag B from beat 2 to beat 3, value 3.0 to 2.0, X Scale shown | B is `{:position 0.75 :params {:x-scale 2.0 :y-scale -1.0} :interpolation :exp-decay}` |
| 2 | Drag B sideways only | The event has no `:value`; `:params` stays identical |
| 3 | Click the line at beat 1 | New keyframe `{:position 0.25 :params {:x-scale 2.0 :y-scale 0.0} :interpolation :linear}`, selected |
| 4 | Drag to beat 2.93, grid 0.25 | Beat 3.0; with Cmd/Ctrl, 2.93 |
| 5 | Alt-drag segment A–B up by half the lane | A's `:interpolation` is `:exp-decay`; B's stays |
| 6 | Delete with one keyframe left | Nothing changes |

Invariants:

1. **The curve is what plays.** For in-range values, `value-at` of `shown-curve` at `position` equals `eval-keyframe`'s value for that parameter within 1e-9, for all five modes and both edges. On spatial drivers it equals `compile-unified-keyframe-param`'s.
2. A sideways drag never changes a value. A value drag changes one parameter of one keyframe.
3. The preview after a drag equals the stored keyframes after its event.
4. Adding on a Linear or Step segment leaves what plays unchanged. On an eased segment the shape changes a little, as each half eases by itself.
5. Whole-number parameters stay whole.
6. There is always at least one keyframe.

## 8. Tests

**P0, on today's code** (they must pass before anything changes):

- `laser-show.ui-test.modulator-editor-test`
  - T1 `a-spatial-animation-hides-its-enable-box-test` (P2 turns it round)
  - T3 `each-driver-shows-its-own-settings-test`: all five drivers, back to Time, a click on Normalize
  - T4 `period-unit-and-loop-are-stored-test`
  - T5 `edge-choice-is-stored-test`
  - T6 `hovering-a-keyframe-names-it-test`
  - T7 `a-keyframe-drag-is-one-undo-step-test`
- `laser-show.views.components.visual-editors.sizing-test`: T2 `a-fixed-effect-has-no-keyframe-panel-test`
- `laser-show.events.keyframe-handlers-test`: T3 and T5's handler halves, `driver-edge-and-normalize-are-stored-test`
- `laser-show.state.clipboard-test`: T8 `a-copied-effect-keeps-its-keyframes-test`

**P1:** the existing `gesture-test`, `canvas-input-test`, `timeline-editor-test`, `timeline-automation-test` stay green unedited. NEW `layout-test/grid-step-is-the-drawn-spacing-test`.

**P2:**
- `laser-show.timeline.keyframe-curves-test/shown-curve-is-what-plays-test`: a seeded property (`KEYFRAME_LANE_FUZZ_SEED`) over modes, edges, missing values, equal positions, on/off and choice parameters.
- `keyframe-timeline-test`: `the-lane-maps-positions-and-values-test`, `an-effect-with-nothing-to-draw-still-has-its-keyframes-test`.
- `modulator-editor-test`: `the-lane-shows-the-picked-parameter-test`, `a-spatial-animation-turns-off-test`.
- `compact-editors-test/the-keyframe-lane-shows-in-its-card-without-scrolling-test`.

**P3:**
- `keyframe-timeline-test`: `gesture-examples-test` (§7), `the-line-is-hit-where-it-is-drawn-test`, `shift-and-shortcut-drags-test`, `alt-drag-picks-a-shape-test`, `preview-equals-commit-test`.
- `keyframe-handlers-test`: `move-with-a-value-test`, `add-on-the-curve-plays-the-same-test`.
- `timeline-handlers-test/a-reordering-value-drag-overrides-only-its-parameter-test`.
- `live-edits-test/render-state-equals-the-commit-test` gains a value drag.
- `modulator-editor-test`: `the-lane-menu-and-keys-test`, tagged `^:os-specific`.

**Existing tests that change, because they name the old drawing:** `hit-test-test/keyframe-hit-test`, `sizing-test/the-keyframe-timeline-holds-its-markers-test`, `drag-preview-test`, `canvas-interaction-test/the-keyframe-dragged-past-another-stays-highlighted-test`, and the helpers that click at y 34 or the canvas's middle in `modulator-editor-test` and `compact-editors-test`. Their assertions about stored keyframes and selection stay. Only the coordinates and, for D2 to D4, the click that is made may change.

**Screenshots.** NEW `laser-show.ui-test.keyframe-visual-test/keyframe-screenshot-tour`, `^:visual`, modelled on `timeline-visual-test`, writing to `test-output/keyframes/`. Written in P0, run then and after P2, P3 and P5:

`LASER_SHOW_VISUAL=1 clj -M:test-ui:<platform>:test-ui-headless keyframe-screenshot`

| Shot | Shows |
|---|---|
| `01-effect-editor-time` | Scale, three keyframes, three shapes, Effects Chain editor |
| `02-effect-editor-radial` | Radial with Moves on |
| `03-cue-editor` | An item's effect, Cue Chain editor |
| `04-timeline-card` | A card with the same parameter's automation lane open above it: the side-by-side |
| `05-warp` | 32 parameters, to judge the faint curves |
| `06-hue-once-wrap` | One parameter, once, Wrap |
| `07-drag` | Mid-drag: readout, guide, stem |
| `08-narrow` | The editor at its smallest size |

P4 also needs a frame contact sheet before and after (`contact-sheet/cue-sheet!`) of a cue with a spatial Wrap. P2 changes `keyframes.clj` only by splitting a function, so its sheets must be identical.

## 9. Phases

| Phase | What | Done when |
|---|---|---|
| P0 | T1–T8 and the "before" screenshots | Green on today's code |
| P1 | Share the drawing and the two gesture fns | Timeline tests unedited and green; `timeline-screenshot` pictures unchanged |
| P2 | The lane, picker, new order, colours, On/Off for spatial. Clicks behave as today | P2 tests, screenshots compared |
| P3 | Value drags, snap, add on the line, menu, keys, Alt-drag | P3 tests |
| P4 | Edge works on spatial drivers and shows for Time (D9) | `modulation-test/spatial-wrap-joins-the-ends-test` (NEW), compiled equals interpreted; sheets |
| P5 | Playhead (D8) | `keyframe-timeline-test/playhead-position-test` (NEW), `clock-view/running-timers` back to its start after closing |

**P5's limits.** The show clock publishes each cue's beats (`animation/show_time.clj:540`), without the short glide after a tap. So the playhead is drawn for Time in beats restarting on its cue's start, in cues and shows. It is left out for seconds, for Restart on a press, for the effects grid (one effect can run on several cues at once) and for spatial drivers.

**One lane, in order.** P1 to P3 share one canvas. P4 owns `modulator_evaluators.clj` and can run beside them.

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| tests | `keyframe-editor-visuals/p0` | The P0 tests | Those tests | — |
| lane | `keyframe-editor-visuals/lane` | canvas, panel, handler, `draw`, `gesture`, `layout`, `timeline_editor`, `css` | P1–P3, P5 | automation-editor, p0 |
| edge | `keyframe-editor-visuals/edge` | `modulator_evaluators.clj` | `modulation-test`, `keyframes-test`, `registry-property-test` | p0 |

**Performance.** The lane redraws on the FX thread only when its draw key changes. The playhead is a second, transparent canvas, as in the timeline. `eval-keyframe` runs per frame, so P2 quotes the allocation scorecard before and after. That neither gets slower is *unverified*.

**Replace or refactor (rule 12):** refactor in place. Events, saved data and element ids all stay.

**Alternatives considered:** converting keyframes to envelopes in the editor (loses spatial drivers, restarts and grid cues); putting the panel on `timeline-canvas` itself (it needs a show, tracks and clips); one lane per parameter (D1).

**Out of scope:** copying single keyframes, selecting several, mixing keyframes and modulators in one effect (BL-5).

## Decisions for the owner

- **D1. How should an effect with several parameters show?** One keyframe holds a value for each: X Scale and Y Scale together.
  - ★ One lane showing the parameter you pick, the others faint behind it. Fits every window.
  - One lane per parameter, stacked like the timeline. Costs height: Warp has 32, and a timeline card has room for one.
  - *Blocks:* P2.

- **D2. What do click and right-click on a keyframe do?** In the automation lane a click deletes the point and a right-click opens a menu. Here a click selects and a right-click deletes at once.
  - ★ Click selects; right-click opens a menu with Delete; the Delete key works too. Selecting has to stay, since the controls below edit the selected keyframe. Costs one more click to delete by mouse.
  - Click selects, right-click still deletes at once. No menu, so shapes stay in the Interp list and Alt-drag.
  - Exactly as automation: a click deletes. Costs an easy accident, and selecting needs another gesture.
  - *Blocks:* P3.

- **D3. How do you add a keyframe?** Today a click on any empty space adds one.
  - ★ As automation: click the line, or double-click elsewhere. No accidental keyframes. Costs relearning the single click.
  - Keep the single click anywhere. Costs one difference between the editors.
  - *Blocks:* P3.

- **D4. What values does a new keyframe get?** Today it copies the nearest keyframe, so adding one changes the movement.
  - ★ The values playing at that moment, for every parameter. Adding then changes nothing by itself, except slightly on an eased segment.
  - Copy the nearest, as today. Costs a visible jump in the curve.
  - *Blocks:* P3.

- **D5. Should dragging snap to the grid?** Today it is free.
  - ★ Yes, to the lines you see and to neighbours; hold Cmd/Ctrl for free, as in the timeline.
  - No snapping. Costs exact beats being hard to hit.
  - *Blocks:* P3.

- **D6. How do you bend a segment?** Keyframes have five shapes (Linear, Ease Out, Ease In, Ease In-Out, Step); automation bends by any amount.
  - ★ Keep the five. Alt-drag up gives Ease Out, down Ease In, and Alt-double-click Linear; the menu and Interp list have all five. Playback doesn't change.
  - Allow any amount. Costs changes to playback, saved shows, export and the keyframe-to-automation conversion.
  - *Blocks:* P3.

- **D7. Should the lane move above the settings?**
  - ★ Yes: it then shows in a timeline card without scrolling, where today it is cut off. Period, Loop and the rest move below it.
  - Keep settings first. Costs scrolling to reach the lane in every card.
  - *Blocks:* P2.

- **D8. Should it have a moving playhead?** The old one never drew and was deleted in the December review (its D17), which left a working one to a plan of its own.
  - ★ Yes, as the last phase, where the position is known: Time in beats, in cues and shows.
  - No. Costs one visible difference from the timeline; saves P5.
  - *Blocks:* P5.

- **D9. Edge: Wrap does nothing on the spatial drivers, the only place it shows.** Wrap should blend the last keyframe back into the first.
  - ★ Make it work there, and show Edge for Time too, where it already works. Changes how a saved spatial animation set to Wrap looks.
  - Leave it. The lane would draw the flat ends that really play, and the control would still do nothing.
  - Remove Edge from spatial drivers. Costs a control you have today.
  - *Blocks:* P4.

Reply **all ★**, or name the ids you'd change.

## As built: P0

Tests only, on branch `keyframe-editor-visuals/p0`; nothing under `src/` changed. All of T1 to T8 passed on today's code at the first run, so §1.1's claims about them hold.

- **Where the presses live.** NEW `laser-show.ui-test.keyframe-lane` is the one place that knows the canvas's selector, its margins, a keyframe's height and which press does what: `select!`, `add!`, `delete!`, `hold!`, `release!`, `drag!`, `hover!`, `leave!`, `hand?`, `positions-named`, and `drag-label` ("Canvas Edit" today). `modulator-editor-test` and the tour use only these, its older tests too. P2 changes the coordinates there; P3 changes `add!`, `delete!` and `drag-label`.
- **Still with coordinates of their own:** `compact-editors-test/each-timeline-card-keeps-its-own-selected-keyframe-test` and `canvas-interaction-test/the-keyframe-dragged-past-another-stays-highlighted-test`. P0 didn't own them.
- **T6** reads the hover text by recording `keyframe-timeline/position-text` while the pointer moves, since text on a canvas can't be queried. It holds while the readout uses that fn and nothing else does on a hover.
- **T2** also pins Grid Warp (fixed, no panel) and Blackout (one on/off, has the panel).
- **T8** goes through the list's own copy and paste handlers, and the OS clipboard's text.
- **The tour** writes the eight shots of §8. `08-narrow` is the Cue Chain editor at 960 × 640, the only editor of these with a minimum size. `04-timeline-card` makes its lanes from the same keyframes with `keyframe-curves/converted`, so both editors show the same movement. No shot needed a guard: 07 holds the drag through `keyframe-lane`.

Seen in the pictures, and not in §1.1:

1. During a drag, "Selected: Keyframe 2 @ 50%" keeps the old position until the release; only the marker moves.
2. "Ease In-Out" doesn't fit `#keyframe-interp` and reads "Ease In…", so it can be taken for "Ease In".

Runs, macOS arm64, headless: `modulator-editor-test` 35 tests, `sizing-test` with `keyframe-handlers-test` and `clipboard-test` 52 tests, all green; the tour with `LASER_SHOW_VISUAL=1`; kondo on `src test` clean. The before pictures are in `test-output/keyframes-before/` of the P0 worktree (gitignored).

## As built: P4

Branch `keyframe-editor-visuals/edge`, 2026-12-28. The feature and its tests are one commit, "keyframes: Edge: Wrap works on a spatial driver".

- `modulator_evaluators.clj`: with `:wrap`, the interpreted evaluator calls `kf/find-surrounding-keyframes`; the compiled one returns a second fn (`wrapped-value`), chosen once per compile. Clamp's compiled fn is unchanged, only indented. A missing `:edge-behavior` clamps on a spatial driver, as before (`eval-keyframe` wraps it; `kf/filled` sets it on open).
- Repeats, Scroll and Moves wrap the position first, so with Wrap each copy blends into the next.
- One keyframe holds everywhere. With every keyframe at one position, the last one holds. At exactly a shared position the first of the two plays with Wrap, the later with Clamp. All as `eval-keyframe`.
- **A wart kept, because `eval-keyframe` has it:** with keyframes at 0 and 1, position exactly 0 plays the *last* keyframe's value. On Time that is one instant; on Point Index it is always the first point, and a new animation has keyframes at 0 and 1. The fix belongs in `kf/calculate-interp-factor` (a zero range across the wrap, `p2 < p1`, gives 1.0, not 0.0), with the same change in `wrapped-value` and in `wrap-at-its-edges-test`. `spatial-keyframes-test` fails if only one of them changes.
- **Exports don't know about Wrap:** `services/export.clj`'s `by-point` hands an add-on no `:edge-behavior`, so an exporter draws a Wrap as a Clamp. Not in this lane's files.

**Tests.** Red first: 13 failures in the 3 new tests. Then green: `modulation-test` (NEW `spatial-wrap-joins-the-ends-test`), `spatial-keyframes-test` (NEW: compiled = interpreted = `eval-keyframe`, seeds 1 to 3 of 300 animations, `SPATIAL_KEYFRAMES_FUZZ_SEED`), `keyframes-test`, `registry-property-test`, `effects-bits-test`, `effects-kernel-test`, `comments-test`, `or-defaults-test`. kondo and reflection are clean.

**Allocation** (bytes a call, macOS arm64). Every scorecard metric is within 1 byte of its count before; none of them has a spatial keyframe, so a probe ran one Translate over 1,000 points, escape analysis off: Clamp 47,322 → 47,322, Wrap 47,321 → 47,305. Time per frame was not measured: *unverified*.

**Contact sheets** (`test-results/p4-sheets/` in the lane's worktree, not committed): `{before,after}-{clamp,wrap}-{still,scroll}.png`. The Clamp pairs are identical files; before, the still Wrap sheet was identical to the still Clamp one.
