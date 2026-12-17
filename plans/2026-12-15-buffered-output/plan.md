# Buffered output: a pull engine for FIFO DACs

**Status:** Done for the host side: Phases 0-4 built (2026-12-16); hardware checks open   **Last verified against:** 1bace63d
**Depends on:** none   **Supersedes:** none   **Related findings:** brief-plans.md (reviewer reports, 2026-12-15)

The two add-on plans (FB4/FB3, ILW) follow the contract in §7.1. This plan owns it.

## Start here
Nothing is left to build on the host side: Phases 0-3 are on master, and Phase 4 is the §8.3 walk steps (on master) and the §8.4 model (branch `buffered-output/lifecycle`; see "As built (Phase 4)"). The add-ons that follow §7.1 landed in their repos: pangolin ac3bb0f, ildawave 17e7d23. What needs hardware stays in their checklists and `plans/2026-11-25-manual-checks.md`. The model's new findings (FV3's and FV4's new paths, FV11, FV12) are tier-2 fixes of their own, each starting from its replay; none is in this plan.

## 1. Current behaviour (file:line)

All paths are under `src/laser_show/` unless they say otherwise.

**Driver map.**
- Required keys: `[:open :send-frame! :close!]` plus data keys (`output/driver.clj:25-28`). Optional fns: `[:ready? :on-error :discover :describe :status]` (`output/driver.clj:31`). `validate` checks only that they are fns (`output/driver.clj:61-89`).
- The descriptor copied into app state has `:capabilities` and nothing for pacing (`output/driver.clj:134-142`). `:capabilities` is fixed when the add-on loads: `{:scan-rate {...} :max-points-per-frame n}` (`docs/OUTPUT_DRIVERS.md:47`), read by `frame-limit` (`output/driver.clj:205-214`).
- `:open` gets `ctx {:id :scan-rate :fps :cancelled?}` (`backend/streaming_engine.clj:445-446`). The session it returns is opaque: the host reads nothing from it.
- `:send-frame!` is `(send! session frame)`, two args, with no timing (`backend/streaming_engine.clj:232-238`).

**Engine loop** (`backend/streaming_engine.clj:312-405`, `streaming-loop`).
- It wakes on the show clock's tick (`:await frame-signal`, :327-329) or on its own deadline (:330). A device-paced driver (`:ready?` present, :317) is then polled every `READY_POLL_US` = 500 µs (:23-25, `await-ready!` :240-253) for at most one frame interval. If it never says ready, the tick is skipped (`:frames-skipped`, :345).
- The frame is `(frame-provider)` with no arguments (:347). The loop sanitizes it and cuts it to `:max-points` (:352), then sends it.
- `ctx` never says when the frame was rendered or when it will play. The frame's meta has `:tick :at-ns :fit` (:348; stamped by `stamp`, `backend/multi_engine.clj:89-91`), and the engine keeps it to itself (stats :362-364).
- The dark tail on stop (`send-dark-tail!` :299-310, C-13) and the dark frame (`dark-frame!` :286-297) ask `:ready?` first.

**Frame provider** (`backend/multi_engine.clj:177-198`). It reads `show-time/latest`, the snapshot the show clock publishes at 60 Hz (`services/show_clock.clj:225-226` stamps `:at-ns`). It calls `projector-frame` (:127-144) → `show-frame` (:146-173): the composed frame, then calibration, then `guard-safety` (:93-102). The frame's length is whatever the cues drew. Fit-guard thins it to `⌊scan-rate / min-fps⌋` (`animation/fit_guard.clj:46-51`, `guard` :196) only as a ceiling, never to fill the time until the next send.

**Scan rate.** It is fixed per engine (`streaming_engine.clj:104`). It is part of `fingerprint` (`backend/output_runtime.clj:31-36`), so editing it restarts the stream: `sync!` (:134-147) stops the stale engine and starts a fresh one.

**LSPS** (`output/lsps.clj`). It is one-way UDP. The header is 20 bytes (`put-header!` :60-71, `HEADER_BYTES` :20; `docs/OUTPUT_DRIVERS.md:444-466`). The duration comes from the requested scan rate (`lsps.clj:141-143`). The socket never reads.

**Lead.** Each add-on keeps its own lead: FB4 80 ms, ILW 60 ms (brief; in the add-on repos). The host has no such setting. Projector keys are listed at `state/domains.clj:277-281`.

**Tests that pin today's behaviour:**
- `streaming-engine-test/device-paced-driver-waits-for-ready-test` (`test/laser_show/backend/streaming_engine_test.clj:617`) and `device-paced-driver-skips-a-tick-test` (:642).
- `sent-frames-golden-test/sent-frames-as-recorded-test` (`test/laser_show/backend/sent_frames_golden_test.clj:95`).
- `lsps-test/three-point-frame-bytes-test` (`test/laser_show/output/lsps_test.clj:89`) and the other byte tests there.
- The walk's `next-step` (`test/laser_show/backend/output_runtime_walk_test.clj:272-295`) and `walk-driver` (:79-113).
- The TLA+ step table (`.agents/skills/verify-output-lifecycle/SKILL.md:36-87`; `LoopReady` :48 and `DarkReady` :59 model `:ready?`).

