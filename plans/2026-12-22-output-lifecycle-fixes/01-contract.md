# Output lifecycle fixes: the contract

The data each phase of `00-plan.md` builds against, and the pin it keeps. File references are at 853fac6b; `se:` is `src/laser_show/backend/streaming_engine.clj`, `rt:` is `src/laser_show/backend/output_runtime.clj`. Shapes marked ★ follow the recommended answer to the plan's Q1–Q4; if the owner picks another option, the section it names changes before its phase starts.

## 1. State shapes

### 1.1 The engine map (`se/create-driver-engine`, `se:117-147`)

```clojure
;; today (excerpt)
{:session (atom nil) :running? (atom false) :stop-deadline (atom 0) :thread (atom nil) …}

;; after (NEW keys only)
{:tail-claim     (atom nil)   ; A2 ★Q1: nil | :claimed | :gave-up, written only under (locking stop-deadline …)
 :status-session (atom nil)}  ; B ★Q3: the session output-status is calling :status on, or nil
```

### 1.2 One run of a loop (`se/new-loop-state`, `se:379-388`)

```clojure
;; today
{:last-sent (volatile! nil) :last-threw (volatile! false) :reopen (volatile! false) :await-gap! f}

;; after A1
{:last-sent (volatile! nil)   ; unchanged: when the last send returned, for await-gap! and the tail's first park
 :sent?     (volatile! false) ; NEW: a send was started on this session (set before each send-provided! call)
 :dead      (volatile! nil)   ; NEW: nil | :taken | :lost, after a {:reopen? true} throw from any call
 :await-gap! f}
```

`end-loop!` returns the value of `:dead` (`:taken`, `:lost`) or nil. `run-engine` (`se:736-747`) calls `drop-session!` on either, and closes the session only when it is `:taken`, then goes on to `open-session!` after `REOPEN_MS`. That returns nil at once once `:running?` is false.

## 2. The claim (A2, ★Q1)

One decision per run: does the stop still wait for this session's last `[]`, or has it given up?

| From | Event | Thread | Under the `:stop-deadline` lock | To |
|---|---|---|---|---|
| any | `start!` sets `:running?` true (`se:765-766`) | lifecycle | yes | `nil` |
| `nil` | `claim!`: a tail `[]` that would start after the cutoff, session still held | streaming | yes | `:claimed` (returns true) |
| `:claimed` | `claim!` again (the same tail) | streaming | yes | `:claimed` (true) |
| `:gave-up` | `claim!` | streaming | yes | `:gave-up` (false: no `[]`) |
| `nil` | `stop-all!`: its join reached the deadline with the thread alive | lifecycle | yes | `:gave-up`, then `close!` at once |
| `:claimed` | `stop-all!`: its join reached the deadline with the thread alive | lifecycle | yes | `:claimed`, then `join-until thread (+ deadline CLOSE_MS)`, then `:gave-up` and `close!` |
| any | `stop-all!`: the thread ended before the deadline | lifecycle | no | unchanged, `close!` |

A `[]` that starts after the cutoff starts only after `claim!` returned true. `close!` runs only after the thread has ended or `:gave-up` is set. So a claimed `[]` starts before `:close!` unless the streaming thread stalls for `CLOSE_MS` between the claim and the call, which is the same kind of assumption as every `@running?` read today, now with 500 ms of margin where there were 2 ms.

Orderings (deadline `D`, cutoff `C = D − interval/4`, 5 fps so `C = D − 50 ms`):

```clojure
[{:lit-send-returns (- D 30) :tail [:claim :dark] :claim :claimed :join :ends-before-D :result :dark-last}   ; FV1's old late [] (today's TailLate)
 {:lit-send-returns (- D 1)  :tail [:claim :dark] :claim :claimed :join :ends-before-D-or-in-grace :result :dark-last} ; FV1's window
 {:lit-send-returns (+ D 3)  :stop [:gave-up :close] :tail [:claim-refused] :result :exempt}                    ; the stop gave up: C-4
 {:dark-stuck-ms 2000 :claim :claimed :close-at (+ D 500) :result :close-under-a-started-call}                 ; C-4, the grace ran out
 {:paced-ready [false false false] :tail [:last-chance :dark] :claim nil :result :dark-last}]                 ; FV8 before the cutoff: in-time?, no claim
```

