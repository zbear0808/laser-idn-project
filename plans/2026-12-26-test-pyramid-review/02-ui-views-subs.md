# 02: UI tests, views, subs, css, status

**Status:** Review (2026-12-26)   **Last verified against:** 1bee69153

## 1. Summary

- **Area:** 32,877 lines (`ui_test/` 22,449, `views/` 6,931, `subs/` 2,532, `status/` 517, `css/` 448), 1,135 tests. CI spends 2,267 s on it a push, summed over the OSes; 2,246 s of that is TestFX.
- **Growth since `994474552`:** +19,721 −8,351, net +11,370 lines.
- **Read:** about 12,000 lines of test bodies. That is all of `status/`, the four large `subs/` files, `timeline_editor_test.clj`, and every test named below. The rest I know only by test name, its `testing` strings, length and time, so more of the same may be in there.
- **Could go:** about **1,050 lines (3.2 %)** and **about 117 s (5 %)**. None of it is one big mistake: it is one extra layer, or one extra caller, about 45 times.
- **The main point:** most of this area's growth isn't removable by the brief's test. A typical UI test here checks real wiring. What repeats is the *second and third* UI test of a rule that a pure table already holds.

CI seconds are summed over Linux, Windows and macOS. *Ran* means I broke the src in a scratch copy and the test that stays went red.

## 2. Findings, largest first

| # | What | Lines | Seconds | Verdict | Severity |
|---|---|---|---|---|---|
| F1 | Opt-in screenshot file that asserts nothing | 148 | 0.5 | delete | Med |
| F2 | Audience marks: five sub tests and a UI test | 126 | 6 | delete four | High |
| F3 | Render-count tests at two or three layers | 120 | 0.1 | delete two, shrink one | Med |
| F4 | "It's gone" tests, and restated constants | 117 | 6 | delete | Med |
| F5 | Show lock refusals, one per screen | 94 | 10 | delete, owner's ruling needed | Med |
| F6 | Status band: the same words in four layers | 90 | 13 | delete seven UI tests | High |
| F7 | Clipboard and right-click rules through TestFX | 85 | 29 | delete three | High |
| F8 | Timeline, takes, keyboard near-copies | 85 | 22 | delete five | Med |
| F9 | Tests of test helpers | 77 | 3 | delete five | Low |
| F10 | Whole numbers and typed numbers per control | 49 | 2 | shrink | Low |
| F11 | "Queued behind a reorder", one per editor | 39 | 2 | delete two | Med |
| F12 | Undo shortcut in all eight editor windows | 24 | 22 | shrink to three | High (time) |

**F1. `ui_test/timeline_visual_test.clj` (whole file, 148 lines).** Without `LASER_SHOW_VISUAL=1` both tests are `(is true "skipped…")`, so CI mounts the app twice and checks nothing. With it they write PNGs and still assert nothing. `dev/laser_show/ui_gallery.clj:218` already takes the timeline editor. Stays: the gallery and `ui-gallery-test`. What is lost is the nine-step tour (playing, MTC, lanes): move a scene or two to the gallery if anyone uses it. The `targeted-ui-testing` skill names this file, so edit it too. *Read.*

**F2. Audience marks.** The rule lives in `vibes/library.clj` and has nine tests in `vibes/library_test.clj`. The subs only pass it the right inputs.
- Delete `subs/vibes_test.clj:584` `audience-indicators-match-full-state-for-each-role-test` (52), `:871` `vibe-audience-groups-follow-the-order-test` (14), `:935` `picker-blocks-a-cue-that-reaches-the-crowd-test` (15).
- Delete `ui_test/perform_test.clj:588` `audience-indicators-follow-the-checkbox-test` (45, 6.0 s).
- Stay: `audience-indicators-follow-routing-edits-test` (:637), `-distinguish-current-from-edited-test` (:712), `vibe-audience-subs-test` (:475), `vibe-pick-fx-blocks-audience-cells-test` (:913), and `views/tabs/perform_test.clj:62` for the badge and the pad's mark.
- *Ran*, five src changes:

| Change to `subs/vibes.clj` | Goes red among those that stay |
|---|---|
| drop `:rig` from the audience inputs | follow-routing-edits (6 failures) |
| drop the default target | follow-routing-edits (8) |
| invert the picker's allow check | follow-routing-edits, distinguish-current, `vibe-pick-cell-sub-test` |
| FLASH reads HIT's cells | all three audience sub tests that stay |
| `vibe-audience?` always false | `vibe-audience-subs-test`, `audience-badge-and-pad-mark-test` |

