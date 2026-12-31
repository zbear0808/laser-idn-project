# 12 · Domain and UI concepts modelled more than once

**Read at:** `120e3daba`. Paths are under `src/laser_show/`. *Ran* means a one-shot JVM probe of `handle-event-pipeline` through `test-support.pipeline/run-event`, from a script outside the repo. No suite was run. Where another area's report has the same finding, this one names it and adds only what crosses areas.

## 1. Summary

The deep models are good: one intent-and-run model for everything that plays, one chain walker, one target resolver, one grid layout, one parameter resolver. The debt is at the edges, where an editor or a handler family addresses the same thing in its own way. The worst cases lose a user's work without a word: Paste in a chain list does nothing after an Undo, and an open cue editor adds presets to a cue it isn't showing. Both come from a reference that nobody checks when its target goes. Verdict: healthy core, no big merge needed. Most fixes are S, and several concepts that look alike should stay apart.

## 2. The concepts, counted

| Concept | Models | Where they disagree, as a user sees it | Shared model worth it? |
|---|---|---|---|
| **Things that play** | One live model (intent, then run) for grid cues, vibe voices, triggered cues, shows and the browser's lasers item. Clips are read from their show's time. Two renders away from the clock: `services/audition.clj` (pictures) and `services/offline_render.clj` (exports) | A show's start only counts as a "cue start" from a toggle key (finding 3). Two sets of rules for a hand-played show (03 #9) | The model is there. Make every start use it |
| **"On while held"** | Two: a run for cues and shows, a saved boolean for effect cells | A held key switches off a cell that was already on (finding 4). A release can stop someone else's cue (08 #1) | Yes: 08 #1, then 08 #2 or 04 F2 |
| **Values over time** | Five sources: modulator, keyframes, clip or track curve, fader, target steps. One resolver (`animation/effects.clj:353`, `instance-params`) sets the order for the effect ones | "Saw" and "Sawtooth" run opposite ways (finding 6). Two editors for one set of keyframes (01 #6) | Leave the sources apart. Share the shapes |
| **What can hold a modulator** | Three: an effect's parameter, a modulator's setting, a cue's Speed | Off keeps the settings in the first and forgets them in the others (finding 5) | Yes, S to M |
| **Chains of items** | One walker (`animation/chains.clj`), one address table (`animation/chain_paths.clj`) for six domains. Target steps aren't a chain | Preset edits have two families, cue item and clip (03 #3) | Done, apart from the edit events |
| **Grids of cells** | Cue and effects grids share `state/grid.clj` and one cell view. Step grid and preview grid are their own | Twin handlers (03 #8). A cue's key selects its cell, an effect's key doesn't | For the two cell grids only |
| **Selection** | Seven or more: `:list-ui`, timeline clips and spans, keyframes, shows, the grid cell, the laser card, the edited vibe | Three check that the thing still exists, lists don't (finding 1). Three time selections in the timeline (01 #1) | Not one store. One rule: check on read |
| **Clipboard** | One (`state/clipboard.clj`) | None found | Done |
| **Drag and drop** | One payload layer (`views/components/drag_drop_cell.clj`), seven drag types | None found. The list's hand-edited classes are cljfx A1-2, still open | Done |
| **Rename** | Four field copies (02 #1) | A blank name means different things (03 #11) | Yes: 02 #1, 03 #11 |
| **Targets** | One resolver (`routing/targets.clj`), one reference walker (`routing/refs.clj`) | None found. The menu's rows have four renderers (02 #4) | Done |
| **"Who refers to this"** | Three walkers: zone groups, cells, shows | None found. A vibe's slots are written out in five files (finding 7) | Keep three walkers, share the slot list |

## 3. Findings

### 1. A list's selection outlives its items, and Paste then does nothing
**Parallel concept · High: loses a user's action silently · *Ran***

- **Where:** `events/handlers/list.clj:196-199` pastes after `:last-selected-id`. `animation/item_tree.clj:153` (`insert-after-id`) returns the tree unchanged when that id isn't in it.
- **What the probe did:**

| Steps | Items before Paste | After | Notice |
|---|---|---|---|
| Copy an item, add a preset, Undo, Paste | 1 | **1** | none |
| Copy, clear the cell, make a new cue in that slot, Paste | 0 | **0** | none |

- By reading, the list's header also goes on saying "1 selected" after that Undo, because it counts stored ids (`views/components/list.clj:468`).
- **How the other selections cope:**

| Selection | When its target goes |
|---|---|
| Timeline clips and spans | pruned after each op (`handlers/timeline/common.clj:98`) |
| Keyframes | the index is held in range on read (`animation/keyframes.clj:85`) |
| Shows | filtered on use (`handlers/shows.clj:146`) |
| Laser card | pruned on undo (`events/helpers.clj:166`) |
| Chain lists | **nothing** |

- **Root cause:** `:list-ui` is session state that undo, clear and move never touch, and it is keyed by slot (`[:cue-chain col row]`), so a new cue inherits the old one's selection.
- **Fix:**
  1. `insert-after-id` appends when the target is gone, as `move-items` in the same file already does (`:219-222`).
  2. One pure `item-tree/live-selection [ui items]` that drops ids not in the items. The list handlers and the list view read through it.
  3. Key the lists by cell id: part of finding 2.
- **Cost:** `item_tree.clj`, `list.clj`, `views/components/list.clj` · S · low risk. **Tests:** two rows in `list_handlers_test.clj`'s paste tests.
- **Tried to refute:** undo's `restore` (`handlers/history.clj:21`) prunes only the projector UI. Opening an editor selects an item only when there is exactly one (`list.clj:120`), so an empty or longer list keeps the stale id.

### 2. A cell's editor names its cell by id and by slot, and falls back to the slot
**Jank · High: edits the wrong cue · *Ran***

- **Where:** opening stores both `:cue` (the id) and `:col :row` (`handlers/cue_chain.clj:39`, `handlers/effects.clj:134`). `:chain/*`, `:keyframe/*` and `:modulator/*` events use the id. `:cue-chain/*` and `:effect-chain/*` events and all three list ids use the slot. `editor-cue` (`views/dialogs/cue_chain_editor.clj:29`) falls back to the stored slot when the id is placed nowhere.
- **The windows aren't modal** (`views/dialogs/common.clj:160`), so the grid behind them can change:

| With cue A's editor open on A1 | Result |
|---|---|
| Drop cue B on A1, then add a preset in the editor | the preset goes into **B**; the editor shows neither |
| Clear A1, then add a preset | a **new cue** appears at A1; the editor goes on showing nothing |
| Move A to D2 | the editor follows, but its selection stays behind under A1's list id |

- **Root cause:** `state/grid.clj` gave cells ids so that "a move edits only the layout". The editors were converted for the shared chain events only.
- **Fix:** the editor holds the key alone. `:cue-chain/*`, `:effect-chain/*` and the list ids carry it, as `:step-grid/*` and `:reroute/*` already carry `:cue-key`. The slot is looked up for the title only. When the cell goes, close the editor, as deleting a show does (`handlers/shows.clj:372`).
- **Cost:** `cue_chain.clj`, `effects.clj`, `list.clj:33-39`, `state/grid.clj` or a small middleware for closing, both editor views, `preset_param_editor.clj`, `clipboard/list-type`'s callers, and tests that name `[:cue-chain 0 0]` · M · medium risk, mostly from the number of tests. **Tests:** `cue_chain_handlers_test`, `list_handlers_test`, `ui_test/clipboard_test`, `ui_test/cue_chain_list_test`.
- **Watch:** opening an editor on an empty slot places an empty cell first (`grid/ensure-at`), so there is always an id to hold. Undo can drop that cell; `grid/keep-empty` puts it back.
- **Tried to refute:** I looked for something that closes or re-points the editor on clear or move. There is nothing: the dialog stays open in both probes.

### 3. "A cue started" depends on which button started the show
**Parallel concept · Med · *Ran***

- **Where:** `timeline/playback.clj:86` (`start-cue`) starts any key and counts the `:cue` pulse. Shows go round it: `handlers/shows.clj:24` (`start-show`), `:100` (toggle, which adds the pulse by hand), `:117` (▶) and `handlers/timeline.clj:498` (the editor's Play). `offline_render.clj:44` has one more.

| Start | "Any cue start" pulse |
|---|---|
| A grid click, a vibe key, the browser on the lasers | yes |
| A key that toggles a show | yes |
| ▶ in the Shows tab | **no** |
| Play in the timeline editor | **no** |

- **What a user sees:** a tap reaction or target step set to "Any cue start" (`animation/modulators.clj:21`) fires when a pad starts the show and not when ▶ does.
- **Root cause:** `start-cue` always starts a timeline at beat 0, so the callers that needed another beat, or their own refusal for followers, copied the call.
- **Fix:** give `start-cue` a `:start-beat`, and send them all through it. Do it with 03 #9 (one set of rules for a hand-played show), in the same functions.
- **Cost:** `playback.clj`, `shows.clj`, `timeline.clj`, `offline_render.clj` · S · low to medium risk: more reactions fire. **Tests:** `playback_test`, `shows_handlers_test` (`toggle-run-mirrors-a-cell-press-test` pins that a toggle matches a cell; add ▶ and Play), the recording walk.
- **Tried to refute:** `animation/pulses.clj:15` calls the source "any start" and `state/domains.clj:55` says "each cue start". No test or plan I found says ▶ should be silent.

### 4. A held key switches off an effect cell that was already on
**Parallel concept · Med · *Ran* · adds a case to 08 #1 and #2 and 04 F2**

- **Where:** `handlers/triggers.clj:25` sends `:effects/toggle-key` with true, then false. `vibes/engine.clj:52` (`switch-on`) returns only the cells it switched on, and the release switches off only those.

| The cell is on. Then hold and let go of | After |
|---|---|
| FLASH, with the cell in its effects | on |
| A While-held key bound to the cell | **off** |

- **It matters most for the Master:** a click never switches it off (`handlers/effects.clj:24`), but a While-held key on it does at release, and the light goes to full. The owner allowed a bound key to switch the Master off (D20). I don't read that as covering a key whose release does it.
- **Fix now (S):** the activation remembers whether its press switched the cell on, and its release does nothing otherwise. **Later:** one model of "what is lit", in 08 #2 or 04 F2. Those two reports propose different designs, so choose one.
- **Cost:** `triggers.clj`, `handlers/effects.clj` · S · low risk. **Tests:** `triggers_test`, `trigger_walk_test`.
- **Tried to refute:** `momentary-effect-press-and-release` pins true then false, but from a cell that is off.

### 5. Three places can hold a modulator, and two forget it when switched off
**Parallel concept · Med · *Ran* for the parameter and Speed, *Read* for the setting**

| Holder | Code | Off, then on again |
|---|---|---|
| An effect's parameter | `handlers/modulator.clj:38` | the same MIDI channel, CC and range |
| A modulator's setting | `handlers/modulator.clj:25` | a new default knob |
| A cue's Speed | `handlers/cue_chain.clj:166` | channel 1, CC 1, full range; it had been channel 3, CC 44, 0.5 to 2 |

- **Also copied:** Speed has its own toggle, type change and field edit in one 14-line `cond`, beside `handle-toggle`, `handle-set-type` and `handle-update-mod-param`. A new kind of knob needs both.
- **Fix:** pure `toggled`, `retyped` and `with-field` in `animation/modulator_defs.clj`, each taking the held value, the range and the allowed categories (`modulation/knob-categories`, `setting-categories`). The three holders differ only in where they write. Off keeps the config with `:active? false`.
- **Watch:** Speed and settings must then read an inactive config as its static value. `show-time/cue-speed` and `modulation/with-knobs` go through `resolve-param`, which already does. The views ask `(map? value)` (`modulator_param_control.clj:518`, `:286`), and must ask `active-modulator?`.
- **Cost:** those files and the view · M · low risk. **Tests:** `modulator_handlers_test`, `cue_chain_handlers_test:491` (its "off gives a number" row changes), `show_time_test`.
- **Tried to refute:** the plan (`2026-12-15-space-time-modulation/00-plan.md:137`) chose "back into a number" for a setting. It gives no reason, and a parameter already behaved the other way.

### 6. "Insert Saw" rises and "Sawtooth" falls
**Parallel concept · Low · *Ran***

| | Modulator (`animation/time.clj:13`) | Insert Shape (`timeline/automation.clj`, `generate-shape`) |
|---|---|---|
| Saw | 1 falling to 0 | 0 rising to 1 |
| Sine | starts at the top | starts at the bottom |
| Triangle | starts at the top | starts at the bottom |

- `:inv-saw`, which falls as the modulator does, has no menu item (`views/components/visual_editors/timeline/canvas_input.clj:329`).
- **Root cause:** the automation shapes were written later (`b1a051ffc`) without looking at the wave functions.
- **Fix:** offer both, named by what they do: "Insert Saw Up" and "Insert Saw Down". Say the direction in Sawtooth's own label. Leave the two functions apart: one gives a value at a phase, the other a list of points.
- **Cost:** two files · S · low risk.

### 7. The places a vibe names a cell are written out in five files
**Reuse · Low · *Read***

- **Where:** `vibes/library.clj:188` (`slot-paths`, with `slot-cells`) is the list. `state/grid.clj:229` (`named-keys`), `vibes/refs.clj:54` and `:75` (`remove-cue`, `remove-fx`), `vibes/reactions.clj:165` and `vibes/faders.clj:158` write the paths out again.
- **Why it costs:** a new slot missed in `refs.clj` leaves a vibe naming a deleted cue. One missed in `named-keys` lets an empty cell that a vibe uses be pruned.
- **Root cause:** `library` requires `state.grid`, which requires `vibes.refs`, so the lower two can't reach the list.
- **Fix:** move `slot-paths` and `slot-cells` down into `vibes/refs.clj`, which requires nothing, and use them everywhere.
- **Cost:** five files · S · low risk. **Tests:** `refs_test`, `library_test`, the grid tests, unchanged.

## 4. Looked at and left alone

- **One big "playable" protocol:** no. Intents and runs already are it. A clip has no start or stop of its own, because its time is worked out from its show's, and seeking depends on that.
- **`audition.clj` and `offline_render.clj`:** both render without the clock, but one makes a cheap picture and the other must match what the laser gets.
- **One curve type for modulators, keyframes, automation and faders:** no. They count different things (phase, position, beat, a hand). `param-curves/apply-curve` already shares the easing.
- **The order of modulation, keyframes and automation** is decided in one function, and the timeline's drawing asks the same registries.
- **Target steps as a chain:** no. They are rows by steps with no items, ids or nesting.
- **Step grid and preview grid with the cell grids:** no. They share only the look of a grid.
- **One selection store:** no. A time span, a set of ids and one slot have different edits. The rule in finding 1 is what they should share.
- **`routing/refs.clj` with `vibes/refs.clj`:** no. A zone group is replaced by another; a cell is forgotten.
- **Cue targets and show targets:** two events, but both clear the steps and normalize the same way (`cue_chain.clj:139`, `timeline/model.clj:1228`).
- **A pad starting a show leaves `[:ui :shows :manual]` alone:** pinned by a test.
- **A While-held show:** the code exists but no control makes one (`review-wave2-r3-inputs.md:85`), so I didn't count its differences.

## 5. For other areas

- **Events (03 #2, #8):** do finding 2 before those, or with them. One address per list needs the cell's key.
- **State (04 F2) and input (08 #2)** describe the same problem with two different fixes.
- **State:** `[:effects :selected-cell]` is written and read but no `defstate` declares it, and `state/persistent.clj:278` checks whether it exists before resetting it.
- **Views:** a cue started by a key becomes the grid's selected cell, so Edit > Clear Cell then acts on it. An effect cell's key doesn't do this (`handlers/grid.clj:27`, `handlers/effects.clj:41`).

## 6. Not read

- `timeline/recording*.clj`, `region.clj`, `takes.clj`, `layout.clj` and `quantize.clj`, beyond their calls into playback and selection.
- Most of `visual_editors/timeline/`, `rekordbox/`, `djlink/`, `dmx/`, `output/` and `idn/`.
- `routing/compose.clj`, `rig.clj` and `zone_remap.clj`: only their callers.
- No live UI. The probes send the events the views send.
