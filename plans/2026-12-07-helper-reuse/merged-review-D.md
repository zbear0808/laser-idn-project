# Review D: lane D (views, css), merged diff 1387da5c..4a7e829b

Reviewer: read-only. Worktree helper-reuse-integration at 4a7e829b (HEAD ae08365e). Diff: `git diff 1387da5c..4a7e829b -- src/laser_show/views src/laser_show/css test`, plus the docs line and the colour-literal baseline.

## Findings, most severe first

### 1. should-fix: `beat-lines` still throws for a bad saved rate or offset in a narrower range (A1 is only partly fixed). *Ran*
`src/laser_show/views/components/step_grid.clj:92-99`. `whole-long` lets through any whole double a long holds, but the body then does `(* 4 r)` and `(- k o)` in checked long math. Probe on the merged tree:
- `{:rate 3e18}`: throws `long overflow`
- `{:rate 5e18 :offset 0}`: throws `long overflow`
- `{:rate 1.0 :offset -9.223372036854775808E18}`: throws `long overflow`

`beat-lines` runs while the step grid window renders (`step_grid.clj:208`, `:363`), so a saved rate of 3e18 still throws on render, the same failure A1 set out to remove. The new test only tries 1e19 and `##Inf`, which `whole-long` already rejects.
**Fix:** bound `r` so `(* 4 r)` can't overflow (`(< r (quot Long/MAX_VALUE 4))`). Reduce the offset first, `o' = (mod o (* 4 r))`; the bar and beat sets come out the same and `(- k o')` stays small. Add `{:rate 3e18}` and `{:rate 1.0 :offset -9.223372036854775808E18}` to `step_grid_test`.

### 2. should-fix: the modulator slider's value change has no test. *Read*
`modulator_param_control.clj:151`: `value (or (cue-timing/finite current-value) default 0.0)`. Behaviour changed for bad input:
- `##NaN`: was a NaN slider and "0" in an `:int` field; now the default.
- `##Inf` on an `:int` param: `(long ##Inf)` used to throw "Value out of range for long"; now it shows the default.

That is a bad-value fix (B1), but no test covers it. `modulator_param_control_test` only tests `choice-value`. The brief says each fix comes with a test.
**Fix:** add a unit test that renders `modulator-param-slider` (it returns a plain map) with `##NaN` and `##Inf` for `:int` and `:float`, and asserts the field text and slider `:value`. Each assertion would fail with the old `number?` guard.

### 3. should-fix (owner): the settings status dots changed colour, and nothing tests the merged status mapping. *Read*
`views/components/status_dot.clj:5-11`. The Link, Carabiner, OSC and MIDI dots now draw `#3D8B40`, `#FF9800` and `#4992db` where they drew `#4CAF50`, `#FFA500` and `#2196F3`. The as-built lists this as a deviation, but it is a visible colour change. The B3 rule was "no visible colour may change", so the owner should say yes.

The helper also merges three status vocabularies (rig: `:online` `:occupied` `:offline` `:connecting`; Link: `:partial` `:syncing`; OSC: `:running` `:stopped`). A typo in the `case` would silently grey a dot. Only `#projector-dot-*` is checked (`streaming_status_test`), and the settings dots have no `:id`.
**Fix:** a unit test of `status-indicator` for every status keyword (fill and radius), and the owner's yes on the new colours (or keep the old three hexes as theme keys).

### 4. nit: `whole-long` accepts exactly 2^63. *Ran*
`views/components/text.clj:32`: `(<= … d (double Long/MAX_VALUE))`. `(double Long/MAX_VALUE)` is 2^63, so `(whole-long 9.223372036854775808E18)` returns 9223372036854775807. That is no throw (`long` saturates), but it is off by one, and the docstring says past 2^63 isn't whole.
**Fix:** use `(< d (double Long/MAX_VALUE))` for the upper bound.

### 5. nit: the `or` default chain isn't named in the docstring. *Read*
`modulator_param_control.clj:151`: `(or (finite current-value) default 0.0)`. AGENTS.md keeps `or` only for a fallback chain that the docstring names, and this docstring doesn't. The as-built says the chain is kept deliberately.
**Fix:** name the chain in the docstring, or give the spec's default once where the spec is built.

### 6. nit: the rotate handle reads colours from the theme map on every draw. *Read*
`rotate_canvas.clj:162`: `(:canvas-handle theme/semantic-colors)` passed to `cc/color` on every draw. The colour doc allows this, and `cc/color` caches it, but the other 37 colours are prebuilt in `css.canvas`. A `ve-handle` / `ve-handle-drag` pair (plus a 0.3-alpha glow) would match them. The same goes for `keyframe_timeline.clj:169-170`, which reads `:keyframe-zone-*`.

### 7. nit: slop left where code was moved out. *Read*
- `osc_settings.clj:20-25`: the `;; The Port field` section header now heads nothing, with four blank lines under it.
- Stacked blank lines where functions were deleted: `group_matrix.clj`, `rig_strip.clj`, `zones.clj`, `rig_report.clj` and `projectors.clj`.
- `load_warning.clj:13`: the private `unknown` has a docstring that names another lane's functions (`fit-guard/whole and tens`). The comment rule on master allows docstrings on public vars only.

## Checks that passed

1. **Colours (B3).** A probe (*Ran*) compared each of the 37 new `css.canvas` Colors with `Color/web` of the literal (or `Color/BLACK`/`WHITE`) it replaced: all 37 are equal. So are `:canvas-handle`, `:canvas-handle-drag` and `:keyframe-zone-all`/`-other`. `#4A6FA520` is still parsed as RGBA by the same `Color/web`.
   - Hex colours that are data now go through `cc/color` (bounded by the colours in use, thread-safe CHM, existed before).
   - Scale canvas's three handle hexes are on the test's `palettes` list.
   - Reading `theme/semantic-colors` in a view is allowed (`CSS_COLOR_SYSTEM.md:163`).
   - `colour-literals-test` is green with the lowered baseline (*Ran*).
2. **`preview.clj`.** `draw-lines!` and `draw-dots!` keep their loop shape and primitive locals (`r0` and the rest start at `0.0`; `value` is `^double`), so `Math/clamp` resolves to `(double,double,double)`. `Math/clamp` gives the same result as the old `max(0, min(1, v))` for NaN and -0.0 (*Ran*), and `lit?` already rejects anything that isn't finite. `as-vector` is the same Object coercion as before.
3. **Shared helpers.**
   - `nearest-within` uses strict `<`, so the first of equal distances wins, as stable `sort-by` then `first` did. NaN and nil distances are skipped, as the old filters skipped them.
   - The curve, keyframe, scale and spatial call sites return the same index or id. `hit_test_test` pins ties.
   - `set-text!` and `set-accessible-text!` keep the `not=` guard.
   - `fresh-tick` equals the inlined stale check.
   - `id-text` and `ref-text` are byte-for-byte the old bodies, so every TestFX id (`rig-card-*`, `projector-dot-*`, `rig-row-*`, `rig-cell-*`, `zone-output-*`, `zone-group-item-*`, `transform-advanced-*`, `rig-report-*`) is unchanged.
   - `assoc-some` uses `some?`, so `:resizable false` is still set.
   - `set/map-invert`: `sort-keys` values are unique.
   - `and-list` matches `names-text` and the possessive join.
   - `index-where`, `seek`, `concatv`, `mapv-indexed`, `keepv-indexed` and `map-into` match the forms they replaced.
   - `curves/clamp` was `min(max)`, which is the same as `Math/clamp`.
   - `parse-bpm` through `tempo` matches the old `pos?` + `isFinite` check.
   - Every `status-indicator` caller passes `:size`.
4. **Stale closures.** No handler moved. `on-commit` fns changed only their `parse-port` reference, and no new listeners were installed.
5. **TestFX and tests.**
   - No interaction changed shape. Hit tests are unit-tested, and the `canvas-interaction-test` and `settings-test` UI namespaces pass headless (*Ran*: 11 tests, 0 failures).
   - The 8 focused unit namespaces pass (*Ran*: 24 tests, 185 assertions).
   - kondo on views, css and test/views: 0 errors, 0 warnings (*Ran*).
   - No test was deleted or loosened (`common_test` now calls `u/cell-label`, with the same assertions).
   - Nothing in the diff touches the safety stage: `safety_editor.clj` is a view, and its `clamp1` is equivalent.

VERDICT: fix-first (finding 1; 2 and 3 alongside).
