# Parameter automation P3: as built

**Branch** `param-automation/p3`, from `b123255f` (origin/master `80bead59` and the re-plan). Not merged. Platform: macOS arm64 (Apple silicon), Java 25.

## Commits

| Step | Commit | What |
|---|---|---|
| 3.1 | `fce96347` | `automation/edit-points` gains `:replace {:span :points}` (the points strictly inside the span replaced, the value at each edge with no point kept, so nothing outside changes; `[]` is Delete) and `:move-span {:span :by :edges?}` (the span's points moved by `[beats value]`; with `:edges?` a jump at each edge, so the span moves as a block). `:move` no longer stops at a neighbour: every point it passes goes, one it lands on stays as a jump. Hidden points outside the window never move. NEW op `:edit-automation {:edits}` (several `:set-envelope` / `:set-automation-points` ops, one step, labelled by its first edit). Labels: "Delete Automation", "Edit Automation", "Move Automation". |
| 3.2 | `b513f575` | `layout/hit-test` gives `:segment i` (within `:point-px`) and `:near-segment i` (NEW `:near-px 12`) on an envelope row's lit span, a sole-selected curve item's body, and its row outside its items (the governing curve is the hit's `:curve-item`). A point wins, an item's edges still trim. NEW `layout/lane-id`, `selection-band`. NEW `:timeline/select-automation` and `:timeline/clear-automation-selection` at the view path's NEW `:auto-selection {:lanes :start :end}`. A lane that isn't shown any more leaves it (closed envelope, another clip selected, a deleted curve track). |
| 3.3 | `c2b4352b` | §7.12's gestures in `gesture/start`, `update` and `finish` (kinds `:point`, `:add-point`, `:segment`, `:time-select`); `on-press`/`on-release` wiring; the canvas value carries `:auto-selection`. |
| 3.4 | `078996d7` | NEW public `canvas-interaction/mouse-modifiers` (adds `:click-count`); an `:on-hover` result's NEW `:hover-draw` stays in drag-info for `render!`. Hover readout, the guide line, the selection band (NEW `cc/tl-auto-selection`, `cc/tl-auto-guide`), lane cursors. |
| 3.5 | `8b66efec` | NEW `:timeline/delete-automation-selection`: one `:edit-automation`, a `:replace` of no points per lane, "Delete Automation". Delete/Backspace use it with a time selection; Escape clears the time selection before it closes the envelope. |
| 3.6 | `02f7607a` | NEW TestFX `time-selection-moves-its-points-test` (`^:os-specific`); P1's and P2's tests click on the line. |
| deslop | `d36838c1` | One `layout/segment-point` for the two readouts, one `envelope-lane?`, `show-beats`, a plainer split in `span-moved`. |

## Ableton's manual (Live 12, "Automation and Editing Envelopes", read 2026-12-12)

- **Drag from a point on the line** (§7.12 marked *unverified*): the manual says "Click at a position on a line segment to create a new breakpoint there", and "Click near (but not on) a line segment or hold Shift and click directly on a line segment to select it. With the left mouse button held down, drag to move the line segment". It doesn't say what a plain drag from the line does. The plan's choice stands: the new point is dragged.
- **"Breakpoints and line segments will snap to time positions where neighboring breakpoints exist. You can remove a neighboring breakpoint by continuing to drag … over it."** Built: the crossing rule in `edit-points`, and a dragged point snaps to a neighbour's beat within 5 px (`moved-beat`). Segments snap to the grid only.
- **"Double-click anywhere in the envelope display that is not on a line segment"** adds a point: built; on the line a click adds, and the second click of a double-click there does nothing.
- **Hover readout:** "when hovering over or dragging a selected line segment, the automation value shown will correspond to the breakpoint closest to the cursor": built for hover, and for a segment's drag.
- **Snap bypass** is Alt (Win) / Cmd (Mac) while dragging horizontally; here the shortcut (Cmd/Ctrl), as §9.2 says, since Alt is P6's bend.

## Tests run

**Red first**, each before its fix:
- 3.1: `automation-test` and `model-test`, 27 failures with src stashed (`replace-edit-keeps-the-outside-test`, `move-span-edit-test`, `move-across-a-neighbour-removes-it-test`, `edit-automation-is-one-step-test`, `set-envelope-op-test`'s crossing rows, which change on purpose).
- 3.2: `layout-test` didn't load (no `layout/lane-id`); `timeline-handlers-test` 12 failures (`select-automation-test`, `prune-drops-a-gone-lane-from-the-selection-test`).
- 3.3: `gesture-test` 33 failures (`ableton-breakpoint-gestures-test`, `shift-locks-an-axis-and-shortcut-skips-snap-test`, `background-drag-selects-time-test`, `a-curve-row-never-starts-a-clip-range-test`, `point-gestures-test`'s line row); `canvas-input-test` 4 (`a-lanes-background-selects-time-test`, the draw-mode test's off-mode drag).
- 3.4: `canvas-interaction-test` didn't load (no `mouse-modifiers`); `canvas-input-test` 6 (`hover-shows-the-point-value-test`, the guide line). `double-click-adds-a-point-test` was green on arrival: 3.3's gesture reads `:click-count`.
- 3.5: 14 failures (`delete-automation-selection-test`, `delete-clears-the-automation-selection-test`, `escape-clears-the-time-selection-first-test`).
- 3.6: with src at `b123255f`, `time-selection-moves-its-points-test` times out waiting for the time selection; at HEAD the three P1/P2 tests that clicked a lane's background timed out until they clicked the line.

**Green at `d36838c1`:**
- Unit, 19 namespaces, one run: 402 tests, 0 failures. automation, model, layout, gesture, canvas-input, canvas-interaction, canvas-interaction-desc, timeline-handlers, frame-service (the replay and automated frames goldens, not re-recorded), drop, inspector, timeline-editor, comments, docs, show-lock, takes-walk (default seeds), replay, param-curves, param-readout. After the deslop: the first eight with comments and docs again, 260 tests, 0 failures.
- TestFX headless: `timeline-automation-test` and `timeline-toolbar-test`, 14 tests; `timeline-editor-test`, `timeline-visual-test`, `timeline-record-test`, `canvas-interaction-test` (the shared canvas changed) and `takes-test`, 101 tests; 0 failures. `timeline-automation-test` again after the deslop: 8 tests, 0 failures.
- kondo on src, test and scripts: 0 errors, 0 warnings. `clj -M:mac-arm:reflection` passed, every file at its baseline.
- Frames: no per-frame code changed (`animation/`, `routing/`, `services/` untouched), so no contact sheet; the goldens stay green.
- Safety: no safety-stage file touched; zone-stage effects stay unautomatable (no spec change).

## Deviations, and why

- **The hover readout is drag-info's `:hover-draw`, not a hover `:preview-value`.** The canvas shows and passes on `:preview-value` instead of its props' value, so a hover preview would freeze the lanes at the value of the last mouse move: an undo while the pointer rests would not show, and the next hover would be computed from the stale preview. `:hover-draw` is drawn over the current value, and goes on a press or when the pointer leaves.
- **A double-click on a point or on the line does nothing.** Its first click already removed or added a point, and the second press may still see the old points, so its index could name another point.
- **An envelope with no points draws its static line, and that line is segment −1**: a click on it makes the first point. A click on a lane's background no longer adds one (Ableton), so the line is where the first click goes.
- **A Shift-drag on the background makes a new time selection;** only a Shift-click extends one. Nothing in the plan or the manual asks for more.
- **A click on a curve row's background while none of its items is the sole selection also clears the clip selection,** as a click on a clip row's background does; on an envelope row or the sole item's own row it doesn't, so the lane stays open.
- **A segment click's selection isn't snapped** (`:snap? false`), so it stays on the segment's points. A time selection dragged on the background is snapped unless the shortcut is held.
- **A segment moved in time snaps its first point** (or, inside a time selection, the selection's start) to the grid; the shortcut skips it.
- **The guide line is `cc/tl-auto-guide`** (text-primary at 0.6), not Ableton's black: the lanes are dark.
- **TestFX drags use step counts that make each robot step a whole pixel:** the glass robot's `moveBy` rounds a step, so 9 px in 6 steps moved 12 px.
- No file beyond §10's P3 row in `src/`.

## What's left

- **For the integrator:** the full gate. No editor screenshot was taken: a look at the selection band, the guide line and the hover readout in a real editor is worth one.
- **Next is P4**, recording parameter moves.
- Nothing needs hardware.

## Fix round (the integrator's review, `review-p3-0{1,2,3}-*.md`)

The branch was at `0fed16a7`, with the three reports committed.

| Item | Commit | What |
|---|---|---|
| 1 (02 #1, blocker) | `7f8796b6` | Since `7dc0408e` a canvas passes its callbacks the value it shows, which during a drag is the last preview, and the timeline's `on-drag` applied the gesture's op to it again on every move. The press now keeps its value in drag-info (`:press-value`); each move's update and preview come from it. The other canvases on `interactive-canvas`: keyframes, curve, hue, rotate, scale and spatial build their previews from the pointer and the press; hue shift steps from the shown value on purpose. The safety editor judged a step's widening against the last preview, so a drag back from a widening one, still wider than the zone stored, was sent mid-drag; its NEW private `drag-step` judges against the zone stored. |
| 2 (02 #2) | `b009e44d` | The curve inspector's hint: "click the line or double-click to add one, a point to remove it; drag to select time". |
| 5 (03 #2, #4; 01 #5), 12 (03 #6, #7) | `4bced971` | NEW `automation/envelope-lane`, `lane-target`, `lane-targets`: one lane edit target from the show, used by the gesture, the hover and Delete; a span on a curve track edits every curve item it overlaps (cut to each), else the one that governs at its start. `:edit-automation` refuses a list with any other op. One `two-numbers?` for points, spans and `:by`. |
| 3 (01 #1), 4 (03 #1), 6 (03 #3), 7 (01 #2), 8 (01 #3), 9 (01 #4), 10 (02 #3, #5, #6; 01 #6), 12 (03 #5, #8, #9) | `02ddc222` | One reader of the lanes shown (NEW `layout/shown-lanes`, `lanes-of`) for the selection's prune, select and Delete, and the canvas's Delete and Escape. `hit-test` marks `:editable?` and `:item-id` once; one index key, `:segment i` with `:near? true`; NEW `layout/in-selection?` beside `selection-band`. A press on a curve row selects its track. Segment and selection moves snap to a neighbour's beat. The selection's points moved in time take it along (NEW `:timeline/move-automation-selection`). A double-click's second press does nothing after a point edit (`:last-press-kind`). The band is drawn under the line; the readout is at the point it names, inside the canvas (NEW `draw/readout-box`); hovering a segment highlights it. |
| 11 (02 #7) | `651ea1fe` | TestFX: the selection runs across the envelope and a curve track; one undo step per gesture, none for the selection; the drag is 9 whole pixels and the expected value comes from the lane's axis in layout. |
| deslop | `277d6890` | `selection-span` names the row kind it clips to. |

**What Live 12's manual says** ("Editing Breakpoints", read again 2026-12-12):
- Segments: "Breakpoints and line segments will snap to time positions where neighboring breakpoints exist". Built for a segment's moving points and for the selection's block. §11 row 36 now says so.
- The selection after a sideways move: the manual says only "all other breakpoints in the selection will follow the movement", and nothing about the selection. Built as the integrator asked: the selection moves with its points.
- The segment highlight: the manual doesn't describe it. Built as the review saw in Live: the segment under or near the pointer is drawn bold.

**Red runs, each before its fix:**
- `a-drag-previews-its-edit-once-test`: 4 failures (a point added and dragged, a segment move, a span move, a clip move). The point move was already right, since `:move` sets the point.
- `safety-editor-test` didn't load before `drag-step`. The old step dispatched the "back a little, still wider" case.
- TestFX `track-curve-lane-is-lit-across-the-timeline-test` timed out on the old hint.
- `automation-test` didn't load (no `envelope-lane`). `model-test`'s mixed-op case: 1 failure.
- With src at `4bced971`:
  - gesture, timeline-handlers and model tests: 12 failures (`a-lane-hidden-from-view-leaves-the-selection-test`, `a-segment-snaps-to-a-neighbours-beat-test`, `move-automation-selection-test`, `moving-selected-points-in-time-moves-the-selection-test`, the Delete fallback);
  - `layout-test` and `canvas-input-test` didn't load (no `shown-lanes`, no `readout-box`).
- The TestFX time-selection test covers what was built; it wasn't red first.

**Green at `277d6890`:**
- Unit, 18 namespaces in one run: 389 tests, 0 failures. They are the P3 set plus safety-editor and safety-guard. The frame goldens weren't re-recorded.
- TestFX headless, 129 tests, 0 failures: timeline-automation, timeline-toolbar, timeline-editor, timeline-visual, timeline-record, canvas-interaction, takes and safety-editor.
- kondo on src, test and scripts: 0 errors, 0 warnings. Reflection passed. `callgraph dead` shows nothing new.
- A look at the lanes, rendered offscreen from my REPL:
  - `debug-output/p3fix-band.png`: the band under the envelope's line and points and under the curve.
  - `debug-output/p3fix-hover-near.png`: segment 0 highlighted, its readout at point 0.

**Deviations:**
- **Item 1:** the press keeps its whole value, not only its cue. The marquee's additive selection and the preview's readout came from the shown value too, and would have stacked the same way.
- **Item 3:** every press on a curve row selects its track, including a point press. On master a point press didn't. Ableton selects the track you click in.
- **Item 9:** the canvas records each press's kind. A double-click's second press then knows its first removed or added a point, even if the shown points have already changed.
- **Item 12, the repaint:** with the readout anchored at its point and the highlight per segment, `:hover-draw` changes only when the point or segment under the pointer does. Moving over a lane repaints only then. No timing was measured.
- **02 #4** (two looks for a time selection): left as it is. Blue over the orange lane reads muddy; the band stays text-primary at 0.18 with blue edges.
- **Item 5:** `lane-targets` cuts a span to each curve item it covers. When it covers none, it edits the curve that governs at its start, over the whole span, and so extends that curve (§9.2's rule).
