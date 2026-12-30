# Test audit: overview

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba
**Depends on:** none   **Related findings:** the 2026-12-26 test review (`git show 8a500e697:plans/2026-12-26-test-pyramid-review/00-overview.md`)

## Start here

The owner asked whether the tests added since the last review were useful, and which others aren't needed. Nine reviewers read the tree (01 to 09); six more tried to refute their cuts (verify-1 to verify-6). Nothing is cut yet: § 5 waits for the owner. **Where a verify file and a report differ, the verify file wins.** Next is: the answers to § 5, then the build in § 6.

Not read again: the older `backend/`, `output/`, `idn/`, `dmx/` and `input/` tests, which the last review read almost whole.

## 1. Were the new tests useful?

Mostly. Of the 221 judged, 181 are useful as they are.

| Report | Judged | Useful | Where the rest are |
|---|---|---|---|
| 01 timeline | 65 | 56 | menus, gestures and one table repeated a layer up |
| 02 keyframes, MIDI import | 82 | 66 | pins of the old keyframe editor, left after its rebuild; one TestFX test per control; a screenshot tour that asserts nothing |
| 03 the rest | 74 | 59 | side panels, tested one by one on three OSes |

Growth has slowed: about 0.66 lines of test per added line of `src/` since the rules landed (`f389dcbe6`), against 1.6 in the month before. That is two days, so an early sign only.

## 2. What can go

| Checked in | Tests | Net lines | CI s a push |
|---|---|---|---|
| verify-1: UI setup, settings, dialogs | 34 | ~700 | ~115 |
| verify-2: UI live controls, side panels | 26 | ~470 | ~132 |
| verify-3: UI editors and tabs | 70 | ~1,340 | ~158 |
| verify-4: handlers, views, tooling | 54 | ~920 | ~12 |
| verify-5: routing, animation, timeline, vibes | 65 | ~990 | ~4 |
| **All**, one test counted twice taken out | **248** | **~4,400** of 125,000 | **~405** of about 2,770 |

Seconds are summed over the OSes and are runner time, mostly estimates from one CI run; the ~405 leaves out 16 s that § 5 D3 counts. Two slow UI tests and `examples_test` can also be made faster with no check lost: about 22 s more for the UI ones (05 F6); `examples_test` is in verify-4's row.

**What the checks changed.** Three cuts refuted: the show lock lines in `lead_test_handlers_test`, `capture-playing-at-the-shows-beat-test`, `drag-example-cue-onto-cell-test`. One proposed `src/` change refuted (08 F1): `contributions` stays as the walks' independent reference, and a row does the job. About 45 cuts need a row first, many of which the reports had missed. The usual reason: a unit test holds what an event does, and only the UI test saw the control send it.

## 3. Tests to fix, and rows to add

All of these add or tighten a check. The order is by harm.

| # | What | From |
|---|---|---|
| 1 | **Solo has no working test:** with solo ignored, 22 namespaces stay green. Three lines in `model_test` | 04 § 3 |
| 2 | **The lit BLACKOUT button:** made to send Play, only a UI test on the cut list noticed. A line in `r07` | verify-2 § 2.1 |
| 3 | **The Master over a show with its own look:** a row in `live-master-caps-a-dimmed-replay-test` | verify-5 § 2.4 |
| 4 | **Left/Right side of a picture:** two rows in `side-is-kept-only-when-every-entry-agrees-test` | verify-5 § 2.1 |
| 5 | A muted note stays muted as a clip | 02 § 3 |
| 6 | One stuck key lets go of itself only | verify-5 § 2.3 |
| 7 | The warm-up test that passes when nothing plays | 03 § 3.1 |
| 8 | `rig_store`: `flush!` after a write that ends at once | 04 § 3 |
| 9 | "Nothing happened" checked before the event thread is done: seven tests, `safety_editor_test:97` among them (a tightening) | 06 § 3, 01 B3 |
| 10 | The group test that never looks for a group; the settle test a timeout passes; the sine that may be flat | 05 § 3, 01 § 3 |
| 11 | Alt-drag's direction, Insert Shape, paste poses at the menu's beat, which keyframe is edited next, whole-number keyframes | 07, 01, 02 § 3 |
| 12 | `region_test`'s walk into the nightly sweep; seed 106 into the recording walk's defaults | 09 § 3 |

