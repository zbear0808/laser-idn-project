# Parameter automation P4: as built

**Branch** `param-automation/p4`, from origin/master `21aa1690` (P1–P3 landed). Not merged. Platform: macOS arm64 (Apple silicon), Java 25.

## Commits

| Step | Commit | What |
|---|---|---|
| 4.1 | `9a5268a7` | `:automation-arm?` Record option (session state, `default-settings`, `state/domains.clj`, `handle-set-option` takes a boolean); `refusal` refuses only with no armed track **and** the arm off ("Arm a track or turn on Automation Arm to record …"); ● enabled with the arm on and nothing armed, its tooltip saying what it records. `subs/recording-settings` merges `recording/default-settings` (one default). |
| 4.2 | `92721b63` | NEW `laser-show.timeline.param-recording`: `recorded-effects`, `records?`, `touch-step`, `touched`, `closed-runs`, `pass-writes`. `automation/edit-points :replace` puts a new point at an edge that equals the point already there in once (§7.15 row 3). |
| 4.3 | `a965534f` | `clock-step` runs `touch-step` after the fader samples on the tick's NEW `:live` cue (`tick!` now makes the live state before `show-time/step`); `close-pass` moves the open runs into the pass; `pass-report` sends `:param-runs`. The render gives the recorded show's run `:automation-touch`; `cue-render` puts it on the ctx; `apply-show-look` gets neither it nor `:param-automation`; `effects/automated` skips a touched key. |
| 4.4 | `2956741d` | `with-automation-override` overrides nothing `param-recording/records?` names. |
| 4.5 | `5c84b1f2`, `e5e90d92` | `write-pass` applies `pass-writes` after `lay-takes`, one document change: "Record Take n" with a take, "Record Automation" without. |
| walk | `8bfaa282` | `recording-walk-test` gains a `:touch` step (arm toggle, press and move, release, typed value) and invariant 16. |
| fix | `ce37c0b4` | A modulatable parameter's static slider (`modulator_param_control.clj`) is a `gesture/slider`: a drag is one press. |
| 4.6 | `a5c90fa0` | The overlay draws each run on its parameter's lane as it records; TestFX. |
| move | `a432f43b` | Automation Arm moves to the track list's corner, beside Re-Enable Automation (see Deviations). |
| docs | `81516f36` | `docs/RECORDED_SHOWS.md` C-4.6. |
| sheet | `671ed739` | `test-support.contact-sheet`'s render mirrors the clock's `:automation-touch`. |
| deslop | `74f9965c` | `automation/effects-in` public, used instead of a copy; runs start from nil; `pass-writes` names effect and owner apart. |

## Ableton's manual (Live 12, "Automation" §26.2–26.4 and "Automation and Editing Envelopes" §25.1–25.4, read 2026-12-12)

