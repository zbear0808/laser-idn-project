# Cue grid addressing: stable cue ids, the grid a layout over them

**Status:** In progress: P0, P1 (+P1t) and P2 built on `alpha/integration3` (`c0e7314d`, `8c911a39`) and merged with origin/master there, not landed; P3 **Dropped** (reverted, `f0677105`: the owner chose the grid that grows by itself, `9aab582f`; the size comes from the layout through `extractors/cue-grid-size`)   **Last verified against:** the `alpha/integration3` merge of origin/master (2026-12-17; the plan's citations are 2779e7f0's)
**Depends on:** 2026-12-12-halve-review/H-1 (P1's timeline steps only), 2026-12-03-dark-means-dark (merge order only)   **Supersedes:** none   **Related findings:** alpha-readiness 04 F7, 05 #13; ux-review 02 BL-1, BL-10, F1, Q15; alpha-readiness 03 A1 (format versions)

Tier 2: it changes saved files (`content.edn`'s `[:chains :cue-chains]` and `[:chains :effect-chains]`, `project-metadata.edn`'s `[:grid]`, `[:config :vibes]` and `[:config :input :trigger-map]`, and a show's recorded items).

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. **Later the same day, G3 changed to (b)-like: the grid grows by itself** (`plans/2026-12-13-cue-browser/00-plan.md` P1, on master first): an empty row always at the bottom, 8 columns, 4 to 26 rows, no saved size. So P3's `:grid/set-size`, its control (`grid-size-rows`) and `[:grid :size]` don't land: when this plan merges master, the size comes from the layout's last placed row (`extractors/cue-grid-size` over `[:grid :cues]`' slots), and P3 is deleted. Halve review H-1 is not answered: the Shows stack stays, so P1t runs.

P0, P1 and P2 are built on `alpha/integration3` and merged with origin/master there: master's auto-growing grid (8 columns, 4 to 26 rows), held cues, cue and effect files, the examples (converted to ids), E-STOP and target steps all address cues by id; P3's size control is reverted and `[:grid :size]` is gone. **Next is** landing `alpha/integration3` (it also carries file-format-versions P4 and P5, whose safety-stage change needs its review first); then delete this plan (rule 11). The contract (`01-contract.md`) has the saved-file and binding examples, before and after.

**Why now** (history: the owner dropped format versions on 2026-12-18, so no `[col row]` reader is ever kept either way). The owner had decided that from the alpha on, each saved file carries a format version, and a change keeps a reader for the version before it (brief-plans, 2026-12-13). The file-format-versions plan's Q1 ★ (A) starts that rule at the alpha's first tag, so format 1 can still change freely until then (`plans/2026-12-13-file-format-versions/00-plan.md:198`). **P1 and P2 must land before the alpha is tagged.** Then format 1 is born with cue ids, and no `[col row]` reader is ever needed. If they land after the tag, that plan has to keep a `[col row]` reader for good. If the owner picks that plan's Q1 (B) instead, the rule starts when its P1 merges, and this plan's P1 and P2 should land before that. That edge belongs in that plan, so it isn't stored here.

Confirmed at HEAD (2779e7f0): 04 F7's lines (`domains.clj:17-18`, `:122`, `:233`); nothing writes `[:grid :size]` except the undo restore (`state/history.clj:317`); nothing reads `[:config :grid]` (`domains.clj:233`, grep). Vibes, bindings, recorded clips and the play keys all name `[col row]` (§1). The add-on API, LSPS, IDN, DJ Link and rekordbox never see a cell (grep of `output/`, `idn/`, `backend/`, `djlink/`, `rekordbox/` and `docs/OUTPUT_DRIVERS.md`: no hits).

### Questions for the owner (rule 13)

**G1. How a cue is addressed in a saved show and in a binding.** Today each cue *is* its grid position: the show file stores "the cue at column 3, row B". A MIDI pad, a vibe's HIT pool and a recorded clip all point at that position. Moving a cue makes `vibes/refs.clj` find and rewrite every pointer. Whatever we pick is what alpha users' files are made of.
- **(A) Pages in the position, `[page col row]`.** Every key gets a third number. A MIDI binding becomes `:target [0 2 1]`, and a saved show's cells become `{[0 2 1] cue}`. Cost (grep estimate): about 66 src and 155 test files, each changed mechanically. `refs.clj` (244 lines) stays, and so does every rewrite on a move, now across pages too. Pages are ready to build. Resizing, swapping and a cue library are still rewrites.
- **★ (B) Each cue gets a stable id, and the grid is a layout of where each id sits.** The file stores `{#uuid … cue}` plus `{[col row] #uuid …}`. A MIDI binding becomes `:target [:cue #uuid …]`, the same shape as a Shows binding's `[:show #uuid …]` (`timeline/shows.clj:13-16`). Moving, swapping, resizing, pages and a library only edit the layout. Nothing that points at a cue has to change. Cost: about 54 src files and about 100 test files. Clicks and keys in the views still name a position, so the views and the 314 `:col :row` event maps in tests stay as they are. `refs.clj` loses its move rewrites (`move-cue`, `move-fx`, `move-trigger-targets`: about 80 lines with their helpers, and three tests). Why ★: it's the only option that never needs a second format change for pages, a bigger grid, Duplicate or swap-on-drop. It also matches how the Shows library already works (`{uuid show}`, `domains.clj:369`).
- **(C) Let the grid grow, and keep `[col row]`.** Add a rows and columns setting (8×8, 8×16 …). Saved shows and bindings stay as they are. Cost: about 5 src and 4 test files. This gives an alpha user more than 32 cues. Pages or a library later need (A) or (B), plus a reader for every alpha file.
- **(D) Decide after the alpha.** Costs nothing now. Later, (A) or (B) cost the same as today plus a format-1 reader for `[col row]` files, kept for good.
- Blocks: P1–P3.

**G2. Does the Effects grid change too?** The Effects grid is the same 8×4, keyed the same way. Vibes' FX sets, effect-key bindings and a show's recorded FX items all name its cells.
- **★ (a) Yes, in this plan (P2).** One rule for both grids: `refs.clj` already treats them alike. One side effect: point effects in two or more lit effect cells would combine in reading order (row, then column), which is the order zone effects already use (`services/frame_service.clj:68`). Today they combine in map order (`frame_service.clj:48-58`, BL-10). So the picture changes when two non-commuting effects are on together. Cost: P2, about 20 src files.
- (b) No. Effect cells keep `[col row]`, so the two grids follow different rules, and effect cells can never page or resize.
- Blocks: P2.

**G3. What does the alpha ship for "more than 32 cues"?**
- **★ (a) A resizable grid (P3): columns and rows set per show, up to 16×16. Pages stay for later.** Cost: one small phase on top of (B). The layout already allows any size. Shrinking is refused while a cue sits outside the new size. A Launchpad user binds pads to cues as today.
- (b) Pages in this plan. That needs one more decision first: does a pad play "this cue", or "slot 3 on whichever page is showing"? The second is how BEYOND and Ableton behave, and it needs a new binding type. Cost: L, plus the question.
- (c) Keep 8×4 and list it as a known issue in the alpha notes. Cost: none.
- Blocks: P3.

Reply all ★, or name the ids you'd change.

## 1. Current behaviour (file:line)

**The grid.**
- The grid's size is `[:grid :size]`, which defaults to `[8 4]` (`state/domains.clj:17-18`, `:122-123`).
- The cue grid's selection is `[:grid :selected-cell]` `[col row]` (`:120-121`). The Effects grid's is `[:effects :selected-cell]` (`events/handlers/effects.clj:22`).
- Each column's default target is `[:grid :column-targets] {col target}` (`:124-125`). It's positional: a cue moved to another column follows that column.
- `[:config :grid] {:cols :rows}` (`:233-234`) is never read.
- The view draws `(range cols) × (range rows)` from `subs/grid-size` (`subs.clj:47-48`, `views/components/grid_tab.clj:66-81`). Each cell gets `:col :row` (`grid_tab.clj:58-64`).

**What is saved, keyed by position.**
- The cues are `[:chains :cue-chains] {[col row] cue}`, and the effect cells are `[:chains :effect-chains] {[col row] {:items :active?}}` (`domains.clj:358-369`). Both are saved in `content.edn` (`domains.clj:479-481`).
- The `[:grid]` row saves only `:size` and `:column-targets` (`domains.clj:473-474`).
- The reader refuses any key that isn't `[int int]` (`state/persistent.clj:62-77`, `:98-117`).
- The default show ships `{[0 0] … [1 0] …}` (`resources/default-show/content.edn`).

**Bindings** (`[:config :input :trigger-map]`, `domains.clj:255`).
- A binding maps the key `{:source :channel :note}` or `{:source :id}` (`triggers/bindings.clj:10-23`) to the action `{:type :trigger-cue|:trigger-effect :target [col row] :behavior}`. Learn writes the action (`input/learn_attempt.clj:60-64`), and so does the trigger editor (`views/dialogs/cell_trigger_editor.clj:17`).
- A press becomes `:grid/trigger-cell {:col :row}` or `:effects/toggle-cell` (`events/handlers/triggers.clj:12-29`, `:76-84`).
- The OSC defaults map an address to a note, never to a cell (`input/osc.clj:10-55`). So OSC goes through the same trigger map.

**Vibes** (`[:config :vibes :library]`, `domains.clj:263-272`, saved).
- A vibe names cue cells at `[:hit :cells]`, `[:accent :cells]`, `[:flash :cue]` and `[:bed]`, and effect cells at `[:fx]` and `[:flash :fx]` (`vibes/refs.clj:57-65`, `:121-124`).
- "Make vibes from rows" reads `[:grid :size]` (`vibes/library.clj:368-380`, `events/handlers/vibes.clj:181`).
- The session's vibe runtime keeps `:voices {role {:cell :run}}`, `:fx-on`, `:bags` and `:duck` by cell (`vibes/refs.clj:66-76`).

**Play keys.**
- `[:playback :active-cues]` is keyed by `[col row]` or `[:show uuid]` (`domains.clj:28-40`). So are `:chase-sources` (`:45-46`) and the show clock's reports (`animation/show_time.clj:302-326`).
- `timeline/shows.clj:23-26` (`grid-cell?`), `:44-49` (`cue-path`) and `:82-98` (`key-order`: grid cells first) tell the two key shapes apart.
- `playback/start-cue` takes `col row` (`timeline/playback.clj:77-83`).
- The draw order is the intent map's order (`show_time.clj:523-557`). It keeps insertion order for up to 8 intents (an array map). *Read*: not checked against a run.

**Shows and the timeline reference cells in four places** (this is why H-1 matters here):
- A recorded clip's `:recorded {:cell [col row]}`, the cue it came from (`timeline/recording.clj:970`). It's read by the audience check (`subs.clj:260`).
- A show's FX item's `:fx/cell` (`timeline/replay.clj:147`, `:466-467`). A live effect cell with the same address hides it (`replay.clj:262-273`).
- A grid cell can hold a timeline cue that follows timecode, chased under its `[col row]` key (`timeline/shows.clj:110-119`).
- New Show from Cue copies a cell's cue once (`events/handlers/shows.clj:81`).
- The recorded test resources hold these keys (`test-resources/recorded-shows/recorded-show.edn`, `replay-show.edn`: 4 `:cell` and 3 `:fx/cell` each).

**Moves and clears rewrite every reference.**
- `:grid/move-cell` moves the content. It then rewrites the trigger map (`refs/move-trigger-targets`), the vibes and runtime (`refs/move-cue`), `:active-cell` and `:active-cues` (`events/handlers/grid.clj:66-86`).
- `:grid/clear-cell` removes them (`grid.clj:107-114`).
- The Effects grid does the same (`events/handlers/effects.clj:27-60`) through `refs/move-fx`, `remove-fx` and `restore-fx` (`vibes/refs.clj:116-220`).
- Moving onto a filled cell overwrites it. Bindings to the target cell then play the moved-in cue (`refs.clj:222-233` rewrites only from→to).

**Editors address a cell.**
- The cue editor's UI state is `{:open? :col :row}` (`events/handlers/cue_chain.clj:26-40`).
- A chain edit's `:entity-key` is `[col row]` (`views/dialogs/cue_chain_editor.clj:47`, `:240`, `:258`; `effect_chain_editor.clj:32`, `:89`). `animation/chain_paths.clj:6-26` turns it into `[:chains domain entity-key]`.
- `chain_paths.clj:37-47` accepts a cue-zone-pattern key that is `[nat nat]` or a show key.

**Labels.**
- "A1" comes from the position (`common/util.clj:240-250`, `cell-label` and `cell-name`, 17 src files).
- So do binding names (`events/handlers/input.clj:329-334`), the group "used by" lists (`routing/refs.clj:206-224`, `events/handlers/zone_groups.clj:86`, `:126`) and the step grid's title (`views/dialogs/step_grid_editor.clj:18-27`).

## 2. Root cause

A cue's identity and its place on screen are the same value. Everything that wants to *name* a cue (a pad, a vibe, a recorded clip, an editor, a play key) stores the place. So every change of place needs `vibes/refs.clj` to find and rewrite the names, both saved and session. That rewrite grows with each new feature that names a cue. It also makes pages, a bigger grid, swap-on-drop and Duplicate format changes rather than layout edits. The Shows library already separates the two: `{uuid show}` and the play key `[:show id]` (`timeline/shows.clj:1-20`).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `timeline/shows.clj:13-31` `play-key`, `play-key?`, `key-show-id` | The model for the NEW `cue-key` and `fx-key` (`[:cue id]`, `[:fx id]`) |
| `timeline/shows.clj:44-49` `cue-path`, `:82-98` `key-order` | Extended: `[:cue id]` → `[:chains :cue-chains id]`. In `key-order`, cue keys rank first, sorted by their slot's `[col row]` (today's order), so reports keep their order |
| `animation/chain_paths.clj:6-26` `chain-config` | Unchanged in shape: `:entity-key` becomes the id, so `[:chains domain id]` works as is |
| `vibes/refs.clj:78-95`, `:136-164`, `:235-244` (`remove-cue`, `remove-fx`, `remove-trigger-targets`) | Kept: deleting a cue still drops every reference. They compare by equality, so ids work unchanged |
| `vibes/refs.clj:166-220` (`fx-owners`, `restore-fx`) | Kept, over effect ids: undo still hands a switched cell back to its owner |
| `state/domains.clj:467-482` `document-paths` | The `[:grid]` row's `:keys` and `:document` gain `:cues` and `:effects` (the layouts). They're saved and undone with the chains in one snapshot |
| `state/persistent.clj:62-77` `check-grid!` | Rewritten: keys are uuids, every layout id exists, and every cue is placed once |
| `common/util.clj:240-250` `cell-label` | Kept: labels come from the cue's slot through the layout |
| `chains/fresh-ids` (used at `events/handlers/grid.clj:102`) | Paste keeps fresh item ids. A pasted cue also gets a fresh cue id |
| `dev/laser_show/default_show.clj:24` `export!` | Re-exports `resources/default-show/` in P1 |

