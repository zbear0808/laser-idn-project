# Test output agents can read without grep (T5)

**Status:** Proposed (2026-12-04)   **Last verified against:** 6cc63379
**Depends on:** none   **Supersedes:** none   **Related findings:** ~/oc-history-analysis/FINDINGS.md T5

## Start here
Verdict: **build smaller**. Fix the noise where it comes from (two alias flags, one logback file for tests, about 60 lines in the test runner), not with a summariser script. No REPL scripts. One owner decision: upgrading cljfx (§ Final plan, step 5). Next is step 1. The prototype lives outside the repo, in `~/oc-history-analysis/proto/test-output/` (`test_runner.diff`, `logback-test.xml`, `logs/before|after/`).

## Problem and evidence
Taken from the opencode DB (read only, `proto/test-output/hist.py`): 4,111 test runs in the project's sessions, 1,369 of them in the last 7 days (since 11-27).
- **They pipe.** 89 % of runs pipe into grep, tail, head or sed (1,225 of 1,369 in the last 7 days). In the last 7 days, 439 runs carry a `grep -v` for noise (INFO, DEBUG, CVDisplay, SLF4J, Reflection, WARNING, stack frames) and 843 grep for `FAIL in|ERROR in|Ran` to rebuild the summary.
- **They re-run.** 235 re-runs in the last 7 days (566 in all) are the same test command again within 10 minutes with only the filter changed. Not all of them are noise: some are red/green checks. Clear cases: ses_dbe4157f6ffe (show-clock-replay-test had 4 failures, the grep cut the traces, so it ran again), ses_dcb0806feffe (`tail -15`, then again with `grep -v "INFO\|DEBUG"`), ses_dcb0b206cffe (docs-test 5 times).
- **Where the lines come from.** Measured on full logs that agents saved in `$TMPDIR/opencode`:

  | Log | Lines | INFO+DEBUG | stack frames | WARN+ERROR | summary |
  |---|---|---|---|---|---|
  | p2-unit.log (full unit suite, 12-04) | 12,709 | 74 % | 19 % | 2.3 % | 2 lines |
  | p2-ui.log (UI suite, 12-04) | 1,764 | 76 % | 14 % | 1.5 % | 2 lines |

  The stack frames are logback's, from WARN and ERROR records written by tests that inject faults on purpose (1,877 of 2,386 from `backend.output-errors`). The suite passed.
- **Measured today** (through jvm-slot.sh, on this worktree):

  | Run | Lines before | Noise |
  |---|---|---|
  | `-n laser-show.events.grid-handlers-test` | 36 | 4 CVDisplayLink, 1 reflection warning, 20 INFO ("State initialized with 27 top-level keys" ×18) |
  | `-n laser-show.input.devices-test` | 52 | logs, including `ERROR … OSC server on port 9000: Address already in use` in a passing test |
  | `history` (name filter, 84 tests) | 1,265 | 546 DEBUG ("Edit > Undo/Redo" ×533), 602 INFO, an 84-line "Selected" list |
  | 4-namespace slice (streaming-engine, effects, output-lifecycle, output-errors) | 1,227 | 521 stack frames, 37 test `println`s |
  | UI `-n laser-show.ui-test.toolbar-test`, headless | 57 | 42 log lines, 3 "Unknown module: javafx.graphics", 1 reflection warning |

- **Where each noise kind comes from:**
  - logback DEBUG/INFO: `resources/logback.xml:16-17` sets `laser_show`/`laser-show` to DEBUG with ANSI `%highlight`. Every alias uses it, the test aliases too.
  - CVDisplayLink: the unit aliases (`deps.edn:166` `:test`, `:187`, `:198`, `:222`) start JavaFX on the real Mac glass platform. CI adds `:test-ui-headless` to its unit steps (`build-and-test.yml` "Run unit tests"), so this only happens locally: 797 of 799 unit runs in the last 7 days weren't headless.
  - "Unknown module: javafx.graphics": `:test-ui`'s three `--add-exports`/`--add-opens` flags (`deps.edn:271-273`, added in a382472d). JavaFX is on the classpath, not the module path, so the flags name a module that doesn't exist and do nothing. Without them, toolbar-test and keyboard-trigger-test (which imports `com.sun.javafx.*`) passed: 42 tests.
  - The cljfx reflection warning: `cljfx/coerce.clj:34` turns `*warn-on-reflection*` on, and `:89` calls `(Image. (:url x) …)` without a hint. cljfx fixed it upstream in b9c3fdfc ("compatible with JavaFX 27", released as 1.10.362). We pin 1.10.6.
  - Test printlns: `test/laser_show/animation/effects_test.clj` prints 37 debug lines, among them `Left red expected: ~0.0, actual: 0.0`.
  - A stray thread trace: `test/laser_show/backend/streaming_engine_test.clj:220` stubs `se/streaming-loop` as `(fn [_])`, but it is called with 3 arguments (`src/laser_show/backend/streaming_engine.clj:752`). The engine thread dies with an ArityException that the default handler prints, and the test passes anyway.
  - The runner: when a name pattern is given, `test_runner.clj:165-166` prints every selected test. clojure.test prints two lines per namespace ("Testing …"; 434 of the 531 lines that stay in a full unit run). An ERROR prints its full stack trace, 45 frames of them clojure.test, cognitect and clojure.main (the 18 uses of the `grep -v "^    clojure\|^    cognitect…"` filter).
