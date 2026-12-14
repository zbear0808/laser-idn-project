# As built: lane finite (tech-debt Phase 1)

Branch `tech-debt/finite`, base `tech-debt-review/review` (b151dc39). Scope: 00-overview themes 1 and 2, 02 Q1–Q4 and M1–M3, 03 Q1–Q2, and the safety copies per Q2.

## Commits

| Commit | What |
|---|---|
| c7ee287f | `laser-show.common.text` (alias `words`, added to kondo's consistent-alias): `count-text`, `whole-long` (moved from `views.components.text`), `number-text` (one, reads `whole-long`), `owners-text` (one, 3-arity, nil for none). `zone_groups/plural` and `owners-text`, `rig_report/owners-text`, and both `number-text` copies are gone. `rig_file/owner-counts` now always carries `:cues :effect-cells :shows`, so `rig_report` tests `pos?` and drops its `(or n 0)`s |
| 07203b4d | `vibes/rotation` `setting` → `cue-timing/finite-or` (new, unboxed); `fit_guard/clamped` deleted, settings read with `cue-timing/finite-in` (now unboxed too); a whole `:min-fps` stays a long |
| 7cfbf964 | `events.helpers/finite-number?` deleted; its 10 callers call `cue-timing/finite` |
| 4bb79d5d | `animation/safety.clj`: the private `finite-number?` → `cue-timing/finite`. `Safety-reviewed` trailer |
| 62c45071 | `idn/frame_rules.clj`: the private `good-value?` → `cue-timing/finite`. `Safety-reviewed` trailer |
| ff74aa3c | `laser-show.output.fields`: `port`, the one port field spec (IDN and LSPS add their `:default`), and `whole-in-range`, which reads a spec's `:min`/`:max`. The projector handler, LSPS `check-config`, `commit-field/parse-port` and `output.driver`'s `:int` coercion all call it |
| bbb107a0 | `output.driver/addon-title` with an explicit fallback; the copies in `subs` and in the addons handler are gone |
| ffff3d84 | `views.tabs.shows`: its private `count-text` is now `summary-text` (02 F9) |

## Tests run (focused only)

- Red, `common.text-test`: with the routing copy of `number-text`, `##Inf`, `##-Inf` and `1e19` threw `Value out of range for long` (3 errors). Green after it reads `whole-long`.
- Red, `rotation-test/due-allocates-nothing-when-idle-test`: `(double (or (cue-timing/finite v) default))` allocated 240,848 bytes over 10,000 calls (the limit is 4,096), because `finite` boxes a Double for a long. Green with `finite-or`.
- Green: common.text, zone-groups-handlers, rig-file, rig-handlers, views.dialogs.registry, routing.zone-patterns, zone-pattern-editor, step-grid, load-warning, modulator-param-control, projector-handlers, fit-guard, vibes.rotation, cue-timing (with a new `finite-or` test), routing.compose, chain-params/keyframe/modulator handlers, safety, safety-as-before, test-pattern, frame-rules, frame-rules-as-before, output.fields (new), output.driver (a new `addon-title` test), lsps, idn.driver, commit-field, output-sync, osc-settings, addons-handlers, subs, comments, docs.
- `perf.scorecard-test` (allocation, not timing): green. projector-frame used 10,074 bytes against a 10,098 baseline; I set no baselines. The other JVMs on the machine were busy.
- UI headless: `ui-test.rig-report-test` (9 tests), `ui-test.addons-settings-test` (6 tests), both green.
- kondo `src test scripts` at `--fail-level warning`: clean. Reflection check: passed (24 warnings, at the baseline).

## Deviations

- **`animation/effects.clj:197` `nan-number?` is left as it is.** It isn't a finite check: it looks only for NaN, and its message says "is not a number (NaN)". `cue-timing/finite` would also report ±Inf under that message.
- **Test expected values changed** (none of them safety tests): the rig-report owner rows in `rig_file_test` (12 maps), `rig_handlers_test` (1) and `registry_test` (1) now carry `:effect-cells 0 :shows 0`. The owners-text assertions moved from `zone_groups_handlers_test` to `common/text_test`. The `whole-long` tests moved from `views/components/text_test.clj` to `common/text_test.clj`.
- **fit guard:** a whole double `:min-fps` (for example 30.0) now comes back as the long 30. Before, only integer input stayed a long.
- **Port check:** the handler and the views read the shared `fields/port` spec that the IDN and LSPS descriptors are built from, not each projector's descriptor in state. That spec is the descriptor's field, and test states that have no `:drivers` keep working.
- **02 Q4, not done.** The three `now-ms` wrappers are test seams (`djlink_adapter_test` redefs `djlink/now-ms`): a shared reader would make a redef reach every caller. The clamp copies are one-line `Math/clamp` partials with no logic that could drift apart. `layout/clamp` differs from `Math/clamp` and from `u/clamp` when lo > hi, so swapping it would change behaviour.
- **Deslop:** I ran it over the diff and found nothing to change. The `Double/isFinite` check left is the one in `cue_timing`, the helper's home. The `or` in `addon-title` is a fallback chain named in its docstring.

## Left

- `events.helpers` still has to move to `common/` and gain a kondo ban (Phase 2, dependency gaps).
- Other hand-made finite checks: `timeline/recording.clj:1304`, `:1477`, `timeline/model.clj:282` and `timeline/replay.clj:204`. The reports rate these Low, on doubles; they weren't in this brief.
- Two test-only copies, `test/.../recording_driver.clj` `finite-number?` and the pinned `safety_as_before.clj` copy, were left alone.

**Integration (2026-12-13):**
- A whole `:min-fps` now reads as a long: a saved `20.0` comes back as `20`.
- `whole-in-range` treats a bound that isn't a number as no bound.
- `addon-title` skips a blank `:name`.
- `number-text`'s docstring now says what it does with numbers past a long.
