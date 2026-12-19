# Lane 4: the wire path per frame (sanitize, IDN packet, send)

Reviewer, read-only, branch `stress-200-lasers` at `0636c4ed`; the `src/` files read are unchanged since `103a8044`, so the line numbers are `103a8044`'s. Nothing was timed. The only numbers are the brief's stage probe and the allocation scorecard's committed `:encode` baseline (`test/perf/scorecard.edn:42`, 22,554 B per 1,001-point call against an 8,028 B packet floor, escape analysis off).

## Call path, one frame on one engine thread

`streaming_engine.clj:347 send-provided!` → `frame-rules/sanitize-frame frame max-points` (`:349`; max-points is `driver/frame-limit`, which for IDN is `stream/max-points-per-message cfg true`, about 8,150 at 16/8, so `cut-frame` is only a `count` here) → `prepare` → `:251 send-frame!` → `driver/with-loader` (no loader for the built-in driver, so a closure call) → `idn/driver.clj:103 send-frame!` → `config-due?`, `wire-duration-us`, `create-idn-stream-packets` → `stream/frame->packet` (or `-with-config` every 200 ms) → `write-point!` once per point → copy into a new `byte-array` → `hello/wrap-channel-message` (a second new array) → `hello/send-packet-to` (a new `DatagramPacket`, then `DatagramSocket.send`).

Scale: 200 lasers × 60 Hz × about 500 points is 12,000 frames and 6 M points a second through this path. The stage probe gives 11.0 ms a tick for packet+wrap at 200 (110 ns a point) and 3.8 ms for sanitize (38 ns a point). Together that is about 0.9 cores of engine CPU at 60 Hz, before the `send` syscall, which the probe leaves out.

## Findings

### W1 (high): `write-point!` redoes per-frame decisions for every point, through generic arithmetic and `Util.equiv`
`src/laser_show/idn/stream.clj:193-218`, `src/laser_show/idn/output_config.clj:37-74`.

For each point, `write-point!`:
- destructures the `OutputConfig` record by keyword (2 `RT.get`s, `:195`);
- calls `normalized->output-xy` or `-color` 5 times, and each one does `(= bit-depth BIT_DEPTH_16)` with an Object `bit-depth` (`output_config.clj:62`, `:72`). That is `Util.equiv(Object,long)`. Against the cached `Long 16` it takes the identity fast path. Against standard-config's colour depth of 8 (what the probe and every IDN projector use by default, `output/driver.clj:183-185`), it falls through to `Numbers.equal` and its `ops` dispatch, 3 times a point. The profile names `normalized->output-xy` with `Util.equiv`;
- does 2 more `=` on Object depths for the xy and colour branches (`:201`, `:206`);
- works out the padding per point (`:213-218`). It calls `bytes-per-xy` and `bytes-per-color` twice each, plus `bytes-per-sample`. That adds 4 keyword lookups, 4 more `Util.equiv`, and about 6 boxed `Numbers` ops (`*`, `+`, `odd?`, `inc`, `-`, `long`) on results that aren't hinted. Nothing is allocated (small Longs are cached; the scorecard shows the packet step near its floor), but every one of these is a dispatch.

Of about 17 dispatching operations a point, only 5 nths, 5 clamps and 10 puts do real work. Cost grows with lasers × points.

**Fix:** decide once per frame: `xy16?` and `color16?` as booleans and `padding` as a long, from the config. Write the points with an indexed `loop` (or `reduce`) that calls a per-point writer taking `^ByteBuffer`, the point and those primitives (at most 4 args, so no boxing). Alternatively, give each of the four tag layouts its own writer fn, chosen once per frame. Keep `normalized->output-*` with a `^long` depth for tests, or as the inlined arithmetic. No byte changes: the same clamp, truncation and `rint`. This is pinned by `idn.reference-test`, `wire-property-test`, `encoder-wire-test` and `backend.idn-stream-test`.

**Gain:** the stage measures 11.0 ms a tick at 200 lasers. Hoisting should bring the per-point cost from about 110 ns to about 20–30 ns, which is about 7–8 ms of CPU a tick, or about 0.45 cores at 60 Hz. *Unverified.*

**Risk:** low. This is the encoder only, not the safety stage, and the oracles pin the bytes.

**Probe:** the brief's `stage-ticks` packet column at 50/100/200, before and after, alone on the machine.