- **The name filter dies on a broken sibling.** `test_runner.clj:131` runs `(run! require nses)` over every candidate namespace, so one file that doesn't compile kills a run that selects only other tests. In history, 29 runs died on a file that wasn't their target. About 22 of those were sibling test files (ses_e05d7805affe ×3, ses_dfb90faafffe, ses_def51fceeffe …); the rest were src files, which this fix can't help. Most were 11-16..11-25; it is rare since lanes got their own worktrees. Found while measuring: `-n` with a namespace that doesn't exist is silently dropped when another `-n` exists (`-n laser-show.backend.output-runtime-test` ran nothing and said nothing).
- **REPL start and stop:** in the last 7 days, 39 commands managed the REPL (11 starts, 8 kills) across about 6 sessions. 1 of 211 evals found no REPL. The cost of a JVM per eval is fixed already: the `:nrepl-eval` alias (6d7fb566, 12-01) is used by 166 of the 211 recent evals.

## Current behaviour
- `laser-show.test-runner/execute` (`test/laser_show/test_runner.clj:126`) requires every candidate namespace, then filters by tag and name. With patterns it prints "Selected …:" and the list (`:165-166`), then calls `runner/test` (`:168`).
- Logging: the one config, `resources/logback.xml`, writes to the console (ConsoleAppender, DEBUG for the app). `laser-show.logging-test/one-slf4j-provider-test` (`test/laser_show/logging_test.clj:20`) checks the provider only. `dev/jar_smoke.clj:80` checks that the jar is configured from `logback.xml`; it runs on the jar, not under a test alias. The tests that check logs use `clojure.tools.logging.test/with-log` (for example `renderer_wiring_test.clj:197`, `effects_test.clj:408`), which replaces the logger factory, so it doesn't depend on logback's levels.

## Prototype and results
1. `-J-Dlogback.configurationFile=<proto>/logback-test.xml` sends every record to `test-results/logs/<timestamp>.log`, none to the console. It also keeps a 20-record WARN+ERROR buffer (logback's own `CyclicBufferAppender`).
2. `-J-Dglass.platform=headless -Dprism.order=sw -Djava.awt.headless=true` on the unit runs.
3. `:test-ui` without the three module flags.
4. The runner (`proto/test-output/test_runner.diff`, +45 lines): it loads each namespace tolerantly and reports the ones that don't load; prints the "Selected" line without the list; no "Testing" lines (each test's start is logged as `>>> ns/var` in the file instead); trims an error's trace at `clojure.test$test_var`; prints a failing test's WARN/ERROR records, one line each; prints `Log: <path>`.

| Run | Before | After |
|---|---|---|
| grid-handlers-test (green) | 36 | 9 |
| devices-test (green) | 52 | 9 |
| `history` filter (green, 84 tests) | 1,265 | 10 (simulated without the list: 11) |
| 4-namespace slice (green) | 1,227 | 64; about 20 once the effects_test printlns and the streaming_engine_test:220 stub are fixed |
| UI toolbar + keyboard-trigger (42 tests, green) | 57 for toolbar alone | 6 |
| full unit suite, replayed on p2-unit.log | 12,709 | 531 with the "Testing" lines, 103 without (simulate.py) |
| full UI suite, replayed on p2-ui.log | 1,764 | 33 |
| red run: 1 FAIL that logged an ERROR, 1 ERROR | 135 | 20, with `logged meanwhile: ERROR … Event :x/y failed (ExceptionInfo: boom…)` |
| `history` with a broken sibling test file | 10 lines, Syntax error, **no tests ran** | `Could not load laser-show.zz-broken-test: Syntax error … (zz_broken_test.clj:3:39) …`, then 86 tests ran, exit 1 |

