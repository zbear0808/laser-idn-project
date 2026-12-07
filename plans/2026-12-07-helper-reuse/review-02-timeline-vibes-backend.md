# Prebuilt-helper audit 02: timeline, vibes, services, backend, output, idn, common, profiling

Read-only, master a42821f7. Each speed claim is *unverified* (no scorecard run). Hotness says how often the site runs.
*Ran* = checked with a REPL-free `clojure -M -e` probe (Clojure 1.12.6, JDK 25.0.5):
- `(max ##NaN 0.0)` and `(max 0.0 ##NaN)` both give `##NaN`, and `(-> -0.0 (max 0.0) (min 1.0))` gives `0.0`;
- `(Math/clamp -0.0 0.0 1.0)` gives `0.0`, and `(Math/clamp ##NaN 0.0 1.0)` gives `##NaN`;
- `(chunked-seq? [1 2])` is false, `(chunked-seq? (seq [1 2]))` true, `(chunked-seq? (range 5))` true, `(chunked-seq? (seq {:a 1}))` false.

Severity: should-fix / nit.

---

## A. common/ itself

A1. **`u/seek`'s chunked fast path never runs for a vector**: `src/laser_show/common/util.clj:190-207`. *Ran*. should-fix (speed, unverified).
`(chunked-seq? coll)` is tested on `coll` itself, and a PersistentVector is not an IChunkedSeq (only `(seq v)` is). So a vector, which is what all 17 src callers pass (views, input/midi, events/core), takes the slow `first`/`next` path. On a vector's ChunkedSeq, `next` allocates a new ChunkedSeq at every step. Only a `range` or a seq someone already made gets the fast path.
Fix: `(let [s (seq coll)] (if (chunked-seq? s) …chunk loop over s… …slow loop over s…))`, or more simply `(reduce (fn [_ x] (when (pred x) (reduced x))) nil coll)`. That uses IReduce on vectors, maps and ranges, and seqs otherwise.
Equivalence: both return the first element for which pred is truthy, else nil. With reduce the result is the same for nil and false elements, because `(pred nil)` decides either way. Hotness: per event or per UI render today (no frame-path callers in this area).

A2. **`u/assoc-some` uses `partition` plus `(map vec)`**: util.clj:167-176. nit (cleaner and faster, unverified).
It builds a lazy seq of seqs, then a vector per pair, then `comp second` per pair. A `loop` over `kvs` with `(if (some? v) (assoc m k v) m)` does the same with no intermediate seqs.
Keep `(or m {})` so a nil m still returns `{}`, and keep the odd-count throw. Its callers are timeline/model.clj:68 and model.clj:1408: per event.

A3. **The `->map` docstring is in the wrong place**: util.clj:137-141. nit.
`(defmacro ->map [& symbols] "ex > …" (map-into …))`: the string comes after the arglist, so it is a body form and is discarded. `(doc u/->map)` shows no docstring. Move it before `[& symbols]`, and delete the `#_(zipmap …)` line.

A4. **`u/map-into` uses `(juxt key-fn val-fn)`**: util.clj:127-130. No change.
For two fns, juxt allocates the same 2-vector a hand-written `(fn [x] [(kf x) (vf x)])` would. Replacing it with a `reduce` over a transient using `assoc!` would save one small vector per element, which is negligible. Its callers are not on the frame path.

A5. **`u/filter-keys` and `u/filter-vals` call `(transient m)`**: util.clj:91-114. nit, a risk to note.
A sorted map is not IEditableCollection, so these throw ClassCastException on one. They also return nil for a nil m, where `(into {} (filter …) m)` returns `{}`. Every substitution below has to respect both points.
Already known: `remove-keys` and `remove-vals` pass their arguments in the wrong order.

A6. **`u/clamp`**: util.clj:24-37. No change; it does what its docstring says.
It returns `low` or `high` as passed (a Long stays a Long), and it is boxed, so it is wrong for per-point code. That is why the primitive clamps in section B exist.

