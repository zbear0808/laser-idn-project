# 03: events, the core half

Read at `5ee1aba6`. Everything here is *Read*; no test was run. The area is 25 files, 348 tests, 7,568 lines. I read about 230 test bodies: all of core, menu_system, async, live_edits, latching, djlink, timecode, output_sync and recovery, menu_file from line 560, and most of show_lock, rig_* and ilda. The rest I judged by name. `safety_guard_test` and `dark_contract_test` were left alone, and so were the safety questions in `show_lock_test`, `rig_handlers_test` and `rig_autosave_test`.

## 1. Summary

| Verdict | Tests | Test lines that go | CI seconds | src lines that go (estimate) |
|---|---|---|---|---|
| cut both | 13 | 438, and 17 of helpers | 0.36 | about 107 |
| cut test | 4 | 38 | 0.03 | 0 |
| fold | 1 | about 25 of 29 | 0.11 | 0 |
| shrink | 10 | about 114 | 0.2 | about 16 |
| keep | the rest | | | |

About 630 test lines and 120 src lines. The seconds don't matter here. The gain is in `menu.clj`'s queue of waiting requests, the rig writer's carried `then`, and the lost-update detector.

Every origin below was found by reading (reactivity plans 02, 16, 19, 20, 21 and their follow-ups B9, B12, B12b, or a tech-debt plan). No commit message names a failure that someone saw.

## 2. Findings

### F1. Requests that wait behind the unsaved-changes question: **cut both** (4 tests, 239 lines, 0.06 s)

| Test | Lines |
|---|---|
| `menu-system-handlers-test/an-exit-asked-again-while-the-dialog-asks-waits-for-the-answer-test` :267 | 104 |
| `menu-file-handlers-test/an-open-asked-about-again-waits-for-the-question-open-test` :944 | 57 |
| `core-test/a-retired-app-s-queued-exit-never-quits-the-next-app-test` :523 | 56 |
| `menu-system-handlers-test/an-exit-back-from-its-rig-wait-asks-the-rig-s-question-after-the-one-open-test` :372 | 22 |

The helpers `asking?` and `waiting` (menu_system :259-265) go too.

**Conditions, Exit's half**
1. Exit pressed while a rig write is owed, within about half a second of a rig edit: uncommon.
2. The rig write takes long enough for a person to act. `:rig/flush` writes at once, so this is normally milliseconds, and 2 s at most: rare.
3. In that gap the user, who has just pressed Exit, edits the show and presses New or Open: rare.

**Conditions, Open's half**
1. The show changes while the native file chooser is up: uncommon.
2. New, Open or Exit is also pressed on the main window, whose input the chooser blocks because it is the chooser's owner (`events/core.clj:582`): rare.
3. The user then still picks a file.

The core test adds an app stopped and restarted in the same JVM while it answers Cancel.

**Harm: minor.** Without the queue the second request is ignored, as a second press already is (`second-guarded-event-while-open-is-ignored-test` :565). The question on screen stays, nothing is lost, and the user presses Exit or Open again.

**Origin:** `df0dd11c` (B12) and `3f38d073` (B12b), 2026-11-25.

**src, `events/handlers/menu.clj`, about 35 lines:**
- `ask-again` :57-68, `stale-exit?` :70-72 and `then-queued` :74-81;
- the `stale-exit?` branch :342-343, and the `if authorized` at :346-348, which becomes `(ask-about-the-rig state event)`;
- `:queued` in `close-confirm` :105, and the `then-queued` wrappers in the four confirm handlers :357-384.

Lines 241 and 344 call `ask-first` instead. `may-discard?` and `:authorized` stay: they stop an unsaved edit from being lost. A grep for `:queued`, `queued?`, `ask-again` and `then-queued` finds no other user in src, dev or the UI tests.

**Confidence: high.** Refuted by a way to press New or Exit on the main window while a chooser is open, or by a queued request whose loss costs more than a second press.

### F2. The rig writer carries a waiting Exit from one write to the next: **cut both** (2 tests, 56 lines, 0.28 s)

- `menu-system-handlers-test/try-again-superseded-by-an-autosave-still-quits-test` :106 (26 lines)
- `core-test/a-retired-app-s-try-again-never-quits-the-next-app-test` :492 (30 lines)

**Conditions**
1. The rig file couldn't be written: uncommon.
2. Exit, then Try again, while the writer is still busy with another write: rare.
3. A rig edit lands before Try again's write is taken. It is submitted with no delay: rare.

The second test adds an app restarted in the same JVM. `stop!` has already waited up to 2 s for that writer.

**Harm: minor.** The newer rig is written either way. Exit has to be pressed again, as `3f48651f`'s own message says.