- **Touch release** (§7.14's last row): "When using the mouse, the parameter returns to the previously recorded value as soon as you release the mouse. This is referred to in some applications as 'touch' behavior" (§26.3; §25.2.1 says it of Session recording). Built: the tick a press closes, the touch ends and the automation plays again; the written run ends with a jump back to the old value.
- **A new recorded curve after release** (§7.15 row 2, *unverified*): "when recording automation in a Session clip for the first time, Live uses the 'latch' behavior, regardless of the adjustment method" (§26.3). Built as the plan has it: a parameter with no automation gets an envelope or curve that holds the value left after the run.
- **Arrangement records in all tracks** with Automation Arm on, no track armed (§26.2): built (no route, no take).
- **Overriding** only "while not recording" (§26.4): built, `records?`.
- **Whether the arm is saved with the Set**: the manual doesn't say. Kept as the plan has it: session state, never saved.
- **A typed value** (§7.14, *unverified*): the manual doesn't say. Kept: one point, `:add`.

## Tests run

**Red first**, each before its fix:
- 4.1: `recording-handlers-test`, `recording-test`, the record controls' desc test: 9 failures, 1 error.
- 4.2: `automation-test` 2 failures (the duplicate edge point); `param-recording-test` didn't load.
- 4.3: `effects-test/touched-key-plays-its-hand-value-test`, `frame-service-test/automation-touch-reaches-the-render-test`, `show-clock-test/the-live-edit-is-sampled-test`: 4 failures, 1 error.
- 4.4: `timeline-handlers-test/a-recorded-effect-is-not-overridden-test`: 2 failures.
- 4.5: `recording-test` write-pass, quiet/no-take, faders and loop tests: 13 failures, 2 errors.
- The slider fix: `timeline-record-test/recording-a-slider-move-writes-its-curve-test` wrote three one-point `:add`s and three "Update param" steps.
- 4.6: with the view at the last commit, the overlay test errored and the slider test failed.

**Green at `74f9965c`:**
- Unit, one namespace set at a time: param-recording, automation, recording, recording-walk (default seeds: 29 passes, 4 with parameter moves), model, timeline-handlers: 241 tests. show-clock, frame-service (the frame goldens, not re-recorded), effects, recording-handlers, the record controls' desc test, subs, docs, comments, persistent, recording-spans, recording-count-in, contact-sheet, modulator-param-control: 375 tests. 0 failures.
- `RECORD_FUZZ_SEEDS=20` once while building the walk step: 129 passes, 18 with parameter moves, green. The 200-seed sweep is the integrator's.
- TestFX headless: timeline-record, timeline-automation, timeline-toolbar, modulator-editor (56 tests); timeline-editor earlier (with record, automation and toolbar, 82). 0 failures.
- kondo on src, test and scripts, and on dev: 0 errors, 0 warnings. `clj -M:mac-arm:reflection` passed, every file at its baseline. `callgraph dead` names nothing new.
- Scorecard rows only, in the counting JVM's options (escape analysis off), macOS arm64: `:tick-recording` 475,997 B (baseline 476,911), with Automation Arm on and nothing touched 476,070 B; `:tick-show-param-curves` 325,198 (325,885); `:tick-show-plain` 219,762 (220,527). No change claimed.
- Frames: the goldens stay green (no touch, no change). Sheets of a show whose track Scale follows a curve 0.5 → 1.5 over beats 0–4: `debug-output/p4-touch-none.png` (the curve plays: the circle widens) and `debug-output/p4-touch-held.png` (`:automation-touch` on its effect: the hand's 2.0 at every beat; Laser 2's sent row cut by its safety zone, which still runs last).
- Screenshots: `debug-output/p4-corner.png` (the arm on in the corner), `debug-output/p4-overlay.png` (a run drawn on the curve track as it records).
- Safety: no safety-stage file touched; zone-stage effects (Reroute included) have no number specs, so they never record (`recorded-effects-test`, the `:reroute` row of `pass-writes-table-test`).

## Deviations, and why

- **Automation Arm is in the track list's corner, beside Re-Enable Automation, not beside ●** (accepted by the owner in the fix round). Beside ● it took 30 px of the top bar (toggle 28, spacing 2; Capture is 25, ● 27): at 1280 px the zoom slider fell from 54 to 24 px, 8 above its 16 px minimum on macOS fonts. P2's 25 px Re-Enable button already tucked the zoom unit on Linux's fonts at 1280 (`138739a1`), so this would too. The corner holds Ableton's Control Bar pair, Automation Arm and Re-Enable Automation, side by side, and the bar is as wide as before (zoom slider 54 px again). **A question for the owner.**
- **The modulatable parameters' static slider is now a `gesture/slider`** (`modulator_param_control.clj`, outside §10's row). §1.9 assumed every parameter slider's drag is one press; that one sent each value as its own edit and undo step with no press, so a drag recorded as one-tick points. Now a drag is one undo step ("Adjust Amount") and one touch. `modulator-editor-test`'s two "the slider still sets it" checks press the slider first: a value set with no press is the model's echo.
- **Runs carry `:from`** (the value before the touch): a parameter with no automation needs it to start its new envelope or curve (§7.15 row 2). A run is `{:from :points :open?}`, not a bare point list.
- **A run on a clip is cut to the clip's window with its value interpolated at the edge** (§7.15 row 4), so the run's value at the clip's end is written, not only its samples inside.
- **A touch held into a new pass starts that pass's run at the pass's start** (a loop's wrap, a punch-in), so the run covers the pass from its first beat.
- **Stop ends a touch** at once (the session stopping counts as the arm off): after Stop a hand edit overrides, as Ableton's does when not recording.
- **Not in the plan's files:** `header.clj` (the toggle), `modulator_param_control.clj`, `subs.clj`, `test-support/contact_sheet.clj`. `persistent-test` gained no row: no recording setting is checked there; `recording-handlers-test/automation-arm-option-test` checks the arm is in no project file and survives New and Open.
- `chain-params-handlers-test/a-recorded-effect-is-not-overridden-test` is in `timeline-handlers-test`, beside P2.5's override tests and their fixture.

## What's left

- **For the integrator:** the full gate; `RECORD_FUZZ_SEEDS=200`; CI's Linux and Windows jobs (the toolbar test on Linux's fonts).
- *(Fixed in the fix round, below.)* **A pass written while a slider is still held seals that press** (`wrap-history`: any other undoable edit interrupts the open transaction), so in the app a touch held across a loop's wrap ends about 250 ms after the wrap, when pass 1's write lands, and the slider's later moves do nothing. The pure path (`loop-passes-write-their-touches-test`) holds the touch across the wrap. Fixing it means a pass write that doesn't interrupt a press, a history change: not built, a question for the owner.
- **Next is P5**, the envelope commands.
- Nothing needs hardware.

