# Review: space-time-modulation S1–S4 (integration diff origin/master...HEAD)

## Findings

1. **should-fix**: `src/laser_show/services/offline_render.clj:118`. `show-time/step` gets `nil` inputs, so a cue whose Speed is a knob reads the knob with no input. That gives its Min, which defaults to 0.25x. An export or contact sheet then plays at a different speed from live. `input-values` already exists at line 24 of the same file. Fix: pass `{:input-values (input-values state)}`, or `inputs` if it holds that. As-built defers this to S5, but that lane is not built. *Read*
2. **should-fix**: `src/laser_show/views/components/modulator_param_control.clj:233`. `spreads?` needs `(number? spread)`. When Spread follows a knob, the wave does spread (effects resolves `with-knobs` before `spreads?`), but the Across row is hidden. The user can't choose Across and is stuck on Points. Fix: show Across when `:spread` is a knob (`mod/knob?`) or a non-zero number. *Read*
3. **should-fix (risk)**: `src/laser_show/animation/modulation.clj:68-90`. `spreads?` and `config-requires-per-point?` see a knob in `:spread` as 0. That is correct only because `effects.clj:426` resolves knobs first. Any future caller that passes a raw config would miss the per-point path without any error. Fix: a docstring note, or have `spreads?` treat a knob as spreading. *Read*
4. **nit**: `src/laser_show/animation/show_time.clj:226`. Speed scales the bpm given to `update-cue-timing`, so the resync phase glide also runs faster by the same factor. That is probably fine, but the docs don't mention it. *Read*
5. **nit**: `src/laser_show/services/offline_render.clj:110-118`. With a number Speed, offline beats are still sampled on the global clock. For example, at 2x "beat 4" is cue beat 8. Whether that is wanted needs a ruling. *Read*
6. **info, P8 overlap**: there is no `param-curves/modulated-config` in this tree (grep), so P8 hasn't landed and there's no conflict yet. When P8 lands it must handle a `:min` or `:max` that holds a knob map (plan §9). *Ran grep*

## Checked, no issue
- Spread 0, absent or bad: `spreads?` uses `finite-or … 0.0`, so the config is not per-point and goes through the old path. `effects_pin.edn` adds only `:reveal` rows. A config with no knob comes back `identical?` from `with-knobs`. *Read*
- Speed 1.0 or absent takes the `==` guard, so the old path runs exactly. `sped` scales `accumulated-ms` separately from beats, with no double scaling (cue_timing.clj:164). *Read*
- A nested knob, or a knob reading NaN, falls back to the registry default (`knob-value`, `not-any? map?`). The NaN guard in effects now looks one level deeper. `cue-speed` clamps with `finite-in`. *Read*
- New, Open and undo for Speed: it is stored on the cue chain in session state (`:chains :cue-chains`), with the undo label and the show-lock block. It's not runtime state, so New and Open replace it. *Read (handlers); not run*
- Stale closures: the param rows are keyed with `:fx/key`, and the events are built from props each render. *Read*

## Not run
I ran no tests (out of scope). I did not render Reveal on hardware.

VERDICT: land (fix #1 and #2 soon; neither is a regression for an existing cue)
