# As built: lane D, views and css (review 04)

Branch `helper-reuse/views`, forked from `helper-reuse/integration` at 83cb49c2. The lane's own files only (`src/laser_show/views/**`, `src/laser_show/css/**` and their tests), plus `test-resources/colour-literal-baseline.edn` (lowered) and two lines of `docs/CSS_COLOR_SYSTEM.md` (the new theme keys).

## Commits

| Commit | What |
|---|---|
| c827ad8c | fix: A1–A3. `views.components.text/whole-long` (nil unless a finite whole number a long holds). The step grid's `beat-lines`, the pattern editor's `number-text` (`rate-words`, `every-text`), the palette text and load-warning's `kpps` read through it, so a bad saved number takes the non-whole path. `choice-value`: `cue-timing/finite`, then a clamp in double space before the cast. `show-sync/beat-ms`: `cue-timing/tempo` |
| 70dcbbdb | B1: the toolbar BPM, the colour channel, the modulator slider value and the keyframe spinner read through `cue-timing/finite`/`tempo`. A NaN or infinite spinner `:min`/`:max` is now no bound (a fix) |
| fbe17893 | B3: 70 `Color/web` calls per draw become cached Colors. The new keys `:canvas-*`, `:keyframe-*` and `:safety-*` in `theme/semantic-colors` keep each old hex, and `css.canvas` builds them once as `ve-*`, `kf-*` and `safety-*`. Data colours go through `cc/color`. Colour-literal baseline lowered |
| 53e630c6 | C1, C2: the preview's `clamp01` becomes `Math/clamp` inline on the same primitive locals. `as-vector` replaces the two copies |
| 69bc59f7 | B10: curve canvas (both of its 0..1 clamps, and its `curves/clamp`), keyframe drag position and safety `clamp1` use `Math/clamp`. `css/colors` `to-hex` gets one `byte255` |
| 1367dfff | B2, D: `clock-view/set-text!` and `set-accessible-text!` (moved from now_playing) replace 11 inline copies. Three painters call `fresh-tick` |
| c6a6dbe1 | D: `ci/draw-background!`, `ci/draw-handle!` and `ci/nearest-within` (a reduce; the first of equal distances wins, as the old sort did) |
| 7a2579a3 | D: `text/id-text` and `ref-text` (moved from group-matrix). One `status-dot/status-indicator`, and every caller passes `:size`. `commit-field/parse-port`. `u/and-list` in rig_report. `dialogs.common/cell-label` deleted: its callers call `u/cell-label` |
| 875c775c | fix, lane B's request: load-warning's `grouped` and `kpps` show "?" for a nil, NaN or infinite count, and decimate-advice's scan-rate check skips one |
| 2ce34d50 | B4–B9: `u/seek`, `mapv-indexed`, `keepv-indexed`, `index-where`, `map-into`, `set/map-invert`, `concatv`, `filterv some?` and `assoc-some`, at the sites the review calls equivalent |
| 1ff71bde | D: `text/count-text` (moved from rig_report) replaces 5 inline copies. `trigger-bank/bindings-text` replaces the pads' two `keys-text` |
| 4637dc1d | B5: the safety editor's blocked rows use `u/mapv-indexed` |

## Tests (focused; red, then green, for each fix)

