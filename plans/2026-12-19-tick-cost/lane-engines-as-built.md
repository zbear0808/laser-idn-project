# Lane D, the engines: as built

Branch `tick-cost/engines`, from `tick-cost/integration` at 06ef2524. Report: `plans/2026-12-19-tick-cost-review/06-engine-threads.md` (F1, F2, F5).

## Commits

| Commit | What |
|---|---|
| 61f2a021 | F1: `record-outcome!` dispatches with `identical?` instead of `case` (which hashed the outcome map, frame included) |
| 1afb0b70 | F2: `frame-signal` gets `:wake!` (`(locking monitor (.notifyAll monitor))`); `stop-all!` calls each stopping engine's `:wake!` once (distinct, skipped when absent) after its CAS loop and `revoke-run!`, before the first join; `await-tick` drops the 5 ms cap |
| 0d0a57cf | F5: stats are a `Stats` record; `update-stats` builds the next one in one constructor call, stamps `:last-attempt-ns` with the send time and takes `:fit`, so a sent frame writes the stats once; the push loop builds its send options once (clock-paced and self-paced maps); `:ctx-of` takes produce-start as an argument |
| 54a71863 | Walk step `:stop-while-waiting` and inv 10 |
| 9042b0d7 | verify-output-lifecycle: `LoopSeesRunning` and `StopClearsRunning` rows say where the wake happens (no action changed) |
| 96568558 | Sync moved to 9042b0d7 |
| ca0ce503 | deslop: three docstrings cut to the comments test's limits |
| bd660372 | Sync moved to ca0ce503 |

## Tests run

Red first:
- `record-outcome-does-not-hash-the-frame-test`: 500 point hashes for one 500-point send. Green after 61f2a021.
- `frame-signal-wake-ends-a-wait-that-should-stop-test`: NPE, no `:wake!`. Green after 1afb0b70.
- `stop-wakes-a-waiting-engine-at-once-test` (a latched signal: its `:await` ends only at `:wake!` or the deadline): the wait ended at its deadline, 180 ms after the stop. Green after 1afb0b70.
- `one-stats-update-per-frame-test`: 20 stats writes for 10 frames. Green after 0d0a57cf.
- Walk inv 10: with `stop-all!`'s wake commented out and the cap gone, the 10 default seeds failed seed 7 at `:stop-while-waiting` (`:a` waited 46 ms to its deadline). Green with the wake. The margin was 25 ms in that run and is 40 ms as committed, which is looser, so the run stays red (46 > 40).

Green at the end: `streaming-engine-test` (46), `streaming-engine-pull-test`, `output-thumbnail-test`, `output-runtime-test`, `show-time-test`, `comments-test`, `docs-test`, `or-defaults-test`; `output-runtime-walk-test` with the default 10 seeds (46 s); kondo `src test scripts` at warning: 0/0; `clj -M:mac-arm:reflection` passed (at 0d0a57cf; later changes are docstrings and tests only).

TLC `clj -M:tlc .agents/skills/verify-output-lifecycle`: exit 1, every row as recorded, before and after each Sync move. Outcome **in sync**: F1 and F5 touch only the thumbnail and the stats, which the model leaves out. F2's wake ends the loop's park, and the model already ends that park once `:running?` is false. So no action, invariant or Recorded cell moved, and no break check was needed.

## Deviations

- The named engine test uses a stand-in signal, so its red is deterministic: with the real signal and the old 5 ms cap, a stop was already seen within 5 ms. The real signal's wake is covered by `frame-signal-wake-ends-a-wait-that-should-stop-test`. Walk inv 10 covers both together.
- Inv 10 holds for every stop in the walk, not only for `:stop-while-waiting`. It fires only when the stop came more than 40 ms before the wait's deadline, so a loaded machine's late wake doesn't count.
- `:stop-while-waiting` turns the walk's clock on and streams before it pauses the ticks; without that, the default seeds hit it with nothing waiting.
- `:stop` gave up 3 of its 9 weight points to the new step, so the seeds walk other paths than before.
- F5 in the pull loop: the send's stats write also stamps the attempt, but the per-iteration `:queued-points`/`:lead-us` write stays.
- `:last-attempt-ns` after a send is the send's time, a few µs before the loop's `now`.
- An added NEW test beyond §8: `one-stats-update-per-frame-test`.

## Left

- Bytes per frame after F5 are **unverified**: no scorecard or probe in this lane. The integrator's scorecard and live probe should measure them (review: 4.8 KB a frame before).
- `OUTPUT_WALK_SEEDS=200` at integration.
