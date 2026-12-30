# Verifier 2: the live UI cuts

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

Checked: report 05 F1, F2, F4, F5, F6, F7, F8, F9, F11, F12, F14 and § 3; report 03 F1. *Ran* = I broke `src/` in a scratch copy and ran the named tests. *Read* = by reading only. Paths are under `test/laser_show/` unless they start with `src/`.

## 1. Verdicts

| Id | Test | Verdict | How |
|---|---|---|---|
| 05 F1 | `escape-turns-estop-on-test` | confirmed: `r04` has idle, playing, stopped and "never off"; `escape-always-stops-test` presses the real key | Read |
| 05 F1 | `escape-during-a-learn-only-cancels-it-test` | **confirmed with a row first**: in `escape-cancels-learn-test`, press Escape again and wait for E-STOP (2 lines) | Read |
| 05 F1 | `focus-loss-during-the-hold-never-clears-test` | confirmed: with a lost hold clearing E-STOP, `r18` went red, for focus loss and for the watchdog | Ran |
| 05 F1 | `blackout-stays-dark-until-something-starts-test` | **confirmed with a row first**: `r07`, the lit button's events (§ 2.1) | Ran |
| 05 F1 | `start-after-stop-plays-alone-test` | confirmed: `r03`; the looks and the chip in `toolbar_test`'s `stop-shows-output-off-and-held-cells-test` | Read |
| 05 F1 | `grid-click-during-estop-waits-held-test` | confirmed: `r08`, `r09`; `output-held-sub-test` for the held look | Read |
| 05 F2 | `existing-holds-release-after-context-changes-test` | **milder**: shrink to one hold (§ 2.2) | Ran |
| 05 F2 | the other five | confirmed | Read |
| 05 F4 | `drag-example-cue-onto-cell-test` | **refuted**: keep it (§ 2.3) | Ran |
| 05 F4 | `drag-ild-…`, `drag-svg-…`, `drag-example-effect-…` | confirmed with a row first: `drag_drop_cell_test`, `:ilda`, `:svg` and `:example-effect` payloads | Ran, part Read |
| 05 F5 | `split-position-is-remembered-test` | **confirmed with a row first**: `:main/preview` in `every-edge-…`, compared as a share (§ 2.4) | Ran for the gap |
| 05 F6 | `at-window-size`, two corners | confirmed; its seconds are not checked | Read |
| 05 F6 | `canvas_interaction_test` `:340`, `:466` | confirmed: both pass with `settle-ns` at 100 ms, and the 2 s wait goes | Ran |
| 05 F7 | `double-click-…`, `a-click-never-…` | confirmed; the Master's tooltip row comes first | Read |
| 05 F7 | `effects-cell-on-and-off-look-different-test` | **confirmed with a row first**: one more than the report lists (§ 2.5) | Ran for the gap |
| 05 F8 | all three | confirmed | Read |
| 05 F9 | `grouped-list-right-click-…` | confirmed. A row's `selected` class then has one test, `calibration_editor_test`'s `the-curves-channel-…`, on the same list component | Read |
| 05 F9 | `list-keys-work-after-…`, `delete-acts-on-…` | confirmed: one key handler reads the list's address from the node (`src/laser_show/views/components/list.clj`), and `:505` and `:333` drive it | Read |
| 05 F11 | `every-visual-editor-fits-its-timeline-card-test` | confirmed: with the compact size doubled, it and `every-host-shows-…` both went red | Ran |
| 05 F12 | all three | confirmed; only labels are lost ("Create Cue", "Copy Effects") | Read |
| 05 F14 | both | confirmed. The editor's line is also in `cue_load_desc_test` | Read |
| 05 § 3.1 | `grouped-list-can-group-collapse-…` | confirmed broken: Delete is on as soon as something is selected | Read |
| 05 § 3.2 | `settling-ends-when-props-bring-the-value-test` | confirmed broken, and the fix works (§ 2.6) | Ran |
| 05 § 3 | `native-cell-drag-…` | confirmed: headless, it only logs a skip | Read |
| 03 F1a | the `^:os-specific` tag | confirmed | Read |
| 03 F1b | `every-edge-…`, fewer panels | confirmed, small gain (§ 2.7) | Read |
| 03 F1c | `shortcuts-test` | confirmed with 03's own row first (§ 3.2 there). The tab rows check only `panel-shown?`, which is state | Read |
| 03 F1d | `dragged-inspector-edge-stays-test` | confirmed | Read |

## 2. Refuted, milder, and the rows

