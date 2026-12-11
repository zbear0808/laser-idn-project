# Survey: the zone stage, its effects, and the vibes

Reviewer, read-only, at `7420d8e7` (branch `zone-maps-removal/plan`). Paths are under `src/laser_show/` unless they start with `test/`. I read the files cited here; where I say "probably" about a file outside my area, I haven't read it.

## 1. Delete

**The Map cycle effect**
- `animation/effects/zone.clj:37-46`: the `:zone-map-cycle` registration (`:select-map zone-patterns/cycle-pick`, `:ui-hints {:renderer :map-cycle}`). Drop the Map-cycle wording from the ns docstring at `:5-13`.
- `animation/effects.clj:103-104`: `:select-map` in the `register-effect!` docstring. `:539-544` `zone-stage-effect?` loses its `(:select-map effect-def)` branch.
- `routing/zone_patterns.clj`:
  - `:80-90` `cycle-parameters`
  - `:118-122` `cycle-instance`
  - `:180-201` `cycle-rate-text` and `describe-cycle`
  - `:203-236` `reading-order` (whose only other user is `active-cycles`), `active-cycles`, `active-cycle`, `cycle-pick`
  - `:12-13` the docstring's Map cycle sentence
  - `:383-386` `zone-stage-ids` becomes `#{:zone-pattern}` (plus `:reroute`, §3)
- `routing/zone_remap.clj:54-56` `cycle-default-rate` and `:302-306` `cycle-rate`. `:308-312` `offset` loses "or Map cycle's" from its docstring.
- `events/handlers/zone_patterns.clj:46-48` the `:map-cycle` branch of `handle-new-cell` (it becomes `(style? style)` and `preset-instance`). The ns docstring at `:3` says "or Map cycle cell".
- `events/handlers/effects.clj:22` require, and `:41` `(true? new-active) (zone-maps/resume-cycle …)`: the cell toggle becomes a plain assoc.
- `vibes/engine.clj:46` require, and `:94` `(zone-maps/resume-cycle state on)`: `switch-on` returns `[state on]`.
- `vibes/library.clj`:
  - `:25` require
  - `:97-99` `rig-maps`
  - `:143-149` `cycle-audience`
  - `:155` the `:zone-map-cycle` case
  - `:521-535` `zone-words` and `nowhere-rows`. "Draws into zones that go nowhere under the map" can't happen any more, so `cell-problems` at `:537-543` returns nil for its default case.
  - `:547-558` the `cycle?` branches of `stage-rows`
  - `:564-575` the cycle count and the "two Map cycles … wins" warning in `fx-problems`
  - `:632-634` the lint docstring's "the zone maps, the map in use, the zones' labels"
- Callers outside my area, so the next lane finds them: `services/show_clock.clj:229-239` (the cycle pick and `[:zone-map-cycle]` error key), `subs.clj:438,1284-1291,1493,1544-1561`, `views/components/grid_cell.clj:360,371`, `views/components/zone_pattern_editor.clj:430-480` (`every-text`, `map-cycle-visual`), `views/components/effect_param_ui.clj:89,225` (`:map-cycle` renderer), and `views/components/parameter_controls.clj:433-486` (`param-map-list`, `:map-list` at `:12,541,555-558`).

**Tests that only pin zones, maps or the cycle**
- `test/laser_show/routing/zone_patterns_test.clj`:
  - delete whole: `cycle-pick-test` (:115), `last-cycle-in-reading-order-wins-test` (:155), `warnings-say-a-zone-goes-nowhere-test` (:224)
  - cut the cycle part: `describe-test` (:100-109), `describe-a-rate-that-isnt-a-finite-number-as-the-default-test` (:146), `presets-are-valid-test` (:72-73), `the-tables-defaults-are-the-stages-test` (:81-82)
- `test/laser_show/vibes/library_test.clj`:
  - delete whole: `zone-in-any-map-reaches-the-crowd-test`, `lint-names-a-zone-that-goes-nowhere-test`, `lint-names-the-zone-and-its-map-test`, `override-counts-test`, `unison-counts-when-all-reaches-the-crowd-test`
  - remove the cycle helper at :238 and the cycle cases in `audience-fx-test`
