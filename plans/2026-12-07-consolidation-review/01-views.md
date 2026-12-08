# 01 views: consolidation review (views/, css/)

**Verified:** the larger findings were re-checked at 998732ea in verify-a.md; corrected numbers and verdicts are there and in 00-overview.md § 1.

**Status:** Review (2026-12-07)   **Read at:** `998732ea` (worktree `consolidation-review/review`, `b55800ee` adds only the brief)

Paths are under `src/laser_show/` unless they start with `test/`. Everything is *Read* unless it says *Ran*.

*Ran* (outside the repo, scripts in `/tmp`):
- `clojure -Sdeps '{:paths ["src"]}' -M -i /tmp/cssdup.clj`: it loads every `css/*` module, flattens each registered style map as cljfx/css 1.1.0 writes it (`cljfx/css.clj` `write`: a nested string key is appended to its parent's selector), and lists selectors written twice, identical rule bodies and near-identical ones. 607 rules.
- The same script's class probe: 493 classes, 127 named nowhere in `src/` outside `css/`. Many of those are Modena's own classes or names built with `str`; the real dead ones are tech-debt/01 P2's (see "Already planned").
- A per-file loop of `rg -w` over every public var in `views/` and `css/`: no public var without a caller (the ones used only in their own file are deslop D7's, left alone).

## 1. Summary

The views copy the same shapes many times: nine list event senders that differ by one keyword, six settings cards that rebuild one inline style, four learn menus and two learn rows, five labelled combo boxes in one panel, about 26 combo boxes that spell out `:button-cell` and `:cell-factory` with the same function twice, seven icon buttons, two MTC chips, and two question dialogs in one file. In CSS, cljfx/css maps re-list a whole base rule for each variant, and `css/list.clj` writes three selectors twice. None of this needs a new protocol or macro: each copy goes to a private fn in its own file, or to one small helper in an existing component namespace. **Total, rough: ~950 src lines (~800 view, ~150 CSS), ~0 test lines.** All of it is tier 0 or 1 (view and CSS shape, no saved file, no wire format), behaviour-preserving, and pixel-identical except where a finding names an owner decision (F6, the child order of one editor). The ~230 dead lines of `preset-*` CSS are tech-debt/01 P2's, still valid and not counted here.

## 2. Findings

Ranked by lines saved × confidence. "Saved" is net of the helper the finding adds.

### F1. `views/components/list.clj`: nine event senders, six toolbar buttons and two menu wrappers written out by hand. **Strong** · ~120 src · S · low

- **Senders** `list.clj:85-185`: `dispatch-delete-selected!`, `-copy-selected!`, `-cut-selected!`, `-paste-items!`, `-create-empty-group!`, `-group-selected!`, `-ungroup!`, `-toggle-collapse!`, `-commit-rename!`, `-set-enabled!`. Each one destructures the list's address (`{:component-id :items-path :on-change-event :on-change-params}`) and builds `{:event/type … <same four keys> …}`, sometimes with `:item-id`, `:new-name` or `:enabled?`.
  - **One home:** a private `(send! event-type address extra)` that does `(events/dispatch! (merge {:event/type event-type} (select-keys address [:component-id :items-path :on-change-event :on-change-params]) extra))`. That is ~6 lines in place of ~100.
  - Two senders leave out `:component-id` (`toggle-collapse`, `set-enabled`). Their handlers (`events/handlers/list.clj:295`, `:316`) read only the keys they use, so the extra key changes nothing.
  - `list-action` (`:286-297`) and the key filter (`:660-697`) then call `send!`.
- **Toolbar buttons** `list.clj:536-555` (New, Group) and `:614-655` (Copy, Cut, Paste, Delete): six 9-line button maps that differ by id, text, icon, tooltip, `:disable`, action and class. One private `(tool-button id text icon tip disable action)`, with Delete passing its danger class. Saves ~35.
- **Menu wrappers** `:428-436` and `:483-491`: the same `:label` wrapper with `:graphic-only`, transparent, that carries the `:context-menu`. A private `with-menu` saves ~8.
- **`build-style-classes`** `:202-209` re-implements `cond->`. The four callers (`:211-247`) become `cond->` forms the way `grid_cell.clj:33-42` already writes them. Saves ~8.
- **Pinned by:** `laser-show.ui-test.cue-chain-list-test`, `item-effects-test`, `clipboard-test`, `zones-test`, `projectors-layout-test` (the list's ids and keys), and `laser-show.events.list-handlers-test`.

### F2. CSS rule families re-listed per variant, and three selectors written twice. **Strong** · ~150 src (css) · S–M · low (pixel-identical by construction)

cljfx/css takes plain maps, so a variant can be `(merge base {…})` in the module's `let`. Today each variant re-lists every property.

| Site | What repeats | One home | ≈ saved |
|---|---|---|---|
| `css/list.clj:106-127` vs `:129-145` | `.group-header-drop-before/-after/-into` nested under `.group-header` produce exactly `.group-header.group-header-drop-*`, which `:129-145` then writes again with identical bodies (*Ran*: "same selector twice … true" ×3) | delete `:129-145` | 18 |
| `css/list.clj:147-171`, `:193-205`, `:257-267` | `group-depth-0..3`, `group-indent-0..3`, `group-name-depth-0..3`, `item-indent-0..3`: 16 rules that differ only by `d` | `(into {} (for [d (range 4)] …))`, as `list.clj:190` `depth->class` already caps d at 3 | 20 |
| `css/zones.clj:101-136` vs `:220-261` | the `.zone-map-pad` and `.pattern-pad` families: base, -large, -small, -name, -state, -keys, -active, -pending, :blink, -learning. Identical but for the large pad's padding (`[6 10 6 10]` vs `[6 8 6 8]`) (*Ran*: 7-prop and 4-prop bodies identical) | a private `(pad-rules prefix large-padding)` merged twice | 35 |
| `css/buttons.clj:150-262` | `.button-primary/-secondary/-danger/-warning` (and the dead `-primary-sm`, `-info`): the same 5 props and the same `:disabled` triple ×6 | `action-button` base map + a 2–3 line diff each | 45 |
| `css/buttons.clj:54-78`, `:80-100`, `:127-149` | `.transport-btn`/`-active`, `.tab-btn`/`-active`, `.modulator-toggle`/`-active`: each active rule copies its base | `(merge base {…})` | 20 |
| `css/vibes.clj:70-98`, `:123-133` | `.vibe-auto`, `.vibe-show-lock` (10 identical props) and `.vibe-back-to-show` (9 of 10) | one `header-button` map | 18 |

- **Pinned by:**
  - `laser-show.css.colour-literals-test`: the counts only go down, because literals leave copies.
  - `laser-show.css.theme-test`.
  - The UI tests that assert classes: `zone-patterns-test:290-339`, `zones-test:374`.
  - A one-off probe that diffs the generated CSS text before and after is the real proof, and costs nothing: `(slurp (::css/url m))` for each module.

### F3. Learn: four menus, two rows and two cell trigger menus. **Strong** · ~100 src · S · low

- **Pad menus.** These are the same three items (Learn control… / Cancel learning / Clear control), with ids `<node>-learn`, `<node>-cancel-learn`, `<node>-clear`:
  - `pattern_pads.clj:66-95`
  - `zone_map_pads.clj:91-117` (`pad-menu`)
  - `zone_map_pads.clj:193-212` (`cycle-menu`, the same fn without "Edit maps…")
  - `vibe_pads.clj:87-104`

  Each copy differs only by `target-action`, the clear event and what comes before or after. **One home:** a public `learn-items [node-id target-action document-id learn learning? bindings clear-event]` in `views/components/trigger_bank.clj`, which these pads already require for `bindings-text`. `zone_map_pads`' two menus then become one fn. Saves ~45.
- **Rows.** `vibe_controls.clj:21-60` `control-row` and `:99-140` `fader-row` are the same 40-line row. They differ in their subscription, the waiting text ("Press a key…" / "Move a fader…"), the binding label fn, `:capture :continuous` and the clear event. One private builder takes those as data. Saves ~35.
- **Cell trigger menus.** `grid_cell.clj:297-322` (cue) and `:440-462` (effects) are the same four trigger items (Cancel Learning Trigger / Learn Trigger… / Clear Triggers / Configure Triggers…). They differ only in `:trigger-cue`/`:trigger-effect`, `:cell-mode` and one id. A private `trigger-items [context kind col row …]`. Saves ~22.
- **Why now:** controls-map p4 (proposed) rewrites exactly these words at eight sites (`plans/2026-12-03-controls-map/00-plan.md:358-366`). After F3 it edits two fns.
- **Pinned by:** `zone-patterns-test`, `zones-test`, `vibes-test`, `perform-test`, `grid-test`, `laser-show.views.components.grid-tab-test`, `app-lifecycle-test` (its `configure-triggers-menu-item`).

### F4. `effect_param_ui.clj` and `effect_parameter_editor.clj`: a pass-through layer and a nine-way repeated case. **Strong** (deletion test) · ~70 src · S · low

- `effect_parameter_editor.clj:44-65` `custom-param-renderer-internal` only renames props. Its one caller (`:181-194`) can put the same map straight on `effect-param-ui/custom-param-renderer`. Deleted, nothing reappears. Saves ~20.
- `effect_param_ui.clj:24-32` re-exports `params-vector->map` and `modulatable-param-controls-list` as aliases. Each has one caller (`effect_parameter_editor.clj:100`, `:190`), which can require `parameter-controls` and `modulator-param-control` directly, as `projectors.clj:382`, `step_grid.clj:384` and `preset_param_editor.clj:35` already do. Saves ~9.
- `effect_param_ui.clj:131-212`: nine `case` branches each repeat `:fx/key canvas-fx-key :current-params current-params :fx-key canvas-fx-key`, and four repeat `:enable-modulator? … :param-spec … :modulator-event-base …`. Build a `common` map once and `merge` each branch's own keys. Saves ~25.
- `:214-226`: the default branch and the `:numeric` else-branch are the same `param-list-type` map. It can be written once. Saves ~6.
- `:84-88`: `actual-mode`'s first and last `cond` arms are the same expression. It reduces to `(if (and has-modulators? (not single-param-visual-editor?)) :numeric (or ui-mode …))`. Saves ~3.
- With the internal fn gone, `effect_param_ui.clj` has one src caller. Folding it into `effect_parameter_editor.clj` would delete one more ns header and docstring (~20) and is **Worth exploring**. `child_context_retention_test.clj:228` names `effect-param-ui/custom-param-renderer` and would follow.
- **Pinned by:** `laser-show.views.child-context-retention-test`, `-n laser-show.ui-test.item-effects-test`, `preset-param-editor-test`, `modulator-editor-test`, `transform-clamp-test`.

### F5. Settings cards: six copies of the card shell and its header. **Strong** · ~55 src · S · low

- **The shell.** It is the same 6-line inline `:style` (bg-primary, padding 16, radius 8, `css/border`) plus the same header h-box (16-px bold title, spacer, the section's own controls) in five places:
  - `link_settings.clj:130-151`
  - `djlink_settings.clj:107-139`
  - `midi_settings.clj:64-86`
  - `osc_settings.clj:69-84`
  - `addon_settings.clj:64-89`

  `keyboard_settings.clj:28-39` builds the same card from `.card` with a radius override and `header-primary`. That class's props are exactly the inline title's (`css/typography.clj:20-23`).
- **One home:** a private-to-views `settings-card [{:keys [id title header-right children]}]`. It can't live in `views/tabs/settings.clj`, which requires every section. Put it beside `status-dot`, in a new 15-line `views/components/settings_card.clj`, or in `text.clj`. Its look is `.card` with radius 8 and padding 16: one `.settings-card` rule in `css/components.clj`, because `.card`'s `border-default` is `css/border`'s #505050 (`theme.clj:27`, `:57`).
- `views/tabs/settings.clj:42-69`: the three group titles ("EXTERNAL SYNC", …) repeat one 4-line style. One private fn. Saves ~8 more.
- **Pinned by:** `laser-show.ui-test.settings-test`, `djlink-settings-test`, `toolbar-test`, `laser-show.views.components.link-settings-test`, `osc-settings-test`.

### F6. Single-parameter visual editors: one shell written three times. **Worth exploring** · ~60 src · S · low (one owner choice)

- **The copies:**
  - `custom_param_renderers.clj:180-239` `rotate-visual-editor`
  - `:425-481` `hue-visual-editor`
  - `:483-546` `hue-shift-strip-visual-editor`

  Each builds the same v-box: `mod-param/visual-editor-modulator-header`, `visual-editor-modulator-params` while modulated, a hint while not, the canvas with its `on-…-change` nil while modulated, and a monospace readout "X: (modulated)" / `format`.
- **One home:** a private `modulatable-editor [{:keys [param-key current-params param-spec hint readout canvas enable-modulator? modulator-event-base]}]`, where `canvas` is a fn of `[static-value modulated?]`. Each editor then shrinks to ~12 lines.
- **Owner choice:** hue-shift puts the modulator params *after* its canvas (`:522-527`), while the other two put them before. Unifying either keeps hue-shift's order as a flag or moves its params up, a visible change.
- Also: `translate-visual-editor` (`:40-85`) and `scale-visual-editor` (`:241-291`) share the hint + canvas + two-label readout without the modulator. Folding them in too is **Speculative**.
- tech-debt/12 P2 edits `scale-visual-editor`'s Uniform box (`:285-290`). That hunk is separate.
- **Pinned by:** `modulator-editor-test`, `preset-param-editor-test`, `keys-test` (its canvas descs), `set-color-picker-test` (unchanged).

### F7. Labelled control rows: five combos in one panel, five label blocks in another. **Strong** · ~75 src · S · low

- `visual_editors/keyframe_modulator_panel.clj` has five copies of the same 18-line shape, an `h-box` of label, `applied-control` and `:combo-box` with its two cell fns:
  - `:113-134` `driver-dropdown`
  - `:136-157` `edge-behavior-dropdown`
  - `:230-250` time unit
  - `:252-270` loop
  - `:272-285` restart on

  A private `labelled-choice [{:keys [label id width items text address value on-change disable]}]` saves ~50.
- `modulator_param_control.clj` has the same 7-line label (`:text label :pref-width 90 :style-class ["text-small"] :style "-fx-text-fill: #909090;"`) five times: `:110-115`, `:146-151`, `:175-180`, `:197-201` (a variant style), `:215-220`. With the h-box around it, a private `(field-row label control)` saves ~30.
  - It also halves those rows' share of the colour-literal baseline (4 × `#909090`), which tech-debt/01 P4 then tokenises once.
- **Pinned by:** `modulator-editor-test` (`keyframe-driver`, `keyframe-time-unit`, `keyframe-loop-mode` ids), `laser-show.views.components.modulator-param-control-test`, `keyframe-modulator-panel-test`.

### F8. Combo boxes write each cell fn twice. **Strong** (≥ 3 copies) · ~45 src · S · low

- About 26 `:combo-box` maps write `:button-cell f :cell-factory {:fx/cell-type :list-cell :describe f}` with the same `f`, often inlined twice.
  - *Read*, by `rg -A4 ":button-cell"` over views. The sites include `parameter_controls.clj:223-225`, `modulator_param_control.clj:90-92`, `:160-162`, `:522-523`, `driver_fields.clj:44-46`, `group_matrix.clj:49-51`, `zone_maps_panel.clj:162-163`, `confirm.clj:42-44`, `quantize_settings.clj:71-73`, `add_projector_manual.clj:36-38`, `rekordbox_import.clj:233-243`, `timeline/inspector.clj:134-135`, `:378-380`, `toolbar.clj:88-93`, `dialogs/common.clj:53-58`, and the five in F7.
- **One home:** a public `(text-cells desc text-fn)` in `views/components/text.clj` (it already holds the shared text helpers). It assocs both from one `(fn [x] {:text (text-fn x)})`.
  - The two sites whose button text differs from the list's (`rekordbox_import.clj:128-130` "Pick a show…", `keyframe_modulator_panel.clj:368-370` "Select Zone") keep theirs.
  - A fresh fn per render, as today: no change in what cljfx sees.
- **Trigger pickers.** `toolbar.clj:59-93` `trigger-mode-selector` and `dialogs/common.clj:27-62` `trigger-mode-dropdown` are the same picker over two option lists (deslop §3.7 #9 named it and left it). With `text-cells` and one `{:id :name}` option reader each, ~10 more lines.
- **Pinned by:** every UI test that picks from a combo. Run the four nearest: `modulator-editor-test`, `rekordbox-import-test`, `toolbar-test`, `dialogs-test`.

### F9. Question dialogs: `unsaved_confirm.clj` writes its body twice. **Strong** · ~45 src · S · low

- `unsaved_confirm.clj:28-66` `rig-confirm-content` and `:68-112` `unsaved-confirm-content` are the same v-box (same id, sizes, classes, message label, detail label, button row of Cancel / danger / primary). They differ only in four texts and the third button's id and event.
  - One private `(question {:message :detail :discard-text :ok {:id :text :event}})` saves ~35.
- `confirm.clj:50-96` is the same layout with optional details and choice. Moving `question` to `dialogs/common.clj` for all three is Worth exploring, ~10 more lines.
- **Pinned by:** `main-window-test`, `rig-report-test` (`unsaved-retry`, `unsaved-save`), `dialogs-test`, `keyboard-trigger-test`.

### F10. Seven icon buttons. **Strong** · ~40 src · S · low

- The same `{:fx/type :button :style-class ["button" "tl-icon-button"] :focus-traversable false :graphic {fa/icon …} :tooltip …}` is built at:
  - `now_playing.clj:104-115` `icon-button`
  - `timeline/device_chain.clj:29-37` `card-button` (icon size 10)
  - `timeline_editor.clj:634-642` `icon-button`
  - `timeline/header.clj:436`
  - `timeline/inspector.clj:351`, `:362`
  - `timeline/recording.clj:102`
- **One home:** a public `icon-button` with `:size`, `:disable`, `:visible` and `:id` optional. `now_playing.clj`'s has the most props.
  - Its home must be a ns all four files can require without a cycle. `views/components/text.clj` works, or a new `views/components/buttons.clj` of ~15 lines. Keep `toggle` (`timeline_editor.clj:644-652`) local: one file.
  - The `:or {visible true}` in `now_playing.clj:105` goes with it. Give `:visible` only where it varies.
- **Pinned by:** `now-playing-test`, `timeline-editor-test`, `shows-cdj-views-test`, `timeline-record-test`.

### F11. The MTC chip: two components and two CSS families. **Strong** · ~25 src (13 view, 14 css) · S · low (one tooltip word)

- **Views.** `tabs/shows.clj:56-68` and `timeline_editor.clj:656-668` are the same component: `subs/mtc-status`, `(or state :stopped)`, "MTC —", and the tooltip `case`. They differ in the id and the running tooltip ("MIDI timecode is coming in" / "Following MIDI timecode").
- **CSS.** `css/shows.clj:73-87` `.shows-tc-chip*` and `css/timeline.clj:33-47` `.tl-mtc-chip*` are identical (*Ran*: a 6-prop body matches; the state rules too).
  - `show_table.clj:302` and `now_playing.clj:147`, `:155` use one family each.
- **One home:** a public `mtc-chip [{:keys [fx/context id]}]` (in `now_playing.clj`, which both tabs already show, or beside F10's helper), and one CSS family kept in `css/timeline.clj`.
- **Owner choice:** the two running tooltips become one. ★ "Following MIDI timecode".
- **Pinned by:** `timeline-editor-test` (`timeline-mtc-chip`), `shows-tab-test`, `now-playing-test`.

### F12. `timeline/inspector.clj`: `clip-section` copies `timing-grid`. **Strong** (exact copy) · ~18 src · S · none

`inspector.clj:109-128` is `timing-grid` (`:150-171`) with `"Length"`: the same ids `timeline-clip-start` and `-length`, the same ops. It becomes `(timing-grid show-id clip "Length")`. **Pinned by:** `laser-show.views.components.visual-editors.timeline.inspector-test`, `timeline-editor-test`.

### F13. The "PARAMETERS / Select an effect" placeholder, three times. **Worth exploring** · ~20 src · S · low

- `effect_chain_editor.clj:50-60` and `cue_chain_editor.clj:62-73` each branch on "no selected effect" and build the same placeholder that `effect_parameter_editor.clj:176-201` already draws when `effect-def` is nil.
- If `effect-parameter-editor` accepts a nil `:effect`, both branches go.
  - Everything it reads off a nil effect is nil-safe: `(:keyframe-modulator nil)`, `(:params nil {})`, `transform-advanced/control` returns nil without `:transforms-xy?`.
  - One prop changes: it would mount `keyframe-modulator-panel` only `(when effect-def …)`, as today.
- **Pinned by:** `dialogs-test`, `item-effects-test`, `cue-chain-list-test`.

### F14. `show_table.clj`: eight one-line defs and four row guards. **Strong** · ~15 src · S · none

- `show_table.clj:378-385`: the eight `describe-*` `partial` defs exist only to be named once in `columns` (`:398-409`). `columns` is itself a `def`, so `(partial text-cell :title)` inline keeps one fn per column for the process.
- `:273`, `:287`, `:312`, `:373`: the same `(if (nil? (:id row)) no-row …)` guard. One `(defn- for-rows [f] (fn [row] (if (nil? (:id row)) no-row (f row))))` covers all four.
- **Pinned by:** `shows-tab-test`, `laser-show.views.components.show-table-test`.

### F15. Rename text fields, four times. **Worth exploring** · ~25 src · M · low

- Track and take rename (`timeline/header.clj:126-143`, `:314-331`) build the same text field: Enter applies and clears `:renaming-id`, Escape cancels.
- `list.clj:309-331` `rename-text-field` and `inline_edit.clj:22-50` are the same idea through other channels.
- tech-debt/12 P3 already rewrites the last two to apply on blur. Do F15 after P3, so the header's pair takes P3's rule and shares one field, a private one in `header.clj` at least: ~12 lines there alone.

### F16. Canvas axes, drawn twice. **Speculative** · ~7 src · S · none

`visual_editors/scale_canvas.clj:76-83` and `spatial_canvas.clj:51-59` draw the same axes and origin dot from an origin `[ox oy]`. A `ci/draw-axes!` in `canvas_interaction.clj`, beside `draw-background!`, would hold it. The two grids differ (fixed step vs world step), so keep them.

### Already planned (not counted)

- **Dead CSS: tech-debt/01 P2 (01 #10). Still valid, not stale.** At `998732ea`:
  - `css/cue_chain_editor.clj:100-328` (the whole `preset-*`, `mini-effect-*`, `cue-chain-separator` and `cue-chain-hint` block, ~230 lines) is named nowhere in `src/`, `test/` or `dev/` (*Ran*: `rg`). P2's § 1 doesn't list it; it is the largest single deletion P2 will make.
  - Also dead: `.panel-surface` (`css/layout.clj:36-41`, and identical to `.panel-primary`); the `.badge*`, `.button-primary-sm`, `.button-info` and `.visual-editor-*` classes that P2 names.
  - After P3 sets `:bg-disabled` to `:grey-40`, `colors/desaturate` (`css/colors.clj:143-157`) has no caller: P3 should delete it too.
- tech-debt/12 P4 deletes `root.clj`'s `layout-config` env and `title_bar.clj`'s aliases. They are still there (`root.clj:57-62`).
- deslop D7 declined `defn-` for vars used only in their own file. Not re-proposed.

## 3. Proposed work

**Quick wins (S, one commit each, no owner input):**
1. F2's list and vibes parts:
   - Delete `css/list.clj:129-145`. Generate the 16 depth/indent rules.
   - Write one `header-button` map in `css/vibes.clj`.
   - Run a generated-CSS diff probe, then `colour-literals-test`.
2. F12 (inspector `timing-grid`) and F14 (`show_table`).
3. F4 without the ns merge. Run `child-context-retention-test` and `item-effects-test`.
4. F9 (`unsaved_confirm` `question`). Run `main-window-test` and `rig-report-test`.
5. F1 (list senders, toolbar buttons, `with-menu`, `cond->`). Run `cue-chain-list-test`, `clipboard-test` and `list-handlers-test`.

**Medium (S–M, one lane, views only):**
6. F10 + F11: one `icon-button` and one `mtc-chip`, then one CSS chip family. Owner: the tooltip wording (★ "Following MIDI timecode").
7. F8 + F7: `text/text-cells`, `labelled-choice` and `field-row`. Do it in this order so F7 uses F8.
8. F3: `trigger-bank/learn-items`, the vibe learn row and the cell trigger items. Land before controls-map p4.
9. F5: `settings-card` and the `.settings-card` rule.
10. F2's buttons and zones parts, after tech-debt/01 P2 (P2 deletes two of the button variants first).

**Larger / needs a choice:**
11. F6 (modulatable editor shell). Owner: hue-shift's child order (★ keep it as a flag, no visible change).
12. F13 (nil effect → placeholder), and folding `effect_param_ui.clj` into `effect_parameter_editor.clj` (F4's last bullet).
13. F15, after tech-debt/12 P3.

Each step runs only its named test namespaces plus `clj -M:kondo --lint src/laser_show/views src/laser_show/css`. None touches `animation/`, `routing/` or `services/`, so no contact sheet is needed.

## 4. Order and dependencies

- **tech-debt/01** (theme tokens):
  - P2 deletes dead classes. Do F2's buttons part after it, so no dead rule is refactored.
  - P3/P4 tokenise literals line by line. F2, F5 and F7 reduce the literal count, which the gate allows. Land F5/F7 before P4, so P4 tokenises one site instead of five.
- **tech-debt/12** (views): P3 owns `inline_edit.clj` and `list.clj:309-331` (rename), so F1 must leave `rename-text-field` alone and F15 waits for P3. P2 edits `custom_param_renderers.clj:285-290`, F6 other hunks. P7 owns `timeline_editor.clj` toolbar ids, and F10 touches only `icon-button`'s definition.
- **controls-map p4** (proposed): F3 first, so its word changes land in two fns.
- **02 events/state:** F1 sends the same events, with one extra harmless key. No handler change.
- **08 cross-cutting** (copies that leave this area, for 08 to weigh):
  - The 1–65535 port check is still written five times: `views/components/commit_field.clj:13-18`, `events/handlers/projector.clj:286-288`, `:316-318`, `events/handlers/input.clj:180`, and `output/lsps.clj:111` (deslop §3.7 #8).
  - `{:event/type :timeline/apply-op :show-id … :op …}` is built by private `op-event`/`apply-op!` pairs in `timeline/header.clj:35-36`, `:66-67`, `timeline/inspector.clj:22-26` and `show_sync.clj:68`. These are two-line fns: only worth a home if the timeline events get a constructor in `timeline/` anyway.

## 5. Rejected

- **Moving every inline `:style (str …)` to a class** (117 sites in views): most go one line to one line, and tech-debt/01 P4 owns their colours. Only the multi-line shells (F5) save lines.
- **One `param-slider` for parameters and modulator fields** (`parameter_controls.clj:125-183` vs `modulator_param_control.clj:98-136`): the event keys (`:param-key` vs `:mod-param-key`, `:mod-param-min`), ids, widths and label styles all differ. A merged fn needs ~10 props and saves less than it costs. Only the label block is shared (F7).
- **Vibe colour swatches vs the zone group editor's** (`tabs/vibes.clj:117-129`, `dialogs/zone_group_editor.clj:26-74`): buttons in an h-box vs regions in a flow pane with a hex field. Different controls; a shared fn saves under 10 lines.
- **`preset_bank.clj` and `effect_bank.clj` as pass-throughs over `tabbed-bank`:** each owns its tab data, its subscription (effects) and its defaults. Deleting them would move that into four callers. `effect-bank-tab-definitions-with-zone` as a `conj` saves 4 lines, too small to do alone.
- **The 17 `css/core.clj` accessor fns:** one line each, and every view calls them. A map lookup would touch ~150 call sites for ~30 lines.
- **Deriving `css/core/all-stylesheet-urls` from `css/reload.clj`'s discovery:** order matters (theme first), and the list is 16 lines.
- **`dialogs/common.clj` `dialog-stage`, `status-dot`, `applied-value`, `commit-field`:** already the one home for their concern.
- **`grid_cell.clj`'s copy and paste menu items** (`:277-295`): their words are controls-map p4's and audition/p1's, and the cue and effects lists differ in what they offer. Only the identical trigger part is in F3.
- **`step_grid.clj` `small-button`/`caption` and `zone_maps_panel.clj` `field-label`/`row`:** local families with one file each. Kept.
- **Splitting `timeline_editor.clj` (1,069 lines; `editor-body` 161 and `toolbar` 129 lines):** tech-debt/12 P7 owns it, after performance-recording T2. F10 and F11 take ~25 lines out of it first.
- **`apply-op!`/`op-event` pairs in the timeline views:** two-line fns. A shared ns costs more (see §4 for 08).
- **Not read in depth** (no finding, no rejection): `preview.clj`, `safety_editor.clj`, `rig_strip.clj`'s card sections, `title_bar.clj`, `zone_pattern_editor.clj`, `step_grid.clj`'s gestures, `canvas_interaction.clj`. The next pass should start there.
