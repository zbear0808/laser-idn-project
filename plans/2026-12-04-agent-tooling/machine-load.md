# Machine load and shared resources (agent tooling, T6)

**Status:** Plan (short brief), not built. Verdict: **build smaller**: four lines of AGENTS.md, a `Machine:` line from the test runner, and two one-line test fixes. No lock script, port work or shard tooling in the repo.

## Problem and evidence

These numbers are from `~/oc-history-analysis/out/` (463 sessions, 11-11 to 12-04) and the opencode DB (read-only). The scripts are in `~/oc-history-analysis/proto/machine-load/`.

- **Load.** There are 244 `load averages:` readings. 77 are over 8. The highest are 748 (11-13, Blender, not a JVM), 140 (11-17) and 105.6 (12-03). The problem is recent: on 12-03, 49 of 108 readings were over 8. They came from five frame-copying research and bench lanes (`ses_dc035f2a4ffe`, `dc03624e0ffe`, `dc03662d4ffe`, `dc0372f79ffe`, `dc036e0e8ffe`, parent `ses_dc0d00f93ffe`) that ran benchmarks in parallel. Agents ran `uptime` 279 times in 57 sessions: 134 of those calls were bundled with a `clj` run, and 87 with `ps`/`pgrep` checks for other JVMs.
- **The invented lock.** The 12-03 parent made up `mkdir …/fc-timing.lock`, and later "wait until the 1-minute load is under 6, at most 15 min" (`ses_dc035f2a4ffe` line 631). Its lanes wrote three wrapper scripts around the lock, and twice killed a script that was waiting on it. AGENTS.md:119 already said "performance numbers wait until no lane is running". AGENTS.md:117 lets read-only research fan out freely, and nothing says research must not run benchmarks.
- **Timing failures under load.** These are mostly historical:
  - 11-21 `ses_dfed836dcffe`: "17 timing tests failed under machine load". These were untagged wall-clock unit tests: `engine_wire_test` draw-fps, `streaming_engine_test` device-paced, and clipboard tests.
  - 11-19 `e09fb821`: `failing-sends-wait-for-the-next-tick-test`.
  - 12-01 `dcc0dcce`: one unnamed flake.
  - **Re-run today:** `engine-wire-test` and `streaming-engine-test` (47 tests) pass 3/3 at load 3, and 1/1 next to a 10-thread CPU hog (load 12). They have been hardened since 11-21.
  - The tagged timing tests do still fail under load, as designed. `:test-timing -n laser-show.common.timing-test …` at load 16: `precise-timing-loop-test` max deviation was 4.7 ms against a 1 ms limit.
- **Load average is the wrong gauge.** Over 88 samples of this planning fleet, the mean was 3.3 cores of CPU in use (`ps` %CPU) against a mean load of 13.0. On macOS the load average reads about 4× the cores in use, so "under 6" means about 1.5 busy cores.
- **Lanes running the full suites.** AGENTS.md:118 (f77c3734, 12-01 20:34) forbids it, but since then lanes have run:
  - the full UI suite 12× in 8 sessions
  - the full unit suite 14× in 10 sessions
  - 200-seed sweeps 22× in 8 sessions
  - `:test-timing` 6× in 5 sessions

  The cause is the briefs. In the performance-recording orchestrator `ses_dc59d6c3fffe` (12-04), lane briefs for Q2, Q3, P1, R2 and P2 say "At the end: any walk at 200 seeds, the full unit suite once and the full headless UI suite once". Its integrator then ran the same suites again on the merged tree, so each lane's run (11–28 min locally) was wasted. Where AGENTS.md leaves gaps, the orchestrator filled them:
  - AGENTS.md:118 bans only the *UI* suite.
  - The Testing bullets on 200-seed sweeps and `OUTPUT_WALK_SEEDS=200` say "before merging" without saying who runs them.
  - A phase's "Done when" (`plans/2026-12-02-performance-recording/02-record.md:624`) lists the sweeps.

  Other orchestrators got it right ("never run the full suites, the UI suites, ^:timing tests, the scorecard or the app", 13 briefs on 12-04 05:18).
- **Port collisions are not real.** FINDINGS cites `ses_df310d92bffe` and `ses_dec1e16aeffe`. Their "Address already in use" lines are the tests' own fakes: `test/laser_show/input/devices_test.clj:233` (`with-fake-server #{9000}`, used at :279) and `test/laser_show/input/djlink_test.clj:147`. They print on every run, and both runs passed. With UDP 9000 and 50000 held by another process:
  - `clj -M:mac-arm:test input djlink osc` (252 tests) passes with the same 2 lines.
  - `settings-test` and `app-lifecycle-test` (24 UI tests) pass with none.

  Every real socket in a test is already bound to port 0, for example `test/laser_show/output/lsps_receiver.clj:27`, `backend/streaming_engine_test.clj:37` and `input/fixtures.clj:262`.
