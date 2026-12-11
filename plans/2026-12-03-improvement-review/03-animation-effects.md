# 03 · Animation / effects: improvement review

**Status:** Review (2026-12-03)   **Last verified against:** `426648c2`
**Depends on:** none   **Related findings:** 2026-11-07 review 03 #1–#25 and MR5 (its overview's rows 10, 12, 16, 17); performance-recording §8 F-1 (branch `performance-recording/plan`); zones probes v14 and v24 (`plans/2026-11-19-zones/probes/vibe_probes_test.clj@e842569c`)

Scope: `src/laser_show/animation/**`, `src/laser_show/timeline/**`, `resources/effect-presets/**`. Paths are under `src/laser_show/` unless they start with `test/`, `resources/`, `plans/` or `docs/`. **NEW** marks what doesn't exist yet. Read-only: no source, test or config was changed.

**How this was checked.** I read every file in scope, and the render and engine code that calls it (`services/frame_service.clj`, `services/show_clock.clj`, `backend/multi_engine.clj`). I ran one-shot JVM probes, kept in `/private/var/folders/19/1y1fw6cs2z3bt3f1rjy5d92m0000gn/T/opencode/review-03/`; each finding names its probe. Byte counts are per call on the probe's thread (`ThreadMXBean`). They are counted with escape analysis off, as the scorecard counts (`-XX:-DoEscapeAnalysis -XX:+UseSerialGC -Xmx1g`), unless a row says **EA on**. No times are quoted. I also ran these:
- `clj -M:mac-arm:test scorecard`: green. chain-1fx 320,386, chain-4fx 1,972,714, encode 488,930, tick 10,362,198, against baselines of 319,986, 1,970,722, 488,930 and 10,352,381.
- The default seeds of `registry-property-test`, `effects-coverage-test` and `effect-presets-test`: 16 tests, 626 assertions, 0 failures.
- kondo on the scope: 0 errors, 0 warnings.

