# A Controls map, and learning that can't hurt a show

**Status:** Ready (2026-12-03; the owner answered all ★ 2026-12-12: "go with all your recommendations")   **Last verified against:** 426648c2
**Stale citations (checked at 5ad5a88d):** `routing/zone_maps.clj`, `routing/zone_patterns.clj` and `events/handlers/input_mapper.clj` are deleted (the mapper is `input/mapper.clj`), and E-STOP replaced the BLACKOUT hold (`cfb93621`); refresh before building.
**Depends on:** none (interfaces with honest-status and dark-means-dark in §10)   **Supersedes:** none
**Related findings:** 06 IN-1, IN-5, IN-6, IN-9, IN-10, IN-12, IN-17, IN-19 (§5 features 1–2, §8 Q1–Q4, Q6); 04 LV-12; 09 TA-4, task 17 (§5 feature 3); 07 HX-3 (the binding words); overview Q4, Q10, Q14

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`.

## Start here

Controls are learned from eight places and listed in none, a learn left waiting takes the next press from any controller on any tab and moves that control off what it played, and a pad grid costs three actions a cell. This plan does four things, in phases that ship alone: a **learn bar** on every tab while a learn waits (what it waits for, a countdown, Cancel) that turns into "MIDI Ch 1 Note 48 now plays Cue B3 · was HIT's · Undo" (p1); a **Controls window** that lists every binding of the trigger map and the fader map with conflicts, Go to, Learn and Remove, under a live last-input line (p2); a **Map mode** that maps a pad grid at one press per cell (p3); one set of **words** for bindings (p4). p5 settles the show lock against learning (Tier 2, its contract in `01-contract.md`). Nothing here changes the trigger map's saved shape.

Nothing is built. **Next is p1**, which needs no decision; read §1, §7.4 and §7.6 first. p5 is Tier 2 (the show lock): `01-contract.md` is its contract, and p5 changes no saved key, add-on API, wire format or bridge. A mockup of p1 and p2 together: `mockups/controls-window.png`.

**Decisions for the owner** (the body assumes the ★ answers):

1. **Learn means one thing everywhere: it replaces the target's control.** ★ Yes. A cell's Learn replaces its controls as a vibe pad's already does, and **Add a control** (the trigger editor's button, the Controls window, Shift-click in Map mode) keeps them (IN-9). *If no:* a cell's Learn keeps adding; Map mode's Shift does nothing; changing a cell's pad stays Learn + Remove.
2. **A learn whose press already plays something else (show lock off):** ★ take it, say so in the learn bar and offer Undo (r04 rule 21: undo, not confirmation). *If "refuse":* the learn keeps waiting, as Learn all does for its own keys (`events/handlers/input.clj:563-566`), and taking a used control means Remove first.
3. **Show lock and learning** (overview Q10; Tier 2, p5): ★ under SHOW LOCK a learn that would change an existing binding (take another target's control, or move or replace a target's control) **asks in the learn bar** ("Move it" / "Keep it") and does nothing until answered; a free control for a target with none binds at once; Remove and Clear controls are refused, as Clear control already is (`events/show_lock.clj:48`, `:72`, `:98`); the learn bar's Undo goes through (it puts back only what that learn changed: LV-12); SHOW LOCK turns Map mode off. MIDI off, Disconnect, Stop Server stay allowed: they are how you silence a runaway controller. *If "refuse":* the bar says "Show lock is on: that pad plays HIT" and waits for another press. *If "as today":* p5 is dropped.
4. **Where the list lives:** ★ its own non-modal window, **View ▸ Controls…**, also opened from Settings ▸ INPUT DEVICES and the cell's Controls window. It can sit beside Perform while you press pads. *If "Settings":* the same component becomes a card at the top of INPUT DEVICES (design C's "Settings ▸ Controllers", `plans/2026-11-21-live-performance-ux/designs/C-set-grid.md:112`), and Go to leaves Settings.
5. **A second control for a vibe pad or fader** (06 Q2, e.g. a backup key for HIT): ★ not in this plan; one control per pad and fader stays (V1). It changes what the vibe engine holds per role (two keys holding HIT), so it is a later Tier 2 plan. *If yes now:* add a Tier 2 phase with its own contract (engine holds, Learn all, the "(n of 5)" checklist).
6. **Where bindings belong** (06 Q1): ★ with the project, as today (`README.md:128`). Map mode makes re-mapping a new project about one press a cell. *If "the machine":* a later Tier 2 plan for a controller profile beside `rig.edn`, with the input-setup profile (06 §5 feature 3).
7. **What else a controller may play** (06 Q6, the live-performance README Q2): ★ Tap tempo and "select this vibe" (the vibe strip's chips on Perform) become learnable; the resolver already plays them (`events/handlers/triggers.clj:174`, `:131-134`). Stop and BLACKOUT wait for dark-means-dark. SHOW LOCK, AUTO and Stream stay off controllers: a stray press must not unlock the show or stop the output. *If "five buttons strictly":* the list still shows such bindings from older files, with Remove only.

06 Q3 (Escape) is dark-means-dark's; §10 says what this plan needs from it.

## Phases

| Phase | Branch | What the user gets | Size | Tier |
|---|---|---|---|---|
| p1 | `controls-map/p1` | A learn bar on every tab: what a learn waits for, a countdown, Cancel; then what it bound, whose it was, Undo. Learn all says what it took. A readable LEARN badge | S–M | 1 |
| p2 | `controls-map/p2` | The Controls window: every binding by what it plays, conflicts, a live last-input line, Go to, Learn, Add, Remove; readable labels; Identify says what a control plays; cell tooltips list their controls; Learn replaces (★1) | M | 1 |
| p3 | `controls-map/p3` | Map mode: click a target, press its control, the next target arms; Shift adds; While held; Tap tempo and vibe chips learnable (★7) | M | 1 |
| p4 | `controls-map/p4` | One set of words for bindings (§7.7) | S | 0 |
| p5 | `controls-map/p5` | The show lock asks before a learn changes a binding, refuses Remove and Clear, keeps the learn's Undo, ends Map mode (★3) | S–M | 2 |

p1 goes first: it is the smallest and removes the one way the mapping hurts a running show. p2 is the biggest new screen: 09's task 17, "check every learned control", goes from two clicks and a window per ⚡ cell across three tabs to one window. Files and tests per phase are in §4 and §8.

## 1. Current behaviour

- **Eight places start a learn** (TA-4): the cue cell menu (`views/components/grid_cell.clj:345-370`), the effect cell menu (`:504-526`), the trigger editor (`views/components/trigger_bank.clj:178-186`), the Vibes rows and Learn all (`views/components/vibe_controls.clj:46-54`, `:66-100`), the fader rows (`:128-136`), Perform's pads (`views/components/vibe_pads.clj:91-108`), the map pads and CYCLE (`views/components/zone_map_pads.clj:112-133`, `:221-239`) and the pattern pads (`views/components/pattern_pads.clj:81-109`). All send `:input/start-learn` (`events/handlers/input.clj:455-477`) but Learn all (`:vibe/learn-all`, `events/handlers/vibes.clj:204-212`).
- **One attempt, invisible off its target.** `[:ui :input-learn :active]` (`state/domains.clj:236-237`) holds it (`begin-learn`, `input.clj:401-407`); the waiter future holds its 30-s deadline (`input/learn.clj:25-27`, `:107-127`) and state has no start time. Its only marks are on the target: the orange border and an 8-px LEARN (`grid_cell.clj:186-189`, `css/grid_cells.clj:108-111`), "Press a key…" (`vibe_controls.clj:43`), "Waiting for input..." (`trigger_bank.clj:170-172`), Perform's "Press the key for HIT" for a vibe role only (`views/tabs/perform.clj:142-147`). A tab switch doesn't end it (`invalidated?`, `input.clj:626-638`).
- **While it waits**, every note-on and button press is marked `:learn-only?` (`input/router.clj:134-149`; keys at `views/key_triggers.clj:63`) and plays nothing (`events/handlers/input_mapper.clj:102-112`).
- **The capture** (`press-captured`, `input.clj:539-583`) writes key → target (`:573`) over whatever the key played (`:554`). For the one-key targets (`one-key-types`, `:506-510`) it first drops the target's other keys (`:571-572`); a cell keeps every key. The only trace is the undo label "Learn Trigger (replaces HIT)" (`:581-583`). Learn all refuses only keys of its own earlier steps (`:558`, `:563-566`). A fader's capture keeps one control a slot and one slot a key (`fader-captured`, `:585-601`).
- **A cell's press type**: the trigger editor learns with the behaviour it shows (`cell-behavior`, `:364-381`), which reads the cell's binding that `some` meets first in the hash map (`:375-376`); the menu's quick learn binds with none (`:474-477`), so a Follow key lands beside While-held ones (IN-12).
- **No list.** The trigger editor lists one cell's keys (`trigger_bank.clj:104-109`); the Vibes tab its roles and faders (`vibe_controls.clj:21-143`); each pad its own (`vibe_pads.clj:139-145`, `zone_map_pads.clj:85-88`, `pattern_pads.clj:49-54`); a cell only "⚡" (`grid_cell.clj:199-207`), its tooltip none (`:248-255`). Identify reports the input, not what it plays (`views/components/identify_input.clj:30-38`), and its greyed button gives no reason (`:56`).
- **Labels** (`binding-label`, `trigger_bank.clj:39-48`): a gamepad button prints its key as EDN (`:48`; `test/laser_show/views/components/trigger_bank_test.clj:11-12` pins that fallback with an id, `:a`, that the gamepad never sends: its ids are `[controller button]`, `input/gamepad.clj:66-68`); an OSC address that the default mappings make a note prints "OSC " (`:46`): the note event has `:path` (`input/osc.clj:101-104`) but the trigger-map key drops it (`input.clj:483-484`); `/play` prints "OSC :play" (`osc.clj:57`).
- **Show lock**: learning is never refused (`show_lock.clj:11`; pinned by `locked-allows-performance-events-test`, `test/laser_show/events/show_lock_test.clj:303-310`). `:vibe/clear-control`, `:zone-map/clear-control` and `:pattern-pads/clear-control` are refused (`show_lock.clj:48`, `:72`, `:98`), `:input/remove-trigger` and `:input/clear-cell-triggers` aren't; undo is (`:42`), so a learn's undo is refused while the learn wasn't (LV-12).
- **Saved**: `[:config]` goes whole into the project (`state/persistent.clj:72`), the trigger map and macro map with it (`state/domains.clj:308-309`); `[:ui :input-learn]` is session state, reset by New and Open (`persistent.clj:322`). `[:triggers :definitions]` is read first by the resolver (`events/handlers/triggers.clj:46-58`) but nothing in `src/` writes it.

## 2. Root cause

1. The attempt is plain data with no start time and no view outside its target, so "a learn is waiting" can't be drawn anywhere else.
2. A capture keeps no record of what it replaced beyond a string, so nothing can say "was HIT's" or put it back without undoing everything after it.
3. Every view that lists bindings filters the trigger map for its own target type; there is no model of "all controls and what they play", so no screen can list them, find conflicts or name a control the same way twice.
4. Two learn semantics (add for cells, move for the rest) live in one set `one-key-types`, and the quick learn carries no behaviour.
5. Mapping is one menu per target because a learn ends after one capture; only Learn all chains attempts, and only over the five roles.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| The learn attempt, `begin-learn`/`start`/`cancel`/`current?` (`input.clj:383-435`), `wrap-learn-lifetime` (`:640-664`), `input/learn.clj` | unchanged lifecycle; attempts gain `:started-at`, `:mode`, and owner `:map` |
| Learn all's chaining in `press-captured` (`input.clj:575-580`) with `:fresh-learn-id` (`events/core.clj:903-922`) | Map mode chains its next target the same way, in the same state |
| `binding-label`, `fader-label` (`trigger_bank.clj:39-48`, `:72-82`), `keyboard/label`, `keyboard/builtin-shortcut` (`input/keyboard.clj:11-30`) | wrapped by the NEW label functions; one source for every view |
| `with-behavior` (`input.clj:689-697`) | a cell capture applies the attempt's behaviour to all the cell's controls |
| Clear handlers: `:input/clear-cell-triggers` (`input.clj:677-687`), `:input/remove-trigger` (`:672-675`), `:vibe/clear-control` (`vibes.clj:91-105`), `:zone-map/clear-control` (`events/handlers/zone_maps.clj:273`), `:pattern-pads/clear-control` (`events/handlers/zone_patterns.clj:135`) | the Controls window's Clear and ✕, unchanged |
| `engine/release-unbound` (`vibes/engine.clj:591-608`) | the learn bar's Undo lets go of a role whose key it moves, as Clear does |
| `ext-clock-redraw` sampling (`views/components/clock_view.clj:86-102`) | the countdown and the last-input value tick without app state or the show clock |
| `:ui/open-dialog`, `:ui/update-dialog-data` (`events/handlers/ui.clj:30-42`, `:64-85`), `dialog-stage` (`views/dialogs/common.clj:116-151`), `dialog-registry` (`views/root.clj:237-253`) | the Controls window and its filters |
| `:ui/reveal-projector` (`ui.clj:20-28`) | the pattern for NEW `:ui/reveal-control-target` |
| `:dispatch-later` (`events/core.clj:1026`, `:1087`), as `h/show-notice` uses it (`events/helpers.clj:73-87`) | clears the learn bar's result after 10 s |
| `router/register-global-handler!` (`input/router.clj:72-79`) | the NEW input monitor |
| `zone-maps/all-maps` (`routing/zone_maps.clj:42`), `zone-patterns/pad-ids`, `pad-name` (`routing/zone_patterns.clj:407-410`, `:422-428`), `library/roles` (`vibes/library.clj:34-36`), `faders/slots` (`vibes/faders.clj:21-23`), `[:grid :size]` (`state/domains.clj:155-156`) | reading order for Map mode, section order for the list |

## 4. Changes per namespace

**p1 — the learn bar**
- `laser-show.events.handlers.input` (existing): `begin-learn` (`:401-407`) takes the event's time and stores `:started-at`; its callers `start` (`:417-426`), `handle-identify` (`:437-445`) and `press-captured` (`:564-566`, `:575-580`) pass it. `press-captured` and `fader-captured` (`:539-601`) also write `[:ui :input-learn :last]` (§7.4) and a `:dispatch-later` of `:input/clear-learned` (10 s). NEW handlers `handle-undo-learned`, `handle-clear-learned`; NEW public `learn-status [state]` (what the bar and honest-status's band show, §7.6).
- `laser-show.input.controls` (NEW, pure: no `state.core`, no devices): `learn-change [before after key]` → the facts of §7.4. Grows in p2 and p3.
- `laser-show.subs` (existing): NEW `learn-status` (a `fx/sub-val` of `input/learn-status`).
- `laser-show.views.components.learn-bar` (NEW): `learn-bar` (props none) and `target-name` (props `:target-action`, `:short?`, `:suffix`): the target as the user knows it, "Cue B3 · Pulse square", or with `:short?` "Cue B3" (the form "was Cue B3's" uses), each kind from its own sub (`subs/cell-display-data` with `grid-cell/cell-label`, `subs/effect-cell-display-data`, `subs/map-pad`, `zone-patterns/pad-name`, the fader labels, vibe names).
- `laser-show.views.root` (existing): mounts `learn-bar/learn-bar` between the toolbar and the tab bar (`:227-230`), or inside honest-status's band when it exists (§10).
- `laser-show.css.grid-cells` (existing, `:108-111`): the LEARN badge 12 px bold. `laser-show.css.layout` (existing) gains `.learn-bar` and its states, colours from `theme/semantic-colors`.
- `laser-show.events.handlers.history` (existing): `event-descriptions` (`:242-356`) gains `:input/undo-learned "Restore Controls"`.

**p2 — the Controls window** (also ★1)
- `laser-show.input.controls`: NEW `control-label [key osc-mappings]`, `fader-label [store-key osc-mappings]`, `short-label [key]`, `rows [{:keys [trigger-map macro-map osc-mappings switches]}]`, `input-id [input-event]`, `row-dom-id [row]`, `press-label [action cue-mode global-mode]` (§7.1–§7.3).
- `laser-show.input.monitor` (NEW, runtime): `record!` (a router global handler: `(reset! !last event)`, keeping the event the adapter already made), `last-input`, `start!`, `stop!`. Started by `app/start!` beside the mapper (`app.clj:280-281`), stopped in `stop!` (`:371`); UI tests start it in their fixture. Why NEW: the high-rate inputs (CCs) never reach app state, and the router's event log copies a vector per event once full (`router.clj:121-132`). Its cost is *unverified*: before merging p2, sweep a fader on a virtual MIDI port (macOS IAC) and a TouchOSC fader at their full rate with JFR allocation profiling on the MIDI receiver and OSC server threads, with and without `monitor/start!`, and read the window's 100-ms sampler on the FX thread in the same run (`docs/PROFILING.md`).
- `laser-show.events.handlers.input`: `press-captured` replaces the target's controls unless the target is a cell and the attempt's `:mode` is `:add` (★1), so `one-key-types` (`:506-510`) goes; a cell capture gives every control of the cell the attempt's press type (`with-behavior`). `handle-input-start-learn` gives a cell's menu learn the cell's current press type (NEW `cell-press [state target]`: the behaviour of the cell's first binding in `pr-str` key order; `cell-behavior`'s lookup (`:375-376`) moves to the same order) and the trigger editor's learn `:mode :add`. NEW `handle-input-seen` (the window's highlight, §6).
- `laser-show.events.handlers.ui` (existing): NEW `:ui/reveal-control-target` beside `:ui/reveal-projector` (`:20-28`).
- `laser-show.subs`: NEW `control-rows`, `cell-controls [action-type col row]`, `controls-last-row`, `identified-plays [source]`. `cell-controls` reads one shared index built once per trigger-map change, as `cell-trigger-targets` is (`subs.clj:2097-2120`), so one cell's change leaves the other 63 cells be. `vibe-role-bindings` etc. stay.
- `laser-show.views.dialogs.controls` (NEW): `controls-dialog` (`dialog-stage` `:controls`, title "Controls", resizable, modality none), its sections, rows and last-input line. Registered in `views/root.clj:237-253`.
- `laser-show.views.components.trigger-bank` (existing): `binding-label`/`fader-label` call the NEW labels (gamepad, OSC fixed). The editor's learn button sends `:mode :add`. Its Follow option and the window's rows name the cue's mode now through NEW `controls/effective-mode [global cue-mode]`, the rule of `resolve-trigger-mode` (`events/handlers/grid.clj:20-34`), which then calls it, so the rule has one copy (prop `:cue-mode`, from the cue chain's `:trigger-mode` and `subs/global-trigger-mode`, `subs.clj:177-184`).
- `laser-show.views.components.grid-cell` (existing): tooltips list the cell's controls (`cue-tooltip` `:248-255`, `effects-tooltip` `:92`); the menu item opens the cell's controls as today.
- `laser-show.views.components.identify-input` (existing): the result says what the control plays; a disabled button gets a line saying why (`:52-60`).
- `laser-show.views.components.title-bar` (existing): View ▸ Controls… (`view-menu-items`, `:171-185`). `laser-show.views.tabs.settings` (existing): a "Controls…" button under INPUT DEVICES (`:62`). `laser-show.views.dialogs.cell-trigger-editor` (existing): "All controls…" in its footer (`:60-71`).

**p3 — Map mode**
- `laser-show.input.controls`: NEW `next-target [target ctx]` (§7.5).
- `laser-show.events.handlers.input`: NEW `handle-map-mode-on`, `handle-map-mode-off`, `handle-set-map-hold`, `handle-map-press`, public `map-mode? [state]` and `end-map-mode [state]`. Owner `:map` joins `binding-owners` (`:298-300`); `press-captured` chains the next target (§7.5); `ended` (`:512-522`) shows no notice for `:map`. While Map mode is on, a `:binding` start becomes `:map`.
- `laser-show.events.core` (existing): `learn-starts` (`:903-907`) gains `:input/map-press`.
- `laser-show.views.components.grid-cell`: in Map mode the cell's click sends `:input/map-press` (with `:shift?` from the MouseEvent, `:157-179`) and the ⚡ spot shows the cell's short control label.
- `laser-show.views.components.vibe-pads`, `zone-map-pads`, `pattern-pads` (existing): in Map mode a primary click arms (`:on-mouse-clicked` → `:input/map-press`); the play handlers are left out of the desc, so nothing plays.
- ★7: `learn-target` (`input.clj:312-317`) also keeps `:vibe`, so each vibe's chip is its own target; `action-name` (`:489-504`) names "tap tempo" and "vibe Lines". `laser-show.views.components.vibe-strip` (existing, `chip` `:14-24`) and the toolbar's TAP (`views/toolbar.clj:141-156`) get a context menu with Learn control, binding `{:type :vibe-select :vibe id}` and `{:type :tap-tempo}`.
- `laser-show.views.components.learn-bar`: the Map segment. `title-bar`: View ▸ Map Controls.

**p4 — words**: the strings of §7.7 in `grid_cell.clj`, `trigger_bank.clj`, `cell_trigger_editor.clj`, `vibe_controls.clj`, `vibe_pads.clj`, `zone_map_pads.clj`, `pattern_pads.clj`, `perform.clj`, `keyboard_settings.clj`, `cue_chain_editor.clj:438`, `effect_chain_editor.clj:174`, `vibes/library.clj:683`, `:700`, `input.clj:581-583`, and the user docs' steps that name them (`README.md:128`: "Configure Triggers...", "Learn Next Input", "While held (momentary)", "keyboard triggers"; `QUICKSTART.md:57`: "Learn the five controls").

Every phase fixes the docstrings and comments about what it changes in the same commit (AGENTS.md, Comments): p2 `press-captured`'s (`input.clj:540-549`) and `one-key-types`' (`:506-510`), p1 the `:input-learn` doc (`domains.clj:237`).

**p5 — the show lock** (all in `01-contract.md` §2): `laser-show.events.show-lock` (existing): `blocked-events` (`:34-108`) gains `:input/remove-trigger`, `:input/clear-cell-triggers`, `:input/map-mode-on`. `press-captured` and `fader-captured` ask instead of binding when locked (NEW `[:ui :input-learn :question]`), NEW `handle-answer-learn`. `:vibe/set-show-lock` (`vibes.clj:107-112`) ends Map mode (`input/end-map-mode`). `history` `event-descriptions` gains "Remove Control", "Clear Controls", "Map Controls". Why in the handler and not in `wrap-show-lock` (`show_lock.clj:229-247`): a refused capture has to end its attempt or begin the next (a fresh id and listener), which only the handler can do; the wrapper would leave an attempt with no listener.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:ui :input-learn :active :started-at]` (NEW, ms) | UI state | `begin-learn`, from the event's `:time` | no |
| `[:ui :input-learn :active :mode]` (NEW, `:replace`/`:add`) | UI state | `handle-input-start-learn`, `handle-map-press` | no |
| `[:ui :input-learn :last]` (NEW, §7.4) | UI state | `press-captured`, `fader-captured`; cleared by `:input/clear-learned`, `:input/undo-learned`, New/Open | no |
| `[:ui :input-learn :map-mode]` (NEW, `nil` or `{:hold? bool}`) | UI state | `:input/map-mode-on`/`-off`, `:input/set-map-hold`; `:vibe/set-show-lock` (p5) | no |
| `[:ui :input-learn :question]` (NEW, p5) | UI state | `press-captured` (locked), `:input/answer-learn` | no |
| `[:ui :dialogs :controls]` (NEW, in the `:dialogs` default, `domains.clj:176-213`: `:open?`, `:source` `:all`, `:problems-only?`, `:show-unbound?`, `:last-input`) | UI state | `:ui/open-dialog`, `:ui/close-dialog`, `:ui/update-dialog-data`, `:input/input-seen` | no |
| `[:config :input :trigger-map]`, `[:config :input :macro-map]` (existing, shape unchanged) | document | the learn handlers, `:input/undo-learned`, the clear handlers | yes (history doc table, `state/history.clj:21-36`) |
| `monitor/!last` (NEW) | runtime atom, `laser-show.input.monitor` | the router's thread for each input (MIDI, OSC, gamepad poll, FX for keys) | no |

