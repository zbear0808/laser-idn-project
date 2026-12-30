# Test audit 04: older tests of `events/`, `state/`, `rekordbox/`, `triggers/`, `djlink/`

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

*Ran* = in `/tmp/test-audit/04` (`git archive HEAD`) I broke `src/` as named and saw both tests red, the one that stays and the one that goes. Three runs: 550, 507 and 482 tests. *Read* = by reading only. Line counts are the form's own lines, from a script over the top-level forms. CI seconds are the slowest OS's in run 52704047626.

## 1. Summary

- **Read in full:** `projector_handlers` (2,100 lines), `rekordbox_import_handlers`, `ilda_handlers`, `rig_autosave`, `rig_store`, `recovery_store`, `addons_handlers`, `rig_handlers`, `zone_groups_handlers`, `output_sync`, `examples`, `history_walk`, all of `rekordbox/`, `triggers/` and `djlink/`, and `rekordbox_import_subs`. For the second look: `timeline_handlers`, `shows_handlers`, `keyframe_handlers`, `step_grid_handlers`, most of `handlers/vibes`, `handlers/triggers` and `chain_params_handlers`, `show_lock` but for its safety part; against `timeline/model`, `timeline/shows`, `routing/rig`, `routing/refs`, `routing/step_grid`, `output/driver`.
- **By name only:** `safety_guard` (as told), `show_lock` :460 to :640 (safety), and the files the last review read in full and that changed little since: `core`, `menu_*`, `history_handlers`, `input`, `recording_handlers`, `persistent`, `rig_file`, `dark_contract`, the root-level files that aren't about these areas.
- **Could go:** 32 tests, about **490 lines net** (under 4 % of the lines read in full), and 0.3 s. Every finding but the first has at least one break behind it.
- **CI time:** one finding is worth more than all of those: `examples_test` reads every example show again in each of seven tests, about **11 s of the unit suite** (finding 1).
- **Two tests can't fail,** and because of them **solo in the timeline has no test at all** (§ 3).
- The area is in good shape. What is left is mostly the cause the last review named: a rule tested again at the handler.

## 2. Findings

| # | Where | Tests gone | Net lines | CI s | Kind | How | Conf. |
|---|---|---|---|---|---|---|---|
| 1 | `examples_test` | 0 | +3 | -11 | slow fixture, read seven times | *Read* | High |
| 2 | `projector_handlers_test` | 10 | -162 | 0.05 | layers, near-copies | *Ran* | High |
| 3 | stored references, per caller | 1 | -71 | 0.02 | once per caller | *Ran* | High |
| 4 | `zone_groups_handlers_test` | 4 | -53 | 0 | near-copies | *Ran* | High |
| 5 | rekordbox import | 4 | -44 | 0.16 | layers, private var | part *Ran* | Med |
| 6 | the rig's group copy after Undo | 2 | -38 | 0.01 | covered by a walk | *Ran* | High |
| 7 | `timeline_handlers_test` | 4 | -36 | 0 | layers | *Ran* | High |
| 8 | `shows_handlers_test` | 2 | -35 | 0 | near-copies | *Ran* | High |
| 9 | small ones | 5 | -49 | 0 | mixed | part *Ran* | Med |

**1. `state/examples_test.clj`: seven tests each read all the example shows (16.9 s of CI, `Shrink`).** `every-example-reads` :24, `-ships-the-ilda-files` :29, `-fits-the-grid` :43, `examples-round-trip` :48, `shipped-cues-draw-on-all` :60, `default-show-cues-come-from-the-examples` :71 and `browser-lists-each-examples-cues` :78 call `examples/read-example` on every id. The ones that do almost nothing else (`fits-the-grid`, `reads`) take 1.8 s, so 1.8 s is the reading, and six of the seven reads are repeats: about 11 s. Fix: one private `(delay (into {} (map (juxt :id (comp examples/read-example :id))) examples/examples))`. Nothing asserted changes: `read-example-refuses-what-isnt-listed-test` still calls the fn itself, and `every-example-ships-…`' last assertion (the ILDA files are in the store) holds as long as this namespace clears no store, which it doesn't. `list-folder` in the browser test reads again itself: that one stays.

