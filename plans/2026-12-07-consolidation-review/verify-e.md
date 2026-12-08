# Verify E: 06 tests A #1, #2, #3, #5 and 07 tests B F1, F3, F4, F9

Verifier E. Read-only, at HEAD of `consolidation-review/review` (code `998732ea`). *Read* and `rg` only; I ran no tests and no kondo. Paths are under `test/laser_show/` unless they say otherwise.

| Finding | Verdict | Claimed | Corrected |
|---|---|---|---|
| 06 F1 handler tests as tables | confirmed but overstated | ~480 | ~400 |
| 06 F2 curve points tested twice | confirmed | ~235 | ~235 (range is `effects_handlers_test.clj:38-137`) |
| 06 F3 tests a neighbour covers | confirmed but overstated (one neighbour is wrong) | ~75 | ~58 (keep `test-carabiner-disconnected`, or fix `:55` first) |
| 06 F5 isolation.clj | confirmed (one pin named wrongly) | ~22 | ~22–28 |
| 07 F1 as-before pins | confirmed (an owner decision), with two dependencies | ~650 | ~645 |
| 07 F3 walk replay/take-step | confirmed but overstated | ~45 (30 in scope) | ~30 net (~20 in scope) |
| 07 F4 interrupted-thread copies | confirmed | ~45 | ~35–40; a sixth copy exists |
| 07 F9 persistent_test | confirmed but overstated | ~75 | ~45–55 |

## 06 F1: single-case handler tests become tables

**Verdict: confirmed but overstated (about −400, not −480).**

I sampled `list_handlers_test`, `grid_handlers_test` and `ui_handlers_test` fully, plus `menu_handlers_test` and `timing_handlers_link_test`.
- **list:** the clusters exist as named: `:14`, `:27`, `:40`, `:53` (select-item); `:208`/`:221`; `:233`–`:283`; `:296`/`:315`/`:375`; `:345`/`:355`/`:364`. Together they are about 258 lines. The table has 15 heterogeneous rows. The perform-drop rows carry random uuids and nested `:dispatch` assertions, so they stay about 10 lines each. A realistic table is ~130–140 lines, so this saves ~120, of which ~25 are F3's deletions. That leaves **~−100 for F1 alone**, against the claimed −140, which already includes F3.
- **grid:** the four move-cell tests (`:41`–`:95`) and the three paste tests (`:96`, `:109`, `:197`) table well. Cell-clicked (`:210`, `:226`), copy (`:238`), clear (`:252`) and select (`:262`) are each a different event with different assertions and `is` messages. A table saves only their ~4 lines of `deftest/testing/let` boilerplate each. **~−50, not −70.**
- **ui:** the six update-dialog-data tests (`:26`–`:88`) all go through the same `merge` (`src/laser_show/events/handlers/ui.clj:75`) and make a clean table. With open, close and active-tab, **~−45 holds.**
- **timing-link:** the clusters `:18`–`:33` and `:101`–`:137` are 53 lines, not ~75. Six one-assert rows plus a harness come to ~18 lines. **~−35, not −55.**
- **menu:** `:39`, `:50` and `:75` share the same four `is`. **~−25 holds.**
- **base-state:** the fixture note says "seven defs with the docstring". Only five have it (grid, projector, effects, cue_chain, ui). `menu_handlers_test.clj:11` and `timeline_handlers_test.clj:17` have none.

The unsampled files (keyframe, cue-chain add-preset, projector, modulator, triggers, zone-groups) I accept as written.

## 06 F2: the curve-point rules are tested in full in two domains

**Verdict: confirmed (~235).**
- **The functions are path-agnostic:** `src/laser_show/events/handlers/effect_params.clj:15-82` say so in their docstring (`:1-11`).
- **Every domain routes to them:** `chain/core.clj:31-38` sends `:chain/*-curve-point` to `chain/params.clj:20-36`, which calls `effect-params/*` with `(params-path config effect-path)`.
- **cue chains:** `cue_chain_handlers_test.clj:63-216` holds the 10 curve deftests and `:217-272` the 3 spatial ones.
- **effect chains:** `effects_handlers_test.clj` has update ×3 (corner, middle, sort), remove ×2 and add ×1. The range is **`:38-137`** (add ends at `:137`), not `:38-129`. Every case repeats a cue-chain rule.
- **projector effects:** `chain_params_handlers_test.clj:236-241` covers add, update and remove on `:projector-effects`.
- **Size:** no other test calls `effect-params` directly. About 310 lines become a 12-row table plus 3 spatial rows, ~65–75 lines, so **~235 is fair**.

