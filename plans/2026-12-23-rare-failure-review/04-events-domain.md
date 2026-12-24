# 04 events-domain: the pure event handlers

Code at `5ee1aba6`. Everything here is *Read* (source, `git log`/`git show`, grep); no test was run. Paths are under `test/laser_show/events/` unless they start with `src/`. "−n" is the lines saved, estimated where a table replaces tests.

## 1. Summary

The names of all ~770 deftests in 30 files were read, and roughly 330 of the tests opened. The area costs lines, not time: every test named below takes 0.02 s or less, about 0.1 s together.

| Verdict | Tests | Test lines saved | src lines |
|---|---|---|---|
| cut both (whole test) | 1 | 19 | ~14 |
| cut test | 15 | 331 | 0 (~14 more can be simplified, F2) |
| fold | 13 | ~255 | 0 |
| shrink | 13 | ~206 | ~24 (F10, F11) |
| **total** | **42** | **~810** | **~52** |

All other opened tests are keeps. No finding's origin is a failure seen on stage or in CI. F14 was seen, but only from a test's own two programmatic adds. The rest came from planned "reactivity" work and reviews in Nov and Dec 2026, which reproduced each race by queuing two events in one FX turn or by hand-built events.

Two patterns make up most of it:
- **One mechanism tested again at each caller** (F1, F5, F6).
- **Tests that outlived a refactor.** Effect cells got stable ids on 2026-12-14 (`563d8d8e`), and the ownership-through-a-move tests written before that now check almost nothing (F2).

## 2. Findings, most lines first

### F1. An edit queued behind a reorder: four tests of one resolver. Fold, −141
- `modulator_handlers_test.clj:217` field-patch-follows-instance-or-does-nothing-test (68)
- `modulator_handlers_test.clj:430` toggle-follows-instance-or-does-nothing-test (40)
- `chain_params_handlers_test.clj:63` update-color-param-follows-the-instance-test (37)
- `keyframe_handlers_test.clj:679` update-keyframe-color-param-follows-the-instance-test (26)

**Conditions:** a reorder or delete is handled between a control's render and its input (rare: the window is one FX turn). **Harm:** minor, the wrong effect gets one undoable edit. **Origin:** `2e5703af`, `e3471c5c`, `d33e2e13`; reproduced only by queuing both events in one FX turn.
**Covered by:** all four handlers call `chain-helpers/resolve-effect-instance-path`. `item-effect-edits-find-their-effect-test` and `calibration-edits-find-their-effect-test` cover the pipeline step that uses it, and UI tests cover it "behind a reorder" (`modulator_editor_test:91`, `color_picker_test:130`).
**Do:** one table on the resolver in `chain_helpers_test.clj`, about 30 lines: moved, in a group, owner moved, a track in a folder, effect gone, owner gone, no owner named. Keep field-patch's "parameter gone, or not a modulator" rows. The guard stays.
**Confidence:** high. **Refuted by:** one of the four handlers finding its effect by `:effect-path` when an instance is named.

### F2. A vibe's ownership of an effect cell through a move and Undo. Cut test ×4, cut both ×1, shrink ×2, −98
`handlers/vibes_test.clj`:

| Test | Lines | Verdict |
|---|---|---|
| :791 undo-of-a-cell-move-returns-vibe-ownership-test | 16 | cut test |
| :808 redo-of-a-cell-move-moves-vibe-ownership-again-test | 13 | cut test |
| :822 manual-switch-stays-manual-through-undo-test | 11 | cut test |
| :847 undo-of-a-move-under-a-held-flash-returns-its-cells-test | 15 | cut test |
| :913 undo-of-a-move-onto-the-held-flash-s-cell-…-test | 19 | cut both |
| :889 undo-of-a-move-onto-the-vibe-s-cell-…-test | 23 | shrink: drop the "Redo and Undo again" and "the look has gone" branches (−7) |
| :950 a-key-holding-an-effect-cell-lets-go-of-it-where-it-went-test | 30 | shrink: keep the move and its release; drop the Undo, refilled and "the key held B" branches (−17) |

