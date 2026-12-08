# 02: Thread, clock and runtime tests (test-pyramid review)

**Status:** Review (2026-12-08)   **Last verified against:** `8045f8f9` (origin/master; this branch adds only plan files)
Reviewer report, read-only. Every finding is *Read* unless it says *Ran*. CI seconds are from `test-results/ci-times/combined-sorted.tsv` (master run 48007269405). Paths are under `src/laser_show/` or `test/laser_show/` unless they say otherwise.

## 1. Summary

The unit suite takes about 189 s on CI, and the five backend namespaces account for about 88 s of it: `output-lifecycle-test` 36.5 s, the output walk 29.0 s, `streaming-engine-test` 9.8 s, `output-thumbnail-test` 6.4 s and `engine-wire-test` 6.2 s. Most of that is lifecycle work and should stay (C-1…C-11, races, drain). Four kinds of test pay for real time without needing it:

1. **Status decisions read through the status thread.** `output-runtime/engine-status` (`backend/output_runtime.clj:219`) is a pure `cond` over facts it reads from atoms, threads and `System/nanoTime`. `driver/sanitize-status` (`output/driver.clj:401`) is pure and public, but no unit test calls it. `se/poll-driver-status!` (`backend/streaming_engine.clj:629`) can be called with no thread at all. All three are tested only by starting engines and waiting for 250 ms status ticks: about 8 s across five tests.
2. **`^:const` timing constants that tests must wait out.** `REOPEN_MS` 1000, `STOP_JOIN_MS` 1000, `CLOSE_MS` 500 and `STUCK_MS` 1000 are inlined, so `with-redefs` can't shorten them. Every test of a retry, a stuck driver or a held send waits the full time: about 20 s of unit tests, plus the UI tests in § 4.
3. **A time parameter that exists but isn't used.** `discovery/scan` takes `:timeout-ms` and `rig-store/submit!` takes `delay-ms`, yet `slow-discoverer-times-out-test` (3.2 s) runs the 3 s default and `writer-keeps-only-the-newest-test` (1.2 s) runs the 500 ms default.
4. **Real-thread copies of rows a pure fn already covers.** `draw-fps-follows-the-scan-rate-test` repeats `update-stats`'s table. Link's deadband and gate tests repeat `beat-correction-test`, and `aligning?` has no direct test. The 6 fps rows of `config-repeats-within-250ms-test` are a property of `should-resend-config?`.

There is also one assertion that can't fail: the "at most 4 writes a second" windows (`output_lifecycle_test.clj:352-355`, `:405-408`) pass whatever the status dedupe does, because the status ticker runs at most 4 times a second anyway. The dedupe itself (`publish-status!`, `output_runtime.clj:300-308`) has no test.

Prior plans: tech-debt/06 (the streaming loop as `next-action`, plus a virtual-clock golden), tech-debt/08 (gamepad `poll-step`, the Link and djlink workers) and tech-debt/09 (`wait/until`, `holds-for`) are all **still open**: nothing of them is on master (`git log origin/master`). Where they already cover something, this report cites them instead of repeating it.

## 2. Findings

### F1. `throwing-status-is-ignored-test`: three status modes, each waited for over the status thread
`backend/output_lifecycle_test.clj:1038` · 2.26 s · *Read*
- **Problem:** the test streams a recording driver and waits for at least 3, then 2 more, then 2 more `:status` calls at 250 ms each, one batch per mode (throw an exception, throw a `StackOverflowError`, return a string). It checks that nothing changes and the failure is logged once. All of that is `se/poll-driver-status!`'s catch and its `status-warned?` flag (`streaming_engine.clj:629-646`), and that function needs only an engine map with `:session` and `:running?` set.
- **Action: convert.** NEW `streaming-engine-test/poll-driver-status-ignores-what-throws-test`. Build the engine with `se/create-driver-engine` (no `start!`), `reset!` its `:session` and `:running?`, and call `poll-driver-status!` three times per mode. Assert `(se/driver-status e)` is nil and the WARN was logged once. C-9's thread claim ("asked on the output-status thread") stays in F3's wiring test.
- **What would make it fail:** removing the `catch Throwable`, or logging every time. Both fail the new test as they fail the old one.
- **Severity:** Med.

