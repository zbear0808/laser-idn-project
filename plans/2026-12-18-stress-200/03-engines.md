# Lane 3: engine threads at 200 lasers (pacing, waking, bookkeeping)

Reviewer, read-only, branch `stress-200-lasers` at `0636c4ed` (`src/` identical to `103a8044`). No timing run: every gain below is *unverified* unless the brief's numbers back it.

Read: `backend/streaming_engine.clj`, `animation/show_time.clj` (`publish!`, `await-tick`, `frame-signal`), `backend/multi_engine.clj`, `backend/output_errors.clj`, `profiling/frame_profiler.clj`, `common/timing.clj`, `idn/driver.clj` (`send-frame!`), `output/driver.clj` (`with-loader`), `test/laser_show/perf/stress_test.clj`, `deps.edn`.

## The budget the brief leaves open

Engines use 3.3 cores live; the one-thread stage probe predicts 1.3 (21 ms of CPU a tick, 105 µs a laser). The gap is 34 ms of CPU a tick, about 170 µs an engine per tick. Where it could go, largest first:

1. **The same work costs more on the engine threads than on the probe's thread** (finding 2): E-cores, cold caches, the send syscall. That isn't extra work, but the probe can't see it.
2. **Waking** (finding 1): one monitor, a serial hand-off after `notifyAll`, a 5 ms re-poll (about 36k wake-ups a second that do nothing), and adaptive spinning on the monitor. All of it counts as engine CPU, but a profile that drops "waits" hides it.
3. **Bookkeeping** (findings 4 to 6): small, about 0.05 to 0.1 core in all.

The existing live output already separates 1 from 2 and 3. It prints "an engine's frame and send, last 1,000: mean X µs" (`profiler/record-idn-streaming!`, `streaming_engine.clj:356`), which times frame-provider, sanitize and `send-frame!`, and nothing else. If mean × 200 × 60 is close to 3.3 cores, the cost is inside the work (finding 2). If it is close to 105 µs, the cost is outside it (findings 1 and 4 to 6).

---

## Findings

### 1. Waking 200 engines through one monitor: a serial hand-off, a 5 ms poll, spinning. **High**
`animation/show_time.clj:615-624` (`publish!`), `:700` (`max-wait-ns` 5 ms), `:703-717` (`await-tick`); caller `backend/streaming_engine.clj:423`.

- **Serial hand-off.** All 200 engines `.wait` on one `monitor`. HotSpot's `notifyAll` (JDK 25 here) doesn't unpark the waiters: it moves them onto the monitor's entry list. Each then has to take the monitor back in turn, and every exit unparks one successor. So 200 engines leave `await-tick` one after another. Each step is an unpark plus a scheduling delay (on macOS, several µs to tens of µs). The last engine starts its frame about 200 hand-offs after the tick, which fits the 4–7 ms tick-to-send. The time grows linearly with the laser count.
- **Spinning.** A thread that reaches the contended monitor spins adaptively (`ObjectMonitor::TrySpin`) before it parks. That is real CPU, charged to engine threads, and a profile that counts `await-tick` as waiting hides it.
- **The 5 ms poll.** The wait is capped at 5 ms, but the deadline is the keepalive's (`max-gap-ns` = 50 ms at 60 fps, `streaming_engine.clj:424`). So between ticks each engine times out about 2–3 times, re-takes the contended monitor, finds no new tick and waits again. That makes about 200 × 60 × 3 ≈ 36k wake-ups a second with nothing to do, each a context switch plus a monitor re-entry.

The cap exists only so `keep-waiting?` (`running?`) and the deadline get re-checked. Nothing that clears `running?` (`stop-all!`, `streaming_engine.clj:704-728`) notifies the monitor.

**Fix:** give each engine its own wake-up.
- `await-tick` registers the current thread in a lock-free set and parks with `LockSupport/parkNanos` up to the real deadline, with no 5 ms cap.
- `publish!` and `set-clock-running!` unpark every registered thread. The 200 unparks cost the show clock about 0.2–0.4 ms a tick (*unverified*), but the engines become runnable in parallel instead of in a chain.
- `stop-all!` unparks each engine thread after clearing `running?`, so stopping still takes at most one wake.

