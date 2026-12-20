# 04 IDN packet: the tick-cost review

Reviewer, read-only, worktree `tick-cost-review`, branch `tick-cost-review/review`, code at `48f07a97`. `src/laser_show/idn/` and `output/driver.clj` are unchanged since `103a8044`, the base of the last review, so its line numbers still hold. I timed nothing. The only numbers are the brief's stage probe and profiles, plus two counting probes I ran (marked *Ran*): a byte-equality check of a specialised encoder against today's, and two `identical?` checks. The probe file is `~/scratch-tick-review/fast_encode.clj`.

## 1. Summary

Building the IDN packet is 36 % of the stage probe's CPU samples, 10.67 ms of the 23.16 ms tick at 200 lasers. That is 100 k points a tick, so about 107 ns a point. About 86 % of the stage's self samples are spent in dispatch: re-reading the bit depths and recomputing the padding for every point (`Util.equiv`, `Numbers.*`, `RT.get`, keyword hashing in `OutputConfig.valAt`). The work that has to happen (nth, unbox, clamp, put) is about 14 %.

The fix is four specialised point writers, one per tag layout (16/8, 16/16, 8/8, 8/16), chosen once per session. I built that writer outside the repo. Over 4.78 M points with NaN, ±Inf, −0.0, rounding edges and Long channels, in all four layouts, it wrote the same bytes as today's encoder (0 mismatches, *Ran*).

Expected gain: 7.5–9 ms of the probe's 10.67 ms. Live, that is about 0.45–0.55 cores at 60 Hz. The rest of the lane is smaller:
- the per-frame copies and garbage: about 8.2 KB a frame, about 98 MB/s at 200 × 60;
- per-frame setup and a global CAS;
- the UDP send, which no probe has measured yet.

## 2. The last review's findings in this lane (`plans/2026-12-18-stress-200/04-wire.md`)

- **W1** (write-point! re-decides depth and padding per point): **open.** The code is unchanged. Section 3 gives the exact counts, the sizing and a writer verified to give the same bytes.
- **W2** (two copies and two arrays per frame, plus a `DatagramPacket` and a header `ByteBuffer`): **open.** Section 3 adds the kwargs map, the `{:sequence}` map and the one-element packet vector to the list. LSPS already reuses one `DatagramPacket` per session (`output/lsps.clj:102-105`, `:193`), so that pattern is in the repo already.
- **W3** (the send syscall is in no probe): **open**, and still unmeasured.
- **W4** (`good-point?` through `RT.get`): out of this lane (sanitize, safety stage). It is still open and matches the brief's `RT.get`/`finite` profile.
- **W5** (the global `stream-log-counter` CAS): **open** (`driver.clj:100`, `:113`).
- **W6** (kwargs, `max-points-per-message` per frame, the packet vector, `limit-points`): **open.**
- **"Not findings", first bullet** (with 16-bit XY, `=` takes the identity fast path): **right about the code, but it misleads about the profile.** `(identical? (:xy-bit-depth standard-config) (Long/valueOf 16))` is true (*Ran*), and `Util.equiv(Object,long)` boxes through `Long.valueOf` and then tests identity first (javap of clojure 1.12.4, *Ran*). Even so, the profile charges 7,982 samples, 32 % of the stage, to `normalized->output-xy`'s `Util.equiv` self. That is almost certainly skid: the stalls loading the point's `Double`s are charged to the inlined code next to them. So size the gain on the whole stage, not on that frame alone, and expect part of it to be memory-bound (finding P6).

## 3. Findings

### P1 (High): every point re-reads the config and recomputes the padding through generic Clojure ops
`src/laser_show/idn/stream.clj:193-218`, `src/laser_show/idn/output_config.clj:37-74`. *Read* for the counts; *Ran* for the equivalence and identity checks.

Each point at standard-config (16-bit XY, 8-bit colour, the default for every IDN projector: `output/driver.clj:183-186`) does all of the following:
- **2 `RT.get`** for the destructure (`:195`). Each goes to `OutputConfig.valAt`, whose `case` hashes the keyword: `Keyword.hashCode` → `Symbol.hashCode` → `String.hashCode`, which is the `Util.hash` and `ArraysSupport.hashCodeOfUnsigned` in the profile.
- **5 `APersistentVector.invoke(Object)`** to read the channels (`(point t/X)`), each through `Util.isInteger`, then **5 `RT.doubleCast(Object)`**.
- **5 var derefs and `invokePrim`s** into `normalized->output-*`. Each does `(= bit-depth 16)` with an Object depth (`output_config.clj:62`, `:72`):
  - the 2 XY calls take the identity path;
  - the 3 colour calls are 8 against 16, so they fall through to `Numbers.equal`: 2 `category`, `ops`, `combine` and `LongOps.equiv`.