### F2. `driver-status-error-and-warning-levels-test`: status rows read off a live engine
`output_lifecycle_test.clj:994` · 1.76 s · *Read*
- **Problem:** six `testing` blocks each `reset!` the driver's answer and wait for the next status tick. What they check is `engine-status`'s level cond (`output_runtime.clj:232`, `:236-238`): `:error` with and without a message, `:warning` with and without one, joined after a calibration skip, and `:purple`, which `sanitize-status` drops. Only "the core still streams while the status says error" is a runtime claim.
- **Action: convert, after S1.** A table on the pure status fn (S1). Keep one wiring row: `:error` reaches the status, and sends go on.
- **Severity:** Med.

### F3. `driver-status-is-sanitized-into-the-status-test`: the only test of `driver/sanitize-status`
`output_lifecycle_test.clj:942` · 2.51 s · *Read*
- **Problem:** the EDN-cleaning table (functions, atoms, NaN, sets, arrays and symbol keys dropped, strings cut to 200 characters, nesting cut to 4 levels) is checked only through a running engine, after a fixed `(Thread/sleep (* 3 STATUS_INTERVAL_MS))`, a 1 s rate window and a 500 ms window. No test in `output/driver_test.clj` calls `sanitize-status` or `cut-status-string` (`rg`).
- **Action: convert and shrink.**
  - NEW `output.driver-test/sanitize-status-keeps-plain-edn-test`, with this test's big `:info` map as its row, plus the `:level :purple` and blank-message rows from F2.
  - The lifecycle test keeps the C-9 parts: no `:status` call before a session, which is a direct `poll-driver-status!` call with `:session` nil and needs no 750 ms wait; the output-status thread; the driver's own loader; none after Stop. The rate window becomes "two more calls arrive" (`wait/until` from tech-debt/09), dropping the upper bound.
- **Saves:** about 1.7 s.
- **Severity:** Med.

### F4. The status write-rate windows can't fail, and the dedupe they name has no test

