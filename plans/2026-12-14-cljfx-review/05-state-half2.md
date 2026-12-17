# Lens C (state in the UI), half 2

**Reviewer:** C2 · **Base:** 4e9fd7bd (worktree `cljfx-review`, branch `cljfx-review/review`) · **Scope:** `views/components/visual_editors/**`, `views/components/preview.clj`, `subs.clj`, `subs/**`, `css/**`, `app.clj` renderer setup, `events/handlers/ui.clj`, plus the `[:ui …]` entries of `state/domains.clj` those read. Read only; nothing run except greps, and reading cljfx 1.10.6's source from its jar.

## 1. Summary

Half 2 mostly keeps state where the docs want it. Gesture state lives on the canvas node (`:user-data` atom, `getProperties`). The timeline viewport, follow and rename state live in one `fx/ext-state` with a stable `swap-state`; cljfx's `ext-state` keeps one atom for its lifetime (`cljfx/lifecycle.clj:809-843`). Painters read their targets from `:user-data`. Subs are pure. There are no atoms or time reads in `subs/`, and `css/` holds only a bounded `Color` cache.

The real problems are smaller and structural:
- View-only selection (`:selected-keyframe`) is stored inside saved show content, and `state/history.clj` needs special code to hide it.
- Three `[:ui]` domains are declared but never read.
- Three module-level `defonce` atoms in visual editors hold per-instance or per-gesture state that belongs on the instance.
- The timeline's detail-panel height has two sources of truth.
- The preview's zone popup puts view-only open/closed state in the app DB, and New/Open don't clear it.

## 2. Findings

### C2-1 Keyframe selection is stored in show content and saved to the file (Med, *Read*)
- **Where:**
  - `views/components/visual_editors/keyframe_modulator_panel.clj:306` reads `(:selected-keyframe keyframe-modulator 0)`.
  - `events/handlers/keyframe.clj:93,123,144,162,180-189` write it into the effect's `:keyframe-modulator` map, which lives in `[:chains …]`, a `:document :whole` root (`state/domains.clj:506`). `persistent/project-files` saves it.
  - `state/history.clj:39,73,195-216` keep `live-item-paths`, `live-keyframe-keys`, `clamp-selected-keyframe` and `graft-live-item` only so this selection (and `:collapsed?`/`:takes-shown?`) doesn't count as an undo step or an unsaved change. `effect_parameter_editor.clj:31` (half 1) reads it too.
- **What's wrong:** a UI cursor ends up in the document. The doc's Lifetimes rule (`docs/CLJFX_STATE_MANAGEMENT.md` §Reactive state, "Lifetimes") says shared UI state goes in the DB and gesture state stays local. A selection is neither document nor history.
- **Why it matters:** the show file carries a selection, and Undo has to graft it back and clamp it, which is code that exists only to work around where it is stored. With two editors open on one effect (a dialog plus the inline panel), both share one selection through the document.
- **Fix:** move the selection to `[:ui :keyframe-selection {effect-instance-id idx}]`, reset in `reset-session`, or to an `ext-state` around the panel if the handlers don't need it. Then delete the keyframe half of `live-item-paths`, `live-keyframe-keys` and `clamp-selected-keyframe`. The add/delete handlers that pick the next selection return the `[:ui]` path instead.
- **Effort:** M, touching `keyframe.clj`, `history.clj`, both panels and their tests. `:collapsed?`/`:takes-shown?` are the same pattern for lists and timeline takes; they belong to half 1/list-ui and are noted here only.

### C2-2 Three dead `[:ui]` domains (Low, *Read*)
- **Where:** `state/domains.clj:134` `[:ui :drag]` (`{:active? :source-type …}`), `:186` `[:ui :preview] {:frame nil :last-render-time 0}`, and `:208` `[:ui :components] {:main-frame nil …}` ("references to UI components for programmatic access").
- **Evidence:** a grep of `src dev test` finds no reader or writer of any of the three. The key `:source-type` appears only in its own default.
- **Why it matters:** they look like live UI state. `:components` even advertises keeping JavaFX node references in the context, which the docs forbid (plain data only).
- **Fix:** delete all three. **Effort:** S.

