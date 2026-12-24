# Lane 06: engine threads (the live path outside the stage probe)

Reviewer, read-only, branch `tick-cost-review/review` (`src/` identical to `48f07a97`). Nothing timed. Two allocation counts and one hash count were run (`clj -M:mac-arm:dev -i`, scripts in `~/scratch-tick-review/`). The CPU shares come from reading the last review's live profile again (`profiling-results/clj-async-profiler/results/01-cpu-2026-12-18-12-35-39.txt` in the main checkout, a ZGC run at the old code). Every gain is *unverified* unless a line says how it follows from those numbers.

## 1. Summary

The live engines' 3.3 cores were measured before `673433cb`, so they are stale. In the live profile taken then, the frame provider (compose, which runs lazily on the engine threads) was 26% of engine on-CPU samples, at about 2.1× its probe cost. The routing index has since cut the probe's frames stage from 6.7 to 0.61 ms, so today's live engine CPU is probably about 2.5 cores (projection, F0). I split the engines' on-CPU samples outside the stage probe's code. They add up to about 1.2 cores of work the probe never runs:
- waiting machinery in `await-tick`: 11.9%
- ZGC's per-thread barriers (nmethod entry barriers, stack watermarks): 9.0%
- the `sendto` syscall: 7.5%
- `record-outcome!` hashing the whole frame: 5.3%
- stats bookkeeping: 1.6%

The rest is the probe's own work costing about 1.2–2.1× more on 200 threads than on one. The cuts in this lane add up to about 0.45 cores with small changes (F1, F2, F5). Moving the built-in IDN engines to virtual threads or a pool could take about 0.3–0.6 cores more and cut tick-to-send from 4–7 ms to about 1–2 ms (F3), but that needs the owner's decision.

How the profile was split: I kept engine stacks (`streaming_loop`) whose leaf isn't a blocking wait (`__psynch_cvwait`, `__psynch_mutexwait`, `semaphore_wait_trap`, `swtch_pri`) and sorted them by priority, which gives 1,357 samples:

| Category | Samples | Share |
|---|---|---|
| packet | 391 | 28.8% |
| provider (compose, guard) | 356 | 26.2% |
| `await-tick` machinery | 161 | 11.9% |
| GC barriers | 122 | 9.0% |
| sanitize | 113 | 8.3% |
| send (syscall and JDK) | 102 | 7.5% |
| `record-outcome!` | 72 | 5.3% |
| bookkeeping | 22 | 1.6% |
| other | 18 | 1.3% |

macOS itimer also samples blocked threads. That is why their stacks are dropped, and it is also why the shares are only an approximation of CPU.

## 2. The last review's findings (03-engines.md)

| # | Status | Note |
|---|---|---|
| 1 Wake through one monitor, 5 ms re-check, spinning | **Open**, and partly wrong in emphasis | The code is unchanged (`show_time.clj:615-624`, `:700-717`). Spinning is small: `try_spin` and `short_fixed_spin` are 25 of 1,357 on-CPU samples (about 2%). The CPU goes on the cost of each wait (timed park setup, `gettimeofday`, re-entering the monitor, signalling), about 3 waits a frame. The serial hand-off is real (85 blocked samples in `reenter_internal → park`), but it costs latency, not CPU. A parallel wake fixes latency, not CPU (F4). |
| 2 The probe runs on one hot core; engines run on mixed cores, and the probe has no send | **Confirmed and sized** | The probe's work costs 1.2× (sanitize), 1.4× (packet) and 2.1× (provider, memory-bound) live. Code the probe doesn't run is about 1.2 cores (§1). The GC point is right and bigger than it said: ZGC's barriers on mutator threads are 9% (F6). |
| 3 One thread per projector | **Open** | It missed an option: virtual threads keep C-3 and C-7 as written (F3). |
| 4 `report-skips!` snapshots the error map per laser per frame when anything fails | **Open**, unchanged (`multi_engine.clj:89-104`) | See F7. |
| 5 Three shared counters | **Wrong on size** | `routing-log-counter` is 2 samples, `stream-log-counter` 2 and `idn-recorded` 0, out of 1,357. It matters again only if F4 makes all 200 engines burst at once. |
| 6 Per-frame stats and observation bookkeeping | **Open, confirmed Low** | Measured at 4.8 KB a frame (F5). It missed the largest piece, `record-outcome!`'s hash (F1). |
| "64 KB packet buffer each, 12.8 MB cold" (under 3) | **Wrong** | Each frame touches only the first ~3.5 KB of its buffer, about 700 KB across all 200. |

