# 13 – Tooling audit (apply): what to add, how to wire, what to decompile

Read-only. Compared deps.edn, scorecard, reflection check, kondo to 05-tools.md / 02 / 03.

## Current state
- deps: only clj-async-profiler 1.3.1 (`:dev`). No decompiler, memory-meter, JMH, criterium. No `:perf` alias.
- `*unchecked-math* :warn-on-boxed` is already set in 38 src files, almost all of `animation/` (+ `common/util`, `common/timing`, `idn/frame_rules`, `timeline/automation`, `timeline/replay`).
- `laser-show.reflection-check` (`:reflection` alias, CI) already fails on ANY boxed-math warning (regex `Boxed math`) in the hot dirs and on reflection, and baselines counts down. So the gate exists; it only sees files that opt in. Files without the `set!` are never checked for boxing.
- Scorecard (`test/laser_show/perf/scorecard_test.clj`): ThreadMXBean bytes/call, EA off, ±15% band. Good; matches 05 §3. It has no timing, no EA-on column, no per-metric "which allocation" tool.
- Opt-in coverage gap: hot dirs with zero opt-ins: `backend` (0/5), `output` (0/8), `services` (0/3), `routing` (0/11), `dmx` (0/5), `idn` (1/5), `views/components/preview.clj`.

## 1. Boxed-math warnings today if `:warn-on-boxed` is added per namespace
Method: bound `*unchecked-math*` to `:warn-on-boxed` around `(require ... :reload)` of the hot dirs (read-only, nothing edited; scratch script `/tmp/boxed.clj`, output `/tmp/boxed.out`; it also loaded transitive namespaces). Counts of "Boxed math" warnings, files lacking the `set!`:

| file | warnings | notes |
|---|---|---|
| views/components/preview.clj | 53 | in the type-hint-mandatory list |
| idn/stream.clj | 50 | packet-size fns (L120-139), `quotient`/`and`/`shiftRight` on Object (L34,154,170-204,272,339,353) |
| routing/rig.clj | 30 | |
| routing/step_grid.clj | 27 | |
| routing/compose.clj | 22 | L203-205 (count fns via `transduce (map count) +`), L278-305 |
| idn/hello.clj | 22 | |
| animation/safety.clj | 20 | SAFETY STAGE: ask first; L79, L404-408 (clamp max/min on Object), L440. Flag only |
| routing/target_steps.clj | 18 | |
| backend/output_errors.clj | 18 | status path, not per frame |
| animation/cue_timing.clj | 16 | L126-132, 166 |
| output/fields, idn/output_config, backend/streaming_engine (L121, 210, 214, 492), output/scan_rate, driver, discovery, idn/driver | 6-8 each | |
| animation/test_pattern (5), services/offline_render (4), routing/targets (4), fonts/newstroke (3), chains (3), show_clock (2), pad_timing (2), lsps (2), artnet (2), show_time (2), output_runtime/multi_engine/cue_chains (1 each) | small | |

Total about 450 in these dirs (992 incl. timeline, css, input, events, etc.). Reflection warnings: 112 incl. cljfx/serialization, outside hot path (baseline already holds the hot path at 0).

Conclusion: enable per namespace, not per dir, starting with the smallest and per-frame ones. Order: multi_engine(1), output_runtime(1), show_clock(2), show_time(2), streaming_engine(8), test_pattern(5), chains/cue_chains(4), cue_timing(16), compose(22), idn/stream(50). Skip output_errors, discovery, hello, rig for now (not per-frame). Safety files (`safety.clj`, `multi_engine` guard-safety, `streaming_engine` sanitize call): adding the `set!` is a no-behaviour change, but `*unchecked-math*` drops overflow checks and could change semantics; flag for the owner, don't do it unasked.

Caution: `:warn-on-boxed` also switches arithmetic to unchecked (wraps silently). On `(+ ...)` of long sizes that is fine; on values from files or devices read `cue-timing/finite` first (AGENTS "Bad values").

Wiring: nothing new needed. Once a file has the `set!`, its warnings fail `:reflection` (CI). Fix each file to 0 boxed in the same commit as the `set!`. Add a tiny guard test: every file in a `hot-nses` list under `test/laser_show/perf/` has the `set!` line (grep), so it can't be dropped.