**2. `events/projector_handlers_test.clj` (162).** Each repeats a pure fn's table, or a newer handler test.

| Goes | Lines | Stays | Break |
|---|---|---|---|
| `ipv6-scan-gives-ids-that-read-back-test` :1281 and its helper `reopened` :1264, which saves a zip and a rig file; four requires | 33 | `rig-test/projector-ids-read-back-for-any-host-test`, `match-discovered-ipv6-test` | *Ran*: `:` kept in an id |
| `handle-projectors-toggle-zone-group-test` :61 | 18 | `box-and-row-are-one-switch-test`, with a row: a custom group taken out from between two others | *Read* |
| `update-driver-config-is-undoable-test` :1466 | 16 | `output-sync-test/driver-config-edit-resyncs-test`; its undo label is a literal in a table | *Ran*: `:driver-config` left out of the fingerprint |
| `handle-projectors-add-manual-with-valid-host-test` :220 | 15 | `submit-manual-form-adds-…`, `undo-of-add-leaves-no-phantom-…`, `add-manual-idn-unchanged-test` | *Ran*: Add doesn't select |
| `scan-rate-is-clamped-test` :320 | 12 | `scan-rate-clamps-to-driver-capabilities-test`; the table is `driver-test/clamp-scan-rate-test` | *Ran*: the clamp is one off |
| `manual-driver-projector-stable-id-test` :1498, with a `Thread/sleep` nothing needs | 11 | `add-manual-lsps-projector-test`, `match-discovered-driver-devices-test`, `subs.projectors-test` :237 (the label). **Move** its "two that share one are settled apart" to `rig-test` | *Ran*: the label |
| `scan-shows-a-notice-for-moves-test` :447 | 9 | `match-discovered-test` (the same three sentences), `moved-driver-device-is-matched-test` (it is shown) | *Ran*: the sentence |
| `add-manual-closes-and-clears-its-dialog-test` :236 | 9 | `submit-manual-form-…` | *Ran*: the dialog stays open |
| `writers-on-a-missing-projector-…` :1175 covers the `:nope` lines of `set-tag`, `set-exclude-from-all`, `set-fit`, `set-enabled` and `identify-needs-…` | 9 | that table | *Read* |
| `handle-projectors-add-effect-test` :195: reads back the params it passed in | 10 of 24 | the rest of it | *Read* |
| `new-projectors-have-a-stable-id-test` :466 | 7 | `add-manual-idn-unchanged-test`, `scan-gives-a-new-unit-a-free-id-test` | *Ran*: no stable id |
| `scan-creates-driver-projectors-test` "unique: a taken id" | 7 | `match-discovered-driver-devices-test`, the same case | *Read* |
| `remove-projector-stops-its-engine-test` :658 | 6 | a row in `fingerprint-change-requests-a-sync-test` | *Read* |

**3. A reference inside a Reroute's table and keyframes is rewritten: tested in `refs_test` and again by each of three callers (71).** `refs-test/stored-reroute-refs-are-read-and-rewritten-test` and `reroute-table-rename-and-clear-test` hold the rule.
- `projector-handlers-test/effect-only-pin-gets-a-retarget-choice-test` :625 (32): drop. `a-show-pinned-to-the-laser-counts-test` has "no cue, still asks where"; `delete-counts-shows-test` has the sentences.
- `rig-handlers-test/repin-reroutes-is-one-show-edit-test` :309 (36 to 12): keep "its row goes, no rig write, the cell stays off". `report-buttons-test` has re-pin's label and its unsaved flag; undo and redo are the walk's.
- `zone-groups-handlers-test/effect-only-group-use-…` :310 (30 to 15): keep the question and the two notices.

