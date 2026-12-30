# Built: ui-live

**Status:** Review (2026-12-30)   **Last verified against:** 587bc1faf

14 commits on `test-audit-review/ui-live`, from `73e58b915`: 5 of rows and fixes, 9 of cuts and tags. No change to `src/`.

**Totals:** 25 whole tests gone, 3 shrunk to what only they hold, parts of 8 more. 154 lines in, 628 out: **474 net**, across 16 files. No CI time measured.

## Rows and fixes, each red once with `src/` broken, then put back

| Where | Break it was red on |
|---|---|
| `r07-blackout-pad-test`: the lit button's events | the lit button sends `:transport/play` |
| `escape-cancels-learn-test`: the key held through the learn, then the next Escape is BLACKOUT | the Escape that cancels a learn isn't held in `handle-key!`: its repeat went dark. (The last wait, for the next Escape, had no break of its own) |
| `a-file-drag-fits-its-own-grid-test` (new, unit) | `:svg` out of `file-payload?` |
| `effects-cell-says-what-it-holds-test` (new, unit) | the tooltip's plain names gone; "Groups only" gone; the Master's line gone |
| `every-panel-is-whole-test`: panels with a title are those in `places` | `:vibes` out of `places` |
| `panel-px-test` and `every-edge-drags-…`: `:main/preview`, sizes compared in px | `stored-size` always px (both red) |
| `grouped-list-can-group-collapse-and-delete-selection`: looks for the group, collapses it, deletes it | Group makes an empty group |
| `settling-ends-when-props-bring-the-value-test`: no pump right after the props | `caught-up?` never true for a value |

F6: two canvas tests shorten `settle-ns` to 100 ms. `release-keeps-showing-…` ends its pump with a press and Escape instead: with 100 ms, five slow pulses could have outlasted the settle it checks.

## F1 and F2 on today's tests

Escape is BLACKOUT now; the rules went to the same rows, so the cuts hold, with one exception.
- **Kept, shrunk:** `focus-loss-during-the-hold-never-clears-test` has gained a timeline editor part that nothing else holds. It is now `an-estop-hold-ends-as-the-timeline-editor-loses-the-focus-test`. Red without the editor's `:on-focused-changed`: the release then cleared E-STOP. Its main window part went (`r18`, `window-focus-lost-releases-pad-holds-only-test`).
- `escape-turns-blackout-on-test` (it was `escape-turns-estop-on-test`) went: `r04` has idle, playing, stopped and already dark, with the cues held; `escape-always-stops-test` and the two window and focus walks press the key.
- `existing-holds-…` is now `a-hold-releases-after-its-context-changed-test`, one hold. Red with `decide` skipped in a text field or with the keyboard off.
- `a-click-never-switches-the-master-off-test` is now `the-active-box-switches-the-master-off-test`.

## Tags

`keyboard_trigger_test` and `resizable_panels_test` have `^:os-specific` on tests, not the namespace. It stays on `escape-always-stops`, `escape-cancels-learn`, `modal-windows-…` and `command-modifier-…`; and on `a-small-window-…`, `the-preview-makes-room-…` and `shortcuts-test`.

## Not done

- `drag-example-cue-onto-cell-test` stays, as verify-2 says.
- `grid_test`'s `native-cell-drag-clears-on-drop-and-escape-test` stays. It is skipped headless, so CI never runs it, but it does run in a windowed suite, and no answer says to drop it.
- `key_filter_test` keeps the tag on its namespace. Its one test left fires a plain key, so the tag could go; no list has it.

## Tests run

`clj -M:warm`, all green after the last change to each file: `dark-contract`, `drag-drop-cell`, `grid-tab`, `panels`, `docs`, `comments`, and the UI namespaces `dark-controls`, `keyboard-trigger`, `resizable-panels`, `canvas-interaction`, `cue-chain-list`, `file-browser`, `grid`, `clipboard`, `compact-editors`, `key-filter`, `cue-load`, `projectors-layout`. kondo on `src test`: no warnings. Not run: the full suites, `^:timing`, any other OS.
