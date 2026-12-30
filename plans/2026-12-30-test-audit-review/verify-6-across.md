# Verify 6: across the nine reports

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba (`src/` and `test/`; HEAD is d1d9c8f44)

*Ran*: in a scratch copy of HEAD, slot 2. One clean run of 22 unit namespaces with 9 probes added (654 tests, green), two runs with breaks (9 and 4 of them), one clean run of the last probe, and 2 UI tests one at a time. *Read*: by reading. Paths are under `test/laser_show/` unless they start with `src/`.

## 1. A: cuts that lean on cuts

I resolved every drop, fold and shrink in the nine reports to a `deftest` at HEAD (about 350 rows), then searched all nine reports for each one's name and `file:line`.

**Tests named that don't exist:** none. Every name resolves; the ones that looked missing are namespaces (`refs-test`, `midi-settings-test`, `published-effects-test`) or shortened with "…". One name is in two namespaces: `every-timecode-problem-has-words-test`. 04 finding 5 means the one in `rekordbox_import_handlers_test:275`, not `inspector_test:110`.

**Real clashes: 8**

| # | Leans | On a test that goes | What to do |
|---|---|---|---|
| 1 | 06 F7 `main_window_test:193` | `zones-desc-test/footer-says-target-test`, dropped by 07 F14 | Drop the UI one. From the desc test keep one line, that the cue's Target chip has a tooltip, and put it in `chip-says-where-an-inherited-target-comes-from-test`. The rest of both is copied text |
| 2 | 09 F7 `role-names-test`, `each-template-says-what-it-is-test` | `vibes_desc_test:19` `tap-menu-sections-name-their-role-test`, cut by 07 F17 | **Keep the `vibes_desc` test whole** (6 lines) and do 09's cut. If all three go, nothing catches HIT and ACCENT swapped: `ui_test/vibes_test:275` takes its expected text from the code |
| 3 | 06 F10 `modulator_editor_test:354` (Interp shows the undone choice) | `:534`, whose Undo step 02 F4 takes out | Drop `:354`, and **keep `:534`'s Undo step** (2 lines). No other test reads `#keyframe-interp` |
| 4 | 02 F8 `interpolation-fns-sine-test` | the "all modes" block of `apply-interpolation-test`, cut by 08 F7 | **Keep the block** (4 lines): it is the only exact check of `:sine`'s two ends. `interpolation-fns-ends-test` has three other modes |
| 5 | 06 F1 `streaming_status_test:195` | `projector-handlers-test/scan-rate-is-clamped-test`, dropped by 04 finding 2 | Both can go. Name `scan-rate-clamps-to-driver-capabilities-test` in 06: it has IDN's 500 → 1000 and the non-number |
| 6 | 06 F7 `rig_report_test:188` | `repin-reroutes-is-one-show-edit-test`, cut from 36 lines to 12 by 04 finding 3 | Both can go if the shrunk test keeps its fixture (a table and a keyframe) and "the row goes": `missing-pins` reads both through `chain-ref-usage`. Safer to keep the `fields` line too |
| 7 | 06 F1 `settings_test:303` | `osc-settings-test/port-field-commits-a-port-test`, where 07 F17 keeps one bad port | Keep **"70000"**, not "abc". 06's break accepts any whole number, and "abc" doesn't catch it |
| 8 | 05 F1 drops two Escape tests because the two that stay "are also `^:os-specific`" | 05 F15 takes the tag off those two (`keyboard_trigger_test:138`, `:218`) | Keep the tag on both, 3.3 s (§ 2) |

**Looked like clashes, and aren't:** 01 F3 and 06 F5 (01 keeps one of the two Simplify tests, and `master-lane-simplifies-…` stays). 06 F3 and 07 F17 on `output-status-text-test` (07 keeps the scan-rate rows). 06 F5 and 07 F9 on `record-menu-learns-…` (07 keeps both targets: say so in the commit). 06 F6 and 07 F4 (the gamepad file becomes a row of a table: land the table first). 06 F5 and 07 F17 on `on-key-table-test` (only the second "U folds" row goes). 05 F5 and 03 F1b agree.

