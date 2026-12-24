# Review: wave 4 calibration lane (D23), concurrency, per-frame state and the models

Read at `c6c79b4e` (diff from `66bbba55`). No fault in what is lit, and no race found: whether a laser is dark is decided from its own run of its own chain, never from the shared error map. The findings are two documentation gaps and three nits.

## Findings

### 1. should-fix · AGENTS.md doesn't guard what now decides darkness, and its status line is old · Read

`AGENTS.md:147` (§ Safety Stage, Files) and `AGENTS.md:185`.

- **Wrong:** `run-chain` (`multi_engine.clj:137-138`) now sends the laser dark on `effects/chain-run`'s `:clean?`. That flag was only the chain cache's until now (`frame_service.clj:238`). `animation/effects.clj` isn't in the "ask first" list, and neither are `chain-of-maps?`, `calibration-of` and `report-chain-failed!` in `multi_engine.clj`.
- **Why it matters:** someone who loosens `:clean?` for the cache (say, an effect that throws once and then works counts as clean) lights a laser D23 darkens, with nothing telling them to ask. The tests and the model's trigger list would catch it later.
- **Also:** line 185 says "exit 0 today (FS1 to FS7 are fixed)", and its list of causes has neither a failing effect nor a wrong shape. It is FS1 to FS9 now.
- **Fix:** add those names, and "`chain-run`'s `:clean?` in `animation/effects.clj`", to line 147; update line 185.

### 2. nit · a colour effect that fails makes the error flicker under a strobe, and floods the log · Ran

`multi_engine.clj:149-154` (`calibrate` clears on every clean run).

- **Seen:** a calibration Hue Shift whose `:degrees` is text, and a show flashing 3 ticks on, 3 ticks all dark points. In 60 frames: 30 dark with the error, 30 all-dark frames with the status `:streaming`, and 40 log lines, 10 of them with a stack. A Corner Pin under the same show: an error on all 60 frames, two log lines.
- **Why:** colour effects skip dark points, so the failing code never runs on an all-dark frame. The run is clean and the error is cleared. FS5 was the same harm by another route.
- **How likely:** low. The calibration tab offers only `:calibration` effects, and none of the built-in ones does this on an all-dark frame. It takes an edited file, or an add-on's calibration effect that skips dark points.
- **Not new:** the log lines and a flickering warning were there before. What is new is that an error flickers. No light is wrong either way.
- **Notes to correct:** the as-built note and `SKILL.md`'s "Left out" say "a frame with no points". It is also a frame with no lit points.
- **Fix, later:** clear `[:projector-effects id]` after a clean run only when the frame had a lit point or the chain has no enabled effect. The `[:effect …]` key needs the same to stop the log lines.

### 3. nit · the error can name an effect that works · Ran

`multi_engine.clj:117-131` (`report-chain-failed!`).

- **Seen:** a chain of a working Corner Pin and failing RGB Curves, while a cue's failing Corner Pin has the same error key: "Its calibration failed at Corner Pin, RGB Curves". The other way round, another chain's working effect clears the key in between, and the error names nothing.
- **How likely:** the key is the item's id. The app gives every item its own, and a paste gets new ones, so it takes items without ids in an edited file.
- **Effect:** the words only. The skill says so under "Left out".
- **Fix, if wanted:** have `chain-run` give back the instances that failed, and name those. Then no shared state is read at all.

### 4. nit · no invariant says a disabled effect leaves the laser lit · Read

`SafetyStage.tla`, kinds `throwsOff` and `unknownOff`. Each invariant about light says when it must be dark, none when it may not be. So a model where `throwsOff` darkens the laser would still pass P2d. That error is on the safe side, and `a-disabled-calibration-effect-is-no-failure-test` pins it bit for bit on the real code. One line under "Left out" would do.

### 5. nit · `docs/OUTPUT_DRIVERS.md:222` still shows "Corner Pin skipped; Interlock open" · Read

