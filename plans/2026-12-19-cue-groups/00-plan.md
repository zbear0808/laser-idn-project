# Cue groups: cues sorted by the effects that suit them, straight onto Perform

**Status:** In progress (P1 184b19698, P2 b80dd3ea1, on `kept-plans/cue-groups`, not merged)   **Last verified against:** 87db7cc6f
**Depends on:** none   **Supersedes:** none   **Related findings:** none

Tier 2: a new saved key on a cue (`:group`, an override) and on a vibe (`:group`), and the default show's vibes change. No wire, driver, add-on or safety-stage change; audience gating is untouched (group vibes' pools still go through `playable-cells`). Contract: [`01-contract.md`](01-contract.md). Paths are under `src/laser_show/` unless they start with `test/`, `resources/` or `dev/`. NEW marks anything that doesn't exist yet.

## Start here

The owner asked (2026-12-19): *make groups for the cues, grouped by which effects they'd look good with, so they can be tagged and go into the Perform tab automatically, with no configuration, and work seamlessly.*

The plan in one paragraph: **a cue's group is worked out from what it draws** (round or angular or lines, white or already coloured, still or already moving), and the user can override it from the cell menu. **Each effect cell gets a kind** (solid colour, colour chase, hue shift, movement, zoom, intensity) from the effects in it, and a fit table says which kinds suit, do nothing to, or spoil each kind of cue. **A group vibe** names a group instead of a list of cells: its HIT, ACCENT and FLASH cues and its FX are filled from the current grid at every press. A new cue lands on Perform in its group's vibe with no edit, and the effects switched on with it suit it.

A probe of the rule (§7.1) on the default show sorts its 32 cues into exactly the four rows its author laid them out in, with no tag written: row A is Blank, B Shapes, C Rings, D Lines.

Phases, each useful alone:
- **P1** Groups: `vibes.groups` (NEW, pure) works out each cue's traits and group and each effect cell's kind; the cell menu's **Group ▸** overrides it; the cell tooltip names it.
- **P2** Group vibes: a vibe with `:group`, filled live; **Make Vibes From Groups** in the Vibes tab; the default show's vibes become group vibes.

P1 and P2 are built with every ★ of §11, taken as defaults: the owner said to build it and didn't answer Q1 to Q7 one by one. What differs from the text below is in [`as-built-cue-groups.md`](as-built-cue-groups.md); the `file:line` citations below are of 48f07a97. Next is the integrator's merge and gate.

## 1. Current behaviour

- **A vibe is hand-picked cells.** `new-vibe` (`vibes/library.clj:202`) makes `{:hit {:cells []} :accent {:cells []} :flash {:cue nil :fx []} :bed nil :fx []}`. The Vibes tab's picker fills each slot a click at a time (`toggle-cell` `:295`, `toggle-fx` `:306`). Every reader takes the slots from the vibe map alone: `slot-cells` (`:177`), `cell-index` (`:395`), the engine's pools (`engine.clj:227-243` `press-pool`, through `library/vibe` at `:231`), the subs (`subs/vibes.clj:169,184,366,443`), faders (`vibes/faders.clj:150`), `refs.clj:62`, `grid.clj:221`.
- **A vibe's FX are switched on together** while it plays (`engine.clj:131` `take-fx`, at entry `:170`) and off by what the engine turned on (`:fx-on`, `:124-141`). The effects grid's lit cells apply to every cue playing (`services/frame_service.clj:41-65`). So two colour cells in one vibe fight (the later `set-color` wins), and a `set-color` cell paints over a cue's own colours.
- **The default show** (`resources/default-show/project-metadata.edn`, `:vibes`) has three hand vibes, Shapes, Lines and Rings, each 4 HIT, 1 ACCENT, a FLASH cue, and **no FX** (`:fx []` in all three). Its 25 effect cells (red … white, L/R, Rock, Throb, Zoom, Pulse, Flash, Strobe, Hue Scroll, RGB Cycle, RGB, Red White, Red Green, Master) are never switched on by vibe mode.
- **The only automatic vibe** is **One vibe per grid row** (`views/tabs/vibes.clj:72-75`, `:vibe/make-from-rows` `events/handlers/vibes.clj:168`, `library/make-from-rows` `:376`): a snapshot of each row as a HIT pool, no ACCENT, FLASH or FX; it goes stale when the grid changes.
- **Cues carry no category.** A cue is `{:items [...] :name "…"}` (`animation/cue_chains.clj:6`); presets have a `:category` (`animation/presets.clj`, `:geometric`, `:beam`, `:wave`, `:ilda`, `:text`, `:abstract`) and effects one (`animation/effects.clj:20` `effect-categories`), but nothing reads either to suggest a pairing.

## 2. Root cause