Machine: Apple M1, JDK 25, load 4–5 (counts don't depend on it).

## 1. Summary

The effect pipeline has come a long way since 2026-11-07. Twelve of that review's 25 findings are fixed or superseded and four more partly, and property tests and the allocation scorecard now guard what was fixed. The worst problem left is in how the effects grid chains its cells. In a new project the Master runs *first*, so a Set Color cell added later brings the show back to full brightness at any fader setting above zero (#1); at exactly zero, and during BLACKOUT, nothing relights. Two more correctness bugs reach every user: the identity RGB Curves in every new projector rounds colours down to 8 bits and its dimmest steps to black (#2), and one cue with a malformed number stalls the show clock for every projector (#4). After those come the MIDI CC modulator's off-by-one channel (#5), a Retrigger button that restarts the whole show (#6), and garbage that counts show to be real even with escape analysis on: 440 KB a frame per projector for an identity calibration (#3), and 216 KB per four-effect chain in Hue Shift's HSV tuples (#11). Every one of them can be fixed and proved without a display, a DAC or a projector.

## 2. Findings

### 2.0 The 2026-11-07 review, reconciled

None regressed.

| 11-07 # | Finding | Now | Evidence |
|---|---|---|---|
| 1 | Once-mode stuck at its start inside cues | fixed | `803140d9`; `animation/time.clj:143-169` counts from the run's accumulators |
| 2 | `:seconds` ignored in loop mode | fixed | `d7eb5264`; `animation/time.clj:135-141`, `animation/keyframes.clj:67` |
| 3 | Random nearly constant | fixed | `f29d33c1`; SplitMix64, `animation/modulator_evaluators.clj:156-166` |
| 4 | Decay settings ignored | fixed | `a702e9fd`; `modulator_evaluators.clj:134-146` |
| 5 | Blackout never on | fixed | `48c05939`; `animation/effects/intensity.clj:34-40` reads `:enabled` |
| 6 | Clamping after every effect breaks chains | XY fixed, RGB open | `278f0947`: per-transform "Clamp after" (`animation/types.clj:109-118`). RGB: #8 |
| 7 | NaN never caught | fixed at the output | `645da700` drops non-finite points (`idn/frame_rules.clj:19-31`); `a34d1e22` (Trace Fade). A NaN parameter still darkens silently: #16 |
| 8 | Internal modulator in the dropdown | fixed | `baa2f8bf`; `animation/modulator_registry.clj:128-135` |
| 9 | Bad configs throw and log every frame | mostly fixed | `645da700` skips only the failing effect; reports are rate-limited (`backend/output_errors.clj:55-71`). A non-number spatial keyframe value still throws (`modulator_evaluators.clj:615-617`); choice params are lost: #7 |
| 10 | A throwing calibration effect fails open | superseded | The failing effect is skipped and named (`a083c7a4`, `backend/multi_engine.clj:85-120`); the safety zone runs last on every frame and fails closed (`df65be49`, `multi_engine.clj:138-150`) |
| 11 | Spatial keyframes and RGB-curve LUTs rebuilt every frame | open | `animation/effects.clj:219-232`, `modulator_evaluators.clj:577-620`, `effects/calibration.clj:29-35`: #3 |
| 12 | Defaults merged on every evaluation | open, small | `effects.clj:147-164`, `animation/modulation.clj:169-174`, `:216-218`. A four-effect chain's per-call overhead is 21.6 KB (`alloc_breakdown.clj`) |
| 13 | Per-point path allocates and boxes | open, measured | #11, #12 |
| 14 | Interpreter fallback allocates per point | open, latent | `modulation.clj:108-118`; every per-point type has a compiler (`animation/modulators.clj:274-318`, `:372`) |
| 15 | Identity stages stay in the chain | partly fixed | Zone-stage effects leave the point chain (`services/frame_service.clj:75-85`). Blackout off and a failed effect are still `(map identity)` (`effects/intensity.clj:40`, `effects.clj:234-236`) |
| 16 | Timing helpers duplicated, not nil-safe | fixed | `803140d9`; `animation/cue_timing.clj:40-61`, defaults at `:149-198`. Wrong *types* still throw: #4 |
| 17 | Spatial maths written 3–4 times | open | #15 |
| 18 | `:input` modulator half-built | open | #15 |
| 19 | MIDI channel numbering ambiguous | open, and an off-by-one | #5 |
| 20 | Presets orphaned and partly broken | partly fixed | `1c18dd6e`: `:translate`, and validation in `test/laser_show/animation/effect_presets_test.clj`; the README is current. Still no loader, `:format-version` or ids: #15 |
| 21 | Parameter schema inconsistent | partly fixed | `:uniform?` exempted with its reason (`test/laser_show/animation/effects_coverage_test.clj:27-29`). `:bool`/`:boolean`, the unread `:timing` and `t/update-point-all` remain: #15 |
| 22 | Animation reads global state | fixed | `378db47e`; `effects.clj:30-36` requires no state (see #15 on `output-errors`) |
| 23 | Preset frames made every frame | open | #13 |
| 24 | Diagnostics capture is dead | open | #15 |
| 25 | Test gaps | fixed | `0153d5c0` (every param changes the output), `4b46f19d` (registry properties), `02109ff4` (scorecard). `:rotate` is left only in chain-structure tests, where no effect runs (`test/laser_show/animation/effects_test.clj:22`, `chains_test.clj:25`) |
| MR5 | Intermediate clamping | XY done (`278f0947`); RGB answered here | #8: no headroom, which keeps a last Master a true cap |

The old overview's rows: 10 (random, seconds) and 12 (one frame clock) are done; 16 (RGB headroom) is #8; 17 (benchmark harness) is the scorecard (`02109ff4`), which counts chains, encode and the tick but not the engines' calibration chain (#3).

Leads checked and found sound:
- once and loop modes, and beats-unit once mode across a tempo change;
- Restart on before the first press (`animation/pulses.clj:136-154`);
- the show time's staleness rule: `animation/show_time.clj:527-530`, `:581-584`, used at `backend/multi_engine.clj:277-281`, tested at `test/laser_show/backend/multi_engine_test.clj:390-398`; its hardware check is H1 step 2;
- drop-frame timecode (`timeline/timecode.clj:31-54`);
- the effect presets: all 8 load and name registered effects and parameters;
- blank skipping: every colour effect that sets a colour leaves dark points alone (`effects/color.clj:20`, `:51`, `:126`, `:154`, `:193`; `effects/calibration.clj:38`).

### 2.1 Findings

#### 1. The Master isn't the last dimmer: in a new project it runs first
**Severity** High · **Verified** (ran `f1_master_order.clj`) · **Headless** yes · **Prior**: performance-recording §8 F-1; zones probe v24.

- **Now:** the effects grid's point chain is its active cells' items in map order, `(vals effect-chains)` (`services/frame_service.clj:94-101`). A Clojure map keeps insertion order up to 8 entries, and hash order after that.
  - A new project's one cell is the Master at [0 3] (`state/templates.clj:98-103`, `vibes/faders.clj:68-74`), so every cell added after it runs after it.
  - At the ninth cell the map becomes a hash map and every cell's order changes. In the probe, 12 cells chain as 22 0 1 11 3 20 2 13 12 21 23 10 (row·10 + col), the order v24 saw.
  - A Master put back later with the button lands in the first empty cell (`vibes/faders.clj:129-137`) and runs after the cells added before it. So the order is the project's history, which nobody can see.
  - Zone patterns already run in reading order (`frame_service.clj:108-119`); point effects don't.
- **What the probe printed**, for a white frame with fader 1 at 0.25:

| Chain | Brightest channel |
|---|---|
| Set Color, then the Master | 0.25 |
| The Master, then Set Color (a new project's order) | **1.00** |
| The Master, then Intensity 3.0 | 0.75 |
| The Master, then Color Filter ×2 | 0.50 |
| The Master at 0.03, then Threshold 0.04 | **0.00**: dark, where the fader says 3 % |

- **At exactly 0 nothing comes back.** I put each of the 19 point effects after a Master at 0, with 200 random in-range parameter sets each, and no point lit. `registry-property-test` already asserts that no chain lights a dark point (`test/laser_show/animation/registry_property_test.clj:223-237`).
- **BLACKOUT never goes through the effects:** it stops the voices, switches the vibe's cells off and stops the transport (`vibes/engine.clj:471-490`). A grid cue started during BLACKOUT lights the room by decision V2 A (`subs.clj:2323-2342`), which is outside this area. So this isn't a safety finding.
- **Why it matters:** fader 1 is the operator's one dimmer, "a master dimmer that needs no setup" (vibe Phase 5; `vibes/faders.clj:2-3`). With a Set Color cell in the grid, pulling it to 25 % does nothing, and nothing on screen says why. Performance-recording P2 ("fader 1's curve dims a show's frames under the live Master") assumes the Master is last.
- **Trace:** a click on the Effects tab sends `:effects/toggle-cell {:col :row}` (`events/handlers/effects.clj:29-50`), which flips `[:chains :effect-chains [c r] :active?]`. The show clock reads the chains once a tick on its own thread (`frame_service.clj:155-165`). The fix is in that read, and no state changes.

#### 2. The identity RGB Curves in every new projector rounds every colour down to 8 bits, and its dimmest steps to black
**Severity** Med · **Verified** (ran `calibration_chain.clj`) · **Headless** yes · **Prior**: continues 03 MR3's note on the `long` index.

- **Now:**
  - `curve-value` floors `v · 255` and returns that LUT entry (`animation/effects/calibration.clj:18-24`).
  - Every new projector's chain starts with identity curves (`events/handlers/projector.clj:44-59`).
  - IDN's default colour depth is 16 bits (`idn/output_config.clj:11`, `:36-38`).
- **Probe:** 0.5 → 0.498039, 0.7 → 0.698039, 0.999 → 0.996078, 0.0039 → 0.0, 0.003 → 0.0. A 1,001-step ramp comes out with 256 levels.
- **Why it matters:** a calibration that should change nothing does three things wrong:
  - it darkens every colour by up to 1/255;
  - it throws away the 16-bit colour path;
  - it turns the last steps of every fade to black: a Master or a Fade in near 0.3 % goes dark early.

  No test checks that identity curves return their input.

#### 3. Each projector's default calibration chain allocates 440 KB a frame (EA on) for an identity transform, and the scorecard doesn't see it
**Severity** Med (performance) · **Verified** (ran `calibration_chain.clj` with EA off, and with EA on in two JVMs; `calibration_cut_a.clj`) · **Headless** yes · **Prior**: continues 03 #11.

- **Now:** the chain runs on every engine send (`backend/multi_engine.clj:104-120`, called from `show-frame` at `:226-249`).
  - RGB Curves builds three 256-entry LUTs every frame (`effects/calibration.clj:29-35`, `effects/curves.clj:117-139`).
  - Corner Pin resolves eight parameters at every point (`effects/shape.clj:211-227`). Its x and y are primitive locals there, so each call boxes them.
- **Counts, 1,000 points:**

| | EA off | EA on (two JVMs) |
|---|---|---|
| identity Curves + identity Corner Pin | 1,403,522 | 440,612 / 440,642 |
| identity Curves alone | 307,106 | 288,450 / 288,482 |
| identity Corner Pin alone | 1,103,538 | 159,234 / 159,234 |
| one LUT, 2 control points | 48,546 | 42,402 / 42,402 |

- **Why it matters:**
  - That is about 26 MB/s of garbage per projector at 60 fps, for a transform that does nothing, on each engine's own thread.
  - It is 4.5× the encoder's 96 KB a frame (EA on), which already has its own brief (`plans/2026-12-02-encode-garbage.md@e842569c`).
  - The scorecard's `:tick` stops at the show clock (`test/laser_show/perf/scorecard_test.clj:160-191`), so nothing would catch a regression here.

#### 4. One cue with a malformed number stops the show clock for every projector
**Severity** Med · **Verified** (ran `step_malformed.clj`) · **Headless** yes · **Prior**: new (03 #16 made missing keys safe, not wrong types).

- **Now:** `show-time/step` advances every run in one `update-vals` (`animation/show_time.clj:198-212`).
  - A cue whose `:timeline/tempo-bpm` is a string throws at `animation/cue_timing.clj:170` (`(/ bpm 60000.0)`; the tempo comes from `timeline/playback.clj:22-26`).
  - A loop with a nil `:start` throws at `:184-186`.
  - Either way `tick!` publishes nothing (`services/show_clock.clj:296`; caught at `:351-355` as `[:show-clock]`). After 250 ms every engine sends empty frames, reporting "Show clock stalled" (`backend/multi_engine.clj:277-281`).
  - A render that throws is caught per cue (`show_clock.clj:98-99`). A step that throws isn't.
- **How such a value gets in:** a hand-edited or foreign project file, or a cell pasted as EDN from the OS clipboard (`events/helpers.clj:178-235` checks the clip's type, not its values). Only the editor's `:set-tempo` op holds the tempo to 20–999 (`timeline/model.clj:703-705`).
- **Why it matters:** it fails dark, so it is safe. But one value in one cue takes the whole show down, and the error names the clock, not the cue.

#### 5. The MIDI CC modulator follows the wrong channel for channels 2–16
**Severity** Med · **Verified** (ran `modulators.clj`, M-1) · **Headless** yes · **Prior**: 03 #19 called it ambiguous; it is an off-by-one.

- **Now:**
  - The editor offers channels 1–16 (`animation/modulators.clj:123-128`), written by `:modulator/update-param` (`events/handlers/modulator.clj:220-235`).
  - The input store keys a CC by midi-clj's channel, 0–15 (`input/midi.clj:94`, `events/handlers/input_mapper.clj:45`).
  - `eval-midi` looks up the editor's number, and falls back between 1 and 0 (`animation/modulator_evaluators.clj:216-232`).
- **Probe:** Channel 2 ignores MIDI channel 2 and follows channel 3. Channel 16 never moves. Channel 1 follows channel 2's CC when both send. A test pins the cross fallback (`test/laser_show/animation/modulation_test.clj:1008-1011`).
- **Trace:** the store is written on the MIDI thread by the input mapper; the show clock reads it once a tick (`services/show_clock.clj:283-285`). Only the evaluator's lookup is wrong.

#### 6. The modulator editor's Retrigger restarts the whole show
**Severity** Med (UX) · **Read** (zones probe v14 ran it: two cues and the global clock went from 3.97 beats to 0.03) · **Headless** yes · **Prior**: vibe Phase 4 §9 left it "unchanged here (v14)".

- **Now:** "⟲ Retrigger" sits in a wave or Decay modulator's editor (`views/components/modulator_param_control.clj:356-369`).
  - It sends `:modulator/retrigger` with the effect's domain, entity and instance id, which `modulator-event-base` carries.
  - The handler ignores them and dispatches `:transport/retrigger` (`events/handlers/modulator.clj:237-247`).
  - That is a `:restart` request (`events/handlers/timing.clj:113-120`), which resets the global clock and every run (`animation/show_time.clj:129-131`).
- **Why it matters:** tuning one effect during a show sends a hand-played show back to beat 0, restarts every grid cue, and lands any pending map switch.

#### 7. Under a spatial keyframe animation, an effect's choice parameters are lost
**Severity** Low · **Verified** (ran `modulators.clj`, M-2) · **Headless** yes · **Prior**: continues 03 #9.

- **Now:** `create-spatial-keyframe-params` wraps every key of the keyframes in a `:unified-keyframe-param` config (`effects.clj:212-232`).
  - Trace Fade reads `:time-unit`, `:wave-shape` and `:direction` straight from its params (`effects/intensity.clj:109-111`), so it gets those maps instead of keywords.
  - The result: seconds run as beats, Reverse runs as Forward, and Exp runs as the fallback Linear.
  - The probe's frames differ from the same effect without keyframes.
  - A non-number value still throws in `double-array` (`modulator_evaluators.clj:615-617`), which skips the whole effect.

#### 8. Intensity and Color Filter above 1.0 change the colour. There is no RGB headroom, and there shouldn't be
**Severity** Low · **Verified** (ran `rgb_headroom.clj`) · **Headless** yes · **Prior**: 03 MR5's open RGB part; the old overview's row 16.

- **Now:** every colour effect clamps each channel to [0, 1] (`animation/types.clj:127-134`, `effects/common.clj:14-18`).
  - Orange (1, 0.6, 0.2) at Intensity 2.0 becomes (1, 1, 0.4): its hue goes from 30° to 60°, yellow.
  - Intensity 2.0 then 0.5 gives (0.5, 0.5, 0.2), not the orange back; 0.5 then 2.0 does give it back.
- **The answer to MR5: keep the clamp.**
  - With headroom, a last Master would no longer cap the chain (`min(1, 3r · m)` can pass `m`).
  - Nothing downstream needs headroom: the encoder clamps anyway (`idn/frame_rules.clj:6`).
- **The question left:** should Intensity above 1 keep the hue (scale by at most 1 / the brightest channel), or stop at 1.0? Every tap reaction already stays at or below 1.0 (`vibes/reactions.clj:50-93`).

#### 9. A timeline clip's seconds are its beats at the current tempo, so they jump when an unlocked show's tempo changes
**Severity** Low · **Verified** (ran `modulators.clj`, M-3) · **Headless** yes · **Prior**: new.

- **Now:** `clip-timing-ctx` sets `:accumulated-ms` to the clip's local beats × 60000 / bpm (`timeline/playback.clj:41-60`).
  - Eight beats into a clip, a 10 s linear Decay reads 0.60 at 120 BPM and 0.20 at 60, so a tap that halves the tempo makes it jump.
  - A grid cue integrates real milliseconds instead (`animation/cue_timing.clj:194`).
  - In a looping timeline the beats wrap and the milliseconds don't (`:183-194`), so a seconds-unit modulator on a track effect plays once, not once per loop.
- **Collision:** performance-recording PR-T gives clips `:timeline/offset` ("own time is beats − start + offset"; its `00-overview.md` §4 C-2), in this same function.

#### 10. The effects grid runs on the global clock; the cue tempo it is handed changes nothing
**Severity** Low · **Verified** (ran `global_tempo.clj`) · **Headless** yes · **Prior**: show-clock Phase 4 §1 called the opposite "the behaviour to keep".

- **Now:** `services/frame_service.clj:151-154` and `:504-506` say a timeline with a locked tempo runs the global effects at its tempo. The code does put the cue's `:bpm` on the global context.
  - But modulators read `:effective-beats` first (`animation/time.clj:108-124`), and those are the global clock's (`animation/cue_timing.clj:229-257`). So `:bpm` is never read.
  - The probe's frames are identical at 60, 120 and 128 BPM.
- **Why it matters:** a built plan and two docstrings promise behaviour the code doesn't have. Which one is right, the DJ's tempo or the show's, is the owner's call.

#### 11. Hue Shift, Saturation and Set Hue build two tuples per point: the one per-point cut that survives escape analysis
**Severity** Med (performance) · **Verified** (ran `alloc_breakdown.clj`, `alloc_cuts.clj`, `alloc_cuts_variant.clj`) · **Headless** yes · **Prior**: continues 03 #13.

- **Now:** `normalized->hsv` and `hsv->normalized` return vectors of boxed doubles, and box again through `mod` (`animation/colors.clj:58-103`).
  - They are called for every point at `effects/color.clj:25-27`, `:56-58` and `:123-129`; Oklab Hue Shift builds four tuples per point (`:198-202`).
  - 1,000 round trips allocate 600 KB. Hue Shift costs 920 B a point, against Intensity's 320.
- **Prototype:** I re-registered Hue Shift with primitive locals; its output matched to the bit.
  - EA off, chain-4fx went from 1,652,706 to 1,004,706, on top of cut A (#12), so about −648 KB for this cut.
  - **EA on, −216 KB** in both separately started JVMs: 883,106 → 667,346 and 955,378 → 739,346. EA-on counts differ from one JVM to the next, as `scorecard_test.clj:58-69` says, but the drop was the same in both.

#### 12. Where the rest of the chain's bytes go: the tick is 73 % effects grid, and `constantly`'s varargs cost 64 B a call with EA off
**Severity** Low (performance) · **Verified** (ran `tick_breakdown.clj`, `alloc_breakdown.clj`, `tick_cuts.clj`, `alloc_cuts_variant.clj`) · **Headless** yes · **Prior**: 03 #13–#15.

- **The tick** (EA off, the scorecard's inputs) is 10,362,196 B:
  - without the FX set, 2,750,382: the FX set is 73 %;
  - without the cues' Rotation, 9,074,612: the Rotation is 12 %;
  - with neither, 1,462,989. Of that, the four circles are 1,397,384 (13.5 %, #13), and everything else (routing, compose, show time, preview data) is about 66 KB.
- **One Intensity costs 320 B a point (EA off):**
  - 152 B in `update-point-rgb`: an 80 B vector, plus each channel boxed on its way into `u/clamp` (`animation/types.clj:127-134`, `common/util.clj:13-27`);
  - 48 B more where the caller boxes the three products;
  - 64 B in the `(constantly v)` resolver's varargs (`effects.clj:518`, `:534`): 85 B a call, against 21 B for a fixed-arity fn;
  - 21 B for `map-indexed`'s boxed index, and 6 B for the output vector.

  The docstring says a constant resolver has "no per-point overhead" (`effects.clj:488-489`).
- **Cut A** (constant resolvers as fixed-arity fns, prototyped with `alter-var-root`):
  - EA off: chain-1fx 320,482 → 256,482; chain-4fx 1,972,706 → 1,652,706; the default calibration chain 1,403,522 → 891,522. With #11's cut as well, the tick goes 10,362,196 → 6,428,853 (−38 %).
  - **EA on, cut A changed nothing.** chain-1fx was 184,170 and 256,170 before and after, in two pairs of separate JVMs: escape analysis already removes that allocation. It is a scorecard gain, not an app gain.

#### 13. Preset frames are made again every tick, and a cache mustn't share them between items
**Severity** Low (performance) · **Verified** (ran `alloc_breakdown.clj`, `tick_breakdown.clj`) · **Headless** yes · **Prior**: 03 #23, LE2.

- **Now:** each preset item calls its generator every tick, with unchanged params (`services/frame_service.clj:203-210`, `animation/presets.clj:150-156`).
  - The call goes through a kwargs `apply` (`animation/generators.clj:235-242`), and `t/make-point`'s five boxing clamps (`animation/types.clj:70-85`, 200 B a point).
  - That is 349 KB per 999-point circle, and 1.40 MB of the tick.
- **The hazard:** compose treats contributions whose frames are `identical?` as one picture (`routing/compose.clj:86-99`). It also decides a laser splits only when its left and right pictures aren't `identical?` (`:104-111`). A cache keyed by preset and params would make two items that draw the same circle into one picture, so the cache has to be per item.

#### 14. Once-mode on an effects-grid cell counts from the last Stop or Retrigger, not from when the cell goes on
**Severity** Low (UX) · **Read** · **Headless** yes · **Prior**: the modulator-time-base plan's §9 deferred it as "a feature".

- **Now:** switching a cell on sets `:active?` and nothing else (`events/handlers/effects.clj:29-50`), and the grid's chain runs on the global clock (`services/frame_service.clj:163-165`).
  - So a once-mode wave, a Decay or once-mode keyframes in a cell have usually finished before the cell is switched on.
  - Only Restart on gives a cell a start of its own, and no pulse source means "this cell went on" (`animation/modulators.clj:34-39`).

#### 15. Dead code and stale schema
**Severity** Low · **Read** · **Headless** yes · **Prior**: 03 #17, #18, #20, #21, #24, QW7.

- The `:input` evaluator is never registered (`modulator_evaluators.clj:246-255`, `:445`), yet `bounded`'s docstring still names it (`modulation.clj:193-194`).
- `animation/modulation_diagnostics.clj` is required by nothing, and nothing ever writes to its capture API (`:27-32`, `:121-135`).
- `:timing` is required at registration (`effects.clj:113`) and read by nothing.
- Booleans are `:bool` in `effects/intensity.clj:49` and `effects/calibration.clj:96-104`, but `:boolean` in `effects/shape.clj:43`. The views take both (`views/components/parameter_controls.clj:585`).
- `effects.clj:205` names `t/update-point-all`, which doesn't exist. `modulators.clj:17-18` says its parameter vectors are "copied from modulator-defs", which has none.
- The spatial position maths and the clamped keyframe search are each written twice (`keyframes.clj:69-99` and `:185-219`; `modulator_evaluators.clj:335-380` and `:584-609`).
- An unknown effect id is skipped without a word (`effects.clj:296`).
- `effects.clj:36` requires `backend.output-errors`, and reports and logs from inside the chain (`:334-336`, `:378-388`, `:441-449`). It is the one piece of I/O in `animation/`, whose AGENTS.md row says the folder has none. It is harmless (rate-limited), but a pure chain would return its failures instead.
- The shipped effect presets have no loader, no `:format-version` and no ids (`resources/effect-presets/README.md`, "Usage").

#### 16. A NaN in a modulator's numbers darkens its points without a report
**Severity** Low · **Verified** (ran `modulators.clj`, M-5) · **Headless** yes · **Prior**: continues 03 #7.

- **Now:** `within` keeps NaN by design (`modulation.clj:176-184`), and so does `u/clamp` (`common/util.clj:13-27`).
  - An Intensity following `{:type :sine :min ##NaN}` gives NaN colours, and the sanitizer drops those points (`idn/frame_rules.clj:19-31`).
  - That is safe, but the cue vanishes with no output error, where a throwing effect is reported (`effects.clj:334-336`).
  - Only a hand-edited file can hold `##NaN`.

#### 17. Corner Pin is bilinear, so it bends straight lines under keystone
**Severity** Low · **Read** · **Headless** yes for the maths; how much it shows on a wall needs a projector · **Prior**: new.

- **Now:** `corner-pin-xf` interpolates the four corners bilinearly (`effects/shape.clj:201-243`).
  - Under a quad that isn't a rectangle, a line that isn't parallel to an axis maps to a curve. A projective map (a homography) would keep it straight.
  - Switching would move every point inside the calibrations already saved in the rig file (`state/rig_file.clj:30`).

#### 18. The safety zone's random checks can't take another seed, and don't shrink
**Severity** Low · **Read** · **Headless** yes · **Prior**: new.

- **Now:** `check-zones!` runs 2,000 cases from one fixed seed (`test/laser_show/animation/safety_test.clj:153-158`).
  - There is no `SAFETY_FUZZ_SEED`, unlike the house walks (AGENTS.md, "Seeded walks and properties"), and a failure prints its case unshrunk.
  - Adding an override and the shrinker is a new test, which is free. **Changing the default seed or the count needs the owner's yes.**

## 3. Proposed improvements

Tiers follow `.agents/rules/planning-guide.md` § "How much plan".

**Contact sheets.** Every change below that touches `animation/`, `services/frame_service.clj` or an effect needs a frame contact sheet before (on master) and after, made with `laser-show.test-support.contact-sheet/cue-sheet!` (`test/laser_show/test_support/contact_sheet.clj:379`). The as-built note names both sheets.

**Safety.** No proposal changes a safety limit, a safety test's expectation or a stage's place. The effects grid and the projector chain both run before the safety stage, which stays last (`backend/multi_engine.clj:138-150`).

### Quick wins

**QW1 · The Master runs last.** Fixes #1.
- **Steps:**
  1. Write the failing tests first.
  2. In `get-active-global-effects` (`services/frame_service.clj:87-106`), order the cells by row and then column, as `get-active-zone-effects` does (`:108-119`).
  3. Put the cells that are a Master and nothing more (`master-only?`, `vibes/faders.clj:120-127`) after every other cell.
  4. Add the order to the Effects tab's hint (`views/tabs/effects.clj:25`).

  The starter project's own cells (the Morphs and the tap reactions, all at or below 1.0) commute with the Master, so they look the same after the change.
- **Owner question:** ★ every cell in reading order, with Master-only cells last. That is one predictable rule, though projects that combine non-commuting effects across cells may look different once. The alternative is to move only the Master and leave everything else in map order.
- **Files:** `services/frame_service.clj` (reviewer 04's file), `views/tabs/effects.clj`.
- **Tests:**
  - `laser-show.services.frame-service-test/master-dims-whatever-order-the-cells-were-added-test`: the Master at [0 3], then Set Color, Intensity 3.0, Color Filter ×2 and Threshold. At fader 0.25 the brightest channel is at most 0.25; at fader 0.03 it is 0.03.
  - `laser-show.services.frame-service-test/global-point-effects-run-in-reading-order-test`: twelve cells, as in probe v24.
  - `laser-show.animation.registry-property-test/a-last-master-caps-every-chain-test`: random chains of 0–3 effects, then an Intensity at m. Every channel ends at or below m.
- **Contact sheet:** a starter cue with the Master at 0.25 and a Set Color cell, `:render` and `:sent` rows. It is full brightness before and a quarter after.
- **Effort** S · **Risk** Low–Med (projects that relied on map order look different) · **Tier 1**.

**QW2 · A malformed cue can't stop the show clock.** Fixes #4, and #16's missing report.
- **Steps:**
  1. Make the step read a cue's numbers through one coercion:
     - a tempo that isn't a positive finite number counts as the global BPM (`timeline/playback.clj:22-26`);
     - a loop whose start or duration isn't a finite number counts as switched off (`animation/cue_timing.clj:179`, `animation/show_time.clj:209-210`).
  2. Catch per run in `advance` (`show_time.clj:198-212`), so the next kind of bad value can't stall the clock either. The failing run freezes, and the step reports `{:event/type :show-clock/run-failed :cell k :message …}` (NEW event, whose handler writes the output error) instead of throwing. `step` stays pure.
  3. For #16, report a NaN parameter once per effect key, as a thrown one is reported (`effects.clj:334-336`).
- **Files:** `timeline/playback.clj`, `animation/cue_timing.clj`, `animation/show_time.clj`, `events/handlers/timing.clj` (the report's handler).
- **Tests:**
  - `laser-show.animation.show-time-test/a-malformed-cue-stops-only-itself-test`: the probe's two cases. The good run advances, and the bad one is reported by its key.
  - `laser-show.timeline.playback-test/cue-bpm-ignores-a-tempo-that-isnt-a-number-test`.
  - A new step in `laser-show.timeline.transport-walk-test` that writes a string tempo or a nil loop start into a show, then checks every other playhead still moves.
- **Effort** S · **Risk** Low · **Tier 1**.

**QW3 · Identity calibration is the identity.** Fixes #2, and the curve half of #3.
- **Steps:**
  1. `curve-value` interpolates between the two LUT entries around `v · 255` instead of flooring (`effects/calibration.clj:18-24`). Identity curves then return their input, and saved curves keep their control points while their output moves by at most 1/255.
  2. When all three channels' curves are the identity, the effect builds no transducer.
- **Files:** `animation/effects/calibration.clj`, `animation/effects/curves.clj`.
- **Tests:**
  - `laser-show.animation.effects.calibration-test/identity-curves-change-nothing-test`: 0 to 1 in steps of 1e-4, within 1e-12.
  - `laser-show.animation.effects.calibration-test/a-ramp-keeps-its-levels-test`: 1,001 levels in, 1,001 out.
  - `laser-show.animation.effects.calibration-test/raised-curve-keeps-dark-points-dark-test`: probe p9's case, which the property test already covers.
- **Contact sheet:** the `:calibrated` and `:sent` stages, before and after.
- **Effort** S · **Risk** Low. Every projector gets up to 1/255 brighter and its dimmest steps lit; say so in a release note. · **Tier 1**.

**QW4 · The MIDI CC modulator's channel is the editor's channel.** Fixes #5.
- **Steps:**
  1. `eval-midi` looks up `[:midi (dec channel) cc]`, clamped at 0, with no cross fallback (`modulator_evaluators.clj:216-232`).
  2. Rewrite the test that pins the fallback (`test/laser_show/animation/modulation_test.clj:1004-1011`).
  3. Agree the store's channel base with the input area (05).
- **Owner question** (tier 1 asks it): "Must files made before this change still work?"
  - They do: the editor has only ever written 1–16, and a hand-made `:channel 0` still reads MIDI channel 1.
  - A show set to Channel 2 that worked only because its controller sends on channel 3 will stop following. That needs a release note.
- **Tests:** `laser-show.animation.modulation-test/midi-channel-is-the-editors-channel-test`: the probe's five rows.
- **Effort** S · **Risk** Low · **Tier 1**.

**QW5 · Retrigger restarts only its own cue.** Fixes #6.
- **Steps:**
  1. The handler uses the domain and entity the event already carries (`modulator-event-base`).
  2. A cue's effect restarts that cue's run, through its intent: a NEW `:restart` id on the intent, which show time applies once per id, as it does `:seek` (`animation/show_time.clj:161-181`).
  3. An effects-grid cell has no run, so its button is hidden or says "Restart all".
  4. The tooltip says which one it is.
- **Owner question:** ★ restart the cue the editor belongs to; or keep the transport restart and label it so.
- **Trace:** the restart reaches show time through app state, as every request does; show time's runtime stays the clock's alone (`show_time.clj:71-80`).
- **Files:** `events/handlers/modulator.clj` (02), `animation/show_time.clj`, `animation/cue_timing.clj`, `views/components/modulator_param_control.clj` (01).
- **Tests:**
  - `laser-show.events.modulator-handlers-test/retrigger-restarts-only-its-cue-test`: two cues at 2 beats and a show at beat 8. After one Retrigger, only the editor's cue is at 0.
  - `laser-show.ui-test.modulator-editor-test/retrigger-leaves-other-cues-test`.
- **Effort** S · **Risk** Low · **Tier 0** (one handler with a repro), once the question is answered.

**QW6 · Spatial keyframes keep an effect's choice parameters.** Fixes #7.
- **Steps:** `create-spatial-keyframe-params` wraps only the keys whose values are numbers in every keyframe. The other keys pass through, taken from the first keyframe (`effects.clj:212-232`).
- **Files:** `animation/effects.clj`.
- **Tests:**
  - `laser-show.animation.effects-test/spatial-keyframes-keep-choice-params-test`: the probe's Trace Fade (Seconds, Reverse) under identical keyframes gives the same frames as without keyframes.
  - `laser-show.animation.effects-test/spatial-keyframe-with-a-non-number-skips-only-that-key-test`.
- **Contact sheet:** that Trace Fade cue, before and after.
- **Effort** S · **Risk** Low · **Tier 0**.

**QW7 · Close RGB headroom, and decide what Intensity above 1 does.** Fixes #8.
- **Steps:**
  1. Record "no headroom" in `animation/types.clj`'s docstring, and in the old overview's row 16 the next time someone edits it.
  2. Ask whether Intensity above 1 keeps the hue or stops at 1.0. ★ Keep the hue: once the amount passes 1, scale by `min(amount, 1 / the brightest channel)`. Either answer keeps QW1's cap.
- **Files:** `animation/types.clj`; `animation/effects/intensity.clj` and `effects/color.clj` (Color Filter) if ★.
- **Tests:** `laser-show.animation.effects.intensity-test/intensity-above-one-keeps-the-hue-test` (orange stays at 30°), if ★.
- **Contact sheet:** if ★.
- **Effort** S · **Risk** Low (existing Intensity > 1 cells look different) · **Tier 1**.

**QW8 · Docstrings, dead code, schema.** Fixes #15, #18, and #10's docstrings once the owner says which behaviour is right.
- **Steps:**
  - Fix the docstrings and comments at `effects.clj:488-489` and `:205`, `modulators.clj:17-18`, `modulation.clj:193-194`, and `services/frame_service.clj:151-154` and `:504`.
  - Delete `animation/modulation_diagnostics.clj` and the `:input` evaluator.
  - Use one boolean type.
  - Either drop `:timing` from `register-effect!`'s `:pre`, or read it.
  - Warn once per unknown effect id.
  - Give `safety_test.clj`'s `check-zones!` a `SAFETY_FUZZ_SEED(S)` override and `test-support.walk/shrink`, leaving the default seed and count as they are.
- **Files:** the ones named above, plus `test/laser_show/animation/safety_test.clj`.
- **Tests:** `laser-show.animation.effects-test/unknown-effect-id-warns-once-test`. The existing suites stay green.
- **Effort** S · **Risk** Low · **Tier 0**.

### Medium refactors

**MR1 · Colour maths without tuples.** Fixes #11.
- **Steps:** write primitive conversions that take r, g and b and return the new point, with no `[h s v]` or `[r g b]` vectors and no boxing through `mod`. Do Hue Shift, Saturation and Set Hue first (`effects/color.clj`), then Oklab. Keep `colors/normalized->hsv` and `hsv->normalized` for callers off the hot path.
- **Files:** `animation/colors.clj`, `animation/effects/color.clj`, `test/laser_show/perf/scorecard.edn`.
- **Tests:**
  - `laser-show.animation.colors-test/primitive-hsv-matches-the-tuple-functions-test`: random colours, within 1e-12 (the prototype matched to 0.0).
  - The scorecard: lower chain-4fx's baseline in the same commit, to about 1.32 MB EA off. That number is *unverified* until counted; the prototype counted 1,004,706 with cut A as well.
  - `registry-property-test`, unchanged.
- **Contact sheet:** a cue with Hue Shift, before and after (it should be identical).
- **Effort** M · **Risk** Low · **Tier 0** (a speed claim, quoted from the scorecard before and after, plus the EA-on probe).

**MR2 · The calibration chain on the engine thread.** Fixes #3. Build it with QW3, which touches the same files.
- **Steps:**
  1. Add a scorecard metric, `:calibration`: the default chain on 1,000 points. Record its baseline first, in 06's test file.
  2. Identity Corner Pin and identity Curves build no transducer.
  3. Cache LUTs by their control points, as `double-array`s, in a bounded cache in `effects/curves.clj`. The animation folder allows caches.
  4. Corner Pin resolves static corners once a frame instead of at every point.
- **Expected:** the default chain falls to about the cost of copying the frame, 6 KB EA off (`alloc_breakdown.clj`'s `into` row). *Unverified.*
- **Files:** `animation/effects/calibration.clj`, `animation/effects/curves.clj`, `animation/effects/shape.clj`, `test/laser_show/perf/scorecard_test.clj`, `test/laser_show/perf/scorecard.edn`.
- **Tests:**
  - `laser-show.perf.scorecard-test/allocation-scorecard-test`, with the `:calibration` metric.
  - `laser-show.animation.effects.calibration-test/lut-is-built-once-per-curve-test`.
  - `laser-show.backend.multi-engine-test`, unchanged.
- **Contact sheet:** the `:calibrated` stage, before and after (it should be identical).
- **Effort** M · **Risk** Low · **Tier 1**.

**MR3 · A per-item preset frame cache.** Fixes #13.
- **Steps:**
  1. The show clock keeps `{item-id [preset-id params frame]}` in a NEW key, `:preset-frames`, in `show-time/!runtime`.
  2. `render-preset-instance` (`services/frame_service.clj:203-210`) reuses an item's frame while its params are `identical?`.
  3. The cache is never keyed by preset and params alone, because of compose's `identical?` rule (#13).
- **State placement:** a runtime cache in `show-time/!runtime`, written only by the show clock thread, never saved or undone, and pruned each tick to the items that tick rendered.
- **Files:** `services/frame_service.clj` (04), `services/show_clock.clj`, `animation/show_time.clj`.
- **Tests:**
  - `laser-show.services.frame-service-test/two-items-drawing-the-same-circle-stay-two-pictures-test`: compose still splits a laser between them.
  - `laser-show.services.frame-service-test/a-preset-frame-is-reused-while-its-params-are-unchanged-test`.
  - The scorecard's `:tick`, lowered by about 1.4 MB EA off. *Unverified.*
- **Contact sheet:** a split-laser cue whose two items draw the same circle, before and after.
- **Effort** M · **Risk** Med (identity semantics) · **Tier 1**.

**MR4 · Resolvers without varargs or boxing.** Fixes #12. Do it with MR1, not instead of it.
- **Steps:**
  1. Make constant resolvers fixed-arity fns (`effects.clj:518`, `:534`).
  2. Have `update-point-rgb` clamp primitives with `Math/clamp`, as `update-point-xy` already does (`animation/types.clj:116-117`).
  3. Make Corner Pin and Trace Fade box their coordinates once per point, not once per resolver call.
  4. Lower the scorecard baselines in the same commit (the prototype counted −64 KB for chain-1fx), and say in the commit that EA on showed no change.
- **Files:** `animation/effects.clj`, `animation/types.clj`, `animation/effects/shape.clj`, `animation/effects/intensity.clj`, `test/laser_show/perf/scorecard.edn`.
- **Tests:** the scorecard; `registry-property-test`, unchanged.
- **Effort** S · **Risk** Low · **Tier 0**.

**MR5 · Say what time a clip and the effects grid run on.** Fixes #9 and #10.
- **Steps:**
  1. The owner decides two things:
     - **(a) a clip's seconds.** ★ The run's real milliseconds since the clip started, integrated as a grid cue's are; a seek sets them from the beats at that moment's tempo.
     - **(b) the effects grid.** ★ The global clock, as now, with the docstrings fixed (QW8). The alternative is the show's own tempo, for shows that lock one.
  2. Build (a) in `timeline/playback.clj:41-60` together with, or after, PR-T's `:timeline/offset`, which changes the same function.
- **Files:** `timeline/playback.clj`, `services/frame_service.clj` (its docstrings).
- **Tests:**
  - `laser-show.timeline.playback-test/clip-seconds-survive-a-tempo-change-test`: the probe's Decay stays at 0.60.
  - `laser-show.services.frame-service-test/effects-grid-follows-the-global-clock-test`.
- **Contact sheet:** a timeline with a seconds-unit Decay in a clip, before and after.
- **Effort** M · **Risk** Med (seconds-unit modulators in clips play differently) · **Tier 1**, coordinated with performance-recording.

**MR6 · Once-mode from a cell's switch-on.** Fixes #14.
- **Steps:**
  1. Add a NEW pulse source, `:fx-cell`: switching a cell on stamps a press for that cell in `[:playback :pulses]`, as `:cue` presses are.
  2. A modulator with Restart on "This cell" counts from that press.
- **Compatibility:** old files never hold the new value. An old app reading a new file treats it as "no press yet" (`animation/pulses.clj:136-154`).
- **Files:** `animation/pulses.clj`, `animation/modulators.clj:34-39`, `events/handlers/effects.clj`.
- **Tests:**
  - `laser-show.animation.pulses-test/cell-switch-on-restarts-its-once-modulators-test`.
  - `laser-show.events.effects-handlers-test/switching-a-cell-on-stamps-its-pulse-test`.
- **Effort** M · **Risk** Low · **Tier 1**.

### Larger efforts

**LE1 · Low-allocation per-point execution** (the old review's LE1, measured again). Fixes the rest of #12.
- After MR1 and MR4, the four-effect chain is about 1.0 MB EA off: about 250 B a point per effect, nearly all of it the new point vector and its boxed values.
- Only a point kernel removes that: a `double[5]` scratch per point, with one vector made at the end of the chain.
- Do it only if an EA-on profile of a busy show (`docs/PROFILING.md`) says the effect chain still dominates.
- **Files:** `animation/types.clj`, `animation/effects.clj`, `animation/effects/*.clj`, `animation/colors.clj`, `animation/modulator_evaluators.clj`.
- **Tests:** `registry-property-test` and `effects-coverage-test`, unchanged; the scorecard.
- **Effort** L · **Risk** Med · **Tier 1** (an internal contract between effects; no saved files).

**LE2 · Corner Pin as a homography.** Fixes #17.
- This is **tier 2**: it moves every point inside the calibrations saved in the rig file (`state/rig_file.clj:30`). It opens with "Must files made before this change still work?" ★ Yes: a `:mode :bilinear` kept for old pins, and new pins projective.
- Prove it headless first (a diagonal stays straight), then look at it on a real projector (§5).
- **Files:** `animation/effects/shape.clj`, `state/migration.clj`.
- **Tests:**
  - `laser-show.animation.effects.shape-test/projective-pin-keeps-lines-straight-test`.
  - An old-rig fixture with an idempotent migration test.
- **Effort** M · **Risk** Med · **Tier 2**.

**LE3 · An effect preset loader** (the old review's MR7). A pure `list-presets` and `instantiate` with a `:format-version`, then a browser in the views. No current plan asks for it, so park it until a UX plan does.
- **Files:** NEW `animation/effect_presets.clj`, and the views.
- **Tests:** NEW `laser-show.animation.effect-presets-test/instantiate-gives-fresh-ids-test`.
- **Effort** M · **Risk** Low · **Tier 1**.

## 4. Suggested order of work and dependencies

This follows `.agents/skills/next-plan/SKILL.md` § 3: safety and data loss first, then correctness bugs with evidence, then UX, then performance with evidence, then polish. Nothing here is a safety or data-loss bug: the Master at 0, BLACKOUT and the safety stage all hold (#1).

1. **QW1, the Master last** (#1). High, verified, and the operator's main control. It unblocks performance-recording P2. It needs one answer (reading order, ★).
2. **QW2, the step guard** (#4): one value can take the whole show out.
3. **QW3 with MR2, identity calibration** (#2, #3): every projector, every frame. They touch the same files and share a contact sheet.
4. **QW4, the MIDI channel** (#5), and **QW6, the spatial choice params** (#7): small and independent of each other.
5. **QW5, Retrigger** (#6): UX, and it needs the semantics answered.
6. **MR1, the colour maths** (#11), then **MR4** (#12) and **MR3, the preset cache** (#13): performance, with counts.
7. **QW7, MR5 and MR6** (#8, #9, #10, #14): the decisions come first.
8. **QW8, the cleanup** (#15, #16, #18), then LE1–LE3 if they're wanted.

Dependencies on the other areas:
- **Output pipeline (04):** QW1 and MR3 change `services/frame_service.clj`, and MR2 changes what `backend/multi_engine.clj:104-120` runs. QW3 changes what every projector sends. Agree one owner for edits to `frame_service.clj`.
- **Events / state (02):** QW2's report handler, and whether project load and paste should check values (`state/persistent.clj`, `events/helpers.clj:178-235`). QW5's handler (`events/handlers/modulator.clj:237-247`).
- **Input / triggers (05):** QW4 and the store's MIDI channel base (`input/midi.clj:94`, `events/handlers/input_mapper.clj:45`).
- **Views / UI (01):** QW1's hint on the Effects tab, QW5's button text, and QW7's Intensity label if it changes.
- **Testing / build / tooling (06):** MR2's `:calibration` scorecard metric, QW8's safety seed override, and the EA-on caveat for speed claims (cut A).
- **Performance recording** (`performance-recording/plan`, Proposed):
  - QW1 answers its F-1, and should land before its P2.
  - MR5 and its PR-T both change `timeline/playback.clj:41-60`, so build MR5 with or after PR-T's offset.
  - QW2, and its R1 and P1, all touch `show-time/step`. QW2 is small, so land it first.
  - Its dead keys are confirmed: `items-by-track` (`timeline/model.clj:178`) is called by nothing, and `[:timing :quantization]` and `[:playback :cue-queue]` appear only in `state/domains.clj:50` and `:71`.

Plan hygiene found on the way (reported, not fixed):
- `plans/2026-11-07-improvement-review/03-animation-effects.md@e842569c` has no Status line, so `plans_check` doesn't list it. §2.0 records where each of its items stands.
- `plans/2026-11-19-zones/00-overview.md@e842569c` and `01-model-and-routing-spec.md` start their Status with "Built" (✗). In next-plan's words they are Hardware-only (H1 step 3).
- The old overview's row 17 ("Benchmark harness: Open") is now the scorecard (`02109ff4`), less the engines' chain (MR2).

Candidate plans:

| # | Plan, in one line | Findings | Tier | Effort | Headless | Needs |
|---|---|---|---|---|---|---|
| 1 | The Master runs last; grid cells chain in reading order | 1 | 1 | S | yes | owner: reading order ★; 04 for `frame_service.clj` |
| 2 | A malformed cue can't stop the show clock | 4, 16 | 1 | S | yes | — |
| 3 | Identity calibration is the identity and costs nothing: curves interpolate, LUTs are cached, the identity builds nothing, a `:calibration` scorecard metric | 2, 3 | 1 | M | yes | 06 for the metric |
| 4 | The MIDI CC modulator's channel is the editor's | 5 | 1 | S | yes | 05 |
| 5 | Retrigger restarts only its own cue | 6 | 0 | S | yes | owner: semantics ★; 01, 02 |
| 6 | Spatial keyframes keep choice parameters | 7 | 0 | S | yes | — |
| 7 | Colour maths without tuples; resolvers without varargs | 11, 12 | 0 | M | yes | — |
| 8 | A per-item preset frame cache | 13 | 1 | M | yes | 04 |
| 9 | No RGB headroom; Intensity above 1 keeps its hue | 8 | 1 | S | yes | owner |
| 10 | What time clips and the effects grid run on | 9, 10 | 1 | M | yes | owner; performance-recording PR-T |
| 11 | Once-mode from a cell's switch-on | 14 | 1 | M | yes | owner |
| 12 | Cleanup: docstrings, dead code, schema, a safety seed override | 15, 18 | 0 | S | yes | — |
| 13 | Corner Pin as a homography | 17 | 2 | M | the maths yes; the look no | owner; a projector |

## 5. Needs hardware or a display

None of H1–H12 covers these. Each is checked headless first.
- **QW3 on a laser:** on a 16-bit IDN DAC, fade slowly to black with the Master, before and after the change. The last steps should fade, not stop at 1/255. This could be added to H1 step 1.
- **LE2:** pin a keystoned projector to a screen. Do the test pattern's diagonals bow with today's Corner Pin, and by how much?
- **Garbage and frame pacing:** with four projectors and a busy effects grid, does today's garbage show as fps dips on the status lines? Today that is 10 MB a tick on the clock (EA off) and 440 KB a frame per projector's calibration (EA on). Run it alone on the machine, next to H1 step 1's frame timing, before and after MR1–MR3.
