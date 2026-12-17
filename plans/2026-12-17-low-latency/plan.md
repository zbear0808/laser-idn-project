# Low latency on every output: IDN's latency for ILDAWave, FB3 and FB4

**Status:** Proposed (2026-12-17)   **Last verified against:** `5ad5a88d` (host); laser-show-pangolin-addon `ac3bb0f`, laser-show-ildawave-addon `17e7d23`
**Depends on:** 2026-12-17-latency-bench (the harness, `dev/laser_show/latency_bench.clj`)   **Supersedes:** none   **Related findings:** latency-bench report §5.1, §5.2, §5.3

Tier 2: it changes the engine's pull loop (§1.6a of `docs/OUTPUT_DRIVERS.md`), the driver contract (C-1, C-14) and the show clock.

## Start here

The owner wants ILDAWave (ILW), FB3 and FB4 to answer as fast as IDN does today, and asked whether the fixed 60 Hz show clock is the problem and whether pushing a frame at once when a cue starts would fix it.

- **Short answer:** most of the gap is the lead (15 to 60 ms of points queued on the device), not the protocols. A lead of 5 to 8 ms already works on loopback once two estimate bugs in the add-ons are fixed (§1.3). The 60 Hz clock costs every path, IDN too, up to a tick (16.7 ms) of waiting; ticking at once on a trigger (the owner's idea) removes that for discrete events (presses, cues), and ticking when a buffered projector is about to need a frame removes it for everything else.
- **Phases:** P0 measures *event-to-photon* (not done yet). P1 fixes the add-ons' estimates and lowers the lead (biggest win, smallest change). P2 adds trigger ticks. P3 adds demand ticks for buffered projectors. P4 (optional, beats IDN) sends frames in slices and cuts the current frame at a dark point when a trigger comes.
- **Next is** the owner's answers to §11, then P0.

## 1. Current behaviour

### 1.1 What a change waits for

A change (a cue press, a fader, the beat) reaches the light in four waits. Measured on loopback (latency-bench report §2, `36643f7b`) and in a low-lead probe at the same commit (§1.3):

| Wait | IDN (push) | ILW, FB3, FB4 (buffered, pull) | Where |
|---|---|---|---|
| 1. Until a tick renders it | 0–16.7 ms (avg 8.3) | the same | the clock parks to its next deadline, `show_clock.clj:316` (`run-clock`, `TICK_HZ` 60 at `:38`); `tick!` renders and publishes (`:197`, `:234`) |
| 2. Until the render is taken | the push loop sends right after the tick: ~0.2 ms (`streaming_engine.clj:399`, waiting in `show_time.clj:703`) | the pull loop takes the newest snapshot when the device's queue drops under the lead (`streaming_engine.clj:459` `pull-step`, `:497` `pull-loop`; the provider reads `show-time/latest` at `multi_engine.clj:198`): 0–16.7 ms, set by the phase between the device's drain and the clock | |
| 3. Until the device starts it | the DAC finishes the frame it is drawing (frame mode, `CHUNK_TYPE_FRAME_SAMPLES`, `idn/stream.clj:17`): 0–one frame's scan (avg 8.3 at 500 points) | the lead: the points already queued (`:lead-ms`, default 30, range 5–250, `output/fields.clj:24`) | |
| 4. Until the shape is drawn | one scan of the frame (16.7 ms at 500 points and 30 kpps) | the same | physics |

So buffered = IDN + lead. Waits 2 and 3 have the same shape on both paths (a frame-boundary wait), and wait 1 is shared.

Average event-to-photon to the first point, from the table (an estimate: P0 measures it):

| | IDN | buffered, lead 30 (default) | buffered, lead 5 |
|---|---|---|---|
| now | 8.3 + 0.2 + 8.3 ≈ 17 ms | 8.3 + 8.3 + 30 ≈ 47 ms | ≈ 22 ms |

### 1.2 It is not only dark → lit

The device's queue is never empty during a show. While the show is dark the engine still sends `[]`, and the driver keeps the queue fed with blank points (ILW: blank points paced to the lead, `laser-show-ildawave-addon/docs/ilw-contract.md` S-6), so the first lit frame queues behind a lead of blanks, like any other change. Faders, beat-synced looks, the timeline and motion pay waits 1 to 3 on every frame.

Pushing a frame early when a cue starts removes wait 1 for that press, on every path. It can't jump the device's queue:
- ILW's CLEAR_BUFFER stops output, and the board then waits for `start-floor` points before it plays again: 1,280 points, 43 ms at 30 kpps (`ilw-contract.md` A.4; `ildawave.ilw.pacing/start-floor`).
- FB3 and FB4 have no known command that empties the queue but keeps playing. The "stream stop / flush" label for FB4's `0x0202` is an unverified guess (`proj-beyond-fb/fb4-protocol-analysis.md` §5.2, `fb4-network-protocol-specification.md` §3.2).

### 1.3 Leads below 15 ms (probe, 500 points, 30 kpps, one 12 s run each, `36643f7b`, Apple M1 alone: load 1.2, no busy process)

| Path | lead | motion-to-photon p50 / p99 | tick-to-photon p50 | ideal-FIFO underruns |
|---|---|---|---|---|
| ILW | 5 | 7.3 / 7.9 | 14.8 | 0 |
| FB4 | 5 | 3.5 / 4.0 | 10.1 | 72 |
| FB3 | 5 | 2.9 / 4.0 | 11.6 | 182 |
| ILW | 8 | 8.8 / 9.4 | 14.9 | 0 |
| FB4 | 8 | 6.5 / 7.0 | 7.5 | 3 |
| FB3 | 8 | 5.6 / 6.3 | 8.6 | 10 |
| ILW | 15 | 14.5 / 15.0 | 27.5 | 0 |
| FB4 | 15 | 13.5 / 14.0 | 24.7 | 2 |
| FB3 | 15 | 12.9 / 13.4 | 20.4 | 0 |

Probe: `(lb/run-one path 500 lead 12)` after a 5 s warm-up per path, through `/tmp/lb.sh -i` with the read-only add-on checkouts (report §1). The engine's own underrun count was 0 in every run: the estimates said the queue was fine while the modelled device ran dry.

## 2. Root cause

1. **The lead is set for safety, not need.** 30 ms is the default because the estimates were not trusted. Two estimate bugs make a small lead run the device dry:
   - FB4 counts the points its driver holds back for swap-at-blank as queued on the device (`laser-show-pangolin-addon/src/pangolin/flashback/pacing.clj:54` adds `held`; `hold-size` at `:85` holds up to a third of queue and frame, called with min-write 1 at `fb4/connection.clj:67`). At a 500-point frame that is about 300 points (10 ms) the device doesn't have.
   - FB3 and FB4 record a send after the write returns, not when it starts (`fb3/driver.clj:182`, `fb4/tcp.clj:174`): the device drains for the whole write (1.7 to 2 ms for FB3 here) before the estimate does.
   - ILW's board forwards points in blocks of 256 (`ildawave.ilw.pacing/BLOCK`) and holds a partial block back; the pacer counts it as playing. That is the steady 1 to 4 ms of *device − estimate* (report §2; §1.3's 4.0 ms at lead 5).
