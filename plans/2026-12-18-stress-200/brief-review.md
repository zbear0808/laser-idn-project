# Brief: the 200-laser stress review (read-only, 4 lanes)

Shared context for four `reviewer` agents. Each reviews one section of the output path for what makes it slow at 200 lasers, and writes a report. Read `.opencode/agent/reviewer.md` first and follow it.

**Where:** the main checkout, `/Users/zubair/Documents/github/laser-idn-project`, branch `stress-200-lasers` (don't switch branches). Read-only: change no repo file but your report.

**No timing.** Another agent times code on this machine. Don't run the app, a REPL benchmark, the scorecard, `^:timing`/`^:performance` tests, or any probe that times code. kondo on your paths and one focused unit-test namespace are fine. A speed claim you can't back from the numbers below or from reading is labelled *unverified*, with the probe that would settle it (the integrator runs those alone).

## The scenario

`test/laser_show/perf/stress_test.clj` (commit `103a8044`): 200 projectors `:p1…:p200`, each in its own zone group `:stress-g<k>`; one cue with 200 items, item k a 500-point `:circle` targeted at `:stress-g<k>`, with one `:rotation` effect whose `:angle` is a `:sine` modulator (period 1–4 beats, phase k/200). Run with `clj -M:mac-arm:test-timing stress`. Machine: Apple M1, 8 cores (4 performance, 4 efficiency), alone.

## What was measured

Stage probe, one thread, medians (50 / 100 / 200 lasers):

| Stage | 50 | 100 | 200 |
|---|---|---|---|
| `show-clock/tick!` (render every item, routing, publish) | 2.1 ms | 4.2 | 8.1 (p95 14.2) |
| `me/projector-frame` for every laser (compose via the `laser-frames` delay, fit guard, calibration, safety zone) | 0.55 | 1.84 | 6.7 |
| `frame-rules/sanitize-frame` for every laser | 0.9 | 1.9 | 3.8 |
| `stream/frame->packet` + `hello/wrap-channel-message` for every laser | 2.7 | 5.4 | 11.0 |

Live run (200 engines + the 60 Hz show clock → one loopback UDP sink, 10 s, six runs): 52–60 ticks a second; the tick median 9–13 ms, p95 17–29 ms; tick-to-send 4–7 ms; process CPU 4.2–4.8 cores, of which engine threads 3.3, show clock 0.56, the JVM's own (GC, JIT) 0.3. The stage probe predicts about 1.3 cores of engine work at 60 Hz (21 ms of CPU a tick), so about 2 cores of engine CPU are unexplained.

A CPU profile of the live run (clj-async-profiler, macOS itimer, which also samples waiting threads, so only the shares within work count): on the show clock thread, the `:circle` generator 49%, the rotation effect chain 33%, status/cue-warnings 6%, routing 0.4%. On engine threads, outside waits: the IDN packet build, `compose/contributions` and `rig/resolve-ref-for`, `output-config/normalized->output-xy` (with `Util.equiv`), `hello/send-packet-to`, `record-outcome!`, `frame-rules/good-point?` with `RT.get`. Engines wait in `show-time/await-tick` (`src/laser_show/animation/show_time.clj:703`): one monitor, `notifyAll` in `publish!` (`:615`), and a 5 ms re-check.

## Lanes

| # | Section | Start from | Report |
|---|---|---|---|
| 1 | The show clock's render: one thread renders every cue's items for every laser | `services/show_clock.clj` (`tick!`, `render`), `services/frame_service.clj` (`render-frames`, `render-item-tree-by-zone`, `merge-key-frames`), `animation/generators.clj` (circle), `animation/effects.clj` + `effects/shape.clj` (rotation), modulator evaluation (`animation/modulation.clj`, `modulator_evaluators.clj`), `status-step`/`cue-warnings` | `plans/2026-12-18-stress-200/01-render.md` |
| 2 | Composition and routing: each laser's frame from the tick's cues | `routing/compose.clj` (`projector-frame`, `contributions`, `cue-warnings`), `routing/rig.clj` (`routing`, `resolve-ref-for`, `cached-routing`, `key-refs`), `routing/zone_remap.clj`, `frame-service/laser-frames`/`laser-frame`, `animation/fit_guard.clj` | `plans/2026-12-18-stress-200/02-routing.md` |
| 3 | Engine threads: pacing, waking, bookkeeping for 200 threads | `backend/streaming_engine.clj` (`streaming-loop`, `send-provided!`, `update-stats`, `record-outcome!`), `animation/show_time.clj` (`publish!`, `await-tick`, `frame-signal`), `backend/multi_engine.clj` (`create-projector-frame-provider`), `backend/output_errors.clj`, `profiling/frame_profiler.clj` | `plans/2026-12-18-stress-200/03-engines.md` |
| 4 | The wire path per frame: sanitize, IDN packet, send | `idn/frame_rules.clj`, `idn/stream.clj` (`frame->packet`, `write-point!`), `idn/output_config.clj`, `idn/hello.clj`, `idn/driver.clj` (`send-frame!`) | `plans/2026-12-18-stress-200/04-wire.md` |

## Rules that bind every lane

- The safety stage (AGENTS.md § Safety Stage) includes `idn/frame_rules.clj`, `guard-safety`/`projector-frame` in `multi_engine.clj`, `animation/safety.clj` and the sanitize call in `streaming_engine.clj`. Findings there are allowed, but mark them **safety stage: needs the owner's yes and the full model-check/review gate**, and never propose loosening a rule or moving a stage.
- The engine lifecycle (`streaming_engine.clj`, `output_runtime.clj`, C-1…C-13 in `docs/OUTPUT_DRIVERS.md`) is covered by the `verify-output-lifecycle` model: a finding that changes waiting, stopping or closing says so.
- IDN bytes are pinned by `test-resources/idn-reference/` and `laser-show.idn.reference-test` (Outside Oracles): a finding may not change a byte on the wire unless it says which spec section allows it.
- The per-frame path's habits are in the `clojure-practice` skill's "Code on the frame path": read it.

## Each finding

file:line at `103a8044`, what costs time or garbage and why it grows with lasers or points, the fix in a sentence or two (no implementation bodies), an estimate of the gain marked *unverified* unless the numbers above back it, the risk, and a severity: **high** (moves the 200-laser 60 Hz margin by a millisecond or more a tick, or a core), **medium**, **low**. End the report with your top three, ranked, and the probe the integrator should run for each.

Reply with the top findings and the report path; under 3,500 characters.
