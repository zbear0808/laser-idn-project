# 07: older tests of views, subs, css, status, docs, lint and tooling

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba

Paths are under `test/laser_show/` unless they start with `src/`, `scripts/` or `plans/`. *Ran* means I broke `src/` in a scratch copy and saw the test that stays go red. CI seconds are from run 52704047626.

## 1. Summary

- **Read in full:** every test file in `views/` (with `harness.clj`), `css/` but `colour_literals_test`, `subs_test.clj`, `subs/input_test`, `subs/timeline_test`, `subs/status_test`, `rekordbox_import_subs_test`, all root-level tests, and `scripts/callgraph_test.clj`, `tlc_test.clj`, `test_pyramid_test.clj`. `.agents/skills/` has no test files; its replays are loaded by `replays_test`.
- **By name only:** `status/`, the four large `subs/` files and `css/colour_literals_test` (the last review read them), the shell tests in `scripts/` (same), and `test_runner.clj`, `warm_tests.clj`.
- **Could go:** about **390 lines net**, under 1 s of CI. It is one whole file, about ten whole tests, and rows of about 25 more. I didn't use the scripts' rows (`tests.edn`, `leads.edn`): I read the files instead.
- **Separate, for the owner:** one 17-line test that costs **33.7 s** (F1).
- **The area is mostly sound.** The last review took the big things. What is left is thin: rows that repeat a pure fn's own table, and descriptions copied from the source.
- One rule has no test at all (§ 3), proved by a break that left 255 tests green.

Three runs, 13 + 11 + 3 breaks. Each finding names its break.

## 2. Findings, largest first

| # | What | Lines | Verdict | How | Severity |
|---|---|---|---|---|---|
| F1 | The UI gallery taken whole in CI | 17 (33.7 s) | owner: drop | Read | Med |
| F2 | "For everyone" tests of a dev-mode gate that is gone | 32 | drop both | Read | High |
| F3 | Renderer wiring: cljfx's own behaviour | 30 | shrink | Ran, in part | Med |
| F4 | The Enabled box, one test per settings card | 30 | fold into one table | Ran, in part | Low |
| F5 | The status dot's colour table | 24 | drop the file | Read | Med |
| F6 | App stop: a log line per catch | 25 | shrink | Read | Low |
| F7 | `playing-cues-sub-test` | 21 | drop | Ran ×2 | High |
| F8 | Timeline gestures, the first set beside Ableton's | 20 | shrink | Ran | High |
| F9 | Record menu's learn items | 19 | shrink | Ran | Med |
| F10 | Hit tests per canvas | 17 | shrink | Ran | Med |
| F11 | `status-item-test` | 17 | shrink | Read | Med |
| F12 | Cue warning, by cell and by key | 16 | fold | Ran | Med |
| F13 | Visual editor sizes | 16 | drop two | Ran, one of two | Med |
| F14 | `footer-says-target-test` | 15 | drop | Ran | High |
| F15 | Disabled effects in the effects grid's hint | 14 | shrink | Ran | Med |
| F16 | A held cue's end, through the sub | 12 | shrink | Ran | High |
| F17 | Small ones | about 86 | see below | mixed | Low |

**F1. `ui_gallery_test.clj:24` `the-gallery-takes-every-scene-test`, 33.65 s.** It takes every screenshot, then checks that each file exists. AGENTS.md § Testing gives a helper or script a test only if breaking it could make a gate pass wrongly or delete work. The gallery does neither, and it exits 1 by itself when a scene fails. `every-tab-and-dialog-has-a-scene-test` (:19) stays. Every tab and the main editors are also mounted by `open-render-sweep-test`, but not every dialog. The last review named this file as a test that stays, before that rule existed, so it's the owner's call. *Lost:* a broken gallery is noticed at the next audit, not in CI.

**F2. `views/status_bar_test.clj:142` (11, with `status-bar-items` :134, 7) and `views/components/preview_test.clj:99` (11), both `frame-stats-for-everyone-test`, and their requires.** They redefine `dev-config/dev-mode?` to true and to false and expect the same. No code in either view reads `dev-mode?` any more: in `views/` only `title_bar.clj:218` does. So the loop runs the same check twice and can't fail for the reason it names. The rest copies the children list. For the status bar, `ui_test/streaming_status_test.clj:95-125` waits for the render, outputs and health texts on the real bar. *Lost:* that the preview header has a `preview-frame-stats` label.