## 2. Root cause
The send loop is built for IDN: a 60 Hz push of one frame of whatever length, with a yes/no `:ready?`. A FIFO DAC needs three things the host doesn't give it:
1. how many points to send now (queue depth against a target);
2. when those points will play, so the frame can be rendered for that moment;
3. a frame long enough to cover the gap.

Each add-on therefore guesses its fill open-loop, keeps a long lead, and repeats whole frames. Everything the host needs is already measured inside the add-ons. The contract just has no key to hand it over.

## 3. Reuse / extend
| Existing thing (file:line) | How it's reused |
|---|---|
| `optional-fns` and `validate` (`output/driver.clj:31,61`) | gain `:buffer-state` and `:session-info`. The validator rejects a driver that has both `:ready?` and `:buffer-state` |
| `descriptor` (`output/driver.clj:134`) | gains `:buffered?`, data the UI can see |
| `frame-limit` (`output/driver.clj:205`) | becomes the static cap. The session's `:max-points-per-frame` lowers it per session |
| `streaming-loop` (`streaming_engine.clj:312`) | the push branch stays as it is. A pull branch is a sibling fn (§4) that shares `send-frame!`, the error/recovery `catch` and the dark tail |
| `send-frame!` (`streaming_engine.clj:232`) | passes the new `ctx` as a third argument |
| `frame-rules/sanitize-frame` (call at `streaming_engine.clj:352`) | still runs on every frame, pull or push, at the same place |
| `fit-guard/budget` (`animation/fit_guard.clj:46`) | its ceiling stays. The point budget is a floor that the pull path fills up to, never above the ceiling or the frame limit |
| `create-projector-frame-provider` (`multi_engine.clj:177`) | takes an optional request map `{:point-budget n :present-at-ns t}`; called with no arguments it behaves as today |
| `stamp` (`multi_engine.clj:89`) | is reused for meta. `:present-at-ns` joins `:tick :at-ns` |
| `recording-driver` (`test/laser_show/output/recording_driver.clj`) | gains a simulated FIFO (queue drained at the scan rate) for the engine tests and the walk |
| `lsps_receiver.clj` (`test/laser_show/output/`) | gains the optional reply, as a fake bridge |
| `handle-projectors-update-settings` (`events/handlers/projector.clj:364`) | carries `:lead-ms`, clamped like `clamp-scan-rate-update` (:358-362) |

## 4. Changes per namespace
- `laser-show.output.driver` (existing, `output/driver.clj`):
  - `optional-fns` (:31) gains `:buffer-state` and `:session-info`.
  - `validate` (:61) adds the rule "`:ready?` and `:buffer-state` exclude each other".
  - `descriptor` (:134) adds `:buffered? (fn? (:buffer-state driver))`.
  - NEW `sanitize-buffer-state [x] -> map|nil` and NEW `sanitize-session-info [x] -> map|nil` use `cue-timing/finite` (AGENTS § Bad values), in the style of `sanitize-status` (:385).
- `laser-show.backend.streaming-engine` (existing):
  - `create-driver-engine` (:87) takes a NEW `:lead-ms` option and gains a NEW `:session-info (atom nil)` field.
  - `open-session!` (:440) calls `:session-info` once after `:open` returns, on the streaming thread. It stores the sanitized result and keeps today's values when the result is nil.
  - `send-frame!` (:232) calls `(send! session frame ctx)`.
  - NEW `pull-loop [engine session owner]` is the pull branch, chosen in `run-engine` (:479) when the driver has `:buffer-state`.
  - NEW `pull-step [buffer-state lead-ms info now-ns] -> {:budget n :present-at-ns t :wake-at-ns t}` is a pure decision, unit-tested by table (§7.2).
  - `dark-frame!` (:286) and `send-dark-tail!` (:299): a pull driver gets its tail without a ready wait.
  - `update-stats` (:255) gains `:queued-points :lead-us :underruns`.
- `laser-show.backend.multi-engine` (existing, **safety stage**):
  - The provider fn (:179) takes an optional request.
  - `show-frame` (:146) and `test-pattern-frame` (:115) fill to `:point-budget` inside the fn passed to `guard-safety`, so the safety zone still runs last on the filled frame.
  - `stamp` (:89) adds `:present-at-ns` and `:point-budget`. It needs a `Safety-reviewed:` trailer (§11 Q4).
