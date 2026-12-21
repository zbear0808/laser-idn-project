# Clojure Goes Fast KB, first half (02-kb-a)

## Scope caveat
https://clojure-goes-fast.com/kb/ is NOT a list of language-level perf articles. It has only two sections:
Profiling (clj-async-profiler: basic usage, exploring flamegraphs, diffgraphs, allocation profiling, startup, production, tips) and Benchmarking (time+).
There are no pages on reflection, boxed math, primitives, protocols, records or laziness (URLs like /kb/performance/... return 404).
First half read: Benchmarking, time+, Profiling, clj-async-profiler, Basic usage, Exploring flamegraphs, Allocation profiling.
The second half (diffgraphs, startup, production, tips) is left to the other agent.
The language-level topics need other sources, for example the Clojure docs and Alioth-style benchmark code.

## 1. Sampling beats tracing for Clojure
- A tracing (instrumenting) profiler has to instrument thousands of Clojure classes, which can take 5-10 minutes. It also distorts the result by disabling JIT and inlining.
- A sampling profiler takes stack snapshots at 100-10000 Hz and infers time from how often a method appears.
- Do this: use sampling only, with `clj-async-profiler` (async-profiler under the hood).
- Caveat: sampling can't count calls. Many cheap calls look the same as one slow call.

## 2. time+ for quick checks while editing
It runs the body for about 2 s, then prints time per call, **bytes allocated per call** and iteration count.
Allocation per call is the useful number for a no-garbage frame path.
It reads `ThreadMXBean.getCurrentThreadAllocatedBytes`, so it only counts the calling thread.

```clojure
(let [time*
      (fn [^long ms f]
        (let [^com.sun.management.ThreadMXBean bean
              (java.lang.management.ManagementFactory/getThreadMXBean)
              b0 (.getCurrentThreadAllocatedBytes bean)
              dur (* ms 1000000) start (System/nanoTime)
              first-res (f) delta (- (System/nanoTime) start)
              deadline (+ start dur)
              tight (max (quot (quot dur delta) 10) 1)]
          (loop [i 1]
            (let [now (System/nanoTime)]
              (if (< now deadline)
                (do (dotimes [_ tight] (f)) (recur (+ i tight)))
                (let [i' (double i)]
                  (println (format "Time per call: %.0f ns  Alloc per call: %,.0fb  Iterations: %d"
                                   (/ (- now start) i')
                                   (/ (- (.getCurrentThreadAllocatedBytes bean) b0) i')
                                   i))
                  first-res))))))]
  (defmacro time+ [& body] `(~time* 2000 (fn [] ~@body))))
```

Caveats:
- The author says it is not for microbenchmarks. Use Criterium or JMH for final numbers.
- It runs the body inside a `fn`, so a captured local is boxed. Pass primitives through `let` inside the body.
- Constant-folding and dead-code elimination can make a trivial body look free. Consume the result.
- The repo already has an allocation scorecard (`clj -M:<platform>:test scorecard`). Use it for claims, and use time+ for exploration.

## 3. Allocation profiling finds garbage on the hot path
```clojure
(require '[clj-async-profiler.core :as prof])
(prof/profile {:event :alloc}
  (dotimes [_ 1000] (render-frame ...)))   ; hoist setup like slurp outside the loop
```
- This is cheap to run, because it samples TLAB allocations. It is safe even under load and in production.
- The flamegraph has a top frame naming the allocated class, for example `java.lang.Long`, `Object[]` or `PersistentVector`.
- Boxed math, reflection (`Object[]` for args) and persistent-collection churn show up there. The class name tells you which kind of waste it is.
- Hoist setup work out of the profiled loop. In the KB's example, `slurp` was 46% of allocation until it was hoisted.
- For recursive fns, apply a live transform to collapse the recursion so the allocator stands out.
- Caveat: it gives relative shares only. It is not an absolute allocation rate. For an absolute rate use jvm-alloc-rate-meter or the `time+` figure.

## 4. Reading flamegraphs
- Frame width is total time. A wide frame with nothing on top (a "plateau") has high self time, so look there first.
- Position on the X axis means nothing.
- Hunt for plateaus. Search with a string or `/regex/`, which tints matching frames and prints "Matched: N%".
- Clojure `map`/`reduce` and seq iteration split one lambda across several code paths, so search by name.
- Flamegraphs are standalone HTML, so they are easy to attach to a plan.

## 5. Setup, for our REPL
- Add the JVM option `-Djdk.attach.allowAttachSelf` (Java 11+), as in an `:attach` alias.
- On Linux: `sysctl kernel.perf_event_paranoid=1` and `kernel.kptr_restrict=0`.
- `(prof/profile {:event :cpu} body)` is the default. `:alloc` is for allocation. Other events exist (`:lock` and others, in Basic usage).
- Check `docs/PROFILING.md` first: this repo already documents clj-async-profiler and JFR.

## 6. Workflow
1. Benchmark or measure first (time+, then Criterium or the scorecard).
2. Profile CPU, then alloc, with sampling.
3. Change one thing.
4. Compare results, using diffgraphs. Those are in the second half.

## Remaining risks
- The KB has no content on reflection, primitives or boxing.
- The other agents' reports should cover those from other sources.
- I read the Basic-usage and flamegraph pages only partly (skimmed, not in full). Function and option tables and the event-type list were not captured.
