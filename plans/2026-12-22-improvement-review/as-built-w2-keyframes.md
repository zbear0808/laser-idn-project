# Improvement review 2026-12-22 · Wave 2 · keyframes: as built

**Branch:** `improvement-review/w2-keyframes`   **Items:** 3.4 (01 #10, #11, L1; D16 A, D17 A), both built

## Commits

| Commit | Item |
|---|---|
| `56cc6f1b` | D16 A: which keyframe is selected is UI state |
| `b7d479c2` | D17 A: the playhead deleted |

## D16 A: the selection

- **Where:** `:selected-keyframes {effect-id index}` beside the editor's `:ui-modes`, at the domain's `:ui-path` (`animation/chain_paths.clj`). Each editor has its own map, each effect its own entry. An effect without an id goes by its path, as `:ui-modes` does.
- **Read once:** `keyframes/selected-index`. None picked is the first; past the end is the last. The parameter editor hands the index to the keyframe panel.
- **Deleted from `state/history.clj`:** `live-item-paths` and its keyframe entry, `live-keyframe-keys`, the keyframe case in `map-equiv?`, `clamp-selected-keyframe`, and the graft in `graft-live-item`.
- `state/persistent.clj` needed no change: it saved the key only as part of the effect, and New and Open already reset `[:ui :dialogs]`.
- A show saved before this keeps its `:selected-keyframe` key, which nothing reads.

| Case | What happens |
|---|---|
| New, Open | The selection is gone; an effect opens on its first keyframe |
| Close and reopen an editor | Kept for the session. The timeline editor's goes when another show opens, as its `:ui-modes` do |
| Undo, Redo, an aborted drag | An effect whose keyframes it changed gets back the selection that state had; every other effect keeps its own (fix round, below) |
| Delete the selected keyframe | The one before it, or the new first. Same as before |
| Paste | The copy has a new effect id, so it starts at its first keyframe |
| Keyframes enabled for the first time | The first |

Also in the lines this touched: the INFO log on each pick is gone (01 Q6, 02 #12), `handle-add-keyframe`'s docstring says what a nil `params` does, and a pick with an index that is no keyframe's changes nothing.

## D17 A: the playhead

`draw-playhead`, the `:current-phase` prop through three components, `cc/kf-playhead` and the theme's `:keyframe-playhead`.

## Tests

- **Red first:** the keyframe handlers and effect param UI tests (23 failures, 3 errors in that run). Of the new UI tests, only `keyframe-timeline-selects-adds-and-deletes-test` was red before the change, on the selection after an Undo (the fix round below then restored the old result there); the other UI tests pin what had to stay.
- **New, unit:** `which-keyframe-is-selected-is-no-part-of-the-show-test` (the saved files, undo, two editors, paste, New, Open, an effect that is gone), `keyframes-made-again-start-at-the-first-test`, and a table of deletes.
- **New, headless UI:** select, add, delete and Undo on the timeline canvas; a drag past another keyframe; two effects and two editors; two cards in the timeline editor.
- **Deleted:** `restore-clamps-selected-keyframe-test` and the selection half of the undo policy test, which tested the deleted code.
- **Green:** 563 unit tests by name (keyframe, history, show lock, live edits, timeline and projector handlers, persistence, both open sweeps and others). That run's one failure, docstring length, is fixed and its test re-run green. UI: modulator editor, colour picker, cue chain list, canvas interaction and compact editors. kondo and the reflection check pass.
- Not run: the full suites.

## Fix round: Undo selects what was selected (review part 2, should-fix 1)

The first build left the index where it was after an Undo, so the next edit could go to a neighbour.

- **The snapshot** (`history/make-snapshot`) carries the editors' `:selected-keyframes` beside `:document-state`, as it does `:effect-owners`. It is in neither the document, the show file nor the dirty check.
- **The restore** (`history/restore-snapshot`) puts an effect's entry back only when that effect's `:keyframes` differ between the two documents. That includes an undone value edit, as before D16. No entry in the snapshot means the first keyframe.
- **A drag's own press** (`history/follow-selected-keyframes`): the canvas begins its transaction before it selects the keyframe pressed. While the press has changed nothing, its baseline takes that selection. Without this, pressing 0 % while 100 % was selected, dragging and undoing would select 100 %.
- An effect without an `:id` is keyed by its path, which no document lookup can match, so its selection stays where it is on Undo.
- **Red first:** 8 failures in `keyframe-handlers-test` and 4 UI errors. Tests: `undo-and-redo-select-what-was-selected-test` (both repros and their Redo, an add, an abort, a later pick on another effect, two unrelated undos), `undo-in-a-timeline-selects-what-was-selected-test`, and the Undo steps of the two timeline canvas UI tests, one typing a value after the Undo.
- **Files outside the brief's list:** `events/handlers/history.clj` (one call in `record`).

## Left

Nothing. No new entry for the manual checks.