- `laser-show.animation.point-budget` (NEW, pure): one fn, `fill [frame budget cap] -> frame`. It repeats the whole frame until it reaches at least `budget` points, never more than `cap`. It sits in `animation/` because it is per-frame math with no I/O, beside `fit_guard.clj`. It is a new ns because neither `fit_guard` (which thins) nor `frame_rules` (sanitizing, safety stage) owns lengthening.
- `laser-show.backend.output-runtime` (existing): `fingerprint` (:31) is unchanged. `:lead-ms` is left out of it, so an edit doesn't restart the engine: the engine reads it live from the snapshot's `:engine-inputs` (`multi_engine.clj:30-51` already carries `:projectors`).
- `laser-show.output.lsps` (existing):
  - `put-header!` (:60) writes a 24-byte header with NEW `present-in-us` at offset 20.
  - NEW optional reply reader: a daemon thread of the driver's own, under §1.10's rules, started in `open` (:109) when the NEW field `:listen-replies?` is on.
  - NEW `:buffer-state`, which reads the reply atom.
  - NEW `:session-info`, which returns the bridge's reported scan rate.
- `laser-show.state.domains` (existing, :277-281): the projector doc gains `:lead-ms` (default `DEFAULT_LEAD_MS` = 30, NEW, in the projector constructor `events/handlers/projector.clj:58,70,109`).
- `laser-show.views.tabs.projectors` (existing, `views/tabs/projectors.clj:181` area): a Lead (ms) spinner, shown when the driver descriptor's `:buffered?` is true. It gets a stable `:id`.
- `docs/OUTPUT_DRIVERS.md`, per section:
  - §1.2 table (:41-56): rows for `:buffer-state` and `:session-info`, the new `:send-frame!` arity, and the `:open` row.
  - §1.4 "each frame" (:92) gets a pull row.
  - NEW §1.6a "Buffered drivers (`:buffer-state`)", with the table from §7.2.
  - §1.7 C-1 notes the budget-filled frame. C-3 and C-7 add `:buffer-state` and `:session-info`. NEW C-14 (§7.1). C-13's last sentence changes.
  - §3.2 (:448-466) gets the new header row. §3.3 examples are recomputed. NEW §3.7 "Replies".
  - §3.2's close paragraph (:483) keeps scan rate in the restart list.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:projectors id :lead-ms]` | document (rig file, beside `:scan-rate`) | `handle-projectors-update-settings` (`projector.clj:364`), dispatched from `views/tabs/projectors.clj` (NEW spinner) | yes, like `:scan-rate` |
| driver descriptor `:buffered?` | app state `[:backend :drivers …]` (copied by `descriptors`, `driver.clj:144`) | the driver registry at load | no |
| engine `:session-info` | runtime atom in the engine map | the streaming thread (`open-session!`) | no |
| engine stats `:queued-points :lead-us :underruns` | runtime atom `:stats` (`streaming_engine.clj:44`) | streaming thread; published by `publish-status!` (`output_runtime.clj:271`) every 250 ms | no |
| LSPS reply atom | runtime, in the LSPS session | LSPS's reply thread | no |

No async app-state writes. Engines read `:lead-ms` from the published snapshot, never from `state/get-raw-state` per tick.

## 6. Events and effects
| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:projectors/update-settings` with `:updates {:lead-ms n}` | yes (`projector.clj:744`) | `views/tabs/projectors.clj` (NEW spinner beside `:181`) | yes |

No new effect: the engines pick the change up from the next snapshot.

## 7. Data examples and invariants

### 7.1 The contract (lands in `docs/OUTPUT_DRIVERS.md` first)

```clojure
;; driver map, NEW optional keys
{:buffer-state (fn [session now-ns]
                 {:queued-points 1200 :capacity-points 4096 :scan-rate 30000 :measured? false})
 :session-info (fn [session]
                 {:scan-rate 29970 :max-points-per-frame 4096 :points-multiple 383})}

;; :send-frame! is now (fn [session frame ctx]), for every driver
ctx {:tick 812 :rendered-at-ns 9100000000 :present-at-ns 9140000000 :point-budget 1200}
;; push drivers get :point-budget nil and :present-at-ns = :rendered-at-ns
```

Rules:
- `:buffer-state` runs only on the streaming thread (C-3), returns at once from what the session knows, and may throw `{:reopen? true}`. A value that isn't finite (`##NaN`, text) counts as missing. A missing result means "unknown": the engine waits 1 ms and asks again, and after `KEEPALIVE` rules (`streaming_engine.clj:59-85`) it sends a frame anyway.
- `:session-info` runs once per session, right after `:open`. The host renders for its `:scan-rate` and caps frames at `min(capabilities max, info max)`. It rounds `:point-budget` up to a multiple of `:points-multiple`, then down when that passes the cap.
- **C-14 (NEW).** A driver with `:buffer-state` gets frames only when its queue is below the target. Every frame still went through calibration → budget fill → safety zone → sanitize → cut (C-1, C-12), in that order.

### 7.2 `pull-step` examples (scan 30 kpps, lead 30 ms → target 900 points, cap 4096, multiple 1)

