# 06 CSS and the subs layer: UI consolidation review

**Status:** Review (2026-12-14) · **Base:** 4e9fd7bd · **Scope:** `src/laser_show/css/**`, how `views/` use its classes, `subs.clj`, `subs/**` · reviewer, read-only

## 1. Summary

The CSS is mostly live now. The halve review's dead blocks are gone, and a class probe found only two dead modifiers. What's left is copying: ~50 module-prefixed text classes are exact copies of a typography role (`tl-field-label`, `target-from`, `zone-pattern-hint` and `switch-pad-strip-label` are all `text-muted` at 11), base/variant pairs re-list every property, and the Shows tab's TC chip is a byte-for-byte copy of the timeline's. The same five dark-panel hex values are typed again in four modules. A rule-dedup probe (*Ran*, §2 Y-3) grouped all 518 leaf rules by their property maps, and the line counts below come from reading each rule. On the subs side, dead subs are fixed (`clj -M:callgraph dead` lists none). There are two copy families: the rig world `{:projectors :rig :zone-groups}` and `rig/rig-inputs` are built by hand in 8 subs and one view, and 3 subs (one of them living in a view namespace) filter the trigger map the same way. **Verified saving ≈ 250 lines** (≈ 215 counted rule by rule, ≈ 35 for Y-10, which changes the look). On top of that, ≈ 45 colour literals come off the baseline, and one drop-target colour bug gets fixed (Y-2).

### Status of earlier findings in this scope (at 4e9fd7bd)

| Earlier finding | Status | Evidence |
|---|---|---|
| halve 02 F1: dead CSS (~270) | **Fixed** | Class probe (*Ran*): every `.class` in `css/` grepped in `src test dev`. The only misses are JavaFX substructures (`arrow-button`, `increment-arrow`, `filler` …), classes built with `str` (`rk-chip-*`, `vibe-lint-*`, `tl-mtc-*`, `zone-pattern-warning-*`) and the dead `shows-tc-freewheel`/`-stopped` (Y-1). `cue_chain_editor.clj` is 64 lines now. |
| consolidation 01 F2: depth families, `zone-map-pad`, the button `action` fn, transport/toggle, vibe `header-button` | **Fixed** | `css/list.clj:223-229` `for d`; `buttons.clj:18-48`; `vibes.clj:15-24`; `zone-map-pad` is gone |
| consolidation 01 F2: `.group-header.group-header-drop-*` written twice | **Still open, and it hides a bug** | `css/list.clj:91-108` vs `:116-133` (Y-2) |
| consolidation 01 F2: `.tab-btn` / `-active` copy | **Still open** | `buttons.clj:94-114` (Y-4) |
| consolidation 02 F6: 14 dead subs | **Fixed** | `clj -M:callgraph dead` (*Ran*) lists no `subs` var |
| halve 02 item: inline `:style` strings to classes (145) | **Partly done** | 127 `:style (str …)` and 56 `:style "…"` in `views/` (*Ran*). 34 of them only set a theme text fill (Y-6). |

## 2. Findings

### Y-1. The Shows tab's TC chip copies the timeline's chip, and two of its modifiers are dead. Med · *Ran*

- `css/shows.clj:73-86` `.shows-tc-chip` and its `-running`/`-freewheel`/`-stopped` rules have exactly the properties of `css/timeline.clj:65-78` `.tl-mtc-chip` and its modifiers. The dedup probe printed both pairs as identical.
- `views/components/show_table.clj:290` only ever uses `shows-tc-running`; `-freewheel` and `-stopped` are dead. `now_playing.clj:142,150` already reuses `tl-mtc-chip` for its TC/CDJ chips, so `shows-tc-chip` is the odd one out.
- **Fix:** delete `shows.clj:73-86`, and have `show_table.clj:290` use `["label" "tl-mtc-chip" "tl-mtc-running"]`. Better, rename the family `tc-chip` and move it to `css/components.clj`, since three surfaces use it. The TC/CDJ chip *builder* is copied too (`show_table.clj:286-291` and `now_playing.clj:140-155`); that part is 04's.
- **Saved:** 14 CSS lines and 3 colour literals (`shows.clj` 13 → 10). **Risk:** none. No test looks up a class; the ids `shows-status-*` stay.

### Y-2. `.group-header` drop rules are written twice, and the hash order lets the depth-0 border beat the drop target. High · *Ran*

