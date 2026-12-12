# Zone maps removal P2: as built

**Branch:** `zone-maps-removal/p2`, from `9f17e36d`. Core and UI in one lane (the §10 split was dropped).

## Commits

| Commit | What |
|---|---|
| `96f35a83` | Zones, zone labels, zone maps (built-in and custom, active/pending/cycle pause), the map pads and CYCLE, the Zones tab's maps panel, Each laser and the Map cycle effect removed everywhere. Deleted whole: `routing/zone_maps.clj`, `events/handlers/zone_maps.clj`, `views/components/zone_map_pads.clj`, `views/components/zone_maps_panel.clj`, their tests, `zone_shows_test` and its fixtures. `routing-inputs [state]`; the routing is `{:refs :by-laser :outputs}`; `resolve-ref` is the plain lookup; `compose/key-order` sorts every ref by namespace (none first) and name. `targets/names [groups]`, `target-text [names t]`, `badge → {:text}`, `badge-tooltip [names targets]`, `cell-badge-tooltip [names b]`. Q1: presets, `pattern-defaults` and Swap's fallback are `[:auto/left :auto/right]`. Q5 A: `step-grid/next-row [params lasers]`, `grid-rows`/`as-grid [refs lasers]`, `became-zones` → `became-rows`; the step grid sub gives `:next-row`, and + Row is disabled when it is nil; the Every laser note names the rows. Q7: Target menu is Inherit, All, GROUPS, Combine; pin and its hex literals gone. `redraw-blink!` (pending half) moved to `switch_pad.clj`; `.zone-map-strip-label`/`.zone-map-row-title` → `.switch-pad-*`. `#target-chip-show` moved to the Zone Groups tab (`zones/show-default`). `subs/ref-usage` is `{:cues :shows}`; `zones-tab/usage-text` gone (`cue-usage-text` serves). `vibes/library`: `audience-ref?` inlined as `contains?`, map/cycle rows gone. `frame_service/preview-data` is `[cues]`/`[cues composed]` (routing was only read for zone lanes). `targets/short-name` and `switch-pad/pending-text` made private (deslop: their only callers are in their namespace now). Fixtures: rig_shows `*.edn` (not golden), `resources/default-show/`, `pre_takes/show.edn` + `golden.edn` and `test-resources/recorded-shows/recorded-show.edn` (`:zone/a`/`:zone/b` → `:auto/left`/`:auto/right`). |
| `bd4fefea` | `reactions/lane` screens Left/Right against the audience groups as it screens lasers; one side left is too few, so `zone-hint` greys it and `add-to-vibe` makes none. |

## Red runs

- `routing.step-grid-test/next-row-is-left-right-then-each-laser-test`: written with the new code; red recorded by stubbing `next-row` to ignore the lasers (3 failures), then green. The old `next-row` (zone letters) couldn't be kept beside the new arity, since `targets/next-zone` went in the same change.
- `vibes.reactions-test/zone-swap-over-left-right-leaves-a-crowd-side-out-test`: 6 failures against `96f35a83`'s `lane`, green at `bd4fefea`.
- `routing.targets-test/no-zone-refs-in-src-test`: green from the start (written after src was clean).

## Tests run (green at `bd4fefea`)

- Unit, one batch of 70 namespaces (every changed test ns, plus `pad-timing-test`, `vibes.engine-test`, `comments-test`, `docs-test`): 1412 tests, 235254 assertions, 0 failures; then `persistent-test`, `timeline.model-test`, `views.zones-desc-test`, `show-clock-test`, `takes-pin-test`, `shows-handlers-test`, `registry-property-test`, `reactions-test`, `subs-test`, `events.handlers.vibes-test`, `library-test` again after their fixes: 0 failures.
- UI headless: `zones-test`, `zone-patterns-test`, `step-grid-test`, `preview-test`, `keyboard-trigger-test`, `compact-editors-test`, `rig-report-test`, `timeline-editor-test`, `grid-test`, `main-window-test`, `vibes-test`: 0 failures.
- kondo `src test scripts --fail-level warning`: 0/0. Reflection check passed (no baseline change).
- `rig_shows/golden.edn` byte-identical (md5 `e53374045857907abf49fa4f5e6ed8c2` before and after; `rig-shows-test` green). `pre_takes/golden.edn` only had its cue keys renamed; every laser hash is unchanged and `takes-pin-test` is green.

## Deviations

- Two commits, not one per topic: deleting `zone_maps.clj` and `targets/zone-ref?` breaks every reader at once, so the removal can't compile in smaller steps. The tightening is its own commit.
- `pre_takes/show.edn`, `pre_takes/golden.edn` and `recorded-show.edn` changed here (P4's list): `takes-pin-test` failed with `:zone/a` routing nowhere. Only the refs and the golden's cue keys changed.
- `resources/default-show/*.edn` lost `:zone-map`, `:zone-maps`, `:zones`, `:zone-map-pads` (`default-show-round-trips-test`).
- `zone-patterns/fold-text` kept (minus Unison and goes-nowhere); a group no laser is in reads "Graphics nothing" as before.
- Legacy tests (an old `{:type :zone-map}` binding doing nothing, `get-effect :zone-map-cycle` nil) not added (No Users Yet).
- Tests that pinned zone behaviour and had a group meaning were rewritten over groups rather than deleted: `vibes.library-test` audience fuzz (a ref is audience exactly when the routing reaches the scanner), `scale-test` shared groups, `compose-test` fold tables over Left/Right/Odd/Even with Crowd/Graphics as groups no laser is in, `show-clock-test` fader tick input (Map cycle offset part gone), `whole-map-reads-test` over `pattern-pad-row`, `child-context-retention-test` (a new group reaches a pattern's places picker).
- No contact sheet: the plan gives it to the integrator (§8).

## Grep

`rg -n "zone-map|:zone/[a-z]|zone-ref\?|map-cycle|zone-maps" src test dev` finds nothing. Intentional near-misses: `targets-test/no-zone-refs-in-src-test`'s regex literal, `frame_service`'s `merge-key-frames` (renamed from `merge-zone-maps`, a map of zone frames), `ZONES_FUZZ` seed names.

## Left for later

- P3 (Reroute) as planned; `events/handlers/step_grid.clj` `with-first-pattern` still checks `:zone-patterns` empty (P1's note).
- P4: README, `docs/RECORDED_SHOWS.md:37`, screenshots.
- `subs/preview-show-labels?` docstring says "zone labels" (the preview cell's label, not zone names); left.