A smaller step with the same shape: keep the monitor, drop the 5 ms cap, and notify from stop. That removes the poll but keeps the serial chain.

- **Gain:** *unverified*. The poll plus the spinning is plausibly 0.3–1 core. The parallel wake should cut tick-to-send from 4–7 ms to well under 1 ms.
- **Risk:** this changes waiting and stopping. `stop-all!`'s join (STOP_JOIN_MS) and the dark tail (C-13) depend on the engine seeing `running?` go false promptly. The `verify-output-lifecycle` model doesn't model `await-tick` today, so extend it (a "stop unparks" step) and run `OUTPUT_WALK_SEEDS=200`. A lost unpark is safe: `parkNanos` still returns at the keepalive deadline. A spurious one is safe too, because the loop re-checks `newest-tick`.

### 2. The stage probe measures warm, single-thread, P-core CPU; engines run cold on P- and E-cores, and the probe leaves out the send syscall. **High** (as an explanation; this is how the work is measured, not code)
`test/laser_show/perf/stress_test.clj:107-127` (`stage-ticks`) against `:270-300` (the live run).

- **E-cores.** The probe runs the frames, sanitize and packet stages on the thread that just rendered the tick: its data is hot in that core's cache, and macOS keeps a single busy thread on a P-core. Live, 4.2–4.8 cores are busy on 4 P- and 4 E-cores, so the scheduler has to put engine threads on E-cores (Icestorm), where the same instructions take about 2.5–4× the CPU time. If a third of the engine work lands there, 21 ms becomes about 35 ms of CPU a tick.
- **Cold caches.** Each engine reads its frame (500 points as boxed vectors, roughly 60 KB) cold from the show clock's core, and across clusters when it runs on an E-core. The probe's "frames" stage is already superlinear on one thread (11 → 18 → 33 µs a laser from 50 to 200 lasers), which points to a memory-bound stage.
- **The syscall.** The probe builds the packet but never calls `DatagramSocket.send` (`idn/driver.clj:125`). A loopback `sendto` of about 4 KB, with its kernel time, is counted in `getThreadCpuTime` and isn't in the 21 ms.
- **GC flags.** The test JVM (`:test-timing`, `deps.edn:218-223`) runs default G1. The app runs ZGC (`deps.edn:39`), whose load barriers and relocation fall on engine threads, so the app's engine CPU may differ from the stress run's.

**Fix:** none in code. Make the probe say where the CPU goes (see the probes), and read any engine number as "work on mixed cores".
- **Gain:** this is likely most of the "2 unexplained cores" (*unverified*).
- **Risk:** none.

### 3. One thread per projector costs 200 runnable threads on 8 cores. **High gain, high risk, long term**
`streaming_engine.clj:663-674` (`start!`, a daemon thread per engine), `:399-457` (`streaming-loop`).

- **Context switches.** Every tick makes 200 threads runnable. Each one is a context switch, and each starts with a cold cache: its session, its 64 KB packet buffer (`stream/create-packet-buffer`, so 12.8 MB of buffers in all), its stats and its frame. With finding 1's poll, that is about 48k switches a second.
- **No batching.** Any per-tick fixed cost is paid 200 times.

**Fix:** a pool of about one worker per core that serves the projectors clock-paced on each tick. That changes the driver contract ("Drivers are called only on that thread", the namespace docstring; C-1…C-13), stop and close, and device-paced and pull drivers (`:ready?`, `pull-loop`).
- **Gain:** *unverified*, probably the largest structural one.
- **Risk:** high. It needs the owner's decision and a plan. Do finding 1 first.

### 4. `report-skips!` copies the whole error map per laser per frame whenever anything fails: O(lasers × failing keys). **Medium** (high when something fails on every laser)
`backend/multi_engine.clj:89-104`, called from `:122` on every drawn frame, and `undrawn` at `:180-186`.

- **What it does.** Once any key fails, every laser's every frame calls `(output-errors/snapshot)` (`output_errors.clj:97-100`: `update-vals` plus `select-keys` over every failing key), then `flatten-chain` twice, and up to two global `report!`/`ok!`.
- **Why it grows.** With 200 DACs unplugged, macOS UDP can fail `sendto` with EHOSTDOWN, which gives 200 `[:engine id]` keys. Then each frame copies a 200-entry map, 200 times per tick: about 2.4M `select-keys` a second (*unverified*; plausibly more than a core).
- **Contention.** `report!` is a `swap!` on one global atom from 200 threads (`output_errors.clj:63`), which also retries under contention.