With cljfx 1.10.366 (`-Sdeps`), toolbar-test passed (20 tests) and the reflection warning was gone. Headless or not made no measurable difference to run time (8.5 s against 8.7 s for grid-handlers-test, on a machine whose load varied from 5 to 85).

**Summariser script (`proto/test-output/summarise.sh`, awk over the log):** on green runs it printed 2-3 lines. On the red run it printed 66 lines, because logback's traces were mixed into the FAIL block. On the broken-sibling run it printed 2 lines and fixed nothing, since no tests ran. It needs fragile patterns, an AGENTS.md pointer that agents would have to remember, and it leaves the CI logs and REPL runs as noisy as before. Fixing the noise at its source gives the same line counts everywhere.

## Critique and bloat check
- **Would agents use it?** They need nothing new: every `clj -M:…:test` run gets it. Agents will keep their `| tail`, but it no longer cuts the FAIL blocks.
- **What it costs:** about 60 runner lines (tested), one 20-line XML file, 16 alias lines, minus 37 println lines and 3 dead flags. The summariser and REPL scripts would be new moving parts and are not built.
- **What it takes away:** app logs on the console. A failing test gets its WARN/ERROR lines back from the buffer, and everything is in the file, with `>>>` markers. A hung run prints no "Testing" lines, so `Log:` goes at the start as well as the end, and the last `>>>` line in the file names the hung test (more exact than "Testing ns"). On CI the logs move from the job log to the `test-results/` artifact, which the unit and UI jobs already upload on failure.
- **Risk:** removing the module flags and `java.awt.headless` from the unit runs. CI already runs the unit suite headless, and the flags are no-ops (they warn that the module doesn't exist). The full suites on CI's 3 OSes are the check.
- **Smaller?** One flag alone (headless) removes 4 lines a run. The logback file is what removes 74-93 % of the lines. The runner's 4 changes are each small and named below; the "Testing" suppression and the warnings buffer go together (dropping the logs without the buffer would lose a failure's context).

## Verdict
**Build smaller**: the source fixes and runner changes below. **Don't build** `scripts/test` (the summariser) or repl-start/stop scripts. The skill's recipe works (11 starts in 7 days, 1 failed eval), and a script would save about 2 calls per start. The JAVA_HOME lines in that recipe are T9's.

## Final plan
One branch, `agent-tooling/test-output`, with one commit per step.

1. **The tests' own output** (tier 0). Delete the 37 `println`s in `test/laser_show/animation/effects_test.clj` (the assertions stay). Change the stub at `test/laser_show/backend/streaming_engine_test.clj:220` to take 3 arguments, `(fn [_ _ _])`. Check: `-n laser-show.animation.effects-test -n laser-show.backend.streaming-engine-test` prints only the report.
2. **Aliases and logging.**
   - `deps.edn` `:test`, `:test-integration`, `:test-all`, `:test-timing`: add `-Dglass.platform=headless`, `-Dprism.order=sw` and `-Djava.awt.headless=true`, as `:reflection` (`deps.edn:254-256`) has them.
   - All five test aliases (those four and `:test-ui`): add `-Dlogback.configurationFile=test-resources/logback-test.xml`.
   - `:test-ui`: delete the three `--add-exports`/`--add-opens` lines.
   - Update the alias comments to match.
   - **NEW** `test-resources/logback-test.xml`:
     - a FileAppender writing to `test-results/logs/${run}.log` (a millisecond timestamp), with no `%highlight`;
     - `<property scope="system" name="laser-show.test-log">` for the runner to read;
     - a `CyclicBufferAppender` named WARNINGS (ThresholdFilter WARN, maxSize 20);
     - the app's loggers at DEBUG, `beat-carabiner.core` at WARN;
     - no ConsoleAppender.

     It isn't on the classpath, so `:dev` runs (which have `test/` on theirs) keep `logback.xml`.
   - **NEW** test `laser-show.logging-test/tests-log-to-a-file-test`: under a test alias, the root logger's appenders are FILE and WARNINGS, with no ConsoleAppender, and `laser-show.test-log` is set.
3. **The runner** (`test/laser_show/test_runner.clj`):
   - **NEW** `load-all [nses]`: requires each namespace and returns `[[ns throwable] …]` for the ones that threw. `execute` (`:126`) prints `Could not load <ns>: <message> <cause message>` for each, leaves them out, runs the rest, and exits 1 if any didn't load.
   - In `execute`, an `-n` namespace that isn't in the `-d` dirs is an error, like an unresolved `-v` (`:138-142`).
   - "Selected N of M tests matching …" is one line; `print-tests` (`:118`) stays for `--list`.
   - **NEW** `quiet-report [report buffer]`, bound as `clojure.test/report` around `runner/test` (`:168`):
     - `:begin-test-ns` prints nothing;
     - `:begin-test-var` logs `>>> ns/var` and resets the buffer;
     - `:end-test-var`, when the var added fails or errors, prints the buffer's records, one line each: level, logger, message, exception class and message;
     - `:error` reports through **NEW** `trim-harness!`, which cuts the trace of the throwable and of each cause at the first `clojure.test$test_var` frame.
   - `Log: <path>` after loading and at the end. **NEW** `prune-logs!` keeps the newest 20 files in `test-results/logs/`.
