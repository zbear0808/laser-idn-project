# 05: older UI tests, files a to l

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

## 1. Summary

- **Read in full:** all 31 files, `addons_settings_test` to `learn_controls_test` (7,477 lines, with the two helper files), and the lower tests named below. By name only: nothing in the area. The new tests in `added.txt` I read but don't judge.
- **Cost now:** 774 s of CI a push, summed over Linux, Windows and macOS.
- **Could go:** 34 whole tests and parts of 6 more, about **580 lines net** and **about 140 s** (18 %). Two more changes save about 20 s without losing a check (F6). A tag question for the owner is worth up to about 55 s of macOS (F15); neither is in the totals.
- **Main point:** most of the cuts are one pattern. A handler, decision table or contract test holds the rule row by row, and TestFX plays the same rows again. `events/dark_contract_test.clj`, `input/keyboard_test.clj` and the drop handlers each have a second copy here.
- **Broken:** two tests don't check what their names say (§ 3).

*Ran*: I broke `src/` in a scratch copy and the lower test that stays went red. No UI test was run, so for each UI test that goes, that it catches the same break is from reading. *Read*: reading only. Seconds are from `ci-times/`; "est." marks a guess for part of a test.

## 2. Findings, largest first

| # | What | Lines | Seconds | Verdict | Proof | Severity |
|---|---|---|---|---|---|---|
| F1 | E-STOP, BLACKOUT, Stop and Escape rows played again | 97 | 20.5 | drop 6 | Ran | High |
| F2 | Keyboard decision rows played again | 72 | 18.3 | drop 6 | Ran | High |
| F3 | Add-ons folder button and empty folder | 46 | 16.4 | drop 2, shrink 1 | Ran, part Read | High (time) |
| F4 | One file drop per file kind | 47 | 15.8 | drop 4 | Ran | High |
| F5 | The grid's divider, now one of many panels | 27 | 15.5 est. | fold | Read | High (time) |
| F6 | Slow for no reason: 32 cells measured, 2 s settle | 0 | 20 est., not in totals | shrink | Read | High (time) |
| F7 | Grid cell clicks and looks | 44 | 11 est. | drop 1, shrink 2 | Ran, part Read | Med |
| F8 | Clipboard: cut's undo step, the copied text | 28 | 11 est. | drop 2, shrink 1 | Ran, part Read | Med |
| F9 | List: right-click and stale-cell near-copies | 63 | 8.4 | drop 3 | Ran for one | Med |
| F10 | Scan: warning notice, not found | 34 | 5.1 | drop 2 | Ran | Med |
| F11 | Effect cards measured twice | 13 | 4.7 | drop 1 | Read | Med |
| F12 | Menu and button texts | 53 | 4.4 | drop 2, shrink 1 | Ran, part Read | Med |
| F13 | CDJ deck rows checked only through TestFX | 22 net | 4 est. | convert | Read | Med |
| F14 | JavaFX's own filter order; Decimate's sentence | 37 | 3.7 | drop 2 | Ran for one | Med |
| F15 | `^:os-specific` on tests the OS can't change | 0 | up to 55, not in totals | owner's choice | Read | Med |

**F1. `dark_controls_test.clj`.** `dark_contract_test.clj` has a row for each rule, run through the real pipeline and the toolbar's and menu's own descriptions.

| Drop | Lines | Seconds | Stays | Break that turned it red |
|---|---|---|---|---|
| `:156` `escape-turns-estop-on-test` | 18 | 6.4 | `r04-escape-test`; the key itself in `keyboard_trigger_test.clj:138` `escape-always-stops-test` | Escape's menu item sends Stop |
| `:175` `escape-during-a-learn-only-cancels-it-test` | 19 | 4.8 | `r05`, `decide-table-test`; `keyboard_trigger_test.clj:218` `escape-cancels-learn-test`, the same steps | Escape ignored during a learn |
| `:143` `focus-loss-during-the-hold-never-clears-test` | 12 | 3.1 | `r18` (Read), `window-focus-lost-releases-pad-holds-only-test` | focus loss releases only input holds |
| `:101` `blackout-stays-dark-until-something-starts-test` | 16 | 2.8 | `r20`, `r07` (second press, Read) | a start after BLACKOUT lets the held cues go |
| `:29` `start-after-stop-plays-alone-test` | 16 | 1.9 | `r03`; the held look in `grid_test.clj:82` | a start keeps the held cues |
| `:46` `grid-click-during-estop-waits-held-test` | 16 | 1.5 | `r08`, `r09` | both E-STOP guards removed; the refused Play's notice removed |