NEW `laser-show.state.grid` (pure; requires no `state.core`, so the pure dirs may use it). It's justified because the slot↔id mapping is needed by handlers, subs, vibes and the show clock alike. It belongs in no existing namespace: `shows.clj` is the Shows library and might go with H-1, and `extractors.clj` holds only reads.

## 4. Changes per namespace

**P1, the cue grid:**
- `laser-show.state.grid` (NEW):
  - `cue-key [id]`, `cue-key? [k]`, `key-id [k]`
  - `id-at [state grid slot]`, where `grid` is `:cues` or `:effects`
  - `slot-of [state grid id]`
  - `place [state grid slot id]`
  - `move [state grid from to]`: a move onto a filled slot deletes the cue there, through `refs/remove-cue`
  - `delete [state grid slot]`
  - `new-cue [state grid slot]`: returns `[state id]` and places an empty cue
  - `reading-order [state grid]`: ids by `[row col]`
  - `prune-empty [layout chains]`: drops a cue with no items and no name, with its slot
- `state/domains.clj:117-125`: `grid` gains `:cues {:default {}}`, the layout `{[col row] uuid}`. `:selected-cell` stays a slot (UI). Delete `[:config :grid]` (`:233-234`).
- `state/domains.clj:358-369`: `:cue-chains` becomes `{uuid cue}`. Its docs are updated.
- `state/domains.clj:473-474`: the `[:grid]` row gains `:cues` in `:keys` and `:document`.
- `state/persistent.clj:62-117`: `check-grid!` checks uuid keys and the layout (contract §2), and `prune-empty` runs in the writer. The history document projection (`state/history.clj:310-320`) prunes too, so opening an editor on an empty slot isn't an edit.
- `timeline/playback.clj:77-90`: `start-cue [state k opts]`, which takes a play key.
- `timeline/shows.clj`: `grid-cell?` (`:23-26`) is replaced by `state.grid/cue-key?`; extend `cue-path` (`:44-49`) and `key-order` (`:82-98`).
- `events/handlers/grid.clj:18-137`: each handler resolves `:col :row` to an id through `id-at`. `move-cell` becomes `grid/move`, deleting the `refs/move-*` and `active-cues` rewrites (`:66-86`). `clear-cell` becomes `grid/delete` plus `refs/remove-cue` and `remove-trigger-targets` on the key. `paste-cell` places a new id.
- `events/handlers/triggers.clj:12-29`, `:76-84`, `:112-122`: a `:trigger-cue` target is a cue key. The dispatched event becomes `:grid/trigger-key {:key k}`, NEW, beside the positional `:grid/trigger-cell` that the views keep.
- `input/learn_attempt.clj:60-64`, `views/dialogs/cell_trigger_editor.clj:17`: the target is the cue key of the slot (`new-cue` if the slot is empty).
- `events/handlers/cue_chain.clj:15-40`: open-editor stores `{:open? :cue id :col :row}`. An empty slot gets `new-cue`, which `prune-empty` hides from dirty tracking and undo. The editor's `:entity-key` is the id. The editor follows the cue if it moves while open.
- `vibes/refs.clj:53-76`, `:222-233`: delete `move-cue` and `move-trigger-targets`.
- `vibes/engine.clj:18-28`, `vibes/library.clj:100-160`, `:368-415`, `vibes/reactions.clj:215-235`: pools hold cue keys. `make-from-rows` reads the layout. `audience-cue?` gets the column from `slot-of`.
- `subs.clj`: each sub that takes `col row` (`:148-175`, `:364-430`, `:1447-1470`, `:1765-1810`, `:2004`) resolves the slot through `id-at` once, then reads by id. The views' props stay `:col :row`.
- Views: `cue_chain_editor.clj:47`, `:240`, `:258` (`:entity-key` is the id); `step_grid_editor.clj:18-27`, `zone_pattern_editor.clj:20` (title from `slot-of`).
- `routing/refs.clj:206-215` `cues-using` returns slots through the layout, so messages still say "A1".
- **P1t, timeline steps (skip them if H-1 removes the Shows stack first):**
  - `timeline/recording.clj:118-141`, `:965-971`: `:recorded :cell` holds the cue key.
  - `subs.clj:260`: the fallback `[0 0]` goes. A clip without a placed cue uses the show's default target (`library/audience-cue?` with no column).
  - `timeline/shows.clj:110-119`: chased cells by cue key.
  - `events/handlers/shows.clj:81`: New Show from Cue reads by id.
  - `test-resources/recorded-shows/*.edn`: rewrite the `:cell` values.
