# 07 · Tests: domain and devices (halve review)

**Status:** Review (2026-12-12)   **Last verified against:** 5ef3d8be
**Depends on:** halve-review/04 (Q04-1…Q04-12), halve-review/05 (Q05-1…Q05-11), halve-review/06 (shared `test_support/` helpers)   **Supersedes:** none   **Related findings:** consolidation-review 07 F1–F15 (`plans/2026-12-07-consolidation-review/07-tests-b.md`), shrink-review Phase 3 (`git show cd9ee11f:plans/2026-12-09-shrink-review/00-overview.md`)

Paths are under `test/laser_show/` unless they start with `test-resources/`, `src/` or `plans/`. Line counts are non-blank lines (`grep -cv '^\s*$'`).

## Start here

- **Scope:** `{animation,routing,timeline,vibes,triggers,djlink,backend,services,input,output,idn,dmx,rekordbox,perf,common,profiling}/**` (43,867 lines in 230 files, `.clj` plus the fixture `.edn` beside them) and `test-resources/**/*.edn` (2,807). **Today: 46,674. Half: 23,337.**
- **The honest size.** These tests are already tight. A shape scan of all 1,792 deftests (literals and symbols masked, *Ran* `/tmp/r07h-shape2.clj`) finds only 14 groups of same-shaped tests, 276 lines beyond the first of each. Without feature cuts this slice shrinks by about **4,300 lines (9 %)** with no decision, **~5,600 (12 %)** with the docstring cap, and **~7,000 (15 %)** if the unverified layer pilot (Q07-4) pays off. **Three-quarters of the no-decision saving is one change: write the two big goldens one row per line (−3,207).**
- **Half needs feature cuts.** The ★ set of slices 04 and 05 takes about **10,500** more lines out of this slice gross (Q04-2 recording alone is ~7,700), **~8,200** net of what Phase A already took; with the rest of this file that is **~14,600 (31 %)**. Half (≥23,337) takes also the cuts those slices star *keep*: full vibe mode (Q04-4 a), full zone patterns (Q04-5 a), CDJ follow + rekordbox (Q05-2 a), Link, add-ons, thumbnails, LTC/MIDI clock, DMX, ILDA export (§ 4: ~24,200, 52 %). Or the whole timeline (Q04-12 a) with full zone patterns, Link, add-ons and thumbnails (~23,400, 50 %).
- **Next is** the owner's answers to Q07-1…Q07-5 (§ 5) and to slices 04/05's K4 list, then § 3's Phase A, which needs none.

### Totals by kind (this slice; src belongs to slices 04/05)

| Kind | Test lines | Src | Items |
|---|---|---|---|
| K1 delete what nothing needs | ~0 firm (the unwired DMX codecs, 733, are Q05-3: In-progress plan) | 0 | § 2 K1 |
| K2 same behaviour, less code | **−3,207** goldens + **−300** shared helpers; optional −650 fixture shows at a wider margin, −713 test ns docstrings (Q07-5) | 0 | K2-1…K2-4 |
| K3 fewer tests, same guarantees | **−550** refactor pins (Q07-1) + **−200** tables + −220 lifecycle examples the walk covers (*needs evidence*) + −1,000…1,500 layer pilot (Q07-4, *unverified*) | 0 | K3-1…K3-5 |
| K4 feature cuts (owner) | ★ set of 04/05: **~−8,200** net (−10,500 gross); to reach half: **~−17,800** net (±20 %) | (04/05) | § 4 |

## 1. How the numbers were found

