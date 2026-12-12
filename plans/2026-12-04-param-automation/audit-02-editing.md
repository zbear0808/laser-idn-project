# PA audit 02: making and editing curves

**Auditor scope:** plan §1.3, §3 rows for model/layout/gesture/device chain, §4 A2 namespaces, §5 UI rows, §6, §7.4, §7.5, §8 A2; decisions Q1, Q3, the parameter picker, point gestures, the partner rule, undo, the show lock.
**Tree:** `param-automation/audit` at `ed602d32` (base `c41d81cb`). Read only, no tests run. Every finding is *Read* unless marked *Ran*.

## Summary

The edit half of PA is mostly still buildable as written. Its line numbers are off everywhere because `model.clj` shrank from about 1,575 to 1,405 lines and the canvas was split into `canvas_input.clj` and `draw.clj`. But the plan's **partner rule can't hold its own invariant 6** in this codebase. A clip curve finds its clip by the effect's uuid. Every operation that copies a clip piece by piece renames that uuid one item at a time, with no way to update the curve on another track: a split's right half, a recording pass's Kept take, Copy to Main Lane and comping. The curve is then silently orphaned and the parameter goes back to its static value. Four more problems block the A2 rows as written:

- Deleting a curve alone also deletes its clip, because `with-partners` groups both ways.
- `delete-tracks` orphans curves.
- `flatten-chain` skips disabled effects.
- The **Automate button can't be seen** on the plan's own example. Scale's parameters default to the `:scale-2d` visual editor, which has no per-parameter row.

Three smaller claims are wrong:

- The show lock does **not** gate `:timeline/apply-op`.
- Selecting the new curve hides the device card the user just clicked.
- A 30 px row gives about 0.13 of X-scale per pixel.

**Recommendations:**
- **Q1:** store the curve on the effect instance, in the owner's own beats: a clip envelope for a clip effect, and the same field read at show beats for a track or folder effect. Splits, takes, comp, duplicate, delete, trim and remove-effect then need no new code.
- **Q3:** while a curve covers the editor cursor, the slider writes into the curve at the cursor.
- **Picker:** one "Automate ▾" menu in each card's header.
- **Gestures:** keep Ableton 12's click-add, drag and click-remove, with points winning over trim on a selected curve.
- **Lock:** leave curve edits unlocked, as clip edits are, and fix the plan's text.

## Staleness