> **Verdict:** confirmed with corrections: the windows count only value changes, so they can never see the dedupe; the replacement test must write the status into app state between calls (verify-b.md)
`output_lifecycle_test.clj:350-355` (`status-reports-engines-and-errors-test`, 1.51 s) and `:402-408` (`status-carries-each-lasers-load-test`, 1.42 s) · *Read*
- **Problem:** each sleeps 1 s and asserts `<= 5` status writes. `publish-status!` runs on `scheduleWithFixedDelay` at 250 ms (`output_runtime.clj:314-316`), so a second never holds more than about 4 publishes. The bound holds even if the `(not= s current)` dedupe at `:305` is deleted. It would fail only if `STATUS_INTERVAL_MS` fell below about 200 ms or the ticker became fixed-rate with bursts. The second test's label says "a steady load writes nothing more", but it allows 5 writes. Meanwhile `publish-status!`'s dedupe is tested nowhere (`output_thumbnail_test.clj:305-318` calls it, but checks only "< 20 events").
- **Action: delete both windows, and convert.** NEW `output-lifecycle-test/status-is-published-only-when-it-changes-test`: redefine `output-runtime/status` to return a fixed value and call `#'output-runtime/publish-status!` twice with a recording `:dispatch`. Expect one event. Change the value and call again: a second event. Deleting `:305`'s check fails this test.
- **Saves:** about 2 s.
- **Severity:** should-fix (an assertion that can't fail).

### F5. `busy-open-says-in-use-test`: a message table run through REOPEN_MS retries
`output_lifecycle_test.clj:1072` · 7.12 s (the third-slowest unit test) · *Read*
- **Problem:** four rows start an engine each, to check `busy-message`'s text (`streaming_engine.clj:293-298`: a holder that is text, a missing holder, `42`, `"  "`). Then two more scenarios each wait out a `REOPEN_MS` = 1000 retry: the `:holder` row waits for the second open and then the third, and "busy then not" waits for the second open.
- **Action: convert and shrink.**
  - NEW `streaming-engine-test/busy-message-test`, a table on `#'se/busy-message` (the repo already reaches private vars this way, e.g. `#'se/frame-result`).
  - The lifecycle test keeps the ShowCtl row (busy → retried → streams → `:busy?` gone), the busy send, and busy then not busy.
- **Saves:** about 1.5 s now, and about 4 s more after S2.
- **Severity:** Med.

### F6. `slow-discoverer-times-out-test` waits the 3 s production timeout
`events/core_test.clj:998` · 3.20 s · *Read*
- **Problem:** the first scenario passes no `:timeout-ms`, so `discovery/scan` waits its `TIMEOUT_MS` (3 s, `output/discovery.clj:24`, `:164`) to assert "no answer within 3 s". The second scenario already passes `:timeout-ms 200`.
- **Action: shrink.** Pass `:timeout-ms 300` and expect "no answer within 0.3 s". The whole-seconds wording ("3 s") becomes a one-line table on the text: extract the formatter from `collect-result` (`discovery.clj:147-155`) as `(timeout-text ms)`, or keep one 1000 ms row.
- **Saves:** about 2.8 s.
- **Severity:** Med (quick win).

### F7. The rig writer's tests run the production 500 ms delay
`state/rig_store_test.clj:156` (`writer-keeps-only-the-newest-test`, 1.21 s), `:173` (`flush-writes-the-pending-document-test`, 0.60 s) · *Read*
- **Problem:** `rig-store/submit!` takes `delay-ms` (`state/rig_store.clj:270-271`), but these tests use the default 500 ms and then `Thread/sleep` 700 or 600 ms to show nothing more happens.
- **Action: shrink.** Pass `delay-ms 60`, assert `(<= 50 (- at last-submit))`, and make the windows 150 ms (`wait/holds-for` once tech-debt/09 P1 lands). One row keeps the default to pin `write-delay-ms`'s use, or a unit row asserts `(= 500 rig-store/write-delay-ms)`.
- **Saves:** about 1.4 s.
- **Severity:** Low (quick win).

### F8. `draw-fps-follows-the-scan-rate-test` repeats a pure table and a cheaper wiring test
`backend/engine_wire_test.clj:325` · 1.37 s · *Read*
- **Problem:** each of its two engines streams 40+ frames so the moving average converges. Both rows are already covered:
  - Both are `update-stats` rows in `streaming_engine_test.clj:129-155` (`stats-report-the-fps-the-projector-draws-test`: 25 fps scan-limited; 60 fps not).
  - The IDN driver's `:duration-us` reaching the stats is covered end to end by `output_lifecycle_test.clj:363` (`status-shows-the-fps-the-projector-draws-test`, 0.28 s: 1,001 samples at 25,000 pts/s, `:scan-limited?`, 24–26 fps).
- **Action: delete as redundant.**
- **Saves:** 1.4 s.
- **Severity:** Low.

### F9. `config-repeats-within-250ms-test`: the 6 fps rows are a property of `should-resend-config?`
`engine_wire_test.clj:102` · 2.18 s · *Read*
- **Problem:** three engines stream real frames (30 at 60 fps, 6 at 6 fps, 6 at 6 fps empty). The 6 fps rows check the look-ahead in `idn/driver.clj:72-77`: config goes out when the gap so far plus one frame interval reaches 200 ms. That reads `@(:last-config-ns session)` inside an otherwise pure comparison.
- **Action: convert two rows.**
  - Extract `(config-due? last-config-ns now-ns frame-interval-us)`. NEW `idn.driver-test/config-due-looks-one-frame-ahead-test`: at 60 and 6 fps, nil last, just under and at the edge.
  - Keep the 60 fps wire row: the fixture's violation check holds every frame to Stream §2.2, a real wire claim.
- **Saves:** about 1.7 s.
- **Severity:** Low.

### F10. Link's beat-check tests repeat `beat-correction-test`, and `aligning?` has no direct test
`input/link_test.clj:444` (1.13 s), `:460` (0.33 s), `:483` (0.91 s), `:556` (0.57 s) · *Read*
- **Problem:**
  - `:444`'s two rows (0.3 → 0.3, 0.8 → -0.2) are `beat-correction-test`'s rows (`:381-382`). Only "corrected once, the glide settles it" is an end-to-end claim.
  - `:460` (within the deadband: nothing) is `beat-correction-test`'s `:385-386`.
  - `:483` runs three socket sessions, each with a 300 ms sleep, to check the three gates of `link/aligning?` (`input/link.clj:147-155`, public, pure). `rg` finds no test of it.
  - `check-beat!` (`:248-262`) decides (`aligning?`, the latency look-ahead, the correction) and acts (query, dispatch) in one fn.
- **Action:**
  - NEW `link-test/aligning-needs-all-three-test`, a table on `aligning?`.
  - `:483` shrinks to one row (nothing asked of Carabiner).
  - `:444` keeps the 0.8 row only.
  - `:460` is deleted as redundant.
  - `the-latency-compensation-runs-the-beats-ahead-test` could become a pure row once the query time is a fn: `(query-at-us now-ns latency-ms)`.
  - `:556`'s 300 ms "no check yet" stays, as scheduling.
- **Saves:** about 1.6 s.
- **Severity:** Low.

### F11. `renders-once-per-tick-test` sleeps 5 ms between 180 ticks
`services/show_clock_test.clj:281` · 0.96 s · *Read*
- **Problem:** it calls `tick!` directly, which is good, but sleeps 5 ms per tick across 0, 1 and 4 engines so that the engines' threads run. The assertion counts renders, which happen only in `tick!`. The engines matter only for "an engine never renders" (c2).
- **Action: shrink.** 10 ticks per engine count, and wait until each engine has sent the tick's frame (its frame-signal `:tick`) instead of sleeping. That keeps c2's claim.
- **Saves:** about 0.8 s.
- **Severity:** Low.

### F12. The streaming loop's pacing tests: real-time windows over decisions tech-debt/06 makes pure
`backend/streaming_engine_test.clj`: `:374` (0.71 s), `:387` (0.72 s), `:399` (0.41 s), `:447` (1.54 s), `:501` (1.70 s) · *Read*
- **Problem:** each counts or measures sends in a 300–1,200 ms window. Their claims are rows of tech-debt/06 § 7.1 (`next-action`): own pace at `:fps`, no catch-up burst after the clock stops (row 1 and `next-deadline`), one attempt per keepalive while sends fail (row 9), and the keepalive gap by fps (`max-gap-ns`, already pure at `:433`). tech-debt/06 adds the pure tables and a virtual-clock golden but keeps these tests unchanged as P0 pins (06 § 8).
- **Action: shrink to wiring once 06 P1 has landed.** Keep `:447` as the one real-time wire check (Stream §2.2 and Hello §7.2 gaps on the wire). The others become one short run each (paced, not paced, failing), or rows of 06's `engine-golden-test`. Add this as a P4 step to tech-debt/06, not a new plan.
- **Saves:** about 2.5 s.
- **Severity:** Low. Blocked on 06.

### F13. Tests that wait out `^:const` timings (see S2)
*Read*

| Test | CI s | Waits |
|---|---|---|
| `streaming_engine_test.clj:749` `reopen-error-closes-and-reopens-test` | 2.10 | 2 × `REOPEN_MS` |
| `output_thumbnail_test.clj:186` `recovery-empty-or-unknown-test` | 1.03 | `REOPEN_MS` |
| `output_thumbnail_test.clj:327` `old-return-cannot-revive-a-retired-session-test` | 3.04 | 2 × `STOP_JOIN_MS`, `REOPEN_MS` |
| `output_thumbnail_test.clj:399` `a-stopped-run-s-late-outcome-isn-t-its-replacement-s-error-test` | 2.03 | 2–3 × `STOP_JOIN_MS` |
| `output_lifecycle_test.clj:744` `stuck-driver-shows-not-responding-test` | 1.68 | `STUCK_MS` |
| `output_lifecycle_test.clj:917` `stuck-open-shows-not-responding-test` | 1.51 | `STUCK_MS` |
| `output_lifecycle_test.clj:1146` `drain-during-a-slow-stop-closes-every-session-test` | 4.03 | `STOP_JOIN_MS` + 4 × `CLOSE_MS` |
| `output_lifecycle_test.clj:1072` (F5) | 7.12 | 3 × `REOPEN_MS` |

- All of these are lifecycle or race tests (C-4, C-5, C-8, stale run tokens) and should **keep** their shape. Only their waits are fixed.
- The thumbnail slot's token logic (`record-outcome!`'s swap fn, `streaming_engine.clj:245-257`) is a pure transition. tech-debt/06 P3 already plans `observe-examples-test` for it, so the race tests stay as wiring.
- **Severity:** Med, as S2.

