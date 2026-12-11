# Survey: routing core, state, clock (zone maps removal)

Read at `7420d8e7` (branch `zone-maps-removal/plan`). Area: `routing/{targets,rig,zone_maps,refs,compose}.clj`, `services/{frame_service,show_clock}.clj`, `animation/show_time.clj`, `animation/effects/zone.clj`, `state/{domains,persistent,rig_file,history,extractors}.clj`, `events/show_lock.clj`, `events/handlers/{zone_maps,timing,input,triggers,history}.clj`, `events/handlers.clj`, `input/`, and their tests. Paths under `src/laser_show/` unless they start with `test/`.

## Headline findings

- **H1: the pattern pads depend on `zone_maps.clj`.** `zone-patterns/schedule-style` calls `zone-maps/schedule-slot` (zone_patterns.clj:404-414). `live-style` calls `zone-maps/due?` (zone_patterns.clj:393), and so does `show-time/pending-reports` (show_time.clj:378). Pattern pads stay, so before you delete the namespace, move `due?`, `window-s`, `beats-per-bar`, `switch-at`, `press-beats`, `clock-on?` and `schedule-slot` (zone_maps.clj:79-82, 111-150, 183-213, about 75 lines) out of it, into `routing/zone_patterns.clj` or a small `routing/pad_timing.clj`. Their tests move with them: `zone_maps_test` has the schedule-slot and switch-at cases.
- **H2: the zone stage ignores `:apply-zones`.** `run-zone-stage` calls `zone-remap/run-pattern` for every entry, whatever its `:effect-id` (frame_service.clj:313-327). `stage-patterns` takes every enabled item in a cue's `:zone-patterns` (frame_service.clj:303-311). Only `get-active-zone-effects` filters on `:apply-zones` (frame_service.clj:92). If you put a Reroute in `:zone-patterns` today, it runs as a zone pattern with defaults. The stage has to dispatch on the registered effect's `:apply-zones`, and Reroute has to return run-pattern's shape (`{:frames :step :f}`) so that `:fs` (the item-points rekey, frame_service.clj:533-541) and `:steps` still work.
- **H3: `:zones/set-default-target` lives in the zone maps handler.** It is the show's default target, which stays (zone_maps.clj handler:29-31, 257). It goes to `events/handlers/zone_groups.clj`, or to grid next to `:grid/set-column-target`. The event can keep its name or be renamed (for example `:zone-groups/set-default-target`). The `"zones"` route in handlers.clj:57, show_lock.clj:55 and history.clj:268 follow whatever name you pick. The view caller is zone_maps_panel.clj:33 (the views lane).
- **H4: the zone refs feed the step grid and the zone pattern defaults.** `step_grid.clj:129` and `:259` default new rows with `targets/next-zone`. The pattern defaults and the lane known? check read zones: zone_remap.clj:51, 348; zone_patterns.clj:96-103, 240. Q1 settles the defaults. The step grid's "next row" needs a decision: the next unused `:auto/*` group or laser ref? This is outside my area, so **owner/lane question**.

## 1. Delete

