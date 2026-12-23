# Improvement review 2026-12-22 · 03 · Animation, effects and timeline

**Status:** Review (2026-12-22)   **Last verified against:** `853fac6b`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-03-improvement-review/03-animation-effects.md` (03 #1–#18, reconciled in § 5) and its overview's decisions 1, 13, 22–24; `plans/2026-12-19-tick-cost-review/` (01 F1, 02 F8, 05 F3)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. Scope: `animation/**` and `timeline/**`, plus the render and clock code that calls them.

**How things were checked.** *Read* is from the code. *Ran* is a one-shot headless JVM probe: no app start, no suite, nothing timed. Allocation figures are the scorecard's own baselines (`test/laser_show/perf/scorecard.edn`) or arithmetic on the code, and say which. I skimmed the editor-only parts of `recording_takes.clj` and `layout.clj` and the font tables.

## 1. Summary

The effect pipeline is in good shape. Frames are packed end to end, a chain of kernels costs about one copy of the frame (scorecard: 42,506 B for one effect over 1,000 points, 45,674 B for four), and the new `with-params` and `kernel` macros made the effects shorter without changing a bit of their output, which a golden checks. The one High is a leftover from 2026-12-03, half fixed: the Master now works with every effect the app ships, but all seven free cells of a new project's effects grid run after it, so the first colour cell a user adds ignores the intensity fader. Three Mediums follow: a clip that counts in seconds jumps when the tempo changes, a modulator's Retrigger button restarts the whole show, and two equal Text or ILDA items in one cue can lose a picture. The rest is small: a dead argument pair in every effect's signature, a duplicated context, and stale docstrings the kernel work left behind.

## 2. Findings

### 1. The Master doesn't dim effect cells added after a new project's own
**High** · *Ran* · prior 03 #1, decision 1 (no answer recorded)
- **Checked ([verify-a](verify-a.md)): confirmed, High, but narrower.** Only effects that write a colour, gain above 1 or apply a threshold escape the Master; Hue Shift and Intensity 0.5 are dimmed. Decision 1 has a recorded yes (`plans/2026-12-02-performance-recording/00-overview.md:302`), so Q1 is not blocked.
- **Where:** `services/frame_service.clj:46-51` and `:53-70` chain the lit cells in reading order. The Master sits at column 0, row 3, the start of the last row of an 8 × 4 grid.
- **What's wrong:** `563d8d8e` built the reading-order half of the old fix, not "Master-only cells last". In a new project every free cell (7 of 7, `[1 3]` to `[7 3]`) comes after the Master.
- **Probe**, default show, an orange frame (1, 0.6, 0.2), one effect put in the first free cell:

| Added at `[1 3]` | Fader 1 | Brightest channel |
|---|---|---|
| Set Color white | 25 % | **1.00** |
| Intensity 3.0 | 25 % | 0.75 |
| Color Filter × 2 | 25 % | 0.50 |
| Threshold 0.04 | 3 % | **0.00** (dark) |

- **Why it matters:** fader 1 is the operator's one dimmer. Pulled to 25 % with such a cell on, the room stays at full brightness and nothing on screen says why.
- **Tried to refute:**
  - Each of the 24 shipped cells, switched on alone, stays at or below 0.25, so the shipped show is fine.
  - At fader 0 nothing relights, because colour effects skip dark points.
  - The tap reactions also land in this row, but a pure dimming reaction commutes with the Master.
  - Moving the Master to the last cell by hand works, but nothing tells the user to.
- **Not a safety finding:** BLACKOUT, E-STOP and the safety zone don't go through this chain.
- **Fix:** in `lit-cells`' point chain, put cells that `faders/master-only?` (`vibes/faders.clj:111`) after the others.

### 2. A clip that counts in seconds jumps when the tempo changes
**Med** · *Ran* · prior 03 #9, decision 22 (no answer recorded)
- **Where:** `timeline/playback.clj:41-58`. A clip's `:time-ms` and `:accumulated-ms` are its beats × 60000 / the tempo now.
- **Worse than on 2026-12-03:** then only seconds-unit modulators read it. Now ILDA clips do in their default Timing, Frame rate (`animation/ilda.clj:358-361`), and so does Abstraction (`animation/abstraction.clj:246`).
- **Probe**, a 916-frame ILDA loop at 30 fps in a show with no locked tempo, which is how a new show starts:

| Clip's beat | at 120 BPM | at 120.1 | at 128 |
|---|---|---|---|
| 40 | frame 600 | 599 | 562 |
| 56 | frame 840 | 839 | 787 |

- **Why it matters:** a tap from 120 to 128 throws the animation back by 38 frames at beat 40, more the longer the clip has run. A followed tempo (Link, MIDI Clock) can step it at every small correction. The same item in a grid cue doesn't jump: there the clock adds real milliseconds.
- **Limits:** a show with a locked tempo is unaffected, and so is one on timecode or CDJ sync, which needs a lock.
- **No test covers it:** `playback_test.clj` checks one tempo at a time.

### 3. A modulator's Retrigger button restarts the whole show
**Med** · *Read* · prior 03 #6, decision 13 (no answer recorded)
- **Where:** `events/handlers/modulator.clj:177-180` drops the event's domain, entity and effect and dispatches `:transport/retrigger`. That resets the global clock and every run (`animation/show_time.clj`, `apply-request` `:restart`).
- **The button says otherwise:** its label is "Reset modulator phase" (`views/components/modulator_param_control.clj:259-266`).
- **Why it matters:** someone tuning one wave during a show sends every grid cue and a hand-played show back to beat 0.
- **Nothing pins it:** no test names `:modulator/retrigger`.

### 4. Two equal Text or ILDA items in one cue can lose a picture
**Med** · *Ran* for Text, *Read* for ILDA · new
- **The rule:** `routing/compose.clj:132-146` treats two `identical?` frames as one picture and merges their halves, a whole one winning. So no two items may share a frame object. `frame_service.clj:141-146` promises this ("no two slots share a frame").
- **What breaks it:** the memo covers only `:generator` presets (`:167`). Still text comes from a cache keyed by its params alone (`animation/text.clj:194`), and an ILDA frame from the file store (`animation/ilda.clj`, `frame`). Two equal items get the same object.
- **Probe**, one laser, two equal items, one to everyone and one to the left half:

| Preset | Points drawn |
|---|---|
| Circle | 132: both pictures |
| Text "HI" | 62: **the left-half one is gone** |

- **Why it matters:** the output is wrong with no error. It is narrow: same cue, equal params, no effect on either item (an effect makes a new frame), and targets that overlap on a laser.
- **Why no test saw it:** `preset-memo-never-shares-a-frame-between-slots-test` covers `:generator` presets, and tick-cost 01 F1, which named the hazard, noted that Text caches itself but not that its cache breaks the rule.

### 5. `time-ms` and `bpm` are passed through every effect and read by none
**Low** (structure) · *Ran* · new
- **Where:** every registered factory takes `[time-ms bpm params ctx]`, and so do `with-params`, `make-param-resolver` and `resolve-params-global` (`animation/effects.clj:591-599`, `:647-668`, `:679-688`).
- **Nothing reads them:** they only reach `mod/make-context`. No modulator, keyframe or effect reads `:bpm` or `:time-ms` from a modulation context.
- **Probe:** every registered modulator type, in both time units and both loop modes, gives the same value with them set and with them nil. The clip generators read `:time-ms` from the timing context, a different map.
- **Side effect:** `frame_service.clj:521` puts the cue's `:bpm` on the effects grid's context, which also changes nothing (prior 03 #10).
- **Why it matters:** a new effect's author must carry two values that look meaningful, and the new macros repeat them at 12 call sites.

### 6. The modulation context is built by two near-copies, each with its own per-thread cache
**Low** (structure) · *Ran* · new, from `f398a33e`
- **Where:** `make-context` and `make-base-context` (`animation/modulation.clj:28-61`), and `mod-context`, `base-context` and two `ThreadLocal` caches (`animation/effects.clj:274-315`).
- **The second isn't needed:** the compilers already get the point count as an argument. The seven spreading waves, with a knob on Phase, and a scrolling, moving keyframe animation compiled to the same values from either context (8 configs × 5 points).
- **Cost of keeping both:** about 40 lines, eight entries in the `or`-default baseline, and an extra context whenever neighbouring items differ in point count.

### 7. A spreading wave boxes a number at every point
**Low** (performance) · *Read*, signature *Ran* · new
- **Where:** `animation/time.clj:13-17`. `oscillate` has no `^double` return hint, so its compiled interface returns an Object (`IFn$DDDOO`). `modulator_evaluators.clj:94-96` calls it at each point for Sine, Triangle and Sawtooth.
- **Size, by arithmetic:** 24 B a point a wave, about 48 KB of the scorecard's `:chain-spread` (141,626 B, two waves over 1,000 points, against 45,674 B for a chain of four plain effects). I didn't trace the rest of the gap.
- **Unverified** as a gain until the scorecard is run.

### 8. The eight older shapes read their params raw
**Low** · *Ran* · new
- **Where:** `animation/generators.clj:25-175`. Abstract, Abstraction and Text read each number through its spec (`cue-timing/finite-in-spec`); Circle, Square, Triangle, Spiral, Star, Wave, Beam Fan and Horizontal Line use `(double x)` and `(long x)`.
- **Probe:** Circle or Square at Point Count 1 draws no usable lit point, and a `##NaN` radius draws none; neither reports anything. A count of `"7"` throws, which is caught and costs only its cue. Abstract draws its defaults or limits in all these cases.
- **By reading:** a Point Count of 10⁹ asks the show clock's thread for tens of GB.
- **Reach:** the editor keeps these numbers in range, so it takes a hand-edited file. It fails dark.

### 9. Leftovers of the kernel and per-point work
**Low** · *Read*
- **Docstrings that describe deleted code:** `modulator_registry.clj:174-178` (`get-compiler`: "use interpreter fallback", removed in `94e61f28`), `:22-30` (`!compilers`) and `:166-168` give compilers two arguments; they take three.
- **`set-hue-kernel` computes a hue it never uses** at every lit and dark point (`effects/color.clj:70`, `_h`). Tick-cost 02 F8 asked for it to go. Colours that aren't finite may rely on it throwing, so check the bits golden when removing it.
- **`trace-fade-kernel` works out the comet's head at every point** (`effects/intensity.clj:81-82`), though Period and Tail are usually constant (02 F8, still open).
- **Two names for one type:** `:bool` in Blackout, Axis Transform, Abstraction and Text; `:boolean` in Scale and the modulators (prior 03 #15). The driver fields and the modulator editor accept only `:boolean`.
- **`mapv-same` is written three times:** `common/util.clj:186`, `timeline/automation.clj:80`, `timeline/model.clj:340` (`mapv-identical`).
- **A mis-indented require** at `animation/show_time.clj:17`.

### 10. Half the timeline code on the tick has no boxed-maths or reflection warnings
**Low** (performance) · *Read* · new
- **Where:** `timeline/model.clj`, `playback.clj`, `recording.clj`, `takes.clj`, `shows.clj` and `timecode.clj` set neither `*warn-on-reflection*` nor `:warn-on-boxed`. `replay.clj` and `automation.clj`, beside them, set both. All of these run every tick for a playing show.
- **One known repeat:** `timeline-cfg` (`playback.clj:23-26`) works out a show's end from every clip and take span on each tick when it has no fixed length (`model.clj:579-588`), though `index-replays` already keeps per-show facts while the show is unchanged.
- **Scale:** `:tick-show-plain` is 144,646 B for a 200-clip show, so this is tidying, not a problem to chase.

### 11. The chain still writes to the error log itself
**Low** (structure) · *Read* · prior 03 #15
- **Where:** `animation/effects.clj:14`, with 11 `report!`, `ok!` and `failing?` call sites. `AGENTS.md` says `animation/` has no I/O.
- **What it costs now:** `chain-run` returns facts and `replay-reports!` (`:556-568`) repeats the reports for a cached run, so a cache hit has to imitate a side effect. If the chain returned its failures, both paths would report the same way.

### Safety stage: reported only
I found nothing in `animation/safety.clj` or in the test pattern's clamps that lets light somewhere new.
- **Clamp:** `clamp-brightness` would pass a NaN through, but its caller reads the value with `finite` first (`backend/multi_engine.clj:50`).
- **Open for the owner:** a real zone is still normalized on every frame (tick-cost 05 F3(b)).
- **Would be a proposal, not a quick win:** `safety.clj` sets neither compiler warning, unlike the rest of the frame path.

### Leads that turned out sound
- **One malformed show can't stop the clock.** *Ran:* I set each of 153 distinct places in `replay-show.edn` to five wrong values (a number, text, nil, a map, a vector). Of 765 cases, the open-time clean-up refused 30, and the clock stepped through the other 735 without a throw.
- **The macros:** `kernel` rejects unknown options, evaluates each argument once and has a kondo hook. A kernel that writes a channel it didn't declare has that write undone.
- **The setup cache** misses on an edit, under automation and for the per-tick dimmer.

## 3. Proposed improvements

### Quick wins

| # | What | Steps | Files | Effort | Risk |
|---|---|---|---|---|---|
| Q1 | The Master runs last (#1) | 1. Failing test first: the four rows of #1's table, at fader 0.25 and 0.03. 2. Put `master-only?` cells after the rest in the point chain. 3. Say so in the Effects tab's line. | `services/frame_service.clj`, `views/tabs/effects.clj` | S | Low. Needs decision 1 |
| Q2 | Retrigger restarts only its own cue (#3) | 1. A restart id on the cue's intent, applied once, as `:seek` is. 2. The handler uses the entity it already gets. 3. An effects-grid cell has no run, so its button says "Restart all". | `events/handlers/modulator.clj`, `animation/show_time.clj`, `animation/cue_timing.clj`, `views/components/modulator_param_control.clj` | S | Low. Needs decision 13 |
| Q3 | No two items share a frame (#4) | 1. Extend the never-shares test to Text and ILDA. 2. In `preset-renderer`, when a timed preset's frame was already handed to another slot this tick, give a new `Frame` over the same array. Nothing is copied but the wrapper. | `services/frame_service.clj` | S | Low |
| Q4 | `^double` on `oscillate` (#7) | Add the hint; run the scorecard and lower `:chain-spread` in the same commit. | `animation/time.clj`, `scorecard.edn` | S | Low. The bits golden guards it |
| Q5 | Clear the leftovers (#9) | Docstrings, `_h`, the comet's head once a frame when constant, one boolean type, one `mapv-same`, the require. | the files in #9 | S | Low |

Q1 to Q5 change `animation/` or a frame, so each needs a contact sheet before and after. Q4 and Q5 should show no difference.

### Medium refactors
- **M1. A clip's seconds are real time (#2).** Effort M, risk Med.
  1. Test first: an ILDA clip keeps its frame when the tempo changes from 120 to 128.
  2. Keep the show run's real milliseconds and, per playing clip, the time it started; a seek or loop wrap sets the clip's time from its beats at that moment.
  3. Check the look clock (`replay/look-ctx`), which converts beats to milliseconds the same way.
  - Files: `timeline/playback.clj`, `animation/show_time.clj`, `services/frame_service.clj`, `services/offline_render.clj`. Needs decision 22.
- **M2. One smaller effect contract (#5, #6).** Effort M, risk Low: mechanical, guarded by the bits goldens.
  1. Factories become `(fn [params ctx])`, `with-params` takes `[params ctx]`, and the resolvers lose the pair.
  2. Delete `make-base-context`, `base-context` and its cache; compilers read the one modulation context.
  3. Drop the `:bpm` at `frame_service.clj:521`, and eight rows of the `or`-default baseline.
  - Files: `animation/effects.clj`, `animation/effects/*.clj`, `animation/modulation.clj`, the kondo hook, their tests.
- **M3. One reader for shape params (#8).** Effort S–M, risk Low. Read each number through its preset's spec in one place in `animation/presets.clj`, before any generator runs, and drop the readers in Abstract and Abstraction that become copies. In-range frames must stay bit for bit.
- **M4. Compiler warnings on the timeline's tick files (#10).** Effort S–M, risk Low. Turn both on, fix what they show, and keep a show's end beside its replay index.

### Larger efforts
- **L1. A chain that returns its failures (#11).** Effort M–L, risk Med. `chain-run` gives `{:out :reports}`; `frame_service` and `multi_engine` report them. The engine side runs the calibration chain inside `projector-frame`, which is a safety-stage file, so that half is a proposal for the owner.
- **L2. Port scanner tuning to `Frame` before it is wired.** Effort M, risk Low. `animation/scanner_tuning.clj:189-191` and `:271-284` turn each frame into point vectors and back. Unwired it costs nothing; as P2 of `plans/2026-12-15-scanner-tuning/` it would bring back a vector and boxed numbers a point, per laser, per frame. Add it to that plan as a step before P2.

## 4. Suggested order of work

1. **Q1**, the Master: High, one small change, one decision.
2. **Q3** and **Q2**: silent wrong output, then the misleading button.
3. **M1**: the largest visible gain for shows with ILDA clips.
4. **Q4** and **Q5**, then **M2**. Do M2 before anyone adds effects, since it changes every factory.
5. **M3**, **M4**, and L2 whenever scanner tuning moves. L1 last.

**Decisions needed from the owner** (all from the 2026-12-03 overview's table; I found no recorded answer):
1. **The Master's place.** ★ Master-only cells always run last. Or keep reading order and say on the tab that cells after the Master aren't dimmed.
2. **Retrigger in the editor.** ★ Restarts the cue it belongs to. Or keep restarting everything and relabel the button.
3. **A clip's seconds.** ★ Real time since the clip started. Or keep them tied to the tempo and say so in the inspector.

**Dependencies on the other areas:**
- **Views/UI (01):** Q1's text and Q2's button. Its finding 1 (a double-click switches the Master off) hits the same control, so ship the two together.
- **Events/state (02):** Q2's handler.
- **Output pipeline (04):** owns `frame_service.clj` and `multi_engine.clj`: Q1, Q3, M1 and L1 touch them.
- **Input (05):** none.
- **Testing (06):** Q4's scorecard line and M2's kondo hook.
- **Branch in flight:** `one-at-a-time/build` changes `cue_timing.clj` and `timeline/playback.clj`. Land it before Q2 and M1.

**Plans to update:**
- `plans/2026-12-11-shrink-followups.md`: its "whole-frame transducer helper" (05 F6) is overtaken; transducers are gone and `effects/on-points` is that helper.
- `plans/2026-12-04-frame-copying/`: phase 6 (primitive frames) reads as Future, but the packed frame built it.
- `plans/2026-12-15-scanner-tuning/`: add L2 before P2.

## 5. Earlier findings

From `plans/2026-12-03-improvement-review/03-animation-effects.md`. None regressed.

| # | Finding | Now | Evidence |
|---|---|---|---|
| 1 | The Master isn't the last dimmer | Partly fixed | Reading order since `563d8d8e`; cells after it still aren't dimmed: #1 |
| 2 | Identity RGB Curves lose levels | Fixed | `effects/calibration.clj:18-30` interpolates; identity curves build nothing |
| 3 | Default calibration allocates 440 KB a frame | Fixed | Scorecard `:calibration` 3,874 B |
| 4 | One malformed cue stops the clock | Fixed | Caught per run and per follower in `show_time.clj`; the 765-case probe above |
| 5 | MIDI CC channel off by one | Fixed | `modulator_evaluators.clj`, `eval-midi` |
| 6 | Retrigger restarts the whole show | **Open** | #3 |
| 7 | Spatial keyframes lose choice params | Fixed | `create-spatial-keyframe-params` |
| 8 | Intensity above 1 changes the hue | Open (decision 24) | *Ran:* orange (1, 0.6, 0.2) at 2.0 gives (1, 1, 0.4) |
| 9 | A clip's seconds follow the tempo | **Open, wider reach** | #2 |
| 10 | The cue tempo handed to the effects grid does nothing | Open, harmless | The value is still passed: #5. The docstrings no longer promise it |
| 11 | Hue Shift, Saturation, Set Hue build tuples | Fixed | `colors.clj`'s per-channel functions and macros |
| 12 | Resolver varargs and boxing | Fixed | `ConstantNumber`, `at`; one leftover: #7 |
| 13 | Preset frames made every tick | Fixed | `preset-memo`; its hazard remains for Text and ILDA: #4 |
| 14 | Once-mode doesn't count from a cell's switch-on | Open | `pulses/sources` has no such source |
| 15 | Dead code and stale schema | Mostly fixed | Left: the two boolean names (#9) and the error log (#11). An unknown effect now darkens its chain and is reported |
| 16 | A NaN darkens points silently | Fixed for effects | `report-nan-param!`. Shape params still say nothing: #8 |
| 17 | Corner Pin bends straight lines | Fixed | `192d6626`, a homography for a convex quad |
| 18 | Safety checks take no other seed and don't shrink | Fixed | `safety_test.clj:221-232` |

Its larger efforts: LE1 (point kernels) and LE2 (homography) are built. LE3 (an effect preset loader) is no longer relevant: the shipped effect presets are gone, and the default show's cells and the plain-EDN cue files do that job.

From the later reviews, in this area:

| Finding | Now |
|---|---|
| Tick-cost 01 F1–F3, 02 F1–F7 (memos, hoisted trig, setup cache, kernels, identity shortcuts) | Built |
| Tick-cost 02 F8 (small per-point waste) | Two items left: #9 |
| Tick-cost 05 F3(b) (normalize a real zone once) | Open, for the owner |
| Tech-debt: `timeline/model.clj` at 1,247 lines, and `recording/leaf-tracks` copying `every-track` | Open, unchanged. No new reason to split the file |
