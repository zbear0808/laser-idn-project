# Review, wave 1, L1 output

Reviewer, read-only. Tree: `shrink-review/integration` @ fff2803a. Scope: L1 (`idn/**`, `output/**`, `test_support/engines.clj`, their tests, `dev/laser_show/output_watch.clj`), as `origin/master...HEAD` shows it.

## Findings

### B1 (blocker): `discovery/scan` ignores the `:timeout-ms` the scan tests pass. `slow-discoverer-times-out-test` fails. *Ran*

`src/laser_show/output/discovery.clj:170-178` (2ed66f8a). The as-built note says "no caller passes `:timeout-ms`". The app's handler doesn't (`events/handlers/projector.clj:97`). But `effect-projectors-scan` (`events/core.clj:430`) passes its whole request on, and `test/laser_show/events/core_test.clj`'s `scan!` (lines 886-897) sends `:timeout-ms 200` (lines 1009, 1016) and `100` (line 1033) through it. That test seam came in with 89f72322 and is in the lane's base. `scan` now always waits `TIMEOUT_MS`, 3000 ms.

`clj -M:mac-arm:test -n laser-show.events.core-test` gives 2 failures in `slow-discoverer-times-out-test`:
- line 1007: the warnings read "no answer within 3 s", not 0.2 s;
- line 1015: IDN's 1 s answer now beats the deadline, so the expected "IDN: no answer within 0.2 s" warning is missing.

`all-discoverers-fail-gives-scan-failed-test` still passes, but it takes 3 s, not 0.1 s. CI's unit suite would go red.

**Fix:** revert 2ed66f8a. The `:or` was a real parameter, and it is the tests' seam. Or, to keep to the "no `or` default" rule: make `:timeout-ms` a required key of `scan`, and give it once where the request is made (`:projectors/scan {… :timeout-ms discovery/TIMEOUT_MS}` at `projector.clj:97`, which is L2's file, plus its handler test). Then put back the `{:timeout-ms :broadcast-address …}` docstring.

### N1 (nit): the reload test passes trivially if its fixture stops registering `:test/stream`. *Read*

`test/laser_show/output/driver_test.clj:287-293`. `(identical? mine (lookup …))` is also true when both are nil. Add `(is (some? mine))` before the reload. It did fail on the plain `def`, because the `:each` fixture registers it, so this is only hardening.

## Checked, fine

- **Fragmentation:** no reachable reference is left. `rg -i "fragment|target-mtu|TARGET_MTU"` over src, test, dev, docs, scripts, .clj-kondo and test-resources finds only `streaming_engine`'s `:fragments-sent` (kept by plan), an LSPS hint about IP fragmenting, and the oracle README (unchanged). Kondo is clean on the L1 paths. The unfragmented `create-idn-stream-packets`, `wire-duration-us` and `frame-limit` branches are the same code as before, so no wire byte changes. `describe`'s text change is a named deletion. No saved file carried these keys (they were built in `projector-config`). The `reference_test`, `test-resources/idn-reference/` and mock-receiver pin are untouched.
- **`defonce` and built-ins:** a `require :reload` keeps the add-on entries, and re-asserts `:idn` and `:lsps` through `valid!`, the same validation `register!` ran. `register!` still refuses a taken id through `swap-vals!`, and `idn-driver-is-registered-test` is unchanged. driver.clj has no defrecord or protocol, so a reload strands no instance. `addons/unload-all!` walks `registered` and `unregister!`s each `::driver/addon` entry, unchanged, so stop!, then start still reloads add-ons. `dev/reload` uses `require :reload`, not tools.namespace, so `defonce` holds.
- **`output_watch_test`:** the renamed test sends 300 points unfragmented. That is under the one-message limit, so the expected stats are the same.
- **Docstring trims:** `frame->packet(-with-config)` and `hello` keep the ranges, units, defaults and the cut, and the docstrings match the code.

VERDICT: fix first (B1)
