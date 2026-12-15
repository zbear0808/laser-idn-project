# Survey: UI, CSS, docs (target steps)

Reviewer, read-only. Worktree `target-steps-plan` at `2ef1146d`; the only change from `6f7df0f4` is the brief, so the lines below are the same at `6f7df0f4`. Every item is *Read* unless it says *Ran*. Short paths are under `src/laser_show/`.

## 0. Today's step grid window, as a user sees it
`views/dialogs/step_grid_editor.clj`, `views/components/step_grid.clj`. *Read*
- **Opens** from the cue's Pattern chip ▸ *Step grid…* (`zone_pattern_editor.clj:437-445`, which makes a Steps pattern first if there is none: `:create-first?`), from the pattern window's *Edit grid…* / *Step grid…* (`zone_pattern_editor.clj:283-303`), and from Numeric mode's Steps row *Edit grid…* (`parameter_controls.clj:399-412`). Non-modal, min 720×460, pref 940×600 (`step_grid_editor.clj:117-118`, `:53-54`). Title "Step Grid — Cue A1 "Beams" · Zone pattern" / "… Effects B4 …" / "… Show "Intro" …" (`:19-28`).
- **Toolbar** (`step_grid.clj:340-396`): row 1 "Steps" 8 / 16 / 32 (the current one highlighted) and a typed length (1–64, `routing/step_grid.clj:12-14`). Row 2: Rate (∿-modulatable) plus the hint "2 steps a beat", then Step on. Row 3: Offset (∿), and Restart on while it steps on the clock. Row 4: "Start from" Alternate, Chase, Ping-pong, Random, Center-out, All on (each replaces the grid; tooltip `:316-319`), then Copy, Paste, Clear.
- **Rows** (`:268-297`): a 150 px label column, one group per row. Right-click a row: Change ▸ (any group, laser, All), Move up/down, Fill every step, Every 2nd, Every 4th, Clear row, Remove row (`:249-266`). *+ Row* is a split button: a click adds Left, then Right, then each laser; its menu offers any group (`:285-297`).
- **Steps**: numbers 1…N sit over the columns, with a bar's number in bold. Right-click a number for Clear step or Light every row (`:299-313`).
- **Cells and drawing**: cells are 22×26 px, lit cells blue, and the cursor cell outlined (`:82-93`). A beat line falls every `rate` steps and a bar line every 4 × rate, only while it steps on the clock at a whole rate (`:65-80`). Past 32 steps the grid scrolls sideways (`:435-455`).
- **Playhead**: a canvas that tints the playing column, drawn from the newest tick's `[:zone-steps <pattern id>]` (`:180-216`). The footer says "Step 5 of 8" or "Not playing" (`:222-240`).
- **Below the grid**: Moves radios and "Follows the pattern pads" (`:408-432`). Then come the guard (keyframes on, or show lock: `step_grid_editor.clj:30-35`), the Every-laser note, and the ⓘ fold line (`:76-80`). Footer: Now, then Close.
- **Mouse**: one pane takes it, so a press and drag paints many cells as one undo step (`step_grid.clj:105-147`, `events/handlers/step_grid.clj:186-229`). Paint lights or clears according to the first cell's state.
- **Keys** (`step_grid.clj:36-56`, claimed at `:173`): arrows move the cursor, Space/Enter toggle, Delete/Backspace clear the cursor's step, Home/End jump to the first/last step, ⇧←/⇧→ rotate, ⌘C/⌘V copy/paste, ⌘Z/⇧⌘Z/⌘Y undo/redo.

