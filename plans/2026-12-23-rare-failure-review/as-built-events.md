# As built: the events lane

Branch `rare-failure-review/events` from `81e91e9e`. Tests: 90 lines added, 760 removed. src: 87 added, 218 removed.
Wave 4 changed none of the reasoning: every finding was reread at HEAD and built, F4 in its milder form.

## 1. The § 3 bug (`abca32ba`)

`:chain/set-items` writes nothing for a cue or effect cell whose chain is gone (`cell-gone?`, `handlers/chain/core.clj`).

Its senders in src are three lists, all through `handlers/list.clj`:

| Sender | Why it still works |
|---|---|
| cue chain editor | opening it on an empty slot makes the cell (`grid/ensure-at`), and Undo keeps that cell while the editor is open (`grid/keep-empty`) |
| effect chain editor | the same |
| a laser's calibration | not checked by `cell-gone?`: its first write still makes the chain, now a row in the new test. A laser that is gone was already refused (`for-owner`) |

No src sender uses it for a timeline or for reroutes, so those are as they were.

Red first: the new test failed for the cue and for the effect cell before the fix.

## 2. Findings

| Finding | Done | Red runs seen |
|---|---|---|
| 03 F4 `88af96c7` | **milder**: the guard stays (below), the test is shorter; the locked test and the lock's line go | the kept test, with the guard off, for New and for Open |
| 03 F1 `b3e011b8` | whole, and the new row in `second-guarded-event-while-open-is-ignored-test` | the row, with `ask-about-the-rig`'s open check off |
| 03 F2, 05 F1 `867e4a79` | whole; the plain Try again stays as `try-again-writes-the-rig-and-quits-test`, with the real writer | that test, with `effect-rig-write` dropping `then` |
| 03 F3 `e8dafc59` | whole | |
| 03 F5 `56866191` | whole | |
| 03 F8 `cab6ae22` | folded: `rig-store/flush!` is wrapped to read the lock as the wait ends, so it needs no thread and no sleep | the new check, with `stop-rig-file!` unlocking first |
| 03 F6, 05 F7 `e857fae5` | whole, with the catch in `recovery-store/discard!` (D2) | |
| 03 F7 `4c1df53e` | three tests go, the scan's stays | |
| 03 F9 `a17f0235`, `a3b9dee2` | all ten shrinks; the gesture token in a commit of its own | |
| 05 F10, rig part `0d4e2d8b` | whole | |
| 05 F9 | not built (D5) | |

### Why 03 F4's guard stays

I ran a late paste through the pipeline with the guard off and the bug fixed (a scratch test, not kept):

| The paste is back after | List paste | Grid paste |
|---|---|---|
| New | **lands in the new show's A1** | replaces the new show's cue there |
| Open, a show without that cue | show unchanged | a stray cell |
| Open, the same show or a copy | **lands in the cue** | a stray cell |

A cue keeps its id through both: the starter show in `resources/default-show` has fixed ids, and so has a copy. In every case one Undo took it out and the show saved, so the harm is now minor, but the condition (a late list paste changes nothing) isn't met. With the guard on, all six left the state identical. `stale-paste?` had one caller left, so it is now a line in `with-clipboard`.

### Deviations

- 03 F9: without the save and restore of `turn-type`, `run-inline` only called `event-handler`, so it went too, and `docs/CLJFX_STATE_MANAGEMENT.md` names `event-handler`.
- Two tests are renamed to what they still check: `retry-success-quits-once-test` and `last-virtual-member-is-restored-by-undo-test`.
- `!submitted` and `:n` in `rig_store.clj`, which 05 calls dead code, are left: not on the list.
- Asked for by the integrator during the build: `events/new-learn-id` is gone (`61b416d3`).

## 3. Tests run

- The 16 unit namespaces of the touched code, with `trigger-walk` (default seeds), `history-handlers`, `comments`, `docs` and `or-defaults`: 335 tests, 0 failures, at the last commit. `state/history-test` and `live-edits-test` passed with the gesture token's cut.
- The reflection check passed before the last two commits, which touch no interop.
- UI: `dialogs`, `rig-report`, `main-window`, `clipboard`, `calibration-editor`, `item-effects`, `cue-chain-list`, `app-lifecycle`: 98 tests, two of them red:
  - `app-lifecycle-test/stop-on-an-interrupted-thread-still-lets-go-of-the-rig-test`: expected, see § 4.
  - `clipboard-test/copy-lights-the-same-chains-paste-test` timed out once waiting for the UI (3 s), with other lanes' JVMs busy. The namespace then passed twice alone. I didn't find the cause: look at it if the integrator's run shows it again.
- Not run: the whole suites, sweeps and TLC.

## 4. Red on this branch until the lanes merge

- **ui lane:** `app-lifecycle-test/stop-on-an-interrupted-thread-still-lets-go-of-the-rig-test` (07 F9 cuts it).
- **domain lane:** `events/handlers/input_test.clj:209` redefines `events/new-learn-id`, so that namespace doesn't load here, and kondo reports it: 1 error, the only one in `src test`.
