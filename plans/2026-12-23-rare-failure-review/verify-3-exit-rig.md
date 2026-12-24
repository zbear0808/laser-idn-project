# Verify 3: Exit, the rig writer, the clipboard read, the lost-update detector

Findings checked: 03 F1, F2, F3, F4, F7, F9 and 05 F1, at `5ee1aba6`.

**What I ran.** In a copy under `/tmp` I made the src cuts of F1, F2, F3, F4 and 05 F1 together and deleted their tests. Ten test namespaces passed (253 tests, 0 failures), and kondo gave only unused-require warnings. Then I ran mutations and a probe on that copy (below). No UI suite was run.

## 1. Verdicts

"Src" is net lines, measured from the diff for F1 to F4 and taken from the report for F9. No finding touches light or a `Safety-reviewed` commit.

| Finding | Test vars | Area's verdict | Mine | Test lines that go | Src | Saved files? |
|---|---|---|---|---|---|---|
| 03 F1 | `an-exit-asked-again-…`, `an-open-asked-about-again-…`, `a-retired-app-s-queued-exit-…`, `an-exit-back-from-its-rig-wait-…` | cut both | **confirmed**, with one row added | 239 + 7 of helpers, less about 6 | 33 | no: every "ask before discarding" check stays |
| 03 F2 | `try-again-superseded-…` | cut both | **milder**: cut the src, shrink the test to a plain Try again | about 12 of 26 | about 10 (`core.clj`) | rig file: still written |
| 03 F2 | `a-retired-app-s-try-again-…` | cut both | **confirmed** | 30 | in the row above | as above |
| 05 F1 | `superseding-rig-carries-the-waiting-then-test` | cut both | **confirmed** | 56 | 4 (`rig_store.clj`) | as above |
| 03 F3 | the three `lost-update-*` | cut both | **confirmed** | 44 + 10 of helpers | about 39 | no |
| 03 F4 | `parked-paste-from-a-replaced-document-…` | cut both | **refuted for the guard**; fold the test | about 30 of 45 | 0 | **yes: the show can't be saved without it** |
| 03 F4 | `locked-paste-back-for-a-replaced-show-…` | cut both | **confirmed** | 27 | 1, and a docstring sentence | no |
| 03 F7 | timer, recent, ilda | cut test | **confirmed** | 29 | 0 | no |
| 03 F7 | `a-scan-that-throws-an-error-…` | cut test | **milder**: keep | 0 of 9 | 0 | no |
| 03 F9 | all ten shrinks | shrink | **confirmed**, one reason corrected | about 114 | about 16 | show and rig: the same checks stay in the tests named |

## 2. F1: every order

"Back" is the held request returning: Exit after its rig wait, or Open after its chooser.

### A slow rig write is up, after Exit on a clean show

The wait is at most 2 s (`flush-ms`).

| The user then | With the queue | Without it | Edit lost, or quits unasked? |
|---|---|---|---|
| does nothing | quits | same | no |
| edits | Exit's question | same (`ask-first`, no dialog open) | no |
| edits, Save | saved, then quits | same | no |
| New, on the clean show | new show, then quits | same (only a *queued* Exit checks its show) | nothing unsaved |
| edits, Exit | one Exit question | same | no |
| edits, New, then Cancel | Exit's question follows | **the app stays open; press Exit again** | no |
| edits, New, then Don't Save or Save | new show, the queued Exit drops itself | same result | no |
| edits, Open, then Cancel | Exit's question follows | **the app stays open** | no |
| edits, Open, then Don't Save | the chooser, with Exit's question on top | **only the chooser** (better) | no |
| edits, Open, then Save | saved, then the app quits under the chooser just asked for | **saved, the chooser, the app stays** (better) | no |
| the rig write fails, no dialog open | the rig's question | same | no |
| the rig write fails while New or Open asks | the rig's question comes later | **Exit dropped; the next Exit asks about the rig** | no |

