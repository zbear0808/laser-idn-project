# 01: TestFX UI tests that check pure logic

Perspective: the headless TestFX suite (`test/laser_show/ui_test/**`, 547 tests, 627 s summed on Linux in CI run 48007269405) and the views, subs and handlers it reaches. Read at `test-pyramid-review/review` (base 8045f8f9). Every finding is *Read* (code, the CI time files, and greps of `test/` and `src/`). I ran no test: no claim needed one.

Times are CI seconds per test from `test-results/ci-times/`: Linux (`combined-sorted.tsv`), with Windows and macOS from `test-times-{win,mac-arm}-*` where they matter. The runner closes a test's timer when the next one begins (`test_runner.clj:242-249`), so a test's time includes its `with-app` mount and teardown. A converted test saves nearly all of its time, not just its body. On a push, macOS runs only the 163 `^:os-specific` tests, but they total 634 s there: about 4× their Linux time. So a second saved on an os-specific test saves about 6 s per push (Linux + Windows + macOS).

## 1. Summary

Most of the UI suite does check real scene-graph behaviour: focus, keys, menus, windows, drags, layout, and the output runtime run from the UI. The pure logic it reaches is mostly unit-tested already. View text comes from pure fns with unit tests (`zone-pattern-editor/chip-text`, `vibes/library` lint, `vibes/reactions` menus, `subs/streaming-status`, `grid-tab/cell-size`). The clipboard rules are in `state.clipboard/accepts?` and `subs/can-paste?`, the parse rules in `h/parse-number-text` and `cue-timing/tempo`, and the show lock's refusals in `events/show_lock_test`. Where UI tests do re-check that logic, they do it in one of four ways, and that is where the seconds go:

1. **Tables run through a widget.** One mechanism, exercised once per row through real input: the show lock's snap-back on about 30 controls (~35 s), bad-text tables typed into fields (~7 s), the clipboard's type rules across every list (~9 s Linux, ~30 s macOS), and the drag payload's decision table (~2 s Linux, ~7 s macOS). Each table is already a unit test, or can become one. The UI needs one check per control kind.
2. **Slow gestures.** 80 one-pixel robot steps, and 100 fired motions, each followed by an FX sync, in tests whose point is a decision ("the drag commits on release", "motion inside a cell sends nothing"). This is about 18 s on Linux and 55 s on macOS, from three tests.
3. **Render-only tests.** About 30 tests (21.7 s on Linux) write a state, then read a label, tooltip, style class or disabled flag. No user input is involved. A description-level test (call the view fn on a real `fx/create-context`) could check the same thing without JavaFX, as `views/components/grid_tab_test.clj` and `parameter_controls_test.clj` already do. There is no shared helper for it yet.
4. **A few view fns decide inline.** Examples are `toolbar/link-sync-button` (four states: tooltip, event, disabled, style), private tooltip fns in `zone_map_pads` and `pattern_pads`, `vibe_pads/now-text` (private, and reads a sub inside), `drag_drop_cell/read-payload` (a decision over JavaFX objects), and the inspector's `:on-commit` closures. The UI test is the only check on these.

The earlier plans don't cover this lens. `plans/2026-12-04-tech-debt/09-test-suite.md` (Proposed, open) handles sleeps, `holds-for!`, `start-test-drag!` and splitting pure tests, and its § 1.3 line 73 keeps three long UI lifecycles as one test each. `2026-12-03-improvement-review/06` F10 counts views as "covered by UI tests" and stops there. Nothing in them is fixed or duplicated by this report; § 4 lists where they meet.

Estimated saving if §3's quick wins and medium refactors land: about 65 s summed on Linux, 70 s on Windows and 85 s on macOS per push. The larger desc-tier conversion adds up to about 15 s on each of Linux and Windows.

## 2. Findings

### F1. The detail panel's resize drags 80 one-pixel robot steps (High)

