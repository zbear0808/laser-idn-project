# Sender pool: fewer sender threads, run in deadline order (find out first)

**Status:** Approved for experiments (2026-12-21: E1-E5)   **Last verified against:** `083aa92a` (host), add-on `76e8135`
**Depends on:** none   **Supersedes:** none   **Related findings:** gc-rerun `stall-research.md` option 5 and 5a, E1, E2, E5; tick-cost-review 06 F3 and D5; stress-200 03 #3; add-on `docs/reviews/2026-12-21-frame-gen-jitter/03-engine-permits.md`

## Start here

The idea: replace about two OS threads per projector (the host's streaming engine and the FB4 add-on's `fb4-io-tcp-*`) with a pool of K ≈ physical cores workers for all buffered outputs, which always runs whichever output's queue runs dry first, plus one selector thread for every FB4 session's replies and keepalives.

The owner isn't sure it helps much, and neither am I. So this plan is mostly how to find out, cheaply first:
- §2 says where the tail comes from today and the most a pool could remove.
- §2a is the measuring method and the decision rule, fixed before any run.
- §2b is five experiments, in order, each with what kills the idea. Each one is bench code or a flag; `src/` stays as it is.
- §4–§10 sketch the real design only deep enough to price it.

Nothing has run for this plan yet. **Next is E1** (§2b): measure thread counts, context switches and run-queue wait on today's master. It needs one probe change and no new arm. Another session is running the herd probe (option 5a, `~/bench/herd/` on the Linux box). Read its result before E2.

Terms:
- **Consumed:** lead − what the device FIFO still holds when a write ends. Its floor is about 2.8 ms (01-audit §3).
- **Gap:** a send that found the queue empty.
- **Knee:** the largest N that still holds 60 ticks a second with no gaps.
- **Turn:** one pass of an engine's loop, run on a pool worker.

## 1. Current behaviour (file:line)

- **One OS thread per engine.** `start!` (`backend/streaming_engine.clj:741`) starts `worker/daemon-thread` (`common/worker.clj:9`) at `:759`, named `output-streaming-<id>` or `idn-streaming-<id>` (`:628`). `run-engine` (`:728`) opens a session, then runs `pull-loop` (`:542`) for a driver with `:buffer-state`, or `streaming-loop` (`:440`) otherwise.
- **The pull loop.** Each pass asks `:buffer-state`, then `pull-step` (`:504`) picks one of three things: a send with a budget, a keepalive, or a park until the queue drains to lead − 1 ms (`:616`, `timing/park-until`).
  - A send runs the frame provider (`multi_engine.clj:264` `create-projector-frame-provider`: calibration, then the safety zone), then `send-provided!` (`:388`), whose `frame-rules/sanitize-frame` call is at `:390`, then `:send-frame!` (`:273`).
- **The push loop (IDN).** Every IDN engine waits on the show clock's one monitor: `await-tick` (`animation/show_time.clj:709`) and `wake-waiters!`' `notifyAll` (`:724`). They all wake on the same tick, a herd by design (stall-research E5).
- **Stop.**
  1. `stop-all!` (`:794`) clears `:running?` under `:stop-deadline`'s lock (`stop-engine!`, `:782`) and wakes the frame-signal.
  2. It joins each thread with `join-until` (`:633`) until one `STOP_JOIN_MS` deadline. Before its thread ends, each engine sends its dark tail (`send-dark-tail!`, `:350`, C-13).
  3. Then `close!` (`:775`) runs `:close!` on an `output-close-<id>` thread (`close-session!`, `:654`).
