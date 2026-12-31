# Play the grid from the keyboard

**Status:** Proposed (2026-12-30)   **Last verified against:** 475e97221
**Depends on:** none   **Supersedes:** none   **Related findings:** 2026-12-30-beyond-tutorials A5, A6, A7, A9 (card V7); ux-review LV-11; cljfx-review C1-4

Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `resources/`. Everything here was read, not run. The rows each phase must meet are in [01-contract.md](01-contract.md).

## Start here

Nothing is built. **Next is** the owner's answers below; P1 needs none of them.

| Phase | What you get | Count before → after |
|---|---|---|
| **P1. While held, for every cue** | The toolbar's Trigger gains **While held** | A row of eight: 25 to 32 → 2 |
| **P2. A key on every cell** | On the Grid tab, 1–8, Q–I, A–K and Z–, play rows A to D. Each cell shows its key | Eight keys: 24 → 0. **Card V7: about 35 → 2** (with P1) |
| **P3. One look** | A button above the grid: a press swaps the look, wherever both cues are | A change: 2 → 1, after 1 to switch it on |
| **P4. Back** | A button and the 0 key: the look the last press replaced comes back. Again: the other one | can't → 1 |

Each phase lands alone, in this order. Tier 2, for P3's saved field and because P2 and P4 add ways to start light. None touches the safety stage: a key plays the cue a click plays, through the same targets, zones and limits.

**Proof:** walk card V7. Its second try should take **2 inputs to set up** (Trigger, While held), then 4 presses for the bar.

### Questions for the owner

**PG1. Do the keys play cues from the start?** With the Grid tab in front and lasers streaming, leaning on the keyboard would light a cue. Blocks P2.
- ★ A. Yes, on the Grid tab of the main window only. Nothing to set up. **Settings → Keyboard** switches them off, along with learned keys.
- B. Off, until you press a **Keys** button above the grid. Safer around a live rig, one more press each session, and new users won't know the keys exist.

**PG2. R is Retrigger today, and it is also the fourth key of row B.** Blocks P2.
- ★ A. Retrigger moves to **Shift+R**, on every tab. Each key keeps one meaning. You relearn one shortcut.
- B. R stays Retrigger, and cell B4 has no key. There is a hole in the middle of the row.
- C. R plays B4 on the Grid tab and retriggers on the others. The same key does two things.

**PG3. After BLACKOUT, may one of these keys bring the light back?** Today the next cue you start ends BLACKOUT and brings back what was held, by a click or a learned key. P2 makes 32 more keys do that. Blocks P2.
- ★ A. Yes, like a click. You can go dark on the break and hit the drop from the keyboard. A slip after a panic Escape relights the room; E-STOP is the one that stays dark.
- B. No. During BLACKOUT the cells' keys do nothing until you click a cue, press Space or use a learned control. Safer after a panic, but you can't come back in from the keys.

**PG4. Is One look on in a new show?** Blocks P3.
- ★ A. Off. Cues layer as they do now, and one click changes it. It is saved with the show.
- B. On. Swapping looks works at once, but anyone building a picture from two cues must find the switch.

**PG5. One look is on, Trigger is While held, a look is playing, and you hold another key. What happens when you let go?** Blocks P3.
- ★ A. Dark. You chose this for One at a time columns (`2026-12-15-one-at-a-time`, Q3).
- B. The look before comes back, as with BEYOND's Flash-Solo. Good for stabs over a base look. It reverses Q3, for columns too, so that the two agree. It needs P4's memory, so P4 would go before P3.

Reply "all ★", or name the ids you'd change.

## 1. Current behaviour (file:line)

### What the report got wrong
The gap is real for all four jobs. Three counts are too high, and one route was missed:
- **V7 is about 35, not 56.** The Controls window remembers **While held (momentary)** from cell to cell: opening it merges into its last fields (`events/handlers/ui.clj:40`), and an unbound cell takes that choice (`input/learn_attempt.clj` `cell-behavior`). So the first cue costs 6 (right-click, Configure Controls…, Behavior, While held, Learn Control…, the key), and the other seven cost 4 each. This is by accident: cljfx-review C1-4 recommends removing it, and V7 is then 7 a cue, or 56.
- **A5 can be 3 a cue, not 4.** The cue editor isn't modal and Alt-click on the next cell reuses it (`events/handlers/cue_chain.clj:39`), so only the last needs Close: 25 for a row, if the window isn't over the cells.
- **A6: Space, then the new cue, always swaps in 2,** however many cues are up and in any column. A start while stopped lets go of everything held (`animation/cue_timing.clj` `activate-cue`). There is a dark gap.
- **A9: a learned cell does name its key,** but only in its right-click menu's Clear item (`views/components/trigger_bank.clj:94`).

