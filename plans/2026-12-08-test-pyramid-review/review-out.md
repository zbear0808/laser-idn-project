# Review: lane `out` (fc4caa0a..test-pyramid/out @ b04bd484)

Reviewer, tier 2 (engine lifecycle). Read the whole diff (src, tests, as-built-out.md). I ran `output-runtime-test`, `idn.driver-test` and `output.driver-test` on the integration tree, which contains `test-pyramid/out` (28 tests, 240 assertions, 0 failures), and kondo on the six touched backend and idn files (0 errors, 0 warnings).

## Tier 2 checks

- **Dropping `^:const`:** *Read*. All five values are unchanged (1000, 500, 1000, 250, 1000), and `timings-are-the-contracts-test` pins them. Every read site still compiles to a primitive or a cast:
  - `ms->nanos` is `^long [^long ms]`, so an Object arg is long-cast.
  - `join-within` and `await-termination` already do `(long ms)`.
  - `.scheduleWithFixedDelay` gets `(long …)`.
  - The `recur` into `run-engine`'s primitive `wait-ms` loop gets `(long REOPEN_MS)`.

  Without `^:const` the var is read on each call, so `with-redefs` reaches the engine threads. Production behaviour is the same. `CONFIG_RESEND_INTERVAL_MS` stays `^:const` and is untouched.
- **The walk:** *Read*. `output_runtime_walk_test.clj` is not in the diff. Inv 5 still reads `output-runtime/STUCK_MS` directly, which is the right independent oracle.
- **The safety stage:** *Read*. The diff doesn't touch `multi_engine.clj`, `safety.clj` or `frame_rules.clj`, and `streaming_engine.clj`'s hunks are only the three defs and the `recur`. The sanitize call is untouched.
- **`config-due?` against `should-resend-config?`:** *Read and Ran*. They are the same expression:
  - `last-config-ns` is dereffed at the call site instead of inside.
  - `(:frame-interval-us session)` is long-cast by the `^long` param, as the old `(long …)` did.
  - It's still `>=` and still `ms->nanos 200`.
  - The prim interface went from OLO to OLLO, so nothing new is boxed.

  Without the look-ahead, the test's 183.334 ms, 33.334 ms and 166.666 ms rows go red, and so does `>=`→`>` (exactly 200.000 ms).
- **`projector-status` against the old `engine-status`:** *Read*. Each branch maps one to one:
  - **The thread:** `:alive` ⇔ non-nil and `isAlive`, and `:ended` ⇔ non-nil, not alive and not NEW. These are the old `(and thread (.isAlive thread) …)` and `(and thread (not alive) (not= NEW))`.
  - **`busy?` and `running?`** are now always read, but both are plain atom derefs.
  - **One stats snapshot** where the old code read stats twice (once inside `stuck?`). That is more consistent, not less.
  - **`now-ns`** is `System/nanoTime`, as before.

  `status`'s output is unchanged for every status.

## Findings

1. **nit: `projector-status-picks-the-first-that-holds-test` leaves two precedence pairs untested.** `output_runtime_test.clj:87-89` checks `:ended` only with 120 frames sent and checks no driver `:error` together with `:ended`. So swapping the `(= :ended thread)` and `(zero? frames-sent)` branches in `output_runtime.clj` `projector-status`, or the driver-`:error` and `:ended` branches, passes every test. Fix: add two rows. `(merge (with-stats {:frames-sent 0}) {:thread :ended})` should give "The streaming thread ended". `(streamed {:thread :ended :driver-status {:level :error :message "x"}})` should give `{:state :error :error "x"}`. *Read*
2. **nit: the new private `thread-state` has no test, and reads the thread twice.** In `output_runtime.clj` `thread-state`, nothing pins the NEW-is-not-ended rule: making nil or `:new` map to `:ended` would pass, because the unit rows feed keywords and the lifecycle tests never reach an ended thread. This was a gap before the lane too. Separately, the `isAlive`-then-`getState` pair is the same race the old code had. A single `(.getState thread)` read (NEW → `:new`, TERMINATED → `:ended`, else `:alive`) is atomic and simpler. Fix: that rewrite, plus a four-row table on real Threads: nil, unstarted, parked, joined. *Read*
3. **nit: two shortened windows could flake on a loaded CI machine.**
   - **`busy-open-says-in-use-test` "busy-then" (`output_lifecycle_test.clj` ~985-995):** with `REOPEN_MS` 200, the `:busy?` status lasts only about 200 ms before open 1's non-busy error replaces it (it was about 1 s), and `wait-for! :busy?` must sample inside that window.
   - **`stuck-open-shows-not-responding-test`:** `(= :starting …)` straight after `opening-since` is seen needs the 300 ms open still blocked.

   Both are fine on an idle machine and fail only on a stall over 200 ms. Fix if they ever go red: gate open 1 on a promise in busy-then, and block the stuck open with a promise released after the `:starting` check. *Read*

