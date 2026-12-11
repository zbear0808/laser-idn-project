# Survey: UI and docs (zone maps removal)

Read at `7420d8e7` (branch `zone-maps-removal/plan`, base `c738c61e`). Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or a top-level name. Read-only; nothing run.

## 1. Delete

### Whole files
- `views/components/zone_map_pads.clj` (230 lines): the map pads, CYCLE, `map-strip` (Grid) and `map-pad-row` (Perform). **But** `redraw-blink!` (:45-61) is shared: `pattern_pads.clj:25,106` calls it. Move its pending-blink half (`clock-view/blink!` at :4 Hz, `blink-half-ns` :35) to `switch_pad.clj` or `pattern_pads.clj` and drop the `:cycling` / `↻` half (:33, :38-42, :56-61).
- `views/components/zone_maps_panel.clj` (299): the MAPS list, map editor (lanes, Past the lanes, overrides, warnings, Use now, Duplicate, Delete) and the zone names editor (`zone-labels` :36-50).
- `test/laser_show/views/components/zone_map_pads_test.clj` (47): all 3 vars.

### subs.clj (about 330 lines)
- `zone-maps` require :52.
- `zone-maps-list` :1161, `each-laser-lanes` :1166, `zone-map` :1170, `active-zone-map` :1179.
- `zone-labels` :1150 (`[:zones :labels]`); `names-ctx` :1155 keeps the groups only (see §2).
- `cue-zone-refs` :1217, `effect-cell-zone-refs` :1223, `zones-in-use` :1229, `zones-in-use?` :1246.
- `map-pad-ids` :1270, `map-pad-bindings` :1276 (reads trigger-map `{:type :zone-map}`), `effect-cell-active-cycles` :1284, `active-map-cycles` :1288, `map-cycle-running?` :1294, `manual-map-marker-id` :1303, `map-pad` :1316.
- `map-zones` :1355, `selected-zone-map-id` :1360 (`[:ui :zone-maps :selected]`), `editor-map-switch` :1370.
- `fold-map-id` :1432, `pattern-fold-world` :1436, `fold-names` :1455, `pattern-fold` :1459. This goes if `zone-patterns/fold-text` goes (routing lane): the ⓘ line says how zones fold under the map in use.
- `map-cycles?` :1491, `zone-map-pads-shown?` :1495, `map-cycle-state` :1539.
- `grid-row-text` zone branch :1564, `lane-note` :1570 (zones that share a lane or go nowhere), `every-laser-note` :1588 (it says "It became zones A–D … the Each laser map").
- `map-warnings` :2191.
- `effect-cell-stores` `:map-cycle?` :438.

### Views and parts of views
- `views/tabs/grid.clj:13,27`: the require and `{:fx/type zone-map-pads/map-strip}`; its docstring :18.
- `views/tabs/perform.clj:23,233`: the require and `map-pad-row`; its docstring :220.
- `views/tabs/zones.clj:29,411-419`: the `zone-maps-scroll` pane and the require; ns docstring :14-19.
- `views/components/parameter_controls.clj:433-475`: `param-map-list` (`:map-list`), and its case arm :555-558; ns docstring :12-13.
- `views/components/zone_pattern_editor.clj:427-480`: `every-rates`, `every-text`, `map-cycle-visual`; ns docstring :5-7.
- `views/components/effect_param_ui.clj:89,225-227`: the `:map-cycle` renderer (unless Reroute takes the slot, §3).
- `views/components/grid_cell.clj:355-360`: the "Map cycle" menu item `new-zone-pattern-map-cycle`; `:zone-map-cycle` arm :371 and `zone-maps` :367.
- `views/components/target_control.clj`:
  - scopes `:lane` and `:past-lanes` (:56, :67, :89-90, :215-223). Only `zone_maps_panel` uses them (:127, :144, :177).
  - the `:nowhere` kind, `nowhere?` :170, the zones header and New zone rows :93-102, `:cycling` :52, :192-197.
  - Pin :115-117, :156-159. Without zones a pin changes nothing (`targets/pin` resolves zones through a map).
- `views/components/pattern_pads.clj:25`: the require (after the move of `redraw-blink!`).
- `views/components/preview.clj:318-319,350-358,416-422`: `zone-fill`, the ZONES header filter, the `:zone` rows, `zone?`.

### CSS: `css/zones.clj` (about 75 lines)
- `.zone-map-pad*` :101-136, :211-218 (`-dim`, `:cycling`).
- `.zone-maps-panel`, `.zone-map-item*`, `.zone-map-warning`, `.zone-maps-section-title` :145-167.
- Keep `.zone-map-strip-label` and `.zone-map-row-title` (:137-143), but rename them to `switch-pad-*`: `switch_pad.clj:84,97` and `pattern_pads.clj:168` use them.
- Fix the ns docstring :1-11 and the def docstring :23.

