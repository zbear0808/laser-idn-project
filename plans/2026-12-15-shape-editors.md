# Shape editors: Bend's canvas, one Scale

**Status:** In progress (2026-12-15)   **Last verified against:** 113fbdec
**Depends on:** none   **Supersedes:** none   **Related findings:** consolidation-review 03 F1 (Scale/Smart Size's copied params)

Tier 1 brief. The owner asked (2026-12-15): a visual editor for Bend; Smart Size folded into Scale, Scale's way by default, with a Smart Scale checkbox; Uniform made real (U1 ★A).

**Repro (bugs, `effect_param_ui_test`, red at 113fbdec).** The Scale editor's events (`effect_param_ui.clj:120-124`):
- the Uniform checkbox sends `:chain/update-scale-params` with `:param-key`, so `handle-update-scale-params` (`chain/params.clj:82`) sets `:x-scale` and `:y-scale` to nil and `:uniform?` stays false: the effect then throws every frame;
- with keyframes on, its canvas writes the base params, not the selected keyframe (the address has no `:keyframe-idx`);
- right-click "reset" is `:chain/reset-params` with no `:defaults-map`, which changes nothing (Rotation's too, `:117`).

**Fix.** Scale's canvas sends the spatial-params events (`:chain/update-spatial-params`, `:keyframe/update-spatial-params`, param-map `{:scale {:x :x-scale :y :y-scale}}`), as Translate's does; its checkboxes the param event (`:chain/update-param`, `:keyframe/update-param`); a right-click is that event at the defaults (Rotation's `:angle` 0.0). `:chain/update-scale-params` is deleted.

**Scale** (`shape.clj`): params `:x-scale`, `:y-scale`, `:uniform?` ("Uniform Scale"), `:smart?` ("Smart Scale"), each flag false by default. `:uniform?` true: Y Scale follows X Scale (the effect reads `:x-scale` for both); `:smart?` true: it scales around the centre of the frame's lit content (`content-center`, buffering the frame), as Smart Size did. `:smart-size` is deleted (no shipped show has one). A flag holds only `true`; any other value is off. In the numeric list, a spec's `:hidden-when k` (NEW) hides it while param `k` is true: Y Scale under Uniform. The canvas, uniform, drags both axes to one value and draws Y as X.

| params | point | out |
|---|---|---|
| x 2, y 0.5 | [0.5 0.2] | [1.0 0.1] |
| x 2, y 0.5, uniform | [0.5 0.2] | [1.0 0.4] |
| x 0.5, y 0.5, smart | [0.3 0.3], a corner of the lit square [0.3..0.7]² | [0.4 0.4] |

**Bend's editor** (NEW `visual_editors/bend_canvas.clj`, `custom-param-renderers/bend-visual-editor`, `:ui-hints {:renderer :bend-2d}`): the field (±1, of ±1.3 shown), its line as Bend bends it (`shape/bent-x`, `shape/bent-y`, NEW, which `bend-xf` also calls: one formula), and three handles: the middle at (0, Amount) drags up and down for Amount (−2..2); the shoulders at input x ±0.5 drag sideways for Squareness (−1..1, |x'| = 0.5 + 0.1875·s). Arrows nudge (up/down Amount, left/right Squareness), right-click resets both to 0. Edits are the spatial-params events (param-map `{:bend {:x :squareness :y :amount}}`), so a keyframe's land on it.

**Tests.** `laser-show.views.components.effect-param-ui-test` (NEW: scale, rotation, bend edits land in the base or the selected keyframe; reset), `drag-preview-test` (Bend's preview is what's stored), `sizing-test` (Bend's square), `custom-param-renderers-test`, `shape-test` (the table; smart and uniform), `effects-coverage-test`, `effects-pin-test` (Smart Size's lines go; no other moves), `parameter-controls-test` (`:hidden-when`), `live-edits-test`, UI: `compact-editors-test` (Bend's gesture, the card fit), `main-window-test`.

## As built
