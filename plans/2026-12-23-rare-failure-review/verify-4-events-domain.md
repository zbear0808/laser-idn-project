# Verify 4: the cuts in 04-events-domain.md

Code at `5ee1aba6`. *Ran* means a one-line mutation of the guard in a scratch copy (`/tmp/verify4-events`), then the test namespaces that could notice; the failing assertions were read to see whether a **surviving** one goes red. *Read* means source, callers and git only. UI tests were read, never run. Light column: touches light, saved files or a `Safety-reviewed` commit.

## 1. Verdicts

| Finding | Tests | Area's verdict | Mine | Test lines | src lines | Light / saved / SR |
|---|---|---|---|---|---|---|
| F1 | modulator `field-patch-follows-…`, `toggle-follows-…`; chain-params `update-color-param-follows-…`; keyframe `update-keyframe-color-param-follows-…` | fold | **confirmed** (Read) | 141 | 0 | no |
| F2 | vibes `undo-of-a-cell-move-…`, `redo-of-a-cell-move-…`, `manual-switch-stays-…`, `undo-of-a-move-under-a-held-flash-…` | cut test | **confirmed** (Ran) | 55 | ~14 simplified | saved |
| F2 | vibes `undo-of-a-move-onto-the-held-flash-s-cell-…` | cut both | **milder: cut test**, the guard and its unit tests stay (Ran) | 19 | 0 (was ~14) | saved |
| F2 | vibes `undo-of-a-move-onto-the-vibe-s-cell-…`, `a-key-holding-an-effect-cell-…` | shrink | **confirmed** (Ran) | 24 | 0 | saved |
| F3 | input `old-document-capture-…` | cut test | **confirmed** (Ran) | 42 | 0 | no |
| F3 | input `same-target-restart-…` | shrink | **confirmed** (Ran) | 45 | 0 | no |
| F4 | step-grid `retired-paint-…` | cut test | **confirmed**, but its coverage claim is partly false (Ran) | 35 | 0 | no |
| F4 | step-grid `paint-and-another-cues-edit-…` | cut test | **confirmed** (Read) | 25 | 0 | no |
| F4 | step-grid `steps-gone-mid-press-…`, `parked-paste-…` | shrink | **confirmed** (Read; Ran for the paste) | 20 | 0 | no |
| F5 | projector `late-chain-writes-…`, `late-keyframe-and-modulator-writes-…` | fold | **confirmed**, but one of its three rows tests nothing (Ran) | 45 | 0 | saved |
| F6 | triggers, five `…-release-…` tests | fold | **confirmed** (Ran) | 44 | 0 | no |
| F7 | triggers `an-osc-server-moved-…` | cut test | **confirmed**, but nothing else covers the guard (Ran) | 41 | 0 | no |
| F8 | ui `generic-dialog-writes-…` | shrink | **confirmed** (Ran) | 40 | 0 | SR |
| F9 | projector `only-the-scan-in-progress-…` | cut test | **confirmed** (Ran) | 29 | 0 | saved |
| F10 | rekordbox-import `apply-refuses-overlap-test`'s last block | shrink, with its guard | **refuted: both stay** (Ran) | 0 (was 13) | 0 (was ~20) | saved |
| F11 | timing `chase-transition-…`, `end-requires-…` | shrink | **confirmed** (Read) | 18 | ~4 | light |
| F12 | triggers `a-press-after-a-click-stopped-…` | cut test | **confirmed** (Ran) | 23 | 0 | no |
| F12 | triggers `a-press-that-played-nothing-…` | cut test | **milder: shrink**, keep the first half (Ran) | 11 (was 24) | 0 | no |
| F12 | triggers `a-while-held-cell-held-too-long-…` | shrink | **milder**: drop one branch, not two (Ran) | 3 (was 11) | 0 | no |
| F13 | vibes `the-vibe-s-refusal-…`, `add-reaction-is-an-edit-…` | cut test | **confirmed** (Ran) | 30 | 0 | no |
| F14 | projector `two-adds-…`, `…-without-a-host-throws-…` | cut test | **confirmed** (Ran / Read) | 27 | 0 | saved |
| F14 | projector `undo-lets-go-…`, cue-chain `item-effects-…`, shows `turn-off-merges-…` | shrink | **confirmed** (Read) | 35 | 0 | no |
| F14 | grid-trigger `grid-cell-move-…`, first half of `effects-cell-move-…` | fold | **confirmed** (Read) | 25 | 0 | no |

