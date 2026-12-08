# Verify B: High findings on the event pipeline, the output runtime and timing

**Status:** Review (2026-12-08), read-only. **Read at:** `421ff73d` (code at `8045f8f9`). CI seconds from `test-results/ci-times/combined-sorted.tsv`, all checked against the file (*Ran* `grep`). Nothing was run beyond `rg`, `grep` and `sed`; no test namespace needed running.

## 03 F1: the scan tests and the 3 s default timeout. **Confirmed**

- `test/laser_show/events/core_test.clj:879` `scan!` calls `((get events/effects :projectors/scan) …)`, waits on a promise for up to 10 s (`:893`), and redefines `hello/discover-devices-with-services` and `discovery/interfaces` (`:884-885`). *Read.*
- **Does `:timeout-ms` reach `discovery/scan` through the effect? Yes.** `effect-projectors-scan` (`src/laser_show/events/core.clj:406-415`) calls `(discovery/scan (dissoc opts :scan-id))`, so `:timeout-ms` passes through. `scan` defaults it with `:or {timeout-ms TIMEOUT_MS}` (`output/discovery.clj:164`), and `TIMEOUT_MS` is `^:const` 3000 (`:24`). *Read.*
- `slow-discoverer-times-out-test` (`:998`) is 3.204 s. Its first case passes no `:timeout-ms`, so it waits out 3000 ms. Zeta sleeps `timeout-ms + 300`, and the future is then cancelled. The second case at 200 ms already gives "0.2 s". The other scan tests (`:897-1044`) are ≤ 0.103 s each. *Read.*
- The text is built inline in `collect-result` (`discovery.clj:147-155`), so `no-answer-text` is a real, tiny pure extraction.
- **No coverage is lost at 200 ms:** the default 3000 still flows into each discoverer's opts, and three fast tests pin that: `scan-runs-every-discoverer-test` `:922-925`, `discoverers-get-broadcast-addresses-test` `:938`, and `idn-only-scan-unchanged-test` `:1040`. "A driver that answers late" still misses a 200 ms deadline (it sleeps 500 ms).
- **Saves ≈ 2.8–2.9 s**, as claimed.
- **Step 2 is feasible.** `test/laser_show/output/discovery_test.clj` exists and has no `scan` test today, and `discovery/scan` can be called directly with the same two redefs. Keep `all-discoverers-fail-gives-scan-failed-test`'s mapping to `:projectors/scan-failed` and `scan-sends-its-id-back-test` in `core_test`.
- **Note:** the same finding is 04 F6 and 02 F6. Count the seconds once.

## 04 F1: `engine-status` and `stuck?` as a pure `projector-status`. **Confirmed with corrections**

**Mechanism confirmed.** *Read*, `backend/output_runtime.clj`:
- `stuck?` (`:197-202`) calls `se/get-stats`, `.isAlive`, `se/running?` and `System/nanoTime`.
- `engine-status` (`:219-245`) derefs `(:thread e)`, calls `get-stats`, `driver-status`, `se/busy?` and `.getState`, and then picks one of 7 branches.
- Its only callers are `status` (`:289`) and `output_lifecycle_test.clj:876`.
- No direct test checks the precedence.
- The extraction is feasible. Mapping the thread to `:none|:new|:alive|:ended` keeps both thread branches, the stuck one and the ended one.

**Seconds.** The 12 tests (`:324-480`, `:744`, `:917-1112`) sum to **21.906 s** ✓.

**Corrections:**
1. **≈ 12 s saved is high: about 9–10 s.**
   - What the table's actions buy: busy 7.12 → ≈ 2.5 s (see 2); levels ≈ 1.3 s; stuck-open ≈ 1.4 s; load ≈ 1.2 s (most of it is the 1 s window that 02 F4 also removes); skipped ≈ 0.7 s; throwing (F2) ≈ 2.1 s.
   - That makes ≈ 9.2 s. It reaches ≈ 10.5 s only if busy-send and busy-then also go, and 2 shows why they can't.
