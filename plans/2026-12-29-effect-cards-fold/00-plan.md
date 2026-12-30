# Effect cards that fold, as Ableton's devices do

**Status:** Ready (2026-12-29)   **Last verified against:** 368f3988c
**Depends on:** none (editor-keyboard-focus P2 is built)   **Supersedes:** none   **Related findings:** none (the owner's request, 2026-12-29)

**Decided (2026-12-30):** go. The owner said "continue" with the recommendations in front of him, and it was read as a yes to them: say so if a detail comes up that he would want to choose.

Tier 1: a view and session-only UI state. Nothing saved, sent or safety-related changes. Read, not run. **Next is** P1, once the owner says go; there are no questions. Paths are under `src/laser_show/`; *editor/* is `views/components/visual_editors/timeline/`.

**Now.** Every card is 320 px wide (`css/timeline.clj`, `.tl-device`) and always open (`editor/device_chain.clj:127`). At 1280 px two fit beside the inspector, and a third all but its edge. With `2026-12-29-editor-preview` P1's picture there too, two will just fit. The row scrolls sideways. An effect group's card (`:193`) takes 320 px for one sentence.

**Ableton, from memory, not checked.** A double-click on a device's title bar folds it to a narrow upright strip with its on/off switch and its name on its side; another opens it. Some strips have a level meter. Live saves the fold with the Set. We copy the strip and the double-click. We differ in three ways: a visible chevron, since nothing hints at the double-click; marks for what moves the effect in place of a meter, since an effect has no level to show; and no saving.

## P1. Fold one card
- **The strip,** `folded-card` (**NEW**, `editor/device_chain.clj`), 36 px wide at the card's full height. `device-chain` (`:309`) picks it or `effect-card`, so a folded card builds no editor. From the top: chevron, on/off, marks, then the name turned to read downwards, with the full name as its tooltip. The name is last because it's what a short panel (160 px at least) may cut off. An effect that's off stays dimmed. ◆, + Automation, ◀ ▶ and ✕ need the card open.
- **The marks,** the timeline row's own (`editor/header.clj:643`): `● 2` curves playing, `○` one overridden by hand, `◆` keyframes on, `∿` a modulator on. The tooltip says each in words. They come from `waves/movers [fx]` (**NEW**, `timeline/waves.clj`, pure), as clips and tracks both need them and the row's answer exists only for clips. It shares one "curves playing" reader with `layout.clj:323` and `waves/waves`, which each have their own copy.
- **Folding:** a chevron at the left of the header, or a double-click on the header (primary button, `.isStillSincePress`, as `side_panel.clj:184`). Quick clicks on ◀ ▶ or the on/off box must not fold it: buttons should keep their own clicks (*unverified*, so tested).
- **What opens a card by itself:** asking for it. A click on the effect's name, bar or wave in the timeline, or **Show on Card**, sends `:timeline/reveal-effect` (`editor/header.clj:677`, `editor/canvas_input.clj:95`, `:345`), which now also opens the card before it scrolls there. An added effect has a new id, so it starts open. Editing in the timeline opens nothing: a click on a curve point or a pose, or **+** on the effect's row. Otherwise a card you folded to work in the lanes would keep coming back. A pose clicked on an unselected clip (`events/handlers/timeline/poses.clj:49`) still selects it and scrolls to the strip.
- **Handlers** (`events/handlers/timeline/automation.clj`): `:timeline/fold-cards {:show-id :effect-ids :fold?}` (**NEW**, pure), for one card or many; a nil id is ignored. `handle-reveal-effect` (`:252`) splits: `reveal` (**NEW**) selects and scrolls, and `on-clip` calls that; the event also unfolds.
- **Drops need no new code.** `chain-insert-index` (`editor/drop.clj`) goes by each card's middle, whatever its width, and the blue line is on the card's own border. The strip keeps the class `tl-device` and its `:user-data` id, so drops, the line and the scroll find it. Hovering doesn't open it. Cards themselves aren't dragged today; ◀ ▶ move them.
- **CSS:** `.tl-device.tl-device-folded`, both classes, so it wins over `.tl-device` whatever the rules' order.

## P2. Fold all
- A button at the right of the EFFECTS title, shown with two cards or more: **Fold all** while any is open, else **Unfold all**. It sends the same event with the ids on show, nested cards included.
- **No key.** No card can be selected, so a key wouldn't know which one to fold, and the canvas has the keyboard. The new buttons don't take the focus, like the card's others, so Space still plays.

**State.** `:folded-cards #{effect-id}` (**NEW**) at `[:ui :timeline-editor show-id]`, default in `editor_defaults.clj:20`, beside `:folded-groups`. The two handlers above write it; `timeline-subs/timeline-ui` reads it. `:ui` isn't in `domains/document-paths`, so a fold is no undo step and never marks the show unsaved. It follows the effect through selection changes, moves, and Remove then Undo. A copy, or the right half of a split, has new ids and starts open. New and Open reset it (`state/persistent.clj:273`). Which keyframe is picked and Visual/Numeric are kept by effect id elsewhere; only the card's scroll position is lost.

**Tests** (existing ones get rows first)
- P1: `timeline-handlers-test/edit-envelope-opens-its-clips-effects-test`: revealing a folded effect opens it and no other. `…/picking-and-editing-poses-test`: a pose picked on an unselected clip leaves its card folded. `drop-test/chain-insert-index-test`: spans `[[0 36] [42 36] [84 320]]`, x 50 → 1, 70 → 2, 300 → 3. **NEW** `waves-test/movers-test`: a curve, one overridden, keyframes on the beat and across X, a modulator, none, an unknown effect. **NEW** `ui-test.timeline-editor-test/effect-cards-fold-test`: a double-click folds; on/off works on the strip; another clip and back, still folded; the chevron opens it; two quick clicks on ▶ don't fold; the undo depth changes only for on/off and the move.
- P2: that UI test folds all, then unfolds all.
- Screenshots of strips at 300 and 160 px panel heights, on a clip and a track. README's timeline section gets a sentence.

**Order.** After `2026-12-29-editor-preview` P1, which takes the room this gives back (one open card and about eight strips fit beside it), and in the same lane, as both change this row. Before `2026-12-29-edit-many-clips` P3 and P4, which edit `device_chain.clj`: P4's shared card then folds by the first clip's effect id. Edit-many-clips P1 can land either side. `2026-12-29-detail-panel-clip` shares only the panel; its folds should use the same chevron.

**Walk again:** E5, whose clips have two effects each. Folding saves no inputs in any job, so expect no drop from this plan: check that nobody folds a card by accident or fails to open one.

**Left out:** saving folds with the show (a look at a card would then mark it unsaved, or be lost silently); folding the same effect on every clip at once; dragging cards to reorder them; folding in the cue and effect editors, which show one effect at a time.

**As built:** nothing yet.
