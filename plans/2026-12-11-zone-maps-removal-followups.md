# Zone maps removal: what it left

**Status:** In progress (2026-12-11: lanes A-C running, D after them)   **Last verified against:** `4b47010f`
**Depends on:** none   **Supersedes:** none   **Related findings:** the zone maps removal's reviews (read them at `4b47010f:plans/2026-12-11-zone-maps-removal/`)

## Start here

Lanes (integration branch `zmr-followups/integration`): A `zmr-followups/screenshots` item 1; B `zmr-followups/views` items 2 and 5; C `zmr-followups/reach` item 3; D `zmr-followups/perf` item 4, alone on the machine after A-C merge.

Zones, zone maps and Map cycle are gone and Reroute is in (landed on master; the plan is deleted, read it at `4b47010f:plans/2026-12-11-zone-maps-removal/00-plan.md`). These are what its lanes and reviews left, none blocking.

1. **Screenshots:** `docs/images/zone-groups.png` still shows the maps panel and `docs/images/perform.png` the ZONE MAP row (README.md:104, :207; the alt text is already fixed). Re-shoot both from a test-mode copy of the app (plorer), as `5eea4363` did.
2. **Hex literals** on lines the removal rewrote: `src/laser_show/views/components/preview.clj` `"#808080"` ×3 (review-ui #6; they were on master before).
3. **One reach per effect:** `vibes/library.clj` branches on the effect id in four places (`:zone-pattern`, `:reroute`); a `:reach` fn in each zone effect's registration would make it one (review-quality N1).
4. **`fixed-param-keys`** is rebuilt on every per-tick resolve in `animation/effects.clj` (review-quality N6); cost *unverified*: quote the allocation scorecard before changing it.
5. **The Reroute editor's pane** in the effect window sizes to its content and is cut short when its hint wraps; the hint no longer wraps (`4b47010f`), but any taller content would scroll in an 800×550 window. A min height for the zone-stage visuals, if it comes back.
