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
| `animation/frame.clj` | `point-at`, `value`, `value-or-nil`, the vector branches of `read-point!`, `channel`, `point`, `take`, `Builder.addPoints` | `from-vectors` (tests, the REPL; `scanner_tuning` and `frame->packet*`), `->vectors`; `frame/n` throws for a vector with points, naming `from-vectors` |
| `animation/types.clj` | `channel`, `drawn?`, `update-point-xy`, `clamp-point-xy` | `blanked?` (scanner tuning), `bound-xy` (kernels, warps), the clamps, `empty-frame` (the streaming engine) |
| `animation/scanner_tuning.clj` | — | kept as it was: it tunes vectors and converts a Frame in and out; nothing in `src/` calls it |

## What the tests became

- Every test that handed `src/` a vector of points builds a Frame with `frame/from-vectors`, mostly through `test-support.points/run-chain` and `run-effect` (from-vectors in, ->vectors out) or a Frame-valued constant.
- **Goldens.** Every golden is as recorded, byte for byte: `effects_bits.edn`, `effects_pin.edn`, `safety_frame_golden.edn`, `frame_rules_frame_golden.edn`, `frame_packed_golden.edn`, `encoder-edge-golden.edn`, the sent-frames and rig-show goldens. New ones, each recorded on the vector code before its body went (or, for samples, from the vectors while the readers still took them, and equal on Frames): `test_pattern_pin.edn`, `frame_ops_golden.edn`, `fit_guard_golden.edn`, `compose_golden.edn`, `effects_bits_frames.edn`, `sample_layouts_golden.edn`. `effects-bit-for-bit-test` checks `effects_bits_frames.edn` over every group, and `effects_bits.edn` too for each group whose every case held only doubles (105 groups).
- **The safety pins, ported, expected values unchanged.** `safety-as-before-test` and `frame-rules-as-before-test` run today's code on a Frame of each generated frame's five-number points and the old copy on that Frame's points as vectors (count, bits, the input itself back exactly where the old gave its input back). Their path floors still count the old copy over the frames as generated, so every floor is as it was. `safety-frame-test` and `frame-rules-frame-test` check their goldens on the Frame path. `safety-test` feeds Frames; one `nil` coordinate became `##Inf`.
- **Deleted, a Frame can't hold their input:** the odd-point tests (a keyword, `nil`, a map or a text for a point or a channel; four values; the no-number NaN), the vector fast path's two tests in `frame-rules-test`, `engine-wire-test/nil-point-is-filtered-test`, the P1 accessor fuzz and its odd-point readers in `frame-test`, the transducer test of `warp/subdivide`.
- **IDN reference test and its fixtures:** unedited, green.
- **Contact sheets:** 18 sheets (3 cues of each of the six rig-show fixtures, stages render, calibrated and sent), on `2929d1fc` (`git archive`) and on this branch, in `debug-output/p6-sheets-before/` and `-after/`: all 18 byte-identical.

## Checks

- Full unit suite once, at `57fe8c25`: 4,050 tests, 846,970 assertions, 0 failures. TestFX: `transform-clamp-test`, `rig-card-test`, `streaming-status-test` green (the whole UI suite is the integrator's).
- kondo on src, test, scripts and on dev: 0 warnings. `clj -M:mac-arm:reflection`: passed. `callgraph-test/run`: green.
- `clj -M:tlc .agents/skills/verify-safety-stage`: every result as recorded, exit 0, after each safety commit and at the sync; the replay prints FS1 to FS5 as the skill says.
- Scorecard (macOS arm64, escape analysis off): `encode` 226 → 130 B (baseline lowered); every other metric within ±5 % of its baseline but `tick-pictures-200`, +8.4 %, as it was before this branch.
- Stage probe, one run, alone (no other busy JVM, load 2.0): at 200 lasers the tick 1.13 ms, frames 0.52, sanitize 0.17, packet 1.45, all 3.27 ms. Not an A/B.

## Deviations and open questions

- `apply-safety` gives a new empty vector for a frame with no points in a zone with blocked areas, as the vector body did, because `safety_frame_golden.edn` records that bit (the input itself or not). Dropping the line changes that golden's hash only for those empty cases; it needs the owner's yes.
- The safety and sanitizer pins lost the cases a Frame can't hold (non-number channels, short and odd-shaped points, nil points that ended a frame): their floors still count those paths in the old copies over the frames as made, but today's code is compared on the holdable points only.
- Not done here: the reviewer lenses the safety gate asks for before a land; they are the integrator's.
