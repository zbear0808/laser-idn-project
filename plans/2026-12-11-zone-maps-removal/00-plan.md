# Zone maps removal: groups only, and a Reroute effect

**Status:** Ready (plan written 2026-12-11; implementation waits for `shrink-review/integration` to land, Q4)   **Last verified against:** `c738c61e`
**Depends on:** shrink-review/integration (it edits `zone_patterns.clj`, `zone_remap.clj`, `zone_maps_panel.clj`, `zone_pattern_editor.clj`)   **Supersedes:** the zones and maps half of the deleted zones plan (read it at `e842569c:plans/2026-11-19-zones/`), `plans/2026-12-03-zones-revisions.md` ZV2 and ZV4   **Related findings:** none

## Start here

The owner's ruling (2026-12-11): zones and zone maps are too complicated for what they buy. The new model is that a cue targets **groups** only: All, the automatic groups, a laser's own group, custom groups, or a union of them. Moving content between groups is done by **effects**: the zone patterns that exist today, plus a NEW **Reroute** effect, on a cue or in an effects-grid cell. There is no migration (AGENTS.md § No Users Yet).

The owner answered Q1–Q4 with ★ and said "continue with the plan". Q5–Q8 came out of the surveys, and each has a ★ recommendation that phases P2 and P3 follow unless the owner changes it.

What's done: the three surveys (`survey-routing.md`, `survey-patterns.md`, `survey-ui.md` in this folder). They hold the full delete lists with `file:line` at `7420d8e7`, and this plan cites them rather than copying them.

Next is P1. It starts once `scripts/lanes shrink` shows `shrink-review/integration` merged. P1 first merges origin/master into this branch and re-checks the survey line numbers, because shrink-review moves them.

## 0. Decisions

| Id | Question | Answer |
|---|---|---|
| Q1 | A new zone pattern's lane | ★ `[:auto/left :auto/right]` (owner: ★) |
| Q2 | Replacing a map switch | ★ NEW Reroute effect, a `{from to}` table on a cue or an effects-grid cell (owner: ★) |
| Q3 | The Perform tab's map pads | ★ deleted, with no shortcut (owner: ★) |
| Q4 | When to start | ★ after `shrink-review/integration` lands (owner: ★) |
| Q5 | What the step grid's "+ Row" adds, and what "Every laser" becomes, now that there are no zone letters. Today "+ Row" adds the next zone letter (`routing/step_grid.clj:126-129`) and Every laser becomes zones A, B, C… (`:247-261`, `became-zones` `:263-269`). | ★ **A**: "+ Row" adds the first of `:auto/left`, `:auto/right`, then each laser's own group in rig order, that isn't a row yet. Every laser becomes one row per laser (`:auto.laser/<id>`, or Left and Right with one laser), which is what `zone-remap/lane` already does for `:lane/lasers` (`zone_remap.clj:118-130`). · B: "+ Row" opens the group picker; Every laser stays a single `:lane/lasers` row. This costs a picker in the step grid editor. |
| Q6 | Does Reroute move a frame by its literal key, or by the lasers behind it? A table `{:auto/left :auto/odd}` moves a frame drawn into Left. It does not move a frame drawn into All, even though All covers the left lasers. | ★ **A, literal keys**: it is the same rule as the zone patterns' permute, so `rekey` is reused as it is (`zone_remap.clj:214-228`). A cue's or pattern's Left/Right output reroutes exactly as a map switch did. · B, per laser: it would remap the entries `[projector region side]` after routing. This is a new stage in `compose`, with halves and de-duplication to work out again, and it costs roughly a phase. |
| Q7 | The pin icon in the Target menu, the chips and the grid badge (`target_control.clj:119`, `grid_cell.clj:225`). A pin meant "ignores the zone map"; with no maps, every target behaves as pinned. | ★ **delete it**, along with its two hex literals. · Keep it as a group marker: an icon that means nothing. |
| Q8 | Where a cue's own Reroute is edited | ★ **a second footer chip, "Reroute"**, next to the Pattern chip in the cue editor (`zone_pattern_editor.clj:482` `pattern-field`). It opens the same effect window. · Only in effects-grid cells: simpler, but then per-cue rerouting, which the owner asked for, is lost. |

