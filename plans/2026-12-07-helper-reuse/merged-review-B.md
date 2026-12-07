# Review B: merged helper-reuse lanes, my paths

Paths: timeline, vibes, services, backend, output, idn, profiling, and their tests. Read at `helper-reuse/integration` HEAD cc871d7e, diff 83cb49c2..HEAD, with phase 0 (a10883f1) and its later util fix (43e34153) for the helpers.

VERDICT: ship

No blockers and nothing should-fix. Four nits are listed below; none changes what reaches the wire or what a show does.

## What I checked, and how (wire and lifecycle code byte-for-byte)

- **Threads (`worker/daemon-thread`)**: streaming_engine `start!` and close-thread, show_clock `start!`. `daemon-thread` is `(doto (Thread. ^Runnable r ^String name) (.setDaemon true))`, which is the same constructor, the same name and daemon set before `.start`. In `start!` the creation is still inside the `try`, so a failure takes the same catch. Equivalent. *Read*
- **`run!` for `doseq`** (stream.clj in two places, fragmentation `write-points!`): both call `write-point!` once per element, in order, with the same args. Neither returns anything that is used, and an exception propagates the same way. On a vector it is now `PersistentVector.reduce` rather than a chunked seq, with one closure for each frame and no per-point boxing added (`write-point!` took an Object point before too). The lane's SHA-256 over every packet was the same before and after, and the reference and wire tests passed. *Read*
- **Encoder clamps**: output_config's and sample_format's private `clamp` was `(if (< v lo) lo (if (> v hi) hi v))` on primitives. `t/clamp-coord` and `t/clamp-unit` are the same nested ifs with lo and hi as literals, `^double` to `^double`. The bits are the same for NaN, -0.0 and ±Inf. No hint was removed, and there is no boxing. *Read*
- **Time converters**: `ms->nanos`, `nanos->ms` and `nanos->micros` are `*`/`quot` on `^long`, which is what the sites had. One difference: timing.clj has unchecked math where streaming_engine was checked. Every input is a `^:const` or `wait-ms` ∈ {0, REOPEN_MS}, so no overflow is reachable. *Read*
- **`cue-timing/finite` swaps** (scan-rate `bound`, `clamp-scan-rate`, driver `plain-edn`, watchdog, layout, model, shows): for `plain-edn`, `integer?` is caught first. A Double comes back as itself where before it was a re-boxed Double of the same value, and Float and Ratio become a Double as before. `Math/round` of the result is the same. Rotation's `setting` keeps a hand `Double/isFinite`, because `finite` boxes a saved Long on each tick, and its docstring says so. *Read*
- **Clojure `max`/`min` to `Math/clamp`** (frame_service dimmer, replay `clamp01`, `quantize/clamp-amount`): checked on 1.12.6. `(max ##NaN 0.0)` is NaN, which matches `Math/clamp`. -0.0 gives 0.0 both ways. *Ran* (`clojure -e` probe)
- **Collection swaps**:
  - `update-vals` for `into {}` (recording `:presses`, `:open` and `:open-press`, replay, driver `descriptors`). Every input is a map or nil (`acc0` builds them with `into {}`; `group-by` returns a map), so neither reduce-kv nor a seq of pairs is a problem.
  - recording `:items`: two `into`s onto nil give the same list order as one `into` of a `concat`.
  - `by-role` via `group-by` keeps the order and the nil key.
  - `u/seek` for `some #(when (p %) %)`: the elements are maps and refs, never falsy.
  - faders `master-cell`: a `some` over `[cell chain]` instead of `first`/`for`, with cells that are always truthy.
  - `key-reaches`: a vector instead of a lazy `distinct`, and the only caller reduces over it.
  - `insert-at` and `remove-at`: the same clamp; plain vectors instead of subvecs.
  - `and-list`: the same text for one or more names.
  - `track-effects?` recursion: the same result for nil, a map or nested `:items`.

  *Read*
- **Profiler PersistentQueue**: the only writer is the `swap!`. `get-samples` copies it to a vector; its one per-second reader is `get-recent-stats` through `take-last`, which walked the vector before. *Read*
- **Safety stage**: none of it touched. multi_engine changes only the stall error's `:stale-ms`; the sanitize call, `frame_rules` and `duration?` are unchanged. *Read*
- **Bad-value tests**: each new assertion fails on the old code:
  - an Inf start or length used to be kept;
  - `content-end` gave NaN or Inf;
  - an Inf or -Inf detail height was clamped to an edge;
  - a NaN automation point was drawn;
  - `load-of` threw an ArithmeticException on Inf through checked `*`, and gave 0 for NaN;
  - the show clock's `cue-warnings` threw an NPE on nil;
  - `tc-range`, `rows` and `duration-s` let Inf or NaN through;
  - the rotation and watchdog tests failed on Inf and NaN;
  - recording a profiler sample allocated 6 KB.

  *Read*
- **Tests run**: kondo on my src and test paths gave 0 errors and 0 warnings. These namespaces passed, 165 tests and 9,542 assertions with 0 failures: output.sample-format-as-before, timeline.shows, timeline.model, timeline.layout, vibes.rotation, vibes.watchdog, vibes.library and profiling.frame-profiler. *Ran*

## Findings (nits)

1. **`test/laser_show/output/sample_format_as_before_test.clj:10-15,46-49`** (nit). The pin no longer touches sample-format: it compares `t/clamp-coord` and `t/clamp-unit` against the 309ba9f1 cond. The narrowing to the two real bounds is right. But if `xy-code` or `colour-code` moved to another clamp, this test would stay green, even though its docstring still says every encoded value goes through it. **Fix**: drive `#'laser-show.output.sample-format/xy-code` and `colour-code`, or reword the docstring to say it pins the types helpers. *Read*
2. **`src/laser_show/profiling/frame_profiler.clj:19,56`** (nit). `!samples` is a `defonce`, and dev/reload.clj uses `require :reload`. A dev app running when this commit is reloaded keeps its old vector. `conj` then appends and `pop` drops the newest sample, so the samples stay frozen and the status latency stops moving until a restart. The as-built note mentions it; it is a one-time transition. **Fix** (optional): in the `swap!` fn, start from `(if (instance? PersistentQueue q) q (into PersistentQueue/EMPTY q))`. *Read*
3. **`src/laser_show/timeline/shows.clj:242-246`** (nit). The integrator's fix makes a show with a NaN or Inf `:timeline/length` report `{:reason :empty}` from the CDJ check (it was nil for Inf before). The new `a-bad-saved-start-or-length-gives-no-range-test` covers `tc-range`, `rows` and `duration-s`, but not this branch. **Fix**: add one assertion. *Read*
4. **`src/laser_show/animation/fit_guard.clj` `tens`** (phase 0; nit, can't happen today). fit_guard is unchecked-math, so for a huge finite x, `(* 10 (Math/round …))` wraps to a negative number. The output_runtime copy it replaced threw instead. Point counts are never near 1e18, so this is noted only because `whole` and `tens` now advertise "only finite numbers". *Read*

Not findings: the nil `:fps` or `:min-fps` that `cue-warning-text` would `str` as "about  fps" can't happen (compose never makes NaN), and lane B already passed it to lane D. The quantize op's `-Inf` amount, now 1.0 where it was 0.0, can't be reached either, since `apply-op` refuses a non-finite op.
