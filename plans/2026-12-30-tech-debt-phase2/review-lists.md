# Review: lane `lists` (02)

Read at `af16c5a7f` on `tech-debt-phase2/integration`; diff `tech-debt-phase2/plan...tech-debt-phase2/lists`. The branch moved to `77d2101da` while I read. The probes ran there, except findings 2 and 3, whose probe started at `af16c5a7f`; line numbers are at `77d2101da`.

VERDICT: land after fixes

One blocker, two should-fix. The lists themselves hold: every finding is at an edge of them.

## Findings

### 1. An .ild or .svg dropped on a cue cell does nothing (blocker, *Ran*)

- **Where:** `:grid/drop-file`, `src/laser_show/events/handlers/grid.clj:176`; `handle-chosen`, `src/laser_show/events/handlers/ilda.clj:36`.
- **What:** the drop dispatches `:ilda/chosen` with the document stamp only on `:then`, not on the event itself. `handle-chosen` now returns `{}` unless the event has the open show's stamp, and a running app always has one. So the file is never read, and no notice says so. Before `1edcf761a` `handle-chosen` had no check, so the drop worked (*Read*).
- **Probe:** in the test-mode app, an SVG and an ILDA file dropped on empty cells left both empty, with no notice. The same `:ilda/chosen` with a stamp filled its cell.
- **Why the tests pass:** `svg-drop-loads-a-clip-test` (`grid_handlers_test.clj`) checks the unstamped event as the right answer and never sends it on.
- **Fix:** wrap the dispatched event in `h/for-document` too. In that test, send the drop's `:dispatch` through `ilda/handle` on `saved-show` and expect an `:ilda/read`.

### 2. A MIDI import that returns after the show was reopened lands in it (should-fix, *Ran*, was so before)

- **Where:** `handle-import-midi` and `handle-midi-chosen`, `src/laser_show/events/handlers/timeline/notes.clj:27`, `:35`.
- **What:** neither `:timeline/midi-chosen` nor `:timeline/midi-loaded` is stamped. A reopened file has the same show ids, so the notes go into the reopened show and it becomes unsaved. After New, a file that can't be read still shows its error.
- **Probe:** asked in one document and answered in the next, with the same show id: 1 track became 2, with "Imported 1 note on 1 track".
- **Why it matters:** the overview's ruling is that an import that returns late must not land in a reopened show. The lane applied it to ILDA, SVG and test patterns; this is the only import left without a check. Cue and effects files have the stamp, and rekordbox reads have a request id.
- **Fix:** `h/for-document` on both events, `h/same-document?` in `handle-midi-chosen` and `handle-midi-loaded`. Add the replaced-document row to `notes_test.clj`'s import test.

### 3. Locked, a Reroute's Enabled box shows off while the Reroute stays on (should-fix, *Ran*, was so before)

- **Where:** the check boxes at `src/laser_show/views/components/list.clj:286` and `:337` (`group-header`, `list-item-card`), through `enable-action`.
- **What:** the lock refuses `:list/set-enabled`, so nothing renders again and the native box keeps the click. The box then says off, and the Reroute still runs. The next click, also refused, puts it right by chance.
- **Probe:** box `true` → click → box `false`, stored `true`, notice "Reroute edit refused".
- **Why it matters:** § 7 says a refused list event changes only the notice. The app's other lock-refused controls use `applied-value/applied-control` for this reason.
- **Why the guard misses it:** `applied-controls-test` calls the handler with no real `ActionEvent`, and `enable-action` throws on that, which the test catches.
- **Fix:** both boxes in `applied-control`, with the address `[list item-id :enabled?]`. The list address has to reach the row for that. Add a row for an effects cell with a Reroute to `applied-controls-test`.

## Checked, no finding

**A random walk, *Ran*:** 6,000 list events over a cue's items, its items' effects, an effects cell with Reroutes (one in a group), a laser's calibration and a show's tracks, each run locked and unlocked.

| Checked | Result |
|---|---|
| Locked, a running Reroute never changes | holds; 195 refusals, over delete, cut, paste, drop, group, ungroup, rename, enable and collapse (collapse only when sent at a Reroute itself, which no control does) |
| A refused event changes only the notice, and writes no clipboard | holds |
| One undo step an edit, and Undo gives back the document | holds; only collapsing a group makes no step, which is by design (`history.clj:32`) |
| No list event sends a second event | holds |
| A reorder loses no track | holds for the drops the header can send. Only a drop *into* a track that isn't a folder loses one, and `header.clj:385` offers that on folders only |

**The editors, *Ran*:**
- Opened on an empty slot, a preset added, then Undo: the window stays open on an empty cue, edits work there, and Redo brings the preset back.
- A cell moved with its editor open keeps the editor and the selection.
- A bank add selects the new item, in one step labelled "Add Preset".

**By reading:**
- Every way in (button, shortcut, drag, check box, rename) sends the one `:list` address, so the lock sees them all. A list's right-click menu only sets targets, and `:cue-chain/set-item-target` is blocked.
- A locked paste that first reads the OS clipboard is judged when it comes back.
- A drag is taken only by the list it started in, by address. Copies go between lists of the same kind, with new ids.
- `:list-ui` is reset by New and Open (`state/domains.clj`), after the `inputs` merge too.
- No sender of the deleted events or of `:col :row` for the re-keyed ones is left in `src`, `dev`, `docs` or the skills.
- `wrap-normalize-timelines` goes by what changed, not by event type, so a track reorder is still normalized.

Not run: UI suites, sweeps, real drags with a mouse.
