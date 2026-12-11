# 06 · cljfx lens: shrink review of views, css, subs and UI tests

**Status:** Review (2026-12-09)   **Read at:** `e842569c` (worktree `shrink-review`, branch `shrink-review/review`)
**Lens:** good cljfx code (`docs/CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app`, `docs/STALE_CLOSURES.md`, `docs/CSS_COLOR_SYSTEM.md`, `targeted-ui-testing`).
Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. I ran no tests, no REPL, no kondo (nothing here edits code).

*Ran* (scripts in `/tmp`, outside the repo):
- `/tmp/sr06-dups.py src/laser_show/views 4 70`: every 4-line window (whitespace-normalised) that appears twice or more in `views/`, chained into runs. Most runs it lists are already 01's (consolidation review); the new ones are below.
- `/tmp/sr06-css.py`: each `.class` in a string in `css/*.clj` (494), checked as a whole word against `src/` outside `css/`. 116 unmatched; I sorted them by hand into Modena's, `str`-built, and really dead (F4).
- Greps: `ext-on-instance-lifecycle` (22 sites), native `.setOn*`/`.addListener`/`.addEventFilter` (60), `(fn [_] … events/dispatch!)`, lazy seqs that read a subscription (none found), `defn-` names repeated across `test/laser_show/ui_test` and `test/laser_show/views`.

## 1. Summary

The prior review (`plans/2026-12-07-consolidation-review/01-views.md`, `06-tests-a.md`) covered most of the view copies, and almost all of it is **still open** at `e842569c`: only the learn menus (01 F3, first part) landed. This pass adds what it missed when you look at it as cljfx code. The new items are: one row shell that `parameter_controls.clj` writes eight times, and whose copies disagree on `:min-width`; the zone-map pads re-writing the pad shell that `pattern_pads.clj` already factored; the three dialogs that build the same name-edit header, plus the chain dialogs' "the one selected item" derivation; about 100 lines of CSS that no view names, beyond the classes tech-debt/01 P2 lists (the `.status-dot*` family died when `status_dot.clj` started drawing circles); small table-shaped copies (`status_bar.clj`'s timing items, the cue and show subscription pairs); and two toggle or closure sites that break the doc's own rules. The native listeners and lifecycle wrappers hold up: each of the 22 `ext-on-instance-lifecycle` sites either goes through one of the repo's wrappers or needs the node. No subscription is read lazily. **Verified new saving: ~185 src lines and ~15 test lines here, plus ~100 CSS lines** that belong to tech-debt/01 P2's unused-class test. Of the prior views and UI-test findings, about 760 src and 95 test lines are still open (§ 6).

## 2. Findings (most saving first)

### F1. `parameter_controls.clj`: one param row written eight times, the copies disagreeing. **Med** · Saves ~35 src · *Read*