## Fix round (the integrator's review, `review-p4-0{1,2,3}-*.md`)

The branch was at `fee156ce`, with the three reports committed. The owner accepted the arm's place in the corner and asked for the touch held across a wrap to last as long as its press.

| Item | Commit | What |
|---|---|---|
| 03 #1-#4, #7 | `a2844fde` | NEW `param-recording/arm-on?`, one check for `records?` and the clock. `pass-writes` reads with `automation/envelope-of`, `model/curve-param-spec` and `model/curve-track-of` (now public). The track side of the recordable effects comes from `model/track-effect-owners`, whose entries carry `:effect`; `automation/effects-in` is private again. `replay/param-index` uses `curve-param-spec`. NEW `recording/recorded-run` and `with-recorded-run` are shared by show-clock's render and the contact sheet. Nits: show-clock docstring, the `get` in `effects/automated`. |
| 02 #1, #3-#6; 03 #5, #7 | `14f70517` | The overlay covers the span a move will replace (NEW `cc/tl-record-cover`), draws the move in `cc/tl-record-run` (the theme's red), clips it to the clip's span on an envelope row, draws a one-point move as a dot, and keeps only counts, ends and the clip in `::shown`. One `pass-values` reader for samples and moves; NEW `layout/row-param`. Arm, Overdub and Punch send `:toggle? true`, which `handle-set-option` flips against app state. The arm lights red (`.tl-automation-arm`). |
| 01 #1 | `2f5c62ec` | Each part of a run on a track curve goes into the curve that plays there (the hold rule), and NEW model op `:extend-curve` stretches it: forward by its length, or back by its start with its points kept at their beats. |
| Q2, 01 #2-#5 | `a719bd35` | One recording is one undo step. A recorded hand edit marks its key (NEW `mark-hand-moves`, `[:recording :session :hand]`) and tags its step (`:history/recording`). The pass's write (`:history/recording-write`, NEW `state.history/recording-step`) takes the session's tagged steps off the stack and pushes one step from the oldest; an open press is not sealed, its baseline moving after the write. `touch-step` opens touches on new hand marks: Undo, Redo and keyframes switched on record nothing, a typed value is its own one-tick touch, an aborted press (`:aborted-gesture`) drops its run. The clock passes the render state as `:live`. The walk touches a clip envelope and a folder effect; invariant 16 covers envelopes and one-point runs; invariant 1 is strict again. |
| 02 #2 | `92d90816` | TestFX: a modulatable slider's drag is one "Adjust Amount" step on the grid, a keyframe and an inactive modulator. |
| 03 #6, #8 | `9a80960a` | `domains.clj` and the plan's text say where the arm is. P5 gains step 5.0 (the overlay support moves to `timeline.recording-draw`, the open runs move onto the pass). |
| | `facee7ff` | The app's slider move is one step, "Record Automation". |
| deslop | `79fdf8fa` | `handle-set-option` inline; a docstring. |

**What Live does, and what's unverified:**
- Undo: one recording is one step. This was decided by the owner as Live does it, and built that way.
- Escape during a drag: the manual doesn't describe it (*unverified*). Built: an aborted press leaves no edit, so its run is dropped.

**Red runs, each before its fix:**
- `recording-handlers-test/record-toggles-flip-the-current-setting-test`: 3 failures.
- `timeline-record-test/overlay-draws-a-touch-as-it-records-test`, with the view at `a2844fde`: 1 failure, 1 error.
- `param-recording-test/pass-writes-table-test`: 5 failures (the two new rows).
- `recording-handlers-test/hand-edits-fold-into-the-pass-step-test` and `a-pass-write-keeps-an-open-press-test`: 7 failures.
- `modulator-editor-test/a-modulatable-slider-drag-is-one-step-test`, with `modulator_param_control.clj` as it was before `ce37c0b4`: 3 errors.
- The touch tests `undo-and-keyframes-never-read-as-a-touch-test`, `a-typed-value-while-another-press-is-open-test` and `an-aborted-drag-writes-nothing-test` were written against the new hand-mark signature, so they had no red run on the old one. The reviewer's findings, which they pin, came from reading the code.

**Green at `79fdf8fa`:**
- Unit:
  - param-recording, recording, recording-handlers, timeline-handlers, history-handlers, history, history-walk, live-edits, show-clock, chain-params-handlers, automation, model, replay, layout, frame-service (goldens), effects, contact-sheet, docs and comments. All green.
  - Walk at default seeds: 23 passes, 9 with moves. With `RECORD_FUZZ_SEEDS=20`: 122 passes, 18 with moves.
- TestFX headless: timeline-record, timeline-automation, timeline-toolbar, modulator-editor and timeline-editor, 103 tests, 0 failures.
- kondo (src, test, scripts; and dev) clean. Reflection passed, at baseline.
- Scorecard rows (counting JVM, macOS arm64):
  - `:tick-recording` 475,980 B
  - `:tick-show-param-curves` 325,127 B
  - `:tick-show-plain` 219,683 B
  - All unchanged.
