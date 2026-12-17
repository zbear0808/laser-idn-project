# 02 Lists, banks, pads and grids: UI consolidation review

**Status:** Review (2026-12-14)   **Read at:** 4e9fd7bd (worktree `ui-consolidation-review/review`)
**Scope:** `views/components/` list, list_dnd, show_table, cue_browser, trigger_bank, effect_bank, preset_bank, tabbed_bank, grid_cell, grid_tab, drag_drop_cell, pattern_pads, switch_pad, vibe_pads, vibe_picker, vibe_strip, vibe_controls, vibe_rotation, step_grid, group_matrix, zone_chips, tabs; `views/tabs/` grid, effects, perform, vibes (5,035 lines). Paths are under `src/laser_show/`. Everything is *Read* unless it says *Ran*.

*Ran*: `git grep` for every caller and prop named below; a class probe over `css/{vibes,zones,list,grid_cells,layout}.clj` (every `".class"` literal, grepped in `src test dev` outside `css/`): no literal class is unused.

## 1. Summary

The widget families in this scope are already mostly one component each: the three grid cells share `generic-grid-cell`, the two banks share `tabbed-bank`, every learn menu shares `trigger-bank/learn-menu-items`, and both lists' drags go through `drag-drop-cell`. What's left is one family that never got shared (the Perform pads: the vibe pad is written out by hand next to `switch-pad`, and so is its pulse bar, three times), the tap-reaction menu and its role names written twice, two rename text fields with the same lifecycle, props that no caller uses (five in `list-editor`, plus its seven `:or` defaults), and a drag-feedback path in `list_dnd` that repeats what the rendered state already shows. No list or table here should merge with another: each one's selection model differs (§ 5). **Verified saving: ~150 src lines** (L-1…L-8, L-10, counted by reading both copies), **+~40 if L-9 checks out live, +18 CSS (06's), and ~17 test lines.** Two items are owner decisions that UX reviews raised before (U5, U6), and they could delete ~60–200 more.

## 2. Prior findings in this scope: status at 4e9fd7bd

| Earlier finding | Status | Evidence |
|---|---|---|
| consolidation 01 F1: list senders, toolbar buttons, `with-menu`, `build-style-classes` | **fixed** | `list.clj:60-67` `send!`/`send-selection!`, `:422-432` `tool-button`, `:259-269` `with-menu`, `:92-125` `cond->` |
| 01 F2, list CSS: depth rules | **fixed** | generated at `css/list.clj:226` |
| 01 F2, list CSS: `.group-header.group-header-drop-*` written twice | **still open** | nested at `css/list.clj:91-107`, top-level again at `:116-133`; see L-11 |
| 01 F2, zones pad families | **moot** | the zone-map pads went in 60f1626e; only `.pattern-pad` is left (`css/zones.clj:138`) |
| 01 F2, vibes header buttons | **fixed** | `css/vibes.clj:15` `header-button` map |
| 01 F3: learn menus | **fixed** | `trigger_bank.clj:64` `learn-menu-items`, used by grid_cell, pattern_pads, vibe_pads, show_table, toolbar, timeline recording |
| 01 F3: vibe learn rows | **fixed** | `vibe_controls.clj:15` `learn-row` |
| 01 F3: the cells' trigger items | **mostly fixed** | `grid_cell.clj:203` `cell-learn-items`; "Configure Controls…" is still written twice (L-5) |
| 01 F14: `show_table` describe defs | **fixed** | `show_table.clj:382-393` uses `partial` inline |
| 01 F14: `show_table` row guards | **still open** | five `(if (nil? (:id row)) no-row …)`, `:257`, `:271`, `:305`, `:366`, `:471` (L-8) |
| 01 F15: rename fields | **still open, and now unblocked** | tech-debt/12 P3's blur rule is in both fields (`list.clj:190`, `inline_edit.clj:15`); L-4 |
| 01 § 5: effect/preset banks as pass-throughs | **rejection still right** | 3 and 2 callers, each owns its tabs and data; only the tab defs shrink (L-10) |
| 01 § 5: `step_grid` `small-button`/`caption` | **still right** | one file each |
| halve 02 Q02-9 (step grid, zone patterns), Q02-10 (groups in chains) | **undecided** | no answer recorded in `plans/` (`grep Q02-10`). Q02-10 (a) would delete most of `list.clj`'s group code and `list_dnd`'s group drops (§ 5) |

