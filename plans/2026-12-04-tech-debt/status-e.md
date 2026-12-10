# Tech-debt status, reviewer e: plans 05 and 11

Checked at `e842569c` (worktree `tech-debt-status`, HEAD `d81142f0`, a docs commit on top of it). *Read* means read at HEAD. *Ran* means run at HEAD: kondo with a scratch copy of the config at `/tmp/status-e-kondo` (the plan's § 4 gate, as written), and `clj -M:callgraph dead`.

## Plan 05: The pure directories hold no runtime
**Verdict:** open. Only the `modulation_diagnostics` deletion that was moved into phase 3 has been done. The runtime is still in `show_time.clj`, the routing-debug atoms are still in `routing/`, and the gate isn't in kondo yet.

### Phases
| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
|---|---|---|---|
| 05-ticks (M) | Open, *Read* | No `services/ticks.clj` (`src/laser_show/services/` holds only `frame_service.clj` and `show_clock.clj`). The runtime is still in `animation/show_time.clj`: `!runtime` at :81-101, then `monitor`, `!snapshot`, `tick-counter` and `!clock-running?` at :672-680, `publish!`, `latest` and `reset-runtime!` at :682-708, `set-clock-running!` at :733, `newest-tick` at :741, `await-tick` at :747-761 (`locking` :752, `nanoTime` :754, `.wait` :760) and `frame-signal` at :763. The implicit arities are `active-runs [state]` :614, `global-clock` :645, `global-beats []` :650 and `chase-id [k]` :661. It still requires `backend.output-errors` (:49) and imports `AtomicLong` (:59). `common/util.clj` has no `error-message`, and `output-errors/message` is at `output_errors.clj:37-47` | All of it. The rename's src sites are now: `show_clock.clj:249`, `:260`, `:266`, `:282`, `:325`, `:329`, `:345`; `multi_engine.clj:197` (the safety-adjacent `latest` call, was :278) and `:244` (was :329); `events/core.clj:448`, `:450`, `:453`, `:454`; `input/link.clj:285`; `frame_service.clj:472` (`global-clock`); `clock_view.clj:95`; `app.clj:386`. `output_runtime.clj` no longer reads show time. 24 test files use the moved names (the plan says 21). Most are `streaming_engine_test` with 28 lines, `multi_engine_test` 21, `show_clock_test` 19 and `scorecard_test` 15 |
| 05-routing-debug (S) | Open, *Read* | `routing/zone_effects.clj:8-9` still uses two `def` atoms. It is called from `frame_service.clj:39`, `:234` and `:480`; `menu.clj:14` and `:455-456` (the handler calls the setters); `timing.clj:24` and `:69` (Play). `dev_config.clj` holds only the IDN flag (:7-15) | All of it. One pin already exists in another shape: `menu_system_handlers_test.clj:420-430` (`0e00f250`) toggles through `menu/handle` and asserts `ze/routing-debug?`. Phase 2's pin goes through `events/event-handler`. `zone_effects_test.clj` now holds only `log-once-is-lazy-test` (:9), so the "`evaluate-zone-test` repeats" step is moot |
| 05-gate (S) | Open, mostly *Ran* | `.clj-kondo/config.edn:143` still has `pure-code` without `triggers`. `:180-181` bans only `app-state` and `device-io`. There is no `runtime-layer` or `output-error-log` group and no atom, `locking` or clock-read ban. Done ahead of the gate: `modulation_diagnostics.clj` and `any-param-requires-per-point?` (`725ab8e8`, plan note `236960e7`). The `rig.clj` "engine threads" comments are already gone: the docstrings at `rig.clj:404-407` and `:530-535` name no thread | The kondo entries and the AGENTS.md line. *Ran*: the gate as written in § 4 now flags **17** sites. The plan lists 11 of them: `show_time.clj` :49, :101, :676, :680, :687, :737, :752, :754, and `zone_effects.clj` :8, :9. **Six are new**, so the gate would fail even after phases 1 and 2. See the Findings table |

### Findings and items not tied to a phase
| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| A1, the `show_time` requires | Changed, *Ran* | `show_time.clj:50` now requires `common.timing` (`35ee250f`, 2026-12-07), for `timing/ms->nanos` in `stale?` (:713). The gate's `runtime-layer` names `common.timing`, and `stale?` stays in show-time | Phase 1 inlines `ms->nanos`, or the gate drops `common.timing` or allows that var. Pick one before phase 3 |
| New runtime requires in pure dirs | Changed, *Ran* | `animation/modulator_evaluators.clj:18` requires `input.store` (`ff456782`) for `store/store-key`, which is pure, but the namespace holds `!continuous-values`. `triggers/bindings.clj:8` requires `input.events` (`e1c11028`), which holds pure constructors. Both are flagged by `input\.` | Move `store-key` and the `input.events` predicates to a pure namespace, or allow those two in `runtime-layer` |
| A4 and the cache list | Changed, *Ran* | Two new atoms in pure dirs: `animation/effects/calibration.clj:35` `!lut-cache` (`d8cc195d`, 16 entries keyed by `=`) and `animation/ilda_store.clj:27` `files` (`cf1e5eb2`, ILDA import: a session store, not a cache). The rig caches are at `rig.clj:402` and `:527`; the targets cache is at `targets.clj:218` | The exempt list goes from 4 namespaces to 6, or the ILDA store moves out of `animation/` (it is runtime) |
| D3, `effects.clj`'s reports | Changed, *Read* | They are still reported from inside the chain: `effects.clj:37`, `:245-247`, `:326`, `:354-357`, `:400-403`. Its precondition has landed (frame-copying phase 2, `6cc63379`). No plan takes "the chain returns its failures" | The exemption stays valid. The follow-up plan can be written now |
| § 9, pure dirs that require `events.helpers` | Partly done, *Read* | `a39b50d3` added a `handler-free` group (`config.edn:147`) that bans `events.handlers.*`. Only `vibes/engine.clj:45` still requires `events.helpers`, and `:416` still uses `h/current-time-ms`; the faders, reactions and model requires are gone. `vibes/library.clj:27` still requires `state.domains` | Still 02's, as the plan says |

### Dependencies and blockers
| Depends on | Landed? | Evidence |
|---|---|---|
| none (header) | n/a | n/a |
| Lane 1 merges after `performance-recording/build` and before R1 branches | build, R1 and P1 all landed | `31ba1f0d` is in HEAD (`performance-recording/00-overview.md` Status). The "before R1" ordering is moot now: the rename lands on the post-R1 `show_time.clj`, with `:recording`, `:replay` and `:automation` in `!runtime` |
| frame-copying/2 and /5 (seams) | Landed | `6cc63379` (2–4) and `a3c8a8c8` (5) are in HEAD |
| tech-debt/02's toggle and Play effects | Not landed | `menu.clj:455-456` and `timing.clj:69` still call `ze/` inside handlers |
| tech-debt/06 (`frame-signal` seam) | Not landed | `backend/` has no `engine_step.clj` |
| Consolidation overlap | One item taken, nothing contradicts | D2 took `modulation_diagnostics` (`as-built-w3-misc.md:9`). 03 F17 (a shared cache helper, Speculative, open) must read phase 3's exempt list, which now has to include `calibration.clj`. `09-common-util.md:54` says `u/exception->map` (§ 3's reuse row) is gone and that `u/error-text` (`util.clj:233`) is *not* the same rule as `output-errors/message`. 13-features-registries:61 leaves the debug flag to 05 |

