# Audit 03: product scope and UX (PA plan @ `c41d81cb`)

Reviewer lane, read-only. Scope: what v1 automates, how it is chosen and edited, keyframes vs automation, the minimum lovable v1, phase order. Everything was read at `c41d81cb` unless it says *Ran*. Research sources: Ableton Live 12 manual ("Automation and Editing Envelopes", "Clip Envelopes"), the Bitwig user guide (Automation), Resolume support (Parameter animation, Envelopes), a REAPER automation items guide, the Pangolin BEYOND wiki and forum, and the grandMA3 Timecode help.

## Summary

The plan has the right core. One kind of `:automation` item, absolute values in show time, the curve winning over a modulator: these match Ableton's arrangement automation, Bitwig's track automation and REAPER's automation items (an envelope held in an item that is moved, copied and looped like one). It is also a real gap in laser tools. BEYOND has no per-parameter timeline curve: on its forum, the answer to "speed an effect up over 2–3 minutes" is "drive it through a channel key", and QuickShow "can't". Resolume's envelopes are clip-relative, which is what this app's keyframes already are.

The UX layer around that core has gaps that would make v1 frustrating:

1. **You can't reach the Automate button on the flagship effects.** Scale, Translate, Corner pin, Rotation, Hue, Hue shift, Set colour and OKLab hue all open in `:visual` mode by default (`shape.clj:47,127,164,196,299`, `color.clj:35,132,160,201`). They draw custom editors, not `modulator-param-control` rows. When keyframes are on, the editor also swaps in `param-controls-list`, which has no modulator rows (`effect_param_ui.clj` `param-list-type`). So a button "beside ∿ in `modulator_param_control.clj`" isn't shown for Scale · X scale, the plan's own example. **Should-fix.**
2. **The lane is too short to edit values.** Tracks are 36 px with a 3 px inset (`layout.clj:21,29`), which leaves 30 px for the whole declared range. X scale is −5..5 (`shape.clj:29-40`, not the plan's 0..4), so the useful band 0.5..2 is about 4.5 px tall. **Should-fix.**
3. **Splitting a clip drops the right half's automation.** `split-clip` deep-copies the right half with fresh ids (`model.clj:826-837`), so the curve still names `e1`, which only the left half has. The plan's partner rules cover move, duplicate, delete and quantize, not split or trim. **Should-fix.**
4. **Gesture conflicts.** Alt on a clip already starts a range (`gesture.clj` `start`), so Ableton's Alt-drag bend can't be the A3 curve gesture. Both of the app's point editors delete with right-click (`keyframe_timeline.clj`, `curve_canvas.clj`), but the plan uses Ableton's click-to-delete. **Nit / decision.**

**Recommendations:**
- Keep two engines: keyframes are Ableton's looping "unlinked clip envelope", the param curve is the arrangement lane. Converge their vocabulary, not their widgets.
- v1 automates number parameters of point effects on clips, tracks and folders, and lets you draw fader curves without recording.
- Make v1 lovable with: an Automate chooser on each device card, taller automation rows, a value readout in the parameter's units, freehand draw mode (reusing `replay/thin`), and split/trim following the clip.
- Re-split A1/A2 into vertical slices, so the owner can try drawing after the first phase.

## Staleness

These are the refs in my sections only (Start here, §3 UI rows, §7.2/7.4 examples, §9).

| Plan claim | At `c41d81cb` |
|---|---|
| "Ableton 25.2" for click-add / drag / click-remove | The live v12 page has it under "Drawing and Editing Automation › Editing Breakpoints" (25.5.x). Cite it by name. Nit. |
| x-scale "declares 0..4" (§7.1, §7.2, §7.4: `0.25` → 1.0) | Wrong. `:x-scale` is `:min -5.0 :max 5.0` (`animation/effects/shape.clj:29-40`): 0.25 → −2.5, and 1.0 is stored as 0.6. Every example table needs redoing. |
| `modulator-param-control` `:484`, `modulate-toggle` `:404-415` | Moved: `modulator_param_control.clj:359` and `:288`. Also new: `visual-editor-modulator-header` `:297` (used by the dial and strip editors) and `modulator-choice-control` `:478`. |
| `effect-parameter-editor` `:107` | Moved to `effect_parameter_editor.clj:69`. |
| `effect-card` `device_chain.clj:39` | Still true. |
| `inspector/no-light-section` `:183` | Moved to `inspector.clj:189`. The slot label is `:198`. |
| `with-partners` `model.clj:833-850` | Moved to `model.clj:706`. `:remove-effect` is `:1196`, its label `:1382`. |
| `param-slider` / `get-static-value` `parameter_controls.clj:125-131` | `static-value` is at `parameter_controls.clj:125`. True. |
| Keyframe curve names (not cited) | New since `6cc63379`: `:ease-in-out` (`interpolation.clj` `interpolation-fns`, the panel's "Ease In-Out"). The plan's A3 "curved segments" should reuse this registry (D5). |
| "There's no live value for an automated control" (implicit in §9's A3) | A precedent exists: `slider_meters.clj:39` shows a fader curve's live value from the show clock snapshot (`[:automation slot]`). There is also a Re-Enable Automation button (`perform.clj:123-132`, `:automation/re-enable`). |

## Risks

**R1, should-fix (Read): the Automate entry point misses most of the effects people will automate.** `effect_param_ui/custom-param-renderer`:
- Renders no per-parameter row in `:visual` mode for Scale/Smart size (`:scale-2d`), Translate (`:spatial-2d`) or Corner pin.
- Renders `visual-editor-modulator-header` rather than `modulator-param-control` for Rotation, Hue, Hue shift and OKLab.
- Hides modulator rows entirely when keyframes are on (`:enable-modulators? (not keyframe-enabled?)`, `effect_parameter_editor.clj`).

Threading `:automate` through every one of those paths means touching `effect_parameter_editor`, `effect_param_ui`, `custom_param_renderers` (6 editors) and the header: far more than the plan's "only the device chain passes it". Ableton and Bitwig avoid this with a chooser (Device → Parameter, with an LED on each automated parameter and "Show Automated Parameters Only"). See D3.

**R2, should-fix (Read): vertical resolution.**
- 30 px covers the full declared range: Rotation −360..360, Translate −2..2, Scale −5..5.
- §7.5's "−30 px = −30/h" is the whole range in one flick, and Shift is already "no snap" (`gesture.clj:131-139`), so there is no fine-drag modifier.
- Ableton has resizable lanes, Shift for fine resolution, and Edit Value for exact entry. Bitwig and REAPER lanes are resizable too.

Needed: a taller default row for a track holding param curves (for example `:automation-h` around 80 px), a fine modifier (the shortcut key, which a drag doesn't use today), and a hover/drag readout in the parameter's units ("X Scale 1.25", as `keyframe_timeline` and `curve_canvas` show tooltips).

**R3, should-fix (Read): split and trim break "a clip's curve follows its clip".**
- `split-clip` gives the right half fresh ids (`chains/deep-copy-item`, `model.clj:837`), so after a split the right half is unautomated.
- Trimming the clip longer leaves the curve's span short. Outside a curve's span the parameter snaps back to its static value (§7.2 row 3), unlike Ableton, where an envelope holds its last value. You get a jump at the old clip end.
- The plan needs split (cut the partner curve at the same beat and rename its `:effect` to the right half's id) and trim-follow (the curve's span tracks its clip), or a "hold last value to the clip's end" rule. Add both to §7.4's partner list and to `param-curve-follows-its-clip-test`.

**R4, should-fix (Read): one new track per Automate.** §7.4 makes a new leaf track every time. Ten clips on t1, each with Scale automated, gives ten tracks. Ableton has one lane per parameter per track. Effect ids differ per clip, so one "Scale · X scale" track under t1 can hold many clips' curves without overlap. Reuse the track just under t1 whose curves name the same `:effect-id` and `:key` when the new span is free. See Missing decisions M1.

**R5, nit (Read): gesture vocabulary.**
- Alt on a clip or track lane starts a range (`gesture.clj` `start`, the `alt?` branch). The A3 note "Alt-drag bend" collides with it.
- Ableton adds a point only by clicking *on the line*; a click off it starts a selection, and a double-click off it adds a point. The plan adds a point "anywhere on the body at the pointer's value", so a click meant to grab the item lands a point.
- Ableton also lets you drag a *segment* vertically, its most-used gesture for raising a flat section. In the plan, a body drag moves the whole item.
- Suggestion: a click within about 5 px of the line adds a point on the line, a double-click adds one at the pointer, and a drag that starts near the line is a segment move (A2 or A3). The body away from the line keeps the clip move.

**R6, should-fix (Read): Q3 leaves a slider that does nothing.** While a curve covers the playhead, dragging the parameter's slider changes nothing you can see (the curve wins). Ableton overrides and lights Re-Enable; Bitwig turns the indicator green and offers "Restore Automation Control". The plan says there's no override because "there is no live control", but the device-chain slider *is* one while the editor plays. Minimum: mark the row as driven by a curve and show the curve's value (A2). Override can stay out.

**R7, nit (Read): keyframe mode and Automate.** With keyframes on, the editor shows the *selected keyframe's* params (`effect_parameter_editor.clj` `current-params`), so the flat start value of a new curve is ambiguous. §7.4 says `get-static-value` of `:params`. Say which one, or disable Automate while keyframes are on. Curves win either way (§7.2).

**R8, nit (Read): automating a modulator's `:period` would jump its phase.** Phase is loop time ÷ period (`modulator_evaluators.clj:26-27` → `time/calculate-loop-phase`). That is the right reason to keep modulator fields out of v1, and the plan should say so. Automating a modulator's `:min`/`:max` has no such problem (D1).

## Decisions

### D1: What is automatable in v1

**Options:**
- (a) **Plan:** `:float`/`:int` parameters with a range, on point effects of clips, tracks and folders.
- (b) (a) plus `:bool`/`:choice` as steps.
- (c) (a) plus modulator fields (a sine's `:min`/`:max`, or `:period`).
- (d) (a) plus zone-stage effects.
- (e) (a) plus faders, master, dimmer and BPM.
- (f) (a) plus FX items' effects.
- (g) **Missed by the plan:** (a) plus preset (generator) params of a clip (`preset_param_editor`, the inspector's `preset-param-rows`).

**Pros / cons:**
- **(a)** covers 32 float and 2 int params. Ranges are declared, so 0..1 storage works, and it reuses `in-declared-ranges`. That is most of what a show wants: scale, rotate, translate, hue, intensity, threshold, tail length.
- **(b)** has little to automate. Point-effect bools and choices are Blackout `:enabled` (which a BLACKOUT item already does better), Scale/Smart size `:uniform?` (UI-only: `scale-xf` never reads it), Trace fade's time unit, shape and direction, and calibration's mirror flags. The one `:modulatable? :choice` path (`choice-at`, `effects.clj:563`) serves zone-stage effects only. Ableton does draw switches as a discrete axis, but here the cost (a step-mode render and a discrete-axis drawing) buys almost nothing.
- **(c)** `:min`/`:max` gives a way to deepen a wave over a build (Ableton's clip Modulation mode, roughly), which lighting users ask for. `:period` jumps the phase (R8) unless phase is integrated, which is a modulator rewrite. Either needs a third key in `:param` (`:field`).
- **(d)** is the safety stage: it needs the owner's yes. Keep it out.
- **(e)** Faders 1 and 2 already have curves (`replay/fader-slots`, fader 1 doubles as the dimmer). What's missing is *drawing one from scratch*: today only a recording pass makes them (`replay/automation-items`). An `:add-automation` with `:slot` is a few lines and makes the "dimmer over the show" case work without a recording pass. BPM is the show's locked tempo (`model.clj:146-149`, `:set-tempo` `:1230`). A tempo curve would warp the beat↔time map that everything is timed by, a different feature.
- **(f)** Their ids are copies of a grid cell's, so they aren't unique. Agree: out.
- **(g)** "Circle radius over the song" is natural and Ableton-like (instrument parameters). But preset params aren't modulatable today (plain `param-controls`), and per-frame changing generator params may defeat frame caching (*unverified*).

**Recommendation:** (a), plus (e)'s drawn fader curves in A2; (c)'s `:min`/`:max` and (g) as named Future items. That is the surface people expect, at near-zero extra cost, and the plan's shape already holds a fader curve.

### D2: Keep keyframes and automation as two systems, or converge

**Options:**
- (a) **Plan:** two separate systems.
- (b) Keyframes become clip envelopes: `:loop-mode :once` with `:period` = the clip's length.
- (c) Per-parameter envelopes stored on the effect instance (`:envelopes {k [[beat v mode]…]}`), read at the clip's own beat, which replaces the item model.
- (d) Two engines with a shared vocabulary: per-segment curve names from `interpolation-fns`, the same point-editing conventions, and a "Convert ∿/keyframes to curve" bake later.

**Pros / cons:**
- **(a)** maps one-to-one onto Ableton: keyframes are a looping, clip-relative "unlinked clip envelope" (the Ableton manual's "Clip envelopes as LFOs"), and a param curve is the arrangement lane. Resolume's envelopes are also the keyframe kind. No shared code.
- **(b)** Cheap, because clip-effect time is already clip-local (`playback/clip-timing-ctx`, `playback.clj:52-74`: "once-mode modulators measure their progress from the clip's own beat 0"). But keyframes snapshot *every* parameter (`kf/eval-keyframe` interpolates the whole `:params`), the panel is a 1-D marker strip with no value axis (`keyframe_timeline.clj`), the period spinner stops at 64 beats (`keyframe_modulator_panel.clj:239`), and it can't serve track effects over a whole show. It doesn't meet "pick a parameter, draw it".
- **(c)** Follows its clip for free: move, duplicate, split (the own-time offset continues) and copy all just work. It removes the partner rule, the `:to-track` special case and the remove-effect cascade, and needs no replay index. But the curve is no longer an item on the canvas, so drawing it needs a new row kind or a detail-panel envelope editor (Ableton's Clip View Envelopes tab), and recorded fader curves stay items. That makes two edit surfaces, and it reuses less of PR-P's machinery.
- **(d)** Costs about 0 lines in A1 (reserve a keyword third element) and teaches the user one set of curve names ("Ease In-Out" means the same everywhere). Bake (sample `eval-keyframe` or a modulator over a range, then `replay/thin`) is about 30 lines when it comes. Widget reuse is *not* worth it: `keyframe_timeline` has no value axis; `curve_canvas` is a square 0..1 transfer-curve canvas on `ci/interactive-canvas`, while the timeline canvas runs its own gesture machine (`gesture.clj`).

**Recommendation:** (d). Keep the plan's item model, but state the keyframe and arrangement-curve split in the doc, share the segment vocabulary, and list (c) in §9's alternatives with its real costs. The plan's current one-line dismissal undersells how much partner logic (c) removes.

### D3: How you pick the parameter

**Options:**
- (a) **Plan:** an Automate button beside ∿ in each number row.
- (b) An "Automate ▾" menu-button in each device card's header (`device_chain.clj` `effect-card`) listing the effect's number params, with a dot on each automated one (Ableton's Device/Control chooser and LEDs).
- (c) Right-click a parameter → "Automate" (Resolume's cog, Ableton's context menu).
- (d) Clicking a parameter in an "automation mode" shows its lane (Ableton's A key, Bitwig's "joker lane").

**Pros / cons:**
- **(a)** Discoverable where it works, but misses the visual-mode and keyframe paths (R1). Covering them touches about 9 view sites.
- **(b)** One site, about 30–40 lines. Works for every renderer, mode and keyframe state, and is where Ableton puts it. One click further from the slider.
- **(c)** The same coverage problem as (a), and there are no context menus on those controls today.
- **(d)** The most Ableton-like, but needs a global mode and a "last touched parameter" that every control reports: large.

**Recommendation:** (b) in A2, with the lit or dotted state also on the rows that are `modulator-param-control` (a cheap add). It's the only option that reaches Scale's X scale in its default view.

### D4: Where a curve lives (Q1) and how it's sized

**Options:**
- (a) **Plan:** a new track per Automate, just under the owner's track.
- (b) Reuse one track per (owner track, effect id, parameter) when its span is free.
- (c) Derived sub-rows folded under the owner's track, like take rows (`layout/rows` already derives `:take` rows at `:take-h 30`).

**Pros / cons:**
- **(a)** Simplest. But the track list grows, the curve track doesn't move when its owner track is reordered, and a curve can be left behind by a `:to-track` clip move (§7.4).
- **(b)** About 15 lines more in `:add-automation`; a lane per parameter, as in Ableton.
- **(c)** The closest to Ableton, and it folds away. But it needs a saved or derived "lanes of t1" and a new row kind, and it meets takes and comps (the plan's own reason to defer).

**Recommendation:** (b) now, plus a taller row for a track whose items are all param curves (R2). Leave (c) as Future, as the plan does.

### D5: The minimum lovable v1

**Candidate features:**
- Breakpoint add, move and delete (the plan's).
- A value readout.
- Draw mode.
- Curved segments.
- The live value shown on the slider.
- Automation shapes (LFO stamps).
- Edit Value.
- Simplify.

**Pros / cons:**
- **Breakpoints and value readout** (readout about 30 lines, from the tooltip pattern in `keyframe_timeline.clj` `draw-position-tooltip`): without the readout you can't hit a value in a 30–80 px lane.
- **Draw mode:** freehand is cheap here. Sample the pointer along the drag, `replay/thin` (already Ramer–Douglas–Peucker, `replay.clj:392`), one `:set-automation-points` op, plus a toolbar toggle and the B key: about 60–80 lines. Ableton's grid-wide steps can come later.
- **Curved segments:** named modes from `interpolation-fns` (Linear, Ease In, Ease Out, Ease In-Out, Step), picked from the clip context menu on a segment (`canvas_input.clj` `clip-menu-items`). No Alt (R5), and they match the keyframe panel's Interp combo. `curve-at` gains a mode array.
- **Live value on the slider:** the show clock snapshot already carries fader curve values (`slider_meters.clj:39`, `show_clock.clj:89-101`). Adding `:param-automation` to it and a "driven: 2.4" readout on automated rows is about 40 lines, and it fixes R6's slider that does nothing.
- **Shapes:** sine, triangle, saw, square and ramp over a range selection. The timeline already has ranges (`range-start`), but they are for take lanes and comps, so shapes need a range on a curve row (more work). Bake-from-∿ is cheaper (D2 (d)).
- **Edit Value:** a context-menu item with a spinner: small, and it fixes precision.
- **Simplify:** `thin` with a larger epsilon; trivial.

**Recommendation:** MLP (A1 and A2) = breakpoints, readout, freehand draw, split/trim follow, the Automate chooser, taller rows, the "driven" indicator with the live value, and drawn fader curves. A3 = named segment curves, Edit Value, Simplify, bake-from-∿/keyframes, shapes. Draw mode and the readout are what make it feel like Ableton; the bend gesture isn't.

### D6: Phase order and the A1/A2 split

**Options:**
- (a) **Plan:** A1 is the engine and the saved shape, with nothing visible to the user; A2 is all the editing.
- (b) Vertical slices:
  - A1: shape, engine, `:add-automation`, the card chooser, point add/move/delete with readout, remove-effect cascade (about 550 lines).
  - A2: clip-follow partners (move, `:to-track`, duplicate, delete, quantize, **split and trim**), lane reuse, draw mode, the live-value indicator, drawn fader curves.
  - A3: D5's polish.
- (c) (a) with a REPL demo at the end of A1.

**Pros / cons:**
- **(a)** A small, reviewable first PR with R-1 pinned early. But the owner can't try anything until A2, and the riskiest UX (R1, R2, R5) is found last.
- **(b)** The owner draws a curve after A1 and steers A2; R-1 is still pinned first (A1.1 is unchanged). A1 is bigger, and until A2, moving a clip strands its curve. With no users, that's acceptable on master (AGENTS.md § No Users Yet). Both phases still share `model.clj`, so there is still one agent, in order.
- **(c)** Cheap, but it doesn't test the UX.

**Recommendation:** (b). The plan's uncertainty is in the UX, not the engine, so show the owner a drawable curve first.

## Missing decisions

- **M1. Lane reuse and naming.** Does Automate reuse an existing curve track for the same effect type and parameter under the same owner track (D4 (b))? What does the track get named, and where does a curve go when the owner is a folder or the clip sits on a take lane?
- **M2. A curve's edges.** Outside the span, does the parameter go back to its static value (plan) or hold the curve's last value (Ableton)? For a clip curve, does the span track the clip's trims (R3)?
- **M3. Split.** Does splitting an owner clip split its curves, giving the right half the copy's effect id (R3)?
- **M4. Fine control and exact values.** Which modifier gives fine vertical drag (Shift is taken by snap)? Is there an "Edit value…" entry, and are values shown in the parameter's units?
- **M5. Keyframes on.** Is Automate offered, and which value starts the curve (R7)?
- **M6. Feedback while playing.** Is there an indicator and live value on an automated parameter's row, or an override with Re-Enable (R6)? The fader Re-Enable already exists (`:automation/re-enable`), so overriding one parameter with it is an option the plan doesn't weigh.
- **M7. Drawing a fader curve from scratch.** A new `:add-automation` with `:slot` (D1 (e))?
- **M8. Preset params.** Are preset (generator) params a later target (D1 (g))? If so, check that the frame cache tolerates params that change every frame.
- **M9. Copy and paste between curves.** Ableton pastes envelope data across parameters. Is it in scope at all? (Suggest Future.)
- **M10. A track-effect curve's length.** Should it start at [0, show end) as §7.4 says, or at the visible range or the loop? A 300-beat flat curve is hard to find points on at default zoom.
