# Space-time modulation: waves that travel along a shape, Reveal, knobs on a modulator's settings, a delay per laser

**Status:** In progress: S1–S4 landed (S1 `f206ddb9`, S2 `347ec31a`, S3 `8876005e`, S4 `b2778f0b`, deslop `ebc57bf6`); S5 approved and unblocked, S6 and S7 proposed (2026-12-30)   **Last verified against:** 475e97221 for S5 to S7 (§1.8 on), 5ad5a88d for the rest
**Depends on:** none (target-steps P1, which S5 followed, is on master: `3ef376a3`)   **Supersedes:** none   **Related findings:** beyond-gaps BG-4 (`plans/2026-12-15-beyond-gaps/00-overview.md`); live-performance-ux research 01 ideas 6–7 ("spread across lasers", `plans/2026-11-21-live-performance-ux/research/01-laser-and-lighting-software.md@5257d6b5:225-231`); `2026-12-30-beyond-tutorials` A1, B1, B4, B6

Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or `plans/`. **NEW** marks what doesn't exist. The contract is [`01-contract.md`](01-contract.md).

## Start here

**Answered (owner, 2026-12-15):** "let's implement each of these": every ★ is taken. 

**The gap (BG-4).** A parameter follows time (Sine, Sawtooth …) or a point's place on the shape (Point Index, Position X/Y, Radial, Angle), never both. So nothing travels along a shape except two special cases (§1.3). A modulator's own settings are plain numbers, so no knob widens or speeds up a parameter that already moves. No item can play on each laser a little later than on the one before (BEYOND's MultiEffect). And only a straight line can be drawn on, with X Scale.

**What this plan builds, cheapest first:**
- **S1, Reveal.** A NEW effect that shows only part of the drawn path: Start, End and Offset along it. Put End on a Sawtooth and the shape draws itself on. Put Offset on one and a dash runs round it. Any modulator drives it today; nothing else changes.
- **S2, Spread.** The seven waves that have a Phase get two NEW settings: **Spread** (how many cycles the wave is shifted across the shape) and **Across** (Points, X, Y, Radius, Angle). With Spread 1 across Points, a Sine on Translate Y is a wave running along a line. Spatial keyframes get **Moves** (Still, Forward, Back), so a drawn profile scrolls along the shape.
- **S3, knobs on a modulator's settings.** Min, Max, Phase and Spread can each follow a MIDI CC, an OSC value or a Fader. A knob then sets how far a modulated parameter swings, where the wave sits, or how wide it spreads.
- **S4, a cue Speed** (Q6 ★): a grid cue's own clock runs 0.25× to 4×, set by a number or a knob. This is "how fast", and it stays smooth while you turn the knob.
- **S5, Laser delay** (Q7 ★): a preset or group item plays on each laser it reaches a set number of beats after the one before.
- **S6, Laser delay on an effect in an effects cell** (Q9, NEW 2026-12-30): one cell makes its move ripple over whatever plays.
- **S7, a HIT ripples too** (Q10, NEW 2026-12-30): what follows a press is delayed per laser as well.

**Already reproducible (this narrows the gap):**
- A **hue chase along a path** works today. Set Hue's Hue follows Point Index 0–360 (`animation/effects/color.clj:81-103`, `animation/modulator_evaluators.clj:232-246`), then Hue Shift follows a Sawtooth (`color.clj:13-35`): the rainbow rotates along the path.
- An **intensity chase** exists as Trace Fade (Comet): a head and tail running along point order over time (`animation/effects/intensity.clj:58-125`).
- What has no recipe: waves of brightness, position or size along a shape, a white band or a colour other than a hue rotation moving along it, drawn keyframe profiles that move, write-on on any shape but a straight line, and a per-laser offset without one copy of the item per laser.

**Tier 2:** new keys in a saved show's cues (effect params, modulator configs, an item key, a cue key) and a new effect id. No wire, driver, add-on or safety-stage change. No migration (AGENTS.md § No Users Yet). If file-format-versions has landed when a phase starts, follow its rule for added keys.

**Landed:** S1 Reveal f206ddb9; S2 Spread, Across and Moves 347ec31a; S3 knobs 8876005e; S4 cue Speed b2778f0b; deslop ebc57bf6. As built, with the deviations (draw-on needs a Sawtooth's Min 1 and Max 0; Moves isn't filled on open, it reads as Still): [`as-built-s1-s4.md`](as-built-s1-s4.md).

**Next is** S5. The owner approved it on 2026-12-15 (Q7 ★) and it still holds, so nothing is left to decide for it. Q9 to Q12 (§11) are about what comes after. Build it after `timeline-panel/integration` lands, which changes `services/offline_render.clj` and `services/editor_picture.clj`. Read §1.8, then §7.6. The Speed knob in an export, once listed here, is done.

**How many inputs a ripple takes** (four lasers, one moving item in the cue; hovering is free, a typed value with its Enter is one):

| | BEYOND | Here today | After S5 | After S6 |
|---|---|---|---|---|
| A1, this cue, while it plays | 2 | 25 to 31 | **3**: Alt-click the cell, click Laser delay, type | 3 |
| B1, a move that ripples over any cue | 4, with the effect made and open | 25 to 31 for every cue | 3 for every cue | **2**, with the effect made and open; then 1 press for any cue |

A cue with several items takes one more click to pick the item. To ripple them together, group them first and set the group.

**What the redesign of 2026-12-30 changed in S5**, each for a fault found in the old text:
1. The preset and chain memos landed after the plan. They keep one entry a slot a tick, so a second render would miss them. Each render gets its own slots (§4).
2. Lasers now pick their pictures from one shared fan-out (`compose/cue-pictures`), so that is where a laser's own render is chosen, not in `projector-frame`.
3. **A Reroute would have killed the ripple.** It moves pictures after the render, so an item on Left rerouted to Right reached no laser the old rule had counted. The order is now counted where the picture lands.
4. The Master preview would have shown the first laser only, so setting a delay would have looked like it did nothing. It now shows every laser's version together. The other panes a new project opens with (Left, Right, Center) keep showing the picture with no delay, so set a pane to each laser to see the row.

## 1. Current behaviour (file:line at 113fbdec)

### 1.1 A parameter follows time or a place, not both
- An effect builds one resolver per parameter per frame with `make-param-resolver` (`animation/effects.clj:418-439`):
  - a number, or a modulator that isn't per point, becomes a `ConstantNumber` (`:363-375`), evaluated once for the frame at its time (`mod/resolve-param`, `animation/modulation.clj:129-146`);
  - a per-point modulator becomes a compiled `(fn ^double [x y idx])` (`mod/compile-per-point-modulator`, `modulation.clj:152-168`), which gets the point and the point count but **no time**;
  - `effects/at` (`effects.clj:383-400`) calls either one unboxed.
- Per point means a type registered with a compiler (`modulators.clj:126-131`; `reg/per-point?`, `animation/modulator_registry.clj:87-91`; `mod/config-requires-per-point?`, `modulation.clj:66-73`). The compilers are `compile-pos-x`, `compile-pos-y`, `compile-radial`, `compile-point-index`, `compile-angle` and `compile-unified-keyframe-param` (`modulator_evaluators.clj:202-344`, the map at `:346-354`). Their contract is `(fn [config point-count])`. None reads time.
- The waves read time only: `eval-sine`, `eval-triangle`, `eval-sawtooth`, `eval-square` and the ease evaluators (`modulator_evaluators.clj:75-102`) take their phase from `calculate-wave-phase` and its siblings (`:18-73`), which read `time/calculate-loop-phase` (`animation/time.clj:96-104`). A point in the context is ignored.
- Per-point evaluators used without a point read `:min` (`at-point`, `modulator_evaluators.clj:356-361`).

### 1.2 Spatial keyframes have the same split
- A keyframe animation has one `:driver`: `:time` or a spatial one (`:point-index :pos-x :pos-y :radial`) (`animation/keyframes.clj:19-36`, `spatial-driver?` `:58-61`).
- A spatial one reads only the point (`calculate-spatial-position`, `:75-95`; `get-keyframe-position`, `:97-103`). Its `:period`, `:time-unit` and `:loop-mode` are unused.
- The effect turns it into one `:unified-keyframe-param` per key (`create-spatial-keyframe-params`, `effects.clj:164-180`), compiled per point without time (`compile-unified-keyframe-param`, `modulator_evaluators.clj:272-344`; the interpreter `eval-unified-keyframe-param`, `:180-194`).

### 1.3 What travels today
- Trace Fade (Comet) reads both time and point order inside the effect itself (`intensity.clj:66-114`): a fixed head-and-tail shape, intensity only.
- Hue rotation, as in the Start here recipe. It works because hue is a circle: shifting every point's hue by the same amount moves the pattern. Brightness and position have no such wrap.

### 1.4 A modulator's settings are numbers
- The settings are rows in `modulators.clj`: `min-max` (`:34-36`), `timed` (period, unit, mode, periods: `:38-43`), `phase` (`:45`), `wave-params` (`:47`), `square-params` (`:49-50`).
- The evaluators read each with `(double …)`. `with-defaults` fills missing ones (`modulation.clj:106-110`). The editor draws each `:float` as a slider and a text field (`modulator-param-slider`, `views/components/modulator_param_control.clj:83-114`, in `modulator-params-editor` `:184-240`).
- Edits are `:modulator/update-param` with `:mod-param-key` (`events/handlers/modulator.clj:132-141`), found through `field-target` (`:54-63`).
- The only speed control is the BPM. `advance-run` steps each cue's clock at its cue's tempo (`animation/show_time.clj:201-209`, `playback/cue-bpm` `timeline/playback.clj:14-20`, `cue-timing/update-cue-timing` `animation/cue_timing.clj:141-194`).

### 1.5 Where a frame meets a laser
- A cue renders once a tick into `{frame-key frame}` (`render-cue`, `services/show_clock.clj:39-49`; the offline copy `services/offline_render.clj:55-75`). A frame key is a target: a ref or a sorted vector of refs (`routing/targets.clj:11-31`).
- Items render with their resolved target (`render-item-tree-by-zone`, `services/frame_service.clj:167-202`; `targets/resolve-item`, `targets.clj:61-69`). Groups apply their effects to merged child frames. Then come the zone stage, the show look and the effects grid's point effects, once per distinct picture (`render-frames`, `frame_service.clj:368-435`; `apply-global-effects-once`, `:225-228`).
- Only after that does each laser pick its pictures: `compose/projector-frame` (`routing/compose.clj:178-194`) resolves each key's refs for that laser (`contributions` `:74-88`, `rig/resolve-ref-for` `routing/rig.clj:432-438`), with its half (`:L`/`:R`) and side. It runs once per laser per tick in `frame-service/laser-frames` (`frame_service.clj:464-471`).
- So **no point effect knows its laser**: one picture serves every laser its key reaches. The calibration chain runs per laser (`multi_engine.clj:67-78`), but it is the projector's own chain, and its context (`:projector-ctx`, `show_clock.clj:93`) has no laser id.
- target-steps (Ready, in flight) changes *where* a cue draws per step (`cue-fallback`, `render-frames`, `render-item-tree-by-zone`). It doesn't shift *when* anything plays on each laser. Today's workaround is one copy of the item per laser (`:auto.laser/<id>`, `rig/laser-ref` `rig.clj:68-71`), each with its own phase.

### 1.6 Write-on today
- The BEYOND converter emulates an animated window clip on a line with keyframed X Scale (proj-beyond-fb `beyond58/docs/sheets-1-keyframes.md`, cues 17 and 35). That reveals a centred line only.
- The overview's untested recipe (an Intensity gradient by Point Index, then a Threshold on a Sawtooth, `intensity.clj:10-56`) works on one colour only, and the visible part keeps the gradient.

### 1.7 What BEYOND does (proj-beyond-fb, read-only)
- Its effect lists save "multi-clock/metro shift" and clock/metro shift channel bindings (`beyond58/docs/timeline-effects.md:160-168`), and a `TlxMultiEffect` cue type exists (`cue-types.md:25`). So an effect list is evaluated per zone with a time shift, and a channel can drive the shift.
- Its key kinds include Visible Points, Trim Points and Window clip (`timeline-effects.md:224-229`), and its Create menu has "Write-Out / Path following" (`cue-types.md:80`). A MIDI profile maps a fader to Visible Points (`midi-profile-samples.md:126`).
- Waves are by far its most common effect: 4,465 in one workspace, 1,994 distinct (`laser-idn-import-probes.md`, census table). The converter has no mapping for general wave and colour effects (`laser-idn-conversion-fidelity.md:27`).
- What a `TlxWaveEffect`'s 48-byte Start, Finish, Period and Phase hold is **unverified**: the probes doc asks for a one-setting fixture first. So this plan doesn't claim BEYOND's waves spread per point.

### 1.8 Where S5 stands at HEAD (475e97221; replaces §1.5's line numbers)
- **Render:** `render-cue` (`services/show_clock.clj:47-57`) and offline `render` (`services/offline_render.clj:61-81`) call `generate-frames-by-zone` (`services/frame_service.clj:493-505`), which calls `render-frames` (`:507-575`). It works out the playing items, their targets' fallback and the target step, renders each item (`render-item-tree-by-zone`, `:298-341`), then runs the zone stage (Reroutes, `run-zone-stage` `:393`), a replayed look, and the effects grid (`apply-global-effects-once`, `:359`).
- **Memos:** `preset-memo` (`:140`) keys by cell, item, preset and params, `chain-memo` (`:192`) by cell, item and place. A slot met twice in one tick is worked out again, never shared, because `merge-pictures` treats one frame object as one picture (`routing/compose.clj:132-144`).
- **Compose:** `cue-pictures` (`compose.clj:146-152`) fans each cue's `:zone-frames` out to every laser once a tick. `frame-service/laser-frames` (`:607`), the engines and `cue-warnings` (`compose.clj:311`) all read it. `projector-frame` (`:232`) no longer resolves keys itself.
- **The clock a modulator reads:** `mod/make-context` (`animation/modulation.clj:32-43`) works `:effective-beats` out again from `:accumulated-beats` and `:phase-offset`, so a shift has to move those, as `playback/clip-timing-ctx` does (`timeline/playback.clj:52-69`).
- **Presses have a clock of their own.** `pulses/view` (`animation/pulses.clj:92`) gives each press's age, the same for every cue. Envelope, Step and Energy read only that. So does any wave that restarts on HIT, since `pulses/rebase` (`:140`) replaces the cue's beats with it. **S5 alone leaves all of these in step on every laser.** S7 is for them.
- **A setting that may be a knob:** `show-time/cue-speed` (`animation/show_time.clj:228-239`) reads a number or a knob in a range. `knob-number-control` (`views/components/modulator_param_control.clj:508`) draws one, and `handle-cue-chain-set-speed` (`events/handlers/cue_chain.clj:155-194`) edits one. Laser delay is the second user of all three.
- **An effects cell** acts on every cue alike: `global-effects` (`frame_service.clj:53-62`) flattens the lit cells into one chain, run at the global clock.

**What the tutorials report got wrong, or left out:**
- "About 26" is a little low. With the shortest way (Alt-click; copy, paste three times; right-click each item and pick its laser; then for each copy the item, its effect, the Phase field and a number) one wave costs 25. A circle, with a Phase on X and on Y, costs 31. Neither counts finding a Phase that sits behind **Numeric**.
- It works only for a move made by a wave with a Phase. A keyframed move, an abstract that turns by itself, scrolling text and an ILDA animation can't be offset at all today. S5 does all of them, since it delays the item's clock and not one setting.
- A1's 2 inputs and B1's 4 are two different BEYOND features: a shift on the cue (or a master one for every cue, `8bq1NaAyW8M` 0:00), and a shift on one effect that then works over any cue (`6kggJbbt4ds` 0:42). S5 is the first. The report calls S5 the answer to both, but the second needs S6.
- BEYOND counts lasers in the order the zones were picked. Here it is the rig's order, left to right, as Q7 says.

**B4 and B6:**
- **B4** (a move that differs per laser over whatever plays): S5 gives nothing, since it is set inside a cue. S6 gives half: a zoom or a swing that runs across the row, from one press. A mirrored pair, one side swinging the other way, stays impossible over any look. That needs an effect that acts on some lasers only, which no plan has.
- **B6** (a fader for each laser): nothing. A delay moves *when* a laser draws, never how bright it is.

## 2. Root cause

- **A modulator's value has one input.** A resolver is either a constant for the frame (time read once) or a compiled function of the point (no time). The compile contract `(fn [config point-count])` has no context to read time from, and the wave evaluators have no position term. So "phase = time − spread × place" can't be written.
- **A modulator's settings are leaves.** `with-defaults` and the evaluators take every setting as a number. Nothing resolves a setting from an input.
- **Effects run before routing.** A picture is shared by every laser its key reaches. A per-laser difference would need either a per-laser render or a stage after compose.
- **Write-on needs the path's length.** A per-point resolver sees one point at a time. Revealing by length needs the whole frame first, which only a buffering effect has (Scale's Smart Scale does this, `scale-around-content-xf`, `animation/effects/shape.clj:36-60` at `d2b65acf`).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| Smart Scale's buffering transducer (`scale-around-content-xf`, `effects/shape.clj:36-60` at `d2b65acf`) | Reveal's shape: collect the frame, measure, emit |
| Decimate's `in-range` read (`effects/points.clj:23-25`, `cue-timing/finite-in`) | Reveal reads Start, End and Offset finite and in range |
| `resolve-params-global` (`effects.clj:353-361`) | Reveal resolves its params once a frame |
| `calculate-wave-phase`, `calculate-sawtooth-phase`, `calculate-square-phase`, `ease-progress` (`modulator_evaluators.clj:18-73`) | The base phase of a spread wave, unchanged, once a frame |
| `time/oscillate` (`time.clj:13-25`) | The value at each point's phase |
| The position math in `compile-pos-x` … `compile-angle` (`modulator_evaluators.clj:202-260`) and `kf/calculate-spatial-position` (`keyframes.clj:75-95`) | One NEW shared `position` fn for Across and for the interpreter, so compiled equals interpreted |
| `mod/compile-per-point-modulator`'s bound wrapper (`modulation.clj:152-168`) and `mod/bounded` (`:93-98`) | A spread wave stays inside its parameter's range, per point |
| `pulses/rebase` on `:restart-on` (`modulation.clj:112-127`) | The same rebase before a spread wave's base phase |
| `kf/calculate-time-position` (`keyframes.clj:63-73`), `kf/filled` (`:44-56`) | Moves' time offset; a saved animation without `:moves` opens Still |
| `:keyframe/update-setting` (`events/handlers/keyframe.clj:105-110`, `:289-292`) | Writes `:moves` as it writes `:period` |
| `:modulator/toggle`, `:set-type`, `:update-param` and `field-target` (`events/handlers/modulator.clj:23-141`) | S3's knob edits: the same events with NEW `:mod-field` |
| `modulator-param-slider`, `modulator-choices` (`modulator_param_control.clj:39-47`, `:83-114`) | The ∿ on a setting's row; the knob's type choices, filtered to External |
| `advance-run` (`show_time.clj:201-209`) | S4 scales the cue's tempo there, so its clock integrates the speed |
| `rig/resolve-ref` (`rig.clj:460-464`), routing `:outputs` `:index` (`:434-458`), `targets/resolve-item` and `inherited` (`targets.clj:108-127`) | S5: the lasers an item reaches, in rig order |
| `run-zone-stage` (`frame_service.clj:393`) | S5: run on one key to learn where a Reroute sends it |
| `compose/fan-out` and `cue-pictures` (`compose.clj:100-152`) | S5: a laser takes its pictures from its own render |
| `cue-speed`, `knob-number-control`, the Speed handler (§1.8) | S5: the same number-or-knob, with its range and default passed in |
| `playback/clip-timing-ctx` (`timeline/playback.clj:52-69`) | The pattern for a moved clock with an unmoved window |
| `pulses/with-any` (`pulses.clj:83`) | S7: `:any` made again from delayed presses |
| `effects_pin_test` (`test/laser_show/animation/effects_pin_test.clj:152`), `rig-shows-test` golden (`test/laser_show/routing/rig_shows_test.clj:102`) | The pins: no Spread, no knob and no delay render exactly as today |

