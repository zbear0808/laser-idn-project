# Improvement review 2026-12-22 · Wave 4 · calibration: as built

**Branch:** `improvement-review/w4-calibration`   **Item:** D23 (`review-wave3-cal-fail.md` A and B)

## Contract, written before the change

What goes in is a tick's snapshot; what comes out is what `projector-frame` gives and the laser's status. "Lit" is inside its safety zone, as always.

### One calibration effect fails

| Case | Before | After |
|---|---|---|
| A Corner Pin whose `:tl-x` is text, alone or among effects that work | lit without it; a warning, "Corner Pin skipped" | `[]`; an error, "Its calibration failed at Corner Pin, so it stays dark" |
| The same while the laser shows the test pattern | the grid lit without it, and the outline | `[]`, the outline too |
| Two fail | lit without both | `[]`; the error names both, in order |
| A dimmer in the calibration (Intensity, a Color Filter) fails | lit at full brightness | `[]` |
| An add-on's effect throws, as it's made or at a point, or its factory gives neither nil nor a stage | lit without it | `[]` |
| An add-on's effect gives nil or `[]` for the frame, without throwing | no points: a show draws nothing, the pattern its outline | the same: it didn't fail |
| A failing effect that is off, or in a group that is off | lit, no error | the same bits, no error |
| It works again, is switched off or is deleted | drawn, the warning cleared | drawn, the error cleared, on the next frame |
| Another laser | drawn | the same bits |

### The saved calibration has the wrong shape

A laser's saved calibration is a map whose `:items` is a list of maps. A group that is on needs `:items` of the same kind.

| Saved under the laser's id | Before | After |
|---|---|---|
| `5`, `false`, `"x"`, `[an effect …]` | lit uncalibrated, status OK | `[]`, an error |
| `{:itmes [an effect …]}`, `{}`, `{:items nil}`, `{:items {}}`, `{:items ""}` | lit uncalibrated, status OK | `[]`, an error |
| `{:items [{:type :group :itmes [an effect …]}]}` | lit without the group, status OK | `[]`, an error |
| `{:items 5}`, a group with `:items 5`, an item that isn't a map | `[]`, an error | `[]`, an error |
| nothing, or `nil` | lit: it has no calibration | the same bits |
| `{:items []}` | lit: its calibration is empty | the same bits |
| a group that is off, whatever its `:items` | skipped | the same bits |

The error is "Its calibration failed, so it stays dark: what is saved isn't a list of effects".

### What stays

A calibration whose every effect works is sent bit for bit as before, for a show and for the test pattern. The order of the stages, the zone and the ceiling don't change. `test_pattern_pin.edn` and the other safety goldens don't change.

## Commits

| Commit | What |
|---|---|
| `71ef834d` | The contract above, and the pins of what stays: green on the old code |
| `0bd813a2` | The model with a failing effect and a wrong shape: two promises red on the old code, replayed against it |
| `d0b2f8d1` | The change, with its tests |
| `990da5d6` | The model follows the code: every promise holds; `docs/FORMAL_VERIFICATION.md` |
| `e97a795e`, `6e7719e6` | The two models' sync commits, moved to `d0b2f8d1` |

## How it works

- **A failure is what `effects/chain-run` calls not `:clean?`:** an effect that is on is unknown, couldn't be made, or threw. It doesn't depend on the error log, so it holds on an export's thread, which reports nothing.
- **An effect that throws once and then works when it is run again alone** has failed too: dark, "Its calibration failed, so it stays dark", with no effect named.
- **The names in the error** come from the `[:effect id]` reports. The log has each effect's own exception and stack.
- **`chain-of` throws on a wrong shape,** inside `run-chain`'s try. `config-errors` uses the same fn, so an idle laser reads "Its calibration can't be read: what is saved isn't a list of effects".
- **An unknown effect** takes the same path now. `test-pattern-frame` no longer looks for one itself.

## Tests

- **Red first:** `calibration-dark-test`, 164 failures over five tests. An effect that throws once a frame got its test after the code, so it has no red run.
- **Tests that expected the skip now expect dark.** D23 is that change; each moves only towards dark:
  - `multi-engine-test`: `a-failing-calibration-effect-darkens-the-laser-test`, `a-failing-calibration-effect-is-reported-test`, `a-failing-calibration-in-a-limit-is-dark-test` (all renamed), and the message in `a-failing-calibration-does-not-copy-the-error-map-test`;
  - `calibration-dark-test`: `a-failing-effect-without-a-name-is-named-by-its-id-test`;
  - `test-pattern-ceiling-test`: a random chain with a failing effect is expected dark, and at least 25 such chains must be tried. It tries 100 chains a seed, up from 60.
