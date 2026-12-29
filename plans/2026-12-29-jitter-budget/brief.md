# Shared brief: worst-case send jitter, and the buffer it calls for

**Status:** Reference (2026-12-29): the context every jitter-budget agent shares.

## The owner's question
How late can our sends be at worst, on Linux and on the Mac, and exactly where does the lateness come from? From that: how big a buffer should an IDN DAC, an FB3 and an FB4 keep? What is the whole delay from the app deciding on a cue to light from a real laser? What would shorten it next? The owner wants low latency (15 ms of buffer if it can be had), but a dry buffer is a blank laser, so the tail matters more than the median.

## Terms
- **Lead:** ms of points the app keeps queued in a buffered device (FB3, FB4, ILDAWave; default 30). IDN is pushed one frame a tick, with no queue feedback: its buffer is the receiver's own.
- **Used** (or consumed): lead, minus the queue when a send started, plus the send's duration. At or over the lead, the queue ran dry.
- **Lateness of an IDN packet:** arrival minus its place on the sender's ideal grid. Measure it against the sender's timestamps with offset and drift removed, taking the earliest arrivals as on time. The buffer needed is the worst lateness, not the gap between packets.

## What is already measured (read, don't repeat; challenge it if it looks wrong)
| Where | What |
|---|---|
| `/Users/zubair/Documents/github/laser-show-pangolin-addon-worktrees/latency-bench/docs/reviews/2026-12-22-sender-pool/latency-results.md` | FB4, Linux, near-current code: used and input to light at 4-96 lasers, 3-4 min runs. Its probe and runner are beside it (`pull_probe.clj`, `run_one.sh`, `batch.sh`, `quiet.py`, `sampler.py`, `analyze.py`) |
| `.../mac-bench/docs/reviews/2026-12-22-sender-pool/mac-results.md` | FB4 on the Mac, but under 3.4-6.1 cores of other jobs and on old code; its sampler and runner beside it |
| `.../priority-bench/.../priority-results.md`, `.../win-bench/...` | priority and CPU weight |
| `/Users/zubair/Documents/github/laser-idn-worktrees/stall-hunt/plans/2026-12-28-stall-hunt/` | causes of the stalls; 02 and 08 first |
| `/Users/zubair/Documents/github/laser-idn-worktrees/buffer-calibration/plans/2026-12-29-buffer-calibration/00-plan.md` | another agent is building a per-computer buffer test now. Never touch that worktree |
| `plans/2026-12-19-playback-latency-review/`, `plans/2026-12-17-latency-bench/report.md`, `plans/2026-12-24-buffered-pacing/` in this repo | latency models, device behaviour |
| `pop-os:~/bench/e2e-latency/` (`soak*-results.txt`, `soak.py`, `probe/`), `pop-os:~/bench/latency-tracing/` | IDN from the app to a simulated DAC on loopback, 20-60 min; `docs/PROFILING.md` for the Flight Recorder events |

## Machines
- **Mac:** this one, M1, 4 P + 4 E cores, macOS 27. **Linux:** `ssh -o BatchMode=yes pop-os`, i7-7700HQ 4C/8T, a home server with about 30 containers. JDK 27 on both. Same LAN (Linux 10.0.0.31 by cable); `pop-os` resolves to a Tailscale address, so use the LAN address for packet tests.
- **Only the `linux` and `mac` agents run benchmarks,** one on each machine. Everyone else: reading, and light Python over saved data. Other sessions use both machines: never stop, kill or reconfigure anything you didn't start. That includes containers and services.
- No real DAC here. Say plainly what only hardware can settle.

## Rules
- Write only your own report, `plans/2026-12-29-jitter-budget/<your file>.md` in the worktree `/Users/zubair/Documents/github/laser-idn-worktrees/jitter-budget` (branch `jitter-budget/research`), and scratch outside the repo. Don't commit: the integrator does. No change to `src/`. No subagents.
- Mark each claim **Measured** (run, length, machine, load), **Read** (file:line, or URL) or **Guess**. Give sample sizes. A maximum means nothing without its run length. Count separate episodes, not late sends.
- Never add up p99s of different stages; measure the joint number, or say that it's a bound.
- For any proposal, say what it does to E-STOP and BLACKOUT, to going dark on failure, and to the safety stage being last before the driver.
- Report: under 150 lines, the answer first, plain words. Reply: under 3,000 characters plus the report path.