**F3. `renderer_wiring_test.clj`.**
- `:124-141` in `create-app-delivers-effective-options-test`, 16 lines: that cljfx's middleware hands results back, puts the context in, and passes other options through. *Ran:* `fx/wrap-context-desc` taken out of `create-app` turned both this and `child-context-and-logger-survive-advance-test` (:242) red. So did a wrong `:error-handler`. The second mounts a real renderer, and stays. Keep :106-121 (one renderer, its handlers) and :142-150 (validation).
- `:190-203` in `optional-tools-load-only-in-dev-test`, 14 lines: dev mode asked for by hand without `dev/` on the classpath gives one warning. Only a developer can do it, and the harm is a log line. *Read.*

**F4. `views/components/keyboard_settings_test.clj` (21), `gamepad_settings_test.clj` (21), `midi_settings_test.clj:41` (8).** One rule, three near-copies: the box sends the state it was toggled to. Make it one table of three cards, about 20 lines. *Ran:* a keyboard box that sends the opposite of the state drawn turned its test red. The UI switch tests in `settings_test.clj:64` and `:78` wait for a render between clicks, so don't cut the table for them.

**F5. `views/components/status_dot_test.clj`, the whole file.** It copies the `case` in `status_dot.clj:6-12`, with the hex values of the theme's colours. Any change to it is a deliberate one. *Lost:* nothing but the copy.

**F6. `app_logs_test.clj`.** `a-failed-stop-logs-what-it-caught-test` (:43): keep the devices block (:56-67), which shows that each release runs though the one before threw. Drop the streaming, queued events and rig file blocks, 18 lines: one uncommon fault each, and the harm is a log line without its trace. `start-line-names-…` (:119, 5) builds its expected text with the code's own expression, and the `-main` test matches the line. The first row of `start-failure-text-test` (:114-115) is in the `-main` test too.

**F7. `subs_test.clj:312` `playing-cues-sub-test`.** `playing-cues-sorts-only-on-membership-change-test` (:347) starts from the same three cues, and its steps include the pause, the clock's status, a cue that stops, and Stop. *Ran:* cells sorted by column first: both red. Cues listed while Stop holds them: both red.

**F8. `views/components/visual_editors/timeline/gesture_test.clj`.** `2e73e3407` wrote the first automation gestures. A day later `c2b4352b9` wrote Ableton's, with the same press, drag and click again.
- `point-gestures-test` :292-300, 9 lines: stays in `ableton-breakpoint-gestures-test` (:342). Keep the inline track envelope block.
- `background-drag-selects-time-test`, its first and last checks, 4: the first is in Ableton's test, the last in `canvas_input_test.clj:449`.
- `folder-rows-are-as-today-test` :240-243, 4: the drop on a folder is in `gesture-examples-test` (:58).
- `ruler-press-starts-a-scrub-test` (:130), 3: `scrub-and-end-marker-test` (:140) asserts it.
- *Ran:* a moved point that forgets its lane's origin, a point selected at beat 0, a time selection with no end, and a folder that takes a clip. Each turned both sides red.

**F9. `…/timeline/recording_test.clj:64`, 33 lines.** Learn, Cancel and Clear, enabled and not, are `learn-menu-items-test`'s rules (`trigger_bank_test.clj:36`). Keep the two targets and the two Clear events, about 14 lines. *Ran:* Cancel never disabled: `learn-menu-items-test` red, and four callers with it. The pad, STEP and meter menus have one short check each, which is right.

**F10. `…/visual_editors/hit_test_test.clj`.** Drop `keyframe-hit-test` (:24, 13) and the three "first of equals" rows. `keyframe_timeline_test.clj` clicks points, stems, the line and the ruler, and `nearest-within-test` has the tie. *Ran:* no stem hit, and no ruler check: `gesture-examples-test`, `menu-test` and `shift-click-and-sweep-select-test` red. **Keep the curve, spatial and scale rows for a press too far away:** with the threshold made huge, only they went red among the unit tests I ran.