**In two reports, count once:** `a-copied-effect-keeps-its-keyframes-test` (02 F3 drop, 03 F3 fold). Drop it: 02 ran two breaks.

## 2. B: the `^:os-specific` tag

**Why it exists.** `2afe0dd7f` (2026-12-02): macOS took 25 min a shard against 7 elsewhere, so on a push macOS runs only the tagged tests. `e977c9924` tagged the whole automation namespace for "clicks and drags on the lane canvas".

**The tag decides one thing: whether macOS runs the test on a push to master.** The workflow drops the filter for `schedule` and `workflow_dispatch`. A branch's gate run is a dispatch, so **macOS has already run the whole suite before a land** (*Ran*: shard 2 of run 52708006014 ran 177 tests, a quarter of 704).

**The gain is runner minutes, not a faster push.** In run 52704047626 the macOS shards took 3.2 to 4.7 min and Linux's slowest 6.2.

**Has macOS caught a real fault?** Of the 103 red runs since 2026-11-08, macOS was red in 34, and in 22 it was the only OS. I read the failing tests of all 34.

| Red on macOS only | Runs | Fault |
|---|---|---|
| **`a-clip-opens-to-its-effects-test`** | 2, branch | **The app's.** The card scrolled into view before its panel was laid out, so it stayed out of view. Fixed in `src/` by `22801b278` |
| the process-priority tests | 1, branch | The app's; not UI tests, no tag |
| `notice-keeps-its-width-at-1280x800-test` | 4, branch | The test's (a width of 0.0 read before layout); fixed on a branch, `7b2b4e1b4` |
| `resizable-panels-test/shortcuts-test` | 3, two on master, and 1 where other tests were red elsewhere | The test's (a key sent to a node that had gone); `129ff56da` |
| `automate-item-waits-for-its-clips-row-test` | 1, master | A test helper's; `18c6d95fe` |
| 7 others without the tag, or since removed | 8 | Those I looked up were a slow runner and a test that raced it |
| no failed test in the log | 3 | not known |

So no push run of a tagged test has found a fault of the app that macOS alone shows. One tagged test did on a branch, where the tag made no difference.

**The merged list: 44 tests lose it, 163 s of macOS time.** They use plain keys, mouse moves on a canvas, events or order.

| From | Tests | macOS s |
|---|---|---|
| 06 F4, less two | `timeline_automation_test` :93 :243 :263 :289 :305 :387 :487 :506 :535 :577; `timeline_editor_test` :269 :284 :294 :313 :395; `rig_report_test` :137 :154; `takes_test` :123 :146 :200; `rig_strip_test` :67 :193 :211; `zone_groups_tab_test` :45 :83; `step_grid_test` :174 :308 | 97.5 (27) |
| 01 F7, less one | `timeline_automation_test` :150 pose-lane, :213 a-visual-editor-sets-both-curves | 23.9 (2) |
| in nobody's list | `timeline_automation_test` :604 edit-converted-grid-cue-envelope | 3.8 (1) |
| 03 F1a | `resizable_panels_test` :61, :107 | 15.6 (2) |
| 05 F15, keys | `keyboard_trigger_test` :83 :112 :120 :127 :170 :193 :243 :256 :272 :282 :327 :365 | 22.5 (12) |

**Must keep it, though a report takes it off**

| Test | s | Why |
|---|---|---|
| `timeline_automation_test:118` a-clip-opens-to-its-effects (01 F7) | 8.2 | It found the one app fault. "Nothing they check is the OS's" is wrong for it: the fault was one of layout order |
| `keyboard_trigger_test:138`, `:218` (05 F15) | 3.3 | Escape goes dark, or only ends a learn. With 05 F1 done, they are the last Escape tests of this kind on a macOS push |
| `rig_report_test:171`, `:226` (06 F4) | 7.6 | They open a real menu and a real right-click menu. 06 says its 29 use none |
| `file_browser_test:56` (05 F15) | 2.5 | A real file, and the one drop left as macOS's sample |

