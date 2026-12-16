---
name: verify-output-lifecycle
description: Model-check the output lifecycle (a projector's streaming thread, Stop's stop-all! and close, the output-status poll, the lifecycle thread's start and drain! on quit) with TLC against three promises - dark before close (C-13), no driver call after :close! or a reopen throw (C-3, C-4, C-8), and no engine left running after drain!. Use before changing or reviewing src/laser_show/backend/streaming_engine.clj, src/laser_show/backend/output_runtime.clj or §1.4/§1.7 of docs/OUTPUT_DRIVERS.md, when output-runtime-walk-test fails a seed with C-13, C-3 or "drain! left", or when asked whether a stop, close or drain ordering is safe.
---

# Verify the output lifecycle

Two TLA+ models of the steps where the output's threads meet, checked by TLC over every order of those steps. `OutputEngine.tla` is one engine: its streaming thread (`output-streaming-<id>`), one Stop (`stop-all!` on the lifecycle thread), the `output-close-<id>` threads and the `output-status` poll. `OutputRuntime.tla` is the runtime around it: the lifecycle thread's sync that starts the engine, a Stop command, and one `drain!`. Read `docs/FORMAL_VERIFICATION.md` first if you have never used a model here: it says what a model is, why it drifts, and the seven kinds of change that need a model change.

## Run it

```sh
clj -M:tlc .agents/skills/verify-output-lifecycle
```

About 15 s on an Apple-silicon Mac (OutputEngine about 205,000 states, OutputRuntime a few hundred). Run it from the repo root. Exit 1 means an invariant broke, and **today it is 1**: the model found real orderings in the code that break the promises (Phase 2 of `plans/2026-12-15-formal-verification/`, replayed against the real engine in `as-built-p2.md` there). Each is a finding, reported and not fixed (each gets a tier-2 plan). So compare your run with this one, at the sync commit:

| Invariant | Result at sync | Finding |
|---|---|---|
| `DarkBeforeClose` (P1) | BREAKS in 14 steps | FV1: a lit send that returns between the cutoff and the deadline leaves no `[]` before the close |
| `DarkTailOfThree` (P1b) | BREAKS in 14 steps | the same trace; also a tail `[]` stuck across the cutoff (FV2) |
| `NoLoopCallAfterClose` (P2a) | BREAKS in 10 steps | FV3: a lit `:send-frame!` after `:close!` once the join gave up |
| `NoTailCallAfterClose` (P2b) | BREAKS in 14 steps | FV4: a tail `[]` after `:close!` |
| `NoStatusAfterClose` (P2c) | BREAKS in 9 steps | FV5: `:status` after `:close!` (real-peers F1) |
| `NoCallAfterReopen` (P2d) | BREAKS in 9 steps | FV6: `:status` after a `{:reopen? true}` throw (F1's C-8 half) |
| `CloseAtMostOnce` (P2e) | holds | |
| `NothingRunsAfterDrain` (P3a) | BREAKS in 9 steps | FV7: `drain!` returns while an engine runs |
| `NoSessionOpenAfterDrain` (P3b) | BREAKS in 10 steps | FV7 |

A row that changes (a break that now holds, a hold that breaks, a different trace or step count) after your change is the thing to read. When a finding's fix lands, its row becomes `holds` in that fix's branch.

## Does my change touch the model?

The model never reads `src/`. The runner's last line lists every covered file changed since the sync commit (and any uncommitted edit). For each change it lists, find the steps it touches in the step table below and check it against the seven triggers in `docs/FORMAL_VERIFICATION.md` ("When the model has to change"). In this code, a change touches the model when it:

- moves, adds or removes a read or write of `:running?`, `:session`, `:stop-deadline`, `!registry`, `!runtime` or `!queue`, or a driver call (`:open`, `:ready?`, `:send-frame!`, `:on-error`, `:close!`, `:status`), on any thread;
- changes a guard: `in-time?`, `keep-running?`, a `compare-and-set!`, `closed?`, the `when @running?` checks, `stopped?` in `stop-engines!`;
- changes what happens when a wait ends: `join-within`, `park-until`'s predicate, `stop-lifecycle!`'s waits, the tail's `cutoff`;
- changes C-3, C-4, C-8, C-9, C-10 or C-13 in `docs/OUTPUT_DRIVERS.md` §1.7.

It doesn't when it changes only frame content, the safety stage, stats, logging, status words, `output-errors`, the thumbnail's run tokens, or a constant's milliseconds. Then move the sync commit (below) and nothing else.

## The step table

Each action is one atom operation, one guard read or one driver call in the code. The runner prints a trace in these words.

| Action | Step in the code | Covers |
|---|---|---|
| `OpenSeesRunning` | `laser-show.backend.streaming-engine/open-session!` reads `@running?` true and calls the driver's `:open` | P2 |
| `OpenSeesStopped` | `open-session!` reads `@running?` false: `run-engine` returns and the streaming thread ends | P1 |
| `OpenReturns` | `:open` returns a session, and `open-session!` does `reset!` of `:session` to it | P2 |
| `OpenRechecks` | `open-session!`'s second `@running?`: true goes to `laser-show.backend.streaming-engine/streaming-loop`; false CASes `:session` to nil, closes it on `output-close-<id>` and ends the thread | P2 |
| `LoopSeesRunning` | `streaming-loop` reads `@running?` true (the `while`, then the `when` after its park) and goes on to `:ready?` or the frame provider | P1, P2 |
| `LoopEnds` | `streaming-loop` reads `@running?` false, or `reopen` is set: to `drop-session!` after a reopen, to `send-dark-tail!` when a frame went out and the last didn't throw, else the thread ends | P1 |
| `LoopReady` | the loop's `:ready?` (`await-ready!`, a device-paced driver); false skips the frame | P2 |
| `SendLit` | the frame provider has returned and the loop's `:send-frame!` of a lit frame starts | P1, P2 |
| `SendReturns` | that `:send-frame!` returns: `last-sent` set, `last-threw` false | P1 |
| `SendThrows` | that `:send-frame!` throws: `last-threw` true; with `@running?` true, on to `:on-error` | P1 |
| `SendThrowsReopen` | that `:send-frame!` throws `{:reopen? true}`: with `@running?` true, `reopen` is set | P2 |
| `OnError` | the loop's `:on-error` | P2 |
| `SendRecovery` | the loop's `:send-frame!` of `[]` after an error, which returns or throws | P1, P2 |
| `DropSession` | `laser-show.backend.streaming-engine/drop-session!` CASes `:session` from this session to nil and closes it; `open-session!` again after `REOPEN_MS` | P2 |
| `TailInTime` | `laser-show.backend.streaming-engine/send-dark-tail!`'s `in-time?` is true: before `cutoff`, and `:session` still holds this session | P1, P2 |
| `TailEnds` | `send-dark-tail!` ends: `DARK_FRAMES` went, or `in-time?` is false; the streaming thread ends | P1 |
| `DarkReady` | `laser-show.backend.streaming-engine/dark-frame!`'s `:ready?` (a device-paced driver); false skips this `[]` | P2 |
| `SendDark` | `dark-frame!`'s `:send-frame!` of `[]` starts | P1, P2 |
| `SendDarkReturns` | that `[]` returns; the tail parks for the next | P1 |
| `SendDarkThrows` | that `[]` throws; the tail ends | P1 |
| `StopSetsDeadline` | `laser-show.backend.streaming-engine/stop-all!` resets `:stop-deadline` to now + `STOP_JOIN_MS` | P1 |
| `StopClearsRunning` | `stop-all!`'s `compare-and-set!` of `:running?` from true to false | P1, P2, P3 |
| `JoinEnds` | `stop-all!`'s `join-within` returns because the streaming thread ended | P1, P3 |
| `JoinTimesOut` | `join-within` runs out at the stop's deadline with the thread alive: "closing its session under it" | P1, P2 |
| `JoinInterrupted` | `join-within` is interrupted (`drain!`'s `shutdownNow` on the lifecycle thread) with the thread alive | P1, P2 |
| `JoinGivesUp` | `join-within` runs out or is interrupted with the thread alive | P3 |
| `CloseClearsSession` | `stop-all!`'s `close!`: `reset-vals!` of `:session` to nil, then `close-session!` starts `output-close-<id>` | P1, P2, P3 |
| `PassCutoff` | time passes `send-dark-tail!`'s `cutoff`, the stop's deadline less a quarter of a frame interval | P1 |
| `PassDeadline` | time passes the stop's deadline | P1, P2 |
| `DriverClose` | the driver's `:close!` on `output-close-<id>` (`close-session!`) | P1, P2 |
| `StatusReadsSession` | `laser-show.backend.streaming-engine/poll-driver-status!` reads `:session`, on `output-status` | P2 |
| `StatusSeesRunning` | `poll-driver-status!` has a session and reads `@running?` true | P2 |
| `StatusSkips` | `poll-driver-status!` has no session, or reads `@running?` false: no `:status` | P2 |
| `StatusCall` | `poll-driver-status!` calls the driver's `:status` | P2 |
| `SubmitStop` | `laser-show.backend.output-runtime/submit-stop!` queues `:stop` under `lock`, unless closed | P3 |
| `SyncSeesOpen` | `sync!`'s `(when-not (closed?) …)` is true: on to `start-engine!` | P3 |
| `SyncSeesClosed` | `sync!`'s `(when-not (closed?) …)` is false: nothing starts | P3 |
| `RegisterEngine` | `start-engine!`'s `register!`: under `lock`, the entry joins `!registry` unless the runtime is closed | P3 |
| `StartEngine` | `start-engine!`'s `se/start!`: `:running?` true, and the streaming thread starts | P3 |
| `ClosedRecheck` | `start-engine!`'s `(when (closed?) (stop-engines! [id]))` | P3 |
| `RunNext` | `run-next!` takes the next queued command off `!queue` | P3 |
| `EngineOpens` | the engine's streaming thread opens its session while `:running?` is true (`open-session!`) | P3 |
| `EngineEnds` | the engine's streaming thread sees `:running?` false and ends | P3 |
| `StopEnginesFinds` | `stop-engines!` finds the entry in `!registry`; none means it returns | P3 |
| `StopAllCas` | `se/stop-all!`'s `compare-and-set!` of `:running?`: false means nothing to stop | P3 |
| `StopEnginesDissoc` | `stop-engines!`'s `swap!` drops the entry when its engine was stopped or isn't running | P3 |
| `DrainCloses` | `laser-show.backend.output-runtime/drain!` under `lock`: `!queue` emptied, `!runtime` closed | P3 |
| `DrainWaitEnds` | `stop-lifecycle!`'s `awaitTermination` returns: the lifecycle thread is idle | P3 |
| `DrainWaitGivesUp` | its waits run out or are interrupted (timeout-ms, then `shutdownNow` and `CLOSE_MS`) | P3 |
| `DrainStops` | `drain!`'s `stop-engines!` of every key in `!registry` | P3 |

## The invariants

| Invariant | Property | Says | Harm on stage |
|---|---|---|---|
| `DarkBeforeClose` | P1 | When Stop closes a session and its wait for the streaming thread didn't give up, the last frame that session was sent is `[]`, if it was sent one and the last send didn't throw (C-13, the owner's reading, Q2 A) | a DAC whose close is lost holds a lit picture after Stop |
| `DarkTailOfThree` | P1b | The same, with the last `DARK_FRAMES` sends all `[]`: the recording driver's stricter form, reported, not the promise | fewer than 3 `[]` before the close |
| `NoLoopCallAfterClose` | P2a | No `:ready?`, `:send-frame!` or `:on-error` from the streaming loop starts on a session after its `:close!` began (C-3) | a lit frame reaches a closed DAC: its last picture is lit |
| `NoTailCallAfterClose` | P2b | No `:ready?` or `[]` from the dark tail starts after `:close!` (C-3) | a driver's freed handle is used |
| `NoStatusAfterClose` | P2c | No `:status` starts on a session after its `:close!` began (C-3, C-9) | an add-on's `:status` runs on a handle it freed |
| `NoCallAfterReopen` | P2d | After a `{:reopen? true}` throw, the session gets nothing but its `:close!` (C-8) | a dead session is polled |
| `CloseAtMostOnce` | P2e | `:close!` runs at most once per session (C-4) | a double free in a driver |
| `NothingRunsAfterDrain` | P3a | From the moment `drain!` returns, no engine's `:running?` is true | a projector streams after Quit, and nothing can stop it |
| `NoSessionOpenAfterDrain` | P3b | From the moment `drain!` returns, every session opened is closed or being closed | a DAC is never closed |

Sync: `a0d02b10` (src/ is unchanged from 6f7df0f4 at it; move it only after confirming the models describe the code at the new commit, in a commit of its own)

Covers: `src/laser_show/backend/streaming_engine.clj`, `src/laser_show/backend/output_runtime.clj`,
  `docs/OUTPUT_DRIVERS.md` §1.4 and §1.7

Bounds: one engine; at most 2 sessions (one reopen); 2 lit frames; `DARK_FRAMES` = 3; one Stop; the status poll any number of times; a driver that is device-paced or not (both are checked). The runtime: one projector, one sync that starts it, at most one Stop command, one `drain!`.

Time: abstract. `PassCutoff` and `PassDeadline` turn on once each, in that order, after the stop sets its deadline, and only while no thread is mid-way through straight-line code: a thread may be in a driver call, the frame provider, `:open` or a join, but not between `reset!` of `:session` and the second `@running?`, between `in-time?` and its `[]`, inside `stop-all!` between the deadline and the CAS or between the join and `close!`, mid-way through `poll-driver-status!`, or in a park that `@running?` or `in-time?` ends (the tail's parks end before the cutoff). So every timing a slow driver or frame provider can cause is in the model; a thread stalled between two instructions for longer than a quarter interval (a GC pause) is not. Interleavings are not limited: two threads' steps come in any order.

Left out: frame content and the safety stage; pacing, the keepalive and `await-gap!`; `:open` or `:ready?` throwing (a retry is a delay); a tail park that overshoots the cutoff; the close thread's `CLOSE_MS` wait; stats, `output-errors` and the thumbnail's run tokens; IDN's own close pair; two engines sharing one stop deadline; a sync that stops a stale engine or restarts one; `open!` after `drain!`. In `OutputRuntime` the engine is only its `:running?`, its thread and its session.

## A red result: a bug, or the model?

A trace is a list of steps in the table's words, in the order TLC found them; each step names a line you can open. Replay it against the real engine before you call it either:

1. Write a one-shot namespace under `~/scratch/` (never `test/`) that builds an engine with `laser-show.backend.streaming-engine/create-driver-engine` over `laser-show.output.recording-driver/recording-driver`, and run it with the test classpath: `clojure -Sdeps '{:aliases {:replay {:extra-paths ["<dir>"] :main-opts ["-m" "<ns>"]}}}' -M:mac-arm:test:replay` (your platform's alias for `mac-arm`).
2. Hold each thread where the trace says, at a point that is the app's own step, never inside the recorder's check: the frame provider waiting on a promise (`LoopSeesRunning` with the loop in the provider); the recorder's `:result` fn, which runs inside `:send-frame!` (a stuck send); `:on-open` (a stuck `:open`); `:fail-send?` returning `{:reopen? true}`; a validator on the engine's `:stats` atom (the streaming thread between `reset!` of `:session` and the second `@running?`); `with-redefs-fn` on a private fn at its entry (`#'laser-show.backend.streaming-engine/dark-frame!`, `#'laser-show.backend.streaming-engine/drop-session!`), or on `laser-show.output.driver/with-loader` for one thread by name (`output-status`, `output-close-<id>`) to hold it just before the driver call; `with-redefs` on `laser-show.backend.streaming-engine/start!` or `laser-show.backend.streaming-engine/stop-all!` for the lifecycle and drain threads. Name a thread that calls the driver as the app does (`output-lifecycle`, `output-status`), or the recorder reports C-7.
3. Run the stop on its own thread, and interrupt that thread for `JoinInterrupted`. Read `laser-show.output.recording-driver/violations` and the recorder's `:calls`.

Steps that commute (neither reads what the other writes) may be replayed in either order; say so. If every step happens and the recorder (or the state you read) shows the break, it's a bug in the code: report it with the trace and the replay, and plan its fix on its own (tier 2; a fix to the dark tail asks the owner, AGENTS.md § Safety Stage). If a step can't happen in the code, the model is wrong: fix the action from the code, say what was wrong, and rerun. Never weaken an invariant to make a run pass. `plans/2026-12-15-formal-verification/as-built-p2.md` has the replays of every trace above, with their output.

The walk's C-13 failure (tech-debt G1) is most often H1: a stop whose join was interrupted mid-tail, where the streaming thread ends before `output-close-<id>` reaches `:close!`, so the recording driver's stand-in for "the app gave up" (the sender thread isn't alive at `:close!`) misses it. The model calls that case exempt (`JoinInterrupted` sets `joinGaveUp`). FV1 and FV2 give the same recorder message.

## When to change this model

`docs/FORMAL_VERIFICATION.md` says when and why, with an example of each trigger from this code ("Models in this repo"). In short: when the runner lists a covered change that alters a step, its order, a guard, a wait's outcome, shared state or a promise, change the action from the code (one action per atom operation, guard read or driver call; names from the code, no comments in the specs), update its row here, rerun, and show the changed check can still fail: break the code the way the invariant guards against, uncommitted, change the model to match, see TLC go red, then `git restore` both. Then move the `Sync:` commit to the commit you confirmed, in a commit of its own. For drift that built up over several commits, use the `maintain-formal-verification-skill` skill.
