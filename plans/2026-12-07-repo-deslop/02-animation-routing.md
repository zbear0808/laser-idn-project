# Repo deslop survey: 02 animation + routing

**Status:** Review (2026-12-07)   **Last verified against:** 1ce078bf
**Depends on:** none   **Supersedes:** none   **Related findings:** the plan is `00-overview.md` in this folder

Read at `1ce078bf` (branch `repo-deslop/plan`, origin/master `39169412`). Paths under `src/laser_show/` unless they start with `test/`.
*Ran*: kondo on `src/laser_show/animation src/laser_show/routing`: 0 errors, 0 warnings (6 info: redundant coercions, `effects/points.clj:47,82`, `fit_guard.clj:226`, `routing/rig.clj:134`, `routing/targets.clj:240`, `routing/zone_maps.clj:147`). Everything else is *Read* (grep plus reading).

Already owned elsewhere, so not counted: `animation/modulation_diagnostics.clj` (deleted by tech-debt 05 phase 3), routing debug atoms in `routing/zone_effects.clj` (tech-debt 05), `show_time.clj`'s runtime move to `services/ticks.clj` (tech-debt 05 phase 1; see the batching note), `chain_paths.clj` (survey-followups item 4).

## 1. Counts

The mechanical grep found **140** `(or … literal)` sites (it also catches chains that end in a literal), **23** `:or {}` maps (about 85 keys), and about **22** `(get m k default)` reads that act as defaults.

| Kind | Sites | Class |
|---|---|---|
| A. Modulator config re-defaults a registry param (`evaluate-modulator` already merges `reg/get-defaults`) | ~49 (27 `or`, 10 `:or` keys, 12 compiler `get`s) | SLOP-REQUIRE, 1 BUG |
| B. Clock / timing-context accumulators (`:accumulated-beats`, `:accumulated-ms`, `:phase-offset(-target)`, `:effective-beats`, resync-rate, per-point x/y/idx/count) | ~60 | SLOP-MOVE to the constructors that already set them |
| C. Keyframe-modulator config (`:driver :period :time-unit :loop-mode :edge-behavior :normalize? :interpolation`) | ~15 | SLOP-MOVE plus **4 BUGs** |
| D. `(or x {})` / `#{}` / `[]` before a fn that takes nil anyway (`reduce-kv`, `get`, `contains?`, `vec`, `sort-by`) | 19 | SLOP (no-op) |
| E. Literals for named values | ~14 | SLOP |
| KEEP-READER (`cue-timing/finite` then a default) | 5 | keep |
| KEEP-NIL / KEEP-CHAIN | ~25 | keep |
| Cat 2 docstrings (compatibility, or restating the name) | 6 + ~40 of 58 `Parameters:` blocks | SLOP |
| Cat 5 dead code | 7 dead + 11 used only by tests | SLOP |
| Cat 7 copies | 6 groups | SLOP (2 disagree, nit) |
| Cat 8 hand-made finite checks | 2 (+2 SAFETY) | SLOP |
| Cat 9 pass-throughs | 6 | SLOP |
| Cat 6 nesting | 0 worth changing (the nested `if`s on `^double` paths are there on purpose) | keep |
| Cat 10 tests | not surveyed beyond the hand-built contexts noted under B | n/a |

Totals: **about 181 slop code sites** (plus about 40 docstring blocks), **5 bugs** (1 the user can see today, 4 latent) and 2 nit-level disagreements, and **4 SAFETY items**.

## 2. Bugs