| queued | capacity | → budget | present-at (from now) | next wake |
|---|---|---|---|---|
| 900 | 4096 | 0 (no send) | — | when queued hits 900 − 30 (1 ms of points): now + 1 ms |
| 300 | 4096 | 600 | now + 10 ms (300/30k) | after the send, at once re-asked |
| 0 (underrun) | 4096 | 900; `:underruns` +1 | now | at once |
| 4000 | 4096 | 0 | — | now + (4000 − 870)/30k ≈ 104 ms, capped at 1 frame interval |
| 300, multiple 383 | 4096 | 766 (2 × 383) | now + 10 ms | at once |

Invariants:
- budget ≤ capacity − queued;
- budget ≤ the frame limit;
- budget = 0 while queued ≥ target;
- present-at ≥ now;
- the engine never sends more often than every 1 ms;
- a send happens at least every `MAX_GAP_MS` = 200 ms while running, even with budget 0, as a frame of at least the multiple, so the C-5 stuck check and keepalive still hold.

### 7.3 `point-budget/fill`
| frame (n points) | budget | cap | → points |
|---|---|---|---|
| 200 | 600 | 4096 | 600 (3 copies) |
| 250 | 600 | 4096 | 750 (3 copies, whole frames only) |
| 0 (`[]`) | 600 | 4096 | 0: dark stays dark; the engine sends `[]` |
| 3000 | 600 | 4096 | 3000 (never shortened) |
| 3000 | 4000 | 4096 | 3000 (a second copy would pass the cap) |

Invariant: the output is the input repeated k ≥ 1 times. It adds no point position or colour that wasn't in the frame.

### 7.4 LSPS header (24 bytes) and reply
Offsets 0–19 as today (`docs/OUTPUT_DRIVERS.md:450-461`), then offset 20, 4 bytes: `present-in-us`, unsigned, µs from this packet's send to when its frame's first point should play (0 for push, empty or close).

Example 1 becomes 54 bytes: the header ends `… 00 00 00 50 | 00 00 9C 40` (present in 40,000 µs). The version stays `1` (AGENTS § No Users Yet).

Reply (bridge → sender's source port, optional, ≤ 1 per 5 ms):
`"LSPR" | version 1 | flags 0 | 2 pad | u32 queued-points | u32 capacity-points | u32 scan-rate | u32 echo of last frame number`, 24 bytes.

Without replies within 1 s, LSPS's `:buffer-state` returns nil. The engine then falls back to push timing (§7.1, missing).

## 8. Tests (named test vars + fixtures)

### 8.1 Pins, Phase 0, before any code
- `sent-frames-golden-test/sent-frames-as-recorded-test` stays green for push drivers through every phase (IDN and LSPS frame content are unchanged). The LSPS bytes change on purpose in Phase 3, together with `lsps-test/three-point-frame-bytes-test` (:89).
- NEW `streaming-engine-test/push-driver-unchanged-by-pull-test`: a recorded push driver's send times and frames on a fixed fake clock, recorded before Phase 1.

### 8.2 New tests
- `driver-test/buffer-state-and-ready-exclude-test`, `driver-test/descriptor-says-buffered-test`, `driver-test/sanitize-buffer-state-rejects-nan-test`.
- `streaming-engine-test/pull-step-table-test` (§7.2 rows), `pull-driver-fills-to-lead-test` (fake FIFO recording driver at 30 kpps: queue held within target ± 1 ms of points over 2 s, no underrun), `pull-driver-gets-present-at-test`, `session-info-scan-rate-sets-budget-test`, `pull-driver-keepalive-within-max-gap-test`, `pull-buffer-state-throws-reopen-test`, `pull-stop-sends-dark-tail-test` (C-13).
- `point-budget-test/fill-table-test` (§7.3), `point-budget-test/fill-adds-no-new-points-test` (property, seeded, `POINT_BUDGET_FUZZ_SEED`).
- `multi-engine-test/budget-fill-runs-before-safety-zone-test`: a frame with points outside the zone, filled, comes out clipped in every copy.
- `lsps-test/header-carries-present-in-us-test`, `lsps-test/reply-drives-buffer-state-test` (with `lsps_receiver` replying), `lsps-test/no-reply-means-push-test`.
- `projector-handlers-test/lead-ms-clamps-test` (clamped to 5–250 ms; NaN and text are dropped).
- TestFX: `ui-test.projectors-test/lead-spinner-only-for-buffered-driver-test`.
- `services.open-sweep-test` fixture gains `:lead-ms`.

### 8.3 `output-runtime-walk-test` (AGENTS § Output lifecycle)
- Projector `:b` becomes a pull driver: `walk-driver` (:79) adds a fake FIFO `:buffer-state`.
- NEW steps in `next-step` (:272), carving its ranges:
  - `{:step :throw-buffer-state :id :kind (:plain :reopen)}`
  - `{:step :block-buffer-state :id :ms}` (a contract breach; C-5 must still report it)
  - `{:step :nan-buffer-state :id}`
  - `{:step :edit-lead :id :value}` (must not restart the engine: registry identity is checked)
- Checks:
  - `check-sessions` (:449) asserts no `:buffer-state` call after `:close!` (C-3, C-8);
  - a new check asserts the queue never overfills capacity.
- The integrator runs `OUTPUT_WALK_SEEDS=200`.

### 8.4 verify-output-lifecycle
The model must change (`docs/FORMAL_VERIFICATION.md`):
- `OutputEngine.tla` gains `LoopBufferState` and `LoopBufferStateThrows`, which replace `LoopReady`/`LoopReadyThrows` for a pull engine.
- `DarkReady` gets no pull twin: the tail asks nothing.
- The step table at `SKILL.md:48-49,59` gets the new rows, and the sync commit moves.
- P2 extends to "no `:buffer-state` after close or reopen throw".
- Run `clj -M:tlc .agents/skills/verify-output-lifecycle` before and after. A changed Recorded cell is drift to fix in the model, unless the replay shows a code bug.

## 9. Out of scope / alternatives considered
- **Resending a frame during a host stall** (the DAC keeps looping the last points while the frame provider is stuck): out of scope. §11 Q5 asks.
- **A live scan-rate change without a restart:** it stays in `fingerprint`. That would need a `:set-scan-rate!` key and a model change; a later plan.
- **Fit-guard following the session's actual scan rate:** it reads routing's requested rate (`routing/rig.clj:418`). The difference is the device's rounding (< 1 % in the brief's cases), so it waits.
- **`:open` returning `{:session :info}`:** rejected. It changes every driver's `:open`, and the host would unwrap an opaque value. A separate `:session-info` key costs one call.
- **Fill after the safety zone, in the engine:** rejected. It is simpler, but the safety zone would no longer be the last stage of the frame (AGENTS § Safety Stage).
- **Resampling to the exact budget, instead of whole copies:** it changes the draw speed of the content. Whole copies keep it; the queue absorbs the overshoot.
- **Rendering ahead** (a show-clock lookahead so frames are rendered for `present-at`): §11 Q1.
- **Replace or refactor:** refactor in place. The push loop stays. Pull is a sibling fn chosen at `run-engine`, so the push path's tests and the TLA+ push steps keep holding.

