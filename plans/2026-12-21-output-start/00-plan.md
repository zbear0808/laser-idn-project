# Output start: stagger the opens, then decide on a dark pre-roll

**Status:** Done (2026-12-22): P1, P3 and Q4 (`411be0e9`) done; Q5 dropped the pre-roll.   **Tier:** 2 (the driver and engine lifecycle: open).   **Last verified against:** `51610bea`
**Depends on:** none   **Related:**
- `plans/2026-12-21-gc-rerun/zgc-tuning.md` §3: broken from rig start under every collector.
- `plans/2026-12-21-gc-rerun/stall-research.md`: options 3 and 5a.
- `plans/2026-12-21-sender-pool/` on branch `sender-pool/plan`: #4.

## Start here
The owner approved three items (2026-12-21): ship ZGC (landed in `51610bea`), a dark pre-roll at rig start, and staggering the pull loops if they wake in herds. This plan holds what measuring them found.
1. **The pull loops don't herd.** No change is needed (§2a).
2. **Starting every output at once breaks the first 10–17 s.** This happens even in an app whose show clock is already warm. Staggering the opens by 100 ms fixes nearly all of it (§2b). A pre-roll only hides what is left, so the plan proposes the stagger first and asks whether a pre-roll is still wanted (Q2).

## 1. Current behaviour (file:line)
- **Every fresh engine starts back to back.** `output-runtime/sync!` (`backend/output_runtime.clj:136`) runs `start-engine!` (`:123`) for each one on the lifecycle thread, and `se/start!` (`backend/streaming_engine.clj:741`) only starts a thread (C-7).
- **Every thread then opens its driver at once.** Each thread's first job is `open-session!` (`streaming_engine.clj:688`), called from `run-engine` (`:728`) with `wait-ms` 0. `open-session!` already parks before `:open` (`timing/park-until … keep-running?`, `:695`), interruptibly. That park is how a reopen waits `REOPEN_MS` (`:29`).
- **What follows the open:**
  - `streaming-loop` or `pull-loop` (`:440`, `:542`) builds frames through `create-projector-frame-provider` (`backend/multi_engine.clj:264`), which sends `latched-frame` while `dark-latch/engaged?` (`:270`);
  - the sanitizer;
  - the driver.
- **When a rig starts,** all of a rig's outputs open within milliseconds of each other: on app start, on rig load, or when Stream is turned on.

## 2. What was measured
Everything ran on Linux (`pop-os`, i7-7700HQ 4C/8T, JDK 25.0.5.1), alone on the machine:
- host `083aa92a` with ZGC (the shipped flags), and the add-on `0ebd960`;
- the add-on's FB4 pull probe: real show clock, real host pull loops, real FB4 TCP sessions, to a loopback peer;
- a scratch copy of the probe, which records each send's start, each frame build and each tick start.

Data: `~/bench/herd/out/` on the box.

### 2a. Herd check: no herd

| N | another send within ±0.25 ms of a send (uniform would be) | ratio | each loop's phase against the tick |
|---|---|---|---|
| 16 | 0.93 (0.48) | 1.9 | fixed, in 4–5 loose clusters |
| 64 | 1.71 (1.92) | 0.89 | fixed, spread over the whole tick |
| 96 | 2.73 (2.88) | 0.95 | drifting (lock strength 0.41), spread |

- **The send starts are evenly spread:** at N=64 and 96, 1.8–9.4 % of sends fall in each 1 ms of the tick (6 % would be even).
- **A frame build takes the same time anywhere in the tick:** median 0.16–0.21 ms. So the first build after a tick doesn't carry the shared compose for the others.
- **So there's nothing to stagger in the loops.** Below the knee, the tail is the send call and wake-up lateness (stall-research E1).

### 2b. Rig start in a warm app
The show clock ran for 20 s first. Then 96 FB4 outputs started with a 30 ms lead, and recording began at the first engine's start.

