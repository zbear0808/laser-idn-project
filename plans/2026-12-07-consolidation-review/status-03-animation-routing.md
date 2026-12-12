# Status at HEAD: 03 animation/routing

**Read at:** `60f1626e` (origin/master), worktree `consolidation-status`. *Read* and `rg` throughout; *Ran* a Python count of `:parameters` vector lines (`/tmp/st03/params.py`) and of the modulator registration block. No tests or lint run. Paths are under `src/laser_show/` unless they start with `test/` or `resources/`.

## 1. Summary

Of the 19 findings, F9, F10, F13 and F16 are done or almost done: dead-code wave D1 (`90869347`, `b48b2f09`, `7c5ccf50`), `725ab8e8`, and the zone-maps removal (`96f35a83`, `34cb5e0e`, `d68fbd6f`). Together they took about 110 src lines. What that work removed was the dead code and the zone-map routing (`zone_maps.clj`, `:select-map`, `run-stage`). The **registration boilerplate** and the **modulator-side copies** are all still open, and the ease-curves land made F2 bigger: it added three more `register-modulator!` calls. **Open saving at HEAD is about 530 src lines and 30 test lines of real consolidation, plus about 200 lines of formatting only (F1).** Another 234 resource lines and 99 test lines go if the owner deletes the effect presets (Q4). Four of the items are on the 60 Hz path and need the scorecard plus a contact sheet: F4, F5, F17 and F9's leftover.

## 2. Findings