**What it needs to edit a cue's target steps instead of a pattern instance**
1. **The window's address.** Today it is `{:domain :entity-key :effect-instance-id}`, found with `step-grid/locate-pattern` (`routing/step_grid.clj:49-58`, `handlers/step_grid.clj:23-34`, sub `subs/routing.clj:248-276`). It becomes a playback key, `{:cue-key k}` (a grid cell `[col row]` or a show's `[:show id]`, as `shows/cue-path` reads). There is no effect id, no reorder to follow, and no `zone-pattern-items-path`.
2. **The toolbar's Rate, Step on, Offset and Restart on.** Today they are effect param controls (`zone-pattern-editor/control`) sending `:chain/update-param` with `:dialog-id :step-grid-editor`, re-aimed by `wrap-step-grid-control-target` (`handlers/step_grid.clj:248-269`), with params-map `zone-patterns/pattern-parameters` (`step_grid.clj:349`). They need cue-level events (for example `:target-steps/set :key :rate`) and a param spec that lives on after `zone_patterns.clj` goes. ∿ (`modulator-event-base`) only works on effect params, so either target steps drop modulation or need a new path: a decision for the plan.
3. **Things that go from the window**: `moves-and-pads` (`step_grid.clj:408-432`), the keyframes guard (`step_grid_editor.clj:32`), the `"· Zone pattern"` titles, and the "no longer in this cell" placeholder (`:90`). The placeholder becomes "this cue was deleted". The every-laser note (`subs/routing.clj:241-246`) goes if rows can't be `:lane/lasers`.
4. **Playhead**: `[:zone-steps id]` becomes a per-cue key in the tick, for example `[:target-steps cue-key]`. Today it is published at `services/show_clock.clj:236` from `frame_service.clj:435`.
5. **Kept as is**: the guard for the show lock, the paint gesture, the cursor, Start from as "Fill with…" (`step-grid/from-style`, `routing/step_grid.clj:224-235`), copy/paste through `:step-grid` clips, and "Edit Step Grid" undo (`handlers/history.clj:283`).

**Where the cue's Target chip could open it**
- Both cue footers already hold the Target chip, then the Pattern chip, then the Reroute chip: the grid cue at `views/dialogs/cue_chain_editor.clj:303-316` and a show at `timeline_cue_editor.clj:92-104`, both `:scope :cue`. The Pattern chip's place is the natural one.
- Option A: add a row to `target-control/menu-model` for `:scope :cue` only (`target_control.clj:27-72`), for example "Steps…" after Combine. `menu-items` (`:77-107`) sends `(assoc on-set :target t)` for every row, so a steps row needs its own `:kind` and event.
- Option B: keep a separate "Steps:" chip in the Pattern chip's slot.
- Either way `chip-text` (`:109-120`) must tell a stepped target apart, for example "Steps · 8 · Left Right" (today `zone-patterns/describe`).
- The `:column` scope shares `every-row-scopes` (`:13`) and must not get the row.
- Inherited text: `inherit-text` (`:15-20`) and `targets/from-text` show an item's "(Left · from the cue)". A stepped cue needs its own words, which come from `routing-subs/target-explain` (`cue_chain_editor.clj:117,124`).
- **Shape blocker**: a vector `:target` already means a union (Combine: `routing/targets.clj:11-21`, `toggle` `:36-42`). Target steps can't be a vector there; they need their own key or map.

## 1. Delete
- `views/components/zone_pattern_editor.clj` (493 lines), whole, except what lives on (§2):
  - chip, tooltip and cell texts: `:96-142`
  - `style-lanes`: `:162-173`
  - `rows` and `lane-mode`: `:175-197`
  - Now: `:199-215`
  - mini-grid, step-grid rows and moves-radios: `:243-331`
  - `pattern-visual`: `:333-407`
  - `pattern-field`: `:409-449`
- `views/components/pattern_pads.clj` (169), whole: the Grid strip `pattern-strip` `:142-156`, Perform's `pattern-pad-row` `:158-169`, STEP `step-pad` `:121-140`, and the `:pattern-pad` / `:zone-step` learn targets `:17-19`.
- `views/components/switch_pad.clj` (112), whole. Only pattern_pads uses it (grep), plus CSS `zones.clj:89-93`.
- `views/dialogs/zone_pattern_editor.clj` (103), whole if Reroute goes. If Reroute stays, only its `:zone-pattern` kind goes (`:26-30`), and the window title and docstring become Reroute's.
- `views/components/parameter_controls.clj`:
  - `param-ref-list` `:250-301`, `param-ref` `:307-320`, `place-text` `:243-248`, `param-step-list` and `step-count-text` `:391-412`, and the `:ref`, `:ref-list` and `:step-list` branches of `param-control` `:443-448`, `:466-471`. Only zone-pattern params use these types (`routing/zone_patterns.clj:46-51`, grep).
  - `ref-menu-items` `:229-241`, `place-rows` `:303-305`, `place-picker` `:322-330` and `param-ref-table` `:332-389` go too if Reroute goes; `:ref-table` is only Reroute's (`zone_patterns.clj:94`).
