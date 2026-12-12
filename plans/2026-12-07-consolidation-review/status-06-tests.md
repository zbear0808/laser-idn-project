# Status 06/07: tests A and B (2026-12-11)

Reviewer, read-only, at `origin/master` `60f1626e` (worktree `consolidation-status`, branch `consolidation-status/review`). Everything is *Read* (`rg`, `git log`, `git show`); I ran no test and no kondo. Paths are under `test/laser_show/` unless they start with `src/`, `plans/` or `test-resources/`. Line counts are hand counts of the cited deftests or helpers at HEAD, minus the table or helper that would replace them.

## 1. Summary

About a quarter of these two areas has landed, but only by other work. The shrink review's L5 lane took most of 06 F4's UI kit (`note`, `first-node`, `window-showing?`, `circle-cue`, `play!`, menu readers, `open-perform!`). Test-pyramid's `75bd7026` deleted 06 F7's dead fixtures. Legacy removal's `98348200` deleted half of 07 F1 (the encode and sample-format as-before pins, −330). The D1 deletions took a few rows with the events they tested (grid cell-clicked, Link enabled, negative phase offset, the router's `on-note`/`on-control`). Nobody started the table work that makes up most of the saving: 06 F1/F2 and 07 F2/F9 are untouched. **Open at HEAD: about 790 test lines in 06 and about 910 in 07 (about 590 of it without Q1's last half), so about 1,380 without Q1, 0 src.** One coverage gap opened. With the sample-format pin gone, no test checks `t/clamp-coord`'s NaN and −0.0 promise bit for bit (`src/laser_show/animation/types.clj:66-71`). That is the overview's Phase 0 #2, and it is now due.

## 2. Findings

### 06 tests A

| Id | Status | Evidence at HEAD | Open saving | Waits on |
|---|---|---|---|---|
| 06 F1 handler tests as tables | still open, slightly smaller | Some rows went with D1 events: grid's cell-clicked (`1e1f7699`), timing-link's `link-enabled` (`5d97acb0`) and triggers' zone-map pad (`96f35a83`). Clusters still there: list `list_handlers_test.clj:14-67`, `:192-280`, `:299`, `:329-358`; grid move ×4 `grid_handlers_test.clj:36-90`, paste ×3 `:91`, `:104`, `:192`, copy/clear `:267`, `:281`; ui update-dialog-data ×6 `ui_handlers_test.clj:26-88`, `:90`, `:141`, `:159`; timing-link `timing_handlers_link_test.clj:18-33`, `:101-117`; menu copy ×3 `menu_handlers_test.clj:34`, `:45`, `:70` (their routing is now also in the `:122` table, `dcdc3241`); modulator set-type `modulator_handlers_test.clj:83-105`; triggers pattern-pad, zone-step and tap-tempo `handlers/triggers_test.clj:385-404`; projector host ×3 `projector_handlers_test.clj:279-308` and `:327-379`; zone-groups `zone_groups_handlers_test.clj:31-131`; keyframe `:60-243` (not re-measured). `(def base-state "Base state using actual app initial state structure." …)` ×5 is still there. | ~380 (verify-e's 400, less ~15 grid, ~15 timing-link, ~8 triggers, plus ~5 menu) | tech-debt/09 P1 `run-event` (Proposed) for the pipeline rows only; projector rows after tech-debt/02 |
| 06 F2 curve points ×2 domains | still open | `cue_chain_handlers_test.clj:63-272` (10 curve deftests and 3 spatial), `effects_handlers_test.clj:38-137`. NEW `chain_params_handlers_test.clj:287` `curve-point-by-value-test` (`9fbbfd82`) is the third domain's by-value rule: it fits as rows. | ~235 | — |
| 06 F3 neighbour-covered | partly gone | `test-set-negative-phase-offset` went with its event (`5d97acb0`). Still there: `timing_handlers_link_test.clj:35` (connected), `list_handlers_test.clj:68` (ctrl-shift via `:shift`), `:205` (select-all state items), `ui_handlers_test.clj:47`, `ui_test/vibes_test.clj:118-123`. `:45` disconnected is kept (Phase 0 #3, honoured). | ~50 | — |
| 06 F4 UI kit round 2 | mostly done | Shrink L5 (`37c9a180`, `37c238d8`, `fd7ee9f8`; `as-built-test-helpers.md@cd9ee11f`): `note`, `open-perform!`, `pseudo-class?`, `first-node`, `window-showing?`, `circle-cue`, `play!`, `ui/menu-texts`. Left: `has-class?` ×2 (`zones_test.clj:212`, `zone_patterns_test.clj:322`; L5 kept them because `ui/has-style-class?` matches any node); `key-press!` ×2 (`grid_test.clj:461`, `trigger_editor_test.clj:219`); `chase-of` ×2 (`shows_tab_test.clj:327`, `shows_cdj_views_test.clj:51`); `open-shows!` ×3 (`shows_tab_test.clj:52`, `shows_cdj_views_test.clj:57`, `now_playing_test.clj:30`); the timeline opener ×3 (`timeline_editor_test.clj:76`, `timeline_record_test.clj:38`, `takes_test.clj:48`) and the aliases `timeline_editor_test.clj:57-61` | ~20 | `zmr-followups/views` has `ui_test/zone_patterns_test.clj` dirty |
| 06 F5 `isolation.clj` | still open | `test_support/isolation.clj:30-62`: three bodies the same. The new `with-system-properties` (`:15`, `7744db17`) is the shared part. | ~25 | Phase 0 #1 first |
| Phase 0 #1 recent-file isolation test | still open | `isolation_test.clj:11` covers rig and add-ons only. `probe_test.clj:30` now clears `laser-show.recent-file` but never asserts it. | +5 (a test) | — |
| 06 F6 09 P5's `run` list stale | partly done (09's) | 09's Start here now cites test-pyramid's count of 26 copies (`09-test-suite.md:7`). `run`/`pipeline` copies at HEAD include `history_handlers_test.clj:34-36`, `modulator_handlers_test.clj:332`, `rig_handlers_test.clj:21-24`, `show_lock_test.clj:34-38`, `rig_autosave_test.clj:28-31` and `zone_patterns_handlers_test.clj:23` | not counted (09's) | tech-debt/09 P1 |
| 06 F7 dead `init-state!` fixtures | **done** | `75bd7026` ("two unused init-state! fixtures"). No `use-fixtures` in grid or menu. | 0 | — |
| 06 F8 one-clip show builder | still open | `shows_handlers_test.clj:23`, `:581`, `timeline_handlers_test.clj:459`, `shows_tab_test.clj:315`, `shows_cdj_views_test.clj:30`, `rekordbox_import_subs_test.clj:21`; 214 `:editor-type :timeline` literals | ~30 | — |
| 06 F9 nested-pattern retarget ×2 | still open | `zone_groups_handlers_test.clj:281-312`, `projector_handlers_test.clj:741-772`. Its "safety zone" message (`:755`) still needs `Safety-reviewed:` | ~12 | — |
| 06 F10 smaller | still open | `source_comments.clj:23` `exempt`, `:37` `keep-comment?`, `:44` `workaround-text?` are public with no outside caller. `projector_handlers_test.clj:309-325` still passes either way (Q13). 19 `app-state`/`st`/`tr-state` aliases in `ui_test/` | ~34 | Q13 for the scan test |

### 07 tests B

| Id | Status | Evidence at HEAD | Open saving | Waits on |
|---|---|---|---|---|
| 07 F1 as-before pins | **partly done** | `98348200` deleted `idn/encode_as_before_test.clj` and `output/sample_format_as_before_test.clj` (−330; legacy removal's Q7 A). Left: `animation/effects_pin_test.clj:211-473` (copies plus 3 deftests `:405`, `:421`, `:440`) and `animation/fit_guard_test.clj:344-425` | ~320 | Q1 (restated below); frame-copying phase 6 (Future) |
| Phase 0 #2 clamp test | **regressed / due** | `t/clamp-coord` now has no test at all (`rg clamp-coord test` → none). `clamp-unit`'s bits are pinned only by `effects_pin_test.clj:416`. `output_config_test.clj:47-52` pins NaN → code 0, not the clamp's return value. | +5 (a test) | — |
| 07 F2 `modulation_test` tables | still open | 1,048 lines, 27 `ms-per-beat` lets. `make-once-mode-context` moved to `:302` (40 uses). `approx=`, `make-test-context` and `make-point-context` are still public (`:15-32`). Ease curves (`8c39af95`) added rows of the same shape. | ~115 | — |
| 07 F3 walk `replay`/`take-step` | still open | `history_walk_test.clj:346-352`, `transport_walk_test.clj:379-385`, `engine_fuzz_test.clj:832`, `:854`, `takes_walk_test.clj:378`, `trigger_walk_test.clj:705`, `:741` | ~30 | — |
| 07 F4 interrupted thread | still open, more copies | The five copies plus `common/worker_test.clj:118`. **NEW since the review**, in the `(deref (future (.interrupt …) [(f) (Thread/interrupted)]) 5000 :timeout)` form: `events/core_test.clj:270-275`, `state/rig_store_test.clj:234-237` (`e70782b3`) and `ui_test/app_lifecycle_test.clj:536-542` | ~45 | — |
| 07 F5 scorecard tick harness | still open, one more | `perf/scorecard_test.clj:164`, `:239`, `:286`, `:311`, `:360`, and NEW `tick-ilda` `:438` (`cf1e5eb2`) | ~70 | scorecard run alone, before and after |
| 07 F6 walks' runners and effect-key test | still open | `transport_walk_test.clj:105`, `:119`; `history_walk_test.clj:48`, `:81`; `engine_fuzz_test.clj:107`; `recording_test.clj:51`, `recording_spans_test.clj:43`; `trigger_walk_test.clj:784` | ~45 | tech-debt/09 P1 `run-event` |
| 07 F7 backend fake-DAC kit | still open | `output_lifecycle_test.clj:96`, `:119`, `:648`; `output_runtime_walk_test.clj:358`, `:468`, `:487`, `:565`; `streaming_engine_test.clj:244`; `engine_wire_test.clj:64` | ~50 | tech-debt/06 (Proposed) |
| 07 F8 `vibe-starter/state` | still open | 34 hand-written `apply-starter-vibes` sites outside `test_support/` (e.g. `services/show_clock_test.clj:855`, `:997`, `:1341`; `subs_test.clj:401` ×5; `state/persistent_test.clj:412` `with-starter-vibes`). A few NEW ones since: `history_handlers_test.clj:539`, `grid_trigger_test.clj:261`, `vibe_pads_test.clj:52`, `input_test.clj:702`, `open_sweep_test.clj:91` (check each one's base state first) | ~60 | — |
| 07 F9 `persistent_test` | still open, a little smaller | `save!`/`open` `:76-81`. Session-reset deftests `:391`, `:442`, `:495`, `:505`, `:521`, `:764` (pending-switch went with zone maps). 9 hand-written `apply-loaded-project (domains/build-initial-state)` | ~45 | — |
| 07 F10 recording world ×3 | still open | `recording_test.clj:34`, `recording_spans_test.clj:51`, `recording_walk_test.clj:73` | ~30 | F8 first |
| 07 F11 small tables | partly gone | Router `on-note`/`on-control` went (`510af989`). Still there: `multi_engine_test.clj:59-85` host ×3, `output_config_test.clj:6-40`, `colors_test.clj:76`/`:87`, dead `effects_test.clj:32` `point-y` | ~28 | `zmr-followups/reach` touches `animation/effects_test.clj` |
| 07 F12 one `close?` | still open, more copies | `test_support/timeline_close.clj:4`, plus about 20 private copies. NEW: `timeline/automation_test.clj:21` (param automation P1), `animation/effects_test.clj:715` (the file's second, beside `:512`), `ui_test/compact_editors_test.clj:142` | ~25 | — |
| 07 F13 golden writers | partly gone | `legacy_shows_test` and `zone_shows_test` went (legacy removal). Left: `takes_pin_test.clj:50`, `effects_pin_test.clj:161`, NEW `routing/rig_shows_test.clj:53` | ~15 (speculative) | — |
| 07 F14 view desc finders | partly done | `harness/selected` (`02a63513`) took `selected` ×3. `node` ×2 (`osc_settings_test.clj:15`, `link_settings_test.clj:15`) and `field` (`inspector_test.clj:22`) are left, and `desc/by-id` (test-pyramid) now exists for them | ~8 | — |
| 07 F15 public test helpers | still open | `idn_stream_test.clj:15-24`, `router_test.clj:7`, `store_test.clj:6`, `persistent_test.clj:37`, `zone_routing_integration_test.clj:98`, `:113`, `reproduction_test.clj:10`, `setup-test-state` ×3, modulation's (F2) | ~20 | — |

### 12-dead-code-plan § 12 "Left"

| Item | Status | Evidence | Waits on |
|---|---|---|---|
| Punch overrun | **done** | `16c11ab2` (struck through in § 12 itself) | — |
| F-3's toolbar BLACKOUT learn | still open | No BLACKOUT button: only the "Stop (blackout)" text at `src/laser_show/views/toolbar.clj:47` | dark-means-dark (Proposed, `426648c2`) |
| Copied learn menu items (01 F3) | **done** | learn-menus land `e842569c` (`acc582be`, `310c9bac`, `b029c78d`, `3facca27`); `show_table.clj:479` uses `trigger-bank/learn-menu-items` | — |
| tech-debt/07 P1's refactors, P2, P3 | still open, smaller | `07-idn-hello.md:3`: "the rest of P1, P2 and P3 proposed". Shrink's `d444f398` deleted fragmentation, which takes part of P1's and P3's edits away | tech-debt/07 (and `protocols/plan`, Proposed, may overlap) |
| Keyboard and gamepad switches not saved | still open | They live only under `[:backend :input]` (`src/laser_show/state/domains.clj:509-510`), with no `:config` slot | an owner call (IN-4's rest) |
| A show's learn offering "while held" | still open (an owner question) | `show_table.clj:479-483` passes no behaviour choice | the owner |
| Saved keys `[:config :idn]`, `[:config :grid]`, `:preview :show-labels?` | still open | `domains.clj:265` (`:grid`) and `:276` (`:idn`) are saved and read by nothing in `src/`. `:show-labels?` (`:274`) is read (`subs.clj:857`, `preview.clj:398`, `:429`) but nothing writes it except a saved file; `subs_test.clj:2825` pins that a saved `false` survives Open. Each goes with its row in the `rig_shows/*.edn` goldens. | `zmr-followups/views` edits `views/components/preview.clj` (uncommitted: colour literals around `show-labels?`), so do `:show-labels?` after it lands |

## 3. Still worth doing (ranked by saving / risk)

1. **The clamp bit test (Phase 0 #2), now.** S. NEW 3-line deftest in `animation/types_test.clj` (or beside `sample_format_test`). Check that `clamp-coord` and `clamp-unit` return NaN for NaN and −0.0 for −0.0 (`Double/doubleToRawLongBits`), plus the two bounds. It plugs the gap `98348200` left.
2. **06 F2, curve points once (~235).** S, low risk. One table in `cue_chain_handlers_test` with a `:domain` column, including the by-value rows of `chain_params_handlers_test.clj:287`. Delete `effects_handlers_test.clj:38-137`. Check: the three namespaces, with an assertion count M equal or higher.
3. **06 F1, handler tables (~380).** M, low risk. File by file, smallest first: menu, modulator, triggers, ui, timing-link, grid, cue-chain, keyframe, list, zone-groups, projector (last). Fold in F3's deletions (~50) and the five `base-state` docstrings. Per file: `-n <ns>`, M unchanged or up, and one planted bug per table.
4. **07 F2, `modulation_test` tables (~115)**, with F15's privatising there. S. `-n laser-show.animation.modulation-test`, M unchanged.
5. **07 F8 and F10, starter state and the recording world (~90).** S, no risk. Call `vibe-starter/state` at the 34 sites, after checking that each one's base is `build-initial-state`. Then one recording world. Each touched namespace with `-n`.
6. **07 F4, one interrupted-thread helper (~45)**, built on `worker_test.clj:118`'s shape. Cover the three new `future` copies too. S. Five to eight focused namespaces.
7. **07 F9, `persistent_test` (~45).** S. `-n laser-show.state.persistent-test`.
8. **06 F5 plus Phase 0 #1 (~25).** S. Add the recent-file assertion to `isolation_test` first, then one `isolate-property!` on `with-system-properties`.
9. **07 F3 and F6, the walk harness (~75).** F3 now (`walk/replay`, `walk/guarded`). F6 waits for 09's `run-event`. Each walk's default seeds.
10. **The small ones (~150):** 06 F4's leftovers, F8, F9 (needs the trailer) and F10; 07 F11–F15. S each. Wait for the `zmr-followups` lanes on the files they touch (`zone_patterns_test.clj`, `effects_test.clj`).
11. **07 F5, scorecard (~70)** and **F7, fake-DAC (~50):** M. F5 needs the scorecard run alone. F7 waits for tech-debt/06.
12. **07 F1's rest (~320):** only per Q1 below.

## 4. Owner questions

**Still matter (rule 13, today's terms):**
- **Q1 (what's left of it).** Two test files keep frozen copies of old code: the effects' point makers, colours and compilers (`animation/effects_pin_test.clj`, ~250 lines), and the fit guard's thinning (`fit_guard_test.clj`, ~70). They prove bit for bit that a refactor changed nothing. The goldens and property tests would still pin these to 1/65536. The encoder and sample-format copies are already gone (`98348200`). (a) ★ Keep both until frame-copying phase 6 (primitive points) rewrites the same fns, then delete them. (b) Delete both now, with item 1's clamp test (−320). (c) Keep them for good.
- **Q13.** A scan that finds a device with no address: the test at `events/projector_handlers_test.clj:309-325` passes whether the app adds a projector for it or skips it, so it pins nothing. (a) ★ Pin "skips it" (what the code does). (b) Pin "adds it". (c) Delete the test.
- **§ 12's "while held" and keyboard/gamepad questions** belong to the dead-code plan's owner list. They stay open, and neither is a test question.

**Moot for this area:** Q1's encode and sample-format half (answered by legacy removal's Q7 A). Q2–Q12 aren't test questions.

**New copies since the review, of the same kinds:** the interrupted-thread ×3 (07 F4), `tick-ilda` (07 F5), `close?` ×3 (07 F12), starter state ×5 (07 F8), `rig_shows_test`'s `record-golden!` (07 F13). Also inline `.fire ^MenuItem` firers in `zones_test` (×3), `zone_patterns_test` (×2, and one more in `zmr-followups/views`' uncommitted `new-reroute-cell!`), `timeline_record_test` (×2) and `timeline_editor_test`, that `ui/fire-context-menu-item!` would take (shrink 06 F8's kind).