## 4. Changes per namespace

### S1, Reveal
- `laser-show.animation.effects.shape` (`effects/shape.clj`): NEW private `reveal-xf` and its registration, `:id :reveal`, `:category :shape`, params Start, End, Offset and Along (§7.1). A buffering transducer: it measures the drawn length of the frame (or of each stroke), then blanks what lies outside the window and moves the one point at each cut along its own segment. No new namespace: shape.clj grows by about 90 lines to about 320.
- `README.md:108`: Reveal joins the Shape list.

### S2, Spread and Moves
- `laser-show.animation.modulators` (`modulators.clj`): NEW rows `spread` (`:spread` "Spread", float −8..8, default 0.0) and `across` (`:across` "Across", choice `[:points :x :y :radius :angle]`, default `:points`). They join `wave-params` (`:47`) and `square-params` (`:49-50`): Sine, Triangle, Sawtooth, Ease In, Ease Out, Ease In-Out, Square. Random, Decay, the presses and the per-point types don't get them (Q3). The table is refactored in place (rule 12).
- `laser-show.animation.modulator-evaluators`:
  - NEW `position ^double [across x y idx point-count]`: 0..1 by Across (§7.2). The keyframe compiler's `pos-fn` (`:284-308`) and the position compilers call it, so every place reads one definition.
  - NEW private `wave-at`: a type's value at a given phase. The seven evaluators (`:75-102`) call it with `base − spread × position` when the context has a point, else with `base`.
  - NEW `spread-compilers` `{type (fn [config point-count context] f)}` for the seven waves. Each computes the base phase once from the context, then returns a primitive `(fn ^double [x y idx])`.
  - `compile-unified-keyframe-param` (`:272-344`) and `eval-unified-keyframe-param` (`:180-194`) add the Moves offset (§7.3).
  - Every compiler takes the frame's base context as a third argument. The spatial ones ignore it.