## 2. Tools to add (ranked)
1. **`:perf` alias with clj-java-decompiler** (`com.clojure-goes-fast/clj-java-decompiler {:mvn/version "0.3.7"}`, check latest) plus clj-memory-meter. Not in app deps. Cost: tiny; value: shows what warn-on-boxed can't (`RT.nth`, `Long.valueOf` on return, `invoke` vs `invokePrim`, `Box` from loop locals, reify/protocol dispatch). Wire: `clj -M:<platform>:dev:perf` REPL; a script `scripts/decompile.clj <ns/var>` that calls `decompile` and greps `Numbers\.|valueOf|Reflector|LazySeq|RT\.nth|\.invoke\(`; used by hand, not CI (brittle).
2. **JMH via jmh-clojure** `:perf` alias, `perf/bench.edn`, `-prof gc` for B/op (plus `-XX:-DoEscapeAnalysis` and a second run with EA on). Integrator-only, alone on machine, like `:test-timing`. Wire as `clj -M:<platform>:perf -m laser-show.perf.bench :select X`. Quote before/after in commits (AGENTS speed claims).
3. **Scorecard enhancements** (no new dep): add an EA-on column or a second run, and a `--why` mode that runs the same metric under `prof/profile {:event :alloc}` and prints the top frames, so a regression isn't just a number. Add metrics for functions still lacking them (see §3).
4. **diffgraph / callgraph**: repo already has `clj -M:callgraph`. Use `callers`/`callees` to find the per-frame closure of `multi-engine/projector-frame` and generate the `hot-nses` list automatically (feed the boxed-math opt-in list and decompile targets) rather than hand-maintaining it. No new dep.
5. **criterium**: skip (05: no alloc number, no fork). **virgil**: only if Java helpers get added.
6. `-XX:+PrintCompilation`/`PrintInlining` in a `:perf-jit` jvm-opts alias to check hot fns inline (EA depends on it). Cheap.

## 3. Decompile first (hot fns, in this order)
1. `idn.stream` encode path: the fns at L127-139, L154, L170-204 (`quotient`, `shiftRight`, `and` on Object) and whichever fn the scorecard `:encode` metric calls. Per-frame at 60 Hz × projectors.
2. `animation.frame` `x`/`y`/`builder` and `from-vectors`/`->vectors` (already opted in; confirm the `^doubles`/`^floats` accessors compile to `aget` not `RT.aget`, and that a returned `^double` uses `invokePrim`).
3. `animation.kernel` / `kernel_run` fused point kernels (`run!`): confirm no `Box` for loop locals and no `invoke` of the per-point fn through `IFn` (check `invokePrim` and arity ≤4 prim args).
4. `animation.effects/apply-effect-chain` and effects/{color,intensity,shape,zone,points}: look for `LazySeq`, `RT.nth`, `Numbers.` on param reads, and protocol/multimethod dispatch per frame (`instance?`, `satisfies?`).
5. `routing.compose` count/bucket fns (L203-205, L278-305): `transduce (map count) +` with boxed `+` and `zero?`.
6. `backend.streaming_engine` send loop L121/210/214/492: `max`/`isNeg` on Object once per frame; minor.
7. `backend.multi_engine/projector-frame` (safety stage files: decompile read-only, report, don't edit).
8. `animation.cue_timing` L126-166 (16 boxed): per tick.
9. `views.components.preview` (53): only if the preview shows in a profile.

## 4. Concrete small actions (ranked by value/risk)
1. Add `:perf` alias (decompiler, memory-meter, jmh-clojure, same JVM opts as `:dev`; `-Dclojure.compiler.direct-linking=true` to match shipped jar). Risk none, gain: enables everything below. Verify: `(decompile (defn f ^double [^doubles a ^long i] (aget a i)))` prints with no `Numbers`.
2. Opt hot nses in one by one (§1 order), each fixed to 0 warnings, `:reflection` green. Gain: static proof of no boxed math; risk: unchecked overflow semantics (low in size/count math; screen inputs). Verify: `clj -M:<platform>:reflection`, then scorecard for that fn's metric (bytes must not rise), decompile before/after.
3. Guard test that `hot-nses` carry the `set!`.
4. `scripts/decompile.clj` grep-scanner.
5. Scorecard EA-on + alloc-flamegraph `--why`.
6. `:bench` JMH for frame/kernel/encode with `:gc` profiler.

## Remaining risks / notes
- The boxed list was produced from one run (macOS arm64) with `*unchecked-math*` bound globally during load; line numbers current as of this tree, and a file that sets it itself would have been reported 0 (the 38 already-opted files show none, as expected).
- `/tmp/boxed.out` is the raw output; a second re-run timed out (JavaFX load) but the first had completed.
- Safety-stage files (`animation/safety.clj`, `idn/frame_rules.clj`, `multi_engine`, `streaming_engine` sanitize call) need the owner's yes plus the TLC/reviewer/scorecard protocol before any edit, even `set!` lines. `frame_rules.clj` is already opted in.
