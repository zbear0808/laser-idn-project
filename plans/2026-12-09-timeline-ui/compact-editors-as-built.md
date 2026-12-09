# As built: lane `compact-editors` (timeline-ui)

Branch `timeline-ui/compact-editors`, base master `2cbe02a1`. Not merged.

Owner's ask: an effect's visual editor is too big for its card in the timeline's detail panel; make smaller versions that look good in other tight UIs.

## Commits

- `b1bc8d4a` feat(visual-editors): a :size, :full or :compact, from one table (sizing/dims)
- `99ae3ec4` feat(timeline): effect cards use the compact visual editors
- `830aecbd` refactor: deslop timeline-ui/compact-editors
- this note

## What it does

- `views/components/visual_editors/sizing.clj`: one table of sizes. `(sizing/dims size)` gives the canvas sizes, spacing and the chrome each size shows. `nil` means `:full`, which draws exactly as before; any other size but `:compact` throws.
- Every editor in `custom_param_renderers.clj`, the hue canvases, the modulator header (`modulator_param_control.clj`), the keyframe panel, `effect_param_ui/custom-param-renderer` and `effect_parameter_editor` take `:size` and pass it on. There's one editor per effect, not a compact copy of each.
- Compact means: 2D canvases are 120 px with their readouts and buttons beside them (corner pin's Reset, scale's Uniform, rotation's ∿ Modulate stacked over its type picker). Hue strips are 264 px wide, without the readout under the strip (the strip draws its value itself). There are no hint lines. Set Color's picker sits beside a 32 px swatch. The keyframe settings and actions rows wrap (a flow pane), and the keyframe timeline is 264 × 48. The "PARAMETERS: name" title moves onto the keyframe header row, next to a "Keyframes" checkbox. That panel shares the parameters' scroll pane, so an enabled keyframe panel scrolls instead of being clipped.
- `timeline/device_chain.clj` passes `:size :compact`. Every other host passes nothing and stays full.
- Fix found on the way: the hue strip turned a press into a hue through a fixed 420 px, whatever width it drew. It now uses its own width. On master no strip was narrower than that, so it was latent there.
- The CSS class `.visual-editor-compact` is in `css/visual_editors.clj`. Its padding comes from the table, because a stylesheet padding would override the prop. No new colour literals: the swatch border and the canvas point colours were already there.

## Inventory

The card (`.tl-device`, `css/timeline.clj`) is 320 px wide, and about 253 px tall at the default 300 px detail height. The visible parameter viewport was about 98–137 × 282 px before (it now holds the keyframe row too: 185 × 282).

| Editor (renderer) | Effects (timeline?) | Hosts | Full size | Compact size | Before (card) | After (card) | Full (cue chain editor) |
|---|---|---|---|---|---|---|---|
| spatial-canvas (`:spatial-2d`) | Translate (yes) | timeline card, cue chain, effect chain | 280² + hint + X/Y row | 120² + X/Y beside | `before/translate.png`: canvas below the fold | `translate.png` | `full/translate.png` |
| spatial-canvas (`:corner-pin-2d`) | Corner Pin (yes); calibration in the projectors tab | same, plus projectors tab (full, untouched) | 280² + 2 coord rows + Reset to Defaults | 120² + 4 coords + Reset beside | `before/corner-pin.png` | `corner-pin.png` | `full/corner-pin.png` |
| rotate-canvas (`:rotation-dial`) | Rotation (yes) | same | ∿ header + hint + 280² + readout | 120², ∿ and readout beside | `before/rotation.png` | `rotation.png`, `rotation-keyframes.png` | `full/rotation.png` |
| scale-canvas (`:scale-2d`) | Scale, Smart Size (yes) | same | hint + 280² + X/Y + Uniform Scale | 120², X/Y and Uniform beside | `before/scale.png`, `before/smart-size.png` | `scale.png`, `smart-size.png` | `full/scale.png`, `full/smart-size.png` |
| hue-canvas (`:hue-slider`) | Set Hue (yes) | same | 420 × 60 + hint + readout | 264 × 54 | `before/set-hue.png`: 420 px in a 282 px viewport | `set-hue.png` | `full/set-hue.png` |
| hue-shift-canvas (`:hue-shift-strip`, `:oklab-hue-shift-strip`) | Hue Shift, Oklab Hue Shift (yes) | same | 420 × 100 + hint + readout | 264 × 76 | `before/hue-shift.png`, `before/oklab-hue-shift.png` | `hue-shift.png`, `oklab-hue-shift.png` | `full/hue-shift.png`, `full/oklab-hue-shift.png` |
| colour picker (`:set-color-picker`) | Set Color (yes) | same | hint + 60 × 40 swatch + picker under it | picker + 32 × 32 swatch in one row | `before/set-color.png`: 5 px over | `set-color.png` | `full/set-color.png` |
| curve-canvas (`:rgb-curves`) | RGB Curves (no: calibration only) | projectors tab | tabs + 280² + hint | tabs + 120² | n/a | n/a (no compact host yet) | n/a |
| keyframe-timeline (keyframe panel) | every effect, once keyframes are on | every effect parameter editor | 450 × 60, settings in one 550 px row | 264 × 48, settings wrap | 450 px past the 320 px card | `rotation-keyframes.png` | `full/*-dialog.png` |
| zone-pattern / map-cycle | Zone pattern, Map cycle (no: `:global` scope) | effect chain editor, pattern window | rows | not done (`zone_pattern_editor.clj` isn't this lane's) | n/a | n/a | n/a |
| zone-selector | Zone Selector (hidden) | old shows only | combo | unchanged | n/a | n/a | n/a |

The screenshot paths are under `test-output/compact-editors/`, which is gitignored. `before/` was taken on master's src (this lane's test, with master's views stashed). The card shots and `full/` come from `LASER_SHOW_VISUAL=1 clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.compact-editors-test`. Each `full/<id>-dialog.png` is the whole cue chain editor.

## Tests

- `laser-show.ui-test.compact-editors-test` (new, 4 tests):
  - Every effect with a visual editor that the timeline's browser offers, put on a track, shows its compact editor and its canvas inside the card's visible viewport.
  - Set Hue, Hue Shift, Rotation and Translate keep their drag in compact (a press at ¾ of the hue strip gives 270°, and so on).
  - Rotation with keyframes on: no canvas is wider than the card, and nothing scrolls sideways.
  - In the cue chain editor, each editor draws at its full size, with no compact class.
  - Red on master's src: 18 failures, 1 error. Green after.
  - Separately, the hue fix went red with the old fixed 420 px mapping (Set Hue gave 169.7°).
- `laser-show.views.components.visual-editors.sizing-test` (new, pure): `nil` is `:full`, an unknown size throws, compact is no bigger than full, and each square editor, hue strip and swatch takes its size, with the hint and readout shown or hidden.
- Green, run focused:
  - Unit: `custom-param-renderers-test`, `hit-test-test`, `keyframe-modulator-panel-test`, `set-color-picker-test`, `canvas-interaction-desc-test`, `modulator-param-control-test`, `child-context-retention-test`, `colour-literals-test`, `published-effects-test`, `comments-test`.
  - UI: `compact-editors-test`, `keys-test`, `color-picker-test`, `modulator-editor-test`, `canvas-interaction-test`, `item-effects-test`, `calibration-editor-test`, `zone-patterns-test` and `timeline-editor-test` (106 tests, 0 failures).
- kondo on `src test scripts` at `--fail-level warning`: 0 errors, 0 warnings. No type-hinted directory was touched, so the reflection check didn't run.
- The full unit and UI suites didn't run (the lane rules): the integrator runs them.

## Deviations

- The hue canvases take `:size`, not `:width`/`:height`. They own their strip's look as before, and `keys-test` (not this lane's) builds one with no size.
- Compact keeps the "PARAMETERS: name" title, on the keyframe row, although the card already shows the name. `published-effects-test` (not this lane's) checks that the timeline card's parameter editor shows "PARAMETERS: Scale" after a re-register. Dropping the title would save about 20 px.
- In compact, the "Advanced" (clamp-after) disclosure sits below the fold in the card's scroll pane. The fit test checks the editor and its canvas, not that the card never scrolls.
- Not touched (not this lane's files): `views/dialogs/*`, `tabs/projectors.clj` and `zone_pattern_editor.clj`. They stay full.

## What's left

- At its headless default size (1120 × 760) the cue chain editor shows only about 240 px of parameters, so a 280 px canvas scrolls there too (`full/rotation-dialog.png`). Owner question: should the cue chain editor use `:size :compact`, or keep full and scroll?
- The effect chain editor (800 × 550) wasn't screenshotted.
- At the panel's 160 px minimum, compact editors scroll in their card.
- The hue strips' gradient shows dark vertical streaks in headless snapshots, in both sizes and on master too. That's `gradient_cache` drawing a 1 px tall image stretched. It's for the editor-fps lane to look at, and it may be headless only. It needs a real display to check.
