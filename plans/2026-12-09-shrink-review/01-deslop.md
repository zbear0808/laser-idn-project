# 01 · Deslop lens over the whole tree

**Status:** Review (2026-12-09)   **Read at:** `e842569c` (branch `shrink-review/review`, head `8bc1b89c`, which adds only the brief)

Paths are under `src/laser_show/` unless they start with `test/`, `dev/`, `scripts/` or `plans/`.

## 1. Summary

The deslop skill was already run over the whole tree (`ac381033`, `plans/2026-12-07-repo-deslop`, deleted since), and the 12-07 consolidation review mined the rest, so this lens finds little that is both new and big. Checks that come back clean: `clj -M:strip-comments --check` over every root has **0 findings** (comments, private docstrings, comment blocks); kondo with the stricter `:unused-binding` (destructured keys and `:as` too), `:unused-private-var` and the redundancy linters finds **6 real unused bindings** in src, and none of them is a dead argument; only **1 `:or` and 2 `(or x lit)`** were added to src/dev since the deslop pass; `clj -M:callgraph dead` is down to 62 rows from the review's 209, and every row left is one the consolidation's 12-dead-code-plan kept on purpose (test seams, dev tools), except `extractors/projectors-items`, which is a prior finding. What's new: about **15 copied test helpers the earlier lists missed**, with the context-menu "fire this item" family the largest; **`Parameters:`/`Returns:` docstring blocks outside `events/`** that the events-only prior finding doesn't cover; **four 1-line pass-through handlers in `projector.clj`**; and four **defaults or readers kept in several places, two of which disagree** (`:step-on`'s `:clock`, the ruler's bar.beat label). **Total I could check: about 150 src and 170 test lines**, most of it Low severity.

## 2. Findings (most saving first)

### F1 · Test helpers copied between test namespaces that no earlier list names — Med · test −150…−180 net · S

*Ran*: an edamame script (`/tmp/deslop-scan/deslop_scan.clj`, §7) that groups every `defn`/`defn-` in `test/` by its exact body. It finds 78 groups. The ones below are **not** in consolidation 06 F4, 07 F3/F4/F12, tech-debt/09 § 1.3/P5, or the deslop's `as-built-tests.md`, as far as the plan text says (*Ran* `grep` of each name over those files). Lines are per copy (edamame's `:end-row`).

