# 04 Impure runtime source: output, input, services

**Status:** Review (2026-12-08), read-only. **Read at:** `078d162f` (base `8045f8f9`). **Scope:** `src/laser_show/{backend,services,output,idn,input,djlink,rekordbox,common,profiling}/**`.
CI seconds are from `test-results/ci-times/combined-sorted.tsv` (run 48007269405). *Read* means read at this commit; *Ran* means run here. The call graph was built once (`clj -M:callgraph graph --out /tmp/cg-pyr04`, *Ran*) and queried with `callers --depth 1`.

## 1. Summary

- The output runtime's **status** is the main finding (§2 F1). `output-runtime/engine-status` (`backend/output_runtime.clj:219-245`) works out a projector's status. It also reads five engine atoms, a `Thread`'s state and `System/nanoTime` (through `stuck?`, `:197-202`). So each rule of the status table is tested by starting real engines against the fake DAC and polling `dac/wait-for!`: 12 tests, **≈ 21.9 s of the unit suite's ~189 s** (`output_lifecycle_test.clj:324-480`, `:744`, `:917-1112`). If `engine-status` took an observation value and `now-ns`, most of those assertions would become microsecond unit tests. About 12 s comes back, and a wiring check stays for each thread behaviour.
- The same tests are the only callers of three pure functions with no unit test: `driver/sanitize-status` (`output/driver.clj:401`), `streaming-engine/busy-message` (`backend/streaming_engine.clj:293`) and `poll-driver-status!`'s log-once catch (`:629-647`). The 7.1 s `busy-open-says-in-use-test` tests a string function through REOPEN_MS waits. These are quick wins (F2, F3).
- **Earlier plans that are still open, re-verified here.** tech-debt/06 (the streaming loop as pure steps), 07 (Hello's codec apart from its sockets) and 08 (device sessions, the gamepad's `poll-step`) are *Proposed*, with "Nothing yet" as built. None of their NEW files exist (`backend/engine_step.clj`, `idn/udp.clj`, `input/owner.clj`, `services/ticks.clj`; `ls`, *Ran*). Their findings stand, at new line numbers (F4, F12). This report doesn't repeat them; it names what each would unlock in the test pyramid.
- **New, smaller findings:**
  - Link's beat check decides on a read of `state.core`, `show-time/!runtime` and the clock (F5).
  - Discovery's 3 s timeout is real time in a test, only for its message text (F6).
  - `generate-frames-by-zone` has a 2-arity that reads app state, the input store and show time, and no src caller uses it (F7).
  - The show clock reads the wall clock three times per tick (F8).
  - One wire test repeats a rule `idn/driver_test` already pins on a fake clock (F9).
- Already in good shape (keep):
  - `show_clock/tick!` is a shell over pure steps (56 tests in 3.6 s).
  - djlink's coalescer has a pure `changes` and a unit test beside its wiring test.
  - `mtc`, `midi` and `osc` handlers take their state reader and clock as arguments.
  - `update-stats` and `load-of` are pure and pinned.
  - The thumbnail and lifecycle race tests check threads (F10, F11).

## 2. Findings

### F1 · `engine-status` decides and reads engine atoms, a Thread and the clock (High, *Read*)

> **Verdict:** confirmed with corrections: ~9–10 s, not 12; keep busy-send/busy-then (only test of `report-error!` clearing `:busy?`) and an `:opening-since-ns` assertion (verify-b.md)

- **Where:** `backend/output_runtime.clj:197-202` (`stuck?`), `:219-245` (`engine-status`), `:247-293` (`status`).
- **Problem:** `engine-status [e errors id]` derefs `(:thread e)` and calls `se/get-stats`, `se/driver-status` and `se/busy?`, all atoms. It calls `.isAlive` and `.getState` on the thread. `stuck?` calls `se/running?` and `System/nanoTime`. It then picks one of seven statuses from those values.
- **Why it matters:** every rule is reached only by a running engine.
  - `stuck` is checked by blocking a recording driver for 1.5 s.
  - `:busy?` is checked by waiting for REOPEN_MS (1 s) retries.
  - `:warning` joining, `:error` with and without a message, `:purple` as no level, and `:load` rounding are each checked by polling `(status)` until the status thread (250 ms) publishes.
