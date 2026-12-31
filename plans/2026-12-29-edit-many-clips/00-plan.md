# Edit many clips at once

**Status:** In progress: all five phases built (2026-12-30); 1, 3, 4 and 5 wait for the gate   **Last verified against:** a6098c2b8
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-28-timeline-user-walks #1; 2026-12-03-ux-review TS-9 (a drag changes track only for one clip)

**The owner decided (2026-12-29):** D1 is A.

## Start here

Select several clips and set their colour, length, target and settings together; trim them together; put one effect on all and edit it once; drag them to other tracks together. Five phases, in order of use. Each ships alone; phase 4 needs phase 3. All five are built (As built, at the end). **Next is** the gate, then walks E2, P1 and E5.

Tier 1 by its paths: no saved key, wire format, add-on API or safety file changes. It uses the full template because it has five phases. Paths are under `src/laser_show/`; `tl/` is `views/components/visual_editors/timeline/`.

## 1. Current behaviour

All *Read* at the commit above; nothing was run.

- **The panel.** With two or more clips selected, `selection-target` gives `{:kind :clips :ids}` (`tl/inspector.clj:69`) and `clips-section` (`:216`) shows the count, Convert when there are MIDI notes, and Delete.
- **The effects side** asks for one clip (`tl/device_chain.clj:288`). The browser's `add-event` knows only `:clip` and `:track` (`tl/browser.clj:30`), so with several selected a double-click on an effect sends an event with no target, and the handler ignores it silently (`events/handlers/timeline.clj:455`).
- **An effect dropped on a selected clip** goes to that clip only, and the selection shrinks to it (`tl/drop.clj:55`, `:select-target?`).
- **Trimming** sends one `:clip-id` (`tl/gesture.clj:474`, `:475`), though the other clips stay selected.
- **Dragging to another track** works for one clip only (`tl/gesture.clj:462`). It was made that way: `gesture-test/drag-under-the-last-row-makes-a-track-test` pins "several clips keep their tracks".
- **A click on a clip's body** starts `:clip-time-select` (`tl/gesture.clj:212`, `:260`). On release (`:560`), Ctrl replaces the selection and Shift extends a time selection. On the title strip, Ctrl toggles and Shift adds.

**Where the report is off**
- "Can only be deleted" is too strong. Quantize, split, deactivate, nudge and a move in time already act on every selected clip. Cut, copy, duplicate and Alt-drag did too, but also on every other clip in the rectangle around them, until `tech-debt-sweep` item 1.1 made them take the selected clips alone. What's missing is their settings, trims, effects and tracks.
- A shared colour wouldn't have helped E1: its clips were grid cues, which have no colour of their own. Length and trimming would.

**One fact that shapes phase 4.** In First Light all 20 "Spinning spiral" clips carry the same rotation effect, equal but for its id, including the 8 that E5 had to slow down. Sharing equal effects is enough for that job.

## 2. Root cause

The ops and events behind these controls name one clip. The panel has nothing to say for several because nothing works out what they share.

## 3. Reuse / extend

| Existing (file:line) | How it's reused |
|---|---|
| `param-controls/preset-param-sections`, `color-picker` (`views/components/parameter_controls.clj:439`, `:205`) | Same controls, plus a "mixed" look |
| `target-control/target-field` (`views/components/target_control.clj:168`) | Same chip, plus "Mixed" |
| `item-param-spec`, `color-value` (`events/handlers/chain/params.clj`) | Which clips a change fits; a safe colour |
| `:move-clips`' shared delta and `with-partners` (`timeline/model.clj:649`, `:635`) | The model for trimming by one delta; recorded presses still follow their clips |
| `region/lane-order` (`timeline/region.clj:18`) | Track spacing in phase 5 |
| `effect-parameter-editor` (`views/components/effect_parameter_editor.clj`) | The shared card is the ordinary editor |
| `wrap-effect-instance-target` (`events/handlers/chain/helpers.clj:65`) | Finds each clip's own effect in phase 4 |

**NEW `timeline/clip_settings.clj`** (pure): what a set of clips shares. The panel, the browser and the device chain all need the same answer, and `timeline/model.clj` is already 1,434 lines.

## 4. Changes, by phase

Ops and events change outright from one id to a set (`:clip-id` to `:clip-ids`), and every caller and test moves in the same commit. A single clip sends a set of one. The view puts the ids in the event; the handler drops any that are gone.

### Phase 1: the panel for several clips