### F14. The output walk: where its checks could call a pure core
`backend/output_runtime_walk_test.clj` · 28.97 s · *Read*
The lifecycle faults, the steps and the seeds stay as they are. Three checks copy src logic, and calling src instead would keep them from drifting:
- `b-cant-build` (`:412-416`) hard-codes the IDN bit-depth refusal. It could call `driver/projector-config` (pure, public: `output/driver.clj`; `driver_test.clj:186` checks its messages), so it can't drift if the message changes.
- `check-status` (`:568-585`) repeats `stuck?`'s arithmetic (`output_runtime.clj:197-202`) against its own `System/nanoTime`. Once S1 makes `stuck?` take `now-ns`, inv 5 calls it.
- `check-on`'s registry-versus-wanted comparison (`:491-524`) repeats `sync!`'s diff (`output_runtime.clj:163-176`). A pure `(sync-plan want have) → {:stale ids :fresh [[id fp]]}` lets inv 2 assert `(sync-plan want registry)` is empty after settling. The same fn gets a direct table: a fingerprint change restarts one projector, a renamed one restarts nothing. That table could replace parts of `host-edit-restarts-the-engine-test` and `zone-group-edit-restarts-nothing-test`, which are cheap at 0.17 s, so this is for correctness, not seconds.
- `check-sessions` and `b-check-dark-after-error` (`:528-547`, `:616-626`) are trace checks of C-2, C-3, C-4 and C-8, the same invariants as tech-debt/06 § 7.4 #3–5. Once 06's `step-invariants-test` exists, both should share one checker in `test_support/` (one copy of each invariant).
- **Severity:** Low. No seconds; drift.
- **Owner question, not a recommendation:** the default of 10 seeds costs about 2.9 s a seed. Fewer default seeds would save time, but that is a coverage call.