| start | rep | ticks/s in the window | queue ran empty | consumed max ms | longest send ms | first second at 60 ticks/s |
|---|---|---|---|---|---|---|
| all at once, ZGC | 1, 2 | 42.4, 36.3 (30 s) | 16,930; 40,623 | 752; 966 | 599; 538 | 15 s; 17 s |
| all at once, G1 | 1, 2 | 49.8, 44.0 (30 s) | 7,252; 17,512 | 469; 814 | 282; 592 | 12 s; 13 s |
| all at once, ZGC | 1, 2 | 47.5, 43.8 (45 s) | 17,781; 47,458 | 858; 1,228 | 584; 610 | 18 s; ~18 s |
| **100 ms apart**, ZGC | 1, 2 | **60.4, 60.7** | **46, 34** | **46; 56** | 31; 28 | **0 s** |
| 250 ms apart, ZGC | 1, 2 | 59.3, 60.6 | 238; 0 | 66; 16 | 56; 10 | 0 s (rep 1: a blip at 24–28 s, after the ramp) |

What the start looks like, a second at a time (ticks / longest gap between ticks, ms):
- **All at once:** 9/268, 20/123, 12/183, 17/114 … 52/96, then 60/17 from second 18.
- **100 ms apart:**
  - rep 1: 60/20, 61/17, 59/17 …;
  - rep 2: 61/20, 60/20, 60/25, 60/21, then 60/17.
  - The only slow sends are in the first second (51 and 78 ms), from the first outputs, while the output path is still cold.

**Reading.**
- **The storm is 96 opens and first frames at once, competing for the CPU.** It isn't the collector (G1 is no better), and it isn't a cold show clock, which was warm.
- **Spreading the opens fixes it.** With them spread, the show clock and every output already running stay on time.
- **What's left** is the first second of the first outputs, while the output code is still being compiled.

**Unverified:**
- **IDN (UDP, no handshake):** its start hasn't been measured. The `laser-show.perf.stress-test` live test skips its first 4 s.
- **A cold JVM:** app start, with no warm show clock. The cold-JVM runs (zgc-tuning §3) started everything at once, so the stagger is untested there.

## 3. Reuse / extend

| Existing (file:line) | Use |
|---|---|
| `open-session!`'s park before `:open` (`streaming_engine.clj:695`) | The stagger is that park, with a first wait other than 0. Stop already interrupts it (`keep-running?`) |
| `run-engine`'s `(loop [wait-ms 0] …)` (`:732`) | Its first `wait-ms` becomes the engine's start slot |
| `output-runtime/sync!`'s fresh list (`output_runtime.clj:139-146`) | It numbers the fresh engines and gives each a slot |
| verify-output-lifecycle `OutputEngine.tla` | Already models a wait before `:open` (the reopen), so the stagger adds no new step, only a first wait. To be checked against the spec |

## 4. Changes per namespace
- **`backend/streaming_engine.clj`**
  - `start!` takes an optional first-open delay **NEW** (an `opts` map `{:open-after-ms n}`), stored on the run or passed to `run-engine`.
  - `run-engine` starts its loop at that wait instead of 0.
  - Nothing else changes: the park is interruptible, nothing is sent before a session, and C-13 needs no change, because "a session nothing was sent to" gets no tail.
- **`backend/output_runtime.clj`**
  - `sync!` gives the k-th fresh engine of one sync the slot `k × OPEN_STAGGER_MS` **NEW** (the def, 100 ms), with k counted from 0. So one projector turned on opens at once, and 96 open over 9.5 s.
  - Engines already running aren't touched.
  - An engine that later reopens uses `REOPEN_MS` as now.
- **Status** (`output_runtime.clj:195`, `projector-status`): while an engine waits for its slot it has no session. Its card shows what it shows while opening today (to check: `:opening-since-ns` is set only inside the open loop, so a slot wait would read as not yet opening).
  - **Q3:** show "Starting…" for it?
- **`docs/OUTPUT_DRIVERS.md`:** §1 lifecycle table, the open row (`:94`): opens are spread `OPEN_STAGGER_MS` apart when several projectors start together.

## 5. State placement
- No app state changes.
- The slot is a runtime value: an argument to `start!`, held on the streaming thread.
- Nothing is saved, and nothing enters undo.

## 6. Events and effects
None. `sync!` runs on the lifecycle thread, dispatched by the existing `:sync` command (`output_runtime.clj:163`, `submit-sync!` `:327`).

## 7. Examples and invariants

