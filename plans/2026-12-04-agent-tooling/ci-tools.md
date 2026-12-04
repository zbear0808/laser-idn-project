# CI tools for agents (T8)

**Status:** Proposed (2026-12-04)   **Last verified against:** 6cc63379
**Tier:** 1 (a brief: tooling, no app code). Realizes 2026-12-03-improvement-review 06 Q8 ("Teach agents to read CI") with a script instead of prose.

## Start here

Build two small things and one line each in AGENTS.md and the `targeted-ui-testing` skill:
1. NEW `scripts/ci-failures`: one call that prints a run's failed jobs, steps and test blocks, and keeps the full logs on disk. `--watch` waits for the run first (the post-push watch T7 calls).
2. Per-test times from the runner (`test-results/test-times.tsv` plus the 5 slowest, printed), uploaded by CI as an artifact.

Don't build a Docker Linux runner script (see Verdict). CI speed needs nothing now: a push runs in 4-5 min.

## Problem and evidence

From ~/oc-history-analysis (out/, index.tsv), re-checked against `gh` today.

- **Reading red runs by hand.** 182 `gh run`/`gh api` shell calls in 17 sessions (2026-11-13..12-03). For the 13 red master runs since 11-22, agents made about 90 calls naming the run id: 2-24 per run, median 5 (e.g. 45095850634: 24 calls in 7 sessions; 45001123968: 15). Still happening: the 12-03/12-04 red runs 47016448325, 47019268154, 47278644205, 47282805385 took 5, 8, 5 and 2 calls. Each session rebuilt the same pipe (`--log-failed > ci.log; grep "FAIL in|ERROR in|Ran"; sed -n`), and fell into the same traps:
  - `--log-failed` prefixes every line with job, step (often `UNKNOWN STEP`) and timestamp; agents cut it with `sed 's/^[^\t]*\t[^\t]*\t//'` or `cut -c60-` (ses_dc59fb8b, ses_dc59d6c3, ses_dc6f7036).
  - A grep for `expected:|actual:` matches the println `Left red expected: ~0.0, actual: 0.0` first (ses_dc59d6c3, run 47282805385).
  - `sed -n 500,600p` of a job log returned 7.5 kB of DEBUG lines (ses_dc59fb8b, run 47278644205).
  - Polling: 15 `gh run watch` calls in 5 sessions, 53 `gh run list`, and two paseo heartbeats re-running `gh run view` every 10-15 min (ses_e091c06b: `ci-check-bf02ad9`, `ci-check-c3de6b6`, 10 firings).