- Per-file counts, deftest counts, and per-deftest counts by keyword (`/tmp/r07h-dt.clj`: sums the non-blank lines of every deftest whose body matches a regex; used for the parts of mixed files a feature owns; it over-counts words like "take", so those rows were read and trimmed by hand). *Ran.*
- `clj -M:callgraph dead` (190 rows) for test-only src. *Ran.*
- `clj -M:test-pyramid tests --times <CI run 49069300438>`: 403 machinery rows in this slice, most in `services/show_clock_test.clj` (58), `backend/multi_engine_test.clj` (39), `output/addons_test.clj` (28), `services/show_clock_replay_test.clj` (27). Seconds, not lines, so it ranks Q07-4's pilot, not the saving. *Ran.*
- Docstrings in scope (`/tmp/r07h-doc.clj`): 820 ns-docstring lines (713 beyond each first line, 57 namespaces over 3 lines) and 262 var-docstring lines. *Ran.*
- The consolidation review's 07 items were re-checked at HEAD (§ 2, "Carried over").

## 2. Findings

### K2: same behaviour, less code

**K2-1. The two big goldens are pprinted maps: write them one row per line** (High, no decision, −3,207)
- `test-resources/recorded-shows/replay-golden.edn`: 2,236 lines for 65 rows (`timeline/replay_test.clj:473-484`, `golden-rows` and `replay-golden-test`, which writes it with `pprint/pprint`). One `prn` per row: ~66 lines, **−2,170**.
- `routing/rig_shows/golden.edn`: 1,167 lines for 126 `[show cue beat]` entries (6 shows, 42 cues), written by `record-golden!` (`routing/rig_shows_test.clj:54-64`, `pprint`). One line per entry (`[show cue beat {:lasers … :preview …}]`, sorted): ~130 lines, **−1,037**.
- Same guarantee: the test compares the same data; a diff names the same row. The reader becomes `(into {} …)` over the rows (+3 lines each). AGENTS.md lets a golden change form when the change means to; this changes no value.
- Moot for `replay-golden.edn` if Q04-2 (a) deletes recording.

**K2-2. The fixture shows at a wider pprint margin** (Low, metric-only, −~650)
- `routing/rig_shows/{destination,item-zones,preview,selectors,starter,timeline}.edn` (1,474 lines, ~37 KB) and `test-resources/recorded-shows/{recorded-show,replay-show}.edn` (266). They're inputs, read by `test-support.rig-shows` and `persistent_test`; written by pprint at 72 columns. At 120 columns about half the lines go. Honest note: this only moves the count; take it only if the owner counts lines that way.

**K2-3. Copied test harness, still open from consolidation 07** (Medium, −~300; each is test-only, pinned by its own namespaces)

| Item | Still open at HEAD? | Sites | Saves |
|---|---|---|---|
| F3 walk `take-step`/`replay` → `test-support.walk` | open | `dmx/edges_fuzz_test.clj:84,104`, `vibes/engine_fuzz_test.clj:832,854`, `timeline/transport_walk_test.clj:379`, `timeline/takes_walk_test.clj:404` (+ `state/history_walk_test.clj:346,352`, slice 06) | ~40 |
| F4 "call f on an interrupted thread" | open (5 copies) | `services/show_clock_test.clj:132`, `input/djlink_test.clj:125`, `input/link_test.clj:479`, inline `input/gamepad_test.clj:223`, `input/devices_test.clj:399` | ~45 |
| F5 scorecard tick harness (*needs* the scorecard unchanged) | open | `perf/scorecard_test.clj` `tick`, `tick-show`, `replay-show` :265, `tick-recording`, `tick-capture` | ~60 |
| F7 backend fake-DAC kit | partly (`test-support.fake-dac` exists; `live-objects` still twice) | `backend/output_lifecycle_test.clj:99` / `output_runtime_walk_test.clj:552`; `interrupted-drain!` :628 / `drain-on-a-thread!` :357; `local-port` `streaming_engine_test.clj:233` / walk :474 | ~40 |
| F8 `vibe-starter/state` by hand | open (10 sites in scope) | `rg apply-starter-vibes` | ~20 |
| F10 recording worlds ×3 | open | `timeline/recording_test.clj`, `recording_spans_test.clj`, `recording_walk_test.clj` | ~30 (moot under Q04-2 a) |
| F12 `close?`/`near?` copies | open (19 files in scope define one) | → `test-support.timeline-close` with a tolerance arity | ~25 |
| F13, F15 golden writers, public helpers with docstrings | open | as listed there | ~40 |