- `resources/default-show/*.edn`: re-exported with `export!`.

**P2, the Effects grid** (G2 a):
- `state.grid` with `:effects`; the layout `[:grid :effects]`; `:effect-chains` becomes `{uuid chain}`; the trigger target becomes `[:fx id]`.
- `events/handlers/effects.clj:18-60`: like P1.
- `zone_patterns.clj:55-66` (new cell), `vibes/faders.clj:100-125` (`master-at`, `add-master`) and `vibes/reactions.clj:126-135` (`first-empty-effect-cell`) go through `new-cue` or `id-at`.
- `vibes/refs.clj:116-134`: delete `move-fx`. `remove-fx`, `fx-owners` and `restore-fx` run over fx keys.
- `events/show_lock.clj:62-67`: the `:entity-key` is the id. Lock behaviour is unchanged.
- `services/frame_service.clj:41-72`: both `get-active-global-effects` and `get-active-zone-effects` iterate `reading-order`. This intentionally changes the output when two or more point-effect cells are on (G2).
- P1t's FX part: `timeline/replay.clj:147`, `:425-467`, where `:fx/cell` holds the fx key.

**P3, the grid's size** (G3 a):
- NEW `:grid/set-size {:cols :rows}` in `events/handlers/grid.clj`. It refuses while either layout has a slot outside the new size, with a notice naming the slots.
- A NEW grid-size control on the Grid tab's header (`views/components/grid_tab.clj:84-110`), with a stable `:id`.
- `vibes/reactions.clj:126-135` and `vibes/library.clj:368-380` already read the size.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:chains :cue-chains] {uuid cue}` | document (`content.edn`) | grid, cue-chain and chain handlers | yes (`prune-empty` first) |
| `[:grid :cues] {[col row] uuid}` NEW | document (`project-metadata.edn`, `[:grid]` row) | grid handlers through `state.grid` | yes, in the same snapshot as the chains |
| `[:chains :effect-chains] {uuid chain}`, `[:grid :effects]` NEW (P2) | document | effects handlers | yes |
| `[:grid :size]` | document | NEW `:grid/set-size` (P3) | yes |
| `[:config :input :trigger-map]` values `:target [:cue id]`/`[:fx id]` | document (`[:config]`) | `events/handlers/input.clj:360-395` | as today |
| `[:config :vibes :library]` pools of keys | document | `events/handlers/vibes.clj` | as today |
| `[:playback :active-cues]` keys `[:cue id]` | session | `playback/start-cue`, `cue-timing/deactivate-cue` | no |
| `[:ui :dialogs :cue-chain-editor] {:cue id :col :row}` | UI | `:cue-chain/open-editor` | no |
| `[:grid :selected-cell]`, `[:effects :selected-cell]` | UI (positional) | grid and effects handlers | as today |
| `[:config :grid]` | deleted | – | – |

No runtime atom, thread or device changes. The show clock reads `active-cues` and the chains on its own thread through `state/get-raw-state`, as now.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:grid/trigger-cell`, `:grid/activate-cell`, `:grid/release-cell {:col :row}` | yes (`handlers/grid.clj:130-132`) | views `views/components/grid_cell.clj:267` (trigger); activate and release from `handlers/triggers.clj:18-20` | yes |
| `:grid/trigger-key`, `:grid/activate-key`, `:grid/release-key {:key}` | NEW | `handlers/triggers.clj:12-29`, `:76-84` (from a binding) | yes |
| `:grid/move-cell {:from-col :from-row :to-col :to-row}` | yes (`grid.clj:133`) | `views/components/grid_cell.clj:270` (`:on-drop`) | yes |
| `:grid/clear-cell`, `:grid/paste-cell`, `:grid/copy-cell` | yes (`grid.clj:134-136`) | `grid_cell.clj`, `handlers/menu.clj:351-352` | yes |
| `:effects/toggle-cell {:col :row}` / NEW `:effects/toggle-key {:key}` | yes / NEW | `effects.clj:117`; `triggers.clj:21-24` | yes |
| `:cue-chain/open-editor` | yes (`cue_chain.clj:152`) | `grid_cell.clj:222-245`, `:268` | yes (random id, like paste, `grid.clj:102`) |
| `:grid/set-size {:cols :rows}` | NEW (P3) | the NEW size control | yes |
| effects | none new | – | – |