- `views/components/effect_param_ui.clj`: the `:zone-pattern` renderer `:149-156` and the set entry `:39`. `:reroute` `:158-161` goes with Reroute.
- `views/components/grid_cell.clj`:
  - `new-zone-pattern-menu` `:318-333` and its use `:381`
  - the `:zone-pattern` line in `effect-lines` `:335-346` (the whole fn if Reroute goes)
  - the `zone-pattern-editor` and `zone-patterns` requires `:13,18`
- `views/tabs/grid.clj:14,30`: `pattern-strip` in the header.
- `views/tabs/perform.clj:20,227`: the ZONE PATTERN row; docstring `:212-215`.
- `views/root.clj:21,174`: the `:zone-pattern-editor` dialog, if Reroute goes.
- `views/components/effect_bank.clj:15-22,31-37`: the Zone tab and its hint, if Reroute goes too. The timeline browser's `:zone` guard goes with it (`visual_editors/timeline/browser.clj:56`).
- `css/zones.clj`:
  - `.switch-pad-*` `:89-93`
  - `.pattern-chip-none` `:97-100`
  - `.zone-pattern-place*` and `-arrow` `:101-115`
  - `.pattern-pad*` and `.pattern-step-*` `:138-178`
  - `.step-cell-mini*` `:191-195`
  - Keep, renamed: `-hint`, `-now`, `-fold`, `-warning*` `:116-134`. The step grid uses them (`step_grid.clj:237,387`, `step_grid_editor.clj:42,76,80`), and so does Perform's `vibe-refused` (`perform.clj:210`).
  - Keep, renamed: `.grid-cell-pattern-glyph` `:135`.
- Tests, view/desc (whole):
  - `test/.../views/components/zone_pattern_editor_test.clj` (90)
  - `pattern_pads_test.clj` (25)
  - `views/zone_patterns_desc_test.clj` (57)
  - `views/dialogs/zone_pattern_editor_test.clj` `window-title-test`; keep `step-grid-window-title-test`, rewritten.
- Tests, UI: `ui_test/zone_patterns_test.clj` (613), all 16 vars. Reroute's three (`reroute-cell-edits-its-table-test`, `reroute-editor-fills-the-effect-window-test`, `cue-reroute-chip-adds-and-opens-test`) live on if Reroute stays.
- Tests, single vars:
  - `views/tabs/perform_test.clj` `pattern-row-shows-when-patterns-are-used-test`
  - `views/applied_controls_test.clj` `pattern-window-test`, `pad-bars-test`
  - `views/components/parameter_controls_test.clj` `place-list-sends-ops-not-lists-test`
  - `ui_test/keyboard_trigger_test.clj` `bound-space-overrides-play-stop-test` (`:120`, binds `:pattern-pad`)
- Dev and docs:
  - `dev/laser_show/ui_gallery.clj:173-175`, the zone-pattern dialog scene.
  - README:
    - `:88` "New zone pattern"
    - `:111` "Zone: Zone pattern, Reroute"
    - `:131`, which explains zone patterns
    - `:249`, the caption "with the zone pattern pads below", and `docs/images/perform.png`, which shows them
    - `:251` the zone reactions: "They are zone patterns you can edit"
  - `docs/VISUAL_EDITORS.md:93`: ":row-height of the zone pattern's rows".

## 2. Change
- `step_grid.clj`:
  - `:22` requires `zone-pattern-editor` for `control` and `rate-words`. Move `rate-words`, `press-words` and `steps-text` (`zone_pattern_editor.clj:35-87`) into the step grid view or a pure ns, without `:zone-step` if that goes.
  - `:346-351` drops the params-map from `zone-patterns/pattern-parameters`.
  - `control-keys` `:335-338` becomes `{:cue-key :dialog-id}`.
  - `row-labels` `:268-271` uses `menu-model :scope :pattern` with "Every laser, left to right" filtered out (`ref-items` `:248`). It could get its own `:steps` scope.
- `step_grid_editor.clj`: before, `routing-subs/step-grid target`; after, `routing-subs/target-steps cue-key`. `guard-text` keeps only `:locked?`. Title "Step Grid — Cue A1 "Beams"" or "Target Steps — …"; `chain-name` reads `shows/cue-path` alone (`:109-121`).
- `grid_cell.clj:223-235,293`: the ⇄ badge glyph and the tooltip's "Zone pattern: …" read `cue-zone-pattern`. After, they read the cue's target steps ("Steps · 8 · Left Right"). `routing-subs/cell-target-badge` (`subs/routing.clj:81-88`) should fold the steps' groups into the badge.
- `target_control.clj`: §0, menu row and chip-text.
- Both footers: `cue_chain_editor.clj:312-316` and `timeline_cue_editor.clj:100-104` drop `pattern-field`. `reroute-field` stays or goes with Reroute.
- Docstrings that name patterns or pads, to fix in the same commit:
  - `grid.clj:17-19`
  - `perform.clj:212-215`
  - `effect_param_ui.clj:1-5`
  - `css/zones.clj:1-5,10-11`
  - `step_grid.clj:1-6,224-226,410-412`
  - `step_grid_editor.clj:1-6`

