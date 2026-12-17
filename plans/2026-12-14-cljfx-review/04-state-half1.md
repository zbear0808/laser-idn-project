# Lens C (state in the UI), half 1

**Status:** Review (2026-12-14)   **Last verified against:** 4e9fd7bd   **Reviewer:** C1
**Scope:** `views/root.clj`, `toolbar.clj`, `status_bar.clj`, `keys.clj`, `key_triggers.clj`, `views/tabs/**`, `views/dialogs/**`, `views/components/*.clj` (not `visual_editors/**`, not `preview.clj`), plus the `[:ui …]` and `[:list-ui …]` paths those views read and write.

## 1. Summary

These views keep very little state of their own, and most of what they keep is in the right place. There is no `atom` or `volatile!` that holds app data. The node-local state (gesture captures, the applied-value listeners, the clock painters' timers, the key-trigger `held` map, the commit-field text) all lives in node properties or lifecycle closures, and each piece is installed once and torn down by `ext-on-instance-lifecycle`, as `docs/CLJFX_STATE_MANAGEMENT.md` § Lifetimes asks. The real problems are smaller:
- one non-modal dialog shows copies of document data that go stale while it is open (ILDA export);
- the list drag keeps a second, global source of truth next to `[:list-ui]`;
- a handful of `[:ui]` defaults and dialog fields are dead;
- the generic open and close dialog events carry one open's fields into the next;
- edit-in-progress state has four different homes.

Nothing here touches the safety stage.

## 2. Findings

### C1-1. The ILDA export dialog shows a copy of the lasers and the title taken when it opened. Med · *Read*

- **Where.** `events/handlers/ilda.clj:74-82` (`handle-export`) stores `:lasers (export-lasers state)` and `:title (export-title state k)` in `[:ui :dialogs :ilda-export]`. `views/dialogs/ilda_export.clj:31-55` renders the combo's `:items lasers` and the heading `(str "Export " title …)` from those copies.
- **What's wrong.** The dialog is non-modal (`dialog-stage` defaults `:modality :none`, `dialogs/common.clj:147`; `ilda_export.clj:93` passes none), so the rig and the cue can change while it is open:
  - turn a laser off, and it stays in the Laser combo;
  - turn one on, and it doesn't appear;
  - rename the cue, and the heading keeps the old name.
  Save re-checks (`handle-export-chosen`, `ilda.clj:121-123`: "The laser to export is off or gone"), so nothing wrong gets written. But the user is offered a choice the app then refuses.
- **What the docs expect.** Derived values come from a sub of the current state (`CLJFX_STATE_MANAGEMENT.md` § Reactive state: "Use … `fx/sub-ctx` for a derived selector"). A dialog's state holds only what the user chose: here `:key`, `:projector`, `:format` and `:beats`.
- **Fix.**
  - Add two subs: `ilda-export-lasers` (`rig/enabled-order` over `:projectors` and `[:rig :order]`, which is `export-lasers` moved to a pure place) and `ilda-export-title` (from `:key`).
  - Drop `:lasers` and `:title` from the dialog's state and from the `domains.clj` default (`:lasers []`, `:title nil`).
  - Show a projector that is no longer exportable as empty, or say why.
- **Effort.** S. Add a TestFX step: open the dialog, disable a laser, and the combo loses it.

### C1-2. List drag: a global `current-drop-target-node` atom and a per-node `drop-position-atom` duplicate `[:list-ui …]`. Med · *Read* (the lens-C side of consolidation L-9)

- **Where.** `views/components/list_dnd.clj:73` `(defonce ^:private current-drop-target-node (atom nil))`, `:149` `drop-position-atom`, `:103` `dragging-in`; the hand-set classes at `:77-97`; and `get-ui-state` reading `state/get-raw-state` at `:39-41`.
- **What's wrong, beyond L-9's "two writers of one class list".**
  - **The atom is one per process, not one per list or window.** The main window and the non-modal cue-chain and effect-chain editor windows share it, so a drag in one window clears classes on a node that belongs to another.
  - **It keeps a Node reachable after the row is gone.** Not every path that ends a drag resets it (`:setOnDragExited` clears classes but not the atom).
  - **There are two sources of truth for the drop position.** `drop-position-atom` holds it, and so does `[:list-ui id :drop-position]`, which the handlers also write (`update-drop-target!`, `events/handlers/list.clj:82-85`). The drop then uses the atom's copy (`:191`), not the state's.
  - **`dragging-ids` is read from raw app state during the drag** (`own-dragging` via `get-ui-state`), while the dragboard payload already carries `{:component-id :item-id}` (`:19-21`).
- **What the docs expect.** A drag's fallback payload lives on its Scene (§ Lifetimes; `drag_drop_cell.clj` does this right: `::active-drag` in scene properties). View state that can be rendered should be rendered from the context, not kept again on the side. The rig strip's card drag is the in-repo model: `rig_strip.clj:489-491` dispatches `:rig/drag-over` only, `rig.clj:58` drops repeats, and the bar renders from `[:rig-ui :drop]`.
- **Fix.** Do L-9: delete the hand-set classes, `current-drop-target-node` and `drop-position-atom`, and have the drop handler read the position from `[:list-ui]`. Optionally, put the dragged ids in the payload, as `{:component-id :item-ids}`, so the handlers stop reading raw state. L-9's live check (macOS and Windows: do the rendered classes follow the pointer during the DnD loop?) still applies.
- **Effort.** M.

### C1-3. Dead `[:ui]` state and a dead dialog field that a view still threads through. Low · *Ran* (rg over `src` and `test`)

- **Defaults nothing reads or writes** (`state/domains.clj`):
  - `[:ui :drag]` (`:134-139`; drags use `[:list-ui]`, `[:rig-ui :drop]` and scene properties);
  - `[:ui :preview] {:frame :last-render-time}` (`:186-188`);
  - `[:ui :components]` (`:208-214`, "references to UI components", all nil);
  - `[:ui :dialogs :cue-chain-editor :selected-effect-id]` (`:145`, also reset at `handlers/cue_chain.clj:35`; the editor uses `[:list-ui [:item-effects …]]`).
- **`:item-effects-ui`** (`domains.clj:146`, `cue_chain.clj:36`) is always `{}`. Nothing writes into it: the cue chain's `:ui-path` is `[:ui :dialogs :cue-chain-editor]` itself (`animation/chain_paths.clj:21`), so `:ui-modes` lands there directly. Yet `views/dialogs/cue_chain_editor.clj:198` builds `effect-dialog-data (merge dialog-data item-effects-ui {:item-effects-ui item-effects-ui})`, a fresh map each render, and passes it down as `:dialog-data`.
- **`[:projector-ui :broadcast-address]`** (`domains.clj:306`) is never written. It is a constant living in app state (read once at `handlers/projector.clj:76`). Make it a def where the scan is built.
- **Why it matters.** Dead defaults mislead readers about where the drag and preview state live (they look like a second home). `effect-dialog-data` is a fresh map prop on every render (lens A/B note).
- **Fix.** Delete all five. Pass `dialog-data` (or, better, have the child subscribe; lens B) instead of the merge.
- **Effort.** S.
- **Half-2 note, one line.** `[:ui :projector-effect-ui-state]`, `[:ui :dialogs :timeline-cue-editor :effect-ui]` and `[:ui :last-reload-timestamp]` are written, but `domains.clj` doesn't declare or document them.

### C1-4. The generic `:ui/open-dialog` merges into the last open's fields, and `:ui/close-dialog` only flips `:open?`. Low · *Read*

- **Where.** `events/handlers/ui.clj:27-38` does `(update-in [:ui :dialogs id] merge data)`, and `:40-50` closes with `(assoc-in … :open? false)`. The exceptions are `:add-projector-manual`, `:step-grid-editor` and `:confirm`. The dialogs opened only this way are `:trigger-editor` (`grid_cell.clj:273, 385`, `dialogs/common.clj:46`), `:zone-pattern-editor` (`zone_patterns.clj:23`, `components/zone_pattern_editor.clj:449, 492`), `:timeline-cue-editor` (`shows.clj:50`) and `:quantize-settings`.
- **What carries over.**
  - **`[:ui :dialogs :trigger-editor :behavior]`** is written by `handlers/input.clj:489`. For a cell with no binding and no waiting learn, `input/learn_attempt.clj:79` falls back to it. So the Controls window for a new, unbound cell opens showing the previous cell's Follow or Momentary choice, and a learn there binds with it.
  - **The zone pattern editor's `:ui-modes`** is kept by effect id across cues. That one is harmless, but nobody chose it.
- **What the docs expect.** A dialog's state is fields alongside `:open?` (`domains.clj:179`). Its lifetime should be what the user sees: one opening. Most named open handlers already rebuild the map (`cue_chain.clj:31`, `effects.clj:78`, `rekordbox_import.clj:33`). Only the generic path doesn't.
- **Fix.**
  - Make `:ui/open-dialog` replace the map with `(merge (get-in domains/ui-initial [:dialogs id]) data {:open? true})`, unless the dialog is already open on the same target.
  - Or keep merging and decide per field. If the sticky behaviour is wanted as a preference, move it out of the dialog's state into `[:ui :trigger-prefs]` or `[:config …]` (see owner Q1).
- **Effort.** S, with a unit test in `ui_handlers_test`.

### C1-5. Edit-in-progress state has four homes and three shapes. Low · *Read* (owner decision)

- **The four homes.**
  - **Dialog name edits.** `:editing-name?` sits in each dialog's state, set by `inline_edit.clj:55, 63` through `:ui/update-dialog-data`, and reset by `cue_chain.clj:137`, `effects.clj:92`, `timeline.clj:448` and `shows.clj:52`.
  - **List rows.** `[:list-ui id :renaming-id]` (`handlers/list.clj:114, 118` and nine resets).
  - **The Shows table.** `[:ui :shows :editing]`, plus a draft written on every keystroke (`show_table.clj:235-249`, `:shows/edit-draft`).
  - **Timeline tracks and takes.** Already in T-4 (excluded).
- **Which homes are justified.**
  - **The Shows table must use app state.** TableView recycles cells, so a cell's ext-state wouldn't survive scrolling, and the draft drives the invalid styling through `show-editing`.
  - **The list's `:renaming-id` must too.** The keyboard handler and the clipboard handlers reset it.
  - **The dialog header's `:editing-name?` needn't.** It is purely view-local, opened by a double-click and ended by the field itself. `fx/ext-state` around `inline-edit-text` would do (cljfx `ext-state`: "local mutable state"). The six handler sites that reset it would then go, but so would the tests' ability to read it from state.
- **Fix.** Decide this with the rename-field consolidation (S-10/L-4/T-4), so the shared `rename-field` has one documented home for "editing?". Effort S.
- **Related.** `driver_fields.clj:46-55` (`:live` mode) is an *uncontrolled* text field: its text is set once in `:on-created`, and each keystroke goes to `[:ui :dialogs :add-projector-manual :driver-config]`. Meanwhile the same form's Name, Host and Port fields are controlled (`add_projector_manual.clj:103-108`, `:text` plus `:on-text-changed`). So one form holds text two ways. A remount (driver change, via `:fx/key [driver k :control]`) re-seeds from state, so nothing goes stale today. Make it one way when S-3's `form.clj` lands.

## 3. Checked and fine

- **`applied_value.clj`.** It keeps the listener, timer and attempt in node properties. They are installed in `:on-created`, swapped in `:on-advanced` and removed in `:on-deleted`; the target comes from `:user-data` and the address from `make-ext-with-props` (`rebound!`). `!attached` (`:31`) and `clock_view.clj` `!running` (`:86`) are process-global counters, but only as leak probes for tests (`rig_strip_test:522`, `preview_test:112`, `rig_card_test:221`). Keep them.
- **`clock_view.clj`.** The timer and its volatiles are per node and lifecycle-managed, and the painter reads `:user-data` and `show-time/latest`, never app state (§ Lifetimes: "sample the runtime snapshot in a lifecycle-managed painter"). `every-ms` and `redraw!` are captured at creation; every caller passes constants or vars.
- **`gesture.clj`.** The press capture lives in node properties, ends exactly once, and retargets when `:gesture` changes. A model echo is guarded by `::echo`.
- **`key_triggers.clj`.** The `held` volatile is one per scene, installed and uninstalled through `wrap-scene`'s lifecycle and released on window blur or change. It reads current state with `get-raw-state` at input time, which is correct for a native filter (lens B may note it).
- **`drag_drop_cell.clj`.** The active drag lives in scene properties with detach listeners. `!formats` is a cache of JavaFX `DataFormat`s, which must be singletons (`DataFormat.` throws on a duplicate mime), so a process-global cache is right.
- **`measured.clj`.** It uses `fx/ext-state` for the laid-out size, the textbook use.
- **`commit_field.clj`, `inline_edit.clj`, `show_table.clj` edit fields, `now_playing.clj` seek, `tuck_bar.clj`.** Their flags (`::done`, `::detaches`, `::tucked`, `::slow-click`, `::press`) are per-node FX-thread state, and the targets are read from `:user-data` when the input comes (`STALE_CLOSURES.md` § Solution 3/4).
- **`list.clj`.** The rows' `:on-created` captures `item-id`, but every row is `:fx/key`'d by item id (`:383`, `:414`), so a different item always gets a new node. The `menu-press?` volatile is per node.
- **`tabs/projectors.clj:653-675`.** `::moved` in node properties overlaps `[:rig-ui :divider]`, but only for the instant between the release and the re-render. It is harmless.
- **Tabs mount only the active tab** (`root.clj:68-72`). That is why `[:ui :projector-effect-ui-state]`, `[:ui :vibes]`, `[:ui :shows]`, `[:ui :browser]` and `[:rig-ui :divider]` rightly live in app state: `ext-state` would reset on every tab switch.
- **New and Open** (`persistent.clj:211-237` `reset-session`) reset `:list-ui`, `[:ui :dialogs]`, `:notice`, `:vibes`, `:shows` (keeping the search and sort), `:timeline-editor`, `:input-learn`, the selections and the projector UI's selection and calibration. Not reset: `[:ui :preview-zone-selector-open]` (a popup index, harmless), `:timeline-prefs`, `:show-lock?`, `:browser` and `:rig-ui`, each by its documented design.
- **Modal confirms copy their text** (title, message, details) at open: `projector.clj:536`, `zone_groups.clj:178`, `shows.clj:332`. They are modal, so nothing can go stale under them.
- **`rekordbox_import`** resets its state (the library included) on open and close, and its window's X goes through `:rekordbox-import/close`.
- **`safety_editor.clj`.** The coordinate fields are keyed on `[path row-version value …]`, so typed text can't move to another row. That's the safety stage: I read it only.
- **`[:ui :window-size]` and `[:ui :fullscreen?]`** mirror the stage through its listeners and the `:window/set-fullscreen` effect, which is consistent with `[:config :window]` being the size it opened at.

## 4. Proposed work

**Quick wins (S).**
- C1-3: delete `[:ui :drag]`, `[:ui :preview]`, `[:ui :components]`, `:selected-effect-id` and `:item-effects-ui`, the merge at `cue_chain_editor.clj:198`, and `:broadcast-address` in state. Files: `state/domains.clj`, `events/handlers/cue_chain.clj`, `views/dialogs/cue_chain_editor.clj`, `events/handlers/projector.clj`.
- C1-1: subs for the ILDA export's lasers and title. Files: `subs/` (a new fn), `events/handlers/ilda.clj`, `views/dialogs/ilda_export.clj`, `state/domains.clj`.
- C1-4: `:ui/open-dialog` starts from the dialog's default. Files: `events/handlers/ui.clj`, plus a test.

**Medium (M).**
- C1-2, with L-9: remove `list_dnd`'s global atom, the per-node position atom and the hand-set classes, and carry the dragged ids in the payload. Files: `views/components/list_dnd.clj`, `events/handlers/list.clj`. It needs the live drag check.

**Larger.**
- C1-5: one home for "editing?" in the shared `rename-field`, and one text-field mode in `form.clj`, done with S-10/L-4/T-4 and S-3.

## 5. Owner questions

1. **Q-C1a (C1-4).** Should the Controls window's Follow/Momentary choice for an unbound cell carry over from the last cell you edited (a sticky preference), or start at Follow each time it opens? ★ Start at Follow; if you want it sticky, it becomes a preference outside the dialog's state.
2. **Q-C1b (C1-5).** Should a dialog header's name edit (`:editing-name?`) move out of app state into view-local `ext-state`? ★ Yes, done with the shared rename field. The list's and the Shows table's edits stay in app state.
