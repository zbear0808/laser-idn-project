# Bend effect

**Status:** In progress (2026-12-15)   **Last verified against:** 6f7df0f4
**Depends on:** none   **Supersedes:** none   **Related findings:** none

Tier 1 brief. The owner asked (2026-12-15) for a Bend effect, as cheap per point as it can be, and to delete Lens Distortion.

**Repro.** The default show's Bend `[4 3]` (and Sheets 1 `[1 2]`, Classic Statics' Cave `[0 4]`) is BEYOND's "Bend surface warp" on one line, which `proj-beyond-fb` (`beyond58/formats/idn_geometry.py` `bend_line_assets`, `851124c`) could only approximate: 25 (Cave: 32) short Horizontal Lines in a group, each with a keyframed Corner Pin. 56 KB of EDN, 1,400 keyframed numbers, 298 points a frame with 73 blanked joins; no editor can show the bend, since no one effect holds it.

**Effect** (NEW, `animation/effects/shape.clj`, `:bend`, "Bend", `:shape`). With w = 1 − x² (input x, field units):
- y' = y + amount·w: the middle (x = 0) moves up by `:amount` (−2..2, default 0), x = ±1 stays put.
- x' = x + (squareness/2)·x·w: `:squareness` (−1..1, default 0) pushes points outward, for a flatter top and steeper sides; −1 pointier. Monotonic in x over the field for the whole range.
- No trig, no sqrt, no buffering: one pass, one point vector per point, as Translate. Both params constant 0 is the identity: points pass through untouched (clamped only if a deferred one is out of range), with no allocation.
- BEYOND's kind-8 key (x handles −1, −h1, h2, 1; y handles 0, a, a, 0) is amount = 0.75·a, squareness = (3·(h1+h2)/2 − 1)/2.

| point | params | out |
|---|---|---|
| [0 0] | amount 0.5 | [0 0.5] |
| [0.5 0.2] | amount 0.5 | [0.5 0.575] |
| [1 0] | amount 2 | [1 0] |
| [0.5 0] | squareness 1 | [0.6875 0] |
| [0.3 0.4] | defaults | the same point vector |

**Content.** The three cues become one line (Bend: length 1.98, 201 points; Cave: 2.0, 256) with one Bend: Bend's 7 keyframes (period 16 beats) of amount and squareness; Cave static amount 0.75, squareness 0.625. `resources/examples/SOURCES.md` says so.

**Lens Distortion** (`shape.clj:204-225`) is deleted, with its pin, coverage and clamp-test entries and README's list. Bend doesn't reproduce its radial barrel on 2D shapes; the owner chose to drop it.

**Tests.** `laser-show.animation.effects.shape-test/bend-*` (NEW, the table above), `effects-coverage-test`, `effects-pin-test` (Bend's entries recorded, the rest unchanged), `effects-test/intermediate-clamp-on-other-xy-transforms-test`, `persistent-test/default-show-round-trips-test`, `examples-test/examples-round-trip-test`; contact sheets of the three cues before and after.

## As built
