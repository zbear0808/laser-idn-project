# Zone maps removal follow-ups: as built, lane B (views), items 2 and 5

**Branch:** `zmr-followups/views`, from `871b5cd5`.

## Item 2: hex literals in preview.clj

`src/laser_show/views/components/preview.clj` had six `"#808080"`, not three: the three the review named (`:338`, `:341`, `:397`, the fallback colour of a cell or popup row with no group colour) and three muted text fills (`:315`, `:363`, `:491`). All six now read `(css/text-muted)`, which is `#808080` in `css/theme.clj`, so nothing looks different. `(or (:color g) (css/text-muted))` stays an `or`: a group's own colour, then the muted grey. `test-resources/colour-literal-baseline.edn`: preview.clj 20 → 14.

Red: with the baseline lowered first, `laser-show.css.colour-literals-test` failed: "preview.clj has 20 colour literals, its baseline 14". Green after.

## Item 5: the zone-stage editors' pane in the effect window

Cause: in `views/dialogs/effect_chain_editor.clj` the right column is a v-box holding the effect bank (a fixed 80 px) and the parameter editor, and the parameter editor had no `:v-box/vgrow`. It took its preferred height, so the ScrollPane inside it (which has `:v-box/vgrow :always` in `effect_parameter_editor.clj`) had no extra space to grow into and was as tall as its content's preferred height. The zone pattern's editor seemed to fill the window only because its content is taller than the space, so the column shrank it to fit. Where the content's preferred height comes out shorter than its laid-out height (a hint that wraps, or other font metrics, as on CI Linux), the pane scrolls and cuts off "+ Add". The cue chain editor already gives its parameter editor `:v-box/vgrow :always`. The effect window now does the same.

The fix is in `effect_chain_editor.clj`, outside the files the brief listed (see Deviations). `effect_param_ui.clj` and `zone_pattern_editor.clj` did not need to change: no min height was needed.

Test: `laser-show.ui-test.zone-patterns-test/reroute-editor-fills-the-effect-window-test` opens a Reroute cell in the effect window, writes three table rows, and asserts two things: the parameter editor reaches the bottom of its column (red before the fix, with 174 px empty under it: `(not (> 1.0 174.0))`), and the ScrollPane's viewport is at least as tall as its content. The second assertion held locally before the fix and failed on CI Linux. `new-reroute-cell!` is the menu steps the two Reroute-cell tests share.

## Checks

- UI tests (headless, run one at a time): zone-patterns, preview, dialogs, canvas-interaction, transform-clamp, color-picker, compact-editors and step-grid all pass.
- Unit tests: views.components.preview-test, css.colour-literals-test, comments-test and docs-test all pass.
- kondo `src test scripts` is clean, and the reflection check passes.
- No frame contact sheet, because no frame code changed.

## Deviations

- Six literals replaced, not three.
- The fix is in `views/dialogs/effect_chain_editor.clj`. Every other effect's parameter pane in that window now fills the column too, so the empty space is inside the pane instead of under it.
