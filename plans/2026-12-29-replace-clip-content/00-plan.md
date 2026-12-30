# Replace what a clip draws

**Status:** Done (2026-12-30), both phases, not merged   **Last verified against:** 689221b04
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-28-timeline-user-walks #9

**The owner decided (2026-12-29):** D1 and D2 are A.

Tier 1: one new op beside an existing one, two menu items, one drop rule. No new saved keys. Both phases are built (As built, below). Paths are under `src/laser_show/`; `tl/` is `views/components/visual_editors/timeline/`.

## What happens now (*Read*, none run)
- **A look dropped on a clip is added at the pointer** (`tl/drop.clj:23`, `preset-target`), and `region/overwrite-for-items` (`timeline/region.clj:238`) cuts what it covers. E4's 4-beat triangle cut its 1-beat neighbours too. Dropped exactly on the clip's start with the same length, it is a clean swap: B3's second try did that in one drag.
- **The report says a drop "always adds". Not on a MIDI note:** there it swaps the note's content in place, for every selected note, with a menu to match (`tl/drop.clj:48`; `handle-convert-notes`, `events/handlers/timeline/notes.clj:66`; `convert-notes`, `timeline/model.clj:1117`; `note-menu-items`, `tl/canvas_input.clj`). Clips need the same, plus keeping what a note doesn't have. So this is smaller than the report's "medium".

## Phase 1: "Replace with" in the clip menu (ships alone)
- **`timeline/model.clj`:** NEW op `:replace-content {:contents {clip-id content}}`, sharing its merge with `convert-notes`. The new content takes a fresh copy of its items, then the clip's own `:id :track-id :take-id :take/source :timeline/start :timeline/duration :timeline/offset :muted? :enabled? :target :effects :recorded`. The name is the new look's, as for notes. Nothing around the clip is cut. Undo label: "Replace Clip", "Replace 16 Clips".
- **`events/handlers/timeline/notes.clj`:** NEW `handle-replace-content` for `:timeline/replace-content {:item {:kind :id :params} :clip-id}`, sharing `clip-content` and the keyframe conversion with notes. Convert the new content alone, over the clip's start, length and offset; the op puts the kept effects on after, so their keyframes stay as they are. It skips `takes/no-light-types` (presses, FX, blackouts, notes). Cursor and selection don't move.
- **Which clips:** NEW pure `region/clips-to-edit [cue time-selection selection clip-id]`: the selection, else the clips the time selection touches (the rule in `handle-toggle-deactivate`, `events/handlers/timeline/region.clj:213`, which then calls it); only `clip-id` when that is outside them. The menu's count, the handler and phase 2's outline all use it.
- **`tl/canvas_input.clj` `clip-menu-items`:** first in the menu, **Replace with Triangle** (the browser's selection, grid cues included; disabled without one) and **Replace with ▸** (every preset, from `notes/preset-events`' list). With several: **Replace 16 Clips with …**. Both send the clicked clip's `:clip-id`. A selection holding notes too keeps its Convert items.
- **`subs/timeline.clj:76` `unguarded-recorded-clips`:** drop its `:group` test, or a recorded clip replaced by a preset loses its "reaches the audience" mark.

| Clip before | Item | After |
|---|---|---|
| square, red, size 0.8, beat 4 for 1, target Right, effects `[scale]` | triangle | triangle, red (D2), size 0.5 (its default), beat 4 for 1, Right, `[scale]` with the same ids and automation |
| square, red | ILDA file (has no colour) | the file, in its own colours |
| grid cue "Drop", effects `[rotation]` | circle | circle, white, `[rotation]`; effects inside the cue go with it |
| any | an effect, or a preset or grid cue that doesn't exist | the same state, no undo step |

