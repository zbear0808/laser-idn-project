# Lens A (cljfx idioms), half 2: visual editors, preview, subs, css, renderer, ui handlers

**Status:** Review (2026-12-14)   **Base:** 4e9fd7bd (worktree HEAD 12ac8e91 changes no src)   **Reviewer:** A2

## 1. Summary

Half 2 mostly does what cljfx expects. The renderer is wired correctly. `ext-state` is used well in the timeline editor. Clock painters are vars that read `:user-data`. Native listeners are installed once and read their targets at event time, and dynamic lists carry `:fx/key`. The real costs are elsewhere:
- **A2-1 (*Ran*):** every combo built with `text/cells` gets a new button `ListCell` on every app-state change, whether or not it changed.
- **A2-2:** the timeline editor hands fresh closures and the whole viewport map to its toolbar and header column. This defeats their memoisation, so every wheel tick or resize pixel rebuilds every header row's context menu.
- **A2-4:** the preview zone selector is a hand-made in-layout popup whose open state lives in app state, where a `:menu-button` would do.
- **A2-5:** a few toggles send the value computed at render time.

The rest is Low: a fragile `:draw-key` contract, imperative mutation of props that cljfx owns, dead props, and doc drift.

## 2. Findings

### A2-1 `text/cells` makes a new button cell on every render (Med, *Ran*)
- **Where.** `views/components/text.clj:30-36` (the helper is in half 1's file; the cause is shared). Half 2's callers:
  - `visual_editors/keyframe_modulator_panel.clj:91-92` and `:290-294`;
  - `visual_editors/timeline/inspector.clj:140-147` and `:379-384`.
  - There are 22 `text/cells` sites in views.
- **What.** `:button-cell` is given a fn. In cljfx 1.10.6 that prop is `[:setter (lifecycle/detached-prop-map …) :coerce list-cell]` (`cljfx/fx/combo_box.clj:47`). `detached-prop-map` re-creates its component unless `(= opts (:opts component))` (`cljfx/lifecycle.clj:277-281`). But `opts` carries `:fx/context` (`lifecycle.clj:509-521`), which is new on every state change, and cljfx advances the whole tree on every render with no identity short-cut (`lifecycle.clj:41-55`). So each mounted combo gets `setButtonCell(new TextFieldListCell)` on every event that writes state, including each drag step of a visual editor.
- **The probe** (scratch, outside the repo; `clj -M:mac-arm -i /tmp/a2probe/probe.clj`). A combo with a stable `describe` var was advanced with a context where only an unrelated key changed. It printed `same button cell? false` for both an unrelated change and a subscribed one.
- **Second cost.** Separately, a fresh `(fn [item] …)` describe makes `ext.cell-factory/advance-state` re-describe every list cell (`cljfx/ext/cell_factory.clj:30-35`). The four half-2 sites above pass fresh lambdas.
- **Why it matters.** Node churn, a CSS pass and a layout pass for every visible combo on every state write.
- **Fix.** `text/cells` can give a `StringConverter` (`:converter`, a scalar setter, as `timeline/toolbar.clj` `snap-item-name` does) for describes that only return `:text`. Memoise one converter per describe var, and keep the map-form `:cell-factory` only where a graphic is needed. Make the describes top-level fns (`(defn- interp-cell [m] {:text (interpolation-display-name m)})`).

### A2-2 Timeline toolbar and header re-render on every editor render (Med, *Read*)
- **Where.** `visual_editors/timeline_editor.clj`:
  - `:442-450` builds fresh `zoom-view!`, `scroll-view!`, `fit!` and `wheel`;
  - `:463-470` passes `:zoom-view! :fit!` and the whole `:view` to `toolbar/toolbar`;
  - `:477-483` passes `:view` and `:on-scroll wheel` to `header/header-column`.
- **What.** A context fn component is memoised on its whole desc (`cljfx/lifecycle.clj:525-530`: `sub-ctx context call-context-fn desc`). A fresh fn in the props never compares equal, so both components re-run on every `editor-body` render, and each run leaves a cache entry that is never hit again. `editor-body` renders on:
  - every local `swap-state`: each wheel tick, each pixel of a resize (the width and height listeners at `:486-492`), follow-page flips;
  - every app change it reads.
- **Why it matters.**
  - `toolbar-units` builds about 70 descs, including the overflow menu's copies.
  - `header-column` rebuilds every row, and each row carries a full `:context-menu` desc (`header.clj:118-140`, `:322`) with the Target submenu from `target-control/menu-model`. All of that is diffed on each scroll tick.
  - Even with stable fns, passing the whole `view` (`:scroll-beat :zoom :width :height :scroll-y`) re-renders the header on a horizontal scroll and the toolbar on a vertical one.
- **Fix.**
  - Make `zoom-view!`, `fit!` and `on-wheel` top-level fns of `(swap-state bounds …)`. `swap-state` is stable per instance (`lifecycle.clj:809-840`).
  - Pass `swap-state` and `[content-beats content-height]` as data, and build the handler inside the child.
  - Give `header-column` `:scroll-y`, not `:view`, and give `toolbar` `:zoom :width`.
  - Fresh fns on *native* props are cheap (an event handler only `vreset!`s its volatile, `lifecycle.clj:178-200`), so only component props matter.

### A2-3 One live context menu per header row (Low, *Read*; measure after A2-2)
- **Where.** `timeline/header.clj:322` (`header-row`) and `:451` (take rows).
- **What.** N rows means N `ContextMenu` instances, each advanced on every header render, with about 15–25 items and a Target submenu each. JavaFX shows one at a time.
- **Fix.** After A2-2, measure. If the cost is still real, build one `:context-menu` per header column, or hold the menu's row in `ext-state` from `:on-context-menu-requested`. *Unverified* that it costs enough to matter once A2-2 lands.

### A2-4 The preview zone selector is a hand-made popup with its state in app state (Med, *Read*)
- **Where.**
  - `views/components/preview.clj:291-318` (`zone-selector-popup`, `-fx-translate-y: 22`, `:on-mouse-exited` closes it) and `:385-388` (inserted into the cell's `stack-pane`);
  - `subs.clj:470-473`;
  - `events/handlers/ui.clj:131-147` (open, close, and clear-on-pick of `[:ui :preview-zone-selector-open]`).
- **What.** It's a v-box placed in the cell's layout, which a stack-pane sizes to its largest child, and translated down. It closes only when the mouse leaves or a pick is made: no Esc, no click outside, no keyboard navigation. Opening and closing it are two app events and a `[:ui]` key.
- **What cljfx/JavaFX expect.** A `:menu-button` or `:context-menu` with `:items`. `target-control/menu-items` already turns this exact `menu-model` into menu items (`timeline/header.clj:33-40`).
- **Fix.** Make the zone label a `:menu-button` (its graphic the circle and name) with `:items (target-control/menu-items model {:event/type :preview/set-cell-zone :cell-index i})`. Then delete `zone-selector-popup*`, the two open/close events, the sub and the `[:ui]` key. The state half belongs to lens C.

### A2-5 Toggles send the value computed at render time (Med, *Read*)
- **Where.**
  - `visual_editors/custom_param_renderers.clj:291`, `:302-307`: Scale's Uniform `:check-box` `:on-selected-changed (assoc ev :value (not uniform?))`. It ignores `:fx/event`, and it isn't in `applied-control`.
  - Same class in `timeline/header.clj`:
    - the chevron `:353-355` and Mute `:383-385` (`(fn [_] (apply-op! … (not …)))`);
    - `mute-item` `:80-84`;
    - the takes `≡` toggle `:373`;
    - `take-menu-items` `:69`.
- **What.** `docs/STALE_CLOSURES.md` (Overview: "a queued event can outlive the data used to build it") and `CLJFX_STATE_MANAGEMENT.md` § Events ("send … what the user changed") both cover this. Two presses before a re-render, such as key repeat on the focused checkbox, send the same value twice.
- **Fix.**
  - **Uniform:** `applied-control` with `:property :selected` and `:on-change (fn [on?] (assoc ev :value on?))`, as `keyframe_modulator_panel.clj:109-120` already does.
  - **Header toggles:** a `:toggle? true` op, resolved against the current `:state` the way `:timeline/set-snap` and `:recording/set-option` are.

### A2-6 Native controls outside `applied-control` (Low, *Read*)
- **Where.**
  - `timeline/inspector.clj`: Muted check-box `:216-219`, Loop check-box `:391-394`, Track combo `:140-147`, fps combo `:379-384`;
  - `timeline/toolbar.clj`: snap combo;
  - the header and toolbar toggle-buttons.
- **What.** They send `:fx/event`, which is good. But if the edit is refused or comes to nothing (a gone track, say), JavaFX's flipped state stays on screen: cljfx only re-sets a prop whose desc value changed (`cljfx/composite.clj` advance → setter `replace!` on `not=`). See `CLJFX_STATE_MANAGEMENT.md` § Refused native edits.
- **Fix.** Wrap the check-boxes and combos in `applied-control`. Turn the inspector's `(fn [m] (apply-op! …))` listeners into event maps where the handler can take `:fx/event`.

### A2-7 Every canvas lists its draw dependencies by hand (Low, *Read*)
- **Where.** `visual_editors/canvas_interaction.clj:168-177` (`paint!` skips a draw when `[value drag-state draw-key]` is unchanged). The seven callers each give a closure `render!` and a hand-written `:draw-key`, e.g. `spatial_canvas.clj:148`, `hue_canvas.clj:86`, `keyframe_timeline.clj:154`.
- **What.** The key must name every closed-over prop that changes the drawing. All seven are right today. One missed prop would leave a stale drawing with no error.
- **Fix (larger).** `render!` becomes a top-level var of `(canvas value drag-info draw-props)` and the caller passes `:draw-props` as data, which is the key. This is the same shape as `ext-clock-redraw`'s var painters with `:user-data`.

### A2-8 Imperative writes to nodes that cljfx describes (Low, *Read*)
- **Hover cursor.** `canvas_interaction.clj:499` `.setStyle canvas` overwrites the `:style` string that cljfx owns (`:426`). A later `:cursor` prop change and the hover cursor fight. Use `.setCursor`, which touches the Node cursor property, not the style.
- **Thumbnail painter.** `preview.clj:203-207` finds its canvas, label and meter slot by child index, and `:222-225` calls `.setVisible`/`.setManaged` on a node in the desc. Any layout edit to `output-thumbnail` (`:227-257`) breaks it silently. Look the nodes up by their ids, or give each node its own `ext-clock-redraw`.
- **Fine as it is.** `timeline/device_chain.clj:140-167`'s `.lookup` and pseudo-class drop feedback are acceptable view-local drag feedback.

### A2-9 Dead props (Low, *Read*)
- **`:current-phase`.** No caller ever supplies it. It passes through `effect_parameter_editor.clj:25,85` (half 1) and `keyframe_modulator_panel.clj:239,371` to `keyframe_timeline.clj:146-167`, so the keyframe timeline's playhead (`draw-playhead`) never draws.
- **`:color-fn`.** `effect_param_ui.clj:134,141` passes it through `custom_param_renderers.clj:445,466`, and `hue_shift_canvas.clj` never reads it.

### A2-10 The docs name a different renderer API (Low, *Read*)
- **Where.** `docs/CLJFX_STATE_MANAGEMENT.md` § Reactive state ("`fx/create-app` in `app.clj` mounts it"; "`app/create-app` passes `:renderer-error-handler` … `:renderer-middleware`"), and the docstring of `dev/laser_show/dev_renderer.clj` `middleware`.
- **What.** `app.clj:93-115` uses `fx/create-renderer` and `fx/mount-renderer` with `:error-handler` and `:middleware`, and wraps the event handler itself. The behaviour is right: `create-renderer` does honour `:error-handler`. Only the names are wrong.
- **Fix.** Correct the doc and the docstring.

### Other lenses (one line each)
- **C:**
  - `timeline_editor.clj:374` `detail-drag` is a global `defonce` atom for one resize drag; `ext-state` or node properties would hold it.
  - `:107` `comp-regions-cache` is a global single-slot memo.
  - `canvas_interaction.clj:135` `!previews` is global, keyed by `readout-key`.
  - `gradient_cache.clj:39-53` caches the first caller's width forever.
  - `[:ui :preview-zone-selector-open]` (A2-4).
- **B:**
  - `canvas_interaction.clj:327` `gesture-open?` reads `state/get-raw-state` from a view's pump.
  - `timeline/recording.clj:299-321` makes raw `sub-val get-in` reads and computes `row-targets` in the view.
  - `preview.clj:362-363` seeks the target group in the view.
  - `timeline_editor.clj:511,515` derive `track-colors` and `muted-track-ids` per render.

## 3. Checked and fine
- **The renderer** (`app.clj:93-115`):
  - `wrap-context-desc`, then `wrap-map-desc`, then the dev middleware, with `fn->lifecycle-with-context`;
  - the `:fx/context` co-effect is nil, so handlers read `:state`;
  - `stop!` unmounts, so the `on-deleted` timers and pumps stop;
  - the root desc fn derefs `root/root-view` at call time, so a reload reaches it.
- **`ext-state`** (`timeline_editor.clj:588-596`):
  - `:initial-state` is keyed by `show-id`, and `:reset` keeps width and height;
  - `swap-state` is stable;
  - the body gets its own context, and the parent's isn't forwarded (`dissoc :fx/context`).
- **Scroll bar and zoom slider listeners:** no feedback loop from a closure over the old `view`, because cljfx drops handler calls during an advance (`*in-progress?*`, `lifecycle.clj:57`, `:160-170`).
- **`interactive-canvas` `:draw`:** it runs only when its component re-renders (an identical cached desc means the setter's `not=` skips it). `on-created` draws after `userData` is set; `on-deleted` ends the press.
- **Clock widgets:** `ext-clock-redraw` painters are vars, their data is `:user-data`, and their timers stop in `on-deleted` and are restarted in `on-advanced`.
- **Native listeners installed once:**
  - the header's drag source, drag target and bank drop (`header.clj:206-230`, `:306-312`), and the container drop (`:536-543`), all read `:user-data` when the input comes;
  - the lanes pane's size listeners use the stable `swap-state`.
- **`:fx/key`:** present on the header, take and envelope rows, the preview cells and the device cards. The other lists are static.
- **`ext-let-refs` / `ext-get-ref`:** the toolbar's toggle groups are scoped correctly (`toolbar.clj:158`, `:181-201`, `:240`).
- **Banned calls:** no `fx/create-component`, `fx/instance`, `Platform/runLater` or `fx/on-fx-thread` in half 2. `app.clj`'s `Platform` calls are startup and exit only.
- **Pure code:** `timeline/canvas_input.clj` and `timeline/gesture.clj` are pure.
- **Stylesheets:** one sub keyed on the reload trigger, used by both scene sites (`root.clj:196`, `dialogs/common.clj:151`), with `cljfx.css/register` per module.
- **`events/handlers/ui.clj`:** pure, and returns `:state` only.

## 4. Proposed work
- **Quick wins (S):**
  - A2-1: `text/cells` gives a converter; top-level describes in `keyframe_modulator_panel.clj` and `inspector.clj`.
  - A2-5: Uniform through `applied-control`; `:toggle?` ops for the header toggles.
  - A2-9: delete the dead props, or see Q-A2-1.
  - A2-10: fix the doc and the docstring.
- **Medium (M):**
  - A2-2: narrow the toolbar and header props; top-level zoom, fit and wheel.
  - A2-4: the preview zone selector becomes a `:menu-button`; delete 2 events, 1 sub and the `[:ui]` key.
  - A2-6: `applied-control` on the inspector's checks and combos.
  - A2-8: the thumbnail painter finds its nodes by id; `.setCursor`.
- **Larger (L):**
  - A2-7: `interactive-canvas` takes `:draw-props` and var painters (7 canvases).
  - A2-3: one header context menu, only if A2-2 leaves a measurable cost.

## 5. Owner questions
- **Q-A2-1.** The keyframe timeline has a playhead that never draws (A2-9). Should it show the live phase, with a clock painter fed from the show clock, or should the prop and `draw-playhead` be deleted?
- **Q-A2-2.** A2-4 turns the preview's zone popup into a standard drop-down menu, which closes on Esc and on a click outside. Its look changes slightly. OK?