- **Status.** `output-status` (`output_runtime.clj:298`) reads each engine's `Thread` state (`thread-state`, `:225`), and `stuck?` (`:170`) calls a driver stuck after `STUCK_MS` (`:26`).
- **The FB4 add-on** (`laser-show-pangolin-addon`, read-only here):
  - `send-frame!` (`src/pangolin/flashback/fb4/tcp.clj:223`) takes the session's `ReentrantLock` (`:232`), reads, encodes and seals, then `transport/write!` (`tcp_transport.clj:100`).
  - `open` starts one `fb4-io-tcp-<host>` thread per session (`tcp.clj:445`) that loops `io-step!` (`:287`). Each pass, `receive!` (`tcp_transport.clj:121`) waits up to `:read-ms 10` (`tcp.clj:36`) on the session's own read selector, then the idle blank and the keepalive run under `tryLock`.
  - At N=128 that is 12,800 wakeups a second while streaming.
- **The contract says one thread.** C-3 says the driver calls are "only called from that projector's streaming thread", and C-7 names that thread (`docs/OUTPUT_DRIVERS.md:170`, `:174`). §1.4 says "Each projector has its own thread, so a driver that blocks only stalls its own projector".
- **The model and the walk test.** `verify-output-lifecycle` models one streaming thread per engine, with `JoinEnds` and `joinGaveUp`. `laser-show.backend.output-runtime-walk-test` (`test/laser_show/backend/output_runtime_walk_test.clj:680`) drives real engines on their threads.
- **Thread counts.** The pull probe runs 65, 209, 305 and 401 threads at N = 16, 64, 96 and 128: about 3 per projector, counting the probe's own peer thread. Production has about 2 per projector (stall-research E2).

## 2. Root cause, and the size of the prize

All numbers below are from the Linux i7-7700HQ (4 cores, 8 threads), ZGC, the add-on's pull probe, 60 s windows. "Send call" is the whole of `:send-frame!`, and the probe counts all of it as consumed (`pull_probe.clj:135-148`).

| N | run | consumed p99.99 / max ms | send-call max ms | canary wake-late max ms | longest safepoint ms | ticks/s | process cores |
|---:|---|---|---:|---:|---:|---:|---:|
| 64 | zgc-tune lead 20 | 4.8 / 8.2 | 4.1 | 3.2 | ≤ 2.2 | 60.5 | 1.89 |
| 96 | ab-wc lead 30, 2 runs | 8.6 (median of 4) / 11.8, 13.8 | 9.4, 8.8 | 4.5, 6.0 | 1.1, 1.6 | 60 | ~3 |
| 96 | zgc-tune lead 20, rep 1 | 8.0 / 14.2 | 11.1 | 4.6 | 1–3 | 60.5 | 2.85 |
| 96 | zgc-tune lead 20, rep 2 | 25.9 / 42.4 (84 gaps) | 29.0 | 8.7 | 1–3 | 60.6 | 3.09 |
| 128 | zgc-tune lead 20, 2 reps | 19.9, 16.8 / 39.5, 40.8 | 29.6, 24.4 | 9.6, 6.1 | ≤ 4.9 | 60.2 | 4.14, 4.18 |

Sources: `~/bench/zgc-tune/log/zgc-n{64,96,128}-lead20-r*.log` (the `pull n=` lines), stall-research E1, results.md workload 2.

**Where the tail comes from.** Below the knee, the worst consumed is the 2.8 ms floor, plus a late wake (≤ 6 ms), plus a slow send call (≤ 9 ms, against a send p99 of 0.3–0.7 ms). GC adds ≤ 1.6 ms.
- The loopback peer's socket buffer is far from full, so a long send is the thread being descheduled, not the socket. That is inferred (stall-research E1), not measured: no run has recorded context switches.
- Two reps of the same arm differ 3× (rows 3 and 4). That variance is the main obstacle to measuring anything here.

**What a pool could remove, at most.**

