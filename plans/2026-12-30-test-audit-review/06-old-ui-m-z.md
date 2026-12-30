# 06: Older UI tests, m to z

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba (tests and `src/` as at 5af9f7a07)

## 1. Summary

- **Area:** 43 test files, `main_window_test` to `zones_test`: 493 tests, 1,585 s of CI a push. 29 are in `added.txt` and not mine; that leaves **464 tests, 1,427 s**.
- **Read in full:** every old test body except the middle of `timeline_editor_test` (lines 700 to 880), which the last review read. Of the last review's keeps I judged none again. `testfx.clj` I only looked things up in. `safety_editor_test` I read but didn't judge: it drives the safety zone's guard.
- **Could go:** **84 whole tests (1,439 lines)**, 62 lines of helpers only they use, and about 214 lines out of tests that stay, against about 85 lines of new rows. **Net about 1,630 lines and 215 s (15 %)**.
- **A further 105 s of macOS time** goes with no line deleted: 29 tests carry `^:os-specific` and check nothing an OS decides (F4).
- **The cause is one thing said about 80 times:** a TestFX test walks a rule that a handler, sub or description table already holds. Few of these tests are wrong. No old test here covers a removed feature.

CI seconds are summed over Linux, Windows and macOS (`ci-times/`), exact for whole tests, estimated (~) for part of one. *Ran* means I broke `src/` in a scratch copy and the unit test that stays went red: 36 breaks, every one red, in three runs (388, 376 and 87 tests). No UI test was run, so "the UI test catches nothing else" is always *Read*.

## 2. Findings, largest first

| # | What | Tests | Lines | Seconds | Severity |
|---|---|---|---|---|---|
| F1 | One commit field, tested through each screen | 8 | 197 | 23.6 | High |
| F2 | The Add Projector and New Zone Group dialogs, ten times over | 8 | 167 | 21.9 | High |
| F3 | Output driver states through a real engine and a card | 4 | 84 | 23.1 | High |
| F4 | `^:os-specific` on tests no OS decides | 29 | 0 | 105 (macOS) | High (time) |
| F5 | Timeline and recording: rules held by the pure tables | 12 | 161 | 29.4 | High |
| F6 | Settings cards | 5 | 80 | 14.9 | Med |
| F7 | Windows, notices, questions, theme colours | 12 | 214 | 23.2 | High |
| F8 | Rig strip, zones, setup | 12 | 186 | 23.9 | Med |
| F9 | Perform and Vibes | 8 | 106 | 12.5 | Med |
| F10 | Modulator, trigger and step editors | 6 | 126 | 7.3 | Med |
| F11 | Shows, CDJ, toolbar | 6 | 117 | 18.5 | Med |
| F12 | One combo box fix, tested once per caller | 3 | 48 | 4.6 | Med |
| F13 | Shrinks | (12 stay) | ~214 | ~21 | Med |

F3, F5, F7, F10 and F11 count the helpers only their tests use.

### F1. One commit field, tested through each screen
`views/components/commit_field.clj` is one component. `commit_field_test` holds its rules (apply, put back, settle, ports). Each screen passes it only a pure `:on-commit`.

| Delete | Lines | s | What stays |
|---|---|---|---|
| `streaming_status_test:168` host-field-commits-on-enter | 26 | 3.1 | `handle-projectors-update-settings-host-test`, `-validates-port-test`; needs rows (below) |
| `streaming_status_test:195` scan-rate-field-commits-on-enter | 25 | 3.0 | `parse-scan-rate-test`, `scan-rate-is-clamped-test`; needs a row |
| `projector_drivers_test:268` edit-lsps-port | 28 | 3.1 | `applied-controls-test/driver-fields-test` (*Ran*: `:on-commit` sends nothing), `update-driver-config-validates-test` |
| `projector_drivers_test:297` scan-rate-outside-the-drivers-range | 37 | 3.0 | `scan-rate-clamps-to-driver-capabilities-test`; needs a row for "runs at 30000" |
| `projector_drivers_test:544` lead-field-only-for-buffered-driver | 38 | 2.6 | `lead-ms-clamps-test`; needs a row, and one for a driver without a queue |
| `settings_test:303` port-field-takes-only-a-port | 24 | 4.7 | `osc-settings-test/port-field-commits-a-port-test` (*Ran*: any whole number accepted) |
| `settings_test:191` midi-channel-filter-commits | 13 | 3.2 | `midi-settings-test/channel-filter-field-…` (*Ran*: channel 17 accepted) |
| `toolbar_test:68` bpm-input-commits-valid-value | 6 | 0.8 | `parse-bpm-…-test`, and the next line |