## 2. Change

- **`names-ctx` / `targets/names`** (`subs.clj:1155`): `(targets/names groups labels)` becomes `(targets/names groups)`. It feeds `target_control`, `zone_pattern_editor`, `grid_cell`, `step_grid`, `preview`, `cue_chain_editor`, `zones` tab.
- **Target menu `menu-model`** (`target_control.clj:62-117`). Before: Inherit, All, "ZONES · map: X", A→Left, B→Right, New zone (C), GROUPS, Combine, Pin. After: Inherit, All, GROUPS, groups, Combine.
  - `listed-zones` :32 (default `#{:zone/a :zone/b}`) goes.
  - Combine's rows :108 become groups only.
  - The `:pattern` scope keeps Every laser, All and groups.
  - `menu-context` :188 becomes `{:names :audience}`.
  - `chip-text` :179 and `inherit-text` :25: `target-text names zone-map t` becomes `target-text names t` (the routing lane sets the signature).
- **Pin icon:** delete it (`target_control.clj:119`, and uses at :158, :162, :274, `grid_cell.clj:225`), or keep it on groups for looks only. It has hex literals `"#B0B0B0"` and `"#E0E0E0"`, which break the colour rule. Owner's call (§4).
- **Column header** (`target_control.clj:255-285`): `{:keys [zones pins]}` from `targets/badge` becomes a single text. "3 · pinned L" becomes "3 · L". `column-tooltip` :246 loses `zone-map`.
- **Grid badge** (`grid_cell.clj:210-228`): `{:zones :pins :inherited? :pattern?}` becomes `{:text :inherited? :pattern?}`. `cell-target-tooltip` `subs.clj:1262` stops reading `active-zone-map` (the "A → Left (map: Left / Right)" text goes).
- **Cue chain editor** (`dialogs/cue_chain_editor.clj:77-85,213`): `routing-label` drops the `has-zone?` / ", pinned" split, and `label-ctx` drops `:zone-map`.
- **Zone pattern editor** (`zone_pattern_editor.clj`):
  - `known?` :193 becomes `rig/known-ref?` alone.
  - `lane-words` :67 "in no zones" becomes "in no places".
  - `style-lanes` :155 reads presets whose lanes become `[:auto/left :auto/right]` (Q1), so menu texts change: "Left ⇄ Right".
  - The fold line :415-420 goes with `pattern-fold`.
- **`param-ref-list` Swap pair** (`parameter_controls.clj:375,383`): defaults `[:zone/a :zone/b]` become `[:auto/left :auto/right]` (Q1). `place-text` :347 loses the zone branch.
- **`pattern-world`** `subs.clj:1421`: drop `:zone-maps` and `:zone-map`.
- **`vibe-audience-routing`** :2063: drop `:zone-maps`.
- **`audience-keys`** :280: drop `:zones :zone-maps :zone-map`.
- **`lint-world`** :2338-2339: drop `:zone-map` and `:zones`.
- **`vibe-refused-text`** :2264: "(Map cycle)" becomes "(Reroute)".
- **`ref-usage`** (`subs.clj:1346`, `routing.zone-maps/usage`): becomes direct use only, `{:direct n :shows {:direct m}}`. `zones` tab `usage-text` :288-302 shrinks to `cue-usage-text` (the `:through` / "through Zone A" branch goes).
- **`zone-patterns-in-use?`** stays. It alone decides `pattern-strip` and `pattern-pad-row`.
- **Step grid** (`subs.clj:1600-1637`):
  - `:rows` text becomes `ref-name`, and `:lane-note` goes.
  - `:every-laser-note` goes, or becomes "It became Laser 1…n" if `step-grid/became-zones` (`events/handlers/step_grid.clj:205`) changes to `:auto.laser/*` rows. Routing or step-grid lane to decide.
  - `views/dialogs/step_grid_editor.clj:88-93` loses its two notes.
- **`cue-zone-pattern`** `subs.clj:1395`: "first of `:zone-patterns`". Once a Reroute can sit in a cue's `:zone-patterns`, it must pick the first `:zone-pattern` effect-id, not the first item (§4).
- **Docstrings that name map pads or Map cycle:**
  - `switch_pad.clj:2`, `pattern_pads.clj:2-16,158,172`, `clock_view.clj:17`.
  - `grid_cell.clj:80`, `effect_param_ui.clj:48`, `zones.clj` ns.
  - The Perform row title "ZONE PATTERN" stays.