*Ran*: keyframes left out of the rewrite, `refs-test` red in four places and all three callers red.

**4. `events/zone_groups_handlers_test.clj` (53).** `create-new-saves-what-the-editor-holds-test` and `save-edit-saves-what-…` (2026-12-14) assert all that January's `handle-zone-groups-create-new-test` :70 (24) and `-save-edit-test` :151 (21) do, but for the default colour, the closed dialog and "a second Save changes nothing": three rows. *Ran*: the colour not stored, all four red. `handle-zone-groups-add-test` :60 (9) goes too: the `added` helper runs that event for every create test, and an `:editing?` left true would fail them. `handle-unknown-event-test` :206 (6) restates `case`'s default. Line 400 of the file is a stray `\n`, which Clojure reads as a character.

**5. The rekordbox import (44).**
- `new-shows-are-normalized-test` :269 (5): `apply-test/new-show-from-track-test`. *Ran*: a show that carries its `:id`.
- `read-test/reads-each-source-kind-test` :42 (14, 0.16 s): `usb-formats-test`, `readers-agree-on-fixture-test`, `with-analysis-…` and the merge test read all three kinds. *Read*.
- `djlink-sync-requires-track-and-bpm-test` :214, second half (9): `apply-test/follow-the-cdjs-test`; the first half keeps the notice. *Read*.
- `every-timecode-problem-has-words-test` :275 (4): calls a private fn. `default-is-closed-test` :56 (2): a constant. *Read*.
- `pdb-test/offline-signature-…` "the same values on a second read" (5): the next assertion compares them with the fixture's. *Read*.
- `apply-refuses-overlap-test`, second half (14 to 9): see § 3.
- **Keep** `copy-offset-list-test`, though `timecode-test/offset-list-format-test` goes red with it (*Ran*): it is the one check that the copy and the import agree.

**6. The rig's own group comes back with its last member (38).** `history-walk-test` starts with this very rig (Balcony, a laser and a virtual projector in it) and compares the group copy after every Undo and Redo.
- `rig-autosave-test/last-virtual-member-is-restored-by-undo-test` :206 (15): drop.
- `rig-store-test/restored-member-definition-survives-…` :253 (20, and three requires): the same through a file. The file half is `round-trip-test`'s, New's is `new-and-open-start-from-the-restored-rig-test`'s.

*Ran*: Undo restores no definition. The walk is red at each of its three default seeds, `last-rig-only-member-…` in six places. **Keep** `last-rig-only-member-…` and `same-id-show-edit-…`: they hold what each write asks for, which the walk doesn't look at.

**7. `events/timeline_handlers_test.clj` (36).**
- `timeline-settings-ops-test` :558 (7): `model-test/timing-ops-refuse-non-finite-numbers-test` for the length, tempo and TC start, `set-tc-fps-from-the-combo-test` for 25 and 48. *Ran*: length and TC start one off.
- `set-track-muted-test` :369 (6): `history-handlers-test/undo-does-not-unmute-test`. *Ran*: mute stores false. That it unmutes too needs one line there.
- `quantize-is-one-undo-step-test` :806 (8): `quantize-selection-test`. *Ran*: no label.
- `chasing-timeline-ignores-transport-test`, its `:set-chase` half (5): `model-test/set-chase-accepts-djlink-test`. *Read*.
- `ui-state-is-per-show-test`, its second half (7): `event-show-fallback-test`, the next test. *Read*.
- `deleting-soloed-track-…` :1790 (7 to 4, moved): § 3.

Nothing else in this file repeats `model_test`: the rest checks what a handler adds (snap, selection, label, one step). The timeline and keyframe work since `1bee69153` made no older handler test redundant that `f389dcbe6` hadn't already cut.