## 3. The status handshake (B, ★Q3)

`poll-driver-status!` (`se:839-855`), on `output-status`:
1. `s` ← `@session`. Stop if `s` is nil, there's no `:status`, or `@running?` is false.
2. `reset! status-session s`.
3. Go on only if `(identical? s @session)` and `@running?`. Otherwise go to 5.
4. Call `:status` on `s`, sanitized as today.
5. `reset! status-session nil`, in a `finally`.

`close-session!` (`se:662-677`), on the closer's thread, with the session already taken off `:session` by its caller (`close!` `se:786`, the reopen take, `open-session!` `se:725`):
1. Park while `(identical? session @status-session)`, at most `CLOSE_MS`. Log at WARN when the wait runs out.
2. Start `output-close-<id>` and join it as today.

Both atoms are volatile. Status writes `:status-session`, then reads `:session`; the closer writes `:session`, then reads `:status-session`. At least one of them sees the other's write:

| Interleaving | Status sees | Closer sees | Outcome |
|---|---|---|---|
| status 1–3, then closer takes, then status 4 | `s` still there | `:status-session` = `s` | the closer waits; `:status` runs, returns, clears; `:close!` after it |
| closer takes, then status 1 | nil | – | no `:status` |
| status 1–2, closer takes, status 3 | `:session` ≠ `s` | `:status-session` = `s` | no `:status`; the closer waits until 5 clears it (µs) |
| status 1–5 done, then closer | – | nil | `:close!` at once |
| status 4 hangs (against §1.9) | – | `s` for `CLOSE_MS` | `:close!` after 500 ms, under the `:status` (it started before the close; logged) |

## 4. The reopen take (A1, A2)

A `{:reopen? true}` from any driver call on the streaming thread, running or not, CASes `:session` from this session to nil at once, and sets the loop's `:dead`:

| Thrower | `@running?` | CAS wins | `:dead` | Who calls `:close!` | Tail |
|---|---|---|---|---|---|
| loop `:send-frame!`, `:ready?`, `:buffer-state`, recovery `[]` | true | yes | `:taken` | the streaming thread, in `drop-session!` | none; reopen after `REOPEN_MS` |
| the same | false (Stop's CAS came first) | yes | `:taken` | the streaming thread; Stop's `close!` finds nil | none (C-8) |
| the same | false | no (Stop's `close!` took it) | `:lost` | Stop's `close!` | none |
| tail `:ready?` or tail `[]` | false | yes / no | `:taken` / `:lost` | streaming thread / Stop | ends at once |

Today's `reopen` (`se:385`, set at `se:418` and `se:434` only while running) goes. `:dead` ends both `while` loops (`se:469`, `se:604`), which already end on `@running?` false.

## 5. Call sequences, before and after

These are in the replays' compact form (`replays.support/compact`): `[session call ×N]`, with `:ready?` and `:status` left out unless named. "After" is what each phase's red-first test asserts, through `rd/violations` = `[]` and the sequence.

| Scenario (replay) | Before (853fac6b, patched replays) | After | Phase |
|---|---|---|---|
| plain Stop (pin) | `[[0 :open] [0 :lit n] [0 :dark 3] [0 :close]]` | the same | – |
| FV10: a lit send in flight at Stop throws (`fv10`) | `[[0 :open] [0 :lit 3] [0 :close]]` | `[[0 :open] [0 :lit 3] [0 :dark 3] [0 :close]]` | A1 |
| a first lit send in flight at Stop throws (model) | `[[0 :open] [0 :lit 1] [0 :close]]` | `[[0 :open] [0 :lit 1] [0 :dark 3] [0 :close]]` | A1 |
| FV9: a paced `:ready?` in flight throws once (`fv9`, made to throw once) | `[[0 :open] [0 :lit 3] [0 :close]]` | `[[0 :open] [0 :lit 3] [0 :dark 3] [0 :close]]` | A1 |
| FV9 as the replay has it: every `:ready?` throws after the release | `[[0 :open] [0 :lit 3] [0 :close]]` | `[[0 :open] [0 :lit 3] [0 :dark 1] [0 :close]]` (the last-chance `[]`, no `:ready?`) | A2 |
| FV12: `:buffer-state` in flight throws (`fv12`) | `[[0 :open] [0 :session-info] [0 :lit 3] [0 :close]]` | `[[0 :open] [0 :session-info] [0 :lit 3] [0 :dark 3] [0 :close]]` | A1 |
| FV3: a slow `:on-error` outlasts the join (`fv3`) | `[[0 :open] [0 :lit 3] [0 :on-error] [0 :close] [0 :dark]]` (C-3) | `[[0 :open] [0 :lit 3] [0 :on-error] [0 :close]]` (the stop gave up: exempt) | A1 |
| FV1: a lit send returns 1 ms before the deadline (`fv1`) | `[[0 :open] [0 :lit 3] [0 :close]]` (C-13) | `[[0 :open] [0 :lit 3] [0 :dark 1] [0 :close]]`, `:tail-claim` `:claimed` | A2 |
| FV1, returning past the cutoff by 20 ms at 5 fps (pin: `lit-send-late-for-the-tail-gets-one-dark-frame-test`) | `[… [0 :lit 2] [0 :dark 1] [0 :close]]` | the same, by a claim | A2 |
| FV8: paced, `:ready?` false through the tail (`fv8`) | `[[0 :open] [0 :lit 3] [0 :close]]` (C-13) | `[[0 :open] [0 :lit 3] [0 :dark 1] [0 :close]]`, with no `:ready?` between the last two | A2 |
| a tail `:ready?` that throws (plain) | `[[0 :open] [0 :lit 3] [0 :close]]` | `[[0 :open] [0 :lit 3] [0 :dark 1] [0 :close]]` | A2 |
| FV4: the tail's `:ready?` outlasts the join, then says yes (`fv4`) | `[[0 :open] [0 :lit 3] [0 :close] [0 :dark]]` (C-3) | `[[0 :open] [0 :lit 3] [0 :close]]` (the stop gave up: exempt) | A2 |
| FV5: `:status` after `open-session!`'s own close (`fv5`) | `[[0 :open] [0 :close] [0 :status]]` (C-3) | `[[0 :open] [0 :close]]`, or `[[0 :open] [0 :status] [0 :close]]` | B |
| FV6: `:status` after a reopen throw (`fv6`, `fv6-send`) | `[[0 :open] [0 :lit 2] … [0 :status] [0 :close]]` (C-8) | no `:status` on session 0 after the throw | A1 (the take) + B |
| FV11: `:session-info` after the close (`fv11`) | `[[0 :open] [0 :close] [0 :session-info]]` (C-3) | `[[0 :open] [0 :close]]` | C |
| FV7: `drain! 0` while the lifecycle thread is held at `se/start!` (`fv7`, `fv7-late`) | `drain!` returns; `registry nil`, `running? [true]`, sends keep coming | `drain!` blocks on `lock` until the start is done, then stops it: `registry nil`, `running? [false]` | D |
| a reopen throw after Stop's CAS (pin) | `[[0 :open] [0 :lit 2] [0 :close]]` | the same; the streaming thread closes it (`:taken`) | – |
| a tail `[]` that throws (pin) | `[[0 :open] [0 :lit n] [0 :dark 1] [0 :close]]` | the same | – |
| a send stuck past the deadline (pin: `stuck-send-gets-its-close-without-a-tail-test`) | `[:open :send :send :close]` | the same: `:gave-up` at the deadline | – |

## 6. The driver contract's words (`docs/OUTPUT_DRIVERS.md`)

Each change lands in the commit that makes the code do it.

- **C-13** (`:180`), A1 and A2, ★Q1 and ★Q2. It becomes:
  > When a projector stops (Stream → Stop, it's turned off, the app quits), its streaming thread sends `[]` up to `DARK_FRAMES` = 3 times, one frame interval apart, before its `:close!`, so a lost close still leaves the DAC dark. It does so after a `:send-frame!`, `:ready?` or `:buffer-state` that threw, too. The tail ends a quarter of a frame interval before the stop's deadline (`STOP_JOIN_MS` after it began). When none of its `[]` went by then (the last frame returned too late, or a device-paced driver's `:ready?` never said yes, or threw), one `[]` goes at once, with no `:ready?` first, unless the stop has already given up waiting: the stop and the streaming thread settle that under one lock, and a stop that finds that `[]` under way at its deadline waits for it up to `CLOSE_MS` more. A second stop while the first waits (Quit after Stop) keeps the first's deadline. There's no tail after a `{:reopen? true}` error (C-8), when the app gave up waiting for the projector's thread and closed its session under it (C-4: a send still stuck at the stop's deadline, or a stop whose wait ran out), for a session nothing was sent to, or after a tail send that throws. A device-paced driver's `:ready?` is asked before each of the others, with a wait of at most one interval; a buffered driver's tail asks nothing first. A buffered driver's `:close!` must blank the beam itself: lit points still queued in the device play after the tail's `[]` unless the close clears or blanks them.
- **C-8** (`:175`), A1: add "The app takes the session at the throw, so no `:status` starts on it after it either."
- **C-9** (`:176`), B: add "A `:close!` waits for a `:status` already under way, up to `CLOSE_MS`."
- **§1.4** (`:97`, `:100`), A1 and A2.
  - The error row: "reports the error, calls `:on-error`, then `:send-frame!` with `[]`; once the projector is stopping, the dark tail is that `[]`."
  - The stop row's last sentence: "… sends `[]` up to `DARK_FRAMES` = 3 times, one frame interval apart, or once at once when none of them could go in time (C-13)."
- **§1.8** (`:201`), A1: "A `:reopen?` error from a projector that is stopping ends the stream: the streaming thread closes the dead session itself, and sends it nothing more."

## 7. The pin

These pass on today's code and keep passing. Each lane runs them on every commit, by namespace (`clj -M:mac-arm:test -n …`).

- **Existing**: the list in `00-plan.md` §8.3: the `streaming-engine-test` tail and close tests (`:649`–`:1161`), the `streaming-engine-pull-test` stop tests (`:146`, `:158`, `:192`), the `output-lifecycle-test` drain and status tests, and `recording-driver-test` (every row but the new one).
- **NEW, committed in Phase 0 and green there**: `streaming-engine-stop-test/a-tail-send-that-throws-ends-the-tail-test` and `/a-reopen-throw-after-stop-gets-no-tail-test`. They pin C-13's and C-8's exemptions, which the new tail rule must not widen.
- **Changed on purpose, each in its fix's commit**:
  - `streaming-engine-test/stop-sends-a-dark-tail-before-the-close-test`'s second `testing` (`:918-929`), A2: from "no `[]`, C-13 unchecked" to "one `[]`, checked".
  - `streaming-engine-test/late-dark-frame-after-a-slow-ready-goes-nowhere-test` (`:1011-1020`), A2: deleted. The late `:ready?` it tests is gone; its C-3 point is `a-slow-tail-ready-past-the-close-sends-nothing-test`.
  - `recording-driver-test/c-13-dark-tail-before-close-test` (`:156-165`), A1: gains "a lit send threw last" → `[[:c-13 :close]]`. "the tail's [] threw" → `[]` stays.
  - The walk's inv 6 limit (`output_runtime_walk_test.clj:401`), A2: `+ CLOSE_MS`.
- **Outside oracles**: none touched (no IDN wire change; `sent-frames-golden-test` sends no Stop).

## 8. The model, per phase

Each phase changes `.agents/skills/verify-output-lifecycle/` in the same commit as its code: the action from the code, its step-table row, and each Recorded cell it moves, with the runner's trace id and the reason. Then it shows the changed check can still fail: break the code the way the invariant guards against, uncommitted, change the model to match, see TLC go red, and `git restore` both. The sync commit moves in a commit of its own.

| Phase | Actions (OutputEngine unless named) | Recorded cells: before → after |
|---|---|---|
| 0 | none; the sync moves bf5f03c3 → 853fac6b; `replays/support.clj`'s `lit-frame` becomes a Frame, the holds count points, `fv7`'s `se/start!` redef is variadic | all as recorded |
| A1 | `LoopEnds` reads `sent` and `dead` (not `lastSent` and `lastThrew`) and keeps the throw's kind in `tailFate`; `SendRecovery` splits into `RecoverySeesRunning` / `RecoverySkipped` / `SendRecovery` (start) / `SendRecoveryReturns`; every reopen outcome (`LoopReadyThrows`, `SendThrowsReopen`, `LoopBufferStateThrows`, the recovery's) takes `session` and sets `dead`; `DropSession` closes only a taken session | `DarkAfterReadyThrew`, `DarkAfterSendThrew`, `DarkAfterBufferStateThrew`: BREAKS → as printed (expected: FV1's margin after the throw, until A2); `NoLoopCallAfterClose`: BREAKS 16 → holds; `DarkBeforeClose`, `DarkTailOfThree`, `NoCallAfterReopen`: → as printed |
| A2 | `TailLate`, `LateReady`, `LateReadyReturns`, `PassLateBy` go; NEW `TailClaims` / `TailClaimRefused` (under the lock with `JoinGivesUpUnclaimed`), `JoinSeesClaim`, `PassGrace` (time passes only while the claimed `[]` is in its call), `TailLastChance` (a `[]` with no `:ready?`), `DarkReadyThrows` (plain: "no"; reopen: dead); `DarkReadyReturns` true goes on to `InTime` or a claim | `DarkAfterLateFrame` 16 → holds; `DarkAfterPacedTail` 19 → holds; `DarkAfterReadyThrew`, `DarkAfterSendThrew`, `DarkAfterBufferStateThrew` → holds; `NoTailCallAfterClose` 21 → holds; `NoLateDarkAfterClose` holds → holds; `DarkBeforeClose` → holds; `DarkTailOfThree` → BREAKS, as printed (FV2 or the single `[]`) |
| B | `StatusCall` splits into `StatusPublishes`, `StatusRechecks`, `StatusCallStarts`, `StatusReturns`; `DriverClose` waits on `statusSession # s`, or on a NEW `StatusWaitRunsOut` (time passes only while `:status` is in its call) | `NoStatusAfterClose` 9 → holds; `NoCallAfterReopen` → holds |
| C | NEW `OpenSeesRunningForInfo` between `OpenReturns` and `SessionInfoCall`; false goes to the CAS-and-close | `NoSessionInfoAfterClose` 10 → holds |
| D (OutputRuntime) | `RegisterEngine` and `StartEngine` become `RegisterAndStart`; `ClosedRecheck` goes; `LifecycleWaits` lets `DrainWaitGivesUp` fire in every lifecycle state (the stall) | `NothingRunsAfterDrain`, `NoSessionOpenAfterDrain`: holds → holds, now with the stall let in. Without `RegisterAndStart`'s lock, under the same rule, P3a breaks again (the check that can still fail) |

After E the runner exits 1 with `DarkTailOfThree` the only break, so SKILL.md's "Today it is 1" stays true. The "FV7 needs a stall" paragraph, the "Left out" line about a tail `:ready?` that throws, and R4's call split for `SendRecovery` and `StatusCall` are gone.