## 3. Findings

### F0. The live baseline predates the routing fix. **High** (for planning), Read
- **Where:** `plans/2026-12-18-stress-200/brief-review.md@3feab830:24` (live run at `103a8044`) against `00-overview.md` (only the stage probe was re-measured after `673433cb`).
- **Cost:** in the old live profile, the provider is 26.2% of engine on-CPU samples. Taking engines as 3.3 cores, that is 0.86 cores = 14.4 ms a tick, against the probe's 6.7 ms then (2.1×). Today's frames stage is 0.61 ms, so at the same 2.1× the provider is about 0.08 cores. That projects live engines at about 3.3 − 0.86 + 0.08 ≈ **2.5 cores** (unverified).
- **Fix:** re-run `live-200-lasers-test` at `48f07a97` before ranking engine work. Record GC cycle counts and which GC ran, because the 3.3-core run and the profile may not have used the same collector.

### F1. `record-outcome!`'s `case` hashes every point of every frame sent. **High** (cheapest cut in the lane), Ran
- **Where:** `backend/streaming_engine.clj:168`, called from `send-frame!` `:256` with `{:frame frame :at-ns … :source …}`.
- **Cause:** `case` over keyword constants dispatches on `Util.hash` of its argument. Here the argument is the outcome map, so it calls `APersistentMap.hashCode`, which hashes the 500-point frame vector and every `[x y r g b]` point in it. `sanitize-frame`'s `(vec frame)` returns a new vector every frame, so no hash is ever cached. The profile stack is exactly `record_outcome → Util.hash → APersistentMap.hashCode → mapHash → APersistentVector.hashCode → Double.hashCode`.
- **Ran:** `hash_probe.clj`, with points that count their `hashCode` calls: 10 calls to `se/send-frame!` with fresh 500-point frames made **5,000** calls, one per point per frame.
- **Cost:** 72 of 1,357 samples (5.3%) ≈ 0.17 cores at 3.3 ≈ **2.9 ms of CPU a tick** at 200 lasers, or about 14 µs a frame. It also writes `_hash` into 500 point objects the show clock allocated, which adds cache-line traffic.
- **Fix:** dispatch on identity, for example `(cond (identical? :unknown outcome) … (identical? :retired outcome) … :else …)`. Behaviour is the same.
- **Contract:** no C-1…C-13 change. The `verify-output-lifecycle` model leaves out "the thumbnail's run tokens", so this only moves its `Sync:` commit.
- **Risk:** none.
- **Other sites:** the same trap exists elsewhere. `idn/stream.clj:87` runs `(case [xy-bit-depth color-bit-depth] …)` and hashes a fresh vector on each call. That is the wire lane's file: check how often it's called there.

### F2. The 5 ms re-check in `await-tick` doubles or triples the waits each frame. **High**, Read and profile
- **Where:** `animation/show_time.clj:700-701` (`max-wait-ns` 5 ms), `:703-717`; the caller `streaming_engine.clj:423`, whose deadline is the keepalive (`max-gap-ns`, 50 ms at 60 fps).
- **Cause:** an engine finishes about 4–7 ms after the tick, so it waits about 10–12 ms for the next one. The cap makes that 2 timed-out waits plus the notified one, about 3 wait cycles a frame, or roughly 24k useless wake-ups a second at 200 lasers. Each cycle pays the timed park (`park_nanos → __gettimeofday`, 32 samples), re-entering the monitor, wait-set handling and a `cvsignal` on exit.
- **Why the cap exists:** nothing that clears `running?` (`stop-all!`, `streaming_engine.clj:738`) notifies the monitor. `publish!` and `set-clock-running!` already do.
- **Cost:** wait machinery is 161 of 1,357 samples (11.9%) ≈ 0.39 cores at 3.3. Two of about three cycles go, so **about 0.2–0.26 cores** (unverified). It also takes about 24k monitor re-entries a second away from the monitor `publish!` needs, which should help the tick's tail a little.
- **Fix:**
  1. Drop the cap and wait up to the real deadline.
  2. Add a wake to `frame-signal`, for example `:wake!` doing `(locking monitor (.notifyAll monitor))`.
  3. Call it once in `stop-all!` after the `compare-and-set!` loop.

  Every exit condition then has a wake:

  | Condition | What wakes the engine |
  |---|---|
  | a new tick | `publish!` |
  | the clock starts or stops | `set-clock-running!` |
  | `keep-waiting?` turns false | the new stop wake |
  | the deadline | the timed wait itself |