## 3. Reuse for target steps
- The window and its parts (§0): `grid-body` with its paint gesture (`gesture/capture!`), `key-event`, `beat-lines`, `row-labels`/`row-menu`, `step-numbers`, `toolbar`, `playhead`/`now-line` via `clock-view/ext-clock-redraw` and `fresh-tick` (`clock_view.clj:17-21,160`), and `paint-event` (public, tested).
- The model and handlers: `routing/step_grid.clj` `paint`, `toggle`, `set-length`, `add-row`, `next-row`, `move-row`, `fill-row`, `rotate`, `from-style`, `copy`/`paste`, `cell-at`, `line-cells`, and `handlers/step_grid.clj` open, paint transaction, `close-editor` (`ui.clj:45`) and cursor. Only `locate`, `edit` and the address change.
- Show lock: `show-lock/locked?` at `handlers/step_grid.clj:124,142` and the `locked?` guard. Undo label "Edit Step Grid". The one clipboard: `subs/can-paste? :step-grid` (`step_grid.clj:344`), `clipboard_test step-grid-paste-follows-the-one-clipboard-test`.
- Target menu rows (`target-control/menu-model`) mark `:audience?` groups, but the step grid's `ref-items` (`step_grid.clj:243-256`) drops the "· audience" mark. Target steps rows should keep it (`menu-items` `:101-104`).
- CSS that stays: `.step-*` and `.step-grid-*` (`zones.clj:181-228`), and `.target-chip*`.
- Tests whose bodies carry over with new setup (a cue's target steps in place of `grid-on-a1!` `step_grid_test.clj:41-48`, and a new title):
  - `click-toggles-a-cell-test`
  - `drag-paints-a-row-test`
  - `undo-reverts-a-drag-test`
  - `intra-cell-motion-dispatches-nothing-test`
  - `interrupted-press-finishes-once-test`
  - `keyboard-moves-and-toggles-test`
  - `length-buttons-test`
  - `add-and-remove-a-row-test`
  - `start-from-chase-test`
  - `copy-and-paste-between-grids-test`
  - `playhead-follows-the-clock-test` (reads `[:zone-steps grid-id]` `:525`)
  - `keys-reach-the-grid-through-its-window-test`
  - Also: `keyboard_trigger_test focused-step-grid-keeps-its-space-test`, `step_grid_desc_test rows-say-their-names-test` (its keyframes and fold parts go), `components/step_grid_test` (both), `applied_controls_test step-grid-window-test`, `dialogs_test` step-grid entries (`:121-122,203-205`), and the `ui_gallery.clj:176-178` scene.

## 4. Risks
- **Audience**: `ui_test/perform_test audience-indicators-follow-the-checkbox-test` (`:532-548`) makes a cue audience-reaching through an Alternate pattern whose lane holds `:balcony`. Target steps must count their rows' groups in the same audience reach, or this gating is lost. That is the audience check, not the safety stage; I propose no change there.
- **Tap reactions are zone patterns**: Zone hop, swap, shift and chase (`vibes/reactions.clj:29-31,48-66,81,124,183`) are made with `zone-patterns/preset-instance`. Pinned by `ui_test/vibes_test zone-reactions-in-the-tap-menus-test` (`:440` expects `[:zone-pattern]`), and in README `:251`. The effects-cell question decides their fate.
- **`:zone-step` as a modulator pulse source**: `modulator_editor_test source-choice-shows-its-labels-test` (`:125`) pins `[:hit :accent :flash :vibe :any :cue :zone-step]`.
- **Gallery coverage**: `test/laser_show/ui_gallery_test every-tab-and-dialog-has-a-scene-test` (`:19-22`) fails until root's dialog list and the gallery's scenes agree. Drop `:zone-pattern-editor` from both; give any new dialog a scene.
- **Re-pointing or deleting**, pinned by these tests:
  - `dialogs_test each-dialog-opens-with-its-expected-title-test` (`:90-122,198-205`)
  - `compact_editors_test compact-editors-keep-their-main-gesture-test`, `compact-keyframes-fit-the-card-width-test` (`:287-336`)
  - `whole_map_reads_test live-views-and-their-selectors-for-unrelated-edits-test` (pins `zone-patterns-in-use?` and `pattern-pad` selectors, `:21-61`)
  - `child_context_retention_test outgoing-props-are-context-free-test`, `unchanged-child-props-still-track-selection-and-groups-test` (the ref-list "+" menu follows new groups, `:337-356`). The new "+ Row" needs the same check.
  - `published_effects_test open-editors-show-a-re-registered-effect-once-published-test` (`:115-120`)
  - `grid_test disabled-effect-cell-keeps-menu-and-drag-in-sync-test` (`:394-444`, "new-zone-pattern-menu")
  - `modulator_editor_test keyframe-interp-choice-refreshes-on-undo-test` (`:391-397`)
  - `timeline_editor_test footer-target-and-pattern-on-a-show-test` (`:1002-1003`), `timeline-drag-effect-onto-header-and-chain` (`:719`, zone bank)
  - `rig_report_test effect-only-missing-pin-is-visible-and-repairable-test` (`:194`)
  - `trigger_bank_test learn-menu-items-test` (`:46`, `:pattern-pads/clear-control` as sample data)
  - `applied_controls_test shows-table-sync-test` (`:354-364` uses `wrap-step-grid-control-target`)
- **Saved keys and examples**: none of `resources/default-show` or `resources/examples/*` hold `:zone-patterns` or zone effects (`rg`, *Ran*). All nine `project-metadata.edn:16` hold `:pattern-pads {}`, written from `state/domains.clj:259,486`. Dropping the key changes what the build writes, so `state.examples-test/examples-round-trip-test` fails until they're exported again (header of `cones-1/project-metadata.edn:1-4`).
- **Trigger-map actions in views**: `{:type :pattern-pad :target pad}` and `{:type :zone-step}` (`pattern_pads.clj:17-19`, `subs/routing.clj:211-239`).
- **60 Hz path**: the views only read the tick (`fresh-tick`). The playhead and Now need the per-cue step published in the snapshot (`show_clock.clj:236`), not in app state (asserted at `step_grid_test.clj:539-540`).
- **Colour literals**: `step_grid.clj:194-195` (`Color/web "#4C9AFF"`, `"#FFFFFF"`) breaks the no-hex rule in views; it is baselined at 2 (`test-resources/colour-literal-baseline.edn:27`). Moving the playhead to theme colours lowers the baseline in the same commit. `css/zones.clj` is baselined at 2 (`:17`).
- **Reflection**: `parameter_controls.clj` is baselined at 1 (`reflection-baseline.edn:15`). If the warning sits in the deleted code, the check fails until the baseline is lowered.
- **cljfx.css ordering**: `zones.clj:3-5`. A state rule needs one class more than the rule it overrides. Renaming `.zone-pattern-*` keeps that.

## 5. Rough lines deleted
| File | ≈ lines |
|---|---|
| views/components/zone_pattern_editor.clj | 430 (all 493 with Reroute; ≈60 Reroute + ≈45 rate words otherwise live on) |
| views/components/pattern_pads.clj | 169 |
| views/components/switch_pad.clj | 112 |
| views/dialogs/zone_pattern_editor.clj | 103 (≈25 if Reroute stays) |
| views/components/parameter_controls.clj | 110 (+≈85 with Reroute) |
| views/components/step_grid.clj | 45 deleted, ≈30 changed |
| views/dialogs/step_grid_editor.clj | 20 deleted, ≈20 changed |
| views/components/grid_cell.clj | 35 |
| views/components/effect_param_ui.clj | 10 (+5) |
| effect_bank.clj, browser.clj | 15 (only with Reroute) |
| tabs/grid.clj, tabs/perform.clj, root.clj | 8 |
| css/zones.clj | 70 |
| ui_test/zone_patterns_test.clj | 613 (≈480 if Reroute stays) |
| view/desc tests (zone_pattern_editor, pattern_pads, zone_patterns_desc, dialog title) | 190 |
| step_grid_test.clj | ≈130 deleted (cell, pattern-window, reorder), rest re-set-up |
| other tests (§4 vars) | ≈150 |
| README.md / VISUAL_EDITORS.md | 6 lines rewritten, 1 screenshot |
