# One address for each list, one event for each edit

**Status:** Ready (2026-12-30)   **Last verified against:** `b24dbffcf`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-30-tech-debt-sweep/` 03 #2, 03 #6 (part), 12 #1 step 3, 12 #2 (re-keying); `verify-b.md`, `verify-c.md`

## Start here

Nothing is built. **Next is** phase 1. Three phases, one lane, in order: the editors' events name their cell by key; the lock finds a modulator's effect as it finds any other; the lists get one address and write in one event. The timeline's track list goes with the last phase and is seven small edits.

No open questions. **Safety stage: none** of the listed files or fns. Phases 2 and 3 change how SHOW LOCK judges an edit, so this is tier 2: § 7 is the contract, and `show_lock_test/locked-reroute-edits-are-refused-test` (`:712`) holds it.

Paths are under `src/laser_show/`. *Ran* means a one-shot headless probe of `handle-event-pipeline` at `b24dbffcf`.

## 1. Current behaviour

**A list edit is two events.** Ten handlers in `events/handlers/list.clj` (`:99` to `:287`) change the selection and return a `:dispatch` of `:on-change-event` + `:on-change-params` + the whole new vector. The views send a list's address three ways: `:component-id` (its selection), `:items-path` (a path, or an owner map: `with-items-path`, `:329`) and the change event with its params.

| List | Selection key | Written by |
|---|---|---|
| a cue's items (`views/dialogs/cue_chain_editor.clj:243`) | `[:cue-chain col row]` | `:chain/set-items` (`chain/core.clj:84`) |
| an item's effects (`:259`) | `[:item-effects col row]` | `:cue-chain/set-item-effects` (`cue_chain.clj:130`) |
| an effects cell (`effect_chain_editor.clj:97`) | `[:effect-chain col row]` | `:chain/set-items` |
| a laser's calibration (`views/tabs/projectors.clj:506`) | `[:projector-effects id]` | `:chain/set-items` |
| a show's tracks, drag only (`timeline/header.clj:248`) | `[:timeline-tracks show-id]` | `:timeline/update-tracks` (`timeline.clj:285`) |

**The lock refuses half an edit** (*ran*). Locked, with a Reroute selected in an effects cell: Delete keeps the Reroute but clears the selection. Cut does that too, and puts the Reroute on the clipboard. `changes-a-reroute?` (`show_lock.clj:86`) sees only the second event.

**The editors know their cell twice.** The dialogs hold an id and `:col :row` (`cue_chain.clj:43`, `effects.clj:137`), and the views fall back to the slot (`cue_chain_editor.clj:29`, `effect_chain_editor.clj:17`). `:cue-chain/*` and `:effect-chain/*` events name the slot, and `placed` / `ensure-at` make a cell when it is empty.
- `events/cell_editors.clj` closes the window when its cell goes, which ends most wrong edits. One is left (*ran*): Import in A's editor, B moved onto A's slot while the file is read, and the imported item lands in **B**.
- A moved cell's selection stays behind under its old slot (*ran*), and the next cue there inherits it.

**The lock keeps a list of events to find an effect.** `wrap-effect-instance-target` (`chain/helpers.clj:65`) puts the current `:effect-path` on `chain` and `keyframe` events only, so `show_lock.clj:58` names six types to look up itself. Two of them the wrapper already covers.

## 2. Root cause

A list's selection, its items and its write each have their own address, so they need separate events, and only one of them can be judged, labelled or refused. The cell editors kept slots after cells got ids.

## 3. Reuse

| Existing | Used for |
|---|---|
| `{:domain :entity-key :owner-id}`, the shape `resolve-effect-instance-path` takes (`chain/helpers.clj:31`) | the list address |
| `chain-paths/chain-config` (`animation/chain_paths.clj:10`) | where each domain's items are |
| `owner-effects-path` (`chain/helpers.clj:50`), called only by `list.clj:332` | becomes `list-items-path` |
| `item-tree/live-selection`, `subs/list-ui` (`subs.clj:559`) | unchanged, given the address |
| `:cue-key`, as `:step-grid/*` and `:reroute/*` carry it | the cue editor's events |
| `:history/description` returned by a handler (read by `record` in `history.clj`) | the undo label |

## 4. Phases

### Phase 1 · The editors' events name the cell by key (M)

- **Dialogs** hold `:cue-key [:cue id]` and `:cell-key [:fx id]` in place of `:cue`/`:cell` and `:col :row` (`cue_chain.clj:39`, `effects.clj:134`, `state/domains.clj:147`). `:opened-empty?` stays. `open-editor` still takes a slot: it is what may make the cell.
- **Events:** every other `:cue-chain/*` that took `:col :row` takes `:cue-key`; `:effect-chain/set-name` and `/add-effect-from-bank` take `:cell-key`. A key with no chain returns `{}`; none of them makes a cell. `placed` goes; `cue-chain-path`, `cue-item-path` and `preset-edit` take the key.
- **Views:** `editor-cue` and `editor-cell` lose the fallback and look the slot up (`subs/key-slot`) for the title, the default name and the column's target. The effects editor reads `subs/fx-chain-of`. Also `preset_param_editor.clj` (`:cell` prop and its `[0 0]` default), `trigger-mode-dropdown` (`dialogs/common.clj:67`), `item-target-menu`.
- **Others:** `services/show_clock.clj:83` reads `:cue-key`; `cell_editors.clj` (§ 5); `dev/laser_show/ui_gallery.clj:240`, `:255`.
- **Until phase 3** the lists keep their slot ids, from the looked-up slot.
- **Could go wrong:** tests that rename an empty slot to make a show dirty (`menu_file`, `menu_system`, `recovery`, `dialogs`) relied on the cell being made; give them a cue. About 25 test files change, nearly all by one key.

### Phase 2 · The lock finds a modulator's effect like any other (S)

- `chain/helpers.clj:62`: add `"modulator"` to `instance-namespaces`. Delete `instance-addressed` (`show_lock.clj:58`) and its branch in `reroute-edit?`, which then reads `:effect-path`.
- Leave the lookups inside `modulator.clj` (`:40`, `:76`): `handle-set-wave` (`timeline/automation.clj`) calls `modulator/handle` outside the pipeline.
- **Could go wrong:** little. `timeline-panel` adds `wrap-shared-effect` outside this wrapper, so each shared effect gets its own path.

### Phase 3 · One address, one event (M)

- **`chain/helpers.clj`:** `list-items-path [state address]` (**NEW**, replaces `owner-effects-path`), by § 7. Nil means the list isn't there. It takes over `cell-gone?` (`chain/core.clj:74`).
- **`handlers/list.clj`:** every `:list/*` event carries `:list address` and nothing else about the list. `handle` returns `{}` when `list-items-path` is nil. One private fn (**NEW**) writes items, selection and label together; the ten handlers return its result with no `:dispatch`. `select-only [state address id]` (**NEW**, public) is what a click does.
- **Selection without a second event:** `cue_chain.clj:55`, `:67`, `effects.clj:156` and both `open-editor`s (when there is exactly one item) call `select-only`.
- **Clicking a cue item** still unselects the effects under it: it drops the `:list-ui` entries of that cue's owned lists.
- **Deleted:** `:chain/set-items`, `:cue-chain/set-item-effects`, `:list/auto-select-single-item`, `:timeline/update-tracks`, with their labels in `history.clj:219`, `:238`. `every-branch-is-sent-test` fails if one stays.
- **Lock:** `changes-a-reroute?` runs for `:effect-chain/add-effect-from-bank` and for `:list/*` whose address has `:domain :effect-chains`. The before-and-after comparison (`reroutes-in`) doesn't change.
- **Views:** `list-editor` takes `:list` in place of `:component-id`, `:items-path`, `:on-change-event` and `:on-change-params`; `::address` in the node's user data is the address. `list-id [address]` (**NEW**, public) makes the node's id, so tests don't spell it. `list_dnd.clj` sends and compares the address.
- **`state/clipboard.clj:48`:** `list-type` reads the address.
- **Tracks:** `track-list` (`header.clj:248`) returns the address; so does `tracks-list-id` (`timeline/common.clj:16`), and `shows.clj:358` and `timeline_editor.clj:469` use the same shape. Delete `handle-update-tracks` (`timeline.clj:285`), its row (`:721`) and the mention in `header.clj:5`. Its rule for clips of deleted tracks is dead: the header only reorders, and 20,000 random moves lost no track (*ran*). `wrap-normalize-timelines` still runs on the edit.
- **Also:** `projector.clj:603`, `projectors.clj:506` and `:605`, the doc of `:list-ui` (`domains.clj:209`), `docs/VISUAL_EDITORS.md:352-364`, `.agents/skills/plorer/SKILL.md:164`.
- **Could go wrong:** a list whose address is built two ways has two selections. Build it once per view and pass it down; never put `:owner-id nil` in it.

## 5. What of the lock and `cell_editors.clj` goes, and what stays

| Part | |
|---|---|
| `instance-addressed`, the lock's own lookup | goes, phase 2 |
| The `:chain/set-items` case in the lock | goes, phase 3: it judges the user's own event |
| `reroutes-in`, stored and running | **stays.** A group's Enabled box changes no Reroute, only what runs |
| `:cue-reroutes` refused outright (`show_lock.clj:67`) | **stays** for `:chain/update-param` and the like; no list shows a cue's Reroutes |
| The `->key` column of `editors` (`cell_editors.clj:6`), the `uuid?` check | go, phase 1: the dialog holds the key |
| Closing a window whose cell is gone | **stays.** With keys, a late edit does nothing; without the close, the window would stay open with dead buttons |
| `:opened-empty?`, `emptied-slot`, `grid/put-empty` | **stay.** History drops empty cells, so only this knows the slot was opened empty (the owner, 2026-12-30) |
| Its place just outside `inner-pipeline` (`events/core.clj:743`) | **stays**: it must see Undo's result and be inside history |

## 6. State

| Key | Lives in | Written by | Undo, dirty |
|---|---|---|---|
| `[:list-ui address]` (re-keyed) | session | `:list/*`, `select-only` | no; New and Open reset it (`persistent.clj:256`) |
| `[:ui :dialogs :cue-chain-editor :cue-key]`, `[… :effect-chain-editor :cell-key]` | session | `open-editor` | no; reset with the dialogs |

No new effect keys. Entries of gone cells stay in `:list-ui` until New or Open, as today; ids are never reused.

## 7. Contract

```clojure
{:domain :cue-chains :entity-key cue-id}                   ; a cue's items
{:domain :cue-chains :entity-key cue-id :owner-id item-id} ; an item's effects
{:domain :effect-chains :entity-key cell-id}
{:domain :projector-effects :entity-key projector-id}
{:domain :timeline-tracks :entity-key [:show show-id]}

{:event/type :list/set-enabled :list address :item-id id :enabled? false}
;; => {:state … :history/description "Enable/Disable Item"}
```

| `list-items-path` of | Gives |
|---|---|
| a cue, cell or show that is there | its items' or tracks' path |
| a laser with no calibration yet | its path: the first edit makes the chain |
| an item moved into a group | its `:effects`, where it is now |
| a gone cell, laser, show or item; a `:cue-reroutes` address | nil, so the event returns `{}` |

| `list-type` | |
|---|---|
| `:cue-chains` | `:cue-chain-items`; with `:owner-id`, `:item-effects` |
| `:effect-chains`, `:projector-effects` | `:item-effects` |
| `:timeline-tracks` | nil: no copy, cut or paste |

**Invariants:** one list event gives at most one undo step, with today's label. A refused list event changes only the notice. An edit of a gone list changes nothing. The lock refuses every edit it refuses today.

### What the user notices

| | Before | After |
|---|---|---|
| Locked, Delete or Cut on a Reroute in an effects cell | refused, but the selection clears, and Cut fills the clipboard | refused; selection and clipboard stay |
| Import in a cue's editor; another cue takes the slot before the file is read | the item goes into the other cue | nothing is added |
| A cell is moved with its editor open | the selection is lost | it stays |
| A new cue in a slot that held another | can start with the old one's selection stored | starts with none |

## 8. Tests

**Phase 1**
- `cell-editors-test/an-editor-closes-when-its-cell-goes-test`: the same 15 rows on each grid, by key.
- `cue-chain-handlers-test`: one row for each event with a gone key, giving `{}`. Red today: `add-preset` makes a cell.
- `ilda-handlers-test`, the import row (`:50`): its `:then` carries `:cue-key`.
- `show-lock-test:746`, `:751` (the bank on an empty cell) go: that event can't make a cell any more.
- `history-walk-test`: its cue and effect events by key.

**Phase 2**
- The modulator rows at `show-lock-test:812-825` already cover it. Break the line once (leave `"modulator"` out) and see them red.

**Phase 3**
- First commit, on the old code: the `set-items` rows of `locked-reroute-edits-are-refused-test` become the list events that make them (delete, cut, paste, disable, group off, collapse), with the same expectations. Then add "locked, only the notice" to the refused rows, selection and clipboard included. Red until the switch.
- `history-handlers-test/list-operation-labels-test` (`:140`): each label, with items, selection and one undo step after a single `pipeline/event-effects`. It takes over `cut-selected-is-one-undo-step-test`.
- `list-handlers-test`: assertions move from `:dispatch` to `:state`. Delete `perform-drop-with-explicit-items-path-test`. `a-late-paste-for-a-cell-that-is-gone-writes-nothing-test` and `an-item-effects-list-acts-on-its-own-item-test` keep every case.
- `chain-helpers-test:20` becomes the `list-items-path` table; `clipboard-test/list-type-test` the `list-type` one.
- `history-walk-test`: add delete, group and reorder on both grids as random edits.
- `timeline-handlers-test`: `update-tracks-deleting-track-deletes-its-clips-test` goes. A reorder for a show that is gone is a row of the gone-list test. `folder-collapse-is-not-undoable-test` uses `:timeline/apply-op` `:set-collapsed`. Two tests use `:chain/set-items` on `:timeline-items` to reach the normalizer (`:301`, `:657`): use a clip op.
- UI, focused: `cue-chain-list`, `clipboard`, `item-effects`, `calibration-editor`, `projectors-layout`, `modulator-editor`, `dialogs`, `zones`, `dark-controls`, `main-window`, `timeline-editor` (the track drags at `:908`, `:930`). Views: `chain-editor-subscriptions`, `child-context-retention`, `list-dnd`; their render counts must not rise.

No new `deftest` is needed.

## 9. Left out

- **The modulator handlers' own lookups, and views still sending `:effect-path`** (rest of 03 #6): no bug, and `timeline-panel` is in those views.
- **Controls, New Show from Cue and the Active box** in the editors keep the slot. They act on the click, while the window's cell is there. The Controls window itself is addressed by slot (`cell_trigger_editor.clj:17`): its own item if it ever matters.
- **A document stamp on imports** (03 #5). Keys close the case above. An import that returns after the *same* show was reopened still lands in it, since its ids are the same. Two lines in `ilda.clj`, for whoever takes 03 #5.
- **Twin cue and effects cell handlers** (03 #8), and one selection store for the app (12 § 4 says no).
- **A `write-items` namespace:** the address needs one path fn and one private write.

Refactor in place: the list view and the pipeline are sound, and only the address changes.

## 10. Files and merge order

One lane, `tech-debt-phase2/lists`, a commit or more for each phase; each can land alone.

**Owns:** `events/handlers/{list,cue_chain,effects}.clj`, `events/handlers/chain/{core,helpers}.clj`, `events/{show_lock,cell_editors}.clj`, `views/components/{list,list_dnd,preset_param_editor}.clj`, `views/dialogs/{cue_chain_editor,effect_chain_editor}.clj`, and the tests that mirror them.

| Shared file | This plan's part | With |
|---|---|---|
| `state/domains.clj` | two dialogs' defaults, the `:list-ui` doc | `01-inputs` (2.11) |
| `views/tabs/projectors.clj` | the list's props (`:506-514`), `:605-610` | `03-errors` (Service field) |
| `events/handlers/shows.clj`, `services/show_clock.clj` | one line (`:358`), `edited-cells` (`:83`) | `05-playing` |
| `state/clipboard.clj`, `views/dialogs/common.clj`, `projector.clj:603`, `history.clj` labels | as above | – |
| `chain/core.clj`, `chain/helpers.clj`, `timeline.clj`, `timeline/common.clj`, `timeline_editor.clj` | outside its hunks | `origin/timeline-panel/integration` |

`timeline-panel` doesn't touch `header.clj`, `list.clj` or `list_dnd.clj`. If it is on master when phase 3 starts, merge it first; if not, phase 3 needn't wait.
