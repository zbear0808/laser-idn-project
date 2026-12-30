# Verifier 3: UI editors and dialogs

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba (`src/` and `test/` unchanged at HEAD d1d9c8f44)

I read every test that goes, and the ones named as staying, for report 06 F5, F7 to F11 and F13 (without `settings_test`, `setup_dialogs_test`), 01 F1 to F4, 02 F1, F2, F4 to F7.

**No cut is refuted outright.** 20 would lose the only check of a control's event or look unless a row goes in first. One is milder. The rest hold.

**What I ran** (unit only, no UI run):
- **Run A, clean tree:** 12 candidate row tests, 55 assertions, all green.
- **Run B, 12 breaks of `src/` at once:** all the view, css and status unit namespaces but the open-render sweep, plus the subs, handlers and timeline ones these cuts lean on: 698 tests. Eleven breaks turned **only my rows** red, so no existing unit test I ran holds them. The twelfth (a wrong tempo) turned one line of a test that 01 F2 moves red.
- The rows are kept in `/tmp/test-audit/v3-rows_test.clj`, to copy from.

## 1. Verdicts

*Ran* here means my run B. "Row" is what must land in the same commit or before.

### Report 06
| Id | Test | Verdict | |
|---|---|---|---|
| F5 | `drawn-master-fader-lane` | confirmed. Better holder: `timeline_record_test:431` opens an empty Master lane with Automation Mode off | *Read* |
| F5 | `automation-mode-edits-without-selecting` | confirmed | *Read* |
| F5 | `simplify-automation-menu` | confirmed, if `master-lane-simplifies-from-its-menu` stays (01 F3 needs it too) | *Read* |
| F5 | `loop-selection` | confirmed | *Read* |
| F5 | `timeline-chase-tooltips-…` | **row first:** the three buttons' tooltips, on the timeline window's description | *Ran* |
| F5 | `shortcut-e-splits-at-the-cursor` | confirmed. macOS then sees Shortcut+E nightly only: `:1386` has no `^:os-specific` | *Read* |
| F5 | `a-written-fader-…`, `perform-tab-shows-rec`, `learn-record-control`, `learn-capture-control` | confirmed, all 4 | *Read* |
| F5 | `overlay-draws-a-fader-as-it-records` | confirmed. The wire is held by `timeline_record_test:431` ("the lane hidden: on the armed track"), not `:289` | *Read* |
| F5 | `overlay-restores-its-clip-when-a-draw-throws` | confirmed. Nothing holds it, but it needs a saved colour that is no colour, and the harm is a badly drawn overlay | *Read* |
| F7 | the two theme-class tests | confirmed: looks only; the confirm dialog's details, choice and buttons are used in `setup_dialogs_test:339-342` | *Read* |
| F7 | `cue-chain-editor-footer-says-…` | confirmed: copied text (the clash, § 2) | *Read* |
| F7 | `closing-a-dirty-project-…`, `open-asks-again-…` | confirmed | *Read* |
| F7 | the three `status_bar` tests | confirmed | *Read* |
| F7 | `save-as-is-always-enabled` | confirmed | *Read* |
| F7 | `open-log-folder-opens-it` | **row first:** the Help item's event, in `title_bar_help_test`, which reads only texts | *Ran* |
| F7 | `effect-only-missing-pin-…` | confirmed: `owners-text-test` and `rig_file_test:445` hold the row's words and count; its one sentence goes | *Read* |
| F7 | `closing-after-a-failed-rig-write-asks` | **row first**, as the report says: message and Try again | *Read* |
| F8 | `check-rig-warns-of-a-shared-output` | confirmed (light path) | *Read* |
| F8 | `a-broadcast-host-…` | confirmed (light path) | *Read* |
| F8 | `group-only-audience-laser-…` | confirmed (light path) | *Read* |
| F8 | `click-a-projector-to-add-it-…` | confirmed. Its "once" is held by `both-tabs-show-the-same-membership-test`, not `:83` | *Read* |
| F8 | `calibration-clamping-…` | **row first:** § 2 | *Ran* |
| F8 | `remove-projector-asks-first` | **row first:** § 2 | *Ran* |
| F8 | `decimate-is-offered` | **row first:** § 2 | *Ran* |
| F8 | `rename-projector`, `all-has-no-delete`, `show-default-chip-…`, `group-cell-shows-…` | confirmed | *Read* |
| F8 | `picker-selects-a-group` | **row first**, as the report says: `preview_test:27` picks Left | *Read* |
| F9 | `estop-dims-every-pad` | **row first**, as the report says: class and banner (light path) | *Ran* |
| F9 | `meters-say-a-dash-…` | confirmed. Better holder: `show_clock_test:1436-1453` reads the meter's text with the control cleared | *Read* |
| F9 | the other 6 | confirmed | *Read* |
| F10 | `keyframe-interp-choice-…` | **row first:** § 2, it clashes with 02 F4 | *Read* |
| F10 | `calibration-editor-hides-pulse-types` | **row first**, as the report says: no Restart on | *Read* |
| F10 | `undo-reverts-a-drag` | confirmed | *Read* |
| F10 | `start-from-chase` | **row first:** § 2 | *Ran* |
| F10 | the two `trigger_editor` tests | confirmed. Close is clicked at `:292`, not `:248` | *Read* |
| F11 | `scope-bpm-range` | **row first:** `:141` picks a scope from the combo, then types "5:" and sees the invalid class. No other test uses `#shows-scope` for a choice | *Read* |
| F11 | `delete-asks-then-removes` | **row first:** § 2 | *Ran* |
| F11 | `sync-column-dispatches-set-sync` | confirmed: Off, TC and CDJ are one component, `show-sync/sync-segments` | *Read* |
| F11 | `now-playing-shows-cdj-deck` | **row first**, as the report says | *Read* |
| F11 | the two `toolbar` tests | confirmed | *Read* |
| F13 | `modulator_editor :180 :229 :891` | confirmed: the clamps are in `modulator_handlers_test:222`, `keyframe_handlers_test:270` | *Read* |
| F13 | `modulator_editor :301`, the :int row | confirmed, but not by the test named: 25.1 rounds back to 25. `numeric-value-factory-test` has the step of 1 | *Read* |
| F13 | `trigger_editor :150` | confirmed | *Read* |
| F13 | `vibes_test :372` | **row first:** "In order" in `applied_controls_test/vibes-tab-test` | *Ran* |
| F13 | `vibes_test :401` | confirmed: `:128-144` click the BACKGROUND slots | *Read* |
| F13 | `shows_cdj_views :112 :191` | **row first:** § 2 | *Ran* |
| F13 | `takes-right-click!`, `reroute :37`, `timeline_toolbar :312` | confirmed | *Read* |
| F13 | `perform :93` | confirmed; keep the `isFocusTraversable` line | *Read* |