**src:**
- `events/core.clj`: `carried-then` :258-264 and the instance wrapping in `effect-rig-write` :268-277. The `on-result` closure can hold `then` itself. About 10 lines.
- `state/rig_store.clj`: `submit!`'s 5-arity and the carrying in its swap and in `write-pending!`. About 6 lines.

**Goes with it, in the state reviewer's area:** `rig-store-test/superseding-rig-carries-the-waiting-then-test` :244 (56 lines, 0.02 s).

**Confidence: high.** Refuted by another caller that needs `then` to survive a newer write. `effect-rig-write` is the only src caller of `rig-store/submit!` I found.

### F3. The dev-mode lost-update detector: **cut both** (3 tests, 44 lines, 0.005 s)

- `core-test/lost-update-detector-test` :736 (24)
- `core-test/lost-update-check-has-no-exemptions-test` :761 (13)
- `core-test/lost-update-detector-is-off-outside-dev-mode-test` :775 (7)

The helpers at :725-734 (10 lines) go too.

**Condition:** another writer changes app state between an event's snapshot and its write: unreachable in a running app. The detector (`a37f6908`, 2026-11-16) works only in dev mode. Five days later `94218f27` made any write off the event thread throw in dev mode (`app.clj:275`, `state/core.clj` `check-write!`). A write on the event thread in that gap would have to come from the handler itself, and kondo bans that. The tests reach the state only because they run with no app, so no guard is installed.

**Harm: minor.** It is a log line for developers. `app-lifecycle-test/a-direct-write-while-the-app-runs-throws-test` covers the guard that replaced it.

**src, `events/core.clj`, about 40 lines:** `changed-paths` :114-123, `check-lost-update!` :125-131, `wrap-lost-update-check` :133-144, the snapshot half of `effect-state` :151-158, its uses at :753 and :779, and its name in the `handle-event-pipeline` docstring.

**Confidence: medium-high.** Refuted by a write path in a running dev app that `check-write!` doesn't see. The owner may still want it as a second net under the guard.

### F4. A clipboard read that comes back after New or Open: **cut both** (2 tests, 72 lines, 0.02 s)

- `menu-file-handlers-test/parked-paste-from-a-replaced-document-does-nothing-test` :1002 (45)
- `show-lock-test/locked-paste-back-for-a-replaced-show-says-nothing-test` :243 (27)

**Conditions**
1. A paste with nothing copied in the app, so it asks the OS clipboard: ordinary.
2. New or Open is handled between the event thread asking and the FX thread reading. That is one hop, and while the FX thread is busy reading no New can be pressed: rare.
3. For the second test, Show Lock is on by then as well.

**Harm: minor.** One cell or a few items land in the new show, and Undo takes them out. In the locked case the user sees a notice about a show that is gone.

**src, about 12 lines:** `stale-paste?` (`events/helpers.clj:86-92`), its branch at :104-105 and the `for-document` stamp at :102; `show_lock.clj:163` and its docstring sentence. `for-document` and `same-document?` stay: Save As, the cell files, learning and the chase use them.

**Covered elsewhere:** the ordinary paste after a read, in `grid_handlers_test` :76, `list_handlers_test` :399 and `step_grid_handlers_test` :418.

**Confidence: high** for the locked test and its line, **medium** for the rest. Refuted by a clipboard read that stays pending while the user can still press New, or by a paste that harms the new show beyond one Undo.

### F5. What a stopped app continues inline: **cut both** (1 test, 21 lines, 0.003 s)

`core-test/what-a-retired-instance-continues-inline-does-nothing-test` :470.

**Conditions:** an app stopped and another started in the same JVM (developers and tests only) + a save that outlasts `stop!`'s 1 s flush (rare). **Harm: minor.**

**src:** the `retired` check in `run-inline` (`events/core.clj:106-107`, about 2 lines). It repeats `guard-all` :814, which already drops every effect of a retired instance, including those of the follow-up. Without it the follow-up's pure handler runs and its effects are dropped.

**Covered elsewhere:** `a-retired-instance-does-nothing-test`, `an-event-running-as-its-instance-retires-does-nothing-test`, and `app-lifecycle-test/retired-app-*` with real apps.

**Confidence: high** for the test, **medium** for the src lines. Origin `39349c94`.

### F6. `events/flush!` on an interrupted thread: **cut both** (1 test, 6 lines)

`core-test/flush-on-an-interrupted-thread-returns-false-and-keeps-the-flag-test` :360.

**Condition:** something interrupts the thread that calls `stop!` or `flush!`: unreachable in the app. I grepped `.interrupt` in src and dev: every call restores the caller's own flag or interrupts a worker's own thread. Exit runs `stop!` on the event thread, where `flush!` returns false before it waits.

