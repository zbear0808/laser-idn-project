# Warp: a 4 × 4 grid of handles replaces Bend

**Status:** In progress (2026-12-23)   **Last verified against:** dc7a1a80
**Depends on:** none   **Supersedes:** none

## Start here
Owner's answers: a grid of handles to drag (Q1 A), fixed at 4 × 4 (Q2 A), Bend deleted. Next is both lanes, from the base commit that registers `:warp`.

## Now
- Bend (`animation/effects/shape.clj:204-235`) moves x by a cubic and y by a parabola of x: arches only. It adds no points, so a Square's sides stay nearly straight.
- Grid Warp (`animation/effects/calibration.clj:151-167`) has one `:mesh` param, which nothing can animate. It stays as it is.

## Contract
- Effect `:warp`, "Warp", `:shape`, renderer `:warp-2d`. Handle (i, j) is column i from the left, row j from the bottom, 0..3. Its params are `:x-i-j` and `:y-i-j` (`:x-0-3` is the top left's X): where it sits, a `:float` in ±2, resting at −1, −1/3, 1/3, 1.
- `laser-show.animation.warp` (NEW fns): `handle-size` 4, `handle-key [axis i j]`, `handle-keys`, `handle-identity {key number}`, `handle-array [values]` → double[32], `handles! [h io]`, `handles-xy [h x y]` → [x y].
- The surface is the cubic in x and y through all 16 handles. A point outside ±1 moves as the nearest edge point does.
- A param missing or not finite is at rest. All at rest is the rest path: the frame itself.
- Lit lines get a point every `warp/max-step`, as Grid Warp's do. A blanked point never gets one before it.
- Bend at a, s is Warp with `:x-i-j` = x + (s/2)·x·(1 − x²), `:y-i-j` = y + a·(1 − x²), at the rest x, y. Both are linear in a and s, so linear keyframes convert exactly.
- A drag sends `:chain/update-spatial-params` with `:param-map {[i j] {:x :x-i-j :y :y-i-j}}` (`events/handlers/chain/params.clj:70`). Reset sends `:chain/reset-params` with `handle-identity`.

## Lanes
| Lane | Branch | Owns | Focused tests | Merges |
|---|---|---|---|---|
| base, effect | `warp-effect/integration` | `animation/`, `resources/`, `dev/`, README, their tests | warp, shape, registry, coverage, pin, bits, examples | — |
| editor | `warp-effect/editor` | `views/`, `docs/VISUAL_EDITORS.md`, their tests, a TestFX test | the visual editors', `effect-param-ui-test`, the new UI test | first; then the effect lane deletes Bend, which `bend_canvas.clj` reads |

## As built
