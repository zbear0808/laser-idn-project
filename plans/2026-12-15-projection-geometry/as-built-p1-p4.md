# As built: projection geometry P1–P4

Branch `projection-geometry/p1-p4`, from `beyond-gaps/plans` (`03659721`). Plan: [`00-plan.md`](00-plan.md), contract: [`01-contract.md`](01-contract.md). Every ★ taken (Q1–Q5). P5–P6 not built: they wait for target-steps P1 on master and the owner's yes on Q6 and Q7.

## Commits

| Phase | Commit | Subject |
|---|---|---|
| P1 | `d7f33e76` | feat(effects): Lens, a fitted radial calibration effect, with subdivide along lit lines |
| P2 | `192d6626` | feat(effects): Corner Pin maps a convex quad by its homography |
| P3 | `de56c3f5` | feat(effects): Scanner Geometry, pincushion, bow, linearity and shear per axis |
| — | `639dbcfc` | plan(projection-geometry): P1-P3 built, P4 next |
| P4 | `bfd8208a` | feat(effects): Grid Warp, a calibration mesh of 2..9 × 2..9 nodes |
| P4 | `bf621411` | feat(chain): Grid Warp's mesh events, move a node and set the size |
| P4 | `4ad8419a` | feat(projectors): Grid Warp's editor on the spatial canvas |
| — | `a15abada` | refactor: deslop projection-geometry/p1-p4 |
| Fix | `fc1a09c7` | perf(warp): the warps move a double[2] per point; Grid Warp's plan cached per mesh |
| Fix | `7fd5a717` | fix(effects): Corner Pin holds a loaded corner and keeps one map a frame |

## What's where