## 7. Data examples and invariants

| Before | Event | After |
|---|---|---|
| `:cues {[0 0] #c1}`; MIDI note 36 → `[:cue #c1]`; HIT pool `[[:cue #c1]]` | `:grid/move-cell` 0,0 → 3,1 | `:cues {[3 1] #c1}`; trigger map and vibes **identical?** to before |
| `:cues {[0 0] #c1 [1 0] #c2}`; note 37 → `[:cue #c2]` | move 0,0 → 1,0 | `:cues {[1 0] #c1}`; `#c2` deleted; note 37 unbound (**change:** today it plays the moved cue) |
| `:cues {[0 0] #c1}`, `active-cues {[:cue #c1] {:run r}}` | move while playing | the intent stays under `[:cue #c1]`, same run (no rewrite) |
| empty slot `[2 2]` | `:cue-chain/open-editor` 2,2, then close with no edit | not dirty, no undo step; Save writes no `[2 2]` |
| `:size [8 4]`, a cue at `[5 3]` | `:grid/set-size {:cols 8 :rows 3}` | refused, notice names "D6"; state unchanged |

Invariants (each one a test):
1. Each id in a layout is a key of its chains map, and each non-empty cue is placed exactly once.
2. No layout, move, resize or page edit changes the trigger map, the vibes, a show or `active-cues`.
3. Deleting a cue removes every saved and session reference to it. Today's `remove-cue` and `remove-fx` rules still hold.
4. Labels, sort orders and messages that the user sees name the slot ("A1"), never the id.
5. The audience check and the show lock refuse exactly what they refuse today. Their tests stay unchanged (planning guide tier 2, item 5).
6. For ≤ 8 live cues, the draw order is the intents' insertion order, as today.

