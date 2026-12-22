# Fast and Elegant Clojure (bsless) — distilled

Source: https://bsless.github.io/fast-and-elegant-clojure/
Task: sliding window (8) over 1e6 longs, keep windows where last-first < 1000. Criterium quick-bench.

## Results (ms, 1e6 items)
| step | ms | x vs base |
|---|---|---|
| lazy seq: partition/map juxt/filter | 1159 | 1 |
| transducer (sequence + comp) | 463 | 2.5 |
| de-composed (no juxt/apply/partial) | 366 | 3.2 |
| peek/nth instead of last/first | 88 | 13 |
| keep instead of map+filter | 80 | 14.5 |
| unchecked math + long hints | 66 | 17.6 |
| window as Object[] not vector | 23 | 50 |
| long[] + index loop, cons result | 0.655 | 1769 |

## Techniques

1. **Transducers over lazy seqs** (2.5x). `(sequence (comp (map f) (filter g)) xs)` removes the intermediate lazy seqs and chunk allocation. Use `into`/`transduce`/`run!` rather than `sequence` + `doall` when you can.
   Caveat: a missing transducer (e.g. `partition n step`) means writing your own.

2. **Custom stateful transducer on a `java.util.ArrayDeque`** for a sliding window:
   ```clojure
   (defn sliding [^long n ^long step]
     (fn [rf]
       (let [a (java.util.ArrayDeque. n)]
         (fn ([] (rf)) ([r] (rf r))
           ([r x] (.add a x)
             (if (= n (.size a))
               (let [v (vec (.toArray a))]
                 (dotimes [_ step] (.removeFirst a))
                 (rf r v))
               r))))))
   ```
   Copy `partition-all`'s shape and swap the ArrayList for a deque. Caveat: state lives in the closure, so one instance per run (the `fn [rf]` outer layer gives that). Not thread-safe.

3. **Don't use `juxt`/`apply`/`partial`/`comp` in hot paths** (1.26x). `apply` over `juxt` output makes a vector and re-iterates it. Write a plain `fn` or inline the arithmetic.

4. **`peek`/`nth`, never `last`/`first` on vectors** (4x, the biggest cheap win). `last` always walks the whole collection, and not by the fast path. `peek` is O(1) on a vector. `(nth v 0)` is indexed. Use `nth`/`get`/`peek` and avoid `first`/`last`/`second` on vectors.

5. **`keep` instead of `map` then `filter`** (1.1x). Return the item or `nil`, so nothing is allocated for rejected items.
   ```clojure
   (keep (fn [v] (when (> 1000 (- (peek v) (nth v 0))) v)))
   ```
   Caveat: `false` counts as kept. Only `nil` drops.

6. **Unchecked math with primitive hints** (1.2x).
   ```clojure
   (set! *unchecked-math* true)   ; around the defn, reset after
   (unchecked-subtract (long (peek v)) (long (nth v 0)))
   ```
   The `long` hints are needed, or the boxed path stays. Caveat: no overflow detection. Use only when the range is known. Prefer `:warn-on-boxed`. In our code, `*unchecked-math* :warn-on-boxed` is the better setting.

7. **Arrays instead of vectors for the window** (2.9x). Passing `(.toArray a)` (an `Object[]`) instead of `(vec ...)` drops the persistent-vector build. Read with `(aget ^objects arr 7)`. Caveat: a mutable array loses value semantics, so it must not escape or be retained. Here the deque's `toArray` makes a fresh copy.

8. **Primitive array and index loop** (35x more, 1769x overall).
   ```clojure
   (set! *unchecked-math* true)
   (defn unrolled [^longs arr]
     (let [l (unchecked-subtract (alength arr) 7)]
       (loop [idx (int 0) agg ()]
         (if (< idx l)
           (let [idx (int idx)]
             (recur (unchecked-inc-int idx)
                    (if (> 1000 (unchecked-subtract
                                  (aget arr (unchecked-add-int idx 7))
                                  (aget arr idx)))
                      (.cons agg idx)   ; list cons is a cheap allocation
                      agg)))
           agg))))
   (set! *unchecked-math* false)
   ```
   Why it is fast: no sequence abstraction, no boxing, contiguous sequential memory, and the only allocation is the result. It collects result *indices* rather than window copies.
   Note: `.cons` on `()` is `PersistentList.cons`; a type hint may be needed to avoid reflection.

## Why (the author's summary)
- Allocate less: partition to sliding, lazy seqs to transducers, map+filter to keep.
- Iterate less: last to peek, juxt+apply to direct calls.
- Use primitives: arrays instead of collections, with contiguous access.

## Applicability to our per-frame path (Frame = packed primitives)
- Already on step 8. Keep the packed Frame and index loops. Never go through a vector of points, as AGENTS.md says.
- **Cheap habits to adopt anywhere** (these also read as idiomatic): `peek`/`nth` on vectors, not `last`/`first`; no `juxt`/`apply`/`partial` per frame; `keep` instead of `map`+`filter`; transducers or `reduce` instead of lazy seqs; `run!` or `dotimes` instead of `doseq` over a lazy seq.
- **Result accumulation**: collect *indices* or write into a preallocated array or `frame/builder`. Don't allocate a window or tuple per item.
- **Hint everything** (`^longs`, `^doubles`, `(long x)`, `(int idx)`). Check with the project's reflection check and `*warn-on-reflection*`. Boxed math silently loses the unchecked-math gains.
- **`*unchecked-math*`** only helps with primitive hints. Put `(set! *unchecked-math* :warn-on-boxed)` at the top of hot namespaces if the team agrees. Don't use it on safety-stage arithmetic without checking, because overflow wraps silently. That path needs the owner's yes.
- **Measure**: the article uses criterium `quick-bench` on a realized input (not a lazy seq). For us, use the allocation scorecard (`clj -M:<platform>:test scorecard`). Quote before and after numbers per AGENTS.md.

## Caveats
- Numbers are from one collection size, one machine (2021, JDK unspecified). The author claims linear scaling and doesn't prove it.
- Custom Java-interop transducers and raw arrays are for profiled hot spots only. The author explicitly says "profile first".
- Mutable arrays and deques break value semantics. Document ownership or keep them local to one function.
- The final unrolled version hardcodes window size 8 and returns indices. It is less general and harder to extend.