- **Stays as the one native test:** `toolbar_test:183` `bpm-commits-on-focus-loss-test` (focus loss, put back, passing through). Enter is pressed by a dozen other tests.
- **Rows first:** `{:commit true :id "projector-host-field" …}`, the port, the scan rate and the lead, in `applied_controls_test`'s `projectors-tab-test` and `driver-fields-test`; and the "runs at" note in `views/tabs/projectors_test`. About 14 lines.

### F2. The Add Projector and New Zone Group dialogs
| Delete | Lines | s | What stays |
|---|---|---|---|
| `projector_drivers_test:64` add-lsps-projector | 25 | 3.7 | `:506` streams the same added projector end to end; `add-manual-lsps-projector-test` |
| `projector_drivers_test:90` idn-fields-unchanged | 25 | 3.3 | `setup_dialogs_test:30` add-projector-by-hand; `add-manual-idn-unchanged-test` |
| `projector_drivers_test:176` unnamed-projector-gets-a-short-name | 14 | 2.8 | `add-manual-lsps-projector-test` ("LSPS 1", "LSPS 2") |
| `projector_drivers_test:231` add-button-disabled-until-fields-valid | 20 | 3.2 | `add-manual-form-sub-test` (*Ran*: Add on whatever the errors); one desc row for the error label |
| `setup_dialogs_test:54` undo-of-add-shows-no-projector | 23 | 2.8 | `undo-of-add-leaves-no-phantom-projector-test` (*Ran*: the undo's prune removed) |
| `setup_dialogs_test:78` add-projector-closes-after-add | 17 | 2.8 | `:30` waits for the window to go; `submit-manual-form-…-test` clears the form |
| `setup_dialogs_test:138` add-twice-before-a-render | 22 | 1.7 | `submit-manual-form-adds-the-open-form-once-test` (*Ran*: a closed form still adds) |
| `setup_dialogs_test:230` create-group-twice-before-a-render | 21 | 1.7 | `create-new-saves-what-the-editor-holds-test` (*Ran*: a closed editor still creates) |

Four tests of the dialog stay: by hand, Cancel/close/Esc, the shared grid, and the broadcast warning (shrunk, F13).

### F3. Output driver states through a real engine and a card
Three layers hold each state already: `output_lifecycle_test` (a real driver to the status), `output_runtime_test/projector-status-picks-the-first-that-holds-test` (*Ran*: `:busy?` dropped) and `views/tabs/projectors_test/card-status-text-test` (*Ran*: the card says the long text).

| Delete | Lines | s | Lifecycle test that stays |
|---|---|---|---|
| `projector_drivers_test:431` busy-driver-shows-in-use | 13 | 6.2 | `busy-open-says-in-use-test` |
| `projector_drivers_test:445` reopen-error-shows-the-drivers-message | 23 | 6.9 | `streaming_engine_test/reopen-error-closes-and-reopens-test` |
| `projector_drivers_test:476` not-responding-driver (and `:469`, 6) | 35 | 7.6 | `stuck-driver-shows-not-responding-test` |
| `streaming_status_test:221` scan-rate-limits-the-fps | 13 | 2.4 | `output-status-text-test` (*Ran*: the words removed) |

- **Stays:** `:402` `driver-status-shows-on-card-test` as the one wire from driver to card, and `:372` missing driver.
- **What would be lost:** that the short texts fit the card on each OS. Add three written statuses to `:372`'s `assert-fits!`: about 8 lines, ~2 s.

### F4. `^:os-specific` on tests no OS decides
`2afe0dd7f` tagged whole files and any canvas drag. AGENTS.md § Testing names shortcuts, the clipboard, drag and drop, menus, files, window sizes. These 29 use none: a mouse move on a canvas, a plain key, an event dispatched, a card order. Removing the tag leaves them on Linux and Windows on each push and on macOS nightly.

| File | Tests | macOS s |
|---|---|---|
| `timeline_automation_test` (the tag is on the namespace: tag tests instead) | `:93 :243 :263 :289 :305 :387 :487 :506 :535 :577` | 38.0 |
| `timeline_editor_test` | `:269 :284 :294 :313 :395` | 19.8 |
| `rig_report_test` (on the namespace) | `:137 :154 :171 :226` | 13.6 |
| `takes_test` | `:123 :146 :200` | 13.1 |
| `rig_strip_test` | `:67 :193 :211` | 7.9 |
| `zone_groups_tab_test` | `:45 :83` | 7.5 |
| `step_grid_test` | `:174 :308` | 5.2 |

- Keep the tag on `timeline_automation_test:350` (draw mode) as the canvas's macOS representative, and on `:552` (⌘C, ⌘V) and the context-menu tests.
- Seven new tests in `timeline_automation_test` (48 s of macOS) inherit the tag from the namespace. Their owner (agent 01 to 03) should look; most would lose it too.
- *Read.* What it costs: a macOS-only fault in these shows a night later. macOS doesn't block a land anyway.

### F5. Timeline and recording
| Delete | Lines | s | What stays |
|---|---|---|---|
| `timeline_automation_test:338` drawn-master-fader-lane | 11 | 5.2 | `:535` adds and drags a Master point; `:577` opens the lane from the same menu item |
| `timeline_automation_test:424` automation-mode-edits-without-selecting | 11 | 4.6 | `:487` folder lane: Automation Mode, no selection, the same click |
| `timeline_automation_test:436` simplify-automation-menu | 10 | 2.1 | `:587`, the same item on the Master lane; `simplify-automation-test` |
| `timeline_toolbar_test:378` loop-selection | 14 | 5.0 | `canvas-input-test/on-key-table-test` (*Ran*: L and Shift+L swapped) and `loop-selection-and-select-loop-test` (*Ran*: a wrong length) |
| `timeline_toolbar_test:233` chase-tooltips-name-the-source | 10 | 2.0 | `timecode-chip-names-the-source-test`; one desc row for the three buttons |
| `takes_test:183` shortcut-e-splits-at-the-cursor | 16 | 3.8 | `timeline_editor_test:1386` presses the same key; `split-clips-examples-test` keeps the source |
| `timeline_record_test:455` a-written-fader-writes-master-automation | 13 | 1.7 | dispatches a report and reads state: `a-pass-writes-its-faders-to-the-master-test` (*Ran*: no fader written) |
| `timeline_record_test:496` perform-tab-shows-rec | 13 | 1.4 | `:510` sees ● REC and the title after its count-in |
| `timeline_record_test:537`, `:602` learn-record, learn-capture | 19 | 1.7 | `record-menu-learns-record-and-capture-controls-test` (*Ran*: Capture learns Record) |
| `timeline_record_test:411` overlay-draws-a-fader-as-it-records | 19 | 1.1 | `fader-spans-are-the-curves-the-pass-writes-test`; `:289` keeps the overlay's wiring |
| `timeline_record_test:475` overlay-restores-its-clip-when-a-draw-throws (and `:469`, 5) | 25 | 0.7 | nothing: a private fn, made to throw by a colour only a hand-edited show could hold (rare). Harm: an overlay drawn wrong (minor). Keep the guard (Med) |

### F6. Settings cards
- `settings_test:78` gamepad switch (14, 4.8 s): the same as `:64` for the keyboard. `gamepad-settings-test` and `gamepad-enable-disable-test` stay. *Read.*
- `settings_test:205` osc-has-one-switch (20, 3.4 s): an absent box, a hex colour, and Start/Stop, which `:243` and `:269` press. `osc-server-is-the-one-switch-test` stays. *Read.*
- `settings_test:127` a-pulled-inputs-row (20, 2.4 s): `devices-test/a-pulled-input-is-closed-…-test` has the disconnect while it is out, `midi-settings-test/a-pulled-input-has-a-row-…-test` the row. *Read.*
- `settings_test:287` the-status-shows-where-the-server-listens (15, 2.3 s): `osc-settings-test/the-status-says-where-…-test` (*Ran*: the set port shown), `a-port-set-while-listening-is-the-next-starts-test`.
- `settings_test:115` disconnect-all-is-a-button (11, 2.0 s): a style class, `#3D3D3D` and an opacity; `midi-settings-test` has when it is disabled. *Read.*

### F7. Windows, notices, questions, theme colours
| Delete | Lines | s | What stays |
|---|---|---|---|
| `main_window_test:256`, `:276` zone-group and confirm dialogs use theme classes (and `:243`, 12) | 61 | 2.8 | `colour-literals-test`, the gate for every view; the confirm dialog's parts are clicked by five tests. *Read* |
| `main_window_test:193` footer-says-what-it-does | 19 | 0.4 | `zones-desc-test/footer-says-target-test` has the same tooltip (*Ran*) |
| `main_window_test:84` closing-a-dirty-project-asks-first | 10 | 0.7 | `:95` does it all, then Cancel |
| `main_window_test:136` open-asks-again-when-the-show-changed | 21 | 2.5 | `chooser-open-rechecks-a-document-changed-…-test`, with real files (*Ran*: 9 failures) |
| `status_bar_test:60` notice-goes-by-itself-after-6-s | 26 | 4.3 | `earlier-notice-timer-keeps-a-later-notice-test` (*Ran*), `reentry_test:38` for the timer |
| `status_bar_test:44` a-press-whose-handler-fails-says-so | 15 | 2.1 | `events.core-test/a-throwing-handler-shows-a-notice-test`, on the app's event thread. *Read* |
| `status_bar_test:35` failed-open-shows-a-notice-until-clicked | 8 | 0.9 | `problems_test:33`: the same notice, the same click |
| `menu_bar_test:31` save-as-is-always-enabled | 7 | 1.7 | nothing: it restates that no `:disable` is given |
| `menu_bar_test:164` open-log-folder-opens-it | 11 | 0.9 | `open-log-folder-opens-the-log-dir-test` (*Ran*: another folder) |
| `rig_report_test:188` effect-only-missing-pin | 23 | 4.2 | `repin-reroutes-is-one-show-edit-test`, the same table and keyframe (*Ran*: Reroute tables not rewritten); `:171` keeps the menu |
| `rig_report_test:212` closing-after-a-failed-rig-write-asks | 13 | 2.5 | `exit-after-a-failed-rig-write-asks-first-test` (*Ran*: no reason given); one desc row for the message and Try again |

### F8. Rig strip, zones, setup
| Delete | Lines | s | What stays |
|---|---|---|---|
| `rig_strip_test:389` check-rig-warns-of-a-shared-output | 17 | 2.0 | `lasers-that-share-an-output-test` (*Ran*: 10 failures); `:361` keeps the panel |
| `rig_strip_test:582` a-broadcast-host-is-kept-and-warned-about | 22 | 2.6 | `a-host-more-than-one-unit-takes-test`, `card-status-names-a-broadcast-address-…-test`, `hosts-are-stored-as-typed-test` |
| `rig_strip_test:340` group-only-audience-laser-gets-the-offer | 20 | 3.4 | `box-and-row-are-one-switch-test` (*Ran*); `:305` keeps the offer |
| `setup_dialogs_test:267` click-a-projector-to-add-it | 23 | 2.0 | `zone_groups_tab_test:83` clicks the same label and box |
| `setup_dialogs_test:376` calibration-clamping | 17 | 3.2 | `transform_clamp_test:16`, the same control (Med: that one edits an effect cell, not a laser) |
| `setup_dialogs_test:411` remove-projector-asks-first | 16 | 2.8 | `request-remove-projector-asks-first-test` (*Ran*: another title); `:325` keeps the question's buttons |
| `setup_dialogs_test:438` decimate-is-offered | 22 | 2.5 | the effect registry's data and defaults, restated; `published-effects-test` has the menu |
| `setup_dialogs_test:291` rename-projector | 13 | 1.6 | `applied-controls-test/projectors-tab-test` (*Ran*: the edit sets another key), `a-blank-name-titles-the-inspector-…-test` |
| `setup_dialogs_test:347` all-has-no-delete | 10 | 0.9 | `zone_groups_tab_test:61` (none on Left), `:122` (Graphics has one) |
| `zones_test:261` show-default-chip | 8 | 0.7 | `zones-desc-test/show-default-chip-sets-the-show-target-test`, line for line |
| `preview_test:17` picker-selects-a-group | 9 | 1.5 | `:27` opens the same picker: make it pick Left |
| `preview_test:197` group-cell-shows-what-is-sent | 9 | 0.7 | `cell-points-test` (*Ran*: a group shows everything); `:88` keeps the pixels |

### F9. Perform and Vibes
| Delete | Lines | s | What stays |
|---|---|---|---|
| `perform_test:278` strip-chip-click-selects | 8 | 1.5 | `:452` clicks the same chip and waits for the vibe; `:185` has the header and class |
| `perform_test:265` a-learned-note-plays-through-the-mapper | 12 | 1.1 | `:287` holds ACCENT by a note and sees its pad lit |
| `perform_test:134` hit-pad-quick-click | 11 | 1.3 | `engine-test/quick-tap-keeps-decaying-test` (*Ran*: no press is a tap); `:379` clicks the pad |
| `perform_test:405` pad-names-its-reactions | 13 | 1.7 | `pad-names-its-reactions-sub-test` (*Ran*); `:419` sees the label |
| `perform_test:231` estop-dims-every-pad | 8 | 1.2 | `vibe-pad-sub-test` (*Ran*); one desc row for the class |
| `perform_test:512` meters-say-a-dash | 23 | 1.3 | `fader-values-follow-the-bindings-test`; `:452` shows both dashes |
| `perform_test:146` default-show-hit-plays-a-ring | 16 | 1.4 | the shipped show's effect names, restated; `default-show-fills-the-grid-test` |
| `vibes_test:252` undo-restores-a-deleted-vibe | 15 | 3.0 | `every-edit-event-is-one-undo-step-test`; `:204` deletes from the card's menu |

### F10. Modulator, trigger and step editors
| Delete | Lines | s | What stays |
|---|---|---|---|
| `modulator_editor_test:354` keyframe-interp-choice | 31 | 0.8 | `:534`, new, sets one choice on several and undoes it; `shape-and-delete-many-test` (*Ran*: only one keyframe set) |
| `modulator_editor_test:697` calibration-editor-hides-pulse-types (and `:678`, 18) | 36 | 0.7 | `modulator-choices-hide-the-internal-types-test` (*Ran*); a row that calibration has no Restart on. No screen shows this control: the test says so |
| `step_grid_test:192` undo-reverts-a-drag | 16 | 2.7 | `drag-paint-is-one-undo-step-test`; `:503` sends ⌘Z through the window |
| `step_grid_test:426` start-from-chase | 11 | 0.9 | `start-from-is-one-undo-step-test` (*Ran*: 5 failures) |
| `trigger_editor_test:55` opens-and-closes-modal | 20 | 1.2 | `:248` closes it with the same button |
| `trigger_editor_test:192` behavior-shows-plain-names | 12 | 0.9 | `:205` checks the same choices and text, for both cells |

### F11. Shows, CDJ, toolbar
| Delete | Lines | s | What stays |
|---|---|---|---|
| `shows_tab_test:172` scope-bpm-range | 14 | 3.9 | `filter-rows-examples-test` (*Ran*), `query-problem-test`; add the invalid class to `:141` |
| `shows_tab_test:307` delete-asks-then-removes | 16 | 2.4 | `delete-asks-then-cleans-up-test` (*Ran*: yes deletes nothing); `:255` asks by key |
| `shows_cdj_views_test:76` sync-column-dispatches-set-sync (and its `recording`, 6) | 37 | 4.9 | `set-sync-test`, `applied-controls-test/shows-table-sync-test`; `shows_tab_test:342` has a refused click and the row menu |
| `shows_cdj_views_test:163` now-playing-shows-cdj-deck | 27 | 2.2 | `now-playing-cdj-test`; move its text and disabled checks beside `timecode-show-disables-transport-test`, about 14 lines |
| `toolbar_test:207` tap-tempo-button-records-taps | 11 | 3.8 | `:289` clicks TAP and counts one; `timing-tap-tempo-test` |
| `toolbar_test:137` link-button-connects-carabiner | 12 | 1.3 | `link-button-follows-the-link-status-test` (*Ran*: the click enables Link) |

### F12. One combo box fix, tested once per caller
`c63e0af74` fixed `text/combo-box`: a value that comes with a new list showed blank. It has no test of its own, and three through callers: `timecode_settings_test:97` (24), `midi_clock_settings_test:52` (6), `timeline_toolbar_test:270` (18). Write one unit test that mounts the component with `views.harness` and advances its items and value (about 25 lines), then delete the three. `timeline_editor_test:199` stays. **Not before the new test exists.** *Read.*

### F13. Shrinks (the test stays)
| Test | Cut | Lines | s |
|---|---|---|---|
| `settings_test:343` identify-input | keep MIDI's happy path and leaving Settings; `identify-waits-…-test` and `identify-needs-its-source-…-test` hold the rest, case by case | ~50 | ~3 |
| `modulator_editor_test:180`, `:229`, `:891` typed numbers | clamp, refused text, undo and slider: `typed-number-is-one-undo-step-test` runs all three kinds | 23 | ~4 |
| `modulator_editor_test:301` | the :int row (`update-param-rounds-an-int-param-test`) | 7 | ~0.7 |
| `trigger_editor_test:150` | keep only Remove | ~31 | ~0.5 |
| `vibes_test:372`, `:401` | after the first pick; the BACKGROUND and second FLASH steps (`set-length-test`, `tab-slot-test`) | 25 | ~2.5 |
| `shows_cdj_views_test:112`, `:191` | one nudge each, not nine: `nudge-events-test` (*Ran*: always forward), `nudge-alignment-keeps-slot-test` | ~19 | ~4 |
| `takes_test:211` `takes-right-click!` | a copy of `show-editor/fire-at-canvas!` | 21 | 0 |
| `setup_dialogs_test:96` | `:125` on | 12 | ~1.3 |
| `reroute_test:37` | `:51` on: `:72` makes a Reroute cell the same way | 11 | ~0.8 |
| `perform_test:93` | what isn't there, and texts | 9 | 0 |
| `timeline_toolbar_test:312` | the second menu: both are `record-quantization-menu` | 6 | ~4 |

## 3. Broken or missing tests

**Weak or misnamed**
1. **"Nothing happened" checked too early.** A bare `is` after `ui/sync-fx!`, which doesn't wait for the event thread, so an edit still in flight passes: `rig_strip_test:190` (Alt+← at the end), `zone_groups_tab_test:77` (a click on an automatic group's laser), `projector_drivers_test:356`, `toolbar_test:189`, `timeline_editor_test:303` (Escape cancels a drag). `safety_editor_test:97` does the same for the release after Escape. Fix: `(is (events/flush!))` first.
2. `timeline_record_test:182` `count-in-readout-test` says "cancelled: nothing starts at G" as soon as the session is gone, before G could come. Tick past G, or drop the line: `toggle-in-count-in-cancels-test` has the rule.
3. `takes_test:238` `clip-menu-split-and-copy-to-main-lane-test` tests no split. Rename it.
4. `timeline_editor_test:98` clicks the canvas and then asserts that the canvas exists.

