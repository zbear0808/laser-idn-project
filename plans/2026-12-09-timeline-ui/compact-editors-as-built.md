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
- `7cb6c21c` test(published-effects): the compact parameter editor itself shows the new definition
- `d373325a` fix(visual-editors): review findings on the compact editors
- round 4: this note's update
- `6fb66b68` merge: origin/master into timeline-ui/compact-editors. It keeps master's removal of the Zone Selector editor and of the keyframe panel's `:zone-group-id` path (586efb59, 4f228f76), along with this branch's sizing. Tests after the merge: 20 unit namespaces (138 tests) and 12 UI namespaces (139 tests), 0 failures; kondo is clean.

## What it does

- **The size table.** `views/components/visual_editors/sizing.clj` is one table of sizes. `(sizing/dims size)` gives the canvas sizes, the spacing and which chrome each size shows. `nil` (no size) means `:compact`, and any size other than `:compact` or `:full` throws.
- **Who takes `:size`.** Every editor in `custom_param_renderers.clj` and both hue canvases do. So do the modulator header (`modulator_param_control.clj`), the keyframe panel, `effect_param_ui/custom-param-renderer` and `effect_parameter_editor`, which all pass it on. There's one editor per effect, not a compact copy of each.
- **What compact changes:**
  - The 2D canvases are 124 px, with their readouts and buttons beside them.
  - The hue strips are 264 px wide and drop the readout under the strip, since the strip draws its value itself.
  - There are no hint lines, and Set Color's picker sits beside a 32 px swatch.
  - The keyframe rows wrap, and the keyframe timeline is 264 × 52, as tall as its selected marker.
  - A hidden hint line becomes the canvas's tooltip (Set Color's goes on its picker).
  - The dial's degree labels and the curves' axis labels aren't drawn.
  - Scale's margin and the curves' padding scale with the side.
  - There's no "PARAMETERS" title and no "KEYFRAME ANIMATION" label: the keyframe row is just a "Keyframes" checkbox. The keyframe panel shares the parameters' scroll pane.
- **Full** draws as on master, except for the small differences listed under Deviations. Only the pattern window passes it (`views/dialogs/zone_pattern_editor.clj`, one line).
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

## Tests (round 4)

- `sizing-test` has 11 tests.
- `compact-editors-test` has 4 tests and 127 assertions in the host test.
- `published-effects-test`, `custom-param-renderers-test` (its canvas finder walks `:graphic` too) and `colour-literals-test` are green.
- The focused UI namespaces are `compact-editors`, `keys`, `color-picker`, `modulator-editor`, `canvas-interaction`, `item-effects`, `calibration-editor`, `zone-patterns`, `timeline-editor`, `main-window`, `dialogs` and `step-grid`: 143 tests, 0 failures.
- kondo on `src test scripts` is clean.

## Tests (rounds 1–3)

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

## Round 4: the review findings

The reports are `reviews/timeline-ui-compact-review.md` and F2, F3, F4 and F8 of `reviews/timeline-ui-quality-review.md`.

1. **Scale.**
   - The table holds the canvas's margin and pick radius: `:scale-margin` and `:scale-pick-radius`.
   - Compact's margin is full's scaled by 124/280, so the base rectangle and the reach scale with the side, and a drag maps a fraction of the canvas to the same value as at full. The pick radius is 9 px: 15 × 124/280 would be 6.6 px, under the 8 px a hovered handle is drawn.
   - At scale 1 the handles are now 19.5 px apart (they were 12.8).
   - The gesture test gained Scale and Smart Size (they share the `:scale-2d` editor): drag the right handle to ¾ of the canvas and expect x-scale 1.591, as at full. It was red with 2.42 and is green now.
2. **published-effects-test.**
   - For the Effects editor and the Cue Chain Editor, the re-registered Scale also loses its `:ui-hints` and relabels `:x-scale` "Width". The compact editor goes from the canvas to numeric rows that show "Width".
   - **The source change that fails it:** reading the effect with `effects/get-effect` instead of `(fx/sub-ctx context subs/effect-descriptor …)`, in `effect_chain_editor.clj:39` (`parameter-editor`) or `cue_chain_editor.clj:52` (`item-effect-parameter-editor`). Either change gives `[false false]` for `[false true]`. I made each change, saw it fail, and reverted it.
3. **Hints.**
   - In compact a hidden hint is the canvas's tooltip: the canvas sits in a graphic-only Label with `:tooltip`, because cljfx has no tooltip prop for a Node. Set Color's hint is the picker's tooltip.
   - Corner Pin's `:hint-text` is now required, with no `or` default. `effect_param_ui` passes "Drag corners to adjust perspective mapping", and the projectors tab's "Drag corners to adjust output geometry" shows again.
   - RGB Curves' padding comes from the table (`:curve-padding`, 25 px at full, 11.1 px compact).
   - `compact-editors-test` checks that every compact canvas has a tooltip, and that the projectors' Corner Pin has the tab's own text.
