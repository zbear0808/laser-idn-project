# C5: time waves in a modulator's settings (range-waves)

**Status:** Done (5de19dec..b796623d; the integrator merges it)   **Last verified against:** a203f1b3   Lane brief, tier 1; the overview's row C5.

**Now.** A modulator's setting marked `:knob?` (`modulators.clj:37-38`, `:47`, `:50`; cached by `modulator_registry.clj:44-46`, read by `knob-fields` `:111-116`) may hold a config only when `knob?` says it's `:external` (`modulation.clj:68-73`). `knob-value` (`:153-158`) reads anything else, a Sine included, as the setting's registry default, so `{:type :sine :max {:type :sine …}}` plays with Max 1.0 (pinned today by `spread-test/a-deeper-or-per-point-knob-reads-the-default-test`). The handler refuses a non-external type for a `:mod-field` (`events/handlers/modulator.clj:103-109`), and the editor lists only `:external` types in a setting's selector (`modulator_param_control.clj:58`).

**Design.** A setting may also hold a *setting wave*: a `:wave`-category type (Sine, Triangle, Sawtooth, Ease In/Out/In-Out, Square, Random, Decay ★: every time wave the registry has; Decay is how a keyed amplitude ramp reads, closest to BEYOND's keyed lanes) whose `:spread` is absent or 0 and whose own values hold no map. `with-knobs` (`:160-172`) resolves it as it resolves a knob: `resolve-param` at the frame's context, in its own period, unit, phase, loop mode and Restart on; NaN or a bad config reads the setting's default. One level deep, as today.
- `modulation.clj`: **NEW** `setting-categories` `#{:external :wave}` and `setting-source?` (a config of those categories that doesn't spread); `knob-value` and `spreads?` (`:75-84`) take `setting-source?` where they took `knob?`. `knob?` stays for a cue's Speed (`show_time.clj:209`, `cue_chain.clj:151-162`), which stays knob-only ★ (not a modulator setting; out of C5).
- `events/handlers/modulator.clj` (deviation: §10 doesn't list it, but it's the Min/Max editor's handler and no lane owns it): `selectable-type?` and `handle-toggle-knob` (`:25-36`) accept `setting-categories`.
- `modulator_param_control.clj`: the selector takes a `:categories` prop (the setting row `setting-categories`, the cue Speed row `#{:external}`); a setting's own editor hides Spread and Across; the ∿ tooltip says "Follow a MIDI CC, OSC, Fader or a wave".
- Cost: `make-param-resolver` (`effects.clj:423-447`) already resolves settings once a frame before compiling, so a setting wave is one evaluation per frame, never per point.

**Data the converter writes** (keywords and finite numbers). BEYOND's Y Oscillator with a moving amplitude, as a Translate:
`{:effect-id :translate :params {:x 0.0 :y {:type :sine :period 0.5 :spread 6.0 :across :x :min {:type :sine :min -0.1 :max -0.3 :period 8.0} :max {:type :sine :min 0.1 :max 0.3 :period 8.0}}}}`: amplitude A(t) from 0.1 to 0.3 over 8 beats, both bounds the same wave mirrored.

| Input | Output |
|---|---|
| `{:type :sine :min 0.0 :period 1.0 :max {:type :sawtooth :min 1.0 :max 2.0 :period 4.0}}` at beat 0 | 2.0 (the sawtooth ramps down from its Max; the outer sine at its peak) |
| same at beat 2 | 1.5 (inner sawtooth half way; outer sine at its peak again) |
| inner `{:type :sine :spread 1.0 …}`, `{:type :pos-x …}`, `{:type :envelope …}`, an inner with `:max {:type :midi …}`, `:min ##NaN` | Max reads its default 1.0 |
| outer `:spread` a plain Triangle; resolver over 5 points | per point, the Triangle read once that frame |
| no config in any setting | `with-knobs` returns the config itself (`identical?`), so `effects_pin.edn` doesn't change |

**Invariants:** one setting wave evaluates once per frame per param, not per point; a saved show without one plays as before; a bad number in one reads the default; text in its other fields (`:period "4"`, `:once-periods`, `:changes-per-beat`, `:duty-cycle`) throws out of `with-knobs`, as it does in an outer wave, and the per-effect catch (`make-effect-transducer`, `animation/effects.clj:293`) takes it: that effect is skipped and reported, and the rest of its chain draws.

**Tests.** `spread-test/a-wave-sets-a-sines-max-test`, `…/setting-waves-resolve-once-a-frame-test`, `…/a-deeper-or-per-point-knob-reads-the-default-test` (Sine leaves its bad list); `modulator-handlers-test/a-field-takes-a-knob-or-a-wave-test`; `registry-property-test` (random knobs may be waves); `open-sweep-test` (its Reveal's Start becomes a Sine whose Max is a wave); `modulator-editor-test/a-wave-on-max-follows-the-beat-test`; `modulator-param-control-test`. Contact sheets before and after.

## As built
Commits: 5de19dec brief; a56a4fb8 modulation (`setting-categories`, `setting-source?`; `knob-value`, `spreads?`); 913c9eba the handler; a5cc57b9 the editor (the selector's `:categories`, no Spread/Across in a setting's wave, the tooltip); b796623d docstring lengths.
Red first, then green: `spread-test` (9 assertions: Max read 1.0), `modulator-handlers-test/a-field-takes-a-knob-or-a-wave-test` (3 failures, 2 errors), `modulator-editor-test/a-wave-on-max-follows-the-beat-test` (2 failures, 3 errors). Green: spread, modulation, effects, effects-pin (golden unchanged), registry-property (and 25 seeds), open-sweep, modulator-handlers, modulator-param-control, comments, or-defaults; UI modulator-editor and cue-speed (27 tests); kondo and reflection clean.
Contact sheets, `debug-output/c5-before.png` and `c5-after.png` (the Y Oscillator above on a horizontal line, beats 0–4): before, the same amplitude in every column (Min and Max read their defaults); after, it shrinks to 0.1 at beat 2 and swells back to 0.5 at beat 4.
Deviations: the handler `events/handlers/modulator.clj` isn't in §10's list (it serves the Min/Max editor; no lane owns it). The table's first row was 1.0 in the first draft: the sawtooth ramps down, so it's 2.0.
Left: a cue's Speed stays knob-only; BEYOND's keyed amplitude (19 of 22 kind-18 items) isn't periodic, so the converter writes the nearest wave or a Decay.
