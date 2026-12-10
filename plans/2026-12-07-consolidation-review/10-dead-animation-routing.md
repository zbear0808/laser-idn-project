# Dead and test-only code: animation, routing, vibes

**Scope:** the 24 rows of `dead-vars.tsv` under `src/laser_show/{animation,routing,vibes}/` (code at `998732ea`). This report builds on `03-animation-routing.md` (F9, F10, F13) and `verify-c.md`, and doesn't repeat them. *Read* means code or history I read; *Ran* means `rg` or `git log -S/-G` (no tests, no lint).

## 1. Summary

| Class | n | Vars |
|---|---|---|
| A incomplete | 0 | none. The OKLab branch isn't an unfinished feature on master; see § 3.2 |
| B superseded | 9 | `can-add-group-at-path?`, `normalized->hsv`, `rgb->oklab`, `oklab->oklch`, `effect?`, `ms->beats`, `rig/normalize-target`, `zone-maps/pin`, `zone-remap/run-stage` |
| C test seam | 9 | `list-effects`, `keep-mask`, safety `identity?`/`inside?`/`intervals` (safety stage, **kept**), compose `split-sides?`/`cue-plan`/`build`, `zone-reaction?` |
| D spec/API | 0 | none |
| E false positive | 0 | none (no macro, registry, `resolve` or skill use: *Ran* `rg` over `src dev test .agents docs`) |
| F dead | 6 | `modulation_diagnostics` ×4 (the whole ns), `targets/badge-text`, `rotation/settings` |

- **Lines that delete:** about **75 src** in this area's own lines, plus **140 src** in `modulation_diagnostics.clj`, which tech-debt/05 phase 3 already owns. About **75 test** lines go, and about 6 test lines are added (the colour wrappers moved into the tests, `zone-reaction?` as a test helper).
- **Worth finishing:** nothing. The one candidate, Oklab Lerp from the unmerged `implement-oklab-color-space-…` branch, has no plan asking for it (§ 3.2).

## 2. Table

