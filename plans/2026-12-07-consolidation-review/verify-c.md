# Verification: 03 animation/routing (F1, F2, F5, F6, F7, F8, F9, F12, F13, F15)

Read-only, at HEAD `5c56efc2` (code is the same as `998732ea`). I ran no tests or lint, only `rg` and reads, plus a Python count of the parameter-map lines (`/tmp/v3_params.py`). Paths are under `src/laser_show/` unless they start with `test/` or `resources/`.

| # | Verdict | Report's est. | Corrected |
|---|---|---|---|
| F1 | Confirmed. It only reformats: no logic changes | ~205 src | ~200 src (the Scale/Smart Size `def` saves ≈1 more) |
| F2 | Confirmed | ~155 src | ~155 src |
| F5 | Confirmed | ~49 src, ~20 test | ~49 src, ~20 test |
| F6 | Confirmed but overstated (the proposed helper changes results) | ~40 src, ~5 test | ~25–30 src, ~5 test |
| F7 | Confirmed | ~27 src | ~27–33 src |
| F8 | Confirmed | ~45 src, ~7 test | ~49 src, ~7 test |
| F9 | Confirmed, understated (one dead fn missed) | ~35 src | ~45 src |
| F12 | Confirmed but overstated | ~20 src | ~15 src |
| F13 | Confirmed, with one caveat (a dead src caller) | ~24 src, ~25 test | ~24 src, ~35 test (+13 src, ~10 test if `run-stage` goes) |
| F15 | Confirmed; the counts double-count the test | 333 resource, 99 test | 234 resource, 99 test |

## F1: effect parameter maps, one line each

- **Verdict: confirmed, and it is reformatting, not consolidation.** It changes no logic, no shape and no data. Each map's keys get folded onto one line. Net lines drop, but complexity doesn't.
- **Count:** I parsed every `:parameters [` vector in `animation/effects/*.clj`. There are 45 maps over 248 body lines, so one line per map saves **203 lines**. The report counted 202 lines because it measured differently, but its estimate holds.
- **Line length:** the widest one-line map is 105 characters, Corner Pin's `{:key :tl-x … :default (:tl-x corner-pin-identity) …}`. Indented, that is about 120. `modulators.clj:41-135` already has lines this long, so it isn't a precedent problem.
- **The shared Scale/Smart Size map:** `shape.clj:29-47` and `:109-127` really are identical: three parameters plus `:ui-hints`. But once the maps are one line each, a shared `def` saves only about 1–3 lines.
- **Risk:** churn and merge conflicts with F8, which edits the `:ui-hints` right next to these maps. Do F1 and F8 in one commit.

## F2: modulator registrations as a table

- **Verdict: confirmed.**
- **Sites:** `modulators.clj:137-328` (192 lines) holds 18 `register-modulator!` calls in the same shape, and 6 `register-compiler!` lines (`:239,250,261,272,283,328`).
- **The restated defaults:** there are 12 `:per-point? false` and 12 `:retrigger? false` lines. The defaults they restate are in the `:or` at `modulator_registry.clj:79-81`.
- **`:per-point?` can be derived:** `:per-point? true` is set on exactly the six ids in `modulator-compilers` (`modulator_evaluators.clj:494-505`): `:pos-x :pos-y :radial :point-index :angle :unified-keyframe-param`.
- **Size:** a table of 18 entries at 1–2 lines each (four carry `:description`), plus a `doseq`, comes to about 35 lines. That makes ≈155 saved fair.
- **The tests that re-register maps** (`subs_test:2821-2834`, `modulator_editor_test:492-500`, `modulation_test:1016-1023`) pass whole maps, so they are unaffected.

## F5: the per-point interpreter fallback is dead

- **Verdict: confirmed.**
- **How the branch is reached:** the branch at `effects.clj:541-547` runs only when `mod/config-requires-per-point?` is true and `compile-per-point-modulator` returns nil.
  - `config-requires-per-point?` (`modulation.clj:114-121`) needs `reg/per-point?`.
  - `compile-per-point-modulator` returns nil only when `reg/get-compiler` has nothing (`modulation.clj:258`).
  - Every compiler returns a fn. `compile-point-index` and `compile-unified-keyframe-param` fall back to `constant-fn`.
