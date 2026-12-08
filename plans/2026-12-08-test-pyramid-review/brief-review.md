# Test-pyramid review: shared brief

**Lens:** tests that run the app's machinery (TestFX, the event pipeline, threads, clocks, sockets, files, `wait-for!` polling) to check logic that a pure function could check in a unit test, and source functions that mix a decision with I/O or hidden state, so their logic can only be tested the long way.

Worktree: `/Users/zubair/Documents/github/laser-idn-worktrees/test-pyramid-review`, branch `test-pyramid-review/review`, base `origin/master` 8045f8f9. Read the code there, not in the main checkout (it is on another branch).

## Data you can use

- CI test times from master's last green run (48007269405) are in `test-results/ci-times/` (gitignored). `combined-sorted.tsv` is every unit, integration and Linux UI test, slowest first: `seconds<TAB>ns/test<TAB>suite`. The Linux UI suite totals ~627 s, the unit suite ~189 s.
- `scripts/callgraph.clj` (`clj -M:callgraph callers|callees|why …`) gives the var call graph from clj-kondo's analysis: use it to see which src fns a test reaches, and who calls a src fn.
- Earlier plans in this lens: `plans/2026-12-04-tech-debt/02-pure-handlers.md`, `05-pure-dirs-runtime.md`, `09-test-suite.md`, and `plans/2026-12-03-improvement-review/06-testing-build-tooling.md`. Mark what they already cover as fixed / still open; don't rediscover it.

## What counts

- **A test finding:** a test (file:line, var, CI seconds) whose assertions are about a value a pure fn computes (a handler's new state, a sub's output, a view-model, a parse, an encode, a step of a loop), but which reaches it through the UI, `start-test!`, `events/dispatch!` + `flush!`, a running thread or clock, a socket or a temp file. Say which pure fn it should call (existing, or to extract), whether a unit test already covers that (then the long test is redundant or can shrink to one wiring check), and the action: **convert**, **shrink to wiring**, **delete as redundant**, or **keep** (it checks wiring, threading, a real OS behaviour, or a regression that only shows end to end: say which).
- **A source finding:** a fn (file:line) that both decides and acts, reads a clock / atom / `state.core` / registry / random / file in the middle of logic, or buries a pure step inside a loop, effect, listener or view, so tests have to run the machinery. Give the pure signature to extract, the thin impure shell left behind, which tests would then become unit tests, and whether the pure part has a direct unit test today.
- Don't flag: tests that exist to check wiring, threads, timing or OS behaviour (`^:os-specific`, `^:timing`, the output walk's lifecycle faults); the safety stage's tests (AGENTS.md § Safety Stage: report, never propose loosening); the IDN oracles.

## Report

Each agent writes only its own file in `plans/2026-12-08-test-pyramid-review/`, in the reviewer report shape: 1. Summary. 2. Findings, numbered, each with file:line, CI seconds where a test, problem, why it matters, action, severity High/Med/Low, *Read* or *Ran*. 3. Proposed changes as Quick wins / Medium refactors / Larger efforts with files, effort S/M/L and risk. 4. Order of work and dependencies on the other perspectives. End with a table of the top candidates by seconds saved.
