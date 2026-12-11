# Shrink review, as built: L4 sweep (wave 2)

**Branch:** `shrink-review/sweep` (worktree `../laser-idn-worktrees/shrink-review-sweep`), base `shrink-review/integration` at `e2cbfb4b`. Plan: `10-implementation.md` § 4 L4.
**Lines:** `git diff --stat $(git merge-base shrink-review/integration HEAD)..HEAD -- src test`: 91 files, +411 −1043 (net **−632**); src alone 86 files, +376 −1040 (net −664).

## Commits

| # | Item | Commit | Subject |
|---|---|---|---|
| 1 | 04 F2 (tool) | 714161de | build(callgraph): dead lists internal fns, public with only their own namespace's callers |
| 1 | 04 F2 | 051a8003 | refactor(animation): make the fns only their own namespace calls private |
| 1 | 04 F2 | febf14cd | refactor(output): … IDN, LSPS, driver and input fns … |
| 1 | 04 F2 | 5efaf050 | refactor(events): … handler fns … |
| 1 | 04 F2 | 1844382f | refactor(routing): … routing and rekordbox fns … |
| 1 | 04 F2 | 88107901 | refactor(state): … state fns … |
| 1 | 04 F2 | 07e07209 | refactor(timeline): … timeline, triggers and vibes fns … |
| 1 | 04 F2 | afed8952 | refactor(views): … views, css and subs fns … |
| 2 | 04 F3 (Q2a) | fef1a640 | refactor(routing): one reader of a projector's driver, rig/driver-id and rig/idn? |
| 3 | 01 F5 | 8aea775e | fix(routing): a :step-on that isn't a keyword reads as the beat everywhere |
| 4 | 01 F4 | fb48af9e | refactor(timeline): one bar.beat label, which floors, and one beats-per-bar |
| 5 | 05 F7 | 58d05035 | refactor(views): the safety editor and the rig cards read the zone with safety/readable |
| 6 | 01 F2 | 5e223431 | docs: trim Parameters/Args/Example blocks that restate the arg list |
| 6 | 01 F7 | ab48f931 | refactor: drop four destructured keys nothing reads |
| 6 | 05 L3 | d1cf7bc3 | fix(backend): stop-all! warns of a streaming thread still running after its join |
| 7 | review should-fix 2 | 7fecf422 | refactor(state): the rig file's merged paths come from document-paths |
| 7 | review nit 2 | 8eb17384 | refactor(routing): rig/display-name names one projector map, without a state |

## What changed

