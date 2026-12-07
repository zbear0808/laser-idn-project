# Worker threads: one copy of the factory and the lifecycle

**Written:** 2026-12-06   **Status:** Built (tier 1), on `skill-review/worker-dedupe`, awaiting integration   **Last verified against:** `3a4b5257`

Paths are under `src/laser_show/`; lines are at base `3a4b5257`.

## Repro

- The same private `daemon-factory` in five files: `input/devices.clj:221`, `input/djlink.clj:551`, `input/link.clj:481`, `backend/output_runtime.clj:365`, `state/rig_store.clj:260`.
- The same worker lifecycle over a `!runtime` atom `{:state :idle|:open|:closed :generation n :executor}` in three: `current?` (`devices.clj:67`, `djlink.clj:431`, `link.clj:216`), the lazy start and `bound-fn*` execute in `submit!`/`connect!` (`devices.clj:227`, `djlink.clj:557`, `link.clj:487`), `open!` (`:251`, `:590`, `:510`) and `release!`'s generation bump, shutdown, await and `shutdownNow` (`:259`, `:598`, `:518`).

## Built

**NEW** `common/worker.clj` (`laser-show.common.worker`: the ns docs already call these "the worker thread"; `common/` because input, backend and state all use it): `daemon-factory` (tagged `^ThreadFactory`), `idle`, `closed?`, `current?`, `execute!` (lazy start with the caller's executor fn, then `.execute` of a `bound-fn*` calling `(f generation executor)`; true), `open!`, `close!` (bump the generation, return the old runtime) and `stop!` (shutdown, await, `(on-timeout)`, `shutdownNow`).

Callers keep their atom, lock, executor constructor, log text (the warning is a fn they pass, so its logger stays theirs), the closed refusal, djlink's simulated-decks refusal and `!wanted`, and what release closes. output_runtime and rig_store got only the factory swap.

**Rule kept:** no behaviour change. Thread names, daemon flag, what runs under `locking` (`execute!`, `open!`, `close!` are called inside the caller's lock; `stop!` outside), binding conveyance, the bump before shutdown, return values (true/false/nil; `open!` still returns `swap!`'s value) and log levels are as before.

## Commits

- `e6e14d64` common.worker: the daemon thread factory and the worker lifecycle, shared
- `f1390fd5` input: devices, djlink and link run their worker through common.worker
- `df6e18e2` output-runtime, rig-store: name their daemon threads with common.worker
- (this note's commit; AGENTS.md's `common/` row in the commit before it)

## Tests

- Before: devices, djlink, djlink-sim, link, rig-store and output-runtime-walk tests: 72 tests, 459 assertions, 0 failures.
- After: the same plus **NEW** `laser-show.common.worker-test` (6 tests): 78 tests, 486 assertions, 0 failures. `docs-test` green; kondo 0 errors 0 warnings; reflection check passes at the baseline.

## Deviations

- link's `current?` was the same as the others' (only its docstring differed), so it uses the shared one too.
- There is no `laser-show.backend.output-runtime-test`; `output-runtime-walk-test` (default seed) stood in for it.

## Left

- `events/core.clj:370` and `:1354` build their own daemon factories (the second records its thread); not this lane's files.