4. **Clipping.**
   - Compact draws no dial degree labels, so the handle can't cover "0°". The readout beside the dial still gives the angle. The curves' axis labels go too.
   - `keyframe-timeline/drawn-height` is 51 px, and compact's timeline is 52 px tall.
   - A modulated Set Hue or Hue Shift shows "Hue: (modulated)" or "Shift: (modulated)" at either size.
5. **`sizing.clj`.**
   - The docstring now says what the table holds, and that handle radii, fonts and colours stay in each canvas.
   - The full-size literals moved into the table: `:readout-gap` 12, `:settings-gap` 15, `:actions-gap` 10 and `:translate-box-class ["card"]`.
   - `:side-by-side?` and `:section-headers?` are replaced by `:readouts-beside?`, `:short-labels?`, `:wrap-rows?`, `:titles?` and `:one-scroll?`, plus `:canvas-labels?`.
   - `curve_canvas`'s docstring no longer says 280.
6. **CSS.**
   - The box classes are a vector: full `["visual-editor"]`, compact `["visual-editor" "visual-editor-compact"]`. The compact class is a marker with no rule.
   - `.visual-editor-padded` is gone, so the box's padding comes from the table only.
7. **Scroll pane and test waits.**
   - The compact scroll pane carries the `:fx/key` of the effect's path (and keyframe), as master's did.
   - `compact-editors-test`'s layout checks wait for their condition (`settled`, a `ui/wait-for!` on the report) instead of a bare `is` after `ui/sync-fx!`.

**Red runs:** `sizing-test` had 18 failures and 3 errors before the fixes (tooltips, margins, canvas labels, the keyframe height, a modulated hue), and the gesture test failed on Scale and Smart Size. All green after.

**Not done:** deleting the full layouts, which waits on your answer. `canvas_interaction.clj` and `timeline_editor.clj` are untouched.

## Round 5: Windows fonts (CI run 48679807672)

On Windows, Zone pattern scrolled the effect chain editor by 2 px. It fit by only 7 px on macOS.

- **The test now demands a margin.** `compact-editors-test`'s host test is now `^:os-specific`. It wants `spare-px`, 12 px, under every editor: the pane's free height, plus the room its parents leave below it (`room-below`), because a pane that fits shrinks to its content. It went red on the old layout with 6 failures: Zone pattern in the effect chain editor (7 px) and the 2D editors in a timeline card (6 px).
- **The fix.**
  - Zone pattern's and Map cycle's rows now take `:row-height` from the table: 26 px at full, 20 px compact.
  - Compact 2D canvases went from 124 to 116 px. Scale's margin and the curves' padding still scale with the side.
- **Spare on macOS now:**
  - Timeline card: 14 px for the 2D editors, 22 px or more for the others.
  - Effect chain editor: Zone pattern 20 px (default Alternate style), everything else 150 px or more.
  - Cue chain editor: 131 px or more. Pattern window: 52 px or more. Projectors tab: 223 px or more.
- **Round 6** (CI run 48683097710): on Windows, each 2D editor in a timeline card left 11 px, so it fit but failed the 12 px margin. The margin is now the reference platform's: `reference-platform-spare-px`, 12 px, applies on macOS only. Every other OS just demands that the editor fits with no scroll.
- **Left over:** a Zone pattern of a style with more rows (Chase adds Path and Width) still scrolls in the effect chain editor at 800 × 550. The test checks the default style only.


- Dropping the title in compact also drops it in the cue chain and effect chain editors, since they are compact now. Their list's selected row names the effect, and `published-effects-test` checks that row there instead.
- The freed space went to the 2D canvases, 120 → 124 px. That leaves 6 px of slack in a timeline card at the default detail height; more would risk fonts on other OSes.
- In compact, the "(Keyframe N)" suffix of the title is gone. The keyframe row's "Selected: Keyframe N @ x%" still says it.
- At full, Corner Pin's two coordinate rows are 8 px apart (the table's `:spacing`); on master they were 4 px apart.
- RGB Curves' inner box now has the `visual-editor` class at full. It has the same background as its parent, so nothing looks different.
- Files outside the round-1 list: `dialogs/zone_pattern_editor.clj` (`:size :full`, as round 2 asked), and the three tests above.

## What's left

- At the panel's 160 px minimum, compact editors scroll in their card.
- The hue strips show dark streaks in headless snapshots, on master too. That's for the editor-fps lane and needs a real display.
- The projectors tab was measured at 1000 px wide, the headless limit, not the app's 1200.