The rows that must land before a cut are in the verify files' tables. `test-results/audit/rows/v3-rows_test.clj` in this worktree (gitignored) has verify-3's, run and green.

## 4. A bug in the app

**The rekordbox import offers timecodes it then refuses** (verify-6 C1, *Ran*). A show in the import already follows timecode, its new slot is refused, and it keeps its old one. The dialog and "Copy offset list" still give other tracks times there, and Apply refuses them all. No overlapping shows are stored. If the list is pasted into a timecode program, the old show plays in place of the track. Cause: `assign` leaves that show's old range out of the taken ones, `src/laser_show/rekordbox/timecode.clj:107`.

## 5. Decisions

**D1. The cuts and the fixes.** 248 tests go, after their rows; § 3 is added. Doesn't include D2 to D5.
- A ★ All of it.
- B Only the UI cuts: most of the time saved, about 130 tests.
- C Only § 3, no cuts.

**D2. Cuts near going dark, the audience and the Master.** About 35 of D1's tests, listed by name in § 4 of verify-1 to verify-5. None is a safety-stage test. Each rule is held by another test, or will be by a row that lands first. One is a randomized walk that compares a function with itself (08 F2).
- A ★ Cut them too, each row in an earlier commit than its cut.
- B Keep them: about 50 s of CI and some 500 lines stay (rough).

**D3. Tests tagged to run on macOS at every push.** The tag only matters on pushes to master: a branch's gate already runs everything on macOS. So this saves runner minutes, not waiting.
- A ★ Take it off 44 tests that no OS decides: 163 s.
- B Also off 19 that fire hand-made drops: 54 s more. AGENTS.md names drag and drop as a reason for the tag, so its text changes.
- C Leave the tags.

**D4. The UI gallery test, 34 s.** It takes every screenshot, and it is the only CI run that checks every dialog against cljfx's specs.
- A ★ Move it to the nightly run: still checked, a day later.
- B Keep it on every push.
- C Drop it.

**D5. `:set-clip-modulation`.** Nothing in the app sends it; it has code and a test.
- A ★ Delete both (about 45 lines).
- B Keep them, because a control for it is planned.

**D6. The import bug (§ 4).**
- A ★ Fix it on a branch of its own, with the failing test first.
- B Leave it, noted in a plan.

**D7. Rules.** Small edits to AGENTS.md § Testing and the `test-pyramid` skill:
1. A new case of a gesture, new content in an existing screen, or another user of a shared component isn't a "new workflow" and gets no TestFX test of its own.
2. `^:os-specific` goes on a test, never on a namespace.
3. A test that something is left out, ignored or unchanged needs a fixture where the failure would show. Break the line once and see it red.
4. A commit of pins names the ones its last phase deletes.
5. Walks take their seeds from `walk/seeds`; a failing seed joins the defaults instead of becoming a test.
6. (skill) Before a UI test is cut for a handler's test, something lower must see the control send that event.
- A ★ All six.
- B None.

Kept without asking: five safety-zone tests that look repeated (04 § 4), `scanner_tuning_test` (an unmerged branch uses that code), `composition-invariants-test`, `effects_bits_test`.

Reply "all ★", or name the ids you'd change.

## 6. Building it

- **After `deslop-repo` lands:** its lanes edit the same test files. They must not delete `contributions`, `cue-plan` or `split-sides?` in `routing/compose.clj`: three walks use them.
- Rows and fixes first, each seen red on its break; then the cuts. Each lane looks up at HEAD every test named as cover.
- Lanes by files: UI tests; events, state, views and tooling; the pure dirs. The rules and tags go with the integrator.