- **Contract:** none changes. C-13's tail gets the stop up to 5 ms sooner, inside the same `STOP_JOIN_MS`. C-5 holds: the wait is still bounded by the 50 ms keepalive, well under `STUCK_MS`.
- **Model:** this touches "what happens when a wait ends" (the park inside `LoopSeesRunning`). The model already lets that park end as soon as `running?` is false, so no action changes. Rerun `clj -M:tlc .agents/skills/verify-output-lifecycle` (expect exit 1, every row as recorded), then move `Sync:`.
- **Risk:** a missed wake is bounded by the keepalive deadline, and a spurious one by the loop's re-check. Add an `output-runtime-walk-test` step ("stop while waiting for a tick") and run `OUTPUT_WALK_SEEDS=200` at integration.

### F3. 200 OS threads: virtual threads (or a sender pool) for the built-in IDN engines. **High gain, needs the owner**, Read and profile
- **Where:** `streaming_engine.clj:663-674` (`start!` → `worker/daemon-thread`), `common/worker.clj:9-13`.
- **What 200 platform threads cost, beyond the work:**
  - 200 × about 3 kernel park/unpark cycles a tick (F2).
  - The serial monitor hand-off: each step is an OS wake of about 20–35 µs, so 200 steps ≈ the 4–7 ms tick-to-send.
  - ZGC's per-thread work: stack-watermark processing per thread per GC phase, and nmethod entry barriers that 200 threads hit at once right after a tick (186 *blocked* samples in `ZBarrierSetNMethod::nmethod_entry_barrier → __psynch_mutexwait`, plus 122 on-CPU).
- **Fix A (M):** start `:idn` engines as virtual threads (`Thread/ofVirtual`, JDK 25, which has JEP 491, so `Object.wait` and `synchronized` unmount). A park becomes a continuation yield, the hand-off is a scheduler submit instead of an OS wake, and only about 8 carriers have stacks to scan.
  - C-3 and C-7 still read true ("that projector's streaming thread" is still one thread). Stop, join and close are unchanged, so the model is unchanged.
  - Keep platform threads for add-on drivers: a blocking native call (USB, JNA) pins a carrier and would break C-5's "the other projectors keep streaming".
- **Fix B (L):** a pool of about one worker per core that runs provider → sanitize → send for a slice of projectors each tick. This changes C-3 and C-7 ("only from that projector's streaming thread"). C-5 then needs stuck detection with hand-off, the C-13 tail runs per projector on a worker, and the model needs a worker process that serves several engines.
- **Gain:** *unverified*.
  - CPU: most of the wait machinery left after F2 (about 0.13 cores) plus part of the GC barriers (0.30 cores): **about 0.3–0.6 cores**.
  - Latency: tick-to-send about 1–2 ms (200 × ~75 µs over 8 cores).
- **Costs:**
  - `ThreadMXBean/getThreadCpuTime` doesn't support virtual threads, so the stress test's per-role CPU has to count carriers.
  - The owner decides A or B, and whether add-on drivers stay on platform threads.

### F4. A parallel wake (per-thread unpark) fixes latency, not CPU. **Medium**, Read
- **Where:** `show_time.clj:615-624`, `:703-717`.
- **Cause:** `notifyAll` moves the 200 waiters to the monitor's entry list. Each exit then wakes one successor (the profile's `reenter_internal → park`). Because that chain lets only about 5 engines run at a time, it also throttles how many cores engines take.
- **Fix:** keep a set of waiting threads. A waiter registers, re-checks `newest-tick`, then `parkNanos` up to the deadline. `publish!` bumps the tick, then unparks each registered thread. That costs the show clock about 200 × 1–2 µs ≈ 0.2–0.4 ms a tick (unverified), so use a tree instead: wake 8 leaders, and each leader wakes its 24 followers before doing its own frame. `stop-all!` unparks each stopped engine's thread.
- **Gain:** tick-to-send 4–7 ms → under 1–2 ms.
- **CPU risk:** 200 threads runnable at once spill more work onto the E-cores and contend on the shared counters (finding 5), so engine CPU may go *up*. Measure before keeping it. With F3A the hand-off is cheap already, so do F4 only if F3 is refused.
- **Model:** as for F2.