### W2 (medium): the packet is copied twice and allocated twice per frame, plus a `DatagramPacket` and a Hello header buffer
`stream.clj:262-265` and `:287-290` (`byte-array` + `.get`), `hello.clj:106-116` (`create-packet-header` allocates a 4-byte `ByteBuffer`, then a new `(+ 4 n)` array and two `arraycopy`s), `hello.clj:59` (a new `DatagramPacket` per send).

At 500 points and 8 B per sample, that is about 8 KB of garbage and about 8 KB copied per frame: about 96 MB/s at 200 × 60. The scorecard's `:encode` (22.5 KB per 1,001 points) is about 16 KB of these two arrays. The encode-garbage plan (`plans/2026-12-02-encode-garbage.md@ce4d3dda`, "Out of scope") deferred this because `fragmentation.clj` used `frame->packet`'s return value. That file is gone; `frame->packet`'s callers are now `idn/driver.clj` and tests.

**Fix:** the session's buffer reserves bytes 0–3 for the Hello header. The encoder writes the channel message from offset 4 and returns its length. The driver writes the header (command, flags, sequence) in place and sends `buf.array()`, `0`, `len` through one `DatagramPacket` per session (`setData`/`setLength`). Keep `frame->packet` returning a fresh array as a thin wrapper for tests. Keep a send seam that takes (socket, bytes, offset, length, address, port): the fault-injection tests `with-redefs` `hello/send-packet-to` (`engine_wire_test.clj:219`, `:238`, `streaming_engine_test.clj:397`). The wire bytes are the same. `DatagramSocket.send` copies the data before it returns (JDK 25: the adaptor over `DatagramChannelImpl`, into a per-thread temporary direct buffer), so reusing the buffer on the engine's own thread is safe.

**Gain:** about 70 % of `:encode`'s bytes (22.5 → about 6.5 KB per 1,001 points), *unverified* until counted. It also saves two 4 KB zero-fills and copies per frame, maybe 1 µs a frame, about 0.2 ms CPU a tick, *unverified*. GC is only 0.3 cores of the whole run, so this is medium, not high.

**Risk:** low. Driver-only (`idn/driver.clj`, `stream.clj`, `hello.clj`), with no change to the engine lifecycle.

**Probe:** `clj -M:mac-arm:test scorecard` for `:encode` before and after, then lower the baseline in the same commit.

### W3 (medium, needs a measurement first): the `send` syscall is not in the stage probe, and it is a candidate for part of the "about 2 unexplained engine cores"
`hello.clj:55-59`, `driver.clj:125`.

There are 12,000 `sendto`s a second, each about 4 KB, from 200 threads on 8 cores. Each one goes through: `DatagramSocket` → adaptor → `DatagramChannelImpl` (lock, begin/end blocking, a new `InetSocketAddress` from `DatagramPacket.getSocketAddress`, and a check of the target because the socket is unconnected) → a copy into the temporary direct buffer → a kernel `sendto` on an unconnected socket (a route and PCB lookup per datagram). On loopback, the kernel also copies into the sink's 16 MB receive buffer. `ThreadMXBean.getThreadCpuTime` counts system time too, so all of this sits in the live run's "engines 3.3 cores" and in none of the stage-probe columns. At about 20–50 µs a send it would be 0.25–0.6 cores. *Unverified*; I measured nothing.

**Fixes to weigh after measuring:**
1. W2's zero-copy send, which takes the Java-side copies away.
2. `DatagramSocket.connect` the session's socket to the resolved address, which skips the per-send address work in the JDK and in the kernel. Risk: a connected UDP socket reports ICMP port-unreachable as `PortUnreachableException` on a later send. A DAC that is powered but not listening would then make sends throw, through `recover!` and `on-error`, which changes error and status behaviour (the C-x contracts in `docs/OUTPUT_DRIVERS.md`; the `verify-output-lifecycle` model covers `recover!`'s path). Re-resolving in `on-error` (`driver.clj:131-133`) would also have to disconnect and reconnect.
3. Not proposed: moving to a raw `DatagramChannel` with a direct buffer. A raw channel is interruptible, so an interrupt of the engine thread mid-send closes it, which the adaptor's channel is set up not to do. That would change stop and close behaviour.

**Probe:** a JFR recording of the live run (`:jfr` alias). Its `jdk.ThreadCPULoad` gives user and system time per thread, for the `idn-streaming-*` threads. Also wall time inside `hello/send-packet-to`, totalled per second across engines.