### A5, while held
- `ex/trigger-mode` (`state/extractors.clj:65`) lets the show's mode, `[:config :cue :trigger-mode]`, override each cue's. Its readers already treat `:held` from the show as they do a cue's own: `trigger-key` and `pad-press` (`events/handlers/grid.clj:34`, `:69`) and `as-held` (`events/handlers/triggers.clj:125`). The setter takes any id (`events/handlers/timing.clj:324`).
- Only the toolbar's list lacks it (`views/toolbar.clj:31`), so the cue editor's tooltip promises what isn't there (`views/dialogs/common.clj:89`).
- A press that slips a few pixels starts a drag (`views/components/drag_drop_cell.clj` `make-drag-detected-handler`). Let go over the next cell, it moves the cue.

### A9, keys
- The scene filter `handle-key!` (`views/key_triggers.clj:35`) asks `bindings/bound?` and `keyboard/decide` (`input/keyboard.clj:41`), then sends the press through the router and mapper to `triggers/handle-input` (`events/handlers/triggers.clj:157`).
- `bindings/configured-action` (`triggers/bindings.clj:27`) knows only learned keys. A new show has none (`state/domains.clj:256`).
- The main window's bare keys are Space, Delete, R, F11 and Escape (`views/components/title_bar.clj` menus). Ctrl, Cmd and Alt presses never become triggers. Shift is ignored (`decide`).
- The grid is 8 wide and shows 4 rows without scrolling (`views/components/grid_tab.clj:24`): 32 cells, and the default show has 32 cues.

### A6 and A7, one look and back
- `press-cue` (`timeline/playback.clj:106`) lets go of the pressed cue's `column-mates` (`:100`), if its column is one at a time. Nothing covers the whole grid.
- What a press lets go of is forgotten.

### BEYOND
Each cell shows a letter in its corner, laid out like the keyboard, with Shift reaching a second set (`4s08c5LwmFk 3:36`). Flash, Flash-Solo, One Cue, Multi Cue, Back and Swap stand in one toolbar row (same picture). We don't need its Shift set: our 32 cells fit the bare keys.

## 2. Root cause

The engine can already hold any cue and swap within a column. What is missing is an entry in one list, a default for keys nobody has learned, a wider rule for what a press replaces, and a memory of it.

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `ex/trigger-mode` and its three readers (§1) | P1 changes none of them |
| `handle-key!`, `decide`, the router, `handle-input` and its activations | P2's keys travel the same road, so release, key repeat, focus loss and the 60 s hold limit need nothing new |
| `grid/key-at` (`state/grid.clj:104`) | a cell's cue from its place |
| the `indicators` row (`views/components/grid_cell.clj:99`) | holds the key's letter |
| `column-mates`, `cue-timing/let-go` (`animation/cue_timing.clj`) | P3 widens the first; P4 records what the second removed |
| `:header-extra` of the Grid tab (`views/tabs/grid.clj:26`) | the place for P3's and P4's buttons |

No new namespace.

## 4. Changes per namespace

**P1**
- `views.toolbar`: `{:id :held :name "While held"}` in `trigger-mode-options` (`:31`), and a tooltip that says what each entry does and that it overrides the cues' own.
- `views.components.grid-cell`: while the show's mode is `:held`, a cue cell starts no drag. Files can still be dropped on it. A cue that is While held by itself drags as today.
- README's grid section says it.