**F11. `views/status_bar_test.clj:11` `status-item-test`.** Keep the `:shrink?` block. The other two (17) copy a width of 56, `:center-left` and Consolas. The UI test in F2 measures that no text on the bar is cut off.

**F12. `subs_test.clj:386` `cue-warning-sub-test`.** `cue-warning` is `key-cue-warning` of the cell's key. `key-cue-warning-on-a-show-test` (:407) has the laser's name, the item's, a cue with none, and a grid cell's key. Move the "no item counts" row there. *Ran:* `:item-name` dropped: both red.

**F13. `…/visual_editors/sizing_test.clj`.** `a-hosts-hint-text-shows-at-each-size-test` (:106) is the Corner Pin row of `square-editors-draw-at-their-size-test` (:94) with another string. *Ran:* an empty hint tooltip: both red. `compact-is-no-bigger-than-full-test` (:30) compares constants in one map. *Read.*

**F14. `views/zones_desc_test.clj:65` `footer-says-target-test`.** Its label and tooltip are copied text. The rest, a pick on the cue's chip, is in `chip-says-where-an-inherited-target-comes-from-test` (:39), and its undo label in `events/step_grid_handlers_test.clj:252`. *Ran:* a menu item without its target: both desc tests red. The undo label changed: this one and the handler's red.
*For report 08:* `ui_test/zones_test.clj:261` `show-default-chip-on-the-zones-tab-test` checks what `show-default-chip-sets-the-show-target-test` (:80) checks: the chip's text, the pick, the state, the undo label. The same break turned the desc test red, so the UI one is the one to look at.

**F15. `subs_test.clj:168-185`, in `effects-grid-empty-sub-test`.** That a disabled or nested effect counts as stored is `chains/stored-effect-content`'s rule, tested in `animation/chains_test.clj:252`. Keep the row with the Master's own Intensity disabled: that is `master-only?`'s, and I found no direct test of it. *Ran:* disabled effects skipped: the chains test red (4), and these rows.

**F16. `subs_test.clj:299-310`, in `output-held-sub-test`.** Twelve lines on what the end of a held cue does. `events/timing_handlers_test.clj:156` has it, the duplicate too. *Ran:* an ended cue that starts play again: both red.

**F17. Small ones.**

| Where | Lines | Why |
|---|---|---|
| `views/components/show_table_test.clj:18` | 11 | ids and `:sortable` copied from the column list |
| `app_startup_test.clj:64` `reopened-show-is-clean-test` | 8 | fold its three checks into `reopens-the-last-show-test`, which has the same setup |
| `views/toolbar_test.clj:82` `stream-button-says-…` | 8 | two copied tooltips. Keep the button's "Stream" while off: *Ran*, no other test in `toolbar_test` caught it wrong |
| `views/components/clock_view_test.clj:5` | 7 | `(:beat-index snapshot)`, read back four times. Keep the nil row |
| `views/status_bar_test.clj:154` | 7 | fold two rows into `playing-list-test`. *Ran:* both red when three are named |
| `views/vibes_desc_test.clj:19` | 6 | headers and preset names copied |
| `views/tabs/projectors_test.clj:24-40` | 6 | the plain fps, warning and error rows are in `card-status-text-test`. *Ran.* Keep the scan-rate ones |
| `…/timeline/inspector_test.clj:124` | 5 | an event map copied. `ui_test/timeline_editor_test.clj:1109` picks a rate |
| `views/components/osc_settings_test.clj:32-34` | 4 | `parse-port-test`'s rows. *Ran.* Keep one |
| `views/components/zone_chips_test.clj:6` | 4 | the glyph map copied |
| `…/keyframe_modulator_panel_test.clj:14-17` | 4 | two value-factory maps copied. Keep the bad values |
| `…/set_color_picker_test.clj:55-58` | 4 | the loop after it renders the same eight |
| `views/components/grid_tab_test.clj:160` | 3 | the ILDA label test takes the same branch. *Ran* |
| `views/tabs/zones_test.clj:35` | 3 | fold into `cue-usage-text-test`: one row repeats |
| `css/theme_test.clj:13-15`, `trigger_bank_test.clj:19-20`, `canvas_input_test.clj:90` | 6 | two copied hex values, two repeated rows, a repeated table row |