- **Where:** `views/components/parameter_controls.clj:156-162`, `:213-219`, `:437-444`, `:464-471`, `:518-525`, `:542-548`, `:560-567` (and `:377-381`'s `label` let). Each builds `{:fx/type :h-box :spacing 8 :alignment :center-left :children [{:fx/type :label :text (param-label param-key param-spec) :pref-width label-width :style-class ["label-secondary"]} …]}`.
- **What's wrong:** `:min-width :use-pref-size` is on the label at `:380`, `:470` and `:524` but not at the other five, so a long parameter label is cut off ("Lane…") in a slider, choice, place, ILDA or text row but not in a map-list or step-list row. Copies that disagree are a bug hidden in the boilerplate.
- **Fix:** a private `(param-row {:keys [param-key param-spec label-width]} & controls)` that returns the h-box with the label first, and always `:min-width :use-pref-size` (or never: the owner chooses, though it's really a layout fix). Each site keeps its controls. The boolean row (`:246`) has no label and stays as it is.
- **Saves:** 8 sites × ~7 lines → ~2 each, minus a ~9-line helper ≈ **35** (counted by eye from the `sed` above).
- **Pinned by:** `-n laser-show.ui-test.modulator-editor-test`, `preset-param-editor-test`, `item-effects-test`, `zone-patterns-test` (place and step-list rows), `laser-show.views.components.parameter-controls-test` if present. A visible change only where a label was cut off before.

### F2. Zone-map pads re-write the pad shell that `pattern_pads.clj` already factored. **Med** · Saves ~45 src · *Read, Ran (dups)*

- **Where:** `views/components/zone_map_pads.clj` `map-pad` (`:120-172`) and `cycle-pad` (`:200-253`) each copy the same large pad: `:min-width 110 :pref-width 160 :max-width MAX :min-height 64 :alignment :center :content-display :graphic-only :graphic {v-box of name, state and keys labels}` (*Ran*: 10-line, 8-line and 7-line identical runs at `:141`/`:221`, `:148`/`:228`, `:163`/`:242`). `pattern_pads.clj` already has `shell` (`:95-106`) and `large` (`:108-121`) for exactly this, and its `state-text` (`:61-67`) is the same fn as `zone_map_pads.clj:62-68`.
- **The strips and rows:** `map-strip`/`map-pad-row` (`zone_map_pads.clj:255-289`) and `pattern-strip`/`pattern-pad-row` (`pattern_pads.clj:190-229`) each write the "shown? ⇒ visible, managed, children or []" wrapper, and the row's title label and h-box. They differ in the sub, the title, the gap and a flow-pane vs h-box for the strip.
- **Fix:** move `large` (with `[min pref]` widths as an argument: 90/130 for patterns, 110/160 for maps) and `state-text` into `zone_map_pads.clj`, which `pattern_pads.clj` already requires (it uses `zone-map-pads/redraw-blink!`). `map-pad` and `cycle-pad` then call `large`. A private `pad-row [id title spacing shown? pads]` serves both rows. Keep the two CSS families: tests assert their classes (`zone_patterns_test.clj:290-339`, `zones_test.clj:374`), and 01 F2 merges their rules separately.
- **Saves:** two large bodies (~22 lines each → ~6 each), pattern's `large` and `state-text` move rather than copy, and the two rows go to one helper: **~45 net** (by eye).
- **Pinned by:** `-n laser-show.ui-test.zones-test`, `zone-patterns-test`, `perform-test`; `laser-show.views.zones-desc-test`.

### F3. Dialog headers and the chain dialogs' selection, written three times. **Med** · Saves ~40 src · *Read, Ran (dups)*

- **The name edit:** `dialogs/cue_chain_editor.clj:233-246`, `effect_chain_editor.clj:83-96` and `timeline_cue_editor.clj:82-94` each pass `inline-edit/inline-edit-text` the same `:on-start-edit {:event/type :ui/update-dialog-data :dialog-id X :editing-name? true}` and `:on-cancel {… :editing-name? false}`, and read `(:editing-name? dialog-data false)`. Fix: a `:dialog-id` prop on `inline-edit-text` that builds both events. Each caller then passes `:dialog-id`, `:value`, `:placeholder`, `:editing?` and `:on-commit`: ~6 fewer lines per site.
- **The one selected item:** `cue_chain_editor.clj:205-210`, `effect_chain_editor.clj:67-70` and `tabs/projectors.clj:565-570` (with `cue_chain_editor.clj:45-50` for item effects) each derive `first-selected-id` from `(= 1 (count selected-ids))`, then `chains/find-path-by-id`, then `get-item-at-path`. Fix: one pure `chains/sole-selected [items selected-ids] → [path item]` in `animation/chains.clj` (pure, no subscription, so the subs stay as fine-grained as now). Saves ~4 per site.
- **Footers:** the "⚡ Triggers..." button (`cue_chain_editor.clj:340-351`, `effect_chain_editor.clj:136-144`) is the same apart from `:cell-mode` and a tooltip, and the Close button is written in 9 dialogs (`timeline_cue_editor.clj:25-30` already has it as a def). A `common/close-button [dialog-id]` and a `common/triggers-button [col row mode]` save ~3 each.
- **Seam:** tech-debt/12 P3 owns `inline_edit.clj`, adds `:id-prefix` to these three callers and gives the footers ids (`12-view-components.md:123-129`). Do this in P3, so those lines change once.
- **Saves:** ~18 + ~12 + ~10 ≈ **40 net** (by eye).
- **Pinned by:** `-n laser-show.ui-test.dialogs-test`, `cue-chain-list-test`, `item-effects-test`, `timeline-editor-test`, `projectors-layout-test`.

### F4. ~100 lines of CSS no view names, beyond tech-debt/01 P2's list. **Med** (owned by tech-debt/01 P2) · Saves ~100 css · *Ran*

P2's § 1 names `.button-primary-sm`, `.button-info`, six `.visual-editor-*`, `.badge*`, and the review's `css/cue_chain_editor.clj:94-331` block. `/tmp/sr06-css.py` also finds these, with no whole-word match in `src/` outside `css/` and none of them Modena's or built with `str` (checked by grep, one by one):

| Rule (file:line) | Lines | Why it's dead |
|---|---|---|
| `.status-dot`, `-online`, `-offline`, `-connecting`, `-warning` (`css/components.clj:121-134`) | 10 | `views/components/status_dot.clj:14-23` draws a `:circle` with a `:fill`; no view sets the class any more |
| `.inline-edit-container`, `-label`, `-field` (`css/components.clj:186-213`) | 23 | `inline_edit.clj` uses `dialog-name-label`, `dialog-name-field` and `inline-edit-placeholder` only |
| `.dialog-name-edit` (`:220`), `.panel-content` (`:110`), `.list-item-disabled` (`:97`) | 10 | |
| `.panel-bordered`, `.interactive-item` (`css/theme.clj:193-204`) | 11 | |
| `.container-surface`, `.container-elevated` (`css/layout.clj:124-128`) | 4 | `.container-primary` is used |
| `.btn` (`css/buttons.clj:29-40`), `.button-add` (`:257-266`) | 22 | `toolbar.clj:316` uses `btn-sm` only |
| `.text-tiny` (`css/typography.clj:59`) | 3 | |
| `.rotation-dial-value`, `.scale-value-label` (`css/visual_editors.clj:107-115`) | 8 | |
| `.zone-picker`, `.zone-picker-header` (`css/cue_chain_editor.clj:72-84`) | 12 | `dialogs/common.clj:43` uses `zone-picker-label` only |

- **Fix:** none here. P2's NEW `unused-classes-test` (`01-theme-tokens.md` § 7.6) fails on all of these. Its "≈ 227 lines" estimate is stale: with these it's nearer ~330 (P2's list + ~100). Update its § 1 and estimate.
- **Pinned by:** the test P2 adds; a generated-CSS diff of each module.

### F5. `status_bar.clj`: five timing items as one table. **Low** · Saves ~18 src (~10 after 05 F3) · *Read, Ran (dups)*

- **Where:** `views/status_bar.clj:120-150`. Five `status-item` maps differ only in `:label` and `:value`. Each has `:value-width 56 :monospace? true :size 11`.
- **Fix:** `(mapv (fn [[label us]] {:fx/type status-item :label label :value (format-us us) :value-width 56 :monospace? true :size 11}) [["Base" avg-base-us] …])` in the same `cond->`.
- **Seam:** 05 F3 (Q3 ★) deletes Base and Effects. Do both in one commit.
- **Pinned by:** `-n laser-show.ui-test.status-bar-test`.

### F6. Subscriptions written once for cues and once for shows. **Low** · Saves ~20 src · *Read*

- **Where:** `subs.clj:1228-1238` `cue-zone-refs`/`show-zone-refs`, `:1320-1330` `cue-draw-refs`/`show-draw-refs`, `:1406-1422` `cue-target-explain`/`show-target-explain`. Each pair is the same body over `cue-cell-chain col row` or `show-cue id`. The only other difference is the column level, which is nil for a show.
- **Fix:** key each one by playback key `k` (`[col row]` or `[:show id]`), read through `shows/cue-path` (`timeline/shows.clj:52-58`), which already does this split, with `col` as `(when-not (shows/play-key? k) (first k))`. The granularity stays exactly the same (one entry per cue or show), so this is not a coarser sub. Callers: `cue_chain_editor.clj:106`, `:129`, `:219`; `timeline_editor.clj:705`; `zones-in-use`, `cue-ref-sets` and `show-ref-sets`.
- **Care:** `cue-cell-chain` defaults to `{:items []}` and `show-cue` to nil. Each body already guards with `map?` or `when-let`, so keep that guard.
- **Pinned by:** `laser-show.subs-test` (its zones-in-use and explain cases), `laser-show.views.zones-desc-test`, `-n laser-show.ui-test.zones-test`.

### F7. Small view copies the 4-line scan found, outside 01's list. **Low** · Saves ~25 src · *Ran (dups), Read*

- `tabs/projectors.clj:54-61` `field-label` = `dialogs/add_projector_manual.clj:15-22` `label-cell`. Move one into `views/components/driver_fields.clj`, which both files already require for the driver's fields. −8.
- `djlink_settings.clj:140-142` and `addon_settings.clj:36-39` draw their own status `:circle` beside `status-dot/status-indicator`, and `identify_input.clj:66-68` draws one with a literal `"#2196F3"`. Fold them into `status-indicator`: djlink's `:starting` is its `:connecting`, addon's `:skipped` and `:pending` need two arms. ~−10, and one colour literal fewer (the gate's count only goes down).
- The two `*-sized` wrappers, `cell_trigger_editor.clj:70-73` and `add_projector_manual.clj:145-148`, exist only to put `common/fit-window-to-content!` on the root. A `:fit-to-content?` prop on `dialog-stage` (`dialogs/common.clj:93-129`) replaces both. −6. While there, `dialog-stage`'s `(or modality :none)` and `(or on-close-request …)` are `or` defaults (AGENTS.md): give them once, in the docstring's prop list.

### F8. UI test helpers copied, beyond 06 F4 and tech-debt/09 P5. **Low** · Saves ~15 test · *Ran (name census), Read*

- `bank-button`: `ui_test/dialogs_test.clj:359`, `item_effects_test.clj:73`, `timeline_editor_test.clj:751`. Each finds the `.bank-item-btn` with a given text → `ui/bank-button [text]` in `testfx.clj`. −6.
- `stage-titled`: `dialogs_test.clj:44`, `main_window_test.clj:161`. These are the same body (startsWith vs `str/starts-with?`) → `ui/stage-titled`. −8.
- `set-items!`: `item_effects_test.clj:53`, `preset_param_editor_test.clj:51`. Identical. −3.
- tech-debt/09 P5 already owns the tooltip ×10, undo ×13 and `run` families. 06 F4 owns `note`, `node`, `open-perform!`, `window-showing?`, `circle-cue` and the rest, all still open (§ 6).
- **Pinned by:** each caller's namespace, headless.

### F9. Two sites that break the doc's rules (no saving; they hide a bug). **Med** · *Read*

- `views/components/midi_settings.clj:81-86`: the MIDI "Enabled" check box sends `(if enabled? :input/midi-disable :input/midi-enable)`, which it decides from the value it last rendered. Two clicks before a render send the same event twice (tech-debt/12's "01 #8, as it really is" list misses this one), and the box isn't an `applied-control`, so if the handler refuses, the box isn't put back. Fix: `applied-value/applied-control` with `(fn [on?] {:event/type (if on? :input/midi-enable :input/midi-disable)})`. Add it to tech-debt/12's #8 list.
- `visual_editors/timeline/header.clj:97`, `:111`, `:119`, `:124` and `timeline/inspector.clj:239`, `:369`, `:379`: `:on-action (fn [_] (apply-op! show-id {…}))` where the same file's `op-event` (`header.clj:66`, `inspector.clj:23`) gives the event map. Event maps compare equal across renders, so cljfx doesn't reset the handler, and they follow the doc's "install an event map" rule. This changes no line count: it's the mechanical half of `header.clj:97`'s mute toggle, which tech-debt/12 P7 owns.

## 3. Proposed work

**Quick wins** (S each, views only, one commit each):
1. F1 `param-row`. Files: `parameter_controls.clj`. Run `modulator-editor-test`, `preset-param-editor-test` and `zone-patterns-test`. Risk: low, a visible fix where a label was cut off.
2. F5 together with 05 F3. Files: `status_bar.clj`. Run `status-bar-test`.
3. F7, the three small copies. Files: `projectors.clj`, `add_projector_manual.clj`, `driver_fields.clj`, `djlink_settings.clj`, `addon_settings.clj`, `identify_input.clj`, `status_dot.clj`, `dialogs/common.clj`, the two dialogs. Run `projector-drivers-test`, `settings-test`, `djlink-settings-test`, `setup-dialogs-test` and `trigger-editor-test`.
4. F9's MIDI check box. Files: `midi_settings.clj`. Run `settings-test`, plus a new double-click or refusal check.
5. F8 helpers into `testfx.clj`, after tech-debt/09 P1 (same region). Run the five caller namespaces.

**Medium refactors** (S–M):
6. F2 pad shell. Files: `zone_map_pads.clj`, `pattern_pads.clj`. Run `zones-test`, `zone-patterns-test`, `perform-test` and `zones-desc-test`. Risk: low; ids and classes kept.
7. F3 in tech-debt/12 P3's branch. Files: `inline_edit.clj`, the three dialogs, `dialogs/common.clj`, `animation/chains.clj` (`sole-selected`, pure), `tabs/projectors.clj`. Run `dialogs-test`, `cue-chain-list-test`, `item-effects-test` and `timeline-editor-test`. Risk: low.
8. F6 cue/show subs by playback key. Files: `subs.clj` and four callers. Run `subs-test`, `zones-desc-test` and `zones-test`. Risk: low-med (the empty-cue default).

**Larger** (needs another plan's phase):
9. F4 goes into tech-debt/01 P2: re-estimate it and let its unused-class test find these. No separate work.

## 4. Order and dependencies

- **tech-debt/12 P3** owns `inline_edit.clj` and the chain dialogs' headers and footers: F3 goes in that branch. **P7** owns the timeline toolbar and the mute toggle: F9's second bullet follows it.
- **tech-debt/01 P2** before any CSS merge (01 F2) and F4; **P4** tokenises literals, and F7's `identify_input` dot removes one first.
- **tech-debt/09 P1/P5** own `testfx.clj` and the tooltip/undo/run families: F8 lands after P1 or in P5's branch.
- **05 F3** (Q3) deletes two of F5's five items: one commit.
- **01 (consolidation)**: F2 here and 01 F2's zones CSS family can go in one lane (same feature, different files). F1 here and 01 F7 (`modulator_param_control.clj`'s `field-row`) are siblings: one lane, separate commits. 01 F13 (nil effect → placeholder) touches the same two `parameter-editor` fns as F3's selection helper, so do them in one commit.
- No finding touches the safety stage, an oracle, or the 60 Hz path (`services/`, `backend/`, `idn/`, render fns). `animation/chains.clj`'s `sole-selected` is a new pure fn for views only.

## 5. Rejected candidates (next run skips them)

- **`timeline_editor.clj:758-766`'s size listener → `measured/measured`:** the editor keeps `:width`/`:height` inside its own ext-state `:view`, which its zoom and scroll maths update together. `measured` owns its own ext-state, so using it would split one state into two. Keep it.
- **The other 21 `ext-on-instance-lifecycle` sites:** each is a repo wrapper (`clock-view`, `applied-value`, `commit-field`, `measured`, `gesture`, `key-triggers`), a drag-and-drop install that has to touch the node (`list_dnd`, timeline header, `rig_strip`), or a one-shot node setup (clip bindings, `claim-keys!`, `fit-window-to-content!`, the split divider). None reads a render value later except `inline_edit.clj`'s, which is tech-debt/12 P3's.
- **`driver_fields.clj:56-58`** (`setText` once in `:on-created`): an uncontrolled free-text field, on purpose; a `:text` prop would reset what is being typed.
- **`applied-control`'s `(fn [on?] {…})` on-change fns** (14 sites): by design, kept in `:user-data` and read when the input comes (tech-debt/12 V8).
- **A tooltip helper:** 79 of the 105 `{:fx/type :tooltip …}` maps are already one line. A helper saves ~26 lines and adds an indirection at 105 sites.
- **`filterv some?` children** (37 sites): cljfx refuses nil children, and a helper saves nothing.
- **`hue_canvas.clj` vs `hue_shift_canvas.clj`:** 46 of ~135 lines match, almost all ns forms and imports; the drawing differs.
- **Dialog content shells** (`"dialog-content"` v-box): the sizes differ in each dialog. Only the footers (F3) repeat.
- **Lazy subscription reads:** none. Each `map`/`keep` over `sub-ctx` in a view sits inside an `into`/`mapv` (e.g. `root.clj:248`).
- **Coarser subs** for the `zones-in-use` and `zone-patterns-in-use?` fan-outs: their per-cue parts are the reactivity plans' work (follow-up N9). Kept.

## 6. Prior findings (consolidation review 01 views, 06 tests A, at `e842569c`)

| Id | Status | Evidence |
|---|---|---|
| 01 F1 list senders, toolbar, `with-menu`, `build-style-classes` | still open | `list.clj:85-185` ten `dispatch-*!`, `:202` `build-style-classes`; dup run `:431`/`:482` |
| 01 F2 CSS bases by `merge`, `list.clj:129-145` twice | still open | `css/list.clj:105-145` both forms; `group-depth-0..3` literal |
| 01 F3 learn menus | **fixed** (menus: `trigger-bank/learn-menu-items`, `3facca27`); rows and cell trigger items still open | `vibe_controls.clj:30`/`:107` 11-line run; "Configure Triggers..." `grid_cell.clj:314`, `:437` |
| 01 F4 `effect_param_ui` pass-through | still open | `effect_parameter_editor.clj:44` `custom-param-renderer-internal`; `effect_param_ui.clj:24-32` aliases |
| 01 F5 settings cards | still open | 8-line run in 5 files (`link_settings.clj:132` …) |
| 01 F6 modulatable editor shell | still open | 6-line run `custom_param_renderers.clj:196`/`:392`/`:455` |
| 01 F7 labelled combos, `field-row` | still open | `keyframe_modulator_panel.clj:234`/`:254`; `modulator_param_control.clj:106`… ×5 |
| 01 F8 `text-cells` | still open | 25 `:button-cell` in views |
| 01 F9 `unsaved_confirm` question | still open | 14-line run `:44`/`:89` |
| 01 F10 icon buttons | still open | `now_playing.clj:114`, `timeline_editor.clj:447`, `device_chain.clj:29` |
| 01 F11 MTC chip | still open | `shows.clj:58`, `timeline_editor.clj:471`; `.shows-tc-chip*`, `.tl-mtc-chip*` |
| 01 F12 `clip-section` | still open | `inspector.clj:98`, `:166` |
| 01 F13 placeholder | still open | 13-line run `cue_chain_editor.clj:61`/`effect_chain_editor.clj:45` |
| 01 F14 `show_table` guards | still open | `show_table.clj:274`, `:288`, `:322`, `:383` |
| 01 F15 rename fields | still open (waits for tech-debt/12 P3) | 6-line run `header.clj:139`/`:326` |
| 01 F16 canvas axes | still open | `scale_canvas.clj:76` `draw-axes` |
| 01 "Already planned" dead CSS (tech-debt/01 P2) | still open; list stale | see F4: ~100 more lines |
| 06 F3 `ui_test/vibes_test.clj` empty-cell overlap | not re-checked (unit-side) | – |
| 06 F4 UI kit round 2 | still open | `note` ×4, `node` ×6, `open-perform!` ×3, `circle-cue` ×4, `window-showing?`/`window-open?` ×4, `key-press!` ×2 (`rig_strip_test.clj:48` shares the name, not the body) |
| 06 F5 `isolation.clj` | not re-checked (outside the UI lens) | – |
| tech-debt/09 P5 tooltip/undo families | still open | `tooltip-of` ×5, `tooltip-text` ×5, `undo-count` ×3, `undo-labels` ×3 |

## Verification

- **F1: confirmed, effect overstated** (verify-b): rows differ only when squeezed below preferred width; the colour row `:327` also lacks it.
- **F9 MIDI checkbox: confirmed** for the double event; nothing refuses it today, so the refusal half is overstated (verify-b).
