# 02 — Duplicated logic (tech-debt review, 2026-12-13)

Read at `tech-debt-review/review` = origin/master `801b24f4`. Lens: quality-review checks 2 (copied checks/readers), 3 (`or` defaults) and 4 (hand-made finite checks), across `src/` and `test/`. Verified with `rg`/`sed` (*Ran* = grep run and sites read); no tests run.

## 1. Summary

The 12-07 consolidation review's "helper copied because its home is in a view ns" row is only partly done: `views/components/text/count-text` exists, but `zone_groups/plural`, two `owners-text`, two `number-text`, two `addon-title` and three port-range checks are still copies, and several now **disagree** in small ways. Hand-made finite checks (`(and (number? v) (Double/isFinite …))`) survive in four namespaces beside `cue-timing/finite`/`finite-in`, two of them in the safety stage (owner's call). Tests carry ~5 private `eventually` polling loops and 3 private temp-dir helpers although `test_support/wait` and `test_support/files` exist, plus 10 private `close?` and 6 `near?` tolerance helpers. None of this is High-severity by itself; the disagreeing copies are the ones worth fixing first.

## 2. Findings

1. **`owners-text` written twice, different signatures** — Med, *Ran*. `events/handlers/zone_groups.clj:108-120` (arity 2/3, own `plural` at `:77`, returns nil for none) vs `views/dialogs/rig_report.clj:102-107` (arity 3, `text/count-text`, `(or effect-cells 0)` defaults, returns `""` for none via `u/and-list`). The same "who refers to this" sentence is built two ways; the nil-vs-empty and `or`-nil handling already differ. Prior: 12-07 row 35 / 02 F8 → **open**.
2. **`plural` ≡ `text/count-text`** — Low, *Ran*. `zone_groups.clj:77-78` is a byte copy of `views/components/text.clj:20-23`. It exists because handlers can't require a views ns. Fix by moving `count-text` (and `whole-long`) to `common/util` or a non-view text ns. **Open**.
3. **`number-text` twice, disagree on bad values** — Med, *Ran*. `routing/zone_patterns.clj:136-140` uses `(== x (Math/rint x))` then `(long x)` — for `##Inf` `rint` equals x and `(long ##Inf)` silently yields `Long/MAX_VALUE`; NaN falls to `format` → `"NaN"`. `views/components/zone_pattern_editor.clj:35-38` uses `text/whole-long` (finite, in-range). Same label, two outputs for a bad saved number. **Open**, and the routing copy is the buggy one.
4. **`addon-title` twice, slightly different** — Low, *Ran*. `subs.clj:949-951` (with file fallback) vs `events/handlers/addons.clj:34-36` (no fallback). One fn with an explicit fallback arg in `output/addons` (data owner). **Open** (12-07 08 F5).
5. **Port 1–65535 check ×3 + range literal ×2** — Low, *Ran*. `events/handlers/projector.clj:271-273 valid-port?`, `output/lsps.clj:93`, `views/components/commit_field.clj:22`; the `:max 65535` in driver config descriptors `idn/driver.clj:164`, `output/lsps.clj:51`. The descriptor already states the range: the checks could read it (`:min`/`:max`) or call one `output.driver/valid-port?`. 12-07 counted ×5 → **partly fixed**.
6. **Hand-made finite checks beside `cue-timing/finite`** — Med, *Ran*.
   - `vibes/rotation.clj:19-22 setting` = `(or (cue-timing/finite v) default)` written by hand.
   - `animation/fit_guard.clj:19-24 clamped` = `cue-timing/finite-in` (`cue_timing.clj:46`) re-implemented with `compare`.
   - `timeline/recording.clj:1304, 1477`, `timeline/model.clj:282` — raw `Double/isFinite` on values already doubles; acceptable inner-loop reads, Low.
   - **Safety stage (owner's call, name only):** `idn/frame_rules.clj:13` and `animation/safety.clj:42` each define the same private `finite?`. Not proposing a move.
7. **`now-ms` ×3** — Low, *Ran*. `backend/output_errors.clj:26`, `input/djlink_sim.clj:22`, `input/djlink.clj:223` each wrap `System/currentTimeMillis`; `common/timing` is the documented home for clock reads (AGENTS.md). 28 raw `currentTimeMillis` calls in `src/` besides.
8. **Small clamp copies** — Low, *Ran*. `timeline/replay.clj:103 clamp01`, `views/components/safety_editor.clj:30 clamp1`, `timeline/layout.clj:270 clamp` duplicate `common/util/clamp` (`util.clj:23`) or `types/clamp-unit` (`animation/types.clj:22`). `animation/safety.clj:44 clamp1` is safety stage — leave.
9. **`count-text` name collision** — Low, *Read*. `views/tabs/shows.clj:50` is a private `count-text` with a different meaning (shows summary) shadowing the shared `text/count-text` name; rename to `summary-text` when touching it.
10. **Test polling loops bypass `test_support/wait`** — Med, *Ran*. Private `eventually`/`eventually?` in `backend/streaming_engine_test.clj:168` (uses `Thread/sleep` 5 ms), `backend/output_thumbnail_test.clj:53`, `input/devices_test.clj:42`, `input/djlink_test.clj:25`, `ui_test/projectors_layout_test.clj:59`; `test_support/wait/until` (`wait.clj:16`) is the shared one. Hard-coded 2 s deadlines differ per copy → different flake margins on slow CI. 12-07 07 F4 (interrupted-thread ×6) — check separately, not re-verified.
11. **Temp-dir helpers bypass `test_support/files`** — Low, *Ran*. `output/addons_test.clj:27 temp-dir!`, `ui_test/rig_report_test.clj:24`, `ui_test/addons_settings_test.clj:35 with-temp-dir` vs `test_support/files.clj:7,20`.
12. **Tolerance helpers** — Low, *Ran*. `defn- close?` in 10 test files (e.g. `services/show_clock_test.clj`, `timeline/replay_test.clj`, `animation/pulses_test.clj`) and `near?` in 6, with differing epsilons. A `test_support/approx` with an explicit epsilon arg; keep per-file epsilons as named values. Do not touch safety tests' tolerances (owner's yes).

