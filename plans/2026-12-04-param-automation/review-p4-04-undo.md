# Review P4-04: undo history of the fix round (a719bd35 and follow-ups)

Scope: `git diff fee156ce..param-automation/p4 -- src test`, the history parts: `events/handlers/history.clj` (`record`, the `:history/recording` and `:history/recording-write` branches), `state/history.clj` (`recording-step`, `commit-transaction`, `abort-transaction`), `timeline/param_recording.clj` (`mark-hand-moves`, `touch-step`), `events/handlers/recording.clj`, `events/handlers/chain/core.clj`. Reviewer: read-only, worktree `param-automation-p4-integration` (HEAD b9a8efa5, the same src and test as `param-automation/p4`).

## Ran

`clj -M:mac-arm:test -n laser-show.state.history-walk-test -n laser-show.events.history-handlers-test -n laser-show.timeline.recording-walk-test -n laser-show.events.recording-handlers-test -n laser-show.timeline.param-recording-test` at the default seeds: 101 tests, 754 assertions, 0 failures (log `test-results/logs/20261212-203647-441.log`). (`laser-show.events.history-walk-test` doesn't exist. The walk is `laser-show.state.history-walk-test`.)

A probe of `history/recording-step` on plain maps (below, finding 1).

## Findings

### 1. should-fix: a press that isn't the session's gets its first half folded into "Record Take n" (Ran)
`src/laser_show/state/history.clj:589-599` (`recording-step`): `base` is `(or (first tagged) (:baseline-snapshot tx) before-snapshot)` whatever press the transaction belongs to. Every pass write takes this branch, with or without Automation Arm (`events/handlers/recording.clj:165` sets `:history/recording-write` whenever there's a label). So a clip drag, a grid slider or a step-grid paint held while a pass ends has the part before the write folded into the Record step. Then:
- Undo "Record Take 1" also takes back the first half of the drag, and the drag's own step covers only what came after the write.
- Escape (`handle-abort-transaction`) restores the rebased baseline, so it can't put the clip back where the drag started.
- When tagged steps sit under that press, they and the press's first half are folded together.

The probe, with a "Move Clip" press open, no `:recording` tag, and no tagged steps: the stack after the write is `[["Record Take 1" {:n 1}]]`. That is the drag's baseline, not the document just before the write (`{:n 2}`).

Nothing is dropped or reordered. The risk is that an unrelated edit goes into the Record step under the wrong name. It is still better than before this commit, which sealed the press and then pushed a step for each later move.

Fix: use the press's baseline only when `(= sid (:recording tx))`. For any other press:
1. Commit it first: push its baseline under its own label if it changed anything.
2. Push the Record step from `before-snapshot`, folding no tagged steps, since they now sit under the press's step.
3. Keep the press open with its baseline rebased to `after-state`, as now.

Add a `recording-handlers-test` case: a `:history/begin-transaction` on a clip (another source) across `:recording/pass-ended`. It should leave `["…" "Move Clip" "Record Take 1"]` and a later step for the rest of the drag.

### 2. nit (owner question): an Undo mid-pass doesn't undo the move it took back from the recording (Read)
`timeline/param_recording.clj` `touch-step`: the runs live in the clock's runtime, and Undo doesn't reach them. Undo a recorded typed value or drag while the pass is open, and the `:params` value goes back, but the pass's write still writes the run with the undone value. Then Undo "Record …" takes back all of it. This is consistent with the intent ("undo never reads as a hand move"), but the owner may expect an undone move not to be recorded. If so, drop the runs of the `[e k]` the undone step touched, the same way `:aborted-gesture` does. Otherwise, note in C-4.6 that it stays.

### 3. nit: Undo then Redo of a hand move leaves it outside the fold (Read)
`state/history.clj:601-640` (`pop-undo` and `pop-redo`) make fresh snapshots, so the `:recording` tag is lost. The redone step stops `take-while`, and the pass's step no longer covers the moves under it. Nothing is lost, and they stay separate steps. Fix: carry `:recording` over from the popped snapshot, both ways.

### 4. nit: the rebased baseline reads the wall clock (Read)
`state/history.clj:597`: `make-snapshot` gets no `:timestamp`, so it calls `System/currentTimeMillis` inside the pure history path. Pass `now` through `recording-step`, as `step-snapshot` already does.

### 5. nit: `:aborted-gesture` is never cleared (Read)
`state/history.clj:574`. It survives every later press, undo and redo until the next abort (`persistent.clj:251` resets it on New/Open). It is harmless, since the gesture ids are fresh UUIDs, but it is a stale field that each tick reads. Clear it in `begin-transaction`, or once `touch-step` has dropped the run.

## Checked, no finding
- **Interleaved edits** (a clip move, a grid edit or a rename between hand moves): `take-while` stops at the first untagged step from the top. Steps under it keep their order and stay separate steps. None is dropped or reordered.
- **Redo:** the write's `push-undo-snapshot` clears redo, as any new step does (the behaviour before this commit). Undo then Redo of the folded step comes back to the state just after the write.
- **Dirty flag and Save:** `derive-dirty` (`state/history.clj:395`) compares the document with the saved one and doesn't depend on the stack. Folding steps from before a Save is fine.
- **Show lock:** `:edit/undo` and `:edit/redo` are refused while locked (`show_lock.clj` `blocked-events`). The fold's path doesn't touch the lock.
- **New/Open mid-session:** `:history` and the session are reset. `write-pass` refuses a report from another session (`recording.clj:1261`).
- **A press left open:** the rebase leaves `:last-activity` alone, so the press is still sealed after 60 s without activity (gesture alarm), and its touch ends with it. When a session ends without a write, its tagged steps are left on the stack, but the session id is a fresh `random-uuid` (`recording.clj:465`), so no later session folds them.
- **Coalescing:** the Record step has `:coalesce-key` removed, so a later nudge can't merge into it. A tagged step coalesced into an untagged top is simply left unfolded.
