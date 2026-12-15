# Review: E-STOP and BLACKOUT, correctness and safety (estop-and-blackout/p1)

Reviewer, read-only. Reviewed HEAD **cfb93621** (commits 237e651f, 77cbf4bb, cfb93621). I used `origin/master...HEAD` (three dots, from merge base 6f7df0f4): master has moved on to 113fbdec, so the two-dot `origin/master..HEAD` diff also shows master's own newer commits reversed (the bend effect, the content.edn files).

**The worktree changed while I reviewed.** Uncommitted edits showed up in 18 files (`latching.clj`, `vibes/engine.clj`, `dark_contract_test.clj` and others), so the other agent is still working in it. Every finding below is against HEAD. My probes ran on a `git archive HEAD` copy in `/tmp/estop-review/head-tree`, using the scripts `/tmp/estop-review/probe.clj` and `probe3.clj`, with the plain clj CLI and JavaFX headless. Where the uncommitted work already deals with a finding, the finding says so.

## Findings

### F1 (blocker): BLACKOUT's latch generation goes into a state that isn't dark yet, so a tick can release the latch onto light. *Ran*
- **Where:** `events/latching.clj:61-72` (`wrap-latch-gen`); `events/handlers/vibes.clj:47` (`handle-pointer` press: `{:dispatch {:vibe/press ...}}`, which has no `:state`); `events/handlers/triggers.clj:109` (`run-action`); `vibes/engine.clj:385-395` (`blackout`).
- **What:** `wrap-latch-gen` writes `:latch-gen` into the result of the event that carries `:dark-latch/blackout`.
  - For a pointer press (the toolbar button or Perform's pad) and for a learned note, that event is the router. Its state is still the lit state from before the press. BLACKOUT only runs later, in the inline `:dispatch`. `state-first` writes `:state` before that dispatch runs.
  - Even for a direct `:vibe/press`, the press's own state still has the test pattern and Identify on. Only the inline `:transport/stop :reason :blackout` clears `:calibrating-projector-id` and `:identify`, and the mask reads E-STOP only.
  - So a show-clock tick that reads state between two of those writes renders the frame, publishes it, and then `dark-latch/release!` releases the latch (`show_clock.clj:245`). The engines then send about one tick (~17 ms) of the old look, or of the test pattern, after BLACKOUT has already gone dark. The window is the run time of the inline pipeline. It is short, but every press from the controller pad (the reason BLACKOUT keeps the latch) or the toolbar opens it, so a few presses in a hundred can let light out (an estimate from the timing; I didn't measure it).
- **Probe output:**
  - Pointer press with gen 7. Write 1: `playing? true`, cues `#{[0 0] [2 0] [0 1]}`, `latch-gen 7`, test-pattern frame 537 points. Write 2: `playing? false`, `latch-gen 7`, `calibrating :p1`, still 537 points. Only write 3 (the `:transport/stop`) is dark.
  - Learned note with gen 8: the same three writes.
- **Why it matters:** the plan (§ Decided; invariant 4) promises that "no stale lit frame follows". The HEAD test R22 (`dark_contract_test.clj`) dispatches `:vibe/press` directly and checks only the final state, so it passes with this bug.
- **Fix:** carry `:dark-latch/blackout` down the chain and write the generation only in the chain's last state. Assert that every state carrying the generation has `playing? false` and no test pattern or Identify.
- **Uncommitted work:** `carry-blackout` and the rewritten R22 do exactly this. The same probe run on the uncommitted tree shows `latch-gen` only on the final, dark write. Commit it, then re-review it. One point to check there: a result with both `:dispatch` and `:dispatch-n` tags both leaves.

### F2 (blocker): after E-STOP clears, auto-advance lights the next vibe with nobody touching anything. *Ran*
- **Where:** `vibes/engine.clj:361-366` (`clear-estop`).
- **What:** `clear-estop` keeps `:current` and calls `restart-rotation`. `rotation/turning?` never looks at whether anything is playing.
  - Probe: AUTO on, two vibes, the second one with a bed.
  - E-STOP is cleared at t=4100.
  - At 49110, `due` returns `:vibe/arm`, and then `:vibe/advance :gap`.
  - The advance gives cues `#{[2 0]}`, `playing? true`, `fx-on [[0 3]]`.
- **Why it matters:** this breaks D1, "clearing it brings nothing back", and the plan's "then nothing comes back by itself". E-STOP is the emergency control.
- **Fix:** on the clear, give the rotation nothing to turn. Either set `:current nil`, so that a person's press or select enters a look, or add a flag that `turning?` reads until a person starts something. Add a fuzz invariant: after an E-STOP clear, nothing plays until a person's event.
- **Related, older than this branch:** auto-advance also relights after ■ Stop. That is a question for the owner.
- **Uncommitted work:** doesn't touch this. `clear-estop` still calls `restart-rotation`.

### F3 (should-fix): `reconcile` turns FX on during E-STOP. *Ran*
- **Where:** `vibes/engine.clj:600` (`reconcile`), the `(and blackout? (not (and old vibe)))` branch, which comes before the `estop?` check.
- **What:** turn BLACKOUT on, then E-STOP (Esc), then delete the current vibe. The next vibe's FX `[0 3]` come on during E-STOP and are still on after the clear (probe).
- **Why it matters:** R12 says FX are off after the clear, and the engine is supposed to do nothing during E-STOP. An effect on its own makes no light.
- **Fix:** add `(not estop?)` to that branch.
- **Uncommitted work:** fixed there (`switch-unlit` under `(not estop?)`).

### F4 (should-fix): BLACKOUT during a solo FLASH loses the bed. *Ran*
- **Where:** `vibes/engine.clj:390-393`.
- **What:** `let-go-of-flash` plus `:duck {}` throws away the bed that the solo FLASH ducked. A FLASH release would have brought it back with `restore-ducked`. Probe: the ducked bed is `[0 1]`. After BLACKOUT, cues are `#{}`, and after Play still `#{}`.
- **Why it matters:** this misses R20 ("the bed back"). The bed stays gone until the vibe changes.
- **Uncommitted work:** starts the ducked bed inside `blackout`. Check that the `:cue` pulse it sends during BLACKOUT is intended.

### F5 (nit): E-STOP never clears BLACKOUT's flag. *Ran*
- **Where:** `vibes/engine.clj` `go-estop` and `clear-estop`.
- **What:** after BLACKOUT, then E-STOP, then its clear, `:blackout?` is still true (probe). The BLACKOUT button stays lit, the rotation waits, and a Record starts with `:dark? true` (`recording.clj:276`) while nothing is held.
- **Fix:** have `go-estop` set `:blackout? false`.

### F6 (nit): two corners where the lasers stay dark and nothing releases them. Both fail safe. *Read*
- **A throwing handler:** if a BLACKOUT press's handler throws, `:latch-gen` is never written. The latch stays engaged until the next BLACKOUT, E-STOP clear or Stream. At HEAD the pointer path is worse: the lit outer state is written first and then the inner press throws, so the latch is released onto light. The uncommitted work turns this into "stays dark".
- **A race:** a BLACKOUT engages between an E-STOP release's stamp and that release being queued, and lands in the queue before it. The BLACKOUT sees E-STOP still on, so it writes no `:latch-gen`. The clear then uses a stale stamp. The lasers stay dark while the UI shows nothing dark.
- **Fix:** always write `:latch-gen`, and have `tick!` release it only when `(not (ex/estop? state))`.

### F7 (nit, older than this branch): Stream releases the latch during E-STOP. *Read*
- **Where:** `events/handlers/connection.clj:14`.
- **What:** Stream releases the latch even while E-STOP is on. State still keeps everything dark, but the extra protection is gone.
- **Fix:** don't release while `estop?`.

### F8 (nit, owner question): BLACKOUT ends on starts that no person made. *Read*
- **Where:** `timing.clj:134`; `install-chase` (`timing.clj:217-229`).
- **What:** a MIDI Start, Continue or MMC Play, and timecode taking a show over while nothing is held, now light and end BLACKOUT.
- **Why it matters:** the plan says "A person's start ends it". If these shouldn't count, gate them on `blackout?` as well.

### F9 (nit): stamping input releases is now dead code. *Read*
- **Where:** `latching/stamps?` (`latching.clj:44`).
- **What:** it still stamps every `:trigger/input` release, but no input can clear E-STOP now, because E-STOP has no binding.

## Checked, no finding
- **Safety stage:** the only change is `:blackout?` → `:estop?` in `engine-inputs` and `projector-frame`.
  - `safety.clj`, `frame_rules.clj`, `safety_guard.clj`, `test_pattern.clj` and `streaming_engine.clj` are unchanged.
  - The renamed tests in `multi_engine_test` keep their expected values.
  - cfb93621 carries a `Safety-reviewed:` trailer.
  - The mask covers E-STOP, including the wake E-STOP. Under BLACKOUT the test pattern is turned off by `:transport/stop`, not by the mask, which is fine once F1 is fixed.
- **The latch generations:** E-STOP, Stop streaming and BLACKOUT each engage a fresh generation, so the tick's `release!` of an older `:latch-gen` does nothing. `blackout-latch-release-test` is a real pin: it would fail if the release moved before `publish!`.
- **E-STOP:** `let-go-all` drops every intent, and a chased one stays stopped for its episode. `wrap-dark` holds `:playing?` false on every result. Identify, calibration and pattern steps are refused. The watchdog and focus loss drop the `:estop` hold and leave E-STOP on.
- **Start sites:** grid (3 calls), the engine's `start`, shows and a new timeline intent all pass `start-opts`. Recording (its own BLACKOUT rule) and offline render (not live) don't, which is fine.
- **Auto-advance and vibe edits during BLACKOUT:** they don't light anything (`turning?`, `advance` re-checks, no `refresh-bed`).
- **New, Open and undo:** `reset-session` keeps `:estop?`, `:blackout?` and `:latch-gen`. `:vibe-runtime` isn't one of the history roots.
- **Recording:** consistent apart from F5. `wrap-capture` is outside `wrap-dark`, so the end of BLACKOUT is captured in the same event as the start. E-STOP's `:transport/stop :reason :estop` counts as a `:stop`, so the take ends.

VERDICT: fix-first
