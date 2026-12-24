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
- **An effect that throws once and then works when it is run again alone** has failed too: dark, "Its calibration failed, so it stays dark: <the throw's message>". Which effect it was isn't known. The log has the throw and its stack.
- **The names in the error** come from the run itself (`chain-run`'s `:failed`), each as the user named the effect, else its kind. The log has each effect's own exception and stack.
- **`chain-of` throws on a wrong shape,** inside `run-chain`'s try. `config-errors` uses the same fn, so an idle laser reads "Its calibration can't be read: what is saved isn't a list of effects".
- **An unknown effect** takes the same path now. `test-pattern-frame` no longer looks for one itself.

## Tests

- **Red first:** `calibration-dark-test`, 164 failures over five tests. An effect that throws once a frame got its test after the code, so it has no red run.
- **Tests that expected the skip now expect dark.** D23 is that change; each moves only towards dark:
  - `multi-engine-test`: `a-failing-calibration-effect-darkens-the-laser-test`, `a-failing-calibration-effect-is-reported-test`, `a-failing-calibration-in-a-limit-is-dark-test` (all renamed), and the message in `a-failing-calibration-does-not-copy-the-error-map-test`;
  - `calibration-dark-test`: `a-failing-effect-without-a-name-is-named-by-its-id-test`;
  - `test-pattern-ceiling-test`: a random chain with a failing effect is expected dark, and more than 3 such chains a seed must be tried. It tries 100 chains a seed, up from 60.
- `a-throw-while-reporting-goes-dark-test` throws from `ok!` now, since `report-skips!` is gone. What it expects is the same.
- **No golden changed:** `test_pattern_pin.edn`, `effects_bits.edn`, `effects_bits_frames.edn`, `sent-frames/golden.edn`.
- **Green at the end:** 154 tests in fourteen namespaces (calibration-dark, multi-engine, output-runtime, the ceiling, the pattern's pin, not-a-frame-dark, sent-frames-golden, effects-bits, open-sweep, offline-render, subs.projectors, docs, comments, or-defaults). Before the last docstring edits also output-lifecycle, chain-cache, frame-service, test-pattern and dark-contract. The ceiling test passes alone on seeds 1, 2, 3, 11, 30 and 33. kondo on `src test scripts` and the reflection check are clean.
- **Not run:** the full suites, the UI suites, timing. `CEILING_FUZZ_SEEDS=200` ran in the fix round. No contact sheet: no cue's frame changes.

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
- **A saved calibration of the wrong shape is mended by removing the laser and adding it again. That removes its safety zone and blocked areas too,** so they have to be drawn again; the error says so. Adding an effect mends only some shapes:

  | Saved | Add an effect |
  |---|---|
  | `5`, `"x"`, `[…]`, `{:items 5}`, `{:items ""}` | throws |
  | `{:items {}}`, `{:items [5]}` | adds it, still dark |
  | `{}`, `{:items nil}`, `{:itmes […]}` | mended: a new list with that effect alone |

  With `{:items 5}` the laser's inspector probably can't be drawn (*Read*). A "Reset calibration" would be the real way out.
- A whole `:projector-effects` that isn't a map never gets this far: opening a rig file or a show refuses it.

## Question for the owner

- Should a calibration effect with a value it can't read (the table above) also send the laser dark, instead of drawing without that correction?

## Fix round, after the four reviews

The reviews (`review-wave4-cal-*.md`) found no wrong light and no race.

| Commit | What | From |
|---|---|---|
| `0f92e240` | One bad point in a cue no longer fails a healthy calibration | light 1, 2 |
| `c899d789` | The error says why, and names the effect as the user did; how to mend a wrong shape; a bad group that isn't last | fail 1, 4, 6; structure 2 |
| `c77ee181` | A dark ILDA export says why | fail 2 |
| `87cab931` | The ceiling walk's failing chains: more than 3 a seed | structure 1 |
| `4a935304` | `check-trailers`, AGENTS.md, the `:warning` row | threads 1; structure 3, 4 |
| `de5ac9ba` and two sync commits | The safety skill's lines and what it leaves out | structure N5; threads 4 |

- **Light 1:** the cell and the line's count are clamped as doubles before the cast. Over seeded finite points a mesh gives the bits of the old maths, kept in the test. Of 4,500 recorded frame-op cases, the 302 that changed are each a Grid Warp with an x or y that isn't finite.
- **Light 2:** such a colour goes NaN in all three channels, not only the bad one. Left as it was, a later Intensity would clamp `##Inf` to full and light it. Set Hue had the same fault and is fixed too, and so are a hue read from an infinite place and Oklab on a huge finite colour. A hue parameter that is itself NaN still fails.
- **Goldens changed, none of them a safety test's:** `effects_bits.edn`, `effects_bits_frames.edn`, `effects_pin.edn`, `frame_ops_golden.edn`, in those effects' groups only. Of 5,982 effects-bits cases 203 changed: 187 threw before, and in the other 16 only points that weren't finite differ. `test_pattern_pin.edn` and `sent-frames/golden.edn` didn't change.
- **Fail 1:** `chain-run` gives back the effects that failed and a throw that none repeated. The error no longer reads the shared error map for names, so **threads 3 is fixed** as well.
- **Fail 2:** the notice is a warning: "Exported x.ild, but every frame in it is dark. The laser's error: Its calibration failed at Corner Pin, so it stays dark." It is asked only while no frame has been lit. Tested through the event pipeline, with a working calibration and with none.
- **Structure 1:** over seeds 1 to 200 the fewest failing chains in one seed is 6 (seed 37). Each of the 200 seeds passes alone, and `CEILING_FUZZ_SEEDS=200` passes.
- **Structure 3:** ten new sandbox edits warn, nine of them silent on the old script. Three unrelated ones don't.
- **Red first:** 419 failures and 6 errors for `0f92e240`; 102 failures for the tests of `c899d789` and `c77ee181` run on the code before them. The bad group that isn't last was dark already.
- **Green at the end:** 419 tests in 27 namespaces, `check_trailers_test.sh`, kondo, the reflection check. `verify-safety-stage`: exit 0, all twelve as recorded, its spec unchanged. `verify-output-lifecycle`: exit 1, every row as recorded.
- **Not run:** the full suites, the UI suites, timing.

Bytes a call, before this round and after:

| | Before | After |
|---|---|---|
| `projector-frame`, `-blocked`, `-limit` | 8,610, 52,506, 51,098 | the same |
| `projector-frame-pin` | 52,442 | 52,554 |
| Lens, Scanner Geometry, Grid Warp (a probe, 1,000 points) | 42,521, 44,906, 42,321 | the same |
| Hue Shift, Saturation, Set Hue, Oklab Hue Shift (the same probe) | 41,857 each | the same |

**Deviations:** `effect-ilda-write` in `events/core.clj`, by the integrator's leave; the file grew by two lines, to 1,004. The recorded goldens above, `effects_kernel_test`, `effects_pin_test` and `effects_static_test` weren't named in the round's list.

### Known limits this round leaves

- **An add-on's effect that needs the time darkens the test pattern while nothing plays** (light 3). Its factory then gets a nil `time-ms`. Its author should read nil as 0, or return nil (no stage) when there is nothing to do. The add-on docs cover output drivers only, not effects, so there is no page to say this on yet.
- **A good effect is blamed for an add-on's bad return** (fail 5): one that gives something other than a Frame counts as working, and the next effect throws on it.
- **An effect that gives NaN hasn't failed** (fail 7): those points are dropped, the rest are lit, and the card says Streaming, even with every point gone.
- **An error outlives its fix while a show plays that never reaches the laser** (fail 7), until the show stops or reaches it.
- **An error flickers under a strobe** (threads 2) for a colour effect that fails: it skips dark points, so an all-dark frame runs clean, clears the error and logs again. Not only a frame with no points, as said above, but one with no lit point.
- **The model doesn't say that an effect that is off leaves the laser lit** (threads 4). A test pins it.
- **RGB Curves, Intensity and Color Filter turn an infinite colour into full** rather than drop the point, as they did before D23.
- **An export left dark by its safety zone** still says a plain "Exported".
- `views/tabs/projectors_test.clj` still uses "Corner Pin skipped" as its example of a warning (structure N4).
- `run-chain`'s report of an unknown effect keeps its condition (structure N1): without it a safety golden's list of reports changes.

## Timing (the integrator, 2026-12-23)

`projector-frame`, one call, shipped JVM flags, M-series Mac, 8 cores, no other busy JVM: median of 40 × 1,500 calls after 15,000 warm-up calls, three runs each, master at `5ee1aba6` against wave 4. No case is measurably slower.

| Case | Before, µs | After, µs |
|---|---|---|
| Show, 1,000 points, no calibration | 4.7, 5.2, 5.2 | 5.1, 5.2, 2.6 |
| Show, Corner Pin | 25.1, 28.6, 29.8 | 28.9, 26.5, 14.9 |
| Show, groups two deep with a Corner Pin and a curve | 32.6, 34.1, 33.9 | 34.7, 35.2, 21.8 |
| Show, blocked area and Corner Pin | 85.7, 87.3, 77.9 | 91.3, 86.8, 67.3 |
| Pattern, Corner Pin | 24.7, 16.7, 17.5 | 17.0, 19.5, 17.1 |
| Pattern, a curve that lifts it | 32.2, 18.8, 20.0 | 27.4, 23.5, 22.1 |

`effects_pin.edn`: 64 of 3,326 cases changed, all on its frame with NaN (`review-wave4-cal-fixes.md`). `:throw-in-the-middle`'s 9 cases changed with the test's own input.
