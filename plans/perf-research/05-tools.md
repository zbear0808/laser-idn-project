# 05 – Tools to verify primitive / allocation-free code

Repo state: only clj-async-profiler 1.3.1 is in deps (`:dev`). Decompiler, memory-meter, JMH are not (add to a `:perf` alias; not in src deps). Sources: clojure-goes-fast/* and jgpc42/jmh-clojure READMEs (from memory of docs; fetched pages not re-quoted).

## 1. clj-java-decompiler (`com.clojure-goes-fast/clj-java-decompiler`) – find boxing
- Why: shows the Java the Clojure compiler emitted, so boxing (`Numbers.add(Object,Object)`, `Double.valueOf`, `RT.nth`, reflection `Reflector.invoke`) is visible, not inferred.
- Usage (REPL):
```clojure
(require '[clj-java-decompiler.core :refer [decompile disassemble decompile-form]])
(decompile (defn f ^double [^doubles a ^long i] (* 2.0 (aget a i))))
(set! *warn-on-reflection* true)  ; combine
```
- `decompile` = Java source (CFR); `disassemble` = bytecode; `decompile-form` for a quoted form; `spit-java` style/`decompile-to` variants exist for whole namespaces (check README).
- Read for: `Numbers.*` with `Object` args, `Long.valueOf/Double.valueOf`, `(Object)` casts, `RT.intCast`, `.invoke(` on `IFn` vs `.invokePrim(`, `Reflector`, `LazySeq`, `PersistentVector`, `Box`es from closed-over mutable locals (`loop` with differing prim types).
- Caveats: needs JVM opts `-Djdk.attach.allowAttachSelf` only for profiler, not here; decompile compiles the form, so protocol/inline/macro results as in real code only if namespace-qualified fns are redefined consistently; JIT (escape analysis) isn't shown – bytecode-level only. Run with direct-linking as shipped, else call overhead differs.
- Use as a **test**: hard to assert on text; instead script a check that decompiled output of hot fns doesn't contain `Numbers.`/`Reflector`/`valueOf` (brittle but cheap) – or just review diffs.

## 2. clj-memory-meter (`com.clojure-goes-fast/clj-memory-meter`) – size of structures
- Wraps JAMM; measures deep retained size of an object graph.
```clojure
(require '[clj-memory-meter.core :as mm])
(mm/measure (vec (range 1000)))          ;=> "..KiB"
(mm/measure frame :bytes true)           ;=> long
(mm/measure x :debug true)               ;=> tree, finds hidden boxes
```
- Use: confirm a packed Frame is one `double[]`/`float[]` (bytes ≈ 16 + n*elemsize) vs boxed vectors (~10-30x); detect accidental captured state in closures; compare packed vs `[x y r g b]` vec.
- Needs `-Djdk.attach.allowAttachSelf` JVM flag (already used for the profiler in deps.edn) and on JDK16+ `--add-opens` is handled by library via attach. Measures **size, not allocation rate** – not for per-call garbage.
- Test idea: assert `(mm/measure f :bytes true)` <= n*4*5 + header slack.

## 3. Allocation per call – the right measurement for "allocation-free"
(memory-meter doesn't do this.) Options:
- **ThreadMXBean** (no deps, matches the repo's allocation scorecard approach):
```clojure
(let [b ^com.sun.management.ThreadMXBean (java.lang.management.ManagementFactory/getThreadMXBean)
      id (.getId (Thread/currentThread))
      before (.getThreadAllocatedBytes b id)]
  (dotimes [_ 100000] (f x))
  (/ (- (.getThreadAllocatedBytes b id) before) 100000.0))
```
  Warm up first; escape analysis may hide allocs (scorecard turns it off, `-XX:-DoEscapeAnalysis`), so test both. Fast, deterministic, CI-able.
- **clj-async-profiler alloc mode**: `(prof/profile {:event :alloc} body)` then `(prof/serve-ui 8080)`; flamegraph shows allocation sites by TLAB samples (sampling, so only for large/frequent allocs; also `:threads true`, `:min-width`). Use to find *where*, not to prove zero. `:event :cpu`, `:lock`, `:wall` also; `prof/profile-for` for N seconds; `:transform` to filter stacks; `:generate-heatmap` in 1.x. Already in deps (1.3.1). macOS: cpu via itimer is less accurate than Linux perf; alloc works.
- JFR `jdk.ObjectAllocationSample` (docs/PROFILING.md already) for production-like.
- `-XX:+PrintCompilation -XX:+UnlockDiagnosticVMOptions -XX:+PrintInlining` shows whether hot fns inline (needed for EA); `-XX:+PrintEliminateAllocations` needs debug JVM.

## 4. JMH via jmh-clojure (`jgpc42/jmh-clojure`) – trustworthy timing
- Why over criterium: forks the JVM, handles dead-code elimination via blackholes, warmup, `-prof gc` gives **bytes/op (gc.alloc.rate.norm)** – the best single "allocation-free?" proof.
- Setup (alias `:perf`): `{:deps {jmh-clojure/jmh-clojure {:mvn/version "0.4.1"}}}`; benchmarks in an EDN file:
```clojure
{:benchmarks
 [{:name :blank :fn my.ns/blank! :args [:state]}]
 :states {:state {:fn my.ns/make-frame}}}
```
```clojure
(require '[jmh.core :as jmh])
(jmh/run (edn/read-string (slurp "perf/bench.edn"))
         {:type :quick :profilers ["gc"] :select :blank})
; result :score, and :gc.alloc.rate.norm → B/op ; 0 B/op (≈ ≤ 0.001) = no allocation
```
- Options: `:type :quick|:standard`, `:fork {:count 1}`, `:warmup`/`:measurement {:iterations n :time [1 :s]}`, `:mode :average|:throughput`, `:profilers ["gc" "stack"]`, `:jvm {:args [...]}` (pass `-XX:-DoEscapeAnalysis` to match scorecard), `:params` for frame sizes.
- Caveats: benchmark fns are compiled via annotation-less classes at run time (needs `-Dclojure.compiler.direct-linking=true` in `:jvm :args` to match app); slow to run (minutes) → integrator-only / `^:timing`; state setup via `:states` keeps the setup out of timing; return result from fn or it's DCE'd (jmh-clojure blackholes the return). Must run alone on the machine (AGENTS.md Parallel Agents).
- Cheaper alt: criterium `quick-bench` (no fork, no alloc number) – avoid for primitives.

## 5. Other clojure-goes-fast libs
- **virgil**: recompiles Java sources on change – only useful if we add Java helper classes (a frequent fix when Clojure can't express a prim loop: write a static Java method taking `double[]`). Not a measurement tool.
- **clj-memory-meter / clj-java-decompiler / clj-async-profiler** cover the rest; also `clj-djvm` (JVM internals/ class dump), `lein-nvd` irrelevant. `com.clojure-goes-fast/clj-java-decompiler` nREPL middleware exists for editor decompile.
- **JVM built-ins**: `*warn-on-reflection*`, `*unchecked-math* :warn-on-boxed` (Clojure 1.7+, prints every boxed math op at compile time – best *static* detector; add per-ns `(set! *unchecked-math* :warn-on-boxed)`; Repo has `:reflection` alias, add a `:boxed` one).

## Recommended pipeline (cheap → expensive)
1. Compile with `*warn-on-reflection*` + `:warn-on-boxed`: zero warnings in hot ns.
2. `decompile` the hot fn: no `Numbers.`/`valueOf`/`Reflector`; prim `invokePrim`; loops are `for`/`while`.
3. ThreadMXBean alloc test (unit test, `^:timing` free): bytes/call = 0 for steady state, with EA on and off.
4. JMH `-prof gc`: B/op ≈ 0 and ns/op; before/after numbers in commit (AGENTS "speed claims").
5. async-profiler `:alloc` flamegraph when B/op ≠ 0 to locate the site.
6. memory-meter to check Frame footprint/regressions.

## Classic boxing pitfalls the tools will reveal
- fn with >4 args can't take prim hints (max 4 prim args: `^long ^double` only up to 4 params); return hints `^double` on arglist vector only.
- `loop` locals rebinding with wrong type (`(recur (inc i))` long vs int) → boxing; `(long 0)`/`0.0` initial values matter.
- `(aget ^doubles a i)` needs hint; `aset` same; `(double-array n)` OK; `areduce`/`amap` fine.
- Closures capturing prims: fine (fields), but mutable via `volatile!`/atom boxes.
- `defrecord` fields typed `^double` are prim; `deftype` with `^:unsynchronized-mutable` for scratch.
- Protocol calls/multimethods box args & return; `reify`/`definterface` with prim sigs avoid it.
- `max`/`min`/`Math/abs` w/ mixed long/double → `Numbers` boxed overloads; hint both sides.
- Destructuring/`let` of `(nth v i)` boxes.