| sync (fresh engines, in order) | first `:open` of each, after the sync starts |
|---|---|
| `[:p1]` | p1 at 0 ms |
| `[:p1 :p2 :p3]` | 0, 100, 200 ms |
| 96 projectors | 0 … 9,500 ms |
| 96 projectors, Stop at 3 s | the 30 already open stop and send their tails. The 66 still waiting leave their park at once, open nothing and send nothing |
| `[:p1]` while p2 … p96 are still in their slots | p1 at 0 ms |

Invariants:
- No driver call before an engine's slot.
- A stop during a slot means no `:open`, no `:send-frame!` and no `:close!` for that engine.
- An engine with a slot never delays another engine's stop or a `drain!` (`OutputRuntime.tla` "nothing runs after drain!").
- Engines already running don't see the stagger.

## 8. Tests
- `laser-show.backend.streaming-engine-test/staggered-open-waits-for-its-slot` **NEW**: the fake driver's first `:open` comes no earlier than the slot.
- `laser-show.backend.streaming-engine-test/stop-during-slot-calls-no-driver` **NEW**: a stop during the slot leaves no `:open`, `:send-frame!` or `:close!` in the fake driver's log.
- `laser-show.backend.output-runtime-test/sync-staggers-fresh-engines` **NEW**: the slots of `[0 100 200]`.
- `laser-show.backend.output-runtime-walk-test`: a step that starts several projectors at once, and a Stop and a `drain!` during the slots. Then `OUTPUT_WALK_SEEDS=200`.
- `clj -M:tlc .agents/skills/verify-output-lifecycle`: first opens with a nonzero wait, and every row as recorded.
- **Acceptance:** the pull probe's rig start (§2b) at N=96, and the same on IDN with `laser-show.perf.stress-test`'s live rig measured from the start, both with the stagger on master, alone on the machine. Queue-empty sends under 100 a minute, and 60 ticks a second from the first second.

## 9. Alternatives considered
- **A dark pre-roll by itself (the approved item).**
  - It sends dark for the first seconds of each engine, in `create-projector-frame-provider` next to the dark latch.
  - Its catch: it hides the stutter from the audience, but the show clock, the preview and timecode chase stay broken for 10–17 s. It also has to land under the safety-stage rules: TLC on verify-safety-stage, several reviewer lenses, and the scorecard.
  - With the stagger it has only the first second's cold sends left to hide: Q2.
- **Adaptive stagger.** The next engine would open once the previous one has sent its first frame, capped at 250 ms. It is faster on a fast machine and slower on a slow one, but it needs engines to coordinate, and that is a new step in the TLA+ model. A fixed slot needs none.
- **Warm the output path at launch** (encode and send dummy frames to a null driver before any output opens). It would remove the first-second cold sends without a pre-roll. Unmeasured, and it costs CPU at launch.
- **Staggering the pull loops' phases:** not needed (§2a).

## 10. Phases
1. **P1:** the stagger. One lane. It owns `streaming_engine.clj` (`start!`, `run-engine`), `output_runtime.clj` (`sync!`), the tests in §8, the `OUTPUT_DRIVERS.md` row, and the TLC run.
2. **P2** (only if Q2 says so): a dark pre-roll, under the safety-stage rules.
3. **P3:** the acceptance runs (§8), on Linux and the M1, alone on each.

## 11. Questions for the owner
- **Q1. How far apart outputs open when many start together.** A 96-projector rig takes this long to light fully; one projector turned on alone is never delayed.
  - A. 100 ms: 96 outputs in 9.5 s, and 200 in 20 s. ★ It measured clean, 34–46 empty-queue sends against 17k–47k.
  - B. 50 ms: twice as fast to light. Unmeasured, and it may bring part of the storm back on a 4-core machine.
  - C. Adaptive (§9): more work, and a change to the TLA+ model.
- **Q2. A dark pre-roll after the stagger.** With the stagger, the first outputs to open still send a few slow frames in their first second (51–78 ms sends).
  - A. No pre-roll now. Measure the first second after P1, and decide then. ★ It may not be needed, and it costs the safety-stage process.
  - B. 1 s of dark per engine after its open. The safety-stage process applies.
  - C. Warm the output path at launch instead (§9).
