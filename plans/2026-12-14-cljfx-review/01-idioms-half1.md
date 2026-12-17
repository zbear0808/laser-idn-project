# Lens A (cljfx idioms), half 1

**Reviewer:** A1 · **Base:** 4e9fd7bd · **Branch:** cljfx-review/review · **Scope:** `views/root.clj`, `toolbar.clj`, `status_bar.clj`, `keys.clj`, `key_triggers.clj`, `views/tabs/**`, `views/dialogs/**`, `views/components/*.clj` (not `visual_editors/**`, not `preview.clj`). Paths are under `src/laser_show/`.

Authority: cljfx 1.10.6 source from the jar (`cljfx/lifecycle.clj`, `cljfx/ext/cell_factory.clj`, `cljfx/fx/combo_box.clj`, `cljfx/mutator.clj`, `cljfx/composite.clj`), `docs/CLJFX_STATE_MANAGEMENT.md` § Reactive state in this app, `docs/STALE_CLOSURES.md`.

## 1. Summary

Half 1 mostly follows cljfx well. The hard native cases are handled with the right tools: `make-ext-with-props` for the slider gesture, applied values, show-table sort, rows, selection and draft text; `ext-state` for measured sizes; lifecycle-managed timers for the clock widgets; and an install-once scene filter that reads its targets when the input comes. No `fx/create-component`, `fx/instance` or `fx/on-fx-thread` appears, and `Platform/runLater` is only used in views, where AGENTS.md allows it.

The real problems are narrower:
- Every combo built with `text/cells` gets a **new button-cell `ListCell` on every committed state change**. Its fn-valued `:button-cell` is a detached prop, and it is rebuilt whenever the context in `opts` changes. I checked this with a probe.
- The list's drag code edits `getStyleClass` by hand while cljfx also derives the same classes from `[:list-ui]`.
- About 50 fresh closures are passed as props to function components. Each one misses the memo and adds a dead entry to the context cache.

The rest are Low: a dead `ext-set-env`, painters and descs both writing one prop, listeners and layout code wired up by hand, and a few event payloads built from render-time values.

## 2. Findings

### A1-1 Combo `:button-cell` fns make a new ListCell on every state change, and fresh `describe` fns re-describe every list cell (Med, *Ran* + *Read*)
- **Where:**
  - `views/components/text.clj:30-36` (`cells` sets `:button-cell describe`). It has 18 callers in half 1: `toolbar.clj:146-155` (always mounted), `dialogs/common.clj:66-79`, `dialogs/confirm.clj:35`, `dialogs/quantize_settings.clj:69`, `dialogs/add_projector_manual.clj:30`, `dialogs/ilda_export.clj:57,64`, `dialogs/rekordbox_import.clj:232,240`, `components/driver_fields.clj:36`, `group_matrix.clj:43`, `midi_clock_settings.clj`, `modulator_param_control.clj:65,131,460`, `parameter_controls.clj:156`, `timecode_settings.clj`.
  - `dialogs/rekordbox_import.clj:126-128` sets `:button-cell (fn …)` directly.
  - Half 2 also uses it: `visual_editors/keyframe_modulator_panel.clj`, `visual_editors/timeline/inspector.clj`.
- **What's wrong:** In `cljfx/fx/combo_box.clj:47`, `:button-cell` is `[:setter (lifecycle/detached-prop-map …) :coerce list-cell]`. In `cljfx/lifecycle.clj:277-281`, `detached-prop-map`'s `advance` keeps the component only when `(= desc (:desc component))` **and** `(= opts (:opts component))`. Otherwise it creates a new value fn. The app's renderer passes the context in `opts` (`wrap-context-desc`, `lifecycle.clj:509-520`), and cljfx advances the whole mounted tree on every render (`dynamic` and the composite advance, with no short-circuit). So on every committed state change:
  - The setter sees a new fn (`mutator/setter` `replace!` compares with `=`).
  - `list-cell` coerce builds a new `TextFieldListCell`.
  - `setButtonCell` swaps it into the skin.
  - This happens even when the describe fn is a stable var.

  Also, every call site passes a fresh `(fn [x] {:text …})`. `ext/cell_factory.clj:30-35` (`advance-state`) re-runs `describe-slot` on every list cell whenever `describe` isn't `=`.