| file:line | var(s) | class | evidence | recommendation | src / test lines |
|---|---|---|---|---|---|
| `animation/chains.clj:48` | `can-add-group-at-path?` | B | *Ran*: no src caller since `d9c2adf3` (2026-01-06, "consolidate chain logic"), which deleted the `effects` alias. The depth limit now lives in the view, `views/components/list.clj:567-568` (`nesting-depth` < `max-nesting-depth`). Its `_chain` arg is unused, and it reads only the path | **delete** with `chains_test:148-157`. Still pinned: `nesting-depth` tests (`chains_test:~135-146`) | −7 / −11 |
| `animation/colors.clj:81,171,185` | `normalized->hsv`, `rgb->oklab`, `oklab->oklch` | B | *Ran*: `7ec652f1` (2026-12-04, frame-copying P2 item 5) moved every colour effect onto `hsv-hue`/`-saturation`/`-value` (`colors.clj:~40-69`) and the `let-oklab`/`let-oklch` macros (`:102-169`). These three wrappers are now called only by `colors_test:37-83` and `effects_pin_test:412-415` (the bit-for-bit pin of the macros). Their inverses `hsv->normalized`, `oklab->rgb` and `oklch->oklab` keep src callers (`views/…/hue_shift_canvas.clj:29,34-35`, `gradient_cache.clj:21,31-32`) | **move to tests** (§ 3.2): one private wrapper each in `effects_pin_test` (a one-line macro call); `colors_test`'s HSV cases on `hsv-hue`/`-saturation`/`-value`; its round trips through the macros. Wait for Q1 if the effects pin is going anyway | −22 / +6 |
| `animation/effects.clj:122` | `list-effects` | C | 13 test uses in 6 namespaces (`registry_property_test`, `effects_coverage_test`, `effects_pin_test`, `subs_test`, `registries_handlers_test`). The src reader is `registries.clj:29` (`@effects/!effect-registry`, published into state since `3e2bd4a5`). deslop/03 F13 left it to the owner | **keep public**: 3 lines, and the alternative is tests dereferencing the registry atom | 0 |
| `animation/effects.clj:149` | `effect?` | B | *Ran*: no src use in history after `4a67112d` (chain groups, 2026-01-03). Src writes `(not (chains/group? x))` (`chains.clj:19`, 36 sites, e.g. `effects.clj:~554` `zone-stage-effect?`'s caller in `80e62a3c`) | **delete** with `effects_test:34-43` (`effect?-test`). `chains/group?` is pinned in `chains_test` | −7 / −10 |
| `animation/fit_guard.clj:126` | `keep-mask` | C | Src uses the private `scan` (`:167`) since `4102bf8b` (2026-12-03), which returns `lit` and `kept` together. `keep-mask` is the named contract in docstrings (`fit_guard.clj:13,194`, `effects/points.clj:8,43`), and the mask tests use it (`fit_guard_test:103-120,322,420`, `points_test:79,99`) | **keep public**: it's the observable definition of what thinning keeps | 0 |
| `animation/modulation_diagnostics.clj:76,99,116,131` | `test-position-modulators`, `print-analysis`, `enable-capture!`, `print-captured-data` | F | *Ran*: nothing requires the ns (only its own docstring names it). Its capture API is never written (`plans/2026-11-07-improvement-review/03@e842569c:57`). tech-debt/05 § 8 phase 3 (`05-pure-dirs-runtime.md:131`) deletes it | **delete the ns** (owned by tech-debt/05 P3, or whichever of it and tech-debt/13 lands first). That frees `mod/any-param-requires-per-point?` (`modulation.clj:123-138`, 03 F13 / verify-c) | −140 (owned elsewhere) / 0 |
| `animation/safety.clj:76,115,193` | `identity?`, `inside?`, `intervals` | C | Safety stage (AGENTS.md). `intervals` and `inside?` are the spec-level tests' entry points (`safety_test:46-67,286,306-314`). `safety_as_before.clj`/`_test` pin the per-frame path against them, and `identity?` labels the walk's outcomes (`safety_as_before_test:302`) | **kept**: safety stage. Tests stay unless the owner says otherwise | 0 |
| `animation/time.clj:17` | `ms->beats` | B | *Ran*: its last callers went in `0636ba80` (deslop 3B, 2026-12-07). Timing contexts carry `:effective-beats`/`:accumulated-beats` now. `bpm->ms-per-beat` (`:13`) is used only by `ms->beats`, so it isn't in the TSV | **delete** both, as 03 F9 says (and with F9's `period->frequency` and `square-wave-normalized`) | −8 / 0 |
| `routing/compose.clj:150,176,216` | `split-sides?`, `cue-plan`, `build` | C | *Ran*: `fe5b362c` (2026-12-03) made `projector-frame` join every cue's `pieces` in one pass. The three became spec-step seams: `compose_test:77-122,349-350,431-437,612,677-711` and `scale_test:103-104` check per-cue invariants (each picture once per region) that `projector-frame`'s output can't show. deslop kept `cue-plan` as a seam (`as-built-anim.md:51`) | **keep public**. `build` is needed: `plan-points-equal-the-built-frame-test` builds unsplit plans on a rig `projector-frame` would split. Note: `split-sides?` repeats `projector-frame:237`'s inline `split?` (both through `tagged-apart?`, so they can't drift far) | 0 |
| `routing/rig.clj:85` | `normalize-target` | B | `targets.clj:24`, since `f16c0011` (2026-11-20, one normal form for targets). Src callers moved to `targets/` (`b7f1c0b8`, `b44e3880`). `rig_test:479-490` repeats `targets_test:27-42` `normal-form-test` | **delete** (03 F10's two dead re-exports; `key-refs`/`zone-index` have src callers, so F10 repoints them). Delete `rig_test:479-490` (its `testing "a key's refs"` block stays), and repoint `compose_test:402` to `targets/` | −4 / −12 |
| `routing/zone_maps.clj:79` | `pin` | B | `targets.clj:133`, the same commit. `zone_maps_test:304-313` `pin-test` is the **only** test of `targets/pin` | **delete**. Move `pin-test` to `targets_test` on `targets/pin`, and drop its `(= targets/pin zone-maps/pin)` line | −4 / −1 |
| `routing/targets.clj:459` | `badge-text` | F | *Ran*: no src caller ever. Born in `f16c0011`, and that same day `ca0f08b9` drew the grid-cell badge as separate zone/pin labels with a pin icon (`views/components/grid_cell.clj:231-234`). `badge`/`badge-tooltip` are the live ones | **delete** with `targets_test:236-239` (the `"as plain text"` block) | −4 / −4 |
| `routing/zone_remap.clj:342` | `run-stage` | B | `services/frame_service.clj:313-327` `run-zone-stage` (`527e18a5`, 2026-11-20) is the real stage, with param resolution and a catch per pattern. *Ran*: `zone-remap/run-stage` never had a src caller. Its other wrapper, `apply-zone-stage`, went in `666da4d2` (D6). Both test uses pass a single pattern | **delete**. `zone_remap_test:239,326` call `zone-remap/run-pattern` (`{:frames :step :f}`) directly. The stage's reduce stays pinned by `frame_service_test:~640-660` | −13 / −3 |
| `vibes/reactions.clj:94` | `zone-reaction?` | C | Born test-only in `e97e8f05` (vibe Phase 8b). 5 uses, all in `reactions_test:88,299,310,320`. Src's own reads are the private `template-zones` (`:100`) and `:157` | **move to test**: a private helper in `reactions_test`. Reword the `templates` docstring (`:51`), which names it | −5 / +3 |
| `vibes/rotation.clj:18` | `settings` | F | *Ran*: never called, not even by tests (`git log -S'rotation/settings'` is empty). Added in `4a4a10a9` (Phase 6). `seconds`, `due` and `auto?` read through the private `setting`. Phase 6's as-built (`4fa9eee8`) says "no settings editor" | **delete**. If a rotation editor is ever planned, it reads `seconds` and a `pause-beats` twin | −6 / 0 |

## 3. Clusters to decide

**3.1 Routing re-exports (03 F10).** `rig` and `zone-maps` kept aliases of `targets` when `f16c0011` gave targets one normal form. Two of the five (`rig/normalize-target`, `zone-maps/pin`) have no src caller. Delete just those two now: −8 src, −13 test, with `pin-test` moved, not lost. Or do all five with F10, which repoints `compose.clj`, `rig.clj` and `frame_service.clj:547` (05's file) and about 44 test sites. ★ the two dead ones now, the rest with F10.

**3.2 Colour wrappers and the OKLab branch.** `origin/implement-oklab-color-space-12904920442138406240` is one commit by google-labs-jules (`fb5cfc0a`, 2026-02-06, based on `530e457e`) and is not merged. It added `rgb->oklab`…`oklch->oklab`, an "Oklab Hue Shift" and an "Oklab Lerp" (a mix toward a target RGB in Oklab). A day later the owner's `1a5bafc2` ("oklab colors") landed the same four conversions and Oklab Hue Shift on master (`effects/color.clj:196`), with the canvases. Oklab Lerp was never ported, and no plan, UX review or manual check names it (*Ran* `rg -i oklab plans docs`). The branch's code uses the old `make-param-resolver`/`map-indexed` API, so it would be a rewrite, not a merge.
- **Finish:** port Oklab Lerp onto `effects/at`, `map-points` and `let-oklab` (S, about 40 lines plus a pin row and a contact sheet). Not worth it unless the owner wants that effect.
- **Delete:** the branch (owner's `git push --delete`).
- **The three test-only wrappers:** these are what remains of `7ec652f1`. Keeping them public keeps a symmetric conversion API (the 2026-12-03 review, `03-animation-effects.md:380`, said to keep the HSV pair for off-path callers; no such caller of `normalized->hsv` exists). Moving them into the tests costs nothing in coverage: the pin rows call the same macros.

★ Delete the branch; move the three wrappers into the tests (−22 src, +6 test). That move can ride with Q1 (the effects pin), since it touches the same rows.

**3.3 Diagnostics.** `modulation_diagnostics.clj` is dead (F) and already scheduled. The only call is order: it goes before, or with, `any-param-requires-per-point?` (03 F13). No ★ needed; it's tech-debt/05 P3's.

**3.4 Test seams kept** (`list-effects`, `keep-mask`, compose's three, the safety fns). Each is a named contract that the docstrings or spec-step tests depend on, and moving them would make the tests reach into private state. ★ keep. `zone-reaction?` is the exception: one test namespace, no contract, so ★ move it there.

## 4. Order

1. Now, in one commit, no dependencies: `can-add-group-at-path?`, `effect?`, `badge-text`, `rotation/settings`, `run-stage`, `zone-reaction?` (to the test). Then the two dead re-exports (§ 3.1). Tests: `-n laser-show.animation.chains-test`, `effects-test`, `routing.targets-test`, `routing.zone-remap-test`, `vibes.reactions-test`, `routing.rig-test`, `routing.zone-maps-test`, `routing.compose-test`.
2. `ms->beats` with 03 F9's `time.clj` work (same file, same commit).
3. The colour wrappers with Q1's effects-pin decision (they share `effects_pin_test:411-416`).
4. `modulation_diagnostics.clj`, then `any-param-requires-per-point?`: tech-debt/05 phase 3 (or tech-debt/13, whichever lands first).
5. The remaining three re-exports: 03 F10, which needs `frame_service.clj:547` (area 05).

## Risks and observations

- **Group nesting isn't enforced in a handler.** Only the list view disables "create group" (`list.clj:567-568`, the whole chain's depth). `:list/group-selected` and drop-into-group don't check depth, so deleting `can-add-group-at-path?` loses no enforcement, because there was none. If a handler-side limit is wanted, the check is `nesting-depth` on the result. Not dead code; noted for the owner.
- I ran no tests. The line counts are read off the files and are ±2.