**8. `events/shows_handlers_test.clj` (35).**
- `turn-off-names-every-show-it-turns-off-test` :729 (11): `a-follower-whose-start-cant-be-read-…` and `djlink-turned-off-after-edit-test` say two shows' names and reasons. `unlocking-tempo-turns-timecode-off-test` :722 (6): the same edit is in `djlink-turned-off-…`. *Ran*: both sentences changed, all four red.
- `timecode-sync-examples-test` "C with its tempo unlocked" and "an empty show" (12 to 2): the reasons and their order are `shows-test/timecode-problem-examples-test`'s. Keep one line for "needs a BPM to follow timecode". *Ran*: `:no-bpm` reads `:empty`.
- `play-refused-while-following-timecode-test` :834 and "the transport leaves it alone" in `djlink-show-not-playable-by-hand-test` :1014: one loop over five events, written twice; make it `[:mtc :djlink]` × events (-8). *Read*.

**9. Small ones (49).**
- `ilda-handlers-test/imported-clip-lands-in-the-cue-test` :120 (10): `import-is-one-undo-step-test` lands it in the same cell, `imported-clip-lands-on-a-track-test` holds its file. *Ran*: the clip's params dropped.
- `chain-params-handlers-test/keyframe-set-normalize-false-test` :106 (9): `driver-edge-and-normalize-are-stored-test`. *Ran*: true stored. It also sends `:normalize?`, a key no view sends (`keyframe_modulator_panel.clj:424` sends `:fx/event`): `keyframe.clj:397` can drop it.
- `triggers-test/momentary-effect-press-and-release` :161 (7): the OSC rows of `a-release-after-rebinding-or-clearing-…`. *Ran*: the release sends true.
- `tap-tempo-test/calculates-bpm` :11 and `timeout-starts-new-series` :14 (8): `steady-taps-test`, `pause-keeps-the-last-tempo-test`. *Ran*: a pause starts no new series. The second is also the only caller of `tap/tap` with options, so that arity can go.
- `show-lock-test/locked-reroute-edits-are-refused-test` :712 (32 to 23): its `:chain/update-param` rows on an effect cell and "a point effect's edit goes through" are in `lock-classifies-reordered-effect-targets-test`. Keep the cue's own Reroutes and the add, remove and new-cell events. *Read*.
- Constants (6): `(= 500 write-delay-ms)`, `(= 5000 quiet-ms)`, `(= 30000 max-wait-ms)`, and the initial `[:backend :output]` map written out twice in `loaded-writes-descriptors-test`. *Read*, Low.

## 3. Broken or missing tests

1. **Broken: `timeline-handlers-test/deleting-soloed-track-does-not-mute-show-test` :1790.** Its show has one track. With that gone there is nothing left to mute, so the set is empty whatever the fn does. *Ran*: with the guard for a stale solo removed (`tracks.clj:124`), it stays green.
2. **Broken: `solo-and-group-ungroup-test` :1767, its solo half.** "solo leaves only pa-t1 audible" is `every?` over the clips of a show whose only track is pa-t1.
   Together: *Ran*, with `effective-muted-track-ids` made to ignore solo altogether, the timeline handler, `timeline/`, frame service, show clock and show time tests are all green (481 tests), and no test under `ui_test/` or `views/` checks more than that the S key sends the event. Solo could stop working with nothing red.
   **Fix for both:** three lines in `model-test/muted-track-ids-includes-folder-descendants-test`: `(effective-muted-track-ids [t1, folder [t2]] #{:t1})` is `#{:t2}`, soloing the folder mutes t1, and a stale id mutes nothing. In the handler, keep only "toggle-solo sets and clears it". Dates from `7f5ed7629` and `17b6e4e9b` (2026-12-25), after `1bee69153`.