| file:line | what |
|---|---|
| routing/zone_maps.clj:1-347 | the whole namespace, minus H1's scheduling fns (move them). Its parts: built-ins, all-maps, map-by-id, map-or-default, zone-lane alias, cycle-on?, effective-map-id, commit, resume-cycle, cycling?, schedule, map-warnings, usage, next-custom-id |
| routing/targets.clj:53-97 | zone-index, zone-ref?, zone-ref, zone-letter, next-zone |
| routing/targets.clj:99-102 | has-zone? |
| routing/targets.clj:111-138 | zone-lane, goes-nowhere?, pin (the Pin menu goes with it) |
| routing/targets.clj:329-345 | zone-name |
| routing/targets.clj:361-366 | lane-text |
| routing/targets.clj:420-434 | named?, zone-runs |
| routing/rig.clj:89-92 | zone-index alias (compose.clj:35, 53 read it) |
| routing/rig.clj:388-424 | map-lanes, !each-laser, each-laser-lanes, rig-map (callers: subs.clj:1166-1176, vibes/library.clj:97-145, handlers/zone_maps.clj:91) |
| routing/refs.clj:312-321 | the `:zone-maps` ref place |
| animation/effects/zone.clj:37-46 | the `:zone-map-cycle` registration |
| animation/effects.clj:103-104, 541-544 | the `:select-map` key and its half of zone-stage-effect? |
| services/show_clock.clj:228-241 | cycle-step |
| services/show_clock.clj:278-279, 304 | the `cycle` and `map-id` bindings; `:routing (assoc :cycle cycle)` in the snapshot |
| animation/show_time.clj:372, 376-377 | the pending zone-map read; the `:show-clock/zone-map-due` report |
| events/handlers/zone_maps.clj:1-278 | the whole namespace, after H3 moves set-default-target. 18 events: `:zones/set-label`, `:zone-maps/{create duplicate rename set-lane add-lane remove-lane set-override set-past-lanes request-delete delete select use-now}`, `:zone-map/{pointer press schedule set-pad-bar clear-control}` |
| events/handlers.clj:11, 57-59 | the require and the "zones", "zone-maps", "zone-map" routes |
| events/handlers/timing.clj:25, 72-76, 93, 100, 202-206, 303 | commit-pending-switch (in stop and retrigger), handle-show-clock-zone-map-due and its case |
| events/handlers/triggers.clj:7, 52, 73-75 | the `:zone-map` action (docstring, quiet-action?, action-event) |
| events/handlers/input.clj:44, 371-373, 380 | the `:zone-map` action name and one-key type |
| events/show_lock.clj:56-59 | `:zone-map/*`, `:zones/set-label` and `:zone-maps/*` in the blocked set |
| events/handlers/history.clj:269-280 | the undo labels for those events |
| state/domains.clj:224-225 | `[:ui :zone-maps]` |
| state/domains.clj:291-292 | `[:config :zone-map-pads]` |
| state/domains.clj:425-450 | defstates `zones` (`:labels`), `zone-maps` and `zone-map` |
| state/domains.clj:631, 640, 641 | the persistent mapping rows for `[:zone-map]`, `[:zone-maps]` and `[:zones]` |
| state/persistent.clj:267-268 | the session reset of `[:zone-map :pending]` and `:cycle-paused?` |
| state/history.clj:344, 355-356 | restore-document's `zone-maps` and `zones` |

`input/` has no zone-map code: `grep zone-map src/laser_show/input` finds nothing. The only trigger-map action is `{:type :zone-map :target map-id-or-:cycle}` (triggers.clj:73; written by zone_map_pads.clj:93, read by subs.clj:1280, 1328, 1556).

## 2. Change (before → after)