**2.1 The lit BLACKOUT button.** `r07` reads the button's events only while BLACKOUT is off, and its second press goes through `:vibe/press`, not the button. I made the lit button send `:transport/play` (`src/laser_show/views/toolbar.clj:78`), a likely edit if someone wants it to toggle. A second press then lights the lasers. *Ran*: `dark_contract_test` stayed green, and so did `toolbar-blackout-goes-dark-on-every-tab-test`; only the test to be dropped went red (`:110`). Row, in `r07`, `events/dark_contract_test.clj`, beside its `"blackout-btn-on"` checks: `(is (= [pointer pointer] ((juxt :on-mouse-pressed :on-touch-pressed) (dc-blackout-label dark))))`.

**2.2 A held key released in another context.** `decide-table-test` holds the decision, but nothing below TestFX runs `handle-key!` (`src/laser_show/views/key_triggers.clj:32`). I made it skip `decide` while a text field has the focus or the keyboard is off. *Ran*: `keyboard_test`, `triggers_test` and the other 21 tests of the UI file stayed green; only this one went red. The user sees a momentary cue that stays lit after the key is up. Keep one hold: press H, focus `#bpm-input`, turn the keyboard off, release, and wait for the cue to stop. About 10 lines go, and about 3.5 of its 5.7 s (est.).

**2.3 An example dragged onto a cell.** `file-drag-dropped` (`src/laser_show/views/components/grid_cell.clj:72`) passes on `:path`, `:kind` and `:example-cell`. The handlers' tests are given `:example-cell`, and the two tests 05 keeps have none. *Ran* without `:example-cell`: both example tests went red, and the other 11 of the file, `grid_handlers_test`, `effects_handlers_test` and `drag_drop_cell_test` stayed green. Every drop of an example would do nothing. A payload row doesn't reach this. Both grids share the fn, so one of the two is enough: keep the cue's.

**2.4 The preview's share.** `panels/stored-size` turns px into a share, and only a UI drag of the preview calls it for one. *Ran*: with it always giving px, `panels_test` and `ui_handlers_test` stayed green. `every-edge-…` compares with `near?`, 1.5 wide, so a share compared that way always passes. The new row must compare share × width with the px. Better still, add `(panels/stored-size :main/preview 480 1200)` = 0.4 to `panel-px-test`.

**2.5 An effects cell's tooltip.** The report lists rows for `effects-label` and the Master's line. The plain list of names ("scale\nhue shift") is also only in the dropped test: `disabled-effect-cell-…` has a Reroute, which takes the other branch. *Ran*: with that branch gone, `grid_tab_test` and `grid_cell_test` stayed green. One row for a Master beside another effect covers both.

**2.6 The settle test.** *Ran*: right after `advance!` no pump runs, so `(is (zero? (ci/running-pumps)))` there passes today. With `caught-up?` broken, that check was the only failure in the whole file; the test as it is would have passed. Its 2 s in CI is not its own: it waits for a pump an earlier test left. `release-keeps-showing-the-dragged-value-test` can leave one, so shorten `settle-ns` there too.

**2.7 Fewer panels.** What goes is each panel's own `:panel` and `:side`. A wrong one shows as soon as the tab is opened, and the drag is the shared component's. The gain is 2 lines and about 3 s; keeping them would be fine too.

## 3. Corrected totals

| | Reports | Confirmed |
|---|---|---|
| Whole tests, 05 | 28 | **26** |
| Net lines, 05 | 481 | **about 454** |
| CI seconds, 05 without F6 | 113 | **about 106** |
| 05 F6 | 20 est. | about 14 est. (grid, not checked) and about 8 (canvas) |
| 03 F1 | 16 lines, 26.6 s est. (its parts, added up) | the same |

Together about **470 lines** and **132 s**, plus F6. The 05 seconds are from `ci-times/`, which I added up again; parts of tests, and 03's, are estimates.

## 4. Cuts on a light path, for the owner

- **Going dark (05 F1):** the six tests above. Four can go as they are. `blackout-stays-dark-…` and `escape-during-a-learn-…` only after their rows.
- **A cue that must stop with its key (05 F2):** `existing-holds-release-…` (shrink, not drop), `releasing-a-rebound-key-…`, `bound-key-holds-and-releases-a-vibe-role-test`, `repeated-press-emits-one-trigger-test`.
- **The Master (05 F7):** the first part of `a-click-never-switches-the-master-off-test`; `a-click-leaves-the-master-on-test` holds it.

None is in AGENTS.md § Safety Stage.