Both Escape tests that stay are also `^:os-specific`. The two "on every tab" tests and `toolbar-estop-hold-clears-it-test` stay: they press the real buttons. None of these is in AGENTS.md § Safety Stage, but they are about going dark, so the owner should see this group by name.

**F2. `keyboard_trigger_test.clj`.** `views/key_triggers.clj` hands every decision to `keyboard/decide`, whose table has these rows.

| Drop | Lines | Seconds | Stays |
|---|---|---|---|
| `:343` `existing-holds-release-after-context-changes-test` | 21 | 5.7 | `decide-table-test`, "ownership lasts until key-up": text field, Alt and disabled in one row. *Ran*: a release with Alt held passes through |
| `:153` `repeated-press-emits-one-trigger-test` | 16 | 3.3 | the `:held?` row (*Ran*), and `a-repeated-press-while-held-keeps-the-first-activation-test`; `:193` fires a real repeat |
| `:90` `releasing-a-rebound-key-stops-only-its-original-cue-test` | 12 | 2.5 | `a-release-after-rebinding-or-clearing-ends-what-its-press-played-test`, for a key, a note, OSC and a gamepad. *Ran*: the release uses the current binding |
| `:103` `bound-key-holds-and-releases-a-vibe-role-test` | 8 | 2.4 | `:170` `focus-loss-releases-held-keys-test` holds HIT by the same key; `vibe-action-maps-press-and-release-test`. *Read* |
| `:77` `bound-key-triggers-its-cue-test` | 5 | 2.2 | `:83` `momentary-binding-releases-on-key-up-test`, the same with a release. *Read* |
| `:232` `learn-captures-unbound-space-instead-of-play-test` | 10 | 2.2 | the table's `:learning :press` row, `:193` for a real learn, `:120` for a key taken before Play. *Read* |

**F3. `addons_settings_test.clj`.**
- `:172` `open-folder-button-test` (18 lines, 9.5 s): drop. `open-folder-runs-effect-test` and `core_test`'s two `open-folder-falls-back-*` tests hold the effect, the opener and the notice. *Ran*: a wrong path, and a notice without the path. Lost: that the button sends `:addons/open-folder`.
- `:120` `empty-addons-folder-test` (20, 6.9 s): drop. Six of its lines are labels. `folder-is-created-on-first-load-test` and `isolated-sets-temp-folders-then-clears-them-test` hold the rest, and `:141` still waits for `#addons-empty`. *Read.* Lost: that `start-test!` without a folder never shows the real one.
- `:83` `lists-loaded-failed-and-skipped-addons-test`: shrink by 8 lines (111 to 118): a hint's text, "no trust or security note" (never built), and the stop and restart, which `unload-all-unregisters-and-closes-test` holds. Its rows are `addon-rows-test`'s. *Read.*

**F4. `file_browser_test.clj`.** Drop `:75` .ild (10), `:86` .svg (16), `:135` example cue (12), `:209` example effect (12). All drops go through one `file-drag-dropped`, and each test builds the drag's content by hand, so the row's own drag isn't tested. Stay: `:56` and `:168`, a cue and an effect file, and the handlers' tests per kind. *Ran*: with `:svg`, `:example-cue` and `:example-effect` removed from the handlers, `svg-drop-loads-a-clip-test`, `drop-example-cue-copies-it-undoably-test` and `drop-example-effect-copies-it-off-test` went red. The examples' listings are `browser-lists-each-examples-cues-test` and `-each-effect-bank-test`. Before the cut, add a row per kind for `dd/file-payload?` and `dd/effect-file-payload?` to `drag_drop_cell_test.clj` (about 3 lines): no unit test reads them.

**F5. `grid_test.clj:362` `split-position-is-remembered-test`** (26 lines and 7 of helpers, 18.2 s). `659ae6b7f` replaced the grid's own divider with the shared side panel, and `resizable_panels_test/every-edge-drags-stays-and-resets-test` drags, leaves the tab and comes back for five panels. The preview isn't among them and is the only one of these stored as a share of the width. Fold: add `:main/preview` there (about 6 lines, since the default is a fraction), then drop this one. `panel-px-test` and `panel-size-is-this-machines-setting-test` hold the share and "not an edit". *Read.* That test is new, so check agent A's verdict on it first.

**F6. Time only.**
- `grid_test.clj:321` `at-window-size` measures all 32 cells, each with three lookups that flush the FX thread. `cells-grow-with-the-window-test` (24.3 s, the slowest test in the area) does it twice. The cells are one grid, so the corners A1 and H4 say the same. About 14 s est.
- `canvas_interaction_test.clj:340` and `:466` (4.7 and 5.2 s) end by waiting out the 2 s settle timeout. `a-long-drag-keeps-its-gesture-open-test` already shortens `keep-open-ns` with `with-redefs-fn`; do the same with `settle-ns`. About 6 s est.