### C2-3 `detail-drag`: a module-level atom holds one gesture's origin (Low, *Read*)
- **Where:** `visual_editors/timeline_editor.clj:374-401`. `(defonce ^:private detail-drag (atom nil))` is shared by every timeline editor ever mounted. It is set on press, read on drag, and nil'd on release.
- **What cljfx and the docs expect:** gesture state can be local, meaning on the instance: the node's properties, as `canvas_interaction` does, or the `ext-state` that is already there.
- **Why it matters:** today there is only one editor (`dialogs/timeline_cue_editor.clj:65`), so nothing breaks. But it is hidden global state, and a re-mount mid-drag leaves a stale origin that the next drag event (without a press) would use.
- **Fix:** `(swap-state assoc :resize-from [y h lanes-h])` in the `ext-state`, or `.getProperties` on the region. **Effort:** S.

### C2-4 Detail height has two sources of truth (Low, *Read*)
- **Where:** `timeline_editor.clj:396-400` writes `:detail-h` into `ext-state` on every drag and on release, and also dispatches `:timeline/set-detail-height`. `:582` shows `(or (:detail-h state) (:detail-height timeline-prefs))`.
- **What's wrong:** after the first resize, the local copy shadows the prefs for the editor's lifetime. The handler clamps (`handlers/timeline.clj:81-84`, `layout/clamp-detail-height`), but the shown value is the unclamped local one. Any later change to the prefs (a reset, another editor, a future settings UI) is ignored until a re-mount.
- **Fix:** `(swap-state dissoc :detail-h)` on release, so the local value is only a live preview during the drag and the prefs are the truth afterwards. **Effort:** S.

### C2-5 `comp-regions-cache`: a global one-slot memo inside a draw fn (Low, *Read*)
- **Where:** `timeline_editor.clj:107-118`. A `defonce` atom keyed on `identical?` items and the set of track ids, read and written from `render-lanes!`.
- **What's wrong:** it is a derived value of the cue, memoised by hand outside the context cache.
- **Why it matters:** two editors, or a re-mount while a different cue is open, would thrash it. The cache also pins the last cue's items after the editor closes, and it is invisible to the subscription cache that the docs size (Cache size).
- **Fix:** compute `(takes/comp-regions …)` per track in a `timeline-subs` `sub-ctx` keyed by `show-id`, and pass it in the canvas `:value`. That is pure, memoised by cljfx, and dropped with the context. **Effort:** S–M.

### C2-6 The preview zone popup's open/closed state is in the app DB, and New/Open don't clear it (Low, *Read*)
- **Where:**
  - `events/handlers/ui.clj:129-147`, `state/domains.clj:193` `[:ui :preview-zone-selector-open]`.
  - `preview.clj:370-371`, and the close on `:on-mouse-exited` at `:308`.
  - `persistent/reset-session` (`state/persistent.clj:211-237`) doesn't reset it, and neither does `:preview/set-grid-layout` (`ui.clj:113-127`).
- **What's wrong:** this is purely view-local, transient state (which hover popup is open). The docs' Lifetimes rule and cljfx's own guidance (`ext-state` docstring, `cljfx/api.clj:274-300`) put it on the component, not in the DB.
- **Why it matters:** every open, close or hover-exit is a trip through the event pipeline and a context generation. An index that survives a layout shrink comes back when the grid regrows.
- **Fix:** an `ext-state` on `preview-grid` holding `{:open-cell n}`, or a real `:context-menu`/`:popup` desc shown on click. Delete the two events and the domain. **Effort:** S. (The hex literals in this popup, `preview.clj:268-308`, are for the CSS lens: `#404040`, `#2D2D2D`, `#4AD94A`, `white`.)