| Plan cite | Now (`c41d81cb`) | Verdict |
|---|---|---|
| `model/with-partners` `model.clj:833-850` | `:706-725`; still symmetric `grouped` over `group-key`, then `fx-key`, then `group-key` | moved |
| move `:858-864`, "FX moves with press in time only" `:858-861` | `move-clips` `:727-753`; time-only partners = `ids` minus `lands` (`:730`, `:750`) | moved; the time-only mechanism a curve needs already exists |
| quantize never moves automation `:905` | `quantize-item` `:755-757` (`(= :automation (:type item))`) | moved |
| quantize uses with-partners `:946` | `quantize-clips` `:778-792` (`:789`) | moved; `quantize-items` gone, as the plan says |
| duplicate `:952-955` | `duplicate-clips` `:794-800` (`deep-copy-items` jointly, so links survive) | moved, true |
| delete `:1377` | `apply-op*` `:1175` `:delete-clips` with `with-partners` | moved |
| `add-track` `:1290-1304`, `move-tracks` `:1306` | `:1098-1112`, `:1114-1118` | moved. `add-track` appends to root or parent only; placing "just after t1" needs a second step (`item-tree/move-items`) |
| `update-effects` `:1319`; effect ops `:1394-1403` | `:1125-1131`; `:1191-1199` | moved |
| `apply-op` `:1555-1574`, `op-types` `:1446` | `:1338-1357`, `:1244-1253`; `op-label` `:1359` | moved |
| own beat / trim `model.clj:283` | `trim-start` `:221-238` (automation clamp `:232`); offset rule `normalize-take-keys` `:435` | moved |
| `finite-point?` `replay.clj:140-146` | `model/finite-point?` `model.clj:607` (replay calls it) | moved namespace |
| `chains/fresh-ids` `chains.clj:239-260` | `:191-216`; `deep-copy-item` `:218`, `deep-copy-items` `:227` | moved, true |
| `chains/flatten-chain` for `curve-key` | `:58`: **skips disabled items and groups** | wrong tool (Risk R4) |
| `:timeline/apply-op` `timeline.clj:193-201`, routed `:864`; `op-effects` `:186-191`; `view-assoc` `:72` | `handle-apply-op` `:149-154`, routed `:703`; `op-effects` `:143-147`; `view-assoc` `:56` | moved |
| show lock gates every `:timeline/apply-op` (`show_lock.clj:232`) | `wrap-show-lock` `:156`; `blocked-events` `:34-71` holds only the target and delete ops; **apply-op is not refused** | **wrong** (Risk R9) |
| `layout/automation-points` `:413-…`, `hit-test` `:474-517` | `:367-397`, `:428-472` | moved |
| `draw-clip!` `timeline_editor.clj:181-186` | `timeline/draw.clj:55-110`, curve `:86-91` (polyline only, no point handles) | moved file |
| "the canvas dispatches an op on release" | `timeline/canvas_input.clj` (NEW since `6cc63379`): `on-press` `:52`, `on-drag` `:88`, `on-release` `:96`, `on-hover` `:122` are pure and tested in `canvas_input_test` | plan should target this namespace |
| `gesture/start`, `update`, `finish`, `preview` `:51`, `:143`, `:186`, `:233` | `:45`, `:129`, `:169`, `:209` | moved |
| `inspector/no-light-section` `:183-199` | `:189-205`; automation gets **no timing grid** (`:202`) | moved |
| `device_chain.clj:39` effect-card | `:39` | true |
| `effect-parameter-editor` `:107` | `:69` | moved |
| `modulator-param-control` `:484`, `modulate-toggle` `:404-415` | `:359`, `:288-295` | moved |
| `param-slider` static value `parameter_controls.clj:125-131` | `static-value` `:125-131` | true |
| `playback.clj:46-74` | `clip-timing-ctx` `:50-75` | true (±4) |
| test `laser-show.events.timeline-handlers-test` | exists (`test/laser_show/events/timeline_handlers_test.clj`) | true |
| §8 A2.5 TestFX in `timeline-editor-test` | file is 1,375 lines; its canvas drags are `^:os-specific` (`:274-354`) | put the new test in its own ns, tagged `^:os-specific` |

**New since `6cc63379` that A2 should reuse or account for:**
- `canvas_input.clj` and `canvas_input_test`: where point-gesture dispatch lives.
- `draw.clj`: where point handles are drawn.
- `applied-value/applied-control` (`modulator_param_control.clj:289`): the slider commit path that a Q3 write-at-cursor rides on.
- The Ease In, Ease Out and Ease In-Out modulators (`modulators.clj:167-197`). With `:loop-mode :once` they already give a one-shot ramp from a clip's own beat 0, which is a partial answer the owner may not know about.
- The `:macro` ("Fader") modulator (`modulator_evaluators.clj:183`) together with fader automation items. That is parameter automation today, for two slots, by recording only.
- `replay/thin` (`replay.clj:392`): recorded fader curves are thinned, so click-to-remove on them is usable.
- `takes_walk_test`: a seeded walk over take ops, where curve links should be pinned.

## Risks

**R1. Blocker: per-item deep copies orphan clip curves.** The partner link is `:param {:effect e1}` → the clip holding `e1`. These ops rename `e1` inside the clip alone:
- `split-clip` (`model.clj:826-835`, `chains/deep-copy-item right`): the right half gets `e1'`, so the curve over it does nothing.
- `lay-down`'s Kept take (`:901-935`, `lane-copy` `:884`) on every `:replace` recording pass over the clip's track: `c1` is cut out, and its kept copy has `e1''`.
- `main-copy` (`:888`) on comp and Copy to Main Lane (`canvas_input.clj:156-162`).
- `:duplicate-take`.