Reply all ★, or name the ids you'd change.

## 1. Current behaviour

**Refs and targets.** A cue's `:target` is nil, one ref, or a sorted vector of refs (`routing/targets.clj:24-37` `normalize-target`). A ref is one of:
- `:all`;
- `:auto/left|right|center|odd|even`;
- `:auto.laser/<id>`;
- a custom group id;
- a zone `:zone/a`, `:zone/b` … (`targets.clj:53-97`).

Inheritance runs from the item, to its track, its parent group, the cue, the grid column, the show, and finally All (`targets.clj:143-180`).

**Zones resolve through a map.**
- `rig/resolve-ref` and `rig/resolve-ref-for` (`routing/rig.clj:476-499`) send a zone through `zone-maps/zone-lane`. The map's overrides, then lane `i`, then `:past-lanes` decide where it goes, and if none applies it goes nowhere (`routing/targets.clj:111-125`).
- The routing carries `:map :lanes :overrides :past-lanes` (`rig.clj:426-473`).

**The effective map.**
- It is `[:zone-map :active]`, unless a pending switch is due or a Map cycle cell picks a map (`routing/zone_maps.clj`, whole namespace).
- The show clock picks it every tick (`services/show_clock.clj:228-241`, `:278-304`).
- Map pads, learned keys and the `{:type :zone-map}` trigger action schedule switches (`events/handlers/zone_maps.clj`, `events/handlers/triggers.clj:73-75`).

**The zone stage.**
- `frame_service/stage-patterns` (`services/frame_service.clj:303-311`) collects a cue's `:zone-patterns` and the effects grid's `:apply-zones` cells (`:82-93`).
- `run-zone-stage` (`:313-327`) then calls `zone-remap/run-pattern` on each one, **whatever its `:effect-id`**.
- The patterns re-key frames by ref (`zone_remap.clj:214-267`), and their lanes already accept any ref the rig knows (`:342-350`).

**Audience.** `vibes/library.clj` `audience-ref?` (`:101-110`) counts a zone as audience when its lane in **any** map is an audience group (`rig-maps` `:97-99`), and `cycle-audience` (`:143-149`) does the same for Map cycles.

**Saved keys** (`state/domains.clj`):
- in the project metadata, `[:zone-map :active]` (`:631`);
- in the content, `[:zone-maps]` and `[:zones :labels]` (`:640-641`);
- in the config, `[:config :zone-map-pads]` (`:291-292`);
- trigger-map actions `{:type :zone-map :target id|:cycle}`.

## 2. Root cause

A zone is a second kind of ref whose meaning lives outside the cue, in a global and live piece of state. That one level of indirection forces four things:
- every reader of a ref to branch on `zone-ref?`;
- the routing to carry a map;
- the clock to schedule map switches;
- the audience checks to quantify over every map, because the map can change while a cue plays.

The automatic groups already adapt to the rig, so zones add nothing for portability. Their only unique ability was moving every zone-using cue at once, and an effects-grid cell holding a pattern or a Reroute does that for every playing cue (`frame_service.clj:310`).

## 3. Reuse / extend

