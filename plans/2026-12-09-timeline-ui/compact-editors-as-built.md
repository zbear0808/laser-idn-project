# As built: lane `compact-editors` (timeline-ui)

Branch `timeline-ui/compact-editors`, base master `2cbe02a1`. Not merged.

**The owner's ask.** Round 1: an effect's visual editor is too big for its card in the timeline's detail panel, so make smaller versions that look good in other tight UIs. Round 2 answers:

1. Compact is the default. A host gets `:size :full` only if the full editor fits it at its default size, without scrolling.
2. Drop the "PARAMETERS: name" title in compact, and use the space it frees.

## Commits

- `b1bc8d4a` feat(visual-editors): a :size, :full or :compact, from one table (sizing/dims)
- `99ae3ec4` feat(timeline): effect cards use the compact visual editors
- `830aecbd` refactor: deslop timeline-ui/compact-editors
- `2a6b6b26` docs(plans): compact visual editors, as built (timeline-ui lane)
- `560d78c2` feat(visual-editors): compact is the default; :full only where it fits
- `fe7e009b` docs(plans): compact editors as built, round 2: every host and its size
- `ac109ea5` fix(zone-pattern): its rows fit the effect chain editor at compact spacing
- round 3: this note's update

## What it does

- **The size table.** `views/components/visual_editors/sizing.clj` is one table of sizes. `(sizing/dims size)` gives the canvas sizes, the spacing and which chrome each size shows. `nil` (no size) means `:compact`, and any size other than `:compact` or `:full` throws.
- **Who takes `:size`.** Every editor in `custom_param_renderers.clj` and both hue canvases do. So do the modulator header (`modulator_param_control.clj`), the keyframe panel, `effect_param_ui/custom-param-renderer` and `effect_parameter_editor`, which all pass it on. There's one editor per effect, not a compact copy of each.
- **What compact changes:**
  - The 2D canvases are 124 px, with their readouts and buttons beside them.
  - The hue strips are 264 px wide and drop the readout under the strip, since the strip draws its value itself.
  - There are no hint lines, and Set Color's picker sits beside a 32 px swatch.
  - The keyframe rows wrap, and the keyframe timeline is 264 × 48.
  - There's no "PARAMETERS" title and no "KEYFRAME ANIMATION" label: the keyframe row is just a "Keyframes" checkbox. The keyframe panel shares the parameters' scroll pane.
- **Full** draws as on master. Only the pattern window passes it (`views/dialogs/zone_pattern_editor.clj`, one line).
- **Fix found in round 1:** the hue strip turned a press into a hue through a fixed 420 px, whatever width it drew. It now uses its own width.
- **Not touched:** `canvas_interaction.clj` (the editor-fps lane will change its drag path). `device_chain.clj` is back to master: the cards get the default.

## Hosts (round 2)

"Default size" means each dialog's preferred size, and the main window at the test fixture's 1000 × 800. The app's own default is 1200 × 800, but the headless screen is 1000 px wide. "Scrolls at full" is measured by `compact-editors-test`: the editor's box against its scroll pane's viewport, with the round-1 code (where no size meant full).

