# As built: halve review P0, domain lane

**Branch:** `halve-review/p0-domain`, base `halve-review/integration` at daee4a3f. **Plan:** `p0-plan.md` § 3 domain.

## Commits

| Commit | What |
|---|---|
| 0c7d7dd2 | 31 trailing `(set! … false)` lines deleted (16 files in animation/, timeline/) |
| 15280642 | `resources/effect-presets/` and `effect_presets_test.clj` deleted (01 F3) |
| d63550bf | `triggers/janitor.clj` folded into `vibes/watchdog.clj`; `library/role-option?` private (04 K1-6, K1-2) |
| d8eb7a87 | Effect `:parameters` one map per line, Scale and Smart Size share theirs; `:timing`, `timing-modes`, `:ui-hints :params`/`:corners` and `:default-mode :visual` gone (04 K1-4, K2-3; cons. 03 F1, F8) |
| 04fc4556 | Modulator registrations as one table, `:per-point?` derived from having a compiler, shared Min/Max and timed prefixes (04 K2-2; cons. 03 F2, F3). A dump of the whole registry (maps, evaluators, compilers, cached defaults) is equal before and after; `per-point-modulators-are-the-compiled-ones-test` pins the derivation |
| 7becad71 | The five interpreted per-point evaluators call their compilers (`at-point`); the interpreted keyframe param uses `keyframes/calculate-spatial-position` and `calculate-interp-factor` (cons. 03 F6, F7) |
| 6ab9c9d8 | `effects_pin_test`'s phase 2 as-before copies deleted; `mod-double-is-core-mod-test` kept (07 K3-1) |
| 2f26bb5f | `takes_pin_test` keeps only its normalize test; `pre_takes/golden.edn` deleted; `docs/RECORDED_SHOWS.md` line 5 updated |
| 77626a9b | `model_test`'s legacy window copy becomes a table |
| 00529f33 | 14 modulation wave/once tests as one table; helpers private (07 K3-2) |
| e65cf50c | Six 1e-9 `close?` copies use `test-support.timeline-close`; show-time's vibe state is `vibe-starter/state` (07 K2-3 F8, F12) |
| aa035e7d | Keyframe spatial positions and interpolation ends as tables |
| 1a98a1ae, 85274c23, 0be489ed, af688e3a, a8b2eaa0 | Docstring cap (ns 5, var 3) in every owned src and test file; two test ns docstrings deleted |

## Tests run

- Every owned namespace: `clj -M:mac-arm:test laser-show.animation laser-show.routing laser-show.timeline laser-show.vibes laser-show.triggers laser-show.djlink laser-show.test-support.contact-sheet`: 1,094 tests, 717,158 assertions, 0 failures (includes `rig-shows-test`, `effects-pin-test`, `registry-property-test`, the default-seed walks).
- `laser-show.comments-test`, `laser-show.docs-test`, `laser-show.events.registries-handlers-test`: green.
- UI: `laser-show.ui-test.modulator-editor-test` (headless): 21 tests, green.
- `clj -M:strip-comments --check <owned paths>`: prints nothing.
- kondo `src test scripts` at warning: 0/0. `clj -M:mac-arm:reflection`: passed, baseline unchanged.

## Contact sheets (rule 4)

`debug-output/domain-sheets.clj` (gitignored) sheets the starter show's cells [0 0], [4 0], [5 0] and four cells with Scale, Smart Size, Hue Shift, Set Hue, Rotation, Translate and Set Color under pos-x, radial, angle, point-index, sine, triangle, square, sawtooth and a pos-x keyframe animation. Before: `debug-output/domain-before-*.png` (at 0c7d7dd2's tree, before d8eb7a87); after: `debug-output/domain-after-*.png` (after 7becad71). All seven pairs are byte-identical (`cmp`). No later commit changes src code.

## Lines (non-blank, `.clj`/`.edn`)

| Path | Before | After |
|---|---|---|
| src animation | 7,604 | 6,137 |
| src routing | 2,645 | 2,327 |
| src timeline | 6,330 | 5,781 |
| src vibes | 1,897 | 1,679 |
| src triggers | 165 | 152 |
| src djlink | 182 | 147 |
| resources/effect-presets (edn) | 102 | 0 |
| test (owned dirs + contact_sheet.clj) | 25,804 | 24,964 |
| **Total** | **44,729** | **41,187 (−3,542)** |

## Deviations

- **K1-2 test-only vars:** only `role-option?` made private. `list-effects`, `keep-mask`, `ilda/encode`, `compose/split-sides?`/`cue-plan`/`build` and `tap-tempo/beats-per-minute` are called by many tests, several in other lanes' files (subs_test, registries_handlers_test, compact_editors_test, timing_handlers_test); deleting them makes those tests longer and less exact. Their docstrings are capped instead.
- **F5 (per-point fallback)** is the plan's K1-3, marked needs evidence: not done, though § 3's F-list names F5.
- **F12 (`modulator_defs.clj` into the registry)** not done: its caller is `events/handlers/modulator.clj` (events lane).
- **F6:** `at-point` checks the context fields each original evaluator checked (`[:x]`, `[:y]`, `[:x :y]`, `[:point-index :point-count]`) so partial contexts still give `:min`.
- **Walk `replay` copies (07 K2-3 F3)** not merged: the shared home is `test-support/walk.clj` (events lane), and the four copies differ in arity and redefs; saving ~10 lines.
- `colors_test` table skipped (≤6 lines).
- Docs edited: `docs/RECORDED_SHOWS.md` line 5 (the takes pin).

## Left

- `vibe-starter/state` copies in events-lane tests (9 sites, `rg apply-starter-vibes`).
- `:timing :static` on the test effect in `backend/multi_engine_test.clj:441` (devices lane) is now an unread key.
- `.agents/skills/review-plan/SKILL.md:29` still names `resources/effect-presets/**` (tooling lane).