## 3. Findings

### L-1. The Perform pads: the vibe pad, its pulse bar and its keys label are copies of `switch-pad`'s. **Med** · ~30 src · S · *Read*

- **Pad shell.** `vibe_pads.clj:58-77` writes out the same label as `switch_pad.clj:50-60` `shell` + `:62-76` `large`: `:focus-traversable false`, `:pick-on-bounds true`, a pointer event on mouse/touch press, the context menu, `:content-display :graphic-only`, and a mouse-transparent centred v-box of children. It differs only in size (min 120×140, max-height 300 against 64), spacing (6 against 2), and that it also sends the pointer event on *release*.
- **Pulse bar, three times.** The same `ext-clock-redraw` + `#'vibe-pads/redraw-pulse!` + transparent region with `:user-data` = its source, at:
  - `vibe_pads.clj:120-131`
  - `pattern_pads.clj:108-119` (`pulse`, which already borrows `vibe-pads/redraw-pulse!`)
  - `tabs/perform.clj:205-212` (the header flash)
- **Keys label, twice.** `vibe_pads.clj:113-119` rebuilds `trigger-bank/bindings-text` by hand (`str/join " · " (map binding-label …)`), with "Right-click to learn a control". `pattern_pads.clj:32-48` `keys-text`/`keys-label` has the same label with "Right-click to learn".
- **Since 60f1626e, `switch_pad.clj` has only one caller** (`pattern_pads.clj`; `git grep switch-pad/` finds nothing else). Its `strip` `:flow?` is always true and `row` `:spacing` is always 10 (`pattern_pads.clj:150`, `:166`).
- **Fix.** Make `switch_pad.clj` the Perform pad namespace. Its public API: `shell` taking `:release?`, `large` taking `{:widths :min-height :max-height :spacing}`, `pulse-bar [id source w h class]` (~12 lines, which takes `redraw-pulse!` from `vibe_pads`), and `keys-label [id bindings class]`. Then:
  - `vibe_pads/pad` builds through `shell` and `large`.
  - The header flash and both pads use `pulse-bar`.
  - Drop `:flow?` and `:spacing`.
  - The two prompts become one, which simple-ux's "Right-click to learn once" nit (`plans/2026-12-12-simple-ux-review/00-overview.md:103`) asks for. That changes the vibe pad's words; say so in the commit.
- **Saves:** shell ~8, pulse ~17 (32 lines to 12 + 3 calls), keys ~7, props ~3: **~30 net**.
- **Risk:** ids stay the same (`vibe-pad-<role>-pulse`/`-keys`, `pattern-pad-<pad>-pulse`, `vibe-header-flash`). Run `perform-test`, `zone-patterns-test` (tooltips `:359-444`), `vibes-test`, `vibe-pads-test`.

### L-2. `list-editor`: five props no caller sets, and seven `:or` defaults. **Med** · ~20 src / ~17 test · S · *Ran* (grep)

- **Callers.** `list-view/list-editor` has four callers: `tabs/projectors.clj:436`, `dialogs/cue_chain_editor.clj:231`, `:251`, `dialogs/effect_chain_editor.clj:81`. None of them passes `:compact?`, `:scrollable?`, `:show-enable-toggle?` or `:get-group-context-menu`. Only `cue_chain_editor.clj:263` passes `:allow-groups? true`, which is the default anyway.
- **The unused branches:**
  - `compact?`: the branch at `list.clj:484` is dead.
  - `scrollable?`: the `:else items-vbox` arm at `:474-482` is dead.
  - `allow-groups?`: the `when` at `:502` and the `and` at `:454` are dead.
  - `show-enable-toggle?`: threaded through `row`, `render-list-item`, `group-header` and `list-item-card` (`:273`, `:307`, `:337`, `:362`, `:381-407`, `:459`).
  - `:menus {:item … :group (or get-group-context-menu get-context-menu)}` (`:599-600`) is always one fn.
