# CGF Knowledge Base (second half): profiling and benchmarking

Scope note: https://clojure-goes-fast.com/kb/ currently lists only two sections: Benchmarking (`time+`) and Profiling (clj-async-profiler, 7 pages). There is no KB page on memory, GC or JVM flags. Those are covered only as asides inside the profiling pages. Everything below is from the pages themselves.

## 1. Allocation profiling (`:event :alloc`)
- **Technique:** `(prof/profile {:event :alloc} body)`. The flamegraph tops each stack with the allocated class, and widths are bytes allocated.
- **Why it works:** async-profiler samples allocations (TLAB events), so overhead is near zero. It is less exact than heavyweight profilers but finds the biggest hogs.
```clojure
(require '[clj-async-profiler.core :as prof])
(let [frames (make-frames)]            ; hoist setup out of the profiled loop
  (prof/profile {:event :alloc}
    (dotimes [_ 100000] (render-frame frames))))
```
- **Caveats:**
  - It gives only relative shares, not absolute allocation rates. For absolute rates use jvm-alloc-rate-meter (github.com/clojure-goes-fast/jvm-alloc-rate-meter) or `time+` (below).
  - Hoist setup like `slurp` out of the loop, or it pollutes the graph.
  - Fewer than 1000 samples is fine for `:alloc`.
  - Recursive functions blur the graph. Use "Collapse recursive" (§4).
- **For us:** boxed `Double`/`Long`, `PersistentVector` and `Object[]` at the top of a stack in the frame path means a primitive leak (a boxed value or a seq in a hot fn). Finding these is the main use.

## 2. CPU profiling hygiene (tips and tricks)
- **Samples:** get at least 1000, ideally 5000-10000 for `:cpu`. That is about 5-10 s of fully loaded CPU, so loop short work (`dotimes`) until it runs that long. The sample count shows on the UI next to the profile name.
- **Warm the JIT first:** run the whole `dotimes` once or twice unprofiled. Otherwise you profile interpreter or C1 code, whose behaviour differs from C2. This matters for primitive math, where unwarmed code shows boxing that C2 would eliminate.
- **Recommended JVM flags** (the page says to use them in dev too, not only production): `-XX:+UnlockDiagnosticVMOptions -XX:+DebugNonSafepoints`. These improve attribution accuracy, especially for inlined frames, and cost almost nothing.
- Custom agent binary: `(reset! prof/async-profiler-agent-path "/path/libasyncProfiler.so")`.

## 3. Reading flamegraphs
- Look for **plateaus**: wide frames with nothing on top have high self time.
- The **Reversed** toggle ranks self time. In the page's example, `Numbers.multiply` was 28% self, which is boxed arithmetic showing up directly. In our code, `clojure.lang.Numbers.*`, `Reflector`, `RT.intCast` or `Box` in the reversed view means a missing primitive hint.
- Sampling cannot tell one slow call from a million fast calls. Width is time, not call count.
- The X position is meaningless.
- Search (`/regex/` in the sidebar) shows "Matched: N%" across all code paths.
- "Remove containing stacks" on `thread_start` strips GC threads, so your own code is measured against 100%.
- Live transform types are Filter, Remove and Replace. Right-click offers the common ones.
- Regex Replace can merge split lazy-seq code paths. Example: `/(seq-reduce;).+;(my.ns/fn--123)/` replaced with `$1$2`.
- Predefined transforms bake these in:
```clojure
(prof/profile-for 10
  {:predefined-transforms
   [{:type :replace :what #"(;laser-show.x/render)+" :replacement "$1"}
    {:type :remove :what "thread_start"}]})
```
- To see the render thread alone, pass `{:threads true}`. The startup page uses this option. Profiling the 60 Hz show-clock and engine threads separately is likely useful.

## 4. Diffgraphs (before/after)
```clojure
(prof/generate-diffgraph 1 2 {})   ; ids are the numeric prefixes of the result files
```
- Frame width is the sample delta, not the contribution.
- Blue means less time in the second profile (after). Red means more.
- Tooltips give self change and total-impact percentages.
- "Normalized" equalizes the total samples of the two profiles. Use it when the runs differ in duration or hardware.
- Live transforms realign frames when refactoring changed the parent stacks.
- **For us:** this is the proof tool for "faster or less garbage" claims. Run `:cpu` and `:alloc` diffs before and after a change, alongside the allocation scorecard.