- **targets.clj ns docstring** (:1-19): drop the zone paragraph (:10-12).
- **targets/names** (:318-328): `(names target-groups labels)` → `(names target-groups)`, no `:labels`. Callers: subs.clj:1159, 1457; vibes/library.clj:481.
- **targets/ref-name** (:347-358): drop the `zone-ref?` branch.
- **targets/short-name** (:407-417): drop the zone branch.
- **targets/target-text** (:372-385): `[names zone-map t]` → `[names t]`, with no " → lane" part: "Beams → Left" becomes "Left". 22 call sites across target_control, cue_chain_editor, parameter_controls, subs and zone_maps_panel.
- **targets/text-order** (:368-370): plain sort, no zone branch.
- **targets/grouped and badge** (:437-455): today `{:zones :pins}`, where `:pins` is "targets naming no zone". Once zones are gone, everything is a "pin". Before: `{:zones "A B" :pins "L/R"}`. After: one field, e.g. `{:refs "L/R"}`, or keep `:pins` and drop `:zones`. Grid cell badge CSS and views follow (views lane).
- **targets/badge-tooltip, cell-badge-tooltip** (:458-519): drop `zone-map` and `map-name`, and the "(map: …)" and "Pinned: ignores the zone map" lines. Just `(str/join " · " (map #(target-text names %) ts))`.
- **rig ns docstring** (:23-29): drop "the effective zone map … the map's lanes".
- **rig/routing-keys and routing-inputs** (:357-375): `[state map-id]` → `[state]`; drop `:zone-maps` and `:map`. Callers: show_clock.clj:208, frame_service.clj:120, zone_patterns.clj:259, contact_sheet.clj:241.
- **rig/routing** (:426-473): drop the `:map`, `:lanes`, `:overrides` and `:past-lanes` output keys, and the `zone-maps` arg.
- **rig/resolve-ref** (:476-488): becomes `(get (:refs routing) ref [])`.
- **rig/resolve-ref-for** (:490-499): `lane` is just `ref`.
- **rig/matrix's `:each-laser` row** (:590-626): **keep**. It is the group matrix's "every laser's own group" row, not the map. Say so in the plan, so nobody deletes it by name.
- **compose/ref-order, compare-refs and key-order** (compose.clj:34-66): drop the zone branch (class 0). Every key then sorts by namespace and name, so the docstring "zone refs first" goes too. Draw order is unchanged for any key without a zone.
- **frame_service/key-reaches** (:545-550): becomes `(rig/key-refs k)`. Drop the `zone-maps` require (:40). The ns docstring's "a zone's cell" (:607-608) goes.
- **frame_service/state-zone-ctx** (:118-120): `(rig/routing-inputs state nil)` → `(rig/routing-inputs state)`.
- **zone_remap/routing-ctx** (:342-350): `:known?` becomes `#(contains? refs %)`.
- **zone_remap/pattern-defaults** (:51) and **zone_patterns style defaults** (:96-103): `[:zone/a :zone/b]` → `[:auto/left :auto/right]` (Q1). Steps: `(cycle [[:auto/left] [:auto/right]])`.
- **refs ns docstring** (:14-20): drop the zone maps bullet. `replace-refs` docstring (:325-332): drop the "map lane … Past the lanes" clauses.
- **rig_file/rename-pins docstring** (:102-108): drop "the zone maps".
- **show_clock ns docstring** (:9-15) and its tick (:278-281): no map step. `routing-step` becomes `(rig/cached-routing cache (rig/routing-inputs state))`.
- **domains `:active-tab` doc** (:155): `:zones` stays (the tab), so nothing to change unless the tab is renamed.
- **persistent/checked-project-files docstring** (:118): drop `:zone-maps` and `:zones`.
- **history ns docstring** (:27): fine as is.
- **handlers/timing stop and retrigger** (:88-101): keep `commit-pending-style` only.
- **triggers and input one-key sets** (:52, :380): `#{:vibe :pattern-pad :zone-step}`.

## 3. Reuse for Reroute

- **Stage entry:** `frame_service/stage-patterns` (:303-311) collects a cue's `:zone-patterns` and the grid's zone effects. `run-zone-stage` (:313-327) is the per-tick, per-cue loop. Each entry already gets its own `output-errors` key, its try, and `:fs` for item-points. Dispatch there on `(:apply-zones (effects/get-effect (:effect-id effect)))` (H2).
- **Grid zone effects:** `get-active-zone-effects` (:82-93) already filters on `:apply-zones`, so a registered Reroute in an effects cell is picked up as it is.
- **The re-key primitive:** `zone_remap/rekey` (:214-228) joins frames that land on one key, in key order, each object once. The key fn is `permute-fn` (:261-267), which is exactly `{from to}` applied ref by ref: `(targets/normalize-target (map #(get table % %) refs))`. It is private and named for a bijection. Make it public, or add a `reroute-fn`. Reroute need not be a bijection: `{:auto/left :all}` collapses keys, and rekey's join already handles that.
- **Registration:** next to `:zone-pattern` in animation/effects/zone.clj:26-35: `{:id :zone-reroute :category :zone :scope #{:global} :apply-zones … :apply-transducer no-point-xf}`. The zone category and `zone-stage-effect?` (effects.clj:539-544) then keep it out of the point chain.
- **refs.clj places:** `pattern-params` (refs.clj:81-102) only walks `(= :zone-pattern (:effect-id item))`. Add the Reroute id. `param-sites` (:104-116) and `rewrite-params` (:177-195) need a table role covering both the keys and the values of `{from to}`. Two cases need a rule (write it in the plan):
  - a rename that merges two keys: keep the first in key order, or drop the entry;
  - a cleared `to` (nil): drop the entry, so that ref is no longer rerouted (not "send nowhere").
  Then `cue-refs`, `chain-ref-usage`, `replace-refs`, `rename-pins` and the rig report see Reroute refs for free (refs.clj:208-246).
