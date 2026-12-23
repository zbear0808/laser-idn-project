# Output lifecycle fixes: the model-checked findings FV1, FV3–FV12

**Status:** In progress (2026-12-23): Phase 0 (1b254d2d) and A1 (facce236, 4f95ac73) done on `output-lifecycle-fixes/engine`, as built in `as-built-engine.md`; **A2, B, C and F dropped by the owner on 2026-12-23**; D in its lane; E the integrator's   **Last verified against:** 853fac6b
**Depends on:** none   **Supersedes:** none   **Related findings:** verify-output-lifecycle FV1, FV3, FV4, FV5, FV6, FV7, FV8, FV9, FV10, FV11, FV12; 2026-12-13-real-peers F1; 2026-12-16-walk-races §3

## Start here

Tier 2 (planning guide 4 and 5: the engine lifecycle, and the dark tail, which is the safety stage's last word on a stopping projector). The contract and its pin are in `01-contract.md`. Read `.agents/skills/verify-output-lifecycle/SKILL.md` first (its step table names every step below in the code's words), then §1 here, then the contract.

This plan replaces the "fix plans" item of `plans/2026-12-15-formal-verification/00-plan.md@0afe7b5f` ("Next is the owner's two answers, then one tier-2 fix plan for the findings"), which this branch deletes. It covers every invariant that breaks in the skill's table today, and FV7, which needs a stall the model leaves out. FV2 (`DarkTailOfThree` on a tail `[]` stuck across the cutoff) stays: the owner's Q2 A made it P1b, reported, not promised.

**Owner's answers (2026-12-22):**
- **(a)** FV9, FV10, and by the same rule FV12: keep C-13's promise. The engine sends the dark tail after a `:send-frame!`, `:ready?` or `:buffer-state` that throws. C-13's exemption is **not** widened to "a send that throws"; it stays "a tail send that throws".
- **(b)** The safety yes for changing the dark tail for FV1 (what is left of its 2 ms window, `DarkAfterLateFrame`), FV8 and FV9. Every commit of this plan that changes `src/laser_show/backend/streaming_engine.clj` or a dark-tail test carries the trailer `Safety-reviewed: output-lifecycle-fixes, owner 2026-12-22`, and Phase E runs AGENTS.md § Safety Stage's gate before the land (§8.4).

**Q1–Q4 answered (the owner, 2026-12-23: "All star"):** Q1 A (one decision under the lock), Q2 A (one `[]` at the end without asking), Q3 A (the status handshake), Q4 A (register and start in one step).

**Dropped (the owner, 2026-12-23): A2, B, C and F.** A DAC goes dark by itself when packets stop, so the rare stop, close and quit orderings left are accepted as known and not worth the code. FV4 and FV8 need a device-paced driver, and no built-in driver or current add-on (ILDAWave, Pangolin FB3 and FB4) has `:ready?`. FV5, FV6 and F's hung `:status`: both add-ons' `:status` reads only the session's memory, no device handle (ILDAWave `src/ildawave/ilw/driver.clj:303`, the session's atoms and the pacer's estimate, which `pacing/buffer-state` updates with a `swap!` on its own atom; Pangolin `fb3/driver.clj:571` and `fb4/driver.clj:712` (its `report`, over `fb4/driver.clj:588` and `fb4/tcp.clj:471`), atoms, an `AtomicLong` and `pacing/estimate`, which writes nothing). FV1 is a 2 ms window before the stop's deadline. FV11 is a `:session-info` that comes just after a close. The skill's invariant table says "accepted" on each of their rows, so nobody plans them again. §1.3–§1.6, §4's A2, B and C items, §8.2's A2, B and C tests and the contract's §2, §3 and its A2, B and C rows are kept as the record of what was weighed, not as work to do.

**Next is** Phase E, for what is left: Phase 0 and A1 on `output-lifecycle-fixes/engine`, D in its lane (`output_runtime.clj`), then the integrator's gate (§8.4, without the A2 and B items). Phases 0 and A1 were one agent on one branch, in place of the per-phase branches below.

| Phase | Findings | Size | Branch | Changes |
|---|---|---|---|---|
| 0 | (pins, drift) | S | `output-lifecycle-fixes/p0` | the replays' drift, the skill's sync, two pin tests |
| A1 | FV9, FV10, FV12, FV3, FV6's take | M | `output-lifecycle-fixes/a1` | `end-loop!`, `recover!`, the loop state, the recorder's C-13 exemption |
| A2 | FV1, FV4, FV8 | L | `output-lifecycle-fixes/a2` | `send-dark-tail!`, `dark-frame!`, `stop-all!`'s give-up under the stop lock (Q1, Q2) |
| B | FV5, FV6 | M | `output-lifecycle-fixes/b` | `poll-driver-status!` and `close-session!`'s handshake (Q3) |
| C | FV11 | S | `output-lifecycle-fixes/c` | `open-session!`'s `@running?` before `:session-info` |
| D | FV7 | S | `output-lifecycle-fixes/d` | `start-engine!`'s register and start in one step (Q4) |
| F | improvement-review 2.2 (04 M2): one hung `:status` freezes every projector's status | M | `output-lifecycle-fixes/f`, after B, C and D meet | `publish-status!`, `poll-driver-status!` (design below) |
| E | the gate | M | `output-lifecycle-fixes/integration` | TLC, five reviewer lenses, the scorecard and a timing probe, the sweep, the docs' findings text |

**Phase F, added 2026-12-23.** The improvement review (branch `improvement-review/integration`, `04-output-pipeline.md` finding 3 and M2; the owner approved its ★s on 2026-12-23) hands this plan its item 2.2. Today `publish-status!` (`rt:290`) asks each driver's `:status` in turn on the one `output-status` thread, so one that never returns stops every card's status, C-5's stuck check included. The fix: publish on the ticker from what each engine last reported; ask the drivers off that thread, at most one `:status` in flight per engine; one in flight longer than `STUCK_MS` marks that projector "not responding" and isn't asked again until it returns. B's handshake must hold on the new thread. Its first commit writes the design (thread ownership, `drain!`, C-5, C-7 and C-9's words, the model's status thread) into this plan and the contract, before code. Red first: a recording driver whose `:status` blocks, while a second projector's failed send must still reach the status.

### Evidence at HEAD (853fac6b, the owner's Mac, Apple silicon)

**TLC.** `clj -M:tlc .agents/skills/verify-output-lifecycle`: exit 1, "Every result as recorded in the invariant table". OutputEngine 8,014,900 states in 95.8 s, OutputRuntime 644 states in 0.7 s.

