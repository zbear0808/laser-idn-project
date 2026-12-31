# Fade a timeline clip in and out

**Status:** Proposed (2026-12-30)   **Last verified against:** 475e97221, and `timeline-panel/integration` at 712490bb1
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-30-beyond-tutorials/04-timeline D1, card V8

## Start here

Drag a handle in a clip's corner and it comes up from black, or dies away. With several clips selected, one drag does them all. Separately, 100 % becomes the top of Intensity's curve lane, where 300 % is now.

Three phases, each ships alone:

| Phase | What | One clip, both fades | Card V8's four looks |
|---|---|---|---|
| Today | | 8 | 32 the plain way, about 17 the quickest |
| P1 | Two handles on every clip, for all clips selected | **2** | **4** (click the lanes, Ctrl+A, two drags); 8 one by one, as in BEYOND |
| P2 | **Fade in** and **Fade out** boxes in the panel, for exact lengths | 2 | 4 |
| P3 | Intensity stops at 100 % | 8, but a curve drawn corner to corner is right | |

Counts leave out opening the show (3) and adding the looks. All were read in the code; nothing was run.

**Next is** the owner's answers to F1 and F2 (§9), then P1, once `timeline-panel/integration` is on master. P3 needs only F2. **Tier 2:** P1 saves two new keys on a clip. The contract is §7, which P1 adds to `docs/RECORDED_SHOWS.md` C-2.

Line numbers are those of `timeline-panel/integration`. Paths are under `src/laser_show/`; `tl/` is `views/components/visual_editors/timeline/`.

## 1. Current behaviour