Vibe mode knows *which* cells a vibe plays but nothing about *what* they draw, so it can't pick cues for a vibe or effects that suit them: the user has to, cell by cell, and redo it whenever the grid changes.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `chains/flatten-chain` (`animation/chains.clj:47`, used at `library.clj:118`) | Walks a cue's items and groups for its presets and effects. |
| `presets/presets-by-id` (`animation/presets.clj:173`), preset `:category` | A preset's family: circle round; square, triangle, star, spiral angular; horizontal-line, beam-fan, wave lines; ilda, text, abstract, abstraction graphics. |
| `effects/get-effect` (`animation/effects.clj:74`), `zone-stage-effect?` (`:473`) | An effect's id and category, for its kind; a zone-stage effect (Reroute) is never a kind. |
| `library/playable-cells` (`:147`), `playable-fx` (`:127`) | A group vibe's filled pools still pass through them, so audience gating, empty and timecode cues are as today. |
| `library/vibe` (`:38`), `current-vibe` (`:53`) | The one door every reader uses: it returns a group vibe already filled (§4), so the engine, subs and lint read slots unchanged. |
| `engine/take-fx` and `:fx-on` (`engine.clj:124-170`) | FX switched off by what was switched on, so a group vibe's FX changing mid-vibe leaves nothing stuck on. |
| `library/make-from-rows` (`:376`), `handle-add` (`events/handlers/vibes.clj:72`) | Make Vibes From Groups takes its place and its handler shape. |
| `dev/laser_show/default_show.clj` `export!` | Re-exports the default show with group vibes in P2. |

## 4. Changes per namespace

- `laser-show.vibes.groups` (NEW, pure; justified: neither `library` (570 lines, vibe edits and lint) nor `animation` (no vibe words) owns "what suits what"):
  - `cue-traits [cue]` → a set from §7.1 (`#{:round :white :still :full}` …).
  - `cue-group [cue]` → `(:group cue)` when it's one of `groups`, else the rule of §7.1.
  - `groups` → `[:blank :shapes :rings :lines :graphics]`, `group-names` → `{:blank "Blank" …}`.
  - `fx-kinds [chain]` → the kinds of an effect cell (§7.2); `#{}` for a fader-driven or zone cell.
  - `fit [kind traits]` → `:good`, `:no-op` or `:spoils` (§7.2's table).
  - `group-index [state]` → `{group [cue-key …]}` in grid reading order; memoized by `identical?` on `[:chains :cue-chains]` and `[:grid :cues]`.
  - `fill [state vibe]` → vibe with its slots filled from its `:group` (§7.3); a vibe without `:group` unchanged.
- `laser-show.vibes.library` (existing): `vibe` (`:38`) returns `(groups/fill state v)`; `new-group-vibe [id n group]` NEW; `make-from-groups [vibes state]` NEW replaces `make-from-rows` (`:376`, deleted with its menu item and event, Q6); edit fns that write slots (`toggle-cell` `:295`, `toggle-fx` `:306`, `set-single` `:287`) refuse a group vibe; `make-editable [vibes state id]` NEW writes the filled slots and drops `:group`; `lint` (`:533`) adds "‹vibe›: no cues are in ‹group›" (error).
- `laser-show.events.handlers.grid` (existing): `:grid/set-cue-group` NEW, `{:col :row :group kw-or-nil}`, nil clears the override.
- `laser-show.events.handlers.vibes` (existing, `:164-173`): `:vibe/make-from-groups` NEW replaces `:vibe/make-from-rows`; `:vibe/make-editable` NEW. Both through `edit` (`:64`), so `engine/reconcile` runs.
- `laser-show.events.show-lock` (existing, `:25`) and `events.handlers.history` (`:314`, the labels map): the three new events, locked and labelled ("Set Cue Group", "Make Vibes From Groups", "Make Vibe Editable").
- `views/components/grid_cell.clj` (`:270-292`): a **Group ▸** submenu (Auto (‹worked out›), then the five), id `cue-group-menu`; the tooltip's last line "Group: Rings (auto)".
- `views/tabs/vibes.clj` (`:72-75`): the menu item becomes **One vibe per group** (`vibe-make-from-groups`); a group vibe's card says "Auto · Rings", its picker shows the picks greyed with **Make Editable** (`vibe-make-editable`).
- `subs/vibes.clj` (`:169,184,366`): the `fx/sub-val context library/vibe` reads become `fx/sub-ctx` of a NEW `filled-vibe` sub, so `fill` runs once per change, not per read.
- `resources/default-show/project-metadata.edn`: four group vibes (Q7), exported by `default_show/export!`.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:chains :cue-chains id :group]` (NEW, override) | document, `content.edn` | `:grid/set-cue-group` | yes |
| `[:config :vibes :library id :group]` (NEW) | document, `project-metadata.edn` | `:vibe/make-from-groups`; dropped by `:vibe/make-editable` | yes |
| a cue's traits, its worked-out group, the group index | derived, never saved | `vibes.groups` | no |

## 6. Events and effects

| Event | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:grid/set-cue-group` | NEW | `grid_cell.clj` Group ▸ | yes |
| `:vibe/make-from-groups` | NEW (replaces `:vibe/make-from-rows`, `vibes.clj:75`) | `views/tabs/vibes.clj:72` | yes |
| `:vibe/make-editable` | NEW | the Vibes tab's picker | yes |

