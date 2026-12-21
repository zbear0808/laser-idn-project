# P6 docs lane: as built

Branch `packed-frame/docs`, from `origin/master` at `2929d1fc` (P1 to P5 landed). P6 as the owner widened it ("I approve everything"): the test pattern builds a Frame, the vector twins that only tests reached go, and the docs say a frame is a packed Frame.

## Commits

| Commit | What |
|---|---|
| `5d8ac2e3` | Pin, on the vector code: `test-pattern-pin-test` with `test_pattern_pin.edn`, 1,090 cases: the content and safety layers at every brightness the clamp gives (`min-brightness`, `max-brightness` and a float step either side), and `projector-frame`'s pattern in each mode (calibrating, Identify lit, dark and over, E-STOP, another laser calibrating), 18 calibration chains and 8 zones, brightness read from state through `engine-inputs`' clamp; bits, metadata and reports (`Safety-reviewed:`) |
| `57023f15` | `content-layer` and `safety-layer` add their points to a Builder: the same doubles in the same order; the clamp and limits untouched (`Safety-reviewed:`) |
| `3315312c` | Pins, on the vector code, for the fuzz tests whose reference was the vector body: `frame_ops_golden.edn`, `fit_guard_golden.edn`, `compose_golden.edn`, `effects_bits_frames.edn` (`effects_bits.edn`'s cases a Frame holds, run on a Frame) |
| `45bd4175` | The effect runner, the kernel and frame-op vector bodies go (`Safety-reviewed:`) |
| `963028dd` | Joins, `fit-region`, the fit guard and `point-budget/fill`: Frame bodies only |
| `662b0b19` | `apply-safety`: Frame body only (`Safety-reviewed:`) |
| `97de6348` | `sanitize-frame` and `cut-frame`: Frame bodies only; `sample_layouts_golden.edn` recorded (`Safety-reviewed:`) |
| `781dd12b` | The IDN point writers read Frames only; `frame->packet*` pack a vector with `from-vectors` |
| `9cf18740` | `laser-show.animation.frame`: the Map and Indexed point readers go (`Safety-reviewed:`) |
| `19ac49ff` | `types`: `channel`, `drawn?`, `update-point-xy`, `clamp-point-xy` go; the callgraph drops KernelRun's methods |
| `ce7de0f6` | Docs: AGENTS.md § Points, `OUTPUT_DRIVERS.md` §1.1 and §2, the clojure-practice skill, the README |
| `c02fa25c` | Three TestFX tests hand Frames |
| `83ce3664` | verify-safety-stage `Sync:` to `c02fa25c` |
| `57fe8c25` | Deslop: one `test-support.points/holdable-points` for four copies |
| `f69ef4fd` | This note; the plan marked Done |

### The review round (light, correctness, structure)

| Commit | What |
|---|---|
| `042044e9` | `sanitize-frame`, `cut-frame` and `apply-safety` give an empty vector for anything but a Frame (nil, (), {}, a vector of lit points under the default zone), a tightening; red first in `frame-rules-test` and `safety-test` (`Safety-reviewed:`) |
| `6366b8d1` | `not-a-frame-dark-test`: a vector, list, seq or array of lit points, nil, (), {}, a map, a text, a number, [] with metadata, through the sanitizer, `apply-safety` (default, limit, blocked), `projector-frame` (no calibration, a mirror, a buffered request) and an engine's provider: an empty vector or a throw the engine sends dark, no sample on the wire. Red on the code before `042044e9`: 37 failures, 45 errors (`Safety-reviewed:`) |
| `31ac4232` | The as-before pins count their paths over the points they compare (`Safety-reviewed:`) |
| `69733f82` | The test-pattern pin checks on every CPU against the old vector builder, kept in the test (`Safety-reviewed:`) |
| `0d251574` | The fit guard and compose fuzz check what they draw on every CPU |
| `f0fc4291` | Docstrings: `frame.clj`'s ns, the rasterizer's `draw!`, registry-property-test's `subdivide-moving`, `OUTPUT_DRIVERS.md` on `cut-frame` (`Safety-reviewed:`, docstrings only) |
| `ba03c275`, `58ca594c` | verify-safety-stage: SendSanitized's row, then `Sync:` to `ba03c275` |

## Each twin: deleted or kept

| Where | Deleted | Kept, and why |
|---|---|---|
| `animation/frames.clj` | `join-vectors`, `blank-at`, `points-of`, `packed?` | the array join; a single non-empty frame as it is |
| `routing/compose.clj` | `fit-region`'s vector loop | `fit-packed`; `[]` passes through |
| `animation/fit_guard.clj` | `thin-vector`, `dim`'s `mapv`, `keep-mask`'s `vec` | the Frame bodies; `[]` passes through |
| `animation/point_budget.clj` | the `(into [] … (repeat frame))` fill | `repeat-packed` |
| `services/frame_service.clj` | `clamp-xy`'s `(mapv t/clamp-point-xy f)` | the clamp kernel |
| `animation/kernel_run.clj` | `KernelRun`, the runs ThreadLocal, `run-vector-kernels` and its point readers and writers | `run-frame-kernels`, the plans and the clamp kernels |
| `animation/kernel.clj`, `effects/at` | the no-number NaN (`no-number-bits`, `number-read`, `value-read`): it marked a vector channel that wasn't a number | `set-xy!`, `set-rgb!`, `dark?` reading the doubles |
| `effects.clj` | `as-frame` | — |
| `effects/shape.clj`, `effects/calibration.clj`, `warp.clj` | the vector Reveal, Clip, Smart Scale centre, the warps' transducer (`warp/subdivide`, `moved`) | the array bodies (`reveal-packed`, `clip-packed`, `packed-center`, `subdivide-moving`) |
| `animation/safety.clj` | `clip-frame`, `hold-dark-jumps`, `wholly-inside?` and their point readers | the Frame clip and hold; `intervals` and `inside?` (geometry on two points, which the safety tests pin); `parts!` for `intervals` |
| `idn/frame_rules.clj` | `good-point?`, `all-good?`, the vector sanitize and cut | `sanitize-packed`, `cut-packed` |
| `idn/stream.clj` | the writers' Indexed read | the array read; `frame->packet*` (tests, the REPL, the IDN reference test, which passes a vector) pack through `from-vectors` |
| `animation/frame.clj` | `point-at`, `value`, `value-or-nil`, and the vector branches of `read-point!`, `channel`, `point`, `take` and `Builder.addPoints` | `from-vectors` (tests, the REPL; `scanner_tuning` and `frame->packet*`), `->vectors`; `frame/n` throws for a vector with points, naming `from-vectors`; `frame?`, which `scanner_tuning` (reached only by tests) and, since the review round, `sanitize-frame`, `cut-frame` and `apply-safety` call |
| `animation/types.clj` | `channel`, `drawn?`, `update-point-xy`, `clamp-point-xy` | `blanked?` (scanner tuning), `bound-xy` (kernels, warps), the clamps, `empty-frame` (the streaming engine) |
| `animation/scanner_tuning.clj` | — | kept as it was: it tunes vectors and converts a Frame in and out; nothing in `src/` calls it |

## What the tests became

- Every test that handed `src/` a vector of points builds a Frame with `frame/from-vectors`, mostly through `test-support.points/run-chain` and `run-effect` (from-vectors in, ->vectors out) or a Frame-valued constant.
- **Goldens.** Every golden is as recorded, byte for byte: `effects_bits.edn`, `effects_pin.edn`, `safety_frame_golden.edn`, `frame_rules_frame_golden.edn`, `frame_packed_golden.edn`, `encoder-edge-golden.edn`, the sent-frames and rig-show goldens. New ones: `test_pattern_pin.edn`, `frame_ops_golden.edn`, `fit_guard_golden.edn` and `compose_golden.edn`, recorded on the vector code before its body went; `effects_bits_frames.edn` and `sample_layouts_golden.edn`, recorded on the Frame path (`effects_bits.edn`'s cases, and the layouts' samples, run on Frames while the vector code was still there to agree with). The test pattern's, the fit guard's, compose's and `effects_bits_frames.edn` are checked only on aarch64, where they were recorded; since the review round the test pattern is also checked on every CPU against its old vector builder, and the fit guard and compose fuzz check their output's properties on every CPU. `effects-bit-for-bit-test` checks `effects_bits_frames.edn` over every group, and `effects_bits.edn` too for each group whose every case held only doubles (105 groups).
- **The safety pins, ported, expected values unchanged.** `safety-as-before-test` and `frame-rules-as-before-test` run today's code on a Frame of each generated frame's five-number points and the old copy on that Frame's points as vectors (count, bits, the input itself back exactly where the old gave its input back). Since the review round their paths are counted over those compared points, every floor as it was and met: the sanitizer pin's frames longer than 40 points, and half the shorter ones, are built of holdable points with the NaN put in after (`:long-some-dropped` 121 of floor 40, `:some-dropped` 3,637 of 3,500), its golden twin `frame-rules-frame-test` keeping the old generator; `:throws`, `:ends-at-nil` and `:odd-point`, which only a point a Frame can't hold reaches, are counted over the frames as made. `safety-frame-test` and `frame-rules-frame-test` check their goldens on the Frame path. `safety-test` feeds Frames; one `nil` coordinate became `##Inf`.
- **Deleted, a Frame can't hold their input:** the odd-point tests (a keyword, `nil`, a map or a text for a point or a channel; four values; the no-number NaN), the vector fast path's two tests in `frame-rules-test`, `engine-wire-test/nil-point-is-filtered-test`, the P1 accessor fuzz and its odd-point readers in `frame-test`, the transducer test of `warp/subdivide`.
- **IDN reference test and its fixtures:** unedited, green.
- **Contact sheets:** 18 sheets (3 cues of each of the six rig-show fixtures, stages render, calibrated and sent), on `2929d1fc` (`git archive`) and on this branch, in `debug-output/p6-sheets-before/` and `-after/`: all 18 byte-identical.

## Checks

- Full unit suite once, at `57fe8c25`: 4,050 tests, 846,970 assertions, 0 failures; again after the review round, at `58ca594c`: 4,058 tests, 868,958 assertions, 0 failures. TestFX: `transform-clamp-test`, `rig-card-test`, `streaming-status-test` green (the whole UI suite is the integrator's).
- kondo on src, test, scripts and on dev: 0 warnings. `clj -M:mac-arm:reflection`: passed. `callgraph-test/run`: green.
- `clj -M:tlc .agents/skills/verify-safety-stage`: every result as recorded, exit 0, after each safety commit and at the sync; the replay prints FS1 to FS5 as the skill says.
- Scorecard (macOS arm64, escape analysis off): `encode` 226 → 130 B (baseline lowered); every other metric within ±5 % of its baseline but `tick-pictures-200`, +8.4 %, as it was before this branch.
- Stage probe, one run, alone (no other busy JVM, load 2.0): at 200 lasers the tick 1.13 ms, frames 0.52, sanitize 0.17, packet 1.45, all 3.27 ms. Not an A/B.

## Deviations and open questions

- `apply-safety` gives a new empty vector for a frame with no points in a zone with blocked areas, as the vector body did, because `safety_frame_golden.edn` records that bit (the input itself or not); the owner kept it and the golden as they are.
- `projector-frame` throws for a composed value that isn't a collection (its fit count), outside `guard-safety`. In the engine the provider's catch (`multi_engine.clj`, `create-projector-frame-provider`) reports `[:provider id]` and returns nil, which the sanitizer turns into `[]`: dark. `not-a-frame-dark-test` feeds its engine a constant provider, so it doesn't run that catch; the re-review ran it. In an offline export (`offline_render.clj`, which calls `projector-frame` directly) the throw fails the export, with no light.
- The safety and sanitizer pins lost the cases a Frame can't hold (non-number channels, short and odd-shaped points, nil points that ended a frame): their floors still count those paths in the old copies over the frames as made, but today's code is compared on the holdable points only.
- The reviewer lenses the safety gate asks for ran in the review round (light, correctness, structure).
