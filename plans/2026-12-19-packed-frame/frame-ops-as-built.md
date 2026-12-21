# Frame-ops lane: as built

Branch `packed-frame/frame-ops`, from `packed-frame/integration` at `40b09ac0` (P4, P5 and the test port merged). The lane removes the three scorecard baselines the test port raised, and the rest of `effects/on-vectors`.

## Commits

| Commit | What |
|---|---|
| `682651d5` | `frame/builder`: `add` and `addPoints` box nothing. Each ended in a `set!` of the primitive length, and the compiler boxed and dropped its value (`Numbers.num`, 24 B a call with escape analysis off). Four baselines lowered |
| `c8d85dbb` | `laser-show.animation.effects.frame-ops-test`, NEW, green on the code behind `on-vectors` before any port |
| `fa15c56d` | Reveal, Clip and Smart Scale read the Frame's array. reveal and clip baselines lowered (`Safety-reviewed:`) |
| `d3c0822b` | Lens, Scanner Geometry and Grid Warp read the Frame's array: `warp/subdivide-moving` (`Safety-reviewed:`) |
| `88fe4ed0` | `effects/on-vectors` and its test deleted: nothing calls it (`Safety-reviewed:`) |
| `e2593a70` | The safety stage: a blocked zone's clip and dark-jump hold build one array in one pass. projector-frame-blocked lowered (`Safety-reviewed:`) |
| `57dff256` | callgraph keeps `HoldSink`'s interop methods |
| `640fed97` | verify-safety-stage `Sync:` at `e2593a70`, in its own commit |

## What changed

- **Reveal** (`effects/shape.clj`): a Frame gets `reveal-packed`. It copies the array once, works out `lit` and the path lengths from the array, runs the same ranges and cuts as the vector path (`reveal-ranges!`, `reveal-range!` and `cut-segment!` are shared; `cut-at!` and `keep-at!` write a point either into the copy or into the vector path's object array), then darkens lit points that aren't shown. The overlap test now runs inline in `reveal-range!`, and only a partial cut calls out, so the boxed call is only made per cut, not per lit point.
- **Clip**: a Frame gets `clip-packed`, which reads the array and builds through `frame/builder` (n + `clip-room`, 8, before it grows). Its arithmetic is the vector transducer's: `add-clip-point!` is `along-segment`, `add-clip-end!` is `q` or `blank-lit q`.
- **Smart Scale**: `content-center` reads a Frame's array (`packed-center`), and its kernel runs on the Frame through `run-kernel`.
- **Lens, Scanner Geometry, Grid Warp** (`effects/calibration.clj`'s `warped`): a Frame goes to `warp/subdivide-moving`. That does subdivide's added points and `moved`'s move and bound in one pass, idx counting the points out. `warp/segments` (private) is the count both paths use.
- **The safety stage** (`animation/safety.clj`, blocked areas only): `clip-packed` now takes the Builder it emits into. For a zone with blocked areas, that Builder is a `HoldSink`, which runs the dark-jump hold as the clipped points arrive:
  - A dark stretch goes straight into the output.
  - Whether it's held is worked out move by move as its points come, with the sink's own scratch, so the clip's `w` is never written mid-cut.
  - A held stretch that follows a lit point gets its leading dwell by moving the stretch up `edge-dwell` points in the array.
  - The output is one array of n + 16 points, grown only past that, ending in `frame/of-doubles`.
  - With no lit point the output is the clip's points as they are, as before.

  The zone with no blocked area, the vector path, `edge-dwell` and every limit are unchanged. `hold-packed`, `held-packed?`, `hold-stretch-packed!`, `any-lit?`, `allowed-at?` and `add-dark-copies!` are gone.

## Tests

- `frame-ops-test`, NEW: 3 default seeds × 1,500 random frames. The frames carry NaN, ±Inf, -0.0, repeats, dark runs and long jumps. Each goes through Reveal, Clip, Smart Scale, Lens, Scanner Geometry or Grid Warp at random params, with `:clamp-after?` nil or false, once on a Frame and once on the same points as vectors. The two are compared bit for bit. The test also checks the input isn't written and the output is a Frame or `[]`. 60 seeds ran green by hand. Planted Frame-only bugs were caught: Clip's end colour flipped, Smart Scale's centre off by 1e-9, the warp step ×1.01, and Reveal's window off by 1e-6.
- The safety pins are unedited and green: `packed-clips-as-vectors-test` (20 seeds by hand, `SAFETY_FRAME_SEEDS=20`), `safety-as-before-test` and `safety-test`. A planted bug (a stretch never held after its first move) failed 2,491 + 63 cases.
- Green, focused (324 tests): `effects-bits-test` (both Frame variants), `effects-pin-test`, `effects-kernel-test`, `frame-ops-test`, `effects.shape-test`, `effects.calibration-test`, `warp-test`, `effects-test`, `frame-test`, the three safety tests, `multi-engine-test`, `sent-frames-golden-test`, `registry-property-test`, `frame-service-test`, `frame-rules-frame-test`, `comments-test`, `or-defaults-test` and `docs-test`.
- TLC `verify-safety-stage`: exit 0, every result as recorded (312,052 states). Sync moved to `e2593a70`.
- kondo on src test scripts: 0 warnings. The reflection check passed. `callgraph-test/run` is green.

## Scorecard (macOS arm64, JDK 25.0.5, escape analysis off)

| Metric | Before | After | Vector input (pre-P4) |
|---|---|---|---|
| reveal | 445,906 | 53,234 | 200,682 |
| clip | 335,498 | 44,250 | 90,522 |
| projector-frame-blocked | 137,170 | 52,610 (93,106 after the builder fix alone) | 38,994 |
| projector-frame-limit | 74,794 | 51,202 | 99,458 |
| ilda-decode | 98,506 | 62,026 | |
| text-scroll | 15,314 | 11,978 | |

Every other metric stayed within 0.2 % of its count before the lane.

## Timing probe (the safety stage)

REPL, escape analysis on, aarch64 with 8 cores, JDK 25.0.5, no other busy JVM. It times `apply-safety` on the 1,000-point circle, comparing the new code with the old code loaded from `40b09ac0` (on today's builder). Both give the same points. Each figure is the median of 7 rounds:

| Zone | Old | New |
|---|---|---|
| one blocked area | 103 / 69 µs (two runs) | 95 / 62 µs |
| three blocked areas | 138 µs | 114 µs |

## Deviations and notes

- frame.clj changed (the builder fix). It was outside the brief's list, but it was what cost the blocked zone most with escape analysis off. The four metrics it lowered are lowered in that commit.
- The safety gate's reviewer fan-out wasn't run here. It's left to the integrator, as the gate says.
- `HoldSink` and `HeldOut` are public, as deftype and definterface classes are, and `->HoldSink` is generated. callgraph keeps their four interop methods.