- **`:or` defaults.** The `:or` block at `:574-580` breaks AGENTS.md § Defaults: every caller passes `:header-label` and `:empty-text`, and `:fallback-label` wherever the registry path uses it. Make them required.
- **Tests.**
  - `test/laser_show/views/chain_editor_subscriptions_test.clj:74` is the only `:scrollable? false`. Its render counts are of fn components, not the scroll pane, so dropping the prop should leave the counts alone. Run it.
  - `test/laser_show/events/cue_chain_handlers_test.clj:500-516` `list-editor-component-rendering-test` only checks that a map literal is a map, and it's the one `:get-group-context-menu` use: delete it (−17 test).
- **Saves:** ~20 src. **Risk:** low. Run `cue-chain-list-test`, `item-effects-test`, `chain-editor-subscriptions-test`, `projectors-layout-test`. **Note:** if Q02-10 (a) cuts groups, do L-2 in the same commit.

### L-3. The tap-reaction menu and its role names, twice. **Med** · ~15 src · S · *Read*

- **Role names.** `grid_cell.clj:295-296` `reaction-groups` and `tabs/vibes.clj:134-135` `role-names` are the same five-entry map (`{:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :any "HIT, ACCENT or FLASH"}`).
- **Menu shape.** `grid_cell.clj:298-311` `new-reaction-menu` and `tabs/vibes.clj:137-166` (`tap-menu-section` + `tap-menu`) build the same thing from `reactions/templates`: one group per role, a disabled header item, separators between groups, one item per template. They differ only in:
  - the roles (all of them in template order, or a given list);
  - hints (none, or greyed-out entries);
  - the item id prefix (`new-reaction-`, `vibe-tap-`);
  - the event (`:effects/new-reaction`, `:vibe/add-reaction`).
- **Fix.** `role-names` goes into `vibes/reactions.clj`, which is pure words for its own roles. `tap-menu-section` (already public and pure, and tested at `ui_test/vibes_test.clj:362`) moves next to it as `reactions/menu-section`. One public `reaction-menu-items [roles hints id-prefix event]` in a views ns both files can require (`views/components/trigger_bank.clj` sits beside the other shared menu items) builds the items. Both call sites shrink to one call.
- **Saves ~15.** **Risk:** ids kept. Run `grid-test` (`:356-444`), `vibes-test`, `effects-handlers-test`.
- simple-ux (`00-overview.md:47`) notes "Tap reactions ▾" shows twice on the Vibes tab (the vibe's and the slot's). That's 07's to decide; L-3 doesn't change it.

### L-4. Two rename text fields with the same lifecycle. **Med** · ~20 src · S–M · *Read*

- **The copies.** `list.clj:175-221` (`cancel-rename-in!`, `rename-done!`, `commit-rename-in!`, `rename-blurred!`, `rename-text-field`) and `inline_edit.clj:11-50` (`done!`, `on-blur!`, `rename-text-field`) do the same five things:
  - focus on create, then select all on the next pulse;
  - a focus listener that applies on blur;
  - unchanged text cancels;
  - Enter commits, Escape cancels;
  - a `::done` property so blur after Enter or Escape does nothing.
