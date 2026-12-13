# P3 review 02: what the user sees

Reviewer: look and TestFX. Tree: `param-automation/p3-integration` (origin/master 18c6d95f + lane P3). I ran my own test-mode REPL (mac-arm, headless) and drove the editor with plorer on a show with clip c1's X Scale envelope open and a Saturation · Amount curve track. The REPL is stopped and its temp folder removed.

Screenshots, all in `debug-output/` of this worktree:
- `p3-02-time-selection-two-lanes.png` (and `p3-01-…-dragging`): a time selection over the envelope and the curve lane
- `p3-03-hover-point.png`, `p3-05-hover-near-envelope-segment.png`, `p3-08-hover-curve-point.png`: the hover readout
- `p3-06-selected-segment.png`: a segment clicked
- `p3-07-drag-point-guide-readout.png`: a point dragged, with the guide line and readout
- `p3-11`/`p3-12`, `p3-09`/`p3-10`, `p3-14`/`p3-15`, `p3-13`: what a drag previews compared with what it commits

## Findings

1. **Blocker. A drag's preview applies its edit again on every mouse move, so the lane shows something other than what gets committed.** Ran.
   - **Where:** `canvas_input.clj:108-114` (`on-drag`) together with `canvas_interaction.clj:538,598`. Since 7dc0408e (master, editor-fps B), every callback gets the *shown* value, which during a drag is the previous preview. `preview-value` then applies the gesture's op to `(:cue value)`, a show that already has the op in it.
   - **What breaks:** an op that only works from the original show goes wrong when it is applied twice:
     - **Segment drag:** `:move-span :by`. A 9 px drag previews about 18 px (`p3-11`), while the commit and the readout say 9 px (`p3-12`). In a 15 px drag the preview pins a point at the top of the lane (`p3-09`/`p3-10`).
     - **Time-selection block drag:** `:move-span` as well, so the same error.
     - **Add-point drag:** `:add` leaves a trail of 4 points in the preview (`p3-14`), but one point is committed (`p3-15`).
     - **Clip moves:** a 50 px drag previews 150 px (`p3-13`). This one is already on master.
   - **Why it matters:** these are P3's core gestures, and the user sees a value that won't land. The point drag looks right only because `:move :index :point` gives the same result when applied again. No test checks the preview: the TestFX test waits only on committed state.
   - **Fix:** apply the preview to the props show. Keep the show from the press in the gesture (on-press `:drag-updates {:gesture (assoc g :base-cue (:cue value))}`) and preview from it. Alternatively, the canvas could pass the props value to `on-drag`.
   - **Test:** a `canvas-input-test` that calls `on-drag` twice, giving the first result's `:preview-value` to the second call, and asserts the result equals one application. Cover `:move-span`, `:add` and `:move-clips`.
   - It's a master bug, but it needs fixing before or with this land.

2. **Should-fix. The inspector's hint now tells the user the wrong gesture.** Ran.
   - **Where:** `inspector.clj:215` reads "click the lane to add one, a point to remove it".
   - **Why it matters:** since P3, a click on the lane's background clears the time selection and a drag there selects time. Clicking adds a point only on the line or with a double-click.
   - **Fix:** something like "click the line or double-click to add one, a point to remove it; drag the background to select time".

3. **Nit. The time selection band is drawn over the line and handles.** Read and Ran.
   - **Where:** `timeline_editor.clj:170` draws the band after the row loop.
   - **Why it matters:** the text-primary 0.18 wash pales the orange line and the points inside it (`p3-02`). Ableton draws the envelope over its selection.
   - **Fix:** draw the band per row before `draw-envelope-row!`/`draw-curve-lane!`.

4. **Nit. A time selection has two looks in one editor.** Read.
   - **Where:** the band is white 0.18 with blue edges (`tl-auto-selection`, `tl-marquee-stroke`), while the take lanes' comp range is `tl-range` (blue 0.22).
   - **Why it matters:** in Ableton a time selection looks the same everywhere.
   - **Fix:** acceptable as it is, since blue over the orange curve fill reads muddy. A one-line note in the as-built would settle it.

5. **Nit. The readout box sits at the pointer, not at the point whose value it names, and it can cover the line.** Ran.
   - **Where:** `draw.clj:326-335`. Near a segment (`p3-05`, `p3-06`) the box hides about 85 px of the line, right next to the point it describes.
   - **Fix:** anchor it at the named point (+8, −22), or place it above or below the line, whichever side is free. It also isn't kept inside the canvas or below the ruler at the right and top edges.

6. **Nit (unverified against Live). Hovering near a segment gives no sign that a click will select it.** Ran.
   - Only the cursor changes (to "move"). Live shows a highlight on the segment under the pointer.

7. **Nit. The TestFX test covers less than it could.** Read; ran it alone: 1 test, 5 assertions, 0 failures, 3.3 s.
   - `timeline_automation_test.clj:268-292` covers a single lane only. Nothing in TestFX makes a time selection across two lanes, although §11 row 40 says "across lanes".
   - It doesn't check the one-undo-step invariant (`undo-steps` is already in the namespace).
   - The 3-step vertical drag depends on the row's value axis being divisible into whole pixels: 90 px now. A metrics change would break it with nothing pointing at the cause.
   - **Fix:** add a second lane (a curve track) to `enveloped-show`, select across both, and assert `(inc before)` undo steps after the block drag.

## What looks right

- The band covers only the envelope's lit span and the whole curve lane, with crisp edges.
- The guide line runs from the ruler to the bottom, in `cc/tl-auto-guide`.
- The hover readout names the nearest point, as the manual says.
- A selected segment shows as its span's band, as in Live.
- Colours come only from theme accessors (`web-a text-primary …` in `css/canvas.clj`); the diff adds no hex or `Color/` literal.

## The as-built's deviations

- **`:hover-draw`:** right. The same reasoning applies to finding 1.
- **Guide line in text-primary, not black:** right on dark lanes.
- **The empty lane's static line as segment −1:** fine.
- **A double-click on a point or the line does nothing:** fine.
- **Shift-drag makes a new selection:** fine.
- **A segment click isn't snapped:** fine.
- **Clearing the clip selection on a curve row's background:** fine.
- **Whole-pixel robot steps:** fine, but see finding 7.

VERDICT: land after fixes (1 and 2)
Report: /Users/zubair/Documents/github/laser-idn-worktrees/param-automation-p3-integration/plans/2026-12-04-param-automation/review-p3-02-look.md