### Decisions
| Id | Still open? | Evidence of an answer |
|---|---|---|
| 05.1 state.extractors allowed | Open | No answer in `plans/` or `git log --grep`. The AGENTS.md dependency line (:37) doesn't mention it |
| 05.2 keep Zone Routing Debug | Open | No answer. The item still ships (`title_bar.clj:186`, `:209-210`) |
| 05.3 exempt effects.clj | Open | No answer |
| 05.4 gate reach | Open | No answer |
| 05.5 safety yes for `multi_engine.clj:197` | Open | No `Safety-reviewed:` trailer that cites tech-debt/05 |

### Stale in the plan
- Header: `Last verified against: 70b87435`. Every `show_time.clj` line has drifted; the Phases table gives the current ones. The file is 771 lines.
- § 1 and § 4: `multi_engine.clj:278` and `:329` are now `:197` and `:244`. The `output_runtime.clj:162`, `:169` and `:184` reads of show time are gone. `events/core.clj:111` and `:591-593` are now `:115` and `:448-454`. `input/link.clj:62` and `:338` are now `:63` and `:285`. `frame_service.clj:36`, `:43`, `:276`, `:465` and `:467` are now `:32`, `:39`, `:234`, `:472` and `:480`. `app.clj:28` and `:446` are now `:29` and `:386`. `menu.clj:594-595` and `:663` are now `:455-456` and `:519`. `timing.clj:82` is now `:69`. `title_bar.clj:212-215` is now `:186-210`.
- `frame-signal`'s docstring now names `streaming-engine/create-driver-engine` (`show_time.clj:765`), not `create-engine`.
- § 3: `u/exception->map` (`common/util.clj:198`) no longer exists. `contact_sheet.clj:206-214` is now `:182-186`.
- § 1 "The gate today": `rig.clj:35` is now `:37`, and `effects.clj:36` is now `:37`. The atom list misses `calibration.clj:35` and `ilda_store.clj:27`. "triggers/ … its four files require nothing" is false (`bindings.clj:8`).
- § 4 phase 3: "After phases 1 and 2 and the deletion below: nothing" is false. Six sites remain (Findings). The `rig.clj:432` and `:565` comment fix is already done.
- § 8: "21 test files" is now 24. "`streaming_engine_test.clj` has 32 sites and `multi_engine_test.clj` 22" is now 28 and 21. The walk's sites are now `output_runtime_walk_test.clj:264`, `:274` and `:276`.
- § 10: "Merges after `performance-recording/build`; before R1 branches" is done or moot.

