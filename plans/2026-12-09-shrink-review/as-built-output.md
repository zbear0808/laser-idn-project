# Shrink review, lane L1 output: as built

**Branch:** `shrink-review/output` (base `shrink-review/review` @ 64895ef6)   **Date:** 2026-12-11

## Commits

| Commit | Item | Subject |
|---|---|---|
| d444f398 | 1 (04 F1, Q1a) | refactor(idn): delete application-layer fragmentation |
| a66d7024 | 2 (05 L2) | fix(output): keep add-on drivers registered across a dev reload |
| 2ed66f8a | 3 (04 F5, 01 F5) | refactor(output): discovery/scan reads TIMEOUT_MS, not an :or default |
| 78568ccd | 4 (04 F4) | build(kondo): triggers/ joins the pure-code group |
| 034e4d04 | 5 (01 F2) | docs(idn): trim the docstring blocks that restate arg names |
| 069386bb | deslop | refactor: deslop shrink-review/output |

Lines: `git diff --stat 64895ef6..HEAD -- src test dev`: 14 files, **+85 −858**. That's src −329 net (fragmentation.clj 280) and test −448 net.

## What changed

1. **Fragmentation deleted.** `idn/fragmentation.clj`; in `idn/driver.clj` the require, `DEFAULT_TARGET_MTU`, `:target-mtu`/`:fragmentation-enabled?` in `open`, `describe`'s "fragmentation=" (it now reads `host:port service s channel c (config)`), `wire-duration-us`'s branch, and `create-idn-stream-packets`' branch; in `output/driver.clj` the two IDN config keys and `frame-limit`'s `when-not`, plus its docstring clause; the kondo alias; `docs/OUTPUT_DRIVERS.md` C-12's "unless it fragments"; `dev/output_watch.clj`'s "a fragmented one once"; `stream.clj`'s CCLF line. Tests: `fragmentation_test.clj`, `wire_property_test`'s fragmented walk and its ns-docstring paragraph, `reproduction_test`'s "IDN Fragmentation" block and two requires, the keys in `idn/driver_test`, `output/driver_test` (and the `assoc :fragmentation-enabled? true` case) and `test_support/engines.clj`. `stream/CHUNK_TYPE_FRAME_SAMPLES_*` and `streaming_engine`'s `:fragments-sent` stay. No `test-resources/idn-reference/` file, `reference_test` literal or mock-receiver pin changed.
   - **Deviation:** `output_watch_test`'s fragmented-frame test also covered `frame-stats` on two unfragmented frames. I kept it, renamed to `frame-stats-counts-each-frame-once-test`, with the 300-point middle frame sent as one unfragmented message (it fits). Same expected stats.
2. **`!drivers` is a `defonce`.** With a `defonce`, the built-ins' `register!` would throw "already taken" on a reload. So the built-ins now go in by id through `(swap! !drivers assoc id (valid! d))`, and `register!` and that line share a private `valid!`. `register!` still refuses a taken id, and `idn-driver-is-registered-test` is unchanged and green. **Red first:** `reload-keeps-addon-drivers-test` failed on the plain `def` (`:test/stream` read nil after `(require … :reload)`), then passed.
3. **`discovery/scan`:** no caller passes `:timeout-ms` (the handler sends only `:broadcast-address`), so `scan` reads `TIMEOUT_MS` and the `:or` is gone. The duplicate `DEFAULT_TARGET_MTU` went in item 1.
4. **kondo:** `triggers` is added to `pure-code`. `src test scripts` lint clean. A throwaway probe in `triggers/` that required `state.core` linted as an error.
5. **01 F2:** I trimmed `stream/frame->packet(-with-config)` and, in `hello.clj`, `send-scan-request`, `send-service-map-request`, `wrap-channel-message` and `filter-laser-services`. The ranges, units, defaults and the cut stay. The remaining `- x:` lines in `hello.clj` carry ranges or describe returned maps. I left them, since tech-debt/07 P1 also edits that file. `output/` had no such blocks.

## Tests run (focused, all green)

- `idn.driver-test`, `output.driver-test`, `idn.wire-property-test`, `services.reproduction-test`, `idn.reference-test`, `idn.encoder-wire-test`, `backend.idn-stream-test`, `comments-test`: 61 tests, 0 failures.
- `backend.engine-wire-test`, `multi-engine-test`, `output-lifecycle-test`, `streaming-engine-test`, `output.addons-test` (the users of `test_support/engines`): 175 tests, 0 failures.
- `output.driver-test`, `addons-test`, `lsps-test` after item 2: 61 tests, 0 failures. `output.discovery-test`: green. `idn.hello-test`, `comments-test`, `encoder-wire-test`, `reference-test` after item 5: 26 tests, 0 failures.
- `:dev` `output-watch-test`: green alone. `backend.output-runtime-walk-test` at its default seeds: green.
- kondo `src test scripts --parallel --fail-level warning`: 0/0. The reflection check passes.

## Noticed, not mine

- When `output-runtime-walk-test` and `output-watch-test` run in one JVM (walk first), `watch-runs-only-in-test-mode-test` fails with "The app is streaming": the walk leaves streaming state behind. `output-watch-test` passes alone, and my diff touches neither the walk nor `refusal`. Not checked on the base.
- AGENTS.md's directory table still says `idn/` has "fragmentation" (a request to the integrator).

## Left

- Integrator: `IDN_FUZZ_SEEDS=200` (`wire-property-test`) and `OUTPUT_WALK_SEEDS=200 … output-runtime-walk-test` on the merged tree.
