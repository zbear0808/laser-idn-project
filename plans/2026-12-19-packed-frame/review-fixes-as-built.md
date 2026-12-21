# Review-fixes lane: as built

Branch `packed-frame/review-fixes`, from `packed-frame/integration` at `1bac5718` (P4, P5, the test port and frame-ops merged). It fixes what the five safety-review lenses found, one topic a commit.

## Commits

| Commit | What |
|---|---|
| `59b176f4` | A kernel run on a Frame applies its plan, as the vector path does: r g b read as 0 when no kernel of the run reads or writes them, a write to an undeclared channel dropped, on the scratch point and over the sweep's copy. `a-kernel-changes-only-what-it-declares-on-both-paths-test`, red on the Frame path first (`Safety-reviewed:`) |
| `27782f2b` | `frame-array-test`: only the listed namespaces read `(.-a frame)`, and none asets, copies or runs a kernel into it. OUTPUT_DRIVERS §2: a frame is never written once built |
| `d508bb56` | verify-safety-stage's `replay.clj` builds its show frame with `frame/from-vectors` and counts lit points with `frame/blanked-at?`; FS1 to FS5 print as recorded |
| `6af8f9be` | `calibration-chains-bit-for-bit-on-frames-test` no longer skips a case with a zone: 14 compared before, 28 now, and the count asserts both zones (`Safety-reviewed:`) |
| `109a3236` | `sanitize-frame` gives an unchanged Frame without its metadata, as `(vec frame)` does a vector; `frame_rules.clj` warns on boxed math, its two counts longs (`Safety-reviewed:`) |
| `76e4ed06` | The kernel runner moves to `laser-show.animation.kernel-run` (349 lines); `effects.clj` 1,007 → 710 (`Safety-reviewed:`) |
| `90867903` | `Builder/addClamped` replaces generators', strokes' and abstraction's clamping macros |
| `75199550` | One `frame/any-points?` (compose, frame-service, preview, offline-render) |
| `63b44ba7` | One `frame/finite-at?` for safety's `finite-at?` and frame-rules' `good-at?` (`Safety-reviewed:`) |
| `39debf2e` | The IDN point writer's bounds check is `frame/slot`'s, with a test that pins the throw |
| `dcb135e2` | One `test-support.points/frame-bits` for eight copies (`Safety-reviewed:`, test helpers only) |
| `0bc1ce02` | Scanner tuning takes a Frame: `plan` reads one through `frame/->vectors`, and `tune` gives a Frame back |
| `f89ab13c` | `types`: `make-point`, `blanked-point` and `make-frame` deleted (only tests called them), and the docstrings fixed |
| `8862e6fe` | `frame/indexed-at` folded into `frame/point`; the frame ns docstring names every maker |
| `789d3239` | callgraph keeps `addClamped` and kernel-run's `KernelRun` methods |
| `9675180b` | Docstrings within the line limits |
| `2ad8589b` | kernel-run's `zero-rgb!` bounds by its array (`Safety-reviewed:`) |
| `208d2977`, `8b8ef13a` | verify-safety-stage `Sync:` at `8862e6fe`, then `2ad8589b`. Covers adds `kernel_run.clj` and `frame.clj`'s `finite-at?` |

## Notes

- **The frame-rules safety test (5):** its packed half compared `(identical? out f)` with the vector half's. A Frame with metadata now comes back as its own array with nil metadata, so `fr-itself?` counts that as itself. The golden and the vector digests are unchanged.
- **The zone cases (4):** the test pattern's cases (no input frame) are still left out of the Frame half. `test-pattern-frame` builds vectors, so on a Frame they are no different.
- **indexed-at (8):** it differed from `point` only for a point that isn't a vector. There the writer threw the same exception either way, but now it throws before it writes any of that point's bytes.
- **Scorecard:** encode 226 → 202 B. Every other row is within a byte of the base (`1bac5718`, same machine). No baseline moved.
- **Contact sheets:** 18 sheets (3 cues from each of the six rig-show fixtures, stages render, calibrated and sent) on `1bac5718` (`git archive`) and on this branch, in `debug-output/review-fixes-before/` and `-after/`. All 18 are byte-identical.
- **TLC:** `clj -M:tlc .agents/skills/verify-safety-stage`: every result as recorded, exit 0.
- **Flaky, not this lane:** the default seed of `output-runtime-walk-test` fails C-13 ("closed after a lit frame with no dark tail", step 16) about one run in four. It fails the same way on `1bac5718`, in 2 of 11 runs.