The curve is on another track, so none of these per-track ops can carry it. Invariant 6 ("copies keep their links") fails, and the parameter silently drops to its static value. The fix inside the plan's design is a cross-track rewrite in each of the four ops, plus pins in `takes_walk_test`. The costs: about 80–120 lines, it spreads the partner concept into the take code, and recording a pass would then also cut a curve on a track the pass never armed. **This is the main input to Q1.**

**R2. Blocker: the partner group goes both ways.** `grouped` (`:691-704`) is a symmetric closure, so §7.4's "removing a curve is Delete" deletes `c1` with it (`:1175`). Selecting just the curve to nudge it also drags the clip. The partner rule must be one-way (clip → curve), or the curve can never be deleted alone.

**R3. Should-fix: `delete-tracks` (`:1085-1096`) removes clips directly, without `with-partners`.** Deleting t1 removes c1 but leaves a2. Track effects have the same problem: deleting the track leaves its curve. The plan handles only `:remove-effect`. Either make orphan removal a `normalize-timeline-cue` invariant (every `:param` curve's effect exists in the show), or extend `delete-tracks`.

**R4. Should-fix: `curve-key` "at any depth, `chains/flatten-chain`"** (§4) uses a function that drops disabled effects and groups (`chains.clj:58-66`). While an effect is switched off, moving its clip leaves its curve behind. Walk with `tree-seq` or `find-path-by-id`, and include the effects of a group clip's child items.

**R5. Should-fix: trim doesn't follow.** `:trim-start` and `:trim-end` (`:1167-1172`) act on one clip id. Extend c1's end and the curve still stops at the old end, where the parameter jumps back to static. Trim c1 shorter and the curve hangs past it. The plan doesn't say which it wants.

**R6. Should-fix: Automate is invisible for every visual-renderer effect.** `custom-param-renderer` (`effect_param_ui.clj:39-248`) shows `modulator-param-control` rows only in Numeric mode or for unknown renderers. Scale (`shape.clj:45`, `:scale-2d`, `:default-mode :visual`), Translate, Rotate, Corner pin, the hue effects and RGB curves all open in Visual mode. So `#automate-x-scale` in §8 A2.5 isn't in the scene. In keyframe mode, `modulator-event-base` is nil (`effect_parameter_editor.clj:147`), so a keyframed effect gets no button either. See D3.

**R7. Should-fix: selecting the new curve hides the card the user clicked.** `selection-target` (`inspector.clj:51-75`) gives `:kind :automation`, and `device-chain` then shows its hint (`device_chain.clj:159-163`). After Automate, the effect's parameters vanish. Either keep the owner's card visible for a selected `:param` curve (the inspector could show the owner's effect card), or keep the selection on the clip.

**R8. Should-fix: editing resolution.** A track row is 36 px with a 3 px inset (`layout.clj:19-32`), so a curve is 30 px tall. That is about 0.033 of the range per pixel, or 0.13 per pixel for x-scale 0..4, under a name label and a 2 px top bar. Rows have one height per kind (`:track-h`, `:take-h`) and no per-track height. Points need either a taller row kind, a Shift fine drag (D4), or a numeric entry (D2).

**R9. Should-fix: the show lock claim is wrong.** `blocked-events` (`show_lock.clj:34-71`) refuses timeline target edits and show deletes only; `:timeline/apply-op` passes. Invariant 5's "Ops refused by the show lock leave the curve as it was" therefore tests nothing. And because `:edit/undo` *is* refused, an accidental curve edit under the lock can't be undone (true of every clip edit today). See D7.

**R10. Should-fix: point hits vs edge trims.** `edge-of` grabs up to 6 px at each edge (`layout.clj:418-423`). §7.4's new curve has its two points exactly on the edges, so §7.5's rows "on point 1" and "on an edge → trim" collide on every fresh curve. The plan needs a priority rule (D4).

**R11. Should-fix: snapping can't go through `apply-op`.** `apply-op` snaps only timing keys through `snap-opts`, and snapping every stored point would flatten recorded curves. The gesture must snap the one edited point, in **show** beats (`model/snap`, then own = show − start + offset), so it needs `:snap` in `gesture-view` (`canvas_input.clj:13-14`, which passes `:view`, `:rows` and `:selection` only).

**R12. Should-fix: point handles aren't drawn.** `draw.clj:86-91` strokes a polyline with no dots. `on-hover` (`canvas_input.clj:122-131`) gives "move" on the body. A2 needs handles on the selected curve, a hover state and a cursor for points. §4 doesn't list `draw.clj`.

**R13. Nit to should-fix: ids minted in the view's event map** (§6). No view in `src/laser_show/views` makes uuids at render; `views/components/gesture.clj:67` does it on a press, not in a description. A fresh uuid per render makes the description differ on every render. Let the model mint the ids, as `add-clip`, `add-effect` and `:insert-take` do (`:1185`, `:1192`, `:1040`). The handler then selects the item whose `:param` matches. Idempotence already comes from the rule that an existing curve is selected instead.

**R14. Nit: one curve per parameter isn't an invariant.** §7.3 has a2 and a4 on one parameter, and duplicating or splitting a curve makes more. "Selects the existing curve" then needs a rule: the one covering the cursor, else the latest start.

**R15. Nit: `model.clj` is already 1,405 lines.** A2 adds about 200 lines to it (ops, normal form, curve-key). Put the point normal form and the point helpers, shared by the model, gesture, inspector and Q3 handler, in a NEW `laser-show.timeline.automation`. §9's "no new namespaces" works against the 1,000-line rule here.

**R16. Nit: `#automate-<param>` isn't unique.** Two Scale cards both have `#automate-x-scale`, as `modulate-<param>` already collides. Scope ids by card index, as `timeline-device-remove-<idx>` is.

**R17. Nit: edge cases.** A track-effect curve on a show with no clips spans [0, 0), which `normalize-item` stretches to 0.0625 beats; give it at least the loop end or 16 beats. Several op labels ("Add Automation Point", "Move Automation Point") need an `:edit` hint on the op, because `:set-automation-points` carries only the whole vector. `duplicate-clips` offsets by the span of clip ∪ curve (`:797-798`), so a curve longer than its clip pushes the copy past the clip's end.

## Decisions

### D1: Where a curve lives (Q1)

**Options**
- **A. The plan's way:** an `:automation` item with `:param` on a new track under the effect's track. A clip effect's curve is the clip's partner.
- **B. Ableton-style lanes folded under the owner:** A's items, but the track carries `:automation-of t1`, and `layout/rows` draws it under t1 as a new row kind, with a lane header holding a parameter chooser.
- **C. An envelope on the effect instance:** `{:id e1 :effect-id :scale :params {…} :automation {:x-scale [[b v] …]}}`, read at the chain's own beat. That is a clip's own beat for a clip effect (`clip-timing-ctx` already gives `beats − start + offset`, `playback.clj:50-75`) and the show's window beat for a track or folder effect. A clip envelope is drawn over the clip body: `layout/automation-points` works unchanged on `(assoc clip :points pts)`, because its own-beat mapping is the clip's. A track envelope is drawn in a lane row under the track (B's row kind, display only).
- **D. A hybrid:** C for clip effects, A for track and folder effects.
- **E. (missed by the plan; exists today)** ∿ → Fader on the parameter, plus a recorded Morph curve. It works now, but for two slots only, and it can't be drawn.

**Pros**
- **A:** reuses the PR-P item: cut, comp, trim and record for the *curve*, and A1's index. One drawing path.
- **B:** curves sit next to what they drive, which is Ableton's layout. The marker keeps the curve off the owner's main lane, so takes, comp and audition on t1 don't touch it. Delete and move of t1 can bring its lanes along.
- **C:**
  - Every clip op already carries the envelope with its effect, because `fresh-ids` renames the effect and its envelope together: split, Kept take, comp, Copy to Main Lane, duplicate, delete, trim, move to another track, quantize, remove-effect, delete-tracks and show duplicate.
  - It needs no partner rule, no orphans, no new track, and no `:params` replay index (it also shrinks A1).
  - An envelope is never shorter than its clip.
- **D:** keeps A's arrangement item for track effects, where A has no partner problems.

**Cons**
- **A:**
  - It fails R1–R5. Fixing them costs about 150–250 more lines across `split-clip`, `lay-down`, `comp-take`, `:duplicate-take`, `delete-tracks` and trim, plus walk pins.
  - One track per parameter clutters the arrangement.
  - The curve is only 30 px tall (R8).
- **B:**
  - It costs A's price plus the lanes: rows, a header row (the take lanes' `take-header-row`, `header.clj:373-413`, about 40 lines, is the pattern), guards in gesture, `canvas_input`, drop and `insert-track`/`first-leaf-track`, and `delete-tracks`/`move-tracks` carrying lanes.
  - That is about +150–250 lines in 6–7 files (`layout.clj`, `header.clj`, `gesture.clj`, `canvas_input.clj`, `drop.clj`, `timeline_editor.clj`, `model.clj`).
  - It doesn't fix R1 for clip effects. If instead the curves sat on t1's main lane, `lay-down` (`:903`, `main?`), `takes/plays?` audition (`takes.clj:114-125`) and `backed?` would cut, kept-take or silence them: roughly 12 call sites to exclude.
- **C:**
  - It is a second time source for parameters, beside keyframes, and the owner must accept that an envelope belongs to its clip. That is Ableton's clip-envelope model; their arrangement lanes are for track devices.
  - It doesn't reuse PR-P's item for param curves, and recording into envelopes is later work.
  - Track envelopes need B's lane row, about 150 lines, and can't be cut or comped as items.
  - The per-frame lookup sits in the effect transducer (A1's lane).
- **D:** two render paths and two edit ops, so the plan's own objection to clip envelopes applies to D, not to C.

**Recommendation: C**, in two steps. First, clip envelopes edited on the clip body. Second, track and folder envelopes in a lane row under the track. C removes the whole class of link bugs (R1–R5) in a codebase whose central clip ops (takes, comp, split, record) copy clips one at a time. It also costs fewer lines than A with its fixes. If the owner wants items (A), make partners one-way and budget the R1–R5 fixes into A2.

### D2: Touching an automated parameter (Q3)

**Options**
- **a. The plan's way:** the slider edits the static value used outside the curve.
- **b. Ableton's override:** editing switches the curve off until Re-Enable.
- **c. Write at the cursor:** while a curve covers the editor's cursor beat, the slider and field add or move a point there, and show the curve's value at the cursor. Outside every curve, the static value.
- **d. (missed)** Disable the slider while automated, with "Automated · Show curve".
- **e. (missed)** Trim the whole curve: shift every point by the delta (Reaper's trim; a cousin of Q2's offset mode).

**Pros**
- **a:** no new code.
- **b:** familiar to Ableton users.
- **c:** precise numeric entry, which makes up for the 30 px canvas (R8). The device chain becomes a curve editor at the cursor. It reuses `:timeline/set-cursor-beat` state and the `applied-control` commit.
- **d:** honest, and the cheapest.
- **e:** keeps the curve's shape.

**Cons**
- **a:** the default curve covers the whole clip, or the whole show for a track effect (§7.4). The slider then changes nothing anywhere, so it looks broken.
- **b:** a show has no live grab to override from, and an override state per show and parameter adds session state and UI for little gain.
- **c:** about 40–60 lines: the handler finds the curve and computes the points. A slider drag needs a `:history/coalesce-key` (`timeline.clj:317` is the pattern) to stay one step. The cursor must be visible.
- **d:** the parameter can't be edited from the chain at all.
- **e:** it hides where the values come from, and clamping at the range edges distorts the curve.

**Recommendation: c**, falling back to d when the cursor is outside every curve's span. The editor already has a cursor, and numeric entry is what a 30 px lane can't give.

### D3: How a user picks "any parameter"

**Options**
- **a. The plan's way:** an Automate button on each number row.
- **b.** A parameter chooser in the lane header, like Ableton's device and parameter choosers.
- **c.** Both.
- **d. (missed)** One "Automate ▾" menu button in each device card's header (`device_chain.clj:50-77`), listing the card's `:float` and `:int` parameters that have a range, with the automated ones ticked. Choosing one makes or selects its curve.
- **e. (missed)** "Automate" in the clip's context menu (`canvas_input/clip-menu-items`), listing every effect parameter on the clip.

**Pros**
- **a:** sits beside ∿.
- **b:** switching a curve between parameters in place.
- **d:**
  - It works for every renderer (R6) and in keyframe mode, with one control and one `:id` per card.
  - It touches neither `modulator_param_control.clj` nor `effect_parameter_editor.clj`, so no prop is threaded through 3 namespaces.
  - About 30 lines.
- **e:** reachable from the canvas.

**Cons**
- **a:** invisible in Visual mode for 7+ effects and in keyframe mode (R6). It threads `:automate` through `effect-parameter-editor`, `effect-param-ui` and `modulator-param-control`, and makes the rows wider.
- **b:** only exists once lanes do (D1 B or C's second step). For clip effects with many clip instances it would have to pick an *instance*, which is why Ableton uses clip envelopes there.
- **d:** one more click than a row button.
- **e:** adds a second entry point.

**Recommendation: d now, with b in C's track-lane step** to switch a lane's parameter. d covers every effect with the least code. Mark automated rows (a lit dot) in A3.

### D4: Point editing gestures

**Options**
- **a. The plan's way (Ableton 12, Draw Mode off):**
  - A click on the body adds a point at the pointer's value.
  - A drag on a point moves it.
  - A click on a point removes it.
  - A drag on the body moves the clip.
- **b.** Double-click to add, so a single click can't add.
- **c.** Ableton's background drag selects points (a marquee) instead of moving the clip.

These sub-choices apply to a and b:
- **Snap:** Ableton snaps the beat, and Alt/Cmd bypasses it. Here Shift is no-snap (`gesture.clj:136`), and Alt starts a range (`gesture.clj:62-63`).
- **Fine drag:** Ableton uses Shift.
- **Multi-select:** not in the plan.

**Pros**
- **a:** Ableton 12 click-to-delete matches: the manual says a click on a line creates a point and a click on a point deletes it (v11 also allowed a double-click off the line). It is one gesture kind on top of today's.
- **b:** no accidental points.
- **c:** multi-point edits.

**Cons**
- **a:** a click on a selected curve no longer collapses a multi-selection (`gesture.clj:85`, `:collapse-on-click?`). Points on the edges hide the trim (R10).
- **b:** the double-click timing doesn't exist in the gesture machine.
- **c:** clashes with the clip-move drag that every other item uses.

**Recommendation: a, with these rules:**
1. Points are live only when the curve is the **sole** selection. Otherwise today's select and collapse apply.
2. On that curve, a point within 5 px wins over the edge. Trimming moves to the top 8 px band and to the inspector's Start and Length fields, which `no-light-section` must then show for curves (`:202`).
3. A point's beat snaps in show beats (R11) and is clamped between its neighbours.
4. Shift means no snap and also ¼ vertical speed, to keep the repo's Shift meaning.
5. Multi-select of points is deferred to A3: the op already takes the whole vector, so no new op is needed.
6. Dispatch lives in `canvas_input`, with its own pure tests.

### D5: The partner rule and its edge cases

**Options**
- **a. The plan's way:** symmetric groups through `with-partners`.
- **b.** One-way: a clip pulls its curves; a curve alone moves and deletes alone.
- **c.** Moot under D1 C.

**Pros**
- **a:** reuses `grouped`.
- **b:** Delete on a curve deletes just the curve (R2). It matches FX-with-press for time-only moves (`lands`, `:730`).
- **c:** no rule at all.

**Cons**
- **a:** Delete or nudge on a curve hits the clip (R2). It doesn't cover split, takes, comp, delete-tracks, trim or disabled effects (R1, R3–R5).
- **b:** needs a second, directed pass in `with-partners`, plus every fix in R1, R3, R4 and R5.
- **c:** depends on D1.

**Recommendation: c. If D1 stays A, choose b**, with:
- orphan removal as a normalize invariant;
- `curve-key` walking disabled effects too;
- trim-end of the clip extending a curve that ended with it;
- split and take ops copying the partner curve with a joint `fresh-ids`;
- `takes_walk_test` gaining a curve.

### D6: Undo granularity

**Options**
- **a. The plan's way:** one op per gesture release, and Automate as one op (track plus item).
- **b.** As a, plus slider writes (D2c) coalesced by `[:timeline/automation curve-id]`.

**Pros**
- **a:** it is today's machinery. `apply-op` returns the cue itself on a no-op release, so no empty step is made (`:1352`).
- **b:** a slider drag becomes one step.

**Cons**
- **a:** one generic label ("Edit Automation") unless the op carries an `:edit` kind (R17).
- **b:** coalescing windows can merge two separate drags made within the window.

**Recommendation: b**, with labels Add, Move and Delete Automation Point, and Automate X scale.

### D7: The show lock

**Options**
- **a.** Curve edits are unlocked, like every clip edit today.
- **b.** Refuse `:timeline/automate-param` and the point ops under the lock.
- **c.** Refuse all timeline document edits under the lock.

**Pros**
- **a:** consistent, with no code.
- **b:** protects a running show.
- **c:** coherent with the refusal of undo.

**Cons**
- **a:** an accidental edit can't be undone while the lock is on (R9).
- **b:** it would be the only timeline edit locked, which makes it arbitrary.
- **c:** it is out of PA's scope and changes how the editor works.

**Recommendation: a.** Fix §6 and invariant 5, and raise c with the owner as a separate question.

## Missing decisions

1. **Does a clip's curve follow its clip's trim and split** (R5, R1), or only its moves? Under D1 C the answer is yes, for free.
2. **What the detail panel shows for a selected param curve** (R7): the owner's effect card, or a "Go to effect" link.
3. **Curve height:** a taller row kind, a per-track height, or rely on the D2c numeric entry (R8).
4. **When the auto-made track goes** (D1 A or B): should removing the last curve, or the effect, delete the track Automate made? Today the plan leaves an empty track behind.
5. **Several curves on one parameter** (R14): allowed, and which one Automate selects.
6. **Does a recording pass over the clip's track touch its curves?** Under A it orphans them (R1). Under C the curve rides with the clip into the Kept take.
7. **Visual-mode parameters:** after Automate on, say, Scale's X, does the card stay in Visual mode with the visual editor ignoring the curve, or switch to Numeric the way an active modulator does (`effect_param_ui.clj:87-94`)?
8. **Should the show lock refuse timeline document edits generally** (D7 c)?
9. **The existing ways to do this:** whether to point the owner at Ease In-Out `:once` and ∿ Fader with a Morph curve as interim answers, and whether PA should replace them or document them.
10. **Test placement:**
    - Point gestures in `canvas_input_test` and `gesture-test`.
    - The TestFX path in a NEW `laser-show.ui-test.timeline-automation-test`, tagged `^:os-specific` (it drags on the canvas).
    - The partner and envelope links pinned in `takes_walk_test` (`TAKES_FUZZ_SEEDS`).
