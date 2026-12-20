# P2 as built: point kernels and frame-ops, fused, on vectors

**Branch:** `packed-frame/kernels` (from `packed-frame/plan` at `a90b103b`). One lane: the P2 contract, P2-colour, P2-shape and (after the owner's Q2 (b)) P2-calibration.

## Commits

| Commit | What |
|---|---|
| `af8a7e2d` | The pin, on the unchanged code: `laser-show.animation.effects-bits-test` (`effects-bit-for-bit-test`, `calibration-chains-bit-for-bit-test`) and `test/laser_show/animation/effects_bits.edn`, written by `record-golden!` |
| `3f3af2d6` | `:point-kernel` (with `:touches`) and `:frame-op` replace `:apply-transducer`; `PointKernel`; `make-effect-stage`; the fused runner, the one-by-one fallback, `clamp-xy-kernel`/`clamp-rgb-kernel`, `run-kernel`; every effect in color, intensity, shape, points, zone, calibration and `warp/point-kernel` ported; tests ported; `test_support/points.clj` `run-factory`/`run-effect`. Golden unchanged, bit for bit |
| `a36a35d1` | Identity shortcuts (E6), item, cue and calibration chains alike (Q2 (b)); the golden lines that move, listed in the message |
| `bfeacf28` | verify-safety-stage SKILL.md names `make-effect-stage`, and says calibration may hand on the composed frame itself |
| `3c5c0dce` | verify-safety-stage `Sync:` `0178d0de` → `a36a35d1` |
| `fb34d57d` | deslop |

Every commit that changes `src/` carries `Safety-reviewed:`.

## Tests and results

- Red first: `no-op-stages-return-their-input-test` failed 4 times (rotation and translate, each clamp-after) before `a36a35d1`, green after. The contract tests (`register-effect-takes-one-of-kernel-or-op-test`, `fused-run-makes-one-point-a-point-test` (E2, E5), `rgb-run-never-reads-xy-test` (E3), `a-throw-reruns-one-by-one-from-the-input-test` (E4)) came with the new API in `3f3af2d6`. They couldn't run red first: the old API had no kernels.
- Focused, last run on `fb34d57d`: effects-bits, effects-pin, effects, effects/{points,shape,intensity,calibration}, effects-coverage, registry-property, warp, multi-engine, calibration-dark, frame-service, registries-handlers, subs, rig-shows, comments, or-defaults, docs. 318 tests, 0 failures.
- kondo `src test scripts` at warning: 0. `clj -M:mac-arm:reflection`: passes at the baseline.
- `clj -M:tlc .agents/skills/verify-safety-stage`: exit 0, every row as recorded, before and after the SKILL.md edit. Outcome **in sync**: no step of the model changed, so I made no break check. `replay.clj` prints what the SKILL says for FS1 to FS5.
- Contact sheets: `debug-output/p2-sheets/sheets.clj` (the main checkout's tick-cost script, phase from `sheet.phase`). The starter and item-zones shows, every cue, 17 beats, made before `3f3af2d6` (`before/`) and on `a36a35d1` (`after/`). All 28 PNG and EDN files are byte-identical.

## The golden lines that moved (a36a35d1)

- `[:effect :rotation nil]`, `[:effect :translate nil]`, `[:chain :no-op-items]`, `[:chain-staged :no-op-items]`, `[:chain :deferred-rotation]`, `[:chain-staged :deferred-rotation]`, and in effects_pin.edn `[:rotation nil]` and `[:translate nil]`. Every bit that differs is either -0.0 kept (it became +0.0) or an infinite coordinate's partner kept (it became NaN). On the odd-point frame, rotation at 0 no longer reads x, so it no longer throws on `:x`.
- `[:laser-frame :rotation-0]`: **a finding.** The plan named this reader as the one not proven. The fit guard thins an over-budget frame holding `[Inf 0.2]` differently from one holding `[Inf NaN]`. The fit record is identical, but different points survive: 3582 finite points of 3602 against 3586. The difference starts at point 9. The sanitizer still drops the non-finite points. Calibration lines are unchanged.

## Deviations from the plan

- Frame-ops build vectors (`into`, `reveal`, `fit-guard/thin`), not `frame/builder`: P1's `laser-show.animation.frame` isn't on this branch.
- set-hue keeps its unused `_h` read (02 F7 not done). Dropping it changed four golden groups: it is what throws on an infinite colour, which `infinite-colours-fail-as-they-did-test` pins.
- An `:rgb` run reads x and y leniently. A coordinate that isn't a number becomes a NaN with a private payload, and `effects/at` throws a ClassCastException on it only when a parameter reads the point (`number-read`). So a colour stage on `[:x nil …]` still fails exactly when it did. `at`'s pt arity is gone, along with `map-points` and their tests, and `decimate-passes-reduced-on-test` (a frame-op has no early stop).
- Differences outside the golden: a written channel whose bits didn't change keeps the input's object, and an unchanged point stays as it came. So a Long, or a point with 6 elements, passes through where an always-writing effect used to box a 5-vector of Doubles. Blackout now reads r g b strictly, so a point whose colour isn't a number is skipped where it used to become `0.0`. Both are dark or dropped either way.
- A kernel from a frame-op whose def has no `:touches` runs as `:all`.
- Under Q2 (b), `multi_engine.clj`'s `run-chain` needed no change: there is no `:shortcuts?` option at all.

## Left for the integrator

- The scorecard (`:chain-4fx`, `:calibration`, `:projector-frame`) and the NEW metrics `:chain-3fx-identity` and `:calibration-default`, which aren't added. The quiet-machine timing probe, the stress stage probe, and the safety gate's reviewer lenses. None of these ran here, so every speed claim is *unverified*.