| Helper (copies) | Sites | Lines each | Home |
|---|---|---|---|
| **Fire an item of the showing context menu**, 9 private variants | `ui_test/shows_tab_test.clj:72` & `shows_cdj_views_test.clj:78` `menu-item!` (identical, 11), `learn_controls_test.clj:37` `lc-menu-item` (by id), `grid_test.clj:393` & `step_grid_test.clj:67` `fire-menu-item!`, `takes_test.clj:161` `lane-menu-item!`, `:251` `fire-takes-menu-item!`, `timeline_editor_test.clj:1198` `fire-clip-menu-item!`; `takes_test.clj:220` `takes-clip-menu` = `timeline_editor_test.clj:1189` `clip-menu` (identical, 8) | 5–11 | `ui/showing-context-menu` and `ui/fire-menu-item! [menu-or-items {:text t} \| {:id id}]` in `ui_test/testfx.clj`, beside 06 F4's `ui/context-menu-texts`. Keep each caller's `is` message. ~−45 |
| `with-dev-property` | `renderer_wiring_test.clj:29`, `events/core_test.clj:38` | 10 | `test_support/` (a `with-system-property`) −10 |
| `scaled` + `max-diff` | `vibes/reactions_test.clj:40,48`, `test_support/starter_test.clj:69,77` | 10 + 7 | one copy, the other requires it −17 |
| `a-show` / `sync-show` | `ui_test/shows_cdj_views_test.clj:31`, `views/components/show_table_test.clj:92` | 10 | a shows fixture −10 |
| `push!` | `ui_test/dialogs_test.clj:93`, `takes_test.clj:79`, `cue_chain_list_test.clj:150` | 4 | `fixtures` −8 |
| `gated-write` | `state/rig_store_test.clj:199`, `events/menu_system_handlers_test.clj:79` | 7 | −7 |
| `app-dispatcher` + `handled?` | `input/link_test.clj:85,92`, `input/devices_test.clj:35,48` | 6 + 5 | `input_fixtures` −11 |
| `run-effect` | `animation/effects/intensity_test.clj:8`, `animation/registry_property_test.clj:211` | 5 | −5 |
| `loaded!` | `ui_test/discovery_drivers_test.clj:44`, `projector_drivers_test.clj:45` | 5 | −5 (goes with 06 F4's `circle-cue`, same two files) |
| `file-item` | `ui_test/rekordbox_import_test.clj:29`, `menu_bar_test.clj:25` | 5 | −5 |
| `brightness` | `vibes/reactions_test.clj:136`, `services/show_clock_test.clj:905` | 5 | −5 |
| `record-dispatches!` | `ui_test/step_grid_test.clj:285`, `modulator_editor_test.clj:483` | 5 | −5 |
| `zones_test` ↔ `zone_patterns_test` leftovers: `open-editor!` (4), `chip-items` (4), `texts` (3), `item-text` (2, also `step_grid_test:64`), `cue` (1) | `ui_test/zones_test.clj:29-67`, `zone_patterns_test.clj:37-63` | 1–4 | with 06 F4's `open-perform!`/`has-class?` from the same two files −14 |
| `lasers`, `press` | `routing/zone_patterns_test.clj:21,302`, `views/components/zone_pattern_editor_test.clj:74`, `routing/zone_remap_test.clj:253` | 4, 3 | −7 |
| `routing-on` ×3 | `routing/compose_test.clj:52`, `scale_test.clj:22`, `rig_test.clj:689` `zone-routing` | 3 | −6 |
| views-tier `projector`, `selected` ×3 | `views/child_context_retention_test.clj:111,147`, `published_effects_test.clj:70,73`, `chain_editor_subscriptions_test.clj:68` | 3, 2 | `views.harness` −7 |
| smaller pairs | `learned-all` (`subs_test.clj:569`, `vibes/library_test.clj:441`, 4), `open-vibes!` (`perform_test:56`, `vibes_test:42`, 4), `pick!` (`preset_param_editor_test:55`, `color_picker_test:33`, 4), `device`/`scanned` (`rig_strip_test:26`, `projector_handlers_test:462`, 4), `lit-circle`/`frame` (`fit_guard_test:25`, `scale_timing_test:20`, 4), `rename-cue!` (3), `node` (`osc_settings_test:15`, `link_settings_test:15`, 3), `kept?`/`drag-kept?` (3), `position` (3), `set-items!`/`items` (3+1), `main-stage` (2), `fader` (2), `fx-on?` ×3 (1), `without-notices` (1), watchdog/engine `press`/`release` (1) | | | ~−40 |

How counted: (copies − 1) × lines, minus ~1 line per new require; homes that already exist (`testfx`, `fixtures`, `views.harness`, `test_support`) add no namespace. Two copies that are near but not equal stay out (the scan matches bodies exactly). Not `idn/frame_rules_test.clj:37` `finite-point?` = `test_support/points.clj:4`: safety (07 § rejected). `effects_pin_test.clj:252` `p2-rgb->hsv` is an as-before pin (Q1). Pinned by each namespace's own run; for UI ones `clj -M:test-ui:<platform>:test-ui-headless -n <ns>`. *Ran* (script), *Read* (each row's pair).

### F2 · `Parameters:`/`Returns:`/`Example:` blocks outside `events/` that restate the arg list — Low · src −80…−120 · S