- `test/laser_show/vibes/reactions_test.clj:219,237`: the Map cycle cases of `listens-to`.
- `test/laser_show/animation/effects_test.clj:612-629` and `test/laser_show/animation/effects_coverage_test.clj:40-44,52`: the `:zone-map-cycle` registration and its routing-param exemptions.
- `test/laser_show/events/zone_patterns_handlers_test.clj:101`: `new-cell-test`'s `:map-cycle` case.
- Outside my area: `test/laser_show/services/show_clock_test.clj:1115,1349-1355`, `test/laser_show/services/open_sweep_test.clj:58,99` (the `[:zone-map-cycle]` fixture key), `test/laser_show/test_support/contact_sheet.clj:208-212`, `test/laser_show/routing/refs_test.clj:201`, `test/laser_show/state/persistent_test.clj:729`, `test/laser_show/routing/rig_shows_test.clj:139`, `test/laser_show/views/whole_map_reads_test.clj:26-38,68`, and the subs, step-grid-handlers, show-lock, applied-controls, child-context-retention and UI tests listed by `grep -rn cycle-instance test`.

## 2. Change (kept code that loses a zone branch)

**Defaults (Q1)**
- `zone_remap.clj:51` `pattern-defaults :zones [:zone/a :zone/b]` → `[:auto/left :auto/right]`.
- `zone_patterns.clj:96-106` `presets`:
  - before: `:alternate/:shift/:swap {:zones [:zone/a :zone/b]}` and `:steps {:zones [:zone/a :zone/b] :steps [[:zone/a] [:zone/b] …]}`
  - after: the same with `:auto/left`, `:auto/right`.
  - The Zone swap and Zone shift reactions (`vibes/reactions.clj:71-74`) inherit this through `preset-instance`.
- `views/components/parameter_controls.clj:375,383`: Swap's pair-picker fallback `:zone/a :zone/b` → `:auto/left :auto/right` (a views file, but it carries the same default).

**Known refs**
- `zone_remap.clj:342-350` `routing-ctx` `:known?`: `(or (targets/zone-ref? ref) (contains? refs ref))` → `(contains? refs ref)`.
- `zone_patterns.clj:238-240` `known-ref?`: → `rig/known-ref?` (inline it).

**Pattern warnings and the fold line**
- `zone_patterns.clj:257-259` `routing-now`: `(rig/routing-inputs state (zone-maps/effective-map-id …))` → `(rig/routing-inputs state)`, or whatever arity the rig lane leaves.
- `warnings` (`:264-305`):
  - delete `nowhere` (:282), `map-name` (:284), the "goes nowhere under <map>" rows (:297-298) and the "doesn't move under Unison" row (:301-302)
  - keep "needs two places", "no longer exists", "has no laser" and the Zone step note
  - the error text "needs two zones" (:291) could say "places"
- `fold-text` (`:317-366`):
  - delete the Unison clause (:340-341), the map name in the header (:350), and every `nowhere?` branch (:335-337, :354-356)
  - `first-reaching` becomes `(first l)`

**Pattern pads: the switch rule moves out of `zone_maps.clj`, it isn't deleted**
- `live-style` (:388) and `schedule-style` (:402-414) call `zone-maps/due?` and `zone-maps/schedule-slot`. Those, with `switch-at`, `press-beats`, `window-s`, `beats-per-bar`, `max-input-age-ms` and `clock-on?` (`routing/zone_maps.clj:79-82,111-150,183-213`), are the pattern pads' timing rule.
- `animation/show_time.clj:378` also uses `due?` for `[:pattern-pads :pending]`.
- Move them into `zone_patterns.clj`, or a small `routing/live_switch.clj`, before `zone_maps.clj` goes. Specialise `schedule-slot` to `:key :style` or keep it general.
- Move their tests too, don't delete them: `test/laser_show/routing/zone_maps_test.clj:199-218` (`switch-at`, `press-beats`) and `:259-297` (`schedule-slot`).
- The ns docstring at `zone_patterns.clj:14-18` says "as a map pad's does".