1. **Keyframe `:normalize?`: the UI and the engine disagree, and the user can see it today (should-fix, Read).** The constructor `events/handlers/keyframe.clj:121-129` sets no `:normalize?`. The panel reads `(:normalize? keyframe-modulator false)` (`views/components/visual_editors/keyframe_modulator_panel.clj:446`). The engine defaults it to true at `animation/keyframes.clj:78` (`(get config :normalize? true)`), `animation/modulator_evaluators.clj:277` and `:446` (`:or {… normalize? true}`). *What the user sees:* a new keyframe animation on the Radial driver shows Normalize unticked, but it does normalize (√2), so the first tick changes nothing. *Fix:* one keyframe-modulator constructor (below) that sets `:normalize?`, with every reader dropping its default. Which value it takes is the owner's call: true keeps how shows play now.
2. **Keyframe `:period`, latent (should-fix, Read).** The constructor (`keyframe.clj:124`) and the panel (`keyframe_modulator_panel.clj:221` `(or period 4.0)`, `:441`) say 4.0, but `keyframes.clj:48` has `:or {period 1.0}`. A modulator loaded without `:period` plays 4× faster than the spinner shows.
3. **Keyframe `:edge-behavior`, latent (should-fix, Read).** The constructor (`keyframe.clj:127`) and the panel (`:147`, `:445`) say `:clamp`, but `keyframes.clj:117-119` gives a time driver `:wrap`. A modulator loaded without the key wraps while the dropdown shows Clamp.
4. **Keyframe `:driver`, not reachable today (nit, Read).** The constructor, the panel (`:435`), `keyframes.clj:102,117` and `modulation.clj:161` say `:time`, but `modulator_evaluators.clj:277,446` say `:point-index`. That config is only built for a spatial driver (`effects.clj:327-331`), so the copy is unreachable.
5. **MIDI `:cc`, latent (nit, Read).** The registry says 1 (`animation/modulators.clj:117`) but `eval-midi` reads `(or cc 0)` (`modulator_evaluators.clj:156`). It differs only for a saved `:cc nil`, which `(merge defaults config)` keeps: the editor shows CC 1 while the engine reads CC 0.
- Nit-level copies that disagree, and aren't reachable in production: trace-fade's own beat clock `effects/intensity.clj:96-101` leaves out `:accumulated-beats`, which `time/get-beats-from-context` (`animation/time.clj:100-106`) falls back to; and `cue_timing.clj:95`'s nil literal `{… :last-frame-time 0}` isn't `show_time.clj:68`'s `:global`.

**The fix for 1–4:** add `keyframes/new-config` (or a def) holding the defaults. The handler (`keyframe.clj:121`) builds from it, the panel reads the stored values, and a load fill goes in `state/migration.clj`. Delete the readers' `:or` and `get` defaults (`keyframes.clj:48,58,78,102,117`, `modulation.clj:161`, `modulator_evaluators.clj:277,290,446,485`, `keyframes.clj:232`). Write a failing test for bug 1 first.

## 3. Slop by category

### 3A. Modulator config re-defaults the registry (cat 3, SLOP-REQUIRE)
`modulation/evaluate-modulator` (`animation/modulation.clj:204-205`) and `compile-per-point-modulator` (`:263-264`) merge `reg/get-defaults` before any evaluator or compiler runs. So these reads repeat `animation/modulators.clj`'s params, and all of them agree except MIDI `:cc`.
- `animation/pulses.clj:190-196,203,229,235-236,263,267-268,285-291` (15: envelope, step and energy `min/max/attack/release/curve/steps/glide/rise/fall`).
- `modulator_evaluators.clj:100` (decay `duration`), `:134` (`once-periods`), `:154,163,224` (`:or {min 0.0 max 1.0}` on midi, osc and angle, while pos-x, pos-y and radial have none), `:156` (cc, BUG 5), `:184-186` (macro), and `:336-415`: 12 compiler `(get config :min 0.0)`-style reads.
- `animation/time.clj:144` (`(or duration 1.0)`), `:163,165` (`:or {period 1.0 phase 0.0 once-periods 1.0 time-unit :beats}`, and then `(or once-periods 1.0)` again on the next line).
- *Fix:* make the merge in those two fns skip nil values, the way `routing/zone_remap.clj:291-294` `with-defaults` does, so that a saved nil also gets the default. Then delete the readers' defaults.