> **Verdict:** confirmed with corrections: `ui/fire-drag!` fits the handle (needs a probe run); bigger robot steps fail; ~48 s macOS is an upper bound (verify-a.md)
- `test/laser_show/ui_test/timeline_editor_test.clj:532-535` (`drag-detail-up!`, `:steps px`). Used by `timeline-detail-height-survives-reopen` (`:537`; 6.68 s Linux, 7.19 s Windows, 21.06 s macOS) and `timeline-cell-switch-keeps-detail-height` (`:554`; 6.80 s, 7.32 s, 34.86 s). Both are `^:os-specific`.
- **Problem.** `ui/drag-by!` runs `sync-fx!` after each `moveBy` (`testfx.clj:578-595`), so 80 px costs 80 FX round trips. The deleted docstring (git `70e049ef`) gave the reason: "in headless mode a bigger step jumps off the 5 px strip and the rest of the drag is lost". `ui/fire-drag!` (`testfx.clj:597-618`) exists for that case: it fires the events at the node itself, in 4 steps ("a small handle, such as a split pane's divider, needs this instead"), and `grid-test/split-position-is-remembered-test` already uses it.
- **What the tests check.** The drag previews locally and commits on release, and the height survives a reopen and a cell switch. That is the gesture's wiring plus one preference value, and it needs no 80-step drag.
- **Why it matters.** These are the two slowest tests on macOS, 56 s of a 634 s macOS run.
- **Action:** keep both tests, and drag with `ui/fire-drag!` on `#timeline-detail-resize`. Probe first that the handle takes fired events, the way the split pane's divider does. If it doesn't, use `drag-by!` with about 8 steps and a strip-safe `dy`. Saves about 10 s Linux, 11 s Windows, 45–50 s macOS.
- *Read*.

### F2. `intra-cell-motion-dispatches-nothing-test` fires 100 motions to check a `not=` (High)

> **Verdict:** confirmed with corrections: 63 distinct offsets, all near the cell centre; shrinking the loop gets the ~3.5 s, `paint-event` adds little (verify-a.md)
- `test/laser_show/ui_test/step_grid_test.clj:309-336` (4.72 s Linux, 5.14 s Windows). The loop is at `:320`.
- **Problem.** Each `fire-grid!` fires one event and then `sync-fx!` (`:94-97`). The decision under test is `body-dragged!` (`src/laser_show/views/components/step_grid.clj:145-154`): `step-grid/cell-at` (pure), then `(not= at last-cell)`. Nine motions, one at each offset the loop's `mod` pattern produces, test it just as well. So would a unit test of an extracted `(paint-event capture at)` that returns the event or nil.
- **Action:** shrink to wiring. Cut the loop to about 9 motions, and move the "same cell → nil, new cell → one paint with the press's gesture id" rule to a unit test of the extracted fn (see S5). Saves about 3.5 s Linux and 4 s Windows.
- *Read*.

### F3. The show-lock refusal family tests one adapter about 30 times (High)

> **Verdict:** confirmed with corrections: two of the 12 tests are handler refusals; `commit-field`'s put-back is a second, untested mechanism; several tests check more than the adapter; ~15–20 s, not ~25 (verify-a.md)
- **Tests** (Linux s):
  - `zone_patterns_test.clj`: `:462` locked-pattern-controls… (5.13), `:555` locked-numeric-controls… (4.02), `:617` locked-keyframe-settings… (3.02)
  - `vibes_test.clj:507` locked-vibe-options-and-name… (4.18)
  - `rig_strip_test.clj`: `:417` locked-inspector-and-rig-settings… (3.88), `:354` locked-on-box… (1.54)
  - `zone_groups_tab_test.clj:122` (3.51)
  - `timeline_editor_test.clj:971` inspector-chase-refused-snaps-back (2.66)
  - `shows_tab_test.clj:345` refused-sync-snaps-back (2.51)
  - `projector_drivers_test.clj`: `:393` (1.67), `:419` (2.16)
  - `zones_test.clj:592` (1.18)
  - Total about 35.5 s on Linux and as much on Windows. None is os-specific.
- **What each asserts, per control:**
  - (a) the lock refuses the event, with its notice text;
  - (b) the stored value didn't change;
  - (c) no undo step;
  - (d) the widget shows the applied value again;
  - often also (e) unlocked, each edit applies once with one undo step.
