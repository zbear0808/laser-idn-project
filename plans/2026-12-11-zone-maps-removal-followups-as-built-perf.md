# Zone maps removal follow-ups, lane D (perf): as built

**Branch:** `zmr-followups/perf`, from `9844be5d`. **Item:** 4 of `plans/2026-12-11-zone-maps-removal-followups.md`.

## What changed

- `test/laser_show/perf/scorecard_test.clj`: a new row, `zone-params` (`0afc31dc`). Each call runs `effects/resolve-effect-params` twice, once on a Reroute with a two-row table and once on an Alternate zone pattern (`zone-patterns/preset-instance`), as the render's zone stage does for each zone-stage effect on every tick. No earlier row covered this: none of them had a zone-stage effect or an effect with a `:modulatable? false` parameter. The row's floor is 0, so the report prints `-` where it would print a ratio, instead of dividing by zero.
- `animation/effects.clj`: `register-effect!` now works out the keys of an effect's `:modulatable? false` parameters once, when the effect is registered, and keeps them in its metadata as `::fixed-keys`, next to `::number-specs`. `resolve-effect-params` reads them from there. The private `fixed-param-keys` is gone (`5592ba4a`).

## Numbers

These are bytes per call with escape analysis off (`clj -M:mac-arm:test scorecard`), measured on macOS arm64 (Apple M1, Homebrew JDK 25.0.5).

| metric | before | after |
|---|---|---|
| zone-params | 5,914 | 4,754 (−19.6 %) |

No other metric moved. `resolve-effect-params` has only one caller, the zone stage in `services/frame_service.clj`, and no other row runs it. The baseline was lowered in the same commit as the change. The runner's `Machine:` line listed another busy JVM that started up while the scorecard ran. These numbers are allocation counts, not timings, and they came out the same byte for byte on each rerun.

## Tests

All green after the change: animation.effects-test, animation.modulation-test, animation.registry-property-test, services.frame-service-test, routing.zone-remap-test, timeline.automation-test, the scorecard, comments-test and docs-test. kondo is clean, and the reflection check passed.

## Deviations

None. The change makes the code simpler too: the function is gone, and the keys are cached in the same place as the other values cached at registration.