### F15. Tests that stay as they are
*Read*
These check threads, timing or OS behaviour, or are already pure-shelled:
- **Lifecycle tests.** `stop-during-start-leaves-nothing-streaming-test`, `start-during-stop-…`, `concurrent-event-cannot-lose-engines-test`, `slow-projector-does-not-delay-others-test`, `stop-all-signals-every-engine-first-test`, the `stop-does-not-wait-…` tests, the drain, interrupt and shutdown-hook tests, `blocking-close-does-not-hold-up-stop-test`, `stop-does-not-wait-for-a-blocking-open-test` (2.0 s: its 2 s open must outlast `STOP_JOIN_MS` + `CLOSE_MS` + 200 to prove the bound), `lsps-projector-streams-test`, `app-stop-closes-engines-test`.
- **`services/open_sweep_test.clj:139`** (2.88 s): already calls `tick!` with time as an argument. It costs CPU, not real time.
- **`input/djlink_test.clj:70`** (1.26 s): already split into pure `changes` plus one running check, and tech-debt/08 § 7.3 pins its golden. Optional: move "beats seen once" into the pure half.
- **`show_clock_test.clj:153`, `:182`, `:137`**: thread lifecycle and the c5 race.
- **`input/gamepad_test.clj`** (0.5 s): tech-debt/08 phase C makes `poll-step` pure.
- **Cheap already:** `integration.idn-hello-test` (0.01 s) and the cheap `output/`, `idn/`, `input/` and `app-startup-test` namespaces (each under 0.5 s in total).