- **Callers (*Ran*, callgraph):** `engine-status` has one src caller, `status`, and one test caller, `a-thread-not-yet-started-is-starting-not-ended-test` (`output_lifecycle_test.clj:873`). That test already calls it directly on an unstarted engine, and proves the shape works.
- **Pure signature to extract** (not per-frame: the status thread runs at 4 Hz, so allocation doesn't matter):
  ```clojure
  ;; observation: what the shell reads, once per engine per status tick
  {:stats {...}            ; se/get-stats
   :driver-status {...}    ; se/driver-status, already sanitized
   :busy? bool :running? bool
   :thread :none|:new|:alive|:ended}
  (projector-status observation errors id now-ns) ;=> {:state :streaming :fps 59.8 ...}
  (stuck? observation now-ns)                     ;=> bool, STUCK_MS unchanged
  (runtime-status {id observation} intent queued? errors now-ns) ;=> status's map or nil
  ```
  The thin shell left behind is `(observe e)`, which reads the atoms and maps the thread to a keyword, and `status []`, which reads `!registry`, `!intent`, `!queue`, `output-errors/snapshot` and `System/nanoTime` once each, then calls `runtime-status`.
- **Bonus:** `status` reads three atoms in separate derefs. It is still the shell, so B11 (tech-debt/06 § 9, deferred) stays as it is.
- **Tests that would become unit tests:**

| Test (`output_lifecycle_test.clj`) | CI s | Action |
|---|---|---|
| `busy-open-says-in-use-test` `:1072` | 7.12 | **shrink to wiring:** keep the "ShowCtl" holder case (retried, then streams, `:busy?` gone). The `42`, `"  "` and no-holder messages go to `busy-message` (F3). The busy-send and busy-then-error cases become `projector-status` units with `:busy?` and the `[:engine id]` error |
| `driver-status-error-and-warning-levels-test` `:994` | 1.76 | **convert:** six level and message cases, plus the join with `[:calibration id]`. Keep one assertion, in a wiring test, that `:error` doesn't stop sends |
| `stuck-driver-shows-not-responding-test` `:744` | 1.68 | **keep** (wiring: the other projector streams while one send blocks) |
| `stuck-open-shows-not-responding-test` `:917` | 1.51 | **convert:** `:opening-since-ns` 1.1 s before `now-ns`, alive and running, is stuck; 0.9 s isn't. Keep stuck-driver as the end-to-end check |
| `status-carries-each-lasers-load-test` `:376` | 1.42 | **convert** the `:load`, `:low?` and no-record cases. Its 1 s "steady load writes nothing more" repeats status-reports' throttle check: drop it |
| `skipped-calibration-shows-as-a-warning-test` `:465` | 0.76 | **convert** (an errors map with `[:calibration id]`) |
| `status-reports-engines-and-errors-test` `:324` | 1.51 | **keep** (wiring: the real DNS failure's text, disabled projectors, the throttle, nil once stopped) |
| `status-load-counts-what-decimate-left-test` `:420`, `status-shows-the-fps-the-projector-draws-test` `:363` | 0.32, 0.28 | keep: they check the frame's `:fit` meta reaching stats, end to end |
| `safety-error-shows-in-status-test` `:445` | 0.77 | **keep as is.** It is the end-to-end proof that `guard-safety`'s report reaches the status. Add a `projector-status` unit beside it; don't delete it (AGENTS.md § Safety Stage) |

- **Saved:** ≈ 12 s of the unit suite.
- **Which assertion fails on which change:** a unit that `:opening-since-ns` of `now - 1.1 s` is stuck fails if STUCK_MS or the `or` in `stuck?` changes. A unit that `{:level :warning :message ""}` gives "The output driver reports a warning" fails if `sanitize-status` stops dropping blank messages, or the fallback text changes.
- **Action:** extract, then convert or shrink as in the table. **Severity: High.** It is the biggest unit-suite cost outside the walk, the scorecard and the comments test.

### F2 · `poll-driver-status!` and `sanitize-status` run only under the status thread (Med, *Read*)

> **Verdict:** confirmed; the 64-entry `MAX_STATUS_ENTRIES` cap is untested too (verify-b.md)

- **Where:** `backend/streaming_engine.clj:629-647`; `output/driver.clj:381-417` (`plain-edn`, `sanitize-status`).
- **Problem:** `sanitize-status` is public and pure, and its only caller is `poll-driver-status!` (callgraph, *Ran*). No test calls it. Its rules (200 characters, 64 entries, 4 levels, NaN, sets, symbol keys) are pinned only by `driver-status-is-sanitized-into-the-status-test` (2.51 s), through an engine, the status thread and a 3 × 250 ms sleep.
- **The 2.26 s test:** `throwing-status-is-ignored-test` (`output_lifecycle_test.clj:1038`) checks `poll-driver-status!`'s catch: any Throwable, warned once per start, a non-map ignored. That fn is already callable without a thread. Build an engine with `create-driver-engine`, `reset!` its `:session` and `:running?`, and call it three times.
- **Action:**
  - NEW unit tests of `sanitize-status` (the existing test's matrix) and of `poll-driver-status!` called directly.
  - **Convert** `throwing-status-is-ignored-test`, saving ~2.2 s.
  - **Shrink** the sanitized test to what is wiring: the `output-status` thread, the driver's loader, about once per interval, and not asked before a session or after a stop. It keeps its sleeps, which are those wiring checks, so no seconds come back; coverage gets cheaper to keep.
- **Severity:** Med.

### F3 · `busy-message` is private and pure, tested only through 7 s of REOPEN waits (Med, *Read*)

> **Verdict:** confirmed with corrections: 3 of 4 rows wait for a reopen; rows 3–4 as a table save ~2–2.5 s (verify-b.md)

- **Where:** `backend/streaming_engine.clj:293-298`.
- **Problem:** its four cases (a holder string, none, `42`, blank) cost a reopen cycle each in `busy-open-says-in-use-test` (F1 table).
- **Action:** a unit test calls `#'se/busy-message` with each `ex-info`, as `load-rounds-only-finite-numbers-test` already calls `#'output-runtime/load-of` (`output_lifecycle_test.clj:413-418`). This is the S-sized half of F1's busy row, doable before F1.
- **Severity:** Med.

### F4 · The streaming loop is one `while` that reads the clock where it decides (tech-debt/06 B1: still open; High, *Read*)

> **Verdict:** confirmed with corrections: at most ~5.6 s, one wall-clock test stays; don't double-count draw-fps (verify-b.md)

- **Where:** `backend/streaming_engine.clj:376-462` (`streaming-loop`; 06 cites `:509-637` at `70b87435`), `:330-343` (`await-ready!`), `:497-527` (`open-session!`).
- **Problem:** as 06 § 1 says, `System/nanoTime` is read at 9 points in the loop, with parks between them, so the pacing rules can only be tested against the wall clock.
- **The time it costs:**
  - `reopen-error-closes-and-reopens-test` 2.10 s, `engine-paces-itself-once-the-clock-stops-test` 1.70 s, `engine-sends-again-before-the-longest-gap-test` 1.54 s, `engine-paces-itself-while-no-clock-runs-test` 0.72 s, `engine-without-a-signal-paces-itself-test` 0.71 s, `failing-sends-wait-for-the-next-tick-test` 0.41 s: ≈ 7.2 s.
  - `engine-wire-test/late-frame-skips-instead-of-bursting-test` 0.46 s.
  - `draw-fps-follows-the-scan-rate-test` 1.37 s.
- **What 06 unlocks:** P0's `:clock` seam and P1's `next-action` make each a virtual-time unit test. The reopen one waits REOPEN_MS = 1000 for real today.
- **Per-frame path:** `next-action` runs 4–7 times per attempt. 06 § 7 marks its garbage *unverified* and asks for a probe in P1's as-built. That stays a condition: a step that returns maps per call can add allocation per frame, so P1 should quote the allocation scorecard (or the probe) before and after.
- **Safety:** P1 moves the sanitize call (`:418`). That is 06's decision 2, and it needs the owner's yes and a `Safety-reviewed:` trailer. Report only.
- **Action:** no new plan. Build 06, then **convert** the six pacing tests to the golden and step tests, keeping one wall-clock smoke test.
- **Severity:** High (still open).

### F5 · Link's beat check reads app state, show time's runtime and the clock mid-decision (Med, *Read*)

- **Where:** `input/link.clj:248-262` (`check-beat!`), `:222-246` (`query-phase!`).
- **Problem:** on the Link thread, `check-beat!` does all of this in one body:
  - reads `state/get-raw-state`, decides `aligning?` and gets a query connection;
  - reads `System/nanoTime` and computes the query time with `:latency-ms`;
  - queries, reads `@show-time/!runtime` for `global-beats-at`, decides `beat-correction` and dispatches.
  - Separately, `query-phase!` parses Carabiner's line (`phase-at-time …`, `bad-…`, a mismatched `:when`, NaN) inside the socket loop.
- **Unit coverage today:** `beat-correction` has a unit test (`link_test.clj:379`). `aligning?` is public and pure, and no test calls it (grep, *Read*).
- **Pure signatures:**
  - `(phase-query state now-ns) → time-us | nil`, nil when not `aligning?`;
  - `(beat-offset state runtime now-ns link-phase) → offset | nil`;
  - `(read-phase-answer line time-us) → {:phase p} | :skip | throws`.
  - The shell keeps the token and generation checks, the socket I/O and the dispatch.
- **Tests:**
  - `no-beat-check-while-the-app-doesnt-align-test` (0.91 s): three cases, each a 300 ms "nothing asked" sleep through a socket. **Convert** the three to `aligning?` or `phase-query` units, and keep one case as wiring.
  - `the-latency-compensation-runs-the-beats-ahead-test`: **convert**, an assertion on a value.
  - `a-nan-phase-from-carabiner-is-no-correction-test` (0.33 s): **convert** to `read-phase-answer`.
  - **Keep** the beyond-deadband test (1.13 s: "once", since the show clock glides; that only shows end to end), the dropped-connection and release tests, and `a-tempo-change-brings-a-check-soon-test`.
- **Saved:** ≈ 1.2 s.
- **Related plan:** tech-debt/08 phase B moves this thread onto a worker, but doesn't split this step. Do F5 after 08 B, or in it.
- **Severity:** Med.

### F6 · Discovery's real 3 s deadline is in a test only for its message text (Low, *Read*)

- **Where:** `output/discovery.clj:147-156` (`collect-result` formats "no answer within 3 s" from `timeout-ms`).
- **Problem:** `events.core-test/slow-discoverer-times-out-test` (3.20 s, `test/laser_show/events/core_test.clj:998`) runs the first case at the default 3000 ms only so the warning reads "3 s". Its second case already passes `:timeout-ms 200`.
- **Action:**
  - Extract `(no-answer-text timeout-ms)` and unit test it with 3000 → "3 s" and 200 → "0.2 s".
  - Run the slow-discoverer case at 300 ms, and keep its "stalled and late both miss one deadline" check: that is wiring.
  - Saves ~2.8 s. The test lives in events (overlap, § 4).
- **Severity:** Low (small source change, but the largest single saving after F1).

### F7 · `generate-frames-by-zone`'s 2-arity reads app state, the input store and show time (Low, *Read*)

- **Where:** `services/frame_service.clj:468-471`.
- **Problem:** the 2-arity builds `render-context` from `(state/get-raw-state)`, `(store/get-all-continuous-values)` and `(show-time/global-clock)`. Its one src caller, `show-clock/render-cue` (callgraph, *Ran*), uses the 3-arity. About 25 test sites call the 2-arity: `frame_service_test.clj:54`, `:73`, `:93`, `:231`, `:357`, `:373`, `:671`; `multi_engine_test.clj:331`; `reproduction_test.clj:64`; `zone_routing_integration_test.clj:127`. Each one silently depends on whatever global state the run left behind.
- **Action:** delete the arity, and those sites pass `{}` or their own `render-context`, as most already do. This makes the tests hermetic; no seconds come back, as they are fast.
- **Per-frame path:** no change; the show clock uses the 3-arity.
- **Severity:** Low.

### F8 · One show-clock tick reads the wall clock three times (Low, *Read*)

- **Where:**
  - `services/show_clock.clj:239`: `tick!`'s `wall-ms`, used for chase inputs;
  - `:204`: `vibe-step` reads `System/currentTimeMillis` again for `rotation/due` and `watchdog/due`;
  - `:276`: `me/engine-inputs` gets a third read.
- **Problem:** `tick!` takes `now-ns` but not the wall time, so its tests fake time by writing state relative to the real clock: `:entered-at (- (System/currentTimeMillis) 60000)` (`show_clock_test.clj:224`) and `:input-time (- … 61000)` (`:1039`). Within one tick, the three reads can disagree.
- **Action:**
  - `tick!` takes `[now-ns wall-ms]`, with the clock thread reading both in `run-clock`.
  - `vibe-step` and `engine-inputs` use that one `wall-ms`.
  - `engine-inputs` (`backend/multi_engine.clj:58`) already takes `wall-ms`; it is safety-adjacent (the test pattern's clamp) but its body is unchanged.
  - Not per-frame (60 Hz, one long).
- **Severity:** Low.

### F9 · `config-repeats-within-250ms-test` repeats a rule pinned on a fake clock (Low, *Read*)

- **Where:** `test/laser_show/backend/engine_wire_test.clj:102-115` (2.18 s); the rule is `idn/driver.clj:72-77` `should-resend-config?`.
- **Problem:** `idn/driver_test.clj` already pins the rule on a faked `timing/nanotime` (0.06 s). It checks 60 fps (`:62`), 150 ms lit and empty (`:84`) and 300 ms (`:107`). The wire test's two 6 fps cases wait six real frames, 166 ms each, for the same rule.
- **Action:** **shrink to wiring.** Keep the 60 fps case, which checks that the engine's `:fps` reaches the session's `:frame-interval-us` on the wire, and drop the two 6 fps cases. Saves ~1.8 s.
- **Severity:** Low.

### F10 · The thumbnail race tests: keep (*Read*)

- **Where:** `output_thumbnail_test.clj:327` (3.04 s) and `:399` (2.03 s).
- **Why keep:** each waits out STOP_JOIN_MS on a held send, to show that a stopped run's late return or throw can't revive its slot. That is a race, so it is wiring.
- **The pure part:** `record-outcome!`'s `swap!` fn (`streaming_engine.clj:245-257`) becomes a pure transition in 06 P1 (`observe [slot owner outcome]`). That gives the token table a unit test; it doesn't replace these.

### F11 · The output runtime's lifecycle tests: keep (*Read*)

- **Tests:**
  - `drain-during-a-slow-stop-closes-every-session-test` 4.03 s;
  - `stop-does-not-wait-for-a-blocking-open-test` 2.01 s;
  - `stop-does-not-wait-for-a-host-lookup-test` 1.16 s;
  - `blocking-close-does-not-hold-up-stop-test` 0.82 s;
  - the drains;
  - `output-runtime-walk-test` 28.97 s, out of scope by the brief.
- **Why keep:** they check threads, joins and interrupts.
- **One pure step buried in `sync!`** (`output_runtime.clj:163-176`): the diff of `want` against `have`, as `stale` and `fresh`. It could be `(sync-plan want have) → {:stop [ids] :start [[id fp]]}` with a unit test, but the tests that reach it are 0.02–0.17 s (host-edit, zone-group-edit, driver-config-change). No seconds; it would only make the walk's invariants easier to read. Nit.

### F12 · Plans still open: tech-debt/07 (Hello's codec and sockets), 08 (gamepad `poll-step`, device waits) and 05 (show time's runtime) (*Read*)

- **Where, at this commit:**
  - `input/gamepad.clj:111-131`: `poll-loop`, with `Thread/sleep` at `:121` and `:129`;
  - `input/djlink.clj:405-413`: `await-devices!`, with `Thread/sleep 100`;
  - `idn/hello.clj`: the codec and socket code are still one namespace;
  - `backend/multi_engine.clj:194-211`: the provider reads `show-time/latest` and `System/nanoTime`, which is 05's ticks.
- **What they unlock:** these tests are already fast (gamepad 0.51 s, devices 0.49 s, hello 0.14 s), so building the plans saves little time. They do turn loop bodies into unit-testable steps.
- **Severity:** Low here (each has its own plan).
- **Safety (report only):** the per-frame chain in `multi_engine.clj` also writes to the `output-errors` registry inside its decisions (`guard-safety` `:121-131`, `apply-projector-effects` `:95-105`, `report-skips!` `:81-93`). Those per-stage catches are by design, and `guard-safety` and `projector-frame` are safety-listed. 06 P3 already covers the waste (`routing-log-counter` is still bumped every frame at `:173`, and `report-skips!` copies the error map every frame while anything fails). Moving any of this is not proposed here.

### F13 · Two plain-EDN checkers (nit, *Read*)

- **Where:** `output/driver.clj:385` `plain-edn` (it drops sets, lists, symbols and NaN, and caps size) and `output/discovery.clj:80` `plain?` (it allows sets, lists, symbols, uuids and insts).
- **Why it's a nit:** the two contracts differ on purpose (status is for display; `:driver-config` is saved). Not a copy. Mention only: a reader may expect one rule.

## 3. Proposed changes

**Quick wins (S)**
1. F3: a unit test of `#'se/busy-message`, then shrink `busy-open-says-in-use-test` to the one holder case and the busy-send case. Files: `test/laser_show/backend/output_lifecycle_test.clj` and a NEW `streaming_engine_test` var. Risk: low. Saves ~4–5 s.
2. F2: unit tests of `driver/sanitize-status` and `se/poll-driver-status!` called directly; convert `throwing-status-is-ignored-test`. Files: `test/laser_show/output/driver_test.clj`, `test/laser_show/backend/streaming_engine_test.clj`, `output_lifecycle_test.clj`. Risk: low. Saves ~2.2 s.
3. F6: `no-answer-text` in `output/discovery.clj`, and the slow-discoverer case at 300 ms. Files: `output/discovery.clj`, `test/laser_show/events/core_test.clj`, `test/laser_show/output/discovery_test.clj`. Risk: low. Saves ~2.8 s.
4. F9: drop the two 6 fps cases of `config-repeats-within-250ms-test`. Risk: low; `idn/driver_test` timelines A, B and F hold the rule. Saves ~1.8 s.
5. F7: delete `generate-frames-by-zone`'s 2-arity, and the about 25 test sites pass a render context. Risk: low (tests only); check the contact sheets are unchanged, as `test_support/contact_sheet.clj:230` already passes one.

**Medium refactors (M)**
6. F1: `observe`, `projector-status`, `stuck?` on an observation, and `runtime-status` in `backend/output_runtime.clj`, then convert per the F1 table.
   - `backend/output_runtime.clj` is on the output lifecycle path (AGENTS.md § Testing, Output lifecycle), so the integrator runs `OUTPUT_WALK_SEEDS=200` once on the merged tree.
   - It touches no driver call and no safety-listed fn.
   - It coordinates with honest-status's reserved `:reply` slot (`plans/2026-12-03-honest-status/00-plan.md:340`): `projector-status` is where that slot then goes.
   - Risk: medium, since the status shape is read by the rig strip and load meters, but it is pinned by the converted units plus the kept wiring tests. Saves ~12 s with items 1 and 2.
7. F5: `phase-query`, `beat-offset` and `read-phase-answer` in `input/link.clj`; convert three link tests. With or after tech-debt/08 B. Risk: low. Saves ~1.2 s.
8. F8: `tick!` takes `wall-ms`. Files: `services/show_clock.clj`, `app.clj` (the clock thread), `test/laser_show/services/show_clock_test.clj`. Risk: low.

**Larger efforts (L)**
9. F4: tech-debt/06 P0–P1 (already planned, tier 2, needs the owner's decisions 1–2). After them, convert the six pacing tests. The allocation scorecard or a probe goes in P1's as-built, since the per-frame path is involved. Saves ~7 s.
10. F12: tech-debt/07 and 08 as planned. Little time saved; their value is structure.

## 4. Order of work and overlaps

- Items 1–2 first, since F1's table assumes them. Then item 6. Items 3, 4, 5 and 8 are independent.
- Item 6 (F1) changes `output_runtime.clj`. tech-debt/06 P3 also edits `output_runtime.clj` (B9's catches) and `multi_engine.clj`, so whichever lands second resolves. Neither moves the other's functions.
- **Overlaps with the other perspectives:**
  - The test-side views of `output_lifecycle_test`, `engine_wire_test` and `link_test` are the same cases seen from the test file. Count the seconds once.
  - F6's test is in `events/core_test.clj`, so the events perspective may list it too.
  - F7's test sites are mostly in `frame_service_test`, `vibes/reactions_test` and `timeline/` tests, so the pure-dirs perspective may list them.
  - `show_clock_test.clj:281-294` (`renders-once-per-tick-test`, 0.96 s) sleeps 5 ms per tick across 180 ticks. That belongs to the test-side perspective, not this one.
- **Not flagged here:**
  - the walk (28.97 s);
  - the scorecard;
  - `^:timing` tests;
  - the safety tests (`animation/safety*`, `frame_rules*`);
  - the IDN oracles (`reference-test`, idn-mock-receiver).

## Top candidates by seconds saved

| # | Change | Tests | CI s now | ≈ s saved | Effort | Severity |
|---|---|---|---|---|---|---|
| 1 | F1 + F2 + F3: a pure projector status; units for `busy-message`, `sanitize-status`, `poll-driver-status!` | `busy-open-says-in-use`, `driver-status-error-and-warning-levels`, `throwing-status-is-ignored`, `stuck-open-shows-not-responding`, `status-carries-each-lasers-load`, `skipped-calibration-shows-as-a-warning` | 15.3 | ~12 | S + M | High |
| 2 | F4: tech-debt/06 P0–P1, then the pacing tests on virtual time | six `streaming-engine-test` pacing and reopen tests, `draw-fps-follows-the-scan-rate`, `late-frame-skips` | 9.0 | ~7 | L | High |
| 3 | F6: discovery's timeout text pure, the test at 300 ms | `events.core-test/slow-discoverer-times-out-test` | 3.2 | ~2.8 | S | Low |
| 4 | F9: drop the 6 fps wire cases | `engine-wire-test/config-repeats-within-250ms-test` | 2.2 | ~1.8 | S | Low |
| 5 | F5: Link's beat check as pure steps | `no-beat-check-while-the-app-doesnt-align`, `the-latency-compensation-runs-the-beats-ahead`, `a-nan-phase-from-carabiner-is-no-correction` | 1.3 | ~1.2 | M | Med |
| 6 | F7, F8: no hidden state in the frame-service arity or the tick's wall clock | many fast tests | – | 0 (hermetic) | S | Low |