Also keep `timeline_automation_test` :184 :350 :464 :552 :587, `keyboard_trigger_test` :298 :315, and `resizable_panels_test` :87 :98 :156.

**Needs the owner's yes, because AGENTS.md names drag and drop: 19 tests, 54 s.** Every one fires hand-made JavaFX events. The one native cell drag (`grid_test:732`) skips itself headless.
- 05 F15's, 27.5 s: `grid_test` :438 :608 :659; `cue_chain_list_test` :376 :398 :431 :476; `file_browser_test:168`; `item_effects_test` :60 :96.
- The same kind, in no report, 26.3 s: `rig_strip_test:128`; `file_browser_test` :103 :194; `timeline_editor_test` :635 :703 :786 :850 :874 :896.

**Sum of 752 s:** tagged tests the reports drop, 99.5 s (41 tests, before the other verifiers' refusals); this list, 163; the owner's group, 54. About 435 s stay.

## 3. C: possible bugs in `src/`

**C1. A rekordbox import shows and copies timecodes it then refuses. A real bug, milder than reported. *Ran*.**
- Set-up: "Long Set" (65 min, follows timecode from 02:00:00) is matched to track 1 of a three-track list; tracks 2 and 3 are new; hour per track.
- The dialog shows track 1 refused ("Overlaps track 2"), track 2 at `02:00:00:06`, track 3 at `03:00:01:01`. **Copy offset list copies those two lines.**
- Apply then refuses **all three**. Long Set keeps 02:00:00 and tracks 2 and 3 get no timecode. The notice says why for each.
- **No two shows are stored overlapping:** `enforce-ts6` holds, and `invariant-violations` is `[]`. "Two tracks get the same start" is true only inside `rtc/assign`.
- **Harm:** the user pastes the list into the timecode program. When it sends 02:00:00:06, Long Set plays, not track 2.
- **Cause:** `src/laser_show/rekordbox/timecode.clj:107`. `assign` leaves every chosen show out of `external-ranges`, also one whose new slot is refused and which so keeps its old start.
- **Fix:** count such a show's old range as taken. **Test:** this input in `apply-refuses-overlap-test`, in place of the `with-redefs`, with a check that the dialog's starts are the ones Apply writes. Should-fix.

**C2. A muted note keeps its mute today: no bug. *Ran*.** A note can be muted (0 on a selected note), and the clip made from it has `:muted? true`. `note-place-keys` (`src/laser_show/timeline/model.clj:1114`) carries it. Only the test is missing (§ 4).

**C3. The NullPointerException can't happen today. *Ran* and *Read*.** After a write that ends before `submit!` returns, `!pending` is nil and `flush!` gives true. 3,000 submits with no delay, with 1,000 flushes among them: no throw. `submit!` sets `:task` only while its own number is pending (`src/laser_show/state/rig_store.clj:229`). With that check taken out, Exit's flush throws.

**C4. Nothing sends `:set-clip-modulation`: confirmed. *Read*.** No view, handler or menu names it; `marker/edited` builds other ops. A user sees nothing: a wave on a clip's effect goes another way. `:modulation` on an effect can only come from a file edited by hand. Dead code: `model.clj:962-973` and its five mentions, `automation.clj:160`, the branch in `effects.clj:151-184`, and `clip-modulation-op-test`. The owner's call; my advice is to delete it.

## 4. D: broken and missing tests

### Can't fail, or weaker than they say

**All the claims I checked hold.** Ranked by harm:

| # | Test | Verdict |
|---|---|---|
| 1 | `deleting-soloed-track-…`, `solo-and-group-ungroup-test` (04) | **Confirmed**, *Ran*: with solo ignored, 22 namespaces stayed green |
| 2 | `groups-of-is-refs-for-test`'s walk (08 F2) | **Confirmed**, *Ran*: only the literal maps went red. `refs-for-order-test` and two more also catch it |
| 3 | `the-rigs-own-addresses-get-nothing-test` (03) | **Confirmed**, *Read*: it passes when nothing plays |
| 4 | `zero-delay-submit-always-writes-…` (04) | **Confirmed**, *Ran* |
| 5 | `grouped-list-can-group-collapse-and-delete-selection` (05) | **Confirmed**, *Ran*: Group made to do nothing, still green |
| 6 | `settling-ends-when-props-bring-the-value-test` (05) | **Confirmed**, *Ran*: the value never ends the settling, still green |
| 7 | `an-edit-overrides-…`'s last part (01 B1); the sine check (01 B2) | **Confirmed**, *Ran* |
| 8 | `no-overlap-invariant-region-walk-test` isn't swept (09) | **Confirmed**, *Ran*: `sweep-walks rest --list` leaves it out |
| 9 | bare checks right after an action (06 § 3.1, 01 B3), `count-in-readout-test` | **Confirmed**, *Read*: `sync-fx!` doesn't wait for the event thread. `safety_editor_test:97` is about the safety zone: adding a flush only tightens it |
| 10 | `the-lane-fits-its-canvas-test` (02) | **Confirmed**, *Ran*: green with the lane 20 px taller |
| 11 | `keyframe-screenshot-tour` (02); both `frame-stats-for-everyone-test` (07); `stress-200-…` (08); `test-cue-destinations-not-affected-…` and `show_clock_test:1648` (09); `timeline_editor_test:98` and the misnamed `takes_test:238` (06) | **Confirmed**, *Read* |

Not checked: 07's count of 36 strings that cite a plan. A rough grep of mine finds about 25, so the gap is real.

### Missing rows, all worth adding but the last two

| # | Row | What breaks unseen | Proof |
|---|---|---|---|
| 1 | **Solo**: three lines in `muted-track-ids-includes-folder-descendants-test` (04) | Solo stops working: every track plays | *Ran*: red on the break, green clean |
| 2 | **The side rule on the path the show uses**: `contributions` reads `fan-out` (08 F1) | A picture on both Left and Right lands in one half | *Ran*: only the refactor pin went red. **The pin must not go first** |
| 3 | A muted note stays muted as a clip (02) | Light where the user had muted it | *Ran* |
| 4 | C1's input in `apply-refuses-overlap-test` (04) | The offset list is wrong, today | *Ran* |
| 5 | `flush!` after an inline write (04) | Exit's flush throws | *Ran* |
| 6 | Alt-drag bends the way the pointer goes (07) | The curve bends the wrong way | *Ran*: up gives tension 0.2, a double-click 0 |
| 7 | Paste poses at the menu's beat (01 M2) | They land at the marker | *Ran* |
| 8 | Insert Shape's values (01 M1) | A flat line | *Ran* for the sine. The handler's row is *Read* |
| 9 | Which keyframe is edited after several are selected or deleted (02) | The next edit lands on another keyframe | *Ran*, both halves |
| 10 | The lane menu's items as data (01 F3, M3); `djlink-decks`, `effects-label`, the file payloads (05) | A menu item or a text is wrong | *Read*. **Needed before their UI tests go** |
| 11 | A keyframe added to a whole-number parameter (02) | 25.25 stored for 25 | *Ran* |
| 12 | The panels in `places` (03) | A panel with no shortcut | *Ran*: `panels_test` and `ui_handlers_test` green. Needed before 03 F1c |
| 13 | `tempo-followed?` (06) | The tempo field stays on | *Read*. Low: `toolbar_test:244` holds it today |
| 14 | `app/start!` ends the warm-up (03 § 3.4) | A slow first Stream | Agree with 03: no test |

## 5. What this changes in the totals

- **No whole test is saved.** Clashes 1 to 4 keep about 13 lines that a report counts as gone, and clash 7 names which row stays.
- Count `a-copied-effect-…` once: 1 test and 24 lines less.
- **Tag:** 44 tests and 163 s of macOS time, where the four reports' own lists come to about 209 s with 05's drops. Another 54 s if the owner drops "drag and drop" from the rule.

**On a light path, for the owner by name:** solo (missing row 1), the side rule (row 2), the muted note (row 3), the tag on the two Escape tests, and the flush in `safety_editor_test:97`. All of them add or keep a check.