The first two changes left `match-full-state` (:584) green, so it didn't catch them. Its rows for steps that light no scanner are library rules (`cue-steps-reach-is-audience-test`). The UI test also checks the picker's word "audience" on screen, which no desc test does: add one line to `views/tabs/perform_test.clj` or a vibes desc test.

**F3. Render counts.**
- `views/whole_map_reads_test.clj:36` `live-views-and-their-selectors-for-unrelated-edits-test` (30, and 8 of setup): delete. Stay: `subs/routing_test.clj` `grid-content-selectors-read-only-the-cells-that-change-test` and `subs/vibes_test.clj` `vibe-meters-read-the-cues-of-the-vibe-that-plays-test`. *Ran* for the steps half: a whole-grid read in `steps-in-use?` turned the routing test red (3 failures). The meters half is *Read*.
- `views/child_context_retention_test.clj:74` `explicit-nested-and-injected-controls-test` and its `parent-child` helper (42): delete. It uses its own toy components, so no change to `src/` can fail it. It pins how cljfx caches. *Read.*
- `views/components/grid_tab_test.clj:115` `cell-wrappers-rerun-only-for-changed-indicators-test` (101): shrink by about 40. Its binding walk repeats `subs/input_test.clj:35` row for row, and its menu items repeat `trigger_bank_test.clj` `learn-menu-items-test`. Keep the selection, the learn restart and the renamed cell. *Read.*