**Step grid** (`routing/step_grid.clj`)
- `:126-129` `next-row` = `targets/next-zone`: "+ Row" adds the next free zone letter. After: the first ref the rig knows that isn't a row yet, in this order: `:auto/left`, `:auto/right`, then the `:auto.laser/<id>` refs in rig order. That needs the rig, so `next-row` takes the lasers and `events/handlers/step_grid.clj:340` passes them.
- `:247-261` `grid-rows` turns Every laser into N zone letters (S-4). After: Every laser becomes `(zone-remap/lane [:lane/lasers] known? lasers)`, which is each laser's `:auto.laser/<id>`, or `[:auto/left :auto/right]` with one laser.
  - `as-grid` (:283) and `became-zones` (:263-269) then take laser ids, not `n-lasers`.
  - Callers: `events/handlers/step_grid.clj:131,149,198-205` and `subs.clj:1619`.
  - Rename `became-zones` and the handler's `:every-laser` note to match.

**Vibes: the audience checks** (`vibes/library.clj`)
- `:101-110` `audience-ref?`:
  - before: `(if (targets/zone-ref? ref) (some … (rig-maps state)) (contains? groups ref))`
  - after: `(contains? groups ref)`. That is a set lookup; callers can inline it.
  - Its docstring's "every map, not the one in use" reason goes.
- `:483-498` `place-audience`: delete the zone branch (:490-492, :496).
- `:500-519` `audience-text`:
  - delete the `zone-ref?` sort key (:505) and the "Zone X (the M map sends it to …)" branch (:510-513)
  - `ref` becomes `(if (some #{:crowd} hits) :crowd (first (sort hits)))`
- `:479-481` `fx-names`: drops `[:zones :labels]` if the targets lane removes zone labels.

**Vibes: reactions** (`vibes/reactions.clj`)
- `:120-127` `places`: `#(or (targets/zone-ref? %) (rig/known-ref? state %))` → `#(rig/known-ref? state %)`.
- Docstrings: `:9-14` ("zones A and B") and `:107-108` ("Zones stay: the audience rule decides for them"). The latter becomes false: with Left/Right as the Swap and Shift lane, `lane` should screen `:auto/left` and `:auto/right` against `groups` the way it screens lasers. The `zone-hint` (:129-138) "needs two" check then covers it. Today a zone lane always passes, and only the lint catches it.

