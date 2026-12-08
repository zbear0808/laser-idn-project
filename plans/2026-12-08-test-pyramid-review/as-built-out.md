# As built: lane `out` (output runtime and drivers)

**Branch:** `test-pyramid/out`, base `test-pyramid-review/review` @ `fc4caa0a`. Plan: `10-build.md` § 4 `out`.

## Commits

| Commit | Subject |
|---|---|
| `93143ab8` | output: sanitize-status's rules as a direct table, with the 64-entry cap |
| `e6e131a4` | backend: poll-driver-status! and busy-message called directly |
| `57cff740` | backend: publish-status!'s dedupe tested; the write-rate windows go |
| `11e177c3` | idn: config-due?, the configuration's look-ahead, as a pure fn |
| `bfeffbf2` | backend: projector-status, a pure fn over an engine's observation |
| `1c0862b0` | backend: the engine's timings are plain vars, so tests shorten them |
| `3f6ddc8e` | refactor: deslop test-pyramid/out |

## Source changes (no behaviour change)

- `backend/output_runtime.clj`: NEW public `projector-status [observation errors id now-ns]` and `stuck? [observation now-ns]`; private `thread-state` (`:none|:new|:alive|:ended`) and `observe`; `engine-status` reads the engine and calls `projector-status`. `status`'s output is unchanged.
- `idn/driver.clj`: NEW public `config-due? [last-config-ns now-ns frame-interval-us]` (prim-hinted like the fn it replaced, so it boxes nothing new per frame); `should-resend-config?` is gone and `send-frame!` calls `config-due?`.
- `REOPEN_MS`, `CLOSE_MS`, `STOP_JOIN_MS` (`streaming_engine.clj`), `STATUS_INTERVAL_MS`, `STUCK_MS` (`output_runtime.clj`): no longer `^:const`, with `(long …)` at `.scheduleWithFixedDelay` and `run-engine`'s `recur`. `output_runtime.clj:378` (`await-termination … se/CLOSE_MS`) now reads the var. The values are unchanged.
- I didn't touch the sanitize call, `multi_engine.clj` or the walk's faults.

## Tests: added, converted, shrunk, deleted

Seconds: CI Linux before (`combined-sorted.tsv`), then local (macOS arm, four other lanes running) before and after.