A7. **timing.clj: dead API, and no `*warn-on-reflection*`.** nit.
- With no src caller (tests only): `nanotime-us`, `nanotime-ms`, `precise-sleep-until`/`-nanos`/`-us`/`-ms`, `measure-nanos`/`-us`/`-ms`, `fps->interval-us`, `fps->interval-ms`, `interval-nanos->fps`, `interval-us->fps`, `interval-ms->fps`.
- With no caller at all: `nanos->micros`.
- `precise-sleep-until` busy-waits and calls `Thread/sleep`. Kondo bans `Thread/sleep` outside common.timing, so the ban protects it. Since only tests use it, the owner could move it into test-support.
- Sites that should use `timing/nanos->micros`: show_clock.clj:116 `(quot (long render-ns) 1000)` and streaming_engine.clj:549 `(quot interval-ns 1000)`.
- No helper exists for ms→ns, which is written out by hand at 8 sites: streaming_engine.clj:140, 141, 719, 819; output_runtime.clj:235; idn/driver.clj:129; worker.clj:28; and the ns→ms `quot` at multi_engine.clj:132, addons.clj:325, streaming_engine.clj:823 and worker.clj:33. A `timing/ms->nanos` and a `timing/nanos->ms` would name them.
- The namespace sets `*unchecked-math*` but never `*warn-on-reflection*`. All of its interop is static today, so this is harmless.

A8. **worker.clj**: `daemon-factory` is the only thread helper. Three call sites build a daemon `Thread` by hand (see B6). Read.

---

## B. Frame and tick path (services/, backend/, output/, idn/)

B1. **Two private primitive clamps that are copies of `animation.types` fns**: should-fix (cleaner; same bits, no speed change).
- `src/laser_show/output/sample_format.clj:49-53`, private `clamp ^double [v lo hi]`. Used only as `(clamp v -1.0 1.0)` (:65) and `(clamp c 0.0 1.0)` (:71). Per point per field (LSPS and add-on encoder).
- `src/laser_show/idn/output_config.clj:98-102`, the same private `clamp`. Used only as `(clamp value -1.0 1.0)` (:113) and `(clamp value 0.0 1.0)` (:128). Per point (IDN encoder).

The (-1, 1) form is exactly `t/clamp-coord` (types.clj:72). The (0, 1) form is exactly types' private `unit` (types.clj:79), which is also the same as `effects.common/clamp-normalized`. All of these keep NaN and -0.0 as they are, so every site gives the same bits.
Fix: make `t/unit` public (perhaps as `t/clamp-unit`), use `t/clamp-coord` and it in both encoders, and point `clamp-normalized` at it. Both namespaces already require `animation.types`. Read.

Do **not** substitute `Math/clamp` or `(-> v (max lo) (min hi))`: both turn -0.0 into 0.0 (*Ran*). That changes the bits for -0.0 (a different sign bit before scaling, though the same code after `long`). `Math/clamp` also throws when lo > hi.

B2. **`frame_service/render-item-tree-by-zone` repeats `merge-zone-maps`**: `src/laser_show/services/frame_service.clj:302-314`. should-fix (cleaner).
The inline `reduce`/`reduce-kv`/`update`/`concatenate-frames` is the body of `merge-zone-maps` (:363-378) word for word. Replace it with `(merge-zone-maps child-zone-maps)`, which needs a `declare` or a move above. Hotness: per group per cue per tick. Equivalent.

B3. **`frame_service/wrap-into-loop` calls `mod` on doubles**: frame_service.clj:234. nit (faster, unverified).
`(mod (- beats s) (- e s))` boxes both arguments. `u/mod-double` gives the same bits. `u/fmod` rounds differently, so don't use it. Hotness: per looping cue per tick, and per replaying show per tick (cue-render :493).
The same `(mod … 4.0)` appears at show_clock.clj:225 (per tick, beat index). That one goes through `int`, so `u/fmod` would be fine there too, but the gain is nil.

B4. **Hand-written 0..1 clamp in `frame_service/dimmer`**: frame_service.clj:460, `(-> (double v) (max 0.0) (min 1.0))`. nit.
This is one more copy of the timeline `clamp01` family (D1). Per replaying show per tick, only below 1.0.

B5. **`show_clock` and `output_runtime` each define private `whole` and `tens`**: should-fix (copies that disagree).
- `src/laser_show/services/show_clock.clj:188-190`: `(Math/round (double x))`, which throws an NPE on nil. A nil `:fps` or `:min-fps` from `compose/cue-warnings` drops the whole status for that tick, because it is inside status-step's catch.
- `src/laser_show/backend/output_runtime.clj:237-239`: the same fns with a `(number? x)` guard. NaN rounds to 0 and ##Inf to Long/MAX_VALUE.