## 3. Reuse for Reroute (UI)

- **Effect editor slot:**
  - `effect_param_ui.clj:89` (the single-param visual set) and :225 (the renderer case) take `:reroute` in place of `:map-cycle`.
  - A new `param-ref-map` control (`{from to}` rows: two `ref-menu-items` pickers plus ×, and + to add) goes beside `param-ref` in `parameter_controls.clj:415`. It reuses `ref-menu-items` :333, `menu-model :scope :pattern` and the case dispatch :555.
- **Effects grid menu:** `grid_cell.clj:344-360` `new-zone-pattern-menu` swaps "Map cycle" for "Reroute" (`:zone-patterns/new-cell :style :reroute`, or a new event). Tooltip `effect-lines` :363-374: an arm with a reroute describe fn. It keys on `zone-patterns/zone-stage-ids`.
- **Cue editor:** `pattern-field` `zone_pattern_editor.clj:482` edits only the first pattern. A cue-level Reroute needs its own chip or row there. Its window is the `:cue-zone-patterns` domain (`subs/zone-pattern-at` :1406 works by effect-path already).
- **Audience:**
  - `vibe-refused-text` :2254 and `effect-cell-stores` :430 (`:map-cycle?` becomes `:reroute?` if the pads need it; otherwise drop it).
  - The Target menu's `:audience?` flag (`target_control.clj:74`) can mark a "to" ref that reaches the crowd.
- **Refs:** `zones-in-use` is gone, so the Reroute picker lists `rig/target-groups` (`subs/target-groups`). The preview picker is already group-based.

## 4. Risks

- **Owner decisions to raise:**
  - the pin icon (keep it for looks, or delete it);
  - what a step grid's Every laser becomes (`every-laser-note`, `became-zones`);
  - whether a cue's Reroute shows in the footer.
- **Trigger-map `{:type :zone-map :target <id|:cycle>}`:**
  - `subs.clj:1280,1328,1556`; `zone_map_pads.clj:93` (learn);
  - `test/…/ui_test/keyboard_trigger_test.clj:120` `bound-space-overrides-play-stop-test` binds one. Rebind it to another action (e.g. `:pattern-pad`) rather than delete it: it tests Space overriding Play/Stop.