- **Linux-only failures.** Of the last 5 red master runs (12-03..12-04), 4 failed on Linux and passed locally on macOS: 47016448325 (Linux 4/4 and Windows 4/4, the same wait), 47019268154 and 47278644205 (the fullscreen test's `IndexOutOfBoundsException` in `HeadlessWindow.blit`, reported against the next test), 47282805385 (a thread-start race in `output_lifecycle_test.clj:869`). All four are timing or headless-screen effects, not CPU architecture; the fix commits say "Not reproduced locally (20 runs of the pair on an M1)" (d5ef0baa).
- **Docker repros built by hand, twice.** ses_dfb297641f (11-22, 41 docker refs): built `laser-ci:amd64` (eclipse-temurin:25, Clojure CLI 1.12.4.1582, GTK libs) and a `run.sh`; it reproduced the legacy-shows hash failure exactly (159 failures; `Math/sin`/`cos` last bits differ on x86-64), which decided the fix. Its emulated UI suite took 1089 s and passed. ses_e27e8f56 (11-17, 8 refs) spent its calls on missing native libs (`libXxf86vm`, `libpangoft2`) in a bare `ubuntu:24.04`.
- **Per-test times scraped from logs, twice.** ses_dc6f7036 (CI speed, 12-02) and ses_dc16ab86 (redundant UI tests, 12-03) each downloaded all 12 job logs and wrote Python (`ns_times.py`, `mounts.py`, `name_times.py`) or a `clojure.test/report` probe (`ui_probe.clj`) to rebuild `test-times.json`: about 10 calls and 3 scripts each. The runner prints no times; cognitect's test-runner writes no JUnit.
- **"our whole CI pipeline is taking waay too long"** (ses_dc6f7036, 2026-12-02 15:13 PST). At the time a push took 26-27 min (macOS UI shards 24.8-27.8 min). That session's ci-speed merge (8b2be12a, 12-03) made macOS run only `:os-specific` on a push. Since then all 13 push runs took 4.0-5.3 min; the nightly and manual runs (every macOS test) 9.5-10.3 min.

## Current behaviour

- `.github/workflows/build-and-test.yml:119-227` `ui-tests`: 3 OSes x 4 shards, `--shard K/4`; uploads `test-results/` only on failure (`:220-227`). `:231-313` `build-and-test`: reflection, unit, integration, JAR build, JAR upload, JAR start.
- `test/laser_show/test_runner.clj:126-171` `execute` calls `cognitect.test-runner/test` and returns an exit code; nothing records time.
- No `scripts/` on master. No skill or AGENTS.md line says how to read a red run (AGENTS.md:102 says only "a red run gets looked at, not re-run").
- Today's critical path on a push (run 47444421553, 5 min 15 s): `build-and-test` 312 s = unit tests 203 s (179 s in tests: output-lifecycle 38 s, output-runtime-walk 30 s, scorecard 21 s) + JAR build 34 s + JAR upload 40 s. UI shards 133-270 s; Linux 1/4 adds 81 s of dev-mode steps.

## Prototype and results

Scratch under `~/oc-history-analysis/proto/ci-tools/`.

**`ci-failures.sh`** (bash + `gh` + `jq` + awk, 75 lines). Takes a run id or `latest`, `--watch`. Reads `gh run view --json jobs` for failed jobs and steps (so step names are right even when the log says `UNKNOWN STEP`), splits `--log-failed` per job, strips the three prefix columns and ANSI codes, saves each job's log, and prints for each job: every `FAIL in`/`ERROR in` block (logback lines and logged exceptions dropped, JDK/clojure.lang frames folded to `...`, at most 14 frames), every `Ran …` line, the `UI screenshot:` paths, and the artifact names with the download command. A job with no test block (lint, timeout, JAR) gets the 25 lines before its first `##[error]`.

Replayed on the 9 red runs whose logs GitHub still has:

| Run | `--log-failed` lines / bytes | Summary lines / bytes | Blocks | Agent calls then |
|---|---|---|---|---|
| 47285096171 (nightly, macOS 2/4) | 1 017 / 147 k | 39 / 2.5 k | 2 | 0 (unread) |
| 47282805385 (Linux unit) | 12 465 / 2.18 M | 12 / 0.65 k | 1 | 2 |
| 47278644205 (Linux 2/4) | 954 / 137 k | 31 / 1.9 k | 1 | 5 |
| 47019268154 (Linux 4/4) | 993 / 139 k | 27 / 1.5 k | 1 | 8 |
| 47016448325 (Linux 4/4, Win 4/4) | 2 035 / 287 k | 57 / 3.4 k | 2 | 5 |
| 46994998016 (Linux 3/4, Win 4/4) | 1 880 / 274 k | 27 / 1.6 k | 2 | 7 |
| 45723464198 (macOS 1/4) | 1 076 / 164 k | 31 / 2.0 k | 1 | 4 |
| 45681706611 (macOS 4/4) | 1 085 / 155 k | 44 / 2.9 k | 2 | 4 |
| 45294405376 (3 jobs, 72 min) | 8 916 / 1.59 M | 107 / 6.6 k | 8 | 5 |

Every summary held each failing test's name, file:line, message, expected/actual and the decisive frame (e.g. `HeadlessWindow.blit (HeadlessWindow.java:333)`), and none of the traps above. One call, about 4 s, instead of 2-8 calls. Two flaws found and fixed in the prototype: the logged exceptions after a `FAIL` block (logback's tab-indented frames) and the screenshot of `fixtures-test`'s deliberately failing inner tests; the second is still listed (harmless). A log line the JVM interleaves into a stack-trace line shows as it is.

