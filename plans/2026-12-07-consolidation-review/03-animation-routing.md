# Consolidation review: 03 animation/routing

**Verified:** the larger findings were re-checked at 998732ea in verify-c.md; corrected numbers and verdicts are there and in 00-overview.md § 1.

**Scope:** `src/laser_show/animation/**`, `src/laser_show/routing/**`, `resources/effect-presets/**`. Read at `998732ea` (HEAD `b55800ee` adds only the brief, so every line number holds). Paths are under `src/laser_show/` unless they start with `test/` or `resources/`.
*Ran*: a scan for public vars with no caller outside their own file (a Python grep over `src/ dev/ test/`, `/tmp/deadvars.py`), and `rg` for every claim of "no reader" or "only tests". Everything else is *Read*. I ran no test or lint: every finding below is read-only.

## 1. Summary

Most of what this area could lose is **registration boilerplate**. There are 22 `register-effect!` calls whose 45 parameter maps are written one key per line (~200 lines). The 18 `register-modulator!` calls repeat the same 9-line shape, plus an evaluator lookup and a compiler lookup each (~155). Effect definitions also carry metadata nothing reads (`:timing`, `:ui-hints :params`/`:corners`, `:default-mode :visual`).

The second group is **dead paths and copies on the modulator side**:
- The per-point interpreter fallback can't run, because every per-point modulator registers a compiler.
- The interpreted per-point evaluators copy the compilers.
- Spatial position is written 4 times.
- `time.clj` has dead wave helpers.
- `modulator_defs.clj` is a one-fn namespace.

The third group is **routing indirection**: five re-exports in `rig`/`zone-maps`, a `zone-remap/run-stage` that copies the frame service's real stage and is only tested, and `:apply-zones`/`:select-map` functions that nothing calls (they act as flags).

**Total: ~19 findings, ~800 src lines, ~60 test lines, plus 333 resource and 99 test lines if the owner drops the unused effect presets (F15).** Four changes touch the 60 Hz path and need evidence: F4 (generators), F5 (`make-param-resolver`), F9 (`oscillate`) and F17 (caches).

## 2. Findings (ranked by lines saved × confidence)

### F1. Effect parameter maps: one line each, and Scale/Smart Size share theirs. **Strong** · ~205 src · S · risk low
- **Sites:** every effect's `:parameters` in `animation/effects/`: `shape.clj:29-44,109-124,150-161,188-193,246-293,322-333`, `color.clj:36-41,65-70,90-107,133-138,161-178,202-207`, `intensity.clj:23-28,44-47,66-71,136-168`, `calibration.clj:67-78,101-112`, `zone.clj:38-41`. That is 45 maps across 202 lines (counted), each key on its own line.
- **Already done elsewhere:** `effects/points.clj:30-34`, `modulators.clj:41-135` and `routing/zone_patterns.clj:59-86` write one map per line.
- **Copy:** Scale (`shape.clj:29-44`) and Smart Size (`shape.clj:109-124`) have the same three parameters and the same `:ui-hints` (`:45-47`, `:125-127`). Make them one private `def`.
- **Home:** one line per map, as `points.clj` does. A constructor such as presets' `float-param` isn't worth it, because the maps carry different optional keys. `presets.clj:7-13` shows it saves nothing.
- **Pinned by:** `effects-coverage-test`, `registry-property-test`, `effects-test` (registered parameters), `registries-handlers-test` (descriptors are equal). It is a pure layout change, so the descriptors are identical.

