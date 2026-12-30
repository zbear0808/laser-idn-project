# As built: lane `canvases` (1.7, 1.14)

## Commits
- `b08e46d55` fix: a held arrow key is one undo step, on canvases and sliders
- `08e47ddb7` fix: Corner Pin's handles are whole, and the angle editors keep their turns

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

## Fix round
From `review-structure-tools.md` (should-fix 3, and nit 8's spatial mapping), on `47950b0ad`. Both findings hold.
- `e942b3c7b` test: one test for a canvas's held arrow key
- `d82322c1d` refactor: the spatial canvas's mapping is public, and its tests share it

- **Held arrow:** `a-held-arrow-key-is-one-undo-step-a-point-test` is gone. Its cases (held, with Shift too; after Tab; after a click) are in `keys-reach-the-canvas-and-the-wheel-its-parent-test`, beside Alt. With the new run on a press taken out, or the one on Tab, that test fails. It checks the keys sent, not the undo count: the slider case in `modulator_editor_test` checks that a coalesce key on an event makes one undo step.
- **Mapping:** `spatial-canvas/world-to-canvas` is public, with a docstring; no behaviour change. Three test sites use it (the fourth went with the deleted test), and `compact_editors_test` no longer works it out.
- **Tests, green:** headless UI canvas-interaction, calibration-editor and compact-editors (34 tests); unit drag-preview and comments (12); kondo on `src test`, 0 warnings.
