# P4 contract lane: as built

Branch `packed-frame/frame`, from `origin/master` 2c67805b. The producer, join, engine and test-port lanes branch from this branch's last commit.

## Commits

| Commit | What |
|---|---|
| `8614271d` | The golden `test/laser_show/animation/frame_packed_golden.edn`, recorded on the unchanged vector code by `laser-show.animation.frame-test/record-packed-golden!`, checked by `packed-producers-draw-as-before-test` |
| `40baaffa` | `Frame` deftype and the contract in `animation/frame.clj`; `frame/builder` builds a Frame |
| `0a2b84e3` | The effect runner's Frame path; the frame-ops written over vectors wrapped in `effects/on-vectors` (`Safety-reviewed:`) |
| `ef036d5b` | verify-safety-stage sync |
| `7164fc2d` | callgraph keeps `Builder.addPoints` (reached by interop) |
| `c510a9da` | The Frame runner makes no copy until a point changes (`Safety-reviewed:`) |
| `acdd84d6` | verify-safety-stage sync |
| `1e2b94ed` | deslop: docstring lengths, helper names unique to this lane (`Safety-reviewed:`, text only) |
| `8a6eaaea` | verify-safety-stage sync at `1e2b94ed` |

## The API the other lanes use

`laser-show.animation.frame` (`src/laser_show/animation/frame.clj`):

- `(deftype Frame [^doubles a ^long n meta])`: point i's x y r g b are at `a[5i … 5i+4]`. **`a` may be longer than `5n`** (`frame/take` shares it), so read only `a[0 … 5n-1]`. Never write `a` once the Frame exists. A loop over the array reads `(.-a ^Frame f)` and `(.-n ^Frame f)`, with `laser_show.animation.frame.Frame` imported.
  - `Counted` (so `count` works), `IMeta` and `IObj` (`with-meta` and `vary-meta` give a new Frame on the same array, so `stamp` in `multi_engine.clj` works), `IHashEq`.
  - **E10, decided:** `=` and `hash` go by bits. A Frame is `=` to another Frame with the same `n` whose first `5n` doubles are `Double/equals`, which is `doubleToLongBits`: NaN `=` NaN, and `-0.0` not `=` to `0.0`. Metadata doesn't count. `hash` is the same as `hashCode`, and both come from those bits and `n`. Why: it agrees with the bit goldens, it's reflexive (a Frame holding NaN is `=` to itself and works in sets and maps), and it's `Arrays.equals`'s rule.
  - It is **not** `=` to any vector, `seq`, `nth`, `first` and `empty?` throw, and `vector?`, `sequential?` and `coll?` are false (Q1 (b)). `pr` prints `#frame [[x y r g b] …]`, for display only.
- `frame/frame?` `[x]`.
- `frame/builder` `[n]` gives a `^Builder` for about n points; it grows past n. Its methods:
  - `.add b x y r g b` stores the five doubles as given: the caller clamps.
  - `.addPoints b f from to` copies points `from` to `to` (exclusive) of `f`. From a Frame it is one `arraycopy`, and it throws IndexOutOfBounds out of range. From a vector it reads each point through `x … b`, which throws on a non-number.
  - `.build b` returns the Frame, or `[]` when nothing was added. Call it once: after `build` the builder is spent, and a second `build` gives `[]`.