## 8. Tests (named test vars + fixtures)

**P0, pinned on today's code, and they must pass unchanged after P1–P2.** They go through events with positions only, so they don't depend on how cues are stored:
- `laser-show.events.grid-addressing-test` (NEW). Each fixture starts from a filled show (`starter-state` plus `events/write-state!`) and drives the change with `events/flush!`:
  - `a-binding-follows-its-cue-across-a-move-test`: the binding is a note-on `{:type :note-on :source :midi :channel 0 :note 36 :velocity 1.0}`, built by `input-events/note-on` (`input/events.clj:18-26`).
  - `a-vibe-pool-follows-its-cue-across-a-move-test`
  - `a-playing-cue-keeps-its-run-across-a-move-test`
  - `clearing-a-cell-unbinds-and-unpools-it-test`
  - `an-effect-binding-follows-its-cell-test`, for P2
- Kept green: `laser-show.vibes.refs-test/remove-cue-clears-every-role-test`, `restore-fx-follows-the-restored-cells-test`, `a-replaced-cell-goes-back-to-its-owner-while-it-is-there-test`. `move-cue-rewrites-every-role-test`, `move-dedupes-test` and `trigger-targets-follow-a-move-test` are deleted along with their fns, and P0's tests replace them.

**Pins changed on purpose in the same commit:**
- `laser-show.state.persistent-test/a-filled-show-round-trips-test`, `checked-project-files-test`, `checked-open-accepts-saved-and-empty-shows-test`, `default-show-reads-from-the-classpath-test`
- `laser-show.state.document-paths-test/project-zip-mapping-test`, `undo-document-test`
- `laser-show.services.open-sweep-test/every-saved-number-made-bad-keeps-the-clock-running-test`, whose fixture moves to ids