`[:ui :input-learn]`'s default becomes `{:active nil :settings {} :last nil :map-mode nil :question nil}` and its `:doc` (`domains.clj:236-237`) says so; `reset-session` already resets it whole (`persistent.clj:322`). Consuming subs: `subs/learn-status` (the bar, the band), `subs/control-rows` and `subs/controls-last-row` (the window), `subs/cell-controls` (tooltips, badges).

## 6. Events and effects

| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:input/start-learn` | yes, `input.clj:773`; gains `:mode` | the eight places (§1); the Controls window's Learn and Add (NEW) | yes |
| `:input/cancel-learn` | yes, `:776` | the learn bar's Cancel (NEW), the existing places | yes |
| `:input/learn-captured`, `:input/learn-ended` | yes, `:774-775` | the waiter (`learn.clj:107-127`) | yes |
| `:input/undo-learned` `{:id :document-id}` | NEW | the learn bar's Undo | yes |
| `:input/clear-learned` `{:id}` | NEW | `:dispatch-later` from the capture | yes |
| `:input/input-seen` `{:key}` | NEW | the window's last-input redraw, only when the control changes (≤ 10/s) | yes |
| `:ui/reveal-control-target` `{:target-action}` | NEW | the window's Go to | yes |
| `:ui/open-dialog :controls`, `:ui/update-dialog-data` | yes, `ui.clj:30-42`, `:64-85` | View ▸ Controls…, Settings, the cell's controls window; the filters | yes |
| `:input/map-mode-on`, `:input/map-mode-off` | NEW | View ▸ Map Controls, the window's Map controls; the bar's Done (and Escape, §10) | yes |
| `:input/map-press` `{:target-action :document-id}`, with `:shift?` (cells) or `:fx/event` (pads) | NEW, in `learn-starts` | a cell's or pad's click in Map mode | yes |
| `:input/set-map-hold` `{:hold?}` | NEW | the bar's While held | yes |
| `:input/answer-learn` `{:id :answer :document-id}`, `:answer` `:move`/`:keep`/`:dismiss` | NEW (p5), in `learn-starts` | the bar's Move it / Keep it / ✕; `:dismiss` also from its 30-s `:dispatch-later` | yes |
| `:input/sync-learn` | yes, `events/core.clj:529`, `:1091` | `wrap-learn-lifetime` | effect (exists) |
| `:dispatch-later` | yes, `events/core.clj:1026`, `:1087` | the capture | effect (exists) |

No new effect key. Every new event carries ids (`:id`, `:learn-id`, `:document-id`) or a target, never a binding to write: the handler reads the current state (`docs/STALE_CLOSURES.md`).

## 7. Data examples and invariants

### 7.1 Rows from the maps

The window lists one row per **target**, its controls as chips. Sections in this order: VIBE PADS (always the five), FADERS (always the two), CUES, EFFECTS, ZONE MAP PADS, PATTERN PADS, OTHER (bound targets only; "Also list cells with no control" adds the cells that hold something). Within a section: reading order (`[row col]`), `library/roles`, `faders/slots`, `zone-maps/all-maps` then CYCLE, `zone-patterns/pad-ids` then STEP.

In:

```clojure
{:trigger-map {{:source :midi :channel 0 :note 53} {:type :trigger-cue :target [2 1]}                     ; cue, toggle
               {:source :midi :channel 0 :note 54} {:type :trigger-cue :target [3 1] :behavior :momentary} ; cue, while held
               {:source :keyboard :id :q}          {:type :trigger-effect :target [1 0]}                   ; effect cell
               {:source :midi :channel 0 :note 48} {:type :vibe :role :hit}
               {:source :midi :channel 0 :note 49} {:type :vibe :role :accent}
               {:source :gamepad :id [0 :a]}       {:type :vibe :role :flash}                              ; gamepad button
               {:source :keyboard :id :space}      {:type :vibe :role :vibe}                               ; a key
               {:source :midi :channel 0 :note 60} {:type :zone-map :target :map/left-right}               ; map pad
               {:source :osc :id "/1/push3"}       {:type :pattern-pad :target :chase}                     ; pattern pad
               {:source :osc :channel 0 :note 0}   {:type :trigger-cue :target [0 0]}}                     ; /grid/1/1 as Note 0
 :macro-map {[:midi 0 7] :slider-1
             [:osc 0 1] :slider-2}                                                                          ; an OSC address mapped to a CC
 :osc-mappings {"/1/fader1" {:type :control-change :control 1}}                                             ; Load Defaults not run
 :switches {:midi true :osc true :keyboard true :gamepad true}}
