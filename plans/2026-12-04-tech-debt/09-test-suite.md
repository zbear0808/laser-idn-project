# The test suite: waits instead of sleeps, shared helpers, shorter tests

**Status:** In progress: P1 and P2 built (P1's `wait` `517d4ba1`, P2's commits `52bd02ea` and `a42821f7` on master; the rest in the tech-debt wave of 2026-12-12, § As built); P3–P7 open   **Last verified against:** `80bead59` (§ 1.3, § 1.5, § 1.6, § 4 P1–P2, the replay flake); `70b87435` (the rest; `status-g.md` has its drift at `e842569c`)
**Depends on:** frame-copying/2, frame-copying/4, tech-debt/02 (one P4 step each, § 10)   **Supersedes:** none   **Related findings:** audit T1–T8; 06 #3, #8, #17, Q4 (item 3.9, its tag part), M2 (item 0.9, not built here); 2026-11-07 06 F7, F11; review decision 25

## Start here

- **Built early (2026-12-08):** P1's `laser-show.test-support.wait` (`until`, `holds-for`) on `test-pyramid/evt`, for the rig writer tests (`plans/2026-12-08-test-pyramid-review/10-build.md@af27a45b`). `run-event`: the test-pyramid review counts 26 private copies (§ 1 counted about 12), differing in `:time` and `:dispatch-n`, and five walks each simulate `:show-clock/read` their own way; give `run-event` a `:clock` option (`plans/2026-12-08-test-pyramid-review/03-event-pipeline.md@af27a45b` F5, F6). `laser-show.test-support.desc/run` (handlers only, following `:dispatch` and `:dispatch-n`; no show lock, history or `:time`) is a public one of them, used by the desc tier and `views.applied-controls-test`: `run-event` replaces it, or `desc/run` becomes a call to it. Two of the private copies are the same one-liner, `through-pipeline`, in `test/laser_show/events/grid_handlers_test.clj` and `test/laser_show/views/zones_desc_test.clj`: `run-event` replaces both (`plans/2026-12-08-test-pyramid-followups/review-quality-followups.md` N5).
- **What:** the tests' fixed sleeps become waits on what they wait for, or windows that name their cause; helpers that 4 to 20 test files copy privately become shared ones; eight long pure tests split by scenario or into tables; four `ci-macos-timing` commits land; 06 #17's leftovers go.
- **Tier 1, by the path rules** (planning guide § How much plan): only `test/**`, `README.md` and one step of `.github/workflows/build-and-test.yml` change. No tier-2 path applies, and no phase edits `src/`, a safety-listed test or hunk (`commit-trailers.yml:42-56`) or an outside oracle, so no contact sheet and no `Safety-reviewed:` trailer. Every phase but P7 is tier 0 on its own.
- **Builds** 06 #17 whole and 06 Q4 steps 1–3 (item 3.9's "flaky tags that say what they mean"). 06 M2 stays item 0.9 (decisions 27, 28).
- **Useful early:** P1's `wait/until` and `wait/holds-for` (tech-debt/06, 07, 08), `pipeline/run-event` (02, 03, 04, 10) and `ui/holds-for!`. Sibling plans that add tests should use them instead of a sleep and an `is`, or a private `run`.
- **Decisions:** D1–D4 at the end; "all ★" is a complete answer.
- **Next is** P3 (it can use `ui/holds-for!` now), and P5, which adopts P1's helpers. P1, P2 and the replay flake are built (§ As built). Read first: `test/laser_show/ui_test/testfx.clj`, `test/laser_show/test_support/`, AGENTS.md § Testing, the targeted-ui-testing skill.
- **Open, a rare macOS flake (2026-12-28):** a test with `fake-dac/with-checked-dac` can fail with "command 0x11: not an IDN-RT command", from the fake DAC's own port. macOS can give `hello/check-unit`'s socket (any address, a free port) the port the fake DAC holds on 127.0.0.1, about once in 16,000 sockets; the DAC's scan reply then comes back to itself. Seen once, in `output-lifecycle-test/drain-closes-every-engine-test`; reproduced by opening sockets until one gets the port. An explicit bind of that port is refused, so the test can't reserve it that way. Don't loosen the 0x11 rule for it: leave out only a datagram whose source port is the DAC's own.
- Findings are *Read* unless marked *Ran*. *Ran*: `clj -M:mac-arm:test -n laser-show.services.reproduction-test` (1 test, 284 assertions, 0 failures), `git apply --check` of each `ci-macos-timing` commit, and read-only scans of `test/` from the scratch folder.

## 1. Current behaviour
Paths: a `*_test.clj`, `testfx.clj`, `fixtures.clj` or `test_support/` file is under `test/laser_show/`; the rest are under `src/laser_show/` unless they start with another top-level folder.

### 1.1 Fixed sleeps in UI tests (T1)
The audit listed 17. There are 40, besides the helpers' own (`testfx.clj:200`, `:263`, `fixtures.clj:244`). By what each waits for:

| Kind | Sites (`test/laser_show/ui_test/`) | Change |
|---|---|---|
| Waited for by the `wait-for!` after it | `shows_tab_test.clj:366`, `shows_cdj_views_test.clj:146`, `:210`, `timeline_editor_test.clj:998`, `:1023` (400 ms): a refused choice unselects itself `settle-ms` (300, `views/components/applied_value.clj:45-48`) after the click (`views/components/show_sync.clj:23-44`, the inspector's too: `visual_editors/timeline/inspector.clj:195-200`) | delete: the `wait-for!` that follows polls for 3 s |
| | `shows_tab_test.clj:195` (700): the second click must not be a double-click | delete: `single-click!` waits out the rest of 500 ms at the same place (`testfx.clj:237-265`); `:197`'s `wait-for!` covers the slow-click timer (`views/components/show_table.clj:512-525`) |
| A signal exists | `rig_report_test.clj:126` (800, past `write-delay-ms` 500, `state/rig_store.clj:252`): a read-only rig isn't written | `events/flush!`, then `[:rig-file :requested]` unchanged (a read-only rig asks for no write: `events/handlers/rig_autosave.clj:21-25`, `:60-61`) and the file unchanged |
| | `app_lifecycle_test.clj:68`, `:84`, `:113`, `:153` (50): the slowed event is in flight | `slowed` (`:47-57`) delivers a promise as the slow handler starts; deref it, bounded at 2 s |
| | `perform_test.clj:643` (600), `timeline_editor_test.clj:380` (50): show time between two ticks | tick at t0, then t0 + 600 ms (+ 50 ms), as `perform_test.clj:376-379` does; the pulse clock keeps gaps under 1 s (`vibes/watchdog.clj:14-17`) |
| | `clipboard_test.clj:208` (2): two projector ids | delete: two adds in one ms add two projectors (`events/handlers/projector.clj:362-364`, pinned by `events/projector_handlers_test.clj:1774`) |
| Nothing happens over a timer or another thread | `zone_groups_tab_test.clj:188`, `applied_value_test.clj:66`, `rig_strip_test.clj:524`, `color_picker_test.clj:81` (settle-ms + 100 or 200); `projector_drivers_test.clj:474`, `shows_tab_test.clj:377` (400: settle-ms); `cue_load_test.clj:61` (400: warnings recomputed every 250 ms, `services/show_clock.clj:77-79`); `addons_settings_test.clj:335`, `discovery_drivers_test.clj:251`, `projector_drivers_test.clj:648` (300: nothing after Stop) | `ui/holds-for!` (NEW) over the same window, written as its cause, e.g. `(+ applied-value/settle-ms 100)` |
| Nothing happens after the FX thread's callbacks | `shows_tab_test.clj:205`, `:232`, `:252` (300: the edit field's focus-loss commit is a `runLater`, `views/components/show_table.clj:280-297`); `projector_drivers_test.clj:427` (300); `timeline_editor_test.clj:344`, `:693` (200), `:615`, `:772` (100) | `ui/holds-for!`, same windows |
| The input's own length | `perform_test.clj:141` (past `:quick-tap-ms` 150, `state/domains.clj:321`), `:199` (past `:lock-hold-ms` 600: P2's `914fa7c1`), `toolbar_test.clj:242` (tap gaps past `:debounce-ms` 100, `triggers/tap_tempo.clj:11`) | stay, written as the setting plus a margin |
| A slow stand-in on purpose | `shows_tab_test.clj:166`, `app_lifecycle_test.clj:55`, `clipboard_test.clj:120` | stay |
| An unbounded poll | `clipboard_test.clj:103-114` (`ms-until-marker!`) | bounded: fails after 2 s |
| Not a check | `timeline_visual_test.clj:60-63` (`^:visual` screenshots, targeted-ui-testing skill) | stays |

The lead's two deliberate waits are deliberate (`zone_groups_tab_test.clj:188`, `shows_tab_test.clj:166`).

### 1.2 Sleeps in non-UI tests (T3)
The counts are right (*Read*: `rg -c`). Each file's owner changes its sleeps, with P1's helpers:

| File (`test/laser_show/`) | Sleeps | Kinds | Changed by |
|---|---|---|---|
| `backend/streaming_engine_test.clj` | 15 | rate and pacing windows (`:347`, `:388`, `:395-397`, `:441-443`, `:513`), run windows (`:44`, `:74`), negative windows (`:562`, `:714`, `:874`), its poll (`:190-198`) | tech-debt/06 |
| `backend/output_lifecycle_test.clj` | 15 | slow stand-ins (`:143`, `:216`, `:253`, `:547`, `:599`), rate windows (`:382`, `:435`, `:604`, `:627-629`, `:978`), negative windows (`:959`, `:982`, `:1022`), in flight (`:589`) | tech-debt/06 |
| `services/show_clock_test.clj` | 12 | polls (`:119`, `:931`) and "the clock ticks" (`:138`, `:200`, `:205`): P4; the `^:timing` test (`:102`, `:105`), sampler and stand-in (`:143-147`), engine-thread pacing (`:250`, `:277`) stay | this plan, P4 |
| `common/timing_test.clj` | 12 | the clock tests' own input: stay; `sleep-comparison-test` (`:201-214`) asserts nothing | tech-debt/13 phase 3 deletes it with the helpers it times |
| `input/link_test.clj` | 8 | its poll (`:154-161`), negative windows (`:233`, `:559`, `:570`, `:580`, `:601`), a window (`:528`), pacing (`:471`) | tech-debt/08 |
| 16 others | 37 | P4: `events/menu_system_handlers_test.clj:92-98`, `:168`, `:240`; `state/rig_store_test.clj:182`, `:195`, `:227`; `events/handlers/input_test.clj:878-885`; `output/addons_test.clj:89-98`; `events/projector_handlers_test.clj:1940` (obsolete, as `clipboard_test.clj:208`). `events/core_test.clj:202`, `:1101`: tech-debt/04. The device tests: tech-debt/08. `output_runtime_walk_test`, `engine_wire_test`, `output_thumbnail_test`: tech-debt/06. Stay: `recording_driver.clj`, `lsps_receiver.clj` (helpers), `rekordbox/onelibrary_test.clj:92` (mtimes must differ) | as listed |