### Reports 01 and 02
| Id | Test | Verdict | |
|---|---|---|---|
| 01 F1 | `timeline-drag-under-the-tracks-…` | confirmed: each layer it crosses has its own test | *Read* |
| 01 F2 | `edit-envelope-opens-its-clips-effects` | **milder:** § 2 | *Ran* |
| 01 F3 | `shape-from-the-lane-menu` | **row first**, as the report says | *Read* |
| 01 F4 | `add-automation-from-the-row` | confirmed: one `choices` fn makes all three items from the same props | *Read* |
| 02 F1 | `keyframe-screenshot-tour` | confirmed: it asserts nothing | *Read* |
| 02 F2 | the panel's 8 tests | **row first:** the table, with more rows than the report lists (§ 2) | *Ran* (it passes) |
| 02 F4 | `the-lane-menu-and-keys` into `interp-sets-…` | **row first:** § 2 | *Read* |
| 02 F5 | `the-keyframe-lane-shows-…` | **row first**, as the report says: the lane's bottom edge | *Read* |
| 02 F6, F7 | value drag; a keyframe with no number | confirmed | *Read* |

## 2. The ones that need more than the report says

**One pattern:** the report proved the handler, and the handler is held. What goes is that *this button sends that event*. A break there leaves the button dead for a user.