## Phase 2: a drop on a clip replaces it (needs D1)
- **`tl/drop.clj`:** a preset or grid cue on a light clip, on a track or a take lane, sends `:timeline/replace-content` with its `:clip-id`. Drops on an empty lane, a folder's bar, a header, a press, an FX item or a blackout add as today. `:highlight-clip` becomes `:highlight-clips`, a set, so every clip that will change is outlined (notes too, which today outline one); `timeline_editor.clj` passes the selections in and draws it (`:217`).
- **README, "Timeline Shows":** one bullet for the menu (phase 1) and the drop. To lay a look over part of a clip, put the cursor there and double-click the look.
## Tests (existing vars first)
- `notes-test/a-clip-is-replaced-in-place-test` **NEW**: the table above, a trimmed clip's offset, a kept effect's keyframes. `which-notes-convert-test` gets the clip rows: selection, time selection, `clip-id` outside both, a mixed selection.
- `canvas-input-test/clip-menu-items-test`: ids, count, disabled. `subs.timeline-test`: a replaced recorded clip keeps its mark.
- Phase 2: `drop-test/preset-on-clip-adds-overlapping-clip-test` and `preset-drop-on-a-lane-row-test` change to the new rule; `ui-test.timeline-midi-import-test/import-then-convert-notes-test` gets one drop on a clip. In `timeline-editor-test`, three tests drop at beat 8.25, probably on the opened cue's 16-beat clip: move those drops past its end.

## Questions for the owner (reply all ★, or name the ids you'd change)
- **D1. What should dropping a look on a clip do?** Blocks phase 2. **A ★ Replace the clip**, outlined while you drag: both walkers expected it, and effects and MIDI notes already work that way. A drop meant to cut into a long clip would now swap all of it (Undo, or double-click at the cursor). **B Keep cutting**, as I recall Ableton's Arrangement does; replacing is only in the menu. **C Title strip replaces, body cuts:** both, but three walks never found the strip.
- **D2. Does a replaced clip keep its colour?** Blocks phase 1. **A ★ Yes:** red squares become red triangles, as picking a Loops look already does (`presets/look-params`). **B No:** the new look comes in white. Size and other settings reset either way.

## As built (2026-12-30, branch `timeline-fewer-clicks/clips`)
- **Phase 1** `3e42a5741`, **phase 2** `5d6d3ab62`. The faults were as written.
- **Tests,** focused, all green: `notes-test`, `canvas-input-test`, `inspector-test`, `drop-test`, `subs.timeline-test`, `model-test`, `region-test`, `timeline-handlers-test`, `routing-contract-test`, `comments-test`, and TestFX `timeline-editor-test`, `timeline-midi-import-test`, `dark-controls-test`. Red first: 38 failures (phase 1), 15 (phase 2). kondo and reflection clean. The full suites haven't run.
- **What differed:**
  - Convert follows the same rule as Replace (`region/clips-to-edit`), so it reaches the notes in the time selected too, and its menu items send `:clip-id`. Otherwise the outline and what converts could differ.
  - The kept colour is merged in the op, only when both looks have a whole, finite colour.
  - `drop-target` takes the `:cue` in place of `:tracks`.
  - NEW `takes/makes-light?`. `region/clip-ids-in-regions` is private now.
  - Drops at beat 8.25 on the opened cue's 16-beat clip moved to 17.25 in `timeline-editor-test`. One of the three, `timeline-real-drag-from-browser`, runs only in real windows and hasn't been run.
- **Escape:** the new items are in the clip menu that was already there, and nothing new takes the keyboard, so no new row in the focus-owner table.
- **Left:** walk E4 and B3 again.

## Out of scope, and the walk again
- The panel for several clips, and clicks on a clip's body: `2026-12-29-edit-many-clips`. What a right-click selects: `2026-12-29-time-commands-menu`; until it lands, a right-click on a title inside a time selection replaces only that clip. New clips always one bar long: not planned here.
- **Walk again: E4**, 37 inputs on the second try, to about 31: the swap was 10, and should be 3 or 4 (select the track's clips, right-click, pick). **B3**: the first try's swap, 3 wasted inputs, to none.
