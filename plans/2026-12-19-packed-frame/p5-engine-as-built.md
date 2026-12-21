# P5 engine lane: as built

Branch `packed-frame/engine`, from `packed-frame/integration` at `0ab42c4b` (master `2c67805b` plus the P4 contract). One agent; the safety stage.

## Commits

| Commit | What |
|---|---|
| `1449efc2` | The pins, on the unchanged safety code: `laser-show.animation.safety-frame-test/packed-clips-as-vectors-test`, `laser-show.idn.frame-rules-frame-test/packed-sanitizes-as-vectors-test` and `…/packed-packets-as-vectors-test`, with the vector path's digests recorded first in `test/laser_show/animation/safety_frame_golden.edn` and `test/laser_show/idn/frame_rules_frame_golden.edn` |
| `c7e5d1ad` | `sanitize-frame` and `cut-frame` on a Frame (`Safety-reviewed:`) |
| `79102fb9` | The IDN writers read a Frame's array; `limit-points` through `frame/take`; the pins compare a Frame against its vectors in sanitize, cut and every message (`Safety-reviewed:`) |
| `ac477179` | `apply-safety` on a Frame: inside test, clip, dark-jump holds (`Safety-reviewed:`) |
| `1a3ea47c` | `api/cut-frame`'s docstring (`Safety-reviewed:`, text only) |
| `a023b45d` | verify-safety-stage sync at `1a3ea47c` |
| `86f30d87` | deslop: the Frame clip's cut as a macro, `hold-stretch-packed!`, `any-lit?` (`Safety-reviewed:`, no behaviour change) |
| `76443b28` | verify-safety-stage sync at `86f30d87` |

## What changed

- `idn/frame_rules.clj`: a Frame goes to `sanitize-packed`: it scans once with 5 `isFinite` a point. When every point is good, the first is dark and there are 2 or more, it returns the Frame itself (E12). Otherwise it copies the good points' runs (`addPoints`, one `arraycopy` a run) behind the dark lead-in, and doubles a lone point; no point gives `[]`. `cut-packed` gives `frame/take` when the last kept point is dark, else n − edge-dwell points plus the dark copies (E13). Any other input keeps today's body.
- `animation/safety.clj`: on a Frame, `packed-inside?`, `clip-packed` and `hold-packed` (with `held-packed?`, `hold-stretch-packed!`) read `a[5i …]` and build through `frame/builder`. They use the same arithmetic as the vector path: `add-dark!` is `dark-at`, and the `cut-packed!` macro is `cut!` inline. `parts!`'s body became the `parts-of` macro, which both paths expand. The vector branch is otherwise untouched.
- `idn/stream.clj`: each layout's writer, on a Frame, checks i once against n and reads the five doubles from the array (never past 5n). `limit-points` → `frame/take`.
- `output/api.clj`: the docstring only. `output/sample_format.clj` is unchanged. It already reads a Frame's array through `frame/read-point!` (an `arraycopy` of 5) and `frame/blanked-at?`.
- `backend/streaming_engine.clj` and `backend/multi_engine.clj` are unchanged, as the plan says. `(count frame)`, `with-meta` and `(or frame [])` all work on a Frame.

## Tests and results

- `packed-clips-as-vectors-test` covers 20,000 zones and frames of the default seed, drawn by `safety-as-before-test`'s own generators and boundary table (29,673 cases). Each frame is packed in one of four ways: `from-vectors`, the builder, a `take` of a longer Frame whose extra points are lit, NaN or out of range, or `with-meta`. The test checks five things:
  - the vector path's digest against the golden;
  - the Frame path's doubles, bit for bit, against the vector path's;
  - that a Frame comes back as itself exactly when the vector path gives back its input;
  - that the input is never written;
  - that the output is a Frame, `[]` or the input itself.
- Planting a bug (no dark hold before a stretch) made 6,285 + 2,147 cases fail.
- `packed-sanitizes-as-vectors-test`: E11–E13 on both paths. It also runs `frame-rules-as-before-test`'s 20,000 frames, packed the same four ways, through sanitize, sanitize with a limit and `cut-frame`, with limits nil, 0–4, 31–33, 1056 and random ones.
- `packed-packets-as-vectors-test`: 5,920 messages, covering 4 layouts, with and without the configuration, at 2 offsets, including frames over one message and `take`n Frames. Each message's bytes are compared with the Frame's vectors, and the hash is recorded. 3 sample layouts are checked over 5 ranges each (one of them past the end).
- I ran 20 seeds of the pins by hand once, and later 10 more for safety-frame-test after the deslop: all green.
- All green: `safety-test`, `safety-as-before-test`, `frame-rules-test`, `frame-rules-as-before-test`, `reference-test` (unedited), `stream-test`, `encoder-wire-test`, `wire-property-test`, `sample-format-test`, `api-test`, `lsps-test`, `addons-test`, `frame-test` (the P4 golden), `multi-engine-test`, `streaming-engine*-test`, `sent-frames-golden-test`, `engine-wire-test`, `calibration-dark-test`, `comments-test`, `or-defaults-test` and `docs-test`.
- TLC `verify-safety-stage`: exit 0, every result as recorded, synced at `86f30d87`. The replay prints what the skill says.
- kondo on src test scripts: 0 warnings. The reflection check passed. `callgraph-test/run` is green.
- Allocation scorecard (vector inputs): every metric within ±2 % of its baseline (`:encode` +0.8 %, `:projector-frame*` −1.6 to +0.3 %).

## Probes (REPL, escape analysis on, aarch64; 1,001-point circle, first point dark)

| Call | Vector | Frame |
|---|---|---|
| `sanitize-frame`, all good | 56 B | 104 B (the Frame itself) |
| `sanitize-frame`, one NaN | 5.7 KB | 40 KB (a new array) |
| `apply-safety`, limit 0.7 | 90 KB | 41.5 KB |
| `apply-safety`, blocked area | 29 KB | 83 KB (clip, then hold: two arrays) |
| `write-message!` | 72 B | 96 B |

- Where the vector path keeps the input's point objects, a Frame that changes anything pays one array, 40 B a point. The blocked zone pays two. Merging clip and hold into one builder is left open.
- Timing: two runs, each overlapped by other lanes' JVMs (300–420 % CPU), so they are **not evidence**. In both, the Frame path was faster on every call: sanitize about 3×, the limit about 2×, the packet about 1.4×.

## Deviations

- No `engine-path-reads-no-view-test`: under Q1 (b) a Frame has no view, so a slip throws instead of counting.
- `sample_format.clj` isn't changed: it already reads the array (see above).
- `held-packed?` and `hold-stretch-packed!` take boxed indices (more than 4 arguments). They run once per dark stretch, and only in zones with blocked areas.

## What's left

- After the producers flip, the integrator should run the stage probe (`:sanitize`, `:packet` at 200) and the scorecard on Frame inputs, alone on the machine.
- `good-at?` (frame_rules) and `finite-at?` (safety) are the same 5-`isFinite` check. One `frame/finite-at?` in `animation/frame.clj` would serve both (not this lane's file).
