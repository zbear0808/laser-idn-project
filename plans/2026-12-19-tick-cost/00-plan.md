# Tick cost: the approved cuts from the tick-cost review

**Status:** In progress (D1 on `tick-cost/integration`; lanes A–E started 2026-12-19)   **Last verified against:** 1047ad5c
**Depends on:** 2026-12-19-tick-cost-review (its findings and verdicts)   **Supersedes:** none   **Related findings:** review 01 F1 F2 F5, 02 F1 F2 F3, 03 F1 F4 F5, 04 P1–P4, 05 F1 F3 F4, 06 F1 F2 F5

## Start here

The owner approved every ★ of the review's decisions (2026-12-19): D1(b) G1 after a small-rig measure, plus compact headers; D2(a) 05 F1, F3 and F4 as one safety phase with the full gate; D3(a) a `:reads-time?` flag on effects; D4(c) a packed frame end to end, staged; D5(b) no virtual threads yet.

This plan carries Phases 1–3a of the review's ranking as five parallel lanes, A–E (§10). Phase 3b, the frame representation (D4) and the static chain cache (D3), gets its own plan once A–E land, because it changes the effect API and the safety stage's reads, and it builds on the memo and the writers here.

- D1 is done on `tick-cost/integration`: `deps.edn` `:laser-show` runs G1 with compact object headers (§1).
- Next: the lanes build, then the integrator merges them, adds the scorecard cases (§8), runs the safety gate for lane E, and runs the gate.
- Read first: the review overview `plans/2026-12-19-tick-cost-review/00-overview.md`. Each lane also reads its area report, named in §10; the detail and the file:line cites are there, and each report ends with its verification.

## 1. Current behaviour (file:line, at 1047ad5c)

Stage probe at 200 lasers (one thread, G1; review § Measured): tick 8.2 ms, frames 0.6, sanitize 3.7, packet 10.8, all of it 23.2 ms. Allocation: 33.5 MB a tick.

