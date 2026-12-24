# Improvement review 2026-12-22 · Wave 3 · calibration: as built

**Branch:** `improvement-review/w3-calibration`   **Items:** 2.7 (D11: 04 #10; D12: 04 #12)

## Contract, written before the change

What goes in is a tick's snapshot; what comes out is what `projector-frame` gives and `sanitize-frame` hands the driver.

### D11: the test pattern stays at or under `max-brightness` (0.5) after calibration

The calibrated grid's channels are each lowered to 0.5 where a finite value is above it. This runs after the calibration chain and before the zone's outline joins, so before the fill and the safety zone.

| The calibrated grid's point | Sent |
|---|---|
| `[0.2 0.3 0.999 0.6 0.4]` | `[0.2 0.3 0.5 0.5 0.4]`: each channel on its own, x and y untouched |
| `[0.2 0.3 0.5 0.5 0.5]` | the same bits |
| `[0.2 0.3 0.0 0.0 0.0]` | the same bits: dark stays dark |
| a colour of `##Inf` or `##NaN` (an add-on's effect) | left as it is, and the sanitizer drops the point. Lowering `##Inf` to 0.5 would light a point that is dark today |
| no channel above 0.5 | the very same frame |

- The zone's outline keeps its own rule: the brightness `engine-inputs` clamped, which no calibration touches.
- A show isn't held to 0.5: its frames keep every bit.

### D12: a calibration chain that throws as a whole sends that laser dark

| Case | Before | After |
|---|---|---|
| A show, the chain throws | the uncalibrated picture inside its zone, `[:projector-effects id]` | `[]`, `[:projector-effects id]` |
| The test pattern, the chain throws | the uncalibrated grid and the outline | `[]`, the outline too, as an unknown effect does |
| One effect throws, or can't be built | that effect skipped, the others run, a warning | the same |
| The chain works, and gives no point | the pattern's outline alone; a show, nothing | the same |
| The chain works again on a later frame | drawn, the error cleared | the same |

The status is an error and its sentence says the laser stays dark. A show's frames don't change by a bit unless their chain throws.

## Commits

| Commit | What |
|---|---|
| `f70ebf40` | The contract above, and the pins of what stays: green on the old code |
| `12e21af3` | The model with a chain that throws and a ceiling: two promises red on the old code, replayed against it |
| `194aa4fa` | D11: `test-pattern/hold-to-ceiling`, and 12 cases of `test_pattern_pin.edn` |
| `1fa47783` | D12: `run-chain`'s failure is `[]`, the pattern's outline too, with a sentence |
| `4d8b7054` | The model follows the code: both promises hold; docs and README |
| `913b83b9` | Deslop, and the ceiling test over Identify and buffered repeats |
| the next one | The model's sync commit moved to `913b83b9` |

## For the reviewers: a safety golden changed

`test/laser_show/animation/test_pattern_pin.edn` says its golden needs the owner's yes. I took the yes to D11 to cover it, since D11 can't be built without it. The integrator should confirm that.

- 12 of 1,090 cases changed: `:curves-and-pin` at brightness 0.5, the values clamped to 0.5, and the double just under 0.5, each in two zones.
- Checked by script against the old file: with the hold taken out, every case is as recorded. The 12 are exactly the cases that had a channel above 0.5. Each new frame is the old one with those channels at 0.5, with the same points in the same places.

## Tests

- **D11, red first:** `a-calibrated-pattern-is-never-above-the-ceiling-test` and `a-lifted-pattern-is-held-to-half-power-test`, 73 failures. The first runs random chains (curves, colour, moves, Decimate, groups, a skipped effect, an add-on's raw colours with `##Inf`, `##NaN` and 1e9) in three zones. It compares each sent frame with the one the chain drew: no channel above 0.5, no point added, lost, moved or lit from dark, and each channel the lower of its old value and 0.5.
- **D12, red first:** `a-calibration-chain-that-throws-darkens-the-laser-test` and `a-chain-that-throws-leaves-the-other-lasers-alone-test`, 19 failures. Two chains: one `flatten-chain` can't read, and a readable one (an add-on's effect that returns no Frame, then a Scale with "Clamp after this transform" off).
- **Pins, green before and after:** a pattern under the ceiling, and a show, sent with the bits their chain drew; a chain that gives no points leaves the outline. `sent-frames-golden-test` is unchanged.
- **Green at the end:** 109 tests in ten namespaces (test pattern, its pin and its ceiling, multi-engine, calibration-dark, not-a-frame-dark, sent-frames-golden, comments, or-defaults, docs). At D12 also output-runtime, offline-render and open-sweep. kondo on `src test` and the reflection check pass.
- **The full unit suite ran once by mistake,** on the D11 code before it was committed: I passed `-e` meaning "evaluate", and to the runner it means "exclude". It had 13 failures. The log kept no names, but the count matches the 12 golden cases and one docstring over the length limit, both fixed since. It isn't gate evidence.
- **Not run:** a 200-seed sweep (`CEILING_FUZZ_SEEDS=200`), timing, the UI suites.
- **No contact sheet:** no cue's frame changes, and `sent-frames-golden-test` holds them to that.

## The model

| | Before | After |
|---|---|---|
| `DarkWhenCalibrationFails` (P2c) | BREAKS in 4 steps, trace d1382e60 | holds |
| `PatternWithinCeiling` (P5) | BREAKS in 4 steps, trace 9c1c0281 | holds |
| The other eight | hold | hold |

1,217,792 states with one edit, 18,286,256 with two. `replay.clj` on the real code: under a failing chain, 2 lit points of a show and 523 of the pattern became 0; the lifted pattern's brightest channel went from 0.999 to 0.500.

## Cost

Bytes a call with escape analysis off, macOS arm64, JDK 25. No timing was done.

| | Before | After |
|---|---|---|
| `projector-frame` | 8,554 | 8,554 |
| `projector-frame-blocked` | 52,450 | 52,450 |
| `projector-frame-pin` | 52,066 | 52,066 |
| `projector-frame-limit` | 51,042 | 51,042 |
| The test pattern, nothing above the ceiling (a probe, not on the scorecard) | 71,354 | 71,354 |
| The test pattern, lifted past it | 71,354 | 87,002 (one copy of the grid) |

A show's frame does one more `identical?`. The test pattern's grid is read once more a frame.

## Considered and ruled out

- **Holding the finished frame instead of the grid.** It would also change the outline, whose rule stays, and nothing after the hold raises a colour: the fill repeats points, and the zone copies colours or writes dark.
- **Dimming the whole colour by one factor,** which would keep its hue. It lowers channels already under the ceiling, and D11's ★ is a clamp. A lifted pattern can therefore look less tinted than its curve makes it.
- **Lowering `##Inf` to 0.5.** It would light a point the sanitizer drops today. Only an add-on's effect can give one: the app's own clamp to 0..1.
- **A second clamp inside the chain's end** (`apply-effect-chain`). Shows and cues use it too.
- **Lighting the outline alone when the chain throws.** An unknown effect darkens it too, and the card says the laser stays dark.
- **Treating `nil` from the chain as the failure.** An add-on's effect can return nil without throwing, and the outline shows then, as before. So `run-chain` keeps its own marker.
- **Clearing `[:calibration id]` ("X skipped") on a failure.** The status reads it only while nothing is an error, and the next chain that works settles it.

## Known, and left as it is

- A readable chain that throws is only found by drawing. An idle laser with one reads OK until something is drawn. A chain that can't be read, or has an unknown effect, reads as an error at once (`config-errors`).
- A chain that throws on some frames only makes the laser dark on those frames, and logs each failure and recovery. The log did that before too.
- An .ild export of a laser whose chain throws is dark now, as it is for an unknown effect. The export reports nothing on the card.
- The ceiling is on a channel's value. A calibration that squeezes the pattern into a small spot still puts more light there, as before.
