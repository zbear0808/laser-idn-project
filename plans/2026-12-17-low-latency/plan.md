# Low latency on every output: engines ask for the frame they need

**Status:** Proposed (2026-12-17)   **Last verified against:** `5ad5a88d` (host); laser-show-pangolin-addon `ac3bb0f`, laser-show-ildawave-addon `17e7d23`
**Depends on:** 2026-12-17-latency-bench (the harness, `dev/laser_show/latency_bench.clj`, not on master: P1-bench brings it back from `c35526f1`, with its add-on and mock deps pinned so `encoder-wire-test/one-receiver-in-every-alias-test` holds)   **Supersedes:** none   **Related findings:** latency-bench report §5.1, §5.2, §5.3

Tier 2: it changes how the engines and the show clock meet (the driver and engine lifecycle), and what a buffered driver's `:buffer-state` means (`docs/OUTPUT_DRIVERS.md` §1.6a).

## Start here

The goal: ILDAWave (ILW), FB3 and FB4 answer as fast as IDN, or faster, with one model for every output and no special cases.

**The model.** Every output engine asks for a frame when its device needs one, and the show clock renders when an engine asks.
- A push engine (IDN) needs a frame once a frame interval, as now.
- A buffered engine needs one when its device's queue drops under the lead, as now.
- The difference is the clock: today it ticks on its own 60 Hz grid and the engines take whatever the last tick made. After this plan it ticks when an engine asks, so the frame an engine sends is always fresh. Asks within 2 ms of each other share one tick, and with no engine asking it still ticks every 16.7 ms for the UI.
- Drivers stay simple: they write the frames they're given and report honestly how many points the device still has to play.

