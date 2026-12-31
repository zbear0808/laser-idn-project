# As built: lists (02)

Branch `tech-debt-phase2/lists`, base `6db522e6b`. All three phases, and the document stamp on imports. Not merged or pushed. The status lines of `02-lists.md` and the overview are left to the integrator.

## Commits

| Commit | What |
|---|---|
| `1edcf761a` | An import (file or test pattern, read or refused) that returns after New, Open or a reopen changes nothing, not even a notice |
| `d7735f5ca` | Phase 1: `:cue-key` / `:cell-key` in the dialogs and their events; tests from slots to keys |
| `f646d7ae6` | Phase 2: `wrap-effect-instance-target` takes `:modulator/*`; the lock's own list goes |
| `b52e8326e` | The lock's Reroute rows as list events, on the old code |
| `3982c17bf` | Two retrigger tests name no effect that isn't there (see Deviations) |
| `4957d7e2e` | Phase 3: one address, one event; docs, plorer skill |
| `031d9e537` | Deslop: `list-handlers/select-sole`, used by both `open-editor`s |

## Red first

- Imports: 5 assertions of `an-import-for-a-document-that-was-replaced-changes-nothing-test`.
- Phase 1: `an-edit-of-a-cue-that-is-gone-does-nothing-test` on the old handlers (add-preset, set-name, set-target, set-trigger-mode).
- Phase 2: `"modulator"` left out: 16 failures in `lock-classifies-reordered-effect-targets-test`.
- Phase 3: "locked, only the notice": 10 assertions of `locked-reroute-edits-are-refused-test`.

## Tests, at the last source commit

- Unit, warm JVM: 44 namespaces, 865 tests, 0 failures. Before the deslop commit also `services.open-sweep`, `events.{recording-handlers,rig-handlers,zone-step-handlers,core}`, `views.vibes-desc`, `animation.chain-paths`.
- UI, fresh JVM: `cue-chain-list clipboard item-effects calibration-editor projectors-layout modulator-editor dialogs zones dark-controls main-window timeline-editor canvas-interaction color-picker compact-editors preset-param-editor setup-dialogs transform-clamp grid reroute`: 238 tests, 0 failures.
- kondo (`src test scripts`, `dev`, `.agents/skills`) clean; reflection check passes. Render counts in `chain-editor-subscriptions-test` didn't change.
- Not run: the full suites, any 200-seed sweep (`history-walk-test` now deletes, groups, reorders and selects list items: sweep `UNDO_FUZZ_SEEDS=200`), the UI gallery (its two rename events changed; only linted).

## Deviations, and what to know

- **A Retrigger from an effect that is gone does nothing.** It is a `:modulator/*` event, so phase 2 covers it; it used to restart the cue. Two tests in `show_time_test.clj` named a random effect; they name none now.
- **Locked, renaming a Reroute:** still refused, but the name field stays open until Escape or an accepted rename, since a refused event changes only the notice (§ 7). It used to close.
- `:selected-ids-override` / `:last-id-override` of `:list/select-item` are gone: nothing in `src/` sent them.
- `list-items-path` gives nil for `:timeline-items`: no list shows a show's clips. An `:owner-id nil` also gives nil.
- `list-id` spells ids (`list-editor-cue-chains-<uuid>`); a laser's list keeps its old node id.
- The cue-Reroutes row of the lock test went with `:chain/set-items`; the `:chain/update-param` row on `:cue-reroutes` stays.
- Tests got `tg/cue-list`, `tg/fx-list`, `tg/laser-list` and `fixtures/list-selector`, `fixtures/drop-before!` (in place of `set-cue-items!`).

## Shared files, small edits

`state/domains.clj` (two dialogs, the `:list-ui` doc), `services/show_clock.clj` (`edited-cells`, one require), `views/tabs/projectors.clj`, `events/handlers/{shows,projector,history,timeline}.clj`, `timeline/common.clj`, `timeline_editor.clj`, `header.clj`, `state/clipboard.clj`, `views/dialogs/common.clj`, `subs.clj` (names and docs only), `events/handlers/ilda.clj`. If another lane dispatches `:chain/set-items` or a `:component-id` in a new test, it needs the new form.