### 1.3 Helpers copied privately (T5)
- **Bounded polls, 10 copies**, 2 to 5 s: `streaming_engine_test.clj:190`, `output_thumbnail_test.clj:63`, `menu_system_handlers_test.clj:92` (`eventually`); `input/devices_test.clj:58`, `input/djlink_test.clj:23`, `input/link_test.clj:154` (`eventually?`); `output/addons_test.clj:89` (`wait-for!`); `input_test.clj:878` (`settles?`); `show_clock_test.clj:118-119`, `:928-932` inline. `output/lsps_receiver.clj:131` has a public one. `test_support/` has none, and no helper anywhere checks that something stays true.
- **An event as the agent runs it** (refreshed at `80bead59`, with consolidation `06-tests-a.md` F6's and test-pyramid `03-event-pipeline.md` F5's): pipeline runners that follow `:dispatch` at `zone_patterns_handlers_test.clj:23`, `chain_params_handlers_test.clj:216`, `cue_chain_handlers_test.clj:494`, `modulator_handlers_test.clj:332`, `shows_handlers_test.clj:47`, `history_handlers_test.clj:36` (safety hunks), `step_grid_handlers_test.clj:33-43`, `events/handlers/vibes_test.clj:21`, `show_lock_test.clj:34-45`, `projector_handlers_test.clj:1006`, `ui_handlers_test.clj:101` (`run-turn`), `timeline/recording_test.clj:51` (`a-run`), `timeline/recording_spans_test.clj:43` (`sp-run`); one turn only at `registries_handlers_test.clj:24`, `zone_groups_handlers_test.clj:398`, `grid_handlers_test.clj:231` and `views/zones_desc_test.clj:15` (`through-pipeline`), `timeline_handlers_test.clj:1293`, `rekordbox_import_handlers_test.clj:45`, `keyframe_handlers_test.clj:302`, `rig_handlers_test.clj:24`; effects returned after `:dispatch` at `rig_autosave_test.clj:31`, `output_sync_test.clj:30`; `(def pipeline events/handle-event-pipeline)` at `shows_handlers_test.clj:45`, `rekordbox_import_handlers_test.clj:43`, `history_handlers_test.clj:34`, `output_sync_test.clj:14`. They run at `:time` 1000, 0 or none. Four also answer `:show-clock/read`, each its own way: `recording_handlers_test.clj:37` (`rh-run`), `state/history_walk_test.clj:48`, `timeline/transport_walk_test.clj:105`, `vibes/engine_fuzz_test.clj:107`; the last three are the walks, and only `history_walk_test` and `transport_walk_test` check the effect keys. None follows `:dispatch-n`, which the agent runs inline (`events/core.clj:234-236`). `zone_maps_handlers_test` is gone. Domain-handler runners (`djlink_handlers_test.clj:15`, `timeline_handlers_test.clj:32`, `handlers/input_test.clj:23`, `desc/run`) stay with their domains.
- **`undo-depth` ×8 and `undo-count` ×7**, one idea: some take a state (e.g. `step_grid_handlers_test.clj:104`, `shows_handlers_test.clj:55`), most read the app's (e.g. `rig_strip_test.clj:54`); `undo-labels` ×4 (`clipboard_test.clj:428`, `modulator_editor_test.clj:494`, `shows_tab_test.clj:71`, `recording_handlers_test.clj:49`).
- **`tooltip-text` ×5 and `tooltip-of` ×5**: `toolbar_test.clj:36`, `shows_tab_test.clj:329`, `shows_cdj_views_test.clj:65`, `settings_test.clj:59`, `rig_report_test.clj:58`; `step_grid_test.clj:62`, `cue_chain_list_test.clj:105`, `zones_test.clj:40`, `projector_drivers_test.clj:369`, `zone_patterns_test.clj:38`. Two read `query-all`'s first node (`settings_test`, `cue_chain_list_test`), the rest `query`'s.
- **A drag started with a test dragboard, 4 copies**, each redefining the private `open-dragboard!` (`views/components/drag_drop_cell.clj:143`): `grid_test.clj:535-548` (`start!`, with `:ok`, `:refuse`, `:throw` and a count of native starts), `cue_chain_list_test.clj:508`, `rig_strip_test.clj:127`, `timeline_editor_test.clj:764`.
- **Same name, other ideas** (not shared): `lit` ×8 (a point, a filter, a step's refs), `random-frame` ×7 (each shaped for its property, two in safety-listed files), `close?`/`near?` ×15 (tolerances 1e-9 to 2.0), `starter` ×9 (different states), `press`, `node`, `shown`, `walk` (the walks already share `test_support/walk.clj`), `app-state` ×16 (one-line aliases).

### 1.4 Long tests and huge files (T4, T6)
Lengths are mine (the audit's include trailing blank lines).

| Test | Shape | Here |
|---|---|---|
| `events/show_lock_test.clj:445` (167) | 12 scenarios on one zone; safety | stays (D3; tech-debt/10 owns it) |
| `views/child_context_retention_test.clj:221` (141) | 7 editors, independent | P6: one deftest per editor |
| `events/handlers/list/helpers_test.clj:384` (140) | click sequences → selection and anchor | P6: a table, plus edge cases and arities |
| `events/projector_handlers_test.clj:1175` (124) | a 31-row refusal table already, then pipeline scenarios; safety | stays (D3) |
| `events/step_grid_handlers_test.clj:500` (124), `:254` (92) | numbered examples over both domains; 5 scenarios | P6: one deftest each; `:254`'s first keeps its name (`plans/2026-11-19-zones/08-phase-z6-step-grid.md@e842569c` cites it) |
| `events/menu_system_handlers_test.clj:326` (110) | 6 scenarios, each from `asked!` | P6, after tech-debt/04 |
| `animation/chains_test.clj:190` (110) | item → descendant ids | P6: a table |
| `events/shows_handlers_test.clj:400` (97), `events/handlers/grid_trigger_test.clj:52` (97) | 8 and 7 scenarios | P6 |
| `services/reproduction_test.clj:21` (97) | a frame, then its packets | P4: two deftests |
| `ui_test/grid_test.clj:795` (101), `modulator_editor_test.clj:600` (97), `rig_card_test.clj:242` (96) | one lifecycle in one mounted app | stay: each part would mount an app, 1.4–4.7 s a UI test on CI (a shard of about 128 takes 3–4 min on Linux, 7.7–10.1 on macOS: 06 #4) |
| `subs_test.clj:2827` (93) | | tech-debt/11 |

Huge files: `projector_handlers_test.clj` (2,162 lines, 90 deftests; its safety-zone section `:992-1449` and `:881`, `:1970` name safety): D4. `animation/show_time_test.clj` (1,659): with tech-debt/05's split of `show_time.clj`. `services/show_clock_test.clj` (1,393): stays; performance-recording's R1 and P1 append to it. `subs_test.clj` (3,366): tech-debt/11.

### 1.5 Tags, pinned internals, dead tests, leftovers (T2, T7, T8, 06 #17)
- **T2, mostly false.** `clipboard_test.clj:1` and `item_effects_test.clj:1` tag their namespace, which tags each test (`test_runner.clj:78-86`). `cue_chain_list_test`'s untagged tests (`:183`, `:375`, `:398`, `:617`) press plain keys; `timeline_editor_test`'s 25 untagged ones use no clipboard, chooser, drag or shortcut; `rig_strip_test.clj:361` opens a context menu, which headless opens on the press on every OS (`cue_chain_list_test.clj:274-279`). `views/components/list_dnd_test` is a unit test: the tag selects UI tests, and the unit suite runs on Ubuntu only (`build-and-test.yml:189`). Of 31 untagged UI tests with a context menu, a file stand-in or `shown-text`, only `setup_dialogs_test.clj:220` (`projector-port-label-shows-whole-test`, at `80bead59`) can differ by OS: a label's cut-off, and fonts differ (`build-and-test.yml:101-105`).
- **T7, confirmed: 64 lines** of `with-redefs` or `@#'` in UI tests. They pin 11 private `src/` vars at 15 sites: `app/starter-state` (`fixtures.clj:209-214`, `app_lifecycle_test.clj:237`), `app/*app` (`:45`, `:196`), `events/put-system-clipboard-text!` and `system-clipboard-text` (`clipboard_test.clj:154`, `:238`), `open-dragboard!` ×4 (§ 1.3), `pulse-timer` and `draw-thumbnail!` (`rig_card_test.clj:161-170`), `handle-set-query` (`shows_tab_test.clj:164-166`), `target-address!` (`streaming_status_test.clj:45-46`), `projector-frame` (`:231`); and cljfx's private `call-context-fn` (`cue_chain_list_test.clj:627-632`, `cache_working_set_test.clj:42-43`). A rename fails loudly, since `with-redefs` needs the var. A stand-in the code stops calling doesn't: then `clipboard-test/nothing-reads-the-system-clipboard-while-rendering-test` (`:208-225` at `80bead59`, asserts zero reads) and `shows-tab-test/search-keeps-typing-under-load-test` (`:145-157`) pass without testing anything.
- **T8, mostly false.** No `#_(deftest`; one commented assertion, `reproduction_test.clj:92`. The two windowed-only no-ops (`grid_test.clj:910-912`, `timeline_editor_test.clj:675-677`) are item 2.10.
- **06 #17, confirmed.** `animation/effects_test.clj` has 37 printlns (`:135-333`); `reproduction_test.clj:70-108` prints, and its `:92` would pass: 80 of the 83 points from index 195 are lit (*Ran*); `timing_test.clj:201` asserts nothing and throws (review § 10); `assert-no-node!` (`testfx.clj:824-825` at `80bead59`) doesn't wait, with 15 callers in 7 files, not 12; `visible?` (`:117-121`) reads the node alone, 248 calls in 32 files; `README.md:294-299`.

### 1.6 The branch `ci-macos-timing` (8 commits on `c3de6b62`)

As built (`status-g.md`): master merged the branch whole in `52bd02ea` (2026-12-07), `89b0511a`'s time scale too (`LASER_SHOW_TEST_TIME_SCALE`, 4 on macOS: `build-and-test.yml:142`, `:194`), and `a42821f7` took the `^:flaky-mac` tags off perform and projector-drivers after a green macOS run. `8f39be93` was not taken: `streaming_status_test.clj:215` keeps `^:flaky-mac`, which P2's report step runs. The branch is gone. What P2 has left: the report step, two tags (`dialogs_test.clj:263`, `setup_dialogs_test.clj:220`) and the two controls (§ 1.5 T7). The table is the plan as written:

| Commit | What | Here |
|---|---|---|
| `914fa7c1` | VIBE taps raise `:lock-hold-ms` out of reach; the long press holds the setting + 200 ms | P2, by hand: `perform_test.clj`'s requires and notes moved (*Ran*: `git apply --check` fails) |
| `324a21d0`, `20bf5c56` | the countdown read at the wall clock; p10's FX thread busy 1 s, bound 500 ms | P2 (*Ran*: both apply) |
| `37138cb6` | the stuck send 30 s, the tooltip awaited, Stop bounded by `STOP_JOIN_MS` + `CLOSE_MS` + `STATUS_INTERVAL_MS` (`streaming_engine.clj:790`, `:63`; `output_runtime.clj:34`) + 2 s | P2, by hand, with 2000 for `(ui/scaled-ms 2000)` |
| `89b0511a` | `wait-for!` timeouts × a time scale | not landed: master made the helpers faster (`a65e9343`); the review: only if macOS whole-suite runs time out |
| `8f39be93` | scan-limited fps: at most 25 | not landed: master's stats fix wants a macOS run to show 25 fps (`streaming_status_test.clj:215-227`), which P2's report step gives |
| `4fef6b2e`, `8bc69fa6` | shards; macOS in 4 shards | superseded (`test_runner.clj:100-106`, `build-and-test.yml:119-185`) |

## 2. Root cause
- Outside `ui/wait-for!` there is no bounded wait, and nothing checks that something stays true for a while, so tests sleep and then assert, and each file grew its own poll.
- There is no shared "event as the agent runs it", so handler tests each wrote one, none of which follows `:dispatch-n`.
- Nothing counts sleeps, so they come back with each new test.
- Long tests grew by adding `testing` blocks under one `let`.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `ui/wait-for!`, `sync-fx!`, `*synced*` (`testfx.clj:190-204`, `:57-60`, `:52-55`) | `holds-for!` polls the same way |
| `test_support/walk.clj`, `isolation.clj` | the shape of a shared test namespace |
| `css/colour_literals_test.clj:212`, `test-resources/colour-literal-baseline.edn` | D1's ratchet copies their rule |
| `events/handle-event-pipeline` (`events/core.clj:1003`), `events/effects` (`:1143`), `run-inline` (`:200-212`) | `run-event`'s pipeline, its effect-key check and its follow-ups |
| `history_walk_test.clj:53-57` | the effect-key check's precedent |
| `ui/test-dragboard`, `ui/fire-drag-detected!` (`testfx.clj:461-484`, `:523-536`) | `start-test-drag!` |
| `events/flush!` (`events/core.clj:1389`) | the signal waits |
| `applied-value/settle-ms` (`views/components/applied_value.clj:45`), `rig-store/write-delay-ms` (`state/rig_store.clj:252`), `output-runtime/STATUS_INTERVAL_MS` (`backend/output_runtime.clj:34`), `tap-tempo/default-options` (`triggers/tap_tempo.clj:11`) | the windows say their cause |

## 4. Changes per namespace
- **P1** `laser-show.test-support.wait` (NEW): `until [pred]` / `[pred {:keys [timeout-ms every-ms]}]` (defaults 3000, as `testfx.clj:27`, and 5) and `holds-for [ms pred]` / `[ms pred {:keys [every-ms]}]`, on `System/nanoTime`, for non-UI tests. NEW because no bounded wait exists outside the UI helpers.
- **P1** (built) `laser-show.test-support.pipeline` (NEW): `run-event [state event]` / `[state event {:keys [time clock]}]`, `event-effects [state event]` / `[state event {:keys [time]}]`, `undo-depth [state]`, `undo-labels [state]`. `:time` (1000) is an option, not a third argument, beside test-pyramid F5's `:clock`, `(fn [read-request] clock)`, which answers `:show-clock/read` as `events/effects` does (`events/core.clj:443-456`), so the walks and `rh-run` can adopt it in P5. NEW because the copies differ in `:time`, and none follows `:dispatch-n`.
- **P1** (built) `laser-show.ui-test.testfx` (existing): NEW `holds-for! [ms pred]`, `tooltip-text [selector]`, `start-test-drag! [node]` / `[node how]` (`how` is `:ok`, `:refuse` or `:throw`; returns how many times the native start ran, so a test sees its drag reached it; the one place that pins `open-dragboard!`). `assert-no-node!` (`:824-825`) waits, as `assert-visible!` (`:804-806`) does.
- **P2** (built): ~~the four commits (§ 1.6), one each with their messages. After a green macOS run of the step below, the tags and notes go from `perform_test.clj:177-188`, `:370-376` and `projector_drivers_test.clj:577-588`.~~ (built: § 1.6.) NEW step in `build-and-test.yml`'s macOS shard 1, only on schedule and `workflow_dispatch`, `continue-on-error: true`: `-i :flaky-mac`, printed (06 Q4 step 3). `dialogs_test.clj:263`: `^:os-specific`, and a note citing 06 #8 and item 1.11 instead of "flaky"; its Windows and Linux skips stay until 1.11 (decision 10). The note is the skip tags' value, since the file takes no `;` comment (AGENTS.md). `setup_dialogs_test.clj:220`: `^:os-specific`. The two vacuous checks of § 1.5 get positive controls: a paste with an empty slot reads the OS clipboard once, and the slowed `handle-set-query` ran.
- **P3**: § 1.1's table, file by file.
- **P4**: § 1.2's P4 sites (`wait/until`, `wait/holds-for` named by `write-delay-ms`); the printlns out of `effects_test.clj` (the five tests keep their assertions); `reproduction_test.clj` as two deftests, printing nothing, `:92` live; `timing_test.clj:201-214` deleted; `README.md:294-299` says what the suite has and points to AGENTS.md § Testing, without counts; D1's ratchet, last.
- **P5**: the copies of § 1.3 move to the shared helpers in files no sibling owns: `run`s at `zone_patterns_handlers_test.clj:24`, `zone_maps_handlers_test.clj:15`, `chain_params_handlers_test.clj:237`, `shows_handlers_test.clj:46`, `step_grid_handlers_test.clj:34-46`, `vibes_test.clj:21`, `registries_handlers_test.clj:26`, each at the `:time` it passes; every `undo-depth`/`undo-count`/`undo-labels` but `history_handlers_test.clj:45` (safety hunks); all ten tooltip readers; the four drag starts. A file whose tests fail on the shared helper keeps its copy, and the commit says why. Not moved: `show_lock_test.clj:40` (tech-debt/10), `projector_handlers_test.clj:1165` (safety hunks), the walks' runs (they serve `:show-clock/read`), `rig_autosave_test.clj:33`, `rig_handlers_test.clj:377` (they return effects), `input_test.clj:20`, `timeline_handlers_test.clj:29` (one domain's `handle`).
- **P6**: § 1.4's splits.
- **P7** (D2): `visible?` (`testfx.clj:117-121`) asks the node, every ancestor and its window.

## 5. State placement
None: no app state, saved file or runtime atom changes. A poll keeps nothing between calls.

## 6. Events and effects
None added or changed. `run-event` runs `events/handle-event-pipeline` as `run-inline` does; no dispatcher changes.

## 7. Data examples and invariants
`wait/until` (default timeout 3000, every 5):

| pred over time | result |
|---|---|
| `7` at the first poll | `7`, at once |
| `nil`, `nil`, then `:ok` | `:ok`, at the third poll |
| always `nil`, `{:timeout-ms 50}` | `nil`, after 50 ms; pred called once more at the deadline |
| throws | the throw |

`wait/holds-for 100` and `ui/holds-for!`: truthy throughout → `true` after ≥ 100 ms; falsy from 40 ms → `false` at the next poll; falsy from 95 ms on → `false` (the last poll is at or after 100 ms); throws → the throw.

`pipeline/run-event` on state `s`, `:time` 1000 unless the event has one:

| The handler returns | Result |
|---|---|
| `{:state s1}` | `s1` |
| `{:state s1 :dispatch e2}` | `e2` run on `s1`: `s2` |
| `{:state s1 :dispatch-n [e2 e3]}` | `e2` on `s1`, then `e3` on what `e2` left |
| `{:state s1 :rig/write {…}}` | `s1`; a registered effect isn't run |
| `{:state s1 :no/such 1}` | throws, naming `:no/such`, as cljfx's `wrap-effects` would |
| `nil` or `{}` | `s` |

Invariants:
1. No assertion is lost. A split keeps its namespace's assertion count (the runner's "Ran N tests containing M assertions": M unchanged, N up by the new deftests). A table catches the two planted bugs the old test caught.
2. A sleep is replaced by a wait on the same thing, or by a window at least as long.
3. No phase edits `src/`, an outside oracle, a safety-listed file or a hunk the trailer check watches.
4. `until` and `holds-for` never run longer than their window plus one poll and one call of pred.
5. A split's first deftest keeps the old name where a doc or plan cites it.

## 8. Tests
- **P1**: NEW `laser-show.test-support.wait-test/until-returns-the-first-truthy-value-test`, `.../until-gives-up-after-its-timeout-test`, `.../holds-for-is-false-from-the-first-falsy-poll-test`, `.../holds-for-polls-to-the-end-of-its-window-test`; NEW `laser-show.test-support.pipeline-test/run-event-runs-follow-ups-as-the-agent-does-test`, `.../run-event-refuses-an-unregistered-effect-test`, `.../undo-depth-and-labels-read-the-undo-stack-test` (states from `domains/build-initial-state`, `state/domains.clj:648`); NEW `laser-show.ui-test.testfx-test/holds-for-sees-a-node-that-comes-mid-window-test`, `.../assert-no-node-waits-for-a-node-to-go-test`, `.../start-test-drag-reaches-the-native-start-test` (`fixtures/with-toolkit`, `fixtures/with-app`: `fixtures.clj:60`, `:191`); the 15 `assert-no-node!` callers' namespaces (`main-window-test`, `setup-dialogs-test`, `projector-drivers-test`, `trigger-editor-test`, `djlink-settings-test`, `rekordbox-import-test`, `status-bar-test`); kondo on the new files.
- **P2**: `laser-show.ui-test.perform-test/vibe-pad-tap-switches-and-long-press-locks-test`, `/pad-pulse-bar-flashes-on-a-press-test`, `/auto-switch-and-countdown-test`; `laser-show.ui-test.projector-drivers-test/not-responding-driver-shows-on-card-test`; `laser-show.ui-test.clipboard-test/copy-and-paste-do-not-hold-up-other-events-test`, `/nothing-reads-the-system-clipboard-while-rendering-test`; `laser-show.ui-test.shows-tab-test/search-keeps-typing-under-load-test`; `laser-show.ui-test.dialogs-test/question-dialogs-keep-enter-and-escape-test`; `laser-show.ui-test.setup-dialogs-test/projector-port-label-shows-whole-test`; `--list -i :os-specific` up by 2; actionlint on `build-and-test.yml`. Each control is red once with its stand-in skipped.
- **P3**: each changed UI namespace, green in three runs in a row.
- **P4**: `laser-show.services.show-clock-test` (without `:timing`), `laser-show.events.menu-system-handlers-test`, `laser-show.events.handlers.input-test`, `laser-show.output.addons-test`, `laser-show.state.rig-store-test`, `laser-show.events.projector-handlers-test/manual-driver-projector-stable-id-test`, `laser-show.animation.effects-test` (prints nothing), NEW `laser-show.services.reproduction-test/a-three-preset-group-draws-finite-lit-points-test` and `/a-group-frame-fragments-on-sample-boundaries-test`, `laser-show.docs-test`; with D1, NEW `laser-show.test-hygiene-test/fixed-sleeps-only-go-down-test` (fails over and under `test-resources/test-sleep-baseline.edn`), red once with a sleep added.
- **P5**: each migrated namespace. **P6**: each split namespace's M before and after; for `helpers-test` and `chains-test`, two planted bugs each (an anchor that moves on shift; the group's own id included), red, then reverted. **P7**: the integrator's full UI suite, first with a counting `visible?` that lists each call whose answer would change.

