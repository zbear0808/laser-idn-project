# Timeline UI: the toolbar lane, as built

Branch `timeline-ui/toolbar`, off master `2cbe02a1`. Owner's ask: the timeline
editor's top bar buttons look wrong, and their icons are hidden when the
window is too small.

## What was wrong

Measured headless at 1400, 1100, 960, 800 and 640 px (`#timeline-toolbar`):

- The bar was one HBox, preferred width 1371 px: wider than the editor's
  default 1280 px. Past it, JavaFX shrank every control towards its minimum,
  and an icon's minimum (a Font Awesome glyph is a Label) is the width of
  "...". At 1100 px every transport, snap, loop, follow, zoom and panel icon
  showed "..." and was 14 px wide; "+ Track" read "+ ..."; the title "Un...".
- At 960 px (the editor's minimum) the bar's minimum was 972 px, so its right
  end fell outside the window, and below that it was cut further.
- The add-folder menu had no icon or text (an arrow alone, 50 px wide), and
  the menu buttons stood 32-33 px tall against the buttons' 24, the
  "+ Track" 25 and the snap combo 22.

## What changed

- The bar's controls sit in groups (`toolbar-group` in `timeline_editor.clj`:
  transport and record, position, tempo and ruler, add, grid, zoom, panels),
  each with `:min-width :use-pref-size`, so nothing inside a group ever
  shrinks; the icon Label itself (`toolbar-icon`) is `:use-pref-size` too, so
  a glyph never turns into "...".
- What gives way: the groups sit in two `wrap-row`s, left and right.
  `laser-show.views.components.wrap-row/wrap-row` is a FlowPane whose
  preferred width is its children on one row (a plain FlowPane prefers its
  wrap length, 400 px, and so wraps even with room). Wide, the bar is one row
  with the right groups at the right end as before; narrower than the one
  row, the spare space goes first, then each side wraps groups onto another
  40 px row. The show name's group is capped at 240 px
  (`toolbar-title-max-width`) and ellipsizes; nothing else shortens.
- One height: buttons, toggles, menu buttons and the snap combo in the bar are
  26 px (`toolbar-control-height`, scoped to `.tl-toolbar-wrap`); the
  icon menu buttons lost the inner label and arrow padding that made them
  tall and wide. The add-folder menu shows a folder-plus icon.
- Named sizes in `css/timeline.clj`: `toolbar-row-height` 40,
  `toolbar-control-height` 26, `toolbar-gap` 6, `toolbar-title-max-width`
  240. No new colour; no hex literal added.
- Stable ids: `timeline-toolbar`, `timeline-toolbar-left`/`-right`, the groups
  `timeline-toolbar-title`/`-transport`/`-position`/`-tempo`/`-add`/`-grid`/
  `-zoom`/`-panels`, and `timeline-ruler-mode`.
- Other bars sharing the classes: `.tl-toolbar`, `.tl-icon-button` and
  `.tl-toggle` are unchanged; every new rule is under `.tl-toolbar-wrap` or a
  new class, so the Shows tab's now-playing bar and the header, inspector and
  device-chain buttons look as they did.

## Screenshots (headless, `test-results/timeline-toolbar/`, not committed)

- Before: `before-1400.png`, `before-1100.png`, `before-960.png`,
  `before-800.png`, `before-640.png`.
- After: `after-1400.png` (one row, as before but even heights and the folder
  icon), `after-1100.png` and `after-960.png` (two rows), `after-800.png`,
  `after-640.png` (three rows on the left); the whole editor at each width:
  `after-editor-<w>.png`.

They came from a throwaway probe test, deleted before the commit.

## Commits

- `00b48776` fix(timeline-ui): the editor's top bar keeps every icon, and
  wraps when narrow
- `e478f543` refactor: deslop timeline-ui/toolbar: the bar's gap is one
  named size

## Tests

- New `laser-show.ui-test.timeline-toolbar-test` (`^:os-specific`, headless):
  at 960 px every button, toggle and menu button in the bar is at least its
  preferred width, its icon whole (not "...", not narrower than it wants),
  its text whole, inside the window, and all share one height; at 1400 px
  one row, with the panel toggles at the right end.
- Red before the fix (only the bar's id added): 41 failures. Green after:
  2 tests, 84 assertions.
- `laser-show.ui-test.timeline-editor-test` and
  `laser-show.ui-test.timeline-record-test`: 67 tests, 446 assertions, 0
  failures.
- `laser-show.comments-test`, `laser-show.docs-test`: green. kondo
  `--lint src test --fail-level warning`: 0 errors, 0 warnings. Reflection
  check: passed, baseline unchanged.
- Not run here: the full unit and UI suites (the integrator's gate).

## Deviations

- A new namespace, `views/components/wrap_row.clj`, not in the brief's list:
  the one-row FlowPane is a layout piece of its own, and
  `timeline_editor.clj` is already past 1,000 lines.
- `recording.clj`'s record controls weren't touched: their group's minimum
  keeps them whole.
- A wrapped row may start with its group's separator line (a 1 px dim rule at
  the row's left edge).

## Left

- The now-playing bar (`views/components/now_playing.clj`, not this lane's)
  builds its icon buttons the same way and would ellipsize them if its
  children ever outgrew the bar; it didn't at 700 px with nothing playing.
  Its fix is the same: `:min-width :use-pref-size` on its `icon-button`'s
  `fa/icon` graphic.