## 06 F3: tests a neighbour already covers

**Verdict: confirmed but overstated; one cited neighbour doesn't cover.**
- **`timing_handlers_link_test.clj:35` `test-carabiner-connected`: covered.** `:54` starts from `:carabiner-connected? false` and checks the whole map after a connect.
- **`:45` `test-carabiner-disconnected`: not covered by `:54`.** `:54`'s `before` already has `:carabiner-connected? false`, so its failure row can't see a handler that leaves the flag true. The handler (`src/laser_show/events/handlers/timing.clj:270-280`) sets it inside one `assoc`, which `:54` would still pass without. `a-connects-answer-ends-its-wait-test` (`:91`) starts connected but reads only `:connecting` and the notice.
  - The true→false change *is* pinned elsewhere, but only outside the handler unit tests: `input/link_test.clj:364` (a fake Carabiner, slow) and `ui_test/toolbar_test.clj:131`.
  - **Either keep it, or first change `:54`'s failure row to start connected.**
- **`:150` `test-set-negative-phase-offset`: covered.** `timing.clj:133-135` is `(double (or offset 0.0))`, with no sign branch.
- **`list_handlers_test.clj:68`: covered.** It takes the same `selected-ids-override` branch (`list.clj:49-52`) as `:53`. The real `:ctrl-shift` case is `:118`.
- **`list_handlers_test.clj:221`: covered.** Select-all goes through `resolve-ordered-ids` and then `ex/chain-ordered-ids` (`extractors.clj:65`), which depends only on the path. `:208` takes the same path.
- **`ui_handlers_test.clj:47`: covered.** `:57` pins the same merge, and `:47`'s `:col` check is the shared `merge` at `ui.clj:75` that `:26` and `:70` already pin.
- **`ui_test/vibes_test.clj:122-127`: covered.** `events/handlers/vibes_test.clj:431-435` (`:vibe/toggle-cell :hit 0 2` leaves the state identical) covers it. The UI assertion is a negative, so it pins no wiring either.
- **Lines:** 19+8+14+11+9+6 = 67, not ~75. Keeping the disconnected test (9 lines) gives **~58**.

## 06 F5: isolation.clj's three isolators are one fn

**Verdict: confirmed.**
- **The bodies are identical:** `test_support/isolation.clj:20-29`, `:31-41` and `:43-52` differ only in `[property prefix leaf]`.
- **Only `isolate!` calls them:** `rg` finds callers of just `isolate!` and `isolated` (`dev/laser_show/probe.clj:64`, `test_runner.clj:364`, `ui_test/fixtures.clj:210`). Plans mention the three fns only as history.
- **Size:** `:20-64` is 45 lines and becomes ~17, so **~22–28**.
- **Pins named wrongly:** `ui-test.fixtures-test` doesn't touch isolation. The real pins are `test-support.isolation-test`, which checks only rig and add-ons, and `probe_test.clj:47`, which also checks only rig and add-ons.
  - **No test pins `laser-show.recent-file`'s isolation.** A wrong row in the new 3-row table would go unseen, so add a recent-file assertion to `isolation_test` in the same commit.
- **Stale docstring:** `isolated`'s docstring (`:67`) names only the rig file and add-ons.

## 07 F1: retire the non-safety as-before pins

**Verdict: confirmed as an owner decision. Lines ~645.**
- **None of the four is safety-listed.**
  - AGENTS.md's list is `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`, the `multi_engine`/`test_pattern`/`streaming_engine` hunks, "and their tests".
  - `.github/workflows/commit-trailers.yml` (`safety=` and `shared=`) matches none of `idn/encode_as_before_test.clj`, `output/sample_format_as_before_test.clj`, `animation/effects_pin_test.clj` or `animation/fit_guard_test.clj`.
  - Their requires (stream, output-config, types, effects, fit-guard) touch no safety namespace.
  - `animation/fit_guard.clj` thins and dims (reduces light only) and isn't listed.
  - `safety_as_before*` and `frame_rules_as_before_test` do test listed files ("their tests"), and the finding rightly keeps them.