### S1 (source). `engine-status` and `stuck?` read their facts in the middle of a decision
`backend/output_runtime.clj:197-245` · *Read*
- **Problem:** `engine-status` derefs `(:thread e)`, calls `se/get-stats`, `se/driver-status` and `se/busy?`, asks `Thread.isAlive` and `getState`, and through `stuck?` reads `System/nanoTime`, all inside its `cond`. So every status row needs a live engine. The one direct call (`output_lifecycle_test.clj:873`) needs a hand-made `Thread`.
- **Pure signature:**
  ```
  (projector-status {:errors {…} :id id :busy? b :stuck? b :thread-state :new|:alive|:ended|nil
                     :frames-sent n :draw-fps x :scan-limited? b :fit {…} :driver {:level :message :info}})
  ```
  returns the status map. Also `(stuck? stats now-ns)`, reading `:opening-since-ns` and `:last-attempt-ns`. The shell `engine-status [e errors id]` gathers the facts.
- **Tests that become unit tests:** F2, F5's status rows, the rows of `safety-error-shows-in-status-test` (0.77 s, which stays as the one wiring check that a `[:safety id]` report reaches the status) and `skipped-calibration-shows-as-a-warning-test` (0.76 s), the precedence between safety, stuck, error and the driver's level, and `a-thread-not-yet-started-is-starting-not-ended-test` without a Thread.
- **Coverage today:** no direct unit test of the precedence.
- **Constraints:** tech-debt/06 § 1 D4 defers folding the runtime atoms "after item 2.1 settles `engine-status`", and honest-status reserves `:reply` there (06 § 10). This extraction keeps the signature of `status` and is compatible with both.
- **Severity:** Med.

### S2 (source). The engine's and runtime's timings are `^:const`, so tests can't shorten them

> **Verdict:** confirmed with corrections: also `output_runtime.clj:378`, `STATUS_INTERVAL_MS` and the UI fixture at `projector_drivers_test.clj:560`; weigh dropping `^:const` + `with-redefs` over new `:or` fields (verify-b.md)
`backend/streaming_engine.clj:54` (`REOPEN_MS`), `:59` (`CLOSE_MS`), `:579` (`STOP_JOIN_MS`); `backend/output_runtime.clj:38` (`STATUS_INTERVAL_MS`), `:40` (`STUCK_MS`) · *Read*
- **Problem:** `^:const` values are inlined at compile time, so `with-redefs` can't touch them. Every retry, stuck or held-send test waits the production value. That is F13's table (about 22 s), plus the UI tests in § 4.
- **Fix:** keep the constants as the defaults and the documented contract values (C-5 names `STUCK_MS` = 1000). Give each one a field set once where the data is made, not an `or` at the use site (AGENTS.md § Defaults):
  - `create-driver-engine` gets `:reopen-ms :close-ms`, defaulted in its constructor as `:fps` is;
  - `stop-all!`'s join reads the engines' `:stop-join-ms`;
  - the runtime reads `STUCK_MS` from one `!runtime` field that `open!` sets.
  - `me/create-engine-for-projector` passes nothing, so the app is unchanged. A test fixture builds engines with 50–100 ms values.
  - One test per constant pins the default: `(= 1000 (:reopen-ms (se/create-driver-engine …)))`.
- **Must not change:** the walk keeps the production values. Its faults' 100–1,400 ms blocks are sized against them.
- **Cost:** tier 2 (path rule 4: engine lifecycle), so the integrator's 200-seed walk applies. It doesn't touch the safety stage.
- **Severity:** Med.
- **Overlap:** tech-debt/06 P1 moves this code. Do S2 as a 06 P1 follow-up or after it, not before.

### S3 (source). `idn/driver.clj:72` `should-resend-config?` derefs the session's atom inside a pure comparison
- **Fix:** `(config-due? last-config-ns now-ns frame-interval-us)` and a one-line shell (F9). Nothing in tech-debt/07 touches this.
- **Severity:** Low.

