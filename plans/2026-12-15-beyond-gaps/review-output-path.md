# Review: output and calibration path (beyond-gaps/integration)

Diff: origin/master...HEAD. Scope: scanner-tuning P0-P1, projection-geometry P1-P4, golden re-record 84358f82.

## Findings

1. should-fix — src/laser_show/animation/effects/shape.clj:163-170 (Corner Pin, per-point path). Read.
   A per-point modulated corner builds a `zipmap`, runs `convex?` (which does a `mapv` plus vectors) and solves `quad-map` again for every point. That allocates several maps and vectors per point on the frame path. It also picks homography or bilinear separately for each point, so the map can jump between the two inside one frame when a corner wobbles across convexity.
   Fix: make the per-point branch use one map kind for the whole frame. Either always use bilinear there (the old behaviour), or decide convexity once from the frame's resolved constants. Solve the homography with plain doubles, without zipmap.

2. nit — shape.clj:158-161 / warp.clj:67-81. Read.
   A plain number saved in Corner Pin goes straight through `ConstantNumber`, bypassing the −2..2 range. This is the same declared-range bypass the plan names for Lens. A NaN corner makes the quad non-convex, so every point goes NaN and the sanitizer drops them: the frame goes dark. It is reported, but Lens and Scanner Geometry read NaN as at rest.
   Output stays inside −1..1 through the clamp (`update-point-xy`), so this isn't a safety issue.
   Fix: apply `cue-timing/finite-in` to each constant (−2..2, identity default), as calibration.clj does.

3. nit — calibration.clj:150-156 / warp.clj:162-197. Read.
   Every frame, Grid Warp's `read-mesh` re-validates up to 81 nodes and `identity-mesh?` builds a fresh identity mesh. `mesh-xy` allocates about 8 small vectors and 2 closures per point, and `warped` adds another. This is bounded and small.
   Fix: memoize on the mesh value, or pass a unit-square identity check.

4. nit — scanner_tuning.clj. Read.
   Pure and unwired: nothing in `src` requires it. P2 waits on ST-1 as planned. `settings` holds a value that is NaN, Inf or text to its default. `counts` survives NaN and Inf scan rates (via `Math/round` and the caps). The new points are copies or eases between existing points, so they stay in the input's range. No issues found.

## Checks

- Safety stage untouched. No diff in animation/safety.clj, idn/frame_rules.clj, events/safety_guard.clj, backend/*, or the test_pattern clamp. fit_guard.clj only makes `same-place`, `corner-cos` and `shares` public. Ran git diff --stat.
- Lens (±0.15, folds below −1/6) and Scanner Geometry (±0.3) each hold a loaded value to range with `finite-in`. That closes the declared-range bypass the plan names. Points are clamped unless the effect defers clamping, and `subdivide` skips non-finite points. Read.
- Grid Warp handlers check node coordinates are finite and hold them to −1..1; size is held to 2..9 and the mesh resampled. Read.
- Golden re-record 84358f82 changes 15 rows:
  - every `:calibrated` row: new hashes, point counts unchanged;
  - `text-AB` in the plain, `:limit` and one other section: 138→119 and 123→109.
  This matches the commit message. Ran sent-frames-golden-test: 241 assertions, 0 failures. Ran warp-test: green.

## Verdict

VERDICT: land. Nothing blocks; fix #1 soon.