**`times_probe.clj`** (25 lines): `defmethod clojure.test/report :begin-test-var` / `:end-test-ns` (both no-ops in clojure.test), so a test's time runs from its begin to the next one, with its each-fixture included; the UI fixtures' `binding [t/report …]` wrappers chain to the multimethod (`test/laser_show/ui_test/fixtures.clj:95`, `:119`, `:178`), so they still see it. On `events.core-test` + `streaming-engine-test`: 75 rows, the slowest 3.22 s `slow-discoverer-times-out-test`; no measurable cost.

**`linux-test.sh`** (20 lines): `git archive <rev>` into a temp dir, `docker run --platform linux/amd64` the existing `laser-ci:amd64` image with the `laser-m2`/`laser-gitlibs` volumes. Docker Desktop is installed and running (aarch64 VM, 8 CPUs, 7.7 GiB); amd64 runs under emulation. `menu-bar-test` at 1b65569e (the commit whose Linux 2/4 shard failed in the fullscreen test): passed 3 runs of 3 (6 tests, 94-104 s each under emulation, load 7-19 on 8 cores); CI failed it on 2 of 6 Linux runs that week. The repro is cheap now (deps cached, no setup calls), but it does not reproduce this class of failure.

## Critique and bloat check

- **ci-failures:** 60-80 lines of shell, no new dependency (`gh` and `jq` are already used). It removes 1-7 calls and ~140 kB-2 MB of reading per red run; red master runs come 2-4 a day in busy weeks. Agents will use it only if pointed at: one line in AGENTS.md Merging and one in the skill, replacing review Q8's planned prose. Moving parts: `gh`'s log format (tab columns, `UNKNOWN STEP`) and clojure.test's `FAIL in`/`ERROR in`/`Ran` lines; both stable, and the fallback (lines before `##[error]`) still shows something if the parse finds nothing. The block parser overlaps T5's local summariser; one copy should serve both (Interfaces).
- **Per-test times:** ~20 lines in `test_runner.clj` and one upload step per job. Used twice in three weeks, each time costing ~10 calls and three throwaway scripts; it is also the data any later shard-balancing or test-pruning decision needs. Smaller option: print the slowest 5 only (no file, no artifact); rejected because both past uses needed every test on every OS.
- **Linux Docker script:** the image and volumes already exist on this machine; a script is 20 lines plus a Dockerfile to rebuild the image (another ~10). But the failures it would serve are rare: one in three weeks was architecture-dependent (11-22 floats); the four recent Linux-only reds are timing, which emulation changes rather than reproduces (the menu-bar-test repro above: 0 of 3). Not worth a script; a skill note keeps the knowledge.
- **CI speed:** 4-5 min per push. The last 75 s on the critical path (JAR build + upload in series after the unit tests) could move to a parallel job, saving ~1 min of a 5-min wait. Not worth a change now; recorded under Alternatives.

## Verdict

**Build smaller.** Build `scripts/ci-failures` (with `--watch`) and runner times plus their artifact; point at them from AGENTS.md and the skill. Don't build `scripts/linux-test`; write its recipe into the skill. Change nothing for CI speed.

## Final plan

Files touched: NEW `scripts/ci-failures`; `test/laser_show/test_runner.clj`; `.github/workflows/build-and-test.yml`; `AGENTS.md`; `.agents/skills/targeted-ui-testing/SKILL.md`. About 120 lines in all.

1. **NEW `scripts/ci-failures [RUN|latest|SHA] [--watch]`** (bash, from the prototype). `latest` = newest Build and Test run on master; a SHA picks that commit's run (`git rev-parse` it first: `gh run list --commit` matches only a full SHA; wait up to 60 s for the run to appear, for the post-push case). `--watch` runs `gh run watch --exit-status` first. Prints the summary above; logs to `test-results/ci/<run>/` (gitignored). Exit 0 green, 1 red, 2 still running without `--watch`. The block parser is T5's (Interfaces); until T5 lands it carries the prototype's awk.
   - Check: replay the 9 runs above with `--log-file`; each summary names every `FAIL in`/`ERROR in` that `grep -c` finds in the raw log, and is under 150 lines.