- **Stray JVMs.** There is one right now: pid 31923, 2 days old, ppid 1, 8 MB, idle, with its cwd in a paseo worktree. Agents ran 77 `kill`/`pkill` commands in 53 sessions, nearly all on their own processes.
- **`-J-Xmx2g`.** It was used 842× in 40 sessions with no OOM. It is harmless on 16 GB, so there is nothing to do.

## Current behaviour

- `test/laser_show/test_runner.clj` prints no machine state.
- `test/laser_show/routing/scale_timing_test.clj:46` has a private `machine` (cores, load, Java). About 8 probe files under `plans/2026-12-04-frame-copying/` copy it.
- `:test` excludes `^:timing` and `^:performance` (deps.edn:180). `:test-timing` runs only those (deps.edn:236).
- `--shard K/N` exists (test_runner.clj:47, `shard` :100). CI runs the UI suite as 4 shards. Nothing local uses `--shard`.
- `test/laser_show/common/timing_test.clj:213,224` has a real bug: `(quot ratio 1000)` is a BigInt, so `format "%d"` throws. `sleep-comparison-test` errors on most runs, and this is likely one of the "three ^:timing tests master already fails" (`dc59fb8b`, 12-02).

## Prototype and results

1. **`jvm-slot.sh`** (the fleet's mkdir semaphore, 3 slots). I sampled it every 10 s for about 35 min while the 11 planners ran (`slot-monitor{2,3}.tsv`).
   - Agents complied: the number of JVMs was the slots held plus the stray, almost always.
   - All 3 slots were held in about 25% of samples. Someone was waiting in about 13% of samples, about 170 agent-seconds in the first 20 min.
   - **It did not keep the load down.** Mean load was 21, with 50 of 123 samples over 16, and the peak was 91 (15:39) with only 3–4 JVMs running. CPU hit 7.5 of 8 cores. A JVM count says nothing about CPU (a UI JVM uses 0.8–1.2 cores, a bench JVM all 8), and it misses non-JVM load (ci-tools' Docker run, Blender).
   - It is right for "don't start 38 JVMs", and wrong for "is it quiet enough to time".
2. **A machine line from inside the JVM** (`clj/machine2.clj`, about 25 lines). It prints `8 cores, load 8.6, other busy JVMs: 84455 (190%)` in 53 ms, and found a deliberately busy JVM.
   - `ProcessHandle.Info.totalCpuDuration` is empty for other processes on macOS, so it uses `ps -axo pid=,pcpu=,comm=`. Without `ps` (Windows) the part about other JVMs is left out.
   - An idle stray JVM (31923) is correctly ignored.
3. **Local parallel shards.** The run was 64 UI tests (toolbar, zones and keyboard-trigger) under fleet load.

   | JVMs at once | Wall time |
   |---|---|
   | 1 | 97 s and 90 s |
   | 2 | 62 s |
   | 3 | 42–46 s |

   The fit is about 30 s of startup per JVM plus 0.9 s per test, all 0 failures. For the 531-test suite (11–28 min locally) that predicts roughly 5–10 min as 3 shards. That would take 3–4 cores, so only an integrator alone on the machine should do it.
4. **Port collisions.** I covered this above: nothing collides.

## Critique and bloat check

- **A repo lock script** (`scripts/jvm-slot`, or the `quiet-run` idea) would only work if every agent wrapped every `clj` call. That costs a line in every brief, and the slot directories are another moving part (stale pids, no Windows support). Measured, it still didn't give quiet timings. Exclusivity for timing has to cover CPU, not a JVM count, and the rule already exists (AGENTS.md:119–120). The 12-03 overload came from breaking that rule (benchmarks in parallel research lanes), not from a missing tool. **Not built.**
- **Waiting for a quiet machine inside the runner** is more machinery than the case needs. Only the agent that is alone on the machine runs `:test-timing`, and if it isn't alone, the runner saying so is enough. **Not built.**
- **Moving tests to port 0** is already done. **Nothing to build.**
- **A local shard runner** isn't needed: `--shard` exists, and only the integrator runs the full suite. That runner belongs in T7's gate.
- **What is built:**
  - The docs change has zero code. It closes the gaps the orchestrators filled, and agents read AGENTS.md.
  - The `Machine:` line is about 30 lines. It replaces one private copy, answers the question 221 `uptime` and `ps` calls were asking, and makes "was I alone?" checkable for the timing rule.

## Verdict

Build smaller: steps 1–4 below, about 40 lines of Clojure plus 4 lines of AGENTS.md. Don't build a lock or semaphore, a load gate, port changes or a shard tool.

## Final plan

1. **AGENTS.md, Parallel Agents and Testing** (edits, no new lines elsewhere):
   - :118, replace the last sentence with: "A lane runs its focused tests on every commit, never the full unit or UI suite, a 200-seed sweep, `^:timing` tests or a benchmark, even if its brief or plan says so: the integrator runs them once on the merged tree, so a brief asks a lane for focused tests only."
   - :117, append: "Research that times code is not read-only: it goes to the one agent alone on the machine."
   - :120, append: "The test runner's `Machine:` line says whether it is alone (no other busy JVM). Don't use the load average to decide that: on macOS it reads about 4× the cores in use."
   - Testing :104 "Seeded walks" and :105 "Output lifecycle": change "before merging" to "the integrator, before merging".
2. **NEW `test/laser_show/test_support/machine.clj`**, about 30 lines:
   - `other-busy-jvms`: parses `ps` (a seam fn `ps-lines`). It returns `[[pid pct] …]` for other `java` processes above 25 % CPU, or nil when `ps` fails.
   - `describe`: returns `"<os> <arch>, N cores, load L, Java V[, other busy JVMs: …]"`.

   Replace `scale_timing_test.clj:46` `machine` with it. Leave the probe files in `plans/` alone, since they are records.
3. **`test/laser_show/test_runner.clj` `execute`** (about 8 lines):
   - If any selected test has `:timing` or `:performance` metadata, print `Machine: …` before running. When other busy JVMs exist, add "not alone on the machine: timings from this run are not evidence (AGENTS.md, Parallel Agents)".
   - After a red run of any suite, print `Machine: …` under the summary.
   - It never skips or waits.
4. **Two one-line test fixes:**
   - `timing_test.clj:213,224`: wrap the `quot` in `long`.
   - `devices_test.clj:233` and `djlink_test.clj:147`: the fake's message becomes `"Address already in use (a test's fake)"`, so a log reader stops chasing port collisions. `djlink/error-sentence` matches on the type, so `djlink_test.clj:140`'s assertions are unchanged.
5. **Acceptance:**
   - NEW `laser-show.test-support.machine-test`: canned `ps` lines give the right pids; its own pid is excluded; a nil `ps` leaves the part about other JVMs out; and `describe` names the cores and load.
   - `laser-show.test-runner-test` gets a NEW case: a selection with a `^:timing` var prints `Machine:` first, and its output is captured with `with-out-str` around `execute`, which is private and reached through its var.
   - `clj -M:mac-arm:test-timing -n laser-show.common.timing-test` shows the line, and `sleep-comparison-test` no longer errors.
   - `clj -M:mac-arm:test -n laser-show.input.devices-test -n laser-show.input.djlink-test` is green.
   - kondo is clean, and the docs test is green (`docs_test` checks AGENTS.md).

## Alternatives considered

- **`scripts/jvm-slot` in the repo, with an `--all` exclusive mode for timing.** Rejected, for the reasons measured above. If the owner runs big fleets again, keep it as a machine-level tool (`~/bin`) that the orchestrator's brief names. That is a harness change for the owner, not repo code.
- **A load gate in `:test-timing`** ("wait until load < 6"). Rejected: the load average is a bad gauge on macOS, and the agent that is alone has nothing to wait for.
- **Tagging more unit tests `^:timing`.** Not needed now: the ones that failed on 11-21 pass beside a CPU hog today. Revisit if a test is named failing under load again.
- **A cap on lanes** ("at most N lanes build at once"). This is a question for the owner (below), not a rule I can support with numbers: a lane running focused tests uses about 1 core.

## Interfaces with other topics

- **T5 test-output:** its wrapper's summary keeps the runner's `Machine:` line (one line, after the `Ran` line).
- **T7 integrate:** its gate can run the UI suite as 3 parallel `--shard k/3` JVMs (measured: about 2× faster; per-JVM rig files and port-0 sockets make it safe). It should run alone, and print `Machine:` once.
- **T4 agent-defs:** the lane-implementer definition carries step 1's rule: focused tests only, no full suites, sweeps, timing or benchmarks. The researcher definition says research that times code goes to the agent alone on the machine.
- **T2 lanes-status:** lists running JVMs (pid, age, cwd, CPU), which covers stray JVMs such as 31923. There is no separate kill tool.
- **T9 quick-wins:** none (the `timing_test` fix is here, in step 4).

## Open questions for the owner

1. Do you want a cap on parallel implementer lanes, for example 4 on the 8-core M1, written into AGENTS.md? Or is the full-suite rule enough?
2. Should `jvm-slot.sh` live on as your own `~/bin` tool for big planning fleets, or be dropped?