- **Audience:** `vibes/library.clj:97-145, 481-530` (vibes area) checks a cue's zone refs against every map's lanes. Its replacement checks the Reroute `to` refs of the cells and cues in play. The zone pattern warnings (zone_patterns.clj:269-350) are the model for Reroute warnings ("to-ref has no projector", "reaches the audience").
- **Known refs:** `rig/known-ref?` (rig.clj:131-137) validates the table's refs in an editor.

## 4. Risks

- **Safety:** none of the files above is in the safety stage, and the routing stays upstream of it. A Reroute can send content to `:all`, or to an audience group the cue never named. That is "light reaching somewhere new" only relative to the cue's own target, which a zone map could already do. Still, ask the owner whether Reroute needs the audience confirm that vibes use (vibes/library audience-groups).
- **Goldens that pin zone behaviour:**
  - `test/laser_show/routing/zone_shows_test.clj` with `zone_shows/zones.edn` and `golden-426648c2.edn`: all of it is zones and five maps. Delete it.
  - `rig_shows/*.edn` (destination, item-zones, preview, selectors, starter, timeline): each carries `:zone-map {:active :map/left-right}`, `:zone-maps` and `:zone-map-pads`, but no zone refs. `rig_shows/golden.edn` should stay **byte-identical**: a good pin that the removal changes no routed output for shows that don't use zones. Strip the dead keys from the fixtures.
  - `timeline/pre_takes/golden.edn` (4 `:zone/a`, 3 `:zone/b`) and `show.edn`, and `test-resources/recorded-shows/recorded-show.edn` (2 `:zone/a`, 1 `:zone/b`; read by persistent_test:318, shows_handlers_test:1156, timeline/model_test:245): change their zone refs to `:auto/left` and `:auto/right`, and re-record the pre-takes golden on purpose.