- **`clip-settings/shared [cue ids explain]` NEW** gives what the panel draws (§7). Clips keep the show's item order, and "the first" always means that order.
- **`timeline/model.clj`:** `:trim-end`, `:set-clip-target` and `:set-clip-params` take `:clip-ids`. Undo labels count: "Edit 9 Clips", "Trim 9 Clips", "Change Target of 9 Clips".
- **`events/handlers/timeline.clj`:** `handle-update-clip-param` (`:433`), `handle-update-clip-color` (`:440`) and `handle-set-clip-target` (`:320`) take `:clip-ids`. A param goes only to clips whose spec for it equals the first's; a colour only to clips that have one. The event keys stay, so the show lock still refuses `:timeline/set-clip-target` (`events/show_lock.clj:40`) with no change there.
- **`tl/inspector.clj` `clips-section`,** top to bottom:
  - **Length**, in beats. It sets every selected item but presses, which are instants.
  - **Target**, for clips that make light. FX items, presses, blackouts and notes have none.
  - **Color**, when any clip has one. If some don't, it says "7 of 9 clips".
  - **PARAMS**, when every light-making clip is the same preset. Its words, its file and its Looks stay out: those are what a clip draws (`2026-12-29-replace-clip-content`).
  - Convert and Delete, as now.
- **Mixed values** (`parameter_controls.clj`): the controls get the first clip's params and NEW `:mixed`, a set of keys. No marker value ever goes in the params themselves.
  - A number box reads "Mixed" and its slider sits at the first clip's value.
  - A choice is empty, with the prompt "Mixed". A check box is indeterminate.
  - The colour picker shows `Color/TRANSPARENT`, no palette colour, with "Mixed" beside it. Showing the first clip's red instead could make a pick of that same red send nothing.
- **`slider-source-id` (`parameter_controls.clj:43`)** also reads `:clip-ids`, so a slider held while the selection changes ends its press instead of writing to other clips.

### Phase 2: click anywhere on a clip, and trim together

- **`tl/gesture.clj` `finish`:** a click on a body, with no drag, does what the title strip does: Ctrl/Cmd toggles the clip, Shift adds it, and the insert marker stays put. One exception: with a time range selected, Shift-click still extends the range. `start` notes that from `region/active-time-selection?`. Drags on a body don't change.
- **Trims** carry `:clip-ids` as moves do (`:277`), without presses, plus `:anchor-id`.
- **`timeline/model.clj`:** `:trim-start` and `:trim-end` snap and clamp the dragged clip, then move every other clip's edge by the same amount. Each clip stops at its own limit. `:trim-end` with `:length` still sets one length for all. As with one clip today, a clip trimmed over its neighbour doesn't cut it.

### Phase 3: one effect on all

- **`:timeline/add-effect-to-item`** takes `:target-item-ids` in place of `:target-item-id`, and op `:add-effect` takes `:clip-ids`. Each clip gets its own copy with its own id. Items that can't hold an effect are skipped (`takes/no-own-light-types`). Undo label: "Add Effect to 6 Clips".
- **`tl/browser.clj`:** double-click or Enter adds to every selected clip, and the hint reads "Adds to 6 clips".
- **`tl/drop.clj`:** a drop on a selected clip, or on the effects area, goes to all of them and keeps the selection. A drop on an unselected clip goes to that one, as now. The preview's `:highlight-clip` becomes `:highlight-clips`, a set, so every clip that will change is outlined; `timeline_editor.clj:217` draws it and `drop-at` (`:281`) passes the selection.
- **`tl/device_chain.clj`:** the empty hint for several clips says how to add one to all.

### Phase 4: edit that effect once, for all (needs D1)