**F7. `grid_test.clj` clicks and looks.**
- `:892` `double-click-on-a-filled-cell-is-one-click-test` (8.2 s): keep the first cue and the empty cell, drop the playing cue and the effects cell (11 lines, about 4.5 s). `click-action-test` has the table. *Ran*: the second click counts.
- `:945` `a-click-never-switches-the-master-off-test` (5.7 s): drop its first part (7 lines, about 3 s). `a-click-leaves-the-master-on-test` holds it. *Ran*: a click switches the Master off. Keep the Active box: nothing else clicks it.
- `:114` `effects-cell-on-and-off-look-different-test` (32 lines, 3.7 s): drop. `css/grid_cells.clj` has no rule for effects cells alone; `:59` and `:69` check the same classes on a cue cell. *Read.* First add rows for `effects-label` ("scale +1", "Groups only") and the Master's tooltip line to `grid_tab_test.clj` (about 6 lines): TestFX is their only test.

**F8. `clipboard_test.clj`.**
- `:400` `cut-is-one-undo-step-test` (15, 4.1 s): drop. `cut-selected-is-one-undo-step-test` checks the same five things. *Ran*: another undo label.
- `:68` `copy-puts-edn-on-the-system-clipboard-test` (9, 4.0 s): drop. `:379` compares the slot with the OS text after a Cut, `:133` after ⌘C, and `system-text-round-trip-test` has "one line of EDN". *Read.*
- `:101` `copy-and-paste-do-not-hold-up-other-events-test` (11.0 s): drop its third part (4 lines, about 3 s: it blocks the FX thread for 1 s on each OS). That paste never reads the OS clipboard, which `paste-with-a-clip-reads-only-the-slot-test` holds. *Read.*

**F9. `cue_chain_list_test.clj`.**
- `:68` `grouped-list-right-click-keeps-multi-selection` (21, and 12 of helper; 4.0 s): drop. `:249` does both cases in each platform's event order. *Ran* for the rule: `select-item-for-a-menu-test`.
- `:315` `list-keys-work-after-the-editor-reopens-test` (17, 3.0 s): drop. `:505` reopens the editor and deletes, with the same two caches. *Read.*
- `:297` `delete-acts-on-the-cell-the-editor-shows-test` (13, 1.4 s): drop. `:333` makes the same switch and sends ⌘A, Escape and a Shift-click; `:505` has Delete. *Read.*

**F10. `discovery_drivers_test.clj`.**
- `:126` `not-found-after-rescan-test` (23, 3.7 s): drop. `rig-cards-find-driver-outputs-test`, `card-status-text-test` and `rescan-keeps-driver-projector-test`. *Ran*: every card found.
- `:169` `scan-warning-notice-test` (11, 1.4 s): drop. `failing-discoverer-gives-warning-test` and `scan-warnings-show-a-notice-test`. *Ran*: the notice removed.

**F11. `compact_editors_test.clj:105` `every-visual-editor-fits-its-timeline-card-test`** (13, 4.7 s): drop. `:341` opens the same effects in the same card at the same window size, checks the editor is whole and in view, and runs on all three OSes. *Read.*

**F12. Texts.**
- `grid_test.clj:279` `empty-cell-menu-has-no-timeline-item-test` (16, and 7 of helper; 1.4 s): drop. Three of its checks say something isn't there. The greyed Paste is `accepts-strict-types-and-conversions-test`. *Ran*: a cell takes a timeline.
- `grid_test.clj:254` `cell-menus-name-the-platform-shortcut-test` (16; 3.0 s): drop. `mac-and-other-text-test` has both platforms; `grid-grows-downward-test` finds the cue items by that text. *Read.*
- `cue_chain_list_test.clj:109` `list-buttons-say-what-they-do-test`: shrink by 14 lines: the tooltips are copies of `src/`. Keep the width check, one shortcut and Collapse/Expand. *Read.*

**F13. `djlink_settings_test.clj:33`, `:65`, `:78`** (50 lines, 5.2 s). The words are `subs/input.clj`'s `deck-row`, pure, and no unit test calls `djlink-decks`. Move the rows to one table in `subs/input_test.clj` (about 18 lines). Keep one UI test of a deck appearing and going (about 10). Which show a deck drives is `deck-track-finds-its-show-test`. *Read.*

**F14.**
- `key_filter_test.clj:19` `consuming-scene-filter-precedes-menu-accelerator-test` (20, 2.9 s): drop. It installs its own filter, so it tests JavaFX. `bound-space-overrides-play-stop-test` checks it with ours. *Read.*
- `cue_load_test.clj:46` `decimate-that-keeps-the-count-is-named-test` (17, 0.8 s): drop. `cue-warnings-say-which-decimate-setting-to-change-test` has the setting (*Ran*: `:decimate` never set) and `cue-warning-text-test` both sentences.