- **Where that is covered already:**
  - (a), (b) and (c) are the show lock's pure rules: `test/laser_show/events/show_lock_test.clj` (`locked-blocks-structure-edits-test` `:126`, `blocked-events-name-real-events-test` `:295`) and the handler tests.
  - (d) is one mechanism, `views/components/applied_value.clj` (`applied-control`), and its only direct test covers a spinner (`ui_test/applied_value_test.clj:35`).
  - (e) is each handler's own unit test, plus the control sending once, which is part of the adapter's contract.
  - So each per-feature test re-proves the adapter for one more control and adds one fact of its own: that this control is wrapped in `applied-control`, bound to this `:address` and `:value`.
- **Why it matters.** It is about 35 s of UI time for a fact a description can show. Several of these tests also wait a fixed 400 ms per refusal (`Thread/sleep 400`, 13 sites), which 09's `holds-for!` targets too.
- **Action: convert and shrink.**
  1. Write a TestFX test of `applied-control` alone, once per control kind it supports (check box, radio, check menu item, combo, slider, spinner, text field), as `applied_value_test` does for the spinner. It mounts only the component, with `events/dispatch!` recording.
  2. Write a description-level unit test (helper in F9) that lists each lockable control's `:id`. For each one, the view's description wraps it in `applied-control` with `:value` equal to the stored value and an `:on-change` that makes the expected event type. A new unwrapped control fails this test.
  3. Cut each per-feature test to one refusal on its most distinctive control (a menu's check item, the commit field, a segmented toggle), or delete it where the adapter test already covers that control kind.
  - Saves about 25 s on each of Linux and Windows.
  - Leave `safety_editor_test.clj:263` alone (the safety stage).
- *Read*.

### F4. Parse tables typed through text fields (Med)
- **Tests:**
  - `modulator_editor_test.clj:186-193` `refuses-bad-text!`: "abc", "", "NaN" and "Infinity" typed in turn, used by `inactive-modulator-field-stores-a-typed-number-test` (`:195`, 3.14 s) and `keyframe-field-stores-a-typed-number-test` (`:216`, 2.70 s).
  - `settings_test.clj:219` `port-field-takes-only-a-port-test` (2.92 s): 4 bad ports, each through Enter and through focus loss.
  - `toolbar_test.clj:206`: "fast", "0" and "-90" (in `bpm-commits-on-focus-loss-test`, 1.63 s).
  - `timeline_editor_test.clj:1012` `inspector-numbers-apply-on-focus-loss-and-put-back-refusals-test` (4.46 s): 5 fields, each refusing and then applying.
- **Where the rules are tested:**
  - `h/parse-number-text` and `params/handle-update-param-from-text` are unit-tested with the same four strings (`test/laser_show/events/chain_params_handlers_test.clj:36-58`).
  - The toolbar's `parse-bpm` is `cue-timing/tempo` (`cue_timing_test.clj:8-11`).
  - `tc/parse-tc` is tested in `timeline/timecode_test.clj:61-63`.
  - `commit-field/parse-port` (`src/laser_show/views/components/commit_field.clj:13-18`, used by `tabs/projectors.clj:89` and `osc_settings.clj:103`) has no unit test at all.
  - What the UI adds is commit-field's put-back (one mechanism) and each field's wiring.
- **Action:**
  - Add `parse-port`'s table to a unit test.
  - Shrink each UI test to one bad text per field kind: one put-back, one apply.
  - For the timeline inspector, check the other fields' `:on-commit` fns at the description level: a fn of the text that returns an event or nil (`inspector.clj:34-45`, `:365-372`).
  - Saves about 7 s on each of Linux and Windows.
- *Read*.

### F5. The clipboard's type rules, re-proved list by list (Med)
- **Tests** (`clipboard_test.clj`, the whole namespace `^:os-specific`; Linux / macOS s):
  - `paste-button-and-shortcut-agree-test` (`:257`; 3.25 / 11.59)
  - `lists-refuse-each-others-items-test` (`:389`; 2.52 / 8.52)
  - `menu-paste-agrees-with-the-clipboard-test` (`:351`; 1.70 / 4.53)
  - `paste-is-a-maybe-before-the-first-copy-test` (`:323`; 1.75 / 5.37)
- **Problem.** These tests walk the matrix of which slot type each list or cell takes. That matrix is `state.clipboard/accepts?` (`test/laser_show/state/clipboard_test.clj:89`, `accepts-strict-types-and-conversions-test`) and `subs/can-paste?` (`subs_test.clj:2717`). What the UI adds is that each control's `:disable` and its shortcut ask `can-paste?` with the same list type (`grid_cell.clj:274`, `:428`; `list.clj:570`; `title_bar.clj:94`; `step_grid.clj:381`).
- **Action: shrink to wiring.**
  - Keep one button-and-shortcut agreement per paste path: a list, a cell, Edit > Paste.
  - Move the matrix rows to `clipboard_test` and `subs_test` where they are missing.
  - Add a description test that each paste control's `:disable` is `(not (can-paste? <its list type>))`.
  - Keep the OS-clipboard tests: `fresh-app-pastes-from-the-system-clipboard`, `copy-puts-edn…`, `nothing-reads…`, `copy-and-paste-do-not-hold-up-other-events`.
  - Saves about 4.5 s Linux, 5 s Windows, 15 s macOS.
- *Read*.

### F6. `cells-grow-with-the-window-test` checks the cell-size maths at three window sizes (Med)
- `grid_test.clj:340-367` (6.62 s Linux, 7.04 s Windows, 21.03 s macOS; `^:os-specific`).
- **Problem.** Three `set-size!` calls each wait for layout. "Cells grow and are never under 64×48" and "text 12–16 px" are `grid-tab/cell-size` and `label-size`, already unit-tested with these window sizes (`test/laser_show/views/components/grid_tab_test.clj:11-30`). The layout facts left are: all 32 cells in view at the smallest size, and the headers centred on their cells.
- **Action: shrink.** Test at 1024×700 only (in view, headers aligned), plus one larger size if the owner wants a check that the cells actually grow. Saves about 4 s Linux, 4.5 s Windows, 14 s macOS.
- *Read*.

### F7. The drag payload's decision table, run through fired drops (Med)
- **Tests:**
  - `grid_test.clj:645` `hidden-cell-drop-requires-its-live-source-test` (2.06 s Linux, 6.73 s macOS). It runs about 12 drop cases per grid: hidden board with no source or another source, text, files, the other grid's type, malformed payloads, and a readable board with no source.
  - The same pattern is in `timeline_editor_test.clj:722` `hidden-bank-preview-follows-the-gesture-source-test` (2.65 / 11.46).
- **Problem.** The decision is `drag_drop_cell/read-payload` (`src/laser_show/views/components/drag_drop_cell.clj:180-197`): a string is the payload, any other value is none, and a nil reads the origin's kept drag. The inputs are a `DragEvent` and a `Node`, so only a fired event reaches it. These tests stub the dragboard (`open-dragboard!` via `with-redefs-fn`) and fire synthetic events, so the OS cannot change their outcome. They are os-specific only because they are "drag and drop".
- **Action: convert most of it.**
  - Extract `(payload-of content origin-entry drag-type valid?)` (S4).
  - Move the table to `drag_drop_cell_test` (which today covers only the payload codec: `:15-41`).
  - Keep a few fired drops for wiring: hidden board from its own source, refused from another. Keep all of `done-detach-and-failed-start-retire-only-the-origin-test` (`:703`): scenes, windows and tabs going away are real JavaFX.
  - Whether a synthetic-event drag test needs `^:os-specific` is the owner's call, since AGENTS.md tags all drag and drop.
  - Saves about 1.5 s Linux, 5 s macOS.
  - Overlap: 09 P1's `start-test-drag!` replaces these `with-redefs-fn` sites.
- *Read*.

### F8. `install-button-installs-and-shows-pending-test` restarts the app for two handler outcomes (Low)
- `addons_settings_test.clj:146-189` (4.08 s Linux, 8.87 s macOS; the namespace is os-specific).
- **Problem.** After the install, the test restarts the app twice: once for "a jar it refuses" and once for "cancelled: nothing". Both outcomes are unit-tested: `addons_handlers_test.clj:74` (`cancelled-pick-does-nothing-test`), `:111` (`install-failed-shows-error-test`, the same API 2 text), and `output/addons_test.clj:566` (`install-writes-a-pending-jar-test`, which checks the API 2 refusal).
- **Action: shrink.**
  - Keep the install, the pending row and one restart showing it loaded.
  - Delete the refusal and cancel subtests as redundant.
  - Saves about 2 s Linux and Windows, 4 s macOS.
- *Read*.

### F9. About 30 render-only tests need a view-description tier (Med, larger effort)
- **Candidates** (no user input: write a state, read text, a tooltip, a class or a disabled flag; 21.7 s Linux in total):
  - `shows_cdj_views_test.clj`: `:96` sync-column-shows-each-source, `:209` now-playing-shows-cdj-deck, `:185` inspector-alignment-without-track-or-tempo (all but its click)
  - `perform_test.clj`: `:99` five pads, `:624` map row, `:644` pattern row, `:461` and `:702` meters, `:531` audience badge
  - `step_grid_test.clj:524` rows-say-where-they-go
  - `zone_patterns_test.clj`: `:111` footer menu names the zones, `:305` the pending pad, `:676` stored-pattern pads
  - `timeline_editor_test.clj`: `:933` footer target, `:443` tempo readout on a bad lock
  - `vibes_test.clj`: `:59` vibes tab, `:496` lint badge, `grid-and-effects-tabs-show-no-vibe-marks`
  - `grid_test.clj:231` hints
  - `zones_test.clj`: chip-says-where-…, past-lanes-chip, footer-says-target
  - `now_playing_test.clj`: held chip, timecode show disables transport
  - `cue_load_test.clj` (3 tests)
  - `timeline_record_test.clj`: disabled-record-and-capture-say-why
  - `toolbar_test.clj:278` start-progress
- **Problem.** Their strings are usually computed by pure fns that are already unit-tested (`zone-pattern-editor/chip-text`, `vibes.library` checklist and lint, `subs/streaming-status`, `subs/vibe-pad`), so what each test adds is "this view shows that value". Calling the view fn on a real context gives the same fact as data. The repo already does this: `grid_tab_test.clj:36-60` (cell descriptions from `fx/sub-ctx`) and `parameter_controls_test.clj:5-14`. But there is no shared helper that expands nested function components and finds a description by `:id`, so each test would need its own walker (`grid_tab_test.clj:96`).
- **Action: convert.**
  - Add `laser-show.test-support.desc`: `(render ctx desc)` expands function components recursively with `:fx/context`, through `:children`, `:content`, `:graphic`, `:tooltip`, `:context-menu` and `:items`, leaving lifecycle and `ext-*` types opaque. `(by-id tree id)` finds a description.
  - Move the candidates over one namespace at a time, keeping one TestFX smoke test per tab.
  - Saves up to about 15 s on each of Linux and Windows. The win is speed and failure clarity: a red desc test names the prop.
- *Read*.

### F10. Smaller re-checks inside wiring tests (Low)
These are worth doing only while you're editing the test anyway.
- `grid_test.clj:169` `primary-click-resolves-current-cue-test` (1.33 s). It asserts the handler's playback shape (`{A {:run run}}`, pulses, no undo step, dirty flag unchanged) after a recorded click. `grid_handlers_test.clj:210-234` covers with-content and empty, but not "no undo step, dirty unchanged". Move those to the handler test, and keep the click → `{:event/type :grid/trigger-cell :col :row}` check plus the class change.
- `grid_test.clj:532` `cell-learn-and-trigger-badges-follow-the-target-test` (1.82 s). Its badge and menu-item states are already a desc test (`grid_tab_test.clj` `cell-wrappers-rerun-only-for-changed-indicators-test`: `:display-data :has-trigger?`, `trigger-items`). Keep the real learn through `router/dispatch!`, and drop the repeated badge triples.
- The vibes and zone-pattern tests re-assert full strings that pure fns own: tap-reaction menus `vibes_test.clj:385-389` vs `vibes/reactions.clj:56-64`; checklist `:75-76` vs `vibes/library.clj:624-641`; chip and tooltip text `zone_patterns_test.clj:77-88` vs `zone_pattern_editor_test.clj:18-47`. Assert through the pure fn (`(= (chip-text p names) (node-text …))`), so a copy change edits one test.
- *Read*.

### Source findings (fns whose logic only a UI test reaches)

- **S1. `views/toolbar.clj:178-205` `link-sync-button`.** It decides tooltip text, `:on-action` event type, `:disable` and style class from `subs/link-status` inline, as a four-way `cond`. Only `toolbar_test` checks it, through a fake Carabiner (`:86`, `:115`, `:148`, `:161`, `:231`).
  - Extract `(link-button link-status) → {:tooltip :event :disable? :active?}`.
  - That turns 5 tooltip and enable asserts into a table test; the UI keeps one connect flow and one dropped connection.
  - `transport-controls` (`:36-58`: tooltip and event from `playing?` and `held`) is the same, smaller.
  - No direct unit test today.
- **S2. `views/components/vibe_pads.clj:37-47` `now-text`.** It is private and reads `subs/cue-label-data` through the context mid-`cond`.
  - Make it `(now-text pad cue-label)`, public, with the label read by the caller.
  - The Perform tests' "Effects only", "Nothing to play", "Stuck key released" and "–" checks (`perform_test.clj:391`, `:550`, `:596`) then become table rows.
  - `subs/vibe-pad` itself is unit-tested (`subs_test.clj:435`).
- **S3. Private tooltip fns:** `zone_map_pads.clj:73` `chip-tooltip`, `:184` `cycle-tooltip`, and `pattern_pads.clj:47` `tooltip`. These are pure, but only `zone_patterns_test.clj:271-298` and `:391-413` check them (exact strings). Make them public and give them a unit test, as `zone_pattern_editor.clj` already does for its own (its ns docstring `:13-15`).
- **S4. `views/components/drag_drop_cell.clj:180-197` `read-payload`.**
  - Split it into a pure `(payload-of content origin-entry drag-type valid?)` and a shell that reads the `DragEvent`'s board, content and gesture source.
  - Keep `origin-drag`'s `Node`/`Scene`/`Window` checks in the shell.
  - F7's table then becomes a unit test.
  - No direct test of the decision today.
- **S5. `views/components/step_grid.clj:145-154` `body-dragged!`.** Its "is this a new cell" step and the event it builds are inline in the listener. Extract `(paint-event capture at) → event | nil` (F2).
- **S6. `views/components/visual_editors/timeline/inspector.clj:34-45` `beats-field` and `:365-372`.** Each field's commit rule is an anonymous `:on-commit` closure: text → event or nil. These closures are pure, but only the UI calls them (F4). A description test can call them, with no source change needed, once F9's helper exists.

## 3. Proposed changes

### Quick wins (test-only, S effort)
| Change | Files | Effort | Risk |
|---|---|---|---|
| F1: `drag-detail-up!` with `ui/fire-drag!` (or ≤8 steps) | `ui_test/timeline_editor_test.clj` | S | Low: probe that the handle takes fired events first |
| F2: 100 motions → 9 | `ui_test/step_grid_test.clj` | S | Low |
| F4: `parse-port` unit table; one bad text per UI field | `views/components/commit_field_test.clj` (NEW), `ui_test/{modulator_editor,settings,toolbar,timeline_editor}_test.clj` | S | Low |
| F6: one window size | `ui_test/grid_test.clj` | S | Low: layout at larger sizes no longer seen |
| F8: drop the refusal and cancel restarts | `ui_test/addons_settings_test.clj` | S | Low |

### Medium refactors (M)
| Change | Files | Effort | Risk |
|---|---|---|---|
| F3: `applied-control` TestFX test per control kind; desc table of lockable controls; per-feature locked tests cut to one refusal each | `ui_test/applied_value_test.clj`, NEW `views/applied_controls_test.clj`, the 8 namespaces in F3 | M | Med: the desc table must list every lockable control; a new control needs a row (the test can fail on an `applied-control` it doesn't list) |
| F5: clipboard matrix to unit tests; one agreement per paste path | `ui_test/clipboard_test.clj`, `state/clipboard_test.clj`, `subs_test.clj` | M | Low |
| S4 + F7: `payload-of`, decision table to unit test | `views/components/drag_drop_cell.clj`, `drag_drop_cell_test.clj`, `ui_test/grid_test.clj`, `ui_test/timeline_editor_test.clj` | M | Med: a drag behaviour change; run both namespaces' drag tests |
| S1, S2, S3, S5: extract the inline decisions, give them unit tests, trim the UI asserts | `views/toolbar.clj`, `vibe_pads.clj`, `zone_map_pads.clj`, `pattern_pads.clj`, `step_grid.clj` and their tests | M | Low |

### Larger efforts (L)
| Change | Files | Effort | Risk |
|---|---|---|---|
| F9: `test-support/desc` (expand function components on a real context, find by `:id`), then move ~30 render-only tests | NEW `test/laser_show/test_support/desc.clj`, the namespaces in F9 | L | Med: cljfx internals (`ext-*`, cell factories) must stay opaque; the helper's own test pins that |

## 4. Order of work and overlaps

1. The quick wins first, in any order (F1 is the largest single saving on macOS). Then F4 and F8.
2. F9's helper before F3's desc table and S6, since both use it. F3's adapter tests can land without the helper.
3. S4 before F7's test changes. S1, S2, S3 and S5 are independent.

**Overlaps:**
- **tech-debt/09** (Proposed): its P1 `start-test-drag!` is the one place that would pin `open-dragboard!`, which F7 also edits; whichever lands second resolves the conflict. Its `holds-for!` replaces the `Thread/sleep 400` waits in the F3 tests. If F3 lands first, those sites go away.
- **The handlers and pure-dirs perspectives:** F10's move of `grid/trigger-cell` asserts to `grid_handlers_test` is handler work. Any agent auditing `events/handlers/` for decide-and-act fns will not meet these views.
- **The test-machinery perspective** (waits, sync costs): F1 and F2 are partly machinery cost (one `sync-fx!` per step, `wait-for!` polling every 50 ms, `testfx.clj:216-233`). The fix proposed here is to check the logic with fewer steps, not to change the helpers.
- **Not flagged, by the brief:** `safety_editor_test.clj` (the safety stage, including `:263` in the F3 family). Also left alone: the output runtime run from the UI (`projector_drivers_test.clj:490-594`, `addons_settings_test.clj:262`, `lsps-projector-streams-from-the-ui-test`), lifecycle (`app_lifecycle_test.clj`), real keys and focus (`dialogs_test.clj:229`, `keyboard_trigger_test.clj`, `toolbar_test.clj` Space and focus), and layout (`projectors_layout_test.clj`, `timeline_editor_test.clj:314`).

### Top candidates by seconds saved per push (estimates from CI times)
| # | Finding | Linux | Windows | macOS | Action |
|---|---|---|---|---|---|
| 1 | F1 detail-height drags | ~10 | ~11 | ~48 | keep, fewer and fired steps |
| 2 | F3 show-lock refusal family | ~25 | ~27 | – | adapter test per control kind + desc table; shrink |
| 3 | F9 render-only → desc tier | ~15 | ~15 | small | convert |
| 4 | F6 cells-grow | ~4 | ~4.5 | ~14 | shrink |
| 5 | F5 clipboard matrix | ~4.5 | ~5 | ~15 | shrink to wiring |
| 6 | F4 bad-text tables | ~7 | ~7.5 | – | unit table; one bad text per field |
| 7 | F2 100 motions | ~3.5 | ~4 | – | shrink; S5 |
| 8 | F7 drag payload table | ~1.5 | ~1.5 | ~5 | convert via S4 |
| 9 | F8 add-on install restarts | ~2 | ~2 | ~4.5 | delete redundant subtests |