*Ran* a docstring scan (`/tmp/deslop-scan/docs_scan.clj`): 128 docstrings carry such a block, **691 lines** in all. Consolidation 02 F1 owns `events/` and `state/serialization.clj`/`state/core.clj` (~236 of them). The deslop's anim lane applied the keep-units rule to `animation/` (191 lines), so what's left there mostly gives a range and stays. The rest:
- `css/colors.clj:103-151` (24 lines): `Returns: Lightened hex color string`, `Darkened hex color string`, … one per fn.
- `profiling/frame_profiler.clj:36-130` (38): `Parameters:` + `Example:` per REPL fn. Goes with Q2 (the JFR/profiling layer) if it's deleted anyway.
- `idn/fragmentation.clj:41-49`, `:73-78`, `:89-96`, `:141-149`, `:238` (53) and `idn/stream.clj` (23): `- frame: Vector of points`, `Returns: Boolean`, `(default 1400)` three times (see F5). Keep the Stream § citations.
- `input/events.clj:9-62` (12): `- source: Input source identifier` ×5; keep the `0.0-1.0` and `0-127` lines.
- `backend/streaming_engine.clj:109` (21), `views/components/grid_cell.clj`, `gradient_cache.clj` (~10).

By eye about a third to a half of each block is a name list; I count ~100 lines removable, the rest being ranges and units. `laser-show.comments-test` and kondo check the result. *Ran* (scan), *Read* (samples).

### F3 · Pass-through handlers — Low · src −25 · S

*Ran* (scan, "body is one call of the same params"), *Read*:
- `events/handlers/projector.clj:553-563`, `:580-582`: `handle-projectors-set-safety-coordinate`, `-drag-safety`, `-reset-safety`, `-remove-blocked-area` are each `(handle-reviewed-zone-edit event)`. One `case` arm `(:projectors/set-safety-coordinate :projectors/drag-safety :projectors/reset-safety :projectors/remove-blocked-area) (handle-reviewed-zone-edit event)` replaces the four fns and four arms (`:650-654`). −18. **Safety-adjacent**: it routes safety-zone edits, but changes no guard or assertion (AGENTS.md "Free: refactors that leave the safety assertions alone"). Run `laser-show.events.projector-handlers-test` unchanged.
- `events/handlers/input.clj:501-503` `handle-input-cancel-learn` and `events/handlers/vibes.clj:168-170` `handle-wizard-cancel`: both `(cancel event)`. Call `cancel` in the arm (`:584`, `:222`). −6.
- `events/handlers/zone_groups.clj:83-84` `group-name` is `rig/ref-name` (2 callers). −2.
- Not proposed: `animation/types.clj:161` `make-frame` (`vec`, 32 callers, names a concept), `output/api.clj` (the add-on API), `common/timing.clj:8` `nanotime` (a seam tests redef), `state/clipboard.clj:107` `->system-text` (the clipboard's format, one name).

### F4 · The ruler's bar.beat label, copied with a different rounding, and 4 for `beats-per-bar` — Low (copies that disagree) · src −8 · S

- `timeline/recording.clj:434-438` `ruler-label` copies `timeline/layout.clj:263-267` `bar-beat-label`, but floors (`(Math/floor (+ beat 1e-9))`) where the ruler rounds (`Math/round`). The punch refusal (`recording.clj:446`) names "bar N" for the brace end; for a brace end that isn't on a whole beat the two give different text. Make `layout/bar-beat-label` public (recording can require layout; layout doesn't require recording, *Read* both ns forms) and decide the rounding once. −4.
- `beats-per-bar` is defined twice, `routing/zone_maps.clj:115` and `timeline/layout.clj:252`, and written as `4` at `timeline/recording.clj:365` (`bar-floor`), `:401`, `:438`, `views/components/step_grid.clj:89`, `views/components/zone_pattern_editor.clj:437`. One def in `animation/cue_timing.clj` (every one of these may require it). −2 net, five literals named.
- Pinned by `laser-show.events.recording-handlers-test` (the punch refusal text), `laser-show.timeline.layout-test`. *Read*.

### F5 · A default written at each reader — Low · src −5 · S (one copy pair disagrees)

