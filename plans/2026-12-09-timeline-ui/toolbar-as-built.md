# Timeline UI: the toolbar lane, as built

Round 2 (the owner's answers) replaced round 1's wrapping: see Round 2
below. Round 1 is kept as history.

## Round 1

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

# Round 2

Owner's answers: no wrapping; tuck what doesn't fit into a » menu, with
transport, record, the name and the panel toggles kept longest; and a show
rename that is always reachable.

## What changed

- `views/components/tuck_bar.clj` (new; `wrap_row.clj` deleted): an HBox
  whose `layoutChildren` lays the row out itself. Its `:user-data` names the
  tuck order, the overflow button's id and the separator class. It tucks
  children in that order until the row fits, hides a separator whose section
  is empty, shows the overflow button only while something is tucked, then
  shrinks a child whose min is under its pref (the title, to an ellipsis).
  The overflow button's items carry the id of the child they stand for as
  `:user-data` and show only while it is tucked, set at layout and again as
  the menu opens, so a rebuilt item can't show stale. Its min width is the
  untucked row, so the bar never pushes the window wider.
- Tuck order: zoom, ruler, tempo, quantize, snap, add folder, follow, loop,
  + Track, position readout. Never: title, transport + record, panels.
  Measured: 1400 and 1280 px nothing tucks; 1100 ruler, zoom; 960 + tempo;
  800 + snap, quantize; 640 + add folder, loop, follow.
- Menu items send the buttons' own events (the same maps or fns, built
  once in `toolbar`'s let): Lock tempo (n BPM) check item; Ruler submenu
  (radio Bars/Time); Add track; Add folder; Snap submenu (check Snap to grid
  plus a radio per value, `:timeline/set-snap :value`); Quantize submenu (the
  button's own items, `quantize-items` shared, ids prefixed
  `timeline-overflow-`); Loop and Follow playhead check items; Zoom out, Zoom
  in, Fit. The readout has no item (not a control). Ids:
  `timeline-overflow`, `timeline-overflow-*`, units `timeline-toolbar-*`.
- The zoom slider is 80 px (was 120), so the full bar (1274 px) fits the
  editor's default 1280 px and no existing test clicks a tucked button.
- Rename: the name in the bar already renamed in place on a double-click
  (`inline-edit-text`, Enter commits, Esc or focus loss cancels,
  `:timeline/set-name`; the Shows table's Title column also edits it). It now
  has the id `timeline-show-name` and a context menu with Rename show…
  (`timeline-rename-show`), which sends the double-click's event.
  `inline-edit-text` takes optional `:id` and `:context-menu`. A single click
  doesn't start an edit: the shared component (cue-chain and effect-chain
  editors too) starts on a double-click.

## Screenshots (`test-results/timeline-toolbar/`, not committed)

- Before (round 1's wrapping): `round2-before-{1400,1280,1100,960,800,640}.png`.
- After: `round2-after-<w>.png` (the bar), `round2-after-editor-<w>.png`
  (the editor), `round2-after-menu-960.png` and `round2-after-menu-640.png`
  (the » menu open).

## Commits

- `6da320c0` feat(timeline-ui): the editor's top bar tucks what doesn't fit
  into a » menu
- `d08abd96` feat(timeline-ui): rename the show from its name in the bar,
  or its Rename show… item

## Tests

- `laser-show.ui-test.timeline-toolbar-test`: at 960 and 640 px every shown
  button whole, inside the window, one height; transport, record, name and
  panels shown; » shown and its visible items exactly the tucked units'; at
  640 Loop (state shown, flips the show's loop) and Snap ▸ 1/4 (sets the
  snap, the dropdown follows); at 1400 nothing tucked, no », one row.
  Rename: double-click then Enter; Rename show… then Enter; a long name at
  640 px shown with "..." inside the window.
- Red: on round 1's code, the tuck tests fail (» never shows); without the
  rename change the rename test errors waiting for `#timeline-show-name`.
  Green: 3 tests, 120 assertions.
- `timeline-editor-test`, `timeline-record-test`, `dialogs-test` together
  with it: 77 tests, 690 assertions, 0 failures. `comments-test`,
  `docs-test` green; kondo src test at warning: 0/0; reflection check
  passed, baseline unchanged.

## Deviations and notes

- Touched `views/components/inline_edit.clj` and
  `views/dialogs/timeline_cue_editor.clj` (not in the brief's list): the name
  in the bar is built there.
- `inline-edit-text`'s mouse handler, installed once in `:on-created`,
  closes over the first render's `:on-start-edit`. Harmless for its three
  callers (constant maps), but a stale closure by docs/STALE_CLOSURES.md.

# Round 3: the review's findings

Reviews: `reviews/timeline-ui-toolbar-review.md` (1-6) and
`reviews/timeline-ui-quality-review.md` (F1, F5, F6, F7).

## Commits

- `e023475a` refactor: the toolbar moves to
  `views/components/visual_editors/timeline/toolbar.clj` (a move; F1).
  `timeline_editor.clj` is 792 lines (was 1201); `bar-beat-sub` is public
  there, as the editor uses it too.
- `065254bc` refactor: `quantize/same-beats?`, the one beats-within-1e-9
  match (F5): the snap combo's name, the record quantization radios, the »
  Snap radios and `grid-label`.
- `6c401a35` refactor(tuck-bar): `row-plan` decides from plain data (ids,
  roles, widths, gap, width) with a table test (F7); `:give-first`;
  `tucked-min-width` (was `untucked-min-width`); one measuring helper.
- `e3420b31` fix: one table of units (`toolbar-units`: children, `:tuck`,
  » items; findings 5, F6); `timeline-overflow-quantize-menu` (finding 1);
  the zoom group gives way first (finding 2); toggle groups for Ruler and
  Snap radios (finding 4); the wide test waits for its layout (finding 3).

## Finding 2: what holds

The zoom slider is 120 px again and shrinks toward 48 px
(`zoom-slider-min-width`) before anything tucks. That fits the editor's
default 1280 px with about 38 px to spare (macOS), tested by
`timeline-toolbar-fits-the-default-editor-test`. A 60-character name (the
title grows to 240 px) or the MTC chip doesn't fit at 1280 even so, so
that test isn't there; instead `timeline-editor-test` opens its editor at
1400 px (`roomy-editor!` in `open-timeline!` and `reopen-timeline!`), and
the wide test shows 1400 px holds with the MTC chip.

## Tests

- New `laser-show.views.components.tuck-bar-test` (unit): row-plan at six
  widths. Red: failed to load on the old tuck_bar.clj.
- `quantize-test`'s new `same-beats-test`. Red: no such var.
- `timeline-toolbar-test`: 5 tests. New: the default-width test (red on the
  previous tree: the slider never gives), the radios test (real clicks on
  Ruler ▸ Bars and Snap ▸ 1/16, already chosen; red without the toggle
  groups: the mark goes), the wide test with the MTC chip.
- With `timeline-editor-test`, `timeline-record-test`, `dialogs-test`: 79
  tests, 778 assertions, 0 failures. `tuck-bar-test`, `quantize-test`,
  `child-context-retention-test`, `comments-test`, `docs-test`: 26 tests, 0
  failures. kondo on src, test and scripts at warning: 0 errors, 0 warnings.
  Reflection check passed, baseline unchanged.

## Left

- inline-edit's `:on-created` closure (finding 8) as before.
- The two red runs for finding 2 and the radios were timeouts in
  `wait-for!` (the log doesn't name the line); their assertion counts
  place them at the slider and mark waits.

# Follow-up: record quantization radios

The Record Quantization radios (the bar's Quantize menu and the »
Quantize submenu) share a toggle group each, as Ruler and Snap's do.
`record-quantization-radios-keep-their-mark-test` clicks Off, already
chosen, through both menus: red without the groups (the mark wait timed
out), green after; with timeline-editor-test, 52 tests, 0 failures.
