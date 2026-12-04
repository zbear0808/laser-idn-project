# Lane D · render and time: the 2026-12-03 review's items 1.16, 1.19, 1.20, 1.23 and 0.8

**Status:** Done (2026-12-03)   **Last verified against:** `99958c56`
**Depends on:** none   **Supersedes:** none   **Related findings:** 03 #2, #3, #4, #5, #7, #16, #18; 03 QW2, QW3, QW4, QW6, QW8 (its safety seed), MR2 step 1

Lane D of the review's six lanes (`00-overview.md` § 4), on branch `improvement-review/d-render` from `47434a57` (master `426648c2` and the review's docs). Each item is a tier-1 brief (`.agents/rules/planning-guide.md`). Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. Contact sheets go to `debug-output/lane-d/<item>-<what>-<commit>.png` (gitignored), from the scratch script `lane-d/sheets.clj`; the "before" ones are at `47434a57`.

## Start here

- Items, in order: 1.16 (a malformed cue can't stop the show clock), 1.19 (identity calibration is the identity), 1.20 (the MIDI CC modulator's channel), 1.23 (spatial keyframes keep choice parameters), 0.8 (the safety zone's random checks take a seed).
- The `:calibration` scorecard metric (1.19's first step) landed first (`2e1fe4b8`), so its baseline is counted on `47434a57`'s source. All five items are built, each with its As built below.
- The integrator's review of the lane is fixed on `improvement-review/d-fixes`, from `improvement-review/integration` at `99958c56` (Review fixes, at the end).
- Next is the integrator's: the sweeps owed, then the merge (For the integrator, and Review fixes).

## 1.16 · A malformed cue can't stop the show clock (03 #4, #16; QW2)

- **Repro at HEAD** (scratch `repro.clj`): a show playing with `:timeline/tempo-bpm "fast"` beside a good one: `show-time/step` throws ClassCastException at `animation/cue_timing.clj:170` (`(/ bpm 60000.0)`; the tempo from `timeline/playback.clj:22-26`). A loop `{:enabled? true :start nil :duration 4.0}`: NullPointerException at `cue_timing.clj:184`. Both from the first tick: `advance` steps every run in one `update-vals` (`animation/show_time.clj:198-212`), so `tick!` publishes nothing (`services/show_clock.clj:296`, caught at `:351-355` as `[:show-clock]`) and after 250 ms every engine sends empty frames, "Show clock stalled" (`backend/multi_engine.clj:277-281`). The contact sheet can't even be drawn. A NaN parameter darkens its points with no report (`animation/effects.clj:334-336` reports only a throw).
- **Changes:**
  - **NEW** `cue-timing/finite`: a number as a double when it is finite, else nil. The one coercion: `playback/cue-bpm` takes a locked tempo only when it is a positive finite number, else the global BPM; `update-cue-timing` loops only when the loop's start and duration are finite (a positive duration, as now), else the loop counts as off.
  - `advance` steps each run in its own try (**NEW** private `advance-run`). A run that throws stays where it is, its clock at now-ms, and its key goes in the runtime's **NEW** `:failed {key message}`, absent when none (show clock thread only; never app state, saved or undone). `pending-reports` sends `{:event/type :show-clock/run-failed :cell k :message m}` (**NEW** event) for each failing key, at most every 250 ms (`due-reports`), and once with `:message nil` when it no longer fails (it advances again, or its run went). `step` stays pure; `tick!` dispatches the reports as now (`show_clock.clj:329`).
  - The handler (`events/handlers/timing.clj`, routed by the `show-clock` domain, `events/handlers.clj:64`) returns the **NEW** effect `:output/error {:key [:run k] :message m}` (`events/core.clj`, lane A's file): `output-errors/report!`, rate-limited as every output error is, or with `:message nil` `ok!`.
  - `make-effect-transducer` reports a NaN parameter (a NaN, or one in a modulator's numbers or a keyframe's) under **NEW** `[:effect-params id]`, as a thrown one is under `[:effect id]`, and clears it once there is none. The effect still runs: its points still go dark at the sanitizer, so no light changes. Not `[:effect id]`: the chain's `ok!` clears that every frame, and `report-skips!` would call the effect skipped.
- **Rule to keep:** a good cue moves and draws exactly as before; a bad one never stops another; `step` reads no clock and writes nothing; reports are deduplicated as now.
- **Tests:** `laser-show.animation.show-time-test/a-malformed-cue-stops-only-itself-test` (the two repros, and a run that throws: the good run advances, the bad key is reported, then recovers); `laser-show.timeline.playback-test/cue-bpm-ignores-a-tempo-that-isnt-a-number-test`; `laser-show.animation.cue-timing-test/a-loop-that-isnt-numbers-is-off-test`; `laser-show.events.timing-handlers-test/run-failed-reports-the-output-error-test`; `laser-show.animation.effects-test/a-nan-parameter-is-reported-once-per-effect-test`; a NEW step in `laser-show.timeline.transport-walk-test`'s generator: a fifth show, a foreign file's, gets a string tempo or a nil loop start and plays; after every tick every other playing run has moved on.
- **Contact sheets:** `1.16-good-show`, `1.16-grid-cue` (should be identical), `1.16-string-tempo` (before: can't be drawn).

### As built

- **Commits:** `8e7985b4` the coercion (`cue-timing/finite`, `playback/cue-bpm`, `update-cue-timing`); `371ab115` the per-run catch, `:failed`, `:show-clock/run-failed` and its handler, the `:output/error` effect; `7ae66bc1` the NaN report (`[:effect-params id]`); `64577538` the walk's malform step and its check.
- **Tests:** the six named ones failed first (26 failures, 8 errors; the walk's three default seeds each shrank to `[malform, tick]`, a ClassCastException or an NPE). After: show-time, cue-timing, playback, timing-handlers, effects, transport-walk (default seeds), effects-coverage, registry-property (default seeds), show-clock, multi-engine, legacy-shows, contact-sheet and frame-service tests: 290 tests, 2,597 assertions, 0 failures. A planted catch around all the runs at once fails the walk ("the run at [1 0] stopped moving").
- **Scorecard** (escape analysis off): chain-1fx 320,386, chain-4fx 1,972,714 and calibration 1,403,410 before and after (the NaN scan allocates nothing); tick 10,362,198 → 10,362,374 (+176 B: the per-run catch's volatile and closure). kondo clean; the reflection check passes at its baseline.
- **Sheets:** `1.16-good-show-*` and `1.16-grid-cue-*` are byte-identical at `47434a57` and `64577538`. `1.16-string-tempo`: at `47434a57` it can't be drawn (ClassCastException in `cue-ticks`); at `64577538` the show draws, a static circle, which proves that it draws but not its tempo. Review fix 8's turning sheets show the tempo.
- **Left out:** the global BPM `[:timing :bpm]` is saved in the show (`state/persistent.clj:73`) and `step` reads it with `double` (`animation/show_time.clj`, `step`), so text there would still stop the clock: not a cue's number, and a load-time check is 02's.

## 1.19 · Identity calibration is the identity (03 #2, #3; QW3, MR2 step 1)

- **Repro at HEAD** (scratch `repro.clj`): `curve-value` floors `v · 255` and returns that LUT entry (`animation/effects/calibration.clj:18-24`), and every new projector starts with identity curves (`events/handlers/projector.clj:44-59`). Identity curves give 0.5 → 0.498039, 0.7 → 0.698039, 0.999 → 0.996078, 0.0039 → 0.0, 0.003 → 0.0; a 1,001-step ramp comes out with 256 levels. In the sheet, a cue at Intensity 0.003 is lit at render and black after calibration.
- **Changes:**
  - First, a `:calibration` metric in `test/laser_show/perf/scorecard_test.clj` and `scorecard.edn`: `DEFAULT_PROJECTOR_EFFECTS` on 1,000 points through `effects/apply-effect-chain`, as an engine runs it (`backend/multi_engine.clj:104-120`); baseline from the counting JVM on `47434a57`'s source (03 counted 1,403,522). One block per file, beside chain-4fx's lines, away from lane B's `:projector-frame*` lines.
  - `curve-value` interpolates between the LUT entries around `v · 255` (v clamped to [0, 1], NaN kept). The point is built with the new channels directly: they are in [0, 1] already.
  - **NEW** `curves/identity-curve?`: no points, or just (0, 0) and (1, 1). When all three curves are, `rgb-curves-xf` returns `identity` (a transducer that adds no step) and builds no LUT. Lower the baseline in that commit, with the count before and after.
- **Rule to keep:** identity curves return their input; other curves move by less than one LUT step (at most 1/255 where the curve's slope is at most 1); a blanked point stays as it is; NaN stays NaN; outputs stay in [0, 1]; the safety stage is untouched.
- **Tests:** `laser-show.animation.effects.calibration-test/identity-curves-change-nothing-test` (0 to 1 in steps of 1e-4, within 1e-12), `…/a-ramp-keeps-its-levels-test` (1,001 in, 1,001 out), `…/raised-curve-keeps-dark-points-dark-test`; `laser-show.perf.scorecard-test/allocation-scorecard-test`.
- **Contact sheets:** `1.19-white` and `1.19-dim`, stages render, calibrated and sent, every laser on the default chain.

### As built

- **Commits:** `2e1fe4b8` the `:calibration` metric, baseline 1,403,410 bytes per call on `47434a57`'s source (03 counted 1,403,522); `786912df` the fix, with the baseline lowered to 1,105,746 (−21 %: what is left is the identity Corner Pin, MR2's). The commit message says what users will see.
- **Tests:** the three named ones failed first (7 failures: 0.5984 for 0.6, 256 levels of 1,001). After: calibration, effects-coverage, registry-property (default seeds), effects, multi-engine, effect-presets, legacy-shows and contact-sheet tests: 110 tests, 1,416 assertions, 0 failures; the scorecard green.
- **Counts** (escape analysis off, scratch `curve_alloc.clj`, RGB Curves alone on 1,000 points): identity 306,970 → 9,306 bytes per call; a raised red curve 306,970 before and after (the point is made directly, each channel boxed once).
- **Sheets:** `1.19-white-*` byte-identical at `47434a57` and `786912df`; `1.19-dim-*` (Intensity 0.003) differ in bytes but not to the eye: 0.003 is under one 8-bit step of the PNG. The numbers: Laser 1's calibrated frame peaks at 0.0 before (black) and 0.003 after, its render at 0.003 both times.
- **Safety:** nothing on the safety list changes. The safety zone still runs after the calibration; a lit point's brightness moves by less than one LUT step, and no point is added or moved.

## 1.20 · The MIDI CC modulator follows the channel its editor shows (03 #5; QW4)

- **Repro at HEAD** (scratch `repro.clj`): the editor offers Channel 1–16 (`animation/modulators.clj:123-128`); the input store keys a CC by midi-clj's 0–15 channel (`input/midi.clj:94`, `events/handlers/input_mapper.clj:45`); `eval-midi` looks up the editor's number, with a fallback between 1 and 0 (`animation/modulator_evaluators.clj:216-232`). Channel 2 follows MIDI channel 3; Channel 16 never moves; Channel 1 follows channel 2 when both send. `test/laser_show/animation/modulation_test.clj:1007-1011` pins the fallback.
- **Change:** `eval-midi` reads `[:midi (dec channel) cc]`, clamped at 0, with no fallback. `input/` is lane C's: read only.

  | Editor's channel | MIDI sends (store key → value) | Today | After |
  |---|---|---|---|
  | 1 | ch 1 ([:midi 0 7] 0.8) | 0.8 | 0.8 |
  | 2 | ch 2 0.8, ch 3 ([:midi 2 7]) 0.3 | 0.3 | 0.8 |
  | 16 | ch 16 ([:midi 15 7] 0.8) | 0.0 | 0.8 |
  | 1 | ch 1 0.8, ch 2 0.3 | 0.3 | 0.8 |
  | 0 (hand-made) | ch 1 0.8 | 0.8 | 0.8 |
- **Rule to keep:** files made before still work: the editor only ever wrote 1–16, and a hand-made `:channel 0` still reads MIDI channel 1. A show set to Channel 2 that worked only because its controller sends on channel 3 stops following (the commit says so).
- **Tests:** `laser-show.animation.modulation-test/midi-channel-is-the-editors-channel-test` (the five rows); the fallback assertions rewritten; two fixtures that keyed Channel 1's CC at `[:midi 1 7]` (`modulation_test.clj:1231`, `effects_test.clj:636`) move to `[:midi 0 7]`.
- **Contact sheet:** `1.20-channel-2`: Intensity on Channel 2's CC 7, MIDI channel 2 at full and channel 3 at 0.2 (before: dim).

### As built

- **Commit:** `4139e14f`, its message saying who stops following (a show on Channel 2 whose controller sends on channel 3).
- **Tests:** `midi-channel-is-the-editors-channel-test` and the rewritten fallback assertions failed first (6 failures: 0.3, 0.0, 0.3 where 0.8). After: modulation, effects, intensity, modulator-handlers, registry-property and effects-coverage tests: 130 tests, 1,432 assertions, 0 failures. The two moved fixtures passed before and after (the fallback had made Channel 1 read the store's 0).
- **Scorecard** (escape analysis off): one key lookup fewer per evaluation, chain-1fx 320,386 → 320,314, chain-4fx 1,972,714 → 1,972,354, tick 10,362,374 → 10,360,934; within the baselines, no claim.
- **Sheets:** `1.20-channel-2-47434a57.png` draws the circle at 0.2 (MIDI channel 3), `1.20-channel-2-4139e14f.png` at full (channel 2); Laser 1's sent frame peaks at 0.2, then 1.0.

## 1.23 · Spatial keyframes keep an effect's choice parameters (03 #7; QW6)

- **Repro at HEAD** (scratch `repro.clj`): `create-spatial-keyframe-params` wraps every key of the keyframes in a `:unified-keyframe-param` config (`animation/effects.clj:212-232`), so Trace Fade's `:time-unit`, `:wave-shape` and `:direction` (`animation/effects/intensity.clj:109-111`) get maps: under identical point-index keyframes its frames differ from the same effect without them (seconds run as beats, Reverse as Forward). A non-number value throws in `double-array` (`animation/modulator_evaluators.clj:615-617`) and the whole effect is skipped: the probe's frame passed at full brightness.
- **Change:** wrap only the keys whose values are numbers in every keyframe; the other keys pass through, taken from the first keyframe (by position: the editor keeps them sorted, `events/handlers/keyframe.clj:78-79`).
- **Rule to keep:** numeric keys animate per point as now; keyframes of time drivers are untouched (they already keep the before keyframe's non-numbers, `animation/interpolation.clj:37-50`).
- **Tests:** `laser-show.animation.effects-test/spatial-keyframes-keep-choice-params-test` (Trace Fade, Seconds and Reverse, under identical keyframes, gives the frames it gives without them); `…/spatial-keyframe-with-a-non-number-skips-only-that-key-test`.
- **Contact sheets:** `1.23-trace-keyframed` against `1.23-trace-plain` (before: they differ).

### As built

- **Commit:** `e5799896` (`create-spatial-keyframe-params`, and `make-effect-transducer`'s docstring).
- **Tests:** both named ones failed first (3 failures: the keyed frames apart from the plain ones; the non-number skipped the effect and reported `[:effect :tf]`). After: effects, modulation, keyframes, registry-property, effects-coverage, keyframe-handlers and intensity tests: 145 tests, 1,622 assertions, 0 failures.
- **Sheets:** `1.23-trace-keyframed-47434a57.png` sweeps the comet forward twice in 4 beats (Seconds read as beats), where `1.23-trace-plain-47434a57.png` sweeps it once in reverse; at `e5799896` the keyframed sheet is byte-identical to the plain one, which hasn't changed.

## 0.8 · The safety zone's random checks take a seed (03 #18; QW8, part)

- **Now** (`test/laser_show/animation/safety_test.clj:153-158`): `check-zones!` runs 2,000 cases from the one seed 20261119; no `SAFETY_FUZZ_SEED`, and a failure prints its case unshrunk.
- **Change:** the seeds come from `laser-show.test-support.walk/seeds` ("SAFETY_FUZZ", default `[20261119]`); each seed runs the same 2,000 cases; every assertion runs as it is. A case's first failure is shrunk with `walk/shrink` (over its frame's points and its zone's blocked areas, replayed with the reports caught) and printed with its seed and case number.
- **Rule to keep:** the default seed, the count and every assertion exactly as they are (changing one needs the owner's yes). The commit carries `Safety-reviewed: a seed override and the shrinker; the default seed, count and assertions are unchanged`.
- **Tests:** `laser-show.animation.safety-test`, and a run with a planted failure to see the shrink (not committed).

### As built

- **Commit:** `8806a59c`, with the `Safety-reviewed:` trailer; the workflow's trailer script, run locally over `47434a57..8806a59c`, warns of nothing.
- **Tests:** `laser-show.animation.safety-test` before and after: 17 tests, 426,124 assertions, 0 failures, the same count to the assertion. `SAFETY_FUZZ_SEED=7` (409,755 assertions) and `SAFETY_FUZZ_SEEDS=2` (794,826) green. A planted check ("nothing right of 0.5", removed again) printed `case 2 of 2000`, shrunk to 0 blocked areas and 1 point, and its other 742 failures reported as ever.

## For the integrator

- **Suites:** none run here: the full unit and UI suites on the merged tree. Run here, in one JVM: the 23 namespaces of the items and their neighbours (show-time, cue-timing, playback, timing-handlers, effects, transport-walk, calibration, modulation, safety, effects-coverage, registry-property, keyframes, intensity, modulator-handlers, keyframe-handlers, show-clock, multi-engine, legacy-shows, contact-sheet, frame-service, effect-presets, events core, docs): 488 tests, 430,090 assertions, 0 failures. kondo on `src test`: 0 errors, 0 warnings. The reflection check passes at its baseline. The scorecard is green: chain-1fx 320,314, chain-4fx 1,972,354, calibration 1,105,746, encode 488,930, tick 10,360,933.
- **Sweeps owed** (only the default seeds ran here), each long, in the background: `TRANSPORT_FUZZ_SEEDS=200 … -n laser-show.timeline.transport-walk-test` (its generator changed, so every seed walks differently after its first malform step); `EFFECT_FUZZ_SEEDS=200 … -n laser-show.animation.registry-property-test` (curves and spatial keyframes changed); `SAFETY_FUZZ_SEEDS=200 … -n laser-show.animation.safety-test` (new; about 426,000 assertions a seed).
- **Where lanes meet:**
  - `src/laser_show/events/core.clj` (lane A): `effect-output-error` after `effect-output-stop`, one line in `effects`' docstring, the `:output/error` entry after `:output/write-status`, and the `backend.output-errors` require. A's routing contract should find `:show-clock/run-failed` routed (the `show-clock` domain, `timing/handle`'s case) and `:output/error` registered.
  - `test/laser_show/perf/scorecard_test.clj` and `scorecard.edn` (lane B): `:calibration` sits beside chain-4fx (a docstring bullet, its `count-metrics` entry, an `is` after "every effect is registered", the requires of `effects.calibration` and `events.handlers.projector`). Keep both lanes' metrics; `report`'s `%-10s` is a column short for `calibration`, and for B's longer names.
  - `test/laser_show/timeline/transport_walk_test.clj` (lane A's effect-key check in `run`): mine is in `random-step`, `step!`'s `:malform` case, the world's fifth show (`d-foreign-show`) and `tick`'s problems (`d-stalled-problems`).
  - `src/laser_show/animation/show_time.clj`: lane C reads `pulse-view` only. `backend/output_errors.clj`'s docstring lists the two new keys.
- **For the release notes:** every projector up to 1/255 brighter, its dimmest steps lit (1.19); a MIDI CC modulator on Channel n that followed MIDI channel n + 1 now follows n (1.20); effects under spatial keyframes keep their choices, so a keyframed Trace Fade can look different (1.23).
- **Left for later:** the identity Corner Pin (MR2's other half; `:calibration` would fall to about the frame copy, *unverified*); a global BPM that is text (02's load checks, 1.16's As built); H1's slow fade to black on a 16-bit DAC (03 § 5) confirms 1.19 on a laser.

## Review fixes

The integrator's read-only review of the lane, fixed on `improvement-review/d-fixes` from `improvement-review/integration` at `99958c56`, numbered as the review numbers them. Each was re-checked there first.

1. **A follower could still stop the clock (Med):** `4946ce8e`, `f18271c7`.
   - At `99958c56`, a show following timecode with `:timeline/tc-start "01:00:00:00"` or a text `:timeline/length`, or one following the CDJ with a text `:show/anchor-ms`, threw in `chase-beat`, `inside?` or `djlink-beat` (`timeline/playback.clj:112`, `:135`, `:169`), called from `chase` (`animation/show_time.clj`, `step`'s fifth stage). `step` threw: every laser dark after 250 ms, and no `vibe-step`, so lane C's watchdog stopped too.
   - **NEW** `chase-each` gives `apply-chase` and `apply-djlink-chase` one follower at a time. One that throws goes dark, and its key joins the step's `:failed`, reported as a failing run is (`:show-clock/run-failed`, then `:message nil` once it chases again). A catch, not a coercion of the three values: it also covers a clip's start or length as text (`model/effective-length`), and the log names the show.
   - `laser-show.animation.show-time-test/a-malformed-follower-stops-only-itself-test` failed first (the step threw) and passes: text start, length and anchor; mended, it chases; chased, then broken, dark the next tick (a planted catch that kept the old entry fails it); a failing run beside it, both reported in key order.
   - The walk's malform step (`:what`) also breaks the timecode show's start and the CDJ show's anchor, and checks no follower is chased while they are text (`d-dark-problems`). Without the fix the three default seeds fail, each shrunk to three steps (timecode running, the start made text, a tick; or the anchor made text, the deck playing, a tick).
   - Scorecard tick 10,361,173 → 10,361,247 (+74 B).
2. **Reports that never cleared (Low):** `b28d8008`. `show-clock/start!` forgets every `[:run …]` key before it resets show time (`forget!`, no recovery line): `laser-show.services.show-clock-test/a-start-forgets-the-runs-that-failed-test`, failing first. `[:effect id]` and `[:effect-params id]` stay as they are: forgetting a key when its effect leaves a chain needs every chain's instances on every thread, the engines' projector chains among them, which isn't cheap or contained. `output-errors`' docstring now says that the keys of an effect or a cue whose code stops running (switched off, deleted, its cue stopped; `[:item-effects id]` and `[:render cell]` too) stay failing until the app restarts, with `failing?` true and no "recovered" line.
3. **Noted, not fixed:** nothing on screen says a show is frozen or dark, or that a projector's own Corner Pin has a NaN: the projector still says streaming (`backend/output_runtime.clj:259-286` reads only its own keys), and only the log says why. Showing it is a design step for later, with two options: `report-skips!` (`backend/multi_engine.clj:86-103`) names a projector's own `[:effect-params id]` as a warning beside its skipped effects; or a run failure raises lane A's status-bar notice once.
4. **1.23's edge cases (Low):** `dea2056c`.
   - Spatial keyframes are read in position order, as both evaluators read them (`animation/modulator_evaluators.clj:409`, `:576`).
   - A key that isn't a number in every keyframe takes its first number, so text in the first keyframe costs that key its animation alone; with no number at all (a choice, a flag) it takes its first value, from whichever keyframe has one.
   - A number a keyframe lacks holds the first one, as 1.23 made it, not running towards 0.0 as before 1.23. Holding is right: time keyframes hold a value a keyframe lacks too (`animation/interpolation.clj:37-50`), and 0.0 is a value nobody set. Pinned.
   - `make-effect-transducer` builds an effect's params inside its transducer's catch, so a keyframe position that isn't a number skips that effect alone, reported, and the chain's other effects still run. The time driver's escaped `apply-effect-chain` before; the new sort would have made the spatial one escape too.
   - `laser-show.animation.effects-test/spatial-keyframe-with-a-non-number-skips-only-that-key-test` covers each (4 failures and an error first; green after). The scorecard's chains count the same.
   - Sheets: `1.23-trace-keyframed-*` and `-plain-*` are byte-identical at `b28d8008` and `dea2056c`; `1.23-trace-unsorted-b28d8008.png` differs from the plain one, and `1.23-trace-unsorted-dea2056c.png` is byte-identical to it.
5. **History and section-header comments (Low):** `ec455449`. What the old code did is gone from `curve-value`'s docstring and two tests' comments; the section headers above calibration's identity tests and effects' spatial keyframe tests are deleted. Every review id of the lane's new tests now sits in a docstring or a testing string.
6. **The scorecard's header (Low):** `96159427`. It says `:calibration` and the three `:projector-frame*` were counted on macOS arm64 only, 2026-12-03, and that CI's first Linux run confirms them.
7. **Noted, for performance-recording (branch `performance-recording/plan`); the integrator passes them on:**
   - R1's `{:length nil}` "in `advance`" (`02-record.md:198`) now belongs in `advance-run`, inside the per-run try.
   - R1's "doesn't loop" test must use 1.16's rule that a loop with a nil start is off (`animation/cue_timing.clj:190-192`).
   - P1's per-show replay inside `step` wants the same per-key isolation as `advance-run` and `chase-each`.
   - T1's `playback.clj:41-60` is now `:45-64`.
8. **The string-tempo sheet proved less than claimed (Low):** reworded in 1.16's As built, and drawn again with moving content: a triangle turning on a 2-second sine, at a global BPM of 90, its columns the show's beats. `1.16-string-tempo-turning-*` is byte-identical to `1.16-no-tempo-turning-*` (the same show with no tempo) at `b28d8008` and at `dea2056c`, and differs from `1.16-locked-100-turning-*`: the text tempo plays at the global BPM. At `47434a57` such a show couldn't be drawn at all (1.16's As built).

**Checked** on `96159427`, in one JVM: the 23 namespaces of the lane's As built, the show clock's with its new test: 494 tests, 430,145 assertions, 0 failures. kondo on `src test`: 0 errors, 0 warnings. The reflection check passes at its baseline. The scorecard is green (chain-1fx 320,314, chain-4fx 1,972,354, calibration 1,105,746, tick 10,361,246, the three projector-frame metrics at their baselines). The trailer script over `99958c56..96159427` warns of nothing.

**The integrator owes:** `TRANSPORT_FUZZ_SEEDS=200` (the malform step changed shape again, so every seed walks differently after its first one), `EFFECT_FUZZ_SEEDS=200` (spatial keyframes and the per-effect catch) and `SAFETY_FUZZ_SEEDS=200` (unchanged since `8806a59c`).
