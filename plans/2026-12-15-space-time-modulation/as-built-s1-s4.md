# Space-time modulation S1–S4: as built

**Branch:** `space-time-modulation/s1-s4`, from `beyond-gaps/plans` (`03659721`). S5 (Laser delay) is not built: it waits for target-steps P1 on master.

## Commits

| Hash | Subject |
|---|---|
| `f206ddb9` | feat(effects): Reveal, a window along the drawn path (BG-4 S1) |
| `347ec31a` | feat(modulation): Spread and Across on the seven phase waves; Moves on spatial keyframes (BG-4 S2) |
| `8f76a924` | plan(space-time-modulation): S1 and S2 built |
| `8876005e` | feat(modulation): knobs on a modulator's Min, Max, Phase and Spread (BG-4 S3) |
| `b2778f0b` | feat(show-time): a grid cue's Speed, 0.25x to 4x, a number or a knob (BG-4 S4) |
| `ebc57bf6` | refactor: deslop space-time-modulation/s1-s4 |

## What was built

- **S1 Reveal** (`animation/effects/shape.clj`): `:reveal`, params Start, End, Offset, Along (Whole frame, Each stroke). A buffering transducer; drawn length is the sum of lit segments; the window wraps with Offset; a frame or stroke with no drawn length counts its lit points; the hidden part goes dark in place; the cut points move along their own segments; a gap inside one segment is drawn whole. At Start 0, End 1 it is `identity`.
- **S2 Spread, Across, Moves**: `spread` and `across` rows on the seven phase waves (`modulators.clj`). `modulator-evaluators/position-fn` is the one definition of a point's place; `spread-compilers` compile a spread wave once a frame from the base context; the seven evaluators share `wave-shape`, so Spread 0 computes exactly what it did. `modulation/spreads?`, `reads-time-per-point?`; every registry compiler takes `[config point-count context]`. `make-param-resolver` passes the base context only to a config that `reads-time-per-point?`. Keyframes: `kf/moves?`, `kf/moving-position`; the compiled and interpreted paths both scroll. Editors: Across hides while Spread is 0 (the param rows are now keyed with `:fx/key`); the keyframe panel has Moves (`#keyframe-moves`) with Period and Unit while it moves.
- **S3 Knobs**: `:knob? true` on Min/Max of every type but MIDI CC, OSC and Fader, and on Phase and Spread. `modulation/knob?`, `knobbed?`, `with-knobs`; `evaluate-modulator`, `compile-per-point-modulator` and `make-param-resolver` resolve knobs (once a frame). `reg/knob-fields` is cached at registration; `reg/get-static-value` reads a knob at its static value, so an off modulator's midpoint never throws. `:modulator/toggle`, `:set-type`, `:update-param` take `:mod-field`. The editor's knob row: `#mod-knob-<param>-<field>`, the knob's type (`#modulator-type-<param>-<field>`, External only) and its own fields.
- **S4 Speed**: `show-time/cue-speed`; `advance-run` scales the tempo and the tick's ms; `step` reads `:input-values` (the show clock passes them). `:cue-chain/set-speed` (number, text, knob toggle, knob type, knob field; 1.0 removes the key) with the undo label "Change Cue Speed", in the show lock's `blocked-events`. The cue editor footer: Speed (`#cue-speed`, `#mod-knob-cue-speed`), from the new public `modulator-param-control/knob-number-control`.

## Tests run (all green at `ebc57bf6`)

- Unit, one JVM: `modulation-test`, `keyframes-test`, `effects.shape-test`, `effects-pin-test`, `registry-property-test`, `modulator-handlers-test`, `cue-chain-handlers-test`, `show-time-test`, `open-sweep-test`, `history-handlers-test`, `show-lock-test`, `effects-coverage-test`, `effects-test`, `persistent-test`, `show-clock-test`, `cue-timing-test`: 497 tests, 8144 assertions, 0 failures.
- `comments-test`, `or-defaults-test`, `docs-test`: green.
- UI headless: `modulator-editor-test`, `cue-speed-test` (NEW), `dialogs-test`, `preset-param-editor-test`: green.
- kondo `src test scripts` at warning: 0; reflection check: passed, baseline unchanged.
- Red runs first: S1's seven shape-test vars failed (10 assertions) with no `:reveal`; S2's spread and moves vars failed (no `position-fn`, Moves read as Still, 2-arg compile); the new Across combo showed `:points` until the rows were keyed; S3's handler vars failed (13 assertions) on the old handlers; S4's `show-time-test` didn't load (no `cue-speed`).

## Pins

- `effects_pin.edn`: only Reveal's five rows added (`[:reveal …]`); no other row changed through S2–S4.
- Spread 0, absent or bad is a `ConstantNumber` (`spread-zero-is-a-constant-test`); a config with no knob is itself (`knobs-resolve-once-a-frame-test`); a cue without `:speed` runs the old path (`== 1.0` guard).

## Contact sheets (`debug-output/`, gitignored)