**F15. The tag (owner's choice).** CI's macOS runs use JavaFX's headless platform too, where a hand-made drop or a plain key runs the same Java code. On a tagged test macOS takes more seconds than Linux and Windows together. Candidates after the cuts above:
- `keyboard_trigger_test`: tag only the tests that press the shortcut key, and the modal windows. About 26 s.
- Hand-made drops in `grid_test` (`:438`, `:608`, `:659`), `cue_chain_list_test` (`:376`, `:398`, `:431`, `:476`), `file_browser_test` (`:56`, `:168`) and `item_effects_test`. About 29 s.

AGENTS.md names shortcuts and drag and drop as reasons to tag, so this changes a rule. Tests with real files, menus or ⌘ keep it.

## 3. Broken or missing tests

**Broken**
1. `cue_chain_list_test.clj:90` `grouped-list-can-group-collapse-and-delete-selection` (4.1 s, three OSes): it clicks Group, then checks that Delete is enabled, which it was before the click. It never looks for a group, collapses or deletes. Assert one group holding the two items. *Read.*
2. `canvas_interaction_test.clj:400` `settling-ends-when-props-bring-the-value-test`: it waits up to 3 s for the pump to stop, and the settle timeout stops it at 2 s anyway. If the new value no longer ended the settling, it would still pass. Check `running-pumps` right after `advance!`. *Read.*

`grid_test.clj:732` `native-cell-drag-clears-on-drop-and-escape-test` (31 lines, 10 of helper) only logs a skip when headless, so CI never runs it. Keep it only if someone runs the suite in real windows.

**Missing**, each a rule only TestFX sees today: rows for `djlink-decks` (F13), for `effects-label` and the Master's tooltip (F7), and for the file drags' payload checks (F4).

## 4. Keeps that look like bloat

- `app_lifecycle_test.clj:67` direct write throws: `core_test` holds the guard, only this one that the app installs it.
- `app_lifecycle_test.clj:292` and the other restart tests: a real second app in one JVM.
- `canvas_interaction_test.clj`, 25 tests: real press, pulse and release order.
- `cue_chain_list_test.clj:249` (14.4 s): each platform's right-click order.
- `keyboard_trigger_test.clj:272`, `:282`, `:365`: three separate ways an editor claims a key.
- `clipboard_test.clj:118` a failing OS write: the only test where Cut's write throws.
- `clipboard_test.clj:432`: the fixture that puts the owner's clipboard back.
- `dark_controls_test.clj:70`, `:85`: the real toolbar on every tab.
- `grid_test.clj:59`, `:69`, `:82`: which CSS rule wins under the pointer.
- `grid_test.clj:518` LEARN and ⚡: the one learn from a cell's own menu.
- `controls_look_test.clj:56`: nine lit controls, no app needed.
- `dialogs_test.clj:171`: every registered window opens and closes.
- `cache_working_set_test.clj`: the cache size against a real render.
- `applied_value_test.clj`: what let the last review drop the show lock's UI tests.

`keyframe_visual_test.clj` (179 lines) is agent A's. It is the kind the last review deleted (`timeline_visual_test.clj`): `(is true "skipped…")` in CI.

## 5. Why they were written

| Kind | Findings | Commits | What asked for it |
|---|---|---|---|
| The same rule at a lower layer and in TestFX | F1, F2, F3, F7, F8, F10 | `0fc864f7f`, `cfb936218`, `a7a1d4346`, `5a9a41c2f`, `71ab8275e`, `cca02cbde` | AGENTS.md then: a TestFX test for every "interaction that could regress". `cca02cbde` lists a UI test and a handler test for the same Master rule |
| Once per kind or per caller | F4, F9 | `067b209c9`, `ac0a8c8e4`, `00f0f523b`, `2baf05398` | each new file kind brought its own drag test beside its handler test |
| A newer feature took over | F5, F11 | `e3d6d1b65`, then `659ae6b7f`; `99ae3ec43` | nothing: the newer commit added its test and left the old one |
| Absent things and texts | F12 | `fc0ef039b` | nothing |
| A probe kept as a test | F14 | `07cf026d1` ("confirm scene filters precede accelerators") | a question while planning, answered once |

**Since `f389dcbe6`:** every cut here is older than the new rules, so they weren't broken here. What the rules don't reach is the third row. "A commit that adds a walk, property or table deletes the examples it covers" says nothing of a feature that replaces another. I'd add: "A commit that replaces a control or adds a shared one moves the old one's test into the new test, and deletes the old."