## 3. Broken or missing tests

**Missing.**
1. **Alt-drag on an automation segment bends it the way the pointer goes.** `:curve-segment` in `gesture.clj` (from `b1a051ffc`) turns pixels into tension. *Ran:* with the sign reversed, all 255 tests in the gesture, canvas-input, automation, model and timeline handler namespaces (and two others) stayed green. The lower layers test only a tension given to them, and no UI test drags with Alt on a lane. Add a row to `ableton-breakpoint-gestures-test`: an Alt-drag up gives a positive tension, and an Alt double-click gives 0.

**Can't fail for the reason they name:** the two tests of F2.

**A gate that misses what it's for.** `docs_test.clj` `code-cites-no-plan-section` should stop test strings that cite a plan or review (AGENTS.md § Conventions, Comments). Its pattern has no case for "review 04 B1", "zone maps removal Q7" or "follow-up R3". A grep finds 36 such lines in 27 files; five of them are in `views/`. Add the pattern, then reword the strings.

## 4. Keeps that look like bloat

- `views/child_context_retention_test.clj:247` (52): it looks like a test of cljfx, but it renders the list's sidebar and the Reroute picker with unchanged props. I didn't prove another test catches a picker that stops reading the groups.
- `views/chain_editor_subscriptions_test.clj` (220): render counts of the real editors. The exact totals of 7 and 9 bodies are brittle.
- `views/chrome_reads_test.clj`, `whole_map_reads_test.clj`: they say which write runs which sub.
- `…/timeline/canvas_input_test.clj` (609): each test turns one kind of gesture result into events. The gesture's own rules are in `gesture_test`.
- `views/components/effect_param_ui_test.clj` and `drag_preview_test.clj`: one checks where an edit lands, the other that the preview is what is stored.
- `parameter_controls_test` and `modulator_param_control_test`: the same bad values, but two readers.
- `views/open_render_sweep_test.clj` (34.6 s): the bad-value sweep.
- `probe_test.clj` (4.1 s): it keeps a probe off the user's rig file, and its exit code is evidence.
- `views/toolbar_test.clj:93` `the-toolbar-has-no-play-button-test`: the last review kept it. Today's rule against tests of removed things would drop two of its three checks.
- `cell-display-data-output-test`'s table: it is the only table of `grid-content`'s counts, though it sits a layer too high.
- `test_runner_test`, `comments_test`, `or_defaults_test`, `logging_test`, `reflection_check_test`: gates.

## 5. Why it was written

| Kind | Commits | What asked for it |
|---|---|---|
| Copied descriptions and constants (F5, F11, F13, most of F17) | `71362e9eb` (a review asked for "every status its callers send"), `d619a3d15`, `4bb3f3e3e`, `b1bc8d4a8` | A test with every change, whatever the change |
| The pure fn's rows again in the sub or view (F7, F12, F15, F16) | `92c191a25`, `8315b0731`, `535885ea5` | A later, stronger test was added and the earlier one left |
| A second set beside the first (F8) | `2e73e3407`, then `c2b4352b9` | The gestures were redesigned; the old examples still passed |
| Once per caller (F4, F9, F10) | `7fb8caecf`, `b029c78d6`, `c6a6dbe1f` | Refactors to a shared helper, with the helper's rules tested at each user |
| Something removed (F2) | `7a20b19c1` | A dev-only label was given to everyone, and the test pins the missing gate |
| A tool tested whole (F1) | `0173b6c1d` | Came with the tool |

**Since `f389dcbe6`.** Every commit in this table is older than the rules, so none broke them. I found no cut in this area that a newer commit wrote. The new tests here belong to reports 01 to 03.

**Wording.** "What earns a test" already covers copies and removed things. Two sentences would help with the rest:
- "When a new test covers what an older one in the same file does, delete the older one in that commit." AGENTS.md says this for walks, properties and tables only. It would have stopped F7, F8, F12 and F16.
- "When code moves into a shared helper, its rules move to the helper's test, and each caller keeps one check." It would have stopped F9 and F10.
