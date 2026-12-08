# 07 · Tests B: consolidation review

**Verified:** the larger findings were re-checked at 998732ea in verify-e.md; corrected numbers and verdicts are there and in 00-overview.md § 1.

**Status:** Review (2026-12-07)   **Last verified against:** `998732ea`
**Scope:** `test/laser_show/{animation,timeline,backend,routing,state,vibes,views,services,input,output,idn,rekordbox,perf,common,css,djlink,triggers}/**`, `test/integration/**`, `test-resources/**` (about 50,000 lines in 230 files). Read only. Paths below are under `test/laser_show/` unless they start with `test/`, `test-resources/` or `plans/`.

**How:** *Read* throughout. *Ran* (outside the repo, `/tmp/r07/`) three throwaway scripts over the scope: same-named `defn`s across namespaces, deftests whose bodies have the same shape once literals (and then symbols) are masked, and six-line windows that repeat. Also `rg` for every test-resources file's readers and for each public test var's callers. No test, kondo or suite run: every finding is a test-only refactor that the named namespaces pin.

## 1. Summary

The deslop pass (`plans/2026-12-07-repo-deslop/06-tests.md`, built in `as-built-tests.md`) and the proposed `plans/2026-12-04-tech-debt/09-test-suite.md` already own most of the copied helpers: polls, `run`/`handle`, temp dirs, allocation counts, `with-fake-dac`. What's left in this scope is test *harness* code nobody listed: the seeded walks' `replay` and `take-step` loops (5 copies), "call f on an interrupted thread" (5), the walks' own event runners and their effect-key test (3), the scorecard's tick harness (5), a backend fake-DAC kit split between two files, and the hand-built starter state that `test-support.vibe-starter/state` already makes (12 sites here, 15 more in 06's area). There are also three table candidates: `modulation_test`'s waveform samples, `persistent_test`'s session-reset tests and its save/open round trips. The biggest item is an owner decision: the non-safety "as-before" pins (about 650 lines) keep frozen copies of code from refactors that have merged. **Total: about 1,230 test lines, 0 src lines.** Without the as-before decision it's about 580.

## 2. Findings

Ranked by lines saved × confidence. "09" means `plans/2026-12-04-tech-debt/09-test-suite.md` (Proposed, nothing built).

### F1. Retire the non-safety "as-before" pins once their refactor has merged
**Worth exploring · ~650 test lines · effort S · risk medium (bit-exactness coverage, owner decision)**

Four files keep verbatim copies of old code and compare today's code with them on seeded inputs. They were the "red first" pins of frame-copying phases 2 and 4 and of encode-garbage. Those phases have merged (`plans/2026-12-04-frame-copying/00-overview.md` header: phases 2–4 merged `6cc63379`, phase 5 `a3c8a8c8`).
- `idn/encode_as_before_test.clj` (256 lines, all of it): the encoder as of `309ba9f1`.
- `output/sample_format_as_before_test.clj` (74 lines, all of it): the old clamp against `t/clamp-coord`/`t/clamp-unit`.
- `animation/effects_pin_test.clj:207-459` (~250 lines): `p2-*-as-before` copies of the point makers, the colour conversions and the per-point compilers, and their three deftests (`point-makers-as-before-test` :391, `colours-as-before-test` :407, `compiled-modulators-as-before-test` :426). The golden half (`:42-200`, `effects-as-recorded-test` against `effects_pin.edn`) stays.
- `animation/fit_guard_test.clj:348-425` (~75 lines): `lit-as-before?`, `mask-as-before`, `thinned-as-before` and `thin-takes-out-the-points-it-did-test`.

**What still pins the behaviour if they go:** the encoder is pinned by `idn/reference_test.clj` (the oracle), `idn/wire_property_test.clj` (every config, round trip through idn-mock's decoder, monotonic, within one step), `idn/output_config_test.clj` and `backend/idn_stream_test.clj`. The clamps are pinned by `output/sample_format_test.clj`. The effects are pinned by `effects-as-recorded-test` (golden hashes in steps of 1/65536), `animation/effects_test.clj` and `animation/registry_property_test.clj`. `thin` is pinned by `fit_guard_test`'s `guard-invariants-test` and its examples.
**What is lost:** the as-before pins compare bit for bit (`-0.0`, the boxed class, the exact exception). The goldens round to 1/65536. **Owner decision:** do as-before pins stay for good, or go once their refactor has merged? Frame-copying phase 6 (primitive points, Future) would rewrite the same functions again. If the owner expects that, keep `effects_pin_test`'s copies until phase 6 lands and drop only the encode and sample-format pins (330 lines).
**Never:** `animation/safety_as_before.clj`, `animation/safety_as_before_test.clj` and `idn/frame_rules_as_before_test.clj` are on the safety list and stay.
*Read.*

### F2. `modulation_test`: the waveform and per-point samples as one table
**Strong · ~115 test lines · effort S · risk low**

About 20 deftests each build `bpm 120`, `ms-per-beat (/ 60000 bpm)` and one `config`, then repeat `(is (approx= want (mod/resolve-param config (make-…-context (* k ms-per-beat) bpm)) tol))` with only the literals changing. There are 27 `ms-per-beat` lets and 30 such `is` lines.
- Sampled in time: `sine-mod-period-test` :65, `sine-mod-phase-offset-test`, `square-mod-values-test` :93, `square-mod-duty-cycle-test` :103, `sawtooth-mod-ramp-test`, `sine/triangle/sawtooth/square-once-mode-test` :318-360, `loop-mode-default-test`, `once-mode-with-different-periods-test`, `once-periods-test`, `once-periods-partial-test`, `once-periods-sine-test`.
- Sampled in space: `position-x-mod-test` :257, `position-y-mod-test` :266, `position-radial-mod-test`, `point-index-mod-test`, `angle-mod-test`, `per-point-modulator-without-context-test`.
- Ranges: `sine-mod-range-test`, `triangle-mod-range-test` :113, `random-mod-range-test` :174 (the same shape).

→ Two deftests over tables of `[label config [[beats want tol] …]]` and `[label config [[x y idx n want tol] …]]`, plus one range table. Keep the `testing` labels as the table's first column.
Also: `make-once-mode-context` (:313) is `(make-test-context (- t trigger-time) bpm)`, and all 39 calls pass `trigger-time 0`. Delete it and the `trigger-time` lets. `approx=`, `make-test-context` and `make-point-context` (:15-32) are public with docstrings and have no caller outside the file: make them private and drop the docstrings (AGENTS.md: private vars get none).
Pinned by: the file itself (same assertions, now as rows). *Read*; *Ran* the shape script (it groups :318/:339, :93/:103, :257/:266 and :113/:174).

### F3. The seeded walks' `replay` and `take-step` loops → `test-support.walk`
**Strong · ~45 test lines (about 30 in scope) · effort S · risk low**

`walk.clj` shares seeds, ids and the shrinker, but every walk still writes the same two harness functions:
- `take-step` (try `step!`, and on a throw give `[world [problem]]`): `state/history_walk_test.clj:350`, `timeline/transport_walk_test.clj:380` (the same 5 lines), `vibes/engine_fuzz_test.clj:832` (with `dt`), and `events/trigger_walk_test.clj:706` `c-take-step` (06's area).
- `replay` (loop over the steps from a new world, stop at the first problem, give `{:step i :problems …}`): `history_walk_test.clj:356` and `transport_walk_test.clj:386` (the same 9 lines), `engine_fuzz_test.clj:854` and `trigger_walk_test.clj:742` (the same 9 lines, with `:dt` and `remove nil?`), and `timeline/takes_walk_test.clj:367` (the same loop over `model/apply-op`).

→ `walk/replay [new-world take-step steps]` (take-step `(fn [world step] [world' problems])`; nil problems removed) and `walk/guarded [step!]`, which turns a throw into a problem. Each walk keeps only its `step!` and its world. Pinned by each walk's default-seed deftest and `test_support/walk_test.clj`. *Read*; *Ran* the window script (it finds `history_walk:356`/`transport_walk:386`, 11 lines).

### F4. "Call f on an interrupted thread": 5 copies → one helper
**Strong · ~45 test lines · effort S · risk low**

Each copy starts a thread, interrupts it, runs `f`, delivers `{:value|:thrown … :interrupted? (Thread/interrupted)}`, derefs with 5000 ms and `::timed-out`, and is followed by the same three `is` forms (not timed out, nothing thrown, interrupt kept).
- `services/show_clock_test.clj:126`, `input/djlink_test.clj:125` and `input/link_test.clj:514`: the same 10-line `input-clock-on-interrupted-thread`. The name is copied too: djlink and link aren't the input clock.
- Inline: `input/gamepad_test.clj:218-228` and `input/devices_test.clj:386-396`.

→ NEW `test-support.threads/on-interrupted-thread [f]`, or put it in 09's proposed `test-support.wait`. Optionally add `released-on-interrupt? [r]` for the three-`is` tail. Pinned by `stop-on-an-interrupted-thread-still-stops-test`, `release-on-an-interrupted-thread-still-shuts-down-test`, `release-on-an-interrupted-thread-still-closes-everything-test`, gamepad's and devices' release tests. tech-debt/08 owns `input/*` tests' sleeps (not these lines). *Read*; *Ran* the window script (9 lines × 3).

### F5. The scorecard's tick harness, 5 copies
**Strong · ~60 test lines · effort S–M · risk low (needs the scorecard unchanged)**

`perf/scorecard_test.clj` `tick` :153, `tick-show` :209, `tick-replay` :256, `tick-recording` :281 and `tick-capture` :330 each do the same work around a different initial state: `state/init-state!`, `show-time/reset-runtime!`, `output-errors/clear!` (and `store/clear-continuous-values!`), `try` a play event, `with-redefs [events/dispatch! (fn [_])]`, `(bytes-per-call (fn [i] (show-clock/tick! (* i tick-ns))))`, one more tick for the frames, `{:bytes :floor :points :errors}`, and then the same `finally` reset.
→ One `measure-ticks [state {:keys [start! per-tick extra]}]` that owns the set-up, the `finally` and the common keys. Each case passes its state, its start event and its extra keys. **Evidence:** the measured closure must stay the same call. The integrator runs `clj -M:<platform>:test scorecard` before and after, and the numbers must not move (AGENTS.md, speed claims). *Read*; *Ran* the window script (it finds :214/:263/:338).

### F6. The walks' event runners and their effect-key test → 09's `pipeline/run-event` (sites 09 misses)
**Strong once 09 P1 lands · ~45 test lines · effort S · risk low**

09 §1.3 lists the `run` copies in `events/` handler tests only. The walks have their own:
- `timeline/transport_walk_test.clj:105` and `vibes/engine_fuzz_test.clj:107` are the same 2-arity `run` that follows `:dispatch` and `:show-clock/read` with a runtime. Transport's checks effect keys and engine-fuzz's doesn't.
- `state/history_walk_test.clj:48` follows `:dispatch` and `:dispatch-n` and checks effect keys.
- `timeline/recording_test.clj:51` `a-run` and `timeline/recording_spans_test.clj:43` `sp-run` are the same 6 lines (`:dispatch` only).
- `every-effect-key-is-registered-test` is the same 9 lines at `transport_walk_test.clj:119` and `history_walk_test.clj:81`, with a third at `events/trigger_walk_test.clj:785` (06's area). Each tests the runner's own check, not the app.

→ Give 09's `pipeline/run-event` an optional runtime arity that answers `:show-clock/read` as these do. Test the effect-key refusal once, in 09's `pipeline-test/run-event-refuses-an-unregistered-effect-test`, and delete the three walk copies. Engine-fuzz then gets the check too, which tightens it. `recording_walk_test.clj:112` `w-run` also captures problems, so it stays. Pinned by each walk's default seeds. *Read*; *Ran* the window script.

### F7. A backend fake-DAC kit shared by the lifecycle test and the output walk
**Worth exploring · ~50 test lines · effort S · risk low · after tech-debt/06 P0**

`backend/output_lifecycle_test.clj` and `backend/output_runtime_walk_test.clj` copy each other's helpers:
- `closed-ports`: `output_lifecycle_test.clj:93` and `output_runtime_walk_test.clj:452`, the same 11 lines. `engine_wire_test.clj:63` `close-pair?` is the same check on one pair.
- `live-objects`: `output_lifecycle_test.clj:116` and `output_runtime_walk_test.clj:549`, the same 6 lines.
- `interrupted-drain!` `output_lifecycle_test.clj:663` and `drain-on-a-thread!` `output_runtime_walk_test.clj:342`: the same 20 lines, except for the sleep (50 vs 10 ms), the join and the names.
- `local-port`: `streaming_engine_test.clj:241` and `output_runtime_walk_test.clj:471`, nearly the same.

→ NEW `test/laser_show/backend/fake_dac_support.clj` (or `test-support.fake-dac`) with `closed-ports`, `close-pair?`, `live-objects`, `drain-on-a-thread!`. The deslop survey left `with-fake-dac` to tech-debt/06, which pins these files as its seam (`06-streaming-loop.md:277`). Land this inside or after 06 P0. Pinned by `output-runtime-walk-test` (default seeds), `output-lifecycle-test`, `engine-wire-test`. *Read*; *Ran* the window script.

### F8. Use `vibe-starter/state` where the same three lines are written by hand
**Strong · ~24 test lines in scope (~54 repo-wide) · effort S · risk none**

`test-support.vibe-starter/state` is `(-> (domains/build-initial-state) (starter/apply-starter-cue-chains) (starter/apply-starter-vibes))`, and 12 sites in scope write those three lines out:
- `services/show_clock_test.clj:890`, `:1032`, `:1445`
- `services/show_clock_replay_test.clj:428`
- `timeline/recording_test.clj:36`, `timeline/recording_spans_test.clj:53`, `timeline/recording_walk_test.clj:72`
- `state/history_walk_test.clj:57`, `state/persistent_test.clj:457` (it's named `with-starter-vibes` there: delete it and call `vibe-starter/state`)
- `views/components/vibe_pads_test.clj:17`, `views/whole_map_reads_test.clj:31`
- `animation/show_time_test.clj:461`

**For 08:** `subs_test.clj:414`, `:2342`, `:2496`, `:2520`; `events/show_lock_test.clj:22`, `events/recording_handlers_test.clj:18`, `events/handlers/vibes_test.clj:15`, `events/trigger_walk_test.clj:161`, `events/handlers/grid_trigger_test.clj:196`, `events/handlers/input_mapper_test.clj:81`, `:215`, `:262`, `events/handlers/triggers_test.clj:390`, `:460`; `ui_test/rig_report_test.clj:35`.
Pinned by each file's own tests. *Read* (`rg -U`).

### F9. `persistent_test`: the session-reset tests as one table, and one save/open round trip
**Worth exploring (table) / Strong (round trip) · ~75 test lines · effort S · risk low**

- **Round trip:** the file already has `save!` and `open` (:72-80). Eight sites still write `(persistent/write-project! test-project-file (persistent/project-files saved))` and then `(persistent/apply-loaded-project (domains/build-initial-state) (persistent/read-project test-project-file) test-project-file)` by hand: :226-229, :302-305, :314-317, :347-349, :373-376, :465-468, :513-516, :531-534. → `(round-trip saved)` built on `save!` and `open`, about 3 lines saved each.
- **Session reset:** seven deftests each make a busy state, run it through New (`new-project-state`) and Open (`apply-loaded-project busy (project-files busy) "x.zip"`), and compare a path with the initial state's: `session-reset-keeps-show-search-test` :435, `session-reset-clears-vibe-runtime-test` :486, `…-clears-the-vibes-tab-selection-test` :549, `…-ends-learning-test` :559, `open-and-new-stop-the-test-pattern-test` :575, `…-clears-the-pending-switch-test` :792, `…-clears-pads-and-pause-test` :884. → One table `[label busy-fn [[path expected] …]]`, run through both New and Open. Keep show-search's "survives" rows and learning's "not saved" check as their own rows or asserts.
Pinned by the same assertions. *Read*.

### F10. The recording tests' world, 3 copies
**Worth exploring · ~30 test lines · effort S · risk low**

`timeline/recording_test.clj:34` `a-fresh-world`, `timeline/recording_spans_test.clj:51` `sp-world` (which is a split-off of recording_test; hence the `sp-` prefix) and `timeline/recording_walk_test.clj:71` `w-world` share 9 of their lines: starter cues and vibes, bpm 120, `hit-taps-tempo?`, the Pad and Wash cells, the zone targets and the two vibe beds. After that each adds its own shows and arming. → A shared `recording-world [overrides]` in a small test ns beside them (e.g. NEW `test/laser_show/timeline/recording_fixtures.clj`), built on F8's `vibe-starter/state`. The `run` half is F6. Pinned by the three namespaces (the walk at its default seeds). *Read*.

### F11. Small tables and one-off duplicates
**Strong (each tiny) · ~35 test lines · effort S · risk none**

- `backend/multi_engine_test.clj:58`, `:68`, `:78`: nil, blank and whitespace host are three 9-line copies → `doseq [host [nil "" "   "]]`.
- `idn/output_config_test.clj:29`/`:35` (colour at 16 and 8 bits) and the xy pair above them → `[bits max]` rows.
- `animation/colors_test.clj:66`/`:77`: two round-trip tests with the same body → a `[label to from domain]` table.
- `input/router_test.clj:147`/`:155` (`on-note-test`, `on-control-test`): the same shape.
- `animation/effects_test.clj:55` `point-y` has no caller (`rg -c` finds only its def).
*Read*; *Ran* the shape script.

### F12. One `close?` with a tolerance, now that `test-support.timeline-close` exists
**Worth exploring · ~20 test lines · effort S · risk none**

09 §1.3 kept `close?`/`near?` unshared ("tolerances 1e-9 to 2.0"), but `test-support.timeline-close/close?` (1e-9) arrived after 09 was verified (`16b891cd`, 2026-12-07). Six private copies are that same function: `animation/effects/shape_test.clj:12`, `animation/effects/points_test.clj:51`, `input/link_test.clj:377`, `animation/effects_test.clj:534` `close-to?`, `animation/time_test.clj:6` `near?`, and `animation/pulses_test.clj:16`, which already has a 3-arity tolerance. Others differ only in tolerance and a `number?` guard: 1e-6 at `fit_guard_test.clj:41`, `backend/multi_engine_test.clj:847`, `services/show_clock_replay_test.clj:485`, `animation/show_time_test.clj:74`; 1e-3 at `timeline/playback_test.clj:172`, `services/cdj_follow_test.clj:73`. → Rename `timeline-close` to `test-support.numbers` with `(close? a b)` and `(close? a b tol)`, keeping pulses' `number?` guard so a nil fails instead of throwing. Leave `replay_test.clj:33` (it recurses into maps), `takes_walk_test.clj:136` (nil → 0) and `show_clock_test.clj:886` (relative) alone. *Read*.

### F13. Golden-file writers and readers, 4 copies
**Speculative · ~20 test lines · effort S · risk none**

`routing/legacy_shows_test.clj:185` `record-golden!`, `timeline/takes_pin_test.clj:50` `record-golden!`, `animation/effects_pin_test.clj:157` `p2-record-golden!` and `routing/zone_shows_test.clj:121` `record-fixtures!` each do `with-open` writer, `binding [*out* w *print-namespace-maps* false]`, `println` header lines and `pprint`. Each also reads the file back with `(edn/read-string (slurp (io/resource …)))`. → `test-support.golden/write! [path header-lines data]` and `golden/read [resource]`. These run by hand once per change, so only the readers run in CI. *Read*.

### F14. View-test desc finders
**Worth exploring · ~12 test lines · effort S · risk none**

- A desc tree's map by `:id`: `views/components/osc_settings_test.clj:15` and `link_settings_test.clj:15` (`node`), and `visual_editors/timeline/inspector_test.clj:22` (`field`). `views/harness.clj:204` has `descs-in` → add `harness/desc-by-id`.
- `selected` (`assoc-in [:list-ui id :selected-ids]`) ×3: `views/published_effects_test.clj:70`, `views/child_context_retention_test.clj:109`, `views/chain_editor_subscriptions_test.clj:68`.
- `views/published_effects_test.clj:34` `nodes` is not a copy: it also walks ScrollPane content, SplitPane items and Labeled graphics, which `harness/nodes` (:209) doesn't. It stays (see Rejected).
*Read*.

### F15. Public test helpers with docstrings that only their own file calls
**Speculative · ~20 test lines · effort S · risk none**

No caller outside their file (`rg -l`): `modulation_test.clj:15-32` (F2), `backend/idn_stream_test.clj:9-18` (`get-byte`, `get-short`, `get-int`), `input/router_test.clj:7` `reset-router-fixture`, `input/store_test.clj:7` `reset-store-fixture`, `state/persistent_test.clj:33` `cleanup-test-files`, `routing/zone_routing_integration_test.clj:129` `make-timing-ctx`, `services/reproduction_test.clj:8` `validate-point`, and `setup-test-state` at `backend/multi_engine_test.clj:26`, `services/frame_service_test.clj:27` and `routing/zone_routing_integration_test.clj:113`. Making them `defn-` and dropping their docstrings (AGENTS.md: no docstring on a private var) saves the docstring lines. `effects_pin_test.clj:119` `p2-case-digests` and `:157` `p2-record-golden!` stay public: they are run from the REPL. *Ran* the `rg` loop.

## 3. Proposed work

**Quick wins (S, no dependencies)**
1. F8: `vibe-starter/state` at the 12 sites. Test: each namespace with `-n`.
2. F2: the `modulation_test` tables, delete `make-once-mode-context`, make the helpers private. Test: `-n laser-show.animation.modulation-test`; the assertion count should match before and after.
3. F11 and F14. Test: `multi-engine-test`, `output-config-test`, `colors-test`, `router-test`, `effects-test`, the three view namespaces.
4. F4: `test-support.threads/on-interrupted-thread` and its five callers. Test: `show-clock-test`, `djlink-test`, `link-test`, `gamepad-test`, `devices-test`.

**Medium (S–M)**
5. F3: `walk/replay` and `walk/guarded`, then history, transport, engine-fuzz and takes walks (trigger-walk with 06's agreement). Test: each walk's default seeds and `walk-test`. No 200-seed sweep needed: the steps and checks don't change.
6. F9: `round-trip` and the session-reset table. Test: `-n laser-show.state.persistent-test`.
7. F10 after F8, and F6 after 09 P1. Test: the recording namespaces and the walks.
8. F12 and F15 (renames and privatizing). Test: the touched namespaces and `laser-show.comments-test`.
9. F5: the scorecard harness. The integrator runs the scorecard before and after (alone on the machine), and nothing in `test-resources/`'s baselines moves.

**Larger / owner decision**
10. F1: the owner answers "do as-before pins stay after their refactor merges?" If they go, delete the four files or sections and name in the commit the pins listed under F1. The safety-listed as-before files stay.
11. F7: inside or after tech-debt/06 P0.
12. F13: only if another golden pin gets added.

## 4. Order and dependencies on other areas

- **06 tests A:** F3 and F6 touch `events/trigger_walk_test.clj` (its `c-take-step`, `c-replay` and effect-key test). F8's events sites are 06's. Agree on one `walk/replay` signature first.
- **08 cross-cutting:** F8's 15 sites outside my scope (listed there); F4's helper could live beside 09's `test-support.wait`; F12's `test-support.numbers` would also serve `ui_test/projectors_layout_test.clj:168` and `ui_test/timeline_editor_test.clj:524` (`near?`, tolerances 2.0 and 1.0).
- **tech-debt/09** (P1 first): F6 extends its `pipeline/run-event`. Its bounded polls (§1.3) cover `backend/output_thumbnail_test.clj:58`, `backend/streaming_engine_test.clj:177`, `output/addons_test.clj:86`, `input/devices_test.clj:54`, `input/djlink_test.clj:24` and `input/link_test.clj:119`. Two notes for 09: `output/lsps_receiver.clj:122` `wait-for!` and `addons_test.clj:86` are the same code as idn-mock's `dac/wait-for!` (`idn_mock/receiver.clj:222`), and every test alias puts idn-mock on the classpath. 09's helper should replace all three.
- **tech-debt/06:** F7 and `with-fake-dac` (`engine_wire_test.clj:24`, `output_lifecycle_test.clj:36`).
- **tech-debt/07** (decision 07.3) deletes `test/integration/idn_hello_test.clj` (29 lines) and `:test-integration`. Still Proposed; not counted here.
- **05 output/tooling:** F1's encode and sample-format pins sit beside `src/laser_show/idn/` and `output/`. Nothing in src changes.

## 5. Rejected

- **`random-frame` ×7, `lit` ×7, `dark` ×4, `lit-circle` ×3:** each is shaped for its property: ranges, the dark share, a list or a vector, and `java.util.Random` vs `SplittableRandom`. Two are in safety files (`safety_test.clj:102`, `idn/frame_rules_test.clj:23`). `lit` means a point, a filter or a step's refs. The deslop and 09 reached the same verdict.
- **`finite-point?` at `idn/frame_rules_test.clj:34` and in `animation/safety_as_before*.clj`:** safety files; the copies stay (deslop 06-tests §6).
- **`p4-pick`, `p4-paths` ×3** (`encode_as_before_test`, `frame_rules_as_before_test`, `sample_format_as_before_test`): `p4-paths` is a different function in each. `p4-pick` is one line, and two of its three files are F1's or safety's.
- **Every test-resources file is read:** `rg` finds a reader for each recorded show, rekordbox fixture, add-on fixture (the `udp` jar from `ui_test/addons_settings_test.clj:263` and `projector_drivers_test.clj:221`), baseline and IDN reference capture. `LICENSE-pyrekordbox` and the READMEs are documents. Nothing to delete. `idn-reference/` is an oracle anyway.
- **`setup-test-state`/fixtures that only `init-state!`:** 49 `use-fixtures` in scope, with no repeated body beyond one line. A shared fixture would save nothing.
- **Splitting `show_time_test` (1,767 lines) or `show_clock_test` (1,473):** 09 and tech-debt/05 own that, and a split doesn't save lines.
- **`input/djlink_fixtures.clj` and `input/fixtures.clj`:** already shared, and each serves several namespaces.
- **`legacy_shows_test.clj:98` `digest` vs `effects_pin_test.clj:105` `p2-frame-digest`:** p2's step keeps NaN, ±Inf and −0 apart, and the goldens on disk depend on each.
- **`with-fake-dac` ×2 in scope:** tech-debt/06's seam (deslop 06-tests §2).
- **`zone_maps_test.clj:159` vs `vibes/library_test.clj:692` (the same shape once symbols are masked):** they test different things.
- **`scorecard_test`'s `bytes-per-call`:** it reads the file's own `warm-up` and `measured` (deslop as-built). It stays.
- **`views/published_effects_test.clj:34` `nodes`:** it walks ScrollPane, SplitPane and Labeled children, which `harness/nodes` skips. It's a different function.
