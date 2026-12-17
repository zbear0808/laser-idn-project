# 03 Parameter and visual editors: consolidation review

**Status:** Review (2026-12-14)   **Read at:** 4e9fd7bd (branch `ui-consolidation-review/review`)
**Scope:** `views/components/` parameter_controls, modulator_param_control, effect_param_ui, effect_parameter_editor, preset_param_editor, applied_value, transform_advanced, target_control, slider_meters, measured, gesture, safety_editor, zone_pattern_editor; `visual_editors/*` except `timeline/` and `timeline_editor.clj`; `dialogs/` effect_chain_editor, cue_chain_editor, cell_trigger_editor, step_grid_editor, zone_pattern_editor. Paths are under `src/laser_show/`. Everything is *Read* unless marked *Ran* (`grep`/`rg` and `git log` only; no tests run).

## 1. Summary

Since the 12-07 review this area has been cleaned up a good deal. The effect-param pass-through (F4), the labelled rows (F7), the combo cell fns (F8), the canvas axes (F16) and most of the modulatable editor shell (F6) are done. The thing the brief asked about most, canvas editors that each copy one drag/draw loop, **doesn't exist any more**: all eight canvases go through `ci/interactive-canvas` (`canvas_interaction.clj:425`), which owns press, drag, pump, settle, undo and the readout. What's left are smaller copies. The biggest are (a) two prop-forwarding `case` dispatchers that write every prop out in each arm, (b) the numeric slider-and-field pair written three times across `parameter_controls` and `modulator_param_control`, and (c) the modulated-row header written twice inside `modulator_param_control`. Behind those come the keyframe panel's dead option labels and one-caller wrappers, and a few canvas helpers (arrow nudge, distance, tooltip) copied four or five times. Two structural items save no lines but put code where it belongs: about 190 lines of zone-pattern *wording* that live in a view namespace and are required by two other views, and a stale-closure-shaped place-list editor that a menu helper in `target_control` already nearly covers. **Verified saving: about 290 src lines** (each counted by reading both sides; ~200 of it counted line by line, the rest ±20 %). No finding touches the safety stage.

## 2. Findings

### Status of earlier findings in this scope

