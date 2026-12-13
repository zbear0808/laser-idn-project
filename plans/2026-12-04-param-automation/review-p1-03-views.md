# Review P1-03: canvas and views

Branch `param-automation/integration` at HEAD. I reviewed `git diff origin/master...HEAD` for views/…/timeline/{draw,gesture,canvas_input,device_chain,header,inspector,drop}.clj, timeline_editor.clj, css/canvas.clj, css/timeline.clj and their tests.

**Ran:**
- Unit tests, 5 namespaces: gesture, canvas-input, drop, inspector, layout. 82 tests, 0 failures.
- TestFX `laser-show.ui-test.timeline-automation-test`, headless. 2 tests, 18 assertions, 0 failures.
- kondo on these paths: 0 errors, 0 warnings.

**Read:** the lane's screenshots `param-automation-p1/debug-output/pa-envelope.png` and `pa-curve.png`.

## What holds

- **The owner's visual rule holds.** The envelope row is lit only over [clip start, clip end), and grey and hatched outside it. A press in the grey returns nil: no event and no gesture. No press on an envelope row selects a track. A curve track's row is lit across the whole width. The headers read "Clip · Scale · X Scale" (orange) and "Track · Set Hue · Hue". The screenshots confirm it.
- **Colours:** every new colour comes from the theme maps in `css/canvas.clj` and `css/timeline.clj`. The added lines have no hex literal and no `;` comment.
- **No stale closures:** the menus, the close button and the Automate items are all event maps.
- **Stable ids** on the new controls: `timeline-device-automate-<i>[-<key>]`, `timeline-lane-kind-*`, `timeline-envelope-close` and `timeline-automation-points`.
- **The TestFX namespace is `^:os-specific`.** Every assertion after an interaction waits in `ui/wait-for!`. The "nothing changed" check after the grey click uses `flush!`, which is right for asserting that nothing happened.
- **Deviations (as-built):** I accept these: the header's own labels, `edit-envelope` also selecting its clip, a click on a selected curve's body adding a point, and Escape closing the envelope first. The label-only curve header is fine, but its menu is not (finding 1).

## Findings

1. **should-fix: a curve track's header context menu offers actions that don't apply.** Read. `header.clj:88-128` gives a curve track the same context menu as an ordinary track:
   - **Rename** sets `:renaming-id`, but `header.clj:299-301` replaced `name-node`, so no text field ever appears.
   - **Target** and **Records** apply to a track that has no target chip and no arm.
   - **Insert Take Lane** makes a take row under the curve track. That row has `:kind :take` and no `:curve`, so `drop.clj:37` (`preset-target`) accepts a preset dropped on it. `:add-clip` (`model.clj:1271`) then sends the clip to the first leaf track through `insert-track`, but keeps the curve track's `:take-id`. The result is a clip whose take lane isn't on its own track.
   - **Fix:** when `(:curve r)`, build a short menu (Mute, Colour, Delete Track). In `preset-target`, also refuse a take row whose `(:track-id row)` is a curve track. Ask the model lane to refuse `:insert-take` on a curve track.

2. **should-fix: selecting a curve track lets the user add effects to it.** Read.
   - Clicking its header or an empty part of its lane makes `inspector/selection-target` (`inspector.clj:80`) return `{:kind :track :entity <curve track>}`. There is no `:owner` for this case.
   - The effect browser (`browser.clj:62`) and the chain drop (`drop.clj:67-70`, the `:chain` branch, which has no curve check) both send `:add-effect` with `:target-track-id <curve track>`. The effect lands on a track that holds no clips, and its Automate menu could then make a curve of a curve.
   - **Fix:** in `selection-target`, when the selected track is `model/curve-track?`, assoc `:owner`, or return `{:kind :timeline}`. In the `:chain` branch, refuse a `:track` target whose entity is a curve track.

3. **should-fix: no test covers the Automate item disabled while its clip's row is hidden.** Read. `device_chain.clj:52-53` and `:66` build that rule, and it is in the §7.7 table, but no unit or UI test asserts it. A grep for "Expand the folder" and for `clip-shown?` in `test/` finds nothing.
   - **Fix:** add a test in `timeline-automation-test` that collapses the folder, then waits for `#timeline-device-automate-0-x-scale` to be disabled.

4. **nit: a moving point's gesture can throw if its row goes away mid-drag.** Read. `gesture.clj:230-232` looks the row up again by `:row-id` on every update. If an undo shortcut during the drag removes the envelope, `(:h nil)` throws a null-pointer exception on the FX thread. **Fix:** store the value axis on the gesture in `point-start`.

5. **nit: three copies of "which curve governs here".** Read. `gesture.clj:84-88` (`governing-curve`), `draw.clj:259-264` and `replay/param-index` each pick the governing curve. When items overlap, the dashed line in the gaps can be drawn for a curve that isn't the one that plays. **Fix:** one function in `timeline.automation`, used by all three.

6. **nit: false edge lines when the clip is partly off screen.** Read. `draw.clj:220-230`: once x0 and x1 are clamped to 0 and the width, `tl-auto-edge` lines are drawn at the canvas border, where the clip has no edge. **Fix:** draw each edge only when its unclamped x is inside [0, width].

7. **nit: smaller points.**
   - Rows below an open envelope swap their stripe colour, because `timeline_editor.clj:59` alternates by `(odd? i)`.
   - `canvas_input.clj:95`: the `cond->` is not indented under its `when-not`.
   - The UI test hard-codes the 36 px ruler and the 37 px row top (`timeline_automation_test.clj:63`). Read them from `layout/metrics`.
   - The area left of the first curve item looks editable, but a click there adds the point at the item's own beat 0 (a documented P1 deviation). P2 should either grow the curve to the left or show that area differently.

## Remaining risks

- The full UI suite and the dev-mode suite have not run.
- The reflection check has not run. `draw.clj`'s `GraphicsContext` calls are resolved by arity; the as-built note says the check passed.

VERDICT: land after fixes (1 and 2; 3 is cheap)
