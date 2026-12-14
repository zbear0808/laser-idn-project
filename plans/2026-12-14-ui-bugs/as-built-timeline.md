# As built: lane A timeline (T-4, T-5)

**Branch:** `ui-bugs/timeline`, base `ui-bugs/integration` (bebd2359). Platform mac-arm.

## Commits
- `f949175d` timeline: the chase tooltips name the timecode source (T-5)
- `e0a08126` timeline: the track and take rename field takes the focus and commits on blur (T-4)
- `91dc4534` refactor: deslop ui-bugs/timeline
- this note

## T-5
`timeline/toolbar.clj`: Play, Stop and To-start, when the show chases, say "Follows the CDJs" for a CDJ chase, and otherwise the timecode chip's tooltip (`timeline-subs/timecode-chip`), e.g. "Following LTC (Settings → Timecode)". A private sub `timecode-tip` holds only the tooltip, so the toolbar doesn't re-render with each timecode text. The tooltip follows the chip's state: with no timecode coming in it reads "No LTC coming in (Settings → Timecode)".

## T-4
`timeline/header.clj` `rename-field` now works like `inline_edit`'s field: it takes the focus and selects all its text when it shows, Enter commits, Escape cancels, and focus loss commits a changed name (an unchanged one only closes the field). A `::done` property stops the blur after Enter or Escape sending anything else. Commit and close are read from the field's `:user-data`, so the listener installed once uses the current ones. Every `:id` is kept.

## Tests (headless, mac-arm)
- Red first: `timeline-chase-tooltips-name-the-timecode-source-test` timed out waiting for the LTC tip; `a-track-rename-takes-the-focus-and-commits-on-blur-test` (timeline-editor-test) and `a-take-rename-takes-the-focus-and-commits-on-blur-test` (takes-test) timed out waiting for the field to have the focus (the canvas kept it). The new tests type with `robot.write` and move the focus to the canvas; neither focuses the field.
- Green: `-n laser-show.ui-test.timeline-toolbar-test` 7 tests, 0 failures; `-n laser-show.ui-test.timeline-editor-test -n laser-show.ui-test.takes-test` 58 tests, 379 assertions, 0 failures.
- kondo `src test scripts` at `--fail-level warning`: 0 errors, 0 warnings. Reflection check passed.

## Deviations
- T-4 is matched in place rather than reusing `inline-edit/rename-text-field`: that fn is private, and `inline_edit.clj` belongs to no lane here. So the header has a fourth copy of the focus, select-all and blur rule until the review's Phase 2.3 (`inline-edit/rename-field`, `:renaming-id` in app state) replaces both.
- `:renaming-id` stays in the editor's `fx/ext-state`, and the commit is still a closure. Both are Phase 2 (T-4's wider fix), not in this lane's scope.

## What's left
- Phase 2.3: one public rename field in `inline_edit.clj`, which the header uses, and then delete `header.clj`'s `rename-*` fns and `apply-op!` (T-10).
- T-5's wider fix (one wording for "timecode drives this show" in `now_playing.clj`, `show_table.clj` and the toolbar) is not done.