## 9. Out of scope / alternatives considered
- **Refactor, not replace** (rule 12): helpers are added beside the copies, and each file moves when its tests pass on them; nothing is regenerated.
- A kondo ban of `Thread/sleep` in test code: of today's 142, 80 to 95 stay after this plan and its siblings, each needing an ignore; D1's ratchet costs less.
- Moving every private copy at once: it would edit files that 02, 04, 06, 08 and 10 own; theirs move when those plans touch them.
- `ui/settle!` (sync and flush until state stops changing): misses timers, which `holds-for!` covers too.
- Sharing `close?`, `random-frame`, `lit`, `starter`: § 1.3.
- Tagging all 31 OS-adjacent UI tests (T2): headless runs them alike everywhere; decision 25 settles what macOS runs.
- 06 M2's nightly sweeps and timing report: item 0.9. Its three red `^:timing` tests (review § 10) are tech-debt/06's (`output_lifecycle_test`) and tech-debt/13's (`precise-timing-loop-test`); `sleep-comparison-test` goes with tech-debt/13 phase 3, which deletes the helpers it times.
- The windowed-only tests: item 2.10. `89b0511a`, `8f39be93`: § 1.6.
- D2's alternatives: a NEW `ui/shown?` beside `visible?`; or leave it. D3's: split `show_lock_test.clj:445` on tech-debt/10's P2 branch; or split both. D4's: split it by its section comments after tech-debt/02 merges, with its shared fixtures (`:33-80`) in a NEW non-test namespace, the safety section and `:881`, `:1970` staying in the watched file. D1's: no gate.