- **2 more `=`** on the depths (`:201`, `:206`); the colour one takes the slow path again.
- **The padding block** (`:213-218`):
  - `bytes-per-xy` and `bytes-per-color` are called twice each, once directly and once in `bytes-per-sample`. That is 4 `RT.get`, 4 `Util.equiv` (2 slow) and 4 var derefs.
  - The results are boxed (none of the fns is hinted), so `*`, `*`, `+`, `*`, `*`, `+`, `odd?` (through `integer?`), `inc` and `-` are 9 generic `Numbers` dispatches.
  - Then `RT.longCast(Object)` for `dotimes`.

**In all:** about 6 `RT.get`, 11 `Util.equiv` (6 of them through `Numbers.equal`), about 9 generic arithmetic ops and about 10 var derefs a point. Against them are 5 reads, 5 unboxes, 5 clamps and 6 puts of real work.

**Cost:** the stage's self frames that are only this dispatch come to about 86 % of its samples:

| Frame | Share of the stage |
|---|---|
| `Util.equiv` | 39.4 % |
| `Numbers.category` | 10.7 |
| `Util.hash` | 4.8 |
| `hashCodeOfUnsigned` | 4.7 |
| `RT.get` | 4.7 |
| `LongOps.equiv` | 4.6 |
| `Numbers.equal` | 3.3 |
| `DoubleOps.combine` | 3.2 |
| `OutputConfig.valAt` | 3.0 |
| `DoubleOps.negate` | 2.5 |
| `Numbers.ops` | 1.5 |
| `Var.getRawRoot` | 1.4 |
| `String.hashCode` | 1.3 |
| `RT.longCast`, `Numbers.minus` | 1.4 |

What stays after the fix is `RT.doubleCast`, the puts, `arrayFor`, `reduce`, the itable stubs and the casts: about 12–14 %, or 1.3–1.5 ms. Allow for skid (P6), and the floor is about 1.5–3 ms. **Gain: 7.5–9 ms of the probe's 10.67 ms at 200 lasers, about 0.45–0.55 cores live at 60 Hz.** This is derived from the sample shares × the stage time, so *unverified*.

**Cause:** decisions that belong to the session (the layout and the padding) are taken per point, on an untyped record.

**Fix:** one private writer per layout, each `(fn [^ByteBuffer buf ^Indexed p] … buf)`, so `(reduce put buf frame)` runs with no closure. The session picks its writer once, in `open`, from the config. The bodies, as verified in `~/scratch-tick-review/fast_encode.clj`:
- XY at 16 bits: `(unchecked-short (long (* (t/clamp-coord x) 32767.0)))`
- XY at 8 bits: `(unchecked-byte (long (Math/rint (* (t/clamp-coord x) 127.0))))`
- colour at 16 bits: `(unchecked-short (long (* (t/clamp-unit c) 65535.0)))`
- colour at 8 bits: `(unchecked-byte (long (* (t/clamp-unit c) 255.0)))`
- a literal `(.put buf (byte 0))` pad in 16/8 and 8/8 only

Each channel is read as `(double (.nth p i))`. This is the same truncation and `rint` as today, and NaN still gives 0. `(.nth p i)` throws past the end just as `(p i)` does, and points are already IFn vectors, so `Indexed` covers them. With `*unchecked-math* :warn-on-boxed` the file compiled with no boxed-math or reflection warning (*Ran*).

Keep `normalized->output-xy`/`-color` for `output-config-test` and `ilda-export-test`, with the depth hinted `^long`, and have the writers share their arithmetic with them rather than copy it.

**Wire bytes: unchanged.** *Ran*: 16,000 frames × 4 layouts, 4.78 M points, with NaN, ±Inf, −0.0, ±1e300, `nextUp`/`nextDown` of ±1, the k/127 ± 1e-12 and k/32767 edges, and 2 % of channels as Long 0 or 1. Bytes compared with `Arrays/equals` against `wrap-channel-message ∘ frame->packet` gave 0 mismatches.

