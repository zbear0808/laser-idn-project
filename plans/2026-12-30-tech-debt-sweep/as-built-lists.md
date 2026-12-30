# As built: lane `lists` (1.5, 1.6, 1.9, Enter on an untouched name)

**Status:** Built on `tech-debt-sweep/lists`, not merged (2026-12-30)

| Commit | What |
|---|---|
| "Chain lists: Paste appends when…" | 1.5. `item-tree/live-selection` drops the ids that aren't in the items; the list handlers, the list view and both editors read through it. `insert-after-id` appends when its target is gone or nil |
| "The cue and effects editors close…" | 1.6. New `events/cell_editors.clj`, `wrap-close-gone`, just outside `inner-pipeline`: after every event an open editor whose cell id names no chain is closed |
| "Every application-modal dialog…" | 1.9. `dialog-stage` focuses the default button for `:application-modal`; `:focus-default-button?` is gone, also from `docs/VISUAL_EDITORS.md`. Laser safety has no default button, so it is as before |
| "Enter on an untouched name…" | `inline_edit.clj`: Enter and leaving the field share `finish!` |

## Tests

Each was red first:

| Test | Red |
|---|---|
| `list-handlers-test/a-selection-of-items-that-are-gone-is-none-test` | 4 failures |
| `item-tree-test/live-selection-test`, and a gone or nil target in `insert-after-id-test` | didn't load: no `live-selection` |
| `cue-chain-list-test/a-selection-undone-is-not-shown-and-paste-still-adds-test` (UI) | 3 errors |
| `cell-editors-test/an-editor-closes-when-its-cell-goes-test`: 9 rows on each grid | 5 rows on each grid; the 4 that stay open passed |
| `dialogs-test/question-dialogs-keep-enter-and-escape-test`, with About and the recovery question (UI) | 3 failures |
| `dialogs-test/enter-on-an-untouched-blank-name-changes-nothing-test` (UI) | 1 failure |

After the fixes, macOS, other JVMs busy:

- 20 unit namespaces, 270 tests: one failure, two docstrings over three lines. Shortened, then `comments-test` and `cell-editors-test` green.
- UI: `cue-chain-list`, `dialogs`, `clipboard`, `item-effects`, `main-window`, `rig-report`: 72 tests green. `dialogs-test` again on the last commit: green.
- kondo on `src test scripts` clean, and on `src test` again at the last commit. Reflection check passed.
- Not run: the full suites, Windows and Linux. 1.9's fault only shows there (macOS fires the default button wherever the focus is), so the test asserts the focus.

`a-late-paste-for-a-cell-that-is-gone-writes-nothing-test` is unchanged and green.

## Beyond the reports

- Group failed ("not at same level") when a gone id was selected with live ones; Delete sent an edit that changed nothing. Both go with `live-selection`.
- Escape in a list with only gone ids selected cleared them, unseen. It is BLACKOUT now, as with nothing selected.
- `list_handlers_test`'s Ctrl+Shift row had a selected `:extra` that was in no item. It is an item now; the expectation is unchanged.

## Left

- **Undo of the first preset in a slot opened empty closes the editor** (*ran*: open the editor on an empty slot, add a preset, Undo). History drops empty cells from its snapshots, and `grid/keep-empty` puts back only a cell that is still empty when Undo runs, so the cell goes and 1.6 closes its window. Before, the window stayed, on a cell that no longer existed. It follows the brief, but the user may expect the window to stay on the empty cell. Keeping it needs a way to tell this from a pasted cell undone, such as a mark set when opening the editor made the cell.
- `views/tabs/projectors.clj` (lane `files`) reads the raw selection: with two effects selected and one undone, the list says "1 selected" but no effect editor shows until a click. The change is under Requests in the lane's reply:
  `selected-ids (:selected-ids list-ui-state #{})` goes, and after `effects`: `{:keys [selected-ids]} (item-tree/live-selection list-ui-state effects)`, requiring `[laser-show.animation.item-tree :as item-tree]`.
- AGENTS.md's `events/` row doesn't name `cell_editors.clj`.
- 12 #1 step 3 and 12 #2's re-keying: out of scope (§ 9).