**Missing** (with the F1 rows, the only gaps I found)
1. The tempo field and TAP go off while MIDI Clock is followed: `input-subs/tempo-followed?` has no unit test, so `toolbar_test:244` stays. A row in `subs/input_test` for Link and for MIDI Clock would let it go.
2. No test but UI ones sees `text/combo-box` (F12).

## 4. Keeps that look like bloat

- `perform_test:50`: the same as the toolbar's beat squares, but it is Perform's only check that the clock redraws them.
- `rig_card_test:208` (96 lines), `:158`: timers that outlive their node, and expiry without a tick.
- `timecode_settings_test:80` (7.8 s): six bad saved values. A description test could take them for 0 s; moving it isn't cutting it.
- `toolbar_test:344` (8.7 s), `:283`, `:289`, `:298`: where the focus goes after each kind of click.
- `toolbar_test:403`, `:406`: E-STOP and BLACKOUT dark while the event thread is stuck.
- `shows_tab_test:187`, `:211`, `:156`: focus and caret through a table's re-render.
- `step_grid_test:253` (54): five ways a press can end without a release.
- `settings_test:148`: I found no unit test that a click forgets a saved input that is absent.
- `projectors_layout_test`, `status_band_test:77`, `streaming_status_test:73`: text and sizes, which differ by OS.
- `timeline_record_test:398`, `:401`: pixels before and after a write.
- `perform_test:348`, `:562`: the show clock arms the vibe, and lets go of a stuck key.
- `rekordbox_import_test:53` (61): the one path through the import.
- `safety_editor_test`: not judged, being about the safety zone.

