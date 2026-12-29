# Automation: set values with the visual editors, shape many points at once, see a clip's effects

**Status:** Proposed (2026-12-28)   **Last verified against:** `5eb90846d`
**Depends on:** none   **Supersedes:** none   **Related findings:** none. `2026-12-28-timeline-drag-cost` (branch `timeline-drag-cost/plan`) makes `normal-points` cheaper and touches no code this plan changes.

## Start here

Three things the owner asked for (2026-12-28):

1. Set an automation value with the effect's visual editor, as in the keyframe editor, not number by number.
2. Select several keyframes and set their interpolation in one go.
3. Open a clip on the timeline to see its effects, and when their automation acts.

Nothing is built. Next is the owner's answers to D1–D5, then P1.

Short names, all under `src/laser_show/`: **automation** `timeline/automation.clj`, **layout** `timeline/layout.clj`, **handlers** `events/handlers/timeline/automation.clj`, **chain** `events/handlers/chain/core.clj`, and in `views/components/visual_editors/`: **cards** `timeline/device_chain.clj`, **gesture** `timeline/gesture.clj`, **input** `timeline/canvas_input.clj`, **lane** `keyframe_timeline.clj`, **panel** `keyframe_modulator_panel.clj`.

## 1. Current behaviour

**Visual editors work against automation.**
- A card's editor shows the effect's own `:params`, never the curve's value (cards:149-159, `effect_parameter_editor.clj:37`). Only the small ● readout shows that.
- Editing an automated parameter switches its curve off (chain:34-35, `override-on-edit` automation:646). The only way to get a visual edit into a curve is Automation Arm while recording (chain:25-32).
- One visual drag is several curves: Translate 2, Set Color 3, Corner Pin 8, Warp 32. Each is a lane of its own, and a clip shows one lane at a time (`:automation-edit`, handlers:157-163).

**Clicks get in the way.** Checked by running `input/on-press` and `on-release`:
- A click on an automation point deletes it (gesture:91, 470-471). In the keyframe lane the same click selects.
- A click in a clip's body puts the insert marker there but clears the selection (gesture:495-498). The clip's cards disappear and its lane closes (`keep-envelope-for`, `events/handlers/timeline/common.clj:52-57`).
- A point added inside a Step segment turns the rest of that segment into a ramp (`with-point`, automation:303-308).

**Shapes.**
- Keyframes: one selected index per effect (`:selected-keyframes`), and the Interp list, menu and Alt-drag each change one (panel, lane:299-323, `keyframe.clj:262-270`).
- Automation: Alt-drag bends one segment by a number. Playback knows Ease In, Ease Out, Ease In-Out and Step (`param_curves.clj:31`), but nothing in the timeline can choose them (`curved-segment`, automation:509, takes a number only).

**Effects on a clip.** The clip draws only "fx 3" (`timeline/draw.clj:122-125`). Its curves are listed in each card's Automate menu.

## 2. Root cause

The automation lane has no "current point". The keyframe editor has one, the selected keyframe, and its editors read and write that. The timeline already has the matching thing, the **insert marker**, but no editor uses it.

## 3. Design

### P1. Visual editors edit the curve at the insert marker

- While the show isn't playing, a card shows each automated parameter's value **at the marker**. Moving the marker moves the handles.
- An edit there sets a point at the marker instead of switching the curve off. One drag of a Corner Pin corner sets its two curves in one undo step.
- A **◆** button on the card also starts curves for parameters that have none yet, only the ones you move.
- The card's header says where it writes: "◆ at 3.2".
- A parameter already overridden (○) stays under the hand until Re-Enable, as today. While playing, an edit overrides, and with Automation Arm it records, both as today.
- With keyframes switched on for the effect, its card edits the selected keyframe, as today.
- Clicking a point moves the marker onto it, so click a point, then drag the visual editor, is the keyframe editor's workflow.
- A clip's marker position is held inside the clip's window: a marker before the clip edits its start, and the header names the beat used.

Not included: the laser preview at the marker while stopped. Nothing in `services/` reads the marker, so the editor's own drawing is the feedback.

### P2. Several at once

- **Keyframe lane:** Shift-click adds or removes a keyframe, a drag over empty lane selects those inside, Cmd/Ctrl+A selects all. "Selected: 4 keyframes", and Interp, the menu's shapes and Delete act on all of them (never deleting the last). Values still edit the one clicked last. Interp is blank when they differ.
- **Automation lanes:** the right-click menu gets a **Shape** submenu: Linear, Ease Out, Ease In, Ease In-Out, Step. It acts on the time selection when the click is inside it, over every lane selected, else on the segment under the pointer.