2. **IDN tolerates late frames; a FIFO doesn't.** An IDN DAC in frame mode repeats its last frame when the next is late. A FIFO device runs dry and blanks. So a buffered lead must cover the worst send jitter (thread wake-up, GC, the USB or network hop), and IDN's needs none. This one is the protocols'; on loopback the jitter is under 3 ms (send gap p99 ≤ 19.2 ms against 16.7, report §2), on Wi-Fi it is more (unmeasured here).
3. **The clock ticks on a fixed grid.** A change waits for the next tick (wait 1), and a buffered engine takes a snapshot whose age is set by the device's phase (wait 2).

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `pull-step` (`streaming_engine.clj:459`) | unchanged in P1; P3 reads its `:wake-at-ns` to ask for a tick; P4 sizes slices from its `:budget` |
| `show-time/publish!`, `await-tick`, `frame-signal` (`show_time.clj:615`, `:703`, `:719`) | trigger and demand ticks publish through it, so the push loop wakes as today |
| `tick!` (`show_clock.clj:197`) | an extra tick is one more `tick!`; nothing renders outside it |
| `point-budget/fill` (`animation/point_budget.clj:6`), `guard-safety` (`multi_engine.clj:100`) | unchanged: every frame is still filled, clipped and cleaned whole before P4 slices it |
| `frame-rules/sanitize-frame` (`idn/frame_rules.clj:42`) | unchanged, runs on whole frames |
| Pangolin `pacing/blank-cut`, `outbox-step` (`pacing.clj`, after `:85`) | P4 moves this algorithm (a newer frame cuts the old one at its first dark point) into the engine, for every buffered driver |
| the latency bench (`dev/laser_show/latency_bench.clj`) | P0 adds event-to-photon and dark-to-lit to it; every phase's acceptance is a bench run |
| `:show-clock/read` and the effects map (`events/core.clj:828`, `:817`) | P2's new effect sits beside it |