**Harm: minor.** **src:** the `try`/`catch` in `flush!`, `events/core.clj:986-990` (4 lines), and "or when interrupted" in two texts.

**Must go together** with `app-lifecycle-test/stop-on-an-interrupted-thread-still-lets-go-of-the-rig-test` :603, which fails without the catch. `rig-store-test/flush-on-an-interrupted-thread-…` :228 is the same case in the store. Both are other reviewers' areas.

**Confidence: high** on reachability. Origin `e70782b3`.

### F7. One effect's throw, tested once per effect: **cut test** (4 tests, 38 lines, 0.03 s)

`effects/async_test.clj:30` already checks that a throw in `:work`, an `Error` included, is logged and dispatches `:failed`. These repeat it:

| Test | Lines | Conditions | Harm |
|---|---|---|---|
| `core-test/a-timer-whose-dispatch-throws-is-logged-and-the-next-fires-test` :246 | 12 | the app's dispatch throws (rare) | minor: a log line. The JDK keeps the thread anyway |
| `core-test/a-recent-read-that-throws-an-error-is-logged-test` :1176 | 11 | a `StackOverflowError` reading recent.edn (rare) | minor: a log line |
| `core-test/a-scan-that-throws-an-error-still-ends-test` :1166 | 9 | an `Error` out of `discovery/scan`, which already catches each driver's `Throwable` (rare) | stuck: Scan stays busy |
| `ilda-handlers-test/an-error-reading-gives-the-sentence-an-exception-does-test` :184 | 6 | an `Error` while reading a file (rare) | minor: the wording |

Keep the guards: each is a `:failed` line, or `schedule!`'s catch, which is the only thing that logs a timer's throw.

**Confidence: high**, except the scan (medium). To be milder, keep that one, since it alone checks that the failure carries the scan's id.

### F8. Shutdown and the rig lock: **fold** (1 test, about 25 of 29 lines, 0.11 s)

`menu-system-handlers-test/shutdown-lets-go-of-the-rig-lock-after-the-write-test` :176 goes into `shutdown-wait-for-the-rig-is-bounded-test` :206. That test stays and gains one check: the lock is still held while `stop-rig-file!` waits.

**Conditions:** Exit has already waited for the writer (`exit-waits-for-a-rig-write-in-flight-test`), and a write is running again at `stop!` (rare). It matters only if a second window opens in that moment (rare). **Harm:** light doesn't change, and at worst the two windows' rig writes overlap.

**Covered elsewhere:** `rig-store-test/flush-waits-for-an-in-flight-write-test` :204. **Confidence: medium-high.**

### F9. Rare branches on likely tests: **shrink** (10 tests, about 114 lines)

| Test | Drop | Why | src that goes |
|---|---|---|---|
| `menu-file-handlers-test/exit-waits-for-verified-show-test` :656 | :685-704, and `refused?` :675-682 (28) | A Java object or `:tracks 42` in the show, then Exit and Save. `persistent-test/rejected-save-preserves-existing-archive-test` and `save-failure-says-why-test` cover both. Keep the failed move and the good save | none |
| `core-test/dispatch-later-runs-on-the-scheduler-test` :202 | :219-222, :228-233, :241-244 (14) | An entry with no delay and a negative delay: every caller gives a number. 50 timers on one thread tests the JDK | the delay check, `timers.clj:38-40` (3) |
| `menu-file-handlers-test/chooser-open-rechecks-a-document-changed-while-choosing-test` :863 | :911-923 (13) | The show replaced while the chooser blocks the window. :934-940 keeps the stricter case | none |
| `menu-system-handlers-test/retry-success-after-a-new-edit-asks-again-test` :74 | :88-98 (11) | A failed rig write + an edit in the milliseconds of the retry. Loss, so fold: `exit-waits-for-a-rig-write-in-flight-test` :157-162 keeps the same check (`may-discard?`) | none |
| `core-test/a-throwing-effect-shows-a-notice-and-the-rest-run-test` :668 | :687-697 (11) | A second effect fails after the first one's follow-up also failed. Harm: the notice names the wrong event | the save and restore of `turn-type` in `run-inline` :108-112 (4) |
| `rig-autosave-test/last-virtual-member-is-restored-on-abort-test` :206 | :221-230 (10) | A press that removes a projector: no control sends `:projectors/remove` with a gesture id | none |
| `core-test/rig-flush-dispatches-then-even-when-the-wait-fails-test` :259 | :267-275 (9, and its 0.2 s) | `rig-store/flush!` catches its own timeouts, and `:rig/flush` always has a `:then` (`menu.clj:332` is its only sender) | none: `:failed` is one line |
| `core-test/all-discoverers-fail-gives-scan-failed-test` :1123 | :132-138 (7) | One discoverer fails while another times out. The timeout has its own test | none |
| `core-test/gesture-alarm-replacement-and-retirement-test` :64 | :84-85, :90-91, :97-98 (6) | A cancelled 60 s alarm that fires anyway | the token in `effect-gesture-alarm` (about 9) |
| `effects/async-test/a-refused-fx-hand-off-goes-to-failed-test` :61 | :80-84 (5) | No toolkit, and a dispatch that throws: a fault inside the handling of a fault | none |