### F5. Per-frame bookkeeping allocates 4.8 KB. **Low**, Ran
- **Where:** `streaming_engine.clj:274-308` (`update-stats`, about 12 `assoc` on an 18-key `PersistentHashMap`), `:357-359`, `:453` (a second `swap!` for `:last-attempt-ns`), `:256` (the outcome map), `:439-441` (two closures and an `assoc` per frame), `:356` (the profiler's map).
- **Ran:** `alloc_probe.clj` and `alloc_probe2.clj` count bytes per frame with `getCurrentThreadAllocatedBytes`, after warm-up:

  | Piece | Bytes a frame |
  |---|---|
  | everything outside sanitize | 4,816 |
  | `update-stats` `swap!` | 3,038 |
  | `record-outcome!` | 488 |
  | `:last-attempt-ns` `swap!` | 248 |
  | the profiler | 112 |
  | `send-ctx` | 104 |
  | `report-ok!` | 64 |
  | `frame-result` | 64 |

  At 200 × 60 frames a second that is about 58 MB/s of garbage. It feeds the GC cost in F3.
- **Cost:** 22 of 1,357 samples (1.6%) ≈ 0.05 cores.
- **Fix:**
  1. One `swap!` per frame, with `:last-attempt-ns` folded in.
  2. Build the stats in one constructor call: a `defrecord`, or a mutable holder that only the engine thread writes and `get-stats` copies into a map.
  3. Build `send-opts`' `:prepare` and `:ctx-of` once per loop, with `produce-start` passed as an argument.

  `get-stats` and `thumbnail` keep their shapes. This is stats only, so the model just moves `Sync:`.

### F6. ZGC's mutator-side work scales with threads × GC cycles. **Medium**, profile
- **Where:** the `:laser-show` alias, `deps.edn:39` (`-XX:+UseZGC`). `:test-timing` sets no collector, so the stress test runs G1.
- **Cost:** 122 on-CPU and 203 blocked engine samples sit in `ZBarrierSetNMethod::nmethod_entry_barrier`, `ZStackWatermark::process`, `ZCompiledICProtectionBehaviour::lock` and `RelocIterator`. On-CPU that is about 9% ≈ 0.3 cores.
- **Fix:** none in this lane's code. It falls with fewer OS threads (F3) and fewer GC cycles (less allocation; the tick is 91% of it, other lanes). Measure G1 against ZGC at 200 lasers before picking one for the app: an owner question, since ZGC was chosen for its short pauses.

### F7. `report-skips!` under failure. **Medium** (High when every laser fails), Read
- **Where:** `multi_engine.clj:89-104`, unchanged. The last review's fix (`output-errors/failing-key?`, no snapshot on the frame path) still stands.
- **Model:** this is inside the `verify-safety-stage` model's scope, so run that model.
- **Size:** none of it shows in the profile (nothing was failing).

### Checked, not a cut
- **The `sendto` syscall:** 7.5% ≈ 0.25 cores, about 20 µs a send. 98 of its 102 samples are `sendto` itself; the JDK wrapper (`DatagramSocketAdaptor`, the lock, the temporary direct-buffer copy) is about 4% of it. On loopback, part of this may be the receive path and the sink's wake-up, charged to the sender (unverified). A real NIC would differ.
- **`report-ok!`'s `locking` and the `ok!` calls:** uncontended, 3 samples.
- **`stale?`:** 10 samples. **`publish!`:** about 15 samples on the show clock. **The `Delay` lock on `:composed`:** 7 samples.

## 4. Proposed cuts

**Quick wins**
1. **F1:** `record-outcome!` dispatches with `identical?`.
   - File: `streaming_engine.clj:168`. Effort S. Risk: none.
   - Gain: about 0.17 cores, about 2.9 ms of CPU a tick at 200 lasers.
   - Probe: a scorecard or count test that `send-frame!` calls `hashCode` on no point, then the live run's engine cores.
2. **F2:** no 5 ms cap, plus a stop wake.
   - Files: `show_time.clj` (`await-tick`, a `:wake!` in `frame-signal`) and `streaming_engine.clj` (`stop-all!`). Effort S–M.
   - Gain: about 0.2–0.26 cores.
   - Checks: a walk-test step, TLC, the 200-seed walk.
   - Probe: the live run's engine cores, plus a count of timed-out waits a second (wrap `.wait`'s return in an `AtomicLong` in a test build).