- **The refactors merged:** `plans/2026-12-04-frame-copying/00-overview.md:3` says phases 2–4 merged at `6cc63379` and phase 5 at `a3c8a8c8`, with phase 6 Future.
- **Sizes:** encode 256 and sample-format 74 lines, both whole files. `effects_pin_test.clj:207-459` is ~253. The fit-guard part is `:348-425`, but `thin-takes-out-the-points-it-did-test` (`:415`) ends with three assertions that don't use the copies (keeper frame, `[]`, dark only). They should move into another deftest, so ~70 there. **Total ~645.**
- **Other pins confirmed:**
  - The encoder: `idn/reference_test` (the oracle), `wire_property_test` (`:218`, `:326`), `output_config_test`, `backend/idn_stream_test`, and `idn/encoder_wire_test` (`:46`, `:90`), which the finding didn't list.
  - `thin`: `fit_guard_test` `guard-invariants-test` (`:309`), plus `:101`–`:174`.
  - The effects: `effects-as-recorded-test` (`:169`).
- **Not otherwise pinned:**
  - `t/clamp-coord` and `t/clamp-unit` (`src/laser_show/animation/types.clj:66-79`, which promise "NaN and -0.0 too") have no direct unit test except `sample_format_as_before_test` and `effects_pin_test.clj:402`. `output/sample_format_test.clj:64` checks only the integer codes after clamping. If the pins go, add a 3-line bit test of the two clamps.
- **Dependency:** area 05's F10 (`05-output-tooling.md:149`, `:221`), an encoder refactor, names `encode-as-before-test` as one of its byte pins. Delete it only after that F10 lands or is dropped.

## 07 F3: the walks' replay and take-step → test-support.walk

**Verdict: confirmed but overstated (~30 net, ~20 in scope).**
- **The copies:**
  - `state/history_walk_test.clj:350-364` and `timeline/transport_walk_test.clj:380-394` are byte-identical: take-step and replay, 15 lines.
  - `vibes/engine_fuzz_test.clj:832` (take-step) and `:854` (replay) add `dt`, `(remove nil?)` and no uuid redefs.
  - `events/trigger_walk_test.clj:706` and `:742` run inside `c-fresh`, and the `try` wraps a 15-line body.
  - `timeline/takes_walk_test.clj:367` loops over `model/apply-op` from a seeded `initial-cue`, under two redefs.
- **What a shared replay keeps:** the loop is shared, but each site keeps its wrapper (`with-redefs`, `c-fresh`, seed). The exception messages also differ (`"exception: Class: msg"`, `(bad …)`, `(str "exception: " e)`).
- **Constraint:** `engine_fuzz_test/take-step` is public because `vibes/engine_soak_test.clj:50` calls it, so it must stay callable.
- **Size:** about 5–6 lines saved per replay ×5, plus ~2 per take-step ×4, minus ~12 lines of helper in `walk.clj`. **~30 net.**

## 07 F4: call f on an interrupted thread, 5 copies

**Verdict: confirmed (~35–40).**
- **Three identical 11-line defns:** `services/show_clock_test.clj:126`, `input/djlink_test.clj:125`, `input/link_test.clj:514`.
- **Two inline copies:** `input/gamepad_test.clj:218-228` and `input/devices_test.clj:386-396`.
- **The same three-`is` tail follows each**, apart from the message "stop!" vs "release!".
- **A sixth, more general copy exists:** `common/worker_test.clj:118` `worker-interrupt-on-thread [before f]`, in 07's own scope. Fold it in, or build on it.
- **Size:** ~49 copied lines become a ~12-line helper in a new namespace plus 5 calls. **~35–40 net**, or ~45 with the tail helper.

## 07 F9: persistent_test session-reset table and round trip

**Verdict: confirmed but overstated (~45–55).**
- **Round trip:**
  - `save!` and `open` exist at `state/persistent_test.clj:72-80`.
  - The hand-written `apply-loaded-project (build-initial-state) (read-project f) f` sites are `:303`, `:315`, `:347`, `:374`, `:466`, `:514`, `:532`. `:226` opens onto `on-another-rig`, not a fresh state.
  - Three sites write `files`, not `(project-files saved)`: `:224`, `:345`, `:513`. `:345-346` also asserts the read between write and open.
  - Each write sits in an `is`, which `save!` doesn't keep, and `save!` also calls `mark-saved`.
  - **~2 lines a site, ~16–20 in total**, not ~24.
- **Session reset:**
  - The seven deftests exist: `:435`, `:486`, `:549`, `:559`, `:575`, `:792`, `:884`, about 81 lines together.
  - Their busy-state literals (4–7 lines each) stay as rows.
  - `:575` opens a hand-built content-only file, not `project-files busy`.
  - `:435` and `:559` have extra assertions (the defaults, "not saved").
  - A table comes to ~50 lines, so **~30 saved**.
- `:575` touches calibrating and identify state, not the test pattern's brightness clamp, so no safety trailer is needed.