**K2-4. Test namespace docstrings** (Low, −713, Q07-5): 57 namespaces carry a docstring over 3 lines (`backend/output_runtime_walk_test.clj` 67, `perf/scorecard_test.clj` 61, `timeline/transport_walk_test.clj` 38, `timeline/takes_walk_test.clj` 34, `vibes/engine_fuzz_test.clj` 28 …). They retell the plan the test pins. Slices 04 (Q04-1) and 05 (Q05-1) propose a cap for src; the same cap here saves 713.

### K3: fewer tests, same guarantees

**K3-1. Refactor pins whose refactor has merged** (Medium, −~550, Q07-1)
- `animation/effects_pin_test.clj:211-459`: the `p2-*-as-before` copies and `point-makers-as-before-test` :405, `colours-as-before-test` :421, `compiled-modulators-as-before-test` :440 (~230). Consolidation Q1 deleted the encode and sample-format pins (gone at HEAD) and kept these "until frame-copying phase 6", which is still Future (`plans/2026-12-04-frame-copying/00-overview.md:3`). Still pinned by `effects-as-recorded-test` :173 (hashes at 1/65536), `effects_test.clj`, `registry_property_test.clj`.
- `animation/fit_guard_test.clj:344-422`: `lit-as-before?`, `mask-as-before`, `thinned-as-before`, `thin-takes-out-the-points-it-did-test` :411 (~75). Still pinned by `guard-invariants-test` :305 and the examples above it.
- `timeline/takes_pin_test.clj` (64) + `timeline/pre_takes/{show,golden}.edn` (100): "a show with no takes plays as before takes existed". With no old shows to load (AGENTS.md § No Users Yet), what it pins is that a takes-free show renders as recorded, which `routing/rig_shows_test.clj:93` (the `timeline` fixture show) also does. −164.
- `timeline/model_test.clj:330-347`: `legacy-in-timeline-window?`, a frozen copy, and `active-at?-matches-legacy-window-test`; the rows become a 4-line table of `model/active-at?`. −~12.
- Lost: bit-for-bit equality with the old code (−0.0, the exact class); the goldens round to 1/65536.

**K3-2. Tables where the shape repeats** (Medium, −~200)
- `animation/modulation_test.clj` (consolidation F2, open: `make-once-mode-context` :302 still has 40 uses; `approx=` :15 and `make-test-context` :21 still public with docstrings): −~115.
- `backend/multi_engine_test.clj:59,68,77` (nil, blank, whitespace host; the shape scan groups them) and `backend/streaming_engine_test.clj:72,79`: one `doseq` each, −~35.
- `dmx/sacn_test.clj:154-180`: six one-field "discard" tests, the same shape: one table, −~20 (moot under Q05-3 a).
- `idn/output_config_test.clj` (xy/colour clamps, 8/16 bit), `animation/colors_test.clj` round trips, `animation/interpolation_test.clj` exp decay/grow, `animation/keyframes_test.clj` point-index/pos-x drivers: −~40.

**K3-3. Lifecycle examples the output walk already checks** (Medium, −~220, *needs evidence*)
- `backend/output_lifecycle_test.clj:114-228` (start, stop, two services, double start, stop during start, start during stop, quick enables, concurrent events) and `:586-692` (drain, drain during a sync, shutdown hook, interrupted drains, app stop). The walk (`backend/output_runtime_walk_test.clj`, ns docstring: Stream, Stop, enable/disable, drain on an interrupted thread, restart) checks the same settled invariants (registry exact, close pairs sent, nothing sent while off).
- Evidence first: break each property in src (e.g. skip the close pair in a drain, start twice) and confirm the walk at its default seeds fails; delete only the examples whose mutation the walk catches. The integrator's 200-seed sweep (AGENTS.md § Output lifecycle) still runs.