### W4 (medium, safety stage: needs the owner's yes and the full model-check/review gate): `good-point?` reads each channel through `RT.get`
`src/laser_show/idn/frame_rules.clj:13-22`.

There are 5 `(get pt t/X…)` calls a point, each `RT.get` → `APersistentVector.valAt` → `Util.isInteger` → `nth`, then `cue-timing/finite`, which does `number?`, unbox, `isFinite`, `instance? Double`, and returns the value rather than a boolean. The profile names `good-point?` with `RT.get`. Cost is 38 ns a point, 3.8 ms a tick at 200 lasers, about 0.23 cores at 60 Hz.

**Fix (the same rule, nothing loosened):** a fast path for `Indexed` points that uses `(.nth ^Indexed pt i nil)` (still nil past the end, like `get`), and a boolean channel check (`(and (instance? Double x) (Double/isFinite ^double x))`, else the general `finite`). Anything that isn't `Indexed` keeps today's `get`. `frame_rules_as_before_test.clj` and `sanitize-invariants` pin the behaviour.

**Gain:** maybe a third to a half of 3.8 ms, *unverified*. This is the first pass over the points on the engine thread, after the show clock's thread made them. Part of its 38 ns may be cache misses on about 7 objects a point, which this fix doesn't touch.

**Probe:** the `stage-ticks` sanitize column, before and after.

### W5 (low): a global CAS per frame across all 200 engines
`driver.clj:100`, `:113`. `stream-log-counter` is one atom that every engine `swap!`s on every frame, even with logging off. That is a contended cache line across 8 cores and a boxed Long above 127 per frame. At 12,000 a second it is small, about 1 ms/s, *unverified*.

**Fix:** count only when `(dev-config/idn-stream-logging?)`, or keep a per-session counter. No risk.

### W6 (low): per-frame work the session already knows
- `frame->packet` and `-with-config` take kwargs (`stream.clj:239`, `:271`), which builds a map per frame.
- `max-points-per-message` runs every frame (`:245`, `:274`): `get-tags-for-config`'s `case` on a freshly built `[xy colour]` vector, `calculate-scwc`'s `vec`, and `bytes-per-sample`. `open` already stores it as `:max-samples` (`driver.clj:24`).
- `create-idn-stream-packets` wraps the one packet in a vector that `doseq` walks with a chunked seq (`driver.clj:82`, `:115`).
- `limit-points` (`stream.clj:222`) can never cut on the engine path, because sanitize already cut to the smaller, with-config limit.

Together these are about a microsecond a frame, about 0.2 ms a tick, *unverified*.

**Fix:** fold them into W1/W2's per-session encoding plan, made once in `open`: the tags, scwc, the limits, `xy16?`, `color16?`, the padding and a `DatagramPacket`.

### Not findings
- With 16-bit XY, `normalized->output-xy`'s `=` usually hits the identity fast path (cached `Long 16`). Only the 8-bit depths pay for `Numbers.equal`.
- `sanitize`'s `(into [[dark]] points)` (`frame_rules.clj:51`) copies the frame only when its first point is lit. The stress circle starts with `t/blanked-point` (`generators.clj:57`), so it isn't taken here.
- `cut-frame` is only a `count` at 500 points.
- `config-due?`, the sequence `swap!` and the two `reset!`s are per-session and uncontended.
- The frame rules (`sanitize-frame`'s dark lead and the minimum of 2 samples) and the wire bytes are untouched by everything above.

## Top three, ranked, with the probe for each
1. **W1:** hoist the bit-depth decisions and padding out of `write-point!`, giving a primitive per-point writer. Probe: `stage-ticks`' packet column at 50/100/200, and the live run's engine cores, before and after.
2. **W3, then W2:** find out how much of the engines' 3.3 cores is the `send` syscall (JFR `jdk.ThreadCPULoad` user vs system on `idn-streaming-*`). Then take the copies out of encode and send (the Hello header in place, one `DatagramPacket` per session). Probe: JFR as named, and `scorecard` `:encode` before and after. A connected socket only after the owner rules on its port-unreachable behaviour.
3. **W4** (safety stage, owner's yes first): `nth` and a boolean finite check in `good-point?`. Probe: the `stage-ticks` sanitize column, then `verify-safety-stage` and the reviewer gate as AGENTS.md requires.