| Test | CI before | local before | local after | What happened |
|---|---|---|---|---|
| NEW `output.driver-test/sanitize-status-keeps-plain-edn-test` | – | – | ~0 | The table: non-maps, levels, blank or long messages, the old info matrix, EDN round trip, `MAX_STATUS_ENTRIES` on vectors, nested maps and `:info` |
| NEW `streaming-engine-test/busy-message-test` | – | – | 0.001 | Six rows, including 42, blank, trimmed and cut holders |
| NEW `…/poll-driver-status-asks-only-a-running-session-test` | – | – | 0.004 | No session or not running means not asked; the calling thread, the driver's loader, sanitized; cleared once stopped |
| NEW `…/poll-driver-status-ignores-what-throws-test` | – | – | 0.003 | ex-info, Error and a string each give nil and clear the last status; warned once; no engine error |
| NEW `output-lifecycle-test/status-is-published-only-when-it-changes-test` | – | – | 0.006 | verify-b's recipe, with `events/write-state!` between publishes |
| NEW `idn.driver-test/config-due-looks-one-frame-ahead-test` | – | – | ~0 | 60 and 6 fps, the edge and 1 ns under it, the first frame, a stall |
| NEW `laser-show.backend.output-runtime-test` (5 vars) | – | – | 0.007 | `timings-are-the-contracts-test` pins all five values; tables for `stuck?`, precedence, warnings and load |
| `throwing-status-is-ignored-test` | 2.263 | 2.334 | deleted | |
| `driver-status-is-sanitized-into-the-status-test` | 2.514 | 2.577 | 1.309 | Shrunk to C-9 wiring |
| `busy-open-says-in-use-test` | 7.116 | 7.172 | 0.724 | Rows for 42 and blank dropped; `REOPEN_MS` 200 |
| `status-reports-engines-and-errors-test` | 1.506 | 1.298 | 0.534 | 1 s window deleted |
| `status-carries-each-lasers-load-test` | 1.417 | 1.588 | 0.344 | 1 s window deleted |
| `engine-wire-test/config-repeats-within-250ms-test` | 2.181 | 2.204 | 0.503 | Two 6 fps rows dropped |
| `engine-wire-test/draw-fps-follows-the-scan-rate-test` | 1.369 | 1.392 | deleted | |
| `driver-status-error-and-warning-levels-test` | 1.762 | 1.816 | 0.631 | Shrunk to `:warning` and `:error` wiring |
| `skipped-calibration-shows-as-a-warning-test` | 0.761 | 0.781 | deleted | |
| `stuck-open-shows-not-responding-test` | 1.513 | 1.543 | 0.331 | No `STUCK_MS` wait; `:opening-since-ns` wiring added |
| `stuck-driver-shows-not-responding-test` | 1.683 | 1.694 | 1.201 | `STUCK_MS` 200, block 1000 |
| `blocking-close-does-not-hold-up-stop-test` | 0.817 | 0.836 | 0.483 | `CLOSE_MS` 150 |
| `stop-does-not-wait-for-a-blocking-open-test` | 2.006 | 2.020 | 1.017 | `STOP_JOIN_MS` 300, `CLOSE_MS` 150, open blocks 1000 |
| `drain-during-a-slow-stop-closes-every-session-test` | 4.029 | 4.102 | 1.655 | 300/150; sends 800, close 300, `drain!` 400 |
| `streaming-engine-test/reopen-error-closes-and-reopens-test` | 2.100 | 2.108 | 0.724 | `REOPEN_MS` 300 |
| thumbnail `recovery-empty-or-unknown-test` | 1.032 | 1.049 | 0.248 | Fixture: `REOPEN_MS` 200, `STOP_JOIN_MS` 300 |
| thumbnail `old-return-cannot-revive-a-retired-session-test` | 3.039 | 3.072 | 0.872 | Same fixture |
| thumbnail `a-stopped-run-s-late-outcome-…-test` | 2.030 | 2.053 | 0.657 | Same fixture |
| UI `not-responding-driver-shows-on-card-test` | 3.375 | – | 2.057 | `STUCK_MS` 200, `STOP_JOIN_MS` 300, `CLOSE_MS` 150; `stop-returns-within-ms` is a fn |
| UI `reopen-error-shows-the-drivers-message-then-recovers-test` | 2.382 | – | 1.744 | `REOPEN_MS` 200 |

**Unit totals:** these tests took 39.1 s in CI and take ~11.2 s locally now, about 28 s saved. UI: 5.8 s → 3.8 s (local after, on a loaded Mac).

### Where each deleted or shrunk assertion now lives (the src change that fails it)

- **`throwing-status-is-ignored-test`:** `poll-driver-status-ignores-what-throws-test`. Fails if `poll-driver-status!` loses its `catch Throwable`, logs every time (checked by mutation) or keeps the old status after a throw. The status showing nothing is `projector-status-joins-the-warnings-test`'s nil-driver rows.
- **Sanitized test, the info matrix and the EDN round trip:** `sanitize-status-keeps-plain-edn-test`. Fails if `plain-entries` loses its `take` (checked by mutation), or if the depth, string-cut or key rules change.
  - "Not asked before a session": `poll-driver-status-asks-only-a-running-session-test`. Fails without the `session` gate (mutation).
  - The upper bound of "2–6 calls in 1 s" is now "two more calls take ≥ `STATUS_INTERVAL_MS` − 50 ms" in the same test, plus the value pin.