```

Out (the view adds names from each row's own subs):

| Section | Plays | Control chips | A press | Warning |
|---|---|---|---|---|
| VIBE PADS | HIT | MIDI Ch 1 Note 48 | — | |
| | ACCENT | MIDI Ch 1 Note 49 | — | |
| | FLASH | Gamepad 1 A | — | |
| | VIBE | Key Space | — | Key Space overrides the Play/Stop shortcut |
| | BLACKOUT | — | — | No control |
| FADERS | Fader 1 · Intensity | MIDI Ch 1 CC 7 | — | |
| | Fader 2 · Morph | OSC /1/fader1 → CC 1 | — | |
| CUES | Cue A1 · circle | OSC Note 0 | As the cue says: Toggle | No OSC address sends Note 0 now (Settings ▸ OSC ▸ Load Defaults) |
| | Cue B3 · Pulse square | MIDI Ch 1 Note 53 | As the cue says: Toggle | |
| | Cue B4 · Comet spiral | MIDI Ch 1 Note 54 | While held | |
| EFFECTS | Effect A2 · Strobe | Key Q | On or off with each press | |
| ZONE MAP PADS | Map pad Left / Right | MIDI Ch 1 Note 60 | — | |
| PATTERN PADS | Pattern pad Chase | OSC /1/push3 | — | |

One row as data:

```clojure
{:id [:trigger-cue [2 1]] :section :cues
 :target-action {:type :trigger-cue :target [2 1]}
 :controls [{:key {:source :midi :channel 0 :note 53} :source :midi
             :label "MIDI Ch 1 Note 53" :short "N53" :warnings []}]
 :press :follow :warnings [] :add? true :learn {:capture :press}}