| Invariant | Result | Finding |
|---|---|---|
| `DarkBeforeClose` (P1) | BREAKS in 13 steps, trace dbc8dc43 | FV10's path, the shortest |
| `DarkTailOfThree` (P1b) | BREAKS in 13 steps, trace dbc8dc43 | (FV2 behind it) |
| `DarkAfterLateFrame` | BREAKS in 16 steps, trace 4597df05 | FV1 |
| `DarkAfterPacedTail` | BREAKS in 19 steps, trace 1a62248b | FV8 |
| `DarkAfterReadyThrew` | BREAKS in 18 steps, trace 568a4451 | FV9 |
| `DarkAfterSendThrew` | BREAKS in 13 steps, trace dbc8dc43 | FV10 |
| `DarkAfterBufferStateThrew` | BREAKS in 18 steps, trace 64b3e696 | FV12 |
| `NoLoopCallAfterClose` (P2a) | BREAKS in 16 steps, trace 9d07d56e | FV3 |
| `NoTailCallAfterClose` (P2b) | BREAKS in 21 steps, trace 8cb759a4 | FV4 |
| `NoLateDarkAfterClose` | holds | |
| `NoSessionInfoAfterClose` | BREAKS in 10 steps, trace 95112429 | FV11 |
| `NoBufferStateAfterClose` | holds | |
| `NoStatusAfterClose` (P2c) | BREAKS in 9 steps, trace 4ff474b8 | FV5 |
| `NoCallAfterReopen` (P2d) | BREAKS in 9 steps, trace 82f3342e | FV6 |
| `CloseAtMostOnce` (P2e) | holds | |
| `NothingRunsAfterDrain` (P3a), `NoSessionOpenAfterDrain` (P3b) | hold | FV7 needs a stall |

"Covered code changed since sync bf5f03c3": b42371e8 (the latency display: `send-provided!`'s `provided` and `queued-us`, `profiler/record-send!`), 83bde21a (`docs/OUTPUT_DRIVERS.md` §1.1, C-1 and §4.4 name `read-points!`), 45be46cf (`sync!`'s stagger in long maths). I read all three: none moves a modelled step, so Phase 0 moves the sync to 853fac6b.

**Replays.** `clj -M:mac-arm:test:fv-replay` (no names): exit 1. `fv1` throws a NullPointerException at `replays/fv1.clj:35` and ends the run, 4 runs out of 4. By name, the rest:
- red as their rows say: `fv3` (C-3, a `[]` after `:close!`), `fv4` (the same), `fv5` (C-3, `:status`), `fv6` and `fv6-send` (C-8, `:status`), `fv11` (C-3, `:session-info`);
- **drifted**, no violation: `fv2`, `fv8`, `fv9`, `fv10`, `fv12`, `h1`. Each shows `[0 :dark n]` where its lit frames should be. `replays.support/lit-frame` (`replays/support.clj:10`) is a vector of points, and since 042044e9 ("sanitize-frame, cut-frame and apply-safety give [] for anything but a Frame", `src/laser_show/idn/frame_rules.clj:71-85`) such a frame goes out as `[]`. `fv1`'s hold arms on `(seq frame)`, so it never holds;
- **drifted**, no engine starts: `fv7` and `fv7-late`. `start-engine!` has called `(se/start! e open-after-ms)` (`src/laser_show/backend/output_runtime.clj:133`) since bf5f03c3, and the replay's 1-arity redef throws an ArityException on the lifecycle thread. The log says "Output: could not start :rt".

I ran a scratch copy, outside the repo and not committed (`/tmp/olf/patched`). It made `lit-frame` a `frame/from-vectors`, the holds' `(seq frame)` and `(empty? frame)` a count, and the `se/start!` redef variadic. Exit 0, and every finding red as recorded:
- `fv1`: C-13. The session closed 3 ms *after* the deadline, so whether the join gave up is decided within jitter; see A2's test.
- `fv2`: one `[]`, no violation (P1b only).
- `fv3`, `fv4`: C-3 `:send`.
- `fv5`: C-3 `:status`.
- `fv6`, `fv6-send`: C-8 `:status`.
- `fv7`: `running? [true]` after `drain!` returned. `fv7-late`: still `[true]` 1.5 s later, with 8 sends.
- `fv8`, `fv9`, `fv12`: C-13.
- `fv10`: no recorder violation, and "C-13 as written: closed after a lit frame with no []".
- `fv11`: C-3 `:session-info`.
- `h1`: no violation, since H1 is fixed.

Phase 0 makes the same three edits in the skill.

## 1. Current behaviour (file:line at 853fac6b)

Files: `src/laser_show/backend/streaming_engine.clj` (the engine, `se/` below) and `src/laser_show/backend/output_runtime.clj` (`rt/`). Each finding gives the ordering, its root cause, the fix (§4 has the per-namespace list), the replay that becomes its red-first test, the Recorded cell it moves, and what it adds to `laser-show.backend.output-runtime-walk-test`.

### 1.1 The loop's end after a throw: FV9, FV10, FV12

- **Ordering.**
  - FV9: a device-paced `:ready?` is under way in `await-ready!` (`se:481`, `se:283-296`) when Stop's `stop-engine!` sets the deadline and CASes `:running?` (`se:791-797`). The call then throws. The `catch` (`se:496`) calls `recover!` (`se:408`), which sets `last-threw` (`se:413`) and, with `@running?` false, returns (`se:417`).
  - FV10: the same, with a lit `:send-frame!` under way (`send-provided!`, `se:398`).
  - FV12: the same, with the pull loop's `:buffer-state` (`se:608`, caught at `se:626`).
  - In all three the loop's `while` (`se:469`, `se:604`) ends, and `end-loop!` (`se:436-443`) skips `send-dark-tail!` because `last-threw` is true (`se:441`). The streaming thread ends, the join ends in time (`se:816`), and `close!` (`se:784-789`) closes a session whose last frame was lit.
- **A first send that throws.** `last-sent` is set only when a send returns (`se:492`, `se:592`). So a session whose only lit send threw has `@last-sent` nil and gets no tail either (`se:441`). The model has this path (`LoopEnds` reads `lastSent`, the antecedent reads `sent`), and there is no replay yet.
- **Root cause.** `end-loop!` reads "the last call threw" as an exemption. C-13 (`docs/OUTPUT_DRIVERS.md:180`) exempts only "a tail send that throws". It also reads "a frame went out" as "a send returned". The recording driver agrees with the code, not with C-13: `no-dark-tail?` exempts any send that threw (`test/laser_show/output/recording_driver.clj:80-85`, set at `:120`). So no walk can see FV10 (review-model R3).
- **Harm on stage.** IDN and LSPS send over UDP, and a failing socket send at Stop is FV10's path. LSPS is buffered, so its `:buffer-state` is FV12's. A DAC whose close is lost keeps drawing the lit frame after Stop.
- **Fix (owner (a)).** `end-loop!` sends the tail whenever a send was *started* on this session (NEW loop-state `:sent?`) and the session didn't throw `{:reopen? true}` (NEW loop-state `:dead`). `last-threw` goes. A `:ready?` that threw before Stop's CAS has already sent its recovery `[]` (C-2); the tail's `[]` is the next send either way.
- **Red-first.** `replays/fv9.clj`, `fv10.clj` and `fv12.clj`, after Phase 0's lit-frame fix, become `streaming-engine-stop-test/a-ready-that-throws-after-stop-gets-the-tail-test`, `/a-send-that-throws-after-stop-gets-the-tail-test` and `/a-buffer-state-that-throws-after-stop-gets-the-tail-test`. `fv9`'s `:ready?` throws on every call after its release, the tail's too, so A1's test makes it throw once; the every-call form goes green only with A2's "a tail `:ready?` that throws counts as no" (`a-tail-ready-that-throws-still-gets-one-dark-frame-test`). The model's lastSent path becomes `/a-first-send-that-throws-after-stop-gets-the-tail-test` (new; built from the trace TLC prints for it once `LoopEnds` reads `sent`). FV10's red needs the recorder narrowed first, which is A1's first commit.
- **Recorded cells.** `DarkAfterReadyThrew`, `DarkAfterSendThrew` and `DarkAfterBufferStateThrew` go from BREAKS to what A1's run prints. Expected: each breaks only on FV1's margin after its throw (the tail starts past the cutoff), in a new step count, until A2 makes all three hold. `DarkBeforeClose` moves to its next shortest path.
- **Walk.** FV10: nothing new. `:block-send … :then :plain` with a `:stop` (`test/laser_show/backend/output_runtime_walk_test.clj:344`, `:385`) already reaches it, and the narrowed recorder now reports it. FV12: `:block-buffer-state` gains `:then (pick [nil :plain :reopen])` (`:352`, `c-buffer-state` `:81-91`). FV9 is in §1.4's new paced projector `:d`.

