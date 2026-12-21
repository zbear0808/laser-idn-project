# FV1, the dark tail: as built

Branch `fv1-dark-tail/fix`, from origin/master 2c67805b. Tier 2 (driver and engine lifecycle). The owner approved fixing FV1.

## Repro

- `clj -M:mac-arm:test:fv-replay fv1` before the fix: a lit send held across the tail's cutoff and let go 24 ms before the deadline; the session closed 21 ms before the deadline with no `[]`: `[[0 :open] [0 :lit 3] [0 :close]]`, C-13 "closed after a lit frame with no dark tail". After it: `violations: []`.
- The walk (`OUTPUT_WALK_SEED=1` with 8 `yes`, and then 16) passed 17 of 17 runs before the fix on this machine (8 cores, no other JVM busy), so I couldn't reproduce the 1-in-5 failure here. The red-first test is the replay, copied into a test.

## Files

- `src/laser_show/backend/streaming_engine.clj`: `send-dark-tail!` (`awaited?`, one `[]` at once), `stop-engine!` (new), `stop-all!`, `start!` (they share a lock on `:stop-deadline`), `join-until` (it replaces `join-within`), `close-session!`.
- `test/laser_show/output/recording_driver.clj` and `recording_driver_test.clj`: C-13 now wants a `[]` last (P1, Q2 A), not three.
- `docs/OUTPUT_DRIVERS.md` §1.4 (the stop row) and §1.7 C-13.
- `.agents/skills/verify-output-lifecycle/OutputEngine.tla` and `SKILL.md`, `docs/FORMAL_VERIFICATION.md`, `.agents/skills/clojure-practice/SKILL.md` (the `join-until` name).

## Rule kept

C-13's exemptions are all still there: a `{:reopen? true}` throw, a session that was sent nothing, a tail send that throws, and a stop that gave up (the session no longer held, or the deadline passed). The late `[]` goes only while `:session` holds this session and before the deadline the tail read. A device-paced driver is asked `:ready?` first, as for every tail `[]`. Nothing on the safety stage changed.

## As built

| Commit | What |
|---|---|
| 78a11596 | Recording driver: C-13 wants a dark frame last (P1). The engine's own tail test still pins all three |
| 94f1a7cf | `join-until`: a join waits until the stop's deadline, never up to 1 ms before it |
| 52a726a8 | `stop-engine!`: a second `stop-all!` (drain!'s after a user's) leaves the first stop's deadline. Only a running engine's deadline is set, under a lock that `start!` shares |
| 9aa9ab65 | FV1: when the tail's first `[]` misses the cutoff but `awaited?` holds, one `[]` goes at once. C-13 and §1.4 say so |
| 2a0f25d7 | `join-until` parks out its last millisecond instead of rounding it up, so the join decides at the deadline |
| d11b6d6c | Model: `TailAwaited`, `StopAgain`, `LoopEnds` reads the deadline, `JoinEnds` before the deadline, and a join whose thread has ended holds time back |
| 075955f3 | Sync at d11b6d6c |
| 36e10eca, 5aeaa05f | Docstrings in three lines; the lock is on a bound local (kondo) |
| 93a7469d | Deslop: the tests reuse `park-until!` and `dark-tail-lane-tail` |
| 484a285e | Sync at 5aeaa05f |

Tests, each run red first (before 94f1a7cf), then green:
- `lit-send-late-for-the-tail-gets-one-dark-frame-test`: the replay fv1. Red: `([:send 2] [:send 2])` before the close, and the recorder's C-13.
- `a-second-stop-keeps-the-first-stops-deadline-test`. Red: the second stop moved `:stop-deadline` by 8 ms. It also checks that a restart's stop gets three `[]`.
- `stop-gives-up-at-its-deadline-not-before-test`. Red: the session closed 0.46 ms before the deadline.

## Results

- TLC (`clj -M:tlc .agents/skills/verify-output-lifecycle`): exit 1, every row as recorded. `DarkAfterLateFrame` is now `holds`, and the other 15 rows are unchanged. The state count printed then was wrong (see the review round).
- The changed check can still fail. Each check below was made uncommitted and then restored:
  - With the late `[]` removed from both the code and the model, it breaks in 15 steps (27fe08ff, the old trace).
  - With `JoinEnds` allowed past the deadline, it breaks in 16 steps (898eef77).
  - With `stop-all!` resetting the deadline unconditionally (code and `StopAgain`), `NoTailCallAfterClose` breaks in 18 steps (b3912160): a tail `[]` after the close.
- These namespaces pass:
  - `streaming-engine-test`, `streaming-engine-pull-test`, `output-lifecycle-test`, `output-runtime-test`, `output-runtime-walk-test` (the default seeds, twice), `show-time-test`
  - `recording-driver-test`, `docs-test`, `comments-test`
  - `tlc-test/run`, `callgraph-test/run`
