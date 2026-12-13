## Plan 09: The test suite: waits instead of sleeps, shared helpers, shorter tests
**Verdict:** partly done. P2 is mostly built by the `ci-macos-timing` merge. P1 is about a third done (only `test-support.wait`). Scattered pieces of P3/P4 landed through other plans. P5, P6 and P7 are open. The plan's own `## As built` still says "Nothing yet".

All verdicts are *Read* (greps and `git log` at `e842569c`) unless marked *Ran*. *Ran*: `clj -M:mac-arm:test -n laser-show.test-support.wait-test` gave 4 tests, 17 assertions, 0 failures.

### Phases
| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
|---|---|---|---|
| P1 shared helpers | Partly done | `wait/until`, `wait/holds-for` with the plan's four tests: `517d4ba1` (`test/laser_show/test_support/wait.clj:15`, `:31`; *Ran* green). Callers so far: `menu_system_handlers_test`, `rig_store_test`, `link_test`, `show_clock_test:295`. `desc/run`'s docstring already points at the future `pipeline/run-event` (`cad964b4`, `test_support/desc.clj:46-50`) | `test-support.pipeline` (`run-event`, `event-effects`, `undo-depth`, `undo-labels`) is not built: no file exists. `ui/holds-for!`, `ui/tooltip-text` and `ui/start-test-drag!` are not in `testfx.clj`. `assert-no-node!` still doesn't wait (`testfx.clj:777-778`, 15 callers). The `testfx-test` and `pipeline-test` tests are not written |
| P2 ci-macos-timing, tags, controls, CI step | Mostly done (Changed) | Merged whole in `52bd02ea` (2026-12-07): `914fa7c1`, `324a21d0`, `20bf5c56`, `37138cb6`, and also `89b0511a`, the time scale the plan said not to land (`LASER_SHOW_TEST_TIME_SCALE`, 4 on macOS, `build-and-test.yml:115-119`, `:142`). The `^:flaky-mac` tags came off perform and projector-drivers in `a42821f7`, after a green macOS run (47890592407). `8f39be93` was not taken: `streaming_status_test.clj:211` keeps `^:flaky-mac` (06 F9) | No non-gating `-i :flaky-mac` step: schedule and dispatch run the full macOS suite, but still with `-e :flaky-mac` (`build-and-test.yml:192`). `dialogs_test.clj:279` is still `^:flaky-windows ^:flaky-linux` with no `^:os-specific`. `setup_dialogs_test.clj:223` (`projector-port-label-shows-whole-test`) has no `^:os-specific`. The two positive controls are not written: `clipboard_test.clj:211-228` (only zero reads asserted) and `shows_tab_test.clj:158-170` (no check that the slowed `handle-set-query` ran). `ci-macos-timing` no longer exists as a branch (nothing to delete) |
| P3 UI sleeps (§ 1.1) | Partly done | 4 of the 40 are gone: `zone_groups_tab_test:188` and one `projector_drivers_test` settle-ms sleep (`9b796307`), `applied_value_test:66` (`96a2d508`), `rig_report_test:126` (`2e1938fe`). Still 40 test sites, because `timeline_record_test.clj:73`, `:161`, `:163`, `:571` are new (performance-recording) | 36 of the plan's sites remain, at new lines: `shows_tab_test.clj:192,202,229,249,360,371`; `shows_cdj_views_test.clj:114,175`; `timeline_editor_test.clj:405,440,664,742,812,1023,1048`; `app_lifecycle_test.clj:61,77,104,138`; `perform_test.clj:585`; `clipboard_test.clj:176`, with `ms-until-marker!` still unbounded at `:85-94`; `rig_strip_test.clj:445`; `color_picker_test.clj:72`; `projector_drivers_test.clj:410,620`; `cue_load_test.clj:53`; `addons_settings_test.clj:293`; `discovery_drivers_test.clj:229`. Stays: `perform_test.clj:127,183`, `toolbar_test.clj:223`, `shows_tab_test.clj:163`, `app_lifecycle_test.clj:50`, `clipboard_test.clj:103`, `timeline_visual_test.clj:60`. Not in the plan: classify the 4 new `timeline_record_test` sleeps. `holds-for!` is needed first (P1) |
| P4 non-UI sleeps, leftovers, ratchet | Partly done | Done: `effects_test` printlns (`8fb9ce4c`, 0 left). The `streaming-loop` stub's arity (`8fb9ce4c`, `streaming_engine_test.clj:209` `(fn [_ _ _])`). `sleep-comparison-test` deleted (`3e04bcbf`, QH4). `timing_test` is down to 2 sleeps. `menu_system_handlers_test` and `rig_store_test` moved to `wait/*` (`c1674750`). `show_clock_test` renders-once moved to `wait/until` (`32abf6f4`) | `show_clock_test.clj:119` and `:996` inline polls, and `:189-198` ("the clock ticks"). `input_test.clj:825` `settles?`. `addons_test.clj:87` `wait-for!`. `projector_handlers_test.clj:1735` sleep (obsolete, as `clipboard_test:176`). `reproduction_test.clj:21`: still one 87-line deftest with 9 printlns. Its commented assertion was not revived but deleted by the comment strip (`0df78176`), so "make `:92` live" now means writing that `is` again. `README.md:306-311` ("Test Suite is pretty bad") is unchanged. D1's ratchet (`test-sleep-baseline.edn`, `test-hygiene-test`) is not built |
| P5 adopt helpers | Open (blocked on P1's pipeline ns) | Not started. Private `run` exists in 36 files. `through-pipeline` ×3 (`grid_handlers_test`, `zones_desc_test`, `projector_handlers_test`). `undo-depth` in 8 files, `undo-count` in 7, `undo-labels` in 4 (new: `recording_handlers_test`). `tooltip-text` ×5, `tooltip-of` ×5. The drag starts redefining `dd/open-dragboard!` ×4: `grid_test.clj:556`, `cue_chain_list_test.clj:514`, `rig_strip_test.clj:127`, `timeline_editor_test.clj:756` | All of it. The list needs consolidation 06 F6's extra runners added (see Stale) |
| P6 split long tests | Open | Unchanged lengths at HEAD: `child_context_retention_test.clj:186` (142); `animation/item_tree_test.clj:316` `calculate-selection-test` (133, moved from `handlers/list/helpers_test` by `f346808f`); `step_grid_handlers_test.clj:448` (125) and `:224` (93); `menu_system_handlers_test.clj:280` (105); `chains_test.clj:148` (97); `shows_handlers_test.clj:386` (103); `grid_trigger_test.clj:45` (98); `reproduction_test.clj:21` (87) | All splits. `menu_system` waits on tech-debt/04, which is not built |
| P7 `visible?` (D2) | Open | `testfx.clj:135-139` still reads the node alone | All of it. It needs D2's answer and P3 |

### Findings and items not tied to a phase
| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| 06 #17 | Partly done | printlns, the `sleep-comparison-test` throw and the stub arity are done (above) | `reproduction_test` prints, `assert-no-node!`, `visible?`, README |
| T2 tags | Open (small) | `setup_dialogs_test.clj:223` untagged | 2 tags (P2) |
| T7 vacuous pins | Open | the controls are missing (P2 row) | 2 positive controls |
| T8 dead test | Changed | the commented assertion is deleted, not left commented (`0df78176`) | add a real `is` on the star's lit points |
| Sibling hand-over: `streaming_engine_test` stub arity | Done | `8fb9ce4c` | none |

### Dependencies and blockers
| Depends on | Landed? | Evidence |
|---|---|---|
| frame-copying/2 (before P4's `effects_test`) | Yes | `6cc63379` (phases 2–4 merged). The `effects_test` step is done anyway |
| frame-copying/4 (before P4's `reproduction_test`) | Yes | `6cc63379`, `d7d2e164`. `reproduction_test` is unblocked |
| tech-debt/02's projector phase (before the `projector_handlers_test:1735` sleep) | No | `02-pure-handlers.md:3,9`: Proposed, nothing built |
| tech-debt/04 (before P6's `menu_system` split) | No | `04-*.md:3`: Proposed |
| performance-recording build/q2 (append-only seam) | Landed | `31ba1f0d`, `ebd7d643`. They added `timeline_record_test.clj` with 4 sleeps, which P3 doesn't list |

### Decisions
| Id | Still open? | Evidence of an answer |
|---|---|---|
| D1 ratchet | Open | Listed with a ★ in `00-overview.md:379`, but no owner answer in `plans/` or `git log --grep`. 06 and 08 cite "09 D1" as if it were agreed |
| D2 `visible?` in place | Open | none |
| D3 no safety split | Open. In practice it holds: consolidation 06-tests-a:116 defers to it | none explicit |
| D4 don't split `projector_handlers_test` | Open. Consolidation `06-tests-a.md:94` floats "folded into 09 D4's split", which reads D4 the other way | none |

### Stale in the plan
- Status and As built: P1's wait ns (`517d4ba1`) and the P2 merge (`52bd02ea`, `a42821f7`) are not recorded. The § 1.6 table says `89b0511a` "not landed", but it landed with the time scale. The `ci-macos-timing` branch is gone.
- § 1.1: every line number has drifted (current lines in the P3 row). 4 sites are gone and 4 new ones exist in `timeline_record_test`. `perform_test:199` is now `:183` and is already the setting + 200 ms (P2 done).
- § 1.2: 142 → 118 sleeps in `test/`. `common/timing_test` 12 → 2, `link_test` 8 → 1, `output_lifecycle_test` 15 → 11, `menu_system` and `rig_store` → 0. `projector_handlers_test:1940` → `:1735`, `input_test:878` → `:825`, `addons_test:89` → `:87`, `show_clock_test:931` → `:996`. `sleep-comparison-test` is already deleted, not tech-debt/13's job now.
- § 1.3: the polls are now `eventually` ×5 files. New: `ui_test/projectors_layout_test`. Gone: `menu_system`, and `link_test`'s `eventually?`. The `run` list misses consolidation `06-tests-a.md` F6's runners: `cue_chain_handlers_test`, `modulator_handlers_test`, `output_sync_test`, `rekordbox_import_handlers_test`, `djlink_handlers_test`, `ui_handlers_test` `run-turn`, and the `pipeline` aliases and fns. Consolidation `07-tests-b.md:173` asks that `lsps_receiver.clj:122`'s `wait-for!` and idn-mock's `dac/wait-for!` also go to `wait/until`. `undo-labels` is now ×4. The drag-copy lines are as in the P5 row.
- § 1.4: `helpers_test.clj:384` → `animation/item_tree_test.clj:316`. File sizes: `projector_handlers_test` 1,948; `show_time_test` 1,769; `show_clock_test` 1,495; `subs_test` 3,183. The deftest lengths are in the P6 row. Long tests not listed: `timeline/model_test.clj:1096` (146), `timeline/recording_test.clj:605` (107).
- § 1.5: `assert-no-node!` is at `testfx.clj:777`, `visible?` at `:135`. `ui/visible?` has 110 calls in 21 files, plus `assert-visible!`/`assert-not-visible!` ×104 (was "248 in 32"). `reproduction_test:92` no longer exists. README is at `:306-311`.
- § 1.6: rewrite it as built.

### Recommended next step
Finish P1: `test-support.pipeline/run-event`, with consolidation F6's runners in mind, then `ui/holds-for!`, `tooltip-text`, `start-test-drag!`, and a waiting `assert-no-node!`. It is tier 0, and P3, P5 and siblings 02, 04 and 10 all wait on it. P2's remaining four small items (two tags, two controls, the non-gating step) can go in the same branch.