**K3-4. One layer per behaviour (pilot)** (Medium, −~1,000…1,500, *unverified*, Q07-4)
- The clock and engine tests re-check, through `show-clock/tick!` and real engines, values a pure fn computes and its own unit test pins: e.g. `services/show_clock_test.clj` `snapshot-carries-the-beat-and-the-stats-test`, `status-carries-the-midi-clock-test` (its second half calls `midi-clock/mirror-status` directly), `cue-warnings-reach-app-state-test`, `decimate-put-in-a-calibration-chain-moves-the-warning-test`, the zone-step tests `:1056-1161`; `services/frame_service_test.clj` (57 tests, 898 lines over a 620-line src); `backend/multi_engine_test.clj` (53 tests, 939 lines over 252).
- Rule for the pilot: keep one wiring test per seam (the value reaches the snapshot, the status reaches app state), move the rows to the pure fn's table, delete the rest. Pilot on `show_clock_test.clj` (1,413 lines, the most test-pyramid rows), measure, then roll out to `frame_service_test`, `show_clock_replay_test`, `multi_engine_test`, `streaming_engine_test`. **Not** the safety rows of `multi_engine_test` (`safety-runs-after-projector-effects-test` :498 through `blackout-hides-the-test-pattern-test` :613, `a-test-pattern-without-a-brightness-is-dark-test` :813, `safety-edit-waits-for-the-next-tick-test` :895): safety stage.
- The estimate is 25–35 % of ~4,400 lines in those five files; nothing here measured it.

**K3-5. Walks and their example suites** (Low, not proposed)
- Every walk (`vibes/engine_fuzz_test.clj` 840, `backend/output_runtime_walk_test.clj` 667, `timeline/recording_walk_test.clj` 553, `takes_walk_test.clj` 415, `transport_walk_test.clj` 398, `dmx/edges_fuzz_test.clj` 116) sits beside an example suite. Read: the examples pin spec rows (`vibes/engine_test.clj`'s 47 tests each name one key behaviour) and the walks pin invariants; neither is a copy of the other. Kept; AGENTS.md requires the walks.

### K1: delete what nothing needs

- `callgraph dead` lists all of `src/laser_show/dmx/**` and `input/timecode_hub.clj:106-162` (Art-Net timecode) as test-only: 733 + ~30 test lines. Not K1: the protocols plan is In progress and the owner approved it on 2026-12-12 (`plans/2026-12-09-protocols/00-overview.md:3`); it's Q05-3.
- `services/rasterizer.clj` is test-only by callgraph but `test-support.contact-sheet` uses it (slice 05 § K1): keep `services/rasterizer_test.clj`.
- Test-only src vars whose tests would shrink with them (`compose/cue-plan`, `compose/build`, `compose/split-sides?` at `src/laser_show/routing/compose.clj:145-211`, 14 uses in `routing/compose_test.clj`; `offline-render/cue-ticks`; `ilda/encode` :366, 21 uses): slices 04/05 decide; the test side follows (~100).
- Nothing in `test-resources/` is unread (consolidation 07 § 5, re-checked: every `.edn` has a reader). `test-resources/rekordbox/expected-pdb.edn` comes from pyrekordbox: treat as an oracle.

### Not cuttable here
- `idn/reference_test.clj`, `idn/wire_property_test.clj` (decodes with idn-mock), `test-resources/idn-reference/`: outside oracles.
- `animation/safety_test.clj`, `idn/frame_rules_test.clj`, the safety rows of `multi_engine_test.clj`, and the safety as-before pins (`animation/safety_as_before.clj` 179, `animation/safety_as_before_test.clj` 437, `idn/frame_rules_as_before_test.clj` 163: 779 lines): safety stage; only Q07-2.

## 3. Proposed work

**Phase A: no decision (S–M, low risk)**
1. K2-1 goldens one row per line (two commits, each re-recording nothing: rewrite the file from the data it holds, then switch the reader and writer; the test must pass on the rewritten file before the writer changes). Tests: `-n laser-show.timeline.replay-test`, `-n laser-show.routing.rig-shows-test`. −3,207.
2. K3-2 tables and K2-3's open consolidation items, one lane per area (animation; backend; input; timeline), after slice 06 agrees the `test-support.walk` and `wait` signatures. −~500.

**Phase B: after Q07-1, Q07-5**
3. K3-1 refactor pins (−550). K2-4 docstrings with the src cap (−713).

**Phase C: needs evidence (M)**
4. K3-3 mutation check, then delete what the walk catches (−~220). The integrator runs the 200-seed output walk.
5. K3-4 pilot on `show_clock_test.clj` (Q07-4); report its measured saving before rolling out.

**Phase D: the K4 cuts' tests** go in the same branch as their src (slices 04/05): each deletes whole files first (§ 4's "whole files" column), then the named deftests in mixed files, then any fixture only it reads.