4. **Docs.**
   - `AGENTS.md` § Testing, one line: "A test run prints only clojure.test's report: its failures, what a failing test logged at WARN or ERROR, and `Log: test-results/logs/<run>.log`, which has every log line, with a `>>> ns/test` line where each test starts (a hung run's last one names the test). Read the output whole; to see more, grep that file instead of running the tests again."
   - Update the runner's docstring (`test_runner.clj:2-26`).
5. **Owner decision: cljfx 1.10.6 → 1.10.366,** on a branch of its own after 1-4. It removes the reflection warning and brings upstream's update speed-ups; toolbar-test passed with it. Check `io.github.cljfx/dev` 1.10.6.42 and `dev/cljfx/dev/help.clj`, then run the full UI suite and CI's dev-mode steps. If it's adopted, delete `.agents/skills/app-repl/SKILL.md:145` and `.agents/skills/plorer/SKILL.md:45` ("Reflection warning … is harmless").

**Tests** (all **NEW**, in `test/laser_show/test_runner_test.clj`):
- `a-namespace-that-wont-load-is-reported-test`: `load-all` on `[laser-show.test-runner-test laser-show.no-such-test]` returns only the second;
- `an-unknown-namespace-is-an-error-test`;
- `an-error-trace-stops-at-the-test-test`: frames `[app test clojure.test$test_var runner]` become `[app test]`; a cause is trimmed too; a trace with no harness frame is unchanged;
- `only-a-failing-test-prints-its-warnings-test`: a `CyclicBufferAppender` passed in, `with-out-str`, a passing var and a failing var;
- `no-testing-lines-test`.

**Acceptance:**
- green, `clj -M:mac-arm:test history` ≤ 12 lines, `-n laser-show.ui-test.toolbar-test` ≤ 8, and no `CVDisplayLink`, `Unknown module` or log line in either;
- the red and broken-sibling cases print as in the table;
- the full unit and UI suites pass once on the merged tree, then on CI's 3 OSes.

## Alternatives considered
- **`scripts/test` summariser:** prototyped. It gave the same line counts on green runs and worse ones on red runs, and fixed neither the broken sibling nor the CI logs. Rejected.
- **`test/logback-test.xml` found by logback on its own:** `:dev` puts `test/` on the classpath (`deps.edn:77`), so the dev app and REPL would lose their DEBUG logs. Rejected for the explicit property.
- **Console at WARN, or at ERROR with `%nopex`:** a passing full unit run still prints 289 (or 63) expected fault-injection lines. Rejected for the per-failing-test buffer.
- **Lowering the noisy log calls in src** ("State initialized" INFO, menu "Edit > Undo" DEBUG): the owner may want them in the dev app's log, and they would still be noise in tests. Not needed once tests log to a file.
- **REPL `repl-start`/`repl-stop` scripts:** the low call counts above argue against them; the skill's recipe can be tightened once T9 removes the JAVA_HOME exports.
- **Keeping the "Testing ns" lines:** that leaves 531 lines in a full unit run instead of about 60. The `>>>` markers in the file replace them.

## Interfaces with other topics
- **T6 machine-load** owns `jvm-slot`/quiet-run, load gates and test sockets on port 0. The OSC port 9000 collision in devices-test still happens; it just moves to the log file.
- **T8 ci-tools** owns per-test timings (`--times`). They should hook `:begin-test-var`/`:end-test-var` in this plan's `quiet-report`, not bind `clojure.test/report` a second time; whichever lands second extends it. Its `ci-failures` script should read `test-results/logs/` from the failed job's artifact, because app logs no longer reach `gh run view --log-failed`.
- **T7 integrate:** the gate's per-suite logs can be the console output (now short) plus the runner's `Log:` path. It needs no summariser.
- **T9 quick-wins:** the JAVA_HOME lines in app-repl's recipe.
- **T10 bug-classes:** streaming_engine_test:220 is a test that passes while its thread throws. A runner-level uncaught-exception handler that fails the run would be T10's detector; this plan only fixes that one stub.
