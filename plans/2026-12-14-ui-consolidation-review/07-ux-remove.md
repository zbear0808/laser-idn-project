# 07 · UX: what to simplify or remove, and the code it frees

**Status:** Review (2026-12-14)   **At:** 4e9fd7bd (branch ui-consolidation-review/review)   **Prefix:** U
**Screens:** the fresh headless gallery, `debug-output/ui-gallery/` (40 of 40 screens, index.md written; log `/tmp/ui-gallery-ucr.log`). Paths are under `src/laser_show/` unless they start with `test/` or `plans/`.

## 1. Summary

The app has three UX duplications that cost real code: the **Zone Groups tab** re-draws what the Projectors strip's group matrix already edits (a TestFX test, `both-tabs-show-the-same-membership-test`, exists only to keep the two in step); **learning the five vibe controls and two faders** lives on the Vibes tab, though Perform's pads already learn by right-click; and the **Step Grid window** repeats the Zone Pattern window's Rate, Offset, Step on, Restart on, Moves and Follows-pads rows. Smaller ones: a cue item's target is set two ways (the field and a right-click submenu), a timeline track's three ways, and Ableton Link is turned on in three steps (Connect Carabiner → Enable Link → Sync BPM), on both the Settings card and the toolbar button. Doing U-1, U-4, U-5, U-6, U-7 and U-9 removes about **870 src lines** (counted by reading each function's span, below), plus about 100 more if the owner picks U-2 and U-3. All of them remove or move something the user can see, so each is an owner question (§5). Of the six 2026-12-12 simple-ux questions, only U3 (dev-only debug items) has landed.

### Status of earlier findings in this scope (at HEAD)

| Earlier finding | Status | Evidence |
|---|---|---|
| simple-ux S2 / U1: Zone Groups overlaps Projectors | **still open** | `views/root.clj:63` tab still registered; `tab-zones-lasers.png` opens with nothing selected, "Select a group…" twice (`views/tabs/zones.clj:201`, `:354`); `zone-group-ui :selected-group` default nil (`state/domains.clj:335`) |
| simple-ux U2: Go Live beside ▶ | still open | `views/toolbar.clj:323` "Stream" at the far right |
| simple-ux U3: debug items dev-only | **fixed** | `views/components/title_bar.clj:208` `(when (fx/sub-ctx context subs/dev-mode?)`; `menu-help.png` shows four items |
| simple-ux U4: button rule | partly | group, projector, show and rig deletes pass `:danger? true` (`events/handlers/zone_groups.clj:182`, `projector.clj:542`, `shows.clj:340`, `rig.clj:271`); removing a grid cue still shows a green "OK" (`dialog-confirm.png`) |
| simple-ux U5: vibe learning to Perform | still open | `views/tabs/vibes.clj:366` mounts `vibe-controls/controls-panel` |
| simple-ux U6: fold Step Grid into the pattern editor | still open | `views/dialogs/step_grid_editor.clj` (125 lines) |
| simple-ux "two Target: controls in the cue editor" | still open | `dialog-cue-chain-editor.png`: "Target:" above the preset and in the footer |
| simple-ux "Settings turns things on five ways" | still open | U-8 below |
| consolidation 01-views F3 rows (`vibe_controls` `control-row` ≈ `fader-row`) | still open | `views/components/vibe_controls.clj:46`, `:97`; **moot if U-4 lands** |
| halve Q02-9 (step grid), Q02-10 (chain groups), Q02-8 (OSC/gamepad) | unanswered owner questions | not repeated here; U-5 assumes Q02-9 (c) keep both |

## 2. Findings

### U-1 · The Zone Groups tab duplicates the Projectors strip's group matrix · High · *Read*, gallery