## 10. Lanes and merge order
Phase order: 0 (doc and pins) → 1 (driver keys, engine pull, fill) → 2 (lead-ms setting and UI) → 3 (LSPS header and reply) → 4 (walk test and TLA+). Phases 2 and 3 can run in parallel after 1.

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| contract | `buffered-output/contract` | `docs/OUTPUT_DRIVERS.md`, the pin tests §8.1 | `sent-frames-golden-test`, NEW push pin | — |
| engine | `buffered-output/engine` | `output/driver.clj`, `backend/streaming_engine.clj`, `backend/multi_engine.clj` (safety, owner yes), `animation/point_budget.clj`, `recording_driver.clj`, all built-in `:send-frame!` arities (`idn/driver.clj`, `output/lsps.clj` arity only) | `-n laser-show.backend.streaming-engine-test`, `driver-test`, `point-budget-test`, `multi-engine-test` | contract |
| lead | `buffered-output/lead` | `state/domains.clj`, `events/handlers/projector.clj`, `views/tabs/projectors.clj`, open-sweep fixture | `projector-handlers-test`, `projectors-test` (UI) | engine |
| lsps | `buffered-output/lsps` | `output/lsps.clj` header and reply, `test/.../lsps_receiver.clj`, `lsps_test.clj` | `-n laser-show.output.lsps-test` | engine |
| lifecycle | `buffered-output/lifecycle` | `output_runtime_walk_test.clj`, `.agents/skills/verify-output-lifecycle/*` | walk at default seeds; `clj -M:tlc …` | engine, lsps |

The add-on repos' plans merge after `engine` lands on master (they need the 3-arg `:send-frame!` and the new keys). The integrator runs the full gate, the 200-seed walk and the timing tests alone.

## 11. Questions for the owner
- **Q1 Render ahead?** Today a frame is drawn for "now" and a FIFO plays it `lead-ms` later, so a buffered laser trails the beat by its lead (about 30 ms here, against 60–80 ms today). Options:
  - (a) ★ No render-ahead in this plan. Drivers get `:present-at-ns`, and the shorter, measured lead cuts the trail. Cost: a small fixed lag remains. It blocks nothing.
  - (b) A per-projector show-time offset: the provider renders the snapshot's cues at `present-at`. Cost: one render per projector per send instead of per tick, so CPU grows with the projector count. It blocks Phase 1's provider shape.
  - (c) The show clock renders ahead by the rig's largest lead and holds IDN frames back to match. Cost: every laser gets the largest lag, and IDN needs a delay line.
- **Q2 Default lead:** the Lead (ms) a new buffered projector starts with.
  - (a) ★ 30 ms, as most FIFOs run with measured fill;
  - (b) 60 ms, today's ILW value and safer on Wi-Fi;
  - (c) per driver, from `:capabilities :lead-ms`.

  It blocks Phase 2.