### F2. Modulator registrations as one table, with `:per-point?` derived from the compiler. **Strong** · ~155 src · S · risk low
- **Sites:** `animation/modulators.clj:137-328`: 18 calls of `(reg/register-modulator! {:id … :evaluator (get mod-eval/modulator-evaluators <id>) … :per-point? … :retrigger? …})`, ~10 lines each, then six `(reg/register-compiler! <id> (get mod-eval/modulator-compilers <id>))`.
- **Restated defaults:** the 24 `:per-point? false`/`:retrigger? false` lines restate `register-modulator!`'s `:or` (`modulator_registry.clj:79-81`).
- **`:per-point?` follows the compiler:** `:per-point? true` is set on exactly the six types that have a compiler (`modulator_evaluators.clj:500-505`).
- **Home:** a vector of `{:id :name :icon|:icon-name :category :params [:retrigger? true] [:description]}`, one or two lines each, and a `doseq` that assocs `:evaluator (mod-eval/modulator-evaluators id)`, registers the compiler when `(mod-eval/modulator-compilers id)` has one, and sets `:per-point?` from that.
- **Option, Worth exploring:** fold `!compilers` into the modulator map (`modulator_registry.clj:30-36,175-195` become `(:compiler (get-modulator id))`). `descriptor` drops fns already (`registries.clj:21-23`).
- **Pinned by:** `modulation-test` (`:147-149`, `:968-982`), `registry-property-test`, `registries-handlers-test:36`, `subs-test:2801-2834` and `ui-test.modulator-editor-test:486-500` (these re-register whole maps, which still works).

### F3. Modulator parameter lists: one shared timed prefix and one min/max pair. **Strong** · ~30 src · S · risk low
- **Sites:** `modulators.clj:41-135`. `{:key :min … -10.0 10.0 :default 0.0}` and `{:key :max …}` are written 13 times (two lines a time). `wave-params` (`:41-49`), `square-params` (`:51-60`) and `random-params` (`:62-69`) share the same first six entries.
- **Home:** `(def ^:private min-max [...])` and `(def ^:private timed (into min-max [period unit mode once]))`:
  - wave = `(conj timed phase restart-on-param)`;
  - square = `(conj timed duty phase restart-on-param)`;
  - random = `(conj timed restart-on-param)`;
  - midi, osc, macro, pos-x/y and angle get `min-max`.

  The order is the one the editor shows, and it stays. Envelope's "Rest"/"Peak" labels stay its own.
- **Cross-area:** `animation/modulator_defs.clj:31,34` and `views/components/modulator_param_control.clj:238-239` hard-code the same `-10.0`/`10.0`. Make it one def beside `min-max` (01 views, F12).
- **Pinned by:** `modulation-test:968-982`, `registry-property-test`, the modulator editor UI tests (parameter order).

### F4. Shape generators: drop the kwargs layer, the `:or` defaults and the unused `:center`. **Strong** · ~90 src, ~3 test · M · risk low · **60 Hz: needs evidence**
- **The duplicated defaults:** `animation/generators.clj:45-227`. Six `generate-*` fns take `& {:keys …}` with an `:or` of 6-9 defaults (`:49-54`, `:77-82`, `:104-109`, `:133-138`, `:162-169`, `:197-204`). `horizontal-line-frame` (`:260`), `wave-frame` (`:275`) and `beam-fan-frame` (`:300`) have one-line `:or`s. Every value repeats a preset's `:default` (`presets.clj:31-102`).
- **Why the `:or`s are redundant:** every caller goes through `presets/generate-frame(-with-params)` (`presets.clj:125-138`), which merges those defaults first. A present nil wouldn't get an `:or` default anyway.
- **`:center`:** never passed (`rg :center` finds no caller). The `cx`/`cy` lines in five fns go with it.
- **The wrapper layer:** `shape-generator->frame-generator` (`:229-234`) flattens the map to kwargs and `apply`s, once per frame per preset cue. The five wrapper defs (`:236-254`) exist only for it.
- **Home:** each `*-frame` fn takes the params map directly, as `wave-frame` and `beam-fan-frame` already do. `generate-frame` and `generate-frame-with-params` become one fn (`presets.clj:125-138`; `services/frame_service.clj:174-180` branches between them for nothing: 05/08).
- **Tests:** `generators-test:8,18` call `wave-frame {}`, so they call through `presets/generate-frame :wave` instead. The redefs at `frame_service_test:318` and `takes_walk_test:370,383` target the merged fn.
- **Evidence:** this is the per-frame render of every preset cue. Give the scorecard before and after (it should drop: no `apply` or seq per frame), and a contact sheet of the eight presets (identical frames).