- **Q3. What a projector's card says while it waits for its slot.**
  - A. "Starting…" ★ It is honest, and a 9.5 s ramp would otherwise look like nothing is happening.
  - B. Nothing new: it reads as idle until it opens.

Answered (the owner, 2026-12-21: "all star"): Q1 A (100 ms), Q2 A (no pre-roll now; decide after P3), Q3 A ("Starting…").

## As built (P1)
- `streaming-engine/start!` has a 2-arity `[engine open-after-ms]`; `run-engine`'s first `wait-ms` is it. The 1-arity opens at once.
- `output-runtime/OPEN_STAGGER_MS` = 100; `sync!` gives the k-th fresh engine `k × OPEN_STAGGER_MS`.
- Q3 needed no UI change: an engine waiting for its slot has sent no frame, so `projector-status` already reads `:starting`, which the rig strip shows as "Starting…" (`views/components/rig_strip.clj:47`). `stuck?` stays false, since neither `:opening-since-ns` nor `:last-attempt-ns` is set before the open.
- Tests: `streaming-engine-test/open-waits-for-its-slot-test`, `streaming-engine-test/stop-during-the-slot-calls-no-driver-test`, `output-lifecycle-test/projectors-started-together-open-a-stagger-apart-test`. The lifecycle and walk tests' redefs of `se/start!` take the slot.
- TLC: every row as recorded (exit 1, today's known findings). The model needs no change: the park was already there for a reopen, and time isn't modelled; the step table's `OpenSeesRunning` row says so.

## P3: acceptance through the real start path (2026-12-21)
The probe started projectors the way the app does, with `output-runtime/open!` and `submit-sync!`, on `45be46cf`. `OPEN_STAGGER_MS` was set per run, with ZGC and the release flags, alone on each machine.

**FB4, N=96, Linux i7.** 30 ms lead, the show clock warm for 20 s first, a 45 s window from the sync:

| stagger | rep | ticks/s | queue ran empty | consumed max ms | longest send ms |
|---|---|---|---|---|---|
| 0 | 1, 2 | 54.7, 44.8 | 12,936; 20,462 | 606; 686 | 554; 667 |
| 25 ms | 1, 2 | 60.6, 60.6 | 0; 246 | 22; 128 | 20; 105 |
| 50 ms | 1, 2 | 60.6, 60.7 | 1; 0 | 31; 22 | 20; 12 |
| 100 ms | 1, 2 | 59.0, 60.7 | 106; 0 | 83; 18 | 66; 9 |

At 0 the sync had registered only 58–60 of the 96 engines after 300 ms; every stagger had all 96.

**IDN, 200 lasers, to a loopback sink** (`laser-show.test-support.rigs/stress-rig`, the show clock warm for 20 s):

| machine | stagger | the first seconds | ramp to full sends |
|---|---|---|---|
| M1 | 0 | rep 1: clean. Rep 2: 3 s at 52–58 ticks/s, gaps up to 72 ms | 1–3 s |
| M1 | 100 ms | clean, 60 ticks/s, gaps 18–19 ms | 20 s |
| Linux | 0 | one 83 ms gap in the first second, then clean | 1 s |
| Linux | 100 ms | clean, gaps 17–19 ms | 20 s |

**Reading.**
- Any stagger of 25–100 ms removes the FB4 storm. The differences between them are within rep-to-rep noise.
- IDN storms much less: at most 1–3 s of 50-odd ticks a second. There the stagger costs mostly ramp time.
- No run showed slow first-second sends worth a pre-roll.

## 12. Questions after P3
- **Q4. The stagger.** 50 ms measured as clean as 100 ms on FB4, and halves the ramp: 96 projectors in 4.8 s, 200 in 10 s.
  - A. 50 ms. ★ Same benefit, half the wait before the whole rig lights.
  - B. Keep 100 ms.
- **Q5. The dark pre-roll (Q2 said "decide after P3").**
  - A. Drop it. ★ With the stagger, no run left a stutter for it to hide.
  - B. Build it anyway, under the safety-stage rules.

Answered (the owner, 2026-12-22: "go with your recs"): Q4 A, built in `411be0e9` (`OPEN_STAGGER_MS` = 50; `projectors-started-together-open-a-stagger-apart-test` runs its own 250 ms slot, for margin); Q5 A, no pre-roll.