## 2. Refuted

### F10. The second timecode check is reachable. Keep `enforce-ts6` and its test
The finding says `rtc/assign` can't hand out an overlapping timecode because both rules use `tc-overlap?`. They share the comparison, not the set they compare against:
- `assign` leaves **every show a row chose** out of the shows it checks against (`moved` in `rekordbox/timecode.clj`), since the import should give each a new start.
- A chosen show that is then **refused** a start keeps its old `:timeline/chase :mtc` and `:timeline/tc-start` (`apply.clj` `update-show`, `write-timecode`).
- So another row can be given the time the refused show still holds. `invalid-timecode-ids` runs on the result, sees it, and refuses the new one.

**A likely way in.** Show A got 05:00:00:00 from last week's import. This week it is track 26 of a 26-track set. Hour per track is the default scheme and stops at track 23, so A is refused and keeps 05:00. This week's track 5 is given 05:00. That needs only a long set list and a show imported before.

**Ran**, that case through the pipeline:

| | A | Track 5's show | Notice |
|---|---|---|---|
| with `enforce-ts6` | keeps its sync | no timecode | "No timecode for track 5 'T4' (Overlaps 'A' …)" |
| without, 2 runs of 3 | keeps its sync | sync off | "Timecode off for 'T4' …" |
| without, 1 run of 3 | **loses its sync** | takes 05:00 | "Timecode off for 'A' …" |

Without the guard, `wrap-normalize-timelines` still prevents the overlap, but it picks the loser by show id. New ids are random, so a show that worked last week can stop following timecode. The notice says so.

**Ran**, `apply-import` on random libraries and rows, seeded, counting imports where the second rule refuses a start `assign` gave:

| Library | Rows | Imports | Second rule refuses |
|---|---|---|---|
| no show has timecode yet | up to 12 | 5,000 | 0 |
| most shows have timecode | up to 12 | 5,000 | 344 |
| most shows have timecode | up to 35 | 5,000 | 432 |

Every hit was an overlap with a chosen show that had been refused. These are generated libraries, so the counts show it is reachable, not how often users meet it.