| Existing thing | How it's reused |
|---|---|
| `zone-remap/rekey` `routing/zone_remap.clj:214-228` | Reroute's whole stage: it already joins frames that land on one key, in `compose/key-order`, each object once |
| `zone-remap/permute-fn` `zone_remap.clj:261-267` | Reroute's key fn is this without the bijection rule; it becomes the shared `ref-table-fn` (NEW name, made public) |
| `zone-remap/routing-ctx` `zone_remap.clj:342-350` `:known?` | Drops table entries whose refs the rig doesn't know |
| `:apply-zones` registration `animation/effects/zone.clj:26-35`; `effects.clj:539-561` | Registering Reroute keeps it out of the point chain, and grid cells pick it up through `frame_service.clj:82-93` |
| `zone-patterns/zone-stage-ids` `zone_patterns.clj:383-386` | Gets `:reroute`; the show lock (`events/show_lock.clj:97`), `vibes/library.clj:140` and `vibes/reactions.clj:219` read it |
| `refs.clj` `pattern-params`, `param-sites`, `rewrite-params` `routing/refs.clj:81-195` | Get a table role, so a group rename or delete reaches the Reroute tables |
| `parameter_controls.clj:415-431` `param-ref`, `ref-menu-items` `:333`, Swap's pair picker `:375-385` | The Reroute table editor's row pickers |
| `effect_param_ui.clj:89,225` (the `:map-cycle` renderer slot) | Becomes the `:reroute` renderer |
| `grid_cell.clj:344-374` `new-zone-pattern-menu` and `effect-lines` | "Map cycle" becomes "Reroute" |
| zone_maps' `due?`, `switch-at`, `press-beats`, `schedule-slot`, `clock-on?`, `window-s`, `beats-per-bar`, `max-input-age-ms` (`zone_maps.clj:79-82,111-150,183-213`) | Moved, not deleted: the pattern pads' timing (`zone_patterns.clj:388-414`, `animation/show_time.clj:378`) |
| `redraw-blink!` `zone_map_pads.clj:45-61` | Its pending-blink half moves to `views/components/switch_pad.clj`, because the pattern pads use it (`pattern_pads.clj:25,106`) |
| `.zone-map-strip-label`, `.zone-map-row-title` `css/zones.clj:137-143` | Kept, renamed `.switch-pad-strip-label` and `.switch-pad-row-title` (`switch_pad.clj:84,97`, `pattern_pads.clj:168`) |

NEW namespace: `laser-show.routing.pad-timing`. It holds the moved switch-timing fns. They aren't about patterns, and putting them in `zone_patterns.clj` (414 lines, already the effect model) would mix two concerns.

## 4. Changes per namespace

The full lists are in the surveys. This section says what each namespace becomes, and the survey sections hold the `file:line` rows.