```

OTHER holds the kinds no learn makes today or that ★7 adds: `:tap-tempo` "Tap tempo", `:vibe-select` "Select vibe Lines", `:stop-all` and `:blackout` (both `:transport/stop`, `events/handlers/triggers.clj:172-173`) under the name dark-means-dark gives that Stop, `:toggle-show`/`:start-timeline`/`:stop-timeline` "Show <title> · play/stop", `:apply-preset`, and any unknown `:type` as "Unknown action :foo" with ✕ only.

**Invariants** (`laser-show.input.controls-test`): every trigger-map key and every macro-map key is in exactly one row's chips; the five vibe pads and two faders always have a row; rows never write state; sorting is by data, never by hash order.

### 7.2 Conflicts and warnings

The trigger map holds one action per key, so a key plays one target and "bound twice" can't happen inside it: a second learn moves the key (§7.4 makes that visible). What can be wrong, and where it shows (a ⚠ chip text, the row's line, and "Only problems" keeps these rows):

| Kind | Detected when | Shown |
|---|---|---|
| one control, two targets | an OSC path `p` is a press key `{:source :osc :id p}` and a fader key `[:osc p]` | both rows: "OSC /1/fader2 also moves Fader 2: moving it presses Cue B6 too" |
| one control, the app's shortcut | `keyboard/builtin-shortcut` of a key's id is non-nil (the binding wins over the shortcut) | the chip: "Key Space overrides the Play/Stop shortcut" |
| a control that can't fire now | an OSC note, CC or mapped trigger key that no current address mapping sends; or its source's switch is off (`[:backend :input :keyboard :enabled?]` etc., `domains.clj:561-581`) | the chip: "No OSC address sends Note 0 now (Settings ▸ OSC ▸ Load Defaults)", "Keyboard controls are off (Settings ▸ Keyboard)" |
| one target, two presses | a cell's controls have different effective behaviours | the row: "2 controls press it differently: choose one in its Controls window" |
| one target, too many controls | a pad or fader with 2 or more (a hand-edited file) | the row: "2 controls: Learn keeps one" |
| nothing to play | an empty cell, or a vibe, show or map that is gone | the row's Plays: "Cue C4 · empty", "Select vibe (deleted)" |
| a pad with no control | one of the five pads or two faders has none | the row: "No control" (not a ⚠: the checklist counts them) |

A cell with two controls and one press type (pad plus backup key) is fine and shows two chips.

### 7.3 Control labels

| Key | `control-label` (`short-label`) |
|---|---|
| `{:source :midi :channel 0 :note 53}` | MIDI Ch 1 Note 53 (N53; on channel 2: 2:N53) |
| `{:source :keyboard :id :digit1}` | Key 1 (1) |
| `{:source :osc :id "/1/push1"}` | OSC /1/push1 (push1) |
| `{:source :osc :channel 0 :note 0}` with `"/grid/1/1" {:type :note :note 0}` | OSC /grid/1/1 → Note 0 (1/1) |
| the same, no mapping sends it | OSC Note 0 (OSC N0) |
| `{:source :osc :id :play}` with `/play` and `/1/play` mapped | OSC /play or /1/play (play) |
| `{:source :gamepad :id [0 :a]}`, `[1 :dpad-up]` | Gamepad 1 A (A), Gamepad 2 dpad up (2:dpad up) |
| fader `[:midi 0 7]`, `[:osc "/1/fader1"]`, `[:osc 0 1]` mapped | MIDI Ch 1 CC 7, OSC /1/fader1, OSC /1/fader1 → CC 1 |
| fader `[:gamepad 0 :trigger-left]` | Gamepad 1 trigger left (as `fader-label` today) |
| anything else | its `pr-str` |

A MIDI control has no device in its key (`events/handlers/triggers.clj:30-40`): every connected input plays it. The Control column's tooltip says so; per-device keys are later Tier 2 work (§9).

### 7.4 What a learn changed, and its Undo

`press-captured` and `fader-captured` record the difference between the map before and after, as `[:ui :input-learn :last]`:

```clojure
{:id #uuid "…"                ; the attempt's :learn-id
 :document-id #uuid "…" :at 1764770000000
 :map :trigger-map             ; or :macro-map
 :control {:source :midi :channel 0 :note 48}
 :target {:type :trigger-cue :target [2 1]}
 :was {:type :vibe :role :hit} ; what the control played, if another target
 :dropped []                   ; the controls the target lost (a move or a replace)
 :restore {{:source :midi :channel 0 :note 48} {:type :vibe :role :hit}}   ; before, per changed key (nil: absent)
 :expect  {{:source :midi :channel 0 :note 48} {:type :trigger-cue :target [2 1]}}} ; after
