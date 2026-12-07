# drain! on an interrupted thread still closes every engine

**Status:** In progress (lane `interrupts/output-runtime`; built in 99329b16, awaiting the integrator's 200-seed sweep)   **Last verified against:** 961dcba0
**Depends on:** none   **Supersedes:** none   **Related findings:** none

Tier 2 (the engine lifecycle: stop). **Owner question:** must files, add-ons or bridges made before this change still work? It doesn't apply: no saved file, add-on API, driver contract (C-1…C-11) or wire format changes.

## Start here
Built and green at the default seeds. Next is the integrator's `OUTPUT_WALK_SEEDS=200` sweep, then delete this plan (rule 11).

## 1. Current behaviour (at 961dcba0)
- `drain!` (`backend/output_runtime.clj:424`) closes the runtime, then calls `.awaitTermination` on the lifecycle executor (`:445`, and `:448` after `.shutdownNow`) with no catch, and only then `stop-engines!` (`:449`, `:126`) and the `!intent` reset (`:450`).
- Callers: `app/stop-streaming!` (`app.clj:354`, catches `Exception` and logs it), the shutdown hook `output-drain-on-shutdown` (`output_runtime.clj:459`), and test fixtures.
- An interrupted caller (before or during the wait) gets an `InterruptedException` out of `drain!`: no engine is stopped, every projector keeps streaming, `:wanted` stays set, and the runtime is already `:closed`, so no later submit stops them either. Breaks "a failure goes dark".
- Other waits checked: `streaming-engine/stop-all!` (`streaming_engine.clj:805`) waits only through `join-within` (`:654`), which catches the interrupt and restores the flag, so it never throws; but on a thread whose flag is set every join and `close-session!` (`:664`) wait returns at once, so the close pairs go out after the call returns. `run-next!` (`output_runtime.clj:208`) and `publish-status!` (`:349`) catch `Throwable`. No other `.join`, `deref` or await in the file.

## 2. Root cause
The two awaits treat an interrupt as fatal, and the release work comes after them instead of after a catch.

## 3. Reuse / extend
| Existing thing | How it's reused |
|---|---|
| `join-within` (`streaming_engine.clj:654`) | its rule: catch, finish, restore the flag |
| `worker/stop!` (`common/worker.clj:69`) | not reused: it gives no CLOSE_MS after `.shutdownNow`, which `drain!` promises the interrupted command |

## 4. Changes per namespace
- `laser-show.backend.output-runtime`: `await-termination` **NEW** (`:424`, the await as `:done`/`:timeout`/`:interrupted`), `stop-lifecycle!` **NEW** (`:434`, the two waits; true if interrupted). `drain!` (`:451`): an interrupt ends the wait for the running command as a timeout does (`.shutdownNow`, then up to CLOSE_MS), clears the flag, runs `stop-engines!` with stop-all!'s full joins and closes, resets intent, and sets the flag again in a `finally`. Same return value (nil); logging unchanged (the timeout warning only on a real timeout).
- `streaming-engine/stop-all!`: unchanged; already interrupt-safe.

## 5. State placement
None new. `!registry`, `!intent`, `!runtime` (runtime atoms) are written as before.

## 6. Events and effects
None.

## 7. Rule and invariants
- `drain!` never throws `InterruptedException`; after it returns the registry is empty, nothing is wanted, nothing pending, every IDN sender has sent its close pair, and the caller's flag is set iff it was interrupted (before, during, or during the closes).

| Caller | Before | After |
|---|---|---|
| flag set, 3 engines streaming | throws, 3 keep streaming | returns nil, 3 closed, flag set |
| interrupted 50 ms into a sync's wait | throws, intent wanted 3 | returns nil, registry empty, flag set |
| not interrupted | unchanged | unchanged |

## 8. Tests
- `laser-show.backend.output-lifecycle-test/drain-interrupted-before-it-closes-every-engine-test` and `/drain-interrupted-during-a-slow-sync-closes-every-engine-test` (fake DAC; drain! on its own thread, `interrupted-drain!`).
- Walk step: `:drain` draws `:interrupt` nil, `:before` or `:during` (10 ms in) (`output_runtime_walk_test.clj:398`, `drain-on-a-thread!` `:408`); the step notes a throw, a lost flag, a registry entry or a wanted projector left. The default seeds take 3 `:before`, 2 `:during`, 3 plain.

## 9. Out of scope
- `stop-all!` on the lifecycle thread after `.shutdownNow` (flag set) skips its joins, so its close pairs go out on `output-close-<id>` threads after it returns; `drain!`'s own `stop-engines!` is what waits now. Refactor in place (rule 12).