### S4 (source). `input/link.clj:248` `check-beat!` decides and acts in one fn
- **Problem:** it checks the gate (`aligning?`), computes the query time (latency look-ahead), computes the correction, and queries and dispatches.
- **Fix:** the query time becomes a pure fn (F10). The rest is already pure (`beat-correction`, `show-time/global-beats-at`). tech-debt/08 moves Link's worker (`owner/schedule!`) but not this decision; whichever plan lands second carries the fix.
- **Severity:** Low.

### S5 (source). `services/show_clock.clj:229` `tick!` takes `now-ns` but reads the wall clock three times
- **Problem:** `tick!` reads `System/currentTimeMillis` at `:239` (chase inputs), at `:276` (`me/engine-inputs`), and again in `vibe-step` (`:204`). One tick can therefore see three wall times, and tests can only bracket them: `show_clock_test.clj:411-413`, `:1435-1437`, and `:224` and `:1039` with `(- (System/currentTimeMillis) 60000)`.
- **Fix:** `tick!` reads `wall-ms` once and passes it on, or becomes `[now-ns wall-ms]` with the loop (`run-clock`, `:290-302`) reading both. Those tests then assert exact values.
- **Not a speed fix:** these tests are already fast. The gain is determinism, and one wall time per tick.
- **Overlap:** tech-debt/05 moves `!runtime` and performance-recording reshapes `tick!` (05 § 10), so coordinate there.
- **Severity:** Low.

## 3. Proposed changes

**Quick wins** (test-only unless noted; S effort, low risk):

| # | What | Files | Saves |
|---|---|---|---|
| Q1 | F6: `:timeout-ms 300` in the first scenario; a table on the timeout text (tiny `src` extract) | `events/core_test.clj`, `output/discovery.clj` | 2.8 s |
| Q2 | F7: pass `delay-ms` | `state/rig_store_test.clj` | 1.4 s |
| Q3 | F8: delete `draw-fps-follows-the-scan-rate-test` | `backend/engine_wire_test.clj` | 1.4 s |
| Q4 | F1: call `poll-driver-status!` directly | `backend/streaming_engine_test.clj`, `output_lifecycle_test.clj` | 2.2 s |
| Q5 | F3: `sanitize-status` table in `driver_test`; shrink the lifecycle test | `output/driver_test.clj`, `output_lifecycle_test.clj` | 1.7 s |
| Q6 | F4: delete both write windows; NEW dedupe test | `output_lifecycle_test.clj` | 2.0 s |
| Q7 | F5: `busy-message` table; keep three scenarios | `streaming_engine_test.clj`, `output_lifecycle_test.clj` | 1.5 s |
| Q8 | F10: `aligning?` table; drop the redundant Link rows | `input/link_test.clj` | 1.6 s |
| Q9 | F11: 10 ticks, then wait for the sends | `services/show_clock_test.clj` | 0.8 s |

**Medium refactors:**

| # | What | Files | Effort | Risk | Saves |
|---|---|---|---|---|---|
| M1 | S1: `projector-status` and `stuck? [stats now-ns]`, pure; F2 becomes a table; F14's inv 5 calls it | `backend/output_runtime.clj`, `output_lifecycle_test.clj`, walk | M | low (`status`'s output is unchanged, and the lifecycle tests pin it) | 1.5 s |
| M2 | S3 + F9: `config-due?` | `idn/driver.clj`, `idn/driver_test.clj`, `engine_wire_test.clj` | S | low | 1.7 s |
| M3 | `sync-plan [want have]`, pure, with a table; walk inv 2 calls it (F14) | `output_runtime.clj`, walk | S | low | 0 (drift) |

**Larger efforts:**

| # | What | Files | Effort | Risk | Saves |
|---|---|---|---|---|---|
| L1 | S2: engine and runtime timings as constructor fields; fixtures use 50–100 ms | `streaming_engine.clj`, `output_runtime.clj`, `multi_engine.clj` (no change), backend tests, UI fixtures | M–L | tier 2; the 200-seed walk; must not change the app's values | about 15 s unit, plus about 5 s UI (§ 4) |
| L2 | F12: after tech-debt/06 P1, the pacing tests shrink to wiring; F14's trace checkers shared with 06's step invariants | `streaming_engine_test.clj`, `test_support/` | M | blocked on 06 | 2.5 s |
| L3 | S5: one wall clock per tick | `services/show_clock.clj`, `show_clock_test.clj` | S–M | coordinate with tech-debt/05 and performance-recording | 0 (determinism) |