2. **Runner times** in `test_runner.clj`: `:begin-test-var`/`:end-test-ns` methods as in the probe, installed in `-main`; `execute` writes `test-results/test-times.tsv` (`seconds<TAB>ns/name`, slowest first) after the run and prints the slowest 5. NEW test `laser-show.test-runner-test/times-are-written-test` runs two tiny vars through `execute` and reads the file.
3. **CI:** an `if: ${{ !cancelled() }}` upload of `test-results/test-times.tsv` as `test-times-<platform>-<shard>` in `ui-tests` and `test-times-unit` in `build-and-test`, retention 14 days. Then `gh run download <run> -p 'test-times-*'` gets every OS and shard.
4. **AGENTS.md** (Merging), add: "After the push, `scripts/ci-failures --watch <sha>` waits for the run and prints what failed; read its full logs in `test-results/ci/<run>/`." Testing, add to the timing bullet or Speed claims: "Per-test times: `test-results/test-times.tsv` after any run; CI's are artifacts `test-times-*`."
5. **targeted-ui-testing skill**, a short "Red CI" section (instead of review Q8's prose): `scripts/ci-failures`; `gh run download <run> -n ui-test-results-<platform>-<shard>` for screenshots; `--shard K/4` replays a shard's order; a `WaitForAsyncUtils` "Delayed Exception" usually comes from the previous test; a Linux x86-64 repro is for architecture-dependent results (floating point, native libs), not timing: `docker run --rm --platform linux/amd64 -v <copy>:/w -w /w -v laser-m2:/root/.m2 -v laser-gitlibs:/root/.gitlibs laser-ci:amd64 clojure -M:linux:test:test-ui-headless -n <ns>`, run through the JVM gate (T6), on a `git archive` copy, never the checkout.

## Alternatives considered

- **Paseo heartbeat polling** (what agents did): replaced by `--watch` in a background shell; no scheduled prompt to delete afterwards.
- **`gh run view --log-failed | grep` recipe in the skill only** (review 06 Q8): cheaper, but the recipe is what agents already rebuilt and got wrong (prefix columns, println false matches, DEBUG noise).
- **JUnit XML from the runner** plus a GitHub test-report action: richer UI on GitHub, but a new dependency and nothing an agent reads more easily than a TSV.
- **Timing from log timestamps** (the past scrapers): needs every job's full log and still can't attribute namespaces' once-fixtures; the runner knows exactly.
- **`scripts/linux-test`** (Docker, amd64): see Critique; the recipe lives in the skill instead. Revisit if architecture-dependent failures recur.
- **CI speed:** JAR build/upload/start in its own job, parallel to the unit tests (~1 min off a 5-min push); skip the JAR upload on push (release.yml builds its own); split the unit suite in two shards (`--shard` already works for it). None needed at 5 min.

## Interfaces with other topics

- **T5 test-output** owns the clojure.test log summariser (FAIL/ERROR blocks, `Ran` line, noise filters). `ci-failures` needs it as a filter: clojure.test output on stdin, summary on stdout. `ci-failures` only strips GitHub's columns, splits jobs and adds job/step/artifact lines. T5's noise fixes (the `expected: ~0.0, actual: 0.0` println, DEBUG test logging) shrink CI logs too.
- **T7 integrate** calls `scripts/ci-failures --watch <sha>` after its push: exit 0 green, 1 red with the summary on stdout, logs in `test-results/ci/<run>/`.
- **T6 machine-load** owns the JVM gate; the skill's Docker recipe runs through it (an emulated JVM costs a slot or more).
- **T9 quick-wins:** none.

## Open questions for the owner

1. Keep `laser-ci:amd64` and the `laser-m2`/`laser-gitlibs` volumes (1.3 GB) for the skill's Docker recipe, or delete them and drop the recipe?
2. Per-test times as an artifact on every run (a few kB, 14 days), or only on the nightly run?