- **Probe (Ran):** I ran `(l/advance (l/detached-prop-map c/props) c f {:fx/context 2})` after creating with `{:fx/context 1}`. The `:value` is not identical (`:new-ctx-same-value false`). With the same opts it is identical.
- **Why it matters:**
  - The toolbar's Trigger combo is always on screen. Any event that commits state (status, selection, every edit) builds a new cell node, runs a CSS pass and re-lays out the combo.
  - Every open dialog and settings combo does the same.
  - It is invisible work on the FX thread, scaling with how many combos are mounted × how many events come.
- **Fix:**
  1. Drop `:button-cell` from `text/cells`. With no button cell set, JavaFX's `ComboBoxListViewSkin` builds the button cell from the combo's `cellFactory`, which cljfx's cell-factory ext then tracks like any other slot. Check that a nil value still shows the prompt text or the describe's nil text (`rekordbox_import`'s "Pick a show…").
  2. Make each `describe` a top-level `defn`, or a `[f & args]` call-spec as `list.clj` already does, so `advance-state` takes the cheap `advance-slot` path.
  3. Add a headless test that counts `getButtonCell` identity across two state changes.
- **Effort:** S (one fn, about 20 call sites to lift their lambdas).

### A1-2 The list's drag code edits style classes that cljfx also owns (Med, *Read*)
- **Where:**
  - `views/components/list_dnd.clj:76-97` (`clear-drop-indicator-classes!`, `set-drop-indicator-class!`), `:112,119` (`.add`/`.remove` `"chain-item-dragging"`), and `:154-170,177-181,196-199,219-221,226-229`.
  - Against `views/components/list.clj:86-117`, where `group-header-style-classes` and `list-item-style-classes` already derive `chain-item-dragging`, `*-drop-before/after/into` from `[:list-ui]` (`:dragging-ids`, `:drop-target-id`, `:drop-position`). Each drag handler dispatches those same changes (`:list/start-drag`, `:list/update-drop-target`, `:list/clear-drag`).
- **What's wrong:** Two writers share one `ObservableList`. cljfx's `:style-class` is a `:list` mutator (`mutator/observable-list`, `mutator.clj:61-72`): it calls `setAll` only when the desc value changes. So:
  - A class added by hand stays until that node's desc next changes.
  - A class removed by hand (drag-exited) comes back at the next `setAll` for an unrelated reason, for example a selection change on that row mid-drag, while `[:list-ui :drop]` still names it.
  - What is drawn then depends on which writer ran last.

  The hand edits are also why there is a process-global `(defonce current-drop-target-node (atom nil))` (`list_dnd.clj:72`) holding a `Node` across lists and windows (lens C).

  STALE_CLOSURES.md and the brief's lens A ask for a desc or prop wherever one will do. Here the desc already does the job.
- **Why it matters:** A drop indicator can stay on screen or go missing during a drag. The visible state has two sources of truth, and there is global mutable state in `views/`.
- **Fix:**
  - Delete the hand class edits and `current-drop-target-node`, and let `[:list-ui]` drive `:style-class`.
  - Better still, move the list to the declarative `:on-drag-detected/over/entered/dropped/done` props rebuilt each render, as `drag_drop_cell.clj` (`make-drag-*-handler`) and `grid_cell.clj:152-160` already do. That also removes the `on-created` setup on each row (`list.clj:283-288, 349-354`), the per-row `drop-position-atom`, and the `dragging-in` atom.
- **Tests:** The list's DnD TestFX namespace must stay green.
- **Effort:** M.

### A1-3 Fresh closures as props of function components miss the memo and fill the context cache (Low–Med, *Read*)
- **Where:** 50 sites in half 1 pass `:on-commit (fn …)` / `:on-change (fn …)` to `commit-field/commit-field` or `applied-value/applied-control`, which are both function components. For example:
  - `toolbar.clj:179`
  - `tabs/projectors.clj:59,73,180,211,244,287,304`
  - `tabs/vibes.clj:103,201,281`
  - `tabs/zones.clj:164,171,190`
  - `components/parameter_controls.clj:41,151,169,434`
  - `components/modulator_param_control.clj:60,126,149,169,180,254,455`
  - `components/driver_fields.clj:61` and its `with-value` closure at `:24`
  - `components/timecode_settings.clj:65,77,99,110,129`

  (Full list: `grep -n ':on-commit (fn\|:on-change (fn\|:on-change #(' views`.)
- **What's wrong:** `fn->lifecycle-with-context` runs a component through `context/sub-ctx … call-context-fn desc` (`lifecycle.clj:525-530`), so the props map is the cache key. A closure made in the parent's render is never `=` to the last one. The child's body re-runs on every parent render, and each run leaves a new, never-hit entry in the context cache. CLJFX_STATE_MANAGEMENT.md § Reactive state in this app, *Cache size*, says "a render's working set plus its new descriptions must stay within half a generation". `list-editor`'s docstring already applies this rule ("never a closure, so its rows don't re-render"), and these two leaf components don't.
- **Why it matters:**
  - The cost is bounded because these are leaves.
  - In per-row lists (projector settings, effect and modulator params, timecode device rows), it adds one dead entry per control per render and pushes the cache toward rotation.
- **Fix:** Let `applied-control` and `commit-field` take data:
  - an event template plus the key the value goes under (`{:event e :value-key :fx/event}`), or
  - `[f & args]` resolved with a `call-spec` like `list.clj:200-204`.

  Most sites are already `(assoc event k v)` in disguise. Lift validation like `parse-bpm` into the handler or into a named top-level fn referenced by var.
- **Effort:** M (two components and about 50 call sites; focused tests per tab).

### A1-4 `root.clj` sets an env nobody reads (Low, *Read*)
- **Where:** `views/root.clj:47-51` (`layout-config`), `:197-198` (`fx/ext-set-env :env {::layout-config layout-config}`), and the ns docstring ("the theme through fx/ext-set-env").
- **What's wrong:** There is no `fx/ext-get-env` anywhere in `src/`, and `layout-config` has no other reader. The extension is an extra lifecycle layer around the whole app for nothing, and the docstring describes a theming path that doesn't exist (colours come from `css/core` accessors).
- **Fix:** Delete `layout-config` and the `ext-set-env` wrapper, and fix the ns docstring.
- **Effort:** S.

### A1-5 Window and layout behaviour wired up by hand from a child node (Low, *Read*)
- **Where:**
  - `views/root.clj:116-150`: `main-layout`'s `:on-created` → `runLater` → `take-focus-from-removed-owners!` adds a listener on the scene's `focusOwnerProperty`, and `report-fullscreen-changes!` adds one on the stage's `fullScreenProperty`.
  - `tabs/projectors.clj:651-668,707-709`: `follow-default-divider!` listens to height, min and max height, and to the split's `getProperties` map, to notice its own `:user-data` change. `:on-created` captures `divider` at creation.
  - `components/rig_strip.clj:543-567`: `fit-to-cards!` sets min and max height by hand on layout-bounds changes.
- **What's wrong:**
  - A border-pane reaches up to its stage in a `runLater`. If the scene or window isn't there yet, the listeners are silently never installed, and nothing ever removes them.
  - cljfx has no `:on-full-screen-changed` on `:stage` (`fx/stage.clj`). The idiom is a custom prop on the stage desc, `fx/make-ext-with-props` with `mutator/property-change-listener` (as `gesture.clj`/`show_table.clj` do for setters). The stage also has a declarative `:full-screen` prop. The app instead drives fullscreen through the `:window/set-fullscreen` effect and listens back.
  - Listening to `getProperties` so a user-data change triggers layout is obscure. The desc could pass the selection as a custom prop, `make-ext-with-props` `:card-selected?`, whose setter runs `follow!`.
  - `projectors-tab`'s `(when-not divider …)` is read once. After New or Open resets `[:rig-ui :divider]` to nil, the split keeps `::moved` and never follows again.
- **Fix:**
  - Move the stage listener to the stage desc in `root-view`, as an ext-with-props prop, or as `:full-screen` plus a listener prop (see Q2).
  - Replace the properties-map listener with a custom prop.
  - Keep `take-focus-from-removed-owners!`: the scene's `:on-focus-owner-changed` gets only the new value, and this needs the old one.
- **Effort:** S–M.

### A1-6 A painter and the desc both write one property (Low, *Read*)
- **Where:**
  - `status_bar.clj:131-145,156-158`: the desc says `:visible false :managed false`, and `redraw-frame-stats!` sets both by hand.
  - `components/step_grid.clj:224-236`: `now-line` declares `:text (now-text nil length)`, and `redraw-now!` sets it each pulse.
  - `components/tuck_bar.clj:146-156`: `layout!` sets every child's `visible`.
- **What's wrong:** This is the same two-writer pattern as A1-2, but safe for now because the desc value is constant (cljfx re-sets only on change). When `length` changes, `now-line` flashes "Not playing" for one pulse. Any child of a tuck-bar that declares its own `:visible` (for example `text/optional-label`) has it overwritten, and the tuck-bar's docstring doesn't say so.
- **Fix:**
  - Leave props a painter owns out of the desc. Start them in the painter's first draw, or in `:on-created`.
  - Say in `tuck-bar`'s docstring that it owns its children's `visible`.
- **Effort:** S.

### A1-7 Click handlers send whole values computed at render time (Low, *Read*)
- **Where:**
  - `components/parameter_controls.clj:288` (`:on-action (fn [_] (send! (into (subvec refs 0 i) …)))`), `:274` and `:303` (`(send! (assoc refs i %))`, toggle via `(conj refs %)`).
  - The reroute rows at `:362-375` send `:from from`, which is fine.
  - `components/rig_strip.clj` `key-filter ids selected` (rebuilt each render, fine).
- **What's wrong:** CLJFX_STATE_MANAGEMENT.md § Reactive state in this app (Events) and STALE_CLOSURES.md say: send a stable id and what the user changed, and let the handler resolve it against `:state`. These handlers send the whole new list built from the `refs` of the render that made the button. Two quick × clicks, or a click on a × whose row has shifted before the re-render, send a list built on stale `refs`. The second click can bring back the item the first one took out.
- **Fix:** Send `{:op :remove :index i}`, `{:op :put :index i :ref r}` or `{:op :toggle :ref r}`, and apply it in the handler, as the reroute table already does (`edit-event` with `:op`).
- **Effort:** S.

### A1-8 `ext-on-instance-lifecycle` with `:on-created` and no `:on-advanced` where the child can be replaced (Low, latent, *Read*)
- **Where:**
  - `dialogs/common.clj:137-154`: `on-created` wraps a dialog's `content` for `fit-window-to-content!` and `focus-default-button-in-scene!`.
  - `components/measured.clj:20-24` (`sized`).
  - `views/root.clj:139-146`.
- **What's wrong:** `wrap-on-instance-lifecycle` (`lifecycle.clj:553-560`) calls `:on-advanced`, not `:on-created`, when the child instance is replaced. `rig_report.clj:247` passes `:content {:fx/type (if set-up? set-up-content report-content)}`. Today the mode only changes together with closing (`events/handlers/rig.clj:156-162`), so nothing breaks. If a dialog's root type ever changes while it is open, though, its default-button focus and size-to-scene silently stop.
- **Fix:** Give the shared helper an `:on-advanced` that runs `f` on the new node, as `gesture/wrap-owner` does. Or document that the root type of dialog content must be stable.
- **Effort:** S.

### A1-9 Copies of one "focus, select all, commit on blur" text-field lifecycle (Low, *Read*; quality lens)
`components/list.clj:183-206`, `components/inline_edit.clj:22-48` and `components/show_table.clj:155-231` each build an `:on-created` with `runLater requestFocus` → `runLater selectAll`, a focus listener, and a `::done` flag in node properties. This is for the quality or consolidation lens; noted only.

### Notes for other lenses (one line each)
- **B:** `components/list_dnd.clj:42` reads `state/get-raw-state` in a view, on drag events. `key_triggers.clj:36` reads it in the scene filter (it needs the state at input time, so that's acceptable). `modulator_param_control.clj:51-52` derives `modulator-choices` in the view. `tabs/projectors.clj:440` builds a `map-into` in render.
- **C:** the `list_dnd.clj:72` global `current-drop-target-node` (see A1-2). The `drag_drop_cell.clj:48` `!formats` cache is fine (DataFormats are process-global by JavaFX's rule).
- **Docs § Refused native edits:** `toolbar.clj:146` (Trigger combo) and `dialogs/common.clj:66` (trigger mode) are plain `:combo-box` with `:value`, not wrapped in `applied-control`. If the Show Lock can refuse these events, the combo shows a value that doesn't apply (Q1).
- **Colour rule (AGENTS.md):** hex literals in `:style` in `tabs/projectors.clj:327,430,463,495,523,536,577,597,633,699,703`, `components/rig_strip.clj:246`, `components/modulator_param_control.clj:80,162,168,212,217,341,379,435`, `components/step_grid.clj:190-191`.

## 3. Checked and fine

- **`gesture.clj`:** `slider` = `make-ext-with-props` (`:gesture`, `:model-value`) + install-once filters reading `::gesture` from node properties. `wrap-owner` finishes on advance and delete.
- **`applied_value.clj`:** the listener reads `:user-data`. Attach, detach and re-attach follow `:on-created/:on-advanced/:on-deleted`, a timer is stopped on detach, and `:address` is a custom prop. This is cljfx-correct.
- **`commit_field.clj`:** the focus listener is installed once and reads `:commit!` from `:user-data` (the pattern STALE_CLOSURES.md recommends).
- **`show_table.clj`:** sort, rows, selection, draft text and refusals are `make-ext-with-props` props. `ext-let-refs` keeps column identity. Cell `describe` fns are top-level or `partial` in a `def`, so they are stable. Cells get a fresh context because `cell_factory` `advance-state` updates `:opts`. I checked whether a `:fx/type` fn component inside a cell gets a stale context: it doesn't.
- **`measured.clj`:** `ext-state` for view-local size, with a stable `swap-state` (`lifecycle.clj:809-830`).
- **`clock_view.clj`:** timers start and stop with the instance (`:on-advanced`/`:on-deleted`), painters read `:user-data`, and `redraw!` is passed as a var.
- **`key_triggers.clj`:** `wrap-scene` installs once and moves on `:on-advanced`; window and focus listeners are detached in its cleanup. `claimed-keys` callers pass constant sets.
- **Keys and descs:**
  - `root.clj`'s dialogs come from a var registry, each with `:fx/key`, and are mounted only while open.
  - `list.clj` rows are keyed by id (`:fx/key (:id item)`, header `[id :header]`). Labels and menus are data (`[f & args]`), and every caller passes data (`cue_chain_editor.clj:236-256`, `effect_chain_editor.clj:87`, `projectors.clj:440`).
  - Grid cells are keyed `[col row]`, and `generic-grid-cell`'s `:label-fn`/`:tooltip-fn` are top-level vars.
  - `rig_strip` cards and `zones.clj:220` lasers are keyed by id.
- **`tuck_bar.clj`:** a `composite/lifecycle` with a proxy `HBox` is a legitimate custom type. The layout plan (`row-plan`) is a pure fn.
- **No fx API misuse:** no `fx/create-component`, `fx/instance`, `fx/on-fx-thread` or `fx/sub-*` inside lazy seqs. `Platform/runLater` appears only in views.
- **`:style` strings:** strings built from `css/` accessors compare by value, so they cause no re-mount (only a setter when the text changes).

## 4. Proposed work

**Quick wins (S)**
- A1-1: drop `:button-cell` from `text/cells` and `rekordbox_import`, and lift the `describe` lambdas to top-level fns. Add a headless test that the toolbar combo's button cell survives a state change.
- A1-4: delete `layout-config` and `ext-set-env` in `root.clj`.
- A1-6: take painter-owned props out of the descs (`status_bar.clj`, `step_grid.clj`), and add a sentence to `tuck-bar`'s docstring.
- A1-7: `:op` events for the place-list ×, + and pair pickers in `parameter_controls.clj`, with a handler change.
- A1-8: `:on-advanced` in `dialogs/common.clj`'s `on-created` helper and in `measured.clj`'s `sized`.

**Medium (M)**
- A1-2: the list's drag and drop on declarative `:on-drag-*` props, with no hand style-class edits and no global node atom (`list.clj`, `list_dnd.clj`; list DnD UI tests).
- A1-3: data-valued `:on-change`/`:on-commit` for `applied-control` and `commit-field`, and migrate about 50 call sites tab by tab.
- A1-5: the fullscreen listener as a stage prop, and the projector split's `:card-selected?` as a custom prop in place of the properties-map listener (`root.clj`, `tabs/projectors.clj`).

**Larger (L)**
- None in half 1.

## 5. Owner questions

- **Q1:** Can the Show Lock refuse `:timing/set-global-trigger-mode` or `:cue-chain/set-trigger-mode`? If yes, both combos should go through `applied-control` (docs § Refused native edits). If no, leave them.
- **Q2:** Fullscreen today is an effect (`:window/set-fullscreen`) plus a listener that reports back. Would you take the declarative `:full-screen (sub [:ui :fullscreen?])` on the stage with a change-listener prop instead? It removes an effect and the hand-wired listener, but F11 and Esc leaving fullscreen then have to be written back by that listener as they are now.