## 4. Order of work and dependencies

1. **Q1–Q9 first.** They are independent and mostly test-only, and none waits on another plan. Q2's windows and Q4/Q5's remaining waits use tech-debt/09 P1's `wait/until` and `holds-for` if that has landed; otherwise a local bounded poll, which 09 P5 later adopts.
2. **Then M1–M3.** M1 before L1, because the status table removes most of the reasons the stuck and busy tests need real engines, so L1 has fewer tests to retune.
3. **L1 and L2 ride with tech-debt/06.** 06 P1 rewrites `streaming-loop`, `open-session!` and the constants' readers. Put S2 into 06's shell work, or into a P4 after it, so the engine lifecycle is tier-2 reviewed once and the 200-seed walk runs once. 06's P0 golden and its virtual clock (`st-with-virtual-engine`) are the long-term home of F12's timing claims.
4. **Overlaps with this review's other perspectives:**
   - **04-impure-runtime-src:** S1–S5 are source findings in its area. If 04 reports the same fns, keep 04's signature and treat this report's F-findings as the tests that move.
   - **01-ui-tests:** L1 also shortens these UI tests:
     - `projector-drivers-test/not-responding-driver-shows-on-card-test` (3.38 s: `STUCK_MS`, `STOP_JOIN_MS`);
     - `/reopen-error-shows-the-drivers-message-then-recovers-test` (2.38 s: `REOPEN_MS`);
     - `/driver-status-shows-on-card-test` (2.06 s: status ticks);
     - `streaming-status-test` (rows pinned at `:99`).

     Converting their status text to `projectors_test`'s pure `output-status-text` and `card-status-text` rows (`views/tabs/projectors_test.clj:37`, `:56`) is 01's call. `status-bar-test/notice-goes-by-itself-after-6-s-test` (2.17 s) is a `:dispatch-later` timer, which belongs to 01 and 03.
   - **03-event-pipeline:** F6 sits in `events/core_test.clj`. `menu-system-handlers-test/try-again-superseded-by-an-autosave-still-quits-test` (1.11 s; a 600 ms "once" window at `:143` after a 500 ms write delay) is 03's, and is tech-debt/09 § 1.2's `holds-for` site (the line numbers have drifted since).
   - **tech-debt/08:** F10's Link rows and S4 touch `input/link.clj`, which 08 phase B reshapes. Land F10's test-only part first; S4 goes with 08.
   - **The safety stage:** nothing here edits it. `safety-error-shows-in-status-test` stays as the wiring check (F15 and S1).

### Top candidates by seconds saved

| Rank | Candidate | Tests | CI s now | Saves | Action |
|---|---|---|---|---|---|
| 1 | L1: timings as fields (S2) | F13's table, F5 | about 23 | about 15 (plus about 5 UI) | keep the shape, shorten the waits |
| 2 | Q4 + Q5 + Q6 + M1: the status fns as pure tables | F1–F4 | 9.4 | about 7.5 | convert, and shrink to wiring |
| 3 | Q1: discovery timeout | F6 | 3.2 | 2.8 | shrink |
| 4 | L2: pacing tests after tech-debt/06 | F12 | 5.1 | 2.5 | shrink to wiring |
| 5 | M2: `config-due?` | F9 | 2.2 | 1.7 | convert two rows |
| 6 | Q8: Link `aligning?` and redundant rows | F10 | 2.9 | 1.6 | convert or delete |
| 7 | Q7: `busy-message` table | F5 | 7.1 | 1.5 (before L1) | convert |
| 8 | Q2: rig writer delay | F7 | 1.8 | 1.4 | shrink |
| 9 | Q3: draw-fps duplicate | F8 | 1.4 | 1.4 | delete |
| 10 | Q9: renders once per tick | F11 | 1.0 | 0.8 | shrink |

Together they save about 35 s of the unit suite's 189 s, without touching the walk, the safety stage or any lifecycle assertion.