2. **busy-send and busy-then can't become `projector-status` units without losing coverage.**
   - They check `se/report-error!` (`streaming_engine.clj:300-307`): it sets `:busy?` from the ex-data, and it **resets** `:busy?` to false on a later plain error (busy-then, `output_lifecycle_test.clj:1102-1112`).
   - No other test checks that reset. The walk never reads `:busy?` (`rg`).
   - Fix: keep both as wiring, as 02 F5 does, or add a direct `#'se/report-error!` unit: `reset!` the engine's `:thumbnail` to `{:run-token r}` to pass `owns?` (`:233-235`), and clear `[:engine id]` after.
3. **"Four cases cost a reopen cycle each" is wrong** (F3 and 02 F5).
   - The `(when (:holder data)` at `:1086` is truthy for `42` and `"  "` as well, so 3 of the 4 rows wait a `REOPEN_MS` and the no-holder row doesn't.
   - So moving rows 3 and 4 to `busy-message` saves ≈ 2–2.5 s, not 1.5 s.
4. **Converting `stuck-open-shows-not-responding-test` (`:917`) loses wiring.**
   - It is the only check that `open-session!` sets `:opening-since-ns` (`streaming_engine.clj:507`). `stuck-driver` covers only `:last-attempt-ns`, and `rg opening-since-ns test/` finds nothing.
   - Keep a cheap wiring assertion: while the open blocks, the registry engine's `(se/get-stats e)` has `:opening-since-ns`. No `STUCK_MS` wait is needed.
5. **The `:load` rounding isn't "polled until the status thread publishes".**
   - `status` reads the stats directly, so only `driver-status` waits for the 250 ms ticker.
   - `load-of` already has a direct unit test (`load-rounds-only-finite-numbers-test`, `:413`).
6. **"A unit of `{:level :warning :message ""}` fails if `sanitize-status` stops dropping blanks"** holds only if the unit runs `sanitize-status` → `projector-status`.
   - The proposed observation takes an already-sanitized driver status.
   - On its own, `projector-status` given `""` would warn `""`, because `(or "" …)` is `""`.

Keep `safety-error-shows-in-status-test` as is (both reports agree). Nothing here touches the safety stage.

## 04 F2: `poll-driver-status!` and `sanitize-status` untested directly. **Confirmed**

- `rg` finds no test that calls `sanitize-status`, `cut-status-string` or `poll-driver-status!`. Their only src callers are `streaming_engine.clj:642` and `output_runtime.clj:298`.
- A direct call is feasible. `create-driver-engine` (`:135-155`) makes every atom it reads: `:session`, `:running?`, `:driver-status` and `:status-warned?`.
- Seconds: `throwing-status-is-ignored-test` 2.263 ✓ and `driver-status-is-sanitized-into-the-status-test` 2.514 ✓.
- **Two additions:**
  - `MAX_STATUS_ENTRIES` (the 64 entries, `driver.clj:363`, `:383`) is tested nowhere. The sanitized test's `:info` has fewer than 64 keys. Add that row to the new `sanitize-status` table.
  - `status-warned?` is reset on `start!` (`streaming_engine.clj:560`), "once per start". A direct test that `reset!`s the atom doesn't pin that. Neither does today's test, which starts once, so nothing is lost.

## 04 F3: `busy-message` private, pure, tested only through REOPEN waits. **Confirmed with corrections**

- `streaming_engine.clj:293-298` ✓. It has 4 cases, and only `busy-open-says-in-use-test` (7.116 s ✓) reaches it.
- **Corrections:**
  - 3 of the 4 rows wait a reopen, not each (see F1 correction 3).
  - Item 1 of the report's § 3, "shrink to the holder and busy-send cases, saves ~4–5 s", drops busy-then and so loses the `:busy?` reset (F1 correction 2). Kept honestly, it saves ≈ 2–2.5 s.

## 04 F4: the streaming loop's clock reads; tech-debt/06 still open. **Confirmed with corrections**