- `laser-show.animation.warp` (NEW, `src/laser_show/animation/warp.clj`): `lens-xy`, `terms-xy`, `max-step` and `subdivide`, `convex?`, `quad-map` and `quad-xy`, `mesh-min-size`, `mesh-max-size`, `identity-mesh`, `default-mesh`, `read-mesh`, `identity-mesh?`, `mesh-xy`, `resample-mesh`.
- `animation/effects/calibration.clj`: `:lens` (one float, ±0.15), `:scanner-geometry` (eight floats, ±0.3 each), `:grid-warp` (one `:mesh`, `:modulatable? false`, renderer `:grid-warp-2d`). Each is at rest (Bend's rest path) when it moves nothing, else `subdivide` at 0.1 then its warp; each holds a loaded value to its range, and reads NaN as rest.
- `animation/effects/shape.clj`: `corner-pin-xf` holds each constant corner to -2..2 (`finite-in`, the identity's value for NaN), passes points through at `corner-pin-identity`, and solves the homography once a frame for a convex quad. With a per-point corner, the frame's first point decides the map and each point solves its own quad in plain doubles.
- `warp/point-xf` runs a primitive `move!` (`lens!`, `terms!`, `mesh!`, `apply-homography!`, `apply-bilinear!`) on one `double[2]`; `warp/mesh-plan` caches Grid Warp's plan for the last 16 mesh values.
- `events/handlers/chain/params.clj`, `chain/core.clj`: `:chain/update-mesh-node`, `:chain/set-mesh-size`.
- `views/components/visual_editors/custom_param_renderers.clj`: `grid-warp-visual-editor` (`#grid-warp-editor`, `#grid-warp-cols`, `#grid-warp-rows`, `#grid-warp-reset`); `views/tabs/projectors.clj` shows it.
- README's calibration list: Lens, Scanner Geometry, Grid Warp.

## Tests

Red first, each recorded in its commit body. Green at `a15abada`:

- REPL (`clojure.test/run-tests`): `warp-test` (12), `effects.shape-test`, `effects.calibration-test`, `effects-pin-test`, `effects-coverage-test`, `registry-property-test`, `chain-params-handlers-test`, `open-sweep-test`, `effects-test`, `multi-engine-test` (the safety assertions, untouched): 164 tests, 2,646 assertions, 0 failures.
- `clj -M:mac-arm:test` with those namespaces plus `comments-test`, `or-defaults-test`, `docs-test`, `css.colour-literals-test`, `published-effects-test`, `custom-param-renderers-test`: green (comments-test after the deslop's docstring trim).
- `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.calibration-editor-test`: 5 tests, 26 assertions, 0 failures, `grid-warp-node-drags-test` among them.
- kondo `src test scripts` at `--fail-level warning`: 0 errors, 0 warnings. Reflection check: passed, at the baseline.
- Not run here (the integrator's): the full unit and UI suites, 200-seed sweeps, `^:timing` tests, the scorecard before and after P2 (plan § 9, Speed).

## Pins

- `effects_pin.edn`: P1, P3 and P4 add lines only (`:lens` 3, `:scanner-geometry` 10, `:grid-warp` 1). P2 changes the ten `:corner-pin` lines and no other. The plan said nine: the `[:corner-pin nil]` line moves too, because the rest path now passes points through as Scale's does (a `-0.0` stays `-0.0`, where the bilinear sum made it `0.0`).

## Contact sheets

Made with `debug-output/pg_sheet.clj` (gitignored, so gone with the worktree): the test pattern's content layer at 0.5, a Square and a Circle, each through the chain named on its row.

- P1: before `debug-output/p1-lens-before.png` (no Lens existed: the frames as drawn), after `debug-output/p1-lens-after.png`: ±0.15 bows the grid's edges in (pincushion pre-warp) and out (barrel), the corners kept for +, the edge midpoints for −; the sparse Square bends because of the added points.
- P2: before `debug-output/p2-corner-pin-before.png`, after `debug-output/p2-corner-pin-after.png`: the keystone row's grid lines are straight after, curved before; the parallelogram row is unchanged; the circle becomes the ellipse a tilted wall would show.
- P3: before as P1's, after `debug-output/p3-scanner-geometry-after.png`: pincushion-y, bow-x, linearity-x and shear-y each as § 7.3 says.
- P4: before as P1's, after `debug-output/p4-grid-warp-after.png`: the centre node moved, a 4 × 3 wall mesh, and a bad mesh drawn as the identity.

## Deviations

- **`:chain/update-mesh-node` reads the node from `:point-id`,** not `:node`: the spatial canvas sends `:point-id` with each drag, and the node ids are `[i j]`.
- **`:chain/set-mesh-size` takes `{:axis :cols|:rows}` and the spinner's `:fx/event`,** not `{:cols :rows}`: each spinner sends only its own axis, so neither carries the other's value from an old render.
- **`registry-property-test` gets a new table, `adds-lit-points`,** not entries in `point-count-exemptions`: that table checks the output is a subsequence of the input, which a warp's output never is. An effect in `adds-lit-points` must keep or add points and keep the dark-point count. A chain holding one is checked as a thinned chain is.
- **`open-sweep-test`'s Grid Warp** is a moved mesh, which the sweep then makes bad number by number. The sweep ticks the show clock only, and no engine runs the calibration chain there, so it shows that a bad mesh opens and saves. That it draws is `grid-warp-identity-passes-points-through-test` and `read-mesh-refuses-bad-shapes-test`.
- **LE2 isn't in `plans/2026-11-25-manual-checks.md`:** scanner-tuning owns that file, so it's a request to that lane in the reply.
- `test-support.points/numbers-within?` (NEW) is shared by the three animation test namespaces.

## Fix round (scorecard and output-path review)

The integrator's scorecard failed on P2's Corner Pin, and the output-path review (`beyond-gaps-integration/plans/2026-12-15-beyond-gaps/review-output-path.md`) found three things. All are fixed in `fc1a09c7` and `7fd5a717`.

- **Scorecard** (`clj -M:mac-arm:test -n laser-show.perf.scorecard-test`, macOS arm64): before is `39b988e2`, after is `7fd5a717`.

  | Metric | Before | After | Baseline |
  |---|---|---|---|
  | `calibration` | 172,514 | 10,826 | 138,834, lowered to 10,826 |
  | `projector-frame-pin` | 264,898 | 148,922 | 147,642 (+0.9 %) |

  At its identity, Corner Pin now passes points through: `clamp-point-xy` boxed four doubles with the variadic `<=`, and the old bilinear made a new point. A moved pin allocates only the new point per point. `tick-ilda` reads +6.5 % both before and after this round, so it isn't this lane's.
- **One map a frame:** with a per-point corner, the first point's quad decides between the homography and the blend for the whole frame. The old frames tore where their quads crossed convexity. `effects_pin.edn`: nine `:corner-pin` lines re-recorded. At the REPL, the 354 cases that moved (out of 687) are exactly the ones whose frame mixed the maps at `39b988e2`. Test: `corner-pin-never-mixes-the-maps-in-a-frame-test`.
- **Loaded corners:** a constant corner goes through `finite-in` -2..2, with the identity's value as the default. Test: `corner-pin-holds-a-loaded-corner-test`.
- **Grid Warp:** `mesh-plan` keeps the plan for each mesh value, so a frame neither re-reads the mesh nor compares it to a fresh identity mesh. Points move through a `double[2]`, with no vectors per point. Test: `mesh-plan-is-kept-per-mesh-test`.
- **Red first:** the new shape tests were run against the old `shape.clj` loaded over the new `warp.clj`: 7 and 4 assertions failed. The mesh-plan test failed to compile at `39b988e2`.
- **Green:**
  - `clj -M:mac-arm:test` on warp, shape, calibration, effects-pin, effects-coverage, registry-property, effects, multi-engine, open-sweep, chain-params-handlers, comments, or-defaults and docs: 187 tests, 2,919 assertions, 0 failures.
  - The scorecard: 0 failures.
  - kondo `src test scripts`: 0 errors and 0 warnings. The reflection check passed.
- **Contact sheets:**
  - Before: `debug-output/fix-round-before.png`. After: `debug-output/fix-round-after.png`.
  - The rows: keystone, Corner Pin with TR by x (forward and reversed), Lens, Scanner Geometry and Grid Warp.
  - The two per-point rows tear before and are continuous after. The other rows are unchanged.
- **Left test-only:** `lens-xy`, `convex?`, `quad-map`, `quad-xy` and `mesh-xy` are the tested maths' wrappers over the `!` fns. `clj -M:callgraph dead` lists them as test-only.

## Fix round 2 (non-finite points)

On the merged tree, the integrator's 200-seed `registry-property-test` sweep found Corner Pin drawing `[##NaN ##NaN …]` (seeds 43 and 186). This branch reproduced it at seeds 96 and 197. The cause: a per-point quad that folds (TL on BL) or a point past the homography's horizon. The divisor w is 0 or negative there, and 0/0 gives NaN.

- **The fix:** `warp/apply-homography!` now takes the corners. Where w is under `min-w` (1e-6) or the image isn't finite, it blends bilinearly for that point, as the plan does for a quad that isn't convex. Inside -1..1 a convex quad's w is always positive, so a constant corner pin draws the field as before.
- **Tests:**
  - `corner-pin-never-draws-a-non-finite-point-test` holds both shrunk inputs. It was red first: 3 failures.
  - `homography-without-a-finite-image-blends-test` covers a folded quad, a quad collapsed to one point, and a keystone on and past its horizon.
- **`effects_pin.edn`:** nine `:corner-pin` lines re-recorded. At the REPL, each of the 225 cases that moved has a point that falls back. The 64 constant or frame-wide cases among them are all in the two odd frames, whose points lie outside the field (1.7, -2.5).
- **Green:**
  - `EFFECT_FUZZ_SEEDS=200` on `registry-property-test`: 0 failures.
  - The focused namespaces and the scorecard. `calibration` and `projector-frame-pin` are unchanged at 10,826 and 148,922.
  - kondo and the reflection check.

## What's left

- P5 and P6 (zones), after target-steps P1 lands and the owner answers Q6 and Q7.
- LE2 in the manual checks (above).
- The integrator: the full suites on the merged tree.