- **Test vars that pin zones or maps** (count of matching lines in brackets):
  - *routing/rig_test:* zone-resolves-through-the-effective-map [17], resolve-ref-for-is-resolve-ref-for-one-laser [21], zones-past-the-lanes-reach-nothing [13], resolve-ref-callers-see-zones [7], unison-sends-every-zone-to-all, each-laser-lanes-are-cached-by-identity, zone-index.
  - *routing/targets_test:* zone-index-round-trip, zone-index-reads-what-the-pattern-did, zone-name, pin, runs-join-only-unnamed-zones, badge, ref-name. Plus zone refs as sample data in resolve-levels, explain-says…, normal-form, toggle-builds-unions, cue-refs-include-disabled-items, track-targets-walk-folders, press-items-draw-nowhere and group-passes-through: rewrite those with group refs.
  - *routing/zone_maps_test* (418 lines): delete, keeping H1's schedule-slot and switch-at cases.
  - *routing/refs_test:* past-lanes-is-a-ref-place, nothing-empties-a-lane-and-drops-an-override, z4-places-are-re-targeted (its map part); zone refs in the pattern tests.
  - *routing/compose_test:* example-j-zones-past-two-lanes-are-dark, example-i-unison-draws-every-zone-everywhere, key-order, compare-keys-is-key-order, and zone keys in example-a, step-grid-on-one-laser and others.
  - *routing/scale_test:* each-laser-map-lanes, shared-zones-at-100-lasers (uses `test_support/rigs.clj:40-50`'s `:map/custom-1`).
  - *services/frame_service_test:* frame-keys-ignore-the-map, preview-zones-count-for-their-lane; zone data in about 13 others.
  - *services/show_clock_test:* map-cycle-sets-the-effective-map, map-cycle-offset-shares-the-ticks-input, snapshot-names-the-effective-map, snapshot-carries-zone-steps-and-cycle, pending-map-is-effective-once-due, clock-writes-no-zone-map, due-switch-is-reported.
  - *state/history_test:* zone-map-active-is-live, zone-maps-and-labels-are-undoable.
  - *state/persistent_test:* zone-data-survives-save-and-load, show-reopens-on-its-map, pending-switch-is-not-saved, session-reset-clears-the-pending-switch, session-reset-clears-pads-and-pause.
  - *state/document_paths_test:* undo-document, rig-file-paths, project-zip-mapping, undoable-and-unsaved (the mapping rows).
  - *state/history_walk_test:* lines 170-171 (`:zones/set-label`, set-default-target).
  - *state/clipboard_test:* pasted-cue-keeps-its-zone-places.
  - *events/zone_maps_handlers_test* (434 lines): delete; move the set-default-target cases (:20-26).
  - *events/show_lock_test:* blocked-events-name-real-events (it fails if a removed event stays in the set).
  - *events/handlers/triggers_test:* zone-map-action-presses-the-map, zone-map-action-carries-the-input-time.
  - *events/handlers/input_test* [4 lines]; *animation/effects_coverage_test* (`:zone-map-cycle` coverage).
  - *test_support/contact_sheet.clj:20, 213, 241:* `effective-map-id`, `all-maps` and the cycle map. Contact sheets break until this is fixed.
- **Saved keys:**
  - project-metadata `[:zone-map :active]` (domains.clj:631);
  - content `[:zone-maps]` and `[:zones :labels]` (:640-641);
  - config `[:config :zone-map-pads]`, which is saved inside `:config` (`:document :whole`) and has no mapping row of its own;
  - `[:config :input :trigger-map]` entries of `{:type :zone-map}`.
  
  No migration (AGENTS § No Users). An old file's keys are read by the mapping only, so the removed rows simply go unread. An old `:zone-map` trigger action becomes an unknown type in triggers/action-event and does nothing. `:zone-map-pads` in an old config is dead data.
- **Open-sweep:** `open_sweep_test` [3 lines] has zone numbers in its fixture. Drop them with the keys.
- **Show lock:** after the move, check `:zones/set-default-target` (or its new name) is still blocked while the show is locked (show_lock.clj:55).

## 5. Rough lines deleted

| file | lines |
|---|---|
| routing/zone_maps.clj | −270 (moves about 75) |
| routing/targets.clj | −110 |
| routing/rig.clj | −55 |
| routing/refs.clj | −15 |
| routing/compose.clj | −8 |
| services/frame_service.clj | −6 |
| services/show_clock.clj | −25 |
| animation/show_time.clj | −4 |
| animation/effects/zone.clj | −10 (+10 for Reroute) |
| events/handlers/zone_maps.clj | −265 (moves about 10) |
| events/handlers/timing.clj | −14 |
| triggers.clj | −4 |
| input.clj | −5 |
| show_lock.clj | −4 |
| history.clj (handler) | −12 |
| handlers.clj | −4 |
| state/domains.clj | −32 |
| persistent.clj | −2 |
| history.clj (state) | −3 |

Tests: zone_maps_test −418, zone_maps_handlers_test −434, zone_shows_test −248 (and the fixture and golden). Large edits in rig_test, targets_test, compose_test, show_clock_test, frame_service_test and persistent_test: roughly −600 net.

Source total ≈ −850.