**The four cut tests: the bug can no longer happen.** They date from `f04c7efa` (2026-11-23), when a move changed a cell's key. Since `563d8d8e` a move edits only the layout, and `:fx-on` holds `[:fx id]`, which neither a move nor its Undo touches. `history/effect-cell-sources` now returns only `k -> k` pairs. `undone-cell-lets-go-of-its-ownership-test` (:834) stays for the case that still exists, a cell whose content is gone, and `undo-of-a-move-onto-a-cell-gives-that-cell-its-own-switch-test` (:867) stays for a replaced cell.
**The held flash and held key:** FLASH or a key held (ordinary) + a cell dragged onto that very cell meanwhile (uncommon) + Undo before letting go (uncommon). Harm minor: an effect stays on until a click.
**src for the cut both (~14 lines):** in `src/laser_show/vibes/refs.clj`, the flash and `:holds` parts of `fx-owners` and `give-back`. Two `testing` blocks of `vibes/refs_test.clj` `a-replaced-cell-goes-back-…` and part of `state/history_test.clj` `snapshot-keeps-who-owns-the-effect-cells-test` go with it. The FX-set part of `give-back` stays: an accidental drop on a playing vibe's cell, then Undo, is plausible.
**Simplify too (~14 lines, no behaviour change):** with only `k -> k` sources, `effect-cell-sources`, `restored` and `restored-cell` reduce to "drop the cells that are gone". `refs_test/restore-fx-follows-the-restored-cells-test` passes sources that production can't make, so it changes as well.
**Confidence:** high for the four; medium for the src cut. **Refuted by:** any path that gives an existing effect cell a new id.

### F3. A learn's late capture. Cut test ×1, shrink ×1, −87
- `handlers/input_test.clj:924` old-document-capture-cannot-bind-or-cancel-a-fresh-fader-test (42): **cut test**.
- `handlers/input_test.clj:839` same-target-restart-refuses-retired-results-test (84): **shrink**. Drop the first half (:840 to :876) with `l1`…`l4` and `with-learn-ids` (−45). Keep the half that runs the registered effect: the only handler-level check that a timeout ends its own attempt.

**Conditions:** a learn is cancelled or its show replaced (ordinary) + its input was caught but not yet handled (rare, ms) + for the fader test, a new learn already started (rare). The rows that cross L2 with D1, or drop an id, are unreachable: `input/learn.clj` `outcome` always sends the attempt's own pair, and ids are random UUIDs. **Harm:** minor, a wrong binding with an undo step. **Origin:** `0fe3f454`, planned work.
**Covered by:** `a-capture-after-new-or-open-binds-nothing-test` (:797; New and Open × cell, Learn all, fader), and the late-capture rows of `cancel-leaves-no-learning-target-test` and `learn-all-refuses-a-key-twice-test`.
**Guard:** `current?` stays. **Confidence:** high.

### F4. The Step Grid's paint after its window closed. Cut test ×2, shrink ×2, −80
- `step_grid_handlers_test.clj:520` retired-paint-cannot-end-or-edit-successor-test (35): **cut test**. The window closed mid-press (uncommon) + reopened with a second press + events of the first still to come (rare).
- `step_grid_handlers_test.clj:556` paint-and-another-cues-edit-undo-apart-test (25): **cut test**. The window closed mid-press, or a press never released (uncommon), + 125 s of beats + an edit of another cue.
- `step_grid_handlers_test.clj:398` steps-gone-mid-press-test (20): **shrink** to its show-lock branch and one late-event row (−12).
- `step_grid_handlers_test.clj:419` parked-paste-rechecks-the-window-test (25): **shrink**. Drop the retargeted and removed replies (−8): the window would have to change while one clipboard read runs.