3. **F5:** one stats `swap!`, stats built in one call.
   - File: `streaming_engine.clj`. Effort S.
   - Gain: about 0.03–0.05 cores, about 50 MB/s less garbage.
   - Probe: allocated bytes a frame, from about 4.8 KB to under 0.5 KB.

**Medium**
4. **F3A:** virtual threads for `:idn` engines.
   - Files: `streaming_engine.clj` `start!`, `worker.clj`, and the stress test's CPU roles. Effort M. Needs the owner.
   - Probe: live engine cores (by carriers), tick-to-send, GC cycles.
5. **F7:** as in the last review.

**Larger**
6. **F3B:** a sender pool. Changes C-3, C-5, C-7 and the model. Effort L.
7. **F4:** a tree wake, only if F3 is refused. Measure both CPU and tick-to-send.

**The probes that would settle the rest** (for the one agent alone on the machine):
- `live-200-lasers-test` at `48f07a97` (F0), once with G1 and once with `-XX:+UseZGC`, with `GarbageCollectorMXBean` cycle counts.
- Wrap `(:await frame-signal)` and the frame-and-send body in `getCurrentThreadCpuTime` deltas, summed over engines, to split waiting CPU from work CPU.
- The live run with a `:send-frame!` that builds the packet and doesn't send, to price the syscall.
- The live run at 50 lasers, to see the per-laser inflation when the P-cores suffice.

## 5. Order and dependencies

1. **F0 first:** it resets the baseline everyone ranks against.
2. **F1 and F5:** independent of every lane.
3. **F2**, then **F3A**, which makes F4 unnecessary. Both touch the output lifecycle, so the integrator runs TLC and the 200-seed walk.

The GC part (F6) shrinks with the show clock's allocation cuts (render lane) and the packet's copies (wire lane, W2). Every cut in another lane is worth more live than in the probe: the probe's work costs about 1.2–2.1× more on the engines' threads.

## Verification of the High findings (2026-12-19)

- **F0 (the live baseline predates the routing fix): confirmed and re-measured.** `live-200-lasers-test` at master `48f07a97`, alone, G1 (two runs): process 3.47 / 3.49 cores, engines 2.61 / 2.61, show clock 0.54, JVM 0.24 / 0.26; 60.1 ticks a second; tick median 8.94 / 9.07 ms, p95 14.29 / 16.81; tick-to-send median 3.19 / 3.11 ms. The 2.5-core projection was right. Under the app's ZGC see 00-overview § Measured after the reports.
- **F1 (`record-outcome!` hashes every frame): confirmed, a little overstated.** `(case outcome :unknown … :retired …)` compiles to `case* … :hash-identity` and calls `Util.hash` on the fresh outcome map; a point's hash is cached, so a static show pays about 500 cached reads a frame, and this scenario pays full hashes because rotation makes new points each tick. Fix: `identical?` (or `keyword?` first); only the model's `Sync:` moves. **Gain 0.1–0.17 cores, this scenario only.** The `stream.clj:87` `case` is `:hash-equiv` on a 2-vector: 0.02% of samples, negligible.
- **F2 (5 ms re-check in `await-tick`): confirmed.** Nothing on the stop path notifies the monitor (`stop-all!` only CASes). Conditions: wake with `(locking monitor (.notifyAll monitor))` after the CAS loop and before the first join; `:wake!` optional (`output_thumbnail_test` builds its own frame-signal); never drop the cap without the wake (a stop would wait the 50–200 ms keepalive); rerun TLC (expect exit 1, every row as recorded) and add the walk step. C-3, C-4, C-8, C-13 and "nothing runs after drain!" hold. **Gain about 0.12–0.22 cores.**
- **F3 (virtual threads): confirmed but overstated.** JDK 25 has JEP 491, so `locking`/`.wait` don't pin; `DatagramSocket` is a lock-based adaptor. Missed risks: `target-address!` (`idn/driver.clj:96`) calls `InetAddress/getByName` on the engine thread (resolve at open or allow only IP literals); a provider stuck in a loop holds a carrier for good, so C-5 survives only about 8 such hogs; `getAllThreadIds` omits virtual threads, breaking the stress test's per-role CPU. Latency: tick-to-send can't fall below about 3 ms at today's engine cost; 1–2 ms needs the packet and sanitize cuts first. CPU 0.3–0.6 cores plausible, unverified.