1. **`callgraph dead`'s `internal` kind.** `callgraph/internal [config g]`: a src `defn`/`defmacro` the app reaches, public, not an app root, every user in its own namespace. `dead` prints those rows after the dead ones (`internal own-ns file:line var 0`). New config key `:keep-public` (pattern → reason) in `scripts/callgraph.edn`: `types/unit-box` (`:inline`), `zone-effects/log-once*` and `state.core/register-domain!` (macro expansions, which the graph sees as same-ns uses), `css.colors/parse-hex` (docs/CSS_COLOR_SYSTEM.md shows it as the API), and the three safety-stage namespaces. Fixture: `fixture.lib/expanded` (a macro's expansion) and `expanding`; `callgraph_test/internal-vars`, and the `-main` callees row grew by those two.
   - At the base the list was **201 fns** (not the lens's 57 in scope / 396 vars repo-wide: it counts fns and macros only, and wave 1 had moved some). Skipped: the three macro/inline ones and `parse-hex`; none of the safety stage, `output/api`, `jfr_profiler` or `djlink_sim` was on it. **198 made private**, their docstrings deleted (mechanically, `/tmp/l4/privatize.py`). `hello.clj`'s two (`send-service-map-request`, `enumerate-device-services`) went too: the plan's skip list names only `service-type-name`.
   - After: `clj -M:callgraph dead | grep ^internal` is empty. Dead rows unchanged (65 lines).
   - `docs/RECORDED_SHOWS.md` names `model/comp-take`, now private: it still resolves (`docs-test` green).
2. **One driver reader.** `output.driver` requires `routing.rig`, so rig couldn't call `driver/projector-driver-id`. The home moved: public `rig/driver-id` and `rig/idn?`, and `driver/projector-driver-id` is deleted (no pass-through). Sites: `rig.clj` (×2), `rig_file/free-id`, `output_runtime/wanted` (drops its `output.driver` require), `output/driver.clj` ×2, `handlers/projector.clj` ×7 (discovered-projector, set-manual-driver, manual-form-add, drop-discovered-output ×2, the scan match, settings), `subs.clj` ×4. The test moved from `driver_test` to `rig_test/driver-id-is-idn-without-one-test`.
   - **Deviation:** `driver-id` is `(or (:driver m) :idn)`, not `(:driver m :idn)`. The add dialog seeds `:driver nil` (`domains.clj:182`) and its readers used `(or driver :idn)`; one rule needs the `or`. A projector with an explicit `:driver nil` (only from a hand-edited file) now reads as IDN instead of a driver named nil. `set-manual-driver :idn` on a fresh dialog is now a no-op (it was already IDN by every reader).
3. **`zone-remap/step-on`**, used by `pattern-t` (per tick: one `keyword?` check, no allocation; *unverified* by the scorecard, no speed claim), `zone_patterns` rate-text and cycle-rate-text, `zone_pattern_editor` (its `step-source` is gone) and `step_grid` ×2.
4. `layout/bar-beat-label` public and floors (`+1e-9`); recording's `ruler-label` gone. `cue-timing/beats-per-bar` (`^:const 4`) replaces the defs in `zone_maps` and `layout` and the literals in `recording` (bar-floor, count-in), `step_grid`, `zone_pattern_editor`. New `layout-test/bar-beat-label-names-the-beat-a-beat-is-in-test` pins floor.
5. `safety_editor` and `subs/rig-cards` call `safety/readable`. `subs`' `catch Exception` → `ExceptionInfo` checked: `normalize` throws only `bad`'s ex-info for anything EDN or a handler can make (non-map, bad rectangles, a string, a set). Only a sorted map with non-keyword keys could throw a ClassCastException, and nothing makes one.
6. **01 F2:** `frame_profiler`, `input/events`, `osc`, `midi`, `common/timing`, `timeline/model`. Kept: `streaming_engine/create-driver-engine`, `frame_service`, `multi_engine` (every line a default, an invariant or a shape; multi_engine is safety-adjacent), `animation/` (the deslop anim lane's keep-units rule), `subs/global-trigger-mode`, `css/dev reload`'s return shapes. **01 F7:** `modulator_registry` `description`, `rig_file` `:as sid`, `keyframe_modulator_panel` `enabled?`, `scale_canvas` `id` (`jfr_profiler`'s pair is read now). **05 L3:** `stop-all!` warns `Streaming engine <id> is still sending after 1000 ms; closing its session under it (C-4)`.
7. `domains/loaded-value [row default loaded]` is the load rule both `persistent/replace-at-path` and `rig-file/apply-rig-document` call; `rig_file`'s `merged-paths` is gone (it iterates its `:owner :rig` rows). The merge is persistent's one-level-deep one; `[:rig]`'s defaults are flat, so every file reads the same. `rig/display-name [projector id]`; `projector-name` calls it; the 11 fake-state calls (`projectors.clj` ×2, `subs.clj` ×5, `rig.clj`'s move notices ×4) use it.

## Red runs

- Item 3: `zone-patterns-test/a-step-on-that-isnt-a-keyword-reads-as-the-beat-test` failed on the old readers: `"on each hit"` for text, `pattern-t` 4.0 and 0.0 instead of 18.25, `ClassCastException` (Long/Double/map → Named) in `describe`. Green after.
- Item 6 (05 L3): `streaming-engine-test/stop-all-warns-of-a-thread-still-running-after-its-join-test` (send 0 blocked 1.5 s, `STOP_JOIN_MS` 100): no warning on the old `stop-all!`; green after.

## Tests run (mac-arm, focused, one run at a time; all green at the end)

- After item 1: the 48 unit namespaces matching the touched src namespaces + `routing-contract-test` (774 tests, 91949 assertions), `comments-test`, `docs-test`, the reflection check (it loads every src ns), `callgraph-test`.
- Item 2: `rig-test`, `output.driver-test`, `rig-file-test`, `projector-handlers-test`, `subs-test`, `output-runtime-test`, `output-lifecycle-test`.
- Item 3: `zone-patterns-test`, `zone-remap-test`, `routing.step-grid-test`, `views.components.zone-pattern-editor-test`, `views.components.step-grid-test`, `zone-maps-test`.
- Item 4: `recording-handlers-test`, `layout-test`, `recording-test`, `zone-maps-test`, the two view tests above.
- Item 5: `subs-test`, `animation.safety-test` (unchanged), UI `safety-editor-test`.
- Item 6: `streaming-engine-test`, `output-lifecycle-test`, `input.events-test`, `osc-test`, `midi-test`, `timeline.model-test`, `registry-property-test`, `rig-file-test`, `keyframe-modulator-panel-test`, `comments-test`.
- Item 7: `rig-file-test`, `persistent-test`, `document-paths-test` (unchanged), `rig-store-test`, `rig-load-test`, `migration-test`, `open-sweep-test`; `rig-test`, `subs-test`, `views.tabs.projectors-test`, `projector-handlers-test`, `rig-handlers-test`.
- UI headless: zone-patterns, step-grid, toolbar, projector-drivers, rig-card, preview, modulator-editor, main-window (120 tests); projectors-layout, grid, status-bar, now-playing, vibes, timeline-editor, settings, rig-report (112 tests).
- End: kondo `src test scripts --parallel --fail-level warning` 0/0; reflection check passes (no baseline change); `strip-comments --check` and strict unused-binding on every touched file: clean (the deslop pass found nothing to change, so no deslop commit).

## Left (integrator / others)

- **Contact sheet** for the `routing/` change (item 3 changes only a non-keyword `:step-on`; items 2 and 7 are readers): § 8 gives it to the integrator.
- `OUTPUT_WALK_SEEDS=200 … output-runtime-walk-test`: `output_runtime.clj` and `streaming_engine.clj` changed (a reader and a log line). No walk step added for the warning (05 L3 left it optional).
- `dev/laser_show/output_watch.clj:61` still writes `(not= :idn (:driver projector :idn))`: not in my files (request below).
- The deslop and quality-review skills could name `callgraph dead`'s `internal` kind (`.agents/skills/deslop/SKILL.md:25` lists none/test-only/dev-only).
- Seen, not done: `recording/count-in-beat` and `zone-maps`' bar quantize (`zone_maps.clj:128-140`) are the same snap-to-next-bar rule; review should-fix 1 (`timeline_cue_editor` `start-rename`) was not in § 4 L4.

## Contact sheets (integrator)

`cue-sheet!` of the zone-shows fixture (`zone_shows_test`'s `fixture-files`), rig `:legacy`, maps `:map/left-right` and `:map/custom-1`, cells `[0 0]`…`[3 0]`, `legacy/beats`: written on `shrink-review/integration` at `e2cbfb4b` (before) and on `shrink-review/sweep` at `6204e338` (after). All eight PNG pairs are byte-identical (`cmp`); `[2 0]` (the Shift zone pattern stepping a circle across Lasers 1–3) was read. No frame changed.
