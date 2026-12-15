# 05 Tabs, dialogs and app chrome (prefix C)

**Status:** Review (2026-12-14) · **Read at:** 4e9fd7bd (the branch head 2291cab8 has no `src/` diff from it) · **Reviewer:** 05, read-only.
**Scope:** `views/root.clj`, `toolbar.clj`, `status_bar.clj`, `keys.clj`, `key_triggers.clj`, `components/{title_bar,tuck_bar,rig_strip,status_dot,text,group_matrix}.clj`, `tabs/projectors.clj`, `tabs/zones.clj`, `dialogs/*.clj` (for the editors that 03 and 04 own, only their header, footer and buttons).

## 1. Summary

The app has 17 dialogs, and each one builds its own window body. They come in two shapes. **Question and form dialogs** (11 of them) use a padded v-box with a header label, body labels and a right-aligned row of buttons. **Editor windows** (6) use a zero-spacing v-box with an optional `dialog-header`, a growing body and a `dialog-footer` row with a spacer. `dialogs/common.clj` gives them a shared stage, but no shared body, footer or button. Its `close-button` is used by 5 dialogs, while 5 others build their own Close, in three different colour and Esc combinations.

There are three places that edit which lasers are in which group, plus All and the tags: the inspector, the rig strip's group matrix and the Zone Groups tab. Their click logic is copied word for word. The chrome holds some dead code (the env in `root.clj`, the HeaderBar props in `title_bar.clj`, a prop of the status bar) and five copies of the menu wrapper.

**Verified total, behaviour-preserving: about 230 src lines** (C-1 to C-5 and C-7 to C-11, each counted by reading both sides). **About 110 more** go if the owner merges Zone Groups into Projectors (C-6, the 2026-12-12 U1 decision). **About 55 more** come from 03's effect editor taking over the projector's copy (C-13, not verified).

## 2. Findings

### C-1. The question and form dialogs each hand-build the same body, footer and buttons. **High** · ~100 net · S–M · *Read*

**Verify (verify-a):** confirmed, overstated: ~80–95 net. Needs a `:primary` (not default) role for `confirm` OK and `hazard-ok`; making `hazard-ok` or editors' Close the default button changes Enter (hazard: owner's call, safety-adjacent).

- **Body shell** `{:fx/type :v-box :id … :spacing 12|16 :padding 20 :pref-width … :style-class [container-primary|dialog-content] :children [header-label … footer]}`, at: `about.clj:12-17`, `confirm.clj:61-67`, `hazard.clj:38-43`, `recovery_offer.clj:29-35`, `unsaved_confirm.clj:28-34`, `quantize_settings.clj:57-63`, `ilda_export.clj:36-42`, `add_projector_manual.clj:78-82`, `rig_report.clj:40-46` and `:201-206`, `zone_group_editor.clj:85-89`.
  - Two class names do one job: `recovery_offer` and `unsaved_confirm` say `dialog-content`, the rest `container-primary`. The two CSS rules are the same background (`css/cue_chain_editor.clj:12`, `css/layout.clj:132`; 06 owns the CSS).
- **Footer** `{:fx/type :h-box :alignment :center-right :spacing 8 :children [buttons]}`, at: `about.clj:44-58`, `confirm.clj:90-93`, `hazard.clj:48-61`, `recovery_offer.clj:50-65`, `unsaved_confirm.clj:44-64`, `quantize_settings.clj:91-106`, `ilda_export.clj:73-88`, `add_projector_manual.clj:120-134`, `rig_report.clj:60-74` and `:218-233`, `zone_group_editor.clj:127-150`, `rekordbox_import.clj:249-267`.
- **Buttons:** there are 24 hand-written button maps of 5 to 7 lines each. Their flags drift:
  - Cancel has no `:cancel-button` in `add_projector_manual.clj:123` or `zone_group_editor.clj:131`, so Esc doesn't cancel there. The zone group Cancel has no `:id` either.
  - Add Projector and Create Group have no `:default-button`.
  - Close is `button-primary` in `about.clj:52`, `rig_report.clj:227`, `step_grid_editor.clj:96`, `zone_pattern_editor.clj:85` and `common.clj:30`, but `button-secondary` with `:cancel-button` in `quantize_settings.clj:94`. The 2026-12-12 simple-UX S4 finding ("Close is green in most dialogs, two green buttons in one") is still open.
  - `common/close-button` exists, and 5 dialogs hand-build their own Close anyway.