**Other**
- `services/frame_service.clj:549` `key-reaches` uses `zone-maps/zone-lane` (another lane's file; noted for completeness).
- `routing/compose.clj:41-55` `key-order` sorts zone refs first (`rig/zone-index`). With no zones, that branch is dead and the join order is namespace/name only.
  - This changes the join order for patterns whose keys mixed zones and groups, so the zone_remap join-order tests need new literals.
  - It doesn't touch the safety stage.

## 3. Reuse for Reroute

**Registration**
- Register in `animation/effects/zone.clj` next to `:zone-pattern`:
  `{:id :reroute :name "Reroute" :category :zone :timing :bpm :scope #{:global} :parameters zone-patterns/reroute-parameters :ui-hints {:renderer :reroute} :apply-zones zone-remap/apply-reroute :apply-transducer no-point-xf}`.
- `:apply-zones` alone makes it:
  - a zone-stage effect (`effects.clj:539-544`)
  - taken out of the point chain (`point-effects`, `effects.clj:550-561`)
  - found in grid cells by `frame_service.clj:82-93` `get-active-zone-effects`
- Add it to `zone-patterns/zone-stage-ids` (`zone_patterns.clj:383`). The show lock (`events/show_lock.clj:97`), `vibes/library.clj:140` `stage-effects` and `vibes/reactions.clj:219` read it.

**The stage runs one fn today**
- `frame_service.clj:313-327` `run-zone-stage` calls `zone-remap/run-pattern` for every entry, whatever its `:effect-id`. `:apply-zones` isn't called anywhere but in the effect def.
- `stage-patterns` (:303-311) keeps every enabled item of a cue's `:zone-patterns`, and every `:apply-zones` cell effect.
- For Reroute, `run-zone-stage` should dispatch on the effect: `(if (= :reroute id) (zone-remap/run-reroute …) (zone-remap/run-pattern …))`. Cleaner: add a `:run-zones` key to the def that returns `{:frames :step :f}`.
  - `:f` must still be returned: `:item-points` re-keys through `(:fs stage)` (`frame_service.clj:536-542`, `zone_remap.clj:230-240`).
  - `:step` can be nil. The `(some? id) (assoc-in [:steps id] step)` line would store a nil step, so guard it.
- The stage fn, in `zone_remap.clj`, mirrors `permute-fn` (`:261-267`) without the bijection:
  ```clojure
  (defn reroute-fn [table]
    (fn [k] (let [refs (targets/key-refs k)]
              (if (some table refs) (targets/normalize-target (map #(get table % %) refs)) k))))
  (rekey frames (reroute-fn table))
  ```
  `rekey` (`:214-228`) already joins collisions in `compose/key-order` with each object once, and returns the same map when nothing moves.
- Drop table entries whose from or to the rig doesn't know (`(:known? ctx)`, `routing-ctx`), so a deleted group leaves a frame where it was, never nowhere.
- `nil` as a to-value could mean "hide". I recommend not offering it in v1.

**Order on a cue**
- A cue's `:zone-patterns` is "a chain of one in v1" (`events/handlers/zone_patterns.clj:7-10`). `handle-set-cue-pattern` (:35-38) writes index 0's `:style`, and `step_grid` `locate-pattern` finds a pattern by `:id`.
- If a cue can hold a Reroute, the Pattern chip must find the `:zone-pattern` by effect-id, not `0`. The stage runs the chain in order.
- Grid cells run after the cue's own (`stage-patterns`), in reading order.

**`routing/refs.clj`**
- `pattern-params` (`:81-101`) walks only `(= :zone-pattern (:effect-id item))`. Add `:reroute`, with its own `param-sites`:
  - `{:path [:table from] :role :reroute-to :ref to}` for each value
  - a `:reroute-from` site for each key. A key can't take a path edit, so a rewrite must dissoc and assoc.
- `rewrite-params` (`:159-176`) handles `:zones/:steps/:from`. It needs a `rewrite-table`:
  - rename: `{old to}` → `{new to}`, and `{from old}` → `{from new}`
  - when the new key already exists, keep the earlier entry
  - clear (nil): drop every entry whose key or value is the ref
- Then `cue-refs`, `effect-cells-using` and `chain-ref-usage` see Reroute's refs with no other change, and the zone catalogue and rig report count them.

**Audience** (`vibes/library.clj`)
- `stage-reaches?` (:151-156) gets `:reroute (boolean (some #(contains? groups %) (vals (:table params))))`: the to-refs it can send pictures to.
- `audience-cue?` (:124-130) checks only `(:zone-patterns cue)` through `pattern-reaches?`. Make it dispatch on effect-id too, so a cue's own Reroute to `:auto.laser/crowd-scanner` is caught.
- `place-audience` and `stage-rows` (:547-558) need a Reroute subject line, such as "(Reroute) can send pictures to the crowd (X) … take X out of its table".
- `zone-patterns/reach` (:242-252) has a Reroute twin: the known `vals` of the table.

**The editor**
- `views/components/parameter_controls.clj:415-431` `param-ref` is a single-ref menu-button built on `target-control/menu-model`. The Swap pair picker (:375-385) is already "ref ⇄ ref".
- A new `:ref-table` param type can be rows of `[from ▾] → [to ▾] ×` plus `+`, each picker a `param-ref` menu. Dispatch it at `parameter_controls.clj:555`, with a `:reroute` renderer in `effect_param_ui.clj:89,225` next to `pattern-visual`.
- The new-cell menu (`grid_cell.clj:360`, the `:map-cycle` item) is the slot for "New Reroute cell". `handle-new-cell` takes a `:reroute` style in place of `:map-cycle`.
- `reactions/stage-sources` (:217-222): Reroute has no `:step-on`, so nothing to add.

**Frames by key, before → after** (P, Q, R are frames; keys as the stage sees them)

| Table | Before | After | Why |
|---|---|---|---|
| `{:auto/left :auto/odd :auto/right :auto/even}` | `{:auto/left P :auto/right Q}` | `{:auto/odd P :auto/even Q}` | the old Left/Right → Odd/Even map switch |
| same table | `{:all P :auto/left Q}` | `{:all P :auto/odd Q}` | a key the table doesn't name stays: Reroute matches the literal ref, not the lasers it covers |
| `{:auto/left :all :auto/right :all}` | `{:auto/left P :auto/right Q :all R}` | `{:all (P ++ Q ++ R in key-order, each once)}` | the old Unison: collisions join (`rekey`) |
| `{:auto/left :auto/right :auto/right :auto/left}` | `{[:auto/left :group/beams] P}` | `{[:auto/right :group/beams] P}` | a union key maps ref by ref and is re-normalised |
| `{:group/gone :auto/left}` (group deleted) | `{:group/gone P}` | `{:group/gone P}` | an unknown ref is dropped from the table, so the stage is the identity |

The second row is the one to settle with the owner. Cues that draw to `:all` aren't moved by a Left→Odd Reroute, while a zone map moved `:zone/a` cues. Patterns whose lane is `[:auto/left :auto/right]` (Q1) emit `:auto/left` and `:auto/right` keys, so a Reroute after them works as a map switch did.

## 4. Risks

**Tests that pin zones but test the stage, not maps**
- `test/laser_show/routing/zone_remap_test.clj` uses `:zone/a…d` as plain refs, with `:known? (constantly true)` (:20-25), in about 25 deftests (`shift-and-swap-test`, `steps-light-their-zones-test`, `join-order-is-key-order-test`, `two-zone-step-is-one-union-key-test` …).
- They keep passing only while `targets/zone-ref?` and `compose/key-order`'s zone-first ordering exist. Rename them to `:auto/left`, `:auto/right`, `:group/c`, `:group/d`.
- `join-order-is-key-order-test` and `join-never-holds-a-frame-twice-test` need their expected order rechecked by hand, not by copying the new output.

**Other tests**
- `zone_patterns_test` `warnings-test`, `describe-test` and `reach-is-the-whole-lane-test` use zone lanes.
- `step_grid_test` `normalize-test` and `center-out-test` (:4 zone refs), and `step_grid_handlers_test` `open-makes-a-grid-from-the-pattern-test` (S-4's letters).
- `reactions_test` `zone-swap-and-shift-on-each-accent-test` (11 zone refs) and `lane-leaves-a-scanner-out-test`.
- `library_test` `cue-pattern-reach-is-audience-test`, `each-laser-counts-for-the-audience-test` and `lint-zone-pattern-rows-test`.

**Audience path**
- Removing the any-map branch of `audience-ref?` narrows what counts as audience only because zones disappear. Every remaining ref is checked as before.
- New Swap and Shift reactions over `:auto/left` and `:auto/right` can now reach a crowd laser directly. `reactions/lane` must screen them (§2), or a new reaction may sweep the crowd until the lint warns.
- Reroute adds a new way to reach a ref. `audience-fx?` and `audience-cue?` must count its to-refs before it ships.
- None of this touches the safety files in AGENTS.md.

**Saved keys and trigger actions**
- Saved: `:zone-map-cycle` items inside saved `:effect-chains`, and `:zone-patterns` params holding `:zone/*`. There's no migration, so old shows may hold dead refs.
  - `with-defaults` and the `:known?` filter make them identity or "no longer exists" warnings.
  - `open_sweep_test` will need its `[:zone-map-cycle]` fixture key removed.
- `persistent.clj` and `rig_file.clj` aren't in my area; not read.
- Trigger actions I saw: `:pattern-pad` and `:zone-step` (`events/handlers/zone_patterns.clj:96-100`). Both stay. The map pads' actions live in `events/handlers/zone_maps.clj` (not read).

**Keyframes**
- A `:table` map param under a keyframe animation: I haven't checked how keyframe interpolation treats a map value. Mark Reroute `:table` as not keyframable, or check `animation/keyframes`.
- `modulated?` (`animation/modulator_registry.clj:139-147`) ignores a map without `:type`, so a `{ref ref}` table resolves as itself.

## 5. Rough lines deleted

| File | Lines |
|---|---|
| `routing/zone_patterns.clj` | about −95 (cycle 72, warnings and fold 15, docs); +about 75 if `schedule-slot` and its helpers move in |
| `routing/zone_remap.clj` | about −12 |
| `animation/effects/zone.clj` | about −14 |
| `animation/effects.clj` | about −4 |
| `events/handlers/zone_patterns.clj` | about −4 |
| `events/handlers/effects.clj` | about −3 |
| `vibes/engine.clj` | about −2 |
| `vibes/library.clj` | about −60 |
| `vibes/reactions.clj` | about −1, plus about +4 for the Left/Right screen |
| `routing/step_grid.clj` | about −10 / +10 (the letters become laser refs) |
| Tests in my area | `zone_patterns_test` about −90; `library_test` about −120; `reactions_test` about −10; `effects_test` and `effects_coverage_test` about −25 |