### Recommended next step
Phase 1 (05-ticks) is still the one to do. It is the widest rename, and 06 waits on it. Write its four pins against `show-time` at HEAD first. Before phase 3, refresh § 4's gate config for the six new sites: the `common.timing` require, the `input.store` and `input.events` requires, and the calibration and ILDA atoms.

## Plan 11: subs.clj, the split by domain, and the subscriptions that read too much
**Verdict:** partly done. P2 (the dead subscriptions) was built by the consolidation review and the deslop passes. P1 (the chrome pins) and P3 (the library reads) are open, and the split is still Future.

### Phases
| Phase | Verdict | Evidence (commit or file:line at e842569c) | What's left |
|---|---|---|---|
| P1 chrome pins | Open, *Read* | `test/laser_show/views/chrome_reads_test.clj` doesn't exist. Its inputs do: `toolbar/toolbar` `toolbar.clj:322`, `root/tab-bar` `root.clj:88`, `status-bar/status-bar` `views/status_bar.clj:223` (not `components/`), harness `mounted`, `each-render` and `unrelated` at `harness.clj:77`, `:82` and `:97`, and the subs `vibe-lint` :2368, `connection-status` :644, `low-fps-projectors` :598, `playing-cues` :405 and `vibes-tab-label` :2542 | All of it, as written |
| P2 23 dead subs | Done, *Read* and *Ran* | All 23 are gone from `subs.clj`, and so are the 3 trigger subs left to 05 QW5. `3c52f52c` (2026-12-08, consolidation D1 and 02 F6) deleted 14 subs and the four extractors (`preview-config`, `link-connected?`, `link-bpm`, `project-file`), renamed the test to `zone-groups-tab-counts-derived-refs-test` (`subs_test.clj:1744`), and dropped `zone-group-usage` from `manual-checks.md`. `5c82a39b` (deslop subs) and `e2627d0a` deleted the rest. *Ran* `clj -M:callgraph dead`: no `laser-show.subs` var is dead or test-only now | One step was skipped. The NEW pin `rig-test/output-key-covers-drivers-test` was never written: `3c52f52c` deleted `enabled-outputs-cover-drivers-test` with nothing to replace it, and `rig/output-key` (`rig.clj:171`) has no direct test (`grep output-key test` is empty). Its callers are `subs.clj:1701-1706` and `projector.clj:224` |
| P3 library reads (W10) | Open, *Read* | The per-show subscriptions remain: `show-ids` :215, `show-cue` :219, `show-zone-refs` :1234, `show-draw-refs` :1350, `show-ref-sets` :1360, `show-has-zone-patterns?` :1499. They are read by `zones-in-use` :1246, `ref-usage` :1364 and `zone-patterns-in-use?` :1503. The cache is still LRU 4,096, and Perform's working set is still 296 (`state/core.clj:54-67`) | All of it. 10-dead-state-subs:71 wanted the dead subs gone before P3, and they are |
| Future: the split | Future, still justified, *Read* | `subs.clj` has 2,763 lines, with 214 public and 77 private fns. 65 view namespaces call `subs/` 326 times through `fx/sub-ctx`, and 12 test or dev namespaces require it. `subs_test.clj` has 3,183 lines and 99 deftests. Since 2026-12-04, 58 commits touched `subs.clj` and 19 touched `subs_test.clj`. Of the 157 merges, none lists either file under `# Conflicts:`; `timeline/model.clj` (2) and `show_time.clj` (1) do | Nothing until decision 1's revisit point |