- `a-throw-while-reporting-goes-dark-test` throws from `ok!` now, since `report-skips!` is gone. What it expects is the same.
- **No golden changed:** `test_pattern_pin.edn`, `effects_bits.edn`, `effects_bits_frames.edn`, `sent-frames/golden.edn`.
- **Green at the end:** 154 tests in fourteen namespaces (calibration-dark, multi-engine, output-runtime, the ceiling, the pattern's pin, not-a-frame-dark, sent-frames-golden, effects-bits, open-sweep, offline-render, subs.projectors, docs, comments, or-defaults). Before the last docstring edits also output-lifecycle, chain-cache, frame-service, test-pattern and dark-contract. The ceiling test passes alone on seeds 1, 2, 3, 11, 30 and 33. kondo on `src test scripts` and the reflection check are clean.
- **Not run:** the full suites, the UI suites, `CEILING_FUZZ_SEEDS=200`, timing. No contact sheet: no cue's frame changes.

## The models

| `verify-safety-stage` | Before | After |
|---|---|---|
| `DarkWhenOneEffectFails` (P2d) | BREAKS in 4 steps, trace d1382e60 | holds |
| `DarkWhenCalibrationMisshapen` (P2e) | BREAKS in 4 steps, trace d1382e60 | holds |
| The other ten | hold | hold |

- 1,473,880 states with one edit, 23,326,404 with two.
- Five breaks made in the model each turn it red; SKILL.md lists them. One is `status-errors` giving only the `:items`: P4b breaks in 3 steps.
- `replay.clj` on the real code: a show went from 2 lit points to 0 and the pattern from 523 to 0, for the failing Corner Pin and for four wrong shapes.
- `verify-output-lifecycle`: exit 1, every row as recorded.

## Cost

Bytes a call with escape analysis off, macOS arm64, JDK 25. No timing was done.

| | Before | After |
|---|---|---|
| `projector-frame` | 8,554 | 8,610 |
| `projector-frame-blocked` | 52,450 | 52,506 |
| `projector-frame-limit` | 51,042 | 51,098 |
| `projector-frame-pin` | 52,066 | 52,442 |

The 376 bytes with a calibration are `chain-run`'s record of how it went and the shape check. No baseline moved.

## Deviations

- **`backend/output_runtime.clj` and its test,** which the brief doesn't list. The integrator gave this lane two places in it: `status-errors` passes the whole record, and `projector-status` no longer reads `[:calibration id]`, which nothing writes. Start, stop, close, `drain!` and the poll aren't touched.
- **An unknown effect is reported only while some key is failing,** as before. With reports on, its own `[:effect id]` always is. Reporting it always would have changed the list of reports in `test_pattern_pin.edn` and `effects_bits_frames.edn`, whose recorders swallow reports; the frames were the same.

## Considered and ruled out

- **Reading the failure from the error map,** as the warning did. Two lasers whose effects share an id clear each other's entry, so one could be lit, or dark with no reason.
- **Lighting the pattern's outline alone.** The error says the laser stays dark, and D12 and an unknown effect darken it too.
- **Darkening a laser with no saved calibration.** Taking a show's setup leaves one when the show's laser had none, and no calibration was lost.
- **Refusing keys other than `:items`,** as a zone does. With a good `:items` the calibration is there.

## Known, and left as it is

- **A bad value that an effect reads as its default isn't a failure, so the laser is lit without that correction.** *Ran*, one bad value at a time:

  | Effect | Reads as no correction | Fails, so dark |
  |---|---|---|
  | Corner Pin | `##NaN`, `##Inf` | text, nil, a list or a map |
  | RGB Curves | nil, `[]`, `{}` | text, a number, a list that isn't points |
  | Lens, Scanner Geometry | text, nil, `##NaN`, `##Inf`, a list or a map | – |
  | Grid Warp | a mesh that can't be read | – |

  This is in each effect's own reader, in files this lane doesn't own, and outside the owner's yes. See the question below.
- An `:enabled?` of nil is off, as the app shows it.
- An idle laser whose effect fails only when drawn reads OK until something is drawn there. One with a bad record is an error at once.
- An effect that fails only at a point works on a frame with no points, so its error clears on such a frame.
- **A record that isn't a map can't be mended in the app** (*Ran*: adding an effect to it throws). Removing the laser and adding it again does it, as does editing the file. With a misspelt `:items`, adding an effect starts a new list, and the laser lights with that.
- A whole `:projector-effects` that isn't a map never gets this far: opening a rig file or a show refuses it.

## Requests for other lanes

- **`docs/OUTPUT_DRIVERS.md`, the `:warning` row of the `:status` table** (hosts, or the integrator): the app has no warning of its own any more. It should read: "the state stays (`:streaming`), and `:warning` is the message ("The output driver reports a warning" without one)".

## Question for the owner

- Should a calibration effect with a value it can't read (the table above) also send the laser dark, instead of drawing without that correction?