## 4. Feature cuts: what each takes from this slice

Owner questions are slices 04's and 05's; these are this slice's test lines for each, by whole file plus the deftests in mixed files (±20 %). Overlaps are noted; the totals subtract them.

| Q | Cut | Whole files (lines) | Parts of mixed files | In-slice test |
|---|---|---|---|---|
| Q04-2 a ★ | Performance recording, takes, replay | `timeline/recording_test` 1,134, `recording_spans_test` 638, `recording_walk_test` 553, `recording_property_test` 72, `recording_count_in_test` 24, `replay_test` 513, `takes_test` 127, `takes_walk_test` 415, `takes_pin_test` 64 + `pre_takes/` 100, `services/show_clock_replay_test` 616, `test-resources/recorded-shows/*` 2,577 | `timeline/model_test.clj:968-1520` (~500), `frame_service_test` lanes/audition/pass/replay golden (~120), `show_clock_test` `blackout-darkens-while-recording-test` (51), `perf/scorecard_test` replay/recording/capture cases (~150) | **~7,700** (~5,500 after K2-1) |
| Q04-2 b | Keep Record, drop takes and comp | `takes_test`, `takes_walk_test`, `takes_pin_test` + `pre_takes/` | `model_test.clj:968-1520` (~500), audition tests (~30) | ~1,240 |
| Q04-3 a ★ | Parameter automation | `timeline/automation_test` 373, `automated-frames-golden.edn` 7 | `model_test.clj:1672-1841` (~170), `replay_test` param tests (~140), `frame_service_test` automation (~80), `show_clock_replay_test` fader automation (~150, in Q04-2), `layout_test` (~100) | ~900 (~600 beyond Q04-2) |
| Q04-4 a | Vibe mode, all | `vibes/*` 3,347, `animation/pulses_test` 278, `triggers/shuffle_bag_test` 58 | `show_clock_test` vibe reports, faders, watchdog (~300) | ~4,000 |
| Q04-4 b ★ | Drop auto-advance, tap reactions, 2nd fader | `vibes/reactions_test` 449, `vibes/rotation_test` 102 | `show_clock_test.clj:221,405` (~55), faders (~100) | ~700 |
| Q04-5 a | Zone patterns, step grid, pads | `routing/step_grid_test` 259, `zone_patterns_test` 233, `zone_remap_test` 460, `pad_timing_test` 68, `zone_effects_test` 23 | `frame_service_test` pattern tests (~150), `show_clock_test.clj:1056-1161` (~110), `routing/refs_test` (~150) | ~1,450 |
| Q04-5 b ★ | Drop step grid and pads only | `step_grid_test`, `pad_timing_test` | zone-step clock tests (~110), pads (~150) | ~600 |
| Q04-6 a ★ | Laser halves | — | `compose_test` L/R plan, `multi_engine_test` `one-laser-draws-left-and-right-halves-test` | ~150 |
| Q04-9 a ★ | Text preset | `animation/text_test` 120, `fonts/hershey_simplex_test` 19 | — | ~140 |
| Q04-10 a | ILDA export | `animation/ilda_export_test` 272 | `services/offline_render_test` (~110) | ~380 |
| Q04-11 a | Fit guard, Decimate | `animation/fit_guard_test` 399 | `multi_engine_test` fit tests (~100), `streaming_engine_test` `stats-keep-the-frames-fit-record-test` (87) | ~590 |
| Q04-12 a | The whole timeline (with CDJ, timecode) | `timeline/*` 7,675, recorded shows 2,577, `show_clock_replay_test`, `cdj_follow_test`, `rekordbox/*`, djlink, timecode tests | `show_time_test` chase (~740), `show_clock_test` (~380), `frame_service_test` (~400) | ~15,000 |
| Q05-2 a | CDJ follow + rekordbox | `input/djlink_test` 242, `djlink_fixtures` 46, `djlink_sim_test` 92, `djlink/decks_test` 153, `services/cdj_follow_test` 173, `rekordbox/*` 1,189, `expected-pdb.edn` 98 | `show_time_test` djlink chase (~164), `playback_test`/`shows_test` (~160) | ~2,320 |
| Q05-3 a | DMX codecs, Art-Net timecode | `dmx/*` 733 | `input/timecode_hub_test` Art-Net (~30) | ~765 |
| Q05-5 a | LTC, MIDI clock/MMC | `input/ltc_test` 127, `ltc_property_test` 61, `midi_clock_test` 103 | `devices_test` `ltc-lifecycle-walk-test` (~83), `show_clock_test.clj:788` (12) | ~390 |
| Q05-6 a | Ableton Link | `input/link_test` 478 | `show_time_test` (~50) | ~530 |
| Q05-7 a ★ | LSPS driver | `output/lsps_test` 232, `lsps_receiver` 170 | `output_lifecycle_test.clj:1013` `lsps-projector-streams-test` (32) | ~434 |
| Q05-8 a | Add-on jars | `output/addons_test` 565, `jar_builder` 81, `api_test` 62, `test-resources/addons/**/*.edn` 30 | `output/driver_test` add-on parts (~90), lifecycle busy/status (~80) | ~900 |
| Q05-9 a ★ | Gamepad | `input/gamepad_test` 213 | — | ~213 |
| Q05-10 a | Rig-card thumbnails | `backend/output_thumbnail_test` 429 | — | ~430 |
| Q05-11 a | OSC | `input/osc_test` 94 | — | ~94 |
| Q07-3 c | Allocation scorecard | `perf/scorecard_test` 594, `perf/scorecard.edn` 121 | — | ~715 |

