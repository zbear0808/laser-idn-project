# The output API reads a frame's points in one call

**Status:** In progress (api-read-points/p1)   **Last verified against:** 6599fdc0
**Depends on:** none   **Supersedes:** none   **Related findings:** none

## Start here
Tier 2 (it changes `laser-show.output.api`, an outside API). One phase, one branch. Next is the gate, then the land.

## 1. Current behaviour
- `laser-show.output.api` (src/laser_show/output/api.clj:18-53) reads a frame one value per call: `point-count`, `x` `y` `r` `g` `b` (each `frame/slot`'s bounds check, src/laser_show/animation/frame.clj:106) and `blanked-at?` (frame.clj:170, three more checked reads).
- A driver that wants every point (the Pangolin add-on's `host-frames/read-frame`) makes up to eight checked calls per point. Measured on the add-on at host 51610bea, M1 Mac mini, quiet, JDK 25, ZGC, thread CPU, median of 15 × 2,000 calls after 20,000 warm-up: 22.1-22.7 µs per 500-point frame through the accessors, 9.0 µs when the same loop reads one copied array (`frame/array` from a scratch probe, not the API).

## 2. Root cause
The API has no bulk read: the only whole-frame reader is `encode-points!` (output/sample_format.clj), which writes the host's fixed record layouts, not a driver's own codes.

## 3. Reuse / extend
| Existing thing | How it's reused |
|---|---|
| `frame/array` (frame.clj:196) | the source of the copy, read only |
| `frame/n` (frame.clj:97) | the bounds |
| `t/blanked-rgb?` (animation/types.clj:41) | the dark rule `blanked-at?` already uses |

## 4. Changes per namespace
- `laser-show.output.api` (api.clj): **NEW** `read-points!` `[frame from to dst]` copies x y r g b of points [from, to) into the double array `dst` from index 0, five per point, and returns how many; an `IndexOutOfBoundsException` for a range outside the frame or a `dst` too short. **NEW** `blanked-rgb?` `[r g b]`: whether a point of these colours is dark, the rule `blanked-at?` applies.
- `docs/OUTPUT_DRIVERS.md` §1.1, C-1, §4.4: name both.

## 5. State placement
None: both are pure reads. The caller owns `dst`.

## 6. Events and effects
None.

## 7. Data examples and invariants
| frame | call | dst after | returns |
|---|---|---|---|
| `[[0 0.5 1 0 0] [0.1 -0.2 0 0 0]]` | `(read-points! f 0 2 (double-array 10))` | `[0.0 0.5 1.0 0.0 0.0 0.1 -0.2 0.0 0.0 0.0]` | 2 |
| same | `(read-points! f 1 2 (double-array 5))` | `[0.1 -0.2 0.0 0.0 0.0]` | 1 |
| `[]` | `(read-points! [] 0 0 (double-array 0))` | | 0 |
| same | `(read-points! f 1 3 …)`, `(read-points! f 0 2 (double-array 9))` | | throws IndexOutOfBoundsException |

- For every frame and i: `dst[5k..5k+4]` = `x y r g b` of point from+k, and `(blanked-rgb? r g b)` = `(blanked-at? frame i)`, a NaN colour dark.
- Nothing of the frame is written.

## 8. Tests
- `laser-show.output.api-test/read-points-test`: the table above, and agreement with the accessors over a frame with dark, lit and NaN-coloured points.

## 9. Out of scope / alternatives considered
- Exposing `frame/array` itself: a driver could then write the host's frame, and the frame's layout would become API. A copy keeps the frame opaque.
- A per-point callback: one megamorphic call per point, no cheaper than the accessors.
- Refactor in place: two new functions, nothing replaced.