These tests pin it:
- `laser-show.idn.reference-test`: the 16/8 headers, tags, CNL and CFL against the Bonn trace;
- `laser-show.idn.encoder-wire-test`: exact samples for standard, default and compact, through idn-mock-receiver;
- `laser-show.idn.wire-property-test`: all four layouts, including `(make-config 16 8)`, for ranges and monotonicity;
- `laser-show.backend.idn-stream-test`: sizes, padding, timestamps and truncation;
- `laser-show.idn.output-config-test`: the conversions, NaN and the clamps.

**Gap:** nothing pins exact bytes for the edge values in every layout. Commit a golden recorded before the change (the SHA-256 of the scratch probe's seeded frames, per layout, with and without config).

**Risk:** low. Encoder only, not the safety stage. **Severity: High.**

### P2 (Med): per frame, the packet is built twice and the send allocates about 8.2 KB
`stream.clj:262-265` and `:287-290` (`byte-array` + `.get`), `hello.clj:29-38` (`create-packet-header`: a `ByteBuffer` of 4 bytes), `hello.clj:110-116` (a second `(+ 4 n)` array and two `arraycopy`s), `hello.clj:59` (a new `DatagramPacket` per send), `driver.clj:117` (`{:sequence seq-num}`, a map per packet). *Read.*

At 500 points at 16/8 that is 4,012 + 4,016 bytes of arrays, zero-filled and copied, plus about 150 B of small objects: about 8.2 KB a frame, about 98 MB/s at 200 × 60. The alloc profile agrees: 95.6 % of the packet stage's bytes are `byte[]`, and the stage is 4.5 % of all allocation. The CPU is small: about 16 KB of memset and memcpy a frame is 0.1–0.3 ms a tick at 200 lasers (*unverified*; `Numbers.byte_array` is 0.0 % of samples).

**Fix:**
- The session's buffer keeps bytes 0–3 for the Hello header. The encoder writes the channel message from offset 4 and returns its length.
- `send-frame!` writes the command, flags and sequence at 0..3 and sends `(.array buf)`, 0, `len` through one `DatagramPacket` per session, made in `open` (`setLength`, as `lsps.clj:102-105` does).
- Keep a send seam that takes (socket, packet), since `engine_wire_test.clj:219`, `:238` and `streaming_engine_test.clj:52`, `:397` redef `hello/send-packet-to`; update those tests with it.
- Keep `frame->packet`, `-with-config` and `wrap-channel-message` as thin wrappers that copy the new writer's output, so the oracle tests stay as they are.
- The scorecard's `:encode` (22,554 B per 1,001 points, `test/laser_show/perf/scorecard.edn:42`) should then measure the session path. It should fall by about 16 KB, *unverified*.
- `DatagramSocket.send` copies into a temporary direct buffer before it returns (JDK 15+, JEP 373), so reusing the array on the engine's own thread is safe.

**Wire bytes:** unchanged; pinned by `encoder-wire-test`, `reference-test` and `hello-test`.

**Risk:** low. **Severity: Med.**

### P3 (Med): per-frame setup the session already knows
*Read.* Each frame pays:
- **kwargs on the encoder.** `& {:keys …}` on `frame->packet` (`stream.clj:271`) and `-with-config` (`:239`): a `RestFn`, an `ArraySeq` and a map per call. The `ArraySeq` shows in the alloc profile.
- **`max-points-per-message` every frame** (`:245`, `:274`). `get-tags-for-config`'s `case` builds and hashes a fresh `[xy colour]` vector, `calculate-scwc` calls `vec` on the tags, and the `packet-size-*` maths is generic. `open` already stores the result as `:max-samples` (`driver.clj:24`).
- **`limit-points`** (`:222`), which can't cut on the engine path: sanitize cut to the smaller, with-config limit (`output/driver.clj:215`).
- **The packet vector.** `create-idn-stream-packets` returns a one-element vector (`driver.clj:82`) that `doseq` walks through a chunked seq (`:115`).
- **Keyword destructures** of the 18-key session map: 5 hash lookups at `driver.clj:105`, more in the helpers.

All told this is about 0.5–1 µs a frame, 0.1–0.2 ms a tick at 200, *unverified*.

**Fix:** an encoder value built in `open`: the writer, `bytes-per-sample`, the padded tags, `scwc`, both size overheads and both limits, all as primitives or fields. `send-frame!` then calls `(stream/write-message! buf enc frame channel-id ts dur config? close? single-scan?)` with positional arguments, as many as needed. Drop the vector and the `doseq`.

**Wire bytes:** unchanged (`idn-stream-test`, `encoder-wire-test`). **Severity: Med.**

### P4 (Med, live only): one atom CAS'd by all 200 engine threads every frame
`driver.clj:100`, `:113`. `(swap! stream-log-counter inc)` runs on every frame even with logging off: 12 k CASes a second on one cache line from 8 cores, and a new `Long` once the count passes 127. The stage probe runs on one thread, so it can't see the contention. Live, each CAS can miss the line in another core's cache (about 100 ns or more each, *unverified*).

**Fix:** read `(dev-config/idn-stream-logging?)` first and count only when it is on, or keep the counter per session. No byte changes. **Severity: Low–Med.**

### P5 (Med, measure first): the UDP send itself
`hello.clj:55-59`, `driver.clj:125`. *Read.*

There are 12,000 `send`s a second. Each goes through `DatagramSocket` → the adaptor → `DatagramChannelImpl.blockingSend`:
- `p.getSocketAddress()` makes a new `InetSocketAddress`, and the target is checked, because the socket is unconnected;
- the heap array is copied into a temporary direct buffer;
- then the `sendto` syscall does a route and PCB lookup for each datagram.

On loopback the kernel also copies the datagram into the sink. None of this is in the stage probe. `getThreadCpuTime` counts system time, so it all lands in the live run's 3.3 engine cores. At 20–50 µs a send it would be 0.25–0.6 cores (the last review's guess, *unverified*).