Exit coming back from Try again takes the same branches.

### The file chooser is up, after Open on a clean show

The show can still change: MIDI, or a non-modal editor window, which the chooser's owner doesn't block.

| The user then | With the queue | Without it | Edit lost, or quits unasked? |
|---|---|---|---|
| picks B, no edit | B opens | same | no |
| edits, picks B | B's question | same | no |
| edits, Save, picks B | B opens | same | no |
| edits, asks for Exit, New or Open, picks B, then Cancel | B's question follows | **B isn't opened; choose it again** | no |
| the same, then Don't Save or Save on New | new show, then B | **new show only** | no |
| the same, then Don't Save or Save on Exit | quits | same | asked |
| cancels the chooser | nothing | same | no |

Save As's chooser has its own check (`same-document?`), which stays. Open Recent and Open Example load inside their own event, so nothing can come between.

### Why no order can lose an edit

`:system/exit` and the opening of a file are each reached only in the last branch of a `cond`. The cut changes what earlier branches return. It also removes `stale-exit?`, which only a queued event can meet, and the events sent again after an answer. So every exit or open possible after the cut is possible today.

### A likelier way in

The report says the chooser blocks the main window, so Exit can't be pressed. That isn't the whole story on macOS. The system's Quit goes through `GlassStage.requestClosingAllWindows` (*Read*, in the JavaFX jar), which sends a close request to every window without looking at the owner. I couldn't check whether macOS leaves Quit enabled under the file panel. It doesn't change the verdict: the cost is still a second press.

### What to add

`ask-about-the-rig` has its own check that no dialog is open. Once the queue is gone, that check alone keeps an Exit back from its wait from replacing New's question. I removed it in the cut copy and nothing went red (*Ran*). Add a row to `second-guarded-event-while-open-is-ignored-test`: an authorized Exit back with the rig `:write-failed` leaves the open question alone (about 6 lines).

The `log/info` in `ask-again` goes too, so a dropped request is silent. That is how a second press behaves today.

## 3. F2 and 05 F1: the carried Exit

**The carry can go.**
- Losing it takes a busy writer at Try again plus another rig edit before it is free. The newer rig is still written.
- `effect-rig-write` is the only src caller that passes a `then`.
- The instance check isn't needed once the callback closes over `then`: it also closes over its own app's `dispatch`, and `instance-handler` drops a retired app's events.

**But the test is the only one that takes Try again through the real writer.** In the cut copy I made `effect-rig-write` drop `then` altogether. All 274 tests of the eight namespaces I ran stayed green (*Ran*). The others check either the effect map (`menu-file-handlers-test` :768) or a `:rig/written` built by hand (`menu-system-handlers-test` :80, `rig-autosave-test` :131), and no UI test presses `#unsaved-retry`. A full disk, some space freed, then Try again is an uncommon path but a real one, and a regression there would leave the user pressing a button that never quits.

**So:** keep about 14 lines of `try-again-superseded-…`: a failed rig, Exit, Try again, the real writer, one exit, the rig in the file. Drop the gate and the superseding edit. Or have F9's shortened `retry-success-…` use the real writer in place of its hand-built event.

## 4. F4: the paste that comes back after New

**The report has the harm wrong.** It says a cell or a few items land in the new show and Undo takes them out. That holds for a grid paste. A list paste is different: it carries the cue's id in `:items-path`, and `:chain/set-items` does a bare `assoc-in`. When the new show has no such cue, that makes a chain that is on no grid.

*Ran*, with the guard cut: add a cue at an empty cell, paste into its list, New, the read comes back, rename a cue, Save As:

> Could not save …zip: this build couldn't open it again: content.edn at [:chains :cue-chains #uuid "83d7…"] is not on the grid

No file was written. The user can't see the stray chain, and only undoing back past the paste, with all work since, lets the show save again. With the guard back, the same steps save.