## 5. Why it was written

Every cut is older than `f389dcbe6` (2026-12-28), except that F10's keyframe test became redundant when a newer one landed after it. So these don't break the rules of AGENTS.md § Testing: they predate them, and the last review knew these files by name only.

| Cause | Findings | Commits | What asked for it |
|---|---|---|---|
| A fix's rule tested in the handler and again through the window | F2, F7, F8 | `a15687b06`, `95516605b`, `b78992af9` (2026-11-24 to 12-23) | reactivity plans that listed a UI test per fix |
| A test per screen of a shared component | F1, F6, F12 | `20aeed99c`, `bfe12a563`, `3cbe86d0e`, `c63e0af74` | "every interaction that could regress gets a TestFX test", since removed |
| A big feature commit with a UI test per sentence | F3, F9, F11 | `5a9a41c2f`, `94f905e1d`, `e3d6d1b65`, `b9b9d557c` | the plans' UI sections, turned into tests one by one |
| Tests from a plan's list | F5 | `e81376ef5` ("remaining §8 UI tests") | a plan that named tests, not rules |
| A tag on whole files | F4 | `2afe0dd7f`, `e977c9924` | written to be safe; nothing asks to take it off |

**Were the new rules followed since?** In my files, yes: nothing I would cut was added after them. "One rule, one layer" would have stopped nearly all of this. Two sentences would help where it wouldn't:
- "When a component is shared, its behaviour is tested once, in its own namespace; a screen's test is a row in `applied_controls_test`."
- "`^:os-specific` goes on a test, never on a namespace, and says in a few words what the OS decides."