- **Fix:** add to `dialogs/common.clj`:
  - `(question-body {:id :width :spacing :title :children :buttons})`. It adds the header-primary title when `:title` is given, always uses one class (`container-primary`), and ends with the footer row.
  - `(dialog-button {:id :text :role :disable :tooltip :on-action})`, with `:role` one of `:cancel` (secondary, `:cancel-button`), `:ok` (primary, `:default-button`), `:danger` (danger), `:secondary` or `:close` (secondary, cancel and default both).
  - `close-button` becomes `(dialog-button {:role :close …})`.
  - `confirm/buttons` keeps its `safety?` logic and builds on `dialog-button`.
  - The colour rule for buttons then lives in one `case`.
- **Lines:** counted per file, about 117 out (shells ~5 each, footers ~3 each, buttons ~4 each), less ~20 for the two helpers: **~100 net**. If 01 lands the halve review's `text/button` builder first (2026-12-12 halve 02 item 3), `dialog-button` sits on top of it and the button share moves there.
- **Behaviour changes, on purpose:** Esc cancels Add Projector and New Zone Group, and Enter adds or creates. Close turns grey wherever the owner picks ★ in Q-C1.
- **Risk:** every `:id` stays. `confirm_test.clj:7-31` pins `select-keys [:id :text :cancel-button :default-button :style-class]` of the confirm buttons, so `:role :ok` must give exactly those keys. `dialogs_test.clj:279-291` (default-button focus) and `setup_dialogs_test.clj:139-168`. Run `dialogs-test`, `setup-dialogs-test`, `rig-report-test`, `confirm-test`, `main-window-test`.

### C-2. The editor windows repeat their body, footer and placeholder. **Med** · ~30 net · S · *Read* · 03 and 04 own the editors

- **Shell** `{:v-box :spacing 0 :style-class "dialog-content" :pref-width :pref-height}` + body (`:v-box/vgrow :always`) + `{:h-box :alignment :center-left :spacing 12 :style-class "dialog-footer" :children [left… region-hgrow right…]}`, at:
  - `cue_chain_editor.clj:207-212` and `:299-339`
  - `effect_chain_editor.clj:61-65` and `:110-123`
  - `timeline_cue_editor.clj:22-43` (show-gone) and `:57-107`
  - `step_grid_editor.clj:50-101`
  - `zone_pattern_editor.clj:47-90`
  - `cell_trigger_editor.clj:29-64`, a hybrid: `container-primary` with a `dialog-footer` aligned right.
- **Placeholder** `{:v-box :vgrow :always :alignment :center :style-class "dialog-placeholder" :children [{:label … "dialog-placeholder-text"}]}`, at `step_grid_editor.clj:81-88`, `zone_pattern_editor.clj:63-69`, `cue_chain_editor.clj:264-270` (plus bare `dialog-placeholder-text` labels at `:63, :167, :178`). `timeline_cue_editor.clj:31-36` writes the same box without the classes, so its placeholder isn't styled. Halve-review F13 (the "Select an effect" placeholder ×3, which 03 owns) is the same shape.
- **Fix:** add to `dialogs/common.clj`:
  - `(editor-body {:width :height :header :body :footer-left :footer-right})`, which inserts the spacer.
  - `(placeholder {:id :text})`.
- **Lines:** ~6 per window ×6 + ~5 per placeholder ×4, less ~15 for the helpers: **~30**.
- **Risk:** `main_window_test.clj:183,195` looks up `.dialog-footer`, so keep the class. The editor lanes (03, 04) do the per-file edits.

### C-3. `row` is copied word for word in two dialogs. **Low** · 9 · S · *Read*

- `quantize_settings.clj:30-38` and `ilda_export.clj:17-25` are the same fn (`h-box` spacing 12, `min-width 70` label-secondary, control).
- **Fix:** if 01 builds its labelled-row component, use that. Otherwise make it one public `common/form-row`.

### C-4. The Zone Groups tab copies the group matrix's click logic. **Med** · ~12 · S · *Read*

