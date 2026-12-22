# 12 — Apply perf research: backend/, idn/, output/ (read-only audit)

Scope: `backend/{streaming_engine,multi_engine,output_runtime}.clj`, `idn/{stream,driver,hello,output_config,frame_rules}.clj`, `output/{sample_format,api,lsps,driver}.clj`.
Method: source reading only. Nothing measured. Every gain below is **unverified** until the scorecard or a probe says so.

## Verdict
The hot encode path is already at the top step of the 01 ladder: packed `Frame`, a macro-specialised `point-writer` called through `IFn$OOLO` with a primitive `long i`, `ByteBuffer` and `DatagramPacket` reused per session, primitive-hinted `xy->16`/`color->8`, and `sample_format/encode-points!` on primitive int/double arrays. The path's own files have no reflection (baseline has no entries for them). The remaining wins are small and sit at per-send or per-frame level, not per point.

## Ranked findings

### 1. `multi_engine.clj:127-129` `stamp`, plus `:226` and `:259` meta layering
- Problem: per frame per projector, `stamp` runs `select-keys` twice and `merge`, so it builds 3 maps. `show-frame` then does `vary-meta assoc :fit` (new map and a new Frame), and the provider does `vary-meta assoc :fit` again. `send-provided!` reads the meta once. `sanitize-frame` then discards it. That is about 6 small maps and 2-3 Frame copies per frame.
- Fix: one `with-meta` with a literal map built from direct `get`s: `{:tick (:tick s) :at-ns (:at-ns s) :present-at-ns .. :point-budget ..}`. Nil-valued keys must still behave the same: today `select-keys` omits absent keys, and `send-provided!` destructures with nil as the default, so equal. Fold the `:fit` assoc into the same single meta write where it is known.
- Gain: tens of allocations per frame, a few hundred bytes. At 60 fps × N lasers it is noise next to the effect work. Small.
- Risk: low, but `multi_engine` holds `projector-frame`, `guard-safety` and the `stamp` of `[]` on failure, which are **safety-stage files (ask-first)**. `stamp` itself is not a limit, but it is inside `guard-safety`'s fail-dark catch. **Flag only**: no change without the owner's yes and the pre-land checklist.
- Verify: allocation scorecard `:projector-frame*` metrics before and after (the baselines are in `test/laser_show/perf/scorecard.edn`).

### 2. `streaming_engine.clj:216-228` `frame-result` and `:294-330` `update-stats`
- Problem: per send. `frame-result` returns a 2-vector `[transfers duration]` that boxes two Longs, and `(Math/round (double ..))` goes through boxed values. `update-stats` builds a `Stats` record per send (already a typed record, good) inside `swap!` on an atom. The CAS retries if another thread (the status poll) swaps, so the Stats and its boxed doubles are allocated twice on contention. `send-ctx` makes a 4-key map per send.
- Fix: (a) have `send-frame!` return nothing and write `transfers` and `duration-us` through a small reusable mutable holder or a primitive-returning fn pair. (b) Replace the `swap!` with a single-writer `volatile!`/`reset!` if only the engine thread writes stats. The `swap!` on `:frames-skipped` and `:last-attempt-ns` is also on that thread. Check with `grep` that no other thread writes it before changing.
- Gain: a few hundred bytes per frame. Not measurable against UDP send cost.
- Risk: medium. This is the output lifecycle (C-1…C-13), and AGENTS.md requires `output-runtime-walk-test` plus `verify-output-lifecycle` for changes to the engine. Not worth it for the gain. **Recommend skipping**, noted for completeness.