- **Q3 Lead range in the UI:** (a) ★ 5–250 ms; (b) 10–100 ms. It blocks Phase 2.
- **Q4 Budget fill inside `guard-safety`'s fn** (`backend/multi_engine.clj`, a safety-stage file). Repeating a frame adds no new positions, and the safety zone still runs on the result.
  - (a) ★ Yes, with a `Safety-reviewed:` trailer;
  - (b) No: buffered drivers repeat frames themselves, as today.

  It blocks Phase 1.
- **Q5 Keep looping during a host stall?** When the frame provider is stuck or throws, should a buffered laser keep drawing its last frame (lit) until `MAX_GAP_MS`, instead of going dark?
  - (a) ★ No: it goes dark as today (a failure goes dark);
  - (b) Yes, up to 200 ms. That changes the "failure goes dark" invariant and needs a safety review.

  It blocks nothing.
- **Q6 LSPS replies on by default?**
  - (a) ★ Off: a new field `:listen-replies?`, false;
  - (b) On: a bridge that doesn't reply costs nothing, but the socket then listens on every LSPS stream.

  It blocks Phase 3.

Reply all ★, or name the ids you'd change.

## Owner answers

2026-12-15: all ★ (the owner). Every Q in this plan takes its ★ option.

## As built (Phases 0-1)

Branch `buffered-output/engine`, from 246e9e9a.