## 4. Changes per namespace

### P0: measure event-to-photon (dev only)
- `laser-show.latency-bench` (existing): a **trigger** at a random time (uniform over a tick) switches the content (a new marker colour) through app state; the metric is from the trigger to the first point of the new content at the device. Cases: lit → lit (a cue change), dark → lit, and a fader (continuous). Leads 5, 8, 15, 30. Reports underruns from the ideal FIFO and the device fakes.

### P1: honest estimates and a small lead (add-on repos, then host)
- laser-show-pangolin-addon `pangolin.flashback.pacing` (existing): `buffer-state` reports only the points on the device; held points are reported apart (**NEW** key `:held-points`, informational). FB3 and FB4 call `sent!` with the time the write started.
- laser-show-ildawave-addon `ildawave.ilw.pacing` (existing): `:queued-points` less the partial block the board holds (`run mod BLOCK`).
- host `laser-show.output.fields` (existing, `:24`): `:lead-ms` default per D3.
- host `docs/OUTPUT_DRIVERS.md` §1.6a: "queued" means points the device will play without another send.

### P2: trigger ticks (the owner's idea)
- `laser-show.services.show-clock` (existing): **NEW** `wake!` `[]`: the clock thread ticks at once instead of at its deadline, unless it ticked under `MIN_TICK_GAP_MS` (**NEW**, 2 ms) ago; the grid's phase is kept (the next scheduled tick still comes at its deadline, skipped if within the gap).
- `laser-show.events.core` (existing, `:817`): **NEW** effect `:show-clock/wake` (no payload), which calls `wake!` after `:state` is written.
- Handlers that return it: `handle-grid-trigger-cell` (`events/handlers/grid.clj:29`), `:vibe/press` (`events/handlers/vibes.clj:143`), and the cue start and stop handlers the input router reaches (`events/handlers/triggers.clj:43`). P2's first step lists them all with `file:line`.

### P3: demand ticks for buffered projectors
- `laser-show.backend.streaming-engine` (existing, `pull-loop` `:497`): when `pull-step` says the next refill is at `:wake-at-ns`, the loop asks the clock for a tick `TICK_AHEAD_US` (**NEW**, 1,000 µs, *unverified*: P3's first step measures `tick!`'s p99) before it, through a **NEW** engine option `:request-tick` (a fn of the time wanted), then refills from that tick.
- `laser-show.services.show-clock` (existing): **NEW** `tick-at!` `[at-ns]`: a tick at at-ns, merged with any other request or scheduled tick within `MIN_TICK_GAP_MS`.
- `laser-show.backend.multi-engine` (existing, `create-engine-for-projector` `:223`): passes `show-clock/tick-at!` as `:request-tick`. (multi-engine already requires the clock's snapshot through `show-time`; the fn is passed in, so `backend/` doesn't require `services/`.)
- Step one audits `tick!`'s callees for anything that counts ticks as time (a counter where a duration was meant), since ticks stop being evenly spaced.

