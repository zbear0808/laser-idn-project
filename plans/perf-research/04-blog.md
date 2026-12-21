# clojure-goes-fast.com blog: performance techniques

Posts read in full or in large part: Java arrays and unchecked math, Performance nemesis: reflection, Performance tidbit: runtime type checks, Valhalla vs. ray tracer, and the JMH post (only skimmed). I did not read the tooling-only posts (async-profiler, VisualVM, Criterium, jvm-hiccup-meter) or "Clojure's deadly sin" (43k chars; not read, so nothing from it is below). Numbers are the author's, measured on an M1 MacBook.

## 1. Primitive arrays instead of vectors for hot numeric data
- **Why it's fast:** a `long[]` has no boxing, no trie, and no pointer chase. In the matrix-multiply example, arrays were ~8x faster than nested vectors and used ~4x less memory (214 ms to 27 ms; 308 KB to 80 KB).
- **Example:**
  ```clojure
  (set! *warn-on-reflection* true)
  (defn sum [^doubles a]
    (let [n (alength a)]
      (loop [i 0 s 0.0]
        (if (< i n) (recur (inc i) (+ s (aget a i))) s))))
  ```
- **Caveat:** arrays are mutable. Keep them private to the frame builder. Our packed `Frame` already follows this.

## 2. `aget`/`aset` with more than one index reflects, with no warning
- `(aget arr i j)` on a 2D array goes through `Reflector` at runtime. It was 1660x slower than 1D `aget` (16 µs against 9.8 ns).
- `*warn-on-reflection*` does NOT flag it, because the reflection is inside the `aget` function body.
- **Fix:** hint each level and use the 2-arity form, which inlines to `RT/aget`:
  ```clojure
  (defmacro aget2d [a i j] `(aget ^doubles (aget ~a ~i) ~j))   ; a hinted ^"[[D"
  ```
- **Check our code:** grep for `(aget x i j ...)` and `(aset x i j ...)` with 3 or more args in hot paths.
- Array hint strings: `^"[[J"` is `long[][]`, `^"[D"` or `^doubles` is `double[]`, `^"[F"` is `float[]`, `^"[I"` is `int[]`, `^"[B"` is `byte[]`.

## 3. Unchecked math: `*unchecked-math*`
- Checked `(* 42 57)` was 15 ns. `unchecked-multiply` was 1 ns. In the matrix loop the whole function got another ~5x faster (27 ms to 5.4 ms) after adding unchecked math on top of arrays.
- **Use:**
  ```clojure
  (set! *unchecked-math* :warn-on-boxed)   ; top of the ns, in the file
  ```
  `:warn-on-boxed` prints a warning wherever a boxed value stopped the compiler from using the unchecked op. That makes it a free "find the boxing" tool.
- **Caveats:**
  - Overflow wraps silently. This is fine for indices and loop counters, and risky for accumulators that come from file or device data.
  - It works only on primitives. Boxed operands fall back to the checked op.
  - Our NaN/Inf rules still apply, because the flag affects integer ops only.
  - Setting it back to `false` at the end of the file (as the post does) stops it leaking into later namespaces.

## 4. Reflection: find it and hint it
- Reflection scans a class's methods linearly by name and is much slower than a direct call. It only happens at the Clojure/Java boundary.
- `(set! *warn-on-reflection* true)` per namespace. Our reflection baseline already enforces this.
- **Where hints go:**
  - local bindings `^String s`
  - argument lists
  - return type, as `(defn ^String f ...)`
  - expressions: `(.m ^Foo x)`
- **The compiler infers:**
  - a method's return type, so one hint on the root of a chain is often enough (`.substring` returns `String`)
  - primitive hints on `let` locals
  - it does NOT infer through generic Clojure fns or `Object` returns
- Array hints are required, or `alength` and `aget` reflect. The array hint `^chars arr` was one of only three hints that removed all the reflection in the post's example.
- A constructor with an `int` parameter may need `^int` on a long local: `(String. new-arr 0 ^int n)`.
- **Verify with a decompiler** (clj-java-decompiler, `(decompile (defn ...))`). With `*unchecked-math*` on, the matrix loop decompiled to a plain Java `for` with `long` locals, `sum +=` and `long[]` access, which is the target shape.
- `dotimes` compiles to a stateless Java `for` loop. Use it for outer loops, and use `loop/recur` when you need an accumulator.

## 5. Runtime type check costs (JMH)
- `instance?`: ~3.5 ns, no allocation. It is the same as `instanceof` apart from the fn call, and direct linking removes that call.
- `(= (class o) C)`: ~5 ns, fine.
- **Avoid in hot paths:**

  | Call | Cost in the benchmark |
  |---|---|
  | `isa?` against an unrelated class | 442 ns, 1.9 KB allocated per call |
  | `satisfies?` on a miss | 673 ns, 3 KB allocated per call (CLJ-1814, still open) |
  | `satisfies?` on a hit | 27 ns |
  | `extends?` | ~75-80 ns, stable and allocation-free, but it does not see metadata-extended protocols |

- **Rule:** never call `satisfies?` per frame or per point. Dispatch once, outside the loop, on a type or a `case` on a keyword, or use real protocol or `definterface` method calls instead of checking.
- JVM detail: a check against a class, or an interface with one implementor, is one compare. Checks against a multi-implementor interface walk the superclass array. That is a small but real cost. A hot `instance?` on an interface can be slower than one on a final class.
- A hot `instance?` check also adds a branch that blocks inlining. Prefer one type-stable path.

## 6. Valhalla value types vs allocation (ray tracer with a `Vec3`)
- Values (JDK 20 early-access Valhalla build):

  | Variant | Runtime | Allocated |
  |---|---|---|
  | Baseline POJO | 13.7 s | 3.4 GB |
  | `value class` | 15.4 s | 2.0 GB (slower: memory barriers, ~30% of runtime) |
  | `primitive class` | 12.3-12.6 s | ~0.25 GB |

- Lessons:
  - Cutting allocation does not automatically cut time. Measure both.
  - Valhalla is not usable from Clojure today. `deftype` and records still heap-allocate.
- **What we can use now:** the "fewer allocations" idea means flat primitive arrays (our packed `Frame`) and scalar replacement. Keep short-lived temporaries inside one inlined fn so escape analysis can drop them. This matches the repo's allocation scorecard (which runs with escape analysis off).
- Profile allocations with clj-async-profiler `(prof/profile {:event :alloc} ...)`. Then look at the Reversed view and use diffgraphs to compare before and after.
- The profiler shows skid in alloc attribution, so treat red or unexpected frames in a diffgraph as noise.

## 7. Measurement hygiene (JMH and Criterium)
- Criterium `quick-bench` is fine for A/B within one REPL. JMH (from Clojure via the `jmh-clojure` and "jmh bench" setup) is more trustworthy. Add `profiler gc` to see allocated B/op, and `dtraceasm` or `perfasm` to see the JIT output (it needs hsdis).
- JMH traps:
  - The author could not defeat pipelining with a large array of random objects.
  - Returning the value (or using a Blackhole) stops dead-code elimination. A constant-folded benchmark reads as ~0.7 ns.
  - JDK 22 vs 11 changed the numbers by about 3x. Pin the JDK when comparing.
- Enable direct linking when benchmarking (`-Dclojure.compiler.direct-linking=true`) if production uses it. Locals clearing was disabled in the post's decompile demos so the output was readable.
- clj-async-profiler `{:event :alloc}` gives allocation flamegraphs per call site.

## Action checklist for our per-frame code
1. Add `(set! *unchecked-math* :warn-on-boxed)` to the Frame and effect hot namespaces and fix every boxed warning. Keep checked math anywhere a value comes from a file or device.
2. Grep for multi-index `aget` or `aset`, and for `satisfies?`, `isa?` and `(apply aget ...)`, in `animation/`, `routing/`, `services/` and `backend/`.
3. Make sure every loop that holds a primitive array uses `loop/recur` or `dotimes` with long locals, and hint the array once at the `let` or arglist.
4. Check with a decompiler that hot fns have no `RT.aget(Object[]...)` casts and no `Numbers.add(Object, Object)`.
5. Use alloc profiling plus a diffgraph to prove an allocation claim. Time it as well, because less garbage did not mean faster in the Valhalla experiment.

Caveats: the blog's hardware was Apple Silicon and its JDKs were 11, 22 and Valhalla early access. Absolute numbers will differ, so re-measure on our target JDK.
