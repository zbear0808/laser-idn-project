# 01-views: repo deslop survey (views/, css/, subs.clj)

**Status:** Review (2026-12-07)   **Last verified against:** 1ce078bf
**Depends on:** none   **Supersedes:** none   **Related findings:** the plan is `00-overview.md` in this folder

Read at `1ce078bf` (branch `repo-deslop/plan`, base origin/master `39169412`). Everything here is *Read* unless marked *Ran*. *Ran*: kondo on `src/laser_show/views src/laser_show/css src/laser_show/subs.clj` (0 errors, 0 warnings, one info: `rig_strip.clj:411` redundant nested `+`), plus greps.

Paths below are under `src/laser_show/` unless they start with `test/`.

## 1. Counts per category

| # | Category | Total sites | Slop | Keep (by kind) | Bug |
|---|---|---|---|---|---|
| 2 | Public docstrings that restate the name or describe a workaround | ~86 short public docstrings looked at | ~20 restate the name, 1 describes a workaround | the rest: css/core accessors name the colour's role (KEEP) | 0 |
| 3 | `or` defaults: `(or x literal)` 236, `:or {}` maps 23, `get-in … default` in subs 19, so **~278** | | **~140** (REQUIRE ~70, MOVE ~70) | ~135: KEEP-NIL ~85 (display fallbacks, optional labels, `(or x "")` texts), component prop defaults ~20, KEEP-READER 7, KEEP-CHAIN ~8 | 2 (+1 unclear) |
| 4 | Literals for named values | 7255 ×3, fps 30 ×6, label width 80 ×10, canvas 280 ×10, group grey ×11, translate bounds ±2.0 ×12, ±10.0 ×4 | ~55 | colour hex literals in general are already ratcheted by `laser-show.css.colour-literals-test` (51 in views, 156 in css); not counted again here | (see §2) |
| 5 | Dead code kondo misses | 10 dead public subs, ~25 dead component options, 63 public fns used only in their own file | 35 dead; 63 should be `defn-` (nit) | – | 0 |
| 6 | Nesting ≥6 or `(if a (if b …))` | ~3 real (the rest of the 40 grep hits are false positives) | 3 | – | 0 |
| 7 | Copies | 9 groups | 9 | – | 2 of them disagree (bugs 1 and 2) |
| 8 | Hand-written finite checks | 6 | 3 | 3 (preview's per-point `Double/isFinite`; type checks between a number and a modulator map) | 1 (bug 3) |
| 9 | Pass-throughs | 1 | 1 | – | 0 |
| 10 | Test slop | out of area (pointers in §3.10) | – | – | – |

## 2. Bugs

**B1. The keyframe modulator's defaults: what the panel shows is not what plays (should-fix, Read).**
- Panel: `views/components/visual_editors/keyframe_modulator_panel.clj:441` `period 4.0` (and `:220` `(or period 4.0)`), `:445` `edge-behavior :clamp` (and `:147` `(or edge-behavior :clamp)`).
- Render: `animation/keyframes.clj:18-19` `:or {period 1.0 …}`, and `:117-119` gives a missing `:edge-behavior` `:wrap` for a time driver.
- Constructor: `events/handlers/keyframe.clj:122-128` writes every key (`:period 4.0 :edge-behavior :clamp`). Its ns docstring example (`:13-19`) leaves out `:driver` and `:edge-behavior`.
- What the user sees: a config missing those keys (one from a file, or written around the handler) shows "4 beats, Clamp" in the panel, but it plays at 1 beat and wraps.
- Fix: one `keyframes/default-config` in `animation/keyframes.clj`. The handler merges it, and the file reader fills it. The panel's and the render's defaults are then deleted. Write a failing test first (`laser-show.animation.keyframes-test` plus a panel assertion). The fix touches `animation/`, so take a contact sheet before and after.

**B2. A zone group with no `:color` gets three different greys (nit, Read).**
- `#808080`: `views/tabs/zones.clj:42`, `:320`; `views/components/preview.clj:360`, `:422`; `views/dialogs/zone_group_editor.clj:64`, `:73`, `:83`; `routing/rig.clj:97` (All); `events/handlers/zone_groups.clj:37`, `:58`, `:272`.
- `#666666`: `views/components/visual_editors/custom_param_renderers.clj:442` (the Zone Selector swatch).
- `#888888`: `views/components/zone_chips.clj:51`, the All that `zone-options` makes up. It also copies rig.clj:97's All by hand.
- The rig file reader (`state/rig_file.clj`) never fills in `:color`, so a hand-edited or older file reaches all of these fallbacks.
- Fix: `rig/default-group-color`, filled in once where groups enter (the rig-file read, `rig.clj:581`). `zone_chips.clj:51` uses `(get rig/built-in-groups :all)` (or whatever the var at rig.clj:97 is called). The views then read `(:color g)` with no fallback.

**B3. The param slider's stored value: two copies disagree on NaN (should-fix, Read; unverified whether NaN can reach state).**
- `views/components/parameter_controls.clj:119-122` takes `(number? current-value)`, so NaN or Inf reaches the slider and the field.
- `views/components/modulator_param_control.clj:391-393` reads the same value with `cue-timing/finite`, so a bad value falls back to `:default`.
- `custom_param_renderers.clj:56-57` (`number?` on x/y) has the same gap.
- Fix: one `static-value` helper (finite, then the default) used by all three.

**Unclear call: the timeline folder row's colour.** Folder rows have `:color nil` (`timeline/layout.clj:36-44`, where only leaf tracks get a colour). The views fill it with three different fallbacks: `timeline_editor.clj:80` `#5BA5F5` (the insert marker), `:257` `#808080` (the drop ghost), `timeline/header.clj:273` `#555555` (the header strip). This may be on purpose. If it isn't, one theme colour fixes it.

## 3. Slop per category

### 3.2 Docstrings
- The name restated: `subs.clj` `can-undo?` "Check if undo is available.", `can-redo?`, `preview-grid-layout` "Get the current grid layout…", `preview-grid-cells`, `trigger-definitions`, `trigger-runtime`. Also `views/toolbar.clj` `toolbar` "Main toolbar component.", `beat-square`, and `views/status_bar.clj` `project-status`.
- `views/components/show_table.clj` `show-table` "The Shows table." and the five "The X dialog window." docstrings: `cue_chain_editor`, `effect_chain_editor`, `zone_group_editor`, `add_projector_manual`, `cell_trigger_editor`.
- Others: `midi-settings-section`, `addon-settings-section`, about 20 in all.
- Fix: delete them, or say something the name doesn't.
- A workaround: `views/components/parameter_controls.clj:103-105` and `:113` ("Defensively handles modulator config maps … edge cases where keyframes/modulation state gets out of sync"). Say what it does instead ("a modulator map shows its static value"), or find why the state goes out of sync.

### 3.3 `or` defaults (SLOP), by group
1. **Timeline editor view and prefs (~17, SLOP-MOVE).**
   - The defaults are written three times: `state/domains.clj:233-238` (literals, with `300.0` where `layout/default-detail-height` exists), `events/handlers/timeline.clj:41-52` (`default-view`, `default-prefs`), and inline in `views/components/visual_editors/timeline_editor.clj:892` (`snap` merge), `:894` (`:inspector-open? … true`) and `:899` (`:ruler-mode … :bars`).
   - `subs.clj:219-227` `timeline-ui` already merges the view defaults. Even so, `timeline_editor.clj:891` repeats them with `:or`, and then `(or cursor-beat 0.0)` appears at `:227`, `:402`, `:456`, `:518`, `:604` (tail), `:615` and `:1037`, and `(or selection #{})` at `:421`, `:977` and `timeline/gesture.clj:59`.
   - More of the same: `:1046` is the third link of a chain whose second link always holds the value, and `timeline/browser.clj:40` and `:59` give the prefs' tab defaults again.
   - Fix: move `default-view` and `default-prefs` into a pure `timeline/` ns, with domains.clj and the handler referring to it. Then delete every view-side default.
2. **Shows tab UI (4, SLOP-MOVE, already moved).** `subs.clj:2731-2733` and `:2738` repeat `domains.clj:244-245`. Delete them.
3. **Bank tabs (~14).**
   - `views/components/preset_bank.clj:44` (`:geometric`) and `:45` (on-tab-change; both callers pass it, so SLOP-REQUIRE).
   - `effect_bank.clj:55` (`:shape`), `dialogs/cue_chain_editor.clj:36`, `dialogs/effect_chain_editor.clj:28` and `timeline/browser.clj:40`, `:59`.
   - The handlers repeat them too: `events/handlers/cue_chain.clj:53`, `:124` and `effects.clj:93`.
   - `:active-effect-tab` has no default in `domains.clj:186-191`: add `:active-effect-tab :shape` there.
   - `views/components/tabbed_bank.clj:36-37`, `:42` and `:95-100`: both callers pass every one of these (SLOP-REQUIRE). Note that `:button-style-class` is passed as `:style-class`.
4. **fps 30 (6, SLOP-REQUIRE).** The producer always sets `:fps` (`tc/cue-fps` at `subs.clj:2886`, `timeline/shows.clj:351` and `timeline_editor.clj:902`, and `domains.clj:220` for the import), yet these still default it:
   - `views/components/now_playing.clj:48`
   - `views/components/show_table.clj:147`, `:150`
   - `timeline_editor.clj:581`
   - `subs.clj:816`
   - `views/dialogs/rekordbox_import.clj:241`

   Also add `tc/default-fps` for the literal in `timeline/timecode.clj:92`, `timeline/layout.clj:279` and `domains.clj:220`.
5. **Param label width 80 (10).**
   - The sites: `views/components/parameter_controls.clj:126`, `:183`, `:300`, `:352`, `:415`, `:441`, `:495` and `modulator_param_control.clj:395`, `:510`.
   - Fix: give the default once, as `def default-label-width`, at the list entry points `parameter_controls.clj:574` and `modulator_param_control.clj:590`. The leaves then require it.
   - `:min`/`:max` `-10.0`/`10.0` is written twice at `modulator_param_control.clj:245-249`.
6. **Custom param renderers' dead options (~16, SLOP-REQUIRE / dead).**
   - Every caller (`views/components/effect_param_ui.clj:94-215`) passes `:current-params` and `:fx-key`, and none passes `:params`, `:bounds`, `:hint-text`, `:width` or `:height`.
   - So these are dead: `custom_param_renderers.clj` `:or {width 280 height 280}` at `:49`, `:235`, `:303`, and `(or current-params params {})`, `(or fx-key …)` and `(or hint-text …)` at `:52`/`:73`/`:75`, `:238`/`:244`/`:246`, `:306`/`:314`/`:316`, `:503`/`:507`, `:571`/`:575` and `:638`/`:640`.
   - The ±2.0 bounds fallback (`:62-68`, `:142-149`) is dead too.
   - KEEP the corner-pin editor's options (`:125`, `:128`, `:156`, `:158`): `views/tabs/projectors.clj:415-425` passes `:params` and `:hint-text`. Better still, rename that call to `:current-params` so there is one prop name.
7. **Inner canvases (~12, SLOP-REQUIRE).** Their one caller always passes these, so the defaults are dead, and some sites default twice:
   - `rotate_canvas.clj:147` `:or`, then `:155` `(or angle 0.0)` again
   - `scale_canvas.clj:179`, then `:190`
   - `hue_canvas.clj:97`, then `:102`
   - `hue_shift_canvas.clj:95`, then `:101`
   - `curve_canvas.clj:138`, `spatial_canvas.clj:174-175` (`show-grid`/`axes`/`labels`: both callers pass `true`, so drop the option) and `keyframe_timeline.clj:208`
   - `canvas_interaction.clj:288` `value nil` is a no-op.
8. **Keyframe panel (~12).** This is bug B1's fix: `keyframe_modulator_panel.clj:124`, `:147`, `:220`, `:236`, `:256`, `:276` and `:435-446`.
9. **Zone group colour and dialog data (~11).** Bug B2's sites, plus `zone_group_editor.clj:81-83`: the handler opens it with every key (`events/handlers/zone_groups.clj:272`).
10. **subs `get-in` defaults that repeat domains (~11, SLOP-MOVE, already moved).**
    - `subs.clj:156` (`:default`, `domains.clj:317`), `:518`, `:525` (registries, `domains.clj:559`), `:951`, `:1075`, `:1087` (output, `domains.clj:554-557`).
    - `subs.clj:1261` (labels, `domains.clj:461`), `:1961` (trigger-map, `domains.clj:315`), `:2004`, `:2014` (`domains.clj:90`, `:95`), `:2343` (slot `:hit`, `domains.clj:242`) and `:1100` (SAFETY-adjacent, see §6).
    - Risk: unit tests that build a partial state hit these subs. Run `laser-show.subs-test` and `laser-show.views.*` tests.
11. **Others.**
    - `views/dialogs/cell_trigger_editor.clj:15` and `:79` (`cell-mode :cue`: every opener passes it, `grid_cell.clj:321`, `:459`) and `views/components/trigger_bank.clj:99`.
    - `views/components/driver_fields.clj:82` (both callers pass `:start-row`).
    - `views/components/list.clj:565-569`: the private `list-sidebar` repeats `list-editor`'s `:or`, and its one caller passes every key.
    - `views/dialogs/common.clj:35` (`:toggle`, a copy of `events/handlers/grid.clj:22`).
    - `views/tabs/vibes.clj:248`, `:260`, `:263`: the defaults belong in `vibes/library.clj` `new-vibe` or a migration. The engine also writes `(or beats 1.0)` at `vibes/engine.clj:250`.
    - `views/components/djlink_settings.clj:94`, `link_settings.clj:118`, `:159` and `views/toolbar.clj:194` (`domains.clj:313`, `:592`, `:594`).
    - `views/tabs/projectors.clj:86` (the projector constructor `events/handlers/projector.clj:64` always sets `:port`).

### 3.4 Literals
- 7255:
  - `views/tabs/projectors.clj:86`, `views/dialogs/add_projector_manual.clj:63`, `:85`.
  - Nine more outside the area: `idn/driver.clj:27` has `DEFAULT_PORT`, but views can't require `idn.driver`. Put a `default-idn-port` in `output/driver.clj` or domains.
- The rest: fps 30, label width 80, canvas 280, the group grey and the ±2.0 / ±10.0 bounds, as in §3.3.

### 3.5 Dead code
- Dead public subs, with no reference in src, test or dev:
  - `subs.clj` `zone-groups-by-id` (`:330`), `expanded-discovered-devices` (`:939`), `projector-zone-groups` (`:1159`), `zone-groups-list` (`:1167`), `zone-map-state` (`:1269`).
  - `subs.clj` `midi-available-devices` (`:1903`), `osc-enabled?` (`:1933`), `osc-server-running?` (`:1939`), `osc-address-mappings` (`:1951`), `active-trigger-count` (`:2011`).
- 63 public fns are used only in their own file. They should be `defn-` (nit). Examples: `subs.clj` `selected-grid-cell`, `cell-selected?` and `vibe-config`; `views/toolbar.clj` `transport-controls`, `bpm-display` and `bpm-controls`; `views/root.clj` `tab-content`; `views/components/parameter_controls.clj` `param-checkbox` and `param-map-list`; `views/components/preview.clj` `zone-selector-popup`.
- Dead component options: §3.3 items 6 and 7.

### 3.6 Nesting
- `views/components/list_dnd.clj:180-200`: the drag-over handler is 8 levels deep (`when` / `when-let` / `when-let` / `when-not` / `let` / `if`/`cond`). Pull out a pure `drop-position [y height group?]` and an `accepts-drop?` helper.
- `views/components/rig_strip.clj:386-395` (key handler, 6 deep) can be flattened the same way.

### 3.7 Copies
1. The timeline view and prefs defaults ×3 (§3.3 item 1).
2. The keyframe config defaults ×3 (B1).
3. The zone group's fallback colour, and the All group (B2).
4. The param static-value read ×3 (B3).
5. The show's display title "Untitled": `timeline/shows.clj:305` `title` exists, but these write their own:
   - `subs.clj:2707-2710`, `:2880`, `:2932`
   - `views/components/show_table.clj:144`
   - `views/dialogs/zone_pattern_editor.clj:25`, `step_grid_editor.clj:33`, `timeline_cue_editor.clj:25`

   `show-title` calls `str/blank?` on a raw `:name` (which throws on a non-string), while `shows/title` checks `string?` first.
6. The optional label: `:text (or x "") :visible (some? x) :managed (some? x)` appears 9 times:
   - `views/tabs/perform.clj:35`, `:47`, `:60`, `:213`
   - `views/toolbar.clj:248`
   - `views/components/load_warning.clj:141`, `grid_tab.clj:221`, `now_playing.clj:182`, `vibe_pads.clj:110`

   Fix: one helper in `views/components/`. The `(or x "")` inside it is KEEP-NIL.
7. `(or (:label param-spec) (name param-key))` appears 11 times across `parameter_controls.clj` and `modulator_param_control.clj`. Fix: one `param-label`.
8. A port check (1-65535) is written five times: `views/components/commit_field.clj:13`, `events/handlers/projector.clj:286`, `:316`, `events/handlers/input.clj:180` and `output/lsps.clj:111`. They agree, and the check could be one helper.
9. The trigger-mode dropdown is written twice, at `views/toolbar.clj:65-93` and `views/dialogs/common.clj:32-62`. The option lists differ; the structure is the same.

### 3.8 Hand-written finite checks
- B3 (`parameter_controls.clj:121` and `custom_param_renderers.clj:56-57`).
- `views/tabs/projectors.clj:167` with `:223`: `(or scan-rate DEFAULT_SCAN_RATE)` and then `(number? stored-rate)` on a value from the rig file. Read it through `scan-rate/of-projector`'s own reader.

### 3.9 Pass-throughs
- `views/components/zone_maps_panel.clj:22` `id-text`, which is `(name id)`. It copies `views/components/text.clj:6` `id-text`.

### 3.10 Tests (out of area: pointers for the test reviewer)
- `(is true)` at `test/laser_show/ui_test/fixtures_test.clj:64`, `:69` and `timeline_visual_test.clj:128`.
- `Thread/sleep` in UI tests: `timeline_record_test.clj:71`, `:73`, `:159`, `:161`, `:587`; `projector_drivers_test.clj:409`, `:455`, `:625`; `cue_load_test.clj:57`; `shows_cdj_views_test.clj:139`, `:200`; `addons_settings_test.clj:307`; `timeline_visual_test.clj:60`.

## 4. Keep (looks like slop, stays)
- **Component prop defaults (KEEP, judgement):** these are documented, and some callers rely on them:
  - `views/status_bar.clj:25` and `views/components/commit_field.clj:64` (public, in the docstring).
  - `views/components/list.clj:752` (public `list-editor`, four callers, in the docstring).
  - `canvas_interaction.clj:287-289` `cursor` and `history-transaction?` (a generic primitive with an opt-out).
  - `now_playing.clj:104` `visible true` (most callers leave it out).
  - `preset_bank.clj:38` item-event-template (`cue_chain_editor` relies on it).
  - The corner-pin renderer's options.
- **KEEP-NIL:** about 85 sites:
  - Display fallbacks for optional data: "Unknown", "Group", "—", "Untitled" on rekordbox playlists and tracks (`subs.clj:752`, `:836`), `subs.clj:2058` model "—", and `identify_input.clj:20-28`.
  - The `(or x "")` texts on labels and fields.
  - `subs.clj:685` frequencies `:or {streaming 0 starting 0}`.
  - The `load_warning.clj:40`, `51`, `56`, `57` guard-report fields (absent means none; their home would be the backend's load record, which is outside the area).
  - `rig_report.clj:115-116`, `151`.
  - `tc-start` nil means "bad start, shown from 0" (`now_playing.clj:48`, `timeline/inspector.clj:332`, following `shows/tc-start`'s docstring).
- **KEEP-READER:** `modulator_param_control.clj:109`, `:391`; `keyframe_modulator_panel.clj:104-105`; `subs.clj:2854`; `subs.clj:138` grid-split (domains says it is absent until moved, and this sub's docstring names 0.65).
- **KEEP-CHAIN:**
  - `subs.clj:2883` `(or locked global)` bpm, named in `now-playing`'s docstring.
  - `timeline_editor.clj:604` (playhead, then cursor).
  - `:1044-1045` (the drag height, then prefs; only the third link is slop).
  - `canvas_interaction.clj` `(or (:preview-value d) value)` ×6.
  - `target_control.clj:71`, `:180` (the own target, then the inherited one; docstring OK).
  - `safety_editor.clj:245` (the stored zone, else `default-safety`, matching `safety/normalize`).
- **The Keep list itself:** `preview.clj:49-57` `Double/isFinite` per point (the per-frame path, type-hinted, primitives), the type hints, and the event maps.

## 5. Batching (each ≤25 files, checked with focused tests)
1. **Timeline defaults:** `timeline_editor.clj`, `timeline/gesture.clj`, `timeline/browser.clj`, `subs.clj` (timeline-ui), a new or existing pure `timeline/` ns, `events/handlers/timeline.clj`, `state/domains.clj`, `timeline/layout.clj`. Tests: `laser-show.events.timeline-handlers-test`, `laser-show.subs-test`, UI `laser-show.ui-test.timeline-editor-test`, `timeline-visual-test`.
2. **Bank tabs:** `tabbed_bank.clj`, `preset_bank.clj`, `effect_bank.clj`, `dialogs/cue_chain_editor.clj`, `dialogs/effect_chain_editor.clj`, `domains.clj`, `handlers/cue_chain.clj`, `handlers/effects.clj`. Tests: `laser-show.views.components.tabbed-bank-test`, `laser-show.events.cue-chain-handlers-test`, `effects-handlers-test`, UI `cue-chain-list-test`, `item-effects-test`, `dialogs-test`.
3. **Keyframe defaults (B1; a failing test first; contact sheet):** `keyframe_modulator_panel.clj`, `keyframe_timeline.clj`, `animation/keyframes.clj`, `handlers/keyframe.clj`. Tests: `laser-show.animation.keyframes-test`, `laser-show.events.keyframe-handlers-test`, UI `modulator-editor-test`.
4. **Visual editors:** `custom_param_renderers.clj`, the `*_canvas.clj` files ×6, `canvas_interaction.clj`, `effect_param_ui.clj`, `tabs/projectors.clj` (corner-pin prop name). Tests: `test/laser_show/views/components/visual_editors/*`, UI `canvas-interaction-test`, `transform-clamp-test`, `calibration-editor-test`, `color-picker-test`.
5. **Param controls (B3):** `parameter_controls.clj`, `modulator_param_control.clj`, `preset_param_editor.clj`, `zone_pattern_editor.clj`. Tests: `laser-show.views.components.modulator-param-control-test`, `zone-pattern-editor-test`, UI `preset-param-editor-test`, `modulator-editor-test`.
6. **Zone group colour (B2):** `tabs/zones.clj`, `preview.clj`, `zone_group_editor.clj`, `zone_chips.clj`, `custom_param_renderers.clj:442`, `routing/rig.clj`, `state/rig_file.clj`, `handlers/zone_groups.clj`. Tests: `laser-show.views.components.zone-chips-test`, `laser-show.views.tabs.zones-test`, `laser-show.events.zone-groups-handlers-test`, rig-file tests, UI `zones-test`, `zone-groups-tab-test`, `preview-test`.
7. **Timecode and show titles:** `now_playing.clj`, `show_table.clj`, `timeline_editor.clj:581`, `rekordbox_import.clj`, `subs.clj` (816, 2707, 2731-2738, 2880, 2932), `timeline/timecode.clj`, the three dialog window titles. Tests: `laser-show.views.components.show-table-test`, `laser-show.rekordbox-import-subs-test`, UI `now-playing-test`, `shows-tab-test`, `rekordbox-import-test`.
8. **subs cleanup:** `subs.clj` only (the `get-in` defaults, the 10 dead subs, `defn-` for subs used only in subs.clj). Tests: `laser-show.subs-test`, `laser-show.views.whole-map-reads-test`, `chain-editor-subscriptions-test`, then a UI smoke `main-window-test`.
9. **Small items and docstrings:** `cell_trigger_editor.clj`, `trigger_bank.clj`, `driver_fields.clj`, `list.clj`, `list_dnd.clj`, `tabs/vibes.clj` (with `vibes/library.clj`), `dialogs/common.clj`, `djlink_settings.clj`, `link_settings.clj`, `toolbar.clj`, `tabs/perform.clj` and the other optional-label sites, `zone_maps_panel.clj`, `add_projector_manual.clj`, plus the category-2 docstrings. Tests: `trigger-bank-test`, `list-dnd-test`, `link-settings-test`, `laser-show.views.dialogs.common-test`, UI `trigger-editor-test`, `vibes-test`, `djlink-settings-test`, `setup-dialogs-test`, `toolbar-test`.

## 6. SAFETY / ORACLE
- **SAFETY:** `backend/multi_engine.clj:67` (`engine-inputs`, the test pattern's brightness) reads `[:projector-ui :calibration-brightness]` with its own `0.1`. That default is also written at `domains.clj:407` and `subs.clj:1100`. Removing the subs copy is free (a view). The multi_engine copy is in the safety stage: the owner decides whether it may rely on the domains default.
- No ORACLE items in this area.
