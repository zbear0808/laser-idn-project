# The tick-cost review: shared brief

Worktree `../laser-idn-worktrees/tick-cost-review`, branch `tick-cost-review/review`, from `origin/master` `48f07a97`. Read the code there. Each reviewer writes only its own report, `plans/2026-12-19-tick-cost-review/0N-<lane>.md`, and never commits.

## The question

At 200 lasers, one 60 Hz tick costs 23 ms of CPU in the stage probe (one thread, no sockets), of a 16.67 ms budget; live, the process burns 4.2–4.8 cores. Find every cut that makes a tick cheaper: the show clock's tick (one thread, the latency that matters), and each laser's sanitize, packet and engine work (200 engine threads, the CPU that matters). Go further than the last review, `plans/2026-12-18-stress-200/` (`00-overview.md` and `01-render.md` … `04-wire.md`): its routing findings are done (landed in `673433cb`); mark each of its findings in your lane as still open, fixed, or wrong, and go deeper than it did. A finding it already made counts only with what it missed: the exact code, the size of the cut, the design.

## The scenario

`test/laser_show/perf/stress_test.clj`: 200 projectors `:p1…:p200`, each in its own zone group; one cue with 200 items, item k a 500-point `:circle` aimed at group k, with one `:rotation` effect whose `:angle` is a `:sine` modulator. `stage-times-at-200-lasers-test` runs 300 warm-up then 600 measured ticks of: `show-clock/tick!`, `me/projector-frame` for every laser, `frame-rules/sanitize-frame` for every laser, `stream/frame->packet` + `hello/wrap-channel-message` for every laser. `live-200-lasers-test` runs the real engines to a loopback sink. Weigh your lane against a real show too: few lasers, many items, many effects, timeline clips; a cut that only helps this scenario says so.

## What was measured (Apple M1, 8 cores, alone, 2026-12-19, master `edc7d171`)

Stage probe medians in ms (`debug-output/verify/stage-probe.txt` in the main checkout, not committed):

| Stage | 50 | 100 | 200 lasers |
|---|---|---|---|
| show clock's tick | 2.45 | 4.22 | 8.20 (p95 14.2, p99 14.7) |
| every laser's frame (compose, fit guard, calibration, safety zone) | 0.18 | 0.32 | 0.61 |
| every laser's sanitize | 0.91 | 1.78 | 3.66 |
| every laser's IDN packet | 2.73 | 5.27 | 10.67 |
| all of it | 6.28 | 11.59 | 23.16 |

A CPU and an allocation profile (clj-async-profiler, the stage probe at 200 lasers, 900 ticks) are summarised per stage in `debug-output/verify/cpu-summary.txt` and `alloc-summary.txt` in the main checkout (not committed; made at `edc7d171` by a clj-async-profiler run of the stress test's `probe-stages!`): each stage's share, its top self frames, and its top inclusive frames. The raw collapsed stacks (one stack per line, then a count) are `/Users/zubair/Documents/github/laser-idn-project/debug-output/verify/cpu-collapsed.txt` and `alloc-collapsed.txt`; grep them for your functions. CPU shares of all samples: packet 36%, tick 24%, sanitize 12%, frames 2%, other (JIT, GC, the probe) 26%. Allocation: tick 91%, packet 4.5%, frames 4.5%, sanitize ~0.

Hot self frames and who calls them (from the collapsed CPU stacks):
- `Util.equiv` 14% of all samples: `output-config/normalized->output-xy` 80%, `normalized->output-color` 15%, `bytes-per-color` 4%.
- `Numbers.category` 4%: `normalized->output-color` 50%, `bytes-per-color` 33%, `write-point!` 17%.
- `RT.get` 3%: `frame-rules/good-point?` 44%, `write-point!` 21%, `bytes-per-color` 18%, `bytes-per-xy` 15%.
- `cue-timing/finite` 4.6% self: 99.5% from `frame-rules/good-point?`.
- `TransientVector.ensureEditable` 3.4%: `generators/into-points` 74%, `effects/map-points` 26%.
- `generate-circle` 4.3%, `dcos` + `dsin` 5.4%, `types/update-point-xy` 1.8%.

The live run (from the last review's brief): 52–60 ticks a second, tick median 9–13 ms, p95 17–29 ms, tick-to-send 4–7 ms, process CPU 4.2–4.8 cores (engine threads 3.3, show clock 0.56, GC and JIT 0.3); the stage probe explains about 1.3 cores of engine work.

## Rules for every lane

- Read-only. No timing: no benchmark, `^:timing` test, scorecard, profiler or app run (research that times code goes to one agent alone on the machine; your report ends with the probe that would settle each claim). Kondo on your paths, a focused unit namespace, or a small REPL-free `clj -M:mac-arm:dev -e` that counts something (not times it) is fine.
- Gains are *unverified* unless they come from the numbers above; say how you derived each estimate (share of samples × stage time, points × calls, and so on).
- The safety stage (AGENTS.md § Safety Stage: `animation/safety.clj`, `idn/frame_rules.clj`, `guard-safety` and `projector-frame` in `backend/multi_engine.clj`, the sanitize call in `streaming_engine.clj`) is in scope for findings, but every cut there is marked **safety stage: needs the owner's yes and the full gate**, and none may change which points light or where.
- The IDN wire bytes must stay as they are (`laser-show.idn.reference-test`, the oracle in `test-resources/idn-reference/`); a cut that would change them says so and is out.
- A design change (a new point representation, a thread per laser fewer, caching across ticks) is welcome as a Larger effort: state what it changes in the driver contract (`docs/OUTPUT_DRIVERS.md` C-1…C-13), the add-on API, or the effect and generator API, and the owner decision it needs.

## Report shape

1. Summary (3–5 sentences), with your lane's share of the tick and the total cut you think is there.
2. The last review's findings in your lane: open / fixed / wrong, one line each.
3. Findings: numbered, each with file:line at `48f07a97`, the cost (with how you sized it), the cause, the fix, risk, severity (High/Med/Low), and *Read* or *Ran*.
4. Proposed cuts: Quick wins / Medium refactors / Larger efforts, each with concrete steps, files, effort (S/M/L), risk, and the probe that would verify it (a stage-probe stage, a scorecard metric, or a new one).
5. Order of work and what it depends on in the other lanes.

Reply with your top 5 cuts, each with its estimated gain, and the report path (under 3,500 characters).