```

| Before | Learn for | Press | After | The bar says |
|---|---|---|---|---|
| `{}` | B3 | N53 | `{N53 B3}` | MIDI Ch 1 Note 53 now plays Cue B3 · Pulse square |
| `{N48 HIT}` | B3 | N48 | `{N48 B3}` | MIDI Ch 1 Note 48 now plays Cue B3 · Pulse square · was HIT's, which has no control now |
| `{J HIT}` | HIT | N48 | `{N48 HIT}` | MIDI Ch 1 Note 48 now plays HIT · Key J plays nothing now |
| `{J HIT, N48 B3}` | HIT | N48 | `{N48 HIT}` | MIDI Ch 1 Note 48 now plays HIT · was Cue B3's, which has no control now · Key J plays nothing now |
| macro `{[:midi 0 8] :slider-1}` | Fader 1 | CC 7 moves | `{[:midi 0 7] :slider-1}` | MIDI Ch 1 CC 7 now moves Fader 1 · Intensity · MIDI Ch 1 CC 8 moves nothing now |
| `{N48 HIT}` | HIT | N48 | unchanged, no undo step (as `input_test.clj:437-438` pins) | MIDI Ch 1 Note 48 already plays HIT (no Undo) |

**Undo** (`:input/undo-learned {:id :document-id}`): when `:id` is `[:ui :input-learn :last :id]`, the show is the one open, and every key of `:expect` still holds its `:expect` value, it writes `:restore` (absent keys dissoc'd), lets go of a role a key held (`engine/release-unbound`), and is one undo step, "Restore Controls"; the bar then reads "Undone: MIDI Ch 1 Note 48 plays HIT again" until its timer. Otherwise it changes no binding and the bar reads "Nothing undone: MIDI Ch 1 Note 48 has changed since". All or nothing.

**What it needs from history: nothing new.** The learn stays one named undo step (`input.clj:581-583`) and Edit ▸ Undo works as today. The bar's Undo is a targeted inverse, not `:history/undo`, because: after any later edit the top of the stack isn't the learn (in Map mode a capture follows a capture); `:history/undo` restores the whole document; and the lock refuses it (`show_lock.clj:42`) while LV-12 wants a learn's undo to work wherever the learn did.

Learn all writes `:last` at each step, so a key a cue used is no longer taken silently (IN-1).

### 7.5 Map mode

```
            map-mode-on                 map-press T (click)            capture k
  OFF ─────────────────────▶ IDLE ───────────────────────────▶ ARMED T ─────────────▶ bind k→T, :last
   ▲                          ▲ ▲         map-press T' (click)    │  │                      │
   │ map-mode-off (Done,      │ └── timeout 30 s / Cancel ────────┘  └─ shift?: ARMED T     │
   │ Escape §10, SHOW LOCK)   │                                        (same, :mode :add)   │
   └──────────── from any ◀───┴──── next-target T = nil ◀── else ARMED (next-target T) ◀────┘