| Host | Default size | Editors it offers | Full at its default size | Choice | Why | Before | After |
|---|---|---|---|---|---|---|---|
| Timeline card (`timeline/device_chain.clj`) | card 320 × ~253, viewport 282 × 185 | the 9 item effects | 280 canvas in a 98 px viewport (master) | compact (default) | full scrolls, and the strips are wider than the card | `before/<id>.png` (master), `hosts-before/timeline-card/` (round 1) | `hosts/timeline-card/<id>.png` |
| Cue chain editor, item effects (`dialogs/cue_chain_editor.clj`) | 1120 × 760, params viewport 816 × 241 | the 9 item effects | scrolls: Rotation's editor is 375 tall, Translate's 341 | compact (default) | full scrolls | `hosts-before/cue-chain-editor/` | `hosts/cue-chain-editor/` |
| Effect chain editor, grid effects (`dialogs/effect_chain_editor.clj`) | 800 × 550, viewport 475 × 274 | the 9, plus Zone pattern and Map cycle | scrolls: 2D editors are 325 to 375 tall | compact (default) | full scrolls | `hosts-before/effect-chain-editor/` | `hosts/effect-chain-editor/` |
| Pattern window (`dialogs/zone_pattern_editor.clj`) | 760 × 620, viewport 742 × 500 | Zone pattern, Map cycle (their own rows; only the title, mode row and keyframe panel are sized) | fits: Zone pattern is 415 tall, Map cycle 171 | **full** | it fits, and the window keeps the PARAMETERS title, the only place it names its effect | `hosts-before/pattern-window/` | `hosts/pattern-window/` |
| Projectors tab, calibration editor (`tabs/projectors.clj`, its own wrapper over the renderers) | main window, right column 296 px wide | Corner Pin, RGB Curves | scrolls: Corner Pin's editor is 384 tall from 39 px down a 404 px viewport, and wider than the column | compact (default) | full scrolls (vertically at 1200 wide too) | `hosts-before/projectors-tab/` | `hosts/projectors-tab/` |
| Safety editor (`components/safety_editor.clj`) | n/a | none: its own 260 px canvas, not a visual editor | n/a | unchanged | doesn't use the visual editors or the size table; it's next to the safety stage | n/a | n/a |
| Preset parameter editor, vibes, grid cells, modulator dialogs | n/a | none: sliders and fields only (`parameter-controls`) | n/a | unchanged | no visual editor | n/a | n/a |

The screenshots are whole windows, under `test-output/compact-editors/` (gitignored):

- `hosts-before/<host>/<id>.png` is the round-1 code, with full in every dialog.
- `hosts/<host>/<id>.png` is now.
- `before/<id>.png` is master's timeline card.

To regenerate them: `LASER_SHOW_VISUAL=1 clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.compact-editors-test`.

**Round 3:** Zone pattern's own rows (`components/zone_pattern_editor.clj`, which this lane owns now) used to overflow the effect chain editor's 307 px viewport by 27 px. `pattern-visual` and `map-cycle-visual` now take `:size`, and space their rows by its `:spacing`: 4 px in compact, the default, and 8 px in full, which the pattern window uses. They fit now (`hosts/effect-chain-editor/zone-pattern.png`). The fit test checks every host × effect, these two included, and their rows' spacing at each size. It was red before the fix, with 3 failures, and green after.

## Editors and sizes

| Editor (renderer) | Effects | Full | Compact |
|---|---|---|---|
| spatial-canvas (`:spatial-2d`) | Translate | 280² + hint + X/Y row | 124² + X/Y beside |
| spatial-canvas (`:corner-pin-2d`) | Corner Pin | 280² + coordinates + Reset to Defaults | 124² + coordinates and Reset beside |
| rotate-canvas (`:rotation-dial`) | Rotation | ∿ header + hint + 280² + readout | 124², with ∿ and the readout beside |
| scale-canvas (`:scale-2d`) | Scale, Smart Size | hint + 280² + X/Y + Uniform Scale | 124², with X/Y and Uniform beside |
| hue-canvas (`:hue-slider`) | Set Hue | 420 × 60 + hint + readout | 264 × 54 |
| hue-shift-canvas (`:hue-shift-strip`, `:oklab-hue-shift-strip`) | Hue Shift, Oklab Hue Shift | 420 × 100 + hint + readout | 264 × 76 |
| colour picker (`:set-color-picker`) | Set Color | hint + 60 × 40 swatch + picker | picker + 32 × 32 swatch in one row |
| curve-canvas (`:rgb-curves`) | RGB Curves (projectors only) | tabs + 280² + hint | tabs + 124² |
| keyframe panel / timeline | any effect with keyframes | KEYFRAME ANIMATION header, 450 × 60, settings in one row | "Keyframes" checkbox, 264 × 48, settings wrap |
| effect parameter editor | all | PARAMETERS: name title | no title |

**Who names the effect without the title:**

