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

- **Automation Arm is in the track list's corner, beside Re-Enable Automation, not beside ●.** Beside ● it took 30 px of the top bar (toggle 28, spacing 2; Capture is 25, ● 27): at 1280 px the zoom slider fell from 54 to 24 px, 8 above its 16 px minimum on macOS fonts. P2's 25 px Re-Enable button already tucked the zoom unit on Linux's fonts at 1280 (`138739a1`), so this would too. The corner holds Ableton's Control Bar pair, Automation Arm and Re-Enable Automation, side by side, and the bar is as wide as before (zoom slider 54 px again). **A question for the owner.**
- **The modulatable parameters' static slider is now a `gesture/slider`** (`modulator_param_control.clj`, outside §10's row). §1.9 assumed every parameter slider's drag is one press; that one sent each value as its own edit and undo step with no press, so a drag recorded as one-tick points. Now a drag is one undo step ("Adjust Amount") and one touch. `modulator-editor-test`'s two "the slider still sets it" checks press the slider first: a value set with no press is the model's echo.
- **Runs carry `:from`** (the value before the touch): a parameter with no automation needs it to start its new envelope or curve (§7.15 row 2). A run is `{:from :points :open?}`, not a bare point list.
- **A run on a clip is cut to the clip's window with its value interpolated at the edge** (§7.15 row 4), so the run's value at the clip's end is written, not only its samples inside.
- **A touch held into a new pass starts that pass's run at the pass's start** (a loop's wrap, a punch-in), so the run covers the pass from its first beat.
- **Stop ends a touch** at once (the session stopping counts as the arm off): after Stop a hand edit overrides, as Ableton's does when not recording.
- **Not in the plan's files:** `header.clj` (the toggle), `modulator_param_control.clj`, `subs.clj`, `test-support/contact_sheet.clj`. `persistent-test` gained no row: no recording setting is checked there; `recording-handlers-test/automation-arm-option-test` checks the arm is in no project file and survives New and Open.
- `chain-params-handlers-test/a-recorded-effect-is-not-overridden-test` is in `timeline-handlers-test`, beside P2.5's override tests and their fixture.

## What's left

- **For the integrator:** the full gate; `RECORD_FUZZ_SEEDS=200`; CI's Linux and Windows jobs (the toolbar test on Linux's fonts).
- **A pass written while a slider is still held seals that press** (`wrap-history`: any other undoable edit interrupts the open transaction), so in the app a touch held across a loop's wrap ends about 250 ms after the wrap, when pass 1's write lands, and the slider's later moves do nothing. The pure path (`loop-passes-write-their-touches-test`) holds the touch across the wrap. Fixing it means a pass write that doesn't interrupt a press, a history change: not built, a question for the owner.
- **Next is P5**, the envelope commands.
- Nothing needs hardware.