```

- `:input/map-mode-on` sets `[:ui :input-learn :map-mode] {:hold? false}` and arms nothing. `:input/map-press` begins an attempt `{:owner :map :capture (if fader :continuous :press) :mode (if shift? :add :replace) :target-action T}`; for a cell T, `:behavior :momentary` while `:hold?` (cells only). Shift on a pad, fader or chip arms it as a plain click does: those keep one control (★5). A click on another target while one is armed re-arms (a new attempt), which is how you skip.
- A capture binds as any learn does (★1, §7.4), then in the same state begins the next attempt with the capture's `:fresh-learn-id` (`press-captured` and `fader-captured` alike): the same target when `:mode :add`, else `(next-target T ctx)`. `:input/set-map-hold` also updates a waiting cell attempt's behaviour, as the trigger editor's choice does (`input.clj:722-723`). A `:input/map-press` while Map mode is off, or for a show that isn't open, does nothing (a stale view's click).
- A timeout ends the attempt quietly (no notice); Map mode stays on. `:input/map-mode-off` ends a `:map` attempt and clears the flag. New and Open clear both (`reset-session`). While Map mode is on, a Learn started anywhere else (a Vibes row, a pad menu) is a `:map` attempt too, so it chains.

`next-target` (ctx: `[:grid :size]` `[cols rows]`, the map ids, the pattern pad ids):

| T | next |
|---|---|
| `{:type :trigger-cue :target [2 1]}`, size `[8 4]` | `{:type :trigger-cue :target [3 1]}` |
| `[7 1]` | `[0 2]` (the next row) |
| `[7 3]` | nil: nothing armed |
| `{:type :vibe :role :flash}` | `{:type :vibe :role :vibe}`; after `:blackout` nil |
| `{:type :macro :slot :slider-1}` | `{:type :macro :slot :slider-2}`, then nil |
| `{:type :zone-map :target <last map>}` | `{:type :zone-map :target :cycle}`, then nil |
| `{:type :pattern-pad :target :swap}` | `{:type :zone-step}`, then nil |
| `{:type :tap-tempo}`, `{:type :vibe-select …}` | nil |

Empty cells are included: a pad grid mirrors the cell grid. Invariants (the walk test, §8): at most one attempt; Map mode off ⇒ no `:map` attempt; an armed target is the clicked one or the previous one's `next-target`; a capture never arms across sections.

### 7.6 Where a learn shows, and the countdown

`input/learn-status` (sub `subs/learn-status`) is what the bar draws:

```clojure
{:state :learning   ; or :mapping, :learned, :asking (p5)
 :waiting {:target {:type :trigger-cue :target [2 1]} :capture :press :learn-id … :document-id …
           :started-at 1764770000000 :deadline-ms 30000 :wizard {:step 1 :of 5}}
 :last {…}          ; [:ui :input-learn :last], while fresh
 :map {:hold? false}}
```

`:deadline-ms` is `learn/deadline-ms` (`input/learn.clj:25-27`), the waiter's own. Settings' Identify (`:owner :settings`) is not shown: it binds nothing. The countdown is a label in an `ext-clock-redraw` with `:sample-every-interval? true :every-ms 250`, user data `{:started-at :deadline-ms}`, text `(ceil seconds left)` " s"; it needs no show clock (test mode has none) and writes no state. The waiter alone ends the attempt; the bar only shows.

### 7.7 Screens and words

**The learn bar** (full width, under the toolbar, only while it has something to say; `#learn-bar`):

```
│ LEARNING  Press a pad, key or button for  Cue B3 · Pulse square                       24 s   [Cancel] │
│ LEARNING  Move a fader or knob for  Fader 1 · Intensity                                 24 s   [Cancel] │
│ LEARNING  Press the control for ACCENT (2 of 5) · Key J now plays HIT · [Undo]          24 s   [Cancel] │
│ LEARNED   MIDI Ch 1 Note 48 now plays Cue B3 · Pulse square · was HIT's, which has no control now  [Undo] [✕] │
│ MAP CONTROLS  Cue B4 · Comet spiral is waiting · press its control · 30 s · Shift-click adds a control    │
│               last: MIDI Ch 1 Note 53 now plays Cue B3 · [Undo]          [☐ While held]  [Done]          │
│ MAP CONTROLS  Click a cue, effect, pad or fader, then press the control for it  [☐ While held] [Done]    │
│ SHOW LOCK  MIDI Ch 1 Note 48 plays HIT. Move it to Cue B3 · Pulse square?   [Move it] [Keep it on HIT] [✕]  (p5) │
```

Colours: LEARNING and MAP CONTROLS in the accent orange the LEARN badge uses (theme accessors, never a hex); SHOW LOCK in the band's lock colour.

**The Controls window** (`#controls-window`, 900 × 640, resizable; `mockups/controls-window.png` shows it beside Perform, under a LEARNED bar):

```
┌ Controls ───────────────────────────────────────────────────────────────────────────────────────┐
│ Last: MIDI Ch 1 Note 53 → Cue B3 · Pulse square                                [Map controls…]  │
│ Show  (All) (MIDI) (OSC) (Keys) (Gamepad)    ☐ Only problems   ☐ Also list cells with no control │
├───────────────────────────┬───────────────────────────────┬──────────────────────┬──────────────┤
│ Plays                     │ Controls                      │ A press              │              │
│ VIBE PADS                                                                                        │
│ HIT                       │ [MIDI Ch 1 Note 48 ✕]         │ —                    │ Go to  Learn │
│ VIBE                      │ [Key Space ✕] ⚠ overrides Play/Stop │ —              │ Go to  Learn │
│ BLACKOUT                  │ No control                    │ —                    │ Go to  Learn │
│ FADERS                                                                                           │
│ Fader 1 · Intensity       │ [MIDI Ch 1 CC 7 ✕]            │ —                    │ Go to  Learn │
│ CUES                                                                                             │
│▶Cue B3 · Pulse square     │ [MIDI Ch 1 Note 53 ✕]         │ As the cue says: Toggle │ Go to  Learn  Add │
│ Cue A1 · circle           │ [OSC Note 0 ✕] ⚠ no OSC address sends it now │ …     │ Go to  Learn  Add │
└──────────────────────────────────────────────────────────────────────────────────────────────────┘
```

The `▶` row is the last input's (`.controls-row-last`, scrolled into view). Learn on a row waits in place ("Press a pad, key or button…" · Cancel), and the learn bar shows it too.

**Words** (p4; HX-3, IN-19; overview Q14 ★ "control"): a **control** is the physical pad, key, button, fader, knob or OSC address; the five roles are **vibe pads**; on screen nothing about bindings says "trigger".