**Fixes, after measuring:**
1. P2 takes out the Java-side allocations, but not the copy into the direct buffer.
2. `DatagramSocket.connect` in `open` (and again after `on-error` re-resolves) skips the per-send address work. It needs the owner's decision: a connected UDP socket raises `PortUnreachableException` after an ICMP reply, which changes error and status behaviour under C-x, and `verify-output-lifecycle` covers `recover!`.
3. A direct `ByteBuffer` + `DatagramChannel.send` would remove the copy. It is out unless the channel is non-interruptible: an interrupt mid-send would close it, which changes Stop and close.

**Probe:** JFR on the live run, `jdk.ThreadCPULoad` user and system time for `idn-streaming-*`, and a counter of wall time in `send-packet-to`. **Severity: Med.**

### P6 (Info): the probe charges the packet stage for a cold second pass over 14 MB of points
*Read*, sized from object layout. A point is a 5-element `PersistentVector` (about 40 B for the header, about 40 B for its tail array) plus 5 `Double`s (80 B): about 140–160 B, so 100 k points is about 14–16 MB a tick. The probe runs each stage over all 200 lasers before the next stage starts. So the packet stage walks that 14 MB after sanitize did, past the M1 P-cluster's 12 MB L2.

Live, each engine runs sanitize, then the packet, on one laser's frame of about 75 KB, which is warm in cache. The probe therefore likely overstates the memory part of the packet stage, and the skid on `Util.equiv` (section 2) fits that picture. This changes no fix. It bounds what P1 can show in the probe, and it argues for P7.

### P7 (Larger): a packed point representation at the driver boundary
If lane 07 (`07-frame-representation.md`) moves frames to a packed `double[]` (stride 5), the writers in P1 become a loop over a primitive array: no `nth`, no `doubleCast`, and about 40 B a point instead of about 150 B. That would be perhaps 3–5 ns a point, about 0.3–0.5 ms at 200 (*unverified*).

It changes the driver contract (`docs/OUTPUT_DRIVERS.md` §2: a frame is a vector of `[x y r g b]`) and the add-on API, so it needs the owner's decision. A version that keeps the contract: `sanitize-frame` emits the packed array alongside its result. That is the safety stage, so it needs the owner's yes and the full gate, and it must not change which points light or where.