**Verify (verify-c):** confirmed bug (depth-0 drop-into/after border `#4A7B9D` not `#4992db`), but cosmetic: Med. 18 lines. No test covers these classes.

- `css/list.clj:91-108` nests `.group-header-drop-into/-before/-after` under `.group-header`. cljfx.css writes that as `.group-header.group-header-drop-*`, and `:116-133` writes the same three selectors again with identical bodies.
- Probe (*Ran*, the generated CSS of `list/list`): the six copies come out at lines 25, 31 and 50 (the top-level ones) and 68, 119 and 142 (the nested ones). `.group-header.group-depth-0` comes out at line 139, after both `drop-into` copies (25, 119) and both `drop-after` copies (31, 68). Both selectors have two classes, so the later one wins. Result: **a depth-0 group header's drop-into and drop-after border is cat-blue `#4A7B9D`, not the drop target's `#4992db`**.
- This is why consolidation's verify found that deleting one copy "changes the colour": either deletion reshuffles the hash order.
- **Fix:** write the depth border as `.group-depth-N` (one class, `list.clj:226`). Every drop rule then outranks it by specificity, whatever the order; that is the rule `css/vibes.clj`'s ns doc already states. Then delete `:116-133`, and diff the generated CSS and a screenshot of a depth-0 group with a drop target.
- **Saved:** 18. **Risk:** low; `list_dnd.clj:77-92` adds and removes the same classes. The colour change is the fix. A TestFX test of the cue chain list's drop (`cue_chain_list_test`) covers the classes, not the colour.

### Y-3. ~50 module classes are copies of a typography role. High · *Ran* (dedup probe) + *Read*

**Verify (verify-c):** confirmed matches, overstated: ~24 classes (not ~50), ~60–68 lines, Med. Risk: `step_grid_desc_test.clj:48` looks up `zone-pattern-hint`; it layers over `label-hint`, so check font-size precedence.