- **`:step-on`'s `:clock`.** `routing/zone_remap.clj:52` `pattern-defaults` holds it, yet five readers restate it: `zone_remap.clj:100` `(or (:step-on params) :clock)`, `routing/zone_patterns.clj:159` `(or step-on :clock)`, `:185` `(and step-on (not= :clock step-on))`, `views/components/zone_pattern_editor.clj:44-46` `step-source` (`(if (keyword? s) s :clock)`), `views/components/step_grid.clj:88` `(or step-on :clock)`. They disagree on a non-keyword saved value (text from a hand-edited file): the editor says "The beat", while `zone_remap` treats it as a pulse source with no count (the pattern stands still) and `rate-text` prints "on each <text>". One public `zone-remap/step-on [params]` that returns a keyword source or `(:step-on pattern-defaults)`, used at all five. ~−3. `zone_remap.clj:100` runs per tick: **needs evidence** (scorecard) for that site only, or leave it as is and point the four UI readers at the new fn.
- **The `:idn` driver.** `output/driver.clj:168` `projector-driver-id` is "`:driver`, `:idn` without one", but the same default is written at 9 sites: `routing/rig.clj:168` (private `idn?`), `:470`, `state/rig_file.clj:90`, `events/handlers/projector.clj:149`, `:284`, `:448` (×2), `subs.clj:956`, `:1670`. Routing may not require `output.driver` (device registry), so make `rig/idn?` public and call `projector-driver-id` where `output.driver` is already required. 0 lines; one default instead of nine. *Ran* `grep -E '\(:driver [a-z-]+ :idn\)|\(or driver :idn\)'` = 9.
- **`(or state :stopped)`** at `views/tabs/shows.clj:59` and `views/components/visual_editors/timeline_editor.clj:472`: `state/domains.clj:547` seeds `[:backend :input :mtc :state] :stopped` and `input/mtc.clj:168` `status` always writes one, so both are dead. −2 (with 00-overview Q12, the two MTC chips).
- **`idn/fragmentation.clj:23` and `idn/driver.clj:32`** each define `DEFAULT_TARGET_MTU 1400`; `output/driver.clj:195` reads the driver's, fragmentation its own. One def (fragmentation's, which driver requires). And `fragmentation.clj:50` destructures `color-bit-depth xy-bit-depth` and never reads them (strict kondo). −4. IDN code, not an oracle; the `:or` kwargs there were already judged "not a clear call" (05 § rejected), so only the duplicate constant and the dead keys are proposed.

### F6 · `app.clj:50-59` prints what `log/error` already logged — Low · src −6 · S

`default-error-handler` calls `(log/error ex …)`, then prints the message, the `ex-data` and the stack trace to stderr again. `resources/logback.xml:4-12` sends every log line to a `ConsoleAppender`, and an `ExceptionInfo`'s logged trace carries its data. Keep the `log/error`. *Read*. Check: `laser-show.app-startup-test`.

### F7 · Small unused destructured keys (strict kondo) — Low · src −2

*Ran* `clj -M:kondo --lint src dev scripts build.clj` with `:exclude-destructured-keys-in-fn-args false`, `:exclude-destructured-as false`. Besides cljfx components' unread `context` (fine) and `dev/cljfx/dev/help.clj` (a copied jar file): `animation/modulator_registry.clj:78` `description` (goes with 03 F2's table), `state/rig_file.clj:137` `:as sid`, `views/components/visual_editors/keyframe_modulator_panel.clj:306` `enabled?`, `views/components/visual_editors/scale_canvas.clj:58` `id`, `profiling/jfr_profiler.clj:306` `effect-count point-count` (Q2), plus F5's fragmentation pair. Drop each key.

### F8 · One `(is true)` placeholder — nit · test −1

`test/laser_show/ui_test/timeline_visual_test.clj:128`: the test's `ui/wait-for!` calls already fail it. The `(is true)`s in `ui_test/fixtures_test.clj:64,69` and `runner_samples/tiny.clj` are the point of those tests: keep. *Read*.

## 3. Proposed work

**Quick wins (one commit each, S, low risk)**
1. F3: fold the four projector wrappers and the two cancel wrappers into their `case` arms. Tests: `-n laser-show.events.projector-handlers-test`, `-n laser-show.events.handlers.input-test`, `-n laser-show.events.handlers.vibes-test`.
2. F5 (UI half) + F4: `zone-remap/step-on`, public `layout/bar-beat-label`, one `beats-per-bar`, one `DEFAULT_TARGET_MTU`, `rig/idn?`. Tests: `laser-show.routing.zone-patterns-test`, `laser-show.events.recording-handlers-test`, `laser-show.timeline.layout-test`, `laser-show.idn.fragmentation-test`, `laser-show.routing.rig-test`.
3. F6, F7, F8.
4. F2: the docstring blocks in `css/colors.clj`, `idn/`, `input/events.clj`, `backend/streaming_engine.clj`; then `laser-show.comments-test`.