### P4 (optional, D1): slices and a cut at a dark point
- `laser-show.backend.streaming-engine` (existing): the pull loop keeps the unsent rest of the last whole frame (**NEW** loop state `:pending`), sends slices of `max(budget, :min-write)` points (**NEW** `:session-info` key `:min-write`; FB3 383), and takes a new frame only when `:pending` is empty or, on a trigger tick, at `:pending`'s first dark point.
- `docs/OUTPUT_DRIVERS.md` C-1 and C-14: a buffered driver's `:send-frame!` gets slices of one continuous stream; only a slice that starts a frame has the dark first point. Every frame is still filled, clipped and cleaned whole first.
- laser-show-pangolin-addon: the outbox and its held tail go (D4).

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:projectors id :lead-ms]` (existing) | document (rig) | the projector settings handler, as today | yes, as today |
| show clock wake and tick requests (**NEW**) | runtime: the clock's private atom beside `!loop` (`show_clock.clj`) | `wake!` (event thread, through the effect), `tick-at!` (engine threads) | no |
| `:pending` (**NEW**, P4) | runtime: the pull loop's local state (`new-loop-state`, `streaming_engine.clj`) | the engine thread | no |
| `:held-points`, `:min-write` (**NEW**) | the driver's `:buffer-state` / `:session-info` | the driver | no |

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:grid/trigger-cell` | yes | `events/handlers/triggers.clj:75`, the grid view | handler pure; adds `:show-clock/wake` |
| `:vibe/press` | yes | `triggers.clj:43`, `vibes.clj:29` | the same |
| `:show-clock/wake` | **NEW** effect | those handlers | effect, event thread, non-blocking |

## 7. Data examples and invariants

**Trigger tick** (60 Hz grid at 0, 16.7, 33.3 ms; `MIN_TICK_GAP_MS` 2):

| wake! at | ticks |
|---|---|
| none | 0, 16.7, 33.3 |
| 5.0 | 0, 5.0, 16.7, 33.3 |
| 1.0 | 0, 16.7 (1.0 is within 2 of 0: no extra tick) … |
| 15.5 | 0, 15.5, 33.3 (16.7 is within 2 of 15.5: skipped) |

**Demand tick** (one buffered projector, lead 5, 500-point frames, its refills at 3, 19.7, 36.3 ms):

| | ticks | snapshot age at refill |
|---|---|---|
| now | 0, 16.7, 33.3 | 3.0 every time |
| P3 | 0, 2.0, 16.7, 18.7, 33.3, 35.3 | 1.0 |

**Slices and a cut** (P4; one 500-point frame A queued at lead 150 points, dark points of A at 0, 200, 350; a trigger at A's point 120):

| | what goes next after the trigger |
|---|---|
| now | A's rest (380 points), then B |
| P4 | A's points 120–199, then B from its point 0 (B's first point is dark) |

Invariants:
- every point a driver gets was in a frame that went through fill, the safety zone and the cleaning step, in that order (C-1, C-14);
- a cut lands only on a point that is dark in the frame;
- ticks are at least `MIN_TICK_GAP_MS` apart;
- an engine never sends more than the room (C-14, unchanged);
- show time stays a function of the tick's `now-ns`, not of the tick count.

**Targets** (loopback, P0's event-to-photon p50, against IDN's at the same commit):

| after | buffered | IDN |
|---|---|---|
| P1 (lead 5–8, no underruns) | IDN + 5 ms | unchanged (≈ 17) |
| P2 (discrete triggers) | ≈ 13 | ≈ 9 |
| P3 (continuous content age) | ≈ lead + 1 | unchanged |
| P4 (trigger to a dark point) | ≈ lead + a few ms | unchanged |

All *unverified* until P0 runs.

## 8. Tests