Both round fit-guard and compose loads "so it changes only when the load does". Make one public pair in `animation.fit-guard`, which owns those numbers, reading `(when-let [d (cue-timing/finite x)] (Math/round (double d)))`. Hotness: per tick (show_clock, every stats-interval-ms) and per status poll. Read.

B6. **Hand-made daemon threads beside `worker/daemon-factory`**: nit (cleaner).
- streaming_engine.clj:671-679 (close-session!) and :777-778 (start!), and show_clock.clj:430-431: each does `(doto (Thread. r name) (.setDaemon true))`.
- `worker/daemon-factory` is the same code, but behind a ThreadFactory. Add `worker/daemon-thread ^Thread [name ^Runnable r]` (with `daemon-factory` built on it) and use it at the 3 sites. Not output_runtime.clj:492: a shutdown hook must not be a daemon, and it never starts.
- `streaming_engine/join-within` (:654-662) and `worker/join-fully` do different things on purpose (their docstrings say so); join-within could move next to join-fully in worker. nit.
- `output_runtime/await-termination` and `stop-lifecycle!` (:425-449) are **not** `worker/stop!`. They wait twice (timeout, then CLOSE_MS after shutdownNow) and report the interrupt differently. Don't swap them.
- `output_runtime`'s `!runtime` :idle/:open/:closed with `closed?` (:96) repeats the shape of worker's runtime, but has no generation and has a ticker and a queue. No clean swap. Read.

B7. **Hand-made finite checks that should be `cue-timing/finite`** (AGENTS.md "Bad values"): should-fix (cleaner, same semantics).
- `backend/streaming_engine.clj:359-360` `duration?`: `(and (number? x) (Double/isFinite (double x)) (not (neg? x)))` on a driver's `:send-frame!` return. Fix: `(when-let [d (cue-timing/finite x)] (not (neg? (double d))))`. Per frame per engine.
- `idn/stream.clj:570` `clamp-scan-rate`: `(when (and (number? rate) (Double/isFinite (double rate))) …)`. Fix: `(when-let [r (cue-timing/finite rate)] …)`. Per edit and per projector setup.
- `output/scan_rate.clj:19` `bound`: the same.
- `output/driver.clj:438` `plain-edn`: `(number? x) (let [d (double x)] (if (Double/isFinite d) d ::drop))` becomes `(number? x) (or (cue-timing/finite x) ::drop)`. Per status poll per driver.
- `backend/multi_engine.clj:80`, engine-inputs' `:brightness`: **safety stage, owner's call.** I would make it `(some-> (cue-timing/finite brightness) test-pattern/clamp-brightness)`, which is equivalent.
- `idn/frame_rules.clj:9-10` `good-value?` and `animation/safety.clj:49-50` `finite-number?`: **safety stage, owner's call.** These are per point; a primitive-boolean predicate is right there. cue-timing/finite returns an Object, so I would not swap even with approval, only share one `^boolean finite?` between the two.

B8. **Per-point `doseq` over a frame vector**: nit (faster, unverified).
- idn/stream.clj:388 and :425 (frame->packet-with-config, frame->packet) and idn/fragmentation.clj:188 (write-points!): `(doseq [point points] (write-point! …))`.
- On a vector, doseq walks a ChunkedSeq: no per-point allocation, but one per 32-point chunk. `(run! #(write-point! buf % output-config) points)` goes through IReduce with no seq at all, and keeps the code just as plain.
- Hotness: per point, per IDN frame. Equivalent: the same order and side effects, and doseq's nil return is not used. This is the IDN oracle path, so check it against `laser-show.idn.reference-test`, with no change to the oracle.