### F5. The per-point interpreter fallback can't run. **Strong** · ~49 src, ~20 test · S · risk low · **60 Hz: needs evidence (shape)**
- **Why it can't run:** `effects/make-param-resolver` (`effects.clj:541-547`) falls back to evaluating each point with `mod/with-point-context` when `compile-per-point-modulator` returns nil. That only happens when the type has no compiler (`modulation.clj:258`), and all six per-point types register one (`modulators.clj:239,250,261,272,283,328`). Add-ons register none (`rg register-modulator!` finds only `modulators.clj` and tests). With F2's derivation it becomes impossible by construction.
- **Delete:** the branch; `base-context` (`effects.clj:266-270`); `:base-ctx` in `frame-context` (`:277`) and its docstring mentions (`:292`, `:520`); `mod/make-base-context` (`modulation.clj:77-106`); `mod/with-point-context` (`:108-112`).
- **Tests:** the `with-redefs [mod/compile-per-point-modulator (constantly nil)]` cases go: `effects-test:420-430` (the `contexts-built` counter keeps only `:make-context`), `effects-test:545-546`, `modulation-test:868-869`.
- **Evidence:** `frame-context` loses one `delay` per chain per frame. Give the scorecard before and after, and the effects contact sheet.

### F6. The interpreted per-point evaluators copy the compilers. **Worth exploring** · ~40 src, ~5 test · S · risk low
- **Sites:** `modulator_evaluators.clj:172-217`. `eval-point-index`, `eval-pos-x`, `eval-pos-y`, `eval-radial` and `eval-angle` repeat `compile-point-index`/`-pos-x`/`-pos-y`/`-radial`/`-angle` (`:306-402`) line for line. The only difference: they return `min` when the context has no point.
- **Where they run:** after F5, only in global resolution (`resolve-params-global` of a per-point modulator: no point, so `min`) and in tests.
- **Home:** one private `(defn- at-point [compile] (fn [config {:keys [x y point-index point-count]}] (if (and x y point-index) ((compile config point-count) x y point-index) (double (:min config)))))`, with the five evaluators `(at-point compile-…)`. `eval-unified-keyframe-param` stays its own (its no-point value is the origin's, not min).
- **Pinned by:** `registry-property-test:239-255` (interpreted equals compiled at every point). Its interpreted/compiled comparison becomes tautological for these five; keep it for `:unified-keyframe-param`. Also `effects-test:165-193`.
- Not hot after F5.

### F7. Spatial position and the interpolation factor, copied. **Strong** (deslop 02 Cat 7, left unmerged by `as-built-anim.md`; still open) · ~27 src · S · risk low
- **Sites:**
  - `keyframes.clj:98-126` `calculate-spatial-position`;
  - `modulator_evaluators.clj:221-239` `calculate-spatial-position-for-driver` (the same math and nil handling: `(or x 0.0)` …);
  - `modulator_evaluators.clj:241-247`, a private `calculate-interp-factor` beside the public `keyframes.clj:166-184`;
  - `sqrt-2` twice (`keyframes.clj:30`, `modulator_evaluators.clj:219`) and `(Math/sqrt 2.0)` inline twice (`:201`, `:354`).
- **Home:** `eval-unified-keyframe-param` (`:249-278`) calls `kf/calculate-spatial-position driver context keyframe-mod` and `kf/calculate-interp-factor`. For the clamped neighbours `find-surrounding-keyframes-clamped` gives, p2 ≥ p1 and position ≥ p1, so the wrap branch never fires and the values are equal.
- The compiled `pos-fn` (`:432-456`) stays, for speed.
- **Pinned by:** `keyframes-test:282-300`, `registry-property-test` (interpreted vs compiled for `:unified-keyframe-param`), `effects-pin-test:315,444`.

### F8. Effect metadata nothing reads. **Strong** · ~45 src, ~7 test · S · risk low
- **`:timing`:** set on all 22 effects (`rg ":timing :(static|bpm|seconds)"` in `effects/*.clj`) and checked by `register-effect!`'s `:pre` (`effects.clj:111`) against `timing-modes` (`:44-49`). Nothing in `src/` reads it. Drop it, the `def` and the `:pre` line, and its docstring line (`:83`).
- **`:ui-hints :params`:** `shape.clj:46,126,163,195`. Never read (`effect_param_ui.clj:81-90` reads `:renderer` and `:default-mode`; `projectors.clj:396` reads `:renderer`).
- **`:ui-hints :corners`:** `shape.clj:295-298`. Never read either.
- **`:default-mode :visual`:** 10 sites (`shape.clj:47,127,164,196,299`, `calibration.clj:66`, `color.clj:35,132,160,201`). It is the reader's own default (`effect_param_ui.clj:88,90`). A `:ui-hints` left holding only `{:renderer x}` stays.
- **Tests:** `effects-test:660` (`(= :bpm (:timing fx))`) goes. The test effects' `:timing :static` (`effects-test:232-238`, `effects/points_test:113`, `backend/multi_engine_test:453-456`) drop the key.

### F9. `time.clj`: dead fns, and wave helpers used only by `oscillate`. **Strong** · ~35 src · S · risk low · **60 Hz: per modulator, needs a pin**
- **Dead:**
  - `ms->beats` and `bpm->ms-per-beat` (`time.clj:13-20`): no caller anywhere;
  - `oscillate`'s 3-arity (`:65-66`) and its `:square` and default branches (`:73-74`): its only callers pass `:sine`/`:triangle`/`:sawtooth` (`modulator_evaluators.clj:74,79,84`);
  - `square-wave-normalized` (`:55-60`), reached only through that branch.
- **Used once:** `sine-wave`, `sine-wave-normalized`, `triangle-wave`, `triangle-wave-normalized` and `sawtooth-wave-normalized` (`:22-53`) are used only inside `oscillate`. Inline them as its `case` arms.
- **Also:**
  - `calculate-loop-mode-phase` (`modulator_evaluators.clj:25-27`) only reorders `time/calculate-loop-phase`'s arguments;
  - `eval-sine`/`-triangle`/`-sawtooth` (`:71-84`) differ only by phase fn and waveform keyword.
- **Pinned by:** `effects-pin-test` (modulator digests), `modulation-test` wave tests, `time-test`. Evidence: the same math, so the contact sheet is identical. No speed claim.

### F10. `rig`'s and `zone-maps`' re-exports of `targets`. **Strong** (deletion test) · ~24 src · S · risk low
- **Sites:**
  - `routing/rig.clj:85-97`: `normalize-target`, `key-refs`, `zone-index`;
  - `routing/zone_maps.clj:72-82`: `zone-lane`, `pin`.
- **Callers to repoint** (each file already requires `targets`): `compose.clj:35,53,54,115,261`, `rig.clj` (3, `zone-maps/zone-lane`), `services/frame_service.clj:547` (05).
- **Tests:** about 44 sites in `rig-test`, `compose-test` and `zone-maps-test` change alias. Their line count stays.

### F11. Tree walks over group `:items`, written six times. **Worth exploring** · ~30 src · S · risk low
- **The walks:** `chains.clj` `collect-all-ids` (`:107-120`), `collect-descendant-ids` (`:122-140`), `count-items-recursive` (`:142-151`), `stored-effect-content`'s `leaves` (`:153-168`); `item_tree.clj` `find-by-id` (`:32-43`). Each recurses into `(:items group [])`.
- **Home:** one `chains/all-items`, a pre-order seq of every item, groups included. Then:
  - ids = `(into [] (keep :id) (all-items items))`;
  - descendants = the same over `(:items g)`, into a set;
  - count = `(count (remove group? …))`;
  - leaves = `(filterv #(and (not (group? %)) (:effect-id %)) …)`;
  - `find-by-id` = `(u/seek #(= id (:id %)) …)`. It is pre-order, the same first match.
- **Kept on purpose:**
  - `flatten-chain` (`:55-73`): the per-frame one, transient;
  - `item_tree/collect-items-in-order` (`:14-23`): it doesn't descend into a matching group, which `all-items` would.
- **Pinned by:** `chains-test`, `item-tree-test`, the list and cue-chain-editor UI tests.

### F12. `modulator_defs.clj` is one fn with a docstring that describes others. **Strong** (deletion test) · ~20 src · S · risk low
- **Site:** `animation/modulator_defs.clj:1-35`. Its ns docstring lists "checking if values are modulated" and "getting static values", which live in `modulator_registry.clj:139-166`. It has one fn, `build-default-modulator`, and one caller, `events/handlers/modulator.clj:35,52,116`.
- **Home:** `modulator_registry.clj` (beside `get-params`). Its `-10.0`/`10.0` take F3's def. Then delete the ns.
- **Cross-area:** 02 events owns the require change.

### F13. Public vars only tests call, and dead arities. **Strong** · ~24 src, ~25 test · S · risk low
- **`mod/any-param-requires-per-point?`:** `modulation.clj:123-138`. Only `effects-test:60-70` and `modulation-test:225-235` call it.
- **`chains/can-add-group-at-path?`:** `chains.clj:48-53`. Only tests call it, and its `_chain` argument is unused.
- **`effects/resolve-params-global`'s 3-arity:** `effects.clj:435-436`. No caller.
- **`zone-remap/run-stage`:** `zone_remap.clj:342-354`. Only `zone-remap-test:239,326` call it. It copies `services/frame_service.clj:313-327` `run-zone-stage`, the real stage (which adds a catch per pattern and resolves the params). Delete it, and test that stage through the frame service, or keep one stage. 05/08 decide.
- **Owner's call (seams):** `effects/list-effects` (`effects.clj:122-124`) and `compose/cue-plan`, which deslop kept as a seam. Deleting them isn't proposed.

### F14. Small copies inside the area. **Strong** · ~22 src · S · risk low
- **`mod/resolve-param`'s switched-off branch** (`modulation.clj:226-232`) is `reg/get-static-value` (`modulator_registry.clj:149-166`, called with a nil default). Use `(in-bounds (reg/get-static-value param nil) param)`. The views and `events/handlers/keyframe.clj:87` already call it.
- **`cue-timing/align-global-clock-phase`** (`cue_timing.clj:94-101`) just calls `with-aligned-target` (`:78-85`). Rename the private one and delete the wrapper.
- **Trace fade** (`effects/intensity.clj:95-99`) copies `time/get-loop-time-from-context` (`time.clj:97-103`). Its `(get params :time-unit :beats)`, `:wave-shape :exp` and `:direction :forward` (`:90-92`) re-default params that `make-effect-transducer` has merged over the registry already (`effects.clj:327`).
- **Presets' defaults:** `presets/get-default-params` (`presets.clj:119-123`) is `effects/default-params` on a preset. The two `u/map-into :key :default` in `zone_patterns.clj:114,122` are the same.
- **Two spellings for a check box:** `:type :boolean` (`shape.clj:43,123`, `modulators.clj:86,94,130,135`) vs `:bool` (the other effects, `zone_patterns.clj:79`). `parameter_controls.clj:572` accepts both. Pick one, and the alias goes (01 views).

### F15. `resources/effect-presets/` is loaded by nothing. **Speculative (owner decision)** · 333 resource, 99 test · S · risk low
- **What is there:** eight EDN presets and a 132-line README (`resources/effect-presets/README.md:107-110`: "nothing in the application loads this directory yet"). `test/laser_show/animation/effect_presets_test.clj` (99 lines) keeps them valid. No `src/` file reads the directory.
- **Open question:** `plans/2026-12-03-ux-review/02-building-looks.md` BL-19 and its question 5 ask whether they become a bank tab, and whether the Strobe's 8 flashes a beat is acceptable.
- **Owner:** delete the folder and its test, or build the loader (BL-19). I propose nothing until the owner answers.

### F16. `:apply-zones`/`:select-map` hold fns nothing calls. **Worth exploring** · ~8 src · S · risk low
- **Sites:** `effects/zone.clj:53,64` register `zone-remap/apply-pattern` and `zone-patterns/cycle-pick`. Only `effects/zone-stage-effect?` (`effects.clj:558`) and `frame_service.clj:92` read the keys, and only as truthy flags.
- **Where the work really runs:** the stage calls `zone-remap/run-pattern` directly (`frame_service.clj:318`), and the show clock calls `cycle-pick` directly (`show_clock.clj:221`).
- **Home:** a keyword (`:stage :zones`/`:stage :map`). `apply-pattern` (`zone_remap.clj:336-340`) becomes a test helper (11 calls in `zone-remap-test`, 1 in `compose-test:606`). `effects/zone.clj` then needs no routing require for fns.
- **Tests:** `effects-test:668-669` (it asserts the wiring) changes.

### F17. One small cache helper for four hand-made caches. **Speculative** · ~10 src net · S · risk low · **60 Hz: needs evidence**
- **Sites:**
  - `effects/calibration.clj:31-43` (LUTs, by `=`);
  - `routing/targets.clj:215-233` (track targets, by `identical?`), the same seek/swap/take shape;
  - `routing/rig.clj:406-420` and `:531-549`: last-one caches keyed on `identical?` `[:projectors :rig]`.
- **The question:** a helper taking `same?` saves about 10 lines net. It moves per-frame code (the RGB curves) and needs the scorecard. Also check tech-debt 05 phase 3's list of the cache namespaces it allows first.

### F18. `get-cue-timing-context` and `get-global-timing-context` build the same map. **Speculative** · ~12 src · S · risk med
- **Sites:** `cue_timing.clj:220-259`: six keys each. One computes `:effective-beats` and the other reads it.
- **Why med:** a global clock's first tick sets `:effective-beats` to `accumulated-beats` without its phase (`:141-145`), so one fn that computes it would differ there. A merge needs `show-time-test` and `cue-timing-test` plus a contact sheet. Only worth it if the docstrings (half the lines) shrink with it.

### F19. `routing/rig.clj` (827 lines) holds two concepts. **Worth exploring** (organization, ~0 lines) · M · risk low
- **Lines 1-150 and 230-650:** the rig's order, groups, routing and the pickers' rows.
- **Lines 150-215 and 650-827:** projector identity and scan matching (`stable-id`, `identity-label`, `output-key`, `projector-id`, `readable-renames`, `settled-ids`, `match-discovered`). That part reads none of the rest: it needs only `output-number`, `projector-name` and `enabled?`.
- **Proposal:** a `routing/identity.clj` (or `output/identity.clj`, with 05) takes about 330 lines out of the god namespace.
- Raise it only if someone is editing `match-discovered` anyway.

## 3. Proposed work

**Quick wins** (S, one branch, focused tests only):
1. F8, F10, F12, F13 (not `run-stage`), F14.
   - **Files:** `effects/*.clj`, `effects.clj`, `rig.clj`, `zone_maps.clj`, `compose.clj`, `modulator_defs.clj` → `modulator_registry.clj`, `modulation.clj`, `chains.clj`, `cue_timing.clj`, `presets.clj`, plus `events/handlers/modulator.clj` and `services/frame_service.clj:547` (tell 02 and 05).
   - **Tests:** effects, effects-coverage, registry-property, modulation, chains, rig, compose, zone-maps, cue-timing, show-time, `laser-show.comments-test`.
   - ~135 src.
2. F1 and F3: a layout-only commit.
   - **Tests:** the same, plus `registries-handlers-test` and the modulator editor UI namespace.
   - ~235 src.
3. F2, after F3.
   - **Tests:** modulation, registry-property, subs-test's re-registration block, the modulator editor UI namespace.
   - ~155 src.

**Medium:**
4. F5, then F6, then F7: one branch. The modulator side, in that order (F6 assumes F5).
   - **Tests:** effects, effects-pin, modulation, keyframes, registry-property.
   - **Evidence:** the scorecard before and after (F5), and an effects contact sheet (`animation/` rule).
   - ~115 src, ~25 test.
5. F9.
   - **Tests:** effects-pin, modulation, time.
   - **Evidence:** contact sheet. ~35 src.
6. F4 (with `presets.clj` and `frame_service.clj:174-180`).
   - **Tests:** generators, frame-service, takes-walk (default seed), registry-property, effects-pin.
   - **Evidence:** the scorecard and a contact sheet of the eight presets. ~90 src.
7. F11.
   - **Tests:** chains, item-tree, the list and cue-chain-editor UI namespaces. ~30 src.

**Larger / owner:**
8. F15: needs the owner's answer to BL-19.
9. F16, and F13's `run-stage`: with 05 (the frame service owns the stage).
10. F17, F18, F19: only alongside other work there.

## 4. Order and dependencies on other areas

- **02 events/state:** F12 changes `events/handlers/modulator.clj`'s require; the keyframe handler already reads `get-static-value`. No other dependency.
- **01 views:** F3's `-10`/`10` def (`modulator_param_control.clj:238-239`) and F14's `:bool`/`:boolean` alias (`parameter_controls.clj:572`). F8 leaves every key the views read (`:renderer`, any `:default-mode` that isn't `:visual`).
- **05 output/tooling:**
  - F4's merge of `render-preset-instance` (`frame_service.clj:174-180`);
  - F10's `frame_service.clj:547`;
  - F13's `run-stage` vs `frame_service.clj:313-327`;
  - F16's `frame_service.clj:92`.
- **Tech-debt 05:** it owns `show_time.clj:594-715` (the runtime move), `modulation_diagnostics.clj` (phase 3 deletes it) and `zone_effects.clj`'s atoms (phase 2). This review proposes nothing there. F17 has to check phase 3's cache list first.
- **06/07 tests:** F5, F6 and F8 delete or simplify test cases (listed in each finding). `test/laser_show/test_support/contact_sheet.clj:212` copies `show_clock.clj:214-225` `cycle-step`.
- **08 cross-cutting:**
  - `(and (string? x) (not (str/blank? x)))` appears 12 times in `src/` (here: `rig.clj:49,121,132`). That is one `u/` predicate.
  - `frame_service.clj:313-327` vs `zone_remap.clj:342-354` (F13).
  - `contact_sheet.clj:212` vs `show_clock.clj:221`.

## 5. Rejected (looked at, kept)

- **`effects/at` macro, `map-points`, `ConstantNumber`** (`effects.clj:442-499`): per-point primitives on the hot path, by design.
- **A `resolvers` helper for the 36 `make-param-resolver … time-ms bpm ctx` calls:** it saves ~12 lines and allocates a vector per build. Dropping `time-ms bpm` from the transducer signature (they are in `(:timing-ctx ctx)`) touches 22 effects and the tests' `apply-transducer` calls for about 0 net lines.
- **The compiled `pos-fn` closures in `compile-unified-keyframe-param`** (`modulator_evaluators.clj:432-456`): a closure per driver avoids a `case` per point. Keep it.
- **`flatten-chain`'s transient walk:** per frame. Kept apart from F11.
- **`item_tree/collect-items-in-order`:** pruning semantics differ from a full walk (F11).
- **`zone-remap` `pattern-rate`/`cycle-rate`/`offset`, `with-defaults`, and `pattern-t`'s `:step-on` default:** KEEP-READER (deslop as-built: "Left, and why").
- **`fit_guard/clamped`:** keeps a long (deslop as-built).
- **`show_time.clj`'s `pending-reports` zone-map-due/pattern-due pair** (`:371-374`): two `when`s, and a helper would save 1 line. **`initial-runtime`'s `:global`/`:pulse-clock` twin maps:** 1 line.
- **`update-global-clock` vs `update-cue-timing`** (`cue_timing.clj:112-218`): they share the glide, which is already one fn (`glide-phase`). The rest differs on purpose (loops, timeline end, decay).
- **`targets.clj`, `step_grid.clj`, `refs.clj`'s `ref-places`:** dense, domain data, with no copies inside. `refs.clj:279` `update-in-same` has one user, so it's not worth moving to `u/`.
- **`colors.clj`'s `let-oklab`… macros:** the per-point colour maths of the Oklab effect. `normalized->hsv`, `srgb->linear` and the rest are only used inside it.
- **The safety stage** (`safety.clj`, `test_pattern.clj`'s clamp): report only, and deslop's S1-S4 are open there. Nothing new here.
- **`animation/chain_paths.clj`:** survey-followups item 4 owns it.