- `tabs/zones.clj:125-131` `member-event` is the same fn as `components/group_matrix.clj:80-86` `cell-event`: the same `case` on `:kind`, the same two events.
- The mark colours differ for no stated reason: `zones.clj:158` puts `"#808080"` on every mark that isn't a member, while `group_matrix.clj:74-78` shows `:excluded` in `css/red` and the rest in `"#707070"`. The same laser reads differently on the two screens.
- **Fix:** make `group-matrix/cell-event` and `mark-color` public, using `css/text-muted` instead of the hex. `zones.clj` calls them, and its colour becomes the matrix's.
- **Risk:** `zones_desc_test`, `zone_groups_tab_test`, `rig_strip_test` (marks by id).

### C-5. The inspector shows "Exclude from All" twice. **Low** · ~12 · S · *Read*

- `tabs/projectors.clj:265-281` shows an orange note and an **Exclude from All** button for an audience laser in All. Directly under it, `:282-296` shows the **Exclude from All** check-box, always.
- Both send `:projectors/set-exclude-from-all`. The rig strip's All row (`group_matrix.clj:82-84`) and the Zone Groups tab's All group (`zones.clj:159-166`) do too.
- **Fix:** keep the check-box, and put the orange note beside it as its warning. Delete the button.
- **Risk:** the id `projector-audience-exclude-button`; grep `rig_card_test` and `projectors_layout_test` before deleting it.

### C-6. Three surfaces edit the same group membership. **High** (UX) · ~110 if merged · L · *Read* · owner decision

**Verify (verify-b):** confirmed, slightly overstated: ~100 net. Same decision as 07 U-1: don't add the two savings.

- **Membership** in your groups, All, Crowd Scanning and Graphics is edited in three places:
  - the inspector's tag boxes and Exclude from All (`projectors.clj:234-296`);
  - the rig strip's group matrix (`group_matrix.clj:123-159`), which already has `+ Group`, and whose row names jump to the Zone Groups tab (`:zone-groups/show`, `events/handlers/zone_groups.clj:25-29`);
  - the Zone Groups tab's member strip (`zones.clj:125-258`: `member-event`, `laser-item`, `vp-item`, `members-panel`, `outputs-panel`).
- This is simple-UX S2 and 2026-12-12 U1, both still open. The tab's member strip shows the same lasers, in the same order, with the same marks (`zone-chips/member-mark`) as one row of the matrix.
- **What only the tab has:**
  - the group list with its reach counts;
  - the details (kind, description, usage, Edit…, Delete…);
  - the show's default target;
  - the virtual projectors' membership (`vp-item`, `zones.clj:175-192`). The matrix covers lasers only (`routing/rig.clj:547-561`).
- **Fix, if U1 = A:**
  - A click on a matrix row name selects that group in a group inspector under the strip, in place of the laser inspector. That inspector holds the details, the explanation and the VPs.
  - Delete `laser-item`, `members-panel` and `outputs-panel` (~110 lines).
  - The group list goes into the strip header's "Groups" menu, or stays as the matrix rows.
  - The default target moves to the rig header.
  - Remove the `:zones` tab from `root.clj:62`.
- **Risk:**
  - `zone_groups_tab_test`, `zones_test`, `zones_desc_test`, `rig_report_test.clj:162`, `rig_strip_test.clj:313` (each waits for `:active-tab :zones`).
  - The ids `zone-output-*`, `zone-mark-*`, `zone-group-*`.
  - `[:ui :active-tab]` values change, with no migration needed (AGENTS § No Users).
  - 07 owns the UX call, and this is its implementation.

### C-7. `title_bar.clj` writes the same menu wrapper five times and holds dead props. **Med** · ~45 · S · *Read*

- `file-menu`, `edit-menu`, `transport-menu`, `view-menu`, `help-menu` (`title_bar.clj:237-291`) are 11-line copies that differ by id, label and items (File adds `:on-showing`).
- **Fix:** one `(menu id label items)` fn, with `menu-bar` mapping it over `[["file" "File" file-menu-items] …]`. That's 55 lines down to ~15.
- **Dead code:**
  - `header-bar-props`' `:leading`/`:trailing` (`:29-32`) and `:left-system-padding`/`:right-system-padding` (`:27-28`): nothing sets them (*Ran* `rg`).
  - `app-icon-view` destructures an unused `fx/context`.
  - `app-icon`'s docstring says "Lazy-loaded", but it is an eager `def`.
