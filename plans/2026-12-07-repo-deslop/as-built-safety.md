# Repo deslop, phase 3: the safety lane, as built

Branch `repo-deslop/safety`, forked from `repo-deslop/integration` at `fdf46b50`. The owner said yes to D8 on 2026-12-07.

## Commit

`1d96e47c` refactor(safety): deslop the safety stage's reads, with the trailer `Safety-reviewed: deslop; same reads, one unreachable fallback removed`.

| Site (at HEAD) | Before | After |
|---|---|---|
| `animation/safety.clj` `inside?` (`:118`), `intervals` (`:200`) | each one `(or limit (:limit default-safety))` | `zone-doubles` takes the zone and reads a missing limit once. `apply-safety` passes it the normalized zone |
| `safety.clj` `identity?` (`:80`) | `(= [-1.0 -1.0 1.0 1.0] limit)` | `(= (:limit default-safety) limit)` |
| `events/safety_guard.clj` `coordinate-value?` (`:163`) | `number?`, then `Double/isFinite` | `cue-timing/finite`, still `false` (not nil) for a non-number |
| `backend/multi_engine.clj` `engine-inputs` (`:68`) | `(get-in … :calibration-brightness] 0.1)` | the default is `(:calibration-brightness domains/projector-ui-initial)` |
| `engine-inputs` (`:71`) | `number?`, then `Double/isFinite`, then the clamp | `(some-> (cue-timing/finite b) test-pattern/clamp-brightness)`. `clamp-brightness` calls `double` first, so every input gives the same result |
| `test-pattern-frame` (`:145`) | `(:brightness inputs 0.1)` | `(:brightness inputs)`. Inputs without a brightness now fail dark (NPE in `content-layer`, caught by `guard-safety`) instead of lighting at 0.1 |

The `inside?` and `intervals` change doesn't normalize the zone: `safety-as-before-test` compares them on zones as stored (unordered corners, longs). Normalizing would answer differently, so the change uses one helper instead.

`idn/frame_rules.clj`, `test_pattern/clamp-brightness` and `finite-number?` were not changed.

## Safety tests covering the lines (green before and after)

`laser-show.animation.safety-test`, `laser-show.animation.safety-as-before-test` (default seed, 20,000 cases), `laser-show.animation.test-pattern-test`, `laser-show.backend.multi-engine-test`, `laser-show.events.projector-handlers-test` (the safety-guard events). Before: 163 tests, 0 failures. After, with the new tests: 167 tests, 0 failures. No existing test's expected value, tolerance or seed count was changed. `laser-show.comments-test` is green.

## New tests (one per read changed: NaN, ±Inf, text, nil)

- `safety-test/a-zones-limit-reads-the-same-for-bad-values-test`: `inside?`, `intervals` and `identity?` for no limit, a nil limit, NaN, ±Inf, a text corner and a nil corner.
- `events/safety_guard_test.clj` (NEW) `a-coordinate-reads-the-same-for-bad-values-test`: `coordinate-value?`, `zone-with-coordinates` and `zone-edit-proposal` (`:projectors/set-safety-coordinate`). Values tested: NaN, ±Inf, text, nil, a keyword, numbers past ±1, and Long, Ratio and -0.0 inputs.
- `multi-engine-test/calibration-brightness-reads-the-same-for-bad-values-test`: `engine-inputs`' `:brightness` for NaN, ±Inf, text, nil and a keyword. Also checks that Long, Ratio and out-of-range inputs give a Double, and that a missing key gives the domain default.
- `multi-engine-test/a-test-pattern-without-a-brightness-is-dark-test`: fails at `fdf46b50` (the 0.1 lit the pattern) and passes after. It pins the fallback D8 removed.

All the other new tests passed on the old code before the change.

## Contact sheet

`debug-output/safety-lane/before.png` (the src at `fdf46b50`) and `after.png`, made by `debug-output/safety-lane/sheet.clj`. The fixture show "starter", cell [0 0], `[:render :calibrated :sent]`, with a zone on each of three lasers (one of them with a blocked quadrant). The two PNGs are byte-identical (`cmp`). Laser 3's sent row shows its circle cut by the blocked quadrant.

## Lint and reflection

`clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings. `clj -M:mac-arm:reflection`: passed, baseline unchanged.

## Left, and for the owner

- `apply-safety` (`safety.clj:335`) still compares the normalized limit with the literal `[-1.0 -1.0 1.0 1.0]`, as `identity?` did. The plan didn't list it, so I left it. It could compare against `(:limit default-safety)` in a later safety commit.
- `subs.clj:1098` `calibration-brightness` repeats the `0.1` default. It belongs to lane views: `(fx/sub-val context get-in [:projector-ui :calibration-brightness] 0.1)` could drop its `0.1`, because the domain fills the key.
- `safety_editor_test.clj` waits for round 2, after lane tests adds `ui/fire-mouse-at!`.