### P3. A clip's effects under its track

A ▸ on the clip's title strip (and Automate, which opens it at that parameter) shows this under the track:

```text
 Track 1            |▾ Circle            fx 3|     |▸ Star   fx 1|
   ▾ Scale       ◆2 |~~~~~/\~~~~~~~~\________|
       X Scale      |  ■────╲                |     full automation lane
       Y Scale      |       ╲■───────■       |     full automation lane
   ▸ Set Color   ◆3 |▁▁▁▁▂▃▅▆▆▆▆▅▃▂▁▁▁▁▁▁▁▁▁▁|     small faint curves in one row
   ▸ Blur           |════════════════════════|     on for the whole clip, no curve
   ▸ Wobble   (off) |                        |     turned off
```

- An effect row is 22 px: a bar over the clip's length while the effect is on, with its curves drawn small on top. ▸ opens its lanes, those with points and any opened from Automate.
- Clicking an effect row's bar selects the clip and scrolls to that effect's card.
- An effect in a group clip or an effect group has a row too, named as its card is.
- This replaces the single clip lane: `:automation-edit` goes, and changing the selection no longer closes anything.

## 4. Changes per namespace

| Phase | Where | What |
|---|---|---|
| P1 | automation | NEW edit `:set {:point [b v]}` in `edit-points` (:544): the last point at that beat takes `v` and keeps its shape, else a point is added with the shape of the segment it splits. NEW `params-at [cue e beat]`: `{key value}` of e's curves that aren't overridden, through `curves/value-at` and `scaled`. NEW `written-at [before after e beat new-curves?]`: an edit moved from `:params` into points, through `:edit-automation` (`model.clj:941`) |
| P1 | chain | `with-automation-override` gets one branch between recording and override: `:chain/*` edit, show not playing. It is the one place every visual editor, slider, field and colour edit passes |
| P1 | cards | overlay `params-at` on the effect given to the editor; ◆ and its beat in the header |
| P1 | gesture, input | click selects a point, Delete or double-click deletes it; a body click keeps the clip selected (D3) |
| P2 | lane, panel, `keyframe.clj` | multi-selection; `:keyframe/set-interpolation` and `/delete` accept `:keyframe-idxs` |
| P2 | automation, input | NEW edit `:shape {:span :shape}` in `edit-points`; the submenu |
| P3 | layout | NEW `clip-effect-rows`; NEW `shown-rows`, replacing the same three steps written out in `timeline_editor.clj:427-429`, input:24-31 and `layout/shown-lanes`; `with-envelope-row` goes |
| P3 | `draw.clj`, `header.clj`, `timeline_editor.clj` | the effect row, its header, the clip's ▸ |
| All | `docs/RECORDED_SHOWS.md` | C-4.3 (a hand edit while stopped sets a point), C-4.4 (`:set`, `:shape`) |

## 5. State placement