- **busy rows 42 and `"  "`:** `busy-message-test`. Fails if `busy-message` drops its `string?` or `blank?` check.
- **The write-rate windows:** `status-is-published-only-when-it-changes-test`. Fails without `publish-status!`'s `not=` (mutation). The windows themselves could never fail (verify-b).
- **The 6 fps wire rows:** `config-due-looks-one-frame-ahead-test`. Fails without the frame-interval look-ahead (mutation: 3 rows). The lit/empty split was never part of the rule; `config-at-most-250-ms-apart-test` timeline B still checks both.
- **`draw-fps-follows…`:** `stats-report-the-fps-the-projector-draws-test` (`update-stats`'s rows) and `status-shows-the-fps-the-projector-draws-test` (end to end).
- **The levels test's rows** (calibration join, `:error` and `:warning` without a message, `:ok`, `:purple`) **and `skipped-calibration…`:** `projector-status-joins-the-warnings-test` and `projector-status-picks-the-first-that-holds-test`. They fail if the `cond` order, the fallback texts or the `"; "` join change. Purple being dropped is `sanitize-status`'s `{:level :purple}` → nil row.
- **`stuck-open…`'s `STUCK_MS` wait:** `stuck-needs-a-running-live-engine-past-stuck-ms-test`, the opening-since rows. They fail if `stuck?` stops reading `:opening-since-ns` (mutation: 2 rows). That `open-session!` sets the field and clears it is now wired in the shrunk test (verify-b correction 4). It fails without `open-session!`'s `swap! … :opening-since-ns`.
- **Kept unchanged** (verify-b): busy-send and busy-then, the only check that `report-error!` clears `:busy?`; `safety-error-shows-in-status-test`.

## Runs

- **On the old code first:** the six focused namespaces, 115 tests, 0 failures; the walk at default seeds, 0 failures.
- **After every commit:** the namespaces it touched.
- **Final:**
  - Backend lifecycle, thumbnail, streaming, output-runtime and wire namespaces: 100 tests, 0 failures.
  - The walk plus `output.driver-test` and `idn.driver-test`: 0 failures.
  - `multi-engine`, `idn-stream`, `wire-property`, `lsps`, `api`, `addons`, `output-errors`: 116 tests, 0 failures.
  - `projector-drivers-test` UI, headless: 19 tests, 0 failures.
  - `comments-test` and `docs-test`: green.
- **Checks:** kondo on `src test scripts` at `--fail-level warning` found 0 errors and 0 warnings. `clj -M:mac-arm:reflection` passed, with the baseline unchanged.
- **Red runs:** none needed, as no commit changes behaviour. Each new test was instead mutation-checked in a REPL: the src was broken, the test went red, then the src was restored (as cited above).

## Deviations

- **Walk inv 5 (02 F14) not changed to call `stuck?`:** it is an independent oracle of what the status claims. Calling `stuck?` would hide a bug in `stuck?`, and the lane is "no fault changes".
- **`status-carries-each-lasers-load-test` kept as wiring** (the frame's `:fit` reaching stats), not converted; its load rows are also in `projector-status-carries-the-load-test`. Without the 1 s window it is 0.34 s.
- **`STATUS_INTERVAL_MS` isn't shortened in any test:** the ticker is made once per runtime, so rebinding it would only reach a fresh runtime. It is pinned and read at runtime.
- **Beyond the plan's F13 list,** `blocking-close-does-not-hold-up-stop-test` and `stop-does-not-wait-for-a-blocking-open-test` are shortened too. They keep their shape, and each bound is still proved: the open outlasts `STOP_JOIN_MS` + `CLOSE_MS` + 200.
- **`(clojure.test/run-tests)` in the REPL** saw a config-gap violation from `^:timing slow-projector-rate-test`, whose provider takes 250 ms per frame. The test runner excludes that test. It wasn't run here (no `^:timing` while lanes run), and `config-due?` is the same rule as before.

## Left for the integrator

- `OUTPUT_WALK_SEEDS=200 clj -M:<platform>:test -n laser-show.backend.output-runtime-walk-test` (tier 2).
- The full unit, UI and timing suites on the merged tree. `failing-open-is-reported-and-retried-test` (`^:timing`) still runs at the production `REOPEN_MS`.