- **`remove-projector-asks-first`** (`setup_dialogs_test:411`). The only click on `#projector-remove-button`. I made it send another event: only my row was red. Row in `views/tabs/projectors_test`: its `:on-action` is `:projectors/request-remove` for the laser shown.
- **`decimate-is-offered`** (`:438`). `published_effects_test` reads the menu's texts, not its events, and nothing else picks from a laser's + Add Effect menu. Row, same file: the Decimate item's whole event.
- **`calibration-clamping`** (`:376`). `views/tabs/projectors.clj:477` makes its own call to `transform-advanced/control`; `transform_clamp_test` opens the effect editor, which makes another. With the call taken out of the laser's inspector, only my row was red. Row in `an-axis-transform-box-sends-its-param-test`, which has the state already: the box, ticked, and its event.
- **`start-from-chase`** (`step_grid_test:426`). The only press of the Chase and Center out buttons. Row in `step_grid_desc_test`: button to `:style`.
- **`delete-asks-then-removes`** (`shows_tab_test:307`). `:255` asks by the Delete key; the row menu's "Delete…" is another control. Two lines in `row-menu-acts-on-selection-test`, or one on the menu's description.
- **The nudges** (`shows_cdj_views_test:112, :191`). `nudge-events-test` tests `nudge-event`, not which button sends which amount. With −1 beat sending +1 beat, only my row was red. Row in `show_sync_test`: the four buttons at 120 BPM send −500, −10, 10, 500. Keep a *beat* nudge in each UI test, since each view passes its own tempo.
- **01 F2.** The handler works out the own beat and the tempo it passes to `value-now`. With a wrong tempo, only line 1184 (keyframes in seconds) was red, and a table in `marker_test` can't see it. Keep that one case in the handler's test; move the rest. About 10 lines net, not 17.
- **02 F2.** The table must also have: `:enabled? false` on Time and on Position X (no Driver, no settings), Enable's own event on both, `:moves :forward` (Period and Unit appear), a Scroll that isn't 0 (Unit appears), and each control's stored value. I wrote it with these: about 40 lines, green.
- **06 F10 with 02 F4.** 06 drops `keyframe-interp-choice-refreshes-on-undo` because `interp-sets-every-selected-keyframe` stays, and 02 cuts that one's second choice and Undo. Together, nothing sees Interp *show* a shape, only that it is blank. The merged test needs one check: the combo reads "Ease In-Out" after the choice.

**The clash, 06 F7 and 07 F14: both can go, but neither for the reason 06 gives.** What the two share is the chip's tooltip and the footer's words: text copied from `src/`, which AGENTS.md says earns no test. The rules under it stay without either:
- a pick on the cue's chip, and "from the cue" on its item: `chip-says-where-an-inherited-target-comes-from-test` (`zones_desc_test:39`);
- "(All)" with nothing set: `target_control_test:127`;
- the footer's labels: `cue-chain-editor-footer-fits-test`.

If the owner wants the tooltip kept, add its one line to `zones_desc_test:39`; don't keep a test for it.

## 3. Corrected totals

Seconds are summed over the three OSes; shrinks are estimates.

| | Tests gone | Net lines | CI seconds |
|---|---|---|---|
| 06 F5, F7 to F11 | 56 | 910 out (41 of them helpers), about 58 of rows in | 115 |
| 06 F13, my rows | 0 | 152 out, about 5 in | ~16 |
| 01 F1 to F4 | 2 | ~44 | ~13 |
| 02 F1, F2, F4 to F7 | 12, and 1 comes | ~295 | ~14 |
| **Together** | **70** | **about 1,340** | **about 158** |

## 4. Cuts on a light path, for the owner

None removes the only check of whether light goes out.
- **`estop-dims-every-pad-test`** (E-STOP): what Perform *shows*, not the stop itself. `vibe-pad-sub-test` has the state, `subs/vibes_test:173` the banner's words. Only after its row.
- **`group-only-audience-laser-gets-the-offer-test`** (audience): a click on the Crowd Scanning row marks the laser as audience. `box-and-row-are-one-switch-test` has the row and box from all four states; `:305` has the offer and Exclude from All.
- **`check-rig-warns-of-a-shared-output-test`** and **`a-broadcast-host-is-kept-and-warned-about-test`**: warnings that one laser's zone may not limit what another unit draws, with a fix that turns a laser off. `rig_check_test` has rows, words and fix events; `:361` keeps the panel and a fix button.
- **`calibration-clamping-…`**: a laser's calibration. The safety zone is still the last stage. Only after its row.
- **`meters-say-a-dash-…`** (Master intensity): display only.
