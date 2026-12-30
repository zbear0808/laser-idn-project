# As built: lane `canvases` (1.7, 1.14)

## Commits
- \`b08e46d55\` fix: a held arrow key is one undo step, on canvases and sliders
- \`08e47ddb7\` fix: Corner Pin's handles are whole, and the angle editors keep their turns

## 1.7 · A held arrow key is one undo step
- `interactive-canvas` tags a plain arrow's dispatch with `[:canvas-nudge <run>]`. The run is a new id after each mouse press and each key that changes drag-info (Tab), not the selected point's id. Points are named differently in each canvas, and the pose and keyframe lanes keep theirs outside the canvas; this covers them all without touching those files.
- The clip nudge keeps its own key (a handler's key wins). Arrows with Ctrl/Cmd or Alt aren't tagged.
- **Sliders: fault confirmed.** Five Right presses on the Scan rate slider made 5 steps. `slider-key!` now sends `[:slider-key source-id]`. This covers every key that changes the value, so Home or Page Up within a second of an arrow joins its step.
- Only `gesture/slider` is covered. The plain `:slider`s (calibration brightness, quantize settings, toolbar, now playing) weren't checked; the rig's split width already has a coalesce key in its handler.

## 1.14 · Spatial, Rotation, Hue Shift
- `edge-inset` is 12 px: a hovered or selected handle reaches 11. Labels with no room to the right go to the left of their point. Checked in a snapshot of Corner Pin (compact and full) and Grid Warp (compact).
- All spatial canvases get the inset (Translate, Clip, Grid Warp and cue-side Corner Pin too).
- Dragged past ±360°, the dial holds there and takes up again when the pointer comes back to that angle.
- No `plane.clj`; `safety_editor.clj` untouched.

## Red first
- `drag_preview_test`: 16 failures. `canvas_interaction_test`: 4 (4, 8 and 12 steps for 1, 2 and 3; no key on an arrow). `modulator_editor_test`: 1 (four more presses of the held key, four more steps).

## Tests, all green at the end
- Unit: drag-preview, hit-test, canvas-interaction, sizing, comments, or-defaults (31 tests).
- Headless UI: canvas-interaction, modulator-editor, calibration-editor, keys, warp-editor, compact-editors, safety-editor, timeline-editor, applied-value, item-effects, keyframe-visual, preset-param-editor.
- kondo on `src test`: 0 warnings, also with `:unused-binding` on for the changed files. No type-hinted directory was touched, so no reflection check.
- `compact_editors_test` (Translate, Clip, Hue Shift) and `calibration_editor_test` (Grid Warp) aimed at pixels of the old mapping. Their pixels changed, not the values they expect.
- The full suites haven't run.

## Deviations
- No warm JVM, as the plan's § 8 says. The deslop pass found nothing to change, so it has no commit.

## Left
- Nothing in these two items.
