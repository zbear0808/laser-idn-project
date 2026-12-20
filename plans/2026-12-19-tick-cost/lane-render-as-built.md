# Lane B, the render: as built

Branch `tick-cost/render`, from `tick-cost/integration` at `06ef2524`. Reports: review 01 (F1, F5) and 03 (F1, F4, F5).

## Commits

| Commit | What |
|---|---|
| `91e6e8f5` | 03 F1: `chases?`, `chases-mtc?`, `chases-djlink?`, `cue-bpm` (`timeline/playback.clj`) and `follows-mtc?`, `follows-djlink?` (`timeline/shows.clj`) test `:timeline/chase` or `:timeline/tempo-bpm` before `timeline-cue?`'s item scan. The answers are the same. |
| `b5b4ee90` | 03 F4: `record-render!` counts points and emits the JFR event only while a recording runs (`jdk.jfr.FlightRecorder/isInitialized`, then a RUNNING recording). The frame profiler still records every tick. |
| `1a0ab0b6` | 03 F5: `tick!` delays `compose/cue-pictures` once, hands it to `frame-service/laser-frames` (new 3-arity) and publishes it as `:pictures`; `cue-warnings` reads it through `compose/cue-warnings`' new 3-arity. |
| `854a43b7` | 01 F1: the preset memo (`frame-service/preset-memo`, `preset-frames`). |
| `b2cdbd22` | 01 F5 (R6): no grid point effects means no `apply-global-effects-once` pass. Empty frames are still dropped, but only when there is one. |
| `efe1a2aa` | 01 F5 (R7): every shape generator boxes r, g and b once a frame. The shapes' second params merge is gone, and with it the `:center` param. |
| `8e1c083f` | deslop: docstrings back to the length limits. |

## The memo

- **Key:** `[cell item-id preset-id params]`, with params compared by value (Java `equals`, bit for bit).
- **Generations:** two. Each tick makes a new `next` HashMap and reads the last tick's map as `prev`.
- **What it memoises:** only `:generator` presets. Time-driven presets are never kept.
- **The identity rule:** a slot whose key another slot already took this tick draws a fresh frame, so no two (cell, item) slots share a frame object, even with duplicate ids.
- **Where it lives:** the show clock keeps `next` in `show-time/!runtime` as `:preset-frames`, and it is dissoc'd from the published snapshot. With no runs it is nil. `reset-runtime!` clears it, since it rebuilds from `initial-runtime`.
- **Offline render:** `offline-render/play!` carries its own memo across the beats it renders.
- **No memo:** a render context without `:preset-memo` (the 2-arity `generate-frames-by-zone`, tests) renders as before.
- **Failure:** a generator that throws stores nothing.
- **Cell:** `cue-render` adds `:cell` to the render context.

## Tests (all focused, `clj -M:mac-arm:test -n …`)

**New, each red before its fix:**
- `cue-chains-test/grid-cue-is-not-a-timeline-cue-without-a-scan-test`: red with 6 item walks.
- `show-clock-test/render-counts-points-only-while-jfr-records-test`: red, an event every tick with no recording.
- `show-clock-test/cue-warnings-read-the-ticks-pictures-test`: red, 4 fan-outs for 2 cues.
- `frame-service-test/preset-memo-returns-the-same-frame-until-params-change-test` and `…/preset-memo-never-shares-a-frame-between-slots-test`: red, no var.
- `show-clock-test/untimed-preset-frames-carry-over-between-ticks-test` and `offline-render-test/a-played-cue-keeps-its-untimed-frames-test`: red with the clock and offline render unwired.
- `frame-service-test/no-grid-effects-skip-the-grid-pass-test`: red, 1 pass.
- `generators-test/a-frames-colours-are-boxed-once-test`: red, 24 failures.
- `compose-test/equal-items-left-and-right-split-the-same-with-the-memo-test`: a guard, green on the memo; a value-keyed memo would fail it.

**Green on the last commit:**
- frame-service, show-clock, offline-render, compose, cue-chains, playback, shows and generators.
- rig-shows (the goldens through the show clock), show-clock-replay, open-sweep, cdj-follow, takes-walk, scale, contact-sheet, starter and frame-concatenation.
- reproduction, cue-load-desc, show-time, effects-pin (the preset digests are unchanged), scanner-tuning, registry-property, abstract-preset, multi-engine, calibration-dark, comments, docs and or-defaults.

**Lint and reflection:** kondo at `--fail-level warning` on `src test scripts` and on `dev`: 0 warnings. `clj -M:mac-arm:reflection` passed.

**Contact sheets:** the starter (8 cues) and item-zones (6 cues) shows, beats 0–4 in quarters, before (`06ef2524`) and after (`8e1c083f`). Made by `debug-output/tick-cost-render/sheets.clj` into `debug-output/tick-cost-render/{before,after}/`: a PNG per cue, plus an EDN of every tick's zone frames and each laser's sent frame. All 28 files are byte-identical before and after.

## Deviations

- **Preset defaults not cached:** `presets.clj` isn't this lane's (see the request). A memo hit skips the defaults rebuild anyway.
- **Generators no longer default their own params:** the second merge was dropped in `generators.clj`, where the shape defaults lived. `:center` went with it: no preset declares it and no fixture holds it. The shapes still add the origin (0.0), so -0.0 still reads as before.
- **Generator tests:** the wave tests go through `presets`, and the shape-defaults test checks the generator against the preset's defaults.
- **`test/laser_show/views/cue_load_desc_test.clj`:** it calls `show-clock/cue-warnings` directly, so it now passes the snapshot's `:pictures`.
- **Colour boxing everywhere:** colours are boxed once a frame in every shape generator and in Abstract, not only the circle. Beam-fan already shared its point.
- **`compose/cue-warnings` keeps its 2-arity** for its many callers.

## Left

- The `presets.clj` and `show_time.clj` requests (in the reply).
- The scorecard cases, the stage and live probes, and the full suites are the integrator's.
- The `.conj` in `into-points` and the `merge-key-frames` closure (01 F5) were not in this brief.