- **GC, D1.** `deps.edn:34-42` `:laser-show` ran ZGC with `NewRatio=1`, and `build.clj:75` ships those options. Measured alone on an M1 at `48f07a97` (runs kept in the main checkout's `debug-output/verify/gc/`, not committed). Every cell is a median, all in ms except tick to send:

  | Run | G1 | ZGC |
  |---|---|---|
  | Stage probe, all of it, 4 lasers | 0.57, 0.58 | 0.76, 0.77 |
  | Stage probe, all of it, 20 lasers | 2.29, 2.28 | 3.21, 3.48 |
  | Stage probe, all of it, 200 lasers | 23.2 | 28–29 |
  | Live 8 lasers, tick | 1.07–1.79 | 1.47–1.76 |
  | Live 40 lasers, tick | 3.14–3.65 | 3.56–3.82 |
  | Live 40 lasers, tick to send | 1.0–2.6 | 1.1–2.4 |

  G1 was no worse anywhere. Compact headers took G1's live 8-laser tick to 0.71 ms and its 40-laser tick to 2.77 ms, with the same send. So D1 switched `:laser-show` to `-XX:+UseG1GC -XX:+UseCompactObjectHeaders` and dropped `NewRatio=1`, which fixes G1's young size and turns off its pause-time sizing.
- **The packet** (lane A): `idn/stream.clj:193` `write-point!` re-reads the config and the padding through `output_config.clj:37-74` (`bytes-per-color`, `bytes-per-xy`, `normalized->output-xy`, `normalized->output-color`) for every point. `stream.clj:267` `frame->packet` copies the packet, and `hello.clj:106` `wrap-channel-message` copies it again. `idn/driver.clj:100,113` `swap!`s one atom from every engine thread each frame.
- **The render** (lane B): `frame_service.clj:129` `render-preset-instance` regenerates every untimed preset every tick. `cue_chains.clj:28` `timeline-cue?` scans a grid cue's items about 7 times a tick. `show_clock.clj:68` `record-render!` counts points with JFR off. `show_clock.clj:117` `cue-warnings` fans out again what `laser-frames` (`frame_service.clj:478`) already fanned out.
- **The effects** (lane C): `effects/shape.clj:114` `rotation-xf` runs `toRadians`/`cos`/`sin` per point for a per-frame angle. `modulation.clj:28` `make-context` is built per item from one timing context. `effects.clj:270` `make-effect-transducer` re-derives each instance's static setup every tick.
- **The engines** (lane D): `streaming_engine.clj:162` `record-outcome!`'s `case` hashes the outcome map, frame included. `show_time.clj:700,715` `await-tick` re-checks every 5 ms because `stop-all!` (`streaming_engine.clj:730`) never wakes it. `streaming_engine.clj:274` `update-stats` allocates about 3 KB a frame.
- **Safety** (lane E): `frame_rules.clj:13` `good-point?` reads through `RT.get` and `finite` per value. `safety.clj:58` `normalize` runs twice a frame (`multi_engine.clj:143` `guard-safety`, then `safety.clj:335` `apply-safety`). `multi_engine.clj:89` `report-skips!` copies the whole error map each frame while anything fails.

## 2. Root cause

Per-point work that is constant per frame or per session: config dispatch, trig, and generic reads. Per-tick work that is constant while nothing changes: preset frames, instance setup, and the modulator context. Hashing and wake-ups that nothing needs. Allocation is 33.5 MB a tick, and under G1 that drives about 6 ms young pauses every ~18 ticks, which is the p95.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `routing/rig.clj` `cached-routing` and the show clock's runtime (`show_clock.clj`) | where the preset memo lives, as the routing cache does |
| `effects/shape.clj:187` corner pin's once-a-frame trig | the pattern for the rotation hoist |
| `output/lsps` reused `DatagramPacket` | the pattern for lane A's send without copies |
| `laser-show.idn.frame-rules-as-before-test`, `laser-show.animation.safety-as-before-test` | lane E's equivalence pins, unchanged |
| `laser-show.idn.reference-test`, `encoder-wire-test`, `wire-property-test`, `backend.idn-stream-test`, `output-config-test` | lane A's wire pins, unchanged |
| `laser-show.backend.output-runtime-walk-test` | lane D's new step |
| `.agents/skills/verify-output-lifecycle`, `.agents/skills/verify-safety-stage` | the TLC runs for lanes D and E |

## 4. Changes per namespace

Each lane's report (§10) gives the fix. Summary:

- **Lane A, the wire** (04 P1–P4):
  - `idn/stream.clj`: one writer per layout (16/8, 16/16, 8/8, 8/16), **NEW** `point-writer`, chosen once in the session's `open`. An encoder value is built at open, so the kwargs map, `max-points-per-message` and `limit-points` leave the per-frame path. The Hello header goes in bytes 0–3 of the session buffer, and the send uses one reused `DatagramPacket`.
  - `frame->packet` and `wrap-channel-message` stay as thin wrappers for the reference tests.
  - `idn/driver.clj`: the log counter counts only while logging is on.
- **Lane B, the render** (01 F1 F5, 03 F1 F4 F5):
  - `frame_service.clj`: **NEW** preset memo. Key [cell, item id, preset id, raw params], two generations, carried in the render context, held in the show clock's runtime and out of the snapshot. Offline render gets its own memo.
  - The preset defaults are cached, the second params merge goes, and so does the empty global-effects pass. The circle's colours are boxed once a frame (`generators.clj`).
  - `cue_chains.clj` and the playback and show readers test the cheap key before `timeline-cue?`.
  - `show_clock.clj`: `record-render!` runs only while JFR records, and `cue-warnings` reads the tick's pictures.
- **Lane C, the effects** (02 F1 F2 F3, D3's flag):
  - `effects/shape.clj`: the rotation trig is hoisted when the angle is a `ConstantNumber`.
  - `effects.clj`: one modulator context per timing context, kept by identity. A per-instance setup cache, which an edit misses and automation bypasses.
  - **NEW** `:reads-time?` on effect defs: `true` on trace-fade, and an effect without the key counts as `true`. Nothing reads the flag until Phase 3b's chain cache, so this lane only registers it and pins it with a test.
- **Lane D, the engines** (06 F1 F2 F5):
  - `streaming_engine.clj`: `record-outcome!` tests `identical?`. `stop-all!` wakes the frame-signal monitor (`(locking m (.notifyAll m))` after its CAS loop, before the first join; the `:wake!` is optional). `update-stats` does one update a frame.
  - `show_time.clj`: `await-tick` drops the 5 ms cap, but only together with the wake.
- **Lane E, safety** (05 F1 F3 F4). **Safety stage: approved D2(a).**
  - `frame_rules.clj`: a `PersistentVector` fast path in `good-point?`, with every other point type on today's body.
  - `safety.clj` and `multi_engine.clj`: normalize once a frame.
  - `multi_engine.clj` and `output_errors.clj`: `report-skips!` reads the error map once, uncopied, and an empty chain goes straight to the two `ok!`s.
- **Integrator** (`tick-cost/integration`): D1 in `deps.edn`; the scorecard cases and baselines (§8); the timing probes.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| preset memo `{:gen-a {key frame} :gen-b …}` (**NEW**) | the show clock's runtime, beside its routing cache | the show clock thread in `tick!`; offline render keeps its own local one | no |
| per-instance effect setup (**NEW**) | a runtime cache in `effects.clj`, keyed by the instance map's identity | the render (show clock thread) | no |
| modulator context (**NEW**) | a one-entry cache keyed by the timing context's identity | the render | no |
| `:reads-time?` (**NEW**) | effect registrations (code) | `defeffect` sites | no |
| session writer and encoder (**NEW**) | the IDN session map | the driver's `open` | no |

## 6. Events and effects

No event or effect key changes. All lanes work on the show clock and engine threads and the driver's `open` and send.

## 7. Data examples and invariants

**The preset memo:**

| Tick | Items playing | Memo before | Result |
|---|---|---|---|
| 1 | cell [0 0], item u1 circle `{:radius 0.5}` | {} | generate; gen-a gets [[0 0] u1 :circle {:radius 0.5}] |
| 2 | same | gen-a has it | the same frame object as tick 1 (`identical?`) |
| 3 | u1's radius edited to 0.6 | gen-a has 0.5 | miss; generate; the 0.5 entry falls out after one tick |
| 4 | u1 and u2, equal params, cells [0 0] and [0 1] | — | two frame objects, never one (compose's identity rule) |
| 5 | a time-driven preset | — | never memoised |

Invariants:
- A memo-on frame is `=` to the memo-off frame.
- No two (cell, item) slots share a frame object within one tick.
- Compose's merge and split are the same with the memo on or off.
- Memory holds at most two ticks' frames.

**The writers:** for every layout and every point, the bytes equal today's. A golden of edge values is recorded before the change: NaN, ±Inf, −0.0, ±1 and just past them, the rounding halves, and Long-typed channels, in all four layouts.

**Rotation:** the frames with the hoist are `=`, bit for bit, to the frames without it, NaN angle included.

**Engines:**
- `stop-all!` is noticed by a waiting engine within one wake, not up to 5 ms later.
- No wake is lost: `await-tick` reads `keep-waiting?` under the monitor.
- The 5 ms cap goes only together with the wake. Without the wake, a stop would wait the 50–200 ms keepalive.

**Safety:**
- `good-point?` with the fast path gives the same answer as today's for every point shape: PersistentVector with metadata, short, 5 and 6 values; `vector-of`; subvec; list; seq; ArrayChunk (still dropped); record; `object-array`; int-keyed map; MapEntry; nil; string; Long.
- The same holds for every value: Long, Ratio, BigDecimal 1e400, BigInt, Float NaN, NaN, ±Inf, nil, string, char, boolean, byte, short, int.
- Which points light, and where, is unchanged.

## 8. Tests (named test vars + fixtures)

- **Lane A:**
  - **NEW** `laser-show.idn.stream-test/every-layout-edge-values-match-the-golden-test`, golden `test-resources/idn/encoder-edge-golden.edn`, recorded on the old code in its own commit first.
  - **NEW** `laser-show.idn.stream-test/writer-is-chosen-once-per-session-test`.
  - Kept green: `laser-show.idn.reference-test`, `laser-show.idn.encoder-wire-test`, `laser-show.idn.wire-property-test`, `laser-show.backend.idn-stream-test`, `laser-show.idn.output-config-test`.
- **Lane B:**
  - **NEW** `laser-show.services.frame-service-test/preset-memo-returns-the-same-frame-until-params-change-test`.
  - **NEW** `…/preset-memo-never-shares-a-frame-between-slots-test`.
  - **NEW** `laser-show.routing.compose-test/equal-items-left-and-right-split-the-same-with-the-memo-test`.
  - **NEW** `laser-show.services.show-clock-test/cue-warnings-read-the-ticks-pictures-test`.
  - **NEW** `laser-show.animation.cue-chains-test/grid-cue-is-not-a-timeline-cue-without-a-scan-test`.
  - Kept green: `frame-service-test`, `show-clock-test`, `offline-render-test`, `compose-test`.
- **Lane C:**
  - **NEW** `laser-show.animation.effects.shape-test/rotation-hoist-matches-per-point-trig-test` (random frames and angles, NaN included).
  - **NEW** `laser-show.animation.effects-test/instance-setup-cache-misses-on-edit-test`.
  - **NEW** `…/automation-bypasses-the-setup-cache-test`.
  - **NEW** `…/mod-context-is-built-once-per-timing-context-test`.
  - **NEW** `…/every-effect-declares-whether-it-reads-time-test`.
  - Kept green: `effects-test`, `modulation-test`, and the `effects/*` tests.
- **Lane D:**
  - **NEW** `laser-show.backend.streaming-engine-test/stop-wakes-a-waiting-engine-at-once-test`.
  - **NEW** `…/record-outcome-does-not-hash-the-frame-test`.
  - **NEW** walk step `:stop-while-waiting` in `laser-show.backend.output-runtime-walk-test`.
  - Kept green: `streaming-engine-test`, `output-runtime-test`, `show-time-test`.
  - `clj -M:tlc .agents/skills/verify-output-lifecycle`: exit 1 with every row as recorded, and the sync commit moved in its own commit.
- **Lane E:**
  - **NEW** `laser-show.idn.frame-rules-test/fast-path-accepts-what-the-general-path-accepts-test`, over the shapes × values above.
  - **NEW** `laser-show.animation.safety-test/zone-is-normalized-once-a-frame-test`.
  - **NEW** `laser-show.backend.multi-engine-test/report-skips-does-not-copy-the-error-map-test`.
  - Kept green: `frame-rules-test`, `frame-rules-as-before-test`, `safety-test`, `safety-as-before-test`, `multi-engine-test`.
  - `clj -M:tlc .agents/skills/verify-safety-stage`: exit 0.
- **Integrator** (scorecard: bytes, with escape analysis off):
  - **NEW** `:render-stress-cue`: `generate-frames-by-zone` of the stress cue.
  - **NEW** `:encode-200`: the packet stage for a stress frame.
  - **NEW** `:sanitize-stress`.
  - Then the stage probe and the live probe, alone, before and after.
  - A contact sheet before and after (`animation/` and `services/frame_service.clj` change).
  - The full gate, with `OUTPUT_WALK_SEEDS=200`.

## 9. Out of scope / alternatives considered

- **Phase 3b, its own plan:**
  - D4's accessors, kernels and packed frame (07 M1, M2, L1).
  - D3's static chain cache (01 F3).
  - 02 F5's fused kernels.
  - Identity shortcuts (02 F6, 07 Q1). These run on the calibration path inside `projector-frame`, which is the safety stage and not in D2(a).
- **Not approved:**
  - 05 F2 (the zone's `finite-point?`).
  - 05 F5 and F6 (inside `projector-frame`'s helper and `guard-safety`).
  - 06 F3, virtual threads (D5(b)).
  - 06 F4, the parallel wake.
  - 02 L2, folding transforms, which changes the wire bytes.
- **Refactor in place** (rule 12) everywhere: no module is replaced.

## 10. Lanes and merge order

Shared context for the lanes: this file. Each lane's worktree is `../laser-idn-worktrees/tick-cost-<lane>`, branched from `tick-cost/integration` at the commit that adds this plan.

| Lane | Branch | Owns (files, interfaces) | Area report | Focused tests | Merges after |
|---|---|---|---|---|---|
| A wire | `tick-cost/wire` | `src/laser_show/idn/stream.clj`, `output_config.clj`, `hello.clj`, `driver.clj`, `output/sample_format.clj`; their tests; `test-resources/idn/encoder-edge-golden.edn` | 04 | §8 A | first |
| B render | `tick-cost/render` | `src/laser_show/services/frame_service.clj`, `show_clock.clj`, `offline_render.clj`, `animation/generators.clj`, `animation/cue_chains.clj`, `timeline/playback.clj`, `timeline/shows.clj`, `routing/compose.clj`; their tests | 01, 03 | §8 B | A |
| C effects | `tick-cost/effects` | `src/laser_show/animation/effects.clj`, `animation/effects/*.clj`, `animation/modulation.clj`, `modulator_evaluators.clj`, `animation/types.clj`, `animation/chains.clj`; their tests | 02 | §8 C | B |
| D engines | `tick-cost/engines` | `src/laser_show/backend/streaming_engine.clj`, `animation/show_time.clj` (`publish!`, `await-tick`, frame-signal), `backend/output_runtime.clj`; `output-runtime-walk-test`; `.agents/skills/verify-output-lifecycle/` | 06 | §8 D | C |
| E safety | `tick-cost/safety` | `src/laser_show/idn/frame_rules.clj`, `animation/safety.clj`, `backend/multi_engine.clj` (`guard-safety`, `report-skips!`), `backend/output_errors.clj`; their tests | 05 | §8 E | D, after the safety gate |

None of the lanes edits the scorecard files, `deps.edn`, `stress_test.clj` or another lane's files; those go under "Requests for other lanes".