- `streaming-loop` is `:376-462`. `System/nanoTime` appears at exactly 9 points in it (`:388, 403, 408, 413, 419, 421, 423, 447, 454`). `await-ready!` is at `:330`, `open-session!` at `:497`, and the sanitize call at `:418` ✓. *Read.*
- tech-debt/06 is still `Proposed`, with As built "Nothing yet" (`:342`), and `backend/engine_step.clj` doesn't exist (`ls`). 06's own line refs are stale (`open-session!` "`:685-727`"), as 04 says.
- The six seconds figures are right (7.18 s).
- **Corrections:**
  - "Saves ~7 s" keeps one wall-clock smoke test. 02 F12 picks `engine-sends-again-before-the-longest-gap-test` (1.535 s) for that, so at most ≈ 5.6 s comes back.
  - `draw-fps-follows-the-scan-rate-test` (1.369 s) needs no 06: 02 F8 deletes it as redundant now. Don't count it twice.
  - `reopen-error-closes-and-reopens-test` asserts a wall-clock gap (`streaming_engine_test.clj:736`). It moves to virtual time only if 06's `:clock` seam also covers `open-session!`'s park (`:519`); 06 § 266's `:reopen` fault implies that it does.
- Leave the safety-move decision (06 decision 2) to the owner, as 04 says.

## 02 F4: the status write-rate windows can't fail; the `publish-status!` dedupe is untested. **Confirmed with corrections**

- The windows are real: `output_lifecycle_test.clj:352-355` and `:403-406`, each `Thread/sleep 1000` then `(<= Δ 5)`. The ticker is `scheduleWithFixedDelay` 250 ms (`output_runtime.clj:315-316`). The dedupe is at **`:306`**, not `:305`, and it compares against app state, `(get-in (state/get-raw-state) status-path)`, not a last-sent value.
- **The windows are blinder than 02 says.** The watches (`:331-335`, `:387-391`) count *changes of value* at the status path, so a same-value dispatch is never counted, whether or not the dedupe exists. Deleting the dedupe is invisible to them by construction. The bound could fail only if a publish came more than about every 200 ms.
- `output_thumbnail_test.clj:305-318`'s `(< (count events) 20)` would also pass without the dedupe, since it makes 2 calls.
- **Correction to the proposed test.** "Call `publish-status!` twice with a recording `:dispatch`, expect one event" gives **two** events, because a recording dispatch writes no state. Do it this way instead:
  1. Redefine `output-runtime/status` to `s1`, and set `(:dispatch @#'output-runtime/!runtime)` to the recorder.
  2. Publish: 1 event.
  3. `events/write-state!` `s1` at `status-path`, then publish: still 1.
  4. Redefine to `s2` and publish: 2.

  Deleting `:306`'s `not=` fails step 3. An empty `!registry` makes `poll-driver-statuses!` a no-op.
- **Saves ≈ 2 s** ✓.

## 02 S2: the `^:const` timings. **Confirmed with corrections**

- `REOPEN_MS` `streaming_engine.clj:54`, `CLOSE_MS` `:59`, `STOP_JOIN_MS` `:579`, `STATUS_INTERVAL_MS` `output_runtime.clj:38` and `STUCK_MS` `:40` are all `^:const`, so they are inlined and `with-redefs` can't reach them ✓. C-5 does name `STUCK_MS` = 1000 (`docs/OUTPUT_DRIVERS.md:144`).
- The F13 seconds are right: 2.10 + 1.032 + 3.039 + 2.03 + 1.683 + 1.513 + 4.029 + 7.116 = **22.5 s**.
- **Corrections:**
  1. **Readers the fix misses:**
     - `output_runtime.clj:378` `(await-termination executor se/CLOSE_MS)` is a runtime-level read, not a per-engine one.
     - `STATUS_INTERVAL_MS` is in the Problem but gets no field in the Fix.
     - The UI fixture `ui_test/projector_drivers_test.clj:560` sums the constants.
  2. **`:fps`'s `:or` is a poor model.** Mirroring it adds new `:or` defaults, which AGENTS.md § Defaults discourages.
  3. **A simpler option the plan should weigh.** Drop `^:const` (plain `def`) and shorten them with `with-redefs` in fixtures. The repo already does this for `link/alignment-interval-ms`, `h/notice-ms` and `rig-store/write-delay-ms`.
     - None of these five is on the per-frame path. The cost is `(long …)` hints at the interop sites, such as `.scheduleWithFixedDelay` `:315`; the reflection check catches a missed one.
     - That is effort S, not M–L, and the walk still runs with the production values.
- Tier 2 and the 200-seed walk apply either way.