### P8 (Low): reuse the encoded samples when the frame hasn't changed
`sanitize-frame` returns a new header over the same tree when every point is good and the first is dark (`frame_rules.clj:48-52`: `vec` drops the frame's `{:tick :at-ns :fit}` meta, so it isn't `identical?` to its input). A session could keep the engine's pre-sanitize frame and its sample bytes, compare with `identical?`, and rewrite only the headers (timestamp, duration, sequence, and the config block when due). In the stress scenario this is never hit, since the circle turns every tick. In a real show it is hit only if the show clock hands out the same vector for a still cue, which it doesn't today (`projector-frame` composes every tick). Not worth doing until it does. *Read.*

## 4. Proposed cuts

### Quick wins
1. **P1, the per-layout writers.** Files: `idn/stream.clj`, `idn/output_config.clj` (hint `^long` on the depth), `idn/driver.clj` (choose the writer in `open`). Effort S.
   - Steps: record the edge-value golden (template: the scratch probe); add the 4 writers; route `frame->packet*` through them; run `reference-test`, `encoder-wire-test`, `wire-property-test`, `idn-stream-test`, `output-config-test` and `hello-test`.
   - Risk: low. Probe: the stage probe's packet column at 50/100/200, alone on the machine; target ≤ 3 ms at 200.
2. **P4, the counter only when logging is on.** `idn/driver.clj`. Effort S. Risk: none. Probe: the live run's engine cores (small; it rides along with 1).

### Medium refactors
3. **P2 + P3, a session encoder and zero-copy datagrams.** Files: `idn/stream.clj` (`write-message!` from offset 4, returning the length; positional arguments), `idn/hello.clj` (write the header into a buffer; a packet-based send seam), `idn/driver.clj` (the encoder and the `DatagramPacket` in `open`; no vector, no `{:sequence}` map); the redef tests updated. Effort M. Risk: low.
   - Probe: the scorecard's `:encode` on the session path, which should be close to 0 B of packet per frame; then lower the baseline.
   - Also the stage probe's packet column, changed to call the session path rather than `frame->packet` + `wrap`.
4. **P5, measure the send.** Run JFR on `live-200-lasers-test`. Then, if the owner accepts `PortUnreachableException` reaching `on-error`, connect the socket, and model-check it with `verify-output-lifecycle`. Effort M.

### Larger efforts
5. **P7, a packed frame at the driver boundary.** This depends on lane 07 and needs the owner's decision on contract §2 and the add-on API, or the safety-stage variant with the full gate. Effort L. Probe: a new stage-probe column, "packet from packed", plus the scorecard.

## 5. Order of work and dependencies

Do P1 first. It is independent of every other lane and is most of this lane's gain. P4 rides along with it. P3 and P2 come next and touch only `idn/`. P5 waits for a JFR measurement by the one agent alone on the machine, then an owner decision. P7 waits on lane 07's representation decision.

The stage probe's packet column should change with P2 and P3 to time the session path the engines use (`stress_test.clj:103-113` today calls `frame->packet` + `wrap-channel-message`). W4 (sanitize) is the sanitize lane's, not this one's.

## Probes that would settle each claim

- **P1:** the stage probe's packet column, before and after; `scorecard` `:encode`.
- **P2:** `scorecard` `:encode` on the session path, and alloc-profile bytes for the packet stage.
- **P3 and P4:** the stage probe (P3); a live run of the engines' CPU per laser (P4).
- **P5:** JFR `jdk.ThreadCPULoad` system time on `idn-streaming-*`.
- **P6:** a stage probe variant that runs sanitize and packet per laser back to back. If the packet column drops with no code change, the memory share is real.

## Verification of the High findings (2026-12-19, a second reviewer at HEAD)

- **P1 (one writer per layout): confirmed, gain slightly overstated.** The byte-compare probe re-ran: 16,000 frames × 4 layouts, 4,780,776 points, 0 mismatches (it covers `frame->packet`; the with-config path shares `write-point!`). Session configs are checked to `#{8 16}` (`output/driver.clj:170-186`), so choosing the writer in `open` is safe and can't go stale; a plain-map config with another depth would throw in the writer's `case`, where today it encodes as 8-bit. The "86% dispatch" share counts the `Util.equiv` identity fast path (skid from cold point loads) as removable. Sanitize walks the same 100 k cold points in 3.66 ms, so the walk's memory floor is about 1.5–2 ms; plus 1–1.3 ms of real work. **Corrected gain: about 7–8 ms of 10.67 ms**; live about 0.4–0.5 cores.