### C2-7 `[:ui :projector-effect-ui-state]` outlives New/Open (Low, *Read*)
- **Where:** it is written via `chain_paths.clj:22` and read in `subs/projectors.clj:275-281`. It is removed only when a projector is deleted (`handlers/projector.clj:572`), and `reset-session` doesn't touch it.
- **What's wrong:** it holds UI modes per effect id, such as the active curve channel. After an Open these entries are orphans, and a reused projector id keeps the old modes.
- **Fix:** add it to `reset-session`. **Effort:** S.
- **Lens B note:** the sub reads the whole `(fx/sub-val context :ui)` map for one key, so it re-runs on every `[:ui]` write. It should be `(fx/sub-val context get-in [:ui :projector-effect-ui-state projector-id])`.

### C2-8 `gradient-cache`: public atoms that ignore their width argument (Low, *Read*)
- **Where:** `visual_editors/gradient_cache.clj:12-13,39-54`. `!hsv-gradient` and `!oklab-gradient` are public `defonce` atoms. `get-*-gradient! width` returns whichever image was built first, whatever the width.
- **Caller:** `hue_shift_canvas.clj:40-42` passes `(int (- w 54))`, which differs between `:compact` and full sizing. A first compact draw leaves full-size strips stretched from a low-res image. A canvas narrower than 54 px gives a negative width, and `WritableImage.` throws on every draw.
- **Fix:** make the atoms private and build at one fixed resolution (e.g. 360 px; `drawImage` scales it anyway), dropping the argument. Or key the cache by width. **Effort:** S.

### C2-9 The renderer setup is right, but the docs describe a different API (Low, *Read*)
- **Where:** `app.clj:93-112` hand-builds what `fx/create-app` does (`cljfx/api.clj:584-613`): `create-renderer` with `(comp fx/wrap-context-desc (fx/wrap-map-desc …) middleware)` and `fn->lifecycle-with-context`. It adds its own agent executor and `latching`, and sets `:fx/context (constantly nil)` so that handlers can't read the context.
- **Verdict on the code:** correct, and the reasons for not calling `create-app` hold.
- **What's wrong with the docs:**
  - `docs/CLJFX_STATE_MANAGEMENT.md:5` and `:10` say "`fx/create-app` in `app.clj`" and name `:renderer-error-handler`/`:renderer-middleware`.
  - They also say `:opts` and `:error-handler` are "ignored". In this code they are the options actually used, and `create-renderer` honours them.
  - `docs/CLJFX_DEV_TOOLS.md:44` and `dev/laser_show/dev_renderer.clj:4,18` repeat the mistake.
- **Fix:** update the doc lines to say `create-renderer`, `:error-handler`, `:middleware` and `:opts`, and why `create-app` isn't used. **Effort:** S (docs only).

### C2-10 `:ui/update-dialog-data` can write any key into `[:ui :dialogs]` (Low, *Read*)
- **Where:** `events/handlers/ui.clj:52-71`. Without `:updates` or `:tab-id`, it merges every simple-keyword key of the event (`u/filter-keys event dialog-field?`) into the dialog map. Only `handler-owned` dialogs are restricted.
- **Why it matters:** `[:ui :dialogs]` becomes an untyped bag. Any key a view adds to the event map, including keys added for its own routing, silently becomes dialog state. The callers in scope (`inline_edit.clj:55,63`, `effect_chain_editor.clj:18`, `zone_group_editor.clj:68,108,121`, `add_projector_manual`) each need only one or two named fields.
- **Fix:** require `:updates` and drop the filter-keys branch, or give each dialog an allow-list next to its default in `domains.clj`. **Effort:** S.
- **For half 1:** whether a dialog's text drafts should be in the DB at all (one event per keystroke) is half 1's call.

## 3. Things checked and fine