| Key | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:automation` of an effect | Document, format unchanged | `:chain/*` edits (P1), `:timeline/apply-op` | Yes |
| `:write-curves #{effect-id}`, ◆ on (NEW) | `[:ui :timeline-editor show-id]`, through `timeline-subs/timeline-ui` | NEW `:timeline/toggle-write-curves` | No |
| `:marked-keyframes {effect-id #{position}}` (NEW) | beside `:selected-keyframes` at the editor's `:ui-path`, through `subs/effect-editor-ui` | `:keyframe/select` with `:mode`, NEW `:keyframe/select-span` | No. By position, so an undo or a reorder never marks a different keyframe |
| `:open-clips {track-id clip-id}`, `:open-effects #{effect-id}` (NEW) | `[:ui :timeline-editor show-id]` | NEW `:timeline/toggle-clip-effects`, `:timeline/toggle-effect-lanes`; `:timeline/edit-envelope` | No |
| `:shown-lanes`, `:hidden-lanes` | same place, now with clip ids as owners too | existing show and hide events | No |

All new handlers are pure and return `:state`. No new effect keys.

## 6. Examples and invariants

Translate on a clip starting at beat 8, `:x` from −1 to 1, `:automation {:x [[0.0 0.5] [4.0 0.8]]}`, stopped:

| # | Input | Result |
|---|---|---|
| 1 | Marker 10, drag to x 0.5, y 0.2 | `:x [[0.0 0.5] [2.0 0.75] [4.0 0.8]]`; `:y` has no curve, so `:params` y is 0.2 |
| 2 | The same with ◆ on | as 1, but `:automation :y [[2.0 0.6]]` and `:params` y unchanged |
| 3 | Marker 12 (on a point), x 0.0 | `:x [[0.0 0.5] [4.0 0.5]]` |
| 4 | `:x` overridden (○), x 0.5 | `:params` x is 0.5, the curve unchanged |
| 5 | Playing, x 0.5 | as today: `:params` x 0.5 and `:x` in `:automation-off` |
| 6 | `:set [2.0 0.9]` into `[[0.0 0.5 :step] [4.0 0.8]]` | `[[0.0 0.5 :step] [2.0 0.9 :step] [4.0 0.8]]` |

1. After an edit at the marker, the card shows the value set, held to the parameter's range.
2. It changes the curves of the parameters moved and no others, and `:params` of none it wrote as a point.
3. A drag's live render equals its commit, and is one undo step.
4. Setting a shape never moves a point.

## 7. Tests

- **P1:** `automation-test/set-edit-test` (6, a jump, no points), `automation-test/written-at-test` (1–4), `timeline-handlers-test/a-stopped-edit-sets-a-point-at-the-marker-test` (spatial, colour, reset, typed text; a grouped effect; a track effect), `…/a-playing-edit-still-overrides-test`, `live-edits-test/render-state-equals-the-commit-test` with a marker edit, `gesture-test/click-selects-a-point-test`. TestFX: `timeline-automation-test/corner-drag-sets-both-curves-at-the-marker-test`, `…/clicking-in-a-clip-keeps-its-cards-test`. `override-and-re-enable-test` now edits while playing.
- **P2:** `keyframe-timeline-test/shift-click-and-sweep-select-test`, `keyframe-handlers-test/shape-and-delete-many-test`, `…/marks-survive-undo-test`, `automation-test/shape-edit-test`, `canvas-input-test/shape-menu-acts-on-the-selection-test`. TestFX: `modulator-editor-test/interp-sets-every-selected-keyframe-test` (`^:os-specific`, Cmd/Ctrl+A).
- **P3:** `layout-test/clip-effect-rows-test`, `layout-test/shown-rows-is-one-composition-test`. TestFX: `timeline-automation-test/a-clip-opens-to-its-effects-test`. Tests naming `:automation-edit` move to the new keys.
- `timeline-visual-test` and `keyframe-screenshot` tours before and after each phase. Playback code doesn't change, so frame sheets must be identical.

## 8. Order and scope

P1, P2, P3, one agent, one branch: all three change gesture, input and the lane tests. Each phase lands by itself. Refactor in place; P3 replaces `with-envelope-row` and `:automation-edit` once `clip-effect-rows` covers their tests.

**Out of scope:** moving several keyframes together; copying keyframes; the preview at the marker while stopped; curves for parameters that can't be automated today (RGB Curves' points, meshes).

**Considered:** one combined lane per effect with keyframe-like points holding every parameter. It is closest to the keyframe editor, but needs a second saved form beside per-parameter curves, and recording writes per parameter. Editing at the marker gives the same workflow on today's data.

## 9. Decisions for the owner

- **D1. What does moving a visual editor do to a parameter that already has a curve?** Today it switches the curve off.
  - ★ Stopped: it sets a point at the insert marker. Playing: it overrides, as today, so you can still take over by hand during a show.
  - It sets a point at the marker in both cases. Simpler to remember, but you lose taking over by hand while playing.
  - Only with ◆ on. Nothing changes until you ask, but it's one more thing to switch on for each effect.
  - *Blocks:* P1.
- **D2. How does a parameter without a curve get one from the visual editor?**
  - ★ A ◆ button on the effect's card, off at first. While on, what you move starts a curve.
  - Always, on any edit. No button, but every ordinary tweak in a show becomes automation.
  - Only from the Automate menu, as today. Corner Pin then needs eight menu picks.
  - *Blocks:* P1.
- **D3. What do clicks do in the timeline?** Now a click deletes an automation point, as in Ableton, and a click inside a clip deselects it.
  - ★ A click on a point selects it and moves the marker there; double-click or Delete removes it. A click inside a clip selects the clip. This matches the keyframe lane, and differs from Ableton.
  - Keep click-deletes, and only fix the click inside a clip. You then place the marker beside a point or on the ruler to edit it.
  - *Blocks:* P1.
- **D4. How many clips can be open on one track?**
  - ★ One. Opening another closes the first, so the track stays short.
  - Any number, stacked. You can compare clips, but the timeline gets tall quickly.
  - *Blocks:* P3.
- **D5. Which effects does an open clip show?**
  - ★ The clip's own. Track and folder effects keep their lanes in Automation Mode (A).
  - Its own, then its track's and folders', since those act on it too. Complete, but the same rows repeat under every clip.
  - *Blocks:* P3.

Reply all ★, or name the ids you'd change.
