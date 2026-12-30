# Built: the `pure` lane

**Status:** Built, not merged (2026-12-30)   **Branch:** `test-audit-review/pure`, 24 commits on `73e58b915`

**65 tests fewer** (66 went, two of them became one table) and about 990 lines net: 154 added, 1,143 deleted. No change to `src/`. A 38 KB golden went too.

## Rows and fixes, each red on its break first

| Where | Break it was red on |
|---|---|
| `compose_test/side-is-kept-only-…`, two rows | `fan-out` takes the first entry's side; `merge-pictures` keeps the first side (nothing else caught that one) |
| `rig_test/ref-entries-test`, `:lost` | a group only a laser lists is left out |
| `library_test/reroute-to-the-crowd-…`, cue and cell | an effect with no `:reach` reaches its table's groups; for the cell, `stage-effects` lets it in too |
| `watchdog_test/stuck-hold-is-released-test` | one stuck key reports every held key |
| `show_clock_replay_test/live-master-caps-a-dimmed-…` | the effects grid dropped for a show with a look and no curves |
| `model_test`, solo, three lines | solo ignored; no guard for a solo of a deleted track |
| `model_test/playing-items-examples-test`, `:fx?` | every pass quiets the looks |
| `param_curves_test/stepped-and-curved-…`, `:bogus` | an unknown shape held at 0 |
| `region_test/cutting-a-bent-segment-…`, four named shapes | a named shape held, not bent |
| `timeline_handlers_test/effects-refuse-…`, `:note` | `:note` out of `no-light-types` |
| `warm_up_test/the-rigs-own-addresses-…` | no laser gets a dry session |
| `region_test`'s walk (in `26efed71f`, whose message leaves it out) | clips not overwritten; Delete Time leaving its clips; Consolidate leaving its own |
| the recording walk's fourth seed | the closing pass never taken at a wrap |

**`region_test`'s walk** is now `region-commands-keep-clips-apart-walk-test`: `walk/seeds "REGION_FUZZ"`, `walk/shrink`, ten commands, and it also checks each clip's length and that no two share an id. `scripts/sweep-walks rest --list` has it. It found no failure in seeds 1 to 60; its defaults are 42 and 1 to 4.

## Different from the brief
- **Seed 12, not 106,** in the recording walk's defaults. 106 stayed green on the closing-pass break: the walk's steps have changed since it was found. Of 1 to 40 and 106, seeds 12, 35 and 39 were red. The test 106 had become (09 F6) went.
- **01 F5** was gone already.
- **02 F3** needs no row: verify-5 confirms the cut as it is. The test is left for `handlers-views`.
- **04 § 3, 1 and 2:** only `model_test`. The two handler tests are left for `handlers-views`.
- Clash 4: the "all modes" block of `apply-interpolation-test` stays.

## Not cut
- `capture-playing-at-the-shows-beat-test` (verify-5 § 2.2).
- `contributions`, `cue-plan` and `split-sides?` in `routing/compose.clj` stay as the walks' reference.

## The light path, checked after the cuts
Eleven breaks at the end, all red in tests that stay: All left out of a laser's groups, or always in; Left and Right left out; a laser that is off kept; a cue's Reroutes ignored; an old report letting go of a new press; HIT tapping while recording; a stale fader slot; a show that never ends; take lanes playing; no steps in the snapshot.
- Only the engine walk catches the old report. Don't cut it.
- `vibes_desc_test/tap-menu-sections-name-their-role-test` must stay whole (clash 2): the roles' names are only there now.

## Tests run
Every changed namespace with `clj -M:warm`, and the walks and pins the cuts lean on (engine, takes, recording, registry, `effects_pin`): 0 failures. `docs-test`, `comments-test` and `or-defaults-test` green. kondo on `src test`: 0. The deslop pass found nothing to change. Not run: the full suite, any 200-seed sweep.

## Left for the integrator
Sweep `REGION_FUZZ` at 200 seeds with the others.