## 10. Phases, lanes and merge order
One branch per phase, sequential in this plan's own lane; each runs only its focused tests.

| Phase | Branch | What | Must not change (pin) | Merges after |
|---|---|---|---|---|
| P1 | `tech-debt/09-helpers` | § 4 P1 | the callers of `assert-no-node!` (their namespaces) | – (first) |
| P2 | `tech-debt/09-tags` | § 1.6, tags, controls, the CI step | each test's assertions but the bounds the commits widen | – |
| P3 | `tech-debt/09-ui-sleeps` | § 1.1 | each test's assertions; three green runs | P1, P2 |
| P4 | `tech-debt/09-hygiene` | § 4 P4 | assertions; the `^:timing` tests untouched | P1, P3; `effects_test.clj` after frame-copying/2, `reproduction_test.clj` after frame-copying/4 (`p4-encode`), `projector_handlers_test.clj:1940` after tech-debt/02's projector phase |
| P5 | `tech-debt/09-adopt` | § 4 P5 | each migrated namespace green | P1 |
| P6 | `tech-debt/09-split` | § 1.4 | the assertion counts | P5; `menu_system_handlers_test` after tech-debt/04 moves the exit fn |
| P7 | `tech-debt/09-visible` | D2 | the counting run's list, each failure read | P3 |