- **Who else could register:** `rg register-modulator!|register-compiler!|!modulators` across src, test, dev and test-resources finds only `modulators.clj` and three tests. Those tests re-register the non-per-point `:triangle`, `:envelope` and `:sine`. `output/` has no modulator API, and the add-ons in `test-resources/addons` mention none.
- **What could make the branch run:** only a direct `swap!` on `reg/!modulators`, and nothing does one.
- **What can be deleted:**
  - `base-context` (`effects.clj:266-270`);
  - `:base-ctx` (`:277`) and its docstring mentions (`:292`, `:520`);
  - item 4 of the `make-param-resolver` docstring;
  - `make-base-context` (`modulation.clj:77-106`);
  - `with-point-context` (`:108-112`);
  - the "returns nil" sentence in `compile-per-point-modulator`'s docstring.
- **Nothing else uses them:** `rg make-base-context|with-point-context|base-ctx` finds only these sites and the tests.
- **Tests:**
  - `effects_test:405-430`: the `:make-base-context` counter and the "without a compiled form" case;
  - `effects_test:545-546`;
  - `modulation_test:868-869`.

  That is about 20 lines.
- **The 60 Hz note stands:** `frame-context` stops allocating one `delay` per chain per frame.

## F6: the interpreted per-point evaluators copy the compilers

- **Verdict: confirmed that they are copies, but the proposed `at-point` helper changes results.**
- **The math matches:** `modulator_evaluators.clj:172-217` against `:306-402`. Point-index with a count of 1 or less, radial's `sqrt 2` and angle's wrap all agree.
- **Problem 1: the helper's guard.** The proposed helper gates on `(and x y point-index)`, but the evaluators gate per type:
  - `eval-pos-x` needs only `x`;
  - `eval-pos-y` needs only `y`;
  - radial and angle need `x` and `y`;
  - point-index needs `point-index` and a positive `point-count`.

  `effects_test:170-195` (`pos-y-modulator-test`, `radial-modulator-test`) evaluate with `{:x … :y …}` and no `:point-index`. Under the helper as written they would get `min` and fail.
- **Problem 2: a nil count.** A context with `:point-index` but a nil `:point-count` would throw an NPE in `compile-point-index`'s `(long point-count)`, where `eval-point-index` returns `min`.
- **The fix:** give the helper a per-type "has point" predicate, or change those tests to pass full point contexts. The predicate costs a few lines.
- **Where it runs:** with F5, the interpreted path runs only in tests and in `modulation_diagnostics.clj:67`, which is dead.
- **Count:** 46 lines become about 15–20. **~25–30 src.**

## F7: spatial position and the interpolation factor, copied

- **Verdict: confirmed.**
- **The position:** `calculate-spatial-position-for-driver` (`modulator_evaluators.clj:221-239`) is the same math as `kf/calculate-spatial-position` (`keyframes.clj:98-126`): the same `(or x 0.0)` reads, and the same divide for point-index. `kf` reads `:normalize?` from its config argument, and `eval-unified-keyframe-param` (`:261`) has `keyframe-mod`, which holds `:normalize?`.
- **The interpolation factor:** `find-surrounding-keyframes-clamped` (`keyframes.clj:186-212`) returns either `[k k]` or neighbours with `p1 ≤ position < p2`. So the wrap branches of `kf/calculate-interp-factor` (`:166-184`) never fire, and the result equals the private copy (`:241-247`).
- **Prior work:** deslop `as-built-anim.md:52` lists this copy as left unmerged.
- **Count:** 19 + 7 + 1 (`sqrt-2` at `:219`) + 3 blank lines, plus 6 from collapsing the 7-line call. **~27–33 src.**

## F8: effect metadata nothing reads