B9. **Smaller seq idioms per tick in frame_service and show_clock**: all nit.
- frame_service.clj:613-614: `(filterv (complement no-light?) playing)` becomes `(u/removev no-light? playing)`. Per cue per tick (only with a no-light item). Equivalent.
- frame_service.clj:641: `(mapcat val (remove … clips-by-track))` inside `into` becomes the transducer `(into [...] (comp (remove …) (mapcat val)) clips-by-track)`. Per tick on track-effect timelines.
- frame_service.clj:676 `key-reaches`: `(distinct (concat refs (keep …)))` is per key per tick (preview's ref-frames). `(into [] (distinct) (concat …))` gives the same order eagerly.
- frame_service.clj:726: `(into {} (map (fn [pid] [pid (delay …)])) (keys (:outputs routing)))` becomes `(u/map-into identity #(delay (laser-frame cues routing %)) (keys …))`. That is cosmetic; a `reduce-kv` over `(:outputs routing)` would skip the keys seq. Per tick.
- frame_service.clj:105 (get-active-zone-effects): `(into [] (for …))` with `sort-by` and a vector key per comparison. It is fine as is; a transducer would only save the lazy `for`. Per tick.
- show_clock.clj:229: `(into {} (filter (comp seq val)) m)` looks like `(u/filter-vals m seq)` but is **not equivalent**. `filter-vals` returns nil for a nil m, where into gives `{}`. That changes `value'` against `held` (`show-time/app-status`), and with it how often `:show-clock/status` is sent. Leave it, or write `(or (u/filter-vals m seq) {})`.

B10. **`timeline/model/track-effects?` uses `tree-seq` per tick**: `src/laser_show/timeline/model.clj:87-91`, called from frame_service render-frames (:633) per timeline cue per tick. nit (faster, unverified).
`(some … (tree-seq …))` builds a lazy tree walk every tick. A recursive `some`, like `any-takes?` (:616-619), does the same with no seq per node. Equivalent: truthiness only. `leaf-track-ids` (:129-134) has the same shape, but runs only when track effects exist.

B11. **output/driver.clj**: all nit.
- :173: `(into {} (map (fn [[id d]] [id (descriptor d)])) @!drivers)` becomes `(update-vals @!drivers descriptor)`. Equivalent (it also keeps the map's meta).
- :85: `(filterv #(not (contains? driver %)) required-keys)` becomes `(u/removev #(contains? driver %) required-keys)`.
- :378-387: `clamp-scan-rate` is a pass-through to `scan-rate/clamp-to-range` (deslop's pass-through rule). The owner may keep it as the API name.
- :337: `(first (remove taken (map … (iterate inc 1))))` is fine as is; seek would work on an infinite seq too, so nothing is gained.

B12. **output/discovery.clj**: nit.
- :56: `#(first (filter string? (:broadcasts %)))` becomes `#(u/seek string? (:broadcasts %))`.
- :111: `(first (filter (fn [[_ n]] (< 1 n)) (frequencies …)))` becomes `u/seek`.

Both run per scan or per add-on load.

B13. **idn/hello.clj:124, 169, 188, 207**: `(byte-array (concat header payload))` boxes every byte through a lazy seq. A 4-line `concat-bytes` with `System/arraycopy` would do it. Per Hello packet (scan and ping): rare. nit.

B14. **output_runtime.clj:330-339**: `(into {} (map (fn [id] [id …])) (distinct (concat (keys wanted) (keys registry))))` becomes `(u/map-into identity #(…) (distinct (concat …)))`. Per status poll. nit.

---

## C. Duplicate private helpers (timeline, vibes)

C1. **`clamp01` and the inline 0..1 clamp**: should-fix (cleaner).
All of these compute `(-> (double v) (max 0.0) (min 1.0))`:
- timeline/replay.clj:141 `clamp01`;
- timeline/recording.clj:1744 `clamp01`;
- timeline/quantize.clj:31 `clamp-unit`;
- inline at timeline/model.clj:957 and services/frame_service.clj:460.

Known copies elsewhere: animation/pulses.clj:201 and views/components/preview.clj:70. Unlike B1, these are max/min clamps, which turn -0.0 into 0.0 and keep NaN (*Ran*). That makes them equal to `Math/clamp`, and different from `t/unit` only on -0.0, which no consumer can tell apart (amounts and fader values, compared with `==`).
Fix: one public `^double` 0..1 clamp, either `t/clamp-unit` (B1) used everywhere, or `Math/clamp` with hinted doubles. Hotness: per event and per index build. replay's runs per show-index build, not per tick.

C2. **`replay/finite-point?` and `recording/finite-sample?` are one predicate**: replay.clj:143-149 and recording.clj:1741-1742. should-fix.
Both check `(and (cue-timing/finite b) (cue-timing/finite v))` on a `[beat value]` pair; replay's also checks `sequential?`. recording already uses `replay/fader-slots` and `replay/thin`, so make replay's public and drop recording's.
Note for the brief's known-duplicates list: `animation/safety/finite-point?` is a **different** predicate (a 5-field LaserPoint), not a copy of this one.

C3. **The curve-points builder is copied between replay and recording**: replay.clj:469 and recording.clj:1822 are the same line: `(mapv (fn [[b v]] [(-> (- (double b) s) (max 0.0) (min len)) (clamp01 v)]) …)`. The surrounding "did the fader move by more than 1e-6" test is also copied (replay.clj:465-467, recording.clj:1817-1819). should-fix.
Make one `replay/curve-points [pts s len]` (and a `moved?` predicate) for both.

C4. **`index-of` / `take-index` / first `keep-indexed`**: should-fix.
- `(first (keep-indexed #(when (= x (:id %2)) %1) xs))` appears at timeline/takes.clj:190 (`index-of`), timeline/model.clj:1094 (`take-index`, a copy of takes' `index-of`), model.clj:1351 (inline) and vibes/library.clj:296 (`index-of`, comparing elements not ids).
- Add `u/index-of [pred coll]`, returning the first index where pred is true, or nil, as an eager `reduce` with `reduced` over an index counter. That gives `(u/index-of #(= id (:id %)) xs)` everywhere.
- takes.clj:259 and layout.clj:193 return derived values, so they stay `keep-indexed`, or use a future `u/seek-indexed`.
- Don't use `.indexOf`: it compares with `equals`, not `=`. `(= 1 1.0)` and `(.equals 1 1.0)` agree, but Long against Integer differs.

C5. **`insert-at`**: vibes/library.clj:298 and timeline/model.clj:1089, both `(into (conj (subvec v 0 i) x) (subvec v i))`. Model's also clamps i to 0..count; library's callers clamp i themselves (library :340). should-fix.
Make one helper with the clamp. It could live in util beside `consv`, as a vector op, for example `u/insertv`.

---

## D. Hand-written equivalents of a helper (timeline, vibes): per event unless noted

D1. **`(some #(when (pred %) %) xs)` becomes `u/seek`** (it returns the element itself). nit, cleaner.
- timeline/takes.clj:150;
- replay.clj:102 (over `(rseq seen)`) and :117;
- recording.clj:1965;
- model.clj:1168, 1194 and 1225;
- vibes/library.clj:168 and :517;
- timeline/layout.clj:309, which returns the element: `(or (u/seek #(>= (* px-per-s %) 70.0) time-steps) (peek time-steps))`.

Not equivalent where the `when` returns a derived value, so `some` stays at: takes.clj:221-222, quantize.clj:56, recording.clj:296-298 and :1817, model.clj:546 and :895, reactions.clj:112 and :226, library.clj:498, and layout.clj:507. For library.clj:168 and :517, `(some groups xs)` works only if `groups` is a set; `u/seek #(contains? groups %)` is safe either way.

D2. **`(first (filter …))` and `(first (for …))` become `u/seek` or `some`**: nit.
- vibes/library.clj:546;
- vibes/faders.clj:126 `master-at`, `(first (for [[cell chain] m :when (holds-master? chain)] cell))`: becomes `(some (fn [[cell chain]] (when (holds-master? chain) cell)) m)`. The same map order.
- vibes/reactions.clj:181, the nested grid `for`: keep it; a two-level `for` is the clearest form.

D3. **`(filterv (complement s) xs)` and `(filterv #(not …) xs)` become `u/removev`** (currently unused, so it gains callers): nit.
- vibes/engine.clj:204 and :222;
- vibes/library.clj:331, 339, 377 and 514;
- vibes/refs.clj:31;
- timeline/model.clj:1218, 1240, 1272 and 1278;
- timeline/recording.clj:1407;
- services/frame_service.clj:614;
- output/driver.clj:85.

All are equivalent.

D4. **`(into {} (map (fn [[k v]] [k (f v)])) m)` becomes `update-vals`**: nit, cleaner (update-vals also uses a transient of m's own type).
- timeline/replay.clj:167 and :183;
- timeline/recording.clj:1219, 1300 (`(update-vals open-voices :entry)`), 1301 and 1529;
- output/driver.clj:173.

Not update-vals (the value uses the key): recording.clj:1218, 1528 and 1533.
**Not equivalent:** recording.clj:1320 `{:id (:id take) :name (:name take)}` against `select-keys`, because select-keys drops missing keys. Leave it.

D5. **`(into {} (map (juxt :k identity)) xs)` becomes `(u/map-into :k xs)`**: vibes/reactions.clj:92, vibes/faders.clj:88 and timeline/recording.clj:1315.
- `(into {} (map (fn [t] [t (f t)])) ts)` becomes `(u/map-into identity f ts)`: recording.clj:1317, 1323 and 1991.
- recording.clj:64 `(into {} (map (fn [[r s]] [s r])) fader-slots)` becomes `clojure.set/map-invert`.

All nit.

D6. **`(into {} (remove (fn [[k _]] (p k))) m)` becomes a fixed `u/remove-keys`**: recording.clj:985 and :1964.
These are the callers the broken `remove-keys` should have. Once its argument order is fixed they become `(u/remove-keys m p)`, but mind A5: nil for a nil m, and a throw on a sorted map. vibes/engine.clj:238 needs both key and value, so no helper fits. nit.

D7. **`(vec (concat …))` / `concat` into `into`**: nit.
- recording.clj:264 `(vec (concat a b c …))` becomes `(u/concatv a b c …)`.
- recording.clj:1296-1297 `(update acc :items into (concat (map …) (map …)))` becomes two transducing `into`s.
- vibes/engine.clj:221 `(fnil into [])` with concat becomes `(into (or v []) cat [taken switched])`.

D8. **Grouping by hand**: recording.clj:1299, `(reduce (fn [m [role item]] (update m role (fnil conj []) item)) {} items)` becomes `(update-vals (group-by first items) #(mapv second %))`. The same order within each group. nit.

D9. **Lazy pairs per tick in `replay/source-view`**: replay.clj:272-276. nit (faster, unverified).
It does `(concat (map #(vector % false) cur) (map #(vector % true) before))`, then `(take max-recent)` with destructuring, which is one 2-vector per index, per source, per tick, per replaying show. Map each range straight to its age instead: `(map #(- beat (aget starts (long %))) cur)` and `(map #(+ (- beat (aget starts (long %))) len) before)`, then concat and take. That keeps the laziness the `take` relies on.

---

## E. Bad values: `number?` or `pos?` on a value from a file (should be `cue-timing/finite` or `/tempo`)

E1. **vibes/watchdog.clj:39 `limit-ms`**: `(and (number? v) (pos? (double v)))` on the saved `:max-hold-secs`. ##Inf passes, so the stuck-key watchdog never fires. should-fix. Per tick.
Fix: `(let [v (cue-timing/finite v)] (if (and v (pos? (double v))) v default-secs))`.

E2. **vibes/rotation.clj:38 `setting`**: `(if (number? v) (double v) default)` on saved rotation settings. NaN and Inf pass. Fix: `(double (or (cue-timing/finite v) (get defaults k)))`. Per tick (auto-advance). should-fix.

E3. **timeline/model.clj:424-425 `normalize-item`** (the reader where values enter): `(and (number? start) (>= start 0))`. ##Inf passes as a valid start, and as a valid duration. Use `cue-timing/finite`. should-fix.

E4. **timeline/model.clj:721 `spans-end`**: `(if (number? e) (max m (double e)) m)`. `(max m ##NaN)` is NaN (*Ran*), so a NaN span end makes `content-end`, and with it `effective-length`, NaN. Use `(if-let [e (cue-timing/finite (nth sp 1 nil))] …)`. Per call of effective-length, which includes ticks (playback/seek-beat). should-fix.

E5. **timeline/shows.clj:152 and :352 `tc-start`**: `(number? start)`, which lets ##Inf through to the tc range. :238 and :322 do the same with `len`. Use `(or (cue-timing/finite …) 0.0)`. Per Shows-library render and per tc chase. nit.

E6. **timeline/recording.clj:431 `count-in-beat`**: `(and (number? bpm) (pos? (double bpm)))` becomes `(cue-timing/tempo bpm)`. Equivalent; ##Inf ends at bar-floor either way. nit.

E6b. **timeline/model.clj:957, quantize-op's `:amount`**: `(if (number? amount) (-> (double amount) (max 0.0) (min 1.0)) 1.0)`. NaN passes `number?`, and max/min keep it (*Ran*), so the amount becomes NaN. quantize.clj:41 (`normalize-settings`) reads the same setting correctly: `(if (cue-timing/finite amount) (clamp-unit amount) 1.0)`. Make one shared reader (quantize's, made public) and use it at both sites. should-fix. Per quantize edit.

E7. **timeline/layout.clj:257 and :422**: `(and (number? h) (not (Double/isNaN …)))` and `(number? b)`/`(number? v)` on saved values. Inf passes :422, then gets clamped; at :257 the clamp catches it. nit.

---

## F. profiling/

F1. **frame_profiler.clj:53**: `(swap! !samples (fn [s] (vec (take-last 1000 (conj s sample)))))` copies 1,000 elements every tick while profiling is on. nit (faster, unverified).
Use a `clojure.lang.PersistentQueue` (`(cond-> (conj q x) (> (count q) 999) pop)`) or the `AtomicReferenceArray` ring the IDN samples already use (:68).
Not `subvec`: conj onto a subvec grows the underlying vector forever. Hotness: per tick, profiling only.

F2. **frame_profiler.clj:162 and :168**: `(last sorted)` on the seq `sort` returns is O(n). Trivial, per stats call. No change.

---

## Helpers to add, move or delete

| Action | Helper | Why / sites |
|---|---|---|
| fix | `u/seek` | seq first, or reduce/reduced (A1) |
| fix | `u/assoc-some` | a loop instead of partition (A2) |
| fix | `u/->map` | docstring placement (A3) |
| fix (known) | `u/remove-keys`, `u/remove-vals` | then 2 callers in recording.clj (D6) |
| make public | `t/unit` (as `t/clamp-unit`) | output_config, sample_format, clamp-normalized (B1); C1 |
| add | `u/index-of [pred coll]` | 4 copies (C4) |
| add | `u/insertv [v i x]` (clamped) | 2 copies (C5) |
| add | `worker/daemon-thread` | 3 sites (B6) |
| add | `timing/ms->nanos`, `timing/nanos->ms` | about 12 sites (A7) |
| share | `fit-guard` `whole`/`tens` (finite-reading) | show_clock and output_runtime copies disagree (B5) |
| make public | `replay/finite-point?`, plus `replay/curve-points` | recording copies (C2, C3) |
| delete or move to test-support | timing: precise-sleep-*, measure-*, nanotime-us/ms, fps->interval-us/ms, interval-*->fps; `nanos->micros` (or use it at 2 sites) | no src callers (A7) |
| keep, now with callers | `u/removev` (about 17 sites, D3), `u/concatv` (D7), `u/filter-keys` (via a fixed remove-keys) | |
| still no callers in my area | filter-indexed, remove-indexed, filterv-indexed, removev-indexed, keepv-indexed, mapv-indexed, mapcatv, consv, merge-in, exception->map | no site here needs them (`(into [] (keep-indexed …))` at replay.clj:430 could be `u/keepv-indexed`; recording.clj:295 could be `u/mapv-indexed`; both nit) |
| safety stage, owner's call | multi_engine.clj:80 brightness through `cue-timing/finite`; one shared `^boolean finite?` for frame_rules.clj:9 and safety.clj:49 | B7 |

## Count of sites per pattern (this area)

| Pattern | Sites |
|---|---|
| `(filterv (complement …))` / `(filterv #(not …))` → `u/removev` | 17 |
| `(some #(when (p %) %))` → `u/seek` | 11 |
| `(into {} (map (fn [[k v]] [k (f v)])))` → `update-vals` | 7 |
| `(into {} (map (juxt :k identity)))` / `(fn [t] [t (f t)])` → `u/map-into` | 6 (+1 map-invert) |
| hand ms↔ns conversions | about 12 |
| `number?`/`isFinite` on file or device values → `cue-timing/finite` | 12 outside the safety stage (B7: 4, E: 8) + 3 in the safety stage |
| 0..1 clamp copies (max/min) | 5 in this area (+2 known elsewhere) |
| private primitive clamp copying `t/clamp-coord`/`unit` | 2 |
| `index-of`-style `(first (keep-indexed …))` | 4 |
| `insert-at` copies | 2 |
| `whole`/`tens` copies | 2 pairs |
| hand daemon Thread | 3 |
| `(first (filter …))` / `(first (for …))` → seek/some | 4 |
| per-point `doseq` → `run!` | 3 |
| `(byte-array (concat …))` | 4 |
| `(vec (concat …))` → `u/concatv` | 1 |
| copy of `merge-zone-maps` | 1 |
