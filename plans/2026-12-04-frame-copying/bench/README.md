# Phase 1 on real data, before and after (2026-12-04)

Three benchmark agents, each in its own pair of worktrees: before at
`6e4c7854` (master just before phase 1) and after at `b3a22dc8` (master with
it). Each script ran unchanged in both. Times were taken one run at a time
under a shared lock, at a 1-minute load under 6 (noisier runs dropped and
redone), before and after interleaved in fresh JVMs. Bytes were counted with
escape analysis off (exact) and with the app's flags. The results are in
`../00-overview.md` §4.2. The scripts are as the agents ran them, so some
name `scratch/` or absolute paths: copy them into a worktree's `scratch/` and
run them from its root.

- `real-shows/`: the six legacy fixture shows and the zones show, each cue alone and all at once. Per tick: the render, every laser's engine frame, sanitize and encode; 365,000 ticks of digests compared.
  - `frames_on_shows.clj`: the probe.
  - `fos_run.sh` (the JVM flags) and `fos_timed.sh` (the lock and the load gate).
  - `fos_report.clj`, `fos_rounds.clj`, `fos_brief.clj`, `fos_engine_stages.clj`: the summaries.
  - `report.md` (every case and round) and `rounds.txt` (each round's load).
- `busy-show/`: every effect (its defaults, a sine, a per-point modulator), the shipped effect presets, every generator, and a 12-laser busy show built from them (`scenarios.clj` `busy-state`), stage by stage through `copy_map.clj`.
  - `fx_probe.clj`, `busy_check.clj`, `exact_check.clj` and `fx_digests.clj`: the probes and identity checks.
  - `rgb_probe.clj`, `counts.sh`, `round_quiet.sh`, `summarize.clj`.
  - `summary-quiet-5.txt` (every row) and `loads/` (each round's load).
- `live-app/`: the running app in test mode (the one-shot probe), with the show clock and two lasers streaming to the loopback fake DAC: the frame profiler, allocation and GC per window.
  - `probe-framegen.clj`, `run-round.sh`, `aggregate.clj`, `table.clj`, `ranges.clj`, `bytes.clj`.
  - `framegen-table.md` (every window of all rounds) and `framegen-rounds.log` (the loads and `ps` at each round).