- **Timeline card:** its header, `#timeline-device-name-0`.
- **Cue and effect chain editors:** the selected row of their list.
- **Projectors tab:** its own "Edit: name" label.

`published-effects-test` checks these: the card's name, the list's row, and the pattern window's PARAMETERS title.

## Tests

- `laser-show.ui-test.compact-editors-test` (4 tests):
  - Every host × every effect it offers shows its whole editor at its default size, at the host's size: compact everywhere, full in the pattern window. Only the full host has the PARAMETERS title and the KEYFRAME ANIMATION header, which keeps a full host full.
  - Set Hue, Hue Shift, Rotation and Translate keep their drag in compact.
  - With keyframes on, the timeline card doesn't scroll sideways.
- `laser-show.views.components.visual-editors.sizing-test` (6 tests):
  - No size is `:compact`; an unknown size throws; compact is no bigger than full.
  - Each square editor, hue strip and swatch draws at its size, with its hint and readout per size.
  - The effect parameter editor has its title only at `:full`.
- **Red runs:**
  - Round 1: compact-editors-test on master's src had 18 failures and 1 error; the hue-width fix went red with the old 420 px mapping.
  - Round 2, before the change: compact-editors-test had 35 failures and sizing-test 15.
  - After the change, before its update: published-effects-test had 3 failures, the three compact hosts' PARAMETERS headers.
  - All green after.
- **Other lanes' tests, changed only as the new default needs:**
  - `published-effects-test` (above).
  - `main-window-test`'s cue-chain-in-view test now waits for the Scale editor, not its title. It passes on both the old and the new src.
  - `custom-param-renderers-test` now finds the canvas at any depth, since compact nests it beside its readouts.
- **Green, run focused:**
  - Unit: `sizing-test`, `custom-param-renderers-test`, `hit-test-test`, `keyframe-modulator-panel-test`, `set-color-picker-test`, `canvas-interaction-desc-test`, `modulator-param-control-test`, `child-context-retention-test`, `colour-literals-test`, `published-effects-test`, `comments-test`, `docs-test`.
  - Round 3: `zone-patterns-test`, `step-grid-test`, `modulator-editor-test`, `compact-editors-test`, and the unit tests `zone-pattern-editor-test` (component and dialog), `published-effects-test`, `comments-test` and `child-context-retention-test`. All green.
  - UI: `compact-editors-test`, `keys-test`, `color-picker-test`, `modulator-editor-test`, `canvas-interaction-test`, `item-effects-test`, `calibration-editor-test`, `zone-patterns-test`, `timeline-editor-test`, `main-window-test`, `dialogs-test`, `clipboard-test` and `cache-working-set-test` (142 tests, 0 failures).
- **Lint:** kondo on `src test scripts` at `--fail-level warning` has 0 errors and 0 warnings. No type-hinted directory was touched, so no reflection check.
- **Not run:** the full unit and UI suites (lane rules).

## Shared stash (round 3)

`git stash` is shared across worktrees. My round-2 stash, f5ff5025, was popped in the toolbar lane's tree. Every file in it matches commit `560d78c2`, so nothing was lost. This lane no longer uses `git stash`.

## Deviations

- Dropping the title in compact also drops it in the cue chain and effect chain editors, since they are compact now. Their list's selected row names the effect, and `published-effects-test` checks that row there instead.
- The freed space went to the 2D canvases, 120 → 124 px. That leaves 6 px of slack in a timeline card at the default detail height; more would risk fonts on other OSes.
- In compact, the "(Keyframe N)" suffix of the title is gone. The keyframe row's "Selected: Keyframe N @ x%" still says it.
- Files outside the round-1 list: `dialogs/zone_pattern_editor.clj` (`:size :full`, as round 2 asked), and the three tests above.

## What's left

- At the panel's 160 px minimum, compact editors scroll in their card.
- The hue strips show dark streaks in headless snapshots, on master too. That's for the editor-fps lane and needs a real display.
- The projectors tab was measured at 1000 px wide, the headless limit, not the app's 1200.