**P1: prepare (behaviour unchanged)**
- `laser-show.routing.pad-timing` (NEW): receives `due?`, `switch-at`, `press-beats`, `schedule-slot`, `clock-on?`, `window-s`, `beats-per-bar` and `max-input-age-ms`, unchanged. `zone_maps.clj`, `zone_patterns.clj:388-414` and `show_time.clj:378` call them there. Their tests move from `zone_maps_test` (`:199-218`, `:259-297`) to `pad_timing_test` (NEW).
- `services/frame_service.clj:313-327` `run-zone-stage`: dispatches on the registered effect. It calls `(:run-zones def)` (NEW key), which returns `{:frames :step :f}`. `:zone-pattern` registers `zone-remap/run-pattern` there. A nil `:step` is not stored in `:steps`.
- `:zones/set-default-target` moves from `events/handlers/zone_maps.clj:29-31,257` to `events/handlers/zone_groups.clj`, renamed `:zone-groups/set-default-target`. Its route (`events/handlers.clj:57`), show-lock entry (`show_lock.clj:55`), undo label (`events/handlers/history.clj:268`) and view caller (`zone_maps_panel.clj:33`, which moves to the Zones tab's defaults row) follow.
- `subs/cue-zone-pattern` `subs.clj:1395-1399` finds the first item whose `:effect-id` is `:zone-pattern`, not item 0. `events/handlers/zone_patterns.clj:35-38` `handle-set-cue-pattern` does the same.

**P2: remove zones, maps and Map cycle**
- Deleted whole: `routing/zone_maps.clj`, `events/handlers/zone_maps.clj`, `views/components/zone_map_pads.clj`, `views/components/zone_maps_panel.clj`, and their tests (`zone_maps_test`, `zone_maps_handlers_test`, `zone_map_pads_test`, `zone_shows_test` with `zone_shows/zones.edn` and `golden-426648c2.edn`).
- `routing/targets.clj`:
  - loses the zone fns (survey-routing §1);
  - `names` becomes `[target-groups]` and `target-text` becomes `[names t]`;
  - the badge and tooltips lose the map, and `badge` returns `{:text}`.
- `routing/rig.clj`:
  - `routing-inputs` becomes `[state]`;
  - `routing` loses `:map :lanes :overrides :past-lanes`;
  - `resolve-ref` becomes a plain lookup, and `resolve-ref-for` reads `:by-laser` by the ref itself;
  - the zone-index alias and `map-lanes`, `each-laser-lanes` and `rig-map` go.
  - **The `:each-laser` row of `rig/matrix` (`:590-626`) stays.** It is the group matrix's per-laser row, not the map.
- `routing/compose.clj:34-66` `key-order`: the zone class goes, and every key sorts by namespace and name.
- `routing/refs.clj:312-321`: the `:zone-maps` place goes.
- `routing/zone_patterns.clj`:
  - the Map cycle code (`:80-90`, `:118-122`, `:180-236`) goes;
  - the "goes nowhere" and "Unison" rows of `warnings` and `fold-text` go;
  - the presets become Left/Right (Q1).
- `routing/zone_remap.clj`:
  - `pattern-defaults :zones [:auto/left :auto/right]`;
  - `cycle-default-rate` and `cycle-rate` go;
  - `routing-ctx :known?` becomes `#(contains? refs %)`.
- `routing/step_grid.clj` `next-row` and `grid-rows` follow Q5 A. They take the laser ids, and `events/handlers/step_grid.clj:131,149,198-205,340` passes them.
- `animation/effects/zone.clj:37-46` and `animation/effects.clj:103-104,539-544`: the Map cycle registration and `:select-map` go.
- `services/show_clock.clj`: `cycle-step` and the map step go, and the snapshot loses `:routing :cycle`. `animation/show_time.clj:372-377` loses the zone-map report.
- `events/`:
  - `timing.clj` loses `commit-pending-switch` and the zone-map-due handler;
  - `triggers.clj` and `input.clj` lose the `:zone-map` action;
  - the show lock loses the deleted events;
  - `history.clj` loses their labels;
  - `effects.clj:41` and `vibes/engine.clj:94` lose `resume-cycle`.
- `state/domains.clj`:
  - the `zones`, `zone-maps` and `zone-map` defstates go;
  - so do `[:ui :zone-maps]`, `[:config :zone-map-pads]` and the three mapping rows.
  - `persistent.clj:267-268` and `state/history.clj:344,355-356` follow.
- `vibes/library.clj`:
  - `audience-ref?` becomes `contains?` on the groups;
  - `rig-maps`, `cycle-audience`, the nowhere lint and the two-cycles warning go.
- `vibes/reactions.clj:120-127` `places` uses `rig/known-ref?`. `lane` screens Left and Right against the audience groups as it already screens lasers. This is a tightening, because Zone swap and Zone shift now run over Left and Right.
- Views and subs: the delete and change lists are survey-ui §1–§2, with three decisions applied:
  - the Target menu becomes Inherit, All, GROUPS, Combine;
  - the pin goes (Q7);
  - Swap's fallback pair becomes Left/Right.
- `test_support/contact_sheet.clj:20,206-241` and `test_support/rigs.clj:40-50`: no map id; the cycle-map helper goes.

**P3: Reroute**
- `animation/effects/zone.clj`: registers `:reroute`: `{:id :reroute :name "Reroute" :category :zone :scope #{:global} :parameters [{:key :table :type :ref-table :default {}}] :ui-hints {:renderer :reroute} :apply-zones … :run-zones zone-remap/run-reroute :apply-transducer no-point-xf}`.
- `routing/zone_remap.clj`:
  - `ref-table-fn [table]` (NEW; `permute-fn` is rebuilt on it);
  - `run-reroute [frames params ctx]` (NEW) returns `{:frames :step nil :f}` after dropping table entries `:known?` refuses.
- `routing/zone_patterns.clj`: `zone-stage-ids` adds `:reroute`; `reroute-reach [state params]` (NEW) returns the known to-refs.
- `routing/refs.clj`: `pattern-params` walks `:reroute` items too, with roles `:table-from` and `:table-to`. `rewrite-params` handles a table by the rules in §7.
- `vibes/library.clj`: `stage-reaches?` (`:151-156`) gets a `:reroute` case, `audience-cue?` (`:124-130`) dispatches on the effect id, and `stage-rows` gets a Reroute subject line.
- `views/components/parameter_controls.clj`: `param-ref-table` (NEW). Its rows are `[from ▾] → [to ▾] ×` plus `+ Add`, and each picker is `param-ref`'s menu. It is dispatched at `:555`.
- `views/components/effect_param_ui.clj:89,225`: the `:reroute` renderer.
- `views/components/grid_cell.clj:355-374`: "New Reroute cell" goes in Map cycle's slot. `events/handlers/zone_patterns.clj:46-48` `handle-new-cell` takes `:reroute`.
- The cue editor footer gets the "Reroute" chip (Q8 A), and `events/handlers/zone_patterns.clj` gets `:zone-patterns/add-cue-reroute` (NEW).

**P4: docs**
- `README.md:3,50,82,102,104,207,209,239` and `docs/RECORDED_SHOWS.md:37`;
- re-shoot `docs/images/zone-groups.png` and `perform.png`;
- change `:zone/a` to `:auto/left` in `timeline/pre_takes/golden.edn`, `show.edn` and `test-resources/recorded-shows/recorded-show.edn`, re-recording the golden on purpose.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:zone-map]`, `[:zone-maps]`, `[:zones]`, `[:ui :zone-maps]`, `[:config :zone-map-pads]` | **deleted** | none | none |
| a Reroute in a cue's `[:chains :cue-zone-patterns …]` or an effects cell's `:items` | document (where `:zone-pattern` items live now) | the `:zone-patterns/*` and effect-chain handlers that write patterns today, plus `:zone-patterns/add-cue-reroute` NEW | yes, as a pattern edit |
| `[:default-target]` (unchanged path `[:config :default-target]`) | document | `:zone-groups/set-default-target` (renamed) | yes, as today |
| `[:routing :cycle]` in the tick snapshot | **deleted** | none | none |

## 6. Events and effects

| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:zone-groups/set-default-target` | renamed from `:zones/set-default-target` (`handlers/zone_maps.clj:29-31`) | the Zones tab's defaults row (moved from `zone_maps_panel.clj:33`) | yes |
| `:zones/set-label`, `:zone-maps/*` (12), `:zone-map/*` (5) | deleted | none | none |
| `:zone-patterns/new-cell {:style :reroute}` | the event exists (`handlers/zone_patterns.clj:46-48`); the `:reroute` style is NEW | `grid_cell.clj:355-360` | yes |
| `:zone-patterns/add-cue-reroute {:cue-id}` | NEW | the Reroute footer chip | yes |
| trigger action `{:type :zone-map}` | deleted; an old binding becomes an unknown type, and `triggers/action-event` already does nothing for that | none | none |

No new registered effects.

## 7. Data examples and invariants

**Reroute** (P, Q, R are frames, keyed by target in normal form):

| Table | Frames before | Frames after |
|---|---|---|
| `{:auto/left :auto/odd :auto/right :auto/even}` | `{:auto/left P :auto/right Q}` | `{:auto/odd P :auto/even Q}` |
| the same | `{:all P :auto/left Q}` | `{:all P :auto/odd Q}` (Q6 A: All isn't named, so it stays) |
| `{:auto/left :all :auto/right :all}` | `{:auto/left P :auto/right Q :all R}` | `{:all join(P,Q,R in key-order)}`, each object once |
| `{:auto/left :auto/right :auto/right :auto/left}` | `{[:auto/left :beams] P}` | `{[:auto/right :beams] P}` |
| `{:gone :auto/left}` with `:gone` not a ref the rig knows | `{:gone P}` | `{:gone P}` (the entry is dropped; the stage is the identity) |

**refs.clj rewrites of a table:**

| Change | Table before | Table after |
|---|---|---|
| rename `:beams` to `:lasers` | `{:beams :all, :auto/left :beams}` | `{:lasers :all, :auto/left :lasers}` |
| rename `:a` to `:b` when `:b` is already a key | `{:a :all, :b :auto/odd}` | `{:b :auto/odd}` (the existing entry wins) |
| clear `:beams` (the group is deleted) | `{:beams :all, :auto/left :beams}` | `{}` (every entry naming it goes) |

**Step grid (Q5 A), on a rig of lasers p1, p2, p3:**

| Rows | "+ Row" adds |
|---|---|
| `[]` | `:auto/left` |
| `[:auto/left :auto/right]` | `:auto.laser/p1` |
| every laser's group, Left and Right | nothing (disabled) |

Every laser on that rig becomes rows `[:auto.laser/p1 :auto.laser/p2 :auto.laser/p3]`. On one laser it becomes `[:auto/left :auto/right]`.

**Invariants**
1. No ref in `src/` is a zone: `(rg ":zone/[a-z]" src)` finds nothing, and `targets/zone-ref?` no longer exists.
2. The routing has no `:map`, `:lanes`, `:overrides` or `:past-lanes` key, and `resolve-ref` is the same as `(get (:refs routing) ref [])`.
3. For a show that names no zone, the routed output is unchanged: `rig_shows/golden.edn` stays byte-identical across P1 and P2.
4. Reroute never drops a picture. Every frame in comes out under some key, and with no table entry, or none the rig knows, it returns the same map (`identical?`).
5. Reroute changes no point and no colour; only keys change. Its `:table` is not keyframable or modulatable: the param has `:modulatable? false`, and P3 checks how `animation/keyframes.clj` treats a map param before shipping (survey-patterns §4).
6. The audience checks count every to-ref of every Reroute on a cue, or in a cell that is on. They never count fewer refs than the cue's own targets.
7. The safety stage is untouched. No file listed in AGENTS.md § Safety Stage changes.

## 8. Tests

**Pins before the change (P1, first commit):**
- `laser-show.routing.rig-shows-test` keeps `golden.edn` byte-identical; it must pass on P1's base and after P2.
- `laser-show.routing.pad-timing-test` (NEW, moved cases): `switch-at-test`, `press-beats-test`, `schedule-slot-test`.
- `laser-show.services.frame-service-test/zone-stage-runs-each-effects-own-stage-test` (NEW): it runs a fake `:run-zones` effect, and a nil step stores nothing.

**P2:**
- Changed, with group refs in place of zones (each survey's §4 lists them):
  - `routing.targets-test`, `routing.rig-test`, `routing.compose-test`, `routing.refs-test`, `routing.zone-remap-test` (about 25 deftests);
  - for `join-order-is-key-order-test` and `join-never-holds-a-frame-twice-test`, the order is re-derived by hand.
  - `routing.zone-patterns-test`, `routing.step-grid-test`, `events.step-grid-handlers-test`, `vibes.library-test`, `vibes.reactions-test`, `services.show-clock-test`, `services.frame-service-test`;
  - `state.persistent-test`, `state.history-test`, `state.document-paths-test`, `state.history-walk-test`, `state.clipboard-test`, `events.show-lock-test/blocked-events-name-real-events`.
- Deleted: the four whole test namespaces in §4, and the vars the surveys name (`cycle-pick-test`, `zone-in-any-map-reaches-the-crowd-test`, `map-pad-switches-the-map-test` …).
- NEW:
  - `laser-show.routing.targets-test/no-zone-refs-in-src-test` (invariant 1);
  - `laser-show.vibes.reactions-test/zone-swap-over-left-right-leaves-a-crowd-side-out-test`;
  - `laser-show.routing.step-grid-test/next-row-is-left-right-then-each-laser-test` (the table above).
- UI (headless):
  - `ui-test.zones-test`: 12 vars deleted, and `item-chip-sets-a-zone-test`, `combine-makes-a-union-test`, `timeline-chip-and-inspector-set-targets-test`, `grid-badge-and-column-target-test` and `locked-combine-shows-applied-targets-test` rewritten over groups;
  - `ui-test.zone-patterns-test`, `ui-test.compact-editors-test`, `ui-test.step-grid-test`, `ui-test.preview-test`;
  - `ui-test.keyboard-trigger-test/bound-space-overrides-play-stop-test`, rebound to a `:pattern-pad` action;
  - `views.whole-map-reads-test` rebuilt over `pattern-pad-row`.
- `services.open-sweep-test` loses its `[:zone-map-cycle]` key.

**P3 (NEW):**
- `laser-show.routing.zone-remap-test/reroute-table-test`: the five rows of §7.
- `laser-show.routing.zone-remap-test/reroute-drops-no-picture-test`: invariant 4, as a seeded property. The default seed is fixed and `REROUTE_FUZZ_SEEDS` sets the count.
- `laser-show.routing.refs-test/reroute-table-rename-and-clear-test`: the three rewrite rows.
- `laser-show.vibes.library-test/reroute-to-the-crowd-is-audience-test`: on a cue, and in a cell that is on.
- `laser-show.services.frame-service-test/reroute-cell-moves-every-playing-cue-test`.
- `laser-show.ui-test.zone-patterns-test/reroute-cell-edits-its-table-test` and `/cue-reroute-chip-adds-and-opens-test`, with stable `:id`s `#reroute-table`, `#reroute-add-row` and `#cue-reroute-chip`.
- `laser-show.animation.effects-coverage-test` covers `:reroute`.

**Frames:** P2 and P3 touch `routing/` and the zone stage, so the integrator looks at a frame contact sheet before and after, on the Left/Right and Odd/Even rigs, and the as-built note names both.

## 9. Out of scope / alternatives considered

- **Replace, not refactor** (rule 12), for `zone_maps.clj`, its handler, its views and the zone refs:
  - The seam is narrow and listed. The callers are the survey rows.
  - The pins (`rig_shows_test`'s golden, the moved pad-timing tests) pass on the old code first.
  - No migration is needed, under § No Users Yet.
  - Everything else is refactored in place.
- **Keep the built-in maps only** (option 2 of the 2026-12-11 talk): rejected by the owner.
- **Reroute per laser** (Q6 B): rejected for now, because it is a new composing stage.
- **Zone labels as group aliases**: dropped. Custom groups already have names.
- **Fades between groups**: still out of scope, as in the old zones plan.

## 10. Lanes and merge order

P1 is one agent: a small, shared-signature prep.

P2 splits after P1 lands on this plan's integration branch. Both lanes start from it, and their contract is the signatures fixed in §4: `targets/names [groups]`, `targets/target-text [names t]`, `targets/badge → {:text}`, `rig/routing-inputs [state]`, and the routing with no map keys.

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| P1 | `zone-maps-removal/p1` | `routing/pad_timing.clj` NEW, `frame_service.clj` stage dispatch, the set-default-target move, `cue-zone-pattern` | `pad-timing-test`, `frame-service-test`, `zone-groups-handlers-test`, `rig-shows-test` | — |
| P2-core | `zone-maps-removal/p2-core` | `routing/`, `services/`, `animation/`, `events/`, `state/`, `vibes/`, `test_support/`, and their unit tests | the routing, state, vibes and services tests in §8 | P1 |
| P2-ui | `zone-maps-removal/p2-ui` | `views/`, `subs.clj`, `css/`, UI and view tests | `ui-test.zones-test`, `ui-test.zone-patterns-test`, the view tests in §8 | P1; it codes against the contract and rebases on P2-core before its last commit |
| P3 | `zone-maps-removal/p3` | Reroute: everything in §4 P3 | §8 P3 | P2 |
| P4 | `zone-maps-removal/p4` | docs, screenshots, the recorded-show fixtures | `docs-test`, `persistent-test`, `timeline.model-test` | P3 |

The integrator runs the whole gate once, on the merged tree, in CI on `zone-maps-removal/integration`: the contact sheets and the `REROUTE_FUZZ_SEEDS=200` sweep.
