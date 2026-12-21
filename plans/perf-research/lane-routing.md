# Lane: routing (step 1, :warn-on-boxed)

All 11 `src/laser_show/routing/` namespaces now set `*warn-on-reflection*` and `*unchecked-math* :warn-on-boxed` (compose.clj already had the first).

| file | boxed warnings before | after |
|------|----|----|
| compose.clj | 11 | 0 |
| rig.clj | 15 | 0 |
| step_grid.clj | 19 | 0 |
| target_steps.clj | 7 | 0 |
| targets.clj | 2 | 0 |
| pad_timing.clj | 1 | 0 |
| refs, reroute, rig_check, zone_effects, zone_remap | 0 | 0 |

Reflection: none in routing before or after; baseline unchanged (no routing entries).

Fixes: `long`/`double` coercions on counts, `mod` results and map values; `^:const` on `track-cache-size`, `cache-size`, `min-box`, `window-s`; `line-cells` coerces cells to long and divides in double (Math/round of an exact ratio and of the correctly rounded double quotient agree for these small ints, including .5 ties).

Behaviour note: `:warn-on-boxed` makes `+ - * inc dec` unchecked on longs in these files; every such operand here is a count, index or grid cell (bounded to 64 steps / small rigs), so no overflow is reachable.

Tests: `clj -M:mac-arm:test routing` (216 tests, 0 failures), pad-timing; kondo src test 0 warnings; reflection check passed.

Not touched: safety-stage files (none in routing).