**F4. Absent things and constants.** *Read.* 95 lines of tests and about 22 of helpers:
- **Removed or never built:** `toolbar_test.clj:23` (its desc twin `views/toolbar_test.clj:93` stays), `menu_bar_test.clj:164` and `:171` (`title_bar_help_test.clj` stays for Help), `export_test.clj:46`, `reroute_desc_test.clj:10`, `reroute_test.clj:189`, `vibes_desc_test.clj:31`.
- **Restated values:** `setup_dialogs_test.clj:428` (a subtitle's text), `status_bar_test.clj:42` (13 px and 11 px), `canvas_interaction_desc_test.clj:13` (an unset key is unset), `grid_test.clj:30` (the grid has cells; every other grid test needs them).
- `reroute_test.clj:189` guards something real: Reroute must not be offered for a cue's item. `subs_test.clj` `effect-bank-follows-published-effects-test` reads the bank by scope, and has `:item` rows but none for Reroute: add one before the cut.

**F5. Show lock refusals.** `views/applied_controls_test.clj` renders each screen and checks that every refused control is wrapped, shows the stored value and applies once unlocked. `applied_value_test.clj` checks the snap-back for each control kind. `events/show_lock_test.clj` holds the rules.
- Delete `projector_drivers_test.clj:372` (25) and `:398` (33), `zone_groups_tab_test.clj:123` (18), `reroute_test.clj:225` (18).
- Keep `rig_strip_test.clj:444` as the end-to-end one, and `:507`, `vibes_test.clj:321`, `zones_test.clj:232`, which check things past the adapter (rebinding, spelling, the open menu).
- *Ran:* unwrapping the zone member box turned `zone-groups-tab-test` red (2), and unwrapping the driver check box turned `driver-fields-test` red (1). The Reroute window has no row there, so add one first.
- **This reopens a ruling.** `9b796307a` (2026-12-08, D-4 a) chose "one refusal per feature". The question for the owner is whether one per app is enough now.

**F6. Status band.** `status/band_test.clj` has a 21-row table and a 768-case exhaustive check. `subs/status_test.clj:24` checks that state reaches it. `views/toolbar_test.clj:58` renders the streaming words, dot and tooltip. Then TestFX says them again:
- Delete `perform_test.clj:564` (23, 3.3 s), `status_band_test.clj:60`, `:66`, `:72` (25, 2.4 s), `streaming_status_test.clj:73` (10, 2.2 s), `:247` (20, 3.0 s), `:268` (12, 2.0 s).
- Keep `band-is-on-every-tab-test`, `band-names-the-failing-laser-and-opens-its-card-test`, `band-shows-show-lock-and-a-waiting-learn-test`, `band-fits-at-1280x800-test`, `toolbar-shows-streaming-n-of-m-test`. `rig_card_test.clj:305` keeps the real engine's "below its minimum".
- *Ran:* "Stream off while a cue plays" broken: `band-table-test` red (4). "Every laser fails" broken: `band-table-test` (2), the exhaustive test and `status-band-follows-state-test` red.
- Lost: the `status-band-fault`, `-off` and `-dark` style classes. One desc row per tone covers them.

**F7. Clipboard and right-click.** All three run on every OS.
- `clipboard_test.clj:383` `lists-refuse-each-others-items-test` (26, 11.5 s) and `:410` `cell-copy-pastes-into-a-list-test` (25, 7.5 s): delete. Stay: `events/list_handlers_test.clj` (`paste-refuses-another-lists-kind-test`, `paste-a-copied-cell-into-a-cue-list-test`, `paste-a-copied-effects-cell-into-an-effect-list-test`), `subs_test.clj` `can-paste-test` for the button, and `clipboard_test.clj:268` for button against shortcut. *Ran:* `can-paste?` always true turned `can-paste-test` red (6); a paste that takes any clip turned `list_handlers_test` red (11, in five tests).
- `cue_chain_list_test.clj:249` `a-right-click-selects-its-row-before-the-menu-test` (34, 10.4 s): delete. `:68` right-clicks a selected and an unselected row, and `:284` repeats both in each platform's event order. *Read.*

**F8. Near-copies.**

| Delete | Lines | Seconds | Stays |
|---|---|---|---|
| `timeline_editor_test.clj:340` loop dragged past the end | 24 | 5.5 | `every-switched-on-loop-stays-inside-its-show-test` and gesture's `preview-equals-commit-test`; the end-marker drag beside it keeps the wiring. *Ran:* 9 and 4 failures |
| `timeline_automation_test.clj:444` time commands move the Master lane | 18 | 5.6 | `timeline/region_test.clj:239`, which runs each command on the Master's points. *Read* |
| `reroute_test.clj:206` undo shortcut in the Reroute window | 18 | 6.2 | the Reroute row of F12's walk. *Read* |
| `takes_test.clj:111` take rename takes the focus | 15 | 2.3 | the track's own test: both use `rename-field` in `header.clj:168`. *Read* |
| `keyboard_trigger_test.clj:256` continuous capture isn't a key learn | 10 | 2.2 | `fader-learn-leaves-keys-alone-test` (:243), the same with another target. *Read* |

**F9. Tests of test helpers.** `testfx_test.clj:51`, `:59`, `:73`, `:96` (46) and `fixtures_test.clj:89` (31). A broken helper fails the tests that use it. Keep `holds-for-sees-a-node-that-comes-mid-window-test` and `fx-thread-exception-fails-its-own-test-test`: those two helpers would fail *silently*. *Read.*

**F10. Numbers.** `modulator_editor_test.clj:743` (21) and the second half of `:765` (28). `int-fields-store-whole-numbers-test` and the two `update-param-rounds-an-int-param-test`s (chain params, keyframes) hold the rounding. Keep the first half of `:765`: a real slider sends fractions. *Read.* The clamp of typed text is held by `update-param-from-text-test` (*Ran*, 1 failure).

**F11. Behind a reorder.** `preset_param_editor_test.clj:41` (28) and `calibration_editor_test.clj:55` (11). The handlers find the item by id and do nothing without one, so a view that drops the id breaks every ordinary edit test. *Ran:* `preset-edit` taking the first item turned `preset-edits-find-their-item-test` red (16). The calibration one is *Read* (`calibration-edits-find-their-effect-test`). Keep `item_effects_test.clj:60` as the UI representative. The last audit kept the colour picker's and the modulator's, so I didn't judge those again.

**F12. `dialogs_test.clj:235` (35.6 s, the slowest test in the area).** Eight windows, each undone and redone by key. Most rows edit the same cue name. Keep Cue Chain Editor, Reroute and Timeline Editor: about 24 lines and 22 s. *Read.* The same as finding 1 of `2026-12-13-tech-debt-review/05`.

### The top 25 pyramid rows

| Verdict | Rows |
|---|---|
| delete | lists refuse each other's items; right-click before the menu (F7) |
| shrink | the undo walk (F12) |
| keep, bad-value sweep | `every-saved-number-made-bad-still-draws-test` (16 s) |
| keep, OS behaviour | right-click in each platform's order; editor sizes; paste button and shortcut; copy lights the same chains; menu paste; no clipboard read while rendering; keys in table; question dialogs; quantization radios; modal windows; band at 1280 × 800; detail height; ILDA export; driver status on its card |
| keep, canvas wiring | clip envelope lane, track curve lane, draw mode, time selection, Master selection, Master points |
| keep | play and thumbnails in the file browser |

The six automation tests cost 58 s summed. Each opens a different lane kind, so I kept them. If time matters more than lines, the two Master ones could be one.

### Rare failures added since `ecb965d73`

93 new `deftest`s. By name and `testing` string I found none that needs two rare conditions at once.

### Earlier findings (`2026-12-13-tech-debt-review/05`)

- 1 (undo walk): **open**, F12.
- 2 (clipboard and right-click): **open**, partly F7.
- 3 (automation only through TestFX): **partly fixed**: `gesture_test`, `canvas_input_test` and `region_test` hold the rules now.
- 7 (flaky tags): **fixed** here: no flaky tag is left in `ui_test/`, `views/` or `subs/`.
- 8 (`Thread/sleep`): **open**, 17 files in this area.

## 3. Keeps that look like bloat

- `band-invariants-exhaustive-test`: 768 cases in milliseconds.
- `audience-indicators-follow-routing-edits-test` (74 lines): the only one that caught both dropped inputs.
- `outgoing-props-are-context-free-test` (131): the leak it pins kept 601 old states alive.
- `published_effects_test.clj`: five editors, five separate reads of the registry.
- `continuous-sliders-own-their-value-events-test` (97): real press, drag and late release order.
- `thumbnail-sampler-stops-with-its-node-test` (96): timers that outlive their node.
- `preview-equals-the-handler-test` (90): ties each canvas preview to its handler.
- `words_test.clj`, `laser-error-sentences-test`: the words are the function's output, built from real exceptions.
- `colour_literals_test.clj` (251): a gate. Its reader is subtle enough to need its table.
- `applied_controls_test.clj` (299): what lets F5's UI tests go.
- `safety_editor_test.clj`: not judged for cuts, being about the safety zone.
- The UI rename tests in `dialogs_test`, `cue_chain_list_test` and the timeline: three separate rename fields in src (`inline_edit.clj:23`, `list.clj`, `header.clj:168`). One shared field would let about 40 more lines go.

## 4. Causes

| Cause | Share of the lines | Examples | A sentence that would have stopped it |
|---|---|---|---|
| **A. The same rule at every layer** (F2, F6, F7, F10, part of F3 and F8) | about 40 % | `50567aae9` added three sub tests and a UI test for one dropped input. `58ad3daca` added the band's table, a sub test and UI tests together. `29bf15206` did it for list pastes | "Put a rule's cases in one test, at the lowest layer that computes it; each layer above gets one test that it is connected, not the cases again." |
| **B. Once per caller** (F5, F11, F12, part of F8) | about 20 % | `6629d6414` added a refusal test per screen, and `535fd1f3e` added one more after D-4 a. `99d5e284f` and `59aa2f069` each added a reorder test | "When several screens share a component or handler, test it once and add a row per screen to its table; don't write a new UI test per screen." |
| **C. Screenshots kept as tests** (F1) | 14 % | `ad1907283`, `275ae1ee6` | "A test asserts something; a screenshot for review is a gallery scene." |
| **D. Absent things and constants** (F4) | 11 % | `77cbf4bb1` removed a button and tested its absence. `815431358` did the same for menu items | "Don't test that something was removed, or repeat a label, size or default from src." |
| **E. Tests of helpers and of the library** (F9, part of F3) | 11 % | `b905b2865` added helpers and a test for each. `b923dddb2` pinned cljfx's cache | "Test a test helper only if it could fail silently, and never test a library's behaviour with toy components." |

**What asked for it.** AGENTS.md § Testing says "Every new workflow, dialog, navigation path or interaction that could regress gets a TestFX test". Nearly any change fits "interaction that could regress", and nothing says to look for the test that already holds the rule. I'd replace it with: "A new dialog or workflow gets one TestFX test of its main path. An interaction gets one only when its outcome depends on JavaFX or the OS; otherwise test the handler, sub or description."

**Where no rule would have helped.** The right-click pair in F7 came from different fixes to real platform differences. The three rename fields are a src problem, not a test one.
