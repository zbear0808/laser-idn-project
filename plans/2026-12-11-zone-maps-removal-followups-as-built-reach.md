# Zone maps removal follow-ups, lane C (reach): as built

**Branch:** `zmr-followups/reach`, from `871b5cd5`. **Item:** 3 of `plans/2026-12-11-zone-maps-removal-followups.md`.

## What changed

- `animation/effects/zone.clj`: each zone-stage effect registers `:reach (fn [state params] refs)`. Zone pattern's is `zone-patterns/reach`, and Reroute's calls `zone-patterns/reroute-reach` on its params. `register-effect!`'s docstring in `animation/effects.clj` documents the key.
- `vibes/library.clj`: `stage-reach` asks the registered `:reach`, and an id that isn't registered reaches nothing. `stage-effects` keeps the items that `effects/zone-stage-effect?` accepts, where it used to check `zone-patterns/zone-stage-ids`. `place-audience` finds the first ref in the reach that the audience sees, so the lint and the audience check now read the same list. The lint's fallback `[:crowd "the crowd's places"]` could only fire when those two disagreed, so it is gone. The effect's display name comes from its registration.
- The only lookup by id left in the library is `stage-words`: the lint's wording (`:its`, `:places`), how it names a place (`:place`: a zone pattern's Every laser, a Reroute's to), and the zone pattern's own `:warnings`.

## Tests

- Pins added at HEAD before the refactor, green there (`372d832c`): `vibes.library-test/zone-stage-reach-answers-test`. It covers a cue and a cell holding a zone pattern (Crowd listed, lasers only, off, `:from`, Every laser with the scanner out of All and in it), a Reroute (to Crowd, between lasers, from Crowd, off) and an unregistered id. For each it checks `audience-cell?`, `audience-fx?` and the lint's rows.
- Red, then green: `animation.effects-test/zone-stage-effects-register-their-reach-test` failed before `f808d289` with 1 failure and 2 errors (no `:reach`), then passed.
- Green after: vibes.library-test (31 tests; the default ZONES_FUZZ seed, plus `ZONES_FUZZ_SEED=20261203`), routing.zone-patterns-test, animation.effects-test, animation.effects-coverage-test, vibes.reactions-test, vibes.engine-test, comments-test, docs-test. kondo is clean and the reflection check passed.

## Deviation

With a one-laser rig whose laser scans the crowd, the lint now names Every laser's reach as the half (`(Left)`). It used to name the laser (`(Scan)`): `zone-patterns/reach` turns Every laser into the halves when there is one laser, and the old code read the lasers on its own. The audience answer is unchanged. `one-laser-every-laser-reaches-through-its-halves-test` pins the new text.

## Left alone

Other files still use `zone-patterns/zone-stage-ids`: `vibes/reactions.clj`, `routing/refs.clj`, `events/show_lock.clj` and `views/components/grid_cell.clj`. They are outside this lane.