**NEW for P1 and P3:**
- `laser-show.state.grid-test`: §7's rows and invariants 1–2
- `laser-show.state.persistent-test/a-layout-naming-a-missing-cue-is-refused-test`
- `laser-show.events.grid-handlers-test/move-onto-a-filled-cell-deletes-its-cue-test`
- `laser-show.events.grid-handlers-test/set-size-refuses-to-hide-a-cue-test`
- UI: `laser-show.ui-test.grid-test/the-grid-grows-to-the-size-set-test` (P3), with the control's `:id` `grid-size-rows`

**Walks and sweeps, run by the integrator on the merged tree:**
- `VIBE_FUZZ_SEEDS=200` for `laser-show.vibes.engine-fuzz-test`
- `laser-show.state.history-walk-test`
- the replay test's seeds (`laser-show.timeline.replay-test`)
- The goldens (`test-resources/recorded-shows/replay-frames-golden.edn`, `automated-frames-golden.edn`) must not change in P1. In P2 they may change only where two point-effect cells are lit: compare a contact sheet before and after, and name both in the as-built note.

## 9. Out of scope / alternatives considered

- **Pages** (G3 b) and the binding type "slot N on the page showing". Swap-on-drop, Duplicate and search (ux F1) are layout edits after this plan. Each is a tier-0 or tier-1 change unless it adds a saved key.
- **A cue that isn't placed** (a library beside the grid): the layout allows it later. This plan keeps every cue placed (invariant 1).
- **The slot stored on the cue (`{:slot [c r]}`) instead of a layout map:** rejected. A layout map makes slots unique by construction and gives pages a natural shape (`{page {slot id}}`). The cue map stays free of position.
- **Bare uuids as references:** rejected for typed keys (`[:cue id]`, `[:fx id]`). A typed key reads clearly in a saved file, matches `[:show id]`, and doubles as the play key.
- **Replace or refactor (rule 12):** refactor in place. Handlers, subs and vibes keep their shape and change the key they read. Only `refs.clj`'s move half is deleted, because a move no longer has references to rewrite. Its seam is `grid.clj:74-76` and `effects.clj:56-58`, and its P0 tests pass on the old code first.

## 10. Lanes and merge order

One agent, alone on the phase, with no parallel lanes: P1 and P2 both change `vibes/refs.clj`, `subs.clj`, `state/grid.clj` and the chains' shape (AGENTS.md § Parallel Agents).

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| P0 | `grid-addressing/p0` | `test/laser_show/events/grid_addressing_test.clj` | that namespace | — |
| P1 | `grid-addressing/p1` | §4 P1 | `state.grid-test`, `grid-addressing-test`, `persistent-test`, `grid-handlers-test`, `refs-test`, `vibes.engine-test` | P0; dark-means-dark (its contract uses `[col row]` play keys); default-project P3 if it is in flight (both re-export `resources/default-show/`) |
| P2 | `grid-addressing/p2` | §4 P2 | `effects-handlers` tests, `refs-test`, `frame-service-test` | P1 |
| P3 | `grid-addressing/p3` | §4 P3 | `grid-handlers-test`, `ui-test.grid-test` | P1 |

Merge conflicts to expect: tech-debt `11-subs-by-domain` (it splits `subs.clj`), and audition P1 (the double-click handling in `grid_cell.clj`; the views' positional props don't change).