### 3B. Clock and timing-context accumulators (cat 3, SLOP-MOVE)
The constructors already set every key: `show_time.clj:61-70` (`initial-runtime`: `:global` and `:pulse-clock`), `cue_timing.clj:286-302` (`create-cue-timing-state`), `:304-332` (the resets), and `modulation.clj:69-106` (`make-context` and `make-base-context`, which also have `:or` on the same keys *and* `(or … 0.0)` inside, `:71-76`, `:94-97`).
- The re-defaults: `cue_timing.clj:75-79,125-127,134-135,147,187,197-202,219,243-245,273-280,343,361` (24), `show_time.clj:124-126,143,156,204,216,731-733` (11), `pulses.clj:74-75,117-118` (the pulse clock, read twice), `time.clj:115,132,135,184`, `intensity.clj:93,97-98`, `modulator_evaluators.clj:137,282-285`, `keyframes.clj:53,57,74-77`, `routing/zone_maps.clj:145,200`.
- `update-cue-timing`'s docstring (`cue_timing.clj:178-180`) promises "Missing accumulators … count as 0, and a missing resync-rate as 4 beats". That contract goes with the defaults.
- *Cost:* tests build contexts by hand (`{:time-ms … :bpm …}`: `test/laser_show/animation/effects_test.clj` 18 sites, `keyframes_test.clj` 4, `backend/multi_engine_test.clj` 3, `modulation_test.clj` 2, `time_test.clj` 1). They move to `mod/make-context`. `time.clj:91-106`'s time-ms/bpm fallback exists only for them (its docstring says so: cat 2).

### 3C. Keyframe-modulator config: see § 2.

### 3D. `or` before a fn that already takes nil (cat 3/5, delete)
`reduce-kv`, `get`, `contains?`, `vec` and `sort-by` all take nil: `pulses.clj:81,156`; `show_time.clj:230,305`; `routing/refs.clj:244,245,248`; `routing/rig.clj:224,255,568,766`; `animation/item_tree.clj:219,227`; `zone_remap.clj:293`; `effects.clj:200`. Also `show_time.clj:230,338,368,618`: `(or (get-in state [:playback :active-cues]) {})` four times, where `ex/active-cues` (`state/extractors.clj:104`) already exists and `domains.clj:62` defaults it to `{}`. Use `ex/active-cues`.
Not a no-op, so it stays: `routing/compose.clj:214` `(into (or (half :L) []) …)`, because `into` on nil makes a list.

### 3E. Literals for named values (cat 4)
- Resync rate 4.0: `cue_timing.clj:122,127,200` (+ `state/extractors.clj:113`, `domains.clj:85`). One def, beside `cue-timing/default-bpm` (`cue_timing.clj:35`). The 3-arity `update-global-clock` (`:121-122`) is dead (5).
- The identity curve `[[0.0 0.0] [1.0 1.0]]`: `effects/calibration.clj:48-50,72,76,80`, `effects/curves.clj:144` (+ 3× `events/handlers/effect_params.clj:27,50,77`). Make it a `curves/identity-points` def. The three `or`s at `calibration.clj:48-50` are dead anyway: `identity-curve?` and `generate-curve-lut` take nil.
- `[0 0 0 0]`: `rig.clj:212,712` (`placement-key`, `address-key`). One `ipv4-sort-key` helper.
- 7255: `rig.clj:797` (+ `output/driver.clj:194`, `output/discovery.clj:66`, `events/handlers/projector.clj:64,139,269`, `domains.clj:307`). The pure dirs can't read `idn.hello/IDN_HELLO_PORT`, so it needs one pure constant (cross-area).
- `:clock` for step-on: `zone_remap.clj:100`, `zone_patterns.clj:177` repeat `zone-remap/pattern-defaults` (`:51-52`). Have `pattern-t` take `with-defaults` params: `zone_patterns.clj:253` is its only other caller.
- Map id → map, else the default map, written 4×: `routing/rig.clj:452-453`, `zone_maps.clj:108,229` (+ `vibes/library.clj:494-495`, `subs.clj:1298-1299`). One `zone-maps/map-or-default`.