No new effect.

## 7. Data examples and invariants

### 7.1 Traits and groups

Traits, from the cue's presets and effects (groups walked):
- shape: `:round` (every preset a circle), `:angular` (square, triangle, star, spiral), `:line` (horizontal-line, beam-fan, wave), `:graphic` (any ilda, text, abstract, abstraction), `:mixed`.
- `:symmetric`: round, and nothing in it that a turn would show: no translate, warp or uneven scale, and no colour or brightness that varies along the ring.
- colour: `:white` (every preset's colour ≥ 0.9 in r, g and b, and no set-color, hue or filter effect), else `:coloured`.
- motion: `:moving` (a translate, rotation, scale, warp or corner pin with a modulated param or keyframes), else `:still`.
- `:full`: a preset whose static extent (its farthest point from the centre × static scale) is over 0.85: moving it pushes it off the edge.

Group, first match: graphic → **Graphics**; white and still → **Blank**; round → **Rings**; line → **Lines**; else → **Shapes**.

| Cue (default show) | Traits | Group |
|---|---|---|
| Box `[0 0]` | angular white still full | Blank |
| Bullseye `[5 0]` | round symmetric white still full | Blank |
| Wobbling Square `[4 1]` | angular coloured moving | Shapes |
| Triangle and Rainbow `[7 1]` | mixed coloured moving | Shapes |
| Three Rings `[6 2]` | round coloured moving | Rings |
| Growing Line `[3 3]` | line white moving | Lines |
| Colour Bars `[5 3]` | line coloured still | Lines |

Probe (a throwaway script reading `content.edn`, at 48f07a97, and again at 87db7cc6f with the same result): Blank = row A (Box, Diamond, Triangle, Hexagon, Cone, Bullseye, X, Diagonal), Shapes = row B, Rings = row C, Lines = row D, all 32.

### 7.2 Effect kinds and the fit table

| Kind | From | Examples (default effects grid) |
|---|---|---|
| `:solid` | set-color, static | Red … White (row A) |
| `:chase` | set-color with keyframes | RGB Cycle, RGB, Red White, Red Green |
| `:hue` | hue-shift, oklab-hue-shift | Hue Scroll |
| `:move` | translate, moving | L / R, Up / down, Circle, Bounce, Beat Bounce |
| `:turn` | rotation, moving | Rock, Beat Bounce |
| `:zoom` | scale, moving | Throb, Zoom |
| `:intensity` | intensity with keyframes or a modulator | Pulse, Flash, Strobe, Zoom |
| none | a fader-driven param (Master), a zone effect (Reroute), calibration, any effect not in this table | the whole cell is never picked |

| Kind \ cue trait | white | coloured | symmetric | moving | full |
|---|---|---|---|---|---|
| solid, chase | good | **spoils** (paints over its colours) | | | |
| hue | no-op (white stays white) | good | | | |
| turn | | | no-op | spoils (fights its own motion) | |
| move | | | | spoils | **spoils** (off the edge) |
| zoom | good | good | good | good | good |
| intensity | good | good | good | good | good |

A cell's fit to a cue is its worst kind's. A cell **suits a vibe** when it spoils none of its cues and is good on most (more than half).

### 7.3 Filling a group vibe

- HIT: the group's cues, reading order (shuffle, decay 1 beat).
- ACCENT: the Blank cues of the same shape (Shapes ← Box, Diamond, Triangle, Hexagon; Rings ← Cone, Bullseye; Lines ← X, Diagonal); the Blank vibe's ACCENT is empty.
- FLASH: cue = the largest `:full` Blank cue of that shape, solo; fx = the suiting intensity cell with the shortest period (Strobe). The Blank vibe's FLASH has no cue, solo off: Strobe over what plays.
- FX: the first suiting colour cell (solid, chase or hue) and the first suiting motion cell (move or zoom), in reading order.

Default show, filled:

```clojure
{:group :rings :name "Rings"
 :hit {:cells [Ring-in-Ring Twirling-Rings Circling-Ring Orange-Ring Pink-Ring Pink-and-Purple Three-Rings Rings-in-a-Ring]}
 :accent {:cells [Cone Bullseye]}
 :flash {:cue Bullseye :fx [Strobe] :solo? true}
 :fx [Hue-Scroll Throb]}
{:group :blank :name "Blank"
 :hit {:cells [Box Diamond Triangle Hexagon Cone Bullseye X Diagonal]}
 :accent {:cells []}
 :flash {:cue nil :fx [Strobe] :solo? false}
 :fx [Red Rock]}   ; Rock: no-op on Cone and Bullseye, good on the other 6; every translate spoils (all 8 :full)
```

Shapes and Lines fill as Rings does (`:fx [Hue-Scroll Throb]`; every set-color spoils their colours, every move fights their motion).

Invariants (the tests): every cue is in exactly one group; an override wins over the rule; `fill` of a vibe without `:group` is `identical?` to it; a filled vibe's FX spoil none of its cues and hold at most one colour cell and one motion cell; filled pools still pass `playable-cells`, so a cue that reaches the audience stays out unless the vibe allows it; `fill` is deterministic (the same state gives the same vibe).

## 8. Tests

- P1: `laser-show.vibes.groups-test` (NEW): `cue-traits-test` and `cue-group-test` (the §7.1 table, from `resources/default-show`), `override-wins-test`, `fx-kinds-test` (§7.2, every default cell, Master and a Reroute none), `fit-test` (the table). `grid-handlers-test/set-cue-group-undoes-test`. `persistent-test/default-show-round-trips-test` stays green. UI `grid-test/cue-group-menu-test` (override, tooltip, undo).
- P2: `library-test/fill-default-show-test` (§7.3's maps), `fill-is-identical-without-group-test`, `fill-respects-audience-test` (an audience cue stays out), `make-from-groups-test`, `make-editable-test`, `lint-empty-group-test`; `engine-test/group-vibe-picks-a-new-cue-test` (add a ring, the next HIT can play it, no vibe edit); `engine-fuzz-test` gains a group vibe and a set-cue-group step; UI `vibes-test/make-from-groups-test`, `perform-test`'s default-show HIT plays a Rings cue with Hue Scroll and Throb lit.
- Frames: a contact sheet of each default group vibe's look (HIT plus FX), before and after.

## 9. Out of scope / alternatives considered

- Reading the pictures (rendering each cue and measuring colour, symmetry and motion) handles ILDA, text and abstract better, but rendering lives in `services/` and the pure dirs can't require it: Q1 C.
- Choosing new effects per vibe each phrase (rotating through the suiting cells) is a later step; P2 picks once per vibe entry.
- Refactor, not replace: `library/vibe` stays the one door; `make-from-rows` is replaced in place (its callers are the menu item and one event).

## 11. Questions for the owner

- **Q1 · Where a cue's group comes from.** ★ **A: worked out from what the cue draws (§7.1), with a Group ▸ override saved on the cue.** No setup, and the default show already sorts right. · B: tags only: every cue is untagged until you tag it; nothing reaches Perform by itself. · C: from rendered frames: better on ILDA and text, but a cache in `services/` and a slower first look. *Blocks P1.*
- **Q2 · The groups.** ★ **A: Blank, Shapes, Rings, Lines, Graphics** (§7.1): Blank is everything white and still, which takes any colour. · B: shape only (Shapes, Rings, Lines, Graphics), the Blank cues only ever as ACCENT and FLASH. · C: finer, splitting Blank into Blank shapes and Blank rings. *Blocks P1.*
- **Q3 · How a group reaches Perform.** ★ **A: a group vibe, filled from the grid at every press**, so a new or retagged cue is on Perform at once. · B: a one-shot "Make Vibes From Groups" that writes ordinary vibes: editable, but stale when the grid changes. · C: no saved vibes: Perform plays the groups directly whenever the project has none. *Blocks P2.*
- **Q4 · What each pad gets** in a group vibe. ★ **A: §7.3** (HIT the group, ACCENT the matching Blank cues, FLASH the biggest Blank one with Strobe, FX one colour and one motion that suit). · B: HIT and FX only, FLASH Strobe over what plays, no ACCENT. *Blocks P2.*
- **Q5 · Editing a group vibe in the Vibes tab.** ★ **A: read-only picks with Make Editable**, which turns it into an ordinary vibe holding today's picks. · B: a click overrides that one slot and the rest stay automatic: mixed vibes, more to save and explain. *Blocks P2.*
- **Q6 · One vibe per grid row.** ★ **A: replace it with One vibe per group** (on the default show they're the same rows). · B: keep both. *Blocks P2.*
- **Q7 · The default show's vibes.** ★ **A: its three hand vibes become the four group vibes** Blank, Shapes, Rings, Lines, so Perform switches suiting effects on from the first press. · B: keep the hand vibes and add the groups after them. *Blocks P2.*

Reply all ★, or name the ids you'd change.
