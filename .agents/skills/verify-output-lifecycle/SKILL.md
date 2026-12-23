---
name: verify-output-lifecycle
description: Model-check the output lifecycle (a projector's streaming thread, Stop's stop-all! and close, the output-status poll, the lifecycle thread's start and drain! on quit) with TLC against three promises - dark before close (C-13), no driver call after :close! or a reopen throw (C-3, C-4, C-8), and no engine left running after drain!. Use before changing or reviewing src/laser_show/backend/streaming_engine.clj, src/laser_show/backend/output_runtime.clj or §1.4/§1.7 of docs/OUTPUT_DRIVERS.md, when output-runtime-walk-test fails a seed with C-13, C-3 or "drain! left", or when asked whether a stop, close or drain ordering is safe.
---

# Verify the output lifecycle

Two TLA+ models of the steps where the output's threads meet, checked by TLC over every order of those steps. `OutputEngine.tla` is one engine: its streaming thread (`output-streaming-<id>`), one Stop (`stop-all!` on the lifecycle thread) and a second after it (`drain!`'s), the `output-close-<id>` threads and the `output-status` poll. `OutputRuntime.tla` is the runtime around it: the lifecycle thread's sync that starts the engine, a Stop command, and one `drain!`. Read `docs/FORMAL_VERIFICATION.md` first if you have never used a model here: it says what a model is, why it drifts, and the seven kinds of change that need a model change.

## Run it

```sh
clj -M:tlc .agents/skills/verify-output-lifecycle
```

About 2 minutes on an Apple-silicon Mac (OutputEngine 8,014,900 states and a rerun for each break, OutputRuntime 696). Run it from the repo root. The runner compares each invariant's result with its Recorded cell in the invariant table below, prints `as recorded` or `CHANGED (recorded: …)` on each row, and prints a trace id beside each break: the first 8 hex digits of the SHA-256 of the trace's action names, steps 1 to N, joined by one space. Its exit code:

- **0**: every invariant holds, as recorded.
- **1**: at least one breaks, and every result is as recorded: only the known findings. **Today it is 1.**
- **3**: a result differs from its Recorded cell (a break that now holds, a hold that breaks, another step count or trace id), or an invariant has no row or no Recorded cell. This is the one to read.
- **2**: a tool error (a parse error, a TLC crash, a cut-off trace, an unknown sync commit, a bad jar). 2 wins over 3, and 3 over 1.