**The window is still rare.** New has to be handled between the paste's request and the FX thread's read. On a clean show that needs a backlog, such as Save, paste, New pressed quickly while the save holds the event thread. Once the FX thread is reading, its answer is dispatched in the same task, so a slow clipboard doesn't widen it.

**Verdict by the skill's table:** rare and loss is *fold*, and nothing else covers it. Keep `stale-paste?`, its branch and the stamp (about 11 lines). Shrink the test to about 15 lines: the list case, with a cue the new show doesn't have, checking that the state is unchanged.

**The locked test and its line can go.** With the lock on, a paste back is refused by the lock itself, so the worst case is a notice about a show that is gone.

**A gap to track:** the guard compares shows, not cues. Clearing the cue inside the same window, in the same show, should leave the same stray chain (*Read*). Having `:chain/set-items` ignore a chain that isn't there would fix both, and then all of F4 could be cut as proposed.

## 5. F7: the scan

`async_test` shows that `submit!` honours `:failed`. It can't show that the scan passes one. With this test gone and the scan's `:failed` set to nil, nothing went red (*Ran*); Scan would then stay busy until a restart. It takes an `Error`, since `networks/interfaces` and every driver's own scan catch their exceptions, so cutting is defensible. The report offers keeping it as the milder choice, and I take that: 9 lines, the only check of that wiring.

The other three hold. The recent read has `:failed nil`, so there is no wiring to lose, and the ILDA one is wording.

## 6. Confirmed, with notes

**F3.** The guard is installed in both `start!` and `start-test!` (`app.clj` :275, :404). In dev mode it throws off the event thread. On the event thread `:state` is always the first effect, and follow-ups read the state afresh, so nothing can write between snapshot and write. `7d67affb` says no writer outside the event flow was left for the check to excuse. No commit message says it ever caught a bug.

**F9.**
- `a-throwing-effect-…` :687-697: the conditions are overstated. One failure is enough, if it comes after another effect's inline follow-up. I found no event that ordinarily has both, and the harm is the wrong event's name in a notice, so the shrink stands.
- `rig-flush-…` :267-275: `rig-store/flush!` catches timeouts and interrupts, not an `Error` from the write, which would come out as an `ExecutionException`. That is what `:failed` is for. Keep the line, as the report does.
- `retry-success-…` :88-98: the same `may-discard?` branch stays checked by `exit-waits-for-a-rig-write-in-flight-test` :157-162, and :83-87 keeps the check that Try again's Exit carries its permission.
- `exit-waits-for-verified-show-test`: `save-failure-says-why-test` :296 and `failed-write-does-not-continue-test` hold the two halves.
- The gesture token: a wake-up for another press gets `{}`, and an early one sets the alarm again (`history.clj` :58-65). *Read* only; I didn't make that src change.
- `dispatch-later-…`: the helper `timer-threads` (3 lines) goes with the 50 timers.

**Requires to drop with the cuts** (from kondo): `helpers` in `show_lock.clj`; `menu`, `history` and `isolation` in `core_test`; `grid` and `persistent` in `menu_system_handlers_test`. The first applies only if `show_lock.clj`'s stale line goes.

## 7. What survives

| | Proposed | Survives |
|---|---|---|
| 03 F1 | 239 test (+7), about 35 src | about 240 test, 33 src |
| 03 F2 and 05 F1 | 112 test, about 16 src | about 98 test, 14 src |
| 03 F3 | 44 test (+10), about 40 src | 54 test, about 39 src |
| 03 F4 | 72 test, about 12 src | about 57 test, 1 src |
| 03 F7 | 38 test | 29 test |
| 03 F9 | about 114 test, about 16 src | about 114 test, about 16 src |
| **Total** | **about 636 test, 119 src** | **about 592 test, 103 src** |

By test var: of the 16 in cut findings, 13 are confirmed, 2 are milder (`try-again-superseded-…`, `a-scan-that-throws-…`) and 1 is refuted (`parked-paste-…`: the guard stays). All 10 shrinks are confirmed.