- **Where they differ.** List rows find their command address from the node's lineage when the input comes (`list-address`, the stale-closure rule). The dialog field reads its events from `:user-data`.
- **Fix.** Make `inline_edit.clj`'s field the one public `rename-field` with `{:id :value :style-class :placeholder :commit! :cancel!}`. `commit!` and `cancel!` are top-level fns of the field (`#'list/commit-rename-in!`, or the dialog's `user-data` readers), never closures, so the lineage lookup stays. `list.clj` keeps only its two senders.
- **Others.** The timeline header's track and take rename (`visual_editors/timeline/header.clj:144-157`) is a third copy; it's 04's to adopt. `show_table.clj`'s edit field (`:187-246`) is a table-cell editor with Tab navigation and refusals: keep it separate.
- **Saves ~20 here** (~10 more if 04 adopts it). **Risk:** `dialogs-test`, `cue-chain-list-test`, `item-effects-test`, `main-window-test` (the dialog name fields).

### L-5. Grid cells: a copied menu item, a hand-copied display map, a dead default and a dead sub key. **Low** · ~16 src · S · *Read*/*Ran*

- **Configure item.** "Configure Controls…" is built twice, at `grid_cell.clj:269-278` (cue, id `configure-triggers-menu-item`) and `:383-390` (effects, no id). Fold it into `cell-learn-items`, which already takes the cell type (−8). Giving the effects item the same id is harmless: `app_lifecycle_test` looks it up inside one cell's menu.
- **Display map.** `effects-cell` `adapted-data` (`:355-365`) copies eight keys out of `display-data` by hand, where `grid-cell` uses `assoc` (`:225-235`). Use `(assoc display-data :effect-lines … :has-trigger? … :learning? …)` (−7).
- **Dead default.** `generic-grid-cell`'s `(or size [80 60])` (`:80`) is dead: every caller passes `:size` (`grid_tab.clj:84`, `vibe_picker.clj:63`), and `grid-tab/cell-size` owns the `[80 60]` default. Its docstring says `:context-menu-items` "show only while it is empty", but both callers always pass menu items.
- **Dead sub key.** `subs.clj:318-321`'s `:display-text` in `effect-cell-display-data` has no reader in `src` (*Ran*: `git grep display-text`); `effects-label` builds the text again. Delete it with its `subs_test.clj:103-136` expectations (−4 src). Name this to 06.
- **Risk:** `grid-test`, `app-lifecycle-test`, `grid-tab-test`, `subs-test`.

### L-6. Segmented choice buttons: one shape in four files. **Low** · ~12 src · S · *Read*

- **The shape.** A row of buttons, one per choice, whose class gets `-active`/`-selected` when it's the current value, at:
  - `tabs.clj:4-27` `styled-tab-bar` (tab-btn)
  - `tabs/vibes.clj:217-229` `slot-tabs` (vibe-slot)
  - `:231-236` `option`, used three times in `pool-options` (vibe-option)
  - `:121-132` `energy-buttons`
  - `step_grid.clj:372-374` (three length buttons)
- **Fix.** Extend `styled-tab-bar` to `choice-buttons {:choices [[v text tip]] :value :id-fn :event-fn :class :active-class :spacing}`. Each site keeps its classes, so nothing on screen changes.
- **Dead props in `tabs.clj`.** `:spacing` (`:21` `(or spacing 0)`) is never passed. The non-map `on-action` branch (`:12-14`) is never taken: every caller passes a map (`root.clj:81`, both banks, `custom_param_renderers.clj:397`).
- **Saves ~12.** Worth doing only if 05 or 06 touch these files anyway. **Risk:** the ids `<tab>-tab` and `vibe-slot-<s>` (`setup_dialogs_test.clj:380`, `calibration_editor_test.clj:53`, `vibes-test`).

### L-7. Group membership: the same click event and mark colour in two tabs. **Low** · ~10 src · S · *Read*

- `group_matrix.clj:80-86` `cell-event` and `tabs/zones.clj:126-131` `member-event` are the same `case` (`:all` → exclude from All, `:custom` → toggle the group).
- `group_matrix.clj:74-78` `mark-color` and `zones.clj:157-158` colour a mark the same way.
- **Fix.** `zone_chips.clj` already holds "the marks … both tabs show": add `member-event` and `mark-color` there.
- **Moot if** U1 / S2 (Zone Groups folded into Projectors) deletes `zones.clj`'s members panel. 07 decides that; this finding is the cheap fallback.

### L-8. `show_table`: five copies of the empty-row guard. **Low** · ~8 src · S · *Read*

`show_table.clj:257`, `:271`, `:305`, `:366` and `:471` each write `(if (nil? (:id row)) no-row …)`. One `(defn- for-rows [f] (fn [row] (if (nil? (:id row)) no-row (f row))))` around the column describes and `row-desc` covers all five. This is consolidation 01 F14's second half, still open. **Risk:** `show-table-test`, `shows-tab-test`.

### L-9. `list_dnd`: drop and drag classes are set by hand as well as rendered. **Worth exploring** · ~40 src · M · *Read*

- **The two paths.** `list_dnd.clj:73-97` (`current-drop-target-node`, `drop-indicator-classes`, `clear-…!`, `set-drop-indicator-class!`) and their ~20 call lines in the drag handlers (`:112-125`, `:127-197`, `:199-236`) add and remove `chain-item-drop-*`, `group-header-drop-*` and `chain-item-dragging` on the node. Every one of those handlers also dispatches `:list/update-drop-target`, `:list/start-drag` or `:list/clear-drag`, and the row renders the same classes from that state (`list.clj:92-125` via `list-ui`).
- **Why it matters.** Two writers of one class list. cljfx's `:style-class` replaces the whole list on each render, so a class added by hand lasts only until the next render or until the hand-written clear. It is also inconsistent: a dragged group header gets `chain-item-dragging` by hand (`:112`) and `group-header-dragging` from state.
- **Fix.** Delete the hand-set path and keep the rendered one.
- **Check first, live.** Does the drop indicator still follow the pointer during a drag's nested event loop on macOS and Windows? `cue_chain_list_test.clj:519` reads `chain-item-dragging` on a row. If the rendered classes lag, keep the hand-set path and say why in `list_dnd`'s ns docstring. Add the check to `plans/2026-11-25-manual-checks.md` if headless can't show it.

### L-10. Small dead or single-use bits. **Low** · ~14 src · S · *Ran* (grep)

- **`effect_bank.clj:9-19`.** `effect-bank-tab-definitions-with-zone` re-lists the three tabs. Write it as `(conj tabs {:id :zone …})`. Both defs, and `preset-bank-tab-definitions`, have no caller outside their own file: make them private (−5).
- **`tabbed_bank.clj:35`, `:39`.** The `:items` prop is never passed (every caller uses `:items-by-category`), so the `(or items …)` goes (−2).
- **`drag_drop_cell.clj:209-216`.** `make-drag-done-handler` is a zero-arg fn that returns the constant `drag-done`. Make `drag-done` public; three callers (−4).
- **`switch_pad.clj`.** `strip`'s `:flow?` and `row`'s `:spacing` are single-valued (in L-1 if done together; −3).

### L-11. CSS in this scope (for 06). **Low** · ~18 CSS + 2 inline styles · S

- `css/list.clj`: the three `.group-header-drop-*` rules nested under `.group-header` (`:91-107`) and the top-level `.group-header.group-header-drop-*` (`:116-133`) write the same selectors twice. Delete one copy, per verify-a, and diff the generated CSS. consolidation 00 § 3 says delete the nested copy and keep the later one, or the drop border changes colour.
- `grid_tab.clj:199` styles the title inline exactly as `.header-primary` (`css/typography.clj:10`), except that `white` stands where the class has `text-primary`. `:205` styles the empty hint exactly as `.label-secondary`. Use the classes. Check that `text-primary` is white before calling it pixel-identical.
- `cue_browser.clj:88-175` has five inline `-fx-text-fill` styles (glyph, name, section label, the no-places note, the title) where classes belong. 06 owns the colour sweep.

### L-12. Owner surfaces that duplicate another (for 07; see § 6)

- **Learning the five controls in two places.** Every Perform pad's right-click menu already learns, cancels and clears its control (`vibe_pads.clj:78-85`). The Vibes tab's Controls panel does the same per role, plus Learn all (`vibe_controls.clj:46-96`, ~50 lines).
  - simple-ux U5 ★ moves the learning to Perform.
  - The two fader rows (`:98-112`) are the only place faders are learned: `slider_meters.clj` has no learn. They need a home on Perform first.
- **Step grid toolbar.** `step_grid.clj:383-394` and `moves-and-pads` (`:409-432`) repeat the zone pattern editor's Rate, Step on, Offset, Restart on and Moves (simple-ux U6 ★: fold the step grid into the pattern editor). That's 03's and 07's; nothing in this scope blocks it.

## 4. Proposed work

**Quick wins (S, one commit each, focused tests only):**
1. **L-2:** `list-editor`'s dead props, the `:or`s and the no-op test. Tests: `-n laser-show.ui-test.cue-chain-list-test`, `item-effects-test`, `laser-show.views.chain-editor-subscriptions-test`.
2. **L-5 + L-10:** cells, banks, tabs, `drag-done`. Tests: `grid-test`, `grid-tab-test`, `tabbed-bank-test`, `subs-test`.
3. **L-8:** `for-rows`. Tests: `show-table-test`, `shows-tab-test`.
4. **L-3:** `reactions/role-names` + `menu-section`, and one `reaction-menu-items`. Tests: `grid-test`, `vibes-test`.

**Medium (one views lane):**
5. **L-1:** the Perform pad namespace (`switch_pad.clj` widened; pulse bar and keys label shared). Tests: `perform-test`, `zone-patterns-test`, `vibe-pads-test`, `vibes-test`. One wording change (the learn prompt) is named in the commit.
6. **L-4:** `inline-edit/rename-field` with `:commit!`/`:cancel!` vars. Tests: `dialogs-test`, `cue-chain-list-test`, `main-window-test`. Tell 04 the header can adopt it.
7. **L-6:** `choice-buttons`, only alongside 05/06 edits to `tabs.clj` or `vibes.clj`.

**Larger / needs a check or an answer:**
8. **L-9:** delete `list_dnd`'s hand-set classes after a live drag check (macOS, Windows). If headless can't show the lag, add it to the manual checks.
9. **L-7:** only if U1/S2 keeps the Zone Groups tab.
10. **L-12:** with 07's U5 and U6.

No item touches `animation/`, `routing/`, `services/` or the safety stage, so no contact sheet or `Safety-reviewed:` is needed. Lint each with `clj -M:kondo --lint src/laser_show/views src/laser_show/vibes`.

## 5. Rejected

- **One entity-list component for the vibes list, the Zone Groups list, the shows table and the chain list.** Each has a different selection model:
  - chains: multi-select, groups, clipboard by `list-type`, drag;
  - shows: a TableView with a slow-click edit;
  - vibes: one edited vibe and one playing, reordered with ↑/↓ buttons;
  - zone groups: one selection, sections by kind.

  Putting vibes into `list-editor` would need `allow-groups? false` back (L-2 removes it) and a clipboard type vibes don't have. The selection shapes would have to be unified first, which costs more than it saves.
- **One `bank` instead of `effect-bank` + `preset-bank` + `tabbed-bank`.** This repeats consolidation 01 § 5, and it's still right. Each wrapper owns its own tab data, subscriptions and defaults.
- **`vibe-strip` chip and `vibes.clj` `vibe-card` as one button.** They share only their text line (`name + energy-dots + "· now"`). Their look, graphic, focus and event differ, and a merge saves under 5 lines.
- **Merging `generic-grid-cell`'s three callers further.** `vibe_picker` already reuses it with an overlay; the cue and effects menus differ in content, and the shared part is in `cell-learn-items`.
- **`step_grid`'s `small-button`/`caption`, `cue_browser`'s `header-button`/`section-label`.** Each is used only inside its own file.

## 6. Order and dependencies on the other perspectives

- **01 settings & forms:** L-4 puts `rename-field` in `inline_edit.clj`. If 01 touches `commit_field`/`inline_edit`, land L-4 after that.
- **03 parameter & visual editors:** the U6 step grid fold (L-12) is theirs. L-2 doesn't touch `effect_param_ui`.
- **04 timeline & shows:** after L-4, the timeline header's rename (`header.clj:144`) can adopt `rename-field`. L-8 touches only `show_table.clj`'s guards, and 04 may own that file: one lane, not two.
- **05 tabs/dialogs/chrome:** L-6 extends `tabs.clj`'s `styled-tab-bar` (`root.clj:78` uses it). L-7 touches `tabs/zones.clj`.
- **06 CSS & subs:** L-11 (the duplicate drop selectors, inline styles in `grid_tab` and `cue_browser`), and L-5's dead `:display-text` sub key.
- **07 UX, what to remove:** U1/S2 (makes L-7 moot), U5 (L-12), U6 (L-12), Q02-10 (groups in chains, which overlaps L-2 and L-9).

## 7. Owner questions

- **Q-L1. Where the five vibe controls and the two faders are learned.** Today you learn a control from a pad's right-click on Perform, or from the Controls panel on Vibes; you learn a fader only on Vibes.
  - (a) ★ Learn the controls on Perform only, and give the faders' meters on Perform the same right-click Learn/Clear: about −50 lines on Vibes, one place for each.
  - (b) Keep both.

  This is simple-ux U5. If 07 already asks it, answer it there.
- **Q-L2. The learn prompt under each Perform pad.** It reads "Right-click to learn a control" on the vibe pads and "Right-click to learn" on the pattern pads.
  - (a) ★ One shorter phrase, "Right-click to learn", on both, as L-1 makes them share one label.
  - (b) Keep both phrases (L-1 then passes the phrase in).