## The shared stash

This lane used `git stash` five times up to about 19:15, the last ones when two other lanes' entries crossed. Checked after the integrator's message, by file list for the commits and for the uncommitted tree, and by reading the hunks of the shared files: nothing in `input/`, `state/core.clj`, the settings cards, `animation/effects.clj` or the scorecard, no foreign hunk, no missing work, and the stash list was empty. The unit and UI runs above came after it. No stash since.

## Seen, not mine

`ilda-handlers-test/an-export-says-why-it-is-dark-through-the-pipeline-test` errors when its namespace runs on its own in a warm JVM that has reloaded `state.core` (no root context); it did so without this lane's changes too, and passes with others or in a fresh JVM.

## Fix round

From `32c2649fd` (integration), after `review-lists.md` and `review-structure.md`. Each finding was checked in the code first; all held.

| Commit | What |
|---|---|
| `5936ff3da` | Lists 1: a dropped `.ild` or `.svg` is read again. The drop stamps `:ilda/chosen` as well as what comes after it |
| `fdec13692` | Lists 3: an item's Enabled box, and a group's, are `applied-control`s |
| `e6af9501a` | Structure 2, 9 (the lists' half) and 10 |
| `e24822b9e` | Lists 2: the MIDI import is stamped and checked at both steps |

**Red first.** 1: six assertions of `svg-drop-loads-a-clip-test`, which now follows the drop to the read, the file's answer and the cue. 2: four of `import-asks-for-a-file-and-reads-it-test`. 3: three rows of `effects-cell-list-test`.

**Other senders of a stamped event:** none has the gap. Every handler that calls `h/same-document?` or compares a `:document-id` was traced to what sends its event, in `src` and `dev`. `:ilda/chosen` has two senders (the chooser and the drop); `:ilda/imported`, `:grid/cue-file-read`, `:effects/file-read` and `:file/save-as-result` have one each, all stamped. The banks and the timeline browser send `:ilda/import` or `:ilda/import-built-in`, which need no stamp. Pastes are stamped in `h/with-clipboard`, the show clock's chases in `show_time.clj`, and learning in the views.

**The guard in `applied-controls-test`.** `refused?` now asks the real handler behind the lock; the stub it had counted every edit of an effects cell's list as refused. A control whose handler throws when asked what it sends now fails the test, text fields apart (Enter, which `commit-field`'s rows cover). With the old boxes put back, that fails in two views. A row's render runs one body more, the box, so two counts in `chain-editor-subscriptions-test` went from 7 to 8 and 9 to 10; no other row runs.

**Addresses.** `chain-paths/list-address?` says which addresses there can be. A `:list/*` event with any other is logged as an error and changes nothing, as an unknown event domain is; a list that is only gone stays silent. A track can't be an owner any more: no list shows a track's effects. `test-support/grid`'s three helpers call the constructors.

**Tests moved, no case lost.** The 11 event types sent at a gone item became one row, the late paste, of `a-late-edit-of-a-list-that-is-gone-writes-nothing-test`; what counts as gone is `a-lists-items-are-found-where-they-are-now-test`'s. Copy and cut share one test, and "nothing to act on" is one table.

**Tests.** Unit, warm: 904 tests, 1 failure, which isn't this lane's (below). UI, fresh JVM: `cue-chain-list clipboard item-effects calibration-editor projectors-layout modulator-editor dialogs zones dark-controls main-window timeline-editor timeline-midi-import color-picker compact-editors transform-clamp grid reroute applied-value`: 199 tests, 0 failures. kondo (`src test scripts`, `dev`) and the reflection check pass. No full suite or sweep. No `git stash`.

**For the integrator:** `comments-test/short-docstrings` is red on the integration branch: `events/handlers/input.clj:2`, `events/handlers/timecode.clj:2`, `input/devices.clj:2` and `:369`, `state/core.clj:143`, `state/domains.clj:542`. None is in this lane's diff.
