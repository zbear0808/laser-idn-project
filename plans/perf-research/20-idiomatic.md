# Idiomatic Clojure over the packed-Frame code, at little speed cost

Read-only review (reviewer agent). All perf costs are **unverified**: no scorecard or probe was run; each states the JIT mechanism it relies on. Nothing here boxes per point. Safety-stage files (`animation/safety.clj`, `idn/frame_rules.clj`, `multi_engine.clj` guard/projector-frame, `streaming_engine.clj` sanitize) are excluded: they share the stride-5 loops below (`(* 5 i)` appears in both) and could adopt the same macro only with the owner's yes and the safety-stage review.

Ranked by readability gain ÷ perf cost.

## 1. One `dark?` macro, not two — `animation/kernel.clj:35` vs `animation/frame.clj:65`
Current: `kernel/dark?` and `frame/dark-at?` are byte-identical macros (`t/blanked-rgb?` of a[base+2..4]). Used in `effects/color.clj:19,44,97` and `effects/shape.clj:21,22,418`.
Proposal: delete `kernel/dark?`; callers use `frame/dark-at?` (kernel.clj may require frame, or the reverse). 
Cost: zero (same expansion). Risk: none; a rename across 3 call sites.

## 2. A `do-points` / `loop-points` macro for the stride-5 loop
Sites: `kernel_run.clj:70,77,90`, `routing/compose.clj:212` (`fit-packed`), `effects/shape.clj:418,426,538`, `warp.clj`, `frame.clj:25`.
Current (`kernel_run.clj:77`):
```clojure
(loop [base (* 5 from)]
  (when (< base (alength a))
    ...
    (recur (+ base 5))))
```
Proposal, in `frame.clj`:
```clojure
(defmacro do-points
  "Run body with i bound to each point index from … to (exclusive) and at to 5i."
  [[i at from to] & body]
  `(let [to# (long ~to)]
     (loop [~i (long ~from)]
       (when (< ~i to#)
         (let [~at (* 5 ~i)] ~@body)
         (recur (unchecked-inc ~i))))))
```
`fit-packed` becomes
```clojure
(frame/do-points [_ at 0 n]
  (aset a at (+ cx (* s (aget a at))))
  (aset a (inc at) (+ cy (* s (aget a (inc at))))))
```
and `sweep!` becomes `(frame/do-points [i base from n] (.run kernel a base i))`.
Cost: ~0. Same primitive `long` loop after expansion; `(* 5 i)` vs an incremented `base` is one imul the JIT strength-reduces. Risk: low; macro hygiene (gensym `to#`), and keep `:warn-on-boxed` clean — the `(long ~from)` matters.

## 3. `kernel_run/same-point?` (:60) — loop instead of five copied lines
Current: five `(== (Double/doubleToRawLongBits (aget s k)) (… (aget in (+ base k))))`.
Proposal: `(Arrays/equals s 0 5 in (int base) (int (+ base 5)))` — `frame.clj:33` already uses `Arrays/equals` for bit equality (Java's double[] equals compares `doubleToLongBits`, i.e. NaNs canonicalised; raw bits differ only for non-canonical NaN payloads — check that's acceptable, else keep a 5-step `loop`).
Cost: an intrinsic/vectorised call; for 5 elements likely neutral (unverified). Risk: the NaN-payload semantics above.

## 4. `Frame` implements `IReduceInit` (and `Indexed` off the hot path) — `frame.clj:35`
Current: `Frame` is `Counted` only; `->vectors` (:187) hand-loops `point`.
Proposal:
```clojure
clojure.lang.IReduceInit
(reduce [this rf init]
  (loop [i 0 acc init]
    (if (< i n)
      (let [acc (rf acc (point this i))]
        (if (reduced? acc) @acc (recur (inc i) acc)))
      acc)))
```
then `(defn ->vectors [f] (if (frame? f) (into [] f) []))`, and tests/REPL can `(transduce (map first) …)`.
Cost: none on the hot path — it's only for off-path readers, because each step allocates a point vector. **Do not** use it per frame in effects/encode. Risk: medium-low: the ns docstring promises "No seq or nth"; `reduce` makes Frames feel like collections and invites per-point use on the hot path. Skip `Indexed`/`nth` for that reason (it would box via `point`). Owner call.

## 5. Primitive point reader for the preview — `views/components/preview.clj:50,73`
Current: each point calls `frame/channel` five times plus `frame/drawn-at?` (five more), each re-running `slot`'s bounds check and `n` dispatch (10 checked calls per point).
Proposal: read the array once, as `fit-packed` does:
```clojure
(let [^Frame f points, ^doubles a (.-a f)]
  (frame/do-points [i at 0 (.-n f)]
    (let [x (aget a at) y (aget a (+ at 1)) ...] ...)))
```
or add `frame/drawn?` as a macro over `(a at)` like `dark-at?`. Preview is a loop with state in `recur` though, so keep `loop`, just swap the reads.
Cost: faster (drops ~10 bounds checks/point). Risk: views reach into `Frame`'s field; better expose a `frame/array` accessor documented read-only, or a `drawn-at?` macro.

## 6. `idn/stream.clj:196` writer — `^long`-hinted `fn` already gives `IFn$OOLO`
Current: macro builds `(fn [^ByteBuffer buf frame ^long i] …)`, call site casts to `IFn$OOLO` and `.invokePrim` (:296).
Proposal: the `.invokePrim` is needed because the fn is held in a record field (unknown type). Keep it, but move `(frame/slot f i 0)` out: write the loop *inside* the writer (`(fn [buf frame] (do-points …))`), so the macro writes the whole frame and the call site is one plain `(write buf points)`. Removes the `IFn$OOLO` import and per-point bounds check.
Cost: one megamorphic call per frame instead of per point — faster (unverified). Risk: low; byte output pinned by IDN reference tests (outside oracle — they must stay green untouched).

## 7. `effects.clj:594,631` and `modulation.clj:241` — hand `IFn$DDLD`
These `deftype … IFn$DDLD` + `instance?` dispatch are where `^double` fn hints *can't* replace them: Clojure only emits prim interfaces for `fn` with hinted args, and a deftype resolver needs it explicitly. A small `(defmacro call-ddld [f x y i] …)` around the `instance?`/`.invokePrim` fallback (duplicated at modulation.clj:241 and effects.clj:631) would unify the two copies. Cost: zero (expansion). Risk: low.

## 8. `shape.clj:328` count + `:293` scaled-pieces → `areduce` / `amap`
`(loop [i from m 0] … (if (aget lit i) (inc m) m))` → can't use `areduce` (sub-range, booleans), keep. `scaled-pieces` → `(amap w j out (+ base (* len (aget w j))))` — note `amap` clones `w` first then overwrites (an extra copy of a small array; negligible). Readability gain small. Cost: one extra small-array clone per call (unverified, tiny).

## Not proposed
- `definline` for `frame/x`…`b`: they're already `^double` prim fns, the JIT inlines them; `definline` is officially experimental and loses the arity checks.
- `transduce`/seq over points on the per-frame path: boxes every double.
- `PointKernel` definterface → `^double` fn: `run` takes 3 prims returning void; Clojure prim fns allow ≤4 args but return only long/double/Object, and a kernel writes 5 channels, so the interface is right.