- `frame/of-doubles` `[^doubles a ^long n]` gives a Frame that owns `a` (never write `a` after), or `[]` for n = 0. Use it where a lane fills an array itself, as `fit-region` and `concatenate-frames` will.
- `frame/take` `[f ^long k]` gives the first k points. It returns `f` itself when `f` has no more than k, and `[]` when k ≤ 0. A Frame's result shares `f`'s array with `n` = k and no meta; a vector's is a `subvec`. This is for `limit-points` and `cut-frame`.
- `frame/from-vectors` `[points]` makes a Frame from `[x y r g b]` points of numbers (it throws where a channel isn't one), `[]` for none, and returns a Frame given to it as it is. Tests use it, and so does `on-vectors`.
- `frame/->vectors` and `frame/point` give fresh `[x y r g b]` vectors from a Frame. They are for tests, the REPL and the golden.
- Accessors with a Frame path that reads the array (`IndexOutOfBounds` for i outside `0 … n-1`, even when the array is longer): `n`, `x`, `y`, `r`, `g`, `b`, `channel`, `blanked-at?`, `drawn-at?` and `read-point!` (one `arraycopy` of 5). `indexed-at` on a Frame makes a new vector, so it is slow: the stream writers should read the array in P5. The vector paths are as P1 left them.

`laser-show.animation.effects`:

- `apply-effect-chain` with a Frame in gives a Frame, or `[]` (unknown effect), or the input Frame itself when no double's raw bits moved. It never writes its input. A throw reruns the chain one stage at a time from the input.
- Each run of kernels reads each point into a five-double scratch until one point comes out with other bits. Then it copies the array once (`System/arraycopy`), writes that point into the copy, and sweeps each kernel over the rest of the copy, kernel by kernel, with base 5i. A run that changes nothing (the default calibration chain) makes no array.
- `PointKernel run [a base idx]` is unchanged.
- Frame-ops get the Frame. `effects/on-vectors` `[op]` wraps a frame-op written over vectors: it reads the Frame as `->vectors`, makes a Frame of what `op` returns, and returns the Frame itself when `op` returns its input. Wrapped now: smart scale and `reveal` and `clip` (`effects/shape.clj`), `decimate` (`effects/points.clj`, through `fit-guard/thin`), and lens, scanner-geometry and grid-warp (`effects/calibration.clj`'s `warped`). When the joins lane gives `fit-guard/thin` a Frame path, `decimate` can drop its wrapper. Porting the others to read the array natively is open; they are off the stress path.
- `run-kernel` `[frame kernel touches]` takes a Frame too.

## Tests and results

- `frame-test`, NEW: `builder-adds-points-of-a-frame-test`, `frame-equals-and-hashes-by-its-bits-test` (seeded through `FRAME_FUZZ_SEEDS`, E10), `a-frame-is-no-collection-of-points-test`, `frame-accessors-read-the-array-test`, `take-keeps-the-first-points-test`, `of-doubles-and-from-vectors-test`, and `packed-producers-draw-as-before-test`. `builder-builds-what-the-makers-made-test` now checks a Frame.
- The golden has 822 cases. Each is `[points (hash of the doubleToLongBits of each channel)]`, read through `frame/->vectors`, so a Frame and a vector compare the same way. It holds:
  - every preset × effects-pin's 4 params × per-parameter variants (each choice, each bool, numbers at 0.37 of their range) × 2 times;
  - text's pin variants, and `:ilda` with each fixture file through the store;
  - every `[preset-id params]` in the rig-show fixtures;
  - each `test-resources/ilda-files` file's frames decoded (`EARTH.ILD` isn't one the app reads, so it's left out);
  - each `test-resources/svg` file (a refusal as its reason) and 16 `strokes/draw` cases;
  - the stress cue at 8 lasers × 500 points at ticks 0, 1 and 30: each laser's composed frame (`:tick`), `projector-frame` (`:frames`), `sanitize-frame` (`:sanitize`) and IDN packet bytes (`:packet`).

  It is recorded on aarch64 and skipped on any other arch, as `effects_bits.edn` is.
- `effects-bits-test`, NEW: `effects-bit-for-bit-on-frames-test` runs 5,978 cases on a Frame (every case whose input a Frame can hold) against the vector run's digest. It also fails if the input Frame was written or the output is neither a Frame nor `[]`. `calibration-chains-bit-for-bit-on-frames-test` covers 14 `projector-frame` cases with no zone. A probe that broke one double in the Frame path made 4,567 cases differ.
- `effects-kernel-test`, NEW: `a-frame-runs-in-one-copy-and-comes-out-a-frame-test`, `a-frame-sweeps-each-kernel-over-every-point-test`, `a-throw-on-a-frame-reruns-one-by-one-from-the-input-test`, `frame-ops-take-a-frame-and-give-one-test` and `on-vectors-hands-a-frame-back-when-op-does-test`.
- `offline-render-test`: its dark frame is now a Frame, so the test reads it through `->vectors`.
- Green, focused (293 tests): `frame-test`, `effects-bits-test`, `effects-kernel-test`, `effects-test`, `effects-pin-test`, `effects-coverage-test`, `effects-static-test`, `effects.*-test`, `calibration-dark-test`, `multi-engine-test`, `warp-test`, `frame-service-test`, `chain-cache-walk-test` (default seed), `sent-frames-golden-test`, `rig-shows-test`, `offline-render-test`, `comments-test`, `or-defaults-test` and `docs-test`.
- kondo on src test scripts: 0 warnings. The reflection check passed. `callgraph-test/run` is green.
- TLC `verify-safety-stage`: every result as recorded (330,205 states). Sync moved in its own commits, last to `1e2b94ed`.

## Scorecard and probes

- Allocation scorecard (`clj -M:mac-arm:test scorecard`, escape analysis off): every metric within ±3 % of its baseline. Its inputs are still vectors, so no gain is claimed there.
- REPL probe, Frame against vector input (1,000-point circle, aarch64, escape analysis on, this lane's REPL):

  | Chain | Vector | Frame |
  |---|---|---|
  | `:chain-4fx` | 146 KB a call | 45 KB |
  | rotation 30° | 111 KB | 42 KB |
  | the default calibration | 3.6 KB | 3.6 KB (no copy) |
  | the 3-effect identity chain | 2.3 KB | 2.3 KB |

  Before `c510a9da` the Frame path copied first, and the default calibration cost 43.5 KB. No timing was run.

## Deviations

- Q1 (b): no view, no `view-reads` counter, no `stress-tick-reads-no-view-test`. Reading a Frame as a collection throws instead.
- The runner is a hybrid of point-major and kernel-major: scratch point by point until the first change, then kernel-major sweeps over the copy. That keeps an unchanged run (calibration at rest) from allocating. The bits tests show that both orders draw the same doubles on every case.
- The frame-ops in `effects/*.clj` are wrapped (`on-vectors`), not ported to the array.
- `offline_render`'s `dark-frame` became a Frame through the builder.

## What's left (for the other lanes and the integrator)

- Producers, joins and the engine aren't flipped. The engine side must read Frames before producers emit them (the test-port and engine lanes).
- `test_support/rig_shows.clj` `digest` maps over a frame's points, so it must read through `frame/->vectors` once producers emit Frames.
- The gate for a safety-stage change: reviewers through each lens, the integrator's timing probe, and the scorecard on Frame inputs once producers flip.