### 3. `idn/stream.clj:162-182` header writers have untyped args
- Problem: `write-channel-message-header!`, `write-channel-config-header!` and `write-frame-chunk-header!` take untyped params (`total-size`, `timestamp`, `duration-us`, `flags` …). `bit-and`, `bit-shift-right` and `bit-or` on them go through `Numbers` on boxed Objects. Each call boxes a Long at the `write-message!` call site (`total-size`, `timestamp-us`, `duration-us` are long locals). `write-service-config-tags!` uses `doseq` over a vector plus `(short tag)` on a boxed Long, about 8 boxed iterations. The tags go in only every 200 ms, so it is rare.
- Fix: hint the parameters `^long` (the fns have 4-5 args, under the 4-arg primitive-fn limit only for some: `write-channel-message-header!` has 6, so it can't take prims. Make it `definline`/macro-free by inlining into `write-message!`, or pass `(long ..)` casts inside and keep the signature). Replace the `doseq` with an `int-array` of tags in `Encoder` and an index loop with `.putShort`.
- Gain: about 5 boxed Longs per message, a few dozen bytes. Negligible.
- Risk: low. It is not the safety stage, but the oracle tests (`idn.reference-test`) pin the bytes, so the byte-exact test is a cheap check.
- Also: `stream.clj` has no `(set! *warn-on-reflection* true)` or `*unchecked-math* :warn-on-boxed`. Adding both to `stream.clj`, `driver.clj`, `hello.clj` and `streaming_engine.clj` is how the boxing above gets enumerated. `frame_rules.clj` already does it. The reflection check can fail the build only if reflection exists, and the path allows none, so it would be an audit aid. **Do it first**: it is free and may list more than I found by reading.

### 4. `idn/driver.clj:72-76` `config-due?` and `:84` `get-next-sequence!`
- Problem: per send, `config-due?` takes boxed `last-config-ns` and `last-send-ns` (nil-able, so they can't be prims) and calls `(timing/ms->nanos CONFIG_RESEND_INTERVAL_MS)`, which is cheap. `get-next-sequence!` does `swap!` on an atom with `bit-and` on boxed values: one Long alloc beyond the Long cache (>127). The session is single-threaded per engine, so an atom is not needed for the CAS.
- Fix: keep session state in one `long[]`-backed or `AtomicLong` holder (`last-config-ns`, `last-send-ns`, sequence) with `-1` as the "nil" sentinel. `send-frame!` then reads and writes primitives.
- Gain: about 4 Longs per send (~64 B). Small.
- Risk: low to medium: `on-error`/`close!` read these atoms from other code paths (`send-close-pair!` calls `get-next-sequence!` from the closing thread; the engine joins first per C-3/C-4, but check).

### 5. `idn/stream.clj:300-310` `frame-scan-duration-us` / `draw-duration-us`
- Problem: `frame-scan-duration-us ^long [^long n scan-rate interval-us]` has 2 untyped args, so it can't be a prim-fn (max 4 args, arg types must all be `long`/`double`/Object, which is allowed, but the mixed signature `^long [^long Object Object]` is not primitive-interface compatible: Clojure only emits prim interfaces when every arg is long/double). `(:scan-rate session)` and `(:frame-interval-us session)` are boxed on every call, in `wire-duration-us` (driver) and `default-duration-us` (engine). `draw-duration-us` does `(/ (* 1e6 (dec samples)) scan-rate)`, a double divide. Fine.
- Fix: `^long` the two args at the call sites with `(long (:scan-rate session))` and hint the params. Saves 2 unboxings and nothing else.
- Gain/Risk: trivial. Only worth it in the same edit as #3.

### 6. `idn/frame_rules.clj:36-62` `sanitize-packed` (SAFETY STAGE, flag only)
- Problem: it scans the point array twice on the happy path: one pass counting finite points (`good`), then `first-at` (early exit), then `lead?`/`dark-at?`. Each `finite-at?` tests 5 doubles. The whole thing is allocation-free on the pass-through path. The 2-3 `loop`s carry `long` locals and are primitive. It is already good.
- Possible fix: none to propose here. A fused single pass saves one array scan of 5×n doubles, at ~µs for n ≈ 1-3k. The file is on the ask-first list and the gain is under noise. **Flag only; do not propose a change.**
- Observation: `cut-frame`'s `(max (long n) (inc safety/edge-dwell))` is correct and cheap.

### 7. `output/lsps.clj`, `output/sample_format.clj`
- `sample_format/encode-points!` is already prim-array driven, with `*warn-on-reflection*` on, and its docstring claims no allocation per point. `lsps.clj` has `*warn-on-reflection*` on. Nothing found. The claim "allocates nothing per point" should be confirmed once with the scorecard, not the code.

## What I checked and found already fine
- `write-message!`: primitive `IFn$OOLO` call through a hinted local; `loop [i 0]` is long; `.invokePrim` has no reflection.
- `limit-points`: allocates only when truncating; the log is rate-limited with a CAS.
- `driver/send-frame!`: reuses `packet-buffer` and `DatagramPacket`; `target-address!` caches the `InetAddress`; the stream logging check is one atom deref.
- `streaming-loop`: per-tick closures (`volatile!`, the `try`) are tiny; the loop uses `park-until` and `LockSupport`.
- `output_config/xy->16` and the other three: `^long [^double]`, with `clamp-coord` and `clamp-unit` from `animation.types`. I did not read those two for hints; they should be checked in the animation area's audit.

## Suggested order
1. Add `*warn-on-reflection*` and `*unchecked-math* :warn-on-boxed` to `idn/stream.clj`, `idn/driver.clj`, `idn/hello.clj`, `backend/streaming_engine.clj`; read the boxed-math warnings; this turns #3-#5 from guesses into a list (a few minutes, no behaviour change).
2. Then #3/#5 together (one small edit; byte-exact reference tests pin them).
3. Measure `idn-send` end to end with `time+` and the allocation scorecard before touching #2 or #4. Skip both unless it shows more than ~1 KB per frame.
4. #1 and #6 only with the owner's yes (safety stage).

## Remaining risks
- Everything is from reading, not measuring; the real per-frame garbage in this area may be dominated by `frame/builder` in sanitize and the effect chain upstream, not by anything here.
- The decompile and the allocation flamegraph were not run (read-only).