- **Verdict: confirmed.**
- **`:timing`:** 23 lines in src (22 effects, plus `points.clj:93`). It is checked only by the `:pre` (`effects.clj:111`) against `timing-modes` (`:44-49`). `rg "(:timing "` finds no effect reader in src, views or dev. The only reader is `effects_test:660`.
- **`:ui-hints :params`** (`shape.clj:46,126,163,195`) and **`:corners`** (`:295-298`): no reader. The UI reads only `:renderer` (`effect_param_ui.clj:82`, `projectors.clj:396`), whether `:ui-hints` is truthy (`effect_parameter_editor.clj:162`, kept), and `:default-mode` with `:visual` as its default (`effect_param_ui.clj:88,90`).
- **`:default-mode :visual`:** 10 sites, all `:visual` (`rg :default-mode` in `effects/`).
- **Count:** 23 + 6 + 1 + 1 + 4 + 4 + 10. **~49 src**, ~7 test (`effects_test:232-238,660`, `points_test:113,115`, `multi_engine_test:452,455`; most of these are key drops within the line).

## F9: `time.clj` dead fns

- **Verdict: confirmed, and the report understated it.**
- **No caller anywhere** (`rg` across src, test, dev, docs and `.clj-kondo`):
  - `bpm->ms-per-beat` and `ms->beats` (`:13-20`);
  - `square-wave-normalized` (`:55-60`);
  - `oscillate`'s 3-arity (`:65-66`);
  - **`period->frequency` (`:78-84`), which the report missed.**
- **Used only inside `oscillate`:** `sine-wave` and the other wave helpers (`:22-53`).
- **Dead branches:** the only callers (`modulator_evaluators.clj:74,79,84`) pass the literals `:sine`, `:triangle` and `:sawtooth`, so `oscillate`'s `:square` and default branches never run.
- **`time_test` calls none of these.** The `calculate-loop-mode-phase` reorder (`modulator_evaluators.clj:25-27`) and the `eval-sine`/`-triangle`/`-sawtooth` triple (`:71-84`) are confirmed too.
- **Count:** **~45 src** (the report's ~35, plus 8 for `period->frequency`).

## F12: `modulator_defs.clj`

- **Verdict: confirmed, but overstated.**
- **What is in it:** one fn, `build-default-modulator`, with one caller, `events/handlers/modulator.clj:35,52,116`. Its ns docstring (`:2-10`) lists helpers that live in `modulator_registry.clj`. The `modulators.clj:6,8` docstring is stale too: it says type metadata and parameter definitions come from `modulator-defs`.
- **What moving it saves:** the fn and its docstring (~22 lines) move rather than vanish. What goes is the 12-line ns form, plus one require line in the handler, which already requires `reg` (`:36`).
- **Count:** **~15 src.**

## F13: test-only fns

- **Verdict: confirmed, with one caveat.**
- **`any-param-requires-per-point?`** (`modulation.clj:123-138`) has one src caller besides the tests: `modulation_diagnostics.clj:37`. That namespace is itself unloaded (`rg modulation-diagnostics` finds only its own file), and tech-debt 05 phase 3 deletes it. So deleting this fn either waits for that phase or deletes the diagnostics namespace with it.
- **`can-add-group-at-path?`** (`chains.clj:48-53`): only `chains_test:148-157` calls it.
- **`resolve-params-global`'s 3-arity** (`effects.clj:435-436`): no 3-argument call. Only `registry_property_test:270` redefines it with one, and that line goes too.
- **`run-stage`** (`zone_remap.clj:342-354`): only `zone_remap_test:239,326` call it. It is `frame_service.clj:313-327` `run-zone-stage`, minus the resolution and the catch.
- **`list-effects`:** no src caller, only tests. Keeping it as a seam is the owner's call.
- **Count:** ~24 src, and ~35 test (`effects_test:60-70`, `modulation_test:225-237`, `chains_test:148-157`). If `run-stage` goes too, add 13 src and about 10 test lines.

## F15: `resources/effect-presets/`

- **Verdict: confirmed that nothing loads it.** Its line counts are wrong.
- **No loader:** `rg effect-presets` across src, dev, build, deps, `.github`, scripts, docs and kondo finds only `test/laser_show/animation/effect_presets_test.clj:22`. `README.md:107-110` itself says nothing loads the directory.
- **Counts:** the 333 is a `wc` total that already includes the 99-line test. The real split is 132 lines of README plus 102 lines of EDN (8 files), so **234 resource lines and 99 test lines**.
- **Still the owner's decision:** this depends on BL-19 (`plans/2026-12-03-ux-review/02-building-looks.md:181`).