3. **Weak: `rig-store-test/zero-delay-submit-always-writes-its-document-test` :237.** The commit that brought it (`fab89cb33`) also numbered each submit (`(= n (:n %))`, `rig_store.clj`), so that a write that ends before `submit!` returns leaves nothing pending. *Ran*: without that check the test, and every other in the file, stays green, and the next `flush!` (Exit) throws a NullPointerException. One line there catches it: `(is (true? (rig-store/flush! 2000)))` after the write (*Ran*: red).
4. **Unreal: `apply-refuses-overlap-test`, second half.** It redefines `rtc/assign` to get "a timecode the pure core let through", as if the guard `enforce-ts6` were only a second lock. There is a real case (*Ran*, a probe): Long Set follows timecode at 02:00:00 and is track 1 of the import; its own slot is refused (it overlaps track 2), so it keeps 02:00:00, and track 2 is given 02:00:00 too. Use that input and drop the `with-redefs`. In the app both tracks are then refused, each because of the other; that may be worth a look on its own.

## 4. Keeps that look like bloat

- `projector_handlers_test` :750 to :1173 and :1889 to :2066, `rig_handlers_test` :134 to :266: zones and their questions. Within them `shrinking-a-live-zone-…`, `growing-a-live-zone-…`, `allowed-growth-…` and `parked-event-…` (39 lines) look covered by the newer `a-drag-asks-a-question-of-its-own-test`, and `whole-zone-writes-are-retired-test` (7) checks that a removed event is gone. They are about the safety stage: the owner's call, not counted.
- `hosts-are-stored-as-typed-test`: 11 hosts through two events; each is a kind of address that was once refused.
- `scan-moves-…`, `scan-gives-a-new-unit-…`, `rescan-keeps-…`, `moved-driver-device-…`: `match-discovered` only says what to do; these apply it.
- `check-never-turns-a-laser-on-or-off-test`: 16 cases of one rule about light.
- `new-and-open-start-from-the-restored-rig-test` (48): the only test of New and Open with a group only the rig knows.
- `step_grid_handlers_test`'s menu tests: one row per event, each that event's only wiring check.
- `set-aside-…`, `offer-follows-the-contract-test`, `a-busy-stretch-…`: a user's work, and the real wait is 0.3 s.
- `rig_store_test`'s real waits (1.0 s): 100 to 200 ms each.
- `rekordbox/` pure tests: tables of outside formats. `readers-agree-on-fixture-test` checks two readers against each other.
- `damaged-onelibrary-test` (2.1 s): a walk.
- `file save, load and example` twins: judged last time.

## 5. Why it was written

| Kind | Net lines | Commits | What asked for it |
|---|---|---|---|
| A pure rule again at the handler | about 210 | `5a9a41c2f` (output drivers), `e83d754a5` (stable ids), `702fae668`, `85b446761` (timeline), `0bb6e5974` (rekordbox) | each plan phase named its tests for the pure fn and for the events |
| Once per caller | about 80 | `0c962edc2` (pins and groups, both in one commit), carried over by `535fd1f3e` | a review finding fixed at two call sites, with the whole table at each |
| A newer test beside the old one | about 110 | `e0e0b9381` beside `5a76bedd2`; the submit-form test beside `846606ee4` and `e3d6d1b65` | the new behaviour got a new `deftest`; nobody went back to the old |
| A bug's regression through the longest path | about 70 | `5ccb2f340` (IPv6 ids through a zip), `1367ecc10` (a group through a file) | "the failing test first" was the symptom's |
| Restates, private, constants | about 20 | `0bb6e5974`, `fab89cb33` | none |

- **None of the cuts is newer than `f389dcbe6`.** The rules in AGENTS.md § Testing ("What earns a test", "One rule, one layer") would have stopped nearly all of them, and in this area they have been followed since they landed. No new wording is needed for the cuts.
- The two broken tests are from 2026-12-25, three days before the rules. The reviewer's line "name the source change that would make it fail" would have caught both, had someone tried it. What fits the pattern is the fixture: **"A test that something is left out needs a second thing in its fixture that would be let in."**
- `examples_test` grew one test at a time, each reading the examples for itself. That isn't worth a rule: every run prints its five slowest tests.
