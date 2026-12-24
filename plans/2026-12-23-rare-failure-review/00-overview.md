# Rare-failure review: overview

**Status:** In progress (2026-12-23)   **Last verified against:** 5ee1aba6
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-22-improvement-review/00-overview.md` (wave 4 edits some of the same files)

## Start here

The owner asked which tests stage failures that need several things to go wrong at once. Eight reviewers judged the tree with the `rare-failure-audit` skill (`01-` to `08-`), and six fresh ones tried to refute every cut (`verify-1-` to `verify-6-`), many by breaking the guard in a scratch copy. **Where an area report and its verify report differ, the verify report wins.** The approved cuts are built: about 4,050 test lines and 230 src lines net.

**The owner answered on 2026-12-23: "All star".** So D1 A, D2 A, D3 A, D4 A, D5 B (keep), D6 A, D7 B (rows go, src checks stay), D8 A, D9 B (not now).

The six lanes are merged and the whole diff reviewed (`review-*.md`; two should-fixes in code, both fixed). Next is the gate, then the land. It waits for master's Windows UI job (`a-dropped-entry-aborts-its-press-test`; its fix is on `improvement-review/drag-abort`).

## 1. What survives

Reading and scratch-copy mutations, not a landed change. Lines are the reviewers' counts, so take them as about right.

| Check | Findings in | Test lines | src lines |
|---|---|---|---|
| verify-1 shutdown | 01 § 2.1, 2.4, 2.5; 02 F1, F3 to F5; 03 F5, F6, F8; 05 F7; 06 R5; 07 F2, F9; 08 # 1 | 687 | 18 to 21 |
| verify-2 backend | the rest of 01 | 416 | 13 |
| verify-3 Exit and rig | 03 F1 to F4, F7, F9; 05 F1 | 592 | 103 |
| verify-4 events | 04 | 777 | 18 |
| verify-5 timeline, render | the rest of 05 and 06 | 797 | 36 |
| verify-6 UI, drivers, tooling | the rest of 02, 07 and 08 | 629 | 41, and 20 in `scripts/` |
| **All** | | **about 3,900 of 124,000 (3 %)** | **about 230** |

About 210 of 4,900 tests change. The time saved is under 30 s of summed CI test time, nearly all in the backend and UI tests.

**Refuted, so they stay:** the clipboard read's show check (03 F4's guard), the rekordbox import's second timecode check (04 F10), an add-on's failed load being forgotten (02 F11).

**Gone already on wave 4:** 02 F2 and F12.

## 2. Themes

1. **Quit and restart in one JVM.** The shipped app exits after `stop!`, and nothing in it interrupts the thread that stops. About 30 tests stage one or the other, once per device owner.
2. **The same rule tested once per caller:** effect addressing by id (04 F1), releases (02 F5), an effect's throw (03 F7).
3. **Tests older than the walk or table that now covers them:** 06 R2, 05 F2.
4. **Tests that outlived their bug:** the code that could fail moved away (01 § 2.9, § 2.10; 06 R1; 04 F2).
5. **All came from plans, reviews or models.** Of the cuts, only 01 § 2.10's thread-state test and some of 05 F2's cases were ever seen, in CI and in a sweep.

## 3. Found on the way

- **Fixed: a late list paste left a show that couldn't be saved.** `:chain/set-items` writes nothing now for a cue or effect cell that is gone (`abca32ba`). The clipboard read's show check stays: cue ids survive New and a reopen.
- **Fixed in review: an interrupted `(stop!)` skipped every release after `events/flush!`,** more than D2 said. The flush has the catch its siblings have.
- **Two cuts not made:** the colour picker's and the modulator's "behind a reorder" UI tests (07 F3), since 04 F1's fold leans on them.

Guards that stay in src with no test of their own on a push. Each is rare with minor harm by its report, or approved as such (D4, D6, D7):

| Guard | From |
|---|---|
| `recover!`'s second `@running?`; the session taken at the throw; the second `late?`; a second stop's deadline | engine as-built |
| `pull-loop`'s own `@running?`: the C-3 row goes red only with both reads gone | verify-2 § 2, engine as-built |
| `record-outcome!`'s run and session tokens; `report-ok!` ignoring a stopped run (green at the walk's default seeds) | 01 § 2.2, verify-2 § 2 |
| `drain!`'s second wait (untested before too) | verify-1 § 3 |
| `join-fully`'s loop on an interrupt, its one real path being an LTC line's close; the stops of the show clock and the gamepad that promise it in their docstrings | 02 F1, 06 R5, verify-1 § 1 |
| the show clock's warning when its last tick outlasts the wait | 06 R5 |
| djlink's restored interrupt; djlink refusing a request after `release!` (the app-lifecycle test checks only the devices and Link) | 02 F1, F5 |
| `:rig/flush`'s `:failed`: without it, a wait that throws leaves Exit doing nothing | 03 F9 |
| a throw in a timer's dispatch being caught and logged | 03 F7 |
| a stale scan *failure*; a scan result delivered twice | 04 F9 |
| the refusal to open or refill the unsaved-changes question with a generic event | 04 F8 |
| `:show-clock/cue-ended` with no run or no position ids, and the `contains?` checks on a chase report. **On the path that can start output after Stop** | 04 F11, D7 |
| Capture's clamp at a restart. Without it a phrase lands a bar late | 05 F6, verify-5 § 3 |
| `stamp-new` keeping `:pass-floor`, and `open-pass` keeping `:nil-stamps`: only `RECORD_FUZZ` seed 34, so nightly, not on a push | verify-5 § 4 |
| the effect's id in `slider-source-id` | 07 F6 |
| `replace-learn-listener!` comparing ids (untested before too) | verify-6 § 3 |
| a stopped app's late result from MIDI, Link, a scan or a learn going to the app that asked. The three `core-test` tests hold the dropping, not the routing | 02 F3 with 07 F2, verify-1 § 4 |
| `send-provided!`'s own `@running?` (untested before too) | verify-2 |
| the MIDI port that fails to close; a drop heard after the reconnect | 02 F7, F8 |
| the OSC port move; two Step Grid clauses | 04 F7, F4 |
| the wait for a dead session's close after a late reopen throw | 01 § 2.3 |

## 4. Decisions

**D1. The bulk: every surviving cut not named below.** None changes when light goes out. A few tests of saving fold (05 F4, F10; 03 F8) and their guards stay, except the check for a zip that names one file twice, which is refused without it. Includes the dev-mode lost-update detector (39 src lines), which a later guard replaced.
- A ★ Do them all. About 2,400 test lines and 125 src lines. Cost: the untested guards in § 3.
- B Only the tests, no src.

**D2. A developer's REPL interrupt of `(stop!)`.** Only an nREPL interrupt can reach these guards. Without them, that one release is left undone until the JVM ends.
- A ★ Not worth guarding: the tests go, and about 15 src lines in `common/worker.clj`, `events/core.clj` and the two stores. The two real interrupts (the output thread in `stop-all!`, an LTC line's close) keep their guards.
- B Drop the tests, keep the guards.

**D3. An Exit or Open that waits behind the unsaved-changes question.** Today, if a question is already up when Exit comes back from a slow rig save, Exit waits and asks after it. Without the queue, you press Exit again after a Cancel. No order loses an edit or quits unasked. Includes the Exit carried from one rig write to the next.
- A ★ Remove it: about 340 test lines and 47 src lines.
- B Keep it.

**D4. Rare cases about light.** Output tests around Stop (01, verify-1 § 2.1 to 2.5) and late clock reports after Stop (06 R2). Only tests go, apart from 01 § 2.9, whose 13 src lines aren't about light. Each kind of case keeps at least one test.
- A ★ Do them as the verify reports say. 01 § 2.9 also needs TLC and the 200-seed walk.
- B Leave all of them.

**D5. Files set aside in the same second** (05 F9). A broken rig or declined recovery copy gets a "-2" name if one was set aside in that second.
- A Remove it: 7 test and 10 src lines. The newer broken rig could then be overwritten.
- B ★ Keep it: too little saved for something that can lose a file.

**D6. Tests from `Safety-reviewed` commits:** forged dialog writes, which nothing in the app can send (04 F8, 40 test lines, the guard stays), and logging an unreadable network list once (02 F10, 10 test and 5 src lines, logging only).
- A ★ Both.
- B Neither.

**D7. Malformed clock reports** (04 F11), which the clock never makes. The src checks sit on the path that can start output after Stop.
- A Drop the test rows and the 4 src lines.
- B ★ Drop the test rows (18 lines), keep the src checks.

**D8. Timelines in grid cells that follow timecode** (06 R1). The grid refuses timelines since November, but a crafted project file still gets one in. 150 test and 12 src lines, one of which walks every grid cue on each tick.
- A ★ Opening such a file is refused, and the code goes. Blocks timelines from coming back to the grid without new work.
- B Keep it.

**D9. Further src simplification in the streaming engine** (01 § 2.12, about 40 lines), possible once the tests go.
- A Plan it.
- B ★ Not now: every line needs the model and the walk rerun, for little gain.

Reply all ★, or name the ids you'd change. The bug in § 3 gets fixed either way.

## 5. Lanes

Split by the files each owns. Base: `rare-failure-review/review`, which is also the integration branch.

| Lane | Branch | Builds | Owns |
|---|---|---|---|
| engine | `rare-failure-review/engine` | 01 | `test/…/backend/`, `src/…/backend/`, `verify-output-lifecycle/` |
| devices | `rare-failure-review/devices` | 02 (not F2, F11, F12), 08 (not finding 2) | tests of `input/`, `output/`, `idn/`, `dmx/`, `common/`, `profiling/`, `djlink/`, the ones at the top of `test/laser_show/`, `scripts/`; their src; `app.clj` |
| events | `rare-failure-review/events` | 03, 05 F1, F7, F10's rig part, the § 3 bug | `events/` tests of `core`, `menu_*`, `effects/`, `rig_autosave`, `ilda`, `open_recent`, `show_lock`, `list`; `state/rig_store_test`, `recovery_store_test`; src `events/core.clj`, `effects/`, `helpers.clj`, `show_lock.clj`, `handlers/menu.clj`, `handlers/chain/`, `handlers/history.clj`, `state/rig_store.clj`, `recovery_store.clj` |
| domain | `rare-failure-review/domain` | 04 (not F10, F11) | every other `events/` test but the two the render lane owns; `test/…/vibes/refs_test.clj`; src `vibes/refs.clj`, and `events/handlers/` files no other lane owns |
| render | `rare-failure-review/render` | 06, 04 F11 (rows only), 05 F2 to F6, F8, F10's other parts | `services/`, `animation/`, `routing/`, `vibes/` (not `refs`), `timeline/`, `rekordbox/`, `subs/` tests; `state/` tests but the two above; `timing_handlers_test`, `one_at_a_time_test`; their src, `state/persistent.clj`, `serialization.clj`, `handlers/grid.clj`, `handlers/timeline.clj`, `handlers/timing.clj` |
| ui | `rare-failure-review/ui` | 07 | `ui_test/`, `views/` tests and src |

05 F9 is D5: not built.