### Findings and items not tied to a phase
| Item | Verdict | Evidence | What's left |
|---|---|---|---|
| W1 and W2, the vibe lint | Open, as decided (kept) | `audience-rig-inputs` (`subs.clj:2077-2081`) still holds whole `:projectors`, `:virtual-projectors` and `:rig`; `lint-world` is at :2354 and `vibe-owned-chains` at :2339 | P1 pins the counts |
| W5–W9 (Leave rows) | Unchanged | `pattern-world` :1442, `show-rows` :2549, `show-timecode-problem` :2620, `first-chased-show` :2694 | none |
| Consolidation overlap | No contradiction | 02-events-state:183 leaves the cue/show pairs to tech-debt 11 W10, and :184 leaves the `dialog-open?` breadth to 11. The overview's § 2 row "tech-debt/11 P2 … 12 of 23 remain" is now stale, since P2 is done | none |

### Dependencies and blockers
| Depends on | Landed? | Evidence |
|---|---|---|
| none (header) | n/a | n/a |
| performance-recording q2, build, R1, P1, T1 (seam) | Landed | `31ba1f0d` is in HEAD. T1's audit cites `show-draw-refs` and `show-zone-refs`, which still exist, so P3's seam is unchanged |
| tech-debt/13 (the extractors) | Not needed now | P2's four extractors are already gone (`3c52f52c`) |
| UX plans on `ux-review/analysis` | Still unmerged (§ 7 of the overview) | n/a |

### Decisions
| Id | Still open? | Evidence of an answer |
|---|---|---|
| 11.1 split: Future | Open (no answer), though the data still backs ★ | none |
| 11.2 keep the two lint triggers | Open | none |
| 11.3 build P3 | Open | none |
| 11.4 delete `zone-group-usage` | Done in effect | `3c52f52c` deleted it and edited `manual-checks.md`, and it landed on master in `8045f8f9` ("consolidation: dead and test-only code deleted (D1) … all ★") |

### Stale in the plan
- Header and Start here: "P2 deletes 23 subscriptions (184 lines)" is done.
- § 1.2: the counts are now 2,763 lines, 214 public and 77 private fns (not 3,245, 231 and 76), 65 view namespaces and 326 calls (not 59 and 325), 12 test and dev namespaces (not 9), and `subs_test.clj` at 3,183 lines and 99 deftests (not 3,366 and 98).
- § 1.3: every `subs.clj` line has drifted. The W10 ones are now `show-zone-refs` :1234, `show-draw-refs` :1350, `show-has-zone-patterns?` :1499, `zones-in-use` :1246, `zone-patterns-in-use?` :1503, `zone-map-pads-shown?` :1520, `ref-usage` :1364, `show-ids` :215 and `show-cue` :219. The dead-subs bullet list is gone. Also, `status_bar.clj` is at `views/status_bar.clj`, and `toolbar` is at `:322`.
- § 4 P2, § 8 P2 and decision 4: done (the pin excepted). § 10's tech-debt/13 row about the extractors is done.

### Recommended next step
Build P1, the chrome pins: tests only, S, and nothing else touches those files. Then P3. Also add the `rig/output-key` pin that P2 skipped. Strike P2 from the plan as done (`3c52f52c`, `5c82a39b`, `e2627d0a`).
