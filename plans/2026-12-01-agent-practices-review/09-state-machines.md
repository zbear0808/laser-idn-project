# 09. State machines and model checking

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d
**Verdict:** ADAPT   **Confidence:** Medium   **Effort if done:** M (1–3 days)
**In one line:** Drive the real output runtime through random lifecycle steps and driver faults, checking the Phase 4 invariants whenever it settles. No statecharts, no TLA+.

## 1. The idea, for this repo
"USB unplugged" here is a DAC that stops answering, a driver call that throws or blocks, or a hung DNS lookup. The rule: in any order of commands and faults, Stop ends all output in bounded time and the status tells the truth.

## 2. What already exists (file:line)
- **Every wait has a limit, by design:**
  - No driver call runs on the lifecycle thread (C-7, `docs/OUTPUT_DRIVERS.md:142`), and the show clock calls none.
  - Stop waits at most `STOP_JOIN_MS` in total, plus `CLOSE_MS` per close (`streaming_engine.clj:594-613,720-751`).
  - A call stuck for 1 s shows "not responding" (`output_runtime.clj:35-40,222-229`).
  - UDP sends don't wait for the DAC (`idn/hello.clj:71-75`). For IDN the one real block is `InetAddress/getByName` in a send (`idn/driver.clj:177-183`), and Stop doesn't wait for it (`output_lifecycle_test.clj:582`).
- **States are implicit.** They live in atoms, compare-and-set and locks (`output_runtime.clj:74-90`), plus run tokens (`streaming_engine.clj:226-254`).
- **Tests are chosen scenarios:** 39 in `output_lifecycle_test.clj`, 28 in `streaming_engine_test.clj` and 5 in `output_thumbnail_test.clj`. A walk can reuse the recording driver, which fails or blocks any numbered call (`test/laser_show/output/recording_driver.clj:25-58`); the fake DAC (`fake_dac.clj:169,190,350`); and the settle helpers (`output_lifecycle_test.clj:94-134`).

## 3. Evidence of need
Checked with git and grep; the rest is from reading.
- **Stop has held.** No commit since Phase 4 (`20aeed9`, 2026-11-16) reports output after Stop, across 11 commits to `output_runtime.clj` and `streaming_engine.clj`.
- **Race bugs still surface late,** each found by an audit or a flaky test and given its own scenario test: a stopped run's late error on its replacement (`6aad841f`), a green "Streaming to 0 of 1" (`5d36428a`), stale errors while stopping (`b4055f0c`), and a config resend lost to a failed send, found by a test failing 1 run in 60 (`78650a43`).
- **The same class elsewhere.** Late-result bugs were also fixed in five other lifecycles (`39349c94`, `0fe3f454`, `797d44ef`, `141b9d9a`, `6bfb56e3`). Review 04 LE4's "start/stop × 100" race test was never built (`plans/2026-11-07-improvement-review/04-output-pipeline.md:387`).
- **A likely gap (from reading, not run).** If a Stop outlasts drain's 2 s wait, `drain!` interrupts `stop-all!` in a join (`output_runtime.clj:437-440`, `streaming_engine.clj:610,747-750`). Engines it hadn't reached get no `:close!`, none leave the registry (`output_runtime.clj:131-139`), and drain's own `stop-all!` skips them as already claimed (`streaming_engine.clj:744`). After a dev-mode restart their fingerprints match, so Stream starts nothing for them. No test covers this today.

## 4. Cost and risks here
- **Size:** about 300 lines, a day plus triage. The recording driver must number its sessions in its call log. Model it on the vibe walk (`vibes/engine_fuzz_test.clj:1-50`), which found real bugs (`4fa9eee8`).
- **Flaky tests** are the main risk. Three engine tests flaked under load (`09eaed07`, `0b84fefe`, `00e63958`). Check only once the runtime settles, using call logs and the registry, never rates. Keep wall-clock limits in a `^:timing` companion, as Phase 4 did.
- **Level a**, a transition table, would lock state that three threads own on purpose (C-7). That split keeps Stop independent of drivers.
- **Level c**, TLA+, would be a second source of truth for code that changed 11 times in 15 days. The late bugs were in error ownership and status projection, which a spec would likely abstract away.

## 5. Recommendation
Level b, for the output runtime only.

**First test, written to fail first:** `drain-during-a-slow-stop-closes-every-session-test`.
1. Four recording-driver projectors whose sends block 1.5 s and whose `:close!` blocks 600 ms, so a Stop takes about 3 s.
2. Stream, then Stop. Once the Stop is under way (a promise, as at `output_lifecycle_test.clj:214-219`), call `drain! 2000`.
3. Expect an empty registry, one `:close` per `:open`, and four engines after `open!` and Stream.

**Then `output-runtime-walk-test`,** with two recording-driver projectors and one IDN projector on the fake DAC. Random steps: Stream, Stop, enable, disable; edit a port or driver config; fail or block the next open; throw (plain, `:reopen?`, `:busy?`) or block the next send; block a close; drain and reopen; wait. It runs 10 seeds × 15 steps on `java.util.Random` (more by env var); a failure prints its seed and steps.

After each settle, check:
1. Streaming off: the registry is empty, nothing is sent for 300 ms, and every IDN sender has closed.
2. Streaming on: the registry holds exactly the wanted ids, one engine each, built from the current fingerprint.
3. Each session is closed at most once, and gets nothing after `:close!` or a `:reopen?` error (C-3, C-4, C-8).
4. No driver call runs on `output-lifecycle`, and app state holds no thread, socket or engine.
5. `:streaming` only for a live thread that tried a frame within `STUCK_MS`; errors only from the current run.
6. (`^:timing`) Stop returns within `STOP_JOIN_MS` + n × `CLOSE_MS`; drain within its timeout plus that.

**Agent rule**, one line in `.github/copilot-instructions.md`: a change to the runtime, the engine or C-1…C-11 adds its event to the walk and runs 200 seeds before merging.

**TLA+: DEFER.** Revisit if a second process drives the same DACs, projectors share one IDN link (04 LE2), or a walk failure needs sleeps to reproduce.

## 6. Overlaps
- 08 (fuzzing): the same seeded-walk machinery, here with real threads and injected faults.