- **`interactive-canvas`** (`canvas_interaction.clj:396-574`):
  - Gesture state is an atom in the node's `:user-data`, set once in `:on-created`; render-time props go in `getProperties ::props`, the pump in `::pump`. `:on-deleted` ends the press (`:dispose`).
  - Handlers are re-set each render, so they close over the current `value`/`paint-props`. There is no stale closure (the per-render fn props are lens A's call).
- **`!previews`** (`canvas_interaction.clj:135-153`): a global map keyed by `readout-key`. It is self-cleaning, since the entry is dissoc'd on the first paint that is neither dragging nor settling, including after `:dispose`. Two editors on the same param share one preview, which is correct because they show the same value. `!pumps` is a test counter.
- **Timeline `ext-state`** (`timeline_editor.clj:588-596`): `:initial-state` is keyed by `show-id`, with `:reset` keeping the pane size, and `swap-state` stays stable across resets (cljfx `reset-local-state` swaps the same atom). The pane-size listeners in `:on-created` capture only that stable `swap-state`.
- **`follow!`'s write-back** (`timeline_editor.clj:337-347`) is guarded by `::asked-scroll`, so it doesn't loop.
- **`[:ui :timeline-editor]`** (selection, cursor) is in the DB because the handlers need it, and `reset-session` resets it. Renaming state is local (`header.clj:123-163`), which is right.
- **The `:user-data` painters** (`preview.clj:241,395`, `toolbar.clj:90`, `recording.clj:92,315`, `param_readout.clj:47`, `header.clj:195-230`) all install once and read their target when the input or tick arrives, as the docs' Lifetimes rule says.
- **`subs.clj` and `subs/**`:** no atoms, `volatile!`s, time reads, logging or `get-raw-state`. Every sub is a fn of context.
- **`css/**`:** the only mutable thing is `css/canvas.clj:16` `color-cache`, bounded by the distinct hex colours times a handful of constant alphas. The rest is `def`s of immutable `Color`/`Font`.
- **`app.clj`:** `*app` and `*test-mode` are lifecycle atoms outside the UI, `unmount-renderer` runs in `stop!`, and `live-edits/clear!` runs on stop.
- **`state/get-raw-state` in views:** the only use in scope is `canvas_interaction.clj:327` `gesture-open?`, inside an `AnimationTimer` callback, where the docs allow a sample. A lens B reviewer may still want it routed through `events.live-edits` or `history`.

## 4. Proposed work

- **Quick wins (S):**
  - C2-2: delete the dead domains (`state/domains.clj`).
  - C2-3 and C2-4: move the detail resize into the `ext-state` and clear `:detail-h` on release (`timeline_editor.clj`).
  - C2-7: reset `:projector-effect-ui-state` in `reset-session` (`state/persistent.clj`).
  - C2-8: fixed-resolution private gradients (`gradient_cache.clj`, `hue_shift_canvas.clj`).
  - C2-9: doc fixes (`docs/CLJFX_STATE_MANAGEMENT.md`, `docs/CLJFX_DEV_TOOLS.md`, `dev/laser_show/dev_renderer.clj`).
  - C2-10: make `:updates` required (`events/handlers/ui.clj` and callers).
- **Medium:**
  - C2-5 (S–M): a comp-regions sub (`subs/timeline.clj`, `timeline_editor.clj`).
  - C2-6 (S): the zone popup to `ext-state` or a `:popup` (`preview.clj`, `ui.clj`, `domains.clj`, the preview UI test).
- **Larger:**
  - C2-1 (M): keyframe selection out of the document (`events/handlers/keyframe.clj`, `state/history.clj`, `keyframe_modulator_panel.clj`, `effect_parameter_editor.clj`, the keyframe and history tests). Do it together with the same question for `:collapsed?`/`:takes-shown?` if half 1 raises it.

## 5. Owner questions

1. **C2-1:** should the keyframe selection survive Save/Open? Today it does, as a side effect of where it's stored. If not, it moves to `[:ui]` and the history graft goes. If yes, it stays, but then it is document state on purpose and should be documented as such.