| Where | Today | p4 |
|---|---|---|
| cell menus (`grid_cell.clj:349`, `:354`, `:360`, `:365`; `:506`, `:511`, `:517`, `:521`) | Cancel Learning Trigger · Learn Trigger... · Clear Triggers · Configure Triggers... | Cancel learning · Learn control · Clear controls · Controls… |
| editors (`cue_chain_editor.clj:438`, `effect_chain_editor.clj:174`) | ⚡ Triggers... | ⚡ Controls… |
| the cell's window (`cell_trigger_editor.clj:42-44`, `:90`) | Triggers — Cue Cell C1 / Cue Cell C1 / Target: Left / Right | Controls — Cue C1 / Cue C1 · Left / Right |
| its body (`trigger_bank.clj:118`, `:122`, `:135`, `:141`, `:149`, `:171`, `:176`, `:180`) | Trigger Configuration · Map inputs to trigger this cue cell · Clear All Triggers · No triggers assigned yet · Behavior: · Waiting for input... · Cancel Learning · Learn Next Input | Controls · Pads, keys and buttons that play this cue · Clear controls · No control plays it yet · A press: · Press a pad, key or button… · Cancel learning · Add a control |
| its press options (`trigger_bank.clj:27`, `:30`, `:33`, `:36`) | Toggle on each press · While held (momentary) · Follow the cue's mode (toggle or retrigger) · While held (momentary) | On or off with each press · On while held · As the cue says (now: Toggle) · Plays while held |
| their descriptions (`trigger_bank.clj:28`, `:31`, `:34`, `:37`) | "… the input is held down", "… what the cue's trigger mode says" | "… the control is held down", "… what the cue's mode says (its editor's Trigger)" |
| Vibes (`vibe_controls.clj:179`, `:43`, `:45`, `:91-92`, `:125`, `:127`) | CONTROLS · Press a key… · Not learned · Press the key for HIT · that key is ACCENT's already · Move a fader… | VIBE PADS · Press a pad, key or button… · No control · Press the control for HIT · that control is ACCENT's already · Move a fader or knob… |
| checklist (`vibes/library.clj:700`, `:683`) | Learn the five controls (0 of 5) · 0 of 5 controls learned | Give the five pads a control (0 of 5) · 0 of 5 pads have a control |
| pads (`vibe_pads.clj:94`, `zone_map_pads.clj:120`, `:227`, `pattern_pads.clj:96`; `perform.clj:145`) | Learn control… · Press the key for HIT | Learn control · Press the control for HIT |
| Settings (`keyboard_settings.clj:43`, `:46`) | Enable keyboard triggers · Use Learn on a cue, effect or pad to assign a key. | Use learned keys · Learn control on a cue, effect or pad gives it a key. |
| undo labels (`input.clj:582-583`) | Learn Trigger (replaces HIT) · Learn Trigger | Learn Control (replaces HIT) · Learn Control |

## 8. Tests

Unit tests use the input fixtures' real shapes (`test/laser_show/input/fixtures.clj`: overtone `midi-msg`, osc-clj messages). UI tests use `fixtures/with-toolkit` and `fixtures/with-app` (`laser-show.ui-test.fixtures`), keep every device off, and drive the router as the existing learn tests do (`input-router/dispatch!`, `test/laser_show/ui_test/trigger_editor_test.clj:146-150`), with `ui/wait-for!` after each interaction. NEW namespaces: `laser-show.input.controls-test`, `laser-show.input.monitor-test`, `laser-show.events.handlers.map-mode-walk-test`, `laser-show.ui-test.learn-bar-test`, `laser-show.ui-test.controls-window-test`, `laser-show.ui-test.map-mode-test`. A test that opens a menu, Shift-clicks or reads a line that may be cut off is `^:os-specific`. Helpers get lane-unique names.