- The walk with `OUTPUT_WALK_SEED=1` and 8 `yes` passed 10 of 10.
- The replays: fv1 and fv2 now show no violations, and the rest are as before.
- kondo on src, test and scripts gives 0 warnings. The reflection check passes.

## Deviations

- **The recorder now checks P1.** The fix sends one `[]`, which the recorder's old rule (three `[]` last) would flag, and it flagged FV2 as well. Q2 A makes P1 the promise.
- **Model correction.** A join whose thread is alive at the deadline has given up, even if that thread ends before the lifecycle thread runs again. That gap is a stall, which the model's time rule leaves out.

## Left

- **The stall itself.** A lit send that returns just past the deadline, whose thread ends before the stop reads `isAlive`, can still make the recorder report C-13 under heavy load. The stop gave up on it (C-4), but the recorder's stand-in can't tell. The skill describes it.
- **No new walk step.** The walk's `:block-send` (100 to 1500 ms) already reaches FV1's window, and `:drain` after `:stop` reaches the second stop. The integrator decides whether to add a targeted fault.
- **Stale wording in C-13.** "A stop whose wait was interrupted" is out of date since H1's fix (an interrupt no longer ends a join). I left it alone.
- **Before merging, the integrator runs:** `OUTPUT_WALK_SEEDS=200 … output-runtime-walk-test`.

## Review round

1. **The late `[]` could start after `:close!` (C-3).**
   - **The bug.** The late check read the deadline itself, and a device-paced `:ready?` was polled up to the deadline and sent after a true with no second check.
   - **Red first.** `late-dark-frame-after-a-slow-ready-goes-nowhere-test` holds the late `:ready?` until `:close!` has begun, then answers true. Red: a `[0 :dark]` after the close and the recorder's C-3.
   - **The fix (35e27a1c, 449680b4).** The late `[]` must start before `late-by`, which is the deadline less `min(interval/8, LATE_DARK_MARGIN_MS = 2)`. It asks `:ready?` once with no poll, and checks `late?` again after the answer. C-13 says so.
   - **The review's replay** (`~/scratch-fv1-review/replays/latepaced.clj`) now shows no C-3. Its driver answers no to the one late `:ready?`, so no `[]` goes and the recorder reports C-13. That is FV8's path.
   - **The model (1dd0b035).**
     - `TailLate`, `LateReady` and `LateReadyReturns` are separate steps.
     - `PassLateBy` may happen between a late check and the call it guards; the deadline may not, and the margin covers that gap.
     - A new invariant, `NoLateDarkAfterClose`, holds.
     - It can still fail. With no `late?` after the `:ready?` it breaks in 21 steps (df8527df, the review's replay). With the check against the deadline itself it breaks in 17 (74a2e6cc). Both were tried uncommitted and restored.
   - **What it costs: FV1 is narrowed, not fixed.** `DarkAfterLateFrame` breaks again in 16 steps (4597df05). A lit frame that returns within the margin (2 ms, or an eighth of an interval) of the deadline gets no `[]`. A `[]` there could start after the close.
   - **FV8's row moved** from 20 steps (5e8cbafe) to 19 (1a62248b): its shortest path is now the late `:ready?` saying no.
2. **The late-tail tests no longer depend on the test thread's timing (842a1160).** The recorder's `:result` parks until cutoff + 1 ms itself, which leaves about 49 ms before `late-by`.
3. **A session that was never closed now fails the assertion (842a1160)** instead of throwing on `(long nil)`.
4. **The skill says where a late `[]` that isn't ready is counted:** under FV8's row, next to FV1's row.
5. **The state count, from the runner (e5bef696).** The runner read TLC's first "distinct states found", which is the first Progress line. That made the count vary from run to run (334,402, 347,275, 328,588). It now reads the last one, with a test in `tlc_test.clj`. The skill says 8,014,900.
6. **Sync** moved to 1dd0b035, then 449680b4, each in its own commit.

Results:
- TLC: exit 1, every row as recorded.
- These pass:
  - `streaming-engine-test`, `streaming-engine-pull-test`, `output-lifecycle-test`, `output-runtime-test`, `output-runtime-walk-test`, `show-time-test`
  - `recording-driver-test`, `docs-test`, `comments-test`
  - `tlc-test`, `callgraph-test`
- The walk with `OUTPUT_WALK_SEED=1` and 8 `yes` passed 10 of 10. The late tests under the same load passed 3 of 3.
- The replays are as before (fv1 and fv2 show no violations).
- kondo gives 0 warnings, and the reflection check passes.
- **A slip.** One `-M:…:test -e` call to run the review's replay went through the `:test` alias's main-opts, so the whole unit suite ran once. It passed.

Left:
- FV1 is narrowed to the margin.
- FV4 (the in-time tail's `:ready?` outlasting the deadline) is unchanged. The same check after `:ready?` would close it, but that needs its own approval.
