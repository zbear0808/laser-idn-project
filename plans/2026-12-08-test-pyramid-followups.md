# Test pyramid: what's left

**Status:** Proposed (2026-12-08)   **Last verified against:** `017e7384`
**Depends on:** none   **Supersedes:** none   **Related findings:** the test-pyramid review (`git show af27a45b:plans/2026-12-08-test-pyramid-review/00-overview.md`); this plan's build notes (`git show 017e7384:plans/2026-12-08-test-pyramid-followups/`: the as-built and review files)

## Start here

Items 2-4 (the Target Zone combo, the desc-tier moves, the timeline closures) are built and on master. One item is left, waiting on the owner's answers:

1. **`output-lifecycle-test/slow-projector-rate-test` (`^:timing`, not in CI) fails on master.** A frame provider that takes 250 ms holds the engine's one thread, so the IDN configuration goes out only with each frame, about 270 ms apart, against IDN-Stream §2.2's "every 200ms or 250ms". The investigation also found a real driver bug: `config-due?` (`src/laser_show/idn/driver.clj`) looks ahead by the nominal frame interval, so frames 84-92 or 125-183 ms apart at 60 fps send the configuration up to 360 ms apart. Report, options and owner questions Q1-Q2: `plans/2026-12-08-test-pyramid-followups/cadence-investigation.md` on branch `test-pyramid-followups/cadence` (aa64a225), with the A + D prototype diff beside it. ★ A (look ahead by the longer of the interval and the real gap) + D (the test states the slow channel's late configurations on purpose). Tier 2 (a wire format): build after the owner's yes, with the 200-seed output walk.