### 1.2 The recovery `[]` after a slow `:on-error`: FV3

- **Ordering.** A `:ready?` throws while running (`se:481` → `se:496` → `recover!`). `@running?` reads true once (`se:417`), then `:on-error` (`se:421-425`) runs longer than `STOP_JOIN_MS` (`se:780-782`). Stop sets its deadline and CASes, its join runs out (`se:816`), and `close!` takes `:session` and closes it (`se:786`, `close-session!` `se:662-677`). `:on-error` returns, `await-gap!` (`se:427`, `se:386-388`) returns at once with `@running?` false, and `send-frame!` of `[]` (`se:428`) goes to the closed session. The trace has a `:ready?` throw; a send's or a `:buffer-state`'s takes the same path.
- **Root cause.** `recover!` reads `@running?` once, before `:on-error`, and sends after it without reading again. `send-provided!`'s send has that second read (`se:396`, since 44cf96d0).
- **Fix.** After `await-gap!`, the recovery `[]` goes only while `@running?`. Once Stop has cleared it, `recover!` returns, the loop ends, and A1's tail is the `[]` that C-2 wants. The tail's `held?` (`se:359`) then finds the session gone when the stop closed it under the thread (that stop gave up, so C-4 exempts it).
- **Red-first.** `replays/fv3.clj` becomes `streaming-engine-stop-test/a-slow-on-error-past-the-close-sends-no-recovery-test`.
- **Recorded cell.** `NoLoopCallAfterClose` goes to holds. The model's `SendRecovery` is split first (R4: a guard read, then the call's start), so that "a close between the read and the call" can be said at all.
- **Walk.** NEW fault `:slow-on-error {:id (rec-id) :ms (pick [300 1100 1500])}`. `walk-driver` (`walk-test:93-131`) wraps `:on-error` as it wraps `:send-frame!` and `:close!`.

### 1.3 The late window: FV1 (narrowed)