### Cat 2: docstrings
- `time.clj:91-100` ("backward compatibility with tests"), `modulator_registry.clj:187` ("defaults to true for backward compatibility"), `effects.clj:582` ("Alias … for compatibility").
- Restating the name: `effects.clj:118,123`, `types.clj:167`, `time.clj:14`, `modulation.clj:238`, `presets.clj:8,13`.
- 58 `Parameters:`/`Returns:` blocks (`item_tree.clj` 9, `chains.clj` 8, `keyframes.clj` 8, `cue_timing.clj` 7, `modulator_evaluators.clj` 6, `effects.clj` 5, `modulation.clj` 5, …). About 40 of them only list the arg names. Keep the lines that give units and ranges.

### Cat 5: dead code (kondo doesn't see it)
- Dead outright: `effects.clj:127-138` (`list-effects-by-category`, `effect-in-category?`), `time.clj:18` (`beats->ms`), `modulator_registry.clj:131` (`retrigger?`), `modulator_evaluators.clj:172-180` (`eval-input`: `:input` is in the map but `modulators.clj` never registers it), `modulator_evaluators.clj:93-96` (the `decay-curve-factor` re-export), and the 3-arity at `cue_timing.clj:121-122`.
- Public, but only tests call them (owner's call: delete, or keep as a seam): `routing/zone_remap.clj:356` `apply-zone-stage`, `effects.clj:365` `compose-effect-transducers`, `compose.clj:176` `cue-plan`, `effects/points.clj:89` `chain-budget`, `effects/zone.clj:28` `evaluate-zone`, `colors.clj:27-60,120,126` (the 8/16-bit conversions, `rainbow-normalized`, `lerp-color-normalized`), `modulator_registry.clj:116` `all-ui-modulators`.

### Cat 7: copies
- Spatial position written 3× (they agree): `keyframes.clj:63-89`, `modulator_evaluators.clj:236-256`, `:452-479`.
- effective-beats = acc + phase written 5×: `cue_timing.clj:75-77,275`, `show_time.clj:123-126`, `modulation.clj:76,103`, `time.clj:103`.
- `:active?` defaults to true in 3 places: `modulator_registry.clj:190`, `modulation.clj:127,226`.
- `(if (< final-phase' 0.001) 0.9999 final-phase')`: `modulator_evaluators.clj:45,56`.
- The input-store key `[:osc (or channel 0) control]` / `[:midi ch cc]` is built by both the writer (`events/handlers/input_mapper.clj:42-44`) and the reader (`modulator_evaluators.clj:157,166`). One `store-key` fn in `input/store.clj` (cross-area).
- The map-or-default copies are listed under 3E.

### Cat 8: hand-made finite checks
- `rig.clj:243-248` `split-width`: `(and (number? w) (not (Double/isNaN …)))` is `(cue-timing/finite-in w 0.5 1.0 default-split-width)`.
- `fit_guard.clj:29-34` `clamped` is `finite-in`. Check: it keeps a long a long (`:min-fps 20`), and `finite-in` returns a double.

### Cat 9: pass-throughs
- `zone_patterns.clj:50-66` re-exports `pattern-t`, `pattern-step` and `effective-style`. Only `test/laser_show/routing/zone_patterns_test.clj` uses the first two; nothing uses the third.
- `effects.clj:170` `effect-instance-enabled?` (= `chains/item-enabled?`), `effects.clj:581` `resolve-param-fn` (used only by tests), and `modulator_evaluators.clj:93` (see 5).

## 4. Keep
- KEEP-READER: `zone_remap.clj:184,300,306,312` (`(or (cue-timing/finite x) default)`), `zone_remap.clj:291` `with-defaults`.
- KEEP-NIL: `compose.clj:38,60` (a keyword without a namespace), `:214` (`into`), `:310` (sorting by `Long/MAX_VALUE`); `targets.clj:397-398,418` (display text); `step_grid.clj:50-51` (the docstring says so); `pulses.clj:49,59` (a first press has no stamp; `seed` at `:44` stamps `{:id}` only); `fit_guard.clj:295`; `zone_patterns.clj:391` (`style-pad`, documented); `zone_maps.clj:211` (a new uuid); `modulator_evaluators.clj:157,164-166` (an input not seen yet).
- KEEP-CHAIN: `targets.clj:172,190`, `rig.clj:186,603-604,703`, `modulation.clj:231`, `modulator_registry.clj:176-181`. `resolve-item` names its chain; `get-static-value` names it, but its trailing `0.0` is a copy.
- Per-frame code that stays: `types.clj:142-143` and `calibration.clj:21` (`isFinite`/`isNaN` on primitive doubles per point), `effects.clj:231-246` `nan-number?` (it reports NaN; it doesn't read a value), the nested `if`s in `^double` fns, every catch per effect or stage.

## 5. Batching (each batch ≤ ~25 files, checked by its focused tests; every animation/ batch needs a contact sheet before and after)
1. **Keyframe config + BUGs 1–4**: `animation/keyframes.clj`, `modulator_evaluators.clj`, `modulation.clj`, `events/handlers/keyframe.clj`, `views/…/keyframe_modulator_panel.clj`, `state/migration.clj`. Tests: `laser-show.animation.keyframes-test`, `effects-pin-test`, `modulation-test`, `effects-test`, the keyframe handler tests, and the keyframe UI test namespace (targeted-ui-testing). Failing test first. Needs the owner's answer on `:normalize?`.
2. **Modulator registry defaults (3A) + MIDI cc + `eval-input` / the re-export**: `modulation.clj`, `modulator_evaluators.clj`, `pulses.clj`, `time.clj`, `modulator_registry.clj`. Tests: `pulses-test`, `modulation-test`, `time-test`, `registry-property-test`, `effects-pin-test`.
3. **Clock / context (3B) + resync-rate def**: `cue_timing.clj`, `show_time.clj`, `modulation.clj`, `time.clj`, `pulses.clj`, `keyframes.clj`, `effects/intensity.clj`, `routing/zone_maps.clj`, `state/extractors.clj`, plus the test files that build contexts by hand. Tests: `cue-timing-test`, `show-time-test`, `time-test`, `modulation-test`, `effects-test`, `keyframes-test`, `timing-handlers-test`, `laser-show.services.open-sweep-test`. Run it after tech-debt 05 phase 1 moves `show_time`'s runtime, or tell that lane.
4. **Routing no-ops and copies (3D/3E/8/9)**: `routing/rig.clj`, `refs.clj`, `zone_remap.clj`, `zone_patterns.clj`, `zone_maps.clj`, `animation/item_tree.clj`, `show_time.clj` (`ex/active-cues`), `vibes/library.clj`, `subs.clj`, `fit_guard.clj`. Tests: `rig-test`, `refs-test`, `zone-remap-test`, `zone-patterns-test`, `zone-maps-test`, `item-tree-test`, `show-time-test`, `fit-guard-test`, `zone-routing-integration-test`.
5. **Dead code, docstrings, the curve literal**: `effects.clj`, `time.clj`, `modulator_registry.clj`, `effects/calibration.clj`, `effects/curves.clj`, `events/handlers/effect_params.clj`, `colors.clj` (if the owner deletes the test-only fns), plus the namespaces with `Parameters:` blocks. Tests: `effects-test`, `effects-coverage-test`, `colors-test`, `time-test`, the curve or calibration tests, and `laser-show.comments-test`.

## 6. SAFETY
- S1 `animation/safety.clj:41-42` private `finite-number?` is `cue-timing/finite` (cat 8). Read.
- S2 `safety.clj:118,200` `(or limit (:limit default-safety))` twice: the same default `normalize` (`:73`) already applies. Either one helper, or the two callers take a normalized zone. Read.
- S3 `safety.clj:86` `identity?` compares against the literal `[-1.0 -1.0 1.0 1.0]`, not `(:limit default-safety)` (`:20-22`). Read.
- S4 `animation/test_pattern.clj:27-32` `clamp-brightness` passes NaN through (Clojure's `min` and `max` return NaN), so `backend/multi_engine.clj:71` guards it with a hand-made `Double/isFinite` first. `events/handlers/projector.clj:634` stores whatever the clamp gives. `(cue-timing/finite-in b min-brightness max-brightness <default>)` would make it one read, but choosing the default is the owner's call. Read.
