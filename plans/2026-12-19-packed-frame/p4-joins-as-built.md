# P4-joins lane: as built

Branch `packed-frame/joins`, from `packed-frame/integration` at `0ab42c4b`. It gives every join, fit and guard on the composed path a Frame path. A vector input keeps today's body.

## Commits

| Commit | What |
|---|---|
| `21e9ccd7` | `frames/concatenate-frames`: when every input is a Frame or empty, one `double[]` filled by `arraycopy`, with 2 blank points a join. With a non-empty vector among them, today's body, reading any Frame through `frame/->vectors`. With one non-empty frame, that frame itself (without its meta). With none, nil. |
| `991924c7` | `compose/fit-region`: a Frame is copied (`Arrays/copyOf` to 5n) and its x and y slots moved. A picture counts as having points by `frame/n`, not `seq` (`contributions`, `fan-out`). |
| `d6dcf852` | `fit-guard`: `thin` on a Frame copies each kept stretch through `Builder.addPoints`. `dim` copies the array and scales r g b. `keep-mask` scans a Frame as it is. The vector bodies are unchanged, with `gone-points` shared by both. |
| `12ea9a8c` | `point-budget/fill`: a Frame repeated k times by `arraycopy` into one Frame |
| `30575433` | compose: `lit?` renamed `any-points?` |
| `98477a08` | `frame-service`: every frame-emptiness `seq` is now `any-points?` (`frame/n`), covering item, group and track results, `map-frames-once` and `without-empty`. The deferred xy clamp on a Frame runs `effects/clamp-xy-kernel` through `run-kernel`. Test support: `rig-shows/digest` reads through `frame/->vectors`, `preview-cells` tests by `frame/n`, and the new `rig-shows/with-packed-presets`. |
| `940d19b6` | `test_support/rasterizer`: draws by index through `frame/channel` and `frame/drawn-at?` (the P1 lane's request) |
| `88fd6797` | `frame-service-test`: preview-data's `:points` is the kind of frame its cues have (it was `vector?`) |
| `0d1feec4` | Docstrings within three lines |

## Tests and results

New tests, each red first:
- `frame-concatenation-test/frames-join-into-one-frame-as-their-vectors-do-test` (`JOINS_FUZZ_SEED(S)`, default 20261221; 300 lists of Frames, with `[]`, nil and `()` empties, `frame/take` Frames whose array is longer than 5n, and meta) and `a-vector-among-frames-joins-as-vectors-test`.
- `compose-test/fit-region-of-a-frame-is-a-frame-test` and `packed-pictures-compose-as-their-vectors-test` (`COMPOSE_FUZZ`, 600 rigs). They check `projector-frame`, `laser-frame` and `cue-warnings` by bits, and that `identical?` merging still holds, since the pool keeps its object identity.
- `fit-guard-test/packed-frames-guard-as-their-vectors-test` (`FIT_GUARD_FUZZ`, 600 frames). It checks `guard`'s `:fit` and frame by bits, `keep-mask`, `thin` at 5 values of k, that an under-budget frame comes back `identical?`, and that the input is unwritten.
- `point-budget-test/a-frame-fills-as-its-vector-test`
- `rasterizer-test/a-frame-draws-as-its-vectors-test` (pixels)
- `rig-shows-test/rig-shows-route-as-recorded-from-packed-presets-test`, `frame-service-test/replay-show-frames-golden-from-packed-presets-test` and `recorded-show-automated-frames-golden-from-packed-presets-test`. Every preset's frame is made a Frame (`with-packed-presets`), and the existing goldens hold unchanged for every laser's composition and every preview cell.
- `frame-service-test/unchecked-xy-reaches-later-group-and-global-transforms-test` gained a Frame case for the deferred clamp.

Green and focused, 376 tests: frame-test (golden), fit-guard, point-budget, compose, frame-concatenation, frame-service, offline-render, rasterizer, contact-sheet, rig-shows, zone-remap, multi-engine, sent-frames-golden, show-clock, chain-cache, chain-cache-walk (default seed), open-sweep, effects-bits, effects.points, preview-test, output-thumbnail, zone-effects, scale, comments, or-defaults and docs. The UI test `ui-test.preview-test` is green (9 tests). kondo on src test scripts: 0 warnings. The reflection check passed, with the baseline unchanged. `callgraph-test/run` is green.

Allocation probe, REPL on this lane's tree (aarch64, escape analysis on). Bytes a call are not timings, but the machine was shared. Vector, then Frame:
- join of 8 × 500 points: 20 KB → 161 KB. The Frame join copies 40 B a point, where a vector shares point objects.
- `fit-region` of 500 points: 55 KB → 20 KB
- `guard` of 3,000 points, thinned and dimmed: 272 KB → 180 KB
- `fill` of 500 points to 2,000: 11 KB → 80 KB

No timing was run. Any gain is unverified until the integrator's probes.

## Deviations

- `frame_service.clj`: besides the joins and preview-data, I changed its other frame `seq` checks and the deferred clamp, because a Frame throws on `seq`. No other lane owns them.
- `offline_render.clj`, `views/components/preview.clj`, `dev/laser_show/output_watch.clj` and `contact_sheet.clj` needed no change. They already read through `frame/`, or they handle lists of frames and wire samples, not points.
- The decimate wrap is in `effects/points.clj`, not `effects.clj` (Requests).

## What's left

- Simulation: I ran my namespaces under `with-packed-presets` in the REPL. Outside this lane, it fails in:
  - The safety stage (`[:safety pid]`: "Don't know how to create ISeq from: Frame"). That darkens `offline-render-test/ilda-export-is-the-laser-as-it-is-sent-test` and every `contact-sheet-test/cue-sheet-*` test. This is the engine lane's work.
  - `frame-service-test` vars that read a rendered frame as a seq (`xs`, `width-of`, and the inline `map first`): `show-look-runs-between-…`, `a-blackout-wins-…`, `param-curves-reach-…`, `clip-envelopes-reach-…`, `automation-stays-off-…`, `a-bad-automation-off-…`, `once-mode-on-a-track-effect-…` and `timeline-clip-effects-see-pulses-test`. Each needs `frame/->vectors` once producers flip (test-port).
  - `ilda-item-follows-cue-time-test` is only a simulation artefact. It agrees once the ILDA store emits Frames.
- Each new test namespace has its own copy of a 2-line `*-bits` helper. One shared `points/bits` in `test_support/points.clj` (not this lane's) could replace them. `any-points?` exists in preview, compose and frame-service. A `frame/any-points?` would be the one home.
