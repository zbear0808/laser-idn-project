# 03: the IDN send-jitter probe

**Status:** Ready (2026-12-29). The tool only; the `linux` and `mac` agents' runs give the results.

**Where:** `/Users/zubair/Documents/github/laser-idn-worktrees/jitter-budget-probe/` (Mac) and `pop-os:~/bench/jitter-budget/probe/`. Its `README.md` has the commands, files and definitions. The app is host `daa9b9f58`, in detached worktrees: `../jitter-budget-probe-app` and `pop-os:~/bench/jitter-budget/app`.

## What it measures
- **The path:** the show clock's due time to the receiving kernel's timestamp, for each packet of each laser. The app runs in headless test mode with the UI mounted, the release's JVM flags, and its launch warm-up. It plays "Twirling Rings" (384 points before blanking), which never stops moving, through the real engines and IDN driver.
- **Lateness** against the show clock's own grid and against one fixed 60 Hz grid; gaps between packets; lost, reordered and skipped frames; episodes over 5, 8, 10, 15 and 20 ms.
- **Which stage was late,** for each of the worst 30 episodes and as a share of all: clock busy, clock wake, render, engine busy, engine wake, frame, sanitize, encode, kernel and network, lost. The safepoints, deoptimizations, foreign CPU and core numbers at that moment are beside each.
- **A receiver holding B ms** (5 to 30): dry moments and dark time, for a device that shows each frame at its slot and for one that plays a queue back to back.

It reuses the 25 December soak sender's approach, and the latency-bench and mac-bench samplers unchanged. The stage times are the values of the app's own Flight Recorder events, but kept in memory: the probe replaces `jfr/on?` and `jfr/emit!`, so no recording runs and nothing is written during a run except the logs and samplers. The clock's due time isn't in those events; it comes from a wrapper around `timing/park-until`.

## What it can't see
- **A real DAC:** its network chip, its own buffering, and what it does when dry. IDN frames in discrete mode may be repeated instead of going dark, so "dry" here is the worst reading. Only hardware settles that.
- **The GPU's share:** headless JavaFX draws in software, on the CPU. A real window loads the machine differently.
- **The packaged app:** it runs from source, not from the jar, and without MIDI, OSC, Link or a network scan.
- **Constant delay across the LAN:** two clocks are lined up by the fastest packets, so only delay over the least is seen. A slowdown of every packet for 30 s would be hidden. On one machine the delay is true.
- **The wire:** Linux and macOS stamp a packet in the kernel's receive path, after the network card. On macOS a late kernel input thread would count as network delay (**Read** from how the option works, not tested).
- **Its own cost:** two or three clock reads, a core-number call and about 10 memory writes a packet, plus the receiver and sampler on the same machine. Not measured against a run without them.

## How it was checked
- **Made-up runs with known delays** (`src/test_analyze.py`; 20 min, 3 lasers, past the sequence number's wrap). Nine faults of 6 to 45 ms, one in each of clock wake (two), render, engine wake, frame, sanitize, encode, network and a lost packet. It finds the right stage, laser, size (within 0.8 ms), episode counts, grid move and slot-model dry counts, on one clock and on two clocks 37 ppm apart that also wander. It caught one mistake, now fixed: a frame overtaken by the next was blamed on the engine. The queue model, clock busy and engine busy have no such check.
- **Two clocks against one** (**Measured**, pop-os loopback, 15 s): the same run analysed both ways gave the same lateness to 0.01 ms (p50 to max) and the same episodes.
- **LAN both ways** (**Measured**, 12 s each, 2 lasers): the clocks' drift came out as -20.9 ppm from the Mac and +20.6 ppm from pop-os, as it should. No packet lost either way.
- **Smoke runs** (**Measured**, 10-15 s, 2 and 4 lasers, both machines under other load): every packet was matched and stamped by the kernel. n=1 and n=3 weren't run.

**Not results:** those runs are seconds long, with 0.9 to 2.8 foreign cores on average in the ones I read. One thing they do show is why the kernel's timestamp matters: on pop-os the receiver program itself read a packet up to 18.3 ms after the kernel had it.

## For the runs
- Look at the foreign CPU line first: `run.sh` doesn't reject a noisy run. On pop-os it takes `~/bench/machine.lock`, so the other batch waits for it.
- Dry moments are summed over lasers; episodes are not.
- After a tick over about 33 ms late, the clock moves its grid for good. The fixed-grid row then stays high for the rest of the run, so use the clock's own grid for the buffer question.
