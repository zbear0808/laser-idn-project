# Review: the output-lifecycle model's faithfulness to the code

Reviewer, read-only. Branch `formal-verification/integration` at e057b4de. `src/` there is the same as at 6f7df0f4 and a0d02b10, so line numbers are the same at all three.
Scratch: `~/scratch/fv-review/` (base, v1–v4 copies of the skill dir; `replay/` is the appendix's `fv_replay.clj`, byte-identical; `replay2/fv_review.clj` holds new replays).

The baseline `clj -M:tlc ~/scratch/fv-review/base` matches the skill's table row for row (P1 14, P1b 14, P2a 10, P2b 14, P2c 9, P2d 9, P2e holds, P3a 9, P3b 10; 10 s). *Ran.*

## Findings, most severe first

### R1 (should-fix): P1 has two more red paths. FV1's fix doesn't close them, and one is outside the model

TLC prints only the shortest trace per invariant, so FV1 hides the other ways P1 goes red. FV1's tier-2 plan must know about them:

- **R1a, a device-paced driver whose tail `:ready?` says no.** This is in the model, and it is red with no stuck call and no interrupt. Scratch v1 makes FV1's suggested fix (one `[]` past the cutoff while `:session` is this session: `TailInTime` allows `i = 0` past the cutoff). P1 still breaks, in 17 steps: the tail's `:ready?` is under way across the cutoff and says no, so the tail ends with no `[]` (`streaming_engine.clj:290-291`, `:309`). Scratch v2 goes further and turns time off (`PassCutoff` never fires). P1 still breaks, in 20 steps: `DarkReady` says false 3 times, `TailEnds`, `JoinEnds`, then the close on a lit frame. *Ran*: `fv_review.clj paced` gives an engine at 60 fps whose `:ready` turns false before a plain `stop-all!`. The output is `calls [[0 :open] [0 :lit 3] [0 :close]]` and `violations [{:clause :c-13 … "closed after a lit frame with no dark tail"}]`. Under the owner's P1 this is real. C-13's sentence "`:ready?` is asked before each" exempts nothing.
- **R1b, `:ready?` throws in the loop after the CAS.** This is outside the model, and its "Left out" entry is wrong. The skill says "`:open` or `:ready?` throwing (a retry is a delay)". In the loop, though, a `:ready?` throw is caught by the `try` at `:346`, which sets `last-threw` (`:370`), and `:403` then skips the tail. `threw[s]` only tracks sends, so the model can't see this. *Ran*: `fv_review.clj ready-throws` holds `:ready?` across the CAS, then it throws. The recorder reports C-13, `[[0 :open] [0 :lit 3] [0 :close]]`.
- **Fix:** add both to the skill's table as FV8 (R1a) and FV9 (R1b), and send them with FV1 to the owner (dark tail). In the model, add `LoopReadyThrows` (sets `lastThrew` but not `threw[s]`, then goes to `onError` or `loop`) and delete the left-out line. In code: R1a means either a `[]` with no `:ready?` wait as the tail's last chance, or C-13 says paced drivers may get none. R1b means the tail goes after a non-send throw.

### R2 (should-fix): OutputRuntime has no time rule and no `shutdownNow`. FV7 can't be ranked, and a fixed model would stay red

- `DrainWaitGivesUp` (OutputRuntime.tla) fires whenever `lc # "idle"`, including `register`, `start` and `recheck`. Those are straight-line code (`output_runtime.clj:124-127`). `drain!` gives up only after `timeout-ms` plus `CLOSE_MS` (`:340-350`): 2.5 s in the app (`app.clj:281`), 0.5 s in the walk. So FV7 needs one thread starved for that long between two instructions, the very stall OutputEngine's "Time:" rule leaves out. Scratch v3 gives the runtime that rule (no give-up in those three states): P3a then **holds**. *Ran.*
- `shutdownNow` interrupts the lifecycle thread's join, and the second wait gives it `CLOSE_MS` to close. The model has neither. Scratch v4 makes FV7's fix ("`register!` and `se/start!` one step"): P3a holds, but P3b still breaks in 12 steps. `drain!` gives up while the lifecycle's own stop sits in its join, and the code can't take that path, because the interrupt ends the join and `close!` runs at once (`:416-421`). *Ran.*
- **Fix:** model `DrainWaitGivesUp` as "the lifecycle is in a join or stalled". Have it force the lifecycle's `JoinGivesUp`, then `CloseClearsSession`, before the second wait ends. In the skill's FV7 row, say "needs the lifecycle thread stalled ≥ `timeout-ms` + `CLOSE_MS` between `register!` and `se/start!`".

### R3 (should-fix): P1's exemption is wider than C-13
`ClosedByStopAfterItsWait` exempts any session whose **last send threw** (`~threw[s]`). C-13 (`OUTPUT_DRIVERS.md:151`) exempts only a reopen, an app that gave up, a session with no sends, and "a tail send that throws". The code skips the tail after a loop send that throws once the CAS has run (`:370`, `:374`, `:403`). The model, the plan's P1 wording and the recorder (`send-threw?`, `recording_driver.clj:84`) all agree with the code, and only the doc disagrees. Owner decision: widen C-13's text, or send the tail. *Read.*

### R4 (nit): a driver call and its wait are one step
`LoopReady`, `DarkReady`, `OnError`, `SendRecovery` and `StatusCall` each merge a call's start and its return. Their pre-states (`ready`, `darkReady`, `onError`, `recovery`) let time pass before the call starts, though the code calls straight after its guard (`:343-347`, `:290-291`, `:374-378`). So the model has timeout traces where the call *starts* after `:close!`. In the code those happen only via an interrupt in a µs window. Today's results don't change, since the shortest traces don't use them. But the FV3/FV4 and FV5/FV6 fixes guard each call (or make close wait for `:status`), and they need a separate start step and return step. A plain `StatusCall` can't express "close while `:status` runs". Also: `drop` is Busy, yet `close-session!` waits `CLOSE_MS` on the streaming thread (`:435`), which is harmless. The skill's claim "each action is one atom operation, one guard read or one driver call" isn't true of these rows, nor of `LoopSeesRunning`, `StartEngine` or `DrainWaitGivesUp`. *Read.*

### R5 (nit): the "one Stop" bound hides that a second `stop-all!` moves the deadline
`stop-all!` resets `:stop-deadline` on every engine before its CAS (`:536`), including one already stopping. `drain!`'s second stop therefore moves the cutoff of a tail that hasn't started yet (`:301` reads it once). FV1's fix ("one `[]` while the join runs to the deadline") must use the first stop's deadline. *Read.*

### R6 (nit): coverage of the promises
No invariant checks C-10. P3 is not C-10, though plan §2.2 says it is. P2c checks `:status` after `:close!`, but C-9 is stricter ("only while the projector runs"): FV5's trace already breaks it at step 6. *Read.*

## The step table (check 1)
Every other row matches the cited code at HEAD, line by line: open, recheck, loop, send, throw, reopen, drop, tail, stop, join, close, status, submit, sync, register, start, recheck, run-next, stop-engines, CAS, dissoc, drain. Merging the loop's two `@running?` reads with their park is sound, because time can pass in `loop` while it runs. Keeping the tail Busy is sound too, because its parks end before `cutoff` (`:307`). Overshoot is left out, and it only widens FV1. *Read.*

## Each FV (check 3)
- FV1 **real**. *Ran*: it reproduces (the session closed 22 ms before the deadline, C-13). Window: a send or frame that returns in the last quarter interval.
- FV2 **artefact**. P1b is the recorder's stricter form, and the behaviour is allowed under Q2 A.
- FV3 **real**. *Ran*: it reproduces with the interrupt. It also reproduces **by timeout with no interrupt** (`fv_review.clj slow`: a provider that takes 1.3 s gives `[[0 :open] [0 :lit 3] [0 :close] [0 :lit]]`, C-3). That is the app's realistic path.
- FV4 **real**. *Read*: the interrupt path, and a stuck `:ready?` in the paced tail by timeout.
- FV5 **real**. *Read*: `:566-569`, no lock.
- FV6 **real**. *Read*: `:400-402` → `:472-477`.
- FV7 **real, stall-only**. *Ran*: both variants reproduce, with holds of ≥ 500 ms. The window needs a 2.5 s single-thread stall in the app (R2), so it ranks low, though the fix is cheap.

## G1 = H1 (check 4)
The verdict is plausible and the likeliest, but **not shown**. The four seeds pass alone, and the reading of their steps is inference. The H1 replay reproduces the message only with the close thread held. Neither R1a nor R1b can be G1, because the walk uses no device-paced driver (grep `:ready` in `output_runtime_walk_test.clj`: none). FV1 can't be ruled out for seed 103. A cheap way to tell them apart in G1's plan: H1 logs "is still sending after its join; closing its session under it" (`:543`) before the failing close, and FV1 never does. *Read.*

## Bounds and what's left out (check 5)
Fixes would need these: `:ready?` throwing (R1b); the runtime's interrupt and its time rule (R2); call start and return as separate steps (R4); two stops on one engine (R5). The rest of "Left out" is safe for today's findings.

VERDICT: model faithful with fixes
- FV1 real · FV2 artefact · FV3 real · FV4 real · FV5 real · FV6 real · FV7 real (stall-only; the runtime model can't tell)