**Scenarios** (this slice, 46,674 today):

| Scenario | Saves | % |
|---|---|---|
| Phase A only (no decision) | ~3,700 | 8 % |
| + Q07-1 ★, Q07-5 ★ (K2-2 skipped) | ~5,000 | 11 % |
| + Phase C (unverified) | ~6,400 | 14 % |
| + the ★ K4 set of 04/05 (Q04-2 a, Q04-3 a, Q04-4 b, Q04-5 b, Q04-6 a, Q04-9 a, Q05-7 a, Q05-9 a), minus what Phase A–B already took (K2-1's 2,170, the takes pin's 164) | **~14,600** | **31 %** |
| + Q04-4 a, Q04-5 a (instead of b), Q05-2 a, Q05-3 a, Q05-5 a, Q05-6 a, Q05-8 a, Q05-10 a, Q04-10 a, minus ~300 of Q07-4's pilot in their files | **~24,200** | **52 %** |
| Alternative: Phase A–C + Q04-12 a (net ~12,350 after its overlaps) + Q04-4 b + Q04-5 a + Q05-6/7/8/9/10 a | ~23,400 | 50 % |

## 5. Questions for the owner (this slice's)

- **Q07-1. Refactor pins after their refactor merged.** Four tests keep frozen copies of old code (effect point makers and colours, the fit guard's thinning, the timeline's old window check) or a show recorded before takes existed, to prove a refactor changed nothing; the goldens and properties still pin the behaviour to 1/65536. (a) ★ Delete them now (−~550 test): there are no old shows to protect, and frame-copying phase 6, the reason they were kept, is Future with open questions. (b) Keep the effects and fit-guard copies until phase 6 lands; delete the takes pin and the legacy window now (−~175). (c) Keep all. Blocks K3-1.
- **Q07-2. The safety stage's as-before pins** (safety stage: needs your yes and a `Safety-reviewed:` trailer). `animation/safety_as_before*.clj` and `idn/frame_rules_as_before_test.clj` (779 lines) compare today's safety code with copies from before a refactor, bit for bit. (a) ★ Keep them: 779 lines don't change the half, and the safety rules say keep. (b) Retire them after a reviewer confirms `safety_test` and `frame_rules_test` pin each case they check (−779). Blocks nothing.
- **Q07-3. The allocation scorecard** (`perf/`, 715 lines): the bytes-per-call numbers AGENTS.md requires for every speed claim, and the evidence several 04/05 items need. (a) ★ Keep it, and fold its five setups into one harness (K2-3 F5, −60). (b) Keep only the per-frame render case (−~400). (c) Delete it; speed claims then need a probe or say *unverified* (−715). Blocks K2-3 F5.
- **Q07-4. One layer per behaviour.** Many clock and engine tests check, by running the show clock and real engines, a value a pure function computes and its own test already pins. (a) ★ Pilot the rule "one wiring test per seam, the rows in the pure function's table" on `show_clock_test` (1,413 lines), measure the saving, then decide the other four files (−~1,000 to −1,500 if it holds; safety rows excluded). (b) Keep the layers as they are. Blocks K3-4.
- **Q07-5. Test docstrings.** Test namespaces carry long docstrings retelling the plan they pin (57 over 3 lines). (a) ★ Give tests the same cap as Q04-1 / Q05-1 decide for src (−713). (b) Exempt tests. Follows Q04-1.

