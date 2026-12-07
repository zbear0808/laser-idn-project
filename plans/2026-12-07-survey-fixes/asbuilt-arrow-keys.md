# As built: lane A, arrow keys in the spatial canvas

Branch `survey-fixes/arrow-keys`, based on `survey-fixes/integration` (`4da6a4b5`).

## Commits

- `fba21b35` fix(spatial-canvas): the arrow keys move the selected point
  - `spatial_canvas.clj`: the two `case` forms on `KeyCode/…` symbols became one `condp =` giving `[dx dy]`, as `scale_canvas.clj` does.
  - `.clj-kondo/config.edn`: `:case-symbol-test {:level :error}` in `:linters`, with a one-line why.
  - `test/laser_show/ui_test/keys_test.clj`: `spatial-arrows-move-the-selected-point-test` fires KEY_PRESSED Right, Left, Up and Down on a mounted canvas with `events/dispatch!` redefined, and checks each dispatched `[x y]` moved by the fine step (0.005) on the right axis.

## Tests run

- Red: `clj -M:test-ui:mac-arm:test-ui-headless spatial-arrows-move`: 4 failures of 4, each arrow dispatched `[0.0 0.0]`.
- Green: `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.keys-test`: 6 tests, 34 assertions, 0 failures.
- kondo: the old `spatial_canvas.clj` (from `HEAD~1`, on stdin) gets 4 `:case-symbol-test` errors; `clj -M:kondo --lint src test --parallel --fail-level warning` on the tree: 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed, each file at its baseline count.

## Deviations

- The test is TestFX in `keys-test`, not pure: `:on-key` is a closure inside `interactive-canvas`'s description, with no seam to call it without a KeyEvent. It needs no app (`events/dispatch!` is redefined), as `canvas-interaction-test` does.

## Left

- Nothing in this lane. The only other `case` on a key code in `src/` (`views/dialogs/common.clj:82`) is on keywords, so it is correct.