Each break today is a finding in the code, reported and not fixed: each gets a tier-2 plan of its own, starting from its replay (below) as the red-first test. When a finding's fix lands, its fix branch changes the row's Recorded cell to `holds` (or to the next path's break) in the same commit.

## Does my change touch the model?

The model never reads `src/`. The runner's last line lists every covered file changed since the sync commit (and any uncommitted edit). For each change it lists, find the steps it touches in the step table below and check it against the seven triggers in `docs/FORMAL_VERIFICATION.md` ("When the model has to change"). In this code, a change touches the model when it:

- moves, adds or removes a read or write of `:running?`, `:session`, `:stop-deadline`, `!registry`, `!runtime` or `!queue`, or a driver call (`:open`, `:session-info`, `:ready?`, `:buffer-state`, `:send-frame!`, `:on-error`, `:close!`, `:status`), on any thread;
- changes a guard: `in-time?`, `late?`, `keep-running?`, a `compare-and-set!`, `closed?`, the `when @running?` checks (`send-provided!`'s before each send among them), the pull loop's room skip, `last-threw`, `stopped?` in `stop-engines!`;
- changes what happens when a wait ends: `join-until`, `park-until`'s predicate, `stop-lifecycle!`'s waits and its `shutdownNow`, the tail's `cutoff` and `late-by`;
- changes C-3, C-4, C-8, C-9, C-10 or C-13 in `docs/OUTPUT_DRIVERS.md` §1.7, or the pull loop's steps in §1.6a.

It doesn't when it changes only frame content, the safety stage, stats, logging, status words, `output-errors`, the thumbnail's run tokens, or a constant's milliseconds. Then move the sync commit (below) and nothing else.

## The step table

Most actions are one atom operation, one guard read or one driver call in the code. Some join a few steps that no other thread can come between: `LoopSeesRunning` (two `@running?` reads and the park between them), `BufferStateReturns` (the return and the reads that pick the next step), `RegisterAndStart` and `DrainWaitGivesUp`; and `SendRecovery` and `StatusCall` are a driver call's start and its return in one step ("Left out" says when that matters). Every other driver call is two actions, its start and its return, so a close can come while it runs; the start is checked against the close. The runner prints a trace in these words.

| Action | Step in the code | Covers |
|---|---|---|
| `OpenSeesRunning` | `laser-show.backend.streaming-engine/open-session!` reads `@running?` true and calls the driver's `:open`, after its park (the start's `open-after-ms`, a slot of `laser-show.backend.output-runtime/OPEN_STAGGER_MS` per projector started by one sync, or `REOPEN_MS` after a reopen), which only ends early on `@running?` false: time isn't modelled, so the park is any interleaving before this read | P2 |
| `OpenSeesStopped` | `laser-show.backend.streaming-engine/open-session!` reads `@running?` false: `laser-show.backend.streaming-engine/run-engine` returns and the streaming thread ends | P1 |
| `OpenReturns` | `:open` returns a session, and `laser-show.backend.streaming-engine/open-session!` does `reset!` of `:session` to it; on to `:session-info` when the driver has one | P2 |
| `SessionInfoCall` | `laser-show.backend.streaming-engine/open-session!`'s `laser-show.backend.streaming-engine/session-info` calls the driver's `:session-info`, before the second `@running?` | P2 |
| `SessionInfoReturns` | that `:session-info` returns or throws (logged); on to the second `@running?` | P2 |
| `OpenRechecks` | `laser-show.backend.streaming-engine/open-session!`'s second `@running?`: true goes to `laser-show.backend.streaming-engine/streaming-loop`; false CASes `:session` to nil, closes it with `laser-show.backend.streaming-engine/close-session!` and ends the thread | P2 |
| `LoopSeesRunning` | `laser-show.backend.streaming-engine/streaming-loop` (a push driver) reads `@running?` true (the `while`, then the `when` after its park: the frame-signal's `:await`, which `:wake!` ends once `:running?` is false, or `park-until`) and goes on to `:ready?` or the frame provider | P1, P2 |
| `LoopEnds` | either loop reads `@running?` false, or `reopen` is set, and `laser-show.backend.streaming-engine/end-loop!` runs: to `laser-show.backend.streaming-engine/drop-session!` after a reopen, to `laser-show.backend.streaming-engine/send-dark-tail!` when a frame went out and `last-threw` is false, which reads `:stop-deadline` once, else the thread ends | P1 |
| `LoopReady` | the loop's `:ready?` in `laser-show.backend.streaming-engine/await-ready!` (a device-paced driver) starts | P2 |
| `LoopReadyReturns` | that `:ready?` returns: true goes to the frame provider, false skips the frame | P1, P2 |
| `LoopReadyThrows` | that `:ready?` throws: `laser-show.backend.streaming-engine/recover!` sets `last-threw`; with `@running?` false, back to the loop's test; a `{:reopen? true}` sets `reopen`; else on to `:on-error` | P1, P2 |
| `PullSeesRunning` | `laser-show.backend.streaming-engine/pull-loop` (a buffered driver) reads `@running?` true and `reopen` false in its `while`, and goes on to `:buffer-state` | P1, P2 |
| `LoopBufferState` | the pull loop's `:buffer-state` starts | P2 |
| `BufferStateReturns` | that `:buffer-state` returns, known or unknown (nil or not finite): `laser-show.backend.streaming-engine/pull-step` (only while `@running?`) or push pacing picks a send (a budget, the keepalive, an unknown queue's frame interval) or a park that `@running?` ends (a full queue, an unknown queue's wait) | P1, P2 |
| `LoopBufferStateThrows` | that `:buffer-state` throws: `laser-show.backend.streaming-engine/recover!`, as in `LoopReadyThrows`; then a park of one interval that `@running?` ends | P1, P2 |
| `SendSeesRunning` | the frame provider has returned, and `laser-show.backend.streaming-engine/send-provided!`'s `(when (and frame @running?) …)` reads `@running?` true, after `prepare` (the gap's park, the pull loop's room check) | P1, P2 |
| `SendSkipped` | that `@running?` read is false, or (a buffered driver) `prepare` dropped a frame longer than the room and the loop parks for the drain: no send, `last-sent` kept | P1, P2 |
| `SendLit` | the loop's `:send-frame!` of a lit frame starts (`laser-show.backend.streaming-engine/send-frame!`), in either loop | P1, P2 |
| `SendReturns` | that `:send-frame!` returns: `last-sent` set, `last-threw` false | P1 |
| `SendThrows` | that `:send-frame!` throws: `last-threw` true; with `@running?` true, on to `:on-error` | P1 |
| `SendThrowsReopen` | that `:send-frame!` throws `{:reopen? true}`: with `@running?` true, `reopen` is set | P2 |
| `OnError` | `laser-show.backend.streaming-engine/recover!`'s `:on-error` starts | P2 |
| `OnErrorReturns` | that `:on-error` returns or throws; on to the gap's park, which `@running?` ends | P2 |
| `SendRecovery` | `laser-show.backend.streaming-engine/recover!`'s `laser-show.backend.streaming-engine/send-frame!` of `[]` after an error, with no `@running?` read first, which returns or throws | P1, P2 |
| `DropSession` | `laser-show.backend.streaming-engine/drop-session!` CASes `:session` from this session to nil and closes it; `laser-show.backend.streaming-engine/open-session!` again after `REOPEN_MS` | P2 |
| `TailInTime` | `laser-show.backend.streaming-engine/send-dark-tail!`'s `in-time?` is true: before `cutoff` (the deadline it read, less a quarter of a frame interval), and `:session` still holds this session | P1, P2 |
| `TailLate` | `laser-show.backend.streaming-engine/send-dark-tail!`'s `in-time?` is false for its first `[]` and `late?` is true: before `late-by` (the deadline it read, less `LATE_DARK_MARGIN_MS` or an eighth of a frame interval), and `:session` still holds this session; on to the late `:ready?`, or the `[]` at once | P1, P2 |
| `LateReady` | `late-ready?`'s one `:ready?` starts (a device-paced driver), with no poll | P2 |
| `LateReadyReturns` | that `:ready?` returns, and `late?` is read again: true to both goes to the `[]`, else the tail ends with none | P1, P2 |
| `TailEnds` | `laser-show.backend.streaming-engine/send-dark-tail!` ends: `DARK_FRAMES` went, or `in-time?` is false after the first `[]`, or both `in-time?` and `late?` are false for it; the streaming thread ends | P1 |
| `DarkReady` | `laser-show.backend.streaming-engine/dark-frame!`'s `:ready?` starts (a device-paced driver, `laser-show.backend.streaming-engine/await-ready!` with `in-time?`); a buffered driver's tail asks nothing | P2 |
| `DarkReadyReturns` | that `:ready?` returns: true goes to the `[]` with no `in-time?` read first, false skips this `[]` | P1, P2 |
| `SendDark` | `laser-show.backend.streaming-engine/dark-frame!`'s `:send-frame!` of `[]` starts, the tail's or the late one | P1, P2 |
| `SendDarkReturns` | that `[]` returns; the tail parks for the next | P1 |
| `SendDarkThrows` | that `[]` throws, plain or `{:reopen? true}`: `laser-show.backend.streaming-engine/dark-frame!` catches it and the tail ends | P1, P2 |
| `StopSetsDeadline` | `laser-show.backend.streaming-engine/stop-all!`'s `laser-show.backend.streaming-engine/stop-engine!`, under the lock on `:stop-deadline` that `laser-show.backend.streaming-engine/start!` shares, resets `:stop-deadline` to now + `STOP_JOIN_MS` while `:running?` is true | P1 |
| `StopClearsRunning` | `laser-show.backend.streaming-engine/stop-engine!`'s `compare-and-set!` of `:running?` from true to false, under the same lock; the stopping engines' frame-signal `:wake!` follows, before the first join | P1, P2, P3 |
| `StopAgain` | a second `laser-show.backend.streaming-engine/stop-all!` (`drain!`'s after a user's), after the first's CAS: `laser-show.backend.streaming-engine/stop-engine!` finds `:running?` false, so it leaves `:stop-deadline` and its CAS fails; it joins and closes nothing | P1 |
| `JoinEnds` | `laser-show.backend.streaming-engine/join-until` returns because the streaming thread ended, before the stop's deadline | P1, P3 |
| `JoinTimesOut` | `laser-show.backend.streaming-engine/join-until` runs out at the stop's deadline with the thread alive: "closing its session under it" | P1, P2 |
| `JoinGivesUp` | `laser-show.backend.streaming-engine/join-until` runs out or is interrupted with the thread alive; once `drain!` has interrupted the lifecycle thread, at once | P3 |
| `CloseClearsSession` | `laser-show.backend.streaming-engine/stop-all!`'s `laser-show.backend.streaming-engine/close!`: `reset-vals!` of `:session` to nil, then `laser-show.backend.streaming-engine/close-session!` starts `output-close-<id>` | P1, P2, P3 |
| `CloseWaitEnds` | `laser-show.backend.streaming-engine/close-session!`'s `join-until` of `output-close-<id>` ends: `:close!` returned or `CLOSE_MS` ran out; an interrupt doesn't shorten it | P3 |
| `PassCutoff` | time passes `laser-show.backend.streaming-engine/send-dark-tail!`'s `cutoff`, the first stop's deadline less a quarter of a frame interval | P1 |
| `PassLateBy` | time passes `late-by`, the first stop's deadline less the late margin; also while a thread is between `late?` and the call it guards (a few instructions, which the margin is there to cover) | P1, P2 |
| `PassDeadline` | time passes the first stop's deadline, and `late-by` with it | P1, P2 |
| `DriverClose` | the driver's `:close!` on `output-close-<id>` (`laser-show.backend.streaming-engine/close-session!`) | P1, P2 |
| `StatusReadsSession` | `laser-show.backend.streaming-engine/poll-driver-status!` reads `:session`, on `output-status` | P2 |
| `StatusSeesRunning` | `laser-show.backend.streaming-engine/poll-driver-status!` has a session and reads `@running?` true | P2 |
| `StatusSkips` | `laser-show.backend.streaming-engine/poll-driver-status!` has no session, or reads `@running?` false: no `:status` | P2 |
| `StatusCall` | `laser-show.backend.streaming-engine/poll-driver-status!` calls the driver's `:status` | P2 |
| `SubmitStop` | `laser-show.backend.output-runtime/submit-stop!` queues `:stop` under `lock`, unless closed | P3 |
| `SyncSeesOpen` | `laser-show.backend.output-runtime/sync!`'s `(when-not (closed?) …)` is true: on to `laser-show.backend.output-runtime/start-engine!` | P3 |
| `SyncSeesClosed` | `laser-show.backend.output-runtime/sync!`'s `(when-not (closed?) …)` is false: nothing starts | P3 |
| `RegisterAndStart` | `laser-show.backend.output-runtime/start-engine!`'s `laser-show.backend.output-runtime/register-and-start!`: under `lock`, unless the runtime is closed, the entry joins `!registry` and `laser-show.backend.streaming-engine/start!` sets `:running?` true and starts the streaming thread (it calls no driver, C-7); a `start!` that throws drops the entry under the same lock, and `:running?` stays false | P3 |
| `RunNext` | `laser-show.backend.output-runtime/run-next!` takes the next queued command off `!queue` | P3 |
| `EngineOpens` | the engine's streaming thread opens its session while `:running?` is true (`laser-show.backend.streaming-engine/open-session!`) | P3 |
| `EngineEnds` | the engine's streaming thread sees `:running?` false and ends | P3 |
| `StopEnginesFinds` | `laser-show.backend.output-runtime/stop-engines!` finds the entry in `!registry`; none means it returns | P3 |
| `StopAllCas` | `laser-show.backend.streaming-engine/stop-all!`'s `compare-and-set!` of `:running?`: false means nothing to stop | P3 |
| `StopEnginesDissoc` | `laser-show.backend.output-runtime/stop-engines!`'s `swap!` drops the entry when its engine was stopped or isn't running | P3 |
| `DrainCloses` | `laser-show.backend.output-runtime/drain!` under `lock`: `!queue` emptied, `!runtime` closed | P3 |
| `DrainWaitEnds` | `laser-show.backend.output-runtime/stop-lifecycle!`'s `laser-show.backend.output-runtime/await-termination` returns `:done`: the lifecycle thread is idle | P3 |
| `DrainWaitGivesUp` | one of `laser-show.backend.output-runtime/stop-lifecycle!`'s waits ends with the lifecycle thread busy: the first after `timeout-ms` (at once for `drain! 0` or an interrupted caller), the second after `CLOSE_MS`; then `shutdownNow` interrupts the lifecycle thread. Either may also end with the lifecycle thread stalled anywhere in a sync or between commands (`LifecycleStalls`: the OS not scheduling it) | P3 |
| `DrainStops` | `laser-show.backend.output-runtime/drain!`'s `laser-show.backend.output-runtime/stop-engines!` of every key in `!registry` | P3 |

## The invariants

The Recorded cell is what the runner compares with. A Recorded break is a known finding; its replay is in `replays/` (below).

| Invariant | Property | Recorded | Says | Finding, and the harm on stage |
|---|---|---|---|---|
| `DarkBeforeClose` | P1 | BREAKS in 13 steps, trace dbc8dc43 | When Stop closes a session and its wait for the streaming thread didn't give up, the last frame that session was sent is `[]`, unless C-13 exempts it: a `{:reopen? true}` throw, no frame sent, or a tail send that threw (C-13's text; the owner's reading, Q2 A) | The promise, broken today on five paths, each its own row below; the shortest is FV10's. A DAC whose close is lost holds a lit picture after Stop |
| `DarkTailOfThree` | P1b | BREAKS in 13 steps, trace dbc8dc43 | The same, with the last `DARK_FRAMES` sends all `[]`: the stricter form, reported, not the promise (the engine's own tail test pins it; the recording driver wants a dark frame last) | FV10's trace. FV2: a tail `[]` stuck across the cutoff leaves one `[]`, not three (model-only before; now `replays/fv2.clj`). The DAC is dark after it, so no harm under Q2 A |
| `DarkAfterLateFrame` | P1, FV1's path | BREAKS in 16 steps, trace 4597df05 | P1 for a session whose tail never got in time | FV1, narrowed: a lit send (or frame) that returns between the cutoff and the deadline left no `[]` before the close; `TailLate` sends one at once, unless it returns within the late margin (2 ms, or an eighth of an interval) of the deadline, this trace. A `[]` there could start after the close (`NoLateDarkAfterClose`). A late `[]` whose `:ready?` says no counts under FV8's row, not this one. Without `TailLate` it breaks in 16 steps, trace 4597df05; without `TailLate` and `TailEnds`' `~LateInTime` clause, in 15 steps, trace 27fe08ff |
| `DarkAfterPacedTail` | P1, FV8's path | BREAKS in 19 steps, trace 1a62248b | P1 for a session whose tail started in time, or late: `TailLate` sets this fate too | FV8: a device-paced driver whose `:ready?` says no through the tail gets no `[]`, on a plain Stop with nothing stuck (review-model R1a). The shortest is now the late `[]`'s one `:ready?` saying no (it was 20 steps, trace 5e8cbafe, through the in-time tail) |
| `DarkAfterReadyThrew` | P1, FV9's path | BREAKS in 18 steps, trace 568a4451 | P1 for a session whose loop `:ready?` threw last | FV9: a loop `:ready?` under way at Stop throws after the CAS; `last-threw` skips the tail (R1b) |
| `DarkAfterSendThrew` | P1, FV10's path | BREAKS in 13 steps, trace dbc8dc43 | P1 for a session whose loop send threw last | FV10: a loop send under way at Stop throws after the CAS; `last-threw` skips the tail. C-13 exempts only a tail send that throws; the recording driver's `send-threw?` exempts any, so it reports nothing (R3; an owner question) |
| `DarkAfterBufferStateThrew` | P1, FV12's path | BREAKS in 18 steps, trace 64b3e696 | P1 for a session whose pull loop's `:buffer-state` threw last | FV12: FV9 for a buffered driver, a `:buffer-state` under way at Stop throws after the CAS; `last-threw` skips the tail |
| `NoLoopCallAfterClose` | P2a | BREAKS in 16 steps, trace 9d07d56e | No `:ready?`, `:buffer-state` throw's `:on-error` or `:send-frame!` from either loop starts on a session after its `:close!` began (C-3) | FV3: an `:on-error` that outlasts Stop's deadline, then `recover!`'s `[]` to the closed session (a `:ready?`'s throw here; a send's or a `:buffer-state`'s goes the same way). The lit path FV3 first named, a frame built before Stop sent after the close, is closed by `send-provided!`'s `@running?` (44cf96d0): a driver's freed handle is used |
| `NoTailCallAfterClose` | P2b | BREAKS in 21 steps, trace 8cb759a4 | No `:ready?` or `[]` from the dark tail starts after `:close!` (C-3) | FV4: a device-paced driver's tail `:ready?` outlasts Stop's deadline, says yes after the close, and the `[]` goes to the closed session: a driver's freed handle is used |
| `NoLateDarkAfterClose` | P2b, the late `[]` | holds | No `:ready?` or `[]` of the late `[]` (`TailLate`) starts after `:close!` (C-3) | a freed handle used. Breaks with no `late?` after the late `:ready?` (21 steps, trace df8527df, a `:ready?` straddling the deadline), or with the late check against the deadline itself (17 steps, trace 74a2e6cc) |
| `NoSessionInfoAfterClose` | P2, `:session-info` | BREAKS in 10 steps, trace 95112429 | No `:session-info` starts on a session after its `:close!` began (C-3) | FV11: `:open` returns while Stop's join runs out, `open-session!` sets `:session`, Stop's `close!` closes it, then `:session-info` runs on it (since cb1b9d37). A race of a few instructions; an add-on's `:session-info` runs on a handle it freed |
| `NoBufferStateAfterClose` | P2, `:buffer-state` | holds | No `:buffer-state` starts on a session after its `:close!` began (C-3) | a buffered add-on reads a freed handle |
| `NoStatusAfterClose` | P2c | BREAKS in 9 steps, trace 4ff474b8 | No `:status` starts on a session after its `:close!` began (C-3; C-9 asks more, under "Left out") | FV5: `:status` after `:close!` (real-peers F1): an add-on's `:status` runs on a handle it freed |
| `NoCallAfterReopen` | P2d | BREAKS in 9 steps, trace 82f3342e | After a `{:reopen? true}` throw from a send, a `:ready?` or a `:buffer-state`, loop or tail, the session gets nothing but its `:close!` (C-8) | FV6: `:status` after a `{:reopen? true}` throw, here a `:ready?`'s (F1's C-8 half): a dead session is polled |
| `CloseAtMostOnce` | P2e | holds | `:close!` runs at most once per session (C-4) | a double free in a driver |
| `NothingRunsAfterDrain` | P3a | holds | From the moment `drain!` returns, no engine's `:running?` is true | FV7, fixed: holds with the lifecycle thread stalled anywhere in a sync, as `register-and-start!` registers and starts under `lock`, so `drain!`'s close either comes first or finds the engine running. With `register!`, `start!` and the closed recheck as three steps, under the same rule, it breaks in 10 steps, trace 5f5efd1a (FV7's path: the stall between `register!` and `start!`), and `NoSessionOpenAfterDrain` in 11, trace 724c547d. A projector streams after Quit, and nothing can stop it |
| `NoSessionOpenAfterDrain` | P3b | holds | From the moment `drain!` returns, every session opened is closed or being closed | a DAC is never closed. It holds only because `LifecycleWaits` ends the lifecycle's joins at `drain!`'s interrupt, which the code no longer does ("Left out"): a Stop under way when Quit comes, slower than `timeout-ms` plus `CLOSE_MS`, still breaks it |

Sync: `411be0e9` (move it only after confirming the models describe the code at the new commit, in a commit of its own)

Covers: `src/laser_show/backend/streaming_engine.clj` (`streaming-loop` and `pull-loop`), `src/laser_show/backend/output_runtime.clj`,
  `docs/OUTPUT_DRIVERS.md` §1.4 and §1.6a and §1.7

Bounds: one engine; at most 2 sessions (one reopen); 2 lit frames; `DARK_FRAMES` = 3; one Stop, and a second (`StopAgain`) any time after the first's CAS (the lock keeps it from coming between the first's deadline and its CAS); the status poll any number of times; a driver that is push, device-paced or buffered (`:ready?` and `:buffer-state` exclude each other), with or without `:session-info` (all six are checked). The runtime: one projector, one sync that starts it, at most one Stop command, one `drain!`, whose first wait may end at once (`drain! 0`, or a caller already interrupted) or not (both are checked).

Time: abstract, and it passes only while a thread waits. In `OutputEngine`, `PassCutoff` and `PassDeadline` turn on once each, in that order, after the first stop sets its deadline, and only while no thread is mid-way through straight-line code: a thread may be in a driver call, the frame provider, `:open` or a join, but not between `reset!` of `:session` and the second `@running?`, between `in-time?` and its `[]`, between `late?` and the call it guards (except `PassLateBy`), inside `stop-all!` between the deadline and the CAS or between the join and `close!`, mid-way through `poll-driver-status!`, in a park that `@running?` or `in-time?` ends (the tail's parks end before the cutoff), or in a join whose thread has ended (it returns at once). So the join's outcome is decided at the deadline: a thread alive then is one the stop gave up on, even if it ends before the lifecycle thread runs again. A tail that read the second stop's deadline (only if `stop-engine!` let a second stop move it) has its cutoff and deadline after the first's deadline, past which the model has no time: it is in time to the end, and its parks don't hold time back. In `OutputRuntime`, `drain!`'s waits run out only while the lifecycle thread is idle, waits (in `join-until` or `close-session!`'s wait, before `shutdownNow` interrupts it) or is stalled in a sync or between commands, except the first wait of a `drain! 0` or of an interrupted caller, which ends at once. So every timing a slow driver or frame provider can cause is in the model; a thread stalled between two instructions (a GC pause, the OS not scheduling it) is not, except the lifecycle thread in a sync or between commands; the late margin (2 ms, or an eighth of an interval) is the narrowest such gap, against the ordinary tail's quarter interval. Interleavings are not limited: two threads' steps come in any order.

Left out, and the fix that would need each:
- Frame content and the safety stage; pacing, the keepalive and `await-gap!`; in the pull loop, `pull-step`'s numbers, the room and what the queue holds: `BufferStateReturns` picks a send or a park, and every send is lit (a keepalive `[]` or a frame of blanks only helps P1); stats, `output-errors` and the thumbnail's run tokens; IDN's own close pair. In `OutputRuntime` the engine is only its `:running?`, its thread and its session.
- `:open` throwing (a retry is a delay). A tail `:ready?` that throws: `dark-frame!` catches it and the tail ends, with no `[]` and no exemption in C-13's text; FV9's fix, which sends the tail after a non-send throw, needs it modelled.
- A driver call's start and its return as separate steps (review-model R4) for `SendRecovery` and `StatusCall`, which are one step each. The other calls are split, and the straight-line code before each start lets no time pass. FV5/FV6's fix (a close that waits for `:status`) needs `StatusCall` split, so the model can say "close while `:status` runs".
- A call that starts before a close and still runs when `:close!` does: the C-3 invariants check only a call's start. A `:session-info` slower than `STOP_JOIN_MS` runs while Stop closes its session (FV11's wide form), as an `:on-error` or a tail `:ready?` does before FV3's and FV4's sends.
- C-10 (`:cancelled? ctx`) is unchecked: no invariant reads it. P2c is weaker than C-9, which allows `:status` only while the projector runs: FV5's trace breaks C-9 already at its step 6 (R6). A fix to `poll-driver-status!` that claims C-9 needs a P2c that says so.
- The lifecycle thread's own Stop after `drain!`'s `shutdownNow`: `LifecycleWaits` lets `drain!`'s waits run out during its join or close only before the interrupt, as if the interrupt ended them, but `join-until` has ignored interrupts since H1's fix; and a stall inside that Stop. With either let in, `NoSessionOpenAfterDrain` breaks (14 steps, trace 9c0b1b4b, with `~interrupted` dropped): `drain!`'s own `stop-all!` finds `:running?` false, so it joins and closes nothing, and `drain!` returns while the lifecycle's Stop still holds the session open. `output-lifecycle-test/drain-during-a-slow-stop-closes-every-session-test` shows it in the code, waiting for the closes after `drain!` returns. A fix needs `drain!` to wait for, or take over, a Stop already under way.
- A tail park that overshoots the cutoff (its first `[]` goes as `TailLate`'s); a second stop that comes between the first's deadline and CAS or wins the CAS (the lock on `:stop-deadline` rules out the first, and the second only shortens the join); two engines sharing one stop deadline; a sync that stops a stale engine or restarts one; `open!` after `drain!`.

## A red result: a bug, or the model?

A trace is a list of steps in the table's words, in the order TLC found them; each step names a line you can open. Replay it against the real engine before you call it either. Every recorded finding has its replay in `replays/`, one namespace per finding (`replays/fv1.clj` to `replays/fv12.clj`, `replays/h1.clj` for G1), sharing `replays/support.clj`; `replays/run.clj` runs them by name. From the repo root, with your platform's alias for `mac-arm`:

```sh
clj -M:mac-arm:test:fv-replay fv1 fv10
```

With no names it runs all of them (fv1, fv2, fv3, fv4, fv5, fv6, fv6-send, fv7, fv7-late, fv8, fv9, fv10, fv11, fv12, h1; about 20 s). Each prints its steps with the time and the recording driver's verdict (`laser-show.output.recording-driver/violations` and the calls); fv7 prints the registry and `running?` instead, and fv10 C-13's text beside the recorder's. They aren't tests: each is red until its finding's fix lands, so they live here, not in `test/`. A fix plan copies one into a test as its red-first test.

For a new trace, add a namespace beside them:

1. Build an engine with `laser-show.backend.streaming-engine/create-driver-engine` over `laser-show.output.recording-driver/recording-driver` (`replays.support/engine`).
2. Hold each thread where the trace says, at a point that is the app's own step, never inside the recorder's check: the frame provider waiting on a hold (`LoopSeesRunning` with the loop in the provider); the recorder's `:result` fn, which runs inside `:send-frame!` (a stuck send, or one that throws later); its `:ready` fn and `:fail-ready?` (a stuck or throwing `:ready?`); `:on-open` (a stuck `:open`); `:fail-send?` returning `{:reopen? true}`; a validator on the engine's `:stats` atom (the streaming thread between `reset!` of `:session` and the second `@running?`); `with-redefs-fn` on a private fn at its entry (`#'laser-show.backend.streaming-engine/dark-frame!`, `#'laser-show.backend.streaming-engine/drop-session!`), or on `laser-show.output.driver/with-loader` for one thread by name (`output-status`, `output-close-<id>`) to hold it just before the driver call; `with-redefs` on `laser-show.backend.streaming-engine/start!` or `laser-show.backend.streaming-engine/stop-all!` for the lifecycle and drain threads. Name a thread that calls the driver as the app does (`output-lifecycle`, `output-status`), or the recorder reports C-7.
3. Run the stop on its own thread, and interrupt that thread to check an interrupt doesn't shorten the join. Read the recorder's verdict, or the state you care about.

Steps that commute (neither reads what the other writes) may be replayed in either order; say so. If every step happens and the recorder (or the state you read) shows the break, it's a bug in the code: report it with the trace and the replay, and plan its fix on its own (tier 2; a fix to the dark tail asks the owner, AGENTS.md § Safety Stage). If a step can't happen in the code, the model is wrong: fix the action from the code, say what was wrong, and rerun. Never weaken an invariant to make a run pass.

The walk's C-13 failure (tech-debt G1) is most likely H1, not shown: a stop whose join was interrupted mid-tail, where the streaming thread ends before `output-close-<id>` reaches `:close!`, so the recording driver's stand-in for "the app gave up" (the sender thread isn't alive at `:close!`) missed it (`replays/h1.clj`). Fixed: `join-until` clears the interrupt for its bounded wait and `stop-all!` sets it again at the end, so an interrupt no longer ends a join and the model has no `JoinInterrupted` step. FV1, FV8 and FV9 give the same recorder message; FV1 only for a lit frame that returns within the late margin of the deadline, and FV2's one `[]` is what the recorder wants (a dark frame last). To tell them apart in a failing walk: H1 logs `streaming_engine.clj`'s "is still sending after its join; closing its session under it" warning before the close; FV1, FV8 and FV9 never do, and the walk has no device-paced driver, so FV8 and FV9 can't be it. One more gives that message with no warning: a lit send that returns just past the deadline, whose thread ends before the lifecycle thread reads `isAlive` after its join (a stall: the model decides the join at the deadline). The stop gave up on it, as C-4 says; the recorder's stand-in can't tell.

## When to change this model

`docs/FORMAL_VERIFICATION.md` says when and why, with an example of each trigger from this code ("Models in this repo"). In short: when the runner lists a covered change that alters a step, its order, a guard, a wait's outcome, shared state or a promise, change the action from the code (one action per atom operation, guard read or driver call; names from the code, no comments in the specs), update its row here, rerun, and show the changed check can still fail: break the code the way the invariant guards against, uncommitted, change the model to match, see TLC go red, then `git restore` both. Update each Recorded cell the change moves, with the runner's trace id, in the same commit, and say why it moved. Then move the `Sync:` commit to the commit you confirmed, in a commit of its own. For drift that built up over several commits, use the `maintain-formal-verification-skill` skill.