- **A1/A2/A3 red** at c827ad8c's parent. `zone-pattern-editor-test` (`rate-words` of `##Inf` and `1e19`, `every-text` of 1e-20), the new `step-grid-test` (`beat-lines` of a rate or offset of `##Inf` or `1e19`) and the new `modulator-param-control-test` (`choice-value` of `±1e19` and `##Inf`) threw "Value out of range for long". `choice-value` of `##NaN` gave `:a`, not the default. `show-sync-test`: `beat-ms ##Inf` gave 0.0. `load-warning-test`: `kpps ##Inf` threw. All green after the fix.
- **B1 red:** the new `keyframe-modulator-panel-test`. A NaN `:min` gave a NaN spinner value. Green after.
- **Lane B's request red:** `load-warning-test`. `grouped nil` threw a NullPointerException and `grouped ##NaN` gave "0". `meter-tooltip`, `cue-line-text` and `cue-warning-text` with nil counts threw. Green after.
- **The canvas helpers:** the new `hit-test-test` (each editor's hit test, ties included) passes on the code before and after the change. The new `canvas-interaction-test` pins `nearest-within`.
- **Colours:** a one-off probe found each of the 37 new Colors `=` to the `Color/web` of the literal it replaced. `colour-literals-test` is green with the baseline lowered: rotate, scale, spatial, curve, keyframe, hue and hue-shift canvases and the Link and MIDI settings have no literals left, safety_editor went from 11 to 2, curve_canvas from 8 to 1, osc_settings from 4 to 1.
- **Unit tests:** every `laser-show.views.*` and `laser-show.css.*` namespace: 144 tests, green.
- **TestFX, headless, mac-arm:** all green. Namespaces: `toolbar`, `color-picker`, `modulator-editor`, `calibration-editor`, `canvas-interaction`, `safety-editor`, `transform-clamp`, `item-effects`, `preview`, `now-playing`, `perform`, `step-grid`, `zone-patterns`, `rig-card`, `timeline-editor`, `timeline-record`, `vibes`, `settings` (OSC, MIDI, Link), `streaming-status` (`#projector-dot-*` and its colours), `rig-report`, `zones`, `zone-groups-tab`, `rig-strip`, `status-bar`, `trigger-editor`, `setup-dialogs`, `dialogs`, `shows-tab`, `djlink-settings`, `addons-settings`, `projectors-layout`.
- **Checks:** kondo on `src test` gives 0 errors and 0 warnings. `clj -M:mac-arm:reflection` passes with no file's count changed.
- **Not run:** the full suites, timing tests and the scorecard (the integrator's). Speed claims are *unverified*.
- **Contact sheets:** none. No frame-path code changed (the preview only draws what it is given).

## Deviations

- **The status dot's colours:** the Link, OSC and MIDI settings' dots now draw the theme's green, orange and blue, as the rig cards do (`#3D8B40`, `#FF9800`, `#4992db`). They drew `#4CAF50`, `#FFA500` and `#2196F3` before. Their grey is unchanged. This was the review's proposal; the brief's "no visible colour may change" is for B3. The dot lives in a new `views.components.status-dot` rather than in `rig_strip`, so the settings panels don't require the rig strip.
- **A2 `choice-value`:** NaN and the infinities now take the param's default (`finite` fails), where NaN gave index 0 before. A finite value past the long range is clamped, as 7 is.
- **kpps:** `##Inf` gives "?" (lane B's request), not "Infinity".
- **`(or (cue-timing/finite current-value) default 0.0)`** in the modulator slider keeps the chain the code had before (the value, then the spec's default, then 0).

## Skipped, and why

- **B10:** `hue_canvas.clj:86` and `keyframe_timeline.clj:46` (the brief: bounds from the canvas width can invert). The keyframe spinner's `shown` (a spec's min can pass its max). `curve_canvas.clj:33` and `projectors.clj:373` (integer pixel or fit clamps, not on the review's safe list).
- **B2:** `preview.clj:170` (not equivalent: a nil snapshot there means "No Preview").
- **B4:** the value-returning `some` sites (the review says to leave them). `keyframe_timeline`'s segment lookup takes the *last* match.
- **B7:** `parameter_controls.clj:59` (`array-map` keeps the key order).
- **D, listed only:** `rename-text-field`, `mtc-chip` and `idn-cells`, which the review marks as near-copies, not utilities. `zone_maps_panel`'s `id-text`, which is only `name`.
- **E:** everything (not worth changing, or not equivalent).
- **Distance:** `Math/hypot` was not used. Each site keeps its own distance formula, so no hit changes by an ulp.

## Found, not fixed (owner)

- **`modulator_param_control.clj` `modulator-param-slider`:** an `:int` param's field shows `(str (long value))`, which still throws for a saved finite value past the long range, such as 1e19. Showing it through `whole-long` would change how a fractional int shows (2.5 shows "2" now), so it waits for a decision.
- **`keyframe_modulator_panel` `numeric-value-factory`:** an `:int` spinner's `(long lo)` throws for a finite spec bound past the long range. Spec bounds come from code, not files.

## Requests for other lanes

- **Lane A:** `curve_canvas.clj` no longer calls `curves/clamp`. Nothing in `src test dev` calls it now, so it can be deleted.
- **Lane C:** `events.helpers/finite-number?` copies `cue-timing/finite` (review 04 B1). `subs.clj:1894` `and-words` and `subs.clj:2768` copy `u/and-list` and `u/cell-label`, and so does `events/handlers/input.clj:404`.
- **Lane B:** `backend/streaming_engine.clj:645` copies `id-text`, and `vibes/library.clj:475` and `:564` copy `cell-label` and `and-list`. Everything outside views can't require `views.components.text`, so each one goes to `u/` or stays where it is.