- `laser-show.animation.modulators` registration loop (`:126-131`): registers `spread-compilers` into the same compiler registry. `:per-point?` stays "per point whatever its settings": it is still set from `modulator-compilers` only.
- `laser-show.animation.modulation`:
  - NEW `spreads? [config]`: an active config whose filled `:spread` is finite and not 0.
  - `config-requires-per-point?` (`:66-73`) is also true when it `spreads?`.
  - `compile-per-point-modulator` (`:152-168`) takes `[config point-count context]`, rebases on `:restart-on` as `evaluate-modulator` does (`:118-123`, moved into one NEW private fn both call), and finds a spread wave's compiler.
- `laser-show.animation.effects`: `make-param-resolver` (`:418-439`) passes the frame's base context (`base-context`, `:244-248`, a delay made once a frame) to the compile. A wave with Spread 0 still becomes a `ConstantNumber`.
- `laser-show.animation.keyframes`: NEW `:moves` in `default-config` (`:19-28`, `:still`) and in `setting-valid?` (`:30-36`, `#{:still :forward :back}`). NEW `moving-position ^double [config context position]`: the wrapped position for a spatial driver that moves; `get-keyframe-position` (`:97-103`) uses it.
- `laser-show.views.components.modulator-param-control`: Spread and Across render as their types already do, with no new component. Across hides while Spread is 0.
- `laser-show.views.components.visual-editors.keyframe-modulator-panel`: `spatial-driver-settings-row` (`:205`) gains Moves (`#keyframe-moves`) and shows Period and Unit while Moves isn't Still, sending `:keyframe/update-setting` with `:setting-key :moves`.
- `README.md:113`: one sentence: waves can spread along the shape.