- **Ordering.** A lit send (or a slow frame provider) is under way across Stop's CAS and returns between `late-by` and the deadline. That window is the last `LATE_DARK_MARGIN_MS` = 2 ms, or an eighth of an interval if less (`se:336-339`, `se:358`). `send-dark-tail!` (`se:352-373`) reads the deadline once (`se:356`). `in-time?` is false, since the send returned past `cutoff` (`se:357`, `se:360`), and `late?` is false, since it returned past `late-by` (`se:361`). So no `[]` goes (`se:369-373`). The thread ends before the deadline, the join returns (`se:816`), and `close!` closes after a lit frame.
- **Root cause.** Two threads, one decision. Only the lifecycle thread knows when it gives up (its join's deadline, `se:816`). The streaming thread guesses at it with a time margin, and a guess has a window. The margin exists for C-3: a `[]` that starts after the join ran out would follow the close (`NoLateDarkAfterClose`, which holds today because of it).
- **Fix (Q1 ★A).** One decision under the lock `stop-engine!` and `start!` already share (`se:765`, `se:794`). NEW engine atom `:tail-claim`: `nil`, then `:claimed` (the streaming thread's) or `:gave-up` (the stop's), never both.
  - A tail `[]` that would start after the cutoff first claims, and goes only if the claim succeeds.
  - `stop-all!`, when its join runs out with the thread alive, gives up under the lock, unless the tail has claimed. Then it waits for the thread up to `CLOSE_MS` past the deadline, and gives up after that.
  - `late-by`, `late?`, `late-ready?` (`se:358-363`) and `LATE_DARK_MARGIN_MS` go.
  - The contract's §2 has the transitions and orderings.
- **Red-first.** `replays/fv1.clj` becomes `streaming-engine-stop-test/a-lit-send-returning-inside-the-margin-gets-one-dark-frame-test`. It releases the send 1 ms before the deadline at 5 fps under `STOP_JOIN_MS` 400. Its assertion is the recorder's verdict, and it also reads `:tail-claim`: `:claimed` on the fixed code. Today's code has no such key, so the test is red on the C-13 violation. The patched replay closed 3 ms past the deadline, so the release uses `park-until!`, not `until!`'s 1 ms steps.
- **Recorded cell.** `DarkAfterLateFrame` goes to holds. `NoLateDarkAfterClose` stays holds, now by the lock and not the margin. `PassLateBy`, `LateReady` and `LateReadyReturns` leave the model; the claim, `JoinSeesClaim` and `PassGrace` come in (contract §8).
- **Walk.** NEW fault `:send-until-deadline {:id (rec-id) :before-us (pick [0 500 1500 3000])}`. The next lit send parks until `before-us` before its engine's `:stop-deadline`, read through `rt/registry` (`rt:78-82`), once that engine stops (at most 2 s with no stop). Inv 6's `drain!` limit (`walk-test:401`) gains one `CLOSE_MS`, the claim's grace.

### 1.4 The tail's `:ready?`: FV4 and FV8

- **FV4 ordering.** The tail is in time (`se:370`), and `dark-frame!` (`se:341-350`) calls its thunk (`se:371`), which calls `await-ready!` (`se:283-296`). That `:ready?` (`se:290`) outlasts the deadline. The join runs out, `close!` closes, and then `:ready?` returns true. `await-ready!` returns true from its first branch without reading `keep-running?`, and `send-frame!` of `[]` (`se:345`) goes to the closed session.
- **FV4 root cause.** The late path reads `late?` again after its `:ready?` (`se:363`); the in-time path reads nothing between `:ready?`'s yes and its `[]`.
- **FV8 ordering.** A device-paced driver whose `:ready?` says no: each in-time `[]` is skipped (`se:344`), and so is the late one (`late-ready?`, `se:362-363`). A plain Stop, with nothing stuck, closes after a lit frame (review-model R1a).
- **FV8 root cause.** The tail treats `:ready?` as a veto on the stop's only dark frames. A `:ready?` that throws in the tail is caught by `dark-frame!` (`se:347-350`), which ends the tail with no `[]` (the model leaves this out: SKILL.md "Left out"). C-13 doesn't exempt it.
- **Fix (Q2 ★A).**
  - After a tail `:ready?` says yes, the `[]` goes only if `in-time?` or the claim (§1.3) succeeds (FV4).
  - A tail `:ready?` that throws counts as "no", unless it throws `{:reopen? true}`: then the session is dead (§1.6, C-8) and gets nothing more.
  - When no tail `[]` has gone by the time the in-time ones are over, one `[]` goes at once with no `:ready?` first, after a claim when past the cutoff (FV8). The error path's recovery `[]` already goes without `:ready?` (`se:428`), so this is not new to a paced driver.
- **Red-first.**
  - `replays/fv4.clj` becomes `streaming-engine-stop-test/a-slow-tail-ready-past-the-close-sends-nothing-test`.
  - `replays/fv8.clj` becomes `/a-paced-driver-never-ready-gets-one-dark-frame-test`.
  - NEW `/a-tail-ready-that-throws-still-gets-one-dark-frame-test`. Red today, after the model's `DarkReadyThrows` is added.
  - The second `testing` of `streaming-engine-test/stop-sends-a-dark-tail-before-the-close-test` (`test/laser_show/backend/streaming_engine_test.clj:918-929`) pins today's FV8 (it asserts no `[]` and sets `:unchecked {:c-13 …}`). It changes in the same commit, to one `[]` and no `:unchecked`.
  - `late-dark-frame-after-a-slow-ready-goes-nowhere-test` (`:1011-1020`) tests `late-ready?`, which goes; its C-3 point moves to the FV4 test, and it is deleted.
- **Recorded cells.** `DarkAfterPacedTail` and `NoTailCallAfterClose` go to holds.
- **Walk.** NEW projector `:d`: a device-paced recording driver (`:ready` a fn of the world's faults) on the rig beside `:a`, `:b`, `:c`, `:i` (`projectors`, `walk-test:137-142`). NEW faults:
  - `:ready-no {:ms}` (FV8);
  - `:ready-block {:ms :then (pick [nil :plain :reopen])}` (FV4, and FV9's block-then-throw).

  `next-step`'s `rec-id` (`walk-test:327-355`) picks `:d` too.

### 1.5 `:status` against a close: FV5 and FV6 (= real-peers F1)

- **FV5 ordering.** `poll-driver-status!` (`se:839-855`, on `output-status` from `rt/publish-status!` `rt:290-299`) reads `:session` (`se:846`) and `@running?` (`se:848`), then calls `:status` (`se:850`). Any closer can come between: `open-session!`'s own CAS and close after Stop (`se:725-726`, the trace), `close!` (`se:786`), or `drop-session!` (`se:732`). Its `:close!` starts before the `:status`.
- **FV6 ordering.** A `{:reopen? true}` from `:ready?` or a send sets `reopen` (`se:418`, `se:433`), the loop ends, and `end-loop!` returns true (`se:438-440`). Only then does `run-engine` call `drop-session!` (`se:743-744`), which CASes `:session` to nil (`se:732`). Between the throw and that CAS, `:session` still holds the dead session, and `:status` polls it (C-8). After Stop's CAS, `recover!` doesn't set `reopen` at all (`se:417`, `se:433`).
- **Root cause.** The status thread's check and its call aren't ordered against the closers' take of `:session`. And a dead session stays in `:session` until the loop has unwound.
- **Fix (Q3 ★A).**
  - A1: on any `{:reopen? true}` throw, loop or tail, running or not, the streaming thread takes the session off `:session` at once (CAS) and marks the loop dead (`:dead` `:taken`, or `:lost` when a stop's `close!` had taken it first). `drop-session!` closes it only when `:taken`.
  - B: a handshake. NEW engine atom `:status-session` holds the session `:status` is about to be called on. `poll-driver-status!` sets it, reads `:session` and `@running?` again, calls only if both still hold, and clears it in a `finally`. `close-session!` takes the session first (every caller already has) and waits, up to `CLOSE_MS`, while `:status-session` is that session, before it starts `output-close-<id>`.
  - Atoms are volatile, so of "status writes, then reads `:session`" and "closer writes `:session`, then reads `:status-session`", at least one sees the other (contract §3).
- **Red-first.** `replays/fv5.clj` becomes `streaming-engine-stop-test/status-after-the-close-is-never-called-test`. `fv6.clj` (both `replay` and `replay-send`) becomes `/status-after-a-reopen-throw-is-never-called-test`. NEW `/a-close-waits-for-a-status-under-way-test` holds `:status` and checks that `:close!` starts after it returns, and starts anyway after `CLOSE_MS`.
- **Recorded cells.** `NoStatusAfterClose` and `NoCallAfterReopen` go to holds. `StatusCall` is split first (R4).
- **Walk.** Every recording driver in the walk gets `:status` (`(constantly {:level :ok})`, recorded and checked), so the runtime's real `output-status` thread polls it. NEW fault `:slow-status {:id (rec-id) :ms (pick [1 5])}`; it stays short, since §1.9 forbids a blocking `:status`.

### 1.6 `:session-info` after the close: FV11

- **Ordering.** `:open` (`se:708`) returns while Stop's join runs out. `open-session!` sets `:session` (`se:720`). The stop's `close!` takes it and closes it (`se:786`), and then `session-info` (`se:721`, `se:679-686`) calls `:session-info` on it. The second `@running?` (`se:723`) is false, and its CAS (`se:725`) fails, correctly.
- **Root cause.** `:session-info` is called before the `@running?` recheck (since cb1b9d37).
- **Fix.** Read `@running?` after `reset!` of `:session` and before `session-info`. When it's false, take the session back (CAS) and close it, as `se:725-727` does today, and ask nothing.
- **Red-first.** `replays/fv11.clj` becomes `streaming-engine-stop-test/session-info-after-the-close-is-never-called-test`.
- **Recorded cell.** `NoSessionInfoAfterClose` goes to holds.
- **Walk.** `:c`'s recording driver gets `:session-info {:scan-rate 30000}` (`walk-driver`, `walk-test:113-114`). `:block-open` (`:342`) and `:stop` then reach it.

### 1.7 `drain!` returns while an engine runs: FV7 (outside the model)

- **Ordering.** `start-engine!` (`rt:129-140`):
  1. `register!` (`rt:111-116`, under `lock` `rt:73`, refused once closed);
  2. `se/start!` (`rt:133`; it sets `:running?` at `se:765-766`);
  3. `(when (closed?) (stop-engines! [id]))` (`rt:135`).

  `drain!` (`rt:371-398`) closes under `lock` (`rt:377`) and waits in `stop-lifecycle!` (`rt:359-369`): `timeout-ms`, then `shutdownNow` and `CLOSE_MS`. Then it calls `stop-engines!` (`rt:96-109`): `stop-all!` finds `:running?` false, and `stopped?` (`rt:101`) drops the entry because its engine isn't running. Now step 2 runs: the engine streams with no entry, and step 3's `stop-engines! [id]` finds nothing. This needs the lifecycle thread stalled between steps 1 and 2 for both waits: 2.5 s in the app, about 10 ms in the walk's `drain! 0 :interrupt :during` (SKILL.md "FV7 needs a stall").
- **Root cause.** Registering and starting are two steps, and the closed check guards only the first.
- **Fix (Q4 ★A).** NEW `register-and-start!` registers and starts under `lock`. `se/start!` calls no driver (C-7) and only starts a thread, so the lock is held that long. `drain!`'s close then either comes first (`register!` refuses) or finds the engine running (`drain!`'s `stop-engines!` stops it). `rt:135`'s recheck goes. A `se/start!` that throws inside the lock drops its entry under the lock; its `se/stop-all! [e]` (`rt:138`) runs after the lock is released, so no join runs under `lock`. Lock order: `rt` `lock`, then the engine's `:stop-deadline` lock (`start!`'s). Nothing takes them the other way (`stop-all!` never takes `lock`).
- **Red-first.** `replays/fv7.clj` (both variants, after Phase 0's arity fix) becomes `output-lifecycle-test/drain-stops-an-engine-it-raced-to-start-test`. Red: `running? [true]` after `drain!` returned.
- **Recorded cells.** P3a and P3b stay holds. The model's time rule loses its exception: `DrainWaitGivesUp` may fire with the lifecycle thread anywhere (the stall let in), and both still hold. That is the check that the fix doesn't rest on timing. The "FV7 needs a stall" paragraph goes.
- **Walk.** NEW step `:sync-then-drain {:timeout-ms (pick [0 50])}`: submit a sync and, on another thread, `drain!` at once. Then come the `:drain` step's checks (`walk-test:398-414`). It lands in Phase E, since both lanes edit `next-step`.

## 2. Root cause, in one paragraph

The engine decides "may I still call the driver on this session?" in one of three ways.
- **Time margins** (`in-time?`, `late?`): sound only where the close can't come before the margin runs out.
- **A single read of `@running?`**: sound only where the close can't come within a few instructions of it.
- **Nothing at all**: `recover!`'s `[]`, the tail's `[]` after `:ready?`, `:session-info`, `:status`.

Every C-3 and C-8 break is a call guarded by the wrong one of these, or by none. Every P1 break is the tail refusing to run on a session that is still the app's to darken: after a throw, past a margin, or under a `:ready?` veto. The fixes:
- put a read in the unguarded places, where a time margin already makes a read sound (FV3, FV4, FV11);
- make the decision once, under a lock or a handshake, where it can't be (FV1's late `[]`, `:status`, FV7's start);
- stop treating a throw or a `:ready?` "no" as an exemption C-13 doesn't make (FV8, FV9, FV10, FV12).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `se/stop-engine!`'s lock on `:stop-deadline` (`se:791-797`), shared by `se/start!` (`se:765`) | The claim and the stop's give-up decide under it; `start!` resets `:tail-claim` under it |
| `se/join-until` (`se:641-655`) | The grace's second join, to `deadline + CLOSE_MS` |
| `se/close-session!` (`se:662-677`), every close's one path | The status wait goes here once, for `close!`, `drop-session!` and `open-session!`'s close |
| `timing/park-until` (`src/laser_show/common/timing.clj:16`) | The status wait (a predicate park), as `await-gap!` uses it |
| `send-provided!`'s `@running?` before the send (`se:396`) | The model for `recover!`'s new read; `send-provided!` itself is left alone (it is in verify-safety-stage's coverage, next to the sanitize call) |
| `open-session!`'s CAS-and-close (`se:725-727`) | FV11's early return takes the same path |
| `drop-session!` (`se:729-734`) and `run-engine`'s reopen loop (`se:740-745`) | Close a session the streaming thread took on a reopen throw, running or not |
| `rt/register!`'s closed check under `lock` (`rt:111-116`) | Grows into `register-and-start!` |
| `rd/recording-driver` and `rd/violations` (`test/laser_show/output/recording_driver.clj:174`, `:160`), fixture `rd/keeps-the-contract` (`:324`) | Every red-first test's assertion. A1 narrows `no-dark-tail?` (`:80-85`) |
| the replays (`.agents/skills/verify-output-lifecycle/replays/`), `replays.support` | Each one's holds become its test's holds; Phase 0 fixes their drift |
| `output-runtime-walk-test`'s faults (`walk-test:62-67`, `:93-131`, `:327-355`, `:360-417`) | Extended with the faults in §1 |
| `streaming-engine-test`'s tail tests (`:907-1060`) and `output-lifecycle-test`'s drain tests (`:593-660`, `:1030`) | The pin (contract §7) |

## 4. Changes per namespace

- `laser-show.backend.streaming-engine` (existing):
  - `create-driver-engine` (`se:117-147`): NEW atoms `:tail-claim` (A2) and `:status-session` (B).
  - `new-loop-state` (`se:379-388`, A1): `:last-threw` and `:reopen` go; NEW `:sent?` (volatile boolean) and `:dead` (volatile: nil, `:taken` or `:lost`).
  - `streaming-loop` (`se:445-508`) and `pull-loop` (`se:548-630`), A1:
    - `vreset! sent? true` just before each `send-provided!` call (`se:489`, `se:579`). This is the one per-frame change: an over-approximation when `prepare` drops the frame, harmless because it adds a `[]` to a session that may have got nothing lit;
    - `while` reads `:dead` for `:reopen`.
  - `recover!` (`se:408-434`), A1:
    - a `{:reopen? true}` from `e` or `e2` takes the session and sets `:dead`, whether running or not;
    - the recovery `[]` goes only while `@running?`, after `await-gap!`.
  - `end-loop!` (`se:436-443`), A1: returns `@dead` when set; else sends the tail when `@sent?`. Its `at` start is `last-sent + interval/2`, or now when nothing returned.
  - `run-engine` (`se:736-747`), A1: passes `end-loop!`'s `:taken`/`:lost` to `drop-session!`.
  - `drop-session!` (`se:729-734`), A1: closes only a `:taken` session, with no CAS of its own.
  - `send-dark-tail!` (`se:352-373`), A2: `late-by`, `late?` and `late-ready?` go.
    - In time, as today, but `:ready?` answers through `dark-frame!`'s NEW three-way result.
    - After a `:ready?` yes: `in-time?` or a claim.
    - After the in-time ones: when none went, one `[]` with no `:ready?`, after a claim when past the cutoff.
    - A NEW private `claim!`, under `(locking stop-deadline …)`: `(and (held?) (#{nil :claimed} @tail-claim) (reset! tail-claim :claimed))`.
  - `dark-frame!` (`se:341-350`), A2: returns `:sent`, `:not-ready`, `:threw` (a send that threw: the tail ends) or `:dead` (a reopen throw from its `:ready?` or its `[]`: takes the session and sets the loop's `:dead`).
  - `LATE_DARK_MARGIN_MS` (`se:336-339`), A2: deleted. `DARK_FRAMES`' docstring (`se:39-43`) says "one, at once, when none of them could go in time".
  - `start!` (`se:749-778`), A2: `(reset! tail-claim nil)` beside `(reset! running? true)` under the lock.
  - `stop-all!` (`se:803-826`), A2: after `join-until thread deadline`, with the thread alive, decide under the engine's lock.
    - `:claimed`: `join-until thread (+ deadline CLOSE_MS)`, then mark `:gave-up`.
    - Otherwise: mark `:gave-up`.
    - Then the warn (`se:819-820`) when still alive, and `close!`. Its docstring names the claim.
  - `close-session!` (`se:662-677`), B: before `.start`, park while `(identical? session @status-session)`, at most `CLOSE_MS`, and log at WARN when it ran out.
  - `poll-driver-status!` (`se:839-855`), B: the handshake of §1.5; its docstring says so.
  - `open-session!` (`se:696-727`), C: `@running?` between `se:720` and `se:721`.
- `laser-show.backend.output-runtime` (existing), D: `register!` (`rt:111-116`) becomes **NEW** `register-and-start!` [id entry engine open-after-ms], which returns true when registered and started. `start-engine!` (`rt:129-140`) calls it; its `rt:135` goes; its catch's `stop-all!` runs outside `lock`.
- `laser-show.output.recording-driver` (test, existing), A1: `no-dark-tail?` exempts a session whose **last send was a `[]` that threw**, not any send that threw (`:80-85`, `:120` keeps `:send-threw?` beside a NEW `:dark-threw?`; the first goes if nothing else reads it). Its docstring for `:c-13` (`clauses`, `:11-16`) says "a dark frame last before a stop's close, unless a [] threw".
- `laser-show.backend.streaming-engine-stop-test` (**NEW**, `test/laser_show/backend/streaming_engine_stop_test.clj`): the red-first tests and Phase 0's pins. A new namespace because `streaming_engine_test.clj` is 1,303 lines (quality-review flags files past 1,000). Fixture `rd/keeps-the-contract` `:each`. Its helpers are named `stop-test-…`, to avoid colliding with `streaming-engine-test`'s (`dark-tail-lane-tail`, `late-tail-…`).
- `laser-show.backend.output-runtime-walk-test` (existing): the faults and steps in §1.
- `docs/OUTPUT_DRIVERS.md` (existing), in the commit whose behaviour it describes: C-13 (A1, A2), C-8 (A1), C-9 (B), §1.4's error and stop rows (A1, A2), and §1.8's "A `:reopen?` error from a projector that is stopping" (`:201`, A1). The words are in the contract's §6.
- `.agents/skills/verify-output-lifecycle/` (existing): each phase's model change, step-table rows, Recorded cells, and its sync moved in a commit of its own (contract §8). `docs/FORMAL_VERIFICATION.md`'s output-lifecycle section (`:154`, and triggers 3, 5 and 6 at `:160-163`, which name FV3's, FV1's and FV10's open questions) is rewritten in Phase E, once both lanes are in.

## 5. State placement

No app state, no saved key, no undo. Every key is a runtime atom or a thread-local volatile.

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| engine `:tail-claim` (NEW): `nil` / `:claimed` / `:gave-up` | runtime atom in the engine map | `start!` (nil, under the `:stop-deadline` lock, lifecycle thread); `claim!` on the streaming thread and `stop-all!`'s give-up on the lifecycle thread, both under that lock | no |
| engine `:status-session` (NEW): a session or nil | runtime atom in the engine map | `poll-driver-status!` on `output-status` only; read by `close-session!` on whichever thread closes | no |
| engine `:session` (existing, `se:129`) | runtime atom | as today, and now also the streaming thread's CAS to nil on a reopen throw (`recover!`, `dark-frame!`) | no |
| loop state `:sent?`, `:dead` (NEW); `:last-threw`, `:reopen` (deleted) | volatiles local to one run of a loop | the streaming thread only | no |
| `rt` `!registry` (existing, `rt:59`) | runtime atom | `register-and-start!`, under `lock`, on `output-lifecycle` | no |

## 6. Events and effects

None. No event, handler or effect is added or changed: this is all backend threads (`output-streaming-<id>`, `output-lifecycle`, `output-close-<id>`, `output-status`, and `drain!`'s caller), reached from `rt/run-next!` (`rt:161`), `rt/publish-status!` (`rt:290`) and `rt/drain!` (`rt:371`), as today.

## 7. Data examples and invariants

The call sequences per scenario, before and after, are in the contract's §5, in the replays' compact form (`[[session call ×N] …]`). Four of them:

```clojure
{:fv10 {:before [[0 :open] [0 :lit 3] [0 :close]]                 ; a lit send in flight at Stop throws
        :after  [[0 :open] [0 :lit 3] [0 :dark 3] [0 :close]]}
 :fv8  {:before [[0 :open] [0 :lit 3] [0 :close]]                 ; paced, :ready? false through the tail
        :after  [[0 :open] [0 :lit 3] [0 :dark 1] [0 :close]]}    ; that [] with no :ready? before it
 :fv3  {:before [[0 :open] [0 :lit 3] [0 :on-error] [0 :close] [0 :dark]]
        :after  [[0 :open] [0 :lit 3] [0 :on-error] [0 :close]]}
 :reopen-after-stop {:before [[0 :open] [0 :lit 2] [0 :close]]    ; kept: C-8
                     :after  [[0 :open] [0 :lit 2] [0 :close]]}}
```

Invariants (each a model invariant and a test):
1. A session that a Stop closes without giving up got `[]` as its last frame, unless C-13 exempts it: a reopen throw, a session nothing was sent to, or a tail send that threw (`DarkBeforeClose` and its five path rows).
2. No driver call starts on a session after its `:close!` began. The one exception is a call under way when the claim's grace ran out, which C-4 covers (`NoLoopCallAfterClose`, `NoTailCallAfterClose`, `NoLateDarkAfterClose`, `NoSessionInfoAfterClose`, `NoBufferStateAfterClose`, `NoStatusAfterClose`).
3. After a `{:reopen? true}` throw, the session gets nothing but its `:close!` (`NoCallAfterReopen`).
4. `:close!` runs at most once per session (`CloseAtMostOnce`), now with three takers of `:session`: a stop's `close!`, the streaming thread's reopen take, and `open-session!`'s CAS.
5. When `drain!` returns, no engine runs and no session is left open, with the lifecycle thread stalled anywhere (P3a, P3b).
6. `:tail-claim` is `:claimed` or `:gave-up`, never both, per run; it never goes back to nil within a run.
7. A Stop takes at most `STOP_JOIN_MS + CLOSE_MS` before its closes. The closes take `CLOSE_MS` each, plus up to `CLOSE_MS` waiting for a `:status`.

After every phase, `clj -M:tlc .agents/skills/verify-output-lifecycle` exits 1 with only `DarkTailOfThree` breaking (P1b: FV2's path, or the single `[]` of FV1's and FV8's paths). Every other row holds.

## 8. Tests (named test vars + fixtures)

All in `laser-show.backend.streaming-engine-stop-test` (**NEW**) unless named otherwise, with `rd/keeps-the-contract` as the `:each` fixture and `rd/recording-driver`'s holds. Run each red on the old code before its fix. Its commit body records the red run.

### 8.1 Phase 0 (pins, green on today's code)
- `a-tail-send-that-throws-ends-the-tail-test`: `:fail-send?` on the first `[]` gives `[[0 :open] [0 :lit n] [0 :dark 1] [0 :close]]` and no violation (C-13's exemption, kept).
- `a-reopen-throw-after-stop-gets-no-tail-test`: a lit send held across Stop's CAS that then throws `{:reopen? true}` gives no `[]` and one `:close!` (C-8, kept).
- The replays, after the drift fix: each red as its row says (the evidence table above).

### 8.2 Red-first, per phase
- A1: `recording-driver-test/c-13-dark-tail-before-close-test` gains the row `["a lit send threw last: C-13 owes a tail" {:fail-send? #{0}} [good-frame] [[:c-13 :close]]]` (`test/laser_show/output/recording_driver_test.clj:156-165`), red first. Then:
  - `a-send-that-throws-after-stop-gets-the-tail-test` (fv10);
  - `a-ready-that-throws-after-stop-gets-the-tail-test` (fv9);
  - `a-buffer-state-that-throws-after-stop-gets-the-tail-test` (fv12);
  - `a-first-send-that-throws-after-stop-gets-the-tail-test`;
  - `a-slow-on-error-past-the-close-sends-no-recovery-test` (fv3);
  - `a-reopen-throw-takes-the-session-at-once-test` (`:session` nil before `drop-session!` runs, through `with-redefs-fn` on `#'se/drop-session!` as `replays/fv6.clj` holds it).
- A2:
  - `a-lit-send-returning-inside-the-margin-gets-one-dark-frame-test` (fv1);
  - `a-paced-driver-never-ready-gets-one-dark-frame-test` (fv8);
  - `a-slow-tail-ready-past-the-close-sends-nothing-test` (fv4);
  - `a-tail-ready-that-throws-still-gets-one-dark-frame-test`;
  - `a-claimed-dark-frame-holds-the-close-up-to-its-grace-test`: a claimed `[]` stuck 2 s gets its `:close!` at the deadline + `CLOSE_MS`, not before and not later than 50 ms after;
  - `a-stop-that-gave-up-refuses-the-claim-test`: a lit send returning after the stop gave up gets no `[]`;
  - `streaming-engine-test/stop-sends-a-dark-tail-before-the-close-test`'s second `testing` changes (§1.4);
  - `streaming-engine-test/late-dark-frame-after-a-slow-ready-goes-nowhere-test` is deleted.
- B: `status-after-the-close-is-never-called-test` (fv5), `status-after-a-reopen-throw-is-never-called-test` (fv6, fv6-send), `a-close-waits-for-a-status-under-way-test`.
- C: `session-info-after-the-close-is-never-called-test` (fv11).
- D: `output-lifecycle-test/drain-stops-an-engine-it-raced-to-start-test` (fv7, both variants; with-redefs on `se/start!` with its 2-arity).

### 8.3 Kept green (the pin; contract §7)
`streaming-engine-test`:
- `stop-sends-a-dark-tail-before-the-close-test` (first `testing`);
- `reopen-gets-no-dark-tail-test` (`:931`);
- `stuck-send-gets-its-close-without-a-tail-test` (`:943`);
- `never-sent-gets-no-tail-test` (`:953`);
- `lit-send-late-for-the-tail-gets-one-dark-frame-test` (`:994`);
- `a-second-stop-keeps-the-first-stops-deadline-test` (`:1022`);
- `stop-gives-up-at-its-deadline-not-before-test` (`:1039`);
- `close-runs-once-test` (`:788`);
- `reopen-error-closes-and-reopens-test` (`:849`);
- `error-without-reopen-keeps-the-session-test` (`:862`);
- `driver-error-calls-on-error-then-blanks-test` (`:659`);
- `stop-all-interrupted-still-joins-each-engine-test` (`:886`);
- `stop-all-warns-of-a-thread-still-running-after-its-join-test` (`:649`);
- `poll-driver-status-asks-only-a-running-session-test` (`:1132`);
- `poll-driver-status-ignores-what-throws-test` (`:1161`).

`streaming-engine-pull-test`:
- `pull-buffer-state-throws-reopen-test` (`:146`);
- `pull-stop-sends-dark-tail-test` (`:158`);
- `pull-no-send-after-close-from-blocked-buffer-state-test` (`:192`).

`output-lifecycle-test`: the `drain-*` tests (`:593`, `:612`, `:635`, `:648`, `:1030`) and `driver-status-*` (`:899`, `:936`).

`recording-driver-test`: every other row.

Each lane runs these focused namespaces on every commit, never the whole suite.

### 8.4 The gate (Phase E, the integrator, alone on the machine)
1. `clj -M:tlc .agents/skills/verify-output-lifecycle` on the merged tree: exit 1, only `DarkTailOfThree` breaking, every row "as recorded". `clj -M:tlc .agents/skills/verify-safety-stage`: exit 0 as recorded. Its covered-files line names `streaming_engine.clj` (`send-provided!`), and this plan leaves `send-provided!` and the sanitize call alone. A diff that touches them reruns it and moves its sync.
2. Five `reviewer` agents on the merged diff, one lens each:
   - correctness;
   - light reaching somewhere new: can a claim, the grace, the paced last `[]` or the tail after a throw let a lit frame out after Stop, or a `[]` reach a reopened session;
   - failure and fail-dark paths: a throwing tail `:ready?`, a reopen throw after Stop, a `:status` that blocks;
   - concurrency: the claim under `:stop-deadline`'s lock, the status handshake, the lock order `rt` `lock` → `:stop-deadline`;
   - structure: the `quality-review` skill.
3. The per-frame path: A1's `vreset!` of `:sent?` in both loops is its only change there.
   - `clj -M:mac-arm:test scorecard` before (at 853fac6b) and after. It has no streaming-loop metric today, so it shows no regression elsewhere.
   - A timing probe, alone, with the runner's `Machine:` line: `clj -M:mac-arm:test-timing` for `engine-wire-test/engine-holds-60-fps-test`, `output-lifecycle-test/stop-all-takes-about-one-frame-test` and `streaming-engine-test/new-tick-goes-out-without-the-minimum-gap-test`.
   - Any claim of "no cost" quotes both runs, or says *unverified*.
4. `OUTPUT_WALK_SEEDS=200 clj -M:mac-arm:test -n laser-show.backend.output-runtime-walk-test`, in the background; then the whole unit, headless UI and dev-mode suites, one at a time; kondo; `clj -M:mac-arm:reflection`; CI's Linux and Windows jobs on the branch (`integrate` skill).
5. Every commit that touches `streaming_engine.clj` or a dark-tail test has the `Safety-reviewed` trailer (owner (b)).

No hardware: no built-in driver is device-paced (`src/laser_show/output/` has no `:ready?`), and LSPS (buffered, `lsps.clj:335`) runs on loopback.

## 9. Out of scope / alternatives considered

- **FV2** (a tail `[]` stuck across the cutoff leaves one `[]`, not three): P1b, reported, allowed by the owner's Q2 A (2026-12-15).
- **G1** (`plans/2026-12-13-tech-debt-review/00-overview.md:84`): most likely H1, already fixed; the recorder's stand-in "the sender thread isn't alive at `:close!`" (`recording_driver.clj:102`, `:286-288`) stays. The claim makes the stand-in agree more often, since a stop that waited for a claimed `[]` has a live sender at `:close!` only when its grace ran out.
- **C-9's full promise** (`:status` only while running): P2c stays C-3's weaker form; a `:status` may start in the few instructions after Stop's CAS. The skill's "Left out" keeps saying so.
- **A per-session call gate** (a counter every driver call enters and the close drains, the general fix for every C-3 race at once). Rejected: two atomic operations on every frame of every projector, on the per-frame path, and every driver call becomes a gate entry. The targeted reads, the claim and the status handshake close the same findings, with nothing new per frame but one `vreset!`.
- **The streaming thread closes its own session past the deadline** (take `:session`, send the late `[]`, close). Rejected: a `[]` stuck in the driver would then never be closed, and C-4 says a stuck send must be closable.
- **Widen C-13 to "after a send that throws"**: the owner's (a) says no.
- **Replace or refactor (rule 12): refactor in place.** The loop state, the tail and the status poll change inside `streaming_engine.clj`, and `start-engine!` inside `output_runtime.clj`. No module is replaced, and every caller stays where it is.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| engine (one agent: 0, A1, A2, B, C in turn, each phase's branch from the last) | `output-lifecycle-fixes/p0` … `/c` | `src/laser_show/backend/streaming_engine.clj`; `test/laser_show/backend/streaming_engine_stop_test.clj` (NEW), `streaming_engine_test.clj`, `streaming_engine_pull_test.clj`; `test/laser_show/output/recording_driver.clj`, `recording_driver_test.clj`; `output_runtime_walk_test.clj`; `docs/OUTPUT_DRIVERS.md` C-3, C-8, C-9, C-13, §1.4, §1.8; the skill's `OutputEngine.tla`/`.cfg`, the replays, and SKILL.md's engine rows | `streaming-engine-stop-test`, `streaming-engine-test`, `streaming-engine-pull-test`, `recording-driver-test`, `output-lifecycle-test`, the walk at its default seeds, the skill's TLC run | p0 first, on this plan's branch |
| runtime | `output-lifecycle-fixes/d`, from p0 | `src/laser_show/backend/output_runtime.clj`; `output_lifecycle_test.clj`'s new test; the skill's `OutputRuntime.tla`/`.cfg` and SKILL.md's runtime rows and its "FV7 needs a stall" paragraph | `output-lifecycle-test`, `output-runtime-test`, the skill's TLC run | p0 |

The integrator (`output-lifecycle-fixes/integration`) merges d, then c (which carries a1, a2 and b), and resolves SKILL.md, where both lanes edit different rows. It adds FV7's walk step (`:sync-then-drain`), rewrites `docs/FORMAL_VERIFICATION.md`'s output-lifecycle section and moves the skill's sync in a commit of its own. Then it runs §8.4. A lane runs only its focused tests and never the sweep, the timing tests or the scorecard.

## 11. Questions for the owner

**Q1. FV1's last window: how the late `[]` and the stop agree.** When a projector's last lit frame comes back from its DAC in the stop's last 2 ms, nothing darkens it before its close today. A `[]` sent then could reach the DAC after the close (a "freed handle"), so the engine gives up 2 ms early.
- ★ **A. The stop and the projector's thread decide under one lock**: the `[]` goes whenever the stop hasn't given up yet, and a stop that finds that `[]` under way waits for it up to `CLOSE_MS` (0.5 s) more. The 2 ms margin (`LATE_DARK_MARGIN_MS`) goes. Cost: a Stop whose last `[]` sticks takes up to 0.5 s longer (rare: the `[]` has to stick); the model gains one lock. Why ★: it closes the window exactly, with a wait this code already uses for a close.
- B. The same, but the extra wait is one frame interval (17 ms at 60 fps, 200 ms at 5 fps): a shorter worst case, but at 60 fps a `[]` that hesitates 20 ms gets closed under.
- C. Keep the 2 ms margin and write the window into C-13 as an exemption: no code, and `DarkAfterLateFrame` stays red, against your answer (b).
Blocks A2.

**Q2. FV8: a "device-paced" DAC (one that answers `:ready?` before each frame) that says "not ready" through the whole stop.** Today it gets no `[]` at all, and its last lit picture stays after Stop.
- ★ **A. One `[]` at the end, without asking**, as the error path's `[]` already goes. The first ones still wait for "ready". C-13 then tells add-on authors that a paced driver can get one `[]` while it isn't ready. Why ★: dark always comes, and a DAC that is ready gets its tail as today.
- B. The stop never asks `:ready?`: three `[]` an interval apart, regardless. Simpler, but a DAC that drops frames while busy may drop all three.
- C. C-13 exempts such a DAC: no code, and `DarkAfterPacedTail` stays red, against your answer (b).
Blocks A2.

**Q3. FV5, FV6: the status poll against a close.** Four times a second the app asks each add-on's driver `:status`. That can land just after the projector's connection was closed, so the add-on reads a handle it already freed.
- ★ **A. A handshake, with no lock held across any call**: the poll says which connection it is about to ask, checks it is still open, and a close waits up to 0.5 s for a `:status` under way. Cost: a `:status` that hangs (which §1.9 forbids) delays a Stop by at most 0.5 s. Why ★: exact, and a misbehaving add-on can't hang Stop.
- B. One lock held during `:status`, which the close takes: simplest, but a hanging `:status` hangs Stop as long as it hangs, and C-4's "a close always works" breaks.
- C. Move `:status` onto the projector's own thread between frames: C-3 then covers it for free, but a stuck send freezes the status line, and C-7 and C-9 change for add-on authors.
Blocks B.

**Q4. FV7: Quit while a projector is starting.** On a badly loaded machine, Quit can return with a projector still streaming that nothing can stop (the OS has to leave the starting thread unscheduled for 2.5 s).
- ★ **A. Register and start a projector in one step under the output runtime's lock.** Starting calls no driver, so the lock is held only while a thread starts. Quit then either refuses the start or finds the projector running and stops it; the second check after the start goes. Why ★: cheap, and it doesn't rest on timing.
- B. Keep the two steps and have Quit wait for the lifecycle thread with no limit: a stuck sync then hangs Quit.
- C. Leave it: it needs a 2.5 s stall.
Blocks D.

Answered (the owner, 2026-12-23): all ★.
