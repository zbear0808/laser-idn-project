# The keyboard in the timeline editor: Space always plays, boxes let go

**Status:** Ready (2026-12-29)   **Last verified against:** 689221b04
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-28-timeline-user-walks #3

**The owner decided (2026-12-29):** K1 is A.

Tier 1. Paths are under `src/laser_show/`; *editor/* is `views/components/visual_editors/timeline/`. Read, not run. **Next is** P1; K1 blocks nothing.

**K1. You learned Z for HIT, and Z also zooms the editor. When you're not recording, which wins?** While recording, your key always wins. Keys the editor doesn't use always play.
- ★ A. The editor, as today. Its one-letter keys (A, B, C, S, U, Z, X, H, W, 0) always do the same thing, and you play from the main window or while recording. After this plan it bites a little more often, because the keyboard goes back to the timeline by itself.
- B. Your learned key. You can play over a show with the editor in front, but lose that editor key for as long as it's learned.

Reply "★" or "B".

## Now, and why
- **Space:** the window's keys run when a press *bubbles up* to the scene (`views/dialogs/timeline_cue_editor.clj:108`), after the focused control. A focused button takes Space as a click: a browser row (`editor/browser.clj:88`, focused by the drag) selects itself again, and Lock (`editor/inspector.clj:389`) unlocks. The scene's capture filter sees Space first, but only keeps it from learned keys (`views/key_triggers.clj:42`, `:140` of the dialog).
- **Boxes:** Enter applies the number and keeps the focus (`views/components/commit_field.clj:105`). Escape does nothing (replayed). The toolbar, ● included, never takes the focus, so clicking it leaves you in the box. A learned key in a text box is typed, even while recording (`input/keyboard.clj:50`).
- **The report is right, with three additions:** F9 does nothing in a box (`timeline_cue_editor.clj:119`); after a drop, Delete and Ctrl+D don't reach the new clip either, though it's selected; and the main window already leaves its BPM box on a click elsewhere (`views/root.clj:104`), which the editor never got.

## P1. Space, F9 and drops
- `views.key-triggers`, `views.dialogs.common/dialog-stage` (`:159`): `:claimed-keys` becomes `:window-keys`, key id → what it does. The capture filter runs it before the focused control, and holds the key until it's released, so key repeat can't start and stop the show. `views/root.clj:206` passes none.
- `input.keyboard/decide` (`:37`) picks the owner, with **NEW** `:emit :window`. In order: a pending learn, a text box (Space only; F9 types nothing), a focused editor that uses the key (the canvas keeps its own Space), the window. Ctrl, Cmd and Alt presses pass, and switching keyboard triggers off doesn't switch this off.
- `timeline-cue-editor/handle-transport-key` loses its Space and F9 branches to that map. Escape and Ctrl+S stay.
- `canvas-interaction`'s `:on-drag-dropped` (`:567`): a drop that was taken focuses the canvas, as a press does (`:438`).
- **Cost:** Space no longer presses a button or ticks a box reached with Tab in this window. Ableton does the same.

## P2. Boxes let go
- `views.keys`: **NEW** `set-home! [node]` and `go-home! [node]`, the node a window's keyboard returns to (scene properties, FX thread; no app state, no undo). The timeline canvas registers where it first takes the focus (`timeline_editor.clj:512`). `leave-text-field-on-click` and `take-focus-from-removed-owners!` move here from `views/root.clj:104` and `:114`. The main window keeps using them with its layout; the editor uses them with its canvas, so a click on ▶ or ● leaves a box, and so does the end of a rename.
- `commit-field`: in a window with a home, Enter only moves the focus and the blur applies the text. Applying on both would make two edits. Escape puts the old text back and leaves. Other windows keep today's Enter and Escape. The browser's search box (`editor/browser.clj:149`) leaves on both too, keeping its text.
- Record: the canvas takes the focus when `[:recording :session :id]` becomes a new id, so ●, F9 and a learned pedal all do it. Same shape as `ext-search-focus` (`editor/browser.clj:119`). A half-typed number is applied first.
- README `:179` and `:191`: Space plays from anywhere in the editor but a text box; Enter, Escape or a click leaves the box.

## Tests (existing vars get rows; none is new)
- P1: `input.keyboard-test/decide-table-test`: the order above, repeat and release. `ui-test.keyboard-trigger-test/timeline-window-keeps-its-own-space-test`: with Lock focused (it gets the id `timeline-tempo-lock-button`), Space plays and the tempo stays locked; with the Frame rate list open, Space doesn't play (*unverified* that the list sees the key first; if it doesn't, the filter stands back while a list or menu is open). `ui-test.timeline-editor-test/timeline-drag-preset-into-lane`: the canvas has the focus after the drop.
- P2: `ui-test.timeline-editor-test/inspector-numbers-apply-on-focus-loss-and-put-back-refusals-test`: Enter is one undo step and focuses the canvas; Escape changes nothing and focuses it; so does a click on a toolbar button. `…/escape-cancels-a-track-rename-test`: the canvas has the focus after. `ui-test.timeline-record-test/f9-records-test`: starts in the Length box, ends on the canvas. `ui-test.toolbar-test/a-click-off-the-bpm-field-applies-it-test` stays green over the move.
- **Walk again:** B2, and claims 1, 2 and 5 of the replay. B2's second try took 93 inputs, 17 of them the lost take and getting out of the box: expect about 76, and no "z" in Length.

## Neighbours and what's left out
- `2026-12-29-escape-blackout` edits the same `handle-transport-key` and `dialog-stage`: whichever lands second rebases. Escape in a box is this plan's; the next one is theirs.
- `2026-12-29-keyframe-period` and the range box in `2026-12-29-loop-that-fits` get Enter and Escape free if they use `commit-field`. A bare editable spinner must call `go-home!` itself.
- Left out: Space off the canvas doesn't switch Follow back on, as today; learned keys in the main window's BPM box; a focus ring (ux-review HX-5).