| Part of the tail | A pool removes it? | Why |
|---|---|---|
| A send descheduled by our own runnable threads (send max − ~1 ms) | Yes, if runnable threads ≤ hardware threads | K workers, the show clock, one io thread and GC fit in 8 logical CPUs, so a started send runs to its end |
| Wake-late from run-queue contention | Partly | It becomes queue wait in the pool. Deadline order helps only when deadlines differ. Phase-locked engines (5a) have equal deadlines, and EDF (earliest deadline first) is then just FIFO |
| The 2.8 ms floor (1 ms low-water, held tail, build and encode) | No | It is the design |
| Safepoints (≤ 1.6 ms below the knee) | Slightly | "Leaving safepoint" grows with the thread count (E2: over 1 ms in 98–126 safepoints a minute at N=128 under G1). ZGC's are short already |
| GC's concurrent threads, other processes, interrupts | No | Outside the pool |
| Timer granularity | No | Linux hrtimer is fine (50 µs slack). Windows may round to 1–15.6 ms (unverified), and no pool fixes that |
| Running out of CPU at the knee | Only overhead | It saves what threads cost (switches, 12,800 io wakes a second, about 0.15–0.23 cores of `fb4-io` at N=96–128). It can't add CPU |

**Upper bounds** (all unverified, to be replaced by E1's numbers):
- **N=96, a typical rep:** max ~13 ms, against a pool's floor of about 2.8 + 1.6 + ~1 ≈ 5.4 ms. So at most ~8 ms off the max and ~3–5 ms off p99.99 (8.6 ms today). In lead terms, 20–30 ms could become perhaps 10–15 ms.
- **N=96, the bad rep (42 ms max):** up to ~35 ms more, if all of that is preemption. Nobody knows that it is.
- **At the knee (N=128):** overhead savings of perhaps 0.3–0.5 of ~4.2 cores, so the knee moves ≤ ~10% (128 → ~140).
  - Compare: the add-on's primitive-samples change alone took N=96 from 55.5 ticks/s at 4.36 cores (`ab-sem.out`) to 60.5 ticks/s at 2.85 cores (zgc-tune). Less CPU per frame moves the knee much more than a pool can.
- **Below about half the logical CPUs (N ≤ 64):** nothing to win. The tail there is ≤ 8 ms, and the floor and GC are most of it.

**What the permits A/B already says** (`03-engine-permits.md`; raw data in `~/bench/ab-sem.out`):
- **The setup:** host `eaa9be5d`, before the samples change, so N=96 was already past the knee then (55.5 ticks/s). A fair `Semaphore` of k=7 around each engine's frame build, and a second one around its send (`pull_probe.clj:116`, `:221`).
- **The show clock was protected:** its worst tick fell from 102–468 ms to 31–50 ms.
- **Gaps went up where it mattered:** at N=96 they rose from 553 to 8,707 a minute.
- **Past the knee, neither setting was usable.**
- **It can't tell us** what a real pool does:
  - All N threads stay, so the OS's switch and wake costs stay.
  - A fair semaphore hands each permit to a thread that is parked, so the permit sits idle until the OS schedules that thread (a convoy). A pool worker that is already running takes the next turn with no wake.
  - Each send acquires twice and queues behind everyone in between.
  - There is no deadline order.
- **So it is a pessimistic proxy.** A win under permits would be strong support for a pool. A loss kills nothing. It ran on an old host past its knee, so it says nothing about today's N=96.

### 2a. Measurement method (fixed before any run)

**First, fix what in the probe isn't production** (bench only):
- **The peer.** It starts a thread per connection (`pull_probe.clj:79-95`), N threads that production doesn't have. Make it one NIO selector thread, the same in every arm.
- **Timestamps.** Record each send's start time as a 4th slot (today `[headroom duration points]`, `:109`), so outliers can be lined up with the scheduler data.
- **Per-engine wake-late.** Wrap `timing/park-until` with `with-redefs`, for `output-streaming-*` threads only, and record actual wake − target.
- **Warm-up of 30 s.** Rig start is broken for ~6 s under every collector (zgc-tuning §3).
- **Slot array.** Size it for 10 min: N=128 needs ~220 MB of longs.

**Metrics, per run:**

| Metric | Source | Why |
|---|---|---|
| consumed p99.9, p99.99, max | probe | the quantity the lead must cover. p99.99 is primary, max secondary (a single sample) |
| gaps a minute | probe | what the audience sees |
| send-call p99, max | probe | the part a pool targets |
| wake-late, per engine and canary (p99.9, max) | probe | the other part |
| voluntary and nonvoluntary switches a second, by thread role | `pidstat -t -w 1` (installed on the box) and `/proc/<pid>/task/*/status` at the window's ends | preemption count |
| run-queue wait a second, by role, at 10 Hz | `/proc/<pid>/task/<tid>/schedstat` field 2 (readable on the box; `comm` gives the role) | the time a pool could reorder or remove |
| thread count, process cores and cores by role (carrier threads for virtual threads) | probe | overhead |
| show-clock tick p50/p99/max, ticks/s | probe | the pool must not starve it |
| safepoint max and "Leaving" > 1 ms a minute | `-Xlog:safepoint` | thread-count cost |
| CPU frequency every 10 s | `/sys/devices/system/cpu/cpu*/cpufreq/cpuinfo_avg_freq` | the laptop throttles: a candidate for the rep-to-rep spread |
| M1 and Windows | JFR `jdk.ThreadContextSwitchRate`, canary | no `/proc` there (that event is unverified on macOS) |

**Runs:**
- 10 minutes each, after the 30 s warm-up. At N=96 that is ~3.5M sends, so p99.99 rests on ~350 samples.
- One fresh JVM per run, ZGC plus the release flags.
- Arms interleaved ABBA BAAB in one session.
- Each run waits for no other `java` above 25% CPU (the gate in `~/bench/herd/run.sh`) and logs the machine's load. The laptop stays on AC power.
- N = 64 (below the knee, the "no harm" check), 96 (near it) and 128 (at it), at lead 20. The knee sweep (N = 80…144 in steps of 16, lead 30) runs only for an arm that passes at 96.

**Statistics:**
- The unit is the run. Minutes within a run are correlated, through the JIT, the heap and where threads land.
- Per arm: the median over runs of per-run p99.99.
- Between arms: the Hodges–Lehmann shift, with a 95% CI from a cluster bootstrap (10,000 resamples of runs within each arm, then of minutes within each run), and an exact permutation p-value as a check.
- Gaps: a permutation test on per-run counts.
- **Pilot:** E1's 4 baseline runs at N=96 give the run-to-run SD. Reps per arm are then however many keep the CI half-width ≤ 1.5 ms, capped at 8.
- **Screen:** each new arm first gets 10 interleaved 60-s runs at N=96. An arm that is worse there, on medians, is dropped without long runs.

**Decision rule** (★ values; the owner sets them in Q1):
- **Worth the real design only if** the EDF prototype (E5) beats both the baseline and the virtual-thread arm (E3) on either:
  - median p99.99 consumed at N=96 drops by ≥ **3 ms**, with the CI excluding 0; or
  - the knee moves by ≥ **2 steps of 16** (about +25%, e.g. 128 → 160).
- **And it does no harm:**
  - at N=64, the CI's upper bound is ≤ +1 ms;
  - the show-clock tick p99 is no worse;
  - gaps are no worse at any N.
- **An arm is dead** when its CI includes 0 and its upper bound (the most it could gain) is < 1.5 ms.

### 2b. Experiments, cheapest first

| # | What | Code | Kills the idea if | Machine time (unverified) |
|---|---|---|---|---|
| E1 | **Measure today:** threads, switches, run-queue wait, wake-late and outlier times, on master + ZGC; no new arm | §2a probe changes only | At N=96, pull-loop threads have < 1 nonvoluntary switch per 1,000 sends, the 10 Hz run-queue wait never passes 2 ms in the minutes with consumed outliers, and the bad reps show no more of either than the good ones. Then the tail isn't our threads fighting, and below the knee the prize is ~0: test only N ≥ 112 from here on | 3 N × 4 reps × 10.5 min ≈ 2 h |
| E2 | **Permits rerun** on master + ZGC (`BENCH_PERMITS` 4 and 7), plus a stagger arm if the herd probe (5a) finds phase-locked loops | none new | Can only support the idea (see §2). A loss moves on to E3. A stagger arm that matches the best pool arm later means staggering, not a pool | screen, then 3 arms × 2 N × 4 × 10.5 min ≈ 4 h |
| E3 | **Virtual threads, a pool of K carriers with no contract change:** the probe redefines `worker/daemon-thread` for `output-streaming-*` to `Thread.ofVirtual`, with `-Djdk.virtualThreadScheduler.parallelism` = 4 and 7; `fb4-io` stays on platform threads; JFR `jdk.VirtualThreadPinned` on | ~15 bench lines | Neither K beats the baseline per §2a at 96 or 128. The main mechanisms (fewer runnable OS threads, no preemption mid-send) are the same as a pool's, so the EDF pool would most likely lose too. Check first that VT parks wake on time (per-engine wake-late): timed parks go through the JDK's own unparker (unverified) | screen, then 3 arms × 3 N × 6 × 10.5 min ≈ 9.5 h |
| E4 | **One FB4 selector thread:** the probe redefines `tcp/io-loop` (`tcp.clj:311`) to register the session with one bench thread. That thread selects over every channel, runs `io-step!` for the ready ones with a 0–1 ms read, and checks keepalives and beacons every 10 ms | ~80 bench lines | `fb4-io` cores and consumed don't move (CI includes 0). This half is add-on-only, so it can be kept or dropped on its own | 2 arms × 3 N × 6 × 10.5 min ≈ 6.3 h |
| E5 | **The EDF prototype:** K platform workers take turns from a queue ordered by due time (the head's `:wake-at-ns` from `se/pull-step`); a turn is buffer-state → pull-step → build → send; with and without E4's selector. No stop or close: bench only | ~200 bench lines | It doesn't beat E3's best arm by the decision rule. Then deadline order adds nothing, and the choice is virtual threads or nothing | 4 arms × 3 N × 6 × 10.5 min ≈ 12.6 h |

- **Why this order:** E1 measures the bound before anyone builds anything. E2 is free. E3 is the cheapest pool. E5 is the only one that needs real design work.
- **Running them:** E3–E5 can share baselines in one interleaved block.
- **Total:** ~25–35 h of quiet Linux time, overnight runs.
- **The M1** gets E1 and the winner of E3–E5, when its `Machine:` line says it is alone.
- **Windows** gets the same, on the owner's box (Q2). Start with an idle canary run there: if the canary is ≥ 1 ms late at p99 with nothing running, the floor is the timer and no pool fixes it.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `se/pull-step` (`streaming_engine.clj:504`, public) | the E5 prototype's and the real design's decision of what to do next; unchanged |
| the pull probe (`pull_probe.clj:219` `pull-run!`, canary `:153`, `gated` `:116`) | the harness for E1–E5 |
| `create-projector-frame-provider` (`multi_engine.clj:264`) | runs inside a turn, unchanged, so calibration → safety zone → sanitize → driver keeps its order |
| `send-provided!`, `recover!`, `end-loop!`, `send-dark-tail!` (`:388`, `:403`, `:431`, `:350`) | their bodies become turn steps, with no change of logic (P1) |
| `close-session!` (`:654`) and `output-close-<id>` | unchanged; C-4's close under a stuck call still works |
| `stuck?` (`output_runtime.clj:170`) | unchanged; it reads `:last-attempt-ns`, not the thread |
| `verify-output-lifecycle`, `output-runtime-walk-test`, `sent_frames_golden_test.clj` | the pins recorded before P1 |

## 4. Changes per namespace (real design, a sketch, only after §2b passes)

- **`laser-show.backend.streaming-engine`** (existing). **P1:**
  - `pull-loop` (`:542`) and `streaming-loop` (`:440`) become turn fns, NEW `pull-turn` and `push-turn` `[engine session owner loop-state now-ns]`. Each returns `{:next-at-ns n}`, `:reopen` or `:ended`.
  - The waits inside today's loops (`park-until` `:592`, `:613`, `:616`, `:621`; `await-gap!` `:386`; the 500 µs `:ready?` poll `:281`) become returned due times.
  - Today's thread loop drives the turns, so behaviour is identical.
  - **P2:** `start!`, `stop-all!` and `join-until` switch from `:thread` to a NEW `:strand`.
- **`laser-show.backend.sender-pool`** (NEW, P2). Nothing that exists can do this. `common/worker.clj` only names threads, and an `Executor` has no deadline order or compensation.
  - `create [k]`, `submit! [pool strand due-ns]`, `drain! [pool deadline-ns]`.
  - K workers take the earliest due turn (ties go to the oldest).
  - A watchdog notices a worker whose turn has run past `COMPENSATE_MS` (NEW, ★ the lead / 2), detaches it to finish its call alone, and starts a replacement. The pool shrinks back to K once the call returns.
  - `:open`, with its handshakes and `REOPEN_MS` waits, runs on its own short-lived thread, as `:close!` does: never on a worker.
- **`laser-show.backend.output-runtime`** (existing): `thread-state` (`:225`) reads strand state. `ensure-started!` (`:295`) and `drain!` (`:365`) open and drain the pool.
- **`laser-show.animation.show-time`** (existing, P3): `publish!` (`:624`) submits each pooled push engine's turn, in place of `notifyAll` (`:724`). The frame-signal's `:await` stays for anything unpooled.
- **`docs/OUTPUT_DRIVERS.md`:** C-3 and C-7 become "never at the same time for one session, from that projector's turn on a sender worker". C-5 gains the compensation. The §1.4 table and §1.10 change too. A driver can no longer assume that one thread makes every call.
- **Add-on** (separate repo, independent of the host pool): a shared selector thread, started with the first FB4 session and stopped with the last `close!`. §1.10 allows driver threads already, so the host API doesn't change.
  - FB3 (`fb3/libusb.clj:14`, "endpoint from one thread only") must be checked: under a pool, its calls come from different threads, never at once.
- **Safety stage:** no safety file changes, but the sanitize call at `streaming_engine.clj:390` moves into a turn fn. That is a refactor that leaves the assertions alone, so it is allowed, and it still needs the owner's pre-land checks (AGENTS.md § Safety Stage): `verify-safety-stage`, several reviewer lenses, and the scorecard with a quiet timing probe.
  - **Fail dark still holds:** a dead or stalled pool sends nothing. The FB4 FIFO drains to dark and the io blank follows. An IDN DAC goes dark at its 1 s link timeout.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| engine `:strand` (NEW, replaces `:thread`) `{:state :queued\|:running\|:parked\|:ended :due-ns :run :ended (promise)}` | runtime atom in the engine map | the pool's workers; `start!` on the lifecycle thread | no |
| the pool `{:workers :queue :k :detached}` (NEW) | `output-runtime`'s `!runtime` | the lifecycle thread (open, drain); workers (queue) | no |

No app state, no events: the show document and the UI don't change.

## 6. Events and effects

None change. No handler, effect key or dispatcher is involved: the pool lives below `output-runtime`'s lifecycle thread (`submit!`, `output_runtime.clj:314`).

## 7. Data examples and invariants

| Case (K = 2) | Queue (engine, due ms) | Result |
|---|---|---|
| A | A 5.0, B 3.0, C 3.0 | at 3.0: B and C run (tie broken by submit order); A at 5.0 |
| B | A's `:send-frame!` blocks 600 ms at t | at t + `COMPENSATE_MS`: worker 1 detached, worker 3 started, B and C keep their turns; at 1000 ms C-5 says A isn't responding; when A returns, worker 1 retires |
| C | Stop at t, D's last send at t − 4 ms, interval 16.7 | D's next turn sees `:running?` false: tail turns due at last-sent + 8.3, + 25, + 41.7 ms (C-13), ahead of nothing else; `stop-all!` waits on D's `:ended` promise, then `close!` |
| D | engines phase-locked, 96 turns of 0.35 ms due at the same instant, K = 4 | EDF = FIFO: the last starts ~8.4 ms late, under the 19 ms slack at lead 20; at N=128 with the show clock on a core, ~14 ms (the case where staggering beats ordering) |
| E | `{:reopen? true}` from A's send | A's strand: `:reopen` → `drop-session!` on its close thread → open thread after `REOPEN_MS`; no worker waits |

Invariants (these become the tests):
1. An engine's turns never overlap: at most one worker holds a strand (C-3).
2. No turn of a run starts after its strand is `:ended`. No driver call starts after `:close!` starts (C-3, C-4, C-8).
3. Each lit frame went through projector-frame → sanitize → `:send-frame!`, in today's order (C-1, C-14).
4. A stuck call holds one worker. Every other due turn starts within `COMPENSATE_MS` plus one turn.
5. After `drain!`: no worker alive, no turn queued.
6. After compensation the pool returns to K.

## 8. Tests (named test vars + fixtures)

- **Pins first (P0), on the old code:**
  - `laser-show.backend.sent-frames-golden-test` (the bytes);
  - every `laser-show.backend.streaming-engine-pull-test` var (`pull-step-table-test`, `pull-stop-sends-dark-tail-test`, `pull-no-send-after-close-from-blocked-buffer-state-test`, …);
  - `laser-show.backend.output-runtime-walk-test/output-runtime-walk-test` at 200 seeds;
  - `clj -M:tlc .agents/skills/verify-output-lifecycle` as recorded.
- **NEW in `laser-show.backend.sender-pool-test`:**
  - `turns-never-overlap-test` (invariant 1);
  - `earliest-due-runs-first-test` (example A);
  - `stuck-call-compensates-test` (B; a fake driver that blocks on a latch);
  - `drain-leaves-nothing-test` (5);
  - `pool-returns-to-k-test` (6).
- **Walk:** NEW steps `:stick-call` and `:unstick-call`, and walks with K = 1 and K = 2.
- **TLA+:** `OutputEngine.tla` swaps the thread's join for the strand's `:ended`. NEW `OutputPool.tla` (2 engines, 2 workers): invariants 1, 2 and 5, and invariant 4 as liveness under weak fairness of compensation (`maintain-formal-verification-skill`).

## 9. Out of scope / alternatives considered

| Alternative | Cost | Why not first |
|---|---|---|
| Virtual threads for every engine (06 F3A, D5, extended to add-on drivers) | S–M; C-3 and C-7 read true as written; model unchanged | It is E3. If it matches E5, take it in place of the pool (Q4). Risks: pinning in native USB calls, `Selector.select` on a VT (unverified), per-thread CPU needs carriers |
| Stagger the pull loops (5a) | S | It runs now, in another session. It may remove the herd that EDF can't order |
| A cap only once the show clock falls behind (03-permits) | S, bench first | Protects the clock past the knee; doesn't help below it |
| Less CPU per frame (option 7) | M–L | Moves the knee more than a pool can (§2), and is wanted anyway |
| Lead sized to the measured tail (option 4) | S | Removes gaps at a latency cost. Complements the rest |
| Thread priorities (option 6) | S | Ignored on Linux without root. Worth one canary run on macOS and Windows |

Replace or refactor (rule 12): **refactor in place.** The loops become turn fns behind today's thread (P1, behaviour-identical, pinned), before the pool replaces the thread (P2). A rewrite would lose the walk test and the model as the safety net.

## 10. Phases and lanes (only after §2b passes)

| Phase | Branch | Owns | Size (honest) |
|---|---|---|---|
| P0 pins | `sender-pool/p0` | the goldens, a 200-seed walk and TLC recorded on the old code | S |
| P1 turns | `sender-pool/p1` | `streaming_engine.clj` loops → turn fns, same thread | M (~300 lines changed) |
| P2 pool | `sender-pool/p2` | NEW `sender_pool.clj`; `start!`, `stop-all!`, status; `OutputEngine.tla`, NEW `OutputPool.tla`; walk steps; C-3, C-5, C-7 and §1.4 | L (~400 new, ~200 changed, plus the model) |
| P3 push turns | `sender-pool/p3` | `show_time.clj` `publish!`; IDN engines pooled | M |
| Add-on selector | add-on branch | `tcp.clj` `open`, `io-loop`, `close!`; `tcp_transport.clj` | M, independent |

- **Total:** L–XL. Four host phases, each through the tier-2 lifecycle gate (TLC, a 200-seed walk) and the safety pre-land checks, plus one add-on phase.
- **Against that:** if E3 wins, virtual threads are S–M.
- **IDN:** it gains CPU (06 F3: 0.3–0.6 cores at 200 lasers, unverified) and tick-to-send, not gaps. An IDN DAC buffers the frame itself, so P3 is optional.

## 11. Questions for the owner

- **Q1. The decision rule.** It decides whether a lower worst case is worth a rewrite of how lasers are fed. Options:
  - (a) ★ ≥ 3 ms off p99.99 at 96 outputs, or the knee +25%, with no harm at 64. That is about a third of today's p99.99, and the most a pool could plausibly give.
  - (b) ≥ 5 ms, or +50%: kills it sooner.
  - (c) any significant gain: risks a big change for 1 ms.
  
  It blocks E1's analysis.
- **Q2. Machines.**
  - (a) ★ Linux and the M1, then your Windows box only for the winner. Windows's timer and scheduler differ, but the box is shared with other work.
  - (b) all three for every experiment: ~2× the time.
  
  It blocks E3–E5's runs.
- **Q3. Where the bench code lives.** The pull probe is in the add-on repo.
  - (a) ★ a new `docs/reviews/2026-12-22-sender-pool/` in the add-on, copying `pull_probe.clj`, so the old review stays the record.
  - (b) edit the old probe in place.
  
  It blocks E1.
- **Q4. If virtual threads (E3) match the EDF prototype (E5).**
  - (a) ★ take virtual threads: no contract change, no model rewrite.
  - (b) build the EDF pool anyway, for deadline order at the knee.
  
  It blocks P1.
- **Q5. Machine-time budget.**
  - (a) ★ up to ~35 h of quiet Linux time, overnight, with screens cutting arms early.
  - (b) screens only (60-s runs, ~4 h). Probably too noisy to settle a 3 ms question, given the 14 against 42 ms reps.
  
  It blocks E1–E5.
- **Q6. The FB4 selector, if E4 wins on its own.**
  - (a) ★ do it in the add-on even if the pool is killed: it touches no host contract.
  - (b) only as part of the pool.
  
  It blocks the add-on phase.

Reply all ★, or name the ids you'd change.

**Answered (the owner, 2026-12-21: "we can start experiments for #4"):**
- **Q1:** (a) ★. ≥ 3 ms off median p99.99 consumed at N=96 with the CI excluding 0, or the knee +2 steps of 16; no harm at N=64.
- **Q2:** (a) ★, Linux first; the M1 later, only for E1 and the winner.
- **Q3:** (a) ★, a new `docs/reviews/2026-12-22-sender-pool/` in the add-on repo, copying the probe.
- **Q4:** open, decided when E3-E5 report.
- **Q5:** (a) ★, up to ~35 h of quiet Linux time.
- **Q6:** open, decided when E3-E5 report.
- **E2's stagger arm is dropped:** the herd check found the pull loops are not phase-locked (coincidence ratio 0.89-0.95 at N=64/96; `plans/2026-12-21-output-start/00-plan.md` §2a on branch `output-start/plan`).