### S3, knobs on a modulator's settings
- `laser-show.animation.modulators`: NEW `:knob? true` on Min and Max (a new `knob-min-max` row, used by the waves, the pulses and the per-point types), on Phase (`:45`) and on Spread. MIDI CC, OSC and Fader keep the plain `min-max`, because a knob doesn't scale a knob.
- `laser-show.animation.modulation`:
  - NEW `knob? [v]`: a modulator config whose type is `:external` (MIDI CC, OSC, Fader).
  - NEW `with-knobs [config context]`: config with each knob field resolved to its number. A deeper or non-external config in a field reads as that field's registry default. It returns config itself (`identical?`) when no field is a map.
  - `evaluate-modulator` (`:112-127`) and `compile-per-point-modulator` call it after `with-defaults`. `resolve-param`'s static midpoint (`:137-146`) reads a knob field's static value (`reg/get-static-value`, `modulator_registry.clj:120-131`).
- `laser-show.animation.effects`: `make-param-resolver` resolves knobs once a frame, before it picks constant or compiled. `nan-param` (`:214-220`) looks one level into a knob.
- `laser-show.events.handlers.modulator`:
  - `field-target` (`:54-63`) with NEW `:mod-field k` returns the knob config at that field, and `write-param` (`:69-71`) writes it back into its owner.
  - `handle-toggle` (`:23-44`) with `:mod-field` turns the field into a default MIDI CC knob over the field's range, or back into a number (the knob's static value). Its midpoint read uses `reg/get-static-value`, so a knob field never throws.
  - `selectable-type?` (`:73-78`) allows only `:external` types under `:mod-field`.
- `laser-show.views.components.modulator-param-control`: `modulator-param-slider` (`:83-114`) shows a ∿ toggle on a `:knob?` row (`#mod-knob-<param>-<field>`). With it on, the row becomes the knob's type (MIDI CC, OSC, Fader) and its own fields, edited by the same rows with `:mod-field`.

### S4, cue Speed (Q6 ★ C)
- `laser-show.animation.show-time`: `advance-run` (`:201-209`) multiplies the tempo it passes to `update-cue-timing` by the grid cue's speed, read through NEW `cue-speed [chain input-values]` (finite, 0.25..4, 1.0 when absent; a knob through `mod/with-knobs`' resolver). A timeline cue ignores it. `step` (`:453-479`) passes `(:input-values inputs)` to `advance`.
- `laser-show.services.show-clock`: the tick's inputs to `show-time/step` (`:197-210`) carry `:input-values`.
- `laser-show.events.handlers.cue-chain`: NEW `:cue-chain/set-speed` (beside `set-target`, `:117-121`).
- `laser-show.views.dialogs.cue-chain-editor`: a Speed field in the cue's footer (`#cue-speed`), with S3's ∿ for a knob.

