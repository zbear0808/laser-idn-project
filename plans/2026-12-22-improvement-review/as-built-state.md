# As built · state lane (1.2, 1.3, 1.4, 1.14)

**Branch:** `improvement-review/state`, from `improvement-review/integration` at `35b3104f`. All four items are built. Nothing in the safety stage was touched.

**Red until a request is applied:** `laser-show.views.applied-controls-test/timeline-window-test` fails on this branch alone. Apply `state-views-request.diff` (§ Requests) when the lanes meet.

## Commits

| Item | Commit subject | What changed |
|---|---|---|
| 1.2 | Save the show zip without pretty-printing | `save-to-zip!` prints each member with `pr-str`, on one line |
| 1.3 (Q5) | Force the show zip to disk before it replaces the old one | `save-to-zip!` finishes the zip and forces it before the read-back and the move. The recovery copy goes the same way |
| 1.3 (Q4) | Run an event's follow-ups after its other effects | `in-effect-order` (was `state-first`): `:state`, `:input/sync-learn`, the rest in the map's order, `:dispatch`, `:dispatch-n` |
| 1.4 | Trim the last-n windows by copying… | `common.util/last-n`, used in `output/lsps.clj`, `state/history.clj`, `input/midi_clock.clj` |
| 1.14 | Show lock: keep a cell's controls… | D5, D6 and D7, in `events/show_lock.clj`; README's SHOW LOCK line |

Citations re-checked at HEAD: every finding still held.

## Red runs

- **1.2:** `a-saved-member-is-one-line-and-reads-back-the-same-test`, 3 failures: 221 lines for 1, and `(quote a)` read back as `'a`, with namespace maps on and off.
- **1.3 Q5:** `a-save-is-forced-to-disk-before-it-replaces-the-show-test`, 3 failures.
- **1.3 Q4:** 6 failures in 3 tests: the order itself; Capture with Record Quantization left the unquantized take as the recovery copy; Save, then Exit reached Exit before `:recovery/clear`.
- **1.4:** 5 failures with `last-n` still a `subvec` view: 1000 held for 5, 200 for 64, 1000 for 25, and 40 and 60 for 5.
- **1.14:** 27 failures, 3 of them the new tests' own set-up, fixed before the green run.

## Green runs

Focused namespaces only: serialization, persistent, recovery-store, examples, history and its walk, util, midi-clock, lsps, events core, recovery, recording, menu-file, trigger walk, latching, dark contract, connection, input events, rig autosave, output sync, show lock, history handlers, timeline handlers, projector handlers, routing contract, recording walk, vibe engine fuzz. kondo on `src test` and the reflection check pass. No timings were taken.

With the views request applied to my tree (then taken out): applied-controls, 9 tests; the trigger editor and timeline toolbar UI tests, 15; three timeline editor UI tests with Perform's and Zones', 38. No failures.

## Decisions and deviations

- **Speed (1.2):** only verify-b's bytes are claimed (936 to 226 MB for each write of the default show). Q1's save metric in the scorecard isn't added: the scorecard is a run for the integrator, alone on the machine.
- **LSPS (1.4):** a full window is now 64 small entries copied for each frame sent; its cost is *unverified*. verify-c also suggests recording only with "Read bridge replies" on. That would remove the cost, but it is more than the leak, so it isn't done.
- **1.3 Q4:** two tests pinned the old order. `save-remembers-before-what-waited-for-it-test` checked the handler's map order; `save-clears-the-recovery-before-what-waited-for-it-test` checks the pipeline's instead. The throwing-effect test reaches its inline follow-up through `:project/load`, because a `:dispatch` now comes after the event's own save.
- **D5:** learning stays open, so a learn can still replace a cell's binding.
- **D6:** moving the pattern from one laser to another counts as turning it on. The check asks what the handler would do, so under E-STOP any press of the button still hides the pattern.
- **D7:** the check is on `:timeline/apply-op`'s op, so the toolbar's tempo lock is refused too. The inspector's Follow already goes through `:shows/set-sync`, which was refused before.
- **Still allowed under the lock:** the alignment nudges (Now Playing and the inspector), which also move a timecode start that is set, and the timecode frame rate. D7 doesn't name them.

## Requests

**Views lane:** `state-views-request.diff`, beside this file. `git apply` it at the root. It wraps three controls in `applied-value/applied-control`, so a refused click goes back to the value that applies:
- `#timeline-tempo-lock` and `#timeline-overflow-tempo-lock` in `views/components/visual_editors/timeline/toolbar.clj`
- `#trigger-behavior-selector` in `views/components/trigger_bank.clj`

The inspector's Tempo and Starts at fields need nothing: `commit-field` already puts the stored text back.

## A mistake, repaired

`git stash` is shared by all worktrees. At 13:12 my stash and the views lane's crossed: I popped its `events/handlers/grid.clj` edit, and it popped my `events/core.clj`. I took both back out of my tree by hash, put its stash (`09db0b69`) back in the list, and messaged the lane at once with the restore commands. Checked afterwards: the views branch has its ⌥-click change in `grid.clj` and nothing of mine in `core.clj`.

## Left

Nothing in these four items, beyond the request above.