**Fix:** look up only the keys it needs, `(contains? @errors (effect-error-key e))` through a new `output-errors/failing-key?`, and never build the snapshot on the frame path.
- **Risk:** low. `report-skips!` is in the `verify-safety-stage` model's scope (the error status when output is forced dark), so run `clj -M:tlc .agents/skills/verify-safety-stage` and its tests. It changes no limit and no order.

### 5. Three shared counters written by all 200 threads every frame. **Low**
- `multi_engine.clj:228`: `(swap! routing-log-counter inc)` runs even when `idn-stream-logging?` is off.
- `idn/driver.clj:113`: `(swap! stream-log-counter inc)` (lane 4's file).
- `profiling/frame_profiler.clj:45`: `idn-recorded` `getAndIncrement`, plus a map and a `currentTimeMillis` per frame.

All 200 engines hit these in the same burst after each tick, so the cache line bounces between the P and E clusters and the CAS retries.

**Fix:** check `dev-config/idn-stream-logging?` before counting (or keep the counter per engine or session), and let the profiler sample one engine, or every Nth frame.
- **Gain:** about 36k contended CAS a second, tens of ms of CPU a second (*unverified*).
- **Risk:** none.

### 6. Per-frame stats and observation bookkeeping. **Low**
- `streaming_engine.clj:362-364` and `:274-308` (`update-stats`): about 12 `assoc` on a 19-key hash map (a PersistentHashMap, so each `assoc` copies a HAMT path), a `smooth` closure, about 8 boxed doubles, then `assoc :fit`.
- `:453`: a second `swap! stats` for `:last-attempt-ns`.
- `:439-441`: two closures and a map per frame (`assoc send-opts :prepare … :ctx-of …`).
- `:255`: `record-outcome!` allocates `{:frame :at-ns :source}` and keeps the frame alive until the next one, so a frame can survive a young GC and get copied.
- `multi_engine.clj:136`: `stamp` does a `merge` of two `select-keys`; `:268` does `fit-guard/smooth`.

All of it is O(1) per frame. Together, roughly 3–6 µs an engine per frame, about 0.05–0.07 core at 200 (*unverified*).

**Fix:**
- Fold the two `swap!` into one.
- Build `send-opts`' closures once per loop: they only need `produce-start`, so pass it as an argument.
- Write the stats map in one `assoc` call, or keep stats in a mutable per-engine record that `get-stats` copies.
- Keep the thumbnail's frame without a new map per frame.

**Risk:** low. `get-stats` and `thumbnail` keep their shapes.

### Checked, not a cost
- `driver/with-loader` does nothing for the built-in IDN driver (no `::loader`), `output_errors/ok!` is a read-only `contains?` while nothing fails, and `show-time/stale?` per frame is cheap.
- The `:composed` delays are per laser (`frame_service.clj:481`), so engines don't serialise on one delay.

---

## Top three, ranked, with the probe for each

1. **Finding 1 (the wake).** Probe: in the live stress run, wrap `(:await frame-signal)` (`streaming_engine.clj:423`) and the frame-and-send body with `ThreadMXBean/getCurrentThreadCpuTime` deltas, and sum them over engines. That gives the CPU spent waiting, working and in the rest. Then A/B with the 5 ms cap removed (stop notifying), and with per-thread unpark. Report engine cores and tick-to-send.
2. **Finding 2 (where the work runs).** Probe: from the same run, compare the profiler's "frame and send mean" × 200 × 60 with the engine cores. Re-run the stage probe's frames, sanitize and packet stages spread over 8 and over 200 threads instead of one, with a real `DatagramSocket.send` to the sink. Run the live run at 50 lasers too, where the P-cores suffice, and compare CPU per laser. Also run once with `-XX:+UseZGC` as the app does.
3. **Finding 4 (`report-skips!` under failure).** Probe: the live run with `output-errors/report!` seeded with 200 `[:engine id]` keys. A closed loopback port won't make an unconnected socket's sends fail, so seed the keys directly. Compare engine cores before and after the `failing-key?` change. Finding 3 waits on a plan.