**P2**
- `input.keyboard`: **NEW** `cell-slot [key-id]` → `[col row]` or nil, and **NEW** `cell-key-text [slot]` → "Q" or nil, both from one private table. `builtin-shortcut` loses `:r`, since a bare R is no longer built in.
- `views.key-triggers`: `wrap-scene [scene window-keys grid-keys?]`. Callers: `views/root.clj:187` (true), `views/dialogs/common.clj:184` (false), `test/laser_show/ui_test/key_filter_test.clj:22` (false). With `grid-keys?`, the Grid tab in front and Shift up, `handle-key!` adds `:slot` to the event it builds, so `bound?` and the handler see the same thing.
- `triggers.bindings/configured-action`: the learned entry, else, for an event with a `:slot`, `{:type :trigger-cue :target key}` when the cue there has content. A learned key always wins.
- `views.components.title-bar`: Retrigger's accelerator becomes `[:shift :r]`. `views/toolbar.clj:26`'s tooltip follows.
- `subs.input`: **NEW** `cell-key-text [context col row]`: nil when keyboard controls are off, or that key is learned for anything.
- `views.components.grid-cell/indicators`: the letter, first in the row, on cells with a cue. `css.grid-cells`: **NEW** `.grid-cell-key`, 12 px bold, from a theme colour. Look at a gallery picture for the letter over a cue's drawing.
- `views.components.keyboard-settings` (the card's words), README `:184-186`.

**P3**
- `state.domains`: `[:config :cue]`'s default gains `:one-look? false`. `resources/default-show` is exported again (`default-show-round-trips-test` compares it).
- `state.extractors`: **NEW** `one-look? [state]`, `true?` of it, so a bad saved value is off.
- `timeline.playback`: `column-mates` becomes `mates`: with One look on, every other cue key in `:active-cues`; else as now.
- `events.handlers.grid`: **NEW** `:grid/set-one-look {:on? bool}`.
- `views.tabs.grid`: a **One look** toggle button, `:id "one-look"`, beside Browser, not focus-traversable.

**P4**
- `state.domains`: **NEW** `[:playback :replaced]`, nil, or `{:gone #{key} :came #{key}}`.
- `timeline.playback`: `press-cue` records it, and **NEW** `swap-back [state opts]` uses it (rules in §7).
- `events.handlers.grid`: **NEW** `:grid/back`.
- `views.tabs.grid`: a **Back** button, `:id "grid-back"`, off when there is nothing to bring back. `title-bar`: Transport → **Back to Last Look**, accelerator `[:digit0]`.
- Why 0: it is beside the cell keys. Backspace is the Mac's delete key, so someone clearing a cell would swap the look instead. Enter also ends typing in the BPM box.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:config :cue :trigger-mode] :held` (new value) | document | `:timing/set-global-trigger-mode` | unsaved yes, undo no, as today (`prefs-config-keys`, `state/history.clj:28`) |
| `:slot` on a key's input event **NEW** | the event only | `handle-key!` | – |
| `[:config :cue :one-look?]` **NEW** | document | `:grid/set-one-look`; New and Open | unsaved yes, undo no |
| `[:playback :replaced]` **NEW** | session | `press-cue`, `:grid/back` | no. New and Open clear it with the rest of `:playback` (`state/persistent.clj` `reset-session`) |

No thread, device or per-frame work changes. A press adds one pass over `:active-cues` on the event thread.

## 6. Events and effects

| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:timing/set-global-trigger-mode` | yes | `views/toolbar.clj` `trigger-mode-selector` | yes |
| `:trigger/input` | yes | `input/mapper.clj` `process-input-event!` | yes; its event may carry `:slot` |
| `:grid/trigger-key`, `:grid/activate-key`, `:grid/release-key` | yes | `triggers.clj` `action-event`, `momentary-event` | unchanged |
| `:grid/set-one-look` | **NEW** | the One look button | yes |
| `:grid/back` | **NEW** | the Back button, Transport's item | yes |

No new effects.

**The dark controls and the lock:**
- **E-STOP:** a key, a swap or Back only queues its cue, dark, as a click does (`ex/start-opts`).
- **BLACKOUT:** any of them is a start and ends it (PG3).
- **SHOW LOCK** refuses none of them. One look goes with the toolbar's Trigger, which the lock also allows: both say how a press plays and change no cue. A column's One at a time stays refused, as you decided.

## 7. Data examples and invariants

Key ids are JavaFX's names, which follow the letter printed on the key:

| Row | Keys, columns 1 to 8 |
|---|---|
| A | `:digit1` … `:digit8` |
| B | `:q :w :e :r :t :y :u :i` |
| C | `:a :s :d :f :g :h :j :k` |
| D | `:z :x :c :v :b :n :m :comma` |

**What Back remembers.** After a press, `gone` is the grid cues that were on before it and aren't now. It leaves out cues a key or pad was holding, and vibe shots (intents with `:decay-beats`). If anything is left, `:replaced` becomes `{:gone gone :came #{pressed}}`; otherwise it stays. This covers One look, a column, and a start after Space. Back lets go of `:came`, starts those of `:gone` that still have content and aren't on, and swaps the two sets.

**Invariants:**
1. A learned key does only what it was learned for, on its cell or any other.
2. A cell's key does exactly what a click on the cell does in Toggle and Retrigger, and what holding its pad does in While held.
3. No cell key acts in a text box, another tab, another window, with keyboard controls off, or while a learn waits (the learn takes it).
4. With One look on, right after a press that starts a cue, it is the only grid cue on. Shows, a cue the file browser plays, and timecode carry on.
5. Vibe keys keep their own rules, and a grid press stops a vibe's cue (`2026-12-15-one-at-a-time`, Q2). With One look, that includes the bed.
6. Switching One look on or off starts and stops nothing.
7. Back only starts cues that a press replaced.

## 8. Tests

Existing tests get rows first. No test repeats the lists of labels.

- **P1**
  - `events.handlers.grid-trigger-test/held-cue-follows-the-shows-trigger-mode-test`: a row for `:held` over a Toggle cue. The engine passes it already; it pins what the list now offers.
  - `ui-test.grid-test/held-cue-plays-while-the-pad-is-held-test`: pick While held in `#trigger-mode-selector`; a Toggle cue plays from press to release, and a drag from its pad starts nothing. Red today on both.
- **P2**
  - `events.handlers.triggers-test/bound-agrees-with-handle-input-test`: rows with a `:slot` (a cue, an empty cell, a learned key on that slot).
  - `ui-test.keyboard-trigger-test/unbound-key-passes-through-test`: Q plays B1 on the Grid tab, and does nothing on Effects. Shift+R retriggers, and plays nothing.
  - `ui-test.keyboard-trigger-test/bound-key-works-in-the-timeline-window-test`: a cell's key in that window plays nothing.
  - `ui-test.keyboard-trigger-test/text-field-focus-blocks-triggers-test` drops its `bind!`: 1 is now A1's key.
  - `subs.input-test/cell-trigger-index-is-shared-by-both-grids-test` stays green. **NEW** `subs.input-test/cell-key-text-test`: shown, learned elsewhere, keyboard off.
  - `input.keyboard-test/builtin-shortcut-test` loses R. Tests that press an unlearned letter on the Grid tab are checked for a cue that now plays.
  - `plans/2026-11-25-manual-checks.md` H10: the same two checks with a cell's own key.
- **P3**
  - `timeline.playback-test/press-cue-lets-go-of-its-column-test`: rows for One look (other columns, held under BLACKOUT, a vibe's cue).
  - `timeline.playback-test/press-cue-never-touches-a-show-test`: One look on.
  - `events.trigger-walk-test/trigger-layer-invariants-hold-test`: the walk flips One look, and I-5 becomes "alone in its column, or on the grid". The integrator sweeps 200 seeds.
  - `events.show-lock-test/locked-allows-performance-events-test`: a row each for `:grid/set-one-look` and, in P4, `:grid/back`.
  - `state.persistent-test/a-filled-show-round-trips-test` and `services.open-sweep-test`'s bad columns: the new field.
  - `ui-test.grid-test/one-at-a-time-column-swaps-on-click-test`: the button, then two cues in different columns.
- **P4**
  - **NEW** `timeline.playback-test/swap-back-test`: the contract's rows as a table.
  - `events.dark-contract-test/r08-start-during-estop-test` and `r20-start-after-blackout-test`: a row each for Back.
  - `ui-test.grid-test/one-at-a-time-column-swaps-on-click-test`: 0 brings the first look back.

**Pin:** `events.one-at-a-time-test/o13-a-plain-column-layers-test` already holds the behaviour kept when One look is off. It stays, so no new pin is needed.

## 9. Out of scope / alternatives considered

- **Neighbours:** saving a combination is `2026-12-30-keep-whats-playing`. On-screen sliders are `2026-12-30-live-sliders`. All of us may want the Grid tab's header; One look and Back go left of Browser. A fade between cues: the owner chose a cut.
- **`timeline-panel/integration`** changes none of these files but README and `events/handlers/ui.clj`, away from the lines used here.
- **Left out:** keys for rows E and below, for effect cells and for other tabs; learning Back on a pad; more than one step back; N cues at a time.
- **Other keyboards:** the letter on the cell is the letter on the key. On a German keyboard Y and Z trade places. Whether a French number row gives 1 to 8 without Shift is *unverified*.
- **Learned keys put in the default show instead of P2's rule:** rejected. No code, but no key for a new cue, an opened example or an older show, and a moved cue would take its key along, so the letters would stop matching the keyboard.
- **A letter key bound on every tab:** rejected. You can't see what you'd play.
- **One look as eight ticked columns:** rejected. It still allows eight cues at once.
- **Replace or refactor (rule 12):** refactor in place.

## 10. Lanes and merge order

One agent, one phase after another: P2 to P4 share `grid_cell.clj`, `playback.clj` and the Grid tab's header.