**p1**
- `laser-show.events.handlers.input-test/learn-attempt-knows-when-it-started-test`: `:started-at` is the event's `:time`; kept while the id stays (a behaviour chosen while waiting); new for each Learn all step and retry.
- `laser-show.input.controls-test/learn-change-test`: the six rows of §7.4's table.
- `laser-show.events.handlers.input-test/a-learn-leaves-what-it-changed-test`: `:last` and the `:dispatch-later` for a free key, a steal, a move, steal + move, a fader, the same key.
- `laser-show.events.handlers.input-test/undo-learned-puts-back-exactly-what-it-changed-test`: restore, one step "Restore Controls", a role let go; refused whole when one key changed since (a cell moved, `events/handlers/grid.clj:153-154`); another `:id` or document does nothing.
- `laser-show.events.handlers.input-test/clear-learned-clears-only-its-own-line-test`.
- `laser-show.ui-test.learn-bar-test/learn-bar-shows-on-every-tab-test` (`^:os-specific`: the bar's line may be cut off): Learn control on B3 from the Grid menu, then Perform, Vibes, Settings: `#learn-bar` reads "Press a pad, key or button for Cue B3 · Pulse square"; Cancel ends the attempt.
- `laser-show.ui-test.learn-bar-test/learn-bar-counts-down-test`: `:started-at` written 25 s back with `events/write-state!`; `#learn-bar-countdown` reads "5 s".
- `laser-show.ui-test.learn-bar-test/a-taken-control-says-whose-it-was-test`: HIT on note 48, learn B3, note-on 48: the §7.4 sentence, then Undo gives note 48 back to HIT.
- `laser-show.ui-test.vibes-test/learn-all-says-what-it-took-test`: a cue on note 37, Learn all; ACCENT's step takes 37 and the bar says "was Cue A2's".

**p2**
- `laser-show.input.controls-test/control-label-test` and `short-label-test`: §7.3's table.
- `laser-show.input.controls-test/rows-test`: §7.1's in → out.
- `laser-show.input.controls-test/warnings-test`: each row of §7.2.
- `laser-show.input.controls-test/every-key-is-in-one-row-test`: seeded property over random maps (`CONTROLS_FUZZ_SEED`, `CONTROLS_FUZZ_SEEDS`, shrunk with `laser-show.test-support.walk/shrink`).
- `laser-show.views.components.trigger-bank-test/binding-label-test` (existing, `:5-12`): its gamepad case takes the real shape `{:source :gamepad :id [0 :a]}` and expects "Gamepad 1 A"; the EDN fallback stays tested with an unknown source.
- `laser-show.events.handlers.input-test/learn-replaces-a-cells-controls-test` (★1): Learn replaces; `:mode :add` keeps; a capture gives every control of the cell one press type. `relearning-a-role-moves-its-binding-test`'s block "a cell still gets a second key" (`input_test.clj:414-417`) changes to this rule.
- `laser-show.events.handlers.input-test/menu-learn-keeps-the-cells-press-test`.
- `laser-show.input.monitor-test/monitor-keeps-the-last-input-test`.
- `laser-show.events.ui-handlers-test/reveal-control-target-test`: each kind's tab and selection.
- `laser-show.ui-test.controls-window-test/controls-window-lists-every-binding-test` (`^:os-specific`: View menu): View ▸ Controls…, §7.1's state written, the rows by `#controls-row-…`.
- `laser-show.ui-test.controls-window-test/last-input-names-what-it-plays-test`: monitor started in the fixture; a note-on: `#controls-last-input` reads "MIDI Ch 1 Note 53 → Cue B3 · Pulse square" and that row has `.controls-row-last`.
- `laser-show.ui-test.controls-window-test/learn-add-and-remove-from-the-list-test`.
- `laser-show.ui-test.controls-window-test/go-to-shows-the-target-test`.
- `laser-show.ui-test.settings-test/identify-says-what-the-control-plays-test`.
- `laser-show.ui-test.grid-test/cell-tooltip-lists-its-controls-test`; `laser-show.views.components.grid-tab-test/cell-wrappers-rerun-only-for-changed-indicators-test` (existing, `grid_tab_test.clj:129`) stays green with the tooltips reading `cell-controls`.

**p3**
- `laser-show.input.controls-test/next-target-test`: §7.5's table.
- `laser-show.events.handlers.input-test/map-mode-walks-the-grid-test`, `map-mode-shift-adds-and-stays-test`, `map-mode-hold-applies-to-cells-test`, `map-mode-off-ends-its-learn-test`, `map-mode-timeout-leaves-it-idle-test`, `map-mode-chains-other-learns-test`.
- `laser-show.events.handlers.map-mode-walk-test/map-mode-walk-test`: seeded walk over clicks, shift-clicks, captures, the hold switch, Cancel, timeouts, Done and New, checking §7.5's invariants (`MAP_MODE_FUZZ_SEED`, `MAP_MODE_FUZZ_SEEDS`).
- `laser-show.ui-test.map-mode-test/map-a-pad-grid-one-press-a-cell-test`: Map Controls, click A1, eight note-ons: A1–A8 bound, badges "N36"…"N43", B1 armed; then a Shift-click on A1 and a ninth note: A1 has two controls (`^:os-specific`: a modifier click).
- `laser-show.ui-test.map-mode-test/map-mode-clicks-arm-instead-of-playing-test`: `[:playback :active-cues]` stays empty.
- `laser-show.ui-test.map-mode-test/map-mode-arms-perform-pads-test`.

**p4**: the expected strings change in `laser-show.ui-test.grid-test/cell-learn-and-trigger-badges-follow-the-target-test` (`grid_test.clj:596-632`), `laser-show.views.components.grid-tab-test/cell-wrappers-rerun-only-for-changed-indicators-test` (`grid_tab_test.clj:106-112`), `laser-show.ui-test.vibes-test/vibes-tab-shows-the-vibes-and-edits-the-first-test` (`:90`), `learn-all-binds-five-roles-in-order-test` (`:198-213`), `old-learn-callback-cannot-disarm-next-step-test` (`:284`), `laser-show.subs-test/vibe-checklist-test` (`:687`), `laser-show.ui-test.app-lifecycle-test/new-show-learn-survives-the-old-callback-test` (`:529`), `laser-show.events.history-handlers-test/learned-binding-is-undoable-and-unsaved-test` (`:706`), `laser-show.events.handlers.input-test/learning-over-another-action-names-it-in-the-undo-label-test` (`:431-436`) and the labels at `:476`, `:725-753`, `:922`. No assertion is loosened: each old string is replaced by its new one.

**p5**: in `01-contract.md`.

All phases: kondo, the reflection check (the MouseEvent interop in `handle-map-press` is hinted), and the targeted UI namespaces above; the full suites once on the merged tree.

## 9. Out of scope / alternatives considered

**Alternatives.**
- *Keep "a learn takes it silently" and only add the list.* Rejected: the list can't show a steal after the fact (the key has one action), so the moment of the steal is the only place to say it.
- *Ask before every steal, lock or not* (a modal confirm). Rejected for the unlocked case: r04 rule 21 prefers undo to confirmation, and a confirm in Map mode would cost a click per pad. Kept for the locked case only, and in the bar, not a dialog (design language rule 1).
- *Rows per control rather than per target.* Rejected: Learn and Clear act on targets, the five pads and two faders need rows when they have no control, and "one target, two controls" is visible in one row. Pressing a control still finds its row (the last-input line).
- *The list as a Settings card* (design C). Not picked (★4): Settings is one long page, and the list wants to sit beside Perform while you press pads. The component is the same, so the owner can move it.
- *Map mode as Learn all for cells* (a fixed queue, no clicks). Rejected: you can't skip, restart at a cell or switch to the pads without cancelling; clicking a target is the restart.
- *Undo through `:history/undo` when the top of the stack is the learn.* Rejected (§7.4).
- *Read the last input from the router's event log* (`router.clj:121-132`). Rejected: it copies a vector per event once full, at CC rates.

**Later work, not this plan:** a second control per vibe pad or fader (★5, Tier 2); bindings per machine or a controller profile, and Copy controls from another show (★6); Escape while a learn waits (dark-means-dark); saving MIDI and OSC setup across restarts (06 §5 feature 3, IN-4); LED and TouchOSC feedback and templates (A4, C3, IN-7); the MIDI CC modulator's channel (IN-3, 05 F19, overview Q11); MIDI keys that name their device and gamepad keys that don't hang on the slot (IN-10's second half: the key's shape changes, Tier 2); effect parameters that follow a control through a MIDI CC or OSC modulator, which the list could show once IN-3 settles what their channel means; Stop and BLACKOUT as learnable targets (after dark-means-dark); `[:triggers :definitions]`, which nothing writes (`state/domains.clj:100-103`).

**Replace or refactor (rule 12): refactor in place.** The learn system (`events/handlers/input.clj`, `input/learn.clj`) is sound (06 §4 "What works well") and has many callers; each phase extends it. `binding-label` and `fader-label` stay as thin calls into the NEW labels, so their callers (`vibe_pads.clj:142`, `vibe_controls.clj:44`, `:126`, `zone_map_pads.clj:87`, `pattern_pads.clj:53`) don't change. The trigger editor stays as the one cell's Controls window. Nothing is deleted.

**Kept from 06 §4:** one attempt with its ids and its 30-s end; a learn's press never fires the old binding; fader learn needs real travel; releases follow their press; every binding edit is undoable and named; bindings follow a moved cue and go with a cleared one; the keyboard policy; the LEARN badge on its target (made readable).

## 10. Lanes, merge order, and where this meets the other plans

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| A | `controls-map/p1` | `input.clj` (`begin-learn`, the capture's `:last`, undo/clear), `learn_bar.clj`, `root.clj` mount | p1's | — |
| B | `controls-map/p2` | `input/controls.clj`, `input/monitor.clj`, `views/dialogs/controls.clj`, the new subs; then `press-captured`'s `:mode` | p2's | A (both edit `press-captured`) |
| C | `controls-map/p3` | Map mode in `input.clj`, the pads' and cells' Map-mode clicks | p3's | B |
| D | `controls-map/p4` | strings only | p4's | C, and audition's editor-footer phase (both edit `cue_chain_editor.clj:433-447`) |
| E | `controls-map/p5` | `show_lock.clj`, the question | `01-contract.md` | A, with the owner's yes on ★3 |

B's pure half (`input/controls.clj`, `input/monitor.clj`, the window without the semantics change) can start beside A. One owner integrates and runs the full unit and UI suites once.

**honest-status.** Its band owns the strip under the toolbar. Interface: this plan exports `subs/learn-status` (§7.6) and the component `learn-bar/learn-bar`, which carries its own text and buttons. When the band exists, it mounts `learn-bar/learn-bar` as its LEARNING line whenever `learn-status` is non-nil, beside its other states and never instead of them (a learn changes what every press does, BLACKOUT or not). Until then `views/root.clj` mounts it under the toolbar. Device status ("APC40 gone", "MIDI off") is honest-status's; the window's "can't fire now" warnings read only the switches in state.

**dark-means-dark.** It owns Escape. What this plan needs: while Map mode is on (`input/map-mode?`, NEW), an Escape press leaves it, its armed learn with it (`:input/map-mode-off`); otherwise, while a learn waits (any owner but `:settings`), it ends the learn (`:input/cancel-learn` with the attempt's ids, as `views/key_triggers.clj:57-58` does today); in both cases it does nothing else (overview Q4 ★). The bar's Cancel and Done read "Cancel · Esc" and "Done · Esc" only once that rule is in master; before, they never mention Escape.

**audition.** Map mode changes a cell's single click only while Map mode is on; audition's click and double-click rules apply otherwise, and Map mode leaves a double-click to them. Audition's ★ answer makes a press act at once and ⇧-click open a cell's editor; inside Map mode ⇧-click adds a second control instead, so the Map bar says "⇧-click: add a control" while it is up, and ⇧-click opens editors again when Map mode ends. p4's rename of "⚡ Triggers…" touches the editors' footers that audition also edits.

**safe-by-default.** No overlap.