| Id | Status | Evidence at HEAD | Open saving | Waits on |
|---|---|---|---|---|
| F1 one param map per line | still open | 44 maps over 244 lines in `effects/*.clj` (counted; zone.clj's map moved to `zone_patterns`). Scale and Smart Size are still identical: `effects/shape.clj:29-47` and `:109-127` | ~200 src (formatting) | do it in one commit with F8, after `zmr-followups/reach` and `param-automation/p2` land (both edit `effects.clj`; reach also edits `effects/zone.clj`) |
| F2 modulator table, `:per-point?` derived | still open, **grew** | `modulators.clj:137-362`: 226 lines, **21** calls (ease-in, ease-out and ease-in-out were added by `8c39af95`), 6 `register-compiler!`. The restated `:or` is still at `modulator_registry.clj:79-81`; the compilers are at `modulator_evaluators.clj:474-485` | ~185 src (21 entries as ~40 lines) | nothing; better done before protocols P3 adds `:dmx` (proposed plan) |
| F3 min/max and timed prefix | still open | `modulators.clj:40-135`: 13 min/max pairs; wave, square and random share a 6-entry prefix. `modulator_defs.clj:31,34` and `views/components/modulator_param_control.clj:239` still hard-code ±10 | ~30 src | nothing |
| F4 generators' `:or` and kwargs layer | still open | `generators.clj:44-212`: 9 `:or` blocks of 43 lines (`awk`), `:center` never passed, wrappers at `:214-239`; `presets.clj:167-179` has two `generate-frame` fns; `services/frame_service.clj:179-180` | ~80 src, ~3 test | 60 Hz evidence (scorecard and a preset contact sheet); one agent alone on the machine |
| F5 dead per-point fallback | still open | `effects.clj:589-594` branch, `base-context` `:310-314`, `:base-ctx` `:321`, docstring item 4 at `:558`; `modulation.clj:77-112`; tests `effects_test.clj:367-392,523`, `modulation_test.clj:883-884` | ~50 src, ~20 test | 60 Hz evidence (scorecard) |
| F6 interpreted per-point evaluators copy compilers | still open | `modulator_evaluators.clj:189-234` against `:318-382`. verify-c's caveat still holds: each type needs its own "has a point" check | ~25 src, ~5 test | F5 first |
| F7 spatial position and interp factor copied | still open | `modulator_evaluators.clj:236-264` against `keyframes.clj:31,99-127,167-185` | ~30 src | nothing (do it with F5/F6) |
| F8 effect metadata nothing reads | still open | `:timing` 21 lines in `effects/*.clj`, `timing-modes` at `effects.clj:45-50`, `:pre` at `:132`, docstring line `:106`; `:ui-hints :params` at `shape.clj:46,126,163,195`; `:corners` at `:295-298`; 10 `:default-mode :visual`. Only `effects_test.clj:634` reads `:timing` | ~47 src, ~10 test | the same two lanes as F1 |
| F9 `time.clj` dead fns | **done** (`90869347`) except the leftover | `period->frequency` is **not** dead: `time.clj:104` calls it (verify-c was wrong). Leftover: `calculate-loop-mode-phase` (`modulator_evaluators.clj:25-27`, 4 call sites) and the `eval-sine`/`-triangle`/`-sawtooth` triple (`:88-101`), which could become a `wave-evaluator` like the new `ease-evaluator` (`:82-86`) | ~12 src | per modulator, so the effects-pin digest must stay the same |
| F10 re-exports | **mostly done** (`b48b2f09`; `zone-index` and `zone-lane` went with `96f35a83`) | still there: `rig/key-refs` at `rig.clj:82-85`, called from `compose.clj:110,256` and `frame_service.clj:565`. `compose.clj` doesn't require `targets`, so removing it is net ~3 lines | ~3 src | nothing; low value |
| F11 six tree walks | still open | `chains.clj:100-161` (`collect-all-ids`, `collect-descendant-ids`, `count-items-recursive`, `stored-effect-content`'s `leaves`), `item_tree.clj:32-43` | ~25 src | tech-debt/02 P4 also edits `chains.clj` (ids; plan, not running) |
| F12 `modulator_defs.clj` | still open | 35 lines; one caller, `events/handlers/modulator.clj:35,52,116`; stale docstring at `modulators.clj:2-11` | ~15 src | nothing |
| F13 test-only fns | **mostly done**: `can-add-group-at-path?` and `run-stage` (`7c5ccf50`), `any-param-requires-per-point?` (`725ab8e8`) | still there: the 3-arity of `resolve-params-global` at `effects.clj:482-483` (only the redef at `registry_property_test.clj:279` uses it). `list-effects` at `:146` and `compose/cue-plan` at `:171` are the owner's seams | ~3 src, ~1 test | none (the seams are the owner's call) |
| F14 small copies | still open | `modulation.clj:208-214` against `reg/get-static-value` (`modulator_registry.clj:149-160`); the `align-global-clock-phase` wrapper at `cue_timing.clj:95-102`; the trace fade at `effects/intensity.clj:88-99`; `presets.clj:156-160` against `effects/default-params` at `:69-73`; `:boolean` against `:bool` (`views/components/parameter_controls.clj:569`; but `modulator_param_control.clj:278` and `driver_fields.clj:47` key on `:boolean`) | ~18 src | the `:bool` spelling touches 01 views |
| F15 unused effect presets | still open | `resources/effect-presets/`: README 132 + 102 EDN lines; `effect_presets_test.clj` 99 | 234 res, 99 test | **Q4** (and BL-19) |
| F16 `:apply-zones`/`:select-map` fns as flags | **done** (`34cb5e0e`, `d68fbd6f`; `:select-map` gone with `96f35a83`) | `:run-zones` is now both the marker and the fn the stage calls (`frame_service.clj:319`, `effects.clj:600-604`) | 0 | — |
| F17 one cache helper | still open (speculative) | `effects/calibration.clj:35`, `routing/targets.clj:134-146`, `routing/rig.clj:444-449,468-482` | ~10 src | tech-debt/05 (owns the routing caches); 60 Hz evidence |
| F18 two timing-context builders | still open (speculative) | `cue_timing.clj:221-259` | ~12 src | med risk (first tick's `:effective-beats`) |
| F19 `rig.clj` holds two concepts | still open | `rig.clj` is now 741 lines (was 827). The identity part is `:137-230` and `:578-741`, ~258 lines | 0 (organization) | only alongside other `match-discovered` work |

**New copies since the review:**
- **The ease curves (`8c39af95`):**
  - three more 9-line registrations (F2);
  - `ease-progress` (`modulator_evaluators.clj:71-80`) repeats the once-mode "done? / final < 0.001" shape of `calculate-sawtooth-phase` and `calculate-square-phase` (`:35-59`). With F9's leftover, that is ~8 more lines.
- **Zone-effect predicates:** `effects/zone-effect?` (`:75`, by `:category`) and `zone-stage-effect?` (`:600`, by `:run-zones`) name the same two effects. The first exists because descriptors lose their fns (`d9b264af` chose that). Fine; not proposed.
- **No new one-key-per-line param maps:** the new presets (ILDA, Text) use `float-param` and compact maps.

## 3. Still worth doing (ranked by saving and risk)

1. **F2 + F3 + F12: the modulator side as data** (~230 src, S, low risk).
   - **Steps:**
     - a `min-max` and a `timed` def;
     - a vector of 21 `{:id :name :icon|:icon-name :category :params [:retrigger?] [:description]}`;
     - a `doseq` that assocs the evaluator, registers the compiler when one exists and sets `:per-point?` from it;
     - drop the `:or` at `modulator_registry.clj:79-81`;
     - move `build-default-modulator` into the registry, using the ±10 def, and delete `modulator_defs.clj`;
     - optionally fold `!compilers` into the modulator map.
   - **Files:** `modulators.clj`, `modulator_registry.clj`, `modulator_defs.clj`, `events/handlers/modulator.clj`.
   - **Tests:** modulation, registry-property, registries-handlers, subs-test's re-registration block, the modulator-editor UI namespace.
   - Do it before protocols P3 adds `:dmx`.
2. **F8 + F1: effect metadata and layout** (~47 src / ~10 test real, +~200 formatting, S).
   - **Timing:** after `zmr-followups/reach` and `param-automation/p2` land.
   - **Steps:**
     - drop `:timing`, `timing-modes` and the `:pre` line, and the `:timing` in the test effects (`effects_test.clj:193-199,634`, `points_test.clj:113,115`, `multi_engine_test.clj:441,444`, `frame_service_test.clj:552`);
     - drop `:params`, `:corners` and `:default-mode :visual`;
     - one map per line, with a shared Scale/Smart Size def.
   - **Tests:** effects, effects-coverage, registry-property, registries-handlers, comments-test.
3. **F5 → F6 → F7 (+ F9's leftover and `ease-progress`): one modulator-evaluation branch** (~115 src / ~25 test, M).
   - **Steps:**
     - delete the fallback, `base-context`/`:base-ctx`, `make-base-context` and `with-point-context`, and their with-redefs tests;
     - merge the five evaluators with a per-type point check;
     - `eval-unified-keyframe-param` calls `kf/calculate-spatial-position` and `kf/calculate-interp-factor`;
     - one `wave-evaluator`, and inline `calculate-loop-mode-phase`.
   - **Evidence:** the scorecard before and after (F5), and an effects contact sheet; effects-pin must not change.
   - **Who:** the lone agent on the machine.
4. **F4: generators take the params map** (~80 src, M).
   - **Steps:**
     - drop the `:or`s, `:center` and `shape-generator->frame-generator`;
     - merge `generate-frame` and `generate-frame-with-params`, and the branch at `frame_service.clj:179-180`.
   - **Evidence:** the scorecard, and a contact sheet of all ten presets.
   - **Tests:** generators, frame-service, takes-walk (default seed).
5. **F11: tree walks** (~25 src, S). One pre-order `chains/all-items`; keep `flatten-chain` and `collect-items-in-order`. Coordinate with tech-debt/02 P4.
6. **F14: small copies** (~18 src, S). `resolve-param` → `get-static-value`; rename `with-aligned-target`; the trace fade uses `time/get-loop-time-from-context`; `presets/get-default-params` → `effects/default-params`. Pick `:boolean` as the one spelling, since the modulator editor and driver fields use it (with 01).
7. **Low value or only alongside other work:**
   - F10's `rig/key-refs` (~3);
   - F13's dead 3-arity (~3; fold it into item 2);
   - F17 (after tech-debt/05 settles the cache list);
   - F18;
   - F19 (only when editing `match-discovered`).

## 4. Owner questions

- **Q4 still matters, restated:** "Nothing in the app loads `resources/effect-presets/` (8 EDN files and a README). The one-click templates on an empty effect cell and on the Vibes tab now cover Strobe, Swell, Punch, Step colour and Scatter (`13-features-registries.md` row 1). (a) ★ Delete the folder and `effect_presets_test.clj` (−234 resource, −99 test); git keeps them if an Effect presets bank tab (BL-19) is ever built. (b) Keep them until BL-19 is decided."
- **The F13 seams, still the owner's call:** `effects/list-effects` has only test callers (`registry_property_test`, `effects_coverage_test`, `registries_handlers_test`, `compact_editors_test`). `compose/cue-plan` is kept as a seam. Keeping both costs nothing; no question is needed unless someone wants them gone.
- **Moot or not this area's:**
  - Q1 (the as-before pins) doesn't block any 03 item: F5 to F7 rely on `effects_pin_test`, a golden digest that isn't one of the as-before pins.
  - Q2, Q3 and Q5 to Q13 don't touch animation or routing.
  - The zone-map questions this area might have raised (the `:select-map` flag, `run-stage` against the frame service's stage) went away with `96f35a83` and `7c5ccf50`.