**Harm:** minor, undo steps merged or split. **Origin:** `b2d41fdb`, `b5e9866e`, rewritten in `eb516966`; planned work.
**Covered by:** `close-or-interrupt-paint-preserves-undo-order-test` (:464), `history_handlers_test/only-owned-undoable-changes-renew-the-deadline-test` (beats, the deadline, an older press's edit, end and wake-up), and `state/history_test/transaction-source-scoping-test`.
**Confidence:** high for :520, medium for the rest.

### F5. Late writes to a removed laser's calibration. Fold two into one, −45
- `projector_handlers_test.clj:1396` late-chain-writes-make-no-orphan-calibration-test (23)
- `projector_handlers_test.clj:1420` late-keyframe-and-modulator-writes-make-no-orphan-calibration-test (46)

**Conditions:** a laser removed (ordinary) + an edit of its calibration handled after (rare). **Harm:** minor, an orphan chain in the rig file. **Origin:** `0e9aa2a5`, `d00eac04`, found by reading.
`chain-helpers/for-owner` guards whole routers, so 23 event types test three calls. Keep one event per router (`:chain/set-items`, `:keyframe/add`, `:modulator/toggle`) and the "still there" check, about 24 lines. The "chain left for it in the state" block is about a file an earlier build wrote, which AGENTS.md says not to support.
**Also covered by:** the "its laser removed" rows of `calibration-edits-find-their-effect-test`, and `ui_test/calibration_editor_test:79`. **Confidence:** high.

### F6. A key rebound or cleared while held. Fold five into one, −44
`handlers/triggers_test.clj` :125 keyboard-release-survives-remap-or-removal-test (17), :452 midi-release-after-its-binding-is-cleared-… (10), :463 midi-release-after-rebinding-… (13), :477 osc-release-after-rebinding-… (13), :491 gamepad-release-after-rebinding-… (15).

**Conditions:** a key's binding changed while the key is down (uncommon). **Harm:** a cell or role stays on until a click or the 60 s limit. **Origin:** `23955511`, `a0cd5899`.
The release path is the same for every source (`handle-input` looks up the activation by key). One table, source × {rebound, cleared}, about 24 lines, named after `midi-release-after-rebinding-…`, keeping its "next press plays the new binding". `trigger_walk_test` also learns and clears keys while they are held. **Confidence:** high.

### F7. An OSC server moved to another port while a button is held. Cut test, −41
`handlers/triggers_test.clj:682` (30), with the helpers `osc-start`, `osc-started`, `osc-listening` (11), used nowhere else.
**Conditions:** the port changed and Start pressed mid-show (uncommon) + an OSC button held (uncommon); its last block adds a superseded Start (rare). **Harm:** minor. **Origin:** `380edfbd`, from a review.
**Covered by, in part:** `trigger_walk_test` has an `:osc-move` step (to port 9100) and checks that a retire leaves no hold (I-2). It may not notice a move that sends no retire at all. Keep the guard (`moved?`, three lines). **Confidence:** medium. **Refuted by:** the owner changing OSC ports mid-show.

### F8. Forged dialog writes. Shrink, −40
`ui_handlers_test.clj:249` generic-dialog-writes-leave-handler-owned-keys-test (43), with `a-asked` (7).
**Conditions:** a `:ui/open-dialog` or `:ui/update-dialog-data` that names the confirm, unsaved-changes or rig-report dialog with other keys: unreachable. Every sender in `src/` was grepped (views, `reroute.clj`, `shows.clj`): none opens those three, and only `views/dialogs/confirm.clj` updates one, with `:choice-value`. Inputs can't send either event (`trigger-actions-send-only-performer-events-test`). **Origin:** `18c28d9e`, review probes.
**Do:** keep "the confirm's choice is what its combo picks" and drop the rest. **Keep whole** `a-forged-safety-question-widens-no-zone-test` (:210), which pins the safety question, and keep the guard.
**Confidence:** medium. The guard's commit carries `Safety-reviewed`, so show this one to the owner.

### F9. Two scans at once. Cut test, −29
`projector_handlers_test.clj:593` only-the-scan-in-progress-completes-test.
**Conditions:** a second scan starts before the first answers. The only senders are app start and the Scan button, which is disabled while `:scanning?` (`views/components/rig_strip.clj:112`), so it takes a second click before the next render (rare). A result with no scan id is unreachable. **Harm:** minor, the next scan mends it. **Origin:** `39349c94`, planned work.
**Covered by:** the stale row of `scan-result-is-kept-test` (:1945) and `failed-scan-shows-a-notice-test` (:264). Keep the guard (one `=`). **Confidence:** high.

### F10. Timecode refused twice in the rekordbox import. Shrink, with its guard, −13 and ~20 in src
`rekordbox_import_handlers_test.clj:200-212`, the `with-redefs` block of apply-refuses-overlap-test.
**Conditions:** `rtc/assign` hands out an overlapping timecode: unreachable without the redef, as `check-overlaps` uses the library's own `shows/tc-overlap?`. If it ever did, `wrap-normalize-timelines` runs `shows/invalid-sync-ids` on every changed show and turns sync off with a notice.
**src that goes:** `enforce-ts6`, `problem-text` and `timecode-keys` in `src/laser_show/events/handlers/rekordbox_import.clj:166-186`, and its call at :209-210. Nothing else uses them.
**Confidence:** medium-high. **Refuted by:** a show that `assign` accepts and `invalid-timecode-ids` refuses. Compare the two on random rows before cutting.

### F11. Malformed show-clock reports. Shrink ×2, −18 and ~4 in src
- `timing_handlers_test.clj:276` chase-transition-requires-…-test (85): drop the rows no document named, a bare state, no version, no owner (On and Off), no clock read (On and Off), no episode, neither On nor Off, no start authority, no restart id (−11).
- `timing_handlers_test.clj:164` end-requires-a-current-run-and-position-test (63): drop no run, the chasing intent with no run, no position ids, only one id (two rows), no cell (−7).

**Conditions:** unreachable. `animation/show_time.clj` `chase-reports` and `pending-reports` are the only makers and always set these keys; `events/core.clj` `effect-show-clock-read` always adds the clock.
**src:** the `contains?` checks on `:source-version`, `:expected-owner`, `:chase-id` and `:restart` in `timing.clj` can go.
**Keep every other row:** a report a few ms old is ordinary here, and a wrong one relights after Stop. **Confidence:** high for the rows, medium for src.

### F12. A repeated press after a lost release. Cut test ×2, −47; shrink ×1, −11
- `handlers/triggers_test.clj:573` a-press-that-played-nothing-holds-its-pulse-test (24): the pool is empty (uncommon) + a note-off is lost (uncommon) + in its second half a Perform pad holds HIT too. Harm: one extra pulse. **Cut test.**
- `handlers/triggers_test.clj:549` a-press-after-a-click-stopped-the-cell-plays-test (23): a click stops a held cue (uncommon) + its note-off is lost (uncommon). Harm: one dead press. **Cut test.**
- `handlers/triggers_test.clj:849` a-while-held-cell-held-too-long-switches-off-test (38): **shrink**. Drop "a report of an earlier press" and "the release was lost, and a click stopped A1 and started it again" (−11).

**Origin:** `16820881`, `7c78973d` (a review), `7a831fd0`. **Covered by:** `trigger_walk_test` states the repeat rule itself (I-3), loses releases, clicks held cells, and fails if its default seeds reach neither a dropped nor a replayed press. The guards stay: the walk needs them. **Confidence:** high for the cuts, medium for the shrink.

### F13. More vibe tests. Cut test ×2, −30
- `handlers/vibes_test.clj:933` the-vibe-s-refusal-names-the-cell-its-content-is-in-test (16): a refused audience effect (uncommon) + that cell moved, undone or replaced (uncommon). Harm: a label. The move and Undo rows hold by id since `563d8d8e`; `refs_test/refusal-and-held-keys-follow-an-effect-cell-test` covers a clear.
- `handlers/vibes_test.clj:549` add-reaction-is-an-edit-like-the-others-test (14): a vibe added and played, its add undone, then a reaction added to another vibe. Harm: minor, until the next switch. Every vibe edit goes through `engine/reconcile`, and `engine_fuzz_test` mixes edits with Undo.

**Confidence:** high for the first, medium for the second.

### F14. Small ones
| Test | Why | Verdict |
|---|---|---|
| `projector_handlers_test.clj:1566` two-adds-in-one-millisecond-add-two-projectors-test (22) | A person can't make two adds in 1 ms, and the dialog closes after the first. Seen only from `clipboard-test`'s two programmatic adds (`31ab1a36`). `rig_test/unique-projector-id-test` covers the rule. | cut test, −22; the guard is one call |
| `projector_handlers_test.clj:281` handle-projectors-add-manual-without-a-host-throws-test (5) | Tests an assertion the form never reaches: `manual-form-add` refuses a blank host. | cut test, −5 |
| `projector_handlers_test.clj:1356` undo-lets-go-of-what-named-a-gone-projector-test (39) | Its two abort blocks add or rename a laser inside a drag; only `gesture.clj` and `canvas_interaction.clj` begin one, and neither does that. | shrink, −17 |
| `handlers/grid_trigger_test.clj:150` grid-cell-move-keeps-triggers-test (12) and the first half of :177 effects-cell-move-and-clear-triggers-test (13) | Not rare, but copies: `grid_addressing_test` checks the same through the pipeline. | fold into it, −25 |
| `cue_chain_handlers_test.clj:390` item-effects-find-their-item-test (61) | "for an item deleted since", through the pipeline, repeats its direct block. | shrink, −10 |
| `shows_handlers_test.clj:744` turn-off-merges-with-handler-notice-test (24) | "the handler's own timer and dispatch": no handler edits a show and starts Identify. `notice_test/merge-notice-examples-test` covers the merge. | shrink, −8 |

## 3. Keeps

**Safety questions. Never cut without the owner:** `history_handlers_test:833` undo-allow-gives-only-what-it-asked-test; `projector_handlers_test` :1040 coordinate-intent-…, :1171 drag-sets-…, :1213 a-drag-asks-…, :1255 removing-a-blocked-area-…, :1274 copy-asks-…, :2166 first-on-allow-…; `ui_handlers_test:210` a-forged-safety-question-…. Each stops an old Allow, or an old row's edit, from widening where light goes. `projector_handlers_test:1021` whole-zone-writes-are-retired-test (7) only asserts that a removed event stays removed, and could go with the owner's yes.

**Close calls:**
- `input_test:119` stale-device-completion-is-ignored-test: Disconnect while a slow Connect runs is ordinary. Its "reversed" rows can't happen with one worker, but they are only about 7 lines.
- `input_test:797` a-capture-after-new-or-open-…: the representative for F3.
- `triggers_test:525` a-press-after-the-watchdog-let-go-…: one lost note-off, one cause.
- `triggers_test:616`, `:713`, `:888`, `:918`: a pulled device, New or Open, or a lost focus, with keys held, is ordinary.
- `history_handlers_test:379` only-owned-undoable-changes-…: beats arrive twice a second, so the window is always open. Covers part of F4.
- `history_handlers_test:502` stored-effect-actions-…: mostly ordinary cases.
- `recording_handlers_test:348`, `:380` a-pass-write-…: a loop's wrap writes every few seconds while a drag may be held; harm is a lost edit or take.
- `rekordbox_import_handlers_test:75` stale-read-result-…: Cancel during a read, or picking two playlists quickly, is ordinary.
- `modulator_handlers_test:148` field-patches-use-stored-config-test: Min then Max from one render lost an edit.
- `cue_chain_handlers_test:458`, `chain_params_handlers_test:202`: the representatives for F1.
- `projector_handlers_test:1308` writers-on-a-missing-projector-…: already one table over eleven separate guards.
- `list_handlers_test:620` an-item-effects-list-…: mostly the list's ordinary behaviour.
- `timeline_handlers_test:627` reconcile-chase-sources-test: versions what F11's guards compare.
- `shows_handlers_test:793` and `trigger_walk_test`: seeded walks.

## 4. Where the script misled

- **Scored 3.5 or more, plainly keeps:** `history_handlers_test:833` (4.0), `projector_handlers_test:1213` (4.0) and `:2166` (4.0), all safety questions. Leaving out tests that mention `safety-review`, `set-safety-coordinate` or `drag-safety` would fix it.
- **The top row (7.0, `input_test:839`) is half right:** the half with the promise and `with-redefs` is the half to keep; the data-only half is the one to drop.
- **Scored under 3:** all of F1, F2, F5, F6, F7, F8, F10, F11, F13 and F14, and `step_grid_handlers_test:556` in F4. Most of them scored under 2, so they weren't in the rows at all.
- **Signals that would have found them:**
  1. deftest names containing `follows`, `find-their`, `undo-of`, `redo-of`, `orphan`, `gone`, `rebinding` or `in-one-millisecond`;
  2. `(dissoc event …)` rows that expect `{}`: a malformed event no sender makes;
  3. two or more deftests in one file sharing a name stem of three words;
  4. a test older than the last rewrite of the src it names. That is what found F2.