Nothing makes that warning any more. The lane asked for the change in its as-built note; it is still open for the integrator.

## Can a cue and a calibration affect each other?

No, apart from the words in finding 3. *Ran*, with one id shared and with no ids at all:

| Case | Result |
|---|---|
| A cue's effect fails, the calibration's with the same key works | the same bits as before, `:streaming` |
| The calibration's fails, then the cue's with the same key works | dark, and the error stays |
| Two lasers with the same key, one failing and one working | each keeps its own light and status |

## Checked, nothing wrong

- **Stress (Ran):** four lasers on four threads, a new random saved calibration on every frame (working, failing, unknown, wrong shape), shows and test patterns. At the same time: two threads running cue effects with the same ids, one laser that always fails, one that always works, and two status threads. In 547,963 frames and 1,637,873 status reads: nothing lit that should be dark, nothing dark that should be lit, no missing or stale error, never OK for the failing laser, never an error for the working one.
- **Edits inside a tick (Read):** the chain, the zone, the brightness and Decimate's budget come from one snapshot, and `calibration-of` reads it once per frame.
- **Caches (Read):** the setup cache is keyed by the item's identity and the effect's definition, and keeps nothing for one that throws. Kernels are made on each call. The timing contexts are kept per thread.
- **Calibrate with no cue playing (Ran):** there is no timing context then, so an effect that needs one would now go dark where it was skipped. None does: 20 modulators over every numeric parameter of every effect, 2,880 cases, and keyframes on Intensity over time and place, all drew.
- **Routing on the clock's thread (Read):** `decimate-of` catches a wrong shape, so one bad record can't stop the tick for the other lasers.
- **New, Open and undo (Read):** the lane adds no runtime state. The one key it reports is cleared by the next frame, drawn or not, as before.
- **`output_runtime.clj` (Read):** the two edits are in pure readers. No read or write of the registry, the queue, `:running?` or a session, and no driver call, moved. The poll still reads the errors, then the state.
- **An unknown effect is reported only while some key is failing (Read):** its own `[:effect …]` was just reported on the same thread, and `config-errors` reports it from the settings anyway, so it can't read OK.

## The models

| Run | Result |
|---|---|
| `verify-safety-stage`, as committed | exit 0, 1,473,880 states, all twelve as recorded, no covered code changed since the sync |
| The same with two edits | exit 0, 23,326,404 states, all twelve hold |
| The model at `0bd813a2`, before the fix | 1,754,544 states; P2d and P2e break in 4 steps, trace d1382e60, as the table says |
| `verify-output-lifecycle` | exit 1, every row as recorded, no covered code changed since the sync |
| `replay.clj` | FS8 and FS9 print what the skill says |

Breaks I made in copies of the model:

| Break | What goes red |
|---|---|
| A failing effect skipped | P2c, P2d, P4a, P4b |
| A wrong shape read as none | P2c, P2e, P4a, P4b |
| The pattern's outline kept | P2b, P2c, P2d, P2e |
| `config-errors` given only the `:items` | P4b, 3 steps, trace 47573ba1 |
| `undrawn` keeps the error | P4c, 9 steps, trace 4ea16768 |
| A failing effect dark but not reported | P4a, P4b |

- **P2d and P2e aren't vacuous:** each breaks alone of the two when its own cause is let through, and both break on the pattern's path separately from the show's.
- **They describe the code:** `chain-of`'s throw, `:clean?` and the one key match the actions. Leaving the `[:effect …]` keys out is right, since no light and no status depends on them.
- **Sync commits:** `d0b2f8d1` is right for both. It is the only commit that changed the covered code since `1e2195a0` (safety) and `591f57dd` (lifecycle).
- The step table's line numbers match the code.
- Also run: `laser-show.backend.calibration-dark-test`, 19 tests, 629 assertions, green.

## Verdict

**LAND AFTER FIXES**: finding 1, two lines of AGENTS.md. The code and the models can land as they are.