- **Config key `[:config :zone-map-pads id :bar?]`** (`subs.clj:1330,1562`, `zone_map_pads.clj:86-87`): a saved settings key. Check `state/persistent.clj` (state lane).
- **Shared test helper:** `test/laser_show/test_support/rigs.clj:40-50` `shared-map-id`, and `shared-rig`'s `:zone-maps`. They are used by `routing/scale_test.clj:154,185` and `scale_timing_test.clj:59` (a `^:timing` probe). Routing lane.
- **contact_sheet.clj:20,206-213,241:** `cycle-map`, `zone-maps/effective-map-id`, `zone-maps/all-maps`. The tick must become `rig/routing-inputs state` (no map id) plus the Reroute. Every frame contact sheet goes through it, so it breaks first.
- **Tests pinning zone or map UI** (delete unless marked change):
  - `ui_test/zones_test.clj` (641 lines, about 70% goes):
    - delete: `new-zone-takes-the-next-letter-test`, `pin-freezes-the-lane-test`, `compact-chip-marks-a-zone-that-goes-nowhere-test`, `map-pad-switches-the-map-test`, `pending-pad-says-it-waits-test`, `map-pad-learns-a-note-test`, `zone-maps-section-edits-a-map-test`, `deleting-a-map-asks-first-test`, `map-editor-can-take-over-on-the-manual-map-test`, `map-editor-says-zones-past-the-lanes-go-nowhere-test`, `each-laser-map-editor-names-the-lasers-test`, `named-zone-reads-its-name-everywhere-test`;
    - change to groups: `item-chip-sets-a-zone-test` (it pins menu texts "ZONES · map: Left / Right" and "A → Left"), `combine-makes-a-union-test`, `timeline-chip-and-inspector-set-targets-test`, `grid-badge-and-column-target-test`, `locked-combine-shows-applied-targets-test`.
  - `ui_test/zone_patterns_test.clj`:
    - delete `cycle-pad-resumes-test` :390;
    - change `effects-zone-tab-lists-pattern-and-cycle-test` :193 (to Reroute) and `pattern-window-shows-the-fold-test` :121 (the fold line).
  - `views/components/target_control_test.clj`: change `menu-model-sections-test` and `menu-model-scopes-test`; delete `past-lanes-scope-offers-nowhere-test` and `compact-chip-marks-a-zone-that-goes-nowhere-test`; check `combine-rows-toggle-test`.
  - `views/zones_desc_test.clj`: delete `past-lanes-chip-sends-the-rest-test`; check `chip-says-where-an-inherited-target-comes-from-test` and `footer-says-target-test` (`:zone/` refs).
  - `views/tabs/perform_test.clj`: delete `map-row-shows-when-zones-are-used-test`; change `pattern-row-shows-when-patterns-are-used-test` (row order without `zone-map-row`).
  - `views/tabs/zones_test.clj`: `usage-text-test` and `usage-text-counts-shows-apart-test` lose the through-zone cases.
  - `views/zone_patterns_desc_test.clj`: delete `stored-pattern-and-cycle-show-pads-without-running-test`; change `footer-chip-menu-names-the-zones-test` (zone labels).
  - `views/whole_map_reads_test.clj:21-68` `live-views-and-their-selectors-for-unrelated-edits-test`: it pins selector counts for `map-cycle-running?` and `map-cycle-state`. Rewrite it over `pattern-pad-row`.
  - `views/applied_controls_test.clj:305` `map-cycle-and-pad-bars-test`: delete, or keep the pattern-pad bar half. `targets-test` :322 needs checking.
  - `views/step_grid_desc_test.clj` `rows-say-where-they-go-test`: change (it pins "A → Odd" and `[:zone-map :active]`).
  - `views/components/zone_pattern_editor_test.clj`: change `fold-text-test` (or delete it with fold-text), `chip-text-test` and `style-menu-says-the-preset-lanes-test` (`:zone/` lanes and Q1 defaults).
  - `views/child_context_retention_test.clj:328` `unchanged-child-props-still-track-selection-and-maps-test`: its `:zone-map-cycle` and `map-cycle-add` case :361-374 goes.
  - `ui_test/compact_editors_test.clj:187-191,323,338-341`: `#map-cycle-visual` and `:zone-map-cycle` in its effect list. Change to `:reroute`.
  - `ui_test/step_grid_test.clj:29-31,144-150`: A, B, C as `:zone/*` rows. Change to groups.
  - `ui_test/preview_test.clj`: `picker-offers-the-zones-the-show-uses-test` and `picker-selects-a-zone-named-only-in-a-pattern-test`. Delete, or turn into a groups-only check.
  - `ui_test/rig_report_test.clj:195-212`, `ui_test/timeline_editor_test.clj:990` `footer-target-and-pattern-on-a-show-test`, `ui_test/keyboard_trigger_test.clj:298`: they use `:zone/` refs as data. Swap in groups.
- **Safety:** nothing in my area touches the safety stage. Audience: the `:audience?` mark and `vibe-refused-text` must come out with Reroute's "to" refs counted (vibes lane).
- **Docs:**
  - `README.md`: :3, :50 ("zone maps or zone patterns … Zone map … rows"), :82 ("Zone: Zone pattern, Map cycle" becomes Reroute), :102 (the Zones and maps paragraph; rewrite it for Reroute), :104 (`docs/images/zone-groups.png` shows the Left / Right map), :207 (`docs/images/perform.png` has the ZONE MAP row), :209 (Zone swap and Zone shift "trade … zones A and B": vibes reactions; their lanes move to Left and Right), :239 ("zone groups and zone maps").
  - Re-shoot the screenshots `zone-groups.png` and `perform.png`.
  - `docs/RECORDED_SHOWS.md:37`: the example `:target :zone/a` becomes `:auto/left`.
  - AGENTS.md and the skills say nothing about zone maps; no edit needed. `docs_test.clj` `prose-names-resolve` and `doc-code-names-resolve` will catch any README name of a deleted ns.

## 5. Rough lines deleted

| File | about |
|---|---|
| zone_map_pads.clj | 200 (230 minus the blink fn kept) |
| zone_maps_panel.clj | 299 |
| subs.clj | 330 |
| css/zones.clj | 75 |
| target_control.clj | 60 |
| parameter_controls.clj | 50 |
| zone_pattern_editor.clj | 60 |
| preview.clj | 15 |
| grid_cell.clj, grid.clj, perform.clj, zones tab, cue_chain_editor, step_grid_editor | 50 |
| ui_test/zones_test.clj | 450 |
| other UI and view tests above | 350 |
| zone_map_pads_test.clj | 47 |
| contact_sheet.clj, rigs.clj | 20 (changed, not just deleted) |
| README | 10 rewritten |

Total about 2,000 deleted in UI and docs, plus about 200 new for Reroute (a ref-map control, a visual and tests).
