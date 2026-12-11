# Zone maps removal: survey brief (batch 1)

Read-only survey for the plan `plans/2026-12-11-zone-maps-removal/00-plan.md`. Worktree `/Users/zubair/Documents/github/laser-idn-worktrees/zone-maps-removal`, branch `zone-maps-removal/plan`, base origin/master `c738c61e`. Don't edit any file but your report.

## The owner's decisions (all answered)
- Remove **zones** (`:zone/a`, `:zone/b` …, the refs a cue can target that a zone map resolves) and **zone maps** (`routing/zone_maps.clj`, the active/pending map, map pads, the maps panel, custom maps with `:lanes` `:overrides` `:past-lanes`, Each laser) entirely, and the **Map cycle** effect (`:zone-map-cycle`). No migration: AGENTS.md § No Users Yet (old shows needn't open).
- Keep: the rig, automatic groups (`:all`, `:auto/*`, `:auto.laser/<id>`), custom zone groups, targets (one ref or a union), inheritance, halves, every zone pattern style, pattern pads, the safety stage (untouched).
- Q1: a zone pattern's default lane becomes `[:auto/left :auto/right]` where it is `[:zone/a :zone/b]` today.
- Q2: NEW **Reroute** effect: a table `{from-ref to-ref}` on a cue's `:zone-patterns` or in an effects-grid cell, run in the zone stage (`routing/zone_remap.clj`), e.g. `{:auto/left :auto/odd :auto/right :auto/even}`. It replaces what a map switch did.
- Q3: delete the Perform tab's map pads (no shortcut replacement).
- Q4: implementation starts after `shrink-review/integration` lands (it edits zone_patterns, zone_remap, zone_maps_panel, zone_pattern_editor).

## What each report holds
For your area, list every place that exists only for zones or maps, or branches on them, with `file:line` and one line of what it does:
1. **Delete**: whole namespaces, fns, defs, state keys, events, effects, subs, views, CSS, tests.
2. **Change**: code that keeps living but loses a zone branch (say what it becomes, as data where you can: before → after).
3. **Reuse for Reroute**: what the Reroute effect plugs into (the zone stage's entry points, the effect registry, the editors, `refs.clj` places, audience checks), with `file:line`.
4. **Risks**: tests or goldens that pin zone behaviour (name the test vars), the safety or audience paths a change brushes, saved keys in `state/persistent.clj` / `state/rig_file.clj`, trigger-map actions `{:type …}` that switch maps.
5. Counts: lines deleted (rough) per file.

Cite only what you have read. Write your report to the path your brief names, plain markdown, under 250 lines.