The gesture token is redundant: `handle-gesture-timeout` (`handlers/history.clj:58-65`) does nothing for a press that isn't the open one, and sets the alarm again if it isn't due. After `stop!`, the retired instance drops the event.

**Confidence:** high for async, rig-flush and all-discoverers. Medium for the rest. The token's src change deserves its own review, since undo depends on it.

## 3. Keeps and close calls

**Close call for the owner: the context epoch.** `core-test/an-instance-writes-only-into-its-own-context-test` :580 (17 lines) and `state/swap-state-in-epoch!` guard an event that passes the retired check and then writes after another `init-state!`. That needs a restart in the same JVM plus an event that outlasts `stop!`'s 1 s flush. Users never restart in one JVM, but the UI suite does it constantly, so removing it could bring a rare flaky test. I kept it. To settle it, check whether `retired-app-cannot-commit-after-restart-test` still passes with `reset-state-vals!` in its place.

**Keeps scoring 5 or more**
- `exit-waits-for-a-rig-write-in-flight-test` (7.0): Exit within half a second of a rig edit is likely enough, and it guards a lost edit.
- `a-throwing-handler-shows-a-notice-test` (5.5): one condition, a bug in a handler.

**Other keeps**
- `exit-asks-about-a-rig-write-that-failed-while-it-waited-test` (4.0): a full disk alone, and the rig edit would be lost.
- `shutdown-wait-for-the-rig-is-bounded-test` (4.0): a stalled disk alone would hang Quit.
- `a-retired-instance-does-nothing-test` (4.0) and `an-event-running-as-its-instance-retires-does-nothing-test`: the fence that isolates the UI suite's apps from each other.
- `scan-runs-every-discoverer-test`, `failing-discoverer-gives-warning-test`, `slow-discoverer-times-out-test`: one bad add-on.
- `strict-events-rethrow-*` (3.0, 2.5): the test suites run in strict mode.
- `save-as-chooser-for-a-replaced-document-saves-nothing-test` (2.0): as rare as F4, but it would write the wrong show over a file, and the guard is 3 lines.
- `live-edits-test/a-throw-drops-only-that-entry-test`, `tick-state-releases-and-returns-a-failure-test`: one bad edit on the show clock's tick.
- `live-edits-test/release-never-shows-the-old-value-test`: its window opens at every release of a drag.
- `djlink stale-status-after-disable-ignored-test`, `timecode stale-ltc-results-are-ignored-test`: switching a source off while packets arrive is ordinary.
- `latching-test`: BLACKOUT and E-STOP. Light.
- `show-lock-test/coordinate-and-reset-respect-current-review-test` (4.0, 164 lines): long and full of coincidences, but it is the safety zone's question. Not proposed.
- `rig-autosave-test/same-id-show-edit-restores-the-old-rig-definition-test`: two groups with one id. Uncommon, and it protects a saved definition.
- `rig-autosave-test/write-failure-shows-a-notice-and-retries-test` :133-135, a result for another path: can't happen in the app, but it is 3 lines and `this-file?` also covers having no rig file.

## 4. Where the script misled me

**High scores that were keeps**
- The scan tests score 3.5 to 5.5 because their shared helper `scan-with-networks!` has a promise and `with-redefs`. Two of them (`scan-result-carries-the-os-test`, `-the-networks-test`) stage nothing rare.
- `strict-events-rethrow-*` score on "throw" alone.

**Finds it scored low**

| Test | Score |
|---|---|
| `an-exit-asked-again-while-the-dialog-asks-…` (104 lines, the largest find) | 3.0 |
| `an-open-asked-about-again-…` | 3.0 |
| `parked-paste-from-a-replaced-document-…`, `locked-paste-back-for-a-replaced-show-…` | not listed (under 2) |
| `an-exit-back-from-its-rig-wait-…` | not listed |
| `lost-update-*` | not listed |

**Signals that would help**
- Name words: "replaced", "back", "asked again", "queued", "parked", "superseded", "meanwhile".
- Nested `testing` strings that start with ";" or contain "while", "meanwhile" or "by then": in these files they mark a chain of coincidences.
- Test length for a pure handler test: over 50 lines with three or more `testing` levels was a find more often than not.
- `:force?`, `:rig-waited?` or `:authorized` in an event the test builds by hand: it stands in for a race.