### S5, Laser delay on an item (Q7 ★ A)
- `laser-show.animation.modulation` (existing): NEW `number-or-knob ^double [v input-values lo hi default]`, taken out of `show-time/cue-speed`, which then calls it. No behaviour change for Speed.
- `laser-show.routing.zone-remap` `routing-ctx` (`:50-56`): also carries `:routing`, which the order needs.
- `laser-show.routing.rig`: NEW `lasers-of [routing target]` → the lasers a target reaches, each once, by `:index` (one excluded from All has none, and comes last in the routing's order).
- `laser-show.services.frame-service`:
  - `render-frames` (`:507-575`) splits in two. NEW private `cue-setup` holds what doesn't depend on the laser: playing items, track targets, fallback, target step, stage effects. NEW private `draw [setup shifts]` is the rest. The step is worked out once, so no laser can be on another step.
  - NEW private `laser-shifts [setup]` → `{pid {item-id beats}}`, nil when no playing item has a delay. An item's lasers are those its target reaches **after** the Reroutes: `run-zone-stage` on that one key gives the landing key. A group's are those of all its playing children. The k-th laser gets k × delay, never more than the beats the item has played, so lasers still waiting share one render; a negative delay counts from the last.
  - NEW `cue-frames [cue-chain timing-ctx render-ctx]` → `{:zone-frames f}`, plus `:late [{:pids #{pid …} :zone-frames f} …]` when a delay is on. `:zone-frames` is the render with no shift, always. Each distinct set of shifts renders once more, for the lasers that have it. `generate-frames-by-zone` stays as the render with no shift.
  - `render-item-tree-by-zone` (`:298`) moves the clock of a delayed item, or group, by its shift after its `active-at?` check. NEW private `laser-shifted [timing-ctx beats]`: beats and ms (`:accumulated-ms` and `:time-ms`) less the shift, held at 0; `:phase-offset` 0; `:window-beats` as it was. A delay inside a delayed group adds to it.
  - Each late render's memo slots take the place of its set of shifts in the list beside the cell, so its shapes and still chains are kept from tick to tick and no frame object is shared between slots.
  - `preview-data` (`:618`): `:points`, the Master view, joins every render's frames. A group's pane keeps the render with no shift. A laser's pane already shows what that laser draws.
- `laser-show.routing.compose`:
  - `cue-pictures` (`:146`): for each `:late` entry, its lasers' pictures come from a fan-out of its own frames. **A laser with nothing in its own render gets nothing**, never the first laser's picture.
  - `cue-warnings` (`:311`): the heaviest item is read from the worst laser's own render.
- `laser-show.services.show-clock` `render-cue` and `laser-show.services.offline-render` `render`: merge `cue-frames` into the cue's map. `record-render!` (`show_clock.clj:74`) counts the late frames' points too.
- `laser-show.events.handlers.cue-chain`: NEW `:cue-chain/set-item-laser-delay`. The Speed helpers (`:155-182`) take their range and default as arguments and serve both.
- `laser-show.views.dialogs.cue-chain-editor` `middle-section` (`:122-187`): `knob-number-control` beside the item's target chip, for a preset and for a group: "Laser delay" (`#item-laser-delay`), in beats. `knob-number-control` gains a tooltip: "Each laser plays this item so many beats after the one before it. Below 0 starts from the last laser."
- `README.md:72` (the grid): one sentence.

### S6, Laser delay on an effect in an effects cell (Q9; after S5)
- The key goes on the **effect**, not the cell. A copy, a paste and a recorded look carry it, and a cell can hold a rippling zoom and a still colour. BEYOND keeps it there too.
- `laser-show.services.frame-service`:
  - `laser-shifts` also gives each laser its shift for each lit effect with a delay. The order is the laser's place among all enabled lasers, the same for every cue, so cues that play together ripple together.
  - `draw` splits once more, into content and grid. Lasers that differ only in the grid's effects share one content render; only the grid's chain runs again.
  - `apply-global-effects-once` (`:359`) and `apply-show-look` (`:466`) run the chain in stretches of effects with the same shift, in order, each at its own shifted clock. No delay means one stretch, as today. Masters stay last (`faders/masters-last`).
- `laser-show.events.handlers.chain.params`: NEW `:chain/set-laser-delay`, addressed by the effect's own id, as `:chain/set-clamp-after` is (`chain/core.clj:122`).
- `laser-show.views.dialogs.effect-chain-editor` `parameter-editor` (`:37-58`): the same control above the effect's parameters (`#effect-laser-delay`). Not shown for a Reroute, nor in the cue editor, where the item's own delay does it.

### S7, a HIT ripples (Q10; after S5, before or after S6)
- `laser-show.animation.pulses`: NEW `delayed [view beats ms-per-beat]`: the presses as a laser `beats` behind sees them. A press younger than that hasn't come yet, so the one before it (from `:recent`) counts as the newest, and `:count` drops by as many. `:any` is made again.
- `laser-shifted` in frame-service passes `:pulses` through it. Nothing else changes.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| a Reveal instance `{:effect-id :reveal :params {:start :end :offset :along}}` in any chain (NEW id) | document, with its chain | the existing chain events (`:cue-chain/add-effect-from-bank`, `:chain/update-param` …) | yes, as any effect |
| a wave config's `:spread`, `:across` (NEW) | document, inside its param | `:modulator/update-param` (`modulator.clj:132`) | yes |
| a keyframe animation's `:moves` (NEW) | document, on `:keyframe-modulator` | `:keyframe/update-setting` (`keyframe.clj:289`) | yes |
| a knob field: `:min`, `:max`, `:phase` or `:spread` holding an External config (NEW shape) | document, inside its param | `:modulator/toggle`, `:set-type`, `:update-param` with `:mod-field` | yes ("Toggle Modulation", `history.clj:219`; the others as today) |
| a grid cue's `:speed`, a number or a knob (NEW) | document, on `[:chains :cue-chains [col row]]` | `:cue-chain/set-speed` | yes, "Change Cue Speed" |
| an item's `:laser-delay`, beats, a number or a knob (NEW, S5) | document, on the item | `:cue-chain/set-item-laser-delay` | yes, "Change Laser Delay" |
| an effect's `:laser-delay` in an effects cell, the same (NEW, S6) | document, on the effect instance | `:chain/set-laser-delay` | yes, "Change Laser Delay" |
| a rendered cue's `:late [{:pids :zone-frames}]` (NEW, S5) | runtime: the tick snapshot, 60 Hz | the show clock thread (`render-cue`), offline render | no |

Nothing here is UI state. The editors read the params through the subscriptions they already use (`subs/modulator-descriptors`, the chain subs).

## 6. Events and effects

| Event / effect | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:modulator/update-param` with `:mod-param-key :spread`/`:across` | exists (`modulator.clj:132-141`) | `modulator-param-slider`, the choice row (`modulator_param_control.clj:83-131`) | yes |
| `:keyframe/update-setting {:setting-key :moves}` | exists (`keyframe.clj:289-292`) | `spatial-driver-settings-row` (`keyframe_modulator_panel.clj:205`) | yes |
| `:modulator/toggle`, `:set-type`, `:update-param` with NEW `:mod-field k` | exist, extended | the knob row of `modulator-param-slider` | yes; `{}` for a field that isn't `:knob?` or a type that isn't External |
| `:cue-chain/set-speed {:col :row :value}` | NEW | the cue footer's Speed field | yes; reads finite, clamps 0.25..4 |
| `:cue-chain/set-item-laser-delay {:col :row :item-id}` with `:text`, or the knob keys Speed's event has | NEW (S5) | the item's Laser delay field | yes; reads finite, clamps −4..4, 0 removes the key; `{}` for an item that is gone |
| `:chain/set-laser-delay {:domain :effect-chains :entity-key :effect-instance-id}`, the same | NEW (S6) | the effect's Laser delay field | yes; the same rules |

No new effect keys. The show lock already blocks every `:modulator/*` event (`events/show_lock.clj:50-51`). The two new cue-chain events join `blocked-events` (`show_lock.clj:15-48`, beside `:cue-chain/set-item-target` at `:38`) and `event-descriptions` (`history.clj:205-230`). `history-labels-name-real-events-test` (`test/laser_show/events/history_handlers_test.clj:319`) and `blocked-events-name-real-events-test` (`test/laser_show/events/show_lock_test.clj:285`) hold that.

At HEAD those are `show_lock.clj:20-59` (Speed at `:40`) and `history.clj:225-227`. The show lock refuses S5's event, as it refuses Speed. It doesn't refuse S6's, since other edits of an effect stay free under the lock. Turning a knob that a delay follows is playing, not editing, and is never refused.

## 7. Data examples and invariants

### 7.1 Reveal
The line `L5` is five lit white points at x = −1, −0.5, 0, 0.5, 1 (y 0). Its drawn length is 2.0. A point's colour lights the segment that arrives at it, as joins assume (`animation/frames.clj:12-27`).

| Params | Out (x, lit or dark) |
|---|---|
| defaults (Start 0, End 1, Offset 0) | `L5` itself (`identical?`) |
| End 0.5 | −1 ●, −0.5 ●, 0 ●, 0.5 ○, 1 ○ |
| End 0.6 | −1 ●, −0.5 ●, 0 ●, **0.2** ●, 1 ○ (the cut point moves along its segment) |
| Start 0.3 | −1 ○, **−0.4** ○, 0 ●, 0.5 ●, 1 ● (the dark point before the first lit one moves to the cut) |
| Start 0, End 0.5, Offset 0.75 | −1 ●, −0.5 ●, 0 ○, 0.5 ○, 1 ● (the window wraps) |
| End 0.5, Along Each stroke, on two such lines joined | each line lit to its middle |
| a Beam Fan (only zero-length segments), End 0.5 | the first half of its lit points, by order |
| End `##NaN`, Start `"x"` | End 1.0, Start 0.0: the frame as it is |

Invariants: the point count never changes. No point dark in the input is lit in the output. A lit point that stays visible keeps its position, except the one moved along its own segment at a cut. Start ≥ End shows nothing. A gap shorter than one segment is drawn whole. With no drawn length, it counts lit points (Q1).

### 7.2 Spread (S2)
`{:type :sine :min 0.0 :max 1.0 :period 1.0 :spread 1.0 :across :points}`, five points.

| At | Values by point |
|---|---|
| beat 0.0 | 1.0, 0.5, 0.0, 0.5, 1.0 |
| beat 0.25 | 0.5, 1.0, 0.5, 0.0, 0.5 (the peak moved one point forward) |
| `:spread 0.0`, beat 0.0 | a `ConstantNumber` 1.0, as today |
| `:spread 0.5 :across :x`, points at x −1, 0, 1, beat 0 | 1.0, 0.5, 0.0 |
| read without a point (`resolve-params-global`) | as Spread 0: position 0 |
| `:loop-mode :once`, past its periods | each point holds its own final phase: a still wave |

The phase at a point is `base − spread × position`. Position by Across: Points `idx / max(1, n − 1)`, X `(x + 1) / 2`, Y `(y + 1) / 2`, Radius `min(1, √(x² + y²) / √2)`, Angle `atan2(y, x)` turned to 0..1. Invariants: Spread 0 or absent renders bit for bit as today (`effects_pin.edn`). An integer Spread across Points is seamless on a closed shape whose last point repeats its first. The compiled value equals the interpreted one at every point (`registry_property_test`). Every value stays in its parameter's range (`mod/bounded`).

### 7.3 Moves (S2)
A spatial animation on Points with Period 4 beats and `:moves :forward` reads position `fmod(p − t, 1)`, where `t = kf/calculate-time-position` (0..1 of the period). At beat 1, a point at p = 0.5 reads the profile at 0.25. `:back` uses `p + t`. `:still` is today's `p`. A moving profile wraps, so it re-enters at the start.

### 7.4 Knobs (S3)
```clojure
{:type :sine :min 0.0 :period 1.0
 :max {:type :midi :channel 1 :cc 21 :min 0.0 :max 2.0}}
```

| Input | Result |
|---|---|
| CC 21 at 0.25 | Max 0.5: the sine swings 0..0.5 |
| CC 21 at 1.0 | Max 2.0, then bounded to its parameter's range |
| the outer config off (`:active? false`, no `:value`) | the midpoint of Min and the knob's static value (1.0): 0.5 |
| a field holding `{:type :point-index …}` or a knob inside a knob (a hand-edited file) | that field's registry default |
| `:phase` on Fader 2 (Morph) | the wave slides as the fader moves: an added offset, so it never jumps |

Invariants: depth 1. Knobs resolve once a frame, never per point. A config with no knob field resolves as today, with no allocation added (scorecard `:chain-1fx`).

### 7.5 Cue Speed (S4)
`:speed 2.0`: the cue's beats and its seconds both advance two for every one of the global clock's. `:speed {:type :midi :cc 22 :min 0.25 :max 4.0}` at 0.5 gives 2.125. Turning it changes how fast the beats advance from that tick on, so nothing jumps. A timeline cue keeps its tempo. `##NaN` gives 1.0. A cue sped up drifts off the beat and stays off it at 1.0 until it is retriggered or the tempo is tapped (`cue-timing/align-cue-timing-phase`, `cue_timing.clj:103-110`).

### 7.6 Laser delay (S5)
The three-laser fixture rig: L1, L2, L3 in All; under Left, L1 whole and L2, the split middle, with its left half. A circle under a Rotation on a 4-beat sine, `:laser-delay 1.0`.

| Case | What each laser draws |
|---|---|
| cue beat 2.0, item on All | L1 at beat 2.0, L2 at 1.0, L3 at 0.0 |
| cue beat 0.5 | L1 0.5, L2 and L3 at 0.0: they stand still until their turn, and share one render |
| `:laser-delay −1.0`, beat 2.0 | L3 at 2.0, L2 1.0, L1 0.0 |
| item on Left | L1 at 2.0 whole, L2 at 1.0 on its left half (the keys don't change) |
| item on Left, a Reroute from Left to Right, beat 2.0 | L2 at 2.0 on its right half, L3 at 1.0, L1 nothing |
| a second item on All with no delay | the same on every laser |
| the cue on target steps Left/Right | every laser is on the cue's own step; the order starts again within each step's lasers |
| steps that light one laser each (Chase) | no ripple: each is the first of one |
| a group with 1.0 holding an item with 0.5, both on All, beat 4.0 | L1 at 4.0, L2 at 2.5, L3 at 1.0 |
| the cue at Speed 2 | the delay is in the cue's own beats, so it takes half the time |
| L2 switched off | L1 first, L3 second: no gap |
| `##NaN`, `"x"`, `{:type :sine}` | no delay |
| no item delayed | one render, no `:late`: as today |

Invariants: a delay changes when an item plays, never where. A laser only ever draws pictures whose key reaches it in this tick's routing. A laser whose own render is empty is dark. `:zone-frames` is what the cue would draw with no delay. Lasers with the same shifts share a render.

### 7.7 Laser delay on an effect (S6)
Two effects cells are on: a Scale on a 4-beat sine with `:laser-delay 1.0`, and a Hue Shift with none. Two cues play: one on All, one on Even (L2).

| Global beat 6.0 | Scale read at | Hue Shift read at |
|---|---|---|
| L1 | 6.0 | 6.0 |
| L2, both cues | 5.0 | 6.0 |
| L3 | 4.0 | 6.0 |

Each cue's content renders once. The Master cell stays last, after any delayed effect.

### 7.8 Presses, delayed (S7)
HIT pressed at beats 10 and 12, now 12.5: `{:hit {:count 2 :beats 0.5 :recent [0.5 2.5]}}`.

| Laser's delay | It sees |
|---|---|
| 0 | the view itself (`identical?`) |
| 0.25 | count 2, age 0.25 |
| 1.0 | count 1, age 1.5: the second HIT hasn't reached it |
| 3.0 | no HIT yet |

A key held for longer than the delay is held on every laser, and each lets go in its turn. When a newer press hides an older one's release, the older one counts as a tap.

## 8. Tests (named test vars and fixtures)

Pins first (rule 12 b): `laser-show.animation.effects-pin-test/effects-as-recorded-test` (`:152`) holds every effect with no Spread or knob, and `laser-show.routing.rig-shows-test/rig-shows-route-as-recorded-test` (`:92`) holds every cue with no delay. Both must pass before and after each phase.

**S1**
- `laser-show.animation.effects.shape-test` (NEW vars): `reveal-cuts-a-line-at-start-and-end-test` (the §7.1 rows on `L5`), `reveal-offset-wraps-round-the-path-test`, `reveal-along-each-stroke-test`, `reveal-of-dots-counts-points-test`, `reveal-at-its-defaults-is-the-frame-test`, `reveal-never-lights-a-dark-point-test`, `reveal-reads-bad-numbers-as-defaults-test`.
- `laser-show.animation.effects-coverage-test/all-expected-effects-registered-test` (`:81`) gains `:reveal`; `every-param-changes-output-test` (`:91`) covers its four params.
- `effects-as-recorded-test`: Reveal's rows recorded in the commit that adds it.
- `laser-show.animation.registry-property-test/every-effect-keeps-its-output-in-range-test` (`:335`), `every-chain-keeps-its-output-in-range-test` (`:353`): Reveal is checked as `:kept`, with no exemption.
- `laser-show.services.open-sweep-test/every-saved-number-made-bad-keeps-the-clock-running-test` (`:165`): `base-state`'s cue `[0 1]` gains a Reveal.
- Scorecard: NEW metric `:reveal` (a 1,000-point circle, End 0.5), counted in the commit that adds it.

**S2**
- `laser-show.animation.modulation-test` (NEW): `spread-sine-travels-along-the-points-test` (§7.2), `spread-zero-is-a-constant-test`, `spread-across-each-place-test`, `spread-once-holds-each-points-phase-test`, `spread-without-a-point-reads-position-zero-test`, `spreadable-waves-have-compilers-test`. Changed: `config-requires-per-point-test` (`:196`) gains spread rows; `per-point-modulators-are-the-compiled-ones-test` (`:128`) still holds.
- `laser-show.animation.keyframes-test` (NEW): `moving-profile-scrolls-along-the-shape-test`, `moves-back-scrolls-the-other-way-test`; `filled-replaces-settings-no-edit-makes-test` (`:36`) covers `:moves`.
- `registry-property-test`: `every-modulator-stays-in-its-range-test` (`:385`) draws Spread and Across, gives a point to a wave that `spreads?` as it does to a per-point type, and `modulator-problem`'s compiled-equals-interpreted check (`:235-237`) passes the frame context to the compile. `every-modulated-parameter-stays-in-its-declared-range-test` (`:344`) unchanged.
- UI: `laser-show.ui-test.modulator-editor-test` NEW `spread-and-across-show-for-waves-test`; NEW `moves-shows-for-a-spatial-driver-test`.
- Scorecard: NEW `:chain-spread` (the circle through Intensity and Translate Y, each on a spread sine).

**S3**
- `laser-show.events.modulator-handlers-test` (NEW): `toggle-a-field-knob-test`, `a-field-knob-takes-only-external-types-test`, `update-a-field-knobs-cc-test`, `toggle-off-keeps-the-knobs-value-test`, `a-plain-field-refuses-a-knob-test`.
- `modulation-test` (NEW): `a-knob-sets-a-sines-max-test`, `knobs-resolve-once-a-frame-test`, `a-deeper-or-per-point-knob-reads-the-default-test`, `an-off-modulator-with-a-knob-has-a-static-value-test`.
- `laser-show.animation.effects-test` NEW `nan-inside-a-knob-is-reported-test`.
- `registry-property-test`: `random-modulator` gives a `:knob?` field an External config one time in four, `configs-in` includes them for the input values, and `value-range` reads resolved fields.
- UI: `modulator-editor-test` NEW `a-knob-on-max-follows-the-cc-test` (id `#mod-knob-x-scale-max`).
- open-sweep: the fixture gains a knob field. Scorecard: NEW `:chain-knob`; `:chain-1fx` stays within its band.

**S4**
- `laser-show.animation.show-time-test` (NEW): `cue-speed-scales-its-clock-test`, `cue-speed-follows-a-knob-smoothly-test` (beats per tick step, no jump), `a-timeline-cue-ignores-speed-test`, `a-bad-speed-reads-as-one-test`.
- `laser-show.events.cue-chain-handlers-test` NEW `set-speed-clamps-and-reads-finite-test`. UI: NEW `laser-show.ui-test.cue-speed-test/speed-field-sets-the-cue-speed-test`. open-sweep fixture gains `:speed`.

**S5.** One table, and one check that each caller is connected.
- `laser-show.services.frame-service-test` NEW `laser-delay-renders-each-laser-later-test`: §7.6's rows, on what each laser composes. NEW `a-cue-without-a-delay-renders-once-test`: it counts the renders, and a delayed cue's too, one for each distinct shift. `preset-memo-returns-the-same-frame-until-params-change-test` (`:335`) gains a delayed cue: its late renders keep their shapes from tick to tick. `preview-projector-frames-are-what-the-engine-composes-test` (`:503`) gains one too, with every render in the Master view.
- `laser-show.routing.compose-test/composition-invariants-test` (`:365`): random cues carry `:late`; a laser draws only from its own entry, and only keys that reach it. NEW `a-late-laser-with-nothing-is-dark-test`: the one row that would light a laser wrongly.
- `cue-warnings-name-the-heaviest-item-test` (`:437`) gains a late laser.
- `laser-show.animation.show-time-test`: Speed's rows pass unchanged through `number-or-knob`.
- `laser-show.events.cue-chain-handlers-test/set-speed-clamps-and-reads-finite-test` (`:481`) becomes a table over both settings.
- `laser-show.services.show-clock-test` and `laser-show.services.offline-render-test`: one assertion each that a second laser is late.
- UI: `laser-show.ui-test.cue-speed-test` types a delay in the same open editor and reads it in the item. A shared control in an existing window needs no namespace of its own.
- `open-sweep-test/every-saved-number-made-bad-keeps-the-clock-running-test` (`:87`): `base-state`'s cue `[0 1]` gains `:laser-delay` as a number, and an item with it as a knob.
- `blocked-events` and the undo label: held by `routing-contract-test/named-events-are-routed-branches-test` (`:168`), which reads both lists.
- Scorecard: NEW `:tick-laser-delay` (four lasers, one delayed item). `:tick` and `:tick-stress-10` stay in their bands.

**S6**
- `frame-service-test` NEW `an-effects-cell-delay-ripples-over-every-cue-test` (§7.7, and that content renders once). `a-master-cell-runs-last-test` (`:851`) gains a delayed cell. `show-look-runs-between-the-zone-stage-and-the-grid-test` (`:819`) gains a look with a delay.
- `laser-show.events.chain-params-handlers-test`: rows for the new event. UI: one assertion that the field writes.
- open-sweep: the effects cell at `[1 3]` gains `:laser-delay`.

**S7**
- `laser-show.animation.pulses-test` NEW `delayed-view-test` (§7.8). `frame-service-test`'s S5 table gains one Envelope row and one wave that restarts on HIT.

**The walk card** (none exists; the integrator adds it to `.agents/skills/ui-walk/jobs/beyond/` as the next free number when S5 lands):
> `lasers: One, Two, Three, Four`. There are four lasers in a row. Start a look that moves, on all four. Make the same move run down the row, each laser a beat after the one before. Then make it run the other way. Do the same to a second look.

Second try: **3** inputs a look after S5, and 2 to turn it round. After S6, walk it again with "any look you start next must do it too": 1 press a look.

**Contact sheets** (`laser-show.test-support.contact-sheet/cue-sheet!`, into `debug-output/`), each named in the phase's as-built note with what changed:
- S1: `bg4-s1-starter-before.png` and `-after.png` (a starter cue, unchanged); `bg4-s1-reveal.png` (a circle with End on a Sawtooth over 4 beats, and Text "HELLO" by frame and by stroke).
- S2: `bg4-s2-wave-before.png` (a horizontal line, Translate Y on a sine) and `-after.png` (Spread 1 across Points).
- S3: `bg4-s3-knob-0.25.png` and `-0.75.png` (one cue, the CC at each value).
- S5: `bg4-s5-before.png` and `-after.png` on the three-laser fixture, `:stages [:render :sent]`: one row per laser.

**Speed.** The spread wave and the delay add work on the 60 Hz show clock thread. A spread wave costs one cosine per point per parameter. A delayed cue renders up to once per laser it reaches. Both are **unverified**. The integrator runs them, not a lane.

**S5's cost, before it lands.** An old measurement gives the size: a tick of 200 items took 8.2 ms (`plans/2026-12-19-tick-cost-review/01-render-generators.md:9`, before its fixes), so about 0.04 ms an item. By that, one delayed item on four lasers adds about 0.1 ms to a 16.7 ms tick, and on 200 lasers about 8 ms, which is too much with a second cue. The integrator times `tick!` at 4, 10, 50 and 200 lasers with four delayed cues, names the machine and its load, and records it here. If 50 lasers go over 8 ms, S5 doesn't land until items without a delay are shared between the renders.

## 9. Out of scope / alternatives considered

**Refactor, not replace (rule 12).** The modulator table, the evaluators and the compiler registry are refactored in place. The compiler contract gains a context argument. Its callers are `modulation.clj:152-168` and `registry_property_test`'s `modulator-problem`. `make-param-resolver` keeps its contract.

- **Nested modulators as the travelling wave** (a wave's Phase following Point Index). General, but a per-point config inside a field makes the compile recursive and the editor nested. Spread is two rows on the editor that exists.
- **Across: Length** (distance along the drawn path) for Spread. It needs the whole frame in the resolver. Reveal measures length inside itself, so write-on doesn't need it. Later, if waves on uneven point spacing look wrong.
- **A per-point Period knob** (Q6 A, B) and any modulator as a knob (Q5 B): see §11.
- **Per-laser copies keyed by each laser's own ref** (`:auto.laser/<id>`). Cheaper than a render per laser, but L2, which Left gives only its left half, would draw the whole picture. Rejected for `:by-laser` renders, which keep every key.
- **One delay for the whole cue, in the footer beside Speed.** The footer has no room left at the window's smallest size (S4 made Speed compact for that), and an item's delay lets one part ripple while another stays. A group gives the whole-cue version.
- **`:late` as metadata on the frames** (as `:target-step` is). No caller would change, but a map rebuilt anywhere would drop it silently.
- **A delay on the effects cell** instead of its effects (S6). A recorded look keeps effects, not cells, so it would replay in step.
- **Starting the late lasers dark, or as if they had been moving already.** The approved rule holds them at the item's first moment. Change it only if a walk or a real rig says so.
- **Effects on some lasers only** (B4's mirrored pair) and **a brightness for each laser** (B6). Neither is a delay. No plan has them.
- **Live sliders for size and position** (`2026-12-30-live-sliders`): they also add effects around `global-effects`. They stay in step on every laser. Whichever lands second keeps the Masters last.
- **The hidden ∿ and a wave's first range:** `2026-12-30-beat-motion`.
- **A per-laser stage in compose** (Q7 C).
- **Reveal drops the hidden points** (Q2 B).
- **Spread on Random and the presses** (Q3 B, C).
- **Timeline clips:** S5's field is in the grid cue editor only. A clip that carries a delay (a recorded take of a delayed cue copies its items whole) plays it. Editing it in a show needs model ops and is left out.
- **param-automation P8** (`plans/2026-12-04-param-automation/00-overview.md@a59b609a:288-309`): its NEW `param-curves/modulated-config` modulates a config's numeric `:min` and `:max`, and leaves "a config without both" alone. With S3 a knob field would silently stop its modulation. Whichever lands second makes `modulated-config` modulate a knob field's inner `:min` and `:max`. This is not a dependency.

## 10. Phases and lanes

| Phase | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| S1 Reveal | `space-time-modulation/s1` | `effects/shape.clj`, its tests, its pin row, its scorecard metric | `shape-test`, `effects-coverage-test`, `effects-pin-test`, `registry-property-test` | — |
| S2 Spread, Moves | `space-time-modulation/s2` | `modulators.clj`, `modulator_evaluators.clj`, `modulation.clj`, `keyframes.clj`, `effects.clj` `make-param-resolver`, the two editors | `modulation-test`, `keyframes-test`, `registry-property-test`, `effects-pin-test`, `ui-test.modulator-editor-test` | S1 (or beside it) |
| S3 Knobs | `space-time-modulation/s3` | the same modulation files, `events/handlers/modulator.clj`, `modulator_param_control.clj` | `modulator-handlers-test`, `modulation-test`, `registry-property-test`, `ui-test.modulator-editor-test` | S2 |
| S4 Speed | `space-time-modulation/s4` | `show_time.clj` `advance-run`/`step`, `show_clock.clj` inputs, `cue_chain.clj`, the cue footer | `show-time-test`, `cue-chain-handlers-test`, `ui-test.cue-speed-test` | S3 |
| S5 Laser delay | `space-time-modulation/s5` | `frame_service.clj` (`render-frames`, `render-item-tree-by-zone`, `preview-data`), `compose.clj` `cue-pictures` and `cue-warnings`, `rig.clj` `lasers-of`, `show_clock.clj` `render-cue`, `offline_render.clj` `render`, the Speed handler and control, the item field | `frame-service-test`, `compose-test`, `rig-shows-test`, `show-time-test`, `cue-chain-handlers-test`, `ui-test.cue-speed-test` | `timeline-panel/integration` |
| S6 on an effect | `space-time-modulation/s6` | `frame_service.clj` (the grid part), the chain params handler, `effect_chain_editor.clj` | `frame-service-test`, the chain handler tests | S5, Q9 |
| S7 a HIT ripples | `space-time-modulation/s7` | `pulses.clj` `delayed`, `laser-shifted` | `pulses-test`, `frame-service-test` | S5, Q10 |

S1 and S2 can run as two lanes. S2 to S4 share the modulation files, so one agent runs them in order. S5, S6 and S7 share `frame_service.clj`, so one agent runs them in order. Each lane that adds a scorecard metric names its helper uniquely, since `scorecard_test.clj`'s `count-metrics` takes one row from each.

## 11. Questions for the owner

- **Q1 · How Reveal measures the path.** On stage this decides whether a shape draws on at an even speed. ★ **A: by drawn length.** The pen moves at the same speed everywhere, even where a preset or an ILDA file has dense points or corner dwell. It costs one extra pass over the frame. A frame of dots only (Beam Fan) counts points. · B: by point order. Cheapest, but the drawing slows where points are dense and pauses at corners. *Blocks S1.*
- **Q2 · What happens to the hidden part.** ★ **A: it goes dark but stays in the frame.** The point count, and so the frame rate, stays the same while it draws, and the scanner keeps tracing the hidden path, dark. · B: it is removed. The visible part refreshes faster and looks brighter, but the frame rate changes as it draws, and the fit guard sees a count that changes every frame. *Blocks S1.*
- **Q3 · Which modulators get Spread.** ★ **A: the seven with a Phase** (Sine, Triangle, Sawtooth, Square, Ease In, Ease Out, Ease In-Out). · B: also Random, so each point gets its own random value (sparkle): small, but a new rule for its steps. · C: also Envelope, Step and Energy, so a HIT ripples along the shape: that needs a per-point delay, not a phase, about another phase of work. *Blocks S2.*
- **Q4 · Moving keyframes.** ★ **A: a Moves setting (Still, Forward, Back) on spatial keyframes**, using the animation's Period and Unit, which do nothing on a spatial driver today. A drawn profile then scrolls along the shape. · B: keyframes stay still, and travelling waves come from Spread only. *Blocks S2's keyframe part.*
- **Q5 · What a modulator's setting can follow.** Min, Max, Phase and Spread get ∿. ★ **A: MIDI CC, OSC or a Fader, one level deep.** One compact row per setting. · B: any modulator that isn't per point, so an LFO can drive an LFO's depth or a HIT can punch it. Same engine cost, but the modulator editor nests inside itself: about one more phase of UI. *Blocks S3.*
- **Q6 · A knob for how fast.** A wave's phase is the cue's beats ÷ Period, so turning a Period knob rescales every beat already played. · A: Period follows a knob, recomputed each frame. Cheap, but while you turn it the wave races or jumps (at beat 64, going from Period 1 to 0.9 moves it 7 cycles), then settles. · B: Period follows a knob smoothly: each parameter carries the phase it reached from tick to tick. About a phase: new state on each cue run, threaded through the render and the offline render. · ★ **C: a cue Speed** (grid cues, 0.25× to 4×, a number or a knob through S3). It's smooth because the cue's clock already adds each tick's beats. Everything in the cue speeds up together, its steps too. About half a phase. · D: none now. *Blocks S4.*
- **Q7 · An offset per laser (BEYOND's MultiEffect).** ★ **A: a Laser delay on a preset or group item.** Each laser it reaches draws it that many beats after the one before, counted in rig order among the lasers the item reaches. Negative counts from the last laser. A knob can set it (S3). The cost is that a cue with a delayed item renders once per distinct delay, up to once per laser, every tick (measured in S5). · B: "Lasers" as an Across choice on Spread, so one parameter is offset per laser and the rest of the item stays in step. Same per-laser renders, set per modulator. · C: a per-laser stage after routing: only a cue's own last effects run per laser. Cheap, but it can't delay a preset's motion or keyframes. *Blocks S5.*
- **Q8 · Names.** ★ **Reveal** (Start, End, Offset, Along: Whole frame or Each stroke), because Trim already names cutting a clip in a show. ★ **Spread** and **Across** (Points, X, Y, Radius, Angle). ★ **Moves**. ★ **Laser delay**. ★ **Speed**. · Or: Trim or Write-on; Phase spread; Travel; Time shift; Rate. *Blocks the labels only.*

**Q1 to Q8 are answered: all ★ (2026-12-15).** Open since 2026-12-30:

- **Q9 · A ripple over whatever is playing.** S5 sets the ripple inside one cue. BEYOND can also keep it in an effect, so one button makes any look zoom or swing down the row. ★ **A: build it next (S6).** An effect in an effects cell gets its own Laser delay: 2 inputs once, then one press over any cue. About a phase, after S5. · B: only in cues. Nothing more to build, but every cue is set by hand, 3 inputs each. *Blocks S6.*
- **Q10 · Should a HIT ripple too?** A flash or a jump that follows HIT, ACCENT or FLASH doesn't use the cue's own time, so after S5 it still happens on every laser at once, even with a Laser delay set. ★ **A: yes, it runs down the row like everything else in that item (S7).** Otherwise the setting seems broken on those looks. Items without a delay still hit together. About a third of a phase. · B: no, a press always lands on all lasers at once, and the field's help says so. *Blocks S7.*
- **Q11 · One slider that makes everything ripple.** BEYOND's Master tab has one, for every cue at once: 2 inputs. ★ **A: not now.** S5 is 3 inputs for a cue and can follow a fader you teach it, and S6 covers any look. Look at it again once `2026-12-30-live-sliders` has a place on screen for such sliders. · B: yes, as a slider there. About half a phase after both plans, and every playing cue is then drawn once for each laser. *Blocks nothing.*
- **Q12 · From the middle out.** Laser delay runs left to right, or right to left below 0. BEYOND teaches the mirrored kind too, where pairs move together from the middle. ★ **A: leave it out.** Two copies of the item do it: Left with −1, Right with 1, about 13 inputs. · B: add a small choice beside the field: along the row, or from the middle. About a quarter of a phase, and one more setting to read. *Blocks nothing; it can follow S5.*

Reply all ★, or name the ids you'd change.