Not re-verified here (from 12-07, status unknown): pattern-pad vs zone-map-pad handlers/subs (02 F7), learn menus ×4 (01 F3), keyframe spatial math ×2 (03 F6/F7), `output-errors/guarded` for 11 try/report copies (05 F9), walk `replay` ×5 in tests (07 F3 — `defn- replay` still in 6 test files, *Ran*, so likely **open**).

## 3. Proposed improvements

**Quick wins (S, low risk)**
- Q1. Move `count-text`, `whole-long` from `views/components/text.clj` to `common/util` (or `common/text`); delete `zone_groups/plural`; point `rig_report` and `zone_pattern_editor` at it. (F2, F9)
- Q2. `routing/zone_patterns/number-text` → use `whole-long`; make it public in the shared ns and delete the editor copy. Add a unit test with `##Inf`/`##NaN`. (F3)
- Q3. `vibes/rotation/setting` → `(or (cue-timing/finite v) (get defaults k))`; `fit_guard/clamped` → `cue-timing/finite-in`. Run `fit_guard_test` and its as-before pin. (F6)
- Q4. `now-ms` → `common.timing` reader. (F7) Clamp copies → `u/clamp`. (F8, excl. safety)
- Q5. Tests: replace private `eventually`/temp-dir helpers with `test-support.wait/until` and `test-support.files`. (F10, F11)

**Medium (M)**
- M1. One `owners-text` in `routing/refs` (owner of ref users) returning nil for none; both call sites use it; drop `or` defaults by passing 0. (F1) Covered by rig-report and zone-group UI tests.
- M2. Port validity from the driver descriptor: `output.driver/valid-config-value?` reading `:min`/`:max`; use in projector handler, LSPS `open`, `commit_field`. (F5)
- M3. `addon-title` in `output/addons` with explicit fallback. (F4)
- M4. `test_support/approx` (`close?` with explicit eps) and migrate non-safety tests. (F12)

**Larger**
- L1. Re-audit 12-07's in-domain copies (02 F7, 01 F3, 03 F6/F7, 05 F9) and fold the open ones into the per-area lanes; this report did not verify them.
- Safety-stage `finite?` ×2: list for the owner only.

## 4. Order and dependencies

Q1 before M1/Q2 (they need the shared home). Q3 touches `animation/` → frame contact sheet not needed (no frame change) but run `fit_guard_test`. Q5/M4 conflict with any test-area lane (03/06/07 perspectives) — give test helpers to one lane. M2 touches `output/` and handlers; coordinate with the output-tooling perspective. Stale-ish: `plans/2026-12-07-consolidation-review/00-overview.md@5257d6b5` row 35 lists items now partly done; update its status when Q1/M1/M2 land.