**No clip has a fade.** Dimming one takes an Intensity effect and a curve on its **Amount**. For a clip just added: double-click Intensity (after its category, 2), **+ Automation**, **Curve for Amount** (2, `tl/add_automation.clj`; it sets a first point where the cursor is, the clip's end), click the line twice (2), double-click low at the start (1), drag the end point down (1). That's **8**, as the report says, or 11 with opening the show.

**What the report got wrong**
- **Several clips cost less than it says.** It has 8 a look and "30 or more" for six. Someone who knows the editor puts Intensity on the *track*, draws the first fade there, then drags across it, presses Ctrl+C, and for each later look drags from its start and presses Ctrl+V (`events/handlers/timeline/automation.clj`, `handle-paste-automation`). Four equal looks take about 17, not 32. Duplicating the faded clip and choosing **Replace with** also comes to about 17, since Replace keeps the effects (`timeline/model.clj:1159`). A newcomer will find neither, and both need looks of equal length.
- **BEYOND's count holds, and for laser clips too.** A laser clip's end handle is at `vJrxj9VURbM 8:10`; `MBZqeWP1x7U 18:25` says fades work the same on every kind of event. The slope is drawn on the clip.

**What the report missed**
- **A curve fade doesn't follow its clip.** Points sit in the clip's own beats (`timeline/automation.clj:203`). Drag the end in and the fade-out is cut off: the clip snaps off again. Drag it out and the end stays dark.
- **A track's Set Color undoes a clip's fade.** Set Color writes its colour over any point that isn't fully dark (`animation/effects/color.clj`, `set-color-kernel`), and track effects run after the clip's own (`services/frame_service.clj:367`). So a faded clip snaps to full just after its first moment. The report recommends exactly that Set Color for recolouring a track (D2).
- **`timeline-panel/integration` doesn't close the gap.** It puts one Intensity on all selected clips, but an effect with a curve can't be edited for several (`timeline/shared_effects.clj`, `why-apart`).

**The 300 % lane.** Amount runs 0 to 3 (`animation/effects/intensity.clj:23`) and a lane's top is the parameter's maximum. A ramp to the top is at full a third of the way along, then flat. **Insert Ramp Up** and **Insert ADSR** do the same. Our own First Light had to write `0.3333` for full (`dev/laser_show/builtin_show.clj:137`). None of the 783 Intensity effects in our shipped shows, examples and test files goes above 1.

**Earlier decision.** On 2026-12-25 the owner approved "leave out locators, fades and warping" (Q-S1 a, `plans/2026-12-24-ableton-timeline/00-overview.md`, deleted by `d74c3ed6c`). Those were Ableton's audio fades, but P1 does reverse it, so F1 asks.

## 2. Root cause

A fade belongs to a clip's edges, and the only tool is a curve fixed to beats. Amount's range is a second, separate mistake: a boost nobody uses sets the scale of every curve.

## 3. Reuse / extend

| Existing (file:line) | How it's reused |
|---|---|
| `dimmer` (`services/frame_service.clj:421`) | Dims the clip's picture; already nil at full, so an unfaded moment runs nothing |
| `render-track-tree` (`:367`), `map-frames-once` (`:338`), `guarded-chain` (`:182`) | Run a fading clip through its track, then dim it |
| `takes/clip-to` (`timeline/takes.clj:270`) | The one cut behind split, copy, overwrite, delete time, takes and comps |
| Trim gestures and `trim-clips` (`tl/gesture.clj:281`, `:489`; `timeline/model.clj:740`) | The same `:clip-ids`, `:anchor-id`, `:to` and snapping |
| `clip-hit` (`timeline/hits.clj:118`), `disclosure-x` (`timeline/layout.clj:881`) | Where a handle is, and when a clip is too small for one |
| `clip-settings/shared` (`timeline/clip_settings.clj:63`), `beats-field` (`tl/inspector.clj`) | P2's boxes, with **Mixed** |

**NEW `timeline/fades.clj`** (pure): the arithmetic of §7. The render, the drawing, the gesture and the panel must agree on it, and `timeline/model.clj` is already 1,496 lines.

## 4. Changes per namespace

### P1: the handles

- **`timeline/fades.clj` NEW:** `lit-start [clip]`, `lengths [clip]` giving `[in out]` as they play, `level [clip beat]` from 0 to 1, `with-length [clip edge beats]`.
- **`timeline/takes.clj` `clip-to`:** a cut edge loses its fade, the other keeps its own.
- **`timeline/model.clj`:**
  - NEW op `:set-fade` (`apply-op*`, `op-types` `:1301`), for clips that make light only. Undo label "Fade Clip", "Fade 4 Clips".
  - `normalize-item` (`:327`) drops a fade that isn't a positive finite number.
  - `clip-own-keys` (`:1159`) gains both keys, so Replace keeps the fades.
- **`state/clipboard.clj:184` `untimed`:** drops both keys with the clip's timing.
- **`services/frame_service.clj` `render-frames` (`:535`):** a clip whose `level` is below 1 goes through its track's and folders' effects by itself, is dimmed, then joins the rest. All others render as now. A clip inside a group is dimmed after its own effects (`:323`), so Consolidate keeps fades.
- **`timeline/layout.clj`:** NEW `fade-handles [view row clip]`, their two places: just under the title strip, at the end of each slope, and never on the 6 px that trim. Nil on a folder row, a clip under 36 px wide, or a row too low to have a body.
- **`timeline/hits.clj` `clip-hit`:** `:part :fade-in` or `:fade-out`. The trim edges and ▸ win over them.
- **`tl/gesture.clj`:** kinds `:fade-in` and `:fade-out`, in the branch the trims use. Ctrl skips the snap, as for a trim.
- **`tl/canvas_input.clj`:** a sideways cursor over a handle, and a readout during the drag: "Fade in 1 beat".
- **`tl/draw.clj` `draw-clip!` (`:88`):** the slope as a line with the dark side shaded, always; the handles on the clip under the pointer and on selected ones.
- **`README.md`**, after "Select and trim clips", and `docs/RECORDED_SHOWS.md` C-2.

### P2: the boxes

- `timeline/clip_settings.clj`: NEW `:fades {:ids :in :out :mixed}`.
- `tl/inspector.clj`: **Fade in** and **Fade out** in beats, under Length, for one clip (`timing-grid`, `:110`) and for several (`clips-section`, `:368`). Ids `timeline-clip-fade-in`, `-out`, `timeline-clips-fade-in`, `-out`.

### P3: 100 % at the top (F2 = a)

- `animation/effects/intensity.clj:23`: `:max` 1.0. The slider, a new ∿ and the keyframe editor follow, since all read that range.
- `dev/laser_show/builtin_show.clj:137`: `0.3333` becomes `1.0`, and `resources/default-show/content.edn` is exported again with it. Without this, First Light opens at a third of its brightness.
- The engine doesn't clamp to the range, so a test that feeds Amount 3.0 straight in still passes.

## 5. State placement

| Key | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:timeline/fade-in`, `:timeline/fade-out`, in beats, on a show's clip; absent for none | The show, saved in `content.edn` | `:set-fade`, through `:timeline/apply-op` | Yes, one step a drag |

No runtime state: the level comes from the show's beat alone. So seek, loop, pause, timecode, New, Open and undo need nothing.

## 6. Events and effects

| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:timeline/apply-op` with `:set-fade` | Event yes, op **NEW** | `tl/canvas_input.clj` `on-release`; P2: `tl/inspector.clj` | Yes |

No new side effects.

## 7. The contract, examples and invariants

```clojure
{:id c1 :type :preset :preset-id :circle :track-id t1
 :timeline/start 16.0 :timeline/duration 16.0
 :timeline/fade-in 1.0 :timeline/fade-out 2.0}

{:op :set-fade :edge :in :clip-ids #{c1 c2} :anchor-id c1 :to 17.0 :snap? true}   ; a drag, :to a show beat
{:op :set-fade :edge :out :clip-ids #{c1 c2} :length 2.0 :snap? false}            ; a box (P2)
```

`level` of that clip, a straight line in brightness:

| Beat | 16 | 16.5 | 17 | 29 | 30 | 31 | 31.9 |
|---|---|---|---|---|---|---|---|
| Level | 0 | 0.5 | 1 | 1 | 1 | 0.5 | 0.05 |

| Case | Result |
|---|---|
| Fades 2 and 2, clip trimmed to 2 beats | They play as 1 and 1: both shrink alike, so the clip still reaches full and never snaps. Trimmed long again, they're 2 and 2 |
| The in handle dragged past the fade-out of a 4-beat clip with 2 out | Stops at 2 |
| Dragged to the corner, or 0 typed | The key goes |
| Clips of 16 and 1 beats selected, 2 beats dragged on the first | 2, and 1 on the short one |
| Split where it's at full | The left half keeps the fade-in, the right the fade-out; it plays as before |
| Split inside a fade | The cut edge is hard, so the light changes there |
| Content starts later than the clip (left edge dragged out before it) | The fade-in starts with the light, not in the empty part |
| `##NaN`, `##Inf`, `"2"`, `-1` in a file | No fade |

**Invariants**
- A fade only ever takes light away: `level` is within 0 to 1, whatever is saved.
- A show without fades renders what it does today, point for point.
- The slope drawn is the slope played, and a dropped handle stays where it was dropped. An edit therefore stores both fades as they play.
- A drag gives every selected clip the same length, as far as each has room. Presses, FX items, BLACKOUTs and notes are untouched.

**Safety.** No safety-stage file changes. Fades come before it, so E-STOP and BLACKOUT cut through them, and P3 only lowers a maximum. SHOW LOCK lets clip edits through today, and fades are the same.

**Limits to accept**
- A colour cell switched on in the effects grid over a playing show still overrides a fade, as it does any dimming but the Master's.
- While a clip fades it is drawn after its neighbours, so the path between shapes can differ then.

**Speed, unverified.** Per tick at 60 Hz on the show clock's thread, a clip costs two key reads, and a fading one a dimming pass and its own track effects. P1 quotes the allocation scorecard before and after.

## 8. Tests

What must not change is already pinned: `frame-service-test/replay-show-frames-golden-test` and `recorded-show-automated-frames-golden-test`.

**P1**
- `timeline.fades-test/level-test` **NEW**, unit: §7's tables.
- `take-edits-test/clip-to-examples-test`: a cut at each end, and at neither.
- `model-test/set-fade-test` **NEW**, unit: one, several, a short clip, a press, NaN. Rows in `normalize-timeline-cue-examples-test` and `op-label-test`.
- `notes-test/a-clip-is-replaced-in-place-test` (`events/handlers/timeline/notes_test.clj:132`): fades stay.
- `frame-service-test/a-clip-fades-over-its-tracks-colour-test` **NEW**: half brightness at half a beat, with Set Color on the track and on its folder; full in the middle; a clip in a group. Red if the dimming moves before the track's effects.
- `frame-service-test/split-clip-renders-as-the-whole-test`: a row with fades.
- `layout-test/hit-test-topmost-first-test`: handles, edges and ▸ side by side, a narrow clip, a low row. `gesture-test/gesture-examples-test`: a drag, several clips, Ctrl. `canvas-input-test/on-hover-test` and `preview-value-test`: cursor and readout.
- `services.open-sweep-test`: fades on a clip in its fixture.
- No TestFX test: it's a new drag on a canvas whose drags are covered (`timeline-drag-clip-commits-once`).
- A contact sheet of a fading clip, before and after.

**P2:** rows in `clip-settings-test/shared-test` and `inspector-test/several-clips-panel-test`.

**P3:** `builtin-show-test`: First Light's opening clip reaches full brightness. It fails if the range changes and the show doesn't.

**The walk:** card **V8**, after P1. On the second try the fades should take **8 inputs or fewer** for four looks, 4 if they select all first. If people don't see the handles, draw them always.

## 9. Questions for the owner

- **F1. How should a clip fade?** On 2026-12-25 you left fades out of the timeline, together with markers and audio warping. *Blocks P1 and P2.*
  - **a ★** Handles in the clip's top corners. The fade is part of the clip: it stays on the edge when you trim, comes along when you copy, and works on all selected clips. Costs new drawing and a small step in what plays.
  - **b** A right-click **Fade In** and **Fade Out** that draw the Intensity curve for you. Less to build, but trimming still cuts the fade off, and a Set Color on the track still undoes it.
  - **c** Leave fades out, as decided. A fade stays 8 inputs a clip.
- **F2. Where should Intensity stop?** It goes to 300 %, which only brightens colours that are dim to begin with. *Blocks P3.*
  - **a ★** At 100 %. The top of the curve is full brightness, and nothing we ship uses more. To brighten a dim cue you'd use Color Filter, which goes to 200 %.
  - **b** Keep 300 %, with a line at 100 % that points snap to. Nothing is lost, but a full-height ramp is still wrong.
  - **c** Leave it.

Reply all ★, or name the ids you'd change.

## 10. Out of scope / alternatives considered

- **Crossfades.** Two clips on two tracks, each with a fade, do it after P1. BEYOND's transitions between clips aren't in any lesson we read. Fading between live cues: the owner chose a cut.
- **Bent fades, a keyboard shortcut, fades on FX items or grid cues.** Add them if V8 asks.
- **Lanes that zoom to what's in them.** `2026-12-30-beat-motion` (proposed) starts new waves small, so a new size wave would fill about a twentieth of its lane, which draws −5 to 5. P3 cures this for Intensity only, where the range itself is wrong: a wave from 0 to 100 % then fills the lane. Size does need its wide range, so its lane needs a zoom of its own. That would not replace P3: a lane that zooms still lets a ramp to the top mean 300 %. Both plans edit `intensity.clj:23`, and either can land first; whichever is second updates beat-motion's Intensity example, whose range of 0 to 3 becomes 0 to 1.
- **Fades kept as points in an Intensity curve:** rejected for the two faults in §1.
- **Refactor, not replace:** everything extends what's there.

**Found on the way, not planned here:** Consolidate looks broken for two or more clips that don't start at beat 0. It moves the clips inside the new group to count from the region's start (`timeline/region.clj:563`), but the render reads them as show beats (`services/frame_service.clj:298`), so the group would stay dark. The tests only consolidate from beat 0. *Read, not run.* Whoever owns the editor should check it.