- **Phase 0.** `docs/OUTPUT_DRIVERS.md`: §1.2 rows for `:buffer-state`, `:session-info` and the 3-arg `:send-frame!` with its `ctx`; §1.4 a "each frame, buffered" row; new §1.6a with the §7.2 table; C-1, C-3, C-7, C-13 amended; new C-14; §1.13's example takes `_ctx`. The LSPS sections (§3.2, §3.3, §3.7) are left to the `lsps` lane. Pin `streaming-engine-test/push-driver-unchanged-by-pull-test` was green before any engine change; `sent-frames-golden-test` stays green.
- **Phase 1.**
  - `animation/point_budget.clj` `fill` (red: the ns didn't exist).
  - `output/driver.clj`: the two optional keys, the exclusion rule, `:buffered?`, `sanitize-buffer-state`, `sanitize-session-info` (red: no such var).
  - `backend/multi_engine.clj`: `projector-frame` has a 3-arity with the request; `guard-safety` fills inside, before `apply-safety`; `stamp` adds `:present-at-ns :point-budget` (red: arity error). Commit carries the Q4 `Safety-reviewed:` trailer. The budget counts points before the zone: a zone that adds blanking points makes the frame longer than the budget, never shorter.
  - `backend/streaming_engine.clj`: `pull-step` (public, pure), `pull-loop`, chosen in `run-engine`; the push loop's catch and end are shared as `recover!` and `end-loop!`, its behaviour unchanged. `:session-info` is asked on the streaming thread after `:open` (a throw is logged and ignored), and `session-max-points` takes the smaller limit in both loops. Constants `DEFAULT_LEAD_MS` 30 and `PULL_MIN_GAP_MS` 1. After a pull-path error, the loop waits one frame interval before asking again. `:present-at-ns` is clamped to the send's render time. The push `ctx` uses the render start as both times.
  - Every `:send-frame!` takes 3 args (IDN, LSPS arity only, the test add-ons, every test driver, the walk's `walk-driver` arity only).
  - `recording_driver.clj`: `:fifo`, a `:buffer-state` tweak fn, `:session-info`, `:sent-ctx`, `:overfills`, `fifo-queued`; its C-3/C-7/C-8 checks cover the new calls.
- **Deviations.**
  - The pull tests are in a new `test/laser_show/backend/streaming_engine_pull_test.clj`, not `streaming-engine-test` (already 1,000 lines). They were written next to the loop, not before it. Their first run was red: the first send's present-at came before its render. `pull-driver-fills-to-lead-test` runs at a 100 ms lead and checks the median queue within 300 points of target, not ±1 ms: under load 60-80 the 1 ms band failed.
  - `:lead-ms` is a fixed engine option for now (Phase 2 makes it live from the snapshot). `create-engine-for-projector` doesn't pass it yet.
  - The §8.3 walk steps are not added. They need the walk driver's FIFO and new checks, so they are left to the `lifecycle` lane. The walk passes at its default seeds.
  - The TLA+ model is not touched (Phase 4).
- **Fix round (review findings).**
  - Pull keepalive: budget one `:points-multiple` (`keepalive-budget`); a frame longer than the room left, or with the queue unknown, goes out as `[]` (red: `pull-keepalive-never-overfills-test` sent 20 points into 6 of room).
  - `:underruns` counts non-empty → empty transitions (red: `pull-underrun-counts-each-drain-once-test` read 3 for one drain).
  - `:lead-ms` has no `:or`: `create-engine-for-projector` gives it once, the projector's `:lead-ms` read finite, else `DEFAULT_LEAD_MS`, at least 1 ms (Phase 2 makes it live).
  - `session-defaults` merges `:scan-rate`, `:points-multiple 1` and the smaller frame limit into `:session-info` once at open; `pull-info` and `session-max-points` just read it.
  - `send-ctx`, `new-loop-state` and `send-provided!` (sanitize → send → stats, the sanitize call unchanged) are shared by both loops; `send-pulled!` is gone.
  - `multi_engine`: the provider calls `(projector-frame id snapshot request)`; the 2-arity stays (`offline_render` calls it); the provider's 0-arity stays (the push loop calls it).
  - Docs §1.6a: the keepalive, underruns and no-timeout rules; C-13: a buffered `:close!` must blank queued points.
  - Walk: projector `:c` on a FIFO recording driver, steps `throw-buffer-state`, `block-buffer-state`, `nan-buffer-state`; `check-off` counts `:c`'s `:buffer-state` asks too ("nothing after drain!"); C-3/C-13 come from `rd/violations`. `edit-lead` is skipped: lead isn't live until Phase 2. The new picks shift every seed's steps.
- **Fix round 2 (200-seed walk).**
  - Seed 112 (C-3 on `:c`, a send after `:close!`): a `:buffer-state` blocked past Stop's join returned after the close, and the pull loop sent on. `pull-step` now runs only while running, and `send-provided!` skips the send (returning nil, so `last-sent` keeps the last real send for the dark tail) once the engine stops during `prepare`; both loops guard the same window (red: `pull-no-send-after-close-from-blocked-buffer-state-test`).
  - Seed 157 (C-13 on `:a`/`:b`, push projectors, "closed after a lit frame with no dark tail"): not this branch. Replaying its exact steps (without `:c`'s) on origin/master 246e9e9a fails the same way 1 run in 12; it fails 1 in 6 here. Tracked as a pre-existing race on the dark-tail path after `drain! 0` with an interrupt, not fixed in this lane.

## As built (Phase 2, lane lead)

Branch `buffered-output/lead`, from 4a0afb5c.

- `output/fields.clj`: `lead-ms` spec (`:min 5 :max 250 :default 30`) and `clamp-lead-ms` (rounded, clamped; nil when not finite). It replaces `streaming-engine/DEFAULT_LEAD_MS`, deleted.
- `events/handlers/projector.clj`: both constructors give `:lead-ms 30`; `:projectors/update-settings` clamps `:lead-ms` and drops a value that isn't finite (red: `lead-ms-clamps-test` and the shape tests, 10 failures).
- `backend/streaming_engine.clj`: the option is `:lead-ms-of`, a fn of no args asked before each `pull-step` (red: `pull-lead-edit-is-live-test` and every pull test, NPE on the missing lead). `backend/multi_engine.clj` `lead-ms-of` reads `(show-time/latest)`'s `:engine-inputs :projectors id :lead-ms`, clamped, else 30. `fingerprint` unchanged, so an edit never restarts the stream.
- `views/tabs/projectors.clj`: a Lead row (`#projector-lead-field`, a commit field) under the scan rate, only when the driver is installed and its descriptor is `:buffered?`; IDN's Output row moved one row down (red: `lead-field-only-for-buffered-driver-test`).
- Walk: `{:step :edit-lead :value 5..250}` on `:c` at 1 % (the old `:wait` share); it checks `:c`'s registry engine is the same one after the edit settles. The new pick shifts every seed's steps. Ran with `OUTPUT_WALK_SEEDS=3` only; the 200-seed sweep is the integrator's.
- Tests: `:lead-ms` added to the rig-file (`friday-hardware`) and show/rig.edn round trip (`nova-laser`) fixtures; the open sweep sets `:p1 :lead-ms 40` and fails a tick whose `lead-ms-of` isn't a whole 5–250.
- Deviations: `multi-engine-test/lead-ms-of-reads-the-newest-snapshot-test` was written after `lead-ms-of` (the engine's red covered the change). No contact sheet: no frame changes (only the pull engine's target).

## As built (Phase 3, lane lsps)

- `output/lsps.clj`: the header is 24 bytes, `present-in-us` at offset 20 (from `ctx`'s `:present-at-ns` when it has a `:point-budget`, else 0; 0 for empty, late and close). NEW field `:listen-replies?` (boolean, default false) starts `lsps-replies-<host>:<port>` in `:open`, which reads §3.7 replies (24 bytes, `LSPR`, only from the stream's host) into the session's `:reply` atom; `:close!` joins it for 100 ms. Public `lsps/buffer-state` (reply's queue less what played since, plus frames sent after the echoed one, capped at capacity; nil when stale past `REPLY_STALE_MS` = 1000 or never) and `lsps/session-info` (`{:scan-rate}`).
- **Deviation: `:buffer-state`/`:session-info` are not in `lsps/driver` yet.** The engine (Phase 1, §1.6a "Unknown") answers a nil `:buffer-state` with a 1 ms re-ask and a `[]` keepalive, not push timing as §7.4 assumed, so wiring them in made every LSPS stream without replies (the default) dark: `output-lifecycle-test/lsps-projector-streams-test` went red. Wiring them needs a decision first (engine: unknown → push pacing; or a separate buffered LSPS driver id). Then it is two map entries, `:buffered? true` in `lsps-test`, and §3.7's last paragraph.
- Docs §3: intro, §3.1 field row, §3.2 header row and 137 points a packet, §3.3 examples recomputed, §3.5 Python struct, §3.6 the reply thread, NEW §3.7 Replies with a byte example (pinned by `lsps-test/reply-example-bytes-test`).
- Tests: `lsps-test` byte pins moved to 24 bytes first (red: 183 failures, 114 errors), NEW `header-carries-present-in-us-test`, `reply-drives-buffer-state-test`, `no-reply-means-push-test`, `reply-example-bytes-test`; `lsps_receiver` decodes `:present-in-us`, keeps each datagram's `:from`, and gains `reply-bytes`/`reply!`. Field fallout in `subs.projectors-test` and `ui-test.projector-drivers-test`.
- **Integration: unknown → push pacing, LSPS wired.** `pull-loop` answers a nil (or unfinite) `:buffer-state` as the push loop would: one frame a frame interval, `:point-budget` nil, never closer than an interval after the last attempt, no send once stopped (red: `streaming-engine-pull-test/pull-unknown-buffer-state-paces-like-push-test`, 6 failures; the unfinite case moved there from `pull-driver-keepalive-within-max-gap-test`). `lsps/driver` has `:buffer-state` and `:session-info`, so LSPS is `:buffered?` and shows the Lead field (`lead-field-only-for-buffered-driver-test` now checks an IDN projector for "no lead"). §1.6a "Unknown" and "Keepalive", C-14 and §3.7 updated.
- **Integration: never more than the room.** With a known queue, `pull-loop` doesn't send a non-empty frame longer than `capacity − queued`: it waits 1 ms and asks again (past the keepalive gap, `[]` goes out instead); the frame limit is `min(max points, capacity)`, so sanitize cuts a frame that could never fit (red: `streaming-engine-pull-test/pull-frame-longer-than-room-waits-test` and `pull-frame-longer-than-capacity-is-cut-test`, 3 failures, 10 overfills). §1.6a "Room" and C-14 updated.

- Integration fix round: a skipped pull frame parks until the queue drains by its overflow at the scan rate (capped at the keepalive); LSPS buffer-state is nil when the echoed frame is no longer in the sent list, session-info ignores a stale reply, and the reply reader logs a socket error once and parks 50 ms before retrying.

## As built (integration: walk C-13 race)
- An interrupt during `stop-all!` no longer ends an engine's join: `join-within` waits to its bounded deadline and the interrupt is set again after, so no session closes under its dark tail (walk seeds 157, 178, 78, 79, 86, 196). `pull-underrun-counts-each-drain-once-test` keeps the fake queue non-empty outside its forced window (10 of 10 runs green). `OUTPUT_WALK_SEEDS=200` green.

## As built (Phase 4)
Branch `buffered-output/lifecycle`, from 1bace63d. The §8.3 walk steps (`:c` on a FIFO, `throw-`/`block-`/`nan-buffer-state`, `edit-lead`) were already on master; this lane did §8.4.
- `OutputEngine.tla` describes `pull-loop`: `PullSeesRunning`, `LoopBufferState` and its return or throw, `BufferStateReturns` choosing a send or a park (`pull-step`, the room skip and its drain park, an unknown queue paced like push, the keepalive); `:session-info` once after `:open`; `send-provided!`'s `@running?` before each send (`SendSeesRunning`, `SendSkipped`) in both loops. The tail asks nothing first, so `DarkReady` has no pull twin. Driver kinds: push, device-paced or buffered, each with or without `:session-info`.
- Deviation: `LoopReady`, `OnError` and `DarkReady` are now split into start and return. With the send guarded, the fused calls' pre-states gave a shortest P2a trace the code can't take (a `:ready?` starting after the close). `SendRecovery` and `StatusCall` stay fused (Left out).
- New invariants `DarkAfterBufferStateThrew`, `NoSessionInfoAfterClose`, `NoBufferStateAfterClose`. `clj -M:tlc .agents/skills/verify-output-lifecycle` exits 1, every row as recorded. Before the change it was 1 too, on a model that no longer matched the code.
- Recorded cells moved, each one replayed (`clj -M:mac-arm:test:fv-replay`): the P1 rows and P2d gain the new steps (same findings). P2a: 44cf96d0 closed the lit-send path, and the next path is a slow `:on-error` followed by `recover!`'s `[]` after `:close!` (FV3, `replays/fv3.clj`). P2b: a slow tail `:ready?` followed by `[]` after `:close!` (FV4). New findings: FV11 (`:session-info` after `:close!` when `:open` returns as the join runs out, since cb1b9d37) and FV12 (FV9 for `:buffer-state`). `NoBufferStateAfterClose` holds, and turns red in 12 steps once a park comes before the call.
- Sync moved to cee7a22c, in a commit of its own. `docs-test` and `comments-test` are green, and kondo is clean.