- P0: the bench run itself (dev, no test var), quoted in the plan with its `Machine:` line.
- P1, laser-show-pangolin-addon: `pangolin.flashback.pacing-test/buffer-state-leaves-out-held` (**NEW**), `pangolin.flashback.fb3.driver-test/sent-at-write-start` (**NEW**), the same for FB4's tcp test; laser-show-ildawave-addon: `ildawave.ilw.pacing-test/partial-block-not-queued` (**NEW**). Acceptance: the bench at lead 5 and 8, 500 and 1500 points, 3 × 15 s, zero ideal-FIFO underruns, alone on the machine.
- P2: `laser-show.services.show-clock-test/wake-ticks-at-once` and `/wake-keeps-the-gap` (**NEW**, a virtual clock, the table above); `laser-show.events.grid-handlers-test/trigger-wakes-the-clock` (**NEW**).
- P3: `laser-show.backend.streaming-engine-test/pull-asks-for-a-tick-before-refill` (**NEW**); a step in `laser-show.backend.output-runtime-walk-test` for a demand tick racing Stop; the `OUTPUT_WALK_SEEDS=200` sweep; `clj -M:tlc .agents/skills/verify-output-lifecycle` (the pull loop gains a wait); the frame profiler's tick cost before and after, with 4 buffered projectors.
- P4: `laser-show.backend.streaming-engine-test/slices-join-to-the-frame` and `/cut-only-at-dark` (**NEW**, property over random frames: the concatenated slices equal the frames' points up to each cut, and each cut is on a dark point); the add-ons' interop tests against the mock.
- Hardware: each phase adds its check to `plans/2026-11-25-manual-checks.md` (the real FB3, FB4 and ILW at the new lead, on Ethernet and Wi-Fi).

## 9. Out of scope / alternatives considered

- **IDN wave samples** (IDN-Stream §6.1, chunk type 0x01): would turn IDN into a FIFO path with the same lead problem; IDN is the target, not the problem.
- **Emptying the device queue on a trigger:** ILW's restart costs 43 ms (§1.2), FB3 and FB4 have no known command.
- **A 120 Hz or 240 Hz base clock:** halves wait 1 for everything, but doubles or quadruples the render cost for every projector; trigger and demand ticks only tick when something gains.
- **Rendering each projector's frame outside `tick!`, for its `:present-at-ns`:** a second render path beside `tick!` (it steps show time, routes, reports). Demand ticks get the fresh content through the one path. Rendering show time for `:present-at-ns` (so the beat lands on time on a laser with a lead) is a separate decision, left for later.
- **Refactor, not replace (rule 12):** the pull loop and the show clock are refactored in place.

## 10. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| P0 | `low-latency/p0` | `dev/laser_show/latency_bench.clj` | the bench | — |
| P1-pangolin | laser-show-pangolin-addon `low-latency/p1` | `pacing.clj`, `fb3/driver.clj`, `fb4/tcp.clj`, `fb4/connection.clj` | its unit and interop tests | P0 |
| P1-ilw | laser-show-ildawave-addon `low-latency/p1` | `ilw/pacing.clj` | its unit tests | P0 |
| P2 | `low-latency/p2` | `show_clock.clj`, `events/core.clj`, the trigger handlers | show-clock and handler tests | P1 |
| P3, P4 | one long-lived agent, alone on the machine | `streaming_engine.clj`, `multi_engine.clj`, `OUTPUT_DRIVERS.md` | engine tests, the walk, TLC | P2 |

## 11. Questions for the owner

- **D1. Cut the current frame when a trigger comes (P4)?** Today a new look starts when the shape being drawn finishes; a cut starts it at the next dark point of that shape, a few ms sooner, but the old shape is left part-drawn for that one frame.
  - ★ **a. P4 after P1–P3, cutting only on triggers.** Most of the gain comes first; the contract change waits for numbers.
  - b. Never cut (stop after P3): IDN-like, the shape always finishes.
  - c. Cut on every new tick: the fastest, but shapes are often part-drawn.
  - Blocks P4.
- **D2. Trigger ticks: which inputs?**
  - ★ **a. Presses only** (grid cells, vibe keys, cue start and stop, from any input): they are the moments the crowd sees.
  - b. Every input event, faders included: faders go through the input store, not events, so this needs a second path.
  - Blocks P2.
- **D3. The default lead.**
  - ★ **a. 8 ms for every buffered driver**, kept as a per-projector setting: at 8 the probe's ILW ran clean and FB3 and FB4 ran dry 10 and 3 times in 12 s, which P1's fixes should end (P1's acceptance checks it); Wi-Fi users raise it.
  - b. Auto: measure the send jitter per session and set the lead to its p99.9 plus a margin. More code, safer on Wi-Fi.
  - c. Keep 30.
  - Blocks P1's last step.
- **D4. The Pangolin driver's held-back tail** (you chose to keep it, 2026-12-15). It is the driver doing P4's cut itself, and it costs about 10 ms of FB4's margin.
  - ★ **a. Count it honestly in P1, delete it in P4** when the engine cuts for every driver.
  - b. Delete it in P1 (FB3 and FB4 then switch frames only at frame ends until P4).
  - Blocks P1-pangolin.
- **D5. A safety review of P4.** The stages don't move and no light goes anywhere new (a cut joins two dark points), but the wire's point order changes at a cut. ★ Treat P4's commits as safety-reviewed with your yes at P4's start; or say it needs none.

Reply all ★, or name the ids you'd change.
