# Audit 02: automation today, against Ableton Live's Arrangement

Read at `3feab8305` (branch `ableton-timeline/plan`). Read and grep only: no tests, app or REPL run, so every behaviour below comes from the code. Paths are under `src/laser_show/`. "views/tl/" is `views/components/visual_editors/timeline/`.

## 0. Read this first: a parity plan already exists

`plans/2026-12-04-param-automation/00-overview.md` is half built.

- **Status:** P1–P4 are landed (status line 3). P5–P8 are planned and not built: I found no commits or branches for them.
- **P5:** point and lane menus, Edit/Add Value, Simplify, cut/copy/paste/duplicate, Delete/Clear Automation.
- **P6:** Alt-drag curved segments, Insert Shape, stretch and skew.
- **P7:** Automation Mode (A), folding and hiding lanes, device/parameter choosers, grid-wide draw steps, holding B.
- **P8:** clip Modulation envelopes.
- **Parity table:** its §11 lists 59 Ableton automation features (checked against Live 12's manual, 2026-12-12) as done, planned or left out. §7.16–7.25 specify the P5–P8 behaviour; §9.2 and §9.4 record the owner's and author's decisions.

The new plan should absorb or supersede it, not redesign beside it.

Settled decisions that a "more like Ableton" request may reopen:
- **D1, hybrid storage:** clip effects get envelopes; track effects get curve items on curve tracks.
- **No Lock Envelopes** (§11 row 48).
- **Not automatable:** BPM, generator params, `:bool`/`:choice` (§9.4; rows 22 and 53).

## 1. Data model

There are three kinds of automation, stored two ways.

| Kind | Where stored | Drives | Created by |
|---|---|---|---|
| Clip envelope | `:automation {k points}` on a clip's effect instance | that effect's param, clip's own beats | Automate menu, recording |
| Param curve | item `{:type :automation :param {:effect :key} :points}` on a curve track `{:curve-of …}` | a track/folder effect's param | Automate menu, recording |
| Fader curve | item `{:type :automation :slot :slider-1\|:slider-2 :points}` | Intensity / Morph fader | recording (on normal tracks or take lanes), or track menu (on a curve track) |

- **Contract:** `docs/RECORDED_SHOWS.md` C-4 (from line 108); the item shapes around lines 59–80.
- **Points:** `[beat v]` or `[beat v shape]`. `beat` is the item's or clip's own beat; `v` is 0..1 of the parameter's declared `[min max]`, rounded for `:int` (`animation/param_curves.clj` `scaled`/`unscaled`, specs at :65).
- **Interpolation:** linear only, held past both ends, two points on one beat make a jump (`param_curves.clj:31`). A keyword `shape` is kept by normal form (`timeline/automation.clj:41`) but never read or written. There is no curvature.
- **Normal form:** sorted, clamped, finite points; stale overrides and orphan curves are dropped on load and after every op (`automation.clj:64,135,527`; `timeline/model.clj:450,475`).
- **Curve tracks** are real tracks in the track tree (`model.clj:95`), placed just after their owner (`model.clj:961`). They hold no clips or effects. One per (effect, key) or per fader slot. They can be muted, coloured, deleted and moved.
- **A new curve** starts at beat 0 with one point and is at least 16 beats long (`model.clj:952,961`). It counts in `content-end` (`model.clj:581`), so automating a short show with no set length makes the show 16 beats.
- **Several curve items** for one param may exist. The latest start at or before the playhead wins (`automation.clj:155`).

## 2. Playback

- **Index:** built per playing show (`animation/show_time.clj:424-431`; `timeline/replay.clj:120` for faders, `:329` for params).
- **Per tick, track curves:** `cue-render` computes `{effect {key v}}` at the loop-wrapped show beat (`services/frame_service.clj:397-411`, `replay.clj:341`).
- **Per tick, clip envelopes:** read at the clip's own beat (`timeline/playback.clj:46-54`, `animation/effects.clj:143`).
- **Where applied:** in `instance-params`, after keyframes or `:params` are chosen and before range clamp and defaults (`effects.clj:332-342`). An automated key replaces a number, modulator or keyframe value (per-point ones too).
- **Caching:** an automating effect is never cached (`effects.clj:139,380,596`).

**Outside a curve's span**

| Kind | Before its first point | After its last point / past the item |
|---|---|---|
| Clip envelope | first value, within the clip | last value, within the clip; nothing outside the clip |
| Param curve | earliest curve's first value, even before the item starts | holds until another curve starts |
| Fader curve | **inactive**: the live fader plays outside `[start, end)` (`replay.clj:312`) | same |

**Precedence for a param** (`effects.clj:143-160`), highest first:
1. A recording touch in progress: the hand value plays.
2. Override (`:automation-off`): the static, modulator or keyframe value plays.
3. Track curve.
4. Clip envelope (the two only collide if two effects share an id).
5. Keyframes, modulator or static value.

**Precedence for faders:**
- **Intensity:** `min(curve, live)` for the macro, plus a dimmer effect with the curve value after the grid's effects (`frame_service.clj:382-396,429-437`). Live can only dim further.
- **Morph:** the curve replaces the live value.

**Override, two unrelated mechanisms**

| | Parameters | Faders (also recorded look and bed) |
|---|---|---|
| Trigger | any hand edit of an automated param (`events/handlers/chain/core.clj:12`, `automation.clj:482,509`) | fader moves > 0.02 from where first seen (`show_time.clj:461-494`) |
| State | `:automation-off` set on the effect, **saved with the show**, undoable | runtime only |
| Re-enable | editor corner button, lane header button, Automate menu item, or any point edit on that curve (`model.clj:886-918`) | only Perform's "Back to show" (`views/tabs/perform.clj:148-160`, `:automation/re-enable`, `show_time.clj:149`) |
| Shown in the editor | " · off" label, dashed grey curve, ○ on the device row | nothing: the editor's Re-Enable button does not light |

**Feedback:** an automated slider shows ● and the value at the playhead, or at the cursor when stopped (views/tl/`param_readout.clj`). The ∿ toggle is dimmed (`views/components/modulator_param_control.clj:317-327`).

## 3. Recording

**Parameters** (`timeline/param_recording.clj`, C-4.6):
- **Arming:** one session-only Automation Arm toggle (views/tl/`header.clj:315`), plus Record. No track arm. It quiets nothing and lays no take. It covers every number param of top-level clip effects and of track/folder effects.
- **Touch only:** a hand edit opens a touch that lasts while its mouse press is open; a typed value is one point (`param_recording.clj:112`). **No latch mode.** No MIDI or OSC control drives effect params.
- **Write:** one undo step per pass. Samples are thinned (Ramer–Douglas–Peucker, ε = 0.004, `replay.clj:384,398`) and replace only the touched span, keeping the edge values (`param_recording.clj:276`).
- **New lanes:** a param with no curve gets an envelope or a curve track, starting from its pre-touch value.
- **Cancel:** Undo of a recorded move drops it from the pass; Escape drops an aborted drag.

**Faders** (a different path):
- Needs a per-track armed role; samples are taken each tick (`timeline/recording.clj` around `:640`).
- They become new `:automation` items in takes (`recording_takes.clj:189`, `replay.clj:403`): clip-like blocks on the track, with overdub, replace and take lanes.
- An unmoved fader makes no item.

## 4. Editing UI

**Showing and adding lanes**
- **Add:** an "Automate" menu on each device card lists the number params; ● marks automated ones and "Re-enable X" replaces overridden ones (views/tl/`device_chain.clj:46-75`). Effect-group cards have no Automate menu (`:80,110`).
- **Clip envelope:** opens as one derived, unsaved row under the clip (`timeline/layout.clj:175`). **Only one at a time.** It closes on ×, Escape, or when the selection changes (`events/handlers/timeline.clj:93`). Outside the clip it is grey and hatched (views/tl/`draw.clj:218`).
- **Track curve:** the Automate menu creates the curve track, or selects the existing curve (`events/handlers/timeline.clj:261`). Its row is 96 px (`layout.clj` metrics) and **always shown**. The curve is also drawn as a clip block.
- **Fader curve:** track menu "Add Intensity/Morph Curve" (views/tl/`header.clj:110-119`).
- **Missing:** no A-mode, show/hide, fold, chooser or lane height control.
- **Removing:** a curve track can be deleted. An envelope can only be emptied by selecting a time span and pressing Delete, or point by point.

**Which lanes are breakpoint-editable**
- The envelope row, inside its clip.
- A curve-track row **only while exactly one curve item on it is selected** (`layout.clj:711`). Otherwise a drag makes a time selection, and a click on the item selects or moves it like a clip.
- **Recorded fader curves on normal tracks or take lanes are not editable at all** (they have no `:curve` row): move, trim, split or delete only.

**Gestures** (views/tl/`gesture.clj:152` `lane-start`, `:295-345`; `canvas_input.clj:74-280`)
- Click on the line adds a point; double-click anywhere adds one; click on a point deletes it.
- Dragging a point moves it (or all points in the time selection). It snaps to neighbours within 5 px, and crossing a neighbour removes it.
- Dragging near a segment moves it; dragging the background makes a time selection across several lanes (envelope and curve rows); Shift-click selects or extends.
- Shift: ¼ vertical speed and axis lock. Cmd/Ctrl: no snap. (On clip rows, Shift is no-snap.)
- B: draw mode, freehand and thinned; no grid-wide steps and no hold-B.
- Delete removes the automation in the selection, else the selected clips. Escape clears the time selection, then the envelope, then the selection.
- Left/Right always nudge the **clip** selection (`events/handlers/timeline.clj:407`), never points, though the selected curve item counts as a clip.

**Readout and grid**
- Label and value in parameter units on drag and hover (`draw.clj:305`, `canvas_input.clj` `named-point`), plus a vertical guide line.
- No value axis, gridlines or numeric entry.

**Missing:** curves or curvature, shapes, stretch/skew, simplify, a point context menu, and **any timeline clipboard** (no copy/cut/paste of points or clips; ⌘D duplicates clips only).

## 5. Clip operations and automation

| Operation | Clip envelope | Param curve (its own item and track) |
|---|---|---|
| Move, duplicate, move to another track | travels with the clip (inside its effects); copies get fresh effect ids | **stays**: not linked to any clip |
| Split, trim, comp, Kept take | points never rewritten; ones outside the window are kept, hidden, and return on re-trim (C-4.5) | unaffected |
| Delete clip | goes with it | stays |
| Remove effect, delete track | goes | curve and curve track removed in the same undo step (`model.clj:450`) |

- **A curve item is itself clip-like:** select, move, trim (never before its own beat 0, `model.clj:233`), split, duplicate, delete, nudge, Select All and marquee all act on it. Quantize skips it (`model.clj:721`). Drag-landing on another track is blocked for curve rows (`gesture.clj` `:move`).
- **Points before a curve item's start** can't be added by editing: its edit window is own beats `[0, ∞)` (`model.clj:902`). Adding past the end stretches the item.
- **Recorded fader curves** are items on the track, so they move only if selected themselves or grouped by the partner rules.

## 6. What can be automated

| Target | Automatable? |
|---|---|
| `:float`/`:int` params with both bounds, on a clip's effects | yes (envelope) |
| The same on track or folder effects (incl. in groups, by data) | yes (curve track); UI cards for groups offer none |
| Intensity and Morph faders | yes (`automation.clj:19`), item-based |
| Cue (generator/preset) params: size, position, colour of the content | **no** |
| Effect `:bool`, `:choice`, colour and curve params; modulator fields | **no** |
| Zone-stage effects (Reroute); zones, targets, projectors | **no** (safety stage) |
| Tempo/BPM | **no** (show tempo is one number, `:set-tempo`) |
| Grid Master effects, look/FX cells, calibration | **no** |
| Effect on/off (device activator) | **no** |
| Effects on group-clip children | data plays (C-4.2); the UI can't open them (`envelope-of` reads top-level effects only) |
| Grid cell's timeline cue | clip envelopes play; track curves don't |

## 7. Tests and constraints

**Tests:**
- `test/laser_show/timeline/automation_test.clj` (16 deftests), `param_recording_test.clj` (14), `ui_test/timeline_automation_test.clj` (8).
- `animation/param_curves_test.clj`, `views/…/timeline/{gesture,canvas_input,param_readout}_test.clj`.
- Also `timeline/{model,layout,replay,takes}_test.clj`, `events/{timeline,recording}_handlers_test.clj`, takes and recording walks, `state/persistent_test.clj` (the `recorded-show.edn` round trip), `services/open_sweep_test.clj` (bad numbers), `frame_service_test.clj`, chain-cache tests and the `param-curves-show` scorecard (`perf/scorecard_test.clj:180`).
- `frame_service_test.clj:1190` pins automated frames against `test-resources/recorded-shows/automated-frames-golden.edn`.

**Constraints for a redesign:**
- **Safety stage:** automation acts only on point effects, upstream of it. Making zone effects, routing or anything that moves light automatable needs the owner's yes and the full safety gate. Fader Intensity can only dim.
- **Takes and recording:** C-1 to C-3 define `:automation` items in takes (quiet layers by `:slots`, `takes.clj:95`; a muted or auditioned lane quiets curves). Touch writes and pass takes are one undo step. Fader recording depends on the item form.
- **Format:** no backward compatibility is needed, so shapes may change outright. Update C-4 and `test-resources/recorded-shows/recorded-show.edn`.
- **Purity and threads:** edits are pure `model/apply-op` ops; the 60 Hz clock computes values and touches; UI readouts redraw from snapshots.
- **Per-frame cost:** `value-at` allocates nothing, but `param-values-at` builds maps each tick. Curvature or project-wide envelopes need scorecard numbers.
- **Stateless evaluation:** the value is a function of the beat (loop, chase and scrub safe). Keep that.
- **Grid-cell timelines:** `:param` curves are indexed for shows only.

## 8. Where it differs structurally from Ableton

Ableton, as I understand Live 12 (the parity plan's §11 is the manual-checked reference; I did not re-check the manual): each track has one continuous envelope per parameter over the whole arrangement, shown on the track's own lane or extra lanes under it; A toggles Automation Mode; every parameter has a dashed default line that can be clicked at once; automation moves with clips unless envelopes are locked; segments can be curved; Clip Envelopes are a separate, clip-relative layer.

### Data-model changes (or large engine work)

1. **No continuous per-track envelope.** A track param curve is a set of clip-like items with starts, durations and a hold rule. Ableton has one breakpoint list per parameter. Flattening to `track → {[effect key] points}` would remove the item selection gate, the `governing` rule, trim/split/duplicate of curves and the odd length side effect.
2. **Curve lanes are tracks, not lanes of their owner.** They sit in the track tree and can be moved away, muted or coloured. Ableton's lanes are view state of the track.
3. **Track automation doesn't follow clips.** Clip effects' envelopes do, but they behave like Ableton's Clip Envelopes, and track curves never move. "Move clips moves automation" needs clip ops to edit track envelopes by time range.
4. **Three representations** (envelope, param curve, fader curve), with two override models, two recording paths and two editability levels. Recorded faders aren't editable.
5. **Device params belong to the clip.** In Ableton devices are the track's, so "this track's parameter across the whole song" is natural. Here a clip effect's param can only be automated per clip.
6. **Missing targets:** generator params, device on/off and discrete params, tempo. Each needs new engine reads; zone and routing targets are safety work.

### Cheap, mostly UI

- A toggle for Automation Mode; hiding and folding lanes; per-track lane choosers; several envelope lanes open at once (P7; `:automation-edit` becomes a set).
- Making curve lanes editable without first selecting the item (`layout.clj:711` and the `gesture.clj` start rules).
- Dashed default line and click-to-create on any shown lane (envelope rows already have it).
- Value menus and numeric entry, Delete/Clear Automation (P5); shapes, stretch and skew, Simplify (P5/P6, pure point edits); grid-step drawing and hold-B (P7).
- Arrow keys on points; one editor Re-Enable that also covers fader overrides (small runtime plumbing).
- Editing recorded fader items in place (a lane for them, or route them to curve tracks).

### Medium (ops and state, no new storage)

- Copy, cut, paste and duplicate of automation (P5: clipboard type and events).
- Curved segments (P6): a numeric third element and a `value-at` change on the per-frame path, plus drawing and the contact sheets.
- Latch mode, only if a MIDI or OSC control ever drives effect params.

## 9. Questions for the plan's owner

1. Should the new plan replace D1 (hybrid) with one continuous envelope per (track, parameter)? This is the choice that decides most of §8, and it also decides what happens to clip effect envelopes (keep them as Clip Envelopes, or drop them).
2. Should track automation move with clips (Ableton's default), given clip envelopes already do?
3. Are the parent plan's exclusions still right: tempo, generator params, on/off and choice params?
