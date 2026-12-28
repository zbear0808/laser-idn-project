# Diff review 06: `events/` and `state/`

**Status:** Review (2026-12-28)   **Last verified against:** a81e778e8

**Verdict: fix first.** Three rules lost their only test. The fixes are about 8 test lines, and no `src/` change is needed.

## Method

I made about 70 one-line breaks of `src/` in a scratch copy and ran the `events/`, `state/` and related tests against each, leaving out `trigger-walk-test` and `routing-contract-test`. Most breaks aimed at the *Read* cuts. Breaks that nothing caught were run again on the tests at b011aba79, to tell lost coverage from a gap that was already there. The four lost breaks in 1 to 4 were then run together against the `vibes`, `animation`, `views`, `triggers` and `subs` unit tests (1,159) and three UI namespaces (toolbar, shows tab, modulator editor; 62 tests): all green. The other suites weren't run on them.

The unbroken tree passes: 1,264 tests in `events/` and `state/`, 0 failures. kondo is clean on both areas.

Every fix below was tried in the scratch copy. Fixes 1 to 4 go red on their break, and all five pass on the real `src/`.

## Findings

**1. should-fix, Ran. Turning an effect's keyframes off is no longer tested as an undoable, unsaved edit.** `test/laser_show/state/document_paths_test.clj:78`, `:99`.
- Lost with `history-test/undoable-changed?-policy-test` ("all of an effect's keyframe animation is content"). Report 01 finding 2 didn't list this case among the rows to add.
- Unnoticed change: `history/map-equiv?` ignores `:enabled?` in a map with `:keyframes`. The user turns keyframes off, gets no undo step, and the show isn't marked unsaved.
- Fix: give the fixture's effect `:keyframe-modulator {:enabled? true :keyframes []}`, and add the row `[[:chains :effect-chains (tg/fid 0 0) :items 0 :keyframe-modulator :enabled?] false true true]`.

**2. should-fix, Ran. A tap after a pause may overwrite a BPM set since the last taps.** `test/laser_show/events/timing_handlers_test.clj:44`.
- Lost with the third block of `timing-tap-tempo-test`. The handler holds this rule, not `tap-tempo/tap`, which keeps the old series' BPM on purpose. So `tap-tempo-test` can't see it.
- Unnoticed change: `handlers/timing.clj`, `(and (next (:taps taps')) (:bpm taps'))` becomes `(:bpm taps')`. One tap (HIT taps too) then jumps the show back to the old tempo.
- Fix: a third block. State `{:timing {:bpm 90.0 :tap (taps [1000 1500])}}`, a tap at 4000, BPM still 90.0.

**3. should-fix, Ran. Spaces around typed show info are kept.** `test/laser_show/events/shows_handlers_test.clj:381`.
- Lost with `info-bpm-and-tc-start-edits-test` (`" Discovery "`). `edit-lifecycle-test`, named as its cover, never types a padded value.
- Unnoticed change: `shows/with-info` without `str/trim`.
- Fix: type `" deadmau5Z "` at :381 and expect that draft at :382. The committed value at :385 stays `"deadmau5Z"`.

**4. nit, Ran. The interpolation of an added keyframe.** `test/laser_show/events/keyframe_handlers_test.clj:146`.
- Lost with `handle-add-keyframe-with-interpolation-test`. Unnoticed change: the `:linear` fallback in `handle-add-keyframe` becomes `:step`. It only matters when the nearest keyframe has no `:interpolation`; the app's own default keyframes have one.
- Fix: `(is (= :linear (:interpolation (nth keyframes 1))))` after :146.

**5. nit, Read. The show lock's allowed edits may be no-ops.** `test/laser_show/events/show_lock_test.clj:824`.
- The merged table dropped `"a real edit"` from the point-effect rows, and the exact colours from the two colour rows. What is left compares locked with unlocked, so a row whose event does nothing passes.
- Fix: put back `(is (not= (history/extract-document-state s0) (history/extract-document-state s)) "a real edit")`. All eight rows pass it today (*Ran*).

**6. nit, Ran. `sample-state-playing` in `test/laser_show/events/menu_handlers_test.clj` is unused** since the copy tests went. Delete it. kondo doesn't report public vars.

**7. nit, Ran, no fix needed. `:timeline/set-snap` with `:fx/event true`** is no longer tested. No view sends a boolean: the toolbar sends `:toggle?`, a combo item or `:value`. Report 01's condition (the `false` row) was met.

## Conditions from report 01

| Condition | State |
|---|---|
| 2: rows for `:trigger-map`, `:collapsed?`, `:muted?` | done |
| 3: keep `test-toggle-link-sync-disable` | done |
| 4: `:linear` on the default frames | done, red on its break |
| 7: one routing test; the docstrings in `history.clj` and `show_lock.clj` name it; "every labelled vibe edit is refused" kept | done |
| 9: keep the pad's show | done, `play-keeps-a-pad-show-test` |
| 11: the lock's five extra tests as rows | done; each event unlocked goes red |
| 13: `set-snap` false row; the two model and automation tests moved | done; `:insert-shape` broken goes red in `automation-test` |
| 15: the last row of the step grid paste | done |

## *Read* cuts that hold

- **1 (persistent):** the rig in the zip, Open and New keeping the rig, the rig's groups, `:takes-shown?`, and each session reset row.
- **3 (timing, Link):** the five-tap limit, the clock's glide, Link's switches. Link's BPM and Carabiner's disconnect are held only by `input/link-test` among the tests run.
- **11, 17, 18, 20:** lock rows; New, Open and Exit still wait for a recording (`recording-handlers-test`); which file or example is parked with the question.
- **15, 19, 21:** exit with no app, release bookkeeping, holds dropped by New and Open, history and the selected cell reset on Open.

Three breaks were green both before and after, so nothing was lost: the two colour events taken out of the lock's `instance-addressed`, `:set-clip-track` to a track that isn't there, and `:project` left as it was by `reset-session`.

## Safety stage, oracles, walks, bad values

None lost or loosened in this area. The E-STOP, Stop and test-pattern breaks go red in `dark-contract-test`. No walk or bad-value row was cut. The cut D6 tests (files with missing parts) are as approved.
No text in `src/`, `docs/`, `.agents/`, `dev/` or `scripts/` names a test deleted here.