- **`clip-settings/shared-effects [cue ids]` NEW** pairs the first clip's nth effect of a kind with the nth of that kind in each other clip. A pair is **editable** when the effects are equal but for `:id` and none has automation, a drawn modulation curve, or keyframes switched on. Otherwise its card has its name, on/off and remove, and says "Set differently, or automated. Select one clip to edit it."
- **The card** is `effect-parameter-editor` with NEW `:shared-with`: the other clips' `[{:owner-id :effect-instance-id}]`. The card leaves out the keyframe panel, + Automation, ◆ and the move buttons.
- **`chain-paths/address-keys` NEW** replaces the same `select-keys` list copied in `effect_param_ui.clj:17` and `keyframe_modulator_panel.clj:339` and `:411`. It gains `:shared-with`, as do `field-event` (`modulator_param_control.clj:28`), the editor's colour event (`effect_parameter_editor.clj:63`) and `slider-source-id`.
- **`chain-helpers/wrap-shared-effect` NEW**, a pipeline step just outside `wrap-effect-instance-target` in `inner-pipeline` (`events/core.clj:704`). For an event with `:shared-with` it runs the handler for the named effect, then for each other one on the state so far. One event stays one undo step, and a slider drag stays one. It returns the first run's other effects, with `:history/recording`'s `:moves` joined. An effect that's gone is skipped.
- **`marker-edit` (`events/handlers/chain/core.clj:55`):** no `:points?` for an event with `:shared-with`. Otherwise a clip whose ◆ was left on would get a curve point while the others got a value.
- Ops `:remove-effect` and `:set-effect-enabled` take `:clip-ids` and `:effect-instance-ids`.

### Phase 5: drag several clips to other tracks

- **`tl/gesture.clj:462`:** with several clips, the row under the pointer gives `:to-track`. A take row gives its track. A folder row and the space under the last row still change no track. If any selected clip is on a take lane, tracks don't change.
- **`timeline/model.clj` `move-clips`:** `:to-track` says where the **dragged** clip lands, and every other clip moves by the same number of tracks in `region/lane-order`. The shift stops where the topmost or bottommost clip would leave the show, so spacing is always kept. For one clip that is today's result. Recorded partners and track automation follow the rules already there (`:652`, `:674`).
- Tracks in a closed folder count, so a clip can land in one. The drag preview shows it, being the same op.

## 5. State placement

No new app state, saved or session. The selection stays at `[:ui :timeline-editor show-id :selection]`, written by `:timeline/select-items`. New, Open and undo treat it as they do now. `:clip-ids` and `:shared-with` live only in event maps.

## 6. Events and effects

| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:timeline/update-clip-param`, `:timeline/update-clip-color` | Yes, now `:clip-ids` | `tl/inspector.clj:174` to `:176`, `clips-section` | Yes |
| `:timeline/set-clip-target` | Yes, now `:clip-ids` | `tl/inspector.clj:154`, `clips-section` | Yes |
| `:timeline/apply-op` (`:trim-start`, `:trim-end`, `:move-clips`) | Yes | `tl/canvas_input.clj` `on-release`, `beats-field` | Yes |
| `:timeline/add-effect-to-item` | Yes, now `:target-item-ids` | `tl/browser.clj:30`, `tl/drop.clj:55` | Yes, but for the random ids it makes today |
| `:chain/*`, `:modulator/*` with `:shared-with` | Key is NEW | The shared card | Yes |

No new side effects.

## 7. Data examples and invariants

```clojure
;; clip-settings/shared: a red circle and a blue circle, 4 beats each, one aimed Left
{:count 2 :length 4.0 :length-ids #{:a :b}
 :target {:ids #{:a :b} :mixed? true}
 :color {:ids #{:a :b} :of 2 :mixed? true}
 :params {:ids #{:a :b} :preset-id :circle :values {:radius 0.5 …} :mixed #{:red :blue}}}

;; a circle, a square and a grid cue: no :params; colour for two of three
{:count 3 :color {:ids #{:a :b} :of 3 :mixed? false} …}

{:event/type :timeline/update-clip-color :show-id s :clip-ids #{:a :b} :color [1.0 0.0 0.0]}
```

| Selected clips `[start length]` | Edit | After |
|---|---|---|
| a `[0 4]`, b `[16 4]` | a's end dragged +12 | a `[0 16]`, b `[16 16]` |
| a `[0 4]`, b `[8 1]` | a's end dragged −2 | a `[0 2]`, b `[8 min]`: b stops at `takes/min-clip-length` |
| a `[2 4]`, b `[1 4]` | a's start dragged to 0 (−2) | a `[0 6]`, b `[0 5]`: b stops at 0 |
| a on track 1, b on track 3, of 5 | a dropped on track 2 | a on 2, b on 4 |
| the same | a dropped on track 5 | a on 3, b on 5: held where b still fits |

**Invariants**
- A change reaches exactly the clips the panel counted, or fewer if some are gone; never an unselected clip.
- One edit is one undo step, whatever the number of clips.
- A set of one gives today's result for every op.
- A refused or bad value (NaN, Inf, text) changes no clip.
- After a shared-card edit the effects are still equal but for their ids.
- After a drag, the clips' track spacing and time offsets are what they were.

## 8. Tests (existing vars first)

**Phase 1**
- `timeline.clip-settings-test/shared-test` **NEW**, unit: the §7 cases, plus a press, an FX item and a note in the selection, and a NaN param.
- `timeline-handlers-test/update-clip-param-test`, `update-clip-color-test`, `set-track-and-clip-target-test`: rows for several clips, one that's gone, one without a colour.
- `model-test/trim-end-to-a-length-test`, `op-label-test`: several clips.
- `inspector-test/several-clips-panel-test` **NEW**: "Mixed" shown, and each control's event carries the ids.
- `applied-controls-test/timeline-window-test`: the new controls.
- `ui-test.timeline-editor-test/recolour-several-clips-test` **NEW**, the main path: select two clips of different colours, pick the first one's own colour, both have it, and one undo restores both.

**Phase 2**
- `gesture-test/a-click-in-a-clips-body-selects-it-test`: Ctrl, Shift, and Shift with a time range. `gesture-examples-test`, `preview-equals-commit-test`: a trim of two.
- `model-test/trim-several-test` **NEW**: the three trim rows of §7. `random-op` and `takes_walk_test`'s `gen-step` trim up to two clips.

**Phase 3**
- `drop-test/effect-on-clip-targets-clip-test`, `chain-drop-needs-single-target-test` (renamed: several clips now take one), `timeline-handlers-test/add-effect-with-index-and-select-target-test`, `effects-refuse-items-that-make-no-light-test`, `drop-is-one-undo-step-test`: rows for several, with distinct effect ids.

**Phase 4**
- `clip-settings-test/shared-effects-test` **NEW**: equal, different, automated, missing on one clip, two of a kind.
- `chain-helpers-test/shared-effect-edit-test` **NEW**, through the pipeline: a slider, a colour, Modulate on and its Period each reach every clip in one undo step; a clip that's gone; ◆ left on for the first.
- `device-chain-test/device-cards-test`: the shared card's `:shared-with`.

**Phase 5**
- `model-test/move-several-across-tracks-test` **NEW**: the two track rows of §7, a track in a folder, a recorded press with its clip. `drag-under-the-last-row-makes-a-track-test` keeps its case below the rows. `gesture-test/move-between-lanes-test`: several clips onto another track.

Every phase updates the README's timeline section in the same commit. No phase changes rendering, so none needs a contact sheet.

**Walks to run again** (`.agents/skills/ui-walk/jobs/timeline/`). Inputs are from the second try; targets are estimates from what each walker said was wasted.

| After phase | Walk | Inputs now | Should drop to |
|---|---|---|---|
| 1 | **E2** | 54 | about 30 (27 clicks of recolouring become 3) |
| 2 | E1 | 68 | about 56 |
| 4 | E5 | 33 | about 23 |
| 4 | **P1** | 52 | about 25, with no folder built |

## 9. Out of scope / alternatives considered

- **Swapping what clips draw**, and what a look dropped on a clip does: `2026-12-29-replace-clip-content`. It also needs `:highlight-clips` and the selection passed to `tl/drop.clj`; whichever lands second uses the first one's.
- **Right-click selection and menus:** `2026-12-29-time-commands-menu`. **Typing in Period:** `2026-12-29-keyframe-period`. **Keys after typing a Length:** `2026-12-29-editor-keyboard-focus`.
- **Colouring what's inside a grid cue:** one clip can't do it either.
- **Alt-drag of several clips to other tracks:** it copies through the region code, row by row (`handle-copy-move-clips`, `events/handlers/timeline/region.clj`), so it keeps its tracks. Copy, then drag.
- **Selecting by time range:** the panel follows selected clips, not a time selection.
- **Same-named settings across different presets** (Size on squares and stars): ranges differ, so only colour is shared.
- **Editing effects that differ:** rejected for now. Keyframe and curve edits go by index, so on effects of different shapes one edit could mean two things.
- **Copying the first clip's whole effect over the others after each edit:** rejected; it would overwrite settings nobody touched.
- **Refactor, not replace:** ops and views are extended in place.

## Question for the owner

**D1. When you put one effect on six clips, how closely should the six stay tied?** Blocks phase 4.
- **A ★ Edited together while selected together.** Each clip has its own copy. Select the six again and one change reaches all; select one and you change only that one. Nothing new is saved in the show, and it matches how colour and length will work. The cost: change one clip alone and the six no longer match, so that effect can't be edited together until they do.
- **B Tied for good.** Changing the effect on any one of the six changes it on all, even with one selected. This is what P1's walker asked for. The cost: a new kind of saved link, with rules for copy, split and paste, and its own plan. A folder's effect already does this for whole tracks.
- **C Not tied.** Stop after phase 3. The cost: P1's "twice as fast" is six edits.

Reply "★", or name the letter you'd rather have.

## As built

**Phase 2** (2026-12-30, `64b9f8074`, branch `timeline-fewer-clicks/clips`). The faults were as written.
- **Tests,** focused, all green: `gesture-test`, `canvas-input-test`, `inspector-test`, `model-test`, `take-edits-test`, `automation-test`, `takes-walk-test` (default seeds), `timeline-handlers-test`, `applied-controls-test`, `open-sweep-test`, `comments-test`, and TestFX `timeline-editor-test`, `timeline-automation-test`, `timeline-record-test`, `keyframe-visual-test`. Red first: 21 failures and 3 errors. kondo and reflection clean. The full suites and a 200-seed walk haven't run.
- **What differed:**
  - Phase 1's part of the trim ops came with it: `:trim-end` with `:length` takes `:clip-ids` (the inspector sends a set of one), and the undo label counts ("Trim 9 Clips").
  - A trim to a beat needs `:anchor-id` among `:clip-ids`, else it changes nothing.
  - Ctrl- or Shift-click on a take's clip with a range on the main lane comps it, as its title does.
- **For phase 3:** `:highlight-clips` and the selection in `drop-target` are there (`2026-12-29-replace-clip-content`).
- **Left:** walk E1 again.

**Phase 1** (2026-12-30, `442a6e9ec`, branch `timeline-panel/clips`). The faults were as written.
- **Red first,** the new tests on the old `src/`: 29 failures and 1 error in 219 tests.
- **Tests,** focused, all green: `clip-settings-test`, `timeline-handlers-test`, `model-test`, `takes-walk-test`, `inspector-test`, `applied-controls-test`, `target-control-test`, `parameter-controls-test`, `modulator-param-control-test`, `show-lock-test`, `open-sweep-test`, `chain-editor-subscriptions-test`, `step-grid-desc-test`, `zones-desc-test`, `comments-test`, `or-defaults-test`, and TestFX `timeline-editor-test`, `color-picker-test`, `step-grid-test`, `dark-controls-test/escape-blacks-out-from-every-focus-owner-test`. kondo and reflection clean.
- **What differed:**
  - `shared`'s parts each carry their own `:ids`: `:length {:ids :beats :mixed?}`, and `:target` has `:own` and `:inherited` when they agree. `:of` is gone: the panel counts against `:count`, so "2 of 3 clips" agrees with "3 clips selected".
  - Colour stays out of the fold's settings, as it has its own row above them.
  - A target that no clip sets is still "Mixed" when their tracks send them to different places.
  - A setting whose value isn't finite is now refused. A slider's NaN got through before.
  - `:timeline/apply-clip-look` keeps its one `:clip-id`: Looks are left out for several.
- **Escape** with several clips selected clears the selection first (from a number box: leaves the box, then clears), and the next press is BLACKOUT. The dark-controls test has a row for it (`:cancels`).

**Phase 1, after its review** (2026-12-30, `brief-fixes3.md`, lane A). Each was red first.
- A clip's whole-number setting stays one from its slider: the NaN check above had made 64 into 64.0.
- The panel and the edit ask one `has-color?`, in NEW `animation/param_specs.clj`, where `item-param-spec` now is.
- **Custom Color from "Mixed"** was worse than a hidden swatch: the whole dialog was a checkerboard at 0 % opacity (seen headless). A mixed picker now holds an opaque near-white that no palette has, with its swatch hidden, and the dialog opens on it.
- **Master** (`cadfeb796`) brought one current selection (`tc/select-clips`): adding an effect to several clips, and revealing one, use it. Its test cuts are kept.
- **Tests,** focused, after merging master: 404 unit tests and TestFX `timeline-editor-test`, `timeline-record-test`, `color-picker-test`, `dark-controls-test` (88), all green; kondo and reflection clean. The full suites haven't run.

**Phase 5** (2026-12-30, `58d1216d5`, same branch). As written.
- **Red first:** 2 failures in `gesture-test`; `model-test` had no `model/landing-track`.
- **Tests,** focused, all green: `model-test`, `take-edits-test`, `takes-walk-test` (default seeds), `automation-test`, `region-test`, `gesture-test`, `canvas-input-test`, `timeline-handlers-test`, `open-sweep-test`, `comments-test`, and TestFX `timeline-editor-test`. kondo and reflection clean.
- **What differed:** the gesture sends the track the dragged clip really lands on (NEW `model/landing-track`), not the one under the pointer, so the track selected afterwards is right when the others held it back.
- **Master** (Linux's real-time priority, `4008c8f59`) changed nothing for either phase.
- **Left:** the gate and a 200-seed walk; walk E2 again.

**Phases 3 and 4** (2026-12-30, branch `timeline-panel/cards`). The faults were as written.
- **Commits:** `55b268293` (which clips an edit changes is one function), `2a208bbe4` (phase 3), `61c2d75e8` (phase 4), and the deslop.
- **Red first:** phase 3, 31 failures and an error in the unit tests, and the browser's hint in `timeline-effects-from-browser-show-in-detail-panel`. Phase 4, 16 failures and an error in `chain-helpers-test`, `model-test` and `effect-param-ui-test`: only the first clip changed, and with ◆ left on it got a point.
- **Green, focused:** `region-test`, `model-test`, `takes-walk-test`, `recording-walk-test` (default seeds), `take-edits-test`, `shared-effects-test`, `drop-test`, `canvas-input-test`, `device-chain-test`, `effect-param-ui-test`, `child-context-retention-test`, `chain-helpers-test`, `chain-params-handlers-test`, `keyframe-handlers-test`, `history-handlers-test`, `live-edits-test`, `events.core-test`, `show-lock-test`, `timeline-handlers-test`, `notes-test`, `builtin-show-test`, `comments-test`, `or-defaults-test`; the TestFX namespaces named in `2026-12-29-effect-cards-fold`. kondo and reflection clean. The full suites and 200-seed walks haven't run.
- **What differed:**
  - `region/clips-to-edit` takes the type test and returns the ids that will change; the menu, the outline and the edit all use it. `takes/note?` and `takes/takes-effects?` are two of the tests.
  - `shared-effects` is in a new `timeline/shared_effects.clj`: phase 1 was making `clip_settings.clj` on the other branch at the same time.
  - The effect ops take `:clip-ids` everywhere, one clip's card included. `:add-effect` names the new effects by `:new-ids {owner-id effect-id}`; `:remove-effect` and `:set-effect-enabled` take `:effect-instance-ids`.
  - A drop on the effects area with several clips selected adds at each clip's end, whatever card it is over: they don't share an order. With a time selection, a drop on a clip in it reaches every clip in it, as Replace does.
  - An effect that is off on some clips has a dash in its switch and counts as set differently; one click on the switch makes them alike.
  - Effect groups, and effects inside group clips, get no shared card.
  - A folded card that can't be edited shows ≠. With no effect in common, the row says so.
  - `effect-param-ui-test` renders the shared editor of every effect in three states and checks that each edit names the other clips.
- **Master since:** `4008c8f59` (thread priority on Linux) came in at the end; it changes nothing here. The focused tests pass on that tree.
- **After wave 3's review** (clips 3, structure 3 and 5):
  - What is switched off no longer counts as different: keyframes that are off, a modulator that is off (its static value counts), Advanced's clamp switched off and on again, and a setting that isn't stored where the other holds its default.
  - The card says what does differ: "X Scale is set differently.", "Keyframes are on in 1 of 2 clips.", "It is off in 1 of 2 clips. Click its switch to make them alike." `:why` replaces `:editable?`. A modulator switched on and off again leaves its middle as the value, so where that isn't the value the others have, the effect does differ, and the card names the setting.
  - That alone would have broken shared edits: with a switched-off modulator on some clips only, Modulate brought back one clip's old modulator and made a new one on the others, and the first clip's slider moved only the first. `shared-effects/aligned` gives each clip's setting the first's stored form first, when both play the same value.
  - `region/effect-takers` names the repeated call; `shared-effects` uses it too.
  - Red first: 11 failures (3 in `shared-effect-edit-test`), and 3 more rows of `shared-effects-test` with the comparison as it was.
  - Master at `aea89d117` came in: its `tc/select-clips` also drops the automation selected, and revealing a card or dropping an effect on a clip now does too. 18 unit namespaces and 4 TestFX tests pass on that tree.
- **Left:** walks P1 and E5 again.
