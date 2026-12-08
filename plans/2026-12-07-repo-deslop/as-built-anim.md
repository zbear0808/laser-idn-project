# As built: lane anim (`02-animation-routing.md` § 5 batches 2–5)

Branch `repo-deslop/anim`, from `fdf46b50` (`repo-deslop/integration`). Owns `animation/` (not the safety stage) and `routing/`, and their tests.

## Commits

| Commit | What |
|---|---|
| `bfb74bf1` | **fix M1** (red first): `evaluate-modulator` and `compile-per-point-modulator` merge the registry's defaults skipping nil values, so a saved `:cc nil` reads CC 1. Red: `modulation-test/saved-nil-param-plays-as-the-registry-default-test` read 0.2 (CC 0), and a nil sine or Position X `:min` threw |
| `ceca88c3` | 3A: the evaluators', compilers', pulses' and time's re-defaults of registry params; `eval-input` and the `decay-curve-factor` re-export deleted |
| `0636ba80` | 3B: the clock and context `or`s (cue-timing, show-time, pulse clock, time, keyframes, trace fade); the time-ms/bpm/trigger-time fallback; `update-global-clock`'s 3-arity; `keyframes` loses its `time-ms` argument (`get-keyframe-position`, `calculate-time-position`, `eval-keyframe` take `[config context]`); `make-context`/`make-base-context` hold the one default |
| `c4c2c3f4` | 3D and 9: no-op `(or x {})`s; show-time reads `ex/active-cues` (4 copies); `zone-patterns`' three re-exports deleted |
| `faeae1c4` | **fix** (red first): `rig/split-width` reads `##Inf`/`##-Inf` as the default 0.75, as NaN (they clamped to 1.0 and 0.5), through `cue-timing/finite-in`. Red: `rig-test/middle-policy-test` |
| `a6cfea86` | 3E: one IPv4-first sort key in rig |
| `666da4d2` | D6: dead and test-only code, with its tests (below) |
| `306c3943` | Cat 2: `Parameters:` blocks that only list names (a block with a unit, range or value stays whole), name-restating docstrings; `:active?` read through `reg/active-modulator?` |
| `f0a08b93` | D1: unused bindings (kondo's `:unused-binding` on my dirs and tests: clean after) |
| `945761bb` | deslop of the lane's diff |

Phase 1 had already done 3E's resync rate, identity curve, `IDN_PORT` and `map-or-default`. HEAD differed from the report's line numbers throughout. I re-read every citation.

## Contact sheets

`debug-output/anim-sheets/` in this worktree (gitignored). `sheets.clj` dumps every frame (master, and each laser's render, calibrated and sent) of every cue of the six legacy fixture shows, plus a 30-cue grid on `starter` (every modulator type, `:cc nil`, keyframes on each driver, trace fade, Restart on), at beats 0–4, as EDN. It also draws seven PNGs (`mods-row1`, `midi-cc-nil`, `keyframes-time`, `keyframes-radial`, `trace-fade`, `selectors-0-0`, `item-zones-0-0`). Run it with `SHEET=<dir> clj -M:mac-arm:dev -i debug-output/anim-sheets/sheets.clj`. `before/` is from `fdf46b50`, then one directory after each batch: `b2-after`, `b3-after`, `b4-after`, `b5-after`. `cmp.sh <dir>` compared every EDN with `before/`: **identical after every batch** (two runs of `before` were identical too). The PNGs show stars scaling, the keyframe sweeps and the comet. No sheet can show M1, because the store is empty.

## Tests (focused, all green at HEAD)

modulation, pulses, time, registry-property, effects-pin, effects, effects-coverage, keyframes, cue-timing, show-time, colors, effects.points, effects.intensity, effect-presets, item-tree, fit-guard, comments; routing rig, refs, zone-remap, zone-patterns, zone-maps, zone-effects, zone-routing-integration, legacy-shows, zone-shows; and outside my area, to check nothing broke: events.timing-handlers, services.open-sweep, services.frame-service, services.show-clock, services.reproduction, backend.multi-engine, timeline.playback, replay, recording, recording-property, takes-walk, vibes.engine, reactions, test-support.contact-sheet, starter. `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 warnings. `clj -M:mac-arm:reflection`: passed.

## Deleted tests (D6, and the defaults 3B removed)

- Whole vars: `cue-timing-test/update-cue-timing-is-nil-safe-test`; `colors-test/` `test-normalized-to-8bit`, `test-8bit-to-normalized`, `test-normalized-to-16bit`, `test-16bit-to-normalized`, `test-rainbow-normalized`, `test-lerp-color-normalized`, `test-8bit-normalized-roundtrip`, `test-16bit-normalized-roundtrip`, `test-precision-preservation`; `zone-effects-test/evaluate-zone-test`; `zone-routing-integration-test/evaluate-zone-test`.
- Assertions:
  - `cue-timing-test`: "missing keys count as 0", and `align-global-clock-phase nil`.
  - `time-test`: `elapsed` and once progress without accumulators.
  - `modulation-test`: the time-ms fallback, decay without accumulators, the Fader evaluator "without the registry's defaults", and the `all-ui-modulators` ones.
  - `keyframes-test`: seconds without accumulators.
  - `zone-remap-test`: two `apply-zone-stage` assertions.
  - `effects-test`: compose against `apply-effect-chain`.
  - `points-test`: `chain-budget` against `chain-decimate`.
- Changed input, same expected values: hand-built contexts and clocks now come from `mod/make-context` or the cue-timing constructors (`modulation-test`'s `make-test-context`, keyframes, show-time's `anim-global-clock`). pulses-test's Step calls get the registry's defaults. `effects-coverage-test` gives transducers a real timing context. Trace fade's "no accumulators" check now runs at `half-a-beat-in`.

## Left, and why

- `cue-timing/get-global-timing-context` kept its `or`s in round 1, because `frame_service_test` handed it bare clocks. Round 2 removed them (`69085be2`).
- `zone-remap/pattern-t`'s `:step-on` default stays, because `zone-patterns-test` pins `{}` as "the beat". `zone-patterns`' `rate-text` and the `zone-maps` press-clock reads are fed by the events callers.
- `fit-guard/clamped` stays, because `finite-in` returns a double where `:min-fps` is a long.
- These are not no-ops: `effects.clj` `as-the-editor-shows` `(or params {})` returns `{}` where it would give nil, `pulses/join-views` `(or live {})` would call nil when a view is only `:any`, and `rig` `:overrides` is an output value.
- `rig` `match-outputs`'s port `or` was unverified in round 1. Round 2 removed it (`fcb1459a`).
- `activate-cue`'s `start-beat` default stays, because the events callers rely on it. The keyframes spatial `(or (:x ctx) 0.0)` reads stay, because the zone-stage keyframes have no point (keep-nil).
- `compose/cue-plan` is kept as a seam: `compose-test` and `scale-test` read routing plans through it.
- Cat 7 copies not merged: the spatial position (3 copies), `0.9999`, and effective-beats (one per constructor).
- tech-debt/05 P1: show-time's `or`s removed are `effective-beats`, `shift-target`, seek's beat, `global-beats-at`'s three, the four active-cues copies and chase's cues. Its runtime atom is untouched.

## Requests for other lanes

- **output** (done in round 2 by this lane, `69085be2`): `test/laser_show/services/frame_service_test.clj:400`, `:411`, `:413`, `:424`, `:582` pass `{:effective-beats 0.0}` as the global clock. Use `(:global laser-show.animation.show-time/initial-runtime)`. `test/laser_show/perf/scorecard_test.clj:136`, `:382` (and my `effects_pin_test.clj:47-48`) pass `{}`; use `(cue-timing/reset-global-clock {})`. Then `get-global-timing-context` can read `(double accumulated-beats)` … bare.
- **timeline**: `timeline/playback.clj:58-59`, `:68`: no timing context carries `:trigger-time` now (`make-context` dropped it), so `(dissoc :trigger-time)` and "A :trigger-time from an older context is dropped" can go.

## Question for the owner

The nil-safety tests in 3B (`update-cue-timing-is-nil-safe-test` and the rest above) tested defaults that only hand-built test maps reached. I read D6 as covering them, following the report's "that contract goes with the defaults". If you meant to keep that contract, revert `0636ba80`'s test deletions and its `cue_timing.clj` hunks.

## Round 2 (integrator's, from `1090ed7b`)

| Commit | What |
|---|---|
| `69085be2` | My request to output, made here. `frame_service_test` (5 setups) passes `(:global show-time/initial-runtime)`. `scorecard_test` (2), `effects_pin_test` (2) and `cue_timing_test` (1) pass `(cue-timing/reset-global-clock {})`. `modulation_test` assocs onto it. `get-global-timing-context` reads its four keys bare. Only setup lines changed; no assertion did |
| `28a8db0d` | `show-time/djlink-inputs` reads `[:config :djlink :latency-ms]` without the `0` default (below) |
| `fcb1459a` | Phase 1's leftovers. `calibration/rgb-curves-xf` reads its three channels bare. `rig/match-discovered`'s move reads `(:port d)` bare, and rig drops its `idn.stream` require. One new pin test: `calibration-test/rgb-curves-a-saved-nil-or-missing-channel-is-the-identity-test` |

**Item 2, the latency default: dropped.** On open, `[:config]` is `{:owner :show :merge-defaults? true}` (`state/persistent.clj`'s `replace-at-path`). Each map inside it is merged over its domain default, and `state/domains.clj` holds `:djlink {:enabled? false :latency-ms 0}`. So a file without `:djlink`, or with a `:djlink` that has no `:latency-ms`, opens with 0. A fresh state has 0 (`build-initial-state`). `events/handlers/djlink.clj` writes only a clamped int. `get-in`'s not-found never fired, except in one case: a hand-edited file whose `:djlink` isn't a map. That case now gives nil, and `timeline/playback.clj:201`'s `(or latency-ms 0.0)` (lane timeline's) still reads it as 0. The test sites build state from the domain.

**Item 3.** No `or` around `default-resync-rate` is left (`grep` finds none in `animation/` or `routing/`).
- `rgb-curves`: the registry's `:default` is `curves/identity-points`, and `merge-with-defaults` fills a missing key. A saved explicit nil passes through. `curves/identity-curve?` and `generate-curve-lut` already read nil as the identity, so the `or` changed no frame (the new test pins both cases).
- `match-discovered`: every IDN device it gets comes from `output.discovery/scan`. That goes through `idn-devices`, which fills `:port` from `(or (:port device) stream/IDN_PORT)`, the one reader where the value enters from the device. Other drivers' devices take `match-driver-output`.
- `curves/sample-curve-for-display`'s `identity-points` for no points is its return value, not a default. It stays.

**Tests** (focused): frame-service, effects-pin, modulation, cue-timing, show-clock, open-sweep, contact-sheet, starter, legacy-shows, show-time, transport-walk, playback, calibration, rig, projector-handlers, effects-coverage, discovery. Scorecard: 0 failures, `scorecard-baseline` unchanged (not a speed claim). Kondo on `src test`: 0 warnings. Reflection: passed.

**Sheets**: `r2-before` (1090ed7b), `r2-1-after` (item 1), `r2-3-after` (items 2 and 3). All seven EDN files are identical to `r2-before`.

**Seen, not mine** (for lane events, or a later pass):
- `events/handlers/projector.clj:80` `(or port stream/IDN_PORT)`.
- Nothing checks a saved `:latency-ms` that is NaN, text or out of range when a file opens. `playback`'s `(double …)` would throw on text. `open-sweep-test`'s fixture has no `[:config :djlink]`.