Reply all ★, or name the ids you'd change.

## 6. Order and dependencies on other slices

- **04/05:** every K4 cut deletes its tests in the same branch; land K2-1's `replay-golden.edn` rewrite only if Q04-2 keeps recording. K3-1's effects pins and K1's test-only src vars wait on 04's K1/K2 items touching the same fns.
- **06:** K2-3's shared helpers (`test-support.walk/replay`, `wait`, the interrupted-thread helper, `timeline-close`) live in `test_support/`, 06's scope: agree one signature per helper first. `state/history_walk_test.clj` and `events/trigger_walk_test.clj` are 06's sites of F3/F6.
- **08:** `test-resources/callgraph-fixture/` and `test-pyramid-fixture/` `.edn` (~50 lines) are tooling fixtures: 08's call.
- **Safety:** nothing here moves a stage or a limit; Q07-2 is the only safety item, and K3-4 excludes `multi_engine_test`'s safety rows.
- **60 Hz path:** no item here changes src. K2-3 F5 needs the scorecard's numbers unchanged before and after.

## Verification (2026-12-12)

- K2-1: replay golden **confirmed** (−2,170, read by value); the rig golden one row per line changes its shape and reader, one cue per line keeps both (~−1,100). The replay golden is also inside the recording cut: count once (`verify-b.md` 4).
- Q07-1: **overstated** (~470) and partly refuted: the fit-guard pin checks 2,000 random frames against an independent copy and frame-copying P6 (Future) rewrites those fns; `takes_pin`'s normalize test isn't covered elsewhere. Neither is safety stage (`verify-c.md` 4).