Seams:
- **tech-debt/02:** `run-event` is where its new co-effects get their test defaults: P1 before 02's co-effect phase.
- **tech-debt/04:** `pipeline.clj` reads `events/effects`; if 04 moves the registry, it updates that one place. 04 also updates `clipboard_test.clj:154`, `:238` when the clipboard effect moves; P2's control lands first, so a move that leaves the old var uncalled fails it. `core_test.clj`'s `:dispatch-later` sleeps are 04's.
- **tech-debt/05:** `show_time_test.clj` splits with `show_time.clj`.
- **tech-debt/06, 08:** § 1.2's rows; P1 first. If 06 renames `STOP_JOIN_MS`, `CLOSE_MS` or `STATUS_INTERVAL_MS`, it updates P2's `projector_drivers_test` bound.
- **tech-debt/10:** `show_lock_test.clj:40`; it owns that file and keeps `:445` whole (D3).
- **tech-debt/11:** `subs_test.clj`.
- **tech-debt/12:** P6's split of `child_context_retention_test.clj:221`, whose `@#'` refs name private components, goes first; `start-test-drag!` is the one place to follow a change to `drag_drop_cell.clj`'s opener (the proposed audition/p1 edits that file and adds two `testfx.clj` helpers: whichever merges second resolves).
- **tech-debt/13:** both edit `common/timing_test.clj` (13 deletes `sleep-comparison-test` and the tests of every helper it deletes; P4 leaves that file's sleeps alone) and `build-and-test.yml` (13's lint job, P2's UI step).
- **performance-recording/build, q2:** they append to `timeline_editor_test.clj` (`:117`, the end), `dialogs_test.clj:154`, `shows_handlers_test.clj` and `show_clock_test.clj` (their ends); this plan's lines are elsewhere.
- **ci-macos-timing:** after P2, nothing on it is wanted; deleting the branch is the owner's call.

## Decisions for the owner
D1. **A ratchet on fixed sleeps in tests?** ★ Yes: NEW `laser-show.test-hygiene-test/fixed-sleeps-only-go-down-test` and `test-resources/test-sleep-baseline.edn`, per-file counts of `Thread/sleep` under `test/` that fail over and under; one goes up only with a reason in the commit, as the scorecard's baselines do (AGENTS.md § Testing). Alternatives: § 9.

D2. **`ui/visible?` asks the node's ancestors and window?** ★ Yes, in place (P7), after the counting run lists the calls whose answer changes; each failing test is read, not loosened. Alternatives: § 9.

D3. **The long safety tests.** A split deletes the test's var and moves its assertions, which AGENTS.md § "Safety Stage: Ask First" leaves to you. ★ Neither is split. `show_lock_test.clj:445` stays as it is: tech-debt/10 owns that file, and its § 9 keeps the test whole, because its twelve `testing` blocks share one fixture `let` and each names its example. `projector_handlers_test.clj:1175` stays too, since it is already table-driven. If you want the show-lock split anyway, it is a step on tech-debt/10's P2 branch, with every assertion kept byte for byte and a `Safety-reviewed:` trailer. Alternatives: § 9. *(Integrator's note: an earlier draft said tech-debt/10 splits it. tech-debt/10 recommends against that, and owns the file.)*

D4. **Split `events/projector_handlers_test.clj` (2,162 lines)?** ★ No: navigation works by its section comments, and a split moves code beside the safety tests the trailer check watches by path (`commit-trailers.yml:54`) while tech-debt/02 edits the same handlers. Alternatives: § 9.

## Handed over by sibling plans

Added by the integrator on 2026-12-04, so each item has one home (rule 8).

- **From tech-debt/06 § 10:** `streaming_engine_test.clj:220` redefines `streaming-loop` with one parameter, but the function takes three. Fix it in P4, with the other non-UI test hygiene. If tech-debt/06 P1 lands first, its shell keeps `streaming-loop`'s name and its three parameters (06 § 4), so the fix is the same either way. Whichever lands second resolves the conflict.
- **From legacy-removal (2026-12-11), taken by the wave's lane 09 (`brief-wave.md`):** `test/laser_show/services/show_clock_replay_test.clj:425` `a-pass-recording-the-look-leaves-it-on-test` fails under load: 5 of 10 runs at load 62 (lane A), 1 of 26 with one other busy JVM, 0 of 10 on `origin/master` at the same time. It drives `ticks!` and waits for the pass to be written by tick count, not by a signal. The legacy-removal diff left its code paths alone (the file's only change is a require rename and an unread `:destination-zone`). Make it wait on the write (`test-support.wait/until`) in P4, and check it by running it 50 times alone.

## As built

**P1 and P2's leftovers, the wave's lane 09 (`tech-debt/09-p1`, 2026-12-12, forked from `tech-debt/wave` at `d8ee4e02`).**

| Commit | What |
|---|---|
| `f51e1c54` | § 1.3, § 1.5, § 1.6 and § 4 refreshed at `80bead59` |
| `38842266` | NEW `test-support.pipeline`: `run-event`, `event-effects`, `undo-depth`, `undo-labels`, and `pipeline-test` (4 tests, 18 assertions) |
| `b905b286` | `testfx`: NEW `holds-for!` (on `wait/holds-for`, a flush before each poll, every 50 ms), `tooltip-text`, `start-test-drag!`; `assert-no-node!` waits. NEW `testfx-test` (4 tests, 18 assertions) |
| `3841312a` | `^:os-specific` on `dialogs-test/question-dialogs-keep-enter-and-escape-test` and `setup-dialogs-test/projector-port-label-shows-whole-test`: `--list -i :os-specific` 178 → 180 |
| `0b254f9d` | the two positive controls (§ 1.5 T7) |
| `c0076e57` | the non-gating `:flaky-mac` report step, macOS shard 1, schedule and dispatch only |
| `983d5d9a` | the replay flake (§ Handed over) |

- **`run-event`**: `(run-event state event)` / `(run-event state event {:time t :clock f})`. `:time` is an option, not the third argument § 4 first had, so it sits beside test-pyramid F5's `:clock`. It follows `:dispatch`, then `:dispatch-n`, then an answered `:show-clock/read`, depth first, each at the run's `:time` unless the event has its own; a clock fn that returns nil leaves the read unanswered, as the walks want for anything but a chase read. A handler's `{:state nil}` is written as nil, as the agent would. Nothing adopts it yet: P5. `desc/run` stays as it is: it runs the handlers without the pipeline, and P5 decides whether it becomes a call to `run-event`.
- **`testfx`**: `tooltip-text` reads `query`'s node, as eight of the ten copies do; the two that read `query-all`'s first (`settings_test`, `cue_chain_list_test`) keep theirs until P5 checks them. `start-test-drag!` returns the native start's count, as `grid_test.clj:535-548`'s `start!` does. `holds-for!`'s window isn't stretched by `time-scale`: it is the app's timer plus a margin, not an allowance. The 15 `assert-no-node!` callers' 7 namespaces: 68 tests, 395 assertions, 0 failures.
- **The `dialogs_test` note**: the skip tags' values (`:flaky-windows "Enter cancels a question here: improvement review 06 #8, item 1.11 (decision 10)"`, the same for Linux), since a test file takes no `;` comment. The tag filter reads a truthy value, so `-e :flaky-windows` still skips it.
- **Controls**: red once each with its stand-in skipped (an empty `os-readers`; an empty `with-redefs`), then green: `clipboard-test` and `shows-tab-test`, 28 tests, 147 assertions.
- **The replay flake**: not a late write. A probe (sleeps of 150–1,500 ms between steps) showed the pass ends at the same tick however long the pause, but a pause between a press and the next tick (after the taps, or after the second Record) writes no look: recording dates a press, and a pass's stop, by the wall clock less the show clock (`timeline/recording.clj` `entry-ms`, `wall-offset`), and the test ticked a synthetic show clock against the real wall clock. So instead of `wait/until`, the test runs on one clock: each press carries `:input-time` and each tick its `wall-ms` at `wall0` plus the show clock's time (`ticks!`'s new 3-arity, `wall-at`). Red first: the old test with a 150 ms sleep after the second Record failed at `:453`, the legacy-removal lane's line; the new one with the same sleep passed. The other tests in `show_clock_replay_test` still tick against the real wall clock; none is known to flake. The 50-runs-alone check is the integrator's.
- **Checks**: kondo as CI runs it (0 errors, 0 warnings; none of the infos is in this diff), `docs-test` and `comments-test` (14 tests, 100 assertions), actionlint on `build-and-test.yml`. No `src/`, safety-listed file or oracle changed, so no reflection check, contact sheet or trailer.