## Deleted or weakened assertions: is each rule held?

| Removed | Now held by | Holds? |
|---|---|---|
| `throwing-status-is-ignored-test` | `poll-driver-status-ignores-what-throws-test` (catch Throwable, warns once, clears the status, no engine error) plus `projector-status`'s nil-driver rows | yes |
| sanitized test: the info matrix, EDN, "not asked before a session", the 2–6 calls a second | `sanitize-status-keeps-plain-edn-test`; `poll-driver-status-asks-only-a-running-session-test`; the shrunk test's "two calls take ≥ 200 ms" with `wait-for` 2000 and the value pin | yes |
| busy rows 42 and `"  "` | `busy-message-test`, which goes through `#'se/busy-message`, the same fn the open path uses | yes |
| the 1 s write windows (two tests) | `status-is-published-only-when-it-changes-test` (red without `not=`). The runtime is idle in that test (no submit), so the ticker can't race the manual publishes, and the fixture's `drain!`/`open!` clears the patched `:dispatch` | yes. The windows could never fail |
| engine-wire 6 fps rows, lit and empty | `config-due-looks-one-frame-ahead-test`, plus `idn.driver-test` timeline B (the real driver, ctx `:fps 20/3`, lit and empty: red without the look-ahead), plus `streaming-engine-test:444,557` (the engine's `:fps` reaches ctx) | yes, through those two links. Only the end-to-end 6 fps run is gone |
| `draw-fps-follows-the-scan-rate-test` | `stats-report-the-fps-the-projector-draws-test` (rows) plus `status-shows-the-fps-the-projector-draws-test` (end to end at 25 fps) | yes |
| levels-test rows and `skipped-calibration-…` | `projector-status-joins-the-warnings-test` and `-picks-the-first-that-holds-test`; `sanitize-status`'s `:purple` → nil | yes, apart from the two precedence pairs in finding 1 |
| `stuck-open`'s end-to-end "not responding" | the `stuck?` `opening-since` rows, plus the shrunk test's set-and-cleared wiring, plus `stuck-driver-shows-not-responding-test`'s observe → `stuck?` → status path | yes |

The shortened timing tests keep their shape, and each still proves its bound:
- `stop-does-not-wait-for-a-blocking-open-test`'s `[[:open]]` check fails if Stop waited for the open, whatever the timing.
- In the drain test, a `drain!` of 400 ms is still less than a Stop of about 900 ms.
- The reopen test's bound reads the var (150 < ms < 1300).

## Rules

- **Comments:** none added. The `;` in the diff are inside testing strings.
- **`or` defaults:** none new. `(or opening-since-ns last-attempt-ns)` predates the lane, and `stuck?`'s docstring names the fallback chain.
- **Type hints:** present at interop.
- **Docstrings:** only on public vars (`projector-status`, `stuck?`, `config-due?`).
- **Stale closures and event shapes:** no risk. The UI test's `stop-returns-within-ms` became a fn, so it reads the redefined values.
- **Session or runtime state:** no new state.
- **UI checks:** interaction checks stay inside `ui/wait-for!`.

Verdict: ship
