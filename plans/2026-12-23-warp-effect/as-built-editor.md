# As built: the Warp editor lane

Branch `warp-effect/editor`, from 41bdf3fc. Commit: c0e8070a (the editor, its tests, `docs/VISUAL_EDITORS.md`, Bend's editor deleted), then this note.

## What it is
- `views/components/visual_editors/warp_canvas.clj` (new) and `warp-visual-editor` in `custom_param_renderers.clj`, wired as `:warp-2d` in `effect_param_ui.clj`.
- **A new canvas, not `spatial-canvas`:** the view that fits its content, curves from `warp/handles-xy`, a right-click per handle and the readout would each have been an option only Warp uses.
- **View:** fits the furthest handle, at least ±1.1; still during a drag, fitted again on release. At `:compact` (116 px) a unit is 38 px at rest (handles 25 px apart) and 21 px with a handle at ±2 (14 px apart); the nearest within 9 px is picked.
- **Readout:** drawn in a 12 px strip of the canvas, not a `live-readout` label: which handle is selected is the canvas's own state, and a label only sees a drag's value.
- **Ids:** `warp-canvas`, `warp-reset`.

## Deviation: Reset on a keyframe
`:chain/reset-params` writes only the base params, and there is no `:keyframe/reset-params`. With keyframes on, Reset sends 16 `:keyframe/update-spatial-params` in one history transaction (`gesture/dispatch-as-one!`, new): one undo step. Without keyframes it sends the contract's `:chain/reset-params`.

## Tests (mac-arm, headless; the machine was busy)
- Red first: `warp-editor-test` on the old views, 3 errors (no `#warp-canvas`). The unit tests were written after the code and have no red run.
- Green: `drag-preview-test`, `sizing-test`, `effect-param-ui-test`, `custom-param-renderers-test`, `docs-test`, `warp-editor-test` (3 tests). kondo on `src test scripts`: 0. Reflection check: passed.
- **Red until `:bend` is deleted:** `compact-editors-test`, 1 failure and 1 error. It walks every effect with a renderer, and `:bend` now has none. With `:bend` left out of its list by an uncommitted edit, it and `warp-editor-test` passed together (8 tests, 174 assertions).
- **Red, not from this lane:** `comments-test/short-docstrings`, on `test/laser_show/animation/effects/shape_test.clj`: its namespace docstring has 6 lines, the most is 5.

## Screenshots looked at
In this worktree's `debug-output/warp-editor/` (gitignored; made by `debug-output/warp-shots.clj` with the `:probe` alias): `compact-rest`, `compact-moved`, `compact-far`, `full-rest`, `full-moved`, `full-far`, `compact-numeric`, `full-numeric`. After the readout got its strip, `compact-moved`, `compact-far` and `full-far` were looked at again. No host shows an effect's editor at `:full` today, so those are the editor in a window of its own.

## Numeric mode
It scrolls at both sizes (806 px of content in 282, 763 in 441), but the labels are cut off: "Column 1, …" at compact, "Column 1, Row …" at full, so X and Y, and the rows, can't be told apart. The label is the effect's: see below.

## Left for the effect lane
1. Delete `:bend`, which turns `compact-editors-test` green.
2. `animation/effects/shape.clj`, `:warp`'s `:label`: `(str "C" (inc (long i)) " R" (inc (long j)) " " ({:x "X" :y "Y"} axis))`, as the canvas's readout names a handle.
3. `shape_test.clj`'s namespace docstring down to 5 lines.
4. Optional: a `:keyframe/reset-params` event would replace the transaction above.