- **Risk:** `menu_bar_test` (ids `file-menu`, `file-menu-label` …; keep the id scheme).

### C-8. `root.clj`: a dead env and two copies of the divider listener. **Low** · ~15 · S · *Ran*

- `layout-config` (`root.clj:47-52`) goes into `fx/ext-set-env` (`:197-198`), but no `ext-get-env` reads `::layout-config` (*Ran* `clj -M:callgraph callers`: its only caller is `root-view`; `rg ext-get-env` finds only test-support). The ns docstring ("the theme through fx/ext-set-env") is wrong.
- **Fix:** delete the def and the wrapper (~9 lines).
- `remember-split` (`root.clj:83-89`) and `remember-divider` (`projectors.clj:670-677`) are the same MOUSE_RELEASED + `keys/on-divider?` filter, with different events. **Fix:** one `keys/divider-released-filter` taking a fn of the position, or an event key (~6 lines).
- **Risk:** `projectors_layout_test`, and the main split's tests in `main_window_test`.

### C-9. Two trigger-mode pickers (consolidation F8 remainder). **Low** · ~12 · S · *Read*

- `toolbar.clj:131-155` `trigger-mode-selector` and `dialogs/common.clj:52-77` `trigger-mode-dropdown` are the same label + `text/cells` combo over `{:id :name}` options.
- The `text/cells` half of F8 is **fixed**; the picker merge is **still open**.
- **Fix:** one `(trigger-mode-picker {:id :options :value :on-value-changed :width :tooltip})` in `common` or `text`.
- **Risk:** `toolbar-test`, `dialogs-test` (ids `trigger-mode-selector`, the cue editor's picker).

### C-10. The status bar and toolbar have dead props and their own status dot. **Low** · ~20 · S · *Read*

- **Status bar:**
  - `status-item`'s `:or {alignment :center-left size text-size}` (`status_bar.clj:25`) breaks AGENTS "Defaults, not `or`".
  - `:alignment` has no caller (*Ran* `rg`: the three callers and `status_bar_test.clj:26-41` never pass it). Delete it, and make `:size` required where it differs (frame stats).
  - The "nothing here" label `{:fx/type :label :text "" :pref-width 0}` appears 4 times (`:72, :100, :204, :223`). Make it one private `nothing`, or use `text/optional-label`.
- **Toolbar:** `connection-indicator` (`toolbar.clj:264-275`) is a second status dot: a region with `status-indicator-*` classes (`css/layout.clj:35-48`). The other is `status_dot/status-indicator`, a circle filled by accessor colours, used by the rig card and the settings. The two disagree: "connecting" is orange in the toolbar and blue in `status_dot`.
  - **Fix:** `status_dot` takes over the mapping, with the four classes or its accessors.
  - **Cost:** `toolbar_test.clj:47-70` and `streaming_status_test.clj:65` pin the class names, so either keep the classes as `status_dot`'s output or update those tests.
- **Still open, outside this file:** "Effects" always reads 0 µs (`services/show_clock.clj:62`), consolidation Q3/05 F3. It is dev mode only now.

### C-11. The Projectors tab and rig strip style by hand, against the colour rule. **Med** (rule) · ~15 view net · S · *Read* · 06 owns the CSS side

- **Section headers:** "FIT GUARD", "TEST PATTERN" and "CALIBRATION EFFECTS" use `:style "-fx-text-fill: #808080; -fx-font-size: 11; -fx-font-weight: bold;"` (`projectors.clj:327, 495, 597`). The Zone Groups tab uses class `header-section` for the same job (`zones.clj:45-49, 69-71`). Use `header-section` (one private `section-label` in projectors).
- **Hex and `white` literals** (AGENTS: never a hex literal in views):
  - `projectors.clj:430, 463, 523, 536, 577, 633, 699, 703`
  - `rig_strip.clj:246, 470, 474`: the card's whole base style, with `.rig-card` having no base rule, only `.rig-card-low` (`css/layout.clj:67`)
  - `zones.clj:28, 150, 158, 303`
  - `group_matrix.clj:78`
  - `rig_report.clj:117`
  - `zone_group_editor.clj:36`
- **Fix:**
  - The headers use `header-section`, the titles `header-primary`, the subtitle `label-secondary`, the empty text `label-hint`.
  - `.rig-card` and `.rig-card-selected` rules replace the inline `cond` (`rig_strip.clj:470-474`).
  - The remaining greys use `css/text-muted`.
- **Risk:** pixel changes are possible where `#808080` ≠ `text-muted`, so check the contact sheet or gallery for `tab-projectors`. `rig_card_test` may read `:style`; grep it.

### C-12. Two dialog handlers are fns that dispatch twice. **Low** · ~6 · S · *Read*

- `zone_pattern_editor.clj:82-84` (Remove, then close) and `cue_chain_editor.clj:334-339` (close, then New Show from Cue) are `(fn [_] (events/dispatch! …) (events/dispatch! …))` closures over the render's `cue-key` or `col row`.
- AGENTS § Stale closures asks for an event map. **Fix:** one event map each, with the handler closing the dialog (or `:dispatch-n`).
- **Risk:** `zone_patterns_test`, `cue-chain` tests.

### C-13. The projector inspector copies the effect parameter editor. **Med** · ~55 · M · not verified · 03 owns it

- `projectors.clj:364-431` (`projector-effect-address`, `make-projector-param-events`, `standard-effect-params-editor`, `effect-parameter-editor`) rebuilds the `:chain/update-param` events and the rgb-curves/corner-pin dispatch that `components/effect_parameter_editor.clj:20-120` already does for every other domain.
- The shared editor adds the keyframe panel only when a parameter is modulatable (`fixed-only?`, `:79-87`).
- **Worth exploring:** call the shared editor with `:domain :projector-effects` and `:size :compact`. 03 to check whether the calibration effects' descriptors keep the keyframe panel and modulators off.

### C-14. The zone group editor's Save carries the typed values. **Low** · ~8 · S · *Read*

- `zone_group_editor.clj:141-150` puts `:name :description :color` from the render into the event. The handlers (`events/handlers/zone_groups.clj:55-64, 233-241`) could read `[:ui :dialogs :zone-group-editor]`, which already holds them.
- The event map would become `{:event/type :zone-groups/save}`, with one handler branching on `:editing?`.
- The ns docstring's "Features:" list is stale.
- `color-presets` (`:14-25`) are hex values the group saves (data, not theme), so they are fine. The UX "hide Hex behind Custom…" finding is **still open**.
- **Risk:** `setup_dialogs_test.clj:161-168`, `main_window_test.clj:258-269`.

### Not findings (checked, keep)

- `tuck_bar.clj`: one caller (`timeline/toolbar.clj`), with a pure `row-plan` and its own test. Merging it into the caller fails the deletion test: its layout math would move into a 500-line file.
- `keys.clj`, `key_triggers.clj`: one home each. The `(get-in s [… :keyboard :enabled?] true)` default (`key_triggers.clj:39`) is a read-site default AGENTS would move to `state/domains.clj`. It is outside the UI ask, so it goes to deslop.
- `status_dot.clj` and `text.clj` are small and well used (`text/cells` has replaced the double cell fns everywhere in scope).
- `rig_strip.clj` (616 lines): the card is one concern. Splitting it into `rig_card.clj` would move lines, not drop them.

### Earlier findings in scope: status at 4e9fd7bd

| Finding | Status |
|---|---|
| consolidation 01 F9 (unsaved_confirm body twice) | **Fixed** (`question`, `unsaved_confirm.clj:26-64`); moving it to common for all dialogs is **open**, and is C-1 |
| consolidation 01 F8 (combo cells ×2) | cells **fixed** (`text/cells`); trigger pickers **open** (C-9) |
| consolidation Q3 / 05 F3 (Effects µs always 0) | **open** (dev-only) |
| halve 02 item 3 (view builder fns), F10/F11/F13 | **open**; C-1's `dialog-button` and C-2's `placeholder` should build on them |
| halve Q02-13 (keep rig report and ILDA export) | kept, as ★ |
| simple-UX S2 / U1 (Zone Groups overlaps Projectors) | **open** (C-6) |
| simple-UX S4 (green Close, two green buttons) | **open** (C-1 roles) |
| simple-UX "Remove… under the calibration effects" | **open** (`projectors.clj:604-612`) |
| simple-UX small dialogs: Quantize has no heading | **open** (`quantize_settings.clj:57-106`) |
| simple-UX: About without its version | **fixed** (`about.clj:35-38`) |
| simple-UX: main buttons disabled with no reason (Add Projector, Create Group, Quantize) | **open**: none has a tooltip saying why |
| simple-UX: Unsaved changes cramped | looks **fixed** in code (the button row is its own child); pixels not checked |

## 3. Proposed work

**Quick wins (S, low risk):**
1. C-8: delete the dead env and share the divider filter (`root.clj`, `projectors.clj`, `keys.clj`). Run `main-window-test`, `projectors-layout-test`.
2. C-7: one `menu` fn and the dead HeaderBar props (`title_bar.clj`). Run `menu-bar-test`.
3. C-4 + C-3: share `cell-event`/`mark-color`, and the dialogs' `row`. Run `zones-desc-test`, `zone-groups-tab-test`, `dialogs-test`.
4. C-10: the status bar's `:or` and dead prop, and the four empty labels. Run `status-bar-test`.
5. C-12, C-14: event maps in place of the two-dispatch fns and the typed-values Save. Run `zone-patterns-test`, `setup-dialogs-test`.

**Medium refactors:**
6. C-1: `question-body` + `dialog-button` in `dialogs/common.clj`, then the 11 dialogs one per commit (M). The owner answers Q-C1 first. Tests as listed in C-1.
7. C-11: projector and rig-card styles to classes (S–M), with 06's CSS. Look at the gallery before and after.
8. C-9 + C-10's status dot: one trigger picker, one status dot (S).
9. C-5: one Exclude from All in the inspector (S).

**Larger efforts:**
10. C-2: `editor-body` + `placeholder`, done in the 03 and 04 editor lanes (M).
11. C-6: merge Zone Groups into Projectors, if U1 = A (L). Steps:
    1. The group inspector under the strip, opened from the matrix row names.
    2. The VP rows and the default target move.
    3. Delete the tab's member strip and the `:zones` tab.
    4. Update the five tests.
12. C-13: the projector inspector on the shared effect parameter editor (M, 03).

## 4. Order and dependencies

- **01 (settings and forms):** C-3's `form-row`, and the halve review's `text/button`/`row` builders. If 01 builds them, C-1's `dialog-button` goes on top (do 01's first, or C-1 defines `dialog-button` and 01 reuses it; agree one owner).
- **02 (lists, banks, grids):** `zones.clj`'s `group-item` list (`:17-43`) hand-builds select styling (`list-item`/`list-item-selected`). If C-6 keeps the list, it should use 02's list component.
- **03 (parameter and visual editors):** C-13, and C-2's editor windows (cue and effect chain, zone pattern, step grid). C-2's `placeholder` covers halve F13.
- **04 (timeline and shows):** `timeline_cue_editor.clj` takes C-2's `editor-body`.
- **06 (CSS and subs):** C-1 picks one of `dialog-content`/`container-primary` (06 deletes the other). C-11 needs `.rig-card` and `.rig-card-selected` rules. C-10's status-dot classes.
- **07 (UX, what to remove):** C-6 is U1's implementation, C-1's roles are S4's button rule, and C-5 is part of "one place per setting".
- **Inside 05:** C-4 before C-6 (C-6 deletes `zones.clj`'s copy anyway; C-4 is the cheap form if U1 ≠ A). C-1 before C-2 (same helpers file).

## 5. Owner questions

- **Q-C1. Dialog button colours.** (a) ★ Green (primary) only for the action a dialog exists for (Save, Restore, Export…, I understand, Set up rig). Close, Cancel and Not now are grey; a destructive answer is red. (b) Close stays green where it is the only button.
  - Today Close is green in 5 dialogs and grey in Quantize. Either answer makes the rule one `case` in `dialog-button`.
- **Q-C2 (= 2026-12-12 U1).** Should the Zone Groups tab merge into Projectors, with groups selected and edited from the rig strip's matrix rows (C-6)? ★ A, as that review recommended. It removes a tab and ~110 lines, and one of the three ways to edit membership.