**Verify (verify-b):** confirmed, ≈420. Also moves: custom group description, kind label, each laser's own group; missed sub `ref-reach`; six more tests (setup_dialogs :153 :183 :250 :263, rig_report :162, rig_strip :307).
- **Where:** `views/tabs/zones.clj:1-418` (the whole tab), registered at `views/root.clj:39,63`. The matrix that already edits the same membership: `views/components/group_matrix.clj:78-159` (cells with the same `cell-event` as the tab's `member-event`, `zones.clj:125-131` vs `group_matrix.clj:78-84`, line for line), and "+ Group" at `group_matrix.clj:151-159` beside the tab's "+" (`zones.clj:75-81`), both `{:event/type :zone-groups/add}`. A matrix row name *sends you to* the tab (`group_matrix.clj:114` `:zone-groups/show`), and the tab's members panel sends you back ("Projectors tab", `zones.clj:232-241`).
- **Problem:** two editors for one fact. `test/laser_show/ui_test/zone_groups_tab_test.clj:107` `both-tabs-show-the-same-membership-test` exists to check they agree. The tab opens ~75 % empty (`tab-zones-lasers.png`).
- **What only the tab has, and where it goes instead:**
  - The show's default target chip (`zones.clj:374-385`, id `target-chip-show`) → the Projectors header, or the Grid header beside the column targets, which inherit from it (`target_control.clj:162-187` already reads `routing-subs/default-target`). About 13 lines move.
  - Edit… / Delete… for your own groups (`zones.clj:330-349`) → a context menu on the matrix row name (`group_matrix.clj:106-122`), about 20 new lines.
  - The "why is this laser in Left" sentence `group-explanation` (`zones.clj:92-124`, kept) and `crowd-text` (`:277-282`) → the row name's tooltip (`group_matrix.clj:120`, where a fixed "Automatic: follows the order of the cards" sits now).
  - "Used by 3 cues and 1 show" (`cue-usage-text`, `zones.clj:260-272`) → nothing: the delete confirmation already counts the users (`events/handlers/zone_groups.clj:171-176` `uses-text`).
  - Virtual projectors' membership (`zones.clj:175-192`, `:242-247`) → see U-11.
- **Delete:** `zones.clj` less the kept 33+6 lines and the 13 that move (≈366); subs used only by the tab: `subs/routing.clj:16-25` (`virtual-projectors-list`, `selected-zone-group-id`), `:101-121` (`draw-refs`, `cue-ref-sets`, `show-ref-sets`, `ref-usage`), `:278-310` (`zone-groups-tab-list`, `selected-target-group`, `group-members`) ≈ 64; `zone-group-ui` (`state/domains.clj:331-336`) and its persistence line (`state/persistent.clj:225`); `:zone-groups/select` and `:zone-groups/show` (`events/handlers/zone_groups.clj:18-29`), with `handle-choose-lasers` (`events/handlers/rig.clj:182-188`) switching to `:projectors` instead.
- **Lines saved:** ≈366 + 64 + 20 − 33 new ≈ **415** src.
- **Tests that change:** delete `test/laser_show/ui_test/zone_groups_tab_test.clj` (158; re-point ~3 of its 6 tests — locked rows, Crowd Scanning built in, custom toggles — at `#rig-cell-*`); `zones_test.clj:279` `show-default-chip-on-the-zones-tab-test` and `zones_desc_test.clj:79` move with the chip; `views/tabs/zones_test.clj` (39) moves to `group_matrix` tests; `main_window_test.clj:39` tab list; `setup_dialogs_test.clj:260` clicks `#zones-tab` then `#zone-groups-add-button` (use `#rig-add-group-button`); `subs/routing_test.clj` (14 refs to the deleted subs); `dev/laser_show/ui_gallery.clj` `tab-zones*`. `[:ui :active-tab]` loses `:zones` (`state/domains.clj:131` doc).
- **Needs:** 05 (tabs/chrome) owns the tab bar and its order (simple-ux U1's "Lasers" rename); 02 if the matrix becomes a shared grid component.

### U-2 · The laser panel's Graphics / Scans the audience / Exclude from All boxes repeat three matrix rows · Med · *Read*, gallery
- **Where:** `views/tabs/projectors.clj:234-295` (`projector-rig-settings`: `projector-tag-graphics`, `projector-tag-crowd-scanning`, `projector-exclude-from-all`) vs the matrix rows Graphics, Crowd Scanning and All (`group_matrix.clj:78-84`). Since safe-by-default P5 they are literally one switch (tooltips say "The same box as its Graphics row under the cards").
- **Problem:** with a laser selected, the panel covers the matrix (`tab-projectors.png`), which is why the boxes were copied into it. Custom groups are *not* copied, so a selected laser's own groups can't be seen (simple-ux S2).
- **Fix, one of two (owner):** (a) keep the matrix as the one place, delete the three boxes (keep the identity line and the audience-in-All warning, `:251-288`): ≈ **40** lines; (b) put *every* group as a checkbox in the panel and hide the matrix while a laser is selected: +~25, −0. (a) is less code and one place; (b) is what simple-ux proposed. U-3 decides whether the matrix stays visible.
- **Tests:** `projectors_layout_test.clj`, `rig_check` events at `routing/rig_check.clj:71,83` (they dispatch the toggle, not the box: unaffected), any test clicking `#projector-tag-*` / `#projector-exclude-from-all` (grep before the change).

### U-3 · The Projectors split pane and its remembered divider exist only because the panel covers the strip · Low · *Read*
- **Where:** `views/tabs/projectors.clj:635-681` (`inspector-room`, `default-divider`, `moved?`, `follow-default-divider!` with three JavaFX listeners and a `Platform/runLater`, `remember-divider`), `:705-718`; `:rig/set-divider` (`events/handlers/rig.clj:71,301`); `[:rig-ui :divider]` (`state/domains.clj:363`), saved in settings (`test/laser_show/state/settings_file_test.clj`).
- **Fix:** strip and panel in one vertical scroll pane (cards, matrix, then the selected laser's sections), no divider. ≈ **55** lines, and the only listener code in the tab goes.
- **Risk:** the divider is saved per session on purpose; `projectors_layout_test.clj` (9 refs), `rig_handlers_test.clj` (6), `ui_handlers_test.clj` (1). Owner question Q-U3.

### U-4 · Learning the five controls and two faders is on the Vibes tab; Perform's pads already learn · High · *Read*, gallery

**Verify (verify-b):** confirmed, ≈85 (75 view + 12 dead CSS). `learn-menu-items` needs a `:capture` arg; meters don't show a fader's bindings; `vibes_test.clj:65` also breaks.
- **Where:** `views/components/vibe_controls.clj:1-151`, mounted at `views/tabs/vibes.clj:366`; Perform's pads learn by right-click already (`views/components/vibe_pads.clj:78-79` `trigger-bank/learn-menu-items`; `tab-perform.png` prints "Right-click to learn a control" on each). The meters (`views/components/slider_meters.clj`) have no learn menu.
- **Fix:** delete `learn-row`, `control-row`, `fader-row` (`vibe_controls.clj:15-58`, `:97-112`); give the Intensity and Morph meters the same `learn-menu-items` context menu the pads use (~12 lines, `{:type :macro :slot slot}` `:capture :continuous`); move "Learn all" (`:63-95`) and the two fader buttons (`:114-138`) to Perform's header or status line. Vibes keeps the vibe list, editor and checklist (its "Learn the five controls" step links to Perform).
- **Lines saved:** ≈ **70** net (151 − ~65 moved − 12 new − the panel wrapper). Also retires consolidation F3's rows item.
- **Tests:** `test/laser_show/ui_test/vibes_test.clj` (28 refs to `vibe-control-*`, `vibe-learn-all`, `vibe-wizard-*`, `vibe-add-*`): `learn-all-binds-five-roles-in-order-test` (:162), `old-learn-callback-cannot-disarm-next-step-test` (:192), `learn-a-fader-binds-a-slot-test` (:256), `fader-buttons-add-the-master-and-a-morph-test` (:303) move to a Perform test; ids can stay.
- **Needs:** 02 (banks/pads) if the meters become a `switch-pad` variant.

### U-5 · The Step Grid window repeats the Zone Pattern window · Med · *Read*, gallery
- **Where:** `views/dialogs/step_grid_editor.clj:1-125`; its toolbar repeats the pattern's own controls through the same `zone-pattern-editor/control` (`views/components/step_grid.clj:383-393`: `:rate`, `:step-on`, `:offset`, `:restart-on`) and `moves-and-pads` (`:409-431`) repeats Moves and Follows-pads; the pattern window shows the same rows plus a mini grid and "Edit grid…" (`dialog-zone-pattern-editor.png`, `views/components/zone_pattern_editor.clj:251-303`).
- **Fix:** draw `step-grid-view/grid-view` and the Steps/Start-from/Copy/Paste/Clear row inline where the mini grid is, when the style is Steps, at `:size :full`; delete the dialog, the repeated rows, the `:step-grid-editor` dialog entry (`views/root.clj:22,175`, `state/domains.clj:154`, `events/handlers/ui.clj:45`) and the mini-grid "Edit grid…" row. The paint undo session (`editor-id`, `events/handlers/step_grid.clj:19,253`) moves to the pattern window's.
- **Lines saved:** ≈ 125 + 9 + 23 + ~20 mini grid − ~25 new ≈ **150**.
- **Risk:** L. `test/laser_show/ui_test/step_grid_test.clj` (583 lines, opens the window), `dialogs_test.clj`, `show_lock_test.clj`, `step_grid_handlers_test.clj` (editor-id), `views/step_grid_desc_test.clj`, `views/dialogs/zone_pattern_editor_test.clj`. The grid opens today from three places (a cue's Pattern chip, the pattern window, an effects cell): each opens the pattern window instead. 03 (parameter/visual editors) owns `effect-parameter-editor`, which hosts the pattern params.

### U-6 · A target is set in more places than its level needs · Med · *Read*
- **Cue item:** the selected item's `target-field` (`views/dialogs/cue_chain_editor.clj:115-126`, id `target-chip-item`) and a right-click "Target ▸" submenu on every row (`:84-111`, hooked at `:240`), the row's only context-menu item. Delete the submenu: **29** lines. Tests: `zones_test.clj:91` `a-rows-own-target-menu-sets-its-item-test`, `:110` `a-target-choice-behind-a-reorder-sets-its-own-item-test` (a stale-closure pin: re-point it at the field after a reorder).
- **Timeline track:** the header chip (`timeline/header.clj:177-188`, `timeline-track-target-N`), the header's right-click target items (`:34-41`, used at `:127`), and the inspector's `target-chip-track` (`timeline/inspector.clj:206-215`). Delete the right-click items: **~10** lines. Test: `zones_test.clj:160` `timeline-chip-and-inspector-set-targets-test` keeps passing (it uses the chip and the inspector).
- **Not proposed:** cutting a level (show → column → cue → item; track → clip; `routing/targets.clj:1-6`). That changes routing, not the UI; it's a domain question, and the shared `target-control` (`views/components/target_control.clj`) already keeps the UI copies cheap. The label clash ("Target:" twice in the cue editor) is wording: "This shape draws on" / "Whole cue draws on".

### U-7 · Ableton Link is three switches, twice · Med · *Read*, gallery
- **Where:** Settings card `views/components/link_settings.clj:110-180` (Enable/Disable Link in the header, Connect Carabiner in `dual-status-row` `:11-67`, Sync BPM, Align beats, Auto-connect, Latency); toolbar `views/toolbar.clj:231-262` `link-button` is a three-state machine over the same steps (connect → enable → toggle BPM sync).
- **Fix:** one "Sync with Ableton Link" switch: on = connect Carabiner, enable Link, follow BPM and align beats, and remembered for the next start (Auto-connect becomes "it was on when you quit"); the status row shows one dot and "3 peers · 124.0 BPM"; Latency stays under Advanced. The toolbar button toggles that same switch.
- **Lines saved:** ≈ **80** in `link_settings.clj` (the Carabiner row, the header button, three `setting-row`s) and ≈ 10 in `link-button`. Needs one handler that runs the three steps (events side, not counted).
- **Tests:** `test/laser_show/ui_test/toolbar_test.clj` (44 refs to `link-sync-btn`, `carabiner-*`, `link-sync-bpm`, `link-align-beats`), `test/laser_show/views/components/link_settings_test.clj` (4).
- **Needs:** 01 (settings & forms) owns the card shape.

### U-8 · Settings turns a card on five different ways · Med · *Read*
- **Where:** a header button (`link_settings.clj:118-123` "Enable Link"), a checkbox named "Connect" (`djlink_settings.clj:114-116`), a checkbox named "Enabled" plus a Connect/Disconnect button (`midi_settings.clj:30,62-64`), a Start/Stop Server button (`osc_settings.clj:85`), "Enable keyboard controls" / "Enable gamepad input" checkboxes (`keyboard_settings.clj:39-41`, `gamepad_settings.clj:20-22`), "Follow MIDI Clock" (`midi_clock_settings.clj:71-75`).
- **Fix:** `settings-card/card` (`views/components/settings_card.clj:5`) grows one optional `:switch {:id :on? :event :status}` drawn in its header (a status dot plus one toggle), and every card uses it. 01 sizes the lines; the UX rule is "one switch, in the header, worded 'On'".
- **Tests:** each card's ids; 01 lists them.

### U-9 · New / Edit Zone Group is a dialog for a name, a colour and a description · Low · *Read*, gallery
- **Where:** `views/dialogs/zone_group_editor.clj:1-158` (Name, Description, a colour grid plus a Hex field), its state at `state/domains.clj:160`, opened by both "+" buttons.
- **Fix (after U-1):** "+ Group" adds "Group N" with the next free colour and starts an inline rename on its matrix row (`views/components/inline_edit.clj` exists); the row's context menu (U-1) holds Rename, Colour ▸ (the swatches), Delete…. The description is dropped, or kept as the tooltip. ≈ **100** lines (158 − ~50 inline) plus the dialog's handlers (`:zone-groups/set-editor-color`, `save-edit`).
- **Tests:** `setup_dialogs_test.clj:258` `zone-group-editor-uses-theme-classes-test`, `dialog-zone-group-editor.png` in the gallery; the create/save handler tests.

### U-10 · The toolbar's global "Trigger: Default" override on the main path · Low · *Read*, gallery
- **Where:** `views/toolbar.clj:137-155`; each cue has its own Trigger in the cue editor's footer (`cue_chain_editor.clj` via `common/trigger-mode-dropdown`). "Default" means "each cue's own" (simple-ux).
- **Fix:** move the override into the Transport menu as "Pad mode ▸ Per cue / Toggle / Restart", with a chip in the toolbar only while it isn't Per cue. ~0 lines net; a calmer toolbar. Tests: `toolbar_test.clj` (3 refs to `trigger-mode-selector`).

### U-11 · Virtual projectors have a membership UI but no way to make one · Low · *Read*
- **Where:** `zones.clj:175-192` (`vp-item`), `:242-247` ("Virtual projectors (not sent to any laser yet)"), `subs/routing.clj:308-310`, `:projectors/vp-toggle-zone-group` (`events/handlers/projector.clj:516-519,751`). Nothing in `src/` creates a virtual projector: they only arrive in a rig file (`state/history.clj:319`, `state/rig_file.clj`).
- **Fix:** goes with U-1 (counted there). Whether virtual projectors stay as a data feature is an owner question (Q-U6); deleting the domain is out of this review's scope.

### U-12 · A two-item calibration list carries the full six-button list toolbar · Low · *Read*, gallery
- **Where:** `views/tabs/projectors.clj:433-444` uses `list-view/list-editor` with its header, hint and New/Group/Copy/Cut/Paste/Delete rows (`views/components/list.clj:486-519`); `tab-projectors.png`.
- **Fix:** the list's clipboard and delete actions move to a built-in row context menu, and its toolbar becomes "+ Add" and Group (simple-ux S5's list finding). That is 02's component; here it's the UX ask. `list-editor` already has `:compact?` (`list.clj:573`), but compact leaves Delete to the keyboard only, so don't switch until the menu exists.
- **Tests:** 02 lists them (`cue_chain_list_test.clj` 16 refs to the toolbar ids, `clipboard_test.clj` 9, `setup_dialogs_test.clj` 4, `projectors_layout_test.clj` 3).

### U-13 · Quantize Settings is a window for four controls the Quantize menu could hold · Low · *Read*
- **Where:** `views/dialogs/quantize_settings.clj:1-114`; the menu that opens it is at `timeline/toolbar.clj:165-189` and already holds radio items for the record quantize.
- **Fix:** grid as radio items, Start and End as check items, Amount as a `custom-menu-item` slider. ≈ 60 lines. 04 (timeline) owns it.

## 3. Proposed work

**Quick wins (S, no surface removed):**
1. U-6 item and track right-click target menus: delete `cue_chain_editor.clj:84-111,240` and `header.clj:34-41,127`; re-point the two `zones_test` tests. S, low risk.
2. Zone Groups tab selects All on open (simple-ux): `state/domains.clj:335` default `:all`. One line; worth it only if U-1 is refused.
3. Grid cue removal's confirm passes `:danger? true` with a named button (the handler that opens it; simple-ux U4). S.

**Medium refactors:**
4. U-4 vibe learning to Perform (M): meters' learn menu, Learn all and the fader buttons on Perform, delete `vibe_controls.clj`; move the four `vibes_test` tests.
5. U-7 one Link switch (M): one handler, the card and the toolbar button over it; then U-8 across the other cards with 01.
6. U-2 (a) and U-3 (M): one scroll pane on Projectors, the three duplicate boxes gone.

**Larger efforts:**
7. U-1 + U-9 + U-11 (L): move the default-target chip, add the matrix row's menu (Rename, Colour, Edit, Delete), the tooltips from `group-explanation`, delete the tab, its subs and `zone-group-ui`; then the inline group create. Steps: chip and menu first (both tabs work), then delete the tab and its tests, then the dialog.
8. U-5 (L): inline step grid in the pattern window, then delete the window and its dialog plumbing; rewrite `step_grid_test.clj`'s opening steps.

## 4. Order and dependencies on the other perspectives

- **05 tabs/dialogs/chrome:** owns the tab bar; U-1 removes a tab and the Lasers rename and tab order (simple-ux U1) go with it. U-9 and U-13 remove dialogs from 05's `dialog-registry` (`views/root.clj:166-183`).
- **02 lists/banks/grids:** U-12 needs the list's built-in context menu first. U-4's meter learn menu should reuse whatever pad/bank shape 02 proposes. U-1 touches `group_matrix.clj`, which 02 may fold into a shared grid.
- **01 settings & forms:** U-7 and U-8 share the card header switch; 01 builds `settings-card`'s `:switch`, then U-7 uses it.
- **03 parameter & visual editors:** U-5 puts the step grid inside `effect-parameter-editor`'s pattern params at `:size :full`.
- **04 timeline & shows:** U-6's track menu and U-13 are in its files.
- **06 CSS & subs:** U-1 deletes ~64 lines of `subs/routing.clj`; tell 06 so it doesn't refactor them first. `css/zones.clj` is *not* the tab's CSS (it styles target chips, pattern pads and the step grid) and stays.
- Order: U-6 any time; 01's card switch before U-7/U-8; U-1 before U-9 and U-2/U-3; U-5 after 03 settles the parameter editor.

## 5. Owner questions

| # | Question | Options | ★ | Saves |
|---|---|---|---|---|
| Q-U1 | Remove the **Zone Groups tab**, its parts moving onto the Projectors strip (default-target chip in the header, a row menu for your groups, explanations as tooltips)? (= simple-ux U1 A) | A remove; B keep and select All by default; C as today | ★ A: one place to see and change a laser's groups | ≈415 src, a 158-line UI test file |
| Q-U2 | Where does a selected laser's group membership show? | A the matrix only, the panel's three boxes go (U-2a); B every group as a box in the panel, the matrix hidden while a laser is selected | ★ A, with Q-U3 A, so the matrix stays visible | ≈40 |
| Q-U3 | Replace the Projectors divider with one scrolling page (cards, groups, then the laser's settings)? | A one page, no divider; B keep the remembered divider | ★ A | ≈55, the tab's only listeners |
| Q-U4 | Move learning the five controls and two faders from Vibes to Perform? (= simple-ux U5) | A move; B keep both; C as today | ★ A | ≈70 |
| Q-U5 | Fold the Step Grid window into the Zone Pattern window? (= simple-ux U6) | A one window; B keep both, each setting in one only | ★ A | ≈150 |
| Q-U6 | Virtual projectors: nothing in the app makes one, but the Zone Groups tab shows their membership. | A drop their UI with the tab (the data stays); B add a way to make them | ★ A | in Q-U1 |
| Q-U7 | One "Sync with Ableton Link" switch for connect, enable, BPM and beats, remembered across starts? | A one switch (Latency stays); B keep the separate options under Advanced; C as today | ★ A | ≈90 |
| Q-U8 | Drop the right-click Target menus where a field already sets the same target (a cue item's row, a timeline track's header)? | A drop; B keep | ★ A | ≈39 |
| Q-U9 | New zone group inline (a named row you rename, a colour menu), no dialog, no description? | A inline; B keep the dialog | ★ A, after Q-U1 A | ≈100 |
| Q-U10 | Move the toolbar's global "Trigger" override into the Transport menu? | A menu, with a toolbar chip only while it overrides; B as today | ★ A | ~0, a calmer toolbar |

Reply all ★, or name the ids you'd change.