**Medium (S–M)**
5. F1, as one test-helper lane: first `testfx`'s context-menu pair (with 06 F4's text readers in the same commit, same region), then the table's rows by file pair. Runs only each touched namespace (UI ones headless).

**Larger:** none from this lens.

## 4. Order and dependencies

- F1 edits `ui_test/testfx.clj` and `fixtures.clj`, as 06 F4 and tech-debt/09 P1/P5 do: one lane, after 09 P1 (or in its branch).
- F2's `profiling/` rows wait for Q2 (the JFR layer); delete with it if (a)/(b). Its `events/` part is 02 F1, not here.
- F3's projector arm touches the file tech-debt/02's projector phase rewrites: do F3 first (it's 18 lines) or fold it into that phase.
- F5's `zone_remap.clj:100` site waits for a scorecard run by the one agent alone on the machine; the four UI readers don't.
- F5's MTC lines go with Q12.

## 5. Rejected candidates (so the next run skips them)

- **Nesting (Remove 6).** The scan flags 31 `(when a (if b …))` forms: each has two branches, so none flattens. Depth ≥ 7 hits (`animation/text.clj:115` `draw` 13, `fit_guard`, `sample_format/encode-points!`, `safety.clj`) are index loops in type-hinted per-frame code, which the Keep list keeps. `subs.clj:2736`'s `(when (some? driving) (when …))` flattens to the same line count.
- **Constructor `:or` maps** (`animation/chains.clj:171`, `animation/cue_chains.clj:43`, `events/handlers/projector.clj:64`, `zone_groups.clj:58`): AGENTS.md's place for a default. cljfx component prop defaults (`views/components/list.clj:747`, `commit_field.clj:86`, `canvas_interaction.clj:287`, `status_bar.clj:25`): optional props with callers that leave them out.
- **The 120 `(or x literal)` reads in src** (about half in views, `(or name "")` for `:text`): sampled ~40. They guard a nil from a sub or a saved map at the one reader; the deslop pass judged each one (only 2 new since). Not slop under the Keep list.
- **`effects.clj:212` `nan-number?`:** it reports a NaN param and lets ±Inf through; `cue-timing/finite` would change what's reported.
- **`Double/isFinite` in `timeline/` (`model.clj:267`, `recording.clj:1370`, `:1556`, `replay.clj:223`):** they test computed doubles, not a value read from a file.
- **Debug and narration logs in handlers** (menu.clj's "File > …", `keyframe.clj:169` `KEYFRAME SELECT`, `grid.clj:23,59` at INFO per press): tech-debt/02 § 1 owns them (its decision 4: delete 35).
- **Dead vars:** `clj -M:callgraph dead` lists 62; all but `extractors/projectors{,-items}` are 12-dead-code-plan's kept seams and dev tools (`djlink_sim`, `output-runtime/registry`, `undo-label`, …).
- **Thread/sleep in tests (118):** tech-debt/09 P3/P4.

## 6. Prior findings this lens hit again

| Id | Status at `e842569c` | Evidence |
|---|---|---|
| consolidation 02 F1 (`Parameters:` in events) | still open | `events/handlers/keyframe.clj` 13 blocks, 91 lines (docs scan) |
| 02 F5 / 08 F2 (`extractors/projectors-items`) | still open | `clj -M:callgraph dead`: `none direct extractors.clj:136` |
| 02 F12-ish `chosen-target`, `event-show` copies | still open | scan: `zone_maps.clj:23` = `cue_chain.clj:132`; `timeline.clj:71` = `recording.clj:46` |
| 03 F2 (modulator `:or` restated) | still open | `modulator_registry.clj:79-81`; plus unread `description` (F7) |
| 03 F4 (generators' `:or`) | still open | `animation/generators.clj:49,77,104,133,162,197,260,275,300` |
| 04 chase predicates | still open | scan: `playback.clj:76,81` = `shows.clj:111,114` |
| 08 F9 (`vibes/rotation.clj` `setting` hand-made finite) | still open | `vibes/rotation.clj:30` `(and (number? v) (Double/isFinite (double v)))` |
| 09 F1 (`differs?`) | still open | `state/history.clj:99`, `state/rig_file.clj:73` |
| 09 F2 (private copies across nss) | still open | scan: `zone_map_pads.clj:62` = `pattern_pads.clj:61`, `list_dnd.clj:94` = `list.clj:59`, `keyframes.clj:74` = `keyframe_modulator_panel.clj:73`, `zone_patterns.clj:238` = `zone_pattern_editor.clj:192`, `step_grid.clj:30` = `zone_pattern_editor.clj:41` |
| 09 F4 (`keepv-indexed`, `max-park-nanos`) | still open | `common/util.clj:40`, one caller `show_table.clj:100`; `common/timing.clj:18` public |
| 01 port check ×5 | still open | `lsps.clj:112`, `handlers/input.clj:207`, `projector.clj:280`, `:310`, `commit_field.clj:22` |
| 01 `op-event` pairs (kept there) | as decided | scan: `header.clj:66` = `inspector.clj:23` |
| tech-debt/01 V3/P4 (`#808080` fallbacks) | still open | 10 sites, e.g. `views/tabs/zones.clj:42,172,320`, `zone_groups.clj:37,58,272` |
| tech-debt/02 decision 4 (handler narration logs) | still open | `events/handlers/menu.clj` 13 `log/debug`, 26 `log/` in all |
| 06 F4 (UI kit round 2) | still open | scan: `note` ×5, `open-perform!`, `has-class?`, `circle-cue`, `play!`, `key-press!` all still copied |
| 06 F6 / tech-debt/09 P5 (`run`, `handle`, `undo-depth`, tooltip) | still open | scan: `run` ×3 identical, `undo-depth` ×6, tooltip ×8 |
| 06 (`app-state` aliases ×19) | still open | scan: 19 `(state/get-raw-state)` one-liners |
| 07 F3 / F4 / F12 (walk `replay`, interrupted thread, `close?`) | still open | scan: `history_walk_test:358` = `transport_walk_test:385`; `input-clock-on-interrupted-thread` ×3; `near?`/`close?` pairs |
| 07 (`live-objects`, `local-port`, starter vibes, `wait-for!`) | still open | scan: each still has an identical copy |
| 12-dead-code-plan | mostly done | dead rows 209 → 62; the rest are its kept rows |

## 7. How the scans were made (re-run)

- Comments: `clj -M:strip-comments --check` (no paths = every root): exit 0, no output.
- kondo: `clj -M:kondo --lint src dev scripts build.clj --parallel --config '{:linters {:unused-binding {:level :warning :exclude-destructured-keys-in-fn-args false :exclude-destructured-as false} :unused-private-var {:level :warning} …}}'`.
- Bodies, pass-throughs, nesting: `clj -Sdeps '{:paths ["/tmp/deslop-scan"] :deps {borkdude/edamame {:mvn/version "1.4.31"}}}' -M -m deslop-scan src dev scripts build.clj` (and `test`). The script reads each file with edamame, groups `defn`s by printed body (> 60 chars), flags bodies that are one call of the same params, and counts control-form depth.
- Docstring blocks: same classpath, `-m docs-scan src`.
- `:or` and `(or x literal)`: `grep -rnE ':or \{'`, `grep -rnE '\(or [^()]+ (-?[0-9.]+|:[a-z-]+|"[^"]*"|\[\]|\{\}|#\{\}|true|false|nil)\)'`; the since-deslop delta with `git diff -U0 ac381033 e842569c -- src dev`.
- Dead vars: `clj -M:callgraph dead`.

## Verification

- **F5 `:step-on`: confirmed**, reachable only through a hand-edited or bad file; a number also makes `(name 5)` throw in `describe` (display path) (verify-b).
- **F4 ruler label: overstated** (verify-b): the ruler passes whole beats only, so no user sees it; the merged helper must keep floor (the punch refusal).