There are two changes, in this order:
1. **Honest queues and a small lead** (both add-ons, then the host's default). This alone brings the buffered paths to IDN plus the lead.
2. **The clock ticks when an engine asks** (host). This removes the up-to-a-tick-old snapshot the buffered engines send now.

Nothing else is needed: no extra ticks for presses, no sending frames in pieces, no cutting shapes, no device flush (§9).

**Next is** the [Pangolin decision review's measurement gate](../2026-12-19-playback-latency-review/00-overview.md). Its 60/120 Hz × 30/8 ms control used the unmodified drivers: 8 ms improved median response but starved the FB3 mock and ideal FB4 FIFO. This does not test corrected accounting, establish an 8 ms default, or justify deleting the previously approved held tail. Instrument playable vs held work and the render/refill cutoff before deciding D1/D2 or implementing P2. Neither the 2 ms sharing rule nor a per-scanner timestamp is in itself a CPU budget or a guarantee of fresh input.

## 1. Current behaviour

A change (a cue press, a fader, the beat) waits three times before its first point is drawn:

| Wait | IDN (push) | ILW, FB3, FB4 (buffered) |
|---|---|---|
| 1. Until a tick renders it | the clock parks to its next 60 Hz deadline (`show_clock.clj:316` `run-clock`, `TICK_HZ` at `:38`), then `tick!` renders and publishes (`:197`, `:234`): 0–16.7 ms | the same |
| 2. Until an engine takes that render | the push loop wakes on the tick (`show_time.clj:703` `await-tick`, `streaming_engine.clj:399`) and sends at once: ~0.2 ms | the pull loop takes the newest snapshot (`multi_engine.clj:198`) when the queue drops under the lead (`streaming_engine.clj:459` `pull-step`, `:497` `pull-loop`); that moment is set by the device's drain, not the tick, so the snapshot is 0–16.7 ms old |
| 3. Until the device starts it | the DAC finishes the frame it is drawing: 0–one frame's scan (16.7 ms at 500 points and 30 kpps) | the lead queued on the device (`:lead-ms`, default 30, `output/fields.clj:24`) |

Average to the first point, from the table: IDN ≈ 8.3 + 0.2 + 8.3 ≈ 17 ms; buffered ≈ 8.3 + 8.3 + 30 ≈ 47 ms. These are *unverified* sums; P1's first step measures them.

The device's queue is never empty during a show, dark parts included. While the show is dark the engine sends `[]`, and the drivers fill the queue with blank points paced to the lead (ILW: `laser-show-ildawave-addon/docs/ilw-contract.md` S-6). So going from dark to lit waits the same as any other change.

**Small leads, measured.** 500 points, 30 kpps, one 12 s run each, `36643f7b`, Apple M1 with nothing else busy (load 1.2). Probe: `(lb/run-one path 500 lead 12)` after a 5 s warm-up per path.

| Path | lead | render-to-light p50 / p99 | tick-to-light p50 | modelled device ran dry |
|---|---|---|---|---|
| ILW | 5 | 7.3 / 7.9 | 14.8 | 0 |
| FB4 | 5 | 3.5 / 4.0 | 10.1 | 72 |
| FB3 | 5 | 2.9 / 4.0 | 11.6 | 182 |
| ILW | 8 | 8.8 / 9.4 | 14.9 | 0 |
| FB4 | 8 | 6.5 / 7.0 | 7.5 | 3 |
| FB3 | 8 | 5.6 / 6.3 | 8.6 | 10 |
| FB3 | 15 | 12.9 / 13.4 | 20.4 | 0 |

The engine's own underrun count was 0 in every run: the drivers' estimates said the queue was fine while the device ran dry.

## 2. Root cause

1. **The drivers' queue estimates count points the device can't play yet**, so a small lead runs the device dry and the default lead had to stay large:
   - FB4 adds the points its driver holds back for swap-at-blank to `:queued-points` (`laser-show-pangolin-addon/src/pangolin/flashback/pacing.clj:54`). `hold-size` (`:85`, called at `fb4/connection.clj:67`) holds up to a third of queue and frame: about 300 points (10 ms) of a 500-point frame.
   - FB3 and FB4 record a send when the write returns, not when it starts (`fb3/driver.clj:182`, `fb4/tcp.clj:174`). The device drains through the write (1.7 to 2 ms for FB3) before the estimate does.
   - ILW's board forwards points in blocks of 256 (`ildawave.ilw.pacing/BLOCK`) and holds back a partial block, which the pacer counts as playing: 1 to 4 ms of steady *device − estimate* (report §2).
2. **A buffered engine sends a snapshot it didn't ask for.** The clock's grid and the device's drain run independently, so the frame is up to a tick old when it is sent.
3. **One part belongs to the protocols.** An IDN DAC repeats its last frame when the next one is late; a queue-based device runs dry and goes dark. So a buffered lead must cover the worst send delay. On loopback that is under 3 ms (send gap p99 ≤ 19.2 ms against 16.7, report §2). Wi-Fi, USB and real firmware are unmeasured.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `tick!` (`show_clock.clj:197`) | unchanged: an asked-for tick is one more `tick!`, so there is still one render path |
| `run-clock` (`show_clock.clj:316`) | its park waits for the earliest ask or the 16.7 ms deadline, whichever is first |
| `publish!`, `await-tick`, `frame-signal` (`show_time.clj:615`, `:703`, `:719`) | engines still wait for a tick newer than the one they saw; `frame-signal` gains the ask |
| `pull-step` (`streaming_engine.clj:459`) | unchanged; its `:wake-at-ns` is when the pull loop asks |
| `point-budget/fill`, `guard-safety`, `sanitize-frame` (`point_budget.clj:6`, `multi_engine.clj:100`, `idn/frame_rules.clj:42`) | unchanged: frames are whole and pass every stage in the same order |
| the stats' and status's own intervals (`stats-step` `show_clock.clj:126`, `status-step` `:138`, `show-time/report-interval-ms`) | already time-based, so uneven ticks don't make them more frequent |

## 4. Changes per namespace

### P1: honest queues and a small lead
- laser-show-pangolin-addon `pangolin.flashback.pacing` and `fb4/connection.clj`: the held-back tail and swap-at-blank are deleted (D1). The driver writes every point it is given; `buffer-state` is the estimate alone.
- `fb3/driver.clj:182`, `fb4/tcp.clj:174`: `sent!` gets the time the write started.
- laser-show-ildawave-addon `ildawave.ilw.pacing`: `:queued-points` leaves out the partial block the board holds (`run mod BLOCK`).
- host `docs/OUTPUT_DRIVERS.md` §1.6a: `:queued-points` is the points the device will play without another send.
- host `laser-show.output.fields` (`:24`): the `:lead-ms` default per D2.
- host `dev/laser_show/latency_bench.clj` (first step): add press-to-light (content switched through app state at a random time, measured to the first new point at the device), and dark-to-lit.

### P2: the clock ticks when an engine asks
- `laser-show.animation.show-time` (existing): **NEW** `ask-tick!` `[at-ns]`, which records the earliest pending ask and wakes the clock. `frame-signal` (`:719`) gains `:ask`.
- `laser-show.services.show-clock` (existing, `run-clock` `:316`): parks until the earliest ask, or 16.7 ms after the last tick, whichever comes first; one tick answers every ask due within `SHARE_MS` (**NEW**, 2 ms).
- `laser-show.backend.streaming-engine` (existing):
  - `streaming-loop` (`:399`, push): asks for a tick at its frame deadline, then waits as now. Its 60 fps is then its own, not the clock's.
  - `pull-loop` (`:497`): asks for a tick at `pull-step`'s `:wake-at-ns` less `ASK_AHEAD_US` (**NEW**; its value is set by P2's first step, from `tick!`'s measured p99), then refills from that tick.
- `laser-show.profiling` (`profiler/get-recent-stats TICK_HZ`, used at `show_clock.clj:108`): it counts the last 60 samples as a second; it becomes the last second's samples by time.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:projectors id :lead-ms]` (existing) | document (rig) | the projector settings handler, as now | yes, as now |
| the pending ask (**NEW**) | runtime: a private atom in `show-time`, beside `!snapshot` | engine threads (`ask-tick!`); the clock thread clears what a tick answered | no |

No app state, event or effect is added.

## 6. Events and effects

None. Engines ask the clock directly through `frame-signal`, as they already wait on it.

## 7. Data examples and invariants

**Ticks** (`SHARE_MS` 2, floor 16.7 ms):

| Asks (ms) | Ticks (ms) |
|---|---|
| none | 0, 16.7, 33.3 |
| IDN at 0, 16.7, 33.3 | 0, 16.7, 33.3 |
| ILW at 3, 19.7, 36.3 | 3, 19.7, 36.3 (each within 16.7 of the last, so no floor tick) |
| ILW at 3, 19.7; FB4 at 4, 20.7 | 3 (answers both), 19.7 (answers both) |
| IDN at 0, 16.7; ILW at 8, 24.7 | 0, 8, 16.7, 24.7 |

**Press to light** (*unverified* estimates; P1 and P2 each end with the bench):

| | IDN | buffered |
|---|---|---|
| now (lead 30) | ≈ 17 | ≈ 47 |
| after P1 (lead 8) | ≈ 17 | ≈ 25 |
| after P2 | ≈ 17 | ≈ 16 (the wait for the current frame to end, plus the lead) |

Invariants:
- a tick comes at least every 16.7 ms while the clock runs;
- no two ticks are closer than `SHARE_MS` (2 ms);
- every ask is answered by a tick at or after the time asked, at most `SHARE_MS` later;
- show time is a function of each tick's `now-ns`, never of how many ticks there were;
- frames are whole and go through fill → safety zone → cleaning, as now (C-1, C-14 unchanged);
- a driver's `:queued-points` never counts a point the device can't play without another send.

## 8. Tests

**P1**
- laser-show-pangolin-addon: `pangolin.flashback.fb3.driver-test/sent-at-write-start` and the same for FB4's tcp test (**NEW**). The swap-at-blank tests are deleted with the code.
- laser-show-ildawave-addon: `ildawave.ilw.pacing-test/partial-block-not-queued` (**NEW**).
- Acceptance: the bench at the new default lead, 500 and 1500 points, 3 × 15 s, alone on the machine. No modelled device runs dry, and render-to-light p50 ≤ lead + 1 ms.

**P2**
- `laser-show.animation.show-time-test/ask-shares-within-2ms` and `/floor-tick-without-asks` (**NEW**, a virtual clock, the table above).
- `laser-show.backend.streaming-engine-test/pull-asks-before-refill` and `/push-asks-at-deadline` (**NEW**).
- A step in `laser-show.backend.output-runtime-walk-test`: an ask racing Stop.
- The integrator runs the `OUTPUT_WALK_SEEDS=200` sweep and `clj -M:tlc .agents/skills/verify-output-lifecycle`, since both loops wait differently.
- Tick cost: `tick!`'s time from the frame profiler, with 1 and 4 buffered projectors, before and after.
- Acceptance: the bench's tick-to-light p50 on the buffered paths ≤ lead + 2 ms.

**Hardware:** each phase adds its check to `plans/2026-11-25-manual-checks.md`: the real FB3, FB4 and ILW at the new lead, on Ethernet and on Wi-Fi.

## 9. Out of scope / alternatives considered

- **A tick at once on a press** (the owner's first idea): this only helps IDN, by up to a tick. Under P2 a buffered engine already renders fresh when it next needs a frame. It would add a second reason to tick and an effect on the event path. Revisit only if the bench shows IDN presses are the problem.
- **Emptying the device's queue on a press:**
  - ILW's clear stops output, and the board then waits for 1,280 points (43 ms at 30 kpps) before it plays again (`ilw-contract.md` A.4).
  - FB3 and FB4 have no known command for it (`proj-beyond-fb/fb4-protocol-analysis.md` §5.2).
- **Frames sent in pieces, cutting the old shape at a dark point:** it would beat IDN by a few ms, but it needs a C-1 contract change, an engine-side buffer and a safety review. The Pangolin add-on's swap-at-blank is this same idea inside one driver, and P1 deletes it.
- **A faster fixed clock (120 or 240 Hz):** it helps everything a little but renders every tick whether or not an engine needs it. Asked-for ticks render only when a frame is about to go out.
- **A second render path outside `tick!`, per projector:** it would duplicate show time's step, the routing and the reports. Asked-for ticks reuse `tick!` as it is.
- **IDN wave samples** (IDN-Stream §6.1): this would turn IDN into a queue path with the same lead problem.
- **Rule 12:** refactor in place. The clock's loop and the engines' waits change; `tick!` and the drivers' interface keep their shape.

## 10. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| P1-bench | `low-latency/p1` | `dev/laser_show/latency_bench.clj`, `output/fields.clj`, §1.6a | the bench | none |
| P1-pangolin | laser-show-pangolin-addon `low-latency/p1` | `pacing.clj`, `fb3/driver.clj`, `fb4/tcp.clj`, `fb4/connection.clj` | its unit and interop tests | none |
| P1-ilw | laser-show-ildawave-addon `low-latency/p1` | `ilw/pacing.clj` | its unit tests | none |
| P2 | `low-latency/p2`, one agent, alone on the machine for its timing runs | `show_time.clj`, `show_clock.clj`, `streaming_engine.clj`, profiler stats | the P2 tests, the walk, TLC | P1 |

## 11. Questions for the owner

- **D1. The Pangolin driver's held-back tail.** You chose to keep it on 2026-12-15. It makes the driver switch to a newer frame mid-shape, at a dark point. That is a second way of pacing beside the engine's, and it hides about 10 ms of FB4's queue from the estimate.
  - ★ **a. Delete it.** FB3 and FB4 then switch frames at frame ends, like IDN and ILW. It costs up to a few ms on a change, which the lower lead more than pays back.
  - b. Keep it, and count only the device's points as queued.
  - Blocks P1-pangolin.
- **D2. The default lead for buffered projectors.** The lead is how much is queued on the device: lower is faster, but too low and the laser blanks in gaps.
  - ★ **a. 8 ms**, still settable per projector. FB3 and FB4 ran dry at 8 ms in the probe; P1's fixes should end that, and P1's acceptance checks it. Wi-Fi rigs raise it.
  - b. 10 ms: a little more room for USB and network jitter.
  - c. Keep 30 ms.
  - Blocks P1's last step.

Reply all ★, or name the ids you'd change.