## 5. `time+` (quick benchmarking with allocation per call)
- A `time` replacement that runs the body for about 2 s, auto-picks the iteration count, and prints the time per call, the bytes allocated per call, and the iteration count.
- It reads `com.sun.management.ThreadMXBean/getCurrentThreadAllocatedBytes` before and after, so bytes per call is **exact for the calling thread**. This is close to our scorecard.
- Core of the idea:
```clojure
(let [^com.sun.management.ThreadMXBean b (java.lang.management.ManagementFactory/getThreadMXBean)
      before (.getCurrentThreadAllocatedBytes b)]
  (dotimes [_ n] (f))
  (/ (- (.getCurrentThreadAllocatedBytes b) before) (double n)))
```
- The full macro is on the page, and `(time+ 5000 body)` sets the duration. Put it in `dev/user.clj` or the user profile.
- **Caveats:**
  - The page says it is not for microbenchmarks. Use Criterium or JMH for final numbers.
  - It counts only the calling thread's allocations, so it misses work on other threads.
  - It returns the first iteration's result.
  - The measurement includes `(fn [] ...)` closure overhead and loop overhead.
  - A result of about 0 bytes per call is a good primitive-path check, but escape analysis can hide allocation. Our scorecard runs with EA off for this reason.

## 6. Production / live app profiling
- Expose the UI with `(prof/serve-ui "127.0.0.1" 8080)`. The page recommends against `0.0.0.0` because the UI has no authorization. Use SSH forwarding or localhost only.
- From the UI you can start and stop with an event dropdown (cpu, alloc, lock...), view flamegraphs, and make diffs.
- `(prof/set-default-profiling-options {...})` applies to UI-started profiles too.
- On Linux, set `sysctl kernel.perf_event_paranoid=1` and `kptr_restrict=0`.
- In containers, fall back to `:event :ctimer` or `:itimer` if `perf_event_open` is blocked. You lose native stacks.
- **For us:** this is useful for profiling the running laser app during a show-like load without the REPL driving the work. macOS has no perf_events, so it uses its own agent (`libasyncProfiler-darwin-universal`). The Linux sysctls do not apply there.

## 7. Startup profiling
- From a separate REPL (`prof/print-jvm-opt-for-startup-profiling {:interval 10000 :threads true}`), get an `-agentpath:...=start,event=cpu,file=...,collapsed` flag.
- Add it with `-J` to `clj` or in `:jvm-opts`.
- After the process exits, run `(prof/generate-flamegraph "<file>" {})`.
- This is useful for AOT/loading time and for the cold start before the JIT warms up.

## Suggested adoption (actionable)
1. Add the JVM flags `-XX:+UnlockDiagnosticVMOptions -XX:+DebugNonSafepoints` to the dev and profiling aliases, if they are not already there.
2. Workflow for a per-frame change:
   - Warm up.
   - Run `(prof/profile {:event :cpu :threads true} ...)` for 5-10 s, then repeat with `{:event :alloc}`.
   - Save the numeric ids, change the code, repeat, then `generate-diffgraph`.
   - Put the ids in the as-built note.
3. Add `time+` to `dev/user.clj` for quick bytes per call on frame fns. Confirm with the scorecard.
4. In reversed flamegraphs, treat `Numbers.*`, `Reflector.*`, `RT.*Cast`, and `Object[]`/`Double`/`Long` alloc classes as primitive-leak signals.
5. Use the `:lock` event type for contention (mentioned only as a dropdown option, with no worked example). Use `:ctimer` if perf events are unavailable.

## Gaps
There is nothing in this KB on GC tuning, heap sizing or flags beyond DebugNonSafepoints, or on memory diagnostics tools. For those, check the CGF blog and the individual library READMEs (jvm-alloc-rate-meter, jvm-hiccup-meter, Criterium).