- S1: `bg4-s1-starter-before.png` (base `shape.clj`) and `bg4-s1-starter-after.png`: the same circle, unchanged. `bg4-s1-reveal-circle.png`, `-text-frame.png`, `-text-stroke.png`: draw-on over 4 beats; `-dash.png`: a quarter-length dash running round a circle (Offset on a Sawtooth).
- S2: `bg4-s2-wave-before.png` (a line, Translate Y on a Sine: the whole line bobs) and `bg4-s2-wave-after.png` (Spread 1 across Points: a wave runs along the line). `bg4-s2-chase-angle.png`: Intensity spread 2 across Angle on a circle, two bright arcs turning.
- S3: `bg4-s3-knob-0.25.png` and `-0.75.png`: one cue, a Sine's Max on CC 21; the circle swings about three times further at 0.75.

## Deviations

- **Draw-on needs Min 1, Max 0.** This app's Sawtooth ramps down (`time/oscillate`), so "End on a Sawtooth" un-draws; the sheets use Min 1, Max 0. The plan's Start-here sentence and C-1's example are left as written.
- **Moves isn't filled on open.** Adding `:moves` to `kf/default-config` makes `kf/filled` write `:moves :still` into every saved animation, so `resources/default-show/` would have to be re-exported. Instead a missing or bad `:moves` plays Still (`kf/moves?`), and the panel shows Still. C-3's "filled to :still on open" doesn't hold: it reads as Still.
- **One place definition** (quality review): NEW `laser-show.animation.place/place-fn [kind normalize? point-count]` is the only formula for a point's place. Spread's Across (always normalized), the per-point compilers (`place-compiler`, `compile-point-index`), the compiled keyframe drivers and `kf/calculate-spatial-position` (through `kf/driver-places`) all read it; `mod-eval/position-fn` is gone. Pinned by `place-test/place-by-kind-test` (an input → output table) and `every-reader-reads-the-one-place-test`; `effects_pin.edn` unchanged.
- **New knob ids.** The UI test uses Intensity's Amount, so its id is `#mod-knob-amount-max`, not `#mod-knob-x-scale-max`.
- **No scorecard metrics.** The brief forbids a lane running the scorecard, and a metric without a baseline fails it, so `:reveal`, `:chain-spread` and `:chain-knob` are left to the integrator (reply, Requests).
- **Files outside the lane table:** `events/handlers/history.clj` and `events/show_lock.clj` (one line each, as §6 asks), with their tests' valid-event tables (`history_handlers_test.clj`, `show_lock_test.clj`); `modulator_handlers_test.clj`'s Square defaults gain `:spread 0.0 :across :points`.
- **Offline render reads the values it is given** (review fix): `offline_render.clj` passes `{:input-values inputs}` to `show-time/step`, so a knob Speed plays in an export or contact sheet as live (`offline-render-test/a-speed-knob-reads-the-values-given-test`).

## Review fixes (review-modulation.md #1–#3)

- #1, offline render: above. Red: two assertions failed (the knob played at its Min); green after.
- #2, Across shows when Spread follows a knob: the editor reads `mod/spreads?` (`modulator-editor-test/across-shows-when-spread-follows-a-knob-test`; red: timed out on a hidden Across).
- #3, `spreads?` treats a knob in `:spread` as spreading, so `config-requires-per-point?` and `reads-time-per-point?` hold for a raw config too (`modulation-test/a-spread-knob-spreads-test`; red: three assertions).

## Quality review fixes (review-quality.md)

- Place formulas: above.
- The modulator editor's Min/Max rows take the parameter's range over their registry row's (-10..10), with no `(or … -10.0)` literal.
- `modulation_test.clj` was 1,095 lines: the Spread and knob tests moved to NEW `laser-show.animation.spread-test`; the position check went to `place-test`.
- Tests: place, spread, modulation, keyframes, effects-pin, registry-property, effects, effects-coverage, comments, or-defaults and docs green (169 tests); `modulator-editor-test` green; reflection check passed. These are refactors under the pin, so there was no red run; `place-test` is new with `place.clj`.

## Footer fit (integration fix)

At the Cue Chain Editor's minimum 960×640 the footer's Speed label showed "Sp…" (`main-window-test/cue-chain-editor-footer-fits-test`, red on this branch). `knob-number-control` is compact now: its label keeps its width (`:min-width :use-pref-size`), the field is 40 px with 2/4 px padding, spacing 4. Green after: that test, `cue-chain-editor-footer-says-what-it-does-test` and `cue-speed-test`.

## param-automation P8

S3 touches the shape P8's `param-curves/modulated-config` reads: a modulator's `:min` or `:max` may now hold a knob config. As planned (§9), whichever lands second makes `modulated-config` modulate a knob field's inner `:min` and `:max` instead of skipping the config.

## What's left

- S5 Laser delay (after target-steps P1 on master).
- The integrator: scorecard baselines for the three metrics; a hardware look at Reveal's cut points (no bright dot at a cut, dark travel dark).
