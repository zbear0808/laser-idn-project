# As built: P0 devices lane

**Branch:** `halve-review/p0-devices`, base `halve-review/integration` at daee4a3f. Plan: `p0-plan.md` § 3 devices.

## Commits

| Commit | What |
|---|---|
| 68c45ca6 | JFR REPL layer cut (`start-recording!`, `dump-recording!`, the spike watch); `emit-frame-event!` kept. `docs/PROFILING.md` § JFR now says to use `:jfr` or `jcmd` (01 F4, Q05-4 a) |
| 3f8d8e45 | 30 IDN spec constants nothing read (05 K1-1); the spec section headers stay |
| 0b81fbd1 | `addons.clj`: `resolve-drivers` goes through `driver/with-loader`, and `jar-problem` (the old `descriptor-problem`, now ending in `bundles-problem`) is shared by `check-source` and `install!`. `stream/scan-rate-capabilities` is used by the IDN and LSPS drivers (consolidation 05 F11, F13) |
| 89a4c3c3 | `djlink_sim`: `running?`, `load-track!`, `set-reverse!`, `decks` and `caps-of` deleted, with the `:caps` they read (01 F6) |
| 6f504c67 | `djlink/simulated?` and `gamepad/running?` inlined into their one test each (05 K1-2) |
| 2472c8a6 | NEW `test/laser_show/test_support/devices_kit.clj`: `on-interrupted-thread` replaces 7 copies (show clock, djlink, link, gamepad, devices, and the lifecycle and walk drain helpers); `live-objects` replaces 2 (consolidation 07 F4, F7) |
| facbfb90 … ff6ae231 | Docstring cap (5/3) on every owned src and test file: backend, services, idn + profiling, output, input, rekordbox + dmx, the device tests |

## Tests run (mac-arm)

- All 65 `*_test` namespaces under `test/laser_show/{idn,output,backend,services,input,dmx,rekordbox,profiling}`, plus `docs-test` and `comments-test`, run together: 739 tests, 34,708 assertions, 0 failures. That includes `output-runtime-walk-test` at its default seeds and `output-lifecycle-test`.
- Headless `laser-show.ui-test.addons-settings-test` (the F11 pin): 6 tests, 0 failures.
- `clj -M:strip-comments --check` on every owned path and `devices_kit.clj`: prints nothing.
- kondo (`src test scripts`, warning level): 0. With `:unused-binding` on the diff's files: 0.
- `clj -M:mac-arm:reflection`: passed, no baseline change.
- Not run: the scorecard (`perf/`, a benchmark) and `^:timing` tests.

## Lines (non-blank, owned paths + `java/`)

| | Before | After |
|---|---|---|
| src (idn, output, backend, services, input, dmx, rekordbox, profiling) | 10,240 | 8,871 (−1,369) |
| test (same + perf, profiling, `devices_kit.clj`) | 17,335 | 17,011 (−324) |
| java | 50 | 50 |
| **Total** | **27,625** | **25,932 (−1,693)** |

`docs/PROFILING.md`: −10 lines.

## Deviations

- **K2-6 (worker-service boilerplate) not done.** The shared fn would have to go in `common/worker.clj` (the events lane's file). The three copies also differ: djlink has an extra refusal and a side effect inside the lock, and each log line is different. A helper would save under 10 lines net. Left for a later pass.
- **The drain helpers' `:during` interrupt** now comes 10 ms into the call for both tests. The lifecycle test's copy waited 50 ms. Its slow sync still spaces the starts 150 ms apart, so the interrupt still lands inside the sync.
- No code changed under `animation/`, `routing/` or in `frame_service.clj` (docstrings only), so there are no contact sheets (rule 4).
- The output lifecycle code is unchanged: `output_runtime.clj` and `streaming_engine.clj` got docstring edits only. Only the walk test's own drain helper moved. Whether to run the 200-seed sweep is the integrator's call.
- Trailing `set!` lines: none in owned files.

## What's left

- K2-6, above.
- Consolidation 05 F9 (`output-errors/guarded`) and K2-2 (the frame profiler's always-zero effects time): tick path or an owner question, out of P0.
- `local-port` is still written twice (`streaming_engine_test.clj`, the walk). The two copies behave differently: one waits for the session, the other doesn't.

## Requests for other lanes

- **tooling, `scripts/callgraph.edn`:** delete the five `laser-show.profiling.jfr-profiler/…` entries from `:keep` (those vars are gone). Also delete the `:keep-regex` entry `"laser-show\\.idn\\.[a-z-]+/[A-Z][A-Z0-9_]*" "the IDN spec's constants stay, used or not (consolidation 12 § 10b)"`: every IDN constant left is used, and its reason now says the opposite of what P0 did.