- `debug-output/p4fix-overlay.png`: the move in red over a covered span of the curve track.

**Deviations:**
- *(Changed in fix round 2.)* An open press's moves made before a pass's write went into the pass's step, whichever control it was.
- A track curve's run goes only into the curve that plays at each beat (the hold rule), and no longer into every curve item it overlaps. Where items overlap, the hidden one isn't written.
- `stale-transaction-ms` still seals a slider held perfectly still past its deadline, which ends its touch. Not changed.

**What's left:** the integrator's gate and `RECORD_FUZZ_SEEDS=200`. P5 step 5.0 is planned.

## Fix round 2 (`review-p4-04-undo.md`)

The branch was at `0b291c64`, with the report committed.

| Item | Commit | What |
|---|---|---|
| #1, #3, #4, #5 | `9eedb86a` | `recording-step` folds an open press only when it is the session's (its transaction tagged `{:recording {:session sid}}`). Any other press is handled in three steps:<br>1. It is sealed as its own step under its own label.<br>2. The Record step is pushed from the state just before the write, with nothing under it folded.<br>3. The press goes on from the state after the write, so Escape returns there.<br><br>A hand move's tag is now `{:session :moves #{[e k]}}`. `pop-undo` and `pop-redo` carry it, and an Undo of a tagged step sets `:undone {:moves :n}`. `recording-step` takes `now`, and `begin-transaction` clears `:aborted-gesture`. The walk's invariant 1 allows only the sealed step of another control's press. |
| #2 | `7d7819b8` | `touch-step` drops the runs and the open touches of the keys an Undo took back (`:undone`), so the pass writes nothing for them and the hand value stops playing (decided as Live: an undone move isn't recorded). C-4.6 is updated. |

**Red runs, each before its fix:**
- `history-test`: 4 failures and 1 error, from `recording-step-folds-only-the-sessions-press-test`, `undo-and-redo-keep-a-hand-moves-tag-test` and `a-new-press-forgets-the-aborted-one-test`.
- `recording-handlers-test/a-pass-write-seals-another-press-as-its-own-step-test`, with src at `0b291c64`: 2 failures. The test covers two cases. In the first, a clip drag is held across the write: the Record step comes alone, Escape puts the clip where the drag started and keeps the take, and the release is a "Move Clip" step after Record. In the second, a press that moved the document before the write: that half is its own step, under Record.
- `param-recording-test/an-undone-move-is-dropped-from-the-pass-test`: 1 failure. Its second case (an Undo while the touch is held stops the hand value) was added with the fix.

**Green at `7d7819b8`:**
- Unit: history, history-handlers, history-walk, recording-handlers, recording-walk (default seeds: 23 passes, 9 with moves; `RECORD_FUZZ_SEEDS=20`: 122, 18), param-recording, recording, timeline-handlers, show-clock, docs and comments. 0 failures.
- TestFX headless: `timeline-record-test`, 22 tests, 0 failures.
- kondo on src, test and scripts: clean. Reflection passed.

**Deviation:** the first run of the walk after #1 failed invariant 1 at `RECORD_FUZZ_SEED=7`. The shrunk steps were Record, a BLACKOUT, a pause, then a press held while the pass ended. The pause stops the session, so the press's move overrides instead of being recorded, and the press is foreign. Its sealed step is what #1 asks for, so the invariant now allows exactly that one step.

## Gate: RECORD_FUZZ seed 61

The integrator's 200-seed sweep failed at seed 61: the ledger reported a press item at 0.005 that no press played, with the press it played at 4.0. Shrunk to 95 steps on the P4 tree, with no touch step among them. The same steps fail on origin/master's code (run in a `git archive origin/master` copy), so the bug predates P4. The seed only reached it because P4's touch steps change what each seed draws.

**Cause.** The walk, not the app. The walk stamps its presses at the tick's time while giving the wall clock ±1 ms of jitter. A press made when the playhead is less than 1 ms of beats before a loop's end lands on either side of the wrap: the closing pass's end (4.0) or the next pass's start (0.005). Both are the same instant within the clock's precision, so the recording is right. The ledger expected only the first.

**Fix** (`45961c89`, test only). The ledger gives such a press its beat at the loop's start too, and takes either.

**Verification.** Red first: `RECORD_FUZZ_SEED=61` failed once. Green after:
- `RECORD_FUZZ_SEEDS=60`: 483 passes, 73 with moves, 103 presses checked against the ledger.
- The default seeds.
- recording, recording-spans, recording-count-in, recording-property, recording-handlers, param-recording, the record controls' desc test and comments: 134 tests.
- kondo clean.
