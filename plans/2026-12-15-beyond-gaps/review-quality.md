# Quality review: beyond-gaps/integration (origin/master...HEAD)

Reviewer: quality-review skill, whole diff. Read-only.

## Findings

1. **should-fix: position formula in four copies** (check 2). The new `position-fn` at `src/laser_show/animation/modulator_evaluators.clj:81-95` (spread's Across: x, y, radius, angle, points) repeats `compile-pos-x`/`compile-pos-y`/`compile-radial`/`compile-angle`/`compile-point-index` (`:259-317`), the keyframe `pos-fn` case (`:345-371`) and `kf/calculate-spatial-position` (`keyframes.clj:80-95`). The copies already disagree on radius: `position-fn` always divides by √2, while radial and keyframes divide by √2 only when `:normalize?` is set (otherwise 1.0). Point index is also written two ways: `max 1 (n-1)` vs `pc<=1 → 0`. The next change to a place formula has to find all four. Fix: `compile-*` and keyframe `pos-fn` call `position-fn` (give it a `normalize?` argument) and scale by min/max. Add an input → output table test. *Read*.

2. **should-fix: "read param k by its spec" in three copies** (check 2). These are `points.clj:21 in-range`, `shape.clj:234 reveal-in` and `generators.clj:290 abstract-number`. All three are `cue-timing/finite-in` over [min max default]. `generators/abstract-ranges` (`:270`) also keeps a second table of the Abstract ranges beside the preset's `:parameters` (`presets.clj:146`), so the two can drift. Fix: one `param-in` helper next to the effect/preset param specs, and build the preset's params from `abstract-ranges` (or the reverse) so only one table exists. *Read*.

3. **should-fix: `or` default on touched lines** (check 3). `views/components/modulator_param_control.clj:238-239` has `(or (:min param-spec) -10.0)` / `(or (:max param-spec) 10.0)`. The rule predates the lane, but the lane rewrote these lines. Fix: give a default once where param-spec is made, or make `:min`/`:max` required. *Read*.

4. **nit: hand-made finite check** (check 4). `warp.clj:38 finite-xy?` uses `Double/isFinite` on channels. This is per-point hot code on doubles, so it's arguably a Keep. `warp.clj:68 finite-number?` correctly wraps `cue-timing/finite`. `svg.clj:351 finite-bounds?` is a Java Shape check, which is fine. *Read*.

5. **nit: stale Smart Size reference in the plan.** `plans/2026-12-15-space-time-modulation/00-plan.md:86` cites "Smart Size's buffering transducer (`effects/shape.clj:57-89`)". Master folded Smart Size into Scale (Smart Scale), so the citation points at code that no longer exists. src, test and README have no Smart Size leftovers: "Smart Scale" inside Scale is correct. *Ran* (git grep).

## Checks with nothing to report

- Comments and docstrings: `laser-show.comments-test` 0 failures. *Ran*
- or-defaults in the pure dirs: `laser-show.or-defaults-test` 0 failures. *Ran*
- kondo on animation, events/handlers and test/animation: 0 errors, 0 warnings. *Ran*
- Point-in-range helpers: there's no second point-in-range helper. `modulation/within` and `safety/inside?` are distinct.
- Same-named test helpers across lanes: none redefined (kondo is clean). The new warp tests use a `pg-` prefix.
- README matches the registries:
  - Shape: Translate, Rotation, Scale, Bend, Corner Pin, Decimate, Reveal.
  - Calibration: RGB Curves, Axis Transform, Lens, Scanner Geometry, Grid Warp, plus Corner Pin and Decimate through `#{:shape :calibration}`.
  - Presets: all 11, Abstract and Text faces included.
  - Color, Intensity and Zone are unchanged.
  - *Read*.

## Files over 1,000 lines

The diff grew these test files, which were already over 1,000 lines (only one crosses the line):
- `modulation_test.clj` 955 → 1095: **newly crossed**. Split the spread tests into `modulation_spread_test.clj`. should-fix.
- `show_time_test.clj` 1790 → 1832
- `persistent_test.clj` 1123 → 1135
- `history_handlers_test.clj` +1

No src file crosses 1,000. The largest new one is `svg.clj` at 694.

## Copies grouped

- Place along the shape: `position-fn`, `compile-pos-*`/radial/angle/point-index, keyframe `pos-fn`, `kf/calculate-spatial-position` (radius normalisation disagrees).
- Param read via [min max default]: `points/in-range`, `shape/reveal-in`, `generators/abstract-number`; ranges duplicated in `abstract-ranges` and preset `:parameters`.

VERDICT: land (should-fixes are structural; #1's radius disagreement is between distinct features, not a live bug — confirm intent)