The probe (`/tmp/yprobe/dups.clj`: every registered module's leaf rules grouped by property map) found these exact copies. Each could go in favour of one role class in `css/typography.clj`; the views swap a class name (0 net view lines):

| Role (props) | Copies today | Keep / add | Lines saved |
|---|---|---|---|
| hint: text-muted, 10, italic | `visual-editors .visual-editor-hint` (7 uses), `typography .label-hint` | `label-hint` (and its `"#808080"` becomes `text-muted`: −1 literal) | 4 |
| text-secondary, 10 | `cue-chain-editor .zone-picker-label`, `.group-properties-label`, `typography .text-small` | `text-small` | 7 |
| text-secondary, 11, bold | `rk-section-label`, `rk-header-cell`, `tl-inspector-title` | add `label-section` (+4) | 8 |
| accent-warning, 11 | `rk-refused`, `rk-tempo-flag`, `tl-warning`, `label-warning` | `label-warning` | 9 |
| text-muted, 11, bold | `tl-section-label`, `header-section` | `header-section` | 4 |
| text-muted, 11 | `target-from`, `zone-pattern-hint`, `switch-pad-strip-label`, `tl-field-label` (`tl-hint` too, but it has a `:drop-target` state) | add `label-muted` (+3) | 9 |
| text-muted fill only | `rk-placeholder`, `rk-source-empty`, `inline-edit-placeholder`, `tl-header-name-muted`, theme `.text-muted` | theme `text-muted` | 6 (the first three) |
| orange, 12, bold | `vibe-pad-audience`, `vibe-pad-badge`, `vibe-wizard-status` | one `vibe-badge` | 8 |
| text-muted, 10 | `text-description` (1 use), `group-count-badge` (1 use), `step-number`, `pattern-pad-keys` | `text-description` | 3 |
| identical chips | `rk-chip-duplicate` = `rk-chip-used` | one rule (`".rk-chip-duplicate, .rk-chip-used"` or `import-status` maps `:used` to `"duplicate"`) | 3 |

- **Saved:** ≈ 60 CSS lines.
- **Why it matters:** each feature keeps its own name for the same text role, and a later font-size tweak lands in one of four copies. **Risk:** none for TestFX; no test selects by class (grep of `test/`). The `"vibe-wizard-status"` and `"target-from-*"` the tests use are ids.

### Y-4. Base/variant pairs that re-list every property, and twins with different names. Med · *Read* + *Ran*

| Site | What | Fix | Saved |
|---|---|---|---|
| `css/layout.clj:21-33` `.panel-primary` = `.panel-elevated` (bg-primary is bg-elevated: both `#121212`); `css/theme.clj` `.panel-primary` sets only the bg, and layout's later rule overrides it | three rules for one panel | keep layout's `.panel-primary`, delete `panel-elevated` (`projectors.clj:398`) and theme's copy | 9 |
| `css/forms.clj:10-18` `.text-field-dark` = `.text-field` | it exists because `commit_field.clj:80` replaces the style class | write the key once as `".text-field, .text-field-dark"` | 4 |
| `css/components.clj:23-40` `.chip` / `.chip-selected` | selected re-lists 5 props | `.chip.chip-selected {:-fx-opacity 1.0}` (and `effect_param_ui.clj:81-91` sends both classes) | 5 |
| `components.clj:42-58` `.list-item` / `-selected` | same | compound modifier (`zones.clj:23`) | 4 |
| `layout.clj:50-65` `.output-held-chip` / `.low-fps-chip` | low-fps is held plus `cursor: hand` | one `let` map, `assoc` | 5 |
| `buttons.clj:163-185` `.button-icon` / `.button-close` | 6 of 7 props the same; one use each (`shows.clj:94`, `osc_settings.clj:45`) | one `let` map, the hover differs | 6 |
| `buttons.clj:94-114` `.tab-btn` / `-active` (consolidation 01 F2 leftover) | 4 props repeated | `merge` | 4 |
| `visual_editors.clj:22-45` `.visual-editor-coord-tl/-tr/-bl/-br` re-list the font of `.visual-editor-coord`, which nothing uses | 4×3 repeated props | `custom_param_renderers.clj:208-211,297,302` add `"visual-editor-coord"`; each corner keeps only its fill | 8 |
| `vibes.clj:43-103` `.vibe-header-locked`, `.vibe-countdown`, `.vibe-header-audience`, `.vibe-rec` | the same outlined badge (radius 6, border 2, padding "2 8", bold) in 4 colours | a `badge` fn next to `header-button` | 15 |

- **Saved:** ≈ 60. **Risk:** pixel-identical by construction, except `text-field`. Each module map has more than 8 rules, so it is written in hash order: diff the generated CSS per module before and after, as halve 02 asked.

### Y-5. The timeline's dark-panel palette is typed out in four modules. Med · *Ran*

- `#161616` (panel) appears ×5 in `timeline.clj`, ×4 in `shows.clj`, ×2 in `rekordbox_import.clj` and ×1 in `canvas.clj`.
- `#262626` (panel border) appears ×7, ×4 and ×2; `#2E2E2E` ×9; `#1E1E1E` (row rule) ×2; `#222222` and `#1C1C1C` in both `timeline.clj` and `canvas.clj`.
- `timeline.clj` writes `"#121212"` twice, and that is `bg-base` (`:195`, `:233`).
- The Shows table, the rekordbox dialog and the timeline are meant to look alike, but nothing ties them.
- **Fix:** add `:panel-bg :panel-border :panel-rule :row-rule :lane-folder` to `theme/semantic-colors` (docs/CSS_COLOR_SYSTEM.md rule 1: a new colour goes in theme), and read them in the four modules.
- **Saved:** 0 lines, ≈ 45 literals (`timeline.clj` 34 → ~6, `shows.clj` → ~3, `rekordbox_import.clj` 5 → 0, part of `canvas.clj`'s 17). **Risk:** none; the colours are unchanged.

### Y-6. Settings views hand-write classes that exist as inline `:style` strings. Med · *Read*/*Ran*

- `views/components/settings_card.clj:11-24`: the card's `:style` is `.card` (bg-primary, border-default, width 1) with radius 8 and padding 16, and its title's `:style` is exactly `.header-primary`. Meanwhile `gamepad_settings.clj:11-13` and `keyboard_settings.clj:30-32` build the same card by hand, as `"card"` plus an inline radius. Fix: give `.card` radius 8 and padding 16 (its only other user is `sizing.clj:31`; check it), and have `settings-card/card` use `:style-class`. Moving gamepad and keyboard onto `settings-card/card` is 01's.
- 6 copies of `"-fx-text-fill: " (css/text-muted) "; -fx-font-size: 10;"` (`djlink_settings.clj:102`, `midi_clock_settings.clj:106`, `midi_settings.clj:111`, `osc_settings.clj:130`, `link_settings.clj:86,178` with a padding) are `.text-description`.
- 4 row shells `(str "-fx-background-color: " (css/bg-elevated) "; -fx-background-radius: 4;")` (`addon_settings.clj:35`, `link_settings.clj:16`, `midi_settings.clj:20`, `osc_settings.clj:29`) and 3 empty-state lines in italic muted text with padding 8 (`addon_settings.clj:102`, `midi_settings.clj:91`, `osc_settings.clj:155`) should each become one class (`settings-row`, `settings-empty`).
- 34 styles set only a text fill: `text-secondary` ×23, `text-primary` ×7, `text-muted` ×4, in 11 files (*Ran*). theme.clj already has fill-only `.text-muted` and `.label-primary`; add `.text-secondary`.
- **Saved:** ≈ 20 view lines, minus ≈ 8 CSS: net ≈ 12. The 34 fill swaps are 0 lines but take 34 `css/*` calls out of views. **Risk:** a `:style-class` on a `:label` replaces `"label"`; write `["label" "text-secondary"]`, as `now_playing.clj:167` should too. This lands with 01's settings work.

### Y-7. The rig world and `rig/rig-inputs` are built by hand in 8 subs and a view. Med · *Read*

- `{:projectors (fx/sub-val context :projectors) :rig … :zone-groups …}` is written in `subs/routing.clj:29-31` (`ref-reach`), `:39-41` (`target-groups`), `:159-164` (`pattern-world`, plus the trigger map) and `:291-299` (`group-members`); in `subs/projectors.clj:317-320` (`rig-cards`), `:379-381` (`rig-matrix`) and `:388` (`rig-settings`); and in `subs/vibes.clj:386-390` (`vibe-tap-hints`).
- `rig/rig-inputs` runs again in five of them: `routing.clj:29,258,297` and `projectors.clj:319,388`.
- `(zipmap (rig/e-order inputs) (iterate inc 1))` is copied in `projectors.clj:320` and `routing.clj:299`.
- One view computes it too: `views/components/zone_pattern_editor.clj:343` `(rig/e-order (rig/rig-inputs world))`.
- **Fix:** in `subs/routing.clj`, add `rig-world` (the three maps), `rig-inputs` (`rig/rig-inputs` of it, computed once per rig change), and `rig-positions` (`{id n}`). The eight subs and the view read those.
- **Saved:** ≈ 15 lines, and `rig-inputs` runs once per change instead of five times. **Risk:** `whole_map_reads_test` and `child_context_retention_test` count selector runs. The deps are the same three maps, so the counts should hold; run both.

### Y-8. Three binding-list subs filter the trigger map the same way, and one lives in a view namespace. Med · *Read*

- `views/components/trigger_bank.clj:57-65` `target-bindings` is a sub (its docstring says so) with 4 view callers: `grid_cell.clj:209`, `show_table.clj:459`, `timeline/recording.clj:72` and `toolbar.clj:52`.
- `subs/routing.clj:210-219` `pattern-pad-bindings` and `subs/vibes.clj:84-89` `vibe-role-bindings` are the same `keep`/`sort-by pr-str`/`vec` with a different match.
- Each match is `(= target (learn-attempt/learn-target action))` for the targets `{:type :pattern-pad :target pad}`, `{:type :zone-step}` and `{:type :vibe :role role}`: `learn-target` selects `[:type :target :role :slot]` (`input/learn_attempt.clj:22-27`), and `binds-role?` (`vibes/library.clj:58`) matches on `:type` and `:role`.
- **Fix:** move `target-bindings` to `subs/input.clj`. `pattern-pad`, `step-pad`, `vibe-pad` and `vibe-control` call it, and `pattern-pad-bindings` and `vibe-role-bindings` are deleted. `vibe-fader-bindings` (`vibes.clj:440`) reads `:macro-map` and stays.
- **Saved:** ≈ 16, and a sub leaves a view namespace. **Risk:** a vibe-role action that also carried `:target` or `:slot` would stop matching. Check with `subs/vibes_test` and `pattern_pads` tests.

### Y-9. `css/core.clj` accessor twins. Low · *Read*/*Ran*

- Four pairs return the same value: `green` and `accent-success`, `orange` and `accent-warning`, `blue` and `selection-bg`, `border` and `border-default` (`css/core.clj:73-100` vs `:41-71`).
- `bg-primary`, `bg-surface` and `bg-elevated` are all `#121212`.
- docs/CSS_COLOR_SYSTEM.md:183 says to prefer the semantic name.
- **Fix:** delete `green`, `orange`, `blue` and `border`, and move their 26 call sites (*Ran*: 7, 15, 2 and 2) to the semantic accessor. `red` needs an `accent-danger` accessor first. Update the doc's table (`:146-163`).
- **Saved:** ≈ 16 (accessors) and 4 doc lines. **Risk:** none.

### Y-10. Seven classes style the same two-state pill. Med · *Read* (changes the look)

- `.chip`/`.chip-selected` (`components.clj:20-37`, the Visual/Numeric mode switch, which also carries inline font and padding at `effect_param_ui.clj:74-99`).
- `.visual-editor-modulator-toggle`/`-active` (`visual_editors.clj:73-85`).
- `.modulator-toggle`/`-active` (`buttons.clj:29-37,145-149`).
- `.tl-toggle` and `.tl-segment` (`timeline.clj:90-110`).
- `.vibe-option`/`-active` and `.vibe-slot`/`-active` (`vibes.clj:280-305`).
- All are an off pill and an on pill (blue, green or accent) at 3–4 sizes.
- **Fix:** one `pill` fn in `buttons.clj` (`bg on-bg size padding`) and the 7 families as one-line calls, or one `.pill`/`.pill-on`/`.pill-sm` family.
- **Saved:** ≈ 35 (64 rule lines to ≈ 29). **Risk:** a visual change, unless each call keeps today's numbers. Take a screenshot of the effect editor, the Vibes tab and the timeline toolbar (ui-gallery). This touches 03's parameter editors (the mode switch in `effect_param_ui.clj`, the modulator toggle) and 04's timeline toolbar.

### Y-11. Generic dialog classes live in the cue chain editor's module. Low · *Read*

- `css/cue_chain_editor.clj:11-55` holds `.dialog-content`, `-footer`, `-section`, `-placeholder`, `-placeholder-text` and `-separator`, which 7–10 dialogs use.
- `.dialog-header`, `.dialog-name-label` and `.dialog-name-field` live in `components.clj:128-154`.
- `zone-pattern-warning` is the app's generic warning line too (`perform.clj:210`, `step_grid_editor.clj:76`).
- The `tl-icon-button`, `tl-toggle` and `tl-segment` classes, which the timeline module owns, are the Shows bar's buttons too (`now_playing.clj`, `show_sync.clj`: 15 `tl-icon-button` uses in 7 files).
- **Fix:** rename the module `css/dialogs.clj` and move the header rules into it. Rename `zone-pattern-warning` to `warning-line` and `tl-icon-button` to `icon-button` when 05/04 touch those files.
- **Saved:** 0 (moving lines frees none). **Risk:** none. It's a readability win for whoever touches the dialog chrome (05).

### Y-12. Three hand-made m:ss formatters, beside `timecode/format-clock`. Low · *Read*

- `subs/rekordbox.clj:74-77` `import-length-text`, `views/components/show_table.clj:111-117` `duration-text` (the same as `timeline/timecode.clj:128-135` `format-clock` but for `%d` minutes) and `views/components/vibe_rotation.clj:12-14` `m-ss` all format a duration.
- **Fix:** one `common.text/clock-text` with `{:pad-minutes?}`, or accept `format-clock`'s `05:07`.
- **Saved:** ≈ 12. **Risk:** a visible text change if the padding is unified; the Shows table's duration has TestFX asserts (04's `show_table` tests). This belongs to 04.

### Y-13. Subs that read a whole top-level map for one key. Low · *Read*

- `subs.clj:454,458,468` (`preview-grid-layout`, `preview-grid-cells`, `preview-show-labels?`) do `(get-in (fx/sub-val context :config) …)`, so dragging the grid split (`[:config :window :grid-split]`) re-runs them.
- `subs.clj:480` `list-ui-state` reads all of `:list-ui`, so a drag in one list re-runs every list's sub.
- `subs/projectors.clj:115,128,134` read all of `:projector-ui`, which `:scanning?` and the discovered devices write.
- Results compare equal, so no view re-renders; the cost is selector runs and cache churn.
- **Fix:** `(fx/sub-val context get-in [:config :preview :grid-layout])` and the like.
- **Saved:** ≈ 0–3. **Risk:** none.

### Kept on purpose (checked, don't fold)

- `subs/vibes.clj` wrappers `cell-vibes` → `indexed-cell-vibes`, `vibe-cell-blocked` → `cell-blocked`, `vibe-pick-label` → `subs/cue-label-data` and `vibe-pick-fx-label` → `pick-fx-label` look like pass-throughs. But `test/laser_show/subs/vibes_test.clj:172-186` asserts `identical?` across an unrelated edit. The outer layer keeps the old value while the inner one recomputes to an equal one, so the deletion test fails. Keep.
- `subs.clj:cell-display-data` vs `cue-label-data` share `grid-content`, but differ in what they depend on (active, selected); the split is the point of `cue-label-data`'s docstring.
- Subs that make text (`dark-status`, `connection-status-of`, `rekordbox-import-summary`, `vibes-tab-label`) are pure and tested as subs. Moving the strings into views would not shrink anything.

## 3. Proposed work

**Quick wins (S, none change pixels except where noted)**

1. Y-1: the TC chip family. Edit `css/shows.clj` and `show_table.clj:290`, and lower the colour baseline.
2. Y-2: depth rule to `.group-depth-N`, delete `list.clj:116-133`. Diff the generated CSS and take a screenshot of a depth-0 drop. Fixes a colour.
3. Y-3: typography roles. One commit per module: rekordbox, timeline, zones, cue-chain-editor, visual-editors, vibes. Diff each module's generated CSS, and lower `typography.clj`'s baseline.
4. Y-4: the base/variant `merge`s, minus `text-field` if in doubt. Diff the generated CSS.
5. Y-9: delete the accessor twins, then update the doc.

**Medium refactors (M)**

6. Y-5: the dark-panel theme keys. Touches theme, timeline, shows, rekordbox and canvas; drops ≈ 45 literals.
7. Y-7: `rig-world`, `rig-inputs` and `rig-positions` subs. Run `whole_map_reads_test`, `child_context_retention_test`, `subs/projectors` and `subs/routing` tests, and the rig strip and zone groups UI namespaces.
8. Y-8: `input-subs/target-bindings`. Run `subs/vibes_test`, the pattern pads tests and `trigger_bank` UI tests.
9. Y-6: settings classes, together with 01's settings-card work.

**Larger efforts (M–L, need a screenshot pass)**

10. Y-10: one pill family, with ui-gallery screenshots before and after.
11. Y-11: the `dialogs` module and the `icon-button`/`warning-line` renames, when 05 and 04 rewrite their chrome.

## 4. Order and dependencies on the other perspectives

- Y-1 to Y-5 and Y-9 own only `css/**` and class strings, so they can go first. They conflict with no view refactor except on class-name strings.
- Y-6 lands with **01** (settings & forms). 01 decides whether `gamepad_settings` and `keyboard_settings` move onto `settings-card/card`; Y-6 gives that card its class.
- Y-10 touches **03** (`effect_param_ui.clj` mode switch, `modulator_param_control.clj` toggles) and **04** (`timeline/toolbar.clj`). Do it after 03 settles the parameter editor rows, or inside 03's lane.
- The TC/CDJ chip builder (Y-1's view half) and Y-12's formatters are **04**'s.
- Y-11's dialog CSS module follows **05**'s dialog header/footer component, if 05 makes one: the classes should move with it.
- Y-7 and Y-8 are subs only, with no view owner except `zone_pattern_editor.clj:343` (03) and `trigger_bank.clj:57` (02 lists/banks owns `trigger_bank.clj`). Land them before 02 or 03 restructure those files.
- If **07** removes a surface (for example S2's Zone Groups tab), `group-members`, `zone-groups-tab-list`, `ref-reach` and `.list-item` go with it, and Y-7 shrinks.

## 5. Owner questions

- **Y-10, the pill toggles:** should the Visual/Numeric switch, the modulator toggle, the timeline toggles and the Vibes slot/option buttons share one look? (a) ★ Yes, one pill family. Each size stays as today, and only the on-colour is unified to blue. (b) Keep each colour (green for modulators, blue for the rest); only the code is shared. (c) Leave them.
- **Y-12, durations:** should "4:07" and "04:07" become one format? (a) ★ `m:ss` everywhere, with `format-clock` keeping its padded minutes only on the ruler. (b) Leave them.