| Id | Status at 4e9fd7bd | Evidence |
|---|---|---|
| 12-07 F4 `effect_param_ui` pass-through | **fixed** (`80f5ac33`) | `custom-param-renderer-internal` and the aliases are gone; the arms share `canvas` and `modulatable` maps (`effect_param_ui.clj:52-53`); `actual-mode` is one `if` (`:41-43`). Not done: folding `effect_param_ui.clj` (164 lines, one caller `effect_parameter_editor.clj:98`) into its caller. That's still worth doing, see P-4 |
| 12-07 F6 modulatable editor shell | **mostly fixed** (`194ad3fa`) | `modulator-parts` (`custom_param_renderers.clj:98-119`) builds the header, params and readout once. What's left is hue vs hue-shift (P-9), and hue-shift still puts its params after the canvas (`:471`, Q11) |
| 12-07 F7 labelled rows | **fixed** (`e42f4d94`) | `labelled-choice` (`keyframe_modulator_panel.clj:81-93`) and `field-row` (`modulator_param_control.clj:71-81`). One stray: `modulator-param-text` (`:151-169`) still builds the label by hand, with the `#909090` label and a `#404040` field style |
| 12-07 F8 combo cell fns | **fixed** (`f47d34ad`) | `text/cells`. Only 2 `:button-cell` sites are left in views (*Ran*) |
| 12-07 F13 "Select an effect" placeholder | **still open** | `effect_chain_editor.clj:37-45`, `cue_chain_editor.clj:54-62`, `effect_parameter_editor.clj:132-140` (P-5) |
| 12-07 F16 canvas axes | **fixed** (`f876040d`) | `ci/draw-axes!` (`canvas_interaction.clj:29-38`), used by scale and spatial |
| 12-12 halve 02 F5 param rows written twice | **still open** | see P-2 and P-3. Part of it needs no handler change (P-2's sites 1 and 3) |
| 12-12 halve Q02-2 / Q02-3 cut the drawn editors / keyframes | **unanswered** | no plan records an answer (*Ran* `grep Q02-2 plans`). P-9 and P-10 are worth doing only if Q02-2 is (c) or (b) |
| 12-07 "not read in depth": `safety_editor`, `zone_pattern_editor`, `canvas_interaction` | read now | P-6, P-7, P-10, P-12 |

### P-1. Two dispatchers forward every prop by hand in each arm. **Med** · ~62 src · S · low · *Read*

- `parameter_controls.clj:436-487` `param-control`: nine `case` arms, each building a map of the same 5–7 props (`:param-key :param-spec :current-value :on-change-event :on-text-event :label-width`). 52 lines.
- `modulator_param_control.clj:474-494` `modulatable-param-control`: the same for three arms. Its first arm already does it the short way (`(assoc (dissoc props :fx/context) :fx/type …)`).
- `modulator_param_control.clj:219-240` `modulator-params-editor`: five arms, each `{:param-def … :current-value (get modulator-config (:key param-def)) :on-change-event …}`.
- **Fix.** In each one, `(assoc (dissoc props :fx/context) :fx/type (case … :choice param-choice :ref param-ref … param-slider))`. Every component destructures only the keys it reads, so the extra keys do nothing. `param-choice`'s `(or id …)` (`parameter_controls.clj:153`) is then dead (no caller passes `:id`) and goes too. In `modulator-param-slider`, `(or on-text-event on-change-event)` (`:88`) goes as well: its one caller passes the same event for both.
- **Saves.** 52→14, 21→9 and 22→10 lines, so ~62.
- **Risk.** No test reads these maps' shape (*Ran* grep). Run `parameter-controls-test`, `modulator-param-control-test`, `-n laser-show.ui-test.modulator-editor-test`, `preset-param-editor-test` and `zone-patterns-test`.

### P-2. The numeric slider + text field pair, three times. **Med** · ~20 now (+~20 with halve F5) · S · low · *Read*

- Site 1: `parameter_controls.clj:97-131` `param-slider`, an `applied-control` around a `gesture/slider` (id `param-<k>-slider`, `slider-source-id :slider`, `int-slider` merge, `major-tick-unit (/ (- max min) 10)`), then `number-field` (id `param-<k>-field`, `int-text` or `%.2f`, the event with `:param-key :min :max :is-int?`).
- Site 3: `modulator_param_control.clj:345-377`, the static branch of `modulator-param-control`. It has **the same ids, the same event keys and the same reads**. Only the widths (120/50 vs 150/55) and the field's inline style differ (`"-fx-background-color: #404040; -fx-text-fill: white; …"`).
- Site 2: `modulator_param_control.clj:83-114` `modulator-param-slider`. It's the same shape, but uses `:mod-param-key`/`:mod-param-min/max` and `param-id`.
- **Fix.** Make one public `param-controls/slider-and-field [{:keys [param-key param-spec value change-event text-event slider-width field-width]}]` that returns the two descs. Site 1 becomes `(apply param-row label width (slider-and-field …))` and site 3 puts the two in its h-box. Use one field style (the `param-text-field` class), which drops one hex literal. Site 2 joins only after halve F5's handler change (`:modulator/update-param` reads `:param-key`/`:min`/`:max`), which is the events side, not this perspective's.
- **Saves.** 68→~46 now; site 2 then saves ~20 more.
- **Risk.** `modulator_param_control_test.clj:44-52` reads `[:children 0 :children 2 :children 1 :text]`, and `parameter_controls_test.clj:13` reads `[:children 1 :value]`. Keep the child order, or change both paths. The ids stay. The slider gets wider in the modulatable row only if you pick one width (visible; keep both widths as props if not).

### P-3. `modulator-param-control` and `modulator-choice-control` write one modulated row twice. **Med** · ~35 · S–M · low · *Read*

- Both build: a label (inline `-fx-text-fill: #B0B0B0; -fx-font-size: 11;`, at `:338-341` and `:432-435`), the ∿ `modulate-toggle` with a "Stop modulating" tooltip, then `modulator-type-selector` while modulated, else a static control, then `modulator-params-editor` (`:390-395`, `:467-472`).
- The four modulator events (toggle, set-type, update-param, retrigger) are built by hand three times: `visual-editor-modulator-header` `:267-271`, `modulator-param-control` `:313-322`, and `modulator-choice-control` `:437-446` (inline).
- **Fix.** A private `(mod-events base param-key spec)` that returns `{:toggle :set-type :update :retrigger}`, and a private `modulated-row [{:keys [label label-width modulated? current-type events static extra]}]` that both controls call, each passing its own `static` desc (P-2's pair, or the choice combo). Use `param-controls/param-row` (make it public) for the label, so the `label-secondary` class replaces two hex literals. That's a visible change to the label grey; 06 owns the colour.
- **Risk.** `modulator-editor-test` (the `modulate-<k>` and `modulator-type-<k>` ids stay), and the `hf-status-static-field-text` path above.

### P-4. `effect_parameter_editor` builds four event templates by hand; `effect_param_ui` has one caller. **Low** · ~15 (+~15) · S · low · *Read*

- `effect_parameter_editor.clj:48-76`: `on-change-event`, `on-text-event` and `spatial-event-template` are each `(if keyframe-enabled? (assoc base :event/type :keyframe/… :keyframe-idx i) (assoc base :event/type :chain/…))`. `on-color-change-event` is the same with `:effect-path` left out.
- **Fix.** `(let [ev (fn [kf-type chain-type] …)])`. Saves ~15.
- `effect_param_ui.clj` (164 lines) has one src caller (`effect_parameter_editor.clj:98`). Folding it in, keeping `custom-param-renderer` as a public var in the caller, saves the ns header and docstrings (~15). `child_context_retention_test.clj:213` names `effect-param-ui/custom-param-renderer` and would follow. This is 12-07 F4's last bullet.

### P-5. The "PARAMETERS / Select an effect from the chain" placeholder, three times (12-07 F13). **Low** · ~16 · S · one owner yes · *Read*

- `effect_chain_editor.clj:37-45` and `cue_chain_editor.clj:54-62` each branch on "no effect" and draw the header and placeholder. `effect_parameter_editor.clj:140` already draws `[keyframes-panel header placeholder advanced]` for a nil `effect-def`, and every read it does on a nil effect is nil-safe.
- **Fix.** Pass the nil effect straight through.
- **Visible.** The chain editors pass no `:size`, so they're compact (`sizing.clj:70`, `:titles? false`). The empty state would then lose its "PARAMETERS" title, which is what the selected state already does. Owner question O-3.
- **Tests.** No test asserts the empty-state text (*Ran* grep). `compact-editors-test:265` checks the title only for a selected effect.

### P-6. The place-list editor sends whole lists from render-time closures; its menu is a copy of `target-control/menu-items`. **Med** (stale-closure rule) · ~15 view, net ~0 · S–M · low · *Read*

- `parameter_controls.clj:252-304` `param-ref-list`: `send!` dispatches `(into (subvec refs 0 i) (subvec refs (inc i)))`, `(conj refs %)` and so on. These are new lists worked out from the `refs` this render saw. That's the queued-stale-value case `docs/STALE_CLOSURES.md` names. `param-ref` (`:310-323`) does the same.
- In the same file, `param-ref-table` (`:346-393`) already does it right: it sends ops (`:chain/edit-ref-table {:op :remove :from …}`), and the handler reads the current table.
- `ref-menu-items` (`:228-240`) renders `target-control/menu-model` rows exactly like `target-control/menu-items` (`target_control.clj:69-98`). It differs only by `:taken?` → `:disable`, and by taking an `on-pick` fn instead of an event template. The `"✓ "`/`"   "` check text is written four times: `target_control.clj:66-67`, `parameter_controls.clj:236`, `zone_pattern_editor.clj:417` and `step_grid.clj:248` (02's).
- **Fix.**
  - Add `:disable (boolean taken?)` to `menu-items`'s ref arm and make `check` public.
  - Give the list one handler, `:chain/edit-ref-list {:op :remove :index i | :toggle :target r | :set-pair :index i :target r}`, beside `edit-ref-table`.
  - The ×, + and pair pickers then send event maps through `menu-items`.
  - Delete `ref-menu-items`, `send-value!` and `place-picker`'s fn arg.
- **Saves.** ~15 view lines; the handler adds about the same.
- **Risk.** `zone-patterns-test` (ids `zone-pattern-lane`, `zone-pattern-place-remove-<i>`, `zone-pattern-pair-<i>`, `zone-pattern-lane-add`, which all stay).

### P-7. Zone-pattern wording and place controls live in view namespaces. **Med** (structure) · 0 lines · S · low · *Read*/*Ran*

- `zone_pattern_editor.clj:24-211` (~188 lines) is pure text: `chip-text`, `chip-tooltip`, `cell-tooltip`, `reroute-cell-tooltip`, `rate-words`, `style-lanes`, `rows`, `lane-mode`, `now-text`. `grid_cell.clj` and `step_grid.clj` require this view component only to get those words (*Ran* grep of callers). Its test, `zone_pattern_editor_test.clj`, is already a pure-fn test.
- **Fix.** Move them to a pure `routing/zone_pattern_words.clj` (as `status/words.clj` holds the error words), or into `routing/zone_patterns.clj` (335 lines; that would take it past 500). The view ns drops from 493 to ~300 lines, and the two views require a pure ns instead of a sibling view.
- Also, `parameter_controls.clj:224-416` (~190 lines) is the zone-pattern-only controls: `:ref`, `:ref-list`, `:ref-table` and `:step-list`, with `place-text` and `place-rows`. Only zone pattern and Reroute params have these types. Moving them next to `moves-radios` in `zone_pattern_editor.clj`, or into a new `place_controls.clj`, leaves `parameter_controls` as the generic slider, choice, check, colour and text controls (~330 lines). `param-control`'s dispatch (P-1) then requires them. Do this after P-6.
- **Risk.** Ids are unchanged. Run `zone-pattern-editor-test` (renamed with its ns), `zone-patterns-test`, `step-grid-desc-test` and `grid-cell` tooltips.

### P-8. The keyframe panel: dead option labels and one-caller wrappers. **Low** · ~40 · S · low · *Read*/*Ran*

- `keyframe_modulator_panel.clj:18-24` `driver-options` and `:36-39` `edge-behavior-options` are public, but nothing outside reads them (*Ran* grep). Inside, only `(mapv :id …)` is read. Their `:label`s ("Clamp (stay at edges)") are dead, because `driver-display-name` (`:26-34`) and `edge-behavior-display-name` (`:41-46`) write the shown names out again in a `case`.
- **Fix.** One private map each (`{:time "Time" …}`), with the ids in a vector. Saves ~16.
- `driver-row` (`:163-172`) is an h-box around one child. `driver-dropdown`, `edge-behavior-dropdown` and `normalize-checkbox` (`:95-120`) are fn components with one caller each. Inline them (~15).
- The Period, Value and Interp rows (`:182-199`, `:266-281`, `:282-296`) hand-build the label + control h-box that `labelled-choice` builds. Generalise it to `(labelled label desc)` (~10).
- Both `numeric-value-factory`'s `(or (cue-timing/finite min) -9999.0)` (`:72-73`) and `modulator-params-editor`'s `(or (:min param-spec) -10.0)` (`modulator_param_control.clj:192-193`) are `or` defaults. Give them their default where the spec is made, or name them (deslop).
- **Risk.** `modulator-editor-test` (`keyframe-driver`, `keyframe-edge`, `keyframe-period`, `keyframe-value` and `keyframe-interp` ids stay) and `keyframe-modulator-panel` descs in `compact-editors-test`.

### P-9. `custom_param_renderers`: readouts and the two strip editors. **Low** · ~35 (~18 needs Q11) · S · low · *Read*

- The `ci/live-readout` map is written out at `:138-147` (translate ×2), `:203-207` (corner-pin's local `coord`), `:293-302` (scale ×2) and `:115-119` (`modulator-parts`). A private `(readout rk value text-fn class)` saves ~12. `(readout-key event-template fx-key)` is computed 2–4 times per editor; bind it once.
- `hue-visual-editor` (`:412-440`) and `hue-shift-strip-visual-editor` (`:442-473`) differ only in the canvas desc, the label and text-fn, and the params' place. One `strip-editor` with a `canvas` desc saves ~18, but only if Q11 moves hue-shift's params up.
- `corner-pin-visual-editor` binds eight `tl-x`…`br-y` locals (`:175-182`), each used once in `points`. Build the points from `[[:tl "#FF5722" "TL"] …]` and save ~8.
- **Risk.** `compact-editors-test`, `custom-param-renderers-test`, `keys-test` (canvas descs), `sizing-test`.

### P-10. Canvas helpers copied across the seven canvases. **Low** · ~45 · S · low · *Read*

The shared loop is already done (`ci/interactive-canvas`). These small pieces are copied around it:

- **Arrow nudge.** ±step on LEFT/RIGHT (and UP/DOWN), fine/coarse by Shift: `rotate_canvas.clj:190-201`, `hue_canvas.clj:108-117`, `hue_shift_canvas.clj:109-120`, `scale_canvas.clj:218-230`, `spatial_canvas.clj:273-278`. A `ci/arrow-step [key-code shift? fine coarse] → [dx dy] | nil` saves ~15.
- **One-value dispatch.** `(assoc on-change :param-key k :value v)` is written three times in each of rotate, hue and hue-shift (press, drag, key). A local `send` per ns saves ~10.
- **Distance.** `Math/sqrt (+ (Math/pow dx 2) …)` at `spatial_canvas.clj:90`, `scale_canvas.clj:118-120`, `curve_canvas.clj:122-123` and `rotate_canvas.clj:123-127`. `Math/hypot` in one `ci/distance` saves ~6.
- **Hover tooltip box.** `curve_canvas.clj:102-114` and `keyframe_timeline.clj:117-132` draw the same round-rect tooltip in Consolas 10. A `ci/draw-tooltip!` saves ~8.
- **Hue triangle.** `hue_canvas.clj:33-48` builds the same path twice, to fill and then stroke it (~6).
- **Worth exploring, not counted.** Curve-canvas and keyframe-timeline share one sorted-points gesture: right-click deletes unless it's an end, a hit drags with `:held`, a miss adds, and a drag re-sorts and re-finds `:drag-id` by `.indexOf` (`curve_canvas.clj:151-194` vs `keyframe_timeline.clj:166-211`). A shared hook-taking helper would need ~6 callbacks, so it's probably no simpler.
- **Deslop.** `interactive-canvas`'s `:or {cursor "crosshair" …}` (`canvas_interaction.clj:430-431`) is dead: every caller passes `:cursor`. Make it required. `spatial_canvas.clj:58` `(or line-width 2)` and `:57` `(if color …)` serve one caller that always passes both.
- **Keep.** The drag-and-drop, context-menu and `history-transaction?` branches of `interactive-canvas` (~70 lines) serve only `timeline_editor.clj` (04's), and are still needed there.
- **Risk.** `canvas-input-test` and `gesture-test` (the tables of pure fns), `keys-test`, `compact-editors-test`.

### P-11. Pattern and step-grid dialogs rebuild the common chrome. **Low** · ~12 · S · low · *Read* (05 owns `dialogs/common`)

- `zone_pattern_editor.clj` (dialog) `:85-90`'s Close button is `(assoc (common/close-button :zone-pattern-editor) :id "zone-pattern-close")`. `step_grid_editor.clj:96-101` is the same, plus `:editor-id` on its event.
- Both dialogs' `window-title` (`zone_pattern_editor.clj:15-23`, `step_grid_editor.clj:19-28`) handle a show key vs a cell the same way, in a third title style beside `common/window-title` ("Cue Chain Editor - X (Cell A1)" vs "Zone Pattern — Cue A1 \"X\""). 05/07 should pick one format; that's a UX choice.
- The centred `dialog-placeholder` v-box is written three times: `zone_pattern_editor.clj:63-69`, `step_grid_editor.clj:81-88`, `cue_chain_editor.clj:264-270`. A `common/placeholder [id text]` saves ~10.

### P-12. Small notes (no line count)

- **Hex literals.** `colour-literal-baseline.edn` lists `modulator_param_control.clj` 11, `custom_param_renderers.clj` 8 and `safety_editor.clj` 2. P-2 and P-3 remove about 5 of them. The rest (retrigger button `:205-210`, `"SAFETY ZONE"`'s inline header style `safety_editor.clj:259` instead of `header-section`, the point colours) are 06's.
- **`sizing/dims`.** Its eight boolean flags (`sizing.clj:32-39`, `:56-63`) are one bit (`full` = not `compact`) under eight names. Collapsing them saves no caller lines and loses the intent at each call site. **Rejected.**
- **No change:** `safety_editor.clj` (one canvas through `ci`, the rest is its own form; its guard reads are safety-adjacent), `slider_meters.clj`, `measured.clj`, `applied_value.clj`, `gesture.clj`, `transform_advanced.clj`, `preset_param_editor.clj` and `cell_trigger_editor.clj` (`mode-title` computed twice, `:28` and `:70`, 1 line). Each is single-purpose, with no copy here.

## 3. Proposed work

**Quick wins (S, low risk, no visible change)**
1. **P-1** dispatchers as `assoc` (~62). Files: `parameter_controls.clj` and `modulator_param_control.clj`. Tests: `parameter-controls-test`, `modulator-param-control-test`, `modulator-editor-test`, `preset-param-editor-test`, `zone-patterns-test`.
2. **P-8** keyframe panel (~40). Tests: `modulator-editor-test`, `compact-editors-test`.
3. **P-4** event templates (~15), then fold `effect_param_ui` into `effect_parameter_editor` (~15). Tests: `child-context-retention-test` (rename the var it names), `item-effects-test`, `compact-editors-test`, `transform-clamp-test`.
4. **P-10** canvas helpers in `canvas_interaction.clj` (~45). Tests: `canvas-input-test`, `keys-test`, `compact-editors-test`, `calibration-editor-test`.

**Medium refactors**
5. **P-2 + P-3** one `slider-and-field` and one `modulated-row` (~55; then +~20 with halve F5's handler change, which goes in the same lane as the events change). Tests as for 1, plus `timeline-automation-test` (the readout in the row) and `applied-controls-test`. M.
6. **P-6** the ref-list as ops, plus `target-control/menu-items` for both menus. It adds a `:chain/edit-ref-list` handler and its unit test in `events/handlers/chain`. Tests: `zone-patterns-test`, the chain handler tests. M.
7. **P-7** the wording to `routing/zone_pattern_words.clj`, and the place controls out of `parameter_controls`. Move-only commits, done after P-6. Tests: the moved `zone-pattern-editor-test`, `zone-patterns-test`, `step-grid-desc-test`. S–M.

**Needs an owner answer first**
8. **P-5** (O-3), **P-9**'s strip merge (Q11), and all of P-9/P-10 only if halve Q02-2 keeps the drawn editors.

None of these touches `animation/`, `routing/` render paths or `services/`, so no contact sheet is needed. P-7 adds a pure `routing/` ns, but it only holds text.

## 4. Order and dependencies on other perspectives

- **01 settings & forms.** P-3 makes `param-controls/param-row` public. If 01 proposes one shared "label + control" row for the settings forms, use that instead and make `param-row`, `field-row` and P-8's `labelled` callers of it. Agree on one before either lands.
- **02 lists/banks/grids.** `components/step_grid.clj` (02's) requires `zone-pattern-editor/control`, `moves-radios` and `rate-words`. P-7 changes the last one's ns, so 02 must not move those at the same time.
- **04 timeline & shows.** `timeline_editor.clj` is the only user of `interactive-canvas`'s drag-and-drop and context-menu branches, and `timeline/param_readout.clj` is used by `modulator-param-control`. Neither changes here. P-10's `ci/` helpers are free for 04 to use.
- **05 tabs/dialogs/chrome.** Owns P-11 (`common/close-button` with ids, `placeholder`, one title format) and the chain editors' `dialog-header` + `inline-edit-text` shell, which is the same in `effect_chain_editor.clj:66-77` and `cue_chain_editor.clj:212-224`.
- **06 CSS & subs.** The hex literals in P-12. Lower `colour-literal-baseline.edn` in the P-2/P-3 commit. Dead `.visual-editor-*` CSS (12-07 tech-debt/01 P2) stays 06's.
- **07 UX: what to remove.** Halve Q02-2 (cut the rotate, hue, hue-shift and scale editors) and Q02-3 (keyframes) would delete most of `visual_editors/` and make P-8/P-9/P-10 moot. Answer those first. 07 may also want to remove the Visual/Numeric toggle (`effect_param_ui.clj:65-99`).

## 5. Owner questions

- **O-1 (halve Q02-2, still open).** Keep the drawn editors (dial, hue strips, scale box) next to their sliders? (a) cut the single-value ones (~−1,070 src); (b) keep them all, and do P-9/P-10 (~−80). This decides whether P-9 and P-10 are worth doing.
- **O-2 (12-07 Q11, still open).** On the hue-shift editor the modulator settings sit below the strip; on rotate and hue they sit above. (a) ★ put them above everywhere and share one strip editor (P-9, −18); (b) keep it as it is.
- **O-3 (12-07 F13).** In the effect and cue chain editors, with no effect selected, the right side says "PARAMETERS / Select an effect from the chain", but once an effect is selected there's no PARAMETERS title. (a) ★ drop the title from the empty state too (P-5, −16); (b) keep it.