**Do:** keep both. The test would be better with the case above in place of its `with-redefs`, for about the same lines. Fixing `assign` itself (count a refused show's old range) would then make the guard redundant.

## 3. Milder

### F2, the held flash and held key: cut the test, keep the guard
- The finding counts "Undo before letting go" as a third condition. It isn't needed: the test's own last block lets go of FLASH **before** the Undo, and that fails too without the guard. An accidental drop is also what makes a user press Undo, so those are one cause. What remains is a hold plus a drop on that very cell.
- Without the guard the replaced cell comes back on and owned by nobody, so it stays on after FLASH is let go, and Save writes it on.
- *Ran:* with the flash left out of `fx-owners`, the surviving `history_test/snapshot-keeps-who-owns-the-effect-cells-test` goes red. `refs_test/a-replaced-cell-goes-back-…` pins the other half, `give-back` (Read). Keep both, and the pipeline test can go.
- The ~14-line simplification of `sources` to "drop the cells that are gone" is right: `effect-cell-sources` returns only `k -> k`, and `grid/move` keeps the id. `refs_test/restore-fx-follows-…` has to keep a held-flash row, because it becomes the only test that Undo leaves a held flash's cells alone.

### F12, `a-press-that-played-nothing-…`: keep the first half
The finding says the walk covers this and needs the guard. *Ran:* with the pulse clause of `engine/holds?` removed, `trigger_walk_test`, `engine_test` and `engine_fuzz_test` all stay green. Only this test goes red. Keep the empty-pool half (:579 to :585) and drop the Perform-pad half (:586 to :596), which needs a third condition.

### F12, `a-while-held-cell-held-too-long-…`: keep the lost-release branch
- "The release was lost, and a click stopped A1 and started it again" (:879 to :886) is one uncommon condition. The click is what a user does about a cue that won't stop. Without the `run` check, the cue they restarted goes off by itself when the first press reaches 60 s.
- *Ran:* with that check removed, the walk stays green and only this branch goes red.
- "A report of an earlier press" (:866 to :868) needs a release and a new press between a report and its handling. It can go.

## 4. Confirmed, with corrections to carry into the plan

- **F5:** the `:modulator/toggle` row would test nothing. *Ran:* with `for-owner` removed from the modulator router, only the "chain left for it in the state" block goes red, and the fold drops that block. Modulator events find their effect by instance, so they already return `{}` once the chain is gone. Keep two rows, `:chain/set-items` and `:keyframe/add`.
- **F7:** *Ran:* with `moved?` forced false, `input_test` and the walk stay green. After the cut nothing covers the guard. It still falls under two uncommon conditions with minor harm, and the 60 s limit mends it. Either accept that, or have the walk's `:osc-move` step check that no OSC activation is left.
- **F4, `retired-paint-…`:** *Ran:* two clauses are pinned only by this test: `open-paint`'s source check, and `close-editor` ignoring another session's close. Both need a reopen with the old window's events still queued, so the cut stands.
- **F8:** `:unsaved-confirm` and the refusal to reopen a closed question lose their only test; `a-forged-safety-question-…` still covers `:confirm` and `:rig-report`. No sender in `src/` opens those dialogs. The dropped "Cancel still closes each" block is ordinary use, but `history_handlers_test:869` and `menu_file_handlers_test:476` and `:571` cover it. The commit is `Safety-reviewed`, so it stays an owner decision.
- **F9:** `scan-result-is-kept-test` goes red when a stale result is accepted. A stale *failure*, and the id being cleared after a scan, lose their only test. Both need a second scan or a repeated result.
- **F11:** `chase-reports` and `pending-reports` always set the keys, and `effect-show-clock-read` always adds the clock. The `contains?` checks sit on the path that can reopen the transport after Stop, so show the ~4 src lines to the owner apart from the test rows.
- **F14, `two-adds-…`:** it is the only unit test of the call. `ui_test/clipboard_test.clj:165` and `:168` still make the two quick adds that found the bug.

**Evidence for the other confirmed ones**
- **F1:** `:modulator/*` events don't pass through `wrap-effect-instance-target`, so their handlers do need the resolver. `modulator_editor_test` and `color_picker_test` queue a reorder and then the edit, and assert that A changed and B didn't. No handler falls back to `:effect-path`.
- **F2's four:** with `effect-cell-sources` emptied, `undone-cell-lets-go-…`, `undo-of-a-move-onto-a-cell-…` and two `history_test` tests go red.
- **F3:** with the learn id ignored, four surviving tests go red (`cancel-leaves-…`, `learn-all-refuses-…`, `learn-cc-binds-…`, `relearning-a-role-…`). With the show ignored, `cancel-leaves-…` does.
- **F6:** with a release playing the current binding, the walk fails on seed 3, a default seed, as do two other surviving tests.
- **F12, `a-press-after-a-click-…`:** the walk fails on its default seeds for both the cue and the effect cell. The effect cell is caught by seed 1103 alone.
- **F13:** the refusal is pinned by `refs_test/refusal-and-held-keys-…`, the reconcile by `add-reaction-to-the-current-vibe-…`.
- **F14, without a host:** the test at `projector_handlers_test:1564` asserts the same throw.

## 5. What survives

| Verdict | Tests | Test lines | src lines | Area's figures |
|---|---|---|---|---|
| cut both | 0 | 0 | 0 | 1 test, 19 lines, ~14 src |
| cut test | 15 | 326 | 0 | 15, 331 |
| fold | 13 | ~255 | 0 | 13, ~255 |
| shrink | 13 | ~196 | ~4 | 13, ~206, ~24 src |
| simplify (F2 `sources`) | – | – | ~14 | ~14 src |
| **total** | **41** | **~777** | **~18** | 42, ~810, ~52 src |

## 6. Two mistakes made while checking

- **The whole unit suite ran twice**, which the brief forbids (from 20:41 to just before 21:00). `clj -M:mac-arm:test -e …` ignored the script and started the runner. Timings that other lanes took then are suspect. The first run had one failure, `slow-event-cannot-move-a-cue-back-test` (96 where it wants more than 100), at load 29; the second was green.
- **A JVM that wasn't mine was killed**, pid 90501, at about 21:15, by a `pkill` pattern that was too broad. Its flags match the JVM now running in `/tmp/rfr-v5/tree`, so it was probably another checker's. That one started a new run at 21:16:22. Any result it took from the killed run should be discarded.
