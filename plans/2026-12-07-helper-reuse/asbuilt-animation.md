# As built: lane A (animation, routing)

Branch `helper-reuse/animation`, forked from `helper-reuse/integration` at 83cb49c2. Review: `review-01-animation-routing.md`. Every speed claim is *unverified*: no scorecard or benchmark was run (the integrator runs the scorecard on the merged tree).

## Commits

| Commit | Findings | What |
|---|---|---|
| b5b95943 | A1, A2 | Effect and modulator defaults cached at registration |
| d8cc195d | A3 | RGB Curves LUTs built once per curve, in a bounded cache, read as double arrays |
| e24cc241 | A4, A5, A6, C3, C4 | Keyframe searches: primitive `index-after`, `u/index-where`, vectors, one clamped finder |
| cf57d8bb | A7, A8, C1, C2 | One unit clamp; Colour Filter clamps once; `with-point-context` assocs |
| a6089462 | A9 | Eager `flatten-chain`, `u/mod-double` in cue-timing, one no-step zone transducer, `plan-points` transduce |
| 17ad5b4d | B (new finding) | **fix:** a zone pattern's `:width` of ±Inf or past a long no longer throws |
| f015d3b4 | B | Decimate's `in-range` and `switch-at` read with `cue-timing/finite` and `/tempo` |
| 7259f54f | D | `u/map-into`, `u/mapcatv`, `u/concatv`, `u/removev`, `u/seek`, `Math/clamp`, `rseq`, two `into`s |
| affe1b44 | C5 (rename), C6 (share only), C7 | `zone-remap/number-or` public, used by zone_patterns; `defaults` → `u/map-into`; `same-or` → `same-elements-or` |
| b215307c | C7, C9 | `cue-chains/get-default-params` deleted (presets'); `effects/clamp-after?` |
| ac916075 | C3 | `merge-pictures` uses `u/index-where` |

## How A1/A2 keep the cache out of what is published

The defaults sit in the registration's **metadata** (`::effects/defaults`, `::modulator-registry/defaults`), set by `register-effect!` and `register-modulator!` each time a type registers, so a reload or a re-registration (as `dialogs_test` does) recomputes them. `=` ignores metadata, so `get-effect` and `get-modulator` compare equal to the definitions as before (`registries-handlers-test/published-registries-are-data-test` unchanged and green). `registries/descriptor` is now `(with-meta (u/remove-vals registration fn?) nil)`: the metadata is dropped on purpose, so `[:backend :registries]` and the descriptors are the same data as before. `effects/get-default-params` and the new `modulator-registry/get-defaults` read the metadata (nil for an unknown id; `(merge nil config)` is `(merge {} config)`). No add-on API publishes effects or modulators. Tests: `effects-test/defaults-are-cached-when-an-effect-registers-test`, `modulation-test/defaults-are-cached-when-a-modulator-registers-test` (re-registration, `=` unchanged, descriptor meta nil).

## A3 bound

`calibration/!lut-cache`: `[[[r g b] luts] …]`, newest first, at most `lut-cache-size` (16) curve triples, compared with `=` (the `!track-cache` pattern). Tests: `rgb-curves-read-their-luts-as-before-test` (bit for bit against the old vector LUT read, NaN and past-the-ends included; green on the old code too) and `rgb-curves-keep-a-bounded-lut-cache-test` (40 curves → ≤ 16 kept; asked again → identical arrays; fails to compile on the old code).

## A4

`index-after` is `^long [^doubles ^double]`, a loop returning -1. The old `(loop …)` in a `let` binding compiled to a fn returning an Object, so it boxed every point; moving it inline didn't help (boxed-math warnings), a hinted fn did. NaN position: covered bit for bit by `effects-pin-test/compiled-modulators-as-before-test` (`p2-edges` has NaN and ±Inf x and y); added `modulation-test/compiled-spatial-keyframes-at-a-nan-position-test`.

## Bad-value fix (red then green)

`zone_remap/clamp-width` cast a show's `:width` with `(long width)`, which throws `Value out of range for long` for ±Inf and any double past a long. The review had it as the same results as `cue-timing/finite`; only NaN was quiet. Now: `cue-timing/finite` (1 otherwise), clamped to 1..n as a double, then cast. Every width that worked lights the same places.
- Red: `zone-remap-test/a-width-that-isnt-a-finite-number-is-one-place-test`, 33 tests, 0 failures, **12 errors** on the old code.
- Green: 0 failures, 0 errors.

The B swaps in f015d3b4 are the same results: new assertions in `points-test/chain-budget-reads-the-params-test` and `zone-maps-test/switch-at-table-test` pass on the old code and the new.

## Tests

Final focused run, all together: 28 namespaces (effects-pin, effects, effects-coverage, registry-property, modulation, keyframes, interpolation, calibration, points, shape, intensity, cue-chains, cue-timing, chains, pulses, time, generators, show-time, effect-presets, routing compose, zone-patterns, zone-remap, zone-maps, targets, rig, refs, legacy-shows, events registries-handlers): **464 tests, 213,923 assertions, 0 failures, 0 errors**. legacy-shows-test's golden frames are unchanged.
- `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed, every file at its baseline count (no new reflection or boxed-math warning).

## Contact sheets

Script `test-results/hr-a/sheets.clj` (gitignored), run with `clj -M:mac-arm:dev test-results/hr-a/sheets.clj <tag>`: the starter show's [0 0] circle with a sine-modulated Scale, a per-point Hue Shift, a Colour Filter, a pos-x spatial keyframe Intensity and a time keyframe Rotation, and an RGB Curves calibration on Laser 1 (stages render, calibrated, sent); plus selectors [0 0], [1 0], item-zones [0 0] and timeline [0 0].
- Before (83cb49c2): `test-results/hr-a/{starter-fx,selectors-00,selectors-10,item-zones-00,timeline-00}-before.png`
- After (ac916075): the same names with `-after.png`.
- All five pairs are **byte-identical** (`cmp`). Frames didn't change.

## Skipped, with why

- 01 B `rig/split-width` ±Inf, the `zone_remap`/`zone_patterns` NaN rate/offset → default, and C8: the owner's call (brief). C6 is built only as far as one shared reader (`zone-remap/number-or`), which keeps NaN and ±Inf as numbers, so the owner's answer is one edit.
- 01 B `fit_guard.clj:33` `clamped`, D `fit_guard.clj:168` `mapv-indexed`, D `step_grid.clj:182, 281` and C9's `step_grid` length clamps: phase-0 files, and these aren't calls to phase-0 helpers.
- D `test_pattern.clj:60` `concatv`: the safety stage's file; one `concatv` isn't worth a new require there.
- C9 compiler preludes: a shared helper would hand back `[min range]`, boxing both into each per-point closure (type-hint rule). The evaluators' missing `:min`/`:max` defaults stay: `evaluate-modulator` merges the registry's first, so they never show.
- C3 `vibes/library`, `timeline/takes` `index-of`: lane B's files. C5's move was phase 0's.
- E (safety stage): nothing changed.

## Requests for other lanes

- **Lane D:** `views/components/visual_editors/curve_canvas.clj:52-53`: `(curves/clamp (double x) 0.0 1.0)` → `(Math/clamp (double x) 0.0 1.0)` (and the same for y). Then `curves/clamp` has no caller and the integrator can delete it (`animation/effects/curves.clj:18-21`).
- **Lane C:** the review's cross-area note: `input/osc.clj` `parse-osc-value` lets NaN or ±Inf into the input store (covered by 03 A2 in the overview).
